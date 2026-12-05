package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * S1 RUTA B (orden del usuario 2026-12-05 «kill-switch de la ruta por regiones + garantía
 * de 1 tesela», §1.2/§3): the single-tile guarantee contract — every page ends in
 * EXACTLY one texture. The fixtures are the order's own: the repro p2 800x49740 and p3
 * 800x48309 (cap. 373) against the user's device's REAL limit (16384 — the S1DIAG dump
 * 2026-12-04 22:26/22:55 over fork.52), where the giants land on the 200px-wide single
 * tile the user signed for (sample 4), and the spec-floor 8192 corner of fork.49.
 */
class SingleTileFramePolicyTest {

    @Test
    fun `a trusted giant frame does NOT fit one texture - it is never placed as delivered`() {
        SingleTileFramePolicy.fitsOneTexture(800, 49740, 16384) shouldBe false
        SingleTileFramePolicy.fitsOneTexture(400, 24870, 16384) shouldBe false
        SingleTileFramePolicy.fitsOneTexture(800, 16400, 16384) shouldBe false
    }

    @Test
    fun `the p2 repro jumps to the 200x12435 single tile at the real 16384 limit`() {
        SingleTileFramePolicy.sampleRungFor(800, 49740, 16384) shouldBe 4
        val expected = FrameDecodeTrustPolicy.expectedSampledSize(800, 49740, 4)!!
        expected.width shouldBe 200
        expected.height shouldBe 12435
        SingleTileFramePolicy.fitsOneTexture(expected.width, expected.height, 16384) shouldBe true
    }

    @Test
    fun `the p3 repro jumps to the 200x12078 single tile (the order's exact split)`() {
        SingleTileFramePolicy.sampleRungFor(800, 48309, 16384) shouldBe 4
        val expected = FrameDecodeTrustPolicy.expectedSampledSize(800, 48309, 4)!!
        expected.width shouldBe 200
        expected.height shouldBe 12078
        SingleTileFramePolicy.fitsOneTexture(expected.width, expected.height, 16384) shouldBe true
    }

    @Test
    fun `the spec-floor 8192 corner keeps p2 inside ONE tile - x8, never above the device`() {
        SingleTileFramePolicy.sampleRungFor(800, 49740, 8192) shouldBe 8
        val expected = FrameDecodeTrustPolicy.expectedSampledSize(800, 49740, 8)!!
        expected.height shouldBe 6218
        SingleTileFramePolicy.fitsOneTexture(expected.width, expected.height, 8192) shouldBe true
    }

    @Test
    fun `the BitmapFactory fallback starts at a sample that fits one texture too`() {
        // p2 by pixels alone needs only x2 (9.9MP fits the 32Mi budget); one texture
        // demands x4 — the fallback may never start below the tile that fits.
        SingleTileFramePolicy.fallbackStartSample(800, 49740, 16384) shouldBe 4
        SingleTileFramePolicy.fallbackStartSample(1080, 1920, 16384) shouldBe 1
    }

    @Test
    fun `a normal page fits one texture natively - bit for bit, no rung jump`() {
        SingleTileFramePolicy.fitsOneTexture(1080, 1920, 16384) shouldBe true
        SingleTileFramePolicy.fitsOneTexture(800, 4096, 4096) shouldBe true
        SingleTileFramePolicy.sampleRungFor(1080, 1920, 16384) shouldBe 1
    }

    @Test
    fun `a page no rung can fit exhausts the ladder - the error state, never multi-tile`() {
        // 300000/32 = 9375 > 8192: even the x32 ceiling cannot fit it in one texture.
        SingleTileFramePolicy.sampleRungFor(300000, 300000, 8192) shouldBe null
    }

    // ------------------------------------- P2 (ORDEN COMPLEMENTARIA §1, kill-switch por modo)

    // [V usuario B2, 2026-12-05]: the horizontal pager drew PERFECT in fork.52 — its fallback
    // started at the PIXEL-BUDGET rung alone (x2 for the 800x49740 repro), not at the
    // one-texture rung (x4): that guarantee belongs to the vertical modes (RUTA B), and the
    // uniform kill-switch (fork.53) had crept it into the horizontal fallback too.
    @Test
    fun `P2 the horizontal fallback starts at the pixel-budget rung - fork.52 native conduct`() {
        SingleTileFramePolicy.fallbackStartSample(800, 49740, 16384, singleTileGuarantee = false) shouldBe 2
    }

    @Test
    fun `P2 the vertical fallback keeps starting at the one-texture rung - RUTA B intact`() {
        SingleTileFramePolicy.fallbackStartSample(800, 49740, 16384, singleTileGuarantee = true) shouldBe 4
        SingleTileFramePolicy.fallbackStartSample(1080, 1920, 16384, singleTileGuarantee = true) shouldBe 1
    }
}
