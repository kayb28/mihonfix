package eu.kanade.tachiyomi.ui.browse.source.globalsearch

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.produceState
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.source.SourceHealthStore
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.applyEnabledContentFilters
import eu.kanade.tachiyomi.source.model.SManga
import fork.core.search.DescriptionSearchPolicy
import fork.core.search.SearchRelevancePolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import logcat.LogPriority
import logcat.logcat
import mihon.domain.manga.model.toDomainManga
import tachiyomi.core.common.preference.toggle
import tachiyomi.data.source.SourceDescriptionFetcher
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.source.local.isLocal

abstract class SearchViewModel(
    initialState: State = State(),
    sourcePreferences: SourcePreferences,
    private val sourceManager: SourceManager,
    private val extensionManager: ExtensionManager,
    private val networkToLocalManga: NetworkToLocalManga,
    private val getManga: GetManga,
    private val preferences: SourcePreferences,
    private val sourceHealthStore: SourceHealthStore,
    // Description rescue: the shared detail-fetch machinery Explorar uses
    // (SourcePagingSource) — bounded, throttled and cached by SourceDescriptionFetcher.
    private val descriptionFetcher: SourceDescriptionFetcher,
) : ViewModel() {

    val state: StateFlow<State>
        field = MutableStateFlow<State>(initialState)

    // Subclasses can't touch the backing field (Kotlin forbids a visibility modifier on one),
    // so state writes from them go through here.
    protected fun updateState(function: (State) -> State) {
        state.update(function)
    }

    private val coroutineDispatcher = Dispatchers.IO.limitedParallelism(5)
    private var searchJob: Job? = null

    private val enabledLanguages = sourcePreferences.enabledLanguages.get()
    private val disabledSources = sourcePreferences.disabledSources.get()
    protected val pinnedSources = sourcePreferences.pinnedSources.get()

    private var lastQuery: String? = null
    private var lastSourceFilter: SourceFilter? = null

    protected var extensionFilter: String? = null

    open val sortComparator = { map: Map<Source, SearchItemResult> ->
        compareBy<Source>(
            { (map[it] as? SearchItemResult.Success)?.isEmpty ?: true },
            { "${it.id}" !in pinnedSources },
            { "${it.name.lowercase()} (${it.lang})" },
        )
    }

    init {
        viewModelScope.launch {
            preferences.globalSearchFilterState.changes().collectLatest { onlyShowHasResults ->
                state.update { it.copy(onlyShowHasResults = onlyShowHasResults) }
            }
        }
    }

    @Composable
    fun getManga(initialManga: Manga): androidx.compose.runtime.State<Manga> {
        return produceState(initialValue = initialManga) {
            getManga.subscribe(initialManga.url, initialManga.source)
                .filterNotNull()
                .collectLatest { manga ->
                    value = manga
                }
        }
    }

    open suspend fun getEnabledSources(): List<Source> {
        return sourceManager.getAll()
            .filter { (it.lang in enabledLanguages || it.isLocal()) && "${it.id}" !in disabledSources }
            .sortedWith(
                compareBy(
                    { "${it.id}" !in pinnedSources },
                    { "${it.name.lowercase()} (${it.lang})" },
                ),
            )
    }

    private suspend fun getSelectedSources(): List<Source> {
        val enabledSources = getEnabledSources()

        val filter = extensionFilter
        if (filter.isNullOrEmpty()) {
            return enabledSources
        }

        return extensionManager.getLoadedExtensions()
            .filter { it.pkgName == filter }
            .flatMap { it.sources }
            .filter { it in enabledSources }
    }

    fun updateSearchQuery(query: String?) {
        state.update { it.copy(searchQuery = query) }
    }

    fun setSourceFilter(filter: SourceFilter) {
        state.update { it.copy(sourceFilter = filter) }
        search()
    }

    fun toggleFilterResults() {
        preferences.globalSearchFilterState.toggle()
    }

    fun search() {
        val query = state.value.searchQuery
        val sourceFilter = state.value.sourceFilter

        if (query.isNullOrBlank()) return

        val sameQuery = this.lastQuery == query
        if (sameQuery && this.lastSourceFilter == sourceFilter) return

        this.lastQuery = query
        this.lastSourceFilter = sourceFilter

        searchJob?.cancel()

        searchJob = viewModelScope.launch(Dispatchers.IO) {
            val sources = getSelectedSources()

            // Reuse previous results if possible
            if (sameQuery) {
                val existingResults = state.value.items
                updateItems(
                    sources
                        .associateWith { existingResults[it] ?: SearchItemResult.Loading },
                )
            } else {
                updateItems(
                    sources
                        .associateWith { SearchItemResult.Loading },
                )
            }

            sources.map { source ->
                async {
                    if (state.value.items[source] !is SearchItemResult.Loading) {
                        return@async
                    }

                    try {
                        val page = withContext(coroutineDispatcher) {
                            source.getSearchManga(1, query, source.getFilterList())
                        }

                        val searchResults = source.applyEnabledContentFilters(
                            page.mangas,
                            preferences.enabledContentFilterIds(source.id),
                        )

                        // P6: the global and migration searches call source.getSearchManga
                        // DIRECTLY (the line above) and never ride SourceSearchPagingSource's
                        // postFilter, so the «Filtrar resultados irrelevantes» switch changed
                        // nothing on them — a source answering a query with its WHOLE catalogue
                        // got through untouched (same results with the switch on and off). Same
                        // wire as postFilter: title-only criterion (fork.core.search.SearchRelevancePolicy
                        // — tolerant: stopwords never decide, accents and thousand dots normalize,
                        // a query with no significant tokens never filters) and the same INFO
                        // «SearchFilter:» audit log per discard. One wire covers both screens —
                        // GlobalSearchViewModel and MigrateSearchViewModel inherit this search().
                        // The link repair and migration engines keep their DIRECT getSearchManga
                        // with their own candidate scoring (SmartSourceSearchEngine,
                        // RepairLinksViewModel — INTOCABLE, R10).
                        //
                        // P6-rescate (descripción): a result the title filter DROPPED gets one
                        // description chance before it goes — a strong query→description match
                        // per DescriptionSearchPolicy rescues it (the same criterion Explorar's
                        // TITLE_OR_DESCRIPTION mode uses), through the SAME machinery as
                        // SourcePagingSource: fetches only for dropped candidates with an
                        // unknown description (the undecided), capped per source by
                        // SourceDescriptionFetcher.MAX_FETCHES_PER_PAGE (page 1 is all this wire
                        // loads), 3 in flight globally, 6 s each, LRU-cached — no unlimited
                        // fan-out. A one-word query never decides by description, so no fetch
                        // fires at all. Every rescue logs its own INFO «SearchFilter:» line. The
                        // toggle OFF keeps the pre-rescue behaviour bit a bit, fetches included.
                        val rescuedByDescription: Set<String>
                        val relevantResults = if (preferences.filterIrrelevantSearchResults.get()) {
                            val (kept, dropped) = searchResults.partition {
                                SearchRelevancePolicy.isRelevant(query, it.title)
                            }
                            val rescued = rescueDroppedByDescription(source, query, searchResults, dropped)
                            rescuedByDescription = rescued.map { it.url }.toSet()
                            dropped.filter { it.url !in rescuedByDescription }.forEach {
                                logcat(LogPriority.INFO) {
                                    "SearchFilter: ${source.name} descartó «${it.title}» (sin tokens de «$query»)"
                                }
                            }
                            rescued.forEach {
                                logcat(LogPriority.INFO) {
                                    "SearchFilter: ${source.name} rescató «${it.title}» (descripción coincide con «$query»)"
                                }
                            }
                            kept + rescued
                        } else {
                            rescuedByDescription = emptySet()
                            searchResults
                        }

                        val titles = relevantResults
                            .map { it.toDomainManga(source.id) }
                            .distinctBy { it.url }
                            .let { networkToLocalManga(it) }
                        sourceHealthStore.recordSuccess(source.id)

                        if (isActive) {
                            updateItem(source, SearchItemResult.Success(titles, rescuedByDescription))
                        }
                    } catch (e: Exception) {
                        if (e !is CancellationException) sourceHealthStore.recordFailure(source.id, e)
                        if (isActive) {
                            updateItem(source, SearchItemResult.Error(e))
                        }
                    }
                }
            }
                .awaitAll()
        }
    }

    private fun updateItems(items: Map<Source, SearchItemResult>) {
        state.update {
            it.copy(
                items = items
                    .toSortedMap(sortComparator(items)),
            )
        }
    }

    /**
     * P6-rescate (descripción): the description chance of the candidates P6 dropped — the
     * ONLY ones judged or fetched here; a title hit pays nothing. Decided candidates (the
     * description came with the search result) cost no request; the undecided (blank
     * description) get a detail fetch through the shared SourceDescriptionFetcher, capped
     * at [SourceDescriptionFetcher.MAX_FETCHES_PER_PAGE] per source — the same budget
     * SourcePagingSource.postFilter spends per page, and this wire only ever loads page 1.
     * The criterion is DescriptionSearchPolicy's query→description rule — the exact
     * TITLE_OR_DESCRIPTION rescue Explorar runs — so a source that translates or renames
     * the title still surfaces the work when its synopsis carries a significant query
     * token. Page-boilerplate tokens shared by most of the page's descriptions never rescue
     * ([commonTokens], same as Explorar). A query whose significant tokens number under 2
     * can never decide by description (the policy's own rule: too many false positives), so
     * the whole rescue is skipped and NOT ONE request fires. A fetch failure, a timeout or
     * a source without detail support yields null — Undecided, never a match — and the
     * candidate stays dropped, exactly as in Explorar.
     */
    private suspend fun rescueDroppedByDescription(
        source: Source,
        query: String,
        page: List<SManga>,
        dropped: List<SManga>,
    ): List<SManga> {
        if (dropped.isEmpty()) return emptyList()
        if (SearchRelevancePolicy.significantTokens(query).size < 2) return emptyList()
        val common = DescriptionSearchPolicy.commonTokens(page.map { it.description })
        val rescued = mutableListOf<SManga>()
        val undecided = mutableListOf<SManga>()
        for (manga in dropped) {
            val description = manga.description
            if (description.isNullOrBlank()) {
                undecided += manga
            } else if (DescriptionSearchPolicy.matchesDescription(query, description, common)) {
                rescued += manga
            }
        }
        val fetched = coroutineScope {
            undecided.take(SourceDescriptionFetcher.MAX_FETCHES_PER_PAGE)
                .map { manga ->
                    async { manga to descriptionFetcher.fetch(source, manga.url, manga.description) }
                }
                .awaitAll()
        }
        for ((manga, description) in fetched) {
            if (description != null && DescriptionSearchPolicy.matchesDescription(query, description, common)) {
                rescued += manga
            }
        }
        return rescued
    }

    private fun updateItem(source: Source, result: SearchItemResult) {
        state.update { currentState ->
            val newItems = currentState.items + (source to result)
            currentState.copy(
                items = newItems.toSortedMap(sortComparator(newItems)),
            )
        }
    }

    fun setMigrateDialog(currentId: Long, target: Manga) {
        viewModelScope.launch(Dispatchers.IO) {
            val current = getManga.await(currentId) ?: return@launch
            state.update { it.copy(dialog = Dialog.Migrate(target, current)) }
        }
    }

    fun clearDialog() {
        state.update { it.copy(dialog = null) }
    }

    @Immutable
    data class State(
        val from: Manga? = null,
        val searchQuery: String? = null,
        val sourceFilter: SourceFilter = SourceFilter.PinnedOnly,
        val onlyShowHasResults: Boolean = false,
        val items: Map<Source, SearchItemResult> = mapOf(),
        val dialog: Dialog? = null,
    ) {
        val progress: Int = items.count { it.value !is SearchItemResult.Loading }
        val total: Int = items.size
        val filteredItems = items.filter { (_, result) -> result.isVisible(onlyShowHasResults) }
    }

    sealed interface Dialog {
        data class Migrate(val target: Manga, val current: Manga) : Dialog
    }
}

enum class SourceFilter {
    All,
    PinnedOnly,
}

sealed interface SearchItemResult {
    data object Loading : SearchItemResult

    data class Error(
        val throwable: Throwable,
    ) : SearchItemResult

    data class Success(
        val result: List<Manga>,
        /**
         * URLs of the results P6 dropped that a strong description match rescued — the
         * candidates whose TITLE missed but whose DESCRIPTION hit. The migration screen
         * marks them («coincidencia por descripción») and never lets them auto-select into
         * the bulk run; global search shows them last in their source's row.
         */
        val rescuedByDescription: Set<String> = emptySet(),
    ) : SearchItemResult {
        val isEmpty: Boolean
            get() = result.isEmpty()
    }

    fun isVisible(onlyShowHasResults: Boolean): Boolean {
        return !onlyShowHasResults || (this is Success && !this.isEmpty)
    }
}
