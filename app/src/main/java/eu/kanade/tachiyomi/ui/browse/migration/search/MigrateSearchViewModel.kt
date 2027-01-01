package eu.kanade.tachiyomi.ui.browse.migration.search

import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metrox.viewmodel.ManualViewModelAssistedFactory
import dev.zacsweers.metrox.viewmodel.ManualViewModelAssistedFactoryKey
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.source.SourceHealthStore
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.network.FallbackEngineLog
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.applyEnabledContentFilters
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.SearchItemResult
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.SearchViewModel
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.SourceFilter
import fork.core.migration.ChapterDifferencePolicy
import fork.core.network.FallbackHostRecord
import fork.core.search.SearchFailureBoundary
import fork.core.search.SearchQueryPolicy
import fork.core.search.SearchRescuePolicy
import fork.core.search.SearchRunStore
import fork.core.search.SourceFailureClassifier
import fork.core.search.UnresponsiveSource
import fork.core.search.UnresponsiveSourcesData
import fork.core.search.UnresponsiveSourcesReport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import logcat.LogPriority
import logcat.logcat
import mihon.domain.manga.model.toDomainManga
import mihon.feature.migration.list.search.SmartSourceSearchEngine
import tachiyomi.core.common.preference.toggle
import tachiyomi.data.source.SourceDescriptionFetcher
import tachiyomi.domain.chapter.interactor.GetChapterSummaryByMangaId
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * Migrar uno (single-title migration) — transplant of 2027-01-01 (the owner's
 * decision): this screen no longer rides [SearchViewModel]'s search machinery.
 * On the owner's phone the bulk list's engine (migrar varios:
 * [SmartSourceSearchEngine] under a global semaphore of 10) answered 297 of
 * 315 sources in minutes while this screen's own fan-out closed 4–5 sources
 * in the same time, so the per-source search now runs on that same engine,
 * with this flow's own rules on top:
 *
 * - the owner's map since 2027-01-01 (his call, replacing description-first
 *   of 2026-12-16): title first, description as rescue — the title flow (the
 *   engine's regular pass when the «Filtrar resultados irrelevantes» switch
 *   is ON, the raw page when it is OFF — migrar uno respects the switch,
 *   fork.86 spec) already rescues by description what its filter drops, and
 *   the engine's escalated description pass runs only as last resort, for
 *   sources the title side leaves with nothing. Description-first cost a
 *   full pass on every source in this engine (~11 min on a hard title even
 *   after the escalation and the cap), while the bulk order does not pay it;
 * - a per-source sheet-fetch count cap, [DESCRIPTION_FETCH_BUDGET] (the
 *   owner's calibration of 2027-01-01: at 6 the run matched the unlimited
 *   budget's candidate count on the calibration title; the fetcher gate and
 *   timeout stay);
 * - the calm second pass, the unresponsive-sources report, the engine log and
 *   the restart diagnosis keep working as they did on the old wire, re-wired
 *   around the engine's per-query outcome ear.
 *
 * Explorar keeps [SearchViewModel] untouched; only this flow left it.
 */
