package fork.core.migration

import java.util.Locale

/**
 * One candidate the bulk-migration selector actually judged for a title: the
 * per-source pick that survived the pre-rating filter and the chapter rule and
 * reached the winner comparison, with every mark the comparison used. The
 * owner's commission of 2026-12-16: after a run whose automatic picks crowned
 * different works while the right title sat eligible in the manual list, the
 * selector must say what it based each score on — this report is that account,
 * shareable as plain text like the source probe's log.
 */
data class SelectionCandidate(
    /** Display name of the source that produced this pick. */
    val sourceName: String,
    /** The candidate's title in that source. */
    val title: String,
    /**
     * The engine's title similarity in [0, 1]: always the real comparison of
     * the candidate's title against the library title.
     */
    val similarity: Double,
    /** The strict exact-title pass accepted this candidate. */
    val isExactTitle: Boolean,
    /**
     * The source returned exactly one result. The mark records only that
     * circumstance: the similarity is still the real title comparison, like
     * any other candidate's.
     */
    val isSingleResult: Boolean,
    /** Exact title, but no author/genre evidence on either side to validate it. */
    val exactUnverified: Boolean,
    /** The pick was decided by the description, not the title. */
    val matchedByDescription: Boolean,
    /** The destination sheet failed to load when probed. */
    val destinationSheetBroken: Boolean,
    /** Chapters the candidate reported (0 when unknown). */
    val chapterCount: Int,
    /** Highest chapter number recognized in the candidate, when any. */
    val latestChapter: Double?,
    /** Chapters the candidate trails the library copy by; null when there is no gap. */
    val chaptersBehind: Int?,
    /** True for the one candidate the selector crowned for this title. */
    val isWinner: Boolean,
)

/**
 * One library title's judged table: the candidates of [SelectionCandidate] in
 * the order the winner comparison saw them. An empty list means no source
 * produced an eligible pick — the title was left without a destination.
 */
data class SelectionEntry(
    /** The library title that was searched. */
    val originalTitle: String,
    /** Display name of the source the title is leaving. */
    val originSource: String,
    /** Chapters the library copy had when the search ran. */
    val originalChapterCount: Int,
    /** True when this pass searched by description instead of by title. */
    val byDescription: Boolean,
    /** The judged candidates, winner included and marked. */
    val candidates: List<SelectionCandidate>,
)

/**
 * Renders the selection report of one bulk-migration run as shareable plain
 * text (pure, ADR-001). The header states the comparison order the run used —
 * [ChapterPreferencePolicy]'s tiers under the preferences in force — so the
 * reader can replay each crowning by hand: a pick is only explainable against
 * the rules that were active when it was made.
 */
object SelectionReport {

    fun render(
        entries: List<SelectionEntry>,
        prioritizeByChapters: Boolean,
        deepSearchMode: Boolean,
    ): String = buildString {
        appendLine("MihonFix — registro de selección (migrar varios)")
        appendLine()
        appendLine("Cómo eligió el selector en esta corrida, en orden:")
        appendLine("1. Un acierto por título le gana siempre a uno por descripción.")
        if (prioritizeByChapters) {
            appendLine(
                "2. Con «priorizar por capítulos» activado: gana el candidato con más capítulos, título exacto incluido.",
            )
        } else {
            appendLine("2. Sin «priorizar por capítulos»: un título exacto le gana a uno parcial.")
        }
        appendLine("3. Mayor similitud de título. 4. Capítulo más alto.")
        if (deepSearchMode) {
            appendLine("La búsqueda profunda estaba activada en esta corrida.")
        }
        appendLine()
        appendLine(
            "«Resultado único»: la fuente devolvió un solo resultado; su similitud es la comparación real de su título, como la de cualquier otro candidato.",
        )
        appendLine(
            "Solo llegan a esta mesa los candidatos que pasaron el filtro de irrelevantes y la regla de 6 capítulos; lo descartado antes no aparece.",
        )
        for (entry in entries) {
            appendLine()
            appendEntry(entry)
        }
    }

    private fun StringBuilder.appendEntry(entry: SelectionEntry) {
        val mode = if (entry.byDescription) " · búsqueda por descripción" else ""
        appendLine(
            "■ ${entry.originalTitle} (${entry.originSource}, ${entry.originalChapterCount} caps en biblioteca)$mode",
        )
        if (entry.candidates.isEmpty()) {
            appendLine("  Sin candidatos elegibles: ninguna fuente produjo un pick que llegara a la comparación.")
            return
        }
        for (candidate in entry.candidates) {
            appendLine("  ${if (candidate.isWinner) "★ ELEGIDO" else "·"} ${candidate.describe()}")
        }
    }

    private fun SelectionCandidate.describe(): String = buildString {
        append("$title · $sourceName · similitud ${formatScore(similarity)} · ${matchKind()}")
        append(" · $chapterCount capítulos")
        latestChapter?.let { append(" (último ${formatChapter(it)})") }
        chaptersBehind?.let { append(" · va $it caps atrás") }
        if (exactUnverified) append(" · sin datos para validar")
        if (destinationSheetBroken) append(" · la ficha no carga")
    }

    private fun SelectionCandidate.matchKind(): String = when {
        matchedByDescription -> "por descripción"
        isSingleResult -> "resultado único"
        isExactTitle -> "título exacto"
        else -> "título parcial"
    }

    private fun formatScore(score: Double): String = String.format(Locale.ROOT, "%.2f", score)

    private fun formatChapter(chapter: Double): String =
        if (chapter % 1.0 == 0.0) chapter.toInt().toString() else chapter.toString()
}
