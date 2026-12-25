package eu.kanade.tachiyomi.data.backup.importer

import eu.kanade.tachiyomi.data.track.anilist.Anilist
import tachiyomi.domain.work.model.TitleNormalizer

/**
 * Pure matching / dedupe / preview logic for the one-tap library
 * import (Mihon / Tachiyomi / Aniyomi / Komikku backups and public
 * AniList lists). Kept free of Android and database types so the
 * rules that decide what is a duplicate, what is matched to an
 * installed source and what gets skipped are unit-testable.
 *
 * Identity rules, in order of strength:
 * 1. Exact entry identity: same kind + source id + url, compared
 *    byte-for-byte exactly as the backup restorers look entries up
 *    (`getMangaByUrlAndSourceId(url, source)`), so re-importing
 *    the same file can never duplicate an entry and a url that
 *    differs only in case or a trailing slash is a different
 *    entry, exactly as the restorer sees it.
 * 2. Normalized-title identity within the same kind. Season /
 *    part markers are NOT stripped here: "X Season 2" is a
 *    different work from "X" and must never be treated as its
 *    duplicate. [fuzzyTitleKey] keeps the stripped form for
 *    suggestions only. Blank titles never match anything.
 *
 * Nothing is ever dropped silently: every preview item ends up
 * imported, merged into an existing entry, skipped by the chosen
 * policy, or listed as failed / needs-source / orphan season in
 * the final report.
 */
enum class ImportWorkKind { MANGA, ANIME }

enum class ImportConflictPolicy {
    /** Import everything; existing progress only ever moves forward. */
    MERGE_FURTHEST,

    /** Skip works already in the library (exact or title match). */
    SKIP_EXISTING,
}

enum class ImportAction { IMPORT, SKIP_EXISTING, SKIP_FILE_DUPLICATE }

/** Why an entry could not be imported; localized by the UI. */
enum class ImportFailureReason {
    GENERIC,
    MANGA_CATEGORIES,
    ANIME_CATEGORIES,
    ORPHAN_SEASON,
}

/** An existing library entry an AniList work merges into (M15). */
data class ImportMergeTarget(
    val id: Long,
    val sourceId: Long,
    val url: String,
    val title: String,
)

data class ImportPreviewItem(
    val kind: ImportWorkKind,
    /** Index into the source list (backupManga / backupAnime). */
    val index: Int,
    val title: String,
    val sourceId: Long,
    val sourceName: String,
    val url: String,
    /** Chapters read / episodes seen carried by the import (seasons included). */
    val readCount: Int,
    /** Chapters / episodes carried by the import (seasons included). */
    val totalCount: Int,
    val categoryNames: List<String>,
    /** The work's source is installed in Verse right now. */
    val sourceInstalled: Boolean,
    /** Same source + url already in the library. */
    val exactDuplicate: Boolean,
    /** Same normalized title (any source) already in the library. */
    val titleDuplicate: Boolean,
    /** An earlier entry in the same file already covers this work. */
    val fileDuplicate: Boolean,
    /** Seasons folded into this anime work. */
    val seasonCount: Int = 0,
    /**
     * AniList pseudo-source work whose title already exists in the
     * library under a real source: progress + tracker merge into
     * that entry instead of creating a pseudo-source duplicate.
     */
    val mergeTarget: ImportMergeTarget? = null,
    /**
     * Anime only: at least one valid season in the file is not in
     * the library yet. Under SKIP_EXISTING the parent work is
     * skipped, but a genuinely new season still imports under the
     * existing parent instead of being lost with it.
     */
    val hasNewSeason: Boolean = false,
) {
    val duplicateInLibrary: Boolean get() = exactDuplicate || titleDuplicate
    val needsSource: Boolean get() = !sourceInstalled && mergeTarget == null
    val mergedIntoExisting: Boolean get() = mergeTarget != null
}

