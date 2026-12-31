package eu.kanade.tachiyomi.extension.es.mhscans

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log

/**
 * Forwards an `https://mhscans.com/comics/<slug>` deep link into Mihon's global search
 * using the `eu.kanade.tachiyomi.SEARCH` action. The host app picks the search up, scopes it
 * to this extension's package via the `filter` extra, and shows the matching manga.
 *
 * The incoming URI is validated here, not trusted from the intent filter:
 * this activity is exported, so any app can invoke it with an arbitrary URI.
 * Only https on the site host (or its www) with a non-blank slug segment is
 * forwarded, and what is forwarded is a canonical series URL rebuilt from
 * that slug — chapter paths, queries and foreign hosts never reach the
 * source's URL fetcher. The SEARCH intent stays implicit (the host package
 * differs between Mihon builds), but its payload is now only that canonical
 * URL plus this package as filter.
 *
 * Theme.NoDisplay + excludeFromRecents so the handoff doesn't leave an empty task behind —
 * same pattern every other extension's UrlActivity uses.
 */
class MHScansUrlActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val canonical = intent.data?.let(::canonicalSeriesUrl)
        if (canonical != null) {
            Intent().apply {
                action = "eu.kanade.tachiyomi.SEARCH"
                putExtra("query", canonical)
                putExtra("filter", packageName)
            }.also { searchIntent ->
                try {
                    startActivity(searchIntent)
                } catch (e: ActivityNotFoundException) {
                    Log.e(packageName, "Unable to launch Mihon search activity", e)
                }
            }
        } else {
            Log.e(packageName, "Rejected non-MHScans deep link")
        }
        finish()
    }

    private fun canonicalSeriesUrl(data: Uri): String? {
        if (data.scheme != "https") return null
        val host = data.host?.lowercase() ?: return null
        if (host != "mhscans.com" && host != "www.mhscans.com") return null
        val segments = data.pathSegments
        if (segments.size < 2 || segments[0] != "comics") return null
        val slug = segments[1].trim()
        if (slug.isEmpty() || slug.any { it.isWhitespace() }) return null
        return "https://mhscans.com/comics/" + Uri.encode(slug) + "/"
    }
}
