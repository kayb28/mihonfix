package fork.core.census

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * Tests of the pure census verdicts (censo de fuentes con WebView). The cases are the
 * owner's real 2026-12-21 census findings, so the rules stay pinned to observed
 * sites: the two betting takedowns (DapRob, MangaLector), the ManhwaShot move, the
 * Cloudflare walls, and the healthy majority — plus the discipline that a load that
 * never happened (timeout, transport error) is never a death verdict.
 */
class SourceCensusPolicyTest {

    @Test
    fun `sc_1 a source without a home URL is SIN_SITIO`() {
        SourceCensusPolicy.classify(SourceCensusProbe(requestedUrl = "")) shouldBe
            SourceCensusClass.SIN_SITIO
    }

    @Test
    fun `sc_2 a plain load on its own host is CARGO`() {
        val probe = SourceCensusProbe(
            requestedUrl = "https://inmanga.com",
            finalUrl = "https://www.inmanga.com/",
            title = "Manga Online - InManga",
            visibleText = "Manga Online - InManga Buscar manga",
        )
        SourceCensusPolicy.classify(probe) shouldBe SourceCensusClass.CARGO
    }

    @Test
    fun `sc_3 a Cloudflare challenge title is DESAFIO, never a death verdict`() {
        val probe = SourceCensusProbe(
            requestedUrl = "https://chochox.com",
            finalUrl = "https://chochox.com/",
            title = "Just a moment...",
            visibleText = "Just a moment...",
        )
        SourceCensusPolicy.classify(probe) shouldBe SourceCensusClass.DESAFIO
    }

    @Test
    fun `sc_4 a DDoS-Guard check page is DESAFIO`() {
        val probe = SourceCensusProbe(
            requestedUrl = "https://akuma.moe",
            finalUrl = "https://akuma.moe/",
            title = "DDoS-Guard",
            visibleText = "Checking your browser before accessing akuma.moe. Please wait a few seconds.",
        )
        SourceCensusPolicy.classify(probe) shouldBe SourceCensusClass.DESAFIO
    }

    @Test
    fun `sc_5 a redirect to a parked page is TOMADA (the MangaLector case)`() {
        val probe = SourceCensusProbe(
            requestedUrl = "https://mangalector.com",
            finalUrl = "https://3mbola999.com/language/en",
            title = "Site ready",
            visibleText = "Site ready. Nothing has been published here yet.",
        )
        SourceCensusPolicy.classify(probe) shouldBe SourceCensusClass.TOMADA
    }

    @Test
    fun `sc_6 a redirect to a betting page is TOMADA (the DapRob case)`() {
        val probe = SourceCensusProbe(
            requestedUrl = "https://daprob.com",
            finalUrl = "https://bonanza138d.com/",
            title = "Ninja138: Menuju Pucuk Ninja 138 Alternate Official",
            visibleText = "Situs slot online terpercaya, taruhan bola online setiap hari.",
        )
        SourceCensusPolicy.classify(probe) shouldBe SourceCensusClass.TOMADA
    }

    @Test
    fun `sc_7 a redirect to another manga site is REDIRIGE (the ManhwaShot case)`() {
        val probe = SourceCensusProbe(
            requestedUrl = "https://manhwashot.lat",
            finalUrl = "https://manhwashox.org/",
            title = "ManhwaShot - Lee manhwas en español",
            visibleText = "ManhwaShot Inicio Biblioteca",
        )
        SourceCensusPolicy.classify(probe) shouldBe SourceCensusClass.REDIRIGE
    }

    @Test
    fun `sc_8 a parked page on its own host is ESTACIONADA`() {
        val probe = SourceCensusProbe(
            requestedUrl = "https://3mbola999.com",
            finalUrl = "https://3mbola999.com/",
            title = "Site ready",
            visibleText = "Site ready. Nothing has been published here yet.",
        )
        SourceCensusPolicy.classify(probe) shouldBe SourceCensusClass.ESTACIONADA
    }

    @Test
    fun `sc_9 betting content served in place is TOMADA`() {
        val probe = SourceCensusProbe(
            requestedUrl = "https://ejemplo-scan.com",
            finalUrl = "https://ejemplo-scan.com/",
            title = "VIP333 - Link Resmi untuk Taruhan Bola Online Terpercaya",
            visibleText = "Taruhan bola online dan slot online setiap hari.",
        )
        SourceCensusPolicy.classify(probe) shouldBe SourceCensusClass.TOMADA
    }

    @Test
    fun `sc_10 a transport error is ERROR and keeps precedence over page signals`() {
        val probe = SourceCensusProbe(
            requestedUrl = "https://raikiscan.com",
            errorMessage = "-8 net::ERR_TIMED_OUT",
        )
        SourceCensusPolicy.classify(probe) shouldBe SourceCensusClass.ERROR
    }

    @Test
    fun `sc_11 a load that never settled is TIMEOUT`() {
        val probe = SourceCensusProbe(
            requestedUrl = "https://nobledicion.yoveo.xyz",
            finalUrl = "https://nobledicion.yoveo.xyz/",
            timedOut = true,
        )
        SourceCensusPolicy.classify(probe) shouldBe SourceCensusClass.TIMEOUT
    }

    @Test
    fun `sc_12 a timeout outranks an error text recorded on the way`() {
        val probe = SourceCensusProbe(
            requestedUrl = "https://example.com",
            errorMessage = "-2 net::ERR_FAILED",
            timedOut = true,
        )
        SourceCensusPolicy.classify(probe) shouldBe SourceCensusClass.TIMEOUT
    }

    @Test
    fun `sc_13 needsScreenshot is true only for doubtful classes`() {
        SourceCensusPolicy.needsScreenshot(SourceCensusClass.CARGO) shouldBe false
        SourceCensusPolicy.needsScreenshot(SourceCensusClass.SIN_SITIO) shouldBe false
        SourceCensusPolicy.needsScreenshot(SourceCensusClass.DESAFIO) shouldBe true
        SourceCensusPolicy.needsScreenshot(SourceCensusClass.REDIRIGE) shouldBe true
        SourceCensusPolicy.needsScreenshot(SourceCensusClass.TOMADA) shouldBe true
        SourceCensusPolicy.needsScreenshot(SourceCensusClass.ESTACIONADA) shouldBe true
        SourceCensusPolicy.needsScreenshot(SourceCensusClass.ERROR) shouldBe true
        SourceCensusPolicy.needsScreenshot(SourceCensusClass.TIMEOUT) shouldBe true
    }
}
