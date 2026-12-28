package eu.kanade.presentation.more.settings.screen

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.util.fastMap
import androidx.core.content.ContextCompat
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.Navigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.category.visualName
import eu.kanade.presentation.more.settings.Preference
import eu.kanade.presentation.more.settings.screen.library.GenreCatalogScreen
import eu.kanade.presentation.more.settings.screen.library.LibraryDuplicatesScreen
import eu.kanade.presentation.more.settings.screen.library.SourceInventoryScreen
import eu.kanade.presentation.more.settings.widget.TriStateListDialog
import eu.kanade.tachiyomi.data.library.LibraryFilterLabels
import eu.kanade.tachiyomi.data.library.LibraryUpdateFilters
import eu.kanade.tachiyomi.data.library.LibraryUpdateScope
import eu.kanade.tachiyomi.data.library.LibraryUpdateWorker
import eu.kanade.tachiyomi.ui.category.CategoryScreen
import mihon.app.di.appGraph
import tachiyomi.core.common.preference.TriState
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.library.service.LibraryPreferences.Companion.DEVICE_CHARGING
import tachiyomi.domain.library.service.LibraryPreferences.Companion.DEVICE_NETWORK_NOT_METERED
import tachiyomi.domain.library.service.LibraryPreferences.Companion.DEVICE_ONLY_ON_WIFI
import tachiyomi.domain.library.service.LibraryPreferences.Companion.MANGA_HAS_UNREAD
import tachiyomi.domain.library.service.LibraryPreferences.Companion.MANGA_NON_COMPLETED
import tachiyomi.domain.library.service.LibraryPreferences.Companion.MANGA_NON_READ
import tachiyomi.domain.library.service.LibraryPreferences.Companion.MANGA_OUTSIDE_RELEASE_PERIOD
import tachiyomi.domain.library.service.LibraryPreferences.Companion.MARK_DUPLICATE_CHAPTER_READ_EXISTING
import tachiyomi.domain.library.service.LibraryPreferences.Companion.MARK_DUPLICATE_CHAPTER_READ_NEW
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.collectAsState

object SettingsLibraryScreen : SearchableSettings {

    @Composable
    @ReadOnlyComposable
    override fun getTitleRes() = MR.strings.pref_category_library

    @Composable
    override fun getPreferences(): List<Preference> {
        val context = LocalContext.current
        val getCategories = remember { context.appGraph.getCategories }
        val libraryPreferences = remember { context.appGraph.libraryPreferences }
        val allCategories by getCategories.subscribe().collectAsState(initial = emptyList())

        return listOf(
            getCategoriesGroup(LocalNavigator.currentOrThrow, allCategories, libraryPreferences),
            getGlobalUpdateGroup(allCategories, libraryPreferences),
            getBehaviorGroup(libraryPreferences),
        )
    }

