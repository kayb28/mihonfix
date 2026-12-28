package mihon.feature.migration.repair

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.manga.components.BaseMangaListItem
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.ui.browse.migration.search.MigrateSearchScreen
import fork.core.repair.RepairFailureKind
import fork.core.repair.RepairFailureReason
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.BugReport
import mihon.icons.materialsymbols.rounded.Check
import mihon.icons.materialsymbols.rounded.DoneAll
import mihon.icons.materialsymbols.rounded.Refresh
import mihon.icons.materialsymbols.rounded.Search
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.FastScrollLazyColumn
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.screens.LoadingScreen

class RepairLinksScreen : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val viewModel = metroViewModel<RepairLinksViewModel>()
        val state by viewModel.state.collectAsStateWithLifecycle()
        var showRepairAllDialog by rememberSaveable { mutableStateOf(false) }
        var repairLimit by rememberSaveable { mutableStateOf<Int?>(null) }
        var showExitDialog by rememberSaveable { mutableStateOf(false) }
        var reportPreview by remember { mutableStateOf<String?>(null) }

        if (state.isLoading) {
            LoadingScreen()
            return
        }

        Scaffold(
            topBar = {
                AppBar(
                    title = stringResource(MR.strings.repair_links_title),
                    navigateUp = {
                        // Bajo 17: leaving mid-migration/simulation warns first.
                        if (state.isMigrating || state.isSimulating) {
                            showExitDialog = true
                        } else {
                            navigator.pop()
                        }
                    },
                )
            },
        ) { paddingValues ->
            if (state.items.isEmpty() && !state.isSimulating && !state.isMigrating) {
                EmptyScreen(
                    message = stringResource(MR.strings.update_errors_empty),
                    modifier = Modifier.padding(paddingValues),
                )
                return@Scaffold
            }

            FastScrollLazyColumn(
                contentPadding = paddingValues,
                modifier = Modifier.fillMaxSize(),
            ) {
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(MaterialTheme.padding.medium),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        ),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(MaterialTheme.padding.medium),
                            verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                        ) {
                            Text(
                                text = stringResource(MR.strings.repair_links_simulation_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = stringResource(MR.strings.repair_links_simulation_desc),
                                style = MaterialTheme.typography.bodySmall,
                            )

                            if (state.isSimulating || state.isMigrating) {
                                val progress = if (state.progressTotal > 0) {
                                    (state.progressCurrent.toFloat() / state.progressTotal.toFloat()).coerceIn(0f, 1f)
                                } else {
                                    0f
                                }
                                LinearProgressIndicator(
                                    progress = { progress },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp),
                                )
                                Text(
                                    text = stringResource(
                                        MR.strings.repair_links_running,
                                        state.progressCurrent,
                                        state.progressTotal,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            } else {
                                Text(
                                    text = stringResource(
                                        MR.strings.repair_links_summary,
                                        state.repairedCount,
                                        state.pendingReviewCount,
                                        state.noMatchCount,
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }

                            if (state.crossSourceCount > 0 && !state.isSimulating && !state.isMigrating) {
                                Text(
                                    text = stringResource(
                                        MR.strings.repair_links_cross_source_summary,
                                        state.crossSourceCount,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.tertiary,
                                )
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                            ) {
                                if (state.matchFoundCount > 0 && !state.isMigrating && !state.isSimulating) {
                                    FilledTonalButton(
                                        onClick = {
                                            repairLimit = 10
                                            showRepairAllDialog = true
                                        },
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Text(text = stringResource(MR.strings.repair_links_action_repair_10))
                                    }
                                    Button(
                                        onClick = {
                                            repairLimit = null
                                            showRepairAllDialog = true
                                        },
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Icon(
                                            imageVector = MaterialSymbols.Rounded.DoneAll,
                                            contentDescription = null,
                                            modifier = Modifier.padding(end = 4.dp),
                                        )
                                        Text(text = stringResource(MR.strings.repair_links_action_repair_all))
                                    }
                                } else if (!state.isSimulating && !state.isMigrating) {
                                    OutlinedButton(
                                        onClick = { viewModel.startSimulation() },
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Icon(
                                            imageVector = MaterialSymbols.Rounded.Refresh,
                                            contentDescription = null,
                                            modifier = Modifier.padding(end = 4.dp),
                                        )
                                        Text(text = stringResource(MR.strings.repair_links_action_simulate))
                                    }
                                }
                            }
                        }
                    }
                }

                state.groups.forEach { group ->
                    item(key = "header_${group.sourceId}") {
                        Text(
                            text = stringResource(
                                MR.strings.repair_links_source_header,
                                group.sourceName,
                                group.items.size,
                            ),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(
                                start = MaterialTheme.padding.medium,
                                end = MaterialTheme.padding.medium,
                                top = MaterialTheme.padding.medium,
                                bottom = MaterialTheme.padding.small,
                            ),
                        )
                    }

                    items(
                        items = group.items,
                        key = { "repair_${it.currentManga.id}" },
                    ) { item ->
                        BaseMangaListItem(
                            manga = item.currentManga,
                            content = {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(start = MaterialTheme.padding.medium),
                                ) {
                                    Text(
                                        text = item.currentManga.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    when (item.status) {
                                        ProposedRepair.Status.SIMULATING -> {
                                            Text(
                                                text = "...",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.outline,
                                            )
                                        }
                                        ProposedRepair.Status.MATCH_FOUND -> {
                                            // Show the candidate's title (not its raw URL) and, for
                                            // fuzzy picks, the confidence percent so the user can tell
                                            // a 92% near-match from a 43% guess before hitting Repair.
                                            val title = item.proposedManga?.title.orEmpty()
                                            val suffix = if (!item.isExactMatch && item.matchScore != null) {
                                                " (${
                                                    stringResource(
                                                        MR.strings.repair_links_fuzzy_match_label,
                                                    )
                                                } ${(item.matchScore * 100).toInt()}%)"
                                            } else if (item.isExactMatch) {
                                                " (${
                                                    stringResource(
                                                        MR.strings.repair_links_exact_match_label,
                                                    )
                                                })"
                                            } else {
                                                ""
                                            }
                                            Text(
                                                text = "→ $title$suffix",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.primary,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        ProposedRepair.Status.CROSS_SOURCE_MATCH -> {
                                            // Same-source exact matches are auto-repaired; these came
                                            // from a DIFFERENT source (secondary resolver), so the user
                                            // sees where the match lives and confirms each one.
                                            val title = item.proposedManga?.title.orEmpty()
                                            val label = stringResource(
                                                MR.strings.repair_links_cross_source_label,
                                                item.targetSourceName.orEmpty(),
                                            )
                                            val extra = if (item.crossSourceExtraMatches > 0) {
                                                " " + stringResource(
                                                    MR.strings.repair_links_cross_source_extra,
                                                    item.crossSourceExtraMatches,
                                                )
                                            } else {
                                                ""
                                            }
                                            Text(
                                                text = "→ $title ($label$extra)",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.tertiary,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        ProposedRepair.Status.REPAIRED -> {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(
                                                    imageVector = MaterialSymbols.Rounded.Check,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.padding(end = 4.dp),
                                                )
                                                Text(
                                                    text = stringResource(MR.strings.repair_links_status_repaired),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.primary,
                                                )
                                            }
                                        }
                                        ProposedRepair.Status.NEEDS_REVIEW -> {
                                            Text(
                                                text = "${stringResource(
                                                    MR.strings.repair_links_status_pending,
                                                )}${item.reason?.let {
                                                    " ($it)"
                                                } ?: ""}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.error,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        ProposedRepair.Status.NO_MATCH -> {
                                            Text(
                                                text = stringResource(MR.strings.repair_links_status_no_match),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.outline,
                                            )
                                        }
                                        ProposedRepair.Status.SEARCH_ERROR -> {
                                            Text(
                                                text = stringResource(MR.strings.repair_links_status_search_error),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.error,
                                            )
                                            // Fila «mostrar el MOTIVO del fallo»: the classified
                                            // reason + source(s) + technical message under the label.
                                            FailureReasonDetails(item)
                                        }
                                        ProposedRepair.Status.FAILED -> {
                                            Text(
                                                text = stringResource(MR.strings.repair_links_status_failed),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.error,
                                            )
                                            FailureReasonDetails(item)
                                        }
                                    }
                                }
                            },
                            actions = {
                                if (item.status == ProposedRepair.Status.CROSS_SOURCE_MATCH ||
                                    item.status == ProposedRepair.Status.NEEDS_REVIEW ||
                                    item.status == ProposedRepair.Status.NO_MATCH ||
                                    item.status == ProposedRepair.Status.SEARCH_ERROR ||
                                    item.status == ProposedRepair.Status.FAILED
                                ) {
                                    if (item.status == ProposedRepair.Status.CROSS_SOURCE_MATCH ||
                                        (
                                            item.status == ProposedRepair.Status.NEEDS_REVIEW &&
                                                item.proposedManga != null
                                            )
                                    ) {
                                        // Cross-source migration is never automatic (bulk repair only
                                        // takes same-source exact matches): the user confirms each one.
                                        FilledTonalButton(
                                            onClick = { viewModel.repairSingle(item.currentManga.id) },
                                            modifier = Modifier.padding(start = MaterialTheme.padding.small),
                                        ) {
                                            Text(
                                                text = stringResource(MR.strings.repair_links_action_repair_item),
                                                style = MaterialTheme.typography.labelSmall,
                                            )
                                        }
                                    }
                                    if (item.status == ProposedRepair.Status.SEARCH_ERROR ||
                                        item.status == ProposedRepair.Status.FAILED ||
                                        item.status == ProposedRepair.Status.NEEDS_REVIEW
                                    ) {
                                        // The pass failed (network, source down): re-running it may
                                        // simply succeed, so retry comes before the manual search.
                                        OutlinedButton(
                                            onClick = { viewModel.retrySearch(item.currentManga.id) },
                                            modifier = Modifier.padding(start = MaterialTheme.padding.small),
                                        ) {
                                            Icon(
                                                imageVector = MaterialSymbols.Rounded.Refresh,
                                                contentDescription = null,
                                                modifier = Modifier.padding(end = 4.dp),
                                            )
                                            Text(
                                                text = stringResource(MR.strings.repair_links_action_retry),
                                                style = MaterialTheme.typography.labelSmall,
                                            )
                                        }
                                        // Fila «mostrar el MOTIVO del fallo»: compose the report of
                                        // this item and open the system share sheet — the app
                                        // sends NOTHING itself (sin envío a servidores).
                                        // FIJO-238: the report preview names the item's
                                        // actual status, not always search_error.
                                        val statusLabel = stringResource(
                                            when (item.status) {
                                                ProposedRepair.Status.FAILED ->
                                                    MR.strings.repair_links_status_failed
                                                ProposedRepair.Status.NEEDS_REVIEW ->
                                                    MR.strings.repair_links_status_pending
                                                else -> MR.strings.repair_links_status_search_error
                                            },
                                        )
                                        val kindLabel = item.failureReason?.let { failureKindLabel(it) }
                                        OutlinedButton(
                                            onClick = {
                                                reportPreview = buildRepairReport(
                                                    item,
                                                    statusLabel,
                                                    kindLabel,
                                                )
                                            },
                                            modifier = Modifier.padding(start = MaterialTheme.padding.small),
                                        ) {
                                            Icon(
                                                imageVector = MaterialSymbols.Rounded.BugReport,
                                                contentDescription = null,
                                                modifier = Modifier.padding(end = 4.dp),
                                            )
                                            Text(
                                                text = stringResource(MR.strings.repair_links_action_report_error),
                                                style = MaterialTheme.typography.labelSmall,
                                            )
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            navigator.push(MigrateSearchScreen(item.currentManga.id))
                                        },
                                        modifier = Modifier.padding(start = MaterialTheme.padding.small),
                                    ) {
                                        Icon(
                                            imageVector = MaterialSymbols.Rounded.Search,
                                            contentDescription = null,
                                            modifier = Modifier.padding(end = 4.dp),
                                        )
                                        Text(
                                            text = stringResource(MR.strings.repair_links_action_manual),
                                            style = MaterialTheme.typography.labelSmall,
                                        )
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }

        if (showRepairAllDialog) {
            AlertDialog(
                onDismissRequest = { showRepairAllDialog = false },
                title = {
                    Text(text = stringResource(MR.strings.repair_links_confirm_title))
                },
                text = {
                    Text(
                        text = stringResource(
                            MR.strings.repair_links_confirm_message,
                            minOf(state.matchFoundCount, repairLimit ?: state.matchFoundCount),
                        ),
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            viewModel.executeRepair(limit = repairLimit)
                            showRepairAllDialog = false
                        },
                    ) {
                        Text(text = stringResource(MR.strings.repair_links_action_repair_all))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showRepairAllDialog = false }) {
                        Text(text = stringResource(MR.strings.action_cancel))
                    }
                },
            )
        }

        if (showExitDialog) {
            AlertDialog(
                onDismissRequest = { showExitDialog = false },
                title = { Text(text = stringResource(MR.strings.repair_links_confirm_title)) },
                text = {
                    Text(
                        text = stringResource(
                            MR.strings.repair_links_running,
                            state.progressCurrent,
                            state.progressTotal,
                        ),
                    )
                },
                // FIJO-238: labels were inverted — the button that leaves
                // said "cancel" and the one that stays said "simulate".
                confirmButton = {
                    TextButton(
                        onClick = {
                            showExitDialog = false
                            navigator.pop()
                        },
                    ) {
                        Text(text = stringResource(MR.strings.action_ok))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showExitDialog = false }) {
                        Text(text = stringResource(MR.strings.action_cancel))
                    }
                },
            )
        }

        reportPreview?.let { report ->
            val context = LocalContext.current
            val chooserTitle = stringResource(MR.strings.repair_links_report_chooser_title)
            AlertDialog(
                onDismissRequest = { reportPreview = null },
                title = { Text(text = chooserTitle) },
                text = { Text(text = report) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            shareRepairReport(context, report, chooserTitle)
                            reportPreview = null
                        },
                    ) {
                        Text(text = stringResource(MR.strings.repair_links_action_report_error))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { reportPreview = null }) {
                        Text(text = stringResource(MR.strings.action_cancel))
                    }
                },
            )
        }
    }
}

