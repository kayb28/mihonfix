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
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.online.HttpSource
import fork.core.network.FallbackAttemptFacts
import fork.core.network.FallbackHostRecord
import fork.core.network.FallbackTriggerKind
import fork.core.network.WebViewFallbackReport
import fork.core.network.WebViewFallbackReportData
import fork.core.repair.RepairFailureKind
import fork.core.repair.RepairFailureReason
import fork.core.repair.RepairFailureReasonPolicy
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
import eu.kanade.tachiyomi.network.interceptor.FallbackTriggerKind as CaptureTriggerKind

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

    fun runProbe() {
        if (_state.value.running) return
        probeJob = viewModelScope.launch {
            // The probe's set is the global search's set (the languages the user reads),
            // PLUS the disabled sources: a run must be able to find one that came back
            // to life so «apply results» can re-enable it (the owner's two-way workflow).
            // Both preference sets are read fresh on every run.
            val enabledLanguages = sourcePreferences.enabledLanguages.get()
            val disabled = sourcePreferences.disabledSources.get()
            val sources = sourceManager.getOnlineSources().filter {
                it.lang in enabledLanguages
            }
            _state.update {
                it.copy(rows = emptyList(), running = true, done = 0, total = sources.size, appliedSummary = null)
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
                _state.update { it.copy(running = false) }
            }
        }
    }

    fun stopProbe() {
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
        val currentDisabled = sourcePreferences.disabledSources.get()
        val change = SourceProbeApplyPolicy.apply(
            currentDisabled = currentDisabled,
            results = state.rows.associate { it.sourceId.toString() to it.verdict.status },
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
            )
        }
    }

    /**
     * The shareable plain-text log of the secondary engine: the WebView
     * fallback's per-host record (NetworkHelper → interceptor → policy),
     * mapped to the fork-core report types. Independent of any probe run —
     * the record accumulates from all the app's traffic since it started.
     */
    fun buildEngineReport(): String {
        val generatedAt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date())
        val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
        return WebViewFallbackReport.render(
            WebViewFallbackReportData(
                generatedAt = generatedAt,
                hosts = networkHelper.webViewFallbackUsage().map { summary ->
                    FallbackHostRecord(
                        host = summary.host,
                        attempts = summary.attempts,
                        successes = summary.successes,
                        failures = summary.failures,
                        suppressedByCooldown = summary.suppressedByCooldown,
                        lastAttempt = summary.lastAttempt?.let { attempt ->
                            FallbackAttemptFacts(
                                triggerKind = attempt.triggerKind.toReportKind(),
                                triggerCode = attempt.triggerCode,
                                triggerErrorKind = attempt.triggerErrorKind,
                                challengeSeen = attempt.challengeSeen,
                                clearanceEarned = attempt.clearanceEarned,
                                stillChallenged = attempt.stillChallenged,
                                delivered = attempt.delivered,
                                failureText = attempt.failureText,
                                warmEngine = attempt.warmEngine,
                                atTime = timeFormat.format(Date(attempt.usedAtMs)),
                            )
                        },
                    )
                },
            ),
        )
    }

    private fun CaptureTriggerKind.toReportKind(): FallbackTriggerKind = when (this) {
        CaptureTriggerKind.HTTP_CODE -> FallbackTriggerKind.HTTP_CODE
        CaptureTriggerKind.CHALLENGE_PAGE -> FallbackTriggerKind.CHALLENGE_PAGE
        CaptureTriggerKind.NETWORK_EXCEPTION -> FallbackTriggerKind.NETWORK_EXCEPTION
    }

    /** The shareable plain-text report of the current rows, for the screen's share button. */
    fun buildReport(): String {
        val generatedAt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date())
        return SourceProbeReport.format(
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
        )
    }

    private suspend fun probeSource(source: HttpSource, isDisabled: Boolean) {
        val started = System.nanoTime()
        var searchOk = false
        var searchAttempts = 0
        var searchFailure: RepairFailureReason? = null
        while (searchAttempts < SourceProbePolicy.SEARCH_ATTEMPTS && !searchOk) {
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
        _state.update { state ->
            state.copy(
                rows = (state.rows + row).sortedWith(ROW_ORDER),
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
