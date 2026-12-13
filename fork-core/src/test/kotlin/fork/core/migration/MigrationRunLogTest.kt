package fork.core.migration

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * Behavior tests of the bulk-migration run log (fork.77, the commission of
 * 2026-12-12: with the resolved-but-unapplied state invisible, stopping
 * silently discarded work and nobody could audit a 100-title run).
 */
class MigrationRunLogTest {

    private fun entry(
        title: String,
        outcome: MigrationRunLogEntry.Outcome,
        chaptersBefore: Int = 100,
        chaptersAfter: Int = 130,
        similarity: Double? = 1.0,
    ) = MigrationRunLogEntry(
        mangaId = title.hashCode().toLong(),
        title = title,
        originSource = "Vieja fuente",
        destinationSource = "Nueva fuente",
        destinationTitle = title,
        chaptersBefore = chaptersBefore,
        chaptersAfter = chaptersAfter,
        similarity = similarity,
        outcome = outcome,
    )

    @Test
    fun `the run summary counts every outcome separately`() {
        val entries = listOf(
            entry("A", MigrationRunLogEntry.Outcome.APPLIED),
            entry("B", MigrationRunLogEntry.Outcome.APPLIED),
            entry("C", MigrationRunLogEntry.Outcome.DISCARDED),
            entry("D", MigrationRunLogEntry.Outcome.SHEET_ERROR),
            entry("E", MigrationRunLogEntry.Outcome.ERROR),
            entry("F", MigrationRunLogEntry.Outcome.PENDING),
        )
        MigrationRunLogSummary.applied(entries) shouldBe 2
        MigrationRunLogSummary.discarded(entries) shouldBe 1
        MigrationRunLogSummary.sheetErrors(entries) shouldBe 1
        MigrationRunLogSummary.errors(entries) shouldBe 1
        MigrationRunLogSummary.pending(entries) shouldBe 1
    }

    @Test
    fun `the mangaId key lets the run update rows without title collisions`() {
        // Two library rows can share a title across sources; the stable key is the id.
        val a = entry("Obra", MigrationRunLogEntry.Outcome.PENDING).copy(mangaId = 1L)
        val b = entry("Obra", MigrationRunLogEntry.Outcome.PENDING).copy(mangaId = 2L)
        val updated = listOf(
            a.copy(outcome = MigrationRunLogEntry.Outcome.APPLIED),
            b,
        )
        MigrationRunLogSummary.applied(updated) shouldBe 1
        MigrationRunLogSummary.pending(updated) shouldBe 1
    }

    @Test
    fun `the entry carries the evidence the owner asked to see before confirming`() {
        val e = MigrationRunLogEntry(
            mangaId = 7L,
            title = "Obra del caso",
            originSource = "Fuente A",
            destinationSource = "Fuente B",
            destinationTitle = "Obra del caso",
            chaptersBefore = 100,
            chaptersAfter = 114,
            similarity = 0.91,
            outcome = MigrationRunLogEntry.Outcome.APPLIED,
        )
        // The device case deconstructed: origin, destination, chapters before/after
        // (+14 was the exact trap the owner hit), and the match percent — a row of
        // this shape is what the pre-confirmation list shows.
        e.chaptersAfter - e.chaptersBefore shouldBe 14
        e.similarity shouldBe 0.91
        (e.similarity != null && e.similarity >= 0.9) shouldBe true
    }

    @Test
    fun `an entry with no destination records nothing chosen`() {
        val e = MigrationRunLogEntry(
            mangaId = 9L,
            title = "Sin espejo",
            originSource = "Fuente A",
            destinationSource = null,
            destinationTitle = null,
            chaptersBefore = 40,
            chaptersAfter = 0,
            similarity = null,
            outcome = MigrationRunLogEntry.Outcome.DISCARDED,
        )
        e.destinationSource shouldBe null
        MigrationRunLogSummary.applied(listOf(e)) shouldBe 0
    }

    @Test
    fun `empty runs roll up to zero everywhere`() {
        MigrationRunLogSummary.applied(emptyList()) shouldBe 0
        MigrationRunLogSummary.discarded(emptyList()) shouldBe 0
        MigrationRunLogSummary.sheetErrors(emptyList()) shouldBe 0
        MigrationRunLogSummary.pending(emptyList()) shouldBe 0
    }
}
