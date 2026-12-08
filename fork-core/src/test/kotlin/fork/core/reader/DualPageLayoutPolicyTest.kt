package fork.core.reader

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.random.Random

/**
 * JVM tests for the A11 dual-page pairing decision. The expected slot lists are the
 * J2K semantics: wide spreads ride alone and reset parity, the shift toggle leaves
 * the opening page alone, and every page appears exactly once, in order.
 */
class DualPageLayoutPolicyTest {

    private fun slotsOf(count: Int, wide: Set<Int> = emptySet(), shift: Boolean = false) =
        DualPageLayoutPolicy.pair(count, wide = { it in wide }, shift = shift)

    private fun slot(first: Int, second: Int?) = DualPageLayoutPolicy.Slot(first, second)

    // --- degenerate runs ---

    @Test
    fun `empty and negative runs pair to nothing`() {
        assertTrue(slotsOf(0).isEmpty())
        assertTrue(slotsOf(-3).isEmpty())
    }

    @Test
    fun `a single page rides alone`() {
        assertEquals(listOf(slot(0, null)), slotsOf(1))
    }

    // --- plain pairing ---

    @Test
    fun `an even run pairs page by page`() {
        assertEquals(
            listOf(slot(0, 1), slot(2, 3)),
            slotsOf(4),
        )
    }

    @Test
    fun `the odd tail rides alone`() {
        assertEquals(
            listOf(slot(0, 1), slot(2, 3), slot(4, null)),
            slotsOf(5),
        )
    }

    // --- wide pages ---

    @Test
    fun `a wide spread takes the whole screen and resets parity`() {
        assertEquals(
            listOf(slot(0, null), slot(1, null), slot(2, 3)),
            slotsOf(4, wide = setOf(1)),
        )
    }

    @Test
    fun `a normal page before a trailing wide spread pairs with its left neighbour`() {
        assertEquals(
            listOf(slot(0, 1), slot(2, null)),
            slotsOf(3, wide = setOf(2)),
        )
    }

    @Test
    fun `all-wide runs are all single slots`() {
        assertEquals(
            listOf(slot(0, null), slot(1, null), slot(2, null)),
            slotsOf(3, wide = setOf(0, 1, 2)),
        )
    }

    // --- shift ---

    @Test
    fun `shift leaves the opening page alone and pairs from the second`() {
        assertEquals(
            listOf(slot(0, null), slot(1, 2), slot(3, null)),
            slotsOf(4, shift = true),
        )
    }

    @Test
    fun `shift on an already-broken parity (wide opening) changes nothing`() {
        assertEquals(
            slotsOf(5, wide = setOf(0)),
            slotsOf(5, wide = setOf(0), shift = true),
            "a wide opening page already shifts the pairing boundary",
        )
    }

    @Test
    fun `shift with an odd count leaves a single tail`() {
        assertEquals(
            listOf(slot(0, null), slot(1, 2), slot(3, 4), slot(5, null)),
            slotsOf(6, shift = true),
        )
    }

    // --- mixed repro ---

    @Test
    fun `mixed run pairs spreads alone and keeps the rest in order`() {
        // Pages: 0, 1(spread), 2, 3, 4(spread), 5, 6, 7, 8
        val slots = slotsOf(9, wide = setOf(1, 4))
        assertEquals(
            listOf(
                slot(0, null), // cannot pair with the spread at 1
                slot(1, null), // spread
                slot(2, 3),
                slot(4, null), // spread
                slot(5, 6),
                slot(7, 8),
            ),
            slots,
        )
    }

    // --- invariants over hostile inputs (P2: validate before acting) ---

    @Test
    fun `every page appears exactly once and in order, whatever the wide set`() {
        val rng = Random(0xA11)
        repeat(200) {
            val count = rng.nextInt(0, 40)
            val wide = buildSet { repeat(count) { if (rng.nextBoolean()) add(it) } }
            val slots = slotsOf(count, wide)
            val seen = slots.flatMap { listOfNotNull(it.first, it.second) }
            assertEquals((0 until count).toList(), seen, "run of $count with wide=$wide")
            // A paired slot contributes two entries: "exactly once" is entries == pages,
            // not entries == slots (the sequence assertion above already pins the order).
            assertEquals(count, seen.size, "no page may appear twice: run of $count with wide=$wide")
        }
    }

    @Test
    fun `a slot never holds a wide page as second`() {
        val rng = Random(0xA11 + 1)
        repeat(200) {
            val count = rng.nextInt(0, 30)
            val wide = buildSet { repeat(count) { if (rng.nextBoolean()) add(it) } }
            slotsOf(count, wide).forEach { slot ->
                assertTrue(slot.second !in wide, "wide page ${slot.second} must ride alone")
            }
        }
    }

    // --- helpers ---

    @Test
    fun `isWidePage is width over height`() {
        assertTrue(DualPageLayoutPolicy.isWidePage(1600, 800))
        assertEquals(false, DualPageLayoutPolicy.isWidePage(800, 1600))
        assertEquals(false, DualPageLayoutPolicy.isWidePage(800, 800), "square pages pair")
    }

    @Test
    fun `the leading page of a slot is always its first in reading order`() {
        assertEquals(2, DualPageLayoutPolicy.leadingPage(slot(2, 3)))
        assertEquals(5, DualPageLayoutPolicy.leadingPage(slot(5, null)))
    }
}
