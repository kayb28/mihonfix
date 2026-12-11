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
