package fork.core.reader

/**
 * A11 (traspaso backlog, docs/INFORME_EXPLORACION_FORKS.md §3): the era-Tachiyomi
 * double-page reading that Mihon dropped (it only kept "split wide pages") and J2K
 * still maintains. This is the PURE pairing decision of the fork's dual-page viewers:
 * which pages share a screen and which ride alone, so the viewer wiring stays a thin
 * consumer. Stock, HQ and EXPERIMENTAL all consume the same slots.
 *
 * Pairing rules (the J2K semantics, restated as a single greedy walk — the J2K
 * null-insertion + chunk(2) dance produces the same slots):
 * - a WIDE page (a spread, wider than tall) NEVER shares a slot: it takes the full
 *   screen and re-aligns the pairing parity of everything after it;
 * - a TALL page (a long strip, taller than [TALL_RATIO] times its width) takes the
 *   same treatment: pairing it would squash it to half its width (the HQ report of
 *   2026-12-09, "Regresión Eterna" ch. 20);
 * - [shift] leaves the FIRST page alone (the page whose pairing is off by one —
 *   the classic "Shift double pages" toggle), then pairs from the second page;
 * - the odd tail rides alone.
 *
 * Pure JVM on purpose: no Android, no viewer types — indices in, slots out.
 */
object DualPageLayoutPolicy {

    /** One paired screen: [first] is always shown (reading order first), [second] rides alone when null. */
    data class Slot(val first: Int, val second: Int?)

    /** What a decoded page is for pairing: a normal page pairs, a spread or a strip rides alone. */
    enum class PageKind { NORMAL, WIDE, TALL }

    /**
     * The unified dual-page mode (one setting for the three viewers): OFF never pairs,
     * ON always pairs in paged modes, AUTO pairs only on a wide viewport.
     */
    enum class DualMode { OFF, ON, AUTO }

    /**
     * How much taller than wide a page must be to count as a long strip: height over twice
     * the width. A normal manga page is ~0.7 wide-over-tall; a manhwa strip is ~0.05-0.2 —
     * 2.0 leaves normal pages alone with margin and catches the strips.
     */
    const val TALL_RATIO = 2.0

    /**
     * Whether a decoded page is a wide spread that deserves the whole screen.
     * The holder reports the decoded dimensions; the policy owns the threshold.
     */
    fun isWidePage(width: Int, height: Int): Boolean = width > height

    /**
     * Whether a decoded page is a tall strip that deserves the whole screen — same
     * treatment as a wide spread, for the same reason (pairing it squashes it).
     * Strictly over [TALL_RATIO]: a page exactly twice as tall as wide still pairs.
     */
    fun isTallPage(width: Int, height: Int): Boolean = height > TALL_RATIO * width

    /** The [PageKind] of a decoded page from its frame dimensions. */
    fun kindOf(width: Int, height: Int): PageKind = when {
        isWidePage(width, height) -> PageKind.WIDE
        isTallPage(width, height) -> PageKind.TALL
        else -> PageKind.NORMAL
    }

    /**
     * The [PageKind] of a decoded page from its width-over-height ratio — the same
     * thresholds as [kindOf], for viewers that only keep the ratio (HQ's aspectRatio).
     * A ratio of exactly 1/[TALL_RATIO] (0.5) is still NORMAL, as in [isTallPage].
     */
    fun kindOfRatio(aspectRatio: Float): PageKind = when {
        aspectRatio > 1f -> PageKind.WIDE
        aspectRatio < (1f / TALL_RATIO).toFloat() -> PageKind.TALL
        else -> PageKind.NORMAL
    }

    /**
     * Whether [mode] pairs pages on a [viewportWidth] x [viewportHeight] viewport.
     * AUTO pairs only when the viewport is wider than tall (the old HQ "When wide");
     * an unknown viewport (either side 0 or negative) never pairs under AUTO.
     */
    fun shouldPair(mode: DualMode, viewportWidth: Int, viewportHeight: Int): Boolean = when (mode) {
        DualMode.OFF -> false
        DualMode.ON -> true
        DualMode.AUTO -> viewportWidth > 0 && viewportHeight > 0 && viewportWidth > viewportHeight
    }

    /**
     * Pairs [count] pages (by their run-relative index, 0..count-1) into slots.
     * [kind] says what the page at that index is; only the pages whose kind is already
     * known are reported, the rest pair normally and re-pair later when the viewer
     * learns their aspect.
     *
     * A null/empty run degenerates to an empty slot list, never throws.
     */
    @JvmName("pairByKind")
    fun pair(count: Int, kind: (index: Int) -> PageKind, shift: Boolean): List<Slot> {
        if (count <= 0) return emptyList()
        val slots = ArrayList<Slot>(count / 2 + 1)
        var i = 0
        var firstPage = true
        while (i < count) {
            when {
                kind(i) != PageKind.NORMAL -> {
                    // A spread or a strip takes the whole screen and resets the pairing parity.
                    slots += Slot(i, null)
                    i += 1
                }
                firstPage && shift -> {
                    // Shifted pairing: the opening page rides alone.
                    slots += Slot(i, null)
                    i += 1
                }
                i + 1 < count && kind(i + 1) == PageKind.NORMAL -> {
                    slots += Slot(i, i + 1)
                    i += 2
                }
                else -> {
                    // Odd tail, or the next page is a spread/strip: this one rides alone.
                    slots += Slot(i, null)
                    i += 1
                }
            }
            firstPage = false
        }
        return slots
    }

    /**
     * Legacy pairing by wide-ness only, kept while the stock wiring migrates to [PageKind]
     * (step 3 retires it): a wide page rides alone, everything else pairs.
     * The two [pair] overloads share a JVM signature after erasure, hence the [JvmName].
     */
    @JvmName("pairByWide")
    fun pair(count: Int, wide: (index: Int) -> Boolean, shift: Boolean): List<Slot> =
        pair(count, kind = { if (wide(it)) PageKind.WIDE else PageKind.NORMAL }, shift = shift)

    /**
     * The page a slot reports as the reader's current page: always the FIRST in
     * reading order, so progress saving and re-opening land on the pair the user
     * started, mirroring how a physical book marks where you are.
     */
    fun leadingPage(slot: Slot): Int = slot.first
}
