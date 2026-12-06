package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * Serie roja (evidence/zoom-continuo-red — DOCUMENTO INSTRUCTIVO del 2026-12-06 «Zoom en el
 * visor EXPERIMENTAL (todos los modos)»; Fallo A de docs/PROBLEMAS.md, su «fase futura»):
 * the zoom contract of the continuous experimental viewer. [V ancla] the viewer's own KDoc
 * defers it («Pinch zoom stays on the HQ viewer for this mode until a later phase») while the
 * paged experimental viewer already zooms (capa T4: ViewerGesturePolicy + setTransform), so
 * the four reading modes all having zoom is the phase this contract pins: pinch about the
 * centroid with the content tracking the fingers, double tap fit ↔ 2,5 about the tapped point
 * (the SAME semantics as the paged T4 layer), clamps that never show empty margins, the
 * effective viewport the report policy must see, and fit staying bit for bit. Pure math, no
 * views, no WebGPU — the same discipline as ContinuousPageReportPolicyTest.
 */
class ContinuousZoomPolicyTest {

    /** Surface 1000x2000: fits a 1000-wide strip at 1x. */
    private val width = 1000f
    private val height = 2000f
    private val strip = 1000f
    private val total = 3000f

    @Test
    fun `the effective viewport shrinks with the zoom and fit is the surface bit for bit`() {
        ContinuousZoomPolicy.effectiveViewportHeightPx(height, 1f) shouldBe height
        ContinuousZoomPolicy.effectiveViewportHeightPx(height, 2.5f) shouldBe 800f
    }

    @Test
    fun `a magnified strip scrolls deeper than a fitted one`() {
        ContinuousZoomPolicy.maxScroll(total, height, 1f) shouldBe 1000f
        ContinuousZoomPolicy.maxScroll(total, height, 2.5f) shouldBe 2200f
    }

    @Test
    fun `a pinch keeps the document point under the centroid stationary`() {
        val result = ContinuousZoomPolicy.applyPinch(
            zoom = 1f,
            panX = 0f,
            scrollPos = 1000f,
            centroidX = 500f,
            centroidY = 900f,
            zoomRatio = 2f,
            panDeltaX = 0f,
            panDeltaY = 0f,
            surfaceWidthPx = width,
            surfaceHeightPx = height,
            stripWidthPx = strip,
            totalHeight = total,
        )
        result shouldBe ContinuousZoomPolicy.Transform(zoom = 2f, panX = 0f, scrollPos = 1450f)
        // The contract, recomputed: the document point under the centroid before...
        val docYBefore = 1000f + 900f / 1f
        val docXBefore = (500f - width / 2f - 0f) / 1f
        // ...is still under the (moved) centroid after.
        (result.scrollPos + 900f / result.zoom) shouldBe docYBefore
        ((500f - width / 2f - result.panX) / result.zoom) shouldBe docXBefore
    }

    @Test
    fun `the content tracks the fingers - a pan moves the scroll by the pan over the zoom`() {
        val result = ContinuousZoomPolicy.applyPinch(
            zoom = 2f,
            panX = 0f,
            scrollPos = 1450f,
            centroidX = 500f,
            centroidY = 900f,
            zoomRatio = 1f,
            panDeltaX = 0f,
            panDeltaY = 300f,
            surfaceWidthPx = width,
            surfaceHeightPx = height,
            stripWidthPx = strip,
            totalHeight = total,
        )
        // Fingers moved DOWN 300 screen px at zoom 2: the document scrolls back 150 doc px.
        result shouldBe ContinuousZoomPolicy.Transform(zoom = 2f, panX = 0f, scrollPos = 1300f)
    }

    @Test
    fun `a magnified strip pans horizontally with the centroid`() {
        // Surface 800 wide, strip 1080 (side padding): at 2x the strip exceeds it by 1360.
        val result = ContinuousZoomPolicy.applyPinch(
            zoom = 2f,
            panX = 0f,
            scrollPos = 500f,
            centroidX = 400f,
            centroidY = 1000f,
            zoomRatio = 1f,
            panDeltaX = 100f,
            panDeltaY = 0f,
            surfaceWidthPx = 800f,
            surfaceHeightPx = height,
            stripWidthPx = 1080f,
            totalHeight = total,
        )
        result.panX shouldBe 100f
        result.zoom shouldBe 2f
    }

    @Test
    fun `the pan clamps so a zoomed strip never shows empty side margins`() {
        ContinuousZoomPolicy.panXRange(1000f, 2000f, 4f) shouldBe 1000f
        ContinuousZoomPolicy.clampPanX(5000f, 1000f, 2000f, 4f) shouldBe 1000f
        // A strip that still fits at 1x cannot pan at all.
        ContinuousZoomPolicy.panXRange(1000f, 2000f, 1f) shouldBe 0f
        ContinuousZoomPolicy.clampPanX(300f, 1000f, 2000f, 1f) shouldBe 0f
    }

