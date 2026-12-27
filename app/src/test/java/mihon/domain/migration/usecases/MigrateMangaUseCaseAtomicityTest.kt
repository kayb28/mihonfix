package mihon.domain.migration.usecases

import eu.kanade.domain.manga.interactor.UpdateManga
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.cache.CoverCache
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.library.UpdateErrorStore
import eu.kanade.tachiyomi.data.track.BaseTracker
import eu.kanade.tachiyomi.data.track.EnhancedTracker
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.source.Source
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import mihon.domain.migration.models.MigrationFlag
import mihon.domain.source.interactor.UpdateMangaFromRemote
import mihon.domain.source.models.RemoteMangaUpdate
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.Preference
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.category.interactor.SetMangaCategories
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.chapter.interactor.UpdateChapter
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.track.interactor.GetTracks
import tachiyomi.domain.track.interactor.UpsertTrack
import tachiyomi.domain.track.model.Track
import kotlin.time.Instant

/**
 * PAQUETE-MIGRACION-A / A-1: la migración planifica todo sin persistir y escribe en un
 * solo tramo final; las descargas solo se borran con reemplazo efectivo y tras confirmar
 * el update final.
 *
 * Contra el código anterior estos tests fallan por comportamiento:
 * - el aborto por track no migrado llegaba DESPUÉS de persistir capítulos, categorías y
 *   los tracks que sí migraron;
 * - en modo copia (replace = false) las descargas del original se borraban igual.
 */
class MigrateMangaUseCaseAtomicityTest {

    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val sourcePreferences = mockk<SourcePreferences>()
    private val trackerManager = mockk<TrackerManager>()
    private val sourceManager = mockk<SourceManager>()
    private val downloadManager = mockk<DownloadManager>(relaxed = true)
    private val updateManga = mockk<UpdateManga>(relaxed = true)
    private val getChaptersByMangaId = mockk<GetChaptersByMangaId>()
    private val updateChapter = mockk<UpdateChapter>(relaxed = true)
    private val getCategories = mockk<GetCategories>()
    private val setMangaCategories = mockk<SetMangaCategories>(relaxed = true)
    private val getTracks = mockk<GetTracks>()
    private val upsertTrack = mockk<UpsertTrack>(relaxed = true)
    private val coverCache = mockk<CoverCache>(relaxed = true)
    private val updateMangaFromRemote = mockk<UpdateMangaFromRemote>()
    private val updateErrorStore = mockk<UpdateErrorStore>(relaxed = true)

    private val current = Manga.create().copy(id = 1L, source = 10L, title = "Original")
    private val target = Manga.create().copy(id = 2L, source = 20L, title = "Destino")
    private val currentSource = mockk<Source>()
    private val targetSource = mockk<Source>()

    private fun useCase() = MigrateMangaUseCase(
        scope = scope,
        sourcePreferences = sourcePreferences,
        trackerManager = trackerManager,
        sourceManager = sourceManager,
        downloadManager = downloadManager,
        updateManga = updateManga,
        getChaptersByMangaId = getChaptersByMangaId,
        updateChapter = updateChapter,
        getCategories = getCategories,
        setMangaCategories = setMangaCategories,
        getTracks = getTracks,
        upsertTrack = upsertTrack,
        coverCache = coverCache,
        updateMangaFromRemote = updateMangaFromRemote,
        updateErrorStore = updateErrorStore,
    )

    private fun chapter(id: Long, mangaId: Long, number: Double, read: Boolean) = Chapter.create().copy(
        id = id,
        mangaId = mangaId,
        chapterNumber = number,
        read = read,
    )

    private fun track(id: Long) = Track(
        id = id,
        mangaId = current.id,
        trackerId = 1L,
        remoteId = id,
        libraryId = null,
        title = "Track $id",
        lastChapterRead = 0.0,
        totalChapters = 0L,
        status = 0L,
        score = 0.0,
        remoteUrl = "",
        startDate = null as Instant?,
        finishDate = null,
        private = false,
    )

