package eu.kanade.tachiyomi.ui.ai

import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import eu.kanade.presentation.theme.VerseBrickRed
import eu.kanade.presentation.theme.VerseBrickRedDeep
import eu.kanade.presentation.theme.VerseRadius
import eu.kanade.presentation.theme.VerseSpacing
import eu.kanade.presentation.theme.components.VersePrimaryButton
import eu.kanade.presentation.theme.verseAccentTextColor
import eu.kanade.presentation.work.workTypeLabel
import kotlinx.coroutines.delay
import tachiyomi.domain.ai.VerseAiCardRef
import tachiyomi.domain.ai.VerseAiConversation
import tachiyomi.domain.ai.VerseAiMemory
import tachiyomi.domain.ai.VerseAiStepKind
import tachiyomi.domain.ai.VerseAiStepStatus
import tachiyomi.domain.ai.VerseAiThinkingStep
import tachiyomi.domain.entries.anime.model.AnimeCover
import tachiyomi.domain.entries.manga.model.MangaCover
import tachiyomi.domain.work.model.WorkType
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_cancel
import tachiyomi.i18n.action_edit
import tachiyomi.i18n.verse_ai_drawer_history_empty
import tachiyomi.i18n.verse_ai_drawer_new_chat
import tachiyomi.i18n.verse_ai_drawer_saved_info
import tachiyomi.i18n.verse_ai_drawer_search_chats
import tachiyomi.i18n.verse_ai_memories_empty
import tachiyomi.i18n.verse_ai_memories_subtitle
import tachiyomi.i18n.verse_ai_step_searching
import tachiyomi.i18n.verse_ai_step_understanding
import tachiyomi.i18n.verse_ai_step_writing
import tachiyomi.i18n.verse_ai_thinking
import tachiyomi.i18n.verse_delete
import tachiyomi.i18n.verse_library_done
import tachiyomi.i18n.verse_save
import tachiyomi.i18n.verse_sync_failed
import tachiyomi.i18n.verse_synced
import tachiyomi.i18n.verse_syncing
import tachiyomi.presentation.core.components.material.TextButton
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.api.get

/**
 * Verse AI thinking indicator:
 * - Fixed brick-red AI star emblem with pulsing rings + rotating dashed ring (respects reduced motion)
 * - Main status line with animated dots (dots appear ONLY on the main line)
 * - Real step rows underneath:
 *   done = check, active = breathing circle with expanding white arc, pending = static circle
 */
