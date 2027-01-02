package eu.kanade.presentation.more.settings.screen.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.domain.manga.interactor.UpdateManga
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.manga.components.MangaCover
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.data.cache.CoverCache
import eu.kanade.tachiyomi.ui.manga.MangaScreen
import fork.core.library.LibraryDuplicatesPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.chapter.interactor.GetChapterSummaryByMangaId
import tachiyomi.domain.manga.interactor.GetFavorites
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.screens.LoadingScreen
import tachiyomi.source.local.isLocal

/**
 * The library duplicates screen (fork.80, the commission of 2026-12-13): a
 * read-only report in Settings that walks the saved favourites — NO network —
 * and groups the titles that are probably the same work saved twice
 * ([LibraryDuplicatesPolicy]: linguistic normalization + the three signals
 * in strength order). What each group shows: cover, the title as saved,
 * source and chapter total of each copy; a button removes a copy from the
 * library — ALWAYS with a confirmation dialog; nothing is ever deleted
 * without the owner's touch. The total of groups opens the report.
 */
class LibraryDuplicatesScreen : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val viewModel = metroViewModel<LibraryDuplicatesViewModel>()
        val state by viewModel.state.collectAsState()

        when (val s = state) {
            is LibraryDuplicatesViewModel.State.Loading -> LoadingScreen()
            is LibraryDuplicatesViewModel.State.Error -> EmptyScreen(
                message = stringResource(MR.strings.unknown_error),
            )
            is LibraryDuplicatesViewModel.State.Ready -> {
                Scaffold(
                    topBar = { scrollBehavior ->
                        AppBar(
                            title = stringResource(MR.strings.library_duplicates_screen_title),
                            navigateUp = navigator::pop,
                            scrollBehavior = scrollBehavior,
                        )
                    },
                ) { contentPadding ->
                    if (s.groups.isEmpty()) {
                        EmptyScreen(
                            message = if (s.libraryIsEmpty) {
                                stringResource(MR.strings.library_duplicates_empty_library)
                            } else {
                                stringResource(MR.strings.library_duplicates_no_duplicates)
                            },
                            modifier = Modifier.padding(contentPadding),
                        )
                    } else {
                        Column(modifier = Modifier.padding(contentPadding)) {
                            Text(
                                text = pluralStringResource(
                                    MR.plurals.library_duplicates_total,
                                    count = s.groups.size,
                                    s.groups.size,
                                ),
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                            )
                            LazyColumn {
                                items(s.groups, key = { it.key }) { group ->
                                    DuplicateGroupRow(
                                        group = group,
                                        sourceNames = s.sourceNames,
                                        rowsById = s.rowsById,
                                        onRemove = { manga ->
                                            viewModel.removeFromLibrary(manga)
                                        },
                                        onViewSheet = { manga ->
                                            navigator.push(MangaScreen(manga.id))
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * One duplicate group: the signal label («confirmed», «same title,
     * verify»…), then every copy with its cover, the title as saved, the
     * source name and the chapter total — and the removal button behind a
     * confirmation, never a direct delete (the commission's strict rule).
     */
    @Composable
    private fun DuplicateGroupRow(
        group: LibraryDuplicatesPolicy.Group,
        sourceNames: Map<Long, String>,
        rowsById: Map<Long, Manga>,
        onRemove: (Manga) -> Unit,
        onViewSheet: (Manga) -> Unit,
    ) {
        var confirmFor by remember { mutableStateOf<Manga?>(null) }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = when (group.signal) {
                    LibraryDuplicatesPolicy.Signal.DESCRIPTION ->
                        stringResource(MR.strings.library_duplicates_signal_description)
                    LibraryDuplicatesPolicy.Signal.SAME_SOURCE_TITLE ->
                        stringResource(MR.strings.library_duplicates_signal_source_title)
                    LibraryDuplicatesPolicy.Signal.TITLE ->
                        stringResource(MR.strings.library_duplicates_signal_title)
                },
                style = MaterialTheme.typography.titleSmall,
                color = if (group.needsVerification) {
                    MaterialTheme.colorScheme.tertiary
                } else {
                    MaterialTheme.colorScheme.secondary
                },
            )
            group.entries.forEach { entry ->
                val manga = rowsById[entry.mangaId] ?: return@forEach
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(
                            onClickLabel = stringResource(MR.strings.library_duplicates_remove_title),
                            role = Role.Button,
                        ) { confirmFor = manga }
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // fork.81 correction 3: the row no longer ONLY offers removal —
                    // «Ver ficha» opens the title's sheet so the owner can decide
                    // BEFORE removing anything (the removal stays behind its dialog).
                    MangaCover.Book(
                        data = manga.thumbnailUrl,
                        modifier = Modifier.width(40.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = manga.title,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = sourceNames[entry.sourceId]
                                ?: stringResource(MR.strings.library_duplicates_unknown_source),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        // «mismo título, verificar»: the short description so the
                        // owner can tell two works apart under one name.
                        if (group.needsVerification) {
                            Text(
                                text = manga.description.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Text(
                        text = stringResource(
                            MR.strings.library_duplicates_chapters_label,
                            entry.chapterCount,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(
                        onClick = { onViewSheet(manga) },
                    ) {
                        Text(stringResource(MR.strings.library_duplicates_view_sheet))
                    }
                }
            }
        }

        // The removal confirmation: nothing is deleted without the owner's
        // touch AND an explicit confirm — the commission's strict rule.
        confirmFor?.let { manga ->
            AlertDialog(
                onDismissRequest = { confirmFor = null },
                title = { Text(stringResource(MR.strings.library_duplicates_remove_title)) },
                text = {
                    Text(
                        stringResource(
                            MR.strings.library_duplicates_remove_text,
                            manga.title,
                            sourceNames[manga.source]
                                ?: stringResource(MR.strings.library_duplicates_unknown_source),
                        ),
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            confirmFor = null
                            onRemove(manga)
                        },
                    ) {
                        Text(
                            stringResource(MR.strings.library_duplicates_remove_confirm),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                },
                dismissButton = {
                    TextButton(onClick = { confirmFor = null }) {
                        Text(stringResource(MR.strings.action_cancel))
                    }
                },
            )
        }
    }
}

/**
 * The ViewModel maps the policy's read-only entries back to the library rows
 * (covers, descriptions, chapter counts) and performs the ONLY write of this
 * screen: remove a copy from the library, after the owner confirmed.
 */
@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class LibraryDuplicatesViewModel(
    private val getFavorites: GetFavorites,
    private val getChapterSummaryByMangaId: GetChapterSummaryByMangaId,
    private val updateManga: UpdateManga,
    private val coverCache: CoverCache,
    private val sourceManager: SourceManager,
) : ViewModel() {

    val state: StateFlow<State>
        field = MutableStateFlow<State>(State.Loading)

    init {
        // One background read of the whole library — the owner's ~2689 titles
        // never freeze the UI (same discipline as fork.78's genre catalog),
        // and NO network: only the saved sheets are read.
        viewModelScope.launch(Dispatchers.IO) {
            // Auditoría E, medio 17: una lectura fallida dejaba el estado en
            // Loading para siempre (spinner eterno); ahora cae a State.Error.
            try {
                val favorites = getFavorites.await()
                val groups = LibraryDuplicatesPolicy.groups(
                    favorites.map { manga ->
                        LibraryDuplicatesPolicy.Entry(
                            mangaId = manga.id,
                            title = manga.title,
                            sourceId = manga.source,
                            description = manga.description,
                            chapterCount = getChapterSummaryByMangaId.await(manga.id).chapterCount.toInt(),
                        )
                    },
                )
                state.update {
                    State.Ready(
                        groups = groups,
                        libraryIsEmpty = favorites.isEmpty(),
                        rowsById = favorites.associateBy { it.id },
                        sourceNames = favorites
                            .map { it.source }
                            .distinct()
                            .associateWith { sourceId -> sourceManager.getOrStub(sourceId).name },
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Failed to load the library duplicates report" }
                state.update { State.Error }
            }
        }
    }

    /**
     * The single write of the screen, ALWAYS called after the owner confirmed
     * the dialog: the copy leaves the library (favorite = false, favoriteAt
     * nulled — the same write the manga screen uses) and its covers leave the
     * cache. Chapters and progress stay on the database — removing a copy
     * never touches the OTHER copies of the group.
     */
    fun removeFromLibrary(manga: Manga) {
        viewModelScope.launch(Dispatchers.IO) {
            if (updateManga.awaitUpdateFavorite(manga.id, false)) {
                if (!manga.isLocal()) {
                    coverCache.deleteFromCache(manga, true)
                }
                // Auditoría E, medio 17: la copia retirada desaparece del informe
                // al momento — antes el State no se tocaba y la copia seguía
                // visible (y re-borrable) hasta salir y volver a entrar. Un grupo
                // que queda con una sola copia ya no es un duplicado y sale.
                state.update { current ->
                    if (current !is State.Ready) return@update current
                    val groups = current.groups
                        .map { group -> group.copy(entries = group.entries.filterNot { it.mangaId == manga.id }) }
                        .filter { it.entries.size > 1 }
                    current.copy(
                        groups = groups,
                        rowsById = current.rowsById - manga.id,
                    )
                }
            }
        }
    }

    sealed interface State {

        @Immutable
        data object Loading : State

        @Immutable
        data object Error : State

        @Immutable
        data class Ready(
            val groups: List<LibraryDuplicatesPolicy.Group>,
            val libraryIsEmpty: Boolean,
            /** mangaId -> the library row, for the group rows' covers and descriptions. */
            val rowsById: Map<Long, Manga>,
            /** sourceId -> display name. */
            val sourceNames: Map<Long, String>,
        ) : State
    }
}
