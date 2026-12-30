package eu.kanade.tachiyomi.ui.browse.extension

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.presentation.browse.ExtensionFilterScreen
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.flow.collectLatest
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.screens.LoadingScreen

class ExtensionFilterScreen : Screen() {

    @Composable
    override fun Content() {
        val context = LocalContext.current
        val navigator = LocalNavigator.currentOrThrow
        val viewModel = metroViewModel<ExtensionFilterViewModel>()
        val state by viewModel.state.collectAsStateWithLifecycle()

        // Collector mounted before any early return, so a failure event is never stranded
        LaunchedEffect(Unit) {
            viewModel.events.collectLatest {
                when (it) {
                    ExtensionFilterEvent.FailedFetchingLanguages -> {
                        context.toast(context.stringResource(MR.strings.internal_error))
                    }
                }
            }
        }

        when (val currentState = state) {
            ExtensionFilterState.Loading -> LoadingScreen()
            ExtensionFilterState.Error -> EmptyScreen(MR.strings.internal_error)
            is ExtensionFilterState.Success -> ExtensionFilterScreen(
                navigateUp = navigator::pop,
                state = currentState,
                onClickToggle = viewModel::toggle,
            )
        }
    }
}
