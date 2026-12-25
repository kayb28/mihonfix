package eu.kanade.tachiyomi.ui.browse.source

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Shared row model and preset table for the two "User-Agent for this source"
 * entries (sources tab long-press menu and extension details screen), mirroring
 * [DomainRuleUi].
 */
object UserAgentRuleUi {

    data class SourceInput(val sourceId: Long, val baseUrl: String?)

    data class Row(val sourceId: Long, val host: String, val activeRule: String?)

    val presets: List<Pair<String, String>> = listOf(
        "Android" to
            "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/149.0.0.0 Mobile Safari/537.36",
        "Windows" to
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/149.0.0.0 Safari/537.36",
        "macOS" to
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/149.0.0.0 Safari/537.36",
        "Linux" to
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/149.0.0.0 Safari/537.36",
        "iPhone" to
            "Mozilla/5.0 (iPhone; CPU iPhone OS 18_5 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.5 Mobile/15E148 Safari/604.1",
    )

    fun hostOf(url: String?): String? = url?.toHttpUrlOrNull()?.host

    fun activeRuleLabel(host: String, userAgentFor: (String) -> String?): String? =
        userAgentFor(host)?.takeIf { it.isNotBlank() }

    fun rows(sources: List<SourceInput>, userAgentFor: (String) -> String?): List<Row> {
        return sources.mapNotNull { input ->
            val host = hostOf(input.baseUrl) ?: return@mapNotNull null
            Row(sourceId = input.sourceId, host = host, activeRule = activeRuleLabel(host, userAgentFor))
        }
    }
}
