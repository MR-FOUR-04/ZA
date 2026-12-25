package eu.kanade.tachiyomi.ui.stats.verse

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.tachiyomi.data.stats.ActivityRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tachiyomi.domain.stats.VersePeriodStats
import tachiyomi.domain.stats.VerseStatsLogic
import tachiyomi.i18n.MR
import tachiyomi.i18n.verse_stats_active_time
import tachiyomi.i18n.verse_stats_adult_work_hidden
import tachiyomi.i18n.verse_stats_chapters_read
import tachiyomi.i18n.verse_stats_episodes_watched
import tachiyomi.i18n.verse_stats_level
import tachiyomi.i18n.verse_stats_level_label
import tachiyomi.i18n.verse_stats_longest_streak
import tachiyomi.i18n.verse_stats_streak_label
import tachiyomi.i18n.verse_stats_top_genres
import tachiyomi.i18n.verse_stats_top_works
import tachiyomi.i18n.verse_stats_wrapped
import tachiyomi.i18n.verse_weekly_best_day
import tachiyomi.i18n.verse_weekly_completions
import tachiyomi.i18n.verse_weekly_share_card
import tachiyomi.i18n.verse_wrapped_first_work
import tachiyomi.i18n.verse_wrapped_month
import tachiyomi.i18n.verse_wrapped_persona_balanced
import tachiyomi.i18n.verse_wrapped_persona_binge_reader
import tachiyomi.i18n.verse_wrapped_persona_completionist
import tachiyomi.i18n.verse_wrapped_persona_genre_explorer
import tachiyomi.i18n.verse_wrapped_persona_night_owl
import tachiyomi.i18n.verse_wrapped_persona_steady_flame
import tachiyomi.i18n.verse_wrapped_persona_title
import tachiyomi.i18n.verse_wrapped_persona_verse_reader
import tachiyomi.i18n.verse_wrapped_warming_up
import tachiyomi.i18n.verse_wrapped_year
import tachiyomi.presentation.core.i18n.stringResource
import java.time.LocalDate
import tachiyomi.core.common.i18n.stringResource as contextStringResource

/**
 * Verse Wrapped: monthly and yearly recap cards. Eligibility gates keep
 * tiny numbers from scolding; below threshold a warming-up card shows
 * progress instead of a fake recap. Adult works are excluded from top
 * lists by default in every share, with an explicit per-share opt-in.
 */
class WrappedScreen : Screen {

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        var yearly by remember { mutableStateOf(false) }
        var stats by remember { mutableStateOf<VersePeriodStats?>(null) }
        var level by remember { mutableStateOf(1) }
        var streakCurrent by remember { mutableStateOf(0) }
        var showShareDialog by remember { mutableStateOf(false) }

