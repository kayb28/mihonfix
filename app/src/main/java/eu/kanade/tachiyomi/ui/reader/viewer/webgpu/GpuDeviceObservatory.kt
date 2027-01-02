package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import java.util.concurrent.atomic.AtomicInteger

/**
 * Fallo H (orden consolidada del usuario 2026-12-05, Prioridad 1 §1.1): the GPU device
 * observatory. Every GPU device/context the EXPERIMENTAL renderer's lifecycle creates, closes
 * or loses is counted here, and one S1DIAG line goes out per createWebGpu-equivalent moment
 * (acquire), per environment release and per device close or loss. The anchor evidence is
 * the user's B3 test: each start() raised a whole new createWebGpu() and the helper's
 * WebGpu.close() never closed the device (upstream TODO(b/428866400), androidx.webgpu
 * 1.0.0-alpha06 helper/WebGpu.kt:203), so ten consecutive mode changes piled live GPU
 * devices up until the exit/back gestures froze, the app was force-closed and SystemUI
 * restarted — while HQ, which never churned devices, did none of that. The GLES backend
 * (2026-12-08) counts its EGL contexts through the same ledger: a context leak is the same
 * hazard with the same freeze for a memory-sensitive phone.
 *
 * The lines ride S1DIAG's own gate (the diagnosis preference, re-read live on every record):
 * with it OFF there are zero new lines and normal pages stay bit for bit; the COUNTING always
 * runs, because the safety net (§1.3) reads [openDevices] live. Pure JVM on purpose — no
 * Android imports — so the app unit tests drive it directly.
 */
object GpuDeviceObservatory {

    /** The count of devices created this session ([deviceCount] — the line's N). */
    private val created = AtomicInteger()

    /** Devices whose close was actually counted (WebGpu.close() skips it — b/428866400). */
    private val closed = AtomicInteger()

    /** Devices the driver reported lost (registered by the device-lost callback). */
    private val lost = AtomicInteger()

    /** The safety net's one wire: the viewer sets it to the reader's degradation path (§1.3). */
    @Volatile
    private var degradeHook: (() -> Unit)? = null

    /**
     * One environment came up. [createdNewDevice] is the pool's own verdict — a reuse is NOT a
     * creation (the fix's whole point); `true` still counts, so the ledger never hides a real
     * device request. Line: "H-fuga: start createWebGpu deviceCount=N open=M (source=S)", or
     * the reuse form when the pooled device was kept.
     */
    fun onEnvAcquired(createdNewDevice: Boolean, source: String) {
        if (createdNewDevice) created.incrementAndGet()
        S1Diag.record {
            val state = if (createdNewDevice) "createWebGpu" else "device reusado"
            val counts = "deviceCount=${created.get()} open=${openDevices()}"
            "H-fuga: start $state $counts (source=$source)"
        }
    }

    /**
     * One environment was released. The pool KEEPS the device for the next environment, so this
     * is not a device close — the line says so and the count does not move.
     */
    fun onEnvReleased() {
        S1Diag.record {
            val counts = "deviceCount=${created.get()} open=${openDevices()}"
            "H-fuga: stop $counts (superficie cerrada, dispositivo retenido)"
        }
    }

    /**
     * A device actually closed. Only the future b/428866400-fixed world does this — today the
     * pool invalidates a lost device with destroy(), never close() — but the API counts it, so
     * the ledger stays honest the day a safe close exists.
     */
    fun onDeviceClosed(source: String) {
        // Never count more closes than creations: openDevices must not go negative.
        closed.updateAndGet { current -> minOf(current + 1, created.get()) }
        S1Diag.record {
            val counts = "deviceCount=${created.get()} open=${openDevices()}"
            "H-fuga: deviceClosed $counts (source=$source)"
        }
    }

    /** The device-lost callback fired: registered before the DeviceLostException surfaces. */
    fun onDeviceLost(reason: Int, message: String) {
        lost.incrementAndGet()
        S1Diag.record {
            val counts = "deviceCount=${created.get()} open=${openDevices()}"
            "H-fuga: device-lost reason=$reason message=$message $counts"
        }
    }

    /** Devices created this session — V8 reads this number staying flat across mode changes. */
    fun deviceCount(): Int = created.get()

    /** Devices actually closed this session. */
    fun closedCount(): Int = closed.get()

    /** Devices the driver reported lost this session. */
    fun lostCount(): Int = lost.get()

    /** Created minus closed: what the safety net compares against its threshold. */
    fun openDevices(): Int = created.get() - closed.get()

    /** The viewer wires the reader's degradation path here (§1.3); idempotent. */
    fun wireDegradeToHq(hook: () -> Unit) {
        degradeHook = hook
    }

    /**
     * A29-02: the viewer unwires its own hook on destroy — the hook captures its
     * ReaderActivity, so leaving it in this process singleton retained the activity
     * (and the viewer) after leaving the reader. Only the CURRENT hook may clear
     * itself: a newer viewer that already replaced it keeps its wire.
     */
    fun unwireDegradeToHq(hook: () -> Unit) {
        if (degradeHook === hook) degradeHook = null
    }

    /** Fires the safety net (§1.3): degrade EXPERIMENTAL to HQ for the rest of the session. */
    fun degradeToHq() {
        degradeHook?.invoke()
    }

    /** Tests only: a clean ledger per test (the process singleton has no other reset path). */
    fun resetForTest() {
        created.set(0)
        closed.set(0)
        lost.set(0)
        degradeHook = null
    }
}
