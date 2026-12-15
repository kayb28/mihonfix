package eu.kanade.presentation.browse.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.library.components.CommonMangaItemDefaults
import eu.kanade.presentation.library.components.MangaComfortableGridItem
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaCover
import tachiyomi.domain.manga.model.asMangaCover
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.Badge
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource

@Composable
fun GlobalSearchCardRow(
    titles: List<Manga>,
    // P6 description rescue: the URLs SearchViewModel.search() rescued by description —
    // the title missed, the synopsis hit. Rendered with the «Description» badge and
    // reported on the click so the migration flow can apply the strict owner rule
    // (a description match never auto-selects nor joins the bulk run).
    descriptionMatches: Set<String> = emptySet(),
    // fork.86 partial 1: per-URL chapter delay of rescued candidates (SearchViewModel's
    // chaptersBehindByUrl) — shown with the same Badge the description mark uses and
    // the migration list's own string (migrationListScreen_chaptersBehindLabel).
    chaptersBehindByUrl: Map<String, Int> = emptyMap(),
    getManga: @Composable (Manga) -> State<Manga>,
    onClick: (Manga, Boolean) -> Unit,
    onLongClick: (Manga) -> Unit,
) {
    if (titles.isEmpty()) {
        EmptyResultItem()
        return
    }

    LazyRow(
        contentPadding = PaddingValues(MaterialTheme.padding.small),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall),
    ) {
        items(titles) {
            val title by getManga(it)
            val isDescriptionMatch = it.url in descriptionMatches
            MangaItem(
                title = title.title,
                cover = title.asMangaCover(),
                isFavorite = title.favorite,
                isDescriptionMatch = isDescriptionMatch,
                chaptersBehind = chaptersBehindByUrl[it.url],
                onClick = { onClick(title, isDescriptionMatch) },
                onLongClick = { onLongClick(title) },
            )
        }
    }
}

@Composable
private fun MangaItem(
    title: String,
    cover: MangaCover,
    isFavorite: Boolean,
    isDescriptionMatch: Boolean,
    chaptersBehind: Int? = null,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    Box(modifier = Modifier.width(96.dp)) {
        MangaComfortableGridItem(
            title = title,
            titleMaxLines = 3,
            coverData = cover,
            coverBadgeStart = {
                InLibraryBadge(enabled = isFavorite)
            },
            coverBadgeEnd = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    // The rescued-by-description mark, in the tertiary colour the migration
                    // list already uses for its «Coincide por descripción» badge: the match
                    // came from the synopsis, not the title, and it must be reviewed.
                    if (isDescriptionMatch) {
                        Badge(
                            text = stringResource(MR.strings.search_description_match_badge),
                            color = MaterialTheme.colorScheme.tertiary,
                            textColor = MaterialTheme.colorScheme.onTertiary,
                        )
                    }
                    // fork.86 partial 1: the chapter delay, with the migration list's
                    // own label — a visible preference for the owner's manual pick,
                    // never a gate (an unknown count simply shows nothing).
                    if (chaptersBehind != null) {
                        Badge(
                            text = stringResource(MR.strings.migrationListScreen_chaptersBehindLabel, chaptersBehind),
                        )
                    }
                }
            },
            coverAlpha = if (isFavorite) CommonMangaItemDefaults.BrowseFavoriteCoverAlpha else 1f,
            onClick = onClick,
            onLongClick = onLongClick,
        )
    }
}

@Composable
private fun EmptyResultItem() {
    Text(
        text = stringResource(MR.strings.no_results_found),
        modifier = Modifier
            .padding(
                horizontal = MaterialTheme.padding.medium,
                vertical = MaterialTheme.padding.small,
            ),
    )
}
