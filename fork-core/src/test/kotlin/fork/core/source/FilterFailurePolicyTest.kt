package fork.core.source

import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CancellationException
import org.junit.jupiter.api.Test

class FilterFailurePolicyTest {

    @Test
    fun `linkage errors confine, cancellation and grave errors propagate`() {
        FilterFailurePolicy.shouldConfine(NoSuchMethodError("ext")) shouldBe true
        FilterFailurePolicy.shouldConfine(NoClassDefFoundError("ext")) shouldBe true
        FilterFailurePolicy.shouldConfine(RuntimeException("boom")) shouldBe true
        FilterFailurePolicy.shouldConfine(CancellationException()) shouldBe false
        FilterFailurePolicy.shouldConfine(OutOfMemoryError()) shouldBe false
        FilterFailurePolicy.shouldConfine(StackOverflowError()) shouldBe false
    }
}
