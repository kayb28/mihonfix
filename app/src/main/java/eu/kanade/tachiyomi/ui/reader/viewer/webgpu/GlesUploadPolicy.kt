package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

/**
 * SKELETON of the GLES upload plan (serie roja evidence/gles-backend-red): how a decoded tile
 * band's pixels reach the GPU texture.
 *
 * Current behavior (fork.63, androidx.webgpu/Dawn): Dawn enforces WebGPU's 256-byte copy
 * stride, so EVERY tile upload re-packed its rows into a CPU staging buffer first
 * (AndroidxWebGpuSurfaceRenderer.uploadTilePixels / uploadTileBufferPixels) — a full-tile copy
 * per page. This skeleton answers exactly what the fork does TODAY; the contract tests of the
 * serie roja demand the zero-staging GLES answers and fail against it.
 */
object GlesUploadPolicy {

    /**
     * One tile upload's pixel-store setup: [rowLengthPx] is GL_UNPACK_ROW_LENGTH in pixels
     * (0 = tight rows), [skipPixels]/[skipRows] address the tile's band inside the source
     * buffer, and [stagingBytes] is how much CPU staging the upload needs.
     */
    data class StridedUpload(
        val rowLengthPx: Int,
        val skipPixels: Int,
        val skipRows: Int,
        val stagingBytes: Int,
    )

    /**
     * Today: the WebGPU-era staging repack — the tile's rows are copied to a padded CPU buffer,
     * so the plan stages the whole tile and never strides the frame.
     */
    fun bandedTileUpload(frameWidth: Int, tile: GpuTilePlanPolicy.Tile): StridedUpload = StridedUpload(
        rowLengthPx = 0,
        skipPixels = 0,
        skipRows = 0,
        stagingBytes = tile.width * tile.height * 4,
    )

    /** Today: even the tight buffer goes through the staging repack. */
    fun tightUpload(width: Int, height: Int): StridedUpload = StridedUpload(
        rowLengthPx = 0,
        skipPixels = 0,
        skipRows = 0,
        stagingBytes = width * height * 4,
    )
}
