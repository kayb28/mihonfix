package fork.core.search

import java.text.Normalizer
import java.util.Locale

/**
 * P6 «BÚSQUEDA: filtro de relevancia contra catálogos completos» (ORDEN CONSOLIDADA
 * ÚNICA, Prioridad 6): the pure decision — a result is relevant when the query's
 * SIGNIFICANT tokens appear in the title, so a source that answers a query with its
 * WHOLE catalogue gets filtered down to the matching titles.
 *
 * The tolerance (the V12 contract: three sane sources without a single false
 * negative): matching is AT LEAST ONE significant token — a title that shares any
 * meaningful word with the query stays; tokens shorter than [MIN_TOKEN_LENGTH] are
 * stopwords ("de", "el", "un") that never decide; accents, case and thousand-dot
 * numbers normalize away on both sides; and a query with NO significant tokens (or a
 * blank title) never filters — the policy cannot decide, so nothing is discarded.
 */
object SearchRelevancePolicy {

    /** Tokens shorter than this are stopwords ("de", "el", "un") — never deciding. */
    const val MIN_TOKEN_LENGTH = 3

    fun significantTokens(query: String): List<String> =
        query.normalize()
            .split(' ')
            .filter { it.length >= MIN_TOKEN_LENGTH }
            .distinct()

    fun isRelevant(query: String, title: String): Boolean {
        val tokens = significantTokens(query)
        if (tokens.isEmpty()) return true
        return tokens.any { title.normalize().contains(it) }
    }
}

/**
 * NFD-strip diacritics, lowercase, keep digit-dot-digit together ("10.000" →
 * "10000"), turn the rest of the punctuation into spaces, collapse whitespace.
 * Shared with [DescriptionSearchPolicy], which normalizes descriptions the same way.
 * Top level — not a member of [SearchRelevancePolicy] — so the other fork-core
 * policies can use it: a member extension only resolves inside its object.
 */
internal fun String.normalize(): String =
    Normalizer.normalize(this, Normalizer.Form.NFD)
        .replace(DIACRITICS, "")
        .lowercase(Locale.ROOT)
        .replace(DIGIT_SEPARATOR, "")
        .replace(PUNCTUATION, " ")
        .replace(WHITESPACE, " ")
        .trim()

private val DIACRITICS = Regex("\\p{Mn}+")
private val DIGIT_SEPARATOR = Regex("(?<=\\d)[.,](?=\\d)")
private val PUNCTUATION = Regex("[.,:;_\\-()\\[\\]'\"/\\\\]+")
private val WHITESPACE = Regex("\\s+")
