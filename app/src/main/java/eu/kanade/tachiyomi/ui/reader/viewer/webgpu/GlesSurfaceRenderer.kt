package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import android.graphics.Bitmap
import android.opengl.EGL14
import android.opengl.GLES30
import android.view.Surface
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean

/** The frame's drawable quad budget — PARAMS_SLOTS of the WebGPU era, kept as the law it became
 * (S1 ciclo 5 ENMIENDA v1: 16; the paged/continuous placement policies enforce the same). */
private const val PARAMS_SLOTS = 16

/** GL_EXT_texture_filter_anisotropic — not in the GLES30 constants. */
private const val GL_TEXTURE_MAX_ANISOTROPY_EXT = 0x84FE

/** The same extension's device maximum query. */
private const val GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT = 0x84FF

/**
 * Renders reader pages onto an Android [Surface] with native OpenGL ES 3 — the alternative to
 * WebGPU the user ordered (2026-12-08: «busca una alternativa a webgpu y métela en ese visor,
 * debe entregar la misma o mayor calidad que WebGPU»), a drop-in successor of
 * AndroidxWebGpuSurfaceRenderer: the SAME public surface (nested [PageImage]/[PageTile]/
 * [PageDraw], the same setters, the same lifecycle and the same placement via the pure
 * policies [PagedPagePlacement] / [GpuTilePlanPolicy] / [ContinuousTileSelectionPolicy]), so
 * the EXPERIMENTAL viewers (paged + continuous, all four modes) keep every behavior the five
 * fix cycles earned — tiling, region bands, the double floor, zoom, the page cache — on a
 * backend the platform guarantees instead of an alpha WebGPU runtime.
 *
 * Threading: GL is single-threaded by discipline — every GPU call runs inside
 * [GlesEnvironment.execute] on the pool's one GL thread ([GlesContextPool], the Fallo H
 * lesson: one context for the session, one window surface per environment). [stop] blocks
 * until in-flight frames have drained, which makes it safe to call from
 * `SurfaceHolder.Callback.surfaceDestroyed` before Android releases the surface. Frames are
 * paced by [frameLoop]: at most one draw per display frame however many [requestRender]
 * calls arrived, and none at all while nothing is dirty.
 *
 * Quality tiers ([GlesTextureQualityPolicy]): not-minified draws are bit-for-bit the
 * WebGPU-era bilinear; a genuinely minified draw generates the texture's mipmap chain and
 * filters trilinear, and an anisotropic-capable device sharpens oblique sampling — the
 * «misma o mayor calidad» contract, with the superiority only ever engaging past 1.25
 * texels per pixel.
 */
class GlesSurfaceRenderer : GpuImageBackend<GlesSurfaceRenderer.PageImage> {

    /**
     * A page image living in GPU memory; [destroyed] flips when [destroy] releases the tiles.
     *
     * Fallo E (T-E) heritage: frames taller/wider than the device's texture ceiling are
     * stored as several tiles (one texture each, ordered top-to-bottom, left-to-right);
     * [tiles] has exactly one entry for normal pages. [width]/[height] stay the FULL frame
     * size: placement math never changes.
     */
    class PageImage internal constructor(
        internal val tiles: List<PageTile>,
        val width: Int,
        val height: Int,
    ) {
        /**
         * CALIDAD TOTAL (orden del usuario 2026-12-09): whether this image is stored as
         * SEVERAL tiles — a region-route page already drawn at full resolution. The hi-res
         * rest floor reads it to skip pages that need no re-render (only a RUTA B
         * fallback page, single-tile over the limit, is soft).
         */
        val isTiled: Boolean get() = tiles.size > 1

        @Volatile
        internal var destroyed = false
    }

    /**
     * One GPU texture covering the [sourceY, sourceY+height) band (and X band) of a frame.
     * [texture] is the GL texture name.
     */
    class PageTile internal constructor(
        internal val texture: Int,
        internal val sourceX: Int,
        internal val sourceY: Int,
        internal val width: Int,
        internal val height: Int,
        /** The texture's own size: the source rect's when the band decoded unsampled, a
         *  smaller one when the region decode had to sample (proportionally). The placement
         *  always samples the whole texture over the tile's source rectangle. */
        internal val textureWidth: Int = width,
        internal val textureHeight: Int = height,
        /** Set once this texture's mipmap chain was generated — the lazy quality upgrade. */
        internal var mipmapped: Boolean = false,
        /** Context generation that created [texture]; the name is dead in any other. */
        internal val contextGeneration: Int = 0,
    ) {
        /** Claimed by the first deleter; GL names get recycled, so never delete twice. */
        internal val textureClaimed = AtomicBoolean(false)
    }

    /**
     * One page quad the next frame draws, placed by the viewer: NDC half-extents and center
     * offset. The continuous viewer places every visible page this way; the paged viewer keeps
     * the single-page [setPage] path, which computes the same thing from its transform.
     */
    class PageDraw internal constructor(
        internal val image: PageImage,
        internal val scaleX: Float,
        internal val scaleY: Float,
        internal val offsetX: Float,
        internal val offsetY: Float,
    )

    private val lock = Any()

    private var environment: GlesEnvironment? = null

    /** Last environment, kept so loose tiles can still be released after [stop]. */
    @Volatile
    private var lastEnvironment: GlesEnvironment? = null

    /** Bumped by every start claim and every stop; a start that loses the race aborts. */
    private var lifecycleEpoch = 0

    /** Serializes concurrent starts; [stop] deliberately does not take it. */
    private val startMutex = Mutex()

    private var program = 0

    /** Generation [program] was built on (GL thread only); -1 = none. */
    private var programGeneration = -1

    /** Set as soon as a stop begins; kills uploads and frames that race the teardown. */
    @Volatile
    private var stopped = true

    /** Latest configured surface size, readable from any thread (viewers lay pages out with it). */
    @Volatile
    var surfaceWidthPx: Int = 1
        private set

