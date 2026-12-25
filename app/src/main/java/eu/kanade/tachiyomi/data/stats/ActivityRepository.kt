package eu.kanade.tachiyomi.data.stats

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import tachiyomi.data.handlers.anime.AnimeDatabaseHandler
import tachiyomi.data.handlers.manga.MangaDatabaseHandler
import tachiyomi.domain.stats.VerseActivityDay
import tachiyomi.domain.stats.VerseActivityKind
import tachiyomi.domain.stats.VerseActivitySession
import tachiyomi.domain.stats.VersePeriodStats
import tachiyomi.domain.stats.VerseSessionOrigin
import tachiyomi.domain.stats.VerseStatsLogic
import tachiyomi.domain.stats.VerseStreakState
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Verse stats storage on top of the manga DB activity tables (migration 37).
 * Constructed directly with Injekt-resolved handlers so no DI module edit is
 * needed; handlers themselves are existing singletons.
 *
 * XP is (re)computed here on every session write from the day's other
 * sessions, so heartbeat updates of the same row never double-award, and
 * restored backups are re-scored instead of trusting stored XP.
 *
 * Instances are constructed ad-hoc all over the app, so the write mutex
 * and the delete epoch live in the companion: every check-then-act write
 * (live upsert, backfill, import, weekly generation, delete) serializes
 * on the same lock, and work captured before a delete-all (recorder
 * segments, worker runs) carries the old epoch and is dropped instead of
 * resurrecting deleted stats.
 */
