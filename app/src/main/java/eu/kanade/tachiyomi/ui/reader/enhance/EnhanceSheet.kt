package eu.kanade.tachiyomi.ui.reader.enhance

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tachiyomi.domain.enhance.EnhanceConfig
import tachiyomi.domain.enhance.EnhanceLogic
import tachiyomi.domain.enhance.EnhanceStyle
import tachiyomi.domain.items.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.items.chapter.model.Chapter
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_cancel
import tachiyomi.i18n.verse_enhance_adult_gate
import tachiyomi.i18n.verse_enhance_already_color
import tachiyomi.i18n.verse_enhance_battery_warning
import tachiyomi.i18n.verse_enhance_cache_clear
import tachiyomi.i18n.verse_enhance_cache_size
import tachiyomi.i18n.verse_enhance_cap_50
import tachiyomi.i18n.verse_enhance_charging_only
import tachiyomi.i18n.verse_enhance_compare
import tachiyomi.i18n.verse_enhance_disclaimer
import tachiyomi.i18n.verse_enhance_done
import tachiyomi.i18n.verse_enhance_download_choice_title
import tachiyomi.i18n.verse_enhance_download_offline
import tachiyomi.i18n.verse_enhance_enqueue
import tachiyomi.i18n.verse_enhance_enqueued
import tachiyomi.i18n.verse_enhance_enqueued_none
import tachiyomi.i18n.verse_enhance_failed
import tachiyomi.i18n.verse_enhance_hold_peek
import tachiyomi.i18n.verse_enhance_intensity
import tachiyomi.i18n.verse_enhance_job_progress
import tachiyomi.i18n.verse_enhance_mode_colorize
import tachiyomi.i18n.verse_enhance_mode_colorize_desc
import tachiyomi.i18n.verse_enhance_mode_enhance
import tachiyomi.i18n.verse_enhance_mode_enhance_desc
import tachiyomi.i18n.verse_enhance_mode_upscale
import tachiyomi.i18n.verse_enhance_mode_upscale_desc
import tachiyomi.i18n.verse_enhance_online_only
import tachiyomi.i18n.verse_enhance_pack_available_size
import tachiyomi.i18n.verse_enhance_pack_check
import tachiyomi.i18n.verse_enhance_pack_checking
import tachiyomi.i18n.verse_enhance_pack_delete
import tachiyomi.i18n.verse_enhance_pack_desc
import tachiyomi.i18n.verse_enhance_pack_download
import tachiyomi.i18n.verse_enhance_pack_downloading
import tachiyomi.i18n.verse_enhance_pack_error
import tachiyomi.i18n.verse_enhance_pack_installed
import tachiyomi.i18n.verse_enhance_pack_title
import tachiyomi.i18n.verse_enhance_pack_unavailable
import tachiyomi.i18n.verse_enhance_pack_wifi_only
import tachiyomi.i18n.verse_enhance_partial
import tachiyomi.i18n.verse_enhance_pick_chapters
import tachiyomi.i18n.verse_enhance_queue_current
import tachiyomi.i18n.verse_enhance_queue_title
import tachiyomi.i18n.verse_enhance_queued
import tachiyomi.i18n.verse_enhance_running
import tachiyomi.i18n.verse_enhance_select_next_10
import tachiyomi.i18n.verse_enhance_select_unread
import tachiyomi.i18n.verse_enhance_slow_device
import tachiyomi.i18n.verse_enhance_style_natural
import tachiyomi.i18n.verse_enhance_style_soft
import tachiyomi.i18n.verse_enhance_style_title
import tachiyomi.i18n.verse_enhance_style_vivid
import tachiyomi.i18n.verse_enhance_title
import tachiyomi.i18n.verse_enhance_waiting_charging
import tachiyomi.i18n.verse_enhance_waiting_pack
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt
import tachiyomi.core.common.i18n.stringResource as contextStringResource

