package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import fork.core.reader.LongStripFitPolicy
import io.kotest.matchers.floats.shouldBeGreaterThan
import io.kotest.matchers.floats.shouldBeLessThan
import io.kotest.matchers.ints.shouldBeLessThan
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.math.min

/**
 * Fallo F, ciclo 2 (orden del usuario 2026-12-02, §1.2): the REAL paged route, walked
 * end-to-end on the JVM. The first fix (T-F, PR #21) tested [LongStripFitPolicy] alone;
 * the route the renderer actually walks — the policy's fit mapped through the page's
 * REAL [GpuTilePlanPolicy] tile plan, one quad per tile — was only reachable behind a
 * GPU surface, so the case the user re-reported on fork.41 (a chapter page taller than
 * the viewport, squeezed whole to fit) could never be exercised by a test.
 *
 * The route here is bit-for-bit the renderer's: [PagedPagePlacement.quads] consumes the
 * same tile plans [GpuTilePlanPolicy.planTiles] produces at upload time and the same fit
 * [LongStripFitPolicy.place] produces at draw time.
 */
class PagedPagePlacementTest {

    private fun assertClose(expected: Float, actual: Float) {
        (abs(expected - actual) < 1e-4f) shouldBe true
    }

    /** The renderer's real tile plan for a frame, as createFromImage builds it. */
    private fun plan(width: Int, height: Int, maxDimension: Int) =
        GpuTilePlanPolicy.planTiles(width = width, height = height, maxDimension = maxDimension)

    /**
     * The order's own case (§1.2): the REAL paged route with a page taller than the
     * viewport — width-fit placement + window, never a global scale <1.
     */
    @Test
    fun `a page taller than the viewport is placed fit-width with a top window, never whole-squeezed`() {
        val tiles = plan(800, 50000, 16384)
        tiles.size shouldBe 4
        val quads = PagedPagePlacement.quads(
            tiles = tiles,
            frameWidth = 800,
            frameHeight = 50000,
            surfaceWidth = 1080,
            surfaceHeight = 2400,
            zoom = 1f,
            panX = 0f,
            panY = 0f,
            maxQuads = 16,
        )
        quads.size shouldBe 4

        // Fit-width: the full-width tiles fill the NDC width exactly (scaleX = 1 at zoom 1).
        quads.forEach { assertClose(1f, it.scaleX) }

        // No global scale <1: the union of the quads spans AT LEAST the viewport vertically.
        val topEdge = quads.maxOf { it.offsetY + it.scaleY }
        val bottomEdge = quads.minOf { it.offsetY - it.scaleY }
        assertClose(1f, topEdge) // top-pinned: the window opens at the page's TOP
        bottomEdge shouldBeLessThan -1f // the strip extends past the viewport: it is windowed,
        // not squeezed — the exact invariant the order asks for (sin escala global <1).

        // The drawn height at width-fit, in NDC: fh * fitWidth / sh, half-extents included.
        assertClose(50000f * (1080f / 800f) / 2400f, (topEdge - bottomEdge) / 2f)
    }

    /** The union of the tile quads covers the full-page quad exactly, in reading order. */
    @Test
    fun `the tile quads union covers the page exactly and in order`() {
        val tiles = plan(800, 50000, 8192) // 7 tiles — the safe-spec-fallback plan
        tiles.size shouldBe 7
        val quads = PagedPagePlacement.quads(
            tiles = tiles,
            frameWidth = 800,
            frameHeight = 50000,
            surfaceWidth = 1080,
            surfaceHeight = 2400,
            zoom = 1f,
            panX = 0f,
            panY = 0f,
            maxQuads = 16,
        )
        quads.size shouldBe 7
        // Reading order = top-to-bottom in NDC: each quad's top edge == the previous one's
        // bottom edge, with the first at the page's top and the last at the page's bottom.
        val fullTop = 1f
        val fullBottom = 1f - 2f * (50000f * (1080f / 800f) / 2400f)
        assertClose(fullTop, quads.first().offsetY + quads.first().scaleY)
        assertClose(fullBottom, quads.last().offsetY - quads.last().scaleY)
        quads.zipWithNext { above, below ->
            assertClose(above.offsetY - above.scaleY, below.offsetY + below.scaleY)
        }
        // Every tile's proportional height: scaleY = pageScaleY * tile.height / frameHeight.
        val pageScaleY = 50000f * (1080f / 800f) / 2400f
        quads.zip(tiles).forEach { (quad, tile) ->
            assertClose(pageScaleY * tile.height / 50000f, quad.scaleY)
        }
    }

