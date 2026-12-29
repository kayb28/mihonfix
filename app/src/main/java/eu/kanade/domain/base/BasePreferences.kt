package eu.kanade.domain.base

import android.app.Application
import android.content.Context
import dev.icerock.moko.resources.StringResource
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import fork.core.migration.ViewerLegacyFlagsPolicy
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.core.common.preference.getEnum
import tachiyomi.i18n.MR

@Inject
@SingleIn(AppScope::class)
class BasePreferences(
    context: Application,
    preferenceStore: PreferenceStore,
) {

    /**
     * Always the application context (audit G-10): this singleton outlives every
     * activity, so it must never retain one. The injected type is bounded to
     * [Application], and only its application context is kept and exposed.
     */
    val context: Context = context.applicationContext

    val downloadedOnly: Preference<Boolean> = preferenceStore.getBoolean(
        Preference.appStateKey("pref_downloaded_only"),
        false,
    )

    val incognitoMode: Preference<Boolean> = preferenceStore.getBoolean(Preference.appStateKey("incognito_mode"), false)

    val extensionInstaller: ExtensionInstallerPreference = ExtensionInstallerPreference(this.context, preferenceStore)

    val shownOnboardingFlow: Preference<Boolean> = preferenceStore.getBoolean(
        Preference.appStateKey("onboarding_complete"),
        false,
    )

    enum class ExtensionInstaller(val titleRes: StringResource, val requiresSystemPermission: Boolean) {
        LEGACY(MR.strings.ext_installer_legacy, true),
        PACKAGEINSTALLER(MR.strings.ext_installer_packageinstaller, true),
        SHIZUKU(MR.strings.ext_installer_shizuku, false),
        PRIVATE(MR.strings.ext_installer_private, false),
    }

    // Legacy viewer flags, kept read-only for the one-shot migration (fix D2).
    // TODO(mihonfix): future commit may retire these keys entirely once no
    //  installed build older than the one-shot migration is in circulation.
    val highQualityRenderer: Preference<Boolean> = preferenceStore.getBoolean("pref_high_quality_renderer_key", false)

    /**
     * WebGPU migration experiment (legacy, read-only migration source): paged modes build
     * [AndroidxWebGpuViewer] (rendering via native GLES since the 2026-12-08 order) instead
     * of the ca.mpreg HQ viewer. Off by default; the HQ path is untouched while this is
     * false. When the EXPERIMENTAL runtime cannot draw on the device, the reader falls back to
     * the viewer below for the rest of the session.
     */
    val androidxWebGpuViewer: Preference<Boolean> = preferenceStore.getBoolean("pref_androidx_webgpu_viewer_key", false)

    enum class WebGpuViewerMode {
        STOCK,
        HQ,
        EXPERIMENTAL,
    }

    /**
     * Snapshot of the legacy viewer flags the one-shot migration consumed
     * (audit G-9/G-16, decided by [ViewerLegacyFlagsPolicy]). App state, so it is
     * never backed up: it describes THIS install's migration, not a user choice.
     */
    private val webGpuViewerModeLegacySnapshot: Preference<String> = preferenceStore.getString(
        Preference.appStateKey("webgpu_viewer_mode_legacy_snapshot"),
        "",
    )

    /**
     * Unified viewer mode for the reader.
     * STOCK = stock pager/webtoon viewers.
     * HQ = ca.mpreg WebGPU high-quality viewer.
     * EXPERIMENTAL = the fork's own viewer (native GLES backend; falls back on device failure).
     *
     * Fix D2: one-shot migration — the legacy flags are read exactly once, on the first launch
     * after this build installs (key absent), and the result is WRITTEN to the unified key.
     * From then on the unified key is the only source of truth: the legacy keys no longer
     * govern behaviour on later launches (they stay readable for backup tools only).
     * A corrupt stored value degrades to STOCK (enum deserializer default), never throws.
     *
     * Audit G-9: if the legacy keys CHANGE after being consumed — a legacy-era
     * backup restored over a migrated install is the realistic cause — the mode
     * is re-derived from them (see [webGpuViewerModeLegacySnapshot]); before, the
     * restore silently never took effect for the viewer mode.
     */
    val webGpuViewerMode: Preference<WebGpuViewerMode> = preferenceStore.getEnum(
        WebGpuViewerModeMigration.NEW_KEY,
        WebGpuViewerMode.STOCK,
    ).also {
        val legacyExperimental = androidxWebGpuViewer.get()
        val legacyHq = highQualityRenderer.get()
        val newSnapshot = ViewerLegacyFlagsPolicy.snapshot(legacyExperimental, legacyHq)
        val recordedSnapshot = webGpuViewerModeLegacySnapshot
            .takeIf { snapshot -> snapshot.isSet() }
            ?.get()
        when (
            ViewerLegacyFlagsPolicy.decide(
                unifiedSet = it.isSet(),
                recordedSnapshot = recordedSnapshot,
                legacyExperimental = legacyExperimental,
                legacyHq = legacyHq,
            )
        ) {
            ViewerLegacyFlagsPolicy.Action.MIGRATE -> {
                WebGpuViewerModeMigration.migrateOnce(it, legacyExperimental, legacyHq)
                webGpuViewerModeLegacySnapshot.set(newSnapshot)
            }
            ViewerLegacyFlagsPolicy.Action.RECORD_SNAPSHOT -> {
                webGpuViewerModeLegacySnapshot.set(newSnapshot)
            }
            ViewerLegacyFlagsPolicy.Action.REMIGRATE -> {
                it.delete()
                WebGpuViewerModeMigration.migrateOnce(it, legacyExperimental, legacyHq)
                webGpuViewerModeLegacySnapshot.set(newSnapshot)
            }
            ViewerLegacyFlagsPolicy.Action.NONE -> Unit
        }
    }

    /**
     * Fallo A (docs/PROBLEMAS.md), its «fase futura»: zoom (pinch + double tap) in the
     * EXPERIMENTAL continuous viewer (webtoon / continuous vertical). Off by default — the
     * fitted strip stays exactly today's behavior until the user opts in, and turning it off
     * mid-read restores it without a new build (Komikku's reader-webtoon option precedent).
     * The paged experimental modes already zoom (capa T4).
     */
    val androidxWebGpuContinuousZoom: Preference<Boolean> = preferenceStore.getBoolean(
        "pref_androidx_webgpu_continuous_zoom_key",
        false,
    )

    /**
     * S1 doble piso (DOCUMENTO INSTRUCTIVO del usuario 2026-12-06 «Restaurar la calidad
     * total de páginas altas en el EXPERIMENTAL (sin pantalla negra)»): the hi-res floor
     * for the EXPERIMENTAL's tall pages — the visible region re-renders at full
     * resolution over the RUTA B single-tile floor (1 tesela, jamás negra).
     *
     * CICLO LIVE (reporte de dispositivo del 2026-12-09, sobre fork.66: «Páginas
     * negras… cada que muevo la pantalla deba de hacerlo… las grandes quedan en negro»):
     * the layer is now LIVE and default ON — it follows the scroll (the overlay is kept
     * in motion and re-decodes whenever the viewport escapes the region it covers),
     * because it is the DELIVERER of the giants' native resolution: the multi-tile draw
     * stayed black on this device through TWO backends (Fallo I androidx.webgpu · fork.66
     * GLES, volcado 2026-12-08 18:32), so every mode's tall pages ride the soft
     * single-tile floor plus this live layer. OFF restores the pure soft floor (solo el
     * piso seguro), sin build nueva — precedente PR #70.
     */
    val androidxWebGpuTallPageHiRes: Preference<Boolean> = preferenceStore.getBoolean(
        "pref_androidx_webgpu_tall_page_hi_res_key",
        true,
    )

    val installationId: Preference<String> = preferenceStore.getString(Preference.appStateKey("installation_id"), "")

    val donationCampaignShown: Preference<Boolean> = preferenceStore.getBoolean(
        Preference.appStateKey("donation_campaign_shown"),
        false,
    )

    val skippedAppUpdate: Preference<String> = preferenceStore.getString(
        Preference.appStateKey("skipped_app_update"),
        "",
    )
}
