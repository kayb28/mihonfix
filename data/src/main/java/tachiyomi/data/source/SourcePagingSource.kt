package tachiyomi.data.source

import androidx.paging.PagingState
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import fork.core.search.DescriptionSearchPolicy
import fork.core.search.DescriptionSearchPolicy.DescriptionSearchMode
import fork.core.search.SearchRelevancePolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import logcat.LogPriority
import logcat.logcat
import mihon.domain.manga.model.toDomainManga
import tachiyomi.domain.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.repository.SourcePagingSource

class SourceSearchPagingSource(
    source: suspend () -> Source,
    private val query: String,
    private val filters: FilterList,
    networkToLocalManga: NetworkToLocalManga,
    private val filterIrrelevantResults: () -> Boolean,
    // Description search: the mode enum (same key the app exposes in Ajustes →
    // Explorar) and the detail fetcher for undecided candidates.
    private val descriptionMode: () -> DescriptionSearchMode,
    private val fetchDescription: suspend (Source, String, String?) -> String?,
) : BaseSourcePagingSource(source, networkToLocalManga) {
    override suspend fun requestNextPage(source: Source, currentPage: Int): MangasPage {
        return source.getSearchManga(currentPage, query, filters)
    }

    /**
     * P6 «BÚSQUEDA: filtro de relevancia contra catálogos completos» (ORDEN CONSOLIDADA
     * ÚNICA, Prioridad 6): sources that answer a query with their WHOLE catalogue get
     * filtered down to the titles sharing at least one significant token of the query
     * (fork.core.search.SearchRelevancePolicy — tolerant: stopwords never decide, accents
     * and thousand dots normalize, a query with no significant tokens never filters).
     * Every discarded title logs INFO «SearchFilter:» with the source and the title, so a
     * false negative is auditable from the log. The link repair and migration engines call
     * source.getSearchManga DIRECTLY (RepairLinksViewModel.kt:315/496,
     * SmartSourceSearchEngine.kt:164) and never ride this path — INTOCABLE, untouched.
     *
     * Description search (DescriptionSearchPolicy) extends it in two modes, both
     * decided per candidate: TITLE_OR_DESCRIPTION only rescues (a P6 keep is always
     * kept; a P6 drop is kept when its description matches the query) and DESCRIPTION
     * replaces the title criterion. A candidate whose description is unknown is
     * Undecided: the detail fetch runs only for those, bounded per page
     * (MAX_FETCHES_PER_PAGE). Without a description to judge by, TITLE_OR_DESCRIPTION
     * falls back to the P6 verdict (a title miss drops) and DESCRIPTION demotes the
     * candidate to the end of the list instead of dropping it.
     */
    override suspend fun postFilter(source: Source, mangas: List<Manga>): List<Manga> {
        if (!filterIrrelevantResults()) return mangas
        val mode = descriptionMode()
        if (mode == DescriptionSearchMode.TITLE) {
            // P6, unchanged.
            val (kept, dropped) = mangas.partition { SearchRelevancePolicy.isRelevant(query, it.title) }
            dropped.forEach {
                logcat(LogPriority.INFO) {
                    "SearchFilter: ${source.name} descartó «${it.title}» (sin tokens de «$query»)"
                }
            }
            return kept
        }
        val common = DescriptionSearchPolicy.commonTokens(mangas.map { it.description })
        val kept = mutableListOf<Manga>()
        val dropped = mutableListOf<Manga>()
        val demoted = mutableListOf<Manga>()
        val undecided = mutableListOf<Manga>()
        for (manga in mangas) {
            when {
                // TITLE_OR_DESCRIPTION never drops what P6 keeps.
                mode == DescriptionSearchMode.TITLE_OR_DESCRIPTION &&
                    SearchRelevancePolicy.isRelevant(query, manga.title) -> kept += manga
                // A one-word query can never decide by description: DESCRIPTION falls
                // back to the title instead of fetching (and emptying the list).
                mode == DescriptionSearchMode.DESCRIPTION &&
                    SearchRelevancePolicy.significantTokens(query).size < 2 -> {
                    if (SearchRelevancePolicy.isRelevant(query, manga.title)) kept += manga else dropped += manga
                }
                manga.description.isNullOrBlank() -> undecided += manga
                DescriptionSearchPolicy.isRelevant(query, manga.title, manga.description, mode, common) -> kept += manga
                else -> dropped += manga
            }
        }
        // Detail fetch, only for the undecided and bounded per page — the fetcher
        // throttles (3 concurrent) and times out (6 s) each one.
        val toFetch = undecided.take(SourceDescriptionFetcher.MAX_FETCHES_PER_PAGE)
        val fetched = coroutineScope {
            toFetch.map { manga ->
                async { manga to fetchDescription(source, manga.url, manga.description) }
            }.awaitAll()
        }
        for ((manga, description) in fetched) {
            when {
                description != null &&
                    DescriptionSearchPolicy.isRelevant(query, manga.title, description, mode, common) -> kept += manga
                description != null -> dropped += manga
                // No description to judge by: TITLE_OR_DESCRIPTION falls back to the P6
                // verdict (a title miss drops); DESCRIPTION demotes to the end.
                mode == DescriptionSearchMode.DESCRIPTION -> demoted += manga
                else -> dropped += manga
            }
        }
        val overCap = undecided.drop(SourceDescriptionFetcher.MAX_FETCHES_PER_PAGE)
        if (mode == DescriptionSearchMode.DESCRIPTION) demoted += overCap else dropped += overCap
        dropped.forEach {
            logcat(LogPriority.INFO) {
                "SearchFilter: ${source.name} descartó «${it.title}» (descripción sin coincidencia con «$query»)"
            }
        }
        return kept + demoted
    }
}

