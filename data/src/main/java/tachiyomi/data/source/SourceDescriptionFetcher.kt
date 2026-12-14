package tachiyomi.data.source

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import logcat.LogPriority
import logcat.logcat

/**
 * Description fetcher (description search): one candidate's description — the one the
 * caller already has (the paging source's persisted domain Manga, the migration
 * engine's SManga) or a single detail fetch through the modern suspend API
 * ([Source.getMangaUpdate], details only; the Rx fallback lives inside
 * CatalogueSource, this module never touches Rx). Bounded: [MAX_CONCURRENT_FETCHES]
 * concurrent fetches, [FETCH_TIMEOUT_MS] each, an LRU cache of [CACHE_SIZE] successes.
 * A source without detail support, a fetch failure or a timeout yields null — the
 * caller treats that as Undecided, never as a match. The per-page/per-search cap
 * ([MAX_FETCHES_PER_PAGE]) is the CALLER's job: only it knows which candidates are
 * undecided. Failures are not cached, so a later page can retry.
 */
@SingleIn(AppScope::class)
class SourceDescriptionFetcher @Inject constructor() {

    suspend fun fetch(source: Source, url: String, knownDescription: String?): String? {
        if (!knownDescription.isNullOrBlank()) return knownDescription
        val key = source.id to url
        synchronized(cache) {
            if (cache.containsKey(key)) return cache[key]
        }
        val fetched = fetchGate.withPermit {
            withTimeoutOrNull(FETCH_TIMEOUT_MS) {
                runCatching {
                    val manga = SManga.create().apply { this.url = url }
                    source.getMangaUpdate(manga, emptyList(), fetchDetails = true, fetchChapters = false)
                        .manga.description?.takeIf { it.isNotBlank() }
                }.onFailure { e ->
                    logcat(LogPriority.DEBUG) {
                        "DescriptionFetch: ${source.name} no pudo traer la descripción de $url — $e"
                    }
                }.getOrNull()
            }
        }
        if (fetched != null) {
            synchronized(cache) { cache[key] = fetched }
        }
        return fetched
    }

    companion object {
        /** Detail fetches a caller may attempt for undecided candidates, per page/search. */
        const val MAX_FETCHES_PER_PAGE = 6

        /** Detail fetches in flight at once, across all callers. */
        const val MAX_CONCURRENT_FETCHES = 3

        /**
         * Per-fetch timeout. 20 s since fork.85: at the old 6 s a slow source's
         * sheet counted as "no description" instead of being waited for, and
         * under the stalls the owner observes (sources answering all at once
         * after a long pause) the description pass starved — its candidates
         * were there, their sheets just landed late. The fetch budget and the
         * concurrency cap stay as they were; only the wait grew.
         */
        const val FETCH_TIMEOUT_MS = 20_000L

        /** Fetched descriptions kept (a synopsis rarely changes). */
        const val CACHE_SIZE = 300
    }

    private val cache = object : LinkedHashMap<Pair<Long, String>, String>(CACHE_SIZE, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<Long, String>, String>): Boolean =
            size > CACHE_SIZE
    }

    private val fetchGate = Semaphore(MAX_CONCURRENT_FETCHES)
}
