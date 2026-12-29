package eu.kanade.tachiyomi.ui.reader.viewer.pager.dual

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ColorFilter
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import androidx.core.widget.NestedScrollView
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.ui.reader.model.ChapterTransition
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.model.TextReaderPage
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import eu.kanade.tachiyomi.ui.reader.viewer.ReaderPageErrorView
import eu.kanade.tachiyomi.ui.reader.viewer.ReaderPageImageView
import eu.kanade.tachiyomi.ui.reader.viewer.ReaderProgressIndicator
import eu.kanade.tachiyomi.ui.reader.viewer.ReaderTextPageView
import eu.kanade.tachiyomi.ui.reader.viewer.ReaderTransitionView
import eu.kanade.tachiyomi.ui.reader.viewer.recoverFromImageDecodeFailure
import eu.kanade.tachiyomi.ui.reader.viewer.transitionDownloadState
import eu.kanade.tachiyomi.util.system.dpToPx
import eu.kanade.tachiyomi.widget.ViewPagerAdapter
import fork.core.reader.DualPageLayoutPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import logcat.LogPriority
import okio.Buffer
import tachiyomi.core.common.util.system.ImageUtil
import tachiyomi.core.common.util.system.logcat

/**
 * A11 (traspaso backlog): one screen of the dual-page viewer holding up to two pages side by
 * side, each with its own loading, error and retry state. [page] is the page the reader
 * reports — the first in reading order — so it sits on the reading side: left for L2R,
 * right for R2L. A page riding alone (a wide spread, the odd tail) takes the whole screen.
 * The stock "split wide pages" setting does not apply here: a wide spread IS the point of
 * the pairing, and its halves would defeat it.
 */
@SuppressLint("ViewConstructor")
class DualPageHolder(
    readerThemedContext: Context,
    private val viewer: DualPagePagerViewer,
    private val page: ReaderPage,
    private val secondPage: ReaderPage?,
    isReversed: Boolean,
) : LinearLayout(readerThemedContext), ViewPagerAdapter.PositionableView {

    /**
     * Item that identifies this view. Needed by the adapter to not recreate views.
     */
    override val item: Any
        get() = DualSlot(page, secondPage)

    private val firstHolder: DualPageImageHolder
    private val secondHolder: DualPageImageHolder?

    init {
        orientation = HORIZONTAL
        layoutParams = LayoutParams(MATCH_PARENT, MATCH_PARENT)

        firstHolder = DualPageImageHolder(context, viewer, page)
        secondHolder = secondPage?.let { DualPageImageHolder(context, viewer, it) }
        if (isReversed) {
            secondHolder?.let { addView(it, LayoutParams(0, MATCH_PARENT, 1f)) }
            addView(firstHolder, LayoutParams(0, MATCH_PARENT, 1f))
        } else {
            addView(firstHolder, LayoutParams(0, MATCH_PARENT, 1f))
            secondHolder?.let { addView(it, LayoutParams(0, MATCH_PARENT, 1f)) }
        }
    }

    /**
     * Tells both image holders the screen became active, so the landscape zoom applies to
     * each page that needs it.
     */
    fun onPageSelected(forward: Boolean) {
        firstHolder.onPageSelected(forward)
        secondHolder?.onPageSelected(forward)
    }

    /** The reader's grayscale/inverted colours, for both halves of the screen. */
    fun setPageColorFilter(filter: ColorFilter?) {
        firstHolder.pageColorFilter = filter
        secondHolder?.pageColorFilter = filter
    }
}

/**
 * One half of a dual screen: the page image alone, with the load/error plumbing of the stock
 * [PagerPageHolder] minus the wide-page split (a spread takes the whole screen instead) plus
 * the aspect report the pairing needs.
 */
