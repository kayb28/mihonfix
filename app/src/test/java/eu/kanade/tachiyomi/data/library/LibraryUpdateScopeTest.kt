package eu.kanade.tachiyomi.data.library

import eu.kanade.tachiyomi.source.model.SManga
import fork.core.library.LibraryUpdateScope.Entry
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.TriState
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.source.local.LocalSource

/**
 * Adapter tests of the T-15.5 LibraryUpdateScope migration: the DECISIONS are tested
 * in :fork-core (fork.core.library.LibraryUpdateScopeTest, assertions verbatim); what
 * remains here is the seam with upstream — the entries() flattening that reads domain
 * models (LibraryManga/SManga/isLocal) and the upstream-TriState → FilterTriState
 * mapping the app-side facade applies field by field.
 */
class LibraryUpdateScopeTest {

    // ---------------------------------------------------- entries() (adapter)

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

    @Test
    fun `auto_3 entries read the screen facts (local or downloads, completed, counts)`() {
        val library = listOf(
            libraryManga(id = 1, source = LocalSource.ID, totalChapters = 10, readCount = 3, bookmarkCount = 1),
            libraryManga(id = 2, totalChapters = 5, readCount = 5, status = SManga.COMPLETED.toLong()),
            libraryManga(id = 3, totalChapters = 0),
        )
        val entries = LibraryUpdateScope.entries(library, downloadCounts = mapOf(3L to 2))
        entries shouldContainExactly listOf(
            Entry(
                id = 1,
                isDownloaded = true,
                unreadCount = 7,
                hasStarted = true,
                hasBookmarks = true,
                isCompleted = false,
            ),
            Entry(
                id = 2,
                isDownloaded = false,
                unreadCount = 0,
                hasStarted = true,
                hasBookmarks = false,
                isCompleted = true,
            ),
            Entry(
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

    // ---------------------------------------------------- seam: TriState mapping

    @Test
    fun `seam hasActiveFilter maps the upstream TriState states field by field`() {
        LibraryUpdateFilters().hasActiveFilter shouldBe false
        LibraryUpdateFilters(unread = TriState.ENABLED_IS).hasActiveFilter shouldBe true
        LibraryUpdateFilters(completed = TriState.ENABLED_NOT).hasActiveFilter shouldBe true
    }

    @Test
    fun `seam the facade decides with the mapped filters (same semantics as the screen)`() {
        val library = listOf(
            Entry(
                1,
                isDownloaded = false,
                unreadCount = 10,
                hasStarted = false,
                hasBookmarks = false,
                isCompleted = false,
            ),
            Entry(
                2,
                isDownloaded = false,
                unreadCount = 0,
                hasStarted = false,
                hasBookmarks = false,
                isCompleted = false,
            ),
        )
        val result = LibraryUpdateScope.ids(
            library,
            LibraryUpdateFilters(unread = TriState.ENABLED_IS),
        )
        result shouldContainExactly listOf(1L)

        val negated = LibraryUpdateScope.ids(
            library,
            LibraryUpdateFilters(unread = TriState.ENABLED_NOT),
        )
        negated shouldContainExactly listOf(2L)
    }
}
