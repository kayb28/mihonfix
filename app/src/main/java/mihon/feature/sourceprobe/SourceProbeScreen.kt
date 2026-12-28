package mihon.feature.sourceprobe

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.util.Screen
import fork.core.repair.RepairFailureKind
import fork.core.sources.SourceProbeStatus
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.FastScrollLazyColumn
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource

/**
 * Probador de estatus de fuentes: runs the two-door probe (search door vs direct
 * door) over every source the searches use and lists each source with its verdict —
 * the failures first, each with the exact error it presented on each door.
 */
class SourceProbeScreen : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val viewModel = metroViewModel<SourceProbeViewModel>()
        val state by viewModel.state.collectAsStateWithLifecycle()

        Scaffold(
            topBar = {
                AppBar(
                    title = stringResource(MR.strings.source_probe_title),
                    navigateUp = navigator::pop,
                )
            },
        ) { paddingValues ->
            FastScrollLazyColumn(
                contentPadding = paddingValues,
                modifier = Modifier.fillMaxSize(),
            ) {
                item {
                    ProbeHeader(state = state, viewModel = viewModel)
                }
                items(state.rows, key = { it.sourceId }) { row ->
                    ProbeRowCard(row = row)
                }
            }
        }
    }
}

@Composable
private fun ProbeHeader(state: SourceProbeState, viewModel: SourceProbeViewModel) {
    val context = LocalContext.current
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
                text = stringResource(MR.strings.source_probe_empty),
                style = MaterialTheme.typography.bodySmall,
            )
            if (state.rows.isNotEmpty()) {
                val down = state.rows.count { it.verdict.status == SourceProbeStatus.DOWN }
                val falseError = state.rows.count {
                    it.verdict.status == SourceProbeStatus.FALSE_ERROR_BY_DOOR
                }
                val retries = state.rows.count {
                    it.verdict.status == SourceProbeStatus.OK_AFTER_RETRIES
                }
                val ok = state.rows.count { it.verdict.status == SourceProbeStatus.OK_FIRST_TRY }
                Text(
                    text = "${stringResource(MR.strings.source_probe_status_down)}: $down · " +
                        "${stringResource(MR.strings.source_probe_status_false_error)}: $falseError · " +
                        "${stringResource(MR.strings.source_probe_status_ok_retries)}: $retries · " +
                        "${stringResource(MR.strings.source_probe_status_ok)}: $ok",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold,
                )
            }
            if (state.running) {
                LinearProgressIndicator(
                    progress = {
                        if (state.total > 0) state.done.toFloat() / state.total.toFloat() else 0f
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = "${state.done} / ${state.total}",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedButton(
                    onClick = viewModel::stopProbe,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(text = stringResource(MR.strings.source_probe_stop))
                }
            } else {
                Button(
                    onClick = viewModel::runProbe,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(text = stringResource(MR.strings.source_probe_run))
                }
                if (state.rows.isNotEmpty()) {
                    val shareTitle = stringResource(MR.strings.source_probe_share)
                    OutlinedButton(
                        onClick = {
                            shareProbeReport(
                                context = context,
                                report = viewModel.buildReport(),
                                chooserTitle = shareTitle,
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(text = stringResource(MR.strings.source_probe_share))
                    }
                    if (state.partial) {
                        Text(
                            text = "Resultados parciales: ${state.done}/${state.total}. " +
                                "Aplicar solo afecta a las fuentes probadas.",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    OutlinedButton(
                        onClick = viewModel::applyResults,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(MR.strings.source_probe_apply) +
                                if (state.awaitingPartialConfirm) " (confirmar parcial)" else "",
                        )
                    }
                    state.appliedSummary?.let { (disabledNow, enabledNow) ->
                        Text(
                            text = stringResource(
                                MR.strings.source_probe_applied,
                                disabledNow,
                                enabledNow,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                // The secondary engine's log lives outside the probe's rows: the
                // fallback record accumulates from all the app's traffic since it
                // started, so this share is offered even before any probe run.
                val engineShareTitle = stringResource(MR.strings.source_probe_share_engine)
                OutlinedButton(
                    onClick = {
                        shareProbeReport(
                            context = context,
                            report = viewModel.buildEngineReport(),
                            chooserTitle = engineShareTitle,
                            subject = "MihonFix — registro del motor secundario",
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(text = stringResource(MR.strings.source_probe_share_engine))
                }
            }
        }
    }
}

@Composable
private fun ProbeRowCard(row: SourceProbeRow) {
    val verdict = row.verdict
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MaterialTheme.padding.medium, vertical = MaterialTheme.padding.small),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(MaterialTheme.padding.medium),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
        ) {
            Text(
                text = "${row.name} (${row.lang})",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(statusLabel(verdict.status)),
                style = MaterialTheme.typography.bodyMedium,
                color = when (verdict.status) {
                    SourceProbeStatus.DOWN -> MaterialTheme.colorScheme.error
                    SourceProbeStatus.FALSE_ERROR_BY_DOOR -> MaterialTheme.colorScheme.tertiary
                    else -> MaterialTheme.colorScheme.primary
                },
            )
            if (row.disabled) {
                Text(
                    text = stringResource(MR.strings.source_probe_disabled),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (verdict.searchAttempts > 1) {
                Text(
                    text = "${stringResource(MR.strings.source_probe_attempts)}: ${verdict.searchAttempts}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            verdict.searchFailure?.let { failure ->
                Text(
                    text = "${stringResource(MR.strings.source_probe_search_path)}: " +
                        "${stringResource(kindLabel(failure.kind))} — ${failure.technicalMessage}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            verdict.directFailure?.let { failure ->
                Text(
                    text = "${stringResource(MR.strings.source_probe_direct_path)}: " +
                        "${stringResource(kindLabel(failure.kind))} — ${failure.technicalMessage}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (verdict.status == SourceProbeStatus.FALSE_ERROR_BY_DOOR) {
                Text(
                    text = "${stringResource(MR.strings.source_probe_direct_path)}: " +
                        stringResource(MR.strings.source_probe_status_ok),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

/**
 * Hands the plain-text probe report to the system share sheet ([Intent.createChooser]).
 * The app sends NOTHING itself — the user picks the channel (or none).
 */
private fun shareProbeReport(
    context: Context,
    report: String,
    chooserTitle: String,
    subject: String = "MihonFix — probador de estatus de fuentes",
) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, report)
    }
    runCatching { context.startActivity(Intent.createChooser(send, chooserTitle)) }
}

private fun statusLabel(status: SourceProbeStatus) = when (status) {
    SourceProbeStatus.OK_FIRST_TRY -> MR.strings.source_probe_status_ok
    SourceProbeStatus.OK_AFTER_RETRIES -> MR.strings.source_probe_status_ok_retries
    SourceProbeStatus.FALSE_ERROR_BY_DOOR -> MR.strings.source_probe_status_false_error
    SourceProbeStatus.DOWN -> MR.strings.source_probe_status_down
}

private fun kindLabel(kind: RepairFailureKind) = when (kind) {
    RepairFailureKind.LINK_DOWN -> MR.strings.repair_links_failure_link_down
    RepairFailureKind.SOURCE_DOWN -> MR.strings.repair_links_failure_source_down
    RepairFailureKind.NO_CONNECTION -> MR.strings.repair_links_failure_no_connection
    RepairFailureKind.TIMEOUT -> MR.strings.repair_links_failure_timeout
    RepairFailureKind.UNKNOWN -> MR.strings.repair_links_failure_unknown
}
