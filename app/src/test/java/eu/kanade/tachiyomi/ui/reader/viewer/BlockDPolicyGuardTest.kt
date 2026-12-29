package eu.kanade.tachiyomi.ui.reader.viewer

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.io.IOException

class BlockDPolicyGuardTest {

    @Test
    fun `gesture policy sanitizes nan and zero viewport`() {
        ViewerGesturePolicy.clampZoom(Float.NaN) shouldBe 1f
        val swipe = ViewerGesturePolicy.SwipeAccumulator()
        swipe.onDrag(Float.NaN, 0f, false, false, 100f, 100f) shouldBe 0
        swipe.onDrag(100f, 0f, false, false, 0f, 100f) shouldBe 0
        swipe.accumulated shouldBe 0f
    }

    @Test
    fun `duplicate failure does not burn attempts and ready is terminal`() {
        val machine = ViewerPageStateMachine()
        val page = Any()
        machine.failed(page, ViewerPageStateMachine.FailureReason.HTTP)
        machine.failed(page, ViewerPageStateMachine.FailureReason.HTTP)
        machine.stateOf(page).attempt shouldBe 1
        machine.ready(page)
        machine.failed(page, ViewerPageStateMachine.FailureReason.NETWORK)
        machine.stateOf(page).phase shouldBe ViewerPageStateMachine.Phase.READY
        machine.start(page)
        machine.stateOf(page).phase shouldBe ViewerPageStateMachine.Phase.READY
    }

    @Test
    fun `classify prefers type over http message text`() {
        ViewerPageStateMachine.classify(IOException("HTTP reset")) shouldBe
            ViewerPageStateMachine.FailureReason.HTTP
        ViewerPageStateMachine.classify(IOException("reset")) shouldBe
            ViewerPageStateMachine.FailureReason.NETWORK
        ViewerPageStateMachine.classify(OutOfMemoryError()) shouldBe
            ViewerPageStateMachine.FailureReason.UNKNOWN
    }

    @Test
    fun `tripped breaker is not disarmed by late success`() {
        val breaker = ViewerBackendPolicy.CircuitBreaker(threshold = 2)
        breaker.onPageFailure() shouldBe false
        breaker.onPageFailure() shouldBe true
        breaker.onPageSuccess()
        breaker.isTripped() shouldBe true
        breaker.reset()
        breaker.isTripped() shouldBe false
    }
}
