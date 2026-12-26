package eu.kanade.tachiyomi.ui.stats.verse

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.TabContent
import eu.kanade.tachiyomi.ui.firstrun.VerseTourController
import eu.kanade.tachiyomi.ui.firstrun.tourTarget
import tachiyomi.domain.stats.VerseActivityDay
import tachiyomi.domain.stats.VerseStatsLogic
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_cancel
import tachiyomi.i18n.action_delete
import tachiyomi.i18n.verse_stats_active_days
import tachiyomi.i18n.verse_stats_active_time
import tachiyomi.i18n.verse_stats_activity_heatmap
import tachiyomi.i18n.verse_stats_adult_work_hidden
import tachiyomi.i18n.verse_stats_avg_session
import tachiyomi.i18n.verse_stats_best_day
import tachiyomi.i18n.verse_stats_chapters_read
import tachiyomi.i18n.verse_stats_daily_goal
import tachiyomi.i18n.verse_stats_delete_confirm
import tachiyomi.i18n.verse_stats_delete_stats
import tachiyomi.i18n.verse_stats_empty_body
import tachiyomi.i18n.verse_stats_empty_title
import tachiyomi.i18n.verse_stats_episodes_watched
import tachiyomi.i18n.verse_stats_estimated_legend
import tachiyomi.i18n.verse_stats_estimated_seed
import tachiyomi.i18n.verse_stats_freeze_legend
import tachiyomi.i18n.verse_stats_freezes
import tachiyomi.i18n.verse_stats_habits
import tachiyomi.i18n.verse_stats_level
import tachiyomi.i18n.verse_stats_level_title_1
import tachiyomi.i18n.verse_stats_level_title_10
import tachiyomi.i18n.verse_stats_level_title_15
import tachiyomi.i18n.verse_stats_level_title_20
import tachiyomi.i18n.verse_stats_level_title_3
import tachiyomi.i18n.verse_stats_level_title_30
import tachiyomi.i18n.verse_stats_level_title_5
import tachiyomi.i18n.verse_stats_longest_streak
import tachiyomi.i18n.verse_stats_manga_anime_split
import tachiyomi.i18n.verse_stats_night_share
import tachiyomi.i18n.verse_stats_overview
import tachiyomi.i18n.verse_stats_pages_read
import tachiyomi.i18n.verse_stats_past_weekly_reports
import tachiyomi.i18n.verse_stats_quiet_hours
import tachiyomi.i18n.verse_stats_report_day
import tachiyomi.i18n.verse_stats_report_time
import tachiyomi.i18n.verse_stats_settings_title
import tachiyomi.i18n.verse_stats_streak_days
import tachiyomi.i18n.verse_stats_this_week
import tachiyomi.i18n.verse_stats_today_goal
import tachiyomi.i18n.verse_stats_top_genres
import tachiyomi.i18n.verse_stats_top_works
import tachiyomi.i18n.verse_stats_view_weekly_report
import tachiyomi.i18n.verse_stats_weekly_report_toggle
import tachiyomi.i18n.verse_stats_works_completed
import tachiyomi.i18n.verse_stats_wrapped
import tachiyomi.i18n.verse_stats_xp_to_next
import tachiyomi.presentation.core.i18n.stringResource
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/** Overview segment of the Stats tab: Verse-native stats home. */
@Composable
fun Screen.verseStatsOverviewTab(): TabContent {
    val navigator = LocalNavigator.currentOrThrow
    val screenModel = rememberScreenModel { VerseStatsScreenModel() }
    val state by screenModel.state.collectAsState()
    return TabContent(
        titleRes = MR.strings.verse_stats_overview,
        badgeNumber = state.unseenReports.takeIf { it > 0 },
        content = { contentPadding, _ ->
            VerseStatsOverviewContent(
                state = state,
                screenModel = screenModel,
                contentPadding = contentPadding,
                onOpenWeeklyReport = { navigator.push(WeeklyReportScreen(weekKey = null)) },
                onOpenPastReports = { navigator.push(WeeklyReportsListScreen()) },
                onOpenWrapped = { navigator.push(WrappedScreen()) },
            )
        },
        navigateUp = navigator::pop,
    )
}

