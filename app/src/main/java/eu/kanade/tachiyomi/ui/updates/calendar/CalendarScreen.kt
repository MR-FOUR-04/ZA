package eu.kanade.tachiyomi.ui.updates.calendar

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.entries.components.ItemCover
import eu.kanade.presentation.theme.VerseRadius
import eu.kanade.presentation.theme.VerseSpacing
import eu.kanade.presentation.theme.components.EmptyState
import eu.kanade.presentation.theme.components.VerseFilterChip
import eu.kanade.tachiyomi.ui.entries.anime.AnimeScreen
import eu.kanade.tachiyomi.ui.entries.manga.MangaScreen
import tachiyomi.domain.calendar.CalendarItem
import tachiyomi.domain.calendar.PredictionConfidence
import tachiyomi.domain.calendar.ReleaseKind
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_cancel
import tachiyomi.i18n.verse_calendar_airing_reminders
import tachiyomi.i18n.verse_calendar_airing_reminders_body
import tachiyomi.i18n.verse_calendar_airs_at
import tachiyomi.i18n.verse_calendar_auto_update_hint
import tachiyomi.i18n.verse_calendar_chapter_short
import tachiyomi.i18n.verse_calendar_coming_up
import tachiyomi.i18n.verse_calendar_empty_body
import tachiyomi.i18n.verse_calendar_empty_title
import tachiyomi.i18n.verse_calendar_episode_short
import tachiyomi.i18n.verse_calendar_expected
import tachiyomi.i18n.verse_calendar_filter_all
import tachiyomi.i18n.verse_calendar_filter_anime
import tachiyomi.i18n.verse_calendar_filter_manga
import tachiyomi.i18n.verse_calendar_hide_adult_titles
import tachiyomi.i18n.verse_calendar_hide_adult_titles_body
import tachiyomi.i18n.verse_calendar_insufficient_hint
import tachiyomi.i18n.verse_calendar_irregular
import tachiyomi.i18n.verse_calendar_load_failed
import tachiyomi.i18n.verse_calendar_manga_digest
import tachiyomi.i18n.verse_calendar_manga_digest_body
import tachiyomi.i18n.verse_calendar_mute
import tachiyomi.i18n.verse_calendar_muted_label
import tachiyomi.i18n.verse_calendar_on_break_body
import tachiyomi.i18n.verse_calendar_on_break_title
import tachiyomi.i18n.verse_calendar_overdue_days
import tachiyomi.i18n.verse_calendar_permission_body
import tachiyomi.i18n.verse_calendar_permission_enable
import tachiyomi.i18n.verse_calendar_permission_title
import tachiyomi.i18n.verse_calendar_quiet_end
import tachiyomi.i18n.verse_calendar_quiet_hours
import tachiyomi.i18n.verse_calendar_quiet_hours_body
import tachiyomi.i18n.verse_calendar_quiet_start
import tachiyomi.i18n.verse_calendar_refresh
import tachiyomi.i18n.verse_calendar_retry
import tachiyomi.i18n.verse_calendar_settings_title
import tachiyomi.i18n.verse_calendar_stale_notice
import tachiyomi.i18n.verse_calendar_steady
import tachiyomi.i18n.verse_calendar_this_week
import tachiyomi.i18n.verse_calendar_today
import tachiyomi.i18n.verse_calendar_unlinked_hint
import tachiyomi.i18n.verse_calendar_unmute
import tachiyomi.i18n.verse_calendar_week_next
import tachiyomi.i18n.verse_calendar_week_prev
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.LoadingScreen
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields
import java.util.Locale

/**
 * Release calendar segment of the Updates tab. Anime rows carry an
 * exact AniList airing time; manga rows are predictions and are
 * always labelled expected with a confidence word. The two are
 * never presented with the same certainty.
 */
