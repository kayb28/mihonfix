package eu.kanade.tachiyomi.network

import android.content.Context
import app.cash.quickjs.QuickJs
import app.cash.quickjs.QuickJsException
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import java.util.concurrent.Executors

/**
 * Util for evaluating JavaScript in sources.
 *
 * Evaluations run under the bounds of [JavaScriptExecutionGate]: a dedicated
 * bounded dispatcher instead of the shared `Dispatchers.Default` pool, at most
 * [JavaScriptExecutionGate.MAX_CONCURRENT_EVALUATIONS] native evaluations at
 * once, and a caller-side deadline after which the caller fails with
 * [JavaScriptEvaluationTimeoutException]. The packaged QuickJS binding offers
 * no interrupt handler and no memory limit, so a script stuck in native code
 * cannot be stopped: it keeps its thread and its permit until it returns.
 */
@Suppress("UNUSED", "UNCHECKED_CAST")
@Inject
@SingleIn(AppScope::class)
class JavaScriptEngine(context: Context) {

    private val dispatcher = Executors.newFixedThreadPool(
        JavaScriptExecutionGate.MAX_CONCURRENT_EVALUATIONS,
    ) { runnable ->
        Thread(runnable, "JavaScriptEngine-eval").apply { isDaemon = true }
    }.asCoroutineDispatcher()

    private val gate = JavaScriptExecutionGate(
        scope = CoroutineScope(SupervisorJob() + dispatcher),
    )

    /**
     * Evaluate arbitrary JavaScript code and get the result as a primtive type
     * (e.g., String, Int).
     *
     * @since extensions-lib 1.4
     * @param script JavaScript to execute.
     * @return Result of JavaScript code as a primitive type.
     */
    suspend fun <T> evaluate(script: String): T = gate.execute {
        QuickJs.create().use { quickJs ->
            val result = quickJs.evaluate(script)
            try {
                result as T
            } catch (e: ClassCastException) {
                throw QuickJsException(
                    "JavaScript evaluation returned " +
                        "${result?.javaClass?.name ?: "null"}, which does not match " +
                        "the type the caller expected",
                ).apply { initCause(e) }
            }
        }
    }
}
