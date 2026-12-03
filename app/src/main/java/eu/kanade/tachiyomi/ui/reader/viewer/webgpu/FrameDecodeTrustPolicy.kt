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
 * (sampleSize 2, 4, … 32) — the HQ contract: legible at a lower resolution, never a
 * squeezed aspect;
 * - past the sample ceiling the frame is accepted as delivered (never worse than today:
 *   what the pixels are is what the placement gets), with the three values in logcat.
 *
 * Pure JVM (same pattern as the Continuous* / GpuTilePlanPolicy family).
 */
object FrameDecodeTrustPolicy {

    /** The highest subsample factor tried before accepting a frame as delivered. */
    const val MAX_SAMPLE = 32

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
     * null at the ceiling — past it the wiring accepts the frame as delivered.
     */
    fun nextSample(current: Int): Int? = when {
        current <= 0 -> 2
        current * 2 <= MAX_SAMPLE -> current * 2
        else -> null
    }
}
