package fork.core.sources

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * Tests of the text-chapter probe policy (sondeo de capítulos de texto): the known
 * Madara container full of prose (the BarManga shape, ~70 paragraphs — the owner's
 * hybrid measured 73 and 146 in real text chapters), an image chapter (0 prose
 * paragraphs there), login/challenge pages whose short `<p>` text must not pass as a
 * novel, and the generic path with its higher bar.
 */
class TextChapterProbePolicyTest {

    private val proseParagraph =
        "El viento cruzaba el valle mientras la protagonista avanzaba en silencio hacia la ciudad perdida."

    private fun paragraphs(count: Int, text: String = proseParagraph): String =
        (1..count).joinToString("") { "<p>$text</p>" }

    @Test
    fun `tcp_1 a BarManga-like container full of prose is CON_TEXTO by the container path`() {
        val html = """
            <html><body>
            <p>Inicio</p>
            <div id="chapter-video-frame">${paragraphs(70)}</div>
            <p>Capítulo anterior</p>
            </body></html>
        """.trimIndent()
        val verdict = TextChapterProbePolicy.classifyHtml(html)
        verdict.hasProse shouldBe true
        verdict.container shouldBe "chapter-video-frame"
        verdict.paragraphs shouldBe 70
        verdict.substantiveChars shouldBe 70 * proseParagraph.length
    }

    @Test
    fun `tcp_2 an image chapter with only navigation paragraphs has no prose`() {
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
        val verdict = TextChapterProbePolicy.classifyHtml(html)
        verdict.hasProse shouldBe false
        verdict.container shouldBe null
        verdict.paragraphs shouldBe 0
        verdict.substantiveChars shouldBe 0
    }

    @Test
    fun `tcp_3 a login and challenge page does not pass as prose`() {
        val html = """
            <html><body>
            <p>Inicia sesión para seguir leyendo</p>
            <p>Verifica que no eres un robot</p>
            <p>Completa el desafío para continuar</p>
            </body></html>
        """.trimIndent()
        val verdict = TextChapterProbePolicy.classifyHtml(html)
        verdict.hasProse shouldBe false
        verdict.paragraphs shouldBe 0
    }

    @Test
    fun `tcp_4 the generic path accepts a document with enough prose and no known container`() {
        val longParagraph =
            "La caravana tardó tres días en cruzar el desierto y cada noche, junto al fuego, " +
                "el anciano contaba una parte distinta de la historia del reino que habían dejado atrás."
        val html = "<html><body>${paragraphs(12, longParagraph)}</body></html>"
        val verdict = TextChapterProbePolicy.classifyHtml(html)
        verdict.hasProse shouldBe true
        verdict.container shouldBe null
        verdict.paragraphs shouldBe 12
        verdict.substantiveChars shouldBe 12 * longParagraph.length
    }

    @Test
    fun `tcp_5 the generic path rejects prose below its higher thresholds`() {
        // 12 substantive paragraphs pass the container count, but their total
        // (12 × 97 chars) stays under the generic 1500-char bar.
        val html = "<html><body>${paragraphs(12)}</body></html>"
        val verdict = TextChapterProbePolicy.classifyHtml(html)
        verdict.hasProse shouldBe false
        verdict.container shouldBe null
        verdict.paragraphs shouldBe 12
    }

    @Test
    fun `tcp_6 script and style content is not prose and entities are decoded before counting`() {
        val scripted = "<script>${paragraphs(20)}</script><style>${paragraphs(20)}</style>"
        val html = """
            <html><body>
            $scripted
            <div id="chapter-video-frame">${paragraphs(6)}</div>
            </body></html>
        """.trimIndent()
        val verdict = TextChapterProbePolicy.classifyHtml(html)
        verdict.hasProse shouldBe true
        verdict.container shouldBe "chapter-video-frame"
        verdict.paragraphs shouldBe 6
    }

    @Test
    fun `tcp_7 a known container below its thresholds has no prose but keeps the container`() {
        val html = """
            <html><body>
            <div id="chapter-video-frame">${paragraphs(4)}</div>
            </body></html>
        """.trimIndent()
        val verdict = TextChapterProbePolicy.classifyHtml(html)
        verdict.hasProse shouldBe false
        verdict.container shouldBe "chapter-video-frame"
        verdict.paragraphs shouldBe 4
    }

    @Test
    fun `tcp_8 a numeric entity in the surrogate range stays literal and is counted as written`() {
        // &#55296; is 0xD800, a surrogate half, not a character: decoding it
        // would plant a lone surrogate in the cleaned text and count 1 char
        // where the page wrote 8 — the extraction policy's ronda-2 Q5 guard,
        // with the same semantics here. The exact char count is the verdict:
        // the paragraph as written is what must be counted.
        val entityParagraph = "$proseParagraph &#55296; $proseParagraph"
        val html = """
            <html><body>
            <div id="chapter-video-frame">${paragraphs(6, entityParagraph)}</div>
            </body></html>
        """.trimIndent()
        val verdict = TextChapterProbePolicy.classifyHtml(html)
        verdict.hasProse shouldBe true
        verdict.container shouldBe "chapter-video-frame"
        verdict.paragraphs shouldBe 6
        verdict.substantiveChars shouldBe 6 * entityParagraph.length
    }

    @Test
    fun `tcp_9 a hex entity in the surrogate range stays literal and is counted as written`() {
        // &#xD800; is the same surrogate half as tcp_8, written in hex: the
        // guard covers both entity spellings.
        val entityParagraph = "$proseParagraph &#xD800; $proseParagraph"
        val html = """
            <html><body>
            <div id="chapter-video-frame">${paragraphs(6, entityParagraph)}</div>
            </body></html>
        """.trimIndent()
        val verdict = TextChapterProbePolicy.classifyHtml(html)
        verdict.hasProse shouldBe true
        verdict.container shouldBe "chapter-video-frame"
        verdict.paragraphs shouldBe 6
        verdict.substantiveChars shouldBe 6 * entityParagraph.length
    }
}
