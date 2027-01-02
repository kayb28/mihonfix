package mihon.feature.migration.repair

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import eu.kanade.domain.manga.model.toSManga
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.library.UpdateError
import eu.kanade.tachiyomi.data.library.UpdateErrorStore
import eu.kanade.tachiyomi.data.search.SourceSearchIsolationPolicy
import eu.kanade.tachiyomi.data.search.SourceSearchIsolationPolicy.SourceSearchOutcome
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import fork.core.migration.ChapterDifferencePolicy
import fork.core.repair.RepairFailureReason
import fork.core.repair.RepairFailureReasonPolicy
import fork.core.repair.RepairItemUpdate
import fork.core.repair.RepairPassDeadline
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import logcat.LogPriority
import mihon.domain.manga.model.toDomainManga
import mihon.domain.migration.usecases.MigrateMangaUseCase
import mihon.domain.source.interactor.UpdateMangaFromRemote
import mihon.feature.migration.list.search.SmartSourceSearchEngine
import mihon.feature.migration.repair.TitleMatcher.MatchResult.NeedsReview.Reason
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.chapter.interactor.GetChapterSummaryByMangaId
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager

data class ProposedRepair(
    val currentManga: Manga,
    val proposedManga: SManga? = null,
    val status: Status = Status.SIMULATING,
    val reason: String? = null,
    /**
     * Normalized-Levenshtein similarity of the proposed candidate vs the broken manga's title,
     * in [0, 1]. Null for exact matches (where it is implicitly 1.0) and for non-match statuses.
     * Surfaced so the UI can show "Fuzzy match 87%" and let the user judge whether to trust it.
     */
    val matchScore: Double? = null,
    /**
     * Source the candidate lives on. Null means the manga's own source (same-source repair).
     * Set only for [Status.CROSS_SOURCE_MATCH] items found by the secondary resolver.
     */
    val targetSourceId: Long? = null,
    /** Display name of the cross-source candidate's source, for the UI label. */
    val targetSourceName: String? = null,
    /** How many additional sources beyond the proposed one also had an exact title match. */
    val crossSourceExtraMatches: Int = 0,
    /**
     * True when the candidate was found by the strict exact-title pass (titles equal after
     * normalization) — the only kind a bulk repair button may migrate. False for fuzzy
     * deep-search picks, which stay in NEEDS_REVIEW: their similarity can be as low as the
     * user's migration threshold (default 40%), so accepting one happens item by item.
     * Defaults to true to keep exact matches the common, trusted case.
     */
    val isExactMatch: Boolean = true,
    /**
     * Classified reason of the failure (fila «Reparador: mostrar el MOTIVO del fallo»):
     * set only for SEARCH_ERROR / FAILED items — kind (enlace caído / fuente caída /
     * sin conexión / timeout / desconocido) plus the raw technical message for the report.
     * Decided by the pure fork-core RepairFailureReasonPolicy.
     */
    val failureReason: RepairFailureReason? = null,
    /**
     * Names of the sources the failed pass blames — the item's own source when its exact
     * or deep pass threw, and/or the cross sources that failed or timed out.
     */
    val failureSources: List<String> = emptyList(),
) {
    enum class Status {
        SIMULATING,
        MATCH_FOUND,

        /**
         * Exact title match found by the secondary resolver in a DIFFERENT installed source.
         * Never bulk-repaired: migrating across sources can change chapter availability, so
         * each item is confirmed individually with its own Repair button.
         */
        CROSS_SOURCE_MATCH,
        NEEDS_REVIEW,
        NO_MATCH,

        /**
         * The search itself failed (network down, source error) — distinct from [NO_MATCH],
         * which means the sources answered and none had the title. Retryable per item.
         */
        SEARCH_ERROR,
        REPAIRED,
        FAILED,
    }
}

data class RepairState(
    val isLoading: Boolean = false,
    val isSimulating: Boolean = false,
    val isMigrating: Boolean = false,
    val progressCurrent: Int = 0,
    val progressTotal: Int = 0,
    val items: List<ProposedRepair> = emptyList(),
    val groups: List<RepairSourceGroup> = emptyList(),
    val repairedCount: Int = 0,
    val pendingReviewCount: Int = 0,
    val noMatchCount: Int = 0,
    val searchErrorCount: Int = 0,
    val matchFoundCount: Int = 0,
    val crossSourceCount: Int = 0,
)

/** One exact-title candidate found by the secondary resolver, with the source it lives on. */
private data class CrossSourceCandidate(val source: HttpSource, val manga: SManga)

private data class CrossSourceOutcome(
    val candidates: List<CrossSourceCandidate>,
    val hadError: Boolean,
    /** Names of the sources that failed or timed out — shown as the item's failure sources. */
    val failedSources: List<String> = emptyList(),
    /** The last error captured per source (null when the failure was our own timeout). */
    val lastError: Throwable? = null,
    val hadEligibleSources: Boolean = true,
)

/** Per-source search cap inside the secondary resolver so one hung source can't stall an item. */
private const val CROSS_SOURCE_TIMEOUT_MS = 20_000L

/** Medio 10: cap on sources fanned out per cross search, in priority order. */
private const val MAX_CROSS_SOURCES = 15

/** Bajo 20: first-page size that triggers fetching page two. */
private const val SEARCH_PAGE_FULL = 20

