package eu.kanade.tachiyomi.ui.reader.viewer.pager.dual

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import eu.kanade.tachiyomi.ui.reader.model.ChapterTransition
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.model.ViewerChapters
import eu.kanade.tachiyomi.ui.reader.viewer.viewerItems
import fork.core.reader.DualPageLayoutPolicy

/**
 * One screen of the dual-page viewer: [first] is a page or a chapter transition, [second] the
 * page paired next to it — null when it rides alone (a wide spread, the odd tail, or a transition).
 */
data class DualSlot(val first: Any, val second: ReaderPage?)

/**
 * A11 (traspaso backlog): the paired items of the dual-page pager. The stock [PagerItems]
 * builds a flat list; this joins it into screens of two pages of the SAME chapter — a wide
 * spread or a long strip always takes a whole screen and re-aligns the pairing after it
 * (the pure decision lives in [DualPageLayoutPolicy]). The viewer only learns a page's
 * kind after it decodes, so the join is recomputed on every aspect report, keeping the
 * screen on the same page.
 */
class DualPagerItems(
    private val isReversed: Boolean,
    private val shift: () -> Boolean,
) {

    /**
     * List of currently set slots.
     */
    var slots: List<DualSlot> by mutableStateOf(emptyList())
        private set

    var nextTransition: ChapterTransition.Next? = null
        private set

    var currentChapter: ReaderChapter? = null
        private set

    /**
     * The flat items of the last [setChapters], so an aspect report re-joins the SAME
     * instances (chapter transitions included) and the anchor below still matches.
     */
    private var flatItems: List<Any> = emptyList()

    /** Chapter id -> chapter-local page indices already known to be spreads or strips. */
    // D-16: keyed by chapter URL, not id (ids collide across sources/restores).
    private val pageKinds = mutableMapOf<String, MutableMap<Int, DualPageLayoutPolicy.PageKind>>()

    // FIJO-256-02/D-16: URL alone collides across sources; mangaId scopes it.
    private fun chapterKey(chapter: tachiyomi.domain.chapter.model.Chapter): String =
        "${chapter.mangaId}|${chapter.url}"

    /**
     * Updates the slots with the given [chapters] while the pager is at [currentPosition], and
     * returns where it must go to stay on the same item (null when it already is there).
     */
    fun setChapters(chapters: ViewerChapters, forceTransition: Boolean, currentPosition: Int): Update {
        flatItems = viewerItems(chapters, forceTransition)
        // D-16: purge kinds of chapters no longer present.
        val liveKeys = flatItems.filterIsInstance<ReaderPage>()
            .map { chapterKey(it.chapter.chapter) }.toSet()
        pageKinds.keys.retainAll(liveKeys)
        currentChapter = chapters.currChapter
        nextTransition = ChapterTransition.Next(chapters.currChapter, chapters.nextChapter)

        val anchor = slots.getOrNull(currentPosition)?.first
        slots = joinItems()
        return Update(positionOf(anchor, currentPosition))
    }

    /**
     * Re-joins the current items after a pairing input changed (a newly decoded aspect or a
     * live toggle of the shift preference) and returns where the pager must go to stay on the
     * same page; null when nothing needs to move.
     */
    fun rejoin(currentPosition: Int): Update {
        val anchor = slots.getOrNull(currentPosition)?.first
        slots = joinItems()
        return Update(positionOf(anchor, currentPosition))
    }

    /**
     * Records the [kind] [page] decoded as and returns whether the pairing inputs
     * changed — only then is a re-join worth a layout pass. NORMAL pages leave no
     * entry: only spreads and strips need remembering.
     */
    fun onPageAspectKnown(page: ReaderPage, kind: DualPageLayoutPolicy.PageKind): Boolean {
        val chapterId = chapterKey(page.chapter.chapter)
        val known = pageKinds.getOrPut(chapterId) { mutableMapOf() }
        val previous = known[page.index]
        if (previous == kind) return false
        if (kind == DualPageLayoutPolicy.PageKind.NORMAL) {
            known.remove(page.index)
        } else {
            known[page.index] = kind
        }
        return true
    }

    /**
     * The screen position of [page], whether it leads a slot or rides as the second page.
     */
    fun slotPositionOf(page: ReaderPage): Int? = slots
        .indexOfFirst { it.first === page || it.second === page }
        .takeIf { it != -1 }

    /**
     * Joins the flat items into screens: transitions keep their own screen, contiguous pages of
     * the same chapter pair among themselves (a chapter boundary never pairs), and the slot
     * order is reversed for right-to-left so the reading's first screen sits at the pager's
     * start — the same reversal the stock pager applies to its items.
     */
    private fun joinItems(): List<DualSlot> {
        val joined = mutableListOf<DualSlot>()
        var i = 0
        while (i < flatItems.size) {
            val item = flatItems[i]
            if (item !is ReaderPage) {
                joined += DualSlot(item, null)
                i += 1
                continue
            }
            val chapterId = chapterKey(item.chapter.chapter)
            var j = i
            while (j < flatItems.size) {
                val candidate = flatItems[j] as? ReaderPage ?: break
                if (chapterKey(candidate.chapter.chapter) != chapterId) break
                j += 1
            }
            val run = flatItems.subList(i, j).filterIsInstance<ReaderPage>()
            val knownKinds = pageKinds[chapterId].orEmpty()
            DualPageLayoutPolicy.pair(
                run.size,
                kind = { knownKinds[run[it].index] ?: DualPageLayoutPolicy.PageKind.NORMAL },
                shift = shift(),
            )
                .forEach { slot ->
                    joined += DualSlot(run[slot.first], slot.second?.let { run[it] })
                }
            i = j
        }
        return if (isReversed) joined.asReversed() else joined
    }

    /**
     * Where the pager goes after the slots change: to the screen holding the [anchor] item it
     * was on, as its leading page or its second — a re-pair may move it from one to the other.
     */
    private fun positionOf(anchor: Any?, currentPosition: Int): Int? {
        if (anchor == null) return null
        return slots.indexOfFirst { it.first === anchor || it.second === anchor }
            .takeIf { it != -1 && it != currentPosition }
    }

    /**
     * Where the pager goes after the slots change: to [position] to stay on the same item.
     */
    class Update(val position: Int?)
}
