package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

/**
 * Regresiones visor R2 (orden 2026-12-02): pure decision for releasing the continuous
 * viewer's restore anchor. The anchor glues the viewport to the restored page while
 * the strip's numbers are still placeholder-sized (the viewer lays unknown pages out
 * at a 0.7 aspect), re-deriving the scroll position on every relayout until
 * onPageScrolled releases it. The old release condition - anchor page at the viewport
 * center on a surface with its real width - says nothing about the page's SHAPE: with
 * a tall strip at fit-width (real aspect 60+) the placeholder offsets are tens of
 * times smaller than the real ones, the anchor released on the first scroll event
 * with every aspect still unknown, every later relayout grew the strip under a stale
 * scroll position, and the viewport landed on an early page (typically the first) -
 * which the report policy then SAVED as read progress. Release only when the anchor
 * page's real aspect is known; the page keeps its sticky glue (relayout re-derives
 * the scroll from the anchor's offset) until its texture lands. Pure decision,
 * JVM-testable (same pattern as ContinuousPageReportPolicy / CoverRefreshPolicy).
 */
object ContinuousRestorePolicy {

    /**
     * R2: the restore anchor is released only when ALL of these hold:
     * - [anchorOnScreen]: the anchor page sits at the viewport center;
     * - [surfaceWidthPx] > 1: the surface has reported its real width (before the first
     *   frame the layout is 1px-page sized and a center match says nothing);
     * - [anchorAspectKnown]: the anchor page's REAL aspect arrived (its texture is
     *   stored), so the layout it anchors is stable - not the 0.7 placeholder.
     */
    fun shouldReleaseAnchor(
        anchorOnScreen: Boolean,
        surfaceWidthPx: Int,
        anchorAspectKnown: Boolean,
    ): Boolean = anchorOnScreen && surfaceWidthPx > 1 && anchorAspectKnown
}
