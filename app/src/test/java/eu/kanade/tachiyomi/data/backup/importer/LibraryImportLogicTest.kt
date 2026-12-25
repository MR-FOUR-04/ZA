package eu.kanade.tachiyomi.data.backup.importer

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class LibraryImportLogicTest {

    private fun candidate(
        index: Int,
        title: String,
        sourceId: Long = 1L,
        url: String = "/manga/$index",
        read: Int = 0,
        total: Int = 10,
        kind: ImportWorkKind = ImportWorkKind.MANGA,
        categoryNames: List<String> = emptyList(),
        mergeTarget: ImportMergeTarget? = null,
        hasNewSeason: Boolean = false,
    ) = ImportCandidate(
        kind = kind,
        index = index,
        title = title,
        sourceId = sourceId,
        sourceName = "Source $sourceId",
        url = url,
        readCount = read,
        totalCount = total,
        categoryNames = categoryNames,
        mergeTarget = mergeTarget,
        hasNewSeason = hasNewSeason,
    )

    private fun preview(
        candidates: List<ImportCandidate>,
        installedManga: Set<Long> = setOf(1L),
        installedAnime: Set<Long> = setOf(1L),
        existingExact: Set<String> = emptySet(),
        existingTitles: Set<String> = emptySet(),
    ) = LibraryImportLogic.buildPreview(
        candidates = candidates,
        installedMangaSourceIds = installedManga,
        installedAnimeSourceIds = installedAnime,
        existingExactKeys = existingExact,
        existingTitleKeys = existingTitles,
        mangaCategoryCount = 2,
        animeCategoryCount = 1,
        seasonCount = 3,
    )

    @Test
    fun `title normalization folds case punctuation and apostrophes`() {
        LibraryImportLogic.normalizeTitle("Omniscient Reader's Viewpoint") shouldBe
            LibraryImportLogic.normalizeTitle("omniscient readers viewpoint!")
        LibraryImportLogic.normalizeTitle("The Beginning After the End") shouldBe
            "the beginning after the end"
    }

    @Test
    fun `season suffix is identity not duplicate`() {
        // Season 2 is a different work from season 1: title
        // identity must keep them apart. Only the fuzzy
        // suggestion key strips the marker.
        LibraryImportLogic.titleKey(ImportWorkKind.ANIME, "Solo Leveling Season 2") shouldBe
            "ANIME|solo leveling season 2"
        LibraryImportLogic.titleKey(ImportWorkKind.ANIME, "Solo Leveling") shouldBe
            "ANIME|solo leveling"
        LibraryImportLogic.fuzzyTitleKey(ImportWorkKind.ANIME, "Solo Leveling Season 2") shouldBe
            LibraryImportLogic.fuzzyTitleKey(ImportWorkKind.ANIME, "Solo Leveling")

        val result = preview(
            candidates = listOf(
                candidate(0, "Solo Leveling Season 2", kind = ImportWorkKind.ANIME),
            ),
            existingTitles = setOf(
                LibraryImportLogic.titleKey(ImportWorkKind.ANIME, "Solo Leveling")!!,
            ),
        )
        result.items[0].titleDuplicate shouldBe false
    }

    @Test
    fun `blank titles never match`() {
        LibraryImportLogic.titleKey(ImportWorkKind.MANGA, "") shouldBe null
        LibraryImportLogic.titleKey(ImportWorkKind.MANGA, "   ") shouldBe null
        LibraryImportLogic.titleKey(ImportWorkKind.MANGA, "!!!") shouldBe null

        val result = preview(
            candidates = listOf(candidate(0, ""), candidate(1, "  ")),
            existingTitles = setOf("MANGA|"),
        )
        result.items.forEach { it.titleDuplicate shouldBe false }
        result.duplicateCount shouldBe 0
    }

    @Test
    fun `exact identity is byte for byte like the restorer`() {
        // The restorers look up (url, source) verbatim, so case
        // or a trailing slash makes a different entry.
        LibraryImportLogic.exactKey(ImportWorkKind.MANGA, 7L, "/Manga/Solo/") shouldBe
            "MANGA|7|/Manga/Solo/"
        (
            LibraryImportLogic.exactKey(ImportWorkKind.MANGA, 7L, "/Manga/Solo/") ==
                LibraryImportLogic.exactKey(ImportWorkKind.MANGA, 7L, "/manga/solo")
            ) shouldBe false
        (
            LibraryImportLogic.exactKey(ImportWorkKind.MANGA, 7L, "/manga/solo/") ==
                LibraryImportLogic.exactKey(ImportWorkKind.MANGA, 7L, "/manga/solo")
            ) shouldBe false
    }

    @Test
    fun `anilist status mapping per kind`() {
        val manga = ImportWorkKind.MANGA
        val anime = ImportWorkKind.ANIME
        LibraryImportLogic.aniListStatusCode(manga, "CURRENT") shouldBe 1
        LibraryImportLogic.aniListStatusCode(anime, "CURRENT") shouldBe 11
        LibraryImportLogic.aniListStatusCode(manga, "COMPLETED") shouldBe 2
        LibraryImportLogic.aniListStatusCode(anime, "COMPLETED") shouldBe 2
        LibraryImportLogic.aniListStatusCode(manga, "PAUSED") shouldBe 3
        LibraryImportLogic.aniListStatusCode(anime, "PAUSED") shouldBe 3
        LibraryImportLogic.aniListStatusCode(manga, "DROPPED") shouldBe 4
        LibraryImportLogic.aniListStatusCode(anime, "DROPPED") shouldBe 4
        LibraryImportLogic.aniListStatusCode(manga, "PLANNING") shouldBe 5
        LibraryImportLogic.aniListStatusCode(anime, "PLANNING") shouldBe 15
        LibraryImportLogic.aniListStatusCode(manga, "REPEATING") shouldBe 6
        LibraryImportLogic.aniListStatusCode(anime, "REPEATING") shouldBe 16
    }

    @Test
    fun `category references resolve by order not id`() {
        // Backup refs are ORDER values; ids in the file are
        // unrelated database ids from the exporting app.
        val orderToName = mapOf(0L to "Reading", 5L to "Favorites", 9L to "Later")
        LibraryImportLogic.categoryNamesByOrder(listOf(5L, 0L, 5L, 123L), orderToName) shouldBe
            listOf("Favorites", "Reading")
        // An id-shaped ref that is not an order resolves to nothing
        // instead of silently pointing at the wrong category.
        LibraryImportLogic.categoryNamesByOrder(listOf(1L, 2L), orderToName) shouldBe
            emptyList()
    }

    @Test
    fun `completed with zero progress synthesizes completion`() {
        LibraryImportLogic.effectiveAniListProgress("COMPLETED", 0, 179) shouldBe 179
        LibraryImportLogic.effectiveAniListProgress("COMPLETED", 0, 0) shouldBe 0
        LibraryImportLogic.effectiveAniListProgress("COMPLETED", 50, 179) shouldBe 50
        LibraryImportLogic.effectiveAniListProgress("CURRENT", 0, 179) shouldBe 0
    }

    @Test
    fun `html entities decode in descriptions`() {
        LibraryImportLogic.decodeHtmlEntities(
            "Tom &amp; Jerry &quot;hi&quot; &#39;yo&#39; &#x27;ok&#x27; &lt;3&nbsp;end",
        ) shouldBe "Tom & Jerry \"hi\" 'yo' 'ok' <3 end"
        LibraryImportLogic.decodeHtmlEntities("plain text") shouldBe "plain text"
        LibraryImportLogic.decodeHtmlEntities("&unknown; stays") shouldBe "&unknown; stays"
    }

    @Test
    fun `preview classifies matched needs-source and duplicates`() {
        val result = preview(
            candidates = listOf(
                candidate(0, "Matched Work", sourceId = 1L),
                candidate(1, "Orphan Work", sourceId = 99L),
                candidate(2, "Already Here", sourceId = 1L, url = "/manga/here"),
                candidate(3, "Same Title Other Source", sourceId = 42L),
            ),
            existingExact = setOf(
                LibraryImportLogic.exactKey(ImportWorkKind.MANGA, 1L, "/manga/here"),
            ),
            existingTitles = setOf(
                LibraryImportLogic.titleKey(ImportWorkKind.MANGA, "Same Title Other Source")!!,
            ),
        )

        result.workCount shouldBe 4
        result.matchedCount shouldBe 2
        result.needsSourceCount shouldBe 2
        result.duplicateCount shouldBe 2
        result.items[2].exactDuplicate shouldBe true
        result.items[3].titleDuplicate shouldBe true
        result.items[3].exactDuplicate shouldBe false
        result.categoryCount shouldBe 3
        result.seasonCount shouldBe 3
    }

    @Test
    fun `file duplicates keep furthest progress entry`() {
        val result = preview(
            candidates = listOf(
                candidate(0, "Solo Leveling", url = "/manga/solo", read = 10),
                candidate(1, "Solo Leveling", url = "/manga/solo", read = 150),
                candidate(2, "Solo Leveling", url = "/manga/solo", read = 150, total = 200),
            ),
        )

        result.fileDuplicateCount shouldBe 2
        result.items[0].fileDuplicate shouldBe true
        result.items[1].fileDuplicate shouldBe true
        result.items[2].fileDuplicate shouldBe false
        result.importableCount(ImportConflictPolicy.MERGE_FURTHEST) shouldBe 1
        // Preview counts describe the unique work once, with the
        // group's furthest progress, never the losers again.
        result.workCount shouldBe 1
        result.readCount shouldBe 150
        result.totalCount shouldBe 200
    }

    @Test
    fun `file duplicate losers union categories into winner`() {
        val result = preview(
            candidates = listOf(
                candidate(
                    0,
                    "Solo Leveling",
                    url = "/manga/solo",
                    read = 10,
                    categoryNames = listOf("Favorites"),
                ),
                candidate(
                    1,
                    "Solo Leveling",
                    url = "/manga/solo",
                    read = 150,
                    categoryNames = listOf("Reading", "Favorites"),
                ),
            ),
        )
        result.items[1].fileDuplicate shouldBe false
        result.items[1].categoryNames shouldBe listOf("Favorites", "Reading")
    }

    @Test
    fun `anilist merge target counts as merged not needs-source`() {
        val target = ImportMergeTarget(
            id = 42L,
            sourceId = 7L,
            url = "/manga/solo",
            title = "Solo Leveling",
        )
        val result = preview(
            candidates = listOf(
                candidate(
                    0,
                    "Solo Leveling",
                    sourceId = -987_654_321L,
                    url = "anilist:123",
                    mergeTarget = target,
                ),
            ),
            existingTitles = setOf(
                LibraryImportLogic.titleKey(ImportWorkKind.MANGA, "Solo Leveling")!!,
            ),
        )
        result.items[0].mergedIntoExisting shouldBe true
        result.items[0].needsSource shouldBe false
        result.mergedIntoExistingCount shouldBe 1
        result.needsSourceCount shouldBe 0
        // Merge policy imports (merges); skip policy skips it.
        LibraryImportLogic.decide(result.items[0], ImportConflictPolicy.MERGE_FURTHEST) shouldBe
            ImportAction.IMPORT
        LibraryImportLogic.decide(result.items[0], ImportConflictPolicy.SKIP_EXISTING) shouldBe
            ImportAction.SKIP_EXISTING
    }

    @Test
    fun `conflict policy decides skip versus merge`() {
        val result = preview(
            candidates = listOf(
                candidate(0, "New Work"),
                candidate(1, "Existing Work", url = "/manga/existing"),
            ),
            existingExact = setOf(
                LibraryImportLogic.exactKey(ImportWorkKind.MANGA, 1L, "/manga/existing"),
            ),
        )

        LibraryImportLogic.decide(result.items[0], ImportConflictPolicy.SKIP_EXISTING) shouldBe
            ImportAction.IMPORT
        LibraryImportLogic.decide(result.items[1], ImportConflictPolicy.SKIP_EXISTING) shouldBe
            ImportAction.SKIP_EXISTING
        LibraryImportLogic.decide(result.items[1], ImportConflictPolicy.MERGE_FURTHEST) shouldBe
            ImportAction.IMPORT
        result.importableCount(ImportConflictPolicy.SKIP_EXISTING) shouldBe 1
        result.importableCount(ImportConflictPolicy.MERGE_FURTHEST) shouldBe 2
    }

    @Test
    fun `manga and anime with same title and source are distinct works`() {
        val result = preview(
            candidates = listOf(
                candidate(0, "Frieren", kind = ImportWorkKind.MANGA),
                candidate(0, "Frieren", kind = ImportWorkKind.ANIME),
            ),
            existingTitles = setOf(
                LibraryImportLogic.titleKey(ImportWorkKind.MANGA, "Frieren")!!,
            ),
        )

        result.mangaCount shouldBe 1
        result.animeCount shouldBe 1
        result.items[0].titleDuplicate shouldBe true
        result.items[1].titleDuplicate shouldBe false
        result.fileDuplicateCount shouldBe 0
    }

    @Test
    fun `read counts sum across kinds`() {
        val result = preview(
            candidates = listOf(
                candidate(0, "A", read = 12),
                candidate(0, "B", read = 7, kind = ImportWorkKind.ANIME),
            ),
        )
        result.readCount shouldBe 19
    }

    @Test
    fun `season classification attaches only to root parents`() {
        // 0 root, 1 valid season of 0, 2 orphan, 3 self-parent,
        // 4 nested under season 1, 5<->6 parent cycle, 7 root
        // sharing id 10 with root 0 (season 8 attaches to first).
        val result = LibraryImportLogic.classifySeasons(
            listOf(
                SeasonEntryRef(index = 0, id = 10L, parentId = null),
                SeasonEntryRef(index = 1, id = 11L, parentId = 10L),
                SeasonEntryRef(index = 2, id = 12L, parentId = 999L),
                SeasonEntryRef(index = 3, id = 13L, parentId = 13L),
                SeasonEntryRef(index = 4, id = 14L, parentId = 11L),
                SeasonEntryRef(index = 5, id = 15L, parentId = 16L),
                SeasonEntryRef(index = 6, id = 16L, parentId = 15L),
                SeasonEntryRef(index = 7, id = 10L, parentId = null),
                SeasonEntryRef(index = 8, id = 17L, parentId = 10L),
                SeasonEntryRef(index = 9, id = null, parentId = null),
                SeasonEntryRef(index = 10, id = 18L, parentId = null),
            ),
        )
        result.validSeasonsByParentIndex shouldBe mapOf(0 to listOf(1, 8))
        result.validSeasonCount shouldBe 2
        result.invalidSeasonIndexes shouldBe listOf(2, 3, 4, 5, 6)
    }

    @Test
    fun `skip existing still imports a new season under exact parent`() {
        val result = preview(
            candidates = listOf(
                candidate(
                    0,
                    "Existing Show",
                    kind = ImportWorkKind.ANIME,
                    url = "/anime/show",
                    hasNewSeason = true,
                ),
                candidate(
                    1,
                    "Existing Show 2",
                    kind = ImportWorkKind.ANIME,
                    url = "/anime/show2",
                    hasNewSeason = false,
                ),
                candidate(
                    2,
                    "Title Only Match",
                    kind = ImportWorkKind.ANIME,
                    url = "/anime/other",
                    hasNewSeason = true,
                ),
            ),
            existingExact = setOf(
                LibraryImportLogic.exactKey(ImportWorkKind.ANIME, 1L, "/anime/show"),
                LibraryImportLogic.exactKey(ImportWorkKind.ANIME, 1L, "/anime/show2"),
            ),
            existingTitles = setOf(
                LibraryImportLogic.titleKey(ImportWorkKind.ANIME, "Title Only Match")!!,
            ),
        )
        // New season under the exact existing parent imports.
        LibraryImportLogic.decide(result.items[0], ImportConflictPolicy.SKIP_EXISTING) shouldBe
            ImportAction.IMPORT
        // No new season: skipped as before.
        LibraryImportLogic.decide(result.items[1], ImportConflictPolicy.SKIP_EXISTING) shouldBe
            ImportAction.SKIP_EXISTING
        // Title-only match has no known parent to attach to.
        LibraryImportLogic.decide(result.items[2], ImportConflictPolicy.SKIP_EXISTING) shouldBe
            ImportAction.SKIP_EXISTING
    }

    @Test
    fun `merge target choice is deterministic`() {
        fun target(id: Long, title: String, progress: Int) = MergeTargetCandidate(
            target = ImportMergeTarget(id, 1L, "/manga/$id", title),
            progress = progress,
        )
        // Exact title beats higher progress on a normalized match.
        LibraryImportLogic.chooseMergeTarget(
            "Solo Leveling",
            listOf(
                target(5L, "Solo Leveling!", progress = 150),
                target(9L, "solo leveling", progress = 10),
            ),
        )?.id shouldBe 9L
        // Among exact titles, most progress wins.
        LibraryImportLogic.chooseMergeTarget(
            "Solo Leveling",
            listOf(
                target(5L, "Solo Leveling", progress = 10),
                target(9L, "Solo Leveling", progress = 150),
            ),
        )?.id shouldBe 9L
        // Full tie: lowest id, regardless of list order.
        LibraryImportLogic.chooseMergeTarget(
            "Solo Leveling",
            listOf(
                target(9L, "Solo Leveling", progress = 10),
                target(5L, "Solo Leveling", progress = 10),
            ),
        )?.id shouldBe 5L
        LibraryImportLogic.chooseMergeTarget("Solo Leveling", emptyList()) shouldBe null
    }

    @Test
    fun `anilist graphql body errors are reachable`() {
        // AniList answers these with HTTP 400 + status in body.
        LibraryImportLogic.aniListErrorKind(400, 403, "Private User") shouldBe
            AniListFetchError.PRIVATE_LIST
        LibraryImportLogic.aniListErrorKind(400, 404, "User not found") shouldBe
            AniListFetchError.USER_NOT_FOUND
        LibraryImportLogic.aniListErrorKind(404, null, null) shouldBe
            AniListFetchError.USER_NOT_FOUND
        LibraryImportLogic.aniListErrorKind(403, null, null) shouldBe
            AniListFetchError.PRIVATE_LIST
        LibraryImportLogic.aniListErrorKind(429, null, null) shouldBe
            AniListFetchError.RATE_LIMITED
        LibraryImportLogic.aniListErrorKind(503, null, null) shouldBe
            AniListFetchError.SERVER
        LibraryImportLogic.aniListErrorKind(400, null, "Validation error") shouldBe
            AniListFetchError.NETWORK
    }

    @Test
    fun `combined anilist error is most specific and never masked`() {
        LibraryImportLogic.combinedAniListError(emptyList()) shouldBe null
        LibraryImportLogic.combinedAniListError(
            listOf(AniListFetchError.NETWORK),
        ) shouldBe AniListFetchError.NETWORK
        LibraryImportLogic.combinedAniListError(
            listOf(AniListFetchError.RATE_LIMITED, AniListFetchError.PRIVATE_LIST),
        ) shouldBe AniListFetchError.PRIVATE_LIST
        LibraryImportLogic.combinedAniListError(
            listOf(AniListFetchError.PRIVATE_LIST, AniListFetchError.USER_NOT_FOUND),
        ) shouldBe AniListFetchError.USER_NOT_FOUND
    }
}
