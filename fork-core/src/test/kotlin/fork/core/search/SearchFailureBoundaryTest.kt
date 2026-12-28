package fork.core.search

import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CancellationException
import org.junit.jupiter.api.Test
import java.io.IOException

class SearchFailureBoundaryTest {

    @Test
    fun `cancellation always rethrows`() {
        SearchFailureBoundary.shouldRethrow(CancellationException()) shouldBe true
        SearchFailureBoundary.shouldRethrow(CancellationException("batch cancelled")) shouldBe true
    }

    @Test
    fun `grave VM errors rethrow`() {
        SearchFailureBoundary.shouldRethrow(OutOfMemoryError()) shouldBe true
        SearchFailureBoundary.shouldRethrow(StackOverflowError()) shouldBe true
    }

    @Test
    fun `source failures confine`() {
        SearchFailureBoundary.shouldRethrow(RuntimeException("404")) shouldBe false
        SearchFailureBoundary.shouldRethrow(IOException("timeout")) shouldBe false
        SearchFailureBoundary.shouldRethrow(IllegalStateException()) shouldBe false
    }

    @Test
    fun `extension linkage errors confine as source failures`() {
        // A stale extension throwing linkage errors is a down source,
        // not a dying process: the batch must survive it.
        SearchFailureBoundary.shouldRethrow(NoSuchMethodError("ext")) shouldBe false
        SearchFailureBoundary.shouldRethrow(NoClassDefFoundError("ext")) shouldBe false
        SearchFailureBoundary.shouldRethrow(AbstractMethodError("ext")) shouldBe false
    }
}
