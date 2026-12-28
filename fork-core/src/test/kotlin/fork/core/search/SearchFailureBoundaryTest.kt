package fork.core.search

import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CancellationException
import org.junit.jupiter.api.Test

class SearchFailureBoundaryTest {

    @Test
    fun `cancellation and grave errors rethrow, source failures confine`() {
        SearchFailureBoundary.shouldRethrow(CancellationException()) shouldBe true
        SearchFailureBoundary.shouldRethrow(OutOfMemoryError()) shouldBe true
        SearchFailureBoundary.shouldRethrow(StackOverflowError()) shouldBe true
        SearchFailureBoundary.shouldRethrow(RuntimeException("404")) shouldBe false
        SearchFailureBoundary.shouldRethrow(NoSuchMethodError("ext")) shouldBe false
    }
}
