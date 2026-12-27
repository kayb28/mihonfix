package fork.core.network

import fork.core.network.EngineOwnership.State
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * P3 (auditoría Situs, bloque G): while an engine is releasing — fetch done,
 * pool/destroy decision pending — nobody may claim it, and the stale
 * decision may not destroy an engine that was already reused.
 */
class EngineOwnershipTest {

    @Test
    fun `releasing engine is not claimable until the pool decision publishes it free`() {
        val ownership = EngineOwnership()
        ownership.tryClaim() shouldBe true
        ownership.current() shouldBe State.IN_USE
        // A second fetch cannot claim an engine in use.
        ownership.tryClaim() shouldBe false

        ownership.beginRelease() shouldBe true
        ownership.current() shouldBe State.RELEASING
        // The P3 window: decision pending, engine must stay unclaimable.
        ownership.tryClaim() shouldBe false

        ownership.finishPool() shouldBe true
        ownership.current() shouldBe State.POOLED_FREE
        ownership.tryClaim() shouldBe true
        ownership.current() shouldBe State.IN_USE
    }

    @Test
    fun `destroy decision cannot kill an engine already reused`() {
        val ownership = EngineOwnership(State.POOLED_FREE)
        ownership.tryClaim() shouldBe true
        // Stale eviction/destroy arriving while in use is refused.
        ownership.destroy() shouldBe false
        ownership.current() shouldBe State.IN_USE

        ownership.beginRelease() shouldBe true
        ownership.destroy() shouldBe true
        ownership.current() shouldBe State.DESTROYED
        // Terminal: no claim, no second decision.
        ownership.tryClaim() shouldBe false
        ownership.finishPool() shouldBe false
        ownership.destroy() shouldBe false
    }

    @Test
    fun `concurrent claims on a pooled engine produce exactly one owner`() {
        val ownership = EngineOwnership(State.POOLED_FREE)
        val owners = AtomicInteger(0)
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(8)
        repeat(8) {
            pool.execute {
                start.await()
                if (ownership.tryClaim()) owners.incrementAndGet()
            }
        }
        start.countDown()
        pool.shutdown()
        pool.awaitTermination(10, TimeUnit.SECONDS) shouldBe true
        owners.get() shouldBe 1
    }
}
