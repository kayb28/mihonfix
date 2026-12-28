package mihon.domain.source.interactor

import java.util.Locale

/**
 * Pure decision layer for the cover of a manga updated from its source (orden del usuario
 * 2026-12-02, fix portadas A′; diagnosis in `docs/INFORME_INVESTIGACION_PORTADAS.md`).
 *
 * The bug: `UpdateMangaFromRemote` applied ANY different `thumbnail_url` the source returned,
 * whether or not details had been requested. The source contract allows a source to return
 * details on the chapters path (`Source.getMangaUpdate`), so a CDN that rotates URLs made
 * every library update delete the cached cover, stamp `coverLastModified` and download the
 * same image again — with «Actualizar automáticamente los metadatos» off.
 *
 * The contract restored here (the one J2K and Yokai keep from the Tachiyomi era): a cover only
 * changes when the user asked for details (`fetchDetails`, the preference) or refreshed the
 * title by hand (`manualFetch`). A change that arrives otherwise is NOT applied — cosmetic or
 * real alike — and is reported as [Plan.discarded] so the caller can log it. With either flag
 * set, the behavior is the pre-existing one, branch for branch.
 */
object CoverRefreshPolicy {

    /** How the remote thumbnail URL relates to the stored one. */
    enum class UrlChange {
        /** The same URL. */
        NONE,

        /** The same scheme, host and path under another query, fragment or notation (the usual
         * rotation of CDN tokens): the same image under another URL. */
        COSMETIC,

        /** Scheme, host or path differ, or one of the URLs cannot be compared: another image. */
        REAL,
    }

    /** What the update route does with the cover. */
    data class Plan(
        /** Write the remote URL; otherwise the stored one stays. */
        val applyRemoteUrl: Boolean,
        /** Delete the file cached under the stored URL (`CoverCache` names it by md5 of the URL). */
        val deleteCachedCover: Boolean,
        /** Stamp `coverLastModified` — the Coil key of a cover is `url;coverLastModified`. */
        val stampLastModified: Boolean,
        val change: UrlChange,
        /** A COSMETIC or REAL change arrived with neither details nor a manual fetch requested,
         * and was not applied. */
        val discarded: Boolean,
    ) {
        /** A remote URL never removes a cover the user picked: only the URL-keyed file goes. */
        val deleteCustomCover: Boolean get() = false
    }

    /**
     * Decides what an update does with the cover. [isLocal] and [hasCustomCover] carry the two
     * manga-specific branches of the route: a local source stamps without deleting anything,
     * and a custom cover is never replaced by a remote URL.
     */
    fun plan(
        localUrl: String?,
        remoteUrl: String?,
        fetchDetails: Boolean,
        manualFetch: Boolean,
        isLocal: Boolean = false,
        hasCustomCover: Boolean = false,
    ): Plan {
        // An empty remote URL never refreshes: the existing cover must not be "lost".
        if (remoteUrl.isNullOrEmpty()) return Plan(false, false, false, UrlChange.NONE, false)
        // Medio 12: a garbage/non-http remote URL never overwrites the
        // stored cover nor deletes its cache.
        val remoteResource = normalize(remoteUrl)
        if (remoteResource == null || remoteResource.scheme !in setOf("http", "https")) {
            return Plan(false, false, false, UrlChange.REAL, discarded = true)
        }

        val change = classifyChange(localUrl, remoteUrl)
        val apply = when {
            // Same URL: only a manual fetch downloads it again.
            change == UrlChange.NONE -> manualFetch
            // Details were asked for, or the user refreshed by hand: apply whatever arrived.
            fetchDetails || manualFetch -> true
            // Otherwise the change is not applied, cosmetic or real alike (A′).
            else -> return Plan(false, false, false, change, discarded = true)
        }
        if (!apply) return Plan(false, false, false, change, false)

        return when {
            isLocal -> Plan(true, false, true, change, false)
            hasCustomCover -> Plan(true, true, false, change, false)
            else -> Plan(true, true, true, change, false)
        }
    }

    /**
     * NONE when both URLs are the same string; COSMETIC when they name the same resource —
     * scheme, host (a non-default port makes another host) and path — and differ only in query,
     * fragment or notation; REAL otherwise, including a URL that is not an absolute
     * `scheme://host/…` one (a relative path, `data:`, `file:`): what cannot be compared counts
     * as a real change.
     */
    fun classifyChange(localUrl: String?, remoteUrl: String?): UrlChange {
        if (localUrl == remoteUrl) return UrlChange.NONE
        if (localUrl.isNullOrEmpty() || remoteUrl.isNullOrEmpty()) return UrlChange.REAL
        val local = normalize(localUrl) ?: return UrlChange.REAL
        val remote = normalize(remoteUrl) ?: return UrlChange.REAL
        return if (local == remote) UrlChange.COSMETIC else UrlChange.REAL
    }

    /** The host of a cover URL (notation normalized) for the diagnostic log; null if unparsable. */
    fun hostOf(url: String?): String? = url?.let(::normalize)?.host

    /** The part of a URL that identifies the image: scheme, host and path. */
    private data class Resource(val scheme: String, val host: String, val path: String)

    private val SCHEME = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*)://")

    /**
     * `https://CDN.example.com:443/covers/a.jpg?v=1#x` → Resource(`https`, `cdn.example.com`,
     * `/covers/a.jpg`). Null without a `scheme://host` prefix.
     */
    private fun normalize(url: String): Resource? {
        val scheme = SCHEME.find(url)?.groupValues?.get(1)?.lowercase(Locale.ROOT) ?: return null
        val rest = url.substringAfter("://")
        val authorityEnd = rest.indexOfFirst { it == '/' || it == '?' || it == '#' }
            .let { if (it == -1) rest.length else it }
        var host = rest.substring(0, authorityEnd)
            .lowercase(Locale.ROOT)
            .substringAfterLast('@') // credentials do not make another host
        // Nor does the default port of the scheme.
        val defaultPort = when (scheme) {
            "https" -> ":443"
            "http" -> ":80"
            else -> null
        }
        if (defaultPort != null && host.endsWith(defaultPort)) host = host.removeSuffix(defaultPort)
        if (host.isEmpty()) return null
        val path = rest.substring(authorityEnd)
            .substringBefore('?')
            .substringBefore('#')
            .ifEmpty { "/" }
        return Resource(scheme, host, path)
    }
}
