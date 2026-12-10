package eu.kanade.tachiyomi.data.library

import eu.kanade.tachiyomi.source.model.SManga
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.TriState
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.manga.model.Manga
import tachiyomi.source.local.LocalSource

/**
 * Behavior tests for T-D (PROMPT 12): «Actualizar biblioteca según filtros». Red state:
 * they run against the baseline where there is no filtered update at all and fail on
 * BEHAVIOR, one group per requirement.
 *
 * Pure JVM tests of the decision layer (LibraryUpdateScope): which titles match the
 * library filters, with the exact same TriState semantics the library screen uses
 * (tachiyomi.domain.manga.model.applyFilter) — and crucially, WITHOUT depending on
 * categories (many titles have none).
 */
class LibraryUpdateScopeTest {

    private fun entry(
        id: Long,
        isDownloaded: Boolean = false,
        unreadCount: Long = 0L,
        hasStarted: Boolean = false,
        hasBookmarks: Boolean = false,
        isCompleted: Boolean = false,
    ) = LibraryUpdateScope.Entry(
        id = id,
        isDownloaded = isDownloaded,
        unreadCount = unreadCount,
        hasStarted = hasStarted,
        hasBookmarks = hasBookmarks,
        isCompleted = isCompleted,
    )

    private fun scope(
        library: List<LibraryUpdateScope.Entry>,
        filters: LibraryUpdateFilters = LibraryUpdateFilters(),
        errorMangaIds: Set<Long> = emptySet(),
    ): List<Long> = LibraryUpdateScope.ids(library, filters, errorMangaIds)

    // ---------------------------------------------------- filtrado

    @Test
    fun `td_1 no filters means the whole library (favorites)`() {
        val library = listOf(entry(1), entry(2), entry(3))
        scope(library) shouldContainExactly listOf(1L, 2L, 3L)
    }

    @Test
    fun `td_1 unread filter picks only titles with unread chapters`() {
        val library = listOf(entry(1, unreadCount = 10), entry(2, unreadCount = 0), entry(3, unreadCount = 4))
        val result = scope(library, filters = LibraryUpdateFilters(unread = TriState.ENABLED_IS))
        result shouldContainExactly listOf(1L, 3L)
    }

    @Test
    fun `td_1 completed filter picks only completed titles`() {
        val library = listOf(entry(1, isCompleted = true), entry(2, isCompleted = false))
        val result = scope(library, filters = LibraryUpdateFilters(completed = TriState.ENABLED_IS))
        result shouldContainExactly listOf(1L)
    }

    @Test
    fun `td_1 started filter picks only started titles`() {
        val library = listOf(entry(1, hasStarted = true), entry(2, hasStarted = false))
        val result = scope(library, filters = LibraryUpdateFilters(started = TriState.ENABLED_IS))
        result shouldContainExactly listOf(1L)
    }

    @Test
    fun `td_1 bookmarked filter picks only titles with bookmarks`() {
        val library = listOf(entry(1, hasBookmarks = true), entry(2, hasBookmarks = false))
        val result = scope(library, filters = LibraryUpdateFilters(bookmarked = TriState.ENABLED_IS))
        result shouldContainExactly listOf(1L)
    }

    @Test
    fun `td_1 downloaded filter uses the download fact (local or downloads over 0)`() {
        val library = listOf(entry(1, isDownloaded = true), entry(2, isDownloaded = false))
        val result = scope(
            library,
            filters = LibraryUpdateFilters(downloaded = TriState.ENABLED_IS),
        )
        result shouldContainExactly listOf(1L)
    }

    @Test
    fun `td_1 not-filters exclude matching titles (TriState ENABLED_NOT)`() {
        val library = listOf(entry(1, unreadCount = 10), entry(2, unreadCount = 0))
        val result = scope(library, filters = LibraryUpdateFilters(unread = TriState.ENABLED_NOT))
        // «not unread» = al día: solo el 2
        result shouldContainExactly listOf(2L)
    }

    @Test
    fun `td_1 combined filters intersect`() {
        val library = listOf(
            entry(1, unreadCount = 10, isCompleted = true),
            entry(2, unreadCount = 10, isCompleted = false),
            entry(3, unreadCount = 0, isCompleted = true),
        )
        val result = scope(
            library,
            filters = LibraryUpdateFilters(unread = TriState.ENABLED_IS, completed = TriState.ENABLED_IS),
        )
        result shouldContainExactly listOf(1L)
    }

    @Test
    fun `td_2 the scope never looks at categories`() {
        // El alcance solo consume datos del título: las categorías ni siquiera existen
        // en Entry — títulos sin categoría se actualizan igual.
        val library = listOf(entry(1), entry(2, unreadCount = 3), entry(3, unreadCount = 1))
        val result = scope(library, filters = LibraryUpdateFilters(unread = TriState.ENABLED_IS))
        // El alcance no mira categorías: los que cumplen el filtro entran igual
        // (entry(1) no tiene capítulos sin leer y queda fuera, como en la pantalla).
        result shouldContainExactly listOf(2L, 3L)
    }

