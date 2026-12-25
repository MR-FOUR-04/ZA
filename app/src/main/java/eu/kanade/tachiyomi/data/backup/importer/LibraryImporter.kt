package eu.kanade.tachiyomi.data.backup.importer

import android.content.Context
import android.net.Uri
import eu.kanade.tachiyomi.data.backup.BackupDecoder
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupAnime
import eu.kanade.tachiyomi.data.backup.models.BackupAnimeTracking
import eu.kanade.tachiyomi.data.backup.models.BackupChapter
import eu.kanade.tachiyomi.data.backup.models.BackupEpisode
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.models.BackupTracking
import eu.kanade.tachiyomi.data.backup.restore.restorers.AnimeCategoriesRestorer
import eu.kanade.tachiyomi.data.backup.restore.restorers.AnimeRestorer
import eu.kanade.tachiyomi.data.backup.restore.restorers.MangaCategoriesRestorer
import eu.kanade.tachiyomi.data.backup.restore.restorers.MangaRestorer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import tachiyomi.data.handlers.anime.AnimeDatabaseHandler
import tachiyomi.data.handlers.manga.MangaDatabaseHandler
import tachiyomi.domain.entries.anime.interactor.GetAnimeFavorites
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.entries.manga.interactor.GetMangaFavorites
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.items.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.items.episode.interactor.GetEpisodesByAnimeId
import tachiyomi.domain.source.anime.service.AnimeSourceManager
import tachiyomi.domain.source.manga.service.MangaSourceManager
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * Orchestrates the one-tap library import on top of the existing
 * backup restorers, which already merge entries, chapters /
 * episodes, history, categories and trackers idempotently and
 * only move progress forward. What this layer adds over a plain
 * restore:
 *
 * - a preview classified against installed sources and the
 *   current library (matched / needs-source / duplicates),
 * - a conflict policy (merge furthest progress, or skip works
 *   already in the library),
 * - in-file duplicates merged into their winner (categories,
 *   tracking, chapters/episodes, history) instead of dropped,
 * - AniList works that already exist under a real source merged
 *   into that entry instead of duplicated under a pseudo-source,
 * - anime seasons restored with their episodes/categories/
 *   tracking under the corrected parent, orphan seasons reported,
 * - foreground progress with cancellation between entries, and
 * - an honest final report: imported / merged / skipped / failed
 *   with localized reasons, plus needs-source works that were
 *   actually imported, for one-tap unified search.
 *
 * Works whose source is not installed are still imported with
 * their backup metadata (title, cover, progress, categories)
 * under their original source id — the library shows them via
 * the stub source — never silently dropped. App settings,
 * extension stores and source preferences from a foreign backup
 * are deliberately NOT imported: this is a library migration,
 * not a settings clone.
 */
