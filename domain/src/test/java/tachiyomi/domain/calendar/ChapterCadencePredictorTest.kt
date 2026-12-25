package tachiyomi.domain.calendar

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ChapterCadencePredictorTest {

    private val day = 24L * 60 * 60 * 1000
    private val start = 1_700_000_000_000L

    private fun weekly(count: Int, gapDays: Long = 7): List<ChapterStamp> =
        (1..count).map { ChapterStamp(it.toDouble(), start + (it - 1) * gapDays * day) }

    @Test
    fun `steady weekly series predicts one median gap after the last chapter`() {
        val chapters = weekly(10)
        val now = chapters.last().dateUploadMs + 2 * day
        val prediction = ChapterCadencePredictor.predict(chapters, now)
        assertEquals(PredictionConfidence.STEADY, prediction.confidence)
        assertEquals(chapters.last().dateUploadMs + 7 * day, prediction.predictedAtMs)
        assertEquals(11.0, prediction.nextChapterNumber)
        assertEquals(0L, prediction.overdueDays)
    }

    @Test
    fun `one hiatus does not drag the median like a mean would`() {
        // Weekly, one 5-week break in the middle, weekly again.
        val stamps = mutableListOf<ChapterStamp>()
        var date = start
        for (number in 1..12) {
            stamps += ChapterStamp(number.toDouble(), date)
            date += if (number == 6) 35 * day else 7 * day
        }
        val now = stamps.last().dateUploadMs + day
        val prediction = ChapterCadencePredictor.predict(stamps, now)
        assertEquals(7 * day, prediction.medianGapMs)
        assertEquals(stamps.last().dateUploadMs + 7 * day, prediction.predictedAtMs)
    }

    @Test
    fun `scanlator duplicates collapse to the earliest date per number`() {
        val chapters = weekly(8) + weekly(8).map {
            it.copy(dateUploadMs = it.dateUploadMs + 2 * day)
        }
        val now = start + 7 * 7 * day + day
        val prediction = ChapterCadencePredictor.predict(chapters, now)
        assertEquals(PredictionConfidence.STEADY, prediction.confidence)
        assertEquals(7 * day, prediction.medianGapMs)
    }

    @Test
    fun `bulk identical timestamps are not a cadence`() {
        val chapters = (1..20).map { ChapterStamp(it.toDouble(), start) }
        val prediction = ChapterCadencePredictor.predict(chapters, start + day)
        assertEquals(PredictionConfidence.INSUFFICIENT, prediction.confidence)
        assertNull(prediction.predictedAtMs)
    }

    @Test
    fun `fewer than three dated chapters cannot predict`() {
        val prediction = ChapterCadencePredictor.predict(weekly(2), start + 30 * day)
        assertEquals(PredictionConfidence.INSUFFICIENT, prediction.confidence)
        assertNull(prediction.predictedAtMs)
        // Unrecognized numbers and undated chapters do not count.
        val dirty = weekly(2) + ChapterStamp(-1.0, start) + ChapterStamp(3.0, 0L)
        assertEquals(
            PredictionConfidence.INSUFFICIENT,
            ChapterCadencePredictor.predict(dirty, start + 30 * day).confidence,
        )
    }

    @Test
    fun `missing chapter numbers divide the gap by the steps spanned`() {
        // Chapters 1, 3, 5, 7 every 14 days: a 7-day cadence.
        val chapters = listOf(1.0, 3.0, 5.0, 7.0).mapIndexed { index, number ->
            ChapterStamp(number, start + index * 14 * day)
        }
        val now = chapters.last().dateUploadMs + day
        val prediction = ChapterCadencePredictor.predict(chapters, now)
        assertEquals(7 * day, prediction.medianGapMs)
        assertEquals(8.0, prediction.nextChapterNumber)
    }

    @Test
    fun `fractional chapters count as half steps`() {
        val chapters = listOf(
            ChapterStamp(10.0, start),
            ChapterStamp(10.5, start + 3 * day + day / 2),
            ChapterStamp(11.0, start + 7 * day),
            ChapterStamp(12.0, start + 14 * day),
        )
        val prediction = ChapterCadencePredictor.predict(
            chapters,
            chapters.last().dateUploadMs + day,
        )
        assertEquals(7 * day, prediction.medianGapMs)
        assertEquals(13.0, prediction.nextChapterNumber)
    }

    @Test
    fun `irregular cadence is labelled irregular`() {
        val gaps = listOf(3L, 20L, 4L, 25L, 3L, 18L, 5L, 22L)
        var date = start
        val chapters = mutableListOf(ChapterStamp(1.0, date))
        gaps.forEachIndexed { index, gap ->
            date += gap * day
            chapters += ChapterStamp((index + 2).toDouble(), date)
        }
        val prediction = ChapterCadencePredictor.predict(
            chapters,
            chapters.last().dateUploadMs + day,
        )
        assertEquals(PredictionConfidence.IRREGULAR, prediction.confidence)
        assertTrue(prediction.predictedAtMs != null)
    }

    @Test
    fun `overdue prediction keeps its date and reports the delay`() {
        val chapters = weekly(10)
        val predicted = chapters.last().dateUploadMs + 7 * day
        val prediction = ChapterCadencePredictor.predict(chapters, predicted + 3 * day)
        assertEquals(PredictionConfidence.STEADY, prediction.confidence)
        assertEquals(predicted, prediction.predictedAtMs)
        assertEquals(3L, prediction.overdueDays)
    }

    @Test
    fun `long silence means on break with no date`() {
        val chapters = weekly(10)
        val now = chapters.last().dateUploadMs + 30 * day
        val prediction = ChapterCadencePredictor.predict(chapters, now)
        assertEquals(PredictionConfidence.ON_BREAK, prediction.confidence)
        assertNull(prediction.predictedAtMs)
        assertEquals(11.0, prediction.nextChapterNumber)
    }
}
