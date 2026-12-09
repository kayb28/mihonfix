package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import eu.kanade.tachiyomi.ui.reader.setting.ReadingMode
import fork.core.reader.LongStripFitPolicy
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * DOCUMENTO INSTRUCTIVO del usuario 2026-12-06 «Restaurar la calidad total de páginas
 * altas en el EXPERIMENTAL (sin pantalla negra)» — the contract the fix branch must land
 * green (§5 Paso 3.4: los MISMOS tests de la serie roja). Fixtures: the S1 repro p2
 * (JPEG 800x49740, cap. 373 «Subiendo de Nivel 10.000 años en el futuro») and the paged
 * placement it draws with ([LongStripFitPolicy], fit-width with a top-pinned window).
 *
 * Contratos (§5 Paso 2.2 del instructivo + los que la verificación §2 del Paso 1 añade +
 * CALIDAD TOTAL 2026-12-09 + CICLO LIVE 2026-12-09 + CICLO LIVE ciclo 2 2026-12-09):
 *  1. el piso de 1 tesela es UNIVERSAL — NINGÚN modo entrega al draw una página
 *     multi-tesela (el draw que quedó negro en el dispositivo a través de DOS backends);
 *  2. los verticales conservan el piso de 1 tesela: jamás pantalla negra;
 *  3. el modo viaja desde toViewer; sin mutación a runtime;
 *  4. CICLO LIVE: la capa hi-res SIGUE el desplazamiento — se mantiene en movimiento y
 *     re-decodifica cuando el viewport escapa de la región cubierta (márgenes de lectura),
 *     con la flag ON (default ON), degradar AL FALLAR;
 *  5. la capa solo cubre a la página RUTA B de fallo (frame sobre el límite de 1 textura,
 *     guardada en UNA sola — la ruta por regiones queda gateada como referencia);
 *  6. CICLO LIVE ciclo 2 (reporte fork.68 «no hay más negro pero la calidad baja aún
 *     continúa»): el candidato y la geometría de la capa leen el marco del ARCHIVO (la
 *     referencia del decode, orientada al EXIF) — NUNCA las dims del piso guardado, que
 *     caben en una textura POR DISEÑO y jamás delatan al gigante; la tesela nítida
 *     aterriza sobre su franja proporcional del marco guardado (el espacio que el
 *     placement del wrapper mapea).
 */
class TallPageHiResPolicyTest {

    // ---------------- Contrato 1 (CICLO LIVE) ----------------
    // [V código main + git: el kill-switch por modo de P2 (fork.55) dejaba vivo el draw
    // multi-tesela del paginador horizontal; CALIDAD TOTAL (fork.66) lo revivió en TODOS
    // los modos — y el reporte de dispositivo del 2026-12-09 («las grandes quedan en
    // negro», volcado S1DIAG 2026-12-08 18:32) lo falsó: en el backend GLES los gigantes
    // webtoon (13/13 y 11/11 bandas «texture ok», colocación correcta) siguieron NEGROS
    // mientras los full-frames de 1 tesela dibujaban en la MISMA sesión. La garantía de 1
    // tesela es UNIVERSAL desde entonces — la calidad nativa de la ventana de lectura la
    // entrega la capa LIVE (contrato 4).]
    @Test
    fun `contrato 1 - el piso de 1 tesela es universal - ningún modo entrega una página multi-tesela al draw`() {
        for (mode in ReadingMode.entries) {
            RegionDecodePolicy.routeKilled(mode) shouldBe true
            RegionDecodePolicy.singleTileGuaranteed(mode) shouldBe true
        }
        // Su BitmapFactory fallback arranca SIEMPRE en un peldaño de 1 tesela:
        SingleTileFramePolicy.fallbackStartSample(800, 49740, 16384, singleTileGuarantee = true) shouldBe 4
    }

    // ---------------- Contrato 2 (regresión) ----------------
    // [V: RUTA B §1.2 — la garantía de EXACTAMENTE 1 tesela es el seguro anti-negro; no se
    // elimina (§4 del instructivo), es el piso siempre presente. CICLO LIVE: universal.]
    @Test
    fun `contrato 2 - todos los modos conservan el piso de 1 tesela (jamás negro)`() {
        for (mode in listOf(ReadingMode.VERTICAL, ReadingMode.WEBTOON, ReadingMode.CONTINUOUS_VERTICAL)) {
            RegionDecodePolicy.routeKilled(mode) shouldBe true
            RegionDecodePolicy.singleTileGuaranteed(mode) shouldBe true
        }
        // El repro p2 cae al peldaño 200x12435 en el límite REAL 16384: VISIBLE, jamás negro.
        SingleTileFramePolicy.sampleRungFor(800, 49740, 16384) shouldBe 4
        SingleTileFramePolicy.fitsOneTexture(200, 12435, 16384) shouldBe true
    }