        LaunchedEffect(yearly) {
            val repository = ActivityRepository()
            val today = LocalDate.now()
            val start = if (yearly) {
                LocalDate.of(today.year, 1, 1)
            } else {
                LocalDate.of(today.year, today.month, 1)
            }
            val loaded = withContext(Dispatchers.IO) {
                Triple(
                    repository.periodStats(start, today),
                    VerseStatsLogic.levelForXp(repository.totalXp()).level,
                    repository.refreshStreak(today).current,
                )
            }
            stats = loaded.first
            level = loaded.second
            streakCurrent = loaded.third
        }

        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(MR.strings.verse_stats_wrapped)) },
                    navigationIcon = {
                        IconButton(onClick = { navigator.pop() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                        }
                    },
                )
            },
        ) { padding ->
            val current = stats
            if (current == null) {
                Box(
                    Modifier.fillMaxSize().padding(padding),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
                return@Scaffold
            }
            val eligible = if (yearly) {
                VerseStatsLogic.wrappedYearEligible(current)
            } else {
                VerseStatsLogic.wrappedMonthEligible(current)
            }
            val periodDays = if (yearly) {
                LocalDate.now().dayOfYear
            } else {
                LocalDate.now().dayOfMonth
            }
            val persona = VerseStatsLogic.persona(current, periodDays)
            val showAdult = rememberShowAdultTitles()

            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = !yearly,
                            onClick = { yearly = false },
                            label = { Text(stringResource(MR.strings.verse_wrapped_month)) },
                        )
                        FilterChip(
                            selected = yearly,
                            onClick = { yearly = true },
                            label = { Text(stringResource(MR.strings.verse_wrapped_year)) },
                        )
                    }
                }
                if (!eligible) {
                    item {
                        Card(Modifier.fillMaxWidth()) {
                            Column(
                                Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    stringResource(MR.strings.verse_wrapped_warming_up),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                                StatRow(
                                    stringResource(MR.strings.verse_stats_chapters_read),
                                    "${current.chapters}",
                                )
                                StatRow(
                                    stringResource(MR.strings.verse_stats_episodes_watched),
                                    "${current.episodes}",
                                )
                                StatRow(
                                    stringResource(MR.strings.verse_stats_active_time),
                                    StatsCardRenderer.formatDuration(current.activeSeconds),
                                )
                            }
                        }
                    }
                } else {
                    item {
                        Card(Modifier.fillMaxWidth()) {
                            Column(
                                Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    StatsCardRenderer.formatDuration(current.activeSeconds),
                                    style = MaterialTheme.typography.displaySmall,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFFE8B84B),
                                )
                                Text(
                                    stringResource(MR.strings.verse_stats_active_time),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                StatRow(
                                    stringResource(MR.strings.verse_stats_chapters_read),
                                    "${current.chapters}",
                                )
                                StatRow(
                                    stringResource(MR.strings.verse_stats_episodes_watched),
                                    "${current.episodes}",
                                )
                                StatRow(
                                    stringResource(
                                        MR.strings.verse_stats_longest_streak,
                                        current.longestStreakInPeriod,
                                    ),
                                    "🔥 $streakCurrent",
                                )
                                StatRow(
                                    stringResource(MR.strings.verse_stats_level, level),
                                    "+${current.xp} XP",
                                )
                            }
                        }
                    }
                    item {
                        Card(Modifier.fillMaxWidth()) {
                            Column(
                                Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    stringResource(MR.strings.verse_stats_top_works),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                                current.topWorks.take(5).forEach { work ->
                                    StatRow(
                                        if (work.isAdult && !showAdult) {
                                            stringResource(MR.strings.verse_stats_adult_work_hidden)
                                        } else {
                                            work.title
                                        },
                                        StatsCardRenderer.formatDuration(work.activeSeconds),
                                    )
                                }
                                Text(
                                    stringResource(MR.strings.verse_stats_top_genres),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                                VerseStatsLogic.visibleTopGenres(
                                    current.topGenres,
                                    showAdult,
                                ).take(5).forEach { genre ->
                                    StatRow(genre.genre, "${(genre.share * 100).toInt()}%")
                                }
                            }
                        }
                    }
                    item {
                        Card(Modifier.fillMaxWidth()) {
                            Column(
                                Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                current.bestDay?.let { bestDay ->
                                    StatRow(
                                        stringResource(
                                            MR.strings.verse_weekly_best_day,
                                            bestDay.toString(),
                                            StatsCardRenderer.formatDuration(
                                                current.bestDayActiveSeconds,
                                            ),
                                        ),
                                        "${current.bestDayChapters}",
                                    )
                                }
                                current.firstWorkTitle?.let { title ->
                                    StatRow(
                                        stringResource(MR.strings.verse_wrapped_first_work),
                                        if (current.firstWorkIsAdult && !showAdult) {
                                            stringResource(
                                                MR.strings.verse_stats_adult_work_hidden,
                                            )
                                        } else {
                                            title
                                        },
                                    )
                                }
                                if (current.completions.isNotEmpty()) {
                                    Text(
                                        stringResource(MR.strings.verse_weekly_completions),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    current.completions.forEach { completion ->
                                        Text(
                                            "• " + if (completion.isAdult && !showAdult) {
                                                stringResource(
                                                    MR.strings.verse_stats_adult_work_hidden,
                                                )
                                            } else {
                                                completion.title
                                            },
                                            style = MaterialTheme.typography.bodyMedium,
                                        )
                                    }
                                }
                                Text(
                                    stringResource(MR.strings.verse_wrapped_persona_title),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Text(
                                    personaLabel(persona.keySuffix),
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFFE8B84B),
                                )
                            }
                        }
                    }
                    item {
                        Button(
                            onClick = { showShareDialog = true },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(MR.strings.verse_weekly_share_card))
                        }
                    }
                }
            }

            if (showShareDialog) {
                ShareOptionsDialog(
                    onDismiss = { showShareDialog = false },
                    onShare = { hideTitles, hideGenres, hideTime, includeAdult ->
                        showShareDialog = false
                        scope.launch {
                            val bitmap = withContext(Dispatchers.Default) {
                                renderWrappedCard(
                                    context = context,
                                    stats = current,
                                    yearly = yearly,
                                    level = level,
                                    streakCurrent = streakCurrent,
                                    personaSuffix = persona.keySuffix,
                                    hideTitles = hideTitles,
                                    hideGenres = hideGenres,
                                    hideTime = hideTime,
                                    includeAdult = includeAdult,
                                )
                            }
                            StatsCardRenderer.share(
                                context,
                                bitmap,
                                "verse-wrapped-${if (yearly) "year" else "month"}",
                            )
                        }
                    },
                )
            }
        }
    }
}

