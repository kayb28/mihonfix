package eu.kanade.tachiyomi.data.library

import android.content.Context
import android.content.pm.ServiceInfo
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.SystemClock
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkQuery
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dev.zacsweers.metro.Inject
import eu.kanade.domain.base.BasePreferences
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.data.source.SourceHealthStore
import eu.kanade.tachiyomi.data.source.SourceUpdateStat
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.UpdateStrategy
import eu.kanade.tachiyomi.util.storage.getUriCompat
import eu.kanade.tachiyomi.util.system.createFileInCacheDir
import eu.kanade.tachiyomi.util.system.isConnectedToWifi
import eu.kanade.tachiyomi.util.system.isOnline
import eu.kanade.tachiyomi.util.system.isRunning
import eu.kanade.tachiyomi.util.system.isUniqueWorkActive
import eu.kanade.tachiyomi.util.system.setForegroundSafely
import eu.kanade.tachiyomi.util.system.workManager
import fork.core.library.LibraryUpdateProgressPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import logcat.LogPriority
import mihon.app.di.AppGraph
import mihon.app.di.appGraph
import mihon.core.metro.metroGraph
import mihon.domain.chapter.interactor.FilterChaptersForDownload
import mihon.domain.source.interactor.UpdateMangaFromRemote
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.preference.TriState
import tachiyomi.core.common.preference.getAndSet
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.model.NoChaptersException
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.library.service.LibraryPreferences.Companion.DEVICE_CHARGING
import tachiyomi.domain.library.service.LibraryPreferences.Companion.DEVICE_NETWORK_NOT_METERED
import tachiyomi.domain.library.service.LibraryPreferences.Companion.DEVICE_ONLY_ON_WIFI
import tachiyomi.domain.library.service.LibraryPreferences.Companion.MANGA_HAS_UNREAD
import tachiyomi.domain.library.service.LibraryPreferences.Companion.MANGA_NON_COMPLETED
import tachiyomi.domain.library.service.LibraryPreferences.Companion.MANGA_NON_READ
import tachiyomi.domain.library.service.LibraryPreferences.Companion.MANGA_OUTSIDE_RELEASE_PERIOD
import tachiyomi.domain.manga.interactor.FetchInterval
import tachiyomi.domain.manga.interactor.GetLibraryManga
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.model.SourceNotInstalledException
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.i18n.MR
import java.io.BufferedWriter
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.concurrent.atomics.incrementAndFetch
import kotlin.time.Clock
import kotlin.time.Instant

