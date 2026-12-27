package fork.core.network

import fork.core.network.FallbackDeliveryPolicy.Decision
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.util.concurrent.atomic.AtomicInteger

/**
 * P2 (auditoría Situs, hallazgo 2): the substitute is judged by its code —
 * a trigger code is the wall answering again, never a delivered success —
 * and one call produces at most one fallback attempt on both routes, so a
 * POST runs at most twice (original + one fetch), never three.
 */
class FallbackDeliveryPolicyTest {

    // The engine's trigger set (WebViewFallbackPolicy.FALLBACK_CODES).
    private val triggerCodes = setOf(401, 403, 404, 405, 406, 409, 410, 425, 429) + (500..599).toSet()

    @Test
    fun `decision table - substitute code by original code`() {
        // Rows: original trigger code; columns: substitute code. The verdict
        // depends on the substitute alone — no notion of «improvement»
        // between trigger codes (gerencia resolution 3).
        val expected = mapOf(
            200 to Decision.DELIVER_SUCCESS,
            204 to Decision.DELIVER_SUCCESS,
            301 to Decision.DELIVER_SUCCESS,
            400 to Decision.DELIVER_NEUTRAL,
            401 to Decision.REJECT_COOL,
            403 to Decision.REJECT_COOL,
            404 to Decision.DELIVER_COOL,
            405 to Decision.REJECT_COOL,
            406 to Decision.REJECT_COOL,
            409 to Decision.REJECT_COOL,
            410 to Decision.DELIVER_COOL,
            416 to Decision.DELIVER_NEUTRAL,
            425 to Decision.REJECT_COOL,
            429 to Decision.REJECT_COOL,
            500 to Decision.REJECT_COOL,
            503 to Decision.REJECT_COOL,
        )
        for (original in listOf(401, 403, 404, 429, 503)) {
            for ((substitute, decision) in expected) {
                FallbackDeliveryPolicy.decide(substitute, triggerCodes) shouldBe decision
            }
        }
        // No substitute at all (fetch failed): reject and cool, as before.
        FallbackDeliveryPolicy.decide(null, triggerCodes) shouldBe Decision.REJECT_COOL
    }

    @Test
    fun `one call, both routes - at most one attempt`() {
        val guard = FallbackCallGuard()
        val executions = AtomicInteger(0)
        val call = Any()

        fun attempt(): Boolean {
            if (!guard.tryMark(call)) return false
            executions.incrementAndGet()
            return true
        }

        // Exception route fires the fallback; its substitute then falls
        // through to the response check in the same call — turned away.
        attempt() shouldBe true
        guard.hasAttempted(call) shouldBe true
        attempt() shouldBe false
        // An outer retry interceptor re-entering in the same call: same.
        attempt() shouldBe false
        executions.get() shouldBe 1

        // A new call is a new budget.
        val nextCall = Any()
        guard.hasAttempted(nextCall) shouldBe false
        guard.tryMark(nextCall) shouldBe true
    }
}
