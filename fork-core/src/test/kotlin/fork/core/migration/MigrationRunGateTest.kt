package fork.core.migration

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * A-2 (PAQUETE-MIGRACION-A): the gate contract behind the bulk-run and
 * dialog guards. Against the previous code there was no gate at all:
 * cancel nulled the job handle (second run overlapped the unwinding
 * first) and the dialog set isMigrating without CAS (double tap =
 * double migration).
 */
class MigrationRunGateTest {

    @Test
    fun `A-2 second run is blocked while the cancelled one unwinds`() {
        val gate = MigrationRunGate()
        assertTrue(gate.tryAcquire(), "first run acquires")

        // Cancel: the gate is NOT released here — only the run's finally
        // releases it, after unwinding. A new run in between is refused.
        assertFalse(gate.tryAcquire(), "second run blocked during unwind")

        // The cancelled run finishes unwinding and releases in its finally.
        gate.release()
        assertTrue(gate.tryAcquire(), "new run admitted after unwind")
    }

    @Test
    fun `A-2 double tap acquires exactly once`() {
        val gate = MigrationRunGate()
        val results = listOf(gate.tryAcquire(), gate.tryAcquire(), gate.tryAcquire())
        assertEquals(listOf(true, false, false), results)
    }

    @Test
    fun `A-2 concurrent acquires admit exactly one`() {
        val gate = MigrationRunGate()
        val threads = 32
        val pool = Executors.newFixedThreadPool(threads)
        val start = CountDownLatch(1)
        val done = CountDownLatch(threads)
        val acquired = AtomicInteger(0)
        repeat(threads) {
            pool.execute {
                start.await()
                if (gate.tryAcquire()) acquired.incrementAndGet()
                done.countDown()
            }
        }
        start.countDown()
        assertTrue(done.await(10, TimeUnit.SECONDS))
        pool.shutdownNow()
        assertEquals(1, acquired.get())
        assertTrue(gate.isHeld)
    }

    @Test
    fun `A-2 release makes the gate reusable`() {
        val gate = MigrationRunGate()
        repeat(3) {
            assertTrue(gate.tryAcquire())
            assertFalse(gate.tryAcquire())
            gate.release()
            assertFalse(gate.isHeld)
        }
    }
}