@OptIn(ExperimentalAtomicApi::class)
class LibraryUpdateWorker(private val context: Context, workerParams: WorkerParameters) :
    CoroutineWorker(context, workerParams) {

    private val graph: AppGraph = context.metroGraph()

    @Inject private lateinit var sourceManager: SourceManager

    @Inject private lateinit var libraryPreferences: LibraryPreferences

    @Inject private lateinit var basePreferences: BasePreferences

    @Inject private lateinit var downloadManager: DownloadManager

    @Inject private lateinit var getLibraryManga: GetLibraryManga

    @Inject private lateinit var getManga: GetManga

    @Inject private lateinit var fetchInterval: FetchInterval

    @Inject private lateinit var filterChaptersForDownload: FilterChaptersForDownload

    @Inject private lateinit var updateMangaFromRemote: UpdateMangaFromRemote

    @Inject private lateinit var notifier: LibraryUpdateNotifier

    @Inject private lateinit var updateErrorStore: UpdateErrorStore

    @Inject private lateinit var sourceHealthStore: SourceHealthStore

    private var mangaToUpdate: List<LibraryManga> = mutableListOf()

    /**
     * P4 (ORDEN COMPLEMENTARIA §1, Prioridad 4 «Actualizar según filtros» — checklist §2
     * V10: «contador 'X de Y' COMPLETO hasta el último ítem»): the two passes' own
     * counters and the calm pass's queue size — WORKER FIELDS so
     * [withUpdateNotification] composes the VISIBLE phase in ONE place
     * ([LibraryUpdateProgressPolicy.calmPhaseCount]). The old single shared counter
     * froze the label at the main pass's «Y de Y» while the calm pass still worked.
     */
    private val mainProgressCount = AtomicInt(0)
    private val calmProgressCount = AtomicInt(0)
    private var calmQueueSize = 0

    /** True when this update targets the whole library; stats are only recorded for full passes. */
    private var isFullPass = true

    /**
     * Auditoría E, alto 3: ids que las restricciones de actualización automática
     * excluyeron de ESTA pasada en [addMangaToQueue]. No se intentaron, así que la
     * pasada completa no debe borrar su error guardado: se conserva vía retainErrors
     * igual que los no intentados por presupuesto de la calma.
     */
    private var restrictionSkippedIds: Set<Long> = emptySet()

    /**
     * Auditoría 20, alto 10b: ids que la regla de categorías (incluir/excluir)
     * dejó fuera de ESTA pasada global en [addMangaToQueue]. Tampoco se
     * intentaron, así que la pasada completa no debe borrar su error guardado:
     * se conservan vía retainErrors igual que los excluidos por restricciones.
     */
    private var categoryRuleSkippedIds: Set<Long> = emptySet()

    /**
     * Camino 2: the active library filters the automatic pass is respecting, as
     * a display string («Descargados, Con capítulos sin leer», …) — null for any
     * other pass. Set by [computeAutoScope]; read by [withUpdateNotification]
     * for the progress notification.
     */
    private var autoScopeLabel: String? = null

    /**
     * Auditoría E, bajo 21: la ventana de fetch se calcula UNA vez, en
     * [addMangaToQueue] (la necesita para la restricción de periodo), y
     * [updateChapterList] reutiliza esa misma en vez de recalcularla — dos
     * cálculos a ambos lados de la medianoche podían discrepar.
     */
    private var queuedFetchWindow: ClosedRange<Instant>? = null

    override suspend fun doWork(): Result {
        graph.inject(this)

        val isAutoWork = tags.contains(WORK_NAME_AUTO)
        if (isAutoWork) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
                val restrictions = libraryPreferences.autoUpdateDeviceRestrictions.get()
                if ((DEVICE_ONLY_ON_WIFI in restrictions) && !context.isConnectedToWifi()) {
                    return Result.retry()
                }
            }

            // Find a running manual worker. If exists, try again later
            if (context.workManager.isRunning(WORK_NAME_MANUAL)) {
                return Result.retry()
            }
        }

        if (!isAutoWork) {
            // Auditoría 20, alto 10a: la simetría que faltaba — la automática ya
            // esperaba si corría una manual, pero la manual no miraba a la
            // automática y ambas podían correr a la vez, pisándose el
            // notificador de progreso (mismo id) y el almacén de errores.
            // Ahora la manual también espera y reintenta.
            if (context.workManager.isRunning(WORK_NAME_AUTO)) {
                return Result.retry()
            }

            // Auditoría 20, alto 10c: la manual se encola SIN constraints de
            // red (la automática sí los lleva en setupTask), así que sin
            // conexión corría igual: cada fetch fallaba y el cierre registraba
            // errores y salud negativa de fuentes que nunca se alcanzaron.
            // Sin red, la manual espera (retry) en vez de correr en vacío y
            // dejar daño registrado.
            if (!context.isOnline()) {
                return Result.retry()
            }
        }

        // Auditoría E, alto 1: la pasada de metadatos comparte con esta el
        // notificador de progreso (mismo id) y el almacén de errores — si está
        // corriendo, esta espera en vez de pisarla. Antes cada worker solo se
        // miraba a sí mismo y las dos pasadas podían correr a la vez.
        if (context.workManager.isRunning(MetadataUpdateWorker.TAG)) {
            return Result.retry()
        }

        setForegroundSafely()

        val categoryId = inputData.getLong(KEY_CATEGORY, -1L)
        val sourceId = inputData.getLong(KEY_SOURCE_ID, -1L)
        // T-X7: the explicit scope either travels inside Data (small batch) or in a
        // cacheDir file whose PATH travels in Data (oversized batch). A missing or
        // unreadable scope file runs the pass EMPTY and logs clearly — it must never
        // degrade into a full-library pass.
        val scopeFilePath = inputData.getString(KEY_MANGA_IDS_FILE)
        val mangaIds = inputData.getLongArray(KEY_MANGA_IDS)?.toList() ?: scopeFilePath?.let { path ->
            val file = File(path)
            val ids = file.takeIf { it.exists() }
                ?.useLines { lines -> lines.mapNotNull(String::toLongOrNull).toList() }
                ?: emptyList<Long>().also {
                    logcat(LogPriority.ERROR) {
                        "T-X7: scope file missing or unreadable ($path) — the filtered pass runs EMPTY, not the whole library"
                    }
                }
            file.delete()
            ids
        }
        // T-D (PROMPT 12): a filtered pass is a partial pass — not a full library one.
        isFullPass = mangaIds == null && categoryId == -1L && sourceId == -1L
        // Camino 2: only the periodic automatic pass recomputes its scope from the
        // saved library filters — the manual global pass keeps today's full pass.
        addMangaToQueue(categoryId, sourceId, mangaIds, applyAutoFilters = isFullPass && isAutoWork)

        // Auditoría E, medio 14: el timestamp de «última actualización» se escribe
        // DESPUÉS de construir la cola — antes iba antes de addMangaToQueue, que
        // queda fuera del try, y un fallo ahí mataba el worker con el timestamp ya
        // actualizado (la biblioteca figuraba actualizada sin haberse intentado).
        libraryPreferences.lastUpdatedTimestamp.set(Clock.System.now().toEpochMilliseconds())

        return withContext(Dispatchers.IO) {
            try {
                updateChapterList()
                Result.success()
            } catch (e: Exception) {
                if (e is CancellationException) {
                    // Auditoría E, medio 14: una pasada cancelada no es un éxito;
                    // devolver success() la disfrazaba de completada.
                    logcat(LogPriority.WARN, e) { "Library update cancelled" }
                    Result.failure()
                } else {
                    logcat(LogPriority.ERROR, e)
                    Result.failure()
                }
            } finally {
                notifier.cancelProgressNotification()
            }
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        return ForegroundInfo(
            Notifications.ID_LIBRARY_PROGRESS,
            // P4: built from the last shown progress — the bare builder is born without
            // the counter, and reposting it as the service's notification wiped the
            // «X de Y» the user was reading.
            notifier.buildForegroundProgressNotification(),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            },
        )
    }

    /**
     * Adds list of manga to be updated.
     *
     * @param categoryId the ID of the category to update, or -1 if no category specified.
     * @param mangaIds explicit scope from the «Actualizar biblioteca según filtros» action
     * (T-D, PROMPT 12): exactly these titles, no category or filter recomputation here.
     * @param applyAutoFilters camino 2: the periodic automatic pass recomputes its scope
     * from the saved library view filters instead of taking the whole library.
     */
    private suspend fun addMangaToQueue(
        categoryId: Long,
        sourceId: Long,
        mangaIds: List<Long>? = null,
        applyAutoFilters: Boolean = false,
    ) {
        val libraryManga = getLibraryManga.await()

        // Camino 2: the automatic pass recomputes its scope from the SAVED library
        // view filters (the same six the manual «Actualizar según filtros» action
        // uses). No active filter -> null -> the full pass, bit for bit as today.
        // A filtered automatic pass is a PARTIAL pass: isFullPass drops so its
        // error store never wipes the errors of titles outside the scope and no
        // full-pass source stats are recorded for it.
        val autoScopeIds = if (applyAutoFilters) computeAutoScope(libraryManga) else null
        if (autoScopeIds != null) {
            isFullPass = false
        }

        // T-X7: membership against a Set — the List version was O(n·m).
        val mangaIdSet = mangaIds?.toHashSet() ?: autoScopeIds?.toHashSet()
        // P4 (ORDEN COMPLEMENTARIA §1, Prioridad 4 — checklist §2 V10): the auto-update
        // restrictions follow the pass. The explicit filter scope («Actualizar según
        // filtros», T-D) is the USER'S OWN pick — it runs WITHOUT them, so every screen
        // filter is functional (the default set has ALL FOUR ON:
        // NON_COMPLETED empties «Completados», HAS_UNREAD empties «No leídos», NON_READ
        // drops not-started, OUTSIDE_RELEASE_PERIOD drops out-of-window retries) and
        // the «X de Y» count covers the WHOLE picked scope. The global (auto + manual),
        // category and source passes keep them BIT FOR BIT (ManualScopeRestrictions).
        // Camino 2: the automatic filter scope is NOT the user's explicit pick — it is
        // recomputed from saved UI state — so the restrictions still apply ON TOP of
        // it; only the manual «Actualizar según filtros» pick runs without them
        // (applies() takes the explicit scope only).
        val applyRestrictions = ManualScopeRestrictions.applies(hasExplicitScope = mangaIds != null)
        val listToUpdate = if (mangaIdSet != null) {
            // T-D: the scope was computed in the UI against the active library filters.
            libraryManga.filter { it.id in mangaIdSet }
        } else if (sourceId != -1L) {
            libraryManga.filter { it.manga.source == sourceId }
        } else if (categoryId != -1L) {
            libraryManga.filter { categoryId in it.categories }
        } else {
            val includedCategories = libraryPreferences.updateCategories.get().map { it.toLong() }
            val excludedCategories = libraryPreferences.updateCategoriesExclude.get().map { it.toLong() }

            // Same rule as the automatic filter scope (LibraryUpdateScope.autoScope):
            // one function, so the two call sites cannot diverge.
            // Auditoría 20, alto 10b: los que la regla deja fuera quedan
            // registrados — la pasada cuenta como completa pero nunca los
            // intenta, y al cierre sus errores guardados se conservan.
            val (keptByCategoryRule, droppedByCategoryRule) = libraryManga.partition {
                LibraryUpdateScope.passesCategoryRule(it.categories, includedCategories, excludedCategories)
            }
            categoryRuleSkippedIds = droppedByCategoryRule.mapTo(HashSet()) { it.id }
            keptByCategoryRule
        }

        val restrictions = libraryPreferences.autoUpdateMangaRestrictions.get()
        val skippedUpdates = mutableListOf<Pair<Manga, String?>>()
        val timeZone = TimeZone.currentSystemDefault()
        val window = fetchInterval.getWindow(
            Clock.System.now().toLocalDateTime(timeZone).date,
            timeZone,
        )
        queuedFetchWindow = window
        val fetchWindowUpperBound = window.endInclusive

        mangaToUpdate = listToUpdate
            .filter {
                // P4: the user's own explicit scope runs COMPLETE — the auto-update
                // restrictions do not re-cut what the user already picked by filter.
                if (!applyRestrictions) {
                    true
                } else {
                    when {
                        it.manga.updateStrategy == UpdateStrategy.ONLY_FETCH_ONCE && it.totalChapters > 0L -> {
                            skippedUpdates.add(
                                it.manga to context.stringResource(MR.strings.skipped_reason_not_always_update),
                            )
                            false
                        }

                        MANGA_NON_COMPLETED in restrictions && it.manga.status.toInt() == SManga.COMPLETED -> {
                            skippedUpdates.add(it.manga to context.stringResource(MR.strings.skipped_reason_completed))
                            false
                        }

                        MANGA_HAS_UNREAD in restrictions && it.unreadCount != 0L -> {
                            skippedUpdates.add(
                                it.manga to context.stringResource(MR.strings.skipped_reason_not_caught_up),
                            )
                            false
                        }

                        MANGA_NON_READ in restrictions && it.totalChapters > 0L && !it.hasStarted -> {
                            skippedUpdates.add(
                                it.manga to context.stringResource(MR.strings.skipped_reason_not_started),
                            )
                            false
                        }

                        MANGA_OUTSIDE_RELEASE_PERIOD in restrictions &&
                            it.manga.nextUpdate.let { next -> next != null && next > fetchWindowUpperBound } -> {
                            skippedUpdates.add(
                                it.manga to context.stringResource(MR.strings.skipped_reason_not_in_release_period),
                            )
                            false
                        }

                        else -> true
                    }
                }
            }
            .sortedBy { it.manga.title }

        notifier.showQueueSizeWarningNotificationIfNeeded(mangaToUpdate)

        restrictionSkippedIds = skippedUpdates.mapTo(HashSet()) { it.first.id }

        if (skippedUpdates.isNotEmpty()) {
            // TODO: surface skipped reasons to user?
            logcat {
                skippedUpdates
                    .groupBy { it.second }
                    .map { (reason, entries) -> "$reason: [${entries.map { it.first.title }.sorted().joinToString()}]" }
                    .joinToString()
            }
        }
    }

    /**
     * Camino 2: the automatic pass's scope from the SAVED library view filters
     * (the same six the manual «Actualizar según filtros» action reads, plus the
     * «solo descargados» rule that forces the downloaded filter to «is» on the
     * screen). Returns `null` when no filter is active — the pass stays a full
     * pass — otherwise the matching ids (possibly empty), INTERSECTED with the
     * include/exclude category rules (the same rules the global pass applies),
     * and records the active filter names in [autoScopeLabel] for the progress
     * notification.
     */
    private suspend fun computeAutoScope(libraryManga: List<LibraryManga>): List<Long>? {
        val downloaded = if (basePreferences.downloadedOnly.get()) {
            TriState.ENABLED_IS
        } else {
            libraryPreferences.filterDownloaded.get()
        }
        val filters = LibraryUpdateFilters(
            downloaded = downloaded,
            unread = libraryPreferences.filterUnread.get(),
            started = libraryPreferences.filterStarted.get(),
            bookmarked = libraryPreferences.filterBookmarked.get(),
            completed = libraryPreferences.filterCompleted.get(),
            updateError = libraryPreferences.filterUpdateError.get(),
        )
        if (!filters.hasActiveFilter) return null
        val downloadCounts = downloadManager.getDownloadCounts(libraryManga.map { it.manga })
        val errorMangaIds = updateErrorStore.getErrors().mapTo(HashSet()) { it.mangaId }
        val ids = LibraryUpdateScope.autoScope(
            LibraryUpdateScope.entries(libraryManga, downloadCounts),
            filters,
            errorMangaIds,
            includedCategories = libraryPreferences.updateCategories.get().map { it.toLong() },
            excludedCategories = libraryPreferences.updateCategoriesExclude.get().map { it.toLong() },
        ) ?: return null
        autoScopeLabel = LibraryUpdateScope.activeFilterLabels(
            filters,
            LibraryFilterLabels(
                downloaded = context.stringResource(MR.strings.label_downloaded),
                unread = context.stringResource(MR.strings.action_filter_unread),
                started = context.stringResource(MR.strings.label_started),
                bookmarked = context.stringResource(MR.strings.action_filter_bookmarked),
                completed = context.stringResource(MR.strings.completed),
                updateError = context.stringResource(MR.strings.action_filter_update_error),
            ),
            except = { context.stringResource(MR.strings.auto_update_filter_except, it) },
        ).joinToString(", ")
        logcat(LogPriority.INFO) {
            "Auto update respects the library filters ($autoScopeLabel): " +
                "${ids.size} of ${libraryManga.size} titles in scope"
        }
        return ids
    }

    /**
     * Method that updates manga in [mangaToUpdate]. It's called in a background thread, so it's safe
     * to do heavy operations or network calls here.
     * For each manga it calls [updateManga] and updates the notification showing the current
     * progress.
     *
     * @return an observable delivering the progress of each update.
     */
    private suspend fun updateChapterList() {
        val semaphore = Semaphore(5)
        val currentlyUpdatingManga = CopyOnWriteArrayList<Manga>()
        val newUpdates = CopyOnWriteArrayList<Pair<Manga, Array<Chapter>>>()
        val failedUpdates = CopyOnWriteArrayList<Pair<Manga, String?>>()
        val updateErrors = CopyOnWriteArrayList<UpdateError>()
        val sourceStats = CopyOnWriteArrayList<SourceUpdateStat>()
        val hasDownloads = AtomicBoolean(false)
        val timeZone = TimeZone.currentSystemDefault()
        // Bajo 21: la ventana ya la calculó addMangaToQueue; solo se recalcula si
        // esta función corriera sin pasar por ella.
        val fetchWindow = queuedFetchWindow ?: fetchInterval.getWindow(
            Clock.System.now().toLocalDateTime(timeZone).date,
            timeZone,
        )

        // Fallos transitorios que esperan la segunda pasada en calma: no se registran como
        // error hasta que también falle la calma (el ritmo individual los suele recuperar).
        val calmRetries = CopyOnWriteArrayList<Manga>()
        // Salud de las fuentes con candidatos en calma: se decide después de la calma.
        val pendingHealth = ConcurrentHashMap<Long, Throwable>()
        // Títulos que ninguna de las dos pasadas llegó a intentar (presupuesto de la calma
        // agotado): conservan su error anterior para que el reparador no pierda el rastro.
        val skippedNoAttempt = CopyOnWriteArrayList<Long>()

        try {
            runUpdatePasses(
                semaphore = semaphore,
                currentlyUpdatingManga = currentlyUpdatingManga,
                newUpdates = newUpdates,
                failedUpdates = failedUpdates,
                updateErrors = updateErrors,
                sourceStats = sourceStats,
                hasDownloads = hasDownloads,
                fetchWindow = fetchWindow,
                calmRetries = calmRetries,
                pendingHealth = pendingHealth,
                skippedNoAttempt = skippedNoAttempt,
            )
        } finally {
            // Auditoría 20, alto 10d: el cierre corre TAMBIÉN cuando la pasada
            // se cancela a mitad — antes vivía tras los coroutineScope y la
            // cancelación lo saltaba entero: lo ya producido (capítulos
            // nuevos, errores, salud de fuentes) quedaba sin notificar, sin
            // disparar descargas y sin escribir en el almacén de errores.
            // NonCancellable porque el cierre hace llamadas suspendidas y la
            // corrutina ya viene cancelada; la cancelación NO se traga: al
            // salir del finally sigue su curso y doWork la convierte en
            // Result.failure(), como hasta ahora.
            withContext(NonCancellable) {
                closeOutUpdate(
                    newUpdates = newUpdates,
                    failedUpdates = failedUpdates,
                    updateErrors = updateErrors,
                    sourceStats = sourceStats,
                    hasDownloads = hasDownloads,
                    skippedNoAttempt = skippedNoAttempt,
                )
            }
        }
    }

    /**
     * Las dos pasadas (principal y en calma) sobre [mangaToUpdate], acumulando
     * los resultados en las colecciones compartidas que reciben. Extraído de
     * [updateChapterList] para que el cierre ([closeOutUpdate]) pueda correr
     * en un finally aunque esta función salga por cancelación.
     */
    private suspend fun runUpdatePasses(
        semaphore: Semaphore,
        currentlyUpdatingManga: CopyOnWriteArrayList<Manga>,
        newUpdates: CopyOnWriteArrayList<Pair<Manga, Array<Chapter>>>,
        failedUpdates: CopyOnWriteArrayList<Pair<Manga, String?>>,
        updateErrors: CopyOnWriteArrayList<UpdateError>,
        sourceStats: CopyOnWriteArrayList<SourceUpdateStat>,
        hasDownloads: AtomicBoolean,
        fetchWindow: ClosedRange<Instant>,
        calmRetries: CopyOnWriteArrayList<Manga>,
        pendingHealth: ConcurrentHashMap<Long, Throwable>,
        skippedNoAttempt: CopyOnWriteArrayList<Long>,
    ) {
        coroutineScope {
            mangaToUpdate.groupBy { it.manga.source }.values
                .sortedByDescending { it.size }
                .map { mangaInSource ->
                    async {
                        semaphore.withPermit {
                            var attemptedUpdate = false
                            var lastFailure: Throwable? = null
                            // Auditoría E, medios 12/14: la salud de la fuente se decide
                            // por el CONTEO de fallos, no por el último título — hace
                            // falta un fallo representativo aunque el último salga bien.
                            var anyFailure: Throwable? = null
                            var attemptedCount = 0
                            var failureCount = 0
                            val outageCutoff = CalmPassPolicy.CutoffState()
                            var skipRestToCalmPass = false
                            val sourcePassStartedAt = SystemClock.elapsedRealtime()
                            mangaInSource.forEachIndexed { queueIndex, libraryManga ->
                                val manga = libraryManga.manga
                                ensureActive()

                                if (skipRestToCalmPass) {
                                    // El origen está caído: el resto de la cola no se intenta aquí.
                                    calmRetries.add(manga)
                                    return@forEachIndexed
                                }

                                // Don't continue to update if manga is not in library
                                if (getManga.await(manga.id)?.favorite != true) {
                                    // Bajo 21: un título saltado también reinicia la
                                    // racha de caída (el KDoc de CalmPassPolicy ya lo
                                    // prometía; el cableado no lo hacía).
                                    outageCutoff.reset()
                                    countTitleWithoutAttempt(currentlyUpdatingManga, mainProgressCount)
                                    return@forEachIndexed
                                }

                                // Pacing suave en colas grandes: el ritmo de metralleta sostenido
                                // es lo que ahoga a orígenes pequeños (ráfagas de 502/522/526).
                                if (queueIndex > 0 && mangaInSource.size > MAIN_PASS_PACING_MIN_QUEUE) {
                                    delay(MAIN_PASS_PACING_MS)
                                }

                                withUpdateNotification(
                                    currentlyUpdatingManga,
                                    mainProgressCount,
                                    manga,
                                ) {
                                    try {
                                        attemptedUpdate = true
                                        attemptedCount++
                                        val newChapters = updateManga(manga, fetchWindow)
                                            .sortedByDescending { it.sourceOrder }

                                        handleUpdateSuccess(manga, newChapters, newUpdates, hasDownloads)
                                        lastFailure = null
                                        outageCutoff.reset()
                                    } catch (e: Throwable) {
                                        // La cancelación no es un fallo del título: relanzarla como
                                        // hace la pasada en calma, para que una corrida cancelada
                                        // nunca persista errores espurios en el almacén.
                                        if (e is CancellationException) throw e
                                        lastFailure = e
                                        anyFailure = e
                                        failureCount++
                                        if (CalmPassPolicy.shouldRetryInCalmPass(
                                                isCancellation = false,
                                                isSourceNotInstalled = e.isSourceNotInstalled(),
                                                isNoChapters = e.isNoChapters(),
                                                httpCode = e.httpExceptionOrNull()?.code,
                                            )
                                        ) {
                                            // Víctima probable de un episodio del origen (502/522/526,
                                            // 429, timeout): segunda oportunidad en calma antes de
                                            // registrar el error. Si la calma lo recupera, no hay error.
                                            calmRetries.add(manga)
                                        } else {
                                            failedUpdates.add(manga to errorMessageFor(e))
                                            updateErrors.add(updateErrorFor(manga, e))
                                        }
                                        // El origen está caído (3 fallos 5xx seguidos): dejar de
                                        // machacarlo; el resto de la cola pasa a la pasada en calma.
                                        if (outageCutoff.recordFailure(
                                                httpCode = e.httpExceptionOrNull()?.code,
                                                isCancellation = false,
                                            )
                                        ) {
                                            skipRestToCalmPass = true
                                        }
                                    }
                                }
                            }
                            val sourceId = mangaInSource.firstOrNull()?.manga?.source
                            if (attemptedUpdate && sourceId != null && lastFailure !is CancellationException) {
                                if (calmRetries.any { it.source == sourceId }) {
                                    // Con candidatos en calma, la salud se decide tras la calma.
                                    anyFailure?.let { pendingHealth[sourceId] = it }
                                } else if (failureCount == 0) {
                                    sourceHealthStore.recordSuccess(sourceId)
                                } else {
                                    // Éxito parcial NO es éxito: hubo fallos aunque el
                                    // último título saliera bien (medios 12/14).
                                    anyFailure?.let { sourceHealthStore.recordFailure(sourceId, it) }
                                }

                                if (isFullPass) {
                                    val stat = SourceUpdateStat(
                                        sourceId = sourceId,
                                        attempted = attemptedCount,
                                        failures = failureCount,
                                        durationMs = SystemClock.elapsedRealtime() - sourcePassStartedAt,
                                    )
                                    sourceStats.add(stat)
                                    sourceHealthStore.recordUpdateStat(stat)
                                }
                            }
                        }
                    }
                }
                .awaitAll()
        }

        // Segunda pasada en calma: reintenta los fallos transitorios con ritmo de
        // actualización individual — secuencial por fuente, pausa entre títulos y un
        // presupuesto máximo por fuente. Solo lo que también falle aquí se registra
        // como error; lo recuperado desaparece del filtro y del log de errores.
        val calmStats = ConcurrentHashMap<Long, LongArray>()
        // Fallo representativo por fuente en la calma (aunque su último título salga
        // bien): la salud se decide por conteos, no por el último resultado.
        val calmAnyFailures = ConcurrentHashMap<Long, Throwable>()
        if (calmRetries.isNotEmpty()) {
            // P4: the calm pass counts its OWN queue — the notification shows its «X de
            // C» (calmPhaseCount) instead of the main pass's frozen «Y de Y».
            calmQueueSize = calmRetries.size
            calmProgressCount.store(0)
            val calmCurrentlyUpdating = CopyOnWriteArrayList<Manga>()
            logcat(LogPriority.INFO) {
                "Second calm pass: retrying ${calmRetries.size} transient failures " +
                    "with individual-like pacing"
            }
            coroutineScope {
                calmRetries.groupBy { it.source }.values
                    .map { queue ->
                        async {
                            semaphore.withPermit {
                                val sourceId = queue.first().source
                                var attemptedCount = 0
                                var failureCount = 0
                                var anyFailure: Throwable? = null
                                var budgetExhausted = false
                                val startedAt = SystemClock.elapsedRealtime()
                                queue.forEachIndexed { queueIndex, manga ->
                                    ensureActive()
                                    // Auditoría E, medio 12: el presupuesto se comprueba
                                    // ANTES de la pausa entre títulos, no solo tras ella.
                                    if (CalmPassPolicy.budgetExhausted(startedAt, SystemClock.elapsedRealtime())) {
                                        budgetExhausted = true
                                        skippedNoAttempt.add(manga.id)
                                        countTitleWithoutAttempt(calmCurrentlyUpdating, calmProgressCount)
                                        return@forEachIndexed
                                    }
                                    if (queueIndex > 0) delay(CALM_PASS_PACING_MS)
                                    if (getManga.await(manga.id)?.favorite != true) {
                                        countTitleWithoutAttempt(calmCurrentlyUpdating, calmProgressCount)
                                        return@forEachIndexed
                                    }
                                    withUpdateNotification(calmCurrentlyUpdating, calmProgressCount, manga) {
                                        try {
                                            attemptedCount++
                                            val newChapters = updateManga(
                                                manga,
                                                fetchWindow,
                                                maxAttempts = CALM_PASS_MAX_ATTEMPTS,
                                                transientRetryMs = CALM_PASS_RETRY_MS,
                                            ).sortedByDescending { it.sourceOrder }
                                            handleUpdateSuccess(manga, newChapters, newUpdates, hasDownloads)
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Throwable) {
                                            failureCount++
                                            anyFailure = e
                                            failedUpdates.add(manga to errorMessageFor(e))
                                            updateErrors.add(updateErrorFor(manga, e))
                                        }
                                    }
                                }
                                if (budgetExhausted) {
                                    logcat(LogPriority.WARN) {
                                        "Calm pass budget (${CalmPassPolicy.CALM_PASS_BUDGET_MS}ms) exhausted for " +
                                            "source $sourceId; remaining titles skipped without error"
                                    }
                                }
                                calmStats[sourceId] = longArrayOf(
                                    attemptedCount.toLong(),
                                    failureCount.toLong(),
                                    SystemClock.elapsedRealtime() - startedAt,
                                )
                                anyFailure?.let { calmAnyFailures[sourceId] = it }
                            }
                        }
                    }
                    .awaitAll()
            }

            // Fusiona las estadísticas de la calma y decide la salud de esas fuentes.
            for ((sourceId, acc) in calmStats) {
                if (isFullPass) {
                    val existing = sourceStats.indexOfFirst { it.sourceId == sourceId }
                    if (existing >= 0) {
                        val s = sourceStats[existing]
                        // Auditoría E, medio 12: los títulos de la calma ya contaron
                        // como intentados (y como fallos) en la pasada principal —
                        // sumarlos otra vez duplicaba ambos conteos. La fusión
                        // correcta: attempted no cambia y failures pasa a ser el
                        // resultado FINAL (se resta lo que la calma reintentó y se
                        // suma lo que volvió a fallar).
                        sourceStats[existing] = s.copy(
                            attempted = s.attempted,
                            failures = (s.failures - acc[0].toInt() + acc[1].toInt()).coerceAtLeast(0),
                            durationMs = s.durationMs + acc[2],
                        )
                        sourceHealthStore.recordUpdateStat(sourceStats[existing])
                    } else if (acc[0] > 0L) {
                        val stat = SourceUpdateStat(
                            sourceId = sourceId,
                            attempted = acc[0].toInt(),
                            failures = acc[1].toInt(),
                            durationMs = acc[2],
                        )
                        sourceStats.add(stat)
                        sourceHealthStore.recordUpdateStat(stat)
                    }
                }
                val healthFailure = calmAnyFailures[sourceId] ?: pendingHealth[sourceId]
                when {
                    // Hubo fallos en la calma: no es éxito aunque otros títulos
                    // se recuperaran (medios 12/14).
                    acc[1] > 0L -> healthFailure?.let {
                        sourceHealthStore.recordFailure(sourceId, it)
                    }
                    acc[0] > 0L -> sourceHealthStore.recordSuccess(sourceId)
                    else -> pendingHealth[sourceId]?.let {
                        sourceHealthStore.recordFailure(sourceId, it)
                    }
                }
                pendingHealth.remove(sourceId)
            }
        }
    }

    /**
     * Cierre de la pasada con lo acumulado hasta el momento: almacén de
     * errores, notificación de novedades, disparo de descargas y aviso de
     * errores/fuentes difíciles. Lo llama el finally de [updateChapterList],
     * así que corre igual si la pasada terminó o fue cancelada a mitad (con
     * lo producido hasta la cancelación).
     */
    private suspend fun closeOutUpdate(
        newUpdates: CopyOnWriteArrayList<Pair<Manga, Array<Chapter>>>,
        failedUpdates: CopyOnWriteArrayList<Pair<Manga, String?>>,
        updateErrors: CopyOnWriteArrayList<UpdateError>,
        sourceStats: CopyOnWriteArrayList<SourceUpdateStat>,
        hasDownloads: AtomicBoolean,
        skippedNoAttempt: CopyOnWriteArrayList<Long>,
    ) {
        notifier.cancelProgressNotification()
        if (isFullPass) {
            // Pasada completa: la lista de errores pasa a ser exactamente la de esta corrida.
            // Los títulos que ya no fallan dejan de aparecer (antes el merge los arrastraba
            // para siempre y el filtro/reparador acumulaban errores viejos).
            // Los que ninguna pasada llegó a intentar conservan su error anterior:
            // los cortados por el presupuesto de la calma Y los excluidos por las
            // restricciones automáticas (auditoría E, alto 3 — antes setErrors los
            // borraba sin reintento aunque la pasada nunca los tocó) Y los
            // excluidos por la regla de categorías (auditoría 20, alto 10b — el
            // mismo agujero por la otra puerta de la pasada global).
            val unattemptedIds = skippedNoAttempt.toSet() + restrictionSkippedIds + categoryRuleSkippedIds
            val carried = if (unattemptedIds.isEmpty()) {
                emptyList()
            } else {
                updateErrorStore.getErrors().filter { it.mangaId in unattemptedIds }
            }
            updateErrorStore.setErrors(updateErrors.toList())
            updateErrorStore.retainErrors(carried)
        } else {
            // Pasada parcial (categoría/fuente): solo se sustituye lo procesado; los errores
            // del resto de la biblioteca quedan como estaban. Los no intentados (presupuesto
            // de la calma agotado) se quedan fuera del conjunto procesado y conservan lo suyo.
            val processedIds = mangaToUpdate.mapTo(HashSet()) { it.manga.id }
            processedIds.removeAll(skippedNoAttempt.toSet())
            updateErrorStore.replaceForManga(updateErrors.toList(), processedIds)
        }

        if (newUpdates.isNotEmpty()) {
            notifier.showUpdateNotifications(newUpdates)
            if (hasDownloads.load()) {
                downloadManager.startDownloads()
            }
        }

        val difficultSources = sourceStats
            .filter {
                it.failures > 0 ||
                    it.durationMs.toDouble() / 1000.0 / it.attempted.coerceAtLeast(1) >=
                    DIFFICULT_SOURCE_MIN_AVG_SECONDS
            }
            .sortedWith(
                compareByDescending<SourceUpdateStat> { it.failures }
                    .thenByDescending { it.durationMs.toDouble() / it.attempted.coerceAtLeast(1) },
            )

        if (failedUpdates.isNotEmpty()) {
            val errorFile = writeErrorFile(failedUpdates, difficultSources)
            notifier.showUpdateErrorNotification(
                failedUpdates.size,
                errorFile.getUriCompat(context),
            )
        } else if (difficultSources.isNotEmpty()) {
            val errorFile = writeDifficultSourcesFile(difficultSources)
            if (errorFile.path.isNotEmpty()) {
                notifier.showDifficultSourcesNotification(
                    difficultSources,
                    errorFile.getUriCompat(context),
                )
            }
        }
    }

    private suspend fun downloadChapters(manga: Manga, chapters: List<Chapter>) {
        // We don't want to start downloading while the library is updating, because websites
        // may don't like it and they could ban the user.
        downloadManager.downloadChapters(manga, chapters, false)
    }

    /**
     * Updates the chapters for the given manga and adds them to the database.
     *
     * @param manga the manga to update.
     * @return a pair of the inserted and removed chapters.
     */
    private suspend fun updateManga(
        manga: Manga,
        fetchWindow: ClosedRange<Instant>,
        maxAttempts: Int = UPDATE_MAX_ATTEMPTS,
        transientRetryMs: Long = UPDATE_RETRY_TRANSIENT_MS,
    ): List<Chapter> {
        val source = sourceManager.getOrStub(manga.source)
        var attempt = 1
        while (true) {
            try {
                val update = updateMangaFromRemote(
                    source = source,
                    manga = manga,
                    fetchDetails = libraryPreferences.autoUpdateMetadata.get(),
                    fetchChapters = true,
                    fetchWindow = fetchWindow,
                ).getOrThrow()
                return if (update.manga.favorite) update.newChapters else emptyList()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (attempt >= maxAttempts || !e.isTransientUpdateFailure()) throw e
                val backoffMs = if (e.isRateLimitFailure()) {
                    UPDATE_RETRY_RATE_LIMIT_MS
                } else {
                    transientRetryMs * attempt.toLong()
                }
                logcat(LogPriority.WARN, e) {
                    "Transient update failure for manga ${manga.id}; retrying attempt " +
                        "${attempt + 1}/$maxAttempts after ${backoffMs}ms"
                }
                delay(backoffMs)
                attempt++
            }
        }
    }

    /**
     * Auditoría E, medio 11: la HttpException puede venir envuelta a más de un
     * nivel (la fuente envuelve el fallo de red y la capa de actualización lo
     * vuelve a envolver); mirar solo `this` y `cause` la perdía y el fallo se
     * clasificaba como si no tuviera código.
     */
    private fun Throwable.httpExceptionOrNull(): eu.kanade.tachiyomi.network.HttpException? {
        var current: Throwable? = this
        while (current != null) {
            if (current is eu.kanade.tachiyomi.network.HttpException) return current
            current = current.cause
        }
        return null
    }

    private fun Throwable.isTransientUpdateFailure(): Boolean {
        if (this is CancellationException || cause is CancellationException) return false
        if (this is SourceNotInstalledException || cause is SourceNotInstalledException) return false
        val httpException = httpExceptionOrNull()
        if (httpException != null) return httpException.code !in BROKEN_LINK_HTTP_CODES
        // Auditoría E, medio 11: sin código HTTP solo lo de red es transitorio.
        // Antes todo fallo sin HttpException reintentaba (3 intentos + 2 de la
        // calma), incluidos los deterministas — parseo, datos corruptos — que
        // reintentar no arregla.
        return this is IOException || cause is IOException
    }

    private fun Throwable.isRateLimitFailure(): Boolean = httpExceptionOrNull()?.code == 429

    /** Inputs for CalmPassPolicy.shouldRetryInCalmPass: the failure's own data. */
    private fun Throwable.isNoChapters(): Boolean =
        this is NoChaptersException || cause is NoChaptersException

    private fun Throwable.isSourceNotInstalled(): Boolean =
        this is SourceNotInstalledException || cause is SourceNotInstalledException

    /** Éxito de actualización compartido por la pasada principal y la pasada en calma. */
    private suspend fun handleUpdateSuccess(
        manga: Manga,
        newChapters: List<Chapter>,
        newUpdates: CopyOnWriteArrayList<Pair<Manga, Array<Chapter>>>,
        hasDownloads: AtomicBoolean,
    ) {
        if (newChapters.isEmpty()) return
        val chaptersToDownload = filterChaptersForDownload.await(manga, newChapters)

        if (chaptersToDownload.isNotEmpty()) {
            downloadChapters(manga, chaptersToDownload)
            hasDownloads.store(true)
        }

        // Sources update concurrently, and getAndSet is a separate read and write
        synchronized(libraryPreferences.newUpdatesCount) {
            libraryPreferences.newUpdatesCount.getAndSet { it + newChapters.size }
        }

        // Convert to the manga that contains new chapters
        newUpdates.add(manga to newChapters.toTypedArray())
    }

    private suspend fun errorMessageFor(e: Throwable): String? = when (e) {
        is NoChaptersException -> context.stringResource(MR.strings.no_chapters_error)
        // failedUpdates will already have the source, don't need to copy it into the message
        is SourceNotInstalledException -> context.stringResource(MR.strings.loader_not_implemented_error)
        else -> e.message
    }

    private suspend fun updateErrorFor(manga: Manga, e: Throwable): UpdateError {
        val httpException = e.httpExceptionOrNull()
        val errorType = if (
            e is SourceNotInstalledException || e.cause is SourceNotInstalledException
        ) {
            UpdateError.ErrorType.BROKEN_LINK
        } else {
            UpdateError.ErrorType.TEMPORARY
        }
        return UpdateError(
            mangaId = manga.id,
            sourceId = manga.source,
            httpCode = httpException?.code,
            message = errorMessageFor(e),
            type = errorType,
            timestamp = Clock.System.now().toEpochMilliseconds(),
        )
    }

    // P4 (ORDEN COMPLEMENTARIA §1, Prioridad 4 — checklist §2 V10): which pass the
    // notification counts — with calm retries queued the label follows the CALM
    // pass's own «X de C»; the old shared counter froze the label at the main pass's
    // «Y de Y» while the calm pass still worked (read as «the counter never completes
    // to the last item»). One wire: calmPhaseCount over both passes' counters.
    private fun visiblePhase(): LibraryUpdateProgressPolicy.Count =
        LibraryUpdateProgressPolicy.calmPhaseCount(
            mainCurrent = mainProgressCount.load(),
            mainTotal = mangaToUpdate.size,
            calmCurrent = calmProgressCount.load(),
            calmTotal = calmQueueSize,
        )

    /**
     * Auditoría E, medio 12: un título que la pasada descarta sin intentarlo (ya no
     * es favorito, presupuesto de la calma agotado) también cuenta en el progreso —
     * antes el contador solo avanzaba dentro de withUpdateNotification y el «X de Y»
     * nunca llegaba al total cuando había descartes.
     */
    private fun countTitleWithoutAttempt(
        updatingManga: CopyOnWriteArrayList<Manga>,
        completed: AtomicInt,
    ) {
        completed.incrementAndFetch()
        val phase = visiblePhase()
        notifier.showProgressNotification(
            updatingManga,
            phase.current,
            phase.total,
            scopeLabel = autoScopeLabel,
        )
    }

    private suspend fun withUpdateNotification(
        updatingManga: CopyOnWriteArrayList<Manga>,
        completed: AtomicInt,
        manga: Manga,
        block: suspend () -> Unit,
    ) = coroutineScope {
        ensureActive()

        updatingManga.add(manga)
        // P4: ONE snapshot per call — each visiblePhase() call re-reads the pass counters,
        // so reading .current and .total from two separate evaluations could mix numbers
        // from different instants (e.g. the calm queue switching on between the two reads).
        val startPhase = visiblePhase()
        notifier.showProgressNotification(
            updatingManga,
            startPhase.current,
            startPhase.total,
            scopeLabel = autoScopeLabel,
        )

        block()

        ensureActive()

        updatingManga.remove(manga)
        completed.incrementAndFetch()
        val endPhase = visiblePhase()
        notifier.showProgressNotification(
            updatingManga,
            endPhase.current,
            endPhase.total,
            scopeLabel = autoScopeLabel,
        )
    }

    /**
     * Writes basic file of update errors to cache dir.
     */
    private suspend fun writeErrorFile(
        errors: List<Pair<Manga, String?>>,
        difficultSources: List<SourceUpdateStat>,
    ): File {
        try {
            if (errors.isNotEmpty()) {
                val file = context.createFileInCacheDir("mihon_update_errors.txt")
                file.bufferedWriter().use { out ->
                    out.write(context.stringResource(MR.strings.library_errors_help, ERROR_LOG_HELP_URL) + "\n\n")
                    // Error file format:
                    // ! Error
                    //   # Source
                    //     - Manga
                    errors.groupBy({ it.second }, { it.first }).forEach { (error, mangas) ->
                        out.write("\n! ${error}\n")
                        mangas.groupBy { it.source }.forEach { (srcId, mangas) ->
                            val source = sourceManager.getOrStub(srcId)
                            out.write("  # $source\n")
                            mangas.forEach { manga ->
                                out.write("    - ${manga.title}\n")
                            }
                        }
                    }
                    if (difficultSources.isNotEmpty()) {
                        writeDifficultSourcesSection(out, difficultSources)
                    }
                }
                return file
            }
        } catch (_: Exception) {}
        return File("")
    }

    /**
     * Writes the error log file with only the difficult sources report, used when the update
     * finished without series failures but some sources were slow or kept failing.
     */
    private suspend fun writeDifficultSourcesFile(difficultSources: List<SourceUpdateStat>): File {
        try {
            val file = context.createFileInCacheDir("mihon_update_errors.txt")
            file.bufferedWriter().use { out ->
                out.write(context.stringResource(MR.strings.library_errors_help, ERROR_LOG_HELP_URL) + "\n\n")
                writeDifficultSourcesSection(out, difficultSources)
            }
            return file
        } catch (_: Exception) {}
        return File("")
    }

    private suspend fun writeDifficultSourcesSection(out: BufferedWriter, sources: List<SourceUpdateStat>) {
        out.write("\n! ${context.stringResource(MR.strings.update_difficult_sources_section)}\n")
        sources.forEach { stat ->
            val source = sourceManager.getOrStub(stat.sourceId)
            val avgSeconds = stat.durationMs / 1000.0 / stat.attempted.coerceAtLeast(1)
            out.write(
                context.stringResource(
                    MR.strings.update_difficult_sources_entry,
                    "$source",
                    stat.attempted,
                    stat.failures,
                    "%.0f".format(avgSeconds),
                ) + "\n",
            )
        }
    }

    companion object {
        /** Visible en el paquete: MetadataUpdateWorker comprueba esta pasada antes de correr (alto 1). */
        const val TAG = "LibraryUpdate"
        private const val WORK_NAME_AUTO = "LibraryUpdate-auto"
        private const val WORK_NAME_MANUAL = "LibraryUpdate-manual"

        private const val ERROR_LOG_HELP_URL = "https://mihon.app/docs/guides/troubleshooting/"

        private val BROKEN_LINK_HTTP_CODES = setOf(404, 410)
        private const val UPDATE_MAX_ATTEMPTS = 3
        private const val UPDATE_RETRY_TRANSIENT_MS = 3000L
        private const val UPDATE_RETRY_RATE_LIMIT_MS = 8000L

        /** Pacing suave entre títulos de colas grandes en la pasada principal. */
        private const val MAIN_PASS_PACING_MS = 250L

        /** Tamaño de cola a partir del cual se aplica el pacing de la pasada principal. */
        private const val MAIN_PASS_PACING_MIN_QUEUE = 20

        /** Segunda pasada en calma: pausa entre títulos y reintentos (presupuesto: CalmPassPolicy). */
        private const val CALM_PASS_PACING_MS = 500L
        private const val CALM_PASS_MAX_ATTEMPTS = 2
        private const val CALM_PASS_RETRY_MS = 8000L

        /** Average seconds per series above which a source is reported as difficult. */
        private const val DIFFICULT_SOURCE_MIN_AVG_SECONDS = 10

        private const val MANGA_PER_SOURCE_QUEUE_WARNING_THRESHOLD = 60

        /**
         * Key for category to update.
         */
        private const val KEY_CATEGORY = "category"

        /** Optional source ID for a source-only library update. */
        private const val KEY_SOURCE_ID = "source_id"

        /** T-D (PROMPT 12): explicit title scope for the «Actualizar según filtros» action. */
        private const val KEY_MANGA_IDS = "manga_ids"

        /** T-X7: oversized scopes travel as a cache file; only its path goes in Data. */
        private const val KEY_MANGA_IDS_FILE = "manga_ids_file"

        private const val SCOPE_FILE_NAME = "mihon_library_update_scope.txt"

        fun setupTask(
            context: Context,
            prefInterval: Int? = null,
        ) {
            val preferences = context.appGraph.libraryPreferences
            val interval = prefInterval ?: preferences.autoUpdateInterval.get()
            if (interval > 0) {
                // Auditoría E, bajo 21: suelo en código — un intervalo de 0 o
                // negativo colándose por un llamante no debe llegar tal cual a
                // WorkManager (su mínimo periódico es de 15 minutos).
                val effectiveInterval = interval.coerceAtLeast(1)
                val restrictions = preferences.autoUpdateDeviceRestrictions.get()
                val networkType = if (DEVICE_NETWORK_NOT_METERED in restrictions) {
                    NetworkType.UNMETERED
                } else {
                    NetworkType.CONNECTED
                }
                val networkRequest = NetworkRequest.Builder().apply {
                    removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                    if (DEVICE_ONLY_ON_WIFI in restrictions) {
                        addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    }
                    if (DEVICE_NETWORK_NOT_METERED in restrictions) {
                        addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                    }
                }
                    .build()
                val constraints = Constraints.Builder()
                    // 'networkRequest' only applies to Android 9+, otherwise 'networkType' is used
                    .setRequiredNetworkRequest(networkRequest, networkType)
                    .setRequiresCharging(DEVICE_CHARGING in restrictions)
                    .setRequiresBatteryNotLow(true)
                    .build()

                val request = PeriodicWorkRequestBuilder<LibraryUpdateWorker>(
                    effectiveInterval.toLong(),
                    TimeUnit.HOURS,
                    10,
                    TimeUnit.MINUTES,
                )
                    .addTag(TAG)
                    .addTag(WORK_NAME_AUTO)
                    .setConstraints(constraints)
                    .setBackoffCriteria(BackoffPolicy.LINEAR, 10, TimeUnit.MINUTES)
                    .build()

                // Bajo 21: un fallo al programar la pasada automática no debe ser
                // silencioso — setupTask no devuelve veredicto a sus llamantes, así
                // que al menos queda en el log.
                try {
                    context.workManager.enqueueUniquePeriodicWork(
                        WORK_NAME_AUTO,
                        ExistingPeriodicWorkPolicy.UPDATE,
                        request,
                    )
                } catch (e: Exception) {
                    logcat(LogPriority.ERROR, e) { "Failed to schedule the automatic library update" }
                }
            } else {
                context.workManager.cancelUniqueWork(WORK_NAME_AUTO)
            }
        }

        /**
         * Auditoría E, alto 2: el chequeo de «¿ya corre?» y el enqueue forman una
         * sola sección crítica dentro del proceso. Sin ella, dos arranques casi
         * simultáneos veían «libre» a la vez, uno era descartado por KEEP y AMBOS
         * devolvían Started (y el segundo sobrescribía el archivo de alcance del
         * primero antes de que su worker lo leyera).
         */
        private val startMutex = Mutex()

        suspend fun startNow(
            workManager: WorkManager,
            category: Category? = null,
            sourceId: Long? = null,
        ): StartResult = startMutex.withLock {
            require(category == null || sourceId == null) {
                "A library update cannot target both a category and a source"
            }
            // T-X8: the verdict comes from the UNIQUE work (WORK_NAME_MANUAL), including
            // ENQUEUED/BLOCKED — a plain isRunning(TAG) missed queued manual work, so the
            // new request was silently discarded by ExistingWorkPolicy.KEEP while the UI
            // claimed the new scope was started.
            val running = workManager.isUniqueWorkActive(WORK_NAME_MANUAL, WorkInfo.State.RUNNING)
            val enqueuedOrBlocked = workManager.isUniqueWorkActive(
                WORK_NAME_MANUAL,
                WorkInfo.State.ENQUEUED,
                WorkInfo.State.BLOCKED,
            )
            when (ManualStart.decide(scopeSize = 1, running = running, enqueuedOrBlocked = enqueuedOrBlocked)) {
                StartDecision.ALREADY_RUNNING -> return@withLock StartResult.AlreadyRunning
                StartDecision.EMPTY_SCOPE -> return@withLock StartResult.EmptyScope
                StartDecision.START -> Unit
            }

            val inputData = workDataOf(
                KEY_CATEGORY to category?.id,
                KEY_SOURCE_ID to sourceId,
            )
            val request = OneTimeWorkRequestBuilder<LibraryUpdateWorker>()
                .addTag(TAG)
                .addTag(WORK_NAME_MANUAL)
                .setInputData(inputData)
                .build()
            workManager.enqueueUniqueWork(WORK_NAME_MANUAL, ExistingWorkPolicy.KEEP, request)

            StartResult.Started
        }

        /**
         * T-D (PROMPT 12): manual update scoped to an explicit title list — the result of
         * the active library filters computed in the UI (no category dependence). The
         * caller must not schedule an empty scope; the notifer's count makes the pass
         * auditable («X de Y títulos»).
         */
        suspend fun startNow(
            context: Context,
            workManager: WorkManager,
            mangaIds: List<Long>,
        ): StartResult = startMutex.withLock {
            // T-X8: the verdict includes ENQUEUED/BLOCKED states of the unique manual
            // work (same helper as the category/source variant), and the returned result
            // is TRUTHFUL — the old Boolean could not distinguish "it started with this
            // scope" from "KEEP discarded it because another scope was queued".
            val running = workManager.isUniqueWorkActive(WORK_NAME_MANUAL, WorkInfo.State.RUNNING)
            val enqueuedOrBlocked = workManager.isUniqueWorkActive(
                WORK_NAME_MANUAL,
                WorkInfo.State.ENQUEUED,
                WorkInfo.State.BLOCKED,
            )
            when (ManualStart.decide(mangaIds.size, running, enqueuedOrBlocked)) {
                StartDecision.ALREADY_RUNNING -> return@withLock StartResult.AlreadyRunning
                StartDecision.EMPTY_SCOPE -> return@withLock StartResult.EmptyScope
                StartDecision.START -> Unit
            }

            // T-X7: WorkManager Data has a hard 10 KB limit — a scope bigger than
            // ~1.270 ids would throw IllegalStateException at enqueue time (exactly the
            // large-library case). The oversized batch is persisted to a cacheDir file
            // and only the PATH travels in Data (same pattern as writeErrorFile).
            // Auditoría E, alto 2: el nombre lleva un sufijo único por arranque — con
            // el nombre fijo, un arranque aceptado justo tras terminar el anterior
            // podía sobrescribir el archivo que el worker encolado aún no había leído.
            val inputData = when (ScopeTransport.transportFor(mangaIds)) {
                ScopeTransportKind.DATA -> workDataOf(KEY_MANGA_IDS to mangaIds.toLongArray())
                ScopeTransportKind.CACHE_FILE -> {
                    val file = context.createFileInCacheDir(scopeFileName())
                    file.bufferedWriter().use { out ->
                        mangaIds.forEach {
                            out.write(it.toString())
                            out.write("\n")
                        }
                    }
                    workDataOf(KEY_MANGA_IDS_FILE to file.absolutePath)
                }
            }
            val request = OneTimeWorkRequestBuilder<LibraryUpdateWorker>()
                .addTag(TAG)
                .addTag(WORK_NAME_MANUAL)
                .setInputData(inputData)
                .build()
            workManager.enqueueUniqueWork(WORK_NAME_MANUAL, ExistingWorkPolicy.KEEP, request)

            StartResult.Started
        }

        /** Nombre del archivo de alcance de UN arranque concreto (ver startNow). */
        private fun scopeFileName(): String =
            SCOPE_FILE_NAME.replace(".txt", "-${System.nanoTime()}.txt")

        suspend fun stop(context: Context) {
            val workManager = context.workManager
            // Auditoría E, medio 14: stop() también cancela lo encolado o bloqueado,
            // no solo lo que ya corre — una pasada ENQUEUED sobrevivía a la parada
            // y arrancaba después como si nada.
            val workQuery = WorkQuery.Builder.fromTags(listOf(TAG))
                .addStates(
                    listOf(
                        WorkInfo.State.RUNNING,
                        WorkInfo.State.ENQUEUED,
                        WorkInfo.State.BLOCKED,
                    ),
                )
                .build()
            workManager.getWorkInfosFlow(workQuery).first()
                // Should only return one work but just in case
                .forEach {
                    workManager.cancelWorkById(it.id)

                    // Re-enqueue cancelled scheduled work
                    if (it.tags.contains(WORK_NAME_AUTO)) {
                        setupTask(context)
                    }
                }
        }
    }
}
