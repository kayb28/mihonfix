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
 * CALIDAD TOTAL 2026-12-09):
 *  1. los modos que NO necesitan la degradación dibujan página alta a calidad completa;
 *  2. los verticales conservan el piso de 1 tesela: jamás pantalla negra;
 *  3. el modo viaja desde toViewer; sin mutación a runtime;
 *  4. el doble piso: piso seguro siempre debajo + re-render hi-res de la región visible
 *     en reposo, SOLO en verticales y con la flag ON, degradar AL FALLAR (nuevo — rojo
 *     sobre el skeleton);
 *  5. CALIDAD TOTAL: el piso hi-res solo cubre a la página RUTA B de FALLO (la ruta por
 *     regiones guarda los gigantes COMO TESELAS — nítidas desde el primer frame).
 */
class TallPageHiResPolicyTest {

    // ---------------- Contrato 1 (regresión) ----------------
    // [V código main 22b47f082 + git: el kill-switch UNIFORME de RUTA B fork.53 degradó el
    // paginador horizontal «sin querer» (cita del usuario en REGISTRO bf977d86e) y el P2
    // fork.55 (PR #65, merge-commit 494814cb2) lo revirtió POR MODO — hoy el horizontal
    // recupera la conducta nativa fork.52: ruta por regiones viva, gigantes NÍTIDAS.]
    @Test
    fun `contrato 1 - el paginador horizontal no degrada la página alta (el descuido de fork 53 está revertido)`() {
        RegionDecodePolicy.routeKilled(ReadingMode.LEFT_TO_RIGHT) shouldBe false
        RegionDecodePolicy.routeKilled(ReadingMode.RIGHT_TO_LEFT) shouldBe false
        RegionDecodePolicy.singleTileGuaranteed(ReadingMode.LEFT_TO_RIGHT) shouldBe false
        RegionDecodePolicy.singleTileGuaranteed(ReadingMode.RIGHT_TO_LEFT) shouldBe false
        // Su BitmapFactory fallback arranca por presupuesto de píxeles (fork.52), no por 1 tesela:
        SingleTileFramePolicy.fallbackStartSample(800, 49740, 16384, singleTileGuarantee = false) shouldBe 2
    }

    // ---------------- Contrato 2 (regresión) ----------------
    // [V: RUTA B §1.2 — en los verticales la garantía de EXACTAMENTE 1 tesela es el seguro
    // anti-negro; no se elimina (§4 del instructivo), se convierte en el piso siempre
    // presente. CALIDAD TOTAL (2026-12-09): la garantía es ahora el PISO DE FALLO — la
    // ruta por regiones se planifica también en los verticales (los gigantes se guardan
    // COMO TESELAS y dibujan nítidas desde el primer frame); la garantía solo ata a la
    // escalera full-frame cuando la ruta por regiones aborta.]
    @Test
    fun `contrato 2 - los verticales planifican la ruta por regiones y conservan el piso de 1 tesela de fallo`() {
        for (mode in listOf(ReadingMode.VERTICAL, ReadingMode.WEBTOON, ReadingMode.CONTINUOUS_VERTICAL)) {
            RegionDecodePolicy.routeKilled(mode) shouldBe false
            RegionDecodePolicy.singleTileGuaranteed(mode) shouldBe true
        }
        // El repro p2 cae al peldaño 200x12435 en el límite REAL 16384 cuando la ruta por
        // regiones aborta: VISIBLE, jamás negro.
        SingleTileFramePolicy.sampleRungFor(800, 49740, 16384) shouldBe 4
        SingleTileFramePolicy.fitsOneTexture(200, 12435, 16384) shouldBe true
    }

    // ---------------- Contrato 3 ----------------
    // [V: toViewer pasa navigation al constructor (val, sin setter — P2 PR #65); las
    // decisiones son funciones puras del modo; la coherencia de las 6 etiquetas es el
    // volcado S1DIAG del V9. CALIDAD TOTAL (2026-12-09): los DOS ejes quedan
    // DESACOPLADOS — la ruta por regiones viva en TODOS los modos; la garantía de 1
    // tesela (piso de fallo) solo en los verticales.]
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
            // CALIDAD TOTAL: la ruta por regiones se planifica en CADA modo — jamás un
            // modo la mata (el kill-switch por modo se retiró con androidx.webgpu).
            RegionDecodePolicy.routeKilled(mode) shouldBe false
        }
    }

    // ---------------- Contrato 4 (NUEVO — rojo sobre el skeleton) ----------------
    @Test
    fun `contrato 4 - el piso hi-res se activa SOLO con la flag ON y en los modos con garantía (los verticales)`() {
        // Rojo sobre el skeleton: HOY no existe ningún piso hi-res (el stub devuelve false).
        TallPageHiResPolicy.enabled(flagOn = true, singleTileGuarantee = true) shouldBe true
        TallPageHiResPolicy.enabled(flagOn = false, singleTileGuarantee = true) shouldBe false
        TallPageHiResPolicy.enabled(flagOn = true, singleTileGuarantee = false) shouldBe false
        TallPageHiResPolicy.enabled(flagOn = false, singleTileGuarantee = false) shouldBe false
    }

    // ---------------- Contrato 5 (CALIDAD TOTAL, 2026-12-09) ----------------
    // [V: la ruta por regiones guarda los gigantes verticales COMO TESELAS (nítidas desde
    // el primer frame) — el piso hi-res en reposo solo cubre a las páginas RUTA B de
    // FALLO: frame sobre el límite de 1 textura y guardadas en UNA sola.]
    @Test
    fun `contrato 5 - el piso hi-res solo cubre a la página RUTA B de fallo (1 textura, frame sobre el límite)`() {
        // El repro p2 800x49740 caído al piso de fallo (200x12435 en una textura):
        TallPageHiResPolicy.floorNeeded(frameExceedsOneTexture = true, storedAsTiles = false) shouldBe true
        // La MISMA página ya teselada por la ruta por regiones (nítida de origen):
        TallPageHiResPolicy.floorNeeded(frameExceedsOneTexture = true, storedAsTiles = true) shouldBe false
        // Una página normal (cabe en una textura — siempre fue resolución completa):
        TallPageHiResPolicy.floorNeeded(frameExceedsOneTexture = false, storedAsTiles = false) shouldBe false
        // Degenerado (teselada pero «cabe» — jamás real, la policy no lo promete):
        TallPageHiResPolicy.floorNeeded(frameExceedsOneTexture = false, storedAsTiles = true) shouldBe false
    }

    @Test
    fun `contrato 4 - en reposo — ventana de asentamiento y solo a fit (zoom 1)`() {
        TallPageHiResPolicy.settled(msSinceLastMotion = 349, zoom = 1f) shouldBe false
        TallPageHiResPolicy.settled(msSinceLastMotion = 350, zoom = 1f) shouldBe true
        TallPageHiResPolicy.settled(msSinceLastMotion = 5_000, zoom = 1.5f) shouldBe false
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
}
