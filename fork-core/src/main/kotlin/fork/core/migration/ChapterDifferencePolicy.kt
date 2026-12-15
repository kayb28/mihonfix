package fork.core.migration

/**
 * The ONE chapter rule of the bulk migration (fork.86, the owner's order of
 * 2026-12-15: three criteria only — title, description and a chapter
 * difference of at most 6), pure (ADR-001).
 *
 * This replaces the old chapter gates (a ratio floor under half the library's
 * chapters and an absolute «not viable» gap in `MetadataMatcher`): neither
 * rejects anyone anymore. The difference is only a PREFERENCE for the
 * automatic pick: a candidate more than [MAX_PREFERRED_CHAPTERS_BEHIND]
 * chapters behind the library copy is not auto-picked, but it stays visible
 * as a manual option with its count (and its delay) shown — the owner may
 * still choose it by hand.
 *
 * A candidate whose chapter count is unknown (null) or unreported (0) is
 * NOT judged: the old `Skip` semantics — a source that fails to list its
 * chapters is not evidence against the candidate, so the pick stays allowed.
 */
object ChapterDifferencePolicy {

    /** Maximum delay, in chapters, for a candidate to be auto-picked. */
    const val MAX_PREFERRED_CHAPTERS_BEHIND = 6

    /** Chapters the candidate trails the library copy by; never negative. */
    fun chaptersBehind(originalChapterCount: Int, candidateChapterCount: Int): Int =
        maxOf(0, originalChapterCount - candidateChapterCount)

    /**
     * Whether the candidate may be auto-picked under the chapter rule:
     * true when its count is unknown (null or 0 — not judged) or when it
     * trails the library copy by at most [MAX_PREFERRED_CHAPTERS_BEHIND].
     */
    fun autoPickAllowed(originalChapterCount: Int, candidateChapterCount: Int?): Boolean {
        if (candidateChapterCount == null || candidateChapterCount == 0) return true
        return chaptersBehind(originalChapterCount, candidateChapterCount) <= MAX_PREFERRED_CHAPTERS_BEHIND
    }
}