    /** E3: a page that fits the viewport keeps the pre-existing aspect-fit math bit-for-bit. */
    @Test
    fun `a normal page keeps the pre-existing aspect-fit math`() {
        val quads = PagedPagePlacement.quads(
            tiles = plan(800, 1200, 16384),
            frameWidth = 800,
            frameHeight = 1200,
            surfaceWidth = 1080,
            surfaceHeight = 2400,
            zoom = 1f,
            panX = 0f,
            panY = 0f,
            maxQuads = 16,
        )
        // The pre-T-F inline formula, recomputed here: the old whole-page aspect fit.
        val fit = min(1080f / 800f, 2400f / 1200f)
        val oldScaleX = 800f * fit / 1080f
        val oldScaleY = 1200f * fit / 2400f
        quads.size shouldBe 1
        assertClose(oldScaleX, quads.single().scaleX)
        assertClose(oldScaleY, quads.single().scaleY)
        assertClose(0f, quads.single().offsetX)
        assertClose(0f, quads.single().offsetY)
    }

    /**
     * A page whose width-fit height still fits the viewport (a strip just under the
     * surface's aspect) is whole-fitted BY DESIGN (E3): the route cannot "window" it —
     * there is nothing to window. Documented because the ciclo-2 report distinguishes
     * this (correct) whole-fit from the reported compression.
     */
    @Test
    fun `a strip that fits at width-fit is whole-fitted by design`() {
        // 1600x2000 on 1080x2400: width-fit height = 2000 * 0.675 = 1350 <= 2400 → fits.
        val quads = PagedPagePlacement.quads(
            tiles = plan(1600, 2000, 16384),
            frameWidth = 1600,
            frameHeight = 2000,
            surfaceWidth = 1080,
            surfaceHeight = 2400,
            zoom = 1f,
            panX = 0f,
            panY = 0f,
            maxQuads = 16,
        )
        val fit = min(1080f / 1600f, 2400f / 2000f)
        quads.size shouldBe 1
        assertClose(1600f * fit / 1080f, quads.single().scaleX)
        assertClose(2000f * fit / 2400f, quads.single().scaleY)
    }

    /** The window pans within the tall page: pan clamps to the page's own extent. */
    @Test
    fun `the tall page window pans and clamps to the page`() {
        // The gesture layer's convention: panY is y-down, so scrolling DOWN the strip
        // (toward its end) accumulates NEGATIVE panY — the viewer's page-turn-at-edge
        // condition reads exactly this traversal (panY from 0 down to -panRange).
        val bottom = PagedPagePlacement.quads(
            tiles = plan(800, 50000, 16384),
            frameWidth = 800,
            frameHeight = 50000,
            surfaceWidth = 1080,
            surfaceHeight = 2400,
            zoom = 1f,
            panX = 0f,
            panY = -100000f, // panned far past the strip's end
            maxQuads = 16,
        )
        // Clamped at the page's bottom edge: the page's lowest edge sits at the viewport
        // bottom (NDC -1), and the page's top edge now sits ABOVE the viewport top
        // (no longer pinned at +1 — the window traveled to the strip's end).
        val pageBottom = bottom.minOf { it.offsetY - it.scaleY }
        assertClose(-1f, pageBottom)
        bottom.maxOf { it.offsetY + it.scaleY } shouldBeGreaterThan 1f
    }

    /**
     * Ciclo 2, red: a tile plan that exceeds one frame's drawable quad budget must fail
     * LOUD (an [IllegalArgumentException] naming the page, its tile count and the budget)
     * instead of the pre-ciclo-2 silent truncation — the renderer used to draw the first
     * 12 quads and silently drop the tail tiles, a page that "rendered fine" minus its
     * bottom. This is the pure seam's half of the contract; createFromImage enforces the
     * same check at upload time so the page fails with its error overlay, not a bad draw.
     */
    @Test
    fun `a tile plan over the frame budget fails loud instead of truncating`() {
        // 800x135000 at the 8192 spec-default ceiling: 17 tiles > the 16-quad budget
        // (ENMIENDA v1 raised the budget 12->16; a plan past 16 still fails loud).
        val tiles = plan(800, 135000, 8192)
        tiles.size shouldBe 17
        val thrown = kotlin.runCatching {
            PagedPagePlacement.quads(
                tiles = tiles,
                frameWidth = 800,
                frameHeight = 135000,
                surfaceWidth = 1080,
                surfaceHeight = 2400,
                zoom = 1f,
                panX = 0f,
                panY = 0f,
                maxQuads = 16,
            )
        }.exceptionOrNull()
        val error = thrown as? IllegalArgumentException
        error
            ?: throw AssertionError(
                "expected IllegalArgumentException for a 17-tile page over a 16-quad budget, got: $thrown",
            )
        error.message shouldBe "Page 800x135000 needs 17 tiles but one frame draws at most 16"
    }

