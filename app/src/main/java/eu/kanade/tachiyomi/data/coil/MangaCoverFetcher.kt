package eu.kanade.tachiyomi.data.coil

import android.net.Uri
import androidx.core.net.toUri
import coil3.Extras
import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.disk.DiskCache
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.getOrDefault
import coil3.request.Options
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.data.cache.CoverCache
import eu.kanade.tachiyomi.data.coil.MangaCoverFetcher.Companion.USE_CUSTOM_COVER_KEY
import eu.kanade.tachiyomi.network.await
import eu.kanade.tachiyomi.source.online.HttpSource
import logcat.LogPriority
import okhttp3.CacheControl
import okhttp3.Call
import okhttp3.Request
import okhttp3.Response
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import okio.Source
import okio.buffer
import okio.sink
import okio.source
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaCover
import tachiyomi.domain.source.service.SourceManager
import java.io.File
import java.io.IOException
import java.net.URLConnection
import java.util.UUID

/**
 * A [Fetcher] that fetches cover image for [Manga] object.
 *
 * It uses [Manga.thumbnailUrl] if custom cover is not set by the user.
 * Disk caching for library items is handled by [CoverCache], otherwise
 * handled by Coil's [DiskCache].
 *
 * Available request parameter:
 * - [USE_CUSTOM_COVER_KEY]: Use custom cover if set by user, default is true
 */
