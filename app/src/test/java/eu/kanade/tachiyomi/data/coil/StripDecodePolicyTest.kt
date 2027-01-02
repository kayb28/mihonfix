package eu.kanade.tachiyomi.data.coil

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * FIJO aud20-06 (auditoría consolidada, alto #9): the webtoon strips budget contract.
 * The pre-fix formula floored the strip width at the view width
 * (`maxOf(viewWidth, min(sampledWidth, budgetWidth))` in ImageDecoder), so on a page
 * whose budget width is smaller than the view the budget limited nothing: the audit's
 * 800x49740 page decoded whole — frame and strips of 159,168,000 bytes each, a peak
 * over twice the 128 MiB budget. The contract: the budget is a hard cap on BOTH the
 * strips and the frame they are cut from, and where the budget does not bind the plan
 * is exactly what the old formula produced.
 */
class StripDecodePolicyTest {

    private fun ceilDiv(a: Int, b: Int) = (a + b - 1) / b

    /** Decoded bytes of the frame a plan for a page of [pageWidth]x[pageHeight] holds. */
    private fun frameBytes(pageWidth: Int, pageHeight: Int, plan: StripDecodePolicy.Plan, bytesPerPixel: Int): Long {
        val frameWidth = StripDecodePolicy.frameWidth(pageWidth, plan.decodeSample)
        return frameWidth.toLong() * ceilDiv(pageHeight, plan.decodeSample) * bytesPerPixel
    }

    /** Decoded bytes of all the strips of a plan: they keep the frame's aspect ratio. */
    private fun stripsBytes(pageWidth: Int, pageHeight: Int, plan: StripDecodePolicy.Plan, bytesPerPixel: Int): Long {
        val frameWidth = StripDecodePolicy.frameWidth(pageWidth, plan.decodeSample)
        val frameHeight = ceilDiv(pageHeight, plan.decodeSample)
        return plan.stripWidth.toLong() * (frameHeight.toLong() * plan.stripWidth / frameWidth) * bytesPerPixel
    }

    @Test
    fun `the audit's tall page stays within the budget - frame and strips`() {
        val plan = StripDecodePolicy.plan(
            pageWidth = 800,
            pageHeight = 49740,
            sampledWidth = 800,
            viewWidth = 1080,
            bytesPerPixel = 4,
        )

        plan.stripWidth shouldBe 400
        plan.decodeSample shouldBe 2
        (frameBytes(800, 49740, plan, 4) <= StripDecodePolicy.MAX_PAGE_BYTES) shouldBe true
        (stripsBytes(800, 49740, plan, 4) <= StripDecodePolicy.MAX_PAGE_BYTES) shouldBe true
    }

    @Test
    fun `an HDR tall page stays within the budget at 8 bytes per pixel`() {
        val plan = StripDecodePolicy.plan(
            pageWidth = 800,
            pageHeight = 49740,
            sampledWidth = 800,
            viewWidth = 1080,
            bytesPerPixel = 8,
        )

        (frameBytes(800, 49740, plan, 8) <= StripDecodePolicy.MAX_PAGE_BYTES) shouldBe true
        (stripsBytes(800, 49740, plan, 8) <= StripDecodePolicy.MAX_PAGE_BYTES) shouldBe true
    }

    @Test
    fun `a page wider than the texture cap still keeps its frame within the budget`() {
        val plan = StripDecodePolicy.plan(
            pageWidth = 8000,
            pageHeight = 8000,
            sampledWidth = 8000,
            viewWidth = 1080,
            bytesPerPixel = 4,
        )

        (plan.stripWidth <= StripDecodePolicy.MAX_STRIP_WIDTH) shouldBe true
        (frameBytes(8000, 8000, plan, 4) <= StripDecodePolicy.MAX_PAGE_BYTES) shouldBe true
    }

    @Test
    fun `where the budget does not bind the plan is the old formula's`() {
        // A normal page at full width.
        StripDecodePolicy.plan(1600, 2400, 1600, 1080, 4) shouldBe
            StripDecodePolicy.Plan(stripWidth = 1600, decodeSample = 1)
        // A page the caller's sample size already shrank.
        StripDecodePolicy.plan(3000, 2000, 1500, 1080, 4) shouldBe
            StripDecodePolicy.Plan(stripWidth = 1500, decodeSample = 2)
        // A page narrower than the view keeps its own width.
        StripDecodePolicy.plan(100, 100, 100, 1080, 4) shouldBe
            StripDecodePolicy.Plan(stripWidth = 100, decodeSample = 1)
    }

    @Test
    fun `strips only ever scale down from the frame`() {
        val cases = listOf(
            intArrayOf(800, 49740, 800, 1080, 4),
            intArrayOf(8000, 8000, 8000, 1080, 4),
            intArrayOf(2900, 2900, 2900, 1080, 4),
            intArrayOf(1600, 2400, 1600, 1080, 4),
        )
        for (case in cases) {
            val plan = StripDecodePolicy.plan(case[0], case[1], case[2], case[3], case[4])
            (plan.stripWidth <= StripDecodePolicy.frameWidth(case[0], plan.decodeSample)) shouldBe true
        }
    }
}
