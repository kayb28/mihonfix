package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

/**
 * Fallo H (orden consolidada del usuario 2026-12-05, Prioridad 1 §1.3): the safety net's pure
 * decision — SERIE ROJA, FORMA BASELINE (main): there is no net. With the fix (branch
 * fix/fallo-h) the app-level pool keeps ONE device, and more than 3 devices open without a
 * close in one session means the fix itself failed on some driver: the EXPERIMENTAL backend
 * then degrades to HQ for the rest of the session so the user's phone survives (the order's B3
 * evidence: the leak froze the gestures, force-closed the app and restarted SystemUI).
 */
object GpuDeviceLeakPolicy {

    /**
     * Devices open (created, never closed) above this trip the net — the order's §1.3 line:
     * "si deviceCount > 3 sin cierre en una sesión → WARN + degradación a HQ".
     */
    const val OPEN_DEVICE_DEGRADE_THRESHOLD = 3

    /**
     * Whether the safety net trips: strictly MORE than [threshold] devices open without a
     * close. BASELINE: main has no net — always false, the contract test that expects true at 4
     * fails here on purpose and goes green with the fix branch.
     */
    fun shouldDegrade(openDevices: Int, threshold: Int = OPEN_DEVICE_DEGRADE_THRESHOLD): Boolean =
        false
}
