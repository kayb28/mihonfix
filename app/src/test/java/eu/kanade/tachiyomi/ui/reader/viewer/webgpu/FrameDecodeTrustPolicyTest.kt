package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Tests por comportamiento de FrameDecodeTrustPolicy (S1, orden 2026-12-04 + enmienda v3).
 * El escenario del reporte: el decoder entrega un frame cuyas dimensiones NO son las de la
 * cabecera del archivo (la degradación sospechada para JPEGs de ~40MP / altura >32k) — el
 * wiring debe re-decodificar con el submuestreo nativo proporcional del propio decoder
 * (el contrato del HQ: legible a menor resolución, JAMÁS un aspecto comprimido) y aceptar
 * solo frames proporcionales exactos, hasta el techo de 32×.
 */
class FrameDecodeTrustPolicyTest {

    @Test
    fun `frame igual a la cabecera — confianza bit a bit`() {
        assertTrue(
            FrameDecodeTrustPolicy.frameMatchesHeader(
                headerWidth = 800,
                headerHeight = 49740,
                frameWidth = 800,
                frameHeight = 49740,
            ),
        )
    }

    @Test
    fun `cuarto de vuelta EXIF — el intercambio legítimo también es confianza`() {
        assertTrue(
            FrameDecodeTrustPolicy.frameMatchesHeader(
                headerWidth = 800,
                headerHeight = 49740,
                frameWidth = 49740,
                frameHeight = 800,
            ),
        )
    }

    @Test
    fun `frame degradado (la firma del Fallo F) — NO es confianza`() {
        // 800×1777 en vez de 800×49740: la página entera cabría en la ventana (compresión).
        assertFalse(
            FrameDecodeTrustPolicy.frameMatchesHeader(
                headerWidth = 800,
                headerHeight = 49740,
                frameWidth = 800,
                frameHeight = 1777,
            ),
        )
    }

    @Test
    fun `tamaño esperado del submuestreo — ceil exacto del decoder`() {
        // 800/2=400, 49740/2=24870: proporción intacta (legible, nunca comprimida).
        FrameDecodeTrustPolicy.expectedSampledSize(800, 49740, 2)!!.let {
            assertEquals(400, it.width)
            assertEquals(24870, it.height)
        }
        // El redondeo: 801 y 49741 con sample 2 suben.
        FrameDecodeTrustPolicy.expectedSampledSize(801, 49741, 2)!!.let {
            assertEquals(401, it.width)
            assertEquals(24871, it.height)
        }
        // El techo de la repro: 800×49740 a 32× cabe en cualquier presupuesto.
        FrameDecodeTrustPolicy.expectedSampledSize(800, 49740, 32)!!.let {
            assertEquals(25, it.width)
            assertEquals(1555, it.height)
        }
    }

    @Test
    fun `sample 0 o 1 es el frame completo`() {
        FrameDecodeTrustPolicy.expectedSampledSize(800, 49740, 0)!!.let {
            assertEquals(800, it.width)
            assertEquals(49740, it.height)
        }
        FrameDecodeTrustPolicy.expectedSampledSize(800, 49740, 1)!!.let {
            assertEquals(800, it.width)
            assertEquals(49740, it.height)
        }
    }

    @Test
    fun `escalera de reintentos — 2, 4, 8, 16, 32 y luego techo`() {
        assertEquals(2, FrameDecodeTrustPolicy.nextSample(0))
        assertEquals(4, FrameDecodeTrustPolicy.nextSample(2))
        assertEquals(8, FrameDecodeTrustPolicy.nextSample(4))
        assertEquals(16, FrameDecodeTrustPolicy.nextSample(8))
        assertEquals(32, FrameDecodeTrustPolicy.nextSample(16))
        assertNull(FrameDecodeTrustPolicy.nextSample(32))
    }

    @Test
    fun `dimensiones inválidas no producen expectativa`() {
        assertNull(FrameDecodeTrustPolicy.expectedSampledSize(0, 49740, 2))
        assertNull(FrameDecodeTrustPolicy.expectedSampledSize(800, -1, 2))
    }

    // --- S1 ciclo 2 (orden 2026-12-04 «busca y aplica soluciones + mira el upstream») ---

    @Test
    fun `ciclo 2 - frame muestreado proporcional (redondeo ceil) - aceptable como entregado`() {
        // 5×9 muestreado a 2×3: no es el match exacto, pero la proporción se conservó.
        assertTrue(
            FrameDecodeTrustPolicy.acceptsDeliveredFrame(
                referenceWidth = 5,
                referenceHeight = 9,
                frameWidth = 2,
                frameHeight = 3,
            ),
        )
    }

