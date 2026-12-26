package fork.core.network

/**
 * What called the WebView fallback (the secondary engine) into action for one
 * attempt: the trigger the primary engine presented when it handed the request
 * over. The classes matter because each one accuses a different layer — a
 * deterministic HTTP code is the site's door policy, a challenge page served
 * with a success code is a wall in disguise, and a network exception is the
 * connection itself.
 */
enum class FallbackTriggerKind {
    /** The primary engine received a deterministic HTTP error code. */
    HTTP_CODE,

    /** A success response whose body was an anti-bot challenge page. */
    CHALLENGE_PAGE,

    /** The primary engine threw an I/O exception. */
    NETWORK_EXCEPTION,
}

/**
 * How one WebView fallback attempt ended. The classes are the owner's
 * diagnostic model for the secondary engine (2026-12-17): «still challenged»
 * accuses the site's wall, «cleared but fetch failed» accuses the fork's own
 * bridge, and a load error accuses the connection — three different fixes that
 * today all read as a plain «failed».
 */
enum class FallbackOutcomeKind {
    /** The fallback returned a response that replaced the original one. */
    DELIVERED,

    /** The browser's own answer was still a challenge page. */
    STILL_CHALLENGED,

    /** The challenge yielded (clearance changed) but the re-issued fetch failed afterwards. */
    CLEARED_BUT_FETCH_FAILED,

    /** The page itself failed to load in the WebView (main-frame load error). */
    LOAD_ERROR,

    /** The attempt produced neither a response nor a failure text within its time budget. */
    TIMEOUT,

    /** The site answered an HTTP error through the fallback too. */
    FALLBACK_HTTP_ERROR,

    /** The in-page fetch or the bridge protocol failed. */
    FETCH_ERROR,

    /** The response exceeded the fallback's own size cap. */
    TOO_LARGE,

    /** The WebView renderer process died mid-attempt. */
    RENDERER_GONE,

    /** No WebView could be created on the device. */
    NO_WEBVIEW,
}

/**
 * The raw facts of one fallback attempt, exactly as the network layer recorded
 * them. Classification into a [FallbackOutcomeKind] happens in
 * [FallbackOutcomeClassifier] (ADR-001: the decision lives here, the Android
 * side only collects facts). [atTime] arrives preformatted from the caller so
 * this module stays free of clock and timezone concerns.
 */
data class FallbackAttemptFacts(
    val triggerKind: FallbackTriggerKind,
    /** The HTTP code that triggered the attempt; only for [FallbackTriggerKind.HTTP_CODE]. */
    val triggerCode: Int? = null,
    /** The exception's simple class name; only for [FallbackTriggerKind.NETWORK_EXCEPTION]. */
    val triggerErrorKind: String? = null,
    /** A challenge was observed during the attempt (header or wall-shaped page). */
    val challengeSeen: Boolean = false,
    /** The clearance cookie changed during the attempt: the challenge yielded. */
    val clearanceEarned: Boolean = false,
    /** The browser's final answer was still a challenge page. */
    val stillChallenged: Boolean = false,
    /** The fallback delivered the response that replaced the original. */
    val delivered: Boolean = false,
    /**
     * The controlled failure text the fetch session recorded («load error: …»,
     * «response too large», …). Null when the attempt neither delivered nor
     * recorded a failure — the timeout case.
     */
    val failureText: String? = null,
    /** The attempt reused a warm pooled WebView instead of loading the page cold. */
    val warmEngine: Boolean = false,
    val atTime: String,
    /** The attempt's raw timestamp, for run slicing in [WebViewFallbackReport.sliceRun]. */
    val atMs: Long = 0L,
)

/**
 * What the search layer finally got from one source's extension, the layer
 * above the engine: how many titles the extension itself read from the
 * response it was handed (counted before the app's own filters discard any),
 * or the error its read ended with. The engine's «delivered» never implied
 * the extension could parse what arrived — a live site behind a stale
 * extractor delivers fine and reads zero — so the report carries both
 * layers' last word per host and lets the reader join them.
 */
data class ExtensionOutcomeFacts(
    /** Titles the extension read; null when the search ended in an error instead. */
    val results: Int? = null,
    /** The error's simple class name; null when the search returned (even with zero). */
    val errorKind: String? = null,
    val atTime: String,
    /** The outcome's raw timestamp, for run slicing in [WebViewFallbackReport.sliceRun]. */
    val atMs: Long = 0L,
)

/**
 * Classifies one attempt from its raw facts. First match wins, in an order
 * that keeps the narrative honest: a delivery beats everything; a final
 * challenge beats the failure text (the session may carry both signals, and
 * the wall is the story); no failure text at all means the clock ran out; an
 * HTTP error answered through the fallback is the site's answer, whether or
 * not a clearance was earned on the way; a clearance earned before the
 * failure means the wall fell and the fork's own re-issue is what failed,
 * whatever its specific error was.
 */
object FallbackOutcomeClassifier {

