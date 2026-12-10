package eu.kanade.tachiyomi.ui.reader.viewer.pager.dual

import android.view.View
import android.view.ViewGroup
import eu.kanade.tachiyomi.ui.reader.model.ChapterTransition
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.model.ViewerChapters
import eu.kanade.tachiyomi.util.system.createReaderThemeContext
import eu.kanade.tachiyomi.widget.ViewPagerAdapter
import fork.core.reader.DualPageLayoutPolicy
import tachiyomi.core.common.util.system.logcat

/**
 * A11 (traspaso backlog): pager adapter of the dual-page viewer. Each position is a [DualSlot]
 * — one screen with up to two pages — instead of the stock flat list of single items.
 */
class DualPageViewerAdapter(
    private val viewer: DualPagePagerViewer,
    private val pagerItems: DualPagerItems,
) : ViewPagerAdapter() {

    /**
     * List of currently set slots.
     */
    val slots: List<DualSlot>
        get() = pagerItems.slots

    /**
     * Context that has been wrapped to use the correct theme values based on the
     * current app theme and reader background color
     */
    private var readerThemedContext = viewer.activity.createReaderThemeContext()

    /**
     * Updates this adapter with the given [chapters]. It handles setting a few pages of the
     * next/previous chapter to allow seamless transitions and inverting the screens if the
     * viewer has R2L direction.
     */
    fun setChapters(chapters: ViewerChapters, forceTransition: Boolean) {
        val update = pagerItems.setChapters(chapters, forceTransition, viewer.pager.currentItem)
        notifyDataSetChanged()
        update.position?.let { viewer.pager.setCurrentItem(it, false) }
    }

    /**
     * Re-joins the screens after a page decoded as [kind] and keeps the
     * pager on the same page — the J2K "full page" re-join, scoped to the pairing.
     */
    fun onPageAspectKnown(page: ReaderPage, kind: DualPageLayoutPolicy.PageKind) {
        if (!pagerItems.onPageAspectKnown(page, kind)) return
        val update = pagerItems.rejoin(viewer.pager.currentItem)
        notifyDataSetChanged()
        update.position?.let { viewer.pager.setCurrentItem(it, false) }
        viewer.onSlotSettled()
    }

    /**
     * Re-joins the screens after the pairing shift was toggled, keeping the current page.
     */
    fun onShiftChanged() {
        val update = pagerItems.rejoin(viewer.pager.currentItem)
        notifyDataSetChanged()
        update.position?.let { viewer.pager.setCurrentItem(it, false) }
        viewer.onSlotSettled()
    }

    fun refresh() {
        readerThemedContext = viewer.activity.createReaderThemeContext()
    }

    /**
     * Returns the amount of screens of the adapter.
     */
    override fun getCount(): Int {
        return slots.size
    }

    /**
     * Creates a new view for the slot at the given [position].
     */
    override fun createView(container: ViewGroup, position: Int): View {
        val slot = slots[position]
        return when (val first = slot.first) {
            is ReaderPage -> DualPageHolder(readerThemedContext, viewer, first, slot.second, viewer.isReversed)
            is ChapterTransition -> DualPageTransitionHolder(readerThemedContext, viewer, first)
            else -> throw NotImplementedError("Holder for ${first.javaClass} not implemented")
        }
    }

    /**
     * Returns the current position of the given [view] on the adapter.
     */
    override fun getItemPosition(view: Any): Int {
        if (view is PositionableView) {
            val position = slots.indexOfFirst { it == view.item }
            if (position != -1) {
                return position
            } else {
                logcat { "Position for ${view.item} not found" }
            }
        }
        return POSITION_NONE
    }
}
