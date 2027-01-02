package fork.core.sources

/** The verdict of classifying one empty chapter's HTML: is there novel prose in it? */
data class HtmlProseVerdict(
    val hasProse: Boolean,
    /** Id of the known container the prose was found in; null when the generic path judged the document. */
    val container: String?,
    /** How many substantive paragraphs were found (see [TextChapterProbePolicy]). */
    val paragraphs: Int,
    /** Total characters of those substantive paragraphs, after cleaning. */
    val substantiveChars: Int,
)

/**
 * Sondeo de capítulos de texto (owner-approved measurement, 2026-12-26): the pure
 * classification of the HTML of ONE chapter whose page list came back empty. Some
 * sources hide text-only novel chapters behind that «empty page list» error; this
 * policy only judges the HTML it is handed — no network, no Android — so the verdict
 * rules are unit-testable on the JVM.
 *
 * The precision comes from the CONTAINER, not from counting paragraphs in the whole
 * document (the council's evidence): a chapter page carries navigation, comments and
 * recommendations that are also `<p>` text, so prose only counts as a chapter when it
 * sits inside the known text container, or — on the generic path — when there is so
 * much of it that page furniture cannot explain it.
 *
 * Thresholds, and why:
 *  - A paragraph is substantive at ≥ [SUBSTANTIVE_MIN_CHARS] cleaned characters:
 *    below that it is a button, a breadcrumb or a one-line notice, not prose.
 *  - Known container ([CONTAINER_ID], verified on Madara/BarManga): ≥
 *    [CONTAINER_MIN_PARAGRAPHS] substantive paragraphs AND ≥ [CONTAINER_MIN_CHARS]
 *    substantive characters. The owner's hybrid extractor measured real text
 *    chapters at 73 and 146 paragraphs, and an image chapter at 0 — the container
 *    thresholds sit far below the real text chapters and far above the furniture
 *    an image chapter carries.
 *  - Generic path (no known container): ≥ [GENERIC_MIN_PARAGRAPHS] paragraphs AND
 *    ≥ [GENERIC_MIN_CHARS] characters — a deliberately higher bar, because without
 *    the container's precision the count must outrun every other text on the page.
 *
 * Cleaning mirrors the owner's hybrid extractor (~17 lines: find container, take
 * `<p>`, normalize whitespace): `<script>`/`<style>` blocks are dropped first, tags
 * are stripped, common HTML entities are decoded and whitespace runs collapse to a
 * single space. fork-core has no HTML parser (ADR-001, pure JVM), so extraction is
 * String/regex work by design.
 */
object TextChapterProbePolicy {

    /** Id of the known text-chapter container (Madara/BarManga, verified on device). */
    const val CONTAINER_ID: String = "chapter-video-frame"

    /** Minimum cleaned length of one paragraph for it to count as prose. */
    const val SUBSTANTIVE_MIN_CHARS: Int = 40

    /** Substantive paragraphs required inside the known container. */
    const val CONTAINER_MIN_PARAGRAPHS: Int = 5

    /** Substantive characters required inside the known container. */
    const val CONTAINER_MIN_CHARS: Int = 500

    /** Substantive paragraphs required on the generic path (no known container). */
    const val GENERIC_MIN_PARAGRAPHS: Int = 10

    /** Substantive characters required on the generic path (no known container). */
    const val GENERIC_MIN_CHARS: Int = 1500

    private val scriptOrStyleRegex = Regex(
        "<(script|style)\\b[^>]*>.*?</\\1>",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
    private val paragraphRegex = Regex(
        "<p\\b[^>]*>(.*?)</p>",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
    private val containerOpenRegex = Regex(
        "<(\\w+)\\b[^>]*\\bid\\s*=\\s*([\"'])$CONTAINER_ID\\2[^>]*>",
        RegexOption.IGNORE_CASE,
    )
    private val tagRegex = Regex("<[^>]+>")
    private val whitespaceRegex = Regex("\\s+")
    private val numericEntityRegex = Regex("&#(\\d+);")
    private val hexEntityRegex = Regex("&#x([0-9a-fA-F]+);")

    fun classifyHtml(html: String): HtmlProseVerdict {
        val cleaned = html.replace(scriptOrStyleRegex, " ")
        val containerHtml = extractContainer(cleaned)
        return if (containerHtml != null) {
            val substantive = substantiveParagraphs(containerHtml)
            HtmlProseVerdict(
                hasProse = substantive.size >= CONTAINER_MIN_PARAGRAPHS &&
                    substantive.sumOf { it.length } >= CONTAINER_MIN_CHARS,
                container = CONTAINER_ID,
                paragraphs = substantive.size,
                substantiveChars = substantive.sumOf { it.length },
            )
        } else {
            val substantive = substantiveParagraphs(cleaned)
            HtmlProseVerdict(
                hasProse = substantive.size >= GENERIC_MIN_PARAGRAPHS &&
                    substantive.sumOf { it.length } >= GENERIC_MIN_CHARS,
                container = null,
                paragraphs = substantive.size,
                substantiveChars = substantive.sumOf { it.length },
            )
        }
    }

    /**
     * The inner HTML of the element with id [CONTAINER_ID], or null when the document
     * has no such element. The matching close tag is found by counting nested tags of
     * the same name, so a `<div>` inside the container does not end it early.
     */
    private fun extractContainer(html: String): String? {
        val open = containerOpenRegex.find(html) ?: return null
        val tagName = open.groupValues[1]
        val contentStart = open.range.last + 1
        val tagTokenRegex = Regex("</?$tagName\\b[^>]*>", RegexOption.IGNORE_CASE)
        var depth = 1
        for (token in tagTokenRegex.findAll(html, contentStart)) {
            if (token.value.startsWith("</")) {
                depth--
                if (depth == 0) {
                    return html.substring(contentStart, token.range.first)
                }
            } else if (!token.value.endsWith("/>")) {
                depth++
            }
        }
        return html.substring(contentStart)
    }

    /** The cleaned text of every `<p>` in [html] that reaches the substantive minimum. */
    private fun substantiveParagraphs(html: String): List<String> =
        paragraphRegex.findAll(html)
            .map { cleanText(it.groupValues[1]) }
            .filter { it.length >= SUBSTANTIVE_MIN_CHARS }
            .toList()

    private fun cleanText(rawHtml: String): String {
        val withoutTags = rawHtml.replace(tagRegex, " ")
        return decodeEntities(withoutTags).replace(whitespaceRegex, " ").trim()
    }

    private fun codePointOrLiteral(code: Int, literal: String): String = when {
        // Surrogate halves (0xD800..0xDFFF) are not characters: decoding one
        // would plant a lone surrogate in the reader text (ronda-2 Q5).
        code in 0..0xD7FF || code in 0xE000..0xFFFF -> code.toChar().toString()
        code in 0x10000..0x10FFFF -> String(Character.toChars(code))
        else -> literal
    }

    private fun decodeEntities(text: String): String {
        var result = text
            .replace(numericEntityRegex) { match ->
                match.groupValues[1].toIntOrNull()?.let { code -> codePointOrLiteral(code, match.value) }
                    ?: match.value
            }
            .replace(hexEntityRegex) { match ->
                match.groupValues[1].toIntOrNull(16)?.let { code -> codePointOrLiteral(code, match.value) }
                    ?: match.value
            }
        result = result
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
        return result
    }
}
