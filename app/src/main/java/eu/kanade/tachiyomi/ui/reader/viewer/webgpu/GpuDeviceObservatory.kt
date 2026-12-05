package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import java.util.concurrent.atomic.AtomicInteger

/**
 * Fallo H (orden consolidada del usuario 2026-12-05, Prioridad 1 §1.1): the GPU device
 * observatory — SERIE ROJA, FORMA BASELINE (main's real semantics, unchanged): every
 * environment bring-up is a whole `createWebGpu()` with a fresh device, and the helper's
 * `WebGpu.close()` deliberately skips `device.close()` (upstream TODO(b/428866400),
 * androidx.webgpu 1.0.0-alpha06 helper/WebGpu.kt:203) — so the count GROWS by one per
 * reading-mode change and nothing ever closes one. The anchor evidence is the user's B3 test:
 * ten consecutive mode changes in EXPERIMENTAL froze the exit/back gestures, force-closed the
 * app and restarted SystemUI, while HQ does not do any of that.
 *
 * With the fix (branch fix/fallo-h) this same API counts the app-level device POOL: a reuse is
 * not a creation, ten mode changes read deviceCount=1, and the safety net (§1.3) reads
 * [openDevices] live. The contract tests against this API are the red series' own — they fail
 * here on purpose and enter green with the fix branch.
 */
object GpuDeviceObservatory {

    /** The count of devices created this session ([deviceCount] — the line's N). */
    private val created = AtomicInteger()

    /** Devices whose close was actually counted (main never closes one — b/428866400). */
    private val closed = AtomicInteger()

    /** Devices the driver reported lost (main registers no device-lost observation). */
    private val lost = AtomicInteger()

    /**
     * One environment came up. BASELINE: main has no reuse — every bring-up is a fresh
     * createWebGpu() with a new device, whatever the caller believes, so [createdNewDevice] is
     * ignored on purpose and the ledger grows per mode change (the leak the fix removes).
     */
    fun onEnvAcquired(createdNewDevice: Boolean, source: String) {
        created.incrementAndGet()
    }

    /**
     * One environment was released. BASELINE: main never closes the device — WebGpu.close()
     * skips it (upstream TODO(b/428866400)) — a release moves nothing in the ledger.
     */
    fun onEnvReleased() = Unit

    /** A device actually closed. BASELINE: never happens on main (b/428866400). */
    fun onDeviceClosed(source: String) = Unit

    /** The device-lost callback fired. BASELINE: main registers no such observation. */
    fun onDeviceLost(reason: Int, message: String) = Unit

    /** Devices created this session. */
    fun deviceCount(): Int = created.get()

    /** Devices actually closed this session. */
    fun closedCount(): Int = closed.get()

    /** Devices the driver reported lost this session. */
    fun lostCount(): Int = lost.get()

    /** Created minus closed — what the safety net compares against its threshold. */
    fun openDevices(): Int = created.get() - closed.get()

    /** The viewer wires the reader's degradation path here (§1.3). BASELINE: stored, never fired. */
    fun wireDegradeToHq(hook: () -> Unit) = Unit

    /** Fires the safety net (§1.3). BASELINE: main has no net. */
    fun degradeToHq() = Unit

    /** Tests only: a clean ledger per test (the process singleton has no other reset path). */
    fun resetForTest() {
        created.set(0)
        closed.set(0)
        lost.set(0)
    }
}
