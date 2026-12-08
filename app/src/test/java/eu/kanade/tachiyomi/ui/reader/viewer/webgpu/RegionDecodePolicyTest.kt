package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import eu.kanade.tachiyomi.ui.reader.setting.ReadingMode
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * S1 ciclo 3: the region route's decisions, driven by the REAL bytes of the repro class —
 * both JPEG 800x49740 fixtures (baseline and progressive) of evidence/s1 parse to the same
 * 800x49740 the device reads, and the route must engage for them at every real texture
 * ceiling (8192 spec default, 16384 requested), while a normal page stays on the unchanged
 * full-frame path (bit for bit, per the hard rule).
 *
 * Pure JVM: the policy only decides; the decoder itself is native and Android-only
 * (device-validated per the merge gate — the S1DIAG instrumentation of this same PR is the
 * on-device observatory).
 */
class RegionDecodePolicyTest {

    private fun fixture(name: String): ByteArray =
        javaClass.classLoader!!.getResourceAsStream("s1/$name")!!.use { it.readBytes() }

    private fun parse(name: String): ImageHeaderDimensionsPolicy.Dimensions =
        ImageHeaderDimensionsPolicy.parse(fixture(name))!!

    // ------------------------------------------------- the repro, real bytes

    @Test
    fun `the real repro fixtures parse to 800x49740 - baseline`() {
        parse("strip_800x49740.jpg").let {
            it.width shouldBe 800
            it.height shouldBe 49740
        }
    }

    @Test
    fun `the real repro fixtures parse to 800x49740 - progressive`() {
        parse("strip_800x49740_prog.jpg").let {
            it.width shouldBe 800
            it.height shouldBe 49740
        }
    }

    @Test
    fun `the repro page needs more than one tile at the 8192 spec ceiling`() {
        RegionDecodePolicy.tilesFor(frameWidth = 800, frameHeight = 49740, maxTextureDimension = 8192)
            .shouldHaveSize(7)
    }

    @Test
    fun `the repro page needs more than one tile at the 16384 requested ceiling`() {
        RegionDecodePolicy.tilesFor(frameWidth = 800, frameHeight = 49740, maxTextureDimension = 16384)
            .shouldHaveSize(4)
    }

    // ------------------------------------------------- the route's decision

    @Test
    fun `tall page with consistent header takes the region route`() {
        val real = parse("strip_800x49740.jpg")
        val tiles = RegionDecodePolicy.tilesFor(800, 49740, 8192)
        RegionDecodePolicy.shouldDecodeByRegion(tiles, real, decoderWidth = 800, decoderHeight = 49740) shouldBe true
    }

    @Test
    fun `tall page with EXIF-quarter-turned header takes the region route`() {
        // The decoder applies the quarter turn: its oriented header is the file's, swapped.
        val real = parse("strip_800x49740.jpg")
        val tiles = RegionDecodePolicy.tilesFor(49740, 800, 8192)
        RegionDecodePolicy.shouldDecodeByRegion(tiles, real, decoderWidth = 49740, decoderHeight = 800) shouldBe true
    }

    @Test
    fun `tall page with unparseable header trusts the decoder and takes the region route`() {
        // AVIF/HEIF/JXL/JP2…: no independent parse, the decoder's own header decides.
        val tiles = RegionDecodePolicy.tilesFor(800, 49740, 8192)
        RegionDecodePolicy.shouldDecodeByRegion(tiles, null, 800, 49740) shouldBe true
    }

    @Test
    fun `tall page whose decoder header caps against the file stays on the full-frame loop`() {
        // The capped-decoder scenario ciclo 2 guards: the file says 800x49740, the decoder
        // reports a capped 800x1777 — the region route must NOT plan against the capped
        // header; the full-frame loop keeps the file's header as the trust reference.
        val real = parse("strip_800x49740.jpg")
        val tiles = RegionDecodePolicy.tilesFor(800, 1777, 8192)
        RegionDecodePolicy.shouldDecodeByRegion(tiles, real, decoderWidth = 800, decoderHeight = 1777) shouldBe false
    }

