package tachiyomi.domain.stats

import tachiyomi.domain.work.AdultPolicy
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Pure Verse stats rules: streaks/freezes, XP/levels, period aggregation,
 * weekly-report scheduling math, Wrapped personas/eligibility and the
 * anti-gaming guards. No Android, no DB: everything here is unit-tested.
 *
 * Honesty rules baked in:
 * - Only live-recorded sessions earn XP or qualify a streak day.
 * - Backfill (estimated) days never grant XP/pages/time.
 * - Explicit-hentai works are masked/excluded by callers using
 *   [VerseTopWork.isAdult]; mature/+18 works stay visible.
 */
object VerseStatsLogic {

    // region Qualification

    const val QUALIFY_ACTIVE_SECONDS = 300L
    const val CHAPTER_MIN_ACTIVE_SECONDS = 60L
    const val CHAPTER_MIN_PAGE_RATIO = 0.8
    const val EPISODE_MIN_WATCHED_SECONDS = 300L
    const val EPISODE_MIN_RATIO = 0.9
    const val EPISODE_MIN_COVERAGE = 0.5

    /** End-reaching path still needs this much unique watched coverage. */
    const val EPISODE_MIN_END_COVERAGE = 0.35

    /** Unknown duration: 10+ unique watched minutes plus a seen transition. */
    const val EPISODE_UNKNOWN_MIN_WATCHED_SECONDS = 600L
    const val PAGE_DWELL_MS = 800L
    const val IDLE_GAP_SECONDS = 60L

    /** A chapter completion counts only with real page coverage and time. */
    fun chapterQualified(pagesViewed: Int, pagesTotal: Int, activeSeconds: Long): Boolean {
        if (pagesTotal <= 0) return false
        return pagesViewed.toDouble() / pagesTotal >= CHAPTER_MIN_PAGE_RATIO &&
            activeSeconds >= CHAPTER_MIN_ACTIVE_SECONDS
    }

    /**
     * An episode qualifies only on unique watched coverage (replay of the
     * same segment never double-counts; the recorder merges watched
     * intervals): at least half the duration actually watched, or 5+
     * minutes watched reaching 90% progress with at least 35% unique
     * coverage. Seek-to-end with a token watch never qualifies. Unknown
     * duration cannot prove coverage, so it needs 10+ watched minutes and
     * a seen transition.
     */
    fun episodeQualified(
        progressTo: Double,
        watchedSeconds: Long,
        durationSeconds: Long = 0,
        seenTransition: Boolean = false,
    ): Boolean {
        if (watchedSeconds <= 0) return false
        if (durationSeconds <= 0) {
            return seenTransition &&
                watchedSeconds >= EPISODE_UNKNOWN_MIN_WATCHED_SECONDS
        }
        val coverage = watchedSeconds.toDouble() / durationSeconds
        if (coverage >= EPISODE_MIN_COVERAGE) return true
        return watchedSeconds >= EPISODE_MIN_WATCHED_SECONDS &&
            progressTo >= EPISODE_MIN_RATIO &&
            coverage >= EPISODE_MIN_END_COVERAGE
    }

    /** Reader completion coverage: distinct pages viewed reach 80%. */
    fun chapterCoverageMet(pagesViewed: Int, pagesTotal: Int): Boolean =
        pagesTotal > 0 && pagesViewed.toDouble() / pagesTotal >= CHAPTER_MIN_PAGE_RATIO

    /**
     * Whether a session counts toward chapter/episode completion totals.
     * Backfill touches never count; live completions need qualified
     * coverage (reader distinct pages, player watched coverage).
     */
    fun countsAsCompletion(session: VerseActivitySession): Boolean {
        if (session.origin != VerseSessionOrigin.LIVE || !session.completed) return false
        // Clock-guarded sessions (backwards jump / future clamp) never
        // count, however complete they look.
        if (session.clockGuarded) return false
        return when (session.kind) {
            VerseActivityKind.MANGA ->
                session.qualifiedCompletion ||
                    (
                        chapterCoverageMet(session.pagesViewed, session.pagesTotal) &&
                            session.activeSeconds >= CHAPTER_MIN_ACTIVE_SECONDS
                        )

            VerseActivityKind.ANIME -> session.qualifiedCompletion
        }
    }

