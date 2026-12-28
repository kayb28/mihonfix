package eu.kanade.tachiyomi.data.search

import fork.core.search.SearchFailureBoundary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext

/**
 * Pure isolation layer for DIRECT per-source getSearchManga calls (Fallo J, ORDEN FALLO J
 * §2 — crash del reparador por 404 de fuente candidata).
 *
 * The link repairer's secondary resolver and the migration engine call
 * `source.getSearchManga` DIRECTLY — outside the P6 search paging source — so a candidate
 * source answering 404 (page moved, extension stale, site restructured) throws
 * [eu.kanade.tachiyomi.network.HttpException] straight into the calling coroutine. Inside
 * an `async` child of a plain `coroutineScope`, that exception cancels every sibling and
 * propagates to the parent coroutine, which has no handler — the app crashes (3 crash
 * logs on fork.61, 7-dic 19:26/19:43/19:52 −03:00).
 *
 * This is the per-source guard the order demands: one failing source means "THIS source
 * contributes no candidates" — [SourceSearchOutcome.SourceFailed] — the caller logs it
 * and the batch moves on to the other sources. A source failure NEVER propagates out of
 * the batch. The CALLER's [CancellationException] always keeps flowing: the caller's
 * `withTimeoutOrNull` turns its own timeout into null (§2 «mantener withTimeoutOrNull,
 * eso sí lo cubre»), and a cancelled batch stays cancelled — cancellation is the CALLER's
 * decision, source failures are confined.
 *
 * Lives in :app (not fork-core) because the guard IS a coroutine-boundary decision — it
 * rethrows CancellationException — and :app is where the direct callers and their
 * coroutine batches live; same home as SearchRelevancePolicy's tests. Pinned by the
 * SourceSearchIsolationTest contract (serie roja evidence/fallo-j-red, run 47946075763).
 */
object SourceSearchIsolationPolicy {

    /** What a per-source direct search produced after isolation was applied. */
    sealed interface SourceSearchOutcome<out T> {
        /** The source answered; here are its candidate results. */
        data class Success<T>(val results: T) : SourceSearchOutcome<T>

        /**
         * THIS source failed (404/5xx/parse error/…) — it contributes no candidates, the
         * batch continues with the other sources. [error] is carried for logging only;
         * it never propagates.
         */
        data class SourceFailed(val error: Throwable) : SourceSearchOutcome<Nothing>
    }

    /**
     * Runs one DIRECT `getSearchManga` call under the per-source guard.
     *
     * Contract (ORDEN FALLO J §2):
     *  - A source failure is confined: [SourceSearchOutcome.SourceFailed], never a throw.
     *  - The caller's [CancellationException] ALWAYS propagates — cancelling the batch is
     *    the caller's decision, not a source failure. A [CancellationException] raised
     *    INSIDE the block while the caller lives is a source failure (FIJO-248, by
     *    origin). The per-source timeout the caller already applies
     *    with `withTimeoutOrNull` therefore stays intact: on timeout it returns null, and
     *    the caller counts the source as unavailable — the timeout path is NOT duplicated
     *    here (§2: «mantener withTimeoutOrNull para timeout — eso sí lo cubre»).
     */
    suspend fun <T> searchIsolated(block: suspend () -> T): SourceSearchOutcome<T> {
        // FIJO-248: distinguish cancellation BY ORIGIN. The block runs
        // under a child job of the caller's: if the CALLER's job is
        // cancelled, that cancellation propagates; a CancellationException
        // raised inside the block while the caller's job lives (an
        // extension's internal timeout/scope) is a source failure.
        // A-10: every remaining throwable goes through the single
        // boundary — grave VM errors propagate, recoverable source
        // failures (linkage included) are confined.
        val callerJob = currentCoroutineContext()[Job]
        val childJob = Job(callerJob)
        return try {
            SourceSearchOutcome.Success(withContext(childJob) { block() })
        } catch (e: CancellationException) {
            if (callerJob?.isCancelled == true) throw e
            SourceSearchOutcome.SourceFailed(e)
        } catch (e: Throwable) {
            if (SearchFailureBoundary.shouldRethrow(e)) throw e
            SourceSearchOutcome.SourceFailed(e)
        } finally {
            // FIJO-254: the child job must complete with the block —
            // left active it hangs any parent waiting on its children
            // (TestScope found it active after 1m in CI).
            childJob.complete()
        }
    }
}