/**
 * Enhance sheet: mode switches (enhance / AI colorize / upscale),
 * style + intensity, before/after compare on the current page,
 * on-device model-pack management, cache/battery guards, and the
 * chapter queue (current chapter or a picked batch, offline or
 * online-only). Everything is disabled behind the adult gate.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EnhanceSheet(
    manager: EnhanceManager,
    queueManager: EnhanceQueueManager,
    adultBlocked: Boolean,
    isAdultWork: Boolean,
    adultAllowed: Boolean,
    workGenres: List<String> = emptyList(),
    mangaId: Long,
    sourceId: Long,
    workTitle: String,
    coverUrl: String?,
    currentChapterId: Long,
    currentPageBytes: ByteArray?,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val config by manager.config.collectAsState()
    val packState by manager.packManager.state.collectAsState()
    val benchmarkMs by manager.benchmarkMs.collectAsState()
    val snapshot by queueManager.snapshot.collectAsState()
    val controlsEnabled = !adultBlocked

    fun update(transform: (EnhanceConfig) -> EnhanceConfig) {
        if (controlsEnabled) manager.updateConfig(transform)
    }

    // Already-color detection on the current page: colorizing a page
    // that is already in color only damages it, so the switch locks.
    // Null = unknown (not analyzed yet, no page bytes, or analysis
    // failed): fail-closed, colorize cannot be turned ON until the
    // page is proven not already color. Turning it OFF always works.
    val alreadyColor by produceState<Boolean?>(null, currentPageBytes) {
        value = currentPageBytes?.let { bytes ->
            withContext(Dispatchers.IO) {
                runCatching { manager.analyzeColor(bytes) }
                    .getOrNull()
                    ?.let { EnhanceLogic.isAlreadyColor(it) }
            }
        }
    }

    val getChapters = remember { Injekt.get<GetChaptersByMangaId>() }
    val chapters by produceState(emptyList<Chapter>(), mangaId) {
        value = withContext(Dispatchers.IO) { getChapters.await(mangaId) }
            .sortedWith(
                compareBy<Chapter> { it.chapterNumber < 0 }
                    .thenBy { it.chapterNumber },
            )
    }
    val currentChapter = chapters.firstOrNull { it.id == currentChapterId }

    var cacheBytes by remember { mutableLongStateOf(-1L) }
    LaunchedEffect(Unit) {
        cacheBytes = withContext(Dispatchers.IO) {
            runCatching { manager.cacheSizeBytes() }.getOrDefault(0L)
        }
    }
    val batteryPercent = remember { manager.batteryLevelPercent() }
    val charging = remember { manager.isCharging() }

    var showPicker by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var pendingChapters by remember { mutableStateOf<List<Chapter>?>(null) }

    fun enqueueChapters(list: List<Chapter>, downloadOffline: Boolean) {
        val jobs = list.map { chapter ->
            EnhanceQueueManager.newJob(
                mangaId = mangaId,
                sourceId = sourceId,
                workTitle = workTitle,
                coverUrl = coverUrl,
                chapterId = chapter.id,
                chapterName = chapter.name,
                chapterNumber = chapter.chapterNumber,
                chapterUrl = chapter.url,
                config = config,
                downloadOffline = downloadOffline,
                // Explicit-hentai verdict only: mature/unknown
                // jobs queue and download unmasked below ALL. The
                // queue still rechecks clearance against the
                // current tier at process time.
                isAdult = isAdultWork,
                adultAllowed = adultAllowed,
                genres = workGenres,
            )
        }
        val added = queueManager.enqueue(jobs)
        pendingChapters = null
        context.toast(
            if (added > 0) {
                context.contextStringResource(MR.strings.verse_enhance_enqueued, added)
            } else {
                context.contextStringResource(MR.strings.verse_enhance_enqueued_none)
            },
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(MR.strings.verse_enhance_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )

            if (adultBlocked) {
                Text(
                    text = stringResource(MR.strings.verse_enhance_adult_gate),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            // Mode switches: enabling any mode turns Enhance on,
            // turning the last one off turns it off.
            ModeSwitchRow(
                title = stringResource(MR.strings.verse_enhance_mode_enhance),
                description = stringResource(MR.strings.verse_enhance_mode_enhance_desc),
                checked = config.enhance,
                enabled = controlsEnabled,
                onCheckedChange = { checked ->
                    update { cfg ->
                        val next = cfg.copy(enhance = checked)
                        next.copy(enabled = next.anyMode)
                    }
                },
            )
            ModeSwitchRow(
                title = stringResource(MR.strings.verse_enhance_mode_colorize),
                description = stringResource(MR.strings.verse_enhance_mode_colorize_desc),
                checked = config.colorize,
                // Already-color locks turning colorize ON, never OFF:
                // a user who enabled it on another chapter can uncheck.
                enabled = controlsEnabled && (alreadyColor == false || config.colorize),
                onCheckedChange = { checked ->
                    update { cfg ->
                        val next = cfg.copy(colorize = checked)
                        next.copy(enabled = next.anyMode)
                    }
                },
            )
            if (alreadyColor == true) {
                Text(
                    text = stringResource(MR.strings.verse_enhance_already_color),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            ModeSwitchRow(
                title = stringResource(MR.strings.verse_enhance_mode_upscale),
                description = stringResource(MR.strings.verse_enhance_mode_upscale_desc),
                checked = config.upscale,
                enabled = controlsEnabled,
                onCheckedChange = { checked ->
                    update { cfg ->
                        val next = cfg.copy(upscale = checked)
                        next.copy(enabled = next.anyMode)
                    }
                },
            )

            Text(
                text = stringResource(MR.strings.verse_enhance_style_title),
                style = MaterialTheme.typography.titleSmall,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StyleChip(
                    label = stringResource(MR.strings.verse_enhance_style_natural),
                    selected = config.style == EnhanceStyle.NATURAL,
                    enabled = controlsEnabled,
                ) { update { it.copy(style = EnhanceStyle.NATURAL) } }
                StyleChip(
                    label = stringResource(MR.strings.verse_enhance_style_vivid),
                    selected = config.style == EnhanceStyle.VIVID,
                    enabled = controlsEnabled,
                ) { update { it.copy(style = EnhanceStyle.VIVID) } }
                StyleChip(
                    label = stringResource(MR.strings.verse_enhance_style_soft),
                    selected = config.style == EnhanceStyle.SOFT,
                    enabled = controlsEnabled,
                ) { update { it.copy(style = EnhanceStyle.SOFT) } }
            }

            // Intensity commits on release so dragging does not spam
            // config persistence or preview processing.
            var intensityDraft by remember(config.intensity) {
                mutableFloatStateOf(config.intensity)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(MR.strings.verse_enhance_intensity),
                    style = MaterialTheme.typography.titleSmall,
                )
                // Western digits always, even in Arabic UI.
                Text(text = "${(intensityDraft * 100).roundToInt()}%")
            }
            Slider(
                value = intensityDraft,
                onValueChange = { intensityDraft = it },
                onValueChangeFinished = {
                    update { it.copy(intensity = intensityDraft) }
                },
                valueRange = 0.7f..1.4f,
                enabled = controlsEnabled,
            )

            Text(
                text = stringResource(MR.strings.verse_enhance_disclaimer),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if ((benchmarkMs ?: 0L) > 4000L) {
                Text(
                    text = stringResource(MR.strings.verse_enhance_slow_device),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            // Before/after compare on the current page.
            if (currentPageBytes != null && controlsEnabled) {
                CompareSection(
                    manager = manager,
                    config = config,
                    pageBytes = currentPageBytes,
                )
            }

            // On-device model pack (colorize/upscale models).
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(MR.strings.verse_enhance_pack_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = stringResource(MR.strings.verse_enhance_pack_desc),
                    style = MaterialTheme.typography.bodySmall,
                )
                if (packState !is ModelPackState.Installed) {
                    SwitchRow(
                        title = stringResource(MR.strings.verse_enhance_pack_wifi_only),
                        checked = config.wifiOnly,
                        enabled = controlsEnabled,
                        onCheckedChange = { checked ->
                            update { it.copy(wifiOnly = checked) }
                        },
                    )
                }
                when (val state = packState) {
                    ModelPackState.NotInstalled -> {
                        OutlinedButton(
                            onClick = {
                                scope.launch { manager.packManager.refreshManifest() }
                            },
                            enabled = controlsEnabled,
                        ) {
                            Text(stringResource(MR.strings.verse_enhance_pack_check))
                        }
                    }

                    ModelPackState.Checking -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CircularProgressIndicator()
                            Text(stringResource(MR.strings.verse_enhance_pack_checking))
                        }
                    }

                    is ModelPackState.Available -> {
                        val sizeMb = formatMb(state.manifest.totalSizeBytes)
                        Text(
                            text = stringResource(
                                MR.strings.verse_enhance_pack_available_size,
                                sizeMb,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        // Explicit consent with the exact size before
                        // any download starts.
                        Button(
                            onClick = {
                                scope.launch {
                                    manager.packManager.download(config.wifiOnly)
                                }
                            },
                            enabled = controlsEnabled,
                        ) {
                            Text(
                                stringResource(
                                    MR.strings.verse_enhance_pack_download,
                                    sizeMb,
                                ),
                            )
                        }
                    }

                    is ModelPackState.Downloading -> {
                        LinearProgressIndicator(
                            progress = {
                                if (state.totalBytes > 0) {
                                    state.downloadedBytes.toFloat() / state.totalBytes
                                } else {
                                    0f
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            text = stringResource(
                                MR.strings.verse_enhance_pack_downloading,
                                formatMb(state.downloadedBytes),
                                formatMb(state.totalBytes),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        OutlinedButton(
                            onClick = { manager.packManager.cancelDownload() },
                            enabled = controlsEnabled,
                        ) {
                            Text(stringResource(MR.strings.action_cancel))
                        }
                    }

                    is ModelPackState.Installed -> {
                        Text(
                            text = stringResource(
                                MR.strings.verse_enhance_pack_installed,
                                formatMb(state.totalSizeBytes),
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        OutlinedButton(
                            onClick = {
                                scope.launch { manager.packManager.deletePack() }
                            },
                            enabled = controlsEnabled,
                        ) {
                            Text(stringResource(MR.strings.verse_enhance_pack_delete))
                        }
                    }

                    is ModelPackState.Error -> {
                        Text(
                            text = if (state.kind == "unavailable" ||
                                state.message.isNullOrBlank()
                            ) {
                                stringResource(MR.strings.verse_enhance_pack_unavailable)
                            } else {
                                stringResource(
                                    MR.strings.verse_enhance_pack_error,
                                    state.message,
                                )
                            },
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        OutlinedButton(
                            onClick = {
                                scope.launch { manager.packManager.refreshManifest() }
                            },
                            enabled = controlsEnabled,
                        ) {
                            Text(stringResource(MR.strings.verse_enhance_pack_check))
                        }
                    }
                }
            }

            if (batteryPercent in 0 until 20 && !charging) {
                Text(
                    text = stringResource(MR.strings.verse_enhance_battery_warning),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            SwitchRow(
                title = stringResource(MR.strings.verse_enhance_charging_only),
                checked = config.chargingOnly,
                enabled = controlsEnabled,
                onCheckedChange = { checked ->
                    update { it.copy(chargingOnly = checked) }
                },
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(
                        MR.strings.verse_enhance_cache_size,
                        formatSize(cacheBytes.coerceAtLeast(0L)),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
                TextButton(
                    onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) { manager.clearCache() }
                            cacheBytes = withContext(Dispatchers.IO) {
                                runCatching { manager.cacheSizeBytes() }.getOrDefault(0L)
                            }
                        }
                    },
                    enabled = controlsEnabled && cacheBytes > 0,
                ) {
                    Text(stringResource(MR.strings.verse_enhance_cache_clear))
                }
            }

            // Chapter queue: enhance whole chapters in the background.
            Text(
                text = stringResource(MR.strings.verse_enhance_queue_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { currentChapter?.let { pendingChapters = listOf(it) } },
                    enabled = controlsEnabled && config.anyMode && currentChapter != null,
                ) {
                    Text(stringResource(MR.strings.verse_enhance_queue_current))
                }
                OutlinedButton(
                    onClick = { showPicker = true },
                    enabled = controlsEnabled && config.anyMode && chapters.isNotEmpty(),
                ) {
                    Text(stringResource(MR.strings.verse_enhance_pick_chapters))
                }
            }

            val activeJobs = snapshot.jobs.filter { it.mangaId == mangaId && it.isActive }
            activeJobs.forEach { job ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = job.chapterName,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                            )
                            val remaining = (job.pagesTotal - job.pagesDone)
                                .coerceAtLeast(0)
                            val etaSeconds = EnhanceLogic.etaSeconds(
                                remaining,
                                benchmarkMs?.takeIf { it > 0 },
                                config.concurrency,
                            )
                            Text(
                                text = jobStateLabel(job),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (job.error != null) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                            Text(
                                text = stringResource(
                                    MR.strings.verse_enhance_job_progress,
                                    job.pagesDone,
                                    job.pagesTotal,
                                    etaSeconds?.let { EnhanceLogic.formatEta(it) }
                                        ?: "…",
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = { queueManager.cancel(job.id) }) {
                            Text(stringResource(MR.strings.action_cancel))
                        }
                    }
                    LinearProgressIndicator(
                        progress = {
                            if (job.pagesTotal > 0) {
                                job.pagesDone.toFloat() / job.pagesTotal
                            } else {
                                0f
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }

    if (showPicker) {
        ChapterPickerDialog(
            chapters = chapters,
            currentChapterId = currentChapterId,
            selectedIds = selectedIds,
            onSelectedChange = { selectedIds = it },
            onConfirm = {
                pendingChapters = chapters.filter { it.id in selectedIds }
                showPicker = false
            },
            onDismiss = { showPicker = false },
        )
    }

    pendingChapters?.let { list ->
        AlertDialog(
            onDismissRequest = { pendingChapters = null },
            title = {
                Text(stringResource(MR.strings.verse_enhance_download_choice_title))
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { enqueueChapters(list, downloadOffline = true) },
                        enabled = config.anyMode,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(MR.strings.verse_enhance_download_offline))
                    }
                    OutlinedButton(
                        onClick = { enqueueChapters(list, downloadOffline = false) },
                        enabled = config.anyMode,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(MR.strings.verse_enhance_online_only))
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { pendingChapters = null }) {
                    Text(stringResource(MR.strings.action_cancel))
                }
            },
        )
    }
}

/** Localized job state/error; raw backend codes never reach the UI. */
@Composable
private fun jobStateLabel(job: EnhanceJob): String {
    val error = job.error
    if (error != null) {
        return stringResource(
            when (error) {
                "adult_blocked" -> MR.strings.verse_enhance_adult_gate
                "pack_missing" -> MR.strings.verse_enhance_pack_unavailable
                else -> MR.strings.verse_enhance_failed
            },
        )
    }
    return stringResource(
        when (job.state) {
            EnhanceJobState.QUEUED -> MR.strings.verse_enhance_queued
            EnhanceJobState.RUNNING -> MR.strings.verse_enhance_running
            EnhanceJobState.WAITING_PACK -> MR.strings.verse_enhance_waiting_pack
            EnhanceJobState.WAITING_CHARGING -> MR.strings.verse_enhance_waiting_charging
            EnhanceJobState.DONE -> MR.strings.verse_enhance_done
            EnhanceJobState.PARTIAL -> MR.strings.verse_enhance_partial
            EnhanceJobState.FAILED -> MR.strings.verse_enhance_failed
            EnhanceJobState.CANCELLED -> MR.strings.action_cancel
        },
    )
}

