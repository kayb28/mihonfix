package fork.core.repair

/**
 * B-1 soft veto (audit B, altos 3-4): evaluated contradictory evidence
 * blocks automatic identification, and a candidate with no data never
 * outranks one with positive evidence. Pure so the pool selection is
 * JVM-testable without SManga.
 */
object SoftVetoPolicy {

    /** Evidence of one exact-title candidate against the current manga. */
    data class Evidence(
        /** Author data on both sides and no overlap. */
        val authorContradiction: Boolean,
        /** Genre data on both sides and no overlap. */
        val genreContradiction: Boolean,
        /** Author data on both sides with overlap. */
        val authorMatch: Boolean,
        /** Genre data on both sides with overlap. */
        val genreMatch: Boolean,
    ) {
        val contradicted: Boolean get() = authorContradiction || genreContradiction
        val score: Int get() = (if (authorMatch) 2 else 0) + (if (genreMatch) 1 else 0)
    }

    /**
     * Indices of the candidates that may auto-identify: contradicted
     * candidates are out (even a matching author does not override
     * contradictory genres — that goes to manual review), and among the
     * rest only the highest evidence score stays, so a no-data candidate
     * is never crowned over one with positive evidence. Empty means
     * every exact candidate was contradicted: manual review.
     */
    fun selectablePool(evidence: List<Evidence>): List<Int> {
        val clean = evidence.indices.filter { !evidence[it].contradicted }
        if (clean.isEmpty()) return emptyList()
        val best = clean.maxOf { evidence[it].score }
        return clean.filter { evidence[it].score == best }
    }

    /**
     * A Rejected metadata verdict identifies on a strong title when at
     * least half of the evaluated signals agreed — the rule documented in
     * `MetadataMatcher.isSameWork` since before the soft veto existed.
     * (The first version of this policy demanded unanimity, which silently
     * tightened that rule beyond what the B-1 finding asked for; the author
     * contradiction is vetoed separately, for every verdict, before this
     * point.) NoData identifies only on a strong title.
     */
    fun rejectedIdentifies(strongTitle: Boolean, matchedSignals: Int, evaluatedSignals: Int): Boolean =
        strongTitle && matchedSignals >= evaluatedSignals / 2

    fun noDataIdentifies(strongTitle: Boolean): Boolean = strongTitle
}
