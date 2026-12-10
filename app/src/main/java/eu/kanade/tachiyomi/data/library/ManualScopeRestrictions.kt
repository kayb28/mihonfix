package eu.kanade.tachiyomi.data.library

/**
 * P4 (ORDEN COMPLEMENTARIA §1, Prioridad 4 «Actualizar según filtros» — checklist §2 V10:
 * «'Actualizar según filtros' FUNCIONAL por cada filtro; contador 'X de Y' COMPLETO hasta
 * el último ítem; pacing intacto»): whether the auto-update restrictions apply to a pass.
 *
 * The bug [V ancla]: `LibraryUpdateWorker.addMangaToQueue` applied the auto-update
 * restrictions (`LibraryPreferences.autoUpdateMangaRestrictions` — which DEFAULT to ALL
 * FOUR ON: MANGA_HAS_UNREAD + MANGA_NON_COMPLETED + MANGA_NON_READ +
 * MANGA_OUTSIDE_RELEASE_PERIOD, `domain/.../LibraryPreferences.kt`) to EVERY queue —
 * including the explicit filter scope of «Actualizar según filtros» (T-D, PROMPT 12) —
 * so several screen filters were NOT functional at all:
 * - the «Completados» filter yielded an EMPTY queue (NON_COMPLETED drops every completed
 *   title — which is the whole point of the filter);
 * - the «No leídos» filter too (HAS_UNREAD drops every title with unread chapters);
 * - an update-error retry on a completed title fell through OUTSIDE_RELEASE_PERIOD/
 *   NON_COMPLETED alike;
 * and the «X de Y» count covered a queue SMALLER than the picked scope (Y = the restricted
 * queue, not the filter's count shown in the snackbar).
 *
 * The fix: the explicit filter scope is the USER'S OWN pick — it runs WITHOUT the
 * auto-update restrictions, so every filter is functional and the count covers the WHOLE
 * picked scope. The global (auto + manual), category and source passes keep the
 * restrictions BIT FOR BIT — there the restrictions are the network-saving behavior they
 * were designed for.
 *
 * Camino 2 (the automatic pass respects the saved library view filters) is NOT an
 * explicit scope: the worker recomputes it from saved UI state, so the restrictions
 * still apply ON TOP of it — only the manual «Actualizar según filtros» pick runs
 * without them.
 */
object ManualScopeRestrictions {

    /**
     * Whether the auto-update restrictions apply to this pass: `false` only for the
     * explicit filter scope («Actualizar según filtros») — the user's own pick.
     */
    fun applies(hasExplicitScope: Boolean): Boolean = !hasExplicitScope
}
