package mihon.data.cache

import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test

class ChapterImageCachePolicyTest {

    @Test
    fun `same url under another source manga or chapter is another entry`() {
        val key = ChapterImageCachePolicy.key(1, 2, 3, "https://x/img.jpg")
        key shouldNotBe ChapterImageCachePolicy.key(9, 2, 3, "https://x/img.jpg")
        key shouldNotBe ChapterImageCachePolicy.key(1, 9, 3, "https://x/img.jpg")
        key shouldNotBe ChapterImageCachePolicy.key(1, 2, 9, "https://x/img.jpg")
        key shouldBe ChapterImageCachePolicy.key(1, 2, 3, "https://x/img.jpg")
    }

    @Test
    fun `error empty and non image responses are not stored`() {
        ChapterImageCachePolicy.accepts(404, "image/jpeg", 100, true) shouldBe false
        ChapterImageCachePolicy.accepts(200, "image/jpeg", 0, true) shouldBe false
        ChapterImageCachePolicy.accepts(200, "text/html", 100, false) shouldBe false
        ChapterImageCachePolicy.accepts(200, null, 100, false) shouldBe false
        ChapterImageCachePolicy.accepts(200, "image/jpeg", 100, false) shouldBe true
        ChapterImageCachePolicy.accepts(200, "application/octet-stream", 100, true) shouldBe true
    }
}
