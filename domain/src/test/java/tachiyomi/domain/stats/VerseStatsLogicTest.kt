package tachiyomi.domain.stats

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class VerseStatsLogicTest {

    private val today: LocalDate = LocalDate.of(2026, 12, 25) // Friday

    private fun daysAgo(vararg offsets: Int): Set<LocalDate> =
        offsets.map { today.minusDays(it.toLong()) }.toSet()

    // region qualification / anti-gaming

    @Test
    fun `chapter qualification needs coverage and time`() {
        VerseStatsLogic.chapterQualified(80, 100, 60) shouldBe true
        VerseStatsLogic.chapterQualified(79, 100, 600) shouldBe false
        VerseStatsLogic.chapterQualified(100, 100, 59) shouldBe false
        VerseStatsLogic.chapterQualified(0, 0, 600) shouldBe false
    }

    @Test
    fun `episode qualification needs watched coverage not position`() {
        // Seek-to-end: 99% progress, 10s watched of 24min -> never qualifies.
        VerseStatsLogic.episodeQualified(0.99, 10, 1440, seenTransition = true) shouldBe false
        VerseStatsLogic.episodeQualified(1.0, 0, 1440, seenTransition = true) shouldBe false
        // Half the duration actually watched qualifies.
        VerseStatsLogic.episodeQualified(0.55, 720, 1440) shouldBe true
        VerseStatsLogic.episodeQualified(0.95, 1300, 1440) shouldBe true
        // End path: 5+ minutes + 90% progress + >=35% unique coverage.
        VerseStatsLogic.episodeQualified(0.92, 504, 1440) shouldBe true
        VerseStatsLogic.episodeQualified(0.92, 503, 1440) shouldBe false
        // Seek residual: 5 minutes watched then jump to the end of a
        // 24-minute episode is only ~21% coverage and never qualifies.
        VerseStatsLogic.episodeQualified(0.99, 300, 1440, seenTransition = true) shouldBe false
        // Watched minutes without reaching the end do not qualify alone.
        VerseStatsLogic.episodeQualified(0.5, 400, 1440) shouldBe false
        // Unknown duration: 10+ watched minutes plus a seen transition.
        VerseStatsLogic.episodeQualified(0.95, 600, 0, seenTransition = true) shouldBe true
        VerseStatsLogic.episodeQualified(0.95, 599, 0, seenTransition = true) shouldBe false
        VerseStatsLogic.episodeQualified(0.95, 900, 0, seenTransition = false) shouldBe false
    }

    @Test
    fun `completion counts need qualified coverage and live origin`() {
        val monday = LocalDate.of(2026, 12, 21)
        // Reader: distinct pages >= 80% counts even without qualified
        // flag, but only with the 60s active bar.
        VerseStatsLogic.countsAsCompletion(
            session(monday, pages = 80).copy(pagesTotal = 100, qualifiedCompletion = false),
        ) shouldBe true
        VerseStatsLogic.countsAsCompletion(
            session(monday, pages = 80, active = 59)
                .copy(pagesTotal = 100, qualifiedCompletion = false),
        ) shouldBe false
        VerseStatsLogic.countsAsCompletion(
            session(monday, pages = 50).copy(pagesTotal = 100, qualifiedCompletion = false),
        ) shouldBe false
        // Clock-guarded sessions never count, however complete.
        VerseStatsLogic.countsAsCompletion(
            session(monday).copy(clockGuarded = true),
        ) shouldBe false
        // Player: completed flag without qualified coverage never counts.
        VerseStatsLogic.countsAsCompletion(
            session(monday, kind = VerseActivityKind.ANIME).copy(qualifiedCompletion = false),
        ) shouldBe false
        VerseStatsLogic.countsAsCompletion(
            session(monday, kind = VerseActivityKind.ANIME),
        ) shouldBe true
        // Backfill touches are not completions.
        VerseStatsLogic.countsAsCompletion(
            session(monday, origin = VerseSessionOrigin.BACKFILL),
        ) shouldBe false
        VerseSessionOrigin.fromStorage("mystery") shouldBe VerseSessionOrigin.BACKFILL
        VerseSessionOrigin.fromStorage("live") shouldBe VerseSessionOrigin.LIVE
    }

    @Test
    fun `day qualification by active time or qualified completion`() {
        VerseStatsLogic.dayQualified(300, 0) shouldBe true
        VerseStatsLogic.dayQualified(299, 0) shouldBe false
        VerseStatsLogic.dayQualified(0, 1) shouldBe true
    }

    @Test
    fun `page flip spam earns no counted pages`() {
        val dwell = (0 until 100).associateWith { 100L }
        VerseStatsLogic.countedPages(dwell) shouldBe 0
        VerseStatsLogic.countedPages(mapOf(0 to 800L, 1 to 799L, 2 to 5000L)) shouldBe 2
    }

    @Test
    fun `idle gaps are capped so overnight reader cannot farm time`() {
        // Two interactions 8 hours apart credit only the 60 second cap.
        VerseStatsLogic.activeSecondsFromInteractions(listOf(0L, 8 * 3600_000L)) shouldBe 60L
        VerseStatsLogic.activeSecondsFromInteractions(listOf(0L, 60_000L, 120_000L)) shouldBe 120L
        VerseStatsLogic.activeSecondsFromInteractions(emptyList()) shouldBe 0L
        VerseStatsLogic.activeSecondsFromInteractions(listOf(5L)) shouldBe 0L
        // Heartbeat snapshot end point: at most 60s after the last real
        // interaction, however long the reader sat open.
        VerseStatsLogic.activeSecondsFromInteractions(
            listOf(0L, 30_000L),
            endMs = 8 * 3600_000L,
        ) shouldBe 90L
        VerseStatsLogic.activeSecondsFromInteractions(
            listOf(0L),
            endMs = 8 * 3600_000L,
        ) shouldBe 60L
    }

    @Test
    fun `watched intervals merge replay into unique coverage`() {
        // Watching 0-300, seeking back and replaying 0-300, then 300-360
        // is 360 unique seconds, not 660.
        VerseStatsLogic.uniqueWatchedSeconds(
            listOf(0.0 to 300.0, 0.0 to 300.0, 300.0 to 360.0),
        ) shouldBe 360.0
        VerseStatsLogic.uniqueWatchedSeconds(
            listOf(100.0 to 200.0, 150.0 to 400.0, 500.0 to 510.0),
        ) shouldBe 310.0
        VerseStatsLogic.uniqueWatchedSeconds(emptyList()) shouldBe 0.0
        VerseStatsLogic.uniqueWatchedSeconds(listOf(10.0 to 5.0)) shouldBe 0.0
    }

    @Test
    fun `reader coverage unions distinct pages across segments`() {
        VerseStatsLogic.cumulativeViewedCount(
            listOf((0..39).toList(), (30..79).toList()),
        ) shouldBe 80
        VerseStatsLogic.cumulativeViewedCount(emptyList()) shouldBe 0
    }

    @Test
    fun `chapter active cap by pages`() {
        VerseStatsLogic.capChapterActiveSeconds(100_000, 10) shouldBe 1020L
        VerseStatsLogic.capChapterActiveSeconds(500, 10) shouldBe 500L
        VerseStatsLogic.capChapterActiveSeconds(500, 0) shouldBe 500L
    }

    @Test
    fun `watched delta excludes seeks and caps speed at 2x`() {
        VerseStatsLogic.watchedDeltaSeconds(10, 11, 1f) shouldBe 1.0
        VerseStatsLogic.watchedDeltaSeconds(10, 12, 2f) shouldBe 2.0
        VerseStatsLogic.watchedDeltaSeconds(10, 13, 4f) shouldBe 2.0
        VerseStatsLogic.watchedDeltaSeconds(10, 600, 1f) shouldBe 0.0
        VerseStatsLogic.watchedDeltaSeconds(600, 10, 1f) shouldBe 0.0
        VerseStatsLogic.watchedDeltaSeconds(10, 10, 1f) shouldBe 0.0
    }

    // endregion

    // region XP / levels

    @Test
    fun `xp base reread work and milestone`() {
        VerseStatsLogic.xpForSession(
            VerseActivityKind.MANGA,
            true,
            true,
            false,
            0,
            0,
            0,
        ) shouldBe 20
        VerseStatsLogic.xpForSession(
            VerseActivityKind.ANIME,
            true,
            true,
            false,
            0,
            0,
            0,
        ) shouldBe 25
        // Reread: 25 percent.
        VerseStatsLogic.xpForSession(
            VerseActivityKind.MANGA,
            true,
            false,
            false,
            0,
            0,
            0,
        ) shouldBe 5
        VerseStatsLogic.xpForSession(
            VerseActivityKind.MANGA,
            true,
            true,
            true,
            0,
            0,
            0,
        ) shouldBe 120
        VerseStatsLogic.xpForSession(
            VerseActivityKind.MANGA,
            false,
            false,
            false,
            0,
            0,
            0,
            streakMilestone = true,
        ) shouldBe 50
        // Reread XP once per item per day: second reread earns no base.
        VerseStatsLogic.xpForSession(
            VerseActivityKind.MANGA,
            true,
            false,
            false,
            0,
            0,
            0,
            rereadXpAlreadyToday = true,
        ) shouldBe 0
        // Unqualified completion earns no base XP.
        VerseStatsLogic.xpForSession(
            VerseActivityKind.MANGA,
            false,
            true,
            false,
            0,
            0,
            0,
        ) shouldBe 0
    }

    @Test
    fun `time xp capped at 60 per day`() {
        VerseStatsLogic.xpForSession(
            VerseActivityKind.MANGA,
            false,
            false,
            false,
            3600,
            0,
            0,
        ) shouldBe 60
        VerseStatsLogic.xpForSession(
            VerseActivityKind.MANGA,
            false,
            false,
            false,
            3600,
            0,
            55,
        ) shouldBe 5
        VerseStatsLogic.xpForSession(
            VerseActivityKind.MANGA,
            false,
            false,
            false,
            3600,
            0,
            60,
        ) shouldBe 0
    }

    @Test
    fun `daily soft cap pays 10 percent beyond 300`() {
        VerseStatsLogic.xpForSession(
            VerseActivityKind.MANGA,
            true,
            true,
            false,
            0,
            300,
            0,
        ) shouldBe 2
        // 290 already: 10 under cap + 10 percent of remaining 10 = 11.
        VerseStatsLogic.xpForSession(
            VerseActivityKind.MANGA,
            true,
            true,
            false,
            0,
            290,
            0,
        ) shouldBe 11
    }

    @Test
    fun `level curve matches spec anchors`() {
        VerseStatsLogic.xpForLevel(1) shouldBe 0
        VerseStatsLogic.xpForLevel(2) shouldBe 100
        VerseStatsLogic.levelForXp(0).level shouldBe 1
        VerseStatsLogic.levelForXp(99).level shouldBe 1
        VerseStatsLogic.levelForXp(100).level shouldBe 2
        VerseStatsLogic.levelForXp(919).level shouldBe 5
        VerseStatsLogic.levelForXp(3363).level shouldBe 10
        VerseStatsLogic.levelForXp(11117).level shouldBe 20
        val info = VerseStatsLogic.levelForXp(150)
        info.level shouldBe 2
        info.xpIntoLevel shouldBe 50
        (info.progress in 0f..1f) shouldBe true
        VerseStatsLogic.levelTitleKey(1) shouldBe "verse_stats_level_title_1"
        VerseStatsLogic.levelTitleKey(30) shouldBe "verse_stats_level_title_30"
        VerseStatsLogic.levelTitleKey(99) shouldBe "verse_stats_level_title_30"
    }

    // endregion

    // region streaks

    @Test
    fun `streak counts consecutive days including today`() {
        val state = VerseStatsLogic.computeStreak(daysAgo(2, 1, 0), today)
        state.current shouldBe 3
        state.longest shouldBe 3
        state.lastQualifiedDate shouldBe today
    }

    @Test
    fun `unqualified today does not break streak`() {
        val state = VerseStatsLogic.computeStreak(daysAgo(2, 1), today)
        state.current shouldBe 2
    }

    @Test
    fun `single missed day auto consumes freeze and labels it`() {
        // Active 3 and 2 days ago, missed yesterday, active today.
        val state = VerseStatsLogic.computeStreak(daysAgo(3, 2, 0), today)
        state.current shouldBe 4
        state.freezeCoveredDates shouldBe setOf(today.minusDays(1))
        state.freezesHeld shouldBe 0
    }

    @Test
    fun `two missed days break streak even with freeze`() {
        val state = VerseStatsLogic.computeStreak(daysAgo(5, 4, 0), today)
        state.current shouldBe 1
        state.longest shouldBe 3 // 2 active + 1 freeze-covered
    }

    @Test
    fun `missed day with no freeze breaks streak`() {
        // Burn the starting freeze on the first gap, second gap breaks.
        val state = VerseStatsLogic.computeStreak(daysAgo(6, 4, 2, 0), today)
        // 6 ago, freeze covers 5 ago, 4 ago, miss 3 ago (no freeze) break,
        // 2 ago restart, miss 1 ago (no freeze earned yet) break, today = 1.
        state.current shouldBe 1
    }

    @Test
    fun `freeze earned every 7 days capped at 2`() {
        val week = (0..6).map { today.minusDays(it.toLong()) }.toSet()
        val state = VerseStatsLogic.computeStreak(week, today)
        state.current shouldBe 7
        state.freezesHeld shouldBe 2 // start 1 + earned 1
        val month = (0..27).map { today.minusDays(it.toLong()) }.toSet()
        VerseStatsLogic.computeStreak(month, today).freezesHeld shouldBe 2
    }

    @Test
    fun `longest preserved after break`() {
        val oldRun = (20..26).map { today.minusDays(it.toLong()) }.toSet()
        val state = VerseStatsLogic.computeStreak(oldRun + today, today)
        state.current shouldBe 1
        // 7 active days + the freeze-covered missed day after the
        // run (same counting as the stale/two-missed tests): the
        // preserved longest is 8, ending on the covered day.
        state.longest shouldBe 8
        state.longestEnd shouldBe today.minusDays(19)
    }

    @Test
    fun `stale streak is zero`() {
        val state = VerseStatsLogic.computeStreak(daysAgo(10, 9, 8), today)
        state.current shouldBe 0
        state.longest shouldBe 4 // includes freeze-covered day after run
    }

    @Test
    fun `estimated seed capped at 30 and flagged even mixed with live`() {
        val estimated = (0..59).map { today.minusDays(it.toLong()) }.toSet()
        val state = VerseStatsLogic.computeStreak(emptySet(), today, estimatedDates = estimated)
        state.current shouldBe 30
        state.longest shouldBe 30
        state.estimatedSeed shouldBe true
        // Cap applies to the seed portion only: 2 live days extending a
        // 60-day estimated run count beyond 30, flag stays under 7 live.
        val live = VerseStatsLogic.computeStreak(daysAgo(1, 0), today, estimatedDates = estimated)
        live.current shouldBe 32
        live.longest shouldBe 32
        live.estimatedSeed shouldBe true
        // After 7 live qualified days in the run the flag clears and the
        // live extension counts in full.
        val cleared = VerseStatsLogic.computeStreak(
            daysAgo(6, 5, 4, 3, 2, 1, 0),
            today,
            estimatedDates = (7..66).map { today.minusDays(it.toLong()) }.toSet(),
        )
        cleared.current shouldBe 37
        cleared.estimatedSeed shouldBe false
        // A purely live run after a break is uncapped and unflagged.
        val fresh = VerseStatsLogic.computeStreak(
            daysAgo(1, 0),
            today,
            estimatedDates = (10..40).map { today.minusDays(it.toLong()) }.toSet(),
        )
        fresh.current shouldBe 2
        fresh.estimatedSeed shouldBe false
    }

    @Test
    fun `estimated days never earn or consume freezes`() {
        // 14 estimated days earn no freeze beyond the starting one.
        val estimated = (0..13).map { today.minusDays(it.toLong()) }.toSet()
        VerseStatsLogic.computeStreak(emptySet(), today, estimatedDates = estimated)
            .freezesHeld shouldBe 1
        // Gap after estimated activity breaks instead of consuming a freeze.
        val gapped = VerseStatsLogic.computeStreak(
            daysAgo(0),
            today,
            estimatedDates = daysAgo(3, 2),
        )
        gapped.current shouldBe 1
        gapped.freezeCoveredDates shouldBe emptySet()
        gapped.freezesHeld shouldBe 1
        // Gap after live activity still consumes.
        val liveGap = VerseStatsLogic.computeStreak(daysAgo(2, 0), today)
        liveGap.freezeCoveredDates shouldBe setOf(today.minusDays(1))
        liveGap.freezesHeld shouldBe 0
    }

    @Test
    fun `empty streak starts with one freeze`() {
        val state = VerseStatsLogic.computeStreak(emptySet(), today)
        state.current shouldBe 0
        state.freezesHeld shouldBe 1
    }

    @Test
    fun `clock guard pauses backward jumps and clamps future`() {
        VerseStatsLogic.creditedDate(today, today, today) shouldBe today
        VerseStatsLogic.creditedDate(today.plusDays(3), today, today) shouldBe today
        VerseStatsLogic.creditedDate(today.minusDays(5), today, today) shouldBe null
        VerseStatsLogic.creditedDate(today.minusDays(1), today, today) shouldBe today.minusDays(1)
        VerseStatsLogic.creditedDate(today.minusDays(5), today, null) shouldBe today.minusDays(5)
    }

    // endregion

    // region aggregation

    private fun session(
        date: LocalDate,
        kind: VerseActivityKind = VerseActivityKind.MANGA,
        title: String = "Solo",
        genres: List<String> = listOf("Action"),
        active: Long = 600,
        completed: Boolean = true,
        pages: Int = 50,
        xp: Int = 30,
        adult: Boolean = false,
        origin: VerseSessionOrigin = VerseSessionOrigin.LIVE,
        workCompleted: Boolean = false,
        startedAt: Long = date.atTime(21, 0).atZone(java.time.ZoneId.of("UTC"))
            .toInstant().toEpochMilli(),
    ) = VerseActivitySession(
        kind = kind,
        entryId = 1,
        itemId = 1,
        workKey = "manga:1/1",
        title = title,
        genres = genres,
        isAdult = adult,
        startedAt = startedAt,
        endedAt = startedAt + active * 1000,
        localDate = date,
        tzId = "UTC",
        activeSeconds = active,
        pagesViewed = pages,
        pagesTotal = pages,
        completed = completed,
        qualifiedCompletion = completed,
        xpAwarded = xp,
        origin = origin,
        workCompleted = workCompleted,
    )

    @Test
    fun `aggregate counts live only for time pages xp and flags backfill`() {
        val monday = LocalDate.of(2026, 12, 21)
        val sessions = listOf(
            session(monday),
            session(monday.plusDays(1), kind = VerseActivityKind.ANIME, title = "Frieren"),
            session(
                monday.plusDays(2),
                active = 9999,
                pages = 999,
                xp = 999,
                origin = VerseSessionOrigin.BACKFILL,
            ),
        )
        val stats = VerseStatsLogic.aggregate(sessions, monday, monday.plusDays(6))
        // Backfill touch is not a completion and not a headline active day.
        stats.chapters shouldBe 1
        stats.episodes shouldBe 1
        stats.estimatedChapters shouldBe 1
        stats.estimatedEpisodes shouldBe 0
        stats.activeSeconds shouldBe 1200L
        stats.pages shouldBe 100
        stats.xp shouldBe 60
        stats.estimated shouldBe true
        stats.activeDays shouldBe 2
        stats.estimatedActiveDays shouldBe 1
        stats.bestDay shouldBe monday
        // Wrapped eligibility ignores estimated days/touches.
        VerseStatsLogic.wrappedMonthEligible(stats) shouldBe false
    }

    @Test
    fun `completions and first work carry explicit flag once per work`() {
        val monday = LocalDate.of(2026, 12, 21)
        val stats = VerseStatsLogic.aggregate(
            listOf(
                session(monday, title = "Adult Work", genres = listOf("Hentai"), adult = true, workCompleted = true),
                session(
                    monday.plusDays(1),
                    title = "Adult Work",
                    genres = listOf("Hentai"),
                    adult = true,
                    workCompleted = true,
                ),
                session(monday.plusDays(2), title = "Safe", workCompleted = true)
                    .copy(workKey = "manga:2/2"),
            ),
            monday,
            monday.plusDays(6),
        )
        stats.worksCompleted shouldBe 2
        stats.completions shouldBe listOf(
            VerseCompletion("Adult Work", true),
            VerseCompletion("Safe", false),
        )
        stats.firstWorkTitle shouldBe "Adult Work"
        stats.firstWorkIsAdult shouldBe true
    }

    @Test
    fun `genre time split evenly across genres`() {
        val monday = LocalDate.of(2026, 12, 21)
        val stats = VerseStatsLogic.aggregate(
            listOf(session(monday, genres = listOf("Action", "Fantasy"), active = 1000)),
            monday,
            monday.plusDays(6),
        )
        stats.topGenres.size shouldBe 2
        stats.topGenres.all { it.activeSeconds == 500L } shouldBe true
        stats.topGenres.all { it.share == 0.5 } shouldBe true
    }

    @Test
    fun `explicit genres filtered below all and mature genres stay`() {
        val monday = LocalDate.of(2026, 12, 21)
        val stats = VerseStatsLogic.aggregate(
            listOf(
                session(monday, genres = listOf("Action"), active = 600),
                session(
                    monday.plusDays(1),
                    title = "Adult Work",
                    genres = listOf("Action", "Hentai"),
                    active = 600,
                    adult = true,
                ).copy(workKey = "manga:2/2"),
                // Explicit hentai tag alone marks the work adult;
                // smut/erotica/adult tags alone would not.
                session(
                    monday.plusDays(2),
                    title = "Tagged",
                    genres = listOf("XXX"),
                    active = 300,
                ).copy(workKey = "manga:3/3"),
                // Mature strong tag alone is not explicit.
                session(
                    monday.plusDays(3),
                    title = "Mature",
                    genres = listOf("Smut"),
                    active = 300,
                ).copy(workKey = "manga:4/4"),
            ),
            monday,
            monday.plusDays(6),
        )
        stats.topWorks.first { it.title == "Tagged" }.isAdult shouldBe true
        stats.topWorks.first { it.title == "Mature" }.isAdult shouldBe false
        val action = stats.topGenres.first { it.genre == "Action" }
        action.activeSeconds shouldBe 900L
        action.adultSeconds shouldBe 300L
        stats.topGenres.first { it.genre == "Hentai" }.isAdult shouldBe true
        stats.topGenres.first { it.genre == "XXX" }.isAdult shouldBe true
        stats.topGenres.first { it.genre == "Smut" }.isAdult shouldBe false
        // Below ALL: explicit tags gone, explicit portion of
        // Action removed, mature Smut stays; shares renormalize.
        val visible = VerseStatsLogic.visibleTopGenres(stats.topGenres, includeAdult = false)
        visible.map { it.genre } shouldBe listOf("Action", "Smut")
        visible.first().activeSeconds shouldBe 600L
        visible.first().share shouldBe (600.0 / 900.0)
        visible.last().activeSeconds shouldBe 300L
        visible.last().share shouldBe (300.0 / 900.0)
        // ALL tier / includeAdult sees everything.
        VerseStatsLogic.visibleTopGenres(stats.topGenres, includeAdult = true)
            .size shouldBe 4
    }

    @Test
    fun `delta percent null on zero previous`() {
        VerseStatsLogic.deltaPercent(0, 10) shouldBe null
        VerseStatsLogic.deltaPercent(100, 124) shouldBe 24
        VerseStatsLogic.deltaPercent(100, 90) shouldBe -10
    }

    @Test
    fun `heatmap buckets`() {
        VerseStatsLogic.heatmapBucket(0) shouldBe 0
        VerseStatsLogic.heatmapBucket(60) shouldBe 1
        VerseStatsLogic.heatmapBucket(600) shouldBe 2
        VerseStatsLogic.heatmapBucket(1200) shouldBe 3
        VerseStatsLogic.heatmapBucket(3600) shouldBe 4
    }

    // endregion

    // region weekly scheduling

    @Test
    fun `week start and report range monday default`() {
        // 2026-12-25 is a Friday; Monday week starts 2026-12-21.
        VerseStatsLogic.weekStart(today, DayOfWeek.MONDAY) shouldBe LocalDate.of(2026, 12, 21)
        VerseStatsLogic.weekStart(today, DayOfWeek.FRIDAY) shouldBe today
        val (start, end) = VerseStatsLogic.reportWeekRange(
            LocalDate.of(2026, 12, 28), // Monday
            DayOfWeek.MONDAY,
        )
        start shouldBe LocalDate.of(2026, 12, 21)
        end shouldBe LocalDate.of(2026, 12, 27)
        // Week starts on the report day: Thu report covers Thu-Wed,
        // Fri report covers Fri-Thu; always exactly 7 days.
        val (thuStart, thuEnd) = VerseStatsLogic.reportWeekRange(
            LocalDate.of(2026, 12, 24), // Thursday
            DayOfWeek.THURSDAY,
        )
        thuStart shouldBe LocalDate.of(2026, 12, 17)
        thuEnd shouldBe LocalDate.of(2026, 12, 23)
        val (friStart, friEnd) = VerseStatsLogic.reportWeekRange(
            LocalDate.of(2026, 12, 25), // Friday
            DayOfWeek.FRIDAY,
        )
        friStart shouldBe LocalDate.of(2026, 12, 18)
        friEnd shouldBe LocalDate.of(2026, 12, 24)
    }

    @Test
    fun `next report strictly after now`() {
        val fridayEvening = LocalDateTime.of(2026, 12, 25, 20, 0)
        VerseStatsLogic.nextReportDateTime(fridayEvening, DayOfWeek.MONDAY, LocalTime.of(9, 0)) shouldBe
            LocalDateTime.of(2026, 12, 28, 9, 0)
        // Same day before report time fires today.
        val mondayMorning = LocalDateTime.of(2026, 12, 28, 8, 0)
        VerseStatsLogic.nextReportDateTime(mondayMorning, DayOfWeek.MONDAY, LocalTime.of(9, 0)) shouldBe
            LocalDateTime.of(2026, 12, 28, 9, 0)
        // Exactly at report time rolls to next week (strictly after).
        val mondayNine = LocalDateTime.of(2026, 12, 28, 9, 0)
        VerseStatsLogic.nextReportDateTime(mondayNine, DayOfWeek.MONDAY, LocalTime.of(9, 0)) shouldBe
            LocalDateTime.of(2027, 1, 4, 9, 0)
    }

    @Test
    fun `quiet hours defer wrapping and non wrapping`() {
        val night = LocalDateTime.of(2026, 12, 28, 23, 30)
        VerseStatsLogic.applyQuietHours(night, LocalTime.of(22, 0), LocalTime.of(8, 0)) shouldBe
            LocalDateTime.of(2026, 12, 29, 8, 0)
        val early = LocalDateTime.of(2026, 12, 28, 6, 0)
        VerseStatsLogic.applyQuietHours(early, LocalTime.of(22, 0), LocalTime.of(8, 0)) shouldBe
            LocalDateTime.of(2026, 12, 28, 8, 0)
        val morning = LocalDateTime.of(2026, 12, 28, 9, 0)
        VerseStatsLogic.applyQuietHours(morning, LocalTime.of(22, 0), LocalTime.of(8, 0)) shouldBe morning
        VerseStatsLogic.applyQuietHours(morning, LocalTime.of(9, 0), LocalTime.of(9, 0)) shouldBe morning
    }

    @Test
    fun `weekly push zero week comeback once then silence`() {
        VerseStatsLogic.weeklyPushDecision(true, false, false) shouldBe
            VerseStatsLogic.WeeklyPushDecision.SEND
        VerseStatsLogic.weeklyPushDecision(false, true, false) shouldBe
            VerseStatsLogic.WeeklyPushDecision.SEND_COMEBACK
        VerseStatsLogic.weeklyPushDecision(false, true, true) shouldBe
            VerseStatsLogic.WeeklyPushDecision.SKIP
        VerseStatsLogic.weeklyPushDecision(false, false, false) shouldBe
            VerseStatsLogic.WeeklyPushDecision.SKIP
    }

    @Test
    fun `push too late after 48h`() {
        val due = LocalDateTime.of(2026, 12, 28, 9, 0)
        VerseStatsLogic.isPushTooLate(due, due.plusHours(47)) shouldBe false
        VerseStatsLogic.isPushTooLate(due, due.plusHours(49)) shouldBe true
    }

    @Test
    fun `missed week starts bounded at 12 oldest first`() {
        val latest = LocalDate.of(2026, 12, 21)
        VerseStatsLogic.missedWeekStarts(latest, emptySet()).size shouldBe 12
        VerseStatsLogic.missedWeekStarts(latest, emptySet()).first() shouldBe
            latest.minusDays(77)
        VerseStatsLogic.missedWeekStarts(
            latest,
            setOf(latest.toString(), latest.minusDays(14).toString()),
        ) shouldBe listOf(
            latest.minusDays(77),
            latest.minusDays(70),
            latest.minusDays(63),
            latest.minusDays(56),
            latest.minusDays(49),
            latest.minusDays(42),
            latest.minusDays(35),
            latest.minusDays(28),
            latest.minusDays(21),
            latest.minusDays(7),
        )
    }

    @Test
    fun `backup date and weekly range validation bounds`() {
        VerseStatsLogic.importDateInRange(today.minusYears(10), today) shouldBe true
        VerseStatsLogic.importDateInRange(today.minusYears(10).minusDays(1), today) shouldBe false
        val start = LocalDate.of(2026, 12, 14)
        VerseStatsLogic.isValidWeeklyReportRange(
            start.toString(),
            start,
            start.plusDays(6),
            today,
        ) shouldBe true
        // Wrong key, wrong length, future week all reject.
        VerseStatsLogic.isValidWeeklyReportRange(
            "2026-12-13",
            start,
            start.plusDays(6),
            today,
        ) shouldBe false
        VerseStatsLogic.isValidWeeklyReportRange(
            start.toString(),
            start,
            start.plusDays(5),
            today,
        ) shouldBe false
        val future = today.plusDays(7)
        VerseStatsLogic.isValidWeeklyReportRange(
            future.toString(),
            future,
            future.plusDays(6),
            today,
        ) shouldBe false
    }

    @Test
    fun `streak walk bounded against ancient dates`() {
        val state = VerseStatsLogic.computeStreak(
            setOf(LocalDate.of(1900, 1, 1), today),
            today,
        )
        state.current shouldBe 1
    }

    // endregion

    // region wrapped

    private fun period(
        activeDays: Int = 0,
        chapters: Int = 0,
        episodes: Int = 0,
        activeSeconds: Long = 0,
        mangaSeconds: Long = 0,
        animeSeconds: Long = 0,
        bingeDays: Int = 0,
        worksCompleted: Int = 0,
        genres: List<VerseTopGenre> = emptyList(),
        hourSeconds: List<Long> = List(24) { 0L },
        longestStreak: Int = 0,
    ) = VersePeriodStats(
        start = LocalDate.of(2026, 12, 1),
        end = LocalDate.of(2026, 12, 31),
        chapters = chapters,
        episodes = episodes,
        activeSeconds = activeSeconds,
        activeDays = activeDays,
        mangaSeconds = mangaSeconds,
        animeSeconds = animeSeconds,
        bingeDays = bingeDays,
        worksCompleted = worksCompleted,
        topGenres = genres,
        hourSeconds = hourSeconds,
        longestStreakInPeriod = longestStreak,
    )

    @Test
    fun `wrapped eligibility thresholds`() {
        VerseStatsLogic.wrappedMonthEligible(period(activeDays = 5)) shouldBe true
        VerseStatsLogic.wrappedMonthEligible(period(activeDays = 4, chapters = 9)) shouldBe false
        VerseStatsLogic.wrappedMonthEligible(period(chapters = 6, episodes = 4)) shouldBe true
        VerseStatsLogic.wrappedYearEligible(period(activeDays = 20)) shouldBe true
        VerseStatsLogic.wrappedYearEligible(period(activeDays = 19)) shouldBe false
    }

    @Test
    fun `persona order night owl first then binge completionist explorer steady balanced`() {
        val nightHours = MutableList(24) { 0L }.also {
            it[23] = 600
            it[1] = 600
        }
        VerseStatsLogic.persona(
            period(activeSeconds = 1200, hourSeconds = nightHours, bingeDays = 5),
            30,
        ) shouldBe VersePersona.NIGHT_OWL
        VerseStatsLogic.persona(period(bingeDays = 3, worksCompleted = 5), 30) shouldBe
            VersePersona.BINGE_READER
        VerseStatsLogic.persona(period(worksCompleted = 3), 30) shouldBe
            VersePersona.COMPLETIONIST
        val genres = (1..6).map { VerseTopGenre("G$it", 100, 0.1) }
        VerseStatsLogic.persona(period(genres = genres), 30) shouldBe
            VersePersona.GENRE_EXPLORER
        VerseStatsLogic.persona(period(longestStreak = 24), 30) shouldBe
            VersePersona.STEADY_FLAME
        VerseStatsLogic.persona(
            period(activeSeconds = 1000, mangaSeconds = 500, animeSeconds = 500),
            30,
        ) shouldBe VersePersona.BALANCED
        VerseStatsLogic.persona(period(activeSeconds = 1000, mangaSeconds = 1000), 30) shouldBe
            VersePersona.VERSE_READER
    }

    // endregion
}