    @Volatile
    var surfaceHeightPx: Int = 1
        private set

    /**
     * The device's real texture ceiling, cached per environment — the decode side plans its
     * region bands against it (the S1 ciclo 4 lesson: the REAL limit, never a claim).
     */
    @Volatile
    private var cachedMaxTextureDimension: Int? = null

    // Only touched from the pool's single GL thread.
    private var surfaceWidth = 1
    private var surfaceHeight = 1
    private var hasAnisotropy = false
    private var maxAnisotropy = 0

    /** Images alive on the current environment; all released by [stop] (they die with the context). */
    private val liveImages = LinkedHashSet<PageImage>()

    private var renderScope = CoroutineScope(SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)
    private val renderMutex = Mutex()

    /**
     * Anything changed since the last frame, however many requestRender calls said so - the
     * coalescing flag of the frame loop below.
     */
    private val renderDirty = AtomicBoolean(false)

    /** Wakes the frame loop when there is nothing to draw; buffered, so no send races the dirty check. */
    private val renderWake = Channel<Unit>(Channel.CONFLATED)

    /** The frame loop's scope: Main dispatcher + the Choreographer frame clock. */
    private var pacingScope: CoroutineScope? = null

    /** The running frame loop, if any; cancelled by [stop] and restarted by [start]. */
    private var frameLoopJob: Job? = null

    /**
     * The draw the loop launched, if one is still in flight; while it runs the loop holds the
     * dirty flag for the next frame instead of piling stale renders onto the GL thread.
     */
    @Volatile
    private var drawingJob: Job? = null

    /** The page the next frame draws; null clears the surface. */
    @Volatile
    private var currentPage: PageImage? = null

    /** The pages the next frame draws when the continuous viewer has placed some; wins over [currentPage]. */
    @Volatile
    private var placedPages: List<PageDraw> = emptyList()

    /**
     * S1 doble piso: the paged route's hi-res rest overlay — a page-shaped [PageImage]
     * wrapper around the loose region tile the viewer uploaded at rest. It draws AFTER the
     * page's own quads (painter's order) with the SAME transform, so it lands exactly over
     * its source rectangle; the safe floor always stays underneath. Null → today's frame.
     */
    @Volatile
    private var pagedOverlay: PageImage? = null

    /** Sets the paged route's hi-res rest overlay (null clears); the next frame draws it on top. */
    fun setPagedOverlay(overlay: PageImage?) {
        pagedOverlay = overlay
        requestRender()
    }

    /** Page zoom applied to the drawn page; 1 shows the whole page aspect-fitted. */
    @Volatile
    private var pageZoom = 1f

    /** Page pan in surface pixels (y down); clamped per frame so a zoomed page fills the view. */
    @Volatile
    private var pagePanX = 0f

    @Volatile
    private var pagePanY = 0f

    /** Grayscale amount (0-1) the fragment shader mixes toward luminance. */
    @Volatile
    private var colorGrayscale = 0f

    /** Invert amount (0-1) the fragment shader flips colors by. */
    @Volatile
    private var colorInvert = 0f

    /**
     * The colour the surface clears to wherever a page does not cover - gaps between pages,
     * side padding, a page still uploading. Opaque ARGB, the reader's theme colour.
     */
    @Volatile
    private var backgroundColor = 0xFF000000.toInt()

    /** Sets the clear colour for the next frame and redraws; see [backgroundColor]. */
    fun setBackgroundColor(argb: Int) {
        if (backgroundColor == argb) return
        backgroundColor = argb
        requestRender()
    }

    val isRunning: Boolean
        get() = synchronized(lock) { environment != null }

    /** True while [environment] is still the live one; stale jobs of a torn-down one no-op. */
    private fun isCurrent(
        environment: GlesEnvironment,
    ): Boolean = synchronized(lock) { this.environment === environment }

    /** Sets the page drawn by the next frame (`null` clears the surface). */
    fun setPage(image: PageImage?) {
        currentPage = image
        // Fallo F ciclo 2: setPage is the PAGED route's setter, and placedPages (the
        // continuous route's) wins over currentPage in the next frame — a stale placed
        // list would silently shadow the paged page. Clear it so the route that pushed
        // last owns the frame.
        placedPages = emptyList()
    }

    /**
     * Sets the zoom and pan the next frame draws [currentPage] with. [panX]/[panY] are surface
     * pixels (y down, Compose coordinates as-is); the frame clamps them so a zoomed page keeps
     * filling the viewport and a page fitting it cannot be panned at all.
     */
    fun setTransform(zoom: Float, panX: Float, panY: Float) {
        pageZoom = zoom
        pagePanX = panX
        pagePanY = panY
    }

    /**
     * Sets the pages the next frame draws, each already placed in NDC by its viewer; drawn in
     * order, page quads never overlap. An empty list falls back to the single-page [setPage] path.
     */
    fun setPages(pages: List<PageDraw>) {
        placedPages = pages
    }

    /**
     * Sets the color transform every drawn page gets: [grayscale] and [inverted] mix amounts in
     * [0, 1] (the stock reader passes booleans, so 0/1 from the viewers). Applied per fragment
     * in the shader — a SurfaceView cannot take a Compose [android.graphics.ColorFilter], which
     * is why the experimental viewers lost the reader's grayscale/inverted settings until now.
     */
    fun setColorFilter(grayscale: Float, inverted: Float) {
        colorGrayscale = grayscale.coerceIn(0f, 1f)
        colorInvert = inverted.coerceIn(0f, 1f)
    }

