package eu.kanade.tachiyomi.data.library

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import coil3.asDrawable
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.transformations
import coil3.transform.CircleCropTransformation
import dev.zacsweers.metro.Inject
import eu.kanade.presentation.util.formatChapterNumber
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.core.security.SecurityPreferences
import eu.kanade.tachiyomi.data.download.Downloader
import eu.kanade.tachiyomi.data.notification.NotificationHandler
import eu.kanade.tachiyomi.data.notification.NotificationReceiver
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.data.source.SourceUpdateStat
import eu.kanade.tachiyomi.source.UnmeteredSource
import eu.kanade.tachiyomi.ui.main.MainActivity
import eu.kanade.tachiyomi.util.lang.chop
import eu.kanade.tachiyomi.util.system.cancelNotification
import eu.kanade.tachiyomi.util.system.getBitmapOrNull
import eu.kanade.tachiyomi.util.system.notificationBuilder
import eu.kanade.tachiyomi.util.system.notify
import fork.core.library.LibraryUpdateProgressPolicy
import kotlinx.coroutines.CancellationException
import logcat.LogPriority
import tachiyomi.core.common.Constants
import tachiyomi.core.common.i18n.pluralStringResource
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.i18n.MR
import java.math.RoundingMode
import java.text.NumberFormat
import mihon.icons.materialsymbols.R as MaterialSymbolsR

