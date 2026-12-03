package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

/**
 * EVIDENCE r2b-red — SERIE ROJA (no merge): [ContinuousLoadingAnchorPolicy] EN FORMA
 * BASELINE, es decir el comportamiento PRE-FIX del visor (`AndroidxWebGpuContinuousViewer`,
 * base `54b3c80ff`): tras liberar el ancla de restauración (el gesto la cancela), el
 * relayout NO re-deriva nada — devuelve siempre null y el `scrollPos` queda huérfano
 * mientras las texturas de las páginas de arriba siguen llegando.
 *
 * Los tests de la rama del fix (`ContinuousLoadingAnchorPolicyTest`) se corren contra
 * ESTA forma para demostrar el rojo: fallan los que esperan que el punto leído no se
 * mueva. Misma forma que `evidence/r1r2-red`.
 */
object ContinuousLoadingAnchorPolicy {

    fun reanchorScroll(
        oldOffsets: List<Float>,
        oldHeights: List<Float>,
        newOffsets: List<Float>,
        newHeights: List<Float>,
        scrollPos: Float,
        viewportHeight: Float,
        placeholdersPending: Boolean,
    ): Float? = null
}
