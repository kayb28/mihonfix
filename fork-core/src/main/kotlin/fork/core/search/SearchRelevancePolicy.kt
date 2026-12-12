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
 * negative), tightened after the fork.73 device test (2026-12-12: the migration
 * search still kept 8 irrelevant results — 17 without the filter): matching is AT
 * LEAST ONE significant token AS A WHOLE WORD — the token only hits when the title
 * carries it delimited by non-alphanumerics, so "one" no longer rides inside
 * "Stone Ocean" nor "piece" inside "Masterpiece"; tokens shorter than
 * [MIN_TOKEN_LENGTH] ("the", "one", "man" — as much stopwords as "de", "el", "un")
 * never decide; accents, case and thousand-dot numbers normalize away on both
 * sides; scripts without word boundaries (kanji, kana, hangul, Cyrillic) keep the
 * old substring tolerance — each of their characters delimits nothing, so a CJK
 * name inside a CJK title still matches; and a query with NO significant tokens (or
 * a blank title) never filters — the policy cannot decide, so nothing is discarded.
 *
 * The fork.75 device test (2026-12-11: the migration search for «El chico
 * problemático de la torre mágica» kept 19 irrelevant titles riding ONE generic
 * whole word — «chico» ×16, «torre» ×2, «magica» ×1) raised the ADAPTIVE QUORUM: a
 * 1–2-token query keeps the one-hit tolerance, but from [QUORUM_TOKENS] tokens on
 * one generic hit stops deciding — the title needs at least TWO whole-word hits, or
 * ONE hit on a distinctive token of [DISTINCTIVE_TOKEN_LENGTH]+ letters
 * ("problematico" — the words that NAME the work, not the ones that describe it).
 */
object SearchRelevancePolicy {

    /**
     * Tokens shorter than this are stopwords ("de", "el", "un", "the", "one", "man")
     * — never deciding. fork.58 set it to 3; fork.73's device test showed 3-letter
     * words are function words ("the", "one", "man") or too weak a signal to keep a
     * title on their own, so the bar rises to 4. A query left with NO significant
     * tokens keeps the never-filters tolerance (the policy cannot decide).
     */
    const val MIN_TOKEN_LENGTH = 4

    /**
     * From this many significant tokens on, the ADAPTIVE QUORUM applies: one generic
     * whole-word hit no longer keeps a title — it needs at least two hits, or one hit
     * on a distinctive [DISTINCTIVE_TOKEN_LENGTH]+-letter token. The fork.75 device
     * test: 19 irrelevant titles entered on a single generic word («chico», «torre»,
     * «magica») while «problematico» alone let NOTHING false through — so the longer
     * the query, the stronger the evidence a title must carry. Below this the one-hit
     * tolerance stands (the V12 contract: short queries must not lose their match).
     */
    const val QUORUM_TOKENS = 3

    /** A matched token of at least this length is distinctive enough to decide alone. */
    const val DISTINCTIVE_TOKEN_LENGTH = 7

    fun significantTokens(query: String): List<String> =
        query.normalize()
            .split(' ')
            .filter { it.length >= MIN_TOKEN_LENGTH }
            .distinct()

    fun isRelevant(query: String, title: String): Boolean {
        val tokens = significantTokens(query)
        if (tokens.isEmpty()) return true
        val normalizedTitle = title.normalize()
        if (normalizedTitle.isEmpty()) return false
        val matched = tokens.filter { normalizedTitle.containsWord(it) }
        return if (tokens.size >= QUORUM_TOKENS) {
            // The adaptive quorum: with a long query ONE generic hit is the device
            // test's whole leak, so it takes two hits — or one distinctive ≥7-letter
            // hit («problematico»), which «chico»/«torre»/«magica» never are.
            matched.size >= 2 || matched.any { it.length >= DISTINCTIVE_TOKEN_LENGTH }
        } else {
            matched.isNotEmpty()
        }
    }

    /**
     * A token hits when the title carries it delimited by non-alphanumerics — a
     * WHOLE WORD, not a mid-word fragment: "piece" does not hit "Masterpiece",
     * "one" does not hit "Stone Ocean" (the fork.73 leak). Only ASCII letters and
     * digits ([isWordChar]) glue a word together: every punctuation mark delimits,
     * and so does every CJK/Cyrillic character, which is exactly why the scripts
     * without word boundaries keep the fork.58 substring tolerance — "naruto" still
     * hits "NARUTO-ナルト" (normalized "naruto ナルト": delimited by the space and by
     * 'ナ') and "進撃の巨人" still hits "進撃の巨人 (Shingeki no Kyojin)".
     */
    private fun String.containsWord(token: String): Boolean {
        var index = indexOf(token)
        while (index >= 0) {
            val boundedBefore = index == 0 || !this[index - 1].isWordChar()
            val boundedAfter = index + token.length >= length || !this[index + token.length].isWordChar()
            if (boundedBefore && boundedAfter) return true
            index = indexOf(token, index + 1)
        }
        return false
    }

    /** ASCII letters and digits — the only characters that glue a Latin word together. */
    private fun Char.isWordChar(): Boolean =
        this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9'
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
