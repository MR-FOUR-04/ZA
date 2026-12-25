package eu.kanade.tachiyomi.data.stats

import kotlinx.serialization.Serializable

/**
 * Immutable weekly report snapshot stored as JSON in verse_weekly_reports.
 * Deleting history later never rewrites a past report. Explicit-hentai
 * top-work titles / top genre are stored raw with their flags so every
 * render/share path can mask them against the live tier; notification
 * bodies never contain titles at all. Mature works are never flagged.
 */
@Serializable
data class WeeklyReportPayload(
    val weekKey: String,
    val weekStart: String,
    val weekEnd: String,
    val chapters: Int = 0,
    val episodes: Int = 0,
    val pages: Int = 0,
    val activeSeconds: Long = 0,
    val xp: Int = 0,
    val qualifiedDays: Int = 0,
    val activeDays: Int = 0,
    val estimated: Boolean = false,
    val deltaChaptersPercent: Int? = null,
    val deltaEpisodesPercent: Int? = null,
    val deltaActivePercent: Int? = null,
    val deltaXpPercent: Int? = null,
    val bestDay: String? = null,
    val bestDayActiveSeconds: Long = 0,
    val bestDayChapters: Int = 0,
    val topWorkTitle: String? = null,
    val topWorkIsAdult: Boolean = false,
    val topWorkActiveSeconds: Long = 0,
    val topGenre: String? = null,
    val topGenreShare: Double = 0.0,
    /** Top genre is explicit hentai; mask below ALL at render.
     * Missing in old snapshots = not explicit (their top genre
     * was pre-filtered at generation). */
    val topGenreIsAdult: Boolean = false,
    val completions: List<String> = emptyList(),
    /** Parallel to [completions]; missing in old snapshots = not adult. */
    val completionsAdult: List<Boolean> = emptyList(),
    val streakCurrent: Int = 0,
    val freezesHeld: Int = 0,
    val freezeUsedInWeek: Boolean = false,
    val level: Int = 1,
    val persona: String = "verse_reader",
    /** Active seconds for each of the 7 days, week-start first. */
    val dayActiveSeconds: List<Long> = List(7) { 0L },
    val comeback: Boolean = false,
) {
    val isEmpty: Boolean
        get() = chapters == 0 && episodes == 0 && activeSeconds == 0L
}

/** Backup export DTOs (opaque JSON in the backup file, ProtoNumber 508). */
@Serializable
data class BackupVerseStats(
    val sessions: List<BackupActivitySession> = emptyList(),
    val weeklyReports: List<BackupWeeklyReport> = emptyList(),
)

@Serializable
data class BackupActivitySession(
    val kind: String,
    val entryId: Long,
    val itemId: Long,
    val workKey: String,
    val title: String,
    val genres: List<String> = emptyList(),
    val isAdult: Boolean = false,
    val startedAt: Long,
    val endedAt: Long,
    val localDate: String,
    val tzId: String = "",
    val activeSeconds: Long = 0,
    val pagesViewed: Int = 0,
    val pagesTotal: Int = 0,
    val viewedPages: List<Int> = emptyList(),
    val clockGuarded: Boolean = false,
    val progressFrom: Double = 0.0,
    val progressTo: Double = 0.0,
    val completed: Boolean = false,
    val qualifiedCompletion: Boolean = false,
    val firstCompletion: Boolean = false,
    val workCompleted: Boolean = false,
    val watchedSeconds: Long = 0,
    val durationSeconds: Long = 0,
    val milestoneXp: Int = 0,
    val origin: String = "live",
)

@Serializable
data class BackupWeeklyReport(
    val weekKey: String,
    val weekStart: String,
    val weekEnd: String,
    val generatedAt: Long,
    val payload: String,
    val comeback: Boolean = false,
)
