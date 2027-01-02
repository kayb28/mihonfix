package eu.kanade.tachiyomi.data.download

import android.content.Context
import com.hippo.unifile.UniFile
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.domain.chapter.model.toSChapter
import eu.kanade.domain.manga.model.getComicInfo
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.data.library.LibraryUpdateNotifier
import eu.kanade.tachiyomi.data.notification.NotificationHandler
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.UnmeteredSource
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.util.storage.DiskUtil
import eu.kanade.tachiyomi.util.storage.DiskUtil.NOMEDIA_FILE
import eu.kanade.tachiyomi.util.storage.saveTo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import logcat.LogPriority
import mihon.core.archive.ZipWriter
import mihon.core.metro.AppCoroutineScope
import mihon.data.cache.ChapterCache
import mihon.data.cache.ChapterImageCachePolicy
import nl.adaptivity.xmlutil.serialization.XML
import okhttp3.Response
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.system.ImageUtil
import tachiyomi.core.common.util.system.logcat
import tachiyomi.core.metadata.comicinfo.COMIC_INFO_FILE
import tachiyomi.core.metadata.comicinfo.ComicInfo
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.download.service.DownloadPreferencePolicy
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.track.interactor.GetTracks
import tachiyomi.i18n.MR
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipInputStream
import kotlin.time.Duration.Companion.seconds

/**
 * This class is the one in charge of downloading chapters.
 *
 * Its queue contains the list of chapters to download.
 */
