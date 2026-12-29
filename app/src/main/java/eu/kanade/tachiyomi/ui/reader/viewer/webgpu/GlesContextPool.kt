package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.view.Surface
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The app-level EGL context pool of the GLES backend — ONE GL context reused across every
 * EXPERIMENTAL environment (the Fallo H discipline, ported from the retired
 * AndroidxWebGpuDevicePool: each start() used to raise a whole new androidx.webgpu device and
 * the helper's close() skipped the device release — upstream b/428866400 — until ten mode
 * changes froze the exit gestures; EGL contexts have the same churn hazard, so the pool keeps
 * ONE context for the whole session and hands each environment its own window surface).
 *
 * Threading: GL is single-threaded by discipline (like Dawn's dispatcher), so the pool owns
 * ONE daemon thread and every GL call runs inside [GlesEnvironment.execute] on it. Per
 * environment only the window surface is created and destroyed; the display, the config, the
 * context and a 1x1 pbuffer (which keeps the context current between environments) live for
 * the whole session and are reused by the next environment. Textures and programs created on
 * the context stay valid across environments — a mode change neither leaks them nor rebuilds
 * them.
 *
 * Controlled invalidation: EGL reports a context loss (EGL_CONTEXT_LOST, a GPU reset) on the
 * swap/make-current call that hit it — the pool marks the context stale and the next acquire
 * destroys it and requests a fresh one from the display. Those rebuilds are counted by
 * [GpuDeviceObservatory] as contexts left OPEN (the wrapper is not refcount-released), which
 * is exactly what the §1.3 safety net watches: more than [GpuDeviceLeakPolicy] contexts open
 * without a close degrades EXPERIMENTAL to HQ for the session. On context loss the textures
 * and programs of the old context die with it — the renderer's stop/start path rebuilds its
 * program; the viewer's page cache re-uploads on demand (the same recovery a WebGPU
 * device-loss had).
 */
object GlesContextPool {

    /** Where the observatory's acquire lines say the environment came from. */
    const val SOURCE_POOL = "gles-pool"

    /** EGL_OPENGL_ES3_BIT_KHR — not in EGL14 constants (it is an EGL 1.5/extension value). */
    private const val EGL_OPENGL_ES3_BIT = 0x0040

    private val CONFIG_ATTRIBS = intArrayOf(
        EGL14.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT,
        EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
        EGL14.EGL_RED_SIZE, 8,
        EGL14.EGL_GREEN_SIZE, 8,
        EGL14.EGL_BLUE_SIZE, 8,
        EGL14.EGL_ALPHA_SIZE, 0,
        EGL14.EGL_NONE,
    )

    /** The alpha-8 fallback: some drivers refuse alpha-less window configs. */
    private val CONFIG_ATTRIBS_RGBA = intArrayOf(
        EGL14.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT,
        EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
        EGL14.EGL_RED_SIZE, 8,
        EGL14.EGL_GREEN_SIZE, 8,
        EGL14.EGL_BLUE_SIZE, 8,
        EGL14.EGL_ALPHA_SIZE, 8,
        EGL14.EGL_NONE,
    )

