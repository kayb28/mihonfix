package mihon.feature.migration.list.components

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.components.AdaptiveSheet
import eu.kanade.presentation.manga.components.MangaCover
import fork.core.migration.ManualSelectionPolicy
import mihon.feature.migration.list.models.MigratingManga
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.Badge
import tachiyomi.presentation.core.components.BadgeGroup
import tachiyomi.presentation.core.i18n.stringResource

/**
 * The fork.79 «Ver opciones» sheet (the commission of 2026-12-13): the
 * already-filtered matches of one title's manual pass — cover, source, title
 * and the chapter total of each option, ordered by [ManualSelectionPolicy]
 * (the automatic pick first, marked as such). The owner touches one and that
 * option becomes the row's chosen destination; a broken-sheet option carries
 * its reason and is not choosable until the sheet loads (fork.77 correction 4
 * riding along).
 */
@Composable
fun MigrationOptionsSheet(
    onDismissRequest: () -> Unit,
    options: List<ManualSelectionPolicy.Option<MigratingManga.SearchResult.Success>>,
    autoPickUrl: String?,
    onChoose: (Long, String) -> Unit,
    onPreview: (Long) -> Unit,
    // fork.86 (Bloque B): when the sheet is opened on demand over a RESOLVED
    // row, the destination the row already holds — identified by source id
    // and URL, so a same-URL ficha on another source is not mistaken for it.
    // Null in «elige el destino», where nothing is picked yet.
    currentPickSource: Long? = null,
    currentPickUrl: String? = null,
) {
    AdaptiveSheet(onDismissRequest = onDismissRequest) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
        ) {
            Text(
                text = stringResource(MR.strings.migrationListScreen_optionsSheetTitle),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            Text(
                text = stringResource(MR.strings.migrationListScreen_optionsSheetPreviewHint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            Text(
                text = stringResource(MR.strings.migrationListScreen_optionsSheetAutoPickHint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            LazyColumn {
                items(options, key = { it.candidate.manga.source to it.candidate.manga.url }) { option ->
                    MigrationOptionRow(
                        option = option,
                        isAutoPick = option.candidate.manga.url == autoPickUrl,
                        isCurrentPick = currentPickUrl != null &&
                            option.candidate.manga.url == currentPickUrl &&
                            option.candidate.manga.source == currentPickSource,
                        onChoose = { onChoose(option.candidate.manga.source, option.candidate.manga.url) },
                        onPreview = { onPreview(option.candidate.manga.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun MigrationOptionRow(
    option: ManualSelectionPolicy.Option<MigratingManga.SearchResult.Success>,
    isAutoPick: Boolean,
    isCurrentPick: Boolean = false,
    onChoose: () -> Unit,
    onPreview: () -> Unit,
) {
    val candidate = option.candidate
    val choosable = ManualSelectionPolicy.isChoosable(option)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            // fork.83: a quick tap chooses (only when the option is choosable);
            // a long press opens the candidate's sheet to inspect it first —
            // the same gesture pair the manual search (MigrateSearchScreen)
            // already uses. Preview is not gated by choosability: looking at
            // a broken-sheet candidate is exactly how the owner judges it.
            .combinedClickable(
                onClick = { if (choosable) onChoose() },
                onLongClick = onPreview,
            )
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MangaCover.Book(
            data = candidate.manga.thumbnailUrl,
            modifier = Modifier.width(56.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = candidate.manga.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = candidate.source,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(MR.strings.migrationListScreen_optionChaptersLabel, candidate.chapterCount),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // fork.86: options are no longer discarded by chapters, so the delay
            // must be visible here — the same «Va N caps atrás» label the row uses.
            candidate.chaptersBehind?.let { chaptersBehind ->
                Text(
                    text = stringResource(MR.strings.migrationListScreen_chaptersBehindLabel, chaptersBehind),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (candidate.matchedByDescription) {
                Text(
                    text = stringResource(MR.strings.migrationListScreen_descriptionMatchBadge),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }
            if (option.destinationSheetBroken) {
                Text(
                    text = stringResource(MR.strings.migrationListScreen_optionSheetBrokenHint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
        BadgeGroup {
            if (isCurrentPick) {
                Badge(
                    text = stringResource(MR.strings.migrationListScreen_currentPickBadge),
                    color = MaterialTheme.colorScheme.primary,
                    textColor = MaterialTheme.colorScheme.onPrimary,
                )
            }
            if (isAutoPick) {
                Badge(
                    text = stringResource(MR.strings.migrationListScreen_exactMatchBadge),
                    color = MaterialTheme.colorScheme.secondary,
                    textColor = MaterialTheme.colorScheme.onSecondary,
                )
            }
        }
    }
}
