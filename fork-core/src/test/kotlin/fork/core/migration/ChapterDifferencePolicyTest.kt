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

    // ------------- the latest-chapter variant (test build, description pass only)

    @Test
    fun `latest-chapter rule allows up to six behind and any advance`() {
        ChapterDifferencePolicy.autoPickAllowedByLatest(100.0, 100.0) shouldBe true
        ChapterDifferencePolicy.autoPickAllowedByLatest(100.0, 94.0) shouldBe true
        ChapterDifferencePolicy.autoPickAllowedByLatest(100.0, 120.0) shouldBe true
        ChapterDifferencePolicy.autoPickAllowedByLatest(91.0, 86.5) shouldBe true
    }

    @Test
    fun `latest-chapter rule rejects more than six behind`() {
        ChapterDifferencePolicy.autoPickAllowedByLatest(100.0, 93.9) shouldBe false
        ChapterDifferencePolicy.autoPickAllowedByLatest(100.0, 93.0) shouldBe false
        // The 2026-12-15 device figure: a strip-numbered candidate whose
        // «latest» reads 0.43 against the library's 30 — the count (44) let
        // it through as «ahead»; the latest judges it far behind.
        ChapterDifferencePolicy.autoPickAllowedByLatest(30.0, 0.43) shouldBe false
    }

    @Test
    fun `an unknown latest on either side is not judged`() {
        ChapterDifferencePolicy.autoPickAllowedByLatest(null, 50.0) shouldBe true
        ChapterDifferencePolicy.autoPickAllowedByLatest(100.0, null) shouldBe true
        ChapterDifferencePolicy.autoPickAllowedByLatest(null, null) shouldBe true
    }

    @Test
    fun `chaptersBehindByLatest rounds any real gap up and never goes negative`() {
        ChapterDifferencePolicy.chaptersBehindByLatest(100.0, 94.5) shouldBe 6
        ChapterDifferencePolicy.chaptersBehindByLatest(100.0, 99.9) shouldBe 1
        ChapterDifferencePolicy.chaptersBehindByLatest(100.0, 100.0) shouldBe 0
        ChapterDifferencePolicy.chaptersBehindByLatest(100.0, 130.0) shouldBe 0
        ChapterDifferencePolicy.chaptersBehindByLatest(null, 50.0) shouldBe 0
        ChapterDifferencePolicy.chaptersBehindByLatest(100.0, null) shouldBe 0
    }
}