class MangaCoverFetcher(
    private val url: String?,
    private val isLibraryManga: Boolean,
    private val options: Options,
    private val coverFileLazy: Lazy<File?>,
    private val customCoverFileLazy: Lazy<File>,
    private val diskCacheKeyLazy: Lazy<String>,
    private val getSource: suspend () -> HttpSource?,
    private val callFactoryLazy: Lazy<Call.Factory>,
    private val imageLoader: ImageLoader,
) : Fetcher {

    private val diskCacheKey: String
        get() = diskCacheKeyLazy.value

    override suspend fun fetch(): FetchResult {
        // Use custom cover if exists, which only library manga can have
        val useCustomCover = options.extras.getOrDefault(USE_CUSTOM_COVER_KEY)
        if (useCustomCover && isLibraryManga) {
            val customCoverFile = customCoverFileLazy.value
            if (customCoverFile.exists()) {
                return fileLoader(customCoverFile)
            }
        }

        // diskCacheKey is thumbnail_url
        if (url == null) error("No cover specified")
        return when (getResourceType(url)) {
            Type.File -> fileLoader(localFile(url))
            Type.URI -> fileUriLoader(url)
            // Requests for the same cover at different sizes or through Manga and MangaCover would each download it
            Type.URL -> concurrentRequests.apply(diskCacheKey) { httpLoader() }
            null -> error("Invalid image")
        }
    }

    private fun localFile(cover: String): File {
        return if (cover.startsWith("file://")) {
            // The path arrives percent-encoded in a file:// URL: decode it before
            // hitting the filesystem (a raw path without scheme stays untouched).
            File(Uri.decode(cover.substringAfter("file://")))
        } else {
            File(cover)
        }
    }

    private fun fileLoader(file: File): FetchResult {
        return SourceFetchResult(
            source = ImageSource(
                file = file.toOkioPath(),
                fileSystem = FileSystem.SYSTEM,
                diskCacheKey = diskCacheKey,
            ),
            mimeType = URLConnection.guessContentTypeFromName(file.name) ?: "image/*",
            dataSource = DataSource.DISK,
        )
    }

    private fun fileUriLoader(uri: String): FetchResult {
        val uniFile = UniFile.fromUri(options.context, uri.toUri())
            ?: error("Invalid image URI: $uri")
        val source = checkNotNull(uniFile.openInputStream()) { "No stream for image URI: $uri" }
            .source()
            .buffer()
        return SourceFetchResult(
            source = ImageSource(source = source, fileSystem = FileSystem.SYSTEM),
            mimeType = "image/*",
            dataSource = DataSource.DISK,
        )
    }

    private suspend fun httpLoader(): FetchResult {
        // Only cache separately if it's a library item
        val libraryCoverCacheFile = if (isLibraryManga) {
            coverFileLazy.value ?: error("No cover specified")
        } else {
            null
        }
        if (libraryCoverCacheFile?.exists() == true && options.diskCachePolicy.readEnabled) {
            return fileLoader(libraryCoverCacheFile)
        }

        var snapshot = readFromDiskCache()
        try {
            // Fetch from disk cache
            if (snapshot != null) {
                val snapshotCoverCache = moveSnapshotToCoverCache(snapshot, libraryCoverCacheFile)
                if (snapshotCoverCache != null) {
                    // The snapshot's data is already copied into the cover cache:
                    // release the snapshot here (its only other close lives in the
                    // catch below, which this return path never reaches).
                    snapshot.close()
                    snapshot = null
                    // Read from cover cache after added to library
                    return fileLoader(snapshotCoverCache)
                }

                // Read from snapshot
                return SourceFetchResult(
                    source = snapshot.toImageSource(),
                    mimeType = "image/*",
                    dataSource = DataSource.DISK,
                )
            }

            // Fetch from network
            val response = executeNetworkRequest()
            if (response.code == HTTP_NOT_MODIFIED) {
                // A 304 carries no body: never let it reach the cache writers,
                // which would replace a good cover with zero bytes. Serve the
                // local copy if there is one; otherwise this fetch has no image.
                response.close()
                if (libraryCoverCacheFile?.exists() == true) {
                    return fileLoader(libraryCoverCacheFile)
                }
                throw IOException("HTTP 304 without a local cover copy")
            }
            val responseBody = checkNotNull(response.body) { "Null response source" }
            try {
                // Read from cover cache after library manga cover updated
                val responseCoverCache = writeResponseToCoverCache(response, libraryCoverCacheFile)
                if (responseCoverCache != null) {
                    // The body was fully consumed into the cover cache: close it
                    // here — on this success path nothing else ever would.
                    response.close()
                    return fileLoader(responseCoverCache)
                }

                // Read from disk cache
                snapshot = writeToDiskCache(response)
                if (snapshot != null) {
                    // Same: the body was fully consumed into the disk cache.
                    response.close()
                    return SourceFetchResult(
                        source = snapshot.toImageSource(),
                        mimeType = "image/*",
                        dataSource = DataSource.NETWORK,
                    )
                }

                // Read from response if cache is unused or unusable
                return SourceFetchResult(
                    source = ImageSource(source = responseBody.source(), fileSystem = FileSystem.SYSTEM),
                    mimeType = "image/*",
                    dataSource = if (response.cacheResponse != null) DataSource.DISK else DataSource.NETWORK,
                )
            } catch (e: Exception) {
                responseBody.close()
                throw e
            }
        } catch (e: Exception) {
            snapshot?.close()
            throw e
        }
    }

    private suspend fun executeNetworkRequest(): Response {
        val source = getSource()
        val base = source?.client ?: callFactoryLazy.value
        // P5 (ORDEN CONSOLIDADA ÚNICA Prioridad 5): the cover downloads ride a DEDICATED
        // dispatcher bounded by the cores (R12) instead of OkHttp's incidental 5-per-host —
        // the derived client keeps every source interceptor (newBuilder) and the global
        // client's own queue (downloader, pacing) is untouched (R10).
        val client = ThumbnailConcurrencyPolicy.coverClientFor(base, source?.javaClass)
        val response = client.newCall(newRequest(source)).await()
        if (!response.isSuccessful && response.code != HTTP_NOT_MODIFIED) {
            val code = response.code
            val message = response.message
            response.close()
            throw IOException("HTTP $code: $message")
        }
        return response
    }

    private fun newRequest(source: HttpSource?): Request {
        val request = Request.Builder().apply {
            url(url!!)

            val sourceHeaders = source?.headers
            if (sourceHeaders != null) {
                headers(sourceHeaders)
            }
        }

        when {
            options.networkCachePolicy.readEnabled -> {
                // don't take up okhttp cache
                request.cacheControl(CACHE_CONTROL_NO_STORE)
            }
            else -> {
                // This causes the request to fail with a 504 Unsatisfiable Request.
                request.cacheControl(CACHE_CONTROL_NO_NETWORK_NO_CACHE)
            }
        }

        return request.build()
    }

    private fun moveSnapshotToCoverCache(snapshot: DiskCache.Snapshot, cacheFile: File?): File? {
        if (cacheFile == null) return null
        return try {
            imageLoader.diskCache?.run {
                fileSystem.source(snapshot.data).use { input ->
                    writeSourceToCoverCache(input, cacheFile)
                }
                remove(diskCacheKey)
            }
            cacheFile.takeIf { it.exists() }
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Failed to write snapshot data to cover cache ${cacheFile.name}" }
            null
        }
    }

    private fun writeResponseToCoverCache(response: Response, cacheFile: File?): File? {
        if (cacheFile == null || !options.diskCachePolicy.writeEnabled) return null
        // peekBody copies the whole body into memory, so only peek when the length
        // is known and bounded. Larger or unknown-length bodies skip the cover
        // cache here and are still streamed into Coil's disk cache below.
        val bodyLength = response.body?.contentLength() ?: return null
        if (bodyLength !in 1..MAX_COVER_CACHE_PEEK_BYTES) return null
        return try {
            response.peekBody(bodyLength).source().use { input ->
                writeSourceToCoverCache(input, cacheFile)
            }
            cacheFile.takeIf { it.exists() }
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Failed to write response data to cover cache ${cacheFile.name}" }
            null
        }
    }

    private fun writeSourceToCoverCache(input: Source, cacheFile: File) {
        cacheFile.parentFile?.mkdirs()
        // Atomic publish: write to a sibling temp file and rename over the target,
        // so a partial write (crash, full disk, cancelled fetch) is never served
        // as the cover and a previous good cover survives a failed rewrite.
        // The temp name is unique per attempt (A29-5): concurrent writers of the
        // same cover must not share, delete or rename each other's temp file.
        val tempFile = File(cacheFile.parentFile, cacheFile.name + TEMP_SUFFIX + "." + UUID.randomUUID())
        try {
            tempFile.sink().buffer().use { output ->
                output.writeAll(input)
            }
            if (!tempFile.renameTo(cacheFile)) {
                error("Failed to publish cover cache file ${cacheFile.name}")
            }
        } catch (e: Exception) {
            tempFile.delete()
            throw e
        }
    }

    private fun readFromDiskCache(): DiskCache.Snapshot? {
        return if (options.diskCachePolicy.readEnabled) {
            imageLoader.diskCache?.openSnapshot(diskCacheKey)
        } else {
            null
        }
    }

    private fun writeToDiskCache(
        response: Response,
    ): DiskCache.Snapshot? {
        if (!options.diskCachePolicy.writeEnabled) return null
        val diskCache = imageLoader.diskCache
        val editor = diskCache?.openEditor(diskCacheKey) ?: return null
        try {
            diskCache.fileSystem.write(editor.data) {
                response.body.source().readAll(this)
            }
            return editor.commitAndOpenSnapshot()
        } catch (e: Exception) {
            try {
                editor.abort()
            } catch (ignored: Exception) {
            }
            throw e
        }
    }

    private fun DiskCache.Snapshot.toImageSource(): ImageSource {
        return ImageSource(
            file = data,
            fileSystem = FileSystem.SYSTEM,
            diskCacheKey = diskCacheKey,
            closeable = this,
        )
    }

    private fun getResourceType(cover: String?): Type? {
        return when {
            cover.isNullOrEmpty() -> null
            // Full scheme prefixes: a bare "http"/"content" prefix used to classify
            // arbitrary strings ("httpxyz", "contentfoo") as remote/content URIs.
            cover.startsWith("http://", true) ||
                cover.startsWith("https://", true) ||
                cover.startsWith("Custom-", true) -> Type.URL
            cover.startsWith("/") || cover.startsWith("file://", true) -> Type.File
            cover.startsWith("content://", true) -> Type.URI
            else -> null
        }
    }

    private enum class Type {
        File,
        URI,
        URL,
    }

    class MangaFactory(
        private val callFactoryLazy: Lazy<Call.Factory>,
        private val coverCache: CoverCache,
        private val sourceManager: SourceManager,
    ) : Fetcher.Factory<Manga> {

        override fun create(data: Manga, options: Options, imageLoader: ImageLoader): Fetcher {
            return MangaCoverFetcher(
                url = data.thumbnailUrl,
                isLibraryManga = data.favorite,
                options = options,
                coverFileLazy = lazy { coverCache.getCoverFile(data.thumbnailUrl) },
                customCoverFileLazy = lazy { coverCache.getCustomCoverFile(data.id) },
                diskCacheKeyLazy = lazy {
                    checkNotNull(imageLoader.components.key(data, options)) { "No disk cache key for cover" }
                },
                getSource = { sourceManager.get(data.source) as? HttpSource },
                callFactoryLazy = callFactoryLazy,
                imageLoader = imageLoader,
            )
        }
    }

    class MangaCoverFactory(
        private val callFactoryLazy: Lazy<Call.Factory>,
        private val coverCache: CoverCache,
        private val sourceManager: SourceManager,
    ) : Fetcher.Factory<MangaCover> {

        override fun create(data: MangaCover, options: Options, imageLoader: ImageLoader): Fetcher {
            return MangaCoverFetcher(
                url = data.url,
                isLibraryManga = data.isMangaFavorite,
                options = options,
                coverFileLazy = lazy { coverCache.getCoverFile(data.url) },
                customCoverFileLazy = lazy { coverCache.getCustomCoverFile(data.mangaId) },
                diskCacheKeyLazy = lazy {
                    checkNotNull(imageLoader.components.key(data, options)) { "No disk cache key for cover" }
                },
                getSource = { sourceManager.get(data.sourceId) as? HttpSource },
                callFactoryLazy = callFactoryLazy,
                imageLoader = imageLoader,
            )
        }
    }

    companion object {
        val USE_CUSTOM_COVER_KEY = Extras.Key(true)

        private val CACHE_CONTROL_NO_STORE = CacheControl.Builder().noStore().build()
        private val CACHE_CONTROL_NO_NETWORK_NO_CACHE = CacheControl.Builder().noCache().onlyIfCached().build()

        private const val HTTP_NOT_MODIFIED = 304

        private const val TEMP_SUFFIX = ".tmp"

        /** Upper bound for copying a network body into memory to fill the cover cache. */
        private const val MAX_COVER_CACHE_PEEK_BYTES = 20L * 1024 * 1024

        private val concurrentRequests = DeDupeConcurrentRequests<FetchResult>()
    }
}
