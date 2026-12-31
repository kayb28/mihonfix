package mihon.data.extension.model

import mihon.domain.extension.model.ExtensionStore
import java.net.URI

interface BaseNetworkExtensionStore {
    fun toExtensionStore(indexUrl: String): ExtensionStore
}

private val PACKAGE_NAME_REGEX = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")

/** Store metadata is untrusted input: a package name must never carry path separators into file names. */
internal fun String.isValidPackageName(): Boolean = PACKAGE_NAME_REGEX.matches(this)

/** Only https URLs may be fetched or opened on a store's say-so. */
internal fun String.isHttpsUrl(): Boolean {
    val uri = runCatching { URI(this) }.getOrNull() ?: return false
    return uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()
}

internal fun String.httpsUrlOrEmpty(): String = if (isHttpsUrl()) this else ""

internal fun String?.httpsUrlOrNull(): String? = this?.takeIf { it.isHttpsUrl() }

/** A store whose signing key isn't a SHA-256 fingerprint can't be trusted to name its apks. */
internal fun requireSigningKey(raw: String): String {
    return ExtensionStore.normalizeSigningKey(raw)
        ?: throw IllegalArgumentException("Extension store signing key is not a SHA-256 fingerprint")
}
