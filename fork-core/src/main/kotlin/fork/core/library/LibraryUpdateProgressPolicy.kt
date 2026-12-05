package fork.core.library

/**
 * T-D (PROMPT 12): the library-update progress notification must show the count
 * («X de Y títulos» / «X títulos») in addition to the percentage, so the user can verify
 * the scope of the update.
 *
 * GREEN state (T-D): countLabel decides when and what count the notification shows.
 */
object LibraryUpdateProgressPolicy {

    /**
     * [shown] — whether the notification must display a count;
     * [current]/[total] — the numbers to render, with current clamped into 0..total.
     */
    data class Count(
        val shown: Boolean,
        val current: Int,
        val total: Int,
    )

    /** GREEN T-D: show «X de Y títulos» whenever there is work; current clamped into 0..total. */
    fun countLabel(current: Int, total: Int): Count {
        if (total <= 0) return Count(shown = false, current = 0, total = 0)
        return Count(
            shown = true,
            current = current.coerceIn(0, total),
            total = total,
        )
    }

    /**
     * P4 serie roja (evidence/p4-filtros-red — ORDEN COMPLEMENTARIA §1, Prioridad 4): the calm
     * pass's visible count. [V ancla] the calm pass (transient-failure second pass) currently
     * shares the main pass's counter and total (`LibraryUpdateWorker.updateChapterList` →
     * `withUpdateNotification(…, progressCount, …)` with the main queue's size), so once the
     * main pass reaches its last title the label clamps at «Y de Y» and FREEZES there while
     * the calm pass still works — the user reads it as «the counter never completes to the
     * last item» (checklist §2 V10). The fix's contract: with retries queued, the calm pass
     * shows its OWN «X de C» (C = its retry queue); with no retries, the main pass's pair
     * stays exactly as today. SKELETON with fork.55's conduct (always the main pair) so the
     * calm-own-counter contract test lands RED by behavior.
     */
    fun calmPhaseCount(mainCurrent: Int, mainTotal: Int, calmCurrent: Int, calmTotal: Int): Count {
        if (mainTotal <= 0) return Count(shown = false, current = 0, total = 0)
        return Count(
            shown = true,
            current = mainCurrent.coerceIn(0, mainTotal),
            total = mainTotal,
        )
    }
}
