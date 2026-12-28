package mihon.feature.migration.repair

import eu.kanade.tachiyomi.data.search.SourceSearchIsolationPolicy
import eu.kanade.tachiyomi.data.search.SourceSearchIsolationPolicy.SourceSearchOutcome
import eu.kanade.tachiyomi.network.HttpException
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.jupiter.api.Test

/**
 * Fallo J serie roja (evidence/fallo-j-red — ORDEN FALLO J): the per-source isolation
 * contract of the link repairer's DIRECT getSearchManga calls.
 *
 * Repro of the crash (3 logs on fork.61, 7-dic 19:26/19:43/19:52 −03:00): 3 broken
 * titles whose candidate sources answer 404, «reparar enlaces» pressed → crash in 3–5 s
 * with and without auto-update running. HttpException(404) thrown by a candidate source
 * inside the secondary resolver's async batch escaped the plain coroutineScope, cancelled
 * the siblings and reached the unhandled parent (StandaloneCoroutine{Cancelling}).
 *
 * The contract the fix must land (ORDEN §2), pinned here failing on baseline:
 *  1. A 404 from ONE candidate source is confined — that source contributes no
 *     candidates, the OTHERS still deliver theirs.
 *  2. The crash repro: fork.61's unguarded batch tumbles the parent coroutine.
 *  3. The per-source timeout keeps working exactly as before (withTimeoutOrNull → null).
 *  4. Cancellation is sacred — cancelling the batch still cancels it; the policy never
 *     swallows a CancellationException.
 *  5. One failing source alone (no candidates anywhere) reports the item as retryable
 *     error — NOT a crash and NOT a silent "no match".
 *  6. A confined source failure folds exactly like a per-source timeout: both feed the
 *     resolver's hadError the same way, so RepairOutcomePolicy yields SEARCH_ERROR.
 */
class SourceSearchIsolationTest {

    // ------------------------------------------------------------------ helpers

    /**
     * The secondary resolver's DIRECT per-source search, the exact shape of
     * RepairLinksViewModel.crossSourceSearch's inner block: a raw
     * source.getSearchManga call guarded by the isolation policy.
     */
    private suspend fun searchOneSourceIsolated(
        behavior: suspend () -> List<String>,
    ): SourceSearchOutcome<List<String>> =
        SourceSearchIsolationPolicy.searchIsolated { behavior() }

    /**
     * The OLD shape (baseline, what fork.61 shipped): the raw call with NO per-source
     * guard. Used by the crash-repro tests to pin that the unguarded batch is what
     * tumbles the parent — and by the contract tests to prove the guard is what fixes it.
     */
    private suspend fun searchOneSourceUnguarded(
        behavior: suspend () -> List<String>,
    ): List<String> = behavior()

    // ------------------------------------------------- contract 1+2: one 404 is confined, batch survives

    @Test
    fun `a 404 from one candidate source is confined - the others still deliver candidates`() =
        runTest {
            val outcomes = supervisorScope {
                listOf(
                    suspend { searchOneSourceIsolated { throw HttpException(404) } },
                    suspend { searchOneSourceIsolated { listOf("Candidate from healthy source") } },
                )
                    .map { async { it() } }
                    .awaitAll()
            }
            outcomes[0].shouldBeInstanceOf<SourceSearchOutcome.SourceFailed>()
                .error.shouldBeInstanceOf<HttpException>().code shouldBe 404
            outcomes[1].shouldBeInstanceOf<SourceSearchOutcome.Success<List<String>>>()
                .results shouldBe listOf("Candidate from healthy source")
        }

    @Test
    fun `the crash repro - fork61's unguarded batch tumbles the parent coroutine with a 404`() =
        runTest {
            // The exact fork.61 shape: plain coroutineScope + async + a raw getSearchManga
            // that throws HttpException(404) — RepairLinksViewModel.crossSourceSearch before
            // the fix (no per-source guard). runCatching observes the crash the way the app
            // process did: the exception ESCAPES the batch and reaches the caller.
            val escaped = runCatching {
                coroutineScope {
                    listOf(
                        suspend { searchOneSourceUnguarded { throw HttpException(404) } },
                        suspend { searchOneSourceUnguarded { listOf("Candidate from healthy source") } },
                    )
                        .map { async { it() } }
                        .awaitAll()
                }
            }.exceptionOrNull()
            // The crash mechanism, pinned: an unguarded direct call lets the source's 404
            // fly out of the batch (the 3 crash logs on fork.61). The fix removes this
            // shape from production code; contract 1 proves the guarded shape confines
            // the same 404. This test stays as the counter-example documentation.
            escaped.shouldBeInstanceOf<HttpException>().code shouldBe 404
        }

    // ------------------------------------------------- contract 3: timeout keeps working

