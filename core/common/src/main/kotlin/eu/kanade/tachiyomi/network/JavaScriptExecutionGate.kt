package eu.kanade.tachiyomi.network

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Execution bounds for the third-party JavaScript evaluated through [JavaScriptEngine].
 *
 * The packaged QuickJS binding (`app.cash.quickjs.QuickJs`, the zhanghai fork pinned
 * by commit in `gradle/libs.versions.toml`) exposes no interrupt handler, no memory
 * limit and no runtime options: its whole API is create / evaluate / set / get /
 * compile / execute / close (read from the sources jar of the pinned artifact,
 * cross-checked with `javap` on its classes.jar and the JNI exports of its
 * `libquickjs.so`). A native `evaluate()` call therefore cannot be interrupted or
 * memory-capped from Kotlin. What this gate bounds instead is the blast radius of
 * a hung or slow script:
 *
 * - Concurrency: at most [MAX_CONCURRENT_EVALUATIONS] evaluations run at once
 *   (semaphore). An evaluation stuck in native code holds its permit until the
 *   call actually returns, so timed-out evaluations never multiply past the cap.
 * - Caller deadline: the caller waits at most [EVALUATION_TIMEOUT_MILLIS]
 *   (queueing on the semaphore included) and then fails with
 *   [JavaScriptEvaluationTimeoutException]. The deadline frees the caller; it
 *   does NOT kill the script, which keeps running on the engine's dedicated
 *   dispatcher until it returns and closes its context.
 * - Isolation: evaluations run on the scope handed to this gate (the engine's
 *   own bounded dispatcher), never on the shared `Dispatchers.Default` pool.
 *
 * Caller cancellation is never swallowed: if the calling coroutine is cancelled
 * while waiting, the queued or running evaluation is cancelled on our side too
 * (a running native call only observes that once it returns) and the original
 * [CancellationException] propagates untouched.
 */
internal class JavaScriptExecutionGate(
    private val scope: CoroutineScope,
    private val timeoutMillis: Long = EVALUATION_TIMEOUT_MILLIS,
    maxConcurrent: Int = MAX_CONCURRENT_EVALUATIONS,
) {

    private val permits = Semaphore(permits = maxConcurrent)

    suspend fun <T> execute(block: suspend () -> T): T {
        val evaluation = scope.async {
            permits.withPermit { block() }
        }
        val deadline = scope.async { delay(timeoutMillis) }
        try {
            return select {
                evaluation.onAwait { it }
                deadline.onAwait {
                    evaluation.cancel()
                    throw JavaScriptEvaluationTimeoutException(timeoutMillis)
                }
            }
        } catch (e: CancellationException) {
            evaluation.cancel()
            throw e
        } finally {
            deadline.cancel()
        }
    }

    companion object {
        /** Max simultaneous native evaluations; each one pins a dedicated thread. */
        const val MAX_CONCURRENT_EVALUATIONS = 2

        /** Caller-side deadline for one evaluation, queueing included. */
        const val EVALUATION_TIMEOUT_MILLIS = 30_000L
    }
}

/**
 * The caller of [JavaScriptEngine.evaluate] waited longer than the evaluation
 * deadline and was released with this error. The native evaluation itself is
 * NOT interrupted (the packaged QuickJS API offers no interrupt handler): it
 * keeps running on the engine's dispatcher until it returns, still holding
 * its concurrency permit, and closes its context when it finishes.
 */
class JavaScriptEvaluationTimeoutException(
    timeoutMillis: Long,
) : Exception(
    "JavaScript evaluation did not finish within $timeoutMillis ms; the native " +
        "call cannot be interrupted, so the caller was released and the evaluation " +
        "was abandoned (it still occupies its concurrency permit until it returns)",
)
