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
    fun `tx7 the decision boundary stays safely below the real serialized limit`() {
        // T-X7 fix (auditoría de la orden del 2026-12-02): the real serialized payload
        // is the ids PLUS the key (writeUTF ≈ 11 B), the type byte and the 4-byte count
        // — a 1280-id batch (10240 B of ids alone) is already PAST the 10 KB limit and
        // throws IllegalStateException at enqueue. The old boundary (1280 → DATA)
        // codified exactly that crash; the reserve keeps the last DATA batch at 1216.
        ScopeTransport.transportFor((1L..1216L).toList()) shouldBe ScopeTransportKind.DATA
        // 1217 ids: over the reserved boundary → cache file, never an enqueue crash.
        ScopeTransport.transportFor((1L..1217L).toList()) shouldBe ScopeTransportKind.CACHE_FILE
        // The old crash boundary (1280 ids, 10240 B of ids + overhead) must never be DATA.
        ScopeTransport.transportFor((1L..1280L).toList()) shouldBe ScopeTransportKind.CACHE_FILE
    }
}
