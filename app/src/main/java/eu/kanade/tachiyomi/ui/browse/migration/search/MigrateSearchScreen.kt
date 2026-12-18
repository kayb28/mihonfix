package eu.kanade.tachiyomi.ui.browse.migration.search

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import dev.zacsweers.metrox.viewmodel.assistedMetroViewModel
import eu.kanade.presentation.browse.MigrateSearchScreen
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.SearchViewModel
import eu.kanade.tachiyomi.ui.manga.MangaScreen
import mihon.feature.migration.dialog.MigrateMangaDialog
import mihon.feature.migration.list.MigrationListScreen
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource

class MigrateSearchScreen(private val mangaId: Long) : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current

        val viewModel =
            assistedMetroViewModel<MigrateSearchViewModel, MigrateSearchViewModel.Factory> { create(mangaId = mangaId) }
        val state by viewModel.state.collectAsState()

        // Returning from a source's own screen: if that source was left
        // unresolved (error or no titles), re-run it so a retry the user did
        // in there lands in this list instead of dying on the other screen.
        LaunchedEffect(navigator.lastItem) {
            if (navigator.lastItem === this@MigrateSearchScreen) {
                viewModel.refreshVisitedSource()
            }
        }

        val context = LocalContext.current
        val shareUnresponsiveReportTitle = stringResource(MR.strings.share_unresponsive_report_label)
        MigrateSearchScreen(
            state = state,
            fromSourceId = state.from?.source,
            navigateUp = navigator::pop,
            onChangeSearchQuery = viewModel::updateSearchQuery,
            onSearch = { viewModel.search() },
            getManga = { viewModel.getManga(it) },
            onChangeSearchFilter = viewModel::setSourceFilter,
            onToggleResults = viewModel::toggleFilterResults,
            onShareUnresponsiveReport = {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "MihonFix — fuentes que no respondieron")
                    putExtra(Intent.EXTRA_TEXT, viewModel.buildUnresponsiveReport())
                }
                runCatching {
                    context.startActivity(Intent.createChooser(send, shareUnresponsiveReportTitle))
                }
            },
            onClickSource = {
                viewModel.noteSourceVisit(it.id)
                navigator.push(MigrateSourceSearchScreen(state.from!!, it.id, state.searchQuery))
            },
            onClickItem = { manga, rescuedByDescription ->
                val migrateListScreen = navigator.items
                    .filterIsInstance<MigrationListScreen>()
                    .lastOrNull()

                if (migrateListScreen == null) {
                    viewModel.setMigrateDialog(mangaId, manga)
                } else {
                    // The rescued-by-description mark travels with the pick: the row will
                    // show it («coincidencia por descripción») and it will never join the
                    // bulk run — the owner migrates it only from its own row.
                    migrateListScreen.addMatchOverride(
                        current = mangaId,
                        target = manga.id,
                        byDescription = rescuedByDescription,
                    )
                    navigator.popUntil { screen -> screen is MigrationListScreen }
                }
            },
            onLongClickItem = { navigator.push(MangaScreen(it.id, true)) },
            onShareEngineReport = {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "MihonFix — registro del motor (migrar uno)")
                    putExtra(Intent.EXTRA_TEXT, viewModel.buildRunEngineReport())
                }
                runCatching { context.startActivity(Intent.createChooser(send, null)) }
            },
        )

        when (val dialog = state.dialog) {
            is SearchViewModel.Dialog.Migrate -> {
                MigrateMangaDialog(
                    current = dialog.current,
                    target = dialog.target,
                    // Initiated from the context of [dialog.current] so we show [dialog.target].
                    onClickTitle = { navigator.push(MangaScreen(dialog.target.id, true)) },
                    onDismissRequest = { viewModel.clearDialog() },
                    onComplete = {
                        if (navigator.lastItem is MangaScreen) {
                            val lastItem = navigator.lastItem
                            navigator.popUntil { navigator.items.contains(lastItem) }
                            navigator.push(MangaScreen(dialog.target.id))
                        } else {
                            navigator.replace(MangaScreen(dialog.target.id))
                        }
                    },
                )
            }
            else -> {}
        }
    }
}
