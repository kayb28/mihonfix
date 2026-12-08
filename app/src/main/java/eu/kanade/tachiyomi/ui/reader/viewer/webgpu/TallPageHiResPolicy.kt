package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import kotlin.math.roundToInt

/**
 * DOCUMENTO INSTRUCTIVO del usuario 2026-12-06 «Restaurar la calidad total de páginas
 * altas en el EXPERIMENTAL (sin pantalla negra)» — the DOBLE PISO de presentación (§5
 * Paso 3, opción 2, decidido TRAS la verificación §2 del Paso 1): the RUTA B single-tile
 * guarantee stays the ALWAYS-PRESENT safe floor (en movimiento → piso seguro: 1 tesela,
 * visibles, jamás negras — no se elimina, R10/§4), and AT REST the VISIBLE REGION
 * re-renders at FULL resolution (en reposo → re-render de la región visible a resolución
 * completa vía la maquinaria de regiones), SOLO en los modos donde la degradación
 * corresponde (los modos verticales), y si el piso hi-res falla → se queda el piso seguro
 * (degradar AL FALLAR, no por defecto).
 *
 * Paso 1 (verificación §2 sobre main 22b47f082, anclas [V]):
 *  - the «descuido» was REAL (RUTA B fork.53 applied the single-tile degradation
 *    UNIFORMLY — the horizontal pager lost its full-quality giants) and was ALREADY
 *    reverted per mode by P2 (PR #65 → fork.55, merge-commit 494814cb2: routeKilled /
 *    singleTileGuaranteed / fallbackStartSample per mode) — TODAY the degradation lives
 *    ONLY in the vertical modes ([V] código: RegionDecodePolicy + los 4 cables de
 *    AndroidxWebGpuBaseViewer.decodeAndUpload; PR #70 no tocó decode).
 *  - so the instructive's opción 1 («una línea/condición con mode ausente») has NO
 *    remaining premise in main — the open gap vs «calidad total» is the vertical modes'
 *    DEFAULT-soft giants (the RUTA B signed cost: «VISIBILITY, not parity»), and the
 *    instructive's own opción 2 (this policy) closes it without touching the floor.
 *
 * CALIDAD TOTAL (orden del usuario 2026-12-09 «el nuevo visor experimental aún dibuja
 * las páginas altas en baja calidad… debería poder dibujar las páginas en su calidad
 * completa»): the DEFAULT-soft gap itself is now closed upstream of this floor — the
 * region route is planned in EVERY mode on the native GLES backend (fork.64 retired
 * androidx.webgpu, whose multi-tile bug RUTA B was built against), so the vertical
 * giants store AS TILES and draw nítidas from the first frame. This floor stays as the
 * REST re-render for the pages the region route could NOT tile (its abort hands them to
 * the full-frame ladder, where RUTA B's guarantee degrades them to one texture): the
 * doble piso's shape is unchanged — in motion the safe floor, at rest the hi-res region
 * — it just covers the rare fallback pages now ([floorNeeded]).
 *
 * Pure decisions, JVM-testable (same pattern as SingleTileFramePolicy /
 * ContinuousZoomPolicy). The wiring — the viewers' rest detection and the hi-res overlay
 * tile — is the only caller; on any failure the floor stays and the page NEVER goes
 * multi-tile, never black.
 */
object TallPageHiResPolicy {

    /**
     * The settle window before the pager/strip counts as «en reposo»: motion pulses reset
     * it, stillness past it applies the hi-res floor. [I] scope decision (instructive §5
     * does not fix a number): 350 ms — well under half a second, imperceptible as
     * latency, far above the frame pace.
     */
    const val REST_SETTLE_MS = 350L

    /**
     * Whether the hi-res rest floor is ON for this viewer: the user's opt-in flag AND the
     * degradation's own mode axis — the single-tile guarantee modes (the verticals) only.
     * The horizontal pager already draws tall pages at full quality (P2 fork.55): it needs
     * NO floor, and the instructive's flag rule (§5 Paso 3.3 — «flag default OFF si el
     * cambio toca modos que hoy funcionan», precedente PR #70) keeps the OFF state exactly
     * today's fitted presentation, restorable without a new build.
     */
    fun enabled(flagOn: Boolean, singleTileGuarantee: Boolean): Boolean =
        flagOn && singleTileGuarantee

    /**
     * CALIDAD TOTAL (orden del usuario 2026-12-09): whether a stored page still needs the
     * hi-res rest floor at all — only a RUTA B FALLBACK page does (single texture, frame
     * over the one-texture limit → soft). A page the region route stored AS TILES already
     * draws at full resolution in every frame (nítida in motion and at rest), so its
     * floor would only re-decode pixels the strip already shows; a page that fits one
     * texture was always full resolution (bit for bit today). The wiring's skip guard is
     * the only caller.
     */
    fun floorNeeded(frameExceedsOneTexture: Boolean, storedAsTiles: Boolean): Boolean =
        frameExceedsOneTexture && !storedAsTiles

