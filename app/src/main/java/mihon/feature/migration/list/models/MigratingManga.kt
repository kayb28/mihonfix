package mihon.feature.migration.list.models

import fork.core.migration.ManualSelectionPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import mihon.feature.migration.repair.MetadataMatcher
import tachiyomi.domain.manga.model.Manga
import kotlin.coroutines.CoroutineContext

class MigratingManga(
    val manga: Manga,
    val chapterCount: Int,
    val latestChapter: Double?,
    val source: String,
    parentContext: CoroutineContext,
) {
    // SupervisorJob(parent's Job): keeps per-item failures isolated while staying a child of
    // the ViewModel's scope — cancelling viewModelScope now cancels every item search too.
    val migrationScope = CoroutineScope(parentContext + SupervisorJob(parentContext[Job]) + Dispatchers.Default)

    val searchResult = MutableStateFlow<SearchResult>(SearchResult.Searching)

    /**
     * The fork.79 manual offer of this row («Selector automático» OFF): the
     * already-filtered matches of the title's pass, each gate-passed and
     * sheet-fetched — the «Ver opciones» sheet reads them. Empty in the ON
     * mode and before the manual pass resolves — except on a RESOLVED row
     * whose owner tapped «Ver opciones» (fork.86, Bloque B): the on-demand
     * collection fills this same flow for that title alone, without touching
     * the row's pick.
     */
    val options = MutableStateFlow<List<ManualSelectionPolicy.Option<SearchResult.Success>>>(emptyList())

    sealed interface SearchResult {
        data object Searching : SearchResult
        data object NotFound : SearchResult

        /**
         * The fork.79 manual mode's row state: the pass found and filtered
         * candidates but did NOT auto-select — the owner reviews them on the
         * «Ver opciones» sheet ([options]) and chooses one via the ViewModel's
         * choice handler; until then the row migrates nothing.
         */
        data object ChooseDestination : SearchResult

        /**
         * Every source's search failed (network, source down) — distinct from [NotFound], which
         * means the sources answered and none had the title. The list keeps the item visible
         * with a retry action instead of counting it as a clean miss.
         */
        data object Error : SearchResult
        data class Success(
            val manga: Manga,
            val chapterCount: Int,
            val latestChapter: Double?,
            val source: String,
            /**
             * Normalized-Levenshtein similarity of the matched title vs the source manga's title,
             * in [0, 1]. 1.0 means the exact-title pass accepted it (titles equal after
             * normalization); anything below 1.0 is a fuzzy pick. Null only when the match came
             * from a manual override (no search engine involved).
             */
            val similarity: Double? = null,
            /**
             * True when the match was selected by the strict exact-title pass. Distinct from
             * `similarity == 1.0` because a manual override has no score but should not be
             * flagged as fuzzy either.
             */
            val isExactTitle: Boolean = false,
            /**
             * True when the exact-title match was decided with NO author/genre evidence on
             * either side (M1). The title match is real, but the candidate must stay on the
             * list for review instead of joining the bulk run: a remake sharing the exact
             * title would otherwise migrate silently.
             */
            val exactUnverified: Boolean = false,
            /**
             * True when the match was auto-accepted because the source returned a single result:
             * the 1.0 score means "only result found", not a verified title match. Distinct from
             * [isExactTitle] (titles actually compared equal) and from a manual override (null).
             */
            val isSingleResult: Boolean = false,
            /**
             * Metadata validation verdict (author/status/description/genres agreement), or null
             * when the entry was not validated — manual picks and results from before this gate
             * existed. Accepted carries the matching signals for the list badge; NoData marks a
             * candidate accepted via the title-only fallback. Purely informational: it does not
             * participate in [isPreselected].
             */
            val metadataVerdict: MetadataMatcher.MetadataVerdict? = null,
            /**
             * Chapters the candidate trails the library copy by, per
             * [fork.core.migration.ChapterDifferencePolicy] (fork.86). Null when
             * there is no gap to flag or the count is unknown; purely informational.
             */
            val chaptersBehind: Int? = null,
            /**
             * True when the match was decided by the description, not the title
             * («Buscar por descripción»): it never joins the bulk run through the
             * «Include non-exact matches» tick — only an explicit per-row migration
             * («Migrar ahora») moves it. The user chose this candidate by hand, in
             * effect, by running the description search on its row and reviewing it.
             */
            val matchedByDescription: Boolean = false,
            /**
             * True when this description match is the winner of a description-only
             * pass run (the «Pasada solo por descripción» switch ON): in that mode
             * the description is the search criterion the owner chose for the whole
             * run, so its winner is auto-selected and joins the bulk run like a
             * title-mode pick (the chapter rule already gated it in the search
             * pass). A description match from any other path — the title run's
             * rescue, the per-row description pass — keeps the strict rule of
             * [matchedByDescription] and this stays false.
             */
            val descriptionPassPick: Boolean = false,
            /**
             * True when the destination sheet failed to load during the search pass
             * (getMangaUpdate threw): a 90-100% match with a broken sheet used to be
             * discovered only after migrating. The match stays on the row with its
             * reason for manual review — it never auto-migrates and never joins the
             * bulk run, not even through the non-exact opt-in (fork.77, commission
             * correction 4: «si la ficha no carga, no auto-migrar; dejarlo para
             * elección manual con el motivo»).
             */
            val destinationSheetBroken: Boolean = false,
        ) : SearchResult {
            /**
             * Entries the bulk Migrate/Copy action processes unattended: exact-title matches and
             * manual picks (similarity == null — the user chose that candidate by hand). Fuzzy
             * and single-result matches stay unselected on the list so the user can review them
             * (cover, chapter count) and migrate per-row if they check out — or join the bulk
             * run by ticking «Include non-exact matches» in the confirmation dialog.
             *
             * A description match is NEVER preselected — not even a hand pick from the
             * migration search (the P6 description rescue marks those matchedByDescription
             * with a null similarity, the same signature as any manual pick): the strict
             * owner rule, it only migrates by explicit per-row selection. The single
             * exception is [descriptionPassPick]: the winner of a description-only
             * pass run, where the description was the run's chosen criterion.
             *
             * A broken-sheet destination is never preselected either, whatever the match
             * level: an unattended migration onto a sheet that does not load is exactly
             * the failure the fork.77 commission asked to prevent.
             */
            val isPreselected: Boolean
                get() = !destinationSheetBroken &&
                    when {
                        // The description-only pass exception: its winner was chosen
                        // by the run's own criterion, so it preselects like a title pick.
                        matchedByDescription -> descriptionPassPick
                        else -> (isExactTitle && !exactUnverified) || similarity == null
                    }

            /** A description match never joins through the opt-in tick — except a description-only pass winner. */
            val canJoinBulkByOptIn: Boolean
                get() = !destinationSheetBroken && (!matchedByDescription || descriptionPassPick)

            /**
             * Whether the bulk Migrate/Copy action processes this entry: preselected entries
             * always do; non-exact ones only when the user opts in AND the match is not by
             * description — the strict rule: a description match only migrates by explicit
             * per-row selection.
             */
            fun isBulkEligible(includeNonExact: Boolean): Boolean =
                isPreselected || (includeNonExact && canJoinBulkByOptIn)
        }
    }
}
