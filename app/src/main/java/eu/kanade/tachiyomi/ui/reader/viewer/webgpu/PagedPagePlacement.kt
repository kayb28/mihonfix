package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import fork.core.reader.LongStripFitPolicy

/**
 * Fallo F, ciclo 2 (orden del usuario 2026-12-02, §1.2): the REAL paged route of
 * [AndroidxWebGpuSurfaceRenderer], extracted whole as pure math so it is JVM-testable.
 *
 * The first Fallo F fix (T-F, PR #21) placed the pure placement in [LongStripFitPolicy],
 * but the ROUTE the renderer actually walks — fit → the page's REAL tile plan → one
 * [GpuTilePlanPolicy.Quad] per tile — was only reachable behind a live GPU surface, so
 * no test could walk it. This object is that route, bit-for-bit: the renderer's
 * `pageToTileQuads` delegates here and only zips the quads with the page's live textures.
 *
 * What the route guarantees for a page taller than the viewport at width-fit
 * ([LongStripFitPolicy.place]'s tall page):
 * - placement at WIDTH-FIT with a top-pinned window (F1): never a global scale <1 below
 *   width-fit — the page's quads span at least the viewport, they never shrink to fit it whole;
 * - every planned tile becomes exactly one quad (F3): the quads' union covers the full-page
 *   quad exactly, in reading order.
 */
object PagedPagePlacement {

    /**
     * The paged route's quads for one page: the [LongStripFitPolicy] fit mapped through the
     * page's REAL tile plan (the tiles [AndroidxWebGpuSurfaceRenderer.createFromImage]
     * created — pass them in the order [GpuTilePlanPolicy.planTiles] produced).
     *
     * @param tiles the page's real tile rectangles ([GpuTilePlanPolicy.Tile]).
     * @param frameWidth the page's full frame width in px (the tiles' source frame).
     * @param frameHeight the page's full frame height in px.
     * @param surfaceWidth the viewport width in surface px.
     * @param surfaceHeight the viewport height in surface px.
     * @param zoom the page zoom (>= 1; 1 fits).
     * @param panX pan in surface px (the gesture layer's conventions, x right).
     * @param panY pan in surface px (y down; the route flips it into NDC).
     * @param maxQuads the drawable quad budget of one frame (PARAMS_SLOTS).
     * @throws IllegalArgumentException when the tile plan exceeds [maxQuads] (the page cannot
     *         be drawn whole in one frame) or is empty: failing LOUD — the page's error
     *         overlay, with this message — beats the pre-ciclo-2 silent truncation of the
     *         tail tiles (a page that "rendered" without its bottom).
     */
    fun quads(
        tiles: List<GpuTilePlanPolicy.Tile>,
        frameWidth: Int,
        frameHeight: Int,
        surfaceWidth: Int,
        surfaceHeight: Int,
        zoom: Float,
        panX: Float,
        panY: Float,
        maxQuads: Int,
    ): List<GpuTilePlanPolicy.Quad> {
        require(tiles.isNotEmpty()) { "Page ${frameWidth}x$frameHeight has no tile plan" }
        require(tiles.size <= maxQuads) {
            "Page ${frameWidth}x$frameHeight needs ${tiles.size} tiles but one frame draws at most $maxQuads"
        }
        val fit = LongStripFitPolicy.place(
            frameWidth = frameWidth,
            frameHeight = frameHeight,
            surfaceWidth = surfaceWidth,
            surfaceHeight = surfaceHeight,
            zoom = zoom,
            panX = panX,
            panY = panY,
        )
        return tiles.map { tile ->
            GpuTilePlanPolicy.tileQuad(
                frameWidth = frameWidth,
                frameHeight = frameHeight,
                tile = tile,
                pageScaleX = fit.scaleX,
                pageScaleY = fit.scaleY,
                pageOffsetX = fit.offsetX,
                pageOffsetY = fit.offsetY,
            )
        }
    }
}
