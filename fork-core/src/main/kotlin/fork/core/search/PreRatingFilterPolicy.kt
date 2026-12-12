package fork.core.search

import java.util.concurrent.atomic.AtomicInteger

/**
 * The pre-rating filter of the bulk-migration pipeline (the owner's order, 2026-12-12):
 * the fork.75 relevance criterion — [SearchRelevancePolicy]'s adaptive-quorum title
 * filter with the description rescue of [DescriptionSearchPolicy] (ES/PT anchors) —
 * applied to ONE search response BEFORE any rating. The engine used to rate candidates
 * one by one as responses arrived, full-catalogue irrelevants included, so a source
 * answering with its whole catalogue bought a Levenshtein per ficha and a detail fetch
 * per wrong pick; now what this policy discards is never rated and never fetched.
 *
 * The decision, pure (ADR-001; the fetch is injected, the budget with it):
 *
 * - [Outcome.relevant]: P6 kept them by title — the caller rates them by title as it
 *   always did (the current rating, post-search, applies ONLY here);
 * - [Outcome.rescued]: P6 dropped them but the description rescued them — the rescue
 *   pair score that saved them is their rating («comparación de sinopsis»: the title is
 *   why P6 dropped them), and the caller must carry them MARKED: a description-only
 *   hit never auto-selects nor joins the bulk run (the strict migration rule);
 * - the rest: dropped — never rated, never fetched, never picked.
 *
 * The rescue is the migration pair rule the search screen and the engine's «Buscar por
 * descripción» already share ([DescriptionSearchPolicy.descriptionScore] with
 * [transliterate] — the app passes Romanizer.romanize so a Korean synopsis matches its
 * Latin transcription): the ORIGINAL work's synopsis against the candidate's. The
 * query plays no part, so no one-word guard applies; a library entry with a blank
 * synopsis floors every pair at 0.0, so the whole rescue returns before firing a
 * single fetch.
 *
 * Requests, bounded by the SAME budgets the browse rescue spends — never raised: a
 * candidate whose description came with the response is decided for free; the
 * undecided (blank description) may be fetched through [fetchDescription] while
 * [fetchBudget] lasts — the caller shares one
 * [SourceDescriptionFetcher.MAX_FETCHES_PER_PAGE]-sized budget across the whole
 * source-search (every query of it), so a deep search cannot multiply the fetches.
 * Over-budget and failed fetches leave the candidate dropped, exactly like a weak
 * description does: Undecided, never a match. No budget and no fetcher (the link
 * repairer's engine call): the undecided simply stay dropped — the P6 title filter
 * alone still runs, it costs nothing.
 */
object PreRatingFilterPolicy {

    /** A description-rescued candidate with the pair score that saved it (>= the strong threshold). */
    data class Rescued<out T>(val entry: T, val descriptionScore: Double)

    /** The pre-rating survivors of one search response: P6-relevant plus description-rescued. */
    data class Outcome<out T>(
        val relevant: List<T>,
        val rescued: List<Rescued<T>>,
    )

    /**
     * Splits ONE search response — the candidates [query] produced — into the pre-rating
     * survivors. [title] and [description] read the candidate; [fetchDescription] fetches
     * an undecided candidate's description only while [fetchBudget] permits it. The
     * relevance is judged by the RAW query, not by the caller's built query with extra
     * search params: those are facets, not title words, and must not tighten the quorum.
     */
    suspend fun <T> filter(
        query: String,
        candidates: List<T>,
        originalDescription: String?,
        title: (T) -> String,
        description: (T) -> String?,
        transliterate: (String) -> String = { it },
        fetchDescription: (suspend (T) -> String?)? = null,
        fetchBudget: AtomicInteger? = null,
    ): Outcome<T> {
        val (relevant, dropped) = candidates.partition { SearchRelevancePolicy.isRelevant(query, title(it)) }
        if (dropped.isEmpty()) return Outcome(relevant, emptyList())

        // A blank synopsis on the library entry floors every pair at 0.0: the rescue
        // cannot decide anything, so it returns before firing a single fetch.
        val original = originalDescription?.takeIf { it.isNotBlank() } ?: return Outcome(relevant, emptyList())

        val rescued = mutableListOf<Rescued<T>>()
        val undecided = mutableListOf<T>()
        for (candidate in dropped) {
            val candidateDescription = description(candidate)?.takeIf { it.isNotBlank() }
            if (candidateDescription == null) {
                if (fetchDescription != null && fetchBudget != null) undecided += candidate
                continue
            }
            scoreIfStrong(original, candidateDescription, transliterate)?.let {
                rescued += Rescued(candidate, it)
            }
        }

        // The undecided pay a fetch — while the shared budget lasts. Over-cap candidates
        // stay dropped; a null description (failure, timeout, no detail support) is
        // Undecided, never a match.
        for (candidate in undecided) {
            if (fetchBudget == null || fetchBudget.getAndDecrement() <= 0) break
            val fetched = fetchDescription?.invoke(candidate)?.takeIf { it.isNotBlank() } ?: continue
            scoreIfStrong(original, fetched, transliterate)?.let {
                rescued += Rescued(candidate, it)
            }
        }
        return Outcome(relevant, rescued)
    }

    /**
     * The rescue pair score when it is strong (>= the MetadataMatcher-calibrated
     * [DescriptionSearchPolicy.DESCRIPTION_SIMILARITY_THRESHOLD]), null when it is not.
     */
    private fun scoreIfStrong(
        original: String,
        candidateDescription: String,
        transliterate: (String) -> String,
    ): Double? {
        val score = DescriptionSearchPolicy.descriptionScore(original, candidateDescription, transliterate)
        return score.takeIf { it >= DescriptionSearchPolicy.DESCRIPTION_SIMILARITY_THRESHOLD }
    }
}
