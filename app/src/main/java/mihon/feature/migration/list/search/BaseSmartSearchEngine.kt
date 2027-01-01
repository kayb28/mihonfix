package mihon.feature.migration.list.search

import com.aallam.similarity.NormalizedLevenshtein
import fork.core.search.PreRatingFilterPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.supervisorScope
import tachiyomi.data.source.SourceDescriptionFetcher
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

typealias SearchAction<T> = suspend (String) -> List<T>

abstract class BaseSmartSearchEngine<T>(
    private val extraSearchParams: String? = null,
    protected val eligibleThreshold: Double = MIN_ELIGIBLE_THRESHOLD,
    /**
     * Per-search budget of description sheet fetches, shared by every pass that
     * fetches candidate descriptions (the P6 rescue here, the description search
     * in the subclass). The default is the standing budget
     * ([SourceDescriptionFetcher.MAX_FETCHES_PER_PAGE]); a caller whose flow the
     * owner exempted from the count cap (migrar uno, 2026-12-31) passes
     * [Int.MAX_VALUE] — the fetcher's own gate and timeout still bound each fetch.
     */
    protected val descriptionFetchBudget: Int = SourceDescriptionFetcher.MAX_FETCHES_PER_PAGE,
) {
    protected val normalizedLevenshtein = NormalizedLevenshtein()

    protected abstract fun getTitle(result: T): String

    /**
     * Fetches candidates for every query and ranks them by [calculateDistance], dropping entries
     * below [eligibleThreshold]. A single query with a single candidate is scored like any
     * other candidate (fix of 2026-12-17: the legacy auto-accept assigned it distance 1.0
     * WITHOUT comparing titles, and the bulk selector crowned unrelated works whose only
     * merit was a high chapter count — the device evidence lives in the selection report
     * of that date); [SearchEntry.isSingleResult] still records the circumstance for the
     * UI and the report. [calculateDistance] is suspend so a subclass can fetch a detail
     * (a description) while scoring.
     *
     * Exposed so subclasses can post-process the ranked candidates — e.g. the hybrid exact-match
     * pass in [SmartSourceSearchEngine] — without re-fetching anything.
     *
     * [onQueryOutcome] is a record-only ear (the owner's commission of 2026-12-17, for
     * the unresponsive-sources report): it hears each query's outcome — the failure
     * the catch below swallows, or null when the query produced its candidates — and
     * it never changes what this function returns. Before it existed, a source whose
     * queries ALL failed was indistinguishable from one that answered with nothing.
     */
    protected suspend fun rankedCandidates(
        searchAction: SearchAction<T>,
        queries: List<String>,
        calculateDistance: suspend (T) -> Double,
        onQueryOutcome: ((query: String, error: Throwable?) -> Unit)? = null,
    ): List<SearchEntry<T>> {
        return supervisorScope {
            queries.distinct().map { query ->
                async(Dispatchers.IO) {
                    try {
                        val builtQuery = if (!extraSearchParams.isNullOrBlank()) {
                            "$query $extraSearchParams"
                        } else {
                            query
                        }

                        val candidates = searchAction(builtQuery)
                        // Single query returning a single candidate: it is scored by
                        // calculateDistance like every other candidate (fix of 2026-12-17 —
                        // the legacy auto-accept kept it at distance 1.0 unscored); the flag
                        // only records WHY it stands alone, so the UI can say "only result".
                        val singleResult = queries.distinct().size <= 1 && candidates.size <= 1
                        val entries = candidates
                            .map {
                                SearchEntry(it, calculateDistance(it), isSingleResult = singleResult)
                            }
                            .filter { it.distance >= eligibleThreshold }
                        onQueryOutcome?.invoke(query, null)
                        entries
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // One failed query loses only itself (fork.85): the description
                        // search fires up to six queries per source, and collecting with
                        // await() used to rethrow the first failure, so a single flaky
                        // request discarded the whole source — candidates its other
                        // queries had already found included. The source now answers
                        // with whatever its surviving queries produced, possibly nothing.
                        onQueryOutcome?.invoke(query, e)
                        emptyList()
                    }
                }
            }
                .flatMap { it.await() }
                // FIJO-245: duplicates keep the best-scored copy.
                .groupBy { it.entry }
                .values.map { copies -> copies.maxBy { it.distance } }
        }
    }

    /**
     * The bulk-migration pipeline (the owner's order, 2026-12-12): search → filter →
     * rate. Each query's response runs through the fork.75 criterion — [PreRatingFilterPolicy],
     * P6's adaptive-quorum title filter with the description rescue — BEFORE any
     * rating: what it discards is never rated (the old flow scored whole catalogues
     * ficha by ficha) and never generates an extra request. The rating itself stays
     * post-search: it fires on each query's survivors the moment that query answers,
     * without waiting for the other queries of the search.
     *
     * The survivors come back split, because they are NOT the same thing:
     *
     * - [RankedPool.entries]: the P6-relevant candidates, rated by [calculateDistance]
     *   exactly as [rankedCandidates] always did (a query's single result is scored
     *   like any other candidate since the fix of 2026-12-17, same eligible
     *   threshold) — the callers that only consume entries keep their behaviour
     *   bit a bit;
     * - [RankedPool.rescued]: the candidates P6 dropped but the description saved. The
     *   rescue pair score is their rating («comparación de sinopsis» — the title is
     *   why P6 dropped them), and the caller must carry them MARKED: a
     *   description-only hit never auto-selects nor joins the bulk run (strict rule).
     *   [originalDescription] is the library work's synopsis; when it is null or blank
     *   (the link repairer passes none) the rescue cannot decide anything and the
     *   undecided stay dropped — the P6 title filter alone still runs, it costs nothing.
     *
     * Relevance is judged by the RAW query, not the built one: the extra search params
     * are facets, not title words, and must not tighten the quorum. The undecided
     * description fetches (only candidates P6 dropped, only when their description did
     * not come with the response) share ONE [descriptionFetchBudget] across the whole
     * search — the standing [SourceDescriptionFetcher.MAX_FETCHES_PER_PAGE] unless the
     * caller's flow is exempt from the count cap — and the global fetcher keeps
     * throttling (3 in flight, LRU cache).
     */
    protected suspend fun filteredRankedCandidates(
        searchAction: SearchAction<T>,
        queries: List<String>,
        calculateDistance: suspend (T) -> Double,
        description: (T) -> String?,
        originalDescription: String?,
        transliterate: (String) -> String = { it },
        fetchDescription: (suspend (T) -> String?)? = null,
        onQueryOutcome: ((query: String, error: Throwable?) -> Unit)? = null,
    ): RankedPool<T> = supervisorScope {
        val fetchBudget = AtomicInteger(descriptionFetchBudget)
        val perQuery = queries.distinct().map { query ->
            async(Dispatchers.IO) {
                try {
                    val builtQuery = if (!extraSearchParams.isNullOrBlank()) {
                        "$query $extraSearchParams"
                    } else {
                        query
                    }
                    val rawCandidates = searchAction(builtQuery)
                    val outcome = PreRatingFilterPolicy.filter(
                        query = query,
                        candidates = rawCandidates,
                        originalDescription = originalDescription,
                        title = ::getTitle,
                        description = description,
                        transliterate = transliterate,
                        fetchDescription = fetchDescription,
                        fetchBudget = fetchBudget,
                    )
                    // A-13: single-result counts RAW results, not P6
                    // survivors — 30 fichas -> 1 survivor is not «only result».
                    // FIJO-245-03: distinct queries, not the raw list with repeats.
                    val singleResult = queries.distinct().size <= 1 && rawCandidates.size <= 1
                    val entries = outcome.relevant
                        .map {
                            SearchEntry(it, calculateDistance(it), isSingleResult = singleResult)
                        }
                        .filter { it.distance >= eligibleThreshold }
                    onQueryOutcome?.invoke(query, null)
                    entries to outcome.rescued
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Same rule as rankedCandidates (fork.85): a failed query
                    // contributes an empty pool slice instead of failing the
                    // source's whole search. The record-only ear still hears
                    // the failure (see rankedCandidates) — the report of
                    // sources that did not answer is built from exactly this.
                    onQueryOutcome?.invoke(query, e)
                    emptyList<SearchEntry<T>>() to emptyList<PreRatingFilterPolicy.Rescued<T>>()
                }
            }
        }
            .map { it.await() }
        // A-15: same candidate from several queries enters once, so it
        // cannot repeat score/fetch work or consume budget twice.
        val dedupedEntries = perQuery.flatMap { it.first }
            .groupBy { it.entry }.values.map { it.maxBy { e -> e.distance } }
        val entrySet = dedupedEntries.map { it.entry }.toSet()
        RankedPool(
            entries = dedupedEntries,
            // FIJO-245-03: a candidate already in entries never also
            // appears in rescued — one pool per candidate.
            rescued = perQuery.flatMap { it.second }
                .filter { it.entry !in entrySet }
                .groupBy { it.entry }.values.map { it.maxBy { e -> e.descriptionScore } },
        )
    }

    protected fun cleanDeepSearchTitle(title: String): String {
        val preTitle = title.lowercase(Locale.getDefault())

        // Remove text in brackets
        var cleanedTitle = removeTextInBrackets(preTitle, true)
        if (cleanedTitle.length <= 5) { // Title is suspiciously short, try parsing it backwards
            cleanedTitle = removeTextInBrackets(preTitle, false)
        }

        // Strip chapter reference RU
        cleanedTitle = cleanedTitle.replace(chapterRefCyrillicRegexp, " ").trim()

        // Strip non-special characters
        val cleanedTitleEng = cleanedTitle.replace(titleRegex, " ")

        // Do not strip foreign language letters if cleanedTitle is too short
        cleanedTitle = if (cleanedTitleEng.length <= 5) {
            cleanedTitle.replace(titleCyrillicRegex, " ")
        } else {
            cleanedTitleEng
        }

        // Strip splitters and consecutive spaces
        cleanedTitle = cleanedTitle.trim().replace(" - ", " ").replace(consecutiveSpacesRegex, " ").trim()

        return cleanedTitle
    }

    private fun removeTextInBrackets(text: String, readForward: Boolean): String {
        val openingChars = if (readForward) "([<{" else ")]}>"
        val closingChars = if (readForward) ")]}>" else "([<{"
        var depth = 0

        return buildString {
            for (char in (if (readForward) text else text.reversed())) {
                when (char) {
                    in openingChars -> depth++
                    in closingChars -> if (depth > 0) depth-- // Avoid depth going negative on mismatched closing
                    else -> if (depth == 0) {
                        // If reading backward, the result is reversed, so prepend
                        if (readForward) append(char) else insert(0, char)
                    }
                }
            }
        }
    }

    protected fun getDeepSearchQueries(cleanedTitle: String): List<String> {
        // A-19: "".split(" ") is [""] — the old isEmpty guard never
        // fired and a blank title generated an empty query.
        if (cleanedTitle.isBlank()) return emptyList()
        val splitCleanedTitle = cleanedTitle.split(" ").filter { it.isNotBlank() }
        val splitSortedByLargest = splitCleanedTitle.sortedByDescending { it.length }
        if (splitCleanedTitle.isEmpty()) return emptyList()

        // Search cleaned title
        // Search two largest words
        // Search largest word
        // Search first two words
        // Search first word
        val searchQueries = listOf(
            listOf(cleanedTitle),
            splitSortedByLargest.take(2),
            splitSortedByLargest.take(1),
            splitCleanedTitle.take(2),
            splitCleanedTitle.take(1),
        )

        return searchQueries
            .map { it.joinToString(" ").trim() }
            .filter { it.isNotBlank() }
            .distinct()
    }

    companion object {
        const val MIN_ELIGIBLE_THRESHOLD = 0.4

        // Unicode-aware, like TitleMatcher now is: the old [a-zA-Z0-9- ] strip dropped whole
        // CJK/Cyrillic tails, so "Tokyo Revengers 特別編" and "Tokyo Revengers 番外編" both cleaned
        // to "tokyo revengers" and scored as identical fuzzy candidates. The short-title fallback
        // below becomes a no-op for those titles, which is fine — nothing needs recovering.
        private val titleRegex = Regex("[^\\p{L}\\p{Nd}\\- ]")
        private val titleCyrillicRegex = Regex("[^\\p{L}0-9- ]")
        private val consecutiveSpacesRegex = Regex(" +")
        private val chapterRefCyrillicRegexp = Regex("""((- часть|- глава) \d*)""")
    }
}

data class SearchEntry<T>(
    val entry: T,
    val distance: Double,
    /**
     * True when this candidate was the single result of a single query. Since the fix
     * of 2026-12-17 its [distance] is a real title score like any other candidate's;
     * the flag only records the circumstance, for the UI and the selection report.
     * (Before the fix it marked the legacy auto-accept: distance 1.0 without scoring.)
     */
    val isSingleResult: Boolean = false,
)

/**
 * The pre-rating survivors of one search, split by what saved them (see
 * [BaseSmartSearchEngine.filteredRankedCandidates]): the P6-relevant candidates in
 * [entries] — rated by title as always — and the description-rescued in [rescued],
 * whose rating IS the rescue pair score, to be carried MARKED (a description-only hit
 * never auto-selects nor joins the bulk run — the strict rule).
 */
data class RankedPool<T>(
    val entries: List<SearchEntry<T>>,
    val rescued: List<PreRatingFilterPolicy.Rescued<T>>,
)