data class ImportPreview(
    val items: List<ImportPreviewItem>,
    val mangaCategoryCount: Int,
    val animeCategoryCount: Int,
    /** Season entries folded into their parent anime, not counted as works. */
    val seasonCount: Int,
    /** Seasons whose parent is missing from the file; reported, never vanished. */
    val orphanSeasonTitles: List<String> = emptyList(),
) {
    // Counts describe unique works: in-file duplicate losers are
    // merged into their winner, never counted twice.
    private val uniqueItems: List<ImportPreviewItem> get() = items.filter { !it.fileDuplicate }

    val workCount: Int get() = uniqueItems.size
    val mangaCount: Int get() = uniqueItems.count { it.kind == ImportWorkKind.MANGA }
    val animeCount: Int get() = uniqueItems.count { it.kind == ImportWorkKind.ANIME }
    val readCount: Int get() = uniqueItems.sumOf { it.readCount }
    val totalCount: Int get() = uniqueItems.sumOf { it.totalCount }
    val categoryCount: Int get() = mangaCategoryCount + animeCategoryCount
    val matchedCount: Int get() = uniqueItems.count { it.sourceInstalled }
    val needsSourceCount: Int get() = uniqueItems.count { it.needsSource }
    val duplicateCount: Int get() = uniqueItems.count { it.duplicateInLibrary }
    val mergedIntoExistingCount: Int get() = uniqueItems.count { it.mergedIntoExisting }
    val fileDuplicateCount: Int get() = items.count { it.fileDuplicate }
    val orphanSeasonCount: Int get() = orphanSeasonTitles.size

    fun importableCount(policy: ImportConflictPolicy): Int =
        items.count { LibraryImportLogic.decide(it, policy) == ImportAction.IMPORT }
}

data class ImportFailure(
    val kind: ImportWorkKind,
    val title: String,
    val reason: ImportFailureReason,
)

data class ImportReport(
    val imported: Int,
    /** AniList works merged into an existing library entry (M15). */
    val mergedIntoExisting: Int = 0,
    val skippedExisting: Int,
    val skippedFileDuplicates: Int,
    val cancelled: Boolean,
    val failures: List<ImportFailure>,
    /** Works actually imported whose source is not installed. */
    val needsSource: List<ImportPreviewItem>,
    /** Works whose synthetic progress rows hit the safety cap. */
    val truncatedProgress: List<String> = emptyList(),
) {
    val failed: Int get() = failures.size
}

/** Minimal shape of an incoming work, before preview classification. */
data class ImportCandidate(
    val kind: ImportWorkKind,
    val index: Int,
    val title: String,
    val sourceId: Long,
    val sourceName: String,
    val url: String,
    val readCount: Int,
    val totalCount: Int,
    val categoryNames: List<String>,
    val seasonCount: Int = 0,
    val mergeTarget: ImportMergeTarget? = null,
    val hasNewSeason: Boolean = false,
)

/** One existing entry an AniList work could merge into, with its progress. */
data class MergeTargetCandidate(
    val target: ImportMergeTarget,
    /** Chapters read / episodes seen already in the library entry. */
    val progress: Int,
)

/** Minimal shape of a backup anime entry for season classification. */
data class SeasonEntryRef(
    /** Index into the backup anime list. */
    val index: Int,
    val id: Long?,
    val parentId: Long?,
)

/**
 * Result of [LibraryImportLogic.classifySeasons]: seasons that
 * attach cleanly to a root parent, and season entries that cannot
 * attach anywhere (orphan, self-parent, nested under another
 * season, or part of a parent cycle). Invalid seasons are always
 * reported, never silently vanished.
 */
data class SeasonClassification(
    /** Parent entry index -> valid season entry indexes, in file order. */
    val validSeasonsByParentIndex: Map<Int, List<Int>>,
    /** Season entry indexes that cannot attach to any root parent. */
    val invalidSeasonIndexes: List<Int>,
) {
    val validSeasonCount: Int get() = validSeasonsByParentIndex.values.sumOf { it.size }
}

/** Why one AniList collection fetch failed; localized by the UI. */
enum class AniListFetchError {
    USER_NOT_FOUND,
    PRIVATE_LIST,
    RATE_LIMITED,
    SERVER,
    NETWORK,
}

object LibraryImportLogic {

