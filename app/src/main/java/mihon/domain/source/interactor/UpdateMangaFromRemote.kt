package mihon.domain.source.interactor

import dev.zacsweers.metro.Inject
import eu.kanade.domain.chapter.interactor.SyncChaptersWithSource
import eu.kanade.domain.chapter.model.toSChapter
import eu.kanade.domain.manga.model.hasCustomCover
import eu.kanade.domain.manga.model.toSManga
import eu.kanade.tachiyomi.data.cache.CoverCache
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.library.UpdateErrorStore
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import logcat.LogPriority
import mihon.domain.source.models.RemoteMangaUpdate
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaRemoteUpdate
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.source.local.isLocal
import kotlin.time.Clock
import kotlin.time.Instant

@Inject
class UpdateMangaFromRemote(
    private val sourceManager: SourceManager,
    private val chapterRepository: ChapterRepository,
    private val mangaRepository: MangaRepository,
    private val syncChaptersWithSource: SyncChaptersWithSource,
    private val coverCache: CoverCache,
    private val libraryPreferences: LibraryPreferences,
    private val downloadManager: DownloadManager,
    private val updateErrorStore: UpdateErrorStore,
) {
    suspend operator fun invoke(
        manga: Manga,
        fetchDetails: Boolean = false,
        fetchChapters: Boolean = false,
        manualFetch: Boolean = false,
        fetchWindow: ClosedRange<Instant>? = null,
    ): Result<RemoteMangaUpdate> {
        val source = sourceManager.getOrStub(manga.source)
        return invoke(
            source = source,
            manga = manga,
            fetchDetails = fetchDetails,
            fetchChapters = fetchChapters,
            manualFetch = manualFetch,
            fetchWindow = fetchWindow,
        )
    }

    suspend operator fun invoke(
        source: Source,
        manga: Manga,
        fetchDetails: Boolean = false,
        fetchChapters: Boolean = false,
        manualFetch: Boolean = false,
        fetchWindow: ClosedRange<Instant>? = null,
    ): Result<RemoteMangaUpdate> = withContext(Dispatchers.IO) {
        try {
            val chapters = chapterRepository.getChapterByMangaId(manga.id)
                .sortedBy { it.sourceOrder }
            val update = source.getMangaUpdate(
                manga = manga.toSManga(),
                chapters = chapters.map(Chapter::toSChapter),
                fetchDetails = fetchDetails,
                fetchChapters = fetchChapters,
            )
            val applied = awaitUpdateFromSource(manga, update.manga, fetchDetails, manualFetch)
            val newChapters = syncChaptersWithSource.await(
                rawSourceChapters = update.chapters,
                manga = manga,
                source = source,
                manualFetch = manualFetch,
                fetchWindow = fetchWindow,
            )
            val updatedManga = mangaRepository.getMangaById(manga.id)
            // Auditoría E, alto 4 + medio 10: los errores guardados son de la
            // actualización de CAPÍTULOS. Solo se borran cuando esta llamada fue a
            // por capítulos de verdad (la pasada de biblioteca, o un refresco
            // manual como el reintento de la pantalla de errores) y la ficha remota
            // se aplicó — la pasada de metadatos (fetchDetails sin fetchChapters
            // ni manualFetch) ya no limpia errores que nunca reintentó, y un
            // updateRemote fallido tampoco los limpia.
            if (applied && (fetchChapters || manualFetch)) {
                updateErrorStore.removeErrorsForManga(manga.id)
            }

            Result.success(RemoteMangaUpdate(manga = updatedManga, newChapters = newChapters))
        } catch (e: CancellationException) {
            // Auditoría E, medio 10: la cancelación no es un fallo del título.
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e)
            Result.failure(e)
        }
    }

    private suspend fun awaitUpdateFromSource(
        localManga: Manga,
        remoteManga: SManga,
        fetchDetails: Boolean,
        manualFetch: Boolean,
    ): Boolean {
        val remoteTitle = try {
            remoteManga.title
        } catch (_: UninitializedPropertyAccessException) {
            ""
        }

        // if the manga isn't a favorite (or 'update titles' preference is enabled), set its title from source and update in db
        val title =
            if (remoteTitle.isNotEmpty() && (!localManga.favorite || libraryPreferences.updateMangaTitles.get())) {
                remoteTitle
            } else {
                null
            }

        // The cover follows CoverRefreshPolicy: a thumbnail URL that arrives without details
        // being requested and without a manual fetch is not applied (fix portadas A′).
        val cover = CoverRefreshPolicy.plan(
            localUrl = localManga.thumbnailUrl,
            remoteUrl = remoteManga.thumbnail_url,
            fetchDetails = fetchDetails,
            manualFetch = manualFetch,
            isLocal = localManga.isLocal(),
            hasCustomCover = localManga.hasCustomCover(coverCache),
        )
        if (cover.discarded) {
            // INFO: in release builds logcat starts at INFO (App.kt), so this reaches `adb logcat`.
            logcat(LogPriority.INFO) {
                "CoverRefreshPolicy: ${cover.change} thumbnail URL change not applied for manga " +
                    "${localManga.id} (\"${localManga.title}\", source ${localManga.source}, host " +
                    "${CoverRefreshPolicy.hostOf(remoteManga.thumbnail_url)}): metadata auto-update " +
                    "is off and this is not a manual fetch"
            }
        }
        val coverLastModified = if (cover.stampLastModified) Clock.System.now() else null
        val thumbnailUrl = if (cover.applyRemoteUrl) remoteManga.thumbnail_url?.takeIf { it.isNotEmpty() } else null

        val success = mangaRepository.updateRemote(
            MangaRemoteUpdate(
                id = localManga.id,
                title = title,
                coverLastModified = coverLastModified,
                author = remoteManga.author,
                artist = remoteManga.artist,
                description = remoteManga.description,
                genre = remoteManga.getGenres(),
                thumbnailUrl = thumbnailUrl,
                status = remoteManga.status.toLong(),
                updateStrategy = remoteManga.update_strategy,
                initialized = true,
                memo = remoteManga.memo,
            ),
        )
        // Auditoría E, medio 10: la portada cacheada solo se borra cuando la ficha
        // remota quedó aplicada — antes se borraba antes de saber si updateRemote
        // tendría éxito, y un fallo dejaba el título sin portada cacheada.
        if (success && cover.deleteCachedCover) {
            coverCache.deleteFromCache(localManga, cover.deleteCustomCover)
        }
        if (success && title != null) {
            downloadManager.renameManga(localManga, title)
        }
        return success
    }
}
