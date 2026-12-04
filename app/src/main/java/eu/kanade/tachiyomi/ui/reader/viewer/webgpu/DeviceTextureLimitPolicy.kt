package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

/**
 * S1 ciclo 4 (orden del usuario 2026-12-05 «port del mecanismo del visor HQ al EXPERIMENTAL»):
 * pure decision for the EXPERIMENTAL viewer's tile-slicing ceiling — WHICH read of the GPU
 * the slicing follows.
 *
 * The ported HQ mechanism: the HQ's own library (ca.mpreg:webgpuviewer, the same
 * androidx.webgpu 1.0.0-alpha06 the fork compiles) never makes the ADAPTER's claim its
 * ceiling — it requests a device, then takes the limit of the DEVICE it actually got
 * (`device.getLimits().maxTextureDimension2D`; WebGpuRenderer's `maxTextureDimension2D`,
 * default 4096 before init) and slices its pages at that real limit (Image.Level.upload).
 * That is why the HQ draws the S1 giant pages (JPEG 800x49740) on the user's device while
 * the EXPERIMENTAL rendered them BLACK: the EXPERIMENTAL's three slicing sites all read the
 * adapter's CLAIM (`adapter.getLimits()`, which says 16384 there), so the region bands were
 * planned at the claim (800x16384, tiles=4, uploaded 4/4, ZERO errors — S1DIAG 2026-12-04
 * 16:42–16:46), created and placed but never rendered — over the device's real limit. The
 * port moves every slicing decision to the real limit of the device that exists.
 *
 * When the real limit is unreadable the ceiling falls to the spec default 8192 — the floor
 * every adapter must support (Fallo F ciclo 2's reasoning), bit-for-bit fork.49's
 * unreadable-corner behavior: a lower ceiling there could trip the quad budget's loud
 * failure for pages fork.49 still drew.
 */
object DeviceTextureLimitPolicy {

    /**
     * The tile-slicing ceiling for a page frame on this device: [deviceLimit] — the REAL
     * limit of the device that actually exists (`device.getLimits().maxTextureDimension2D`)
     * — never [adapterClaim] (what `adapter.getLimits()` claims: the input this mechanism
     * refuses, kept as a parameter so the decision is testable against it — the baseline's
     * ceiling, and the never-rendered 800x16384 bands'). The spec default 8192 when the
     * real limit is unreadable.
     */
    fun slicingCeiling(deviceLimit: Int?, adapterClaim: Int? = null): Int =
        deviceLimit?.takeIf { it > 0 } ?: GpuTilePlanPolicy.SPEC_DEFAULT_TEXTURE_DIMENSION_2D
}
