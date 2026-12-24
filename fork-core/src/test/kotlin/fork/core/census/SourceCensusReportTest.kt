package fork.core.census

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test

/** Tests of the shareable census report text: header counts and per-source evidence lines. */
class SourceCensusReportTest {

    private val rows = listOf(
        SourceCensusReportRow(
            name = "InManga",
            lang = "es",
            probe = SourceCensusProbe(
                requestedUrl = "https://inmanga.com",
                finalUrl = "https://www.inmanga.com/",
                title = "Manga Online - InManga",
            ),
            censusClass = SourceCensusClass.CARGO,
        ),
        SourceCensusReportRow(
            name = "DapRob",
            lang = "es",
            probe = SourceCensusProbe(
                requestedUrl = "https://daprob.com",
                finalUrl = "https://bonanza138d.com/",
                title = "Ninja138",
            ),
            censusClass = SourceCensusClass.TOMADA,
        ),
        SourceCensusReportRow(
            name = "Raiki Scan",
            lang = "es",
            probe = SourceCensusProbe(
                requestedUrl = "https://raikiscan.com",
                errorMessage = "-8 net::ERR_TIMED_OUT",
            ),
            censusClass = SourceCensusClass.ERROR,
        ),
    )

    @Test
    fun `scr_1 the header counts every class`() {
        val report = SourceCensusReport.format("2026-12-21 19:20", rows)
        report shouldContain "Fuentes censadas: 3"
        report shouldContain "Cargó: 1"
        report shouldContain "Tomada: 1"
        report shouldContain "Error: 1"
        report shouldContain "Desafío: 0"
    }

    @Test
    fun `scr_2 each row carries its evidence lines`() {
        val report = SourceCensusReport.format("2026-12-21 19:20", rows)
        report shouldContain "InManga (es) — CARGÓ"
        report shouldContain "  Pedida: https://inmanga.com"
        report shouldContain "  Final: https://www.inmanga.com/"
        report shouldContain "  Título: Manga Online - InManga"
        report shouldContain "DapRob (es) — DOMINIO TOMADO"
        report shouldContain "Raiki Scan (es) — ERROR DE CARGA"
        report shouldContain "  Error: -8 net::ERR_TIMED_OUT"
    }

    @Test
    fun `scr_3 a row without a different final URL omits the Final line`() {
        val single = listOf(
            SourceCensusReportRow(
                name = "Komga",
                lang = "all",
                probe = SourceCensusProbe(requestedUrl = ""),
                censusClass = SourceCensusClass.SIN_SITIO,
            ),
        )
        val report = SourceCensusReport.format("2026-12-21 19:20", single)
        report shouldContain "Komga (all) — SIN SITIO FIJO"
        report.contains("Final:") shouldBe false
    }

    @Test
    fun `scr_4 a row with a screenshot appends the Captura line and without one omits it`() {
        val reportRows = listOf(
            SourceCensusReportRow(
                name = "DapRob",
                lang = "es",
                probe = SourceCensusProbe(
                    requestedUrl = "https://daprob.com",
                    finalUrl = "https://bonanza138d.com/",
                    title = "Ninja138",
                ),
                censusClass = SourceCensusClass.TOMADA,
                screenshotFile = "daprob.com-tomada.jpg",
            ),
            SourceCensusReportRow(
                name = "InManga",
                lang = "es",
                probe = SourceCensusProbe(
                    requestedUrl = "https://inmanga.com",
                    finalUrl = "https://www.inmanga.com/",
                ),
                censusClass = SourceCensusClass.CARGO,
            ),
        )
        val lines = SourceCensusReport.format("2026-12-21 19:20", reportRows).lines()
        val titleIndex = lines.indexOf("  Título: Ninja138")
        lines[titleIndex + 1] shouldBe "  Captura: daprob.com-tomada.jpg"
        lines.count { it.startsWith("  Captura:") } shouldBe 1
    }

