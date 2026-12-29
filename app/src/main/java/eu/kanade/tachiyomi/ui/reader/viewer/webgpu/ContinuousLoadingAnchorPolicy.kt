package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

/**
 * Regresión R2b (orden 2026-12-02 + enmienda v2): the LOADING anchor of the continuous
 * viewer. [ContinuousRestorePolicy] (R2) only glues the viewport while the RESTORE anchor
 * is pending — until the anchor page's own aspect arrives. After that (the user's first
 * swipe releases the anchor outright, `ScrollableState` cancels it, or the policy releases
 * it once the anchor page has its real aspect), every `onPageStored` of the pages ABOVE
 * still-layout-placeholder re-runs `relayout()` under an orphan `scrollPos`: the strip grows
 * tens of times per tall page and the viewport falls back to early pages.
 *
 * This policy holds the viewport for the WHOLE loading period: while any page of the
 * document is still placeholder-shaped, every relayout re-derives the scroll so the page
 * under the viewport's CENTER keeps its INTRA-PAGE FRACTION — the spot being read never
 * moves, no matter whether the growth comes from the pages above chaining or from the
 * center page's own texture landing. With no placeholders left it returns null: the
 * scroll is free, bit-for-bit with the pre-existing behavior (REGLA DURA).
 *
 * Pure JVM (lists in, scroll out), same pattern as the Continuous* policies.
 */
object ContinuousLoadingAnchorPolicy {

    /**
     * R2b FIX A: the re-anchored scroll position, or null when there is nothing to hold:
     * - no placeholders pending (loading done — the scroll must stay free), or
     * - the old layout is empty (first relayout — nothing to preserve yet), or
     * - old and new layouts disagree in size (chapters changed mid-load; that path keeps
     *   its own scroll adjustment in the viewer), or
     * - the viewport center does not fall inside any old page (edge of the document).
     *
     * [oldOffsets]/[oldHeights] describe the layout the caller rendered last; the center
     * page and its fraction are measured there, then placed at the same fraction in
     * [newOffsets]/[newHeights]. The caller clamps the result with its own max-scroll.
     */
    fun reanchorScroll(
        oldOffsets: List<Float>,
        oldHeights: List<Float>,
        newOffsets: List<Float>,
        newHeights: List<Float>,
        scrollPos: Float,
        viewportHeight: Float,
        placeholdersPending: Boolean,
    ): Float? {
        if (!placeholdersPending) return null
        if (oldOffsets.isEmpty() || oldHeights.isEmpty()) return null
        if (oldOffsets.size != oldHeights.size || newOffsets.size != newHeights.size) return null
        if (oldOffsets.size != newOffsets.size) return null
        if (!scrollPos.isFinite()) return null

        val viewport = if (viewportHeight.isFinite()) viewportHeight.coerceAtLeast(0f) else 0f
        val center = scrollPos + viewport / 2f

        // The page the center falls inside: first page whose end is past the center.
        var index = -1
        for (i in oldOffsets.indices) {
            val end = oldOffsets[i] + oldHeights[i]
            if (center < end) {
                index = i
                break
            }
        }
        if (index < 0) return null

        val oldHeight = oldHeights[index]
        val fraction = if (oldHeight > 0f) {
            ((center - oldOffsets[index]) / oldHeight).coerceIn(0f, 1f)
        } else {
            0f
        }
        val newCenter = newOffsets[index] + fraction * newHeights[index]
        val result = newCenter - viewport / 2f
        return if (result.isFinite()) result else null
    }
}
