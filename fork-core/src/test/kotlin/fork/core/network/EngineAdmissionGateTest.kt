package fork.core.network

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * M2: the global engine budget admits at most MAX_ACTIVE_ENGINES holders
 * at once; further attempts wait only within their budget and then fail
 * clean, and every release reopens exactly one slot.
 */
class EngineAdmissionGateTest {

    @Test
    fun `admits up to the cap and refuses beyond it without waiting`() {
        val gate = EngineAdmissionGate(maxActive = 2)
        gate.tryAcquire(0) shouldBe true
        gate.tryAcquire(0) shouldBe true
        gate.activeCount() shouldBe 2
        gate.tryAcquire(0) shouldBe false
        gate.activeCount() shouldBe 2
    }

    @Test
    fun `bounded wait expires when no slot frees up`() {
        val gate = EngineAdmissionGate(maxActive = 1)
        gate.tryAcquire(0) shouldBe true
        gate.tryAcquire(50) shouldBe false
        gate.activeCount() shouldBe 1
    }

    @Test
    fun `release reopens a slot for a waiting attempt`() {
        val gate = EngineAdmissionGate(maxActive = 1)
        gate.tryAcquire(0) shouldBe true
        val pool = Executors.newSingleThreadExecutor()
        val admitted = pool.submit<Boolean> { gate.tryAcquire(10_000) }
        // Still queued: the only slot is held.
        Thread.sleep(150)
        admitted.isDone shouldBe false
        gate.release()
        admitted.get(5, TimeUnit.SECONDS) shouldBe true
        gate.activeCount() shouldBe 1
        gate.release()
        gate.activeCount() shouldBe 0
        pool.shutdown()
    }

    @Test
    fun `interrupted waiter fails clean and keeps the interrupt flag`() {
        val gate = EngineAdmissionGate(maxActive = 1)
        gate.tryAcquire(0) shouldBe true
        val pool = Executors.newSingleThreadExecutor()
        val outcome = pool.submit<Pair<Boolean, Boolean>> {
            val acquired = gate.tryAcquire(60_000)
            acquired to Thread.currentThread().isInterrupted
        }
        Thread.sleep(150)
        pool.shutdownNow()
        val (acquired, interrupted) = outcome.get(5, TimeUnit.SECONDS)
        acquired shouldBe false
        interrupted shouldBe true
        // The failed acquire took nothing: the held slot is still the only one.
        gate.activeCount() shouldBe 1
    }

    @Test
    fun `concurrent attempts never exceed the cap`() {
        val gate = EngineAdmissionGate(maxActive = 3)
        val inFlight = AtomicInteger(0)
        val maxSeen = AtomicInteger(0)
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(16)
        val futures = (1..16).map {
            pool.submit<Boolean> {
                start.await()
                if (!gate.tryAcquire(10_000)) return@submit false
                try {
                    val now = inFlight.incrementAndGet()
                    maxSeen.accumulateAndGet(now) { a, b -> maxOf(a, b) }
                    Thread.sleep(30)
                    true
                } finally {
                    inFlight.decrementAndGet()
                    gate.release()
                }
            }
        }
        start.countDown()
        futures.forEach { it.get(15, TimeUnit.SECONDS) shouldBe true }
        pool.shutdown()
        maxSeen.get() shouldBe 3
        gate.activeCount() shouldBe 0
    }

    @Test
    fun `default cap is the named constant`() {
        EngineAdmissionGate.MAX_ACTIVE_ENGINES shouldBe 3
        val gate = EngineAdmissionGate()
        repeat(EngineAdmissionGate.MAX_ACTIVE_ENGINES) {
            gate.tryAcquire(0) shouldBe true
        }
        gate.tryAcquire(0) shouldBe false
    }
}
