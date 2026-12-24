package eu.kanade.presentation.entries.anime.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.automirrored.outlined.LabelOff
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.BookmarkRemove
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Done
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FileDownloadOff
import androidx.compose.material.icons.outlined.NewLabel
import androidx.compose.material.icons.outlined.RemoveDone
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import coil3.request.ImageRequest
import coil3.request.crossfade
import eu.kanade.presentation.entries.components.DotSeparatorText
import eu.kanade.presentation.entries.components.ItemCover
import eu.kanade.presentation.theme.VerseRadius
import eu.kanade.presentation.theme.verseGoldTextColor
import eu.kanade.tachiyomi.data.download.anime.model.AnimeDownload
import me.saket.swipe.SwipeableActionsBox
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_bookmark
import tachiyomi.i18n.action_cancel
import tachiyomi.i18n.action_delete
import tachiyomi.i18n.action_download
import tachiyomi.i18n.action_filter_bookmarked
import tachiyomi.i18n.action_remove_bookmark
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.i18n.aniyomi.action_fillermark_episode
import tachiyomi.i18n.aniyomi.action_mark_as_seen
import tachiyomi.i18n.aniyomi.action_mark_as_unseen
import tachiyomi.i18n.aniyomi.action_remove_fillermark_episode
import tachiyomi.i18n.aniyomi.filler
import tachiyomi.i18n.unread
import tachiyomi.i18n.verse_work_next
import tachiyomi.i18n.verse_work_read_less
import tachiyomi.i18n.verse_work_read_more
import tachiyomi.i18n.verse_work_watched_state
import tachiyomi.presentation.core.components.material.TextButton
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.secondaryItemAlpha
import tachiyomi.presentation.core.util.selectedBackground