    fun normalizeTitle(title: String): String {
        // TitleNormalizer folds case/diacritics/Arabic letters and
        // strips punctuation; join apostrophes the same way library
        // search does ("Reader's" -> "readers"). Season / part
        // markers stay: they distinguish different works.
        val joined = title.replace("'", "").replace("’", "")
        return TitleNormalizer.normalize(joined).trim()
    }

    /**
     * Season-stripped title key for fuzzy suggestions only. Never
     * use this for duplicate identity: season 2 is not season 1.
     */
    fun fuzzyTitleKey(kind: ImportWorkKind, title: String): String? {
        val stripped = SEASON_SUFFIX.replace(normalizeTitle(title), "").trim()
        return stripped.takeIf { it.isNotEmpty() }?.let { "${kind.name}|$it" }
    }

    /**
     * Exact identity, byte-for-byte as the restorers compare
     * (source id + url verbatim). No trimming, no case folding,
     * no trailing-slash removal.
     */
    fun exactKey(kind: ImportWorkKind, sourceId: Long, url: String): String =
        "${kind.name}|$sourceId|$url"

    /** Null for blank titles: they never match anything. */
    fun titleKey(kind: ImportWorkKind, title: String): String? =
        normalizeTitle(title).takeIf { it.isNotEmpty() }?.let { "${kind.name}|$it" }

    /**
     * Backup category references are category ORDER values, never
     * database ids (BackupCreator writes `categories.map { it.order }`
     * and the restorers resolve by order). Resolve names by order.
     */
    fun categoryNamesByOrder(
        orderRefs: List<Long>,
        orderToName: Map<Long, String>,
    ): List<String> = orderRefs.mapNotNull { orderToName[it] }.distinct()

    /**
     * AniList list status -> the app's tracker status codes, per
     * kind, using the Anilist tracker's own constants.
     */
    fun aniListStatusCode(kind: ImportWorkKind, status: String?): Int = when (status) {
        "CURRENT" -> when (kind) {
            ImportWorkKind.MANGA -> Anilist.READING
            ImportWorkKind.ANIME -> Anilist.WATCHING
        }

        "REPEATING" -> when (kind) {
            ImportWorkKind.MANGA -> Anilist.REREADING
            ImportWorkKind.ANIME -> Anilist.REWATCHING
        }

        "PLANNING" -> when (kind) {
            ImportWorkKind.MANGA -> Anilist.PLAN_TO_READ
            ImportWorkKind.ANIME -> Anilist.PLAN_TO_WATCH
        }

        "COMPLETED" -> Anilist.COMPLETED

        "PAUSED" -> Anilist.ON_HOLD

        "DROPPED" -> Anilist.DROPPED

        else -> when (kind) {
            ImportWorkKind.MANGA -> Anilist.READING
            ImportWorkKind.ANIME -> Anilist.WATCHING
        }
    }.toInt()

    /**
     * A COMPLETED AniList entry with progress 0 (common when the
     * user never tracked per-chapter) still means finished: when
     * the total is known, synthesize full progress so library and
     * tracker agree with the status.
     */
    fun effectiveAniListProgress(status: String?, progress: Int, total: Int): Int =
        if (status == "COMPLETED" && progress <= 0 && total > 0) total else progress.coerceAtLeast(0)

    /** Decodes the HTML entities AniList leaves in descriptions. */
    fun decodeHtmlEntities(text: String): String {
        if ('&' !in text) return text
        return ENTITY_REGEX.replace(text) { match ->
            val body = match.groupValues[1]
            when {
                body.startsWith("#x", ignoreCase = true) ->
                    body.drop(2).toIntOrNull(16)?.let(::codePointToString) ?: match.value

                body.startsWith("#") ->
                    body.drop(1).toIntOrNull()?.let(::codePointToString) ?: match.value

                else -> NAMED_ENTITIES[body.lowercase()] ?: match.value
            }
        }
    }

    private fun codePointToString(codePoint: Int): String? =
        if (codePoint in 1..0x10FFFF && codePoint !in 0xD800..0xDFFF) {
            String(Character.toChars(codePoint))
        } else {
            null
        }