@Inject
@SingleIn(AppScope::class)
class Downloader(
    @AppCoroutineScope private val scope: CoroutineScope,
    private val context: Context,
    private val provider: DownloadProvider,
    private val cache: DownloadCache,
    private val sourceManager: SourceManager,
    private val chapterCache: ChapterCache,
    private val downloadPreferences: DownloadPreferences,
    private val xml: XML,
    private val getCategories: GetCategories,
    private val getTracks: GetTracks,
    private val store: DownloadStore,
    private val notifier: DownloadNotifier,
) {
    /**
     * Queue where active downloads are kept.
     */
    private val _queueState = MutableStateFlow<List<Download>>(emptyList())
    val queueState = _queueState.asStateFlow()

    // Held by every start, stop and queue edit, which come from the main thread, the download worker and the
    // deletion jobs, so a check of isRunning can't interleave with another caller's start or stop
    private val lock = Mutex()

    // Kept when canceled, so the next job can wait for it to finish
    @Volatile
    private var downloaderJob: Job? = null

    // Only the latest worker to claim the run may stop it; a worker replaced
    // by WorkManager finishing late must not stop its replacement's run
    private val runOwnership = DownloadRunOwnership()

    // Jobs writing each download, kept so deleting or renaming can wait for
    // a canceled writer instead of racing it
    private val downloadJobs = ConcurrentHashMap<Download, Job>()

    /** A claimed downloader run: [job] to watch, [token] to stop it with. */
    class Run internal constructor(internal val token: Long, val job: Job)

    /**
     * Whether the downloader is running.
     */
    val isRunning: Boolean
        get() = downloaderJob?.isActive ?: false

    /**
     * Whether the downloader is paused
     */
    @Volatile
    var isPaused: Boolean = false

    // Guarded by lock: a clear before the initial restore lands must not be undone by it
    private var restorePending = true

    init {
        scope.launch {
            val restored = withContext(Dispatchers.IO) { store.restore() }
            lock.withLock {
                val add = restorePending
                restorePending = false
                if (add && restored.isNotEmpty()) {
                    addAllToQueue(restored)
                    // Restored downloads sat in QUEUE with nothing running when the queue was
                    // started (or never started) before the restore landed
                    if (!isRunning && !isPaused) DownloadWorker.start(context)
                }
            }
        }
    }

    /**
     * Starts the downloader, or claims the run already in progress. A queue
     * with only finished downloads does not start a run.
     *
     * @return the claimed run, or null when there is nothing to download.
     */
    suspend fun start(): Run? = lock.withLock {
        if (isRunning) {
            Run(runOwnership.claim(), downloaderJob!!)
        } else if (startLocked()) {
            Run(runOwnership.claim(), downloaderJob!!)
        } else {
            null
        }
    }

    /**
     * Stops the downloader.
     */
    suspend fun stop(reason: String? = null, requeue: Boolean = false) = lock.withLock {
        runOwnership.invalidate()
        stopLocked(reason, requeue)
    }

    /** Stops the run only when [run] is still its latest claimant. */
    suspend fun stopIfOwner(run: Run, reason: String? = null, requeue: Boolean = false) = lock.withLock {
        if (runOwnership.isCurrent(run.token) && isRunning) {
            runOwnership.invalidate()
            stopLocked(reason, requeue)
        }
    }

    // Download jobs check these under the lock: by the time they get it, chapters may have been queued or the
    // downloader stopped and started again, and that newer run must not be stopped
    private suspend fun stopIfFinished(owner: Job) = lock.withLock {
        if (downloaderJob === owner && owner.isActive && areAllDownloadsFinished()) {
            runOwnership.invalidate()
            stopLocked()
        }
    }

    // A chapter queued in the same moment the run drained would otherwise be
    // left in QUEUE with no run behind it
    private suspend fun restartIfQueued(owner: Job) = lock.withLock {
        if (downloaderJob === owner && !owner.isCancelled &&
            DownloadRunPolicy.hasQueuedDownloads(
                queueState.value.map { it.status.value },
                Download.State.QUEUE.value,
            )
        ) {
            downloaderJob = null
            startLocked()
        }
    }

    /**
     * Pauses and stops the downloader, keeping the queue for a later start
     */
    suspend fun pause() = lock.withLock {
        runOwnership.invalidate()
        pauseLocked()
        stopLocked()
        // stopLocked clears the flag; a paused queue is still paused until it starts or is cleared
        isPaused = queueState.value.isNotEmpty()
    }

    /**
     * Removes everything from the queue.
     */
    suspend fun clearQueue() {
        val writers = lock.withLock {
            // A clear before the initial restore lands must not be undone by it
            restorePending = false
            runOwnership.invalidate()
            cancelDownloaderJob()
            val jobs = downloadJobs.values.toList()
            internalClearQueue()
            isPaused = false
            notifier.dismissProgress()
            jobs
        }
        joinWriters(writers)
    }

    // A canceled writer can still be blocked in extension or storage IO;
    // deleting or renaming under it lets it resurrect what was removed. The
    // wait is capped so a stuck writer cannot hang the caller forever.
    private suspend fun joinWriters(jobs: List<Job>) {
        if (jobs.isEmpty()) return
        if (withTimeoutOrNull(WRITER_JOIN_TIMEOUT_MS) { jobs.joinAll() } == null) {
            logcat(LogPriority.WARN) { "Download writer still running after ${WRITER_JOIN_TIMEOUT_MS}ms" }
        }
    }

    private fun startLocked(): Boolean {
        if (isRunning || queueState.value.isEmpty()) {
            return false
        }

        // ERROR stays until an explicit retry: starting or reordering must not silently
        // retry failures, and DOWNLOADED entries retained in the queue are not work.
        // Only finished downloads queued: starting would leave a run alive
        // forever and block every chapter queued after it.
        val pending = queueState.value.filter {
            it.status == Download.State.QUEUE ||
                it.status == Download.State.DOWNLOADING ||
                it.status == Download.State.NOT_DOWNLOADED
        }
        if (pending.isEmpty()) return false
        pending.forEach { it.status = Download.State.QUEUE }

        isPaused = false
        notifier.onStart()

        launchDownloaderJob()

        return true
    }

    private fun stopLocked(reason: String? = null, requeue: Boolean = false) {
        cancelDownloaderJob()
        // Interrupted by the system or the network is not a failure of the chapter:
        // it goes back to QUEUE so the retried worker resumes it
        queueState.value
            .filter { it.status == Download.State.DOWNLOADING }
            .forEach {
                it.status = if (requeue || reason != null) {
                    Download.State.QUEUE
                } else {
                    Download.State.ERROR
                }
            }

        if (reason != null) {
            isPaused = false
            notifier.onWarning(reason)
            return
        }

        when {
            isPaused && queueState.value.isNotEmpty() -> notifier.onPaused()
            // An empty queue was cleared or never started; nothing completed
            queueState.value.isEmpty() -> notifier.dismissProgress()
            else -> notifier.onComplete()
        }

        isPaused = false
    }

    private fun pauseLocked() {
        cancelDownloaderJob()
        queueState.value
            .filter { it.status == Download.State.DOWNLOADING }
            .forEach { it.status = Download.State.QUEUE }
        isPaused = true
    }

    /**
     * Prepares the subscriptions to start downloading.
     */
    private fun launchDownloaderJob() {
        if (isRunning) return

        val previousJob = downloaderJob
        downloaderJob = scope.launch {
            // Page writes block, so a canceled job can still be writing the pages this one would start on. Not
            // cancelable, so a job canceled while waiting still finishes after the one before it.
            withContext(NonCancellable) { previousJob?.join() }
            val owner = coroutineContext.job
            // The wait above cannot be cut short — the previous job may still
            // be writing pages — but a job canceled while waiting (stop,
            // pause, clear) must not start downloading once it ends
            if (owner.isCancelled) return@launch

            val activeDownloadsFlow = combine(
                queueState,
                downloadPreferences.parallelSourceLimit.changes().map {
                    DownloadPreferencePolicy.parallelSourceLimit(it)
                },
            ) { a, b -> a to b }.transformLatest { (queue, parallelCount) ->
                while (true) {
                    val activeDownloads = queue.asSequence()
                        // Ignore completed downloads, leave them in the queue
                        .filter { it.status.value <= Download.State.DOWNLOADING.value }
                        .groupBy { it.source }
                        .toList()
                        .take(parallelCount)
                        .map { (_, downloads) -> downloads.first() }
                    emit(activeDownloads)

                    if (activeDownloads.isEmpty()) break
                    // Suspend until a download enters the ERROR state
                    val activeDownloadsErroredFlow =
                        combine(activeDownloads.map(Download::statusFlow)) { states ->
                            states.contains(Download.State.ERROR)
                        }.filter { it }
                    activeDownloadsErroredFlow.first()
                }
            }
                .distinctUntilChanged()

            // Use supervisorScope to cancel child jobs when the downloader job is cancelled
            supervisorScope {
                val sourceJobs = mutableMapOf<HttpSource, Job>()
                // One page semaphore per source for the whole run: a source job that stops and
                // restarts must not get a second set of slots on top of pages still writing
                val sourceSlots = mutableMapOf<HttpSource, Semaphore>()

                // A source runs several of its chapters at once, so a removed one is stopped by itself
                val queueJob = launch {
                    queueState.collect { queue ->
                        downloadJobs.keys.filter { key ->
                            queue.none { it === key }
                        }.forEach { downloadJobs.remove(it)?.cancel() }
                    }
                }

                try {
                    // Completes once nothing is left to download; the queue
                    // collector and idle source jobs must not keep the run
                    // (and isRunning) alive past that point
                    activeDownloadsFlow.collectLatest { activeDownloads ->
                        val activeSources = activeDownloads.map { it.source }
                        val sourceJobsToStop = sourceJobs.filter { it.key !in activeSources }
                        sourceJobsToStop.forEach { (source, job) ->
                            job.cancel()
                            sourceJobs.remove(source)
                            // The source job only waits on its downloads; cancel them too, or they
                            // keep writing after their source left the active set
                            downloadJobs.entries
                                .filter { it.key.source == source }
                                .forEach { (download, downloadJob) ->
                                    downloadJobs.remove(download, downloadJob)
                                    downloadJob.cancel()
                                }
                        }

                        val sourcesToStart = activeSources.filter { it !in sourceJobs }
                        sourcesToStart.forEach { source ->
                            val slots = sourceSlots.getOrPut(source) {
                                Semaphore(downloadPreferences.parallelPageLimitValue())
                            }
                            sourceJobs[source] = launchSourceJob(source, downloadJobs, slots, owner)
                        }
                    }
                } finally {
                    queueJob.cancel()
                    sourceJobs.values.forEach { it.cancel() }
                }
            }
            restartIfQueued(owner)
        }
    }

    /**
     * Downloads the queued chapters of [source] in queue order. They share the source's page slots, and the next
     * chapter starts once every page of the current one has a slot, so slots don't sit idle while a chapter's last
     * pages finish and it's archived.
     */
    private fun CoroutineScope.launchSourceJob(
        source: HttpSource,
        downloadJobs: MutableMap<Download, Job>,
        slots: Semaphore,
        owner: Job,
    ) = launch(Dispatchers.IO) {
        while (true) {
            // A canceled job can mark a chapter as downloading after it's been reset, so that counts as waiting too
            val download = queueState
                .map { queue ->
                    queue.firstOrNull {
                        it.source == source &&
                            (it.status == Download.State.QUEUE || it.status == Download.State.DOWNLOADING) &&
                            downloadJobs.keys.none { job -> job === it }
                    }
                }
                .filterNotNull()
                .first()
            val pagesStarted = CompletableDeferred<Unit>()
            val job = launchDownloadJob(download, slots, pagesStarted, owner)
            downloadJobs[download] = job
            job.invokeOnCompletion {
                downloadJobs.remove(download, job)
                // A job canceled before it starts never reaches its finally block
                pagesStarted.complete(Unit)
            }
            pagesStarted.await()
        }
    }

    private fun CoroutineScope.launchDownloadJob(
        download: Download,
        slots: Semaphore,
        pagesStarted: CompletableDeferred<Unit>,
        owner: Job,
    ) = launch(Dispatchers.IO) {
        try {
            // Removed from the queue between being picked and starting
            if (queueState.value.none { it === download }) return@launch

            downloadChapter(download, slots, pagesStarted)

            // Remove successful download from queue
            if (download.status == Download.State.DOWNLOADED) {
                removeFromQueue(download)
            }
            stopIfFinished(owner)
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            logcat(LogPriority.ERROR, e)
            download.status = Download.State.ERROR
            notifier.onError(e.message, download.chapter.name, download.manga.title, download.manga.id)
            // Only this chapter failed; healthy sources keep going
            stopIfFinished(owner)
        } finally {
            // Also when the chapter fails before its pages, so the source moves on to the next one
            pagesStarted.complete(Unit)
        }
    }

    /**
     * Destroys the downloader subscriptions.
     */
    private fun cancelDownloaderJob() {
        downloaderJob?.cancel()
    }

    /**
     * Creates a download object for every chapter and adds them to the downloads queue.
     *
     * @param manga the manga of the chapters to download.
     * @param chapters the list of chapters to download.
     * @param autoStart whether to start the downloader after enqueing the chapters.
     * @return true if the downloader should be started.
     */
    suspend fun queueChapters(manga: Manga, chapters: List<Chapter>, autoStart: Boolean): Boolean {
        if (chapters.isEmpty()) return false

        val source = sourceManager.get(manga.source) as? HttpSource ?: return false
        val wasEmptyOrStopped = queueState.value.isEmpty() || !isRunning
        val chaptersToQueue = withContext(Dispatchers.IO) {
            val downloadedChapterIds = provider.findDownloadedChapterIds(chapters, manga, source)
            val queuedChapterIds = queueState.value.mapTo(HashSet()) { it.chapter.id }
            chapters
                // Filter out those already downloaded.
                .filter { it.id !in downloadedChapterIds }
                .asSequence()
                // Add chapters to queue from the start.
                .sortedByDescending { it.sourceOrder }
                // Filter out those already enqueued.
                .filter { it.id !in queuedChapterIds }
                // Create a download for each one.
                .map { Download(source, manga, it) }
                .toList()
        }

        if (chaptersToQueue.isNotEmpty()) {
            addAllToQueue(chaptersToQueue)

            // Start downloader if needed: also when the queue already held chapters but
            // nothing was running (paused, errored or stopped), not only from empty
            if (autoStart) {
                val queuedDownloads = queueState.value.count { it.source !is UnmeteredSource }
                val maxDownloadsFromSource = queueState.value
                    .groupBy { it.source }
                    .filterKeys { it !is UnmeteredSource }
                    .maxOfOrNull { it.value.size }
                    ?: 0
                if (
                    wasEmptyOrStopped && (
                        queuedDownloads > DOWNLOADS_QUEUED_WARNING_THRESHOLD ||
                            maxDownloadsFromSource > CHAPTERS_PER_SOURCE_QUEUE_WARNING_THRESHOLD
                        )
                ) {
                    notifier.onWarning(
                        context.stringResource(
                            MR.strings.download_queue_size_warning,
                            context.stringResource(MR.strings.app_name),
                        ),
                        WARNING_NOTIF_TIMEOUT_MS,
                        NotificationHandler.openUrl(context, LibraryUpdateNotifier.HELP_WARNING_URL),
                    )
                }
                return true
            }
        }
        return false
    }

    /**
     * Downloads a chapter.
     *
     * @param download the chapter to be downloaded.
     * @param slots the page download slots of the chapter's source.
     * @param pagesStarted completed once every page has a slot.
     */
    private suspend fun downloadChapter(download: Download, slots: Semaphore, pagesStarted: CompletableDeferred<Unit>) {
        val mangaDir = provider.getMangaDir(download.manga.title, download.source).getOrElse { e ->
            download.status = Download.State.ERROR
            notifier.onError(e.message, download.chapter.name, download.manga.title, download.manga.id)
            return
        }

        val availSpace = DiskUtil.getAvailableStorageSpace(mangaDir)
        if (availSpace != -1L && availSpace < MIN_DISK_SPACE) {
            download.status = Download.State.ERROR
            notifier.onError(
                context.stringResource(MR.strings.download_insufficient_space),
                download.chapter.name,
                download.manga.title,
                download.manga.id,
            )
            return
        }

        val chapterDirname = provider.getChapterDirName(
            download.chapter.name,
            download.chapter.scanlator,
            download.chapter.url,
        )

        try {
            // Being stopped after the download is moved into place but before it's indexed leaves a finished
            // download on disk that is still queued. Existence alone is not
            // proof, though: a truncated CBZ, an empty folder or a missing
            // page must be repaired by downloading again, not marked done.
            val existing = mangaDir.findFile("$chapterDirname.cbz") ?: mangaDir.findFile(chapterDirname)
            // Fetch the page list on every attempt: a list captured when queued carries
            // signed image URLs that expire while it waits, and retrying it fails forever.
            // Pages already on disk are matched by filename in getOrDownloadImage, so a
            // fresh list does not re-download them.
            var fetchedPages: List<Page>? = null
            if (existing != null) {
                val existingPages = validateExistingDownload(existing)
                val pages = if (existingPages == null) {
                    null
                } else {
                    try {
                        fetchPageList(download).also { fetchedPages = it }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        // Cannot compare counts offline; a structurally
                        // valid download is kept rather than errored
                        logcat(LogPriority.WARN, e) { "Could not verify existing download page count" }
                        null
                    }
                }
                if (existingPages != null && (pages == null || existingPages == pages.size)) {
                    mangaDir.findFile(chapterDirname + TMP_DIR_SUFFIX)?.delete()
                    cache.addChapter(chapterDirname, mangaDir, download.manga)
                    download.status = Download.State.DOWNLOADED
                    return
                }
                if (!existing.delete()) {
                    throw IOException("Could not remove invalid existing download: ${existing.name}")
                }
            }

            val tmpDir = mangaDir.createDirectory(chapterDirname + TMP_DIR_SUFFIX)
                ?: throw IOException("Could not create temporary download directory")
            val pages = fetchedPages ?: fetchPageList(download)
            prepareTmpDir(tmpDir, download, pages)

            download.status = Download.State.DOWNLOADING

            // Start downloading images, consider we can have downloaded images already
            coroutineScope {
                pages.forEach { page ->
                    slots.acquire()
                    // Released on completion, since a page canceled before it starts never runs its body
                    launch(Dispatchers.IO) {
                        // Fetch image URL if necessary
                        if (page.imageUrl.isNullOrEmpty()) {
                            page.status = Page.State.LoadPage
                            try {
                                page.imageUrl = extensionCall(
                                    "getImageUrl",
                                    DownloadIntegrityPolicy.IMAGE_URL_TIMEOUT_MS,
                                ) {
                                    download.source.getImageUrl(page)
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Throwable) {
                                if (e is CancellationException) throw e
                                page.status = Page.State.Error(e)
                            }
                        }

                        getOrDownloadImage(page, download, tmpDir)
                        notifier.onProgressChange(download)
                    }.invokeOnCompletion { slots.release() }
                }
                pagesStarted.complete(Unit)
            }

            if (!isDownloadSuccessful(download, tmpDir)) {
                download.status = Download.State.ERROR
                return
            }

            tmpDir.findFile(DownloadIntegrityPolicy.MANIFEST_FILE)?.delete()
            // ComicInfo is metadata: its failure must not fail a chapter whose pages
            // are already verified on disk
            runCatching {
                createComicInfoFile(
                    tmpDir,
                    download.manga,
                    download.chapter,
                    download.source,
                )
            }.onFailure { e ->
                if (e is CancellationException) throw e
                logcat(LogPriority.WARN, e) { "Failed to create ComicInfo for ${download.chapter.name}" }
            }

            // Before archiving or renaming: afterwards the tmp dir is gone or renamed, and a
            // .nomedia in the manga dir also keeps the chapter folder out of gallery apps
            DiskUtil.createNoMediaFile(mangaDir, context)

            // Only move into place once downloaded, and only call it
            // downloaded when the move actually happened
            if (downloadPreferences.saveChaptersAsCBZ.get()) {
                archiveChapter(mangaDir, chapterDirname, tmpDir)
            } else {
                DiskUtil.createNoMediaFile(tmpDir, context)
                if (!tmpDir.renameTo(chapterDirname)) {
                    throw IOException("Could not move downloaded chapter into place: $chapterDirname")
                }
            }
            cache.addChapter(chapterDirname, mangaDir, download.manga)

            download.status = Download.State.DOWNLOADED
        } catch (error: Throwable) {
            if (error is CancellationException) throw error
            logcat(LogPriority.ERROR, error)
            download.status = Download.State.ERROR
            notifier.onError(error.message, download.chapter.name, download.manga.title, download.manga.id)
        }
    }

    /** Fetches and re-indexes the page list, bounded so a stuck source cannot hang the run. */
    private suspend fun fetchPageList(download: Download): List<Page> {
        val pages = extensionCall("getPageList", DownloadIntegrityPolicy.PAGE_LIST_TIMEOUT_MS) {
            download.source.getPageList(download.chapter.toSChapter())
        }
        if (pages.isEmpty()) {
            throw IOException(context.stringResource(MR.strings.page_list_empty_error))
        }
        // Don't trust index from source
        val reIndexedPages = pages.mapIndexed { index, page -> Page(index, page.url, page.imageUrl, page.uri) }
        download.pages = reIndexedPages
        return reIndexedPages
    }

    /**
     * Bounds an extension call. A timeout becomes an [IOException] so it is
     * reported as a failed download, not mistaken for cancellation of the
     * whole run; real cancellation still propagates.
     */
    private suspend fun <T> extensionCall(name: String, timeoutMs: Long, block: suspend () -> T): T {
        return try {
            withTimeout(timeoutMs) { block() }
        } catch (e: TimeoutCancellationException) {
            if (currentCoroutineContext().isActive) {
                throw ExtensionTimeoutException("Source $name timed out after ${timeoutMs}ms")
            }
            throw e
        }
    }

    private class ExtensionTimeoutException(message: String) : IOException(message)

    /**
     * Page count of an existing download, or null when it is not a usable
     * download: empty, truncated, or holding non-image pages.
     */
    private fun validateExistingDownload(existing: UniFile): Int? {
        return try {
            when {
                existing.isFile -> validateCbz(existing)
                existing.isDirectory -> validateChapterDir(existing)
                else -> null
            }
        } catch (e: Throwable) {
            logcat(LogPriority.WARN, e) { "Existing download failed validation: ${existing.name}" }
            null
        }
    }

    private fun validateCbz(cbz: UniFile): Int? {
        if (cbz.length() <= 0) return null
        var imageCount = 0
        ZipInputStream(cbz.openInputStream()).use { zip ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val entry = zip.nextEntry ?: break
                var entryBytes = 0L
                while (true) {
                    val read = zip.read(buffer)
                    if (read < 0) break
                    entryBytes += read
                }
                if (!entry.isDirectory && ImageUtil.isImage(entry.name.substringAfterLast('/'))) {
                    if (entryBytes <= 0) return null
                    imageCount++
                }
                zip.closeEntry()
            }
        }
        return imageCount.takeIf { it > 0 }
    }

    private fun validateChapterDir(dir: UniFile): Int? {
        val files = dir.listFiles() ?: return null
        val pageFiles = files.filter {
            it.isFile && DownloadIntegrityPolicy.pageFilePrefix(it.name.orEmpty()) != null
        }
        if (pageFiles.isEmpty() || pageFiles.any { it.length() <= 0 }) return null
        val primaries = pageFiles.filter { file ->
            val name = file.name.orEmpty()
            val prefix = DownloadIntegrityPolicy.pageFilePrefix(name)!!
            name.startsWith("$prefix.") || name.startsWith("${prefix}__001.")
        }
        if (primaries.isEmpty()) return null
        // A page that is not an image at all (error page saved as .jpg)
        // invalidates the folder
        if (primaries.any { ImageUtil.findImageType { it.openInputStream() } == null }) return null
        return primaries.map { DownloadIntegrityPolicy.pageFilePrefix(it.name.orEmpty()) }.distinct().size
    }

    /**
     * Ties [tmpDir] to the current page list. Pages from another version of
     * the chapter are discarded; leftovers beyond the current list and
     * duplicates are cleaned so retries can succeed.
     */
    private fun prepareTmpDir(tmpDir: UniFile, download: Download, pages: List<Page>) {
        val fingerprint = DownloadIntegrityPolicy.fingerprint(
            download.chapter.url,
            pages.map { it.url.ifEmpty { it.imageUrl.orEmpty() } },
        )
        val manifest = tmpDir.findFile(DownloadIntegrityPolicy.MANIFEST_FILE)
        val stored = manifest?.let {
            try {
                it.openInputStream().use { input -> input.readBytes().decodeToString().trim() }
            } catch (e: Throwable) {
                logcat(LogPriority.WARN, e) { "Could not read download manifest" }
                null
            }
        }
        val files = tmpDir.listFiles().orEmpty()
        if (stored != null && stored != fingerprint) {
            files
                .filter { DownloadIntegrityPolicy.pageFilePrefix(it.name.orEmpty()) != null }
                .forEach { it.delete() }
        } else {
            val stale = DownloadIntegrityPolicy.stalePageFiles(
                files.map { DownloadIntegrityPolicy.PageFile(it.name.orEmpty(), it.length()) },
                pages.size,
            ).toSet()
            files.filter { it.name in stale }.forEach { it.delete() }
        }
        if (stored != fingerprint) {
            manifest?.delete()
            val newManifest = tmpDir.createFile(DownloadIntegrityPolicy.MANIFEST_FILE)
                ?: throw IOException("Could not create download manifest")
            newManifest.openOutputStream().use { it.write(fingerprint.toByteArray()) }
        }
    }

    /**
     * Gets the image from the filesystem if it exists or downloads it otherwise.
     *
     * @param page the page to download.
     * @param download the download of the page.
     * @param tmpDir the temporary directory of the download.
     */
    private suspend fun getOrDownloadImage(page: Page, download: Download, tmpDir: UniFile) {
        // If the image URL is empty, do nothing
        if (page.imageUrl == null) {
            return
        }

        val digitCount = (download.pages?.size ?: 0).toString().length.coerceAtLeast(3)
        val filename = "%0${digitCount}d".format(Locale.ENGLISH, page.number)

        // Try to find the image file, discarding an empty or non-image
        // leftover instead of counting it as this page
        val pageFiles = tmpDir.listFiles().orEmpty().filter { file ->
            val name = file.name.orEmpty()
            name.startsWith("$filename.") || name.startsWith("${filename}__")
        }
        var imageFile = pageFiles.firstOrNull {
            isDownloadedPageImage(it.name ?: return@firstOrNull false, filename)
        }
        if (imageFile != null &&
            (
                pageFiles.any { it.length() <= 0 } ||
                    ImageUtil.findImageType { imageFile!!.openInputStream() } == null
                )
        ) {
            pageFiles.forEach { it.delete() }
            imageFile = null
        }

        try {
            // If the image is already downloaded, do nothing. Otherwise download from network
            val file = when {
                imageFile != null -> imageFile
                else -> copyImageFromCache(page.imageUrl!!, download, tmpDir, filename)
                    ?: downloadImage(page, download.source, tmpDir, filename)
            }

            // When the page is ready, set page path, progress (just in case) and status
            page.uri = file.uri
            page.progress = 100
            page.status = Page.State.Ready
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            // Mark this page as error and allow to download the remaining
            page.progress = 0
            page.status = Page.State.Error(e)
            notifier.onError(e.message, download.chapter.name, download.manga.title, download.manga.id)
        }
    }

    /**
     * Downloads the image from network to a file in tmpDir.
     *
     * @param page the page to download.
     * @param source the source of the page.
     * @param tmpDir the temporary directory of the download.
     * @param filename the filename of the image.
     */
    private suspend fun downloadImage(page: Page, source: HttpSource, tmpDir: UniFile, filename: String): UniFile {
        page.status = Page.State.DownloadImage
        page.progress = 0
        var bodySaved = false
        return flow {
            val file = tmpDir.findFile("$filename.tmp")
                ?: tmpDir.createFile("$filename.tmp")
                ?: throw IOException("Could not create temporary page file")

            try {
                extensionCall("getImage", DownloadIntegrityPolicy.IMAGE_TIMEOUT_MS) {
                    source.getImage(page, file.length()).use { response ->
                        response.body.source().saveTo(
                            // If the server supports partial downloads (HTTP 206),
                            // append to the existing file.
                            // Otherwise, start from scratch and overwrite the file.
                            stream = file.openOutputStream(response.code == 206),
                        )
                        bodySaved = true
                        val detectedAsImage = ImageUtil.findImageType { file.openInputStream() } != null
                        if (!ChapterImageCachePolicy.accepts(
                                httpCode = response.code,
                                contentType = response.body.contentType()?.toString(),
                                bytesWritten = file.length(),
                                detectedAsImage = detectedAsImage,
                            )
                        ) {
                            // An error page or empty body must not become
                            // the page, nor be resumed on the next attempt
                            file.delete()
                            throw IOException("Response is not a valid image")
                        }
                        val extension = getImageExtension(response, file)
                        if (!file.renameTo("$filename.$extension")) {
                            throw IOException("Could not move downloaded page into place")
                        }
                    }
                }
            } catch (e: HttpException) {
                if (e.code == 416) {
                    file.delete()
                }
                throw e
            }
            emit(file)
        }
            // Retry 3 times, waiting 2, 4 and 8 seconds between attempts. Not for a
            // timeout (it already waited minutes), not for a definitive HTTP answer
            // (403/404 won't change), not after the body is fully written (resuming
            // from its full size only earns a 416), and never swallow cancellation.
            .retryWhen { cause, attempt ->
                val definitive = cause is HttpException &&
                    cause.code in 400..499 && cause.code != 408 && cause.code != 429
                if (cause !is ExtensionTimeoutException && cause !is CancellationException &&
                    !definitive && !bodySaved && attempt < 3
                ) {
                    delay((2L shl attempt.toInt()).seconds)
                    true
                } else {
                    false
                }
            }
            .first()
    }

    /**
     * Copies the image from cache to file in tmpDir, or returns null when it isn't cached.
     *
     * @param imageUrl the url of the image.
     * @param tmpDir the temporary directory of the download.
     * @param filename the filename of the image.
     */
    private suspend fun copyImageFromCache(
        imageUrl: String,
        download: Download,
        tmpDir: UniFile,
        filename: String,
    ): UniFile? {
        val key = ChapterCache.ImageKey(download.source.id, download.manga.id, download.chapter.id, imageUrl)
        // Copy beside the partial download, not over it: until the copy is complete
        // and known to be an image, the partial .tmp is the only progress there is
        val copyName = "$filename.cache.tmp"
        val tmpFile = chapterCache.openImage(key)?.use { input ->
            tmpDir.findFile(copyName)?.delete()
            val copy = tmpDir.createFile(copyName) ?: return null
            copy.openOutputStream().use { output ->
                input.copyTo(output)
            }
            copy
        } ?: return null
        val extension = if (tmpFile.length() > 0) {
            tmpFile.openInputStream().use { ImageUtil.findImageType(it) }
        } else {
            null
        }
        if (extension == null) {
            // Poisoned cache entry: drop it and the copy, keep the partial,
            // and fall back to the network
            tmpFile.delete()
            chapterCache.removeImage(key)
            return null
        }
        tmpDir.findFile("$filename.tmp")?.delete()
        if (!tmpFile.renameTo("$filename.${extension.extension}")) {
            tmpFile.delete()
            return null
        }
        // Only now is the cached copy redundant
        chapterCache.removeImage(key)
        return tmpFile
    }

    /**
     * Returns the extension of the downloaded image from the network response, or if it's null,
     * analyze the file. If everything fails, assume it's a jpg.
     *
     * @param response the network response of the image.
     * @param file the file where the image is already downloaded.
     */
    private fun getImageExtension(response: Response, file: UniFile): String {
        val mime = response.body.contentType()?.run { if (type == "image") "image/$subtype" else null }
        return ImageUtil.getExtensionFromMimeType(mime) { file.openInputStream() }
    }

    /**
     * Checks if the download was successful.
     *
     * @param download the download to check.
     * @param tmpDir the directory where the download is currently stored.
     */
    private fun isDownloadSuccessful(
        download: Download,
        tmpDir: UniFile,
    ): Boolean {
        val downloadPageCount = download.pages?.size ?: return false
        if (download.downloadedImages != downloadPageCount) {
            return false
        }
        val files = tmpDir.listFiles().orEmpty().map {
            DownloadIntegrityPolicy.PageFile(it.name.orEmpty(), it.length())
        }
        return DownloadIntegrityPolicy.isComplete(files, downloadPageCount)
    }

    /**
     * Checks if the file name matches a downloaded page image.
     *
     * @param fileName Name of the file to check
     * @param pagePrefix Expected page prefix (e.g., "001")
     */
    private fun isDownloadedPageImage(fileName: String, pagePrefix: String): Boolean =
        !fileName.endsWith(".tmp") && (
            fileName.startsWith("$pagePrefix.") ||
                fileName.startsWith("${pagePrefix}__001.")
            )

    /**
     * Archive the chapter pages as a CBZ.
     */
    private fun archiveChapter(
        mangaDir: UniFile,
        dirname: String,
        tmpDir: UniFile,
    ) {
        val zip = mangaDir.createFile("$dirname.cbz$TMP_DIR_SUFFIX")
            ?: throw IOException("Could not create chapter archive")
        try {
            ZipWriter(context, zip).use { writer ->
                tmpDir.listFiles()?.forEach { file ->
                    writer.write(file)
                }
            }
            if (zip.length() <= 0) {
                throw IOException("Chapter archive is empty")
            }
            if (!zip.renameTo("$dirname.cbz")) {
                throw IOException("Could not move chapter archive into place")
            }
        } catch (e: Throwable) {
            // Keep the pages in tmpDir for the retry; only the failed
            // archive goes away
            zip.delete()
            throw e
        }
        if (!tmpDir.delete()) {
            logcat(LogPriority.WARN) { "Could not delete temporary chapter directory" }
        }
    }

    /**
     * Creates a ComicInfo.xml file inside the given directory.
     */
    private suspend fun createComicInfoFile(
        dir: UniFile,
        manga: Manga,
        chapter: Chapter,
        source: HttpSource,
    ) {
        val categories = runCatching { getCategories.await(manga.id) }
            .getOrElse { e -> if (e is CancellationException) throw e else emptyList() }
            .map { it.name.trim() }.takeUnless { it.isEmpty() }
        val trackUrls = runCatching { getTracks.await(manga.id) }
            .getOrElse { e -> if (e is CancellationException) throw e else emptyList() }
            .mapNotNull { track ->
                track.remoteUrl.takeUnless { url -> url.isBlank() }?.trim()
            }
        val chapterUrl = runCatching {
            extensionCall("getChapterUrl", DownloadIntegrityPolicy.CHAPTER_URL_TIMEOUT_MS) {
                // Synchronous extension code: run it off the caller's
                // thread so the timeout can abandon a stuck call
                withContext(Dispatchers.IO) { source.getChapterUrl(chapter.toSChapter()) }
            }.trim()
        }.getOrElse { e -> if (e is CancellationException) throw e else null }
        val urls = (trackUrls + listOfNotNull(chapterUrl)).distinct()

        val comicInfo = getComicInfo(
            manga,
            chapter,
            urls,
            categories,
            source.name,
        )

        // Remove the old file
        dir.findFile(COMIC_INFO_FILE)?.delete()
        dir.createFile(COMIC_INFO_FILE)!!.openOutputStream().use {
            val comicInfoString = xml.encodeToString(ComicInfo.serializer(), comicInfo)
            it.write(comicInfoString.toByteArray())
        }
    }

    /**
     * Returns true if all the queued downloads are in DOWNLOADED or ERROR state.
     */
    private fun areAllDownloadsFinished(): Boolean {
        return queueState.value.none { it.status.value <= Download.State.DOWNLOADING.value }
    }

    private fun addAllToQueue(downloads: List<Download>) {
        _queueState.update { queue ->
            // Callers filter off the queue's thread, so a chapter may have been queued in the meantime
            val queuedChapterIds = queue.mapTo(HashSet()) { it.chapter.id }
            // The incoming list itself can repeat a chapter, not only repeat the queue
            val toAdd = downloads.distinctBy { it.chapter.id }.filter { it.chapter.id !in queuedChapterIds }
            toAdd.forEach { download ->
                download.status = Download.State.QUEUE
            }
            store.addAll(toAdd)
            queue + toAdd
        }
    }

    private fun removeFromQueue(download: Download) {
        _queueState.update {
            store.remove(download)
            if (download.status == Download.State.DOWNLOADING || download.status == Download.State.QUEUE) {
                download.status = Download.State.NOT_DOWNLOADED
            }
            it.filterNot { queued -> queued === download }
        }
    }

    private inline fun removeFromQueueIf(predicate: (Download) -> Boolean) {
        _queueState.update { queue ->
            val downloads = queue.filter { predicate(it) }
            store.removeAll(downloads)
            downloads.forEach { download ->
                if (download.status == Download.State.DOWNLOADING || download.status == Download.State.QUEUE) {
                    download.status = Download.State.NOT_DOWNLOADED
                }
            }
            queue.filterNot { queued -> downloads.any { it === queued } }
        }
    }

    private fun removeFromQueue(chapters: List<Chapter>) {
        val chapterIds = chapters.map { it.id }
        removeFromQueueIf { it.chapter.id in chapterIds }
    }

    suspend fun removeFromQueue(manga: Manga) = editQueue {
        removeFromQueueIf { it.manga.id == manga.id }
    }

    /** Removes every queued download of [source], waiting for its writers. */
    suspend fun removeFromQueue(source: Source) = editQueue {
        removeFromQueueIf { it.source.id == source.id }
    }

    private fun internalClearQueue() {
        _queueState.update {
            it.forEach { download ->
                if (download.status == Download.State.DOWNLOADING || download.status == Download.State.QUEUE) {
                    download.status = Download.State.NOT_DOWNLOADED
                }
            }
            store.clear()
            emptyList()
        }
    }

    /**
     * Replaces the queue with [transform] applied to the current queue. It runs under the lock, so downloads
     * queued or removed meanwhile aren't lost to a stale copy of the queue.
     */
    suspend fun updateQueue(transform: (List<Download>) -> List<Download>) = editQueue {
        // One update, since chapters are queued without the lock
        _queueState.update { queue ->
            val downloads = transform(queue).distinctBy { it.chapter.id }
            val kept = downloads.mapTo(HashSet()) { it.chapter.id }
            queue.forEach { download ->
                if (download.chapter.id !in kept &&
                    (download.status == Download.State.DOWNLOADING || download.status == Download.State.QUEUE)
                ) {
                    download.status = Download.State.NOT_DOWNLOADED
                }
            }
            // Reordering is not a retry: DOWNLOADED and ERROR keep their state, only
            // fresh or interrupted entries (re)enter QUEUE
            downloads.forEach {
                if (it.status == Download.State.NOT_DOWNLOADED || it.status == Download.State.DOWNLOADING) {
                    it.status = Download.State.QUEUE
                }
            }
            store.clear()
            store.addAll(downloads)
            downloads
        }
    }

    /**
     * Removes [chapters] from the queue, keeping the state of the downloads that stay.
     */
    suspend fun dequeue(chapters: List<Chapter>) = editQueue {
        removeFromQueue(chapters)
    }

    private suspend inline fun editQueue(edit: () -> Unit) {
        val removedWriters = lock.withLock {
            val wasRunning = isRunning
            if (wasRunning) pauseLocked()

            val before = queueState.value
            edit()
            val kept = queueState.value.mapTo(HashSet()) { it.chapter.id }
            val writers = before
                .filter { it.chapter.id !in kept }
                .mapNotNull { downloadJobs[it] }

            if (wasRunning) {
                if (queueState.value.isEmpty() || !startLocked()) {
                    runOwnership.invalidate()
                    stopLocked()
                }
            }
            writers
        }
        // Outside the lock, but before returning: callers delete or rename
        // what was removed as soon as this returns
        joinWriters(removedWriters)
    }

    companion object {
        const val TMP_DIR_SUFFIX = "_tmp"
        const val WARNING_NOTIF_TIMEOUT_MS = 30_000L
        const val CHAPTERS_PER_SOURCE_QUEUE_WARNING_THRESHOLD = 15
        private const val DOWNLOADS_QUEUED_WARNING_THRESHOLD = 30
        private const val WRITER_JOIN_TIMEOUT_MS = 30_000L
    }
}

// Arbitrary minimum required space to start a download: 200 MB
private const val MIN_DISK_SPACE = 200L * 1024 * 1024
