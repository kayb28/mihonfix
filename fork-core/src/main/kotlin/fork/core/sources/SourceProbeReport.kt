package fork.core.sources

import fork.core.repair.RepairFailureKind

/** One row of the shareable probe report: the source's identity plus its verdict. */
data class SourceProbeReportRow(
    val name: String,
    val lang: String,
    val verdict: SourceProbeVerdict,
    val elapsedMs: Long,
    val disabled: Boolean = false,
)

/**
 * Probador de estatus de fuentes: the plain-text report of a probe run, built so the
 * user can hand it over (share sheet) and the per-source data — status, attempts, the
 * probe time and the exact error of each door — can drive the web engines' adaptation. Pure text
 * building, no Android: the app passes the rows and the run's timestamp as text.
 *
 * Every probed source gets one line; the failures get indented detail lines with the
 * classified error and the raw technical message of each door that failed.
 */
object SourceProbeReport {

    fun format(generatedAt: String, rows: List<SourceProbeReportRow>): String = buildString {
        appendLine("MihonFix — probador de estatus de fuentes")
        appendLine("Fecha: $generatedAt")
        appendLine("Fuentes probadas: ${rows.size}")
        val down = rows.count { it.verdict.status == SourceProbeStatus.DOWN }
        val falseError = rows.count { it.verdict.status == SourceProbeStatus.FALSE_ERROR_BY_DOOR }
        val retries = rows.count { it.verdict.status == SourceProbeStatus.OK_AFTER_RETRIES }
        val ok = rows.count { it.verdict.status == SourceProbeStatus.OK_FIRST_TRY }
        appendLine("Caídas: $down · Errores falsos: $falseError · OK tras reintentos: $retries · OK: $ok")
        appendLine()
        for (row in rows) {
            val disabledMark = if (row.disabled) " · desactivada" else ""
            appendLine(
                "${row.name} (${row.lang}) — ${statusLabel(row)}$disabledMark" +
                    " · sondeo: ${durationLabel(row.elapsedMs)}",
            )
            row.verdict.searchFailure?.let { failure ->
                appendLine("  Búsqueda: ${kindLabel(failure.kind)} — ${failure.technicalMessage}")
            }
            row.verdict.directFailure?.let { failure ->
                appendLine("  Directa: ${kindLabel(failure.kind)} — ${failure.technicalMessage}")
            }
            if (row.verdict.status == SourceProbeStatus.FALSE_ERROR_BY_DOOR) {
                appendLine("  Directa: OK")
            }
        }
    }

    /** The probe time of one source: raw milliseconds under a second, one decimal of seconds above. */
    private fun durationLabel(elapsedMs: Long): String =
        if (elapsedMs < 1_000) {
            "$elapsedMs ms"
        } else {
            val tenths = elapsedMs / 100
            "${tenths / 10},${tenths % 10} s"
        }

    private fun statusLabel(row: SourceProbeReportRow): String = when (row.verdict.status) {
        SourceProbeStatus.OK_FIRST_TRY -> "OK"
        SourceProbeStatus.OK_AFTER_RETRIES -> "OK tras reintentos (intentos: ${row.verdict.searchAttempts})"
        SourceProbeStatus.FALSE_ERROR_BY_DOOR -> "ERROR FALSO (falla la búsqueda, responde la directa)"
        SourceProbeStatus.DOWN -> "CAÍDA"
    }

    private fun kindLabel(kind: RepairFailureKind): String = when (kind) {
        RepairFailureKind.LINK_DOWN -> "enlace caído"
        RepairFailureKind.SOURCE_DOWN -> "fuente caída"
        RepairFailureKind.NO_CONNECTION -> "sin conexión"
        RepairFailureKind.TIMEOUT -> "tiempo de espera agotado"
        RepairFailureKind.UNKNOWN -> "error desconocido"
    }
}
