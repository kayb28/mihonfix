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
 * the same plan [GlesSurfaceRenderer.createFromImage] walks), and only when the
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
    // The route's code (tilesFor, regionBandCeiling, uploadRegionTile) stayed as
    // reference — gated PER MODE by [routeKilled] (P2). CALIDAD TOTAL (orden del usuario
    // 2026-12-09 «el nuevo visor experimental aún dibuja las páginas altas en baja
    // calidad… debería poder dibujar las páginas en su calidad completa», repro S1 p2
    // 800x49740 del cap. 373 en modo vertical): the androidx.webgpu runtime that never
    // drew a region band is RETIRED (fork.64, the WebGPU-retirement order) — on the
    // native GLES backend the multi-tile draw is a plain multi-quad draw (drawPlacedPages
    // / drawSinglePage walk GpuTilePlanPolicy.tileQuad per tile, and
    // ContinuousTileSelectionPolicy culls the continuous frame to the viewport), so the
    // failure RUTA B was built
    // against no longer has an engine. The per-mode kill-switch is retired with it: the
    // region route is planned in EVERY mode, the vertical giants included — full quality
    // from the first frame, not only at rest. RUTA B's single-tile guarantee stays ARMED
    // as the fallback floor ([singleTileGuaranteed] binds the full-frame ladder the
    // region route hands the page to when it aborts — visible, never black).

    /**
     * CALIDAD TOTAL (orden del usuario 2026-12-09): NO mode kills the region route — the
     * per-mode kill-switch P2 installed against the androidx.webgpu multi-tile bug (Fallo
     * I: bands created «texture ok» that never reached the draw call) retired with that
     * runtime in fork.64. On the native GLES backend every mode plans the region route for
     * its tall pages, the vertical giants included: bands at the HQ-effective ceiling
     * ([DeviceTextureLimitPolicy.regionBandCeiling]), each decoded alone (the full frame
     * never sits in CPU memory), drawn nítidas from the first frame. The single wire is
     * still [AndroidxWebGpuBaseViewer.decodeAndUpload]'s tilesFor call — now
     * unconditional, in every mode.
     */
    fun routeKilled(mode: ReadingMode): Boolean = false

    /**
     * RUTA B §1.2 + CALIDAD TOTAL (orden del usuario 2026-12-09): the single-tile
     * guarantee is the FALLBACK FLOOR of the vertical modes — it no longer binds the
     * page's first presentation (the region route draws the vertical giants nítidas
     * now); it binds the full-frame ladder the region route hands the page to when it
     * aborts (a band that will not decode, an out-of-memory band, a failed texture
     * upload or assembly): the giant falls to the one-texture rung and stays VISIBLE,
     * never black. In the horizontal pager the guarantee stays off exactly as P2 left
     * it (fork.52 native conduct: a giant trusted frame places as delivered).
     */
    fun singleTileGuaranteed(mode: ReadingMode): Boolean = !isHorizontalPager(mode)

    private fun isHorizontalPager(mode: ReadingMode): Boolean =
        mode == ReadingMode.LEFT_TO_RIGHT || mode == ReadingMode.RIGHT_TO_LEFT

    /**
     * P2 + CALIDAD TOTAL: the S1DIAG route line's mode tag — the dump must read coherent
     * per mode (mode=l2r route=region tiles=4 / mode=webtoon route=region tiles=13 —
     * since the 2026-12-09 order the route is the same in every mode; only the page and
     * its tile count differ). Labels are the reading modes the user names; DEFAULT never
     * reaches the webgpu viewers (toViewer degrades it to the stock pager) and still
     * labels defensively.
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
