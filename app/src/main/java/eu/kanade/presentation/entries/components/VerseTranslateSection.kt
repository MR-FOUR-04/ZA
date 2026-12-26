package eu.kanade.presentation.entries.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.work.rememberShowAdultContent
import eu.kanade.tachiyomi.extension.manga.MangaExtensionManager
import eu.kanade.tachiyomi.ui.entries.manga.MangaScreenModel
import eu.kanade.tachiyomi.ui.reader.ReaderActivity
import eu.kanade.tachiyomi.ui.reader.translate.TranslateEtaTracker
import eu.kanade.tachiyomi.ui.reader.translate.TranslateJob
import eu.kanade.tachiyomi.ui.reader.translate.TranslateJobState
import eu.kanade.tachiyomi.ui.reader.translate.TranslateLogic
import eu.kanade.tachiyomi.ui.reader.translate.TranslateQueueManager
import kotlinx.coroutines.delay
import mihon.domain.extension.manga.model.MangaContentWarning
import tachiyomi.domain.work.AdultPolicy
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_cancel
import tachiyomi.i18n.verse_panel_adult_gate
import tachiyomi.i18n.verse_translate_already
import tachiyomi.i18n.verse_translate_animated_unsupported
import tachiyomi.i18n.verse_translate_cache_missing
import tachiyomi.i18n.verse_translate_cancel
import tachiyomi.i18n.verse_translate_cap_50
import tachiyomi.i18n.verse_translate_chapters_action
import tachiyomi.i18n.verse_translate_delete
import tachiyomi.i18n.verse_translate_done
import tachiyomi.i18n.verse_translate_download_choice_title
import tachiyomi.i18n.verse_translate_download_offline
import tachiyomi.i18n.verse_translate_empty
import tachiyomi.i18n.verse_translate_enqueue
import tachiyomi.i18n.verse_translate_enqueue_none
import tachiyomi.i18n.verse_translate_eta_left
import tachiyomi.i18n.verse_translate_failed
import tachiyomi.i18n.verse_translate_next_10
import tachiyomi.i18n.verse_translate_online_only
import tachiyomi.i18n.verse_translate_pages_progress
import tachiyomi.i18n.verse_translate_partial_failed
import tachiyomi.i18n.verse_translate_pick_title
import tachiyomi.i18n.verse_translate_queued
import tachiyomi.i18n.verse_translate_quota_warning
import tachiyomi.i18n.verse_translate_remaining_today
import tachiyomi.i18n.verse_translate_remove
import tachiyomi.i18n.verse_translate_retranslate
import tachiyomi.i18n.verse_translate_retry
import tachiyomi.i18n.verse_translate_select_all_unread
import tachiyomi.i18n.verse_translate_style_dialect
import tachiyomi.i18n.verse_translate_style_formal
import tachiyomi.i18n.verse_translate_tab
import tachiyomi.i18n.verse_translate_waiting_auth
import tachiyomi.i18n.verse_translate_waiting_limit
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/**
 * "Translated" section on the work detail page: only chapters already
 * translated for this work (persisted registry), live queue progress with
 * ETA/countdown, and a multi-select scheduler. Self-contained: collects
 * [TranslateQueueManager] itself, so detail-screen integration is a
 * single item insertion in each layout.
 */
@Composable
fun VerseTranslateChaptersButton(
    state: MangaScreenModel.State.Success,
    modifier: Modifier = Modifier,
) {
    var showPicker by remember { mutableStateOf(false) }
    val queueManager = remember { Injekt.get<TranslateQueueManager>() }
    Button(onClick = { showPicker = true }, modifier = modifier.fillMaxWidth()) {
        Text(stringResource(MR.strings.verse_translate_chapters_action))
    }
    if (showPicker) {
        TranslateChapterPickerDialog(
            state = state,
            queueManager = queueManager,
            onDismissRequest = { showPicker = false },
        )
    }
}

