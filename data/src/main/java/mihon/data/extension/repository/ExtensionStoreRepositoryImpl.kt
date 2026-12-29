package mihon.data.extension.repository

import app.cash.sqldelight.async.coroutines.awaitAsList
import app.cash.sqldelight.async.coroutines.awaitAsOne
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.extension.model.Extension
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.supervisorScope
import logcat.LogPriority
import mihon.core.metro.AppCoroutineScope
import mihon.data.extension.service.ExtensionStoreService
import mihon.domain.extension.model.ExtensionStore
import mihon.domain.extension.repository.ExtensionStoreRepository
import tachiyomi.core.common.util.system.logcat
import tachiyomi.data.Database
import tachiyomi.data.subscribeToList
import tachiyomi.data.subscribeToOne
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

@Inject
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class ExtensionStoreRepositoryImpl(
    @AppCoroutineScope scope: CoroutineScope,
    private val service: ExtensionStoreService,
    private val database: Database,
) : ExtensionStoreRepository {

    private val stores = database.extension_storeQueries.getAll(::extensionStoreMapper)
        .subscribeToList()
        .catch {
            logcat(LogPriority.ERROR, it) { "Failed to query extension stores" }
            emit(emptyList())
        }
        .shareIn(
            scope = scope,
            started = SharingStarted.WhileSubscribed(
                stopTimeout = 5.seconds,
                replayExpiration = Duration.ZERO,
            ),
            replay = 1,
        )

    override suspend fun insert(indexUrl: String): Result<Unit> {
        return service.fetch(indexUrl).mapCatching { store ->
            // Re-adding a store must not silently re-pin it to a different signing key: rotating
            // a key is removing the store and adding it again, an explicit user decision
            val existing = getAll().firstOrNull { it.indexUrl == store.indexUrl }
            checkPinnedKey(existing, store)
            upsert(store)
        }
    }

    private fun checkPinnedKey(existing: ExtensionStore?, fetched: ExtensionStore) {
        val pinned = existing?.signingKey
            ?.takeUnless { it == ExtensionStore.NO_SIGNING_KEY }
            ?.let { ExtensionStore.normalizeSigningKey(it) }
            ?: return
        check(pinned == fetched.signingKey) {
            "Signing key of '${fetched.name}' changed. Remove the store and add it again to trust the new key."
        }
    }

    override suspend fun insertFromPreference(indexUrl: String, name: String) {
        database.extension_storeQueries.upsert(
            indexUrl = indexUrl,
            name = name,
            badgeLabel = name,
            signingKey = ExtensionStore.NO_SIGNING_KEY,
            contactWebsite = indexUrl,
            contactDiscord = null,
            isLegacy = false,
            extensionListUrl = null,
        )
    }

    override suspend fun refreshAll() {
        try {
            val currentStores = stores.first()
            val refreshed = currentStores.mapNotNull { store ->
                service.fetch(store.indexUrl)
                    .onFailure {
                        logcat(LogPriority.ERROR, it) {
                            "Failed to refresh extension store '${store.name} (${store.indexUrl})'"
                        }
                    }
                    .getOrNull()
                    ?.takeIf { fetched ->
                        // A refreshed index may not rotate the pinned signing key (or move the
                        // store to another host under a new key) without the user re-adding it
                        runCatching {
                            checkPinnedKey(store, fetched)
                            checkPinnedKey(
                                currentStores.firstOrNull { it.indexUrl == fetched.indexUrl },
                                fetched,
                            )
                        }
                            .onFailure {
                                logcat(LogPriority.ERROR, it) {
                                    "Keeping pinned signing key for '${store.name} (${store.indexUrl})'"
                                }
                            }
                            .isSuccess
                    }
                    ?.let { store.indexUrl to it }
            }
            database.transaction {
                refreshed.forEach { (indexUrl, store) ->
                    if (!database.extension_storeQueries.contains(indexUrl).awaitAsOne()) {
                        return@forEach
                    }
                    upsertInternal(store)
                    if (indexUrl != store.indexUrl) {
                        database.extension_storeQueries.delete(indexUrl)
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e)
        }
    }

    override suspend fun upsert(store: ExtensionStore) {
        val normalized = normalizedKey(store)
        val existing = getAll().firstOrNull { it.indexUrl == store.indexUrl }
        checkPinnedKey(existing, store.copy(signingKey = normalized))
        upsertInternal(store.copy(signingKey = normalized))
    }

    private fun normalizedKey(store: ExtensionStore): String {
        return ExtensionStore.normalizeSigningKey(store.signingKey)
            ?: store.signingKey.takeIf { it == ExtensionStore.NO_SIGNING_KEY }
            ?: throw IllegalArgumentException("Extension store signing key is not a SHA-256 fingerprint")
    }

    private suspend fun upsertInternal(store: ExtensionStore) {
        val normalized = normalizedKey(store)
        database.extension_storeQueries.upsert(
            indexUrl = store.indexUrl,
            name = store.name,
            badgeLabel = store.badgeLabel,
            signingKey = normalized,
            contactWebsite = store.contact.website,
            contactDiscord = store.contact.discord,
            isLegacy = store.isLegacy,
            extensionListUrl = store.extensionListUrl,
        )
    }

    override suspend fun fetchExtensions(): ExtensionStoreRepository.FetchResult {
        val stores = database.extension_storeQueries.getAll(::extensionStoreMapper).awaitAsList()
        val results = supervisorScope {
            stores.map { store ->
                async {
                    store to service.getExtensions(store).onFailure {
                        this@ExtensionStoreRepositoryImpl.logcat(LogPriority.ERROR, it) {
                            "Failed to fetch extensions for store '${store.name} (${store.indexUrl})'"
                        }
                    }
                }
            }.awaitAll()
        }
        return ExtensionStoreRepository.FetchResult(
            extensions = results.flatMap { (_, result) -> result.getOrDefault(emptyList()) },
            failedStoreIndexUrls = results
                .filter { (_, result) -> result.isFailure }
                .mapTo(HashSet()) { (store, _) -> store.indexUrl },
        )
    }

    override suspend fun getAll(): List<ExtensionStore> {
        return database.extension_storeQueries.getAll(::extensionStoreMapper).awaitAsList()
    }

    override fun getAllAsFlow(): Flow<List<ExtensionStore>> {
        return stores
    }

    override fun getCountAsFlow(): Flow<Long> {
        return database.extension_storeQueries
            .getCount()
            .subscribeToOne()
    }

    override suspend fun remove(indexUrl: String) {
        database.extension_storeQueries.delete(indexUrl)
    }

    private fun extensionStoreMapper(
        indexUrl: String,
        name: String,
        badgeLabel: String,
        signingKey: String,
        contactWebsite: String,
        contactDiscord: String?,
        isLegacy: Boolean,
        extensionListUrl: String?,
    ): ExtensionStore = ExtensionStore(
        indexUrl = indexUrl,
        name = name,
        badgeLabel = badgeLabel,
        signingKey = ExtensionStore.normalizeSigningKey(signingKey) ?: signingKey,
        contact = ExtensionStore.Contact(
            website = contactWebsite,
            discord = contactDiscord,
        ),
        isLegacy = isLegacy,
        extensionListUrl = extensionListUrl,
    )
}
