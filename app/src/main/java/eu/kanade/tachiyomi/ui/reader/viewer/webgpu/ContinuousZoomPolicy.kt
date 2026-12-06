package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

/**
 * SERIE ROJA (evidence/zoom-continuo-red — DOCUMENTO INSTRUCTIVO del 2026-12-06 «Zoom en el
 * visor EXPERIMENTAL (todos los modos)»; Fallo A de docs/PROBLEMAS.md, su «fase futura»):
 * BASELINE con la conducta ACTUAL del visor continuo — SIN zoom. [V ancla] el KDoc del propio
 * visor: «Pinch zoom stays on the HQ viewer for this mode until a later phase»
 * (AndroidxWebGpuContinuousViewer), y el paginado experimental sí zoomea (capa T4:
 * ViewerGesturePolicy + setTransform). Este skeleton ignora el zoom en todas sus salidas
 * (zoom siempre 1, sin pan horizontal, viewport efectivo = superficie, scroll como hoy),
 * así que los tests del contrato de ContinuousZoomPolicyTest nacen ROJOS — la rama
 * feat/zoom-continuo implementa el contrato y aterriza esos MISMOS tests en verde.
 */
internal object ContinuousZoomPolicy {

    /** The strip's transform: the zoom (1 fits), the horizontal pan and the scroll position. */
    data class Transform(
        val zoom: Float,
        val panX: Float,
        val scrollPos: Float,
    )

    /**
     * CONDUCTA ACTUAL: the surface height, whatever the zoom — the strip has no zoom, so the
     * document window is the whole surface. CONTRATO: the magnified window (surface / zoom).
     */
    fun effectiveViewportHeightPx(surfaceHeightPx: Float, zoom: Float): Float = surfaceHeightPx

    /**
     * CONDUCTA ACTUAL: the document height minus the surface. CONTRATO: minus the EFFECTIVE
     * viewport at the zoom, so a magnified strip scrolls deeper than a fitted one.
     */
    fun maxScroll(totalHeight: Float, surfaceHeightPx: Float, zoom: Float): Float =
        (totalHeight - surfaceHeightPx).coerceAtLeast(0f)

    /** CONDUCTA ACTUAL: cero — sin pan horizontal. CONTRATO: ±(strip·zoom − surface)/2. */
    fun panXRange(stripWidthPx: Float, surfaceWidthPx: Float, zoom: Float): Float = 0f

    /** CONDUCTA ACTUAL: siempre 0. CONTRATO: el pan acotado a su rango por zoom. */
    fun clampPanX(panX: Float, stripWidthPx: Float, surfaceWidthPx: Float, zoom: Float): Float = 0f

    /**
     * CONDUCTA ACTUAL: el delta tal cual (zoom 1 implícito). CONTRATO: delta / zoom — el
     * contenido sigue al dedo exacto a cualquier aumento.
     */
    fun scrollDelta(screenDelta: Float, zoom: Float): Float = screenDelta

    /**
     * CONDUCTA ACTUAL: la pinch NO existe — el transform vuelve a fit con el scroll de hoy.
     * CONTRATO: el punto de documento bajo el centroide queda bajo el centroide MOVIDO (el
     * contenido sigue a los dedos) y el zoom monta el clamp compartido de la capa T4.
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
    ): Transform = Transform(
        zoom = 1f,
        panX = 0f,
        scrollPos = scrollPos.coerceIn(0f, maxScroll(totalHeight, surfaceHeightPx, 1f)),
    )

    /**
     * CONDUCTA ACTUAL: el doble toque NO existe — fit y al scroll de hoy. CONTRATO: alterna
     * fit ↔ 2,5× anclado al punto tocado (misma semántica que la capa T4 del paginado) y la
     * vuelta a fit conserva el centro de pantalla.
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
    ): Transform = Transform(
        zoom = 1f,
        panX = 0f,
        scrollPos = scrollPos.coerceIn(0f, maxScroll(totalHeight, surfaceHeightPx, 1f)),
    )
}