    @Composable
    private fun getCategoriesGroup(
        navigator: Navigator,
        allCategories: List<Category>,
        libraryPreferences: LibraryPreferences,
    ): Preference.PreferenceGroup {
        val context = LocalContext.current
        val userCategoriesCount = allCategories.filterNot(Category::isSystemCategory).size

        // Auditoría E, medio 18: el reseteo de flags corre cuando la preferencia
        // YA cambió a false (efecto sobre el valor persistido), no lanzado desde
        // onValueChanged — aquella corrutina competía con una reactivación
        // inmediata y podía borrar los flags con el ajuste ya encendido otra vez.
        // Solo en la transición true→false observada en esta pantalla.
        val categorizedDisplay by libraryPreferences.categorizedDisplaySettings.collectAsState()
        val resetCategoryFlags = remember { context.appGraph.resetCategoryFlags }
        var previousCategorized by remember { mutableStateOf<Boolean?>(null) }
        LaunchedEffect(categorizedDisplay) {
            val previous = previousCategorized
            previousCategorized = categorizedDisplay
            if (previous == true && !categorizedDisplay) {
                resetCategoryFlags.await()
            }
        }

        // For default category
        // Auditoría E, bajo 23: la preferencia guarda un Int; una categoría cuyo
        // id Long no quepa en Int se omite de la lista en vez de truncarse a otro
        // id que podría ser el de otra categoría.
        val intIdCategories = allCategories.filter {
            it.id in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()
        }
        val ids = listOf(libraryPreferences.defaultCategory.defaultValue()) +
            intIdCategories.fastMap { it.id.toInt() }
        val labels = listOf(stringResource(MR.strings.default_category_summary)) +
            intIdCategories.fastMap { it.visualName }

        return Preference.PreferenceGroup(
            title = stringResource(MR.strings.categories),
            preferenceItems = listOf(
                Preference.PreferenceItem.TextPreference(
                    title = stringResource(MR.strings.action_edit_categories),
                    subtitle = pluralStringResource(
                        MR.plurals.num_categories,
                        count = userCategoriesCount,
                        userCategoriesCount,
                    ),
                    onClick = { navigator.push(CategoryScreen()) },
                ),
                Preference.PreferenceItem.ListPreference(
                    preference = libraryPreferences.defaultCategory,
                    entries = ids.zip(labels).toMap(),
                    title = stringResource(MR.strings.default_category),
                ),
                Preference.PreferenceItem.SwitchPreference(
                    preference = libraryPreferences.categorizedDisplaySettings,
                    title = stringResource(MR.strings.categorized_display_settings),
                    // El reseteo de flags vive en el LaunchedEffect de arriba,
                    // atado al valor ya persistido (medio 18).
                    onValueChanged = { true },
                ),
                // The library genre catalog (fork.78): a read-only report of the
                // distinct genres saved across every title's sheet.
                Preference.PreferenceItem.TextPreference(
                    title = stringResource(MR.strings.pref_library_genre_catalog),
                    subtitle = stringResource(MR.strings.pref_library_genre_catalog_summary),
                    onClick = { navigator.push(GenreCatalogScreen()) },
                ),
                // The library duplicates report (fork.80, the commission of
                // 2026-12-13): read-only grouping of the saved favourites that
                // look like the same work; removing a copy always confirms.
                Preference.PreferenceItem.TextPreference(
                    title = stringResource(MR.strings.pref_library_source_inventory),
                    subtitle = stringResource(MR.strings.pref_library_source_inventory_summary),
                    onClick = { navigator.push(SourceInventoryScreen()) },
                ),
                Preference.PreferenceItem.TextPreference(
                    title = stringResource(MR.strings.pref_library_duplicates),
                    subtitle = stringResource(MR.strings.pref_library_duplicates_summary),
                    onClick = { navigator.push(LibraryDuplicatesScreen()) },
                ),
            ),
        )
    }

