package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import kotlin.math.abs

/**
 * S1 ciclo 3 red series: the CONTRACT for the continuous strip's page shape. The S1 repro
 * (JPEG 800x49740, aspect 800/49740 = 0.0161) laid out at fit-width must occupy its TRUE
 * height — 62.2x the strip width — the same shape the stock WebtoonStripImageView measures
 * (onMeasure: height = width * imageHeight / imageWidth, no floor) and upstream's
 * SCALE_TYPE_FIT_WIDTH minimum guarantees (mihonapp/mihon, WebtoonPageHolder.setImage). The
 * baseline policy (the 0.05 aspect floor the viewer has carried since its first continuous
 * commit, cac5014ff 2026-11-01) fails the below-the-floor cases: it caps the document height
 * at 20x the strip width and squashes every taller page below width-fit scale — the
 * placement leg of S1, verified in code at AndroidxWebGpuContinuousViewer.kt:463 and :665
 * (`.coerceAtLeast(0.05f)`), untouched by PR #58/#59 (decode-only diffs).
 *
 * Pure JVM: the policy only computes the document's numbers; the GPU wiring is
 * device-validated per the merge gate.
 */
class ContinuousPageHeightPolicyTest {

    private val stripWidth = 1080f

    private fun assertNear(expected: Float, actual: Float) {
        (abs(expected - actual) < 1e-4f) shouldBe true
    }

    // ------------------------------------------------- S1: the reported page

    @Test
    fun `S1 repro 800x49740 lays out at its true fit-width height`() {
        // aspect = 800/49740; true height = 1080 * 49740 / 800 = 67149 px (62.17x the width).
        val height = ContinuousPageHeightPolicy.pageHeightPx(stripWidth, 800f / 49740f)
        assertNear(67_149f, height)
    }

    @Test
    fun `S1 repro page is taller than the old 20x cap (no squashing below fit-width)`() {
        val height = ContinuousPageHeightPolicy.pageHeightPx(stripWidth, 800f / 49740f)
        // The floored baseline returns exactly 20x the strip width (21600); the true
        // fit-width height is 67149. The page must be TALLER than the old cap.
        (height > 20f * stripWidth) shouldBe true
    }

    @Test
    fun `aspect below the old floor keeps fit-width (page 50x its width)`() {
        // 800x40000: aspect 0.02 — below the 0.05 floor, true height 50x the strip width.
        assertNear(50f * stripWidth, ContinuousPageHeightPolicy.pageHeightPx(stripWidth, 0.02f))
    }

    @Test
    fun `aspect far below the old floor keeps fit-width (a 100x-tall page)`() {
        // aspect 0.01 = a page 100x its width: the old floor squashed it 5x.
        assertNear(100f * stripWidth, ContinuousPageHeightPolicy.pageHeightPx(stripWidth, 0.01f))
    }

    // ------------------------------------------------- unchanged boundaries

    @Test
    fun `aspect exactly at the old floor is unchanged (20x the strip width)`() {
        assertNear(20f * stripWidth, ContinuousPageHeightPolicy.pageHeightPx(stripWidth, 0.05f))
    }

    @Test
    fun `aspect above the floor is unchanged (a normal page, bit for bit)`() {
        assertNear(stripWidth / 0.7f, ContinuousPageHeightPolicy.pageHeightPx(stripWidth, 0.7f))
    }

    @Test
    fun `degenerate aspect falls back to the placeholder shape`() {
        val placeholder = stripWidth / ContinuousPageHeightPolicy.DEFAULT_PAGE_ASPECT
        assertNear(placeholder, ContinuousPageHeightPolicy.pageHeightPx(stripWidth, 0f))
        assertNear(placeholder, ContinuousPageHeightPolicy.pageHeightPx(stripWidth, -0.5f))
        assertNear(placeholder, ContinuousPageHeightPolicy.pageHeightPx(stripWidth, Float.NaN))
        assertNear(placeholder, ContinuousPageHeightPolicy.pageHeightPx(stripWidth, Float.POSITIVE_INFINITY))
    }

    // ------------------------------------------------- the overlay measurement guard

    @Test
    fun `overlay height is the page height below the Constraints limit`() {
        assertNear(1_543f, ContinuousPageHeightPolicy.overlayHeightPx(1_543f))
        assertNear(67_149f, ContinuousPageHeightPolicy.overlayHeightPx(67_149f))
    }

    @Test
    fun `overlay height clamps at the Constraints limit for ultra-tall pages`() {
        // Compose cannot measure past ~262,143 px (build 39 crashed at 274,869): the overlay
        // layer clamps, the GPU document does not.
        assertNear(
            ContinuousPageHeightPolicy.MAX_OVERLAY_PX.toFloat(),
            ContinuousPageHeightPolicy.overlayHeightPx(1_000_000f),
        )
    }
}