    /** Distinct counted pages across segments of one item (coverage union). */
    fun cumulativeViewedCount(pageSets: Collection<Collection<Int>>): Int =
        pageSets.flatMap { it }.toSet().size

    /**
     * Merges watched content intervals [start, end) seconds so replaying
     * the same segment credits unique coverage only. Returns merged,
     * sorted, non-overlapping intervals.
     */
    fun mergeWatchedIntervals(
        intervals: List<Pair<Double, Double>>,
    ): List<Pair<Double, Double>> {
        val valid = intervals.filter { it.second > it.first && it.first >= 0 }
            .sortedBy { it.first }
        if (valid.isEmpty()) return emptyList()
        val merged = mutableListOf<Pair<Double, Double>>()
        var start = valid[0].first
        var end = valid[0].second
        for (i in 1 until valid.size) {
            val (nextStart, nextEnd) = valid[i]
            if (nextStart <= end) {
                if (nextEnd > end) end = nextEnd
            } else {
                merged += start to end
                start = nextStart
                end = nextEnd
            }
        }
        merged += start to end
        return merged
    }

    /** Unique watched content seconds across (possibly replayed) intervals. */
    fun uniqueWatchedSeconds(intervals: List<Pair<Double, Double>>): Double =
        mergeWatchedIntervals(intervals).sumOf { it.second - it.first }

    fun dayQualified(activeSeconds: Long, qualifiedCompletions: Int): Boolean =
        activeSeconds >= QUALIFY_ACTIVE_SECONDS || qualifiedCompletions > 0

    /** Distinct pages whose dwell reached [PAGE_DWELL_MS]; flip-spam earns nothing. */
    fun countedPages(dwellMsByPage: Map<Int, Long>): Int =
        dwellMsByPage.values.count { it >= PAGE_DWELL_MS }

    /**
     * Active seconds from interaction timestamps (monotonic ms). Gaps longer
     * than [IDLE_GAP_SECONDS] contribute only the cap: idle excess is excluded,
     * so leaving the reader open overnight cannot farm time.
     */
    fun activeSecondsFromInteractions(
        interactionMs: List<Long>,
        endMs: Long? = null,
    ): Long {
        if (interactionMs.isEmpty()) return 0
        val sorted = interactionMs.sorted()
        var totalMs = 0L
        for (i in 1 until sorted.size) {
            val gapMs = sorted[i] - sorted[i - 1]
            if (gapMs > 0) totalMs += min(gapMs, IDLE_GAP_SECONDS * 1000)
        }
        // Virtual end point (snapshot time): credit at most the idle cap
        // after the last real interaction. Heartbeats never append an
        // interaction, so leaving the reader open accrues <=60s total.
        if (endMs != null && endMs > sorted.last()) {
            totalMs += min(endMs - sorted.last(), IDLE_GAP_SECONDS * 1000)
        }
        return totalMs / 1000
    }

    /** Per-chapter active-time cap: pages * 90s + 120s. Unknown pages = no cap beyond idle rule. */
    fun capChapterActiveSeconds(activeSeconds: Long, pagesTotal: Int): Long {
        if (pagesTotal <= 0) return activeSeconds
        return min(activeSeconds, pagesTotal * 90L + 120L)
    }

    /**
     * Content seconds credited for a player position tick. Seeks (jump > 3s or
     * backwards) credit nothing; speed is capped at 2x so fast-forward cannot
     * inflate watched time beyond content actually passed.
     */
    fun watchedDeltaSeconds(previousPosition: Int, position: Int, speed: Float): Double {
        val delta = position - previousPosition
        if (delta <= 0 || delta > 3) return 0.0
        val cappedSpeed = speed.coerceIn(0.25f, 2f).toDouble()
        return min(delta.toDouble(), ceil(cappedSpeed))
    }

    // endregion

    // region XP and levels

    const val XP_CHAPTER = 20
    const val XP_EPISODE = 25
    const val XP_WORK_COMPLETED = 100
    const val XP_STREAK_MILESTONE = 50
    const val XP_TIME_DAILY_CAP = 60
    const val XP_DAILY_SOFT_CAP = 300
    const val REREAD_XP_RATIO = 0.25

