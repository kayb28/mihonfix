package mihon.feature.migration.list.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fork.core.migration.MigrationRunLogEntry
import fork.core.migration.MigrationRunLogSummary
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource

/**
 * The post-run summary (fork.77 traceability, commission correction 3:
 * 2026-12-12): how many were applied, discarded by stopping, barred by a broken
 * destination sheet, or failed — plus the per-title rows behind the counters.
 * Shown after a stopped run instead of silence, so the discard the owner saw
 * on the device («al parar, volvió a su fuente original sin explicación»)
 * becomes an auditable record.
 */
@Composable
fun MigrationRunSummaryDialog(
    entries: List<MigrationRunLogEntry>,
    onDismissRequest: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = {
            Text(text = stringResource(MR.strings.migrationListScreen_runSummaryTitle))
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = androidx.compose.ui.Modifier.verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = stringResource(
                        MR.strings.migrationListScreen_runSummaryCounts,
                        MigrationRunLogSummary.applied(entries),
                        MigrationRunLogSummary.discarded(entries),
                        MigrationRunLogSummary.sheetErrors(entries),
                        MigrationRunLogSummary.errors(entries),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                entries.forEach { entry ->
                    Column {
                        Text(
                            text = entry.title,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = stringResource(
                                MR.strings.migrationListScreen_runSummaryRow,
                                entry.destinationSource
                                    ?: stringResource(MR.strings.migrationListScreen_planNoDestination),
                                outcomeLabel(entry.outcome),
                                entry.chaptersBefore,
                                entry.chaptersAfter,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismissRequest) {
                Text(text = stringResource(MR.strings.action_ok))
            }
        },
    )
}

@Composable
private fun outcomeLabel(outcome: MigrationRunLogEntry.Outcome): String = when (outcome) {
    MigrationRunLogEntry.Outcome.APPLIED -> stringResource(MR.strings.migrationListScreen_outcomeApplied)
    MigrationRunLogEntry.Outcome.DISCARDED -> stringResource(MR.strings.migrationListScreen_outcomeDiscarded)
    MigrationRunLogEntry.Outcome.SHEET_ERROR -> stringResource(MR.strings.migrationListScreen_outcomeSheetError)
    MigrationRunLogEntry.Outcome.ERROR -> stringResource(MR.strings.migrationListScreen_outcomeError)
    MigrationRunLogEntry.Outcome.PENDING -> stringResource(MR.strings.migrationListScreen_outcomePending)
    MigrationRunLogEntry.Outcome.SKIPPED -> stringResource(MR.strings.migrationListScreen_outcomeSkipped)
}
