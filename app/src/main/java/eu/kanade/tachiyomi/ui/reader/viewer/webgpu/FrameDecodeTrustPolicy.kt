package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

/**
 * EVIDENCE s1-red — SERIE ROJA (no merge): [FrameDecodeTrustPolicy] EN FORMA BASELINE, es
 * decir el comportamiento PRE-FIX del EXPERIMENTAL (`AndroidxWebGpuBaseViewer`, base
 * `54b3c80ff`): el frame del decoder se acepta TAL CUAL, sin contrastarlo con la cabecera
 * — un frame degradado (p.ej. 800×1777 por un 800×49740) se colocaba como si fuera la
 * página entera (la firma del Fallo F: la tira completa encajada en la ventana).
 *
 * Los tests de la rama del fix (`FrameDecodeTrustPolicyTest`) se corren contra ESTA forma
 * para demostrar el rojo: fallan los que exigen desconfiar del frame degradado y
 * re-decodificar proporcionalmente.
 */
object FrameDecodeTrustPolicy {

    fun frameMatchesHeader(
        headerWidth: Int,
        headerHeight: Int,
        frameWidth: Int,
        frameHeight: Int,
    ): Boolean = true

    data class Size(val width: Int, val height: Int)

    fun expectedSampledSize(headerWidth: Int, headerHeight: Int, sample: Int): Size? = null

    fun nextSample(current: Int): Int? = null
}