private fun renderWrappedCard(
    context: android.content.Context,
    stats: VersePeriodStats,
    yearly: Boolean,
    level: Int,
    streakCurrent: Int,
    personaSuffix: String,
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
        "${stats.chapters}",
    )
    lines += StatsCardRenderer.CardLine(
        str(MR.strings.verse_stats_episodes_watched),
        "${stats.episodes}",
    )
    if (!hideTitles) {
        stats.topWorks.firstOrNull { includeAdult || !it.isAdult }?.let { work ->
            lines += StatsCardRenderer.CardLine(
                str(MR.strings.verse_stats_top_works),
                work.title,
            )
        }
    }
    if (!hideGenres) {
        VerseStatsLogic.visibleTopGenres(stats.topGenres, includeAdult)
            .firstOrNull()?.let { genre ->
                lines += StatsCardRenderer.CardLine(
                    str(MR.strings.verse_stats_top_genres),
                    genre.genre,
                )
            }
    }
    lines += StatsCardRenderer.CardLine(
        str(MR.strings.verse_stats_level_label),
        "$level",
    )
    lines += StatsCardRenderer.CardLine(
        str(MR.strings.verse_stats_streak_label),
        "🔥 $streakCurrent",
    )
    val personaText = when (personaSuffix) {
        "night_owl" -> str(MR.strings.verse_wrapped_persona_night_owl)
        "binge_reader" -> str(MR.strings.verse_wrapped_persona_binge_reader)
        "completionist" -> str(MR.strings.verse_wrapped_persona_completionist)
        "genre_explorer" -> str(MR.strings.verse_wrapped_persona_genre_explorer)
        "steady_flame" -> str(MR.strings.verse_wrapped_persona_steady_flame)
        "balanced" -> str(MR.strings.verse_wrapped_persona_balanced)
        else -> str(MR.strings.verse_wrapped_persona_verse_reader)
    }
    return StatsCardRenderer.render(
        width = 1080,
        height = 1920,
        title = str(MR.strings.verse_stats_wrapped),
        subtitle = if (yearly) {
            str(MR.strings.verse_wrapped_year)
        } else {
            str(MR.strings.verse_wrapped_month)
        },
        headlineValue = if (hideTime) {
            "${stats.chapters + stats.episodes}"
        } else {
            StatsCardRenderer.formatDuration(stats.activeSeconds)
        },
        headlineLabel = if (hideTime) {
            str(MR.strings.verse_stats_chapters_read)
        } else {
            str(MR.strings.verse_stats_active_time)
        },
        lines = lines,
        personaLabel = personaText,
    )
}
