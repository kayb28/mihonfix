package mihon.feature.migration.list.search

import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.applyEnabledContentFilters
import eu.kanade.tachiyomi.source.model.SManga
import fork.core.search.DescriptionSearchPolicy
import fork.core.search.PreRatingFilterPolicy
import fork.core.search.SearchQueryPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import mihon.domain.manga.model.toDomainManga
import mihon.feature.migration.repair.MetadataMatcher
import mihon.feature.migration.repair.Romanizer
import mihon.feature.migration.repair.TitleMatcher
import tachiyomi.data.source.SourceDescriptionFetcher
import tachiyomi.domain.manga.model.Manga
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * The best candidate a [SmartSourceSearchEngine] pass could agree on, with the information the UI
 * needs to show *why* it was picked: the normalized-Levenshtein similarity in [0, 1] of the
 * chosen entry against the searched title, and whether it was selected by the strict exact-title
 * pass (which beats any fuzzy score) or by the fuzzy fallback.
 *
 * [isExactTitle] being true implies [similarity] is 1.0; a fuzzy pick keeps whatever score the
 * Levenshtein pass gave it, clamped to the engine's eligible threshold. A single-result
 * candidate is scored by that same pass since the fix of 2026-12-17; [isSingleResult]
 * only records that its source returned exactly one result.
 */
data class ScoredManga(
    val manga: Manga,
    val similarity: Double,
    val isExactTitle: Boolean,
    /**
     * True when the exact pass accepted the candidate WITHOUT any author/genre evidence on
     * either side (M1): the title match is real, but a remake or unrelated work could share
     * the exact title, so the entry must not auto-preselect for bulk migration — it stays
     * on the list for review with its "no data to validate" mark.
     */
    val exactUnverified: Boolean = false,
    /**
     * True when the candidate was the only result its source returned for the query.
     * Since the fix of 2026-12-17 it is scored by title like any other candidate —
     * before, the legacy auto-accept gave it 1.0 unscored and the bulk selector
     * crowned unrelated single results on chapter count alone.
     */
    val isSingleResult: Boolean = false,
    /**
     * Outcome of the metadata validation computed after the pick (author/status/description/
     * genres agreement with the source manga). Information only since fork.86: it feeds the
     * row's labels and never rejects. Null when it was not computed — e.g. the link repair
     * flow, which uses this class without the migration validation.
     */
    val metadataVerdict: MetadataMatcher.MetadataVerdict? = null,
    /**
     * How many chapters the candidate trails the library copy by, per
     * ChapterDifferencePolicy (the list shows it as a warning line). Null when there
     * is no gap, the count is unknown, or no rule ran (manual picks, link repair).
     */
    val chaptersBehind: Int? = null,
    /**
     * Normalized description-pair score (0..1) when this pick was decided by the description
     * ([descriptionSearch]). Null for title picks.
     */
    val descriptionScore: Double? = null,
    /**
     * True when the pick was decided by the description, not the title: it never joins the
     * bulk migration through the «Include non-exact matches» tick — only an explicit
     * per-row migration moves it.
     */
    val matchedByDescription: Boolean = false,
    /**
     * True when the destination sheet failed to load (getMangaUpdate threw): the match
     * itself may be real, but a broken sheet is only discovered by migrating — or by
     * this mark. The row stays for manual review with the reason; the candidate never
     * auto-migrates and never joins the bulk run (fork.77, commission correction 4).
     */
    val destinationSheetBroken: Boolean = false,
)

/**
 * Open for the JVM tests to expose the protected pool machinery (the pipeline contract
 * is asserted at the pool level: which candidates got rated, which got rescued).
 */