    /**
     * Whether the viewer counts as «en reposo»: the last motion pulse is at least
     * [REST_SETTLE_MS] old AND the page sits at fit (zoom <= 1 — [I] scope decision: a
     * zoomed state keeps the floor-only presentation of today; the zoomed texture sampling
     * is unchanged by this phase).
     */
    fun settled(msSinceLastMotion: Long, zoom: Float): Boolean =
        msSinceLastMotion >= REST_SETTLE_MS && zoom <= 1f

    /** The visible portion of a frame, in frame pixels (top-down). */
    data class VisibleRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width: Int get() = right - left
        val height: Int get() = bottom - top
    }

    /**
     * The part of the frame the viewport currently shows, from the SAME NDC placement the
     * frame draws with ([fork.core.reader.LongStripFitPolicy.Fit] for the paged viewer, the
     * placed [GlesSurfaceRenderer.PageDraw] transform for the continuous one —
     * both are NDC half-extents + center). NDC y is up while frames are top-first (the
     * shader flips: uv.y = 0.5 − y·0.5), and the page's own NDC extent maps to
     * [0, frameHeight], so the top edge of the visible window maps from the LARGEST NDC y.
     * Nothing visible, or a degenerate placement → null.
     */
    fun visibleFrameRect(
        scaleX: Float,
        scaleY: Float,
        offsetX: Float,
        offsetY: Float,
        frameWidth: Int,
        frameHeight: Int,
    ): VisibleRect? {
        if (scaleX <= 0f || scaleY <= 0f || frameWidth <= 0 || frameHeight <= 0) return null
        val leftNdc = maxOf(-1f, offsetX - scaleX)
        val rightNdc = minOf(1f, offsetX + scaleX)
        val topNdc = minOf(1f, offsetY + scaleY)
        val bottomNdc = maxOf(-1f, offsetY - scaleY)
        if (rightNdc <= leftNdc || topNdc <= bottomNdc) return null
        val left = (((leftNdc - offsetX) / scaleX + 1f) / 2f * frameWidth).roundToInt()
            .coerceIn(0, frameWidth)
        val right = (((rightNdc - offsetX) / scaleX + 1f) / 2f * frameWidth).roundToInt()
            .coerceIn(0, frameWidth)
        val top = ((offsetY + scaleY - topNdc) / (2f * scaleY) * frameHeight).roundToInt()
            .coerceIn(0, frameHeight)
        val bottom = ((offsetY + scaleY - bottomNdc) / (2f * scaleY) * frameHeight).roundToInt()
            .coerceIn(0, frameHeight)
        if (right <= left || bottom <= top) return null
        return VisibleRect(left, top, right, bottom)
    }

    /**
     * The hi-res region to decode for [rect]: clamped inside the frame and CUT to ONE
     * texture at the HQ-effective band ceiling ([DeviceTextureLimitPolicy.regionBandCeiling]
     * — ENMIENDA v1: bands planned above it were created «texture ok» but never rendered on
     * the user's device, while the HQ draws these same pages at its 4096 default). The shape
     * is the floor's own guarantee: EXACTLY one texture — the only draw path proven on this
     * device (RUTA B §1.2) — so the floor overlay can never become the multi-tile draw that
     * never drew, never a black page. The cut keeps the region's TOP (the reading position);
     * whatever the cut leaves stays on the safe floor. Degenerate → null.
     */
    fun regionFor(
        rect: VisibleRect,
        frameWidth: Int,
        frameHeight: Int,
        deviceLimit: Int,
    ): GpuTilePlanPolicy.Tile? {
        if (frameWidth <= 0 || frameHeight <= 0) return null
        if (rect.right <= rect.left || rect.bottom <= rect.top) return null
        val limit = DeviceTextureLimitPolicy.regionBandCeiling(deviceLimit)
        val left = rect.left.coerceIn(0, frameWidth - 1)
        val top = rect.top.coerceIn(0, frameHeight - 1)
        val right = rect.right.coerceIn(left + 1, frameWidth).coerceAtMost(left + limit)
        val bottom = rect.bottom.coerceIn(top + 1, frameHeight).coerceAtMost(top + limit)
        val width = right - left
        val height = bottom - top
        if (width <= 0 || height <= 0) return null
        val region = GpuTilePlanPolicy.Tile(sourceX = left, sourceY = top, width = width, height = height)
        // The single-tile shape is the floor's own guarantee — assert it at the policy level.
        if (!SingleTileFramePolicy.fitsOneTexture(width, height, deviceLimit)) return null
        return region
    }
}
