package mihon.feature.migration.list

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import dev.zacsweers.metrox.viewmodel.assistedMetroViewModel
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.ui.browse.migration.search.MigrateSearchScreen
import eu.kanade.tachiyomi.ui.manga.MangaScreen
import eu.kanade.tachiyomi.util.system.toast
import mihon.feature.migration.list.components.MigrationExitDialog
import mihon.feature.migration.list.components.MigrationFailedDialog
import mihon.feature.migration.list.components.MigrationMangaDialog
import mihon.feature.migration.list.components.MigrationOptionsSheet
import mihon.feature.migration.list.components.MigrationProgressDialog
import mihon.feature.migration.list.components.MigrationRunSummaryDialog
import mihon.feature.migration.list.models.MigratingManga
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource

class MigrationListScreen(private val mangaIds: Collection<Long>, private val extraSearchQuery: String?) : Screen() {

    // current → target → rescued-by-description (the P6 rescue in the migration search:
    // a description match lands on the row marked and never joins the bulk run).
    private var matchOverride: Triple<Long, Long, Boolean>? = null

    fun addMatchOverride(current: Long, target: Long, byDescription: Boolean = false) {
        matchOverride = Triple(current, target, byDescription)
    }

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val viewModel =
            assistedMetroViewModel<MigrationListViewModel, MigrationListViewModel.Factory> {
                create(mangaIds = mangaIds, extraSearchQuery = extraSearchQuery)
            }
        val state by viewModel.state.collectAsState()
        val context = LocalContext.current

        // fork.79: the «Ver opciones» sheet of the manual mode — which title's
        // offer is open, null when none. The sheet lives over the list so the
        // owner can compare covers while the rows stay visible. fork.84: the
        // open sheet is held by the ViewModel, not in a remember here, so
        // previewing a candidate (fork.83) and coming back no longer closes it.
        val optionsSheetFor by viewModel.optionsSheetMangaId.collectAsState()
        val sheetItem = optionsSheetFor?.let { mangaId -> state.items.find { it.manga.id == mangaId } }
        val sheetSearchResult = sheetItem?.searchResult?.collectAsState()?.value

        // fork.84: if the row leaves «elige el destino» while its sheet is open
        // (a pick landed through another path, the row was removed), the open
        // sheet is stale — close it instead of showing a dead offer.
        // fork.86 (Bloque B): a RESOLVED row (Success) is the other legitimate
        // sheet host now — its on-demand offer lives over its pick; any other
        // state (searching again, not found, error, row gone) still closes it.
        LaunchedEffect(optionsSheetFor, sheetSearchResult) {
            if (optionsSheetFor != null &&
                sheetSearchResult !is MigratingManga.SearchResult.ChooseDestination &&
                sheetSearchResult !is MigratingManga.SearchResult.Success
            ) {
                viewModel.closeOptionsSheet()
            }
        }

        LaunchedEffect(matchOverride) {
            val (current, target, byDescription) = matchOverride ?: return@LaunchedEffect
            viewModel.useMangaForMigration(
                current = current,
                target = target,
                byDescription = byDescription,
                onMissingChapters = {
                    context.toast(MR.strings.migrationListScreen_matchWithoutChapterToast, Toast.LENGTH_LONG)
                },
            )
            matchOverride = null
        }

        LaunchedEffect(viewModel) {
            viewModel.navigateBackEvent.collect {
                navigator.pop()
            }
        }

