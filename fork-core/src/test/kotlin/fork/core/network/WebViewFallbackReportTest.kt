package fork.core.network

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.Test

/**
 * Tests of the secondary-engine log: the outcome classes are the owner's
 * diagnostic model (a wall that never yields, a wall that yielded but whose
 * fetch then failed, and a page that never loaded are three different stories)
 * and the rendered counts must say exactly what was counted, so the log can be
 * read next to the source probe's verdicts without confusing the two.
 */
class WebViewFallbackReportTest {

    private fun facts(
        delivered: Boolean = false,
        stillChallenged: Boolean = false,
        clearanceEarned: Boolean = false,
        failureText: String? = "fetch error",
    ) = FallbackAttemptFacts(
        triggerKind = FallbackTriggerKind.HTTP_CODE,
        triggerCode = 403,
        challengeSeen = stillChallenged || clearanceEarned,
        clearanceEarned = clearanceEarned,
        stillChallenged = stillChallenged,
        delivered = delivered,
        failureText = failureText,
        atTime = "21:03",
    )

    @Test
    fun `wfr_1 a delivered attempt classifies as delivered, whatever else it saw`() {
        FallbackOutcomeClassifier.classify(
            facts(delivered = true, stillChallenged = true, failureText = null),
        ) shouldBe FallbackOutcomeKind.DELIVERED
    }

    @Test
    fun `wfr_2 a final challenge classifies as still challenged, before the failure text`() {
        FallbackOutcomeClassifier.classify(
            facts(stillChallenged = true, failureText = "response too large"),
        ) shouldBe FallbackOutcomeKind.STILL_CHALLENGED
    }

    @Test
    fun `wfr_3 no delivery and no failure text is the timeout`() {
        FallbackOutcomeClassifier.classify(
            facts(failureText = null),
        ) shouldBe FallbackOutcomeKind.TIMEOUT
    }

    @Test
    fun `wfr_4 a clearance earned before the failure accuses the fetch, not the wall`() {
        FallbackOutcomeClassifier.classify(
            facts(clearanceEarned = true, failureText = "TypeError: Failed to fetch"),
        ) shouldBe FallbackOutcomeKind.CLEARED_BUT_FETCH_FAILED
        FallbackOutcomeClassifier.classify(
            facts(clearanceEarned = true, failureText = "load error: net::ERR_FAILED"),
        ) shouldBe FallbackOutcomeKind.CLEARED_BUT_FETCH_FAILED
    }

    @Test
    fun `wfr_5 the controlled failure texts classify to their own kinds`() {
        FallbackOutcomeClassifier.classify(
            facts(failureText = "load error: net::ERR_NAME_NOT_RESOLVED"),
        ) shouldBe FallbackOutcomeKind.LOAD_ERROR
        FallbackOutcomeClassifier.classify(
            facts(failureText = "response too large"),
        ) shouldBe FallbackOutcomeKind.TOO_LARGE
        FallbackOutcomeClassifier.classify(
            facts(failureText = "webview renderer gone"),
        ) shouldBe FallbackOutcomeKind.RENDERER_GONE
        FallbackOutcomeClassifier.classify(
            facts(failureText = "no webview available"),
        ) shouldBe FallbackOutcomeKind.NO_WEBVIEW
        FallbackOutcomeClassifier.classify(
            facts(failureText = "challenge fail"),
        ) shouldBe FallbackOutcomeKind.FETCH_ERROR
        FallbackOutcomeClassifier.classify(
            facts(failureText = "evaluate failed: boom"),
        ) shouldBe FallbackOutcomeKind.FETCH_ERROR
    }

    @Test
    fun `wfr_6 an empty record renders the no-activity statement`() {
        val text = WebViewFallbackReport.render(
            WebViewFallbackReportData(
                generatedAt = "2026-12-17 23:30",
                scopeLine = "actividad guardada en disco (tope de 128 hosts, LRU).",
                emptyText = "Sin actividad del respaldo registrada.",
                hosts = emptyList(),
            ),
        )
        text shouldContain "Sin actividad del respaldo registrada."
        text shouldContain "Alcance: actividad guardada en disco"
    }