    @Test
    fun `scr_5 the summary separates instrument failures, breaks errors down and counts partial timeouts`() {
        val mixed = listOf(
            SourceCensusReportRow(
                name = "InstFail",
                lang = "es",
                probe = SourceCensusProbe(
                    requestedUrl = "https://inst.example",
                    instrumentError = "no se pudo reiniciar la vista a about:blank",
                ),
                censusClass = SourceCensusClass.ERROR,
            ),
            SourceCensusReportRow(
                name = "ConnErr",
                lang = "es",
                probe = SourceCensusProbe(
                    requestedUrl = "https://conn.example",
                    errorMessage = "-6 net::ERR_CONNECTION_REFUSED",
                ),
                censusClass = SourceCensusClass.ERROR,
            ),
            SourceCensusReportRow(
                name = "SslErr",
                lang = "en",
                probe = SourceCensusProbe(
                    requestedUrl = "https://ssl.example",
                    errorMessage = "-11 net::ERR_CERT_AUTHORITY_INVALID",
                ),
                censusClass = SourceCensusClass.ERROR,
            ),
            SourceCensusReportRow(
                name = "NetTimeoutErr",
                lang = "en",
                probe = SourceCensusProbe(
                    requestedUrl = "https://net.example",
                    errorMessage = "-6 net::ERR_CONNECTION_TIMED_OUT",
                ),
                censusClass = SourceCensusClass.ERROR,
            ),
            SourceCensusReportRow(
                name = "PartialTimeout",
                lang = "es",
                probe = SourceCensusProbe(
                    requestedUrl = "https://partial.example",
                    finalUrl = "https://partial.example/home",
                    title = "Cargando…",
                    timedOut = true,
                ),
                censusClass = SourceCensusClass.TIMEOUT,
                secondPass = true,
            ),
            SourceCensusReportRow(
                name = "SilentTimeout",
                lang = "es",
                probe = SourceCensusProbe(
                    requestedUrl = "https://silent.example",
                    timedOut = true,
                ),
                censusClass = SourceCensusClass.TIMEOUT,
            ),
            SourceCensusReportRow(
                name = "OkSource",
                lang = "es",
                probe = SourceCensusProbe(
                    requestedUrl = "https://ok.example",
                    finalUrl = "https://ok.example",
                ),
                censusClass = SourceCensusClass.CARGO,
            ),
        )
        val report = SourceCensusReport.format("2026-12-24 12:00", mixed)
        report shouldContain
            "Cargó: 1 · Desafío: 0 · Redirige: 0 · Tomada: 0 · Estacionada: 0 · " +
            "Error: 3 (conexión 1 · ssl 1 · red 1) · " +
            "Timeout: 2 (con parcial: 1) · " +
            "Instrumento: 1 · " +
            "Sin sitio: 0"
        report shouldContain "InstFail (es) — FALLO DEL INSTRUMENTO"
        report shouldContain "  Instrumento: no se pudo reiniciar la vista a about:blank"
        report.contains("InstFail (es) — ERROR DE CARGA") shouldBe false
        report shouldContain "  Error: -6 net::ERR_CONNECTION_REFUSED (conexión)"
        report shouldContain "  Error: -11 net::ERR_CERT_AUTHORITY_INVALID (ssl)"
        report shouldContain "  Error: -6 net::ERR_CONNECTION_TIMED_OUT (red)"
        report shouldContain "PartialTimeout (es) — SIN RESPUESTA (TIMEOUT) — CON PÁGINA PARCIAL"
        report shouldContain "  2ª pasada: sí"
        report shouldContain "SilentTimeout (es) — SIN RESPUESTA (TIMEOUT)"
        report.contains("SilentTimeout (es) — SIN RESPUESTA (TIMEOUT) — CON PÁGINA PARCIAL") shouldBe false
    }

    @Test
    fun `scr_6 zero counts omit the breakdown parentheses but keep the instrument counter`() {
        val single = listOf(
            SourceCensusReportRow(
                name = "OkSource",
                lang = "es",
                probe = SourceCensusProbe(
                    requestedUrl = "https://ok.example",
                    finalUrl = "https://ok.example",
                ),
                censusClass = SourceCensusClass.CARGO,
            ),
        )
        val report = SourceCensusReport.format("2026-12-24 12:00", single)
        report shouldContain
            "Cargó: 1 · Desafío: 0 · Redirige: 0 · Tomada: 0 · Estacionada: 0 · " +
            "Error: 0 · Timeout: 0 · Instrumento: 0 · Sin sitio: 0"
        report.contains("  2ª pasada: sí") shouldBe false
    }
}
