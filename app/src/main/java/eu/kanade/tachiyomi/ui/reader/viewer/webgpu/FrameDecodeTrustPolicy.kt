package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

/**
 * S1 (orden 2026-12-04 + enmienda v3): pure trust decisions for the EXPERIMENTAL viewer's
 * decoded frames. The HQ viewer proves the native decoder (ca.mpreg.imagedecoder) CAN hand
 * over a full 800x49740 frame on the user's device, so a tall page reported short by the
 * decode is not a format limit — it is a degraded decode, and placing it as delivered is
 * the Fallo F signature: the whole strip squeezed into the viewport. The wiring checks
 * every full frame against the decoder's own header parse (and every sampled re-decode
 * against its expected proportions) with these decisions:
 *
 * - a frame matching the header (exactly, or with width/height swapped — the decoder
 *   applies an EXIF quarter turn, which legitimately swaps the reported dimensions) is
 *   trusted, bit-for-bit with the pre-S1 behavior for every normal page;
 * - a mismatching frame (or an OutOfMemoryException: the frame does not fit the decoder's
 *   memory budget) is re-decoded with the decoder's native proportional subsampling
 *   (sampleSize 2, 4, … 32) — the HQ contract: legible at a lower resolution, never a
 *   squeezed aspect;
 * - past the sample ceiling the frame is accepted as delivered (never worse than today:
 *   what the pixels are is what the placement gets), with the three values in logcat.
 *
 * S1 ciclo 2 (orden 2026-12-04 «busca y aplica soluciones, toma en cuenta el repo base de
 * mihon»): the ceiling is no longer a free pass. Ciclo 1 measured every frame against the
 * DECODER's own header — a decoder that caps its header hands over a matching capped frame
 * and the trust passes: the squished page. The reference is now the FILE's own header (the
 * independent parse; without it, the decoder's), and past the sample ceiling only a frame
 * that kept the reference's aspect ([acceptsDeliveredFrame]) is accepted as delivered —
 * anything else is routed to a proportional BitmapFactory fallback decode
 * ([firstSampleFittingBudget] picks its starting sample), the same answer upstream mihon
 * gave this class of problem (mihon#3190: peek the real dimensions, decode the tall page
 * with BitmapFactory tiles instead of the path that cannot hold it).
 *
 * Pure JVM (same pattern as the Continuous* / GpuTilePlanPolicy family).
 */
object FrameDecodeTrustPolicy {

    /** The highest subsample factor tried before the proportional fallback decides. */
    const val MAX_SAMPLE = 32

    /**
     * S1 ciclo 2: a delivered frame counts as proportional while its aspect ratio stays
     * within this factor of the reference's (or of the reference swapped — the EXIF
     * quarter turn). Covers the ceil rounding of a legitimate sampled decode at tiny
     * sizes; a capped or clamped frame (the Fallo F signature: 800x1777 delivered for
     * 800x49740) is ~28x off and never passes.
     */
    const val ASPECT_TOLERANCE = 1.25f

    /**
     * S1 ciclo 2: the pixel budget the BitmapFactory fallback starts from — 128 MiB of
     * ARGB_8888 pixels, the page budget the stock strips path caps a page at
     * (MAX_PAGE_BYTES, coil ImageDecoder). [firstSampleFittingBudget] picks the smallest
     * power-of-two sample that fits it.
     */
    const val FALLBACK_BUDGET_PIXELS = 32L * 1024 * 1024

    data class Size(val width: Int, val height: Int)

    /**
     * S1: whether a decoded frame's dimensions are the header's own. A quarter-turn EXIF
     * rotation is a legitimate swap (the decoder rotates, so the pixels ARE the swapped
     * size — the placement is correct with them); anything else is a degraded decode.
     */
    fun frameMatchesHeader(
        headerWidth: Int,
        headerHeight: Int,
        frameWidth: Int,
        frameHeight: Int,
    ): Boolean {
        val exact = frameWidth == headerWidth && frameHeight == headerHeight
        val quarterTurn = frameWidth == headerHeight && frameHeight == headerWidth
        return exact || quarterTurn
    }

    /**
     * S1: the dimensions a sampled re-decode must produce to be trusted — the header
     * shrunk by [sample] with the decoder's own ceil semantics (`decode` shrinks to
     * ceil(size / sampleSize)). [sample] of 0 or 1 is the full frame.
     */
    fun expectedSampledSize(headerWidth: Int, headerHeight: Int, sample: Int): Size? {
        if (headerWidth <= 0 || headerHeight <= 0 || sample < 0) return null
        if (sample <= 1) return Size(headerWidth, headerHeight)
        // Long: a width near Int.MAX_VALUE would overflow the round-up in Int.
        val width = ((headerWidth.toLong() + sample - 1) / sample).toInt()
        val height = ((headerHeight.toLong() + sample - 1) / sample).toInt()
        if (width <= 0 || height <= 0) return null
        return Size(width, height)
    }

    /**
     * S1: the next subsample factor after [current] (0 = the full frame just failed), or
     * null at the ceiling — past it [acceptsDeliveredFrame] (ciclo 2) decides whether the
     * delivered frame may still be placed as delivered.
     */
    fun nextSample(current: Int): Int? = when {
        current <= 0 -> 2
        current * 2 <= MAX_SAMPLE -> current * 2
        else -> null
    }

    /**
     * S1 ciclo 2: whether a frame that never matched the reference may still be placed
     * as delivered. Only a frame that kept the reference's aspect ratio (or its EXIF
     * quarter-turn swap) may: placing anything else is the Fallo F signature — the whole
     * strip squeezed into the viewport. A non-proportional frame goes to the proportional
     * BitmapFactory fallback instead, never to the placement.
     *
     * BASELINE (evidence/s1-ciclo2-red): the ciclo-1 ceiling — anything is accepted as
     * delivered, proportional or not (the escape that placed the squished page).
     */
    fun acceptsDeliveredFrame(
        referenceWidth: Int,
        referenceHeight: Int,
        frameWidth: Int,
        frameHeight: Int,
    ): Boolean = true

    /**
     * S1 ciclo 2: the first power-of-two sample whose ceil-sampled pixel count fits
     * [maxPixels] — 1 when the page already fits, never above [MAX_SAMPLE] (the page
     * cannot be big enough to need more). This is the BitmapFactory fallback's starting
     * inSampleSize; a runtime OutOfMemoryError doubles it through [nextSample], like the
     * native path.
     *
     * BASELINE (evidence/s1-ciclo2-red): no budget logic — always the full decode.
     */
    fun firstSampleFittingBudget(width: Int, height: Int, maxPixels: Long): Int = 1
}
