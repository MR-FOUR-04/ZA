package eu.kanade.presentation.entries.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.components.EntryDownloadDropdownMenu
import eu.kanade.presentation.entries.DownloadAction
import eu.kanade.presentation.theme.VerseSpacing
import eu.kanade.presentation.theme.verseGoldTextColor
import eu.kanade.tachiyomi.animesource.model.FetchType
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_download
import tachiyomi.i18n.action_filter
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.i18n.aniyomi.anime_num_episodes
import tachiyomi.i18n.aniyomi.anime_num_seasons
import tachiyomi.i18n.aniyomi.episodes
import tachiyomi.i18n.chapters
import tachiyomi.i18n.manga_num_chapters
import tachiyomi.i18n.verse_work_chapter_search_hint
import tachiyomi.i18n.verse_work_missing_items
import tachiyomi.i18n.verse_work_select_hint
import tachiyomi.i18n.verse_work_showing_of
import tachiyomi.i18n.verse_work_sort_alpha
import tachiyomi.i18n.verse_work_sort_az
import tachiyomi.i18n.verse_work_sort_date
import tachiyomi.i18n.verse_work_sort_newest
import tachiyomi.i18n.verse_work_sort_number
import tachiyomi.i18n.verse_work_sort_oldest
import tachiyomi.i18n.verse_work_sort_source
import tachiyomi.i18n.verse_work_sort_za
import tachiyomi.presentation.core.components.material.TextButton
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource

/**
 * Chapters/episodes header: count on the left, labeled Sort, Download, and
 * Filter buttons below it. A beginner never has to guess what to tap, and
 * every list action lives in exactly this one place.
 */
@Composable
fun ItemHeader(
    enabled: Boolean,
    itemCount: Int?,
    missingItemsCount: Int,
    onClick: () -> Unit,
    isManga: Boolean,
    modifier: Modifier = Modifier,
    fetchType: FetchType = FetchType.Episodes,
    totalCount: Int? = null,
    sortLabel: String? = null,
    onSortToggle: (() -> Unit)? = null,
    onDownloadClicked: ((DownloadAction) -> Unit)? = null,
    showSelectHint: Boolean = false,
    searchQuery: String? = null,
    onSearchQueryChange: ((String) -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = VerseSpacing.screen),
        verticalArrangement = Arrangement.spacedBy(VerseSpacing.xs),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = if (itemCount == null) {
                    val count = if (isManga) MR.strings.chapters else AYMR.strings.episodes
                    stringResource(count)
                } else {
                    val pluralCount = if (isManga) {
                        MR.plurals.manga_num_chapters
                    } else {
                        when (fetchType) {
                            FetchType.Seasons -> AYMR.plurals.anime_num_seasons
                            FetchType.Episodes -> AYMR.plurals.anime_num_episodes
                        }
                    }
                    pluralStringResource(pluralCount, count = itemCount, itemCount)
                },
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (onSortToggle != null && sortLabel != null) {
                TextButton(
                    colors = ButtonDefaults.textButtonColors(contentColor = verseGoldTextColor()),
                    onClick = onSortToggle,
                    enabled = enabled,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.SwapVert,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(modifier = Modifier.width(VerseSpacing.xs))
                    Text(
                        text = sortLabel,
                        maxLines = 1,
                    )
                }
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (onDownloadClicked != null) {
                var downloadExpanded by remember { mutableStateOf(false) }
                Box {
                    TextButton(
                        colors = ButtonDefaults.textButtonColors(contentColor = verseGoldTextColor()),
                        onClick = { downloadExpanded = true },
                        enabled = enabled,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Download,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(VerseSpacing.xs))
                        Text(text = stringResource(MR.strings.action_download))
                    }
                    EntryDownloadDropdownMenu(
                        expanded = downloadExpanded,
                        onDismissRequest = { downloadExpanded = false },
                        onDownloadClicked = onDownloadClicked,
                        isManga = isManga,
                    )
                }
            }
            TextButton(
                colors = ButtonDefaults.textButtonColors(contentColor = verseGoldTextColor()),
                onClick = onClick,
                enabled = enabled,
            ) {
                Icon(
                    imageVector = Icons.Outlined.FilterList,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(VerseSpacing.xs))
                Text(text = stringResource(MR.strings.action_filter))
            }
            if (searchQuery != null && onSearchQueryChange != null) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { onSearchQueryChange(it.filter { c -> c.isDigit() || c == '.' }) },
                    placeholder = {
                        Text(
                            text = stringResource(MR.strings.verse_work_chapter_search_hint),
                            maxLines = 1,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Search,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
            }
            if (totalCount != null && itemCount != null && totalCount > itemCount) {
                Text(
                    text = stringResource(MR.strings.verse_work_showing_of, itemCount, totalCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        MissingItemsWarning(missingItemsCount)
        if (showSelectHint) {
            Text(
                text = stringResource(MR.strings.verse_work_select_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Sort button label naming the actual sort mode and direction, e.g.
 * "By number · Newest first". Source order has no direction wording.
 */
@Composable
fun entrySortLabel(
    sorting: Long,
    descending: Boolean,
    isManga: Boolean,
    isSeasons: Boolean = false,
): String {
    val mode = when {
        isSeasons -> when (sorting) {
            Anime.SEASON_SORT_SEASON -> MR.strings.verse_work_sort_number
            Anime.SEASON_SORT_UPLOAD -> MR.strings.verse_work_sort_date
            Anime.SEASON_SORT_ALPHABET -> MR.strings.verse_work_sort_alpha
            else -> MR.strings.verse_work_sort_source
        }

        isManga -> when (sorting) {
            Manga.CHAPTER_SORTING_NUMBER -> MR.strings.verse_work_sort_number
            Manga.CHAPTER_SORTING_UPLOAD_DATE -> MR.strings.verse_work_sort_date
            Manga.CHAPTER_SORTING_ALPHABET -> MR.strings.verse_work_sort_alpha
            else -> MR.strings.verse_work_sort_source
        }

        else -> when (sorting) {
            Anime.EPISODE_SORTING_NUMBER -> MR.strings.verse_work_sort_number
            Anime.EPISODE_SORTING_UPLOAD_DATE -> MR.strings.verse_work_sort_date
            Anime.EPISODE_SORTING_ALPHABET -> MR.strings.verse_work_sort_alpha
            else -> MR.strings.verse_work_sort_source
        }
    }
    val modeLabel = stringResource(mode)
    val isSourceOrder = when {
        isSeasons -> sorting == Anime.SEASON_SORT_SOURCE
        isManga -> sorting == Manga.CHAPTER_SORTING_SOURCE
        else -> sorting == Anime.EPISODE_SORTING_SOURCE
    }
    if (isSourceOrder) return modeLabel
    val isAlphabetical = when {
        isSeasons -> sorting == Anime.SEASON_SORT_ALPHABET
        isManga -> sorting == Manga.CHAPTER_SORTING_ALPHABET
        else -> sorting == Anime.EPISODE_SORTING_ALPHABET
    }
    val directionLabel = stringResource(
        when {
            isAlphabetical && descending -> MR.strings.verse_work_sort_za
            isAlphabetical -> MR.strings.verse_work_sort_az
            descending -> MR.strings.verse_work_sort_newest
            else -> MR.strings.verse_work_sort_oldest
        },
    )
    return "$modeLabel · $directionLabel"
}

@Composable
private fun MissingItemsWarning(count: Int) {
    if (count == 0) {
        return
    }

    // Plain information, not an alarm: some sources simply skip numbers.
    Text(
        text = stringResource(MR.strings.verse_work_missing_items, count),
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
