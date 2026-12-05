package eu.kanade.tachiyomi.data.library

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * P4 serie roja (evidence/p4-filtros-red — ORDEN COMPLEMENTARIA §1, Prioridad 4 «Actualizar
 * según filtros» funcional por cada filtro): the restrictions contract.
 *
 * [V ancla] the auto-update restrictions default to ALL FOUR ON (LibraryPreferences
 * .autoUpdateMangaRestrictions) and `LibraryUpdateWorker.addMangaToQueue` applies them to
 * every queue — including the explicit filter scope — so «Completados» and «No leídos»
 * yield EMPTY queues today. P4's contract: the user's OWN explicit scope runs WITHOUT the
 * auto-update restrictions (every screen filter functional, the «X de Y» count covers the
 * WHOLE picked scope); the global (auto + manual), category and source passes keep them
 * bit for bit.
 */
class ManualScopeRestrictionsTest {

    @Test
    fun `P4 the explicit filter scope runs WITHOUT the auto-update restrictions`() {
        ManualScopeRestrictions.applies(hasExplicitScope = true) shouldBe false
    }

    @Test
    fun `P4 the global category and source passes KEEP the restrictions bit for bit`() {
        ManualScopeRestrictions.applies(hasExplicitScope = false) shouldBe true
    }
}
