package eu.kanade.presentation.entries.components

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.theme.VerseRadius
import eu.kanade.presentation.theme.VerseSpacing
import eu.kanade.presentation.theme.components.VerseFilterChip
import eu.kanade.presentation.theme.components.VersePrimaryButton
import eu.kanade.presentation.theme.components.VerseSecondaryButton
import eu.kanade.presentation.theme.verseAccentTextColor
import eu.kanade.tachiyomi.util.storage.DiskUtil
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.domain.download.AnimeQualitySelector
import tachiyomi.domain.storage.service.StorageManager
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_cancel
import tachiyomi.i18n.action_delete
import tachiyomi.i18n.action_pause
import tachiyomi.i18n.action_resume
import tachiyomi.i18n.verse_dl_sheet_all
import tachiyomi.i18n.verse_dl_sheet_auto_quality
import tachiyomi.i18n.verse_dl_sheet_download_all
import tachiyomi.i18n.verse_dl_sheet_download_selected
import tachiyomi.i18n.verse_dl_sheet_downloaded
import tachiyomi.i18n.verse_dl_sheet_downloading
import tachiyomi.i18n.verse_dl_sheet_empty_filter
import tachiyomi.i18n.verse_dl_sheet_eta_min
import tachiyomi.i18n.verse_dl_sheet_eta_sec
import tachiyomi.i18n.verse_dl_sheet_free_space
import tachiyomi.i18n.verse_dl_sheet_not_downloaded
import tachiyomi.i18n.verse_dl_sheet_paused
import tachiyomi.i18n.verse_dl_sheet_quality
import tachiyomi.i18n.verse_dl_sheet_quality_fallback
import tachiyomi.i18n.verse_dl_sheet_quality_loading
import tachiyomi.i18n.verse_dl_sheet_queued
import tachiyomi.i18n.verse_dl_sheet_selected_summary
import tachiyomi.i18n.verse_dl_sheet_used_space
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

enum class VerseDownloadFilter {
    ALL,
    NOT_DOWNLOADED,
    DOWNLOADED,
}

data class VerseDownloadItem(
    val id: Long,
    val title: String,
    val subtitle: String?,
    val isDownloaded: Boolean,
    val isDownloading: Boolean,
    val isQueued: Boolean,
    val progress: Int,
    val estimatedBytes: Long,
)

data class VerseDownloadFallbackNotice(
    val episodeName: String,
    val requestedResolution: Int,
    val actualResolution: Int?,
)

/**
 * Polished bottom sheet for batch & single downloading of chapters or episodes.
 *
 * Displays cover + used/free storage header, optional anime quality selector
 * backed by the source's actual supported streams, live download speed/ETA
 * banner with pause/cancel, filter chips (All / Not Downloaded / Downloaded),
 * per-item selection & progress, and sticky Download Selected / Download All actions.
 */
