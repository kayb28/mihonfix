package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * Serie roja evidence/gles-backend-red (orden del usuario 2026-12-08 «busca una alternativa a
 * webgpu y métela en ese visor — debe entregar la misma o mayor calidad que WebGPU»): the
 * zero-staging upload contract. GLES 3's pixel-store (GL_UNPACK_ROW_LENGTH / SKIP_PIXELS /
 * SKIP_ROWS) lets a tile band's pixels go from the decoder buffer to the GPU texture STRIDED —
 * the driver walks the frame's rows itself. The WebGPU-era path re-packed every tile's rows
 * to Dawn's 256-byte copy stride in a CPU staging buffer first (a full-tile copy per page);
 * this contract bans staging from every plan.
 */
class GlesUploadPolicyTest {

    @Test
    fun `a banded tile of a full frame uploads strided with ZERO staging bytes`() {
        val tile = GpuTilePlanPolicy.Tile(sourceX = 0, sourceY = 16384, width = 800, height = 4096)
        val plan = GlesUploadPolicy.bandedTileUpload(frameWidth = 800, tile = tile)
        plan.stagingBytes shouldBe 0
        plan.rowLengthPx shouldBe 800
        plan.skipPixels shouldBe 0
        plan.skipRows shouldBe 16384
    }

    @Test
    fun `the strided plan addresses the tile's X band too - skipPixels and skipRows`() {
        val tile = GpuTilePlanPolicy.Tile(sourceX = 400, sourceY = 8192, width = 400, height = 4096)
        val plan = GlesUploadPolicy.bandedTileUpload(frameWidth = 800, tile = tile)
        plan.skipPixels shouldBe 400
        plan.skipRows shouldBe 8192
        plan.rowLengthPx shouldBe 800
        plan.stagingBytes shouldBe 0
    }

    @Test
    fun `a tight region-tile buffer uploads tight - row length 0 and no skips`() {
        val plan = GlesUploadPolicy.tightUpload(width = 800, height = 4096)
        plan.rowLengthPx shouldBe 0
        plan.skipPixels shouldBe 0
        plan.skipRows shouldBe 0
        plan.stagingBytes shouldBe 0
    }

    @Test
    fun `every plan disables staging - the WebGPU-era CPU repack is gone`() {
        val tiles = listOf(
            GpuTilePlanPolicy.Tile(sourceX = 0, sourceY = 0, width = 800, height = 16384),
            GpuTilePlanPolicy.Tile(sourceX = 0, sourceY = 16384, width = 800, height = 4096),
            GpuTilePlanPolicy.Tile(sourceX = 0, sourceY = 0, width = 1080, height = 1920),
        )
        tiles.forEach { tile ->
            // FIJO-255-03: a band cannot exceed its frame (bloque C, bajo 25:
            // policies validate inputs); the 1080 tile lives in a 1080 frame.
            val frameWidth = maxOf(800, tile.sourceX + tile.width)
            GlesUploadPolicy.bandedTileUpload(frameWidth = frameWidth, tile = tile).stagingBytes shouldBe 0
        }
        GlesUploadPolicy.tightUpload(1600, 2400).stagingBytes shouldBe 0
    }
}