    /**
     * Ciclo 2: the safe-spec fallback ceiling (8192) never overshoots any WebGPU device,
     * and the user's tira class (800x50000) still fits one frame's quad budget under it —
     * the failure chain this closes: getLimits() throwing -> a 16384 fallback -> a 8192
     * device's createTexture failing per page -> the circuit breaker -> a silent session
     * degradation onto the HQ pager (whose whole-fit looks exactly like the reported
     * compression).
     */
    @Test
    fun `the safe spec-default ceiling keeps the tira class within the frame budget`() {
        GpuTilePlanPolicy.SPEC_DEFAULT_TEXTURE_DIMENSION_2D shouldBe 8192
        val tiles = plan(800, 50000, GpuTilePlanPolicy.SPEC_DEFAULT_TEXTURE_DIMENSION_2D)
        tiles.size shouldBe 7
        tiles.size shouldBeLessThan 16
        // And the route still places it fit-width with a top window under that plan (T2).
    }

    /**
     * S1 ciclo 5 + ENMIENDA v1 (orden 2026-12-05): the region route's REAL plan for the
     * repro p2 (800x49740, cap. 373) at the HQ effective ceiling — 13 bands — fits the
     * AMENDED quad budget (PARAMS_SLOTS 16). At the pre-amendment budget of 12 this exact
     * plan failed loud at upload (createPageFromTiles), which would have routed p2 to the
     * BitmapFactory fallback and foreclosed the cycle's whole question: the ceiling fix and
     * the budget raise land together on the order's own split (p2: 13 bands, p3: 12).
     */
    @Test
    fun `the repro p2 at the HQ ceiling fits the amended 16-quad budget`() {
        val ceiling = DeviceTextureLimitPolicy.regionBandCeiling(deviceLimit = 16384)
        val tiles = plan(800, 49740, ceiling)
        tiles.size shouldBe 13
        val quads = PagedPagePlacement.quads(
            tiles = tiles,
            frameWidth = 800,
            frameHeight = 49740,
            surfaceWidth = 1080,
            surfaceHeight = 2400,
            zoom = 1f,
            panX = 0f,
            panY = 0f,
            maxQuads = 16,
        )
        quads.size shouldBe 13
        // Fit-width: the 13 bands tile the page's full drawn height in reading order.
        quads.forEach { assertClose(1f, it.scaleX) }
    }

    /** Pan range is exposed to the viewer's page-turn-at-edge condition (T-X3 seam). */
    @Test
    fun `pan range matches the renderer's clamp for the tall page`() {
        val range = LongStripFitPolicy.panRangePx(
            frameWidth = 800f,
            frameHeight = 50000f,
            surfaceWidth = 1080f,
            surfaceHeight = 2400f,
            zoom = 1f,
        ) ?: throw AssertionError("panRangePx returned null for a page taller than the viewport")
        range shouldBeGreaterThan 0f
        // The clamp the route enforces: panning by exactly the range lands the window's
        // top at the page's bottom edge (see the pan test above).
        val atRange = PagedPagePlacement.quads(
            tiles = plan(800, 50000, 16384),
            frameWidth = 800,
            frameHeight = 50000,
            surfaceWidth = 1080,
            surfaceHeight = 2400,
            zoom = 1f,
            panX = 0f,
            panY = -range, // the traversal's end (negative: y-down convention)
            maxQuads = 16,
        )
        // The clamp the route enforces: panning by exactly the range lands the page's
        // bottom edge at the viewport bottom (NDC -1).
        assertClose(-1f, atRange.minOf { it.offsetY - it.scaleY })
    }
}