    /**
     * XP for one live session. [xpAlreadyToday] and [timeXpAlreadyToday] are
     * today's totals before this session. Backfill/import/bulk-mark never call
     * this (they create no live session), so they grant 0 by construction.
     */
    fun xpForSession(
        kind: VerseActivityKind,
        qualifiedCompletion: Boolean,
        firstCompletion: Boolean,
        workCompleted: Boolean,
        activeSeconds: Long,
        xpAlreadyToday: Int,
        timeXpAlreadyToday: Int,
        streakMilestone: Boolean = false,
        rereadXpAlreadyToday: Boolean = false,
    ): Int {
        var xp = 0
        if (qualifiedCompletion) {
            val base = if (kind == VerseActivityKind.MANGA) XP_CHAPTER else XP_EPISODE
            xp += when {
                firstCompletion -> base

                // Reread XP is once per work item per day.
                rereadXpAlreadyToday -> 0

                else -> floor(base * REREAD_XP_RATIO).toInt()
            }
        }
        if (workCompleted) xp += XP_WORK_COMPLETED
        if (streakMilestone) xp += XP_STREAK_MILESTONE
        val timeXp = min(
            (activeSeconds / 60).toInt(),
            (XP_TIME_DAILY_CAP - timeXpAlreadyToday).coerceAtLeast(0),
        )
        xp += timeXp
        if (xpAlreadyToday >= XP_DAILY_SOFT_CAP) {
            xp = floor(xp * 0.1).toInt()
        } else if (xpAlreadyToday + xp > XP_DAILY_SOFT_CAP) {
            val underCap = XP_DAILY_SOFT_CAP - xpAlreadyToday
            xp = underCap + floor((xp - underCap) * 0.1).toInt()
        }
        return xp.coerceAtLeast(0)
    }

    /** Cumulative XP required to reach [level] (level 1 = 0). */
    fun xpForLevel(level: Int): Int {
        if (level <= 1) return 0
        return (100.0 * (level - 1).toDouble().pow(1.6)).roundToInt()
    }

    fun levelForXp(totalXp: Int): VerseLevelInfo {
        val xp = totalXp.coerceAtLeast(0)
        var level = 1
        while (xpForLevel(level + 1) <= xp) level++
        val floorXp = xpForLevel(level)
        val nextXp = xpForLevel(level + 1)
        val span = (nextXp - floorXp).coerceAtLeast(1)
        return VerseLevelInfo(
            level = level,
            totalXp = xp,
            xpIntoLevel = xp - floorXp,
            xpForNextLevel = nextXp - xp,
            progress = ((xp - floorXp).toFloat() / span).coerceIn(0f, 1f),
            titleKey = levelTitleKey(level),
        )
    }

    fun levelTitleKey(level: Int): String = when {
        level >= 30 -> "verse_stats_level_title_30"
        level >= 20 -> "verse_stats_level_title_20"
        level >= 15 -> "verse_stats_level_title_15"
        level >= 10 -> "verse_stats_level_title_10"
        level >= 5 -> "verse_stats_level_title_5"
        level >= 3 -> "verse_stats_level_title_3"
        else -> "verse_stats_level_title_1"
    }

    // endregion

    // region Streaks

    const val FREEZE_START = 1
    const val FREEZE_MAX = 2
    const val FREEZE_EARN_EVERY = 7
    const val ESTIMATED_SEED_CAP = 30

    /** Hard bound on the streak calendar walk (~10 years of days). */
    const val MAX_STREAK_WALK_DAYS = 3653L

    /** Live qualified days in a seeded run after which the estimated flag clears. */
    const val ESTIMATED_FLAG_CLEAR_LIVE_DAYS = 7