    @Test
    fun `wfr_7 the header counts totals across hosts and declares the counting rule`() {
        val text = WebViewFallbackReport.render(
            WebViewFallbackReportData(
                generatedAt = "2026-12-17 23:30",
                scopeLine = "actividad guardada en disco (tope de 128 hosts, LRU).",
                emptyText = "Sin actividad del respaldo registrada.",
                hosts = listOf(
                    FallbackHostRecord(
                        host = "a.example",
                        attempts = 3,
                        successes = 2,
                        failures = 1,
                        suppressedByCooldown = 4,
                        lastAttempt = facts(delivered = true, failureText = null),
                    ),
                    FallbackHostRecord(
                        host = "b.example",
                        attempts = 2,
                        successes = 0,
                        failures = 2,
                        lastAttempt = facts(stillChallenged = true),
                    ),
                ),
            ),
        )
        text shouldContain "Hosts con actividad: 2 · Intentos: 5 · Entregó: 2 · No entregó: 3"
        text shouldContain "Frenados por enfriamiento: 4"
        text shouldContain "la de su ÚLTIMO intento"
        text shouldContain "entregó: 1"
        text shouldContain "siguió en desafío: 1"
    }

    @Test
    fun `wfr_8 a host block shows its last attempt and the suppressed line only when nonzero`() {
        val text = WebViewFallbackReport.render(
            WebViewFallbackReportData(
                generatedAt = "2026-12-17 23:30",
                scopeLine = "actividad guardada en disco (tope de 128 hosts, LRU).",
                emptyText = "Sin actividad del respaldo registrada.",
                hosts = listOf(
                    FallbackHostRecord(
                        host = "a.example",
                        attempts = 1,
                        successes = 0,
                        failures = 1,
                        suppressedByCooldown = 2,
                        lastAttempt = facts(failureText = "load error: net::ERR_FAILED"),
                    ),
                    FallbackHostRecord(
                        host = "b.example",
                        attempts = 1,
                        successes = 1,
                        failures = 0,
                        lastAttempt = facts(delivered = true, failureText = null),
                    ),
                ),
            ),
        )
        text shouldContain "■ a.example — intentos 1 · entregó 0 · no entregó 1"
        text shouldContain "Frenados por enfriamiento: 2"
        text shouldContain "Último intento (21:03): disparo por código HTTP 403"
        text shouldContain "Salida: error de carga de la página"
        text shouldContain "Detalle: load error: net::ERR_FAILED"
        // b.example never got suppressed: its block must not grow the line.
        val bBlock = text.substringAfter("■ b.example")
        bBlock shouldNotContain "Frenados por enfriamiento"
        bBlock shouldContain "Salida: entregó"
    }

    @Test
    fun `wfr_9 trigger labels name the exception class and the challenge-page door`() {
        val text = WebViewFallbackReport.render(
            WebViewFallbackReportData(
                generatedAt = "2026-12-17 23:30",
                scopeLine = "actividad guardada en disco (tope de 128 hosts, LRU).",
                emptyText = "Sin actividad del respaldo registrada.",
                hosts = listOf(
                    FallbackHostRecord(
                        host = "a.example",
                        attempts = 1,
                        successes = 0,
                        failures = 1,
                        lastAttempt = FallbackAttemptFacts(
                            triggerKind = FallbackTriggerKind.NETWORK_EXCEPTION,
                            triggerErrorKind = "SocketTimeoutException",
                            failureText = "fetch error",
                            atTime = "21:03",
                        ),
                    ),
                    FallbackHostRecord(
                        host = "b.example",
                        attempts = 1,
                        successes = 0,
                        failures = 1,
                        lastAttempt = FallbackAttemptFacts(
                            triggerKind = FallbackTriggerKind.CHALLENGE_PAGE,
                            challengeSeen = true,
                            clearanceEarned = true,
                            failureText = "fetch error",
                            warmEngine = true,
                            atTime = "21:04",
                        ),
                    ),
                ),
            ),
        )
        text shouldContain "disparo por excepción de red (SocketTimeoutException)"
        text shouldContain "disparo por página-desafío servida con 200"
        text shouldContain "desafío visto, cedió"
        text shouldContain "Motor: caliente (sin recargar la página)"
        text shouldContain "Salida: el desafío cedió pero el fetch falló"
    }

    @Test
    fun `wfr_10 a run slice keeps only the run's own deltas`() {
        val baseline = listOf(
            FallbackHostRecord("a.example", attempts = 5, successes = 4, failures = 1, suppressedByCooldown = 1),
            FallbackHostRecord("b.example", attempts = 2, successes = 2, failures = 0),
        )
        val current = listOf(
            FallbackHostRecord("a.example", attempts = 8, successes = 6, failures = 2, suppressedByCooldown = 3),
            FallbackHostRecord("b.example", attempts = 2, successes = 2, failures = 0),
            FallbackHostRecord("c.example", attempts = 1, successes = 0, failures = 1),
        )
        val slice = WebViewFallbackReport.sliceRun(baseline, current, runStartMs = 1_000L)
        slice.map { it.host } shouldBe listOf("a.example", "c.example")
        slice[0].attempts shouldBe 3
        slice[0].successes shouldBe 2
        slice[0].failures shouldBe 1
        slice[0].suppressedByCooldown shouldBe 2
        slice[1].attempts shouldBe 1
    }