    /**
     * Brings up the GL environment bound to [surface], configured for [width] x [height], and
     * creates the pipeline the frames use. Replaces any environment still running.
     */
    suspend fun start(surface: Surface, width: Int, height: Int) = startMutex.withLock {
        if (isRunning) stop()
        // Claim an epoch: a stop() during bring-up bumps it, and this start then aborts
        // instead of resurrecting a renderer on a released surface.
        val epoch = synchronized(lock) {
            stopped = true
            ++lifecycleEpoch
        }
        // The Fallo H lesson lives in the pool: the context is session-scoped, only this
        // environment's window surface is new.
        val environment = GlesContextPool.acquire(surface)
        lastEnvironment = environment
        var maxTextureDimension = GpuTilePlanPolicy.SPEC_DEFAULT_TEXTURE_DIMENSION_2D
        try {
            environment.execute {
                environment.ensureCurrent()
                surfaceWidth = width.coerceAtLeast(1)
                surfaceHeight = height.coerceAtLeast(1)
                surfaceWidthPx = surfaceWidth
                surfaceHeightPx = surfaceHeight

                val extensions = GLES30.glGetString(GLES30.GL_EXTENSIONS) ?: ""
                hasAnisotropy = extensions.contains("GL_EXT_texture_filter_anisotropic")
                maxAnisotropy = if (hasAnisotropy) {
                    val out = IntArray(1)
                    GLES30.glGetIntegerv(GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT, out, 0)
                    out[0]
                } else {
                    0
                }

                val maxTexture = IntArray(1)
                GLES30.glGetIntegerv(GLES30.GL_MAX_TEXTURE_SIZE, maxTexture, 0)
                maxTextureDimension = DeviceTextureLimitPolicy.slicingCeiling(deviceLimit = maxTexture[0])

                buildProgram(environment)

                GLES30.glViewport(0, 0, surfaceWidth, surfaceHeight)
                GLES30.glDisable(GLES30.GL_BLEND)
                GLES30.glDisable(GLES30.GL_DITHER)
                GLES30.glClearColor(
                    ((backgroundColor shr 16) and 0xFF) / 255f,
                    ((backgroundColor shr 8) and 0xFF) / 255f,
                    (backgroundColor and 0xFF) / 255f,
                    1f,
                )
                GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
                checkGlError("start")
                environment.present()
            }
        } catch (e: Throwable) {
            releaseEnvironment(environment)
            // A stop during bring-up already decided the outcome: stay down quietly
            // (the caller's surface-died check handles it) instead of triggering fallback.
            if (synchronized(lock) { epoch != lifecycleEpoch }) return@withLock
            throw e
        }
        val installed = synchronized(lock) {
            if (epoch != lifecycleEpoch) {
                false
            } else {
                stopped = false
                this.environment = environment
                cachedMaxTextureDimension = maxTextureDimension
                renderScope = CoroutineScope(SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)
                startFrameLoop()
                true
            }
        }
        if (!installed) releaseEnvironment(environment)
    }

    /** Releases a never-installed environment's program and surface; GL-thread safe. */
    private fun releaseEnvironment(environment: GlesEnvironment) {
        runCatching {
            runBlocking {
                environment.execute {
                    if (environment.makeCurrentForRelease()) releaseProgram(environment)
                }
            }
        }
        environment.close()
    }

    /** Starts the paced frame loop on [pacingScope]; callers hold [lock]. */
    private fun startFrameLoop() {
        val scope = pacingScope?.takeIf { it.isActive }
            ?: CoroutineScope(SupervisorJob() + kotlinx.coroutines.Dispatchers.Main + choreographerFrameClock)
                .also { pacingScope = it }
        frameLoopJob?.cancel()
        frameLoopJob = scope.launch { frameLoop() }
    }

    /** Reconfigures the surface for a new size and redraws the current page. */
    fun resize(width: Int, height: Int) {
        val environment = synchronized(lock) { this.environment } ?: return
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        renderScope.launch {
            renderMutex.withLock {
                environment.execute {
                    if (stopped || !isCurrent(environment)) return@execute
                    environment.ensureCurrent()
                    surfaceWidth = w
                    surfaceHeight = h
                    surfaceWidthPx = w
                    surfaceHeightPx = h
                    GLES30.glViewport(0, 0, w, h)
                    drawFrame(environment)
                }
            }
        }
    }

    /**
     * Schedules a frame of the current page state (or a clear when none) onto the surface:
     * marks the frame loop's dirty flag and wakes it. Nothing renders inline here - every
     * request between frames coalesces into the loop's single draw, so a scroll tick, a
     * gesture step and a page upload all land in one frame instead of one GPU render each.
     */
    fun requestRender() {
        if (synchronized(lock) { environment } == null) return
        renderDirty.set(true)
        renderWake.trySend(Unit)
    }

    /**
     * Draws at most one frame per display frame, for as long as anything is dirty.
     *
     * This is the frame discipline the WebGPU-era renderer ran with, inherited from the stock
     * viewers: invalidations only mark [renderDirty], the loop draws at most one frame per
     * vsync however many requests arrived, parks on [renderWake] while clean (no
     * Choreographer ticks, no GPU work, nothing to heat the phone while idle), and a draw
     * still in flight holds the dirty flag for the next frame.
     */
    private suspend fun frameLoop() = coroutineScope {
        while (true) {
            choreographerFrameClock.withFrameNanos { }
            if (drawingJob?.isActive == true) continue
            if (!renderDirty.getAndSet(false)) {
                renderWake.receive()
                continue
            }
            // Drop the wake this frame's request left, or going idle costs a spurious frame.
            renderWake.tryReceive()
            val environment = synchronized(lock) { this@GlesSurfaceRenderer.environment } ?: break
            drawingJob = renderScope.launch {
                renderMutex.withLock {
                    environment.execute {
                        if (stopped || !isCurrent(environment)) return@execute
                        drawFrame(environment)
                    }
                }
            }
        }
    }

