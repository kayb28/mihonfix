package fork.core.repair

import kotlinx.coroutines.withTimeoutOrNull

/**
 * Per-pass deadline for the repair search (audit B, alto 3): the exact
 * and deep passes on the manga's own source ran with no timeout, so one
 * hung source stalled the whole repair run. The cross-source pass and
 * the chapter gate already cap each source with withTimeoutOrNull and
 * treat null as "unavailable"; this is that same pattern, extracted so
 * the cut is JVM-testable. Null means the pass exceeded its deadline
 * and must be marked incomplete/failed by the caller, never presented
 * as a clean no-match.
 */
object RepairPassDeadline {

    /** Same per-source budget the cross pass and chapter gate use. */
    const val PASS_TIMEOUT_MS = 20_000L

    suspend fun <T> run(
        timeoutMs: Long = PASS_TIMEOUT_MS,
        block: suspend () -> T,
    ): T? = withTimeoutOrNull(timeoutMs) { block() }
}
