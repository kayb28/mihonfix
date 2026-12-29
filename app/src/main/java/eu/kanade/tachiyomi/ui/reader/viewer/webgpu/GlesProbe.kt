package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES30
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

/**
 * Runtime probe of the GLES backend (the successor of AndroidxWebGpuProbe at the same gate:
 * the viewer asks before staying up, and a false answer hands the reader to the HQ viewer for
 * the session — never a black surface).
 *
 * GLES 3.0 is a CDD guarantee on this app's floor (API 26), so the probe is expected to pass
 * on every real device; it exists for the genuinely broken cases — a driver whose EGL cannot
 * initialize, no ES3-capable config, or a context that cannot go current. It exercises the
 * minimal bring-up chain (display -> config -> ES3 context -> pbuffer current -> version
 * string) on its own short-lived single thread (EGL calls are thread-affine), releases
 * everything it touched, and never throws: any failure is reported as false.
 *
 * The first passing call probes the runtime; later calls reuse that process-wide result,
 * so viewers rebuilt on mode changes do not re-pay a known-good runtime. A failure is
 * NOT cached: it may be transient (driver busy, surface churn), so the next viewer
 * re-probes instead of falling back for the whole process lifetime.
 */
object GlesProbe {

    private const val EGL_OPENGL_ES3_BIT = 0x0040

    /** Result of the first probe that finished in this process; null until one does. */
    @Volatile
    private var cachedResult: Boolean? = null

    /** Serializes concurrent first probes so the runtime is only brought up once. */
    private val mutex = Mutex()

    /**
     * True when a GLES 3 context can go current and report an OpenGL ES 3.x version. Never
     * throws: any failure — including the linkage and runtime errors a broken driver raises
     * — is reported as false and the caller translates that into the fallback viewer.
     */
    suspend fun probe(): Boolean {
        cachedResult?.let { return it }
        return mutex.withLock {
            // Only a pass is cached; a failure leaves the next call free to re-probe.
            cachedResult ?: probeRuntime().also { if (it) cachedResult = it }
        }
    }

    private suspend fun probeRuntime(): Boolean {
        // EGL calls are thread-affine and the probe runs before the pool's thread exists:
        // a short-lived single-thread dispatcher of its own, closed before returning.
        val dispatcher: ExecutorCoroutineDispatcher = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "GLES-Fork-Probe").apply { isDaemon = true }
        }.asCoroutineDispatcher()
        return try {
            withContext(dispatcher) { probeOnOwnThread() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // LinkageError and siblings are Errors, not Exceptions (the lesson the WebGPU-era
            // probe learned): catching only Exception would let them escape and crash the
            // reader on runtimes that cannot even load the GL bindings.
            false
        } finally {
            dispatcher.close()
        }
    }

    private fun probeOnOwnThread(): Boolean {
        var display: EGLDisplay? = null
        var context: EGLContext? = null
        var surface: EGLSurface? = null
        try {
            val d = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY) ?: return false
            if (d == EGL14.EGL_NO_DISPLAY) return false
            display = d
            if (!EGL14.eglInitialize(d, IntArray(1), 0, IntArray(1), 0)) return false
            // Probe exactly what the pool needs: same attribs (window+pbuffer, alpha-less
            // preferred, alpha-8 fallback), or a green probe can precede a pool that
            // cannot start.
            val config = choosePoolConfig(d) ?: return false
            val ctx = EGL14.eglCreateContext(
                d,
                config,
                EGL14.EGL_NO_CONTEXT,
                intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE),
                0,
            )
            if (ctx == null || ctx == EGL14.EGL_NO_CONTEXT) return false
            context = ctx
            val pbuffer = EGL14.eglCreatePbufferSurface(
                d,
                config,
                intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE),
                0,
            )
            if (pbuffer == null || pbuffer == EGL14.EGL_NO_SURFACE) return false
            surface = pbuffer
            if (!EGL14.eglMakeCurrent(d, pbuffer, pbuffer, ctx)) return false
            // The version string is the honest answer a broken driver cannot fake cheaply:
            // a context that is current but reports something else is not an ES3 device.
            val version = GLES30.glGetString(GLES30.GL_VERSION) ?: return false
            return version.contains("OpenGL ES 3")
        } finally {
            runCatching {
                display?.let { d ->
                    EGL14.eglMakeCurrent(d, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                    surface?.let { EGL14.eglDestroySurface(d, it) }
                    context?.let { EGL14.eglDestroyContext(d, it) }
                    // The display is deliberately NOT terminated: the pool initializes and
                    // owns the same display connection right after a passing probe.
                    EGL14.eglReleaseThread()
                }
            }
        }
    }

    /** The pool's config choice, mirrored: RGB888 ES3 window/pbuffer, alpha 0 then 8. */
    private fun choosePoolConfig(display: EGLDisplay): EGLConfig? {
        for (alphaSize in intArrayOf(0, 8)) {
            val attribs = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, alphaSize,
                EGL14.EGL_NONE,
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val count = IntArray(1)
            if (EGL14.eglChooseConfig(display, attribs, 0, configs, 0, 1, count, 0) && count[0] > 0) {
                configs[0]?.let { return it }
            }
        }
        return null
    }
}
