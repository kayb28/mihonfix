package fork.core.census

/** One row of the shareable census report: the source's identity plus its census evidence. */
data class SourceCensusReportRow(
    val name: String,
    val lang: String,
    val probe: SourceCensusProbe,
    val censusClass: SourceCensusClass,
    val screenshotFile: String? = null,
    val secondPass: Boolean = false,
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
        val instrumentCount = rows.count { it.probe.instrumentError != null }
        val errorRows = rows.filter { it.censusClass == SourceCensusClass.ERROR && it.probe.instrumentError == null }
        val timeoutRows = rows.filter { it.censusClass == SourceCensusClass.TIMEOUT }
        val timeoutPartialCount = timeoutRows.count { hasPartialPage(it.probe) }
        val errorSummary = buildErrorSummary(errorRows)
        val timeoutSummary = if (timeoutRows.isNotEmpty()) {
            "${timeoutRows.size} (con parcial: $timeoutPartialCount)"
        } else {
            "0"
        }

        appendLine("MihonFix — censo de fuentes (WebView)")
        appendLine("Fecha: $generatedAt")
        appendLine("Fuentes censadas: ${rows.size}")
        appendLine(
            "Cargó: ${rows.count { it.censusClass == SourceCensusClass.CARGO }} · " +
                "Desafío: ${rows.count { it.censusClass == SourceCensusClass.DESAFIO }} · " +
                "Redirige: ${rows.count { it.censusClass == SourceCensusClass.REDIRIGE }} · " +
                "Tomada: ${rows.count { it.censusClass == SourceCensusClass.TOMADA }} · " +
                "Estacionada: ${rows.count { it.censusClass == SourceCensusClass.ESTACIONADA }} · " +
                "Error: $errorSummary · " +
                "Timeout: $timeoutSummary · " +
                "Instrumento: $instrumentCount · " +
                "Sin sitio: ${rows.count { it.censusClass == SourceCensusClass.SIN_SITIO }}",
        )
        appendLine()
        for (row in rows) {
            appendLine("${row.name} (${row.lang}) — ${rowLabel(row)}")
            appendLine("  Pedida: ${row.probe.requestedUrl}")
            val finalUrl = row.probe.finalUrl
            if (finalUrl != null && finalUrl != row.probe.requestedUrl) {
                appendLine("  Final: $finalUrl")
            }
            row.probe.title?.takeIf { it.isNotBlank() }?.let { appendLine("  Título: $it") }
            row.probe.theme?.takeIf { it.isNotBlank() }?.let { appendLine("  Tema: $it") }
            row.probe.instrumentError?.let { appendLine("  Instrumento: $it") }
            row.probe.errorMessage?.let { message ->
                val kind = SourceCensusPolicy.errorKind(message)
                val suffix = if (kind != null) " (${errorKindLabel(kind)})" else ""
                appendLine("  Error: $message$suffix")
            }
            if (row.secondPass) {
                appendLine("  2ª pasada: sí")
            }
            row.screenshotFile?.takeIf { it.isNotBlank() }?.let { appendLine("  Captura: $it") }
        }
    }

    private fun buildErrorSummary(errorRows: List<SourceCensusReportRow>): String {
        if (errorRows.isEmpty()) return "0"
        val counts = errorRows
            .mapNotNull { SourceCensusPolicy.errorKind(it.probe.errorMessage) }
            .groupingBy { it }
            .eachCount()
        val breakdown = ERROR_KIND_ORDER.mapNotNull { kind ->
            val count = counts[kind] ?: 0
            if (count > 0) "${errorKindLabel(kind)} $count" else null
        }
        return if (breakdown.isEmpty()) {
            errorRows.size.toString()
        } else {
            "${errorRows.size} (${breakdown.joinToString(" · ")})"
        }
    }

    private fun rowLabel(row: SourceCensusReportRow): String {
        if (row.probe.instrumentError != null) return "FALLO DEL INSTRUMENTO"
        if (row.censusClass == SourceCensusClass.TIMEOUT && hasPartialPage(row.probe)) {
            return "SIN RESPUESTA (TIMEOUT) — CON PÁGINA PARCIAL"
        }
        return classLabel(row.censusClass)
    }

    private fun hasPartialPage(probe: SourceCensusProbe): Boolean =
        probe.finalUrl != null || !probe.title.isNullOrBlank()

    private fun errorKindLabel(kind: CensusErrorKind): String = when (kind) {
        CensusErrorKind.CONEXION -> "conexión"
        CensusErrorKind.DNS -> "dns"
        CensusErrorKind.SSL -> "ssl"
        CensusErrorKind.RED -> "red"
        CensusErrorKind.OTRO -> "otro"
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

    private val ERROR_KIND_ORDER = listOf(
        CensusErrorKind.CONEXION,
        CensusErrorKind.DNS,
        CensusErrorKind.SSL,
        CensusErrorKind.RED,
        CensusErrorKind.OTRO,
    )
}
