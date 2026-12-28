package fork.core.migration

/**
 * The manual-selector option list of the bulk migration (fork.79, the commission
 * of 2026-12-13): with the «Selector automático» switch OFF the engine's pick is
 * NOT preselected — each resolved title offers its already-filtered matches and
 * the owner chooses one by hand (he sees the covers; the app does not).
 *
 * The decision, pure (ADR-001): which of the per-source survivors a title's pass
 * collected may be OFFERED, in which order, and how the offer relates to the
 * automatic pick that the ON mode would have taken. Every candidate modelled here
 * is already rated and gate-passed upstream (search → P6 pre-rating filter →
 * identity + viability gates): what this policy does is only presentation-side.
 *
 * The strict rules the commission pins:
 *
 * - the description matches (the P6 rescue, per-row description search) are
 *   offered like any other option, but they carry their mark — the owner
 *   choosing one in its row IS the explicit per-row selection the strict rule
 *   requires, so a manual choice may migrate a description match that the
 *   automatic modes never would;
 * - a broken-sheet destination (getMangaUpdate failed) is still offered with
 *   its mark, because the owner asked to keep «La ficha no carga» visible — but
 *   it cannot be CHOSEN until the sheet loads (the ViewModel re-fetches on
 *   selection and refuses the still-broken one);
 * - the automatic pick (the ON-mode winner) heads the list when it exists, so
 *   the owner sees what the app would have chosen first — never silently
 *   applied.
 */
object ManualSelectionPolicy {

    /** One offered option: the candidate plus the marks the choice rules need. */
    data class Option<T>(
        val candidate: T,
        val isExactTitle: Boolean = false,
        val similarity: Double? = null,
        val matchedByDescription: Boolean = false,
        val destinationSheetBroken: Boolean = false,
        val chapterCount: Int? = null,
    ) {
        /**
         * The two marks that forbid an unattended bulk migration — the strict rule.
         * They do NOT forbid the offer: a choice made by hand on this row is
         * exactly the explicit selection the strict rule demands.
         */
        val neverAutoMigrates: Boolean
            get() = matchedByDescription || destinationSheetBroken
    }

    /**
     * Builds the offer for one title's pass: the per-source survivors the search
     * collected, de-duplicated by candidate identity (source, URL) (a source that answers several
     * queries with the same ficha shows once), ordered so the owner scans
     * usefully — the automatic winner first when it is among them, then the
     * exact-title matches, then the rest by similarity descending.
     */
    fun <T> offer(
        candidates: List<Option<T>>,
        url: (T) -> String,
        sourceId: (T) -> Long,
        autoPick: Pair<Long, String>? = null,
    ): List<Option<T>> {
        // A-3: identity is (source, URL), never the URL alone — two sources
        // can wrap the same page and share a relative URL, and collapsing
        // them offered (and chose) the wrong source's ficha.
        val deduped = candidates.distinctBy { sourceId(it.candidate) to url(it.candidate) }
        return deduped.sortedWith(
            compareByDescending<Option<T>> {
                if ((sourceId(it.candidate) to url(it.candidate)) == autoPick) 1 else 0
            }
                .thenByDescending { if (it.isExactTitle) 1 else 0 }
                .thenByDescending { it.similarity ?: 0.0 },
        )
    }

    /**
     * Whether an offered option may actually be CHOSEN right now. Everything
     * except a broken destination sheet is choosable — including the description
     * matches, which migrate by explicit per-row selection and whose choice
     * here is exactly that. A broken sheet stays unselectable until it loads:
     * choosing it would migrate onto a destination that cannot be read.
     */
    fun <T> isChoosable(option: Option<T>): Boolean = !option.destinationSheetBroken
}
