package fork.core.network

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * P1 (auditoría Situs, hallazgo 1): two concurrent attempts against the same host must
 * produce ONE fallback execution when the first fails and cools the host down — the
 * queued attempt revalidates inside the lock and is turned away instead of paying a
 * second full run in series. A previous success does not block the queued attempt
 * (another URL, same host is not same content).
 */
class FallbackRevalidationPolicyTest {

    @Test
    fun `two concurrent attempts, first fails - only one execution`() {
        val executions = AtomicInteger(0)
        val coolingDown = AtomicBoolean(false)
        val firstInside = CountDownLatch(1)
        val releaseFirst = CountDownLatch(1)
        val lock = ReentrantLock()

        fun attempt(first: Boolean): FallbackRevalidationPolicy.Decision {
            lock.withLock {
                val decision = FallbackRevalidationPolicy.decide(
                    enabled = true,
                    coolingDown = coolingDown.get(),
                    remainingBudgetMs = 60_000,
                )
                if (decision == FallbackRevalidationPolicy.Decision.EXECUTE) {
                    executions.incrementAndGet()
                    if (first) {
                        firstInside.countDown()
                        releaseFirst.await(5, TimeUnit.SECONDS)
                        // The first attempt fails: the host enters cooldown inside the lock.
                        coolingDown.set(true)
                    }
                }
                return decision
            }
        }

        val pool = Executors.newFixedThreadPool(2)
        try {
            val firstFuture = pool.submit<FallbackRevalidationPolicy.Decision> { attempt(first = true) }
            firstInside.await(5, TimeUnit.SECONDS) shouldBe true
            val secondFuture = pool.submit<FallbackRevalidationPolicy.Decision> { attempt(first = false) }
            // Give the second attempt time to queue on the lock before releasing the first.
            Thread.sleep(100)
            releaseFirst.countDown()
            firstFuture.get(5, TimeUnit.SECONDS) shouldBe FallbackRevalidationPolicy.Decision.EXECUTE
            secondFuture.get(5, TimeUnit.SECONDS) shouldBe FallbackRevalidationPolicy.Decision.SKIP_COOLDOWN
        } finally {
            pool.shutdownNow()
        }
        executions.get() shouldBe 1
    }

    @Test
    fun `previous success does not block the queued attempt`() {
        FallbackRevalidationPolicy.decide(
            enabled = true,
            coolingDown = false,
            remainingBudgetMs = 60_000,
        ) shouldBe FallbackRevalidationPolicy.Decision.EXECUTE
    }

    @Test
    fun `preference turned off while waiting turns the attempt away`() {
        FallbackRevalidationPolicy.decide(
            enabled = false,
            coolingDown = false,
            remainingBudgetMs = 60_000,
        ) shouldBe FallbackRevalidationPolicy.Decision.SKIP_DISABLED
    }

    @Test
    fun `exhausted budget turns the attempt away, no deadline means unbounded`() {
        FallbackRevalidationPolicy.decide(
            enabled = true,
            coolingDown = false,
            remainingBudgetMs = 0,
        ) shouldBe FallbackRevalidationPolicy.Decision.SKIP_DEADLINE
        FallbackRevalidationPolicy.decide(
            enabled = true,
            coolingDown = false,
            remainingBudgetMs = null,
        ) shouldBe FallbackRevalidationPolicy.Decision.EXECUTE
    }
}
