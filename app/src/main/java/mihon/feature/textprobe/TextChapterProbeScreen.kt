package mihon.feature.textprobe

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
import fork.core.sources.TextProbeOutcome
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.FastScrollLazyColumn
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource

/**
 * Sondeo de capítulos de texto: lists each probed source with its verdict — whether
 * any sampled chapter whose page list came back empty actually hides prose — the
 * candidate door that produced the series, and the shareable report of the run.
 */
class TextChapterProbeScreen : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val viewModel = metroViewModel<TextChapterProbeViewModel>()
        val state by viewModel.state.collectAsStateWithLifecycle()

        Scaffold(
            topBar = {
                AppBar(
                    title = stringResource(MR.strings.text_probe_title),
                    navigateUp = navigator::pop,
                )
            },
        ) { paddingValues ->
            FastScrollLazyColumn(
                contentPadding = paddingValues,
                modifier = Modifier.fillMaxSize(),
            ) {
                item {
                    TextProbeHeader(state = state, viewModel = viewModel)
                }
                items(state.rows, key = { it.sourceId }) { row ->
                    TextProbeRowCard(row = row)
                }
            }
        }
    }
}

@Composable
private fun TextProbeHeader(state: TextChapterProbeState, viewModel: TextChapterProbeViewModel) {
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
                text = stringResource(MR.strings.text_probe_empty),
                style = MaterialTheme.typography.bodySmall,
            )
            if (state.rows.isNotEmpty()) {
                val withText = state.rows.count { it.result.outcome == TextProbeOutcome.CON_TEXTO }
                val withoutText = state.rows.count { it.result.outcome == TextProbeOutcome.SIN_TEXTO }
                val noChapters = state.rows.count { it.result.outcome == TextProbeOutcome.SIN_CAPITULOS }
                val errors = state.rows.count { it.result.outcome == TextProbeOutcome.ERROR_SONDEO }
                Text(
                    text = "${stringResource(MR.strings.text_probe_status_with_text)}: $withText · " +
                        "${stringResource(MR.strings.text_probe_status_without_text)}: $withoutText · " +
                        "${stringResource(MR.strings.text_probe_status_no_chapters)}: $noChapters · " +
                        "${stringResource(MR.strings.text_probe_status_error)}: $errors",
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
                    text = buildString {
                        append("${state.done} / ${state.total}")
                        state.currentSource?.let { append(" · $it") }
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedButton(
                    onClick = viewModel::stopProbe,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(text = stringResource(MR.strings.text_probe_stop))
                }
            } else {
                Button(
                    onClick = viewModel::runProbe,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(text = stringResource(MR.strings.text_probe_run))
                }
                if (state.rows.isNotEmpty()) {
                    val shareTitle = stringResource(MR.strings.text_probe_share)
                    OutlinedButton(
                        onClick = {
                            shareTextProbeReport(
                                context = context,
                                report = viewModel.buildReport(),
                                chooserTitle = shareTitle,
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(text = stringResource(MR.strings.text_probe_share))
                    }
                }
            }
        }
    }
}

@Composable
private fun TextProbeRowCard(row: TextProbeRow) {
    val result = row.result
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
                text = stringResource(outcomeLabel(result.outcome)),
                style = MaterialTheme.typography.bodyMedium,
                color = when (result.outcome) {
                    TextProbeOutcome.CON_TEXTO -> MaterialTheme.colorScheme.tertiary
                    TextProbeOutcome.ERROR_SONDEO -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.primary
                },
            )
            if (result.candidateTitle.isNotEmpty()) {
                Text(
                    text = "${stringResource(MR.strings.text_probe_candidate)}: ${result.candidateTitle}",
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (result.gate.isNotEmpty()) {
                Text(
                    text = "${stringResource(MR.strings.text_probe_gate)}: ${gateLabel(result.gate)}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Text(
                text = "${stringResource(MR.strings.text_probe_chapters)}: " +
                    "${result.chaptersWithText}/${result.chaptersProbed}",
                style = MaterialTheme.typography.bodySmall,
            )
            if (result.detail.isNotEmpty()) {
                Text(
                    text = result.detail,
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
private fun shareTextProbeReport(
    context: Context,
    report: String,
    chooserTitle: String,
    subject: String = "MihonFix — sondeo de capítulos de texto",
) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, report)
    }
    runCatching { context.startActivity(Intent.createChooser(send, chooserTitle)) }
}

private fun outcomeLabel(outcome: TextProbeOutcome) = when (outcome) {
    TextProbeOutcome.CON_TEXTO -> MR.strings.text_probe_status_with_text
    TextProbeOutcome.SIN_TEXTO -> MR.strings.text_probe_status_without_text
    TextProbeOutcome.SIN_CAPITULOS -> MR.strings.text_probe_status_no_chapters
    TextProbeOutcome.ERROR_SONDEO -> MR.strings.text_probe_status_error
}

/** The gate keys are fork-core contract values; the UI shows them in the user's language. */
private fun gateLabel(gate: String): String = when (gate) {
    "busqueda-novela" -> "búsqueda «novela»"
    "populares" -> "populares"
    "ultimos" -> "últimos"
    else -> gate
}
