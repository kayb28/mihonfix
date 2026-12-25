package fork.core.sources

import fork.core.repair.RepairFailureKind
import fork.core.repair.RepairFailureReason
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test

/**
 * Tests of the shareable probe report (probador de estatus de fuentes): the header
 * counts every verdict, a false error shows the search failure AND the direct door
 * answering, and a down source keeps both doors' errors — the data the report exists
 * to hand over.
 */
class SourceProbeReportTest {

    private fun row(
        name: String,
        status: SourceProbeStatus,
        attempts: Int = 1,
        searchFailure: RepairFailureReason? = null,
        directFailure: RepairFailureReason? = null,
        elapsedMs: Long = 1_000,
    ) = SourceProbeReportRow(
        name = name,
        lang = "es",
        verdict = SourceProbeVerdict(status, attempts, searchFailure, directFailure),
        elapsedMs = elapsedMs,
    )

    @Test
    fun `spr_1 the header counts every verdict`() {
        val report = SourceProbeReport.format(
            generatedAt = "2026-12-16 13:55",
            rows = listOf(
                row("Sana", SourceProbeStatus.OK_FIRST_TRY),
                row("Lenta", SourceProbeStatus.OK_AFTER_RETRIES, attempts = 3),
                row(
                    "Falsa",
                    SourceProbeStatus.FALSE_ERROR_BY_DOOR,
                    attempts = 3,
                    searchFailure = RepairFailureReason(RepairFailureKind.SOURCE_DOWN, "HTTP error 503"),
                ),
                row(
                    "Muerta",
                    SourceProbeStatus.DOWN,
                    attempts = 3,
                    searchFailure = RepairFailureReason(RepairFailureKind.SOURCE_DOWN, "HTTP error 503"),
                    directFailure = RepairFailureReason(RepairFailureKind.TIMEOUT, "probe timeout"),
                ),
            ),
        )
        report shouldContain "Fuentes probadas: 4"
        report shouldContain "Caídas: 1 · Errores falsos: 1 · OK tras reintentos: 1 · OK: 1"
    }

    @Test
    fun `spr_2 a false error shows the search failure and the direct door answering`() {
        val report = SourceProbeReport.format(
            generatedAt = "2026-12-16 13:55",
            rows = listOf(
                row(
                    "Falsa",
                    SourceProbeStatus.FALSE_ERROR_BY_DOOR,
                    attempts = 3,
                    searchFailure = RepairFailureReason(RepairFailureKind.SOURCE_DOWN, "HTTP error 503"),
                ),
            ),
        )
        report shouldContain "Falsa (es) — ERROR FALSO (falla la búsqueda, responde la directa)"
        report shouldContain "  Búsqueda: fuente caída — HTTP error 503"
        report shouldContain "  Directa: OK"
    }

    @Test
    fun `spr_3 a down source keeps both doors errors and a healthy one has no detail lines`() {
        val report = SourceProbeReport.format(
            generatedAt = "2026-12-16 13:55",
            rows = listOf(
                row(
                    "Muerta",
                    SourceProbeStatus.DOWN,
                    attempts = 3,
                    searchFailure = RepairFailureReason(RepairFailureKind.SOURCE_DOWN, "HTTP error 503"),
                    directFailure = RepairFailureReason(RepairFailureKind.TIMEOUT, "probe timeout"),
                ),
                row("Sana", SourceProbeStatus.OK_FIRST_TRY),
            ),
        )
        report shouldContain "  Búsqueda: fuente caída — HTTP error 503"
        report shouldContain "  Directa: tiempo de espera agotado — probe timeout"
        val lines = report.lines()
        val healthyIndex = lines.indexOfFirst { it.startsWith("Sana (es)") }
        lines[healthyIndex + 1] shouldBe ""
    }

    @Test
    fun `spr_4 each line ends with the probe time`() {
        val report = SourceProbeReport.format(
            generatedAt = "2026-12-16 13:55",
            rows = listOf(
                row("Sana", SourceProbeStatus.OK_FIRST_TRY, elapsedMs = 850),
                row("Lenta", SourceProbeStatus.OK_AFTER_RETRIES, attempts = 3, elapsedMs = 12_340),
            ),
        )
        report shouldContain "Sana (es) — OK · sondeo: 850 ms"
        report shouldContain "Lenta (es) — OK tras reintentos (intentos: 3) · sondeo: 12,3 s"
    }
}
