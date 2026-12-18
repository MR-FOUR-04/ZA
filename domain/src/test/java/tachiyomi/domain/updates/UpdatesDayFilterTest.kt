package tachiyomi.domain.updates

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.ZoneId

class UpdatesDayFilterTest {

    private val zone: ZoneId = ZoneId.of("Africa/Algiers")
    private val today: LocalDate = LocalDate.of(2026, 12, 18)

    private fun ms(date: LocalDate): Long =
        date.atStartOfDay(zone).toInstant().toEpochMilli() + 60_000

    @Test
    fun `all matches everything`() {
        UpdatesDayFilter.ALL.matches(ms(today.minusDays(90)), today, zone) shouldBe true
    }

    @Test
    fun `today and yesterday buckets`() {
        UpdatesDayFilter.TODAY.matches(ms(today), today, zone) shouldBe true
        UpdatesDayFilter.TODAY.matches(ms(today.minusDays(1)), today, zone) shouldBe false
        UpdatesDayFilter.YESTERDAY.matches(ms(today.minusDays(1)), today, zone) shouldBe true
        UpdatesDayFilter.YESTERDAY.matches(ms(today), today, zone) shouldBe false
    }

    @Test
    fun `this week covers seven days ending today`() {
        UpdatesDayFilter.THIS_WEEK.matches(ms(today.minusDays(6)), today, zone) shouldBe true
        UpdatesDayFilter.THIS_WEEK.matches(ms(today.minusDays(7)), today, zone) shouldBe false
        UpdatesDayFilter.THIS_WEEK.matches(ms(today.plusDays(1)), today, zone) shouldBe false
    }
}
