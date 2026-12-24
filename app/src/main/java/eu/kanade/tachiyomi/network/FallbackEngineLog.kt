package eu.kanade.tachiyomi.network

import eu.kanade.tachiyomi.network.interceptor.HostFallbackSummary
import eu.kanade.tachiyomi.network.interceptor.primaryErrorFacts
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.online.HttpSource
import fork.core.network.ExtensionOutcomeFacts
import fork.core.network.FallbackAttemptFacts
import fork.core.network.FallbackHostRecord
import fork.core.network.WebViewFallbackReport
import fork.core.network.WebViewFallbackReportData
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import eu.kanade.tachiyomi.network.interceptor.FallbackTriggerKind as CaptureTriggerKind
import fork.core.network.FallbackTriggerKind as ReportTriggerKind

/**
 * Registro del motor: builds the secondary engine's shareable logs from the
 * fallback's recorded usage (NetworkHelper → interceptor → policy), mapping
 * the capture types to the fork-core report types (ADR-001: the app collects,
 * fork-core decides and renders). Two scopes: the whole persisted record
 * (the source probe's button) and one search run (the search flows' share,
 * cut between the snapshot taken when the run started and the current one).
 */
object FallbackEngineLog {

    /** The current per-host record, mapped to report types. */
    fun snapshot(networkHelper: NetworkHelper): List<FallbackHostRecord> =
        networkHelper.webViewFallbackUsage().map { it.toReportRecord() }

    /**
     * Records what one source's extension finally made of its search — the
     * titles it read, or the error its read ended with — under the source's
     * host, where the report joins it with the engine's own record. Sources
     * without an HTTP base URL have no host to join under and are skipped.
     */
    fun recordSearchOutcome(networkHelper: NetworkHelper, source: Source, results: Int?, error: Throwable?) {
        val host = (source as? HttpSource)?.baseUrl?.toHttpUrlOrNull()?.host ?: return
        val errorDetail = error?.let { throwable ->
            val (rootKind, rootDetail) = primaryErrorFacts(throwable)
            if (rootDetail != null) "$rootKind: $rootDetail" else rootKind
        }
        networkHelper.recordSearchOutcome(
            host = host,
            results = results,
            errorKind = error?.let { it::class.java.simpleName },
            errorDetail = errorDetail,
        )
    }

    /** The whole persisted record, as the source probe shares it. */
    fun fullReport(networkHelper: NetworkHelper): String {
        val periodStart = networkHelper.webViewFallbackPeriodStart()
        val scope = if (periodStart != null) {
            "actividad guardada en disco desde el ${dateTime(periodStart)} " +
                "(persiste al cerrar la app; tope de 128 hosts, LRU)."
        } else {
            "actividad guardada en disco (persiste al cerrar la app; tope de 128 hosts, LRU)."
        }
        return render(scope, "Sin actividad del respaldo registrada.", snapshot(networkHelper))
    }

    /** Only what one search run did, cut from the record between two snapshots. */
    fun runReport(
        networkHelper: NetworkHelper,
        baseline: List<FallbackHostRecord>,
        runStartMs: Long,
        flowLabel: String,
    ): String {
        val slice = WebViewFallbackReport.sliceRun(baseline, snapshot(networkHelper), runStartMs)
        return render(
            scopeLine = "esta corrida de $flowLabel (desde las ${time(runStartMs)}).",
            emptyText = "El respaldo no actuó en esta corrida.",
            hosts = slice,
        )
    }

    private fun render(scopeLine: String, emptyText: String, hosts: List<FallbackHostRecord>): String =
        WebViewFallbackReport.render(
            WebViewFallbackReportData(
                generatedAt = dateTime(System.currentTimeMillis()),
                scopeLine = scopeLine,
                emptyText = emptyText,
                hosts = hosts,
            ),
        )

    private fun HostFallbackSummary.toReportRecord(): FallbackHostRecord = FallbackHostRecord(
        host = host,
        attempts = attempts,
        successes = successes,
        failures = failures,
        suppressedByCooldown = suppressedByCooldown,
        lastAttempt = lastAttempt?.let { attempt ->
            FallbackAttemptFacts(
                triggerKind = attempt.triggerKind.toReportKind(),
                triggerCode = attempt.triggerCode,
                triggerErrorKind = attempt.triggerErrorKind,
                triggerRootErrorKind = attempt.triggerRootErrorKind,
                triggerErrorDetail = attempt.triggerErrorDetail,
                challengeSeen = attempt.challengeSeen,
                clearanceEarned = attempt.clearanceEarned,
                stillChallenged = attempt.stillChallenged,
                delivered = attempt.delivered,
                failureText = attempt.failureText,
                warmEngine = attempt.warmEngine,
                atTime = time(attempt.usedAtMs),
                atMs = attempt.usedAtMs,
            )
        },
        lastOutcome = lastSearchOutcome?.let { outcome ->
            ExtensionOutcomeFacts(
                results = outcome.results,
                errorKind = outcome.errorKind,
                atTime = time(outcome.atMs),
                errorDetail = outcome.errorDetail,
                atMs = outcome.atMs,
            )
        },
    )

    private fun CaptureTriggerKind.toReportKind(): ReportTriggerKind = when (this) {
        CaptureTriggerKind.HTTP_CODE -> ReportTriggerKind.HTTP_CODE
        CaptureTriggerKind.CHALLENGE_PAGE -> ReportTriggerKind.CHALLENGE_PAGE
        CaptureTriggerKind.NETWORK_EXCEPTION -> ReportTriggerKind.NETWORK_EXCEPTION
    }

    private fun dateTime(ms: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(ms))

    private fun time(ms: Long): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms))
}