@Composable
fun VerseTranslateSection(
    state: MangaScreenModel.State.Success,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val queueManager = remember { Injekt.get<TranslateQueueManager>() }
    val snapshot by queueManager.snapshot.collectAsState()
    val quota by queueManager.translator.quota.collectAsState()
    val stats by TranslateEtaTracker.stats.collectAsState()
    var showPicker by remember { mutableStateOf(false) }

    val workKey = TranslateLogic.workKey(state.manga.source, state.manga.id)
    val translated = snapshot.registry
        .filter { it.workKey == workKey }
        .sortedByDescending { it.chapterNumber }
    val workJobs = snapshot.jobs.filter { it.workKey == workKey }
    val activeJobs = workJobs.filter {
        it.isActive && it.state != TranslateJobState.PARTIAL
    }
    val partialJobs = workJobs.filter { it.state == TranslateJobState.PARTIAL }
    val failedJobs = workJobs.filter { it.state == TranslateJobState.FAILED }

    // One-second tick so ETA / limit countdowns move in real time.
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(activeJobs.isNotEmpty()) {
        while (activeJobs.isNotEmpty()) {
            nowMs = System.currentTimeMillis()
            delay(1_000L)
        }
    }

    Column(modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text(
                    text = stringResource(MR.strings.verse_translate_tab),
                    style = MaterialTheme.typography.titleMedium,
                )
                quota.chaptersRemaining?.let { remaining ->
                    Text(
                        text = stringResource(
                            MR.strings.verse_translate_remaining_today,
                            remaining,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Button(onClick = { showPicker = true }) {
                Text(stringResource(MR.strings.verse_translate_chapters_action))
            }
        }

        activeJobs.forEach { job ->
            TranslateJobRow(
                job = job,
                nowMs = nowMs,
                etaSeconds = stats.etaSeconds(job.remainingPages),
                onCancel = { queueManager.cancel(job.id) },
                onRetry = null,
                onRemove = null,
            )
        }
        partialJobs.forEach { job ->
            TranslateJobRow(
                job = job,
                nowMs = nowMs,
                etaSeconds = null,
                onCancel = null,
                onRetry = { queueManager.retryFailed(job.id) },
                onRemove = { queueManager.remove(job.id) },
            )
        }
        failedJobs.forEach { job ->
            TranslateJobRow(
                job = job,
                nowMs = nowMs,
                etaSeconds = null,
                onCancel = null,
                onRetry = { queueManager.retry(job.id) },
                onRemove = { queueManager.remove(job.id) },
            )
        }

        if (translated.isEmpty() && activeJobs.isEmpty() &&
            partialJobs.isEmpty() && failedJobs.isEmpty()
        ) {
            Text(
                text = stringResource(MR.strings.verse_translate_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 12.dp),
            )
        }

        translated.forEach { record ->
            val cachePresent = queueManager.recordCachePresent(record)
            Column(modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            context.startActivity(
                                ReaderActivity.newTranslatedIntent(
                                    context = context,
                                    mangaId = record.mangaId,
                                    chapterId = record.chapterId,
                                    targetLang = record.targetLang,
                                    style = record.style,
                                ),
                            )
                        },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = record.chapterName,
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Text(
                            text = DateFormat.getDateInstance(DateFormat.MEDIUM)
                                .format(Date(record.translatedAt)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (!cachePresent) {
                            Text(
                                text = stringResource(
                                    MR.strings.verse_translate_cache_missing,
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                    AssistChip(
                        onClick = {},
                        label = { Text(languageDisplayName(record.targetLang)) },
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.End,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    TextButton(onClick = { queueManager.deleteTranslated(record) }) {
                        Text(stringResource(MR.strings.verse_translate_delete))
                    }
                    // Cache gone: retranslation is the primary action;
                    // the row itself still opens the chapter.
                    if (!cachePresent) {
                        Button(onClick = { queueManager.retranslate(record) }) {
                            Text(stringResource(MR.strings.verse_translate_retranslate))
                        }
                    } else {
                        TextButton(onClick = { queueManager.retranslate(record) }) {
                            Text(stringResource(MR.strings.verse_translate_retranslate))
                        }
                    }
                }
            }
        }
    }

    if (showPicker) {
        TranslateChapterPickerDialog(
            state = state,
            queueManager = queueManager,
            onDismissRequest = { showPicker = false },
        )
    }
}

@Composable
private fun TranslateJobRow(
    job: TranslateJob,
    nowMs: Long,
    etaSeconds: Long?,
    onCancel: (() -> Unit)?,
    onRetry: (() -> Unit)?,
    onRemove: (() -> Unit)?,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = job.chapterName,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = languageDisplayName(job.targetLang),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val statusText = when (job.state) {
            TranslateJobState.WAITING_LIMIT -> {
                val remainingSec = ((job.resumeAtMs - nowMs) / 1000L).coerceAtLeast(0L)
                stringResource(
                    MR.strings.verse_translate_waiting_limit,
                    TranslateLogic.formatEta(remainingSec),
                )
            }

            TranslateJobState.PARTIAL -> if (job.error == "animated_unsupported") {
                stringResource(
                    MR.strings.verse_translate_partial_failed,
                    job.failedPages.size,
                ) + " • " + stringResource(MR.strings.verse_translate_animated_unsupported)
            } else {
                stringResource(
                    MR.strings.verse_translate_partial_failed,
                    job.failedPages.size,
                )
            }

            TranslateJobState.WAITING_AUTH ->
                stringResource(MR.strings.verse_translate_waiting_auth)

            TranslateJobState.WAITING_ADULT ->
                stringResource(MR.strings.verse_panel_adult_gate)

            TranslateJobState.FAILED -> if (job.error == "animated_unsupported") {
                stringResource(MR.strings.verse_translate_animated_unsupported)
            } else {
                stringResource(MR.strings.verse_translate_failed)
            }

            TranslateJobState.QUEUED -> stringResource(MR.strings.verse_translate_queued)

            TranslateJobState.DONE -> stringResource(MR.strings.verse_translate_done)

            else -> {
                val base = stringResource(
                    MR.strings.verse_translate_pages_progress,
                    job.pagesDone,
                    job.pagesTotal,
                )
                if (etaSeconds != null && etaSeconds > 0) {
                    base + " • " + stringResource(
                        MR.strings.verse_translate_eta_left,
                        TranslateLogic.formatEta(etaSeconds),
                    )
                } else {
                    base
                }
            }
        }
        Text(
            text = statusText,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (job.isActive && job.pagesTotal > 0) {
            LinearProgressIndicator(
                progress = { job.pagesDone.toFloat() / job.pagesTotal.coerceAtLeast(1) },
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            )
        }
        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
            onRetry?.let {
                TextButton(onClick = it) {
                    Text(stringResource(MR.strings.verse_translate_retry))
                }
            }
            onRemove?.let {
                TextButton(onClick = it) {
                    Text(stringResource(MR.strings.verse_translate_remove))
                }
            }
            onCancel?.let {
                TextButton(onClick = it) {
                    Text(stringResource(MR.strings.verse_translate_cancel))
                }
            }
        }
    }
}

@Composable
private fun TranslateChapterPickerDialog(
    state: MangaScreenModel.State.Success,
    queueManager: TranslateQueueManager,
    onDismissRequest: () -> Unit,
) {
    val snapshot by queueManager.snapshot.collectAsState()
    val quota by queueManager.translator.quota.collectAsState()
    val readerConfig = remember { queueManager.translator.config.value }
    var targetLang by remember { mutableStateOf(readerConfig.targetLang) }
    // Dialect style only applies to Arabic; anything else is formal.
    var style by remember {
        mutableStateOf(
            if (readerConfig.targetLang == "ar") readerConfig.style else "formal",
        )
    }
    var selectedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var enqueueNone by remember { mutableStateOf(false) }
    // Single explicit-hentai verdict for enqueue (owner policy:
    // mature/unknown enqueue freely below ALL).
    val showAdult = rememberShowAdultContent()
    val workGenres = remember(state.manga.id, state.metadata) {
        (state.manga.genre.orEmpty() + state.metadata?.genres.orEmpty()).distinct()
    }
    val explicitWork = remember(state.manga.id, state.metadata) {
        val sourceIsNsfw = try {
            Injekt.get<MangaExtensionManager>()
                .installedExtensionsFlow.value.any { extension ->
                    extension.contentWarning == MangaContentWarning.NSFW &&
                        extension.sources.any { source ->
                            runCatching { source.id }.getOrNull() == state.manga.source
                        }
                }
        } catch (_: Exception) {
            false
        }
        AdultPolicy.isExplicitHentai(
            entryGenres = state.manga.genre,
            metadataGenres = state.metadata?.genres,
            metadataIsAdult = state.metadata?.isAdult == true,
            metadataConfidence = state.metadata?.matchConfidence ?: 0,
            sourceIsNsfw = sourceIsNsfw,
        )
    }
    val explicitBlocked = explicitWork && !showAdult
    var showDownloadChoice by remember { mutableStateOf(false) }
    val maxBatch = 50

    // Selected chapters vs today's remaining chapter quota (warning only).
    val chaptersRemaining = quota.chaptersRemaining

    // Oldest first, matching the download sheet.
    val chapters = remember(state.chapters) {
        state.chapters.sortedByDescending { it.chapter.sourceOrder }
    }
    fun isDone(chapterId: Long): Boolean = snapshot.registry.any {
        it.registryKey == TranslateLogic.registryKey(
            state.manga.id,
            chapterId,
            targetLang,
            style,
        )
    }
    fun isQueued(chapterId: Long): Boolean = snapshot.jobs.any {
        it.isActive && it.registryKey() == TranslateLogic.registryKey(
            state.manga.id,
            chapterId,
            targetLang,
            style,
        )
    }

    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text(stringResource(MR.strings.verse_translate_pick_title)) },
        text = {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TranslateLogic.offeredLanguages.forEach { lang ->
                        FilterChip(
                            selected = targetLang == lang,
                            onClick = {
                                targetLang = lang
                                if (lang != "ar") style = "formal"
                                selectedIds = emptySet()
                                enqueueNone = false
                            },
                            label = { Text(languageDisplayName(lang)) },
                        )
                    }
                }
                if (targetLang == "ar") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = style == "formal",
                            onClick = { style = "formal" },
                            label = {
                                Text(stringResource(MR.strings.verse_translate_style_formal))
                            },
                        )
                        FilterChip(
                            selected = style == "dialect",
                            onClick = { style = "dialect" },
                            label = {
                                Text(stringResource(MR.strings.verse_translate_style_dialect))
                            },
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TextButton(
                        onClick = {
                            selectedIds = chapters
                                .filter {
                                    !it.chapter.read && !isDone(it.chapter.id) &&
                                        !isQueued(it.chapter.id)
                                }
                                .take(maxBatch)
                                .map { it.chapter.id }
                                .toSet()
                        },
                    ) {
                        Text(stringResource(MR.strings.verse_translate_select_all_unread))
                    }
                    TextButton(
                        onClick = {
                            selectedIds = chapters
                                .filter {
                                    !it.chapter.read && !isDone(it.chapter.id) &&
                                        !isQueued(it.chapter.id)
                                }
                                .take(10)
                                .map { it.chapter.id }
                                .toSet()
                        },
                    ) {
                        Text(stringResource(MR.strings.verse_translate_next_10))
                    }
                }
                Text(
                    text = stringResource(
                        MR.strings.verse_translate_cap_50,
                        selectedIds.size,
                        maxBatch,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (selectedIds.size >= maxBatch) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                LazyColumn(modifier = Modifier.heightIn(max = 380.dp)) {
                    items(chapters, key = { it.chapter.id }) { item ->
                        val chapter = item.chapter
                        val done = isDone(chapter.id)
                        val queued = isQueued(chapter.id)
                        val selectable = !done && !queued &&
                            (chapter.id in selectedIds || selectedIds.size < maxBatch)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = selectable) {
                                    selectedIds = if (chapter.id in selectedIds) {
                                        selectedIds - chapter.id
                                    } else {
                                        selectedIds + chapter.id
                                    }
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = done || queued || chapter.id in selectedIds,
                                onCheckedChange = if (selectable) {
                                    { checked ->
                                        selectedIds = if (checked) {
                                            selectedIds + chapter.id
                                        } else {
                                            selectedIds - chapter.id
                                        }
                                    }
                                } else {
                                    null
                                },
                                enabled = selectable,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = chapter.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                when {
                                    done -> Text(
                                        text = stringResource(
                                            MR.strings.verse_translate_already,
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )

                                    queued -> Text(
                                        text = stringResource(
                                            MR.strings.verse_translate_queued,
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
                if (chaptersRemaining != null && selectedIds.isNotEmpty() &&
                    selectedIds.size > chaptersRemaining
                ) {
                    Text(
                        text = stringResource(
                            MR.strings.verse_translate_quota_warning,
                            selectedIds.size,
                            chaptersRemaining,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                if (explicitBlocked) {
                    Text(
                        text = stringResource(MR.strings.verse_panel_adult_gate),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                if (enqueueNone) {
                    Text(
                        text = stringResource(MR.strings.verse_translate_enqueue_none),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = selectedIds.isNotEmpty() && !explicitBlocked,
                onClick = { showDownloadChoice = true },
            ) {
                Text(
                    stringResource(MR.strings.verse_translate_enqueue, selectedIds.size),
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismissRequest) {
                Text(stringResource(MR.strings.action_cancel))
            }
        },
    )

    if (showDownloadChoice) {
        fun enqueueBatch(downloadOffline: Boolean) {
            val jobs = chapters
                .filter { it.chapter.id in selectedIds }
                .take(maxBatch)
                .map { item ->
                    TranslateQueueManager.newJob(
                        mangaId = state.manga.id,
                        sourceId = state.manga.source,
                        workTitle = state.manga.title,
                        coverUrl = state.manga.thumbnailUrl,
                        chapterId = item.chapter.id,
                        chapterName = item.chapter.name,
                        chapterNumber = item.chapter.chapterNumber,
                        chapterUrl = item.chapter.url,
                        targetLang = targetLang,
                        style = style,
                        sourceLang = state.source.lang,
                        downloadOffline = downloadOffline,
                        isAdult = explicitWork,
                        genres = workGenres,
                    )
                }
            val added = queueManager.enqueue(jobs)
            showDownloadChoice = false
            if (added == 0) {
                // Nothing was queued (already translated/queued):
                // keep the picker open and say so.
                enqueueNone = true
            } else {
                onDismissRequest()
            }
        }
        AlertDialog(
            onDismissRequest = { showDownloadChoice = false },
            title = {
                Text(stringResource(MR.strings.verse_translate_download_choice_title))
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { enqueueBatch(downloadOffline = true) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(MR.strings.verse_translate_download_offline))
                    }
                    TextButton(
                        onClick = { enqueueBatch(downloadOffline = false) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(MR.strings.verse_translate_online_only))
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showDownloadChoice = false }) {
                    Text(stringResource(MR.strings.action_cancel))
                }
            },
        )
    }
}

private fun languageDisplayName(code: String): String {
    val locale = Locale.forLanguageTag(code)
    return locale.getDisplayLanguage(locale)
        .replaceFirstChar { it.titlecase(locale) }
        .ifBlank { code }
}