open class SmartSourceSearchEngine(
    extraSearchParams: String?,
    private val enabledContentFilters: (Long) -> Set<String> = { emptySet() },
    eligibleThreshold: Double = BaseSmartSearchEngine.MIN_ELIGIBLE_THRESHOLD,
    descriptionFetchBudget: Int = SourceDescriptionFetcher.MAX_FETCHES_PER_PAGE,
) : BaseSmartSearchEngine<SManga>(extraSearchParams, eligibleThreshold, descriptionFetchBudget) {

    override fun getTitle(result: SManga) = result.title

    /**
     * The bulk-migration regular search with the pipeline the owner ordered
     * (2026-12-12): search → filter → rate. The response runs through the fork.75
     * criterion — [PreRatingFilterPolicy]: P6's adaptive-quorum title filter with the
     * description rescue — BEFORE any rating; only its survivors are rated. The pick
     * falls back to the description rescue ONLY when no title survivor exists: a
     * description hit never displaces a title match, and it always carries
     * [ScoredManga.matchedByDescription] — it never auto-preselects and never joins the
     * bulk run (strict rule). [originalDescription] is the library work's synopsis
     * (the migration caller passes it; a caller without one — the link repairer —
     * keeps the P6 title filter alone, which costs nothing).
     */
    suspend fun regularSearch(
        source: Source,
        title: String,
        currentUrl: String? = null,
        currentAuthor: String? = null,
        currentGenres: List<String>? = null,
        originalDescription: String? = null,
        fetchDescription: (suspend (Source, String) -> String?)? = null,
        onQueryOutcome: ((query: String, error: Throwable?) -> Unit)? = null,
    ): ScoredManga? {
        val pool = regularPool(source, title, originalDescription, fetchDescription, onQueryOutcome)
        return pickHybridBest(pool.entries, source.id, title, currentUrl, currentAuthor, currentGenres)
            ?: pickRescued(pool.rescued, source.id)
    }

    /**
     * The regular pass with its raw-query rescue (fork.86): the first pass sends the
     * CLEAN query ([SearchQueryPolicy.clean], fork.85) exactly as before. ONLY when
     * the source ANSWERS that query with ZERO raw results — the count is taken at
     * the search action, before the P6 filter and the rating — a second pass runs
     * with the RAW title, and its pool is the result. A literal source whose index
     * keeps the title's punctuation can miss the cleaned words entirely while the
     * raw title hits verbatim; the rating still judges against the original title,
     * unchanged, in both passes.
     *
     * The trigger is deliberately narrow, because this runs per source in the bulk
     * pass: a source that answered with fichas the filter later drops does NOT pay
     * the second request (it did not return zero), a source whose query FAILED
     * does not either (the engine swallows the failure into an empty pool, but the
     * counting action never marked it answered — failing is not returning zero),
     * and when clean == raw (no punctuation to strip, or the punctuation-only
     * fallback) the identical query is never resent. The two pools are never
     * merged — the rescue pool REPLACES a first pool that had zero raw results
     * behind it, hence empty — so no candidate URL can appear twice across passes.
     */
    private suspend fun regularPool(
        source: Source,
        title: String,
        originalDescription: String?,
        fetchDescription: (suspend (Source, String) -> String?)?,
        onQueryOutcome: ((query: String, error: Throwable?) -> Unit)? = null,
    ): RankedPool<SManga> {
        suspend fun runPass(searchAction: SearchAction<SManga>, query: String): RankedPool<SManga> =
            filteredRankedCandidates(
                searchAction = searchAction,
                queries = listOf(query),
                calculateDistance = { normalizedLevenshtein.similarity(title, it.title) },
                description = { it.description },
                originalDescription = originalDescription,
                transliterate = Romanizer::romanize,
                fetchDescription = fetchDescription?.let { fetch ->
                    { candidate: SManga -> fetch(source, candidate.url) }
                },
                onQueryOutcome = onQueryOutcome,
            )

        val cleanQuery = SearchQueryPolicy.clean(title)
        val answered = AtomicBoolean(false)
        val rawResultCount = AtomicInteger(0)
        val baseAction = makeSearchAction(source)
        val countingAction: SearchAction<SManga> = { query ->
            val results = baseAction(query)
            rawResultCount.addAndGet(results.size)
            answered.set(true)
            results
        }
        val first = runPass(countingAction, cleanQuery)
        if (cleanQuery == title || !answered.get() || rawResultCount.get() > 0) return first
        return runPass(baseAction, title)
    }

    suspend fun deepSearch(
        source: Source,
        title: String,
        currentUrl: String? = null,
        currentAuthor: String? = null,
        currentGenres: List<String>? = null,
        originalDescription: String? = null,
        fetchDescription: (suspend (Source, String) -> String?)? = null,
        onQueryOutcome: ((query: String, error: Throwable?) -> Unit)? = null,
    ): ScoredManga? {
        val cleanedTitle = cleanDeepSearchTitle(title)

        // One extra query per source, only when the title carries a romanizable script:
        // a source that indexes the Korean original ("전지적 독자 시점") needs the Latin form
        // ("jeonjijeok dokja sijeom") to be findable at all, and a Latin-indexing source may
        // list the work under its hangul title. isRomanizable is a pure string check — the
        // extra request only fires when the two query sets actually differ.
        val queries = getDeepSearchQueries(cleanedTitle).let { base ->
            val romanized = cleanDeepSearchTitle(Romanizer.romanize(title))
            if (romanized != cleanedTitle) base + listOf(romanized) else base
        }

        val pool = filteredRankedCandidates(
            searchAction = makeSearchAction(source),
            queries = queries,
            calculateDistance = {
                val cleanedMangaTitle = cleanDeepSearchTitle(getTitle(it))
                // Candidates kept in the original script score against the romanized search
                // title too, so a hangul listing still ranks when the query was romanized.
                val romanizedMangaTitle = cleanDeepSearchTitle(Romanizer.romanize(getTitle(it)))
                maxOf(
                    normalizedLevenshtein.similarity(cleanedTitle, cleanedMangaTitle),
                    normalizedLevenshtein.similarity(cleanedTitle, romanizedMangaTitle),
                )
            },
            description = { it.description },
            originalDescription = originalDescription,
            transliterate = Romanizer::romanize,
            fetchDescription = fetchDescription?.let { fetch ->
                { candidate: SManga -> fetch(source, candidate.url) }
            },
            onQueryOutcome = onQueryOutcome,
        )
        return pickHybridBest(pool.entries, source.id, title, currentUrl, currentAuthor, currentGenres)
            ?: pickRescued(pool.rescued, source.id)
    }

    /** The scored pool of a description pass, with the per-URL description scores. */
    private data class DescriptionPool(
        val entries: List<SearchEntry<SManga>>,
        val descriptionScores: Map<String, Double>,
    )

    /**
     * The description pass's pool (see [descriptionSearch] for the rules): every
     * candidate the deep title queries plus the description anchor surfaced, scored
     * by the hybrid title/description rule, with the description score of each
     * candidate that carried or fetched one kept by URL.
     *
     * With [escalate] (the single-title migration only, the owner's order of
     * 2027-01-01) the queries fire one form at a time, in the standing order —
     * full title, word forms, anchor last — and the sequence stops as soon as
     * the accumulated pool holds a decisive pick ([hasDecisivePick]): most
     * sources answer the first form, so they stop paying for the rest. A pool
     * no form could decide fires every form, exactly as the single call did.
     * Per-round, [SearchEntry.isSingleResult] records the round's own lone
     * result (the standing meaning, narrowed to the query that surfaced it).
     */
    private suspend fun descriptionPool(
        source: Source,
        title: String,
        description: String?,
        fetchDescription: (suspend (Source, String) -> String?)? = null,
        onQueryOutcome: ((query: String, error: Throwable?) -> Unit)? = null,
        currentUrl: String? = null,
        currentAuthor: String? = null,
        currentGenres: List<String>? = null,
        escalate: Boolean = false,
    ): DescriptionPool {
        val cleanedTitle = cleanDeepSearchTitle(title)
        val queries = getDeepSearchQueries(cleanedTitle).let { base ->
            val anchor = DescriptionSearchPolicy.longestAnchor(description, Romanizer::romanize)
            if (anchor != null && anchor !in base) base + anchor else base
        }
        val queryGroups: List<List<String>> = if (escalate) {
            queries.map { listOf(it) }
        } else {
            listOf(queries)
        }
        // Scores per candidate URL, so the pick can say whether the description decided
        // it. Only written when a description was actually available — a null never
        // overwrites a fetched score for the same candidate from another query.
        val descriptionScores = ConcurrentHashMap<String, Double>()
        // A-15: one fetch per candidate URL per pass, however many
        // queries surfaced it; failures are remembered too.
        val fetchedDescriptions = ConcurrentHashMap<String, String>()
        val fetchFailedUrls = ConcurrentHashMap.newKeySet<String>()
        // FIJO-245: atomic claim per URL — concurrent duplicates wait
        // for the owner's fetch instead of racing a second one.
        val descriptionClaims =
            ConcurrentHashMap<String, kotlinx.coroutines.CompletableDeferred<String?>>()
        val fetchBudget = AtomicInteger(descriptionFetchBudget)
        var entries: List<SearchEntry<SManga>> = emptyList()
        for (group in queryGroups) {
            val round = rankedCandidates(
                searchAction = makeSearchAction(source),
                queries = group,
                onQueryOutcome = onQueryOutcome,
                calculateDistance = { candidate ->
                    val cleanedMangaTitle = cleanDeepSearchTitle(getTitle(candidate))
                    val romanizedMangaTitle = cleanDeepSearchTitle(Romanizer.romanize(getTitle(candidate)))
                    val titleSim = maxOf(
                        normalizedLevenshtein.similarity(cleanedTitle, cleanedMangaTitle),
                        normalizedLevenshtein.similarity(cleanedTitle, romanizedMangaTitle),
                    )
                    val candidateDescription = candidate.description?.takeIf { it.isNotBlank() }
                        ?: fetchedDescriptions[candidate.url]
                        ?: if (candidate.url in fetchFailedUrls) {
                            null
                        } else if (titleSim < eligibleThreshold) {
                            val claim = kotlinx.coroutines.CompletableDeferred<String?>()
                            val existing = descriptionClaims.putIfAbsent(candidate.url, claim)
                            if (existing != null) {
                                // FIJO-245-03: waiting on another fetch is
                                // deadline-bounded and spends no budget.
                                kotlinx.coroutines.withTimeoutOrNull(20_000L) { existing.await() }
                            } else if (fetchBudget.getAndDecrement() <= 0) {
                                claim.complete(null)
                                null
                            } else {
                                // A-14: a failed description fetch is an absent
                                // description for THIS candidate, never the loss
                                // of the whole query and its title candidates.
                                try {
                                    val fetched = fetchDescription?.invoke(source, candidate.url)
                                        ?.takeIf { it.isNotBlank() }
                                    if (fetched != null) {
                                        fetchedDescriptions[candidate.url] = fetched
                                    } else {
                                        fetchFailedUrls.add(candidate.url)
                                    }
                                    claim.complete(fetched)
                                    fetched
                                } catch (e: CancellationException) {
                                    claim.complete(null)
                                    throw e
                                } catch (e: Exception) {
                                    fetchFailedUrls.add(candidate.url)
                                    claim.complete(null)
                                    null
                                }
                            }
                        } else {
                            null
                        }
                    val descScore = DescriptionSearchPolicy.descriptionScore(
                        description,
                        candidateDescription,
                        Romanizer::romanize,
                    )
                    if (candidateDescription != null) descriptionScores[candidate.url] = descScore
                    val both = titleSim >= eligibleThreshold &&
                        descScore >= DescriptionSearchPolicy.DESCRIPTION_SIMILARITY_THRESHOLD
                    // A-18: hybrid bonus must not push similarity past 1.0
                    // (the UI showed 104%).
                    (maxOf(titleSim, 0.9 * descScore) + if (both) 0.05 else 0.0)
                        .coerceIn(0.0, 1.0)
                },
            )
            // FIJO-245 merge, as in rankedCandidates: duplicates keep the
            // best-scored copy, now across rounds too.
            entries = (entries + round)
                .groupBy { it.entry }
                .values.map { copies -> copies.maxBy { it.distance } }
            if (!escalate ||
                hasDecisivePick(entries, descriptionScores, source.id, title, currentUrl, currentAuthor, currentGenres)
            ) {
                break
            }
        }
        return DescriptionPool(entries, descriptionScores)
    }

    /**
     * The escalation stop bar (the owner's «vara completa», 2027-01-01): the
     * accumulated pool already holds the work when the hybrid pick over it is
     * an unambiguous verdict — an exact title [TitleMatcher] accepts on
     * evidence, or a pick the description decided. A merely eligible fuzzy
     * leader is a ranking, not a verdict: the sequence keeps firing forms
     * rather than hide a later, better candidate behind it.
     */
    private fun hasDecisivePick(
        entries: List<SearchEntry<SManga>>,
        descriptionScores: Map<String, Double>,
        sourceId: Long,
        title: String,
        currentUrl: String?,
        currentAuthor: String?,
        currentGenres: List<String>?,
    ): Boolean {
        if (entries.isEmpty()) return false
        val pick = pickHybridBest(
            entries,
            sourceId,
            title,
            currentUrl,
            currentAuthor,
            currentGenres,
            descriptionScores = descriptionScores,
            fromDescriptionSearch = true,
        ) ?: return false
        return (pick.isExactTitle && !pick.exactUnverified) || pick.matchedByDescription
    }

    /**
     * Per-row description search («Buscar por descripción»): the description decides, the
     * title only helps discover candidates. Title queries (deep) find candidates whose
     * titles share words with the library title; one extra query — the longest distinctive
     * anchor of the description (a proper name) — finds works whose title shares nothing
     * at all. Each candidate scores max(title, 0.9 × description) plus 0.05 when both
     * agree, so a strong description rescues what the title would drop. The detail fetch
     * runs only for undecided candidates (title below threshold), bounded per source by
     * the shared budget — candidates whose description came with the search pay nothing.
     * The pick carries [ScoredManga.matchedByDescription] so the UI can mark it and the
     * bulk run can exclude it; an exact-title win is still a title pick.
     */
    suspend fun descriptionSearch(
        source: Source,
        title: String,
        description: String?,
        currentUrl: String? = null,
        currentAuthor: String? = null,
        currentGenres: List<String>? = null,
        fetchDescription: (suspend (Source, String) -> String?)? = null,
        onQueryOutcome: ((query: String, error: Throwable?) -> Unit)? = null,
    ): ScoredManga? {
        val pool = descriptionPool(source, title, description, fetchDescription, onQueryOutcome)
        return pickHybridBest(
            pool.entries,
            source.id,
            title,
            currentUrl,
            currentAuthor,
            currentGenres,
            descriptionScores = pool.descriptionScores,
            fromDescriptionSearch = true,
        )
    }

    /**
     * The description pass as a manual offer (the single-title migration's
     * description-first search, 2027-01-01 transplant): the SAME pool and pick as
     * [descriptionSearch], but every scored survivor comes back as an [Option] —
     * migrar uno shows the source's candidates and lets the owner choose, it never
     * auto-picks. Its pool escalates the query forms and stops at a decisive
     * pick (see [descriptionPool]). A candidate whose description score is strong carries
     * [ScoredManga.matchedByDescription] and its score, so the row can mark what
     * the description decided; the [ManualSearchResult.autoPick] is what
     * [descriptionSearch] would have returned for the same pool, offered first.
     * Chapter totals are the caller's to fill, as in [regularSearchOptions].
     */
    suspend fun descriptionSearchOptions(
        source: Source,
        title: String,
        description: String?,
        currentUrl: String? = null,
        currentAuthor: String? = null,
        currentGenres: List<String>? = null,
        fetchDescription: (suspend (Source, String) -> String?)? = null,
        onQueryOutcome: ((query: String, error: Throwable?) -> Unit)? = null,
    ): ManualSearchResult {
        val pool = descriptionPool(
            source,
            title,
            description,
            fetchDescription,
            onQueryOutcome,
            currentUrl = currentUrl,
            currentAuthor = currentAuthor,
            currentGenres = currentGenres,
            escalate = true,
        )
        val autoPick = pickHybridBest(
            pool.entries,
            source.id,
            title,
            currentUrl,
            currentAuthor,
            currentGenres,
            descriptionScores = pool.descriptionScores,
            fromDescriptionSearch = true,
        )
        val autoUrl = autoPick?.manga?.url
        val options = pool.entries.map { entry ->
            val descScore = pool.descriptionScores[entry.entry.url]
            val byDescription = descScore != null &&
                descScore >= DescriptionSearchPolicy.DESCRIPTION_SIMILARITY_THRESHOLD
            Option(
                scored = if (autoPick != null && autoUrl == entry.entry.url) {
                    autoPick
                } else {
                    ScoredManga(
                        manga = entry.entry.toDomainManga(source.id),
                        similarity = entry.distance,
                        isExactTitle = false,
                        isSingleResult = entry.isSingleResult,
                        descriptionScore = descScore?.takeIf { byDescription },
                        matchedByDescription = byDescription,
                    )
                },
                chapterCount = 0,
            )
        }
        return ManualSearchResult(options = options, autoPick = autoPick)
    }

    /**
     * The fork.79 manual-selector search (the commission of 2026-12-13, switch
     * «Selector automático» OFF): the SAME pipeline as [regularSearch] — search
     * → P6 pre-rating filter → identity + viability gates — but the pass does
     * NOT collapse into one pick per source: every gate-passed survivor comes
     * back as an [Option], so the owner sees the matches already filtered and
     * chooses by hand (he sees the covers; the app does not). The automatic
     * pick still comes back as [autoPick] — the UI offers it first, marked as
     * what the app would have chosen, never silently applied.
     *
     * Chapter totals ride along from the candidate sheet the pass already
     * fetched (the ONE getMangaUpdate per pick the pipeline pays): no new
     * request per option — the commission's cost rule. The rescued
     * description-only candidates join the offer too, with their strict-rule
     * mark; a broken-sheet destination rides with its mark as well and the
     * offer's choice rules decide its selectability (fork.77 correction 4).
     */
    data class Option(
        val scored: ScoredManga,
        val chapterCount: Int,
    )

    data class ManualSearchResult(
        val options: List<Option>,
        val autoPick: ScoredManga?,
    )

    suspend fun regularSearchOptions(
        source: Source,
        title: String,
        currentUrl: String? = null,
        currentAuthor: String? = null,
        currentGenres: List<String>? = null,
        originalDescription: String? = null,
        fetchDescription: (suspend (Source, String) -> String?)? = null,
        onQueryOutcome: ((query: String, error: Throwable?) -> Unit)? = null,
    ): ManualSearchResult {
        val pool = regularPool(source, title, originalDescription, fetchDescription, onQueryOutcome)
        return manualFrom(
            entries = pool.entries,
            rescued = pool.rescued,
            source = source,
            title = title,
            currentUrl = currentUrl,
            currentAuthor = currentAuthor,
            currentGenres = currentGenres,
        )
    }

    /**
     * The shared tail of the manual pass: hands back every P6-relevant survivor
     * as an [Option] with the same score the ON-mode rating gave it, plus the
     * description-rescued candidates marked with the strict rule. The
     * [autoPick] is what [regularSearch] would have returned for the same
     * pool — the UI offers it first so the owner sees what the app would have
     * chosen, never silently applied. Chapter totals are filled by the CALLER
     * per candidate after its getMangaUpdate (the pipeline's ONE fetch per
     * pick); see [mihon.feature.migration.list.MigrationListViewModel].
     */
    private fun manualFrom(
        entries: List<SearchEntry<SManga>>,
        rescued: List<PreRatingFilterPolicy.Rescued<SManga>>,
        source: Source,
        title: String,
        currentUrl: String?,
        currentAuthor: String?,
        currentGenres: List<String>?,
    ): ManualSearchResult {
        val autoPick = pickHybridBest(entries, source.id, title, currentUrl, currentAuthor, currentGenres)
            ?: pickRescued(rescued, source.id)
        val autoUrl = autoPick?.manga?.url
        // A-16: the auto-pick option IS the auto-pick — reusing its
        // ScoredManga keeps exactUnverified and the exact pass's 1.0
        // similarity instead of rebuilding a mark-less copy.
        val options = entries.map { entry ->
            Option(
                scored = if (autoPick != null && !autoPick.matchedByDescription &&
                    autoUrl == entry.entry.url
                ) {
                    autoPick
                } else {
                    ScoredManga(
                        manga = entry.entry.toDomainManga(source.id),
                        similarity = entry.distance,
                        isExactTitle = false,
                        isSingleResult = entry.isSingleResult,
                    )
                },
                chapterCount = 0,
            )
        } + rescued.map { r ->
            Option(
                scored = if (autoPick != null && autoPick.matchedByDescription &&
                    autoUrl == r.entry.url
                ) {
                    autoPick
                } else {
                    ScoredManga(
                        manga = r.entry.toDomainManga(source.id),
                        similarity = 0.9 * r.descriptionScore,
                        isExactTitle = false,
                        matchedByDescription = true,
                        descriptionScore = r.descriptionScore,
                    )
                },
                chapterCount = 0,
            )
        }
        return ManualSearchResult(options = options, autoPick = autoPick)
    }

    /**
     * The rescue's own pick — ONLY when no title survivor exists for this source (see
     * [regularSearch]/[deepSearch]): the description rescue saves an otherwise empty
     * pass; it never displaces a title match. The rescue pair score is the pick's
     * rating (the «comparación de sinopsis» the owner's pipeline orders; the title is
     * why P6 dropped it), reported at the 0.9 x score the per-row description search
     * convention uses for a description-decided pick, and the pick carries the
     * strict-rule marks: [ScoredManga.matchedByDescription] — it never auto-preselects
     * and never joins the bulk run, the user reviews it on the row.
     */
    private fun pickRescued(
        rescued: List<PreRatingFilterPolicy.Rescued<SManga>>,
        sourceId: Long,
    ): ScoredManga? {
        val best = rescued.maxByOrNull { it.descriptionScore } ?: return null
        return ScoredManga(
            best.entry.toDomainManga(sourceId),
            0.9 * best.descriptionScore,
            isExactTitle = false,
            descriptionScore = best.descriptionScore,
            matchedByDescription = true,
        )
    }

    /**
     * Hybrid pick: when exactly one candidate has the same normalized title as the searched one
     * (and a different URL), it wins over the fuzzy best — Levenshtein over raw titles misses
     * case/punctuation variants that normalization collapses and can tie between near-identical
     * entries. This is the same strict discipline the link repairer uses, applied per source over
     * the candidates the fuzzy search already fetched: zero extra network calls. Falls back to the
     * fuzzy best otherwise. Either way the result carries the similarity score so the UI can tell
     * the user how confident the pick was.
     */
    private fun pickHybridBest(
        entries: List<SearchEntry<SManga>>,
        sourceId: Long,
        title: String,
        currentUrl: String?,
        currentAuthor: String?,
        currentGenres: List<String>?,
        descriptionScores: Map<String, Double>? = null,
        fromDescriptionSearch: Boolean = false,
    ): ScoredManga? {
        // currentUrl is a String? — callers pass null only in flows where the exact pass makes
        // no sense (deep search over non-migration screens); the sentinel "" a migration caller
        // uses to keep the pass alive cross-source never matches a real candidate URL.
        if (!currentUrl.isNullOrEmpty() && entries.isNotEmpty()) {
            val candidates = entries.map { it.entry }.distinctBy { it.url }
            // Evidence-aware exact pass (M1): author/genres of the library manga come in
            // explicitly, so a match decided with no evidence on either side is marked
            // exactUnverified instead of silently auto-preselecting.
            val exact = TitleMatcher.findMatchWithEvidence(
                title,
                currentUrl,
                candidates,
                currentAuthor,
                currentGenres,
            )
            if (exact is TitleMatcher.MatchResult.AutoAccept) {
                return ScoredManga(exact.candidate.toDomainManga(sourceId), 1.0, isExactTitle = true)
            }
            if (exact is TitleMatcher.MatchResult.AutoAcceptWithoutEvidence) {
                return ScoredManga(
                    exact.candidate.toDomainManga(sourceId),
                    1.0,
                    isExactTitle = true,
                    exactUnverified = true,
                )
            }
        }
        val best = entries.maxByOrNull { it.distance } ?: return null
        // A description-search pick is decided by the description when its description
        // score is strong — or when it is the search's single result, whose hybrid
        // score may rest on the fetched description alone, so it cannot claim to be a
        // title pick. An exact-title win above is still a title pick.
        val descScore = descriptionScores?.get(best.entry.url)
        val descStrong = descScore != null &&
            descScore >= DescriptionSearchPolicy.DESCRIPTION_SIMILARITY_THRESHOLD
        val byDescription = fromDescriptionSearch && (best.isSingleResult || descStrong)
        return ScoredManga(
            best.entry.toDomainManga(sourceId),
            best.distance,
            isExactTitle = false,
            isSingleResult = best.isSingleResult,
            descriptionScore = descScore?.takeIf { byDescription },
            matchedByDescription = byDescription,
        )
    }

    // Sources aren't main-safe: their default implementations block on the network
    private fun makeSearchAction(source: Source): SearchAction<SManga> = { query ->
        withContext(Dispatchers.IO) {
            val mangas = source.getSearchManga(1, query, source.getFilterList()).mangas
            source.applyEnabledContentFilters(mangas, enabledContentFilters(source.id))
        }
    }
}
