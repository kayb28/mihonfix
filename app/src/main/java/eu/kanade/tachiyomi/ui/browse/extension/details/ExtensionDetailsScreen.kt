package eu.kanade.tachiyomi.ui.browse.extension.details

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import dev.zacsweers.metrox.viewmodel.assistedMetroViewModel
import eu.kanade.presentation.browse.ExtensionDetailsScreen
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.util.system.toast
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.screens.LoadingScreen

data class ExtensionDetailsScreen(
    private val pkgName: String,
) : Screen() {

    @Composable
    override fun Content() {
        val viewModel =
            assistedMetroViewModel<ExtensionDetailsViewModel, ExtensionDetailsViewModel.Factory> {
                create(pkgName = pkgName)
            }
        val state by viewModel.state.collectAsStateWithLifecycle()

        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current

        when (val state = state) {
            ExtensionDetailsViewModel.State.Loading -> LoadingScreen()
            ExtensionDetailsViewModel.State.Uninstalled -> {
                LaunchedEffect(Unit) { navigator.pop() }
                EmptyScreen(MR.strings.empty_screen)
            }
            is ExtensionDetailsViewModel.State.Success -> {
                LaunchedEffect(state.sourcesFailed) {
                    if (state.sourcesFailed) context.toast(MR.strings.internal_error)
                }
                // Fallo G (T-G, G1): the section's rows, from the SAME store as the
                // sources tab's "Editar dominio" entry (G2). Re-computed per state
                // emission; re-entering the screen refreshes the listed rules.
                val domainRefresh by viewModel.domainRefreshCount.collectAsStateWithLifecycle()
                val domainRows = remember(state, domainRefresh) { viewModel.domainRows(state.sources) }
                ExtensionDetailsScreen(
                    navigateUp = navigator::pop,
                    state = state,
                    onClickSourcePreferences = { navigator.push(SourcePreferencesScreen(it)) },
                    onClickEnableAll = { viewModel.toggleSources(true) },
                    onClickDisableAll = { viewModel.toggleSources(false) },
                    onClickClearCookies = viewModel::clearCookies,
                    onClickUninstall = viewModel::uninstallExtension,
                    onClickSource = viewModel::toggleSource,
                    onClickIncognito = viewModel::toggleIncognito,
                    domainRows = domainRows,
                    // A row carries the source id; resolve it back to the extension's
                    // source item the dialog state expects.
                    onClickEditDomain = { row ->
                        state.sources.firstOrNull { it.source.id == row.sourceId }
                            ?.let(viewModel::showEditDomainDialog)
                    },
                )
            }
        }

        // Fallo G (T-G, G1): the SAME "Editar dominio" dialog the sources tab uses
        // (SourceEditDomainDialog), backed by the same store (G2: no duplicate impl).
        val editDomainState by viewModel.editDomainState.collectAsStateWithLifecycle()
        editDomainState?.host?.let { host ->
            eu.kanade.presentation.browse.SourceEditDomainDialog(
                currentHost = host,
                activeRule = viewModel.activeDomainRule(host),
                onDismissRequest = viewModel::closeEditDomainDialog,
                onSave = { toHost ->
                    if (viewModel.saveDomainRule(host, toHost)) {
                        viewModel.closeEditDomainDialog()
                    } else {
                        context.toast(MR.strings.internal_error)
                    }
                },
                onDelete = {
                    viewModel.deleteDomainRule(host)
                    viewModel.closeEditDomainDialog()
                },
            )
        }
    }
}
