package fork.core.repair

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class RepairPassDeadlineTest {

    @Test
    fun `pass within deadline returns its result`() = runTest {
        val result = RepairPassDeadline.run(timeoutMs = 1_000L) {
            delay(100L)
            "match"
        }
        result shouldBe "match"
    }

    @Test
    fun `pass exceeding deadline is cut and marked incomplete`() = runTest {
        // Against the previous code this pass had no deadline at all:
        // it would hang the repair run instead of returning null here.
        var completed = false
        val result = RepairPassDeadline.run(timeoutMs = 1_000L) {
            delay(60_000L)
            completed = true
            "late"
        }
        result shouldBe null
        completed shouldBe false
    }
}
