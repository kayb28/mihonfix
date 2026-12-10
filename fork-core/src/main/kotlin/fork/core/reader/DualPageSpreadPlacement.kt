package fork.core.reader

/**
 * Dual unificado (paso 5): the placement of a two-page spread on the EXPERIMENTAL
 * paged viewer — pure math, JVM-testable, no Android. The viewer asks for both halves
 * at once because the spread zooms and pans as ONE unit: the zoom is about the screen
 * centre (the seam), never about each half's own centre — zooming each half about
 * itself would grow them over the seam and superimpose the two pages there — and the
 * pan is clamped so the two quads' union keeps covering the viewport.
 *
 * Each half starts from its own [LongStripFitPolicy.place] at zoom 1 on its half
 * viewport (half the surface width, full height): a normal page aspect-fits its half,
 * a page taller than its half at width-fit windows top-pinned inside it. The fit is
 * then mapped to full-screen NDC (half the width, the half's centre at ±0.5) and the
 * shared zoom/pan applied on top.
 *
 * The caller orders the halves: it passes the page that reads first as the LEFT or
 * the RIGHT half according to the reading direction (right in R2L, left in L2R) —
 * this policy knows nothing of reading order, only of geometry.
 */
object DualPageSpreadPlacement {

    /** One half of a spread, placed in full-screen NDC (half-extents + centre, as [LongStripFitPolicy.Fit]). */
    data class Half(
        val scaleX: Float,
        val scaleY: Float,
        val offsetX: Float,
        val offsetY: Float,
    ) {
        /** The half's right edge in NDC. */
        val rightEdge: Float get() = offsetX + scaleX

        /** The half's left edge in NDC. */
        val leftEdge: Float get() = offsetX - scaleX

        /** The half's top edge in NDC. */
        val topEdge: Float get() = offsetY + scaleY

        /** The half's bottom edge in NDC. */
        val bottomEdge: Float get() = offsetY - scaleY
    }

    /** Both halves of a spread, placed in full-screen NDC. */
    data class Spread(val left: Half, val right: Half)

    /**
     * Places a two-page spread on a [surfaceWidth]x[surfaceHeight] viewport.
     *
     * @param leftFrameWidth/Height the frame of the page drawn on the left half.
     * @param rightFrameWidth/Height the frame of the page drawn on the right half.
     * @param zoom the spread zoom (>= 1; 1 fits), about the screen centre.
     * @param panX/panY the spread pan in surface px (the gesture layer's conventions:
     *   x right, y down) — shared by both halves, clamped so the union keeps covering
     *   the viewport; a spread narrower than the viewport at fit does not pan at all.
     */
    fun place(
        leftFrameWidth: Int,
        leftFrameHeight: Int,
        rightFrameWidth: Int,
        rightFrameHeight: Int,
        surfaceWidth: Int,
        surfaceHeight: Int,
        zoom: Float,
        panX: Float,
        panY: Float,
    ): Spread {
        val sw = surfaceWidth.coerceAtLeast(1).toFloat()
        val sh = surfaceHeight.coerceAtLeast(1).toFloat()
        val z = zoom.coerceAtLeast(1f)
        val halfWidth = surfaceWidth / 2

        // Base fit per half at zoom 1, no pan — the fit each half would have alone.
        val leftFit = LongStripFitPolicy.place(
            frameWidth = leftFrameWidth,
            frameHeight = leftFrameHeight,
            surfaceWidth = halfWidth,
            surfaceHeight = surfaceHeight,
            zoom = 1f,
            panX = 0f,
            panY = 0f,
        )
        val rightFit = LongStripFitPolicy.place(
            frameWidth = rightFrameWidth,
            frameHeight = rightFrameHeight,
            surfaceWidth = halfWidth,
            surfaceHeight = surfaceHeight,
            zoom = 1f,
            panX = 0f,
            panY = 0f,
        )

        // Zoom about the screen centre: each half's scale grows and its centre moves
        // away from the seam by the same factor, so the halves meet at the seam but
        // never cross it. (The base fits are computed at pan 0, so their offsetX is 0
        // and the half centres sit exactly at ∓0.5 before the zoom.)
        val left = Half(
            scaleX = leftFit.scaleX * 0.5f * z,
            scaleY = leftFit.scaleY * z,
            offsetX = -0.5f * z,
            offsetY = leftFit.offsetY * z,
        )
        val right = Half(
            scaleX = rightFit.scaleX * 0.5f * z,
            scaleY = rightFit.scaleY * z,
            offsetX = 0.5f * z,
            offsetY = rightFit.offsetY * z,
        )

        // The pan, in NDC, clamped so the two quads' union keeps covering the viewport
        // [-1, 1] on both axes. A spread narrower than the viewport has no range and
        // stays put (pan 0) instead of drifting off-centre.
        val unionLeft = minOf(left.leftEdge, right.leftEdge)
        val unionRight = maxOf(left.rightEdge, right.rightEdge)
        val unionBottom = minOf(left.bottomEdge, right.bottomEdge)
        val unionTop = maxOf(left.topEdge, right.topEdge)
        val panXNdc = clampPan(panX / sw * 2f, 1f - unionRight, -1f - unionLeft)
        val panYNdc = clampPan(-panY / sh * 2f, 1f - unionTop, -1f - unionBottom)
        return Spread(
            left = left.copy(offsetX = left.offsetX + panXNdc, offsetY = left.offsetY + panYNdc),
            right = right.copy(offsetX = right.offsetX + panXNdc, offsetY = right.offsetY + panYNdc),
        )
    }

    /** Clamps [pan] into [low, high] when the range is non-empty; a spread narrower than the viewport stays put. */
    private fun clampPan(pan: Float, low: Float, high: Float): Float =
        if (low <= high) pan.coerceIn(low, high) else 0f
}
