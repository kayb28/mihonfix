package eu.kanade.tachiyomi.data.backup.restore.restorers

import dev.zacsweers.metro.Inject
import eu.kanade.tachiyomi.data.backup.models.BackupExtensionStore
import mihon.domain.extension.model.ExtensionStore
import mihon.domain.extension.repository.ExtensionStoreRepository

@Inject
class ExtensionStoreRestorer(
    private val extensionStoreRepository: ExtensionStoreRepository,
) {

    suspend operator fun invoke(
        backupStore: BackupExtensionStore,
    ) {
        require(backupStore.indexUrl.isNotBlank()) { "Extension store without an index URL" }
        require(backupStore.signingKey.isNotBlank()) { "Extension store without a signing key" }
        // A backup must not silently replace a known store's trust anchor
        val existing = extensionStoreRepository.getAll()
            .firstOrNull { it.indexUrl == backupStore.indexUrl }
        check(existing == null || existing.signingKey == backupStore.signingKey) {
            "Refusing to change the signing key of ${backupStore.name}"
        }
        extensionStoreRepository.upsert(
            ExtensionStore(
                indexUrl = backupStore.indexUrl,
                name = backupStore.name,
                badgeLabel = backupStore.badgeLabel ?: backupStore.name,
                signingKey = backupStore.signingKey,
                contact = ExtensionStore.Contact(
                    website = backupStore.contactWebsite,
                    discord = backupStore.contactDiscord,
                ),
                isLegacy = backupStore.isLegacy ?: true,
                extensionListUrl = backupStore.extensionListUrl,
            ),
        )
    }
}