@Composable
internal fun VerseAiThinkingIndicator(
    steps: List<VerseAiThinkingStep>,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val reducedMotion = remember(context) {
        try {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        } catch (_: Exception) {
            false
        }
    }

    var dotCount by remember { mutableIntStateOf(1) }
    LaunchedEffect(reducedMotion) {
        if (reducedMotion) {
            dotCount = 3
            return@LaunchedEffect
        }
        while (true) {
            delay(420L)
            dotCount = (dotCount % 3) + 1
        }
    }

    val transition = rememberInfiniteTransition(label = "verseAiThinking")
    val ringRotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4800, easing = LinearEasing),
        ),
        label = "dashedRingRotation",
    )
    val pulseScale by transition.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulseScale",
    )
    val arcSweep by transition.animateFloat(
        initialValue = 60f,
        targetValue = 270f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "activeArcSweep",
    )

    val effectiveRotation = if (reducedMotion) 0f else ringRotation
    val effectivePulse = if (reducedMotion) 1f else pulseScale
    val effectiveArcSweep = if (reducedMotion) 210f else arcSweep
    val accentColor = verseAccentTextColor()

    Surface(
        shape = RoundedCornerShape(VerseRadius.card),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(VerseSpacing.md),
            verticalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(VerseSpacing.md),
            ) {
                Box(
                    modifier = Modifier.size(44.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(modifier = Modifier.size(44.dp)) {
                        val center = Offset(size.width / 2f, size.height / 2f)
                        drawCircle(
                            color = VerseBrickRed.copy(alpha = 0.16f),
                            radius = (size.minDimension / 2f) * effectivePulse.coerceAtMost(1.0f),
                            center = center,
                        )
                        rotate(degrees = effectiveRotation, pivot = center) {
                            drawCircle(
                                color = accentColor.copy(alpha = 0.7f),
                                radius = size.minDimension / 2f - 2.dp.toPx(),
                                center = center,
                                style = Stroke(
                                    width = 1.5.dp.toPx(),
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)),
                                ),
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(VerseBrickRed, VerseBrickRedDeep),
                                ),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                Text(
                    text = "${stringResource(MR.strings.verse_ai_thinking)}${".".repeat(dotCount)}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(start = 8.dp),
            ) {
                steps.forEach { step ->
                    val label = when (step.kind) {
                        VerseAiStepKind.UNDERSTANDING -> stringResource(MR.strings.verse_ai_step_understanding)
                        VerseAiStepKind.SEARCHING_SOURCES -> stringResource(MR.strings.verse_ai_step_searching)
                        VerseAiStepKind.WRITING_REPLY -> stringResource(MR.strings.verse_ai_step_writing)
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
                    ) {
                        when (step.status) {
                            VerseAiStepStatus.DONE -> {
                                Icon(
                                    imageVector = Icons.Outlined.CheckCircle,
                                    contentDescription = null,
                                    tint = accentColor,
                                    modifier = Modifier.size(16.dp),
                                )
                            }

                            VerseAiStepStatus.ACTIVE -> {
                                Canvas(modifier = Modifier.size(16.dp)) {
                                    val r = (size.minDimension / 2f) * (0.85f + (effectivePulse - 0.85f) * 0.4f)
                                    drawCircle(
                                        color = VerseBrickRed.copy(alpha = 0.85f),
                                        radius = r,
                                    )
                                    val arcPad = 3.dp.toPx()
                                    drawArc(
                                        color = Color.White,
                                        startAngle = effectiveRotation,
                                        sweepAngle = effectiveArcSweep,
                                        useCenter = false,
                                        topLeft = Offset(arcPad, arcPad),
                                        size = Size(size.width - arcPad * 2, size.height - arcPad * 2),
                                        style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round),
                                    )
                                }
                            }

                            VerseAiStepStatus.PENDING -> {
                                val muted = MaterialTheme.colorScheme.outlineVariant
                                Canvas(modifier = Modifier.size(16.dp)) {
                                    drawCircle(
                                        color = muted,
                                        radius = size.minDimension / 2f - 2.dp.toPx(),
                                        style = Stroke(width = 1.5.dp.toPx()),
                                    )
                                }
                            }
                        }
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodySmall,
                            color = when (step.status) {
                                VerseAiStepStatus.ACTIVE -> MaterialTheme.colorScheme.onSurface

                                VerseAiStepStatus.DONE -> MaterialTheme.colorScheme.onSurfaceVariant

                                VerseAiStepStatus.PENDING -> MaterialTheme.colorScheme.onSurfaceVariant.copy(
                                    alpha = 0.65f,
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}

/**
 * Clickable source-grounded work card embedded inline in Verse AI recommendation replies.
 * Tapping opens the work directly in installed sources (no separate "Read from" button).
 */
@Composable
internal fun VerseAiWorkCard(
    card: VerseAiCardRef,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(VerseRadius.card),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(VerseSpacing.md),
            modifier = Modifier
                .fillMaxWidth()
                .padding(VerseSpacing.sm),
        ) {
            VerseAiCardCover(card)
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = card.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val typeLabel = WorkType.entries
                    .firstOrNull { it.name.equals(card.type.trim(), ignoreCase = true) }
                    ?.let { workTypeLabel(it) }
                    ?: card.type.takeIf { it.isNotBlank() }
                        ?.replaceFirstChar { it.uppercase() }
                val meta = listOfNotNull(
                    typeLabel,
                    card.status.takeIf { it.isNotBlank() },
                    card.sourceName.takeIf { it.isNotBlank() },
                ).joinToString(" · ")
                if (meta.isNotEmpty()) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = verseAccentTextColor(),
            )
        }
    }
}

/**
 * Cover for an AI recommendation card.
 *
 * Loads through [MangaCover]/[AnimeCover] instead of the raw thumbnail URL:
 * the cover fetchers attach the source's own headers (Referer/User-Agent/
 * cookies), which many source CDNs require — a bare URL request is answered
 * 403 and the card stayed blank. When the source cover is missing or still
 * fails, falls back to the AniList/Jikan metadata cover for the title,
 * then to a placeholder icon.
 */
@Composable
private fun VerseAiCardCover(card: VerseAiCardRef) {
    var sourceCoverFailed by remember(card.id, card.thumbnailUrl) { mutableStateOf(false) }
    val hasSourceCover = !card.thumbnailUrl.isNullOrBlank() && !sourceCoverFailed
    val fallbackCoverUrl by androidx.compose.runtime.produceState<String?>(
        initialValue = null,
        key1 = card.title,
        key2 = hasSourceCover,
    ) {
        if (hasSourceCover) {
            value = null
        } else {
            val service = uy.kohesive.injekt.Injekt
                .get<eu.kanade.tachiyomi.data.metadata.WorkMetadataService>()
            val isAnime = card.type.equals("anime", ignoreCase = true)
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    service.getMetadata(card.title, isAnime = isAnime, anilistId = null)
                        ?.coverUrl?.takeIf { it.isNotBlank() }
                        ?: service.getMetadata(card.title, isAnime = !isAnime, anilistId = null)
                            ?.coverUrl?.takeIf { it.isNotBlank() }
                }.getOrNull()
            }
        }
    }
    Box(
        modifier = Modifier
            .width(48.dp)
            .height(68.dp)
            .clip(RoundedCornerShape(VerseRadius.cover))
            .background(MaterialTheme.colorScheme.surfaceContainer),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Outlined.BookmarkBorder,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp),
        )
        when {
            hasSourceCover -> {
                // isFavorite=false: cards are not necessarily library
                // entries, so use Coil disk cache, not the library cover
                // cache file (which errors when absent).
                val model: Any = if (card.type.equals("anime", ignoreCase = true)) {
                    AnimeCover(
                        animeId = card.localId ?: -1L,
                        sourceId = card.sourceId,
                        isAnimeFavorite = false,
                        url = card.thumbnailUrl,
                        lastModified = 0L,
                    )
                } else {
                    MangaCover(
                        mangaId = card.localId ?: -1L,
                        sourceId = card.sourceId,
                        isMangaFavorite = false,
                        url = card.thumbnailUrl,
                        lastModified = 0L,
                    )
                }
                AsyncImage(
                    model = model,
                    contentDescription = card.title,
                    contentScale = ContentScale.Crop,
                    onError = { sourceCoverFailed = true },
                    modifier = Modifier.matchParentSize(),
                )
            }

            fallbackCoverUrl != null -> {
                AsyncImage(
                    model = fallbackCoverUrl,
                    contentDescription = card.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize(),
                )
            }
        }
    }
}

