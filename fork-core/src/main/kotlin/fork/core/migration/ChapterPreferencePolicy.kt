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
 * 1. a TITLE match never loses to a DESCRIPTION match: the rescue saves an empty
 *    pass, it does not compete with what the title found — a description hit only
 *    ever moves by explicit per-row selection (the strict rule, unchanged);
 * 2. with [preferMostChapters], the higher chapter count wins — the owner's order
 *    of 2026-12-12 (fork.77): the criterion applies over ALL the eligible
 *    candidates, the exact-title match INCLUDED, BEFORE anything auto-selects.
 *    Until fork.76 the exact match sat above this tier and «more chapters» was
 *    decorative against it — the device case: an exact mirror 14 chapters behind
 *    beat a fuller one. Every candidate reaching this comparison was already
 *    rated by the engine (title or description) and, for the automatic pick,
 *    passed the single chapter rule of [ChapterDifferencePolicy] (at most 6
 *    chapters behind, or an unjudged count), so among eligible candidates the
 *    more complete mirror IS the better destination; an unknown or zero count
 *    ranks here as 0 — below any counted candidate, never a discard;
 * 3. similarity;
 * 4. the furthest-ahead chapter number.
 *
 * With [preferMostChapters] OFF this is exactly the comparison the migration used
 * before the fork.77 order existed: a description match still loses to any title
 * match (tier 1), the exact match still never loses (an exact tie on the count
 * resolves by similarity, where the exact match carries 1.0), and a missing count
 * falls to the current order.
 */
object ChapterPreferencePolicy {

    /**
     * Picks the winner among [candidates] — each one already rated and eligible.
     * [chapterCount] answers null when the count failed or is unavailable; those
     * candidates are never discarded, they fall to the current order.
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
            // Tier 1, ALWAYS — the strict rule: a description match never outranks a
            // title match, whatever its count.
            { !matchedByDescription(it) },
            // Tier 2 with the criterion ON — the count decides over ALL the eligible
            // candidates, the exact match included (fork.77: «más capítulos» competes
            // against the exact match too; unknown counts rank as 0, never discard).
            { if (preferMostChapters) chapterCount(it) ?: 0 else 0 },
            // Tier 2 with the criterion OFF — the pre-fork.77 order: the exact match
            // never loses (with it ON this tier is a constant tie and the count above
            // has already spoken).
            { if (!preferMostChapters) isExactTitle(it) else false },
            { similarity(it) },
            { latestChapter(it) ?: 0.0 },
        ),
    )
}
