package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

/**
 * FORMA BASELINE (comportamiento actual del visor, rojo por comportamiento): la
 * condicion de liberacion del ancla del restore tal y como esta hoy en
 * AndroidxWebGpuContinuousViewer - ancla centrada + superficie con ancho real, SIN
 * exigir el aspecto real del ancla. NUNCA se mergea.
 */
object ContinuousRestorePolicy {

    fun shouldReleaseAnchor(
        anchorOnScreen: Boolean,
        surfaceWidthPx: Int,
        anchorAspectKnown: Boolean,
    ): Boolean = anchorOnScreen && surfaceWidthPx > 1
}
