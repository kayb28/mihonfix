package mihon.domain.extension.model

data class ExtensionStore(
    val indexUrl: String,
    val name: String,
    val badgeLabel: String,
    val signingKey: String,
    val contact: Contact,
    val isLegacy: Boolean,
    val extensionListUrl: String?,
) {
    data class Contact(
        val website: String,
        val discord: String?,
    )

    companion object {
        /** Placeholder for a store added from preferences before its index was ever fetched. */
        const val NO_SIGNING_KEY = "NO_SIGNING_KEY"

        private val SIGNING_KEY_REGEX = Regex("[0-9a-f]{64}")

        /** Canonical form of a SHA-256 fingerprint, or null if it isn't one. */
        fun normalizeSigningKey(raw: String): String? {
            val normalized = raw.filterNot { it == ':' || it.isWhitespace() }.lowercase()
            return normalized.takeIf { SIGNING_KEY_REGEX.matches(it) }
        }
    }
}
