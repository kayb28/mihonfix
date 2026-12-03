package mihon.feature.library.errors

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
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
import eu.kanade.tachiyomi.data.notification.NotificationReceiver
import eu.kanade.tachiyomi.ui.manga.MangaScreen
import eu.kanade.tachiyomi.util.storage.getUriCompat
import fork.core.library.errors.RetryErrorsPolicy
import mihon.feature.migration.repair.RepairLinksScreen
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.DoneAll
import mihon.icons.materialsymbols.rounded.Info
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.FastScrollLazyColumn
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.screens.LoadingScreen
import java.io.File

class UpdateErrorsScreen : Screen() {

    @Composable
    override fun Content() {
        val context = LocalContext.current
        val navigator = LocalNavigator.currentOrThrow
        val viewModel = metroViewModel<UpdateErrorsViewModel>()
        val state by viewModel.state.collectAsStateWithLifecycle()

        val snackbarHostState = remember { SnackbarHostState() }

        // T-C (3) + T-X6: the notice effect is keyed on the summary's IDENTITY (monotonic
        // seq), not on the rendered text — two consecutive passes with the same numbers
        // must both notify. The summary is cleared BEFORE showing so a rotation does not
        // re-show an already shown notice.
        val summaryEvent by viewModel.lastSummary.collectAsStateWithLifecycle()
        val summaryIdentity = summaryEvent?.let {
            RetryErrorsPolicy.summaryIdentity(seq = it.seq, summary = it.summary)
        }
        // stringResource is @Composable: resolve the text here, show it in the effect.
        val summaryText = summaryEvent?.summary?.let {
            stringResource(
                MR.strings.update_errors_retry_summary,
                it.retried,
                it.ok,
                it.stillFailing,
            )
        }
        LaunchedEffect(summaryIdentity) {
            summaryEvent?.let {
                viewModel.onSummaryShown()
                snackbarHostState.showSnackbar(summaryText.orEmpty())
            }
        }

        // T-X5: an empty-scope press shows an explicit «nada que reintentar» notice.
        // The seq key is monotonic, so two presses in a row both notify.
        val nothingToRetrySeq by viewModel.nothingToRetrySeq.collectAsStateWithLifecycle()
        // stringResource is @Composable: resolve the text here, show it in the effect.
        val nothingToRetryText = stringResource(MR.strings.update_errors_nothing_to_retry)
        LaunchedEffect(nothingToRetrySeq) {
            if (nothingToRetrySeq > 0L) {
                viewModel.onNothingToRetryShown()
                snackbarHostState.showSnackbar(nothingToRetryText)
            }
        }

        if (state.isLoading) {
            LoadingScreen()
            return
        }

        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                AppBar(
                    title = stringResource(MR.strings.update_errors_title),
                    navigateUp = navigator::pop,
                    actions = {
                        // T-B (PROMPT 9): «Reintentar títulos con error» — visible only with
                        // errors, disabled while a pass runs (one batch per press).
                        val retryPass by viewModel.retryPass.collectAsStateWithLifecycle()
                        if (RetryErrorsPolicy.buttonVisible(state.totalBrokenLinks + state.totalTemporary)) {
                            TextButton(
                                onClick = viewModel::retryErrorMangas,
                                enabled = RetryErrorsPolicy.buttonEnabled(retryPass),
                                modifier = Modifier.testTag("update_errors_retry_button"),
                            ) {
                                Text(
                                    text = if (retryPass?.running == true) {
                                        stringResource(MR.strings.update_errors_retry_running)
                                    } else {
                                        stringResource(MR.strings.update_errors_retry)
                                    },
                                )
                            }
                        }
                        IconButton(
                            onClick = {
                                val errorFile = File(context.cacheDir, "mihon_update_errors.txt")
                                if (errorFile.exists()) {
                                    try {
                                        val uri = errorFile.getUriCompat(context)
                                        NotificationReceiver.openErrorLogPendingActivity(context, uri).send()
                                    } catch (_: Exception) {
                                    }
                                }
                            },
                        ) {
                            Icon(
                                imageVector = MaterialSymbols.Rounded.Info,
                                contentDescription = stringResource(MR.strings.update_errors_view_log),
                            )
                        }
                    },
                )
            },
        ) { paddingValues ->
            if (state.groups.isEmpty()) {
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
                if (state.totalBrokenLinks > 0) {
                    item {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(MaterialTheme.padding.medium),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            ),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(MaterialTheme.padding.medium),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(
                                            MR.strings.update_errors_broken_links,
                                            state.totalBrokenLinks,
                                        ),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text(
                                        text = stringResource(MR.strings.repair_links_simulation_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                Button(
                                    onClick = {
                                        navigator.push(RepairLinksScreen())
                                    },
                                    modifier = Modifier.padding(start = MaterialTheme.padding.small),
                                ) {
                                    Icon(
                                        imageVector = MaterialSymbols.Rounded.DoneAll,
                                        contentDescription = null,
                                        modifier = Modifier.padding(end = 4.dp),
                                    )
                                    Text(text = stringResource(MR.strings.update_errors_action_repair))
                                }
                            }
                        }
                    }
                }

                state.groups.forEach { group ->
                    item(key = "header_${group.sourceName}") {
                        Text(
                            text = group.sourceName,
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

                    if (group.brokenLinkErrors.isNotEmpty()) {
                        item(key = "broken_header_${group.sourceName}") {
                            Text(
                                text = stringResource(
                                    MR.strings.update_errors_broken_links,
                                    group.brokenLinkErrors.size,
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(
                                    horizontal = MaterialTheme.padding.medium,
                                    vertical = MaterialTheme.padding.extraSmall,
                                ),
                            )
                        }

                        items(
                            items = group.brokenLinkErrors,
                            key = { "broken_${it.manga.id}" },
                        ) { errorItem ->
                            BaseMangaListItem(
                                manga = errorItem.manga,
                                onClickItem = {
                                    navigator.push(MangaScreen(errorItem.manga.id))
                                },
                                content = {
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(start = MaterialTheme.padding.medium),
                                    ) {
                                        Text(
                                            text = errorItem.manga.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = errorItem.error.message ?: "HTTP ${errorItem.error.httpCode ?: 404}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.error,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                },
                            )
                        }
                    }

                    if (group.temporaryErrors.isNotEmpty()) {
                        item(key = "temp_header_${group.sourceName}") {
                            Text(
                                text = stringResource(
                                    MR.strings.update_errors_temporary,
                                    group.temporaryErrors.size,
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.outline,
                                modifier = Modifier.padding(
                                    horizontal = MaterialTheme.padding.medium,
                                    vertical = MaterialTheme.padding.extraSmall,
                                ),
                            )
                        }

                        items(
                            items = group.temporaryErrors,
                            key = { "temp_${it.manga.id}" },
                        ) { errorItem ->
                            BaseMangaListItem(
                                manga = errorItem.manga,
                                onClickItem = {
                                    navigator.push(MangaScreen(errorItem.manga.id))
                                },
                                content = {
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(start = MaterialTheme.padding.medium),
                                    ) {
                                        Text(
                                            text = errorItem.manga.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = errorItem.error.message ?: "Error",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.outline,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}