    @Composable
    private fun getGlobalUpdateGroup(
        allCategories: List<Category>,
        libraryPreferences: LibraryPreferences,
    ): Preference.PreferenceGroup {
        val context = LocalContext.current

        val autoUpdateIntervalPref = libraryPreferences.autoUpdateInterval
        val autoUpdateCategoriesPref = libraryPreferences.updateCategories
        val autoUpdateCategoriesExcludePref = libraryPreferences.updateCategoriesExclude

        val autoUpdateInterval by autoUpdateIntervalPref.collectAsState()

        // Camino 2: the automatic update respects the saved library view filters —
        // this row names them, so a forgotten filter never leaves the library
        // un-updated in silence. Same rule as the library screen: «solo
        // descargados» forces the downloaded filter to «is».
        val basePreferences = remember { context.appGraph.basePreferences }
        val filterDownloaded by libraryPreferences.filterDownloaded.collectAsState()
        val filterUnread by libraryPreferences.filterUnread.collectAsState()
        val filterStarted by libraryPreferences.filterStarted.collectAsState()
        val filterBookmarked by libraryPreferences.filterBookmarked.collectAsState()
        val filterCompleted by libraryPreferences.filterCompleted.collectAsState()
        val filterUpdateError by libraryPreferences.filterUpdateError.collectAsState()
        val downloadedOnly by basePreferences.downloadedOnly.collectAsState()
        // The «Except <label>» format string is resolved here, in composable
        // scope: stringResource is @Composable and cannot be called inside the
        // plain lambda passed to activeFilterLabels (non-inline).
        val exceptFormat = stringResource(MR.strings.auto_update_filter_except)
        val autoFilterLabels = LibraryUpdateScope.activeFilterLabels(
            LibraryUpdateFilters(
                downloaded = if (downloadedOnly) TriState.ENABLED_IS else filterDownloaded,
                unread = filterUnread,
                started = filterStarted,
                bookmarked = filterBookmarked,
                completed = filterCompleted,
                updateError = filterUpdateError,
            ),
            LibraryFilterLabels(
                downloaded = stringResource(MR.strings.label_downloaded),
                unread = stringResource(MR.strings.action_filter_unread),
                started = stringResource(MR.strings.label_started),
                bookmarked = stringResource(MR.strings.action_filter_bookmarked),
                completed = stringResource(MR.strings.completed),
                updateError = stringResource(MR.strings.action_filter_update_error),
            ),
            except = { exceptFormat.format(it) },
        )

        val included by autoUpdateCategoriesPref.collectAsState()
        val excluded by autoUpdateCategoriesExcludePref.collectAsState()
        var showCategoriesDialog by rememberSaveable { mutableStateOf(false) }
        if (showCategoriesDialog) {
            TriStateListDialog(
                title = stringResource(MR.strings.categories),
                message = stringResource(MR.strings.pref_library_update_categories_details),
                items = allCategories,
                initialChecked = included.mapNotNull { id -> allCategories.find { it.id.toString() == id } },
                // Bajo 23: una categoría presente en ambas preferencias se muestra
                // solo como incluida — antes el diálogo la abría marcada como
                // incluida Y excluida a la vez.
                initialInversed = excluded
                    .filter { it !in included }
                    .mapNotNull { id -> allCategories.find { it.id.toString() == id } },
                itemLabel = { it.visualName },
                onDismissRequest = { showCategoriesDialog = false },
                onValueChanged = { newIncluded, newExcluded ->
                    autoUpdateCategoriesPref.set(newIncluded.map { it.id.toString() }.toSet())
                    autoUpdateCategoriesExcludePref.set(newExcluded.map { it.id.toString() }.toSet())
                    showCategoriesDialog = false
                },
            )
        }

        return Preference.PreferenceGroup(
            title = stringResource(MR.strings.pref_category_library_update),
            preferenceItems = listOf(
                Preference.PreferenceItem.ListPreference(
                    preference = autoUpdateIntervalPref,
                    entries = mapOf(
                        0 to stringResource(MR.strings.update_never),
                        6 to stringResource(MR.strings.update_6hour),
                        12 to stringResource(MR.strings.update_12hour),
                        24 to stringResource(MR.strings.update_24hour),
                        48 to stringResource(MR.strings.update_48hour),
                        72 to stringResource(MR.strings.update_72hour),
                        168 to stringResource(MR.strings.update_weekly),
                    ),
                    title = stringResource(MR.strings.pref_library_update_interval),
                    onValueChanged = {
                        LibraryUpdateWorker.setupTask(context, it)
                        true
                    },
                ),
                Preference.PreferenceItem.TextPreference(
                    title = stringResource(MR.strings.pref_library_update_auto_filters_title),
                    subtitle = if (autoFilterLabels.isEmpty()) {
                        stringResource(MR.strings.pref_library_update_auto_filters_none)
                    } else {
                        stringResource(
                            MR.strings.pref_library_update_auto_filters_active,
                            autoFilterLabels.joinToString(", "),
                        )
                    },
                    visible = autoUpdateInterval > 0,
                ),
                Preference.PreferenceItem.MultiSelectListPreference(
                    preference = libraryPreferences.autoUpdateDeviceRestrictions,
                    entries = mapOf(
                        DEVICE_ONLY_ON_WIFI to stringResource(MR.strings.connected_to_wifi),
                        DEVICE_NETWORK_NOT_METERED to stringResource(MR.strings.network_not_metered),
                        DEVICE_CHARGING to stringResource(MR.strings.charging),
                    ),
                    title = stringResource(MR.strings.pref_library_update_restriction),
                    subtitle = stringResource(MR.strings.restrictions),
                    visible = autoUpdateInterval > 0,
                    onValueChanged = {
                        // Post to event looper to allow the preference to be updated.
                        ContextCompat.getMainExecutor(context).execute {
                            LibraryUpdateWorker.setupTask(context)
                        }
                        true
                    },
                ),
                Preference.PreferenceItem.TextPreference(
                    title = stringResource(MR.strings.categories),
                    subtitle = getCategoriesLabel(
                        allCategories = allCategories,
                        included = included,
                        excluded = excluded,
                    ),
                    // Auditoría E, medio 18: sin categorías cargadas el diálogo
                    // abriría vacío y confirmar guardaría conjuntos vacíos sobre
                    // las preferencias. Hasta que cargan, la fila no abre nada.
                    onClick = { if (allCategories.isNotEmpty()) showCategoriesDialog = true },
                ),
                Preference.PreferenceItem.SwitchPreference(
                    preference = libraryPreferences.autoUpdateMetadata,
                    title = stringResource(MR.strings.pref_library_update_refresh_metadata),
                    subtitle = stringResource(MR.strings.pref_library_update_refresh_metadata_summary),
                ),
                Preference.PreferenceItem.MultiSelectListPreference(
                    preference = libraryPreferences.autoUpdateMangaRestrictions,
                    entries = mapOf(
                        MANGA_HAS_UNREAD to stringResource(MR.strings.pref_update_only_completely_read),
                        MANGA_NON_READ to stringResource(MR.strings.pref_update_only_started),
                        MANGA_NON_COMPLETED to stringResource(MR.strings.pref_update_only_non_completed),
                        MANGA_OUTSIDE_RELEASE_PERIOD to stringResource(MR.strings.pref_update_only_in_release_period),
                    ),
                    title = stringResource(MR.strings.pref_library_update_smart_update),
                ),
                Preference.PreferenceItem.SwitchPreference(
                    preference = libraryPreferences.newShowUpdatesCount,
                    title = stringResource(MR.strings.pref_library_update_show_tab_badge),
                ),
            ),
        )
    }

