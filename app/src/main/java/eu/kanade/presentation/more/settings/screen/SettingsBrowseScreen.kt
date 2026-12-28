package eu.kanade.presentation.more.settings.screen

import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.more.settings.Preference
import eu.kanade.presentation.more.settings.screen.browse.ExtensionStoresScreen
import eu.kanade.tachiyomi.util.system.AuthenticatorUtil.authenticate
import fork.core.search.DescriptionSearchPolicy.DescriptionSearchMode
import mihon.app.di.appGraph
import mihon.domain.extension.model.ContentWarning
import mihon.feature.sourceprobe.SourceProbeScreen
import mihon.feature.textprobe.TextChapterProbeScreen
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource

object SettingsBrowseScreen : SearchableSettings {

    @ReadOnlyComposable
    @Composable
    override fun getTitleRes() = MR.strings.browse

    @Composable
    override fun getPreferences(): List<Preference> {
        val context = LocalContext.current
        val navigator = LocalNavigator.currentOrThrow

        val sourcePreferences = remember { context.appGraph.sourcePreferences }
        val getExtensionStoreCountAsFlow = remember { context.appGraph.getExtensionStoreCountAsFlow }

        // Null until the first count arrives: an initial 0 flashed
        // "0 repos" on every visit (audit G-14).
        val reposCount by getExtensionStoreCountAsFlow().collectAsStateWithLifecycle(initialValue = null)

        return listOf(
            Preference.PreferenceGroup(
                title = stringResource(MR.strings.label_sources),
                preferenceItems = listOf(
                    Preference.PreferenceItem.SwitchPreference(
                        preference = sourcePreferences.hideInLibraryItems,
                        title = stringResource(MR.strings.pref_hide_in_library_items),
                    ),
                    // P6 (ORDEN CONSOLIDADA ÚNICA Prioridad 6): default ON — las fuentes que
                    // responden con su catálogo completo se filtran por tokens del query.
                    Preference.PreferenceItem.SwitchPreference(
                        preference = sourcePreferences.filterIrrelevantSearchResults,
                        title = stringResource(MR.strings.pref_filter_irrelevant_search_results),
                    ),
                    // Description search: which criterion the manual browse search uses —
                    // title only (P6 exactly, default), title or description (P6 plus
                    // description rescues) or description only.
                    Preference.PreferenceItem.ListPreference(
                        preference = sourcePreferences.descriptionSearchMode,
                        entries = mapOf(
                            DescriptionSearchMode.TITLE to stringResource(MR.strings.search_description_mode_title),
                            DescriptionSearchMode.TITLE_OR_DESCRIPTION to stringResource(
                                MR.strings.search_description_mode_title_or_description,
                            ),
                            DescriptionSearchMode.DESCRIPTION to stringResource(
                                MR.strings.search_description_mode_description,
                            ),
                        ),
                        title = stringResource(MR.strings.pref_search_description_mode),
                    ),
                    // Probador de estatus de fuentes (owner's idea 2026-12-13, built
                    // 2026-12-16): probes every source through the search door and the
                    // direct door and lists each source's error, so false errors (dead
                    // from search, alive when opened directly) stop looking like
                    // dead sources.
                    Preference.PreferenceItem.TextPreference(
                        title = stringResource(MR.strings.source_probe_title),
                        subtitle = stringResource(MR.strings.source_probe_pref_subtitle),
                        onClick = {
                            navigator.push(SourceProbeScreen())
                        },
                    ),
                    // Sondeo de capítulos de texto (owner, 2026-12-26): mide cuántas
                    // fuentes esconden capítulos de novela de solo texto tras el error
                    // «lista de páginas vacía». Solo mide; no cambia ningún comportamiento.
                    Preference.PreferenceItem.TextPreference(
                        title = stringResource(MR.strings.text_probe_title),
                        subtitle = stringResource(MR.strings.text_probe_pref_subtitle),
                        onClick = {
                            navigator.push(TextChapterProbeScreen())
                        },
                    ),
                    Preference.PreferenceItem.TextPreference(
                        title = stringResource(MR.strings.extensionStores),
                        subtitle = reposCount?.let { count ->
                            // The plural API takes an Int; an unbounded Long
                            // count would wrap instead of saturating (G-14).
                            val boundedCount = count.coerceAtMost(Int.MAX_VALUE.toLong())
                            pluralStringResource(MR.plurals.num_repos, boundedCount.toInt(), boundedCount)
                        },
                        onClick = {
                            navigator.push(ExtensionStoresScreen())
                        },
                    ),
                ),
            ),
            Preference.PreferenceGroup(
                title = stringResource(MR.strings.pref_category_extensions),
                preferenceItems = listOf(
                    Preference.PreferenceItem.MultiSelectListPreference(
                        preference = sourcePreferences.enabledContentWarnings,
                        entries = mapOf(
                            ContentWarning.SAFE to stringResource(MR.strings.ext_content_warning_safe),
                            ContentWarning.MIXED to stringResource(MR.strings.ext_content_warning_mixed),
                            ContentWarning.NSFW to stringResource(MR.strings.ext_content_warning_nsfw),
                        ),
                        title = stringResource(MR.strings.pref_allowed_content_warnings),
                        subtitleProvider = { value, entries ->
                            // No remember here: subtitleProvider is not a
                            // composable scope of its own (audit G-14).
                            entries.filterKeys { it in value }.values.joinToString()
                                .takeUnless { it.isBlank() }
                                ?: stringResource(MR.strings.none)
                        },
                        onValueChanged = { newValue ->
                            val added = newValue - sourcePreferences.enabledContentWarnings.get()
                            if (added.any { it != ContentWarning.SAFE }) {
                                context.authenticateIfActivity(
                                    title = context.stringResource(MR.strings.pref_allowed_content_warnings),
                                )
                            } else {
                                true
                            }
                        },
                    ),
                    Preference.PreferenceItem.SwitchPreference(
                        preference = sourcePreferences.applyContentWarningsToInstalled,
                        title = stringResource(MR.strings.pref_apply_content_warnings_to_installed),
                        subtitle = stringResource(MR.strings.pref_apply_content_warnings_to_installed_summary),
                        onValueChanged = { newValue ->
                            if (newValue) {
                                true
                            } else {
                                context.authenticateIfActivity(
                                    title = context.stringResource(
                                        MR.strings.pref_apply_content_warnings_to_installed,
                                    ),
                                )
                            }
                        },
                    ),
                    Preference.PreferenceItem.InfoPreference(stringResource(MR.strings.content_warnings_info)),
                ),
            ),
        )
    }
}

/**
 * Authenticates with the hosting activity, resolved by unwrapping instead of
 * the previous hard cast (audit G-7): a wrapped context crashed the settings
 * screen with a ClassCastException. When no FragmentActivity hosts this
 * composition, authentication cannot run and the change is refused (false)
 * rather than applied unguarded.
 */
private suspend fun Context.authenticateIfActivity(title: String): Boolean {
    val activity = findFragmentActivity() ?: return false
    return activity.authenticate(title = title)
}

private fun Context.findFragmentActivity(): FragmentActivity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is FragmentActivity) return current
        current = current.baseContext
    }
    return null
}