/** Cap for one whole migrateOne (fetch + migrate): a hung target must not pin isMigrating. */
private const val MIGRATE_ONE_TIMEOUT_MS = 120_000L

/** Cap for the chapter-count fetch of the fork.86 chapter gate — same per-source budget. */
private const val CHAPTER_GATE_TIMEOUT_MS = 20_000L

/**
 * Page 2 of a repair search runs under its own budget, after page 1 landed:
 * its hang must not consume the pass deadline and discard page 1's results.
 */
private const val PAGE_TWO_TIMEOUT_MS = 20_000L

/**
 * Repair items grouped by their source, so the screen can show a header per source and the user
 * can see which sources have the most broken links and act on them selectively. Mirrors the
 * grouping the UpdateErrors screen already does.
 */
data class RepairSourceGroup(
    val sourceId: Long,
    val sourceName: String,
    val items: List<ProposedRepair>,
)

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class RepairLinksViewModel(
    private val updateErrorStore: UpdateErrorStore,
    private val getManga: GetManga,
    private val sourceManager: SourceManager,
    private val networkToLocalManga: NetworkToLocalManga,
    private val migrateMangaUseCase: MigrateMangaUseCase,
    private val updateMangaFromRemote: UpdateMangaFromRemote,
    private val getChapterSummaryByMangaId: GetChapterSummaryByMangaId,
    private val sourcePreferences: SourcePreferences,
) : ViewModel() {

    // Same eligibility rules the global search uses: languages the user reads, sources they
    // didn't hide, pinned sources first — so the secondary resolver never proposes a source
    // the user already told the app to ignore.
    // Bajo 19: read at use time, not frozen at ViewModel construction.
    private val enabledLanguages get() = sourcePreferences.enabledLanguages.get()
    private val disabledSources get() = sourcePreferences.disabledSources.get()
    private val pinnedSources get() = sourcePreferences.pinnedSources.get()

    private val _state = MutableStateFlow(RepairState())
    val state: StateFlow<RepairState> = _state.asStateFlow()

    @Volatile
    private var trackedBrokenIds: Set<Long> = emptySet()

    /** Caps how many source searches run in parallel; shared by the bulk pass and per-item retries. */
    private val searchSemaphore = Semaphore(3)

    /** Medio 10: cross searches get their own bounded permits, never the main passes'. */
    private val crossSemaphore = Semaphore(2)

    /**
     * Reuses the bulk-migration engine for the fuzzy fallback so the two flows agree on what
     * "similar enough" means: the user's configured [SourcePreferences.migrationSimilarityThreshold]
     * (default 40%) gates which fuzzy candidates are worth proposing, and the same deep-search
     * query variants (cleaned title, largest words, etc.) run when the strict exact-title pass
     * found nothing.
     */
    private val smartSearchEngine = SmartSourceSearchEngine(
        extraSearchParams = null,
        eligibleThreshold = sourcePreferences.migrationSimilarityThresholdSanitized() / 100.0,
    )

    private suspend fun rebuildGroups(items: List<ProposedRepair>): List<RepairSourceGroup> {
        return items
            .groupBy { it.currentManga.source }
            .map { (sourceId, groupItems) ->
                val sourceName = sourceManager.getOrStub(sourceId).name.ifBlank { "Source ($sourceId)" }
                RepairSourceGroup(
                    sourceId = sourceId,
                    sourceName = sourceName,
                    items = groupItems,
                )
            }
            .sortedBy { it.sourceName.lowercase() }
    }

    init {
        startSimulation()
        viewModelScope.launch {
            updateErrorStore.errorsFlow.collect { errors ->
                val brokenIds = errors
                    .filter { it.type == UpdateError.ErrorType.BROKEN_LINK }
                    .mapTo(HashSet()) { it.mangaId }
                syncItemsWithErrors(brokenIds)
            }
        }
    }

    @Synchronized
    fun startSimulation() {
        val current = _state.value
        if (current.isLoading || current.isSimulating || current.isMigrating) return

        val brokenErrors = updateErrorStore.getBrokenLinkErrors()
        trackedBrokenIds = brokenErrors.mapTo(HashSet()) { it.mangaId }
        _state.update {
            it.copy(isLoading = true, isSimulating = true, progressCurrent = 0, progressTotal = 0)
        }

        if (brokenErrors.isEmpty()) {
            _state.update {
                it.copy(
                    isLoading = false,
                    isSimulating = false,
                    progressCurrent = 0,
                    progressTotal = 0,
                    items = emptyList(),
                    groups = emptyList(),
                    repairedCount = 0,
                    pendingReviewCount = 0,
                    noMatchCount = 0,
                    searchErrorCount = 0,
                    matchFoundCount = 0,
                    crossSourceCount = 0,
                )
            }
            return
        }

        viewModelScope.launch(Dispatchers.IO) {
            // Solo títulos vigentes en la biblioteca: un error persistido de un manga que ya
            // fue migrado o eliminado (se limpia en la siguiente pasada completa) no debe
            // aparecer jamás como candidato de reparación.
            val brokenMangas = brokenErrors.mapNotNull { err ->
                getManga.await(err.mangaId)
            }.filter { it.favorite }.distinctBy { it.id }

            val initialItems = brokenMangas.map { ProposedRepair(currentManga = it) }
            val initialGroups = rebuildGroups(initialItems)
            _state.update {
                it.copy(
                    isLoading = false,
                    progressCurrent = 0,
                    progressTotal = brokenMangas.size,
                    items = initialItems,
                    groups = initialGroups,
                    repairedCount = 0,
                    pendingReviewCount = 0,
                    noMatchCount = 0,
                    matchFoundCount = 0,
                    crossSourceCount = 0,
                )
            }

            // Concurrencia real: supervisorScope + async(Dispatchers.IO) + awaitAll, con
            // Semaphore(3) solo como límite de paralelismo. Sin delays artificiales: las
            // búsquedas de todas las mangas se lanzan de inmediato y avanzan en paralelo.
            // Fallo J: el lote es supervisor y cada ítem se protege — un fallo inesperado
            // de UN título (una excepción fuera de sus guards internos) queda marcado en
            // el propio ítem como SEARCH_ERROR y la simulación sigue con los demás.
            supervisorScope {
                brokenMangas.map { manga ->
                    async(Dispatchers.IO) {
                        val proposedRepair = try {
                            searchRepair(manga)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            logcat(LogPriority.WARN, e) {
                                "RepairLinks: search for \"${manga.title}\" (manga ${manga.id}) " +
                                    "failed unexpectedly: ${e.message}"
                            }
                            ProposedRepair(
                                currentManga = manga,
                                status = ProposedRepair.Status.SEARCH_ERROR,
                                failureReason = RepairFailureReasonPolicy.classify(e),
                                failureSources = listOfNotNull(sourceManager.get(manga.source)?.name),
                            )
                        }

                        // Publicar el resultado de este item de forma atómica; el progreso
                        // avanza a medida que cada corrutina termina.
                        _state.update { current ->
                            // Medio 5: by manga id, never by captured index.
                            val updatedList = RepairItemUpdate.replaceById(
                                current.items,
                                manga.id,
                                proposedRepair,
                            ) { it.currentManga.id }
                            publishRepairs(current, updatedList, progressDone = current.progressCurrent + 1)
                        }
                    }
                }.awaitAll()
            }

            _state.update { it.copy(isSimulating = false) }
            val latestBrokenIds = updateErrorStore.getBrokenLinkErrors().mapTo(HashSet()) { it.mangaId }
            syncItemsWithErrors(latestBrokenIds)
        }
    }

    /**
     * The secondary resolver: exact-title search across the OTHER installed online sources,
     * with the same eligibility rules the global search applies (user's languages, sources not
     * hidden, pinned sources first). Only single exact-title matches count — a source with two
     * identical titles is ambiguous and skipped (the manual search covers it). Sources are
     * searched in priority order with a shared concurrency cap; once one exact match exists the
     * remaining sources aren't launched, and every search has a hard per-source timeout so a
     * hanging source can't stall the whole item.
     *
     * Bajo 20: a full first page may hide the exact title on page two.
     */
    // FIJO-238: page-2 outcome travels with the results, never swallowed.
    private data class SearchPages(val mangas: List<SManga>, val page2Error: Throwable? = null)

    private suspend fun searchFirstPage(source: Source, title: String): List<SManga> =
        source.getSearchManga(1, title, source.getFilterList()).mangas

    /**
     * Page 2, fetched only when page 1 came back full, under its OWN budget
     * ([PAGE_TWO_TIMEOUT_MS]): page 1 already landed under the caller's pass
     * deadline, so a hung page 2 cannot take page 1's results down with it
     * (the first version ran both pages inside the pass deadline). A page-2
     * timeout lands in [SearchPages.page2Error], exactly like a page-2
     * exception: page 1 results stay usable, but a missing page 2 means the
     * pass is incomplete — callers mark it failed when nothing matched,
     * instead of reporting a clean no-match.
     */
    private suspend fun searchTwoPages(source: Source, title: String, first: List<SManga>): SearchPages {
        if (first.size < SEARCH_PAGE_FULL) return SearchPages(first)
        return try {
            val second = withTimeoutOrNull(PAGE_TWO_TIMEOUT_MS) {
                source.getSearchManga(2, title, source.getFilterList()).mangas
            } ?: return SearchPages(
                first,
                page2Error = java.util.concurrent.TimeoutException(
                    "page 2 did not answer within $PAGE_TWO_TIMEOUT_MS ms",
                ),
            )
            SearchPages((first + second).distinctBy { it.url })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SearchPages(first, page2Error = e)
        }
    }

    private suspend fun crossSourceSearch(manga: Manga): CrossSourceOutcome {
        val title = manga.title
        if (title.isBlank()) return CrossSourceOutcome(emptyList(), hadError = false)

        val sources = sourceManager.getOnlineSources()
            .filter { it.id != manga.source }
            .filter { it.lang in enabledLanguages }
            .filter { "${it.id}" !in disabledSources }
            .sortedWith(
                compareBy(
                    { "${it.id}" !in pinnedSources },
                    { "${it.name.lowercase()} (${it.lang})" },
                ),
            )

        // Medios 6/7/10: deterministic, bounded cross search. The fan-out
        // is capped to the first MAX_CROSS_SOURCES in priority order and
        // runs on its own semaphore so it cannot monopolize the main
        // passes' permits; every capped source is searched (no
        // fastest-wins race), and candidates keep priority order, so the
        // preferred source wins and the "+N more" count is stable.
        val cappedSources = sources.take(MAX_CROSS_SOURCES)
        val perSource = supervisorScope {
            cappedSources.map { source ->
                async(Dispatchers.IO) {
                    crossSemaphore.withPermit {
                        var sourceError: Throwable? = null
                        var page2Error: Throwable? = null
                        // The per-source timeout covers page 1; page 2 runs
                        // afterwards under its own budget (searchTwoPages),
                        // so its hang cannot discard this source's page 1.
                        val first = withTimeoutOrNull(CROSS_SOURCE_TIMEOUT_MS) {
                            when (
                                val outcome = SourceSearchIsolationPolicy.searchIsolated {
                                    searchFirstPage(source, title)
                                }
                            ) {
                                is SourceSearchOutcome.Success -> outcome.results
                                is SourceSearchOutcome.SourceFailed -> {
                                    sourceError = outcome.error
                                    logcat(LogPriority.WARN, outcome.error) {
                                        "CrossSourceResolver: source ${source.id} (${source.name}) " +
                                            "unavailable for \"$title\": ${outcome.error.message}"
                                    }
                                    null
                                }
                            }
                        }
                        if (first == null) {
                            return@withPermit CrossSourceAttempt(null, source.name, sourceError)
                        }
                        val results = when (
                            val outcome = SourceSearchIsolationPolicy.searchIsolated {
                                searchTwoPages(source, title, first)
                            }
                        ) {
                            is SourceSearchOutcome.Success -> {
                                page2Error = outcome.results.page2Error
                                outcome.results.mangas
                            }
                            is SourceSearchOutcome.SourceFailed -> {
                                page2Error = outcome.error
                                first
                            }
                        }
                        // Medio 7: an identical URL slug on ANOTHER source is a
                        // valid candidate, not the broken entry — the same-url
                        // check only applies within the same source, so no
                        // current URL is passed here.
                        val match = TitleMatcher.findMatch(title, "", results)
                        val candidate = (match as? TitleMatcher.MatchResult.AutoAccept)?.let { auto ->
                            CrossSourceCandidate(source, auto.candidate)
                        }
                        if (candidate == null && page2Error != null) {
                            return@withPermit CrossSourceAttempt(null, source.name, page2Error)
                        }
                        CrossSourceAttempt(candidate, null, null)
                    }
                }
            }.awaitAll()
        }
        val foundCandidates = perSource.mapNotNull { it.candidate }
        val failed = perSource.filter { it.failedSourceName != null }
        return CrossSourceOutcome(
            candidates = foundCandidates,
            hadError = failed.isNotEmpty() && foundCandidates.isEmpty(),
            failedSources = failed.mapNotNull { it.failedSourceName },
            lastError = failed.firstNotNullOfOrNull { it.error },
            hadEligibleSources = cappedSources.isNotEmpty(),
        )
    }

    private data class CrossSourceAttempt(
        val candidate: CrossSourceCandidate?,
        val failedSourceName: String?,
        val error: Throwable?,
    )

    /** Re-runs the search of one item whose previous pass ended in SEARCH_ERROR. */
    fun retrySearch(mangaId: Long) {
        if (_state.value.isMigrating || _state.value.isSimulating) return
        viewModelScope.launch(Dispatchers.IO) {
            val item = _state.value.items.firstOrNull { it.currentManga.id == mangaId } ?: return@launch
            if (item.status != ProposedRepair.Status.SEARCH_ERROR &&
                item.status != ProposedRepair.Status.FAILED &&
                item.status != ProposedRepair.Status.NEEDS_REVIEW
            ) {
                return@launch
            }
            _state.update { current ->
                val updatedList = RepairItemUpdate.replaceById(
                    current.items,
                    mangaId,
                    item.copy(status = ProposedRepair.Status.SIMULATING),
                ) { it.currentManga.id }
                publishRepairs(current, updatedList, progressDone = current.progressCurrent)
            }

            val repaired = try {
                searchRepair(item.currentManga)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // Fallo J: mismo guard per-ítem que la simulación — un reintento que
                // revienta inesperadamente queda en el propio ítem, jamás en el padre.
                logcat(LogPriority.WARN, e) {
                    "RepairLinks: retry for \"${item.currentManga.title}\" (manga ${item.currentManga.id}) " +
                        "failed unexpectedly: ${e.message}"
                }
                item.copy(
                    status = ProposedRepair.Status.SEARCH_ERROR,
                    failureReason = RepairFailureReasonPolicy.classify(e),
                    failureSources = listOfNotNull(sourceManager.get(item.currentManga.source)?.name),
                )
            }
            _state.update { current ->
                val updatedList = RepairItemUpdate.replaceById(
                    current.items,
                    mangaId,
                    repaired,
                ) { it.currentManga.id }
                publishRepairs(current, updatedList, progressDone = current.progressCurrent)
            }
        }
    }

    /** Publishes [updatedList] atomically, recomputing every status counter from it. */
    private suspend fun publishRepairs(
        current: RepairState,
        updatedList: List<ProposedRepair>,
        progressDone: Int,
    ): RepairState = current.copy(
        progressCurrent = progressDone,
        items = updatedList,
        groups = rebuildGroups(updatedList),
        matchFoundCount = updatedList.count { it.status == ProposedRepair.Status.MATCH_FOUND },
        crossSourceCount = updatedList.count { it.status == ProposedRepair.Status.CROSS_SOURCE_MATCH },
        pendingReviewCount = updatedList.count { it.status == ProposedRepair.Status.NEEDS_REVIEW },
        noMatchCount = updatedList.count { it.status == ProposedRepair.Status.NO_MATCH },
        searchErrorCount = updatedList.count { it.status == ProposedRepair.Status.SEARCH_ERROR },
    )

    private suspend fun syncItemsWithErrors(brokenIds: Set<Long>) {
        val current = _state.value
        if (current.isLoading || current.isSimulating || current.isMigrating) return

        if ((brokenIds - trackedBrokenIds).isNotEmpty()) {
            startSimulation()
            return
        }

        trackedBrokenIds = brokenIds
        _state.update { state ->
            if (state.isLoading || state.isSimulating || state.isMigrating) {
                state
            } else {
                val updatedItems = state.items.filter { item ->
                    item.status == ProposedRepair.Status.REPAIRED ||
                        item.status == ProposedRepair.Status.FAILED ||
                        item.currentManga.id in brokenIds
                }
                if (updatedItems.size == state.items.size) {
                    state
                } else {
                    publishRepairs(state, updatedItems, progressDone = state.progressCurrent)
                }
            }
        }
    }

    /**
     * Runs the migration for ONE item: verifies the target actually has chapters (a broken
     * migration would strand the user's read state on an empty stub), then migrates and clears
     * the broken-link error. Used by the bulk pass (same-source exact matches) and by the
     * per-item Repair button (cross-source candidates).
     */
    private suspend fun migrateOne(item: ProposedRepair): ProposedRepair {
        val candidate = item.proposedManga
            ?: return item.copy(status = ProposedRepair.Status.FAILED)
        val targetSourceId = item.targetSourceId ?: item.currentManga.source
        // Medio 8: destination identity BEFORE any DB effect — never migrate
        // onto the broken entry itself, and never silently merge onto an
        // existing favorite.
        val preVerdict = RepairItemUpdate.destinationVerdict(
            currentId = item.currentManga.id,
            currentSourceId = item.currentManga.source,
            currentUrl = item.currentManga.url,
            targetLocalId = null,
            targetSourceId = targetSourceId,
            targetUrl = candidate.url,
            targetIsFavorite = false,
        )
        if (preVerdict == RepairItemUpdate.DestinationVerdict.SAME_ENTRY) {
            return item.copy(
                status = ProposedRepair.Status.NEEDS_REVIEW,
                reason = "Target is the broken entry itself",
            )
        }
        // FIJO-238: the deadline covers only PREPARATION (resolve the
        // local target, fetch its chapters). The migration itself runs
        // outside the deadline: cancelling it mid-apply could leave the
        // item marked FAILED with a null failureReason after the move
        // had already been applied. A preparation timeout therefore
        // always means "nothing was migrated", and says so.
        val targetName = item.targetSourceName ?: sourceManager.get(targetSourceId)?.name
        fun failed(e: Exception): ProposedRepair {
            updateErrorStore.incrementRetryCount(item.currentManga.id)
            return item.copy(
                status = ProposedRepair.Status.FAILED,
                failureReason = RepairFailureReasonPolicy.classify(e),
                failureSources = listOfNotNull(targetName),
            )
        }
        val prepared = withTimeoutOrNull(MIGRATE_ONE_TIMEOUT_MS) {
            try {
                val localTarget = networkToLocalManga(candidate.toDomainManga(targetSourceId))
                val verdict = RepairItemUpdate.destinationVerdict(
                    currentId = item.currentManga.id,
                    currentSourceId = item.currentManga.source,
                    currentUrl = item.currentManga.url,
                    targetLocalId = localTarget.id,
                    targetSourceId = targetSourceId,
                    targetUrl = candidate.url,
                    targetIsFavorite = localTarget.favorite,
                )
                when {
                    verdict != RepairItemUpdate.DestinationVerdict.OK -> null to item.copy(
                        status = ProposedRepair.Status.NEEDS_REVIEW,
                        reason = when (verdict) {
                            RepairItemUpdate.DestinationVerdict.SAME_ENTRY ->
                                "Target is the broken entry itself"
                            else -> "Target already exists as a favorite"
                        },
                    )
                    else -> {
                        // Verify the target actually has chapters before migrating to it.
                        updateMangaFromRemote(localTarget, fetchChapters = true).getOrThrow()
                        val summary = getChapterSummaryByMangaId.await(localTarget.id)
                        if (summary.chapterCount <= 0L) {
                            null to item.copy(
                                status = ProposedRepair.Status.NEEDS_REVIEW,
                                reason = "Target has no chapters",
                            )
                        } else {
                            localTarget to null
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null to failed(e)
            }
        } ?: return failed(
            java.util.concurrent.TimeoutException(
                "Migration preparation timed out; nothing was migrated",
            ),
        ).copy(reason = "Migration preparation timed out; nothing was migrated")
        val (localTarget, terminal) = prepared
        if (terminal != null) return terminal
        return try {
            migrateMangaUseCase(
                current = item.currentManga,
                target = localTarget!!,
                replace = true,
            )
            updateErrorStore.removeErrorsForManga(item.currentManga.id)
            item.copy(
                status = ProposedRepair.Status.REPAIRED,
                failureReason = null,
                failureSources = emptyList(),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed(e)
        }
    }

    /**
     * Per-item repair, the manual confirmation for cross-source candidates (and same-source
     * exact matches): migrates exactly this item to its proposed target.
     */
    fun repairSingle(mangaId: Long) {
        if (_state.value.isMigrating || _state.value.isSimulating) return
        viewModelScope.launch(Dispatchers.IO) {
            val index = _state.value.items.indexOfFirst { it.currentManga.id == mangaId }
            if (index < 0) return@launch
            val item = _state.value.items[index]
            // Medio 9: NEEDS_REVIEW with a candidate is confirmable too.
            if (item.status != ProposedRepair.Status.CROSS_SOURCE_MATCH &&
                item.status != ProposedRepair.Status.MATCH_FOUND &&
                !(item.status == ProposedRepair.Status.NEEDS_REVIEW && item.proposedManga != null)
            ) {
                return@launch
            }

            _state.update { it.copy(isMigrating = true, progressTotal = 1, progressCurrent = 0) }
            val updatedItem = migrateOne(item)
            val currentItems = RepairItemUpdate.replaceById(
                _state.value.items,
                mangaId,
                updatedItem,
            ) { it.currentManga.id }
            _state.update { state ->
                state.copy(
                    isMigrating = false,
                    progressCurrent = 1,
                    items = currentItems,
                    groups = rebuildGroups(currentItems),
                    repairedCount = currentItems.count { it.status == ProposedRepair.Status.REPAIRED },
                    matchFoundCount = currentItems.count { it.status == ProposedRepair.Status.MATCH_FOUND },
                    crossSourceCount = currentItems.count { it.status == ProposedRepair.Status.CROSS_SOURCE_MATCH },
                    pendingReviewCount = currentItems.count { it.status == ProposedRepair.Status.NEEDS_REVIEW },
                    noMatchCount = currentItems.count { it.status == ProposedRepair.Status.NO_MATCH },
                    searchErrorCount = currentItems.count { it.status == ProposedRepair.Status.SEARCH_ERROR },
                )
            }
            val latestBrokenIds = updateErrorStore.getBrokenLinkErrors().mapTo(HashSet()) { it.mangaId }
            syncItemsWithErrors(latestBrokenIds)
        }
    }

    /**
     * The fork.86 chapter preference at the auto-acceptance point: how many chapters
     * [candidate] trails the library copy by when that BLOCKS its auto-acceptance
     * (more than [ChapterDifferencePolicy.MAX_PREFERRED_CHAPTERS_BEHIND] behind), or
     * null when the pick may proceed. Every unknown is a null: the candidate's count
     * comes from ONE chapter-list fetch on its own source — the only new request
     * this preference pays, fired only once an exact candidate is about to be
     * auto-accepted, never for candidates the passes already discarded — and a
     * failed/timed-out fetch, an unreported count (0) or an unreadable library
     * count all leave the pick untouched (the policy's not-judged semantics). The
     * library count is the LOCAL chapter summary: no network.
     */
    private suspend fun chaptersBehindBlockingAutoAccept(
        manga: Manga,
        candidate: SManga,
        source: Source,
    ): Int? {
        val candidateCount = searchSemaphore.withPermit {
            withTimeoutOrNull(CHAPTER_GATE_TIMEOUT_MS) {
                try {
                    source.getMangaUpdate(
                        candidate,
                        emptyList(),
                        fetchDetails = false,
                        fetchChapters = true,
                    ).chapters.size.takeIf { it > 0 }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logcat(LogPriority.WARN, e) {
                        "RepairLinks: chapter count for \"${candidate.title}\" " +
                            "could not be fetched: ${e.message}"
                    }
                    null
                }
            }
        }
        val originalCount = try {
            getChapterSummaryByMangaId.await(manga.id).chapterCount.toInt()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            0
        }
        if (ChapterDifferencePolicy.autoPickAllowed(originalCount, candidateCount)) return null
        // Not allowed implies a known candidate count (null/0 are never judged).
        return ChapterDifferencePolicy.chaptersBehind(originalCount, candidateCount!!)
    }

    /**
     * The two-pass search for one broken manga: the strict exact-title pass first, then the
     * deep-search fallback. A failing search is remembered per pass: when neither produced a
     * candidate but at least one errored (network down, source error), the item lands on
     * [ProposedRepair.Status.SEARCH_ERROR] — retryable — instead of being shown as a clean
     * "no match", which used to pass a network outage off as the title not existing anywhere.
     */
    private suspend fun searchRepair(manga: Manga): ProposedRepair {
        val source = sourceManager.get(manga.source)
        // Fila «mostrar el MOTIVO del fallo»: the last error of each pass — the item's
        // SEARCH_ERROR verdict carries it (classified) so «Fallo» stops being the only clue.
        var exactError: Throwable? = null
        var deepError: Throwable? = null

        var exactFailed = false
        val exactResult = if (source != null) {
            searchSemaphore.withPermit {
                try {
                    // B-2 (audit B, alto 3): per-pass deadline, same pattern
                    // and budget as the cross pass and the chapter gate.
                    // Null = timed out: the pass is marked failed/incomplete
                    // below, never a clean no-match. The deadline covers
                    // page 1; page 2 runs afterwards under its own budget
                    // (searchTwoPages), so its hang cannot discard page 1.
                    val first = RepairPassDeadline.run {
                        withContext(Dispatchers.IO) {
                            searchFirstPage(source, manga.title)
                        }
                    }
                    if (first == null) {
                        exactFailed = true
                        TitleMatcher.MatchResult.NeedsReview(
                            TitleMatcher.MatchResult.NeedsReview.Reason.NO_MATCH,
                        )
                    } else {
                        val pages = withContext(Dispatchers.IO) {
                            searchTwoPages(source, manga.title, first)
                        }
                        val match = TitleMatcher.findMatch(manga.title, manga.url, pages.mangas)
                        if (pages.page2Error != null &&
                            match !is TitleMatcher.MatchResult.AutoAccept
                        ) {
                            exactFailed = true
                            exactError = pages.page2Error
                        }
                        match
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // The deep pass below still runs (its other queries may get through), but
                    // the outage is remembered in case it produces nothing either.
                    exactFailed = true
                    exactError = e
                    TitleMatcher.MatchResult.NeedsReview(
                        TitleMatcher.MatchResult.NeedsReview.Reason.NO_MATCH,
                    )
                }
            }
        } else {
            TitleMatcher.MatchResult.NeedsReview(
                TitleMatcher.MatchResult.NeedsReview.Reason.NO_MATCH,
            )
        }

        // The status fold lives in the pure RepairOutcomePolicy (JVM-tested); this
        // function owns the network passes and attaches the candidates the policy
        // never sees. Behavior is unchanged — the policy was extracted verbatim from
        // this tree. The passes run in the same order and only when the policy's
        // inputs require them (deep: NO_MATCH with the source present; cross: nothing
        // found by the exact or deep passes).
        var deepFailed = false
        var deepResult: RepairOutcomePolicy.DeepPick? = null
        var deepPickManga: SManga? = null
        var crossResult: RepairOutcomePolicy.CrossOutcome? = null
        var crossCandidates: List<CrossSourceCandidate> = emptyList()
        var crossFailedSources: List<String> = emptyList()
        var crossLastError: Throwable? = null

        if (exactResult is TitleMatcher.MatchResult.NeedsReview &&
            exactResult.reason == TitleMatcher.MatchResult.NeedsReview.Reason.NO_MATCH &&
            source != null
        ) {
            // Boxed so a deadline cut (outer null) is distinguishable from
            // a completed search that found nothing (inner null): only the
            // cut marks the pass incomplete.
            val deepBoxed = try {
                searchSemaphore.withPermit {
                    RepairPassDeadline.run {
                        listOf(smartSearchEngine.deepSearch(source, manga.title, manga.url))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                deepFailed = true
                deepError = e
                listOf(null)
            }
            if (deepBoxed == null) {
                deepFailed = true
            }
            val fuzzy = deepBoxed?.firstOrNull()
            deepResult = fuzzy?.let {
                RepairOutcomePolicy.DeepPick(isExactTitle = it.isExactTitle, similarity = it.similarity)
            }
            deepPickManga = fuzzy?.manga?.toSManga()
            if (fuzzy == null) {
                // Primary resolver exhausted — no trace of the title in its own source
                // (or the source itself errored). Second chance: the secondary resolver
                // looks for an exact title match in the OTHER installed sources.
                val cross = crossSourceSearch(manga)
                crossResult =
                    RepairOutcomePolicy.CrossOutcome(cross.candidates.size, cross.hadError, cross.hadEligibleSources)
                crossCandidates = cross.candidates
                crossFailedSources = cross.failedSources
                crossLastError = cross.lastError
            }
        } else if (exactResult is TitleMatcher.MatchResult.NeedsReview &&
            exactResult.reason == TitleMatcher.MatchResult.NeedsReview.Reason.NO_MATCH &&
            source == null
        ) {
            // Only reachable with source == null: the primary resolver doesn't exist —
            // extension missing or uninstalled. Exactly the case where the secondary
            // resolver matters most.
            val cross = crossSourceSearch(manga)
            crossResult =
                RepairOutcomePolicy.CrossOutcome(cross.candidates.size, cross.hadError, cross.hadEligibleSources)
            crossCandidates = cross.candidates
            crossFailedSources = cross.failedSources
            crossLastError = cross.lastError
        }

        val outcome = RepairOutcomePolicy.resolve(
            sourceAvailable = source != null,
            exact = exactResult,
            exactFailed = exactFailed,
            deep = deepResult,
            deepFailed = deepFailed,
            cross = crossResult,
        )
        return when (outcome.status) {
            RepairOutcomePolicy.Status.MATCH_FOUND -> {
                val candidate = when (exactResult) {
                    is TitleMatcher.MatchResult.AutoAccept -> exactResult.candidate
                    // The deep pass found it; the policy contract guarantees an exact
                    // deep pick exists in this branch (MATCH_FOUND requires either an
                    // AutoAccept from the strict pass or an exact deep pick).
                    else -> deepPickManga
                }
                // Fork.86 chapter preference: an exact candidate more than 6 chapters
                // behind the library copy is NOT auto-accepted — it goes to review
                // with the delay as its visible reason, candidate attached, and never
                // enters the bulk pass (which filters on MATCH_FOUND). Unknown counts
                // never block (see chaptersBehindBlockingAutoAccept).
                val behind = if (candidate != null && source != null) {
                    chaptersBehindBlockingAutoAccept(manga, candidate, source)
                } else {
                    null
                }
                if (behind != null && candidate != null) {
                    ProposedRepair(
                        currentManga = manga,
                        proposedManga = candidate,
                        status = ProposedRepair.Status.NEEDS_REVIEW,
                        isExactMatch = true,
                        reason = "Candidate is $behind chapters behind",
                    )
                } else {
                    ProposedRepair(
                        currentManga = manga,
                        proposedManga = candidate,
                        status = ProposedRepair.Status.MATCH_FOUND,
                        isExactMatch = true,
                    )
                }
            }
            RepairOutcomePolicy.Status.CROSS_SOURCE_MATCH -> {
                val first = crossCandidates.firstOrNull()
                if (first != null) {
                    ProposedRepair(
                        currentManga = manga,
                        proposedManga = first.manga,
                        status = ProposedRepair.Status.CROSS_SOURCE_MATCH,
                        targetSourceId = first.source.id,
                        targetSourceName = first.source.name.ifBlank { "Source (${first.source.id})" },
                        crossSourceExtraMatches = outcome.crossSourceExtraMatches,
                    )
                } else {
                    // Defensive: the policy only emits CROSS_SOURCE_MATCH with
                    // candidates; keep the item reviewable if that ever breaks.
                    ProposedRepair(currentManga = manga, status = ProposedRepair.Status.NEEDS_REVIEW)
                }
            }
            RepairOutcomePolicy.Status.SEARCH_ERROR -> ProposedRepair(
                currentManga = manga,
                status = ProposedRepair.Status.SEARCH_ERROR,
                failureReason = RepairFailureReasonPolicy.classify(exactError ?: deepError ?: crossLastError),
                failureSources = buildList {
                    // The own source only counts when one of ITS passes threw; a clean
                    // own-source NO_MATCH with cross failures blames only those.
                    if (exactFailed || deepFailed) {
                        source?.name?.takeIf { it.isNotBlank() }?.let(::add)
                    }
                    addAll(crossFailedSources)
                },
            )
            RepairOutcomePolicy.Status.NO_MATCH -> ProposedRepair(
                currentManga = manga,
                status = ProposedRepair.Status.NO_MATCH,
            )
            RepairOutcomePolicy.Status.NEEDS_REVIEW -> ProposedRepair(
                currentManga = manga,
                proposedManga = when {
                    // The defensive without-evidence variant still carries its candidate.
                    exactResult is TitleMatcher.MatchResult.AutoAcceptWithoutEvidence ->
                        exactResult.candidate
                    // A fuzzy deep pick keeps its candidate for the item-by-item review.
                    outcome.matchScore != null -> deepPickManga
                    else -> null
                },
                status = ProposedRepair.Status.NEEDS_REVIEW,
                isExactMatch = outcome.isExactMatch,
                matchScore = outcome.matchScore,
                reason = outcome.reason,
            )
        }
    }

    fun executeRepair(limit: Int? = null) {
        if (_state.value.isMigrating || _state.value.isSimulating) return

        viewModelScope.launch(Dispatchers.IO) {
            _state.update { it.copy(isMigrating = true, progressCurrent = 0) }

            val eligibleIds = _state.value.items
                .filter { it.status == ProposedRepair.Status.MATCH_FOUND }
                .map { it.currentManga.id }
                .let { if (limit != null) it.take(limit) else it }

            if (eligibleIds.isEmpty()) {
                _state.update { it.copy(isMigrating = false) }
                return@launch
            }

            _state.update { it.copy(progressTotal = eligibleIds.size) }

            var currentItems = _state.value.items
            var processed = 0

            for (mangaId in eligibleIds) {
                val item = currentItems.firstOrNull { it.currentManga.id == mangaId }
                if (item?.proposedManga == null) {
                    processed++
                    continue
                }

                currentItems = RepairItemUpdate.replaceById(
                    currentItems,
                    mangaId,
                    migrateOne(item),
                ) { it.currentManga.id }

                processed++

                val currentList = currentItems.toList()
                val currentGroups = rebuildGroups(currentList)
                _state.update { state ->
                    state.copy(
                        progressCurrent = processed,
                        items = currentList,
                        groups = currentGroups,
                        repairedCount = currentItems.count { it.status == ProposedRepair.Status.REPAIRED },
                        matchFoundCount = currentItems.count { it.status == ProposedRepair.Status.MATCH_FOUND },
                        crossSourceCount = currentItems.count { it.status == ProposedRepair.Status.CROSS_SOURCE_MATCH },
                        pendingReviewCount = currentItems.count { it.status == ProposedRepair.Status.NEEDS_REVIEW },
                        noMatchCount = currentItems.count { it.status == ProposedRepair.Status.NO_MATCH },
                        searchErrorCount = currentItems.count { it.status == ProposedRepair.Status.SEARCH_ERROR },
                    )
                }
            }

            _state.update { it.copy(isMigrating = false) }
            val latestBrokenIds = updateErrorStore.getBrokenLinkErrors().mapTo(HashSet()) { it.mangaId }
            syncItemsWithErrors(latestBrokenIds)
        }
    }
}
