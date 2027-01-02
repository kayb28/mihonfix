package eu.kanade.tachiyomi.data.coil

import kotlin.math.min
import kotlin.math.sqrt

/**
 * The pure decode plan for the webtoon strips path of [ImageDecoder]: how wide the
 * strips of a page are, and the sample the page's frame is decoded at to cut them from.
 *
 * The page budget [MAX_PAGE_BYTES] is a hard cap, not a hint: neither the strips nor
 * the frame they are cut from may exceed the budget width, so a page whose aspect
 * ratio makes the budget width smaller than the view still decodes within the budget
 * — narrower and softer, never bigger. (FIJO aud20-06: the old formula floored the
 * strip width at the view width, which silently voided the budget on tall pages: an
 * 800x49740 page decoded whole, frame and strips, for a peak over twice the budget.)
 */
object StripDecodePolicy {

    /** No page — frame or strips — may take more decoded bytes than this. */
    const val MAX_PAGE_BYTES = 128 * 1024 * 1024

    /** Older GPUs can't draw a texture wider than this. */
    const val MAX_STRIP_WIDTH = 4096

    /** The strips of one page are [stripWidth] wide, cut from a frame decoded at 1/[decodeSample]. */
    data class Plan(val stripWidth: Int, val decodeSample: Int)

    /**
     * The widest frame of a [pageWidth]x[pageHeight] page whose full decode still fits
     * [MAX_PAGE_BYTES] at [bytesPerPixel] per pixel: the decoded size grows with the
     * square of the width at a fixed aspect ratio.
     */
    fun budgetWidth(pageWidth: Int, pageHeight: Int, bytesPerPixel: Int): Int =
        sqrt(MAX_PAGE_BYTES.toDouble() / bytesPerPixel * pageWidth / pageHeight).toInt().coerceAtLeast(1)

    /** The width a frame decoded at 1/[decodeSample] of [pageWidth] comes out at (the decoder rounds up). */
    fun frameWidth(pageWidth: Int, decodeSample: Int): Int = ceilDiv(pageWidth, decodeSample.coerceAtLeast(1))

    /**
     * Plans the decode of a [pageWidth]x[pageHeight] page. [sampledWidth] is the width
     * the caller's own sample size leaves; the strips keep it (or the view width, when
     * that is wider) unless the budget requires narrower. When the frame the strips
     * would be cut from still exceeds the budget width — floor division leaves sample
     * 1 on a page just over budget — the frame is sampled once more and the strips
     * narrow to the frame, so strips only ever scale down.
     */
    fun plan(
        pageWidth: Int,
        pageHeight: Int,
        sampledWidth: Int,
        viewWidth: Int,
        bytesPerPixel: Int,
    ): Plan {
        val budget = budgetWidth(pageWidth, pageHeight, bytesPerPixel)
        var stripWidth = min(maxOf(viewWidth, sampledWidth), budget)
            .coerceAtMost(MAX_STRIP_WIDTH)
            .coerceIn(1, pageWidth)
        var decodeSample = (pageWidth / stripWidth).coerceAtLeast(1)
        if (frameWidth(pageWidth, decodeSample) > budget) {
            decodeSample = ceilDiv(pageWidth, budget)
            stripWidth = min(stripWidth, frameWidth(pageWidth, decodeSample))
        }
        return Plan(stripWidth, decodeSample)
    }

    private fun ceilDiv(numerator: Int, denominator: Int): Int = (numerator + denominator - 1) / denominator
}
