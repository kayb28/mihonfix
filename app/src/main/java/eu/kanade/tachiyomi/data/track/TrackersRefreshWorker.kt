package eu.kanade.tachiyomi.data.track

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkerParameters
import dev.zacsweers.metro.Inject
import eu.kanade.domain.track.interactor.SyncChapterProgressWithTrack
import eu.kanade.domain.track.model.toDbTrack
import eu.kanade.domain.track.model.toDomainTrack
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.util.system.workManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import logcat.LogPriority
import mihon.app.di.AppGraph
import mihon.core.metro.metroGraph
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.manga.interactor.GetLibraryManga
import tachiyomi.domain.track.interactor.GetTracks
import tachiyomi.domain.track.interactor.UpsertTrack
import tachiyomi.domain.track.model.Track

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
        try {
            return runRefresh()
        } catch (e: CancellationException) {
            // Sin este cancel, la notificación de progreso quedaba pegada para
            // siempre cuando el trabajo se cancelaba a mitad de pasada.
            notifier.cancel()
            throw e
        }
    }

    private suspend fun runRefresh(): Result {
        val loggedTrackers = trackerManager.trackers.filter { it.isLoggedIn }
        if (loggedTrackers.isEmpty()) {
            notifier.cancel()
            return Result.success()
        }

        // Items: cada (tracker logueado, manga de biblioteca con track registrado), sin duplicar.
        // Los tracks se recolectan UNA vez por manga y se reutilizan al refrescar
        // (antes refreshOne volvía a pedirlos: 2N consultas por pasada).
        val loggedIds = loggedTrackers.map { it.id }.toHashSet()
        val seen = HashSet<Pair<Long, Long>>()
        val items = ArrayList<TrackerRefreshItem>()
        val tracksByManga = HashMap<Long, List<Track>>()
        for (manga in getLibraryManga.await()) {
            if (isStopped) {
                notifier.cancel()
                return Result.success()
            }
            val kept = ArrayList<Track>()
            for (track in getTracks.await(manga.id)) {
                if (track.trackerId !in loggedIds) continue
                // TODAS las filas del manga quedan guardadas, también las duplicadas
                // del mismo tracker: refreshItem las refresca todas.
                kept += track
                if (seen.add(track.trackerId to manga.id)) {
                    items += TrackerRefreshItem(trackerId = track.trackerId, mangaId = manga.id)
                }
            }
            if (kept.isNotEmpty()) {
                tracksByManga[manga.id] = kept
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
                    when (val outcome = refreshItem(item, tracksByManga[item.mangaId].orEmpty())) {
                        RefreshOutcome.Refreshed -> {
                            ok++
                            consecutiveFailures[batch.trackerId] = 0
                        }
                        RefreshOutcome.Skipped -> skipped++
                        is RefreshOutcome.Failed -> {
                            failed++
                            val newFailures = registerFailure(batch.trackerId, failures, outcome.error)
                            if (!policy.isExhausted(newFailures)) {
                                val kind = policy.failureKind((outcome.error as? HttpException)?.code)
                                // Las APIs de tracker envuelven la respuesta: el
                                // Retry-After no llega hasta aquí (solo el código),
                                // así que un 429 usa el backoff con techo de la policy.
                                delay(policy.failureDelayMs(newFailures, kind, retryAfterMs = null))
                            }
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

    private fun registerFailure(trackerId: Long, failures: Int, error: Exception): Int {
        val kind = policy.failureKind((error as? HttpException)?.code)
        val newFailures = policy.registerFailure(failures, kind)
        logcat(LogPriority.WARN) {
            "TrackersRefresh: tracker $trackerId fallo ${failures + 1} ($kind): ${error.message}"
        }
        return newFailures
    }

    /**
     * Refresca TODAS las filas del manga en el tracker del item (incluidas las
     * duplicadas: antes solo se refrescaba la primera y el resto quedaba vieja
     * para siempre). El resultado es explícito: [RefreshOutcome.Skipped] ya no
     * cuenta como «ok» en silencio.
     */
    private suspend fun refreshItem(item: TrackerRefreshItem, tracks: List<Track>): RefreshOutcome {
        val tracker = trackerManager.get(item.trackerId) ?: return RefreshOutcome.Skipped
        val rows = tracks.filter { it.trackerId == item.trackerId }
        if (rows.isEmpty()) return RefreshOutcome.Skipped
        var refreshedAny = false
        for (row in rows) {
            when (val outcome = refreshRow(item.mangaId, tracker, row)) {
                RefreshOutcome.Refreshed -> refreshedAny = true
                is RefreshOutcome.Failed -> return outcome
                RefreshOutcome.Skipped -> Unit
            }
        }
        return if (refreshedAny) RefreshOutcome.Refreshed else RefreshOutcome.Skipped
    }

    private suspend fun refreshRow(mangaId: Long, tracker: Tracker, track: Track): RefreshOutcome {
        val updated = try {
            withTimeout(REFRESH_TIMEOUT_MS) {
                tracker.refresh(track.toDbTrack())
            }.toDomainTrack()
        } catch (e: TimeoutCancellationException) {
            return RefreshOutcome.Failed(e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return RefreshOutcome.Failed(e)
        } ?: return RefreshOutcome.Skipped

        // El refresco ya se aplicó en el servicio: un fallo al guardar o al
        // sincronizar progreso NO es un fallo del refresco (antes contaba como
        // tal y disparaba backoff contra un tracker sano).
        try {
            upsertTrack.await(updated)
            syncChapterProgressWithTrack.await(mangaId, updated, tracker)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) {
                "TrackersRefresh: post-refresco falló para el manga $mangaId; el refresco sí se aplicó"
            }
        }
        return RefreshOutcome.Refreshed
    }

    /** Resultado explícito de refrescar un item (antes: Unit y silencio = «ok»). */
    private sealed interface RefreshOutcome {
        data object Refreshed : RefreshOutcome
        data object Skipped : RefreshOutcome
        data class Failed(val error: Exception) : RefreshOutcome
    }

    companion object {
        private const val WORK_NAME = "trackers-refresh-manual"

        /** Tope por fila: un tracker colgado no bloquea el resto de la pasada. */
        private const val REFRESH_TIMEOUT_MS = 30_000L

        /** Encola el refresco manual (único, KEEP: un toque no apila trabajos). */
        fun schedule(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = OneTimeWorkRequestBuilder<TrackersRefreshWorker>()
                .setConstraints(constraints)
                .addTag(WORK_NAME)
                .build()
            context.workManager.enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.KEEP, request)
        }
    }
}
