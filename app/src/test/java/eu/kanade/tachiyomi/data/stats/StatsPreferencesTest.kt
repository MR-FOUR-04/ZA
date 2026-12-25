package eu.kanade.tachiyomi.data.stats

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.InMemoryPreferenceStore
import tachiyomi.domain.stats.VerseStatsLogic
import java.time.DayOfWeek
import java.time.LocalDate

class StatsPreferencesTest {

    private fun preferencesWithReportDay(day: DayOfWeek) = StatsPreferences(
        InMemoryPreferenceStore(
            sequenceOf(
                InMemoryPreferenceStore.InMemoryPreference(
                    "pref_verse_weekly_report_day",
                    day.value,
                    DayOfWeek.MONDAY.value,
                ),
            ),
        ),
    )

    @Test
    fun `week starts on report day by default monday`() {
        val preferences = StatsPreferences(InMemoryPreferenceStore())
        preferences.reportDayOfWeek() shouldBe DayOfWeek.MONDAY
        preferences.weekStartDay() shouldBe DayOfWeek.MONDAY
        // Monday 2026-12-28 report covers previous Mon-Sun.
        val (start, end) = VerseStatsLogic.reportWeekRange(
            LocalDate.of(2026, 12, 28),
            preferences.weekStartDay(),
        )
        start shouldBe LocalDate.of(2026, 12, 21)
        end shouldBe LocalDate.of(2026, 12, 27)
    }

    @Test
    fun `changing report day rewires week start`() {
        val thursday = preferencesWithReportDay(DayOfWeek.THURSDAY)
        thursday.weekStartDay() shouldBe DayOfWeek.THURSDAY
        val (thuStart, thuEnd) = VerseStatsLogic.reportWeekRange(
            LocalDate.of(2026, 12, 24),
            thursday.weekStartDay(),
        )
        thuStart shouldBe LocalDate.of(2026, 12, 17)
        thuEnd shouldBe LocalDate.of(2026, 12, 23)

        val friday = preferencesWithReportDay(DayOfWeek.FRIDAY)
        friday.weekStartDay() shouldBe DayOfWeek.FRIDAY
        val (friStart, friEnd) = VerseStatsLogic.reportWeekRange(
            LocalDate.of(2026, 12, 25),
            friday.weekStartDay(),
        )
        friStart shouldBe LocalDate.of(2026, 12, 18)
        friEnd shouldBe LocalDate.of(2026, 12, 24)
    }
}
