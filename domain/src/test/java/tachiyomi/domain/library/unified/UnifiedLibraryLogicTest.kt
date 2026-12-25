package tachiyomi.domain.library.unified

import io.kotest.matchers.shouldBe
import mihon.domain.extension.manga.model.MangaContentTier
import mihon.domain.extension.manga.model.MangaContentWarning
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
    fun `fromSourceLanguage maps source languages`() {
        WorkType.fromSourceLanguage("ko") shouldBe WorkType.MANHWA
        WorkType.fromSourceLanguage("KO") shouldBe WorkType.MANHWA
        WorkType.fromSourceLanguage("zh-hans") shouldBe WorkType.MANHUA
        WorkType.fromSourceLanguage("zh-tw") shouldBe WorkType.MANHUA
        WorkType.fromSourceLanguage("en") shouldBe WorkType.MANGA
        WorkType.fromSourceLanguage("ar") shouldBe WorkType.MANGA
        WorkType.fromSourceLanguage("") shouldBe WorkType.MANGA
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
    fun `matchesTypeFilter splits by type with manhua under manga`() {
        val entries = listOf(
            entry("A", WorkType.ANIME),
            entry("B", WorkType.MANGA),
            entry("C", WorkType.MANHWA),
            entry("D", WorkType.MANHUA),
        )
        fun titles(filter: UnifiedLibraryLogic.TypeFilter) =
            entries.filter { UnifiedLibraryLogic.matchesTypeFilter(it, filter) }.map { it.title }
        titles(UnifiedLibraryLogic.TypeFilter.ALL) shouldBe listOf("A", "B", "C", "D")
        titles(UnifiedLibraryLogic.TypeFilter.ANIME) shouldBe listOf("A")
        titles(UnifiedLibraryLogic.TypeFilter.MANHWA) shouldBe listOf("C")
        titles(UnifiedLibraryLogic.TypeFilter.MANGA) shouldBe listOf("B", "D")
    }

    @Test
    fun `matchesTypeFilter keeps unresolved manga under both manga chips`() {
        // Production rule: an unidentified manga title might be
        // either, so it matches Manga and Manhwa, never Anime.
        val unresolved = entry("U", WorkType.MANGA).copy(typeResolved = false)
        UnifiedLibraryLogic.matchesTypeFilter(
            unresolved,
            UnifiedLibraryLogic.TypeFilter.MANGA,
        ) shouldBe true
        UnifiedLibraryLogic.matchesTypeFilter(
            unresolved,
            UnifiedLibraryLogic.TypeFilter.MANHWA,
        ) shouldBe true
        UnifiedLibraryLogic.matchesTypeFilter(
            unresolved,
            UnifiedLibraryLogic.TypeFilter.ANIME,
        ) shouldBe false
    }

    @Test
    fun `hiddenByTier hides only explicit hentai below ALL`() {
        // NSFW source alone never hides (mature/ecchi/unknown
        // works from it stay visible), at any tier below ALL.
        UnifiedLibraryLogic.mangaHiddenByTier(
            MangaContentWarning.NSFW,
            MangaContentTier.SAFE_ONLY,
            null,
        ) shouldBe false
        UnifiedLibraryLogic.animeHiddenByTier(
            MangaContentWarning.NSFW,
            MangaContentTier.SAFE_AND_MIXED,
            null,
        ) shouldBe false
        // Conf-3 adult metadata alone never hides either: an
        // 18+ rating is not literal hentai.
        UnifiedLibraryLogic.mangaHiddenByTier(
            MangaContentWarning.SAFE,
            MangaContentTier.SAFE_ONLY,
            true,
        ) shouldBe false
        UnifiedLibraryLogic.animeHiddenByTier(
            MangaContentWarning.MIXED,
            MangaContentTier.SAFE_ONLY,
            true,
        ) shouldBe false
        // Unknown provenance (uninstalled or pre-init) stays visible.
        UnifiedLibraryLogic.mangaHiddenByTier(
            null,
            MangaContentTier.SAFE_ONLY,
            null,
        ) shouldBe false
        // Combination arm: conf-3 adult metadata from an
        // NSFW-declared source hides below ALL, shows at ALL.
        UnifiedLibraryLogic.mangaHiddenByTier(
            MangaContentWarning.NSFW,
            MangaContentTier.SAFE_ONLY,
            true,
        ) shouldBe true
        UnifiedLibraryLogic.animeHiddenByTier(
            MangaContentWarning.NSFW,
            MangaContentTier.ALL,
            true,
        ) shouldBe false
    }

    @Test
    fun `hiddenByTier explicit tags hide and mature tags do not`() {
        // Explicit entry tag hides whatever the source, even
        // pre-init (unknown warning), but never at ALL.
        UnifiedLibraryLogic.mangaHiddenByTier(
            warning = null,
            tier = MangaContentTier.SAFE_ONLY,
            entryGenres = listOf("Hentai"),
            metadataGenres = null,
            metadataAdult = null,
            metadataConfidence = null,
        ) shouldBe true
        UnifiedLibraryLogic.mangaHiddenByTier(
            warning = MangaContentWarning.SAFE,
            tier = MangaContentTier.ALL,
            entryGenres = listOf("Hentai"),
            metadataGenres = null,
            metadataAdult = null,
            metadataConfidence = null,
        ) shouldBe false
        // Mature/ecchi/violence tags stay visible even from an
        // NSFW source, and a strong tag alone stays visible;
        // strong tag + NSFW source is the explicit combination
        // arm and hides below ALL.
        UnifiedLibraryLogic.animeHiddenByTier(
            warning = MangaContentWarning.NSFW,
            tier = MangaContentTier.SAFE_ONLY,
            entryGenres = listOf("Ecchi", "Mature", "Gore"),
            metadataGenres = null,
            metadataAdult = null,
            metadataConfidence = null,
        ) shouldBe false
        UnifiedLibraryLogic.animeHiddenByTier(
            warning = MangaContentWarning.SAFE,
            tier = MangaContentTier.SAFE_ONLY,
            entryGenres = listOf("Ecchi", "Adult", "Gore"),
            metadataGenres = null,
            metadataAdult = null,
            metadataConfidence = null,
        ) shouldBe false
        UnifiedLibraryLogic.animeHiddenByTier(
            warning = MangaContentWarning.NSFW,
            tier = MangaContentTier.SAFE_ONLY,
            entryGenres = listOf("Ecchi", "Adult", "Gore"),
            metadataGenres = null,
            metadataAdult = null,
            metadataConfidence = null,
        ) shouldBe true
        // Conf-3 metadata explicit genre hides from a safe
        // source; below conf 3 it is not identity and cannot.
        UnifiedLibraryLogic.mangaHiddenByTier(
            warning = MangaContentWarning.SAFE,
            tier = MangaContentTier.SAFE_ONLY,
            entryGenres = listOf("Romance"),
            metadataGenres = listOf("Hentai"),
            metadataAdult = false,
            metadataConfidence = 3,
        ) shouldBe true
        UnifiedLibraryLogic.mangaHiddenByTier(
            warning = MangaContentWarning.SAFE,
            tier = MangaContentTier.SAFE_ONLY,
            entryGenres = listOf("Romance"),
            metadataGenres = listOf("Hentai"),
            metadataAdult = true,
            metadataConfidence = 2,
        ) shouldBe false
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

    @Test
    fun `matchesStatusFilter filters downloaded and actively reading entries`() {
        val downloaded = entry("dl", read = 0, unread = 5).copy(downloadCount = 3)
        val reading = entry("reading", read = 2, unread = 4)
        val finished = entry("done", read = 10, unread = 0)

        UnifiedLibraryLogic.matchesStatusFilter(downloaded, UnifiedLibraryLogic.StatusFilter.ALL) shouldBe true
        UnifiedLibraryLogic.matchesStatusFilter(downloaded, UnifiedLibraryLogic.StatusFilter.DOWNLOADED) shouldBe true
        UnifiedLibraryLogic.matchesStatusFilter(reading, UnifiedLibraryLogic.StatusFilter.DOWNLOADED) shouldBe false

        UnifiedLibraryLogic.matchesStatusFilter(reading, UnifiedLibraryLogic.StatusFilter.READING) shouldBe true
        UnifiedLibraryLogic.matchesStatusFilter(finished, UnifiedLibraryLogic.StatusFilter.READING) shouldBe false
        UnifiedLibraryLogic.matchesStatusFilter(downloaded, UnifiedLibraryLogic.StatusFilter.READING) shouldBe false
    }

    @Test
    fun `mergeCategories keeps user order and same-name duplicates`() {
        val manga = listOf(
            Category(2, "Zeta", 0, 0, false),
            Category(0, "Default", 1, 0, false),
            Category(3, "Alpha", 2, 0, false),
            Category(4, "alpha", 3, 0, false),
        )
        val anime = listOf(
            Category(0, "Default", 0, 0, false),
            Category(5, "Alpha", 1, 0, false),
            Category(6, "Beta", 2, 0, false),
        )
        val merged = UnifiedLibraryLogic.mergeCategories(manga, anime)
        // System first, then the user's own order — not A-Z.
        merged.map { it.displayName } shouldBe listOf("Default", "Zeta", "Alpha", "alpha", "Beta")
        // The first Alpha merged across sides; the duplicate
        // manga list keeps its own page instead of overwriting.
        merged.first { it.displayName == "Alpha" }.animeCategoryId shouldBe 5L
        merged.first { it.displayName == "alpha" }.mangaCategoryId shouldBe 4L
        merged.map { it.key }.distinct().size shouldBe merged.size
    }

    @Test
    fun `searchEntries normalizes punctuation arabic variants and token order`() {
        val entries = listOf(
            entry("Omniscient Reader's Viewpoint"),
            entry("البداية بعد النهاية"),
            entry("Solo Leveling"),
        )
        UnifiedLibraryLogic.searchEntries(entries, "readers viewpoint")
            .map { it.title } shouldBe listOf("Omniscient Reader's Viewpoint")
        UnifiedLibraryLogic.searchEntries(entries, "viewpoint omniscient")
            .map { it.title } shouldBe listOf("Omniscient Reader's Viewpoint")
        UnifiedLibraryLogic.searchEntries(entries, "البدايه بعد النهايه")
            .map { it.title } shouldBe listOf("البداية بعد النهاية")
    }

    @Test
    fun `sortEntries descending keeps title tiebreak A to Z`() {
        val entries = listOf(
            entry("b", unread = 5),
            entry("A", unread = 5),
            entry("c", unread = 9),
        )
        val desc = MangaLibrarySort(
            MangaLibrarySort.Type.UnreadCount,
            MangaLibrarySort.Direction.Descending,
        )
        UnifiedLibraryLogic.sortEntries(entries, desc).map { it.title } shouldBe
            listOf("c", "A", "b")
    }
}
