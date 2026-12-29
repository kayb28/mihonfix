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
 * when unreadable, the fork.49 corner) — aspect intact (the rung is proportional; the
 * ladder's own 1.25x proportionality guard stays). Ladder exhausted → today's conduct:
 * the error state, retryable — never worse, never multi-tile. The signed cost: the giants
 * stay VISIBLE but soft (p2 800x49740 → 200x12435 at the real 16384 limit; p3 800x48309
 * → 200x12078) — RUTA B guarantees VISIBILITY, not parity.
 *
 * CALIDAD TOTAL (orden del usuario 2026-12-09): this guarantee is now the FALLBACK FLOOR
 * of the vertical modes — the region route plans every mode's tall pages on the native
 * GLES backend (fork.64 retired androidx.webgpu, whose multi-tile bug this guarantee was
 * built against), so the guarantee only binds the full-frame ladder a page falls to when
 * the region route ABORTS (a band that will not decode, an out-of-memory band, a failed
 * texture upload or assembly): the giant degrades to one texture and stays visible,
 * never black. The horizontal pager keeps its guarantee-off conduct exactly as P2 left
 * it (fork.52: a giant trusted frame places as delivered).
 *
 * CICLO LIVE (reporte de dispositivo del 2026-12-09 «las grandes quedan en negro», sobre
 * fork.66): the guarantee is UNIVERSAL again — every mode, the horizontal pager included.
 * The fork.66 round falsified the "the bug lived in androidx.webgpu" theory: the GLES
 * backend's webtoon giants (S1DIAG 2026-12-08 18:32: 13/13 and 11/11 bands «texture ok»,
 * placement correct) stayed BLACK while the 1-tile full-frames drew in the same session —
 * the multi-tile DRAW is dead on this device in the continuous viewers of BOTH backends.
 * No mode hands the draw a multi-tile page now: the giants ride this single-tile soft
 * floor plus the LIVE hi-res layer ([TallPageHiResPolicy.regionForLive]), which delivers
 * the reading window at native resolution. A future device round that proves the
 * multi-tile draw re-arms the region route by policy alone.
 */
object SingleTileFramePolicy {

    /**
     * Whether the frame fits ONE texture in every dimension, measured against the
     * device's REAL limit ([DeviceTextureLimitPolicy.slicingCeiling]: the spec floor
     * 8192 when unreadable — the fork.49 corner, bit for bit).
     */
    fun fitsOneTexture(frameWidth: Int, frameHeight: Int, deviceLimit: Int): Boolean {
        val limit = DeviceTextureLimitPolicy.slicingCeiling(deviceLimit)
        return frameWidth in 1..limit && frameHeight in 1..limit
    }

    /**
     * The first proportional sample rung (1..32) whose EXPECTED size fits one texture —
     * the rung the ladder jumps to when a frame exceeds one texture (the native rung 1
     * for a page that already fits). Null when even x32 cannot fit: the ladder is
     * exhausted → today's conduct (the error state, retryable).
     */
    fun sampleRungFor(referenceWidth: Int, referenceHeight: Int, deviceLimit: Int): Int? {
        var sample = 1
        while (sample <= FrameDecodeTrustPolicy.MAX_SAMPLE) {
            val expected = FrameDecodeTrustPolicy.expectedSampledSize(referenceWidth, referenceHeight, sample)
            if (expected != null && fitsOneTexture(expected.width, expected.height, deviceLimit)) {
                return sample
            }
            sample *= 2
        }
        return null
    }

    /**
     * The BitmapFactory fallback's starting rung: the first sample that fits BOTH the
     * pixel budget (fork.49's own start, [FrameDecodeTrustPolicy.FALLBACK_BUDGET_PIXELS])
     * and ONE texture (RUTA B's guarantee) — the fallback may never start below the
     * rung that fits.
     */
    fun fallbackStartSample(boundsWidth: Int, boundsHeight: Int, deviceLimit: Int): Int {
        // Null (never fits) caps at MAX_SAMPLE, same start as before.
        val byPixels = FrameDecodeTrustPolicy.firstSampleFittingBudgetOrNull(
            width = boundsWidth,
            height = boundsHeight,
            maxPixels = FrameDecodeTrustPolicy.FALLBACK_BUDGET_PIXELS,
        ) ?: FrameDecodeTrustPolicy.MAX_SAMPLE
        val byTexture = sampleRungFor(boundsWidth, boundsHeight, deviceLimit)
            ?: FrameDecodeTrustPolicy.MAX_SAMPLE
        return maxOf(byPixels, byTexture)
    }

    /**
     * P2 (ORDEN COMPLEMENTARIA §1, Prioridad 2 «kill-switch por modo»): the mode-aware
     * fallback start — [V usuario B2, 2026-12-05]: the horizontal pager drew PERFECT in
     * fork.52, where the BitmapFactory fallback started at the PIXEL-BUDGET rung alone;
     * the one-texture rung is RUTA B's guarantee, which belongs to the VERTICAL modes
     * only. With the guarantee off (the horizontal pager) the start is exactly fork.52's:
     * the pixel-budget rung — never worse than what drew PERFECT. With the guarantee on
     * (the vertical modes) the start stays exactly RUTA B's: never below the rung that
     * fits one texture.
     */
    fun fallbackStartSample(
        boundsWidth: Int,
        boundsHeight: Int,
        deviceLimit: Int,
        singleTileGuarantee: Boolean,
    ): Int {
        if (!singleTileGuarantee) {
            return FrameDecodeTrustPolicy.firstSampleFittingBudgetOrNull(
                width = boundsWidth,
                height = boundsHeight,
                maxPixels = FrameDecodeTrustPolicy.FALLBACK_BUDGET_PIXELS,
            ) ?: FrameDecodeTrustPolicy.MAX_SAMPLE
        }
        return fallbackStartSample(boundsWidth, boundsHeight, deviceLimit)
    }
}
