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
     * P4 (ORDEN COMPLEMENTARIA §1, Prioridad 4 «Actualizar según filtros» — checklist §2
     * V10: «contador 'X de Y' COMPLETO hasta el último ítem»): the VISIBLE count while the
     * calm pass re-runs transient failures. [V ancla] the calm pass shared the main pass's
     * counter and total (`LibraryUpdateWorker.updateChapterList` → `withUpdateNotification(…,
     * progressCount, …)` with the main queue's size), so once the main pass reached its last
     * title the label clamped at «Y de Y» and FROZE there while the calm pass still worked —
     * the user reads it as «the counter never completes to the last item». The fix: with
     * retries queued, the calm pass shows its OWN «X de C» (C = its retry queue); with no
     * retries, the main pass's pair stays exactly as today.
     */
    fun calmPhaseCount(mainCurrent: Int, mainTotal: Int, calmCurrent: Int, calmTotal: Int): Count {
        if (calmTotal > 0) {
            return Count(
                shown = true,
                current = calmCurrent.coerceIn(0, calmTotal),
                total = calmTotal,
            )
        }
        if (mainTotal <= 0) return Count(shown = false, current = 0, total = 0)
        return Count(
            shown = true,
            current = mainCurrent.coerceIn(0, mainTotal),
            total = mainTotal,
        )
    }

    /**
     * P4: whether a progress notification carrying [next] must actually be posted.
     *
     * The decision is keyed on the PAIR, not only on the clock:
     * - [next] carries no count (total <= 0) — never posted; there is nothing to render and
     *   re-posting a textless notification in a loop is what made the counter flaky.
     * - [next] is the same pair already shown ([last]) — not re-posted.
     * - [next] completes its phase (current >= total) — always posted, so the finished
     *   state is never swallowed.
     * - otherwise the usual time throttle applies: posting faster than [intervalMs]
     *   since [lastPublishMs] would not render anyway.
     */
    fun shouldPublishCount(last: Count?, next: Count, nowMs: Long, lastPublishMs: Long, intervalMs: Long): Boolean {
        if (!next.shown) return false
        if (last != null && last.current == next.current && last.total == next.total) return false
        if (next.current >= next.total) return true
        return nowMs - lastPublishMs >= intervalMs
    }
}
