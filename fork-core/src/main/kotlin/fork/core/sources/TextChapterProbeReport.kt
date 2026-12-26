package fork.core.sources

/** The outcome of probing one source for hidden text chapters. */
enum class TextProbeOutcome {
    /** At least one probed chapter carried novel prose. */
    CON_TEXTO,

    /** Chapters were probed and none carried novel prose. */
    SIN_TEXTO,

    /** The probe itself failed (search, candidate or chapter fetch errored). */
    ERROR_SONDEO,

    /** The candidate series had no chapters to probe. */
    SIN_CAPITULOS,
}

/**
 * One row of the text-chapter probe report: the source, its outcome, the GATE that
 * produced the candidate series and the candidate's title.
 *
 * [gate] is one of "busqueda-novela" (the «novela» search), "populares", "ultimos"
 * or "" when no gate produced a candidate. Rows that did get a candidate keep
 * their gate even when the probe then fails (ERROR_SONDEO after the candidate
 * was chosen, SIN_CAPITULOS).
 * The gate is data, not decoration: a CON_TEXTO found through the «novela» search
 * does not weigh the same as one found in popular series, and the report's per-gate
 * totals keep the two readings separate.
 */
data class TextProbeSourceResult(
    val sourceName: String,
    val outcome: TextProbeOutcome,
    val gate: String,
    val candidateTitle: String,
    val chaptersProbed: Int,
    val chaptersWithText: Int,
    val detail: String,
)

/**
 * Sondeo de capítulos de texto: the plain-text report of a probe run, built so the
 * user can hand it over (share sheet) and read, per source, the outcome, the gate
 * that produced its candidate and — for the "busqueda-novela" gate — whether the
 * candidate's title literally contains «novela», a signal SEPARATE from the prose
 * verdict (a title can say «novela» over image chapters, and prose can hide under a
 * title that never says it). Pure text building, no Android.
 *
 * The header counts reconcile: probed sources = the sum of the four outcome counts,
 * and the per-gate totals count every candidate by the gate that produced it.
 */
object TextChapterProbeReport {

    /** Gate value: the candidate came from searching the source for «novela». */
    const val GATE_BUSQUEDA_NOVELA: String = "busqueda-novela"

    /** Gate value: the candidate came from the source's popular series. */
    const val GATE_POPULARES: String = "populares"

    /** Gate value: the candidate came from the source's latest series. */
    const val GATE_ULTIMOS: String = "ultimos"

    fun build(results: List<TextProbeSourceResult>): String = buildString {
        appendLine("MihonFix — sondeo de capítulos de texto")
        appendLine("Fuentes sondeadas: ${results.size}")
        val conTexto = results.count { it.outcome == TextProbeOutcome.CON_TEXTO }
        val sinTexto = results.count { it.outcome == TextProbeOutcome.SIN_TEXTO }
        val errorSondeo = results.count { it.outcome == TextProbeOutcome.ERROR_SONDEO }
        val sinCapitulos = results.count { it.outcome == TextProbeOutcome.SIN_CAPITULOS }
        appendLine(
            "Con texto: $conTexto · Sin texto: $sinTexto · " +
                "Error de sondeo: $errorSondeo · Sin capítulos: $sinCapitulos",
        )
        val porNovela = results.count { it.gate == GATE_BUSQUEDA_NOVELA }
        val porPopulares = results.count { it.gate == GATE_POPULARES }
        val porUltimos = results.count { it.gate == GATE_ULTIMOS }
        val sinCandidata = results.count { it.gate.isEmpty() }
        appendLine(
            "Candidatas por puerta: busqueda-novela: $porNovela · populares: $porPopulares · " +
                "ultimos: $porUltimos · sin candidata: $sinCandidata",
        )
        appendLine()
        appendLine("Fuentes con texto:")
        for (result in results.filter { it.outcome == TextProbeOutcome.CON_TEXTO }) {
            appendLine(sourceLine(result))
        }
        appendLine()
        appendLine("Resto de fuentes:")
        for (result in results.filter { it.outcome != TextProbeOutcome.CON_TEXTO }) {
            appendLine(sourceLine(result))
        }
        appendLine()
        appendLine(
            "Nota: este conteo es un PISO — muestreo: 1 serie × hasta 3 capítulos por fuente; " +
                "una fuente puede esconder texto en series no muestreadas.",
        )
    }

    private fun sourceLine(result: TextProbeSourceResult): String = buildString {
        append("- ${result.sourceName} — ${outcomeLabel(result.outcome)}")
        if (result.gate.isNotEmpty()) {
            append(" · puerta: ${result.gate}")
        }
        if (result.gate == GATE_BUSQUEDA_NOVELA) {
            val signal = if (result.candidateTitle.contains("novela", ignoreCase = true)) "sí" else "no"
            append(" · título contiene 'novela': $signal")
        }
        append(" · capítulos sondeados: ${result.chaptersProbed} · con texto: ${result.chaptersWithText}")
        if (result.detail.isNotEmpty()) {
            append(" — ${result.detail}")
        }
    }

    private fun outcomeLabel(outcome: TextProbeOutcome): String = when (outcome) {
        TextProbeOutcome.CON_TEXTO -> "CON_TEXTO"
        TextProbeOutcome.SIN_TEXTO -> "SIN_TEXTO"
        TextProbeOutcome.ERROR_SONDEO -> "ERROR_SONDEO"
        TextProbeOutcome.SIN_CAPITULOS -> "SIN_CAPITULOS"
    }
}
