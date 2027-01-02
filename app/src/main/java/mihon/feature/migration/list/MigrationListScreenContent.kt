package mihon.feature.migration.list

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.AppBarActions
import eu.kanade.presentation.manga.components.MangaCover
import eu.kanade.presentation.util.formatChapterNumber
import eu.kanade.presentation.util.rememberResourceBitmapPainter
import eu.kanade.tachiyomi.R
import mihon.feature.migration.list.models.MigratingManga
import mihon.feature.migration.repair.MetadataMatcher
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.automirroredrounded.ArrowForward
import mihon.icons.materialsymbols.rounded.BugReport
import mihon.icons.materialsymbols.rounded.Check
import mihon.icons.materialsymbols.rounded.Close
import mihon.icons.materialsymbols.rounded.CloudOff
import mihon.icons.materialsymbols.rounded.ContentCopy
import mihon.icons.materialsymbols.rounded.CopyAll
import mihon.icons.materialsymbols.rounded.DoneAll
import mihon.icons.materialsymbols.rounded.MoreVert
import mihon.icons.materialsymbols.rounded.QueryStats
import tachiyomi.domain.manga.model.Manga
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.Badge
import tachiyomi.presentation.core.components.BadgeGroup
import tachiyomi.presentation.core.components.FastScrollLazyColumn
import tachiyomi.presentation.core.components.material.Button
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.components.material.topSmallPaddingValues
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.plus

