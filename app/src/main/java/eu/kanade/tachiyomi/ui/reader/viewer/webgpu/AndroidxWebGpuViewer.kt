package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import eu.kanade.presentation.reader.ReaderError
import eu.kanade.presentation.util.formattedMessage
import eu.kanade.tachiyomi.ui.reader.ReaderActivity
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.model.ViewerChapters
import eu.kanade.tachiyomi.ui.reader.setting.ReadingMode
import eu.kanade.tachiyomi.ui.reader.viewer.ViewerGesturePolicy
import eu.kanade.tachiyomi.ui.webview.WebViewActivity
import fork.core.reader.DualPageLayoutPolicy
import fork.core.reader.DualPageSpreadPlacement
import fork.core.reader.LongStripFitPolicy
import kotlinx.coroutines.launch
import mihon.app.di.appGraph
import tachiyomi.presentation.core.components.CombinedCircularProgressIndicator

// Zoom caps and gestures come from the shared gesture policy so every viewer answers
// identically (T4: one gesture manual for all viewers).
private const val DOUBLE_TAP_ZOOM = ViewerGesturePolicy.DOUBLE_TAP_ZOOM

// T-X3: the page-turn-at-edge tolerance in surface px (the old ±1f fudge, now named).
private const val PAGE_TURN_EDGE_TOLERANCE_PX = 1f

/**
 * Paged viewer of the EXPERIMENTAL backend (WebGPU migration phase 7: pinch zoom and pan;
 * native GLES backend since the WebGPU-retirement order of 2026-12-08). Extends
 * [AndroidxWebGpuBaseViewer] for the surface lifecycle, the windowed page presentation and the
 * page cache; what it adds is drawing the current page full-screen and the paged interactions.
 *
 * Selected by the unified viewer preference
 * [eu.kanade.domain.base.BasePreferences.webGpuViewerMode] set to EXPERIMENTAL
 * ([eu.kanade.tachiyomi.ui.reader.setting.ReadingMode] builds this viewer in that mode; STOCK
 * and HQ keep the stock and ca.mpreg HQ viewers). When the GLES runtime cannot
 * draw on the device, the reader degrades to the HQ viewer for the rest of the session.
 *
 * The drawn page is a plain tap-and-zoom surface: taps are forwarded to
 * [ReaderActivity.onViewerTap] at a normalized position so the configured navigation
 * overlay decides (center opens the menu, edges advance or go back per layout — L, kindle,
 * right-to-left, vertical), a pinch zooms about its centroid, a one-finger drag pans a
 * zoomed page, a double tap toggles between fit and [DOUBLE_TAP_ZOOM] about the tapped
 * point, and a long press opens the stock page dialog. Every page starts fitted;
 * zoom and pan never show empty margins around a zoomed page
 * ([GlesSurfaceRenderer.setTransform] clamps per frame). While the current page
 * is not on the surface yet, the overlay shows its loader progress or, on failure, the stock
 * [ReaderError] whose Retry routes by the page's loader state.
 *
 * If this viewer cannot draw — the GLES probe fails, or the surface bring-up throws —
 * the shared base hands the reader back through [ReaderActivity.requestAndroidxWebGpuFallback],
 * which rebuilds the reader on the HQ (or, as a last resort, stock) viewer for the rest of the
 * session, instead of stranding the user on a black surface.
 */