@AssistedInject
class MigrateSearchViewModel(
    @Assisted val mangaId: Long,
    private val sourcePreferences: SourcePreferences,
    // Kept for the assisted-construction contract (the wire tests and the
    // factory build this ViewModel with the same parameter set as before the
    // transplant); the engine path resolves its sources through sourceManager.
    extensionManager: ExtensionManager,
    networkToLocalManga: NetworkToLocalManga,
    getManga: GetManga,
    private val preferences: SourcePreferences,
    private val sourceManager: SourceManager,
    private val sourceHealthStore: SourceHealthStore,
    private val descriptionFetcher: SourceDescriptionFetcher,
    private val getChapterSummaryByMangaId: GetChapterSummaryByMangaId,
    private val networkHelper: NetworkHelper,
) : ViewModel() {
    @AssistedFactory
    @ManualViewModelAssistedFactoryKey
    @ContributesIntoMap(AppScope::class)
    interface Factory : ManualViewModelAssistedFactory {
        fun create(mangaId: Long): MigrateSearchViewModel
    }

    private val getMangaInteractor: GetManga = getManga
    private val networkToLocalManga: NetworkToLocalManga = networkToLocalManga

    private val mutableState = MutableStateFlow(SearchViewModel.State())
    val state: StateFlow<SearchViewModel.State> = mutableState

    private fun updateState(function: (SearchViewModel.State) -> SearchViewModel.State) {
        mutableState.update(function)
    }

    // A-11: read live — a preference change must reach the next search.
    private val migrationSources get() = sourcePreferences.migrationSources.get()

    /**
     * The bulk list's engine, with migrar uno's exemptions: no extra search
     * params, the shared migration similarity threshold, and the calibrated
     * description-fetch budget (see class doc).
     */
    private val searchEngine = SmartSourceSearchEngine(
        extraSearchParams = null,
        enabledContentFilters = sourcePreferences::enabledContentFilterIds,
        eligibleThreshold = sourcePreferences.migrationSimilarityThresholdSanitized() / 100.0,
        descriptionFetchBudget = DESCRIPTION_FETCH_BUDGET,
    )

    /**
     * The scheduling discipline of the bulk list, mirrored: up to
     * [GLOBAL_SEARCH_IN_FLIGHT] source passes at once across the whole run.
     * The list's per-source cap (2) guards several titles hitting one source
     * at once; a single title cannot, so it is not replicated here.
     */
    private val globalSearchSemaphore = Semaphore(GLOBAL_SEARCH_IN_FLIGHT)

    /** Segunda pasada tranquila: how many drowned sources retry at once — few, on purpose. */
    private val rescueSemaphore = Semaphore(RESCUE_IN_FLIGHT)

    private var searchJob: Job? = null
    private var lastQuery: String? = null
    private var lastSourceFilter: SourceFilter? = null
    private var lastSearchEpoch: String? = null

    @Volatile
    private var lastSearchCompleted: Boolean = false

    // Diagnóstico de reinicio (2026-12-29): journal of this VM's search-run
    // marks, appended to the shareable engine report. Recording only.
    private val runDiagLock = Any()
    private val runDiagLines = mutableListOf<String>()
    private var runCounter = 0
    private var pendingSearchOrigin: String? = null

    /** This VM's birth order among migrar-uno VMs in this process. */
    val instanceId: Int = instanceCounter.incrementAndGet()

    private val searchOutcomes = SearchRunStore<Long, SourceSearchOutcome>()
    private var searchOutcomesConsulted: Int = 0

    private var engineBaseline: List<FallbackHostRecord> = emptyList()
    private var engineRunStartMs: Long = 0L

    // A-21: attempts in the report count REQUESTS to the source — every
    // engine query (heard through its outcome ear) and every direct page
    // fetch of the switch-OFF raw pass counts once.
    private val sourceRequestCounts = ConcurrentHashMap<Long, AtomicInteger>()

    private var visitedSourceId: Long? = null

    private data class SourceSearchOutcome(
        val sourceName: String,
        val attempts: Int,
        val rescuedInCalmPass: Boolean,
        val finalError: Throwable?,
    )

    private companion object {
        const val GLOBAL_SEARCH_IN_FLIGHT = 10
        const val RESCUE_IN_FLIGHT = 2

        /**
         * Per-source sheet-fetch budget of this flow's engine: it caps the
         * title pass's description-rescue fetches and the last-resort
         * description pass alike (one engine, one budget). Calibration
         * (owner's protocol, 2027-01-01): the unlimited run on «Kajiya de
         * Hajimeru Isekai Slow Life» gave 21 sources with a candidate,
         * ~11 min, battery 39.5 °C at the end — and the run at 6 matched
         * those 21, so 6 stands until a title proves it low.
         */
        const val DESCRIPTION_FETCH_BUDGET = 6

        /** Birth order of migrar-uno VMs in this process — a new process restarts the count. */
        val instanceCounter = AtomicInteger(0)
    }

    private fun recordRunDiag(message: String) {
        val line = "${SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())} $message"
        synchronized(runDiagLock) { runDiagLines += line }
        logcat(LogPriority.INFO) { "SearchRunDiag: $line" }
    }

    /** Names who is about to call [search], for the run's start mark. */
    private fun markNextSearchOrigin(origin: String) {
        pendingSearchOrigin = origin
    }

    private fun requestCount(sourceId: Long): Int =
        sourceRequestCounts[sourceId]?.get() ?: 0

    private fun countRequest(sourceId: Long) {
        sourceRequestCounts.computeIfAbsent(sourceId) { AtomicInteger(0) }.incrementAndGet()
    }

    // ------------------------------------------------------------ state surface

    @Composable
    fun getManga(initialManga: Manga): androidx.compose.runtime.State<Manga> {
        return produceState(initialValue = initialManga) {
            getMangaInteractor.subscribe(initialManga.url, initialManga.source)
                .filterNotNull()
                .collectLatest { manga ->
                    value = manga
                }
        }
    }

    fun updateSearchQuery(query: String?) {
        updateState { it.copy(searchQuery = query) }
    }

    fun setSourceFilter(filter: SourceFilter) {
        updateState { it.copy(sourceFilter = filter) }
        search()
    }

    fun toggleFilterResults() {
        preferences.globalSearchFilterState.toggle()
    }

    fun setMigrateDialog(currentId: Long, target: Manga) {
        viewModelScope.launch(Dispatchers.IO) {
            val current = getMangaInteractor.await(currentId) ?: return@launch
            updateState { it.copy(dialog = SearchViewModel.Dialog.Migrate(target, current)) }
        }
    }

    fun clearDialog() {
        updateState { it.copy(dialog = null) }
    }

    private val sortComparator = { map: Map<Source, SearchItemResult> ->
        compareBy<Source>(
            { (map[it] as? SearchItemResult.Success)?.isEmpty ?: true },
            { migrationSources.indexOf(it.id) },
        )
    }

    private fun updateItem(source: Source, result: SearchItemResult) {
        updateState { currentState ->
            val newItems = currentState.items + (source to result)
            currentState.copy(items = newItems.toSortedMap(sortComparator(newItems)))
        }
    }

    private fun updateItems(items: Map<Source, SearchItemResult>) {
        updateState { it.copy(items = items.toSortedMap(sortComparator(items))) }
    }

    // ------------------------------------------------------------ library data

    private var cachedLibraryChapterCount: Int? = null
    private var cachedLibraryLatestChapter: Double? = null
    private var librarySummaryRead = false

    /**
     * fork.86 partial 1: the original's chapter count from the LOCAL chapter
     * summary — a database read, no network. Cached for the life of this
     * search; 0 or a read failure stays null = unknown, and an unknown
     * original count judges no candidate by chapters.
     */
    private suspend fun libraryChapterCount(original: Manga): Int? {
        readLibrarySummary(original)
        return cachedLibraryChapterCount
    }

    /** The original's LATEST chapter number from the SAME local summary read. */
    private suspend fun libraryLatestChapter(original: Manga): Double? {
        readLibrarySummary(original)
        return cachedLibraryLatestChapter
    }

    private suspend fun readLibrarySummary(original: Manga) {
        if (librarySummaryRead) return
        val summary = runCatching { getChapterSummaryByMangaId.await(original.id) }.getOrNull() ?: return
        librarySummaryRead = true
        cachedLibraryChapterCount = summary.chapterCount.toInt().takeIf { it > 0 }
        cachedLibraryLatestChapter = summary.latestChapterNumber?.takeIf { it >= 0 }
    }

    // ------------------------------------------------------------ the search

    /** The query the sources actually see: cleaned, like the migration list's (fork.85/86). */
    private fun effectiveQuery(query: String): String = SearchQueryPolicy.clean(query)

    /**
     * fork.86: the raw title as the second pass, for a source that answered the
     * cleaned query with zero results — recovered from the library work, whose
     * raw spelling the state's cleaned query lost.
     */
    private fun rawQueryFallback(query: String): String? {
        if (query != SearchQueryPolicy.clean(query)) return query
        val rawTitle = state.value.from?.title ?: return null
        return rawTitle.takeIf { it != query && SearchQueryPolicy.clean(it) == query }
    }

    /**
     * The title the engine searches and judges with. When the state's query is
     * still the seeded one (the cleaned library title), the engine receives the
     * RAW library title: its own pipeline cleans it for the first pass and
     * retries with the raw spelling on a zero answer — the fork.86 pattern,
     * inside the engine. A query the user edited rides as typed, for the same
     * reason: the engine cleans its first pass itself.
     */
    private fun engineTitle(query: String): String {
        val rawTitle = state.value.from?.title ?: return query
        return if (query == SearchQueryPolicy.clean(rawTitle)) rawTitle else query
    }

    private fun searchEpoch(): String = listOf(
        migrationSources.joinToString(","),
        preferences.filterIrrelevantSearchResults.get().toString(),
        state.value.sourceFilter.toString(),
        state.value.onlyShowHasResults.toString(),
        state.value.items.keys.map { it.id }.sorted().joinToString(","),
    ).joinToString("|")

    /**
     * [force] is the user's explicit search action: it relaunches even when
     * the A-11 deduplication or the active-run guard would hold the run back.
     * Internal callers (init, filter changes) keep the guard.
     */
    fun search(force: Boolean = false) {
        val query = state.value.searchQuery
        val sourceFilter = state.value.sourceFilter

        if (query.isNullOrBlank()) {
            // A-11: blank cancels and clears instead of leaving the
            // previous run writing into a query nobody asked for.
            searchJob?.cancel()
            searchJob = null
            lastQuery = null
            lastSourceFilter = null
            lastSearchEpoch = null
            lastSearchCompleted = false
            updateItems(emptyMap())
            return
        }

        val outgoingQuery = effectiveQuery(query)

        val origin = pendingSearchOrigin ?: "manual"
        pendingSearchOrigin = null

        val sameQuery = this.lastQuery == query
        val epoch = searchEpoch()
        val sameRun = sameQuery && this.lastSourceFilter == sourceFilter && lastSearchEpoch == epoch
        val activeRun = searchJob?.isActive == true
        if (!force && sameRun && (lastSearchCompleted || activeRun)) {
            recordRunDiag(
                if (activeRun) {
                    "search() frenada por la guarda de corrida activa (VM #$instanceId, origen $origin): " +
                        "query, filtro y época sin cambios y la corrida sigue en curso — no se relanza nada."
                } else {
                    "search() frenada por la deduplicación A-11 (VM #$instanceId, origen $origin): " +
                        "query, filtro y época sin cambios y la corrida anterior completó — no se relanza nada."
                },
            )
            return
        }

        val relaunchReason = when {
            force -> "relanzamiento manual forzado por el usuario"
            this.lastQuery == null -> "primera corrida de esta VM"
            !sameQuery -> "la query cambió"
            lastSearchEpoch != epoch -> "la época cambió (fuentes o preferencias distintas)"
            !lastSearchCompleted -> "la corrida anterior NO completó (cancelada o con todas las fuentes en error)"
            else -> "el filtro de fuentes cambió"
        }
        runCounter++
        val runNumber = runCounter
        recordRunDiag("corrida #$runNumber INICIA (VM #$instanceId, origen $origin): $relaunchReason.")
        // Diagnóstico de reinicio: this flow's runs leave the persisted marks.
        sourcePreferences.migrateSearchRunStartedAt.set(System.currentTimeMillis())
        sourcePreferences.migrateSearchRunEndedAt.set(0L)

        this.lastQuery = query
        this.lastSourceFilter = sourceFilter
        lastSearchEpoch = epoch
        lastSearchCompleted = false

        // Registro del motor: a new search is a new run — fresh baseline.
        engineBaseline = FallbackEngineLog.snapshot(networkHelper)
        engineRunStartMs = System.currentTimeMillis()
        updateState { it.copy(engineReportReady = false) }

        // A-5: the store empties and the token rotates BEFORE the old job
        // is cancelled, so anything it still tries to write is refused.
        val runToken = searchOutcomes.beginRun()
        searchJob?.cancel()

        searchJob = viewModelScope.launch(Dispatchers.IO) {
            val sources = getEnabledSources()

            // Reuse previous results if possible — a forced relaunch does
            // NOT reuse: its items must go back to Loading, or the first
            // pass would skip every source that already holds a result.
            if (sameQuery && !force) {
                val existingResults = state.value.items
                updateItems(
                    sources.associateWith { existingResults[it] ?: SearchItemResult.Loading },
                )
            } else {
                updateItems(
                    sources.associateWith { SearchItemResult.Loading },
                )
            }

            // Refresh the epoch after populating items so the initial
            // empty-to-selected transition doesn't treat itself as a
            // different epoch while this run is active.
            if (searchOutcomes.isWritable(runToken)) {
                lastSearchEpoch = searchEpoch()
            }

            searchOutcomesConsulted = 0
            sourceRequestCounts.clear()
            updateState { it.copy(unresponsiveReportReady = false) }

            val firstPass = sources.map { source ->
                async { source to searchOneSource(source, outgoingQuery, query, force = false, runToken = runToken) }
            }.awaitAll()

            // Segunda pasada tranquila: the sources the mass pass drowned get
            // calm retries, a few at a time, now that nothing else competes.
            // The gate and the budget are SearchRescuePolicy — only crowd
            // failures qualify, and Cloudflare-bypass failures earn one extra
            // attempt. A rescued source flips from Error to its results; one
            // that keeps failing keeps an Error with the fresh failure.
            val rescueCandidates = firstPass.mapNotNull { (source, error) ->
                error?.let { source to it }
            }.filter { (_, error) ->
                SearchRescuePolicy.isRescuable(error::class.java.name, error.message)
            }
            val rescueOutcomes = mutableMapOf<Long, SourceSearchOutcome>()
            if (rescueCandidates.isNotEmpty()) {
                logcat(LogPriority.INFO) {
                    "SearchRescue: ${rescueCandidates.size} fuente(s) reintentadas en calma " +
                        "tras la pasada masiva"
                }
                val outcomes = rescueCandidates.map { (source, firstError) ->
                    async {
                        rescueSemaphore.withPermit {
                            var attemptsLeft = SearchRescuePolicy.maxRescueAttempts(
                                firstError::class.java.name,
                                firstError.message,
                            )
                            var attemptsUsed = 0
                            var lastFailure: Throwable? = firstError
                            var resolved = false
                            while (attemptsLeft > 0) {
                                attemptsLeft--
                                attemptsUsed++
                                val failure =
                                    searchOneSource(source, outgoingQuery, query, force = true, runToken = runToken)
                                if (failure == null) {
                                    resolved = true
                                    break
                                }
                                lastFailure = failure
                                if (!SearchRescuePolicy.isRescuable(failure::class.java.name, failure.message)) {
                                    break
                                }
                            }
                            source.id to SourceSearchOutcome(
                                sourceName = source.name,
                                attempts = requestCount(source.id).coerceAtLeast(1 + attemptsUsed),
                                rescuedInCalmPass = resolved,
                                finalError = if (resolved) null else lastFailure,
                            )
                        }
                    }
                }.awaitAll()
                rescueOutcomes.putAll(outcomes.toMap())
            }

            // Record the run's per-source outcomes for the unresponsive
            // report: the first-pass verdicts, replaced by the calm pass's
            // outcome for the sources it retried. A source whose final error
            // is null answered — even with zero results.
            for ((source, error) in firstPass) {
                searchOutcomes.put(
                    runToken,
                    source.id,
                    rescueOutcomes[source.id] ?: SourceSearchOutcome(
                        sourceName = source.name,
                        attempts = requestCount(source.id).coerceAtLeast(1),
                        rescuedInCalmPass = false,
                        finalError = error,
                    ),
                )
            }
            searchOutcomesConsulted = sources.size
            updateState {
                it.copy(
                    unresponsiveReportReady = searchOutcomes.values().any { outcome -> outcome.finalError != null },
                )
            }

            // FIJO-245: a run where every source failed is not
            // "completed" — the same query must be allowed to retry.
            lastSearchCompleted = sources.isNotEmpty() &&
                (
                    firstPass.any { it.second == null } ||
                        rescueOutcomes.values.any { it.finalError == null }
                    )
            // A-5: seal the run — nothing from it writes after this point.
            searchOutcomes.seal(runToken)
            // Registro del motor: the run (mass pass + calm rescue) has
            // settled — its engine log can be shared from the toolbar. This
            // flag is published LAST so observers can rely on
            // lastSearchCompleted already holding this run's verdict.
            updateState { it.copy(engineReportReady = true) }
            val durationSeconds = (System.currentTimeMillis() - engineRunStartMs) / 1000
            val totalRequests = sourceRequestCounts.values.sumOf { it.get() }
            recordRunDiag(
                "corrida #$runNumber FIN (VM #$instanceId): duración ${durationSeconds}s, " +
                    "$totalRequests peticiones a fuentes, completada=${if (lastSearchCompleted) "sí" else "no"}.",
            )
            sourcePreferences.migrateSearchRunEndedAt.set(System.currentTimeMillis())
        }
    }

    /**
     * One source's full search on the bulk list's engine: the title flow
     * first (the engine's regular pass with the switch ON — its description
     * rescue inside —, the raw page with it OFF), and the escalated
     * description pass only as last resort, when the title side delivered
     * nothing and the library work carries a description. Returns the
     * failure that left the source in Error, or null when it resolved (or
     * was already resolved and [force] did not ask to redo it).
     */
    private suspend fun CoroutineScope.searchOneSource(
        source: Source,
        outgoingQuery: String,
        rawQuery: String,
        force: Boolean,
        runToken: Long,
        healing: Boolean = false,
    ): Throwable? {
        if (!force && state.value.items[source] !is SearchItemResult.Loading) return null
        return globalSearchSemaphore.withPermit {
            runEnginePass(source, outgoingQuery, rawQuery, runToken, healing)
        }
    }

    private suspend fun CoroutineScope.runEnginePass(
        source: Source,
        outgoingQuery: String,
        rawQuery: String,
        runToken: Long,
        healing: Boolean,
    ): Throwable? {
        val original = state.value.from
        val answered = AtomicBoolean(false)
        val lastError = AtomicReference<Throwable?>(null)
        // The engine's record-only ear: every query it fires is one request
        // to the source (A-21), and its outcome says whether the source
        // answered at all — the engine swallows per-query failures into an
        // empty pool, so this ear is what keeps a fully-failed source an
        // Error here instead of a silent empty Success.
        val ear: (String, Throwable?) -> Unit = { _, error ->
            countRequest(source.id)
            if (error == null) answered.set(true) else lastError.set(error)
        }
        // Sheets this pass's description fetches brought, chapters included:
        // the ONE fetch also feeds the «Va N caps atrás» badge (fork.86
        // partial 1), and a later pass of this same source judges from the
        // sheet instead of paying the fetch twice.
        val sheets = ConcurrentHashMap<String, SourceDescriptionFetcher.FetchedSheet>()
        val fetchDescription: suspend (Source, String) -> String? = { src, url ->
            sheets[url]?.description ?: descriptionFetcher.fetchWithChapters(src, url, null)?.also { sheet ->
                sheets[url] = sheet
            }?.description
        }
        var sourceAnswered = false
        try {
            val title = engineTitle(rawQuery)
            val currentUrl = if (original != null && source.id == original.source) original.url else ""

            // The owner's map since 2027-01-01: the title speaks first, as in
            // the bulk migration — its pass already rescues by description
            // the candidates its filter drops. Description-first (2026-12-16,
            // Pieza B) cost a full escalated pass on EVERY source in the new
            // engine (~11 min on a hard title, adjustments included), so the
            // standalone description pass survives only as the last resort
            // below, for sources the title side leaves with nothing.
            var titleOptions: List<SmartSourceSearchEngine.Option> = emptyList()
            var rawResults: List<SManga> = emptyList()
            if (preferences.filterIrrelevantSearchResults.get()) {
                titleOptions = searchEngine.regularSearchOptions(
                    source = source,
                    title = title,
                    currentUrl = currentUrl,
                    currentAuthor = original?.author,
                    currentGenres = original?.genre,
                    originalDescription = original?.description,
                    fetchDescription = fetchDescription,
                    onQueryOutcome = ear,
                ).options
            } else {
                rawResults = rawPage(source, outgoingQuery, rawQuery, answered, lastError)
            }

            // Last resort: the title side delivered nothing at all — only
            // then does the escalated description pass run, with its mark.
            // When the original has no description this pass does not exist.
            var descriptionOptions: List<SmartSourceSearchEngine.Option> = emptyList()
            if (titleOptions.isEmpty() && rawResults.isEmpty() &&
                original?.description?.isNotBlank() == true
            ) {
                descriptionOptions = searchEngine.descriptionSearchOptions(
                    source = source,
                    title = title,
                    description = original.description,
                    currentUrl = currentUrl,
                    currentAuthor = original.author,
                    currentGenres = original.genre,
                    fetchDescription = fetchDescription,
                    onQueryOutcome = ear,
                ).options
            }

            if (!answered.get()) {
                throw lastError.get()
                    ?: IllegalStateException("La fuente no respondió ninguna consulta")
            }
            sourceAnswered = true
            // A-21: health success only once the source's answer survived
            // the local pipeline, not on raw arrival.
            sourceHealthStore.recordSuccess(source.id)

            // The title flow's candidates lead; the last-resort description
            // pass's follow, deduplicated. The candidacy stays title OR
            // description (the fork's rule).
            val mergedOptions = (titleOptions + descriptionOptions)
                .distinctBy { it.scored.manga.url }
                .sortedWith(
                    compareByDescending<SmartSourceSearchEngine.Option> { it.scored.matchedByDescription }
                        .thenByDescending { it.scored.similarity },
                )
            val rescuedByDescription = mergedOptions
                .filter { it.scored.matchedByDescription }
                .map { it.scored.manga.url }
                .toSet()
            val chaptersBehindByUrl = chaptersBehind(original, mergedOptions, sheets)

            val allMangas = (
                mergedOptions.map { it.scored.manga } +
                    rawResults.map { it.toDomainManga(source.id) }
                ).distinctBy { it.url }
            val titles = networkToLocalManga(allMangas)

            // Registro del motor (tercera vuelta): the extension's own final
            // word for this source — the candidates delivered, before this
            // screen's judgment — joins the engine log.
            FallbackEngineLog.recordSearchOutcome(networkHelper, source, results = allMangas.size, error = null)

            // A-5: only the current, unsealed run writes its results (the
            // healing refresh may write into its own sealed run, never a
            // newer one).
            if (isActive && (
                    searchOutcomes.isWritable(runToken) ||
                        (healing && runToken == searchOutcomes.currentToken())
                    )
            ) {
                updateItem(
                    source,
                    SearchItemResult.Success(titles, rescuedByDescription, chaptersBehindByUrl),
                )
            }
        } catch (e: Throwable) {
            // A-5/A-10: cancellation is not a source failure; grave VM
            // errors propagate; an extension Error is confined to this
            // source instead of cancelling its siblings.
            if (SearchFailureBoundary.shouldRethrow(e)) throw e
            if (!sourceAnswered) sourceHealthStore.recordFailure(source.id, e)
            // Registro del motor (tercera vuelta): the read ended in an
            // error — the engine log keeps its class next to the attempt.
            FallbackEngineLog.recordSearchOutcome(networkHelper, source, results = null, error = e)
            if (isActive && (
                    searchOutcomes.isWritable(runToken) ||
                        (healing && runToken == searchOutcomes.currentToken())
                    )
            ) {
                updateItem(source, SearchItemResult.Error(e))
            }
            return e
        }
        return null
    }

    /**
     * The switch-OFF title flow: the source's raw search page, unfiltered —
     * the cleaned query, plus the fork.86 raw retry when it answers zero.
     * Outcomes ride the same ear counters as the engine passes.
     */
    private suspend fun rawPage(
        source: Source,
        outgoingQuery: String,
        rawQuery: String,
        answered: AtomicBoolean,
        lastError: AtomicReference<Throwable?>,
    ): List<SManga> {
        suspend fun direct(query: String): List<SManga> {
            countRequest(source.id)
            return try {
                val results = withContext(Dispatchers.IO) {
                    val mangas = source.getSearchManga(1, query, source.getFilterList()).mangas
                    source.applyEnabledContentFilters(
                        mangas,
                        sourcePreferences.enabledContentFilterIds(source.id),
                    )
                }
                answered.set(true)
                results
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError.set(e)
                emptyList()
            }
        }
        val first = direct(outgoingQuery)
        if (first.isNotEmpty()) return first
        val fallback = rawQueryFallback(rawQuery)
        if (fallback == null || fallback == outgoingQuery) return first
        return direct(fallback)
    }

    /**
     * «Va N caps atrás» for the description-marked candidates, measured by
     * [ChapterDifferencePolicy] against the library copy's local summary —
     * the latest chapter when both sides know theirs, the count otherwise.
     * Only delays > 0 are present; an unknown count on either side is not
     * judged. The counts ride the sheets the description fetches already
     * paid — never a second request.
     */
    private suspend fun chaptersBehind(
        original: Manga?,
        options: List<SmartSourceSearchEngine.Option>,
        sheets: Map<String, SourceDescriptionFetcher.FetchedSheet>,
    ): Map<String, Int> {
        if (original == null) return emptyMap()
        val originalCount = libraryChapterCount(original)
        val originalLatest = libraryLatestChapter(original)
        if (originalCount == null && originalLatest == null) return emptyMap()
        val behind = mutableMapOf<String, Int>()
        for (option in options) {
            if (!option.scored.matchedByDescription) continue
            val sheet = sheets[option.scored.manga.url] ?: continue
            val candidateCount = sheet.chapterCount?.takeIf { it > 0 }
            val delay = when {
                originalLatest != null && sheet.latestChapter != null ->
                    ChapterDifferencePolicy.chaptersBehindByLatest(originalLatest, sheet.latestChapter)
                originalCount != null && candidateCount != null ->
                    ChapterDifferencePolicy.chaptersBehind(originalCount, candidateCount)
                else -> 0
            }
            if (delay > 0) behind[option.scored.manga.url] = delay
        }
        return behind
    }

    // ------------------------------------------------------------ reports

    /** The shareable engine log of the current search run only (see [search]'s baseline). */
    fun buildRunEngineReport(): String {
        val engineReport = FallbackEngineLog.runReport(
            networkHelper = networkHelper,
            baseline = engineBaseline,
            runStartMs = engineRunStartMs,
            flowLabel = "migrar uno",
        )
        val diagLines = synchronized(runDiagLock) { runDiagLines.toList() }
        val diagSection = if (diagLines.isEmpty()) {
            "Diagnóstico de reinicio: sin marcas en esta VM (#$instanceId)."
        } else {
            "Diagnóstico de reinicio (VM #$instanceId):\n" + diagLines.joinToString("\n") { "- $it" }
        }
        return "$engineReport\n\n$diagSection"
    }

    /**
     * The shareable report of the sources that did not answer in the last
     * completed search: first pass plus the calm second pass, counted as
     * the report itself declares — a source is listed only when it kept an
     * error at the very end.
     */
    fun buildUnresponsiveReport(): String {
        val outcomes = searchOutcomes.values()
        val unresponsive = outcomes
            .filter { it.finalError != null }
            .sortedBy { it.sourceName }
            .map { outcome ->
                val error = outcome.finalError!!
                UnresponsiveSource(
                    sourceName = outcome.sourceName,
                    failure = SourceFailureClassifier.classify(error::class.java.name, error.message),
                    attempts = outcome.attempts,
                    // A source that kept its error failed every attempt it got.
                    failedAttempts = outcome.attempts,
                )
            }
        return UnresponsiveSourcesReport.render(
            UnresponsiveSourcesData(
                flowLabel = "migrar uno",
                queryLabel = state.value.searchQuery ?: lastQuery.orEmpty(),
                generatedAt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date()),
                consulted = searchOutcomesConsulted,
                responded = outcomes.count { it.finalError == null },
                rescuedInCalmPass = outcomes.count { it.rescuedInCalmPass },
                unresponsive = unresponsive,
            ),
        )
    }

    // ------------------------------------------------------------ visited source

    /**
     * Notes that the user opened [sourceId]'s own screen from this list.
     * That screen is a separate world (its own BrowseSourceViewModel): a
     * retry the user runs in there never reaches this list, which keeps the
     * first pass's Error forever. The visit is remembered here so the
     * return can heal it.
     */
    fun noteSourceVisit(sourceId: Long) {
        visitedSourceId = sourceId
    }

    /**
     * Re-runs the visited source through the full per-source pipeline and
     * merges the fresh result into the list — but only when the source is
     * still unresolved (an Error, or a Success with no titles): a source
     * that already delivered candidates is never re-queried, so returning
     * from a healthy source costs no request.
     */
    fun refreshVisitedSource() {
        val sourceId = visitedSourceId ?: return
        visitedSourceId = null
        val query = state.value.searchQuery
        if (query.isNullOrBlank()) return
        val source = state.value.items.keys.firstOrNull { it.id == sourceId } ?: return
        val current = state.value.items[source]
        val unresolved = current is SearchItemResult.Error ||
            (current as? SearchItemResult.Success)?.isEmpty == true
        if (!unresolved) return
        val runToken = searchOutcomes.currentToken()
        viewModelScope.launch(Dispatchers.IO) {
            updateItem(source, SearchItemResult.Loading)
            val failure = searchOneSource(
                source,
                effectiveQuery(query),
                query,
                force = true,
                runToken = runToken,
                healing = true,
            )
            // The healed (or re-failed) retry is the source's final state:
            // the unresponsive report follows it, like the list does.
            searchOutcomes.get(source.id)?.let { previous ->
                searchOutcomes.putHealing(
                    runToken,
                    source.id,
                    previous.copy(
                        attempts = requestCount(source.id)
                            .coerceAtLeast(previous.attempts + 1),
                        // A-21: a healing refresh that resolves the source
                        // counts as rescued in the report.
                        rescuedInCalmPass = previous.rescuedInCalmPass || failure == null,
                        finalError = failure,
                    ),
                )
                updateState {
                    it.copy(
                        unresponsiveReportReady = searchOutcomes.values().any { outcome -> outcome.finalError != null },
                    )
                }
            }
        }
    }

    private suspend fun getEnabledSources(): List<Source> {
        return sourcePreferences.eligibleMigrationSourceIds(migrationSources)
            .mapNotNull { sourceManager.get(it) }
    }

    init {
        viewModelScope.launch {
            preferences.globalSearchFilterState.changes().collectLatest { onlyShowHasResults ->
                updateState { it.copy(onlyShowHasResults = onlyShowHasResults) }
            }
        }
        viewModelScope.launch {
            // A-12: a manga that no longer exists is a clean close of
            // this flow, not an NPE crash.
            val manga = getMangaInteractor.await(mangaId) ?: return@launch
            // Diagnóstico de reinicio (2026-12-29): the VM's birth mark, plus
            // the orphan check — a persisted run start with no end after it
            // means the previous run died with its process or VM mid-search.
            recordRunDiag("VM de migrar uno NUEVA (instancia #$instanceId en este proceso): el init lanza la búsqueda.")
            val previousStart = sourcePreferences.migrateSearchRunStartedAt.get()
            val previousEnd = sourcePreferences.migrateSearchRunEndedAt.get()
            if (previousStart > 0 && previousEnd < previousStart) {
                val startTime = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(previousStart))
                recordRunDiag(
                    "La corrida anterior (iniciada a las $startTime) NO dejó marca de fin: " +
                        "el proceso o la VM murieron con la búsqueda en curso.",
                )
            }
            updateState {
                it.copy(
                    from = manga,
                    // fork.86: the search starts from the CLEANED title (the
                    // raw spelling survives in `from` — the raw fallback and
                    // the engine title read it there). A-12: seed only if
                    // the user has not typed yet — the async load must not
                    // overwrite their query.
                    searchQuery = it.searchQuery?.takeIf { q -> q.isNotBlank() }
                        ?: SearchQueryPolicy.clean(manga.title),
                )
            }
            markNextSearchOrigin("init")
            search()
        }
    }
}
