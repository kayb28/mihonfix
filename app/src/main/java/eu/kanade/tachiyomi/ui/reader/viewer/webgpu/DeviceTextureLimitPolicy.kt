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
     * S1 ciclo 5 (orden 2026-12-05 + ENMIENDA v1 «techo efectivo de banda = default del HQ»):
     * the HQ's EFFECTIVE slicing default — [GpuTilePlanPolicy]-independent, the ceiling
     * ca.mpreg:webgpuviewer's WebGpuRenderer actually slices giant pages at and DRAWS them
     * with on the user's device (its `maxTextureDimension2D` field's default is 4096 before
     * init). The fork.51 S1DIAG dump proved the EXPERIMENTAL's 800x16384 bands (planned at
     * the device's real 16384) get created «texture ok» but never rendered, while the HQ
     * renders these same pages — so the region route's bands are planned at the real limit
     * CAPPED at this default, never above it.
     */
    const val HQ_EFFECTIVE_BAND_CEILING = 4096

    /**
     * S1 ciclo 5 (orden 2026-12-05 + ENMIENDA v1 «techo efectivo de banda = default del HQ»):
     * the REGION route's band ceiling — the real device limit CAPPED at the HQ's effective
     * default ([HQ_EFFECTIVE_BAND_CEILING]). Fork.51's S1DIAG dump (2026-12-04) proved the
     * uncapped bands (800x16384 planned at this device's real 16384) get created «texture
     * ok» but never drawn, while the HQ renders these same pages slicing at its 4096
     * default — so the region bands are planned at min(real limit, 4096): never above the
     * HQ default, never above the device (a weaker device keeps its own ceiling). The real
     * limit stays the REFERENCE everywhere else: the S1DIAG line logs it, the per-band
     * guard ([GlesSurfaceRenderer.uploadRegionTile]) and the full-frame route
     * ([GlesSurfaceRenderer.createFromImage]) keep [slicingCeiling] uncapped.
     * The only wire for this decision is AndroidxWebGpuBaseViewer.decodeAndUpload's
     * tilesFor() call.
     */
    fun regionBandCeiling(deviceLimit: Int?): Int =
        slicingCeiling(deviceLimit).coerceAtMost(HQ_EFFECTIVE_BAND_CEILING)

    /**
     * The tile-slicing ceiling for a page frame on this device: [deviceLimit] — the REAL
     * limit of the device that actually exists (`device.getLimits().maxTextureDimension2D`)
     * — never [adapterClaim] (what `adapter.getLimits()` claims: the input this mechanism
     * refuses, kept as a parameter so the decision is testable against it — the baseline's
     * ceiling, and the never-rendered 800x16384 bands'). The spec default 8192 when the
     * real limit is unreadable.
     */
    fun slicingCeiling(deviceLimit: Int?, adapterClaim: Int? = null): Int =
        // Cap absurd reads: no real device exceeds 32768, and an unbounded ceiling
        // would defeat tiling (and overflow downstream size math).
        deviceLimit?.takeIf { it > 0 }?.coerceAtMost(32768)
            ?: GpuTilePlanPolicy.SPEC_DEFAULT_TEXTURE_DIMENSION_2D
}
