package tachiyomi.domain.library.unified

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.library.manga.model.MangaLibrarySort
import tachiyomi.domain.work.model.WorkType

class UnifiedLibraryLogicTest {

    private fun entry(
        title: String,
        type: WorkType = WorkType.MANGA,
        lastActivity: Long = 0,
        dateAdded: Long = 0,
        unread: Long = 0,
        total: Long = 0,
        read: Long = 0,
        latestUpload: Long = 0,
    ) = UnifiedLibraryLogic.Entry(
        manga = null,
        anime = null,
        type = type,
        title = title,
        lastActivity = lastActivity,
        dateAdded = dateAdded,
        unreadCount = unread,
        totalCount = total,
        readCount = read,
        latestUpload = latestUpload,
    )

    @Test
    fun `classifyMangaType maps source languages`() {
        UnifiedLibraryLogic.classifyMangaType("ko") shouldBe WorkType.MANHWA
        UnifiedLibraryLogic.classifyMangaType("KO") shouldBe WorkType.MANHWA
        UnifiedLibraryLogic.classifyMangaType("zh-hans") shouldBe WorkType.MANHUA
        UnifiedLibraryLogic.classifyMangaType("zh-tw") shouldBe WorkType.MANHUA
        UnifiedLibraryLogic.classifyMangaType("en") shouldBe WorkType.MANGA
        UnifiedLibraryLogic.classifyMangaType("ar") shouldBe WorkType.MANGA
        UnifiedLibraryLogic.classifyMangaType("") shouldBe WorkType.MANGA
    }

    @Test
    fun `mergeCategories unifies same names and system categories`() {
        val manga = listOf(
            Category(0, "Default", 0, 0, false),
            Category(1, "Favorites", 1, 0, false),
            Category(2, "Manga only", 2, 0, false),
        )
        val anime = listOf(
            Category(0, "Default", 0, 0, false),
            Category(5, "favorites", 1, 0, false),
            Category(6, "Anime only", 2, 0, false),
        )
        val merged = UnifiedLibraryLogic.mergeCategories(manga, anime)
        merged.size shouldBe 4
        merged.first().isSystem shouldBe true
        val favorites = merged.first { it.displayName == "Favorites" }
        favorites.mangaCategoryId shouldBe 1L
        favorites.animeCategoryId shouldBe 5L
        merged.first { it.displayName == "Anime only" }.mangaCategoryId shouldBe null
        merged.first { it.displayName == "Manga only" }.animeCategoryId shouldBe null
    }

    @Test
    fun `filterEntries splits by type with manhua under manga`() {
        val entries = listOf(
            entry("A", WorkType.ANIME),
            entry("B", WorkType.MANGA),
            entry("C", WorkType.MANHWA),
            entry("D", WorkType.MANHUA),
        )
        UnifiedLibraryLogic.filterEntries(entries, UnifiedLibraryLogic.TypeFilter.ALL).size shouldBe 4
        UnifiedLibraryLogic.filterEntries(entries, UnifiedLibraryLogic.TypeFilter.ANIME)
            .map { it.title } shouldBe listOf("A")
        UnifiedLibraryLogic.filterEntries(entries, UnifiedLibraryLogic.TypeFilter.MANHWA)
            .map { it.title } shouldBe listOf("C")
        UnifiedLibraryLogic.filterEntries(entries, UnifiedLibraryLogic.TypeFilter.MANGA)
            .map { it.title } shouldBe listOf("B", "D")
    }

    @Test
    fun `searchEntries is case-insensitive and blank returns all`() {
        val entries = listOf(entry("Solo Leveling"), entry("One Piece"))
        UnifiedLibraryLogic.searchEntries(entries, "solo").map { it.title } shouldBe listOf("Solo Leveling")
        UnifiedLibraryLogic.searchEntries(entries, "  ").size shouldBe 2
        UnifiedLibraryLogic.searchEntries(entries, "zzz").size shouldBe 0
    }

    @Test
    fun `continueEntries keeps started unfinished most recent first`() {
        val entries = listOf(
            entry("old", lastActivity = 10, unread = 3, read = 2),
            entry("new", lastActivity = 30, unread = 1, read = 5),
            entry("not started", lastActivity = 40, unread = 9, read = 0),
            entry("finished", lastActivity = 50, unread = 0, read = 9),
        )
        UnifiedLibraryLogic.continueEntries(entries).map { it.title } shouldBe listOf("new", "old")
    }

    @Test
    fun `sortEntries honors direction and random seed`() {
        val entries = listOf(entry("b"), entry("A"), entry("c"))
        val asc = MangaLibrarySort(MangaLibrarySort.Type.Alphabetical, MangaLibrarySort.Direction.Ascending)
        val desc = MangaLibrarySort(MangaLibrarySort.Type.Alphabetical, MangaLibrarySort.Direction.Descending)
        UnifiedLibraryLogic.sortEntries(entries, asc).map { it.title } shouldBe listOf("A", "b", "c")
        UnifiedLibraryLogic.sortEntries(entries, desc).map { it.title } shouldBe listOf("c", "b", "A")
        val random = MangaLibrarySort(MangaLibrarySort.Type.Random, MangaLibrarySort.Direction.Ascending)
        val first = UnifiedLibraryLogic.sortEntries(entries, random, randomSeed = 42)
        val second = UnifiedLibraryLogic.sortEntries(entries, random, randomSeed = 42)
        first shouldBe second
        first.map { it.title }.sorted() shouldBe listOf("A", "b", "c")
    }

    @Test
    fun `progress is clamped and zero without totals`() {
        entry("x", read = 5, total = 10).progress shouldBe 0.5f
        entry("x", read = 5, total = 0).progress shouldBe 0f
        entry("x", read = 20, total = 10).progress shouldBe 1f
    }
}