    /**
     * Deterministic streak recompute from the set of qualified dates.
     *
     * Rules: start with [FREEZE_START] freeze; earn +1 each time the live
     * days in the running streak reach a multiple of [FREEZE_EARN_EVERY]
     * (hold max [FREEZE_MAX]); a single missed day auto-consumes a held
     * freeze when a streak is alive after live activity (the covered date
     * is reported so UI can label it); two missed days in a row (or a miss
     * with no freeze) breaks the streak. Today not yet qualified does not
     * break anything. Longest streak is preserved forever. The calendar
     * walk is bounded to [MAX_STREAK_WALK_DAYS] so corrupt/ancient dates
     * cannot make recompute unbounded.
     *
     * [estimatedDates] are backfill days: only the estimated (seed)
     * portion of a run is capped at [ESTIMATED_SEED_CAP]; live days and
     * freeze-covered days extending the run count in full beyond the cap.
     * The estimated flag clears once the run holds
     * [ESTIMATED_FLAG_CLEAR_LIVE_DAYS] live qualified days. Estimated days
     * never earn or consume freezes. Live dates always win.
     */
    fun computeStreak(
        qualifiedDates: Set<LocalDate>,
        today: LocalDate,
        estimatedDates: Set<LocalDate> = emptySet(),
        totalXp: Int = 0,
        maxSeenDate: LocalDate? = null,
    ): VerseStreakState {
        val live = qualifiedDates.filter { !it.isAfter(today) }.toSortedSet()
        val estimatedOnly = estimatedDates.filter { !it.isAfter(today) && it !in live }.toSortedSet()
        val all = (live + estimatedOnly).toSortedSet()
        if (all.isEmpty()) {
            return VerseStreakState(
                freezesHeld = FREEZE_START,
                totalXp = totalXp,
                maxSeenDate = maxSeenDate,
            )
        }

        var current = 0
        var longest = 0
        var longestStart: LocalDate? = null
        var longestEnd: LocalDate? = null
        var estimatedDaysInRun = 0
        var liveDaysInRun = 0
        var freezeDaysInRun = 0
        var freezes = FREEZE_START
        var lastMilestoneRewarded = 0
        val covered = mutableSetOf<LocalDate>()
        var lastLiveQualified: LocalDate? = null
        var lastEstimated: LocalDate? = null

        // Effective run length: seed portion capped, live extension full.
        fun effectiveRun(): Int =
            min(estimatedDaysInRun, ESTIMATED_SEED_CAP) + liveDaysInRun + freezeDaysInRun

        fun recordLongest(day: LocalDate) {
            val effective = effectiveRun()
            if (effective > longest) {
                longest = effective
                longestStart = day.minusDays((effective - 1).toLong())
                longestEnd = day
            }
        }

        fun resetRun() {
            current = 0
            estimatedDaysInRun = 0
            liveDaysInRun = 0
            freezeDaysInRun = 0
            lastMilestoneRewarded = 0
        }

        val walkStart = maxOf(all.first(), today.minusDays(MAX_STREAK_WALK_DAYS - 1))
        var day = walkStart
        // Walk every calendar day from the first qualified date to today.
        while (!day.isAfter(today)) {
            val isToday = day == today
            when {
                day in live -> {
                    if (current == 0) resetRun()
                    current++
                    liveDaysInRun++
                    lastLiveQualified = day
                    // Freezes are earned by live days only: estimated days
                    // never earn one, however long the seeded run is.
                    if (liveDaysInRun % FREEZE_EARN_EVERY == 0 &&
                        liveDaysInRun > lastMilestoneRewarded
                    ) {
                        lastMilestoneRewarded = liveDaysInRun
                        freezes = min(FREEZE_MAX, freezes + 1)
                    }
                    recordLongest(day)
                }

                day in estimatedOnly -> {
                    if (current == 0) resetRun()
                    current++
                    estimatedDaysInRun++
                    lastEstimated = day
                    recordLongest(day)
                }

                isToday -> {
                    // Today is still open; an unqualified today breaks nothing.
                }

                current > 0 && freezes > 0 && day.minusDays(1) in live -> {
                    // Single missed day right after live activity: freeze
                    // covers it. Estimated activity never consumes a freeze.
                    freezes--
                    covered += day
                    current++
                    freezeDaysInRun++
                    recordLongest(day)
                }

                else -> resetRun()
            }
            day = day.plusDays(1)
        }

        // If the last activity is older than yesterday (and no freeze covered
        // the gap), the streak is already broken even though the walk above
        // only resets on the second missed day.
        val lastActivity = all.last()
        val alive = !lastActivity.isBefore(today.minusDays(1)) ||
            covered.any { !it.isBefore(today.minusDays(1)) }
        if (!alive) resetRun()

        val cappedCurrent = if (current > 0) effectiveRun() else 0
        val estimatedSeed = cappedCurrent > 0 && estimatedDaysInRun > 0 &&
            liveDaysInRun < ESTIMATED_FLAG_CLEAR_LIVE_DAYS

        return VerseStreakState(
            current = cappedCurrent,
            longest = maxOf(longest, cappedCurrent),
            longestStart = longestStart,
            longestEnd = longestEnd,
            lastQualifiedDate = lastLiveQualified ?: lastEstimated,
            freezesHeld = freezes,
            freezeCoveredDates = covered,
            totalXp = totalXp,
            maxSeenDate = maxSeenDate,
            estimatedSeed = estimatedSeed,
        )
    }

