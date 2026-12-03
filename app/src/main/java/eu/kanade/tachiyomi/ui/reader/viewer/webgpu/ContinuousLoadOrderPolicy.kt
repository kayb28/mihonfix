package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

/**
 * Regresión R2b (orden 2026-12-02 + enmienda v2, FIX B): the download queue's load
 * priority - the OLD viewer's contract, from the user's memory. After an app re-entry
 * the pages ABOVE the restored one are still placeholder-shaped while their textures
 * arrive LAST; the pre-existing queue was only PARTIALLY down-first (the page above the
 * reference was interleaved SECOND, before everything below). The strict contract loads
 * from the reference page DOWNWARD first, and the pages above AFTER: the spot being
 * read gets its real shape sooner and the loading anchor (FIX A) holds a mostly-grown
 * document, so the growth that remains above is the smallest possible.
 *
 * Pure JVM (generic list in, ordered list out), same pattern as the Continuous* policies.
 */
object ContinuousLoadOrderPolicy {

    /**
     * R2b FIX B: the queue order `[ref, ref+1 … last, ref−1 … 0]` - down-first, strictly.
     * An out-of-range [refIndex] clamps into the list (the caller passes the restored
     * page's index, always in range).
     */
    fun <T> loadQueue(pages: List<T>, refIndex: Int): List<T> {
        if (pages.isEmpty()) return emptyList()
        val ref = refIndex.coerceIn(pages.indices)
        return buildList {
            add(pages[ref])
            for (i in ref + 1..pages.lastIndex) add(pages[i])
            for (i in ref - 1 downTo 0) add(pages[i])
        }
    }
}
