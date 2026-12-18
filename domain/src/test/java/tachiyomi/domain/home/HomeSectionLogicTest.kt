package tachiyomi.domain.home

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tachiyomi.domain.home.HomeSectionLogic.SectionId
import tachiyomi.domain.library.unified.UnifiedLibraryLogic
import tachiyomi.domain.work.model.TrendingWork
import tachiyomi.domain.work.model.WorkType

class HomeSectionLogicTest {

    private fun entry(
        title: String,
        lastActivity: Long = 0,
        unread: Long = 0,
        read: Long = 0,
        latestUpload: Long = 0,
    ) = UnifiedLibraryLogic.Entry(
        manga = null,
        anime = null,
        type = WorkType.MANGA,
        title = title,
        lastActivity = lastActivity,
        dateAdded = 0,
        unreadCount = unread,
        totalCount = 0,
        readCount = read,
        latestUpload = latestUpload,
    )

    private fun work(title: String, type: WorkType = WorkType.MANHWA) = TrendingWork(
        anilistId = title.hashCode().toLong(),
        title = title,
        titleVariants = emptyList(),
        type = type,
        format = null,
        year = null,
        coverUrl = null,
        averageScore = null,
        genres = emptyList(),
    )

    @Test
    fun `visibleSections drops unavailable and hidden, pinned first`() {
        val available = setOf(SectionId.CONTINUE, SectionId.TRENDING, SectionId.POPULAR, SectionId.TOP_TEN)
        val result = HomeSectionLogic.visibleSections(
            available = available,
            hidden = setOf(SectionId.TOP_TEN),
            pinned = setOf(SectionId.POPULAR),
        )
        result shouldBe listOf(SectionId.POPULAR, SectionId.CONTINUE, SectionId.TRENDING)
    }

    @Test
    fun `visibleSections keeps at least the minimum visible`() {
        val available = setOf(SectionId.CONTINUE, SectionId.TRENDING, SectionId.POPULAR, SectionId.TOP_TEN)
        val result = HomeSectionLogic.visibleSections(
            available = available,
            hidden = setOf(SectionId.CONTINUE, SectionId.TRENDING, SectionId.POPULAR),
            pinned = emptySet(),
        )
        result.size shouldBe 3
        result shouldBe listOf(SectionId.CONTINUE, SectionId.TOP_TEN, SectionId.TRENDING)
    }

    @Test
    fun `hero prefers continue over trending and is null when empty`() {
        val e = entry("Resume me")
        val w = work("Hot")
        HomeSectionLogic.hero(listOf(e), listOf(w)) shouldBe HomeSectionLogic.Hero.Continue(e)
        HomeSectionLogic.hero(emptyList(), listOf(w)) shouldBe HomeSectionLogic.Hero.Trending(w)
        HomeSectionLogic.hero(emptyList(), emptyList()) shouldBe null
    }

    @Test
    fun `newChapters keeps only fresh unread within the window`() {
        val now = 1_000_000_000L
        val day = 24L * 60 * 60 * 1000
        val entries = listOf(
            entry("fresh", unread = 2, latestUpload = now - day),
            entry("stale", unread = 2, latestUpload = now - 30 * day),
            entry("read", unread = 0, latestUpload = now - day),
        )
        HomeSectionLogic.newChapters(entries, now).map { it.title } shouldBe listOf("fresh")
    }

    @Test
    fun `becauseSeeds caps at two distinct recent titles`() {
        val entries = listOf(
            entry("A", lastActivity = 10, read = 1),
            entry("B", lastActivity = 30, read = 1),
            entry("a", lastActivity = 40, read = 1),
            entry("C", lastActivity = 20, read = 0),
        )
        HomeSectionLogic.becauseSeeds(entries).map { it.title } shouldBe listOf("a", "B")
    }

    @Test
    fun `format filter matches types with novel under manga`() {
        HomeSectionLogic.matchesFormat(WorkType.ANIME, HomeSectionLogic.FormatFilter.ANIME) shouldBe true
        HomeSectionLogic.matchesFormat(WorkType.MANHWA, HomeSectionLogic.FormatFilter.MANGA) shouldBe false
        HomeSectionLogic.matchesFormat(WorkType.NOVEL, HomeSectionLogic.FormatFilter.MANGA) shouldBe true
        HomeSectionLogic.matchesFormat(WorkType.ANIME, HomeSectionLogic.FormatFilter.ALL) shouldBe true
        val works = listOf(work("M", WorkType.MANGA), work("W", WorkType.MANHWA))
        HomeSectionLogic.filterTrending(works, HomeSectionLogic.FormatFilter.MANHWA)
            .map { it.title } shouldBe listOf("W")
    }
}