        // A failed single-item migration keeps its row (as a retryable Error state) and
        // surfaces a toast instead of silently looking like a success.
        LaunchedEffect(viewModel) {
            viewModel.singleMigrationFailedEvent.collect {
                context.toast(MR.strings.migration_error_generic, Toast.LENGTH_LONG)
            }
        }
        val shareSelectionReportTitle = stringResource(MR.strings.migrationListScreen_shareSelectionReportLabel)
        val shareUnresponsiveReportTitle = stringResource(MR.strings.migrationListScreen_shareUnresponsiveReportLabel)
        val shareEngineReportTitle = stringResource(MR.strings.migrationListScreen_shareEngineReportLabel)
        MigrationListScreenContent(
            items = state.items,
            migrationComplete = state.migrationComplete,
            finishedCount = state.finishedCount,
            noEligibleSources = state.noEligibleSources,
            selectionReportReady = state.selectionReportReady,
            onShareSelectionReport = {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "MihonFix — registro de selección")
                    putExtra(Intent.EXTRA_TEXT, viewModel.buildSelectionReport())
                }
                runCatching {
                    context.startActivity(Intent.createChooser(send, shareSelectionReportTitle))
                }
            },
            unresponsiveReportReady = state.unresponsiveReportReady,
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
            engineReportReady = state.engineReportReady,
            onShareEngineReport = {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "MihonFix — registro del motor (migrar varios)")
                    putExtra(Intent.EXTRA_TEXT, viewModel.buildRunEngineReport())
                }
                runCatching {
                    context.startActivity(Intent.createChooser(send, shareEngineReportTitle))
                }
            },
            onItemClick = {
                navigator.push(MangaScreen(it.id, true))
            },
            onSearchManually = { migrationItem ->
                navigator push MigrateSearchScreen(migrationItem.manga.id)
            },
            onSkip = { viewModel.removeManga(it) },
            onMigrate = { viewModel.migrateNow(mangaId = it, replace = true) },
            onCopy = { viewModel.migrateNow(mangaId = it, replace = false) },
            onRetry = { viewModel.retrySearch(it) },
            onSearchByDescription = viewModel::searchByDescription,
            onViewOptions = viewModel::viewOptions,
            onChooseOption = viewModel::chooseOption,
            openMigrationDialog = viewModel::showMigrateDialog,
        )

        // fork.79: the manual mode's offer sheet. The options were ordered by
        // ManualSelectionPolicy when the row resolved (the automatic pick first);
        // choosing one lands it on the row as a manual pick and closes the sheet.
        optionsSheetFor?.let { mangaId ->
            val options = sheetItem?.options?.collectAsState()?.value.orEmpty()
            if (options.isNotEmpty()) {
                // fork.86 (Bloque B): on a resolved row the sheet marks the
                // pick the row already holds, when the on-demand collection
                // found it again (same source and URL). Null in «elige el
                // destino», where nothing is picked yet.
                val currentPick = sheetSearchResult as? MigratingManga.SearchResult.Success
                MigrationOptionsSheet(
                    onDismissRequest = viewModel::closeOptionsSheet,
                    options = options,
                    autoPickUrl = viewModel.autoPickUrl(mangaId),
                    currentPickSource = currentPick?.manga?.source,
                    currentPickUrl = currentPick?.manga?.url,
                    onChoose = { optionSourceId, optionUrl ->
                        viewModel.chooseOption(mangaId, optionSourceId, optionUrl)
                        viewModel.closeOptionsSheet()
                    },
                    onPreview = { candidateId ->
                        navigator.push(MangaScreen(candidateId, true))
                    },
                )
            }
        }

        when (val dialog = state.dialog) {
            is MigrationListViewModel.Dialog.Migrate -> {
                MigrationMangaDialog(
                    onDismissRequest = viewModel::dismissDialog,
                    copy = dialog.copy,
                    migratingCount = dialog.migratingCount,
                    nonExactCount = dialog.nonExactCount,
                    skippedCount = dialog.skippedCount,
                    runLog = state.runLog,
                    onMigrate = { includeNonExact ->
                        if (dialog.copy) {
                            viewModel.copyMangas(includeNonExact)
                        } else {
                            viewModel.migrateMangas(includeNonExact)
                        }
                    },
                )
            }
            is MigrationListViewModel.Dialog.Progress -> {
                MigrationProgressDialog(
                    progress = dialog.progress,
                    exitMigration = viewModel::cancelMigrate,
                    resolvedCount = state.finishedCount,
                    pendingCount = state.items.size - state.finishedCount,
                )
            }
            is MigrationListViewModel.Dialog.MigrateFailed -> {
                MigrationFailedDialog(
                    failedCount = dialog.failedCount,
                    totalCount = dialog.totalCount,
                    onDismissRequest = viewModel::dismissDialog,
                )
            }
            is MigrationListViewModel.Dialog.RunSummary -> {
                MigrationRunSummaryDialog(
                    entries = dialog.entries,
                    onDismissRequest = viewModel::dismissDialog,
                )
            }
            MigrationListViewModel.Dialog.Exit -> {
                MigrationExitDialog(
                    onDismissRequest = viewModel::dismissDialog,
                    exitMigration = navigator::pop,
                )
            }
            null -> Unit
        }

        BackHandler(true) {
            viewModel.showExitDialog()
        }
    }
}
