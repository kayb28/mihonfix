package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

/**
 * S1 ciclo 3 (orden del usuario 2026-12-05 «PRIMERO: LECTURA DE CÓDIGO VERIFICADA», Paso 1):
 * pure page-shape math for the CONTINUOUS (strip) viewer — the height a page occupies in the
 * document at fit-width, extracted from [AndroidxWebGpuContinuousViewer] so the strip's minimum
 * scale is JVM-testable like every other viewer decision.
 *
 * THE S1 PLACEMENT FIX: the inline layout this replaces divided the strip width by the page's
 * aspect **floored at 0.05** — a MAXIMUM laid-out height of 20x the page width, carried since
 * the first continuous commit (`cac5014ff`, 2026-11-01) and untouched by PR #58/#59 (both
 * decode-only). A page taller than 20x its width (the S1 repro: JPEG 800x49740, aspect 0.0161)
 * laid out SHORTER than its fit-width height and drew BELOW width-fit scale: the whole strip
 * squashed 3.11x vertically, whichever branch the decode took. The floor is gone: a strip page
 * of ANY aspect lays out at its true fit-width height — the same shape the stock
 * [eu.kanade.tachiyomi.ui.reader.viewer.webtoon.WebtoonStripImageView.onMeasure] measures
 * (height = width * imageHeight / imageWidth, no floor) and upstream's webtoon minimum scale
 * guarantees (SCALE_TYPE_FIT_WIDTH, mihonapp/mihon WebtoonPageHolder.setImage: tall pages are
 * scrolled, never shrunk below width-fit).
 *
 * [MAX_OVERLAY_PX] guards the Compose layer, not the GPU: the overlay Boxes are measured, and
 * Compose's Constraints cannot represent heights past ~262,143 px (build 39 crashed measuring
 * a 274,869 px box — see [AndroidxWebGpuContinuousViewer]'s class doc). The GPU document itself
 * is pure numbers (scrollPos/offsets are Floats), so only the overlay's measured height clamps.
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
     * The height a page occupies in the document at fit-width — any positive, finite aspect.
     * The 0.05 floor of the baseline is GONE (the S1 fix): the page's height is its true
     * fit-width height, however tall. A degenerate aspect (<= 0, NaN, infinite) falls back
     * to [DEFAULT_PAGE_ASPECT] — a real decoded frame is at least 1x1, so only a corrupt
     * value can reach it.
     */
    fun pageHeightPx(pageWidthPx: Float, aspect: Float): Float {
        if (!pageWidthPx.isFinite() || pageWidthPx <= 0f) return 0f
        val shape = if (aspect > 0f && aspect.isFinite()) aspect else DEFAULT_PAGE_ASPECT
        val height = pageWidthPx / shape
        return if (height.isFinite()) height else Float.MAX_VALUE
    }

    /**
     * The height the overlay layer may MEASURE for a page of [pageHeightPx]: the true height,
     * clamped to [MAX_OVERLAY_PX] so Compose's Constraints never overflow on ultra-tall pages
     * (the GPU and the scroll math still use the true height — only measurement clamps).
     */
    fun overlayHeightPx(pageHeightPx: Float): Float =
        if (pageHeightPx.isNaN()) 0f else pageHeightPx.coerceIn(0f, MAX_OVERLAY_PX.toFloat())
}
