package eu.kanade.tachiyomi.ui.stats.verse

import android.content.Context
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.tachiyomi.data.notification.weekly.WeeklyReportScheduler
import eu.kanade.tachiyomi.data.stats.ActivityRepository
import eu.kanade.tachiyomi.data.stats.StatsPreferences
import eu.kanade.tachiyomi.data.stats.WeeklyReportPayload
import kotlinx.coroutines.flow.update
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.domain.stats.VerseActivityDay
import tachiyomi.domain.stats.VerseLevelInfo
import tachiyomi.domain.stats.VersePeriodStats
import tachiyomi.domain.stats.VerseStatsLogic
import tachiyomi.domain.stats.VerseStreakState
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.time.DayOfWeek
import java.time.LocalDate

data class VerseStatsUiState(
    val loading: Boolean = true,
    val streak: VerseStreakState = VerseStreakState(),
    val level: VerseLevelInfo = VerseStatsLogic.levelForXp(0),
    val totals: VersePeriodStats? = null,
    val thisWeek: VersePeriodStats? = null,
    val thisWeekStart: LocalDate = LocalDate.now(),
    val heatmapDays: List<VerseActivityDay> = emptyList(),
    val todayActiveSeconds: Long = 0,
    val todayQualified: Boolean = false,
    val dailyGoalMinutes: Int = 15,
    val weeklyEnabled: Boolean = true,
    val reportDay: DayOfWeek = DayOfWeek.MONDAY,
    val reportHour: Int = 9,
    val reportMinute: Int = 0,
    val quietStartHour: Int = 22,
    val quietEndHour: Int = 8,
    val pastReports: List<WeeklyReportPayload> = emptyList(),
    val unseenReports: Int = 0,
    val averageSessionSeconds: Long = 0,
    val bestWeekday: DayOfWeek? = null,
    val nightShare: Double = 0.0,
)

class VerseStatsScreenModel(
    private val repository: ActivityRepository = ActivityRepository(),
    private val preferences: StatsPreferences = StatsPreferences(Injekt.get<PreferenceStore>()),
) : StateScreenModel<VerseStatsUiState>(VerseStatsUiState()) {

    init {
        reload()
    }

    fun reload() {
        screenModelScope.launchIO {
            // First stats open runs the one-time estimated backfill.
            repository.backfillIfNeeded(preferences)
            val today = LocalDate.now()
            val streak = repository.refreshStreak(today)
            val allSessions = repository.allSessions()
            val totals = VerseStatsLogic.aggregate(
                sessions = allSessions,
                start = allSessions.minOfOrNull { it.localDate } ?: today,
                end = today,
                qualifiedDates = repository.allDays()
                    .filter { it.qualified && !it.estimated }.map { it.date }.toSet(),
            )
            val weekStart = VerseStatsLogic.weekStart(today, preferences.weekStartDay())
            val thisWeek = repository.periodStats(weekStart, today)
            val heatmapStart = today.minusDays(HEATMAP_DAYS - 1L)
            val heatmap = repository.daysInRange(heatmapStart, today)
            val todayDay = heatmap.firstOrNull { it.date == today }
            val liveSessions = allSessions.filter {
                it.origin == tachiyomi.domain.stats.VerseSessionOrigin.LIVE
            }
            val weekdaySeconds = liveSessions.groupBy { it.localDate.dayOfWeek }
                .mapValues { (_, sessions) -> sessions.sumOf { it.activeSeconds } }
            val reportRows = repository.weeklyReportRows()
            mutableState.update {
                it.copy(
                    loading = false,
                    streak = streak,
                    level = VerseStatsLogic.levelForXp(streak.totalXp),
                    totals = totals,
                    thisWeek = thisWeek,
                    thisWeekStart = weekStart,
                    heatmapDays = heatmap,
                    todayActiveSeconds = todayDay?.activeSeconds ?: 0,
                    todayQualified = todayDay?.qualified ?: false,
                    dailyGoalMinutes = preferences.dailyGoalMinutes().get(),
                    weeklyEnabled = preferences.weeklyReportEnabled().get(),
                    reportDay = preferences.reportDayOfWeek(),
                    reportHour = preferences.weeklyReportHour().get(),
                    reportMinute = preferences.weeklyReportMinute().get(),
                    quietStartHour = preferences.quietStartHour().get(),
                    quietEndHour = preferences.quietEndHour().get(),
                    pastReports = repository.weeklyReports(),
                    unseenReports = reportRows.count { row -> row.seen_at == null },
                    averageSessionSeconds = if (liveSessions.isEmpty()) {
                        0
                    } else {
                        liveSessions.sumOf { session -> session.activeSeconds } / liveSessions.size
                    },
                    bestWeekday = weekdaySeconds.maxByOrNull { entry -> entry.value }?.key,
                    nightShare = if (totals.activeSeconds > 0) {
                        val night = totals.hourSeconds[23] +
                            (0..4).sumOf { hour -> totals.hourSeconds[hour] }
                        night.toDouble() / totals.activeSeconds
                    } else {
                        0.0
                    },
                )
            }
        }
    }

    fun setWeeklyEnabled(context: Context, enabled: Boolean) {
        preferences.weeklyReportEnabled().set(enabled)
        mutableState.update { it.copy(weeklyEnabled = enabled) }
        WeeklyReportScheduler.schedule(context)
    }

    fun setReportDay(context: Context, day: DayOfWeek) {
        preferences.weeklyReportDay().set(day.value)
        mutableState.update { it.copy(reportDay = day) }
        WeeklyReportScheduler.schedule(context)
        reload()
    }

    fun setReportTime(context: Context, hour: Int, minute: Int) {
        preferences.weeklyReportHour().set(hour)
        preferences.weeklyReportMinute().set(minute)
        mutableState.update { it.copy(reportHour = hour, reportMinute = minute) }
        WeeklyReportScheduler.schedule(context)
    }

    fun setQuietHours(context: Context, startHour: Int, endHour: Int) {
        preferences.quietStartHour().set(startHour)
        preferences.quietEndHour().set(endHour)
        mutableState.update { it.copy(quietStartHour = startHour, quietEndHour = endHour) }
        WeeklyReportScheduler.schedule(context)
    }

    fun setDailyGoal(minutes: Int) {
        preferences.dailyGoalMinutes().set(minutes)
        mutableState.update { it.copy(dailyGoalMinutes = minutes) }
    }

    fun deleteAllStats() {
        screenModelScope.launchIO {
            repository.deleteAllStats(preferences)
            reload()
        }
    }

    companion object {
        const val HEATMAP_DAYS = 182 // 26 weeks
    }
}
