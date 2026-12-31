package eu.kanade.tachiyomi.ui.reader.loader

import eu.kanade.domain.chapter.model.toSChapter
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.model.TextReaderPage
import eu.kanade.tachiyomi.ui.reader.viewer.webgpu.ContinuousLoadOrderPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mihon.data.cache.ChapterCache
import java.io.FileNotFoundException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Loader used to load chapters from an online source.
 */
internal class HttpPageLoader(
    private val chapter: ReaderChapter,
    private val source: HttpSource,
    private val chapterCache: ChapterCache,
    private val appScope: CoroutineScope,
    private val canLoadAhead: () -> Boolean,
) : PageLoader() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val chunkProcessLock = Any()
    private var chunkProcessJob: Job? = null
    private val downloadJobs = ConcurrentHashMap<Int, Job>()

    // D-3/D-4: per-page generation; only the current generation may write
    // page state, so a cancelled job cannot overwrite its replacement.
    private val pageGenerations = ConcurrentHashMap<Int, AtomicLong>()
    private fun nextGeneration(index: Int): Long =
        pageGenerations.getOrPut(index) { AtomicLong(0) }.incrementAndGet()
    private fun isCurrent(index: Int, generation: Long): Boolean =
        pageGenerations[index]?.get() == generation

    override var isLocal: Boolean = false

    private fun imageKey(imageUrl: String) = ChapterCache.ImageKey(
        sourceId = source.id,
        mangaId = chapter.chapter.mangaId,
        chapterId = chapter.chapter.id,
        imageUrl = imageUrl,
    )

    /**
     * Returns the page list for a chapter. It tries to return the page list from the local cache,
     * otherwise fallbacks to network.
     */
    override suspend fun getPages(): List<ReaderPage> {
        val pages = chapterCache.getPageList(chapter.chapter)
            ?: source.getPageList(chapter.chapter.toSChapter())
        return pages.mapIndexed { index, page ->
            // Don't trust sources and use our own indexing
            ReaderPage(index, page.url, page.imageUrl).also {
                // Loading starts below, before ChapterLoader gets to set this, and chapter is a lateinit
                it.chapter = chapter
            }
        }
            // P7 (ORDEN CONSOLIDADA ÚNICA Prioridad 7): the chapter's initial plan rides the
            // SAME rolling sizes the viewer replans with on every page turn — a manhua whose
            // cover IS the first page (heavy, or resolving its own image url) must never hold
            // the whole chapter behind a 1-page chunk's joinAll («el HQ se queda cargando la 1
            // mientras la 2 ya cargó»). Quality, cache and placement untouched.
            .also {
                val startSize = ChapterInitialLoadPolicy.initialChunkStartSize()
                val endSize = ChapterInitialLoadPolicy.initialChunkEndSize()
                it.loadByRollingChunked(0, startSize, endSize)
            }
    }

    /**
     * Loads a page through the queue. Handles re-enqueueing pages if they were evicted from the cache.
     */
    override suspend fun loadPage(page: ReaderPage) = withContext(Dispatchers.IO) {
        // Text pages carry prose, not an image: never fetch or cache one as an image.
        if (page is TextReaderPage) return@withContext
        val imageUrl = page.imageUrl

        // Check if the image has been deleted
        if (page.status == Page.State.Ready && imageUrl != null && !chapterCache.isImageInCache(imageKey(imageUrl))) {
            page.status = Page.State.Queue
        }

        // Automatically retry failed pages when subscribed to this page
        if (page.status is Page.State.Error) {
            page.status = Page.State.Queue
        }

        // Start the page being read before anything else. Planning the chunks walks the whole chapter and takes
        // chunkProcessLock, and the chain only reaches this page once it has, so don't make it wait on either.
        launchLoadOnce(page)

        val pages = page.chapter.pages.orEmpty()
        if (page.index !in pages.indices) return@withContext
        pages.loadByRollingChunked(page.index, 3, 5) { chunks ->
            val continueLoading = chunks.take(2).flatten().map { it.index }.toSet()
            downloadJobs.keys.filter { it !in continueLoading }
                .forEach { downloadJobs.remove(it)?.cancel() }
        }
    }

    /**
     * Retries a page. This method is only called from user interaction on the viewer.
     */
    override fun retryPage(page: ReaderPage) {
        if (page is TextReaderPage) return
        if (page.status is Page.State.Error) {
            page.status = Page.State.Queue
        }
        claimRetry(page) { generation -> internalLoadPage(page, force = true, generation = generation) }
    }

    /** D-4: cancel-and-replace under one lock; the loser never runs. */
    private fun claimRetry(page: ReaderPage, block: suspend (Long) -> Unit) {
        val pageIndex = page.index
        synchronized(chunkProcessLock) {
            downloadJobs.remove(pageIndex)?.cancel()
            // FIJO-256-02: the claimed generation travels with the job;
            // reading it later would let an old job adopt the new one.
            val generation = nextGeneration(pageIndex)
            scope.launch { block(generation) }.trackAsDownloadJob(pageIndex)
        }
    }

    /**
     * Fallo D: a cached image that failed to decode is discarded and fetched again
     * (route (a): descartar caché + re-descarga única). Without this the half-written
     * file stays cached and every reopen of the page fails the same way.
     */
    override val supportsTruncatedRecovery: Boolean = true

    override fun retryAfterTruncatedImage(page: ReaderPage) {
        if (page is TextReaderPage) return
        val imageUrl = page.imageUrl
        if (imageUrl == null) {
            retryPage(page)
            return
        }

        if (page.status is Page.State.Error) {
            page.status = Page.State.Queue
        }

        claimRetry(page) { generation ->
            runCatching { chapterCache.removeImage(imageKey(imageUrl)) }
            internalLoadPage(page, force = true, generation = generation)
        }
    }

    override fun recycle() {
        super.recycle()
        scope.cancel()
        downloadJobs.clear()

        // Cache current page list progress for online chapters to allow a faster reopen
        chapter.pages?.let { pages ->
            // Text pages are never cached: a rescued text chapter (TextReaderPage, built by
            // TextChapterRescue in ChapterLoader, outside this loader) has the chapter url
            // and no image url, so saving it here would persist prose pages as if they were
            // an image page list — and the next open would serve them from the cache as
            // ordinary ReaderPages and try to load them as images. A list holding any text
            // page is skipped whole; a rescued chapter simply re-runs its rescue on reopen.
            if (pages.any { it is TextReaderPage }) {
                return@let
            }
            appScope.launch(Dispatchers.IO) {
                try {
                    // Convert to pages without reader information
                    val pagesToSave = pages.map { Page(it.index, it.url, it.imageUrl) }
                    chapterCache.putPageList(chapter.chapter, pagesToSave)
                } catch (e: Throwable) {
                    if (e is CancellationException) {
                        throw e
                    }
                }
            }
        }
    }

    /**
     * Keeps [this] in [downloadJobs] under [pageIndex] until it completes. The entry is only removed if it still
     * points at this job, so a newer job for the same page isn't evicted by an older one finishing.
     */
    private fun Job.trackAsDownloadJob(pageIndex: Int) = also { job ->
        downloadJobs[pageIndex] = job
        job.invokeOnCompletion { downloadJobs.remove(pageIndex, job) }
    }

    /**
     * Starts loading [page] unless it's already loaded or a load is already in flight for it. Claiming the slot and
     * starting the job has to be atomic, otherwise two chunk chains can both launch the same page.
     */
    private fun launchLoadOnce(page: ReaderPage): Job? {
        val pageIndex = page.index
        // A page another chain is already loading still counts towards this chunk, otherwise the chain moves on
        // and starts the next chunk while it's in flight
        downloadJobs[pageIndex]?.takeIf { it.isActive }?.let { return it }
        if (page.status !is Page.State.Queue && page.status !is Page.State.Error) return null

        // Generation is claimed only by the winner: incrementing before
        // putIfAbsent would invalidate the job already in flight.
        val job = scope.launch(start = CoroutineStart.LAZY) {
            internalLoadPage(page, generation = nextGeneration(pageIndex))
        }
        val running = downloadJobs.putIfAbsent(pageIndex, job)
        if (running != null) {
            job.cancel()
            // Hand back the in flight job so the chunk still waits for this page and the chunk size keeps bounding
            // how many downloads run at once
            return running
        }
        job.invokeOnCompletion { downloadJobs.remove(pageIndex, job) }
        job.start()
        return job
    }

    private fun List<ReaderPage>.loadByRollingChunked(
        index: Int,
        chunkStartSize: Int,
        chunkEndSize: Int,
        onNewChunks: (List<List<ReaderPage>>) -> Unit = {},
    ) {
        val items = this
        // When loading ahead isn't allowed, only the pages around the one being read load
        val window = if (canLoadAhead()) items.indices else (index - 1)..(index + LIMITED_PAGES_AHEAD)
        // R2b FIX B (orden 2026-12-02 + enmienda v2): the OLD viewer's contract - load from the
        // reference page DOWNWARD first, the pages above AFTER (strictly; the page above the
        // reference used to be interleaved second). The restored spot gets its real shape sooner
        // and the loading anchor holds a mostly-grown document.
        val chunks = ContinuousLoadOrderPolicy.loadQueue(items, index)
            .filter { it.index in window }
            .rollingChunked(chunkStartSize, chunkEndSize)

        // Every visible page holder calls loadPage, so this runs concurrently.
        // D-12: pruning and planning are atomic under the same lock.
        synchronized(chunkProcessLock) {
            onNewChunks(chunks)
            chunkProcessJob?.cancel()
            chunkProcessJob = scope.launch {
                for (chunk in chunks) {
                    val jobs = chunk.mapNotNull { page -> launchLoadOnce(page) }
                    jobs.joinAll()
                }
            }
        }
    }

    /**
     * Splits the list into chunks with rolling sizes between a starting size and an ending size.
     *
     * The chunking process starts with the given `startSize` and increases by 1 until it reaches
     * the `endSize`, at which point it continues with the `endSize` size for the remaining items.
     */
    private fun <T> List<T>.rollingChunked(startSize: Int, endSize: Int): List<List<T>> {
        // A start size of 0 never advances the index
        require(startSize >= 1) { "startSize must be at least 1, was $startSize" }
        val thisSize = this.size
        val result = ArrayList<List<T>>()
        var chunkSize = startSize
        var index = 0
        while (index < thisSize) {
            val localChunkSize = chunkSize.coerceAtMost(thisSize - index)
            result.add(List(localChunkSize) { this[it + index] })
            index += chunkSize
            if (chunkSize < endSize) chunkSize += 1
        }
        return result
    }

    /**
     * Loads the page, retrieving the image URL and downloading the image if necessary.
     * Downloaded images are stored in the chapter cache.
     *
     * @param page the page whose source image has to be downloaded.
     */
    private suspend fun internalLoadPage(
        page: ReaderPage,
        force: Boolean = false,
        generation: Long = pageGenerations[page.index]?.get() ?: 0L,
    ) {
        fun current() = isCurrent(page.index, generation)
        try {
            if (page.imageUrl.isNullOrEmpty()) {
                if (current()) page.status = Page.State.LoadPage
                val resolved = source.getImageUrl(page)
                if (!current()) return
                page.imageUrl = resolved
            }
            val imageUrl = page.imageUrl!!

            val file = chapterCache.getImageFile(imageKey(imageUrl)).takeUnless { force } ?: run {
                val live = page.downloadStream
                if (current()) page.status = Page.State.DownloadImage
                try {
                    chapterCache.putImage(imageKey(imageUrl), source.getImage(page), live)
                        .also { live?.finish() }
                } catch (e: Throwable) {
                    live?.finish(e)
                    throw e
                }
            }

            if (!current()) return
            page.downloadStream = null
            page.stream = {
                try {
                    file.inputStream()
                } catch (e: FileNotFoundException) {
                    // Gone from the cache since, so it's fetched again and shown once it's back
                    page.status = Page.State.Queue
                    launchLoadOnce(page)
                    throw e
                }
            }
            if (current()) page.status = Page.State.Ready
        } catch (e: Throwable) {
            if (current()) page.downloadStream = null
            if (e is CancellationException) {
                // Chunk chains get cancelled on every page turn, so a cancelled page isn't an error. Put it back in
                // the queue, otherwise it's stuck in a state no later pass will pick up.
                if (current()) page.status = Page.State.Queue
                throw e
            }
            if (current()) page.status = Page.State.Error(e)
        }
    }
}

private const val LIMITED_PAGES_AHEAD = 4