@SuppressLint("ViewConstructor")
private class DualPageImageHolder(
    readerThemedContext: Context,
    private val viewer: DualPagePagerViewer,
    private val page: ReaderPage,
) : ReaderPageImageView(readerThemedContext) {

    private var progressIndicator: ReaderProgressIndicator? = null

    private var errorLayout: ReaderPageErrorView? = null

    private val scope = MainScope()

    private var loadJob: Job? = null

    init {
        pageColorFilter = viewer.pageColorFilter
        if (page is TextReaderPage) {
            showTextPage(page)
            // The loader still hears about the page (it drives the chapter's rolling
            // loads), but no status is collected: the text is already in memory.
            loadJob = scope.launch(Dispatchers.IO) { page.chapter.pageLoader?.loadPage(page) }
        } else {
            loadJob = scope.launch { loadPageAndProcessStatus() }
        }
    }

    /**
     * Shows a text page's prose in a vertically scrollable text view filling this half
     * of the screen, mirroring the stock pager's text page. A text page reports no
     * image aspect, so the pairing keeps it NORMAL and it pairs like a regular page.
     */
    private fun showTextPage(page: TextReaderPage) {
        // The text needs no download or decode: the page is ready as it stands, which
        // also lets the next-chapter preload (which waits for Ready/Error) proceed.
        page.status = Page.State.Ready
        val textView = ReaderTextPageView(context).apply { bind(page) }
        val scrollView = NestedScrollView(context).apply {
            addView(textView, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        addView(scrollView, LayoutParams(MATCH_PARENT, MATCH_PARENT))
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        loadJob?.cancel()
        loadJob = null
        // FIJO-256-02/D-24: no child of the holder scope survives detach;
        // the scope itself stays reusable for re-attach.
        scope.coroutineContext[kotlinx.coroutines.Job]?.children?.forEach { it.cancel() }
    }

    // D-15: detach killed the load; re-attach restarts it.
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (loadJob == null && page !is TextReaderPage) {
            loadJob = scope.launch { loadPageAndProcessStatus() }
        }
    }

    private fun initProgressIndicator() {
        if (progressIndicator == null) {
            progressIndicator = ReaderProgressIndicator(context)
            addView(progressIndicator)
        }
    }

    /**
     * Loads the page and processes changes to the page's status; returns immediately if the
     * page has no loader, otherwise keeps processing status changes until cancelled.
     */
    private suspend fun loadPageAndProcessStatus() {
        val loader = page.chapter.pageLoader ?: return

        supervisorScope {
            launch(Dispatchers.IO) {
                try {
                    loader.loadPage(page)
                } catch (e: Throwable) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    page.status = Page.State.Error(e)
                }
            }
            page.statusFlow.collectLatest { state ->
                when (state) {
                    Page.State.Queue -> setQueued()
                    Page.State.LoadPage -> setLoading()
                    Page.State.DownloadImage -> {
                        setDownloading()
                        page.progressFlow.collectLatest { value ->
                            progressIndicator?.setProgress(value)
                        }
                    }
                    Page.State.Ready -> setImage()
                    is Page.State.Error -> setError(state.error)
                }
            }
        }
    }

    private fun setQueued() {
        initProgressIndicator()
        progressIndicator?.show()
        removeErrorLayout()
    }

    private fun setLoading() {
        initProgressIndicator()
        progressIndicator?.show()
        removeErrorLayout()
    }

    private fun setDownloading() {
        initProgressIndicator()
        progressIndicator?.show()
        removeErrorLayout()
    }

    private suspend fun setImage() {
        progressIndicator?.setProgress(0)

        val streamFn = page.stream ?: return

        try {
            val buffer = withContext(Dispatchers.IO) { streamFn().use { Buffer().readFrom(it) } }
            // Splitting, merging and sampling the background decode the image, which is CPU work
            val (isAnimated, background) = withContext(Dispatchers.Default) {
                val isAnimated = ImageUtil.isAnimatedAndSupported(buffer)
                // A11: this is the ONLY place the pairing can learn a page's kind — report
                // it before drawing, so the viewer re-joins and a spread or a strip takes
                // the whole screen instead of half of it (the J2K "fullPage" mechanism).
                // Animated pages (GIFs) keep their frames, so they stay NORMAL.
                val kind = if (isAnimated) {
                    DualPageLayoutPolicy.PageKind.NORMAL
                } else if (ImageUtil.isWideImage(buffer)) {
                    DualPageLayoutPolicy.PageKind.WIDE
                } else if (ImageUtil.isTallImage(buffer)) {
                    DualPageLayoutPolicy.PageKind.TALL
                } else {
                    DualPageLayoutPolicy.PageKind.NORMAL
                }
                viewer.onPageAspectKnown(page, kind)
                val background = if (!isAnimated && viewer.general.automaticBackground) {
                    ImageUtil.chooseBackground(context, buffer.peek().inputStream())
                } else {
                    null
                }
                Pair(isAnimated, background)
            }
            withContext(Dispatchers.Main) {
                setImage(
                    buffer,
                    isAnimated,
                    Config(
                        zoomDuration = viewer.general.doubleTapAnimDuration,
                        // D9 (dual unificado): in paged mode the page always fits its half
                        // of the screen — same as the stock pager, the "Método de
                        // ampliación" setting no longer applies here.
                        minimumScaleType = ReaderPreferences.ScaleType.FIT_SCREEN.value,
                        cropBorders = viewer.paged.page.cropBorders,
                        zoomStartPosition = viewer.imageZoomType,
                        landscapeZoom = viewer.paged.page.landscapeZoom,
                    ),
                )
                if (!isAnimated) {
                    pageBackground = background
                }
                removeErrorLayout()
            }
        } catch (e: Throwable) {
            logcat(LogPriority.ERROR, e)
            withContext(Dispatchers.Main) {
                setError(e)
            }
        }
    }

    private fun setError(error: Throwable?) {
        progressIndicator?.hide()
        showErrorLayout(error)
    }

    override fun onImageLoaded() {
        super.onImageLoaded()
        progressIndicator?.hide()
    }

    override fun onImageLoadError(error: Throwable?) {
        super.onImageLoadError(error)
        // Fallo D: discard the cached half-written file and fetch it once instead of showing the error
        if (page.recoverFromImageDecodeFailure(error)) return
        setError(error)
    }

    override fun onScaleChanged(newScale: Float) {
        super.onScaleChanged(newScale)
        viewer.activity.hideMenu()
    }

    private fun showErrorLayout(error: Throwable?) {
        val errorLayout = errorLayout ?: ReaderPageErrorView(context).also {
            addView(it, LayoutParams(MATCH_PARENT, MATCH_PARENT))
            errorLayout = it
        }
        errorLayout.bind(
            page = page,
            error = error,
            sourceId = viewer.activity.viewModel.manga?.source,
            onButtonPressChange = { pressed -> viewer.pager.setGestureDetectorEnabled(!pressed) },
        )
    }

    private fun removeErrorLayout() {
        errorLayout?.let(::removeView)
        errorLayout = null
    }
}

/**
 * The chapter transition of the dual-page viewer: a transition always takes a whole screen.
 * The same view the stock pager shows, wired to the dual viewer.
 */
@SuppressLint("ViewConstructor")
class DualPageTransitionHolder(
    readerThemedContext: Context,
    private val viewer: DualPagePagerViewer,
    val transition: ChapterTransition,
) : LinearLayout(readerThemedContext), ViewPagerAdapter.PositionableView {

    /**
     * Item that identifies this view. Needed by the adapter to not recreate views.
     */
    override val item: Any
        get() = transition

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        val sidePadding = 64.dpToPx
        setPadding(sidePadding, 0, sidePadding, 0)

        val transitionView = ReaderTransitionView(context)
        addView(transitionView)

        transitionView.bind(
            transition = transition,
            downloadState = viewer.downloadManager.transitionDownloadState(
                transition,
                viewer.activity.viewModel.manga,
                viewer.activity.viewModel.source,
            ),
            onRetry = viewer.activity::requestPreloadChapter,
            onButtonPressChange = { pressed -> viewer.pager.setGestureDetectorEnabled(!pressed) },
        )
    }
}