@Composable
fun MigrationListScreenContent(
    items: List<MigratingManga>,
    migrationComplete: Boolean,
    finishedCount: Int,
    noEligibleSources: Boolean,
    selectionReportReady: Boolean,
    onShareSelectionReport: () -> Unit,
    unresponsiveReportReady: Boolean,
    onShareUnresponsiveReport: () -> Unit,
    engineReportReady: Boolean,
    onShareEngineReport: () -> Unit,
    onItemClick: (Manga) -> Unit,
    onSearchManually: (MigratingManga) -> Unit,
    onSkip: (Long) -> Unit,
    onMigrate: (Long) -> Unit,
    onCopy: (Long) -> Unit,
    onRetry: (Long) -> Unit,
    onSearchByDescription: (Long) -> Unit,
    onViewOptions: (Long) -> Unit,
    onChooseOption: (Long, Long, String) -> Unit,
    openMigrationDialog: (Boolean) -> Unit,
) {
    Scaffold(
        topBar = { scrollBehavior ->
            AppBar(
                title = if (items.isNotEmpty()) {
                    stringResource(MR.strings.migrationListScreenTitleWithProgress, finishedCount, items.size)
                } else {
                    stringResource(MR.strings.migrationListScreenTitle)
                },
                actions = {
                    AppBarActions(
                        listOf(
                            AppBar.Action(
                                title = stringResource(MR.strings.migrationListScreen_copyActionLabel),
                                icon = if (items.size ==
                                    1
                                ) {
                                    MaterialSymbols.Rounded.ContentCopy
                                } else {
                                    MaterialSymbols.Rounded.CopyAll
                                },
                                onClick = { openMigrationDialog(true) },
                                enabled = migrationComplete,
                            ),
                            AppBar.Action(
                                title = stringResource(MR.strings.migrationListScreen_migrateActionLabel),
                                icon = if (items.size ==
                                    1
                                ) {
                                    MaterialSymbols.Rounded.Check
                                } else {
                                    MaterialSymbols.Rounded.DoneAll
                                },
                                onClick = { openMigrationDialog(false) },
                                enabled = migrationComplete,
                            ),
                            // The selection report (the owner's commission of
                            // 2026-12-16): what the selector based each score
                            // on, shareable once any title's pass is recorded.
                            // V14.2: each of the three shareable reports carries
                            // its own icon — with all three on Share, telling
                            // them apart meant reading the tooltip.
                            AppBar.Action(
                                title = stringResource(MR.strings.migrationListScreen_shareSelectionReportLabel),
                                icon = MaterialSymbols.Rounded.QueryStats,
                                onClick = onShareSelectionReport,
                                enabled = selectionReportReady,
                            ),
                            // The unresponsive-sources report (the owner's
                            // commission of 2026-12-17): which sources never
                            // answered in the finished run, and why — the
                            // counterpart of the probe's calm report.
                            AppBar.Action(
                                title = stringResource(MR.strings.migrationListScreen_shareUnresponsiveReportLabel),
                                icon = MaterialSymbols.Rounded.CloudOff,
                                onClick = onShareUnresponsiveReport,
                                enabled = unresponsiveReportReady,
                            ),
                            // The engine log of this run (2026-12-18): what the
                            // WebView fallback did while these titles searched,
                            // shareable once every search has settled.
                            AppBar.Action(
                                title = stringResource(MR.strings.migrationListScreen_shareEngineReportLabel),
                                icon = MaterialSymbols.Rounded.BugReport,
                                onClick = onShareEngineReport,
                                enabled = engineReportReady,
                            ),
                        ),
                    )
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { contentPadding ->
        FastScrollLazyColumn(contentPadding = contentPadding + topSmallPaddingValues) {
            if (noEligibleSources) {
                item(key = "no-eligible-migration-sources") {
                    Text(
                        text = stringResource(MR.strings.migration_no_eligible_sources),
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(MaterialTheme.padding.medium),
                    )
                }
            }
            items(items, key = { it.manga.id }) { item ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .animateItem()
                        .padding(
                            start = MaterialTheme.padding.medium,
                            end = MaterialTheme.padding.small,
                        )
                        .height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MigrationListItem(
                        modifier = Modifier
                            .weight(1f)
                            .align(Alignment.Top)
                            .fillMaxHeight(),
                        manga = item.manga,
                        source = item.source,
                        chapterCount = item.chapterCount,
                        latestChapter = item.latestChapter,
                        onClick = { onItemClick(item.manga) },
                    )

                    Icon(
                        imageVector = MaterialSymbols.AutoMirroredRounded.ArrowForward,
                        contentDescription = null,
                        modifier = Modifier.weight(0.2f),
                    )

                    val result by item.searchResult.collectAsState()
                    MigrationListItemResult(
                        modifier = Modifier
                            .weight(1f)
                            .align(Alignment.Top)
                            .fillMaxHeight(),
                        result = result,
                        originalChapterCount = item.chapterCount,
                        onItemClick = onItemClick,
                        onViewOptions = { onViewOptions(item.manga.id) },
                    )

                    MigrationListItemAction(
                        modifier = Modifier.weight(0.2f),
                        result = result,
                        onSearchManually = { onSearchManually(item) },
                        onSkip = { onSkip(item.manga.id) },
                        onMigrate = { onMigrate(item.manga.id) },
                        onCopy = { onCopy(item.manga.id) },
                        onRetry = { onRetry(item.manga.id) },
                        onSearchByDescription = { onSearchByDescription(item.manga.id) },
                        onViewOptions = { onViewOptions(item.manga.id) },
                    )
                }
            }
        }
    }
}

@Composable
fun MigrationListItem(
    modifier: Modifier,
    manga: Manga,
    source: String,
    chapterCount: Int,
    latestChapter: Double?,
    onClick: () -> Unit,
    similarity: Double? = null,
    isExactTitle: Boolean = false,
    isSingleResult: Boolean = false,
    originalChapterCount: Int? = null,
    metadataVerdict: MetadataMatcher.MetadataVerdict? = null,
    chaptersBehind: Int? = null,
    matchedByDescription: Boolean = false,
    destinationSheetBroken: Boolean = false,
) {
    Column(
        modifier = modifier
            .widthIn(max = 150.dp)
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .clickable(onClick = onClick)
            .padding(4.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(MangaCover.Book.ratio),
        ) {
            MangaCover.Book(
                modifier = Modifier.fillMaxWidth(),
                data = manga,
            )
            // V14.3 (parte REAL del veredicto MIXTO): the scrim used to fade
            // to colorScheme.background and the title inherited the content
            // color, so its contrast over the cover depended on the cover's
            // brightness. Same pattern as the library's CoverTextOverlay:
            // scrim to black at 0xAA and an explicit white title with a
            // black shadow, whatever the cover or the theme.
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(bottomStart = 4.dp, bottomEnd = 4.dp))
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            1f to Color(0xAA000000),
                        ),
                    )
                    .fillMaxHeight(0.4f)
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter),
            )
            Text(
                modifier = Modifier
                    .padding(8.dp)
                    .align(Alignment.BottomStart),
                text = manga.title,
                overflow = TextOverflow.Ellipsis,
                maxLines = 2,
                style = MaterialTheme.typography.labelMedium.copy(
                    color = Color.White,
                    shadow = Shadow(
                        color = Color.Black,
                        blurRadius = 4f,
                    ),
                ),
            )
            BadgeGroup(modifier = Modifier.padding(4.dp)) {
                // Candidate side only (originalChapterCount != null): when the found manga has
                // FEWER chapters than the original, the count badge turns red and shows
                // "candidate / original" so the "same title, fewer chapters" trap is visible
                // before the migration is confirmed. Equal or more keeps the plain badge.
                if (originalChapterCount != null && chapterCount < originalChapterCount) {
                    Badge(
                        text = "$chapterCount / $originalChapterCount",
                        color = MaterialTheme.colorScheme.error,
                        textColor = MaterialTheme.colorScheme.onError,
                    )
                } else {
                    Badge(text = "$chapterCount")
                }
                // Match-confidence badge on the target side only. Exact picks (the strict
                // normalized-title pass) get a plain EXACT label; auto-accepted single results
                // (the source returned one entry and NO title comparison happened) get an amber
                // ONLY RESULT label so the user verifies the cover; fuzzy picks show their
                // Levenshtein percent so a 42% match is visibly shakier than a 91% one.
                if (similarity != null) {
                    val label = when {
                        isExactTitle -> stringResource(MR.strings.migrationListScreen_exactMatchBadge)
                        isSingleResult -> stringResource(MR.strings.migrationListScreen_singleResultBadge)
                        else -> "${(similarity * 100).toInt()}%"
                    }
                    Badge(
                        text = label,
                        color = if (isSingleResult) {
                            MaterialTheme.colorScheme.tertiary
                        } else {
                            MaterialTheme.colorScheme.secondary
                        },
                        textColor = if (isSingleResult) {
                            MaterialTheme.colorScheme.onTertiary
                        } else {
                            MaterialTheme.colorScheme.onSecondary
                        },
                    )
                }
                // Description picks get their own badge: the match came from the synopsis,
                // not the title — and it never joins the bulk run.
                if (matchedByDescription) {
                    Badge(
                        text = stringResource(MR.strings.migrationListScreen_descriptionMatchBadge),
                        color = MaterialTheme.colorScheme.tertiary,
                        textColor = MaterialTheme.colorScheme.onTertiary,
                    )
                }
                // A destination whose sheet failed to load carries the reason on the row
                // (fork.77, commission correction 4): the match may be real, but nothing
                // auto-migrates onto a sheet that does not load — the choice stays manual.
                if (destinationSheetBroken) {
                    Badge(
                        text = stringResource(MR.strings.migrationListScreen_sheetBrokenBadge),
                        color = MaterialTheme.colorScheme.error,
                        textColor = MaterialTheme.colorScheme.onError,
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .padding(MaterialTheme.padding.extraSmall),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = source,
                overflow = TextOverflow.Ellipsis,
                maxLines = 1,
                style = MaterialTheme.typography.titleSmall,
            )
            val formattedLatestChapters = remember(latestChapter) {
                latestChapter?.let(::formatChapterNumber)
            }
            Text(
                text = stringResource(
                    MR.strings.migrationListScreen_latestChapterLabel,
                    formattedLatestChapters ?: stringResource(MR.strings.migrationListScreen_unknownLatestChapter),
                ),
                overflow = TextOverflow.Ellipsis,
                maxLines = 1,
                style = MaterialTheme.typography.bodyMedium,
            )
            MetadataVerdictLine(metadataVerdict, chaptersBehind)
        }
    }
}

