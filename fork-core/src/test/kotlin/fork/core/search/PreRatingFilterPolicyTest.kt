package fork.core.search

import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.util.concurrent.atomic.AtomicInteger

/**
 * Behavior tests for the pre-rating filter of the bulk-migration pipeline (the owner's
 * order, 2026-12-12): a search response runs through the fork.75 criterion — P6's
 * adaptive-quorum title filter with the description rescue — BEFORE any rating, so
 * what it discards is never rated (the engine rated full catalogues candidate by
 * candidate) and never fetched.
 *
 * Contracts pinned here, the same ones the search screen's rescue wire already obeys:
 *
 * - a source answering with its WHOLE catalogue filters down to the relevant titles
 *   (the fork.75 device test: with filter 21 hits, 0 irrelevant);
 * - a query with NO significant tokens never filters (the policy cannot decide);
 * - the rescue compares the ORIGINAL's synopsis with the candidate's (the migration
 *   pair rule, never the query against the description): a strong pair rescues a
 *   P6-dropped candidate and carries the pair score that saved it; a weak synopsis
 *   leaves it dropped;
 * - a blank synopsis on the library entry floors every pair at 0.0 — not ONE fetch;
 * - decided candidates (the description came with the response) pay no fetch; the
 *   undecided pay fetches only while the SHARED budget lasts — over-cap stays
 *   dropped — and with no fetcher or no budget the undecided simply stay dropped.
 */
class PreRatingFilterPolicyTest {

    private data class Ficha(val title: String, val description: String? = null)

    private fun titleOf(ficha: Ficha) = ficha.title
    private fun descriptionOf(ficha: Ficha) = ficha.description

    /** The owner's case: the SAME synopsis travels across sources even when the title does not. */
    private val titansDescription =
        "Siglos atrás, la humanidad fue casi exterminada por los titan y sobrevivió tras " +
            "muros gigantes. Cuando uno colosal los atraviesa, Eren Jaeger jura expulsarlos."

    /** An unrelated work's synopsis: strong words, different work — must never rescue. */
    private val basketballDescription =
        "Hanamichi Sakuragi, un estudiante problemático, descubre el baloncesto y la " +
            "disciplina del deporte en equipo del instituto Shohoku."

    /** The fork.75 device-test query: 4 significant tokens, so the adaptive quorum applies. */
    private val towerQuery = "el chico problematico de la torre magica"

    /**
     * A whole-catalogue answer: the two relevant survivors (the work's own title and a
     * title riding two whole-word hits) plus 98 irrelevants entering on ONE generic word
     * («chico»/«torre»/«magica») — the fork.75 device leak, one hit per title.
     */
    private fun bigCatalogue(): List<Ficha> {
        val irrelevant = (1..98).map { i ->
            when (i % 3) {
                0 -> Ficha("El Chico Arriba $i", basketballDescription)
                1 -> Ficha("La Torre Dorada $i", basketballDescription)
                else -> Ficha("Magica Academia $i", basketballDescription)
            }
        }
        return listOf(
            Ficha("El Chico Problemático de la Torre Mágica", titansDescription),
            Ficha("El Chico Problematico", titansDescription),
        ) + irrelevant
    }

    @Test
    fun `a whole catalogue filters down to the two relevant survivors`() = runTest {
        val outcome = PreRatingFilterPolicy.filter(
            query = towerQuery,
            candidates = bigCatalogue(),
            originalDescription = titansDescription,
            title = ::titleOf,
            description = ::descriptionOf,
        )
        outcome.relevant shouldHaveSize 2
        outcome.relevant.map { it.title } shouldContainExactly listOf(
            "El Chico Problemático de la Torre Mágica",
            "El Chico Problematico",
        )
        // Every irrelevant entry has a basketball synopsis: decided (it came with the
        // response), weak (different work) — no fetch was needed to drop them.
        outcome.rescued shouldBe emptyList()
    }

    @Test
    fun `a query with no significant tokens never filters`() = runTest {
        val candidates = listOf(
            Ficha("進撃の巨人", titansDescription),
            Ficha("Naruto", basketballDescription),
        )
        val outcome = PreRatingFilterPolicy.filter(
            query = "進撃の",
            candidates = candidates,
            originalDescription = titansDescription,
            title = ::titleOf,
            description = ::descriptionOf,
        )
        // «進撃の» is a 3-letter significant token at best — under the 4-letter bar the
        // query carries NO significant token, so the policy cannot decide: nothing is
        // discarded, whatever the titles look like.
        outcome.relevant.size shouldBe 2
        outcome.rescued shouldBe emptyList()
    }

    @Test
    fun `an exact-title candidate is always relevant`() = runTest {
        val outcome = PreRatingFilterPolicy.filter(
            query = towerQuery,
            candidates = listOf(Ficha("el chico problematico de la torre magica", titansDescription)),
            originalDescription = null,
            title = ::titleOf,
            description = ::descriptionOf,
        )
        // Accents, case and punctuation normalize away on both sides: the work's own
        // title never falls to the quorum.
        outcome.relevant.map { it.title } shouldContainExactly listOf(
            "el chico problematico de la torre magica",
        )
    }