@Composable
fun VerseDownloadSheet(
    title: String,
    coverData: Any?,
    items: List<VerseDownloadItem>,
    usedBytes: Long,
    speedBytesPerSec: Long,
    isDownloaderRunning: Boolean,
    isAnime: Boolean,
    selectedQuality: Int = AnimeQualitySelector.QUALITY_AUTO,
    availableQualities: List<AnimeQualitySelector.QualityOption> = emptyList(),
    isLoadingQualities: Boolean = false,
    fallbackNotice: VerseDownloadFallbackNotice? = null,
    onSelectQuality: ((Int) -> Unit)? = null,
    onDownloadSelected: (List<Long>) -> Unit,
    onDownloadAll: (List<Long>) -> Unit,
    onDeleteItem: (Long) -> Unit,
    onCancelItem: (Long) -> Unit,
    onTogglePause: () -> Unit,
    onCancelActive: () -> Unit,
    onDismissRequest: () -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val storageManager = remember { Injekt.get<StorageManager>() }

    var activeFilter by remember { mutableStateOf(VerseDownloadFilter.ALL) }
    var selectedIds by remember { mutableStateOf(setOf<Long>()) }
    var freeBytes by remember { mutableLongStateOf(-1L) }

    LaunchedEffect(Unit) {
        freeBytes = withIOContext {
            val dir = storageManager.getDownloadsDirectory()
            dir?.let { DiskUtil.getAvailableStorageSpace(it) } ?: -1L
        }
    }

    val downloadedCount = remember(items) { items.count { it.isDownloaded } }
    val notDownloadedItems = remember(items) {
        items.filter { !it.isDownloaded && !it.isDownloading && !it.isQueued }
    }
    val activeItems = remember(items) { items.filter { it.isDownloading || it.isQueued } }

    // Keep selection clean when items finish downloading or change.
    val validSelectableIds = remember(notDownloadedItems) { notDownloadedItems.map { it.id }.toSet() }
    val effectiveSelectedIds = remember(selectedIds, validSelectableIds) {
        selectedIds.intersect(validSelectableIds)
    }

    val filteredItems = remember(items, activeFilter) {
        when (activeFilter) {
            VerseDownloadFilter.ALL -> items
            VerseDownloadFilter.NOT_DOWNLOADED -> items.filter { !it.isDownloaded }
            VerseDownloadFilter.DOWNLOADED -> items.filter { it.isDownloaded }
        }
    }

    val selectedEstimatedBytes = remember(notDownloadedItems, effectiveSelectedIds) {
        notDownloadedItems
            .filter { it.id in effectiveSelectedIds }
            .sumOf { it.estimatedBytes }
    }

    val activeRemainingBytes = remember(activeItems) {
        activeItems.sumOf { item ->
            val fractionLeft = ((100 - item.progress.coerceIn(0, 100)) / 100.0)
            (item.estimatedBytes * fractionLeft).toLong().coerceAtLeast(0L)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
        ) {
            // Header: cover + title + used/free storage
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = VerseSpacing.screen, vertical = VerseSpacing.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(VerseSpacing.md),
            ) {
                ItemCover.Book(
                    data = coverData,
                    shape = RoundedCornerShape(VerseRadius.cover),
                    modifier = Modifier.width(56.dp),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(VerseSpacing.xs),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(VerseSpacing.xs),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Storage,
                            contentDescription = null,
                            tint = verseAccentTextColor(),
                            modifier = Modifier.size(16.dp),
                        )
                        val usedText = if (usedBytes > 0L) {
                            stringResource(
                                MR.strings.verse_dl_sheet_used_space,
                                Formatter.formatShortFileSize(context, usedBytes),
                            )
                        } else {
                            null
                        }
                        val freeText = if (freeBytes > 0L) {
                            stringResource(
                                MR.strings.verse_dl_sheet_free_space,
                                Formatter.formatShortFileSize(context, freeBytes),
                            )
                        } else {
                            null
                        }
                        val storageLine = listOfNotNull(usedText, freeText).joinToString(" · ")
                        if (storageLine.isNotEmpty()) {
                            Text(
                                text = storageLine,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                            )
                        }
                    }
                }
            }

            // Anime quality selector row
            if (isAnime && onSelectQuality != null) {
                Spacer(modifier = Modifier.height(VerseSpacing.sm))
                AnimeQualityRow(
                    selectedQuality = selectedQuality,
                    availableQualities = availableQualities,
                    isLoading = isLoadingQualities,
                    onSelectQuality = onSelectQuality,
                )
            }

            // Graceful fallback notice if an anime episode lacked chosen quality
            if (fallbackNotice != null) {
                Spacer(modifier = Modifier.height(VerseSpacing.sm))
                val actualLabel = fallbackNotice.actualResolution?.let { "${it}p" }
                    ?: stringResource(MR.strings.verse_dl_sheet_auto_quality)
                Surface(
                    shape = RoundedCornerShape(VerseRadius.card),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = VerseSpacing.screen),
                ) {
                    Text(
                        text = stringResource(
                            MR.strings.verse_dl_sheet_quality_fallback,
                            "${fallbackNotice.requestedResolution}p",
                            fallbackNotice.episodeName,
                            actualLabel,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(VerseSpacing.md),
                    )
                }
            }

            // Live active download banner
            if (activeItems.isNotEmpty()) {
                Spacer(modifier = Modifier.height(VerseSpacing.sm))
                ActiveDownloadBanner(
                    activeItems = activeItems,
                    speedBytesPerSec = speedBytesPerSec,
                    remainingBytes = activeRemainingBytes,
                    isDownloaderRunning = isDownloaderRunning,
                    onTogglePause = onTogglePause,
                    onCancelActive = onCancelActive,
                )
            }

            // Filter chips: All / Not Downloaded / Downloaded
            Spacer(modifier = Modifier.height(VerseSpacing.sm))
            LazyRow(
                contentPadding = PaddingValues(horizontal = VerseSpacing.screen),
                horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
            ) {
                item {
                    VerseFilterChip(
                        label = "${stringResource(MR.strings.verse_dl_sheet_all)} (${items.size})",
                        selected = activeFilter == VerseDownloadFilter.ALL,
                        onClick = { activeFilter = VerseDownloadFilter.ALL },
                    )
                }
                item {
                    val notDlCount = items.size - downloadedCount
                    VerseFilterChip(
                        label = "${stringResource(MR.strings.verse_dl_sheet_not_downloaded)} ($notDlCount)",
                        selected = activeFilter == VerseDownloadFilter.NOT_DOWNLOADED,
                        onClick = { activeFilter = VerseDownloadFilter.NOT_DOWNLOADED },
                    )
                }
                item {
                    VerseFilterChip(
                        label = "${stringResource(MR.strings.verse_dl_sheet_downloaded)} ($downloadedCount)",
                        selected = activeFilter == VerseDownloadFilter.DOWNLOADED,
                        onClick = { activeFilter = VerseDownloadFilter.DOWNLOADED },
                    )
                }
            }

            Spacer(modifier = Modifier.height(VerseSpacing.sm))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Scrollable chapter / episode rows
            if (filteredItems.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                        .padding(horizontal = VerseSpacing.screen),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(MR.strings.verse_dl_sheet_empty_filter),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 340.dp),
                    contentPadding = PaddingValues(vertical = VerseSpacing.xs),
                ) {
                    items(filteredItems, key = { it.id }) { item ->
                        DownloadSheetItemRow(
                            item = item,
                            checked = item.id in effectiveSelectedIds,
                            onToggleChecked = {
                                if (!item.isDownloaded && !item.isDownloading && !item.isQueued) {
                                    selectedIds = if (item.id in selectedIds) {
                                        selectedIds - item.id
                                    } else {
                                        selectedIds + item.id
                                    }
                                }
                            },
                            onDelete = { onDeleteItem(item.id) },
                            onCancel = { onCancelItem(item.id) },
                        )
                    }
                }
            }

            // Sticky footer
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(horizontal = VerseSpacing.screen, vertical = VerseSpacing.md),
                verticalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
            ) {
                if (effectiveSelectedIds.isNotEmpty()) {
                    val estSize = Formatter.formatShortFileSize(context, selectedEstimatedBytes)
                    Text(
                        text = stringResource(
                            MR.strings.verse_dl_sheet_selected_summary,
                            effectiveSelectedIds.size,
                            estSize,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    VersePrimaryButton(
                        text = stringResource(MR.strings.verse_dl_sheet_download_selected),
                        icon = Icons.Outlined.Download,
                        enabled = effectiveSelectedIds.isNotEmpty(),
                        onClick = {
                            val orderedIds = notDownloadedItems
                                .map { it.id }
                                .filter { it in effectiveSelectedIds }
                            if (orderedIds.isNotEmpty()) {
                                onDownloadSelected(orderedIds)
                                selectedIds = emptySet()
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                    VerseSecondaryButton(
                        text = stringResource(MR.strings.verse_dl_sheet_download_all),
                        enabled = notDownloadedItems.isNotEmpty(),
                        onClick = {
                            val allIds = notDownloadedItems.map { it.id }
                            if (allIds.isNotEmpty()) {
                                onDownloadAll(allIds)
                                selectedIds = emptySet()
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun AnimeQualityRow(
    selectedQuality: Int,
    availableQualities: List<AnimeQualitySelector.QualityOption>,
    isLoading: Boolean,
    onSelectQuality: (Int) -> Unit,
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(VerseSpacing.xs),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = VerseSpacing.screen),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(VerseSpacing.xs),
        ) {
            Icon(
                imageVector = Icons.Outlined.HighQuality,
                contentDescription = null,
                tint = verseAccentTextColor(),
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = stringResource(MR.strings.verse_dl_sheet_quality),
                style = MaterialTheme.typography.titleSmall,
            )
            if (isLoading) {
                Spacer(modifier = Modifier.width(VerseSpacing.xs))
                CircularProgressIndicator(
                    color = verseAccentTextColor(),
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = stringResource(MR.strings.verse_dl_sheet_quality_loading),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = VerseSpacing.screen),
            horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
        ) {
            item {
                VerseFilterChip(
                    label = stringResource(MR.strings.verse_dl_sheet_auto_quality),
                    selected = selectedQuality == AnimeQualitySelector.QUALITY_AUTO,
                    onClick = { onSelectQuality(AnimeQualitySelector.QUALITY_AUTO) },
                )
            }
            items(availableQualities, key = { it.resolution }) { option ->
                val sizeLabel = Formatter.formatShortFileSize(context, option.estimatedBytes)
                VerseFilterChip(
                    label = "${option.label} (~$sizeLabel)",
                    selected = selectedQuality == option.resolution,
                    onClick = { onSelectQuality(option.resolution) },
                )
            }
        }
    }
}

@Composable
private fun ActiveDownloadBanner(
    activeItems: List<VerseDownloadItem>,
    speedBytesPerSec: Long,
    remainingBytes: Long,
    isDownloaderRunning: Boolean,
    onTogglePause: () -> Unit,
    onCancelActive: () -> Unit,
) {
    val context = LocalContext.current
    val current = activeItems.firstOrNull { it.isDownloading } ?: activeItems.first()
    val overallProgress = remember(activeItems) {
        activeItems.map { it.progress.coerceIn(0, 100) }.average().toFloat() / 100f
    }
    val speedText = if (isDownloaderRunning && speedBytesPerSec > 0L) {
        "${Formatter.formatShortFileSize(context, speedBytesPerSec)}/s"
    } else {
        null
    }
    val etaSeconds = if (isDownloaderRunning && speedBytesPerSec > 0L && remainingBytes > 0L) {
        (remainingBytes / speedBytesPerSec).coerceAtLeast(1L)
    } else {
        null
    }
    val etaText = etaSeconds?.let { secs ->
        if (secs >= 60L) {
            stringResource(MR.strings.verse_dl_sheet_eta_min, (secs / 60L).toInt())
        } else {
            stringResource(MR.strings.verse_dl_sheet_eta_sec, secs.toInt())
        }
    }
    val statusText = if (isDownloaderRunning) {
        stringResource(MR.strings.verse_dl_sheet_downloading, activeItems.size)
    } else {
        stringResource(MR.strings.verse_dl_sheet_paused)
    }
    val metricsLine = listOfNotNull(statusText, speedText, etaText).joinToString(" · ")

    Surface(
        shape = RoundedCornerShape(VerseRadius.card),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = VerseSpacing.screen),
    ) {
        Column(
            modifier = Modifier.padding(VerseSpacing.md),
            verticalArrangement = Arrangement.spacedBy(VerseSpacing.xs),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = current.title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = metricsLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val pauseLabel = stringResource(
                    if (isDownloaderRunning) MR.strings.action_pause else MR.strings.action_resume,
                )
                IconButton(
                    onClick = onTogglePause,
                    modifier = Modifier.semantics { contentDescription = pauseLabel },
                ) {
                    Icon(
                        imageVector = if (isDownloaderRunning) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                        contentDescription = null,
                        tint = verseAccentTextColor(),
                    )
                }
                val cancelLabel = stringResource(MR.strings.action_cancel)
                IconButton(
                    onClick = onCancelActive,
                    modifier = Modifier.semantics { contentDescription = cancelLabel },
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            LinearProgressIndicator(
                progress = { overallProgress.coerceIn(0f, 1f) },
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(VerseRadius.pill)),
            )
        }
    }
}

@Composable
private fun DownloadSheetItemRow(
    item: VerseDownloadItem,
    checked: Boolean,
    onToggleChecked: () -> Unit,
    onDelete: () -> Unit,
    onCancel: () -> Unit,
) {
    val context = LocalContext.current
    val selectable = !item.isDownloaded && !item.isDownloading && !item.isQueued
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(enabled = selectable, onClick = onToggleChecked)
            .padding(horizontal = VerseSpacing.screen, vertical = VerseSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
    ) {
        when {
            item.isDownloaded -> {
                Icon(
                    imageVector = Icons.Filled.CheckCircle,
                    contentDescription = null,
                    tint = verseAccentTextColor(),
                    modifier = Modifier.size(24.dp),
                )
            }

            item.isDownloading || item.isQueued -> {
                CircularProgressIndicator(
                    progress = { (item.progress.coerceIn(0, 100)) / 100f },
                    color = verseAccentTextColor(),
                    strokeWidth = 2.5.dp,
                    modifier = Modifier.size(24.dp),
                )
            }

            else -> {
                Checkbox(
                    checked = checked,
                    onCheckedChange = { onToggleChecked() },
                    colors = CheckboxDefaults.colors(
                        checkedColor = MaterialTheme.colorScheme.primary,
                        checkmarkColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val statusSub = when {
                item.isDownloading -> "${item.progress.coerceIn(0, 100)}%"
                item.isQueued -> stringResource(MR.strings.verse_dl_sheet_queued)
                item.isDownloaded -> stringResource(MR.strings.verse_dl_sheet_downloaded)
                else -> "~${Formatter.formatShortFileSize(context, item.estimatedBytes)}"
            }
            val combinedSub = listOfNotNull(item.subtitle?.takeIf { it.isNotBlank() }, statusSub)
                .joinToString(" · ")
            Text(
                text = combinedSub,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (item.isDownloading) {
                LinearProgressIndicator(
                    progress = { (item.progress.coerceIn(0, 100)) / 100f },
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(VerseRadius.pill)),
                )
            }
        }

        if (item.isDownloaded) {
            val deleteLabel = stringResource(MR.strings.action_delete)
            IconButton(
                onClick = onDelete,
                modifier = Modifier.semantics { contentDescription = deleteLabel },
            ) {
                Icon(
                    imageVector = Icons.Outlined.Delete,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else if (item.isDownloading || item.isQueued) {
            val cancelLabel = stringResource(MR.strings.action_cancel)
            IconButton(
                onClick = onCancel,
                modifier = Modifier.semantics { contentDescription = cancelLabel },
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
