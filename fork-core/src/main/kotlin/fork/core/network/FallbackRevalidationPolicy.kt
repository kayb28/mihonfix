package fork.core.network

/**
 * P1 (auditoría Situs, hallazgo 1): the decision to attempt the WebView fallback is taken
 * BEFORE the per-host lock, so a burst against a downed host queues N attempts that each
 * pay their full run in series — the first failure starts the host cooldown inside the
 * lock, but the already-queued attempts never hear about it. This pure policy is the
 * revalidation the engine runs once it holds the lock, right before executing: the
 * preference and the cooldown are consulted again, and an attempt whose host cooled down
 * while it waited is turned away (the caller surfaces its original response untouched).
 * A previous SUCCESS does not turn the queued attempt away: it belongs to another URL,
 * and same host is not same content. The queue wait itself is bounded by the call's
 * remaining budget; an exhausted budget also turns the attempt away, with no new error
 * invented for the caller.
 */
object FallbackRevalidationPolicy {

    enum class Decision {
        /** Run the fallback now. */
        EXECUTE,

        /** The user turned the fallback off while this attempt waited. */
        SKIP_DISABLED,

        /** A previous attempt failed during the wait and the host is cooling down. */
        SKIP_COOLDOWN,

        /** The call's remaining budget ran out while waiting for the per-host lock. */
        SKIP_DEADLINE,
    }

    /**
     * @param enabled the fallback preference, re-read inside the lock.
     * @param coolingDown whether the host is in cooldown right now, re-read inside the lock.
     * @param remainingBudgetMs the call's remaining budget in ms, or null when the call
     * carries no deadline (the wait is then unbounded, as before).
     */
    fun decide(
        enabled: Boolean,
        coolingDown: Boolean,
        remainingBudgetMs: Long?,
    ): Decision = when {
        !enabled -> Decision.SKIP_DISABLED
        coolingDown -> Decision.SKIP_COOLDOWN
        remainingBudgetMs != null && remainingBudgetMs <= 0 -> Decision.SKIP_DEADLINE
        else -> Decision.EXECUTE
    }
}