    /**
     * Classifies [candidates] against the installed sources and the
     * current library. [existingExactKeys] / [existingTitleKeys]
     * are built with [exactKey] / [titleKey] from library favorites.
     * Within the file itself, the entry with the furthest progress
     * wins; losers are marked [ImportPreviewItem.fileDuplicate]
     * and their categories are unioned into the winner (the
     * importer likewise merges their chapters / tracking /
     * progress into the winner, so nothing they carried is lost).
     */
    fun buildPreview(
        candidates: List<ImportCandidate>,
        installedMangaSourceIds: Set<Long>,
        installedAnimeSourceIds: Set<Long>,
        existingExactKeys: Set<String>,
        existingTitleKeys: Set<String>,
        mangaCategoryCount: Int,
        animeCategoryCount: Int,
        seasonCount: Int,
        orphanSeasonTitles: List<String> = emptyList(),
    ): ImportPreview {
        val groups = candidates.groupBy { exactKey(it.kind, it.sourceId, it.url) }
        val winnerByExactKey = groups.mapValues { (_, group) ->
            group.maxWithOrNull(
                compareBy<ImportCandidate> { it.readCount }
                    .thenBy { it.totalCount }
                    .thenBy { -it.index },
            )!!.index
        }

        val items = candidates.map { candidate ->
            val key = exactKey(candidate.kind, candidate.sourceId, candidate.url)
            val isWinner = winnerByExactKey[key] == candidate.index
            val group = groups[key].orEmpty()
            ImportPreviewItem(
                kind = candidate.kind,
                index = candidate.index,
                title = candidate.title,
                sourceId = candidate.sourceId,
                sourceName = candidate.sourceName,
                url = candidate.url,
                // Winner carries the group's furthest progress.
                readCount = if (isWinner) {
                    group.maxOf { it.readCount }
                } else {
                    candidate.readCount
                },
                totalCount = if (isWinner) {
                    group.maxOf { it.totalCount }
                } else {
                    candidate.totalCount
                },
                categoryNames = if (isWinner) {
                    group.flatMap { it.categoryNames }.distinct()
                } else {
                    candidate.categoryNames
                },
                sourceInstalled = candidate.sourceId in when (candidate.kind) {
                    ImportWorkKind.MANGA -> installedMangaSourceIds
                    ImportWorkKind.ANIME -> installedAnimeSourceIds
                },
                exactDuplicate = key in existingExactKeys,
                titleDuplicate = titleKey(candidate.kind, candidate.title)
                    ?.let { it in existingTitleKeys } ?: false,
                fileDuplicate = !isWinner,
                seasonCount = candidate.seasonCount,
                mergeTarget = candidate.mergeTarget,
                hasNewSeason = candidate.hasNewSeason,
            )
        }
        return ImportPreview(
            items = items,
            mangaCategoryCount = mangaCategoryCount,
            animeCategoryCount = animeCategoryCount,
            seasonCount = seasonCount,
            orphanSeasonTitles = orphanSeasonTitles,
        )
    }

    fun decide(item: ImportPreviewItem, policy: ImportConflictPolicy): ImportAction = when {
        item.fileDuplicate -> ImportAction.SKIP_FILE_DUPLICATE

        // SKIP_EXISTING skips the work itself, but a new season
        // under an exactly-matching existing parent still imports:
        // skipping it would lose episodes the library does not
        // have. A title-only match has no known parent entry to
        // attach to, so it still skips whole.
        policy == ImportConflictPolicy.SKIP_EXISTING && item.duplicateInLibrary &&
            !(item.exactDuplicate && item.hasNewSeason) ->
            ImportAction.SKIP_EXISTING

        else -> ImportAction.IMPORT
    }

