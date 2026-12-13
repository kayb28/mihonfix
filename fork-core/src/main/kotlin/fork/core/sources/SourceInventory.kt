package fork.core.sources

/**
 * The installed-source inventory (the commission of 2026-12-13): the owner
 * counted 406 sources by package prefix and later saw a bulk-disable sheet
 * offering 1452 — the real number of installed sources was unknown, and every
 * estimate from outside the app is a guess. This policy turns the app's own
 * source list into an honest count: how many are installed, how many are
 * active, and the split by language. Nothing here fetches anything; the input
 * is exactly the list the app already holds.
 *
 * A source is ACTIVE when its language is enabled and it is not individually
 * disabled — the same rule the enabled-sources list applies. The local source
 * (lang "") is installed but never counted as an online source: it is not part
 * of any search or migration burst.
 */
object SourceInventory {

    data class SourceFact(
        val id: String,
        val lang: String,
        val isStub: Boolean,
    )

    data class LanguageCount(
        val lang: String,
        val installed: Int,
        val active: Int,
    )

    data class Report(
        val installed: Int,
        val active: Int,
        val stubs: Int,
        val byLanguage: List<LanguageCount>,
    )

    fun summarize(
        sources: List<SourceFact>,
        enabledLanguages: Set<String>,
        disabledSourceIds: Set<String>,
    ): Report {
        val online = sources.filter { it.lang.isNotEmpty() }
        var active = 0
        var stubs = 0
        val byLang = LinkedHashMap<String, IntArray>()
        for (fact in online) {
            val id = fact.id
            if (fact.isStub) stubs++
            val counts = byLang.getOrPut(fact.lang) { intArrayOf(0, 0) }
            counts[0]++
            if (fact.lang in enabledLanguages && id !in disabledSourceIds) {
                counts[1]++
                active++
            }
        }
        return Report(
            installed = online.size,
            active = active,
            stubs = stubs,
            byLanguage = byLang.entries
                .map { (lang, c) -> LanguageCount(lang, c[0], c[1]) }
                .sortedWith(compareByDescending<LanguageCount> { it.installed }.thenBy { it.lang }),
        )
    }
}
