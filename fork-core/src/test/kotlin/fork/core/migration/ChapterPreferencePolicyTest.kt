package fork.core.migration

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * Behavior tests for the chapter preference of the bulk migration (the owner's
 * order, 2026-12-12: «entre candidatos ya calificados y elegibles, dar la
 * posibilidad de preferir el que tenga más capítulos»; fork.77: the criterion
 * applies over ALL the eligible candidates, the exact match included): the option
 * promotes the chapter count over similarity AND over the exact-title tier, the
 * description tier never bends, and a missing count never breaks the pick — the
 * current order decides.
 *
 * Every candidate modelled here is already rated and eligible (rated by the
 * engine by title or description and, for the automatic pick, within the
 * single chapter rule of [ChapterDifferencePolicy]); the count arrives only
 * for these survivors, never for a whole catalogue.
 */
class ChapterPreferencePolicyTest {

    /** A rated, eligible candidate of one source — what a collect-all search returns. */
    private data class Pick(
        val isExactTitle: Boolean = false,
        val matchedByDescription: Boolean = false,
        val chapterCount: Int? = null,
        val similarity: Double = 0.0,
        val latestChapter: Double? = null,
    )

    private fun winner(
        picks: List<Pick>,
        preferMostChapters: Boolean,
    ): Pick? = ChapterPreferencePolicy.collectWinner(
        candidates = picks,
        isExactTitle = { it.isExactTitle },
        matchedByDescription = { it.matchedByDescription },
        chapterCount = { it.chapterCount },
        similarity = { it.similarity },
        latestChapter = { it.latestChapter },
        preferMostChapters = preferMostChapters,
    )

    private val fuzzyMoreChapters = Pick(isExactTitle = false, chapterCount = 130, similarity = 0.5)
    private val fuzzyBetterTitle = Pick(isExactTitle = false, chapterCount = 60, similarity = 0.7)
    private val exactFewerChapters = Pick(isExactTitle = true, chapterCount = 60, similarity = 1.0)

    @Test
    fun `more chapters wins among eligible title matches when the owner prefers chapters`() {
        // 0.7 similarity with 60 chapters vs 0.5 with 130: the option promotes the count.
        winner(listOf(fuzzyMoreChapters, fuzzyBetterTitle), preferMostChapters = true) shouldBe fuzzyMoreChapters
    }

    @Test
    fun `the current order rules when the preference is off`() {
        // Off: exactly the order that decided before the option existed — the exact
        // match first, then similarity, the furthest-ahead chapter number as tiebreaker.
        winner(listOf(fuzzyMoreChapters, fuzzyBetterTitle), preferMostChapters = false) shouldBe fuzzyBetterTitle
    }

    @Test
    fun `with the criterion ON the exact title with fewer chapters loses to more chapters`() {
        // fork.77, the device case (2026-12-12): an exact mirror 14 chapters behind
        // beat a fuller one because the exact tier sat ABOVE the count. With the
        // criterion active the count decides over ALL the eligible candidates, the
        // exact match included — «más capítulos» stops being decorative.
        winner(listOf(exactFewerChapters, fuzzyMoreChapters), preferMostChapters = true) shouldBe fuzzyMoreChapters

        // The same duel with the criterion OFF keeps the pre-fork.77 behaviour: the
        // exact match wins (the option was never asked for there).
        winner(listOf(exactFewerChapters, fuzzyMoreChapters), preferMostChapters = false) shouldBe exactFewerChapters
    }

    @Test
    fun `an exact title with the higher count still wins with the criterion ON`() {
        // The count deciding does not mean the exact match losing on a tie: same
        // count, the exact match's 1.0 similarity settles it.
        val exactMore = Pick(isExactTitle = true, chapterCount = 130, similarity = 1.0)
        winner(listOf(exactMore, fuzzyMoreChapters), preferMostChapters = true) shouldBe exactMore
    }

    @Test
    fun `a description match never displaces a title match`() {
        val descriptionPick = Pick(
            matchedByDescription = true,
            chapterCount = 130,
            similarity = 0.9,
        )
        val titlePick = Pick(matchedByDescription = false, chapterCount = 60, similarity = 0.45)
        // The rescue saves an empty pass; it does not compete with what the title
        // found — the tier sits above the count, whatever the criterion.
        winner(listOf(descriptionPick, titlePick), preferMostChapters = true) shouldBe titlePick
        winner(listOf(descriptionPick, titlePick), preferMostChapters = false) shouldBe titlePick
        // Among description matches only, the count still orders them.
        val descriptionPick2 = Pick(matchedByDescription = true, chapterCount = 40, similarity = 0.95)
        winner(listOf(descriptionPick, descriptionPick2), preferMostChapters = true) shouldBe descriptionPick
    }

    @Test
    fun `a missing count never breaks the pick - the current order decides`() {
        val noCounts = listOf(
            Pick(chapterCount = null, similarity = 0.5),
            Pick(chapterCount = 0, similarity = 0.62),
            Pick(chapterCount = null, similarity = 0.61),
        )
        // Unknown and zero counts rank as 0 (never a discard): the highest similarity
        // wins, exactly as before the option existed.
        winner(noCounts, preferMostChapters = true) shouldBe noCounts[1]

        // Mixed: a counted candidate ranks above an uncounted one only by the count —
        // with the criterion ON nothing outranks it; with it OFF the exact match does.
        val mixed = listOf(Pick(chapterCount = 12, similarity = 0.45), exactFewerChapters.copy(chapterCount = null))
        winner(mixed, preferMostChapters = true) shouldBe mixed[0]
        winner(mixed, preferMostChapters = false) shouldBe mixed[1]
    }

    @Test
    fun `the furthest-ahead chapter number keeps tiebreaking equal counts`() {
        val a = Pick(chapterCount = 100, similarity = 0.6, latestChapter = 155.0)
        val b = Pick(chapterCount = 100, similarity = 0.6, latestChapter = 158.5)
        winner(listOf(a, b), preferMostChapters = true) shouldBe b
    }

    @Test
    fun `an empty search has no winner`() {
        winner(emptyList(), preferMostChapters = true) shouldBe null
    }
}
