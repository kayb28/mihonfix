package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import eu.kanade.tachiyomi.ui.reader.setting.ReadingMode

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

    // S1 RUTA B (orden del usuario 2026-12-05 «kill-switch de la ruta por regiones +
    // garantía de 1 tesela», encrucijada §4.3 predefinida del ciclo 5, V6 = NO OK con
    // ancla): the region route was first RETIRED — never planned, on any device. Anchors
    // [V]: the fork.52 S1DIAG dumps 2026-12-04 22:26 and 22:55 (both reader modes):
    // bandCeiling=4096 active, p2 tiles=13 (12x4096+588), p3 tiles=12 (11x4096+3253),
    // 25/25 bands «texture ok, device limit 16384», placement correct
    // (aspect=0.016083635 pageHeight=75853.5), zero errors, zero kill-switch — and
    // TOTAL BLACK persisted: not even band 1/13 (800x4096 at 0,0) drew while the
    // 1-tile full-frames (p1/p4/p5) did in the SAME session → [I] the failure lived in
    // the multi-tile DRAW stretch (the band textures never reached the androidx.webgpu
    // draw call), not in a parameter — five cycles of parameters never touched it.
    // The route's code (tilesFor, regionBandCeiling, uploadRegionTile) stays as
    // reference — now gated PER MODE by [routeKilled] (P2).

    /**
     * P2 (ORDEN COMPLEMENTARIA §1, Prioridad 2 «kill-switch por modo», sucesora de RUTA B
     * — V7 COMPLETA): the region route is retired ONLY in the modes where the black pages
     * lived. [V usuario B2, 2026-12-05]: the fork.52 black pages lived ONLY in the VERTICAL
     * modes (continuous + strip paging) — the horizontal pager (L2R/R2L) drew PERFECT with
     * the native region route (bands at the HQ-effective ceiling, the giant pages NÍTIDAS),
     * and RUTA B's UNIFORM kill-switch (fork.53) degraded it by accident (giants soft at
     * ~200px). In the vertical modes RUTA B's own anchors keep holding: the fork.52 dumps
     * show the multi-tile DRAW stretch never drew a band there while the 1-tile
     * full-frames did — there the single-tile guarantee stays. The order's own split
     * (checklist §2 V9): «horizontal L2R/R2L → gigantes NÍTIDAS nativas; tira → visibles,
     * jamás negras». The single wire of the decision is
     * [AndroidxWebGpuBaseViewer.decodeAndUpload]'s tilesFor branch — now per mode.
     */
    fun routeKilled(mode: ReadingMode): Boolean = !isHorizontalPager(mode)

    /**
     * P2: the single-tile guarantee (RUTA B §1.2) lives ONLY where RUTA B lives — the
     * vertical modes. In the horizontal pager the fork.52 native conduct returns: the
     * region route's bands, and a full-frame/fallback that may exceed one texture exactly
     * as fork.52 did (it drew PERFECT there — [V usuario B2]).
     */
    fun singleTileGuaranteed(mode: ReadingMode): Boolean = !isHorizontalPager(mode)

    private fun isHorizontalPager(mode: ReadingMode): Boolean =
        mode == ReadingMode.LEFT_TO_RIGHT || mode == ReadingMode.RIGHT_TO_LEFT

    /**
     * P2 (ORDEN COMPLEMENTARIA §1, Prioridad 2): the S1DIAG route line's mode tag — the dump
     * must read coherent per mode (mode=l2r route=region tiles=4 / mode=webtoon
     * route=full-frame (kill-switch RUTA B) tiles=1). Labels are the reading modes the user
     * names; DEFAULT never reaches the webgpu viewers (toViewer degrades it to the stock
     * pager) and still labels defensively.
     */
    fun modeLabel(mode: ReadingMode): String = when (mode) {
        ReadingMode.LEFT_TO_RIGHT -> "l2r"
        ReadingMode.RIGHT_TO_LEFT -> "r2l"
        ReadingMode.VERTICAL -> "vertical"
        ReadingMode.WEBTOON -> "webtoon"
        ReadingMode.CONTINUOUS_VERTICAL -> "continuous"
        ReadingMode.DEFAULT -> "default"
    }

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