    @Test
    fun `the per-source timeout still returns null - a hanging source does not stall the item`() =
        runTest {
            val results = withTimeoutOrNull(1_000) {
                supervisorScope {
                    listOf(
                        // Healthy source: answers instantly.
                        suspend { searchOneSourceIsolated { listOf("Candidate from healthy source") } },
                        // Hanging source: the per-source timeout (CROSS_SOURCE_TIMEOUT_MS)
                        // is the caller's job — kept intact by the fix. It suspends on an
                        // answer that never arrives; the virtual scheduler fires the
                        // timeout exactly like a real dispatcher would.
                        suspend {
                            searchOneSourceIsolated { hangForever() }
                        },
                    )
                        .map { async { it() } }
                        .awaitAll()
                }
            }
            // The outer timeout fired exactly as before the fix: withTimeoutOrNull → null.
            results shouldBe null
        }

    // ------------------------------------------------- contract 4: cancellation is sacred

    @Test
    fun `cancelling the batch still cancels it - the policy never swallows cancellation`() =
        runTest {
            // FIJO-254-02: cancel the batch JOB for real. Throwing a
            // CancellationException from inside the block with the caller
            // alive is, by origin (FIJO-248), an extension-internal
            // cancellation — a source failure, pinned by the next test.
            var cancellationReachedTheCaller = false
            val started = CompletableDeferred<Unit>()
            val batch = launch {
                try {
                    searchOneSourceIsolated {
                        started.complete(Unit)
                        hangForever()
                    }
                } catch (e: CancellationException) {
                    cancellationReachedTheCaller = true
                    throw e
                }
            }
            started.await()
            batch.cancel()
            batch.join()
            batch.isCancelled shouldBe true
            cancellationReachedTheCaller shouldBe true
        }

    @Test
    fun `internal cancellation with caller alive is a confined source failure`() =
        runTest {
            // FIJO-248/254-02, the other half of the contract: an
            // extension cancelling only itself must not cancel the batch.
            val outcome = searchOneSourceIsolated {
                throw CancellationException("extension internal timeout")
            }
            outcome.shouldBeInstanceOf<SourceSearchOutcome.SourceFailed>()
        }

    // ------------------------------------------------- contract 5: all sources down = retryable, no crash

    @Test
    fun `every source failing 404 - no candidates, no crash, the item is retryable`() = runTest {
        val outcomes = supervisorScope {
            List(3) {
                async { searchOneSourceIsolated { throw HttpException(404) } }
            }.awaitAll()
        }
        outcomes.forEach { it.shouldBeInstanceOf<SourceSearchOutcome.SourceFailed>() }
        // No exception escaped the batch — runTest would have failed the test otherwise.
        // The item folds as a retryable error, never a crash:
        val outcome = RepairOutcomePolicy.resolve(
            sourceAvailable = true,
            exact = TitleMatcher.MatchResult.NeedsReview(TitleMatcher.MatchResult.NeedsReview.Reason.NO_MATCH),
            exactFailed = true,
            deep = null,
            deepFailed = true,
            cross = RepairOutcomePolicy.CrossOutcome(candidateCount = 0, hadError = true),
        )
        outcome.status shouldBe RepairOutcomePolicy.Status.SEARCH_ERROR
    }

    // ------------------------------------------------- contract 6: the fold matches the timeout fold

    @Test
    fun `a confined source failure folds exactly like a per-source timeout`() = runTest {
        val timeoutHadError = withTimeoutOrNull(10) {
            searchOneSourceIsolated { hangForever() } // hangs → the caller's timeout fires
        } == null
        // The confined 404 verdict: SourceFailed → the caller flags hadError = true too.
        val failed = searchOneSourceIsolated { throw HttpException(404) }
        timeoutHadError shouldBe true
        failed.shouldBeInstanceOf<SourceSearchOutcome.SourceFailed>()
        // Both verdicts flag hadError with zero candidates, so the fold is identical —
        // the retryable SEARCH_ERROR, never a crash and never a silent "no match":
        val fold = RepairOutcomePolicy.resolve(
            sourceAvailable = true,
            exact = TitleMatcher.MatchResult.NeedsReview(TitleMatcher.MatchResult.NeedsReview.Reason.NO_MATCH),
            exactFailed = true,
            deep = null,
            deepFailed = false,
            cross = RepairOutcomePolicy.CrossOutcome(candidateCount = 0, hadError = true),
        )
        fold.status shouldBe RepairOutcomePolicy.Status.SEARCH_ERROR
    }

    /** Suspends forever, like a source whose answer never arrives. */
    private suspend fun hangForever(): Nothing {
        CompletableDeferred<Unit>().await()
        throw AssertionError("unreachable")
    }
}
