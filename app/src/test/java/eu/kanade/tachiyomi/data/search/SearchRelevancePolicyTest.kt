package eu.kanade.tachiyomi.data.search

import fork.core.search.SearchRelevancePolicy
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * P6 serie roja (evidence/p6-search-red — ORDEN CONSOLIDADA ÚNICA Prioridad 6,
 * ORDEN COMPLEMENTARIA §1): the relevance filter contract — a source answering a
 * query with its WHOLE catalogue gets filtered down to the matching titles, while
 * sane sources keep every result (V12: sin falsos negativos). The tolerance,
 * tightened after the fork.73 device test (2026-12-12: the migration search kept
 * 8 irrelevant results): a title stays when it carries AT LEAST ONE significant
 * token AS A WHOLE WORD (tokens shorter than
 * [SearchRelevancePolicy.MIN_TOKEN_LENGTH] are stopwords that never decide,
 * mid-word fragments no longer hit), accents and thousand-dot numbers normalize
 * away, and a query with NO significant tokens (or a blank title query) never
 * filters.
 *
 * The fork.75 device test (2026-12-11, «El chico problemático de la torre mágica»:
 * 19 irrelevant titles entered on ONE generic whole word) raised the ADAPTIVE
 * QUORUM — a CONTRACT CHANGE for queries with ≥ 3 significant tokens: one generic
 * hit no longer keeps a title there; it takes two whole-word hits, or one hit on a
 * distinctive [SearchRelevancePolicy.DISTINCTIVE_TOKEN_LENGTH]+-letter token.
 * Queries of 1–2 tokens keep the one-hit rule. No existing test depended on the
 * 1-hit rule with a ≥3-token query (all use ≤ 2 significant tokens), so nothing
 * had to change — the new tests below pin the new contract.
 */
class SearchRelevancePolicyTest {

    // ------------------------------------------------- significant tokens

    @Test
    fun `the query's significant tokens drop stopwords, accents and thousand dots`() {
        SearchRelevancePolicy.significantTokens("Subiendo de Nivel 10.000 años en el futuro")
            .shouldContainExactly(listOf("subiendo", "nivel", "10000", "anos", "futuro"))
    }

    @Test
    fun `accents normalize away on both sides`() {
        SearchRelevancePolicy.significantTokens("Ángel Densetsu").shouldContainExactly(listOf("angel", "densetsu"))
    }

    // ------------------------------------ relevance (tolerant: AT LEAST ONE token as a WHOLE WORD)

    @Test
    fun `a title carrying AT LEAST ONE significant token as a whole word stays - no false negatives on sane sources`() {
        SearchRelevancePolicy.isRelevant("naruto shippuden", "Boruto: Naruto Next Generations") shouldBe true
        SearchRelevancePolicy.isRelevant("nivel 10000", "Subiendo de Nivel 10.000 años en el futuro") shouldBe true
    }

    @Test
    fun `a title matching NO significant token is discarded - the whole-catalogue answer filters down`() {
        SearchRelevancePolicy.isRelevant("nivel 10000", "Berserk of Gluttony") shouldBe false
        SearchRelevancePolicy.isRelevant("one piece", "Aqua Man Adventures") shouldBe false
    }

    @Test
    fun `punctuation on the title side does not save or kill a match`() {
        SearchRelevancePolicy.isRelevant("título", "Título - Capítulo 12") shouldBe true
    }

    // ------------------------------ the fork.73 device-test leak, closed (whole word)

    @Test
    fun `a MID-WORD fragment of a query token no longer keeps a title - the substring leak`() {
        // fork.58 kept these: the token only needed to appear ANYWHERE.
        // «one» inside «stone», «black» inside «blackout», «piece» inside «masterpiece».
        SearchRelevancePolicy.isRelevant("one piece", "Stone Ocean") shouldBe false
        SearchRelevancePolicy.isRelevant("black clover", "Blackout Rising") shouldBe false
        SearchRelevancePolicy.isRelevant("one piece", "Masterpiece Theater") shouldBe false
        // A title that CONCATENATES the query words without any separator does not
        // carry the word either — the known trade-off of the whole-word rule: rare in
        // display titles, every discard auditable in logcat «SearchFilter:», and the
        // repair/migration engines search DIRECT with their own scoring (R10), so the
        // work stays findable even if one such source row is filtered.
        SearchRelevancePolicy.isRelevant("hunter x hunter", "HunterXHunter") shouldBe false
    }

    @Test
    fun `a 3-letter shared word no longer decides on its own - the fork-73 migration survivor class`() {
        // The device test (fork.73, 2026-12-12): the migration search still kept 8
        // irrelevant results — «One Punch Man» survived a «one piece» query on the
        // 3-letter «one», and any «the …» query kept whole shelves of «The …» titles.
        SearchRelevancePolicy.isRelevant("one piece", "One Punch Man") shouldBe false
        SearchRelevancePolicy.isRelevant("the gamer", "The God of High School") shouldBe false
    }

