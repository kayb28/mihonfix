package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import android.graphics.BitmapFactory
import android.graphics.Rect
import android.os.SystemClock
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import ca.mpreg.imagedecoder.ImageDecoder
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.ui.reader.ReaderActivity
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.model.ViewerChapters
import eu.kanade.tachiyomi.ui.reader.setting.ReadingMode
import eu.kanade.tachiyomi.ui.reader.viewer.Viewer
import eu.kanade.tachiyomi.ui.reader.viewer.ViewerBackendPolicy
import eu.kanade.tachiyomi.ui.reader.viewer.ViewerPagePresentationController
import eu.kanade.tachiyomi.ui.reader.viewer.ViewerPageStateMachine
import eu.kanade.tachiyomi.util.system.readerBackgroundColor
import fork.core.reader.DualPageLayoutPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import logcat.LogPriority
import mihon.app.di.appGraph
import tachiyomi.core.common.util.system.logcat
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.min

/** What the Compose layer draws over the surface while a page is not on it (yet). */
internal sealed interface PagePresentation {
    /** The loader is fetching the page: [progress] is its percent, or -1 when unknown. */
    data class Loading(val progress: Int) : PagePresentation

    /** The page's stream is being decoded and uploaded into a GPU texture right now. */
    data object Uploading : PagePresentation

    /** The page's texture is drawn on the surface: nothing to overlay. */
    data object Drawn : PagePresentation

    /** The loader or this viewer's decode failed; Retry routes by the page's loader state. */
    data class Failed(val error: Throwable) : PagePresentation
}

/** Pages uploaded behind the current one, mirroring the HQ viewer's preload window. */
private const val PRELOAD_BEHIND = 2

/** Pages uploaded ahead of the current one, mirroring the HQ viewer's preload window. */
private const val PRELOAD_AHEAD = 3

/** How close to a chapter's end (pages left after the current one) the next chapter is
 *  preloaded; the same range the stock trackers use. */
private const val NEXT_CHAPTER_PRELOAD_PAGES = 5

/** S1: bytes read from a reopened page stream for the independent header parse — the SOF /
 *  IHDR / VP8 chunks always live at the front, EXIF segments included. */
private const val HEADER_PARSE_BYTES = 256 * 1024

/** S1: a page whose largest dimension clears the WebGPU spec's texture ceiling is "big": its
 *  decode gets a logcat line on success too, not only on divergence. */
private const val BIG_PAGE_DIMENSION = 8192

/** Cap on progressive partial frames consumed before the whole frame must arrive. */
private const val MAX_PARTIAL_FRAMES = 64

/**
 * Shared page lifecycle for the EXPERIMENTAL viewers (the androidx.webgpu migration's phases
 * 4-8, on the native GLES backend since the WebGPU-retirement order of 2026-12-08): owning the
 * render surface and the GPU environment behind it, presenting the pages around the current one
 * with their loader watchers, capping the live page textures through the testable
 * [AndroidxWebGpuPageCachePolicy], and handing the reader back when the runtime cannot draw.
 *
 * Only the pages around the current one are presented — [preloadBehind] behind and
 * [preloadAhead] ahead of it in reading order ([updatePageWindow]): a ready stream is decoded and
 * uploaded, one still on the loader gets a watcher on [Page.statusFlow] (so its download progress
 * shows, and its bytes reach the surface as soon as they arrive), and a page the loader gave up
 * on turns into the overlay state its viewer draws, whose Retry goes back to the loader — or, for
 * a page whose stream is fine, re-decodes right here. Live page textures are capped at
 * [cacheSize]: past it the page farthest from the current one loses its texture ([trimCache]) and
 * re-decodes from its stream when the reader walks back to it, so three whole chapters never sit
 * in GPU memory at once. Pages that leave the window only lose their watcher — [Page.statusFlow]
 * is a StateFlow, so a fresh one replays their state on re-entry.
 *
 * Subclasses define what "current" means and how the window's textures reach the surface: the
 * paged viewer draws the current one full-screen ([AndroidxWebGpuViewer]), the continuous viewer
 * stacks the visible ones on a scrollable document ([AndroidxWebGpuContinuousViewer]).
 */
