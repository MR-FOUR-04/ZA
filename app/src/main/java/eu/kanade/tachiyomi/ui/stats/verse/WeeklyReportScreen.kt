package eu.kanade.tachiyomi.ui.stats.verse

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.tachiyomi.data.stats.ActivityRepository
import eu.kanade.tachiyomi.data.stats.StatsPreferences
import eu.kanade.tachiyomi.data.stats.WeeklyReportPayload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.domain.stats.VerseStatsLogic
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_cancel
import tachiyomi.i18n.action_delete
import tachiyomi.i18n.action_retry
import tachiyomi.i18n.action_share
import tachiyomi.i18n.verse_stats_active_time
import tachiyomi.i18n.verse_stats_adult_work_hidden
import tachiyomi.i18n.verse_stats_chapters_read
import tachiyomi.i18n.verse_stats_episodes_watched
import tachiyomi.i18n.verse_stats_hide_genres
import tachiyomi.i18n.verse_stats_hide_time
import tachiyomi.i18n.verse_stats_hide_titles
import tachiyomi.i18n.verse_stats_include_adult_titles
import tachiyomi.i18n.verse_stats_level
import tachiyomi.i18n.verse_stats_pages_read
import tachiyomi.i18n.verse_weekly_best_day
import tachiyomi.i18n.verse_weekly_completions
import tachiyomi.i18n.verse_weekly_delete_report
import tachiyomi.i18n.verse_weekly_empty
import tachiyomi.i18n.verse_weekly_estimated_note
import tachiyomi.i18n.verse_weekly_freeze_used
import tachiyomi.i18n.verse_weekly_new
import tachiyomi.i18n.verse_weekly_past_title
import tachiyomi.i18n.verse_weekly_qualified_days
import tachiyomi.i18n.verse_weekly_range
import tachiyomi.i18n.verse_weekly_share_card
import tachiyomi.i18n.verse_weekly_streak_status
import tachiyomi.i18n.verse_weekly_this_week_so_far
import tachiyomi.i18n.verse_weekly_title
import tachiyomi.i18n.verse_weekly_top_genre
import tachiyomi.i18n.verse_weekly_top_work
import tachiyomi.i18n.verse_weekly_vs_prev
import tachiyomi.i18n.verse_weekly_xp_gained
import tachiyomi.i18n.verse_wrapped_persona_balanced
import tachiyomi.i18n.verse_wrapped_persona_binge_reader
import tachiyomi.i18n.verse_wrapped_persona_completionist
import tachiyomi.i18n.verse_wrapped_persona_genre_explorer
import tachiyomi.i18n.verse_wrapped_persona_night_owl
import tachiyomi.i18n.verse_wrapped_persona_steady_flame
import tachiyomi.i18n.verse_wrapped_persona_verse_reader
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import tachiyomi.core.common.i18n.stringResource as contextStringResource

/**
 * Weekly report screen. [weekKey] null = live "this week so far" preview;
 * otherwise the immutable stored snapshot for that week. Opening a stored
 * report marks it seen. [shareOnOpen] comes from the notification action.
 */
