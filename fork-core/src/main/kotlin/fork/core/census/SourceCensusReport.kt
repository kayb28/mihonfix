package fork.core.census

/** One row of the shareable census report: the source's identity plus its census evidence. */
data class SourceCensusReportRow(
    val name: String,
    val lang: String,
    val probe: SourceCensusProbe,
    val censusClass: SourceCensusClass,
    val screenshotFile: String? = null,
)

/**
 * Censo de fuentes con WebView: the plain-text report of a census run, built so the
 * user can hand it over (share sheet) and the per-source data — requested and final
 * URL, title, construction theme, exact load error — can be contrasted against the
 * extension each source ships and the network census taken from the agent's machine.
 * Pure text building, no Android: the app passes the rows and the run's timestamp.
 *
 * One line per source; the evidence travels on indented detail lines. Rows arrive
 * pre-sorted by the caller (problems first, then name).
 */
object SourceCensusReport {

    fun format(generatedAt: String, rows: List<SourceCensusReportRow>): String = buildString {
        appendLine("MihonFix — censo de fuentes (WebView)")
        appendLine("Fecha: $generatedAt")
        appendLine("Fuentes censadas: ${rows.size}")
        appendLine(
            "Cargó: ${rows.count { it.censusClass == SourceCensusClass.CARGO }} · " +
                "Desafío: ${rows.count { it.censusClass == SourceCensusClass.DESAFIO }} · " +
                "Redirige: ${rows.count { it.censusClass == SourceCensusClass.REDIRIGE }} · " +
                "Tomada: ${rows.count { it.censusClass == SourceCensusClass.TOMADA }} · " +
                "Estacionada: ${rows.count { it.censusClass == SourceCensusClass.ESTACIONADA }} · " +
                "Error: ${rows.count { it.censusClass == SourceCensusClass.ERROR }} · " +
                "Timeout: ${rows.count { it.censusClass == SourceCensusClass.TIMEOUT }} · " +
                "Sin sitio: ${rows.count { it.censusClass == SourceCensusClass.SIN_SITIO }}",
        )
        appendLine()
        for (row in rows) {
            appendLine("${row.name} (${row.lang}) — ${classLabel(row.censusClass)}")
            appendLine("  Pedida: ${row.probe.requestedUrl}")
            val finalUrl = row.probe.finalUrl
            if (finalUrl != null && finalUrl != row.probe.requestedUrl) {
                appendLine("  Final: $finalUrl")
            }
            row.probe.title?.takeIf { it.isNotBlank() }?.let { appendLine("  Título: $it") }
            row.probe.theme?.takeIf { it.isNotBlank() }?.let { appendLine("  Tema: $it") }
            row.probe.errorMessage?.let { appendLine("  Error: $it") }
            row.screenshotFile?.takeIf { it.isNotBlank() }?.let { appendLine("  Captura: $it") }
        }
    }

    private fun classLabel(censusClass: SourceCensusClass): String = when (censusClass) {
        SourceCensusClass.CARGO -> "CARGÓ"
        SourceCensusClass.DESAFIO -> "DESAFÍO SIN RESOLVER"
        SourceCensusClass.REDIRIGE -> "REDIRIGE A OTRO DOMINIO"
        SourceCensusClass.TOMADA -> "DOMINIO TOMADO"
        SourceCensusClass.ESTACIONADA -> "ESTACIONADA / EN VENTA"
        SourceCensusClass.ERROR -> "ERROR DE CARGA"
        SourceCensusClass.TIMEOUT -> "SIN RESPUESTA (TIMEOUT)"
        SourceCensusClass.SIN_SITIO -> "SIN SITIO FIJO"
    }
}
