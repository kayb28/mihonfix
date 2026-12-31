package fork.core.sources

/**
 * The prose extracted from one text chapter, already paginated for the reader.
 *
 * [pages] is empty when the HTML held no prose worth rescuing ([hasProse] is then
 * false): the policy never invents pages. [container] is the name of the known
 * container the prose came from — its id or its class, whichever identified it —
 * or null when the generic path judged the document;
 * a present container is reported by that name even when its prose was rejected (see
 * [TextChapterExtractionPolicy]). [paragraphCount] and [charCount] count the
 * substantive paragraphs that were considered, after cleaning, whether or not they
 * reached the prose thresholds, so a rejection stays diagnosable.
 */
data class TextChapterExtraction(
    val pages: List<String>,
    val container: String?,
    val paragraphCount: Int,
    val charCount: Int,
) {
    val hasProse: Boolean get() = pages.isNotEmpty()
}

/**
 * Extracción de capítulos de novela (owner-approved, 2026-12-26): the pure
 * extraction and pagination of the HTML of ONE chapter whose page list came back
 * empty. Ported from the probe policy of the sondeo (TextChapterProbePolicy, on its
 * unmerged branch): same container, same cleaning, same thresholds — this policy
 * goes one step further and, when there is prose, returns it as reader pages. No
 * network, no Android (ADR-001): the verdict rules are unit-testable on the JVM.
 *
 * Where the prose may come from, in order:
 *  - Known container: an element identified by id ([CONTAINER_ID], verified on
 *    Madara/BarManga) or by class ([CONTAINER_CLASS], verified on Ragna Scans,
 *    which carries its prose in a `<div class="novela-content">`). If the element
 *    exists, prose comes ONLY from inside it — the rest of the document is page
 *    furniture and is never mixed in, not even as a fallback when the container
 *    itself stays below its thresholds (its name is still reported in that case).
 *    A class match is by whole word inside the `class` attribute: the class may
 *    sit among others, but a merely similar class (`novela-content-extra`) does
 *    not count. When a document held BOTH known containers, the first one in
 *    declaration order — the id container before the class container — wins,
 *    regardless of document order: the id container is the originally verified
 *    one, and a fixed precedence keeps the verdict independent of where each
 *    source happens to place its furniture.
 *  - Generic path (no known container): the whole cleaned document, judged with a
 *    deliberately higher bar, because without the container's precision the count
 *    must outrun navigation, comments and recommendations.
 *
 * Thresholds, and why (the sondeo's, unchanged):
 *  - A paragraph is substantive at ≥ [SUBSTANTIVE_MIN_CHARS] cleaned characters:
 *    below that it is a button, a breadcrumb or a one-line notice, not prose.
 *  - Known container: ≥ [CONTAINER_MIN_PARAGRAPHS] substantive paragraphs AND ≥
 *    [CONTAINER_MIN_CHARS] substantive characters. The owner's hybrid extractor
 *    measured real text chapters at 73 and 146 paragraphs, and an image chapter
 *    at 0 — the container thresholds sit far below the real text chapters and far
 *    above the furniture an image chapter carries.
 *  - Generic path: ≥ [GENERIC_MIN_PARAGRAPHS] paragraphs AND ≥ [GENERIC_MIN_CHARS]
 *    characters.
 *  - Single-paragraph exception: ONE substantive paragraph of ≥
 *    [SINGLE_PARAGRAPH_MIN_CHARS] characters is prose by itself, on either path.
 *    Some sources publish a whole chapter as a single unbroken `<p>`; counting
 *    paragraphs would reject a wall of prose only because its author never broke
 *    it up, and no page furniture is a single 1,500-character paragraph. Below
 *    that size the paragraph-count thresholds govern, exactly as in the sondeo.
 *
 * Pagination, and why: the reader's progress is born from pages, so a chapter must
 * be neither one endless page nor hundreds of slivers. Pages are packed with whole
 * paragraphs up to [MAX_CHARS_PER_PAGE] characters (paragraphs joined by a blank
 * line, separators counted), cutting ONLY at paragraph boundaries: a paragraph
 * longer than the maximum goes alone on its own page, never split mid-paragraph.
 * At this size a typical ~10,000-character novel chapter becomes ~5 pages, and a
 * 200-chapter novel keeps a page count proportional to its real length.
 *
 * Cleaning mirrors the sondeo and the owner's hybrid extractor: `<script>`/`<style>`
 * blocks are dropped first, tags are stripped, common HTML entities are decoded
 * and whitespace runs collapse to a single space. fork-core has no HTML parser
 * (ADR-001, pure JVM), so extraction is String/regex work by design.
 */
object TextChapterExtractionPolicy {

    /** Id of the known text-chapter container (Madara/BarManga, verified on device). */
    const val CONTAINER_ID: String = "chapter-video-frame"

    /** Class of the known text-chapter container (Ragna Scans, verified on the live site). */
    const val CONTAINER_CLASS: String = "novela-content"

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

    /** Cleaned length at which a single paragraph is prose on its own. */
    const val SINGLE_PARAGRAPH_MIN_CHARS: Int = 1500

    /** Maximum characters per reader page, paragraph separators included. */
    const val MAX_CHARS_PER_PAGE: Int = 2000

    private const val PARAGRAPH_SEPARATOR: String = "\n\n"

