package tachiyomi.domain.calendar

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** User choices governing release reminders, snapshotted for planning. */
data class ReminderSettings(
    /** "Episode airs in about an hour" alerts. Opt-in, off by default. */
    val airingReminders: Boolean = false,
    /** One grouped morning digest of steady manga expected today. */
    val mangaDigest: Boolean = false,
    val quietHours: QuietHours = QuietHours.DEFAULT,
    /** Adult works are only reminded about at the ALL content tier. */
    val adultVisible: Boolean = false,
)

/**
 * What a reminder sweep should post right now, plus when it should
 * wake up next. Keys are the dedupe-ledger identities: a key that
 * was already notified is never planned again, across reboots,
 * re-runs and clock changes.
 */
data class ReminderPlan(
    val airingDue: List<CalendarItem>,
    val digestDue: List<CalendarItem>,
    val digestKey: String?,
    val nextWakeAtMs: Long?,
) {
    fun airingKey(item: CalendarItem): String =
        "airing:${item.workKey}:${item.number?.toInt() ?: 0}:${item.atMs}"
}

/**
 * Pure reminder scheduling. WorkManager timing is inexact, so the
 * planner works in windows instead of instants: an airing reminder
 * is due from one hour before broadcast until shortly after it,
 * and copy says "airs in about an hour". No exact alarms are ever
 * requested. Prediction failures (overdue / on break) never
 * notify: only a steady prediction landing today joins the digest.
 */
object ReleaseReminderPlanner {

    const val AIRING_LEAD_MS = 60L * 60 * 1000
    const val AIRING_GRACE_MS = 15L * 60 * 1000
    val DIGEST_TIME: LocalTime = LocalTime.of(9, 0)

    /**
     * Latest local time the morning digest may still post. A worker
     * delayed past noon (Doze, OEM killers, quiet hours ending
     * late) skips the day instead of delivering a stale "expected
     * today" digest in the afternoon or evening.
     */
    val DIGEST_CUTOFF: LocalTime = LocalTime.of(12, 0)

    fun plan(
        items: List<CalendarItem>,
        settings: ReminderSettings,
        notifiedKeys: Set<String>,
        nowMs: Long,
        zone: ZoneId,
    ): ReminderPlan {
        val eligible = items.filter { item ->
            !item.muted && (settings.adultVisible || !item.isAdult)
        }
        val quietNow = settings.quietHours.contains(nowMs, zone)
        var nextWake: Long? = null
        fun considerWake(atMs: Long) {
            val deferred = settings.quietHours.deferUntilMs(atMs, zone)
            if (deferred > nowMs && (nextWake == null || deferred < nextWake!!)) {
                nextWake = deferred
            }
        }

        // --- Anime airing reminders ---------------------------------
        val airingDue = mutableListOf<CalendarItem>()
        if (settings.airingReminders) {
            for (item in eligible) {
                if (item.kind != ReleaseKind.ANIME || !item.exact) continue
                // Library alone is not consent to be pinged about
                // hundreds of shows: only works actually started.
                if (!item.hasProgress) continue
                val dueAt = item.atMs - AIRING_LEAD_MS
                val key = "airing:${item.workKey}:${item.number?.toInt() ?: 0}:${item.atMs}"
                if (key in notifiedKeys) continue
                when {
                    nowMs < dueAt -> considerWake(dueAt)

                    nowMs <= item.atMs + AIRING_GRACE_MS -> {
                        if (quietNow) {
                            // Defer to quiet-hours end if that is
                            // still inside the useful window.
                            val deferred = settings.quietHours.deferUntilMs(nowMs, zone)
                            if (deferred <= item.atMs + AIRING_GRACE_MS) {
                                considerWake(deferred)
                            }
                        } else {
                            airingDue += item
                        }
                    }
                    // Past the window: missed, stay silent rather
                    // than announcing an episode that already aired.
                }
            }
        }

        // --- Manga morning digest -----------------------------------
        var digestDue = emptyList<CalendarItem>()
        var digestKey: String? = null
        if (settings.mangaDigest) {
            val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
            val key = digestKeyFor(today)
            val dueAt = settings.quietHours.deferUntilMs(
                today.atTime(DIGEST_TIME).atZone(zone).toInstant().toEpochMilli(),
                zone,
            )
            val cutoffAt = today.atTime(DIGEST_CUTOFF).atZone(zone)
                .toInstant().toEpochMilli()
            val expectedToday = eligible.filter { item ->
                item.kind == ReleaseKind.MANGA &&
                    item.confidence == PredictionConfidence.STEADY &&
                    item.localDate(zone) == today
            }
            if (key !in notifiedKeys && expectedToday.isNotEmpty()) {
                when {
                    // Past the noon cutoff (or quiet hours deferring
                    // past it): skip today entirely; tomorrow's wake
                    // below keeps the chain alive.
                    nowMs > cutoffAt || dueAt > cutoffAt -> Unit

                    nowMs >= dueAt -> {
                        digestDue = expectedToday
                        digestKey = key
                    }

                    else -> considerWake(dueAt)
                }
            }
            // Tomorrow's digest is always a future wake candidate so
            // the chain survives even when today has nothing due.
            val tomorrowDue = settings.quietHours.deferUntilMs(
                today.plusDays(1).atTime(DIGEST_TIME).atZone(zone)
                    .toInstant().toEpochMilli(),
                zone,
            )
            considerWake(tomorrowDue)
        }

        return ReminderPlan(
            airingDue = airingDue.sortedBy { it.atMs },
            digestDue = digestDue.sortedBy { it.title.lowercase() },
            digestKey = digestKey,
            nextWakeAtMs = nextWake,
        )
    }

    fun digestKeyFor(date: LocalDate): String = "digest:$date"
}
