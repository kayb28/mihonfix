package eu.kanade.tachiyomi.data.track

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkerParameters
import dev.zacsweers.metro.Inject
import eu.kanade.domain.track.interactor.SyncChapterProgressWithTrack
import eu.kanade.domain.track.model.toDbTrack
import eu.kanade.domain.track.model.toDomainTrack
import eu.kanade.tachiyomi.util.system.workManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import logcat.LogPriority
import mihon.app.di.AppGraph
import mihon.core.metro.metroGraph
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.library.interactor.GetLibraryManga
import tachiyomi.domain.track.interactor.GetTracks
import tachiyomi.domain.track.interactor.UpsertTrack

/**
 * Refresco de trackers de TODA la biblioteca por lotes, con pacing y backoff
 * anti-ráfaga (A3 del traspaso tramo 1).
 *
 * Portado de Yokai (`LibraryUpdateJob.kt` — `updateTrackings` :317/335 y el tercer
 * tipo de job `Target.TRACKING` :631-638, commit
 * `843a59b20e4edd26c545dc48989a00162ac65937`, licencia Apache-2.0). Adaptación al
 * fork (orden B.2-A3, regla (i)): JOB NUEVO del fork en vez de añadir un Target a
 * `LibraryUpdateWorker` (upstream intacto); el pipeline por item (getTracks →
 * refresh → upsert → sync de progreso) es el del interactor `RefreshTracks`
 * acotado a UN tracker por llamada, para poder pacear POR TRACKER (regla (ii): el
 * riesgo declarado del menú §3 son las ráfagas contra MAL/AniList/Kitsu —
 * la planificación vive en `TrackersRefreshPlanPolicy`, pura y testeada).
 */
class TrackersRefreshWorker(private val context: Context, workerParams: WorkerParameters) :
    CoroutineWorker(context, workerParams) {

    private val graph: AppGraph = context.metroGraph()

    @Inject lateinit var trackerManager: TrackerManager

    @Inject lateinit var getLibraryManga: GetLibraryManga

    @Inject lateinit var getTracks: GetTracks

    @Inject lateinit var upsertTrack: UpsertTrack

    @Inject lateinit var syncChapterProgressWithTrack: SyncChapterProgressWithTrack

    private val notifier = TrackersRefreshNotifier(context)

    private val policy = TrackersRefreshPlanPolicy()

    override suspend fun doWork(): Result {
        graph.inject(this)

        val loggedTrackers = trackerManager.trackers.filter { it.isLoggedIn }
        if (loggedTrackers.isEmpty()) {
            notifier.cancel()
            return Result.success()
        }

        // Items: cada (tracker logueado, manga de biblioteca con track registrado), sin duplicar.
        val loggedIds = loggedTrackers.map { it.id }.toHashSet()
        val seen = HashSet<Pair<Long, Long>>()
        val items = ArrayList<TrackerRefreshItem>()
        for (manga in getLibraryManga.await()) {
            if (isStopped) {
                notifier.cancel()
                return Result.success()
            }
            for (track in getTracks.await(manga.id)) {
                if (track.trackerId in loggedIds && seen.add(track.trackerId to manga.id)) {
                    items += TrackerRefreshItem(trackerId = track.trackerId, mangaId = manga.id)
                }
            }
        }

        val plan = policy.plan(items)
        val total = plan.batches.sumOf { it.items.size }
        var done = 0
        var ok = 0
        var failed = 0
        var skipped = 0
        val consecutiveFailures = HashMap<Long, Int>()
        notifier.showProgress(0, total)

        for (batch in plan.batches) {
            for (item in batch.items) {
                if (isStopped) {
                    notifier.cancel()
                    return Result.success()
                }
                val failures = consecutiveFailures[batch.trackerId] ?: 0
                if (policy.isExhausted(failures)) {
                    skipped++
                } else {
                    try {
                        refreshOne(item.mangaId, batch.trackerId)
                        ok++
                        consecutiveFailures[batch.trackerId] = 0
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        val f = failures + 1
                        consecutiveFailures[batch.trackerId] = f
                        failed++
                        logcat(LogPriority.WARN) {
                            "TrackersRefresh: tracker ${batch.trackerId} fallo $f: ${e.message}"
                        }
                        if (!policy.isExhausted(f)) {
                            delay(policy.backoffMs(f))
                        }
                    }
                }
                done++
                notifier.showProgress(done, total)
            }
            if (batch.pauseAfterMs > 0 && !isStopped) {
                delay(batch.pauseAfterMs)
            }
        }

        notifier.showResult(ok = ok, failed = failed, skipped = skipped)
        return Result.success()
    }

    /**
     * Refresca SOLO el track del manga en el tracker dado: el pipeline de
     * `RefreshTracks.await` acotado a un tracker (el interactor de upstream no
     * permite acotar y aquí el pacing es por tracker; upstream intacto).
     */
    private suspend fun refreshOne(mangaId: Long, trackerId: Long) {
        val tracker = trackerManager.get(trackerId) ?: return
        val track = getTracks.await(mangaId).firstOrNull { it.trackerId == trackerId } ?: return
        val updated = tracker.refresh(track.toDbTrack()).toDomainTrack() ?: return
        upsertTrack.await(updated)
        syncChapterProgressWithTrack.await(mangaId, updated, tracker)
    }

    private fun loggedTrackerIds(logged: List<Tracker>) = logged.map { it.id }.toHashSet()

    companion object {
        private const val WORK_NAME = "trackers-refresh-manual"

        /** Encola el refresco manual (único, KEEP: un toque no apila trabajos). */
        fun schedule(context: Context) {
            val request = OneTimeWorkRequestBuilder<TrackersRefreshWorker>()
                .addTag(WORK_NAME)
                .build()
            context.workManager.enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.KEEP, request)
        }
    }
}
