package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

/**
 * S1 ciclo 3 (orden del usuario 2026-12-05 «PRIMERO: LECTURA DE CÓDIGO VERIFICADA», Paso 4):
 * pure decisions for the EXPERIMENTAL viewer's REGION decode route.
 *
 * Why a region route at all: a tall page decoded the pre-ciclo-3 way holds its WHOLE frame in
 * CPU memory before the GPU tiles it — the S1 repro (JPEG 800x49740) is 159MB of ARGB at
 * sample 1. The stock strips path pays the same price once (upstream Coil ImageDecoder
 * `decodeStrips` decodes the full native frame, then copies ~4MB bands out of it — upstream
 * deliberately chose that CPU-cheap shape over per-strip regions, "per-strip regions would
 * re-decode the rows above each"). The region route here asks the order's question instead
 * — `ca.mpreg.imagedecoder` allows `decode(region, sampleSize)` — for the GPU's OWN tile
 * bands: each band decodes alone (a 800x8192 band is 26MB, not 159MB), its output rectangle
 * is the contract, and the full frame never exists in CPU memory.
 *
 * The route only takes pages the CURRENT full-frame path would tile anyway ([tilesFor] is
 * the same plan [AndroidxWebGpuSurfaceRenderer.createFromImage] walks), and only when the
 * decoder's own header is consistent with the file's independent parse: a decoder that caps
 * its header stays on the full-frame trust loop, where the file's header is the reference and
 * PR #59's proportional ladder still decides.
 */
object RegionDecodePolicy {

    /**
     * The tile bands the page needs on this device's texture ceiling — [GpuTilePlanPolicy]
     * for the decoder's own (oriented) header, the exact plan the renderer would tile with.
     */
    fun tilesFor(frameWidth: Int, frameHeight: Int, maxTextureDimension: Int): List<GpuTilePlanPolicy.Tile> =
        GpuTilePlanPolicy.planTiles(width = frameWidth, height = frameHeight, maxDimension = maxTextureDimension)

    /**
     * Whether the page decodes region by region: it needs more than one GPU tile (the full
     * frame is a huge buffer — the 800x49740 repro is 159MB of ARGB), AND the decoder's own
     * header matches the file's independent parse (the EXIF quarter turn swaps it
     * legitimately; a capped or garbage decoder header stays on the full-frame route,
     * where the file's header remains the trust reference). A file this parser cannot read
     * (null) trusts the decoder's own, as everywhere else in S1.
     */
    fun shouldDecodeByRegion(
        tiles: List<GpuTilePlanPolicy.Tile>,
        fileDimensions: ImageHeaderDimensionsPolicy.Dimensions?,
        decoderWidth: Int,
        decoderHeight: Int,
    ): Boolean = tiles.size > 1 && headerConsistent(fileDimensions, decoderWidth, decoderHeight)

    /** The decoder's oriented header vs the file's raw parse, the EXIF swap allowed. */
    fun headerConsistent(
        fileDimensions: ImageHeaderDimensionsPolicy.Dimensions?,
        decoderWidth: Int,
        decoderHeight: Int,
    ): Boolean = fileDimensions == null || FrameDecodeTrustPolicy.frameMatchesHeader(
        headerWidth = fileDimensions.width,
        headerHeight = fileDimensions.height,
        frameWidth = decoderWidth,
        frameHeight = decoderHeight,
    )
}