    /**
     * Classifies backup anime seasons. A season is valid only
     * when its parent is a root entry (no parent of its own) in
     * the same file. Everything else — parent missing (orphan),
     * parent is itself (self-parent), parent is another season
     * (nested), or a parent cycle with no root at all — is
     * invalid and must be reported, not vanished. When several
     * root entries share the parent id, the season attaches to
     * the first such root in file order, deterministically.
     */
    fun classifySeasons(entries: List<SeasonEntryRef>): SeasonClassification {
        val firstRootIndexById = mutableMapOf<Long, Int>()
        entries.forEach { entry ->
            val id = entry.id
            if (entry.parentId == null && id != null && id !in firstRootIndexById) {
                firstRootIndexById[id] = entry.index
            }
        }
        val valid = mutableMapOf<Int, MutableList<Int>>()
        val invalid = mutableListOf<Int>()
        entries.forEach { entry ->
            val parentId = entry.parentId ?: return@forEach
            val parentIndex = firstRootIndexById[parentId]
            if (parentIndex == null || entry.id == parentId) {
                invalid += entry.index
            } else {
                valid.getOrPut(parentIndex) { mutableListOf() } += entry.index
            }
        }
        return SeasonClassification(
            validSeasonsByParentIndex = valid,
            invalidSeasonIndexes = invalid,
        )
    }

    /**
     * Deterministic AniList merge target among same-normalized-
     * title library entries: an exact title match (trimmed,
     * case-insensitive) beats a merely normalized one, then the
     * entry with the most progress wins, then the lowest id.
     * Never depends on library iteration order.
     */
    fun chooseMergeTarget(
        incomingTitle: String,
        candidates: List<MergeTargetCandidate>,
    ): ImportMergeTarget? = candidates
        .maxWithOrNull(
            compareBy<MergeTargetCandidate> {
                it.target.title.trim().equals(incomingTitle.trim(), ignoreCase = true)
            }.thenBy { it.progress }
                .thenBy { -it.target.id },
        )
        ?.target

    /**
     * Maps an AniList HTTP / GraphQL failure to its real cause.
     * AniList answers many GraphQL errors with HTTP 400 and the
     * real status inside the body (`errors[].status`, e.g. 403
     * "Private User", 404 user not found), so the body must be
     * consulted before the HTTP code — short-circuiting on the
     * code alone made private / not-found unreachable.
     */
    fun aniListErrorKind(
        httpCode: Int,
        graphqlStatus: Int?,
        graphqlMessage: String?,
    ): AniListFetchError {
        val message = graphqlMessage.orEmpty()
        return when {
            httpCode == 429 || graphqlStatus == 429 -> AniListFetchError.RATE_LIMITED

            message.contains("private", ignoreCase = true) ||
                graphqlStatus == 403 || httpCode == 403 ->
                AniListFetchError.PRIVATE_LIST

            message.contains("not found", ignoreCase = true) ||
                graphqlStatus == 404 || httpCode == 404 ->
                AniListFetchError.USER_NOT_FOUND

            httpCode >= 500 || (graphqlStatus ?: 0) >= 500 -> AniListFetchError.SERVER

            else -> AniListFetchError.NETWORK
        }
    }

    /**
     * The most specific error among failed AniList sides, or null
     * when nothing failed. An empty-but-successful side must
     * never mask the other side's real error as "empty list".
     */
    fun combinedAniListError(errors: List<AniListFetchError>): AniListFetchError? = when {
        AniListFetchError.USER_NOT_FOUND in errors -> AniListFetchError.USER_NOT_FOUND
        AniListFetchError.PRIVATE_LIST in errors -> AniListFetchError.PRIVATE_LIST
        AniListFetchError.RATE_LIMITED in errors -> AniListFetchError.RATE_LIMITED
        AniListFetchError.SERVER in errors -> AniListFetchError.SERVER
        errors.isNotEmpty() -> AniListFetchError.NETWORK
        else -> null
    }

    private val SEASON_SUFFIX = Regex(
        """\s+(season|part|cour)\s+\d+$|\s+\d+(st|nd|rd|th)\s+season$""",
    )

    private val ENTITY_REGEX = Regex("""&(#x[0-9a-fA-F]+|#\d+|[a-zA-Z]+);""")

    private val NAMED_ENTITIES = mapOf(
        "amp" to "&",
        "lt" to "<",
        "gt" to ">",
        "quot" to "\"",
        "apos" to "'",
        "nbsp" to " ",
        "hellip" to "…",
        "mdash" to "—",
        "ndash" to "–",
        "lsquo" to "‘",
        "rsquo" to "’",
        "ldquo" to "“",
        "rdquo" to "”",
    )
}
