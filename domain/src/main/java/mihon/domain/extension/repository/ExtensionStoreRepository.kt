package mihon.domain.extension.repository

import eu.kanade.tachiyomi.extension.model.Extension
import kotlinx.coroutines.flow.Flow
import mihon.domain.extension.model.ExtensionStore

interface ExtensionStoreRepository {
    suspend fun insert(indexUrl: String): Result<Unit>

    suspend fun insertFromPreference(indexUrl: String, name: String)

    suspend fun upsert(store: ExtensionStore)

    suspend fun refreshAll()

    suspend fun fetchExtensions(): FetchResult

    /**
     * Listings from the stores that answered, plus the index URLs of the stores that didn't, so
     * callers can keep those stores' previous listings instead of treating them as empty.
     */
    data class FetchResult(
        val extensions: List<Extension.Available>,
        val failedStoreIndexUrls: Set<String>,
    )

    suspend fun getAll(): List<ExtensionStore>

    fun getAllAsFlow(): Flow<List<ExtensionStore>>

    fun getCountAsFlow(): Flow<Long>

    suspend fun remove(indexUrl: String)
}
