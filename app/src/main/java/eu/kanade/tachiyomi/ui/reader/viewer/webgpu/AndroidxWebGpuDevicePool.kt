package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import android.view.Surface
import androidx.webgpu.GPU
import androidx.webgpu.GPUAdapter
import androidx.webgpu.GPUDevice
import androidx.webgpu.GPUInstance
import androidx.webgpu.GPUSurface
import androidx.webgpu.GPUSurfaceDescriptor
import androidx.webgpu.GPUSurfaceSourceAndroidNativeWindow
import androidx.webgpu.helper.Util
import androidx.webgpu.helper.WebGpu
import androidx.webgpu.helper.initLibrary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import java.util.concurrent.Executors

/**
 * Fallo H fix (orden consolidada del usuario 2026-12-05, Prioridad 1 §1.2): the app-level GPU
 * device pool — ONE device reused across every EXPERIMENTAL environment.
 *
 * The anchor evidence (B3, [V] user test): each start() raised a whole new createWebGpu() and
 * the helper's WebGpu.close() deliberately skips device.close() ("// device.close() // TODO(b/
 * 428866400): Uncomment when fixed.", androidx.webgpu 1.0.0-alpha06 helper/WebGpu.kt:203) —
 * ten mode changes, ten live GPU devices, until the exit/back gestures froze, the app was
 * force-closed and SystemUI restarted; HQ, which never churned devices, did none of that.
 * Upstream itself could not call device.close() safely in the CORRECT teardown position (on
 * the dispatcher thread, before adapter/instance close), so this fix never tries: instead of
 * closing the device per stop, the pool KEEPS it. Per environment only the surface is created
 * and closed; the instance, the adapter, the device and the single dispatcher thread (Dawn
 * demands one — the helper's own discipline, helper/WebGpu.kt:50-61) live for the whole
 * session and are reused by the next environment.
 *
 * Controlled invalidation: the device-lost callback marks the device stale; the next acquire
 * destroys it (destroy(), never the unsafe close()) and requests a fresh one from the same
 * adapter. Those rebuilds are counted by [GpuDeviceObservatory] as devices left OPEN (the
 * wrapper is not refcount-released — b/428866400), which is exactly what the §1.3 safety net
 * watches: more than 3 open devices in one session degrades EXPERIMENTAL to HQ.
 */
object AndroidxWebGpuDevicePool {

    /** Where the observatory's acquire lines say the environment came from. */
    const val SOURCE_POOL = "pool"

    private class Core(
        val dispatcher: ExecutorCoroutineDispatcher,
        val instance: GPUInstance,
        val adapter: GPUAdapter,
        val thread: Thread,
    ) {
        /** The live pooled device; null after a loss until the next acquire rebuilds it. */
        @Volatile
        var device: GPUDevice? = null

        /** Set by the device-lost callback: the device is stale and the next acquire rebuilds. */
        @Volatile
        var deviceLost = false
    }

    /** One environment handed to the renderer: the pool's shared core plus its own surface. */
    private class PooledWebGpu(
        private val core: Core,
        override val device: GPUDevice,
        override val webgpuSurface: GPUSurface,
    ) : WebGpu() {
        override val instance: GPUInstance get() = core.instance
        override val adapter: GPUAdapter get() = core.adapter
        override val dispatcher: CoroutineDispatcher get() = core.dispatcher

        /**
         * Fallo H fix §1.2: releases ONLY this environment's surface. The device, instance,
         * adapter and dispatcher thread behind it are pooled for the next environment — the one
         * lifecycle change that stops the leak (the helper's close skipped the device anyway,
         * upstream TODO(b/428866400)).
         */
        override fun close() {
            if (isClosed.getAndSet(true)) return
            val cleanup = { webgpuSurface.close() }
            if (Thread.currentThread() === core.thread) {
                cleanup()
            } else {
                runBlocking(core.dispatcher) { cleanup() }
            }
        }
    }

    private val creationMutex = Mutex()

    @Volatile
    private var core: Core? = null