    // ---------------- Contrato 3 ----------------
    // [V: toViewer pasa navigation al constructor (val, sin setter — P2 PR #65); las
    // decisiones son funciones puras del modo; la coherencia de las 6 etiquetas es el
    // volcado S1DIAG del V9. CICLO LIVE: la ruta por regiones está gateada en TODOS los
    // modos — el volcado lee route=full-frame (kill-switch RUTA B) en cada uno.]
    @Test
    fun `contrato 3 - el eje de modo viaja con el visor y no muta a runtime`() {
        val labels = mapOf(
            ReadingMode.LEFT_TO_RIGHT to "l2r",
            ReadingMode.RIGHT_TO_LEFT to "r2l",
            ReadingMode.VERTICAL to "vertical",
            ReadingMode.WEBTOON to "webtoon",
            ReadingMode.CONTINUOUS_VERTICAL to "continuous",
            ReadingMode.DEFAULT to "default",
        )
        labels.forEach { (mode, label) ->
            RegionDecodePolicy.modeLabel(mode) shouldBe label
            RegionDecodePolicy.routeKilled(mode) shouldBe true
        }
    }

    // ---------------- Contrato 4 (CICLO LIVE) ----------------
    @Test
    fun `contrato 4 - la capa live se activa con la flag ON (default) y la garantía universal`() {
        TallPageHiResPolicy.enabled(flagOn = true, singleTileGuarantee = true) shouldBe true
        TallPageHiResPolicy.enabled(flagOn = false, singleTileGuarantee = true) shouldBe false
        TallPageHiResPolicy.enabled(flagOn = true, singleTileGuarantee = false) shouldBe false
        TallPageHiResPolicy.enabled(flagOn = false, singleTileGuarantee = false) shouldBe false
    }

    // ---------------- Contrato 5 (CALIDAD TOTAL, 2026-12-09) ----------------
    // [V: con la ruta por regiones gateada, toda página guardada es de 1 textura; la capa
    // cubre a las que su FRAME excede una textura (las RUTA B — blandas). El caso
    // storedAsTiles queda como contrato del día en que el draw multi-tesela se pruebe en
    // dispositivo y la ruta se rearme por policy.]
    @Test
    fun `contrato 5 - la capa live solo cubre a la página RUTA B (1 textura, frame sobre el límite)`() {
        // El repro p2 800x49740 caído al piso (200x12435 en una textura):
        TallPageHiResPolicy.floorNeeded(frameExceedsOneTexture = true, storedAsTiles = false) shouldBe true
        // La MISMA página ya teselada por la ruta por regiones (nítida de origen):
        TallPageHiResPolicy.floorNeeded(frameExceedsOneTexture = true, storedAsTiles = true) shouldBe false
        // Una página normal (cabe en una textura — siempre fue resolución completa):
        TallPageHiResPolicy.floorNeeded(frameExceedsOneTexture = false, storedAsTiles = false) shouldBe false
        // Degenerado (teselada pero «cabe» — jamás real, la policy no lo promete):
        TallPageHiResPolicy.floorNeeded(frameExceedsOneTexture = false, storedAsTiles = true) shouldBe false
    }

    @Test
    fun `contrato 4 - la región visible del repro se re-renderiza a resolución COMPLETA (piso siempre debajo)`() {
        // p2 800x49740 en un visor 1600x2400 (fitWidth EXACTO 2.0f — aserciones exactas),
        // ventana a mitad de tira: panY -12000 surface px (panY negativo baja por la página:
        // el gesto es y-down y el clamp NDC lo voltea, LongStripFitPolicy).
        val fit = LongStripFitPolicy.place(
            frameWidth = 800,
            frameHeight = 49740,
            surfaceWidth = 1600,
            surfaceHeight = 2400,
            zoom = 1f,
            panX = 0f,
            panY = -12000f,
        )
        val rect = TallPageHiResPolicy.visibleFrameRect(
            fit.scaleX,
            fit.scaleY,
            fit.offsetX,
            fit.offsetY,
            frameWidth = 800,
            frameHeight = 49740,
        )!!
        rect.width shouldBe 800
        // 2400 / 2.0f = 1200 frame px visibles; 12000 / 2.0f = 6000 frame px recorridos.
        rect.top shouldBe 6000
        rect.bottom shouldBe 7200
        val region = TallPageHiResPolicy.regionFor(rect, 800, 49740, deviceLimit = 16384)!!
        region.sourceX shouldBe 0
        region.sourceY shouldBe 6000
        region.width shouldBe 800
        region.height shouldBe 1200
        // La forma de la garantía: EXACTAMENTE 1 tesela — jamás el multi-tile que nunca dibujó.
        SingleTileFramePolicy.fitsOneTexture(region.width, region.height, 16384) shouldBe true
    }

