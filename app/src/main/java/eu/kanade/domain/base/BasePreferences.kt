package eu.kanade.domain.base

import android.content.Context
import dev.icerock.moko.resources.StringResource
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.core.common.preference.getEnum
import tachiyomi.i18n.MR

@Inject
@SingleIn(AppScope::class)
class BasePreferences(
    val context: Context,
    preferenceStore: PreferenceStore,
) {

    val downloadedOnly: Preference<Boolean> = preferenceStore.getBoolean(
        Preference.appStateKey("pref_downloaded_only"),
        false,
    )

    val incognitoMode: Preference<Boolean> = preferenceStore.getBoolean(Preference.appStateKey("incognito_mode"), false)

    val extensionInstaller: ExtensionInstallerPreference = ExtensionInstallerPreference(context, preferenceStore)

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
     */
    val webGpuViewerMode: Preference<WebGpuViewerMode> = preferenceStore.getEnum(
        WebGpuViewerModeMigration.NEW_KEY,
        WebGpuViewerMode.STOCK,
    ).also {
        WebGpuViewerModeMigration.migrateOnce(
            it,
            legacyExperimental = androidxWebGpuViewer.get(),
            legacyHq = highQualityRenderer.get(),
        )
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
     * total de páginas altas en el EXPERIMENTAL (sin pantalla negra)»): the hi-res REST
     * floor for the EXPERIMENTAL's tall pages — at rest the visible region re-renders at
     * full resolution over the RUTA B single-tile floor (en movimiento → piso seguro, 1
     * tesela, jamás negra). Off by default (§5 Paso 3.3: el cambio toca modos que hoy
     * funcionan — el piso seguro es la presentación actual; precedente PR #70: apagar
     * restaura el estado sin build nueva). Solo los modos verticales, donde la degradación
     * corresponde; el paginador horizontal ya dibuja las gigantes NÍTIDAS (P2 fork.55).
     *
     * CALIDAD TOTAL (orden del usuario 2026-12-09): the region route now plans every
     * mode's tall pages on the native GLES backend, so the vertical giants draw NÍTIDAS
     * from the first frame by default — this floor only re-renders at rest the rare
     * pages the region route could not tile (its abort hands them to the full-frame
     * ladder, where RUTA B's guarantee degrades them to one texture).
     */
    val androidxWebGpuTallPageHiRes: Preference<Boolean> = preferenceStore.getBoolean(
        "pref_androidx_webgpu_tall_page_hi_res_key",
        false,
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
