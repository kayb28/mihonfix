package eu.kanade.tachiyomi.data.track

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.ui.main.MainActivity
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
 *
 * Cada aviso construye un builder NUEVO: el builder compartido anterior se mutaba
 * en showResult (setOngoing(false), otro título) y quedaba contaminado para la
 * siguiente pasada, que heredaba el estado del resultado.
 */
class TrackersRefreshNotifier(private val context: Context) {

    private fun baseBuilder(): NotificationCompat.Builder {
        return context.notificationBuilder(Notifications.CHANNEL_LIBRARY_PROGRESS) {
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
            baseBuilder()
                .setProgress(total, current, false)
                .setContentText("$current / $total")
                .build(),
        )
    }

    fun showResult(ok: Int, failed: Int, skipped: Int) {
        if (ok == 0 && failed == 0 && skipped == 0) {
            // Nada que contar: fuera también el progreso, sin aviso vacío.
            cancel()
            return
        }
        context.notify(
            NOTIFICATION_ID,
            baseBuilder()
                .setProgress(0, 0, false)
                .setOngoing(false)
                .setContentTitle(context.stringResource(MR.strings.action_refresh_trackers))
                .setContentText(context.stringResource(MR.strings.trackers_refresh_result, ok, failed, skipped))
                .setContentIntent(openAppPendingIntent())
                .setAutoCancel(true)
                .build(),
        )
    }

    private fun openAppPendingIntent(): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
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
