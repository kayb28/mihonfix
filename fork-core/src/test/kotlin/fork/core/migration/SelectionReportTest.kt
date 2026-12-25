package fork.core.migration

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test

/**
 * Behavior tests of the selection report (the owner's commission of
 * 2026-12-16: the selector must say what it based each score on, after a run
 * crowned different works while the right title sat eligible in the list).
 */
class SelectionReportTest {

    private fun candidate(
        title: String,
        sourceName: String = "Fuente",
        similarity: Double = 0.95,
        isExactTitle: Boolean = false,
        isSingleResult: Boolean = false,
        exactUnverified: Boolean = false,
        matchedByDescription: Boolean = false,
        destinationSheetBroken: Boolean = false,
        chapterCount: Int = 10,
        latestChapter: Double? = null,
        chaptersBehind: Int? = null,
        isWinner: Boolean = false,
    ) = SelectionCandidate(
        sourceName = sourceName,
        title = title,
        similarity = similarity,
        isExactTitle = isExactTitle,
        isSingleResult = isSingleResult,
        exactUnverified = exactUnverified,
        matchedByDescription = matchedByDescription,
        destinationSheetBroken = destinationSheetBroken,
        chapterCount = chapterCount,
        latestChapter = latestChapter,
        chaptersBehind = chaptersBehind,
        isWinner = isWinner,
    )

    private fun entry(
        originalTitle: String = "La Espada de la Retribución",
        candidates: List<SelectionCandidate>,
        byDescription: Boolean = false,
    ) = SelectionEntry(
        originalTitle = originalTitle,
        originSource = "Kumanga",
        originalChapterCount = 91,
        byDescription = byDescription,
        candidates = candidates,
    )

    @Test
    fun `the winner is marked and every judged candidate is listed with its marks`() {
        val report = SelectionReport.render(
            entries = listOf(
                entry(
                    candidates = listOf(
                        candidate(
                            title = "La Espada del Anormal",
                            sourceName = "Comic Fury",
                            chapterCount = 455,
                            isWinner = true,
                        ),
                        candidate(
                            title = "Espada De La Retribucion",
                            sourceName = "Manga Crab",
                            similarity = 0.98,
                            chapterCount = 88,
                            chaptersBehind = 3,
                        ),
                    ),
                ),
            ),
            prioritizeByChapters = true,
            deepSearchMode = false,
        )

        report shouldContain "★ ELEGIDO La Espada del Anormal · Comic Fury"
        report shouldContain
            "Espada De La Retribucion · Manga Crab · similitud 0.98 · título parcial · 88 capítulos · va 3 caps atrás"
        report shouldContain "gana el candidato con más capítulos"
    }

    @Test
    fun `a single result is marked as such and its similarity is the real one`() {
        val report = SelectionReport.render(
            entries = listOf(
                entry(
                    candidates = listOf(
                        candidate(
                            title = "Sálvat - El Demonio de Arena",
                            sourceName = "GlobalComix",
                            similarity = 0.43,
                            isSingleResult = true,
                            chapterCount = 12,
                            isWinner = true,
                        ),
                    ),
                ),
            ),
            prioritizeByChapters = false,
            deepSearchMode = false,
        )

        report shouldContain "· resultado único ·"
        report shouldContain "similitud 0.43"
        report shouldContain "su similitud es la comparación real de su título"
        report shouldContain "un título exacto le gana a uno parcial"
    }

    @Test
    fun `a title without eligible candidates says so instead of inventing a table`() {
        val report = SelectionReport.render(
            entries = listOf(entry(candidates = emptyList())),
            prioritizeByChapters = false,
            deepSearchMode = false,
        )

        report shouldContain "Sin candidatos elegibles"
    }

    @Test
    fun `description picks and broken sheets carry their marks`() {
        val report = SelectionReport.render(
            entries = listOf(
                entry(
                    byDescription = true,
                    candidates = listOf(
                        candidate(
                            title = "El otro título",
                            matchedByDescription = true,
                            destinationSheetBroken = true,
                            isWinner = true,
                        ),
                    ),
                ),
            ),
            prioritizeByChapters = false,
            deepSearchMode = false,
        )

        report shouldContain "búsqueda por descripción"
        report shouldContain "por descripción"
        report shouldContain "la ficha no carga"
    }

    @Test
    fun `an exact title reads exact and keeps its whole-number latest chapter tidy`() {
        val report = SelectionReport.render(
            entries = listOf(
                entry(
                    candidates = listOf(
                        candidate(
                            title = "Reino Eterno",
                            similarity = 1.0,
                            isExactTitle = true,
                            chapterCount = 92,
                            latestChapter = 92.0,
                            isWinner = true,
                        ),
                    ),
                ),
            ),
            prioritizeByChapters = false,
            deepSearchMode = false,
        )

        report shouldContain "título exacto"
        report shouldContain "(último 92)"
        report.lines().count { it.contains("★ ELEGIDO") } shouldBe 1
    }
}
