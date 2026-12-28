package fork.core.repair

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class RepairItemUpdateTest {

    @Test
    fun `replace by id after filtering hits the right item`() {
        val items = listOf(1L to "a", 3L to "c")
        RepairItemUpdate.replaceById(items, 3L, 3L to "C") { it.first } shouldBe
            listOf(1L to "a", 3L to "C")
    }

    @Test
    fun `missing id leaves list unchanged instead of crashing`() {
        val items = listOf(1L to "a")
        RepairItemUpdate.replaceById(items, 9L, 9L to "x") { it.first } shouldBe items
    }

    @Test
    fun `destination verdicts`() {
        RepairItemUpdate.destinationVerdict(1, 10, "/a", 2, 10, "/a", false) shouldBe
            RepairItemUpdate.DestinationVerdict.SAME_ENTRY
        RepairItemUpdate.destinationVerdict(1, 10, "/a", 2, 11, "/b", true) shouldBe
            RepairItemUpdate.DestinationVerdict.EXISTING_FAVORITE
        RepairItemUpdate.destinationVerdict(1, 10, "/a", 2, 11, "/b", false) shouldBe
            RepairItemUpdate.DestinationVerdict.OK
    }
}
