package fork.core.source

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class SourceProbeGuardsTest {
    @Test fun `gate admits one run`() {
        val g = ProbeRunGate()
        g.tryAcquire() shouldBe true
        g.tryAcquire() shouldBe false
        g.release()
        g.tryAcquire() shouldBe true
    }

    @Test fun `dedupe drops ambiguous`() {
        ProbeApplyGuard.dedupe(listOf(1L, 1L, 2L, 2L), listOf("down", "ok", "ok", "ok")) shouldBe mapOf(2L to "ok")
    }

    @Test fun `partial needs confirmation`() {
        ProbeApplyGuard.isPartial(3, 10, false) shouldBe true
        ProbeApplyGuard.mayApply(true, false) shouldBe false
        ProbeApplyGuard.mayApply(true, true) shouldBe true
        ProbeApplyGuard.mayApply(false, false) shouldBe true
    }
}