    private val CONTEXT_ATTRIBS = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE)

    private val PBUFFER_ATTRIBS = intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE)

    private class Core(
        val dispatcher: ExecutorCoroutineDispatcher,
        val display: EGLDisplay,
        val config: EGLConfig,
        val pbuffer: EGLSurface,
        val thread: Thread,
    ) {
        /** The live pooled context; null after a loss until the next acquire rebuilds it. */
        @Volatile
        var context: EGLContext? = null

        /** Set when EGL reported the context lost: the next acquire destroys and rebuilds. */
        @Volatile
        var contextLost = false

        /** Bumped on every context rebuild; environments of older generations are stale. */
        @Volatile
        var generation = 0

        /** The one live environment (exclusive lease); only touched under the creation mutex. */
        var activeEnv: PooledGles? = null

        /**
         * The surface the context is current on — ONLY touched from the pool's single GL
         * thread. null = current on nothing (the pbuffer counts here when parked).
         */
        var currentSurface: EGLSurface? = null
    }

    /** One environment handed to the renderer: the pool's shared core plus its own window surface. */
    private class PooledGles(
        val core: Core,
        override val windowSurface: EGLSurface,
        override val contextGeneration: Int,
    ) : GlesEnvironment {
        override val display: EGLDisplay get() = core.display
        override val dispatcher: CoroutineDispatcher get() = core.dispatcher

        private val closed = AtomicBoolean(false)

        /** True while this environment may still draw/upload on the live context. */
        private fun isLive(): Boolean =
            !closed.get() && !core.contextLost && core.generation == contextGeneration

        /**
         * Makes the context current on this environment's window surface when it is not
         * already — the ONLY transition a GL block needs before touching the GPU. Must run
         * on the pool's GL thread (inside [execute]); eglMakeCurrent is not free, so the
         * pool skips it when the thread already holds this surface. A stale environment
         * (closed, superseded, or built on a lost/rebuilt context) throws instead of
         * drawing with dead or recycled GL names.
         */
        override fun ensureCurrent() {
            if (!isLive()) throw IllegalStateException("GLES: stale environment (context lost or superseded)")
            if (core.currentSurface === windowSurface) return
            if (!EGL14.eglMakeCurrent(core.display, windowSurface, windowSurface, core.context)) {
                val error = EGL14.eglGetError()
                if (error == EGL14.EGL_CONTEXT_LOST) {
                    core.contextLost = true
                    GpuDeviceObservatory.onDeviceLost(EGL14.EGL_CONTEXT_LOST, "eglMakeCurrent: context lost")
                }
                throw IllegalStateException("GLES: eglMakeCurrent failed (eglError 0x${Integer.toHexString(error)})")
            }
            core.currentSurface = windowSurface
        }

        /**
         * Teardown variant: parks the context on the pbuffer so names of THIS generation
         * can still be deleted after the window surface closed. False when the names are
         * already dead (lost/rebuilt context) — deleting them could hit recycled names.
         */
        override fun makeCurrentForRelease(): Boolean {
            if (core.contextLost || core.generation != contextGeneration) return false
            if (core.currentSurface === core.pbuffer) return true
            if (!EGL14.eglMakeCurrent(core.display, core.pbuffer, core.pbuffer, core.context)) {
                val error = EGL14.eglGetError()
                if (error == EGL14.EGL_CONTEXT_LOST) core.contextLost = true
                core.currentSurface = null
                return false
            }
            core.currentSurface = core.pbuffer
            return true
        }

        /** Presents the frame on the window surface; marks the context stale on a loss. */
        override fun present(): Boolean {
            if (!isLive()) return false
            if (!EGL14.eglSwapBuffers(core.display, windowSurface)) {
                val error = EGL14.eglGetError()
                if (error == EGL14.EGL_CONTEXT_LOST) {
                    core.contextLost = true
                    GpuDeviceObservatory.onDeviceLost(EGL14.EGL_CONTEXT_LOST, "eglSwapBuffers: context lost")
                }
                return false
            }
            return true
        }

        /**
         * The Fallo H lifecycle, one surface per environment: parks the context on the pbuffer
         * FIRST (a context must never stay current on a surface being destroyed), then
         * destroys this environment's window surface. The display, the config, the context
         * and the GL thread stay pooled for the next environment. Idempotent; if the
         * surface cannot be unbound it is left for the driver rather than destroyed current.
         */
        override fun close() {
            if (!closed.compareAndSet(false, true)) return
            runBlocking(core.dispatcher) {
                runCatching {
                    var unbound = core.currentSurface !== windowSurface
                    if (!unbound) {
                        unbound = EGL14.eglMakeCurrent(core.display, core.pbuffer, core.pbuffer, core.context)
                        if (unbound) {
                            core.currentSurface = core.pbuffer
                        } else {
                            // Fall back to no current surface/context before destroying.
                            unbound = EGL14.eglMakeCurrent(
                                core.display,
                                EGL14.EGL_NO_SURFACE,
                                EGL14.EGL_NO_SURFACE,
                                EGL14.EGL_NO_CONTEXT,
                            )
                            if (unbound) core.currentSurface = null
                        }
                    }
                    if (unbound) {
                        EGL14.eglDestroySurface(core.display, windowSurface)
                    } else {
                        logcat(LogPriority.WARN) { "GLES: window surface still current; not destroying it" }
                    }
                }.onFailure { e ->
                    logcat(LogPriority.WARN, e) { "GLES: window surface teardown failed" }
                }
            }
        }
    }

    private val creationMutex = Mutex()

    private var core: Core? = null

    /**
     * One environment for [surface]: reuses the pooled context (creating it on first need) and
     * builds a fresh window surface for this environment — the same shape the WebGPU-era
     * pool gave the renderer, without the per-start device churn.
     */
    suspend fun acquire(surface: Surface): GlesEnvironment = creationMutex.withLock {
        val currentCore = core ?: createCore().also { core = it }
        // Exclusive lease: the newest environment supersedes any previous one, so two
        // environments never share the context and stomp each other's current surface.
        currentCore.activeEnv?.let {
            // FIJO-255-04 R4: superseding closes the previous lease; say so.
            S1Diag.record { "GLES lease superseded: previous environment closed by new acquire" }
            it.close()
        }
        currentCore.activeEnv = null
        val (context, createdNewContext) = ensureContext(currentCore)
        val windowSurface = try {
            // NonCancellable: a cancelled acquire must not orphan a created surface/context.
            withContext(NonCancellable + currentCore.dispatcher) {
                val created = EGL14.eglCreateWindowSurface(
                    currentCore.display,
                    currentCore.config,
                    surface,
                    intArrayOf(EGL14.EGL_NONE),
                    0,
                )
                if (created == null || created == EGL14.EGL_NO_SURFACE) {
                    val error = EGL14.eglGetError()
                    throw IllegalStateException(
                        "GLES: eglCreateWindowSurface failed (eglError 0x${Integer.toHexString(error)})",
                    )
                }
                created
            }
        } catch (e: Throwable) {
            // The context exists even though the environment does not: count it, or the
            // safety net undercounts open contexts after a failed start.
            if (createdNewContext) {
                GpuDeviceObservatory.onEnvAcquired(createdNewDevice = true, source = SOURCE_POOL)
                checkSafetyNet()
            }
            throw e
        }
        GpuDeviceObservatory.onEnvAcquired(createdNewContext, SOURCE_POOL)
        if (createdNewContext) checkSafetyNet()
        PooledGles(currentCore, windowSurface, currentCore.generation).also { currentCore.activeEnv = it }
    }

    /**
     * The pooled context: created on first need, rebuilt after a loss. GLES 3.0 is a CDD
     * guarantee on this app's floor (API 26), so a creation failure is a genuinely broken
     * driver — it throws and the viewer takes the fallback path, never a black surface.
     */
    private suspend fun ensureContext(core: Core): Pair<EGLContext, Boolean> {
        val alive = core.context?.takeIf { !core.contextLost }
        if (alive != null) return alive to false
        core.context?.let { discardLostContext(core, it) }
        val context = withContext(NonCancellable + core.dispatcher) {
            val created = EGL14.eglCreateContext(
                core.display,
                core.config,
                EGL14.EGL_NO_CONTEXT,
                CONTEXT_ATTRIBS,
                0,
            )
            if (created == null || created == EGL14.EGL_NO_CONTEXT) {
                val error = EGL14.eglGetError()
                throw IllegalStateException("GLES: eglCreateContext failed (eglError 0x${Integer.toHexString(error)})")
            }
            created
        }
        core.context = context
        core.contextLost = false
        core.generation++
        return context to true
    }

    private fun discardLostContext(core: Core, lost: EGLContext) {
        runCatching {
            runBlocking(core.dispatcher) {
                runCatching {
                    EGL14.eglMakeCurrent(core.display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                }
                runCatching { EGL14.eglDestroyContext(core.display, lost) }
                core.currentSurface = null
            }
        }
        core.context = null
    }

    /** The pool's one-time foundation: the GL thread, the display, the config and the pbuffer. */
    private suspend fun createCore(): Core {
        val dispatcher = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "GLES-Fork-Pool").apply { isDaemon = true }
        }.asCoroutineDispatcher()
        try {
            return withContext(NonCancellable + dispatcher) {
                val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
                check(display != null && display != EGL14.EGL_NO_DISPLAY) { "GLES: no EGL display" }
                if (!EGL14.eglInitialize(display, IntArray(1), 0, IntArray(1), 0)) {
                    val error = EGL14.eglGetError()
                    throw IllegalStateException("GLES: eglInitialize failed (eglError 0x${Integer.toHexString(error)})")
                }
                val config = chooseConfig(display)
                    ?: throw IllegalStateException("GLES: no RGBA8888 ES3 window/pbuffer config")
                val pbuffer = EGL14.eglCreatePbufferSurface(display, config, PBUFFER_ATTRIBS, 0)
                check(pbuffer != null && pbuffer != EGL14.EGL_NO_SURFACE) {
                    "GLES: eglCreatePbufferSurface failed"
                }
                Core(dispatcher, display, config, pbuffer, Thread.currentThread())
            }
        } catch (e: Throwable) {
            // Do not leak the GL thread when the foundation fails; a retry starts clean.
            dispatcher.close()
            throw e
        }
    }

    /** The first config the driver offers for the attribs, alpha-less preferred. */
    private fun chooseConfig(display: EGLDisplay): EGLConfig? {
        for (attribs in listOf(CONFIG_ATTRIBS, CONFIG_ATTRIBS_RGBA)) {
            val configs = arrayOfNulls<EGLConfig>(1)
            val count = IntArray(1)
            if (EGL14.eglChooseConfig(display, attribs, 0, configs, 0, 1, count, 0) && count[0] > 0) {
                return configs[0]
            }
        }
        return null
    }

    /**
     * The Fallo H §1.3 safety net, ported: checked at the only moment the open-context count
     * can move up (a context creation or rebuild). More than
     * [GpuDeviceLeakPolicy.OPEN_DEVICE_DEGRADE_THRESHOLD] contexts open without a close
     * means the reuse fix itself failed on this driver: WARN + S1DIAG line + degradation to
     * HQ for the rest of the session, so the phone survives even then.
     */
    private fun checkSafetyNet() {
        val open = GpuDeviceObservatory.openDevices()
        if (!GpuDeviceLeakPolicy.shouldDegrade(open)) return
        logcat(LogPriority.WARN) {
            "H-fuga safety net (GLES): $open EGL contexts open without a close — " +
                "degrading EXPERIMENTAL to HQ for the rest of the session"
        }
        S1Diag.record {
            "H-fuga (GLES): SAFETY-NET open=$open > ${GpuDeviceLeakPolicy.OPEN_DEVICE_DEGRADE_THRESHOLD} " +
                "→ WARN + degradación a HQ por esta sesión"
        }
        GpuDeviceObservatory.degradeToHq()
    }
}

/**
 * One GL environment the renderer draws through: the display, its window surface and the
 * pool's single-threaded dispatcher. The interface exists so [GlesSurfaceRenderer] never
 * touches EGL itself — the pool owns every lifecycle decision.
 */
interface GlesEnvironment {
    /** The pool's EGL display. */
    val display: EGLDisplay

    /** This environment's window surface. */
    val windowSurface: EGLSurface

    /** The pool's single GL thread — every GL call runs on it. */
    val dispatcher: CoroutineDispatcher

    /** Runs [block] on the GL thread; the ONLY place GL is touched. */
    suspend fun <T> execute(block: () -> T): T = withContext(dispatcher) { block() }

    /** Context generation this environment was built on; GL names die with their generation. */
    val contextGeneration: Int

    /** Makes the context current on this environment's surface; GL thread only. */
    fun ensureCurrent()

    /** Parks the context for name deletion; false when this generation's names are dead. */
    fun makeCurrentForRelease(): Boolean

    /** Swaps the frame onto the surface; false on failure (the pool marks a loss itself). */
    fun present(): Boolean

    /** Releases ONLY this environment's window surface; the pooled context stays. */
    fun close()
}
