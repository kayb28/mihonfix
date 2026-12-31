package mihon.data.extension.service

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.awaitSuccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromByteArray
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.okio.decodeFromBufferedSource
import kotlinx.serialization.protobuf.ProtoBuf
import logcat.LogPriority
import mihon.data.extension.model.NetworkExtensionStore
import mihon.data.extension.model.NetworkLegacyExtension
import mihon.data.extension.model.NetworkLegacyExtensionRepo
import mihon.data.extension.model.isHttpsUrl
import mihon.data.extension.model.toAvailableExtensions
import mihon.domain.extension.model.ExtensionStore
import okio.Buffer
import okio.BufferedSource
import okio.buffer
import okio.gzip
import tachiyomi.core.common.util.system.logcat
import kotlin.coroutines.cancellation.CancellationException

@Inject
@SingleIn(AppScope::class)
class ExtensionStoreService(
    private val network: NetworkHelper,
    private val json: Json,
    private val protoBuf: ProtoBuf,
) {
    suspend fun fetch(indexUrl: String): Result<ExtensionStore> = withContext(Dispatchers.IO) {
        fetchStore(indexUrl, visited = emptySet(), depth = 0)
    }

    private suspend fun fetchStore(indexUrl: String, visited: Set<String>, depth: Int): Result<ExtensionStore> {
        // The index names the signing key every apk is checked against, so it must arrive over
        // https, and an index_v2 chain must terminate instead of following urls forever
        if (!indexUrl.isHttpsUrl()) {
            return Result.failure(IllegalArgumentException("Extension store url is not https: $indexUrl"))
        }
        if (indexUrl in visited || depth > MAX_INDEX_REDIRECTS) {
            return Result.failure(IllegalArgumentException("Extension store index redirects in a loop: $indexUrl"))
        }
        var updatedIndexUrl: String = indexUrl
        return try {
            val response = network.client.newCall(GET(updatedIndexUrl)).awaitSuccess()
            val store = response.body.source().decompressIfGzipped().use { source ->
                val bounded = source.readBounded(MAX_INDEX_BYTES)
                val networkStore = when (bounded.peek().readByte()) {
                    // "[..."
                    0x5B.toByte() -> run {
                        if (!indexUrl.endsWith("/index.min.json")) {
                            throw IllegalArgumentException("Provided legacy store url is not valid")
                        }
                        updatedIndexUrl = indexUrl.replace("/index.min.json", "/repo.json")
                        if (!updatedIndexUrl.isHttpsUrl()) {
                            throw IllegalArgumentException("Extension store url is not https: $updatedIndexUrl")
                        }
                        val repoSource = network.client.newCall(GET(updatedIndexUrl)).awaitSuccess()
                            .body.source().decompressIfGzipped()
                        repoSource.use {
                            json.decodeFromBufferedSource<NetworkLegacyExtensionRepo>(
                                it.readBounded(MAX_INDEX_BYTES),
                            )
                        }
                    }
                    // "{..."
                    0x7B.toByte() -> try {
                        json.decodeFromBufferedSource<NetworkLegacyExtensionRepo>(bounded.peek())
                    } catch (_: IllegalArgumentException) {
                        json.decodeFromBufferedSource<NetworkExtensionStore>(bounded)
                    }
                    else -> protoBuf.decodeFromByteArray<NetworkExtensionStore>(bounded.readByteArray())
                }

                if (networkStore is NetworkLegacyExtensionRepo && networkStore.indexV2 != null) {
                    return fetchStore(networkStore.indexV2, visited + indexUrl, depth + 1)
                }
                if (networkStore is NetworkExtensionStore &&
                    networkStore.extensionList == null &&
                    networkStore.extensionListUrl == null
                ) {
                    throw IllegalArgumentException("Extension store has no extension list")
                }

                networkStore.toExtensionStore(updatedIndexUrl)
            }
            Result.success(store)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) {
                "Failed to add extension store '$updatedIndexUrl'"
            }
            Result.failure(e)
        }
    }

    suspend fun getExtensions(store: ExtensionStore): Result<List<Extension.Available>> = withContext(Dispatchers.IO) {
        try {
            val extensions = if (store.extensionListUrl != null) {
                val listUrl = store.extensionListUrl!!
                require(listUrl.isHttpsUrl()) { "Extension store list url is not https" }
                val response = network.client.newCall(GET(listUrl)).awaitSuccess()
                response.body.source().decompressIfGzipped().use { source ->
                    val bounded = source.readBounded(MAX_INDEX_BYTES)
                    when (bounded.peek().readByte()) {
                        // "{..."
                        0x7B.toByte() -> json.decodeFromBufferedSource<NetworkExtensionStore.ExtensionList>(bounded)
                        else -> protoBuf.decodeFromByteArray<NetworkExtensionStore.ExtensionList>(
                            bounded.readByteArray(),
                        )
                    }
                        .toAvailableExtensions(store)
                }
            } else if (!store.isLegacy) {
                require(store.indexUrl.isHttpsUrl()) { "Extension store url is not https" }
                val response = network.client.newCall(GET(store.indexUrl)).awaitSuccess()
                response.body.source().decompressIfGzipped().use { source ->
                    val bounded = source.readBounded(MAX_INDEX_BYTES)
                    when (bounded.peek().readByte()) {
                        // "{..."
                        0x7B.toByte() -> json.decodeFromBufferedSource<NetworkExtensionStore>(bounded)
                        else -> protoBuf.decodeFromByteArray<NetworkExtensionStore>(bounded.readByteArray())
                    }
                        .extensionList
                        ?.toAvailableExtensions(store)
                        ?: throw IllegalStateException("Extension store has no extension list")
                }
            } else {
                require(store.indexUrl.isHttpsUrl()) { "Extension store url is not https" }
                val storeBaseUrl = store.indexUrl.removeSuffix("/repo.json")
                val response = network.client.newCall(GET("$storeBaseUrl/index.min.json")).awaitSuccess()
                response.body.source().decompressIfGzipped().use { source ->
                    json.decodeFromBufferedSource<List<NetworkLegacyExtension>>(
                        source.readBounded(MAX_INDEX_BYTES),
                    )
                        .mapNotNull { it.toAvailableExtension(store, storeBaseUrl) }
                }
            }
            Result.success(extensions)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun BufferedSource.decompressIfGzipped(): BufferedSource {
        val isGzip = peek().use { peeked ->
            try {
                peeked.readShort().toInt() == 0x1f8b
            } catch (_: Exception) {
                false
            }
        }

        return if (isGzip) gzip().buffer() else this
    }

    /** Reads at most [maxBytes] (after decompression), so a hostile index can't exhaust memory. */
    private fun BufferedSource.readBounded(maxBytes: Long): Buffer {
        val buffer = Buffer()
        while (true) {
            val read = read(buffer, READ_CHUNK_BYTES)
            if (read == -1L) break
            if (buffer.size > maxBytes) {
                throw IllegalArgumentException("Extension store index is larger than $maxBytes bytes")
            }
        }
        return buffer
    }
}

private const val MAX_INDEX_REDIRECTS = 3
private const val MAX_INDEX_BYTES = 32L * 1024 * 1024
private const val READ_CHUNK_BYTES = 64L * 1024