    @Test
    fun `contrato 4 - la región se corta al techo efectivo HQ (una tesela por la ENMIENDA v1)`() {
        val rect = TallPageHiResPolicy.VisibleRect(left = 0, top = 0, right = 800, bottom = 9000)
        val region = TallPageHiResPolicy.regionFor(rect, 800, 49740, deviceLimit = 16384)!!
        region.height shouldBe DeviceTextureLimitPolicy.HQ_EFFECTIVE_BAND_CEILING
        region.sourceY shouldBe 0
        SingleTileFramePolicy.fitsOneTexture(region.width, region.height, 16384) shouldBe true
    }

    @Test
    fun `contrato 4 - la región se recorta dentro del marco y rechaza lo degenerado`() {
        val clamped = TallPageHiResPolicy.regionFor(
            TallPageHiResPolicy.VisibleRect(-100, -50, 700, 1000),
            800,
            49740,
            16384,
        )!!
        clamped.sourceX shouldBe 0
        clamped.sourceY shouldBe 0
        clamped.width shouldBe 700
        clamped.height shouldBe 1000
        // Nada visible (la página entera fuera del viewport por la derecha) → null:
        TallPageHiResPolicy.visibleFrameRect(
            scaleX = 1f,
            scaleY = 1f,
            offsetX = 2f,
            offsetY = 0f,
            frameWidth = 800,
            frameHeight = 1000,
        ) shouldBe null
        // Colocación degenerada → null:
        TallPageHiResPolicy.visibleFrameRect(
            scaleX = 0f,
            scaleY = 1f,
            offsetX = 0f,
            offsetY = 0f,
            frameWidth = 800,
            frameHeight = 1000,
        ) shouldBe null
        // Rect vacío → null (jamás una región de 1 px inventada):
        TallPageHiResPolicy.regionFor(
            TallPageHiResPolicy.VisibleRect(10, 10, 10, 10),
            800,
            49740,
            16384,
        ) shouldBe null
    }

    // ---------------- Contrato 4 LIVE (nuevo, 2026-12-09) ----------------
    // La capa sigue el desplazamiento: coverage + márgenes.
    @Test
    fun `LIVE - sin capa cubierta el refresh es inmediato, y con cobertura se calma`() {
        val visible = TallPageHiResPolicy.VisibleRect(0, 24461, 800, 26239)
        // Sin overlay aún → refresh:
        TallPageHiResPolicy.needsRefresh(covered = null, visible, deviceLimit = 16384) shouldBe true
        // La región viva del caso del dispositivo: visible 1778 px de alto + márgenes,
        // cortada al techo 4096 (el corte muerde PRIMERO el margen de arriba):
        val region = TallPageHiResPolicy.regionForLive(visible, 800, 50000, deviceLimit = 16384)!!
        region.sourceX shouldBe 0
        region.width shouldBe 800
        region.height shouldBe 4096
        // El target visible queda cubierto:
        (visible.top >= region.sourceY) shouldBe true
        (visible.bottom <= region.sourceY + region.height) shouldBe true
        // Con la región cubierta, el mismo viewport NO pide refresh (el lector está dentro):
        TallPageHiResPolicy.needsRefresh(region, visible, deviceLimit = 16384) shouldBe false
    }