/**
 * One-line summary of why the candidate was accepted, under the chapter info: the matching
 * metadata signals ("Matches: Author, Status") or the "no data to validate" mark,
 * plus the "N chapters behind" warning when the candidate trails the library copy's
 * chapters. Since fork.86 the verdict is information only: it never rejects a
 * candidate (the engine's title/description rating and the 6-chapter auto-pick
 * rule are the criteria).
 */
@Composable
private fun MetadataVerdictLine(
    metadataVerdict: MetadataMatcher.MetadataVerdict?,
    chaptersBehind: Int? = null,
) {
    val text = when (metadataVerdict) {
        is MetadataMatcher.MetadataVerdict.Accepted -> {
            val signals = metadataVerdict.matchedSignals.map { signal -> metadataSignalLabel(signal) }
            stringResource(MR.strings.migrationListScreen_metadataMatchLabel, signals.joinToString(", "))
        }
        MetadataMatcher.MetadataVerdict.NoData -> stringResource(MR.strings.migrationListScreen_metadataNoDataLabel)
        else -> null
    }
    if (text != null) {
        Text(
            text = text,
            overflow = TextOverflow.Ellipsis,
            maxLines = 1,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (chaptersBehind != null) {
        Text(
            text = stringResource(MR.strings.migrationListScreen_chaptersBehindLabel, chaptersBehind),
            overflow = TextOverflow.Ellipsis,
            maxLines = 1,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun metadataSignalLabel(signal: MetadataMatcher.Signal): String = when (signal) {
    MetadataMatcher.Signal.AUTHOR -> stringResource(MR.strings.author)
    MetadataMatcher.Signal.STATUS -> stringResource(MR.strings.status)
    MetadataMatcher.Signal.DESCRIPTION ->
        stringResource(MR.strings.migrationListScreen_signalDescription)
    MetadataMatcher.Signal.GENRES -> stringResource(MR.strings.migrationListScreen_signalGenres)
}

@Composable
fun MigrationListItemResult(
    modifier: Modifier,
    result: MigratingManga.SearchResult,
    originalChapterCount: Int? = null,
    onItemClick: (Manga) -> Unit,
    onViewOptions: () -> Unit,
) {
    Box(modifier.height(IntrinsicSize.Min)) {
        when (result) {
            MigratingManga.SearchResult.Searching -> {
                Box(
                    modifier = Modifier
                        .widthIn(max = 150.dp)
                        .fillMaxSize()
                        .aspectRatio(MangaCover.Book.ratio),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            }
            MigratingManga.SearchResult.NotFound -> {
                Column(
                    Modifier
                        .widthIn(max = 150.dp)
                        .fillMaxSize()
                        .padding(4.dp),
                ) {
                    Image(
                        painter = rememberResourceBitmapPainter(id = R.drawable.cover_error),
                        contentDescription = null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(MangaCover.Book.ratio)
                            .clip(MaterialTheme.shapes.extraSmall),
                        contentScale = ContentScale.Crop,
                    )
                    Text(
                        text = stringResource(MR.strings.migrationListScreen_noMatchFoundText),
                        modifier = Modifier.padding(MaterialTheme.padding.extraSmall),
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
            }
            MigratingManga.SearchResult.Error -> {
                // A failed pass (network, source down) is not a clean miss: same layout, but
                // the text says so and the action menu offers a retry.
                Column(
                    Modifier
                        .widthIn(max = 150.dp)
                        .fillMaxSize()
                        .padding(4.dp),
                ) {
                    Image(
                        painter = rememberResourceBitmapPainter(id = R.drawable.cover_error),
                        contentDescription = null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(MangaCover.Book.ratio)
                            .clip(MaterialTheme.shapes.extraSmall),
                        contentScale = ContentScale.Crop,
                    )
                    Text(
                        text = stringResource(MR.strings.migrationListScreen_searchErrorText),
                        modifier = Modifier.padding(MaterialTheme.padding.extraSmall),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            MigratingManga.SearchResult.ChooseDestination -> {
                // fork.79: the manual mode's resolved row — matches were found and
                // filtered but nothing is auto-selected. The middle panel says what
                // is ready (the offer lives on the «Ver opciones» sheet) and opens
                // it too: tapping anywhere on this side chooses, same as the action.
                Column(
                    Modifier
                        .widthIn(max = 150.dp)
                        .fillMaxSize()
                        .padding(4.dp),
                ) {
                    Text(
                        text = stringResource(MR.strings.migrationListScreen_chooseDestinationText),
                        modifier = Modifier.padding(MaterialTheme.padding.extraSmall),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Button(onClick = onViewOptions) {
                        Text(stringResource(MR.strings.migrationListScreen_viewOptionsActionLabel))
                    }
                }
            }
            is MigratingManga.SearchResult.Success -> {
                MigrationListItem(
                    modifier = Modifier.fillMaxSize(),
                    manga = result.manga,
                    source = result.source,
                    chapterCount = result.chapterCount,
                    latestChapter = result.latestChapter,
                    onClick = { onItemClick(result.manga) },
                    similarity = result.similarity,
                    isExactTitle = result.isExactTitle,
                    isSingleResult = result.isSingleResult,
                    originalChapterCount = originalChapterCount,
                    metadataVerdict = result.metadataVerdict,
                    chaptersBehind = result.chaptersBehind,
                    matchedByDescription = result.matchedByDescription,
                    destinationSheetBroken = result.destinationSheetBroken,
                )
            }
        }
    }
}

@Composable
private fun MigrationListItemAction(
    modifier: Modifier,
    result: MigratingManga.SearchResult,
    onSearchManually: () -> Unit,
    onSkip: () -> Unit,
    onMigrate: () -> Unit,
    onCopy: () -> Unit,
    onRetry: () -> Unit,
    onSearchByDescription: () -> Unit,
    onViewOptions: () -> Unit,
) {
    var menuExpanded by rememberSaveable { mutableStateOf(false) }
    val closeMenu = { menuExpanded = false }
    Box(modifier) {
        when (result) {
            MigratingManga.SearchResult.Searching -> {
                IconButton(onClick = onSkip) {
                    Icon(
                        imageVector = MaterialSymbols.Rounded.Close,
                        contentDescription = null,
                    )
                }
            }
            MigratingManga.SearchResult.NotFound, is MigratingManga.SearchResult.Error,
            is MigratingManga.SearchResult.Success, MigratingManga.SearchResult.ChooseDestination,
            -> {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(
                        imageVector = MaterialSymbols.Rounded.MoreVert,
                        contentDescription = null,
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = closeMenu,
                    offset = DpOffset(8.dp, (-56).dp),
                ) {
                    // fork.84: in «elige el destino» the fused menu opens with
                    // «Ver opciones» — the sheet the lone list icon used to open —
                    // and carries the standard entries below, so the row keeps
                    // every way out the other states have (the owner's order:
                    // the original menu was never his to lose in this state).
                    if (result is MigratingManga.SearchResult.ChooseDestination) {
                        DropdownMenuItem(
                            text = { Text(stringResource(MR.strings.migrationListScreen_viewOptionsActionLabel)) },
                            onClick = {
                                closeMenu()
                                onViewOptions()
                            },
                        )
                    }
                    if (result is MigratingManga.SearchResult.Error ||
                        result is MigratingManga.SearchResult.ChooseDestination
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(MR.strings.migrationListScreen_retrySearchActionLabel)) },
                            onClick = {
                                closeMenu()
                                onRetry()
                            },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(MR.strings.migrationListScreen_searchManuallyActionLabel)) },
                        onClick = {
                            closeMenu()
                            onSearchManually()
                        },
                    )
                    // «Buscar por descripción»: only when the row holds no preselected
                    // match — re-searching an exact/manual pick could lose it.
                    val showSearchByDescription = when (result) {
                        MigratingManga.SearchResult.NotFound, MigratingManga.SearchResult.Error -> true
                        is MigratingManga.SearchResult.Success -> !result.isPreselected
                        MigratingManga.SearchResult.Searching -> false
                        MigratingManga.SearchResult.ChooseDestination -> true
                    }
                    if (showSearchByDescription) {
                        DropdownMenuItem(
                            text = {
                                Text(stringResource(MR.strings.migrationListScreen_searchByDescriptionActionLabel))
                            },
                            onClick = {
                                closeMenu()
                                onSearchByDescription()
                            },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(MR.strings.migrationListScreen_skipActionLabel)) },
                        onClick = {
                            closeMenu()
                            onSkip()
                        },
                    )
                    // fork.86 (Bloque B) offered «Ver opciones» on a RESOLVED
                    // row too; the owner tested it and rejected it («una opción
                    // vacía, solo estética», 2026-12-15) — removed 2026-12-16:
                    // the sheet now belongs only to the manual mode
                    // (ChooseDestination, auto-selector off), where choosing
                    // is the whole point. A resolved row keeps «Migrar ahora»
                    // and «Copiar ahora» below.
                    if (result is MigratingManga.SearchResult.Success) {
                        DropdownMenuItem(
                            text = { Text(stringResource(MR.strings.migrationListScreen_migrateNowActionLabel)) },
                            onClick = {
                                closeMenu()
                                onMigrate()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(MR.strings.migrationListScreen_copyNowActionLabel)) },
                            onClick = {
                                closeMenu()
                                onCopy()
                            },
                        )
                    }
                }
            }
        }
    }
}
