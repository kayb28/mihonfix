package eu.kanade.tachiyomi.data.library

import eu.kanade.tachiyomi.source.model.SManga
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.TriState
import tachiyomi.domain.library.model.LibraryManga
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
 *
 * The category section (cat_) covers the post-#95 fix: the automatic pass intersects
 * the view-filter scope with the include/exclude category rules; the manual scope
 * still ignores categories.
 */
class LibraryUpdateScopeTest {

    private fun entry(
        id: Long,
        isDownloaded: Boolean = false,
        unreadCount: Long = 0L,
        hasStarted: Boolean = false,
        hasBookmarks: Boolean = false,
        isCompleted: Boolean = false,
        categories: List<Long> = emptyList(),
    ) = LibraryUpdateScope.Entry(
        id = id,
        isDownloaded = isDownloaded,
        unreadCount = unreadCount,
        hasStarted = hasStarted,
        hasBookmarks = hasBookmarks,
        isCompleted = isCompleted,
        categories = categories,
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
        // El alcance manual solo consume datos del título: aunque Entry ya lleve las
        // categorías (las necesita el scope automático), ids() no las mira — títulos
        // sin categoría se actualizan igual.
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
        categories: List<Long> = emptyList(),
    ) = LibraryManga(
        manga = Manga.create().copy(id = id, source = source, status = status, title = "Title $id"),
        categories = categories,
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

    // ---------------------------------------------------- category rule (auto scope)

    // RED state: the automatic pass (camino 2) intersects the view-filter scope with
    // the include/exclude category rules — the same rule the global pass without a
    // filter applies in its else branch. These tests fail until the rule exists and
    // autoScope applies it; the manual scope keeps ignoring categories (cat_2).

    private fun autoScopeWithCategories(
        library: List<LibraryUpdateScope.Entry>,
        filters: LibraryUpdateFilters,
        includedCategories: Collection<Long> = emptyList(),
        excludedCategories: Collection<Long> = emptyList(),
        errorMangaIds: Set<Long> = emptySet(),
    ): List<Long>? = LibraryUpdateScope.autoScope(
        library,
        filters,
        errorMangaIds,
        includedCategories,
        excludedCategories,
    )

    @Test
    fun `cat_1 auto scope with an excluded category drops those titles`() {
        val library = listOf(
            entry(1, unreadCount = 10, categories = listOf(10L)),
            entry(2, unreadCount = 10, categories = listOf(20L)),
            entry(3, unreadCount = 10, categories = listOf(10L, 20L)),
        )
        val result = autoScopeWithCategories(
            library,
            filters = LibraryUpdateFilters(unread = TriState.ENABLED_IS),
            excludedCategories = listOf(20L),
        )
        result shouldContainExactly listOf(1L)
    }

    @Test
    fun `cat_1 auto scope with included categories keeps only those categories`() {
        val library = listOf(
            entry(1, unreadCount = 10, categories = listOf(10L)),
            entry(2, unreadCount = 10, categories = listOf(20L)),
            entry(3, unreadCount = 10, categories = emptyList()),
        )
        val result = autoScopeWithCategories(
            library,
            filters = LibraryUpdateFilters(unread = TriState.ENABLED_IS),
            includedCategories = listOf(10L),
        )
        result shouldContainExactly listOf(1L)
    }

    @Test
    fun `cat_1 auto scope with empty included and excluded is unchanged`() {
        val library = listOf(
            entry(1, unreadCount = 10, categories = listOf(10L)),
            entry(2, unreadCount = 0, categories = listOf(20L)),
        )
        val result = autoScopeWithCategories(
            library,
            filters = LibraryUpdateFilters(unread = TriState.ENABLED_IS),
        )
        result shouldContainExactly listOf(1L)
    }

    @Test
    fun `cat_2 a title in an included AND excluded category stays out`() {
        val library = listOf(
            entry(1, unreadCount = 10, categories = listOf(10L, 20L)),
            entry(2, unreadCount = 10, categories = listOf(10L)),
        )
        val result = autoScopeWithCategories(
            library,
            filters = LibraryUpdateFilters(unread = TriState.ENABLED_IS),
            includedCategories = listOf(10L),
            excludedCategories = listOf(20L),
        )
        result shouldContainExactly listOf(2L)
    }

    @Test
    fun `cat_2 the manual scope still ignores categories`() {
        // El alcance manual es la elección explícita del usuario («Actualizar según
        // filtros»): las categorías no lo recortan aunque Entry ya las lleve.
        val library = listOf(
            entry(1, unreadCount = 10, categories = listOf(20L)),
            entry(2, unreadCount = 10, categories = listOf(10L)),
        )
        val result = scope(
            library,
            filters = LibraryUpdateFilters(unread = TriState.ENABLED_IS),
        )
        result shouldContainExactly listOf(1L, 2L)
    }

    @Test
    fun `cat_2 passesCategoryRule is the global-pass rule`() {
        LibraryUpdateScope.passesCategoryRule(listOf(10L), emptyList(), emptyList()) shouldBe true
        LibraryUpdateScope.passesCategoryRule(emptyList(), emptyList(), emptyList()) shouldBe true
        LibraryUpdateScope.passesCategoryRule(emptyList(), listOf(10L), emptyList()) shouldBe false
    }

    @Test
    fun `cat_2 passesCategoryRule excluded wins over included`() {
        LibraryUpdateScope.passesCategoryRule(listOf(10L, 20L), listOf(10L), listOf(20L)) shouldBe false
        LibraryUpdateScope.passesCategoryRule(listOf(10L), listOf(10L), listOf(20L)) shouldBe true
        LibraryUpdateScope.passesCategoryRule(listOf(20L), listOf(10L), listOf(20L)) shouldBe false
    }

    @Test
    fun `cat_3 entries carry the manga categories`() {
        val library = listOf(
            libraryManga(id = 1, categories = listOf(10L, 20L)),
            libraryManga(id = 2),
        )
        val entries = LibraryUpdateScope.entries(library, downloadCounts = emptyMap())
        entries.map { it.id to it.categories } shouldContainExactly listOf(
            1L to listOf(10L, 20L),
            2L to emptyList(),
        )
    }
}