class LibraryImporter(
    private val context: Context,
    private val mangaRestorer: MangaRestorer = MangaRestorer(),
    private val animeRestorer: AnimeRestorer = AnimeRestorer(),
    private val mangaCategoriesRestorer: MangaCategoriesRestorer = MangaCategoriesRestorer(),
    private val animeCategoriesRestorer: AnimeCategoriesRestorer = AnimeCategoriesRestorer(),
    private val getMangaFavorites: GetMangaFavorites = Injekt.get(),
    private val getAnimeFavorites: GetAnimeFavorites = Injekt.get(),
    private val mangaSourceManager: MangaSourceManager = Injekt.get(),
    private val animeSourceManager: AnimeSourceManager = Injekt.get(),
    private val mangaHandler: MangaDatabaseHandler = Injekt.get(),
    private val animeHandler: AnimeDatabaseHandler = Injekt.get(),
    private val getChaptersByMangaId: GetChaptersByMangaId = Injekt.get(),
    private val getEpisodesByAnimeId: GetEpisodesByAnimeId = Injekt.get(),
) {

    /** Decodes a .tachibk / .proto.gz backup with the restore size bound. */
    suspend fun loadBackup(uri: Uri): Backup = withContext(Dispatchers.IO) {
        BackupDecoder(context).decode(uri, MAX_BACKUP_BYTES)
    }

    suspend fun preview(backup: Backup): ImportPreview = withContext(Dispatchers.IO) {
        val mangaFavorites = getMangaFavorites.await()
        val animeFavorites = getAnimeFavorites.await()
        val existingExactKeys = buildSet {
            mangaFavorites.forEach {
                add(LibraryImportLogic.exactKey(ImportWorkKind.MANGA, it.source, it.url))
            }
            animeFavorites.forEach {
                add(LibraryImportLogic.exactKey(ImportWorkKind.ANIME, it.source, it.url))
            }
        }
        val existingTitleKeys = buildSet {
            mangaFavorites.forEach {
                LibraryImportLogic.titleKey(ImportWorkKind.MANGA, it.title)?.let(::add)
            }
            animeFavorites.forEach {
                LibraryImportLogic.titleKey(ImportWorkKind.ANIME, it.title)?.let(::add)
            }
        }
        // AniList pseudo-source works merge into a same-title real
        // entry instead of duplicating under the pseudo-source.
        // Keep every match: the target is chosen deterministically
        // (exact title, then most progress, then lowest id), never
        // by library iteration order.
        val mangaByTitleKey = mangaFavorites
            .mapNotNull { fav ->
                LibraryImportLogic.titleKey(ImportWorkKind.MANGA, fav.title)
                    ?.let { it to fav }
            }
            .groupBy({ it.first }, { it.second })
        val animeByTitleKey = animeFavorites
            .mapNotNull { fav ->
                LibraryImportLogic.titleKey(ImportWorkKind.ANIME, fav.title)
                    ?.let { it to fav }
            }
            .groupBy({ it.first }, { it.second })

        val mangaSourceNames = backup.backupSources.associate { it.sourceId to it.name }
        val animeSourceNames = backup.backupAnimeSources.associate { it.sourceId to it.name }
        // Category references in a backup are ORDER values.
        val mangaCategoryNamesByOrder = backup.backupCategories
            .associate { it.order to it.name }
        val animeCategoryNamesByOrder = backup.backupAnimeCategories
            .associate { it.order to it.name }

        // A season attaches only to a root parent in the file.
        // Orphan, self-parent, nested and cyclic seasons are
        // invalid: reported in preview and final report, never
        // silently vanished.
        val seasonClassification = LibraryImportLogic.classifySeasons(
            backup.backupAnime.mapIndexed { index, anime ->
                SeasonEntryRef(index, anime.id, anime.parentId)
            },
        )
        val invalidSeasons = seasonClassification.invalidSeasonIndexes
            .map { backup.backupAnime[it] }

        // Valid seasons belong to their parent work; when the
        // parent itself is an in-file duplicate, its seasons are
        // attributed to the group winner so preview counts match
        // what the import actually merges into the winner.
        val rootIndexes = backup.backupAnime.indices
            .filter { backup.backupAnime[it].parentId == null }
        val rootGroups = rootIndexes.groupBy { index ->
            val anime = backup.backupAnime[index]
            LibraryImportLogic.exactKey(ImportWorkKind.ANIME, anime.source, anime.url)
        }
        val winnerRootByExactKey = rootGroups.mapValues { (_, group) ->
            group.maxWithOrNull(
                compareBy<Int> {
                    backup.backupAnime[it].episodes.count { episode -> episode.seen }
                }.thenBy { backup.backupAnime[it].episodes.size }
                    .thenBy { -it },
            )!!
        }
        fun groupSeasonIndexes(rootIndex: Int): List<Int> {
            val anime = backup.backupAnime[rootIndex]
            val key = LibraryImportLogic.exactKey(
                ImportWorkKind.ANIME,
                anime.source,
                anime.url,
            )
            return rootGroups[key].orEmpty().flatMap { parentIndex ->
                seasonClassification.validSeasonsByParentIndex[parentIndex].orEmpty()
            }
        }

        val candidates = mutableListOf<ImportCandidate>()
        backup.backupManga.forEachIndexed { index, manga ->
            candidates += ImportCandidate(
                kind = ImportWorkKind.MANGA,
                index = index,
                title = manga.title,
                sourceId = manga.source,
                sourceName = mangaSourceNames[manga.source]
                    ?: mangaSourceManager.get(manga.source)?.name
                    ?: "",
                url = manga.url,
                readCount = manga.chapters.count { it.read },
                totalCount = manga.chapters.size,
                categoryNames = LibraryImportLogic.categoryNamesByOrder(
                    manga.categories,
                    mangaCategoryNamesByOrder,
                ),
                mergeTarget = mangaMergeTarget(manga, existingExactKeys, mangaByTitleKey),
            )
        }
        backup.backupAnime.forEachIndexed { index, anime ->
            // Season entries fold into their parent work; invalid
            // seasons are reported separately, never vanished.
            if (anime.parentId != null) return@forEachIndexed
            val key = LibraryImportLogic.exactKey(
                ImportWorkKind.ANIME,
                anime.source,
                anime.url,
            )
            val isGroupWinner = winnerRootByExactKey[key] == index
            val seasons = if (isGroupWinner) {
                groupSeasonIndexes(index).map { backup.backupAnime[it] }
            } else {
                emptyList()
            }
            candidates += ImportCandidate(
                kind = ImportWorkKind.ANIME,
                index = index,
                title = anime.title,
                sourceId = anime.source,
                sourceName = animeSourceNames[anime.source]
                    ?: animeSourceManager.get(anime.source)?.name
                    ?: "",
                url = anime.url,
                readCount = anime.episodes.count { it.seen } +
                    seasons.sumOf { season -> season.episodes.count { it.seen } },
                totalCount = anime.episodes.size +
                    seasons.sumOf { it.episodes.size },
                categoryNames = LibraryImportLogic.categoryNamesByOrder(
                    anime.categories,
                    animeCategoryNamesByOrder,
                ),
                seasonCount = seasons.size,
                mergeTarget = animeMergeTarget(anime, existingExactKeys, animeByTitleKey),
                hasNewSeason = seasons.any { season ->
                    LibraryImportLogic.exactKey(
                        ImportWorkKind.ANIME,
                        season.source,
                        season.url,
                    ) !in existingExactKeys
                },
            )
        }

        LibraryImportLogic.buildPreview(
            candidates = candidates,
            installedMangaSourceIds = mangaSourceManager.getCatalogueSources()
                .map { it.id }.toSet(),
            installedAnimeSourceIds = animeSourceManager.getAll()
                .map { it.id }.toSet(),
            existingExactKeys = existingExactKeys,
            existingTitleKeys = existingTitleKeys,
            mangaCategoryCount = backup.backupCategories.map { it.name }.distinct().size,
            animeCategoryCount = backup.backupAnimeCategories.map { it.name }.distinct().size,
            seasonCount = seasonClassification.validSeasonCount,
            orphanSeasonTitles = invalidSeasons.map { it.title },
        )
    }

    /**
     * AniList manga whose title already exists under a real
     * source merges into that entry. Deterministic choice among
     * same-title entries: exact title, then most chapters read,
     * then lowest id. Pseudo-source entries are only chosen when
     * no real-source entry matches.
     */
    private suspend fun mangaMergeTarget(
        manga: BackupManga,
        existingExactKeys: Set<String>,
        mangaByTitleKey: Map<String, List<Manga>>,
    ): ImportMergeTarget? {
        if (manga.source != AniListPublicListClient.ANILIST_SOURCE_ID) return null
        val exact = LibraryImportLogic.exactKey(
            ImportWorkKind.MANGA,
            manga.source,
            manga.url,
        )
        if (exact in existingExactKeys) return null
        val key = LibraryImportLogic.titleKey(ImportWorkKind.MANGA, manga.title)
            ?: return null
        val matches = mangaByTitleKey[key].orEmpty()
        val realMatches = matches.filter {
            it.source != AniListPublicListClient.ANILIST_SOURCE_ID
        }
        val pool = realMatches.ifEmpty { matches }
        if (pool.isEmpty()) return null
        val candidates = pool.map { fav ->
            MergeTargetCandidate(
                target = ImportMergeTarget(fav.id, fav.source, fav.url, fav.title),
                progress = if (pool.size > 1) {
                    getChaptersByMangaId.await(fav.id).count { it.read }
                } else {
                    0
                },
            )
        }
        return LibraryImportLogic.chooseMergeTarget(manga.title, candidates)
    }

    /** Anime twin of [mangaMergeTarget]; root entries preferred over seasons. */
    private suspend fun animeMergeTarget(
        anime: BackupAnime,
        existingExactKeys: Set<String>,
        animeByTitleKey: Map<String, List<Anime>>,
    ): ImportMergeTarget? {
        if (anime.source != AniListPublicListClient.ANILIST_SOURCE_ID) return null
        val exact = LibraryImportLogic.exactKey(
            ImportWorkKind.ANIME,
            anime.source,
            anime.url,
        )
        if (exact in existingExactKeys) return null
        val key = LibraryImportLogic.titleKey(ImportWorkKind.ANIME, anime.title)
            ?: return null
        val matches = animeByTitleKey[key].orEmpty()
        val realRoots = matches.filter {
            it.source != AniListPublicListClient.ANILIST_SOURCE_ID && it.parentId == null
        }
        val realMatches = matches.filter {
            it.source != AniListPublicListClient.ANILIST_SOURCE_ID
        }
        val pool = realRoots.ifEmpty { realMatches }.ifEmpty { matches }
        if (pool.isEmpty()) return null
        val candidates = pool.map { fav ->
            MergeTargetCandidate(
                target = ImportMergeTarget(fav.id, fav.source, fav.url, fav.title),
                progress = if (pool.size > 1) {
                    getEpisodesByAnimeId.await(fav.id).count { it.seen }
                } else {
                    0
                },
            )
        }
        return LibraryImportLogic.chooseMergeTarget(anime.title, candidates)
    }

    /**
     * Runs the import. [onProgress] fires after every entry with
     * (done, total, currentTitle). Cancellation stops between
     * entries; entries already imported stay imported (the merge
     * is idempotent, so re-running finishes the job safely).
     *
     * The report is built and returned OUTSIDE the IO
     * [withContext]: catching CancellationException inside a
     * cancelled withContext still rethrows on exit, which used
     * to freeze the UI on the importing state forever. Returning
     * the cancelled report normally lets the caller reach its
     * Done state with honest counts.
     */
    suspend fun import(
        backup: Backup,
        preview: ImportPreview,
        policy: ImportConflictPolicy,
        onProgress: (done: Int, total: Int, currentTitle: String) -> Unit,
    ): ImportReport {
        var imported = 0
        var mergedIntoExisting = 0
        var skippedExisting = 0
        var skippedFileDuplicates = 0
        var cancelled = false
        val failures = mutableListOf<ImportFailure>()
        val needsSource = mutableListOf<ImportPreviewItem>()
        val truncatedProgress = mutableListOf<String>()

        try {
            withContext(Dispatchers.IO) {
                currentCoroutineContext().ensureActive()
                // Categories first so entry category links resolve —
                // but only when something will actually import, so a
                // fully-skipped or immediately-cancelled import does
                // not create empty categories. A category failure is
                // recorded in the report, never swallowed, and does
                // not abort the entries themselves.
                if (preview.importableCount(policy) > 0) {
                    try {
                        mangaCategoriesRestorer(backup.backupCategories)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        failures += ImportFailure(
                            ImportWorkKind.MANGA,
                            "",
                            ImportFailureReason.MANGA_CATEGORIES,
                        )
                    }
                    try {
                        animeCategoriesRestorer(backup.backupAnimeCategories)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        failures += ImportFailure(
                            ImportWorkKind.ANIME,
                            "",
                            ImportFailureReason.ANIME_CATEGORIES,
                        )
                    }
                }

                val total = preview.items.size
                preview.items.forEachIndexed { position, item ->
                    currentCoroutineContext().ensureActive()
                    when (LibraryImportLogic.decide(item, policy)) {
                        ImportAction.SKIP_EXISTING -> skippedExisting++

                        ImportAction.SKIP_FILE_DUPLICATE -> skippedFileDuplicates++

                        ImportAction.IMPORT -> {
                            try {
                                importItem(backup, preview, item, policy)
                                if (item.mergedIntoExisting) {
                                    mergedIntoExisting++
                                } else {
                                    imported++
                                    // A season-only import's parent is
                                    // already in the library, not a
                                    // needs-source work.
                                    if (item.needsSource && !item.exactDuplicate) {
                                        needsSource += item
                                    }
                                }
                                if (isProgressTruncated(backup, item)) {
                                    truncatedProgress += item.title
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                failures += ImportFailure(
                                    kind = item.kind,
                                    title = item.title,
                                    reason = ImportFailureReason.GENERIC,
                                )
                            }
                        }
                    }
                    onProgress(position + 1, total, item.title)
                }

                // Invalid seasons (orphan / self-parent / nested /
                // cyclic) could not attach to any root parent in the
                // file; report them instead of vanishing them.
                preview.orphanSeasonTitles.forEach { title ->
                    failures += ImportFailure(
                        ImportWorkKind.ANIME,
                        title,
                        ImportFailureReason.ORPHAN_SEASON,
                    )
                }
            }
        } catch (e: CancellationException) {
            cancelled = true
        }

        return ImportReport(
            imported = imported,
            mergedIntoExisting = mergedIntoExisting,
            skippedExisting = skippedExisting,
            skippedFileDuplicates = skippedFileDuplicates,
            cancelled = cancelled,
            failures = failures,
            needsSource = needsSource,
            truncatedProgress = truncatedProgress,
        )
    }

    private suspend fun importItem(
        backup: Backup,
        preview: ImportPreview,
        item: ImportPreviewItem,
        policy: ImportConflictPolicy,
    ) {
        // In-file duplicate losers merge into the winner.
        val loserIndexes = preview.items
            .filter {
                it.fileDuplicate && it.kind == item.kind &&
                    LibraryImportLogic.exactKey(it.kind, it.sourceId, it.url) ==
                    LibraryImportLogic.exactKey(item.kind, item.sourceId, item.url)
            }
            .map { it.index }

        when (item.kind) {
            ImportWorkKind.MANGA -> {
                val merged = mergeManga(
                    winner = backup.backupManga[item.index],
                    losers = loserIndexes.map { backup.backupManga[it] },
                )
                val target = item.mergeTarget
                if (target == null) {
                    mangaRestorer.restore(merged, backup.backupCategories)
                } else {
                    // Merge into the existing real entry: same
                    // source+url, no synthetic AniList chapters;
                    // progress is applied to its real chapters.
                    // Existing metadata (title, dateAdded, cover)
                    // is preserved; only tracker/categories merge.
                    mangaRestorer.restore(
                        merged.copy(
                            source = target.sourceId,
                            url = target.url,
                            chapters = emptyList(),
                            history = emptyList(),
                        ),
                        backup.backupCategories,
                        preserveExistingMetadata = true,
                    )
                    val progress = merged.tracking.maxOfOrNull { it.lastChapterRead } ?: 0f
                    if (progress > 0f) markChaptersRead(target.id, progress.toDouble())
                }
            }

            ImportWorkKind.ANIME -> {
                val winner = backup.backupAnime[item.index]
                val losers = loserIndexes.map { backup.backupAnime[it] }
                val merged = mergeAnime(winner, losers)
                // Only valid seasons (root parent in the file)
                // attach here; invalid ones were already reported
                // from the preview classification. Seasons of
                // in-file duplicate losers merge into the winner.
                val classification = LibraryImportLogic.classifySeasons(
                    backup.backupAnime.mapIndexed { index, anime ->
                        SeasonEntryRef(index, anime.id, anime.parentId)
                    },
                )
                val seasons = (listOf(item.index) + loserIndexes)
                    .flatMap { parentIndex ->
                        classification.validSeasonsByParentIndex[parentIndex].orEmpty()
                    }
                    .map { backup.backupAnime[it] }
                    .groupBy { LibraryImportLogic.exactKey(item.kind, it.source, it.url) }
                    .values
                    .map { group -> mergeAnime(group.first(), group.drop(1)) }
                val target = item.mergeTarget
                // SKIP_EXISTING with a genuinely new season: the
                // parent work itself is skipped (metadata and its
                // own details untouched), only the seasons import
                // under the existing parent.
                val seasonsOnly = policy == ImportConflictPolicy.SKIP_EXISTING &&
                    item.exactDuplicate && item.hasNewSeason && target == null
                if (target == null) {
                    animeRestorer.restore(
                        merged,
                        backup.backupAnimeCategories,
                        seasons,
                        preserveExistingMetadata = seasonsOnly,
                        restoreParentDetails = !seasonsOnly,
                    )
                } else {
                    // Existing metadata (title, dateAdded, cover,
                    // backgroundUrl, seasonNumber) is preserved;
                    // only tracker/categories/progress merge.
                    animeRestorer.restore(
                        copyAnime(
                            merged,
                            source = target.sourceId,
                            url = target.url,
                            episodes = emptyList(),
                            history = emptyList(),
                        ),
                        backup.backupAnimeCategories,
                        emptyList(),
                        preserveExistingMetadata = true,
                    )
                    val progress = merged.tracking.maxOfOrNull { it.lastEpisodeSeen } ?: 0f
                    if (progress > 0f) markEpisodesSeen(target.id, progress.toDouble())
                }
            }
        }
    }

    /** Marks existing chapters up to [progress] read; progress only moves forward. */
    private suspend fun markChaptersRead(mangaId: Long, progress: Double) {
        val toUpdate = getChaptersByMangaId.await(mangaId)
            .filter { it.chapterNumber > 0.0 && it.chapterNumber <= progress && !it.read }
        if (toUpdate.isEmpty()) return
        mangaHandler.await(true) {
            toUpdate.forEach { chapter ->
                chaptersQueries.update(
                    mangaId = null,
                    url = null,
                    name = null,
                    scanlator = null,
                    read = true,
                    bookmark = chapter.bookmark,
                    lastPageRead = chapter.lastPageRead,
                    chapterNumber = null,
                    sourceOrder = null,
                    dateFetch = null,
                    dateUpload = null,
                    chapterId = chapter.id,
                    version = chapter.version,
                    isSyncing = 0,
                    memo = chapter.memo,
                )
            }
        }
    }

    /** Marks existing episodes up to [progress] seen; progress only moves forward. */
    private suspend fun markEpisodesSeen(animeId: Long, progress: Double) {
        val toUpdate = getEpisodesByAnimeId.await(animeId)
            .filter { it.episodeNumber > 0.0 && it.episodeNumber <= progress && !it.seen }
        if (toUpdate.isEmpty()) return
        animeHandler.await(true) {
            toUpdate.forEach { episode ->
                episodesQueries.update(
                    animeId = null,
                    url = null,
                    name = null,
                    scanlator = null,
                    summary = null,
                    previewUrl = null,
                    seen = true,
                    bookmark = episode.bookmark,
                    fillermark = episode.fillermark,
                    lastSecondSeen = episode.lastSecondSeen,
                    totalSeconds = episode.totalSeconds,
                    episodeNumber = null,
                    sourceOrder = null,
                    dateFetch = null,
                    dateUpload = null,
                    episodeId = episode.id,
                    version = episode.version,
                    isSyncing = 0,
                    memo = episode.memo,
                )
            }
        }
    }

    private fun isProgressTruncated(backup: Backup, item: ImportPreviewItem): Boolean {
        if (item.sourceId != AniListPublicListClient.ANILIST_SOURCE_ID) return false
        return when (item.kind) {
            ImportWorkKind.MANGA -> {
                val entry = backup.backupManga[item.index]
                val progress = entry.tracking.maxOfOrNull { it.lastChapterRead } ?: 0f
                entry.chapters.size >= MAX_PROGRESS_ROWS && progress > entry.chapters.size
            }

            ImportWorkKind.ANIME -> {
                val entry = backup.backupAnime[item.index]
                val progress = entry.tracking.maxOfOrNull { it.lastEpisodeSeen } ?: 0f
                entry.episodes.size >= MAX_PROGRESS_ROWS && progress > entry.episodes.size
            }
        }
    }

    // ---- In-file duplicate merging (losers into winner) ----

    private fun mergeManga(winner: BackupManga, losers: List<BackupManga>): BackupManga {
        if (losers.isEmpty()) return winner
        val all = listOf(winner) + losers
        return winner.copy(
            favorite = all.any { it.favorite },
            chapters = mergeChapters(all.flatMap { it.chapters }),
            categories = all.flatMap { it.categories }.distinct(),
            tracking = mergeMangaTracking(all.flatMap { it.tracking }),
            history = all.flatMap { it.history }
                .groupBy { it.url }
                .values
                .map { group -> group.maxByOrNull { it.lastRead }!! },
            excludedScanlators = all.flatMap { it.excludedScanlators }.distinct(),
        )
    }

    private fun mergeChapters(chapters: List<BackupChapter>): List<BackupChapter> =
        chapters.groupBy { it.url }.values.map { group ->
            val base = group.maxByOrNull { it.lastPageRead } ?: group.first()
            base.copy(
                read = group.any { it.read },
                bookmark = group.any { it.bookmark },
                lastPageRead = group.maxOf { it.lastPageRead },
            )
        }

    private fun mergeMangaTracking(
        tracking: List<BackupTracking>,
    ): List<BackupTracking> = tracking.groupBy { it.syncId }.values.map { group ->
        val base = group.maxByOrNull { it.lastChapterRead } ?: group.first()
        base.copy(
            libraryId = group.firstOrNull { it.libraryId != 0L }?.libraryId ?: base.libraryId,
            lastChapterRead = group.maxOf { it.lastChapterRead },
            totalChapters = group.maxOf { it.totalChapters },
            score = group.maxOf { it.score },
        )
    }

    private fun mergeAnime(winner: BackupAnime, losers: List<BackupAnime>): BackupAnime {
        if (losers.isEmpty()) return winner
        val all = listOf(winner) + losers
        return copyAnime(
            winner,
            episodes = mergeEpisodes(all.flatMap { it.episodes }),
            categories = all.flatMap { it.categories }.distinct(),
            tracking = mergeAnimeTracking(all.flatMap { it.tracking }),
            favorite = all.any { it.favorite },
            history = all.flatMap { it.history }
                .groupBy { it.url }
                .values
                .map { group -> group.maxByOrNull { it.lastRead }!! },
        )
    }

    /** BackupAnime is a plain class (no copy()); rebuild it field by field. */
    private fun copyAnime(
        anime: BackupAnime,
        source: Long = anime.source,
        url: String = anime.url,
        episodes: List<BackupEpisode> = anime.episodes,
        categories: List<Long> = anime.categories,
        tracking: List<BackupAnimeTracking> = anime.tracking,
        favorite: Boolean = anime.favorite,
        history: List<eu.kanade.tachiyomi.data.backup.models.BackupAnimeHistory> = anime.history,
    ): BackupAnime = BackupAnime(
        source = source,
        url = url,
        title = anime.title,
        artist = anime.artist,
        author = anime.author,
        description = anime.description,
        genre = anime.genre,
        status = anime.status,
        thumbnailUrl = anime.thumbnailUrl,
        dateAdded = anime.dateAdded,
        episodes = episodes,
        categories = categories,
        tracking = tracking,
        favorite = favorite,
        episodeFlags = anime.episodeFlags,
        viewer_flags = anime.viewer_flags,
        history = history,
        updateStrategy = anime.updateStrategy,
        lastModifiedAt = anime.lastModifiedAt,
        favoriteModifiedAt = anime.favoriteModifiedAt,
        version = anime.version,
        memo = anime.memo,
        backgroundUrl = anime.backgroundUrl,
        parentId = anime.parentId,
        id = anime.id,
        seasonFlags = anime.seasonFlags,
        seasonNumber = anime.seasonNumber,
        seasonSourceOrder = anime.seasonSourceOrder,
        fetchType = anime.fetchType,
    )

    /**
     * BackupEpisode is a plain class (no copy(), ByteArray memo),
     * so the merged episode is rebuilt field by field: seen /
     * bookmark / fillermark OR across duplicates, furthest
     * lastSecondSeen / totalSeconds wins, everything else from
     * the furthest-progress copy with non-null fallbacks.
     */
    private fun mergeEpisodes(episodes: List<BackupEpisode>): List<BackupEpisode> =
        episodes.groupBy { it.url }.values.map { group ->
            val base = group.maxByOrNull { it.lastSecondSeen } ?: group.first()
            BackupEpisode(
                url = base.url,
                name = base.name,
                scanlator = base.scanlator
                    ?: group.firstNotNullOfOrNull { it.scanlator },
                seen = group.any { it.seen },
                bookmark = group.any { it.bookmark },
                lastSecondSeen = group.maxOf { it.lastSecondSeen },
                totalSeconds = group.maxOf { it.totalSeconds },
                dateFetch = base.dateFetch,
                dateUpload = base.dateUpload,
                episodeNumber = base.episodeNumber,
                sourceOrder = base.sourceOrder,
                lastModifiedAt = group.maxOf { it.lastModifiedAt },
                version = base.version,
                memo = base.memo.copyOf(),
                fillermark = group.any { it.fillermark },
                summary = base.summary
                    ?: group.firstNotNullOfOrNull { it.summary },
                previewUrl = base.previewUrl
                    ?: group.firstNotNullOfOrNull { it.previewUrl },
            )
        }

    private fun mergeAnimeTracking(
        tracking: List<BackupAnimeTracking>,
    ): List<BackupAnimeTracking> = tracking.groupBy { it.syncId }.values.map { group ->
        val base = group.maxByOrNull { it.lastEpisodeSeen } ?: group.first()
        base.copy(
            libraryId = group.firstOrNull { it.libraryId != 0L }?.libraryId ?: base.libraryId,
            lastEpisodeSeen = group.maxOf { it.lastEpisodeSeen },
            totalEpisodes = group.maxOf { it.totalEpisodes },
            score = group.maxOf { it.score },
        )
    }

    private companion object {
        const val MAX_BACKUP_BYTES = 128L * 1024 * 1024

        /** Mirrors AniListPublicListClient's synthetic progress-row cap. */
        const val MAX_PROGRESS_ROWS = 2000
    }
}