    private val scriptOrStyleRegex = Regex(
        "<(script|style)\\b[^>]*>.*?</\\1>",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
    private val commentRegex = Regex(
        "<!--.*?-->",
        setOf(RegexOption.DOT_MATCHES_ALL),
    )
    private val blockBoundaryRegex = Regex(
        "<br\\b[^>]*>|</(?:div|li|tr|section|article)\\s*>",
        RegexOption.IGNORE_CASE,
    )
    private val paragraphRegex = Regex(
        "<p\\b[^>]*>(.*?)</p>",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
    private val containerByIdOpenRegex = Regex(
        "<(\\w+)\\b[^>]*?(?<![\\w-])id\\s*=\\s*([\"'])$CONTAINER_ID\\2[^>]*>",
        RegexOption.IGNORE_CASE,
    )
    private val containerByClassOpenRegex = Regex(
        "<(\\w+)\\b[^>]*?(?<![\\w-])class\\s*=\\s*(?:\"[^\"]*(?<![\\w-])$CONTAINER_CLASS(?![\\w-])[^\"]*\"|" +
            "'[^']*(?<![\\w-])$CONTAINER_CLASS(?![\\w-])[^']*')[^>]*>",
        RegexOption.IGNORE_CASE,
    )

    /**
     * The known containers in precedence order: the first one whose element exists
     * in the document is the one prose comes from (see the policy KDoc for why the
     * id container precedes the class container).
     */
    private val knownContainers: List<Pair<String, Regex>> = listOf(
        CONTAINER_ID to containerByIdOpenRegex,
        CONTAINER_CLASS to containerByClassOpenRegex,
    )
    private val tagRegex = Regex("<[^>]+>")
    private val whitespaceRegex = Regex("\\s+")
    private val numericEntityRegex = Regex("&#(\\d+);")
    private val hexEntityRegex = Regex("&#x([0-9a-fA-F]+);")

    fun extract(html: String): TextChapterExtraction {
        // Comments go first: a tag quoted inside a comment must not move the
        // container depth count in extractContainer (ronda-2 Q4).
        val cleaned = html.replace(commentRegex, " ").replace(scriptOrStyleRegex, " ")
        val containerMatch = findKnownContainer(cleaned)
        return if (containerMatch != null) {
            val (containerName, containerHtml) = containerMatch
            val substantive = substantiveParagraphs(containerHtml)
            extraction(
                paragraphs = substantive,
                container = containerName,
                hasProse = meetsThresholds(
                    paragraphs = substantive,
                    minParagraphs = CONTAINER_MIN_PARAGRAPHS,
                    minChars = CONTAINER_MIN_CHARS,
                ),
            )
        } else {
            val substantive = substantiveParagraphs(cleaned)
            extraction(
                paragraphs = substantive,
                container = null,
                hasProse = meetsThresholds(
                    paragraphs = substantive,
                    minParagraphs = GENERIC_MIN_PARAGRAPHS,
                    minChars = GENERIC_MIN_CHARS,
                ),
            )
        }
    }

    private fun extraction(
        paragraphs: List<String>,
        container: String?,
        hasProse: Boolean,
    ): TextChapterExtraction = TextChapterExtraction(
        pages = if (hasProse) paginate(paragraphs) else emptyList(),
        container = container,
        paragraphCount = paragraphs.size,
        charCount = paragraphs.sumOf { it.length },
    )

    private fun meetsThresholds(
        paragraphs: List<String>,
        minParagraphs: Int,
        minChars: Int,
    ): Boolean =
        (paragraphs.size >= minParagraphs && paragraphs.sumOf { it.length } >= minChars) ||
            paragraphs.any { it.length >= SINGLE_PARAGRAPH_MIN_CHARS }

    /**
     * Packs [paragraphs] into pages of at most [MAX_CHARS_PER_PAGE] characters,
     * cutting only at paragraph boundaries. A paragraph longer than the maximum
     * forms a page of its own, intact.
     */
    private fun paginate(paragraphs: List<String>): List<String> {
        val pages = mutableListOf<String>()
        val current = StringBuilder()
        for (paragraph in paragraphs) {
            val separatorLength = if (current.isEmpty()) 0 else PARAGRAPH_SEPARATOR.length
            if (current.isNotEmpty() && current.length + separatorLength + paragraph.length > MAX_CHARS_PER_PAGE) {
                pages += current.toString()
                current.clear()
                current.append(paragraph)
            } else {
                if (separatorLength > 0) {
                    current.append(PARAGRAPH_SEPARATOR)
                }
                current.append(paragraph)
            }
        }
        if (current.isNotEmpty()) {
            pages += current.toString()
        }
        return pages
    }

    /**
     * The first known container present in [html], as its name paired with its inner
     * HTML, or null when the document holds none of them. Containers are tried in
     * the declaration order of [knownContainers], not in document order.
     */
    private fun findKnownContainer(html: String): Pair<String, String>? {
        for ((name, openRegex) in knownContainers) {
            val open = openRegex.find(html) ?: continue
            return name to extractContainer(html, open)
        }
        return null
    }

    /**
     * The inner HTML of the element whose opening tag [open] matched. The matching
     * close tag is found by counting nested tags of the same name, so a `<div>`
     * inside the container does not end it early.
     */
    private fun extractContainer(html: String, open: MatchResult): String {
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
    private fun substantiveParagraphs(html: String): List<String> {
        val fromParagraphTags = paragraphRegex.findAll(html)
            .map { cleanText(it.groupValues[1]) }
            .filter { it.length >= SUBSTANTIVE_MIN_CHARS }
            .toList()
        if (fromParagraphTags.isNotEmpty()) return fromParagraphTags
        // Ronda-2 Q1: some sources lay prose out with <br> runs or block
        // elements and no <p> at all. Only when the <p> path found nothing,
        // fall back to the block structure: boundaries become line breaks and
        // each resulting block is judged by the same substantive minimum.
        return html.replace(blockBoundaryRegex, "\n")
            .split("\n")
            .map { cleanText(it) }
            .filter { it.length >= SUBSTANTIVE_MIN_CHARS }
    }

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
