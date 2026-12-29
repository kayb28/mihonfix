package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

/**
 * Upload plan of the GLES backend (orden del usuario 2026-12-08: «debe entregar la misma o
 * mayor calidad que WebGPU»): how a decoded tile band's pixels reach the GPU texture.
 *
 * GLES 3's pixel-store state (GL_UNPACK_ROW_LENGTH / GL_UNPACK_SKIP_PIXELS /
 * GL_UNPACK_SKIP_ROWS) lets the DRIVER walk the source frame's rows itself, so a banded tile
 * of a decoded frame uploads STRIDED straight from the decoder buffer — no staging, no CPU
 * copy, no re-pack. The WebGPU-era path re-packed every tile's rows to Dawn's 256-byte copy
 * stride into a CPU staging buffer first (a full-tile copy per page, plus a page-sized
 * grow-only scratch buffer that lived until the renderer stopped); the same pixels now make
 * the same texture without either. Quality is untouched by construction: the strided upload
 * moves the tile's EXACT source pixels, the very rectangle the staging repack copied.
 */
object GlesUploadPolicy {

    /**
     * One tile upload's pixel-store setup: [rowLengthPx] is GL_UNPACK_ROW_LENGTH in pixels
     * (0 = tight rows, GL reads the transfer width), [skipPixels]/[skipRows] address the
     * tile's band inside the source buffer (GL_UNPACK_SKIP_PIXELS / GL_UNPACK_SKIP_ROWS),
     * and [stagingBytes] is how much CPU staging the upload needs — always 0 here.
     */
    data class StridedUpload(
        val rowLengthPx: Int,
        val skipPixels: Int,
        val skipRows: Int,
        val stagingBytes: Int,
    )

    /**
     * A tile band of a full decoded frame: the driver reads [GpuTilePlanPolicy.Tile.width]
     * pixels per row from the tile's X band, hopping [frameWidth]-pixel rows, starting at the
     * tile's source rectangle. Zero staging bytes — the frame buffer is read in place.
     */
    fun bandedTileUpload(frameWidth: Int, tile: GpuTilePlanPolicy.Tile): StridedUpload {
        require(frameWidth > 0) { "Invalid frame width $frameWidth" }
        require(tile.width > 0 && tile.height > 0) { "Invalid tile size ${tile.width}x${tile.height}" }
        require(tile.sourceX >= 0 && tile.sourceY >= 0) { "Negative tile origin ${tile.sourceX},${tile.sourceY}" }
        require(tile.sourceX.toLong() + tile.width <= frameWidth) {
            "Tile band ${tile.sourceX}+${tile.width} exceeds frame width $frameWidth"
        }
        return StridedUpload(
            rowLengthPx = frameWidth,
            skipPixels = tile.sourceX,
            skipRows = tile.sourceY,
            stagingBytes = 0,
        )
    }

    /**
     * A tight region-tile buffer (one band decoded alone by the decoder's
     * `decode(region, sampleSize)` — its pixels are exactly [width] x [height]): tight rows,
     * no skips, zero staging.
     */
    fun tightUpload(width: Int, height: Int): StridedUpload {
        require(width > 0 && height > 0) { "Invalid tile size ${width}x$height" }
        return StridedUpload(
            rowLengthPx = 0,
            skipPixels = 0,
            skipRows = 0,
            stagingBytes = 0,
        )
    }
}
