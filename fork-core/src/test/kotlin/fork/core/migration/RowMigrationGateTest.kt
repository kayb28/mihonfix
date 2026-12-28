package fork.core.migration

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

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
}
