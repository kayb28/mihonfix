package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

/**
 * S1 RUTA B (orden del usuario 2026-12-05 «kill-switch de la ruta por regiones + garantía
 * de 1 tesela», §1.2, sucesora de code(57)/code(58)): the single-tile guarantee — every
 * page ends in EXACTLY one texture. The only drawing path PROVEN on the user's device is
 * the 1-tile full-frame (p1/p4/p5 draw in every dump while no region band ever has —
 * S1DIAG 2026-12-04 22:26/22:55), so a frame that exceeds ONE texture in any dimension
 * is never placed as delivered: that is the multi-tile draw stretch that never draws on
 * this device. The ladder jumps to the first proportional sample rung (1..32,
 * [FrameDecodeTrustPolicy]'s own rung semantics) whose EXPECTED size fits one texture —
 * the device's REAL limit ([DeviceTextureLimitPolicy.slicingCeiling]: spec floor 8192
 * when unreadable, the fork.49 corner) — aspect intact (the rung is proportional, the
 * 1.25x proportionality guard stays the ladder's own). Ladder exhausted → today's
 * conduct: the error state, retryable — never worse. The signed cost: the giants stay
 * VISIBLE but soft (p2 800x49740 → 200x12435 at the real 16384 limit; p3 800x48309 →
 * 200x12078) — RUTA B guarantees VISIBILITY, not parity.
 *
 * SERIE ROJA (forma baseline — la garantía aún no está cableada): today every decoded
 * frame is stored as delivered and the ladder steps only for trust/OOM, so here every
 * frame "fits" and no texture-fit rung exists; the fix branch wires the real decision
 * and the contract tests (SingleTileFramePolicyTest) go green with it.
 */
object SingleTileFramePolicy {

    /** SERIE ROJA baseline: today every frame is stored as delivered — no one-texture guard. */
    fun fitsOneTexture(frameWidth: Int, frameHeight: Int, deviceLimit: Int): Boolean = true

    /** SERIE ROJA baseline: no texture-fit rung exists today — the ladder never jumps for size. */
    fun sampleRungFor(referenceWidth: Int, referenceHeight: Int, deviceLimit: Int): Int? = 1

    /** SERIE ROJA baseline: the BitmapFactory fallback starts at the pixel-budget sample only. */
    fun fallbackStartSample(boundsWidth: Int, boundsHeight: Int, deviceLimit: Int): Int =
        FrameDecodeTrustPolicy.firstSampleFittingBudget(
            width = boundsWidth,
            height = boundsHeight,
            maxPixels = FrameDecodeTrustPolicy.FALLBACK_BUDGET_PIXELS,
        )
}
