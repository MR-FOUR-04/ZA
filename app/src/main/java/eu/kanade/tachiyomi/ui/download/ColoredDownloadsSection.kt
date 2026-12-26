package eu.kanade.tachiyomi.ui.download

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import eu.kanade.presentation.theme.VerseRadius
import eu.kanade.presentation.theme.VerseSpacing
import eu.kanade.presentation.work.rememberShowAdultContent
import eu.kanade.tachiyomi.ui.reader.enhance.ColoredChapterRecord
import eu.kanade.tachiyomi.ui.reader.enhance.EnhanceJob
import eu.kanade.tachiyomi.ui.reader.enhance.EnhanceJobState
import eu.kanade.tachiyomi.ui.reader.enhance.EnhanceQueueManager
import eu.kanade.tachiyomi.ui.reader.translate.TranslatedOfflineReaderActivity
import tachiyomi.domain.enhance.EnhanceLogic
import tachiyomi.i18n.MR
import tachiyomi.i18n.verse_enhance_adult_gate
import tachiyomi.i18n.verse_enhance_already_color
import tachiyomi.i18n.verse_enhance_cancel
import tachiyomi.i18n.verse_enhance_colored_chip
import tachiyomi.i18n.verse_enhance_delete_download
import tachiyomi.i18n.verse_enhance_done
import tachiyomi.i18n.verse_enhance_downloaded_empty
import tachiyomi.i18n.verse_enhance_enhanced_chip
import tachiyomi.i18n.verse_enhance_eta_left
import tachiyomi.i18n.verse_enhance_failed
import tachiyomi.i18n.verse_enhance_pack_unavailable
import tachiyomi.i18n.verse_enhance_pages_progress
import tachiyomi.i18n.verse_enhance_partial
import tachiyomi.i18n.verse_enhance_queued
import tachiyomi.i18n.verse_enhance_remove
import tachiyomi.i18n.verse_enhance_retry
import tachiyomi.i18n.verse_enhance_running
import tachiyomi.i18n.verse_enhance_waiting_charging
import tachiyomi.i18n.verse_enhance_waiting_pack
import tachiyomi.i18n.verse_work_hidden_title
import tachiyomi.presentation.core.components.Pill
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.text.DateFormat
import java.util.Date

/**
 * "Colored" tab of Downloads: active/partial/failed enhance-queue jobs
 * (with progress, ETA and cancel/retry/remove) above chapters written
 * to local files for offline reading. Deleting a downloaded chapter
 * only frees its files (deleteDownloaded); the registry row remains.
 * Downloaded pages are plain jpgs, so they open in the generic
 * [TranslatedOfflineReaderActivity]. Adult jobs/records are masked
 * (title/chapter hidden, opening disabled) while the content tier is
 * below ALL; no cover is rendered here, so there is none to mask.
 * Job errors are shown with existing localized strings, never raw
 * error codes.
 */
@Composable
fun ColoredDownloadsContent(
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val queueManager = remember { Injekt.get<EnhanceQueueManager>() }
    val showAdult = rememberShowAdultContent()
    val snapshot by queueManager.snapshot.collectAsState()
    // Re-derive whenever the queue snapshot changes (e.g. after delete).
    val records = remember(snapshot) { queueManager.downloadedRecords() }
    val queueJobs = remember(snapshot) {
        snapshot.jobs
            .filter {
                it.isActive ||
                    it.state == EnhanceJobState.PARTIAL ||
                    it.state == EnhanceJobState.FAILED
            }
            .sortedBy { it.createdAt }
    }

    if (records.isEmpty() && queueJobs.isEmpty()) {
        EmptyScreen(
            stringRes = MR.strings.verse_enhance_downloaded_empty,
            modifier = modifier.fillMaxSize().padding(contentPadding),
        )
        return
    }

    val layoutDirection = LocalLayoutDirection.current
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = contentPadding.calculateStartPadding(layoutDirection) + VerseSpacing.screen,
            end = contentPadding.calculateEndPadding(layoutDirection) + VerseSpacing.screen,
            top = contentPadding.calculateTopPadding() + VerseSpacing.md,
            bottom = contentPadding.calculateBottomPadding() + VerseSpacing.lg,
        ),
        verticalArrangement = Arrangement.spacedBy(VerseSpacing.md),
    ) {
        items(queueJobs, key = { "job-" + it.id }) { job ->
            EnhanceJobRow(job = job, queueManager = queueManager, showAdult = showAdult)
        }
        items(records, key = { "record-" + it.registryKey }) { record ->
            ColoredRecordRow(
                record = record,
                queueManager = queueManager,
                showAdult = showAdult,
            )
        }
    }
}