    /** Consecutive qualified days ending at [date] (live dates only). */
    fun streakLengthEndingAt(qualifiedDates: Set<LocalDate>, date: LocalDate): Int {
        var length = 0
        var cursor = date
        while (cursor in qualifiedDates) {
            length++
            cursor = cursor.minusDays(1)
        }
        return length
    }

    /**
     * Clock guard: returns the date a session may credit, or null when the
     * wall clock moved backwards more than a day past [maxSeenDate] (new
     * qualifications pause; the session still records). Future dates clamp
     * to [today].
     */
    fun creditedDate(sessionDate: LocalDate, today: LocalDate, maxSeenDate: LocalDate?): LocalDate? {
        if (sessionDate.isAfter(today)) return today
        if (maxSeenDate != null && sessionDate.isBefore(maxSeenDate.minusDays(1))) return null
        return sessionDate
    }

    // endregion

    // region Adult masking

    /**
     * Explicit-hentai genre tokens, per [AdultPolicy] (owner
     * policy 2026-12-25). Adult/erotica/smut/18+/r18/nsfw tags
     * alone are allowed works and never mask stats.
     */
    val ADULT_GENRE_TAGS = setOf(
        "hentai",
        "pornographic",
        "porn",
        "xxx",
    )

    fun isAdultGenre(genre: String): Boolean =
        AdultPolicy.hasExplicitTag(listOf(genre))

    fun hasAdultGenre(genres: List<String>): Boolean =
        AdultPolicy.hasExplicitTag(genres)

    /**
     * Explicit hentai recomputed from the snapshot genres only.
     * The stored flag is deliberately ignored: rows recorded
     * under the old fail-closed policy (mature/NSFW-source/unknown
     * flagged adult) must unmask under the owner policy without a
     * data migration.
     */
    fun sessionIsAdult(session: VerseActivitySession): Boolean =
        hasAdultGenre(session.genres)

    /**
     * Top genres as a viewer may see them. Below the ALL tier (or with
     * share includeAdult=false) explicit-hentai genres are dropped
     * and the explicit-work portion of every other genre is removed,
     * then shares renormalize over what remains. Mature genres
     * (ecchi, smut, erotica...) stay.
     */
    fun visibleTopGenres(
        genres: List<VerseTopGenre>,
        includeAdult: Boolean,
    ): List<VerseTopGenre> {
        if (includeAdult) return genres
        val visible = genres.filter { !it.isAdult && !isAdultGenre(it.genre) }
            .map { it.copy(activeSeconds = (it.activeSeconds - it.adultSeconds).coerceAtLeast(0)) }
            .filter { it.activeSeconds > 0 }
            .sortedByDescending { it.activeSeconds }
        val total = visible.sumOf { it.activeSeconds }
        return visible.map {
            it.copy(share = if (total > 0) it.activeSeconds.toDouble() / total else 0.0)
        }
    }

    // endregion

    // region Aggregation