    @Test
    fun `the relevant title still matches - whole word, mixed scripts and CJK keep the V12 tolerance`() {
        // The word the title really shares, ≥ 4 letters, delimited: stays.
        SearchRelevancePolicy.isRelevant("one piece", "One Piece — Vol. 1") shouldBe true
        SearchRelevancePolicy.isRelevant("one punch man", "One Punch Man") shouldBe true
        SearchRelevancePolicy.isRelevant("the beginning after the end", "The Beginning After the End") shouldBe true
        // Mixed script: «naruto» delimited by the space and by 'ナ' — stays.
        SearchRelevancePolicy.isRelevant("naruto", "NARUTO-ナルト") shouldBe true
        // No word boundaries in CJK: the kanji name still hits inside a longer CJK title.
        SearchRelevancePolicy.isRelevant("進撃の巨人", "進撃の巨人 (Shingeki no Kyojin)") shouldBe true
        SearchRelevancePolicy.isRelevant("進撃の巨人", "新進撃の巨人") shouldBe true
    }

    @Test
    fun `a query left with NO significant tokens by the 4-letter bar never filters`() {
        // «the» and «man» were significant at 3 letters; at 4 the query cannot decide.
        SearchRelevancePolicy.isRelevant("the man", "Anything At All") shouldBe true
    }

    // ------------------- the fork.75 device-test leak, closed (ADAPTIVE QUORUM)

    @Test
    fun `a 4-token query no longer keeps a title on ONE generic whole word - the fork-75 device test`() {
        // fork.74 on device (2026-12-11): the migration search for «El chico problemático
        // de la torre mágica» kept 19 irrelevant titles riding ONE generic word
        // («chico» ×16, «torre» ×2, «magica» ×1) — with FOUR significant tokens one
        // generic hit no longer decides: «El Chico De Arriba» only carries «chico»
        // (5 letters, generic-sized), so it DROPS.
        SearchRelevancePolicy.isRelevant(
            "El chico problemático de la torre mágica",
            "El Chico De Arriba",
        ) shouldBe false
        // Two whole-word hits keep the title («torre» + «magica»)...
        SearchRelevancePolicy.isRelevant("El chico problemático de la torre mágica", "La Torre Magica") shouldBe true
        // …and the work's own title, carrying all four, of course stays.
        SearchRelevancePolicy.isRelevant(
            "El chico problemático de la torre mágica",
            "El chico problemático de la torre mágica",
        ) shouldBe true
        // The 3-token boundary behaves the same: one generic hit is not enough.
        SearchRelevancePolicy.isRelevant("chico torre magica", "El Chico De Arriba") shouldBe false
        SearchRelevancePolicy.isRelevant("chico torre magica", "La Torre Magica") shouldBe true
    }

    @Test
    fun `ONE hit on a distinctive 7-plus-letter token still keeps the title - problematico`() {
        // «problematico» (12 letters) let ZERO false titles through in the device test:
        // a token that names the work decides alone even under the quorum.
        SearchRelevancePolicy.isRelevant("El chico problemático de la torre mágica", "Problematico") shouldBe true
        // «magica» (6 letters) is generic-sized — one letter short of distinctive, and
        // it does NOT decide alone under a ≥3-token query.
        SearchRelevancePolicy.isRelevant("El chico problemático de la torre mágica", "Magica") shouldBe false
    }

    @Test
    fun `a 2-token query keeps needing just ONE hit and a 1-token query is unchanged`() {
        // The quorum only rises with the query's evidence: below
        // [SearchRelevancePolicy.QUORUM_TOKENS] the one-hit rule stands.
        SearchRelevancePolicy.isRelevant("chico magica", "Magica") shouldBe true
        SearchRelevancePolicy.isRelevant("black clover", "Black Rock Shooter") shouldBe true
        SearchRelevancePolicy.isRelevant("magica", "Magica") shouldBe true
        SearchRelevancePolicy.isRelevant("chico", "El Chico De Arriba") shouldBe true
    }

    // ------------------------------------------------- never deciding on nothing

    @Test
    fun `a query with NO significant tokens never filters - the policy cannot decide`() {
        SearchRelevancePolicy.isRelevant("de la el", "Anything At All") shouldBe true
        SearchRelevancePolicy.isRelevant("   ", "Anything At All") shouldBe true
    }

    @Test
    fun `a blank title cannot match a real query`() {
        SearchRelevancePolicy.isRelevant("naruto", "") shouldBe false
        SearchRelevancePolicy.isRelevant("naruto", "   ") shouldBe false
    }
}
