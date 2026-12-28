package eu.kanade.presentation.more.settings.screen.library

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.util.Screen
import fork.core.genres.GenreCatalog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.manga.interactor.GetFavorites
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.screens.LoadingScreen

/**
 * The library genre catalog (fork.78, the commission of 2026-12-13): a read-only
 * screen in Settings that lists every distinct genre saved across the library
 * titles' sheets, alphabetically, with the distinct total. Which ones and how
 * many — never how often each one repeats. It reads only what is saved locally
 * (no network, no sheet refresh): a title without saved genres simply
 * contributes nothing.
 */
class GenreCatalogScreen : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val viewModel = metroViewModel<GenreCatalogViewModel>()
        val state by viewModel.state.collectAsState()

        when (val s = state) {
            is GenreCatalogViewModel.State.Loading -> LoadingScreen()
            is GenreCatalogViewModel.State.Error -> EmptyScreen(
                message = stringResource(MR.strings.unknown_error),
            )
            is GenreCatalogViewModel.State.Ready -> {
                Scaffold(
                    topBar = { scrollBehavior ->
                        AppBar(
                            title = stringResource(MR.strings.genre_catalog_screen_title),
                            navigateUp = navigator::pop,
                            scrollBehavior = scrollBehavior,
                        )
                    },
                ) { contentPadding ->
                    if (s.genres.isEmpty()) {
                        EmptyScreen(
                            message = if (s.libraryIsEmpty) {
                                stringResource(MR.strings.genre_catalog_empty_library)
                            } else {
                                stringResource(MR.strings.genre_catalog_no_genres)
                            },
                            modifier = Modifier.padding(contentPadding),
                        )
                    } else {
                        Column(modifier = Modifier.padding(contentPadding)) {
                            Text(
                                text = pluralStringResource(
                                    MR.plurals.genre_catalog_total,
                                    count = s.genres.size,
                                    s.genres.size,
                                ),
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                            )
                            LazyColumn {
                                items(s.genres) { genre ->
                                    GenreCatalogRow(genre)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun GenreCatalogRow(genre: String) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = genre,
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class GenreCatalogViewModel(
    private val getFavorites: GetFavorites,
) : ViewModel() {

    val state: StateFlow<GenreCatalogViewModel.State>
        field = MutableStateFlow<GenreCatalogViewModel.State>(State.Loading)

    init {
        // One background read of every library title's saved sheet — the owner's
        // ~2689 titles must never freeze the UI (fork.78 commission), so the
        // read runs off the main thread with the standard loading indicator.
        // Local data only: a title without saved genres contributes nothing,
        // and nothing is ever fetched from a source.
        viewModelScope.launch(Dispatchers.IO) {
            // Auditoría E, medio 17: una lectura fallida dejaba el estado en
            // Loading para siempre (spinner eterno); ahora cae a State.Error.
            try {
                val favorites = getFavorites.await()
                val genres = GenreCatalog.alphabeticalGenres(favorites.map { it.genre })
                state.update {
                    State.Ready(
                        genres = genres,
                        libraryIsEmpty = favorites.isEmpty(),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Failed to load the genre catalog" }
                state.update { State.Error }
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
            val genres: List<String>,
            val libraryIsEmpty: Boolean,
        ) : State
    }
}