    @Test
    fun `LIVE - el refresh solo dispara cuando el lector escapa de la cobertura`() {
        // La región cubre [24461, 28557] del eje Y del marco:
        val region = GpuTilePlanPolicy.Tile(sourceX = 0, sourceY = 24461, width = 800, height = 4096)
        val inside = TallPageHiResPolicy.VisibleRect(0, 25000, 800, 26000)
        TallPageHiResPolicy.needsRefresh(region, inside, deviceLimit = 16384) shouldBe false
        // Un scroll de una pantalla dentro de la cobertura sigue calmado:
        val stillInside = TallPageHiResPolicy.VisibleRect(0, 26000, 800, 27000)
        TallPageHiResPolicy.needsRefresh(region, stillInside, deviceLimit = 16384) shouldBe false
        // El fondo del viewport cruza el borde cubierto (28557 + tolerancia) → refresh:
        val escaped = TallPageHiResPolicy.VisibleRect(0, 27500, 800, 28600)
        TallPageHiResPolicy.needsRefresh(region, escaped, deviceLimit = 16384) shouldBe true
        // Y hacia arriba (re-lectura) también:
        val escapedUp = TallPageHiResPolicy.VisibleRect(0, 23400, 800, 24400)
        TallPageHiResPolicy.needsRefresh(region, escapedUp, deviceLimit = 16384) shouldBe true
    }

    @Test
    fun `LIVE - el margen se expande con la ventana visible y se corta al marco`() {
        // Ventana en el tope del capítulo: el margen de arriba se recorta al marco (y=0):
        val visible = TallPageHiResPolicy.VisibleRect(0, 0, 800, 1778)
        val region = TallPageHiResPolicy.regionForLive(visible, 800, 50000, deviceLimit = 16384)!!
        region.sourceY shouldBe 0
        // target 1778 + margen abajo 1778 = 3556 ≤ techo 4096 → completo:
        region.height shouldBe 3556
        SingleTileFramePolicy.fitsOneTexture(region.width, region.height, 16384) shouldBe true
    }

    @Test
    fun `LIVE - un target más grande que el techo se satisfacible (el corte lee el orden de lectura)`() {
        // Ventana visible que excede el techo de banda (gigante muy minificado): el target
        // de cobertura se corta al techo (top-priority — la posición de lectura) y la
        // región resultante lo cubre ENTERO — el refresh no puede entrar en bucle:
        val visible = TallPageHiResPolicy.VisibleRect(0, 30000, 800, 30000 + 4096 + 500)
        val target = TallPageHiResPolicy.coverageTarget(visible, deviceLimit = 16384)
        target.height shouldBe 4096
        target.top shouldBe 30000
        val region = TallPageHiResPolicy.regionForLive(visible, 800, 50000, deviceLimit = 16384)!!
        (target.top >= region.sourceY) shouldBe true
        (target.bottom <= region.sourceY + region.height) shouldBe true
        TallPageHiResPolicy.needsRefresh(region, visible, deviceLimit = 16384) shouldBe false
    }

    // ---------------- Contrato 6 (CICLO LIVE ciclo 2, reporte fork.68) ----------------
    // [V: «ya probé la build no hay más negro pero la calidad baja aún continúa» — el
    // reporte de dispositivo del 2026-12-09 sobre fork.68. La capa LIVE estaba MUERTA para
    // los gigantes: la garantía de 1 tesela reduce cada gigante (p2 800x49740 → piso
    // 200x12435) hasta que CABE en una textura, así que las dims GUARDADAS jamás dicen
    // «esta página es más alta que una textura» — y fork.68 alimentó el candidato con las
    // dims guardadas. La capa solo puede decidir con el marco del ARCHIVO (la referencia
    // del decode) y su geometría de región cortar en ese mismo marco.]

    @Test
    fun `ciclo 2 - el candidato lee el marco del ARCHIVO, no el piso guardado`() {
        // EL BUG de fork.68: el gigante guardado como piso blando de 1 tesela (200x12435,
        // cabe) con marco de archivo 800x49740 (NO cabe) → la capa SÍ debe cubrirlo:
        TallPageHiResPolicy.needsOverlay(
            frameWidth = 800,
            frameHeight = 49740,
            storedAsTiles = false,
            deviceLimit = 16384,
        ) shouldBe true
        // La lectura equivocada de fork.68 (las dims del piso guardado) daba exactamente
        // lo contrario — la aserción del piso cabe es la firma del bug:
        SingleTileFramePolicy.fitsOneTexture(200, 12435, 16384) shouldBe true
        // Página normal (el marco entero cabe en una textura) → sin capa, bit a bit hoy:
        TallPageHiResPolicy.needsOverlay(1330, 1920, storedAsTiles = false, deviceLimit = 16384) shouldBe false
        // Página guardada COMO TESELAS (nítida de origen — la ruta rearmada algún día):
        TallPageHiResPolicy.needsOverlay(800, 49740, storedAsTiles = true, deviceLimit = 16384) shouldBe false
        // Límite ilegible → suelo de spec 8192: el gigante sigue excediendo:
        TallPageHiResPolicy.needsOverlay(800, 49740, storedAsTiles = false, deviceLimit = 0) shouldBe true
    }