/**
 * Fila «Reparador: mostrar el MOTIVO del fallo»: the localized label of one classified
 * failure kind — «enlace caído» (404/410), «fuente caída» (5xx/otros 4xx), «sin conexión»,
 * «tiempo de espera agotado» o «error desconocido». Decided by fork-core's
 * RepairFailureReasonPolicy; only the localization lives here.
 */
@Composable
private fun failureKindLabel(reason: RepairFailureReason): String = stringResource(
    when (reason.kind) {
        RepairFailureKind.LINK_DOWN -> MR.strings.repair_links_failure_link_down
        RepairFailureKind.SOURCE_DOWN -> MR.strings.repair_links_failure_source_down
        RepairFailureKind.NO_CONNECTION -> MR.strings.repair_links_failure_no_connection
        RepairFailureKind.TIMEOUT -> MR.strings.repair_links_failure_timeout
        RepairFailureKind.UNKNOWN -> MR.strings.repair_links_failure_unknown
    },
)

/**
 * The classified failure detail of one SEARCH_ERROR/FAILED item: the named kind, the
 * source(s) the failed pass blames, and the raw technical message underneath — the same
 * evidence the report button composes. Hidden when the item carries no reason (nothing
 * was captured: the verdict alone stays, honestly unexplained).
 */