    @Test
    fun `wfr_11 a run slice shows the last attempt only when it happened inside the run`() {
        val inside = facts(delivered = true, failureText = null).copy(atMs = 2_000L)
        val before = facts(delivered = true, failureText = null).copy(atMs = 500L)
        val slice = WebViewFallbackReport.sliceRun(
            baseline = emptyList(),
            current = listOf(
                FallbackHostRecord("a.example", 1, 1, 0, lastAttempt = inside),
                FallbackHostRecord("b.example", 1, 1, 0, lastAttempt = before),
            ),
            runStartMs = 1_000L,
        )
        slice[0].lastAttempt shouldBe inside
        slice[1].lastAttempt shouldBe null
    }

    @Test
    fun `wfr_13 the host block shows the extension outcome line, in its three shapes`() {
        val text = WebViewFallbackReport.render(
            WebViewFallbackReportData(
                generatedAt = "2026-12-18 10:00",
                scopeLine = "todo el período.",
                emptyText = "Sin actividad.",
                hosts = listOf(
                    FallbackHostRecord(
                        "read.example",
                        1,
                        1,
                        0,
                        lastOutcome = ExtensionOutcomeFacts(results = 12, atTime = "09:58", atMs = 10L),
                    ),
                    FallbackHostRecord(
                        "empty.example",
                        1,
                        1,
                        0,
                        lastOutcome = ExtensionOutcomeFacts(results = 0, atTime = "09:59", atMs = 11L),
                    ),
                    FallbackHostRecord(
                        "broken.example",
                        1,
                        0,
                        1,
                        lastOutcome = ExtensionOutcomeFacts(
                            errorKind = "ParseException",
                            atTime = "09:57",
                            atMs = 9L,
                        ),
                    ),
                ),
            ),
        )
        text shouldContain "Extensión (09:58): leyó 12 títulos en su última búsqueda"
        text shouldContain "Extensión (09:59): no leyó ningún título en su última búsqueda"
        text shouldContain "Extensión (09:57): su última búsqueda terminó en error (ParseException)"
    }

    @Test
    fun `wfr_14 a host without a recorded outcome renders no extension line`() {
        val text = WebViewFallbackReport.render(
            WebViewFallbackReportData(
                generatedAt = "2026-12-18 10:00",
                scopeLine = "todo el período.",
                emptyText = "Sin actividad.",
                hosts = listOf(FallbackHostRecord("plain.example", 1, 1, 0)),
            ),
        )
        text.contains("Extensión (") shouldBe false
    }

    @Test
    fun `wfr_15 a run slice shows the extension outcome only when it happened inside the run`() {
        val inside = ExtensionOutcomeFacts(results = 3, atTime = "10:01", atMs = 2_000L)
        val before = ExtensionOutcomeFacts(results = 7, atTime = "09:59", atMs = 500L)
        val slice = WebViewFallbackReport.sliceRun(
            baseline = emptyList(),
            current = listOf(
                FallbackHostRecord("a.example", 1, 1, 0, lastOutcome = inside),
                FallbackHostRecord("b.example", 1, 1, 0, lastOutcome = before),
            ),
            runStartMs = 1_000L,
        )
        slice[0].lastOutcome shouldBe inside
        slice[1].lastOutcome shouldBe null
    }

    @Test
    fun `wfr_12 a host the run only met through the cooldown still appears, with zero attempts`() {
        val slice = WebViewFallbackReport.sliceRun(
            baseline = listOf(FallbackHostRecord("a.example", 3, 3, 0, suppressedByCooldown = 0)),
            current = listOf(FallbackHostRecord("a.example", 3, 3, 0, suppressedByCooldown = 2)),
            runStartMs = 1_000L,
        )
        slice.size shouldBe 1
        slice[0].attempts shouldBe 0
        slice[0].suppressedByCooldown shouldBe 2
    }

