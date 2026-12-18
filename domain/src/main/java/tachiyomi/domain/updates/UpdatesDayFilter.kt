package tachiyomi.domain.updates

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Day buckets for the Updates calendar filter. Pure and testable; the
 * updates list itself stays grouped by day underneath.
 */
enum class UpdatesDayFilter {
    ALL,
    TODAY,
    YESTERDAY,
    THIS_WEEK,
    ;

    fun matches(dateFetchMs: Long, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Boolean {
        if (this == ALL) return true
        val date = Instant.ofEpochMilli(dateFetchMs).atZone(zone).toLocalDate()
        return when (this) {
            ALL -> true
            TODAY -> date == today
            YESTERDAY -> date == today.minusDays(1)
            THIS_WEEK -> !date.isBefore(today.minusDays(6)) && !date.isAfter(today)
        }
    }
}
