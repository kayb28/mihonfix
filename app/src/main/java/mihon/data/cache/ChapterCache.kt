package mihon.data.cache

import android.content.Context
import android.text.format.Formatter
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.ui.reader.model.DownloadStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import logcat.LogPriority
import mihon.core.common.cache.TtlDiskCache
import mihon.core.metro.AppCoroutineScope
import okhttp3.Response
import tachiyomi.core.common.util.system.ImageUtil
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.chapter.model.Chapter
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

/**
 * The page lists and images of chapters read online.
 *
 * Page lists expire soon, as sources sign or rotate their image URLs. Images last longer.
 */
@Inject
@SingleIn(AppScope::class)
class ChapterCache(
    private val context: Context,
    private val json: Json,
    @AppCoroutineScope scope: CoroutineScope,
) {

    private val root = File(context.cacheDir, "chapter_cache")

    // Out of the cache directory, so the system clearing that leaves the indexes
    private val indexes = File(context.noBackupFilesDir, "chapter_cache")

    // Page lists carry signed image URLs, so they expire well inside an hour;
    // both caches are size-bounded, oldest first, not only by TTL
    private val pageLists = TtlDiskCache(
        File(root, "pages"),
        File(indexes, "pages.index"),
        15.minutes,
        scope,
        maxSize = 32L * 1024 * 1024,
    )

    private val images = TtlDiskCache(
        File(root, "images"),
        File(indexes, "images.index"),
        1.days,
        scope,
        maxSize = 512L * 1024 * 1024,
    )

    init {
        scope.launch {
            // Independent: one cache failing to warm up must not leave the other cold
            supervisorScope {
                launch { pageLists.warmUp() }
                launch { images.warmUp() }
            }
            // Periodic expiry, so a long-lived process doesn't hold dead entries
            while (true) {
                delay(1.hours)
                pageLists.prune()
                images.prune()
            }
        }
    }

    suspend fun readableSize(): String = Formatter.formatFileSize(context, pageLists.totalSize() + images.totalSize())

    suspend fun getPageList(chapter: Chapter): List<Page>? {
        val input = pageLists.open(chapter.key) ?: return null
        return try {
            val pages = json.decodeFromString<List<Page>>(
                withContext(Dispatchers.IO) { input.bufferedReader().use { it.readText() } },
            )
            // An empty list is not a valid cache entry; it would poison the chapter
            // until expiry instead of refetching
            if (pages.isEmpty()) {
                pageLists.remove(chapter.key)
                null
            } else {
                pages
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            logcat(LogPriority.WARN, e) { "Failed to read page list from cache" }
            pageLists.remove(chapter.key)
            null
        }
    }

    /** Stores the page list; false when it couldn't be stored, so callers don't assume it's cached. */
    suspend fun putPageList(chapter: Chapter, pages: List<Page>): Boolean {
        if (pages.isEmpty()) return false
        return try {
            val value = json.encodeToString(pages).toByteArray()
            pageLists.put(chapter.key) { it.write(value) }
            true
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            logcat(LogPriority.WARN, e) { "Failed to put page list to cache" }
            false
        }
    }

    /**
     * Identity of a cached page image. The URL alone is not enough: the same
     * URL can serve different bytes per source, manga or chapter.
     */
    data class ImageKey(val sourceId: Long, val mangaId: Long, val chapterId: Long, val imageUrl: String) {
        internal val cacheKey: String
            get() = ChapterImageCachePolicy.key(sourceId, mangaId, chapterId, imageUrl)
    }

    suspend fun isImageInCache(key: ImageKey): Boolean = key.cacheKey in images

    /**
     * The image's file, or null when it isn't cached.
     */
    suspend fun getImageFile(key: ImageKey): File? = images.get(key.cacheKey)

    /**
     * Opens the image, or returns null when it isn't cached.
     */
    suspend fun openImage(key: ImageKey): InputStream? = images.open(key.cacheKey)

    suspend fun removeImage(key: ImageKey) {
        images.remove(key.cacheKey)
    }

    /**
     * Stores the image [response] holds, and closes it. A response that is not
     * a successful, non-empty image is rejected and nothing is stored.
     *
     * @param live also receives the bytes as they arrive.
     */
    @Throws(IOException::class)
    suspend fun putImage(key: ImageKey, response: Response, live: DownloadStream? = null): File {
        response.body.use { body ->
            if (!response.isSuccessful) {
                throw IOException("Image request failed with HTTP ${response.code}")
            }
            // The live copy is a preview; its failure must not abort storing the image
            var liveStream = live
            try {
                liveStream?.reserve(body.contentLength())
            } catch (e: Exception) {
                liveStream = null
            }
            var bytesWritten = 0L
            val file = images.put(key.cacheKey) { out ->
                body.source().use { source ->
                    val buffer = ByteArray(1 shl 16)
                    while (true) {
                        val n = source.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        bytesWritten += n
                        try {
                            liveStream?.append(buffer, 0, n)
                        } catch (e: Exception) {
                            liveStream = null
                        }
                    }
                }
            }
            val detectedAsImage = withContext(Dispatchers.IO) {
                file.length() > 0 && ImageUtil.findImageType { file.inputStream() } != null
            }
            if (!ChapterImageCachePolicy.accepts(
                    httpCode = response.code,
                    contentType = body.contentType()?.toString(),
                    bytesWritten = bytesWritten,
                    detectedAsImage = detectedAsImage,
                )
            ) {
                images.remove(key.cacheKey)
                throw IOException("Response is not a valid image")
            }
            return file
        }
    }

    /**
     * Removes everything, returning how many entries there were.
     */
    suspend fun clear(): Int = pageLists.clear() + images.clear()

    // Separated and chapter-scoped: "$mangaId$url" collides across boundaries
    private val Chapter.key: String
        get() = "$mangaId:$id:$url"
}