class ActivityRepository(
    private val mangaHandler: MangaDatabaseHandler = Injekt.get(),
    private val animeHandler: AnimeDatabaseHandler = Injekt.get(),
) {

    private val json = Json { ignoreUnknownKeys = true }

    // region Sessions

    /**
     * Inserts (id == 0) or updates a live session, recomputing its XP.
     * Returns the row id. Backfill sessions must go through [backfillIfNeeded]
     * or [importBackup] and always carry 0 XP.
     */
    suspend fun upsertLiveSession(
        session: VerseActivitySession,
        deleteEpoch: Long = currentDeleteEpoch(),
    ): Long = writeMutex.withLock {
        if (deleteEpoch != currentDeleteEpoch()) {
            // Segment started before a delete-all: dropping it is the
            // whole point of the epoch. 0 = no row.
            return@withLock 0L
        }
        upsertLiveSessionLocked(session)
    }

    private suspend fun upsertLiveSessionLocked(session: VerseActivitySession): Long {
        // Clock guard: future dates clamp to today; a wall clock moved
        // backwards past max-seen pauses qualification/XP (the session
        // still records) until the real date catches up. Either trip
        // marks the row clockGuarded: no XP, no day qualification, no
        // completion counting for that session.
        val today = LocalDate.now()
        val storedMaxSeen = mangaHandler.awaitOneOrNull { activityQueries.getStreakState() }
            ?.max_seen_date?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        val credited = VerseStatsLogic.creditedDate(session.localDate, today, storedMaxSeen)
        val clockPaused = credited == null
        val futureClamped = session.localDate.isAfter(today)
        val clockGuarded = clockPaused || futureClamped || session.clockGuarded
        val effective = session.copy(
            localDate = credited ?: session.localDate,
            clockGuarded = clockGuarded,
            // Owner policy at the storage boundary: explicit
            // hentai tag in the snapshot genres only. Recorder
            // templates may carry broader signals (NSFW source,
            // metadata isAdult, mature tags) — those works are
            // allowed and must not mask in stats.
            isAdult = isAdultGenres(session.genres),
        )

        val todaySessions = sessionsInRange(effective.localDate, effective.localDate)
            .filter { it.origin == VerseSessionOrigin.LIVE && it.id != effective.id }
        val xpToday = todaySessions.sumOf { it.xpAwarded }
        val timeXpToday = minOf(
            VerseStatsLogic.XP_TIME_DAILY_CAP,
            todaySessions.sumOf { (it.activeSeconds / 60).toInt() },
        )
        val priorForItem = sessionsForItem(effective.kind, effective.itemId)
            .filter { it.id != effective.id }
        // First qualified completion of this item ever (precedence-safe:
        // an earlier unqualified seek-to-end does not burn the bonus).
        val firstCompletion = effective.completed && !clockGuarded &&
            priorForItem.none {
                it.completed && it.qualifiedCompletion && !it.clockGuarded
            }
        // Reread XP: once per item per day, and never on the same day as
        // the first completion (finish + instantly reread farms nothing).
        val firstCompletionToday = priorForItem.any {
            it.firstCompletion && it.qualifiedCompletion &&
                it.localDate == effective.localDate
        }
        val rereadXpAlreadyToday = firstCompletionToday || todaySessions.any {
            it.kind == effective.kind && it.itemId == effective.itemId &&
                it.completed && it.qualifiedCompletion && !it.firstCompletion
        }
        val qualifiedRaw = when (effective.kind) {
            VerseActivityKind.MANGA -> {
                // Coverage accumulates across sittings of the same chapter:
                // distinct-page union of prior segments plus this one, and
                // total active time on the item for the 60s bar.
                val priorLive = priorForItem.filter { !it.clockGuarded }
                val cumulativePages = VerseStatsLogic.cumulativeViewedCount(
                    priorLive.map { it.viewedPages } + listOf(effective.viewedPages),
                ).let { union ->
                    // Legacy rows without a page set still contribute
                    // their distinct count as a floor.
                    maxOf(
                        union,
                        priorLive.maxOfOrNull { it.pagesViewed } ?: 0,
                        effective.pagesViewed,
                    )
                }
                val pagesTotal = effective.pagesTotal.takeIf { it > 0 }
                    ?: priorLive.maxOfOrNull { it.pagesTotal } ?: 0
                val cumulativeActive = priorLive.sumOf { it.activeSeconds } +
                    effective.activeSeconds
                VerseStatsLogic.chapterQualified(
                    cumulativePages,
                    pagesTotal,
                    cumulativeActive,
                )
            }

            VerseActivityKind.ANIME -> VerseStatsLogic.episodeQualified(
                progressTo = effective.progressTo,
                watchedSeconds = effective.watchedSeconds,
                durationSeconds = effective.durationSeconds,
                seenTransition = effective.completed,
            )
        }
        // Qualification only lands with an actual completion, and never
        // while the clock guard is tripped.
        val qualified = qualifiedRaw && effective.completed && !clockGuarded
        // Work-completed bonus: once per work ever, qualified only.
        val priorWorkCompletions = mangaHandler.await {
            activityQueries.countWorkCompletedForWork(effective.workKey, effective.id)
                .executeAsOne()
        }
        val workCompleted = effective.workCompleted && qualified &&
            priorWorkCompletions == 0L

        // Streak milestone: this session first qualifies its (live) day and
        // the live streak lands on a multiple of 7. Estimated days never
        // earn it. The awarded XP persists on the row so heartbeat
        // recomputes keep it exactly once.
        val existingRow = if (effective.id != 0L) {
            mangaHandler.awaitOneOrNull {
                activityQueries.getSessionById(effective.id, ::sessionRowToDomain)
            }
        } else {
            null
        }
        val preservedMilestone = existingRow?.milestoneXp ?: effective.milestoneXp
        val qualifiesDay = !clockGuarded && VerseStatsLogic.dayQualified(
            todaySessions.filter { !it.clockGuarded }.sumOf { it.activeSeconds } +
                effective.activeSeconds,
            todaySessions.count { it.qualifiedCompletion && !it.clockGuarded } +
                if (qualified) 1 else 0,
        )
        val dayAlreadyQualified = VerseStatsLogic.dayQualified(
            todaySessions.filter { !it.clockGuarded }.sumOf { it.activeSeconds },
            todaySessions.count { it.qualifiedCompletion && !it.clockGuarded },
        )
        val milestoneEarned = preservedMilestone == 0 && qualifiesDay &&
            !dayAlreadyQualified && effective.localDate == today &&
            run {
                val liveQualifiedDates = allDays()
                    .filter { it.qualified && !it.estimated }
                    .map { it.date }
                    .toSet() + effective.localDate
                VerseStatsLogic.computeStreak(
                    qualifiedDates = liveQualifiedDates,
                    today = effective.localDate,
                ).current.let {
                    it > 0 && it % VerseStatsLogic.FREEZE_EARN_EVERY == 0
                }
            }

        val xpWithoutMilestone = if (clockGuarded) {
            0
        } else {
            VerseStatsLogic.xpForSession(
                kind = effective.kind,
                qualifiedCompletion = qualified,
                firstCompletion = firstCompletion,
                workCompleted = workCompleted,
                activeSeconds = effective.activeSeconds,
                xpAlreadyToday = xpToday,
                timeXpAlreadyToday = timeXpToday,
                streakMilestone = false,
                rereadXpAlreadyToday = rereadXpAlreadyToday,
            )
        }
        val xpWithMilestone = if (milestoneEarned) {
            VerseStatsLogic.xpForSession(
                kind = effective.kind,
                qualifiedCompletion = qualified,
                firstCompletion = firstCompletion,
                workCompleted = workCompleted,
                activeSeconds = effective.activeSeconds,
                xpAlreadyToday = xpToday,
                timeXpAlreadyToday = timeXpToday,
                streakMilestone = true,
                rereadXpAlreadyToday = rereadXpAlreadyToday,
            )
        } else {
            xpWithoutMilestone
        }
        val milestoneXp = if (milestoneEarned) {
            (xpWithMilestone - xpWithoutMilestone).coerceAtLeast(0)
        } else {
            preservedMilestone
        }
        val xp = if (clockGuarded) 0 else xpWithoutMilestone + milestoneXp
        val toStore = effective.copy(
            qualifiedCompletion = qualified,
            firstCompletion = firstCompletion && qualified,
            workCompleted = workCompleted,
            milestoneXp = if (clockGuarded) preservedMilestone else milestoneXp,
            xpAwarded = xp,
            origin = VerseSessionOrigin.LIVE,
        )
        val id = mangaHandler.await {
            if (toStore.id == 0L) {
                insertSessionRow(toStore)
                activityQueries.lastInsertRowId().executeAsOne()
            } else {
                activityQueries.updateSession(
                    endedAt = toStore.endedAt,
                    activeSeconds = toStore.activeSeconds,
                    pagesViewed = toStore.pagesViewed.toLong(),
                    pagesTotal = toStore.pagesTotal.toLong(),
                    viewedPages = toStore.viewedPages.joinToString(","),
                    clockGuarded = if (toStore.clockGuarded) 1L else 0L,
                    progressTo = toStore.progressTo,
                    completed = if (toStore.completed) 1L else 0L,
                    qualifiedCompletion = if (toStore.qualifiedCompletion) 1L else 0L,
                    firstCompletion = if (toStore.firstCompletion) 1L else 0L,
                    workCompleted = if (toStore.workCompleted) 1L else 0L,
                    watchedSeconds = toStore.watchedSeconds,
                    durationSeconds = toStore.durationSeconds,
                    milestoneXp = toStore.milestoneXp.toLong(),
                    xpAwarded = toStore.xpAwarded.toLong(),
                    id = toStore.id,
                )
                toStore.id
            }
        }
        rebuildDayLocked(effective.localDate)
        refreshStreakLocked()
        return id
    }

    private fun tachiyomi.data.Database.insertSessionRow(session: VerseActivitySession) {
        activityQueries.insertSession(
            session.kind.storageValue,
            session.entryId,
            session.itemId,
            session.workKey,
            session.title,
            session.genres.joinToString(", "),
            if (session.isAdult) 1L else 0L,
            session.startedAt,
            session.endedAt,
            session.localDate.toString(),
            session.tzId,
            session.activeSeconds,
            session.pagesViewed.toLong(),
            session.pagesTotal.toLong(),
            session.viewedPages.joinToString(","),
            if (session.clockGuarded) 1L else 0L,
            session.progressFrom,
            session.progressTo,
            if (session.completed) 1L else 0L,
            if (session.qualifiedCompletion) 1L else 0L,
            if (session.firstCompletion) 1L else 0L,
            if (session.workCompleted) 1L else 0L,
            session.watchedSeconds,
            session.durationSeconds,
            session.milestoneXp.toLong(),
            session.xpAwarded.toLong(),
            session.origin.storageValue,
        )
    }

    suspend fun sessionsInRange(start: LocalDate, end: LocalDate): List<VerseActivitySession> =
        mangaHandler.awaitList {
            activityQueries.getSessionsInRange(
                start.toString(),
                end.toString(),
                ::sessionRowToDomain,
            )
        }

    suspend fun allSessions(): List<VerseActivitySession> =
        mangaHandler.awaitList { activityQueries.getAllSessions(::sessionRowToDomain) }

    private suspend fun sessionsForItem(
        kind: VerseActivityKind,
        itemId: Long,
    ): List<VerseActivitySession> = mangaHandler.awaitList {
        activityQueries.getSessionsForItem(kind.storageValue, itemId, ::sessionRowToDomain)
    }

    suspend fun totalXp(): Int =
        mangaHandler.await { activityQueries.getTotalXp().executeAsOne().toInt() }

    suspend fun totalXpAsOf(date: LocalDate): Int =
        mangaHandler.await {
            activityQueries.getTotalXpAsOf(date.toString()).executeAsOne().toInt()
        }

    // endregion

    // region Days and streak

    /** Rebuilds one day's rollup from its sessions (live + backfill). */
    suspend fun rebuildDay(date: LocalDate) = writeMutex.withLock { rebuildDayLocked(date) }

    private suspend fun rebuildDayLocked(date: LocalDate) {
        val sessions = sessionsInRange(date, date)
        val live = sessions.filter { it.origin == VerseSessionOrigin.LIVE }
        val backfill = sessions.filter { it.origin == VerseSessionOrigin.BACKFILL }
        val existingFreeze = mangaHandler.awaitList {
            activityQueries.getDaysInRange(
                date.toString(),
                date.toString(),
                ::dayRowToDomain,
            )
        }.firstOrNull()?.freezeUsed == true
        // Clock-guarded sessions display in totals but can never qualify
        // the day; a day that live-qualifies clears any freeze label.
        val qualifyingLive = live.filter { !it.clockGuarded }
        val qualified = VerseStatsLogic.dayQualified(
            qualifyingLive.sumOf { it.activeSeconds },
            qualifyingLive.count { it.qualifiedCompletion },
        )
        val day = VerseActivityDay(
            date = date,
            chapters = live.count {
                it.kind == VerseActivityKind.MANGA && VerseStatsLogic.countsAsCompletion(it)
            },
            episodes = live.count {
                it.kind == VerseActivityKind.ANIME && VerseStatsLogic.countsAsCompletion(it)
            },
            pages = live.sumOf { it.pagesViewed },
            activeSeconds = live.sumOf { it.activeSeconds },
            xp = live.sumOf { it.xpAwarded },
            qualified = qualified,
            freezeUsed = existingFreeze && !qualified,
            estimated = live.isEmpty() && backfill.isNotEmpty(),
        )
        mangaHandler.await {
            activityQueries.upsertDay(
                day.date.toString(),
                day.chapters.toLong(),
                day.episodes.toLong(),
                day.pages.toLong(),
                day.activeSeconds,
                day.xp.toLong(),
                if (day.qualified) 1L else 0L,
                if (day.freezeUsed) 1L else 0L,
                if (day.estimated) 1L else 0L,
            )
        }
    }

    suspend fun daysInRange(start: LocalDate, end: LocalDate): List<VerseActivityDay> =
        mangaHandler.awaitList {
            activityQueries.getDaysInRange(start.toString(), end.toString(), ::dayRowToDomain)
        }

    suspend fun allDays(): List<VerseActivityDay> =
        mangaHandler.awaitList { activityQueries.getAllDays(::dayRowToDomain) }

    /**
     * Recomputes the streak deterministically from day rollups and persists
     * the snapshot + freeze-covered day flags.
     */
    suspend fun refreshStreak(
        today: LocalDate = LocalDate.now(),
        persist: Boolean = today == LocalDate.now(),
    ): VerseStreakState = writeMutex.withLock { refreshStreakLocked(today, persist) }

    private suspend fun refreshStreakLocked(
        today: LocalDate = LocalDate.now(),
        persist: Boolean = today == LocalDate.now(),
    ): VerseStreakState {
        val days = allDays()
        val stored = mangaHandler.awaitOneOrNull { activityQueries.getStreakState() }
        val storedMaxSeen = stored?.max_seen_date
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        // As-of computations (weekly snapshot for a past week) must not
        // persist a past streak state or freeze labels over current data.
        val maxSeen = if (persist) {
            listOfNotNull(storedMaxSeen, today, days.maxOfOrNull { it.date }).max()
        } else {
            storedMaxSeen
        }
        // Qualified dates derive from sessions, not day rows alone, so a
        // stale rollup (or clock-guarded sessions) can never qualify a day
        // here even if rebuildDay has not run since.
        val sessions = allSessions()
        val liveByDate = sessions
            .filter { it.origin == VerseSessionOrigin.LIVE && !it.clockGuarded }
            .groupBy { it.localDate }
        val qualifiedDates = liveByDate.filterValues { daySessions ->
            VerseStatsLogic.dayQualified(
                daySessions.sumOf { it.activeSeconds },
                daySessions.count { it.qualifiedCompletion },
            )
        }.keys
        val liveDates = sessions.filter { it.origin == VerseSessionOrigin.LIVE }
            .map { it.localDate }.toSet()
        val estimatedDates = sessions
            .filter { it.origin == VerseSessionOrigin.BACKFILL }
            .map { it.localDate }.toSet() - liveDates
        val state = VerseStatsLogic.computeStreak(
            qualifiedDates = qualifiedDates,
            today = today,
            estimatedDates = estimatedDates,
            totalXp = if (persist) totalXp() else totalXpAsOf(today),
            maxSeenDate = maxSeen,
        )
        if (!persist) return state
        mangaHandler.await {
            activityQueries.upsertStreakState(
                state.current.toLong(),
                state.longest.toLong(),
                state.longestStart?.toString(),
                state.longestEnd?.toString(),
                state.lastQualifiedDate?.toString(),
                state.freezesHeld.toLong(),
                state.totalXp.toLong(),
                state.maxSeenDate?.toString(),
            )
        }
        // Sync freeze-covered labels in the rollup for heatmap/report
        // display: covered days get the flag, every other day (notably a
        // day that later live-qualified) has it cleared.
        val dayByDate = days.associateBy { it.date }
        val labelDates = (dayByDate.keys + state.freezeCoveredDates)
            .filter { date ->
                val row = dayByDate[date]
                (row?.freezeUsed == true) != (date in state.freezeCoveredDates) ||
                    (date in qualifiedDates && row?.qualified != true) ||
                    (row?.qualified == true && date !in qualifiedDates)
            }
        for (date in labelDates) {
            val day = dayByDate[date]
            mangaHandler.await {
                activityQueries.upsertDay(
                    date.toString(),
                    (day?.chapters ?: 0).toLong(),
                    (day?.episodes ?: 0).toLong(),
                    (day?.pages ?: 0).toLong(),
                    day?.activeSeconds ?: 0L,
                    (day?.xp ?: 0).toLong(),
                    if (date in qualifiedDates) 1L else 0L,
                    if (date in state.freezeCoveredDates) 1L else 0L,
                    if (day?.estimated == true && date !in qualifiedDates) 1L else 0L,
                )
            }
        }
        return state
    }

    suspend fun currentStreak(today: LocalDate = LocalDate.now()): VerseStreakState =
        refreshStreak(today)

    // endregion

    // region Aggregation helpers

    suspend fun periodStats(start: LocalDate, end: LocalDate): VersePeriodStats {
        val days = daysInRange(start, end)
        return VerseStatsLogic.aggregate(
            sessions = sessionsInRange(start, end),
            start = start,
            end = end,
            qualifiedDates = days.filter { it.qualified && !it.estimated }.map { it.date }.toSet(),
        )
    }

    // endregion

    // region Backfill

    /**
     * One-time estimated backfill from history last-touch timestamps.
     * Idempotent: existing backfill rows (kind+item+date) are skipped.
     * Grants no XP, no pages, no distributed time; days are flagged
     * estimated and rendered hatched in the heatmap.
     */
    suspend fun backfillIfNeeded(preferences: StatsPreferences): Int {
        val epochAtEntry = currentDeleteEpoch()
        return writeMutex.withLock {
            // A delete-all landed while waiting for the lock: do not
            // resurrect estimated history the user just wiped.
            if (epochAtEntry != currentDeleteEpoch()) {
                return@withLock 0
            }
            backfillLocked(preferences)
        }
    }

    private suspend fun backfillLocked(preferences: StatsPreferences): Int {
        if (preferences.backfillDone().get()) return 0
        val zone = ZoneId.systemDefault()
        val existing = allSessions()
            .filter { it.origin == VerseSessionOrigin.BACKFILL }
            .map { Triple(it.kind, it.itemId, it.localDate) }
            .toSet()
        val pending = mutableListOf<VerseActivitySession>()
        val seenKeys = existing.toMutableSet()
        val touchedDates = mutableSetOf<LocalDate>()

        val mangaTouches = mangaHandler.awaitList {
            activityQueries.getMangaHistoryTouches()
        }
        for (touch in mangaTouches) {
            val lastRead = touch.last_read ?: continue
            if (lastRead <= 0) continue
            val date = Instant.ofEpochMilli(lastRead).atZone(zone).toLocalDate()
            val key = Triple(VerseActivityKind.MANGA, touch.item_id, date)
            if (!seenKeys.add(key)) continue
            val genres = touch.genre?.split(", ")?.filter { it.isNotBlank() }.orEmpty()
            pending += VerseActivitySession(
                kind = VerseActivityKind.MANGA,
                entryId = touch.entry_id,
                itemId = touch.item_id,
                workKey = "manga:${touch.source}/${touch.entry_id}",
                title = touch.title,
                genres = genres,
                isAdult = isAdultGenres(genres),
                startedAt = lastRead,
                endedAt = lastRead,
                localDate = date,
                tzId = zone.id,
                // A history touch is not a completion.
                completed = false,
                origin = VerseSessionOrigin.BACKFILL,
            )
            touchedDates += date
        }

        val animeTouches = animeHandler.awaitList {
            animehistoryQueries.getAnimeHistoryTouches()
        }
        for (touch in animeTouches) {
            val lastSeen = touch.last_seen ?: continue
            if (lastSeen <= 0) continue
            val date = Instant.ofEpochMilli(lastSeen).atZone(zone).toLocalDate()
            val key = Triple(VerseActivityKind.ANIME, touch.item_id, date)
            if (!seenKeys.add(key)) continue
            val genres = touch.genre?.split(", ")?.filter { it.isNotBlank() }.orEmpty()
            pending += VerseActivitySession(
                kind = VerseActivityKind.ANIME,
                entryId = touch.entry_id,
                itemId = touch.item_id,
                workKey = "anime:${touch.source}/${touch.entry_id}",
                title = touch.title,
                genres = genres,
                isAdult = isAdultGenres(genres),
                startedAt = lastSeen,
                endedAt = lastSeen,
                localDate = date,
                tzId = zone.id,
                // A history touch is not a completion.
                completed = false,
                origin = VerseSessionOrigin.BACKFILL,
            )
            touchedDates += date
        }

        if (pending.isNotEmpty()) {
            mangaHandler.await(inTransaction = true) {
                pending.forEach { insertBackfillRow(it) }
            }
        }
        touchedDates.forEach { rebuildDayLocked(it) }
        refreshStreakLocked()
        preferences.backfillDone().set(true)
        return pending.size
    }

    /** Backfill rows carry no time/pages/XP and are never completions. */
    private fun tachiyomi.data.Database.insertBackfillRow(session: VerseActivitySession) {
        insertSessionRow(
            session.copy(
                activeSeconds = 0,
                pagesViewed = 0,
                pagesTotal = 0,
                progressFrom = 0.0,
                progressTo = 0.0,
                completed = false,
                qualifiedCompletion = false,
                firstCompletion = false,
                workCompleted = false,
                watchedSeconds = 0,
                durationSeconds = 0,
                milestoneXp = 0,
                xpAwarded = 0,
                origin = VerseSessionOrigin.BACKFILL,
            ),
        )
    }

    // endregion

    // region Weekly reports

    /**
     * Generates (or returns the existing immutable) snapshot for a complete
     * week. Deltas compare against the previous week and are null when the
     * previous week was empty or either week is backfill-estimated.
     */
    suspend fun generateWeeklyReport(
        weekStart: LocalDate,
        weekEnd: LocalDate,
        comeback: Boolean = false,
        deleteEpoch: Long = currentDeleteEpoch(),
    ): WeeklyReportPayload? = writeMutex.withLock {
        if (deleteEpoch != currentDeleteEpoch()) {
            // Delete-all landed after the worker started: no resurrection.
            return@withLock null
        }
        generateWeeklyReportLocked(weekStart, weekEnd, comeback)
    }

    private suspend fun generateWeeklyReportLocked(
        weekStart: LocalDate,
        weekEnd: LocalDate,
        comeback: Boolean,
    ): WeeklyReportPayload {
        val weekKey = VerseStatsLogic.weekKey(weekStart)
        existingWeeklyReport(weekKey)?.let { existing ->
            if (comeback && !existing.comeback) {
                // Comeback decision landed after an earlier silent
                // generation: set the flag on row + payload in place.
                val updated = existing.copy(comeback = true)
                mangaHandler.await {
                    activityQueries.updateWeeklyReportComeback(
                        payload = json.encodeToString(updated),
                        weekKey = weekKey,
                    )
                }
                return updated
            }
            return existing
        }

        val stats = periodStats(weekStart, weekEnd)
        val prevStats = periodStats(weekStart.minusDays(7), weekEnd.minusDays(7))
        val comparable = !stats.estimated && !prevStats.estimated
        // Snapshot state as of week end, never persisted over current data.
        val streak = refreshStreakLocked(today = weekEnd, persist = false)
        val topWork = stats.topWorks.firstOrNull()
        // Raw top genre + explicit flag enter the snapshot;
        // masking is a render decision against the live tier
        // (and the share dialog's include-adult choice), so
        // raising the tier later reveals it instead of the
        // generation-time tier being baked in forever.
        val topGenre = stats.topGenres.firstOrNull()
        val payload = WeeklyReportPayload(
            weekKey = weekKey,
            weekStart = weekStart.toString(),
            weekEnd = weekEnd.toString(),
            chapters = stats.chapters,
            episodes = stats.episodes,
            pages = stats.pages,
            activeSeconds = stats.activeSeconds,
            xp = stats.xp,
            qualifiedDays = stats.qualifiedDays,
            activeDays = stats.activeDays,
            estimated = stats.estimated,
            deltaChaptersPercent = if (comparable) {
                VerseStatsLogic.deltaPercent(prevStats.chapters.toLong(), stats.chapters.toLong())
            } else {
                null
            },
            deltaEpisodesPercent = if (comparable) {
                VerseStatsLogic.deltaPercent(prevStats.episodes.toLong(), stats.episodes.toLong())
            } else {
                null
            },
            deltaActivePercent = if (comparable) {
                VerseStatsLogic.deltaPercent(prevStats.activeSeconds, stats.activeSeconds)
            } else {
                null
            },
            deltaXpPercent = if (comparable) {
                VerseStatsLogic.deltaPercent(prevStats.xp.toLong(), stats.xp.toLong())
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
                !it.isBefore(weekStart) && !it.isAfter(weekEnd)
            },
            level = VerseStatsLogic.levelForXp(totalXpAsOf(weekEnd)).level,
            persona = VerseStatsLogic.persona(stats, 7).keySuffix,
            dayActiveSeconds = (0..6).map {
                stats.dayActiveSeconds[weekStart.plusDays(it.toLong())] ?: 0L
            },
            comeback = comeback,
        )
        mangaHandler.await {
            activityQueries.insertWeeklyReport(
                payload.weekKey,
                payload.weekStart,
                payload.weekEnd,
                System.currentTimeMillis(),
                json.encodeToString(payload),
                if (comeback) 1L else 0L,
            )
            activityQueries.pruneWeeklyReports()
        }
        return existingWeeklyReport(weekKey) ?: payload
    }

    suspend fun existingWeeklyReport(weekKey: String): WeeklyReportPayload? {
        val row = mangaHandler.awaitOneOrNull { activityQueries.getWeeklyReport(weekKey) }
            ?: return null
        return runCatching { json.decodeFromString<WeeklyReportPayload>(row.payload) }.getOrNull()
    }

    // Return type inferred: generated row class lives in a SQLDelight
    // subpackage; callers only read week_key/seen_at/notified_at/payload.
    suspend fun weeklyReportRows(limit: Long = 104) =
        mangaHandler.awaitList { activityQueries.getWeeklyReports(limit) }

    suspend fun weeklyReports(limit: Long = 104): List<WeeklyReportPayload> =
        weeklyReportRows(limit).mapNotNull {
            runCatching { json.decodeFromString<WeeklyReportPayload>(it.payload) }.getOrNull()
        }

    suspend fun markWeeklyReportNotified(weekKey: String) {
        writeMutex.withLock {
            mangaHandler.await {
                activityQueries.markWeeklyReportNotified(System.currentTimeMillis(), weekKey)
            }
        }
    }

    suspend fun markWeeklyReportSeen(weekKey: String) {
        writeMutex.withLock {
            mangaHandler.await {
                activityQueries.markWeeklyReportSeen(System.currentTimeMillis(), weekKey)
            }
        }
    }

    suspend fun deleteWeeklyReport(weekKey: String) {
        writeMutex.withLock {
            mangaHandler.await { activityQueries.deleteWeeklyReport(weekKey) }
        }
    }

    // endregion

    // region Delete and backup

    /**
     * Wipes sessions, days, streak and weekly reports. Privacy counterpart.
     * Bumps the delete epoch under the write mutex first, so recorder
     * segments / worker runs / backfill / imports captured before the wipe
     * are dropped when they reach the lock instead of resurrecting data.
     */
    suspend fun deleteAllStats(preferences: StatsPreferences) {
        writeMutex.withLock {
            deleteEpoch++
            mangaHandler.await {
                activityQueries.deleteAllSessions()
                activityQueries.deleteAllDays()
                activityQueries.deleteStreakState()
                activityQueries.deleteAllWeeklyReports()
            }
            // Stay done: deleted stats must not resurrect via backfill.
            // Inside the mutex so no writer can interleave between the
            // wipe and these flags.
            preferences.backfillDone().set(true)
            preferences.lastComebackWeekKey().set("")
        }
    }

    suspend fun exportBackupJson(): String {
        val backup = BackupVerseStats(
            sessions = allSessions().takeLast(MAX_BACKUP_SESSIONS).map { session ->
                BackupActivitySession(
                    kind = session.kind.storageValue,
                    entryId = session.entryId,
                    itemId = session.itemId,
                    workKey = session.workKey,
                    title = session.title,
                    genres = session.genres,
                    isAdult = session.isAdult,
                    startedAt = session.startedAt,
                    endedAt = session.endedAt,
                    localDate = session.localDate.toString(),
                    tzId = session.tzId,
                    activeSeconds = session.activeSeconds,
                    pagesViewed = session.pagesViewed,
                    pagesTotal = session.pagesTotal,
                    viewedPages = session.viewedPages,
                    clockGuarded = session.clockGuarded,
                    progressFrom = session.progressFrom,
                    progressTo = session.progressTo,
                    completed = session.completed,
                    qualifiedCompletion = session.qualifiedCompletion,
                    firstCompletion = session.firstCompletion,
                    workCompleted = session.workCompleted,
                    watchedSeconds = session.watchedSeconds,
                    durationSeconds = session.durationSeconds,
                    milestoneXp = session.milestoneXp,
                    origin = session.origin.storageValue,
                )
            },
            weeklyReports = weeklyReportRows(MAX_BACKUP_REPORTS.toLong()).map { row ->
                BackupWeeklyReport(
                    weekKey = row.week_key,
                    weekStart = row.week_start,
                    weekEnd = row.week_end,
                    generatedAt = row.generated_at,
                    payload = row.payload,
                    comeback = row.comeback == 1L,
                )
            },
        )
        return json.encodeToString(backup)
    }

    /**
     * Merges a backup export in one batch. Sessions dedupe by
     * kind+item+startedAt; every field is validated/clamped (unknown
     * origin fails safe to backfill, bad tz falls back to UTC); XP is
     * recomputed in memory in date order under the same caps and gates
     * as live recording, so an edited backup cannot inflate level
     * beyond what the sessions themselves earn. One transaction insert,
     * no per-session queries.
     */
    suspend fun importBackupJson(payload: String): Int {
        val epochAtEntry = currentDeleteEpoch()
        return writeMutex.withLock {
            if (epochAtEntry != currentDeleteEpoch()) return@withLock 0
            importBackupLocked(payload)
        }
    }

    private suspend fun importBackupLocked(payload: String): Int {
        val backup = runCatching {
            json.decodeFromString<BackupVerseStats>(payload)
        }.getOrNull() ?: return 0
        val existingSessions = allSessions()
        val seenKeys = existingSessions
            .map { Triple(it.kind, it.itemId, it.startedAt) }
            .toMutableSet()
        val today = LocalDate.now()

        // In-memory XP state seeded from existing live sessions.
        val liveExisting = existingSessions.filter { it.origin == VerseSessionOrigin.LIVE }
        val xpByDate = liveExisting.groupBy { it.localDate }
            .mapValues { (_, sessions) -> sessions.sumOf { it.xpAwarded } }
            .toMutableMap()
        val timeXpByDate = liveExisting.groupBy { it.localDate }
            .mapValues { (_, sessions) ->
                minOf(
                    VerseStatsLogic.XP_TIME_DAILY_CAP,
                    sessions.sumOf { (it.activeSeconds / 60).toInt() },
                )
            }
            .toMutableMap()
        val qualifiedItems = liveExisting
            .filter { it.completed && it.qualifiedCompletion && !it.clockGuarded }
            .map { it.kind to it.itemId }
            .toMutableSet()
        val workCompletedKeys = liveExisting
            .filter { it.workCompleted }
            .map { it.workKey }
            .toMutableSet()
        val rereadAwarded = liveExisting
            .filter {
                it.completed && it.qualifiedCompletion && !it.firstCompletion &&
                    !it.clockGuarded
            }
            .map { Triple(it.localDate, it.kind, it.itemId) }
            .toMutableSet()
        val dayActive = liveExisting.filter { !it.clockGuarded }.groupBy { it.localDate }
            .mapValues { (_, sessions) -> sessions.sumOf { it.activeSeconds } }
            .toMutableMap()
        val dayQualifiedCompletions = liveExisting.filter { !it.clockGuarded }
            .groupBy { it.localDate }
            .mapValues { (_, sessions) -> sessions.count { it.qualifiedCompletion } }
            .toMutableMap()
        val qualifiedDates = dayActive.keys.filter { date ->
            VerseStatsLogic.dayQualified(
                dayActive[date] ?: 0,
                dayQualifiedCompletions[date] ?: 0,
            )
        }.toMutableSet()

        // Cumulative reader coverage / active time per item, and the date
        // of each item's first completion (reread XP never lands that day).
        val viewedByItem = mutableMapOf<Pair<VerseActivityKind, Long>, MutableSet<Int>>()
        val activeByItem = mutableMapOf<Pair<VerseActivityKind, Long>, Long>()
        val firstCompletionDateByItem =
            mutableMapOf<Pair<VerseActivityKind, Long>, LocalDate>()
        for (existing in liveExisting.filter { !it.clockGuarded }) {
            val key = existing.kind to existing.itemId
            viewedByItem.getOrPut(key) { mutableSetOf() } += existing.viewedPages
            activeByItem[key] = (activeByItem[key] ?: 0) + existing.activeSeconds
            if (existing.firstCompletion && existing.qualifiedCompletion) {
                val prior = firstCompletionDateByItem[key]
                if (prior == null || existing.localDate.isBefore(prior)) {
                    firstCompletionDateByItem[key] = existing.localDate
                }
            }
        }

        val pending = mutableListOf<VerseActivitySession>()
        val touchedDates = mutableSetOf<LocalDate>()
        val nowMillis = System.currentTimeMillis()
        val minStartedAt = today.minusYears(10)
            .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        // List cap: keep the most recent sessions, drop the rest.
        val importSessions = backup.sessions
            .sortedBy { it.startedAt }
            .takeLast(MAX_BACKUP_SESSIONS)
        for (dto in importSessions) {
            val kind = VerseActivityKind.entries
                .firstOrNull { it.storageValue == dto.kind } ?: continue
            if (dto.startedAt <= 0 || dto.itemId == 0L) continue
            // Timestamps clamp into [today-10y, now]; a session spans at
            // most a day. Dedupe on the clamped start so edited duplicates
            // still collapse.
            val startedAt = dto.startedAt.coerceIn(minStartedAt, nowMillis)
            if (!seenKeys.add(Triple(kind, dto.itemId, startedAt))) continue
            val parsedDate = runCatching { LocalDate.parse(dto.localDate) }.getOrNull()
                ?: continue
            if (!VerseStatsLogic.importDateInRange(parsedDate, today)) continue
            // Future-dated imports clamp to today and are clock-guarded:
            // they record but earn nothing, like live future sessions.
            val futureClamped = parsedDate.isAfter(today)
            val date = if (futureClamped) today else parsedDate
            val clockGuarded = dto.clockGuarded || futureClamped
            val endedAt = dto.endedAt
                .coerceIn(startedAt, minOf(nowMillis, startedAt + 86_400_000L))
                .coerceAtLeast(startedAt)
            val tzId = runCatching { ZoneId.of(dto.tzId) }
                .getOrDefault(ZoneId.of("UTC")).id
            val pagesTotal = dto.pagesTotal.coerceIn(0, 100_000)
            val genres = dto.genres.map { it.trim().take(100) }
                .filter { it.isNotEmpty() }.distinct().take(50)
            val viewedPages = dto.viewedPages.asSequence()
                .filter { it in 0 until maxOf(pagesTotal, 1) }
                .distinct()
                .take(10_000)
                .toList()
            val durationSeconds = dto.durationSeconds.coerceIn(0, 86_400)
            // Manga active time caps by page count, exactly like live
            // recording; watched time can never exceed the duration.
            val activeSeconds = VerseStatsLogic.capChapterActiveSeconds(
                dto.activeSeconds.coerceIn(0, 86_400),
                if (kind == VerseActivityKind.MANGA) pagesTotal else 0,
            )
            val base = VerseActivitySession(
                kind = kind,
                entryId = dto.entryId,
                itemId = dto.itemId,
                workKey = dto.workKey.take(500).ifBlank { "${kind.storageValue}:${dto.entryId}" },
                title = dto.title.take(500),
                genres = genres,
                // Explicit flag recomputes from genres only: an
                // edited backup cannot launder a hentai work into
                // share cards, and an old-policy backup flag does
                // not mask a mature work.
                isAdult = isAdultGenres(genres),
                startedAt = startedAt,
                endedAt = endedAt,
                localDate = date,
                tzId = tzId,
                activeSeconds = activeSeconds,
                pagesViewed = dto.pagesViewed.coerceIn(0, pagesTotal.coerceAtLeast(0))
                    .let { if (pagesTotal > 0) it else dto.pagesViewed.coerceIn(0, 100_000) },
                pagesTotal = pagesTotal,
                viewedPages = viewedPages,
                clockGuarded = clockGuarded,
                progressFrom = dto.progressFrom.takeIf { it.isFinite() }
                    ?.coerceIn(0.0, 1.0) ?: 0.0,
                progressTo = dto.progressTo.takeIf { it.isFinite() }
                    ?.coerceIn(0.0, 1.0) ?: 0.0,
                completed = dto.completed,
                watchedSeconds = dto.watchedSeconds.coerceIn(0, 86_400)
                    .let { if (durationSeconds > 0) minOf(it, durationSeconds) else it },
                durationSeconds = durationSeconds,
                origin = VerseSessionOrigin.fromStorage(dto.origin),
            )
            touchedDates += date
            if (base.origin == VerseSessionOrigin.BACKFILL) {
                pending += base.copy(
                    activeSeconds = 0,
                    pagesViewed = 0,
                    pagesTotal = 0,
                    viewedPages = emptyList(),
                    clockGuarded = false,
                    progressFrom = 0.0,
                    progressTo = 0.0,
                    completed = false,
                    watchedSeconds = 0,
                    durationSeconds = 0,
                )
                continue
            }
            val itemKey = kind to base.itemId
            val qualifiedRaw = when (kind) {
                VerseActivityKind.MANGA -> {
                    val union = (viewedByItem[itemKey].orEmpty() + base.viewedPages).size
                    VerseStatsLogic.chapterQualified(
                        maxOf(union, base.pagesViewed),
                        base.pagesTotal,
                        (activeByItem[itemKey] ?: 0) + base.activeSeconds,
                    )
                }

                VerseActivityKind.ANIME -> VerseStatsLogic.episodeQualified(
                    progressTo = base.progressTo,
                    watchedSeconds = base.watchedSeconds,
                    durationSeconds = base.durationSeconds,
                    seenTransition = base.completed,
                )
            }
            val qualified = qualifiedRaw && base.completed && !base.clockGuarded
            val firstCompletion = qualified && qualifiedItems.add(itemKey)
            if (firstCompletion) firstCompletionDateByItem[itemKey] = date
            val rereadKey = Triple(date, kind, base.itemId)
            val rereadAlready = qualified && !firstCompletion &&
                (
                    rereadKey in rereadAwarded ||
                        firstCompletionDateByItem[itemKey] == date
                    )
            if (qualified && !firstCompletion) rereadAwarded += rereadKey
            if (!base.clockGuarded) {
                viewedByItem.getOrPut(itemKey) { mutableSetOf() } += base.viewedPages
                activeByItem[itemKey] = (activeByItem[itemKey] ?: 0) + base.activeSeconds
            }
            val workCompleted = dto.workCompleted && qualified &&
                workCompletedKeys.add(base.workKey)

            val wasQualifiedDay = date in qualifiedDates
            if (!base.clockGuarded) {
                dayActive[date] = (dayActive[date] ?: 0) + base.activeSeconds
            }
            if (qualified) {
                dayQualifiedCompletions[date] = (dayQualifiedCompletions[date] ?: 0) + 1
            }
            val isQualifiedDay = VerseStatsLogic.dayQualified(
                dayActive[date] ?: 0,
                dayQualifiedCompletions[date] ?: 0,
            )
            if (isQualifiedDay) qualifiedDates += date
            val milestoneEarned = isQualifiedDay && !wasQualifiedDay &&
                VerseStatsLogic.computeStreak(qualifiedDates, today = date).current
                    .let { it > 0 && it % VerseStatsLogic.FREEZE_EARN_EVERY == 0 }

            val xpWithoutMilestone = if (base.clockGuarded) {
                0
            } else {
                VerseStatsLogic.xpForSession(
                    kind = kind,
                    qualifiedCompletion = qualified,
                    firstCompletion = firstCompletion,
                    workCompleted = workCompleted,
                    activeSeconds = base.activeSeconds,
                    xpAlreadyToday = xpByDate[date] ?: 0,
                    timeXpAlreadyToday = timeXpByDate[date] ?: 0,
                    rereadXpAlreadyToday = rereadAlready,
                )
            }
            val milestoneXp = if (milestoneEarned && !base.clockGuarded) {
                val withMilestone = VerseStatsLogic.xpForSession(
                    kind = kind,
                    qualifiedCompletion = qualified,
                    firstCompletion = firstCompletion,
                    workCompleted = workCompleted,
                    activeSeconds = base.activeSeconds,
                    xpAlreadyToday = xpByDate[date] ?: 0,
                    timeXpAlreadyToday = timeXpByDate[date] ?: 0,
                    streakMilestone = true,
                    rereadXpAlreadyToday = rereadAlready,
                )
                (withMilestone - xpWithoutMilestone).coerceAtLeast(0)
            } else {
                0
            }
            val xp = xpWithoutMilestone + milestoneXp
            xpByDate[date] = (xpByDate[date] ?: 0) + xp
            if (!base.clockGuarded) {
                timeXpByDate[date] = minOf(
                    VerseStatsLogic.XP_TIME_DAILY_CAP,
                    (timeXpByDate[date] ?: 0) + (base.activeSeconds / 60).toInt(),
                )
            }
            pending += base.copy(
                qualifiedCompletion = qualified,
                firstCompletion = firstCompletion,
                workCompleted = workCompleted,
                milestoneXp = milestoneXp,
                xpAwarded = xp,
            )
        }

        if (pending.isNotEmpty() || backup.weeklyReports.isNotEmpty()) {
            mangaHandler.await(inTransaction = true) {
                pending.forEach { insertSessionRow(it) }
                val importReports = backup.weeklyReports
                    .sortedBy { it.weekStart }
                    .takeLast(MAX_BACKUP_REPORTS)
                for (report in importReports) {
                    val weekStart = runCatching { LocalDate.parse(report.weekStart) }
                        .getOrNull() ?: continue
                    val weekEnd = runCatching { LocalDate.parse(report.weekEnd) }
                        .getOrNull() ?: continue
                    if (report.payload.length > 1_000_000) continue
                    if (!VerseStatsLogic.isValidWeeklyReportRange(
                            report.weekKey,
                            weekStart,
                            weekEnd,
                            today,
                        )
                    ) {
                        continue
                    }
                    // Payload must agree with the row it rides in on.
                    val payload = runCatching {
                        json.decodeFromString<WeeklyReportPayload>(report.payload)
                    }.getOrNull() ?: continue
                    if (payload.weekKey != report.weekKey ||
                        payload.weekStart != report.weekStart ||
                        payload.weekEnd != report.weekEnd
                    ) {
                        continue
                    }
                    activityQueries.insertWeeklyReport(
                        report.weekKey,
                        weekStart.toString(),
                        weekEnd.toString(),
                        report.generatedAt.coerceIn(0, nowMillis),
                        report.payload,
                        if (report.comeback || payload.comeback) 1L else 0L,
                    )
                }
            }
        }
        touchedDates.forEach { rebuildDayLocked(it) }
        refreshStreakLocked()
        return pending.size
    }

    // endregion

    companion object {
        /** Serializes every stats write across ad-hoc repository instances. */
        private val writeMutex = Mutex()

        /** Bumped by delete-all; pre-delete work carrying an old epoch drops. */
        @Volatile
        private var deleteEpoch: Long = 0

        fun currentDeleteEpoch(): Long = deleteEpoch

        const val MAX_BACKUP_SESSIONS = 20_000
        const val MAX_BACKUP_REPORTS = 104

        /** Explicit-hentai tag in [genres] only (owner policy). */
        fun isAdultGenres(genres: List<String>): Boolean =
            VerseStatsLogic.hasAdultGenre(genres)

        /**
         * NSFW-extension source signal. Never an adult verdict by
         * itself; only a combo input to AdultPolicy (strong tag /
         * confident AniList isAdult + NSFW source).
         */
        fun isAdultMangaSource(sourceId: Long): Boolean = try {
            Injekt.get<eu.kanade.tachiyomi.extension.manga.MangaExtensionManager>()
                .installedExtensionsFlow.value.any { extension ->
                    extension.contentWarning ==
                        mihon.domain.extension.manga.model.MangaContentWarning.NSFW &&
                        extension.sources.any { source ->
                            runCatching { source.id == sourceId }.getOrDefault(false)
                        }
                }
        } catch (_: Exception) {
            false
        }

        fun isAdultAnimeSource(sourceId: Long): Boolean = try {
            Injekt.get<eu.kanade.tachiyomi.extension.anime.AnimeExtensionManager>()
                .installedExtensionsFlow.value.any { extension ->
                    extension.contentWarning ==
                        mihon.domain.extension.manga.model.MangaContentWarning.NSFW &&
                        extension.sources.any { source ->
                            runCatching { source.id == sourceId }.getOrDefault(false)
                        }
                }
        } catch (_: Exception) {
            false
        }
    }
}

