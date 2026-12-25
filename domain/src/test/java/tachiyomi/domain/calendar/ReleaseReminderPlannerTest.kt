package tachiyomi.domain.calendar

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class ReleaseReminderPlannerTest {

    private val zone: ZoneId = ZoneId.of("Africa/Algiers")
    private val date: LocalDate = LocalDate.of(2026, 12, 25)

    private fun at(time: LocalTime, dayOffset: Long = 0): Long =
        date.plusDays(dayOffset).atTime(time).atZone(zone).toInstant().toEpochMilli()

    private fun anime(
        id: Long = 1L,
        airingAtMs: Long,
        muted: Boolean = false,
        hasProgress: Boolean = true,
        isAdult: Boolean = false,
    ) = CalendarItem(
        kind = ReleaseKind.ANIME,
        workId = id,
        title = "Anime $id",
        coverUrl = null,
        number = 12.0,
        atMs = airingAtMs,
        exact = true,
        confidence = null,
        isAdult = isAdult,
        muted = muted,
        hasProgress = hasProgress,
    )

    private fun manga(
        id: Long = 2L,
        predictedAtMs: Long,
        confidence: PredictionConfidence = PredictionConfidence.STEADY,
        muted: Boolean = false,
    ) = CalendarItem(
        kind = ReleaseKind.MANGA,
        workId = id,
        title = "Manga $id",
        coverUrl = null,
        number = 148.0,
        atMs = predictedAtMs,
        exact = false,
        confidence = confidence,
        isAdult = false,
        muted = muted,
        hasProgress = true,
    )

    private val airingOn = ReminderSettings(airingReminders = true)
    private val digestOn = ReminderSettings(mangaDigest = true)

    @Test
    fun `airing reminder is due inside the one-hour window only`() {
        val item = anime(airingAtMs = at(LocalTime.of(21, 30)))
        val early = ReleaseReminderPlanner.plan(
            listOf(item),
            airingOn,
            emptySet(),
            at(LocalTime.of(19, 0)),
            zone,
        )
        assertTrue(early.airingDue.isEmpty())
        assertEquals(at(LocalTime.of(20, 30)), early.nextWakeAtMs)

        val due = ReleaseReminderPlanner.plan(
            listOf(item),
            airingOn,
            emptySet(),
            at(LocalTime.of(20, 45)),
            zone,
        )
        assertEquals(listOf(item), due.airingDue)

        // Long after broadcast the reminder is missed, not sent late.
        val late = ReleaseReminderPlanner.plan(
            listOf(item),
            airingOn,
            emptySet(),
            at(LocalTime.of(23, 30)),
            zone,
        )
        assertTrue(late.airingDue.isEmpty())
    }

    @Test
    fun `airing reminders need opt-in progress and no mute`() {
        val airing = at(LocalTime.of(21, 30))
        val now = at(LocalTime.of(20, 45))
        val items = listOf(
            anime(id = 1, airingAtMs = airing, muted = true),
            anime(id = 2, airingAtMs = airing, hasProgress = false),
            anime(id = 3, airingAtMs = airing, isAdult = true),
        )
        assertTrue(
            ReleaseReminderPlanner.plan(items, airingOn, emptySet(), now, zone)
                .airingDue.isEmpty(),
        )
        // Opt-in off: nothing, even for a started unmuted work.
        assertTrue(
            ReleaseReminderPlanner.plan(
                listOf(anime(airingAtMs = airing)),
                ReminderSettings(),
                emptySet(),
                now,
                zone,
            ).airingDue.isEmpty(),
        )
        // Adult work reminds only when the tier shows adult content.
        val adultAllowed = airingOn.copy(adultVisible = true)
        assertEquals(
            1,
            ReleaseReminderPlanner.plan(items, adultAllowed, emptySet(), now, zone)
                .airingDue.size,
        )
    }

    @Test
    fun `notified ledger prevents repeats across re-runs`() {
        val item = anime(airingAtMs = at(LocalTime.of(21, 30)))
        val now = at(LocalTime.of(20, 45))
        val first = ReleaseReminderPlanner.plan(listOf(item), airingOn, emptySet(), now, zone)
        val key = first.airingKey(item)
        val second = ReleaseReminderPlanner.plan(listOf(item), airingOn, setOf(key), now, zone)
        assertTrue(second.airingDue.isEmpty())
    }

    @Test
    fun `quiet hours defer a reminder to the window end`() {
        // Airs 08:30, reminder due 07:30 inside 23:00-08:00 quiet.
        val item = anime(airingAtMs = at(LocalTime.of(8, 30)))
        val plan = ReleaseReminderPlanner.plan(
            listOf(item),
            airingOn,
            emptySet(),
            at(LocalTime.of(7, 45)),
            zone,
        )
        assertTrue(plan.airingDue.isEmpty())
        assertEquals(at(LocalTime.of(8, 0)), plan.nextWakeAtMs)

        val afterQuiet = ReleaseReminderPlanner.plan(
            listOf(item),
            airingOn,
            emptySet(),
            at(LocalTime.of(8, 0)),
            zone,
        )
        assertEquals(listOf(item), afterQuiet.airingDue)
    }

    @Test
    fun `digest groups steady manga expected today after nine`() {
        val items = listOf(
            manga(id = 1, predictedAtMs = at(LocalTime.of(0, 0))),
            manga(id = 2, predictedAtMs = at(LocalTime.of(18, 0))),
            manga(
                id = 3,
                predictedAtMs = at(LocalTime.of(0, 0)),
                confidence = PredictionConfidence.IRREGULAR,
            ),
            manga(id = 4, predictedAtMs = at(LocalTime.of(0, 0), dayOffset = 1)),
            manga(id = 5, predictedAtMs = at(LocalTime.of(0, 0)), muted = true),
        )
        val beforeNine = ReleaseReminderPlanner.plan(
            items,
            digestOn,
            emptySet(),
            at(LocalTime.of(8, 30)),
            zone,
        )
        assertTrue(beforeNine.digestDue.isEmpty())
        assertEquals(at(LocalTime.of(9, 0)), beforeNine.nextWakeAtMs)

        val atNine = ReleaseReminderPlanner.plan(
            items,
            digestOn,
            emptySet(),
            at(LocalTime.of(9, 5)),
            zone,
        )
        assertEquals(listOf(1L, 2L), atNine.digestDue.map { it.workId })
        assertEquals("digest:2026-12-25", atNine.digestKey)

        // Same day again: ledger blocks a second digest.
        val repeat = ReleaseReminderPlanner.plan(
            items,
            digestOn,
            setOf("digest:2026-12-25"),
            at(LocalTime.of(10, 0)),
            zone,
        )
        assertTrue(repeat.digestDue.isEmpty())
        assertNull(repeat.digestKey)
    }

    @Test
    fun `quiet hours wrapping midnight contain and defer correctly`() {
        val quiet = QuietHours.DEFAULT
        assertTrue(quiet.contains(23 * 60 + 30))
        assertTrue(quiet.contains(3 * 60))
        assertTrue(!quiet.contains(12 * 60))
        assertTrue(!quiet.contains(8 * 60))
        assertEquals(
            at(LocalTime.of(8, 0), dayOffset = 1),
            quiet.deferUntilMs(at(LocalTime.of(23, 30)), zone),
        )
        assertEquals(
            at(LocalTime.of(12, 0)),
            quiet.deferUntilMs(at(LocalTime.of(12, 0)), zone),
        )
        // Zero-length window disables quiet hours.
        assertTrue(!QuietHours(600, 600).contains(600))
    }

    @Test
    fun `digest never posts after the noon cutoff`() {
        val items = listOf(manga(id = 1, predictedAtMs = at(LocalTime.of(0, 0))))
        // Exactly at the cutoff still posts.
        val atCutoff = ReleaseReminderPlanner.plan(
            items,
            digestOn,
            emptySet(),
            at(LocalTime.of(12, 0)),
            zone,
        )
        assertEquals(listOf(1L), atCutoff.digestDue.map { it.workId })
        // A worker delayed past noon skips the day entirely and
        // wakes for tomorrow's digest instead.
        val late = ReleaseReminderPlanner.plan(
            items,
            digestOn,
            emptySet(),
            at(LocalTime.of(12, 1)),
            zone,
        )
        assertTrue(late.digestDue.isEmpty())
        assertNull(late.digestKey)
        assertEquals(at(LocalTime.of(9, 0), dayOffset = 1), late.nextWakeAtMs)
        val evening = ReleaseReminderPlanner.plan(
            items,
            digestOn,
            emptySet(),
            at(LocalTime.of(20, 0)),
            zone,
        )
        assertTrue(evening.digestDue.isEmpty())
    }

    @Test
    fun `digest deferred by quiet hours past noon is skipped`() {
        // Quiet until 13:00 pushes the 09:00 digest past cutoff.
        val settings = digestOn.copy(quietHours = QuietHours(22 * 60, 13 * 60))
        val items = listOf(manga(id = 1, predictedAtMs = at(LocalTime.of(0, 0))))
        val plan = ReleaseReminderPlanner.plan(
            items,
            settings,
            emptySet(),
            at(LocalTime.of(10, 0)),
            zone,
        )
        assertTrue(plan.digestDue.isEmpty())
        assertNull(plan.digestKey)
    }

    @Test
    fun `adult verdict hides explicit hentai only`() {
        // Explicit tag hides, entry-side or AniList-genre-side.
        assertTrue(
            CalendarAdultVerdict.isAdultHidden(listOf("Action", "Hentai")),
        )
        assertTrue(
            CalendarAdultVerdict.isAdultHidden(
                entryGenres = listOf("Romance"),
                metadataGenres = listOf("Hentai"),
            ),
        )
        assertTrue(CalendarAdultVerdict.isAdultHidden(listOf("Pornographic")))
        // Mature/ecchi/violence/+18 tags stay visible (owner
        // policy): some adult scenes are not hentai.
        assertFalse(
            CalendarAdultVerdict.isAdultHidden(
                listOf("Ecchi", "Mature", "18+", "Smut", "Erotica", "Adult"),
            ),
        )
        assertFalse(
            CalendarAdultVerdict.isAdultHidden(
                entryGenres = listOf("Action"),
                metadataGenres = listOf("Ecchi", "Romance"),
            ),
        )
        // Unknown / absent signals allow: nothing fails closed,
        // AniList isAdult alone and NSFW/MIXED sources are not
        // inputs to the verdict at all.
        // Combination arm: strong tag / confident AniList adult
        // only hides together with an NSFW source.
        assertTrue(
            CalendarAdultVerdict.isAdultHidden(
                entryGenres = listOf("Smut"),
                sourceIsNsfw = true,
            ),
        )
        assertTrue(
            CalendarAdultVerdict.isAdultHidden(
                entryGenres = listOf("Romance"),
                metadataIsAdult = true,
                metadataConfidence = 3,
                sourceIsNsfw = true,
            ),
        )
        assertFalse(
            CalendarAdultVerdict.isAdultHidden(
                entryGenres = listOf("Romance"),
                metadataIsAdult = true,
                metadataConfidence = 3,
                sourceIsNsfw = false,
            ),
        )
        assertFalse(
            CalendarAdultVerdict.isAdultHidden(
                entryGenres = listOf("Smut"),
                sourceIsNsfw = false,
            ),
        )
        assertFalse(CalendarAdultVerdict.isAdultHidden(emptyList()))
        assertFalse(CalendarAdultVerdict.isAdultHidden(null, null))
        assertFalse(CalendarAdultVerdict.isAdultHidden(null))
    }
}
