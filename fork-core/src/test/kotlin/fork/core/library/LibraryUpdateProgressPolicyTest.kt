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

    // P4: the publish gate — keyed on the count pair, not only on the clock.

    @Test
    fun `p4 a call without work is never published`() {
        LibraryUpdateProgressPolicy.shouldPublishCount(
            last = LibraryUpdateProgressPolicy.countLabel(5, 10),
            next = LibraryUpdateProgressPolicy.countLabel(0, 0),
            nowMs = 100_000,
            lastPublishMs = 99_999,
            intervalMs = 500,
        ) shouldBe false
    }

    @Test
    fun `p4 an unchanged pair is not re-published in a loop`() {
        LibraryUpdateProgressPolicy.shouldPublishCount(
            last = LibraryUpdateProgressPolicy.countLabel(5, 10),
            next = LibraryUpdateProgressPolicy.countLabel(5, 10),
            nowMs = 1_000_000,
            lastPublishMs = 0,
            intervalMs = 500,
        ) shouldBe false
    }

    @Test
    fun `p4 a completed pair is always published, even inside the throttle window`() {
        LibraryUpdateProgressPolicy.shouldPublishCount(
            last = LibraryUpdateProgressPolicy.countLabel(9, 10),
            next = LibraryUpdateProgressPolicy.countLabel(10, 10),
            nowMs = 100_100,
            lastPublishMs = 100_000,
            intervalMs = 500,
        ) shouldBe true
    }

    @Test
    fun `p4 a new pair inside the throttle window is skipped`() {
        LibraryUpdateProgressPolicy.shouldPublishCount(
            last = LibraryUpdateProgressPolicy.countLabel(5, 10),
            next = LibraryUpdateProgressPolicy.countLabel(6, 10),
            nowMs = 100_100,
            lastPublishMs = 100_000,
            intervalMs = 500,
        ) shouldBe false
    }

    @Test
    fun `p4 a new pair outside the throttle window is published`() {
        LibraryUpdateProgressPolicy.shouldPublishCount(
            last = LibraryUpdateProgressPolicy.countLabel(5, 10),
            next = LibraryUpdateProgressPolicy.countLabel(6, 10),
            nowMs = 100_600,
            lastPublishMs = 100_000,
            intervalMs = 500,
        ) shouldBe true
    }

    @Test
    fun `p4 the first pair is published`() {
        LibraryUpdateProgressPolicy.shouldPublishCount(
            last = null,
            next = LibraryUpdateProgressPolicy.countLabel(0, 50),
            nowMs = 100_000,
            lastPublishMs = 0,
            intervalMs = 500,
        ) shouldBe true
    }
}
