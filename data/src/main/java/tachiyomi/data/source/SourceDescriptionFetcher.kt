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
import tachiyomi.domain.chapter.service.ChapterRecognition
import kotlin.time.Clock

/**
 * Description fetcher (description search): one candidate's description — the one the
 * caller already has (the paging source's persisted domain Manga, the migration
 * engine's SManga) or a single detail fetch through the modern suspend API
 * ([Source.getMangaUpdate], details only; the Rx fallback lives inside
 * CatalogueSource, this module never touches Rx). Bounded: [MAX_CONCURRENT_FETCHES]
 * concurrent fetches, [FETCH_TIMEOUT_MS] each, an LRU cache of [CACHE_SIZE] successes
 * expiring after [CACHE_TTL_MS].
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
        cachedDescription(key)?.let { return it }
        val fetched = fetchSheet(source, url, fetchChapters = false)?.description
        if (fetched != null) {
            putCached(key, fetched)
        }
        return fetched
    }

    /**
     * One candidate's sheet WITH its chapter list (fork.86, single-title migration):
     * the SAME bounded fetch [fetch] pays — same gate, same timeout, same caller
     * cap ([MAX_FETCHES_PER_PAGE]) — with `fetchChapters = true`, so the caller
     * learns the candidate's chapter count from the very request that already
     * judged its description. No extra request is fired: details and chapters
     * ride one [Source.getMangaUpdate]. A blank description on the candidate is
     * NOT short-circuited here (unlike [fetch]): the chapter count is the point,
     * so the fetch fires even when [knownDescription] is present — callers must
     * therefore only spend it on candidates they already fetch a sheet for.
     * The count is null when the fetch fails/times out or the source reports no
     * chapters — unknown, never judged by the caller. Counts are not cached
     * (they change as a source publishes); a fetched description still lands in
     * the shared description cache. And when the fetch fails but a description
     * is already cached (or the caller holds one), the sheet still comes back
     * with that description and unknown chapter facts, instead of null.
     */
    suspend fun fetchWithChapters(source: Source, url: String, knownDescription: String?): FetchedSheet? {
        val sheet = fetchSheet(source, url, fetchChapters = true) ?: run {
            // Auditoría migrar uno fork.92 (2026-12-31): a failed fetch used to
            // lose a description this fetcher ALREADY holds — the shared cache
            // or the caller's own copy — and with it the candidate's only
            // chance to be judged. The description survives on its own; the
            // chapter facts stay unknown (null), never judged by the caller.
            val cached = cachedDescription(source.id to url)
            val description = cached ?: knownDescription?.takeIf { it.isNotBlank() } ?: return null
            return FetchedSheet(description = description, chapterCount = null, latestChapter = null)
        }
        val description = sheet.description ?: knownDescription?.takeIf { it.isNotBlank() }
        if (description != null) {
            putCached(source.id to url, description)
        }
        return FetchedSheet(
            description = description,
            chapterCount = sheet.chapterCount,
            latestChapter = sheet.latestChapter,
        )
    }

    /**
     * A sheet fetched by [fetchWithChapters]: its description, chapter count and
     * latest chapter number, each nullable (unknown, never judged by the caller).
     * The latest is RECOGNIZED from the chapter names when the source leaves the
     * raw number unset — the same recognition the app applies when it stores the
     * chapters ([ChapterRecognition.parseChapterNumber] per chapter; the list
     * context of the full sync is not available here, and for a maximum it does
     * not need it).
     */
    data class FetchedSheet(
        val description: String?,
        val chapterCount: Int?,
        val latestChapter: Double? = null,
    )

    private suspend fun fetchSheet(source: Source, url: String, fetchChapters: Boolean): FetchedSheet? =
        fetchGate.withPermit {
            withTimeoutOrNull(FETCH_TIMEOUT_MS) {
                runCatching {
                    val manga = SManga.create().apply { this.url = url }
                    val update = source.getMangaUpdate(
                        manga,
                        emptyList(),
                        fetchDetails = true,
                        fetchChapters = fetchChapters,
                    )
                    // The latest chapter is computed in its OWN runCatching: a sheet
                    // whose manga carries no title (SMangaImpl.title is lateinit — a
                    // source whose detail update omits it) or a chapter without a
                    // name must not lose the description and the count with it —
                    // before the afinado read the title, this fetch only read those
                    // two and the sheet survived. Unknown latest, never a lost sheet.
                    val latestChapter = if (fetchChapters) {
                        runCatching {
                            val mangaTitle = runCatching { update.manga.title }.getOrDefault("")
                            update.chapters
                                .map { chapter ->
                                    ChapterRecognition.parseChapterNumber(
                                        mangaTitle,
                                        chapter.name,
                                        chapter.chapter_number.toDouble(),
                                    )
                                }
                                .filter { it >= 0 }
                                .maxOrNull()
                        }.getOrNull()
                    } else {
                        null
                    }
                    FetchedSheet(
                        description = update.manga.description?.takeIf { it.isNotBlank() },
                        chapterCount = if (fetchChapters) update.chapters.size.takeIf { it > 0 } else null,
                        latestChapter = latestChapter,
                    )
                }.onFailure { e ->
                    logcat(LogPriority.DEBUG) {
                        "DescriptionFetch: ${source.name} no pudo traer la descripción de $url — $e"
                    }
                }.getOrNull()
            }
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

        /**
         * How long a cached description stays usable (A29-12). A synopsis can be
         * edited or replaced by its scan at any time, so the LRU alone — eviction
         * or process death — left stale text judging candidates indefinitely in a
         * long-lived process. One hour keeps the cache useful across a whole
         * search/migration session (minutes) while bounding staleness, in line
         * with the repo's other in-memory/disk TTLs (ChapterCache page lists
         * expire "well inside an hour" at 15 minutes; their images last a day —
         * a text synopsis sits between the two).
         */
        const val CACHE_TTL_MS = 60L * 60 * 1000
    }

    private data class CachedDescription(val description: String, val cachedAtMs: Long)

    /** The cached description for [key], or null when absent or past [CACHE_TTL_MS] (expired entries are dropped). */
    private fun cachedDescription(key: Pair<Long, String>): String? = synchronized(cache) {
        val entry = cache[key] ?: return null
        if (Clock.System.now().toEpochMilliseconds() - entry.cachedAtMs > CACHE_TTL_MS) {
            cache.remove(key)
            null
        } else {
            entry.description
        }
    }

    private fun putCached(key: Pair<Long, String>, description: String) {
        synchronized(cache) {
            cache[key] = CachedDescription(description, Clock.System.now().toEpochMilliseconds())
        }
    }

    private val cache = object :
        LinkedHashMap<Pair<Long, String>, CachedDescription>(CACHE_SIZE, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<Pair<Long, String>, CachedDescription>,
        ): Boolean = size > CACHE_SIZE
    }

    private val fetchGate = Semaphore(MAX_CONCURRENT_FETCHES)
}
