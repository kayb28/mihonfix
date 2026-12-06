package tachiyomi.data.source

import androidx.paging.PagingState
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import fork.core.search.SearchRelevancePolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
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
     */
    override suspend fun postFilter(source: Source, mangas: List<Manga>): List<Manga> {
        if (!filterIrrelevantResults()) return mangas
        val (kept, dropped) = mangas.partition { SearchRelevancePolicy.isRelevant(query, it.title) }
        dropped.forEach {
            logcat(LogPriority.INFO) {
                "SearchFilter: ${source.name} descartó «${it.title}» (sin tokens de «$query»)"
            }
        }
        return kept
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
