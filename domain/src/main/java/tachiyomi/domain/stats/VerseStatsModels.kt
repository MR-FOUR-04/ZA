package tachiyomi.domain.stats

import java.time.LocalDate

/** Kind of tracked activity. Stored as [storageValue] in the activity DB. */
enum class VerseActivityKind(val storageValue: String) {
    MANGA("manga"),
    ANIME("anime"),
    ;

    companion object {
        fun fromStorage(value: String): VerseActivityKind =
            entries.firstOrNull { it.storageValue == value } ?: MANGA
    }
}

/** Where a session row came from. Only [LIVE] ever earns XP or qualifies a day. */
enum class VerseSessionOrigin(val storageValue: String) {
    LIVE("live"),
    BACKFILL("backfill"),
    ;

    companion object {
        /** Unknown origins fail safe to [BACKFILL]: never earn XP by accident. */
        fun fromStorage(value: String): VerseSessionOrigin =
            entries.firstOrNull { it.storageValue == value } ?: BACKFILL
    }
}

/**
 * One recorded reading/watching segment (one chapter or episode sitting).
 * Title/genres/adult are snapshots so stats survive work deletion and can
 * mask adult works in share cards without re-resolving the library entry.
 */
data class VerseActivitySession(
    val id: Long = 0,
    val kind: VerseActivityKind,
    val entryId: Long,
    val itemId: Long,
    val workKey: String,
    val title: String,
    val genres: List<String> = emptyList(),
    val isAdult: Boolean = false,
    val startedAt: Long,
    val endedAt: Long,
    val localDate: LocalDate,
    val tzId: String = "",
    val activeSeconds: Long = 0,
    val pagesViewed: Int = 0,
    val pagesTotal: Int = 0,
    /** Distinct counted page indices this segment (reader coverage union). */
    val viewedPages: List<Int> = emptyList(),
    val progressFrom: Double = 0.0,
    val progressTo: Double = 0.0,
    val completed: Boolean = false,
    /** Chapter/episode completion met the anti-gaming bar (dwell/time). */
    val qualifiedCompletion: Boolean = false,
    val firstCompletion: Boolean = false,
    val workCompleted: Boolean = false,
    /** Content seconds actually watched (anime; seeks excluded). */
    val watchedSeconds: Long = 0,
    /** Episode duration seconds when known (anime coverage denominator). */
    val durationSeconds: Long = 0,
    /**
     * Clock guard tripped (wall clock moved backwards past max-seen, or the
     * session date was future-clamped): records for display, but earns no
     * XP and never qualifies a day or counts as a completion.
     */
    val clockGuarded: Boolean = false,
    /** Streak-milestone XP persisted on this row; recompute keeps it once. */
    val milestoneXp: Int = 0,
    val xpAwarded: Int = 0,
    val origin: VerseSessionOrigin = VerseSessionOrigin.LIVE,
)

/** Per-day rollup. [estimated] rows come from history backfill only. */
data class VerseActivityDay(
    val date: LocalDate,
    val chapters: Int = 0,
    val episodes: Int = 0,
    val pages: Int = 0,
    val activeSeconds: Long = 0,
    val xp: Int = 0,
    val qualified: Boolean = false,
    val freezeUsed: Boolean = false,
    val estimated: Boolean = false,
)

data class VerseStreakState(
    val current: Int = 0,
    val longest: Int = 0,
    val longestStart: LocalDate? = null,
    val longestEnd: LocalDate? = null,
    val lastQualifiedDate: LocalDate? = null,
    val freezesHeld: Int = 1,
    val freezeCoveredDates: Set<LocalDate> = emptySet(),
    val totalXp: Int = 0,
    val maxSeenDate: LocalDate? = null,
    /** True while the current streak still rests on estimated backfill days. */
    val estimatedSeed: Boolean = false,
)

data class VerseLevelInfo(
    val level: Int,
    val totalXp: Int,
    val xpIntoLevel: Int,
    val xpForNextLevel: Int,
    /** 0..1 progress through the current level. */
    val progress: Float,
    /** i18n key name, e.g. verse_stats_level_title_5. */
    val titleKey: String,
)

data class VerseTopWork(
    val workKey: String,
    val title: String,
    val kind: VerseActivityKind,
    val isAdult: Boolean,
    val activeSeconds: Long,
    val chapters: Int,
    val episodes: Int,
)

/** A finished work in a period, carrying its adult flag for masking. */
data class VerseCompletion(
    val title: String,
    val isAdult: Boolean,
)

data class VerseTopGenre(
    val genre: String,
    val activeSeconds: Long,
    /** Share of genre-weighted time, 0..1. */
    val share: Double,
    /** The genre tag itself is explicit hentai (hentai/porn/xxx). */
    val isAdult: Boolean = false,
    /** Portion of [activeSeconds] contributed by explicit-hentai works. */
    val adultSeconds: Long = 0,
)

/** Aggregated stats over an arbitrary date range (week/month/year/all). */
data class VersePeriodStats(
    val start: LocalDate,
    val end: LocalDate,
    val chapters: Int = 0,
    val episodes: Int = 0,
    val pages: Int = 0,
    val activeSeconds: Long = 0,
    val xp: Int = 0,
    /** Live-recorded active days only; estimated days are separate. */
    val activeDays: Int = 0,
    val estimatedActiveDays: Int = 0,
    /** Backfill touches, shown only as estimated context, never completions. */
    val estimatedChapters: Int = 0,
    val estimatedEpisodes: Int = 0,
    val qualifiedDays: Int = 0,
    val estimated: Boolean = false,
    val bestDay: LocalDate? = null,
    val bestDayActiveSeconds: Long = 0,
    val bestDayChapters: Int = 0,
    val topWorks: List<VerseTopWork> = emptyList(),
    val topGenres: List<VerseTopGenre> = emptyList(),
    val completions: List<VerseCompletion> = emptyList(),
    val worksCompleted: Int = 0,
    val mangaSeconds: Long = 0,
    val animeSeconds: Long = 0,
    /** Active seconds by local hour 0..23 (session start hour). */
    val hourSeconds: List<Long> = List(24) { 0L },
    val dayActiveSeconds: Map<LocalDate, Long> = emptyMap(),
    val dayChapters: Map<LocalDate, Int> = emptyMap(),
    val firstWorkTitle: String? = null,
    val firstWorkIsAdult: Boolean = false,
    val bingeDays: Int = 0,
    val longestStreakInPeriod: Int = 0,
) {
    val isEmpty: Boolean
        get() = chapters == 0 && episodes == 0 && activeSeconds == 0L
}

enum class VersePersona(val keySuffix: String) {
    NIGHT_OWL("night_owl"),
    BINGE_READER("binge_reader"),
    COMPLETIONIST("completionist"),
    GENRE_EXPLORER("genre_explorer"),
    STEADY_FLAME("steady_flame"),
    BALANCED("balanced"),
    VERSE_READER("verse_reader"),
}