    @Test
    fun `a strong synopsis rescues a P6-dropped candidate with the pair score that saved it`() = runTest {
        // The title shares nothing with the query — P6 drops it — but the description is
        // the original's own: the rescue keeps it, marked for review, never for bulk.
        val outcome = PreRatingFilterPolicy.filter(
            query = towerQuery,
            candidates = listOf(Ficha("El Guardian Final Del Sello", titansDescription)),
            originalDescription = titansDescription,
            title = ::titleOf,
            description = ::descriptionOf,
        )
        outcome.relevant shouldBe emptyList()
        outcome.rescued shouldHaveSize 1
        outcome.rescued.single().entry.title shouldBe "El Guardian Final Del Sello"
        // Identical synopses score 1.0.
        outcome.rescued.single().descriptionScore shouldBe 1.0
    }

    @Test
    fun `a reworded synopsis with shared proper names still rescues`() = runTest {
        val source = "Aria, la nueva aprendiz de la Torre de Ashmaka, descubre que " +
            "el sello de Velmor contiene al guardian milenario."
        val candidate = "La aprendiz Aria sube a la Torre de Ashmaka, donde el sello " +
            "de Velmor despierta al guardian que dormia bajo la ciudad."
        val outcome = PreRatingFilterPolicy.filter(
            query = towerQuery,
            candidates = listOf(Ficha("Magica Coleccion 7", candidate)),
            originalDescription = source,
            title = ::titleOf,
            description = ::descriptionOf,
        )
        outcome.rescued shouldHaveSize 1
        // The anchors floor (Aria, Ashmaka, Velmor) — MetadataMatcher-calibrated.
        outcome.rescued.single().descriptionScore shouldBe 0.9
    }

    @Test
    fun `a weak synopsis does not rescue`() = runTest {
        val outcome = PreRatingFilterPolicy.filter(
            query = towerQuery,
            candidates = listOf(Ficha("El Chico Arriba", basketballDescription)),
            originalDescription = titansDescription,
            title = ::titleOf,
            description = ::descriptionOf,
        )
        outcome.relevant shouldBe emptyList()
        // A different work's synopsis, decided for free — stays dropped.
        outcome.rescued shouldBe emptyList()
    }

    @Test
    fun `a blank synopsis on the library entry never fires a fetch`() = runTest {
        val fetches = AtomicInteger(0)
        val outcome = PreRatingFilterPolicy.filter(
            query = towerQuery,
            candidates = listOf(Ficha("El Chico Arriba")),
            originalDescription = "  ",
            title = ::titleOf,
            description = ::descriptionOf,
            fetchDescription = {
                fetches.incrementAndGet()
                titansDescription
            },
            fetchBudget = AtomicInteger(6),
        )
        outcome.rescued shouldBe emptyList()
        fetches.get() shouldBe 0
    }

    @Test
    fun `decided candidates pay no fetch`() = runTest {
        val fetches = AtomicInteger(0)
        val candidates = (1..20).map { Ficha("Irrelevante Numero $it", basketballDescription) }
        val outcome = PreRatingFilterPolicy.filter(
            query = towerQuery,
            candidates = candidates,
            originalDescription = titansDescription,
            title = ::titleOf,
            description = ::descriptionOf,
            fetchDescription = {
                fetches.incrementAndGet()
                titansDescription
            },
            fetchBudget = AtomicInteger(6),
        )
        // All 20 dropped candidates came with a description: the rescue decided them
        // for free, weak as they are.
        outcome.rescued shouldBe emptyList()
        fetches.get() shouldBe 0
    }

    @Test
    fun `undecided fetches respect the shared budget and over-cap candidates stay dropped`() = runTest {
        val fetches = AtomicInteger(0)
        val candidates = (1..10).map { Ficha("Irrelevante Numero $it") }
        val outcome = PreRatingFilterPolicy.filter(
            query = towerQuery,
            candidates = candidates,
            originalDescription = titansDescription,
            title = ::titleOf,
            description = ::descriptionOf,
            fetchDescription = { ficha ->
                fetches.incrementAndGet()
                // Only the first candidate hides the original's synopsis behind a fetch;
                // the others answer with nothing (failure/no detail support) — Undecided.
                if (ficha.title == "Irrelevante Numero 1") titansDescription else null
            },
            fetchBudget = AtomicInteger(6),
        )
        fetches.get() shouldBe 6
        // Only candidate 1 carried a rescuing description behind its fetch; candidates
        // 7-10 never paid a fetch — the shared budget had run out.
        outcome.rescued.map { it.entry.title } shouldContainExactly listOf("Irrelevante Numero 1")
    }

    @Test
    fun `no fetcher or no budget leaves the undecided dropped`() = runTest {
        val fetches = AtomicInteger(0)
        val fetcher: suspend (Ficha) -> String? = {
            fetches.incrementAndGet()
            titansDescription
        }

        // Fetcher without budget: the caller never wired a budget — no unlimited fan-out.
        PreRatingFilterPolicy.filter(
            query = towerQuery,
            candidates = listOf(Ficha("El Chico Arriba")),
            originalDescription = titansDescription,
            title = ::titleOf,
            description = ::descriptionOf,
            fetchDescription = fetcher,
        ).rescued shouldBe emptyList()

        // Budget without fetcher (the link repairer's engine call): the undecided stay
        // dropped, the P6 title filter still ran.
        PreRatingFilterPolicy.filter(
            query = towerQuery,
            candidates = listOf(Ficha("El Chico Arriba")),
            originalDescription = titansDescription,
            title = ::titleOf,
            description = ::descriptionOf,
            fetchBudget = AtomicInteger(6),
        ).rescued shouldBe emptyList()

        fetches.get() shouldBe 0
    }
}
