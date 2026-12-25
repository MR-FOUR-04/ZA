package tachiyomi.domain.calendar

import kotlin.math.abs
import kotlin.math.floor

/**
 * Predicts a manga/manhwa's next chapter from the work's own
 * recent release cadence on the user's source (translation lag
 * included, which is exactly "when will I see it").
 *
 * The median gap is used, not the mean: one hiatus drags a mean
 * far into the future, while the median keeps describing the
 * normal rhythm. Every guard here exists because real source data
 * is dirty: duplicate numbers from several scanlators, bulk
 * identical upload stamps, fractional chapters, missing numbers.
 */
object ChapterCadencePredictor {

    /** Fewer dated chapters than this cannot support a prediction. */
    const val MIN_CHAPTERS = 3

    /** Only the most recent gaps describe the current cadence. */
    const val MAX_GAPS = 8

    /** Gaps within this fraction of the median count as regular. */
    const val STEADY_TOLERANCE = 0.25

    /** Share of regular gaps needed for a STEADY verdict. */
    const val STEADY_SHARE = 0.75

    /** Silence beyond this multiple of the median means on break. */
    const val BREAK_MULTIPLE = 2.5

    private const val DAY_MS = 24L * 60 * 60 * 1000

    fun predict(chapters: List<ChapterStamp>, nowMs: Long): MangaPrediction {
        // Recognized numbers with a real upload date only.
        val dated = chapters.filter { it.number >= 0.0 && it.dateUploadMs > 0L }
        if (dated.size < MIN_CHAPTERS) return insufficient(dated)

        // Scanlator duplicates: one entry per chapter number,
        // keeping the earliest date anyone published it.
        val byNumber = dated
            .groupBy { it.number }
            .map { (number, stamps) -> ChapterStamp(number, stamps.minOf { it.dateUploadMs }) }
            .sortedBy { it.number }
        if (byNumber.size < MIN_CHAPTERS) return insufficient(byNumber)

        // Sources that stamp every chapter with the fetch date
        // produce bulk identical timestamps and zero-length gaps.
        // That is not a cadence; refuse to invent one.
        val identicalGroups = byNumber.groupBy { it.dateUploadMs }.values
        if (identicalGroups.any { it.size >= MIN_CHAPTERS }) return insufficient(byNumber)

        // Gaps between consecutive numbered chapters. A jump in
        // numbering (missing chapters) still spans real time, so
        // the gap is divided by the number of chapter steps: a
        // 14-day gap over chapters 10 -> 12 is a 7-day cadence.
        // Fractional chapters (10.5) count as half steps.
        val gaps = mutableListOf<Long>()
        for (i in 1 until byNumber.size) {
            val steps = byNumber[i].number - byNumber[i - 1].number
            val elapsed = byNumber[i].dateUploadMs - byNumber[i - 1].dateUploadMs
            if (steps <= 0.0 || elapsed <= 0L) continue
            gaps += (elapsed / steps).toLong()
        }
        if (gaps.size < MIN_CHAPTERS - 1) return insufficient(byNumber)

        val recentGaps = gaps.takeLast(MAX_GAPS)
        val median = median(recentGaps)
        if (median <= 0L) return insufficient(byNumber)

        val last = byNumber.last()
        val silence = nowMs - last.dateUploadMs
        val nextNumber = nextChapterNumber(last.number)

        // Already silent far beyond the usual rhythm: on break,
        // and no date is shown. This also caps how long an
        // overdue prediction can linger before it is withdrawn.
        if (silence > median * BREAK_MULTIPLE) {
            return MangaPrediction(
                confidence = PredictionConfidence.ON_BREAK,
                predictedAtMs = null,
                nextChapterNumber = nextNumber,
                lastChapterNumber = last.number,
                medianGapMs = median,
                overdueDays = overdueDays(last.dateUploadMs + median, nowMs),
            )
        }

        val regular = recentGaps.count { gap ->
            abs(gap - median) <= median * STEADY_TOLERANCE
        }
        val steady = regular.toDouble() / recentGaps.size >= STEADY_SHARE
        val predictedAt = last.dateUploadMs + median
        return MangaPrediction(
            confidence = if (steady) {
                PredictionConfidence.STEADY
            } else {
                PredictionConfidence.IRREGULAR
            },
            // Overdue predictions keep their original date. The
            // caller labels them overdue; rolling the date forward
            // every week would pretend we know something we don't.
            predictedAtMs = predictedAt,
            nextChapterNumber = nextNumber,
            lastChapterNumber = last.number,
            medianGapMs = median,
            overdueDays = overdueDays(predictedAt, nowMs),
        )
    }

    private fun insufficient(known: List<ChapterStamp>): MangaPrediction {
        val last = known.maxByOrNull { it.number }
        return MangaPrediction(
            confidence = PredictionConfidence.INSUFFICIENT,
            predictedAtMs = null,
            nextChapterNumber = last?.let { nextChapterNumber(it.number) },
            lastChapterNumber = last?.number,
            medianGapMs = null,
            overdueDays = 0L,
        )
    }

    /** Next whole chapter after [last] (10.5 -> 11, 10 -> 11). */
    private fun nextChapterNumber(last: Double): Double = floor(last) + 1.0

    private fun overdueDays(predictedAtMs: Long, nowMs: Long): Long =
        if (nowMs > predictedAtMs) (nowMs - predictedAtMs) / DAY_MS else 0L

    private fun median(values: List<Long>): Long {
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) {
            sorted[mid]
        } else {
            (sorted[mid - 1] + sorted[mid]) / 2
        }
    }
}