@Composable
fun AnimeEpisodeListItem(
    title: String,
    date: String?,
    watchProgress: String?,
    scanlator: String?,
    summary: String?,
    previewUrl: String?,
    seen: Boolean,
    bookmark: Boolean,
    fillermark: Boolean,
    selected: Boolean,
    isAnyEpisodeSelected: Boolean,
    downloadIndicatorEnabled: Boolean,
    downloadStateProvider: () -> AnimeDownload.State,
    downloadProgressProvider: () -> Int,
    episodeSwipeStartAction: LibraryPreferences.EpisodeSwipeAction,
    episodeSwipeEndAction: LibraryPreferences.EpisodeSwipeAction,
    onLongClick: () -> Unit,
    onClick: () -> Unit,
    onDownloadClick: ((EpisodeDownloadAction) -> Unit)?,
    onEpisodeSwipe: (LibraryPreferences.EpisodeSwipeAction) -> Unit,
    modifier: Modifier = Modifier,
    episodeNumberLabel: String? = null,
    coverUrl: String? = null,
    isNextUnseen: Boolean = false,
) {
    val start = getSwipeAction(
        action = episodeSwipeStartAction,
        seen = seen,
        bookmark = bookmark,
        fillermark = fillermark,
        downloadState = downloadStateProvider(),
        background = MaterialTheme.colorScheme.surfaceContainerHigh,
        onSwipe = { onEpisodeSwipe(episodeSwipeStartAction) },
    )
    val end = getSwipeAction(
        action = episodeSwipeEndAction,
        seen = seen,
        bookmark = bookmark,
        fillermark = fillermark,
        downloadState = downloadStateProvider(),
        background = MaterialTheme.colorScheme.surfaceContainerHigh,
        onSwipe = { onEpisodeSwipe(episodeSwipeEndAction) },
    )

    SwipeableActionsBox(
        modifier = modifier.clipToBounds(),
        startActions = listOfNotNull(start),
        endActions = listOfNotNull(end),
        swipeThreshold = swipeActionThreshold,
        backgroundUntilSwipeThreshold = MaterialTheme.colorScheme.surfaceContainerLowest,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .selectedBackground(selected)
                .then(
                    if (isNextUnseen && !selected) {
                        Modifier.background(
                            MaterialTheme.colorScheme.surfaceContainerHigh,
                        )
                    } else {
                        Modifier
                    },
                )
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = onLongClick,
                )
                .padding(start = 16.dp, top = 12.dp, end = 8.dp, bottom = 12.dp),
        ) {
            // Episodes with a preview already show artwork; in the
            // text-only layouts the slot shows the work's cover instead
            // of a number badge (the number stays in the title text).
            if (previewUrl.isNullOrBlank()) {
                EpisodeCoverThumbnail(
                    coverUrl = coverUrl,
                    contentDescription = episodeNumberLabel ?: "",
                    isNextUnseen = isNextUnseen,
                    seen = seen,
                )
                Spacer(modifier = Modifier.width(12.dp))
            }
            if (previewUrl.isNullOrBlank() && summary.isNullOrBlank()) {
                SimpleEpisodeListItemImpl(
                    title = title,
                    date = date,
                    watchProgress = watchProgress,
                    fillermark = fillermark,
                    scanlator = scanlator,
                    seen = seen,
                    bookmark = bookmark,
                    isNextUnseen = isNextUnseen,
                    downloadIndicatorEnabled = downloadIndicatorEnabled,
                    downloadStateProvider = downloadStateProvider,
                    downloadProgressProvider = downloadProgressProvider,
                    onDownloadClick = onDownloadClick,
                )
                return@Row
            }

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    EpisodeThumbnail(previewUrl = previewUrl)

                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            val titleLines = if (previewUrl == null) 1 else 2
                            Text(
                                text = title,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f),
                                maxLines = titleLines,
                                minLines = titleLines,
                                overflow = TextOverflow.Ellipsis,
                                color = if (seen) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            )

                            if (isNextUnseen) {
                                NextEpisodeChip()
                            }

                            if (previewUrl == null) {
                                BookmarkDownloadIcons(
                                    bookmark = bookmark,
                                    downloadIndicatorEnabled = downloadIndicatorEnabled,
                                    downloadStateProvider = downloadStateProvider,
                                    downloadProgressProvider = downloadProgressProvider,
                                    onDownloadClick = onDownloadClick,
                                )
                            }
                        }

                        EpisodeSummary(
                            seen = seen,
                            isAnyEpisodeSelected = isAnyEpisodeSelected,
                            summary = summary,
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    EpisodeInformation(
                        seen = seen,
                        date = date,
                        watchProgress = watchProgress,
                        fillermark = fillermark,
                        scanlator = scanlator,
                    )

                    if (previewUrl != null) {
                        BookmarkDownloadIcons(
                            bookmark = bookmark,
                            downloadIndicatorEnabled = downloadIndicatorEnabled,
                            downloadStateProvider = downloadStateProvider,
                            downloadProgressProvider = downloadProgressProvider,
                            onDownloadClick = onDownloadClick,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Fixed 46dp cover slot (the old number-badge footprint). Next-unseen
 * gets a primary ring on top of the row background and "Next" chip; seen
 * episodes dim like their titles. A missing cover falls back to a play
 * icon on a neutral surface — never a number. A cover that fails to
 * load shows ItemCover's error artwork.
 */
@Composable
private fun EpisodeCoverThumbnail(
    coverUrl: String?,
    contentDescription: String,
    isNextUnseen: Boolean,
    seen: Boolean,
) {
    val shape = RoundedCornerShape(VerseRadius.cover)
    Box(
        modifier = Modifier
            .size(46.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(
                width = if (isNextUnseen) 2.dp else 1.dp,
                color = if (isNextUnseen) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                },
                shape = shape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (!coverUrl.isNullOrBlank()) {
            ItemCover.Square(
                data = ImageRequest.Builder(LocalContext.current)
                    .data(coverUrl)
                    .crossfade(true)
                    .build(),
                contentDescription = contentDescription,
                shape = shape,
                modifier = Modifier
                    .size(46.dp)
                    .then(if (seen) Modifier.alpha(0.55f) else Modifier),
            )
        } else {
            Icon(
                imageVector = Icons.Filled.PlayArrow,
                contentDescription = contentDescription,
                modifier = Modifier.size(22.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun NextEpisodeChip() {
    Text(
        text = stringResource(MR.strings.verse_work_next),
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onPrimary,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.primary)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

@Composable
private fun RowScope.SimpleEpisodeListItemImpl(
    title: String,
    date: String?,
    watchProgress: String?,
    fillermark: Boolean,
    scanlator: String?,
    seen: Boolean,
    bookmark: Boolean,
    isNextUnseen: Boolean,
    downloadIndicatorEnabled: Boolean,
    downloadStateProvider: () -> AnimeDownload.State,
    downloadProgressProvider: () -> Int,
    onDownloadClick: ((EpisodeDownloadAction) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.weight(1f),
        verticalArrangement = Arrangement.spacedBy(if (fillermark) 0.dp else 4.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (!seen) {
                Icon(
                    imageVector = Icons.Filled.Circle,
                    contentDescription = stringResource(MR.strings.unread),
                    modifier = Modifier.height(8.dp),
                    tint = verseGoldTextColor(),
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (seen) FontWeight.Normal else FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = if (seen) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (isNextUnseen) {
                NextEpisodeChip()
            }
        }

        EpisodeInformation(
            seen = seen,
            date = date,
            watchProgress = watchProgress,
            fillermark = fillermark,
            scanlator = scanlator,
        )
    }

    BookmarkDownloadIcons(
        bookmark = bookmark,
        downloadIndicatorEnabled = downloadIndicatorEnabled,
        downloadStateProvider = downloadStateProvider,
        downloadProgressProvider = downloadProgressProvider,
        onDownloadClick = onDownloadClick,
    )
}

@Composable
private fun getSwipeAction(
    action: LibraryPreferences.EpisodeSwipeAction,
    seen: Boolean,
    bookmark: Boolean,
    fillermark: Boolean,
    downloadState: AnimeDownload.State,
    background: Color,
    onSwipe: () -> Unit,
): me.saket.swipe.SwipeAction? {
    return when (action) {
        LibraryPreferences.EpisodeSwipeAction.ToggleSeen -> swipeAction(
            icon = if (!seen) Icons.Outlined.Done else Icons.Outlined.RemoveDone,
            contentDescription = stringResource(
                if (!seen) AYMR.strings.action_mark_as_seen else AYMR.strings.action_mark_as_unseen,
            ),
            background = background,
            isUndo = seen,
            onSwipe = onSwipe,
        )

        LibraryPreferences.EpisodeSwipeAction.ToggleBookmark -> swipeAction(
            icon = if (!bookmark) Icons.Outlined.BookmarkAdd else Icons.Outlined.BookmarkRemove,
            contentDescription = stringResource(
                if (!bookmark) MR.strings.action_bookmark else MR.strings.action_remove_bookmark,
            ),
            background = background,
            isUndo = bookmark,
            onSwipe = onSwipe,
        )

        LibraryPreferences.EpisodeSwipeAction.ToggleFillermark -> swipeAction(
            icon = if (!fillermark) Icons.Outlined.NewLabel else Icons.AutoMirrored.Outlined.LabelOff,
            contentDescription = stringResource(
                if (!fillermark) {
                    AYMR.strings.action_fillermark_episode
                } else {
                    AYMR.strings.action_remove_fillermark_episode
                },
            ),
            background = background,
            isUndo = fillermark,
            onSwipe = onSwipe,
        )

        LibraryPreferences.EpisodeSwipeAction.Download -> swipeAction(
            icon = when (downloadState) {
                AnimeDownload.State.NOT_DOWNLOADED, AnimeDownload.State.ERROR -> Icons.Outlined.Download
                AnimeDownload.State.QUEUE, AnimeDownload.State.DOWNLOADING -> Icons.Outlined.FileDownloadOff
                AnimeDownload.State.DOWNLOADED -> Icons.Outlined.Delete
            },
            contentDescription = stringResource(
                when (downloadState) {
                    AnimeDownload.State.DOWNLOADED -> MR.strings.action_delete
                    AnimeDownload.State.QUEUE, AnimeDownload.State.DOWNLOADING -> MR.strings.action_cancel
                    else -> MR.strings.action_download
                },
            ),
            background = background,
            onSwipe = onSwipe,
        )

        LibraryPreferences.EpisodeSwipeAction.Disabled -> null
    }
}

@Composable
fun NextEpisodeAiringListItem(
    title: String,
    date: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.padding(start = 16.dp, top = 12.dp, end = 8.dp, bottom = 12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Next airing episode: gold marks the upcoming item.
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = verseGoldTextColor(),
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row {
                ProvideTextStyle(
                    value = MaterialTheme.typography.bodySmall,
                ) {
                    Text(
                        text = date,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private fun swipeAction(
    onSwipe: () -> Unit,
    icon: ImageVector,
    contentDescription: String,
    background: Color,
    isUndo: Boolean = false,
): me.saket.swipe.SwipeAction {
    return me.saket.swipe.SwipeAction(
        icon = {
            Icon(
                modifier = Modifier.padding(16.dp),
                imageVector = icon,
                tint = contentColorFor(background),
                contentDescription = contentDescription,
            )
        },
        background = background,
        onSwipe = onSwipe,
        isUndo = isUndo,
    )
}

private val swipeActionThreshold = 56.dp

@Composable
private fun EpisodeThumbnail(
    previewUrl: String?,
) {
    if (previewUrl != null) {
        // Fixed width: the row looks the same on every panel and never
        // crowds the title on narrow phones.
        ItemCover.Thumb(
            modifier = Modifier
                .width(132.dp)
                .padding(end = 8.dp),
            data = ImageRequest.Builder(LocalContext.current)
                .data(previewUrl)
                .crossfade(true)
                .build(),
        )
    }
}

@Composable
private fun EpisodeSummary(
    seen: Boolean,
    isAnyEpisodeSelected: Boolean,
    summary: String?,
) {
    var expandSummary by rememberSaveable(summary) { mutableStateOf(false) }
    var hasOverflow by remember { mutableStateOf(false) }
    if (summary != null) {
        Column {
            Text(
                text = summary,
                style = MaterialTheme.typography.bodySmall,
                maxLines = if (expandSummary) Int.MAX_VALUE else 3,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                onTextLayout = { result ->
                    if (!expandSummary) {
                        hasOverflow = result.hasVisualOverflow
                    }
                },
                // No clickable on the summary itself: tapping the row
                // must always play the episode. Expanding lives on the
                // dedicated chevron button below.
                modifier = Modifier.padding(bottom = 4.dp, start = 4.dp, end = 4.dp),
            )
            if ((hasOverflow || expandSummary) && !isAnyEpisodeSelected) {
                TextButton(
                    colors = ButtonDefaults.textButtonColors(contentColor = verseGoldTextColor()),
                    onClick = { expandSummary = !expandSummary },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(
                        text = stringResource(
                            if (expandSummary) {
                                MR.strings.verse_work_read_less
                            } else {
                                MR.strings.verse_work_read_more
                            },
                        ),
                    )
                    Icon(
                        imageVector = if (expandSummary) {
                            Icons.Outlined.ExpandLess
                        } else {
                            Icons.Outlined.ExpandMore
                        },
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun EpisodeInformation(
    seen: Boolean,
    date: String?,
    watchProgress: String?,
    fillermark: Boolean,
    scanlator: String?,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        val subtitleStyle = MaterialTheme.typography.bodySmall
            .merge(color = MaterialTheme.colorScheme.onSurfaceVariant)
        ProvideTextStyle(value = subtitleStyle) {
            if (seen) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = stringResource(MR.strings.verse_work_watched_state),
                    modifier = Modifier
                        .size(14.dp)
                        .padding(end = 2.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(MR.strings.verse_work_watched_state),
                    maxLines = 1,
                    modifier = Modifier.padding(end = 4.dp),
                )
                if (date != null || watchProgress != null || scanlator != null || fillermark) {
                    DotSeparatorText()
                }
            }
            if (fillermark) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Label,
                    contentDescription = stringResource(AYMR.strings.filler),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = subtitleStyle.alpha),
                    modifier = Modifier.padding(end = 4.dp),
                )
                Text(
                    text = stringResource(AYMR.strings.filler),
                    maxLines = 1,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = subtitleStyle.alpha),
                    modifier = Modifier.padding(end = 4.dp),
                )
            }
            if (date != null) {
                Text(
                    text = date,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (watchProgress != null || scanlator != null) DotSeparatorText()
            }
            if (watchProgress != null) {
                // Progress keeps the subtitle weight so it stays readable.
                Text(
                    text = watchProgress,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontWeight = FontWeight.Medium,
                )
                if (scanlator != null) DotSeparatorText()
            }
            if (scanlator != null) {
                Text(
                    text = scanlator,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun BookmarkDownloadIcons(
    bookmark: Boolean,
    downloadIndicatorEnabled: Boolean,
    downloadStateProvider: () -> AnimeDownload.State,
    downloadProgressProvider: () -> Int,
    onDownloadClick: ((EpisodeDownloadAction) -> Unit)?,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (bookmark) {
            Icon(
                imageVector = Icons.Filled.Bookmark,
                contentDescription = stringResource(MR.strings.action_filter_bookmarked),
                modifier = Modifier
                    .secondaryItemAlpha()
                    .padding(start = 4.dp),
                tint = verseGoldTextColor(),
            )
        }

        // No download handler (local/stub source): no dead icon at all.
        if (onDownloadClick != null) {
            EpisodeDownloadIndicator(
                enabled = downloadIndicatorEnabled,
                modifier = Modifier
                    .padding(start = 4.dp),
                downloadStateProvider = downloadStateProvider,
                downloadProgressProvider = downloadProgressProvider,
                onClick = onDownloadClick,
            )
        }
    }
}

@Preview
@Composable
fun AnimeEpisodeListItemPreview() {
    AnimeEpisodeListItem(
        title = "Ep. 1 - To You, 2000 Years in the Future: The Fall of Zhiganshina (1)",
        date = "7/4/13",
        watchProgress = null,
        scanlator = null,
        summary = "As Titans continue to rampage, the townspeople gather at the inner gate. But a new Titan breaks " +
            "through and this one is unlike the others. Source: crunchyroll",
        previewUrl = null,
        seen = false,
        bookmark = false,
        fillermark = true,
        selected = false,
        isAnyEpisodeSelected = false,
        downloadIndicatorEnabled = true,
        downloadStateProvider = { AnimeDownload.State.NOT_DOWNLOADED },
        downloadProgressProvider = { 0 },
        episodeSwipeStartAction = LibraryPreferences.EpisodeSwipeAction.Disabled,
        episodeSwipeEndAction = LibraryPreferences.EpisodeSwipeAction.Disabled,
        onLongClick = {},
        onClick = {},
        onDownloadClick = {},
        onEpisodeSwipe = {},
    )
}
