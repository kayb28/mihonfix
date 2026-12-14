package fork.core.search

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * The owner's case (2026-12-14): «El Despertar de la Espada. Viento y Nubes»
 * must leave as a query the site search can answer — every word verbatim,
 * no punctuation glued to any of them.
 */
class SearchQueryPolicyTest {

    @Test
    fun `a glued period is stripped from the word it rode on`() {
        SearchQueryPolicy.clean("El Despertar de la Espada. Viento y Nubes") shouldBe
            "El Despertar de la Espada Viento y Nubes"
    }

    @Test
    fun `the middle dot the sources spell the same title with is stripped too`() {
        SearchQueryPolicy.clean("El Despertar de la Espada · Viento y Nubes") shouldBe
            "El Despertar de la Espada Viento y Nubes"
    }

    @Test
    fun `colons and hyphens become word separators`() {
        SearchQueryPolicy.clean("Re:Zero - Empezando de nuevo") shouldBe "Re Zero Empezando de nuevo"
    }

    @Test
    fun `letters digits and accents survive untouched`() {
        SearchQueryPolicy.clean("Pokémon 2 ¡Atrápalos ya!") shouldBe "Pokémon 2 Atrápalos ya"
    }

    @Test
    fun `whitespace runs collapse and the ends are trimmed`() {
        SearchQueryPolicy.clean("  Una   pieza  ") shouldBe "Una pieza"
    }

    @Test
    fun `a title of pure punctuation falls back to the raw title`() {
        SearchQueryPolicy.clean("...") shouldBe "..."
    }

    @Test
    fun `an already clean title passes through unchanged`() {
        SearchQueryPolicy.clean("El Despertar de la Espada") shouldBe "El Despertar de la Espada"
    }
}
