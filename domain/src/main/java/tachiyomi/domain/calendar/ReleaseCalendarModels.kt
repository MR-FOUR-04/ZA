package tachiyomi.domain.calendar

import tachiyomi.domain.work.AdultPolicy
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
 * AniList's own flag: under the owner policy it never hides a work
 * by itself (mature/ecchi/+18 works stay visible); only an
 * explicit hentai tag in [genres] (AniList's genre list, e.g.
 * "Hentai") or in the entry's own genres hides below ALL. See
 * [CalendarAdultVerdict].
 */
data class AiringEntry(
    val anilistId: Long,
    val episode: Int,
    val airingAtSec: Long,
    val isAdult: Boolean?,
    val genres: List<String> = emptyList(),
)

/**
 * Explicit-hentai verdict for calendar rows and reminders
 * (owner policy 2026-12-25): only literally hentai/pornographic
 * works hide below the ALL tier. Mature themes, ecchi, excess
 * violence, a +18 rating, AniList `isAdult=true` alone, an
 * NSFW/MIXED/unknown source extension and unknown verdicts all
 * stay visible — nothing here fails closed. Signals: an explicit
 * hentai tag on the entry itself or in AniList's genre list for
 * the exact AniList id, plus [AdultPolicy]'s combination arm
 * (confident AniList isAdult, or a strong entry tag such as
 * adult/smut/erotica/r18, together with an NSFW source).
 */
object CalendarAdultVerdict {

    fun isAdultHidden(
        entryGenres: Collection<String>?,
        metadataGenres: Collection<String>? = null,
        metadataIsAdult: Boolean = false,
        metadataConfidence: Int = 0,
        sourceIsNsfw: Boolean = false,
    ): Boolean = AdultPolicy.hasExplicitTag(entryGenres) ||
        // AniList genres here come from the exact tracked id,
        // so an explicit tag there is identity-grade evidence.
        AdultPolicy.hasExplicitTag(metadataGenres) ||
        AdultPolicy.isExplicitHentai(
            entryGenres = entryGenres,
            metadataGenres = metadataGenres,
            metadataIsAdult = metadataIsAdult,
            metadataConfidence = metadataConfidence,
            sourceIsNsfw = sourceIsNsfw,
        )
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
     * Explicit hentai only ([CalendarAdultVerdict]): hidden below
     * the ALL tier and title-masked in notifications. Mature/+18
     * works carry false and stay visible.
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
