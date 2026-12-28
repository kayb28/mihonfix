package fork.core.migration

import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * Behavior tests for the manual-selector offer of the bulk migration (fork.79,
 * the commission of 2026-12-13): with the «Selector automático» switch OFF the
 * app does not auto-select — each resolved title offers its already-filtered
 * matches and the owner chooses one. What the tests pin:
 *
 * - the automatic winner heads the offer when it exists among the survivors
 *   (the owner sees what the app would have picked — first, never applied);
 * - the offer de-duplicates by URL and orders exact matches ahead of fuzzy,
 *   then by similarity;
 * - a description match IS offered (the owner's own strict rule: choosing it
 *   by hand in its row is the explicit selection that lets it migrate) and
 *   a broken-sheet destination is offered with its mark but NOT choosable.
 */
class ManualSelectionPolicyTest {

    /** A rated, gate-passed survivor of one source — what the offer receives. */
    private data class Ficha(val url: String, val title: String, val sourceId: Long = 1L)

    private fun option(
        url: String,
        sourceId: Long = 1L,
        similarity: Double? = null,
        isExactTitle: Boolean = false,
        matchedByDescription: Boolean = false,
        broken: Boolean = false,
    ) = ManualSelectionPolicy.Option(
        candidate = Ficha(url, url, sourceId),
        isExactTitle = isExactTitle,
        similarity = similarity,
        matchedByDescription = matchedByDescription,
        destinationSheetBroken = broken,
    )

    private fun urls(offer: List<ManualSelectionPolicy.Option<Ficha>>) = offer.map { it.candidate.url }

    @Test
    fun `the automatic winner heads the offer and the exact match precedes the fuzzy`() {
        // 4 survivors of the pass: a 62% fuzzy, a 91% fuzzy, an exact pick and a
        // 50% one. The automatic winner was the exact match («auto/exacta»).
        val offered = ManualSelectionPolicy.offer(
            candidates = listOf(
                option("fuzzy62", similarity = 0.62),
                option("fuzzy91", similarity = 0.91),
                option("auto/exacta", similarity = 1.0, isExactTitle = true),
                option("fuzzy50", similarity = 0.50),
            ),
            url = { it.url },
            sourceId = { it.sourceId },
            autoPick = 1L to "auto/exacta",
        )
        urls(offered) shouldContainExactly listOf("auto/exacta", "fuzzy91", "fuzzy62", "fuzzy50")
    }

    @Test
    fun `without an automatic pick the exact matches lead and similarity orders the rest`() {
        // The ON-mode winner URL is null (a description-only pass, or the pick
        // fell outside the survivors): the offer is ordered by its own rules.
        val offered = ManualSelectionPolicy.offer(
            candidates = listOf(
                option("fuzzy91", similarity = 0.91),
                option("exacta2", similarity = 1.0, isExactTitle = true),
                option("exacta1", similarity = 1.0, isExactTitle = true),
                option("fuzzy62", similarity = 0.62),
            ),
            url = { it.url },
            sourceId = { it.sourceId },
            autoPick = null,
        )
        // Two exact matches: stable — first seen wins the tie; then similarity.
        urls(offered) shouldContainExactly listOf("exacta2", "exacta1", "fuzzy91", "fuzzy62")
    }

    @Test
    fun `the offer de-duplicates by URL - a ficha answered by several queries shows once`() {
        // The same ficha URL arriving from two queries of one pass (deep search
        // fires several): it is ONE option, the best-known marks kept by first
        // appearance after the automatic pick.
        val offered = ManualSelectionPolicy.offer(
            candidates = listOf(
                option("duplicada", similarity = 0.8),
                option("duplicada", similarity = 0.8),
                option("otra", similarity = 0.6),
            ),
            url = { it.url },
            sourceId = { it.sourceId },
            autoPick = null,
        )
        offered shouldHaveSize 2
    }

    @Test
    fun `a description match is offered - the owner choosing it in its row is the explicit selection`() {
        // The strict rule: a description match never AUTO-migrates in any mode —
        // but the manual offer must include it, because choosing it by hand on
        // the row is exactly the explicit per-row selection the rule demands.
        val descMatch = option(
            "por-descripcion",
            similarity = 0.9,
            matchedByDescription = true,
        )
        val offered = ManualSelectionPolicy.offer(
            candidates = listOf(option("titulo", similarity = 0.7), descMatch),
            url = { it.url },
            sourceId = { it.sourceId },
            autoPick = 1L to "titulo",
        )
        urls(offered) shouldContainExactly listOf("titulo", "por-descripcion")
        offered.last().matchedByDescription shouldBe true
        // The mark that keeps it out of every unattended run is still on it.
        offered.last().neverAutoMigrates shouldBe true
        // And it is choosable: the choice migrates it by explicit selection.
        ManualSelectionPolicy.isChoosable(offered.last()) shouldBe true
    }

    @Test
    fun `a broken-sheet destination is offered with its mark but cannot be chosen`() {
        // fork.77 correction 4 rides along: the ficha that does not load stays
        // visible with «La ficha no carga» — offered so the owner sees it, but
        // the choice is refused until the sheet loads (the ViewModel re-fetches
        // and only a healthy ficha lands on the row).
        val broken = option(
            "ficha-rota",
            similarity = 1.0,
            isExactTitle = true,
            broken = true,
        )
        val offered = ManualSelectionPolicy.offer(
            candidates = listOf(broken, option("sana", similarity = 0.7)),
            url = { it.url },
            sourceId = { it.sourceId },
            autoPick = null,
        )
        urls(offered) shouldContainExactly listOf("ficha-rota", "sana")
        offered.first().destinationSheetBroken shouldBe true
        ManualSelectionPolicy.isChoosable(offered.first()) shouldBe false
        ManualSelectionPolicy.isChoosable(offered.last()) shouldBe true
    }

    @Test
    fun `A-3 same URL on two sources does not collapse and auto pick is by source`() {
        // Two sources wrap the same page: same relative URL, different
        // fichas. URL-only identity offered one and could choose the other.
        val offered = ManualSelectionPolicy.offer(
            candidates = listOf(
                option("misma/url", sourceId = 10L, similarity = 0.9),
                option("misma/url", sourceId = 20L, similarity = 0.8),
                option("misma/url", sourceId = 10L, similarity = 0.7),
            ),
            url = { it.url },
            sourceId = { it.sourceId },
            autoPick = 20L to "misma/url",
        )
        offered shouldHaveSize 2
        offered.map { it.candidate.sourceId } shouldContainExactly listOf(20L, 10L)
    }
}
