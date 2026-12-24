package eu.kanade.presentation.more.settings.screen

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.fragment.app.FragmentActivity
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.more.settings.Preference
import eu.kanade.presentation.more.settings.screen.browse.ExtensionStoresScreen
import eu.kanade.tachiyomi.util.system.AuthenticatorUtil.authenticate
import fork.core.search.DescriptionSearchPolicy.DescriptionSearchMode
import mihon.app.di.appGraph
import mihon.domain.extension.model.ContentWarning
import mihon.feature.census.SourceCensusScreen
import mihon.feature.sourceprobe.SourceProbeScreen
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

        val reposCount by getExtensionStoreCountAsFlow().collectAsState(0)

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
                    // Censo de fuentes con WebView (owner's order 2026-12-21): opens
                    // every installed source's home page in a real browser view and
                    // classifies what each site answers — the census the network-side
                    // checks cannot take past the bot walls.
                    Preference.PreferenceItem.TextPreference(
                        title = stringResource(MR.strings.source_census_title),
                        subtitle = stringResource(MR.strings.source_census_pref_subtitle),
                        onClick = {
                            navigator.push(SourceCensusScreen())
                        },
                    ),
                    Preference.PreferenceItem.TextPreference(
                        title = stringResource(MR.strings.extensionStores),
                        subtitle = pluralStringResource(MR.plurals.num_repos, reposCount.toInt(), reposCount),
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
                            remember(value, entries) {
                                entries.filterKeys { it in value }.values.joinToString()
                            }
                                .takeUnless { it.isBlank() }
                                ?: stringResource(MR.strings.none)
                        },
                        onValueChanged = { newValue ->
                            val added = newValue - sourcePreferences.enabledContentWarnings.get()
                            if (added.any { it != ContentWarning.SAFE }) {
                                (context as FragmentActivity).authenticate(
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
                                (context as FragmentActivity).authenticate(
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
