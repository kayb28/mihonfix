package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

/**
 * EVIDENCE r2b-red — SERIE ROJA (no merge): [ContinuousLoadOrderPolicy] EN FORMA BASELINE,
 * es decir el orden de cola PRE-FIX (`HttpPageLoader.loadByRollingChunked` inline, base
 * `54b3c80ff`): down-first PARCIAL con la página de arriba intercalada en segundo lugar —
 * `[ref, ref−1, ref+1, ref+2…última, ref−2…0]`.
 *
 * Los tests de la rama del fix (`ContinuousLoadOrderPolicyTest`) se corren contra ESTA
 * forma para demostrar el rojo: fallan los que esperan el contrato estricto del visor
 * antiguo (down-first: las de arriba después de TODAS las de abajo).
 */
object ContinuousLoadOrderPolicy {

    fun <T> loadQueue(pages: List<T>, refIndex: Int): List<T> {
        if (pages.isEmpty()) return emptyList()
        return buildList {
            pages.getOrNull(refIndex)?.let(::add)
            pages.getOrNull(refIndex - 1)?.let(::add)
            pages.getOrNull(refIndex + 1)?.let(::add)
            if (refIndex in 0..pages.lastIndex - 2) {
                addAll(pages.subList(refIndex + 2, pages.size))
            }
            if (refIndex > 1) {
                addAll(pages.subList(0, refIndex - 1).reversed())
            }
        }
    }
}