@Composable
fun Screen.CalendarScreen(contentPadding: PaddingValues) {
    val navigator = LocalNavigator.currentOrThrow
    val screenModel = rememberScreenModel { CalendarScreenModel() }
    val state by screenModel.state.collectAsState()
    val adultVisible = screenModel.adultVisible
    val visible = state.visibleItems(adultVisible)
    val onBreak = state.visibleOnBreak(adultVisible)
    var muteTarget by remember { mutableStateOf<CalendarItem?>(null) }

    fun open(item: CalendarItem) {
        when (item.kind) {
            ReleaseKind.ANIME -> navigator.push(AnimeScreen(item.workId))
            ReleaseKind.MANGA -> navigator.push(MangaScreen(item.workId))
        }
    }

    if (state.isLoading && state.items.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(contentPadding)) {
            LoadingScreen(modifier = Modifier.fillMaxSize())
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = contentPadding.calculateTopPadding() + 12.dp,
            bottom = contentPadding.calculateBottomPadding() + 24.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Content first: releases lead, reminder settings sit at
        // the bottom where a settings block belongs.
        if (state.loadFailed) {
            item {
                NoticeCard(
                    text = stringResource(MR.strings.verse_calendar_load_failed),
                    actionLabel = stringResource(MR.strings.verse_calendar_retry),
                    onAction = { screenModel.load(forceRefresh = true) },
                )
            }
        } else if (state.airingStale) {
            item {
                NoticeCard(
                    text = stringResource(MR.strings.verse_calendar_stale_notice),
                    actionLabel = stringResource(MR.strings.verse_calendar_refresh),
                    onAction = { screenModel.load(forceRefresh = true) },
                )
            }
        }
        item {
            // One chip system app-wide; the row scrolls rather than
            // squeezing long localized labels beside the refresh
            // button, and reverses with layout direction.
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                item {
                    VerseFilterChip(
                        label = stringResource(MR.strings.verse_calendar_filter_all),
                        selected = state.filter == CalendarFilter.ALL,
                        onClick = { screenModel.setFilter(CalendarFilter.ALL) },
                    )
                }
                item {
                    VerseFilterChip(
                        label = stringResource(MR.strings.verse_calendar_filter_anime),
                        selected = state.filter == CalendarFilter.ANIME,
                        onClick = { screenModel.setFilter(CalendarFilter.ANIME) },
                    )
                }
                item {
                    VerseFilterChip(
                        label = stringResource(MR.strings.verse_calendar_filter_manga),
                        selected = state.filter == CalendarFilter.MANGA,
                        onClick = { screenModel.setFilter(CalendarFilter.MANGA) },
                    )
                }
                item {
                    IconButton(onClick = { screenModel.load(forceRefresh = true) }) {
                        Icon(
                            Icons.Outlined.Refresh,
                            contentDescription = stringResource(
                                MR.strings.verse_calendar_refresh,
                            ),
                        )
                    }
                }
            }
        }
        item {
            WeekSection(
                items = visible,
                weekOffset = state.weekOffset,
                onWeekOffsetChange = screenModel::setWeekOffset,
                onOpen = ::open,
                onMuteRequest = { muteTarget = it },
                onToggleMute = { screenModel.setMuted(it, !it.muted) },
            )
        }
        val comingUp = comingUpItems(visible)
        if (comingUp.isNotEmpty()) {
            item { SectionTitle(stringResource(MR.strings.verse_calendar_coming_up)) }
            items(comingUp, key = { "${it.workKey}:${it.number}:${it.atMs}" }) { item ->
                CalendarItemRow(
                    item = item,
                    showDate = true,
                    onOpen = { open(item) },
                    onMuteRequest = { muteTarget = item },
                    onToggleMute = { screenModel.setMuted(item, !item.muted) },
                )
            }
        }
        if (onBreak.isNotEmpty()) {
            item {
                Column {
                    SectionTitle(stringResource(MR.strings.verse_calendar_on_break_title))
                    Text(
                        text = stringResource(MR.strings.verse_calendar_on_break_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(onBreak, key = { "break:${it.workKey}" }) { item ->
                CalendarItemRow(
                    item = item,
                    showDate = false,
                    onOpen = { open(item) },
                    onMuteRequest = { muteTarget = item },
                    onToggleMute = { screenModel.setMuted(item, !item.muted) },
                )
            }
        }
        if (visible.isEmpty() && onBreak.isEmpty() && !state.loadFailed) {
            item {
                EmptyState(
                    title = stringResource(MR.strings.verse_calendar_empty_title),
                    message = stringResource(MR.strings.verse_calendar_empty_body),
                    actionLabel = stringResource(MR.strings.verse_calendar_refresh),
                    onAction = { screenModel.load(forceRefresh = true) },
                    actionIcon = Icons.Outlined.Refresh,
                )
            }
        }
        // Below ALL the hints count only not-explicit works:
        // the total would leak how many hentai-hidden works exist.
        val unlinkedHint = if (adultVisible) {
            state.unlinkedAnime
        } else {
            state.unlinkedAnimeNonAdult
        }
        if (unlinkedHint > 0) {
            item {
                HintText(
                    stringResource(
                        MR.strings.verse_calendar_unlinked_hint,
                        unlinkedHint,
                    ),
                )
            }
        }
        val insufficientHint = if (adultVisible) {
            state.insufficientManga
        } else {
            state.insufficientMangaNonAdult
        }
        if (insufficientHint > 0) {
            item {
                HintText(
                    stringResource(
                        MR.strings.verse_calendar_insufficient_hint,
                        insufficientHint,
                    ),
                )
            }
        }
        item {
            ReminderSettingsCard(state, screenModel)
        }
    }

    muteTarget?.let { item ->
        AlertDialog(
            onDismissRequest = { muteTarget = null },
            title = { Text(item.title) },
            text = {
                Text(
                    stringResource(
                        if (item.muted) {
                            MR.strings.verse_calendar_unmute
                        } else {
                            MR.strings.verse_calendar_mute
                        },
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        screenModel.setMuted(item, !item.muted)
                        muteTarget = null
                    },
                ) {
                    Text(
                        stringResource(
                            if (item.muted) {
                                MR.strings.verse_calendar_unmute
                            } else {
                                MR.strings.verse_calendar_mute
                            },
                        ),
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { muteTarget = null }) {
                    Text(stringResource(MR.strings.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun ReminderSettingsCard(
    state: CalendarScreenModel.State,
    screenModel: CalendarScreenModel,
) {
    val context = LocalContext.current
    var permissionGranted by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) == PackageManager.PERMISSION_GRANTED,
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> permissionGranted = granted }

    fun requestPermissionIfNeeded() {
        if (!permissionGranted &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        ) {
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    Surface(
        shape = RoundedCornerShape(VerseRadius.card),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.padding(VerseSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(VerseSpacing.md),
        ) {
            Text(
                text = stringResource(MR.strings.verse_calendar_settings_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            SettingSwitch(
                title = stringResource(MR.strings.verse_calendar_airing_reminders),
                body = stringResource(MR.strings.verse_calendar_airing_reminders_body),
                checked = state.airingReminders,
                onCheckedChange = { enabled ->
                    screenModel.setAiringReminders(enabled)
                    if (enabled) requestPermissionIfNeeded()
                },
            )
            SettingSwitch(
                title = stringResource(MR.strings.verse_calendar_manga_digest),
                body = stringResource(MR.strings.verse_calendar_manga_digest_body),
                checked = state.mangaDigest,
                onCheckedChange = { enabled ->
                    screenModel.setMangaDigest(enabled)
                    if (enabled) requestPermissionIfNeeded()
                },
            )
            SettingSwitch(
                title = stringResource(MR.strings.verse_calendar_hide_adult_titles),
                body = stringResource(MR.strings.verse_calendar_hide_adult_titles_body),
                checked = state.hideAdultTitles,
                onCheckedChange = screenModel::setHideAdultTitles,
            )
            HorizontalDivider()
            Text(
                text = stringResource(MR.strings.verse_calendar_quiet_hours),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = stringResource(MR.strings.verse_calendar_quiet_hours_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HourStepper(
                    label = stringResource(MR.strings.verse_calendar_quiet_start),
                    minute = state.quietStartMinute,
                    onMinuteChange = screenModel::setQuietStartMinute,
                )
                HourStepper(
                    label = stringResource(MR.strings.verse_calendar_quiet_end),
                    minute = state.quietEndMinute,
                    onMinuteChange = screenModel::setQuietEndMinute,
                )
            }
            if ((state.airingReminders || state.mangaDigest) && !permissionGranted) {
                HorizontalDivider()
                Text(
                    text = stringResource(MR.strings.verse_calendar_permission_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = stringResource(MR.strings.verse_calendar_permission_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(onClick = ::requestPermissionIfNeeded) {
                    Text(stringResource(MR.strings.verse_calendar_permission_enable))
                }
            }
            if (state.autoUpdateOff) {
                HintText(stringResource(MR.strings.verse_calendar_auto_update_hint))
            }
        }
    }
}

@Composable
private fun SettingSwitch(
    title: String,
    body: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun HourStepper(
    label: String,
    minute: Int,
    onMinuteChange: (Int) -> Unit,
) {
    val hour = (minute / 60).mod(24)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { onMinuteChange(((hour + 23) % 24) * 60) }) {
                Icon(
                    Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
                    contentDescription = label,
                )
            }
            Text(
                text = String.format(Locale.US, "%02d:00", hour),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            IconButton(onClick = { onMinuteChange(((hour + 1) % 24) * 60) }) {
                Icon(
                    Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                    contentDescription = label,
                )
            }
        }
    }
}

@Composable
private fun WeekSection(
    items: List<CalendarItem>,
    weekOffset: Int,
    onWeekOffsetChange: (Int) -> Unit,
    onOpen: (CalendarItem) -> Unit,
    onMuteRequest: (CalendarItem) -> Unit,
    onToggleMute: (CalendarItem) -> Unit,
) {
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val firstDay = WeekFields.of(Locale.getDefault()).firstDayOfWeek
    val weekStart = today
        .with(TemporalAdjusters.previousOrSame(firstDay))
        .plusWeeks(weekOffset.toLong())
    val days = (0L..6L).map { weekStart.plusDays(it) }
    val byDay = items.groupBy { it.localDate(zone) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = { onWeekOffsetChange(weekOffset - 1) },
                enabled = weekOffset > -1,
            ) {
                Icon(
                    Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
                    contentDescription = stringResource(MR.strings.verse_calendar_week_prev),
                )
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = if (weekOffset == 0) {
                        stringResource(MR.strings.verse_calendar_this_week)
                    } else {
                        formatDate(weekStart) + " – " + formatDate(weekStart.plusDays(6))
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
            IconButton(
                onClick = { onWeekOffsetChange(weekOffset + 1) },
                enabled = weekOffset < CalendarScreenModel.MAX_WEEK_OFFSET,
            ) {
                Icon(
                    Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                    contentDescription = stringResource(MR.strings.verse_calendar_week_next),
                )
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(days, key = { it.toEpochDay() }) { day ->
                DayColumn(
                    day = day,
                    isToday = day == today,
                    items = byDay[day].orEmpty(),
                    onOpen = onOpen,
                    onMuteRequest = onMuteRequest,
                    onToggleMute = onToggleMute,
                )
            }
        }
    }
}

@Composable
private fun DayColumn(
    day: LocalDate,
    isToday: Boolean,
    items: List<CalendarItem>,
    onOpen: (CalendarItem) -> Unit,
    onMuteRequest: (CalendarItem) -> Unit,
    onToggleMute: (CalendarItem) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(VerseRadius.card),
        color = if (isToday) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        modifier = Modifier.width(168.dp),
    ) {
        Column(
            Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = day.dayOfWeek.getDisplayName(TextStyle.SHORT, latnLocale()) +
                    " " + day.dayOfMonth,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (isToday) FontWeight.Bold else FontWeight.SemiBold,
            )
            if (isToday) {
                Text(
                    text = stringResource(MR.strings.verse_calendar_today),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (items.isEmpty()) {
                Text(
                    text = "—",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items.forEach { item ->
                CalendarItemRow(
                    item = item,
                    showDate = false,
                    compact = true,
                    onOpen = { onOpen(item) },
                    onMuteRequest = { onMuteRequest(item) },
                    onToggleMute = { onToggleMute(item) },
                )
            }
        }
    }
}

@Composable
private fun CalendarItemRow(
    item: CalendarItem,
    showDate: Boolean,
    compact: Boolean = false,
    onOpen: () -> Unit,
    onMuteRequest: () -> Unit,
    onToggleMute: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            // Full-width rows are cards like Downloads; compact rows
            // already sit inside a day card, so they stay flat.
            .then(
                if (compact) {
                    Modifier
                } else {
                    Modifier
                        .clip(RoundedCornerShape(VerseRadius.card))
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                },
            )
            .combinedClickable(onClick = onOpen, onLongClick = onMuteRequest)
            .padding(
                horizontal = if (compact) VerseSpacing.xs else VerseSpacing.md,
                vertical = if (compact) VerseSpacing.xs else VerseSpacing.sm,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ItemCover.Book(
            data = item.coverUrl,
            title = item.title,
            modifier = Modifier.width(if (compact) 36.dp else 44.dp),
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = itemSubtitle(item, showDate),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (item.muted) {
                Text(
                    text = stringResource(MR.strings.verse_calendar_muted_label),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        IconButton(onClick = onToggleMute, modifier = Modifier.size(40.dp)) {
            Icon(
                imageVector = if (item.muted) {
                    Icons.Outlined.NotificationsOff
                } else {
                    Icons.Outlined.Notifications
                },
                contentDescription = stringResource(
                    if (item.muted) {
                        MR.strings.verse_calendar_unmute
                    } else {
                        MR.strings.verse_calendar_mute
                    },
                ),
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun itemSubtitle(item: CalendarItem, showDate: Boolean): String {
    val number = formatNumber(item.number)
    return when {
        item.exact -> {
            val episode = stringResource(MR.strings.verse_calendar_episode_short, number)
            val time = stringResource(MR.strings.verse_calendar_airs_at, formatTime(item.atMs))
            if (showDate) {
                "$episode · ${formatDate(item.localDate(ZoneId.systemDefault()))} · $time"
            } else {
                "$episode · $time"
            }
        }

        item.confidence == PredictionConfidence.ON_BREAK -> {
            stringResource(MR.strings.verse_calendar_chapter_short, number)
        }

        else -> {
            val chapter = stringResource(MR.strings.verse_calendar_chapter_short, number)
            val expected = stringResource(MR.strings.verse_calendar_expected)
            val confidence = stringResource(
                if (item.confidence == PredictionConfidence.STEADY) {
                    MR.strings.verse_calendar_steady
                } else {
                    MR.strings.verse_calendar_irregular
                },
            )
            val date = formatDate(item.localDate(ZoneId.systemDefault()))
            val overdue = if (item.overdueDays > 0) {
                " · " + stringResource(
                    MR.strings.verse_calendar_overdue_days,
                    item.overdueDays.toInt(),
                )
            } else {
                ""
            }
            "$chapter · $expected $date · $confidence$overdue"
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
    )
}

@Composable
private fun HintText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun NoticeCard(text: String, actionLabel: String, onAction: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(VerseRadius.card),
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onAction) { Text(actionLabel) }
        }
    }
}

private fun comingUpItems(items: List<CalendarItem>): List<CalendarItem> {
    val now = System.currentTimeMillis()
    val horizon = now + 14L * 24 * 60 * 60 * 1000
    // Overdue predictions stay visible at the top until the
    // chapter actually arrives or the work moves to on-break.
    return items.filter { it.atMs in now..horizon || it.overdueDays > 0 }
}

/** Western digits always, even when the UI language is Arabic. */
private fun latnLocale(): Locale =
    Locale.Builder()
        .setLocale(Locale.getDefault())
        .setUnicodeLocaleKeyword("nu", "latn")
        .build()

private fun formatDate(date: LocalDate): String =
    DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
        .withLocale(latnLocale())
        .format(date)

private fun formatTime(atMs: Long): String =
    DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
        .withLocale(latnLocale())
        .format(Instant.ofEpochMilli(atMs).atZone(ZoneId.systemDefault()))

private fun formatNumber(number: Double?): String {
    if (number == null) return ""
    return if (number == number.toLong().toDouble()) {
        number.toLong().toString()
    } else {
        String.format(Locale.US, "%.1f", number)
    }
}
