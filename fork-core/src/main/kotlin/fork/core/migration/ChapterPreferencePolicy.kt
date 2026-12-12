package fork.core.migration

/**
 * Winner selection among the already-rated, eligible candidates of one title's
 * migration search (the owner's order, 2026-12-12: «preferir el que tenga más
 * capítulos»), pure (ADR-001). The chapter count enters ONLY through the caller's
 * accessors: it is requested for the survivors of the filter and rating alone —
 * never for a whole catalogue — and when it fails or is unavailable the CURRENT
 * order decides, never a discard.
 *
 * The tiers, strictest first:
 *
 * 1. an exact-title match never loses (the strict rule: it is the only pick that
 *    auto-preselects for bulk — a remake with more chapters must not steal it);
 * 2. a TITLE match never loses to a DESCRIPTION match: the rescue saves an empty
 *    pass, it does not compete with what the title found — a description hit only
 *    ever moves by explicit per-row selection;
 * 3. with [preferMostChapters], the higher chapter count wins — the owner's option.
 *    Every candidate reaching this comparison already passed the identity and
 *    viability gates (same work, at least half the library's chapters), so among
 *    eligible candidates the more complete mirror IS the better destination; the
 *    old fear (a sequel riding newer chapters) is what those gates now reject;
 *    an unknown or zero count ranks here as 0 — below any counted candidate;
 * 4. similarity (the current order);
 * 5. the furthest-ahead chapter number (the current tiebreaker).
 *
 * Tiers 4-5 are the current order untouched: with [preferMostChapters] off, or when
 * no candidate has a count, this is exactly the comparison the migration used before
 * the option existed.
 */
object ChapterPreferencePolicy {

    /**
     * Picks the winner among [candidates] — each one already rated and eligible.
     * [chapterCount] answers null when the count failed or is unavailable; those
     * candidates are never discarded, they fall to the current order (tiers 4-5).
     */
    fun <T> collectWinner(
        candidates: List<T>,
        isExactTitle: (T) -> Boolean,
        matchedByDescription: (T) -> Boolean,
        chapterCount: (T) -> Int?,
        similarity: (T) -> Double,
        latestChapter: (T) -> Double?,
        preferMostChapters: Boolean,
    ): T? = candidates.maxWithOrNull(
        compareBy(
            { isExactTitle(it) },
            { !matchedByDescription(it) },
            { if (preferMostChapters) chapterCount(it) ?: 0 else 0 },
            { similarity(it) },
            { latestChapter(it) ?: 0.0 },
        ),
    )
}
