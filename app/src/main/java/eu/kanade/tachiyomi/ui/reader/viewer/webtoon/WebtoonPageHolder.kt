package eu.kanade.tachiyomi.ui.reader.viewer.webtoon

import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updateMargins
import com.davemorrissey.labs.subscaleview.SubsamplingScaleImageView
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.model.TextReaderPage
import eu.kanade.tachiyomi.ui.reader.viewer.ReaderPageErrorView
import eu.kanade.tachiyomi.ui.reader.viewer.ReaderPageImageView
import eu.kanade.tachiyomi.ui.reader.viewer.ReaderProgressIndicator
import eu.kanade.tachiyomi.ui.reader.viewer.ReaderTextPageView
import eu.kanade.tachiyomi.ui.reader.viewer.processStripImage
import eu.kanade.tachiyomi.ui.reader.viewer.recoverFromImageDecodeFailure
import eu.kanade.tachiyomi.util.system.dpToPx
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
 * Holder of the webtoon reader for a single page of a chapter.
 *
 * @param frame the root view for this holder.
 * @param viewer the webtoon viewer.
 * @constructor creates a new webtoon holder.
 */
class WebtoonPageHolder(
    private val frame: ReaderPageImageView,
    viewer: WebtoonViewer,
) : WebtoonBaseHolder(frame, viewer) {

    /**
     * Loading progress bar to indicate the current progress.
     */
    private val progressIndicator = createProgressIndicator()

    /**
     * Progress bar container. Needed to keep a minimum height size of the holder, otherwise the
     * adapter would create more views to fill the screen, which is not wanted.
     */
    private lateinit var progressContainer: ViewGroup

    /**
     * Error layout to show when the image fails to load.
     */
    private var errorLayout: ReaderPageErrorView? = null

    /**
     * Text view shown instead of the image when the bound page is a [TextReaderPage].
     */
    private var textView: ReaderTextPageView? = null

    /**
     * Getter to retrieve the height of the recycler view.
     */
    private val parentHeight
        get() = viewer.recycler.height

    /**
     * Page of a chapter.
     */
    private var page: ReaderPage? = null

    private val scope = MainScope()

    /**
     * Job for loading the page.
     */
    private var loadJob: Job? = null

    // D-6: bind generation; work from a previous page must not write here.
    private var bindGeneration = 0

    init {
        refreshLayoutParams()

        frame.onImageLoaded = { onImageDecoded() }
        // Fallo D: same recovery as the paged viewers — discard the cached file and fetch once
        frame.onImageLoadError = { error ->
            if (page?.recoverFromImageDecodeFailure(error) != true) {
                setError(error)
            }
        }
        frame.onScaleChanged = { viewer.activity.hideMenu() }
    }

    /**
     * Binds the given [page] with this view holder, subscribing to its state.
     */
    fun bind(page: ReaderPage) {
        bindGeneration++
        this.page = page
        // D-18: never show the previous page's image/error under the new one.
        removeErrorLayout()
        frame.recycle()
        frame.pageColorFilter = viewer.pageColorFilter
        loadJob?.cancel()
        if (page is TextReaderPage) {
            showTextPage(page)
            // The loader still hears about the page (it drives the chapter's rolling
            // loads), but no status is collected: the text is already in memory.
            loadJob = scope.launch(Dispatchers.IO) { page.chapter.pageLoader?.loadPage(page) }
        } else {
            removeTextView()
            loadJob = scope.launch { loadPageAndProcessStatus() }
        }
        refreshLayoutParams()
    }

    /**
     * Shows a text page's prose in the holder's frame. The text view wraps its content,
     * so the strip grows by the text's height and the recycler's own scroll reads it
     * like any other page of the chapter.
     */
    private fun showTextPage(page: TextReaderPage) {
        removeTextView()
        // The text needs no download or decode: the page is ready as it stands, which
        // also lets the next-chapter preload (which waits for Ready/Error) proceed.
        page.status = Page.State.Ready
        progressContainer.isVisible = false
        removeErrorLayout()
        textView = ReaderTextPageView(context).also {
            it.bind(page)
            frame.addView(it, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
    }

    private fun removeTextView() {
        textView?.let { frame.removeView(it) }
        textView = null
    }

    private fun refreshLayoutParams() {
        frame.layoutParams = FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            if (!viewer.isContinuous) {
                bottomMargin = 15.dpToPx
            }

            marginEnd = viewer.recycler.sidePaddingPixels
            marginStart = viewer.recycler.sidePaddingPixels
        }
    }

    /**
     * Called when the view is recycled and added to the view pool.
     */
    override fun recycle() {
        bindGeneration++
        page = null
        loadJob?.cancel()
        loadJob = null

        removeTextView()
        removeErrorLayout()
        frame.recycle()
        progressIndicator.setProgress(0)
        progressContainer.isVisible = true
    }

    /**
     * Loads the page and processes changes to the page's status.
     *
     * Returns immediately if there is no page or the page has no PageLoader.
     * Otherwise, this function does not return. It will continue to process status changes until
     * the Job is cancelled.
     */
    private suspend fun loadPageAndProcessStatus() {
        val page = page ?: return
        val loader = page.chapter.pageLoader ?: return
        val generation = bindGeneration
        supervisorScope {
            launch(Dispatchers.IO) {
                // D-15: a loadPage failure surfaces as page error, not silence.
                try {
                    loader.loadPage(page)
                } catch (e: Throwable) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    if (generation == bindGeneration) page.status = Page.State.Error(e)
                }
            }
            page.statusFlow.collectLatest { state ->
                // FIJO-256-02/D-6: every branch is generation-guarded.
                if (generation != bindGeneration) return@collectLatest
                when (state) {
                    Page.State.Queue -> setQueued()
                    Page.State.LoadPage -> setLoading()
                    Page.State.DownloadImage -> {
                        setDownloading()
                        page.progressFlow.collectLatest { value ->
                            if (generation == bindGeneration) {
                                progressIndicator.setProgress(value)
                            }
                        }
                    }
                    Page.State.Ready -> setImage(page, generation)
                    is Page.State.Error -> setError(state.error)
                }
            }
        }
    }

    /**
     * Called when the page is queued.
     */
    private fun setQueued() {
        progressContainer.isVisible = true
        progressIndicator.show()
        removeErrorLayout()
    }

    /**
     * Called when the page is loading.
     */
    private fun setLoading() {
        progressContainer.isVisible = true
        progressIndicator.show()
        removeErrorLayout()
    }

    /**
     * Called when the page is downloading
     */
    private fun setDownloading() {
        progressContainer.isVisible = true
        progressIndicator.show()
        removeErrorLayout()
    }

    /**
     * Called when the page is ready.
     */
    private suspend fun setImage(boundPage: ReaderPage, generation: Int) {
        if (generation != bindGeneration) return
        progressIndicator.setProgress(0)

        // D-15: Ready without stream re-queues instead of spinning forever.
        val streamFn = boundPage.stream ?: run {
            boundPage.status = Page.State.Queue
            boundPage.chapter.pageLoader?.retryPage(boundPage)
            return
        }

        try {
            val buffer = withContext(Dispatchers.IO) { streamFn().use { Buffer().readFrom(it) } }
            // Splitting and merging decode the image, which is CPU work
            val (source, isAnimated) = withContext(Dispatchers.Default) {
                val source = viewer.simpleLongStrip.page.processStripImage(buffer)
                val isAnimated = ImageUtil.isAnimatedAndSupported(source)
                Pair(source, isAnimated)
            }
            withContext(Dispatchers.Main) {
                if (generation != bindGeneration) return@withContext
                frame.setImage(
                    source,
                    isAnimated,
                    ReaderPageImageView.Config(
                        zoomDuration = viewer.general.doubleTapAnimDuration,
                        minimumScaleType = SubsamplingScaleImageView.SCALE_TYPE_FIT_WIDTH,
                        cropBorders = viewer.longStrip.cropBorders,
                    ),
                )
                removeErrorLayout()
            }
        } catch (e: Throwable) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            logcat(LogPriority.ERROR, e)
            withContext(Dispatchers.Main) {
                if (generation == bindGeneration) setError(e)
            }
        }
    }

    /**
     * Called when the page has an error.
     */
    private fun setError(error: Throwable?) {
        progressContainer.isVisible = false
        initErrorLayout(error)
    }

    /**
     * Called when the image is decoded and going to be displayed.
     */
    private fun onImageDecoded() {
        progressContainer.isVisible = false
        removeErrorLayout()
    }

    /**
     * Creates a new progress bar.
     */
    private fun createProgressIndicator(): ReaderProgressIndicator {
        progressContainer = FrameLayout(context)
        frame.addView(progressContainer, MATCH_PARENT, parentHeight)

        val progress = ReaderProgressIndicator(context).apply {
            updateLayoutParams<FrameLayout.LayoutParams> {
                updateMargins(top = parentHeight / 4)
            }
        }
        progressContainer.addView(progress)
        return progress
    }

    /**
     * Shows the error of the page.
     */
    private fun initErrorLayout(error: Throwable?) {
        val page = page ?: return
        val errorLayout = errorLayout ?: ReaderPageErrorView(context).also {
            frame.addView(it, FrameLayout.LayoutParams(MATCH_PARENT, (parentHeight * 0.8).toInt()))
            errorLayout = it
        }
        errorLayout.bind(page = page, error = error, sourceId = viewer.activity.viewModel.manga?.source)
    }

    /**
     * Removes the decode error layout from the holder, if found.
     */
    private fun removeErrorLayout() {
        errorLayout?.let {
            frame.removeView(it)
            errorLayout = null
        }
    }
}
