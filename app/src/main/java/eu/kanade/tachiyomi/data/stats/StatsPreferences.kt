package eu.kanade.tachiyomi.data.stats

import tachiyomi.core.common.preference.PreferenceStore
import java.time.DayOfWeek
import java.time.LocalTime

/**
 * Verse stats preferences. Weekly report defaults: enabled, report Monday
 * 09:00 covering the complete previous Mon-Sun week, quiet hours
 * 22:00-08:00. The week starts on the report day itself and ends the day
 * before the next report: a Thursday report covers Thu-Wed, a Friday
 * report covers Fri-Thu.
 */
class StatsPreferences(
    private val preferenceStore: PreferenceStore,
) {
    fun weeklyReportEnabled() = preferenceStore.getBoolean("pref_verse_weekly_report_enabled", true)

    /** ISO day of week 1 (Mon) .. 7 (Sun) the report notification fires. */
    fun weeklyReportDay() = preferenceStore.getInt("pref_verse_weekly_report_day", DayOfWeek.MONDAY.value)

    fun weeklyReportHour() = preferenceStore.getInt("pref_verse_weekly_report_hour", 9)

    fun weeklyReportMinute() = preferenceStore.getInt("pref_verse_weekly_report_minute", 0)

    fun quietStartHour() = preferenceStore.getInt("pref_verse_stats_quiet_start", 22)

    fun quietEndHour() = preferenceStore.getInt("pref_verse_stats_quiet_end", 8)

    /** Daily goal in active minutes (5/10/15/30). */
    fun dailyGoalMinutes() = preferenceStore.getInt("pref_verse_stats_daily_goal_minutes", 15)

    fun backfillDone() = preferenceStore.getBoolean("pref_verse_stats_backfill_done", false)

    /** Week key of the last comeback push, so it is sent once then silence. */
    fun lastComebackWeekKey() = preferenceStore.getString("pref_verse_weekly_comeback_week", "")

    fun reportDayOfWeek(): DayOfWeek =
        DayOfWeek.of(weeklyReportDay().get().coerceIn(1, 7))

    /**
     * Week starts on the report day: the report firing that morning covers
     * the complete week that ended yesterday (Mon report -> prev Mon-Sun).
     */
    fun weekStartDay(): DayOfWeek = reportDayOfWeek()

    fun reportTime(): LocalTime = LocalTime.of(
        weeklyReportHour().get().coerceIn(0, 23),
        weeklyReportMinute().get().coerceIn(0, 59),
    )

    fun quietStart(): LocalTime = LocalTime.of(quietStartHour().get().coerceIn(0, 23), 0)

    fun quietEnd(): LocalTime = LocalTime.of(quietEndHour().get().coerceIn(0, 23), 0)
}
