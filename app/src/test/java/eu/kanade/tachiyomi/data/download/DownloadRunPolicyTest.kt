package eu.kanade.tachiyomi.data.download

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class DownloadRunPolicyTest {

    @Test
    fun `only the latest claimant owns the run`() {
        val ownership = DownloadRunOwnership()
        val replaced = ownership.claim()
        val replacement = ownership.claim()
        ownership.isCurrent(replaced) shouldBe false
        ownership.isCurrent(replacement) shouldBe true
        ownership.invalidate()
        ownership.isCurrent(replacement) shouldBe false
    }

    @Test
    fun `only queued chapters restart a drained run`() {
        // State values: QUEUE=1, DOWNLOADING=2, DOWNLOADED=3, ERROR=4.
        DownloadRunPolicy.hasQueuedDownloads(listOf(3, 4), queueValue = 1) shouldBe false
        DownloadRunPolicy.hasQueuedDownloads(listOf(3, 1), queueValue = 1) shouldBe true
        DownloadRunPolicy.hasQueuedDownloads(emptyList(), queueValue = 1) shouldBe false
    }
}