    /** Todo listo para migrar; el enhanced tracker decide por track si migra o no. */
    private fun stubHappyPath(migratedTrackIds: Set<Long>) {
        val flags = mockk<Preference<Set<MigrationFlag>>>()
        every { flags.get() } returns setOf(
            MigrationFlag.CHAPTER,
            MigrationFlag.CATEGORY,
            MigrationFlag.REMOVE_DOWNLOAD,
        )
        every { sourcePreferences.migrationFlags } returns flags

        coEvery { sourceManager.get(current.source) } returns currentSource
        coEvery { sourceManager.get(target.source) } returns targetSource
        coEvery {
            updateMangaFromRemote(target, fetchChapters = true)
        } returns Result.success(mockk<RemoteMangaUpdate>())

        coEvery { getChaptersByMangaId.await(current.id) } returns
            listOf(chapter(11L, current.id, 1.0, read = true))
        coEvery { getChaptersByMangaId.await(target.id) } returns
            listOf(chapter(21L, target.id, 1.0, read = false))
        coEvery { getCategories.await(current.id) } returns
            listOf(Category(id = 5L, name = "Categoría", order = 0L, flags = 0L))
        coEvery { getTracks.await(current.id) } returns listOf(track(31L), track(32L))

        val enhanced = mockk<BaseTracker>(moreInterfaces = arrayOf(EnhancedTracker::class))
        every { trackerManager.trackers } returns listOf(enhanced)
        val service = enhanced as EnhancedTracker
        every { service.isTrackFrom(any(), current, currentSource) } returns true
        every { service.migrateTrack(any(), target, targetSource) } answers {
            val updated = firstArg<Track>()
            if (updated.id in migratedTrackIds) updated else null
        }
    }

    @Test
    fun `A-1 un track que no migra aborta sin persistir nada`() {
        stubHappyPath(migratedTrackIds = setOf(31L))

        assertThrows(IllegalStateException::class.java) {
            kotlinx.coroutines.runBlocking { useCase()(current, target, replace = true) }
        }

        // Ni capítulos, ni categorías, ni el track que sí migraba, ni el update final,
        // ni descargas: la biblioteca queda exactamente como estaba.
        coVerify(exactly = 0) { updateChapter.awaitAll(any()) }
        coVerify(exactly = 0) { setMangaCategories.await(any(), any()) }
        coVerify(exactly = 0) { upsertTrack.await(any()) }
        coVerify(exactly = 0) { updateManga.awaitAll(any()) }
        coVerify(exactly = 0) { downloadManager.deleteManga(any(), any()) }
        verify(exactly = 0) { updateErrorStore.removeErrorsForManga(any()) }
    }

    @Test
    fun `A-1 en modo copia no se borran las descargas del original`() = runTest {
        stubHappyPath(migratedTrackIds = setOf(31L, 32L))

        useCase()(current, target, replace = false)

        coVerify(exactly = 1) { updateManga.awaitAll(any()) }
        coVerify(exactly = 0) { downloadManager.deleteManga(any(), any()) }
    }

    @Test
    fun `A-1 con reemplazo efectivo las descargas se borran tras el update final`() = runTest {
        stubHappyPath(migratedTrackIds = setOf(31L, 32L))

        useCase()(current, target, replace = true)

        coVerify(exactly = 1) { updateChapter.awaitAll(any()) }
        coVerify(exactly = 1) { setMangaCategories.await(target.id, listOf(5L)) }
        coVerify(exactly = 2) { upsertTrack.await(any()) }
        coVerify(exactly = 1) { updateManga.awaitAll(any()) }
        coVerify(exactly = 1) { downloadManager.deleteManga(current, currentSource) }
        verify(exactly = 1) { updateErrorStore.removeErrorsForManga(current.id) }
    }
}
