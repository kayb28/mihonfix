package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

/**
 * Fallo H (orden consolidada del usuario 2026-12-05, Prioridad 1 §1.3): the safety net's pure
 * decision. The fix (§1.2) reuses ONE device, so a healthy session sits at 1 device open in
 * [GpuDeviceObservatory]; only a fix failure or a driver leak pushes more devices open without
 * a close — and past the order's threshold the EXPERIMENTAL backend degrades to HQ for the
 * rest of the session, so the user's phone survives (B3, [V] user test: the leak froze the
 * exit/back gestures, force-closed the app and restarted SystemUI) even when the fix itself
 * fails on some driver.
 */
object GpuDeviceLeakPolicy {

    /**
     * Devices open (created, never closed) above this trip the net — the order's §1.3 line:
     * "si deviceCount > 3 sin cierre en una sesión → WARN registrado + degradación a HQ el
     * resto de la sesión".
     */
    const val OPEN_DEVICE_DEGRADE_THRESHOLD = 3

    /**
     * Whether the safety net trips: strictly MORE than [threshold] devices open without a
     * close. Exactly 3 holds — the pooled device plus two controlled device-lost rebuilds is a
     * session the reader can still finish on; the fourth un-closed device is a leak nobody's
     * phone survives.
     */
    fun shouldDegrade(openDevices: Int, threshold: Int = OPEN_DEVICE_DEGRADE_THRESHOLD): Boolean =
        openDevices > threshold.coerceAtLeast(0)
}
