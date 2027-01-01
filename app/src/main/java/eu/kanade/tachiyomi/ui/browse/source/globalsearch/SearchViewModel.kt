package eu.kanade.tachiyomi.ui.browse.source.globalsearch

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.produceState
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.source.SourceHealthStore
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.network.FallbackEngineLog
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.applyEnabledContentFilters
import eu.kanade.tachiyomi.source.model.SManga
import fork.core.migration.ChapterDifferencePolicy
import fork.core.network.FallbackHostRecord
import fork.core.search.DescriptionSearchPolicy
import fork.core.search.DescriptionSearchPolicy.DescriptionSearchMode
import fork.core.search.SearchFailureBoundary
import fork.core.search.SearchRelevancePolicy
import fork.core.search.SearchRescuePolicy
import fork.core.search.SearchRunStore
import fork.core.search.SourceFailureClassifier
import fork.core.search.SourcePhaseTimingLog
import fork.core.search.UnresponsiveSource
import fork.core.search.UnresponsiveSourcesData
import fork.core.search.UnresponsiveSourcesReport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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
import kotlinx.coroutines.withTimeoutOrNull
import logcat.LogPriority
import logcat.asLog
import logcat.logcat
import mihon.domain.manga.model.toDomainManga
import mihon.feature.migration.repair.Romanizer
import tachiyomi.core.common.preference.toggle
import tachiyomi.data.source.SourceDescriptionFetcher
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.source.local.isLocal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger

