package tachiyomi.domain.download.service

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class DownloadPreferencePolicyTest {

    @Test
    fun `parallel limits never stall or throw`() {
        DownloadPreferencePolicy.parallelSourceLimit(0) shouldBe 1
        DownloadPreferencePolicy.parallelSourceLimit(-3) shouldBe 1
        DownloadPreferencePolicy.parallelSourceLimit(99) shouldBe 10
        DownloadPreferencePolicy.parallelPageLimit(0) shouldBe 1
        DownloadPreferencePolicy.parallelPageLimit(-1) shouldBe 1
        DownloadPreferencePolicy.parallelPageLimit(99) shouldBe 15
    }

    @Test
    fun `remove after read slots only accept offered values`() {
        DownloadPreferencePolicy.removeAfterReadSlots(-1) shouldBe -1
        DownloadPreferencePolicy.removeAfterReadSlots(0) shouldBe 0
        DownloadPreferencePolicy.removeAfterReadSlots(4) shouldBe 4
        // -2 would delete a future chapter; anything else disables removal.
        DownloadPreferencePolicy.removeAfterReadSlots(-2) shouldBe -1
        DownloadPreferencePolicy.removeAfterReadSlots(5) shouldBe -1
    }

    @Test
    fun `download ahead is clamped and categories drop non numeric entries`() {
        DownloadPreferencePolicy.autoDownloadWhileReading(-1) shouldBe 0
        DownloadPreferencePolicy.autoDownloadWhileReading(99) shouldBe 10
        DownloadPreferencePolicy.categoryIds(setOf("1", "x", "-2", "0")) shouldBe listOf(1L, 0L)
    }
}
