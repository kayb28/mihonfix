package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

/**
 * EVIDENCE s1-red — SERIE ROJA (no merge): [ImageHeaderDimensionsPolicy] EN FORMA BASELINE,
 * es decir el comportamiento PRE-FIX del EXPERIMENTAL (`AndroidxWebGpuBaseViewer`, base
 * `54b3c80ff`): NO existía parse de cabecera independiente — el visor no conocía las
 * dimensiones reales del archivo, solo lo que el decoder informaba.
 *
 * Los tests de la rama del fix (`ImageHeaderDimensionsPolicyTest`, sobre los BYTES REALES
 * de la clase de la repro) se corren contra ESTA forma para demostrar el rojo. Misma forma
 * que `evidence/r1r2-red` / `evidence/r2b-red`.
 */
object ImageHeaderDimensionsPolicy {

    data class Dimensions(val width: Int, val height: Int)

    fun parse(bytes: ByteArray, length: Int = bytes.size): Dimensions? = null
}