    /**
     * Tears the environment down synchronously: queued frames drain on the GL thread first,
     * then every GPU resource is released. Idempotent; safe to call from the main thread (it
     * only returns once nothing touches the GPU or the surface anymore).
     */
    fun stop() {
        val environment: GlesEnvironment
        val toRelease: List<PageImage>
        synchronized(lock) {
            // Always bump: a start still bringing up must lose even if nothing is installed.
            lifecycleEpoch++
            stopped = true
            val current = this.environment ?: return
            environment = current
            this.environment = null
            toRelease = liveImages.toList()
            liveImages.clear()
            toRelease.forEach { it.destroyed = true }
            renderScope.cancel()
            renderScope = CoroutineScope(SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)
            frameLoopJob = null
            drawingJob = null
            pacingScope?.cancel()
            pacingScope = null
            cachedMaxTextureDimension = null
        }
        runBlocking {
            environment.execute {
                runCatching {
                    val tiles = toRelease.flatMap { it.tiles }
                    if (environment.makeCurrentForRelease()) {
                        deleteTiles(tiles, environment)
                        releaseProgram(environment)
                    } else {
                        // Names already dead with their context; burn the claims so a
                        // later delete cannot hit recycled names in a new context.
                        claimTiles(tiles)
                    }
                }.onFailure { e ->
                    logcat(LogPriority.WARN, e) { "GLES teardown failed" }
                }
            }
        }
        GpuDeviceObservatory.onEnvReleased()
        // The Fallo H lifecycle: this releases ONLY this environment's window surface — the
        // pooled context (with its display, config, pbuffer and GL thread) stays for the
        // next environment.
        environment.close()
    }

    /**
     * S1 ciclo 4 (port del mecanismo del HQ): the REAL limit of the device that actually
     * exists — GL_MAX_TEXTURE_SIZE, read from the live context — cached per environment (reset
     * by [stop]); the decode side plans its region bands against it. The spec default when the
     * renderer is down (no decode runs then anyway) and when the read itself fails (the floor
     * every device must support).
     */
    suspend fun maxTextureDimension(): Int {
        cachedMaxTextureDimension?.let { return it }
        val environment = synchronized(lock) { this.environment }
            ?: return GpuTilePlanPolicy.SPEC_DEFAULT_TEXTURE_DIMENSION_2D
        val value = environment.execute {
            runCatching {
                environment.ensureCurrent()
                val out = IntArray(1)
                GLES30.glGetIntegerv(GLES30.GL_MAX_TEXTURE_SIZE, out, 0)
                DeviceTextureLimitPolicy.slicingCeiling(deviceLimit = out[0])
            }.getOrNull()
        } ?: return GpuTilePlanPolicy.SPEC_DEFAULT_TEXTURE_DIMENSION_2D
        // Never cache a value read from an environment that died during the read.
        synchronized(lock) {
            if (this.environment === environment && !stopped) cachedMaxTextureDimension = value
        }
        return value
    }

    override fun isDestroyed(image: PageImage): Boolean = image.destroyed

    override fun destroy(image: PageImage) {
        val environment = synchronized(lock) {
            if (image.destroyed) return
            image.destroyed = true
            // Absent from liveImages: already released or owned by a torn-down environment
            // (stop already claimed its tiles).
            if (!liveImages.remove(image)) return
            this.environment ?: lastEnvironment
        }
        if (environment == null) {
            claimTiles(image.tiles)
            return
        }
        // On the GL dispatcher directly, not renderScope: stop() cancels renderScope and
        // would silently drop this delete, leaking textures in the pooled context.
        CoroutineScope(environment.dispatcher).launch {
            runCatching { releaseTiles(image.tiles, environment) }
        }
    }

    override fun invalidate(image: PageImage) {
        if (!image.destroyed) requestRender()
    }

    override suspend fun createFromBitmap(bitmap: Bitmap): PageImage {
        val pixels = if (bitmap.config == Bitmap.Config.ARGB_8888) {
            bitmap
        } else {
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
        }
        val buffer = ByteBuffer.allocateDirect(pixels.byteCount).order(ByteOrder.nativeOrder())
        pixels.copyPixelsToBuffer(buffer)
        buffer.rewind()
        return createFromImage(buffer, pixels.width, pixels.height)
    }

    override suspend fun createFromImage(image: ByteBuffer, width: Int, height: Int): PageImage {
        if (width <= 0 || height <= 0) {
            throw IllegalArgumentException("Invalid frame size ${width}x$height")
        }
        val environment = synchronized(lock) { this.environment }
            ?: throw IllegalStateException("GLES renderer is not running")
        return environment.execute {
            if (stopped || !isCurrent(environment)) {
                throw IllegalStateException("GLES renderer stopped during upload")
            }
            environment.ensureCurrent()
            // Fallo E (T-E) heritage: the device's real texture ceiling decides the tiling.
            val maxDimension = cachedMaxTextureDimension
                ?: DeviceTextureLimitPolicy.slicingCeiling(deviceLimit = readMaxTextureSize())
            val plan = GpuTilePlanPolicy.planTiles(width = width, height = height, maxDimension = maxDimension)
            if (plan.isEmpty()) {
                throw IllegalArgumentException("Invalid frame size ${width}x$height")
            }
            // Fallo F ciclo 2: a page whose tile plan exceeds one frame's drawable quad
            // budget fails LOUD here — the page's error overlay, with this message — instead
            // of the paged draw path silently truncating the tail tiles.
            require(plan.size <= PARAMS_SLOTS) {
                "Page ${width}x$height needs ${plan.size} tiles (device ceiling $maxDimension) " +
                    "but one frame draws at most $PARAMS_SLOTS"
            }
            val created = ArrayList<PageTile>(plan.size)
            try {
                plan.forEach { tile ->
                    val texture = createTileTexture(tile.width, tile.height)
                    // Register before uploading: a failed upload must not orphan the name.
                    created.add(
                        PageTile(
                            texture = texture,
                            sourceX = tile.sourceX,
                            sourceY = tile.sourceY,
                            width = tile.width,
                            height = tile.height,
                            contextGeneration = environment.contextGeneration,
                        ),
                    )
                    uploadTilePixels(texture, image, width, height, tile)
                }
            } catch (e: Throwable) {
                releaseTiles(created, environment)
                throw e
            }
            try {
                assemblePage(environment, created, width, height)
            } catch (e: Throwable) {
                // Stop-race rejection: the registry refused the page, so its tiles die here —
                // the caller never saw them (the WebGPU-era contract, kept).
                releaseTiles(created, environment)
                throw e
            }
        }
    }