    @Test
    fun `the zoom rides the shared T4 clamp - 4x cap, a collapse snaps back to fit`() {
        val raised = ContinuousZoomPolicy.applyPinch(
            zoom = 2f,
            panX = 0f,
            scrollPos = 100f,
            centroidX = 500f,
            centroidY = 1000f,
            zoomRatio = 2f,
            panDeltaX = 0f,
            panDeltaY = 0f,
            surfaceWidthPx = width,
            surfaceHeightPx = height,
            stripWidthPx = strip,
            totalHeight = total,
        )
        raised.zoom shouldBe 4f
        raised.scrollPos shouldBe 350f
        val collapsed = ContinuousZoomPolicy.applyPinch(
            zoom = 1f,
            panX = 0f,
            scrollPos = 1000f,
            centroidX = 500f,
            centroidY = 1000f,
            zoomRatio = 0.3f,
            panDeltaX = 0f,
            panDeltaY = 0f,
            surfaceWidthPx = width,
            surfaceHeightPx = height,
            stripWidthPx = strip,
            totalHeight = total,
        )
        collapsed shouldBe ContinuousZoomPolicy.Transform(zoom = 1f, panX = 0f, scrollPos = 1000f)
    }

    @Test
    fun `the scroll clamps at the document edges while zoomed`() {
        // Zoomed 2x at the deepest scroll (2000 of max 2000), two fingers panning UP past
        // the end: the anchor wants 2250, the effective-viewport clamp holds the last page.
        val bottom = ContinuousZoomPolicy.applyPinch(
            zoom = 2f,
            panX = 0f,
            scrollPos = 2000f,
            centroidX = 500f,
            centroidY = 1000f,
            zoomRatio = 1f,
            panDeltaX = 0f,
            panDeltaY = -500f,
            surfaceWidthPx = width,
            surfaceHeightPx = height,
            stripWidthPx = strip,
            totalHeight = total,
        )
        bottom.scrollPos shouldBe 2000f
        // A two-finger pan at the very top cannot scroll above the strip's first pixel.
        val top = ContinuousZoomPolicy.applyPinch(
            zoom = 1f,
            panX = 0f,
            scrollPos = 0f,
            centroidX = 500f,
            centroidY = 100f,
            zoomRatio = 2f,
            panDeltaX = 0f,
            panDeltaY = 500f,
            surfaceWidthPx = width,
            surfaceHeightPx = height,
            stripWidthPx = strip,
            totalHeight = total,
        )
        top.scrollPos shouldBe 0f
    }

    @Test
    fun `a double tap zooms to 2_5x about the tapped point`() {
        val result = ContinuousZoomPolicy.applyDoubleTap(
            zoom = 1f,
            panX = 0f,
            scrollPos = 1000f,
            tapX = 500f,
            tapY = 1000f,
            surfaceWidthPx = width,
            surfaceHeightPx = height,
            stripWidthPx = strip,
            totalHeight = total,
        )
        result shouldBe ContinuousZoomPolicy.Transform(zoom = 2.5f, panX = 0f, scrollPos = 1600f)
        // The tapped document point stays under the tapped screen point.
        (result.scrollPos + 1000f / result.zoom) shouldBe (1000f + 1000f / 1f)
    }

    @Test
    fun `a double tap from zoomed returns to fit keeping the screen center`() {
        val result = ContinuousZoomPolicy.applyDoubleTap(
            zoom = 2.5f,
            panX = 0f,
            scrollPos = 1600f,
            tapX = 300f,
            tapY = 400f,
            surfaceWidthPx = width,
            surfaceHeightPx = height,
            stripWidthPx = strip,
            totalHeight = total,
        )
        result shouldBe ContinuousZoomPolicy.Transform(zoom = 1f, panX = 0f, scrollPos = 1000f)
    }

    @Test
    fun `the report policy evaluates P1 and P2 on the transformed viewport`() {
        val layout = ContinuousPageReportPolicy.Layout(
            offsets = listOf(0f, 800f, 1600f),
            heights = listOf(800f, 800f, 800f),
        )
        // At fit the viewport reaches the end of the strip: the end-of-strip rule (P2) wins
        // and the LAST page is reported.
        ContinuousPageReportPolicy.reportedPageIndex(
            layout = layout,
            scrollPos = 1500f,
            viewportHeight = ContinuousZoomPolicy.effectiveViewportHeightPx(1000f, 1f),
        ) shouldBe 2
        // Zoomed 2x the same scroll shows half the document: no exemption, the top-of-
        // viewport page (P1) wins instead.
        ContinuousPageReportPolicy.reportedPageIndex(
            layout = layout,
            scrollPos = 1500f,
            viewportHeight = ContinuousZoomPolicy.effectiveViewportHeightPx(1000f, 2f),
        ) shouldBe 1
    }

    @Test
    fun `a transformless pinch at fit changes nothing and a screen delta is the doc delta`() {
        val identity = ContinuousZoomPolicy.applyPinch(
            zoom = 1f,
            panX = 0f,
            scrollPos = 777f,
            centroidX = 250f,
            centroidY = 750f,
            zoomRatio = 1f,
            panDeltaX = 0f,
            panDeltaY = 0f,
            surfaceWidthPx = width,
            surfaceHeightPx = height,
            stripWidthPx = strip,
            totalHeight = total,
        )
        identity shouldBe ContinuousZoomPolicy.Transform(zoom = 1f, panX = 0f, scrollPos = 777f)
        ContinuousZoomPolicy.scrollDelta(123.5f, 1f) shouldBe 123.5f
        ContinuousZoomPolicy.scrollDelta(300f, 2f) shouldBe 150f
    }
}
