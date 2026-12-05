package eu.kanade.tachiyomi.data.library

import fork.core.library.LibraryUpdateProgressPolicy
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * P4 serie roja (evidence/p4-filtros-red — ORDEN COMPLEMENTARIA §1, Prioridad 4 «Actualizar
 * según filtros», checklist §2 V10: «contador 'X de Y' COMPLETO hasta el último ítem»).
 *
 * [V ancla] the calm pass (transient-failure second pass) shares the main pass's counter
 * today (`LibraryUpdateWorker.updateChapterList` → `withUpdateNotification(…,
 * progressCount, …)` with the main queue's size as total), so once the main pass reaches its
 * last title the label clamps at «Y de Y» and FREEZES there while the calm pass still
 * works. P4's contract: with retries queued, the calm pass shows its OWN «X de C»
 * (C = its retry queue); with no retries, the main pair stays exactly as today.
 *
 * Test lives in :app (not beside the fork-core policy) so BOTH P4 contract tests fall in
 * the SAME :app:test run — Gradle's fail-fast stopped at :fork-core:test in the first red
 * run (47536059206, 1 of 2 acredited) and never reached :app; documented in the REGISTRO.
 */
class CalmPhaseCountPolicyTest {

    @Test
    fun `P4 the calm pass with retries shows its OWN count X de C`() {
        val count = LibraryUpdateProgressPolicy.calmPhaseCount(
            mainCurrent = 140,
            mainTotal = 140,
            calmCurrent = 3,
            calmTotal = 12,
        )
        count.shown shouldBe true
        count.current shouldBe 3
        count.total shouldBe 12
    }

    @Test
    fun `P4 with no retries the main count stays exactly as today`() {
        val count = LibraryUpdateProgressPolicy.calmPhaseCount(
            mainCurrent = 50,
            mainTotal = 140,
            calmCurrent = 0,
            calmTotal = 0,
        )
        count.shown shouldBe true
        count.current shouldBe 50
        count.total shouldBe 140
    }

    @Test
    fun `P4 no count when neither pass has work`() {
        LibraryUpdateProgressPolicy.calmPhaseCount(
            mainCurrent = 0,
            mainTotal = 0,
            calmCurrent = 0,
            calmTotal = 0,
        ).shown shouldBe false
    }
}
