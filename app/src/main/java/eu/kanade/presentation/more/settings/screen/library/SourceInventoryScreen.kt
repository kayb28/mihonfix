package eu.kanade.presentation.more.settings.screen.library

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.util.Screen
import fork.core.sources.SourceInventory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.source.repository.SourceRepository
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.screens.LoadingScreen

/**
 * The installed-source inventory (the commission of 2026-12-13): the owner
 * counted 406 sources by package prefix while a bulk-disable sheet offered
 * 1452 — the real number was unknown. This read-only screen reports what the
 * app itself holds: installed sources, active sources (language enabled and
 * not individually disabled — the same rule as the enabled-sources list), and
 * the split by language. Local data only; nothing is fetched and nothing is
 * toggled from here.
 */
class SourceInventoryScreen : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val viewModel = metroViewModel<SourceInventoryViewModel>()
        val state by viewModel.state.collectAsState()

        when (val s = state) {
            is SourceInventoryViewModel.State.Loading -> LoadingScreen()
            is SourceInventoryViewModel.State.Error -> EmptyScreen(
                message = stringResource(MR.strings.unknown_error),
            )
            is SourceInventoryViewModel.State.Ready -> {
                Scaffold(
                    topBar = { scrollBehavior ->
                        AppBar(
                            title = stringResource(MR.strings.source_inventory_screen_title),
                            navigateUp = navigator::pop,
                            scrollBehavior = scrollBehavior,
                        )
                    },
                ) { contentPadding ->
                    if (s.report.installed == 0) {
                        EmptyScreen(
                            message = stringResource(MR.strings.source_inventory_empty),
                            modifier = Modifier.padding(contentPadding),
                        )
                    } else {
                        Column(modifier = Modifier.padding(contentPadding)) {
                            Text(
                                text = stringResource(
                                    MR.strings.source_inventory_summary,
                                    s.report.installed,
                                    s.report.active,
                                ),
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                            )
                            LazyColumn {
                                items(s.report.byLanguage) { row ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 8.dp),
                                    ) {
                                        Text(
                                            text = row.lang.uppercase(),
                                            style = MaterialTheme.typography.bodyLarge,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            text = stringResource(
                                                MR.strings.source_inventory_language_counts,
                                                row.installed,
                                                row.active,
                                            ),
                                            style = MaterialTheme.typography.bodyMedium,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class SourceInventoryViewModel(
    private val sourceRepository: SourceRepository,
    private val sourcePreferences: SourcePreferences,
) : ViewModel() {

    val state: StateFlow<SourceInventoryViewModel.State>
        field = MutableStateFlow<SourceInventoryViewModel.State>(State.Loading)

    init {
        viewModelScope.launch(Dispatchers.IO) {
            // Auditoría E, medio 17: una lectura fallida dejaba el estado en
            // Loading para siempre (spinner eterno); ahora cae a State.Error.
            try {
                val sources = sourceRepository.getOnlineSources().first()
                val report = SourceInventory.summarize(
                    sources = sources.map {
                        SourceInventory.SourceFact(
                            id = it.id.toString(),
                            lang = it.lang,
                            isStub = it.isStub,
                        )
                    },
                    enabledLanguages = sourcePreferences.enabledLanguages.get(),
                    disabledSourceIds = sourcePreferences.disabledSources.get(),
                )
                state.update { State.Ready(report) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Failed to load the source inventory" }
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
            val report: SourceInventory.Report,
        ) : State
    }
}
