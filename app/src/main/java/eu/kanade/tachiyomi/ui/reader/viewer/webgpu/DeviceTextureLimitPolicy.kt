package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

/**
 * S1 ciclo 4 (orden del usuario 2026-12-05 «port del mecanismo del visor HQ al EXPERIMENTAL»):
 * pure decision for the EXPERIMENTAL viewer's tile-slicing ceiling — WHICH read of the GPU
 * the slicing follows.
 *
 * The verified S1 black-page bug lives here in BASELINE form: every slicing site reads the
 * ADAPTER's CLAIM (`adapter.getLimits().maxTextureDimension2D` — [AndroidxWebGpuSurfaceRenderer]'s
 * `maxTextureDimension()`, `createFromImage()` and `uploadRegionTile()`), never the limit of
 * the DEVICE that actually exists. On the user's device the claim says 16384: the giant pages'
 * region bands planned at the claim (800x16384, tiles=4, uploaded 4/4, ZERO errors — S1DIAG
 * 2026-12-04 16:42–16:46) were created and placed but never rendered — BLACK pages with the
 * geometry right (only the region-route pages; the full-frame ones drew fine), and the
 * observatory ends at the placement, so nothing caught it.
 *
 * The HQ's own mechanism never makes the claim its ceiling: its library requests the device
 * and takes `device.getLimits().maxTextureDimension2D` (ca.mpreg.webgpuviewer's WebGpuRenderer
 * sets its `maxTextureDimension2D` from the device it got, default 4096, then slices its pages
 * at that real limit — Image.Level.upload) — the same androidx.webgpu 1.0.0-alpha06 the fork
 * compiles, which is why the HQ draws these same pages on this same device and the port is
 * field-proven.
 *
 * The red series ([DeviceTextureLimitPolicyTest]) encodes the CONTRACT the port must reach:
 * the ceiling follows the REAL device limit — never the adapter's claim, whatever it says —
 * with the spec default 8192 only when the real limit is unreadable.
 */
object DeviceTextureLimitPolicy {

    /**
     * The tile-slicing ceiling for a page frame on this device.
     *
     * BASELINE (red series): the adapter's CLAIM is the ceiling — exactly the conduct the
     * three slicing sites carry today (claim when readable, spec default when not), which is
     * what planned the never-rendered 800x16384 bands. The port replaces the body:
     * [deviceLimit] — the real limit of the device that actually exists — is the ceiling,
     * whatever the adapter claims.
     *
     * @param deviceLimit `device.getLimits().maxTextureDimension2D` — the real limit of the
     * device that exists; null when unreadable.
     * @param adapterClaim `adapter.getLimits().maxTextureDimension2D` — the input this
     * mechanism REFUSES as a ceiling (the baseline's); a parameter so the decision is
     * testable against it.
     */
    fun slicingCeiling(deviceLimit: Int?, adapterClaim: Int? = null): Int =
        adapterClaim?.takeIf { it > 0 } ?: GpuTilePlanPolicy.SPEC_DEFAULT_TEXTURE_DIMENSION_2D
}