    @Composable
    private fun getBehaviorGroup(
        libraryPreferences: LibraryPreferences,
    ): Preference.PreferenceGroup {
        return Preference.PreferenceGroup(
            title = stringResource(MR.strings.pref_behavior),
            preferenceItems = listOf(
                Preference.PreferenceItem.ListPreference(
                    preference = libraryPreferences.swipeToStartAction,
                    entries = mapOf(
                        LibraryPreferences.ChapterSwipeAction.Disabled to
                            stringResource(MR.strings.disabled),
                        LibraryPreferences.ChapterSwipeAction.ToggleBookmark to
                            stringResource(MR.strings.action_bookmark),
                        LibraryPreferences.ChapterSwipeAction.ToggleRead to
                            stringResource(MR.strings.action_mark_as_read),
                        LibraryPreferences.ChapterSwipeAction.Download to
                            stringResource(MR.strings.action_download),
                    ),
                    title = stringResource(MR.strings.pref_chapter_swipe_start),
                ),
                Preference.PreferenceItem.ListPreference(
                    preference = libraryPreferences.swipeToEndAction,
                    entries = mapOf(
                        LibraryPreferences.ChapterSwipeAction.Disabled to
                            stringResource(MR.strings.disabled),
                        LibraryPreferences.ChapterSwipeAction.ToggleBookmark to
                            stringResource(MR.strings.action_bookmark),
                        LibraryPreferences.ChapterSwipeAction.ToggleRead to
                            stringResource(MR.strings.action_mark_as_read),
                        LibraryPreferences.ChapterSwipeAction.Download to
                            stringResource(MR.strings.action_download),
                    ),
                    title = stringResource(MR.strings.pref_chapter_swipe_end),
                ),
                Preference.PreferenceItem.MultiSelectListPreference(
                    preference = libraryPreferences.markDuplicateReadChapterAsRead,
                    entries = mapOf(
                        MARK_DUPLICATE_CHAPTER_READ_EXISTING to
                            stringResource(MR.strings.pref_mark_duplicate_read_chapter_read_existing),
                        MARK_DUPLICATE_CHAPTER_READ_NEW to
                            stringResource(MR.strings.pref_mark_duplicate_read_chapter_read_new),
                    ),
                    title = stringResource(MR.strings.pref_mark_duplicate_read_chapter_read),
                ),
                Preference.PreferenceItem.SwitchPreference(
                    preference = libraryPreferences.hideMissingChapters,
                    title = stringResource(MR.strings.pref_hide_missing_chapter_indicators),
                ),
            ),
        )
    }
}
