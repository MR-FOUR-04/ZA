package tachiyomi.domain.ai

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class VerseRecapLogicTest {

    private fun ref(number: Double, title: String = "Chapter $number", read: Boolean = false) =
        VerseRecapChapterRef(number = number, title = title, read = read)

    @Test
    fun `progress boundary is highest read chapter, opened chapter does not count`() {
        val chapters = listOf(
            ref(1.0, read = true),
            ref(2.0, read = true),
            VerseRecapChapterRef(number = 3.0, title = "Three", read = false, lastPageRead = 40),
            ref(4.0),
        )
        VerseRecapLogic.progressBoundary(chapters) shouldBe 2.0
        VerseRecapLogic.readCount(chapters) shouldBe 2
    }

    @Test
    fun `fractional specials anchor boundaries and format with western digits`() {
        val chapters = listOf(ref(10.0, read = true), ref(10.5, read = true), ref(11.0))
        VerseRecapLogic.progressBoundary(chapters) shouldBe 10.5
        VerseRecapLogic.formatBoundary(10.5) shouldBe "10.5"
        VerseRecapLogic.formatBoundary(12.0) shouldBe "12"
        VerseRecapLogic.formatBoundary(10.25) shouldBe "10.25"
    }

    @Test
    fun `clamp snaps down across numbering gaps, never up into a spoiler`() {
        val chapters = listOf(ref(10.0), ref(11.0), ref(13.0), ref(14.0))
        VerseRecapLogic.clampBoundary(12.0, chapters) shouldBe 11.0
        VerseRecapLogic.clampBoundary(13.0, chapters) shouldBe 13.0
        VerseRecapLogic.clampBoundary(99.0, chapters) shouldBe 14.0
        // Below the first chapter: no safe boundary, never snap UP to 10.
        VerseRecapLogic.clampBoundary(1.0, chapters) shouldBe null
        VerseRecapLogic.clampBoundary(9.9, chapters) shouldBe null
    }

    @Test
    fun `step walks existing chapters only`() {
        val chapters = listOf(ref(1.0), ref(2.0), ref(2.5), ref(4.0))
        VerseRecapLogic.stepBoundary(2.0, chapters, direction = 1) shouldBe 2.5
        VerseRecapLogic.stepBoundary(2.5, chapters, direction = 1) shouldBe 4.0
        VerseRecapLogic.stepBoundary(4.0, chapters, direction = 1) shouldBe null
        VerseRecapLogic.stepBoundary(2.5, chapters, direction = -1) shouldBe 2.0
        VerseRecapLogic.stepBoundary(1.0, chapters, direction = -1) shouldBe null
    }

    @Test
    fun `reader boundary is previous chapter, first chapter has none`() {
        val chapters = listOf(ref(1.0, read = true), ref(2.0, read = true), ref(3.0))
        VerseRecapLogic.boundaryBeforeChapter(chapters, 3.0) shouldBe 2.0
        VerseRecapLogic.boundaryBeforeChapter(chapters, 1.0) shouldBe null
        // Even with furthest progress far ahead, first chapter = none:
        // reader entry must never fall through to progress.
        val rereading = listOf(ref(1.0), ref(2.0, read = true), ref(50.0, read = true))
        VerseRecapLogic.boundaryBeforeChapter(rereading, 1.0) shouldBe null
        VerseRecapLogic.boundaryBeforeChapter(rereading, -1.0) shouldBe null
        // Anime episodes use the same math with episode numbering.
        val episodes = listOf(ref(11.0, read = true), ref(12.0))
        VerseRecapLogic.boundaryBeforeChapter(episodes, 12.0) shouldBe 11.0
    }

    @Test
    fun `raising above progress needs confirm, lowering never does`() {
        VerseRecapLogic.needsSpoilerConfirm(boundary = 15.0, progress = 12.0) shouldBe true
        VerseRecapLogic.needsSpoilerConfirm(boundary = 12.0, progress = 12.0) shouldBe false
        VerseRecapLogic.needsSpoilerConfirm(boundary = 5.0, progress = 12.0) shouldBe false
        VerseRecapLogic.needsSpoilerConfirm(boundary = 15.0, progress = null) shouldBe false
    }

    @Test
    fun `chapter titles never cross the boundary and dedupe scanlators`() {
        val chapters = listOf(
            ref(1.0, "Awakening"),
            ref(2.0, "The Gate"),
            ref(2.0, "Gate (alt scan)"),
            ref(2.5, "Side story"),
            ref(3.0, "The betrayal nobody saw coming"),
            VerseRecapChapterRef(number = -1.0, title = "Unnumbered future", read = false),
        )
        val titles = VerseRecapLogic.filterChapterTitles(chapters, boundary = 2.5)
        titles.map { it.n } shouldBe listOf(1.0, 2.0, 2.5)
        titles[1].title shouldBe "The Gate"
    }

    @Test
    fun `chapter title cap keeps most recent 300 below boundary`() {
        val chapters = (1..400).map { ref(it.toDouble(), "Title $it") }
        val titles = VerseRecapLogic.filterChapterTitles(chapters, boundary = 400.0)
        titles shouldHaveSize 300
        titles.first().n shouldBe 101.0
        titles.last().n shouldBe 400.0
    }

    @Test
    fun `dialogue caps per chapter and total, recent chapters win, future dropped`() {
        val entries = listOf(
            VerseRecapDialogue(chapter = 1.0, text = "a ".repeat(5_000)),
            VerseRecapDialogue(chapter = 2.0, text = "hello world ".repeat(100)),
            VerseRecapDialogue(chapter = 9.0, text = "future spoiler"),
        )
        val capped = VerseRecapLogic.capDialogue(
            entries,
            boundary = 2.0,
            perChapterCap = 6_000,
            totalCap = 7_000,
        )
        capped.map { it.chapter } shouldBe listOf(1.0, 2.0)
        capped.all { it.text.length <= 6_000 } shouldBe true
        (capped.sumOf { it.text.length } <= 7_000) shouldBe true
        capped.none { it.text.contains("spoiler") } shouldBe true
    }

    @Test
    fun `dialogue merges duplicate chapters and respects chapter count cap`() {
        val entries = (1..50).map { VerseRecapDialogue(it.toDouble(), "line $it") } +
            VerseRecapDialogue(chapter = 50.0, text = "extra line")
        val capped = VerseRecapLogic.capDialogue(entries, boundary = 50.0)
        capped shouldHaveSize VerseRecapLogic.MAX_DIALOGUE_CHAPTERS
        capped.last().chapter shouldBe 50.0
        capped.last().text.contains("extra line") shouldBe true
        capped.first().chapter shouldBe 11.0
    }

    @Test
    fun `synopsis is first paragraph only, capped at 600`() {
        val synopsis = "A weak hunter gains a system.\n\n" +
            "Later arcs reveal everything. ".repeat(80)
        VerseRecapLogic.capSynopsis(synopsis) shouldBe "A weak hunter gains a system."
        val longFirst = "Premise sentence. ".repeat(80) + "\n\nSpoiler paragraph."
        val capped = VerseRecapLogic.capSynopsis(longFirst)!!
        (capped.length <= 600) shouldBe true
        capped.contains("Spoiler") shouldBe false
        VerseRecapLogic.capSynopsis("  ") shouldBe null
        VerseRecapLogic.capSynopsis(null) shouldBe null
    }

    @Test
    fun `characters keep main and supporting only, deduped, main first`() {
        val characters = listOf(
            VerseRecapCharacter("Sidekick", "SUPPORTING"),
            VerseRecapCharacter("Hero", "MAIN"),
            VerseRecapCharacter("hero", "MAIN"),
            VerseRecapCharacter("Secret final boss", "BACKGROUND"),
            VerseRecapCharacter("Mystery", ""),
            VerseRecapCharacter("", "MAIN"),
        )
        val filtered = VerseRecapLogic.filterCharacters(characters)
        filtered.map { it.name } shouldBe listOf("Hero", "Sidekick")
    }

    @Test
    fun `evidenced names need evidence, metadata role alone never suffices`() {
        val names = VerseRecapLogic.evidencedNames(
            recapNames = listOf("Hero", "Mentor"),
            candidateNames = listOf("Hero", "Sung Jinwoo", "Secret Rival"),
            evidenceText = "Jinwoo entered the gate. The Hero watched.",
        )
        // Hero is in the characters list; Jinwoo is a distinctive
        // token unique to one candidate. Mentor is a recap-only name
        // with no evidence and no characters-list entry: not trusted.
        // Secret Rival is metadata-only: never suggested.
        names shouldBe listOf("Hero", "Sung Jinwoo")
        VerseRecapLogic.evidencedNames(
            recapNames = emptyList(),
            candidateNames = listOf("Secret Rival"),
            evidenceText = "",
        ).shouldBeEmpty()
        // Recap name evidenced by full-name mention qualifies even
        // when absent from the characters list.
        VerseRecapLogic.evidencedNames(
            recapNames = listOf("Old Mentor"),
            candidateNames = emptyList(),
            evidenceText = "Old Mentor smiled.",
        ) shouldBe listOf("Old Mentor")
    }

    @Test
    fun `name token evidence must be distinctive and unique`() {
        // Shared given-name token evidences neither bearer.
        VerseRecapLogic.evidencedNames(
            recapNames = emptyList(),
            candidateNames = listOf("Kim Jinwoo", "Park Jinwoo"),
            evidenceText = "Jinwoo entered the gate.",
        ).shouldBeEmpty()
        // Shared surname mention likewise evidences nobody.
        VerseRecapLogic.evidencedNames(
            recapNames = emptyList(),
            candidateNames = listOf("Sung Jinwoo", "Sung Ilhwan"),
            evidenceText = "Sung appeared.",
        ).shouldBeEmpty()
        // Unique surname token counts.
        VerseRecapLogic.evidencedNames(
            recapNames = emptyList(),
            candidateNames = listOf("Sung Jinwoo", "Cha Haein"),
            evidenceText = "Sung appeared.",
        ) shouldBe listOf("Sung Jinwoo")
        // Common words and short tokens never count alone.
        VerseRecapLogic.evidencedNames(
            recapNames = emptyList(),
            candidateNames = listOf("Dark Knight", "Li Wei"),
            evidenceText = "The dark hall echoed. Wei nodded.",
        ).shouldBeEmpty()
        // Full-name mention still counts for short-token names.
        VerseRecapLogic.evidencedNames(
            recapNames = emptyList(),
            candidateNames = listOf("Li Wei"),
            evidenceText = "Li Wei nodded.",
        ) shouldBe listOf("Li Wei")
    }

    @Test
    fun `answer language normalizes legacy codes and chinese script`() {
        VerseRecapLogic.normalizeAnswerLang("in-ID") shouldBe "id"
        VerseRecapLogic.normalizeAnswerLang("iw-IL") shouldBe "he"
        VerseRecapLogic.normalizeAnswerLang("zh-Hant-TW") shouldBe "zh-Hant"
        VerseRecapLogic.normalizeAnswerLang("zh-TW") shouldBe "zh-Hant"
        VerseRecapLogic.normalizeAnswerLang("zh-CN") shouldBe "zh-Hans"
        VerseRecapLogic.normalizeAnswerLang("ar-EG") shouldBe "ar"
        VerseRecapLogic.normalizeAnswerLang("pt-BR") shouldBe "pt"
        VerseRecapLogic.normalizeAnswerLang(null) shouldBe "en"
        VerseRecapLogic.normalizeAnswerLang("") shouldBe "en"
    }

    @Test
    fun `adult gate blocks explicit hentai only below ALL, wire key separates kinds`() {
        // Unknown / mature / provider-adult alone are allowed.
        VerseRecapLogic.adultBlocked(isAdult = null, showAdult = false) shouldBe false
        VerseRecapLogic.adultBlocked(isAdult = true, showAdult = false) shouldBe false
        VerseRecapLogic.adultBlocked(isAdult = false, showAdult = false) shouldBe false
        VerseRecapLogic.adultBlocked(isAdult = null, showAdult = true) shouldBe false
        // Explicit hentai tag blocks below ALL, passes at ALL.
        VerseRecapLogic.adultBlocked(
            isAdult = false,
            showAdult = false,
            genres = listOf("Action", "Hentai"),
        ) shouldBe true
        VerseRecapLogic.adultBlocked(
            isAdult = null,
            showAdult = true,
            genres = listOf("Hentai"),
        ) shouldBe false
        // Ecchi/mature/strong tags alone and NSFW source alone
        // are allowed; strong tag + NSFW source is the explicit
        // combination arm and blocks below ALL.
        VerseRecapLogic.adultBlocked(
            isAdult = false,
            showAdult = false,
            genres = listOf("Action", "Ecchi", "Smut", "Adult"),
        ) shouldBe false
        VerseRecapLogic.adultBlocked(
            isAdult = false,
            showAdult = false,
            genres = listOf("Action", "Ecchi", "Gore"),
            sourceIsNsfw = true,
        ) shouldBe false
        VerseRecapLogic.adultBlocked(
            isAdult = false,
            showAdult = false,
            genres = listOf("Action", "Ecchi", "Smut", "Adult"),
            sourceIsNsfw = true,
        ) shouldBe true
        // Confirmed metadata isAdult + NSFW source is explicit.
        VerseRecapLogic.adultBlocked(
            isAdult = true,
            showAdult = false,
            sourceIsNsfw = true,
        ) shouldBe true
        VerseRecapLogic.wireWorkKey("7/42", "chapter") shouldBe "7/42#chapter"
        VerseRecapLogic.wireWorkKey("7/42", "episode") shouldBe "7/42#episode"
    }

    @Test
    fun `dialogue boundary is exact and truncation keeps head and tail`() {
        val entries = listOf(
            VerseRecapDialogue(chapter = 10.5, text = "at boundary"),
            VerseRecapDialogue(chapter = 10.501, text = "just past"),
            VerseRecapDialogue(chapter = 11.0, text = "future"),
        )
        VerseRecapLogic.capDialogue(entries, boundary = 10.5)
            .map { it.text } shouldBe listOf("at boundary")

        val long = "START " + "middle ".repeat(2_000) + "END"
        val truncated = VerseRecapLogic.truncateHeadTail(long, cap = 600)
        (truncated.length <= 600) shouldBe true
        truncated.startsWith("START") shouldBe true
        truncated.endsWith("END") shouldBe true
    }

    @Test
    fun `history caps to last six turns and question caps length`() {
        val history = (1..10).map { VerseAskHistoryTurn("user", "q$it") }
        VerseRecapLogic.capHistory(history).map { it.content } shouldBe
            listOf("q5", "q6", "q7", "q8", "q9", "q10")
        VerseRecapLogic.cleanQuestion("  " + "x".repeat(900)).length shouldBe
            VerseRecapLogic.MAX_QUESTION_CHARS
    }

    @Test
    fun `confidence tiers map backend wording, unknown stays unknown`() {
        VerseRecapLogic.confidenceTier("high") shouldBe VerseRecapLogic.Confidence.HIGH
        VerseRecapLogic.confidenceTier("Medium") shouldBe VerseRecapLogic.Confidence.MEDIUM
        VerseRecapLogic.confidenceTier("low") shouldBe VerseRecapLogic.Confidence.LOW
        VerseRecapLogic.confidenceTier(null) shouldBe VerseRecapLogic.Confidence.UNKNOWN
        VerseRecapLogic.confidenceTier("certain!!") shouldBe VerseRecapLogic.Confidence.UNKNOWN
    }

    @Test
    fun `wire dialogue aggregates with chapter markers, oldest drops at cap`() {
        val entries = listOf(
            VerseRecapDialogue(chapter = 2.0, text = "second line"),
            VerseRecapDialogue(chapter = 1.0, text = "first line"),
            VerseRecapDialogue(chapter = 10.5, text = "special line"),
        )
        VerseRecapLogic.aggregateDialogue(entries) shouldBe
            "[Chapter 1]\nfirst line\n\n[Chapter 2]\nsecond line\n\n" +
            "[Chapter 10.5]\nspecial line"
        VerseRecapLogic.aggregateDialogue(entries, boundaryKind = "episode")
            .startsWith("[Episode 1]") shouldBe true
        VerseRecapLogic.aggregateDialogue(emptyList()) shouldBe ""

        val big = (1..10).map { VerseRecapDialogue(it.toDouble(), "x".repeat(100)) }
        val capped = VerseRecapLogic.aggregateDialogue(big, cap = 350)
        (capped.length <= 350) shouldBe true
        capped.contains("[Chapter 10]") shouldBe true
        capped.contains("[Chapter 1]") shouldBe false
    }

    @Test
    fun `wire length, tier and confidence map to backend enums`() {
        VerseRecapLogic.wireLength("short") shouldBe "short"
        VerseRecapLogic.wireLength("full") shouldBe "detailed"
        VerseRecapLogic.wireLength("whatever") shouldBe "standard"
        VerseRecapLogic.tierForDialogue("[Chapter 1]\nline") shouldBe "A"
        VerseRecapLogic.tierForDialogue("") shouldBe "B"
        VerseRecapLogic.confidenceFromTier("A") shouldBe VerseRecapLogic.Confidence.HIGH
        VerseRecapLogic.confidenceFromTier("B") shouldBe VerseRecapLogic.Confidence.MEDIUM
        VerseRecapLogic.confidenceFromTier("C") shouldBe VerseRecapLogic.Confidence.LOW
        VerseRecapLogic.confidenceFromTier(null) shouldBe VerseRecapLogic.Confidence.UNKNOWN
    }

    @Test
    fun `unnumbered library gets no fabricated boundary`() {
        val chapters = listOf(
            VerseRecapChapterRef(number = -1.0, title = "Prologue", read = true),
            VerseRecapChapterRef(number = -1.0, title = "Next", read = true),
            VerseRecapChapterRef(number = -1.0, title = "Later", read = false),
        )
        VerseRecapLogic.progressBoundary(chapters) shouldBe null
        // Never boundaryChapter=readCount with an AniList identity:
        // honest insufficient state instead.
        VerseRecapLogic.defaultBoundary(chapters) shouldBe null
        VerseRecapLogic.clampBoundary(2.0, chapters) shouldBe null
        VerseRecapLogic.initialBoundary(
            chapters = chapters,
            readerEntry = false,
            currentChapterNumber = null,
            requestedBoundary = null,
        ) shouldBe null
        VerseRecapLogic.filterChapterTitles(chapters, boundary = 2.0).shouldBeEmpty()
    }

    @Test
    fun `initial boundary reader entry never falls through to progress`() {
        val chapters = listOf(ref(1.0, read = true), ref(2.0, read = true), ref(50.0, read = true))
        // Normal reader entry: previous chapter.
        VerseRecapLogic.initialBoundary(chapters, true, 2.0, null) shouldBe 1.0
        // First chapter, unnumbered (-1) and missing chapter: none,
        // even though progress reaches 50.
        VerseRecapLogic.initialBoundary(chapters, true, 1.0, null) shouldBe null
        VerseRecapLogic.initialBoundary(chapters, true, -1.0, null) shouldBe null
        VerseRecapLogic.initialBoundary(chapters, true, null, null) shouldBe null
        // Detail entry: progress, or explicit request clamped down.
        VerseRecapLogic.initialBoundary(chapters, false, null, null) shouldBe 50.0
        VerseRecapLogic.initialBoundary(chapters, false, null, 30.0) shouldBe 2.0
        // Detail entry with nothing read: none.
        VerseRecapLogic.initialBoundary(
            listOf(ref(1.0), ref(2.0)),
            readerEntry = false,
            currentChapterNumber = null,
            requestedBoundary = null,
        ) shouldBe null
    }

    @Test
    fun `boundary match rejects missing boundary, reset clamps, title caps`() {
        VerseRecapLogic.boundaryMatches(12.0, 12.0) shouldBe true
        VerseRecapLogic.boundaryMatches(12.5, 12.0) shouldBe false
        VerseRecapLogic.boundaryMatches(null, 12.0) shouldBe false

        val now = 1_000_000L
        VerseRecapLogic.clampDailyReset(0L, now) shouldBe 0L
        VerseRecapLogic.clampDailyReset(now + 60_000L, now) shouldBe now + 60_000L
        VerseRecapLogic.clampDailyReset(
            now + 365L * 24 * 60 * 60 * 1000,
            now,
        ) shouldBe now + VerseRecapLogic.MAX_DAILY_RESET_WAIT_MS

        VerseRecapLogic.capWorkTitle("  " + "x".repeat(400)).length shouldBe
            VerseRecapLogic.MAX_WORK_TITLE_CHARS
        VerseRecapLogic.capWorkTitle("  Solo Leveling  ") shouldBe "Solo Leveling"
    }
}