/**
 * Clickable search card rendered for `[[SEARCH:Title]]` picks from Verse AI.
 * Tapping searches and opens the title directly across the user's installed sources.
 */
@Composable
internal fun VerseAiSearchPickCard(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val meta by androidx.compose.runtime.produceState<tachiyomi.domain.work.model.WorkMetadata?>(
        initialValue = null,
        key1 = title,
    ) {
        val service = uy.kohesive.injekt.Injekt.get<eu.kanade.tachiyomi.data.metadata.WorkMetadataService>()
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                service.getMetadata(title, isAnime = true, anilistId = null)
                    ?.takeIf { !it.coverUrl.isNullOrBlank() }
                    ?: service.getMetadata(title, isAnime = false, anilistId = null)
            }.getOrNull()
        }
    }
    val coverUrl = meta?.coverUrl?.takeIf { it.isNotBlank() }
    val scoreText = meta?.averageScore?.takeIf { it > 0 }?.let { score ->
        String.format(java.util.Locale.US, "★ %.1f", score / 10.0)
    }
    val metaLine = buildString {
        if (scoreText != null) append(scoreText)
        meta?.year?.let { y ->
            if (isNotEmpty()) append(" · ")
            append(y)
        }
        if (isNotEmpty()) append(" · ")
        append(subtitle)
    }
    Surface(
        shape = RoundedCornerShape(VerseRadius.card),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(VerseSpacing.md),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = VerseSpacing.md, vertical = VerseSpacing.sm),
        ) {
            Box(
                modifier = Modifier
                    .width(48.dp)
                    .height(66.dp)
                    .clip(RoundedCornerShape(VerseRadius.cover))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = null,
                    tint = verseAccentTextColor(),
                    modifier = Modifier.size(20.dp),
                )
                if (coverUrl != null) {
                    AsyncImage(
                        model = coverUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize(),
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = meta?.title?.takeIf { it.isNotBlank() } ?: title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = metaLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = verseAccentTextColor(),
            )
        }
    }
}