    /**
     * S1 ciclo 3 (region route): uploads ONE tile band's own decoded pixels to a texture of
     * exactly [pixelWidth]x[pixelHeight] — the band decoded alone via the decoder's
     * `decode(region, sampleSize)`, so the full frame never exists in CPU memory. [tile] is
     * the band's SOURCE rectangle in the page's frame (the placement maps the texture over it
     * whole, however small the sample shrank the pixels); the texture's size may legitimately
     * be smaller than the source rectangle when the band decoded proportionally sampled (OOM
     * ladder). [pixels] is only read here — the caller may close the band's frame as soon as
     * this returns.
     */
    suspend fun uploadRegionTile(
        tile: GpuTilePlanPolicy.Tile,
        pixels: ByteBuffer,
        pixelWidth: Int,
        pixelHeight: Int,
    ): PageTile {
        val environment = synchronized(lock) { this.environment }
            ?: throw IllegalStateException("GLES renderer is not running")
        return environment.execute {
            if (stopped || !isCurrent(environment)) {
                throw IllegalStateException("GLES renderer stopped during upload")
            }
            environment.ensureCurrent()
            // The band's guard reads the REAL device limit too — the same ceiling the plan
            // sliced at, so a band that passed the plan always passes its guard.
            val maxDimension = cachedMaxTextureDimension
                ?: DeviceTextureLimitPolicy.slicingCeiling(deviceLimit = readMaxTextureSize())
            require(pixelWidth in 1..maxDimension && pixelHeight in 1..maxDimension) {
                "Region tile ${pixelWidth}x$pixelHeight exceeds the device texture ceiling $maxDimension"
            }
            val texture = createTileTexture(pixelWidth, pixelHeight)
            try {
                uploadTileBufferPixels(texture, pixels, pixelWidth, pixelHeight)
                PageTile(
                    texture,
                    tile.sourceX,
                    tile.sourceY,
                    tile.width,
                    tile.height,
                    pixelWidth,
                    pixelHeight,
                    contextGeneration = environment.contextGeneration,
                )
            } catch (e: Throwable) {
                if (environment.makeCurrentForRelease()) deleteTextures(intArrayOf(texture))
                throw e
            }
        }
    }

    /**
     * S1 ciclo 3 (region route): assembles the page image from tiles already uploaded by
     * [uploadRegionTile], with the same acceptance createFromImage applies (the live-image
     * registry and its stop-race rejection — rejected tiles are released here, like
     * createFromImage releases its own on rejection).
     */
    suspend fun createPageFromTiles(frameWidth: Int, frameHeight: Int, tiles: List<PageTile>): PageImage {
        if (frameWidth <= 0 || frameHeight <= 0 || tiles.isEmpty()) {
            throw IllegalArgumentException("Invalid frame size ${frameWidth}x$frameHeight")
        }
        require(tiles.size <= PARAMS_SLOTS) {
            "Page ${frameWidth}x$frameHeight needs ${tiles.size} tiles but one frame draws at most $PARAMS_SLOTS"
        }
        val environment = synchronized(lock) { this.environment }
            ?: throw IllegalStateException("GLES renderer is not running")
        return environment.execute {
            if (stopped || !isCurrent(environment)) {
                releaseTiles(tiles, environment)
                throw IllegalStateException("GLES renderer stopped during upload")
            }
            try {
                assemblePage(environment, tiles, frameWidth, frameHeight)
            } catch (e: Throwable) {
                // Stop-race rejection: the tiles die here. The caller's finally releases
                // them again, but each tile's claim makes the second delete a no-op —
                // GL names are recycled, so a real second delete could kill a new texture.
                releaseTiles(tiles, environment)
                throw e
            }
        }
    }

    /**
     * S1 ciclo 3 (region route): releases the tiles of an abandoned build — a band that
     * failed mid-way. Already-assembled pages go through [destroy]; this is the loose-tile
     * exit (fire-and-forget on the GL thread, same as destroy releases per-image tiles).
     */
    suspend fun releaseRegionTiles(tiles: List<PageTile>) {
        if (tiles.isEmpty()) return
        val environment = synchronized(lock) { this.environment } ?: lastEnvironment
        if (environment == null) {
            claimTiles(tiles)
            return
        }
        environment.execute {
            runCatching { releaseTiles(tiles, environment) }
        }
    }

    /**
     * The live-image registry's acceptance — the same stop-race rejection createFromImage
     * applies; rejected tiles are released by the caller (both call sites close them).
     */
    private fun assemblePage(
        environment: GlesEnvironment,
        tiles: List<PageTile>,
        frameWidth: Int,
        frameHeight: Int,
    ): PageImage {
        val page = PageImage(tiles, frameWidth, frameHeight)
        val accepted = synchronized(lock) {
            if (stopped || this.environment !== environment) {
                false
            } else {
                liveImages.add(page)
                true
            }
        }
        if (!accepted) {
            throw IllegalStateException("GLES renderer stopped during upload")
        }
        return page
    }

    // ------------------------------------------------------------------
    // GL plumbing — everything below runs on the pool's single GL thread.
    // ------------------------------------------------------------------