    fun classify(facts: FallbackAttemptFacts): FallbackOutcomeKind = when {
        facts.delivered -> FallbackOutcomeKind.DELIVERED
        facts.stillChallenged -> FallbackOutcomeKind.STILL_CHALLENGED
        facts.failureText == null -> FallbackOutcomeKind.TIMEOUT
        facts.failureText.startsWith(FALLBACK_HTTP_PREFIX) -> FallbackOutcomeKind.FALLBACK_HTTP_ERROR
        facts.clearanceEarned -> FallbackOutcomeKind.CLEARED_BUT_FETCH_FAILED
        facts.failureText.startsWith(LOAD_ERROR_PREFIX) -> FallbackOutcomeKind.LOAD_ERROR
        facts.failureText == TOO_LARGE_TEXT -> FallbackOutcomeKind.TOO_LARGE
        facts.failureText == RENDERER_GONE_TEXT -> FallbackOutcomeKind.RENDERER_GONE
        facts.failureText == NO_WEBVIEW_TEXT -> FallbackOutcomeKind.NO_WEBVIEW
        else -> FallbackOutcomeKind.FETCH_ERROR
    }

    // The controlled texts the fetch session/interceptor record; they are the
    // session protocol's own strings (FetchSession / WebViewFetchFallbackInterceptor).
    private const val FALLBACK_HTTP_PREFIX = "fallback returned HTTP "
    private const val LOAD_ERROR_PREFIX = "load error:"
    private const val TOO_LARGE_TEXT = "response too large"
    private const val RENDERER_GONE_TEXT = "webview renderer gone"
    private const val NO_WEBVIEW_TEXT = "no webview available"
}

/**
 * One host's fallback record for the report: the scope's totals plus the
 * last attempt's facts. Only the LAST attempt
 * carries a narrative — the totals say how much, the last attempt says what
 * happened most recently; the report declares both rules in its own text.
 */
data class FallbackHostRecord(
    val host: String,
    val attempts: Int,
    val successes: Int,
    val failures: Int,
    /** Attempts the policy wanted to make but the per-host cooldown suppressed. */
    val suppressedByCooldown: Int = 0,
    val lastAttempt: FallbackAttemptFacts? = null,
    /** The extension's last search outcome for this host, when one was recorded. */
    val lastOutcome: ExtensionOutcomeFacts? = null,
)

/** Everything [WebViewFallbackReport] renders. */
data class WebViewFallbackReportData(
    val generatedAt: String,
    /**
     * The scope line's content after «Alcance: » — the caller declares the
     * window its records cover (the persisted record, or one search run), so
     * the same renderer serves both without lying about either.
     */
    val scopeLine: String,
    /** What the report says when no host has activity in the scope. */
    val emptyText: String,
    val hosts: List<FallbackHostRecord>,
)

/**
 * The shareable plain-text log of the secondary engine: per host, whether the
 * WebView fallback was called, why, and how its last attempt ended — the
 * counterpart of the source probe for the engine that works underneath it.
 * Pure text building (ADR-001): the app collects the records and passes them in.
 */
object WebViewFallbackReport {

    fun render(data: WebViewFallbackReportData): String = buildString {
        appendLine("MihonFix — registro del motor secundario (respaldo WebView)")
        appendLine("Fecha: ${data.generatedAt}")
        appendLine("Alcance: ${data.scopeLine}")
        if (data.hosts.isEmpty()) {
            appendLine()
            appendLine(data.emptyText)
            return@buildString
        }
        val attempts = data.hosts.sumOf { it.attempts }
        val successes = data.hosts.sumOf { it.successes }
        val failures = data.hosts.sumOf { it.failures }
        val suppressed = data.hosts.sumOf { it.suppressedByCooldown }
        appendLine(
            "Hosts con actividad: ${data.hosts.size} · Intentos: $attempts · " +
                "Entregó: $successes · No entregó: $failures · Frenados por enfriamiento: $suppressed",
        )
        appendLine()
        appendLine(
            "Cómo se cuenta: «entregó» suma solo los intentos en que el respaldo devolvió una " +
                "respuesta que sustituyó a la original. Los totales cubren todo el período; la " +
                "clase por host es la de su ÚLTIMO intento. La línea «Extensión» es la última " +
                "búsqueda de esa fuente en el período: cuántos títulos logró leer su extensión " +
                "(antes de los filtros de la app) o el error con que terminó — que el motor " +
                "haya entregado no garantiza que la extensión haya podido leerlo.",
        )
        val lastByKind = data.hosts.mapNotNull { it.lastAttempt }
            .groupingBy { FallbackOutcomeClassifier.classify(it) }
            .eachCount()
        if (lastByKind.isNotEmpty()) {
            appendLine("Último intento de cada host, por clase:")
            for (kind in FallbackOutcomeKind.entries) {
                val count = lastByKind[kind] ?: continue
                appendLine("  ${outcomeLabel(kind)}: $count")
            }
        }
        val ordered = data.hosts.sortedWith(
            compareByDescending<FallbackHostRecord> { it.failures }
                .thenByDescending { it.attempts }
                .thenBy { it.host },
        )
        for (record in ordered) {
            appendLine()
            appendLine(
                "■ ${record.host} — intentos ${record.attempts} · " +
                    "entregó ${record.successes} · no entregó ${record.failures}",
            )
            if (record.suppressedByCooldown > 0) {
                appendLine("  Frenados por enfriamiento: ${record.suppressedByCooldown}")
            }
            record.lastAttempt?.let { facts ->
                appendLine("  Último intento (${facts.atTime}): ${triggerLabel(facts)}${challengeLabel(facts)}")
                appendLine(
                    "  Motor: ${if (facts.warmEngine) "caliente (sin recargar la página)" else "frío (con carga de página)"}",
                )
                appendLine("  Salida: ${outcomeLabel(FallbackOutcomeClassifier.classify(facts))}")
                facts.failureText?.let { appendLine("  Detalle: $it") }
            }
            record.lastOutcome?.let { outcome ->
                appendLine("  Extensión (${outcome.atTime}): ${extensionOutcomeLabel(outcome)}")
            }
        }
    }

