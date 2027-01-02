package fork.core.migration

import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class RowMigrationGateTest {

    @Test
    fun `second acquire of same row is refused until release`() {
        val gate = RowMigrationGate()
        val lease = gate.tryAcquire(1L)
        lease shouldNotBe null
        gate.tryAcquire(1L) shouldBe null
        gate.tryAcquire(2L) shouldNotBe null
        gate.release(lease!!) shouldBe true
        gate.tryAcquire(1L) shouldNotBe null
    }

    @Test
    fun `release of a row never acquired is harmless`() {
        val gate = RowMigrationGate()
        val lease = gate.tryAcquire(99L)
        lease shouldNotBe null
        gate.release(lease!!) shouldBe true
        gate.release(lease) shouldBe false
        gate.tryAcquire(99L) shouldNotBe null
    }

    @Test
    fun `rows are independent`() {
        val gate = RowMigrationGate()
        val leases = (1L..50L).map { gate.tryAcquire(it) }
        leases.all { it != null } shouldBe true
        (1L..50L).all { gate.tryAcquire(it) == null } shouldBe true
        leases.forEach { gate.release(it!!) shouldBe true }
        (1L..50L).all { gate.tryAcquire(it) != null } shouldBe true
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
                if (gate.tryAcquire(7L) != null) admitted.incrementAndGet()
                done.countDown()
            }
        }
        start.countDown()
        done.await()
        pool.shutdown()
        admitted.get() shouldBe 1
    }

    @Test
    fun `A29-23 a foreign or duplicate release does not free another owners row`() {
        val gate = RowMigrationGate()
        val owner = gate.tryAcquire(5L)
        owner shouldNotBe null
        // A lease minted by another gate for the same row is foreign here.
        val foreign = RowMigrationGate().tryAcquire(5L)
        foreign shouldNotBe null
        gate.release(foreign!!) shouldBe false
        gate.isBusy(5L) shouldBe true
        gate.release(owner!!) shouldBe true
        gate.release(owner) shouldBe false
        gate.isBusy(5L) shouldBe false
    }
}
