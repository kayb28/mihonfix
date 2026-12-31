package eu.kanade.tachiyomi.data.download

import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test

class DownloadIntegrityPolicyTest {

    private fun file(name: String, size: Long = 10) = DownloadIntegrityPolicy.PageFile(name, size)

    @Test
    fun `fingerprint changes with the page list`() {
        val a = DownloadIntegrityPolicy.fingerprint("/c/1", listOf("/p/1", "/p/2"))
        a shouldBe DownloadIntegrityPolicy.fingerprint("/c/1", listOf("/p/1", "/p/2"))
        a shouldNotBe DownloadIntegrityPolicy.fingerprint("/c/1", listOf("/p/1"))
        a shouldNotBe DownloadIntegrityPolicy.fingerprint("/c/2", listOf("/p/1", "/p/2"))
    }

    @Test
    fun `stale leftovers beyond the page list are cleaned`() {
        val files = listOf(file("001.jpg"), file("002.jpg"), file("003.jpg"), file("001.tmp"), file("002.png"))
        DownloadIntegrityPolicy.stalePageFiles(files, pageCount = 2) shouldBe listOf("003.jpg", "001.tmp", "002.png")
    }

    @Test
    fun `complete means every expected page exactly once and non empty`() {
        DownloadIntegrityPolicy.isComplete(listOf(file("001.jpg"), file("002.jpg")), 2) shouldBe true
        DownloadIntegrityPolicy.isComplete(listOf(file("001.jpg"), file("003.jpg")), 2) shouldBe false
        DownloadIntegrityPolicy.isComplete(listOf(file("001.jpg"), file("002.jpg", 0)), 2) shouldBe false
        DownloadIntegrityPolicy.isComplete(listOf(file("001.jpg"), file("002.tmp")), 2) shouldBe false
        DownloadIntegrityPolicy.isComplete(
            listOf(file("001__001.jpg"), file("001__002.jpg"), file("002.jpg"), file("ComicInfo.xml")),
            2,
        ) shouldBe true
        DownloadIntegrityPolicy.isComplete(emptyList(), 0) shouldBe false
    }
}
