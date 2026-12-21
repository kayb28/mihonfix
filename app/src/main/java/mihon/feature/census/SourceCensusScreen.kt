package mihon.feature.census

import android.content.Context
import android.content.Intent
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.util.Screen
import fork.core.census.SourceCensusClass
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.FastScrollLazyColumn
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource

/**
 * Censo de fuentes con WebView: opens the home page of EVERY installed source in the
 * browser view below — a real WebView with JavaScript, on this phone's connection —
 * and lists each source with what its site answered: loaded, challenge, moved, taken,
 * parked, error or timeout. Built for the owner's test build only; the main app's
 * data is untouched (this build installs beside it).
 */
class SourceCensusScreen : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val viewModel = metroViewModel<SourceCensusViewModel>()
        val state by viewModel.state.collectAsStateWithLifecycle()
        val context = LocalContext.current
        var webView by remember { mutableStateOf<WebView?>(null) }
        val shareTitle = stringResource(MR.strings.source_census_share)

        Scaffold(
            topBar = {
                AppBar(
                    title = stringResource(MR.strings.source_census_title),
                    navigateUp = navigator::pop,
                )
            },
        ) { paddingValues ->
            // The browser view lives OUTSIDE the results list on purpose: a WebView
            // created inside a lazy item kept this screen's content from ever drawing
            // on the owner's phone (2026-12-21: bar visible, content black; the probe
            // screen, same list without a WebView, renders fine). Fixed header, fixed
            // browser, scrolling results below.
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
            ) {
                CensusHeader(
                    state = state,
                    onRun = {
                        val userAgent = runCatching { WebSettings.getDefaultUserAgent(context) }
                            .getOrDefault(FALLBACK_USER_AGENT)
                        webView?.let { viewModel.runCensus(CensusWebViewDriver(it, userAgent)) }
                    },
                    onStop = viewModel::stopCensus,
                    onShare = {
                        shareCensusReport(
                            context = context,
                            report = viewModel.buildReport(),
                            chooserTitle = shareTitle,
                        )
                    },
                )
                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).also { webView = it }
                    },
                    onRelease = { view ->
                        view.destroy()
                        if (webView === view) webView = null
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(300.dp)
                        .padding(horizontal = MaterialTheme.padding.medium),
                )
                FastScrollLazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                ) {
                    items(state.rows, key = { it.sourceId }) { row ->
                        CensusRowCard(row = row)
                    }
                }
            }
        }
    }
}

@Composable
private fun CensusHeader(
    state: SourceCensusState,
    onRun: () -> Unit,
    onStop: () -> Unit,
    onShare: () -> Unit,
) {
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
                text = stringResource(MR.strings.source_census_intro),
                style = MaterialTheme.typography.bodySmall,
            )
            if (state.rows.isNotEmpty()) {
                val taken = state.rows.count { it.censusClass == SourceCensusClass.TOMADA }
                val parked = state.rows.count { it.censusClass == SourceCensusClass.ESTACIONADA }
                val errors = state.rows.count { it.censusClass == SourceCensusClass.ERROR }
                val timeouts = state.rows.count { it.censusClass == SourceCensusClass.TIMEOUT }
                val challenges = state.rows.count { it.censusClass == SourceCensusClass.DESAFIO }
                val moved = state.rows.count { it.censusClass == SourceCensusClass.REDIRIGE }
                val loaded = state.rows.count { it.censusClass == SourceCensusClass.CARGO }
                Text(
                    text = "${stringResource(MR.strings.source_census_class_tomada)}: $taken · " +
                        "${stringResource(MR.strings.source_census_class_estacionada)}: $parked · " +
                        "${stringResource(MR.strings.source_census_class_error)}: $errors · " +
                        "${stringResource(MR.strings.source_census_class_timeout)}: $timeouts · " +
                        "${stringResource(MR.strings.source_census_class_desafio)}: $challenges · " +
                        "${stringResource(MR.strings.source_census_class_redirige)}: $moved · " +
                        "${stringResource(MR.strings.source_census_class_cargo)}: $loaded",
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
                state.currentSource?.let { current ->
                    Text(
                        text = stringResource(MR.strings.source_census_current, current),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                OutlinedButton(
                    onClick = onStop,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(text = stringResource(MR.strings.source_probe_stop))
                }
            } else {
                Button(
                    onClick = onRun,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(text = stringResource(MR.strings.source_census_run))
                }
                if (state.rows.isNotEmpty()) {
                    OutlinedButton(
                        onClick = onShare,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(text = stringResource(MR.strings.source_census_share))
                    }
                }
            }
        }
    }
}

@Composable
private fun CensusRowCard(row: SourceCensusRow) {
    val probe = row.probe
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
                text = stringResource(classLabel(row.censusClass)),
                style = MaterialTheme.typography.bodyMedium,
                color = when (row.censusClass) {
                    SourceCensusClass.TOMADA,
                    SourceCensusClass.ESTACIONADA,
                    SourceCensusClass.ERROR,
                    -> MaterialTheme.colorScheme.error
                    SourceCensusClass.DESAFIO,
                    SourceCensusClass.TIMEOUT,
                    SourceCensusClass.REDIRIGE,
                    -> MaterialTheme.colorScheme.tertiary
                    else -> MaterialTheme.colorScheme.primary
                },
            )
            Text(
                text = "${stringResource(MR.strings.source_census_requested)}: ${probe.requestedUrl}",
                style = MaterialTheme.typography.bodySmall,
            )
            val finalUrl = probe.finalUrl
            if (finalUrl != null && finalUrl != probe.requestedUrl) {
                Text(
                    text = "${stringResource(MR.strings.source_census_final)}: $finalUrl",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            probe.title?.takeIf { it.isNotBlank() }?.let { title ->
                Text(
                    text = "${stringResource(MR.strings.source_census_site_title)}: $title",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            probe.theme?.takeIf { it.isNotBlank() }?.let { theme ->
                Text(
                    text = "${stringResource(MR.strings.source_census_theme)}: $theme",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            probe.errorMessage?.let { error ->
                Text(
                    text = "${stringResource(MR.strings.source_census_class_error)}: $error",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

/**
 * Hands the plain-text census report to the system share sheet ([Intent.createChooser]).
 * The app sends NOTHING itself — the user picks the channel (or none).
 */
private fun shareCensusReport(
    context: Context,
    report: String,
    chooserTitle: String,
) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "MihonFix — censo de fuentes (WebView)")
        putExtra(Intent.EXTRA_TEXT, report)
    }
    runCatching { context.startActivity(Intent.createChooser(send, chooserTitle)) }
}

/** Used only if the system cannot report its WebView user agent at run start. */
private const val FALLBACK_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36"

private fun classLabel(censusClass: SourceCensusClass) = when (censusClass) {
    SourceCensusClass.CARGO -> MR.strings.source_census_class_cargo
    SourceCensusClass.DESAFIO -> MR.strings.source_census_class_desafio
    SourceCensusClass.REDIRIGE -> MR.strings.source_census_class_redirige
    SourceCensusClass.TOMADA -> MR.strings.source_census_class_tomada
    SourceCensusClass.ESTACIONADA -> MR.strings.source_census_class_estacionada
    SourceCensusClass.ERROR -> MR.strings.source_census_class_error
    SourceCensusClass.TIMEOUT -> MR.strings.source_census_class_timeout
    SourceCensusClass.SIN_SITIO -> MR.strings.source_census_class_sin_sitio
}
