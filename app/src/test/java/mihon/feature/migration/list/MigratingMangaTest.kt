package mihon.feature.migration.list

import mihon.feature.migration.list.models.MigratingManga
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * M1: an exact-title match decided with vacuous evidence (author AND genres absent on
 * both sides) must stay on the list for review instead of joining the bulk run.
 */
class MigratingMangaTest {

    private fun success(
        isExactTitle: Boolean,
        exactUnverified: Boolean,
    ): MigratingManga.SearchResult.Success =
        MigratingManga.SearchResult.Success(
            manga = tachiyomi.domain.manga.model.Manga.create(),
            chapterCount = 1,
            latestChapter = null,
            source = "test",
            similarity = if (isExactTitle) 1.0 else 0.7,
            isExactTitle = isExactTitle,
            exactUnverified = exactUnverified,
        )

    @Test
    fun `verified exact title is preselected`() {
        assertTrue(success(isExactTitle = true, exactUnverified = false).isPreselected)
    }

    @Test
    fun `unverified exact title is NOT preselected`() {
        assertFalse(success(isExactTitle = true, exactUnverified = true).isPreselected)
    }

    @Test
    fun `fuzzy title is not preselected`() {
        assertFalse(success(isExactTitle = false, exactUnverified = false).isPreselected)
    }

    @Test
    fun `fuzzy title joins the bulk run only with the opt-in`() {
        val fuzzy = success(isExactTitle = false, exactUnverified = false)
        assertFalse(fuzzy.isBulkEligible(includeNonExact = false))
        assertTrue(fuzzy.isBulkEligible(includeNonExact = true))
    }

    @Test
    fun `a description match never joins the bulk run, even with the opt-in`() {
        val byDescription = MigratingManga.SearchResult.Success(
            manga = tachiyomi.domain.manga.model.Manga.create(),
            chapterCount = 1,
            latestChapter = null,
            source = "test",
            similarity = 0.9,
            isExactTitle = false,
            matchedByDescription = true,
        )
        assertFalse(byDescription.isPreselected)
        assertFalse(byDescription.canJoinBulkByOptIn)
        assertFalse(byDescription.isBulkEligible(includeNonExact = true))
        assertFalse(byDescription.isBulkEligible(includeNonExact = false))
    }

    @Test
    fun `a hand-picked description rescue from the migration search is never preselected nor bulk`() {
        // The P6 description rescue: the user clicked a rescued row in the migration
        // search, so the pick arrives with the manual signature (similarity == null) —
        // but marked matchedByDescription. The strict owner rule beats the manual-pick
        // convention: the row shows it marked and only a per-row Migrate/Copy moves it.
        val rescued = MigratingManga.SearchResult.Success(
            manga = tachiyomi.domain.manga.model.Manga.create(),
            chapterCount = 1,
            latestChapter = null,
            source = "test",
            similarity = null,
            isExactTitle = false,
            matchedByDescription = true,
        )
        assertFalse(rescued.isPreselected)
        assertFalse(rescued.canJoinBulkByOptIn)
        assertFalse(rescued.isBulkEligible(includeNonExact = false))
        assertFalse(rescued.isBulkEligible(includeNonExact = true))
    }

    @Test
    fun `a plain manual pick keeps the preselected-for-bulk convention`() {
        // Unmarked hand picks (no description involved) still preselect, as they always
        // did: the owner chose the candidate by hand and it rides the bulk run.
        val manual = MigratingManga.SearchResult.Success(
            manga = tachiyomi.domain.manga.model.Manga.create(),
            chapterCount = 1,
            latestChapter = null,
            source = "test",
            similarity = null,
            isExactTitle = false,
        )
        assertTrue(manual.isPreselected)
        assertTrue(manual.isBulkEligible(includeNonExact = false))
    }

    @Test
    fun `a title match from a description search is a normal bulk candidate`() {
        // The engine only marks matchedByDescription when the description decided the
        // pick; a title-strong pick from that search keeps the normal bulk rules.
        val titlePick = MigratingManga.SearchResult.Success(
            manga = tachiyomi.domain.manga.model.Manga.create(),
            chapterCount = 1,
            latestChapter = null,
            source = "test",
            similarity = 0.95,
            isExactTitle = false,
            matchedByDescription = false,
        )
        assertTrue(titlePick.canJoinBulkByOptIn)
        assertTrue(titlePick.isBulkEligible(includeNonExact = true))
    }

    @Test
    fun `a broken destination sheet never auto-migrates, whatever the match level`() {
        // fork.77, commission correction 4 (2026-12-12): «una coincidencia catalogada
        // 90-100% puede tener la ficha rota; hoy eso se descubre después de migrar».
        // The failed getMangaUpdate marks the row; the match stays for manual review
        // — an exact pick (top), a 90% fuzzy (middle) and a manual pick (bottom) are
        // all barred from the unattended run.
        val exactBroken = MigratingManga.SearchResult.Success(
            manga = tachiyomi.domain.manga.model.Manga.create(),
            chapterCount = 1,
            latestChapter = null,
            source = "test",
            similarity = 1.0,
            isExactTitle = true,
            destinationSheetBroken = true,
        )
        assertFalse(exactBroken.isPreselected)
        assertFalse(exactBroken.canJoinBulkByOptIn)
        assertFalse(exactBroken.isBulkEligible(includeNonExact = false))
        assertFalse(exactBroken.isBulkEligible(includeNonExact = true))

        val fuzzyBroken = MigratingManga.SearchResult.Success(
            manga = tachiyomi.domain.manga.model.Manga.create(),
            chapterCount = 1,
            latestChapter = null,
            source = "test",
            similarity = 0.95,
            destinationSheetBroken = true,
        )
        assertFalse(fuzzyBroken.isPreselected)
        assertFalse(fuzzyBroken.canJoinBulkByOptIn)
        assertFalse(fuzzyBroken.isBulkEligible(includeNonExact = true))

        val manualBroken = MigratingManga.SearchResult.Success(
            manga = tachiyomi.domain.manga.model.Manga.create(),
            chapterCount = 1,
            latestChapter = null,
            source = "test",
            similarity = null,
            destinationSheetBroken = true,
        )
        // A hand pick keeps the bulk convention only when its destination loads: the
        // sheet failing is not a choice the user could have verified.
        assertFalse(manualBroken.isPreselected)
        assertFalse(manualBroken.isBulkEligible(includeNonExact = false))
    }

    @Test
    fun `a healthy destination keeps the usual bulk rules`() {
        // The mark is false whenever getMangaUpdate answered: the strict rules that
        // existed before fork.77 apply unchanged (control case).
        val exactHealthy = MigratingManga.SearchResult.Success(
            manga = tachiyomi.domain.manga.model.Manga.create(),
            chapterCount = 1,
            latestChapter = null,
            source = "test",
            similarity = 1.0,
            isExactTitle = true,
            destinationSheetBroken = false,
        )
        assertTrue(exactHealthy.isPreselected)
        assertTrue(exactHealthy.isBulkEligible(includeNonExact = false))
    }
}