@Composable
private fun VerseStatsOverviewContent(
    state: VerseStatsUiState,
    screenModel: VerseStatsScreenModel,
    contentPadding: PaddingValues,
    onOpenWeeklyReport: () -> Unit,
    onOpenPastReports: () -> Unit,
    onOpenWrapped: () -> Unit,
) {
    val context = LocalContext.current
    if (state.loading) {
        Box(Modifier.fillMaxSize().padding(contentPadding), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }
    val totals = state.totals
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = contentPadding.calculateTopPadding() + 12.dp,
            bottom = contentPadding.calculateBottomPadding() + 24.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Box(Modifier.tourTarget(VerseTourController.TARGET_STATS)) {
                HeroCard(state)
            }
        }
        if (totals == null || totals.isEmpty) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            stringResource(MR.strings.verse_stats_empty_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            stringResource(MR.strings.verse_stats_empty_body),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        } else {
            item { TotalsCard(state) }
            item { HeatmapCard(state.heatmapDays) }
            item {
                ThisWeekCard(
                    state = state,
                    onOpenWeeklyReport = onOpenWeeklyReport,
                    onOpenPastReports = onOpenPastReports,
                )
            }
            item {
                Card(Modifier.fillMaxWidth().clickable { onOpenWrapped() }) {
                    Row(
                        Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(MR.strings.verse_stats_wrapped),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                        )
                        Text("›", style = MaterialTheme.typography.titleLarge)
                    }
                }
            }
            if (totals.topGenres.isNotEmpty()) {
                item { TopGenresCard(state) }
            }
            if (totals.topWorks.isNotEmpty()) {
                item { TopWorksCard(state) }
            }
            item { HabitsCard(state) }
        }
        item {
            StatsSettingsCard(
                state = state,
                onWeeklyEnabled = { screenModel.setWeeklyEnabled(context, it) },
                onReportDay = { screenModel.setReportDay(context, it) },
                onReportTime = { hour, minute -> screenModel.setReportTime(context, hour, minute) },
                onQuietHours = { start, end -> screenModel.setQuietHours(context, start, end) },
                onDailyGoal = { screenModel.setDailyGoal(it) },
                onDeleteStats = { screenModel.deleteAllStats() },
            )
        }
    }
}