    @Test
    fun `td_3 a filter that matches nothing yields an empty scope`() {
        val library = listOf(entry(1, unreadCount = 0), entry(2, unreadCount = 0))
        val result = scope(library, filters = LibraryUpdateFilters(unread = TriState.ENABLED_IS))
        result shouldHaveSize 0
    }

    @Test
    fun `td_1 the update-error filter picks titles recorded in the error store`() {
        val library = listOf(entry(1), entry(2))
        val result = scope(
            library,
            filters = LibraryUpdateFilters(updateError = TriState.ENABLED_IS),
            errorMangaIds = setOf(2L),
        )
        result shouldContainExactly listOf(2L)
    }

    // ---------------------------------------------------- auto scope (camino 2)

    private fun libraryManga(
        id: Long,
        source: Long = 1L,
        status: Long = SManga.ONGOING.toLong(),
        totalChapters: Long = 0L,
        readCount: Long = 0L,
        bookmarkCount: Long = 0L,
    ) = LibraryManga(
        manga = Manga.create().copy(id = id, source = source, status = status, title = "Title $id"),
        categories = emptyList(),
        totalChapters = totalChapters,
        readCount = readCount,
        bookmarkCount = bookmarkCount,
        latestUpload = null,
        chapterFetchedAt = null,
        lastRead = null,
    )

    private val labels = LibraryFilterLabels(
        downloaded = "Downloaded",
        unread = "Unread",
        started = "Started",
        bookmarked = "Bookmarked",
        completed = "Completed",
        updateError = "Update error",
    )

    @Test
    fun `auto_1 no active filter means no scope (the pass stays a full pass)`() {
        val library = listOf(entry(1), entry(2), entry(3))
        LibraryUpdateScope.autoScope(library, LibraryUpdateFilters()) shouldBe null
    }

    @Test
    fun `auto_1 hasActiveFilter is false only when all six are DISABLED`() {
        LibraryUpdateFilters().hasActiveFilter shouldBe false
        LibraryUpdateFilters(unread = TriState.ENABLED_IS).hasActiveFilter shouldBe true
        LibraryUpdateFilters(completed = TriState.ENABLED_NOT).hasActiveFilter shouldBe true
    }

    @Test
    fun `auto_2 an active filter returns the matching ids (same semantics as the manual scope)`() {
        val library = listOf(entry(1, unreadCount = 10), entry(2, unreadCount = 0), entry(3, unreadCount = 4))
        val result = LibraryUpdateScope.autoScope(
            library,
            filters = LibraryUpdateFilters(unread = TriState.ENABLED_IS),
        )
        result shouldContainExactly listOf(1L, 3L)
    }

    @Test
    fun `auto_2 an active filter matching nothing returns an empty scope, not null`() {
        val library = listOf(entry(1, unreadCount = 0), entry(2, unreadCount = 0))
        val result = LibraryUpdateScope.autoScope(
            library,
            filters = LibraryUpdateFilters(unread = TriState.ENABLED_IS),
        )
        // shouldBe on the nullable receiver: asserts both non-null and empty
        // (infix shouldHaveSize is prohibited on a nullable receiver).
        result shouldBe emptyList<Long>()
    }

    @Test
    fun `auto_3 entries read the screen facts (local or downloads, completed, counts)`() {
        val library = listOf(
            libraryManga(id = 1, source = LocalSource.ID, totalChapters = 10, readCount = 3, bookmarkCount = 1),
            libraryManga(id = 2, totalChapters = 5, readCount = 5, status = SManga.COMPLETED.toLong()),
            libraryManga(id = 3, totalChapters = 0),
        )
        val entries = LibraryUpdateScope.entries(library, downloadCounts = mapOf(3L to 2))
        entries shouldContainExactly listOf(
            LibraryUpdateScope.Entry(
                id = 1,
                isDownloaded = true,
                unreadCount = 7,
                hasStarted = true,
                hasBookmarks = true,
                isCompleted = false,
            ),
            LibraryUpdateScope.Entry(
                id = 2,
                isDownloaded = false,
                unreadCount = 0,
                hasStarted = true,
                hasBookmarks = false,
                isCompleted = true,
            ),
            LibraryUpdateScope.Entry(
                id = 3,
                isDownloaded = true,
                unreadCount = 0,
                hasStarted = false,
                hasBookmarks = false,
                isCompleted = false,
            ),
        )
    }

    @Test
    fun `auto_4 active filter labels read plain for IS and Except for NOT, in screen order`() {
        val filters = LibraryUpdateFilters(
            downloaded = TriState.ENABLED_IS,
            unread = TriState.ENABLED_NOT,
            completed = TriState.ENABLED_IS,
        )
        val result = LibraryUpdateScope.activeFilterLabels(filters, labels) { "Except $it" }
        result shouldContainExactly listOf("Downloaded", "Except Unread", "Completed")
    }

    @Test
    fun `auto_4 no active filter yields no labels`() {
        val result = LibraryUpdateScope.activeFilterLabels(LibraryUpdateFilters(), labels) { "Except $it" }
        result shouldHaveSize 0
    }

