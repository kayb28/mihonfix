/**
 * Regresiones visor R1 (orden 2026-12-02): pure selection policy for the continuous
 * viewer's tile quads. After the Fallo F fix a tall strip at fit-width expands to one
 * quad per source tile (7+ at the 8192 spec ceiling, [GpuTilePlanPolicy]), and the
 * shared per-frame quad budget (PARAMS_SLOTS, 12) started truncating whole tiles in
 * silence: two visible strips = 14 quads > 12 -> the tail tiles (or the next strip)
 * never drew, and the frame's clear colour showed through as black bands "between
 * pages". This policy draws ONLY the tile quads intersecting the viewport (a screen
 * holds parts of a few pages, so the culled selection fits the budget for real
 * reading) and fails LOUD on a genuine overflow instead of truncating - the same
 * contract as the paged route's PagedPagePlacement. S1 ciclo 5 (ENMIENDA v1): the
 * frame's budget is 16 (was 12 since the R1 fix) — the HQ band ceiling (4096) plans
 * the 800x49740 repro at 13 bands. Pure decision, JVM-testable
 * (same pattern as ContinuousPageReportPolicy / CoverRefreshPolicy).
 */
object ContinuousTileSelectionPolicy {

    /**
     * One selectable tile quad: [handle] is whatever the wiring draws with (the tile's
     * GPU texture); the rest is the quad's NDC transform (half-extents + center),
     * matching GpuTilePlanPolicy.Quad.
     */
    data class TileQuad<T>(
        val handle: T,
        val scaleX: Float,
        val scaleY: Float,
        val offsetX: Float,
        val offsetY: Float,
    )

    /** Raised when even the viewport-culled selection exceeds the frame's quad budget. */
    class OverBudgetException(val visibleQuads: Int, val budget: Int) : IllegalStateException(
        "continuous frame needs $visibleQuads viewport-intersecting tile quads but the budget is $budget",
    )

    /**
     * R1: a quad needs drawing only when its NDC rectangle intersects the viewport
     * ([-1, 1]^2). Adjacent quads share edges, so edge-touching counts; a quad fully
     * outside the viewport on any axis is skipped.
     */
    fun intersectsViewport(quad: TileQuad<*>): Boolean {
        // NaN/infinite or negative half-extents are not drawable quads.
        if (!quad.scaleX.isFinite() || !quad.scaleY.isFinite() ||
            !quad.offsetX.isFinite() || !quad.offsetY.isFinite() ||
            quad.scaleX < 0f || quad.scaleY < 0f
        ) {
            return false
        }
        if (quad.offsetX + quad.scaleX <= -1f) return false
        if (quad.offsetX - quad.scaleX >= 1f) return false
        if (quad.offsetY + quad.scaleY <= -1f) return false
        if (quad.offsetY - quad.scaleY >= 1f) return false
        return true
    }

    /**
     * R1: the quads one continuous frame draws - every viewport-intersecting tile of
     * every page, in reading order (pages top-to-bottom, tiles within a page in plan
     * order), NEVER silently truncated: an overflow fails with [OverBudgetException]
     * so the session degrades visibly instead of showing black bands.
     */
    fun <T> selectTiles(pages: List<List<TileQuad<T>>>, maxQuads: Int): List<TileQuad<T>> {
        val selected = ArrayList<TileQuad<T>>()
        for (page in pages) {
            for (quad in page) {
                if (!intersectsViewport(quad)) continue
                selected.add(quad)
            }
        }
        val budget = maxQuads.coerceAtLeast(0)
        if (selected.size > budget) throw OverBudgetException(selected.size, budget)
        return selected
    }
}
