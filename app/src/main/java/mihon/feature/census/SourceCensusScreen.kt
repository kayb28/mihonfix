package mihon.feature.census

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.view.ViewGroup
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.toArgb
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
import eu.kanade.tachiyomi.util.storage.getUriCompat
import eu.kanade.tachiyomi.util.system.WebViewUtil
import eu.kanade.tachiyomi.util.system.toast
import fork.core.census.SourceCensusClass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.FastScrollLazyColumn
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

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
        val scope = rememberCoroutineScope()
        val webViewHolder = remember { CensusWebViewHolder() }
        var showWebView by remember { mutableStateOf(false) }
        var pendingRun by remember { mutableStateOf(false) }
        var webViewError by remember { mutableStateOf<String?>(null) }
        val shareTitle = stringResource(MR.strings.source_census_share)
        val browserBgColor = MaterialTheme.colorScheme.surfaceVariant.toArgb()

        val startRun: (WebView) -> Unit = { view ->
            val userAgent = runCatching { WebSettings.getDefaultUserAgent(context) }
                .getOrDefault(FALLBACK_USER_AGENT)
            viewModel.runCensus(CensusWebViewDriver(view, userAgent), context.cacheDir)
        }

        LaunchedEffect(Unit) {
            // Defer Chromium initialization past the Voyager AnimatedContent transition:
            // creating a WebView mid-transition can block Compose's first frames on device.
            delay(WEBVIEW_INIT_DELAY_MS)
            showWebView = true
        }

        Scaffold(
            topBar = {
                AppBar(
                    title = stringResource(MR.strings.source_census_title),
                    navigateUp = navigator::pop,
                )
            },
        ) { paddingValues ->
            // WebView draws its background unclipped inside AndroidView in Compose, which
            // can erase sibling content drawn earlier in the same layer (header + list).
            // Wrapping it in a clipping FrameLayout with MATCH_PARENT params, clipToOutline,
            // and clipToBounds on Compose confines all WebView drawing to this 300.dp slot.
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
            ) {
                CensusHeader(
                    state = state,
                    onRun = {
                        val current = webViewHolder.view
                        when {
                            webViewError != null -> Unit
                            current != null -> startRun(current)
                            else -> {
                                pendingRun = true
                                showWebView = true
                            }
                        }
                    },
                    onStop = {
                        pendingRun = false
                        viewModel.stopCensus()
                    },
                    onShare = {
                        scope.launch {
                            shareCensusReport(
                                context = context,
                                report = viewModel.buildReport(),
                                chooserTitle = shareTitle,
                            )
                        }
                    },
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(300.dp)
                        .padding(horizontal = MaterialTheme.padding.medium)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .clipToBounds(),
                    contentAlignment = Alignment.Center,
                ) {
                    val error = webViewError
                    when {
                        error != null -> {
                            Text(
                                text = error,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(MaterialTheme.padding.medium),
                            )
                        }
                        showWebView -> {
                            AndroidView(
                                factory = { ctx ->
                                    val container = FrameLayout(ctx).apply {
                                        layoutParams = ViewGroup.LayoutParams(
                                            ViewGroup.LayoutParams.MATCH_PARENT,
                                            ViewGroup.LayoutParams.MATCH_PARENT,
                                        )
                                        clipChildren = true
                                        clipToPadding = true
                                        clipToOutline = true
                                        setBackgroundColor(browserBgColor)
                                    }
                                    val created = if (!WebViewUtil.supportsWebView(ctx)) {
                                        container.post {
                                            webViewError = "WebView no disponible en este dispositivo"
                                        }
                                        null
                                    } else {
                                        runCatching {
                                            WebView(ctx).apply {
                                                layoutParams = FrameLayout.LayoutParams(
                                                    FrameLayout.LayoutParams.MATCH_PARENT,
                                                    FrameLayout.LayoutParams.MATCH_PARENT,
                                                )
                                                clipToOutline = true
                                                setBackgroundColor(browserBgColor)
                                            }
                                        }.onFailure { err ->
                                            container.post {
                                                webViewError = "${err.javaClass.simpleName}: ${err.message}"
                                            }
                                        }.getOrNull()
                                    }
                                    if (created != null) {
                                        container.addView(created)
                                        webViewHolder.view = created
                                        created.post {
                                            if (pendingRun && webViewHolder.view === created) {
                                                pendingRun = false
                                                startRun(created)
                                            }
                                        }
                                    }
                                    container
                                },
                                onRelease = { container ->
                                    val view = container.getChildAt(0) as? WebView
                                    if (view != null) {
                                        view.stopLoading()
                                        view.webViewClient = WebViewClient()
                                        container.removeView(view)
                                        if (webViewHolder.view === view) {
                                            webViewHolder.view = null
                                        }
                                        view.destroy()
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clipToBounds(),
                            )
                        }
                    }
                }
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

private class CensusWebViewHolder {
    var view: WebView? = null
}

private const val WEBVIEW_INIT_DELAY_MS = 350L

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
 * Hands the plain-text census report to the system share sheet ([Intent.createChooser])
 * as a cached `.txt` file via `FileProvider` (`EXTRA_STREAM`) rather than `EXTRA_TEXT`:
 * a full census covers every installed source and easily exceeds Android's Binder
 * transaction limit, which previously failed silently inside `runCatching`.
 * The app sends NOTHING itself — the user picks the channel (or none).
 */
private suspend fun shareCensusReport(
    context: Context,
    report: String,
    chooserTitle: String,
) {
    runCatching {
        val (file, mime) = withContext(Dispatchers.IO) {
            val reportFile = File(context.cacheDir, CENSUS_REPORT_FILE_NAME).apply {
                writeText(report, Charsets.UTF_8)
            }
            val captures = File(context.cacheDir, CENSUS_CAPTURES_DIR_NAME)
                .listFiles { child -> child.isFile && child.extension.equals("jpg", ignoreCase = true) }
                ?.sortedBy { it.name }
                .orEmpty()
            if (captures.isEmpty()) {
                reportFile to "text/plain"
            } else {
                // Report + this run's doubtful-site screenshots in one shareable zip:
                // the photos are the visual half of the census evidence.
                val zipFile = File(context.cacheDir, CENSUS_ZIP_FILE_NAME)
                ZipOutputStream(BufferedOutputStream(FileOutputStream(zipFile))).use { zip ->
                    zip.putNextEntry(ZipEntry(CENSUS_REPORT_FILE_NAME))
                    zip.write(report.toByteArray(Charsets.UTF_8))
                    zip.closeEntry()
                    for (capture in captures) {
                        zip.putNextEntry(ZipEntry("capturas/${capture.name}"))
                        capture.inputStream().use { input -> input.copyTo(zip) }
                        zip.closeEntry()
                    }
                }
                zipFile to "application/zip"
            }
        }
        val uri = file.getUriCompat(context)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_SUBJECT, CENSUS_REPORT_SUBJECT)
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri(null, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(send, chooserTitle).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }.onFailure { err ->
        context.toast("${err.javaClass.simpleName}: ${err.message}")
    }
}

private const val CENSUS_REPORT_FILE_NAME = "mihonfix_censo_fuentes.txt"
private const val CENSUS_ZIP_FILE_NAME = "mihonfix_censo_fuentes.zip"
private const val CENSUS_CAPTURES_DIR_NAME = "censo-capturas"
private const val CENSUS_REPORT_SUBJECT = "MihonFix — censo de fuentes (WebView)"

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
