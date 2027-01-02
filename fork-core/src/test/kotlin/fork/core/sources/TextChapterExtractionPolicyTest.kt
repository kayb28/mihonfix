package fork.core.sources

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * Tests of the text-chapter extraction policy: the known Madara container full of
 * prose (the BarManga shape — the owner's hybrid measured 73 and 146 paragraphs in
 * real text chapters), the known Ragna Scans container identified by class with
 * the page furniture left outside it, an image chapter (0 prose paragraphs there), login/challenge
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

    @Test
    fun `tce_9 a Ragna-like class container is extracted alone and the furniture outside stays out`() {
        // The shape measured on Ragna Scans: the prose lives in a div identified by
        // CLASS, and outside it sit an adblock notice, a comment box and a footer —
        // four paragraphs of 90–111 characters each, substantive by the generic
        // path's own bar. The exact counts below (30 paragraphs, 30 × 97 characters,
        // pages of 20 and 10) only hold if prose comes from the container alone:
        // the generic path would count 34 paragraphs and 400 more characters.
        val adblock =
            "<p>Desactiva tu bloqueador de anuncios para seguir apoyando al sitio y disfrutar de la lectura sin interrupciones.</p>"
        val comments =
            "<div class=\"comments\">" +
                "<p>Gracias por el capitulo, esta novela es de lo mejor que he leido en todo el anio, sigan asi.</p>" +
                "<p>El protagonista por fin hizo lo que todos estabamos esperando desde hace veinte capitulos.</p>" +
                "</div>"
        val footer =
            "<p>Todos los derechos reservados, queda prohibida la reproduccion total o parcial de este contenido publicado.</p>"
        val html = """
            <html><body>
            $adblock
            <div class="novela-content">${paragraphs(29)}<div class="inner">${paragraphs(1)}</div></div>
            $comments
            $footer
            </body></html>
        """.trimIndent()
        val extraction = TextChapterExtractionPolicy.extract(html)
        extraction.hasProse shouldBe true
        extraction.container shouldBe "novela-content"
        extraction.paragraphCount shouldBe 30
        extraction.charCount shouldBe 30 * proseParagraph.length
        extraction.pages.size shouldBe 2
        extraction.pages.map { it.split("\n\n").size } shouldBe listOf(20, 10)
        extraction.pages.map { it.length } shouldBe listOf(1978, 988)
        val joined = extraction.pages.joinToString("\n\n")
        joined.contains("bloqueador") shouldBe false
        joined.contains("capitulo, esta novela") shouldBe false
        joined.contains("derechos reservados") shouldBe false
    }

    @Test
    fun `tce_10 the known class counts among other classes and with single quotes`() {
        val amongOthers = """
            <html><body>
            <div class="chapter novela-content wide">${paragraphs(6)}</div>
            </body></html>
        """.trimIndent()
        val fromAmongOthers = TextChapterExtractionPolicy.extract(amongOthers)
        fromAmongOthers.hasProse shouldBe true
        fromAmongOthers.container shouldBe "novela-content"
        fromAmongOthers.paragraphCount shouldBe 6
        fromAmongOthers.charCount shouldBe 6 * proseParagraph.length

        val singleQuoted = "<html><body><div class='novela-content'>${paragraphs(6)}</div></body></html>"
        val fromSingleQuoted = TextChapterExtractionPolicy.extract(singleQuoted)
        fromSingleQuoted.hasProse shouldBe true
        fromSingleQuoted.container shouldBe "novela-content"
        fromSingleQuoted.paragraphCount shouldBe 6
        fromSingleQuoted.charCount shouldBe 6 * proseParagraph.length
    }

    @Test
    fun `tce_11 a similar but different class does not trigger the known container`() {
        val html = """
            <html><body>
            <div class="novela-content-extra">${paragraphs(4)}</div>
            </body></html>
        """.trimIndent()
        val extraction = TextChapterExtractionPolicy.extract(html)
        extraction.container shouldBe null
        extraction.hasProse shouldBe false
        extraction.pages shouldBe emptyList()
        // The generic path judged the whole document: the 4 paragraphs are counted
        // there, below its bar — they were not rescued by a container match.
        extraction.paragraphCount shouldBe 4
        extraction.charCount shouldBe 4 * proseParagraph.length
    }

    @Test
    fun `tce_12 without the known class the generic path judges the document as before`() {
        val longParagraph =
            "La caravana tardó tres días en cruzar el desierto y cada noche, junto al fuego, " +
                "el anciano contaba una parte distinta de la historia del reino que habían dejado atrás."
        val html = """
            <html><body>
            <div class="reading-content">${paragraphs(12, longParagraph)}</div>
            </body></html>
        """.trimIndent()
        val extraction = TextChapterExtractionPolicy.extract(html)
        extraction.hasProse shouldBe true
        extraction.container shouldBe null
        extraction.paragraphCount shouldBe 12
        extraction.charCount shouldBe 12 * longParagraph.length
    }

    @Test
    fun `tce_13 with both known containers the id container wins over the class container`() {
        // Declaration order, not document order: the class container comes FIRST
        // here and still loses — the id container is the originally verified one.
        val html = """
            <html><body>
            <div class="novela-content">${paragraphs(6)}</div>
            <div id="chapter-video-frame">${paragraphs(8)}</div>
            </body></html>
        """.trimIndent()
        val extraction = TextChapterExtractionPolicy.extract(html)
        extraction.hasProse shouldBe true
        extraction.container shouldBe "chapter-video-frame"
        extraction.paragraphCount shouldBe 8
        extraction.charCount shouldBe 8 * proseParagraph.length
    }

    @Test
    fun `tce_14 data-id and data-class attributes do not trigger the known containers`() {
        // The attribute NAME must be a real id/class attribute: a data-* attribute
        // whose name merely ends in id or class is page furniture, not the container.
        val html = """
            <html><body>
            <div data-id="chapter-video-frame">${paragraphs(4)}</div>
            <div data-class="novela-content">${paragraphs(4)}</div>
            </body></html>
        """.trimIndent()
        val extraction = TextChapterExtractionPolicy.extract(html)
        extraction.container shouldBe null
        extraction.hasProse shouldBe false
        extraction.pages shouldBe emptyList()
        // The generic path judged the whole document: all 8 paragraphs counted there,
        // below its bar — neither data-* attribute rescued them as a container.
        extraction.paragraphCount shouldBe 8
        extraction.charCount shouldBe 8 * proseParagraph.length
    }

    @Test
    fun `tce_15 prose laid out with br runs and no p tags is extracted by the fallback`() {
        // Ronda-2 Q1: no <p> anywhere; the prose blocks are separated by <br><br>.
        val blocks = (1..20).joinToString("<br><br>") { proseParagraph }
        val html = "<html><body><div class=\"text\">$blocks</div></body></html>"
        val extraction = TextChapterExtractionPolicy.extract(html)
        extraction.hasProse shouldBe true
        extraction.paragraphCount shouldBe 20
        extraction.pages.joinToString("\n\n").split("\n\n").size shouldBe 20
    }

    @Test
    fun `tce_16 a tag quoted inside an html comment does not end the container early`() {
        // Ronda-2 Q4: the comment holds a closing div; the real container
        // continues past it and its prose must still be found whole.
        val html = """
            <html><body>
            <div id="chapter-video-frame"><!-- </div> -->${paragraphs(10)}</div>
            </body></html>
        """.trimIndent()
        val extraction = TextChapterExtractionPolicy.extract(html)
        extraction.container shouldBe "chapter-video-frame"
        extraction.hasProse shouldBe true
        extraction.paragraphCount shouldBe 10
    }

    @Test
    fun `tce_17 a numeric entity in the surrogate range stays literal`() {
        // Ronda-2 Q5: &#55296; is 0xD800, a surrogate half, not a character.
        val paragraph = proseParagraph + " &#55296; " + proseParagraph
        val html = "<html><body><div id=\"chapter-video-frame\">" +
            (1..6).joinToString("") { "<p>$paragraph</p>" } + "</div></body></html>"
        val extraction = TextChapterExtractionPolicy.extract(html)
        extraction.hasProse shouldBe true
        extraction.pages.first().contains("&#55296;") shouldBe true
        extraction.pages.first().contains('\uD800') shouldBe false
    }

    @Test
    fun `tce_18 a hex entity in the surrogate range stays literal`() {
        // &#xD800; is the same surrogate half as tce_17, written in hex: the
        // guard covers both entity spellings.
        val paragraph = proseParagraph + " &#xD800; " + proseParagraph
        val html = "<html><body><div id=\"chapter-video-frame\">" +
            (1..6).joinToString("") { "<p>$paragraph</p>" } + "</div></body></html>"
        val extraction = TextChapterExtractionPolicy.extract(html)
        extraction.hasProse shouldBe true
        extraction.pages.first().contains("&#xD800;") shouldBe true
        extraction.pages.first().contains('\uD800') shouldBe false
    }
}
