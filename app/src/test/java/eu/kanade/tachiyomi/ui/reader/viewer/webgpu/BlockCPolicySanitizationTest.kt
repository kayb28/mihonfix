package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * Block C audit (REASIGNACION-CD-01): degenerate inputs must not propagate
 * through the pure policies. Valid-input behavior stays pinned by each
 * policy's own test class; these cases only cover the sanitization.
 */
class BlockCPolicySanitizationTest {

    @Test
    fun `zoom policy survives NaN and zero zoom`() {
        ContinuousZoomPolicy.effectiveViewportHeightPx(1000f, Float.NaN) shouldBe 1000f
        ContinuousZoomPolicy.effectiveViewportHeightPx(1000f, 0f) shouldBe 1000f
        ContinuousZoomPolicy.scrollDelta(Float.NaN, 2f) shouldBe 0f
        ContinuousZoomPolicy.clampPanX(Float.NaN, 1000f, 500f, 2f) shouldBe 0f
    }

    @Test
    fun `tile plan is capped and degenerate plans are empty`() {
        GpuTilePlanPolicy.planTiles(width = 100000, height = 100000, maxDimension = 16).shouldBeEmpty()
        GpuTilePlanPolicy.planTiles(width = 0, height = 100, maxDimension = 16).shouldBeEmpty()
    }

    @Test
    fun `mismatched layout lists do not crash report or anchor`() {
        val layout = ContinuousPageReportPolicy.Layout(
            offsets = listOf(0f, 100f, 200f),
            heights = listOf(100f),
        )
        ContinuousPageReportPolicy.reportedPageIndex(layout, Float.NaN, Float.NaN) shouldBe 0
        ContinuousLoadingAnchorPolicy.reanchorScroll(
            oldOffsets = listOf(0f, 100f),
            oldHeights = listOf(100f),
            newOffsets = listOf(0f, 100f),
            newHeights = listOf(100f, 100f),
            scrollPos = 0f,
            viewportHeight = 100f,
            placeholdersPending = true,
        ) shouldBe null
    }

    @Test
    fun `NaN quads are not visible`() {
        val quad = ContinuousTileSelectionPolicy.TileQuad(
            handle = 1,
            scaleX = Float.NaN,
            scaleY = 0.5f,
            offsetX = 0f,
            offsetY = 0f,
        )
        ContinuousTileSelectionPolicy.intersectsViewport(quad) shouldBe false
    }

    @Test
    fun `partial image signatures are rejected`() {
        // PNG magic prefix only, no full signature/IHDR.
        ImageHeaderDimensionsPolicy.parse(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)) shouldBe null
        // GIF prefix that is neither GIF87a nor GIF89a.
        val gif = "GIF00a".toByteArray() + byteArrayOf(0x10, 0, 0x10, 0)
        ImageHeaderDimensionsPolicy.parse(gif) shouldBe null
    }

    @Test
    fun `nextSample does not overflow and budget distinguishes never fits`() {
        FrameDecodeTrustPolicy.nextSample(Int.MAX_VALUE) shouldBe null
        FrameDecodeTrustPolicy.firstSampleFittingBudgetOrNull(100000, 100000, 1) shouldBe null
        FrameDecodeTrustPolicy.firstSampleFittingBudget(100, 100, 100000) shouldBe 1
    }

    @Test
    fun `page cache window clamps degenerate extents`() {
        AndroidxWebGpuPageCachePolicy.window(anchor = 5, size = 10, behind = -3, ahead = Int.MAX_VALUE) shouldBe
            5..9
    }

    @Test
    fun `observatory closed count never exceeds created`() {
        GpuDeviceObservatory.resetForTest()
        GpuDeviceObservatory.onDeviceClosed("test")
        GpuDeviceObservatory.openDevices() shouldBe 0
        GpuDeviceObservatory.resetForTest()
    }
}