@Composable
internal fun VerseAiDrawerContent(
    conversations: List<VerseAiConversation>,
    activeConversationId: String?,
    historyQuery: String,
    memoriesCount: Int,
    onHistoryQueryChange: (String) -> Unit,
    onNewChat: () -> Unit,
    onSelectConversation: (String) -> Unit,
    onDeleteConversation: (String) -> Unit,
    onRenameConversation: (String, String) -> Unit,
    onOpenMemories: () -> Unit,
    syncStatus: VerseAiScreenModel.SyncStatus = VerseAiScreenModel.SyncStatus.IDLE,
) {
    var pendingDelete by remember { mutableStateOf<VerseAiConversation?>(null) }
    var renaming by remember { mutableStateOf<VerseAiConversation?>(null) }
    var renameText by remember { mutableStateOf("") }
    ModalDrawerSheet(
        modifier = Modifier.width(300.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(VerseSpacing.md),
            verticalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
        ) {
            VersePrimaryButton(
                text = stringResource(MR.strings.verse_ai_drawer_new_chat),
                icon = Icons.Outlined.Add,
                onClick = onNewChat,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = historyQuery,
                onValueChange = onHistoryQueryChange,
                placeholder = { Text(stringResource(MR.strings.verse_ai_drawer_search_chats)) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Outlined.Search,
                        contentDescription = null,
                    )
                },
                singleLine = true,
                shape = RoundedCornerShape(VerseRadius.card),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        HorizontalDivider()
        LazyColumn(
            modifier = Modifier.weight(1f),
        ) {
            if (conversations.isEmpty()) {
                item {
                    Text(
                        text = stringResource(MR.strings.verse_ai_drawer_history_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(VerseSpacing.lg),
                    )
                }
            } else {
                items(conversations, key = { it.id }) { conv ->
                    val selected = conv.id == activeConversationId
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                if (selected) {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                } else {
                                    Color.Transparent
                                },
                            )
                            .clickable { onSelectConversation(conv.id) }
                            .padding(horizontal = VerseSpacing.md, vertical = VerseSpacing.sm),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ChatBubbleOutline,
                            contentDescription = null,
                            tint = if (selected) {
                                verseAccentTextColor()
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(VerseSpacing.sm))
                        Text(
                            text = conv.title,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = {
                                renaming = conv
                                renameText = conv.title
                            },
                            modifier = Modifier.size(40.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Edit,
                                contentDescription = stringResource(MR.strings.action_edit),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        IconButton(
                            onClick = { pendingDelete = conv },
                            modifier = Modifier.size(40.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Delete,
                                contentDescription = stringResource(MR.strings.verse_delete),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
        HorizontalDivider()
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenMemories)
                .padding(VerseSpacing.md),
        ) {
            Icon(
                imageVector = Icons.Outlined.Psychology,
                contentDescription = null,
                tint = verseAccentTextColor(),
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = stringResource(MR.strings.verse_ai_drawer_saved_info),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f),
            )
            if (memoriesCount > 0) {
                Text(
                    text = memoriesCount.toString(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        val syncText = when (syncStatus) {
            VerseAiScreenModel.SyncStatus.SYNCING -> stringResource(MR.strings.verse_syncing)
            VerseAiScreenModel.SyncStatus.SYNCED -> stringResource(MR.strings.verse_synced)
            VerseAiScreenModel.SyncStatus.FAILED -> stringResource(MR.strings.verse_sync_failed)
            VerseAiScreenModel.SyncStatus.IDLE -> null
        }
        if (syncText != null) {
            Text(
                text = syncText,
                style = MaterialTheme.typography.labelSmall,
                color = if (syncStatus == VerseAiScreenModel.SyncStatus.FAILED) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.padding(horizontal = VerseSpacing.md, vertical = VerseSpacing.sm),
            )
        }
    }

    pendingDelete?.let { conv ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(conv.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = { Text(stringResource(MR.strings.verse_delete)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteConversation(conv.id)
                        pendingDelete = null
                    },
                ) {
                    Text(
                        stringResource(MR.strings.verse_delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text(stringResource(MR.strings.action_cancel))
                }
            },
        )
    }

    renaming?.let { conv ->
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text(stringResource(MR.strings.action_edit)) },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it.take(80) },
                    singleLine = true,
                    shape = RoundedCornerShape(VerseRadius.card),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onRenameConversation(conv.id, renameText)
                        renaming = null
                    },
                    enabled = renameText.isNotBlank(),
                ) {
                    Text(stringResource(MR.strings.verse_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { renaming = null }) {
                    Text(stringResource(MR.strings.action_cancel))
                }
            },
        )
    }
}

@Composable
internal fun VerseAiMemoriesDialog(
    memories: List<VerseAiMemory>,
    onDeleteMemory: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(text = stringResource(MR.strings.verse_ai_drawer_saved_info))
                Text(
                    text = stringResource(MR.strings.verse_ai_memories_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        text = {
            if (memories.isEmpty()) {
                Text(
                    text = stringResource(MR.strings.verse_ai_memories_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(VerseSpacing.xs),
                ) {
                    items(memories, key = { it.id }) { mem ->
                        Surface(
                            shape = RoundedCornerShape(VerseRadius.card),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = VerseSpacing.md, end = VerseSpacing.xs, top = 4.dp, bottom = 4.dp),
                            ) {
                                Text(
                                    text = mem.text,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(onClick = { onDeleteMemory(mem.id) }) {
                                    Icon(
                                        imageVector = Icons.Outlined.Delete,
                                        contentDescription = stringResource(MR.strings.verse_delete),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(MR.strings.verse_library_done))
            }
        },
    )
}
