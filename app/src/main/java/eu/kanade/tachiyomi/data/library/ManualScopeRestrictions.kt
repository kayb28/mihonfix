package eu.kanade.tachiyomi.data.library

/**
 * P4 serie roja (evidence/p4-filtros-red — ORDEN COMPLEMENTARIA §1, Prioridad 4 «Actualizar
 * según filtros» funcional por cada filtro): SKELETON with fork.55's conduct while the fix
 * lands. [V ancla] the auto-update restrictions DEFAULT to ALL FOUR ON
 * (LibraryPreferences.autoUpdateMangaRestrictions: MANGA_HAS_UNREAD + MANGA_NON_COMPLETED +
 * MANGA_NON_READ + MANGA_OUTSIDE_RELEASE_PERIOD, `domain/.../LibraryPreferences.kt`) and
 * `LibraryUpdateWorker.addMangaToQueue` applies them to EVERY queue — INCLUDING the explicit
 * filter scope of «Actualizar según filtros» (T-D, PROMPT 12) — so several screen filters are
 * NOT functional: the «Completados» filter yields an EMPTY queue (NON_COMPLETED drops every
 * completed title), the «No leídos» filter too (HAS_UNREAD drops every title with unread
 * chapters), and an update-error retry on a completed title falls through as well. The fix's
 * contract (rama hermana fix/p4-filtros-funcionales): the user's OWN explicit scope runs
 * WITHOUT the auto-update restrictions — every filter functional; the global (auto + manual),
 * category and source passes keep them bit for bit. This skeleton answers `true` for every
 * pass (today's conduct) so the explicit-scope contract tests land RED by behavior.
 */
object ManualScopeRestrictions {

    /**
     * Whether the auto-update restrictions apply to this pass: the explicit filter scope
     * («Actualizar según filtros») is the USER'S OWN pick — never restricted.
     */
    fun applies(hasExplicitScope: Boolean): Boolean = true
}
