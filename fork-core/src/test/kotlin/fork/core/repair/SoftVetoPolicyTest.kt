package fork.core.repair

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class SoftVetoPolicyTest {

    private fun ev(
        authorContradiction: Boolean = false,
        genreContradiction: Boolean = false,
        authorMatch: Boolean = false,
        genreMatch: Boolean = false,
    ) = SoftVetoPolicy.Evidence(authorContradiction, genreContradiction, authorMatch, genreMatch)

    @Test
    fun `single contradicted exact candidate is not selectable`() {
        SoftVetoPolicy.selectablePool(listOf(ev(authorContradiction = true))) shouldBe emptyList()
    }

    @Test
    fun `matching author does not override contradictory genres`() {
        SoftVetoPolicy.selectablePool(
            listOf(ev(authorMatch = true, genreContradiction = true)),
        ) shouldBe emptyList()
    }

    @Test
    fun `no-data candidate does not outrank positive evidence`() {
        SoftVetoPolicy.selectablePool(listOf(ev(), ev(authorMatch = true))) shouldBe listOf(1)
    }

    @Test
    fun `tie on evidence stays manual`() {
        SoftVetoPolicy.selectablePool(listOf(ev(authorMatch = true), ev(authorMatch = true))) shouldBe
            listOf(0, 1)
    }

    @Test
    fun `rejected identifies on strong title when at least half the evaluated signals agreed`() {
        SoftVetoPolicy.rejectedIdentifies(strongTitle = true, matchedSignals = 2, evaluatedSignals = 3) shouldBe true
        SoftVetoPolicy.rejectedIdentifies(strongTitle = true, matchedSignals = 1, evaluatedSignals = 3) shouldBe true
        SoftVetoPolicy.rejectedIdentifies(strongTitle = true, matchedSignals = 1, evaluatedSignals = 4) shouldBe false
        SoftVetoPolicy.rejectedIdentifies(strongTitle = true, matchedSignals = 0, evaluatedSignals = 2) shouldBe false
        SoftVetoPolicy.rejectedIdentifies(strongTitle = false, matchedSignals = 3, evaluatedSignals = 3) shouldBe false
    }

    @Test
    fun `no data identifies only on strong title`() {
        SoftVetoPolicy.noDataIdentifies(strongTitle = true) shouldBe true
        SoftVetoPolicy.noDataIdentifies(strongTitle = false) shouldBe false
    }
}
