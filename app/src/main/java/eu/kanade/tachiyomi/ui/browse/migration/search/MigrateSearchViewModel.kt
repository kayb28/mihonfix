package eu.kanade.tachiyomi.ui.browse.migration.search

import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metrox.viewmodel.ManualViewModelAssistedFactory
import dev.zacsweers.metrox.viewmodel.ManualViewModelAssistedFactoryKey
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.source.SourceHealthStore
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.SearchItemResult
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.SearchViewModel
import fork.core.search.SearchQueryPolicy
import kotlinx.coroutines.launch
import tachiyomi.data.source.SourceDescriptionFetcher
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.source.service.SourceManager

@AssistedInject
class MigrateSearchViewModel(
    @Assisted val mangaId: Long,
    private val sourcePreferences: SourcePreferences,
    extensionManager: ExtensionManager,
    networkToLocalManga: NetworkToLocalManga,
    getManga: GetManga,
    preferences: SourcePreferences,
    private val sourceManager: SourceManager,
    sourceHealthStore: SourceHealthStore,
    private val descriptionFetcher: SourceDescriptionFetcher,
) : SearchViewModel(
    sourcePreferences = sourcePreferences,
    sourceManager = sourceManager,
    extensionManager = extensionManager,
    networkToLocalManga = networkToLocalManga,
    getManga = getManga,
    preferences = preferences,
    sourceHealthStore = sourceHealthStore,
    descriptionFetcher = descriptionFetcher,
) {
    @AssistedFactory
    @ManualViewModelAssistedFactoryKey
    @ContributesIntoMap(AppScope::class)
    interface Factory : ManualViewModelAssistedFactory {
        fun create(mangaId: Long): MigrateSearchViewModel
    }

    private val migrationSources by lazy { sourcePreferences.migrationSources.get() }

    // fork.86: the outgoing query leaves CLEANED, like the migration list's does
    // (fork.85 SearchQueryPolicy) — the period glued to a word («Espada.») emptied
    // whole sources. Any query typed on this screen is cleaned on its way out too.
    override fun effectiveQuery(query: String): String = SearchQueryPolicy.clean(query)

    // fork.86: the candidacy rule of single-title migration (title OR description)
    // is not optional — the partition + description rescue of SearchViewModel.search()
    // run even with the «Filtrar resultados irrelevantes» switch OFF. The switch
    // keeps governing Explorar only.
    override val alwaysApplyRelevanceCriterion: Boolean = true

    /**
     * fork.86: the raw title as the second pass, for a source that answered the
     * cleaned query with zero results. The query in flight usually IS the cleaned
     * title (the init below cleans it), so the raw spelling is recovered from the
     * library work in the state; a query the user typed with its punctuation still
     * on is its own fallback.
     */
    override fun rawQueryFallback(query: String): String? {
        if (query != SearchQueryPolicy.clean(query)) return query
        val rawTitle = state.value.from?.title ?: return null
        return rawTitle.takeIf { it != query && SearchQueryPolicy.clean(it) == query }
    }

    override val sortComparator = { map: Map<Source, SearchItemResult> ->
        compareBy<Source>(
            { (map[it] as? SearchItemResult.Success)?.isEmpty ?: true },
            { migrationSources.indexOf(it.id) },
        )
    }

    init {
        viewModelScope.launch {
            val manga = getManga.await(mangaId)!!
            updateState {
                it.copy(
                    from = manga,
                    // fork.86: the search starts from the CLEANED title (the raw
                    // spelling survives in `from` — the raw fallback reads it there).
                    searchQuery = SearchQueryPolicy.clean(manga.title),
                )
            }
            search()
        }
    }

    override suspend fun getEnabledSources(): List<Source> {
        return sourcePreferences.eligibleMigrationSourceIds(migrationSources)
            .mapNotNull { sourceManager.get(it) }
    }
}
