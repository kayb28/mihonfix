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
}