    /**
     * Aggregates live sessions in [start]..[end] inclusive. Backfill touches
     * are not completions and never enter headline counts, active days or
     * eligibility; they surface only as estimated numbers and flag
     * [VersePeriodStats.estimated]. Their time/pages/XP are never invented.
     */
    fun aggregate(
        sessions: List<VerseActivitySession>,
        start: LocalDate,
        end: LocalDate,
        qualifiedDates: Set<LocalDate> = emptySet(),
    ): VersePeriodStats {
        val inRange = sessions.filter { !it.localDate.isBefore(start) && !it.localDate.isAfter(end) }
        val live = inRange.filter { it.origin == VerseSessionOrigin.LIVE }
        val backfill = inRange.filter { it.origin == VerseSessionOrigin.BACKFILL }

        // Backfill touches are not completions: headline counts are live,
        // qualified-coverage completions only. Estimated touches stay
        // visible as their own flagged numbers.
        val chapters = live.count {
            it.kind == VerseActivityKind.MANGA && countsAsCompletion(it)
        }
        val episodes = live.count {
            it.kind == VerseActivityKind.ANIME && countsAsCompletion(it)
        }
        val activeSeconds = live.sumOf { it.activeSeconds }
        val dayActive = live.groupBy { it.localDate }
            .mapValues { (_, daySessions) -> daySessions.sumOf { it.activeSeconds } }
        val dayChapters = live.filter { countsAsCompletion(it) }
            .groupBy { it.localDate }
            .mapValues { (_, daySessions) -> daySessions.size }
        val bestDayEntry = dayActive.maxByOrNull { it.value }

        val workGroups = live.groupBy { it.workKey }
        val topWorks = workGroups.values.map { group ->
            val first = group.first()
            VerseTopWork(
                workKey = first.workKey,
                title = first.title,
                kind = first.kind,
                isAdult = group.any { sessionIsAdult(it) },
                activeSeconds = group.sumOf { it.activeSeconds },
                chapters = group.count {
                    it.kind == VerseActivityKind.MANGA && countsAsCompletion(it)
                },
                episodes = group.count {
                    it.kind == VerseActivityKind.ANIME && countsAsCompletion(it)
                },
            )
        }.sortedByDescending { it.activeSeconds }

        // Genre time is split evenly across a work's genres so multi-genre
        // works do not multiply-count the same minutes. The adult-work
        // portion is tracked separately so below-ALL / share rendering can
        // filter it out (see visibleTopGenres) instead of leaking it.
        val genreSeconds = mutableMapOf<String, Double>()
        val genreAdultSeconds = mutableMapOf<String, Double>()
        for (session in live) {
            val genres = session.genres.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            if (genres.isEmpty() || session.activeSeconds <= 0) continue
            val share = session.activeSeconds.toDouble() / genres.size
            val adult = sessionIsAdult(session)
            for (genre in genres) {
                genreSeconds[genre] = (genreSeconds[genre] ?: 0.0) + share
                if (adult) {
                    genreAdultSeconds[genre] = (genreAdultSeconds[genre] ?: 0.0) + share
                }
            }
        }
        val genreTotal = genreSeconds.values.sum()
        val topGenres = genreSeconds.entries
            .sortedByDescending { it.value }
            .map { (genre, seconds) ->
                VerseTopGenre(
                    genre = genre,
                    activeSeconds = seconds.toLong(),
                    share = if (genreTotal > 0) seconds / genreTotal else 0.0,
                    isAdult = isAdultGenre(genre),
                    adultSeconds = (genreAdultSeconds[genre] ?: 0.0).toLong(),
                )
            }

        val hourSeconds = MutableList(24) { 0L }
        for (session in live) {
            val zone = runCatching {
                java.time.ZoneId.of(session.tzId.ifBlank { "UTC" })
            }.getOrDefault(java.time.ZoneId.of("UTC"))
            val hour = java.time.Instant.ofEpochMilli(session.startedAt)
                .atZone(zone)
                .hour
            hourSeconds[hour] += session.activeSeconds
        }

        val activeDaySet = live.map { it.localDate }.toSet()
        val estimatedDaySet = backfill.map { it.localDate }.toSet() - activeDaySet
        val bingeDays = dayChapters.values.count { it >= 10 }
        val firstSession = live.minByOrNull { it.startedAt }
        // Work completions count once per work and only with qualified
        // coverage; adult flag rides along for masking.
        val completionSessions = live
            .filter { it.workCompleted && countsAsCompletion(it) }
            .distinctBy { it.workKey }

        return VersePeriodStats(
            start = start,
            end = end,
            chapters = chapters,
            episodes = episodes,
            pages = live.sumOf { it.pagesViewed },
            activeSeconds = activeSeconds,
            xp = live.sumOf { it.xpAwarded },
            activeDays = activeDaySet.size,
            estimatedActiveDays = estimatedDaySet.size,
            estimatedChapters = backfill.count { it.kind == VerseActivityKind.MANGA },
            estimatedEpisodes = backfill.count { it.kind == VerseActivityKind.ANIME },
            qualifiedDays = qualifiedDates.count { !it.isBefore(start) && !it.isAfter(end) },
            estimated = backfill.isNotEmpty(),
            bestDay = bestDayEntry?.key,
            bestDayActiveSeconds = bestDayEntry?.value ?: 0,
            bestDayChapters = bestDayEntry?.let { dayChapters[it.key] ?: 0 } ?: 0,
            topWorks = topWorks,
            topGenres = topGenres,
            completions = completionSessions.map { VerseCompletion(it.title, sessionIsAdult(it)) },
            worksCompleted = completionSessions.size,
            mangaSeconds = live.filter { it.kind == VerseActivityKind.MANGA }.sumOf { it.activeSeconds },
            animeSeconds = live.filter { it.kind == VerseActivityKind.ANIME }.sumOf { it.activeSeconds },
            hourSeconds = hourSeconds,
            dayActiveSeconds = dayActive,
            dayChapters = dayChapters,
            firstWorkTitle = firstSession?.title,
            firstWorkIsAdult = firstSession?.let { sessionIsAdult(it) } ?: false,
            bingeDays = bingeDays,
            longestStreakInPeriod = longestRun(
                qualifiedDates.filter {
                    !it.isBefore(start) && !it.isAfter(end)
                }.toSet(),
            ),
        )
    }

