package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

/**
 * S1 ciclo 3 (orden del usuario 2026-12-05 «PRIMERO: LECTURA DE CÓDIGO VERIFICADA», Paso 1):
 * pure page-shape math for the CONTINUOUS (strip) viewer — the height a page occupies in the
 * document at fit-width, extracted from [AndroidxWebGpuContinuousViewer] so the strip's minimum
 * scale is JVM-testable like every other viewer decision.
 *
 * The verified S1 placement bug lives here in BASELINE form: the inline layout the viewer has
 * carried since its first continuous commit (`cac5014ff`, 2026-11-01) divides the strip width by
 * the page's aspect **floored at 0.05** — a MAXIMUM laid-out height of 20x the page width. A
 * page taller than 20x its width (the S1 repro: JPEG 800x49740, aspect 0.0161) is laid out
 * SHORTER than its fit-width height, so the page draws BELOW width-fit scale: the whole strip
 * squashed vertically (3.11x for 800x49740). No PR touched this — #58/#59 are decode-only
 * (their diffs touch no placement file).
 *
 * The red series ([ContinuousPageHeightPolicyTest]) encodes the CONTRACT the fix must reach:
 * a strip page of ANY aspect lays out at its true fit-width height, like the stock
 * [eu.kanade.tachiyomi.ui.reader.viewer.webtoon.WebtoonStripImageView.onMeasure] (height =
 * width * imageHeight / imageWidth, no floor) and like upstream's webtoon minimum scale
 * (SCALE_TYPE_FIT_WIDTH, mihonapp/mihon WebtoonPageHolder.setImage).
 *
 * [MAX_OVERLAY_PX] guards the Compose layer, not the GPU: the overlay Boxes are measured, and
 * Compose's Constraints cannot represent heights past ~262,143 px (build 39 crashed measuring
 * a 274,869 px box — see [AndroidxWebGpuContinuousViewer]'s class doc). The GPU document
 * itself is pure numbers (scrollPos/offsets are Floats), so only the overlay's measured height
 * clamps.
 */
object ContinuousPageHeightPolicy {

    /** Width-over-height assumed for a page whose texture (and shape) is not known yet. */
    const val DEFAULT_PAGE_ASPECT = 0.7f

    /**
     * Compose's Constraints packing limit: a measurable height above this throws "Can't
     * represent a width of 0 and height of N in Constraints" (build 39, 274,869 px).
     */
    const val MAX_OVERLAY_PX = 262_143

    /**
     * The height a page occupies in the document at fit-width.
     *
     * BASELINE (red series): the aspect floors at 0.05 — the maximum document height is 20x
     * the strip width, and every page taller than 20x its width is squashed below fit-width.
     * The fix removes the floor: any positive, finite aspect lays out at its true fit-width
     * height; a degenerate aspect (<= 0, NaN, infinite) falls back to [DEFAULT_PAGE_ASPECT]
     * (a real decoded frame is at least 1x1, so only a corrupt value can reach it).
     */
    fun pageHeightPx(pageWidthPx: Float, aspect: Float): Float {
        val shape = if (aspect > 0f && aspect.isFinite()) aspect else DEFAULT_PAGE_ASPECT
        return pageWidthPx / shape.coerceAtLeast(0.05f)
    }

    /**
     * The height the overlay layer may MEASURE for a page of [pageHeightPx]: the true height,
     * clamped to [MAX_OVERLAY_PX] so Compose's Constraints never overflow on ultra-tall pages
     * (the GPU and the scroll math still use the true height — only measurement clamps).
     */
    fun overlayHeightPx(pageHeightPx: Float): Float = pageHeightPx.coerceAtMost(MAX_OVERLAY_PX.toFloat())
}
