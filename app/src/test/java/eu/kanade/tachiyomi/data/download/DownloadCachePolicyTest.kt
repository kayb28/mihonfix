package eu.kanade.tachiyomi.data.download

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class DownloadCachePolicyTest {

    @Test
    fun `stored index keeps its scan age and root`() {
        val now = 10_000_000L
        DownloadCachePolicy.storedLastRenew(now - 1000, "root", "root", now) shouldBe now - 1000
        DownloadCachePolicy.storedLastRenew(now - 1000, "other", "root", now) shouldBe 0L
        DownloadCachePolicy.storedLastRenew(now + 1000, "root", "root", now) shouldBe 0L
        DownloadCachePolicy.storedLastRenew(0, "root", "root", now) shouldBe 0L
        DownloadCachePolicy.parseScanRecord(DownloadCachePolicy.scanRecord(123, "root")) shouldBe (123L to "root")
        DownloadCachePolicy.parseScanRecord("junk") shouldBe null
    }

    @Test
    fun `failed scans back off instead of retrying on every query`() {
        val hour = 3_600_000L
        val backoff = 300_000L
        // Fresh successful scan: no renew.
        DownloadCachePolicy.shouldRenew(1000, 900, 900, hour, backoff) shouldBe false
        // Stale index but a failed attempt just ran: wait out the backoff.
        DownloadCachePolicy.shouldRenew(1000, 0, 900, hour, backoff) shouldBe false
        // Stale index and backoff elapsed: renew.
        DownloadCachePolicy.shouldRenew(backoff + 1000, 0, 900, hour, backoff) shouldBe true
        DownloadCachePolicy.shouldRenew(hour + 1000, 900, 900, hour, backoff) shouldBe true
    }
}