    fun longestRun(dates: Set<LocalDate>): Int {
        if (dates.isEmpty()) return 0
        var best = 1
        var run = 1
        var previous: LocalDate? = null
        for (date in dates.sorted()) {
            run = if (previous != null && date == previous.plusDays(1)) run + 1 else 1
            best = maxOf(best, run)
            previous = date
        }
        return best
    }

    /** Percent delta vs previous period; null when previous is 0 (show "new"). */
    fun deltaPercent(previous: Long, current: Long): Int? {
        if (previous <= 0L) return null
        return ((current - previous).toDouble() / previous * 100).roundToInt()
    }

    /** Heatmap intensity bucket 0..4 for a day's active minutes. */
    fun heatmapBucket(activeSeconds: Long): Int = when {
        activeSeconds <= 0 -> 0
        activeSeconds < 5 * 60 -> 1
        activeSeconds < 15 * 60 -> 2
        activeSeconds < 30 * 60 -> 3
        else -> 4
    }

    // endregion

    // region Weekly report scheduling

    /** Start of the week containing [date] for the given first day of week. */
    fun weekStart(date: LocalDate, firstDay: DayOfWeek): LocalDate {
        var cursor = date
        while (cursor.dayOfWeek != firstDay) cursor = cursor.minusDays(1)
        return cursor
    }

    /** Stable ledger key for a week: its start date ISO string. */
    fun weekKey(weekStart: LocalDate): String = weekStart.toString()

    /**
     * Next report instant strictly after [now]: the report fires on
     * [reportDay] at [reportTime] and covers the complete week that ended the
     * day before. Default Monday 09:00 covering Mon-Sun.
     */
    fun nextReportDateTime(now: LocalDateTime, reportDay: DayOfWeek, reportTime: LocalTime): LocalDateTime {
        var candidate = LocalDateTime.of(now.toLocalDate(), reportTime)
        while (candidate.dayOfWeek != reportDay || !candidate.isAfter(now)) {
            candidate = candidate.plusDays(1)
        }
        return candidate
    }

    /** The complete week a report firing on [reportDate] covers. */
    fun reportWeekRange(reportDate: LocalDate, firstDay: DayOfWeek): Pair<LocalDate, LocalDate> {
        val end = reportDate.minusDays(1)
        val start = weekStart(end, firstDay)
        return start to end
    }

    /**
     * Defers [due] out of quiet hours [quietStart]..[quietEnd] (may wrap
     * midnight, e.g. 22:00-08:00). Returns [due] unchanged outside the window.
     */
    fun applyQuietHours(due: LocalDateTime, quietStart: LocalTime, quietEnd: LocalTime): LocalDateTime {
        if (quietStart == quietEnd) return due
        val time = due.toLocalTime()
        val wraps = quietStart.isAfter(quietEnd)
        val inQuiet = if (wraps) {
            !time.isBefore(quietStart) || time.isBefore(quietEnd)
        } else {
            !time.isBefore(quietStart) && time.isBefore(quietEnd)
        }
        if (!inQuiet) return due
        val endToday = LocalDateTime.of(due.toLocalDate(), quietEnd)
        return if (endToday.isAfter(due)) endToday else endToday.plusDays(1)
    }

