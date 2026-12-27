package fork.core.network

import fork.core.network.SetupGate.State
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * P4 (auditoría Situs, bloque G): setup-vs-timeout has exactly one winner.
 * A setup that loses must abort before claiming an engine; a timeout that
 * loses leaves the running setup as the engine's owner.
 */
class SetupGateTest {

    @Test
    fun `late setup after expiry is rejected`() {
        val gate = SetupGate()
        gate.expire() shouldBe true
        gate.current() shouldBe State.EXPIRED
        gate.tryStart() shouldBe false
    }

    @Test
    fun `timeout after setup started does not expire the gate`() {
        val gate = SetupGate()
        gate.tryStart() shouldBe true
        gate.current() shouldBe State.RUNNING
        gate.expire() shouldBe false
        // Double setup is rejected too.
        gate.tryStart() shouldBe false
    }

    @Test
    fun `concurrent setup and timeout produce exactly one winner`() {
        repeat(50) {
            val gate = SetupGate()
            val winners = AtomicInteger(0)
            val start = CountDownLatch(1)
            val pool = Executors.newFixedThreadPool(2)
            pool.execute {
                start.await()
                if (gate.tryStart()) winners.incrementAndGet()
            }
            pool.execute {
                start.await()
                if (gate.expire()) winners.incrementAndGet()
            }
            start.countDown()
            pool.shutdown()
            pool.awaitTermination(10, TimeUnit.SECONDS) shouldBe true
            winners.get() shouldBe 1
        }
    }
}