@Composable
private fun EnhanceJobRow(
    job: EnhanceJob,
    queueManager: EnhanceQueueManager,
    showAdult: Boolean,
) {
    val masked = job.isAdult && !showAdult
    Surface(
        shape = RoundedCornerShape(VerseRadius.card),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(VerseSpacing.xs),
            modifier = Modifier.fillMaxWidth().padding(
                horizontal = VerseSpacing.lg,
                vertical = VerseSpacing.md,
            ),
        ) {
            Text(
                text = if (masked) {
                    stringResource(MR.strings.verse_work_hidden_title)
                } else {
                    job.workTitle
                },
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!masked) {
                Text(
                    text = job.chapterName,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val stateText = stringResource(
                when (job.state) {
                    EnhanceJobState.QUEUED -> MR.strings.verse_enhance_queued

                    EnhanceJobState.RUNNING -> MR.strings.verse_enhance_running

                    EnhanceJobState.WAITING_PACK -> MR.strings.verse_enhance_waiting_pack

                    EnhanceJobState.WAITING_CHARGING -> MR.strings.verse_enhance_waiting_charging

                    EnhanceJobState.DONE -> MR.strings.verse_enhance_done

                    EnhanceJobState.PARTIAL -> MR.strings.verse_enhance_partial

                    EnhanceJobState.FAILED, EnhanceJobState.CANCELLED ->
                        MR.strings.verse_enhance_failed
                },
            )
            val progressText = if (job.pagesTotal > 0) {
                stringResource(
                    MR.strings.verse_enhance_pages_progress,
                    job.pagesDone,
                    job.pagesTotal,
                )
            } else {
                null
            }
            val etaSeconds = if (job.isActive) queueManager.etaSeconds(job) else null
            val etaText = if (etaSeconds != null && etaSeconds > 0) {
                stringResource(
                    MR.strings.verse_enhance_eta_left,
                    EnhanceLogic.formatEta(etaSeconds),
                )
            } else {
                null
            }
            Text(
                text = listOfNotNull(stateText, progressText, etaText).joinToString(" • "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // Localized reason for PARTIAL/FAILED jobs; raw error codes
            // (adult_blocked, fetch_failed, ...) are never shown as-is.
            val errorText = job.error?.takeIf {
                job.state == EnhanceJobState.PARTIAL ||
                    job.state == EnhanceJobState.FAILED
            }?.let { code ->
                stringResource(
                    when (code) {
                        "adult_blocked" -> MR.strings.verse_enhance_adult_gate

                        "already_color" -> MR.strings.verse_enhance_already_color

                        "pack_missing", "pack_invalid" ->
                            MR.strings.verse_enhance_pack_unavailable

                        else -> MR.strings.verse_enhance_failed
                    },
                )
            }
            if (errorText != null) {
                Text(
                    text = errorText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (job.isActive && job.pagesTotal > 0) {
                LinearProgressIndicator(
                    progress = { job.pagesDone.toFloat() / job.pagesTotal.coerceAtLeast(1) },
                    modifier = Modifier.fillMaxWidth().padding(top = VerseSpacing.sm),
                )
            }
            Row(
                horizontalArrangement = Arrangement.End,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (job.isActive) {
                    TextButton(onClick = { queueManager.cancel(job.id) }) {
                        Text(stringResource(MR.strings.verse_enhance_cancel))
                    }
                }
                if (job.state == EnhanceJobState.PARTIAL ||
                    job.state == EnhanceJobState.FAILED
                ) {
                    TextButton(
                        onClick = {
                            // Retry only the failed pages when we know them;
                            // a job that failed before fetching retries whole.
                            if (job.failedPages.isNotEmpty()) {
                                queueManager.retryFailed(job.id)
                            } else {
                                queueManager.retry(job.id)
                            }
                        },
                    ) {
                        Text(stringResource(MR.strings.verse_enhance_retry))
                    }
                    TextButton(onClick = { queueManager.remove(job.id) }) {
                        Text(stringResource(MR.strings.verse_enhance_remove))
                    }
                }
            }
        }
    }
}

@Composable
private fun ColoredRecordRow(
    record: ColoredChapterRecord,
    queueManager: EnhanceQueueManager,
    showAdult: Boolean,
) {
    val context = LocalContext.current
    val masked = record.isAdult && !showAdult
    Surface(
        shape = RoundedCornerShape(VerseRadius.card),
        color = MaterialTheme.colorScheme.surfaceContainer,
        onClick = {
            val dirPath = record.localPath
            if (!masked && !dirPath.isNullOrBlank()) {
                context.startActivity(
                    TranslatedOfflineReaderActivity.newIntent(
                        context = context,
                        dirPath = dirPath,
                        title = record.workTitle,
                        chapterName = record.chapterName,
                    ),
                )
            }
        },
        enabled = !masked,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
            modifier = Modifier.padding(
                start = VerseSpacing.lg,
                end = VerseSpacing.sm,
                top = VerseSpacing.md,
                bottom = VerseSpacing.md,
            ),
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(VerseSpacing.xs),
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = if (masked) {
                        stringResource(MR.strings.verse_work_hidden_title)
                    } else {
                        record.workTitle
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!masked) {
                    Text(
                        text = record.chapterName,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
                ) {
                    Pill(
                        text = stringResource(
                            if (record.modes.contains("COLORIZE", ignoreCase = true)) {
                                MR.strings.verse_enhance_colored_chip
                            } else {
                                MR.strings.verse_enhance_enhanced_chip
                            },
                        ),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = Formatter.formatShortFileSize(
                            context,
                            record.sizeBytes,
                        ) + " • " + DateFormat.getDateInstance(DateFormat.MEDIUM)
                            .format(Date(record.processedAt)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            IconButton(onClick = { queueManager.deleteDownloaded(record) }) {
                Icon(
                    imageVector = Icons.Outlined.Delete,
                    contentDescription = stringResource(
                        MR.strings.verse_enhance_delete_download,
                    ),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
