package eu.kanade.tachiyomi.ui.reader.viewer.pager.dual

import android.content.Context
import android.graphics.ColorFilter
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidColorFilter
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.children
import androidx.core.view.isGone
import androidx.core.view.isVisible
import androidx.viewpager.widget.ViewPager
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.ui.reader.ReaderActivity
import eu.kanade.tachiyomi.ui.reader.model.ChapterTransition
import eu.kanade.tachiyomi.ui.reader.model.InsertPage
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.model.ViewerChapters
import eu.kanade.tachiyomi.ui.reader.setting.GeneralSettings
import eu.kanade.tachiyomi.ui.reader.viewer.LocalPageColorFilter
import eu.kanade.tachiyomi.ui.reader.viewer.PagedSettings
import eu.kanade.tachiyomi.ui.reader.viewer.ReaderPageImageView.ZoomStartPosition
import eu.kanade.tachiyomi.ui.reader.viewer.Viewer
import eu.kanade.tachiyomi.ui.reader.viewer.collectChanges
import eu.kanade.tachiyomi.ui.reader.viewer.mouseWheelPaging
import eu.kanade.tachiyomi.ui.reader.viewer.pager.Pager
import eu.kanade.tachiyomi.ui.reader.viewer.position
import fork.core.reader.DualPageLayoutPolicy
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import mihon.app.di.appGraph
import tachiyomi.core.common.util.system.logcat

/**
 * A11 (traspaso backlog): the EXPERIMENTAL dual-page viewer — the era-Tachiyomi "double
 * pages" reading over the stock horizontal pager, rebuilt on this fork's viewer contract.
 * Two pages of the same chapter share a screen (L2R: leading page left; R2L: leading page
 * right); a wide spread takes the whole screen once its aspect is known (the pairing is a
 * pure decision in `fork.core.reader.DualPageLayoutPolicy`); chapter transitions keep their
 * own screen. Selected by the "page layout" preference for the stock backend's horizontal
 * modes — the HQ/EXPERIMENTAL backends and the vertical/webtoon modes are untouched.
 *
 * Known v1 scopes, deliberate: the leading page is the screen's reported page (progress,
 * long-press actions), and "navigate to pan" turns pages instead of panning a pair.
 */
@Suppress("LeakingThis")
class DualPagePagerViewer(val activity: ReaderActivity, val isReversed: Boolean) : Viewer {

    val graph by lazy { activity.appGraph }
    val downloadManager by lazy { graph.downloadManager }

    private val scope = MainScope()

    /**
     * View pager of this viewer, horizontal like the stock L2R/R2L pagers.
     */
    val pager = Pager(activity)

    private val settingsViewModel = activity.settingsViewModel

    /**
     * Settings every paged viewer uses, like scale mode on images or tap zones.
     */
    val paged: PagedSettings
        get() = settingsViewModel.paged.value

    /**
     * Settings shared by every viewer, like allow taps or page transitions.
     */
    val general: GeneralSettings
        get() = settingsViewModel.general.value

    val imageZoomType: ZoomStartPosition
        get() = paged.page.zoomStart.position(
            auto = if (isReversed) ZoomStartPosition.RIGHT else ZoomStartPosition.LEFT,
        )

    /**
     * The pairing shift preference, re-read on every join.
     */
    private val pagerShift: () -> Boolean = {
        settingsViewModel.preferences.pagerDualPageShift.get()
    }

    private val pagerItems = DualPagerItems(isReversed = isReversed, shift = pagerShift)

    private val adapter = DualPageViewerAdapter(this, pagerItems)

    /**
     * The slot the pager is on; its leading page is the reader's reported page.
     */
    private var currentSlot: DualSlot? = null

    /**
     * Viewer chapters to set when the pager enters idle mode, so a chapter change while the
     * pager is still settling does not yank the screen under the user's finger.
     */
    private var awaitingIdleViewerChapters: ViewerChapters? = null

    private var isIdle = true

    private val pagerListener = object : ViewPager.SimpleOnPageChangeListener() {
        override fun onPageSelected(position: Int) {
            if (!activity.isScrollingThroughPages) {
                activity.hideMenu()
            }
            onPageChange(position)
        }

        override fun onPageScrollStateChanged(state: Int) {
            isIdle = state == ViewPager.SCROLL_STATE_IDLE
            if (isIdle) {
                awaitingIdleViewerChapters?.let { chapters ->
                    awaitingIdleViewerChapters = null
                    setChaptersInternal(chapters)
                }
            }
        }
    }

