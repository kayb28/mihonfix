package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import eu.kanade.tachiyomi.ui.reader.viewer.ViewerGesturePolicy

/**
 * Pure zoom math for the EXPERIMENTAL continuous viewer (Fallo A de docs/PROBLEMAS.md, su
 * «fase futura» — DOCUMENTO INSTRUCTIVO del 2026-12-06 «Zoom en el visor EXPERIMENTAL (todos
 * los modos)», §4 Método B: estado junto a scrollPos, gestos que coexisten con el scrollable,
 * transform aplicado a las colocaciones PageDraw y el reporte sobre el viewport transformado).
 *
 * The strip is numbers only (see [AndroidxWebGpuContinuousViewer]): the scroll position is a
 * float and every frame redraws the surface from it. Zoom is the same discipline — a
 * transform of three numbers (zoom, horizontal pan, scroll) with no composable ever measured
 * at the magnified height:
 *
 *  - the document point under a screen point (x, y) at zoom z is `docY = scroll + y / z` and
 *    `docX = (x - surfaceWidth / 2 - panX) / z` — the strip center sits at the surface center
 *    plus panX, pages stack at their document offsets and the page holding the reader is the
 *    one at the center of the EFFECTIVE viewport (surfaceHeight / z,
 *    [effectiveViewportHeightPx]);
 *  - a pinch keeps the document point under the centroid stationary while the centroid itself
 *    moves by the fingers' pan, so the content tracks the fingers exactly ([applyPinch]);
 *  - a double tap toggles fit ↔ [ViewerGesturePolicy.DOUBLE_TAP_ZOOM] about the tapped point
 *    ([applyDoubleTap]) — the same semantics the paged experimental viewer answers (capa T4);
 *  - one finger keeps scrolling the document even while zoomed: a screen-px scroll delta is
 *    delta / z in document pixels ([scrollDelta]) and the scroll clamps to the effective
 *    viewport ([maxScroll]) — the gesture layer's scroll pipeline is untouched.
 *
 * Sharpness is the stored texture itself: the continuous viewer stores every page's FULL
 * NATIVE frame (each region-route band is the native pixels of its source rectangle), so a
 * zoomed frame samples its own native pixels — no re-decode on zoom, and the region route is
 * planned in every mode since CALIDAD TOTAL (2026-12-09 — P2's decode kill-switch retired
 * with the androidx.webgpu backend it protected against).
 */
internal object ContinuousZoomPolicy {

    /** The strip's transform: the zoom (1 fits), the horizontal pan and the scroll position. */
    data class Transform(
        val zoom: Float,
        val panX: Float,
        val scrollPos: Float,
    )

    /**
     * The viewport's height in DOCUMENT pixels at [zoom]: the magnified window the surface
     * shows. At 1 it is the surface height bit for bit.
     */
    fun effectiveViewportHeightPx(surfaceHeightPx: Float, zoom: Float): Float =
        if (zoom <= 1f) surfaceHeightPx else surfaceHeightPx / zoom

    /**
     * Largest scroll position at [zoom]: the document height minus the effective viewport —
     * a magnified strip scrolls deeper than a fitted one, page by page.
     */
    fun maxScroll(totalHeight: Float, surfaceHeightPx: Float, zoom: Float): Float =
        (totalHeight - effectiveViewportHeightPx(surfaceHeightPx, zoom)).coerceAtLeast(0f)

    /**
     * The horizontal pan range at [zoom]: ±half of what the magnified strip exceeds the
     * surface by, or nothing when it still fits — a zoomed strip never shows empty side
     * margins, the clamp the paged viewer's renderer applies per frame.
     */
    fun panXRange(stripWidthPx: Float, surfaceWidthPx: Float, zoom: Float): Float =
        ((stripWidthPx * zoom - surfaceWidthPx) / 2f).coerceAtLeast(0f)