abstract class SearchViewModel(
    initialState: State = State(),
    sourcePreferences: SourcePreferences,
    private val sourceManager: SourceManager,
    private val extensionManager: ExtensionManager,
    private val networkToLocalManga: NetworkToLocalManga,
    private val getManga: GetManga,
    private val preferences: SourcePreferences,
    private val sourceHealthStore: SourceHealthStore,
    // Description rescue: the shared detail-fetch machinery Explorar uses
    // (SourcePagingSource) — bounded, throttled and cached by SourceDescriptionFetcher.
    private val descriptionFetcher: SourceDescriptionFetcher,
    private val networkHelper: NetworkHelper,
) : ViewModel() {

    val state: StateFlow<State>
        field = MutableStateFlow<State>(initialState)

    // Subclasses can't touch the backing field (Kotlin forbids a visibility modifier on one),
    // so state writes from them go through here.
    protected fun updateState(function: (State) -> State) {
        state.update(function)
    }

    /**
     * How many sources run `getSearchManga` in flight at once. Raised from 5 to
     * 8 so slow/stalled DNS or Cloudflare hosts don't starve ~100+ sources as
     * easily, while staying conservative for memory-constrained devices (OkHttp
     * already caps per-host requests, description fetches cap at 3 globally,
     * and the calm rescue stays at 2).
     */
    internal open val searchParallelism: Int = SEARCH_PARALLELISM

    /** Per-source execution timeout, started only after a search slot is acquired. */
    internal open val sourceSearchTimeoutMs: Long = SOURCE_SEARCH_TIMEOUT_MS

    private val searchSemaphore by lazy { Semaphore(searchParallelism) }
    private val searchDispatcher by lazy { Dispatchers.IO.limitedParallelism(searchParallelism) }

    /** Segunda pasada tranquila: how many drowned sources retry at once — few, on purpose. */
    private val rescueParallelism = 2

    private companion object {
        const val SEARCH_PARALLELISM = 8
        const val SOURCE_SEARCH_TIMEOUT_MS = 20_000L

        /** Birth order of search VMs in this process — a new process restarts the count. */
        val instanceCounter = AtomicInteger(0)
    }
    private var searchJob: Job? = null

    /** This VM's birth order in the process (see [instanceCounter]). */
    val instanceId: Int = instanceCounter.incrementAndGet()

    // Diagnóstico de reinicio (2026-12-29, orden del presidente): journal of
    // this VM's search-run marks, appended to the shareable engine report so
    // the question «did the search restart because the VM was new, or because
    // the same VM relaunched search()?» is answerable from the phone alone.
    // Recording only — nothing here feeds a decision.
    private val runDiagLock = Any()
    private val runDiagLines = mutableListOf<String>()
    private var runCounter = 0
    private var pendingSearchOrigin: String? = null

    protected fun recordRunDiag(message: String) {
        val line = "${SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())} $message"
        synchronized(runDiagLock) { runDiagLines += line }
        logcat(LogPriority.INFO) { "SearchRunDiag: $line" }
    }

    /** Names who is about to call [search], for the run's start mark. */
    protected fun markNextSearchOrigin(origin: String) {
        pendingSearchOrigin = origin
    }

    /**
     * True only on the single-title migration: its runs also leave PERSISTED
     * start/end marks (SourcePreferences) that survive process death, so a
     * fresh VM can tell whether the previous run ever finished.
     */
    protected open val persistRunMarks: Boolean = false

    /**
     * The per-source outcome of the last completed search, for the
     * unresponsive-sources report (the owner's commission of 2026-12-17):
     * how many attempts the source took, whether the calm second pass
     * rescued it, and the failure it kept at the end (null when it answered).
     * Recording only — nothing here feeds a decision.
     */
    private data class SourceSearchOutcome(
        val sourceName: String,
        val attempts: Int,
        val rescuedInCalmPass: Boolean,
        val finalError: Throwable?,
    )

    // A-5: outcomes live in a per-run store — a new search empties it and
    // issues a fresh token, sealing at the end; late writes from a
    // cancelled run are refused instead of contaminating the next one.
    private val searchOutcomes = SearchRunStore<Long, SourceSearchOutcome>()

    // Medición de fases por fuente (2026-12-31, solo migrar uno — la puerta
    // es persistRunMarks): cuánto de cada fuente fue búsqueda y cuánto fue
    // fichas, persistido al momento en SourcePreferences porque la corrida
    // que se mide es la que no termina. Recording only, como el diagnóstico
    // de reinicio: nada de esto alimenta una decisión.
    private val phaseLogLock = Any()
    private val phaseLog = SourcePhaseTimingLog()
    private var phaseLogLoaded = false

    /** Open phase-timing entry per source being measured right now. */
    private val phaseEntryBySource = ConcurrentHashMap<Long, Long>()

    private fun loadPhaseLogLocked() {
        if (!phaseLogLoaded) {
            phaseLog.load(preferences.migrateSearchPhaseTimings.get())
            phaseLogLoaded = true
        }
    }

    private fun persistPhaseLogLocked() {
        preferences.migrateSearchPhaseTimings.set(phaseLog.serialize())
    }

    @Volatile
    private var searchOutcomesConsulted: Int = 0

    /** The flow name the unresponsive-sources report carries in its header. */
    protected open val unresponsiveFlowLabel: String = "búsqueda global"

    // Registro del motor (2026-12-18): the engine record's snapshot at the
    // current search's start and when it started; the run's engine report is
    // the cut between the baseline and the record at share time.
    @Volatile
    private var engineBaseline: List<FallbackHostRecord> = emptyList()

    @Volatile
    private var engineRunStartMs: Long = 0L

    // A-11: preferences are read live, not captured at construction —
    // a change between searches must change the next search.
    private val enabledLanguages: Set<String> get() = preferences.enabledLanguages.get()
    private val disabledSources: Set<String> get() = preferences.disabledSources.get()
    protected val pinnedSources: Set<String> get() = preferences.pinnedSources.get()

    private var lastQuery: String? = null
    private var lastSourceFilter: SourceFilter? = null

    // A-11: dedupe epoch — sources/preferences snapshot at search time,
    // plus whether the last run actually completed. Same query+filter
    // only dedupes when the epoch is unchanged AND the run completed;
    // a failed/cancelled run or a preference change re-runs.
    @Volatile
    private var lastSearchEpoch: String? = null

    @Volatile
    private var lastSearchCompleted: Boolean = false

    private fun searchEpoch(): String = listOf(
        enabledLanguages.sorted().joinToString(","),
        disabledSources.sorted().joinToString(","),
        pinnedSources.sorted().joinToString(","),
        preferences.filterIrrelevantSearchResults.get().toString(),
        preferences.descriptionSearchMode.get().toString(),
        // FIJO-245-03: migration source selection and the no-sources
        // case are part of the epoch — installing/selecting a source
        // after an empty run must re-run the same query.
        preferences.migrationSources.get().joinToString(","),
        state.value.items.keys.map { it.id }.sorted().joinToString(","),
        preferences.globalSearchFilterState.get().toString(),
        state.value.onlyShowHasResults.toString(),
        extensionFilter.orEmpty(),
    ).joinToString("|")

    protected var extensionFilter: String? = null

    open val sortComparator = { map: Map<Source, SearchItemResult> ->
        compareBy<Source>(
            { (map[it] as? SearchItemResult.Success)?.isEmpty ?: true },
            { "${it.id}" !in pinnedSources },
            { "${it.name.lowercase()} (${it.lang})" },
        )
    }

    init {
        viewModelScope.launch {
            preferences.globalSearchFilterState.changes().collectLatest { onlyShowHasResults ->
                state.update { it.copy(onlyShowHasResults = onlyShowHasResults) }
            }
        }
    }

    @Composable
    fun getManga(initialManga: Manga): androidx.compose.runtime.State<Manga> {
        return produceState(initialValue = initialManga) {
            getManga.subscribe(initialManga.url, initialManga.source)
                .filterNotNull()
                .collectLatest { manga ->
                    value = manga
                }
        }
    }

    open suspend fun getEnabledSources(): List<Source> {
        return sourceManager.getAll()
            .filter { (it.lang in enabledLanguages || it.isLocal()) && "${it.id}" !in disabledSources }
            .sortedWith(
                compareBy(
                    { "${it.id}" !in pinnedSources },
                    { "${it.name.lowercase()} (${it.lang})" },
                ),
            )
    }

    private suspend fun getSelectedSources(): List<Source> {
        val enabledSources = getEnabledSources()

        val filter = extensionFilter
        if (filter.isNullOrEmpty()) {
            return enabledSources
        }

        return extensionManager.getLoadedExtensions()
            .filter { it.pkgName == filter }
            .flatMap { it.sources }
            .filter { it in enabledSources }
    }

    fun updateSearchQuery(query: String?) {
        state.update { it.copy(searchQuery = query) }
    }

    /**
     * The query the sources and the relevance criterion actually see. Identity by
     * default — Explorar searches exactly what the user typed. The single-title
     * migration overrides it so its query leaves cleaned, like the migration
     * list's does (fork.86; the fork.85 policy, [fork.core.search.SearchQueryPolicy]).
     */
    protected open fun effectiveQuery(query: String): String = query

    /**
     * True when the relevance partition + description rescue of [search] must run
     * even if the «Filtrar resultados irrelevantes» switch is off. False by
     * default — Explorar obeys the switch. The single-title migration overrides
     * it: its candidacy rule (title OR description) is not optional (fork.86).
     */
    protected open val alwaysApplyRelevanceCriterion: Boolean = false

    /**
     * Registro del motor (2026-12-18): the flow name the run's engine log
     * declares as its scope. Global search by default; the single-title
     * migration overrides it.
     */
    protected open val engineFlowLabel: String = "búsqueda global"

    /**
     * Afinado (2026-12-16), Pieza B: true only on the single-title migration —
     * its search judges candidates by description FIRST and lets the title flow
     * run only as the rescue (see searchByDescriptionFirst). False by default:
     * Explorar keeps its title search bit a bit, its description rescue included.
     */
    protected open val descriptionFirstMigration: Boolean = false

    /**
     * A second-chance query for a source that answered [search] with ZERO results
     * for the outgoing query, or null when there is none. Null by default — Explorar
     * runs exactly one pass per source. The single-title migration overrides it
     * with the RAW title (fork.86): a source that answers the cleaned query with
     * nothing gets one retry spelled as the library spells it, and the retry's
     * answer rides the same relevance + description criterion below.
     */
    protected open fun rawQueryFallback(query: String): String? = null

    /**
     * True when the migration description rescue's sheet fetch must ALSO bring the
     * candidate's chapter list (fork.86 partial 1). False by default — Explorar's
     * fetch stays details-only, bit a bit. The single-title migration overrides it:
     * its rescue fetch rides SourceDescriptionFetcher.fetchWithChapters, the SAME
     * bounded request (same per-source budget, gate and timeout), never a second one.
     */
    protected open val fetchRescueChapterCounts: Boolean = false

    /**
     * True when this flow's description passes may fetch the sheet of EVERY
     * undecided candidate of a source, with no per-source count cap. False by
     * default — Explorar keeps the bounded budget
     * ([SourceDescriptionFetcher.MAX_FETCHES_PER_PAGE] per source). The
     * single-title migration overrides it (owner's decision, 2026-12-31): the
     * cap is a cost budget, not a relevance criterion, and in migrar uno a
     * candidate past the cap whose title changed was lost unjudged — the exact
     * case description search exists for. Each fetch stays bounded by the
     * fetcher's own gate (3 in flight) and timeout (20 s), and by the page
     * size; only the count cap goes.
     */
    protected open val unlimitedDescriptionFetches: Boolean = false

    /** This flow's per-source sheet-fetch budget, shared by both description passes. */
    private val descriptionFetchBudget: Int
        get() = if (unlimitedDescriptionFetches) {
            Int.MAX_VALUE
        } else {
            SourceDescriptionFetcher.MAX_FETCHES_PER_PAGE
        }

    /**
     * The library copy's chapter count for [original], read locally (no network),
     * or null when it cannot be known locally. Null by default — only the
     * single-title migration overrides it. An unknown original count means no
     * candidate is judged by chapters (ChapterDifferencePolicy semantics).
     */
    protected open suspend fun libraryChapterCount(original: Manga): Int? = null

    /**
     * The library copy's LATEST chapter number for [original], read locally (no
     * network), or null when it cannot be known locally. Null by default — only
     * the single-title migration overrides it. The afinado of 2026-12-16 (the
     * PR #180 experiment's lesson): the latest chapter is the truer delay signal
     * — totals inflate with extras, decimals and re-uploads — so the migration
     * rescue's «Va N caps atrás» badge prefers it whenever both sides are known
     * and falls back to the count only when a latest is unknown.
     */
    protected open suspend fun libraryLatestChapter(original: Manga): Double? = null

    fun setSourceFilter(filter: SourceFilter) {
        state.update { it.copy(sourceFilter = filter) }
        search()
    }

    fun toggleFilterResults() {
        preferences.globalSearchFilterState.toggle()
    }

    /**
     * [force] is the user's explicit search action: it relaunches even when
     * the A-11 deduplication or the active-run guard below would hold the
     * run back. Internal callers (init, filter changes) keep the guard.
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
        if (persistRunMarks) {
            preferences.migrateSearchRunStartedAt.set(System.currentTimeMillis())
            preferences.migrateSearchRunEndedAt.set(0L)
            // Medición de fases: la marca de corrida abre el segmento que el
            // informe lee; las líneas por fuente se agregan al momento.
            synchronized(phaseLogLock) {
                loadPhaseLogLocked()
                phaseLog.markRunStart(System.currentTimeMillis())
                persistPhaseLogLocked()
            }
        }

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
            val sources = getSelectedSources()

            // Reuse previous results if possible — a forced relaunch does
            // NOT reuse: its items must go back to Loading, or the first
            // pass would skip every source that already holds a result.
            if (sameQuery && !force) {
                val existingResults = state.value.items
                updateItems(
                    sources
                        .associateWith { existingResults[it] ?: SearchItemResult.Loading },
                )
            } else {
                updateItems(
                    sources
                        .associateWith { SearchItemResult.Loading },
                )
            }

            // Refresh the epoch after populating items so the initial empty-to-
            // selected transition doesn't cause a duplicate search() call while
            // this run is active to treat itself as a different epoch.
            if (searchOutcomes.isWritable(runToken)) {
                lastSearchEpoch = searchEpoch()
            }

            searchOutcomesConsulted = 0
            sourceRequestCounts.clear()
            state.update { it.copy(unresponsiveReportReady = false) }

            val firstPass = sources.map { source ->
                async { source to searchOneSource(source, outgoingQuery, query, force = false, runToken = runToken) }
            }.awaitAll()

            // Segunda pasada tranquila: the sources the mass pass drowned get calm
            // retries, a few at a time, now that nothing else competes. The gate
            // and the budget are SearchRescuePolicy — only crowd failures qualify,
            // and Cloudflare-bypass failures earn one extra attempt. A rescued
            // source flips from Error to its results; one that keeps failing keeps
            // an Error with the fresh failure.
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
                val rescueSemaphore = Semaphore(rescueParallelism)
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
            state.update {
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
            if (persistRunMarks) {
                preferences.migrateSearchRunEndedAt.set(System.currentTimeMillis())
            }
        }
    }

    /** The shareable engine log of the current search run only (see [search]'s baseline). */
    fun buildRunEngineReport(): String {
        val engineReport = FallbackEngineLog.runReport(
            networkHelper = networkHelper,
            baseline = engineBaseline,
            runStartMs = engineRunStartMs,
            flowLabel = engineFlowLabel,
        )
        val diagLines = synchronized(runDiagLock) { runDiagLines.toList() }
        val diagSection = if (diagLines.isEmpty()) {
            "Diagnóstico de reinicio: sin marcas en esta VM (#$instanceId)."
        } else {
            "Diagnóstico de reinicio (VM #$instanceId):\n" + diagLines.joinToString("\n") { "- $it" }
        }
        // Medición de fases (2026-12-31, solo migrar uno): se lee del
        // registro PERSISTIDO, no del estado de esta VM — una corrida que el
        // proceso no sobrevivió igual deja su medición legible en el próximo
        // informe que se comparta.
        val phaseSection = if (persistRunMarks) {
            val persisted = SourcePhaseTimingLog()
            persisted.load(preferences.migrateSearchPhaseTimings.get())
            "\n\n" + persisted.lastRunReport()
        } else {
            ""
        }
        return "$engineReport\n\n$diagSection$phaseSection"
    }

    private var visitedSourceId: Long? = null

    /**
     * Notes that the user opened [sourceId]'s own screen from this list. That
     * screen is a separate world (its own BrowseSourceViewModel): a retry the
     * user runs in there never reaches this list, which keeps the first pass's
     * Error forever. The visit is remembered here so the return can heal it.
     */
    fun noteSourceVisit(sourceId: Long) {
        visitedSourceId = sourceId
    }

    /**
     * Re-runs the visited source through the full per-source pipeline and
     * merges the fresh result into the list — but only when the source is
     * still unresolved (an Error, or a Success with no titles): a source that
     * already delivered candidates is never re-queried, so returning from a
     * healthy source costs no request. Called by the screen when it becomes
     * the top of the stack again after a visit.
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
                state.update {
                    it.copy(
                        unresponsiveReportReady = searchOutcomes.values().any { outcome -> outcome.finalError != null },
                    )
                }
            }
        }
    }

    /**
     * The shareable report of the sources that did not answer in the last
     * completed search: first pass plus the calm second pass, counted as the
     * report itself declares — a source is listed only when it kept an error
     * at the very end.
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
                flowLabel = unresponsiveFlowLabel,
                queryLabel = state.value.searchQuery ?: lastQuery.orEmpty(),
                generatedAt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date()),
                consulted = searchOutcomesConsulted,
                responded = outcomes.count { it.finalError == null },
                rescuedInCalmPass = outcomes.count { it.rescuedInCalmPass },
                unresponsive = unresponsive,
            ),
        )
    }

    /**
     * Medición de fases (2026-12-31): the timed door to [searchOneSourceInner]
     * for migrar uno. Opens the source's record BEFORE the work and persists
     * it at once — a run cut short leaves the record open, naming the source
     * it died on — and closes it with the total time, the outcome and the
     * search requests the pass paid (the A-21 counter's delta: «many
     * requests» vs «one parked request» is the split the first reading could
     * not make). The ficha funnel (fetchUndecidedDescriptions) accumulates
     * its own time into the open record, so the close splits búsqueda vs
     * fichas. Healing refreshes are not measured (they are the user's tap,
     * not the run).
     */
    private suspend fun CoroutineScope.searchOneSource(
        source: Source,
        outgoingQuery: String,
        rawQuery: String,
        force: Boolean,
        runToken: Long,
        healing: Boolean = false,
    ): Throwable? {
        if (!persistRunMarks || healing) {
            return searchOneSourceInner(source, outgoingQuery, rawQuery, force, runToken, healing)
        }
        val startedAtMs = System.currentTimeMillis()
        val requestsAtStart = requestCount(source.id)
        val entryId = synchronized(phaseLogLock) {
            loadPhaseLogLocked()
            phaseLog.open(source.name, startedAtMs, calmRetry = force).also { persistPhaseLogLocked() }
        }
        phaseEntryBySource[source.id] = entryId
        try {
            val failure = searchOneSourceInner(source, outgoingQuery, rawQuery, force, runToken, healing)
            closePhaseEntry(entryId, startedAtMs, failure, requestCount(source.id) - requestsAtStart)
            return failure
        } catch (t: Throwable) {
            closePhaseEntry(entryId, startedAtMs, t, requestCount(source.id) - requestsAtStart)
            throw t
        } finally {
            phaseEntryBySource.remove(source.id, entryId)
        }
    }

    private fun closePhaseEntry(entryId: Long, startedAtMs: Long, failure: Throwable?, searchRequests: Int) {
        synchronized(phaseLogLock) {
            phaseLog.close(
                entryId,
                totalMs = System.currentTimeMillis() - startedAtMs,
                outcome = failure?.let { it::class.java.simpleName } ?: "ok",
                searchRequests = searchRequests,
            )
            persistPhaseLogLocked()
        }
    }

    /**
     * One source's full search: the outgoing query, the raw-query fallback, the
     * relevance criterion with its description rescue and the description-first
     * pass — everything search() runs per source. Returns the failure that left
     * the source in Error, or null when it resolved (or was already resolved and
     * [force] did not ask to redo it).
     *
     * Segunda pasada tranquila (owner's order, 2026-12-16): search() runs this once
     * per source in the mass first pass and then ONE more time, a few at a time,
     * for the sources whose failure [SearchRescuePolicy] calls a crowd failure —
     * the source probe proved those sources answer when called calmly; inside the
     * mass search they drown (anti-bot solver saturated, waits expiring, requests
     * starving). [force] reruns a source whose item is not Loading (it holds the
     * first pass's Error).
     *
     * A-R (conditional risk): per-source deadline, B-2 pattern (20 s).
     * A hung source used to block the run's close and the calm rescue;
     * now it fails as a source failure at the deadline.
     */
    // A-21: attempts in the report count REQUESTS to the source, not
    // passes — every fetchSearchPage call is one request.
    private val sourceRequestCounts = ConcurrentHashMap<Long, AtomicInteger>()

    private fun requestCount(sourceId: Long): Int =
        sourceRequestCounts[sourceId]?.get() ?: 0

    private suspend fun fetchSearchPage(source: Source, query: String): eu.kanade.tachiyomi.source.model.MangasPage {
        sourceRequestCounts.computeIfAbsent(source.id) { AtomicInteger(0) }.incrementAndGet()
        return searchSemaphore.withPermit {
            withTimeoutOrNull(sourceSearchTimeoutMs) {
                withContext(searchDispatcher) {
                    source.getSearchManga(1, query, source.getFilterList())
                }
            }
        } ?: throw TimeoutException("Source ${source.name} search timed out")
    }

    private suspend fun CoroutineScope.searchOneSourceInner(
        source: Source,
        outgoingQuery: String,
        rawQuery: String,
        force: Boolean,
        runToken: Long,
        healing: Boolean = false,
    ): Throwable? {
        if (!force && state.value.items[source] !is SearchItemResult.Loading) return null
        // A-21: health records only the source call itself. A local
        // pipeline failure after the source answered is not a source
        // failure and must not mark the source unhealthy.
        var sourceAnswered = false
        try {
            var sourceQuery = outgoingQuery
            var page = fetchSearchPage(source, sourceQuery)
            sourceAnswered = true

            // FIJO-245: the deadline covers the extension filter code
            // too, not only getSearchManga.
            var searchResults = withTimeoutOrNull(sourceSearchTimeoutMs) {
                source.applyEnabledContentFilters(
                    page.mangas,
                    preferences.enabledContentFilterIds(source.id),
                )
            } ?: throw TimeoutException("Source ${source.name} content filters timed out")

            // fork.86 raw fallback (single-title migration only — the hook
            // is null on Explorar, which stays bit a bit): a source that
            // answered the outgoing query with ZERO results gets ONE retry
            // with the raw query, and that answer replaces the empty one
            // before the criterion below judges it like any other answer.
            // FIJO-245: health success only once the source's answer
            // survived the local filter pipeline, not on raw arrival.
            sourceHealthStore.recordSuccess(source.id)
            val rawFallback = rawQueryFallback(rawQuery)
            if (searchResults.isEmpty() && rawFallback != null && rawFallback != sourceQuery) {
                sourceQuery = rawFallback
                page = fetchSearchPage(source, sourceQuery)
                searchResults = withTimeoutOrNull(sourceSearchTimeoutMs) {
                    source.applyEnabledContentFilters(
                        page.mangas,
                        preferences.enabledContentFilterIds(source.id),
                    )
                } ?: throw TimeoutException("Source ${source.name} content filters timed out")
            }

            // P6: the global and migration searches call source.getSearchManga
            // DIRECTLY (the line above) and never ride SourceSearchPagingSource's
            // postFilter, so the «Filtrar resultados irrelevantes» switch changed
            // nothing on them — a source answering a query with its WHOLE catalogue
            // got through untouched (same results with the switch on and off). Same
            // wire as postFilter: title-only criterion (fork.core.search.SearchRelevancePolicy
            // — tolerant: stopwords never decide, accents and thousand dots normalize,
            // a query with no significant tokens never filters) and the same INFO
            // «SearchFilter:» audit log per discard. One wire covers both screens —
            // GlobalSearchViewModel and MigrateSearchViewModel inherit this search().
            // The link repair and migration engines keep their DIRECT getSearchManga
            // with their own candidate scoring (SmartSourceSearchEngine,
            // RepairLinksViewModel — INTOCABLE, R10).
            //
            // P6-rescate (descripción): a result the title filter DROPPED gets one
            // description chance before it goes, through the SAME machinery as
            // SourcePagingSource: fetches only for dropped candidates with an
            // unknown description (the undecided), capped per source by this
            // flow's descriptionFetchBudget (page 1 is all this wire loads),
            // 3 in flight globally, 20 s each, LRU-cached — Explorar's budget
            // is SourceDescriptionFetcher.MAX_FETCHES_PER_PAGE; the single-title
            // migration spends without a count cap (unlimitedDescriptionFetches).
            // The CRITERION is whichever screen rides this wire (the
            // owner's correction): MIGRATION (an original Manga in the state)
            // compares DESCRIPTION WITH DESCRIPTION — the library work's synopsis
            // against the candidate's (DescriptionSearchPolicy.isDescriptionStrong,
            // the MetadataMatcher-calibrated pair rule the migration engine's
            // «Buscar por descripción» uses, romanized first) — the title is the
            // weakest cross-source signal, so a candidate whose title shares NO
            // token with the original's still rescues when the synopsis carries the
            // work's own words. GLOBAL SEARCH (no original work to migrate) compares
            // the QUERY with the description (matchesDescription, the
            // TITLE_OR_DESCRIPTION rescue Explorar runs) — and only when the
            // Ajustes mode allows the description criterion at all: «solo título»
            // keeps P6 exactly, not one fetch. Every rescue logs its own INFO
            // «SearchFilter:» line. On Explorar the toggle OFF keeps the pre-rescue
            // behaviour bit a bit, fetches included. The single-title migration
            // respects the toggle too since the afinado (owner's spec,
            // 2026-12-16 — fork.86 forced the criterion on there): switch OFF
            // lets the raw page ride through, description-first marks aside.
            var rescuedByDescription: Set<String> = emptySet()
            var chaptersBehindByUrl: Map<String, Int> = emptyMap()
            // Afinado (2026-12-16), Pieza B: on the single-title migration
            // the description speaks first — its strong candidates lead
            // the merged results below and carry the description mark;
            // the title flow still runs and its results follow (title OR
            // description, the fork's candidacy rule). When the original
            // has no description this pass does not exist at all.
            val descriptionFirst = if (descriptionFirstMigration) {
                state.value.from?.let {
                    searchByDescriptionFirst(source, sourceQuery, searchResults, it)
                }
            } else {
                null
            }
            val titleFlowResults = if (
                preferences.filterIrrelevantSearchResults.get() || alwaysApplyRelevanceCriterion
            ) {
                val (kept, dropped) = searchResults.partition {
                    SearchRelevancePolicy.isRelevant(sourceQuery, it.title)
                }
                val original = state.value.from
                val rescueOutcome = rescueDroppedByDescription(
                    source,
                    sourceQuery,
                    searchResults,
                    dropped,
                    original,
                    descriptionFirst?.fetchedByUrl.orEmpty(),
                )
                val rescued = rescueOutcome.rescued
                chaptersBehindByUrl = rescueOutcome.chaptersBehindByUrl
                rescuedByDescription = rescued.map { it.url }.toSet()
                dropped.filter { it.url !in rescuedByDescription }.forEach {
                    logcat(LogPriority.INFO) {
                        "SearchFilter: ${source.name} descartó «${it.title}» " +
                            "(sin tokens de «$sourceQuery»)"
                    }
                }
                rescued.forEach {
                    logcat(LogPriority.INFO) {
                        if (original != null) {
                            "SearchFilter: ${source.name} rescató «${it.title}» " +
                                "(la descripción coincide con la del original «${original.title}»)"
                        } else {
                            "SearchFilter: ${source.name} rescató «${it.title}» " +
                                "(descripción coincide con «$sourceQuery»)"
                        }
                    }
                }
                kept + rescued
            } else {
                rescuedByDescription = emptySet()
                searchResults
            }
            val relevantResults = if (descriptionFirst != null &&
                descriptionFirst.candidates.isNotEmpty()
            ) {
                // The description-strong candidates lead; the title flow's
                // own results follow, deduplicated — a title hit the
                // description could not judge (its sheet carries no
                // synopsis) is never lost for having no description.
                rescuedByDescription =
                    rescuedByDescription + descriptionFirst.candidates.map { it.url }
                chaptersBehindByUrl =
                    chaptersBehindByUrl + descriptionFirst.chaptersBehindByUrl
                (descriptionFirst.candidates + titleFlowResults).distinctBy { it.url }
            } else {
                titleFlowResults
            }

            val titles = relevantResults
                .map { it.toDomainManga(source.id) }
                .distinctBy { it.url }
                .let { networkToLocalManga(it) }
            // Registro del motor (tercera vuelta): the extension's own final
            // word for this source — the titles it read off the search page,
            // before this app's filters judged them — joins the engine log.
            FallbackEngineLog.recordSearchOutcome(networkHelper, source, results = page.mangas.size, error = null)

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

    private fun updateItems(items: Map<Source, SearchItemResult>) {
        state.update {
            it.copy(
                items = items
                    .toSortedMap(sortComparator(items)),
            )
        }
    }

    /** The rescue's outcome: the rescued candidates plus, per rescued URL, its chapter delay. */
    private data class RescueOutcome(
        val rescued: List<SManga>,
        val chaptersBehindByUrl: Map<String, Int> = emptyMap(),
    )

    /**
     * Afinado (2026-12-16), Pieza B — «descripción primero, título de rescate» for
     * the single-title migration (the owner's original design, kept for migrar
     * uno after the PR #180 experiment): judge EVERY candidate this source
     * returned by DESCRIPTION — the library work's synopsis against the
     * candidate's, [DescriptionSearchPolicy.isDescriptionStrong] — before the
     * title criterion gets a say. The pool is the title query's page plus ONE
     * anchor query (the description's longest anchor, the same extra query the
     * migration list's description search spends), so a copy whose title shares
     * nothing with the original's can still surface. Candidates whose
     * description did not come with the result ride the shared fetcher within
     * this flow's per-source budget — except the ones the title already matches,
     * which pay no fetch (the fork's standing rule, the same one the rescue
     * follows).
     *
     * The outcome's candidates LEAD the source's results in the caller, which
     * still runs the title flow and merges: the candidacy stays title OR
     * description (the fork's rule), the description simply speaks first and
     * marks its own. (As first built, a non-empty outcome REPLACED the title
     * flow; the fork.86 wire tests caught the title hits that reading lost and
     * the owner reaffirmed the OR the same night, 2026-12-16.) The outcome
     * also carries every sheet this pass fetched, so the title flow's rescue
     * judges from them instead of paying the same fetches twice — together
     * both passes spend at most this flow's shared per-source budget. Null only when the
     * original carries no description. Nothing is auto-picked here: migrar uno
     * stays a manual choice.
     */
    private suspend fun searchByDescriptionFirst(
        source: Source,
        titleQuery: String,
        titlePage: List<SManga>,
        original: Manga,
    ): DescriptionFirstOutcome? {
        val originalDescription = original.description?.takeIf { it.isNotBlank() } ?: return null
        var pool = titlePage
        val anchor = DescriptionSearchPolicy.longestAnchor(originalDescription, Romanizer::romanize)
        if (anchor != null && anchor != titleQuery) {
            val anchorPage = try {
                fetchSearchPage(source, anchor)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.WARN) {
                    "SearchFilter: ${source.name} falló la consulta por ancla «$anchor» — " +
                        "sigue la de título\n${e.asLog()}"
                }
                null
            }
            if (anchorPage != null) {
                pool = (
                    pool + source.applyEnabledContentFilters(
                        anchorPage.mangas,
                        preferences.enabledContentFilterIds(source.id),
                    )
                    ).distinctBy { it.url }
            }
        }
        val strong = mutableListOf<SManga>()
        val undecided = mutableListOf<SManga>()
        for (manga in pool) {
            val description = manga.description
            if (description.isNullOrBlank()) {
                // A candidate the TITLE already matches pays no fetch (the fork's
                // standing rule — the title rescue never fetched title hits
                // either): the title flow keeps it on the title's own say-so and
                // the description simply has no say on it.
                if (!SearchRelevancePolicy.isRelevant(titleQuery, manga.title)) {
                    undecided += manga
                }
            } else if (DescriptionSearchPolicy.isDescriptionStrong(
                    originalDescription,
                    description,
                    Romanizer::romanize,
                )
            ) {
                strong += manga
            }
        }
        var chaptersBehindByUrl: Map<String, Int> = emptyMap()
        var fetchedByUrl: Map<String, FetchedUndecided> = emptyMap()
        if (undecided.isNotEmpty()) {
            val fetchedStrong = mutableListOf<FetchedUndecided>()
            val fetchedAll = fetchUndecidedDescriptions(source, undecided)
            fetchedByUrl = fetchedAll.associateBy { it.manga.url }
            for (fetched in fetchedAll) {
                val description = fetched.description
                if (description != null &&
                    DescriptionSearchPolicy.isDescriptionStrong(originalDescription, description, Romanizer::romanize)
                ) {
                    fetchedStrong += fetched
                }
            }
            strong += fetchedStrong.map { it.manga }
            chaptersBehindByUrl = chapterDelaysForFetched(source, original, fetchedStrong)
        }
        val candidates = strong.distinctBy { it.url }
        if (candidates.isNotEmpty()) {
            logcat(LogPriority.INFO) {
                "SearchFilter: ${source.name} descripción primero: ${candidates.size} candidato(s) " +
                    "para «${original.title}»"
            }
        }
        return DescriptionFirstOutcome(candidates, chaptersBehindByUrl, fetchedByUrl)
    }

    /** Pieza B outcome: the description-strong candidates, their chapter delays and every sheet this pass fetched. */
    private data class DescriptionFirstOutcome(
        val candidates: List<SManga>,
        val chaptersBehindByUrl: Map<String, Int> = emptyMap(),
        val fetchedByUrl: Map<String, FetchedUndecided> = emptyMap(),
    )

    /**
     * P6-rescate (descripción): the description chance of the candidates P6 dropped — the
     * ONLY ones judged or fetched here; a title hit pays nothing. The criterion is the
     * caller's context (the owner's correction — before it, the migration search scored the
     * query against the candidate's description like global search does, with no original
     * work to anchor it):
     *
     * - MIGRATION ([original] != null, the library work this search migrates): description
     *   WITH description — [DescriptionSearchPolicy.isDescriptionStrong] scores the original
     *   work's synopsis against the candidate's (normalized-Levenshtein similarity or
     *   shared distinctive anchors, romanized first: the SAME pair rule the migration
     *   engine's «Buscar por descripción» uses). The query never decides here, so even a
     *   translated title with no token in common rescues; a library entry with a BLANK
     *   description can never score (the policy floors blank pairs at 0.0), so the whole
     *   rescue skips BEFORE a single fetch fires. The Ajustes mode does not gate this
     *   branch: the migration pair rule, like the migration engine's own description
     *   search, is not the browse mode's business.
     *
     * - GLOBAL SEARCH ([original] == null, no work to migrate): the QUERY against the
     *   description — [DescriptionSearchPolicy.matchesDescription], the exact
     *   TITLE_OR_DESCRIPTION rescue Explorar runs. Page-boilerplate tokens
     *   ([DescriptionSearchPolicy.commonTokens]) never rescue (same as Explorar), a query
     *   with under two significant tokens can never decide by description (the policy's own
     *   rule) — the whole rescue is skipped, NOT ONE request fires — and the Ajustes mode
     *   must allow the description criterion at all: TITLE ([DescriptionSearchMode.TITLE],
     *   the default) keeps P6 exactly, no rescue and no fetch.
     *
     * Both contexts share this flow's fetch budget: decided candidates (the description
     * came with the search result) cost no request; the undecided (blank description) get
     * a detail fetch through the shared SourceDescriptionFetcher, capped at
     * descriptionFetchBudget per source — Explorar's is the same budget
     * SourcePagingSource.postFilter spends per page
     * ([SourceDescriptionFetcher.MAX_FETCHES_PER_PAGE]); the single-title migration's
     * is uncapped. This wire only ever loads page 1.
     * A fetch failure, a timeout or a source without detail support yields null —
     * Undecided, never a match — and the candidate stays dropped, exactly as in Explorar.
     */
    private suspend fun rescueDroppedByDescription(
        source: Source,
        query: String,
        page: List<SManga>,
        dropped: List<SManga>,
        original: Manga?,
        prefetched: Map<String, FetchedUndecided> = emptyMap(),
    ): RescueOutcome {
        if (dropped.isEmpty()) return RescueOutcome(emptyList())
        return if (original != null) {
            rescueDroppedInMigration(source, dropped, original, prefetched)
        } else {
            RescueOutcome(rescueDroppedInGlobalSearch(source, query, page, dropped))
        }
    }

    /**
     * Migration branch: the original work's description against the candidate's, per
     * [DescriptionSearchPolicy.isDescriptionStrong] with [Romanizer.romanize] — the same
     * pair rule the migration engine's description search uses, so a Korean synopsis matches
     * its Latin transcription. The query plays no part (the original's TITLE was only the
     * search phrase), so no one-word guard applies; a blank synopsis on the library entry
     * floors every pair at 0.0, so the rescue returns before firing a single fetch.
     */
    private suspend fun rescueDroppedInMigration(
        source: Source,
        dropped: List<SManga>,
        original: Manga,
        prefetched: Map<String, FetchedUndecided> = emptyMap(),
    ): RescueOutcome {
        val originalDescription = original.description?.takeIf { it.isNotBlank() } ?: return RescueOutcome(emptyList())
        val rescued = mutableListOf<SManga>()
        val undecided = mutableListOf<SManga>()
        for (manga in dropped) {
            val description = manga.description
            if (description.isNullOrBlank()) {
                undecided += manga
            } else if (DescriptionSearchPolicy.isDescriptionStrong(
                    originalDescription,
                    description,
                    Romanizer::romanize,
                )
            ) {
                rescued += manga
            }
        }
        // fork.86 partial 1: the chapter delay of a rescued candidate, from the SAME
        // sheet fetch that judged its description (fetchRescueChapterCounts — the
        // single-title migration only; Explorar never reaches this branch). The
        // delay itself is computed by chapterDelaysForFetched, the one badge rule
        // every migration description path shares.
        val fetchedRescued = mutableListOf<FetchedUndecided>()
        // Sheets the description-first pass already fetched ride along: judged
        // here without a second request, and they count against the SAME
        // per-source budget — this rescue only spends what is left of it.
        val toFetch = mutableListOf<SManga>()
        for (manga in undecided) {
            val known = prefetched[manga.url]
            if (known == null) {
                toFetch += manga
            } else if (known.description != null &&
                DescriptionSearchPolicy.isDescriptionStrong(
                    originalDescription,
                    known.description,
                    Romanizer::romanize,
                )
            ) {
                rescued += known.manga
                fetchedRescued += known
            }
        }
        val remainingBudget =
            (descriptionFetchBudget - prefetched.size).coerceAtLeast(0)
        for (fetched in fetchUndecidedDescriptions(source, toFetch.take(remainingBudget))) {
            val description = fetched.description
            if (description != null &&
                DescriptionSearchPolicy.isDescriptionStrong(originalDescription, description, Romanizer::romanize)
            ) {
                rescued += fetched.manga
                fetchedRescued += fetched
            }
        }
        return RescueOutcome(rescued, chapterDelaysForFetched(source, original, fetchedRescued))
    }

    /**
     * The chapter delay («Va N caps atrás») of fetched candidates, from the SAME
     * sheet fetch that judged their descriptions — never a second request. The
     * original's figures are the LOCAL library ones (libraryChapterCount /
     * libraryLatestChapter, no network). ChapterDifferencePolicy is the only
     * rule, measured by LATEST chapter when both latests are known (afinado,
     * 2026-12-16) and by count otherwise: a candidate whose figure is unknown
     * (the fetch reported none) or an original whose local figure is unknown is
     * NOT judged — no delay is shown and nothing is discarded; in «migrar uno»
     * the owner picks by hand anyway, so the delay is a visible preference
     * (the card badge), never a gate.
     */
    private suspend fun chapterDelaysForFetched(
        source: Source,
        original: Manga,
        fetchedCandidates: List<FetchedUndecided>,
    ): Map<String, Int> {
        val chaptersBehindByUrl = mutableMapOf<String, Int>()
        var originalCount: Int? = null
        var originalCountRead = false
        var originalLatest: Double? = null
        var originalLatestRead = false
        for (fetched in fetchedCandidates) {
            val candidateLatest = fetched.latestChapter
            if (candidateLatest != null && !originalLatestRead) {
                originalLatest = libraryLatestChapter(original)
                originalLatestRead = true
            }
            val knownOriginalLatest = originalLatest
            if (candidateLatest != null && knownOriginalLatest != null) {
                val behind = ChapterDifferencePolicy.chaptersBehindByLatest(
                    knownOriginalLatest,
                    candidateLatest,
                )
                if (behind > 0) {
                    chaptersBehindByUrl[fetched.manga.url] = behind
                    val withinPreference = ChapterDifferencePolicy.autoPickAllowedByLatest(
                        knownOriginalLatest,
                        candidateLatest,
                    )
                    logcat(LogPriority.INFO) {
                        "SearchFilter: ${source.name} «${fetched.manga.title}» va $behind caps " +
                            "atrás del original (último $candidateLatest de $knownOriginalLatest); " +
                            "preferencia de ${ChapterDifferencePolicy.MAX_PREFERRED_CHAPTERS_BEHIND}: " +
                            if (withinPreference) "dentro" else "fuera"
                    }
                }
                continue
            }
            val candidateCount = fetched.chapterCount
            if (candidateCount != null) {
                if (!originalCountRead) {
                    originalCount = libraryChapterCount(original)
                    originalCountRead = true
                }
                val knownOriginal = originalCount
                if (knownOriginal != null) {
                    val behind = ChapterDifferencePolicy.chaptersBehind(knownOriginal, candidateCount)
                    if (behind > 0) {
                        chaptersBehindByUrl[fetched.manga.url] = behind
                        val withinPreference = ChapterDifferencePolicy.autoPickAllowed(
                            knownOriginal,
                            candidateCount,
                        )
                        logcat(LogPriority.INFO) {
                            "SearchFilter: ${source.name} «${fetched.manga.title}» va $behind caps " +
                                "atrás del original ($candidateCount de $knownOriginal); " +
                                "preferencia de ${ChapterDifferencePolicy.MAX_PREFERRED_CHAPTERS_BEHIND}: " +
                                if (withinPreference) "dentro" else "fuera"
                        }
                    }
                }
            }
        }
        return chaptersBehindByUrl
    }

    /**
     * Global-search branch: the query against the candidate's description, the exact
     * TITLE_OR_DESCRIPTION rescue Explorar runs — only when the Ajustes mode allows the
     * description criterion at all (TITLE keeps P6 exactly, no rescue and not one fetch) and
     * only for a query with at least two significant tokens (the policy's own one-word
     * rule). Page-boilerplate tokens never rescue ([DescriptionSearchPolicy.commonTokens]).
     */
    private suspend fun rescueDroppedInGlobalSearch(
        source: Source,
        query: String,
        page: List<SManga>,
        dropped: List<SManga>,
    ): List<SManga> {
        if (preferences.descriptionSearchMode.get() == DescriptionSearchMode.TITLE) return emptyList()
        if (SearchRelevancePolicy.significantTokens(query).size < 2) return emptyList()
        val common = DescriptionSearchPolicy.commonTokens(page.map { it.description })
        val rescued = mutableListOf<SManga>()
        val undecided = mutableListOf<SManga>()
        for (manga in dropped) {
            val description = manga.description
            if (description.isNullOrBlank()) {
                undecided += manga
            } else if (DescriptionSearchPolicy.matchesDescription(query, description, common)) {
                rescued += manga
            }
        }
        for (fetched in fetchUndecidedDescriptions(source, undecided)) {
            val description = fetched.description
            if (description != null && DescriptionSearchPolicy.matchesDescription(query, description, common)) {
                rescued += fetched.manga
            }
        }
        return rescued
    }

    /** One undecided candidate after its sheet fetch: description and (migration only) chapter count. */
    private data class FetchedUndecided(
        val manga: SManga,
        val description: String?,
        val chapterCount: Int? = null,
        val latestChapter: Double? = null,
    )

    /**
     * Medición de fases (2026-12-31): the ficha funnel is ONE door — every
     * sheet fetch of every rescue path passes through here — so this wrapper
     * times the batch and accumulates it into the source's open phase record
     * (persisted at once, like every measurement write). Untimed when no
     * record is open for the source (Explorar, healing).
     */
    private suspend fun fetchUndecidedDescriptions(
        source: Source,
        undecided: List<SManga>,
    ): List<FetchedUndecided> {
        val entryId = phaseEntryBySource[source.id]
            ?: return fetchUndecidedDescriptionsInner(source, undecided)
        val startedAtMs = System.currentTimeMillis()
        val fetched = fetchUndecidedDescriptionsInner(source, undecided)
        synchronized(phaseLogLock) {
            phaseLog.recordFichas(
                entryId,
                elapsedMs = System.currentTimeMillis() - startedAtMs,
                fetchedCount = fetched.size,
                presentedCount = undecided.size,
            )
            persistPhaseLogLocked()
        }
        return fetched
    }

    /**
     * The undecided candidates' descriptions, within this flow's per-source budget
     * (descriptionFetchBudget) — the fetcher throttles (3 concurrent) and times out
     * (20 s) each one; over-cap candidates stay dropped where a cap applies.
     */
    private suspend fun fetchUndecidedDescriptionsInner(
        source: Source,
        undecided: List<SManga>,
    ): List<FetchedUndecided> = coroutineScope {
        undecided.take(descriptionFetchBudget)
            .map { manga ->
                async {
                    if (fetchRescueChapterCounts) {
                        // fork.86 partial 1: the same ONE fetch, with chapters — no
                        // second request per candidate, same cap/gate/timeout.
                        val sheet = descriptionFetcher.fetchWithChapters(source, manga.url, manga.description)
                        FetchedUndecided(manga, sheet?.description, sheet?.chapterCount, sheet?.latestChapter)
                    } else {
                        FetchedUndecided(
                            manga,
                            descriptionFetcher.fetch(source, manga.url, manga.description),
                        )
                    }
                }
            }
            .awaitAll()
    }

    private fun updateItem(source: Source, result: SearchItemResult) {
        state.update { currentState ->
            val newItems = currentState.items + (source to result)
            currentState.copy(
                items = newItems.toSortedMap(sortComparator(newItems)),
            )
        }
    }

    fun setMigrateDialog(currentId: Long, target: Manga) {
        viewModelScope.launch(Dispatchers.IO) {
            val current = getManga.await(currentId) ?: return@launch
            state.update { it.copy(dialog = Dialog.Migrate(target, current)) }
        }
    }

    fun clearDialog() {
        state.update { it.copy(dialog = null) }
    }

    @Immutable
    data class State(
        val from: Manga? = null,
        val searchQuery: String? = null,
        val sourceFilter: SourceFilter = SourceFilter.PinnedOnly,
        val onlyShowHasResults: Boolean = false,
        val items: Map<Source, SearchItemResult> = mapOf(),
        /** True once a completed search left at least one source that never answered. */
        val unresponsiveReportReady: Boolean = false,
        val dialog: Dialog? = null,
        /** True once the current search run has settled: its engine log can be shared. */
        val engineReportReady: Boolean = false,
    ) {
        val progress: Int = items.count { it.value !is SearchItemResult.Loading }
        val total: Int = items.size
        val filteredItems = items.filter { (_, result) -> result.isVisible(onlyShowHasResults) }
    }

    sealed interface Dialog {
        data class Migrate(val target: Manga, val current: Manga) : Dialog
    }
}

enum class SourceFilter {
    All,
    PinnedOnly,
}

sealed interface SearchItemResult {
    data object Loading : SearchItemResult

    data class Error(
        val throwable: Throwable,
    ) : SearchItemResult

    data class Success(
        val result: List<Manga>,
        /**
         * URLs of the results P6 dropped that a strong description match rescued — the
         * candidates whose TITLE missed but whose DESCRIPTION hit. The migration screen
         * marks them («coincidencia por descripción») and never lets them auto-select into
         * the bulk run; global search shows them last in their source's row.
         */
        val rescuedByDescription: Set<String> = emptySet(),
        /**
         * fork.86 partial 1: per-URL chapter delay («Va N caps atrás») of the
         * rescued-by-description candidates whose sheet fetch reported a chapter
         * count, measured by ChapterDifferencePolicy against the library copy's
         * local count. Only delays > 0 are present; a candidate with an unknown
         * count (or an unknown original count) is absent — not judged. Shown as
         * a badge on the result card; it never discards or auto-picks anything.
         */
        val chaptersBehindByUrl: Map<String, Int> = emptyMap(),
    ) : SearchItemResult {
        val isEmpty: Boolean
            get() = result.isEmpty()
    }

    fun isVisible(onlyShowHasResults: Boolean): Boolean {
        return !onlyShowHasResults || (this is Success && !this.isEmpty)
    }
}
