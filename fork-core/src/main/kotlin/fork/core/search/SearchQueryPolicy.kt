package fork.core.search

/**
 * The outgoing search query (the owner's case, 2026-12-14): his library title
 * «El Despertar de la Espada. Viento y Nubes» (the MHScans spelling, with a
 * period) returned ZERO results from WordPress/Madara sources that spell the
 * same work «El Despertar de la Espada · Viento y Nubes». The site search
 * splits the query into words and requires every word verbatim, and «Espada.»
 * (period glued on) is a word that exists in no title there — one glued
 * punctuation mark empties the whole search, in every mode, on every retry.
 * The pipeline's own matching already ignores punctuation; the query that
 * left the app did not.
 *
 * [clean] replaces every character that is not a letter, a digit or
 * whitespace with a space and collapses whitespace runs, keeping case and
 * accents. A title made only of punctuation falls back to the raw title:
 * searching something beats searching nothing.
 */
object SearchQueryPolicy {

    private val NON_WORD_CHARS = Regex("[^\\p{L}\\p{N}\\s]")
    private val WHITESPACE_RUNS = Regex("\\s+")

    fun clean(title: String): String {
        val cleaned = title.replace(NON_WORD_CHARS, " ").replace(WHITESPACE_RUNS, " ").trim()
        return cleaned.ifEmpty { title }
    }
}