@Inject
class LibraryUpdateNotifier(
    private val context: Context,
    private val securityPreferences: SecurityPreferences,
    private val sourceManager: SourceManager,
) {

    private val percentFormatter = NumberFormat.getPercentInstance().apply {
        roundingMode = RoundingMode.DOWN
        maximumFractionDigits = 0
    }

    /**
     * Pending intent of action that cancels the library update
     */
    private val cancelIntent by lazy {
        NotificationReceiver.cancelLibraryUpdatePendingBroadcast(context)
    }

    /**
     * Bitmap of the app for notifications.
     */
    private val notificationBitmap by lazy {
        BitmapFactory.decodeResource(context.resources, R.mipmap.ic_launcher)
    }

    /**
     * Cached progress notification to avoid creating a lot.
     */
    private val progressNotificationBuilder by lazy {
        context.notificationBuilder(Notifications.CHANNEL_LIBRARY_PROGRESS) {
            setContentTitle(context.stringResource(MR.strings.app_name))
            setSmallIcon(MaterialSymbolsR.drawable.rounded_refresh)
            setLargeIcon(notificationBitmap)
            setOngoing(true)
            setOnlyAlertOnce(true)
            addAction(
                MaterialSymbolsR.drawable.rounded_close,
                context.stringResource(MR.strings.action_cancel),
                cancelIntent,
            )
        }
    }

    private var lastProgressNotificationTime = 0L

    /**
     * P4: the last count pair that could be rendered («X de Y», plus the scope label it
     * was shown with). The progress notification always re-renders from it, so a call
     * that carries no count of its own (total <= 0) or a repost of the service
     * notification never leaves a blank or stale counter on screen.
     */
    @Volatile
    private var lastShownCount: LibraryUpdateProgressPolicy.Count? = null

    @Volatile
    private var lastShownScopeLabel: String? = null

    /**
     * Shows the notification containing the currently updating manga and the progress.
     *
     * Called from several update coroutines at once, so it shares the builder under a lock and skips updates that
     * come faster than the system would show them anyway, and re-renders nothing when
     * the count pair did not change.
     *
     * @param manga the manga that are being updated.
     * @param current the current progress.
     * @param total the total progress.
     * @param scopeLabel the active library filters the pass is respecting, as a
     * display string («Downloaded, Unread», …) — null for any unfiltered pass.
     */
    @Synchronized
    fun showProgressNotification(manga: List<Manga>, current: Int, total: Int, scopeLabel: String? = null) {
        val now = SystemClock.elapsedRealtime()

        // T-D (PROMPT 12): the count («X de Y títulos») next to the percentage, so the
        // user can validate the scope of the pass.
        val count = LibraryUpdateProgressPolicy.countLabel(current, total)

        // P4: publish gate keyed on the PAIR — a call with nothing to count (total <= 0)
        // is never posted and an unchanged pair is not re-posted in a loop; a new pair
        // still respects the time throttle, and a completed pair always goes out.
        if (!LibraryUpdateProgressPolicy.shouldPublishCount(
                last = lastShownCount,
                next = count,
                nowMs = now,
                lastPublishMs = lastProgressNotificationTime,
                intervalMs = NOTIF_PROGRESS_INTERVAL_MS,
            )
        ) {
            return
        }
        lastProgressNotificationTime = now

        if (count.shown) {
            lastShownCount = count
            lastShownScopeLabel = scopeLabel
        }

        // P4: ALWAYS render the counter from the last known pair — the old code only
        // wrote the text when this call carried a count, so anything that re-posted the
        // notification without one wiped the «X de Y» the user was reading.
        applyShownCount()

        if (!securityPreferences.hideNotificationContent.get()) {
            // fork.83: the count line («X de Y títulos», with the filter names on a
            // filtered pass) leads the expanded text, above the in-flight titles.
            // As plain content text it was hidden behind the BigTextStyle titles
            // whenever any title was in flight, so the owner only saw it in gaps.
            val countLine = lastShownCount?.let { count ->
                val scopeLabel = lastShownScopeLabel
                if (scopeLabel != null) {
                    context.stringResource(
                        MR.strings.notification_updating_progress_count_filtered,
                        count.current,
                        count.total,
                        scopeLabel,
                    )
                } else {
                    context.stringResource(
                        MR.strings.notification_updating_progress_count,
                        count.current,
                        count.total,
                    )
                }
            }
            val titlesText = manga.joinToString("\n") { it.title.chop(40) }
            val updatingText = listOfNotNull(countLine, titlesText).filter { it.isNotEmpty() }
                .joinToString("\n")
            progressNotificationBuilder.setStyle(NotificationCompat.BigTextStyle().bigText(updatingText))
        } else {
            // Auditoría E, alto 5: el builder es compartido y cacheado — si el
            // contenido se ocultó DESPUÉS de una pasada con títulos, el estilo con
            // los títulos ya escritos seguía publicándose. Al ocultar, se limpia.
            progressNotificationBuilder.setStyle(null)
        }

        val shownCount = lastShownCount
        context.notify(
            Notifications.ID_LIBRARY_PROGRESS,
            progressNotificationBuilder
                .setProgress(shownCount?.total ?: total, shownCount?.current ?: current, false)
                .build(),
        )
    }

    /**
     * Renders the remembered count pair («X de Y títulos», or «X de Y (Scope)» for a
     * filtered pass) plus its percentage onto the shared builder. No-op while no count
     * has ever been shown.
     */
    private fun applyShownCount() {
        val count = lastShownCount ?: return
        val scopeLabel = lastShownScopeLabel
        progressNotificationBuilder
            .setContentTitle(
                context.stringResource(
                    MR.strings.notification_updating_progress,
                    percentFormatter.format(count.current.toFloat() / count.total),
                ),
            )
            .setContentText(
                // Camino 2: a filtered automatic pass names the filters it respects,
                // so a forgotten filter never updates the library in silence.
                if (scopeLabel != null) {
                    context.stringResource(
                        MR.strings.notification_updating_progress_count_filtered,
                        count.current,
                        count.total,
                        scopeLabel,
                    )
                } else {
                    context.stringResource(
                        MR.strings.notification_updating_progress_count,
                        count.current,
                        count.total,
                    )
                },
            )
    }

    /**
     * P4: the notification WorkManager must use for the foreground SERVICE. It is built
     * from the LAST shown state instead of the bare shared builder, which is born with no
     * count text and no progress: reposting that one (LibraryUpdateWorker and
     * MetadataUpdateWorker share the notification id) wiped the counter a few seconds
     * into the update. Before any progress exists it is the same plain title-only
     * notification as before.
     */
    @Synchronized
    fun buildForegroundProgressNotification(): Notification {
        applyShownCount()
        return progressNotificationBuilder.build()
    }

    /**
     * Warn when excessively checking any single source.
     */
    suspend fun showQueueSizeWarningNotificationIfNeeded(mangaToUpdate: List<LibraryManga>) {
        val maxUpdatesFromSource = mangaToUpdate
            .groupBy { it.manga.source }
            .filter { (sourceId, _) -> sourceManager.get(sourceId) !is UnmeteredSource }
            .maxOfOrNull { it.value.size } ?: 0

        if (maxUpdatesFromSource <= MANGA_PER_SOURCE_QUEUE_WARNING_THRESHOLD) {
            return
        }

        context.notify(
            Notifications.ID_LIBRARY_SIZE_WARNING,
            Notifications.CHANNEL_LIBRARY_PROGRESS,
        ) {
            setContentTitle(context.stringResource(MR.strings.label_warning))
            setStyle(
                NotificationCompat.BigTextStyle().bigText(context.stringResource(MR.strings.notification_size_warning)),
            )
            setSmallIcon(MaterialSymbolsR.drawable.rounded_filled_warning)
            setTimeoutAfter(Downloader.WARNING_NOTIF_TIMEOUT_MS)
            setContentIntent(NotificationHandler.openUrl(context, HELP_WARNING_URL))
        }
    }

    /**
     * Shows notification containing update entries that failed with action to open full log.
     *
     * @param failed Number of entries that failed to update.
     * @param uri Uri for error log file containing all titles that failed.
     */
    fun showUpdateErrorNotification(failed: Int, uri: Uri) {
        if (failed == 0) {
            return
        }

        context.notify(
            Notifications.ID_LIBRARY_ERROR,
            Notifications.CHANNEL_LIBRARY_ERROR,
        ) {
            setContentTitle(context.pluralStringResource(MR.plurals.notification_update_error, failed, failed))
            setContentText(context.stringResource(MR.strings.action_show_errors))
            setSmallIcon(R.drawable.ic_mihon)

            setContentIntent(NotificationReceiver.openErrorLogPendingActivity(context, uri))
        }
    }

    /**
     * Shows a notification pointing to the error log file, which contains the sources that
     * were slow or failed during the last full library update. Only used when there were no
     * series failures, as the error notification already covers that case.
     *
     * @param sources sources with problems, worst first.
     * @param uri Uri for error log file containing the difficult sources report.
     */
    suspend fun showDifficultSourcesNotification(sources: List<SourceUpdateStat>, uri: Uri) {
        if (sources.isEmpty()) {
            return
        }

        // The suspend calls below must happen outside the notify block: its lambda is not inline,
        // so it is not a coroutine body (NON_LOCAL_SUSPENSION_POINT otherwise).
        val details = sources.take(NOTIF_DIFFICULT_SOURCES_MAX)
            .map { stat ->
                val source = sourceManager.getOrStub(stat.sourceId)
                val avgSeconds = stat.durationMs / 1000.0 / stat.attempted.coerceAtLeast(1)
                context.stringResource(
                    MR.strings.update_difficult_sources_entry,
                    "$source",
                    stat.attempted,
                    stat.failures,
                    "%.0f".format(avgSeconds),
                )
            }
            .joinToString("\n")
        val extraCount = sources.size - NOTIF_DIFFICULT_SOURCES_MAX
        val text = if (extraCount > 0) {
            details + "\n" + context.stringResource(MR.strings.update_difficult_sources_more, extraCount)
        } else {
            details
        }

        context.notify(
            Notifications.ID_LIBRARY_ERROR,
            Notifications.CHANNEL_LIBRARY_ERROR,
        ) {
            setContentTitle(
                context.pluralStringResource(
                    MR.plurals.notification_update_difficult_sources,
                    sources.size,
                    sources.size,
                ),
            )
            setSmallIcon(R.drawable.ic_mihon)

            setStyle(NotificationCompat.BigTextStyle().bigText(text))
            setContentText(context.stringResource(MR.strings.action_show_errors))

            setContentIntent(NotificationReceiver.openErrorLogPendingActivity(context, uri))
        }
    }

    /**
     * Shows the notification containing the result of the update done by the service.
     *
     * @param updates a list of manga with new updates.
     */
    suspend fun showUpdateNotifications(updates: List<Pair<Manga, Array<Chapter>>>) {
        // Parent group notification
        context.notify(
            Notifications.ID_NEW_CHAPTERS,
            Notifications.CHANNEL_NEW_CHAPTERS,
        ) {
            setContentTitle(context.stringResource(MR.strings.notification_new_chapters))
            if (updates.size == 1 && !securityPreferences.hideNotificationContent.get()) {
                setContentText(updates.first().first.title.chop(NOTIF_TITLE_MAX_LEN))
            } else {
                setContentText(
                    context.pluralStringResource(
                        MR.plurals.notification_new_chapters_summary,
                        updates.size,
                        updates.size,
                    ),
                )

                if (!securityPreferences.hideNotificationContent.get()) {
                    setStyle(
                        NotificationCompat.BigTextStyle().bigText(
                            updates.joinToString("\n") {
                                it.first.title.chop(NOTIF_TITLE_MAX_LEN)
                            },
                        ),
                    )
                }
            }

            setSmallIcon(R.drawable.ic_mihon)
            setLargeIcon(notificationBitmap)

            setGroup(Notifications.GROUP_NEW_CHAPTERS)
            setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_SUMMARY)
            setGroupSummary(true)
            priority = NotificationCompat.PRIORITY_HIGH

            setContentIntent(getNotificationIntent())
            setAutoCancel(true)
        }

        // Per-manga notification
        if (!securityPreferences.hideNotificationContent.get()) {
            // Auditoría E, medio 15: un fallo al construir la notificación de UN
            // manga (p. ej. su icono en Coil) no debe tumbar las de todos los
            // demás — antes el map entero saltaba y no se publicaba ninguna.
            val notifications = updates.mapNotNull { (manga, chapters) ->
                try {
                    NotificationManagerCompat.NotificationWithIdAndTag(
                        manga.id.hashCode(),
                        createNewChaptersNotification(manga, chapters),
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logcat(LogPriority.ERROR, e) {
                        "Failed to build the new-chapters notification for manga ${manga.id}"
                    }
                    null
                }
            }
            context.notify(notifications)
        }
    }

    private suspend fun createNewChaptersNotification(manga: Manga, chapters: Array<Chapter>): Notification {
        val icon = getMangaIcon(manga)
        return context.notificationBuilder(Notifications.CHANNEL_NEW_CHAPTERS) {
            setContentTitle(manga.title)

            val description = getNewChaptersDescription(chapters)
            setContentText(description)
            setStyle(NotificationCompat.BigTextStyle().bigText(description))

            setSmallIcon(R.drawable.ic_mihon)

            if (icon != null) {
                setLargeIcon(icon)
            }

            setGroup(Notifications.GROUP_NEW_CHAPTERS)
            setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_SUMMARY)
            priority = NotificationCompat.PRIORITY_HIGH

            // Open first chapter on tap
            setContentIntent(NotificationReceiver.openChapterPendingActivity(context, manga, chapters.first()))
            setAutoCancel(true)

            // Mark chapters as read action
            addAction(
                MaterialSymbolsR.drawable.rounded_check,
                context.stringResource(MR.strings.action_mark_as_read),
                NotificationReceiver.markAsReadPendingBroadcast(
                    context,
                    manga,
                    chapters,
                    Notifications.ID_NEW_CHAPTERS,
                ),
            )
            // View chapters action
            addAction(
                MaterialSymbolsR.drawable.rounded_book,
                context.stringResource(MR.strings.action_view_chapters),
                NotificationReceiver.openChapterPendingActivity(
                    context,
                    manga,
                    Notifications.ID_NEW_CHAPTERS,
                ),
            )
            // Download chapters action
            // Only add the action when chapters is within threshold
            if (chapters.size <= Downloader.CHAPTERS_PER_SOURCE_QUEUE_WARNING_THRESHOLD) {
                addAction(
                    android.R.drawable.stat_sys_download_done,
                    context.stringResource(MR.strings.action_download),
                    NotificationReceiver.downloadChaptersPendingBroadcast(
                        context,
                        manga,
                        chapters,
                        Notifications.ID_NEW_CHAPTERS,
                    ),
                )
            }
        }.build()
    }

    /**
     * Cancels the progress notification.
     */
    @Synchronized
    fun cancelProgressNotification() {
        // Auditoría E, medio 15: el contador recordado es de ESTA pasada. Sin
        // reiniciarlo, la siguiente re-renderizaba el conteo viejo al arrancar
        // (y buildForegroundProgressNotification lo republicaba como propio).
        lastShownCount = null
        lastShownScopeLabel = null
        lastProgressNotificationTime = 0L
        context.cancelNotification(Notifications.ID_LIBRARY_PROGRESS)
    }

    private suspend fun getMangaIcon(manga: Manga): Bitmap? {
        val request = ImageRequest.Builder(context)
            .data(manga)
            .transformations(CircleCropTransformation())
            .size(NOTIF_ICON_SIZE)
            .build()
        val drawable = context.imageLoader.execute(request).image?.asDrawable(context.resources)
        return drawable?.getBitmapOrNull()
    }

    private fun getNewChaptersDescription(chapters: Array<Chapter>): String {
        val displayableChapterNumbers = chapters
            .filter { it.isRecognizedNumber }
            .sortedBy { it.chapterNumber }
            .map { formatChapterNumber(it.chapterNumber) }
            .toSet()

        return when (displayableChapterNumbers.size) {
            // No sensible chapter numbers to show (i.e. no chapters have parsed chapter number)
            0 -> {
                // "1 new chapter" or "5 new chapters"
                context.pluralStringResource(
                    MR.plurals.notification_chapters_generic,
                    chapters.size,
                    chapters.size,
                )
            }
            // Only 1 chapter has a parsed chapter number
            1 -> {
                val remaining = chapters.size - displayableChapterNumbers.size
                if (remaining == 0) {
                    // "Chapter 2.5"
                    context.stringResource(
                        MR.strings.notification_chapters_single,
                        displayableChapterNumbers.first(),
                    )
                } else {
                    // "Chapter 2.5 and 10 more"
                    context.stringResource(
                        MR.strings.notification_chapters_single_and_more,
                        displayableChapterNumbers.first(),
                        remaining,
                    )
                }
            }
            // Everything else (i.e. multiple parsed chapter numbers)
            else -> {
                val shouldTruncate = displayableChapterNumbers.size > NOTIF_MAX_CHAPTERS
                if (shouldTruncate) {
                    // "Chapters 1, 2.5, 3, 4, 5 and 10 more"
                    val remaining = displayableChapterNumbers.size - NOTIF_MAX_CHAPTERS
                    val joinedChapterNumbers = displayableChapterNumbers
                        .take(NOTIF_MAX_CHAPTERS)
                        .joinToString(", ")
                    context.pluralStringResource(
                        MR.plurals.notification_chapters_multiple_and_more,
                        remaining,
                        joinedChapterNumbers,
                        remaining,
                    )
                } else {
                    // "Chapters 1, 2.5, 3"
                    context.stringResource(
                        MR.strings.notification_chapters_multiple,
                        displayableChapterNumbers.joinToString(", "),
                    )
                }
            }
        }
    }

    /**
     * Returns an intent to open the main activity.
     */
    private fun getNotificationIntent(): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            action = Constants.SHORTCUT_UPDATES
        }
        return PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        const val HELP_WARNING_URL =
            "https://mihon.app/docs/faq/library#why-am-i-warned-about-large-bulk-updates-and-downloads"
    }
}

private const val NOTIF_MAX_CHAPTERS = 5
private const val NOTIF_DIFFICULT_SOURCES_MAX = 5
private const val NOTIF_TITLE_MAX_LEN = 45
private const val NOTIF_ICON_SIZE = 192
private const val MANGA_PER_SOURCE_QUEUE_WARNING_THRESHOLD = 60
private const val NOTIF_PROGRESS_INTERVAL_MS = 500L
