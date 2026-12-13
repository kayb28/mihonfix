package fork.core.library

import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * Behavior tests for the library duplicates detector (fork.80, the commission
 * of 2026-12-13): grouping by the linguistic normalization the owner pinned
 * (lowercase, accents stripped, punctuation gone, spaces collapsed) and the
 * three signals in strength order — description match (confirmed, different
 * titles), same source + title (near-certain), title alone («same title,
 * verify», the owner's real «God Of War» case: two works under one name).
 * Read-only: nothing is removed here — the strict rule (nothing deleted
 * without the owner's touch and confirmation) is the screen's business.
 */
class LibraryDuplicatesPolicyTest {

    private fun entry(
        id: Long,
        title: String,
        source: Long = 1,
        description: String? = null,
        chapterCount: Int = 0,
    ) = LibraryDuplicatesPolicy.Entry(
        mangaId = id,
        title = title,
        sourceId = source,
        description = description,
        chapterCount = chapterCount,
    )

    private fun groupsOf(vararg entries: LibraryDuplicatesPolicy.Entry) =
        LibraryDuplicatesPolicy.groups(entries.toList())

    @Test
    fun `the owner's normalization case - two spellings of one title are ONE group`() {
        // «Sacerdote catastrófico» and «Sacerdote catastrofico»: accent + case
        // + punctuation gone — one title-only group (flagged «verify»). Different
        // sources, so no stronger signal applies.
        val groups = groupsOf(
            entry(1, "Sacerdote catastrófico", source = 1),
            entry(2, "Sacerdote catastrofico", source = 2),
            entry(3, "Otra obra distinta"),
        )
        groups shouldHaveSize 1
        val group = groups.first()
        group.signal shouldBe LibraryDuplicatesPolicy.Signal.TITLE
        group.needsVerification shouldBe true
        group.entries.map { it.mangaId } shouldContainExactly listOf(1L, 2L)
    }

    @Test
    fun `signal 1 - identical normalized description confirms the duplicate even with different titles`() {
        // The commission's exact case: «Soy un genio invencible» and «Invincible
        // Xueba System» share the synopsis (≥ 40 useful chars) — CONFIRMED
        // duplicate, no verify flag.
        val synopsis = "Han Qingshan renace en el cuerpo de un estudiante mediocre de " +
            "la academia Beihan con el sistema Invincible Xueba: cada tarea le concede " +
            "un poder absoluto, y la secta que lo expulsó lo recordará."
        val groups = groupsOf(
            entry(1, "Soy un genio invencible", source = 1, description = synopsis),
            entry(2, "Invincible Xueba System", source = 2, description = synopsis),
            entry(3, "Otra obra", source = 3, description = "Sinopsis corta."),
        )
        groups shouldHaveSize 1
        val group = groups.first()
        group.signal shouldBe LibraryDuplicatesPolicy.Signal.DESCRIPTION
        group.needsVerification shouldBe false
        group.entries.map { it.mangaId } shouldContainExactly listOf(1L, 2L)
    }

    @Test
    fun `a short description never confirms - two words are not evidence`() {
        // Both carry «one shot» (2 chars after normalization): too short — the
        // entries are NOT grouped by description; the normalized titles differ,
        // so no group at all.
        val groups = groupsOf(
            entry(1, "Título A", description = "one shot"),
            entry(2, "Título B", description = "one shot"),
        )
        groups shouldHaveSize 0
    }

    @Test
    fun `signal 3 - same source plus same title is a near-certain group, stronger than title alone`() {
        // Two copies of the same title from the SAME source, BOTH with a
        // comparable (long) description — fork.81: «near-certain» now needs the
        // description comparison to have been possible in every copy. Distinct
        // synopses: identical ones would be signal 1 (DESCRIPTION). See the
        // asymmetric cases below: without comparable sheets, it degrades.
        val groups = groupsOf(
            entry(
                1,
                "God Of War",
                source = 10,
                description = "Un dios de la guerra reencarna en un mortal para reclamar su trono " +
                    "entre clanes que juraron su muerte mientras el imperio se desmorona.",
            ),
            entry(
                2,
                "GOD OF WAR",
                source = 10,
                description = "Un empresario renace en un mundo de fantasía y funda un imperio " +
                    "con las manos desnudas mientras los reinos se rinden a su paso.",
            ),
        )
        groups shouldHaveSize 1
        groups.first().signal shouldBe LibraryDuplicatesPolicy.Signal.SAME_SOURCE_TITLE
        groups.first().needsVerification shouldBe false
    }

    @Test
    fun `fork 81 correction 4 - same title, one sheet without a description is NEVER confirmed`() {
        // The owner's reported bug (2026-12-13): two DIFFERENT works under one
        // name, one sheet with a synopsis and one without it (source error).
        // It fell as a near-certain duplicate. The rule now: same title with no
        // comparable description in BOTH copies = «same title, verify» — never
        // confirmed, whatever the source says.
        val groups = groupsOf(
            entry(
                1,
                "God Of War",
                source = 10,
                description = "Un dios de la guerra reencarna en un mortal para reclamar su trono " +
                    "entre clanes que juraron su muerte mientras el imperio se desmorona.",
            ),
            entry(
                2,
                "God of war",
                source = 20,
                description = null,
            ),
        )
        groups shouldHaveSize 1
        val group = groups.first()
        group.signal shouldBe LibraryDuplicatesPolicy.Signal.TITLE
        group.needsVerification shouldBe true
    }

    @Test
    fun `fork 81 correction 4 - same SOURCE too, description missing on either side degrades to verify`() {
        // Even the same source: a synopsis missing on either copy means the
        // sheets were never compared — «same title, verify», not «near-certain».
        val groups = groupsOf(
            entry(
                1,
                "Sacerdote catastrófico",
                source = 7,
                description = "Un sacerdote invoca lo que no debía y despierta algo que llevaba siglos durmiendo.",
            ),
            entry(
                2,
                "Sacerdote catastrofico",
                source = 7,
                description = null,
            ),
        )
        groups shouldHaveSize 1
        val group = groups.first()
        group.signal shouldBe LibraryDuplicatesPolicy.Signal.TITLE
        group.needsVerification shouldBe true
    }

    @Test
    fun `the owner's real case - same title, two DIFFERENT works, different sources`() {
        // «God Of War» saved from two different sources: title-only group —
        // suspicion, not certainty: flagged «same title, verify» so the screen
        // shows cover and short description to tell them apart.
        val groups = groupsOf(
            entry(1, "God Of War", source = 10, description = "Un dios de la guerra reencarna en un mortal."),
            entry(2, "God of war", source = 20, description = "Un empresario renace en un mundo de fantasía."),
        )
        groups shouldHaveSize 1
        val group = groups.first()
        group.signal shouldBe LibraryDuplicatesPolicy.Signal.TITLE
        group.needsVerification shouldBe true
    }

    @Test
    fun `the strongest signal wins the report - description beats title for the same pair`() {
        // Same pair matches by BOTH description and title: the report keeps
        // the description group (confirmed) and the title-only twin of that
        // same pair carries nothing new — reported once, strongest signal.
        val synopsis = "Dos hermanas heredan la espada del dragón y deben elegir entre " +
            "el trono y la venganza mientras el imperio se desmorona a su alrededor."
        val groups = groupsOf(
            entry(1, "La espada del dragón", source = 1, description = synopsis),
            entry(2, "La espada del dragon", source = 2, description = synopsis),
        )
        groups shouldHaveSize 1
        groups.first().signal shouldBe LibraryDuplicatesPolicy.Signal.DESCRIPTION
    }

    @Test
    fun `a library with no twins reports no groups and a big one does not loop pairs`() {
        // No duplicates: nothing. (And the grouping is key-based: ~2689 titles
        // never become ~3.6M pairwise comparisons.)
        groupsOf(entry(1, "Único A"), entry(2, "Único B"), entry(3, "Tercero")) shouldHaveSize 0

        // The owner's library size, one real duplicate pair: exactly one group,
        // the scan stays linear (keyed by normalized title). fork.81: the pair
        // carries comparable (long, distinct) descriptions — without them the
        // same-source pair would degrade to «same title, verify».
        val big = (1..2688).map {
            entry(
                it.toLong(),
                "Obra número $it",
                source = 5,
                chapterCount = it,
                description = "La saga número $it del catálogo: un clásico de la numeración " +
                    "que abre la serie y define el tono de toda la colección.",
            )
        }
        val withPair = big + entry(
            2689,
            "Obra número 1",
            source = 5,
            chapterCount = 7,
            description = "La primera entrega de la numeración, la que funda el tono de la saga " +
                "y la referencia de todas las que siguieron después.",
        )
        val groups = LibraryDuplicatesPolicy.groups(withPair)
        groups shouldHaveSize 1
        groups.first().signal shouldBe LibraryDuplicatesPolicy.Signal.SAME_SOURCE_TITLE
        groups.first().entries shouldHaveSize 2
        // El total de capítulos viaja con cada copia tal como estaba guardado.
        groups.first().entries.map { it.chapterCount } shouldContainExactly listOf(1, 7)
    }
}
