package mihon.domain.migration.usecases

import dev.zacsweers.metro.Inject
import eu.kanade.domain.manga.interactor.UpdateManga
import eu.kanade.domain.manga.model.hasCustomCover
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.cache.CoverCache
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.library.UpdateErrorStore
import eu.kanade.tachiyomi.data.track.EnhancedTracker
import eu.kanade.tachiyomi.data.track.TrackerManager
import fork.core.migration.MigrationGuardPolicy
import fork.core.migration.MigrationGuardPolicy.ChapterReadFacts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import logcat.LogPriority
import mihon.core.metro.AppCoroutineScope
import mihon.domain.migration.models.MigrationFlag
import mihon.domain.source.interactor.UpdateMangaFromRemote
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.category.interactor.SetMangaCategories
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.chapter.interactor.UpdateChapter
import tachiyomi.domain.chapter.model.ChapterUpdate
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaUpdate
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.track.interactor.GetTracks
import tachiyomi.domain.track.interactor.UpsertTrack
import tachiyomi.domain.track.model.Track
import kotlin.time.Clock

@Inject
class MigrateMangaUseCase(
    @AppCoroutineScope private val scope: CoroutineScope,
    private val sourcePreferences: SourcePreferences,
    private val trackerManager: TrackerManager,
    private val sourceManager: SourceManager,
    private val downloadManager: DownloadManager,
    private val updateManga: UpdateManga,
    private val getChaptersByMangaId: GetChaptersByMangaId,
    private val updateChapter: UpdateChapter,
    private val getCategories: GetCategories,
    private val setMangaCategories: SetMangaCategories,
    private val getTracks: GetTracks,
    private val upsertTrack: UpsertTrack,
    private val coverCache: CoverCache,
    private val updateMangaFromRemote: UpdateMangaFromRemote,
    private val updateErrorStore: UpdateErrorStore,
) {
    private val enhancedServices by lazy { trackerManager.trackers.filterIsInstance<EnhancedTracker>() }

    suspend operator fun invoke(current: Manga, target: Manga, replace: Boolean) {
        // A missing target source used to `return` silently: callers marked the migration as
        // done while nothing was copied (the manga kept its old source, chapters/tracks never
        // moved). Every caller (bulk migration list, single "migrate now", link repairer) now
        // reports failures, so a source that is not installed fails loudly instead.
        val targetSource = sourceManager.get(target.source)
            ?: throw IllegalStateException(
                "Cannot migrate '${target.title}' (${target.id}): source ${target.source} is not installed",
            )
        val currentSource = sourceManager.get(current.source)
        val flags = sourcePreferences.migrationFlags.get()

        try {
            updateMangaFromRemote(target, fetchChapters = true).getOrThrow()

            // P0-2 (T-10.1): the target must actually have chapters BEFORE anything
            // destructive happens — with `replace = true` the old manga leaves the library
            // and an empty target would strand the user's read state.
            MigrationGuardPolicy.requireTargetChapters(
                currentTitle = current.title,
                currentId = current.id,
                targetId = target.id,
                targetSource = target.source,
                chapterCount = getChaptersByMangaId.await(target.id).size,
            )

            // A-1 (PAQUETE-MIGRACION-A): plan everything WITHOUT persisting. Chapters,
            // categories and tracks used to be written before the unmigrated-track
            // abort, so an aborted migration still left the target half-updated and
            // some tracks re-pointed. Now every write happens in one final stretch,
            // after the abort check below.
            // Plan chapters read, bookmark and dateFetch
            val chapterUpdates = if (MigrationFlag.CHAPTER in flags) {
                val prevMangaChapters = getChaptersByMangaId.await(current.id)
                val mangaChapters = getChaptersByMangaId.await(target.id)

                // P0-5 (T-10.5) + AUD20-#2: the EXACT set of recognized numbers read
                // on the source. The old rule carried a single maximum and marked
                // every target chapter <= max as read — chapters never opened came
                // out of the migration marked read. Only recognized numbers among
                // READ chapters enter the set, so an unrecognized read chapter
                // (chapterNumber <= 0) cannot taint the range either.
                // T-15.5: the policy lives in fork-core and reads the seam's
                // ChapterReadFacts, so the Chapter list is flattened here (one map).
                // AUD20-#2: the chapter reads above now propagate failures (they used
                // to come back as emptyList), so a failed read aborts the migration
                // here instead of planning an empty read state and replacing anyway.
                val readChapterNumbers = MigrationGuardPolicy.readChapterNumbers(
                    prevMangaChapters.map { ChapterReadFacts(it.read, it.isRecognizedNumber, it.chapterNumber) },
                )

                mangaChapters
                    .filter { it.isRecognizedNumber }
                    .map { mangaChapter ->
                        val prevChapter = prevMangaChapters
                            .find { it.isRecognizedNumber && it.chapterNumber == mangaChapter.chapterNumber }

                        ChapterUpdate(mangaChapter.id) {
                            if (prevChapter != null) {
                                dateFetch = prevChapter.dateFetch
                                bookmark = prevChapter.bookmark
                                // AUD20-#2: the in-chapter reading position travels
                                // too — it used to stay behind on the old source's
                                // chapter row and the target restarted at page 0.
                                lastPageRead = prevChapter.lastPageRead
                            }

                            if (mangaChapter.chapterNumber in readChapterNumbers) {
                                read = true
                            }
                        }
                    }
            } else {
                emptyList()
            }

            // Plan categories
            val categoryIds = if (MigrationFlag.CATEGORY in flags) {
                getCategories.await(current.id).map { it.id }
            } else {
                null
            }

            // Update track
            // P0-4 (T-10.4): a null from migrateTrack is not a silent drop — the ORIGINAL
            // track survives untouched and one warning line records it.
            // R6 (D-B, auditoría pre-merge PR #23): explicit map (no mapNotNull); tracks
            // migrate BEFORE the destructive updateManga, and the outcomes decide whether
            // replace is effective at all.
            val trackOutcomes = getTracks.await(current.id)
                .map { track ->
                    val updatedTrack = track.copy(mangaId = target.id)

                    val service = enhancedServices
                        .firstOrNull { it.isTrackFrom(updatedTrack, current, currentSource) }

                    // T-X2: do NOT collapse the two null cases into one elvis. Without a
                    // service the plain re-point (copy with the new mangaId) migrates as
                    // before; WITH a service, migrateTrack returning null means the
                    // tracker does not accept the target source — the ORIGINAL track
                    // survives intact (KeptUnmigrated) and R6 aborts the replace.
                    val migrated = service?.migrateTrack(updatedTrack, target, targetSource)
                    MigrationGuardPolicy.trackMigrationPlan(
                        track = track,
                        migrated = migrated,
                        hasEnhancedTracker = service != null,
                        rePointed = updatedTrack,
                    )
                }
            trackOutcomes
                .filterIsInstance<MigrationGuardPolicy.TrackOutcome.KeptUnmigrated<Track>>()
                .forEach { outcome ->
                    logcat(LogPriority.WARN) {
                        "Track ${outcome.track.id} (${outcome.track.title}) could not be migrated " +
                            "to '${target.title}' (${target.id}) — kept on the original manga"
                    }
                }

            // R6 (D-B): replace is only effective when EVERY track migrated. One failed
            // track aborts BEFORE the destructive step: the row is not replaced, the
            // original source stays, and the thrown motivo makes the caller mark the
            // migration for review (bulk list / link repairer surface the message).
            val replaceEfectivo = MigrationGuardPolicy.effectiveReplace(replace, trackOutcomes)
            if (replace && !replaceEfectivo) {
                val motivos = trackOutcomes
                    .filterIsInstance<MigrationGuardPolicy.TrackOutcome.KeptUnmigrated<Track>>()
                    .joinToString("; ") { "'${it.track.title}' (track ${it.track.id})" }
                throw IllegalStateException(
                    "Migration of '${current.title}' (${current.id}) to '${target.title}' " +
                        "(${target.id}) left unmigrated track(s): $motivos — row NOT replaced, " +
                        "marked for review",
                )
            }

            val currentMangaUpdate = MangaUpdate(current.id) {
                favoriteAt = null
            }
                .takeIf { replace }
            val targetMangaUpdate = MangaUpdate(target.id) {
                // P0-3 (T-10.2): with `replace = false` the target's own date survives —
                // falling through to now() re-dated the entry and reordered the library.
                favoriteAt = MigrationGuardPolicy.resolveFavoriteAt(
                    replace = replace,
                    currentFavoriteAt = current.favoriteAt,
                    targetFavoriteAt = target.favoriteAt,
                    now = Clock.System.now(),
                )
                chapterFlags = current.chapterFlags
                viewerFlags = current.viewerFlags
                if (MigrationFlag.NOTES in flags) notes = current.notes
            }

            // A-1: the single final write stretch. Everything above was planning;
            // if the abort check threw, none of this ran and the library and the
            // downloads are exactly as they were.
            if (chapterUpdates.isNotEmpty()) {
                updateChapter.awaitAll(chapterUpdates)
            }
            if (categoryIds != null) {
                setMangaCategories.await(target.id, categoryIds)
            }
            trackOutcomes
                .filterIsInstance<MigrationGuardPolicy.TrackOutcome.Upsert<Track>>()
                .forEach { outcome -> upsertTrack.await(outcome.track) }
            updateManga.awaitAll(listOfNotNull(currentMangaUpdate, targetMangaUpdate))

            // Update custom cover (recheck if custom cover exists), after the final
            // update is confirmed.
            if (MigrationFlag.CUSTOM_COVER in flags && current.hasCustomCover()) {
                // P0-1 (T-10.3): a missing/corrupt cover file (FileNotFoundException from
                // inputStream()) must not fail the whole migration — the cover is cosmetic.
                runCatching {
                    coverCache.getCustomCoverFile(current.id).inputStream().use {
                        coverCache.setCustomCoverToCache(target, it)
                    }
                }.onFailure { e ->
                    logcat(LogPriority.WARN, e) {
                        "Could not carry the custom cover of '${current.title}' (${current.id}) over to the target"
                    }
                }
            }

            // A-1: downloads are deleted ONLY when the replace was effective (every
            // track migrated) and AFTER the final update is confirmed. In copy mode
            // the original stays in the library, so its downloads stay too.
            if (MigrationFlag.REMOVE_DOWNLOAD in flags && replaceEfectivo && currentSource != null) {
                // Not awaited, so a slow storage delete doesn't hold up the migration.
                // P0-1 (T-10.3): this runs fire-and-forget on AppScope — an uncaught
                // IOException would hit the scope's handler, so it is contained here.
                scope.launch {
                    runCatching { downloadManager.deleteManga(current, currentSource) }
                        .onFailure { e ->
                            logcat(LogPriority.WARN, e) {
                                "Could not delete downloads of '${current.title}' (${current.id}) after migration"
                            }
                        }
                }
            }

            // Con reemplazo, el manga viejo sale de la biblioteca: su error de enlace roto
            // (si lo tenía) ya no tiene a quién describir — sin esto, el reparador de enlaces
            // seguía listando títulos que el usuario ya había migrado por fuera de la pantalla.
            if (replaceEfectivo) {
                updateErrorStore.removeErrorsForManga(current.id)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // Fail loudly: swallowing errors here made callers (the link repairer, the bulk
            // migration list) mark failed migrations as successful — data silently not copied.
            logcat(LogPriority.ERROR, e) { "Failed to migrate manga ${current.title} (${current.id})" }
            throw e
        }
    }
}
