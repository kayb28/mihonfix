package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import eu.kanade.presentation.reader.ReaderError
import eu.kanade.presentation.util.formattedMessage
import eu.kanade.tachiyomi.ui.reader.ReaderActivity
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.setting.ReadingMode
import eu.kanade.tachiyomi.ui.reader.viewer.ViewerGesturePolicy
import eu.kanade.tachiyomi.ui.reader.viewer.collectChanges
import eu.kanade.tachiyomi.ui.webview.WebViewActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import mihon.app.di.appGraph
import tachiyomi.presentation.core.components.CombinedCircularProgressIndicator
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/** Pages uploaded behind the scroll position; a screen shows parts of a few pages at once. */
private const val CONTINUOUS_PRELOAD_BEHIND = 2

/** Pages uploaded ahead of the scroll position: deeper than paged, a whole screen of headroom. */
private const val CONTINUOUS_PRELOAD_AHEAD = 5

/** Page texture cap: the window, the visible pages and the chapter gap in between. */
private const val CONTINUOUS_CACHE_SIZE = 1 + CONTINUOUS_PRELOAD_AHEAD + CONTINUOUS_PRELOAD_BEHIND + 2

/**
 * Continuous (webtoon-style) viewer of the EXPERIMENTAL backend (WebGPU migration phase 5:
 * the continuous mode; native GLES backend since the WebGPU-retirement order of 2026-12-08).
 * Extends [AndroidxWebGpuBaseViewer] for the surface lifecycle, the windowed page
 * presentation and the page cache; what it adds is a scrollable vertical document.
 *
 * The three loaded chapters are laid out as one long strip at surface width, pages stacked by
 * their decoded aspect (an assumed one until their texture arrives). One Compose scroll layer
 * owns the drag and fling gestures; the surface beneath it is redrawn per scroll tick with every
 * page intersecting the viewport ([PageDraw] placements), so the GPU draws exactly what a scroll
 * position shows. The page holding the viewport center is the current one: it re-anchors the
 * shared page window and reports to the reader through [ReaderActivity.onPageSelected] like the
 * HQ viewer does. Overlays ride the document: a page still loading shows its spinner at its own
 * position, and a failed one the stock [ReaderError] with its Retry, both scrolling with the
 * strip.
 *
 * The scroll position is a plain float ([scrollPos]), never a composable's measured height: a
 * `verticalScroll` document sized to the strip's full pixel height overflows Compose's
 * constraint limits on long chapters (build 39 crashed measuring a 274869px box with
 * "Can't represent a width of 0 and height of 274869 in Constraints"), so the document exists
 * only as numbers - the gesture layer is viewport-sized and the loading/error overlays are
 * windowed to what the viewport currently shows.
 *
 * Like the stock webtoon tracker ([eu.kanade.tachiyomi.ui.reader.viewer.webtoon.WebtoonPageTracker]),
 * scrolling past the user's hide threshold hides the reader menu while it is up.
 *
 * Fallo A's zoom phase (DOCUMENTO INSTRUCTIVO del 2026-12-06): the strip zooms — pinch about
 * the centroid, double tap fit ↔ 2,5× about the tapped point and two-finger pan, the same
 * gesture manual the paged viewer answers ([ViewerGesturePolicy], capa T4) — off by default
 * behind [eu.kanade.domain.base.BasePreferences.androidxWebGpuContinuousZoom] (the Komikku
 * reader-webtoon option precedent). The zoom is pure numbers too ([ContinuousZoomPolicy]):
 * [scrollPos] stays the document position and each frame redraws the pages through the SAME
 * [PageDraw] placements scaled by the zoom — no composable is ever measured at the magnified
 * height, and the page report evaluates P1/P2 on the transformed viewport. The stored textures
 * are the pages' full native frames (each region-route band is the native pixels of its
 * source rectangle), so a zoomed page samples its own native pixels — no re-decode, and the
 * region route is planned in every mode since CALIDAD TOTAL (2026-12-09).
 */
