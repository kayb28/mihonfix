package fork.core.sources

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test

/**
 * Tests of the text-chapter probe report (sondeo de capítulos de texto): the header
 * counts reconcile (probed = sum of the four outcomes), each source shows the gate
 * that produced its candidate, the "busqueda-novela" gate carries the separate
 * title signal («novela» in the candidate title, sí/no), the per-gate totals split
 * the count by gate, and the closing line states the count is a floor.
 */
class TextChapterProbeReportTest {

    private fun result(
        name: String,
        outcome: TextProbeOutcome,
        gate: String = "",
        candidateTitle: String = "",
        chaptersProbed: Int = 0,
        chaptersWithText: Int = 0,
        detail: String = "",
    ) = TextProbeSourceResult(
        sourceName = name,
        outcome = outcome,
        gate = gate,
        candidateTitle = candidateTitle,
        chaptersProbed = chaptersProbed,
        chaptersWithText = chaptersWithText,
        detail = detail,
    )

    private val mixed = listOf(
        result(
            "Alfa",
            TextProbeOutcome.CON_TEXTO,
            gate = "busqueda-novela",
            candidateTitle = "Una novela ligera",
            chaptersProbed = 3,
            chaptersWithText = 2,
            detail = "contenedor chapter-video-frame",
        ),
        result(
            "Beta",
            TextProbeOutcome.CON_TEXTO,
            gate = "busqueda-novela",
            candidateTitle = "Reino de cenizas",
            chaptersProbed = 3,
            chaptersWithText = 1,
            detail = "contenedor chapter-video-frame",
        ),
        result(
            "Gamma",
            TextProbeOutcome.CON_TEXTO,
            gate = "populares",
            candidateTitle = "Crónicas del alba",
            chaptersProbed = 3,
            chaptersWithText = 3,
            detail = "señal genérica",
        ),
        result(
            "Delta",
            TextProbeOutcome.SIN_TEXTO,
            gate = "ultimos",
            candidateTitle = "Manga de prueba",
            chaptersProbed = 3,
            chaptersWithText = 0,
            detail = "sin prosa en los capítulos sondeados",
        ),
        result("Epsilon", TextProbeOutcome.ERROR_SONDEO, detail = "HTTP error 503"),
        result("Zeta", TextProbeOutcome.SIN_CAPITULOS, detail = "la candidata no trajo capítulos"),
    )

    @Test
    fun `tpr_1 the header counts reconcile with the outcome sum`() {
        val report = TextChapterProbeReport.build(mixed)
        report shouldContain "Fuentes sondeadas: 6"
        report shouldContain "Con texto: 3 · Sin texto: 1 · Error de sondeo: 1 · Sin capítulos: 1"
    }

    @Test
    fun `tpr_2 the CON_TEXTO sources are listed by name with their detail`() {
        val report = TextChapterProbeReport.build(mixed)
        val lines = report.lines()
        val conTextoHeader = lines.indexOf("Fuentes con texto:")
        val restoHeader = lines.indexOf("Resto de fuentes:")
        val conTextoLines = lines.subList(conTextoHeader + 1, restoHeader).filter { it.isNotEmpty() }
        conTextoLines.size shouldBe 3
        conTextoLines[0] shouldContain "Alfa"
        conTextoLines[0] shouldContain "contenedor chapter-video-frame"
        conTextoLines[1] shouldContain "Beta"
        conTextoLines[2] shouldContain "Gamma"
    }

    @Test
    fun `tpr_3 each source shows the gate that produced its candidate`() {
        val report = TextChapterProbeReport.build(mixed)
        report shouldContain "Alfa — CON_TEXTO · puerta: busqueda-novela"
        report shouldContain "Gamma — CON_TEXTO · puerta: populares"
        report shouldContain "Delta — SIN_TEXTO · puerta: ultimos"
        // No gate produced a candidate for Epsilon: no gate is shown for it.
        val epsilonLine = report.lines().first { it.startsWith("- Epsilon") }
        epsilonLine shouldContain "ERROR_SONDEO"
        (epsilonLine.contains("puerta:")) shouldBe false
    }

    @Test
    fun `tpr_4 the busqueda-novela gate marks whether the candidate title contains novela`() {
        val report = TextChapterProbeReport.build(mixed)
        val alfaLine = report.lines().first { it.startsWith("- Alfa") }
        alfaLine shouldContain "título contiene 'novela': sí"
        val betaLine = report.lines().first { it.startsWith("- Beta") }
        betaLine shouldContain "título contiene 'novela': no"
        // The signal belongs to the busqueda-novela gate only.
        val gammaLine = report.lines().first { it.startsWith("- Gamma") }
        (gammaLine.contains("título contiene")) shouldBe false
    }

    @Test
    fun `tpr_5 the per-gate totals split the candidates by gate`() {
        val report = TextChapterProbeReport.build(mixed)
        report shouldContain (
            "Candidatas por puerta: busqueda-novela: 2 · populares: 1 · ultimos: 1 · sin candidata: 2"
            )
    }

    @Test
    fun `tpr_6 the closing line states the count is a floor`() {
        val report = TextChapterProbeReport.build(mixed)
        report shouldContain "este conteo es un PISO"
        report shouldContain "1 serie × hasta 3 capítulos por fuente"
        report shouldContain "una fuente puede esconder texto en series no muestreadas"
    }
}
