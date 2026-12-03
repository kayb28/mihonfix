package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * Tests por comportamiento de ContinuousLoadOrderPolicy (R2b FIX B, orden 2026-12-02 +
 * enmienda v2): la cola de descarga prioriza desde la página guardada hacia abajo y las
 * de arriba DESPUÉS — el contrato del visor antiguo (la memoria del usuario).
 */
class ContinuousLoadOrderPolicyTest {

    @Test
    fun `down-first estricto desde la referencia — las de arriba van al final`() {
        val queue = ContinuousLoadOrderPolicy.loadQueue(List(60) { it }, refIndex = 30)
        // Primero la guardada, luego TODO hacia abajo hasta el final, y solo entonces arriba.
        assertEquals(listOf(30, 31, 32, 59), listOf(queue[0], queue[1], queue[2], queue[29]))
        assertEquals(29, queue[30])
        assertEquals(0, queue.last())
        assertEquals(60, queue.size)
        // Sin duplicados ni pérdidas: es la misma lista reordenada.
        assertEquals((0..59).toSet(), queue.toSet())
    }

    @Test
    fun `referencia 0 — todo hacia abajo, nada arriba`() {
        assertEquals(
            (0..59).toList(),
            ContinuousLoadOrderPolicy.loadQueue(List(60) { it }, refIndex = 0),
        )
    }

    @Test
    fun `referencia última — solo ella primera y el resto hacia arriba`() {
        assertEquals(
            listOf(59) + (58 downTo 0).toList(),
            ContinuousLoadOrderPolicy.loadQueue(List(60) { it }, refIndex = 59),
        )
    }

    @Test
    fun `una sola página — la referencia sola`() {
        assertEquals(listOf("p"), ContinuousLoadOrderPolicy.loadQueue(listOf("p"), refIndex = 0))
    }

    @Test
    fun `referencia fuera de rango se clampa — el caller pasa la página restaurada`() {
        assertEquals(
            listOf(59) + (58 downTo 0).toList(),
            ContinuousLoadOrderPolicy.loadQueue(List(60) { it }, refIndex = 99),
        )
    }
}
