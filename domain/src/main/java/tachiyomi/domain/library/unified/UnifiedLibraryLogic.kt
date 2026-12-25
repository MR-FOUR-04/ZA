package tachiyomi.domain.library.unified

import mihon.domain.extension.manga.model.MangaContentTier
import mihon.domain.extension.manga.model.MangaContentWarning
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.library.anime.LibraryAnime
import tachiyomi.domain.library.manga.LibraryManga
import tachiyomi.domain.library.manga.model.MangaLibrarySort
import tachiyomi.domain.work.AdultPolicy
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

    enum class StatusFilter {
        ALL,
        DOWNLOADED,
        READING,
        FAVORITES,
    }

    /** One row of the unified library, wrapping either a manga or an anime. */
    data class Entry(
        val manga: LibraryManga?,
        val anime: LibraryAnime?,
        val type: WorkType,
        /**
         * True only when [type] is known for sure (anime side, or a
         * manga type resolved from exact metadata). Unresolved manga
         * carries a placeholder [WorkType.MANGA] for filtering and
         * must not be badged with a type word.
         */
        val typeResolved: Boolean = true,
        val title: String,
        val lastActivity: Long,
        val dateAdded: Long,
        val unreadCount: Long,
        val totalCount: Long,
        val readCount: Long,
        val latestUpload: Long = 0,
        val fetchedAt: Long = 0,
        val downloadCount: Int = 0,
        val downloadSizeBytes: Long = 0L,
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
     * The user's own list order is preserved (manga order first,
     * anime-only lists appended in their relative order); a second
     * same-name list on one side keeps its own page instead of
     * overwriting the first list's page.
     */
    fun mergeCategories(
        mangaCategories: List<Category>,
        animeCategories: List<Category>,
    ): List<UnifiedCategory> {
        // Linked map: pages keep the order the user arranged
        // their lists in (manga order first, anime-only lists
        // appended in their own order), with the shared system
        // list pinned first. Alphabetical re-sorting here used
        // to silently discard the user's category order.
        val merged = linkedMapOf<String, UnifiedCategory>()

        fun putManga(category: Category) {
            val key = normalizedName(category)
            val existing = merged[key]
            when {
                existing == null -> merged[key] = UnifiedCategory(
                    key = key,
                    displayName = category.name,
                    mangaCategoryId = category.id,
                    animeCategoryId = null,
                    isSystem = category.isSystemCategory,
                )

                // A second manga list with the same name must
                // not overwrite the first: its titles would
                // vanish from every page. It gets its own page
                // under a distinct key instead.
                existing.mangaCategoryId != null && existing.mangaCategoryId != category.id -> {
                    val dupKey = "$key#manga-${category.id}"
                    merged[dupKey] = UnifiedCategory(
                        key = dupKey,
                        displayName = category.name,
                        mangaCategoryId = category.id,
                        animeCategoryId = null,
                        isSystem = category.isSystemCategory,
                    )
                }

                else -> merged[key] = existing.copy(mangaCategoryId = category.id)
            }
        }

        fun putAnime(category: Category) {
            val key = normalizedName(category)
            val existing = merged[key]
            when {
                existing == null -> merged[key] = UnifiedCategory(
                    key = key,
                    displayName = category.name,
                    mangaCategoryId = null,
                    animeCategoryId = category.id,
                    isSystem = category.isSystemCategory,
                )

                existing.animeCategoryId != null && existing.animeCategoryId != category.id -> {
                    val dupKey = "$key#anime-${category.id}"
                    merged[dupKey] = UnifiedCategory(
                        key = dupKey,
                        displayName = category.name,
                        mangaCategoryId = null,
                        animeCategoryId = category.id,
                        isSystem = category.isSystemCategory,
                    )
                }

                else -> merged[key] = existing.copy(animeCategoryId = category.id)
            }
        }

        mangaCategories.forEach(::putManga)
        animeCategories.forEach(::putAnime)

        // Stable sort: only the system list moves, to the front.
        return merged.values.sortedByDescending { it.isSystem }
    }

    /**
     * A manga-side entry starts unresolved: source language is never
     * a type signal in the library. The placeholder type only keeps
     * the entry under the Manga filter chip until exact metadata
     * resolves it; cards show no type word while unresolved.
     */
    fun mangaEntry(libraryManga: LibraryManga): Entry {
        return Entry(
            manga = libraryManga,
            anime = null,
            type = WorkType.MANGA,
            typeResolved = false,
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
    ): List<Entry> {
        val mangaEntries = category.mangaCategoryId
            ?.let { mangaByCategoryId[it].orEmpty() }
            .orEmpty()
            .map { mangaEntry(it) }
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

    /**
     * The production type-chip rule. An unresolved manga title
     * might be either manga or manhwa, so it matches both chips —
     * never neither. Anime entries are side-known and unaffected.
     * Manhua reads like manga, so it sits under the Manga chip;
     * its card still badges it as Manhua.
     */
    fun matchesTypeFilter(entry: Entry, filter: TypeFilter): Boolean {
        val unresolvedManga = !entry.isAnime && !entry.typeResolved
        return when (filter) {
            TypeFilter.ALL -> true

            TypeFilter.ANIME -> entry.type == WorkType.ANIME

            TypeFilter.MANHWA -> entry.type == WorkType.MANHWA || unresolvedManga

            TypeFilter.MANGA ->
                entry.type != WorkType.ANIME &&
                    (entry.type != WorkType.MANHWA || unresolvedManga)
        }
    }

    /** Status filter chip matching (All / Downloaded / Reading / Favorites). */
    fun matchesStatusFilter(entry: Entry, filter: StatusFilter): Boolean {
        return when (filter) {
            StatusFilter.ALL -> true
            StatusFilter.DOWNLOADED -> entry.downloadCount > 0
            StatusFilter.READING -> entry.readCount > 0 && entry.unreadCount > 0
            StatusFilter.FAVORITES -> entry.manga?.manga?.favorite == true || entry.anime?.anime?.favorite == true
        }
    }

    /**
     * Explicit-hentai hiding for one manga entry below the ALL
     * tier (owner policy 2026-12-25, see [AdultPolicy]): only a
     * literally hentai/pornographic work hides. Mature, ecchi,
     * violent, 18+-rated, adult-tagged and unknown works stay
     * visible, and an NSFW-declared source alone never hides.
     * [warning] is the installed source's declared warning, or
     * null when unknown (source not installed, or extension
     * managers not initialized yet): unknown provenance is not
     * NSFW evidence, so pre-init entries are never false-hidden
     * by the source arm. [entryGenres] are the entry's own genre
     * tags; [metadataGenres], [metadataAdult] and
     * [metadataConfidence] are the resolved metadata verdict,
     * which counts only at confidence 3.
     */
    fun mangaHiddenByTier(
        warning: MangaContentWarning?,
        tier: MangaContentTier,
        entryGenres: Collection<String>?,
        metadataGenres: Collection<String>?,
        metadataAdult: Boolean?,
        metadataConfidence: Int?,
    ): Boolean = hiddenByTier(
        warning,
        tier,
        entryGenres,
        metadataGenres,
        metadataAdult,
        metadataConfidence,
    )

    /** Anime twin of [mangaHiddenByTier]; the same explicit-only rule. */
    fun animeHiddenByTier(
        warning: MangaContentWarning?,
        tier: MangaContentTier,
        entryGenres: Collection<String>?,
        metadataGenres: Collection<String>?,
        metadataAdult: Boolean?,
        metadataConfidence: Int?,
    ): Boolean = hiddenByTier(
        warning,
        tier,
        entryGenres,
        metadataGenres,
        metadataAdult,
        metadataConfidence,
    )

    /**
     * Genre-less form for callers that only carry the conf-3
     * metadata adult flag: below ALL the entry hides only on
     * the combination arm (conf-3 adult metadata from an
     * NSFW-declared source). NSFW source alone and adult
     * metadata alone both stay visible.
     */
    fun mangaHiddenByTier(
        warning: MangaContentWarning?,
        tier: MangaContentTier,
        metadataAdult: Boolean?,
    ): Boolean = mangaHiddenByTier(
        warning = warning,
        tier = tier,
        entryGenres = null,
        metadataGenres = null,
        metadataAdult = metadataAdult,
        metadataConfidence = if (metadataAdult == null) null else 3,
    )

    /** Anime twin of the genre-less [mangaHiddenByTier]. */
    fun animeHiddenByTier(
        warning: MangaContentWarning?,
        tier: MangaContentTier,
        metadataAdult: Boolean?,
    ): Boolean = animeHiddenByTier(
        warning = warning,
        tier = tier,
        entryGenres = null,
        metadataGenres = null,
        metadataAdult = metadataAdult,
        metadataConfidence = if (metadataAdult == null) null else 3,
    )

    private fun hiddenByTier(
        warning: MangaContentWarning?,
        tier: MangaContentTier,
        entryGenres: Collection<String>?,
        metadataGenres: Collection<String>?,
        metadataAdult: Boolean?,
        metadataConfidence: Int?,
    ): Boolean {
        if (tier == MangaContentTier.ALL) return false
        return AdultPolicy.isExplicitHentai(
            entryGenres = entryGenres,
            metadataGenres = metadataGenres,
            metadataIsAdult = metadataAdult == true,
            metadataConfidence = metadataConfidence ?: 0,
            // Null warning = unknown provenance (uninstalled or
            // pre-init), never NSFW evidence.
            sourceIsNsfw = warning == MangaContentWarning.NSFW,
        )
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
        // Descending reverses only the primary key: reversing the
        // whole list also flipped the title tiebreak, so equal
        // entries (same unread count, same date) read Z-A.
        val primary = if (sort.isAscending) comparator else comparator.reversed()
        return entries.sortedWith(
            primary.thenBy(String.CASE_INSENSITIVE_ORDER) { it.title },
        )
    }

    /**
     * Library search across both sides: title and author,
     * token-AND (word order does not matter), normalized so
     * Arabic diacritics/tatweel, hamza and ta-marbuta variants,
     * apostrophes and punctuation do not hide a title the user
     * plainly typed ("readers viewpoint" finds "Omniscient
     * Reader's Viewpoint", an unvocalized Arabic query finds a
     * vocalized title).
     */
    fun searchEntries(entries: List<Entry>, query: String): List<Entry> {
        val tokens = normalizeForSearch(query).split(' ').filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return entries
        return entries.filter { entry ->
            val haystack = normalizeForSearch(
                entry.title + " " + (entry.manga?.manga?.author ?: entry.anime?.anime?.author ?: ""),
            )
            tokens.all { it in haystack }
        }
    }

    private fun normalizeForSearch(text: String): String {
        val builder = StringBuilder(text.length)
        for (char in text.lowercase()) {
            when {
                // Arabic vowel marks, superscript alef, tatweel.
                char in '\u064B'..'\u0652' || char == '\u0670' || char == '\u0640' -> Unit

                char == 'إ' || char == 'أ' || char == 'آ' -> builder.append('ا')

                char == 'ة' -> builder.append('ه')

                char == 'ى' -> builder.append('ي')

                char == 'ؤ' -> builder.append('و')

                char == 'ئ' -> builder.append('ي')

                // Apostrophes join instead of splitting: Reader's -> readers,
                // so a query typed without the apostrophe still matches.
                char == '\'' || char == '\u2019' || char == '`' -> Unit

                char.isLetterOrDigit() -> builder.append(char)

                else -> builder.append(' ')
            }
        }
        return builder.toString()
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
