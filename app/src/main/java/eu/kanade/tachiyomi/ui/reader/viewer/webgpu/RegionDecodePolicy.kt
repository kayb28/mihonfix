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
    // The route's code (tilesFor, regionBandCeiling, uploadRegionTile) stays as
    // reference. P2 (fork.55) gated it PER MODE (killed in the verticals only). CALIDAD
    // TOTAL (fork.66) reopened it in EVERY mode on the theory that the multi-tile bug
    // had lived in androidx.webgpu. The device falsified that theory the same day:
    // the 2026-12-08 18:32 S1DIAG dump on fork.66 shows the webtoon giants (p2 800x50000
    // tiles=13, p3 800x44615 tiles=11) planned, banded, uploaded — 24/24 bands «texture
    // ok», colocación correcta (aspect=0.016 pageHeight=76250) — and BLACK on screen
    // while the 1-tile full-frames (p1/p4/p5) drew in the SAME session, exactly the
    // fork.52 signature of Fallo I: the multi-tile DRAW stretch is dead on this device
    // in the continuous viewers of BOTH backends, and no parameter ever touched it.
    // CICLO LIVE (reporte del 2026-12-09 «las grandes quedan en negro»): the region
    // route is RETIRED from page STORAGE in every mode again — a giant rides the RUTA B
    // single-tile soft floor (visible, jamás negra) plus the LIVE hi-res layer
    // ([TallPageHiResPolicy.regionForLive] — the same region machinery, single tile, cut
    // to the visible reading window), which delivers the visible pixels at NATIVE
    // resolution while the reader scrolls. The per-band decode path stays gated here as
    // reference for the day a device round proves the multi-tile draw.

    /**
     * CICLO LIVE (reporte de dispositivo del 2026-12-09, sobre fork.66): the region
     * route is retired in EVERY mode — the multi-tile draw is unproven on the user's
     * device in the verticals of BOTH backends (Fallo I · fork.66 GLES), and the
     * horizontal pager has no device round on GLES either. Tall pages store on the
     * full-frame RUTA B ladder (one soft single-tile floor, always visible) and the
     * native-resolution pixels of the reading window arrive through the LIVE hi-res
     * layer ([TallPageHiResPolicy]), which decodes its single-tile regions through
     * the SAME [tilesFor]/[uploadRegionTile] machinery this gate protects. The single
     * wire is still [AndroidxWebGpuBaseViewer.decodeAndUpload]'s tilesFor branch.
     */
    fun routeKilled(mode: ReadingMode): Boolean = true

    /**
     * RUTA B §1.2 + CICLO LIVE (2026-12-09): the single-tile guarantee is now UNIVERSAL —
     * every mode's full-frame ladder may only place a frame that fits ONE texture, so no
     * mode can ever hand the draw a multi-tile page (the draw that stays black on this
     * device). The horizontal pager's fork.52 «place as delivered» conduct is retired with
     * it: its giants ride the same soft floor + live layer, and a future device round
     * that proves the multi-tile draw re-arms the route by policy alone.
     */
    fun singleTileGuaranteed(mode: ReadingMode): Boolean = true

    /**
     * P2 + CALIDAD TOTAL + CICLO LIVE: the S1DIAG route line's mode tag — the dump must
     * read coherent per mode (since the 2026-12-09 black-pages report every mode reads
     * route=full-frame (kill-switch RUTA B) tiles=1; only the mode tag differs). Labels
     * are the reading modes the user names; DEFAULT never reaches the webgpu viewers
     * (toViewer degrades it to the stock pager) and still labels defensively.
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