class SourcePopularPagingSource(
    source: suspend () -> Source,
    networkToLocalManga: NetworkToLocalManga,
) : BaseSourcePagingSource(source, networkToLocalManga) {
    override suspend fun requestNextPage(source: Source, currentPage: Int): MangasPage {
        return source.getPopularManga(currentPage)
    }
}

class SourceLatestPagingSource(
    source: suspend () -> Source,
    networkToLocalManga: NetworkToLocalManga,
) : BaseSourcePagingSource(source, networkToLocalManga) {
    override suspend fun requestNextPage(source: Source, currentPage: Int): MangasPage {
        return source.getLatestUpdates(currentPage)
    }
}

abstract class BaseSourcePagingSource(
    private val source: suspend () -> Source,
    private val networkToLocalManga: NetworkToLocalManga,
) : SourcePagingSource() {

    private val seenManga = hashSetOf<String>()

    abstract suspend fun requestNextPage(source: Source, currentPage: Int): MangasPage

    /**
     * P6: the per-subclass filter over a loaded page's manga (search filters irrelevant
     * results; popular/latest pass untouched). Applied after the URL dedupe, before the
     * result leaves the paging source — an empty page after filtering still paginates by
     * the server's own hasNextPage (Paging delivers it as an empty page).
     */
    protected open suspend fun postFilter(source: Source, mangas: List<Manga>): List<Manga> = mangas

    override suspend fun load(params: LoadParams<Long>): LoadResult<Long, Manga> {
        val page = params.key ?: 1

        return try {
            val source = source()
            val mangasPage = withContext(Dispatchers.IO) {
                requestNextPage(source, page.toInt())
                    .takeIf { it.mangas.isNotEmpty() }
                    ?: throw NoResultsException()
            }

            val manga = mangasPage.mangas
                .map { it.toDomainManga(source.id) }
                .filter { seenManga.add(it.url) }
                .let { networkToLocalManga(it) }
                .let { postFilter(source, it) }

            LoadResult.Page(
                data = manga,
                prevKey = null,
                nextKey = if (mangasPage.hasNextPage) page + 1 else null,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LoadResult.Error(e)
        }
    }

    override fun getRefreshKey(state: PagingState<Long, Manga>): Long? {
        return state.anchorPosition?.let { anchorPosition ->
            val anchorPage = state.closestPageToPosition(anchorPosition)
            anchorPage?.prevKey ?: anchorPage?.nextKey
        }
    }
}

class NoResultsException : Exception()
