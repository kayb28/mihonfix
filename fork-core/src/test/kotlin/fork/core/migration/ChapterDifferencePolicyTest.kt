package fork.core.migration

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * Behavior tests for the ONE chapter rule of the bulk migration (fork.86):
 * at most 6 chapters behind as the preference for the automatic pick. There
 * is no ratio floor and no «not viable» gap anymore — a candidate further
 * behind is simply not auto-picked; it stays a manual option.
 */
class ChapterDifferencePolicyTest {

    @Test
    fun `chaptersBehind is the positive difference and never negative`() {
        ChapterDifferencePolicy.chaptersBehind(100, 90) shouldBe 10
        ChapterDifferencePolicy.chaptersBehind(100, 100) shouldBe 0
        ChapterDifferencePolicy.chaptersBehind(100, 120) shouldBe 0
        ChapterDifferencePolicy.chaptersBehind(0, 0) shouldBe 0
    }

    @Test
    fun `auto pick is allowed up to six chapters behind`() {
        ChapterDifferencePolicy.autoPickAllowed(100, 100) shouldBe true
        ChapterDifferencePolicy.autoPickAllowed(100, 95) shouldBe true
        ChapterDifferencePolicy.autoPickAllowed(100, 94) shouldBe true
    }

    @Test
    fun `auto pick is not allowed beyond six chapters behind`() {
        ChapterDifferencePolicy.autoPickAllowed(100, 93) shouldBe false
        // The old ratio rejections (under half) and the old 25-gap are gone as
        // rejections of the candidate — but as an AUTO pick they stay out.
        ChapterDifferencePolicy.autoPickAllowed(66, 23) shouldBe false
        ChapterDifferencePolicy.autoPickAllowed(211, 118) shouldBe false
    }

    @Test
    fun `an unknown or unreported count is not judged`() {
        // The old Skip semantics: null (count unavailable) and 0 (the source
        // reported no chapters, or its sheet failed) never block the pick.
        ChapterDifferencePolicy.autoPickAllowed(100, null) shouldBe true
        ChapterDifferencePolicy.autoPickAllowed(100, 0) shouldBe true
        ChapterDifferencePolicy.autoPickAllowed(0, 10) shouldBe true
    }

    @Test
    fun `a candidate ahead of the library copy is always allowed`() {
        ChapterDifferencePolicy.autoPickAllowed(100, 120) shouldBe true
        ChapterDifferencePolicy.autoPickAllowed(20, 21) shouldBe true
    }
}