    /** Compiles and links the two-shader pipeline; stores [program] and its uniform locations. */
    private fun buildProgram(environment: GlesEnvironment) {
        releaseProgram(environment)
        var vertex = 0
        var fragment = 0
        var linked = 0
        try {
            vertex = compileShader(GLES30.GL_VERTEX_SHADER, GlesShaders.VERTEX_SHADER)
            fragment = compileShader(GLES30.GL_FRAGMENT_SHADER, GlesShaders.FRAGMENT_SHADER)
            linked = GLES30.glCreateProgram()
            if (linked == 0) throw IllegalStateException("GLES: glCreateProgram failed")
            GLES30.glAttachShader(linked, vertex)
            GLES30.glAttachShader(linked, fragment)
            GLES30.glLinkProgram(linked)
            val status = IntArray(1)
            GLES30.glGetProgramiv(linked, GLES30.GL_LINK_STATUS, status, 0)
            if (status[0] != GLES30.GL_TRUE) {
                val log = GLES30.glGetProgramInfoLog(linked)
                throw IllegalStateException("GLES: program link failed: $log")
            }
            program = linked
            programGeneration = environment.contextGeneration
            uQuadLocation = GLES30.glGetUniformLocation(linked, "uQuad")
            uColorOpLocation = GLES30.glGetUniformLocation(linked, "uColorOp")
            uPageLocation = GLES30.glGetUniformLocation(linked, "uPage")
            checkGlError("buildProgram")
        } catch (e: Throwable) {
            // No orphan shader/program names on any failure route.
            if (linked != 0 && linked != program) runCatching { GLES30.glDeleteProgram(linked) }
            if (program == linked) {
                program = 0
                programGeneration = -1
            }
            throw e
        } finally {
            if (vertex != 0) GLES30.glDeleteShader(vertex)
            if (fragment != 0) GLES30.glDeleteShader(fragment)
        }
    }

    private var uQuadLocation = -1
    private var uColorOpLocation = -1
    private var uPageLocation = -1

