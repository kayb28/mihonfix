package eu.kanade.tachiyomi.data.download

import android.content.Context
import android.os.SystemClock
import android.util.AtomicFile
import androidx.core.net.toUri
import androidx.core.util.writeBytes
import com.hippo.unifile.UniFile
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.source.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromByteArray
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encodeToByteArray
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.protobuf.ProtoBuf
import logcat.LogPriority
import mihon.core.metro.AppCoroutineScope
import tachiyomi.core.common.storage.nameWithoutExtension
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.storage.service.StorageManager
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File
import java.util.Locale
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Cache where we dump the downloads directory from the filesystem. This class is needed because
 * directory checking is expensive and it slows down the app. The cache is invalidated by the time
 * defined in [renewInterval] as we don't have any control over the filesystem and the user can
 * delete the folders at any time without the app noticing.
 */
@Inject
@SingleIn(AppScope::class)
class DownloadCache(
    @AppCoroutineScope private val scope: CoroutineScope,
    private val context: Context,
    private val provider: DownloadProvider,
    private val sourceManager: SourceManager,
    private val storageManager: StorageManager,
) {

    // Conflated: consumers only need "something changed", and an unbounded queue
    // would pile up before the first subscriber of the lazily shared flow
    private val _changes: Channel<Unit> = Channel(Channel.CONFLATED)
    val changes = _changes.receiveAsFlow()
        .onStart { emit(Unit) }
        .shareIn(scope, SharingStarted.Lazily, 1)

    /**
     * The interval after which this cache should be invalidated. 1 hour shouldn't cause major
     * issues, as the cache is only used for UI feedback.
     */
    private val renewInterval = 1.hours.inWholeMilliseconds

    /**
     * The last successful scan, as wall-clock epoch millis: it is persisted in
     * the scan record, so a stored index keeps its real age across restarts.
     * 0 until the first load or scan.
     */
    @Volatile
    private var lastRenew = 0L

    /**
     * The same scan on the monotonic clock, so the wall clock moving backwards
     * can't stretch the renew interval within this process. 0 when unknown
     * (the scan predates this boot, so only the wall clock can age it).
     */
    @Volatile
    private var lastRenewElapsed = 0L

    /** The last renewal attempt, on the monotonic clock; only used for backoff. */
    @Volatile
    private var lastAttempt = 0L
    private var renewalJob: Job? = null

    // Guards check-and-launch of renewal and disk writes, and the invalidation generation
    private val stateLock = Any()
    private var generation = 0L
    private val initJob: Job

    @Volatile
    private var initDone = false

    @Volatile
    private var invalidatedDuringInit = false

    // True until the disk index is read, so the empty index before that isn't shown as real
    private val _isInitializing = MutableStateFlow(true)
    val isInitializing = _isInitializing
        .debounce(1.seconds) // Don't notify if it finishes quickly enough
        .stateIn(scope, SharingStarted.WhileSubscribed(), false)

    // One instance: AtomicFile coordinates through the instance, a fresh one per
    // access lets an older snapshot win the race to disk. v4: keys are lowercase now.
    private val diskCacheFile = AtomicFile(File(context.cacheDir, "dl_index_cache_v4"))

    // When the stored index was actually scanned, and from which root. The
    // index file is rewritten on every mutation, so its own timestamp says
    // nothing about the scan's age.
    private val scanRecordFile: AtomicFile
        get() = AtomicFile(File(context.cacheDir, "dl_index_cache_v3.scan"))

    private val rootDownloadsDirMutex = Mutex()

    @Volatile
    private var rootDownloadsDir = RootDirectory(null)

    init {
        // Attempt to read cache file
        initJob = scope.launch(Dispatchers.IO) {
            var diskCacheLoaded = false
            rootDownloadsDirMutex.withLock {
                try {
                    if (diskCacheFile.baseFile.exists()) {
                        val diskCache = diskCacheFile.openRead().use {
                            ProtoBuf.decodeFromByteArray<RootDirectory>(it.readBytes())
                        }
                        val currentRoot = storageManager.getDownloadsDirectory()?.uri?.toString()
                        if (diskCache.dir?.uri?.toString() != currentRoot) {
                            // Scanned from another downloads root: not this tree's index
                            diskCacheFile.delete()
                            scanRecordFile.delete()
                        } else {
                            rootDownloadsDir = diskCache
                            diskCacheLoaded = true
                            if (!invalidatedDuringInit) {
                                val record = try {
                                    if (scanRecordFile.baseFile.exists()) {
                                        scanRecordFile.openRead().use {
                                            DownloadCachePolicy.parseScanRecord(it.readBytes().decodeToString())
                                        }
                                    } else {
                                        null
                                    }
                                } catch (e: Throwable) {
                                    if (e is CancellationException) throw e
                                    null
                                }
                                // Only the recorded scan time counts; loading the
                                // index must not rejuvenate it
                                val wallNow = System.currentTimeMillis()
                                lastRenew = DownloadCachePolicy.storedLastRenew(
                                    recordedAt = record?.first ?: 0L,
                                    recordedRoot = record?.second,
                                    currentRoot = currentRoot,
                                    now = wallNow,
                                )
                                // Age it on the monotonic clock too, when the scan
                                // happened since this boot
                                val elapsedNow = SystemClock.elapsedRealtime()
                                val age = wallNow - lastRenew
                                lastRenewElapsed = if (lastRenew > 0L && age < elapsedNow) {
                                    elapsedNow - age
                                } else {
                                    0L
                                }
                            }
                        }
                    }
                } catch (e: Throwable) {
                    logcat(LogPriority.ERROR, e) { "Failed to initialize from disk cache" }
                    diskCacheFile.delete()
                }
            }
            initDone = true
            if (diskCacheLoaded && !invalidatedDuringInit) {
                // The stored index is the point of the disk cache; scanning anyway
                // annuls it. renewCache still runs: its policy only lets a scan
                // through when the recorded age says one is due
                _isInitializing.value = false
                renewCache()
            } else {
                renewCache(deleteDiskCache = invalidatedDuringInit)
            }
        }

        storageManager.changes
            .onEach { invalidateCache() }
            .launchIn(scope)
    }

    // A manga folder may sit under any naming variant (hashed, legacy, or
    // the other non-ASCII setting); lookups consider all of them so changing
    // a filename setting does not orphan the existing tree
    // Index keys are lowercase (see the scan), so variant names are too
    private fun mangaDirsOf(sourceDir: SourceDirectory, mangaTitle: String, sourceId: Long): List<MangaDirectory> =
        provider.getMangaDirNames(mangaTitle, sourceId)
            .mapNotNull { sourceDir.mangaDirs[it.lowercase(Locale.ROOT)] }
            .distinct()

    private fun chapterDirsOf(sourceDir: SourceDirectory, mangaTitle: String, sourceId: Long): Set<String> =
        mangaDirsOf(sourceDir, mangaTitle, sourceId).flatMapTo(HashSet()) { it.chapterDirs }

    /**
     * Returns the ids of the downloaded chapters among the given chapters of one manga.
     *
     * @param chapters the chapters to query, all of the same manga.
     * @param mangaTitle the title of the manga to query.
     * @param sourceId the id of the source of the chapters.
     */
    fun getDownloadedChapterIds(chapters: List<Chapter>, mangaTitle: String, sourceId: Long): Set<Long> {
        renewCache()

        val sourceDir = rootDownloadsDir.sourceDirs[sourceId] ?: return emptySet()
        val chapterDirs = chapterDirsOf(sourceDir, mangaTitle, sourceId)
        if (chapterDirs.isEmpty()) return emptySet()

        return chapters
            .filter { chapter ->
                provider.getValidChapterDirNames(chapter.name, chapter.scanlator, chapter.url)
                    .any { it.lowercase(Locale.ROOT) in chapterDirs }
            }
            .mapTo(HashSet()) { it.id }
    }

    /**
     * Returns true if the chapter is downloaded.
     *
     * @param chapterName the name of the chapter to query.
     * @param chapterScanlator scanlator of the chapter to query
     * @param chapterUrl the url of the chapter to query
     * @param mangaTitle the title of the manga to query.
     * @param sourceId the id of the source of the chapter.
     */
    fun isChapterDownloaded(
        chapterName: String,
        chapterScanlator: String?,
        chapterUrl: String,
        mangaTitle: String,
        sourceId: Long,
    ): Boolean {
        renewCache()

        val sourceDir = rootDownloadsDir.sourceDirs[sourceId] ?: return false
        val chapterDirs = chapterDirsOf(sourceDir, mangaTitle, sourceId)
        return provider.getValidChapterDirNames(
            chapterName,
            chapterScanlator,
            chapterUrl,
        ).any { it.lowercase(Locale.ROOT) in chapterDirs }
    }

    /**
     * Returns the amount of downloaded chapters.
     */
    fun getTotalDownloadCount(): Int {
        renewCache()

        // The disk index stores a folder shared by several ids once per id
        // Sources without a directory are distinct from each other, not one shared null
        return rootDownloadsDir.sourceDirs.values.distinctBy { it.dir?.uri ?: it }.sumOf { sourceDir ->
            sourceDir.mangaDirs.values.sumOf { mangaDir ->
                mangaDir.chapterDirs.size
            }
        }
    }

    /**
     * Returns the amount of downloaded chapters for a manga.
     *
     * @param manga the manga to check.
     */
    fun getDownloadCount(manga: Manga): Int {
        renewCache()

        val sourceDir = rootDownloadsDir.sourceDirs[manga.source] ?: return 0
        return chapterDirsOf(sourceDir, manga.title, manga.source).size
    }

    /**
     * Returns the amount of downloaded chapters for each of the given manga, keyed by manga id.
     *
     * @param manga the manga to check.
     */
    fun getDownloadCounts(manga: List<Manga>): Map<Long, Int> {
        renewCache()

        val sourceDirs = rootDownloadsDir.sourceDirs
        return manga.associate {
            val sourceDir = sourceDirs[it.source]
            // Building the directory names is the costly part, so it's skipped for sources without downloads
            val count = if (sourceDir == null || sourceDir.mangaDirs.isEmpty()) {
                0
            } else {
                chapterDirsOf(sourceDir, it.title, it.source).size
            }
            it.id to count
        }
    }

    /**
     * Adds a chapter that has just been download to this cache.
     *
     * @param chapterDirName the downloaded chapter's directory name.
     * @param mangaUniFile the directory of the manga.
     * @param manga the manga of the chapter.
     */
    suspend fun addChapter(chapterDirName: String, mangaUniFile: UniFile, manga: Manga) {
        rootDownloadsDirMutex.withLock {
            // Retrieve the cached source directory or cache a new one
            var sourceDir = rootDownloadsDir.sourceDirs[manga.source]
            if (sourceDir == null) {
                // Register anyway: an uninstalled source (via its stub) or a folder the
                // provider can't find must not silently drop a finished download
                val source = sourceManager.getOrStub(manga.source)
                val sourceUniFile = provider.findSourceDir(source)
                sourceDir = SourceDirectory(sourceUniFile)
                rootDownloadsDir.sourceDirs += manga.source to sourceDir
            }

            // Retrieve the cached manga directory or cache a new one, keyed
            // by the folder's actual name (lowercase, like every index key)
            // so naming variants stay one entry
            val mangaDirName = (
                mangaUniFile.name ?: provider.getMangaDirName(
                    manga.title,
                    manga.source,
                )
                ).lowercase(Locale.ROOT)
            var mangaDir = sourceDir.mangaDirs[mangaDirName]
                ?: mangaDirsOf(sourceDir, manga.title, manga.source).firstOrNull()
            if (mangaDir == null) {
                mangaDir = MangaDirectory(mangaUniFile)
                sourceDir.mangaDirs += mangaDirName to mangaDir
            }

            // Save the chapter directory
            mangaDir.chapterDirs += chapterDirName.lowercase(Locale.ROOT)
        }

        notifyChanges()
    }

    /**
     * Removes a chapter that has been deleted from this cache.
     *
     * @param chapter the chapter to remove.
     * @param manga the manga of the chapter.
     */
    suspend fun removeChapter(chapter: Chapter, manga: Manga) {
        rootDownloadsDirMutex.withLock {
            val sourceDir = rootDownloadsDir.sourceDirs[manga.source] ?: return
            val names = provider.getValidChapterDirNames(chapter.name, chapter.scanlator, chapter.url)
                .mapTo(HashSet()) { it.lowercase(Locale.ROOT) }
            mangaDirsOf(sourceDir, manga.title, manga.source).forEach { it.chapterDirs -= names }
        }

        notifyChanges()
    }

    /**
     * Removes a list of chapters that have been deleted from this cache.
     *
     * @param chapters the list of chapter to remove.
     * @param manga the manga of the chapter.
     */
    suspend fun removeChapters(chapters: List<Chapter>, manga: Manga) {
        rootDownloadsDirMutex.withLock {
            val sourceDir = rootDownloadsDir.sourceDirs[manga.source] ?: return
            val names = chapters
                .flatMap { provider.getValidChapterDirNames(it.name, it.scanlator, it.url) }
                .mapTo(HashSet()) { it.lowercase(Locale.ROOT) }
            mangaDirsOf(sourceDir, manga.title, manga.source).forEach { it.chapterDirs -= names }
        }

        notifyChanges()
    }

    /**
     * Removes a manga that has been deleted from this cache.
     *
     * @param manga the manga to remove.
     */
    suspend fun removeManga(manga: Manga) {
        rootDownloadsDirMutex.withLock {
            val sourceDir = rootDownloadsDir.sourceDirs[manga.source] ?: return
            sourceDir.mangaDirs -= provider.getMangaDirNames(manga.title, manga.source)
                .mapTo(HashSet()) { it.lowercase(Locale.ROOT) }
        }

        notifyChanges()
    }

    /**
     * Renames a manga in this cache.
     *
     * @param manga the manga being renamed.
     * @param mangaUniFile the manga's new directory.
     * @param newTitle the manga's new title.
     */
    suspend fun renameManga(manga: Manga, mangaUniFile: UniFile, newTitle: String) {
        rootDownloadsDirMutex.withLock {
            val sourceDir = rootDownloadsDir.sourceDirs[manga.source] ?: return
            // Save the old names' cached chapter dirs, under every variant
            val oldChapterDirs = chapterDirsOf(sourceDir, manga.title, manga.source)
            sourceDir.mangaDirs -= provider.getMangaDirNames(manga.title, manga.source)
                .mapTo(HashSet()) { it.lowercase(Locale.ROOT) }

            // Retrieve/create the cached manga directory for new name
            val newMangaDirName = (
                mangaUniFile.name ?: provider.getMangaDirName(
                    newTitle,
                    manga.source,
                )
                ).lowercase(Locale.ROOT)
            var mangaDir = sourceDir.mangaDirs[newMangaDirName]
            if (mangaDir == null) {
                mangaDir = MangaDirectory(mangaUniFile)
                sourceDir.mangaDirs += newMangaDirName to mangaDir
            }

            // Add the old chapters to new name's cache
            if (oldChapterDirs.isNotEmpty()) {
                mangaDir.chapterDirs += oldChapterDirs
            }
        }

        notifyChanges()
    }

    suspend fun renameSource(oldSource: Source, newSource: Source) {
        rootDownloadsDirMutex.withLock {
            val sourceDir = rootDownloadsDir.sourceDirs[oldSource.id] ?: return
            if (oldSource.id != newSource.id) {
                rootDownloadsDir.sourceDirs = rootDownloadsDir.sourceDirs - oldSource.id + (newSource.id to sourceDir)
            }
        }
        notifyChanges()
    }

    suspend fun removeSource(source: Source) {
        rootDownloadsDirMutex.withLock {
            rootDownloadsDir.sourceDirs -= source.id
        }

        notifyChanges()
    }

    fun invalidateCache() {
        synchronized(stateLock) {
            generation++
            lastRenew = 0L
            lastRenewElapsed = 0L
            lastAttempt = 0L
            // Before the disk index is read, the renewal is deferred to init,
            // which renews with the disk cache deleted
            if (!initDone) invalidatedDuringInit = true
            renewalJob?.cancel()
            renewalJob = null
        }
        renewCache(deleteDiskCache = true)
    }

    /**
     * Renews the downloads cache.
     */
    private fun renewCache(deleteDiskCache: Boolean = false) {
        synchronized(stateLock) {
            // Before the disk index is read a scan would replace it unseen; init renews if needed
            if (!initDone) return
            val wallNow = System.currentTimeMillis()
            val elapsedNow = SystemClock.elapsedRealtime()
            // Due by the recorded wall-clock age, or by monotonic age when the
            // wall clock moved backwards and would stretch the interval.
            // lastRenew is 0 until the first load or scan
            val dueByWall = DownloadCachePolicy.shouldRenew(
                wallNow,
                lastRenew,
                0L,
                renewInterval,
                FAILURE_BACKOFF_MS,
            )
            val dueByElapsed = lastRenewElapsed != 0L && elapsedNow - lastRenewElapsed >= renewInterval
            val backoffElapsed = lastAttempt == 0L || elapsedNow - lastAttempt >= FAILURE_BACKOFF_MS
            if (renewalJob?.isActive == true || !(dueByWall || dueByElapsed) || !backoffElapsed) {
                return
            }
            lastAttempt = elapsedNow
            invalidatedDuringInit = false
            val jobGeneration = generation
            renewalJob = scope.launch(Dispatchers.IO) {
                try {
                    // The disk index is older than this scan and would replace it if read afterwards
                    initJob.join()
                    if (deleteDiskCache) {
                        diskCacheFile.delete()
                        scanRecordFile.delete()
                    }

                    if (lastRenew == 0L) {
                        _isInitializing.value = true
                    }

                    // Try to wait until extensions and sources have loaded. A
                    // timeout is a failed scan, not an empty library: the old
                    // index stays and the backoff schedules the retry.
                    val sources = withTimeoutOrNull(30.seconds) { getSources() }
                        ?: throw IllegalStateException("Sources did not load in time")

                    val rootDir = storageManager.getDownloadsDirectory()
                    if (rootDir == null) {
                        if (!deleteDiskCache) throw IllegalStateException("Downloads directory unavailable")
                        // Storage was explicitly changed to none: empty is the truth
                        rootDownloadsDirMutex.withLock {
                            if (jobGeneration == generation) {
                                rootDownloadsDir = RootDirectory(null)
                                lastRenew = System.currentTimeMillis()
                                lastRenewElapsed = SystemClock.elapsedRealtime()
                            }
                        }
                        notifyChanges()
                        return@launch
                    }

                    val rootFiles = rootDir.listFiles()
                        ?: throw IllegalStateException("Could not list downloads directory")
                    if (sources.isEmpty() && rootFiles.any { it.isDirectory }) {
                        throw IllegalStateException("No sources loaded for a non-empty downloads directory")
                    }

                    // A stored stub can share its name with an installed source, so a folder can belong to several ids.
                    // Every naming variant counts, so the other non-ASCII setting's tree is found too.
                    val sourceIdsByDirName = sources
                        .flatMap { source ->
                            provider.getSourceDirNames(source).map {
                                it.lowercase(Locale.ROOT) to
                                    source.id
                            }
                        }
                        .groupBy({ it.first }, { it.second })

                    rootDownloadsDirMutex.withLock {
                        val updatedRootDir = RootDirectory(rootDir)

                        // Two folders differing only in capitalization belong to the same
                        // source; scan both and merge instead of letting one win in toMap()
                        val scanned = rootFiles
                            .filter { it.isDirectory && !it.name.isNullOrBlank() }
                            .map { dir ->
                                sourceIdsByDirName[dir.name!!.lowercase(Locale.ROOT)].orEmpty() to
                                    SourceDirectory(dir)
                            }
                            .filter { it.first.isNotEmpty() }

                        // A listing that fails anywhere aborts the scan: applying
                        // a partial tree would replace the good index with
                        // "empty" and persist it
                        scanned.map { (_, sourceDir) ->
                            async {
                                val mangaFiles = sourceDir.dir?.listFiles()
                                    ?: throw IllegalStateException("Could not list source directory")
                                // Manga folders differing only in capitalization are one entry;
                                // scan every one of them and union their chapters
                                val mangaFilesByName = mangaFiles
                                    .filter { it.isDirectory && !it.name.isNullOrBlank() }
                                    .groupBy { it.name!!.lowercase(Locale.ROOT) }
                                sourceDir.mangaDirs = mangaFilesByName.mapValues { (_, files) ->
                                    MangaDirectory(files.first())
                                }

                                mangaFilesByName.forEach { (name, files) ->
                                    val chapterDirs = files.flatMap { mangaFile ->
                                        val chapterFiles = mangaFile.listFiles()
                                            ?: throw IllegalStateException("Could not list manga directory")
                                        chapterFiles.mapNotNull {
                                            when {
                                                // Folder of images. A name ending in the tmp suffix is
                                                // kept: a finished chapter can legitimately be named
                                                // that, and an incomplete one only matches that same
                                                // chapter's name. An empty folder is not a download,
                                                // and a listing that fails aborts the scan instead of
                                                // reading as empty
                                                it.isDirectory -> it.name?.takeIf { _ ->
                                                    val children = it.listFiles()
                                                        ?: throw IllegalStateException(
                                                            "Could not list chapter directory",
                                                        )
                                                    children.any { file -> file.isFile }
                                                }
                                                // CBZ files, any capitalization; a file merely named
                                                // "cbz" has no extension, and one too small to hold
                                                // even an empty zip's end record does not count
                                                it.isFile && it.name?.endsWith(".cbz", ignoreCase = true) == true &&
                                                    !it.nameWithoutExtension.isNullOrBlank() &&
                                                    it.length() >= MIN_CBZ_BYTES -> it.nameWithoutExtension
                                                // Anything else is irrelevant
                                                else -> null
                                            }
                                        }
                                    }
                                    sourceDir.mangaDirs.getValue(name).chapterDirs =
                                        chapterDirs.mapTo(HashSet()) { it.lowercase(Locale.ROOT) }
                                }
                            }
                        }.awaitAll()

                        val merged = mutableMapOf<Long, SourceDirectory>()
                        for ((ids, sourceDir) in scanned) {
                            for (id in ids) {
                                val existing = merged[id]
                                if (existing == null) {
                                    merged[id] = sourceDir
                                } else if (existing !== sourceDir) {
                                    val mangaDirs = existing.mangaDirs.toMutableMap()
                                    for ((name, mangaDir) in sourceDir.mangaDirs) {
                                        val kept = mangaDirs[name]
                                        if (kept == null) {
                                            mangaDirs[name] = mangaDir
                                        } else {
                                            kept.chapterDirs = kept.chapterDirs + mangaDir.chapterDirs
                                        }
                                    }
                                    existing.mangaDirs = mangaDirs
                                }
                            }
                        }
                        updatedRootDir.sourceDirs = merged

                        // An invalidation during the scan supersedes this snapshot:
                        // applying it (or its timestamp) would resurrect the old tree
                        if (jobGeneration == generation) {
                            rootDownloadsDir = updatedRootDir
                            lastRenew = System.currentTimeMillis()
                            lastRenewElapsed = SystemClock.elapsedRealtime()
                        }
                    }

                    if (jobGeneration == generation) {
                        try {
                            scanRecordFile.writeBytes(
                                DownloadCachePolicy.scanRecord(lastRenew, rootDir.uri.toString()).encodeToByteArray(),
                            )
                        } catch (e: Throwable) {
                            if (e is CancellationException) throw e
                            logcat(LogPriority.WARN, e) { "Failed to record download index scan time" }
                        }
                        notifyChanges()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    // Keep the previous index and its age; the backoff in
                    // renewCache schedules the next attempt
                    logcat(LogPriority.ERROR, e) { "DownloadCache: scan failed, keeping previous index" }
                } finally {
                    // A superseded scan must not clear the flag its replacement set
                    if (jobGeneration == generation) _isInitializing.value = false
                }
            }
        }

        // Mainly to notify the indexing notifier UI
        notifyChanges()
    }

    private suspend fun getSources(): List<Source> {
        return sourceManager.getOnlineSources() + sourceManager.getStubSources()
    }

    private fun notifyChanges() {
        _changes.trySend(Unit)
        updateDiskCache()
    }

    @Volatile
    private var updateDiskCacheJob: Job? = null
    private var diskWriteDeadline = 0L

    private fun updateDiskCache() {
        synchronized(stateLock) {
            // Debounce bursts, but cap the wait: with changes arriving faster than
            // the debounce the index would otherwise never reach disk
            val now = System.currentTimeMillis()
            if (updateDiskCacheJob?.isActive != true) {
                diskWriteDeadline = now + MAX_DISK_WRITE_DELAY_MS
            }
            val delayMs = minOf(DISK_WRITE_DEBOUNCE_MS, (diskWriteDeadline - now).coerceAtLeast(0))
            updateDiskCacheJob?.cancel()
            updateDiskCacheJob = scope.launch(Dispatchers.IO) {
                delay(delayMs)
                try {
                    // Encode and write under the same lock, so an older snapshot
                    // cannot land after a newer one
                    rootDownloadsDirMutex.withLock {
                        diskCacheFile.writeBytes(ProtoBuf.encodeToByteArray(rootDownloadsDir))
                    }
                } catch (e: Throwable) {
                    if (e is CancellationException) throw e
                    logcat(
                        priority = LogPriority.ERROR,
                        throwable = e,
                        message = { "Failed to write disk cache file" },
                    )
                }
            }
        }
    }

    private companion object {
        val FAILURE_BACKOFF_MS = 5.minutes.inWholeMilliseconds
    }
}

/**
 * Class to store the files under the root downloads directory.
 */
@Serializable
private class RootDirectory(
    @Serializable(with = UniFileAsStringSerializer::class)
    val dir: UniFile?,
    @Volatile
    var sourceDirs: Map<Long, SourceDirectory> = mapOf(),
)

/**
 * Class to store the files under a source directory.
 */
@Serializable
private class SourceDirectory(
    @Serializable(with = UniFileAsStringSerializer::class)
    val dir: UniFile?,
    @Volatile
    var mangaDirs: Map<String, MangaDirectory> = mapOf(),
)

/**
 * Class to store the files under a manga directory.
 */
@Serializable
private class MangaDirectory(
    @Serializable(with = UniFileAsStringSerializer::class)
    val dir: UniFile?,
    // Replaced rather than changed in place, so the lock-free lookups always read a consistent set
    @Volatile
    var chapterDirs: Set<String> = emptySet(),
)

private object UniFileAsStringSerializer : KSerializer<UniFile?> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("UniFile", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: UniFile?) {
        return if (value == null) {
            encoder.encodeNull()
        } else {
            encoder.encodeString(value.uri.toString())
        }
    }

    override fun deserialize(decoder: Decoder): UniFile? {
        return if (decoder.decodeNotNullMark()) {
            UniFile.fromUri(Injekt.get<Context>(), decoder.decodeString().toUri())
        } else {
            decoder.decodeNull()
        }
    }
}

private const val MIN_CBZ_BYTES = 22L
private const val DISK_WRITE_DEBOUNCE_MS = 1_000L
private const val MAX_DISK_WRITE_DELAY_MS = 5_000L