    // ---------------------------------------------------- aviso de pase vacío (APARTE PR #98)

    // Serie roja: la detección no existe todavía — estos tests no compilan
    // hasta que LibraryUpdateScope gane emptyPassRestrictions.

    @Test
    fun `empty_1 completed filter plus skip-completed restriction empties the pass`() {
        val result = LibraryUpdateScope.emptyPassRestrictions(
            filters = LibraryUpdateFilters(completed = TriState.ENABLED_IS),
            restrictions = setOf(LibraryPreferences.MANGA_NON_COMPLETED),
        )
        result shouldContainExactly listOf(LibraryPreferences.MANGA_NON_COMPLETED)
    }

    @Test
    fun `empty_1 unread filter plus skip-unread restriction empties the pass`() {
        val result = LibraryUpdateScope.emptyPassRestrictions(
            filters = LibraryUpdateFilters(unread = TriState.ENABLED_IS),
            restrictions = setOf(LibraryPreferences.MANGA_HAS_UNREAD),
        )
        result shouldContainExactly listOf(LibraryPreferences.MANGA_HAS_UNREAD)
    }

    @Test
    fun `empty_1 both conflicting pairs report both restrictions`() {
        val result = LibraryUpdateScope.emptyPassRestrictions(
            filters = LibraryUpdateFilters(
                completed = TriState.ENABLED_IS,
                unread = TriState.ENABLED_IS,
            ),
            restrictions = setOf(
                LibraryPreferences.MANGA_NON_COMPLETED,
                LibraryPreferences.MANGA_HAS_UNREAD,
            ),
        )
        result shouldContainExactly listOf(
            LibraryPreferences.MANGA_HAS_UNREAD,
            LibraryPreferences.MANGA_NON_COMPLETED,
        )
    }

    @Test
    fun `empty_1 no active filter never warns even with all restrictions on`() {
        val result = LibraryUpdateScope.emptyPassRestrictions(
            filters = LibraryUpdateFilters(),
            restrictions = setOf(
                LibraryPreferences.MANGA_HAS_UNREAD,
                LibraryPreferences.MANGA_NON_COMPLETED,
                LibraryPreferences.MANGA_NON_READ,
                LibraryPreferences.MANGA_OUTSIDE_RELEASE_PERIOD,
            ),
        )
        result shouldHaveSize 0
    }

    @Test
    fun `empty_1 completed NOT plus skip-completed does not empty`() {
        val result = LibraryUpdateScope.emptyPassRestrictions(
            filters = LibraryUpdateFilters(completed = TriState.ENABLED_NOT),
            restrictions = setOf(LibraryPreferences.MANGA_NON_COMPLETED),
        )
        result shouldHaveSize 0
    }

    @Test
    fun `empty_1 unread NOT plus skip-unread does not empty`() {
        val result = LibraryUpdateScope.emptyPassRestrictions(
            filters = LibraryUpdateFilters(unread = TriState.ENABLED_NOT),
            restrictions = setOf(LibraryPreferences.MANGA_HAS_UNREAD),
        )
        result shouldHaveSize 0
    }

    @Test
    fun `empty_1 started NOT plus skip-unstarted does not empty`() {
        // El worker solo salta un no-empezado cuando YA tiene capítulos
        // (totalChapters > 0): un título sin capítulos aún pasa la restricción,
        // así que el par no vacía el pase por construcción.
        val result = LibraryUpdateScope.emptyPassRestrictions(
            filters = LibraryUpdateFilters(started = TriState.ENABLED_NOT),
            restrictions = setOf(LibraryPreferences.MANGA_NON_READ),
        )
        result shouldHaveSize 0
    }

    @Test
    fun `empty_1 outside-release-period never empties by construction`() {
        // Depende del nextUpdate de cada título: ningún filtro lo selecciona.
        val result = LibraryUpdateScope.emptyPassRestrictions(
            filters = LibraryUpdateFilters(completed = TriState.ENABLED_IS),
            restrictions = setOf(LibraryPreferences.MANGA_OUTSIDE_RELEASE_PERIOD),
        )
        result shouldHaveSize 0
    }

    @Test
    fun `empty_1 completed filter without the restriction does not empty`() {
        val result = LibraryUpdateScope.emptyPassRestrictions(
            filters = LibraryUpdateFilters(completed = TriState.ENABLED_IS),
            restrictions = emptySet(),
        )
        result shouldHaveSize 0
    }

    @Test
    fun `empty_1 other filters never empty by construction`() {
        val result = LibraryUpdateScope.emptyPassRestrictions(
            filters = LibraryUpdateFilters(
                downloaded = TriState.ENABLED_IS,
                bookmarked = TriState.ENABLED_IS,
                updateError = TriState.ENABLED_IS,
            ),
            restrictions = setOf(
                LibraryPreferences.MANGA_HAS_UNREAD,
                LibraryPreferences.MANGA_NON_COMPLETED,
                LibraryPreferences.MANGA_NON_READ,
                LibraryPreferences.MANGA_OUTSIDE_RELEASE_PERIOD,
            ),
        )
        result shouldHaveSize 0
    }
}