    @Test
    fun `ciclo 2 - frame comprimido (la firma del Fallo F) - NUNCA aceptable`() {
        // 800×1777 entregado por 800×49740: aspecto ~28× desviado — la página entera
        // cabría en la ventana (la compresión del reporte del usuario).
        assertFalse(
            FrameDecodeTrustPolicy.acceptsDeliveredFrame(
                referenceWidth = 800,
                referenceHeight = 49740,
                frameWidth = 800,
                frameHeight = 1777,
            ),
        )
    }

    @Test
    fun `ciclo 2 - altura capada por presupuesto (16384) - desviación 3×, NO aceptable`() {
        assertFalse(
            FrameDecodeTrustPolicy.acceptsDeliveredFrame(
                referenceWidth = 800,
                referenceHeight = 49740,
                frameWidth = 800,
                frameHeight = 16384,
            ),
        )
    }

    @Test
    fun `ciclo 2 - cuarto de vuelta EXIF del frame entregado - aceptable`() {
        // El decoder aplica la rotación: el frame legítimo llega girado (aspecto invertido).
        assertTrue(
            FrameDecodeTrustPolicy.acceptsDeliveredFrame(
                referenceWidth = 800,
                referenceHeight = 49740,
                frameWidth = 24870,
                frameHeight = 400,
            ),
        )
    }

    @Test
    fun `ciclo 2 - frame idéntico a la referencia - aceptable (jamás peor que hoy)`() {
        assertTrue(
            FrameDecodeTrustPolicy.acceptsDeliveredFrame(
                referenceWidth = 800,
                referenceHeight = 49740,
                frameWidth = 400,
                frameHeight = 24870,
            ),
        )
    }

    @Test
    fun `ciclo 2 - dimensiones no positivas - NO aceptable`() {
        assertFalse(FrameDecodeTrustPolicy.acceptsDeliveredFrame(800, 49740, 0, 0))
        assertFalse(FrameDecodeTrustPolicy.acceptsDeliveredFrame(0, 0, 400, 24870))
    }

    @Test
    fun `presupuesto del fallback - la página de la repro arranca en ×2 (128 MiB ARGB)`() {
        // 800×49740 = 39.8MP > 32MP; ×2 = 400×24870 = 9.9MP ≤ 32MP.
        assertEquals(
            2,
            FrameDecodeTrustPolicy.firstSampleFittingBudget(
                width = 800,
                height = 49740,
                maxPixels = FrameDecodeTrustPolicy.FALLBACK_BUDGET_PIXELS,
            ),
        )
    }

    @Test
    fun `presupuesto del fallback - página normal arranca sin muestrear`() {
        assertEquals(
            1,
            FrameDecodeTrustPolicy.firstSampleFittingBudget(
                width = 1080,
                height = 1600,
                maxPixels = FrameDecodeTrustPolicy.FALLBACK_BUDGET_PIXELS,
            ),
        )
    }

    @Test
    fun `presupuesto del fallback - sube la escalera de potencias de dos`() {
        // 20000×20000 = 400MP: ×2 = 100MP, ×4 = 25MP ≤ 32MP.
        assertEquals(
            4,
            FrameDecodeTrustPolicy.firstSampleFittingBudget(
                width = 20000,
                height = 20000,
                maxPixels = FrameDecodeTrustPolicy.FALLBACK_BUDGET_PIXELS,
            ),
        )
    }

    @Test
    fun `presupuesto del fallback - una imagen absurda se queda en el techo`() {
        assertEquals(
            FrameDecodeTrustPolicy.MAX_SAMPLE,
            FrameDecodeTrustPolicy.firstSampleFittingBudget(
                width = 100000,
                height = 100000,
                maxPixels = FrameDecodeTrustPolicy.FALLBACK_BUDGET_PIXELS,
            ),
        )
    }

    @Test
    fun `presupuesto del fallback - entradas no positivas - el techo (defensivo)`() {
        assertEquals(
            FrameDecodeTrustPolicy.MAX_SAMPLE,
            FrameDecodeTrustPolicy.firstSampleFittingBudget(
                width = 0,
                height = 100,
                maxPixels = FrameDecodeTrustPolicy.FALLBACK_BUDGET_PIXELS,
            ),
        )
    }
}