    @Test
    fun `ciclo 2 - overlayFrame resuelve el marco del archivo orientado al EXIF`() {
        // Sin referencia (header no parseable) → el marco guardado (jamás peor):
        TallPageHiResPolicy.overlayFrame(null, null, 200, 12435) shouldBe
            FrameDecodeTrustPolicy.Size(200, 12435)
        // Referencia proporcional (el peldaño x4 del repro) → la referencia:
        TallPageHiResPolicy.overlayFrame(800, 49740, 200, 12435) shouldBe
            FrameDecodeTrustPolicy.Size(800, 49740)
        // El cuarto de vuelta EXIF: el header crudo trae la página acostada — la
        // referencia se ORIENTA al espacio del decoder (donde decode(region) corta):
        TallPageHiResPolicy.overlayFrame(49740, 800, 200, 12435) shouldBe
            FrameDecodeTrustPolicy.Size(800, 49740)
        // Referencia INCONSISTENTE (la firma del Fallo F — header capado) → el marco
        // guardado, jamás una geometría contra un marco en el que no se confía:
        TallPageHiResPolicy.overlayFrame(800, 1777, 200, 12435) shouldBe
            FrameDecodeTrustPolicy.Size(200, 12435)
        // Degenerados → el marco guardado:
        TallPageHiResPolicy.overlayFrame(0, 49740, 200, 12435) shouldBe
            FrameDecodeTrustPolicy.Size(200, 12435)
        TallPageHiResPolicy.overlayFrame(800, -1, 200, 12435) shouldBe
            FrameDecodeTrustPolicy.Size(200, 12435)
        // El marco del archivo de una página NORMAL es su propio marco (1:1, sin sample):
        TallPageHiResPolicy.overlayFrame(1330, 1920, 1330, 1920) shouldBe
            FrameDecodeTrustPolicy.Size(1330, 1920)
    }

    @Test
    fun `ciclo 2 - el rect de colocación vive en el marco guardado (la tesela nítida aterriza sobre su franja)`() {
        // Región del archivo (0,0,800,16384) → su franja proporcional en el piso
        // 200x12435 — el espacio que el placement del wrapper mapea:
        TallPageHiResPolicy.placementRect(
            GpuTilePlanPolicy.Tile(sourceX = 0, sourceY = 0, width = 800, height = 16384),
            frameWidth = 800,
            frameHeight = 49740,
            storedWidth = 200,
            storedHeight = 12435,
        ) shouldBe GpuTilePlanPolicy.Tile(sourceX = 0, sourceY = 0, width = 200, height = 4096)
        // Franja a mitad de tira: la escala proporcional exacta del peldaño x4:
        TallPageHiResPolicy.placementRect(
            GpuTilePlanPolicy.Tile(sourceX = 0, sourceY = 20000, width = 800, height = 4096),
            frameWidth = 800,
            frameHeight = 49740,
            storedWidth = 200,
            storedHeight = 12435,
        ) shouldBe GpuTilePlanPolicy.Tile(sourceX = 0, sourceY = 5000, width = 200, height = 1024)
        // El ceil del peldaño (49741/4 = 12435.25 → 12436 guardado): la ÚLTIMA franja
        // del archivo (48000..49741) aterriza al final del marco guardado, dentro, jamás
        // fuera (verificado en exacto: 48000·12436/49741 = 12000.72 → 12001):
        val ceilRect = TallPageHiResPolicy.placementRect(
            GpuTilePlanPolicy.Tile(sourceX = 0, sourceY = 48000, width = 800, height = 1741),
            frameWidth = 800,
            frameHeight = 49741,
            storedWidth = 200,
            storedHeight = 12436,
        )
        (ceilRect.sourceY + ceilRect.height <= 12436) shouldBe true
        ceilRect.sourceY shouldBe 12001
        ceilRect.height shouldBe 435
        // Degenerado (marco nulo) → el rect llega tal cual (jamás inventa geometría):
        val passthrough = GpuTilePlanPolicy.Tile(sourceX = 10, sourceY = 20, width = 30, height = 40)
        TallPageHiResPolicy.placementRect(passthrough, 0, 49740, 200, 12435) shouldBe passthrough
    }
}