    init {
        pager.isVisible = false // Don't layout the pager yet
        pager.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        pager.isFocusable = false
        pager.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        pager.offscreenPageLimit = 1
        pager.id = R.id.reader_pager
        pager.adapter = adapter
        pager.addOnPageChangeListener(pagerListener)
        pager.tapListener = { event ->
            val viewPosition = IntArray(2)
            pager.getLocationOnScreen(viewPosition)
            val viewPositionRelativeToWindow = IntArray(2)
            pager.getLocationInWindow(viewPositionRelativeToWindow)
            val pos = Offset(
                (event.rawX - viewPosition[0] + viewPositionRelativeToWindow[0]) / pager.width,
                (event.rawY - viewPosition[1] + viewPositionRelativeToWindow[1]) / pager.height,
            )
            activity.onViewerTap(pos)
        }
        pager.longTapListener = f@{
            if (activity.viewModel.state.value.menuVisible || general.longTapEnabled) {
                val slot = adapter.slots.getOrNull(pager.currentItem)
                val page = slot?.first
                if (page is ReaderPage) {
                    activity.onPageLongTap(page)
                    return@f true
                }
            }
            false
        }

        settingsViewModel.general.collectChanges(scope) { old, new ->
            if (old != null && old.theme != new.theme) {
                refreshAdapter()
            }
        }
        settingsViewModel.paged.collectChanges(scope) { old, new ->
            if (old != null && old.page != new.page) {
                refreshAdapter()
            }
        }
        // A live toggle of the pairing shift re-joins the screens on the spot, keeping the
        // page the reader is on (no viewer swap, no build).
        settingsViewModel.preferences.pagerDualPageShift.changes()
            .drop(1)
            .onEach { adapter.onShiftChanged() }
            .launchIn(scope)
    }

    override fun destroy() {
        super.destroy()
        scope.cancel()
    }

    /** The page images' colours, for holders made later - see [LocalPageColorFilter]. */
    var pageColorFilter: ColorFilter? = null
        private set

    @Composable
    override fun Content(modifier: Modifier) {
        val filter = LocalPageColorFilter.current
        val pageFilter = remember(filter) { filter?.asAndroidColorFilter() }
        SideEffect {
            pageColorFilter = pageFilter
            // The pager keeps every screen it holds as a child.
            pager.children.filterIsInstance<DualPageHolder>().forEach { it.setPageColorFilter(pageFilter) }
        }
        AndroidView(
            factory = { context -> DisallowInterceptBarrier(context).apply { addView(pager) } },
            modifier = modifier.mouseWheelPaging(this),
        )
    }

    /**
     * Tells this viewer to set the given [chapters] as active. If the pager is currently idle,
     * it sets the chapters immediately, otherwise they are set when it becomes idle.
     */
    override fun setChapters(chapters: ViewerChapters) {
        if (isIdle) {
            setChaptersInternal(chapters)
        } else {
            awaitingIdleViewerChapters = chapters
        }
    }

    /**
     * Sets the active [chapters] on this pager.
     */
    private fun setChaptersInternal(chapters: ViewerChapters) {
        // Remove listener so the change in item doesn't trigger it
        pager.removeOnPageChangeListener(pagerListener)

        val forceTransition = general.alwaysShowChapterTransition ||
            adapter.slots.getOrNull(pager.currentItem)?.first is ChapterTransition
        adapter.setChapters(chapters, forceTransition)

        // Layout the pager once a chapter is being set
        if (pager.isGone) {
            logcat { "Dual pager first layout" }
            val pages = chapters.currChapter.pages
            if (pages != null) {
                // D-7: negative requestedPage / empty list must not crash.
                if (pages.isNotEmpty()) {
                    moveToPage(pages[chapters.currChapter.requestedPage.coerceIn(0, pages.lastIndex)])
                }
                pager.isVisible = true
            }
        }

        pager.addOnPageChangeListener(pagerListener)
        // Manually call onPageChange to update the UI
        onPageChange(pager.currentItem)
    }

    /**
     * Tells this viewer to move to the given [page]: the screen holding it, as the leading
     * page or as the second of its pair.
     */
    override fun moveToPage(page: ReaderPage) {
        val position = pagerItems.slotPositionOf(page)
        if (position != null) {
            val currentPosition = pager.currentItem
            pager.setCurrentItem(position, true)
            // manually call onPageChange since ViewPager listener is not triggered in this case
            if (currentPosition == position) {
                onPageChange(position)
            }
        } else {
            logcat { "Page $page not found in dual pager" }
        }
    }

