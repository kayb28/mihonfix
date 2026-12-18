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
            WebViewFallbackReportData(generatedAt = "2026-12-17 23:30", hosts = emptyList()),
        )
        text shouldContain "Sin actividad del respaldo desde que la app arrancó."
    }

    @Test
    fun `wfr_7 the header counts totals across hosts and declares the counting rule`() {
        val text = WebViewFallbackReport.render(
            WebViewFallbackReportData(
                generatedAt = "2026-12-17 23:30",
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
}
