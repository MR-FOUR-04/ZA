package tachiyomi.domain.ai

import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.ZoneId
import java.util.Locale

class VerseAiParserTest {

    @Test
    fun `parseMessageSegments interleaves text and validated cards and strips unknown markers`() {
        val cards = listOf(
            VerseAiCardRef(id = "m:1", title = "Solo Leveling", type = "manhwa"),
            VerseAiCardRef(id = "m:2", title = "Omniscient Reader", type = "manhwa"),
        )
        val reply = """
            Here are two picks:

            [[CARD:m:1]]
            First synopsis here.

            [[CARD:hallucinated:99]]
            [[CARD:m:2]]
            Second synopsis here.
        """.trimIndent()

        val segments = VerseAiParser.parseMessageSegments(reply, cards)
        segments shouldHaveSize 5
        (segments[0] as VerseAiSegment.Text).content shouldBe "Here are two picks:"
        (segments[1] as VerseAiSegment.Card).card.id shouldBe "m:1"
        (segments[2] as VerseAiSegment.Text).content shouldBe "First synopsis here."
        (segments[3] as VerseAiSegment.Card).card.id shouldBe "m:2"
        (segments[4] as VerseAiSegment.Text).content shouldBe "Second synopsis here."
    }

    @Test
    fun `parseMessageSegments parses SEARCH picks for direct in-app search`() {
        val reply = """
            Great Chinese manhua picks:

            [[SEARCH:Martial Peak]]
            Classic cultivation adventure.

            [[SEARCH:Magic Emperor]]
            Smart, ruthless protagonist.
        """.trimIndent()

        val segments = VerseAiParser.parseMessageSegments(reply, emptyList())
        segments shouldHaveSize 5
        (segments[1] as VerseAiSegment.SearchPick).title shouldBe "Martial Peak"
        (segments[3] as VerseAiSegment.SearchPick).title shouldBe "Magic Emperor"
    }

    @Test
    fun `detectRecommendationIntent distinguishes media requests from general chat`() {
        VerseAiParser.detectRecommendationIntent("رشحلي مانهوا أكشن قوية") shouldBe true
        VerseAiParser.detectRecommendationIntent("Recommend a dark fantasy anime") shouldBe true
        VerseAiParser.detectRecommendationIntent("ولحين", listOf("اريد بعض ترشيحات للمانهوا صينية")) shouldBe true
        VerseAiParser.detectRecommendationIntent("How do I make Algerian couscous?") shouldBe false
        VerseAiParser.detectRecommendationIntent("Explain photosynthesis simply") shouldBe false
    }

    @Test
    fun `rankCandidates deduplicates, scores query matches first, and caps at limit`() {
        val candidates = listOf(
            VerseAiCandidate(id = "1", title = "Horimiya", type = "manga", genres = listOf("Romance")),
            VerseAiCandidate(id = "2", title = "Solo Leveling", type = "manhwa", genres = listOf("Action", "Fantasy")),
            VerseAiCandidate(id = "3", title = "Solo Leveling", type = "manhwa", genres = listOf("Action")),
            VerseAiCandidate(id = "4", title = "Monster", type = "anime", genres = listOf("Thriller")),
        )
        val ranked = VerseAiParser.rankCandidates("action manhwa", candidates, limit = 2)
        ranked shouldHaveSize 2
        ranked.first().id shouldBe "2"
    }

    @Test
    fun `formatResetTimeLocal converts UTC midnight to user timezone`() {
        // 2026-12-23T00:00:00Z = 01:00 in Africa/Algiers (UTC+1)
        val utcMidnight = 1798070400000L
        val formatted = VerseAiParser.formatResetTimeLocal(
            resetAtEpochMs = utcMidnight,
            zoneId = ZoneId.of("Africa/Algiers"),
            locale = Locale.US,
        )
        formatted.contains("1:00") shouldBe true
    }
}