    /**
     * One environment for [surface]: reuses the pooled device (creating it on first need) and
     * builds a fresh surface for this environment — the same shape the renderer used to get
     * from createWebGpu(surface, deviceDescriptor), without the per-start device churn.
     */
    suspend fun acquire(surface: Surface): WebGpu = creationMutex.withLock {
        val currentCore = core ?: createCore().also { core = it }
        val (device, createdNewDevice) = ensureDevice(currentCore)
        val gpuSurface = withContext(currentCore.dispatcher) {
            currentCore.instance.createSurface(
                GPUSurfaceDescriptor(
                    surfaceSourceAndroidNativeWindow = GPUSurfaceSourceAndroidNativeWindow(
                        Util.windowFromSurface(surface),
                    ),
                ),
            )
        }
        GpuDeviceObservatory.onEnvAcquired(createdNewDevice, SOURCE_POOL)
        if (createdNewDevice) checkSafetyNet()
        PooledWebGpu(currentCore, device, gpuSurface)
    }

    /**
     * Controlled invalidation (§1.2): the device-lost callback marks the pooled device stale —
     * the next acquire destroys it (never close(), upstream b/428866400) and rebuilds.
     */
    fun onDeviceLost(device: GPUDevice) {
        val currentCore = core ?: return
        if (currentCore.device === device) currentCore.deviceLost = true
    }

    /** The pool's one-time foundation: the dispatcher thread, the instance and the adapter. */
    private suspend fun createCore(): Core {
        val dispatcher = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "WebGPU-Fork-Pool").apply { isDaemon = true }
        }.asCoroutineDispatcher()
        return withContext(dispatcher) {
            initLibrary()
            val instance = GPU.createInstance()
            val adapter = instance.requestAdapter()
            Core(dispatcher, instance, adapter, Thread.currentThread())
        }
    }

    /**
     * The pooled device: created on first need, rebuilt after a loss. The limits request is the
     * renderer's own (maxTextureDimension2D=16384, [buildWebGpuDeviceDescriptor]); an adapter
     * that rejects it gets the helper's old retry semantics — adapter defaults
     * ([buildDefaultWebGpuDeviceDescriptor]) and pages taller than 8192 fail per page.
     */
    private suspend fun ensureDevice(core: Core): Pair<GPUDevice, Boolean> {
        val alive = core.device?.takeIf { !core.deviceLost }
        if (alive != null) return alive to false
        core.device?.let { discardLostDevice(core, it) }
        val device = withContext(core.dispatcher) {
            try {
                core.adapter.requestDevice(buildWebGpuDeviceDescriptor())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Some adapters only expose the WebGPU spec default for maxTextureDimension2D
                // (8192) and reject a device request for more — the retry start() always had.
                logcat(LogPriority.WARN, e) {
                    "device request with maxTextureDimension2D=16384 failed; retrying with adapter defaults"
                }
                core.adapter.requestDevice(buildDefaultWebGpuDeviceDescriptor())
            }
        }
        core.device = device
        core.deviceLost = false
        return device to true
    }

    /**
     * A lost device leaves the pool. destroy() — never close(): upstream keeps exactly that
     * call out of teardown (b/428866400) — and the lost wrapper is not refcount-released, so
     * the observatory still counts it open; that is what the §1.3 safety net watches.
     */
    private fun discardLostDevice(core: Core, lost: GPUDevice) {
        runCatching {
            runBlocking(core.dispatcher) {
                runCatching { lost.destroy() }
            }
        }
        core.device = null
    }

    /**
     * Fallo H §1.3 (orden consolidada del usuario 2026-12-05, Prioridad 1): the safety net —
     * checked at the only moment the open-device count can move up (a device creation or
     * rebuild). More than [GpuDeviceLeakPolicy.OPEN_DEVICE_DEGRADE_THRESHOLD] devices open
     * without a close means the reuse fix itself failed on this driver: WARN + S1DIAG line +
     * degradation to HQ for the rest of the session, so the phone survives even then (the
     * order's B3: the leak froze the gestures, force-closed the app and restarted SystemUI).
     */
    private fun checkSafetyNet() {
        val open = GpuDeviceObservatory.openDevices()
        if (!GpuDeviceLeakPolicy.shouldDegrade(open)) return
        logcat(LogPriority.WARN) {
            "H-fuga safety net: $open GPU devices open without a close — " +
                "degrading EXPERIMENTAL to HQ for the rest of the session"
        }
        S1Diag.record {
            "H-fuga: SAFETY-NET open=$open > ${GpuDeviceLeakPolicy.OPEN_DEVICE_DEGRADE_THRESHOLD} " +
                "→ WARN + degradación a HQ por esta sesión"
        }
        GpuDeviceObservatory.degradeToHq()
    }
}