    @Test
    fun `a normal page stays on the unchanged full-frame path`() {
        val real = parse("page_800x1200.png")
        val tiles = RegionDecodePolicy.tilesFor(800, 1200, 8192)
        tiles.shouldHaveSize(1)
        RegionDecodePolicy.shouldDecodeByRegion(tiles, real, decoderWidth = 800, decoderHeight = 1200) shouldBe false
    }

    @Test
    fun `a wide page that fits one texture stays full-frame`() {
        val real = parse("wide_4000x300.jpg")
        val tiles = RegionDecodePolicy.tilesFor(4000, 300, 16384)
        tiles.shouldHaveSize(1)
        RegionDecodePolicy.shouldDecodeByRegion(tiles, real, decoderWidth = 4000, decoderHeight = 300) shouldBe false
    }

    // ------------------------------------- P2 (kill-switch por modo) + CALIDAD TOTAL (2026-12-09)
    //
    // [V usuario B2, 2026-12-05]: the fork.52 black pages lived ONLY in the VERTICAL modes
    // (continuous + strip paging) — the horizontal pager (L2R/R2L) drew PERFECT with the
    // native region route, so P2 (PR #65 → fork.55) re-opened the route in the horizontal
    // pager only and every vertical mode KEPT RUTA B (the single-tile guarantee — visible,
    // never black).
    //
    // CALIDAD TOTAL (orden del usuario 2026-12-09 «el nuevo visor experimental aún dibuja
    // las páginas altas en baja calidad… debería poder dibujar las páginas en su calidad
    // completa», repro S1 p2 800x49740 cap. 373 en modo vertical): the per-mode kill-switch
    // is RETIRED — it protected against the androidx.webgpu multi-tile bug (Fallo I: bands
    // created «texture ok» that never reached the draw call) and that runtime is GONE
    // (fork.64, native GLES backend): the region route is planned in EVERY mode, the
    // vertical giants included — full quality from the first frame. The single-tile
    // guarantee stays as the FALLBACK floor (singleTileGuaranteed below, unchanged).
    @Test
    fun `P2 l2r keeps the region route - the horizontal native quality returns`() {
        RegionDecodePolicy.routeKilled(ReadingMode.LEFT_TO_RIGHT) shouldBe false
    }

    @Test
    fun `P2 r2l keeps the region route - the horizontal native quality returns`() {
        RegionDecodePolicy.routeKilled(ReadingMode.RIGHT_TO_LEFT) shouldBe false
    }

    @Test
    fun `CALIDAD TOTAL - the vertical modes plan the region route too (no mode is killed)`() {
        RegionDecodePolicy.routeKilled(ReadingMode.VERTICAL) shouldBe false
        RegionDecodePolicy.routeKilled(ReadingMode.WEBTOON) shouldBe false
        RegionDecodePolicy.routeKilled(ReadingMode.CONTINUOUS_VERTICAL) shouldBe false
        RegionDecodePolicy.routeKilled(ReadingMode.DEFAULT) shouldBe false
    }

    @Test
    fun `CALIDAD TOTAL - the single-tile guarantee stays as the vertical fallback floor`() {
        RegionDecodePolicy.singleTileGuaranteed(ReadingMode.LEFT_TO_RIGHT) shouldBe false
        RegionDecodePolicy.singleTileGuaranteed(ReadingMode.RIGHT_TO_LEFT) shouldBe false
        RegionDecodePolicy.singleTileGuaranteed(ReadingMode.VERTICAL) shouldBe true
        RegionDecodePolicy.singleTileGuaranteed(ReadingMode.WEBTOON) shouldBe true
        RegionDecodePolicy.singleTileGuaranteed(ReadingMode.CONTINUOUS_VERTICAL) shouldBe true
    }

    @Test
    fun `P2 the S1DIAG route line names the mode - coherent per mode`() {
        RegionDecodePolicy.modeLabel(ReadingMode.LEFT_TO_RIGHT) shouldBe "l2r"
        RegionDecodePolicy.modeLabel(ReadingMode.RIGHT_TO_LEFT) shouldBe "r2l"
        RegionDecodePolicy.modeLabel(ReadingMode.VERTICAL) shouldBe "vertical"
        RegionDecodePolicy.modeLabel(ReadingMode.WEBTOON) shouldBe "webtoon"
        RegionDecodePolicy.modeLabel(ReadingMode.CONTINUOUS_VERTICAL) shouldBe "continuous"
    }
}
