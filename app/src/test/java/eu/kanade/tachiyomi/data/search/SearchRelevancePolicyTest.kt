package eu.kanade.tachiyomi.data.search

import fork.core.search.SearchRelevancePolicy
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * P6 serie roja (evidence/p6-search-red — ORDEN CONSOLIDADA ÚNICA Prioridad 6,
 * ORDEN COMPLEMENTARIA §1): the relevance filter contract — a source answering a
 * query with its WHOLE catalogue gets filtered down to the matching titles, while
 * sane sources keep every result (V12: sin falsos negativos). The tolerance: tokens
 * shorter than [SearchRelevancePolicy.MIN_TOKEN_LENGTH] are stopwords that never
 * decide, accents and thousand-dot numbers normalize away, and a query with NO
 * significant tokens (or a blank title query) never filters.
 */
class SearchRelevancePolicyTest {

    // ------------------------------------------------- significant tokens

    @Test
    fun `the query's significant tokens drop stopwords, accents and thousand dots`() {
        SearchRelevancePolicy.significantTokens("Subiendo de Nivel 10.000 años en el futuro")
            .shouldContainExactly(listOf("subiendo", "nivel", "10000", "años", "futuro"))
    }

    @Test
    fun `accents normalize away on both sides`() {
        SearchRelevancePolicy.significantTokens("Ángel Densetsu").shouldContainExactly(listOf("angel", "densetsu"))
    }

    // ------------------------------------------------- relevance (tolerant: AT LEAST ONE token)

    @Test
    fun `a title containing AT LEAST ONE significant token stays - no false negatives on sane sources`() {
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
