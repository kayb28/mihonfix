package eu.kanade.tachiyomi.util.manga

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import androidx.core.content.getSystemService
import dev.zacsweers.metro.Inject
import eu.kanade.domain.base.BasePreferences
import eu.kanade.domain.source.interactor.GetEnabledSources
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.core.security.SecurityPreferences
import eu.kanade.tachiyomi.ui.main.MainActivity
import eu.kanade.tachiyomi.util.manga.ShortcutDestinationsPolicy.Destination
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import logcat.LogPriority
import tachiyomi.core.common.Constants
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.history.interactor.GetHistory
import tachiyomi.i18n.MR

/**
 * Publica los atajos dinámicos del launcher («Seguir leyendo» / «Última fuente»).
 *
 * Portado de TachiyomiJ2K (`MangaShortcutManager.kt`, commit
 * `b83defe42b2ac9f460667bda3a42fdd9d12e767e`, licencia Apache-2.0) y adaptado al
 * fork: la selección vive en [ShortcutDestinationsPolicy] (pura, testeada); el
 * destino de «Seguir leyendo» reusa el enrutado existente `Constants.SHORTCUT_MANGA`
 * (`MainActivity.handleIntentAction` abre los detalles del manga); «Última fuente»
 * se enruta con [ACTION_OPEN_LAST_SOURCE]. Desviación deliberada respecto a J2K:
 * sin carga de imágenes (J2K componía el icono con la portada vía Coil); aquí los
 * atajos usan iconos de recurso del manifest del fork, estables y sin I/O de red.
 */
@Inject
class MangaShortcutManager(
    private val getHistory: GetHistory,
    private val getEnabledSources: GetEnabledSources,
    private val sourcePreferences: SourcePreferences,
    private val basePreferences: BasePreferences,
    private val securityPreferences: SecurityPreferences,
) {

    /** Serializa las actualizaciones: dos llamadas solapadas no publican a la vez. */
    private val updateMutex = Mutex()

    /**
     * Recalcula y publica los atajos dinámicos; con la política vacía retira los
     * anteriores. Idempotente: se puede llamar en cada arranque (onStart).
     * Nunca lanza: un fallo aquí no debe tumbar el arranque de la actividad que
     * lo invoca (antes cualquier excepción subía al lifecycleScope del llamador).
     */
    suspend fun updateShortcuts(activityContext: Context) {
        try {
            updateMutex.withLock {
                withContext(Dispatchers.IO) {
                    publishShortcuts(activityContext)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "MangaShortcutManager: falló la actualización de atajos" }
        }
    }

    private suspend fun publishShortcuts(activityContext: Context) {
        val context = activityContext.applicationContext
        val shortcutManager = context.getSystemService(ShortcutManager::class.java)
            ?: return
        // Los atajos DINÁMICOS solo dependen de la capacidad por actividad; la
        // guarda vieja exigía además soporte de atajos FIJADOS (otra API) y con
        // un && confuso podía no publicar pudiendo, o publicar sin capacidad.
        if (shortcutManager.maxShortcutCountPerActivity <= 0) {
            return
        }

        val lastRead = getHistory.subscribe("")
            .first()
            .filter { it.readAt != null }
            .maxByOrNull { it.readAt!! }
            ?.let { Destination.ResumeManga(it.mangaId, it.title) }
        val enabledSources = getEnabledSources.subscribe().first()
        val lastUsedSourceId = sourcePreferences.lastUsedSource.get()
        val lastSource = enabledSources
            .firstOrNull { it.id == lastUsedSourceId }
            ?.let { Destination.LastSource(it.id, it.name) }

        // Los estáticos del manifest consumen el mismo presupuesto que los dinámicos:
        // la capacidad libre es lo que queda tras ellos (política pura).
        val freeCapacity = shortcutManager.maxShortcutCountPerActivity -
            shortcutManager.manifestShortcuts.size
        val destinations = ShortcutDestinationsPolicy.destinations(
            lastRead = lastRead,
            lastSource = lastSource,
            installedSourceIds = enabledSources.map { it.id }.toSet(),
            maxDynamicShortcuts = freeCapacity,
        )

        // Con incógnito activo o bloqueo de app configurado, el launcher no debe
        // mostrar QUÉ se estaba leyendo: etiquetas genéricas, sin título ni nombre.
        val exposeTitles = !basePreferences.incognitoMode.get() &&
            securityPreferences.lockAppAfter.get() <= 0
        shortcutManager.dynamicShortcuts = destinations.map { it.toShortcutInfo(context, exposeTitles) }
        logcat {
            "MangaShortcutManager: capacity=$freeCapacity published=" +
                destinations.joinToString(",") { it.shortcutId }
        }
    }

    private fun Destination.toShortcutInfo(context: Context, exposeTitles: Boolean): ShortcutInfo {
        val base = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return when (this) {
            is Destination.ResumeManga -> {
                val generic = context.stringResource(MR.strings.shortcut_resume_reading)
                ShortcutInfo.Builder(context, shortcutId)
                    .setShortLabel(
                        if (exposeTitles) {
                            ShortcutDestinationsPolicy.shortLabel(title, generic)
                        } else {
                            generic
                        },
                    )
                    .setLongLabel(if (exposeTitles) title.ifBlank { generic } else generic)
                    .setIcon(Icon.createWithResource(context, R.drawable.sc_collections_bookmark_48dp))
                    .setIntent(
                        base.setAction(Constants.SHORTCUT_MANGA).putExtra(Constants.MANGA_EXTRA, mangaId),
                    )
                    .build()
            }

            is Destination.LastSource -> {
                val generic = context.stringResource(MR.strings.shortcut_last_source)
                ShortcutInfo.Builder(context, shortcutId)
                    .setShortLabel(
                        if (exposeTitles) {
                            ShortcutDestinationsPolicy.shortLabel(name, generic)
                        } else {
                            generic
                        },
                    )
                    .setLongLabel(if (exposeTitles) name.ifBlank { generic } else generic)
                    .setIcon(Icon.createWithResource(context, R.drawable.sc_explore_48dp))
                    .setIntent(
                        base.setAction(ACTION_OPEN_LAST_SOURCE).putExtra(EXTRA_SOURCE_ID, sourceId),
                    )
                    .build()
            }
        }
    }

    companion object {
        /** Acción del atajo «Última fuente»; enrutada en MainActivity.handleIntentAction. */
        const val ACTION_OPEN_LAST_SOURCE = "eu.kanade.tachiyomi.OPEN_LAST_SOURCE"

        /** Extra con el id de la fuente de [ACTION_OPEN_LAST_SOURCE]. */
        const val EXTRA_SOURCE_ID = "mangaShortcut.sourceId"
    }
}
