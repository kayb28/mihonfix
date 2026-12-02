package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * Regresiones visor R2 (orden 2026-12-02): el ancla del restore del continuo se
 * liberaba con solo "ancla centrada + superficie con ancho real", dejando el
 * aspecto del ancla en el placeholder 0.7; con tiras a fit-ancho (aspecto real
 * 60+) los offsets reales son decenas de veces los placeholder, el viewport caia
 * a una pagina temprana (la 1) y el reporte la GUARDABA como progreso. La
 * decision es pura, JVM-testable: [ContinuousRestorePolicy].
 */
class ContinuousRestorePolicyTest {

    // R2: with the anchor page's aspect still unknown (every layout number is the 0.7
    // placeholder), a real surface width alone must NOT release the restore anchor: the
    // pre-fix condition released here, later relayouts grew the strip under a stale
    // scrollPos and the viewport fell to an early page (typically the first), which the
    // report policy then saved as progress.
    @Test
    fun `R2 anchor with unknown aspect is not released on a real surface width`() {
        ContinuousRestorePolicy.shouldReleaseAnchor(
            anchorOnScreen = true,
            surfaceWidthPx = 1080,
            anchorAspectKnown = false,
        ) shouldBe false
    }

    // R2: the anchor releases once the anchor page's REAL aspect arrived: the layout it
    // anchors is stable and the glue has landed.
    @Test
    fun `R2 anchor with known aspect and real surface is released`() {
        ContinuousRestorePolicy.shouldReleaseAnchor(
            anchorOnScreen = true,
            surfaceWidthPx = 1080,
            anchorAspectKnown = true,
        ) shouldBe true
    }

    // P1-style pins: no release before the surface reports its real size, and no release
    // while the anchor page is not the one on screen.
    @Test
    fun `anchor is not released on a placeholder-sized surface`() {
        ContinuousRestorePolicy.shouldReleaseAnchor(
            anchorOnScreen = true,
            surfaceWidthPx = 1,
            anchorAspectKnown = true,
        ) shouldBe false
    }

    @Test
    fun `anchor is not released while off-screen`() {
        ContinuousRestorePolicy.shouldReleaseAnchor(
            anchorOnScreen = false,
            surfaceWidthPx = 1080,
            anchorAspectKnown = true,
        ) shouldBe false
    }
}