    override fun moveForward() = move(if (isReversed) -1 else 1)

    override fun moveBackward() = move(if (isReversed) 1 else -1)

    /**
     * Moves to the adjacent screen in the reading direction. The dual viewer turns pages
     * instead of panning a pair (a pair zooms as one image each half, so a pan would have
     * to pick a half — v1 keeps the tap zones turning screens).
     */
    private fun move(delta: Int) {
        val target = pager.currentItem + delta
        if (target in 0 until adapter.count) {
            pager.setCurrentItem(target, general.usePageTransitions)
        }
    }

    /**
     * A page's aspect became known (it decoded): re-join the pairing so a spread or a
     * strip takes the whole screen, keeping the pager on the same page. Safe from any thread.
     */
    fun onPageAspectKnown(page: ReaderPage, kind: DualPageLayoutPolicy.PageKind) {
        activity.runOnUiThread {
            if (!activity.isFinishing) {
                adapter.onPageAspectKnown(page, kind)
            }
        }
    }

    /**
     * Re-reports the current screen after a re-join, so the activity's page state follows
     * the pairing instead of lagging one screen behind.
     */
    fun onSlotSettled() {
        onPageChange(pager.currentItem, force = true)
    }

    /**
     * The [position]'s screen became active: report its leading page to the activity (the
     * page the user is on, whose progress is saved), tell the holders, and preload the next
     * chapter when the current one runs out.
     */
    private fun onPageChange(position: Int, force: Boolean = false) {
        val slot = adapter.slots.getOrNull(position) ?: return
        if (!force && currentSlot == slot) return

        val previousSlot = currentSlot
        currentSlot = slot

        when (val leading = slot.first) {
            is ReaderPage -> {
                val forward = forward(previousSlot, slot)
                activity.onPageSelected(leading)
                holderAt(position)?.onPageSelected(forward)

                val pages = leading.chapter.pages ?: return
                // Preload next chapter once we're within the last 5 pages of the current one
                val inPreloadRange = pages.size - leading.number < 5
                if (inPreloadRange && leading.chapter == pagerItems.currentChapter) {
                    logcat { "Request preload next chapter because we're at page ${leading.number} of ${pages.size}" }
                    pagerItems.nextTransition?.to?.let(activity::requestPreloadChapter)
                }
            }
            is ChapterTransition -> {
                val toChapter = leading.to
                if (toChapter != null) {
                    logcat { "Request preload destination chapter because we're on the transition" }
                    activity.requestPreloadChapter(toChapter)
                } else if (leading is ChapterTransition.Next) {
                    // No more chapters, show menu because the user is probably going to close the reader
                    activity.showMenu()
                }
            }
        }
    }

    /**
     * Whether the screen was reached moving forward through the reading direction.
     */
    private fun forward(previous: DualSlot?, current: DualSlot): Boolean {
        val previousPage = previous?.first as? ReaderPage ?: return true
        val page = current.first as? ReaderPage ?: return true
        return when {
            // the InsertPage is always the second in the reading direction (defensive: the
            // dual viewer never splits pages, but a slot may hold one)
            page.number == previousPage.number -> page is InsertPage
            else -> page.number > previousPage.number
        }
    }

    private fun holderAt(position: Int): DualPageHolder? = pager.children
        .filterIsInstance<DualPageHolder>()
        .firstOrNull { it.item == adapter.slots.getOrNull(position) }

    /**
     * Resets the adapter in order to recreate all the views. Used when an image configuration
     * changed.
     */
    private fun refreshAdapter() {
        val currentItem = pager.currentItem
        adapter.refresh()
        pager.adapter = adapter
        pager.setCurrentItem(currentItem, false)
    }
}

/**
 * Keeps [requestDisallowInterceptTouchEvent] from reaching Compose — the same barrier the
 * stock pager uses: its interop filter cancels the gesture when a child re-allows
 * intercepting mid-drag, which stops a zoomed page from handing the drag to the pager at
 * its edge.
 */
private class DisallowInterceptBarrier(context: Context) : FrameLayout(context) {
    override fun requestDisallowInterceptTouchEvent(disallowIntercept: Boolean) = Unit
}
