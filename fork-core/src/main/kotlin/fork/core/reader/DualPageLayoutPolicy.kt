package fork.core.reader

/**
 * A11 (traspaso backlog, docs/INFORME_EXPLORACION_FORKS.md §3): the era-Tachiyomi
 * double-page reading that Mihon dropped (it only kept "split wide pages") and J2K
 * still maintains. This is the PURE pairing decision of the fork's experimental
 * dual-page viewer for the stock horizontal pager: which pages share a screen and
 * which ride alone, so the viewer wiring stays a thin consumer.
 *
 * Pairing rules (the J2K semantics, restated as a single greedy walk — the J2K
 * null-insertion + chunk(2) dance produces the same slots):
 * - a WIDE page (a spread, wider than tall) NEVER shares a slot: it takes the full
 *   screen and re-aligns the pairing parity of everything after it;
 * - [shift] leaves the FIRST page alone (the page whose pairing is off by one —
 *   the classic "Shift double pages" toggle), then pairs from the second page;
 * - the odd tail rides alone.
 *
 * Pure JVM on purpose: no Android, no viewer types — indices in, slots out.
 */
object DualPageLayoutPolicy {

    /** One paired screen: [first] is always shown (reading order first), [second] rides alone when null. */
    data class Slot(val first: Int, val second: Int?)

    /**
     * Whether a decoded page is a wide spread that deserves the whole screen.
     * The holder reports the decoded dimensions; the policy owns the threshold.
     */
    fun isWidePage(width: Int, height: Int): Boolean = width > height

    /**
     * Pairs [count] pages (by their run-relative index, 0..count-1) into slots.
     * [wide] says whether the page at that index is a wide spread; only the pages
     * whose wide-ness is already known are reported, the rest pair normally and
     * re-pair later when the viewer learns their aspect.
     *
     * A null/empty run degenerates to an empty slot list, never throws.
     */
    fun pair(count: Int, wide: (index: Int) -> Boolean, shift: Boolean): List<Slot> {
        if (count <= 0) return emptyList()
        val slots = ArrayList<Slot>(count / 2 + 1)
        var i = 0
        var firstPage = true
        while (i < count) {
            when {
                wide(i) -> {
                    // A spread takes the whole screen and resets the pairing parity.
                    slots += Slot(i, null)
                    i += 1
                }
                firstPage && shift -> {
                    // Shifted pairing: the opening page rides alone.
                    slots += Slot(i, null)
                    i += 1
                }
                i + 1 < count && !wide(i + 1) -> {
                    slots += Slot(i, i + 1)
                    i += 2
                }
                else -> {
                    // Odd tail, or the next page is a spread: this one rides alone.
                    slots += Slot(i, null)
                    i += 1
                }
            }
            firstPage = false
        }
        return slots
    }

    /**
     * The page a slot reports as the reader's current page: always the FIRST in
     * reading order, so progress saving and re-opening land on the pair the user
     * started, mirroring how a physical book marks where you are.
     */
    fun leadingPage(slot: Slot): Int = slot.first
}
