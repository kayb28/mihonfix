package fork.core.migration

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class RowMigrationGateTest {

    @Test
    fun `second acquire of same row is refused until release`() {
        val gate = RowMigrationGate()
        gate.tryAcquire(1L) shouldBe true
        gate.tryAcquire(1L) shouldBe false
        gate.tryAcquire(2L) shouldBe true
        gate.release(1L)
        gate.tryAcquire(1L) shouldBe true
    }

    @Test
    fun `release of a row never acquired is harmless`() {
        val gate = RowMigrationGate()
        gate.release(99L)
        gate.tryAcquire(99L) shouldBe true
    }

    @Test
    fun `rows are independent`() {
        val gate = RowMigrationGate()
        (1L..50L).all { gate.tryAcquire(it) } shouldBe true
        (1L..50L).none { gate.tryAcquire(it) } shouldBe true
        (1L..50L).forEach { gate.release(it) }
        (1L..50L).all { gate.tryAcquire(it) } shouldBe true
    }

    @Test
    fun `concurrent acquires of one row admit exactly one`() {
        val gate = RowMigrationGate()
        val admitted = AtomicInteger(0)
        val start = CountDownLatch(1)
        val done = CountDownLatch(16)
        val pool = Executors.newFixedThreadPool(16)
        repeat(16) {
            pool.execute {
                start.await()
                if (gate.tryAcquire(7L)) admitted.incrementAndGet()
                done.countDown()
            }
        }
        start.countDown()
        done.await()
        pool.shutdown()
        admitted.get() shouldBe 1
    }
}
