package mihon.feature.migration.list.components

import androidx.compose.foundation.clickable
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
    onChoose: (String) -> Unit,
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
                text = stringResource(MR.strings.migrationListScreen_optionsSheetAutoPickHint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            LazyColumn {
                items(options, key = { it.candidate.manga.url }) { option ->
                    MigrationOptionRow(
                        option = option,
                        isAutoPick = option.candidate.manga.url == autoPickUrl,
                        onChoose = { onChoose(option.candidate.manga.url) },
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
    onChoose: () -> Unit,
) {
    val candidate = option.candidate
    val choosable = ManualSelectionPolicy.isChoosable(option)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = choosable, onClick = onChoose)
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