// SQLDelight mapper lambdas (column order = activity.sq table order).
// Explicit generated row types are avoided: they live in a SQLDelight
// subpackage derived from the .sq folder, not tachiyomi.data.
private fun sessionRowToDomain(
    _id: Long,
    kind: String,
    entry_id: Long,
    item_id: Long,
    work_key: String,
    title: String,
    genres: String,
    // Legacy stored flag, ignored: verdict recomputes from genres.
    @Suppress("UNUSED_PARAMETER") is_adult: Long,
    started_at: Long,
    ended_at: Long,
    local_date: String,
    tz_id: String,
    active_seconds: Long,
    pages_viewed: Long,
    pages_total: Long,
    viewed_pages: String,
    clock_guarded: Long,
    progress_from: Double,
    progress_to: Double,
    completed: Long,
    qualified_completion: Long,
    first_completion: Long,
    work_completed: Long,
    watched_seconds: Long,
    duration_seconds: Long,
    milestone_xp: Long,
    xp_awarded: Long,
    origin: String,
): VerseActivitySession = VerseActivitySession(
    id = _id,
    kind = VerseActivityKind.fromStorage(kind),
    entryId = entry_id,
    itemId = item_id,
    workKey = work_key,
    title = title,
    genres = genres.split(", ").filter { it.isNotBlank() },
    // Recomputed from stored genres on every load: the stored
    // flag predates the explicit-only policy and would keep
    // masking mature works. is_adult column is legacy now.
    isAdult = VerseStatsLogic.hasAdultGenre(
        genres.split(", ").filter { it.isNotBlank() },
    ),
    startedAt = started_at,
    endedAt = ended_at,
    localDate = LocalDate.parse(local_date),
    tzId = tz_id,
    activeSeconds = active_seconds,
    pagesViewed = pages_viewed.toInt(),
    pagesTotal = pages_total.toInt(),
    viewedPages = viewed_pages.split(",")
        .mapNotNull { it.trim().toIntOrNull() }
        .filter { it >= 0 }
        .distinct()
        .take(100_000),
    clockGuarded = clock_guarded == 1L,
    progressFrom = progress_from,
    progressTo = progress_to,
    completed = completed == 1L,
    qualifiedCompletion = qualified_completion == 1L,
    firstCompletion = first_completion == 1L,
    workCompleted = work_completed == 1L,
    watchedSeconds = watched_seconds,
    durationSeconds = duration_seconds,
    milestoneXp = milestone_xp.toInt(),
    xpAwarded = xp_awarded.toInt(),
    origin = VerseSessionOrigin.fromStorage(origin),
)

private fun dayRowToDomain(
    local_date: String,
    chapters: Long,
    episodes: Long,
    pages: Long,
    active_seconds: Long,
    xp: Long,
    qualified: Long,
    freeze_used: Long,
    estimated: Long,
): VerseActivityDay = VerseActivityDay(
    date = LocalDate.parse(local_date),
    chapters = chapters.toInt(),
    episodes = episodes.toInt(),
    pages = pages.toInt(),
    activeSeconds = active_seconds,
    xp = xp.toInt(),
    qualified = qualified == 1L,
    freezeUsed = freeze_used == 1L,
    estimated = estimated == 1L,
)
