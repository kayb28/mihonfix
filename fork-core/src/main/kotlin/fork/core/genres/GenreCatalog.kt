package fork.core.genres

import java.text.Normalizer
import java.util.Locale

/**
 * The read-only genre inventory of the library (fork.78, the commission of
 * 2026-12-13): the owner wanted the full list of distinct categories/genres
 * present across every library title's saved sheet — which ones exist and how
 * many distinct ones there are, never how often each one repeats.
 *
 * The input is the genre list of every library title, in library order, exactly
 * as each sheet saved it (null when a title has no saved genres — it simply
 * contributes nothing; nothing is ever fetched from a source). The output is
 * the distinct genres in one alphabetically sorted list.
 *
 * Deduplication folds case and accents — «Acción», «accion» and «ACCIÓN» are
 * ONE genre. The spelling shown for a folded genre is the most common one
 * among the forms that folded together; the first seen breaks ties. Sorting
 * runs on the folded key, so «Acción» sits where «accion» would — accented
 * characters never jump to the end of the list.
 */
object GenreCatalog {

    /**
     * Builds the alphabetically sorted list of distinct genres from the
     * per-title genre lists. Titles without genres, null lists and blank
     * entries contribute nothing.
     */
    fun alphabeticalGenres(genresByTitle: List<List<String>?>): List<String> {
        // Folded key -> each spelling's occurrences. The inner map keeps
        // insertion order, so the first-seen tiebreak is deterministic.
        val folds = LinkedHashMap<String, LinkedHashMap<String, Int>>()
        for (genres in genresByTitle) {
            if (genres == null) continue
            for (raw in genres) {
                val spelling = raw.trim()
                if (spelling.isEmpty()) continue
                val bySpelling = folds.getOrPut(foldKey(spelling)) { LinkedHashMap() }
                bySpelling[spelling] = (bySpelling[spelling] ?: 0) + 1
            }
        }
        return folds.entries
            .sortedBy { it.key }
            .map { (_, spellings) -> mostCommonSpelling(spellings) }
    }

    /** The most frequent spelling; the first seen wins ties (insertion order). */
    private fun mostCommonSpelling(spellings: LinkedHashMap<String, Int>): String {
        var best = ""
        var bestCount = 0
        for ((spelling, count) in spellings) {
            if (count > bestCount) {
                best = spelling
                bestCount = count
            }
        }
        return best
    }

    /** The dedup and sort key: locale-independent lowercase, accents stripped, trimmed. */
    private fun foldKey(spelling: String): String {
        val lowered = spelling.trim().lowercase(Locale.ROOT)
        val decomposed = Normalizer.normalize(lowered, Normalizer.Form.NFD)
        return decomposed.replace(Regex("\\p{Mn}+"), "")
    }
}