    enum class WeeklyPushDecision { SEND, SEND_COMEBACK, SKIP }

    /**
     * Zero-activity rule: report always generates; push is skipped when this
     * and last week are both empty, sends one gentle comeback after an active
     * week, then silence.
     */
    fun weeklyPushDecision(
        thisWeekActive: Boolean,
        lastWeekActive: Boolean,
        comebackAlreadySent: Boolean,
    ): WeeklyPushDecision = when {
        thisWeekActive -> WeeklyPushDecision.SEND
        lastWeekActive && !comebackAlreadySent -> WeeklyPushDecision.SEND_COMEBACK
        else -> WeeklyPushDecision.SKIP
    }

    /** A report delivered more than 48h late is generated but not pushed. */
    fun isPushTooLate(due: LocalDateTime, now: LocalDateTime): Boolean =
        now.isAfter(due.plusHours(48))

    /**
     * Week starts whose snapshots are missing, oldest first, looking back
     * at most [maxWeeks] complete weeks from [latestWeekStart] inclusive.
     * The worker generates these (silently for older weeks) so a phone off
     * for a month still gets its report history, bounded at 12.
     */
    fun missedWeekStarts(
        latestWeekStart: LocalDate,
        existingWeekKeys: Set<String>,
        maxWeeks: Int = 12,
    ): List<LocalDate> {
        val missing = mutableListOf<LocalDate>()
        var cursor = latestWeekStart
        repeat(maxWeeks.coerceAtLeast(0)) {
            if (weekKey(cursor) !in existingWeekKeys) missing += cursor
            cursor = cursor.minusDays(7)
        }
        return missing.sorted()
    }

    /** Imported session dates must sit in [today-10y, today] (future clamps). */
    fun importDateInRange(date: LocalDate, today: LocalDate): Boolean =
        !date.isBefore(today.minusYears(10))

    /**
     * A weekly report row/payload pair is only importable when the key is
     * the week start, the range is exactly 7 days, and the week is not in
     * the future.
     */
    fun isValidWeeklyReportRange(
        weekKey: String,
        weekStart: LocalDate,
        weekEnd: LocalDate,
        today: LocalDate,
    ): Boolean =
        weekKey == weekKey(weekStart) &&
            weekEnd == weekStart.plusDays(6) &&
            !weekStart.isAfter(today)

    // endregion

    // region Wrapped

    fun wrappedMonthEligible(stats: VersePeriodStats): Boolean =
        stats.activeDays >= 5 || (stats.chapters + stats.episodes) >= 10

    fun wrappedYearEligible(stats: VersePeriodStats): Boolean = stats.activeDays >= 20

    /**
     * Persona rules, ordered, first match wins, catch-all last.
     * [periodDays] is the length of the period (7/30/365) for the
     * steady-flame coverage rule.
     */
    fun persona(stats: VersePeriodStats, periodDays: Int): VersePersona {
        val total = stats.activeSeconds
        if (total > 0) {
            val nightSeconds = (23..23).sumOf { stats.hourSeconds[it] } +
                (0..4).sumOf { stats.hourSeconds[it] }
            if (nightSeconds.toDouble() / total >= 0.5) return VersePersona.NIGHT_OWL
        }
        if (stats.bingeDays >= 3) return VersePersona.BINGE_READER
        if (stats.worksCompleted >= 3) return VersePersona.COMPLETIONIST
        if (stats.topGenres.count { it.share >= 0.05 } >= 6) return VersePersona.GENRE_EXPLORER
        if (periodDays > 0 && stats.longestStreakInPeriod.toDouble() / periodDays >= 0.8) {
            return VersePersona.STEADY_FLAME
        }
        if (total > 0) {
            val mangaShare = stats.mangaSeconds.toDouble() / total
            if (mangaShare in 0.4..0.6 && stats.animeSeconds > 0) return VersePersona.BALANCED
        }
        return VersePersona.VERSE_READER
    }

    // endregion
}
