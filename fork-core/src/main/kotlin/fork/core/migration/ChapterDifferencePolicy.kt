package fork.core.migration

import kotlin.math.ceil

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

    /**
     * The same rule measured on LATEST chapter numbers instead of totals: the
     * latest chapter is the truer «how far behind is this mirror» signal
     * (extras, specials, decimals and re-uploads inflate a total without
     * delaying the story). Born in the PR #180 test build for the bulk list's
     * description pass (2026-12-15); the experiment's verdict kept the bulk
     * list on the count rule and moved this measure to the single-title
     * migration's delay badge (afinado, 2026-12-16), where it applies whenever
     * both latests are known and the count remains the fallback. The count
     * functions above stay the rule everywhere else.
     *
     * An unknown latest on either side (null — the source did not report
     * usable numbering) is NOT judged, exactly like an unknown count.
     */
    fun autoPickAllowedByLatest(originalLatestChapter: Double?, candidateLatestChapter: Double?): Boolean {
        if (originalLatestChapter == null || candidateLatestChapter == null) return true
        return originalLatestChapter - candidateLatestChapter <= MAX_PREFERRED_CHAPTERS_BEHIND
    }

    /**
     * Whole chapters the candidate's latest trails the library copy's latest
     * by, for the «Va N caps atrás» label: any real gap rounds UP (a mirror
     * half a chapter behind is behind), never negative, 0 when either side
     * is unknown (not judged).
     */
    fun chaptersBehindByLatest(originalLatestChapter: Double?, candidateLatestChapter: Double?): Int {
        if (originalLatestChapter == null || candidateLatestChapter == null) return 0
        val gap = originalLatestChapter - candidateLatestChapter
        return if (gap > 0) ceil(gap).toInt() else 0
    }
}
