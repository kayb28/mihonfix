package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import ca.mpreg.webgpuviewer.viewer.ImagePage
import ca.mpreg.webgpuviewer.viewer.ImageViewerContinuous
import ca.mpreg.webgpuviewer.viewer.ImageViewerContinuousState
import eu.kanade.tachiyomi.ui.reader.ReaderActivity
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.viewer.mouseWheelPaging
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.max
import kotlin.math.min

/**
 * Cap on the preload window each side of the viewport. Zooming far out can
 * put dozens of pages on screen; decoding all of them at full resolution
 * is GPU memory the reader does not have. Pages past the cap still draw
 * when fetched, they are just not all kept decoded at once.
 */
private const val MAX_PRELOAD_EACH_SIDE = 12

/** Cap on visible pages counted towards the cache size; see [MAX_PRELOAD_EACH_SIDE]. */
private const val MAX_WINDOW_PAGES = 24

class WebGpuViewerContinuous(activity: ReaderActivity, val useGap: Boolean = false) :
    WebGpuViewer(activity, isReversed = false, isVertical = true, viewerState = ImageViewerContinuousState()) {

    override val isContinuous: Boolean get() = true

    // How many pages the viewport shows depends on the zoom, and a page on screen has to be
    // decoded rather than merely reserved - so the window follows what the last frame reached,
    // up to the caps above.
    override val preloadAhead get() = max(3, min(MAX_PRELOAD_EACH_SIDE, state.pagesBelow))
    override val preloadBehind get() = max(2, min(MAX_PRELOAD_EACH_SIDE, state.pagesAbove))

    override val cacheSize get() = 2 + 2 * max(4, min(MAX_WINDOW_PAGES, state.pagesAbove + state.pagesBelow))

    private val state get() = viewerState as ImageViewerContinuousState

    // onViewport runs in the library's frame callback. It only records the
    // latest read-through page here; the work (cache lookup under the base
    // lock, menu, preload) runs posted on the main scope, coalesced to the
    // newest frame. The generation drops work queued before a jump/destroy.
    private val viewportLock = Object()
    private val viewportGeneration = AtomicInteger(0)
    private var pendingReadThrough: ImagePage? = null
    private var pendingGeneration = 0
    private var pendingAtEdge = false
    private var pendingSet = false
    private var viewportJobQueued = false

    /** Null until the first frame, so opening mid-document neither shows nor hides. */
    @Volatile
    private var wasAtEdge: Boolean? = null

    @Volatile
    private var lastReadThrough: ImagePage? = null

    /**
     * Logical identity of [lastReadThrough] (chapter + index, or the
     * transition's chapters), not object identity: the same page recreated
     * after an eviction is not a page change and must not hide a menu the
     * user just opened.
     */
    @Volatile
    private var lastReadThroughKey: Any? = null

    // Window the last processed frame preloaded/trimmed for.
    private var lastPreloadAhead = preloadAhead
    private var lastPreloadBehind = preloadBehind
    private var lastCacheSize = cacheSize

    @Composable
    override fun Content(modifier: Modifier) {
        // Same viewport capture as the base: the node the strip fills, insets included.
        //
        // Modifier chain, verified against the decompiled library: the reader hands us
        // fillMaxSize().windowInsetsPadding(insets) and this is passed through untouched;
        // ImageViewerContinuous appends its own fillMaxSize + pointerInput and gives the
        // result to ViewerSurface. So the gesture node IS the viewport-sized box and the
        // tap offset it reports is viewport-local - the strip's document height never
        // sizes a composable on our side (the long content lives inside the library's
        // renderer, not in a Column we lay out).
        ImageViewerContinuous(
            modifier = modifier
                .onSizeChanged { viewportSize = it }
                .mouseWheelPaging(this),
            state = state,
        )
    }

    init {
        state.backgroundColor = readerBackgroundColor()

        state.onViewport = { readThrough -> enqueueViewport(readThrough) }
    }

    private fun enqueueViewport(readThrough: ImagePage?) {
        if (destroyed) return
        // Library state is read here, on its own frame thread; everything
        // that takes our locks or touches the activity is posted below.
        val page0 = state.getPage(0)
        val atEdge = (page0 is TransitionPage && page0.prevChapter == null) ||
            (readThrough is TransitionPage && readThrough.nextChapter == null)
        val shouldLaunch = synchronized(viewportLock) {
            pendingReadThrough = readThrough
            pendingGeneration = viewportGeneration.get()
            pendingAtEdge = atEdge
            pendingSet = true
            if (viewportJobQueued) {
                false
            } else {
                viewportJobQueued = true
                true
            }
        }
        if (!shouldLaunch) return
        scope.launch {
            // FIJO-255-04 R3: a throw must not leave viewportJobQueued set.
            try {
                while (true) {
                    var item: Triple<ImagePage?, Int, Boolean>? = null
                    synchronized(viewportLock) {
                        if (pendingSet) {
                            item = Triple(pendingReadThrough, pendingGeneration, pendingAtEdge)
                            pendingSet = false
                            pendingReadThrough = null
                        } else {
                            viewportJobQueued = false
                        }
                    }
                    val (latest, generation, atEdge) = item ?: return@launch
                    if (generation == viewportGeneration.get() && !destroyed) {
                        processViewport(latest, generation, atEdge)
                    }
                }
            } finally {
                synchronized(viewportLock) { viewportJobQueued = false }
            }
        }
    }

    private data class ReadThroughResolution(
        val key: Any?,
        val readerPage: ReaderPage?,
        val resolved: Boolean,
    )

    private fun resolveReadThrough(imagePage: ImagePage): ReadThroughResolution {
        // Off the page itself: a transition page is never currentPage (the scroll walk stops
        // before it), so it is the first thing a preload evicts. Unresolved
        // while the previous chapter's pages have not loaded yet; the caller
        // retries on the next frame instead of marking it read.
        if (imagePage is TransitionPage) {
            val readerPage = imagePage.prevChapter?.pages?.lastOrNull()
            return ReadThroughResolution(
                key = listOf("transition", imagePage.prevChapter, imagePage.nextChapter),
                readerPage = readerPage,
                resolved = imagePage.prevChapter == null || readerPage != null,
            )
        }

        // Only an image page needs the lookup - nothing on it names its ReaderPage. Evicted
        // means scrolled well clear of, so there is no progress left to report.
        val viewerPage = viewerPageFor(imagePage) as? ViewerReaderPage
            ?: return ReadThroughResolution(key = null, readerPage = null, resolved = false)
        return ReadThroughResolution(
            key = listOf("reader", viewerPage.page.chapter, viewerPage.page.index),
            readerPage = viewerPage.page,
            resolved = true,
        )
    }

    private fun processViewport(readThrough: ImagePage?, generation: Int, edge: Boolean) {
        var pageChanged = false
        var readerPageToSelect: ReaderPage? = null
        if (readThrough == null) {
            pageChanged = lastReadThroughKey != null
            lastReadThroughKey = null
            lastReadThrough = null
        } else {
            val resolution = resolveReadThrough(readThrough)
            when {
                // Previous chapter not loaded yet: do not mark it read, or
                // its last page would never be reported once it loads.
                !resolution.resolved && readThrough is TransitionPage -> Unit

                // Evicted/dead page: mark the identity so it is not looked
                // up every frame, but it is not a page change.
                resolution.key == null -> lastReadThrough = readThrough

                else -> {
                    pageChanged = resolution.key != lastReadThroughKey
                    lastReadThroughKey = resolution.key
                    lastReadThrough = readThrough
                    if (pageChanged) readerPageToSelect = resolution.readerPage
                }
            }
        }

        // Mark the page read - its bottom has cleared the viewport, which is later than
        // onPageChange's "top arrived" and the reason this mode selects from here: scrolling up to
        // reveal the page above would otherwise walk progress back past pages still on screen.
        if (readerPageToSelect != null && generation == viewportGeneration.get() && !destroyed) {
            activity.onPageSelected(readerPageToSelect)
        }

        val first = wasAtEdge == null
        val edgeChanged = edge != wasAtEdge
        wasAtEdge = edge
        if (generation == viewportGeneration.get() && !destroyed) {
            if (edge) {
                if (edgeChanged) activity.showMenu()
            } else if (!first && (edgeChanged || pageChanged) && !activity.isScrollingThroughPages) {
                activity.hideMenu()
            }
        }

        // The window follows the zoom, but nothing re-ran preload when it
        // grew (zooming out while stationary) and nothing trimmed the
        // cache when it shrank.
        val ahead = preloadAhead
        val behind = preloadBehind
        val size = cacheSize
        val grew = ahead > lastPreloadAhead || behind > lastPreloadBehind
        val shrank = size < lastCacheSize
        lastPreloadAhead = ahead
        lastPreloadBehind = behind
        lastCacheSize = size
        if (generation != viewportGeneration.get() || destroyed) return
        if (grew) currentPage?.let { preloadPages(it) }
        if (shrank) trimCache()
    }

    override fun destroy() {
        viewportGeneration.incrementAndGet()
        synchronized(viewportLock) {
            pendingSet = false
            pendingReadThrough = null
            viewportJobQueued = false
        }
        state.onViewport = null
        lastReadThrough = null
        lastReadThroughKey = null
        wasAtEdge = null
        super.destroy()
    }

    /**
     * What one tap advances the strip. Stock webtoon scrolls 3/4 of the screen height
     * (WebtoonViewer.scrollDistance = heightPixels * 3 / 4), animated when the user keeps page
     * transitions on and instant when they turn them off. The previous half-screen spring made
     * every tap cover less ground than the stock reader, which read as the tap zones not
     * responding to their settings.
     */
    private fun scrollByTapDistance(direction: Int) {
        val distance = state.height * 3f / 4f
        if (settingsViewModel.general.value.usePageTransitions) {
            state.animateScroll(direction * distance)
        } else {
            state.scrollBy(direction * distance)
        }
    }

    override fun moveRight() = scrollByTapDistance(1)

    override fun moveLeft() = scrollByTapDistance(-1)

    override fun moveToPage(page: ReaderPage) {
        // Drop viewport work queued for the page being left, and let the
        // first frame after the jump neither show nor hide the menu.
        viewportGeneration.incrementAndGet()
        wasAtEdge = null
        lastReadThrough = null
        lastReadThroughKey = null
        super.moveToPage(page)
        // Also for a jump to the page already showing, which turns nothing to slide in.
        state.resetScroll()
    }

    override fun animateTurn(direction: Int, fromSpread: ImagePage) {
        state.animateSlideIn(direction)
    }
}
