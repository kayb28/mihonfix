package fork.core.sources

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * Behavior tests of the installed-source inventory (the commission of
 * 2026-12-13: how many sources are really installed and active).
 */
class SourceInventoryTest {

    var nextId = 0
    private fun fact(lang: String, stub: Boolean = false) =
        SourceInventory.SourceFact((++nextId).toString(), lang, stub)

    @Test
    fun `counts installed and active per language`() {
        val report = SourceInventory.summarize(
            sources = listOf(fact("es"), fact("es"), fact("en"), fact("pt-BR")),
            enabledLanguages = setOf("es", "en"),
            disabledSourceIds = emptySet(),
        )
        report.installed shouldBe 4
        report.active shouldBe 3
        report.byLanguage shouldBe listOf(
            SourceInventory.LanguageCount("es", 2, 2),
            SourceInventory.LanguageCount("en", 1, 1),
            SourceInventory.LanguageCount("pt-BR", 1, 0),
        )
    }

    @Test
    fun `a disabled source is installed but not active`() {
        val report = SourceInventory.summarize(
            sources = listOf(fact("es"), fact("es")),
            enabledLanguages = setOf("es"),
            disabledSourceIds = setOf("2"),
        )
        report.installed shouldBe 2
        report.active shouldBe 1
    }

    @Test
    fun `the local source is never counted`() {
        val report = SourceInventory.summarize(
            sources = listOf(fact(""), fact("es")),
            enabledLanguages = setOf("es", ""),
            disabledSourceIds = emptySet(),
        )
        report.installed shouldBe 1
        report.active shouldBe 1
    }

    @Test
    fun `stubs are counted separately`() {
        val report = SourceInventory.summarize(
            sources = listOf(fact("es", stub = true), fact("es")),
            enabledLanguages = setOf("es"),
            disabledSourceIds = emptySet(),
        )
        report.stubs shouldBe 1
        report.installed shouldBe 2
    }

    @Test
    fun `empty input gives an empty report`() {
        val report = SourceInventory.summarize(emptyList(), emptySet(), emptySet())
        report.installed shouldBe 0
        report.active shouldBe 0
        report.byLanguage shouldBe emptyList()
    }
}