@Composable
private fun CompareSection(
    manager: EnhanceManager,
    config: EnhanceConfig,
    pageBytes: ByteArray,
) {
    // Preview always processes, even if Enhance is currently off or
    // no mode is picked yet (falls back to plain enhance).
    val previewConfig = remember(config) {
        config.copy(
            enabled = true,
            enhance = config.enhance || !config.anyMode,
        )
    }
    val preview by produceState<Pair<Bitmap, Bitmap>?>(null, pageBytes, previewConfig) {
        // Debounce slider/style changes before burning CPU.
        delay(250L)
        value = withContext(Dispatchers.IO) {
            val original = decodeSampled(pageBytes) ?: return@withContext null
            try {
                val result = try {
                    manager.processBytes(pageBytes, previewConfig)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    null
                }
                val processed = result
                    ?.takeIf { it.appliedModes.isNotEmpty() }
                    ?.let { decodeSampled(it.bytes) }
                    ?: original
                original to processed
            } catch (e: kotlinx.coroutines.CancellationException) {
                // Never orphan the decoded preview on cancel/replace.
                if (!original.isRecycled) original.recycle()
                throw e
            }
        }
    }
    // Recycle the previous preview pair when replaced/disposed; the
    // slider recycles pairs handed to it, this covers pairs replaced
    // before/without display and the sheet closing. Alias guard: the
    // fallback processed bitmap IS the original.
    val currentPreview by rememberUpdatedState(preview)
    DisposableEffect(Unit) {
        onDispose {
            currentPreview?.let { (original, processed) ->
                if (processed !== original && !processed.isRecycled) processed.recycle()
                if (!original.isRecycled) original.recycle()
            }
        }
    }
    val peekSource = remember { MutableInteractionSource() }
    val peeking by peekSource.collectIsPressedAsState()

    Text(
        text = stringResource(MR.strings.verse_enhance_compare),
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
    )
    val pair = preview
    if (pair == null) {
        CircularProgressIndicator()
    } else {
        Box {
            EnhanceCompareSlider(original = pair.first, processed = pair.second)
            if (peeking) {
                Image(
                    bitmap = pair.first.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .matchParentSize()
                        .clip(RoundedCornerShape(12.dp)),
                )
            }
        }
        OutlinedButton(
            onClick = {},
            interactionSource = peekSource,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(MR.strings.verse_enhance_hold_peek))
        }
    }
}

