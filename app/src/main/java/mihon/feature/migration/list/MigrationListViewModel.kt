package mihon.feature.migration.list

import androidx.annotation.FloatRange
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metrox.viewmodel.ManualViewModelAssistedFactory
import dev.zacsweers.metrox.viewmodel.ManualViewModelAssistedFactoryKey
import eu.kanade.domain.manga.model.copyFrom
import eu.kanade.domain.manga.model.toSManga
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.network.FallbackEngineLog
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.getNameForMangaInfo
import fork.core.migration.ChapterDifferencePolicy
import fork.core.migration.ChapterPreferencePolicy
import fork.core.migration.ManualSelectionPolicy
import fork.core.migration.MigrationRunGate
import fork.core.migration.MigrationRunLogEntry
import fork.core.migration.RowMigrationGate
import fork.core.migration.SelectionCandidate
import fork.core.migration.SelectionEntry
import fork.core.migration.SelectionReport
import fork.core.network.FallbackHostRecord
import fork.core.search.SourceFailureClassifier
import fork.core.search.UnresponsiveSource
import fork.core.search.UnresponsiveSourcesData
import fork.core.search.UnresponsiveSourcesReport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import logcat.LogPriority
import mihon.domain.migration.usecases.MigrateMangaUseCase
import mihon.domain.source.interactor.UpdateMangaFromRemote
import mihon.feature.migration.list.models.MigratingManga
import mihon.feature.migration.list.models.MigratingManga.SearchResult
import mihon.feature.migration.list.search.ScoredManga
import mihon.feature.migration.list.search.SmartSourceSearchEngine
import mihon.feature.migration.repair.MetadataMatcher
import tachiyomi.core.common.util.system.logcat
import tachiyomi.data.source.SourceDescriptionFetcher
import tachiyomi.domain.chapter.interactor.GetChapterSummaryByMangaId
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@AssistedInject
class MigrationListViewModel(
    @Assisted mangaIds: Collection<Long>,
    @Assisted extraSearchQuery: String?,
    private val preferences: SourcePreferences,
    private val sourceManager: SourceManager,
    private val getManga: GetManga,
    private val networkToLocalManga: NetworkToLocalManga,
    private val getChapterSummaryByMangaId: GetChapterSummaryByMangaId,
    private val migrateManga: MigrateMangaUseCase,
    private val updateMangaFromRemote: UpdateMangaFromRemote,
    private val descriptionFetcher: SourceDescriptionFetcher,
    private val networkHelper: NetworkHelper,
) : ViewModel() {

    val state: StateFlow<MigrationListViewModel.State>
        field = MutableStateFlow<MigrationListViewModel.State>(State())

    /**
     * fork.84: which row's «Ver opciones» sheet is open, null when none. Held in
     * the ViewModel instead of the screen's `remember` so previewing a candidate
     * (fork.83: push MangaScreen) and coming back does not lose it — the
     * ViewModel survives the navigation, the screen's composition does not, and
     * the sheet used to close on return, forcing a second tap on «Ver opciones».
     */
    val optionsSheetMangaId: StateFlow<Long?>
        field = MutableStateFlow<Long?>(null)

    /**
     * fork.86 (Bloque B): rows whose on-demand options collection is already
     * running, so a second tap on «Ver opciones» does not pay the fan-out twice.
     */
    private val optionsCollectionsInFlight: MutableSet<Long> =
        Collections.newSetFromMap(ConcurrentHashMap())

    /**
     * The selection report's raw material (the owner's commission of
     * 2026-12-16): per title, the candidates the winner comparison judged in
     * its last pass and the marks it used, so the selector can say what it
     * based each score on. Recording only — nothing here feeds a decision.
     * Titles search in parallel, so the map is concurrent; a re-run of a row
     * replaces its entry.
     */
    private val selectionEntries = ConcurrentHashMap<Long, SelectionEntry>()

    /**
     * The per-source query outcomes of this session's automatic passes, for
     * the unresponsive-sources report (the owner's commission of 2026-12-17).
     * Until now a source whose queries ALL failed was invisible here: the
     * engine swallowed each failure and the source read as «answered with
     * nothing». Recording only — nothing here feeds a decision either.
     */
    private val sourceOutcomeLogs = ConcurrentHashMap<Long, SourceOutcomeLog>()

    private class SourceOutcomeLog(val sourceName: String) {
        val attempted = AtomicInteger(0)
        val failed = AtomicInteger(0)

        @Volatile
        var lastError: Throwable? = null

        fun record(error: Throwable?) {
            attempted.incrementAndGet()
            if (error != null) {
                failed.incrementAndGet()
                lastError = error
            }
        }

        /** True when at least one query answered — even with zero results. */
        val responded: Boolean get() = attempted.get() > failed.get()
    }

    private fun outcomeLog(source: Source): SourceOutcomeLog =
        sourceOutcomeLogs.computeIfAbsent(source.id) { SourceOutcomeLog(source.name) }

    // Registro del motor (2026-12-18): the engine record's snapshot at this
    // run's start and when it started; the run's engine report is the cut
    // between the baseline and the record at share time.
    @Volatile
    private var engineBaseline: List<FallbackHostRecord> = emptyList()

    @Volatile
    private var engineRunStartMs: Long = 0L

    @Volatile
    private var selectionPrioritizeByChapters: Boolean = false

    @Volatile
    private var selectionDeepSearchMode: Boolean = false

    fun openOptionsSheet(mangaId: Long) {
        optionsSheetMangaId.update { mangaId }
    }

    fun closeOptionsSheet() {
        optionsSheetMangaId.update { null }
    }

    @AssistedFactory
    @ManualViewModelAssistedFactoryKey
    @ContributesIntoMap(AppScope::class)
    interface Factory : ManualViewModelAssistedFactory {
        fun create(mangaIds: Collection<Long>, extraSearchQuery: String?): MigrationListViewModel
    }

    private val smartSearchEngine = SmartSourceSearchEngine(
        extraSearchQuery,
        preferences::enabledContentFilterIds,
        preferences.migrationSimilarityThresholdSanitized() / 100.0,
    )

    private companion object {
        /**
         * The titles-in-flight cap of the bulk-migration run (fork.77, the owner's
         * device case: 3 titles, 3+ minutes, 0 completed — the titles ran one by
         * one). Ten mirrors the per-title source fan-out the run already had
         * (Semaphore(5) over the sources) without turning the run into a burst: the
         * per-title request pattern each source sees is unchanged, only MORE
         * titles' searches overlap in time.
         */
        const val MIGRATION_TITLES_IN_FLIGHT = 10
        const val GLOBAL_SEARCH_IN_FLIGHT = 10
        const val PER_SOURCE_IN_FLIGHT = 2
    }

    val items
        inline get() = state.value.items

    private val hideUnmatched = preferences.migrationHideUnmatched.get()
    private val hideWithoutUpdates = preferences.migrationHideWithoutUpdates.get()

    /**
     * The fork.79 commission (2026-12-13): with the «Selector automático»
     * switch OFF the pass searches and filters exactly as today — but it does
     * NOT auto-select; each resolved title offers its already-filtered matches
     * («Ver opciones») and the owner chooses one by hand. Read once at
     * ViewModel birth, like the other migration preferences.
     */
    private val manualSelector = !preferences.migrationAutoSelector.get()

    // fork.84: the «Pasada solo por descripción» switch, read once at ViewModel
    // birth like the selector above — this ViewModel is created per migration run.
    private val descriptionOnlyPass = preferences.migrationDescriptionOnlyPass.get()

    private val navigateBackChannel = Channel<Unit>()
    val navigateBackEvent = navigateBackChannel.receiveAsFlow()

    private var migrateJob: Job? = null

    // A-2: one bulk run at a time. Cancelling does not release the gate;
    // only the run's own finally does, after it has fully unwound, so a
    // new run can never overlap the cancelled one.
    private val migrateGate = MigrationRunGate()

    // A-6: per-row exclusion shared by bulk and migrateNow.
    private val rowMigrationGate = RowMigrationGate()

    // A-8: amplification cap shared by every title pass. Before, each of
    // up to 10 titles held its own Semaphore(5): up to 50 concurrent
    // searchSource calls and one source could receive 10 at once. Now a
    // global cap plus a per-source cap bound both dimensions.
    private val globalSearchSemaphore = Semaphore(GLOBAL_SEARCH_IN_FLIGHT)

    // FIJO-245: striped per-source semaphores (bounded map) acquired
    // BEFORE the global one, so a queued source never holds a global
    // permit hostage (head-of-line blocking).
    private val perSourceSemaphores = Array(64) { Semaphore(PER_SOURCE_IN_FLIGHT) }

    private suspend fun <T> withSourceSearchPermit(source: Source, block: suspend () -> T): T =
        perSourceSemaphores[(source.id.hashCode() and Int.MAX_VALUE) % perSourceSemaphores.size]
            .withPermit {
                globalSearchSemaphore.withPermit { block() }
            }

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val manga = mangaIds
                .map {
                    async {
                        val manga = getManga.await(it) ?: return@async null
                        val chapterInfo = getChapterInfo(it)
                        MigratingManga(
                            manga = manga,
                            chapterCount = chapterInfo.chapterCount,
                            latestChapter = chapterInfo.latestChapter,
                            source = sourceManager.getOrStub(manga.source).getNameForMangaInfo(),
                            parentContext = viewModelScope.coroutineContext,
                        )
                    }
                }
                .awaitAll()
                .filterNotNull()
            state.update { it.copy(items = manga) }
            runMigrations(manga)
        }
    }

    private suspend fun getChapterInfo(id: Long) = getChapterSummaryByMangaId.await(id).let { summary ->
        ChapterInfo(
            latestChapter = summary.latestChapterNumber,
            chapterCount = summary.chapterCount.toInt(),
        )
    }

    private suspend fun Manga.toSuccessSearchResult(
        similarity: Double? = null,
        isExactTitle: Boolean = false,
        exactUnverified: Boolean = false,
        isSingleResult: Boolean = false,
        metadataVerdict: MetadataMatcher.MetadataVerdict? = null,
        chaptersBehind: Int? = null,
        matchedByDescription: Boolean = false,
        destinationSheetBroken: Boolean = false,
        /**
         * fork.81 correction 1: the chapter total the offer already measured
         * from the fetched sheet (candidateUpdate.chapters). When null the
         * old DB read stays — callers without a fetched sheet keep working.
         */
        chaptersFromFetchedSheet: Int? = null,
    ): SearchResult.Success {
        val chapterInfo = getChapterInfo(id)
        val source = sourceManager.getOrStub(source).getNameForMangaInfo()
        return SearchResult.Success(
            manga = this,
            chapterCount = chaptersFromFetchedSheet ?: chapterInfo.chapterCount,
            latestChapter = chapterInfo.latestChapter,
            source = source,
            similarity = similarity,
            isExactTitle = isExactTitle,
            exactUnverified = exactUnverified,
            isSingleResult = isSingleResult,
            metadataVerdict = metadataVerdict,
            chaptersBehind = chaptersBehind,
            matchedByDescription = matchedByDescription,
            destinationSheetBroken = destinationSheetBroken,
        )
    }

    private suspend fun migrationSources(): List<Source> {
        val sourceIds = preferences.eligibleMigrationSourceIds(preferences.migrationSources.get())
        return sourceIds.mapNotNull { sourceManager.get(it) }
    }

    private suspend fun runMigrations(mangas: List<MigratingManga>) {
        // Registro del motor (2026-12-18): the run's baseline — the engine
        // log's run report is the difference between this snapshot and the
        // record at share time, so it covers the initial pass and any retry
        // the owner runs on this screen, and nothing from before the run.
        engineBaseline = FallbackEngineLog.snapshot(networkHelper)
        engineRunStartMs = System.currentTimeMillis()
        val sources = migrationSources()
        if (sources.isEmpty()) {
            mangas.forEach { it.searchResult.value = SearchResult.NotFound }
            state.update { it.copy(finishedCount = mangas.size, noEligibleSources = true) }
            return
        }

        // fork.77 (the owner's device case, 2026-12-12: 3 titles, 3+ minutes, 0
        // completed): runMigrations used to walk the titles ONE BY ONE, so the
        // run's wall time was the SUM of the titles — each already waiting on its
        // slowest source. The titles now fly in bounded batches of
        // MIGRATION_TITLES_IN_FLIGHT: a slow title no longer blocks the ones
        // behind it, and the per-title source semaphore (5) plus the migration
        // pacing each title already keeps mean no burst the sources did not see —
        // the cap bounds the ADDITIONAL in-flight titles, the per-title request
        // pattern is unchanged, so the requests the sources see stay the same.
        val titlesSemaphore = Semaphore(MIGRATION_TITLES_IN_FLIGHT)
        coroutineScope {
            mangas.map { manga ->
                async {
                    titlesSemaphore.withPermit {
                        if (!currentCoroutineContext().isActive) return@withPermit
                        if (manga.manga.id !in state.value.mangaIds) return@withPermit
                        // fork.79: the switch OFF routes the pass to the manual flow —
                        // same search and filter, no auto-selection; the ON mode keeps
                        // the exact current behaviour (trazabilidad fork.77 intacta).
                        // fork.84: the description-only pass overrides the
                        // dispatch — every title runs the description search
                        // from the start, whichever selector mode is set. Its
                        // matches land marked (matchedByDescription) and never
                        // join the bulk run, as the per-row pass already does.
                        if (descriptionOnlyPass) {
                            runSearch(manga, sources, byDescription = true)
                        } else if (manualSelector) {
                            runSearchManual(manga, sources)
                        } else {
                            runSearch(manga, sources)
                        }
                    }
                }
            }
                .awaitAll()
        }
    }

    /**
     * Searches one manga across [sources] and reports the outcome on it. A source that throws
     * (network down, source error) is logged and remembered. The labels tell the truth
     * (fork.85): the item lands on [SearchResult.Error] — visible, with a retry — only when
     * EVERY source failed, a real outage; when at least one source answered and none matched,
     * the item lands on [SearchResult.NotFound], even if other sources failed along the way.
     * The old rule (any single failure + no match = Error) made "Error" the usual face of
     * "not found" at the owner's scale, where some source always fails. Reused by
     * [retrySearch] so a failed pass runs the exact same code as the initial one.
     */
    private suspend fun runSearch(manga: MigratingManga, sources: List<Source>, byDescription: Boolean = false) {
        if (manga.searchResult.value != SearchResult.Searching) return
        if (!manga.migrationScope.isActive) return

        val prioritizeByChapters = preferences.migrationPrioritizeByChapters.get()
        val deepSearchMode = preferences.migrationDeepSearchMode.get()

        // The chapter-count cache of this title's pass (the owner's order, point 4): the
        // library work's count is read ONCE per search instead of once per surviving
        // source. Bounded fetching stays: counts are only ever paid for the filter and
        // rating survivors (the picks — one getMangaUpdate each inside searchSource),
        // never for a catalogue.
        val originalChapterCount = getChapterInfo(manga.manga.id).chapterCount

        // A-20: mutated from parallel children — atomic, never stale.
        val searchHadError = AtomicBoolean(false)
        val searchAnswered = AtomicBoolean(false)
        // The candidates the winner comparison actually judged, kept for the
        // selection report (the owner's commission of 2026-12-16: the selector
        // must say what it based each score on). Filled by whichever branch
        // runs; the winner is one of them (or the rescued hit beside them).
        var judged: List<Pair<ScoredManga, ChapterInfo>> = emptyList()
        val result = try {
            manga.migrationScope.async {
                if (prioritizeByChapters) {
                    sources.map { source ->
                        async innerAsync@{
                            withSourceSearchPermit(source) {
                                try {
                                    searchSource(
                                        manga.manga,
                                        source,
                                        deepSearchMode,
                                        originalChapterCount,
                                        byDescription,
                                        trackOutcome = true,
                                    ).also { searchAnswered.set(true) }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    logcat(LogPriority.WARN, e) {
                                        "Source ${source.id} search failed for ${manga.manga.id}"
                                    }
                                    searchHadError.set(true)
                                    // A failure that escaped the engine's own
                                    // per-query catches still counts as one
                                    // failed attempt of this source's pass.
                                    outcomeLog(source).record(e)
                                    null
                                }
                            }
                        }
                    }
                        .mapNotNull { it.await() }
                        .also { judged = it }
                        // The winner among the already-rated, eligible candidates —
                        // ChapterPreferencePolicy (pure, ADR-001), tiers strictest first:
                        // 1. a title match never loses to a description rescue (it saves
                        // an empty pass, it does not compete); 2. with the option ON —
                        // this branch — the most complete mirror wins over ALL the
                        // eligible candidates, the exact-title match included (fork.77:
                        // a fuller mirror DOES steal it from an exact one with fewer
                        // chapters) — an unknown or zero count ranks as 0 and NEVER
                        // discards: a candidate whose chapter fetch failed used to be
                        // dropped here, now it falls to the current order below;
                        // 3-4. similarity and the furthest-ahead chapter — the order
                        // the migration always used, intact, as the fallback for ties
                        // and missing counts. (The exact-title tier speaks only with
                        // the option OFF, in the branch below.)
                        .let { candidates ->
                            ChapterPreferencePolicy.collectWinner(
                                candidates = candidates,
                                isExactTitle = { it.first.isExactTitle },
                                matchedByDescription = { it.first.matchedByDescription },
                                chapterCount = { it.second.chapterCount },
                                similarity = { it.first.similarity },
                                latestChapter = { it.second.latestChapter },
                                preferMostChapters = true,
                            )
                        }
                } else {
                    // fork.77, the order of criteria the owner set (2026-12-12): the
                    // criteria the user chose run over ALL the eligible candidates —
                    // the exact match included — BEFORE anything auto-selects.
                    // fork.84 (the owner's order, 2026-12-14): this branch used to
                    // walk the sources ONE BY ONE, cutting the pass short only on
                    // an exact-title hit; without one, a title paid the full
                    // serial round of every source while the manual mode and the
                    // chapters branch already flew 5 at a time on the same
                    // search. It now collects every source's pick in parallel,
                    // like the branch above. The exact match stays protected by
                    // ChapterPreferencePolicy itself (its first tier: an exact
                    // match never loses), not by the early exit — the declared
                    // cost is the requests that exit used to save, and the
                    // semaphore keeps the per-source pressure at the level the
                    // other passes already apply.
                    val hits = sources.map { source ->
                        async {
                            withSourceSearchPermit(source) {
                                try {
                                    searchSource(
                                        manga.manga,
                                        source,
                                        deepSearchMode,
                                        originalChapterCount,
                                        byDescription,
                                        trackOutcome = true,
                                    ).also { searchAnswered.set(true) }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    logcat(LogPriority.WARN, e) {
                                        "Source ${source.id} search failed for ${manga.manga.id}"
                                    }
                                    searchHadError.set(true)
                                    // A failure that escaped the engine's own
                                    // per-query catches still counts as one
                                    // failed attempt of this source's pass.
                                    outcomeLog(source).record(e)
                                    null
                                }
                            }
                        }
                    }
                        .map { it.await() }
                    // Awaiting in list order preserves the source order, so the
                    // rescued pick below is the same one the serial pass kept:
                    // a description-rescued pick never displaces a title match
                    // (the strict rule) — it rides separately and is only
                    // returned when no source produced a title match at all. It
                    // lands on the row MARKED (matchedByDescription) and never
                    // joins the bulk run.
                    val titleHits = hits.filterNotNull().filter { !it.first.matchedByDescription }
                    val rescuedHit = hits.filterNotNull().firstOrNull { it.first.matchedByDescription }
                    // The report's table for this branch: the title hits the
                    // comparison judged, plus the rescued hit it could fall
                    // back to (disjoint by construction — the rescue is the
                    // first description hit, the title hits exclude them).
                    judged = titleHits + listOfNotNull(rescuedHit)
                    ChapterPreferencePolicy.collectWinner(
                        candidates = titleHits,
                        isExactTitle = { it.first.isExactTitle },
                        matchedByDescription = { it.first.matchedByDescription },
                        chapterCount = { it.second.chapterCount },
                        similarity = { it.first.similarity },
                        latestChapter = { it.second.latestChapter },
                        // This way runs when the chapter criterion is OFF: the
                        // policy then falls back to the pre-fork.77 order, where
                        // the exact match never loses.
                        preferMostChapters = false,
                    ) ?: rescuedHit
                }
            }
                .await()
        } catch (_: CancellationException) {
            return
        }

        recordSelection(
            manga,
            sources,
            originalChapterCount,
            judged,
            result,
            prioritizeByChapters,
            deepSearchMode,
            byDescription,
        )

        if (result != null && result.first.manga.thumbnailUrl == null) {
            try {
                updateMangaFromRemote(result.first.manga, fetchDetails = true, manualFetch = true).getOrThrow().manga
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }

        manga.searchResult.value = when {
            result != null -> {
                val (scored, _) = result
                scored.manga.toSuccessSearchResult(
                    scored.similarity,
                    scored.isExactTitle,
                    scored.exactUnverified,
                    scored.isSingleResult,
                    scored.metadataVerdict,
                    scored.chaptersBehind,
                    scored.matchedByDescription,
                    scored.destinationSheetBroken,
                )
            }
            searchHadError.get() && !searchAnswered.get() -> SearchResult.Error
            else -> SearchResult.NotFound
        }

        // "Hide unmatched" only hides clean misses: an errored search is not a "no match", and
        // hiding it would take the retry away with it.
        if (result == null && !(searchHadError.get() && !searchAnswered.get()) && hideUnmatched) {
            removeManga(manga)
        }
        if (result != null &&
            hideWithoutUpdates &&
            (result.second.latestChapter ?: 0.0) <= (manga.latestChapter ?: 0.0)
        ) {
            removeManga(manga)
        }

        updateMigrationProgress()
    }

    /**
     * Records one title's judged table for the selection report: the
     * candidates the winner comparison saw, with the marks it used, and which
     * of them it crowned ([winner] is one of [judged] by reference, or null
     * when the pass produced no pick). The preferences that governed the pass
     * ride along at run level — a crowning is only explainable against the
     * rules that were active when it happened.
     */
    private fun recordSelection(
        manga: MigratingManga,
        sources: List<Source>,
        originalChapterCount: Int,
        judged: List<Pair<ScoredManga, ChapterInfo>>,
        winner: Pair<ScoredManga, ChapterInfo>?,
        prioritizeByChapters: Boolean,
        deepSearchMode: Boolean,
        byDescription: Boolean,
    ) {
        selectionPrioritizeByChapters = prioritizeByChapters
        selectionDeepSearchMode = deepSearchMode
        val sourceNames = sources.associate { it.id to it.name }
        selectionEntries[manga.manga.id] = SelectionEntry(
            originalTitle = manga.manga.title,
            originSource = manga.source,
            originalChapterCount = originalChapterCount,
            byDescription = byDescription,
            candidates = judged.map { (scored, info) ->
                SelectionCandidate(
                    sourceName = sourceNames[scored.manga.source] ?: scored.manga.source.toString(),
                    title = scored.manga.title,
                    similarity = scored.similarity,
                    isExactTitle = scored.isExactTitle,
                    isSingleResult = scored.isSingleResult,
                    exactUnverified = scored.exactUnverified,
                    matchedByDescription = scored.matchedByDescription,
                    destinationSheetBroken = scored.destinationSheetBroken,
                    chapterCount = info.chapterCount,
                    latestChapter = info.latestChapter,
                    chaptersBehind = scored.chaptersBehind,
                    isWinner = winner != null && scored === winner.first,
                )
            },
        )
    }

    /** The shareable selection report of the passes recorded so far. */
    fun buildSelectionReport(): String = SelectionReport.render(
        entries = selectionEntries.values.toList(),
        prioritizeByChapters = selectionPrioritizeByChapters,
        deepSearchMode = selectionDeepSearchMode,
    )

    /** The shareable engine log of THIS run only (see [runMigrations]' baseline). */
    fun buildRunEngineReport(): String = FallbackEngineLog.runReport(
        networkHelper = networkHelper,
        baseline = engineBaseline,
        runStartMs = engineRunStartMs,
        flowLabel = "migrar varios",
    )

    /**
     * The shareable report of the sources that did not answer in this
     * session's automatic passes: a source is listed only when EVERY query
     * made at it failed (one single answer, even an empty one, counts as
     * responding). This flow has no calm second pass, so «al final» is when
     * the search's crowd finished — the report says so itself.
     */
    fun buildUnresponsiveReport(): String {
        val logs = sourceOutcomeLogs.values.filter { it.attempted.get() > 0 }
        val unresponsive = logs
            .filter { !it.responded }
            .sortedBy { it.sourceName }
            .map { log ->
                val error = log.lastError
                UnresponsiveSource(
                    sourceName = log.sourceName,
                    failure = SourceFailureClassifier.classify(
                        error?.let { it::class.java.name }.orEmpty(),
                        error?.message,
                    ),
                    attempts = log.attempted.get(),
                    failedAttempts = log.failed.get(),
                )
            }
        return UnresponsiveSourcesReport.render(
            UnresponsiveSourcesData(
                flowLabel = "migrar varios",
                queryLabel = "corrida de ${items.size} títulos",
                generatedAt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date()),
                consulted = logs.size,
                responded = logs.count { it.responded },
                rescuedInCalmPass = null,
                unresponsive = unresponsive,
            ),
        )
    }

    /**
     * Re-runs the search of an item whose previous pass ended in
     * [SearchResult.Error]. fork.84: the fused menu also offers it in
     * «elige el destino», where it re-runs the row's own pass (the manual flow
     * included, per the run's mode) and drops the stale offer the row held.
     */
    fun retrySearch(mangaId: Long) {
        val manga = items.find { it.manga.id == mangaId } ?: return
        val current = manga.searchResult.value
        if (current != SearchResult.Error && current !is SearchResult.ChooseDestination) return
        if (current is SearchResult.ChooseDestination) manga.options.value = emptyList()
        manga.searchResult.value = SearchResult.Searching
        // A row back in Searching invalidates the "all searches finished" flag; without this
        // the bulk buttons stay enabled and the dialog counts can desync from the list.
        state.update { it.copy(migrationComplete = false, unresponsiveReportReady = false) }
        // A-7: row work lives in the row scope — removing the row cancels it.
        manga.migrationScope.launch(Dispatchers.IO) {
            val sources = migrationSources()
            if (manualSelector) {
                runSearchManual(manga, sources)
            } else {
                runSearch(manga, sources)
            }
        }
    }

    /**
     * Per-row description search («Buscar por descripción» in the row menu): the user
     * explicitly asks THIS row to be searched by description — the automatic pass never
     * does it. Offered only when the row holds no preselected match (nothing to lose:
     * re-searching an exact/manual pick could replace it with a weaker one; fork.84:
     * «elige el destino» holds no pick either, so the fused menu offers it there).
     * The result
     * lands on the row like any other pick, marked «Coincide por descripción», and it
     * never joins the bulk run.
     */
    fun searchByDescription(mangaId: Long) {
        val manga = items.find { it.manga.id == mangaId } ?: return
        val current = manga.searchResult.value
        val canSearchByDescription = current is SearchResult.NotFound || current is SearchResult.Error ||
            current is SearchResult.ChooseDestination ||
            (current is SearchResult.Success && !current.isPreselected)
        if (!canSearchByDescription) return
        // fork.84: from «elige el destino» the description pass replaces the
        // offer the row was holding — drop it so no stale sheet can resurface.
        if (current is SearchResult.ChooseDestination) manga.options.value = emptyList()
        manga.searchResult.value = SearchResult.Searching
        state.update { it.copy(migrationComplete = false, unresponsiveReportReady = false) }
        manga.migrationScope.launch(Dispatchers.IO) {
            runSearch(manga, migrationSources(), byDescription = true)
        }
    }

    /** The outcome of one options collection: the offer plus how the sources behaved. */
    private data class CollectedOptions(
        val options: List<ManualSelectionPolicy.Option<SearchResult.Success>>,
        val searchHadError: Boolean,
        val searchAnswered: Boolean,
    )

    /**
     * The options fan-out shared by the manual pass and the fork.86 on-demand
     * collection: every source contributes its [collectOptionsForSource] offer
     * under the same semaphore of 5; a source that throws is logged and
     * remembered, never fatal to the others.
     */
    private suspend fun collectOptions(
        manga: MigratingManga,
        sources: List<Source>,
        originalChapterCount: Int,
    ): CollectedOptions {
        val searchHadError = AtomicBoolean(false)
        val searchAnswered = AtomicBoolean(false)
        val options = mutableListOf<ManualSelectionPolicy.Option<SearchResult.Success>>()
        coroutineScope {
            sources.map { source ->
                async {
                    withSourceSearchPermit(source) {
                        try {
                            collectOptionsForSource(manga.manga, source, originalChapterCount)
                                .also { searchAnswered.set(true) }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            logcat(LogPriority.WARN, e) {
                                "Source ${source.id} manual search failed for ${manga.manga.id}"
                            }
                            searchHadError.set(true)
                            emptyList()
                        }
                    }
                }
            }
                .awaitAll()
                .forEach { options.addAll(it) }
        }
        return CollectedOptions(options, searchHadError.get(), searchAnswered.get())
    }

    /**
     * fork.79 (the commission of 2026-12-13): the manual mode's per-row flow.
     * Each resolved title collects its already-filtered matches as
     * [MigratingManga.options] — the P6 survivors of every source's pass, each
     * rated by the engine (title or description) and sheet-fetched exactly like
     * the ON-mode pick would be (ONE getMangaUpdate per option: cover, title,
     * source and chapter total come from the sheet the pipeline already pays
     * for — no new request per option). The row does NOT auto-select: it lands
     * on [SearchResult.ChooseDestination] offering «Ver opciones», and the
     * choice goes through [chooseOption] — which respects the strict rules the
     * [ManualSelectionPolicy] pins (a broken-sheet destination cannot be
     * chosen until its sheet loads; choosing a description option here IS the
     * explicit per-row selection the strict rule demands).
     */
    private suspend fun runSearchManual(manga: MigratingManga, sources: List<Source>) {
        if (!manga.migrationScope.isActive) return
        val originalChapterCount = getChapterInfo(manga.manga.id).chapterCount

        val collected = collectOptions(manga, sources, originalChapterCount)
        val options = collected.options
        val searchHadError = collected.searchHadError
        val searchAnswered = collected.searchAnswered

        // The auto-hide preferences keep their meaning: a row with zero options
        // is a clean miss (or an Error when the sources failed) like any other.
        if (options.isEmpty()) {
            manga.searchResult.value = if (searchHadError && !searchAnswered) {
                SearchResult.Error
            } else {
                SearchResult.NotFound
            }
            if (!(searchHadError && !searchAnswered) && hideUnmatched) removeManga(manga)
            updateMigrationProgress()
            return
        }
        // The offer is ordered ONCE here, by the policy: the automatic pick
        // first (what the app would have chosen — visible, never applied),
        // then exact matches ahead of fuzzy, then similarity descending. The
        // sheet reads the row's stored order.
        manga.options.value = ManualSelectionPolicy.offer(
            candidates = options,
            url = { it.manga.url },
            sourceId = { it.manga.source },
            autoPick = null,
        )
        manga.searchResult.value = SearchResult.ChooseDestination
        updateMigrationProgress()
    }

    /**
     * One source's contribution to the manual offer: every P6-relevant survivor
     * of the engine's pass and the same ONE getMangaUpdate the pick pays — the
     * option carries the sheet's cover, title, author and the chapter total
     * from the fetched chapter list, so the owner chooses seeing what Mihon's
     * library shows. Since fork.86 NO candidate is discarded here by metadata
     * or by chapters: the metadata verdict is computed only as information for
     * the row's labels, and every option carries its chapter delay so the
     * sheet shows it; a candidate whose sheet fails to load still reaches the
     * offer with the fork.77 mark (offered, visible reason, not choosable
     * until it loads).
     */
    private suspend fun collectOptionsForSource(
        manga: Manga,
        source: Source,
        originalChapterCount: Int,
    ): List<ManualSelectionPolicy.Option<SearchResult.Success>> {
        val currentUrl = if (source.id == manga.source) manga.url else ""
        val fetchCandidateDescription: suspend (Source, String) -> String? = { src, url ->
            descriptionFetcher.fetch(src, url, null)
        }
        val manual = smartSearchEngine.regularSearchOptions(
            source = source,
            title = manga.title,
            currentUrl = currentUrl,
            currentAuthor = manga.author,
            currentGenres = manga.genre,
            originalDescription = manga.description,
            fetchDescription = fetchCandidateDescription,
        )

        val built = mutableListOf<ManualSelectionPolicy.Option<SearchResult.Success>>()
        for (entry in manual.options) {
            val candidate = entry.scored.manga
            if (candidate.url == manga.url && source.id == manga.source) continue

            // ONE getMangaUpdate per option (the pick's own fetch): details AND
            // chapter list in a single request. A failure marks the sheet broken —
            // the option stays visible with its reason, never choosable (fork.77).
            val candidateUpdate = try {
                source.getMangaUpdate(
                    manga = candidate.toSManga(),
                    chapters = emptyList(),
                    fetchDetails = true,
                    fetchChapters = true,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.WARN, e) { "Source ${source.id} update fetch failed for manga ${manga.id}" }
                null
            }
            val sheetBroken = candidateUpdate == null
            val detailedManga = if (candidateUpdate != null) candidate.copyFrom(candidateUpdate.manga) else candidate

            // fork.86: the metadata verdict is INFORMATION only — it feeds the
            // row's match labels and never discards an option. Identity is what
            // the engine already rated: qualified by title (the precision
            // threshold) or matched by description.
            val metadataVerdict = MetadataMatcher.validate(
                currentAuthor = manga.author,
                currentStatus = manga.status.toInt(),
                currentDescription = manga.description,
                currentGenres = manga.genre,
                candidateAuthor = detailedManga.author,
                candidateStatus = detailedManga.status.toInt(),
                candidateDescription = detailedManga.description,
                candidateGenres = detailedManga.genre,
                descriptionThreshold = preferences.migrationMetadataDescriptionThresholdSanitized() / 100.0,
            )

            val candidateChapterCount = candidateUpdate?.chapters?.size ?: 0
            // No chapter discard in the offer (fork.86): every candidate enters
            // with its count, and its delay — when the count is known — rides
            // along so the sheet can show «Va N caps atrás».
            val chaptersBehind = if (candidateChapterCount > 0) {
                ChapterDifferencePolicy.chaptersBehind(originalChapterCount, candidateChapterCount)
                    .takeIf { it > 0 }
            } else {
                null
            }

            val localManga = networkToLocalManga(detailedManga)
            val success = localManga.toSuccessSearchResult(
                similarity = entry.scored.similarity,
                isExactTitle = entry.scored.isExactTitle,
                exactUnverified = entry.scored.exactUnverified,
                isSingleResult = entry.scored.isSingleResult,
                metadataVerdict = metadataVerdict,
                chaptersBehind = chaptersBehind,
                matchedByDescription = entry.scored.matchedByDescription,
                destinationSheetBroken = sheetBroken,
                // fork.81 correction 1: the sheet was already downloaded —
                // its chapter list is the total the row shows. 0
                // only happens when the sheet is broken (already marked).
                chaptersFromFetchedSheet = candidateChapterCount,
            )
            built.add(
                ManualSelectionPolicy.Option(
                    candidate = success,
                    isExactTitle = success.isExactTitle,
                    similarity = success.similarity,
                    matchedByDescription = success.matchedByDescription,
                    destinationSheetBroken = sheetBroken,
                    chapterCount = success.chapterCount,
                ),
            )
        }
        return built
    }

    /**
     * The owner's choice on the «Ver opciones» sheet (fork.79): the chosen
     * option lands on the row as a MANUAL pick — the same path the ON mode's
     * manual override uses, so the choice respects the whole traceability
     * (fork.77 run log, pre-confirmation plan) and the strict rules ride the
     * marks: a description option chosen here IS the explicit per-row
     * selection the strict rule demands; a still-broken sheet is refused until
     * it loads. The chosen row joins the bulk run as any manual pick does.
     */
    fun chooseOption(mangaId: Long, optionSourceId: Long, optionUrl: String) {
        val manga = items.find { it.manga.id == mangaId } ?: return
        // A-3: resolve by (source, URL) — the URL alone can name another
        // source's ficha with the same relative URL.
        val option = manga.options.value.firstOrNull {
            it.candidate.manga.source == optionSourceId &&
                it.candidate.manga.url == optionUrl &&
                ManualSelectionPolicy.isChoosable(it)
        } ?: return
        val chosen = option.candidate
        manga.searchResult.value = SearchResult.Searching
        state.update { it.copy(migrationComplete = false) }
        manga.migrationScope.launch(Dispatchers.IO) {
            // A manual pick is similarity == null (the user chose it by hand),
            // exactly like the ON-mode manual override — the run log's plan row
            // says «elección manual» for it.
            manga.searchResult.value = chosen.manga.toSuccessSearchResult(
                similarity = null,
                matchedByDescription = chosen.matchedByDescription,
                destinationSheetBroken = chosen.destinationSheetBroken,
            )
            manga.options.value = emptyList()
            updateMigrationProgress()
        }
    }

    /**
     * fork.86 (Bloque B, the owner's order of 2026-12-14): «Ver opciones» on a
     * row that already RESOLVED — the automatic pick and the description-only
     * pass both land on [SearchResult.Success], and until now neither offered
     * the sheet. The run itself collects nothing extra: the collection is ON
     * DEMAND, only when the owner taps the action on that row, reusing the
     * manual pass's own fan-out ([collectOptions]) for that single title.
     *
     * The hard design constraint: the collection writes ONLY the row's
     * [MigratingManga.options] — it never touches the row's search result. If
     * the collection comes back empty (no source answered with a candidate, or
     * every source failed) the sheet simply does not open and the row keeps
     * its current pick exactly as it was; the failure is logged, nothing else.
     * Choosing an option goes through [chooseOption], the sheet's existing
     * handler, so the choice lands as a manual pick like any other; closing
     * the sheet without choosing leaves the pick untouched.
     */
    fun viewOptions(mangaId: Long) {
        val manga = items.find { it.manga.id == mangaId } ?: return
        val current = manga.searchResult.value
        if (current !is SearchResult.Success) {
            // «Elige el destino» (and any other state) keeps the fork.79/84
            // behaviour: the offer is already collected, just open the sheet.
            openOptionsSheet(mangaId)
            return
        }
        if (manga.options.value.isNotEmpty()) {
            // Already collected on demand earlier in this run: reopen as-is.
            openOptionsSheet(mangaId)
            return
        }
        if (!optionsCollectionsInFlight.add(mangaId)) return
        manga.migrationScope.launch(Dispatchers.IO) {
            try {
                val collected = collectOptions(
                    manga = manga,
                    sources = migrationSources(),
                    originalChapterCount = getChapterInfo(mangaId).chapterCount,
                )
                if (collected.options.isEmpty()) {
                    logcat(LogPriority.WARN) {
                        "On-demand options for manga $mangaId came back empty; the current pick is kept"
                    }
                    return@launch
                }
                // The current pick heads the offer when the collection found
                // it again, so the owner sees their destination first and the
                // sheet marks it as the current one.
                manga.options.value = ManualSelectionPolicy.offer(
                    candidates = collected.options,
                    url = { it.manga.url },
                    sourceId = { it.manga.source },
                    autoPick = current.manga.source to current.manga.url,
                )
                // Open only if the row still holds the very pick the owner
                // asked about — a pick that changed mid-collection (manual
                // search override, a retry) makes this offer stale.
                if (manga.searchResult.value == current) {
                    openOptionsSheet(mangaId)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The collection itself failed outside a single source (source
                // list, chapter summary): same rule — no sheet, pick untouched.
                logcat(LogPriority.WARN, e) {
                    "On-demand options collection failed for manga $mangaId; the current pick is kept"
                }
            } finally {
                optionsCollectionsInFlight.remove(mangaId)
            }
        }
    }

    /** Whether the manual mode is ON for this run (fork.79). */
    val manualSelectorEnabled: Boolean
        get() = manualSelector

    /**
     * The «Ver opciones» sheet's data source (fork.79): the ordered offer of a
     * row that resolved in the manual mode — [ManualSelectionPolicy.offer]
     * applied to the collected options (the automatic pick first, exact
     * matches ahead of fuzzy, then similarity). The sheet reads it; the choice
     * goes through [chooseOption].
     */
    fun optionsFor(mangaId: Long): List<ManualSelectionPolicy.Option<SearchResult.Success>> =
        items.find { it.manga.id == mangaId }?.options?.value ?: emptyList()

    /** The URL of the automatic pick of a manual-mode row, when one was picked (fork.79). */
    fun autoPickUrl(mangaId: Long): String? = null

    /**
     * Search errors propagate on purpose: the callers mark the failing source, so a network
     * outage lands on [SearchResult.Error] (retryable) instead of silently reading as a clean
     * "no match". Only a match that turns out to be the manga itself returns null.
     */
    private suspend fun searchSource(
        manga: Manga,
        source: Source,
        deepSearchMode: Boolean,
        originalChapterCount: Int,
        byDescription: Boolean = false,
        trackOutcome: Boolean = false,
    ): Pair<ScoredManga, ChapterInfo>? {
        // The exact-match pass (hybrid pick) must only reject same-URL candidates on the manga's
        // own source. On other sources the pass still runs — an identical normalized title is an
        // exact match worth reporting even cross-site — but the URL can never match there, so we
        // pass a sentinel instead of null, which used to disable the pass entirely.
        val currentUrl = if (source.id == manga.source) manga.url else ""
        // Author/genres of the library manga feed the evidence-aware exact pass (M1):
        // without them the pass cannot tell a verified match from a vacuous one.
        // The bulk-migration pipeline (the owner's order, 2026-12-12): every source
        // response now runs through the pre-rating filter — P6's adaptive quorum with
        // the description rescue — so the engine needs the library work's synopsis and
        // a fetcher for the undecided rescue pairs. The fetch budget stays the engine's
        // (one MAX_FETCHES_PER_PAGE shared per source-search); the fetcher keeps its
        // own throttle (3 in flight) and LRU cache.
        val fetchCandidateDescription: suspend (Source, String) -> String? = { src, url ->
            descriptionFetcher.fetch(src, url, null)
        }
        // The record-only ear of the unresponsive-sources report, wired only
        // for the automatic passes (runSearch): the manual options search
        // stays out — it runs calm, one source at a time, and its outcomes
        // would blur the crowd picture the report exists to contrast.
        val onQueryOutcome: ((String, Throwable?) -> Unit)? = if (trackOutcome) {
            val log = outcomeLog(source)
            ({ _, error -> log.record(error) })
        } else {
            null
        }
        // AUD20-#13d: the engine rates EVERY surviving candidate of the source,
        // best first — the chapter rule in evaluatePick may reject the pick
        // (more than 6 chapters behind), and the source then gets its NEXT
        // candidate tried instead of contributing nothing to the comparison.
        // One getMangaUpdate per TRIED candidate, stopping at the first the
        // rule accepts: the usual case still pays exactly one.
        val picks = if (byDescription) {
            smartSearchEngine.descriptionSearchRanked(
                source,
                manga.title,
                manga.description,
                currentUrl,
                manga.author,
                manga.genre,
                fetchCandidateDescription,
                onQueryOutcome = onQueryOutcome,
            )
        } else if (deepSearchMode) {
            smartSearchEngine.deepSearchRanked(
                source,
                manga.title,
                currentUrl,
                manga.author,
                manga.genre,
                originalDescription = manga.description,
                fetchDescription = fetchCandidateDescription,
                onQueryOutcome = onQueryOutcome,
            )
        } else {
            smartSearchEngine.regularSearchRanked(
                source,
                manga.title,
                currentUrl,
                manga.author,
                manga.genre,
                originalDescription = manga.description,
                fetchDescription = fetchCandidateDescription,
                onQueryOutcome = onQueryOutcome,
            )
        }
        for (pick in picks) {
            val evaluated = evaluatePick(manga, source, pick, originalChapterCount)
            if (evaluated != null) return evaluated
        }
        return null
    }

    /**
     * One candidate of [searchSource], evaluated end to end: its sheet fetch,
     * the metadata verdict (information only) and the ONE chapter rule. Null
     * when this candidate cannot serve — the manga's own entry on its own
     * source, or a chapter count the rule rejects (AUD20-#13d: the caller then
     * tries the source's next candidate instead of dropping the source whole).
     */
    private suspend fun evaluatePick(
        manga: Manga,
        source: Source,
        searchResult: ScoredManga,
        originalChapterCount: Int,
    ): Pair<ScoredManga, ChapterInfo>? {
        if (searchResult.manga.url == manga.url && source.id == manga.source) return null

        // ONE getMangaUpdate per pick: details AND the chapter list in a single request
        // (the pre-phase-2 flow fired two). Fetched only for a candidate this source's
        // query actually returned — never across all sources. Deep-search mode stays
        // untouched: it still fires its multi-query pass; each pick the caller tries
        // reaches this fetch and the chapter rule below. A failure downgrades to "no chapters
        // known, no details" — the chapter rule does not judge an unknown count and
        // the metadata verdict lands on NoData (information for the row's labels).
        val candidateUpdate = try {
            source.getMangaUpdate(
                manga = searchResult.manga.toSManga(),
                chapters = emptyList(),
                fetchDetails = true,
                fetchChapters = true,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "Source ${source.id} update fetch failed for manga ${manga.id}" }
            null
        }
        // fork.77, correction 4 of the commission (2026-12-12): a 90-100% match whose
        // destination sheet is broken (it does not load, it errors) used to be
        // discovered AFTER migrating — if ever. The failed getMangaUpdate above is
        // exactly that signal, so the candidate is marked: the match still lands on
        // the row (the user may review and migrate it by hand), but it never
        // AUTO-migrates and never joins the bulk run — the row shows why
        // («La ficha no carga»), the choice stays manual.
        val destinationSheetBroken = candidateUpdate == null
        val candidateChapterCount = candidateUpdate?.chapters?.size ?: 0
        val detailedManga = if (candidateUpdate != null) {
            searchResult.manga.copyFrom(candidateUpdate.manga)
        } else {
            searchResult.manga
        }

        // ---- Identity (fork.86): rated by the engine, not gated here --------------
        // The candidate already reached this point qualified by the engine: by
        // title (the precision threshold, migrationSimilarityThreshold) or by
        // description (matchedByDescription). The old metadata gate (author /
        // status / genres / description signals weighed by isSameWork) no longer
        // rejects anyone: MetadataMatcher.validate is still computed, but ONLY
        // as information for the row's match labels.
        val metadataVerdict = MetadataMatcher.validate(
            currentAuthor = manga.author,
            currentStatus = manga.status.toInt(),
            currentDescription = manga.description,
            currentGenres = manga.genre,
            candidateAuthor = detailedManga.author,
            candidateStatus = detailedManga.status.toInt(),
            candidateDescription = detailedManga.description,
            candidateGenres = detailedManga.genre,
            descriptionThreshold = preferences.migrationMetadataDescriptionThresholdSanitized() / 100.0,
        )

        // ---- The ONE chapter rule (fork.86): at most 6 behind for the auto pick ---
        // ChapterDifferencePolicy is the only chapter criterion: a candidate more
        // than 6 chapters behind the library copy is not auto-picked (it stays
        // available as a manual option in the manual pass, with its delay shown).
        // An unknown or unreported count (0) is not judged — the pick stays
        // allowed. chaptersBehind still feeds the «Va N caps atrás» label.
        if (!ChapterDifferencePolicy.autoPickAllowed(originalChapterCount, candidateChapterCount)) {
            logcat(LogPriority.INFO) {
                "Migration candidate from source ${source.id} not auto-picked for manga ${manga.id}: " +
                    "chapter count $candidateChapterCount vs $originalChapterCount in library " +
                    "(more than ${ChapterDifferencePolicy.MAX_PREFERRED_CHAPTERS_BEHIND} chapters behind)"
            }
            return null
        }
        val chaptersBehind = if (candidateChapterCount > 0) {
            ChapterDifferencePolicy.chaptersBehind(originalChapterCount, candidateChapterCount)
        } else {
            0
        }

        val localManga = networkToLocalManga(detailedManga)
        try {
            updateMangaFromRemote(localManga, fetchChapters = true).getOrThrow()
        } catch (e: CancellationException) {
            // A-9: cancellation is not a chapter-fetch failure.
            throw e
        } catch (e: Exception) {
            // A chapter-fetch failure does not invalidate the match itself; the migration
            // refetches chapters when it runs.
            logcat(LogPriority.ERROR, e)
        }
        // Preserve the engine's verdict (exact vs fuzzy + its score, and whether it was a
        // single-result auto-accept) on the local manga it resolved to — networkToLocalManga
        // returns the persisted row, same title/url. The broken-sheet mark rides along so
        // the row (and the bulk gates above) know the destination never loaded.
        val scored = ScoredManga(
            localManga,
            searchResult.similarity,
            searchResult.isExactTitle,
            exactUnverified = searchResult.exactUnverified,
            isSingleResult = searchResult.isSingleResult,
            metadataVerdict = metadataVerdict,
            chaptersBehind = chaptersBehind.takeIf { it > 0 },
            matchedByDescription = searchResult.matchedByDescription,
            destinationSheetBroken = destinationSheetBroken,
        )
        return scored to getChapterInfo(localManga.id)
    }

    private suspend fun updateMigrationProgress() {
        state.update { state ->
            val currentItems = state.items
            state.copy(
                finishedCount = currentItems.count { it.searchResult.value != SearchResult.Searching },
                migrationComplete = currentItems.all { it.searchResult.value != SearchResult.Searching } &&
                    currentItems.any { it.searchResult.value is SearchResult.Success },
                selectionReportReady = selectionEntries.isNotEmpty(),
                // The unresponsive-sources report only makes sense once the
                // run has finished: mid-run counts would still move.
                unresponsiveReportReady = currentItems.isNotEmpty() &&
                    currentItems.all { it.searchResult.value != SearchResult.Searching } &&
                    sourceOutcomeLogs.values.any { it.attempted.get() > 0 && !it.responded },
                engineReportReady = currentItems.isNotEmpty() &&
                    currentItems.all { it.searchResult.value != SearchResult.Searching },
            )
        }
        if (items.isEmpty()) {
            navigateBack()
        }
    }

    fun useMangaForMigration(
        current: Long,
        target: Long,
        byDescription: Boolean = false,
        onMissingChapters: () -> Unit,
    ) {
        val migratingManga = items.find { it.manga.id == current } ?: return
        migratingManga.searchResult.value = SearchResult.Searching
        state.update { it.copy(migrationComplete = false) }
        migratingManga.migrationScope.launch(Dispatchers.IO) {
            val result = migratingManga.migrationScope.async {
                val manga = getManga.await(target) ?: return@async null
                try {
                    val source = sourceManager.get(manga.source)!!
                    updateMangaFromRemote(source = source, manga = manga, fetchChapters = true).getOrThrow().manga
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }
                .await()

            if (result == null) {
                migratingManga.searchResult.value = SearchResult.NotFound
                updateMigrationProgress()
                withContext(Dispatchers.Main) { onMissingChapters() }
                return@launch
            }

            // A manual pick from the migration search keeps the preselected-for-bulk
            // convention (similarity == null — the user chose it by hand); a pick the P6
            // description rescue surfaced is NOT a title match, so it lands marked
            // matchedByDescription instead: the strict owner rule — the row shows it
            // («coincidencia por descripción») and only a per-row Migrate/Copy moves it,
            // never the bulk run nor its non-exact opt-in.
            migratingManga.searchResult.value = result.toSuccessSearchResult(
                matchedByDescription = byDescription,
            )
            updateMigrationProgress()
        }
    }

    fun migrateMangas(includeNonExact: Boolean = false) {
        migrateMangas(replace = true, includeNonExact = includeNonExact)
    }

    fun copyMangas(includeNonExact: Boolean = false) {
        migrateMangas(replace = false, includeNonExact = includeNonExact)
    }

    private fun migrateMangas(replace: Boolean, includeNonExact: Boolean) {
        // Reentry guard: a double tap on the confirm button must not launch two overlapping
        // bulk runs over the same entries (the second would orphan the first's job handle).
        // A-2: the gate is CAS and survives cancellation — it is released only by the
        // run's finally below, never by cancelMigrate().
        if (!migrateGate.tryAcquire()) return
        // Progress dialog is shown synchronously so the button visually locks before the
        // coroutine even dispatches, closing the double-tap window entirely.
        state.update { it.copy(dialog = Dialog.Progress(0f)) }
        // A-6: freeze the plan NOW — (row, target, replace) as confirmed.
        // The run must not re-read searchResult per row: a pick changed
        // mid-run would migrate a destination nobody confirmed.
        data class FrozenPlan(
            val entry: MigratingManga,
            val target: Manga?,
            val successAtFreeze: SearchResult.Success?,
            val resultAtFreeze: SearchResult,
        )
        val plan = items.map { entry ->
            val result = entry.searchResult.value
            val success = result as? SearchResult.Success
            FrozenPlan(
                entry = entry,
                target = success?.takeIf { it.isBulkEligible(includeNonExact) }?.manga,
                successAtFreeze = success,
                resultAtFreeze = result,
            )
        }
        migrateJob = viewModelScope.launch(Dispatchers.IO) {
            val items = plan.map { it.entry }
            var failedCount = 0
            val failedIds = mutableSetOf<Long>()
            val migratedIds = mutableSetOf<Long>()
            val attemptedCount = plan.count { it.target != null }
            // fork.77 traceability: the run log is consulted after the run, so the
            // already-built plan (PENDING rows) records what actually happened to each
            // entry as it happens. Entries the run does not touch (review candidates,
            // no-match rows) are marked SKIPPED up front — stopping later rewrites the
            // still-PENDING ones to DISCARDED.
            state.update { state ->
                state.copy(
                    runLog = state.runLog.map { entry ->
                        if (entry.outcome == MigrationRunLogEntry.Outcome.PENDING) {
                            entry.copy(outcome = MigrationRunLogEntry.Outcome.PENDING)
                        } else {
                            entry
                        }
                    },
                )
            }
            try {
                plan.forEachIndexed { index, frozen ->
                    val manga = frozen.entry
                    try {
                        ensureActive()
                        // Preselected entries (exact-title matches and manual picks) migrate
                        // unattended; fuzzy/single-result candidates keep their search result so
                        // the user reviews them on the list. When the user explicitly opts in via
                        // the confirmation dialog, those candidates join the bulk run too —
                        // except description matches, which never join it (strict rule: they
                        // only migrate by explicit per-row selection).
                        val success = frozen.successAtFreeze
                        val eligible = frozen.target != null
                        val target = frozen.target
                        if (target != null) {
                            // A-6: row exclusion — a migrateNow already
                            // running on this row wins; bulk skips it.
                            val rowLease = rowMigrationGate.tryAcquire(manga.manga.id)
                            if (rowLease == null) {
                                updateRunLogEntry(manga.manga.id, MigrationRunLogEntry.Outcome.SKIPPED)
                            } else {
                                try {
                                    migrateManga(current = manga.manga, target = target, replace = replace)
                                    migratedIds.add(manga.manga.id)
                                    updateRunLogEntry(manga.manga.id, MigrationRunLogEntry.Outcome.APPLIED)
                                } finally {
                                    rowMigrationGate.release(rowLease)
                                }
                            }
                        } else if (success == null) {
                            // No destination chosen (no match / search error): the row stays
                            // for review; the log records it as left behind.
                            updateRunLogEntry(
                                manga.manga.id,
                                if (frozen.resultAtFreeze is SearchResult.NotFound) {
                                    MigrationRunLogEntry.Outcome.SKIPPED
                                } else {
                                    MigrationRunLogEntry.Outcome.ERROR
                                },
                            )
                        } else if (!eligible) {
                            updateRunLogEntry(manga.manga.id, MigrationRunLogEntry.Outcome.SKIPPED)
                        }
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        // MigrateMangaUseCase propagates failures; count them and remember WHICH
                        // entry failed so the post-run cleanup can tell migrated from failed.
                        failedCount++
                        failedIds.add(manga.manga.id)
                        updateRunLogEntry(manga.manga.id, MigrationRunLogEntry.Outcome.ERROR)
                        logcat(LogPriority.WARN, throwable = e)
                    }
                    state.update {
                        it.copy(dialog = Dialog.Progress(((index + 1).toFloat() / items.size).coerceAtMost(1f)))
                    }
                }
            } finally {
                state.update { it.copy(dialog = null) }
                migrateJob = null
                migrateGate.release()
            }

            if (failedCount > 0) {
                // Stay on the list and tell the user what failed instead of navigateBack(), which
                // looked like a fully successful run. Only entries that actually MIGRATED are
                // dropped; the ones whose migration threw are flipped to SearchResult.Error —
                // visible, retryable — instead of silently vanishing as fake successes.
                // Intentionally skipped entries (no match / non-exact without opt-in) stay.
                items.filter { entry -> entry.manga.id in migratedIds }
                    .forEach { removeManga(it) }
                items.filter { it.manga.id in failedIds }
                    .forEach { it.searchResult.value = SearchResult.Error }
                updateMigrationProgress()
                state.update {
                    it.copy(
                        dialog = Dialog.MigrateFailed(
                            failedCount = failedCount,
                            totalCount = attemptedCount,
                        ),
                    )
                }
            } else {
                navigateBack()
            }
        }
    }

    /**
     * Flips one title's run-log row to [outcome] (fork.77 traceability). The row keeps
     * its evidence fields (origin, destination, chapters, similarity) — only the
     * outcome changes.
     */
    private fun updateRunLogEntry(mangaId: Long, outcome: MigrationRunLogEntry.Outcome) {
        state.update { state ->
            state.copy(
                runLog = state.runLog.map { entry ->
                    if (entry.mangaId == mangaId) {
                        entry.copy(outcome = outcome)
                    } else {
                        entry
                    }
                },
            )
        }
    }

    fun cancelMigrate() {
        // fork.77 traceability (commission correction 2, 2026-12-12): stopping the run
        // used to discard the resolved-but-unapplied work in silence. Every still-PENDING
        // row becomes DISCARDED — and the summary dialog opens so the discard is said,
        // not lived: the owner's device case («al parar, ese título volvió a su fuente
        // original: no se migró ni se duplicó... la interfaz no lo comunica») ends here.
        state.update { state ->
            state.copy(
                runLog = state.runLog.map { entry ->
                    if (entry.outcome == MigrationRunLogEntry.Outcome.PENDING) {
                        entry.copy(outcome = MigrationRunLogEntry.Outcome.DISCARDED)
                    } else {
                        entry
                    }
                },
                dialog = Dialog.RunSummary(
                    entries = state.runLog.map { entry ->
                        if (entry.outcome == MigrationRunLogEntry.Outcome.PENDING) {
                            entry.copy(outcome = MigrationRunLogEntry.Outcome.DISCARDED)
                        } else {
                            entry
                        }
                    },
                ),
            )
        }
        // A-2: do NOT null the handle or release the gate here. The cancelled
        // run is still unwinding; its finally clears both once it is done, and
        // until then migrateMangas() is refused by the gate.
        migrateJob?.cancel()
    }

    private suspend fun navigateBack() {
        navigateBackChannel.send(Unit)
    }

    fun migrateNow(mangaId: Long, replace: Boolean) {
        // A-6: freeze the target at tap time and claim the row; a second
        // tap or a bulk run on the same row is refused, not overlapped.
        val manga = items.find { it.manga.id == mangaId } ?: return
        val target = (manga.searchResult.value as? SearchResult.Success)?.manga ?: return
        val rowLease = rowMigrationGate.tryAcquire(mangaId) ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                migrateManga(current = manga.manga, target = target, replace = replace)
                // FIJO-245: remove the row while the gate is still held,
                // so no second tap can re-migrate a vanishing row.
                removeManga(mangaId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // MigrateMangaUseCase now propagates failures. A failed single migration must
                // NOT look like a success: the row stays on the list as a retryable Error
                // instead of disappearing, and the user gets a toast, not silence.
                logcat(LogPriority.ERROR, e) { "Single migration failed for manga ${manga.manga.id}" }
                manga.searchResult.value = SearchResult.Error
                singleMigrationFailedChannel.trySend(Unit)
                return@launch
            } finally {
                rowMigrationGate.release(rowLease)
            }
            // (removeManga moved inside the try above — FIJO-245)
        }
    }

    /** One-shot event when a single-item migration fails; the Screen turns it into a toast. */
    private val singleMigrationFailedChannel = Channel<Unit>(Channel.CONFLATED)
    val singleMigrationFailedEvent = singleMigrationFailedChannel.receiveAsFlow()

    fun removeManga(mangaId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            val item = items.find { it.manga.id == mangaId } ?: return@launch
            removeManga(item)
            item.migrationScope.cancel()
            updateMigrationProgress()
        }
    }

    private fun removeManga(item: MigratingManga) {
        // state.update is the atomic CAS; reading `items` (a snapshot of state.value) outside
        // the lambda races any concurrent removal. Read the current list inside the lambda,
        // and cancel the item's scope so no in-flight search outlives its row.
        state.update { state ->
            state.copy(items = state.items.filterNot { it.manga.id == item.manga.id })
        }
        item.migrationScope.cancel()
    }

    override fun onCleared() {
        items.forEach {
            it.migrationScope.cancel()
        }
    }

    fun showMigrateDialog(copy: Boolean) {
        // The dialog counts what the bulk action will actually do: preselected entries migrate,
        // the rest (no match, search errors and non-exact candidates) are reported as skipped.
        val migratingCount = items.count { entry ->
            (entry.searchResult.value as? SearchResult.Success)?.isPreselected == true
        }
        // Non-exact candidates (fuzzy and single-result) are not migrated unless the user
        // ticks the opt-in in the confirmation dialog; they get their own count there.
        // Description matches are not in that count: the tick never includes them.
        val nonExactCount = items.count { entry ->
            val success = entry.searchResult.value as? SearchResult.Success
            success != null && !success.isPreselected && success.canJoinBulkByOptIn
        }
        val skippedCount = items.count { entry ->
            when (val result = entry.searchResult.value) {
                SearchResult.NotFound, SearchResult.Error -> true
                // A description match never joins the bulk run, so the dialog counts it as
                // skipped (its row still offers «Migrar ahora»).
                is SearchResult.Success -> result.matchedByDescription
                // fork.79: the manual mode's un-chosen row migrates nothing.
                SearchResult.ChooseDestination -> true
                SearchResult.Searching -> false
            }
        }
        // fork.77 traceability (commission correction 2, 2026-12-12): the pre-confirmation
        // dialog lists WHAT the run is about to apply — title, origin → destination,
        // chapters before/after, match percent — so nothing is applied blind. The plan is
        // rebuilt on every dialog open (rows can change between openings) and every entry
        // starts PENDING: the run flips it to APPLIED / DISCARDED / ERROR as it goes.
        state.update { state ->
            state.copy(
                runLog = items.mapNotNull { entry -> entry.toRunLogEntry() },
                dialog = Dialog.Migrate(
                    copy = copy,
                    migratingCount = migratingCount,
                    nonExactCount = nonExactCount,
                    skippedCount = skippedCount,
                ),
            )
        }
    }

    fun showExitDialog() {
        state.update {
            it.copy(dialog = Dialog.Exit)
        }
    }

    fun dismissDialog() {
        state.update { it.copy(dialog = null) }
    }

    data class ChapterInfo(
        val latestChapter: Double?,
        val chapterCount: Int,
    )

    /**
     * One row of the run log (fork.77 traceability): the library title, its origin,
     * the destination chosen for it and the chapters/confidence on both sides. Null
     * for rows still searching — they enter the log once they resolve.
     */
    private fun MigratingManga.toRunLogEntry(): MigrationRunLogEntry? {
        val success = searchResult.value as? SearchResult.Success
        return MigrationRunLogEntry(
            mangaId = manga.id,
            title = manga.title,
            // The row's own `source` field is the origin's display name already —
            // loaded once when the item was built, no extra lookup here.
            originSource = source,
            destinationSource = success?.source,
            destinationTitle = success?.manga?.title,
            chaptersBefore = chapterCount,
            chaptersAfter = success?.chapterCount ?: 0,
            similarity = success?.similarity,
            outcome = when {
                success == null -> MigrationRunLogEntry.Outcome.PENDING
                success.destinationSheetBroken -> MigrationRunLogEntry.Outcome.SHEET_ERROR
                else -> MigrationRunLogEntry.Outcome.PENDING
            },
        )
    }

    sealed interface Dialog {
        data class Migrate(
            val copy: Boolean,
            val migratingCount: Int,
            val nonExactCount: Int,
            val skippedCount: Int,
        ) : Dialog
        data class Progress(@FloatRange(0.0, 1.0) val progress: Float) : Dialog
        data class MigrateFailed(val failedCount: Int, val totalCount: Int) : Dialog
        data object Exit : Dialog

        /**
         * The post-run summary (fork.77 traceability): the run log after stopping or
         * failing, so the outcome is consultable afterwards — not just a toast.
         */
        data class RunSummary(val entries: List<MigrationRunLogEntry>) : Dialog
    }

    data class State(
        val items: List<MigratingManga> = listOf(),
        val finishedCount: Int = 0,
        val migrationComplete: Boolean = false,
        val noEligibleSources: Boolean = false,
        /**
         * The traceability record of the run in progress (fork.77): what was resolved,
         * what is about to be applied and — once the run ends — what each entry became
         * (applied, discarded by stopping, sheet error, failed). Built when the
         * confirmation dialog opens; updated as the run advances.
         */
        val runLog: List<MigrationRunLogEntry> = listOf(),
        /** True once any title's pass has been recorded for the selection report. */
        val selectionReportReady: Boolean = false,
        /** True once a finished run left at least one source that never answered. */
        val unresponsiveReportReady: Boolean = false,

        /** True once every title's search has settled: the run's engine log can be shared. */
        val engineReportReady: Boolean = false,
        val dialog: Dialog? = null,
    ) {
        val mangaIds: List<Long> = items.map { it.manga.id }
    }
}
