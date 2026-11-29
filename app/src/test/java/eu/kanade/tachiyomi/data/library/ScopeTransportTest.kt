package eu.kanade.tachiyomi.data.library

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * T-X7 (PROMPT 14): the explicit scope cannot always travel inside WorkManager `Data`
 * (hard 10 KB limit; `IllegalStateException` at enqueue time). The decision is pure and
 * JVM-testable; the CACHE_FILE path itself (write/read cacheDir file) is device/CI
 * validated — the decision must simply never choose DATA for an oversized batch.
 */
class ScopeTransportTest {

    @Test
    fun `tx7 a 5000-title batch cannot travel inside WorkManager Data`() {
        val ids = (1L..5000L).toList()
        // 5000 * 8 = 40000 bytes > 10240: Data would throw IllegalStateException at enqueue.
        ScopeTransport.transportFor(ids) shouldBe ScopeTransportKind.CACHE_FILE
    }

    @Test
    fun `tx7 a small batch still travels inside Data`() {
        val ids = (1L..100L).toList()
        ScopeTransport.transportFor(ids) shouldBe ScopeTransportKind.DATA
    }

    @Test
    fun `tx7 the decision boundary is exactly the 10 KB limit`() {
        // 1280 ids * 8 bytes = 10240 = the limit: fits exactly.
        ScopeTransport.transportFor((1L..1280L).toList()) shouldBe ScopeTransportKind.DATA
        // 1281 ids * 8 bytes = 10248 > the limit: does not fit.
        ScopeTransport.transportFor((1L..1281L).toList()) shouldBe ScopeTransportKind.CACHE_FILE
    }
}
