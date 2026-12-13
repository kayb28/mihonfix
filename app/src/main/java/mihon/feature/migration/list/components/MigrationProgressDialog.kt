package mihon.feature.migration.list.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProgressIndicatorDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource

@Composable
fun MigrationProgressDialog(
    progress: Float,
    exitMigration: () -> Unit,
    resolvedCount: Int = 0,
    pendingCount: Int = 0,
) {
    AlertDialog(
        onDismissRequest = {},
        confirmButton = {
            TextButton(onClick = exitMigration) {
                Text(text = stringResource(MR.strings.migrationListScreen_progressDialog_cancelLabel))
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // fork.77 traceability: the run dialog says how much is already resolved
                // and how much is still pending — the pre-fork.77 bar alone said nothing
                // while a slow title blocked the rest.
                if (pendingCount > 0) {
                    Text(
                        text = stringResource(
                            MR.strings.migrationListScreen_progressResolved,
                            resolvedCount,
                            resolvedCount + pendingCount,
                        ),
                    )
                }
                if (!progress.isNaN()) {
                    val progressAnimated by animateFloatAsState(
                        targetValue = progress,
                        animationSpec = ProgressIndicatorDefaults.ProgressAnimationSpec,
                        label = "migration_progress",
                    )
                    LinearProgressIndicator(
                        progress = { progressAnimated },
                    )
                }
                // Stopping is no longer silent: the run dialog explains that whatever is
                // resolved-but-unapplied gets discarded (the owner's device case: the
                // stopped title went back to its original source with no explanation).
                Text(
                    text = stringResource(MR.strings.migrationListScreen_progressStopHint),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
        ),
    )
}