@Composable
private fun ChapterPickerDialog(
    chapters: List<Chapter>,
    currentChapterId: Long,
    selectedIds: Set<Long>,
    onSelectedChange: (Set<Long>) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(MR.strings.verse_enhance_pick_chapters)) },
        text = {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(
                            MR.strings.verse_enhance_cap_50,
                            selectedIds.size,
                            EnhanceLogic.MAX_BATCH,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Row {
                        TextButton(
                            onClick = {
                                val index = chapters.indexOfFirst {
                                    it.id == currentChapterId
                                }
                                val next = if (index >= 0) {
                                    chapters.drop(index + 1).take(10)
                                } else {
                                    chapters.take(10)
                                }
                                onSelectedChange(next.map { it.id }.toSet())
                            },
                        ) {
                            Text(stringResource(MR.strings.verse_enhance_select_next_10))
                        }
                        TextButton(
                            onClick = {
                                onSelectedChange(
                                    chapters.filter { !it.read }
                                        .take(EnhanceLogic.MAX_BATCH)
                                        .map { it.id }
                                        .toSet(),
                                )
                            },
                        ) {
                            Text(stringResource(MR.strings.verse_enhance_select_unread))
                        }
                    }
                }
                LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                    items(chapters, key = { it.id }) { chapter ->
                        val checked = chapter.id in selectedIds
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { want ->
                                    onSelectedChange(
                                        when {
                                            want &&
                                                selectedIds.size < EnhanceLogic.MAX_BATCH ->
                                                selectedIds + chapter.id

                                            want -> selectedIds

                                            else -> selectedIds - chapter.id
                                        },
                                    )
                                },
                                enabled = checked ||
                                    selectedIds.size < EnhanceLogic.MAX_BATCH,
                            )
                            Text(
                                text = chapter.name,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (chapter.read) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onConfirm, enabled = selectedIds.isNotEmpty()) {
                Text(
                    stringResource(
                        MR.strings.verse_enhance_enqueue,
                        selectedIds.size,
                    ),
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(MR.strings.action_cancel))
            }
        },
    )
}

@Composable
private fun ModeSwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

@Composable
private fun SwitchRow(
    title: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

@Composable
private fun StyleChip(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        enabled = enabled,
    )
}

/** Exact pack size in MB, western digits regardless of UI locale. */
private fun formatMb(bytes: Long): String =
    String.format(Locale.US, "%.1f", bytes / (1024.0 * 1024.0))

private fun formatSize(bytes: Long): String = when {
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
    else -> "${formatMb(bytes)} MB"
}

private fun decodeSampled(bytes: ByteArray, maxDimension: Int = 1600): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (max(bounds.outWidth, bounds.outHeight) / sample > maxDimension) {
        sample *= 2
    }
    return BitmapFactory.decodeByteArray(
        bytes,
        0,
        bytes.size,
        BitmapFactory.Options().apply { inSampleSize = sample },
    )
}