@Composable
private fun FailureReasonDetails(item: ProposedRepair) {
    val reason = item.failureReason ?: return
    val kindLabel = failureKindLabel(reason)
    val sources = if (item.failureSources.isNotEmpty()) {
        " · " + stringResource(
            MR.strings.repair_links_failure_sources,
            item.failureSources.joinToString(", "),
        )
    } else {
        ""
    }
    Text(
        text = "$kindLabel$sources",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
    if (reason.technicalMessage.isNotBlank()) {
        Text(
            text = reason.technicalMessage,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Composes the plain-text error report of one item and hands it to the system share
 * sheet ([Intent.createChooser]). The app sends NOTHING itself — the user picks the
 * channel (or none), sin envío a servidores.
 */
private fun buildRepairReport(
    item: ProposedRepair,
    statusLabel: String,
    kindLabel: String?,
): String {
    val reason = item.failureReason
    return buildString {
        appendLine("MihonFix — reparador de enlaces")
        appendLine("Título: ${item.currentManga.title}")
        appendLine("Manga: ${item.currentManga.id} · fuente ${item.currentManga.source}")
        appendLine("Estado: $statusLabel")
        if (reason != null) {
            appendLine("Motivo: ${kindLabel.orEmpty()}")
            if (item.failureSources.isNotEmpty()) {
                appendLine("Fuente(s): ${item.failureSources.joinToString(", ")}")
            }
            if (reason.technicalMessage.isNotBlank()) {
                appendLine("Mensaje técnico: ${reason.technicalMessage}")
            }
        }
    }
}

private fun shareRepairReport(context: Context, report: String, chooserTitle: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "MihonFix — error del reparador de enlaces")
        putExtra(Intent.EXTRA_TEXT, report)
    }
    // Bajo 18: a failed share is surfaced, not swallowed.
    runCatching { context.startActivity(Intent.createChooser(send, chooserTitle)) }
        .onFailure {
            android.widget.Toast.makeText(context, it.message ?: chooserTitle, android.widget.Toast.LENGTH_LONG)
                .show()
        }
}