    private fun releaseProgram(environment: GlesEnvironment) {
        if (program != 0) {
            // Only delete in the generation that created it; elsewhere the name is dead
            // or recycled and deleting could kill an unrelated program.
            if (programGeneration == environment.contextGeneration) {
                runCatching { GLES30.glDeleteProgram(program) }
            }
            program = 0
            programGeneration = -1
        }
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES30.glCreateShader(type)
        if (shader == 0) throw IllegalStateException("GLES: glCreateShader failed")
        GLES30.glShaderSource(shader, source)
        GLES30.glCompileShader(shader)
        val status = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] != GLES30.GL_TRUE) {
            val log = GLES30.glGetShaderInfoLog(shader)
            GLES30.glDeleteShader(shader)
            throw IllegalStateException("GLES: shader compile failed: $log")
        }
        return shader
    }

    /** Renders and presents one frame; runs on the GL thread. */
    private fun drawFrame(environment: GlesEnvironment) {
        try {
            drawFrameInternal(environment)
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "GLES frame failed" }
        }
    }

    private fun drawFrameInternal(environment: GlesEnvironment) {
        val currentProgram = program
        if (currentProgram == 0 || programGeneration != environment.contextGeneration) return
        environment.ensureCurrent()
        drainGlErrors("before frame")
        GLES30.glViewport(0, 0, surfaceWidth, surfaceHeight)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glClearColor(
            ((backgroundColor shr 16) and 0xFF) / 255f,
            ((backgroundColor shr 8) and 0xFF) / 255f,
            (backgroundColor and 0xFF) / 255f,
            1f,
        )
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)

        GLES30.glUseProgram(currentProgram)
        GLES30.glUniform2f(uColorOpLocation, colorGrayscale, colorInvert)
        GLES30.glUniform1i(uPageLocation, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)

        // No truncation here: tile selection culls off-viewport quads and fails loud.
        val placed = placedPages.filter { !it.image.destroyed }
        if (placed.isNotEmpty()) {
            drawPlacedPages(placed)
        } else {
            drawSinglePage()
        }

        checkGlError("frame")
        if (!environment.present()) {
            logcat(LogPriority.WARN) {
                "GLES: eglSwapBuffers failed (eglError 0x${Integer.toHexString(EGL14.eglGetError())})"
            }
        }
    }

    /** Draws the continuous viewer's placed pages — one quad per (viewport-culled) tile. */
    private fun drawPlacedPages(placed: List<PageDraw>) {
        val quads = expandToTileQuads(placed, PARAMS_SLOTS)
        quads.forEach { quad ->
            maybeUpgradeTileQuality(quad.tile, quad.scaleX, quad.scaleY)
            drawTileQuad(quad.tile.texture, quad.scaleX, quad.scaleY, quad.offsetX, quad.offsetY)
        }
    }

    /** Draws the paged viewer's single [currentPage] with its zoom/pan transform + the rest overlay. */
    private fun drawSinglePage() {
        val page = currentPage?.takeIf { !it.destroyed }
        val quads = page?.let { pageToTileQuads(it, PARAMS_SLOTS) } ?: emptyList()
        // S1 doble piso: the hi-res rest overlay draws AFTER the page's own quads within
        // the shared budget — it never evicts the safe floor's quads; no slot left → the
        // floor alone draws (never worse, never black).
        val overlay = pagedOverlay
            ?.takeIf { !it.destroyed && page != null && it.width == page.width && it.height == page.height }
        val allQuads = if (overlay != null && quads.isNotEmpty() && quads.size < PARAMS_SLOTS) {
            quads + pageToTileQuads(overlay, PARAMS_SLOTS - quads.size)
        } else {
            quads
        }
        allQuads.forEach { quad ->
            maybeUpgradeTileQuality(quad.tile, quad.scaleX, quad.scaleY)
            drawTileQuad(quad.tile.texture, quad.scaleX, quad.scaleY, quad.offsetX, quad.offsetY)
        }
    }

    /** One fullscreen-triangle-pair draw: the quad's NDC transform via uniforms. */
    private fun drawTileQuad(texture: Int, scaleX: Float, scaleY: Float, offsetX: Float, offsetY: Float) {
        GLES30.glUniform4f(uQuadLocation, scaleX, scaleY, offsetX, offsetY)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 6)
    }

    /**
     * The lazy quality tier ([GlesTextureQualityPolicy]): a tile a frame actually draws
     * MINIFIED gets its mipmap chain generated exactly once and its min filter upgraded to
     * trilinear; 1:1 and magnified draws never touch it, so the not-minified path stays
     * bit-for-bit the WebGPU-era bilinear.
     */
    private fun maybeUpgradeTileQuality(tile: PageTile, scaleX: Float, scaleY: Float) {
        if (tile.mipmapped) return
        val quadWidthPx = scaleX * surfaceWidth
        val quadHeightPx = scaleY * surfaceHeight
        val ratio = GlesTextureQualityPolicy.texelsPerPixel(
            tile.textureWidth,
            tile.textureHeight,
            quadWidthPx,
            quadHeightPx,
        )
        if (!GlesTextureQualityPolicy.shouldGenerateMipmap(ratio)) return
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tile.texture)
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        GLES30.glTexParameteri(
            GLES30.GL_TEXTURE_2D,
            GLES30.GL_TEXTURE_MIN_FILTER,
            GLES30.GL_LINEAR_MIPMAP_LINEAR,
        )
        checkGlError("generateMipmap")
        tile.mipmapped = true
    }

    /**
     * One drawable quad: the tile plus the NDC transform that places the tile's source
     * rectangle exactly where the page's full-frame quad would have put it.
     */
    private class TileQuad(
        internal val tile: PageTile,
        internal val scaleX: Float,
        internal val scaleY: Float,
        internal val offsetX: Float,
        internal val offsetY: Float,
    )

    /**
     * Fallo E (T-E) heritage: expands each placed page into one quad per tile, R1's
     * viewport-culled selection deciding WHICH quads a continuous frame draws (only the
     * viewport-intersecting tiles, failing loud on a real budget overflow).
     */
    private fun expandToTileQuads(placed: List<PageDraw>, maxQuads: Int): List<TileQuad> {
        val pages = placed.mapNotNull { draw ->
            if (draw.image.destroyed) return@mapNotNull null
            draw.image.tiles.map { tile ->
                val quad = GpuTilePlanPolicy.tileQuad(
                    frameWidth = draw.image.width,
                    frameHeight = draw.image.height,
                    tile = GpuTilePlanPolicy.Tile(
                        sourceX = tile.sourceX,
                        sourceY = tile.sourceY,
                        width = tile.width,
                        height = tile.height,
                    ),
                    pageScaleX = draw.scaleX,
                    pageScaleY = draw.scaleY,
                    pageOffsetX = draw.offsetX,
                    pageOffsetY = draw.offsetY,
                )
                ContinuousTileSelectionPolicy.TileQuad(
                    handle = tile,
                    scaleX = quad.scaleX,
                    scaleY = quad.scaleY,
                    offsetX = quad.offsetX,
                    offsetY = quad.offsetY,
                )
            }
        }
        return ContinuousTileSelectionPolicy.selectTiles(pages, maxQuads).map { selected ->
            TileQuad(
                tile = selected.handle,
                scaleX = selected.scaleX,
                scaleY = selected.scaleY,
                offsetX = selected.offsetX,
                offsetY = selected.offsetY,
            )
        }
    }

    /**
     * The single-page path's tile expansion: computes the page's aspect-fit + zoom/pan
     * transform exactly as the pre-tiling code did, then maps each tile's source rectangle
     * through it (same math as [expandToTileQuads]) — all inside the pure, JVM-tested
     * [PagedPagePlacement]; this only zips its quads with the live textures.
     */
    private fun pageToTileQuads(page: PageImage, maxQuads: Int): List<TileQuad> {
        val quads = PagedPagePlacement.quads(
            tiles = page.tiles.map { GpuTilePlanPolicy.Tile(it.sourceX, it.sourceY, it.width, it.height) },
            frameWidth = page.width,
            frameHeight = page.height,
            surfaceWidth = surfaceWidth,
            surfaceHeight = surfaceHeight,
            zoom = pageZoom.coerceAtLeast(1f),
            panX = pagePanX,
            panY = pagePanY,
            maxQuads = maxQuads,
        )
        return page.tiles.zip(quads) { tile, quad ->
            TileQuad(
                tile = tile,
                scaleX = quad.scaleX,
                scaleY = quad.scaleY,
                offsetX = quad.offsetX,
                offsetY = quad.offsetY,
            )
        }
    }

    /**
     * Creates one page tile texture: RGBA8, bilinear (the parity tier), clamp-to-edge,
     * anisotropy when the device has the extension.
     */
    private fun createTileTexture(width: Int, height: Int): Int {
        val names = IntArray(1)
        GLES30.glGenTextures(1, names, 0)
        val texture = names[0]
        if (texture == 0) throw IllegalStateException("GLES: glGenTextures failed")
        try {
            configureTileTexture(texture, width, height)
        } catch (e: Throwable) {
            runCatching { deleteTextures(intArrayOf(texture)) }
            throw e
        }
        return texture
    }

    private fun configureTileTexture(texture: Int, width: Int, height: Int) {
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
        GLES30.glTexParameteri(
            GLES30.GL_TEXTURE_2D,
            GLES30.GL_TEXTURE_MIN_FILTER,
            GLES30.GL_LINEAR,
        )
        GLES30.glTexParameteri(
            GLES30.GL_TEXTURE_2D,
            GLES30.GL_TEXTURE_MAG_FILTER,
            GLES30.GL_LINEAR,
        )
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GlesTextureQualityPolicy.anisotropy(hasAnisotropy, maxAnisotropy)?.let { anisotropy ->
            GLES30.glTexParameterf(GLES30.GL_TEXTURE_2D, GL_TEXTURE_MAX_ANISOTROPY_EXT, anisotropy)
        }
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D,
            0,
            GLES30.GL_RGBA8,
            width,
            height,
            0,
            GLES30.GL_RGBA,
            GLES30.GL_UNSIGNED_BYTE,
            null,
        )
        checkGlError("createTileTexture $width x$height")
    }

    /**
     * Uploads a tile band of a full decoded frame STRIDED — the driver walks the frame's rows
     * itself through the pixel-store state, so the decoder buffer is read in place and the
     * tile's EXACT source pixels land in the texture (the same rectangle the WebGPU-era
     * staging repack copied, now without the copy).
     */
    private fun uploadTilePixels(
        texture: Int,
        pixels: ByteBuffer,
        frameWidth: Int,
        frameHeight: Int,
        tile: GpuTilePlanPolicy.Tile,
    ) {
        val source = prepareSource(pixels, frameWidth, frameHeight)
        val plan = GlesUploadPolicy.bandedTileUpload(frameWidth, tile)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ROW_LENGTH, plan.rowLengthPx)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_SKIP_PIXELS, plan.skipPixels)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_SKIP_ROWS, plan.skipRows)
        GLES30.glTexSubImage2D(
            GLES30.GL_TEXTURE_2D,
            0,
            0,
            0,
            tile.width,
            tile.height,
            GLES30.GL_RGBA,
            GLES30.GL_UNSIGNED_BYTE,
            source,
        )
        resetPixelStore()
        checkGlError("banded tile upload ${tile.width}x${tile.height}")
    }

    /**
     * Uploads a tight region-tile buffer — one band decoded alone, its pixels exactly
     * [width]x[height] — with tight rows and no skips.
     */
    private fun uploadTileBufferPixels(
        texture: Int,
        pixels: ByteBuffer,
        width: Int,
        height: Int,
    ) {
        val source = prepareSource(pixels, width, height)
        val plan = GlesUploadPolicy.tightUpload(width, height)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ROW_LENGTH, plan.rowLengthPx)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_SKIP_PIXELS, plan.skipPixels)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_SKIP_ROWS, plan.skipRows)
        GLES30.glTexSubImage2D(
            GLES30.GL_TEXTURE_2D,
            0,
            0,
            0,
            width,
            height,
            GLES30.GL_RGBA,
            GLES30.GL_UNSIGNED_BYTE,
            source,
        )
        resetPixelStore()
        checkGlError("tight tile upload ${width}x$height")
    }

    /** The WebGPU-era workaround, kept: some decoder buffers arrive positioned at 0 without
     *  remaining() set — rewind when the remaining bytes cannot hold the frame, then guard. */
    private fun prepareSource(pixels: ByteBuffer, width: Int, height: Int): ByteBuffer {
        require(width > 0 && height > 0) { "Invalid frame size ${width}x$height" }
        val source = pixels.duplicate().order(ByteOrder.nativeOrder())
        // Long math: width * 4 * height overflows Int for huge frames and would pass.
        val neededBytes = width.toLong() * 4L * height.toLong()
        if (source.remaining().toLong() < neededBytes) {
            source.rewind()
        }
        require(source.remaining().toLong() >= neededBytes) {
            "Pixel buffer holds ${source.remaining()} bytes, need $neededBytes for ${width}x$height"
        }
        return source
    }

    /** The pixel-store state is per-context and shared: every upload restores it. */
    private fun resetPixelStore() {
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ROW_LENGTH, 0)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_SKIP_PIXELS, 0)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_SKIP_ROWS, 0)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 4)
    }

    /** The device's real texture ceiling, straight from the live context. */
    private fun readMaxTextureSize(): Int {
        val out = IntArray(1)
        GLES30.glGetIntegerv(GLES30.GL_MAX_TEXTURE_SIZE, out, 0)
        return out[0]
    }

    private fun deleteTextures(names: IntArray) {
        if (names.isEmpty()) return
        GLES30.glDeleteTextures(names.size, names, 0)
    }

    /** Burns each tile's delete claim without touching GL (names already dead). */
    private fun claimTiles(tiles: List<PageTile>) {
        tiles.forEach { it.textureClaimed.set(true) }
    }

    /**
     * Deletes each tile's texture at most once, and only in its own context generation:
     * GL recycles names, so a second or cross-generation delete can kill a live texture.
     * GL thread only, context current.
     */
    private fun deleteTiles(tiles: List<PageTile>, environment: GlesEnvironment) {
        val names = tiles
            .filter { it.textureClaimed.compareAndSet(false, true) }
            .filter { it.contextGeneration == environment.contextGeneration }
            .map { it.texture }
            .toIntArray()
        deleteTextures(names)
    }

    /** Release path for tiles: park for deletion, or burn claims if the names are dead. */
    private fun releaseTiles(tiles: List<PageTile>, environment: GlesEnvironment) {
        if (environment.makeCurrentForRelease()) {
            deleteTiles(tiles, environment)
        } else {
            claimTiles(tiles)
        }
    }

    /** Clears stale GL errors so the next check is not blamed for an earlier failure. */
    private fun drainGlErrors(where: String) {
        var error = GLES30.glGetError()
        var drained = 0
        while (error != GLES30.GL_NO_ERROR && drained < 16) {
            logcat(LogPriority.WARN) { "GLES stale error 0x${Integer.toHexString(error)} drained $where" }
            drained++
            error = GLES30.glGetError()
        }
    }

    /** A GL error at upload or draw time fails loud — the viewer's kill-switch catches it. */
    private fun checkGlError(where: String) {
        var error = GLES30.glGetError()
        if (error == GLES30.GL_NO_ERROR) return
        val first = error
        var drained = 0
        while (error != GLES30.GL_NO_ERROR && drained < 16) {
            drained++
            error = GLES30.glGetError()
        }
        throw IllegalStateException("GLES error 0x${Integer.toHexString(first)} at $where")
    }
}