    /** [panX] clamped to its range at [zoom]. */
    fun clampPanX(panX: Float, stripWidthPx: Float, surfaceWidthPx: Float, zoom: Float): Float {
        val range = panXRange(stripWidthPx, surfaceWidthPx, zoom)
        return panX.coerceIn(-range, range)
    }

    /**
     * A screen-px scroll delta as document pixels at [zoom]: at 1 it is the delta bit for
     * bit (the gesture layer's scroll pipeline behaves exactly as today), and a magnified
     * strip moves by the magnification so the content tracks the finger exactly.
     */
    fun scrollDelta(screenDelta: Float, zoom: Float): Float =
        if (zoom <= 1f) screenDelta else screenDelta / zoom

    /**
     * The transform of a pinch at [centroid] with [zoomRatio] (span new/old) and the fingers'
     * [panDeltaX]/[panDeltaY] (screen px): the document point under the OLD centroid lands
     * under the centroid MOVED by the pan, so the content follows the fingers; the zoom
     * rides the shared clamp ([ViewerGesturePolicy.clampZoom] — parity with the paged viewer,
     * 4x cap and a collapse back to fit), and both axes clamp to their ranges — clamped
     * anchoring at the edges, like every image viewer.
     */
    fun applyPinch(
        zoom: Float,
        panX: Float,
        scrollPos: Float,
        centroidX: Float,
        centroidY: Float,
        zoomRatio: Float,
        panDeltaX: Float,
        panDeltaY: Float,
        surfaceWidthPx: Float,
        surfaceHeightPx: Float,
        stripWidthPx: Float,
        totalHeight: Float,
    ): Transform {
        val newZoom = ViewerGesturePolicy.clampZoom(zoom * zoomRatio)
        val movedX = centroidX + panDeltaX
        val movedY = centroidY + panDeltaY
        // The document point under the centroid before the pinch...
        val docY = scrollPos + centroidY / zoom
        val docX = (centroidX - surfaceWidthPx / 2f - panX) / zoom
        // ...lands under the moved centroid at the new zoom.
        val newScroll = docY - movedY / newZoom
        val newPanX = movedX - surfaceWidthPx / 2f - docX * newZoom
        return Transform(
            zoom = newZoom,
            panX = clampPanX(newPanX, stripWidthPx, surfaceWidthPx, newZoom),
            scrollPos = newScroll.coerceIn(
                0f,
                maxScroll(totalHeight, surfaceHeightPx, newZoom),
            ),
        )
    }

    /**
     * The transform of a double tap at ([tapX], [tapY]): toggles fit ↔
     * [ViewerGesturePolicy.DOUBLE_TAP_ZOOM] with the paged viewer's semantics — zooming in
     * anchors the tapped document point (the same math as [applyPinch] about the tap), and
     * returning to fit keeps the document point at the screen center centered, no pan.
     */
    fun applyDoubleTap(
        zoom: Float,
        panX: Float,
        scrollPos: Float,
        tapX: Float,
        tapY: Float,
        surfaceWidthPx: Float,
        surfaceHeightPx: Float,
        stripWidthPx: Float,
        totalHeight: Float,
    ): Transform {
        val target = ViewerGesturePolicy.doubleTapTargetZoom(zoom)
        return if (target > 1f) {
            applyPinch(
                zoom = zoom,
                panX = panX,
                scrollPos = scrollPos,
                centroidX = tapX,
                centroidY = tapY,
                zoomRatio = target / zoom,
                panDeltaX = 0f,
                panDeltaY = 0f,
                surfaceWidthPx = surfaceWidthPx,
                surfaceHeightPx = surfaceHeightPx,
                stripWidthPx = stripWidthPx,
                totalHeight = totalHeight,
            )
        } else {
            // Back to fit: keep the document point at the screen center where it is.
            val docY = scrollPos + surfaceHeightPx / 2f / zoom
            Transform(
                zoom = 1f,
                panX = 0f,
                scrollPos = docY.coerceIn(0f, maxScroll(totalHeight, surfaceHeightPx, 1f)),
            )
        }
    }
}
