package tachiyomi.domain.calendar

import mihon.domain.extension.manga.model.MangaContentWarning
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Whether a calendar entry is an anime episode or a manga chapter. */
enum class ReleaseKind {
    ANIME,
    MANGA,
}

/**
 * How much a manga release prediction can be trusted. Anime entries
 * never carry a confidence: their airing time is an exact AniList
 * timestamp, and the UI must never blur the two qualities.
 */
enum class PredictionConfidence {
    /** Regular cadence: most recent gaps sit near the median. */
    STEADY,

    /** A date is estimated, but the cadence jumps around. */
    IRREGULAR,

    /** No recent chapter for far longer than the usual gap. No date. */
    ON_BREAK,

    /** Not enough dated history to estimate anything. No date. */
    INSUFFICIENT,
}

/** One dated chapter observation feeding [ChapterCadencePredictor]. */
data class ChapterStamp(
    val number: Double,
    val dateUploadMs: Long,
)

/**
 * Result of predicting a manga's next chapter. [predictedAtMs] is
 * only set for [PredictionConfidence.STEADY] and
 * [PredictionConfidence.IRREGULAR]; it is an estimate and must be
 * labelled "expected" wherever it is shown. An overdue prediction
 * keeps its original date (never rolled forward week after week,
 * which would manufacture false confidence) until it is so late
 * that the work moves to [PredictionConfidence.ON_BREAK].
 */
data class MangaPrediction(
    val confidence: PredictionConfidence,
    val predictedAtMs: Long?,
    val nextChapterNumber: Double?,
    val lastChapterNumber: Double?,
    val medianGapMs: Long?,
    val overdueDays: Long,
)

/**
 * One future episode from AniList's airing schedule. [isAdult] is
 * nullable on purpose: AniList may omit it, and "unknown" must not
 * silently read as "safe" (see [CalendarAdultVerdict]).
 */
data class AiringEntry(
    val anilistId: Long,
    val episode: Int,
    val airingAtSec: Long,
    val isAdult: Boolean?,
)

/**
 * Fail-closed adult verdict for calendar rows and reminders.
 *
 * A work is hidden below the ALL content tier when any signal says
 * adult (explicit genre tag, NSFW-declared source extension, or
 * AniList `isAdult=true`) OR when no signal can prove it is not:
 * AniList verdict missing, no genre verdict, and the source
 * extension unknown (uninstalled, unloaded, or undeclared). Only a
 * known non-adult verdict passes: AniList `isAdult=false`, or a
 * source from an installed SAFE extension (or the local source)
 * with no adult genre tag. A MIXED extension proves nothing about
 * this particular work, so it stays unknown and fails closed.
 * Mirrors the reader panel gate's signals.
 */
object CalendarAdultVerdict {

    /**
     * Extension warning as a source verdict: only SAFE proves a
     * source non-adult and only NSFW proves it adult. MIXED (the
     * extension carries both) and a missing warning are unknown.
     */
    fun sourceNsfw(warning: MangaContentWarning?): Boolean? = when (warning) {
        MangaContentWarning.SAFE -> false
        MangaContentWarning.NSFW -> true
        MangaContentWarning.MIXED, null -> null
    }

    /**
     * @param genreAdult explicit adult genre tag on the work.
     * @param sourceNsfw true = NSFW extension, false = installed
     *   SAFE (or local) source, null = MIXED or extension unknown.
     * @param anilistAdult AniList verdict, null when absent/unknown
     *   (always null for manga, which has no AniList fetch here).
     */
    fun isAdultHidden(
        genreAdult: Boolean,
        sourceNsfw: Boolean?,
        anilistAdult: Boolean? = null,
    ): Boolean = when {
        genreAdult || sourceNsfw == true || anilistAdult == true -> true

        anilistAdult == false -> false

        sourceNsfw == false -> false

        // Nothing proves this work is not adult: fail closed.
        else -> true
    }
}

/**
 * One row of the release calendar, unified across anime and manga.
 * [exact] is true only for AniList airing times; manga rows are
 * predictions and carry a [confidence]. Chapter/episode titles and
 * source names are deliberately absent: nothing here may leak into
 * a notification as a spoiler or a source advertisement.
 */
data class CalendarItem(
    val kind: ReleaseKind,
    val workId: Long,
    val title: String,
    val coverUrl: String?,
    /** Episode number for anime, expected chapter number for manga. */
    val number: Double?,
    val atMs: Long,
    val exact: Boolean,
    val confidence: PredictionConfidence?,
    /**
     * Adult or adult-unknown (fail-closed, [CalendarAdultVerdict]):
     * hidden below the ALL tier and title-masked in notifications.
     */
    val isAdult: Boolean,
    val muted: Boolean,
    /** Anime only: the user has actually started this work. */
    val hasProgress: Boolean,
    val overdueDays: Long = 0L,
) {
    /** Stable identity for muting and the notification dedupe ledger. */
    val workKey: String get() = "${kind.name.lowercase()}:$workId"

    fun localDate(zone: ZoneId): LocalDate =
        Instant.ofEpochMilli(atMs).atZone(zone).toLocalDate()
}

/**
 * Quiet-hours window in local minutes-of-day. The window may wrap
 * past midnight (the default 23:00-08:00 does). A zero-length
 * window (start == end) disables quiet hours entirely.
 */
data class QuietHours(
    val startMinute: Int,
    val endMinute: Int,
) {
    val enabled: Boolean get() = startMinute != endMinute

    fun contains(minuteOfDay: Int): Boolean {
        if (!enabled) return false
        val minute = minuteOfDay.mod(MINUTES_PER_DAY)
        return if (startMinute < endMinute) {
            minute in startMinute until endMinute
        } else {
            minute >= startMinute || minute < endMinute
        }
    }

    fun contains(atMs: Long, zone: ZoneId): Boolean {
        val time = Instant.ofEpochMilli(atMs).atZone(zone).toLocalTime()
        return contains(time.hour * 60 + time.minute)
    }

    /**
     * The first instant at or after [atMs] that is outside quiet
     * hours. Reminders due inside the window defer to its end
     * instead of waking the user.
     */
    fun deferUntilMs(atMs: Long, zone: ZoneId): Long {
        if (!contains(atMs, zone)) return atMs
        val zoned = Instant.ofEpochMilli(atMs).atZone(zone)
        val endTime = LocalTime.of(endMinute / 60, endMinute % 60)
        var candidate = zoned.toLocalDate().atTime(endTime).atZone(zone)
        if (!candidate.isAfter(zoned)) {
            candidate = candidate.plusDays(1)
        }
        return candidate.toInstant().toEpochMilli()
    }

    companion object {
        const val MINUTES_PER_DAY = 24 * 60
        val DEFAULT = QuietHours(startMinute = 23 * 60, endMinute = 8 * 60)
    }
}
