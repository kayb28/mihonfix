package eu.kanade.tachiyomi.data.track

import android.content.Context
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.util.system.cancelNotification
import eu.kanade.tachiyomi.util.system.notificationBuilder
import eu.kanade.tachiyomi.util.system.notify
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.MR
import mihon.icons.materialsymbols.R as MaterialSymbolsR

/**
 * Notificaciones del refresco de trackers por lotes (A3, traspaso tramo 1).
 *
 * Patrón de LibraryUpdateNotifier (mihon): canal de progreso de biblioteca y builder
 * con notificación persistente; ID propio del fork (-104, rango library). Sin acción
 * de cancelar (el trabajo es corto y con pacing; KEEP en el enqueue evita duplicados).
 */
class TrackersRefreshNotifier(private val context: Context) {

    private val builder by lazy {
        context.notificationBuilder(Notifications.CHANNEL_LIBRARY_PROGRESS) {
            setContentTitle(context.stringResource(MR.strings.trackers_refresh_progress_title))
            setSmallIcon(MaterialSymbolsR.drawable.rounded_refresh)
            setOngoing(true)
            setOnlyAlertOnce(true)
        }
    }

    fun showProgress(current: Int, total: Int) {
        if (total <= 0) return
        context.notify(
            NOTIFICATION_ID,
            builder
                .setProgress(total, current, false)
                .setContentText("$current / $total")
                .build(),
        )
    }

    fun showResult(ok: Int, failed: Int, skipped: Int) {
        context.notify(
            NOTIFICATION_ID,
            builder
                .setProgress(0, 0, false)
                .setOngoing(false)
                .setContentTitle(context.stringResource(MR.strings.action_refresh_trackers))
                .setContentText(context.stringResource(MR.strings.trackers_refresh_result, ok, failed, skipped))
                .build(),
        )
    }

    fun cancel() {
        context.cancelNotification(NOTIFICATION_ID)
    }

    companion object {
        /** ID del fork en el rango «library» (los -101..-103 son de LibraryUpdateNotifier). */
        private const val NOTIFICATION_ID = -104
    }
}