    /**
     * Cuts one search run out of the accumulated record: the caller snapshots
     * the records when the run starts ([baseline]) and again when it shares
     * ([current]); what comes back is only what the run itself did — per-host
     * deltas, plus the last attempt's narrative when that attempt happened
     * inside the run ([FallbackAttemptFacts.atMs] at or after [runStartMs]);
     * the extension outcome obeys the same gate, so a run never borrows an
     * outcome an earlier search recorded.
     * A host the run only met through the cooldown still appears, with zero
     * attempts and its suppressed count: being turned away is run activity
     * too. Deltas clamp at zero — a host evicted from the bounded record and
     * re-added between the two snapshots restarts its totals, and the slice
     * understates rather than inventing.
     */
    fun sliceRun(
        baseline: List<FallbackHostRecord>,
        current: List<FallbackHostRecord>,
        runStartMs: Long,
    ): List<FallbackHostRecord> {
        val baseByHost = baseline.associateBy { it.host }
        return current.mapNotNull { now ->
            val base = baseByHost[now.host]
            val attempts = (now.attempts - (base?.attempts ?: 0)).coerceAtLeast(0)
            val suppressed = (now.suppressedByCooldown - (base?.suppressedByCooldown ?: 0)).coerceAtLeast(0)
            if (attempts == 0 && suppressed == 0) return@mapNotNull null
            FallbackHostRecord(
                host = now.host,
                attempts = attempts,
                successes = (now.successes - (base?.successes ?: 0)).coerceAtLeast(0),
                failures = (now.failures - (base?.failures ?: 0)).coerceAtLeast(0),
                suppressedByCooldown = suppressed,
                lastAttempt = now.lastAttempt?.takeIf { it.atMs >= runStartMs },
                lastOutcome = now.lastOutcome?.takeIf { it.atMs >= runStartMs },
            )
        }
    }

    private fun extensionOutcomeLabel(outcome: ExtensionOutcomeFacts): String = when {
        outcome.errorKind != null -> "su última búsqueda terminó en error (${outcome.errorKind})"
        outcome.results == null || outcome.results == 0 -> "no leyó ningún título en su última búsqueda"
        outcome.results == 1 -> "leyó 1 título en su última búsqueda"
        else -> "leyó ${outcome.results} títulos en su última búsqueda"
    }

    private fun triggerLabel(facts: FallbackAttemptFacts): String = when (facts.triggerKind) {
        FallbackTriggerKind.HTTP_CODE -> "disparo por código HTTP ${facts.triggerCode ?: "?"}"
        FallbackTriggerKind.CHALLENGE_PAGE -> "disparo por página-desafío servida con 200"
        FallbackTriggerKind.NETWORK_EXCEPTION -> "disparo por excepción de red (${facts.triggerErrorKind ?: "?"})"
    }

    private fun challengeLabel(facts: FallbackAttemptFacts): String = when {
        !facts.challengeSeen -> ""
        facts.clearanceEarned -> " · desafío visto, cedió"
        else -> " · desafío visto, no cedió"
    }

    private fun outcomeLabel(kind: FallbackOutcomeKind): String = when (kind) {
        FallbackOutcomeKind.DELIVERED -> "entregó"
        FallbackOutcomeKind.STILL_CHALLENGED -> "siguió en desafío"
        FallbackOutcomeKind.CLEARED_BUT_FETCH_FAILED -> "el desafío cedió pero el fetch falló"
        FallbackOutcomeKind.LOAD_ERROR -> "error de carga de la página"
        FallbackOutcomeKind.TIMEOUT -> "timeout (sin respuesta en el plazo)"
        FallbackOutcomeKind.FALLBACK_HTTP_ERROR -> "el sitio respondió un error HTTP también por el respaldo"
        FallbackOutcomeKind.FETCH_ERROR -> "error del fetch en el navegador"
        FallbackOutcomeKind.TOO_LARGE -> "respuesta demasiado grande"
        FallbackOutcomeKind.RENDERER_GONE -> "el renderizador WebView murió"
        FallbackOutcomeKind.NO_WEBVIEW -> "sin WebView disponible"
    }
}