class AndroidxWebGpuContinuousViewer(
    activity: ReaderActivity,
    private val useGap: Boolean,
    /** P2: the reading mode this strip viewer was built for (WEBTOON / CONTINUOUS_VERTICAL). */
    navigation: ReadingMode,
) : AndroidxWebGpuBaseViewer(activity, navigation) {

    override val preloadBehind: Int get() = CONTINUOUS_PRELOAD_BEHIND

    override val preloadAhead: Int get() = CONTINUOUS_PRELOAD_AHEAD

    override val cacheSize: Int get() = CONTINUOUS_CACHE_SIZE

    /** The user's «Gap» setting in percent (0..100, default 0 since the black-bars fix):
     *  the band the strip leaves between chapters. Enmienda v2 (orden 2026-12-02): the
     *  layout follows this setting - never again a fixed fraction of the surface width. */
    private val gapPercent: Int
        get() = activity.settingsViewModel.webgpuLongStrip.value.page.continuousGap

    /** Document scroll position in surface pixels. The whole strip lives in this float; no
     *  composable is ever measured at the document height, so chapter length cannot overflow
     *  Compose's constraint limits (see the class doc for the build 39 crash). */
    private var scrollPos by mutableFloatStateOf(0f)

    /** Fallo A's zoom phase: the strip's zoom (1 fits); it scales the [PageDraw] placements,
     *  never a measured height. */
    private var zoom by mutableFloatStateOf(1f)

    /** The strip's horizontal pan in surface pixels at [zoom] (0 centers it); a vertical
     *  two-finger pan IS the scroll. */
    private var panX by mutableFloatStateOf(0f)

    /** Whether the zoom gestures are on ([eu.kanade.domain.base.BasePreferences
     *  .androidxWebGpuContinuousZoom], default OFF — the fitted strip stays exactly today's
     *  until the user opts in). */
    private var zoomGestures by mutableStateOf(false)

    // S1 doble piso, CICLO LIVE (reporte de dispositivo del 2026-12-09): the live hi-res
    // layer for the continuous EXPERIMENTAL strip (WEBTOON / CONTINUOUS_VERTICAL — both
    // carry the single-tile guarantee): the floor stays the ALWAYS-VISIBLE safe
    // presentation, and the layer follows the scroll — [drawVisible] snapshots every
    // visible page's placement here, the base viewer decodes the native-resolution
    // region each overlay must cover as the reader moves.

    /** The placements [drawVisible] last composed, for the live layer's region math. */
    @Volatile
    private var lastHiResRequests: List<HiResFloorRequest> = emptyList()

    override fun collectHiResFloorRequests(): List<HiResFloorRequest> = lastHiResRequests

    override fun onHiResFloorsChanged() {
        drawVisible()
    }

    /** The gesture layer, wired to [scrollPos] through [maxScrollPx] clamping. Drag and fling
     *  both funnel into [scrollPos]; every reader reads back the same number. A gesture here
     *  also cancels any pending restore anchor: once the user moves the strip themselves, the
     *  glue no longer owns where the viewport points. */
    private val scrollableState = ScrollableState { delta ->
        anchorPending = null
        // Fallo A's zoom phase: the gesture layer speaks screen pixels, the document moves by
        // the zoom ([ContinuousZoomPolicy.scrollDelta]) — at fit the pipeline is exactly
        // today's, bit for bit.
        val target = (scrollPos + ContinuousZoomPolicy.scrollDelta(delta, zoom))
            .coerceIn(0f, maxScrollPx())
        val consumed = target - scrollPos
        if (consumed != 0f) {
            scrollPos = target
            // S1 doble piso, CICLO LIVE: motion — the refresh re-arms (the overlay
            // stays, drawing its native pixels).
            hiResMotionPulse()
        }
        // The consumed amount goes back in the scrollable's own units, so the fling and the
        // can-scroll checks read true screen pixels at any zoom.
        if (zoom > 1f) consumed * zoom else consumed
    }

    /** The gesture layer's pixel size, for scroll clamping before the surface reports its own. */
    private var viewportSize by mutableStateOf(IntSize.Zero)

    /** Position before the last scroll tick, for the menu auto-hide delta. */
    private var lastScrollForMenu = 0f

    /** Largest scroll position: document height minus viewport. Before either is known, no
     *  clamping - a chapter restore that lands before the first frame must survive. */
    private fun maxScrollPx(): Float {
        val viewport = viewportSize.height.takeIf { it > 0 }?.toFloat()
            ?: imageBackend.surfaceHeightPx.takeIf { it > 0 }?.toFloat()
            ?: totalHeight
        // Fallo A's zoom phase: minus the EFFECTIVE viewport (surface / zoom) — a magnified
        // strip scrolls deeper. At fit the number is exactly today's.
        return ContinuousZoomPolicy.maxScroll(totalHeight, viewport, zoom)
    }

    /**
     * Frame clock for [viewerScope]'s scroll animations: `animateScrollBy` needs a
     * [androidx.compose.runtime.MonotonicFrameClock] in the coroutine context, and this scope
     * runs on the plain Main dispatcher - outside a composition, where AndroidUiDispatcher
     * would supply one. [choreographerFrameClock] is that clock, shared with the renderer's
     * frame loop.
     */
    private val viewerScope = CoroutineScope(SupervisorJob() + Dispatchers.Main + choreographerFrameClock)

    /** Width-over-height of every decoded page; a default until its texture arrives. */
    private val aspects = ConcurrentHashMap<ReaderPage, Float>()

    init {
        // Fallo A's zoom phase: the flag is read once here and live through the collector in
        // [Content] (a toggle mid-read restores the fitted strip without a rebuild).
        zoomGestures = activity.appGraph.basePreferences.androidxWebGpuContinuousZoom.get()
        // Enmienda v2 (orden 2026-12-02): the «Gap» setting is live - a change re-lays the
        // strip out and redraws, mirroring the HQ viewer's settings reconfiguration.
        activity.settingsViewModel.webgpuLongStrip.collectChanges(viewerScope) { old, new ->
            if (old != null && old.page.continuousGap != new.page.continuousGap) {
                relayout()
                drawVisible()
            }
        }
    }

    /** The document: pages in reading order and each one's top offset in surface pixels. */
    @Volatile
    private var layoutPages: List<ReaderPage> = emptyList()

    @Volatile
    private var offsets: List<Float> = emptyList()

    /** Page heights of the last [relayout] (surface px) - the loading anchor's old layout. */
    @Volatile
    private var heights: List<Float> = emptyList()

    @Volatile
    private var totalHeight = 0f

    /** Bumped whenever the layout changes, so the scroll layer's height recomposes. */
    private var layoutVersion by mutableStateOf(0)

    /** The page last reported to the reader; [onPageSelected] fires when it changes. */
    private var lastNotified: ReaderPage? = null

    /**
     * The page the viewport must stay glued to until it has actually landed: a chapter reopen
     * or an external jump. The strip's pixel numbers move under the restore — the layout is
     * built once at 1px-wide pages before the surface reports its width and again as page
     * aspects stream in — so a snap taken up front stranded the reader at the strip's top:
     * reopening a half-read chapter landed on its first page, and the scroll tracking then
     * even reported (and saved) that first page over the real one. [relayout] re-glues the
     * scroll to this page until [onPageScrolled] finds it at the viewport center on a surface
     * with its real width.
     */
    @Volatile
    private var anchorPending: ReaderPage? = null

    @Composable
    override fun Content(modifier: Modifier) {
        val density = LocalDensity.current
        val context = LocalContext.current
        // Reads the version so a relayout recomposes the overlay window.
        val version = layoutVersion
        val flingBehavior = ScrollableDefaults.flingBehavior()
        Box(
            modifier = modifier
                .fillMaxSize()
                .onSizeChanged { viewportSize = it },
        ) {
            SurfaceHost(Modifier.fillMaxSize(), surfaceDescription(current))
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(zoomGestures) {
                        // Fallo A's zoom phase: the pinch layer, OUTERMOST so a pinch's
                        // consumption cancels the scrollable's drag below — two fingers zoom
                        // and pan, one finger stays the scroll's own (see detectStripPinch).
                        if (zoomGestures) detectStripPinch()
                    }
                    .scrollable(
                        state = scrollableState,
                        orientation = Orientation.Vertical,
                        // Compose does not invert touch deltas on its own: the natural flip only
                        // happens with reverseDirection = true, which verticalScroll and
                        // LazyColumn always pass for vertical (ScrollableDefaults.reverseDirection
                        // resolves `true`). Left at its default (false), dragging down advanced
                        // and dragging up went back - inverted against the finger, unlike every
                        // other viewer in the app.
                        reverseDirection = true,
                        flingBehavior = flingBehavior,
                    )
                    .pointerInput(zoomGestures) {
                        val openPageDialog: (Offset) -> Unit = {
                            // Shared long-press gate (ViewerGesturePolicy, capa T4): the
                            // long-tap dialog is opt-in unless the menu is already open — the
                            // same gate as the stock, HQ and paged experimental viewers.
                            if (ViewerGesturePolicy.longPressOpensPageDialog(
                                    activity.viewModel.state.value.menuVisible,
                                    activity.settingsViewModel.general.value.longTapEnabled,
                                )
                            ) {
                                current?.let(activity::onPageLongTap)
                            }
                        }
                        if (zoomGestures) {
                            detectTapGestures(
                                onTap = { offset -> onTap(offset, size) },
                                onDoubleTap = { offset -> onDoubleTap(offset, size) },
                                onLongPress = openPageDialog,
                            )
                        } else {
                            detectTapGestures(
                                onTap = { offset -> onTap(offset, size) },
                                onLongPress = openPageDialog,
                            )
                        }
                    },
            ) {
                // Overlays are windowed to the viewport: only pages intersecting
                // [scrollPos, scrollPos + viewportHeight) compose, each placed at its document
                // offset minus the scroll. Nothing is ever measured at the strip's full height
                // (a long chapter overflowed Compose's constraint limits - build 39 crashed with
                // "Can't represent a width of 0 and height of 274869 in Constraints").
                // Fallo A's zoom phase: the window is the EFFECTIVE viewport and the overlays
                // ride the SAME transform the GPU draws (placed and sized by the zoom, their
                // strip rectangle while panned); at fit the layout is exactly today's.
                val scroll = scrollPos
                val effectiveViewport = ContinuousZoomPolicy.effectiveViewportHeightPx(
                    viewportSize.height.coerceAtLeast(1).toFloat(),
                    zoom,
                )
                val viewportBottom = scroll + effectiveViewport
                val zoomed = zoom > 1f
                val surfaceWidthPx = viewportSize.width.coerceAtLeast(1).toFloat()
                val stripLeftPx = surfaceWidthPx / 2f + panX - stripPageWidthPx() * zoom / 2f
                val overlayLeftPx = stripLeftPx.coerceIn(0f, surfaceWidthPx)
                val overlayRightPx = (stripLeftPx + stripPageWidthPx() * zoom).coerceIn(0f, surfaceWidthPx)
                fun overlayBox(topDp: Dp, heightDp: Dp): Modifier = if (zoomed) {
                    Modifier
                        .absoluteOffset(
                            x = with(density) { overlayLeftPx.toInt().toDp() },
                            y = topDp,
                        )
                        .width(
                            with(density) {
                                (overlayRightPx - overlayLeftPx).toInt().coerceAtLeast(1).toDp()
                            },
                        )
                        .height(heightDp)
                } else {
                    Modifier
                        .absoluteOffset(y = topDp)
                        .fillMaxWidth()
                        .height(heightDp)
                }
                layoutPages.forEachIndexed { index, page ->
                    val state = presentation[page] ?: return@forEachIndexed
                    if (state is PagePresentation.Drawn) return@forEachIndexed
                    val pageTop = offsets[index]
                    val pageHeight = pageHeightPx(index)
                    if (pageTop + pageHeight <= scroll || pageTop >= viewportBottom) {
                        return@forEachIndexed
                    }
                    val heightDp = with(density) {
                        // S1 ciclo 3: only the MEASURED overlay clamps (Compose's Constraints
                        // cannot represent ~262143px+; build 39 crashed at 274869) — the GPU
                        // document and the scroll math keep the page's true height; the zoom
                        // magnifies the measured height and the clamp still guards it.
                        ContinuousPageHeightPolicy.overlayHeightPx(pageHeight * zoom).toInt()
                            .coerceAtLeast(1)
                            .toDp()
                    }
                    val topDp = with(density) { ((pageTop - scroll) * zoom).toInt().toDp() }
                    when (state) {
                        is PagePresentation.Failed -> Box(
                            modifier = overlayBox(topDp, heightDp),
                        ) {
                            ReaderError(
                                message = with(context) { state.error.formattedMessage },
                                onRetry = { retryPageLoad(page) },
                                onOpenInWebView = page.imageUrl
                                    ?.takeIf { it.startsWith("http", ignoreCase = true) }
                                    ?.let { url ->
                                        {
                                            context.startActivity(
                                                WebViewActivity.newIntent(
                                                    context,
                                                    url,
                                                    activity.viewModel.manga?.source,
                                                ),
                                            )
                                        }
                                    },
                                modifier = Modifier.fillMaxSize(),
                            )
                        }

                        is PagePresentation.Loading, PagePresentation.Uploading -> Box(
                            modifier = overlayBox(topDp, heightDp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CombinedCircularProgressIndicator(
                                progress = {
                                    if (state is PagePresentation.Loading) {
                                        state.progress.coerceAtLeast(0) / 100f
                                    } else {
                                        0f
                                    }
                                },
                            )
                        }

                        PagePresentation.Drawn -> {}
                    }
                }
            }
        }
        LaunchedEffect(Unit) {
            snapshotFlow { scrollPos }.collect { onPageScrolled() }
        }
        LaunchedEffect(Unit) {
            // Fallo A's zoom phase: the preference is live — turning it off mid-read restores
            // the fitted strip bit for bit (rollback without a new build).
            activity.appGraph.basePreferences.androidxWebGpuContinuousZoom.changes()
                .collect { enabled ->
                    zoomGestures = enabled
                    if (!enabled && (zoom != 1f || panX != 0f)) {
                        resetZoom()
                        drawVisible()
                    }
                }
        }
        LaunchedEffect(Unit) {
            // The strip's shapes depend on the side padding and the strip scale: relayout, keep
            // the current page anchored and redraw when either changes mid-read.
            val prefs = activity.appGraph.readerPreferences
            launch {
                prefs.webtoonSidePadding.changes().collect {
                    cachedSidePaddingPct = it
                    relayout()
                    reanchorCurrent()
                    drawVisible()
                }
            }
            launch {
                prefs.continuousMinWidth.changes().collect {
                    cachedMinWidthPct = it
                    relayout()
                    reanchorCurrent()
                    drawVisible()
                }
            }
        }
        ReaderColorFilterEffect { drawVisible() }
    }

    override fun moveForward() = shiftPage(1)

    override fun moveBackward() = shiftPage(-1)

    override fun onCurrentChanged() {
        // An external jump (chapter reopen, moveToPage): glue the viewport to this page until
        // the restore lands. A new landing starts fitted, like the paged viewer's own reset.
        anchorPending = current
        resetZoom()
        relayout()
        val page = current ?: return
        val index = layoutPages.indexOfFirst { it === page }
        if (index >= 0) {
            lastNotified = page
            // External jumps (moveToPage, chapter re-sets) never pass through onPageScrolled
            // at the target page — lastNotified suppresses it there — so report here or the
            // reader would never see them (progress saving, chapter tracking).
            activity.onPageSelected(page)
            maybePreloadNextChapter(page)
            viewerScope.launch {
                snapScrollTo(offsets.getOrNull(index)?.coerceAtLeast(0f) ?: return@launch)
            }
        }
    }

    override fun onChaptersChanged() {
        // S1 doble piso: a chapter swap rebuilds the strip — motion for the floor.
        hiResMotionPulse()
        // A chapter swap rebuilds the strip with a different prefix: crossing forward drops the
        // old prev chapter from the top (crossing back adds one), so every offset below it moves
        // while scrollPos stays put — the viewport lands deep into the next chapter and clamps
        // at the end of the document, which is the next chapter's last page ("crossing a
        // chapter throws me straight to its last page"). Glue the viewport to the same content
        // point instead: shift the scroll by however much the current page's own offset moved.
        // The loader returns early for already-loaded chapters, so ReaderPage instances (and
        // their aspects) survive the swap and identity anchoring is stable.
        val page = current
        val oldOffset = offsetOf(page)
        relayout()
        val newOffset = offsetOf(page)
        if (oldOffset != null && newOffset != null && oldOffset != newOffset) {
            scrollPos = (scrollPos + (newOffset - oldOffset)).coerceIn(0f, maxScrollPx())
        }
    }

    /** Top offset of [page] in the current layout, or null when it is not laid out. */
    private fun offsetOf(page: ReaderPage?): Float? {
        if (page == null) return null
        val index = layoutPages.indexOfFirst { it === page }
        return if (index >= 0) offsets.getOrNull(index) else null
    }

    override fun onWindowChanged() {
        // The page window just changed and the surface may have reported a size since the last
        // layout: rebuild the strip's numbers (re-gluing any pending restore anchor) and redraw.
        relayout()
        drawVisible()
    }

    override fun onPageStored(page: ReaderPage) {
        val aspect = synchronized(gpuImages) { gpuImages[page] }
            ?.let { image -> image.width.toFloat() / image.height }
            ?: return
        aspects[page] = aspect
        // S1 ciclo 3: the observatory records the continuous placement's own numbers — the
        // aspect the layout uses and the height it lays the page out at (fit-width for any
        // aspect since this ciclo; the 0.05 floor is gone).
        S1Diag.record {
            "p${page.number} continuo aspect=$aspect " +
                "surface=${imageBackend.surfaceWidthPx}x${imageBackend.surfaceHeightPx} " +
                "pageHeight=${ContinuousPageHeightPolicy.pageHeightPx(stripPageWidthPx(), aspect)}"
        }
        // The strip's shapes changed: re-measure and redraw on the main thread.
        viewerScope.launch {
            relayout()
            drawVisible()
            // S1 doble piso, CICLO LIVE: a freshly stored page is a refresh trigger too —
            // a giant's live layer must apply at chapter open, before the first scroll.
            hiResMotionPulse()
        }
    }

    override fun onDestroyed() {
        viewerScope.cancel()
        anchorPending = null
    }

    /** Advances the document by one page: [delta] of 1 goes down, -1 up. A page step starts
     *  fitted, like the paged viewer's own page turns. */
    private fun shiftPage(delta: Int) {
        val page = current ?: return
        val index = layoutPages.indexOfFirst { it === page }.takeIf { it >= 0 } ?: return
        val target = (index + delta).coerceIn(layoutPages.indices)
        if (target == index) return
        resetZoom()
        viewerScope.launch {
            val targetOffset = offsets.getOrNull(target)?.coerceAtLeast(0f) ?: return@launch
            // The scrollable speaks screen pixels: at a zoom the same document distance is
            // magnified on screen, so the animation asks for the doc delta times the zoom.
            scrollableState.animateScrollBy(
                (targetOffset - scrollPos) * zoom,
                tween(durationMillis = 200),
            )
        }
    }

    /** Jumps the document to [target]: a direct write, not through [scrollableState] — a
     *  restore snap is not a gesture (the gesture layer is where a pending restore anchor
     *  yields to the user), and the clamping is the same [maxScrollPx] the lambda applies. */
    private fun snapScrollTo(target: Float) {
        scrollPos = target.coerceIn(0f, maxScrollPx())
    }

    /**
     * Delegates taps to the reader at a normalized position so the configured navigation
     * overlay decides: the center zone opens the menu (default [Action.MENU]), the edges
     * advance or go back per the chosen layout. Matches the stock viewers' tap hookups
     * (PagerViewer's `pager.tapListener`, WebtoonViewer's `recycler.tapListener`), which
     * all funnel into [ReaderActivity.onViewerTap]; a tap with no navigation overlay
     * configured also falls back to [Action.MENU]. The previous in-viewer top/bottom-half
     * decision meant the WebGPU continuous reader could never surface the app bars, the
     * settings dialog or the chapter navigator.
     */
    private fun onTap(offset: Offset, container: IntSize) {
        val pos = Offset(
            offset.x / container.width.coerceAtLeast(1),
            offset.y / container.height.coerceAtLeast(1),
        )
        activity.onViewerTap(pos)
    }

    /**
     * Fallo A's zoom phase (DOCUMENTO INSTRUCTIVO del 2026-12-06, §4 Método B): the strip's
     * pinch layer. TWO fingers zoom about their centroid and pan both axes; ONE finger stays
     * the scrollable's own (scroll and fling, unaltered — the diagonal swipe after a zoom is a
     * plain scroll, the Tachimanga lesson); the finger that stays after a pinch keeps panning
     * the zoomed strip until it lifts. Below two pointers this consumes NOTHING, so the fitted
     * strip's gestures are exactly today's; once pinching, every change is consumed so the
     * scrollable cancels its drag — the strip never scrolls and zooms at once.
     */
    private suspend fun PointerInputScope.detectStripPinch() {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            var pinching = false
            var lastSpan = 0f
            var lastCentroid = Offset.Zero
            while (true) {
                val event = awaitPointerEvent()
                val pressed = event.changes.filter { it.pressed }
                if (pressed.isEmpty()) break
                if (pressed.size < 2 && !pinching) continue
                if (pressed.size >= 2) {
                    val centroid = Offset(
                        pressed.map { it.position.x }.sum() / pressed.size,
                        pressed.map { it.position.y }.sum() / pressed.size,
                    )
                    val span = pressed.map { (it.position - centroid).getDistance() }.sum() /
                        pressed.size
                    if (pinching && lastSpan > 0f) {
                        onStripPinch(centroid, span / lastSpan, centroid - lastCentroid)
                    }
                    pinching = true
                    lastSpan = span
                    lastCentroid = centroid
                } else if (pinching) {
                    // One finger left over from a pinch: it keeps panning the zoomed strip.
                    val centroid = pressed.first().position
                    onStripPinch(centroid, 1f, centroid - lastCentroid)
                    lastCentroid = centroid
                }
                // Claim the gesture while pinching: consumed changes cancel the scrollable's
                // drag, so the strip never scrolls AND zooms at once.
                event.changes.forEach { it.consume() }
            }
        }
    }

    /** Applies a pinch/pan through [ContinuousZoomPolicy] and reports the transformed window. */
    private fun onStripPinch(centroid: Offset, zoomRatio: Float, pan: Offset) {
        if (layoutPages.isEmpty()) return
        // S1 doble piso: motion — zoomed states keep the floor-only presentation.
        hiResMotionPulse()
        val next = ContinuousZoomPolicy.applyPinch(
            zoom = zoom,
            panX = panX,
            scrollPos = scrollPos,
            centroidX = centroid.x,
            centroidY = centroid.y,
            zoomRatio = zoomRatio,
            panDeltaX = pan.x,
            panDeltaY = pan.y,
            surfaceWidthPx = viewportSize.width.coerceAtLeast(1).toFloat(),
            surfaceHeightPx = viewportSize.height.coerceAtLeast(1).toFloat(),
            stripWidthPx = stripPageWidthPx(),
            totalHeight = totalHeight,
        )
        zoom = next.zoom
        panX = next.panX
        scrollPos = next.scrollPos
        S1Diag.record {
            "zoom=${next.zoom} panX=${next.panX.toInt()} scroll=${next.scrollPos.toInt()} " +
                "mode=${RegionDecodePolicy.modeLabel(navigation)}"
        }
        reportAfterTransform()
    }

    /** Toggles fit ↔ 2,5× about the tapped point — the paged viewer's own semantics (capa T4). */
    private fun onDoubleTap(offset: Offset, container: IntSize) {
        if (layoutPages.isEmpty()) return
        // S1 doble piso, CICLO LIVE: motion — the refresh re-arms (the overlay stays,
        // drawing its native pixels).
        hiResMotionPulse()
        val next = ContinuousZoomPolicy.applyDoubleTap(
            zoom = zoom,
            panX = panX,
            scrollPos = scrollPos,
            tapX = offset.x,
            tapY = offset.y,
            surfaceWidthPx = container.width.coerceAtLeast(1).toFloat(),
            surfaceHeightPx = container.height.coerceAtLeast(1).toFloat(),
            stripWidthPx = stripPageWidthPx(),
            totalHeight = totalHeight,
        )
        zoom = next.zoom
        panX = next.panX
        scrollPos = next.scrollPos
        S1Diag.record { "double-tap zoom=${next.zoom} scroll=${next.scrollPos.toInt()}" }
        reportAfterTransform()
    }

    /**
     * The transformed window changed (pinch, pan or double tap): re-derive what the reader
     * reports — the effective viewport moved even when [scrollPos] did not — and redraw. The
     * menu's scroll-delta hide stays scroll-only, exactly as before.
     */
    private fun reportAfterTransform() {
        if (anchorPending != null) {
            drawVisible()
            return
        }
        val page = pageAtCenter()
        if (page != null && current !== page) {
            current = page
            updatePageWindow()
        }
        val reported = reportedPage()
        if (reported != null && lastNotified !== reported) {
            lastNotified = reported
            activity.onPageSelected(reported)
            maybePreloadNextChapter(reported)
        }
        drawVisible()
    }

    /** Back to fit: zoom 1, no pan — the caller redraws (a new landing starts fitted). */
    private fun resetZoom() {
        // S1 doble piso: an external jump lands fitted — motion for the floor's purposes.
        hiResMotionPulse()
        zoom = 1f
        panX = 0f
    }

    /** Rebuilds the document from the loaded chapters and their known page shapes. */
    private fun relayout() {
        val chapters = this.loadedChapters ?: return
        val width = imageBackend.surfaceWidthPx.coerceAtLeast(1)
        val pageWidth = stripPageWidthPx()
        val pages = buildList {
            chapters.prevChapter?.let { addAll(it.pages.orEmpty()) }
            addAll(chapters.currChapter.pages.orEmpty())
            chapters.nextChapter?.let { addAll(it.pages.orEmpty()) }
        }
        val gap = ContinuousGapPolicy.chapterGapPx(
            useGap = useGap,
            gapPercent = gapPercent,
            surfaceWidthPx = width,
        )
        var y = 0f
        var lastChapter: ReaderChapter? = null
        val newOffsets = ArrayList<Float>(pages.size)
        val newHeights = ArrayList<Float>(pages.size)
        pages.forEach { page ->
            if (lastChapter != null && page.chapter !== lastChapter) y += gap
            newOffsets.add(y)
            // S1 ciclo 3: the height is the pure policy's — fit-width for ANY aspect (the
            // 0.05 aspect floor that capped the document at 20x the strip width is gone;
            // it squashed every page taller than 20x its width below width-fit scale).
            val pageHeight = ContinuousPageHeightPolicy.pageHeightPx(
                pageWidth,
                aspects[page] ?: ContinuousPageHeightPolicy.DEFAULT_PAGE_ASPECT,
            )
            newHeights.add(pageHeight)
            y += pageHeight
            lastChapter = page.chapter
        }
        // R2b FIX A (orden 2026-12-02): the layout this caller rendered last, so the loading
        // anchor can measure where the viewport's center was before this growth.
        val oldOffsets = offsets
        val oldHeights = heights
        layoutPages = pages
        offsets = newOffsets
        heights = newHeights
        totalHeight = y
        layoutVersion++
        // Keep the viewport glued to a pending restore target: each relayout moves the strip
        // under a scroll position derived from older numbers (1px pages before the first
        // frame, aspect estimates before textures arrive), so re-derive it from the target's
        // current offset until the anchor lands and [onPageScrolled] clears it.
        val pending = anchorPending
        if (pending != null) {
            val pendingIndex = pages.indexOfFirst { it === pending }
            if (pendingIndex >= 0) {
                scrollPos = newOffsets[pendingIndex].coerceIn(0f, maxScrollPx())
            } else {
                anchorPending = null
            }
        } else if (pages.isNotEmpty()) {
            // R2b FIX A: the restore anchor only covers the ENTRY. After the first swipe
            // cancels it (ScrollableState) or the policy releases it once the anchor page's
            // own aspect arrived, the pages ABOVE can still be placeholder-shaped: every
            // later onPageStored grew the strip under an orphan scrollPos and the viewport
            // fell to the early pages on the first swipe after an app re-entry. While
            // anything is still placeholder-shaped, every relayout holds the page under the
            // viewport's CENTER with its intra-page fraction; fully loaded, the scroll
            // stays free (bit-for-bit with the pre-existing behavior).
            ContinuousLoadingAnchorPolicy.reanchorScroll(
                oldOffsets = oldOffsets,
                oldHeights = oldHeights,
                newOffsets = newOffsets,
                newHeights = newHeights,
                scrollPos = scrollPos,
                viewportHeight = (
                    viewportSize.height.takeIf { it > 0 }
                        ?: imageBackend.surfaceHeightPx
                    ).coerceAtLeast(0).toFloat(),
                placeholdersPending = pages.any { aspects[it] == null },
            )?.let { scrollPos = it.coerceIn(0f, maxScrollPx()) }
        }
    }

    /** Keeps the current page anchored after a relayout that changed the strip's shapes. */
    private fun reanchorCurrent() {
        val page = current ?: return
        val index = layoutPages.indexOfFirst { it === page }
        if (index >= 0) {
            viewerScope.launch {
                snapScrollTo(offsets.getOrNull(index)?.coerceAtLeast(0f) ?: return@launch)
            }
        }
    }

    /**
     * Tracks the scroll: re-anchors the page window on the center page and reports to the reader
     * the deepest page on screen (stock webtoon semantics — see [reportedPage]) plus the
     * end-of-chapter preload check that goes with it.
     */
    private fun onPageScrolled() {
        val page = pageAtCenter() ?: return
        // The restore anchor is done once its page sits at the viewport center on a
        // surface with its real width AND the anchor page's real aspect arrived (R2,
        // orden 2026-12-02): before the first frame the layout's numbers are placeholder
        // sized (1px pages), so a center match there says nothing about the landing
        // spot - and a real width alone says nothing about the page's SHAPE: a
        // fit-width strip's real offsets are tens of times the 0.7-placeholder ones, so
        // releasing early let every later relayout grow the strip under a stale scroll
        // and the viewport fell to an early page, which the report policy then saved.
        // [ContinuousRestorePolicy] holds the glue until the anchor's texture lands.
        if (page === anchorPending && ContinuousRestorePolicy.shouldReleaseAnchor(
                anchorOnScreen = true,
                surfaceWidthPx = imageBackend.surfaceWidthPx,
                anchorAspectKnown = aspects[page] != null,
            )
        ) {
            anchorPending = null
        }
        // While a restore anchor is pending the scroll numbers are transitional: the page the
        // tracking derives here is not where the reader will land (the layouts it reads predate
        // the real surface width and the real aspects), so neither follow it nor report it —
        // the anchor page onCurrentChanged reported is the truth until the glue lands.
        val restoring = anchorPending != null
        if (!restoring && current !== page) {
            current = page
            updatePageWindow()
        }
        if (!restoring) {
            val reported = reportedPage()
            if (reported != null && lastNotified !== reported) {
                lastNotified = reported
                activity.onPageSelected(reported)
                maybePreloadNextChapter(reported)
            }
        }
        drawVisible()
        hideMenuOnScroll()
    }

    /**
     * The deepest page intersecting the viewport — the page stock webtoon reports as active
     * (WebtoonLayoutManager.findLastEndVisibleItemPosition, the last item whose end side is on
     * screen). Reporting this instead of the center page is what makes a chapter count as read
     * the moment its final page reaches the bottom of the screen, like stock: the center only
     * lands on the last page at the very bottom of the scroll, and for shorter last pages it
     * never does, so finished chapters stayed unread while progress saved fine. [current] stays
     * center-based — it anchors the page window and the page-step taps.
     */
    private fun reportedPage(): ReaderPage? {
        if (layoutPages.isEmpty()) return null
        // End-visible rule from the shared policy (device fix R1): the deepest page whose END
        // is on screen, so a restore reports exactly the restored page instead of the next
        // one peeking below the viewport (the drift +1 the device round showed).
        val layout = ContinuousPageReportPolicy.Layout(
            offsets = offsets,
            heights = List(layoutPages.size) { pageHeightPx(it) },
        )
        // Fallo A's zoom phase: P1/P2 evaluate on the TRANSFORMED viewport (surface / zoom).
        val index = ContinuousPageReportPolicy.reportedPageIndex(
            layout = layout,
            scrollPos = scrollPos,
            viewportHeight = ContinuousZoomPolicy.effectiveViewportHeightPx(
                imageBackend.surfaceHeightPx.coerceAtLeast(1).toFloat(),
                zoom,
            ),
        )
        if (index !in layoutPages.indices) return null
        return layoutPages[index]
    }

    /**
     * The stock webtoon viewer hides the menu once a scroll goes past the user's hide
     * threshold (WebtoonPageTracker.onScrolledBy); without the same hook here the menu
     * stayed up forever while scrolling, and reading on after opening it needed a second
     * tap. Mirrors that behavior: only while the menu is up, only past the threshold.
     */
    private fun hideMenuOnScroll() {
        val dy = scrollPos - lastScrollForMenu
        lastScrollForMenu = scrollPos
        val hideThreshold = activity.appGraph.readerPreferences.readerHideThreshold.get().threshold
        if (abs(dy) > hideThreshold && activity.viewModel.state.value.menuVisible) {
            activity.hideMenu()
        }
    }

    /** The page holding the viewport center: the one the reader is on. */
    private fun pageAtCenter(): ReaderPage? {
        if (layoutPages.isEmpty()) return null
        // Fallo A's zoom phase: the center of the EFFECTIVE viewport (surface / zoom).
        val center = scrollPos + ContinuousZoomPolicy.effectiveViewportHeightPx(
            imageBackend.surfaceHeightPx.toFloat(),
            zoom,
        ) / 2f
        var lo = 0
        var hi = layoutPages.lastIndex
        var index = 0
        while (lo <= hi) {
            val mid = (lo + hi) / 2
            if (offsets[mid] <= center) {
                index = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return layoutPages[index]
    }

    /** Draws every page intersecting the viewport, placed at its document position. */
    private fun drawVisible() {
        // The shader applies the reader's grayscale/inverted settings; push them per draw so a
        // settings change mid-read is honored by the very next frame.
        applyColorFilter()
        if (layoutPages.isEmpty()) {
            lastHiResRequests = emptyList()
            imageBackend.setPages(emptyList())
            imageBackend.requestRender()
            return
        }
        val width = imageBackend.surfaceWidthPx.coerceAtLeast(1)
        val pageWidth = stripPageWidthPx()
        val viewport = imageBackend.surfaceHeightPx.coerceAtLeast(1)
        // Fallo A's zoom phase: the visible window is the EFFECTIVE viewport (surface / zoom)
        // — fewer pages compose at a zoom, never more.
        val effectiveViewport = ContinuousZoomPolicy.effectiveViewportHeightPx(viewport.toFloat(), zoom)
        val scroll = scrollPos.coerceAtLeast(0f)
        val top = scroll
        val bottom = scroll + effectiveViewport
        val draws = ArrayList<GlesSurfaceRenderer.PageDraw>()
        val requests = ArrayList<HiResFloorRequest>()
        for (index in layoutPages.indices) {
            val pageTop = offsets[index]
            val pageHeight = pageHeightPx(index, pageWidth)
            if (pageTop + pageHeight <= top) continue
            if (pageTop >= bottom) break
            val image = synchronized(gpuImages) { gpuImages[layoutPages[index]] } ?: continue
            // Pages draw centered at the padded strip width (stripPageWidthPx); the page center
            // sits at its document position minus the scroll, magnified by the zoom and panned
            // by panX — the SAME quad math at fit (zoom 1, panX 0), bit for bit.
            val scaleX = pageWidth * zoom / width
            val scaleY = pageHeight * zoom / viewport
            val offsetY = (viewport / 2f - (pageTop + pageHeight / 2f - scroll) * zoom) /
                viewport * 2f
            draws.add(GlesSurfaceRenderer.PageDraw(image, scaleX, scaleY, 2f * panX / width, offsetY))
            // S1 doble piso, CICLO LIVE: snapshot the placement for the live layer's math.
            requests.add(HiResFloorRequest(layoutPages[index], scaleX, scaleY, 2f * panX / width, offsetY))
            // S1 doble piso: the floor's overlay draws AFTER its page (painter's order) with
            // the SAME transform — it lands exactly over its source rectangle; the safe floor
            // always stays underneath.
            hiResOverlayFor(layoutPages[index])?.let {
                draws.add(GlesSurfaceRenderer.PageDraw(it, scaleX, scaleY, 2f * panX / width, offsetY))
            }
        }
        lastHiResRequests = requests
        imageBackend.setPages(draws)
        imageBackend.requestRender()
    }

    private fun pageHeightPx(index: Int, width: Float = stripPageWidthPx()): Float {
        // S1 ciclo 3: the same pure policy the layout uses — fit-width for ANY aspect.
        return ContinuousPageHeightPolicy.pageHeightPx(
            width,
            aspects[layoutPages[index]] ?: ContinuousPageHeightPolicy.DEFAULT_PAGE_ASPECT,
        )
    }

    /** Webtoon side padding preference (percent), cached - [stripPageWidthPx] runs per page per scroll tick. */
    private var cachedSidePaddingPct = Int.MIN_VALUE

    /** Strip scale preference (percent), cached with [cachedSidePaddingPct]. */
    private var cachedMinWidthPct = Int.MIN_VALUE

    /**
     * The width pages are drawn at: the surface width shrunk by the stock webtoon side-padding
     * preference on each side ([eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
     * .webtoonSidePadding], 0-25 per side), times the strip scale the HQ continuous viewer
     * applies as homeScale ([ReaderPreferences.continuousMinWidth], 1-100%; 100 by default, so
     * the stock-parity behavior fills the width exactly). The stock viewer applies the padding
     * value as per-page horizontal margins (WebtoonRecyclerView's sidePadding is one margin per
     * side), so a 25% setting leaves half the width for the strip, centered. Layout heights and
     * draw placements both read this, so they always agree. The two preferences are cached:
     * this runs for every page on every scroll tick, and the pref collectors below refresh the
     * cache when either moves.
     */
    private fun stripPageWidthPx(): Float {
        val width = imageBackend.surfaceWidthPx.coerceAtLeast(1)
        if (cachedSidePaddingPct == Int.MIN_VALUE || cachedMinWidthPct == Int.MIN_VALUE) {
            val prefs = activity.appGraph.readerPreferences
            cachedSidePaddingPct = prefs.webtoonSidePadding.get()
            cachedMinWidthPct = prefs.continuousMinWidth.get()
        }
        val paddingFraction = cachedSidePaddingPct / 100f
        val stripScale = cachedMinWidthPct / 100f
        return width * (1f - 2f * paddingFraction).coerceIn(0.1f, 1f) * stripScale.coerceIn(0.05f, 1f)
    }
}
