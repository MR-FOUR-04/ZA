package tachiyomi.domain.library.unified

import tachiyomi.domain.category.model.Category
import tachiyomi.domain.library.anime.LibraryAnime
import tachiyomi.domain.library.manga.LibraryManga
import tachiyomi.domain.library.manga.model.MangaLibrarySort
import tachiyomi.domain.work.model.WorkType

/**
 * Pure merge/filter logic for Verse's unified library: anime and manga
 * favorites live in one list, each entry carrying its [WorkType] badge.
 * Kept free of Android and DI so it can be unit-tested directly.
 */
object UnifiedLibraryLogic {

    enum class TypeFilter {
        ALL,
        ANIME,
        MANGA,
        MANHWA,
    }

    /** One row of the unified library, wrapping either a manga or an anime. */
    data class Entry(
        val manga: LibraryManga?,
        val anime: LibraryAnime?,
        val type: WorkType,
        val title: String,
        val lastActivity: Long,
        val dateAdded: Long,
        val unreadCount: Long,
        val totalCount: Long,
        val readCount: Long,
        val latestUpload: Long = 0,
        val fetchedAt: Long = 0,
    ) {
        val isAnime: Boolean
            get() = anime != null

        /** Stable identity across both sides (ids only collide within a side). */
        val key: String
            get() = if (isAnime) "anime-${anime!!.id}" else "manga-${manga!!.id}"

        /** Reading/watching progress in 0f..1f; 0f when nothing is known. */
        val progress: Float
            get() = if (totalCount > 0) {
                (readCount.toFloat() / totalCount.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
    }

    /**
     * A library page: the manga and anime categories that share a name
     * (or the shared system category) merged into one tab.
     */
    data class UnifiedCategory(
        val key: String,
        val displayName: String,
        val mangaCategoryId: Long?,
        val animeCategoryId: Long?,
        val isSystem: Boolean,
    )

    private const val SYSTEM_KEY = "system"

    private fun normalizedName(category: Category): String {
        return if (category.isSystemCategory) {
            SYSTEM_KEY
        } else {
            category.name.trim().lowercase()
        }
    }

    /**
     * Merges manga and anime categories into unified pages. Categories with
     * the same name (case-insensitive) become one page holding both kinds;
     * the system category of each side merges into a single first page.
     * Manga order wins; anime-only categories keep their relative order
     * after the manga ones.
     */
    fun mergeCategories(
        mangaCategories: List<Category>,
        animeCategories: List<Category>,
    ): List<UnifiedCategory> {
        val merged = linkedMapOf<String, UnifiedCategory>()

        mangaCategories.forEach { category ->
            val key = normalizedName(category)
            merged[key] = UnifiedCategory(
                key = key,
                displayName = category.name,
                mangaCategoryId = category.id,
                animeCategoryId = null,
                isSystem = category.isSystemCategory,
            )
        }
        animeCategories.forEach { category ->
            val key = normalizedName(category)
            val existing = merged[key]
            merged[key] = if (existing == null) {
                UnifiedCategory(
                    key = key,
                    displayName = category.name,
                    mangaCategoryId = null,
                    animeCategoryId = category.id,
                    isSystem = category.isSystemCategory,
                )
            } else {
                existing.copy(animeCategoryId = category.id)
            }
        }

        return merged.values.sortedWith(
            compareByDescending<UnifiedCategory> { it.isSystem }
                .thenBy { it.displayName.lowercase() },
        )
    }

    /**
     * Classifies a manga-side entry from its source language: Korean
     * sources carry manhwa, Chinese sources manhua, everything else manga.
     * AniList format is not stored on library entries, so the source
     * language is the available signal; unknown languages stay manga.
     */
    fun classifyMangaType(sourceLanguage: String): WorkType {
        return when (sourceLanguage.lowercase()) {
            "ko" -> WorkType.MANHWA
            "zh", "zh-hans", "zh-hant", "zh-cn", "zh-tw" -> WorkType.MANHUA
            else -> WorkType.MANGA
        }
    }

    fun mangaEntry(libraryManga: LibraryManga, sourceLanguage: String): Entry {
        return Entry(
            manga = libraryManga,
            anime = null,
            type = classifyMangaType(sourceLanguage),
            title = libraryManga.manga.title,
            lastActivity = libraryManga.lastRead,
            dateAdded = libraryManga.manga.dateAdded,
            unreadCount = libraryManga.unreadCount,
            totalCount = libraryManga.totalChapters,
            readCount = libraryManga.readCount,
            latestUpload = libraryManga.latestUpload,
            fetchedAt = libraryManga.chapterFetchedAt,
        )
    }

    fun animeEntry(libraryAnime: LibraryAnime): Entry {
        return Entry(
            manga = null,
            anime = libraryAnime,
            type = WorkType.ANIME,
            title = libraryAnime.anime.title,
            lastActivity = libraryAnime.lastSeen,
            dateAdded = libraryAnime.anime.dateAdded,
            unreadCount = libraryAnime.unseenCount,
            totalCount = libraryAnime.totalCount,
            readCount = libraryAnime.seenCount,
            latestUpload = libraryAnime.latestUpload,
            fetchedAt = libraryAnime.episodeFetchedAt,
        )
    }

    /**
     * Entries of one unified page: manga of the page's manga category plus
     * anime of the page's anime category, newest activity first.
     */
    fun entriesForCategory(
        category: UnifiedCategory,
        mangaByCategoryId: Map<Long, List<LibraryManga>>,
        animeByCategoryId: Map<Long, List<LibraryAnime>>,
        mangaSourceLanguage: (Long) -> String,
    ): List<Entry> {
        val mangaEntries = category.mangaCategoryId
            ?.let { mangaByCategoryId[it].orEmpty() }
            .orEmpty()
            .map { mangaEntry(it, mangaSourceLanguage(it.manga.source)) }
        val animeEntries = category.animeCategoryId
            ?.let { animeByCategoryId[it].orEmpty() }
            .orEmpty()
            .map { animeEntry(it) }
        return sortEntries(mangaEntries + animeEntries)
    }

    /** Most recently read/watched first; ties broken by title. */
    fun sortEntries(entries: List<Entry>): List<Entry> {
        return entries.sortedWith(
            compareByDescending<Entry> { it.lastActivity }
                .thenByDescending { it.dateAdded }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title },
        )
    }

    fun matchesFilter(entry: Entry, filter: TypeFilter): Boolean {
        return when (filter) {
            TypeFilter.ALL -> true
            TypeFilter.ANIME -> entry.type == WorkType.ANIME
            TypeFilter.MANHWA -> entry.type == WorkType.MANHWA
            // Manhua and novels read like manga, so they sit under Manga.
            TypeFilter.MANGA -> entry.type != WorkType.ANIME && entry.type != WorkType.MANHWA
        }
    }

    fun filterEntries(entries: List<Entry>, filter: TypeFilter): List<Entry> {
        return if (filter == TypeFilter.ALL) entries else entries.filter { matchesFilter(it, filter) }
    }

    /**
     * Applies the shared library sort (the manga sort preference drives the
     * unified list). TrackerMean has no cross-side meaning and falls back to
     * alphabetical; Random uses [randomSeed] so the order is stable per seed.
     */
    fun sortEntries(entries: List<Entry>, sort: MangaLibrarySort, randomSeed: Int = 0): List<Entry> {
        val comparator: Comparator<Entry> = when (sort.type) {
            MangaLibrarySort.Type.Alphabetical,
            MangaLibrarySort.Type.TrackerMean,
            -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.title }
            MangaLibrarySort.Type.LastRead -> compareBy { it.lastActivity }
            MangaLibrarySort.Type.LastUpdate,
            MangaLibrarySort.Type.LatestChapter,
            -> compareBy { it.latestUpload }
            MangaLibrarySort.Type.UnreadCount -> compareBy { it.unreadCount }
            MangaLibrarySort.Type.TotalChapters -> compareBy { it.totalCount }
            MangaLibrarySort.Type.ChapterFetchDate -> compareBy { it.fetchedAt }
            MangaLibrarySort.Type.DateAdded -> compareBy { it.dateAdded }
            MangaLibrarySort.Type.Random -> return entries.shuffled(kotlin.random.Random(randomSeed))
        }
        val sorted = entries.sortedWith(comparator.thenBy(String.CASE_INSENSITIVE_ORDER) { it.title })
        return if (sort.isAscending) sorted else sorted.reversed()
    }

    /** Title search across both sides (case-insensitive substring). */
    fun searchEntries(entries: List<Entry>, query: String): List<Entry> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return entries
        return entries.filter { it.title.contains(trimmed, ignoreCase = true) }
    }

    /**
     * Continue row: started entries with something left, most recent
     * activity first. Deterministic — never algorithmically reordered.
     */
    fun continueEntries(entries: List<Entry>, limit: Int = 20): List<Entry> {
        return entries
            .filter { it.readCount > 0 && it.unreadCount > 0 }
            .sortedByDescending { it.lastActivity }
            .take(limit)
    }
}
