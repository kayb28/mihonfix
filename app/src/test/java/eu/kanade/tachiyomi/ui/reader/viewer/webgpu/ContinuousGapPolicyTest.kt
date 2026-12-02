package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * Enmienda v2 (orden 2026-12-02, re-chequeo del usuario): el gap entre capitulos sigue
 * el ajuste «Gap» del usuario (default 0) - la banda fija del 10 % era la linea ENTRE
 * CAPITULOS que el usuario reporto. Decision pura, JVM-testable: [ContinuousGapPolicy].
 */
class ContinuousGapPolicyTest {

    // FIX 0: the user's «Gap» setting decides the band: with the default 0 NO band is
    // painted between chapters. The pre-fix layout painted a fixed 10%-of-width band
    // whenever the gaps-using mode was on - the reported lines between chapters.
    @Test
    fun `FIX0 gap follows the user setting, zero means no band`() {
        ContinuousGapPolicy.chapterGapPx(useGap = true, gapPercent = 0, surfaceWidthPx = 1080) shouldBe 0f
    }

    // FIX 0: a non-zero setting paints that fraction of the surface width (the same
    // reading the HQ viewer makes: continuousGap / 100f), not a fixed fraction.
    @Test
    fun `FIX0 a non-zero setting paints that fraction of the surface width`() {
        ContinuousGapPolicy.chapterGapPx(useGap = true, gapPercent = 20, surfaceWidthPx = 1000) shouldBe 200f
    }

    // Pin: the gaps-off mode (WEBTOON) never paints a band, whatever the setting says.
    @Test
    fun `the gaps-off mode never paints a band`() {
        ContinuousGapPolicy.chapterGapPx(useGap = false, gapPercent = 20, surfaceWidthPx = 1000) shouldBe 0f
    }
}