class AndroidxWebGpuViewer(
    activity: ReaderActivity,
    /** P2: the reading mode this pager was built for (LEFT_TO_RIGHT / RIGHT_TO_LEFT / VERTICAL). */
    navigation: ReadingMode,
) : AndroidxWebGpuBaseViewer(activity, navigation) {

    /** Gesture state, main thread only: page zoom (1 fits) and pan in surface pixels. */
    private var zoom = 1f
    private var panX = 0f
    private var panY = 0f

    // Dual unificado (paso 5): the paged EXPERIMENTAL viewer pairs pages like stock —
    // slots from the shared policy, per chapter, from the kinds the base viewer knows
    // ([pageKind]). The current page is always a slot's leader; navigation steps by
    // slots; the spread draws as two PageDraws on the placed path, with the live
    // hi-res layer on the leader's half only (D5).

    /** Whether this paged viewer pairs pages: the unified mode on this viewport — never vertical (D6). */
    private fun isDualMode(): Boolean {
        if (navigation != ReadingMode.LEFT_TO_RIGHT && navigation != ReadingMode.RIGHT_TO_LEFT) return false
        return DualPageLayoutPolicy.shouldPair(
            DualPageLayoutPolicy.DualMode.valueOf(
                activity.settingsViewModel.preferences.dualPageMode.get().name,
            ),
            imageBackend.surfaceWidthPx,
            imageBackend.surfaceHeightPx,
        )
    }

    /** The policy slots of one chapter's pages, from the kinds the viewer knows. */
    private fun slotsFor(pages: List<ReaderPage>): List<DualPageLayoutPolicy.Slot> =
        DualPageLayoutPolicy.pair(
            pages.size,
            kind = { index ->
                pages.getOrNull(index)?.let { pageKind(it) } ?: DualPageLayoutPolicy.PageKind.NORMAL
            },
            shift = activity.settingsViewModel.preferences.pagerDualPageShift.get(),
        )

    /** The slot the current page belongs to, among its chapter's pages. Null outside dual mode. */
    private fun currentSlot(): DualPageLayoutPolicy.Slot? {
        val page = current ?: return null
        if (!isDualMode()) return null
        val pages = page.chapter.pages ?: return null
        val position = pages.indexOfFirst { it === page }.takeIf { it >= 0 } ?: return null
        return slotsFor(pages).firstOrNull { it.first == position || it.second == position }
    }

    /** The partner page of the current slot, or null when the current page rides alone. */
    private fun slotPartner(): ReaderPage? {
        val page = current ?: return null
        val slot = currentSlot() ?: return null
        val partnerIndex = slot.second ?: return null
        return page.chapter.pages?.getOrNull(partnerIndex)
    }

    /**
     * Anchors the current page to its slot's leader, when it is a partner: a jump to a
     * page, a resume or a late aspect can land the reader on the second page of a pair.
     * Silent (no callback — the caller reports); returns whether it moved.
     */
    private fun anchorCurrentToSlotLeader(): Boolean {
        val before = current
        anchoredSlot()
        return current !== before
    }

    /** Anchors like [anchorCurrentToSlotLeader] and returns the slot, computed once. */
    private fun anchoredSlot(
        knownSlot: DualPageLayoutPolicy.Slot? = null,
        slotKnown: Boolean = false,
    ): DualPageLayoutPolicy.Slot? {
        val page = current ?: return null
        val slot = (if (slotKnown) knownSlot else currentSlot()) ?: return null
        val pages = page.chapter.pages ?: return null
        val position = pages.indexOfFirst { it === page }.takeIf { it >= 0 } ?: return null
        if (slot.second != null && slot.first != position) {
            current = pages[slot.first]
        }
        return slot
    }

    // S1 doble piso, CICLO LIVE (reporte de dispositivo del 2026-12-09): the live hi-res
    // layer for the paged EXPERIMENTAL viewer — every mode reaches it now (the guarantee
    // is universal since the black-pages report: no mode hands the draw a multi-tile
    // page). The floor stays the ALWAYS-VISIBLE safe presentation; the layer follows the
    // pan/zoom — [renderCurrentPage] snapshots the placement the surface draws the
    // current page with, the base viewer decodes the native-resolution region of the
    // reading window as the reader pans.

    /** The placement the surface currently draws the current page with, for the live layer. */
    @Volatile
    private var lastHiResPlacement: HiResFloorRequest? = null

    override fun collectHiResFloorRequests(): List<HiResFloorRequest> =
        listOfNotNull(lastHiResPlacement?.takeIf { it.page === current })

    override fun onHiResFloorsChanged() {
        renderCurrentPage()
    }

    /** Shared swipe-to-turn accumulator (ViewerGesturePolicy, T4). */
    private val swipe = ViewerGesturePolicy.SwipeAccumulator()

    @Composable
    override fun Content(modifier: Modifier) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    // Consumes drag and pinch past touch slop; taps and long presses below the
                    // slop still reach the tap detector below.
                    detectTransformGestures { centroid, pan, gestureZoom, _ ->
                        onTransform(centroid, pan, gestureZoom, size)
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { offset -> onTap(offset, size) },
                        onDoubleTap = { offset -> onDoubleTap(offset, size) },
                        onLongPress = {
                            // Shared long-press gate (ViewerGesturePolicy): the long-tap dialog
                            // is opt-in unless the menu is already open. Same for stock, HQ
                            // and experimental viewers.
                            if (ViewerGesturePolicy.longPressOpensPageDialog(
                                    activity.viewModel.state.value.menuVisible,
                                    activity.settingsViewModel.general.value.longTapEnabled,
                                )
                            ) {
                                current?.let(activity::onPageLongTap)
                            }
                        },
                    )
                },
        ) {
            SurfaceHost(Modifier.fillMaxSize(), surfaceDescription(current))
            val context = LocalContext.current
            val page = current
            val state = page?.let { presentation[it] }
            if (page != null && state != null) {
                when (state) {
                    is PagePresentation.Failed -> ReaderError(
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

                    is PagePresentation.Loading, PagePresentation.Uploading -> Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        CombinedCircularProgressIndicator(
                            progress = {
                                if (state is PagePresentation.Loading) {
                                    state.progress.coerceIn(0, 100) / 100f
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
        ReaderColorFilterEffect { renderCurrentPage() }
        LaunchedEffect(Unit) {
            // Dual unificado (paso 5): the dual switch and the shift live — a change
            // mid-read re-pairs the chapter and redraws the spread in place, without
            // reopening the reader. The first emission is idempotent (anchor + window)
            // and also anchors a resume that lands on a partner page.
            val prefs = activity.appGraph.readerPreferences
            launch {
                prefs.dualPageMode.changes().collect {
                    if (anchorCurrentToSlotLeader()) onCurrentChanged()
                    updatePageWindow()
                }
            }
            launch {
                prefs.pagerDualPageShift.changes().collect {
                    if (anchorCurrentToSlotLeader()) onCurrentChanged()
                    updatePageWindow()
                }
            }
        }
    }

    override fun moveForward() = moveBy(1)

    override fun moveBackward() = moveBy(-1)

    /**
     * A page turn starts fitted; the window redraw that follows draws it without a transform.
     * Reports the page to the reader (progress saving, chapter tracking, page indicator) like
     * the stock viewers' page-change hooks — without this the paged mode would read silently,
     * never saving lastPageRead and never switching chapters.
     */
    override fun onCurrentChanged() {
        // Dual unificado (paso 5): the reader's reported page is always the slot's
        // leader — a move that lands on a partner re-anchors here, before anything
        // reports it.
        anchorCurrentToSlotLeader()
        // S1 doble piso, CICLO LIVE: a page turn is motion — the refresh re-arms and the
        // new page's live layer follows the page change.
        hiResMotionPulse()
        resetZoom()
        // Stock pager behavior (PagerViewer's onPageSelected): a settled page turn hides the
        // menu, unless the user is dragging through pages with the slider. Without this the
        // menu stayed up after every tap-zone turn.
        if (!activity.isScrollingThroughPages) activity.hideMenu()
        current?.let {
            activity.onPageSelected(it)
            maybePreloadNextChapter(it)
        }
    }

    override fun onWindowChanged() {
        renderCurrentPage()
    }

    override fun onPageStored(page: ReaderPage) {
        // In dual mode the partner's store matters as much as the leader's: its texture
        // is the spread's second half, and its aspect may re-pair the chapter.
        if (page === current || page === slotPartner()) {
            // CICLO LIVE ciclo 2: the snapshot BEFORE the pulse — the refresh pass reads
            // lastHiResPlacement the moment it runs, so a pulse fired before the snapshot
            // raced a stale placement and the pass did nothing until the next motion
            // (fork.68's «solo dibuja cuando muevo la pantalla» in its at-rest form).
            renderCurrentPage()
            hiResMotionPulse()
        }
    }

    /** Points the renderer at the current page's texture (null clears) and draws a frame. */
    private fun renderCurrentPage(knownSlot: DualPageLayoutPolicy.Slot? = null, slotKnown: Boolean = false) {
        // A late aspect can re-pair the chapter under the reader: anchor the current
        // page to its slot's leader before drawing, so progress, the window and the
        // hi-res layer all read the leader.
        val slot = anchoredSlot(knownSlot, slotKnown)
        // The shader applies the reader's grayscale/inverted settings; push them per draw so a
        // settings change mid-read is honored by the very next frame.
        applyColorFilter()
        val page = current
        val partner = slot?.second?.let { page?.chapter?.pages?.getOrNull(it) }
        if (slot != null && partner != null && page != null) {
            renderSpread(page, partner)
            return
        }
        val image = page?.let { synchronized(gpuImages) { gpuImages[it] } }
        imageBackend.setPage(image)
        // S1 doble piso: the paged route's hi-res rest overlay rides the SAME transform —
        // null (or a stale wrapper) draws exactly today's frame.
        imageBackend.setPagedOverlay(page?.let { hiResOverlayFor(it) })
        // S1 doble piso, CICLO LIVE: cache the placement the surface draws with — the
        // live layer's visible-region math reads it on every refresh.
        lastHiResPlacement = if (page != null && image != null) {
            val sw = imageBackend.surfaceWidthPx
            val sh = imageBackend.surfaceHeightPx
            if (sw > 0 && sh > 0) {
                val fit = LongStripFitPolicy.place(
                    frameWidth = image.width,
                    frameHeight = image.height,
                    surfaceWidth = sw,
                    surfaceHeight = sh,
                    zoom = zoom,
                    panX = panX,
                    panY = panY,
                )
                HiResFloorRequest(page, fit.scaleX, fit.scaleY, fit.offsetX, fit.offsetY)
            } else {
                null
            }
        } else {
            null
        }
        // S1 ciclo 3: the observatory records the paged placement's own numbers — the frame
        // dims, the surface and the fit LongStripFitPolicy places at (tall pages at width-fit
        // with a top-pinned pannable window, normal pages whole-page aspect-fit).
        if (page != null && image != null) {
            S1Diag.record {
                val fit = LongStripFitPolicy.place(
                    frameWidth = image.width,
                    frameHeight = image.height,
                    surfaceWidth = imageBackend.surfaceWidthPx,
                    surfaceHeight = imageBackend.surfaceHeightPx,
                    zoom = zoom,
                    panX = panX,
                    panY = panY,
                )
                "p${page.number} paginado frame=${image.width}x${image.height} " +
                    "surface=${imageBackend.surfaceWidthPx}x${imageBackend.surfaceHeightPx} " +
                    "fit=(${fit.scaleX},${fit.scaleY}) offset=(${fit.offsetX},${fit.offsetY})"
            }
        }
        imageBackend.requestRender()
    }

    /**
     * Draws the current spread: two PageDraws on the placed path, one per half, with the
     * spread's shared zoom/pan — the placed path ignores the renderer's single-page
     * transform, so the zoom/pan rides inside the draws. The leader goes on the reading
     * side (right in R2L, left in L2R); the live hi-res layer covers the leader's half
     * only, as a third draw on its placement (D5 — the partner stays on its floor
     * texture, legible but without the sharp tile). A half whose texture is not decoded
     * yet stays background; its loader shows in the overlay.
     */
    private fun renderSpread(leader: ReaderPage, partner: ReaderPage) {
        val sw = imageBackend.surfaceWidthPx
        val sh = imageBackend.surfaceHeightPx
        val leaderImage = synchronized(gpuImages) { gpuImages[leader] }
        val partnerImage = synchronized(gpuImages) { gpuImages[partner] }
        val draws = ArrayList<GlesSurfaceRenderer.PageDraw>()
        if (sw > 0 && sh > 0 && leaderImage != null && partnerImage != null) {
            // Reading order: the leader reads first — right in R2L, left in L2R.
            val leaderOnRight = navigation == ReadingMode.RIGHT_TO_LEFT
            val (leftImage, rightImage) = if (leaderOnRight) {
                partnerImage to leaderImage
            } else {
                leaderImage to partnerImage
            }
            val spread = DualPageSpreadPlacement.place(
                leftFrameWidth = leftImage.width,
                leftFrameHeight = leftImage.height,
                rightFrameWidth = rightImage.width,
                rightFrameHeight = rightImage.height,
                surfaceWidth = sw,
                surfaceHeight = sh,
                zoom = zoom,
                panX = panX,
                panY = panY,
            )
            draws.add(
                GlesSurfaceRenderer.PageDraw(
                    leftImage,
                    spread.left.scaleX,
                    spread.left.scaleY,
                    spread.left.offsetX,
                    spread.left.offsetY,
                ),
            )
            draws.add(
                GlesSurfaceRenderer.PageDraw(
                    rightImage,
                    spread.right.scaleX,
                    spread.right.scaleY,
                    spread.right.offsetX,
                    spread.right.offsetY,
                ),
            )
            // D5: the live hi-res layer covers the leader's half only, on its placement.
            val leaderHalf = if (leaderOnRight) spread.right else spread.left
            hiResOverlayFor(leader)?.let { overlay ->
                draws.add(
                    GlesSurfaceRenderer.PageDraw(
                        overlay,
                        leaderHalf.scaleX,
                        leaderHalf.scaleY,
                        leaderHalf.offsetX,
                        leaderHalf.offsetY,
                    ),
                )
            }
            // The live layer's visible-region math reads the leader's placement.
            lastHiResPlacement = HiResFloorRequest(
                leader,
                leaderHalf.scaleX,
                leaderHalf.scaleY,
                leaderHalf.offsetX,
                leaderHalf.offsetY,
            )
        } else {
            lastHiResPlacement = null
        }
        // S1 ciclo 3: the observatory records the spread's own numbers.
        S1Diag.record {
            "p${leader.number}+p${partner.number} doble frame=${leaderImage?.width}x${leaderImage?.height}" +
                "/${partnerImage?.width}x${partnerImage?.height} " +
                "surface=${sw}x$sh zoom=$zoom"
        }
        // The spread owns the frame: clear the single path's page and hi-res overlay so
        // neither can resurface under (or after) the placed draws. setPage also clears
        // the placed list, so it goes before setPages.
        imageBackend.setPagedOverlay(null)
        imageBackend.setPage(null)
        imageBackend.setPages(draws)
        imageBackend.requestRender()
    }

    /**
     * Delegates taps to the reader at a normalized position so the configured navigation
     * overlay decides: the center zone opens the menu (default [Action.MENU]), the edges
     * advance or go back per the chosen layout (L / kindle / right-to-left / vertical). This
     * matches the stock viewers' tap hookups (PagerViewer's `pager.tapListener`,
     * WebtoonViewer's `recycler.tapListener`), which all funnel into
     * [ReaderActivity.onViewerTap]; that is also where a tap with no navigation overlay
     * configured falls back to [Action.MENU]. The previous in-viewer forward/backward
     * decision meant the WebGPU readers could never surface the app bars, the settings
     * dialog (color filter, reading mode, etc.) or the chapter navigator.
     */
    private fun onTap(offset: Offset, container: IntSize) {
        val pos = Offset(
            offset.x / container.width.coerceAtLeast(1),
            offset.y / container.height.coerceAtLeast(1),
        )
        activity.onViewerTap(pos)
    }

    /**
     * Pinch and pan. Zoom keeps the point under the pinch centroid stationary, a pinch collapsing
     * below fit snaps back to fit, and a page that fits cannot pan — the renderer clamps the pan
     * per frame, this only feeds it what the fingers did. The anchor math works in center-relative
     * coordinates because the renderer scales about the surface center ([GlesSurfaceRenderer]
     * "zoom about the page center, then pan"); using raw coordinates from the top-left corner made
     * double taps land on the wrong point and pinches drift.
     */
    private fun onTransform(centroid: Offset, pan: Offset, gestureZoom: Float, container: IntSize) {
        if (current == null) return
        // S1 doble piso, CICLO LIVE: motion — the refresh re-arms (the overlay stays,
        // drawing its native pixels).
        hiResMotionPulse()
        // One slot computation per gesture event, reused by every branch below.
        val slot = currentSlot()
        val isSpread = slot?.second != null
        val oldZoom = zoom
        val newZoom = ViewerGesturePolicy.clampZoom(zoom * gestureZoom)
        if (newZoom != oldZoom) {
            // Anchor pan from the shared policy (center-relative coordinates).
            val (ax, ay) = ViewerGesturePolicy.anchoredPan(
                panX,
                panY,
                newZoom / oldZoom,
                centroid.x - container.width / 2f,
                centroid.y - container.height / 2f,
            )
            panX = ax
            panY = ay
            zoom = newZoom
            clampPan(container, isSpread)
            swipe.reset()
        }
        // Page turn by swipe only while fitted (zoom == 1). Pinch and pan when zoomed stay as
        // before. The axis/RTL decision lives in the shared SwipeAccumulator (T4).
        if (zoom <= 1f && kotlin.math.abs(gestureZoom - 1f) < 0.02f) {
            val mode = eu.kanade.tachiyomi.ui.reader.setting.ReadingMode.fromPreference(
                activity.viewModel.getMangaReadingMode(),
            )
            val vertical = mode.direction is eu.kanade.tachiyomi.ui.reader.setting.ReadingMode.Direction.Vertical
            // Fallo F (T-F): a tall page's window pans at fit — the page is placed at
            // width-fit (LongStripFitPolicy), so vertical drags slide the window (the
            // renderer clamps it to the page) and page turns happen only at the window's
            // edges, the same windowing HQ gives. Normal pages turn as always.
            // Dual unificado (paso 5, v1): in a dual spread the tall-window edge pan is
            // not wired — a half that windows inside its half cannot be dragged through
            // its window at fit; the swipe turns the spread instead (zooming in and
            // dragging still pans, through the zoom path below).
            val panRange = if (isSpread) {
                null
            } else {
                tallPagePanRange(container.height.toFloat())
            }
            val edgeTurn = when {
                panRange == null -> true
                !vertical -> kotlin.math.abs(pan.x) >= kotlin.math.abs(pan.y)
                // T-X3: the ±1f fudge is a named tolerance in surface px, derived from
                // the SAME policy range as the snap below.
                pan.y > 0f -> panY >= -PAGE_TURN_EDGE_TOLERANCE_PX
                else -> panY <= -panRange + PAGE_TURN_EDGE_TOLERANCE_PX
            }
            if (!edgeTurn) {
                // Bounded to the window's traversal: overshoot must not accumulate
                // into a dead zone the reader has to drag back through.
                panY = (panY + pan.y).coerceIn(-(panRange ?: 0f), 0f)
                panX = 0f
                imageBackend.setTransform(zoom, panX, panY)
                imageBackend.requestRender()
                swipe.reset()
                return
            }
            if (panRange != null && vertical) {
                // Snap the window to the edge the turn starts from.
                panY = if (pan.y > 0f) 0f else -panRange
            }
            val step = swipe.onDrag(
                panX = pan.x,
                panY = pan.y,
                isVertical = vertical,
                isRightToLeft = mode == eu.kanade.tachiyomi.ui.reader.setting.ReadingMode.RIGHT_TO_LEFT,
                viewportWidth = container.width.toFloat(),
                viewportHeight = container.height.toFloat(),
            )
            // Positive readingDelta = next page in reading order (LTR forward, RTL forward, vertical down).
            val pageBefore = current
            if (step != 0) moveBy(step)
            if (current !== pageBefore) {
                // A turn starts fitted (onCurrentChanged already reset); a swipe that
                // changed nothing keeps the tall window where the reader left it.
                refreshTransform()
            } else {
                if (oldZoom > 1f) {
                    // Pinch collapsed to fit: snap back like the zoomed path does.
                    zoom = 1f
                    panX = 0f
                    panY = 0f
                }
                clampPan(container, isSpread)
                refreshTransform(slot, slotKnown = true)
            }
            return
        }
        panX += pan.x
        panY += pan.y
        if (zoom <= 1f) {
            zoom = 1f
            panX = 0f
            panY = 0f
            swipe.reset()
        } else {
            clampPan(container, isSpread)
        }
        refreshTransform(slot, slotKnown = true)
    }

    /**
     * Bounds the stored pan to what the placement can actually draw, so dragging past
     * an edge never accumulates a dead zone (the renderer clamps per frame, but the
     * stored value is what the next drag unwinds). X is symmetric within the zoom's
     * overflow; Y keeps the tall window's asymmetric range (top-pinned, panY <= 0).
     */
    private fun clampPan(container: IntSize, isSpread: Boolean) {
        if (!panX.isFinite()) panX = 0f
        if (!panY.isFinite()) panY = 0f
        val overflow = (zoom - 1f).coerceAtLeast(0f)
        val maxPanX = overflow * container.width / 2f
        panX = panX.coerceIn(-maxPanX, maxPanX)
        val maxPanYUp = overflow * container.height / 2f
        val tallRange = if (isSpread) null else tallPagePanRange(container.height.toFloat())
        val maxPanYDown = maxOf(
            tallRange ?: 0f,
            maxPanYUp,
            // A spread half can window vertically inside its half; its traversal is
            // bounded by the surface width at this zoom.
            if (isSpread) container.width * zoom else 0f,
        )
        panY = panY.coerceIn(-maxPanYDown, if (tallRange != null) 0f else maxPanYUp)
    }

    /**
     * Fallo F (T-F): the tall-page window's pan traversal at fit (zoom 1), in surface px,
     * or null when the current page is not taller than the viewport at width-fit —
     * [LongStripFitPolicy] places tall pages at width-fit with a top-pinned window. The
     * renderer clamps the pan per frame; this only bounds where page turns are allowed.
     */
    private fun tallPagePanRange(containerHeight: Float): Float? {
        val page = current ?: return null
        val image = synchronized(gpuImages) { gpuImages[page] } ?: return null
        val sw = imageBackend.surfaceWidthPx.takeIf { it > 0 }?.toFloat() ?: return null
        val sh = imageBackend.surfaceHeightPx.takeIf { it > 0 }?.toFloat() ?: containerHeight
        if (image.width <= 0 || image.height <= 0) return null
        // T-X3: single source of truth — the range (WITH the zoom factor) comes from
        // [LongStripFitPolicy.panRangePx]; the duplicated formula here omitted z, so with
        // a double-tap zoom the page turn fired before the strip's end and the edge snap
        // stopped mid-strip.
        return LongStripFitPolicy.panRangePx(
            frameWidth = image.width.toFloat(),
            frameHeight = image.height.toFloat(),
            surfaceWidth = sw,
            surfaceHeight = sh,
            zoom = zoom,
        )
    }

    /** Toggles between fit and [DOUBLE_TAP_ZOOM], zooming into the tapped point (shared policy). */
    private fun onDoubleTap(centroid: Offset, container: IntSize) {
        // S1 doble piso: a zoom toggle is motion (zoomed states keep the floor-only look).
        hiResMotionPulse()
        val oldZoom = zoom
        zoom = ViewerGesturePolicy.doubleTapTargetZoom(oldZoom)
        if (zoom > 1f) {
            val (ax, ay) = ViewerGesturePolicy.anchoredPan(
                panX,
                panY,
                zoom / oldZoom,
                centroid.x - container.width / 2f,
                centroid.y - container.height / 2f,
            )
            panX = ax
            panY = ay
            val slot = currentSlot()
            clampPan(container, slot?.second != null)
            refreshTransform(slot, slotKnown = true)
            return
        }
        panX = 0f
        panY = 0f
        refreshTransform()
    }

    /** A new page always starts fitted; the caller renders right after. */
    private fun resetZoom() {
        zoom = 1f
        panX = 0f
        panY = 0f
        swipe.reset()
        imageBackend.setTransform(zoom, panX, panY)
    }

    private fun moveBy(delta: Int) {
        val chapters = loadedChapters ?: return
        val page = if (isDualMode() && current != null) {
            slotStep(chapters, delta) ?: return
        } else {
            // The three loaded chapters, flattened: like the stock pager (whose adapter spans them
            // all), a page turn at a chapter's end walks into the next chapter instead of
            // dead-ending. Crossing over reports the page to the reader (onCurrentChanged), which
            // loads the crossed-into chapter just like the stock flow does.
            val pages = buildList {
                chapters.prevChapter?.let { addAll(it.pages.orEmpty()) }
                addAll(chapters.currChapter.pages.orEmpty())
                chapters.nextChapter?.let { addAll(it.pages.orEmpty()) }
            }
            if (pages.isEmpty()) return
            // No current page (or it left the loaded chapters): nowhere to step from —
            // never jump to the first page.
            val index = current?.let { page -> pages.indexOfFirst { it === page } }
                ?.takeIf { it >= 0 } ?: return
            pages[(index + delta).coerceIn(pages.indices)]
        } ?: return
        if (page === current) return
        current = page
        onCurrentChanged()
        updatePageWindow()
    }

    /**
     * The page a slot step lands on: from the slot holding the current page, [delta]
     * slots away — the leader of the target slot. Steps across chapter boundaries (the
     * last slot of one chapter steps to the first slot of the next); a step past the
     * loaded chapters goes nowhere (null). A slot never mixes chapters.
     */
    private fun slotStep(chapters: ViewerChapters, delta: Int): ReaderPage? {
        val ordered = listOfNotNull(chapters.prevChapter, chapters.currChapter, chapters.nextChapter)
        val page = current ?: return null
        val chapterPos = ordered.indexOfFirst { it === page.chapter }.takeIf { it >= 0 } ?: return null
        val pages = page.chapter.pages ?: return null
        val position = pages.indexOfFirst { it === page }.takeIf { it >= 0 } ?: return null
        val slots = slotsFor(pages)
        val ordinal = slots.indexOfFirst { it.first == position || it.second == position }
            .takeIf { it >= 0 } ?: return null
        var cPos = chapterPos
        var ord = ordinal + delta
        var cSlots = slots
        while (ord < 0 || ord >= cSlots.size) {
            if (ord < 0) {
                if (cPos == 0) return null
                cPos -= 1
                val prevPages = ordered[cPos].pages ?: return null
                cSlots = slotsFor(prevPages)
                ord += cSlots.size
            } else {
                ord -= cSlots.size
                if (cPos + 1 >= ordered.size) return null
                cPos += 1
                val nextPages = ordered[cPos].pages ?: return null
                cSlots = slotsFor(nextPages)
            }
        }
        return ordered[cPos].pages?.getOrNull(cSlots[ord].first)
    }

    /**
     * Applies the current zoom/pan: the placed path bakes it into the draws, so a spread
     * re-renders; the single path uses the renderer's transform.
     */
    private fun refreshTransform(knownSlot: DualPageLayoutPolicy.Slot? = null, slotKnown: Boolean = false) {
        val slot = if (slotKnown) knownSlot else currentSlot()
        if (slot?.second != null) {
            renderCurrentPage(slot, slotKnown = true)
        } else {
            imageBackend.setTransform(zoom, panX, panY)
            imageBackend.requestRender()
        }
    }
}
