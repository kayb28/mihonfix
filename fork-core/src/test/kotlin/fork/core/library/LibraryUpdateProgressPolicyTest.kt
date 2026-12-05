package fork.core.library

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * Behavior tests for T-D (PROMPT 12): the library-update progress notification must show
 * the count («X de Y títulos» or «X títulos») in addition to the percentage, so the user
 * can validate the scope of the pass. Red state: fails against the baseline where the
 * notification shows only the percentage.
 */
class LibraryUpdateProgressPolicyTest {

    @Test
    fun `td_4 a normal pass shows the count`() {
        val count = LibraryUpdateProgressPolicy.countLabel(current = 3, total = 12)
        count.shown shouldBe true
        count.current shouldBe 3
        count.total shouldBe 12
    }

    @Test
    fun `td_4 a single-title pass shows the count too (X títulos)`() {
        val count = LibraryUpdateProgressPolicy.countLabel(current = 1, total = 1)
        count.shown shouldBe true
    }

    @Test
    fun `td_4 current is clamped into the 0-to-total range`() {
        LibraryUpdateProgressPolicy.countLabel(current = -1, total = 10).current shouldBe 0
        LibraryUpdateProgressPolicy.countLabel(current = 11, total = 10).current shouldBe 10
    }

    @Test
    fun `td_4 no count when there is no work`() {
        LibraryUpdateProgressPolicy.countLabel(current = 0, total = 0).shown shouldBe false
    }

    // ------------------------------------- P4 (ORDEN COMPLEMENTARIA §1, contador de la calma)

    // [V ancla] the calm pass (transient-failure second pass) shares the main counter today:
    // once the main pass ends, the label clamps at «Y de Y» and FREEZES while the calm pass
    // still works — the user reads it as «the counter never completes to the last item»
    // (checklist §2 V10). P4's contract: with retries queued the calm pass shows its OWN
    // «X de C»; with none, the main pair stays exactly as today.
    @Test
    fun `P4 the calm pass with retries shows its OWN count X de C`() {
        val count = LibraryUpdateProgressPolicy.calmPhaseCount(
            mainCurrent = 140,
            mainTotal = 140,
            calmCurrent = 3,
            calmTotal = 12,
        )
        count.shown shouldBe true
        count.current shouldBe 3
        count.total shouldBe 12
    }

    @Test
    fun `P4 with no retries the main count stays exactly as today`() {
        val count = LibraryUpdateProgressPolicy.calmPhaseCount(
            mainCurrent = 50,
            mainTotal = 140,
            calmCurrent = 0,
            calmTotal = 0,
        )
        count.shown shouldBe true
        count.current shouldBe 50
        count.total shouldBe 140
    }

    @Test
    fun `P4 no count when neither pass has work`() {
        val count = LibraryUpdateProgressPolicy.calmPhaseCount(
            mainCurrent = 0,
            mainTotal = 0,
            calmCurrent = 0,
            calmTotal = 0,
        )
        count.shown shouldBe false
    }
}
