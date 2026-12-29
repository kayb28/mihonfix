package eu.kanade.tachiyomi.data.download

import java.security.MessageDigest

/**
 * Pure decisions about download integrity: extension timeouts, the identity
 * of a partial download, and whether the files on disk are the pages that
 * were asked for.
 */
object DownloadIntegrityPolicy {

    // Network calls already carry a 2 minute call timeout; these bound the
    // whole extension call, which may chain several requests or a WebView.
    const val PAGE_LIST_TIMEOUT_MS = 5 * 60_000L
    const val IMAGE_URL_TIMEOUT_MS = 5 * 60_000L
    const val IMAGE_TIMEOUT_MS = 10 * 60_000L
    const val CHAPTER_URL_TIMEOUT_MS = 30_000L

    const val MANIFEST_FILE = ".download-manifest"

    /** A file in a chapter's temporary directory. */
    data class PageFile(val name: String, val size: Long)

    /**
     * Identity of a partial download: the chapter plus the page list it was
     * started from. A temporary directory whose fingerprint differs belongs
     * to another version of the chapter and its pages must not be reused.
     */
    fun fingerprint(chapterUrl: String, pageKeys: List<String>): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(chapterUrl.toByteArray())
        pageKeys.forEach { key ->
            digest.update(0)
            digest.update(key.toByteArray())
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** Zero-padded page prefix, e.g. "001" or "0001" for long chapters. */
    fun pagePrefix(index: Int, pageCount: Int): String {
        val digitCount = pageCount.toString().length.coerceAtLeast(3)
        return "%0${digitCount}d".format(index)
    }

    private val pageFileRegex = Regex("""^(\d+)(?:__\d+)?\..+""")

    /** The page prefix a file belongs to, or null when it is not a page file. */
    fun pageFilePrefix(name: String): String? =
        pageFileRegex.matchEntire(name.removeSuffix(".tmp"))?.groupValues?.get(1)

    private fun isPrimary(name: String, prefix: String): Boolean =
        name.startsWith("$prefix.") || name.startsWith("${prefix}__001.")

    /**
     * Files to delete before (re)starting: pages beyond the current page
     * list, duplicates of a page, and partial files for pages already saved.
     * Without this, leftovers from a longer earlier version fail the count
     * check on every retry.
     */
    fun stalePageFiles(files: List<PageFile>, pageCount: Int): List<String> {
        val expected = (0 until pageCount).mapTo(HashSet()) { pagePrefix(it, pageCount) }
        val stale = mutableListOf<String>()
        val keptPrimary = HashSet<String>()
        // Valid primaries first, so a duplicate empty file never wins
        val sorted = files.sortedByDescending { it.size > 0 }
        for (file in sorted) {
            val prefix = pageFilePrefix(file.name) ?: continue
            when {
                prefix !in expected -> stale += file.name
                file.name.endsWith(".tmp") -> {
                    if (sorted.any { it.name != file.name && isPrimary(it.name, prefix) && it.size > 0 }) {
                        stale += file.name
                    }
                }
                isPrimary(file.name, prefix) -> {
                    if (!keptPrimary.add(prefix)) stale += file.name
                }
            }
        }
        return stale
    }

    /**
     * True only when every expected page is present exactly once, non-empty,
     * with no partial or extra page files. Counting files is not enough:
     * the wrong pages in the right amount are still the wrong chapter.
     */
    fun isComplete(files: List<PageFile>, pageCount: Int): Boolean {
        if (pageCount <= 0) return false
        val expected = (0 until pageCount).map { pagePrefix(it, pageCount) }
        val expectedSet = expected.toSet()
        for (file in files) {
            if (file.name == MANIFEST_FILE || file.name == ".nomedia" || file.name == "ComicInfo.xml") continue
            val prefix = pageFilePrefix(file.name) ?: return false
            if (prefix !in expectedSet) return false
            if (file.name.endsWith(".tmp")) return false
            if (file.size <= 0) return false
        }
        return expected.all { prefix -> files.count { isPrimary(it.name, prefix) } == 1 }
    }
}
