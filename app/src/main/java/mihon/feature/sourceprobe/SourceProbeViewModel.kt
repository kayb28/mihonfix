package mihon.feature.sourceprobe

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import eu.kanade.domain.source.interactor.ToggleSource
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.network.FallbackEngineLog
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.online.HttpSource
import fork.core.repair.RepairFailureKind
import fork.core.repair.RepairFailureReason
import fork.core.repair.RepairFailureReasonPolicy
import fork.core.search.SourcePhaseTimingLog
import fork.core.source.ProbeApplyGuard
import fork.core.source.ProbeRunGate
import fork.core.sources.SourceProbeApplyPolicy
import fork.core.sources.SourceProbePolicy
import fork.core.sources.SourceProbeReport
import fork.core.sources.SourceProbeReportRow
import fork.core.sources.SourceProbeStatus
import fork.core.sources.SourceProbeVerdict
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import tachiyomi.domain.source.service.SourceManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One probed source: its identity plus the policy's verdict and the time the probe took. */
data class SourceProbeRow(
    val sourceId: Long,
    val name: String,
    val lang: String,
    val verdict: SourceProbeVerdict,
    val elapsedMs: Long,
    val disabled: Boolean,
)

data class SourceProbeState(
    val rows: List<SourceProbeRow> = emptyList(),
    val running: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    /** (disabledNow, enabledNow) of the last «apply results», null until applied. */
    val appliedSummary: Pair<Int, Int>? = null,
    val partial: Boolean = false,
    val awaitingPartialConfirm: Boolean = false,
)

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class SourceProbeViewModel(
    private val sourceManager: SourceManager,
    private val sourcePreferences: SourcePreferences,
    private val toggleSource: ToggleSource,
    private val networkHelper: NetworkHelper,
) : ViewModel() {

    private val _state = MutableStateFlow(SourceProbeState())
    val state: StateFlow<SourceProbeState> = _state.asStateFlow()

    private var probeJob: Job? = null
    private val gate = ProbeRunGate()
    private var disabledSnapshot: Set<String> = emptySet()

    @Volatile private var stopped = false

    fun runProbe() {
        if (!gate.tryAcquire()) return
        stopped = false
        probeJob = viewModelScope.launch {
            // The probe's set is the global search's set (the languages the user reads),
            // PLUS the disabled sources: a run must be able to find one that came back
            // to life so «apply results» can re-enable it (the owner's two-way workflow).
            // Both preference sets are read fresh on every run.
            val enabledLanguages = sourcePreferences.enabledLanguages.get()
            val disabled = sourcePreferences.disabledSources.get()
            disabledSnapshot = disabled
            // F-1/medio 9: disabled sources are probed whatever their language,
            // as the comment above always promised; dedupe by id (alto 4).
            val sources = sourceManager.getOnlineSources()
                .filter { it.lang in enabledLanguages || it.id.toString() in disabled }
                .distinctBy { it.id }
            _state.update {
                it.copy(
                    rows = emptyList(),
                    running = true,
                    done = 0,
                    total = sources.size,
                    appliedSummary = null,
                    partial = false,
                    awaitingPartialConfirm = false,
                )
            }
            try {
                supervisorScope {
                    val semaphore = Semaphore(MAX_PARALLEL_SOURCES)
                    sources.map { source ->
                        // Off the main thread: several extensions fetch with a blocking
                        // call, and Android kills those with NetworkOnMainThreadException
                        // when they run on the UI thread. The first device run (2026-12-16)
                        // proved it: 106 of its 120 «caídas» were that exception on BOTH
                        // doors — the probe measuring itself, not the sources.
                        async(Dispatchers.IO) {
                            semaphore.withPermit {
                                probeSource(source, isDisabled = source.id.toString() in disabled)
                            }
                        }
                    }.awaitAll()
                }
            } finally {
                gate.release()
                _state.update {
                    it.copy(
                        running = false,
                        partial = ProbeApplyGuard.isPartial(it.done, it.total, stopped),
                    )
                }
            }
        }
    }

    fun stopProbe() {
        stopped = true
        probeJob?.cancel()
    }

    /**
     * The two-way sync the owner asked for: DOWN sources get disabled (they stop taxing
     * every search) and disabled sources that answer again get re-enabled; false errors
     * keep their state ([SourceProbeApplyPolicy] owns the rules). Writes go through the
     * same [ToggleSource] interactor as the sources filter screen.
     */
    fun applyResults() {
        val state = _state.value
        if (state.running || state.rows.isEmpty()) return
        if (!ProbeApplyGuard.mayApply(state.partial, state.awaitingPartialConfirm)) {
            _state.update { it.copy(awaitingPartialConfirm = true) }
            return
        }
        val currentDisabled = sourcePreferences.disabledSources.get()
        // Alto 1: never overwrite manual toggles made after the run started,
        // and alto 4: ambiguous duplicate verdicts are dropped, not last-wins.
        val deduped = ProbeApplyGuard.dedupe(
            state.rows.map { it.sourceId },
            state.rows.map { it.verdict.status },
        ).filterKeys { id ->
            (id.toString() in currentDisabled) == (id.toString() in disabledSnapshot)
        }
        val change = SourceProbeApplyPolicy.apply(
            currentDisabled = currentDisabled,
            results = deduped.mapKeys { it.key.toString() },
        )
        val toDisable = (change.newDisabled - currentDisabled).mapNotNull { it.toLongOrNull() }
        val toEnable = (currentDisabled - change.newDisabled).mapNotNull { it.toLongOrNull() }
        if (toDisable.isNotEmpty()) toggleSource.await(toDisable, enable = false)
        if (toEnable.isNotEmpty()) toggleSource.await(toEnable, enable = true)
        _state.update {
            it.copy(
                rows = it.rows.map { row ->
                    row.copy(disabled = row.sourceId.toString() in change.newDisabled)
                },
                appliedSummary = change.disabledNow to change.enabledNow,
                awaitingPartialConfirm = false,
            )
        }
    }

    /**
     * The shareable plain-text log of the secondary engine: the WebView
     * fallback's per-host record, persisted on disk. Independent of any probe
     * run — the record accumulates from all the app's traffic and survives
     * the process. The mapping and rendering live in [FallbackEngineLog].
     */
    fun buildEngineReport(): String {
        val engine = sanitizeReport(FallbackEngineLog.fullReport(networkHelper))
        // Medición de fases (2026-12-31): este informe es la puerta que el
        // dueño efectivamente usa — el de la corrida de migrar uno solo se
        // puede compartir cuando una corrida CIERRA, y la corrida que se
        // mide es la que se corta. La medición persistida de migrar uno se
        // suma acá, legible siempre; es registro de ese flujo, no del sondeo.
        val phaseLog = SourcePhaseTimingLog()
        phaseLog.load(sourcePreferences.migrateSearchPhaseTimings.get())
        return engine + "\n\n" + phaseLog.lastRunReport()
    }

    /** The shareable plain-text report of the current rows, for the screen's share button. */
    fun buildReport(): String {
        val generatedAt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date())
        return sanitizeReport(
            SourceProbeReport.format(
                generatedAt = generatedAt,
                rows = _state.value.rows.map {
                    SourceProbeReportRow(
                        name = it.name,
                        lang = it.lang,
                        verdict = it.verdict,
                        elapsedMs = it.elapsedMs,
                        disabled = it.disabled,
                    )
                },
            ),
        )
    }

    /** Medio 9: cap share text and strip URL query strings (possible tokens). */
    private fun sanitizeReport(report: String): String =
        report.replace(Regex("https?://[^\\s?]+\\?[^\\s]+")) {
            it.value.substringBefore('?') + "?…"
        }.take(MAX_REPORT_CHARS)

    private suspend fun probeSource(source: HttpSource, isDisabled: Boolean) {
        val started = System.nanoTime()
        var searchOk = false
        var searchAttempts = 0
        var searchFailure: RepairFailureReason? = null
        while (searchAttempts < SourceProbePolicy.SEARCH_ATTEMPTS && !searchOk) {
            currentCoroutineContext().ensureActive()
            searchAttempts++
            val failure = runPathCall { source.getSearchManga(1, PROBE_QUERY, source.getFilterList()) }
            if (failure == null) {
                searchOk = true
                searchFailure = null
            } else {
                searchFailure = failure
            }
        }
        var directOk: Boolean? = null
        var directFailure: RepairFailureReason? = null
        if (!searchOk) {
            val failure = runPathCall { source.getPopularManga(1) }
            directOk = failure == null
            directFailure = failure
        }
        val verdict = SourceProbePolicy.classify(
            searchOk = searchOk,
            searchAttempts = searchAttempts,
            searchFailure = searchFailure,
            directOk = directOk,
            directFailure = directFailure,
        )
        val row = SourceProbeRow(
            sourceId = source.id,
            name = source.name,
            lang = source.lang,
            verdict = verdict,
            elapsedMs = (System.nanoTime() - started) / 1_000_000,
            disabled = isDisabled,
        )
        // Alto 3, honest bound: blocking extension calls cannot be killed;
        // stop cancels everything cancellable, no new attempts start, and a
        // late row from a call that ignored cancellation is discarded.
        if (stopped) return
        _state.update { state ->
            state.copy(
                rows = (state.rows.filterNot { it.sourceId == row.sourceId } + row).sortedWith(ROW_ORDER),
                done = state.done + 1,
            )
        }
    }

    /**
     * Runs one door call under the probe timeout. Returns null when the call completed
     * (its results are irrelevant — the probe measures the door, not the catalogue) or
     * the classified failure when it threw or never answered in time.
     */
    private suspend fun runPathCall(call: suspend () -> MangasPage): RepairFailureReason? {
        return try {
            val page = withTimeoutOrNull(ATTEMPT_TIMEOUT_MS) { call() }
            if (page == null) {
                RepairFailureReason(
                    RepairFailureKind.TIMEOUT,
                    "probe timeout after ${ATTEMPT_TIMEOUT_MS / 1000} s",
                )
            } else {
                null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Error) {
            throw e
        } catch (e: Throwable) {
            RepairFailureReasonPolicy.classify(e)
        }
    }

    companion object {
        /** A title virtually every manga catalogue carries; an empty page still counts as an answer. */
        private const val PROBE_QUERY = "one piece"

        /** Per-attempt ceiling: generous enough for a Cloudflare round-trip through the WebView fallback. */
        private const val ATTEMPT_TIMEOUT_MS = 45_000L

        /** Sources probed in parallel — the same fan-out scale the searches themselves use. */
        private const val MAX_PARALLEL_SOURCES = 5
        private const val MAX_REPORT_CHARS = 100_000

        /** Failures first (down, then false errors), then retry-recovered, then healthy; name inside each group. */
        private val ROW_ORDER: Comparator<SourceProbeRow> =
            compareBy<SourceProbeRow> { statusRank(it.verdict.status) }
                .thenBy { it.name.lowercase() }

        private fun statusRank(status: SourceProbeStatus): Int = when (status) {
            SourceProbeStatus.DOWN -> 0
            SourceProbeStatus.FALSE_ERROR_BY_DOOR -> 1
            SourceProbeStatus.OK_AFTER_RETRIES -> 2
            SourceProbeStatus.OK_FIRST_TRY -> 3
        }
    }
}
