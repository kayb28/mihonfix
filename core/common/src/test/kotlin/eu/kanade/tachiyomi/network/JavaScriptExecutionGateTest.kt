package eu.kanade.tachiyomi.network

import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.jupiter.api.Test
import java.util.concurrent.atomic.AtomicInteger

/**
 * Behavior tests for [JavaScriptExecutionGate], the bounds around QuickJS
 * evaluations. Pure JVM: the native engine is replaced by fake blocks.
 *
 * A stuck native `evaluate()` is modelled with a [NonCancellable]
 * `awaitCancellation()`: like the JNI call, it never observes cancellation
 * and only "returns" never — the exact property the gate has to bound.
 */
class JavaScriptExecutionGateTest {

    private class Fixture(testScheduler: TestCoroutineScheduler) {
        private val job: Job = SupervisorJob()
        val scope: CoroutineScope = CoroutineScope(job + UnconfinedTestDispatcher(testScheduler))

        fun gate(
            timeoutMillis: Long = JavaScriptExecutionGate.EVALUATION_TIMEOUT_MILLIS,
            maxConcurrent: Int = JavaScriptExecutionGate.MAX_CONCURRENT_EVALUATIONS,
        ): JavaScriptExecutionGate = JavaScriptExecutionGate(scope, timeoutMillis, maxConcurrent)

        fun close() {
            job.cancel()
        }
    }

    private suspend fun captureThrown(block: suspend () -> Any?): Throwable? = try {
        block()
        null
    } catch (e: Throwable) {
        e
    }

    @Test
    fun `results pass through and block failures propagate untouched`() = runTest {
        val fixture = Fixture(testScheduler)
        try {
            val gate = fixture.gate()

            gate.execute { 42 } shouldBe 42

            val boom = IllegalStateException("boom")
            val thrown = captureThrown { gate.execute { throw boom } }
            thrown shouldBe boom
        } finally {
            fixture.close()
        }
    }

    @Test
    fun `at most the configured number of evaluations run at once`() = runTest {
        val fixture = Fixture(testScheduler)
        try {
            val gate = fixture.gate(timeoutMillis = 600_000, maxConcurrent = 2)
            val inFlight = AtomicInteger(0)
            val maxSeen = AtomicInteger(0)
            val latch = CompletableDeferred<Unit>()

            val calls = (1..5).map { i ->
                async {
                    gate.execute {
                        val now = inFlight.incrementAndGet()
                        maxSeen.updateAndGet { maxOf(it, now) }
                        latch.await()
                        inFlight.decrementAndGet()
                        i
                    }
                }
            }
            runCurrent()
            inFlight.get() shouldBe 2

            latch.complete(Unit)
            calls.awaitAll() shouldBe listOf(1, 2, 3, 4, 5)
            maxSeen.get() shouldBe 2
        } finally {
            fixture.close()
        }
    }

    @Test
    fun `deadline releases the caller and the stuck evaluation keeps its permit`() = runTest {
        val fixture = Fixture(testScheduler)
        try {
            val gate = fixture.gate(timeoutMillis = 1_000, maxConcurrent = 1)

            // Stuck like a native call: cancellation cannot free it.
            val first = captureThrown {
                gate.execute { withContext(NonCancellable) { awaitCancellation() } }
            }
            first.shouldBeInstanceOf<JavaScriptEvaluationTimeoutException>()

            // The only permit is still held by the stuck evaluation, so the
            // next caller also meets the deadline instead of starting a
            // second native evaluation past the cap.
            val second = captureThrown { gate.execute { 42 } }
            second.shouldBeInstanceOf<JavaScriptEvaluationTimeoutException>()
        } finally {
            fixture.close()
        }
    }

    @Test
    fun `cancelling a queued caller removes it from the semaphore queue`() = runTest {
        val fixture = Fixture(testScheduler)
        try {
            val gate = fixture.gate(timeoutMillis = 600_000, maxConcurrent = 1)
            val latch = CompletableDeferred<Unit>()

            val first = async {
                gate.execute {
                    latch.await()
                    1
                }
            }
            runCurrent()

            val second = async { gate.execute { 2 } }
            runCurrent()
            second.cancel()
            runCurrent()
            second.isCancelled shouldBe true

            latch.complete(Unit)
            first.await() shouldBe 1

            // The cancelled call left nothing behind: the gate still serves.
            gate.execute { 3 } shouldBe 3
        } finally {
            fixture.close()
        }
    }
}
