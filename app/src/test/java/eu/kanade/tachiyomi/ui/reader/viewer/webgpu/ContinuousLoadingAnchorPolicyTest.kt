package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/**
 * Tests por comportamiento de ContinuousLoadingAnchorPolicy (R2b FIX A, orden 2026-12-02
 * + enmienda v2). El escenario del reporte: reentrada de app (aspects vacíos → todas
 * placeholder), la página restaurada abre bien, el PRIMER DESLIZ suelta el ancla de
 * restauración, y las texturas de las páginas de ARRIBA siguen llegando (placeholder 0.7 →
 * aspecto real 60+ de una tira): cada relayout debe conservar la página bajo el centro del
 * viewport con su fracción intra-página — sin salto a las primeras páginas.
 */
class ContinuousLoadingAnchorPolicyTest {

    /** Offsets apilados de las alturas dadas: 0, h0, h0+h1, … */
    private fun offsetsOf(heights: List<Float>): List<Float> {
        var y = 0f
        return heights.map { h ->
            val top = y
            y += h
            top
        }
    }

    @Test
    fun `el crecimiento en cadena de las de arriba no mueve la página leída`() {
        val oldH = List(10) { 100f }
        val oldO = offsetsOf(oldH)
        // Las páginas 0–4 crecen de 100 a 1000 px (tiras reales): 4500 px de crecimiento ENCIMA.
        val newH = List(10) { if (it < 5) 1000f else 100f }
        val newO = offsetsOf(newH)

        // Centro del viewport en la mitad de la página 5 (offset 500 + 50) con viewport 600.
        val reanchored = ContinuousLoadingAnchorPolicy.reanchorScroll(
            oldOffsets = oldO,
            oldHeights = oldH,
            newOffsets = newO,
            newHeights = newH,
            scrollPos = 550f - 300f,
            viewportHeight = 600f,
            placeholdersPending = true,
        )!!
        // La página bajo el centro sigue siendo la 5 al 50 %: nuevo centro 5000 + 50 = 5050.
        assertEquals(5050f - 300f, reanchored, 0.01f)
    }

    @Test
    fun `la propia página del centro crece y conserva su fracción intra-página`() {
        val oldH = List(10) { 100f }
        val oldO = offsetsOf(oldH)
        val newH = List(10) { if (it == 5) 1000f else 100f }
        val newO = offsetsOf(newH)

        val reanchored = ContinuousLoadingAnchorPolicy.reanchorScroll(
            oldOffsets = oldO,
            oldHeights = oldH,
            newOffsets = newO,
            newHeights = newH,
            scrollPos = 550f - 300f,
            viewportHeight = 600f,
            placeholdersPending = true,
        )!!
        // Página 5 al 50 %, ahora de 1000 px: nuevo centro 500 + 500 = 1000.
        assertEquals(1000f - 300f, reanchored, 0.01f)
    }

    @Test
    fun `sin placeholders pendientes el scroll queda libre — comportamiento bit a bit`() {
        val h = List(10) { 100f }
        val o = offsetsOf(h)
        assertNull(
            ContinuousLoadingAnchorPolicy.reanchorScroll(
                oldOffsets = o,
                oldHeights = h,
                newOffsets = o,
                newHeights = h,
                scrollPos = 250f,
                viewportHeight = 600f,
                placeholdersPending = false,
            ),
        )
    }

    @Test
    fun `el primer relayout (layout viejo vacío) no ancla nada`() {
        val h = List(10) { 100f }
        assertNull(
            ContinuousLoadingAnchorPolicy.reanchorScroll(
                oldOffsets = emptyList(),
                oldHeights = emptyList(),
                newOffsets = offsetsOf(h),
                newHeights = h,
                scrollPos = 0f,
                viewportHeight = 600f,
                placeholdersPending = true,
            ),
        )
    }

    @Test
    fun `layouts de distinto tamaño (capítulo añadido) no anclan — esa ruta tiene su propio ajuste`() {
        val oldH = List(10) { 100f }
        val newH = List(12) { 100f }
        assertNull(
            ContinuousLoadingAnchorPolicy.reanchorScroll(
                oldOffsets = offsetsOf(oldH),
                oldHeights = oldH,
                newOffsets = offsetsOf(newH),
                newHeights = newH,
                scrollPos = 250f,
                viewportHeight = 600f,
                placeholdersPending = true,
            ),
        )
    }

    @Test
    fun `centro más allá del final del documento no ancla`() {
        val h = List(3) { 100f }
        val o = offsetsOf(h)
        assertNull(
            ContinuousLoadingAnchorPolicy.reanchorScroll(
                oldOffsets = o,
                oldHeights = h,
                newOffsets = o,
                newHeights = h,
                scrollPos = 500f,
                viewportHeight = 600f,
                placeholdersPending = true,
            ),
        )
    }
}