@Composable
private fun HeroCard(state: VerseStatsUiState) {
    val gold = Color(0xFFE8B84B)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(MR.strings.verse_stats_level, state.level.level),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        levelTitle(state.level.titleKey),
                        style = MaterialTheme.typography.bodyMedium,
                        color = gold,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        "🔥 ${state.streak.current}",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        stringResource(MR.strings.verse_stats_streak_days),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            LinearProgressIndicator(
                progress = { state.level.progress },
                modifier = Modifier.fillMaxWidth(),
                color = gold,
            )
            Text(
                stringResource(
                    MR.strings.verse_stats_xp_to_next,
                    state.level.xpForNextLevel,
                    state.level.level + 1,
                ),
                style = MaterialTheme.typography.bodySmall,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(
                    stringResource(MR.strings.verse_stats_longest_streak, state.streak.longest),
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    stringResource(MR.strings.verse_stats_freezes, state.streak.freezesHeld),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (state.streak.estimatedSeed) {
                Text(
                    stringResource(MR.strings.verse_stats_estimated_seed),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val goalSeconds = state.dailyGoalMinutes * 60L
            val goalProgress = if (goalSeconds > 0) {
                (state.todayActiveSeconds.toFloat() / goalSeconds).coerceIn(0f, 1f)
            } else {
                0f
            }
            Text(
                stringResource(
                    MR.strings.verse_stats_today_goal,
                    StatsCardRenderer.formatDuration(state.todayActiveSeconds),
                    state.dailyGoalMinutes,
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
            LinearProgressIndicator(
                progress = { goalProgress },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun TotalsCard(state: VerseStatsUiState) {
    val totals = state.totals ?: return
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            StatRow(stringResource(MR.strings.verse_stats_chapters_read), "${totals.chapters}")
            StatRow(stringResource(MR.strings.verse_stats_episodes_watched), "${totals.episodes}")
            StatRow(stringResource(MR.strings.verse_stats_pages_read), "${totals.pages}")
            StatRow(
                stringResource(MR.strings.verse_stats_active_time),
                StatsCardRenderer.formatDuration(totals.activeSeconds),
            )
            StatRow(stringResource(MR.strings.verse_stats_works_completed), "${totals.worksCompleted}")
            StatRow(stringResource(MR.strings.verse_stats_active_days), "${totals.activeDays}")
        }
    }
}

@Composable
internal fun StatRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
    }
}

/** 26-week activity heatmap; estimated days hatched, freeze days marked. */
@Composable
private fun HeatmapCard(days: List<VerseActivityDay>) {
    val today = LocalDate.now()
    val start = today.minusDays(VerseStatsScreenModel.HEATMAP_DAYS - 1L)
    val byDate = remember(days) { days.associateBy { it.date } }
    val gold = Color(0xFFE8B84B)
    val empty = MaterialTheme.colorScheme.surfaceVariant
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(MR.strings.verse_stats_activity_heatmap),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                // Columns are weeks, rows are weekdays (Mon..Sun).
                val firstMonday = start.minusDays((start.dayOfWeek.value - 1).toLong())
                var weekStart = firstMonday
                while (!weekStart.isAfter(today)) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        for (offset in 0..6) {
                            val date = weekStart.plusDays(offset.toLong())
                            val day = byDate[date]
                            val bucket = VerseStatsLogic.heatmapBucket(day?.activeSeconds ?: 0)
                            val color = when {
                                date.isAfter(today) || date.isBefore(start) -> Color.Transparent
                                bucket == 0 && day?.estimated != true -> empty
                                bucket == 0 -> gold.copy(alpha = 0.25f)
                                else -> gold.copy(alpha = 0.25f + bucket * 0.18f)
                            }
                            Box(
                                Modifier
                                    .size(12.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(color),
                            ) {
                                if (day?.estimated == true || day?.freezeUsed == true) {
                                    Canvas(Modifier.fillMaxSize()) {
                                        val lineColor = if (day.freezeUsed) {
                                            Color(0xFF7EC8E3)
                                        } else {
                                            Color.Black.copy(alpha = 0.45f)
                                        }
                                        drawLine(
                                            color = lineColor,
                                            start = Offset(0f, size.height),
                                            end = Offset(size.width, 0f),
                                            strokeWidth = 1.5f,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    weekStart = weekStart.plusWeeks(1)
                }
            }
            Text(
                stringResource(MR.strings.verse_stats_estimated_legend) + " · " +
                    stringResource(MR.strings.verse_stats_freeze_legend),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ThisWeekCard(
    state: VerseStatsUiState,
    onOpenWeeklyReport: () -> Unit,
    onOpenPastReports: () -> Unit,
) {
    val week = state.thisWeek
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(MR.strings.verse_stats_this_week),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            if (week != null) {
                StatRow(stringResource(MR.strings.verse_stats_chapters_read), "${week.chapters}")
                StatRow(stringResource(MR.strings.verse_stats_episodes_watched), "${week.episodes}")
                StatRow(
                    stringResource(MR.strings.verse_stats_active_time),
                    StatsCardRenderer.formatDuration(week.activeSeconds),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onOpenWeeklyReport, modifier = Modifier.weight(1f)) {
                    Text(stringResource(MR.strings.verse_stats_view_weekly_report))
                }
                OutlinedButton(onClick = onOpenPastReports, modifier = Modifier.weight(1f)) {
                    Text(
                        stringResource(MR.strings.verse_stats_past_weekly_reports) +
                            if (state.unseenReports > 0) " (${state.unseenReports})" else "",
                    )
                }
            }
        }
    }
}

@Composable
private fun TopGenresCard(state: VerseStatsUiState) {
    val totals = state.totals ?: return
    // Below the ALL tier adult genres and adult-work genre time are
    // filtered out (shares renormalize over what remains).
    val showAdult = rememberShowAdultTitles()
    val genres = VerseStatsLogic.visibleTopGenres(totals.topGenres, showAdult)
    if (genres.isEmpty()) return
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(MR.strings.verse_stats_top_genres),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            genres.take(8).forEach { genre ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        genre.genre,
                        Modifier.width(110.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    LinearProgressIndicator(
                        progress = { genre.share.toFloat().coerceIn(0f, 1f) },
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("${(genre.share * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun TopWorksCard(state: VerseStatsUiState) {
    val totals = state.totals ?: return
    val showAdult = rememberShowAdultTitles()
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(MR.strings.verse_stats_top_works),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            totals.topWorks.take(5).forEach { work ->
                StatRow(
                    label = if (work.isAdult && !showAdult) {
                        stringResource(MR.strings.verse_stats_adult_work_hidden)
                    } else {
                        work.title
                    },
                    value = StatsCardRenderer.formatDuration(work.activeSeconds),
                )
            }
        }
    }
}

@Composable
private fun HabitsCard(state: VerseStatsUiState) {
    val totals = state.totals ?: return
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                stringResource(MR.strings.verse_stats_habits),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            state.bestWeekday?.let { weekday ->
                StatRow(
                    stringResource(MR.strings.verse_stats_best_day),
                    weekday.getDisplayName(TextStyle.FULL, Locale.getDefault()),
                )
            }
            StatRow(
                stringResource(MR.strings.verse_stats_night_share),
                "${(state.nightShare * 100).toInt()}%",
            )
            StatRow(
                stringResource(MR.strings.verse_stats_avg_session),
                StatsCardRenderer.formatDuration(state.averageSessionSeconds),
            )
            StatRow(
                stringResource(MR.strings.verse_stats_manga_anime_split),
                StatsCardRenderer.formatDuration(totals.mangaSeconds) + " / " +
                    StatsCardRenderer.formatDuration(totals.animeSeconds),
            )
        }
    }
}

@Composable
private fun StatsSettingsCard(
    state: VerseStatsUiState,
    onWeeklyEnabled: (Boolean) -> Unit,
    onReportDay: (DayOfWeek) -> Unit,
    onReportTime: (Int, Int) -> Unit,
    onQuietHours: (Int, Int) -> Unit,
    onDailyGoal: (Int) -> Unit,
    onDeleteStats: () -> Unit,
) {
    var showDeleteConfirm by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                stringResource(MR.strings.verse_stats_settings_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(MR.strings.verse_stats_weekly_report_toggle),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Switch(checked = state.weeklyEnabled, onCheckedChange = onWeeklyEnabled)
            }
            if (state.weeklyEnabled) {
                Text(
                    stringResource(MR.strings.verse_stats_report_day),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    DayOfWeek.entries.forEach { day ->
                        FilterChip(
                            selected = state.reportDay == day,
                            onClick = { onReportDay(day) },
                            label = {
                                Text(day.getDisplayName(TextStyle.SHORT, Locale.getDefault()))
                            },
                        )
                    }
                }
                Text(
                    stringResource(MR.strings.verse_stats_report_time),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(8, 9, 12, 18, 20, 21).forEach { hour ->
                        FilterChip(
                            selected = state.reportHour == hour,
                            onClick = { onReportTime(hour, 0) },
                            label = { Text("%02d:00".format(hour)) },
                        )
                    }
                }
                Text(
                    stringResource(
                        MR.strings.verse_stats_quiet_hours,
                        state.quietStartHour,
                        state.quietEndHour,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(21, 22, 23).forEach { start ->
                        FilterChip(
                            selected = state.quietStartHour == start,
                            onClick = { onQuietHours(start, state.quietEndHour) },
                            label = { Text("$start:00") },
                        )
                    }
                    listOf(6, 7, 8, 9).forEach { end ->
                        FilterChip(
                            selected = state.quietEndHour == end,
                            onClick = { onQuietHours(state.quietStartHour, end) },
                            label = { Text("$end:00") },
                        )
                    }
                }
            }
            Text(
                stringResource(MR.strings.verse_stats_daily_goal),
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(5, 10, 15, 30).forEach { minutes ->
                    FilterChip(
                        selected = state.dailyGoalMinutes == minutes,
                        onClick = { onDailyGoal(minutes) },
                        label = { Text("${minutes}m") },
                    )
                }
            }
            OutlinedButton(
                onClick = { showDeleteConfirm = true },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    stringResource(MR.strings.verse_stats_delete_stats),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text(stringResource(MR.strings.verse_stats_delete_stats)) },
            text = { Text(stringResource(MR.strings.verse_stats_delete_confirm)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        onDeleteStats()
                    },
                ) {
                    Text(
                        stringResource(MR.strings.action_delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text(stringResource(MR.strings.action_cancel))
                }
            },
        )
    }
}

@Composable
internal fun levelTitle(titleKey: String): String = stringResource(
    when (titleKey) {
        "verse_stats_level_title_30" -> MR.strings.verse_stats_level_title_30
        "verse_stats_level_title_20" -> MR.strings.verse_stats_level_title_20
        "verse_stats_level_title_15" -> MR.strings.verse_stats_level_title_15
        "verse_stats_level_title_10" -> MR.strings.verse_stats_level_title_10
        "verse_stats_level_title_5" -> MR.strings.verse_stats_level_title_5
        "verse_stats_level_title_3" -> MR.strings.verse_stats_level_title_3
        else -> MR.strings.verse_stats_level_title_1
    },
)