abstract class AndroidxWebGpuBaseViewer(
    val activity: ReaderActivity,
    /** P2 (ORDEN COMPLEMENTARIA §1): the reading mode this viewer was built for — the mode
     *  axis of the fallback floor ([RegionDecodePolicy.singleTileGuaranteed]; CALIDAD
     *  TOTAL 2026-12-09: the route kill-switch is retired — every mode plans the region
     *  route now). Each mode change rebuilds the viewer (toViewer), so it is immutable
     *  for a viewer's lifetime. */
    internal val navigation: ReadingMode,
) : Viewer {

    // A29-02: this viewer's own wires into the process singletons, kept as fields so
    // destroy() can unwire exactly these instances (the singletons only clear the hook
    // that is still current, so a replacement viewer keeps its wire). Both lambdas
    // capture activity/this — that capture is why they must not outlive the viewer.
    private val s1EnabledProvider: () -> Boolean = {
        activity.appGraph.readerPreferences.s1LongStripDiag.get()
    }
    private val degradeHook: () -> Unit = { activity.requestAndroidxWebGpuFallback(this) }

    init {
        // S1 ciclo 3: the diagnosis observatory is wired from the viewer (its preference is
        // re-read live on every record, and it is OFF by default — a no-op when disabled).
        S1Diag.attach(activity, s1EnabledProvider)
        // Fallo H §1.3 (orden consolidada del usuario 2026-12-05, Prioridad 1): the safety
        // net's one wire — when the GPU device observatory trips (more than 3 devices open
        // without a close in one session), the EXPERIMENTAL backend degrades to HQ for the
        // rest of the session through the reader's own degradation path (which never writes
        // the user preference). Rewired per viewer bring-up; the hook hops threads itself.
        GpuDeviceObservatory.wireDegradeToHq(degradeHook)
    }

    protected var loadedChapters: ViewerChapters? = null
    protected var current by mutableStateOf<ReaderPage?>(null)

    protected val imageBackend = GlesSurfaceRenderer()
    protected val gpuImages = mutableMapOf<ReaderPage, GlesSurfaceRenderer.PageImage>()

    /**
     * CICLO LIVE ciclo 2 (reporte de dispositivo del 2026-12-09 sobre fork.68: «ya
     * probé la build no hay más negro pero la calidad baja aún continúa"): the FILE frame
     * each stored page was decoded FROM — the decode's own reference (the file header's
     * independent parse, the decoder's header without one), recorded at store time. The
     * single-tile guarantee downsamples every giant until it FITS one texture (that is
     * what makes it a single tile — p2 800x49740 → 200x12435), so the STORED dims can
     * never tell the live layer "this page is taller than one texture": fork.68 read
     * them and the layer never engaged for the giants, exactly the pages it exists for.
     * The layer's candidate check and region geometry read THIS map
     * ([TallPageHiResPolicy.overlayFrame]); it mirrors [gpuImages]' lifecycle under the
     * same monitor — put on store, removed on trim, cleared wherever the images die.
     */
    private val pageFrameRefs = mutableMapOf<ReaderPage, FrameDecodeTrustPolicy.Size>()

    /**
     * RUTA B §1.2 + CALIDAD TOTAL (orden del usuario 2026-12-09): whether RUTA B's
     * single-tile guarantee binds THIS viewer — the vertical modes. Since the region
     * route is planned in EVERY mode on the native GLES backend (whose multi-quad draw
     * retired the androidx.webgpu bug the kill-switch protected against), the guarantee
     * no longer binds the page's FIRST presentation: it is the FALLBACK FLOOR the
     * full-frame ladder applies when the region route aborts (visible, never black),
     * and the axis that keeps the doble piso hi-res floor vertical-only. Derived once
     * at construction: immutable per viewer.
     */
    internal val singleTileGuarantee = RegionDecodePolicy.singleTileGuaranteed(navigation)

    // ------------------------------------------------------------------
    // S1 doble piso, CICLO LIVE (reporte de dispositivo del 2026-12-09 sobre fork.66:
    // «Páginas negras… cada que muevo la pantalla deba de hacerlo… las grandes quedan
    // en negro»): the hi-res layer is LIVE — it follows the scroll instead of waiting for
    // a rest. The RUTA B single-tile texture stays the ALWAYS-PRESENT safe floor
    // (visible, jamás negra — the fork.66 giants never reached the screen because the
    // multi-tile draw stayed black on this device); the overlay is KEPT in motion (it
    // stays aligned to its page, so it keeps drawing valid native pixels while it lasts)
    // and a fresh one decodes whenever the viewport escapes the region the current
    // overlay covers ([TallPageHiResPolicy.needsRefresh] — the margins make an ordinary
    // scroll stay covered for a couple of screens). Any failure → the floor stays
    // (degradar al fallar, no por defecto). The overlay is a LOOSE tile (never a page
    // image — the floor textures stay untouched underneath): released via
    // releaseRegionTiles on eviction, re-store, surface teardown and destroy (the pool
    // keeps the device alive across mode changes — Fallo H fix — so a missed release
    // would leak real GPU memory).
    // ------------------------------------------------------------------

    /** One floor request: the page and the NDC placement the frame currently draws it with. */
    protected class HiResFloorRequest(
        val page: ReaderPage,
        val scaleX: Float,
        val scaleY: Float,
        val offsetX: Float,
        val offsetY: Float,
    )

    /** The overlay's owner: the loose tile (released via releaseRegionTiles) + its draw wrapper. */
    private class HiResFloorOverlay(
        val tile: GlesSurfaceRenderer.PageTile,
        val wrapper: GlesSurfaceRenderer.PageImage,
        /** CICLO LIVE: the source region this overlay covers — the refresh's coverage
         * check ([TallPageHiResPolicy.needsRefresh]) reads it to decide whether the
         * reader has escaped it. */
        val covered: GpuTilePlanPolicy.Tile,
    )

    /** Live overlays per page; guarded by itself. */
    private val hiResOverlays = HashMap<ReaderPage, HiResFloorOverlay>()

    /** The settle→exact-refresh job; cancelled by every motion pulse. */
    private var hiResSettleJob: Job? = null

    /** CICLO LIVE: whether a refresh pass is wanted — set by every pulse, drained by the
     * refresh job's loop. A pulse while a decode is in flight does NOT cancel it: the
     * decode lands covering its margins and the loop re-checks the flag, refreshing
     * again only if the reader truly escaped the covered region. */
    @Volatile
    private var hiResRefreshPending = false

    /** CICLO LIVE: the one refresh job — a loop draining [hiResRefreshPending]. */
    private var hiResRefreshJob: Job? = null

    /** Guards the hi-res job references and the refresh loop's exit decision. */
    private val hiResJobLock = Any()

    /** CICLO LIVE: one refresh pass at a time (the loop's own body is the only caller). */
    private val hiResRefreshMutex = Mutex()

    /** The user's opt-in (BasePreferences, default ON since CICLO LIVE — the layer is the
     * deliverer of the giants' native resolution; OFF restores the pure soft floor). */
    private fun hiResFlagOn(): Boolean =
        activity.appGraph.basePreferences.androidxWebGpuTallPageHiRes.get()

    /** The placements to layer over (a snapshot the viewer captured while drawing). */
    protected open fun collectHiResFloorRequests(): List<HiResFloorRequest> = emptyList()

    /** Runs when the floor set may have changed: the viewers redraw the surface from it. */
    protected open fun onHiResFloorsChanged() {}

    /** The overlay wrapper for [page], or null — the viewers' draw paths read this. */
    protected fun hiResOverlayFor(page: ReaderPage): GlesSurfaceRenderer.PageImage? =
        synchronized(hiResOverlays) { hiResOverlays[page]?.wrapper?.takeIf { !it.destroyed } }

    /**
     * CICLO LIVE: a motion pulse — EVERY scroll tick, gesture event and page change calls
     * it. The overlays are KEPT (they stay aligned to their pages and keep drawing native
     * pixels); a refresh pass is scheduled (the coverage check makes it a no-op while the
     * reader sits inside the covered region), and the settle window re-arms for the exact
     * rest catch.
     */
    protected fun hiResMotionPulse() {
        hiResRefreshPending = true
        startHiResRefreshIfNeeded()
        synchronized(hiResJobLock) {
            hiResSettleJob?.cancel()
            hiResSettleJob = uploadScope.launch {
                delay(TallPageHiResPolicy.REST_SETTLE_MS)
                hiResRefreshPending = true
                startHiResRefreshIfNeeded()
            }
        }
    }

    /** CICLO LIVE: launches the refresh loop unless one is already draining. */
    private fun startHiResRefreshIfNeeded() {
        synchronized(hiResJobLock) {
            if (destroyed || surfaceBringUp) return
            if (hiResRefreshJob?.isActive == true) return
            hiResRefreshJob = uploadScope.launch {
                while (true) {
                    // The exit decision and a concurrent start share the lock, so a pulse
                    // landing as the loop drains either keeps it alive or launches a new one.
                    val drain = synchronized(hiResJobLock) {
                        if (hiResRefreshPending && !destroyed && !surfaceBringUp) {
                            hiResRefreshPending = false
                            true
                        } else {
                            hiResRefreshJob = null
                            false
                        }
                    }
                    if (!drain) break
                    refreshHiResFloorsOnce()
                }
            }
        }
    }

    /** Cancels the hi-res jobs; a decode ignoring it is rejected at overlay insertion. */
    private fun cancelHiResJobs() {
        synchronized(hiResJobLock) {
            hiResRefreshPending = false
            hiResSettleJob?.cancel()
            hiResSettleJob = null
            hiResRefreshJob?.cancel()
            hiResRefreshJob = null
        }
    }

    /**
     * CICLO LIVE: one refresh pass — for each placed page the layer must cover, decode
     * the live region ([TallPageHiResPolicy.regionForLive]: the visible window plus
     * read-ahead margins, ONE texture) when the reader escaped the current overlay's
     * coverage, and swap the overlay ATOMICALLY (the swap is a single map put; the old
     * overlay keeps drawing until its texture is released after the new one is live —
     * never a coverage gap, never black).
     *
     * CICLO LIVE ciclo 2 (reporte de dispositivo del 2026-12-09 sobre fork.68: «ya probé
     * la build no hay más negro pero la calidad baja aún continúa"): the pass's math
     * runs in the FILE frame — the decode's recorded reference ([pageFrameRefs]),
     * EXIF-orientated to the stored frame ([TallPageHiResPolicy.overlayFrame]) — NEVER the
     * stored image's own dims. The single-tile guarantee downsamples every giant until
     * it FITS one texture (that is what makes it a single tile), so the stored dims can
     * never say "this page is taller than one texture": fork.68 fed floorNeeded the
     * stored dims and the layer NEVER engaged for the giants — the soft floor drew
     * forever and the quality stayed at the sample's, with the toggle ON or OFF.
     */
    private suspend fun refreshHiResFloorsOnce() {
        hiResRefreshMutex.withLock {
            if (destroyed) return@withLock
            if (!TallPageHiResPolicy.enabled(hiResFlagOn(), singleTileGuarantee)) return@withLock
            val deviceLimit = imageBackend.maxTextureDimension()
            for (request in collectHiResFloorRequests()) {
                if (destroyed) return@withLock
                val page = request.page
                val image = synchronized(gpuImages) { gpuImages[page] } ?: continue
                // CICLO LIVE ciclo 2: the FILE frame — the reference recorded at store
                // time, orientated to the stored frame; the stored dims only when the
                // reference is missing or inconsistent (never worse than fork.68).
                val reference = synchronized(gpuImages) { pageFrameRefs[page] }
                val frame = TallPageHiResPolicy.overlayFrame(
                    referenceWidth = reference?.width,
                    referenceHeight = reference?.height,
                    storedWidth = image.width,
                    storedHeight = image.height,
                )
                // CALIDAD TOTAL (orden del usuario 2026-12-09) + ciclo 2: only a page
                // whose FILE frame exceeds one texture gains a re-render — a
                // region-route page is stored AS TILES and already draws at full
                // resolution; a normal page fits one texture and was always full
                // resolution (bit for bit today). The soft floor's own dims ALWAYS fit
                // (the guarantee sampled it until they did) — the check must read the
                // FILE frame, which is exactly what fork.68 got wrong.
                if (!TallPageHiResPolicy.needsOverlay(
                        frameWidth = frame.width,
                        frameHeight = frame.height,
                        storedAsTiles = image.isTiled,
                        deviceLimit = deviceLimit,
                    )
                ) {
                    continue
                }
                val visible = TallPageHiResPolicy.visibleFrameRect(
                    request.scaleX,
                    request.scaleY,
                    request.offsetX,
                    request.offsetY,
                    frame.width,
                    frame.height,
                ) ?: continue
                val covered = synchronized(hiResOverlays) { hiResOverlays[page]?.covered }
                if (!TallPageHiResPolicy.needsRefresh(covered, visible, deviceLimit)) continue
                val region = TallPageHiResPolicy.regionForLive(
                    visible,
                    frame.width,
                    frame.height,
                    deviceLimit,
                ) ?: continue
                // CICLO LIVE ciclo 2: the overlay tile's SOURCE RECT lives in the STORED
                // frame — the space the wrapper's own placement maps (the renderer's
                // tileQuad) — while the decode cuts [region] in the FILE frame.
                val placement = TallPageHiResPolicy.placementRect(
                    region = region,
                    frameWidth = frame.width,
                    frameHeight = frame.height,
                    storedWidth = image.width,
                    storedHeight = image.height,
                )
                try {
                    val overlay = decodeHiResRegion(page, region, placement, image.width, image.height)
                    // Revalidate under both monitors: teardown drains overlays after setting
                    // its flag, and page removal holds gpuImages, so a late overlay is
                    // either drained by teardown or rejected here — never orphaned.
                    var accepted = false
                    val replaced = synchronized(gpuImages) {
                        synchronized(hiResOverlays) {
                            if (!destroyed && surfaceReady && !surfaceBringUp && gpuImages[page] === image) {
                                accepted = true
                                hiResOverlays.put(page, overlay)
                            } else {
                                null
                            }
                        }
                    }
                    if (!accepted) {
                        withContext(NonCancellable) {
                            overlay.wrapper.destroyed = true
                            runCatching { imageBackend.releaseRegionTiles(listOf(overlay.tile)) }
                        }
                        continue
                    }
                    // The swapped-out overlay keeps drawing until this release completes —
                    // the swap above was atomic, and the wrapper below dies BEFORE its
                    // texture, so no frame ever samples a closed texture.
                    replaced?.let { old ->
                        withContext(NonCancellable) {
                            old.wrapper.destroyed = true
                            runCatching { imageBackend.releaseRegionTiles(listOf(old.tile)) }
                        }
                    }
                    onHiResFloorsChanged()
                    S1Diag.record {
                        "p${page.number} mode=${RegionDecodePolicy.modeLabel(navigation)} hi-res live " +
                            "marco=${frame.width}x${frame.height} (piso ${image.width}x${image.height}) " +
                            "región ${region.width}x${region.height}@${region.sourceX},${region.sourceY} -> " +
                            "textura ok (visible ${visible.width}x${visible.height} nítida)"
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    // Degradar AL FALLAR, no por defecto: the current overlay (if any)
                    // stays — its covered region keeps drawing native pixels, jamás negro.
                    S1Diag.record {
                        "p${page.number} mode=${RegionDecodePolicy.modeLabel(navigation)} hi-res live " +
                            "marco=${frame.width}x${frame.height} " +
                            "región ${region.width}x${region.height}@${region.sourceX},${region.sourceY} -> " +
                            "falló (${e.message}) — la capa actual se queda (live)"
                    }
                    logcat(LogPriority.WARN, e) {
                        "page ${page.number}: hi-res live layer refresh failed; the floor stays"
                    }
                }
            }
        }
    }

    /**
     * CICLO LIVE ciclo 2: decodes [region] — the live layer's rectangle in the FILE
     * frame — at full resolution (sample 1) and uploads it as the overlay's loose tile
     * with [placement] as its SOURCE RECT in the STORED frame (the space the wrapper's
     * own placement maps, [TallPageHiResPolicy.placementRect]). The per-band trust
     * ([decodeRegionBand]'s contract) stays: the delivered frame must keep the region's
     * proportions, a squashed band never reaches the placement, the floor stays instead.
     * [wrapperWidth]/[wrapperHeight] are the STORED frame's dims — the wrapper must be
     * page-shaped exactly (the paged route's overlay guard compares it to the page
     * image, and the page quad's own aspect IS the stored frame's, proportionally equal
     * to the file's).
     */
    private suspend fun decodeHiResRegion(
        page: ReaderPage,
        region: GpuTilePlanPolicy.Tile,
        placement: GpuTilePlanPolicy.Tile,
        wrapperWidth: Int,
        wrapperHeight: Int,
    ): HiResFloorOverlay {
        val stream = page.stream?.invoke() ?: error("hi-res layer has no stream to decode")
        stream.use { input ->
            val dec = ImageDecoder.open(input)
            try {
                val frame = dec.decode(
                    region = Rect(
                        region.sourceX,
                        region.sourceY,
                        region.sourceX + region.width,
                        region.sourceY + region.height,
                    ),
                    sampleSize = 1,
                )
                // The frame owns native memory: close it on every exit, upload included.
                return frame.use {
                    if (!FrameDecodeTrustPolicy.acceptsDeliveredFrame(
                            referenceWidth = region.width,
                            referenceHeight = region.height,
                            frameWidth = frame.width,
                            frameHeight = frame.height,
                        )
                    ) {
                        error(
                            "hi-res band ${frame.width}x${frame.height} does not keep " +
                                "${region.width}x${region.height}'s proportions",
                        )
                    }
                    val tile = imageBackend.uploadRegionTile(placement, frame.image, frame.width, frame.height)
                    HiResFloorOverlay(
                        tile = tile,
                        // The wrapper is the overlay's DRAW handle (the loose tile's page-shaped
                        // view): its tiles land over their source rect inside the page's quad —
                        // the exact geometry the region route built for its bands.
                        wrapper = GlesSurfaceRenderer.PageImage(listOf(tile), wrapperWidth, wrapperHeight),
                        covered = region,
                    )
                }
            } finally {
                dec.close()
            }
        }
    }

    /**
     * Releases overlays — [pages] only, or every one when null. The close is
     * NonCancellable (a pulse cancelling this job mid-flight must not leak the tile) and
     * the wrapper is dead BEFORE the texture closes, so no frame samples a closed texture.
     * Returns true when anything was released.
     */
    private suspend fun releaseHiResOverlays(pages: Set<ReaderPage>?): Boolean {
        val victims = synchronized(hiResOverlays) {
            if (pages == null) {
                val all = LinkedHashMap(hiResOverlays)
                hiResOverlays.clear()
                all.values.toList()
            } else {
                pages.mapNotNull(hiResOverlays::remove)
            }
        }
        if (victims.isEmpty()) return false
        withContext(NonCancellable) {
            victims.forEach { it.wrapper.destroyed = true }
            runCatching { imageBackend.releaseRegionTiles(victims.map { it.tile }) }
        }
        onHiResFloorsChanged()
        return true
    }

    /** Drains the overlay map synchronously (teardown paths); callers close the tiles. */
    private fun drainHiResOverlays(): List<HiResFloorOverlay> =
        synchronized(hiResOverlays) {
            val all = LinkedHashMap(hiResOverlays)
            hiResOverlays.clear()
            all.values.toList()
        }

    /**
     * Where each loaded page sits in reading order (prev + current + next chapter, flattened);
     * measures eviction distance in [trimCache]. Guarded by [gpuImages]' monitor.
     */
    protected val readingOrder = HashMap<ReaderPage, Int>()

    /** Each presented page's overlay state; the Compose layers of both viewers observe this map. */
    internal val presentation = mutableStateMapOf<ReaderPage, PagePresentation>()

    /** In-flight work per page, guarded by [gpuImages]' monitor: one watcher and one upload each. */
    private val watchJobs = mutableMapOf<ReaderPage, Job>()
    private val uploadJobs = mutableMapOf<ReaderPage, Job>()

    /** Reader colour-filter prefs, resolved once and dropped when they change - both viewers'
     * draw paths read them on every scroll tick otherwise. */
    private var cachedGrayscale: Boolean? = null
    private var cachedInvertedColors: Boolean? = null

    private val uploadScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Neighbor preloads queue up here, one background upload at a time. The visible page skips
     *  the queue entirely: with the whole window launching at once it raced up to 7 other decodes
     *  for first paint, and every scroll tick that pulled a page in fired its decode alongside
     *  all the others, which showed up as jank while reading. */
    private val preloadGate = Semaphore(1)

    @Volatile
    private var destroyed = false

    /** True between surfaceCreated and surfaceDestroyed; guards the async bring-up. */
    @Volatile
    private var surfaceReady = false

    /** True while a surface bring-up runs; uploads and overlays wait for the fresh surface. */
    @Volatile
    private var surfaceBringUp = false

    /** Set once this viewer gave the reader back; [requestFallback] fires only once. */
    private val fallbackRequested = AtomicBoolean(false)

    /**
     * Circuit breaker over consecutive page failures (T5): N failed pages in a row trip the
     * breaker and hand the reader back (session degradation EXPERIMENTAL→HQ→STOCK). A page
     * that draws resets the count, so isolated failures never degrade the reader.
     */
    private val pageFailureBreaker = ViewerBackendPolicy.CircuitBreaker()

    /**
     * T6 wiring: the page state machine drives this viewer's page life cycle. Every overlay
     * transition goes through it, so failures are classified and retried by policy instead of
     * ad-hoc: transient (HTTP/NETWORK/UNKNOWN) reload from the loader while attempts last,
     * DECODE/STORAGE re-upload from the held stream, CANCELLED never retries on its own, and
     * the user's Retry always works.
     */
    private val pageMachine = ViewerPagePresentationController()

    private var surfaceJob: Job? = null

    /** Pages uploaded behind the current one; continuous viewers prefetch deeper. */
    protected open val preloadBehind: Int get() = PRELOAD_BEHIND

    /** Pages uploaded ahead of the current one; continuous viewers prefetch deeper. */
    protected open val preloadAhead: Int get() = PRELOAD_AHEAD

    /** Live page textures at once: the window, the current page and a page of slack. */
    protected open val cacheSize: Int get() = 1 + preloadAhead + preloadBehind + 1

    /** Runs when the current page changed, before the window re-anchors on it. */
    protected open fun onCurrentChanged() {}

    /** Runs at the end of every [setChapters], even when it kept the current page. */
    protected open fun onChaptersChanged() {}

    /** Runs at the end of every [updatePageWindow]: draw the surface from the page cache. */
    protected open fun onWindowChanged() {}

    /** Runs when [page]'s texture was stored, on its upload thread; draw it if it is on screen. */
    protected open fun onPageStored(page: ReaderPage) {}

    /** Runs first in [destroy]: cancel anything subclass-owned. */
    protected open fun onDestroyed() {}

    /**
     * Owns the render surface. WebGPU needs the raw Android window, so a [SurfaceView] beats a
     * TextureView here: a dedicated composited layer, no extra texture copy, and a well-defined
     * surfaceCreated/surfaceDestroyed lifecycle to bind GPU resource lifetimes to.
     */
    private val surfaceCallback = object : SurfaceHolder.Callback {
        override fun surfaceCreated(holder: SurfaceHolder) {
            surfaceReady = true
            surfaceBringUp = true
            surfaceJob?.cancel()
            surfaceJob = uploadScope.launch {
                if (destroyed) {
                    surfaceBringUp = false
                    return@launch
                }
                try {
                    // A recreation may arrive without a surfaceDestroyed: uploads and
                    // overlays of the previous environment must not land on the fresh one.
                    synchronized(gpuImages) {
                        uploadJobs.values.forEach { it.cancel() }
                        uploadJobs.clear()
                    }
                    cancelHiResJobs()
                    val staleOverlays = drainHiResOverlays()
                    if (staleOverlays.isNotEmpty()) {
                        staleOverlays.forEach { it.wrapper.destroyed = true }
                        withContext(NonCancellable) {
                            runCatching {
                                imageBackend.releaseRegionTiles(staleOverlays.map { it.tile })
                            }
                        }
                    }
                    val width = holder.surfaceFrame.width().coerceAtLeast(1)
                    val height = holder.surfaceFrame.height().coerceAtLeast(1)
                    imageBackend.start(holder.surface, width, height)
                    if (!surfaceReady || destroyed) {
                        // The surface died while bringing the environment up.
                        surfaceBringUp = false
                        imageBackend.stop()
                        return@launch
                    }
                    // Textures died with the previous environment: forget every page's state
                    // (in-flight decodes could have logged stale failures against it) and
                    // bring the pages around the current one onto the fresh one.
                    synchronized(gpuImages) {
                        gpuImages.clear()
                        pageFrameRefs.clear()
                    }
                    presentation.clear()
                    surfaceBringUp = false
                    updatePageWindow()
                    // A pulse that landed during bring-up left its pending flag set.
                    startHiResRefreshIfNeeded()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    surfaceBringUp = false
                    // Throwable, not Exception: the bring-up chain can throw LinkageErrors
                    // (UnsatisfiedLinkError and friends are Errors, not Exceptions — the very
                    // failure family that crashed the probe before it was hardened), and one
                    // escaping this coroutine would kill the reader instead of falling back.
                    logcat(LogPriority.ERROR, e) { "WebGPU surface bring-up failed" }
                    requestFallback()
                }
            }
        }

        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            imageBackend.resize(width, height)
        }

        override fun surfaceDestroyed(holder: SurfaceHolder) {
            surfaceReady = false
            surfaceBringUp = false
            surfaceJob?.cancel()
            cancelHiResJobs()
            synchronized(gpuImages) {
                // The textures died with the renderer about to stop; decodes still running
                // could only fail against it. Watchers go too: the next surfaceCreated
                // re-presents the window and a fresh watcher replays the loader state.
                gpuImages.clear()
                pageFrameRefs.clear()
                uploadJobs.values.forEach { it.cancel() }
                uploadJobs.clear()
                watchJobs.values.forEach { it.cancel() }
                watchJobs.clear()
            }
            // S1 doble piso: the loose overlay tiles are not page images — they go through
            // their own release before the environment drains (the pool keeps the device
            // alive, so a missed close would leak real GPU memory).
            val overlays = drainHiResOverlays()
            if (overlays.isNotEmpty()) {
                overlays.forEach { it.wrapper.destroyed = true }
                runCatching {
                    runBlocking { imageBackend.releaseRegionTiles(overlays.map { it.tile }) }
                }
            }
            // Synchronous: the renderer drains in-flight frames before this call returns,
            // so nothing touches the surface once Android releases it.
            imageBackend.stop()
        }
    }

    /**
     * The embedded surface, gated on the GLES runtime probe. [contentDescription] is what
     * TalkBack reads for the page: callers keep it in sync with their current page and its
     * presentation state.
     */
    @Composable
    protected fun SurfaceHost(modifier: Modifier, contentDescription: String) {
        LaunchedEffect(Unit) {
            // The GLES backend's own runtime gate (the WebGPU-era probe's successor): the
            // pure policy picks the backend, and a driver whose EGL cannot bring up a GLES 3
            // context hands the reader back — the fallback path stays armed.
            val backend = ExperimentalRendererPolicy.renderer()
            if (ExperimentalRendererPolicy.requiresRuntimeProbe(backend) && !GlesProbe.probe()) requestFallback()
        }
        // The surface clears to the reader's theme colour, never plain black: wherever a page
        // does not cover - gaps between pages, side padding, a page still uploading - the stock
        // viewers show the reader background, and a black clear read as black bars between
        // pages. Collected rather than read once so a theme change mid-read re-clears too.
        val general = activity.settingsViewModel.general
        LaunchedEffect(general) {
            general.collect { settings ->
                imageBackend.setBackgroundColor(activity.baseContext.readerBackgroundColor(settings.theme))
            }
        }
        AndroidView(
            modifier = modifier,
            factory = { context ->
                SurfaceView(context).apply { holder.addCallback(surfaceCallback) }
            },
            update = { view -> view.contentDescription = contentDescription },
            onRelease = { view -> view.holder.removeCallback(surfaceCallback) },
        )
    }

    /**
     * TalkBack text for the surface: which page is on it, and what state that page is in.
     */
    @Composable
    protected fun surfaceDescription(page: ReaderPage?): String {
        if (page == null) return ""
        return when (presentation[page]) {
            is PagePresentation.Failed -> stringResource(MR.strings.webgpu_surface_page_failed, page.number)
            is PagePresentation.Loading, is PagePresentation.Uploading -> stringResource(
                MR.strings.webgpu_surface_page_loading,
                page.number,
            )

            else -> stringResource(MR.strings.webgpu_surface_page, page.number)
        }
    }

    /**
     * Reacts to the reader's grayscale / inverted-color settings changing while the reader is
     * open: [onChange] re-pushes them into the renderer and redraws. The stock viewers receive
     * the same pair through [eu.kanade.tachiyomi.ui.reader.viewer.LocalPageColorFilter]; the
     * androidx viewers draw on a SurfaceView, so the transform happens in the renderer's shader
     * ([GlesSurfaceRenderer.setColorFilter]) instead.
     */
    @Composable
    protected fun ReaderColorFilterEffect(onChange: () -> Unit) {
        val prefs = activity.appGraph.readerPreferences
        LaunchedEffect(prefs) {
            launch {
                prefs.grayscale.changes().collect {
                    cachedGrayscale = null
                    onChange()
                }
            }
            launch {
                prefs.invertedColors.changes().collect {
                    cachedInvertedColors = null
                    onChange()
                }
            }
        }
    }

    /** Pushes the current grayscale/inverted settings into the renderer for the next frame. */
    protected fun applyColorFilter() {
        val prefs = activity.appGraph.readerPreferences
        val grayscale = cachedGrayscale ?: prefs.grayscale.get().also { cachedGrayscale = it }
        val inverted = cachedInvertedColors ?: prefs.invertedColors.get().also { cachedInvertedColors = it }
        imageBackend.setColorFilter(
            grayscale = if (grayscale) 1f else 0f,
            inverted = if (inverted) 1f else 0f,
        )
    }

    final override fun setChapters(chapters: ViewerChapters) {
        this.loadedChapters = chapters
        val pages = buildList {
            chapters.prevChapter?.let { addAll(it.pages.orEmpty()) }
            addAll(chapters.currChapter.pages.orEmpty())
            chapters.nextChapter?.let { addAll(it.pages.orEmpty()) }
        }
        // Re-setting the chapters must not move the reader (same as the stock viewers): keep
        // the current page when it survived the swap — a chapter crossing or a reload replaces
        // the ViewerChapters mid-read. Only anchor on the chapter's requestedPage (where the
        // loader records lastPageRead, so a partially read chapter resumes where it stopped)
        // when nothing shows yet or the page the reader was on is gone for good.
        val previous = current
        if (previous == null || pages.none { it === previous }) {
            val currPages = chapters.currChapter.pages
            current = if (currPages.isNullOrEmpty()) {
                null
            } else {
                currPages[min(chapters.currChapter.requestedPage, currPages.lastIndex)]
            }
        }
        if (current !== previous) onCurrentChanged()
        onChaptersChanged()
        updatePageWindow()
    }

    final override fun moveToPage(page: ReaderPage) {
        current = page
        onCurrentChanged()
        updatePageWindow()
    }

    final override fun destroy() {
        onDestroyed()
        // A29-02: unwire this viewer's hooks from the process singletons before anything
        // else — left wired, they retained this ReaderActivity (and this viewer) after
        // leaving the reader. Identity-guarded: a newer viewer's wire survives.
        S1Diag.detach(s1EnabledProvider)
        GpuDeviceObservatory.unwireDegradeToHq(degradeHook)
        destroyed = true
        surfaceReady = false
        surfaceBringUp = false
        surfaceJob?.cancel()
        uploadScope.cancel()
        // S1 doble piso: the loose overlay tiles are not page images — release them before
        // the environment drains, same reason as surfaceDestroyed (device-pool leak guard).
        val overlays = drainHiResOverlays()
        if (overlays.isNotEmpty()) {
            overlays.forEach { it.wrapper.destroyed = true }
            runCatching {
                runBlocking { imageBackend.releaseRegionTiles(overlays.map { it.tile }) }
            }
        }
        // Releases every page texture and the GPU environment itself; gpuImages only held
        // references into it, so nothing here needs an extra destroy pass.
        imageBackend.stop()
        synchronized(gpuImages) {
            gpuImages.clear()
            pageFrameRefs.clear()
            readingOrder.clear()
            watchJobs.clear()
            uploadJobs.clear()
        }
        presentation.clear()
        pageMachine.reset()
        loadedChapters = null
        current = null
    }

    /**
     * Dual unificado (paso 5): the policy kind of [page] from what the viewer knows of its
     * frame — the trusted header size first (the file's own dims, recorded at store time),
     * else the uploaded texture's dims, else NORMAL: a page still unknown pairs, and the
     * slot re-pairs when its aspect is learned. Both maps live under the [gpuImages]
     * monitor, so one lock reads both.
     */
    protected fun pageKind(page: ReaderPage): DualPageLayoutPolicy.PageKind {
        val size = synchronized(gpuImages) {
            pageFrameRefs[page] ?: gpuImages[page]?.let { FrameDecodeTrustPolicy.Size(it.width, it.height) }
        } ?: return DualPageLayoutPolicy.PageKind.NORMAL
        return DualPageLayoutPolicy.kindOf(size.width, size.height)
    }

    /**
     * Brings [page] onto the surface from wherever it is: pages already drawn (or failed and
     * waiting for a retry) are left alone, a page whose stream is [Page.State.Ready] is decoded
     * and uploaded, and anything earlier gets a watcher on the loader's status flow so the page
     * reaches the surface as soon as its bytes do — and its progress shows until then.
     */
    private fun presentPage(page: ReaderPage) {
        val handled = synchronized(gpuImages) {
            destroyed || page in gpuImages || presentation[page] is PagePresentation.Failed
        }
        if (handled) return
        watchLoader(page)
        when (page.status) {
            Page.State.Ready -> uploadPage(page)

            // A watcher that already survived a surface bring-up does not replay this page's
            // state until the loader changes it again; restore its progress overlay here.
            Page.State.DownloadImage -> if (presentation[page] == null) {
                presentation[page] = PagePresentation.Loading(page.progress)
            }

            else -> {}
        }
    }

    /**
     * Presents the pages around the current one, and reclaims what the new window leaves behind.
     * Pages of chapters the reader dropped lose their texture — destroyed here, since those
     * [ReaderPage]s never come back — while pages outside the window keep texture and overlay but
     * lose their watcher (a fresh one replays their loader state when they re-enter). In-flight
     * uploads are left to finish: [trimCache] reclaims their textures by distance, and a store
     * for a page the chapters dropped is rejected anyway.
     */
    protected fun updatePageWindow() {
        val chapters = this.loadedChapters ?: return
        val pages = buildList {
            chapters.prevChapter?.let { addAll(it.pages.orEmpty()) }
            addAll(chapters.currChapter.pages.orEmpty())
            chapters.nextChapter?.let { addAll(it.pages.orEmpty()) }
        }
        val anchor = pages.indexOfFirst { it === current }.takeIf { it >= 0 } ?: 0
        val windowRange = AndroidxWebGpuPageCachePolicy.window(anchor, pages.size, preloadBehind, preloadAhead)
        val window = if (windowRange.isEmpty()) {
            emptyList()
        } else {
            pages.subList(windowRange.first, windowRange.last + 1)
        }
        val released = mutableListOf<GlesSurfaceRenderer.PageImage>()
        val droppedPages = mutableSetOf<ReaderPage>()
        synchronized(gpuImages) {
            readingOrder.clear()
            pages.forEachIndexed { index, page -> readingOrder[page] = index }

            // Chapters the reader dropped: destroy their pages' textures, cancel their in-flight
            // decodes (the store below rejects their late results regardless).
            val textureIterator = gpuImages.entries.iterator()
            while (textureIterator.hasNext()) {
                val (page, image) = textureIterator.next()
                if (page !in pages) {
                    textureIterator.remove()
                    pageFrameRefs.remove(page)
                    presentation.remove(page)
                    released.add(image)
                    droppedPages.add(page)
                }
            }
            val uploadIterator = uploadJobs.entries.iterator()
            while (uploadIterator.hasNext()) {
                val (page, job) = uploadIterator.next()
                if (page !in pages) {
                    uploadIterator.remove()
                    job.cancel()
                    droppedPages.add(page)
                }
            }

            // A dropped page can hold an overlay or frame ref without a texture (trimmed
            // floor, release still in flight): sweep both maps for it as well.
            pageFrameRefs.keys.retainAll(pages.toSet())
            synchronized(hiResOverlays) {
                droppedPages.addAll(hiResOverlays.keys.filter { it !in pages })
            }

            // Pages outside the window: their texture and overlay stay, their watcher goes —
            // a fresh watcher replays their state when they re-enter.
            val watchIterator = watchJobs.entries.iterator()
            while (watchIterator.hasNext()) {
                val (page, job) = watchIterator.next()
                if (page !in window) {
                    watchIterator.remove()
                    job.cancel()
                }
            }
        }
        // destroy() drains through the WebGPU dispatcher, so it stays off the monitor.
        released.forEach(imageBackend::destroy)
        // Dropped pages lose their loose overlay with their texture; a late overlay
        // decode for one is rejected at insertion (its floor image is gone).
        if (droppedPages.isNotEmpty()) {
            uploadScope.launch { releaseHiResOverlays(droppedPages) }
        }
        // The visible page presents before its neighbors: it paints first while they queue
        // behind the preload gate instead of racing it for CPU and GPU bandwidth.
        val anchorPage = current
        window.filter { it === anchorPage }.forEach(::presentPage)
        window.filter { it !== anchorPage }.forEach(::presentPage)
        trimCache()
        onWindowChanged()
    }

    /**
     * Keeps [cacheSize] page textures alive: past it, the page farthest from the current one in
     * reading order — never the current page itself — loses its texture and overlay, and
     * re-decodes from its stream when the reader walks back to it.
     */
    private fun trimCache() {
        val evicted: List<Pair<ReaderPage, GlesSurfaceRenderer.PageImage>>
        synchronized(gpuImages) {
            evicted = if (destroyed) {
                emptyList()
            } else {
                buildList {
                    while (gpuImages.size > cacheSize) {
                        val reference = current
                        val refIndex = reference?.let { readingOrder[it] } ?: 0
                        val victim = AndroidxWebGpuPageCachePolicy.victim(
                            gpuImages.keys,
                            readingOrder,
                            reference,
                            refIndex,
                        ) ?: break
                        val image = gpuImages.remove(victim) ?: break
                        pageFrameRefs.remove(victim)
                        presentation.remove(victim)
                        add(victim to image)
                    }
                }
            }
        }
        // destroy() drains through the WebGPU dispatcher, so it stays off the monitor.
        evicted.forEach { imageBackend.destroy(it.second) }
        // S1 doble piso: an evicted page's loose overlay goes with its floor textures.
        if (evicted.isNotEmpty()) {
            val victims = evicted.map { it.first }.toSet()
            uploadScope.launch { releaseHiResOverlays(victims) }
        }
    }

    /**
     * One watcher per page, reacting to the loader's status flow: pre-download states and
     * [Page.State.DownloadImage] show the page as loading (its download progress when there is
     * one), [Page.State.Ready] uploads the stream that just became available, and
     * [Page.State.Error] turns into the error overlay.
     */
    private fun watchLoader(page: ReaderPage) {
        synchronized(gpuImages) {
            if (destroyed || watchJobs[page]?.isActive == true) return
            watchJobs[page] = uploadScope.launch {
                try {
                    // Stock holders ask the loader for their page on bind (PagerPageHolder and
                    // WebtoonPageHolder both call loadPage, the HQ viewer follows them), and
                    // that call is what drives the loader's rolling chunk chain forward. Without
                    // it nothing ever re-triggers online downloads past the loader's initial
                    // batch, so watched pages would sit in Queue forever, spinning. Safe to
                    // repeat: launchLoadOnce dedupes in-flight pages, and recycled loaders are
                    // skipped (ArchivePageLoader.loadPage throws on them).
                    try {
                        val loader = page.chapter.pageLoader
                        if (loader != null && !loader.isRecycled) loader.loadPage(page)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        logcat(LogPriority.WARN, e) { "loadPage request failed for page ${page.number}" }
                    }
                    val progressJob = launch {
                        page.progressFlow.collect { value ->
                            pageMachine.progress(page, value, presentation)
                        }
                    }
                    try {
                        page.statusFlow.takeWhile { status ->
                            when (status) {
                                Page.State.Queue, Page.State.LoadPage -> {
                                    pageMachine.start(page, presentation)
                                    true
                                }

                                Page.State.DownloadImage -> {
                                    pageMachine.progress(page, page.progress, presentation)
                                    true
                                }

                                Page.State.Ready -> {
                                    uploadPage(page)
                                    false
                                }

                                is Page.State.Error -> {
                                    pageMachine.failed(page, status.error, presentation)
                                    if (pageFailureBreaker.onPageFailure()) requestFallback()
                                    false
                                }
                            }
                        }.collect { }
                    } finally {
                        progressJob.cancel()
                    }
                } finally {
                    synchronized(gpuImages) {
                        if (watchJobs[page] === coroutineContext[Job]) watchJobs.remove(page)
                    }
                }
            }
        }
    }

    /**
     * Stock trackers ask the reader to preload the next chapter once the reported page is within
     * the last few of the current one (WebtoonPageTracker.onPageSelected: fewer than 5 pages
     * left), so its page list is ready and reading flows past the chapter end. The androidx
     * viewers carry no transition items to make that request — without this hook, on connections
     * where loading ahead is not allowed the next chapter is never fetched and the strip
     * dead-ends on the last page. [ReaderViewModel.preload] skips loaded/loading chapters, so
     * repeat calls while flipping through those pages are cheap.
     */
    protected fun maybePreloadNextChapter(page: ReaderPage) {
        val chapters = loadedChapters ?: return
        val nextChapter = chapters.nextChapter ?: return
        if (page.chapter !== chapters.currChapter) return
        val pages = chapters.currChapter.pages ?: return
        if (pages.size - page.number < NEXT_CHAPTER_PRELOAD_PAGES) {
            activity.requestPreloadChapter(nextChapter)
        }
    }

    /**
     * Decodes [page]'s stream and uploads the first full frame; one upload per page at a time.
     * The in-flight page shows as loading, a stored one as drawn, and a failure as the error
     * overlay. Without a running environment there is nothing to upload onto — surfaceCreated
     * presents the window again once it brings the renderer up.
     */
    private fun uploadPage(page: ReaderPage) {
        synchronized(gpuImages) {
            if (
                destroyed ||
                surfaceBringUp ||
                !imageBackend.isRunning ||
                page in gpuImages ||
                uploadJobs[page]?.isActive == true
            ) {
                return
            }
            uploadJobs[page] = uploadScope.launch {
                try {
                    presentation[page] = PagePresentation.Uploading
                    decodePage(page)
                } catch (e: CancellationException) {
                    // Chapter switch, surface teardown or viewer rebuild: not an error.
                    // Marking it failed would block re-presentation on the next surface.
                    throw e
                } catch (e: Throwable) {
                    // Throwable, not Exception: a linkage/native Error must not leave the
                    // page in Uploading forever. A failure from a cancelled job or a dead
                    // surface is stale — the fresh surface re-presents and re-decodes.
                    if (coroutineContext.isActive && surfaceReady && !destroyed) {
                        logcat(LogPriority.ERROR, e) { "uploadPage: page ${page.number}: ${e.message}" }
                        pageMachine.failed(page, e, presentation)
                        if (pageFailureBreaker.onPageFailure()) requestFallback()
                    }
                } finally {
                    synchronized(gpuImages) {
                        if (uploadJobs[page] === coroutineContext[Job]) uploadJobs.remove(page)
                    }
                }
            }
        }
    }

    /**
     * Routes a page's decode through the priority split: the page the reader is looking at
     * decodes right away, every other page in the window waits on [preloadGate] so background
     * fills run one at a time and never steal the visible page's CPU or GPU bandwidth.
     */
    private suspend fun decodePage(page: ReaderPage) {
        if (page === current) {
            decodeFromStream(page)
        } else {
            preloadGate.withPermit { decodeFromStream(page) }
        }
    }

    private suspend fun decodeFromStream(page: ReaderPage) {
        val input = page.stream?.invoke()
            ?: throw IllegalStateException("Page ${page.number} has no stream to decode")
        decodeAndUpload(page, input)
    }

    /**
     * The error overlay's Retry. A page the loader failed on goes back to its loader — its
     * watcher uploads the fresh stream as soon as it is [Page.State.Ready] again — while a page
     * that only failed to decode still has its stream and is simply uploaded from scratch.
     */
    fun retryPageLoad(page: ReaderPage) {
        val route = synchronized(gpuImages) {
            when {
                destroyed -> null

                else -> {
                    // The user's Retry: the machine marks the page loading again whatever the
                    // failure reason was, and its policy route tells us where to go from there.
                    pageMachine.manualRetry(page, presentation)
                    pageMachine.routeForRetry(page)
                }
            }
        }
        when (route) {
            // The loader failed this page: its retry re-runs the chain and the watcher uploads
            // the fresh stream as soon as it is Ready again.
            ViewerPageStateMachine.RetryDecision.RELOAD_FROM_LOADER -> {
                if (page.status is Page.State.Error) {
                    page.chapter.pageLoader?.retryPage(page)
                } else {
                    // Not a loader failure (or the loader never saw it): re-present so the
                    // watcher or upload path picks the page up again.
                    presentPage(page)
                }
            }

            // The stream is already in hand: upload from scratch without touching the loader.
            ViewerPageStateMachine.RetryDecision.REUPLOAD -> uploadPage(page)

            // No route (page was not failed): just present its current state.
            else -> presentPage(page)
        }
    }

    /**
     * Decodes [input] and uploads the first full frame's image into the page cache.
     *
     * S1 (orden 2026-12-04 + enmienda v3): every frame is checked against the decoder's own
     * header parse before the placement trusts it. The HQ viewer hands the same decoder a
     * full 800x49740 strip on the same device, so a tall page the decode reports SHORT is
     * a degraded decode — and placing it as delivered is the Fallo F signature: the whole
     * strip squeezed into the viewport. A frame that does not match the header (or an
     * [ImageDecoder.OutOfMemoryException]: the frame does not fit the decoder's budget) is
     * re-decoded with the decoder's native proportional subsampling ([ImageDecoder.decode]
     * with sampleSize 2…32 — the HQ contract: legible at a lower resolution, never a
     * squeezed aspect). Big pages and every divergence leave the three values in logcat:
     * the file's real dimensions (independent header parse), the decoder-reported ones
     * (header and decoded frame), and the ones the placement uses.
     *
     * S1 ciclo 2 (orden 2026-12-04 «busca y aplica soluciones + toma en cuenta el repo
     * base de mihon»): the trust's reference is now the FILE's own header — the
     * independent parse [ImageHeaderDimensionsPolicy] documents as "the ground truth the
     * trust check is measured against" — not the decoder's own, which ciclo 1 used: a
     * decoder that caps its header hands over a matching capped frame and the trust passes
     * (the squished page). Past the sample ceiling, and on an OutOfMemoryException at it,
     * a frame that kept the reference's aspect ([FrameDecodeTrustPolicy.acceptsDeliveredFrame])
     * is still accepted as delivered, but anything else — the Fallo F signature — is
     * NEVER placed: the page goes to [storeProportionalFallback], a BitmapFactory decode
     * with a proportional inSampleSize (the lesson of upstream mihon's PR #3190, closed
     * unmerged: route the tall page away from the path that cannot hold it).
     * Only if the fallback fails too does the delivered frame stand (never worse than
     * today). Normal pages (frame == file header) keep the exact same path, bit for bit.
     */
    private suspend fun decodeAndUpload(page: ReaderPage, input: InputStream) {
        input.use { stream ->
            val dec = ImageDecoder.open(stream)
            try {
                val realDimensions = readRealHeaderDimensions(page)
                // S1 ciclo 2: the reference is the file's own header when it parses (the
                // EXIF quarter turn is allowed in the match below); a header this parser
                // cannot read (AVIF, HEIF, JXL, JP2…) keeps the decoder's own, as in ciclo 1.
                val refWidth = realDimensions?.width ?: dec.width
                val refHeight = realDimensions?.height ?: dec.height
                // S1 ciclo 3 (orden 2026-12-05, Paso 4): a page that needs more than one GPU
                // tile decodes REGION BY REGION when the decoder's own header is consistent
                // with the file's — each tile's band decodes alone via the decoder's
                // `decode(region, sampleSize)`, so the page never exists as one huge full-frame
                // buffer in CPU memory (the 800x49740 repro is 159MB of ARGB at sample 1).
                // The region's output rectangle is the contract, so a squashed band cannot
                // reach the placement: it fails loud (the error overlay, retryable). A decoder
                // header that disagrees with the file's stays on the full-frame route below,
                // where the file's header remains the trust reference (PR #59's ladder).
                val deviceLimit = imageBackend.maxTextureDimension()
                // S1 ciclo 5 (orden + ENMIENDA v1): the region route's bands are planned at
                // the HQ's EFFECTIVE ceiling — the real device limit capped at 4096 (the
                // default ca.mpreg's WebGpuRenderer slices and DRAWS these pages with; the
                // uncapped 800x16384 bands were created but never drawn on this device).
                // The device's real limit stays the reference: this line still reads it,
                // the S1DIAG line logs it, and the per-band guard + full-frame route are
                // untouched.
                //
                // S1 RUTA B (orden del usuario 2026-12-05 «kill-switch de la ruta por
                // regiones + garantía de 1 tesela», encrucijada §4.3 predefinida del
                // ciclo 5, V6 = NO OK con ancla — volcados S1DIAG 2026-12-04 22:26/22:55
                // sobre fork.52: 25/25 bandas «texture ok», colocación correcta, CERO
                // errores, NEGRO persiste; solo lo full-frame de 1 tesela dibuja) →
                // P2 (ORDEN COMPLEMENTARIA §1, Prioridad 2 «kill-switch por modo", tras
                // V8 OK y el cierre de Fallo H): la ruta por regiones NO se planificaba
                // JAMÁS en los modos VERTICALES — allí vivía el negro (B2).
                //
                // CALIDAD TOTAL (fork.66) retiró el kill-switch en TODOS los modos sobre
                // la teoría «el bug multi-tesela vivía en androidx.webgpu» — y la ronda de
                // dispositivo del 2026-12-09 la FALSÓ: en fork.66 (GLES) los gigantes
                // webtoon subieron 24/24 bandas «texture ok» y quedaron NEGROS mientras
                // los full-frames de 1 tesela dibujaban en la MISMA sesión (volcado
                // 2026-12-08 18:32) — el draw multi-tesela está muerto en los verticales
                // de este dispositivo a través de DOS backends.
                //
                // CICLO LIVE (reporte de dispositivo del 2026-12-09 «las grandes quedan
                // en negro»): el kill-switch vuelve, ahora UNIVERSAL — ningún modo
                // planifica la ruta por regiones para GUARDAR la página; los gigantes
                // cabalgan el piso blando de 1 tesela RUTA B (visible, jamás negra) y su
                // resolución nativa la entrega la capa hi-res LIVE ([TallPageHiResPolicy]
                // — la MISMA maquinaria de regiones, en la única forma probada en el
                // dispositivo: UNA tesela, cortada a la ventana de lectura). Este es el
                // ÚNICO cable del kill-switch, otra vez por policy.
                val regionRouteKilled = RegionDecodePolicy.routeKilled(navigation)
                val bandCeiling = DeviceTextureLimitPolicy.regionBandCeiling(deviceLimit)
                val tiles = if (regionRouteKilled) {
                    emptyList()
                } else {
                    RegionDecodePolicy.tilesFor(
                        frameWidth = dec.width,
                        frameHeight = dec.height,
                        maxTextureDimension = bandCeiling,
                    )
                }
                val byRegions = !regionRouteKilled &&
                    RegionDecodePolicy.shouldDecodeByRegion(tiles, realDimensions, dec.width, dec.height)
                // S1 RUTA B (§1.3) + CICLO LIVE: la línea de ruta trae el MODO (mode=) — el
                // volcado debe leerse coherente por modo: desde el 2026-12-09 TODOS los
                // modos leen route=full-frame (kill-switch RUTA B) tiles=1.
                S1Diag.record {
                    val mode = RegionDecodePolicy.modeLabel(navigation)
                    if (regionRouteKilled) {
                        "p${page.number} mode=$mode route=full-frame (kill-switch RUTA B) tiles=1 " +
                            "file=${realDimensions?.let { "${it.width}x${it.height}" } ?: "unparsed"} " +
                            "dec=${dec.width}x${dec.height} deviceLimit=$deviceLimit"
                    } else {
                        val route = if (byRegions) "region" else "full-frame"
                        "p${page.number} mode=$mode decode route=$route tiles=${tiles.size} " +
                            "file=${realDimensions?.let { "${it.width}x${it.height}" } ?: "unparsed"} " +
                            "dec=${dec.width}x${dec.height} deviceLimit=$deviceLimit bandCeiling=$bandCeiling"
                    }
                }
                if (byRegions) {
                    if (decodeAndUploadByRegions(page, dec, tiles, deviceLimit)) return
                    // S1 ciclo 3, never worse than fork.49: the region route aborted — the
                    // decoder misbehaved on region decodes (a non-proportional band, or out
                    // of memory even at the sample ceiling). The full-frame loop below is
                    // fork.49's own ladder with its BitmapFactory fallback: the page falls
                    // back to exactly today's behavior instead of a loud error.
                    S1Diag.record { "p${page.number} region route aborted; full-frame route takes over" }
                }
                var sample = 0
                while (true) {
                    val frame = try {
                        if (sample == 0) decodeFullFrame(dec) else dec.decode(sampleSize = sample)
                    } catch (e: ImageDecoder.OutOfMemoryException) {
                        val retry = FrameDecodeTrustPolicy.nextSample(sample)
                        if (retry == null) {
                            logDecodeDimensions(
                                page,
                                dec,
                                realDimensions,
                                null,
                                LogPriority.ERROR,
                            ) { "decode ran out of memory even sampled x$sample; proportional fallback decode" }
                            if (!storeProportionalFallback(page, refWidth, refHeight, deviceLimit)) throw e
                            return
                        }
                        logDecodeDimensions(
                            page,
                            dec,
                            realDimensions,
                            null,
                            LogPriority.WARN,
                        ) { "decode ran out of memory; re-decoding sampled x$retry" }
                        sample = retry
                        continue
                    }
                    // The frame the placement will use, unless the trust loop replaces it.
                    val expected = FrameDecodeTrustPolicy.expectedSampledSize(refWidth, refHeight, sample)
                    val trusted = expected != null && FrameDecodeTrustPolicy.frameMatchesHeader(
                        headerWidth = expected.width,
                        headerHeight = expected.height,
                        frameWidth = frame.width,
                        frameHeight = frame.height,
                    )
                    if (trusted) {
                        // S1 RUTA B (orden §1.2): the single-tile guarantee — [I] §0: the
                        // only drawing path PROVEN on this device is the 1-tile full-frame
                        // (p1/p4/p5 draw in every dump while no region band ever has). A
                        // trusted frame that exceeds ONE texture in any dimension is never
                        // placed (that is the multi-tile draw that never draws): the
                        // ladder jumps to the first proportional rung whose EXPECTED size
                        // fits one texture — the device's REAL limit, spec floor 8192 if
                        // unreadable — the aspect intact (the rung is proportional). No
                        // rung fits → today's conduct: the error state, retryable — never
                        // worse, never multi-tile.
                        // P2 (ORDEN COMPLEMENTARIA §1, kill-switch por modo): the guarantee
                        // lives ONLY where RUTA B lives — the vertical modes (where the
                        // fork.52 black pages lived). The horizontal pager keeps its
                        // fork.52 native conduct: a giant trusted frame places as decoded
                        // (it drew PERFECT there — [V usuario B2]).
                        if (singleTileGuarantee &&
                            !SingleTileFramePolicy.fitsOneTexture(frame.width, frame.height, deviceLimit)
                        ) {
                            val rung = SingleTileFramePolicy.sampleRungFor(refWidth, refHeight, deviceLimit)
                            if (rung == null || rung <= sample) {
                                logDecodeDimensions(
                                    page,
                                    dec,
                                    realDimensions,
                                    frame,
                                    LogPriority.ERROR,
                                ) {
                                    "trusted frame ${frame.width}x${frame.height} exceeds one texture " +
                                        "(device limit $deviceLimit) and no proportional rung fits; error state"
                                }
                                throw IllegalStateException(
                                    "RUTA B single-tile: frame ${frame.width}x${frame.height} " +
                                        "exceeds one texture even sampled x$sample",
                                )
                            }
                            // S1 RUTA B (§1.3): la línea de decisión de la garantía —
                            // qué frame se descartó y a qué peldaño proporcional saltó.
                            S1Diag.record {
                                val expected = FrameDecodeTrustPolicy.expectedSampledSize(refWidth, refHeight, rung)
                                "p${page.number} frame ${frame.width}x${frame.height} > 1 texture → " +
                                    "sample=$rung → ${expected?.let { "${it.width}x${it.height}" } ?: "?"} " +
                                    "(RUTA B single-tile)"
                            }
                            logDecodeDimensions(
                                page,
                                dec,
                                realDimensions,
                                frame,
                                LogPriority.WARN,
                            ) {
                                "trusted frame ${frame.width}x${frame.height} exceeds one texture; " +
                                    "re-decoding sampled x$rung (RUTA B single-tile)"
                            }
                            frame.use { }
                            sample = rung
                            continue
                        }
                        if (isBigPage(dec, realDimensions)) {
                            logDecodeDimensions(
                                page,
                                dec,
                                realDimensions,
                                frame,
                                LogPriority.INFO,
                            ) { "big page decoded; placement uses the frame's dimensions" }
                        }
                        S1Diag.record {
                            "p${page.number} full-frame trusted frame=${frame.width}x${frame.height} sample=$sample"
                        }
                        frame.use { full -> storeDecoded(page, full, refWidth, refHeight) }
                        return
                    }
                    val retry = FrameDecodeTrustPolicy.nextSample(sample)
                    if (retry == null) {
                        val proportional = FrameDecodeTrustPolicy.acceptsDeliveredFrame(
                            referenceWidth = refWidth,
                            referenceHeight = refHeight,
                            frameWidth = frame.width,
                            frameHeight = frame.height,
                        )
                        if (proportional) {
                            // S1 RUTA B (§1.2): a delivered frame that exceeds one texture
                            // is never placed either — the proportional BitmapFactory
                            // fallback (which now starts at a one-texture rung) takes it;
                            // only if that fails too does the error state arrive. Never
                            // multi-tile.
                            // P2 (§1): only where RUTA B lives (the vertical modes) — the
                            // horizontal pager keeps fork.52's conduct (place as delivered).
                            if (singleTileGuarantee &&
                                !SingleTileFramePolicy.fitsOneTexture(frame.width, frame.height, deviceLimit)
                            ) {
                                logDecodeDimensions(
                                    page,
                                    dec,
                                    realDimensions,
                                    frame,
                                    LogPriority.ERROR,
                                ) {
                                    "delivered frame ${frame.width}x${frame.height} exceeds one texture; " +
                                        "proportional fallback decode (RUTA B single-tile)"
                                }
                                frame.use { }
                                if (!storeProportionalFallback(page, refWidth, refHeight, deviceLimit)) {
                                    throw IllegalStateException(
                                        "RUTA B single-tile: delivered frame ${frame.width}x${frame.height} " +
                                            "exceeds one texture and the fallback cannot fit it either",
                                    )
                                }
                                return
                            }
                            logDecodeDimensions(
                                page,
                                dec,
                                realDimensions,
                                frame,
                                LogPriority.ERROR,
                            ) { "frame does not match the header even sampled x$sample; accepting it as delivered" }
                            S1Diag.record {
                                "p${page.number} full-frame accepted-as-delivered frame=${frame.width}x${frame.height}"
                            }
                            frame.use { full -> storeDecoded(page, full, refWidth, refHeight) }
                            return
                        }
                        // S1 ciclo 2: a non-proportional frame is the Fallo F signature — the
                        // whole strip squeezed into the viewport. It is never placed: the
                        // page goes to the proportional fallback decode, and only if that
                        // fails too does the delivered frame stand (never worse than today).
                        logDecodeDimensions(
                            page,
                            dec,
                            realDimensions,
                            frame,
                            LogPriority.ERROR,
                        ) { "frame NOT proportional even sampled x$sample; proportional fallback decode" }
                        frame.use { full ->
                            if (!storeProportionalFallback(page, refWidth, refHeight, deviceLimit)) {
                                // P2 (§1): the RUTA B single-tile guard lives only in the
                                // vertical modes — the horizontal pager keeps fork.52's
                                // conduct: the delivered frame stands when the fallback
                                // fails (never worse than fork.52).
                                if (singleTileGuarantee &&
                                    !SingleTileFramePolicy.fitsOneTexture(full.width, full.height, deviceLimit)
                                ) {
                                    // S1 RUTA B (§1.2): the last resort may not place a
                                    // frame over one texture either — that is the
                                    // multi-tile draw that never draws; the error state
                                    // (retryable) is better than a black page.
                                    throw IllegalStateException(
                                        "RUTA B single-tile: the delivered frame ${full.width}x${full.height} " +
                                            "does not fit one texture; error state",
                                    )
                                }
                                storeDecoded(page, full, refWidth, refHeight)
                            }
                        }
                        return
                    }
                    logDecodeDimensions(
                        page,
                        dec,
                        realDimensions,
                        frame,
                        LogPriority.WARN,
                    ) { "frame does not match the header; re-decoding sampled x$retry" }
                    frame.use { }
                    sample = retry
                }
            } finally {
                dec.close()
            }
        }
    }

    /**
     * S1 ciclo 3 (orden 2026-12-05, Paso 4): the region route for tall pages. Each GPU tile's
     * band decodes ALONE through the per-band trust ladder ([decodeRegionBand]) and uploads
     * right away, so at most one band's pixels (26-52MB for the 800x49740 repro, not the
     * 159MB full frame) is alive in CPU memory at any moment. The placement is unchanged:
     * the assembled [GlesSurfaceRenderer.PageImage] carries the same full-frame
     * dimensions and the same tile rectangles the full-frame route plans, so the paged fit
     * ([LongStripFitPolicy]) and the continuous layout place it exactly as before.
     *
     * Returns false when the decoder misbehaves on REGION decodes (a band that never matches
     * its rectangle, or out of memory even sampled): the caller then takes the full-frame
     * route — fork.49's own ladder and BitmapFactory fallback — so the region route is never
     * worse than today, only lighter.
     *
     * S1 ciclo 4 (orden 2026-12-05 §2.3, kill-switch): the GPU phase too — a band's texture
     * upload or the tile assembly failing hands the page to the same full-frame exit instead
     * of the error overlay. The absolute criterion is what is SEEN: a visible page is never
     * left black by an aborted region route.
     */
    private suspend fun decodeAndUploadByRegions(
        page: ReaderPage,
        dec: ImageDecoder,
        tiles: List<GpuTilePlanPolicy.Tile>,
        deviceLimit: Int,
    ): Boolean {
        val uploaded = ArrayList<GlesSurfaceRenderer.PageTile>(tiles.size)
        try {
            for (tile in tiles) {
                val band = decodeRegionBand(page, dec, tile) ?: return false
                band.use {
                    val uploadedTile = try {
                        imageBackend.uploadRegionTile(tile, it.image, it.width, it.height)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        // S1 ciclo 4 kill-switch: the band's GPU upload failed — the page
                        // falls to the full-frame route (fork.49's own ladder + BitmapFactory
                        // fallback), never to the error overlay, never black.
                        S1Diag.record {
                            "p${page.number} region band ${tile.width}x${tile.height} texture failed " +
                                "(${e.message}); device limit $deviceLimit — full-frame route takes over"
                        }
                        logcat(LogPriority.WARN, e) {
                            "page ${page.number}: region band ${tile.width}x${tile.height} texture upload " +
                                "failed; the full-frame route takes over"
                        }
                        return false
                    }
                    uploaded.add(uploadedTile)
                    S1Diag.record {
                        "p${page.number} region band ${tile.width}x${tile.height} -> ${it.width}x${it.height} " +
                            "at ${tile.sourceX},${tile.sourceY} (${uploaded.size}/${tiles.size}) " +
                            "texture ok, device limit $deviceLimit"
                    }
                }
            }
            if (isBigPage(dec, null)) {
                logcat(LogPriority.INFO) {
                    "page ${page.number}: tall page ${dec.width}x${dec.height} decoded by regions " +
                        "(${tiles.size} tiles) — the full frame never sat in memory"
                }
            }
            val assembled = try {
                imageBackend.createPageFromTiles(dec.width, dec.height, uploaded)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // S1 ciclo 4 kill-switch: the same exit for the assembly — createPageFromTiles
                // closed the tiles it rejected, the finally below releases the rest.
                S1Diag.record {
                    "p${page.number} region assembly failed (${e.message}); device limit $deviceLimit " +
                        "— full-frame route takes over"
                }
                logcat(LogPriority.WARN, e) {
                    "page ${page.number}: region tile assembly failed; the full-frame route takes over"
                }
                return false
            }
            storeImage(
                page,
                assembled,
                // The region route's own gate guarantees the decoder header matches the
                // file's (headerConsistent), so the decoder's oriented dims ARE the
                // reference this assembly was decoded from.
                FrameDecodeTrustPolicy.Size(dec.width, dec.height),
            )
            // Ownership moved to the page.
            uploaded.clear()
            return true
        } finally {
            if (uploaded.isNotEmpty()) imageBackend.releaseRegionTiles(uploaded)
        }
    }

    /**
     * S1 ciclo 3: one tile band through the per-band trust ladder — the same decisions the
     * full-frame loop applies to a whole page, applied to the band's rectangle: exact at
     * sample 1, re-decoded proportionally on an OutOfMemoryException or a mismatch, a
     * proportional-but-different band accepted at the sample ceiling (the HQ contract: the
     * placement maps the smaller texture over the band's whole source rectangle). Anything
     * else — a NON-proportional band, or memory out even sampled — returns null: the Fallo F
     * signature never reaches the placement on this route, and the caller falls back to
     * the full-frame route (fork.49's own ladder + BitmapFactory), never worse than today.
     */
    private fun decodeRegionBand(
        page: ReaderPage,
        dec: ImageDecoder,
        tile: GpuTilePlanPolicy.Tile,
    ): ImageDecoder.Frame? {
        val region = Rect(tile.sourceX, tile.sourceY, tile.sourceX + tile.width, tile.sourceY + tile.height)
        var sample = 1
        while (true) {
            val frame = try {
                dec.decode(region = region, sampleSize = sample)
            } catch (e: ImageDecoder.OutOfMemoryException) {
                val retry = FrameDecodeTrustPolicy.nextSample(sample)
                if (retry == null) {
                    logcat(LogPriority.WARN) {
                        "page ${page.number}: region ${tile.width}x${tile.height} ran out of memory " +
                            "even sampled x$sample; the full-frame route takes over"
                    }
                    return null
                }
                logcat(LogPriority.WARN) {
                    "page ${page.number}: region ${tile.width}x${tile.height} ran out of memory; " +
                        "re-decoding sampled x$retry"
                }
                sample = retry
                continue
            }
            val expected = FrameDecodeTrustPolicy.expectedSampledSize(tile.width, tile.height, sample)
            if (expected != null && FrameDecodeTrustPolicy.frameMatchesHeader(
                    headerWidth = expected.width,
                    headerHeight = expected.height,
                    frameWidth = frame.width,
                    frameHeight = frame.height,
                )
            ) {
                return frame
            }
            val retry = FrameDecodeTrustPolicy.nextSample(sample)
            val gotWidth = frame.width
            val gotHeight = frame.height
            if (retry == null) {
                val proportional = FrameDecodeTrustPolicy.acceptsDeliveredFrame(
                    referenceWidth = tile.width,
                    referenceHeight = tile.height,
                    frameWidth = gotWidth,
                    frameHeight = gotHeight,
                )
                if (proportional) {
                    logcat(LogPriority.WARN) {
                        "page ${page.number}: region ${tile.width}x${tile.height} kept the aspect but " +
                            "not the size (${gotWidth}x$gotHeight) at sample x$sample; uploading as delivered"
                    }
                    return frame
                }
                frame.use { }
                logcat(LogPriority.WARN) {
                    "page ${page.number}: region ${tile.width}x${tile.height} came back " +
                        "${gotWidth}x$gotHeight (not proportional) at sample x$sample; " +
                        "the full-frame route takes over"
                }
                return null
            }
            logcat(LogPriority.WARN) {
                "page ${page.number}: region ${tile.width}x${tile.height} mismatched (${gotWidth}x$gotHeight, " +
                    "expected ${expected?.width}x${expected?.height}); re-decoding sampled x$retry"
            }
            frame.use { }
            sample = retry
        }
    }

    /** The pre-S1 full-frame decode: consume progressive steps until the whole frame. */
    private suspend fun decodeFullFrame(dec: ImageDecoder): ImageDecoder.Frame {
        var frame = dec.decodeNext()
        var partials = 0
        while (frame.partial) {
            frame.use { }
            // A decoder that never completes must not spin here forever, and a
            // cancelled upload stops between steps instead of decoding to the end.
            if (++partials > MAX_PARTIAL_FRAMES) {
                error("page decode stayed partial after $MAX_PARTIAL_FRAMES steps")
            }
            currentCoroutineContext().ensureActive()
            frame = dec.decodeNext()
        }
        return frame
    }

    /**
     * Uploads the decoded frame and stores it as the page's image, exactly as before S1 —
     * with the decode's own reference ([refWidth]/[refHeight]) recorded for the live
     * layer (CICLO LIVE ciclo 2): the stored image can be a proportional SAMPLE of the
     * reference (the single-tile guarantee), and only the reference still knows the
     * page's real size.
     */
    private suspend fun storeDecoded(
        page: ReaderPage,
        full: ImageDecoder.Frame,
        refWidth: Int,
        refHeight: Int,
    ) {
        storeImage(
            page,
            imageBackend.createFromImage(full.image, full.width, full.height),
            FrameDecodeTrustPolicy.Size(refWidth, refHeight),
        )
    }

    /**
     * S1 ciclo 2: the page's last resort, and the answer upstream mihon's PR #3190
     * proposed (closed unmerged) for tall webtoons exceeding the hardware's limits
     * (decode the page with BitmapFactory instead of the path that cannot hold it) — a
     * [BitmapFactory] decode with a proportional inSampleSize, so the page can never
     * enter the placement with a destroyed aspect however the native decoder behaves at
     * runtime. The starting sample fits the policy's page budget (the stock strips path's
     * own MAX_PAGE_BYTES philosophy); a runtime OutOfMemoryError doubles it, like the
     * native loop. Returns false when even this cannot decode the file — the caller then
     * keeps today's behavior (the delivered frame, or the original error).
     *
     * S1 RUTA B (orden 2026-12-05 §1.2): the fallback is inside the single-tile
     * guarantee too — it starts at a rung that fits BOTH the pixel budget and ONE
     * texture, and a delivered bitmap over one texture steps the rung (or returns
     * false: the error state, never a multi-tile draw).
     */
    private suspend fun storeProportionalFallback(
        page: ReaderPage,
        refWidth: Int,
        refHeight: Int,
        deviceLimit: Int,
    ): Boolean {
        val boundsStream = try {
            page.stream?.invoke()
        } catch (_: Exception) {
            null
        }
        if (boundsStream == null) {
            logcat(LogPriority.ERROR) { "page ${page.number}: proportional fallback has no stream to decode" }
            return false
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        boundsStream.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            logcat(LogPriority.ERROR) {
                "page ${page.number}: proportional fallback cannot read the file's bounds"
            }
            return false
        }
        // P2 (§1): the fallback's start rung follows the mode — RUTA B's one-texture rung
        // only where RUTA B lives; the horizontal pager keeps fork.52's pixel-budget start
        // (it drew PERFECT there — [V usuario B2]).
        var sample = SingleTileFramePolicy.fallbackStartSample(
            boundsWidth = bounds.outWidth,
            boundsHeight = bounds.outHeight,
            deviceLimit = deviceLimit,
            singleTileGuarantee = singleTileGuarantee,
        )
        while (true) {
            val stream = try {
                page.stream?.invoke()
            } catch (_: Exception) {
                null
            } ?: return false
            val bitmap = try {
                stream.use {
                    BitmapFactory.decodeStream(
                        it,
                        null,
                        BitmapFactory.Options().apply { inSampleSize = sample },
                    )
                }
            } catch (e: OutOfMemoryError) {
                val retry = FrameDecodeTrustPolicy.nextSample(sample)
                if (retry == null) {
                    logcat(LogPriority.ERROR, e) {
                        "page ${page.number}: proportional fallback out of memory even sampled x$sample"
                    }
                    return false
                }
                logcat(LogPriority.WARN) {
                    "page ${page.number}: proportional fallback out of memory; re-decoding sampled x$retry"
                }
                sample = retry
                continue
            }
            if (bitmap == null) {
                logcat(LogPriority.ERROR) {
                    "page ${page.number}: proportional fallback cannot decode the file sampled x$sample"
                }
                return false
            }
            // S1 RUTA B (§1.2): the delivered bitmap must fit ONE texture too — a
            // BitmapFactory rounding that lands over the limit steps the rung; past the
            // ceiling the fallback gives up (false), and the caller's error state wins —
            // never a multi-tile draw.
            // P2 (§1): only where RUTA B lives (the vertical modes) — the horizontal pager
            // keeps fork.52's conduct: the bitmap places as delivered.
            if (singleTileGuarantee &&
                !SingleTileFramePolicy.fitsOneTexture(bitmap.width, bitmap.height, deviceLimit)
            ) {
                val retry = FrameDecodeTrustPolicy.nextSample(sample)
                if (retry == null) {
                    logcat(LogPriority.ERROR) {
                        "page ${page.number}: proportional fallback bitmap ${bitmap.width}x${bitmap.height} " +
                            "still exceeds one texture even sampled x$sample"
                    }
                    bitmap.recycle()
                    return false
                }
                logcat(LogPriority.WARN) {
                    "page ${page.number}: proportional fallback bitmap ${bitmap.width}x${bitmap.height} " +
                        "exceeds one texture; re-decoding sampled x$retry"
                }
                bitmap.recycle()
                sample = retry
                continue
            }
            logcat(LogPriority.WARN) {
                "page ${page.number}: proportional fallback decode (BitmapFactory inSampleSize x$sample) — " +
                    "real ${refWidth}x$refHeight, placed ${bitmap.width}x${bitmap.height}"
            }
            S1Diag.record {
                "p${page.number} BitmapFactory fallback ref=${refWidth}x$refHeight " +
                    "placed=${bitmap.width}x${bitmap.height} sample=$sample"
            }
            try {
                storeImage(
                    page,
                    imageBackend.createFromBitmap(bitmap),
                    // The fallback's whole contract: a proportional inSampleSize decode OF
                    // the reference — the reference is what it was decoded from.
                    FrameDecodeTrustPolicy.Size(refWidth, refHeight),
                )
            } finally {
                bitmap.recycle()
            }
            return true
        }
    }

    /**
     * Stores [image] as the page's own and reports it — the exit both decode engines share.
     * [reference] is the FILE frame the decode started from (CICLO LIVE ciclo 2: the
     * stored image can be a proportional sample of it — the single-tile guarantee — and
     * the live layer's candidate check and region geometry need the REAL size).
     */
    private suspend fun storeImage(
        page: ReaderPage,
        image: GlesSurfaceRenderer.PageImage,
        reference: FrameDecodeTrustPolicy.Size,
    ) {
        var rejected: GlesSurfaceRenderer.PageImage? = null
        var replaced: GlesSurfaceRenderer.PageImage? = null
        // A decode that ignored its cancellation (surface teardown, dropped chapter)
        // must not store onto the fresh surface.
        val stale = !currentCoroutineContext().isActive
        val stored = synchronized(gpuImages) {
            when {
                // Torn down, surface rebuilding, or the chapters swapped while this
                // page decoded and it is gone for good: reject the upload.
                destroyed || surfaceBringUp || stale || readingOrder[page] == null -> {
                    rejected = image
                    false
                }

                imageBackend.isDestroyed(image) -> false

                else -> {
                    replaced = gpuImages.put(page, image)
                    pageFrameRefs[page] = reference
                    pageMachine.ready(page, presentation)
                    pageFailureBreaker.onPageSuccess()
                    true
                }
            }
        }
        // destroy() drains through the WebGPU dispatcher: keep that blocking wait
        // off the gpuImages monitor, like trimCache does.
        rejected?.let(imageBackend::destroy)
        // The overwritten image's texture dies with the swap, never leaks.
        replaced?.takeIf { it !== image }?.let(imageBackend::destroy)
        if (stored) {
            // S1 doble piso: the (re)stored image replaces the frame the overlay was cut
            // from — the stale overlay goes, the (possibly new) floor decides next settle.
            releaseHiResOverlays(setOf(page))
            onPageStored(page)
            trimCache()
        }
    }

    /**
     * S1: the file's own dimensions, parsed independently of the decoder — the "real" value
     * of the three the log shows. The page's stream factory re-opens the file, so the
     * decoder's own stream is not touched; a stream that will not open parses as null (the
     * decode's own failure surfaces it right after).
     */
    private fun readRealHeaderDimensions(page: ReaderPage): ImageHeaderDimensionsPolicy.Dimensions? {
        val bytes = ByteArray(HEADER_PARSE_BYTES)
        val length = try {
            val stream = page.stream?.invoke() ?: return null
            stream.use {
                var total = 0
                while (total < bytes.size) {
                    val read = it.read(bytes, total, bytes.size - total)
                    if (read < 0) break
                    total += read
                }
                total
            }
        } catch (_: Exception) {
            return null
        }
        return ImageHeaderDimensionsPolicy.parse(bytes, length)
    }

    /** S1: a page big enough that its decode is worth a line in logcat on success too. */
    private fun isBigPage(
        dec: ImageDecoder,
        real: ImageHeaderDimensionsPolicy.Dimensions?,
    ): Boolean {
        val realMax = maxOf(real?.width ?: 0, real?.height ?: 0)
        return maxOf(dec.width, dec.height, realMax) > BIG_PAGE_DIMENSION
    }

    /**
     * S1 (enmienda v3): the three values, one line — the file's real dimensions, the
     * decoder-reported ones (header and decoded frame), and the frame the placement would
     * use (null: the decode threw). The exact divergence IS the cause, visible in logcat.
     */
    private inline fun logDecodeDimensions(
        page: ReaderPage,
        dec: ImageDecoder,
        real: ImageHeaderDimensionsPolicy.Dimensions?,
        frame: ImageDecoder.Frame?,
        priority: LogPriority,
        note: () -> String,
    ) {
        logcat(priority) {
            val realText = real?.let { "${it.width}x${it.height}" } ?: "unparsed"
            val frameText = frame?.let { "${it.width}x${it.height}" } ?: "none"
            "page ${page.number}: ${note()} — real $realText, decoder header ${dec.width}x${dec.height}, frame $frameText"
        }
    }

    /**
     * One-shot handoff to the reader: rebuild on the viewer the flag-less path would have picked.
     * Fires when this viewer decides it cannot draw (probe failed or the surface bring-up threw),
     * whichever thread that surfaces on — [ReaderActivity.requestAndroidxWebGpuFallback] hops to
     * the main thread itself.
     */
    private fun requestFallback() {
        if (!fallbackRequested.compareAndSet(false, true)) return
        logcat(LogPriority.WARN) { "EXPERIMENTAL (GLES) viewer cannot draw; falling back to the HQ/stock viewer" }
        activity.requestAndroidxWebGpuFallback(this)
    }
}
