package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * S1 ciclo 4 (orden 2026-12-05 «port del mecanismo del visor HQ»): the ported ceiling
 * contract — the tile slicing follows the REAL limit of the device that exists
 * (`device.getLimits().maxTextureDimension2D`, the HQ's own read), never the adapter's
 * claim; the spec default 8192 when the real limit is unreadable.
 *
 * The fixtures are the two ceilings the order names (8192 spec default / 16384 the
 * baseline's requested tier) over the real repro page (JPEG 800x49740, cap. 373 p.2): the
 * S1DIAG dump proves the adapter claimed at least 16384 (the bands planned at the claim
 * were 800x16384) while those bands never rendered — a device whose REAL limit is 8192 must
 * slice at 8192, exactly what the HQ mechanism does on this same device.
 */
class DeviceTextureLimitPolicyTest {

    @Test
    fun `the ceiling follows the real device limit, never the adapter claim`() {
        DeviceTextureLimitPolicy.slicingCeiling(deviceLimit = 8192, adapterClaim = 16384) shouldBe 8192
    }

    @Test
    fun `a device that really delivers 16384 keeps its 16384 ceiling`() {
        DeviceTextureLimitPolicy.slicingCeiling(deviceLimit = 16384, adapterClaim = 16384) shouldBe 16384
    }

    @Test
    fun `unreadable real limit means the spec default, never the claim`() {
        DeviceTextureLimitPolicy.slicingCeiling(deviceLimit = null, adapterClaim = 16384) shouldBe 8192
        DeviceTextureLimitPolicy.slicingCeiling(deviceLimit = null, adapterClaim = null) shouldBe 8192
    }

    @Test
    fun `the repro 800x49740 slices into bands that fit a real 8192 device`() {
        val ceiling = DeviceTextureLimitPolicy.slicingCeiling(deviceLimit = 8192, adapterClaim = 16384)
        val tiles = GpuTilePlanPolicy.planTiles(width = 800, height = 49740, maxDimension = ceiling)
        tiles.shouldHaveSize(7)
        (tiles.all { it.width <= ceiling && it.height <= ceiling }) shouldBe true
        tiles.sumOf { it.height.toLong() } shouldBe 49740L
    }

    @Test
    fun `the repro at a real 16384 device limit keeps today four bands`() {
        val ceiling = DeviceTextureLimitPolicy.slicingCeiling(deviceLimit = 16384, adapterClaim = 16384)
        val tiles = GpuTilePlanPolicy.planTiles(width = 800, height = 49740, maxDimension = ceiling)
        tiles.shouldHaveSize(4)
        tiles.sumOf { it.height.toLong() } shouldBe 49740L
    }

    // ----- S1 ciclo 5 (orden 2026-12-05 + ENMIENDA v1): the region route's band ceiling -----
    //
    // The fork.51 S1DIAG dump (2026-12-04, blocks 18:02/18:08): deviceLimit=16384 (the REAL
    // device limit — the ciclo-4 port was a no-op THERE), every band «texture ok» at
    // 800x16384, decode and placement correct, zero errors — textures created but never
    // drawn. The HQ renders these same pages on this same device slicing at its EFFECTIVE
    // default (4096, ca.mpreg WebGpuRenderer). The region route's ceiling is therefore the
    // real limit CAPPED at that default — never above 4096, never above the device.

    @Test
    fun `the region route's band ceiling caps the real limit at the HQ effective default`() {
        DeviceTextureLimitPolicy.regionBandCeiling(deviceLimit = 16384) shouldBe 4096
        DeviceTextureLimitPolicy.regionBandCeiling(deviceLimit = 8192) shouldBe 4096
    }

    @Test
    fun `a device weaker than the HQ default keeps its real ceiling`() {
        DeviceTextureLimitPolicy.regionBandCeiling(deviceLimit = 2048) shouldBe 2048
        DeviceTextureLimitPolicy.regionBandCeiling(deviceLimit = 4096) shouldBe 4096
    }

    @Test
    fun `unreadable real limit means the HQ effective default`() {
        DeviceTextureLimitPolicy.regionBandCeiling(deviceLimit = null) shouldBe 4096
    }

    // The order's own split (§1.4), computed exactly: p2 800x49740 -> 12x4096 + 588 = 13
    // bands; p3 800x48309 -> 11x4096 + 3253 = 12 bands (the order flagged 3275 as to-be-
    // computed; the exact remainder is 3253). 13 bands is WHY the amendment raises the
    // frame's quad budget to 16: at 12 the upload's loud require would reject p2.
    @Test
    fun `the repro 800x49740 at the HQ ceiling makes 13 bands that fit the amended budget`() {
        val ceiling = DeviceTextureLimitPolicy.regionBandCeiling(deviceLimit = 16384)
        val tiles = GpuTilePlanPolicy.planTiles(width = 800, height = 49740, maxDimension = ceiling)
        tiles.shouldHaveSize(13)
        (tiles.size <= 16) shouldBe true
        (tiles.all { it.width <= 800 && it.height <= ceiling }) shouldBe true
        tiles.sumOf { it.height.toLong() } shouldBe 49740L
    }

    @Test
    fun `the repro 800x48309 at the HQ ceiling makes 12 bands, exact split`() {
        val ceiling = DeviceTextureLimitPolicy.regionBandCeiling(deviceLimit = 16384)
        val tiles = GpuTilePlanPolicy.planTiles(width = 800, height = 48309, maxDimension = ceiling)
        tiles.shouldHaveSize(12)
        tiles.first().height shouldBe 4096
        tiles.last().height shouldBe 3253
        tiles.sumOf { it.height.toLong() } shouldBe 48309L
    }
}