    @Test
    fun `wfr_16 PrimaryErrorClassifier applies exact precedence across subclasses`() {
        PrimaryErrorClassifier.classify("IOException", "SSLHandshakeException", "bad cert") shouldBe
            PrimaryErrorKind.SSL
        PrimaryErrorClassifier.classify("SSLException", "ConnectException", "reset") shouldBe
            PrimaryErrorKind.SSL
        PrimaryErrorClassifier.classify("IOException", "UnknownHostException", "boom") shouldBe
            PrimaryErrorKind.DNS
        PrimaryErrorClassifier.classify("IOException", "IOException", "Unable to resolve host foo") shouldBe
            PrimaryErrorKind.DNS
        PrimaryErrorClassifier.classify("IOException", "SocketTimeoutException", "read") shouldBe
            PrimaryErrorKind.TIMEOUT
        PrimaryErrorClassifier.classify("IOException", "IOException", "Timeout") shouldBe
            PrimaryErrorKind.TIMEOUT
        PrimaryErrorClassifier.classify("IOException", "ConnectException", "refused") shouldBe
            PrimaryErrorKind.CONEXION
        PrimaryErrorClassifier.classify("IOException", "IOException", "generic") shouldBe
            PrimaryErrorKind.RED
        PrimaryErrorClassifier.classify("IllegalStateException", "IllegalStateException", "bug") shouldBe
            PrimaryErrorKind.OTRO
    }

    @Test
    fun `wfr_17 network subclass section renders counts and is omitted without network triggers`() {
        val withoutNetwork = WebViewFallbackReport.render(
            WebViewFallbackReportData(
                generatedAt = "2026-12-24 12:00",
                scopeLine = "todo el período.",
                emptyText = "Sin actividad.",
                hosts = listOf(
                    FallbackHostRecord(
                        "http.example",
                        1,
                        1,
                        0,
                        lastAttempt = facts(delivered = true, failureText = null),
                    ),
                ),
            ),
        )
        withoutNetwork shouldNotContain "Disparos por excepción de red, por subclase"

        val withNetwork = WebViewFallbackReport.render(
            WebViewFallbackReportData(
                generatedAt = "2026-12-24 12:00",
                scopeLine = "todo el período.",
                emptyText = "Sin actividad.",
                hosts = listOf(
                    FallbackHostRecord(
                        "ssl.example",
                        1,
                        0,
                        1,
                        lastAttempt = FallbackAttemptFacts(
                            triggerKind = FallbackTriggerKind.NETWORK_EXCEPTION,
                            triggerErrorKind = "IOException",
                            triggerRootErrorKind = "SSLHandshakeException",
                            triggerErrorDetail = "Trust anchor missing",
                            failureText = "fetch error",
                            atTime = "12:00",
                        ),
                    ),
                    FallbackHostRecord(
                        "dns.example",
                        1,
                        0,
                        1,
                        lastAttempt = FallbackAttemptFacts(
                            triggerKind = FallbackTriggerKind.NETWORK_EXCEPTION,
                            triggerErrorKind = "IOException",
                            triggerRootErrorKind = "UnknownHostException",
                            failureText = "fetch error",
                            atTime = "12:01",
                        ),
                    ),
                    FallbackHostRecord(
                        "plain.example",
                        1,
                        0,
                        1,
                        lastAttempt = FallbackAttemptFacts(
                            triggerKind = FallbackTriggerKind.NETWORK_EXCEPTION,
                            triggerErrorKind = "IOException",
                            triggerRootErrorKind = "IOException",
                            triggerErrorDetail = "unexpected end",
                            failureText = "fetch error",
                            atTime = "12:02",
                        ),
                        lastOutcome = ExtensionOutcomeFacts(
                            errorKind = "IOException",
                            errorDetail = "SSLHandshakeException: Trust anchor missing",
                            atTime = "12:03",
                        ),
                    ),
                ),
            ),
        )
        withNetwork shouldContain "Disparos por excepción de red, por subclase (último intento de cada host):"
        withNetwork shouldContain "  SSL/TLS: 1"
        withNetwork shouldContain "  DNS: 1"
        withNetwork shouldContain "  red (IOException genérica): 1"
        withNetwork shouldContain
            "disparo por excepción de red (IOException → SSLHandshakeException: Trust anchor missing)"
        withNetwork shouldContain "disparo por excepción de red (IOException → UnknownHostException)"
        withNetwork shouldContain "disparo por excepción de red (IOException: unexpected end)"
        withNetwork shouldContain
            "Extensión (12:03): su última búsqueda terminó en error (SSLHandshakeException: Trust anchor missing)"
    }
}
