package fork.core.sources

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * Tests of the text-chapter extraction policy: the known Madara container full of
 * prose (the BarManga shape — the owner's hybrid measured 73 and 146 paragraphs in
 * real text chapters), an image chapter (0 prose paragraphs there), login/challenge
 * pages whose short `<p>` text must not pass as a novel, a single giant paragraph
 * kept intact on its own page, and the pagination boundary: joining the pages must
 * reproduce the prose exactly, with no paragraph lost or duplicated.
 *
 * Exact counts below rest on the fixtures: [proseParagraph] is 97 characters, so a
 * page of [TextChapterExtractionPolicy.MAX_CHARS_PER_PAGE] (2000) characters holds
 * exactly 20 of them (20 × 97 + 19 × 2 separator characters = 1978; a 21st would
 * reach 2077).
 */
class TextChapterExtractionPolicyTest {

    private val proseParagraph =
        "El viento cruzaba el valle mientras la protagonista avanzaba en silencio hacia la ciudad perdida."

    private fun paragraphs(count: Int, text: String = proseParagraph): String =
        (1..count).joinToString("") { "<p>$text</p>" }

    @Test
    fun `tce_1 a BarManga-like container full of prose is extracted and paginated with exact counts`() {
        val html = """
            <html><body>
            <p>Inicio</p>
            <div id="chapter-video-frame">${paragraphs(70)}</div>
            <p>Capítulo anterior</p>
            </body></html>
        """.trimIndent()
        val extraction = TextChapterExtractionPolicy.extract(html)
        extraction.hasProse shouldBe true
        extraction.container shouldBe "chapter-video-frame"
        extraction.paragraphCount shouldBe 70
        extraction.charCount shouldBe 70 * proseParagraph.length
        extraction.pages.size shouldBe 4
        extraction.pages.map { it.split("\n\n").size } shouldBe listOf(20, 20, 20, 10)
        extraction.pages.map { it.length } shouldBe listOf(1978, 1978, 1978, 988)
    }

    @Test
    fun `tce_2 an image chapter with only navigation paragraphs has no prose`() {
        val html = """
            <html><body>
            <div class="reading-content">
            <img class="wp-manga-chapter-img" src="001.jpg">
            <img class="wp-manga-chapter-img" src="002.jpg">
            <img class="wp-manga-chapter-img" src="003.jpg">
            </div>
            <p>Anterior</p>
            <p>Siguiente</p>
            <p>Reportar</p>
            </body></html>
        """.trimIndent()
        val extraction = TextChapterExtractionPolicy.extract(html)
        extraction.hasProse shouldBe false
        extraction.pages shouldBe emptyList()
        extraction.container shouldBe null
        extraction.paragraphCount shouldBe 0
        extraction.charCount shouldBe 0
    }

    @Test
    fun `tce_3 an error login and challenge page does not pass as prose`() {
        val html = """
            <html><body>
            <p>Inicia sesión para seguir leyendo</p>
            <p>Verifica que no eres un robot</p>
            <p>Completa el desafío para continuar</p>
            <p>Error 404: la página que buscas no existe</p>
            </body></html>
        """.trimIndent()
        val extraction = TextChapterExtractionPolicy.extract(html)
        extraction.hasProse shouldBe false
        extraction.pages shouldBe emptyList()
        extraction.container shouldBe null
        // Only the 41-character error line reaches the substantive minimum; one
        // substantive paragraph is far below the generic bar on both counts.
        extraction.paragraphCount shouldBe 1
        extraction.charCount shouldBe 41
    }

    @Test
    fun `tce_4 a single giant paragraph is one single intact page`() {
        val giant = "El río bajaba crecido aquella noche y nadie en el pueblo se atrevía a cruzarlo. ".repeat(30).trim()
        val html = "<html><body><p>$giant</p></body></html>"
        val extraction = TextChapterExtractionPolicy.extract(html)
        extraction.hasProse shouldBe true
        extraction.container shouldBe null
        extraction.paragraphCount shouldBe 1
        extraction.charCount shouldBe giant.length
        extraction.pages shouldBe listOf(giant)
    }

    @Test
    fun `tce_5 joining the pages reproduces the whole prose with no paragraph lost or duplicated`() {
        val html = """
            <html><body>
            <div id="chapter-video-frame">${paragraphs(70)}</div>
            </body></html>
        """.trimIndent()
        val extraction = TextChapterExtractionPolicy.extract(html)
        extraction.pages.joinToString("\n\n") shouldBe (1..70).joinToString("\n\n") { proseParagraph }
        extraction.pages.flatMap { it.split("\n\n") } shouldBe List(70) { proseParagraph }
        extraction.pages.all { it.length <= TextChapterExtractionPolicy.MAX_CHARS_PER_PAGE } shouldBe true
    }

    @Test
    fun `tce_6 the generic path extracts a document with enough prose and no known container`() {
        val longParagraph =
            "La caravana tardó tres días en cruzar el desierto y cada noche, junto al fuego, " +
                "el anciano contaba una parte distinta de la historia del reino que habían dejado atrás."
        val html = "<html><body>${paragraphs(12, longParagraph)}</body></html>"
        val extraction = TextChapterExtractionPolicy.extract(html)
        extraction.hasProse shouldBe true
        extraction.container shouldBe null
        extraction.paragraphCount shouldBe 12
        extraction.charCount shouldBe 12 * longParagraph.length
        extraction.pages.map { it.split("\n\n").size } shouldBe listOf(11, 1)
    }

    @Test
    fun `tce_7 a known container below its thresholds yields no prose and the rest of the page is never used`() {
        // The 20 long paragraphs OUTSIDE the container would pass the generic bar;
        // with a known container present, prose comes only from inside it.
        val longParagraph =
            "La caravana tardó tres días en cruzar el desierto y cada noche, junto al fuego, " +
                "el anciano contaba una parte distinta de la historia del reino que habían dejado atrás."
        val html = """
            <html><body>
            ${paragraphs(20, longParagraph)}
            <div id="chapter-video-frame">${paragraphs(4)}</div>
            </body></html>
        """.trimIndent()
        val extraction = TextChapterExtractionPolicy.extract(html)
        extraction.hasProse shouldBe false
        extraction.pages shouldBe emptyList()
        extraction.container shouldBe "chapter-video-frame"
        extraction.paragraphCount shouldBe 4
        extraction.charCount shouldBe 4 * proseParagraph.length
    }

    @Test
    fun `tce_8 script and style content is not prose`() {
        val scripted = "<script>${paragraphs(20)}</script><style>${paragraphs(20)}</style>"
        val html = """
            <html><body>
            $scripted
            <div id="chapter-video-frame">${paragraphs(6)}</div>
            </body></html>
        """.trimIndent()
        val extraction = TextChapterExtractionPolicy.extract(html)
        extraction.hasProse shouldBe true
        extraction.container shouldBe "chapter-video-frame"
        extraction.paragraphCount shouldBe 6
        extraction.charCount shouldBe 6 * proseParagraph.length
        extraction.pages.size shouldBe 1
    }
}
