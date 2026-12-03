package eu.kanade.tachiyomi.data.track

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Tests por comportamiento de TrackersRefreshPlanPolicy (portado de Yokai,
 * LibraryUpdateJob.kt:317/335/631-638 @ 843a59b20e, Apache-2.0; adaptado con
 * pacing y backoff anti-ráfaga por tracker).
 */
class TrackersRefreshPlanPolicyTest {

    private fun items(vararg ids: Pair<Long, Long>) =
        ids.map { TrackerRefreshItem(trackerId = it.first, mangaId = it.second) }

    @Test
    fun `sin items el plan es vacio`() {
        val policy = TrackersRefreshPlanPolicy()
        assertTrue(policy.plan(emptyList()).batches.isEmpty())
    }

    @Test
    fun `los items se agrupan por tracker en orden de id`() {
        val policy = TrackersRefreshPlanPolicy()
        val plan = policy.plan(items(20L to 1L, 10L to 2L, 20L to 3L))
        // 3 items: el tracker 10 (1 item) primero, luego los 2 del tracker 20.
        assertEquals(listOf(10L, 20L, 20L), plan.batches.flatMap { batch -> batch.items.map { it.trackerId } })
    }

    @Test
    fun `veinticinco items con lote de diez hacen tres lotes del mismo tracker`() {
        val policy = TrackersRefreshPlanPolicy(batchSize = 10)
        val plan = policy.plan(items(*(1L..25L).map { 5L to it }.toTypedArray()))
        assertEquals(3, plan.batches.size)
        assertEquals(10, plan.batches[0].items.size)
        assertEquals(10, plan.batches[1].items.size)
        assertEquals(5, plan.batches[2].items.size)
        assertTrue(plan.batches.all { it.trackerId == 5L })
    }

    @Test
    fun `la pausa va entre lotes del mismo tracker y el ultimo lote no lleva pausa`() {
        val policy = TrackersRefreshPlanPolicy(batchSize = 10, pauseBetweenBatchesMs = 1_500)
        val plan = policy.plan(items(*(1L..25L).map { 5L to it }.toTypedArray()))
        assertEquals(1_500, plan.batches[0].pauseAfterMs)
        assertEquals(1_500, plan.batches[1].pauseAfterMs)
        assertEquals(0, plan.batches[2].pauseAfterMs)
    }

    @Test
    fun `el ultimo lote de un tracker no pausa aunque el siguiente lote sea de otro tracker`() {
        val policy = TrackersRefreshPlanPolicy(batchSize = 1)
        val plan = policy.plan(items(1L to 1L, 1L to 2L, 2L to 3L))
        // Tracker 1 → dos lotes (el primero NO es el último: pausa; el segundo sí: 0);
        // tracker 2 → un lote final: 0. La pausa solo aplica ENTRE lotes del MISMO tracker.
        assertEquals(listOf(1_000L, 0L, 0L), plan.batches.map { it.pauseAfterMs })
        assertEquals(listOf(1L, 1L, 2L), plan.batches.map { it.trackerId })
    }

    @Test
    fun `lote de uno hace un lote por item con pausa entre todos menos el ultimo`() {
        val policy = TrackersRefreshPlanPolicy(batchSize = 1, pauseBetweenBatchesMs = 500)
        val plan = policy.plan(items(7L to 1L, 7L to 2L, 7L to 3L))
        assertEquals(3, plan.batches.size)
        assertEquals(listOf(500L, 500L, 0L), plan.batches.map { it.pauseAfterMs })
    }

    @Test
    fun `el orden de los items dentro del tracker se conserva`() {
        val policy = TrackersRefreshPlanPolicy(batchSize = 2)
        val plan = policy.plan(items(5L to 30L, 5L to 10L, 5L to 20L))
        assertEquals(listOf(30L, 10L, 20L), plan.batches.flatMap { it.items.map { it.mangaId } })
    }

    @Test
    fun `backoff exponencial por fallos consecutivos`() {
        val policy = TrackersRefreshPlanPolicy(backoffBaseMs = 2_000, backoffFactor = 2.0)
        assertEquals(2_000, policy.backoffMs(0))
        assertEquals(2_000, policy.backoffMs(-1))
        assertEquals(4_000, policy.backoffMs(1))
        assertEquals(8_000, policy.backoffMs(2))
        assertEquals(16_000, policy.backoffMs(3))
    }

    @Test
    fun `backoff con otro factor`() {
        val policy = TrackersRefreshPlanPolicy(backoffBaseMs = 1_000, backoffFactor = 3.0)
        assertEquals(3_000, policy.backoffMs(1))
        assertEquals(9_000, policy.backoffMs(2))
    }

    @Test
    fun `el tracker se agota al superar el presupuesto de reintentos`() {
        val policy = TrackersRefreshPlanPolicy(retryBudgetPerTracker = 2)
        assertTrue(!policy.isExhausted(0))
        assertTrue(!policy.isExhausted(1))
        assertTrue(!policy.isExhausted(2))
        assertTrue(policy.isExhausted(3))
    }

    @Test
    fun `parametros invalidos rechazan la construccion`() {
        assertThrows(IllegalArgumentException::class.java) { TrackersRefreshPlanPolicy(batchSize = 0) }
        assertThrows(IllegalArgumentException::class.java) { TrackersRefreshPlanPolicy(backoffFactor = 1.0) }
        assertThrows(IllegalArgumentException::class.java) { TrackersRefreshPlanPolicy(pauseBetweenBatchesMs = -1) }
        assertThrows(IllegalArgumentException::class.java) { TrackersRefreshPlanPolicy(retryBudgetPerTracker = -1) }
    }
}