class WeeklyReportScreen(
    private val weekKey: String?,
    private val shareOnOpen: Boolean = false,
) : Screen {

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        var payload by remember { mutableStateOf<WeeklyReportPayload?>(null) }
        var loadFailed by remember { mutableStateOf(false) }
        var reloadKey by remember { mutableStateOf(0) }
        var isPreview by remember { mutableStateOf(weekKey == null) }
        var showShareDialog by remember { mutableStateOf(false) }

        LaunchedEffect(weekKey, reloadKey) {
            val repository = ActivityRepository()
            val loaded = withContext(Dispatchers.IO) {
                if (weekKey != null) {
                    repository.markWeeklyReportSeen(weekKey)
                    repository.existingWeeklyReport(weekKey)
                } else {
                    val preferences = StatsPreferences(Injekt.get<PreferenceStore>())
                    val today = LocalDate.now()
                    val start = VerseStatsLogic.weekStart(today, preferences.weekStartDay())
                    // Preview reuses snapshot generation math without storing:
                    // generate into a throwaway key range via period stats.
                    val stats = repository.periodStats(start, today)
                    val prev = repository.periodStats(start.minusDays(7), today.minusDays(7))
                    val comparable = !stats.estimated && !prev.estimated
                    val streak = repository.refreshStreak(today)
                    val topWork = stats.topWorks.firstOrNull()
                    // Raw top genre + explicit flag; masking is
                    // render-time against the live tier.
                    val topGenre = stats.topGenres.firstOrNull()
                    WeeklyReportPayload(
                        weekKey = VerseStatsLogic.weekKey(start),
                        weekStart = start.toString(),
                        weekEnd = start.plusDays(6).toString(),
                        chapters = stats.chapters,
                        episodes = stats.episodes,
                        pages = stats.pages,
                        activeSeconds = stats.activeSeconds,
                        xp = stats.xp,
                        qualifiedDays = stats.qualifiedDays,
                        activeDays = stats.activeDays,
                        estimated = stats.estimated,
                        deltaChaptersPercent = if (comparable) {
                            VerseStatsLogic.deltaPercent(prev.chapters.toLong(), stats.chapters.toLong())
                        } else {
                            null
                        },
                        deltaEpisodesPercent = if (comparable) {
                            VerseStatsLogic.deltaPercent(prev.episodes.toLong(), stats.episodes.toLong())
                        } else {
                            null
                        },
                        deltaActivePercent = if (comparable) {
                            VerseStatsLogic.deltaPercent(prev.activeSeconds, stats.activeSeconds)
                        } else {
                            null
                        },
                        deltaXpPercent = if (comparable) {
                            VerseStatsLogic.deltaPercent(prev.xp.toLong(), stats.xp.toLong())
                        } else {
                            null
                        },
                        bestDay = stats.bestDay?.toString(),
                        bestDayActiveSeconds = stats.bestDayActiveSeconds,
                        bestDayChapters = stats.bestDayChapters,
                        topWorkTitle = topWork?.title,
                        topWorkIsAdult = topWork?.isAdult ?: false,
                        topWorkActiveSeconds = topWork?.activeSeconds ?: 0,
                        topGenre = topGenre?.genre,
                        topGenreShare = topGenre?.share ?: 0.0,
                        topGenreIsAdult = topGenre?.isAdult ?: false,
                        completions = stats.completions.map { it.title },
                        completionsAdult = stats.completions.map { it.isAdult },
                        streakCurrent = streak.current,
                        freezesHeld = streak.freezesHeld,
                        freezeUsedInWeek = streak.freezeCoveredDates.any {
                            !it.isBefore(start) && !it.isAfter(today)
                        },
                        level = VerseStatsLogic.levelForXp(repository.totalXp()).level,
                        persona = VerseStatsLogic.persona(stats, 7).keySuffix,
                        dayActiveSeconds = (0..6).map {
                            stats.dayActiveSeconds[start.plusDays(it.toLong())] ?: 0L
                        },
                    )
                }
            }
            payload = loaded
            loadFailed = loaded == null
            isPreview = weekKey == null
            if (shareOnOpen && loaded != null) showShareDialog = true
        }

        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            if (isPreview) {
                                stringResource(MR.strings.verse_weekly_this_week_so_far)
                            } else {
                                stringResource(MR.strings.verse_weekly_title)
                            },
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = { navigator.pop() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                        }
                    },
                )
            },
        ) { padding ->
            val report = payload
            if (report == null) {
                Box(
                    Modifier.fillMaxSize().padding(padding),
                    contentAlignment = Alignment.Center,
                ) {
                    if (loadFailed) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(24.dp),
                        ) {
                            Text(
                                stringResource(MR.strings.verse_weekly_empty),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Button(onClick = { reloadKey++ }) {
                                Text(stringResource(MR.strings.action_retry))
                            }
                        }
                    } else {
                        CircularProgressIndicator()
                    }
                }
                return@Scaffold
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item { WeeklyHeaderCard(report) }
                item { WeeklyNumbersCard(report) }
                item { WeeklyChartCard(report) }
                item { WeeklyHighlightsCard(report) }
                item {
                    Button(
                        onClick = { showShareDialog = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(MR.strings.verse_weekly_share_card))
                    }
                }
                if (report.estimated) {
                    item {
                        Text(
                            stringResource(MR.strings.verse_weekly_estimated_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        if (showShareDialog) {
            payload?.let { report ->
                ShareOptionsDialog(
                    onDismiss = { showShareDialog = false },
                    onShare = { hideTitles, hideGenres, hideTime, includeAdult ->
                        showShareDialog = false
                        scope.launch {
                            val bitmap = withContext(Dispatchers.Default) {
                                renderWeeklyCard(
                                    context = context,
                                    report = report,
                                    hideTitles = hideTitles,
                                    hideGenres = hideGenres,
                                    hideTime = hideTime,
                                    includeAdult = includeAdult,
                                )
                            }
                            StatsCardRenderer.share(
                                context,
                                bitmap,
                                "verse-weekly-${report.weekKey}",
                            )
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun WeeklyHeaderCard(report: WeeklyReportPayload) {
    val formatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
        .withLocale(Locale.getDefault())
    val start = LocalDate.parse(report.weekStart)
    val end = LocalDate.parse(report.weekEnd)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                stringResource(
                    MR.strings.verse_weekly_range,
                    start.format(formatter),
                    end.format(formatter),
                ),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                stringResource(MR.strings.verse_stats_level, report.level) + " · " +
                    personaLabel(report.persona),
                style = MaterialTheme.typography.bodyMedium,
                color = Color(0xFFE8B84B),
            )
            Text(
                stringResource(
                    MR.strings.verse_weekly_streak_status,
                    report.streakCurrent,
                    report.freezesHeld,
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                stringResource(MR.strings.verse_weekly_qualified_days, report.qualifiedDays),
                style = MaterialTheme.typography.bodyMedium,
            )
            if (report.freezeUsedInWeek) {
                Text(
                    stringResource(MR.strings.verse_weekly_freeze_used),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun WeeklyNumbersCard(report: WeeklyReportPayload) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            DeltaRow(
                stringResource(MR.strings.verse_stats_chapters_read),
                "${report.chapters}",
                report.deltaChaptersPercent,
            )
            DeltaRow(
                stringResource(MR.strings.verse_stats_episodes_watched),
                "${report.episodes}",
                report.deltaEpisodesPercent,
            )
            StatRow(stringResource(MR.strings.verse_stats_pages_read), "${report.pages}")
            DeltaRow(
                stringResource(MR.strings.verse_stats_active_time),
                StatsCardRenderer.formatDuration(report.activeSeconds),
                report.deltaActivePercent,
            )
            DeltaRow(
                stringResource(MR.strings.verse_weekly_xp_gained),
                "+${report.xp} XP",
                report.deltaXpPercent,
            )
        }
    }
}

@Composable
private fun DeltaRow(label: String, value: String, deltaPercent: Int?) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(8.dp))
        val deltaText = when {
            deltaPercent == null -> stringResource(MR.strings.verse_weekly_new)
            deltaPercent > 0 -> "▲ $deltaPercent%"
            deltaPercent < 0 -> "▼ ${-deltaPercent}%"
            else -> "0%"
        }
        Text(
            deltaText + " " + stringResource(MR.strings.verse_weekly_vs_prev),
            style = MaterialTheme.typography.bodySmall,
            color = when {
                deltaPercent == null || deltaPercent == 0 -> MaterialTheme.colorScheme.onSurfaceVariant
                deltaPercent > 0 -> Color(0xFF4CAF50)
                else -> MaterialTheme.colorScheme.error
            },
        )
    }
}

@Composable
private fun WeeklyChartCard(report: WeeklyReportPayload) {
    val max = report.dayActiveSeconds.maxOrNull()?.coerceAtLeast(1) ?: 1
    val start = LocalDate.parse(report.weekStart)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            report.bestDay?.let { bestDay ->
                val formatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
                    .withLocale(Locale.getDefault())
                Text(
                    stringResource(
                        MR.strings.verse_weekly_best_day,
                        LocalDate.parse(bestDay).format(formatter),
                        StatsCardRenderer.formatDuration(report.bestDayActiveSeconds),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
            Row(
                Modifier.fillMaxWidth().height(120.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
            ) {
                report.dayActiveSeconds.forEachIndexed { index, seconds ->
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom,
                    ) {
                        Box(
                            Modifier
                                .width(28.dp)
                                .height((8 + 84 * seconds / max).toInt().dp)
                                .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                .background(Color(0xFFE8B84B)),
                        )
                        Text(
                            start.plusDays(index.toLong()).dayOfWeek
                                .getDisplayName(
                                    java.time.format.TextStyle.NARROW,
                                    Locale.getDefault(),
                                ),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }
}

/** Explicit-hentai titles render only at the ALL content tier;
 * mature/+18 titles always render. Read live per composition. */
@Composable
internal fun rememberShowAdultTitles(): Boolean = remember {
    eu.kanade.domain.source.service.SourcePreferences(Injekt.get<PreferenceStore>())
        .mangaContentTier() == mihon.domain.extension.manga.model.MangaContentTier.ALL
}

@Composable
private fun WeeklyHighlightsCard(report: WeeklyReportPayload) {
    val showAdult = rememberShowAdultTitles()
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            report.topWorkTitle?.let { title ->
                StatRow(
                    stringResource(MR.strings.verse_weekly_top_work),
                    if (report.topWorkIsAdult && !showAdult) {
                        stringResource(MR.strings.verse_stats_adult_work_hidden)
                    } else {
                        title
                    },
                )
            }
            report.topGenre
                ?.takeIf {
                    showAdult ||
                        (
                            !report.topGenreIsAdult &&
                                !VerseStatsLogic.isAdultGenre(it)
                            )
                }
                ?.let { genre ->
                    StatRow(
                        stringResource(MR.strings.verse_weekly_top_genre),
                        "$genre (${(report.topGenreShare * 100).toInt()}%)",
                    )
                }
            if (report.completions.isNotEmpty()) {
                Text(
                    stringResource(MR.strings.verse_weekly_completions),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                )
                report.completions.forEachIndexed { index, title ->
                    val adult = report.completionsAdult.getOrElse(index) { false }
                    Text(
                        "• " + if (adult && !showAdult) {
                            stringResource(MR.strings.verse_stats_adult_work_hidden)
                        } else {
                            title
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            if (report.isEmpty) {
                Text(
                    stringResource(MR.strings.verse_weekly_empty),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
internal fun ShareOptionsDialog(
    onDismiss: () -> Unit,
    onShare: (hideTitles: Boolean, hideGenres: Boolean, hideTime: Boolean, includeAdult: Boolean) -> Unit,
) {
    // Adult titles excluded by default and reset every share session:
    // these states live only for this dialog instance.
    var hideTitles by remember { mutableStateOf(false) }
    var hideGenres by remember { mutableStateOf(false) }
    var hideTime by remember { mutableStateOf(false) }
    var includeAdult by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(MR.strings.verse_weekly_share_card)) },
        text = {
            Column {
                ShareToggle(stringResource(MR.strings.verse_stats_hide_titles), hideTitles) {
                    hideTitles = it
                }
                ShareToggle(stringResource(MR.strings.verse_stats_hide_genres), hideGenres) {
                    hideGenres = it
                }
                ShareToggle(stringResource(MR.strings.verse_stats_hide_time), hideTime) {
                    hideTime = it
                }
                ShareToggle(
                    stringResource(MR.strings.verse_stats_include_adult_titles),
                    includeAdult,
                ) { includeAdult = it }
            }
        },
        confirmButton = {
            TextButton(onClick = { onShare(hideTitles, hideGenres, hideTime, includeAdult) }) {
                Text(stringResource(MR.strings.action_share))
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
private fun ShareToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onCheckedChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

private fun renderWeeklyCard(
    context: android.content.Context,
    report: WeeklyReportPayload,
    hideTitles: Boolean,
    hideGenres: Boolean,
    hideTime: Boolean,
    includeAdult: Boolean,
): android.graphics.Bitmap {
    fun str(res: dev.icerock.moko.resources.StringResource): String =
        context.contextStringResource(res)
    val lines = mutableListOf<StatsCardRenderer.CardLine>()
    lines += StatsCardRenderer.CardLine(
        str(MR.strings.verse_stats_chapters_read),
        "${report.chapters}",
    )
    lines += StatsCardRenderer.CardLine(
        str(MR.strings.verse_stats_episodes_watched),
        "${report.episodes}",
    )
    if (!hideTime) {
        lines += StatsCardRenderer.CardLine(
            str(MR.strings.verse_stats_active_time),
            StatsCardRenderer.formatDuration(report.activeSeconds),
        )
    }
    lines += StatsCardRenderer.CardLine(str(MR.strings.verse_weekly_xp_gained), "+${report.xp}")
    if (!hideTitles) {
        report.topWorkTitle?.let { title ->
            lines += StatsCardRenderer.CardLine(
                str(MR.strings.verse_weekly_top_work),
                if (report.topWorkIsAdult && !includeAdult) {
                    str(MR.strings.verse_stats_adult_work_hidden)
                } else {
                    title
                },
            )
        }
    }
    if (!hideGenres) {
        report.topGenre
            ?.takeIf {
                includeAdult ||
                    (
                        !report.topGenreIsAdult &&
                            !VerseStatsLogic.isAdultGenre(it)
                        )
            }
            ?.let { genre ->
                lines += StatsCardRenderer.CardLine(
                    str(MR.strings.verse_weekly_top_genre),
                    genre,
                )
            }
    }
    return StatsCardRenderer.render(
        width = 1080,
        height = 1350,
        title = str(MR.strings.verse_weekly_title),
        subtitle = "${report.weekStart} — ${report.weekEnd}",
        headlineValue = if (hideTime) {
            "${report.chapters + report.episodes}"
        } else {
            StatsCardRenderer.formatDuration(report.activeSeconds)
        },
        headlineLabel = if (hideTime) {
            str(MR.strings.verse_stats_chapters_read)
        } else {
            str(MR.strings.verse_stats_active_time)
        },
        lines = lines,
        personaLabel = null,
    )
}

@Composable
internal fun personaLabel(persona: String): String = stringResource(
    when (persona) {
        "night_owl" -> MR.strings.verse_wrapped_persona_night_owl
        "binge_reader" -> MR.strings.verse_wrapped_persona_binge_reader
        "completionist" -> MR.strings.verse_wrapped_persona_completionist
        "genre_explorer" -> MR.strings.verse_wrapped_persona_genre_explorer
        "steady_flame" -> MR.strings.verse_wrapped_persona_steady_flame
        "balanced" -> MR.strings.verse_wrapped_persona_balanced
        else -> MR.strings.verse_wrapped_persona_verse_reader
    },
)

/** Past weekly reports: immutable snapshots, newest first, per-report delete. */
class WeeklyReportsListScreen : Screen {

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val scope = rememberCoroutineScope()
        var reports by remember { mutableStateOf<List<WeeklyReportPayload>>(emptyList()) }
        var unseen by remember { mutableStateOf<Set<String>>(emptySet()) }
        var refreshKey by remember { mutableStateOf(0) }
        val deleteReportDescription = stringResource(MR.strings.verse_weekly_delete_report)

        LaunchedEffect(refreshKey) {
            val repository = ActivityRepository()
            val rows = withContext(Dispatchers.IO) { repository.weeklyReportRows() }
            reports = withContext(Dispatchers.IO) { repository.weeklyReports() }
            unseen = rows.filter { it.seen_at == null }.map { it.week_key }.toSet()
        }

        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(MR.strings.verse_weekly_past_title)) },
                    navigationIcon = {
                        IconButton(onClick = { navigator.pop() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                        }
                    },
                )
            },
        ) { padding ->
            if (reports.isEmpty()) {
                Box(
                    Modifier.fillMaxSize().padding(padding),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(stringResource(MR.strings.verse_weekly_empty))
                }
                return@Scaffold
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(reports, key = { it.weekKey }) { report ->
                    Card(
                        Modifier.fillMaxWidth().clickable {
                            navigator.push(WeeklyReportScreen(weekKey = report.weekKey))
                        },
                    ) {
                        Row(
                            Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "${report.weekStart} — ${report.weekEnd}" +
                                        if (report.weekKey in unseen) " •" else "",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    "${report.chapters} · ${report.episodes} · " +
                                        StatsCardRenderer.formatDuration(report.activeSeconds),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            IconButton(
                                modifier = Modifier.semantics {
                                    contentDescription = deleteReportDescription
                                },
                                onClick = {
                                    scope.launch(Dispatchers.IO) {
                                        ActivityRepository().deleteWeeklyReport(report.weekKey)
                                        withContext(Dispatchers.Main) { refreshKey++ }
                                    }
                                },
                            ) {
                                Text(
                                    stringResource(MR.strings.action_delete),
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
