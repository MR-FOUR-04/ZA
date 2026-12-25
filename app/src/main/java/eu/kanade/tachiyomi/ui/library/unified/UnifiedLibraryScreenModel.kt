package eu.kanade.tachiyomi.ui.library.unified

import android.app.Application
import androidx.compose.runtime.Immutable
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.domain.entries.anime.interactor.UpdateAnime
import eu.kanade.domain.entries.manga.interactor.UpdateManga
import eu.kanade.domain.items.chapter.interactor.SetReadStatus
import eu.kanade.domain.items.episode.interactor.SetSeenStatus
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.presentation.components.SEARCH_DEBOUNCE_MILLIS
import eu.kanade.tachiyomi.data.download.anime.AnimeDownloadCache
import eu.kanade.tachiyomi.data.download.anime.AnimeDownloadManager
import eu.kanade.tachiyomi.data.download.manga.MangaDownloadCache
import eu.kanade.tachiyomi.data.download.manga.MangaDownloadManager
import eu.kanade.tachiyomi.data.metadata.WorkMetadataService
import eu.kanade.tachiyomi.extension.anime.AnimeExtensionManager
import eu.kanade.tachiyomi.extension.manga.MangaExtensionManager
import eu.kanade.tachiyomi.util.chapter.getNextUnread
import eu.kanade.tachiyomi.util.episode.getNextUnseen
import eu.kanade.tachiyomi.util.system.activeNetworkState
import eu.kanade.tachiyomi.util.system.networkStateFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import mihon.domain.extension.manga.model.MangaContentTier
import mihon.domain.extension.manga.model.MangaContentWarning
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.lang.launchNonCancellable
import tachiyomi.domain.category.anime.interactor.CreateAnimeCategoryWithName
import tachiyomi.domain.category.anime.interactor.GetAnimeCategories
import tachiyomi.domain.category.anime.interactor.GetVisibleAnimeCategories
import tachiyomi.domain.category.anime.interactor.HideAnimeCategory
import tachiyomi.domain.category.anime.interactor.SetAnimeCategories
import tachiyomi.domain.category.manga.interactor.CreateMangaCategoryWithName
import tachiyomi.domain.category.manga.interactor.GetMangaCategories
import tachiyomi.domain.category.manga.interactor.GetVisibleMangaCategories
import tachiyomi.domain.category.manga.interactor.HideMangaCategory
import tachiyomi.domain.category.manga.interactor.SetMangaCategories
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.entries.anime.interactor.GetAnime
import tachiyomi.domain.entries.anime.interactor.GetLibraryAnime
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.entries.anime.model.AnimeUpdate
import tachiyomi.domain.entries.manga.interactor.GetLibraryManga
import tachiyomi.domain.entries.manga.interactor.GetManga
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.entries.manga.model.MangaUpdate
import tachiyomi.domain.history.anime.interactor.GetNextEpisodes
import tachiyomi.domain.history.manga.interactor.GetNextChapters
import tachiyomi.domain.items.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.items.chapter.model.Chapter
import tachiyomi.domain.items.episode.interactor.GetEpisodesByAnimeId
import tachiyomi.domain.items.episode.model.Episode
import tachiyomi.domain.library.manga.model.MangaLibrarySort
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.library.unified.UnifiedLibraryLogic
import tachiyomi.domain.work.AdultPolicy
import tachiyomi.domain.work.model.WorkType
import tachiyomi.source.local.entries.anime.LocalAnimeSource
import tachiyomi.source.local.entries.manga.LocalMangaSource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * Unified library: manga and anime favorites merged into one list of
 * category pages. Categories with the same name on both sides share a page;
 * the type filter chips narrow a page by work type. A manga entry's type
 * comes from AniList metadata (resolved in the background through
 * [WorkMetadataService], which caches and rate-limits); until metadata
 * resolves, the entry counts as manga — source language is never used as
 * a type signal. Sorting follows the existing library preferences.
 */
class UnifiedLibraryScreenModel(
    private val getLibraryManga: GetLibraryManga = Injekt.get(),
    private val getLibraryAnime: GetLibraryAnime = Injekt.get(),
    private val getManga: GetManga = Injekt.get(),
    private val getAnime: GetAnime = Injekt.get(),
    private val getMangaCategories: GetVisibleMangaCategories = Injekt.get(),
    private val getAnimeCategories: GetVisibleAnimeCategories = Injekt.get(),
    private val getAllMangaCategories: GetMangaCategories = Injekt.get(),
    private val getAllAnimeCategories: GetAnimeCategories = Injekt.get(),
    private val createMangaCategory: CreateMangaCategoryWithName = Injekt.get(),
    private val createAnimeCategory: CreateAnimeCategoryWithName = Injekt.get(),
    private val hideMangaCategory: HideMangaCategory = Injekt.get(),
    private val hideAnimeCategory: HideAnimeCategory = Injekt.get(),
    private val setMangaCategories: SetMangaCategories = Injekt.get(),
    private val setAnimeCategories: SetAnimeCategories = Injekt.get(),
    private val updateManga: UpdateManga = Injekt.get(),
    private val updateAnime: UpdateAnime = Injekt.get(),
    private val setReadStatus: SetReadStatus = Injekt.get(),
    private val setSeenStatus: SetSeenStatus = Injekt.get(),
    private val getChaptersByMangaId: GetChaptersByMangaId = Injekt.get(),
    private val getEpisodesByAnimeId: GetEpisodesByAnimeId = Injekt.get(),
    private val getNextChapters: GetNextChapters = Injekt.get(),
    private val getNextEpisodes: GetNextEpisodes = Injekt.get(),
    private val mangaDownloadManager: MangaDownloadManager = Injekt.get(),
    private val animeDownloadManager: AnimeDownloadManager = Injekt.get(),
    private val mangaDownloadCache: MangaDownloadCache = Injekt.get(),
    private val animeDownloadCache: AnimeDownloadCache = Injekt.get(),
    private val libraryPreferences: LibraryPreferences = Injekt.get(),
    private val workMetadataService: WorkMetadataService = Injekt.get(),
    private val sourcePreferences: SourcePreferences = Injekt.get(),
    private val mangaExtensionManager: MangaExtensionManager = Injekt.get(),
    private val animeExtensionManager: AnimeExtensionManager = Injekt.get(),
    private val application: Application = Injekt.get(),
) : StateScreenModel<UnifiedLibraryScreenModel.State>(State()) {

    var activePageIndex: Int = 0

    /** AniList-resolved work types by manga id; absent = not resolved yet. */
    private val resolvedTypes = mutableMapOf<Long, WorkType>()

    /**
     * Terminally attempted identities by entry id, fingerprinted
     * by the full identity (AniList id, title, source, url and
     * manual-match proof). An id is marked only on a terminal
     * metadata answer (Success or NoMatch) — never before the
     * lookup and never on Failure — so an offline cold start
     * cannot burn the one attempt for the session. A changed
     * fingerprint (manual match confirmed, title edited, stored
     * id written) clears the mark, so a newly-known-adult title
     * hides without process death.
     */
    private val attemptedTypeFingerprints = mutableMapOf<Long, String>()
    private val failedTypeIds = mutableSetOf<Long>()

    /** Titles that already failed a manual retry; the UI softens its copy. */
    private val softFailedTypeIds = mutableSetOf<Long>()

    /** Titles the user has manually retried; only these soft-fail. */
    private val manualRetriedIds = mutableSetOf<Long>()

    /**
     * Guards every resolve-bookkeeping mutation below. The sets
     * and maps are touched from the collect flow, the resolve job
     * and UI calls (retry), on different threads; all reads and
     * writes go through this lock so a pass can never be launched
     * twice or lose an update.
     */
    private val resolveLock = Any()

    /** A resolve pass asked for while one was running; runs once after. */
    private var resolveQueued = false

    /** True between deciding to launch a pass and publishing its job. */
    private var resolveStarting = false

    /**
     * Identity-changed titles resolve first in the next pass.
     * An id leaves its set only on a terminal metadata answer,
     * so a cancelled pass never loses the expedite. Guarded by
     * [resolveLock].
     */
    private val priorityMangaIds = mutableSetOf<Long>()
    private val priorityAnimeIds = mutableSetOf<Long>()

    /**
     * Priority ids the running pass already heads with,
     * snapshotted when the pass starts. A burst of library
     * emissions expedites only when the priority set gained
     * ids outside this snapshot, so the expedited rerun is
     * never re-cancelled by the burst that triggered it.
     * Guarded by [resolveLock].
     */
    private var runningPriorityMangaIds: Set<Long> = emptySet()
    private var runningPriorityAnimeIds: Set<Long> = emptySet()

    /**
     * Latest entry row per id, maintained by identity
     * detection on every emission and by the resolve pass's
     * own DB re-reads. A landing re-validates its
     * fingerprint against this row inside the mutation
     * lock, so a verdict for identity A can never mutate
     * the flag of an entry detection already knows as
     * identity B. Guarded by [resolveLock].
     */
    private val knownMangaRows = mutableMapOf<Long, Manga>()
    private val knownAnimeRows = mutableMapOf<Long, Anime>()

    /**
     * Identity fingerprints the running pass is resolving,
     * snapshotted from its pending lists at pass start and
     * refreshed per id as the pass reads each row. An id
     * whose current fingerprint differs from this snapshot
     * changed identity after the pass took its snapshot —
     * including ids the pass already went past — so the
     * pass restarts expedited instead of leaving the new
     * identity to the pass's tail. Guarded by
     * [resolveLock].
     */
    private val runningMangaFingerprints = mutableMapOf<Long, String>()
    private val runningAnimeFingerprints = mutableMapOf<Long, String>()

    /**
     * Manga ids the tier currently lets through, from the
     * latest publish. The identify-failed rows scope to
     * these: a tier-hidden title's guarded failure must not
     * raise a row about titles the user cannot see.
     */
    @Volatile
    private var lastVisibleMangaIds: Set<Long> = emptySet()

    /** An identity change asked the running pass to restart. */
    private var resolveRestartRequested = false

    @Volatile
    private var lastLibraryManga: List<tachiyomi.domain.library.manga.LibraryManga> = emptyList()

    @Volatile
    private var lastLibraryAnime: List<tachiyomi.domain.library.anime.LibraryAnime> = emptyList()

    /** AniList average scores by entry key ("manga-<id>" / "anime-<id>"). */
    private val resolvedScores = mutableMapOf<String, Int>()

    /**
     * Conf-3 metadata 18+ flags by entry key. Only exact-match
     * metadata lands here; absent means unknown, never adult.
     */
    private val resolvedAdult = mutableMapOf<String, Boolean>()

    /**
     * Conf-3 metadata genres by entry key, landed beside
     * [resolvedAdult]. The explicit-hentai policy reads them
     * for a literal hentai/pornographic tag; absent means no
     * exact metadata genres are known yet.
     */
    private val resolvedMetadataGenres = mutableMapOf<String, List<String>>()

    /** Anime twin of [attemptedTypeFingerprints]. */
    private val attemptedAnimeFingerprints = mutableMapOf<Long, String>()
    private val typeResolutionVersion = MutableStateFlow(0)
    private val downloadCacheVersion = MutableStateFlow(0)
    private val downloadSizeLock = Any()
    private var cachedDownloadSizeVersion = -1
    private val cachedMangaDownloadSizes = mutableMapOf<Long, Long>()
    private val cachedAnimeDownloadSizes = mutableMapOf<Long, Long>()
    private var collectJob: Job? = null

    @Volatile
    private var resolveJob: Job? = null

    /** Bounded retry for failed lookups; a fresh pass supersedes it. */
    @Volatile
    private var retryJob: Job? = null

    init {
        startCollecting()
        screenModelScope.launchIO {
            mangaDownloadCache.changes.collect {
                downloadCacheVersion.update { it + 1 }
            }
        }
        screenModelScope.launchIO {
            animeDownloadCache.changes.collect {
                downloadCacheVersion.update { it + 1 }
            }
        }
        // Reconnect heals unresolved titles on its own: bounded
        // retries can exhaust while offline, and reconnecting
        // alone emits no library change to retry on.
        screenModelScope.launchIO {
            var wasOnline = application.activeNetworkState().isOnline
            application.networkStateFlow().collect { networkState ->
                val online = networkState.isOnline
                if (online && !wasOnline) {
                    resolveTypesInBackground(lastLibraryManga, lastLibraryAnime)
                }
                wasOnline = online
            }
        }
    }

    /**
     * Full identity fingerprint: AniList id, title, source,
     * url and the manual-match proof key, length-prefixed
     * so no field boundary can collide. A manual match
     * confirmed to the already-stored id changes only the
     * proof key, and still re-resolves in-session.
     */
    private fun mangaFingerprint(manga: Manga): String {
        val proofKey = workMetadataService.manualMatchProofKey(
            title = manga.title,
            isAnime = false,
            anilistId = manga.anilistId,
            entrySourceId = manga.source,
            entryUrl = manga.url,
        )
        return "${manga.anilistId ?: 0}|${manga.title.length}:${manga.title}|" +
            "${manga.source}|${manga.url.length}:${manga.url}|" +
            "${proofKey.length}:$proofKey"
    }

    /** Anime twin of [mangaFingerprint]. */
    private fun animeFingerprint(anime: Anime): String {
        val proofKey = workMetadataService.manualMatchProofKey(
            title = anime.title,
            isAnime = true,
            anilistId = anime.anilistId,
            entrySourceId = anime.source,
            entryUrl = anime.url,
        )
        return "${anime.anilistId ?: 0}|${anime.title.length}:${anime.title}|" +
            "${anime.source}|${anime.url.length}:${anime.url}|" +
            "${proofKey.length}:$proofKey"
    }

    fun retry() {
        mutableState.update { it.copy(isLoading = true, hasError = false) }
        startCollecting()
    }

    private fun startCollecting() {
        collectJob?.cancel()
        collectJob = screenModelScope.launchIO {
            combine(
                combine(
                    state.map { it.searchQuery }.distinctUntilChanged().debounce(SEARCH_DEBOUNCE_MILLIS),
                    state.map { it.typeFilter }.distinctUntilChanged(),
                    getLibraryManga.subscribe(),
                    getLibraryAnime.subscribe(),
                    combine(
                        combine(
                            getMangaCategories.subscribe(),
                            getAnimeCategories.subscribe(),
                        ) { mangaCategories, animeCategories ->
                            mangaCategories to animeCategories
                        },
                        combine(
                            getAllMangaCategories.subscribe(),
                            getAllAnimeCategories.subscribe(),
                        ) { mangaCategories, animeCategories ->
                            mangaCategories to animeCategories
                        },
                    ) { visible, all -> visible to all },
                ) { searchQuery, typeFilter, libraryManga, libraryAnime, categories ->
                    LibraryInputs(searchQuery, typeFilter, libraryManga, libraryAnime, categories)
                },
                combine(
                    libraryPreferences.mangaSortingMode().changes(),
                    libraryPreferences.randomMangaSortSeed().changes(),
                    typeResolutionVersion,
                    downloadCacheVersion,
                    state.map { it.statusFilter }.distinctUntilChanged(),
                ) { sort, seed, _, _, statusFilter -> Triple(sort, seed, statusFilter) },
                // Tier + installed-extension warnings drive the
                // explicit-hentai filter live (see hiddenByTier):
                // lowering the tier or an extension's warning
                // flipping re-derives every page at once.
                combine(
                    sourcePreferences.mangaContentTierChanges(),
                    mangaExtensionManager.installedExtensionsFlow,
                    animeExtensionManager.installedExtensionsFlow,
                    mangaExtensionManager.isInitialized,
                    animeExtensionManager.isInitialized,
                ) { tier, mangaExtensions, animeExtensions, mangaReady, animeReady ->
                    // Per-source id guards keep an id-throwing
                    // source from killing this derivation, and
                    // the failure holds readiness down so the
                    // hidden-count notice waits for trustworthy
                    // warnings. Absent from the map reads as
                    // unknown provenance (visible unless the
                    // entry itself is explicit-tagged).
                    var mangaIdFailure = false
                    val mangaWarnings = mangaExtensions
                        .flatMap { extension ->
                            extension.sources.mapNotNull { source ->
                                val id = runCatching { source.id }.getOrNull()
                                if (id == null) {
                                    mangaIdFailure = true
                                }
                                id?.let { it to extension.contentWarning }
                            }
                        }
                        .toMap()
                    var animeIdFailure = false
                    val animeWarnings = animeExtensions
                        .flatMap { extension ->
                            extension.sources.mapNotNull { source ->
                                val id = runCatching { source.id }.getOrNull()
                                if (id == null) {
                                    animeIdFailure = true
                                }
                                id?.let { it to extension.contentWarning }
                            }
                        }
                        .toMap()
                    TierInputs(
                        tier = tier,
                        mangaWarnings = mangaWarnings,
                        animeWarnings = animeWarnings,
                        mangaReady = mangaReady && !mangaIdFailure,
                        animeReady = animeReady && !animeIdFailure,
                    )
                },
            ) { inputs, sortSeedAndStatus, tierInputs ->
                val searchQuery = inputs.searchQuery
                val typeFilter = inputs.typeFilter
                val libraryManga = inputs.libraryManga
                val libraryAnime = inputs.libraryAnime
                val (visibleCategories, allCategories) = inputs.categories
                val (mangaCategories, animeCategories) = visibleCategories
                val (sort, seed, statusFilter) = sortSeedAndStatus
                val unifiedCategories = UnifiedLibraryLogic.mergeCategories(
                    mangaCategories = mangaCategories,
                    animeCategories = animeCategories,
                )
                val mangaByCategory = libraryManga.groupBy { it.category }
                val animeByCategory = libraryAnime.groupBy { it.category }
                val allEntryKeys = (
                    libraryManga.map { "manga-${it.manga.id}" } +
                        libraryAnime.map { "anime-${it.anime.id}" }
                    ).toSet()
                // Identity changes are detected before any page
                // is computed, so a stale type badge or score is
                // never republished under a new identity, and a
                // title changed away from a proven-adult verdict
                // stays hidden until its new answer settles.
                val (adultSnapshot, metadataGenresSnapshot) =
                    synchronized(resolveLock) {
                        detectIdentityChangesLocked(libraryManga, libraryAnime)
                        resolvedAdult.toMap() to resolvedMetadataGenres.toMap()
                    }
                val cacheVersion = downloadCacheVersion.value
                val mangaDownloadCounts = libraryManga.distinctBy { it.manga.id }.associate { item ->
                    item.manga.id to mangaDownloadManager.getDownloadCount(item.manga)
                }
                val animeDownloadCounts = libraryAnime.distinctBy { it.anime.id }.associate { item ->
                    item.anime.id to animeDownloadManager.getDownloadCount(item.anime)
                }
                val (mangaDownloadSizes, animeDownloadSizes) = synchronized(downloadSizeLock) {
                    if (cachedDownloadSizeVersion != cacheVersion) {
                        cachedMangaDownloadSizes.clear()
                        cachedAnimeDownloadSizes.clear()
                        cachedDownloadSizeVersion = cacheVersion
                    }
                    val mSizes = libraryManga.distinctBy { it.manga.id }.associate { item ->
                        val count = mangaDownloadCounts[item.manga.id] ?: 0
                        item.manga.id to if (count > 0) {
                            cachedMangaDownloadSizes.getOrPut(item.manga.id) {
                                mangaDownloadManager.getDownloadSize(item.manga)
                            }
                        } else {
                            0L
                        }
                    }
                    val aSizes = libraryAnime.distinctBy { it.anime.id }.associate { item ->
                        val count = animeDownloadCounts[item.anime.id] ?: 0
                        item.anime.id to if (count > 0) {
                            cachedAnimeDownloadSizes.getOrPut(item.anime.id) {
                                animeDownloadManager.getDownloadSize(item.anime)
                            }
                        } else {
                            0L
                        }
                    }
                    mSizes to aSizes
                }
                fun UnifiedLibraryLogic.Entry.withDownloads(): UnifiedLibraryLogic.Entry {
                    return if (isAnime) {
                        val id = anime!!.anime.id
                        copy(
                            downloadCount = animeDownloadCounts[id] ?: 0,
                            downloadSizeBytes = animeDownloadSizes[id] ?: 0L,
                        )
                    } else {
                        val id = manga!!.manga.id
                        copy(
                            downloadCount = mangaDownloadCounts[id] ?: 0,
                            downloadSizeBytes = mangaDownloadSizes[id] ?: 0L,
                        )
                    }
                }
                // Counts cover the whole library (hidden lists
                // included), matching the subtitle's scope; only
                // the tier decides who is counted where.
                val hiddenAdultKeys = mutableSetOf<String>()
                val visibleEntryKeys = mutableSetOf<String>()
                val allDistinctEntries = (
                    libraryManga.distinctBy { it.manga.id }
                        .map { UnifiedLibraryLogic.mangaEntry(it).withResolvedType().withDownloads() } +
                        libraryAnime.distinctBy { it.anime.id }
                            .map { UnifiedLibraryLogic.animeEntry(it).withDownloads() }
                    )
                var downloadedTitlesCount = 0
                var totalDownloadedBytes = 0L
                allDistinctEntries.forEach { entry ->
                    if (hiddenByTier(entry, tierInputs, adultSnapshot, metadataGenresSnapshot)) {
                        hiddenAdultKeys += entry.key
                    } else {
                        visibleEntryKeys += entry.key
                        if (entry.downloadCount > 0) {
                            downloadedTitlesCount += 1
                            totalDownloadedBytes += entry.downloadSizeBytes
                        }
                    }
                }
                val pagesWithSearchMatches = mutableSetOf<String>()
                val pagesWithTypeMatches = mutableSetOf<String>()
                val allPages = unifiedCategories.map { category ->
                    val rawEntries = UnifiedLibraryLogic.entriesForCategory(
                        category = category,
                        mangaByCategoryId = mangaByCategory,
                        animeByCategoryId = animeByCategory,
                    ).map { entry -> entry.withResolvedType().withDownloads() }
                    // Tier-hidden explicit titles leave before
                    // search and type matching, so no library
                    // search can surface a title the tier hides.
                    val entries = rawEntries.filter { entry ->
                        !hiddenByTier(entry, tierInputs, adultSnapshot, metadataGenresSnapshot)
                    }
                    if (UnifiedLibraryLogic.searchEntries(entries, searchQuery.orEmpty())
                            .isNotEmpty()
                    ) {
                        pagesWithSearchMatches += category.key
                    }
                    if (entries.any { matchesTypeFilter(it, typeFilter) }) {
                        pagesWithTypeMatches += category.key
                    }
                    Page(
                        category = category,
                        totalCount = entries.size,
                        entries = UnifiedLibraryLogic.sortEntries(
                            UnifiedLibraryLogic.searchEntries(
                                entries.filter {
                                    matchesTypeFilter(it, typeFilter) &&
                                        UnifiedLibraryLogic.matchesStatusFilter(it, statusFilter)
                                },
                                searchQuery.orEmpty(),
                            ),
                            sort,
                            seed,
                        ),
                    )
                }
                // Matches that exist only in lists the user
                // hid: the visible pages cannot see them, so
                // empty-state copy must not claim nothing
                // matches. Computed over every category —
                // hidden ones included — on tier-visible
                // entries only, so a tier-hidden title never
                // counts as a hidden-list match either.
                val visibleMangaCategoryIds = mangaCategories.map { it.id }.toSet()
                val visibleAnimeCategoryIds = animeCategories.map { it.id }.toSet()
                val mangaIdsInVisibleLists = libraryManga
                    .filter { it.category in visibleMangaCategoryIds }
                    .map { it.manga.id }
                    .toSet()
                val animeIdsInVisibleLists = libraryAnime
                    .filter { it.category in visibleAnimeCategoryIds }
                    .map { it.anime.id }
                    .toSet()
                val tierVisibleEntries = allDistinctEntries.filter { entry ->
                    entry.key in visibleEntryKeys
                }
                fun inHiddenListOnly(entry: UnifiedLibraryLogic.Entry): Boolean {
                    return if (entry.isAnime) {
                        entry.anime!!.anime.id !in animeIdsInVisibleLists
                    } else {
                        entry.manga!!.manga.id !in mangaIdsInVisibleLists
                    }
                }
                val searchMatchesInHiddenLists = tierVisibleEntries.any { entry ->
                    inHiddenListOnly(entry) &&
                        UnifiedLibraryLogic.searchEntries(
                            listOf(entry),
                            searchQuery.orEmpty(),
                        ).isNotEmpty()
                }
                val typeMatchesInHiddenLists = tierVisibleEntries.any { entry ->
                    inHiddenListOnly(entry) &&
                        matchesTypeFilter(entry, typeFilter) &&
                        UnifiedLibraryLogic.matchesStatusFilter(entry, statusFilter)
                }

                val pages = allPages.filter { page ->
                    // Hide empty pages while searching/filtering; keep the
                    // full category list otherwise so pages stay stable.
                    if (
                        searchQuery.isNullOrEmpty() &&
                        typeFilter == LibraryTypeFilter.ALL &&
                        statusFilter == UnifiedLibraryLogic.StatusFilter.ALL
                    ) {
                        true
                    } else {
                        page.entries.isNotEmpty()
                    }
                }

                val rawTotalCount = allEntryKeys.size
                val totalCount = visibleEntryKeys.size

                val hiddenCategories = hiddenUnifiedCategories(
                    allMangaCategories = allCategories.first,
                    allAnimeCategories = allCategories.second,
                )
                val totalCategoryCount = UnifiedLibraryLogic.mergeCategories(
                    mangaCategories = allCategories.first,
                    animeCategories = allCategories.second,
                ).size

                ComputedLibrary(
                    pages = pages,
                    allPages = allPages,
                    categories = unifiedCategories,
                    totalCount = totalCount,
                    rawTotalCount = rawTotalCount,
                    hiddenAdultCount = hiddenAdultKeys.size,
                    searchMatchesExist = pagesWithSearchMatches.isNotEmpty(),
                    typeMatchesExist = pagesWithTypeMatches.isNotEmpty(),
                    pagesWithSearchMatches = pagesWithSearchMatches,
                    pagesWithTypeMatches = pagesWithTypeMatches,
                    searchMatchesInHiddenLists = searchMatchesInHiddenLists,
                    typeMatchesInHiddenLists = typeMatchesInHiddenLists,
                    extensionsReady = tierInputs.mangaReady && tierInputs.animeReady,
                    sortMode = sort,
                    libraryManga = libraryManga,
                    libraryAnime = libraryAnime,
                    visibleEntryKeys = visibleEntryKeys,
                    hiddenCategories = hiddenCategories,
                    visibleCategoryCount = unifiedCategories.size,
                    totalCategoryCount = totalCategoryCount,
                    downloadedTitlesCount = downloadedTitlesCount,
                    totalDownloadedBytes = totalDownloadedBytes,
                )
            }.catch {
                mutableState.update { state ->
                    state.copy(isLoading = false, hasError = true)
                }
            }.collect { computed ->
                lastLibraryManga = computed.libraryManga
                lastLibraryAnime = computed.libraryAnime
                // The identify-failed rows scope to titles
                // this publish lets through: a title the tier
                // just hid loses its row, and one it just
                // revealed regains it, without touching the
                // internal failed sets.
                lastVisibleMangaIds = computed.visibleEntryKeys
                    .mapNotNull { it.removePrefix("manga-").toLongOrNull() }
                    .toSet()
                val failedSnapshots = synchronized(resolveLock) {
                    visibleFailedSnapshotsLocked()
                }
                mutableState.update { state ->
                    state.copy(
                        isLoading = false,
                        hasError = false,
                        pages = computed.pages,
                        allPages = computed.allPages,
                        categories = computed.categories,
                        totalCount = computed.totalCount,
                        rawTotalCount = computed.rawTotalCount,
                        hiddenAdultCount = computed.hiddenAdultCount,
                        searchMatchesExist = computed.searchMatchesExist,
                        typeMatchesExist = computed.typeMatchesExist,
                        pagesWithSearchMatches = computed.pagesWithSearchMatches,
                        pagesWithTypeMatches = computed.pagesWithTypeMatches,
                        searchMatchesInHiddenLists = computed.searchMatchesInHiddenLists,
                        typeMatchesInHiddenLists = computed.typeMatchesInHiddenLists,
                        extensionsReady = computed.extensionsReady,
                        sortMode = computed.sortMode,
                        downloadedTitlesCount = computed.downloadedTitlesCount,
                        totalDownloadedBytes = computed.totalDownloadedBytes,
                        scores = synchronized(resolveLock) { resolvedScores.toMap() },
                        failedTypeIds = failedSnapshots.first,
                        softFailedTypeIds = failedSnapshots.second,
                        identifyingIds = state.identifyingIds
                            .filter { it in lastVisibleMangaIds }.toSet(),
                        // Selection survives search, type filter and
                        // category switches; it only loses titles that
                        // left the library or that the content tier
                        // now hides (hidden titles are not actionable).
                        selection = state.selection.filter { key ->
                            key in computed.visibleEntryKeys
                        }.toSet(),
                        hiddenCategories = computed.hiddenCategories,
                        visibleCategoryCount = computed.visibleCategoryCount,
                        totalCategoryCount = computed.totalCategoryCount,
                    )
                }
                resolveTypesInBackground(computed.libraryManga, computed.libraryAnime)
            }
        }
    }

    /**
     * Metadata type once resolved from an exact match. Until then
     * the entry stays unresolved and its card shows no type word —
     * never a guessed "Manga".
     */
    private fun UnifiedLibraryLogic.Entry.withResolvedType(): UnifiedLibraryLogic.Entry {
        val libraryManga = manga ?: return this
        val resolved = synchronized(resolveLock) {
            resolvedTypes[libraryManga.manga.id]
        } ?: return this
        return copy(type = resolved, typeResolved = true)
    }

    private fun matchesTypeFilter(
        entry: UnifiedLibraryLogic.Entry,
        filter: LibraryTypeFilter,
    ): Boolean {
        return UnifiedLibraryLogic.matchesTypeFilter(
            entry,
            when (filter) {
                LibraryTypeFilter.ALL -> UnifiedLibraryLogic.TypeFilter.ALL
                LibraryTypeFilter.ANIME -> UnifiedLibraryLogic.TypeFilter.ANIME
                LibraryTypeFilter.MANHWA -> UnifiedLibraryLogic.TypeFilter.MANHWA
                LibraryTypeFilter.MANGA -> UnifiedLibraryLogic.TypeFilter.MANGA
            },
        )
    }

    /**
     * Explicit-hentai hiding for one entry (owner policy
     * 2026-12-25): below ALL only a literally
     * hentai/pornographic work hides — an explicit tag on the
     * entry, conf-3 metadata with an explicit genre, or
     * conf-3 adult metadata from an NSFW-declared source.
     * Mature/ecchi/18+/adult-tagged works, NSFW-source works
     * without that combination, and unknown verdicts stay
     * visible. Installed sources answer with their declared
     * warning; local files are the user's own shelf; a source
     * missing from the installed map — uninstalled, or the
     * managers not initialized yet — is unknown provenance
     * (null), never NSFW evidence, so pre-init entries are
     * not false-hidden while warnings load.
     */
    private fun hiddenByTier(
        entry: UnifiedLibraryLogic.Entry,
        tierInputs: TierInputs,
        adultSnapshot: Map<String, Boolean>,
        metadataGenresSnapshot: Map<String, List<String>>,
    ): Boolean {
        val metadataAdult = adultSnapshot[entry.key]
        val metadataGenres = metadataGenresSnapshot[entry.key]
        // Snapshot values only land from conf-3 metadata (or a
        // retained/persisted conf-3 verdict), so a present
        // value is a conf-3 verdict; absent is unknown.
        val metadataConfidence =
            if (metadataAdult != null || metadataGenres != null) 3 else null
        return if (entry.isAnime) {
            val sourceId = entry.anime!!.anime.source
            val warning = when {
                sourceId == LocalAnimeSource.ID -> MangaContentWarning.SAFE

                tierInputs.animeWarnings.containsKey(sourceId) ->
                    tierInputs.animeWarnings[sourceId]

                else -> null
            }
            UnifiedLibraryLogic.animeHiddenByTier(
                warning = warning,
                tier = tierInputs.tier,
                entryGenres = entry.anime!!.anime.genre,
                metadataGenres = metadataGenres,
                metadataAdult = metadataAdult,
                metadataConfidence = metadataConfidence,
            )
        } else {
            val sourceId = entry.manga!!.manga.source
            val warning = when {
                sourceId == LocalMangaSource.ID -> MangaContentWarning.SAFE

                tierInputs.mangaWarnings.containsKey(sourceId) ->
                    tierInputs.mangaWarnings[sourceId]

                else -> null
            }
            UnifiedLibraryLogic.mangaHiddenByTier(
                warning = warning,
                tier = tierInputs.tier,
                entryGenres = entry.manga!!.manga.genre,
                metadataGenres = metadataGenres,
                metadataAdult = metadataAdult,
                metadataConfidence = metadataConfidence,
            )
        }
    }

    /** Hidden lists on either side, merged by name like visible pages. */
    private fun hiddenUnifiedCategories(
        allMangaCategories: List<Category>,
        allAnimeCategories: List<Category>,
    ): List<HiddenCategory> {
        val hidden = linkedMapOf<String, HiddenCategory>()
        allMangaCategories.filter { it.hidden && !it.isSystemCategory }.forEach { category ->
            val key = category.name.trim().lowercase()
            hidden[key] = HiddenCategory(
                name = category.name,
                mangaCategory = category,
                animeCategory = hidden[key]?.animeCategory,
            )
        }
        allAnimeCategories.filter { it.hidden && !it.isSystemCategory }.forEach { category ->
            val key = category.name.trim().lowercase()
            val existing = hidden[key]
            hidden[key] = HiddenCategory(
                name = existing?.name ?: category.name,
                mangaCategory = existing?.mangaCategory,
                animeCategory = category,
            )
        }
        return hidden.values.sortedBy { it.name.lowercase() }
    }

    /**
     * Clears resolutions whose entry identity changed in-session
     * (manual match, title edit, stored id written), so the old
     * answer never describes the new title. A proven-adult flag
     * is retained until the new identity's answer settles —
     * hiding is the safe side — and changed titles are queued
     * to resolve first. Unsettled titles also seed their
     * retained flag from the persisted verdict here, before any
     * page is computed, so a known-adult title never flashes
     * visible on a cold start; seeding only ever adds, and a
     * settled identity is never re-seeded. The known rows are
     * refreshed here too, so a landing's mutation-lock
     * re-validation judges against the newest identity
     * detection has seen. Caller must hold [resolveLock].
     */
    private fun detectIdentityChangesLocked(
        libraryManga: List<tachiyomi.domain.library.manga.LibraryManga>,
        libraryAnime: List<tachiyomi.domain.library.anime.LibraryAnime>,
    ): IdentityDetectResult {
        // Titles that left the library lose their expedite:
        // a dead priority id would restart every later pass.
        priorityMangaIds.retainAll(libraryManga.map { it.manga.id }.toSet())
        priorityAnimeIds.retainAll(libraryAnime.map { it.anime.id }.toSet())
        knownMangaRows.keys.retainAll(libraryManga.map { it.manga.id }.toSet())
        knownAnimeRows.keys.retainAll(libraryAnime.map { it.anime.id }.toSet())
        var runningDrifted = false
        val changedMangaIds = mutableSetOf<Long>()
        libraryManga.distinctBy { it.manga.id }.forEach { entry ->
            val manga = entry.manga
            knownMangaRows[manga.id] = manga
            val fingerprint = mangaFingerprint(manga)
            val attempted = attemptedTypeFingerprints[manga.id]
            if (attempted != null && attempted != fingerprint) {
                attemptedTypeFingerprints.remove(manga.id)
                resolvedTypes.remove(manga.id)
                resolvedScores.remove("manga-${manga.id}")
                if (resolvedAdult["manga-${manga.id}"] != true) {
                    resolvedAdult.remove("manga-${manga.id}")
                }
                if (!AdultPolicy.hasExplicitTag(
                        resolvedMetadataGenres["manga-${manga.id}"],
                    )
                ) {
                    resolvedMetadataGenres.remove("manga-${manga.id}")
                }
                failedTypeIds.remove(manga.id)
                softFailedTypeIds.remove(manga.id)
                manualRetriedIds.remove(manga.id)
                priorityMangaIds += manga.id
                changedMangaIds += manga.id
            }
            // A title whose fingerprint moved away from the
            // running pass's snapshot changed identity after
            // the pass took it — even when its attempted mark
            // is null (a failed lookup, or the collect-side
            // detection above already consumed the change),
            // and even when the pass already went past it.
            // It joins the priority set and expedites the
            // pass instead of waiting out its tail.
            val runningFingerprint = runningMangaFingerprints[manga.id]
            if (runningFingerprint != null &&
                runningFingerprint != fingerprint &&
                attemptedTypeFingerprints[manga.id] != fingerprint
            ) {
                priorityMangaIds += manga.id
                runningDrifted = true
            }
            // Seed the retained flag from the persisted
            // verdict while this identity is unsettled: a
            // cold start offline must not reopen a title a
            // previous session proved adult. A settled
            // identity (attempted fingerprint current) is
            // never re-seeded over its own answer.
            // An unreadable verdict store seeds every
            // unsettled title as adult; under the
            // explicit-only policy that flag alone hides
            // nothing — it only completes the combination
            // arm for NSFW-source titles until each
            // title's verdict settles again.
            if (attemptedTypeFingerprints[manga.id] != fingerprint &&
                resolvedAdult["manga-${manga.id}"] != true &&
                workMetadataService.persistedAdultVerdict(
                    isAnime = false,
                    entrySourceId = manga.source,
                    entryUrl = manga.url,
                    identityFingerprint = fingerprint,
                )
            ) {
                resolvedAdult["manga-${manga.id}"] = true
            }
        }
        val changedAnimeIds = mutableSetOf<Long>()
        libraryAnime.distinctBy { it.anime.id }.forEach { entry ->
            val anime = entry.anime
            knownAnimeRows[anime.id] = anime
            val fingerprint = animeFingerprint(anime)
            val attempted = attemptedAnimeFingerprints[anime.id]
            if (attempted != null && attempted != fingerprint) {
                attemptedAnimeFingerprints.remove(anime.id)
                resolvedScores.remove("anime-${anime.id}")
                if (resolvedAdult["anime-${anime.id}"] != true) {
                    resolvedAdult.remove("anime-${anime.id}")
                }
                if (!AdultPolicy.hasExplicitTag(
                        resolvedMetadataGenres["anime-${anime.id}"],
                    )
                ) {
                    resolvedMetadataGenres.remove("anime-${anime.id}")
                }
                priorityAnimeIds += anime.id
                changedAnimeIds += anime.id
            }
            // Same running-snapshot drift rule as the manga
            // side above.
            val runningFingerprint = runningAnimeFingerprints[anime.id]
            if (runningFingerprint != null &&
                runningFingerprint != fingerprint &&
                attemptedAnimeFingerprints[anime.id] != fingerprint
            ) {
                priorityAnimeIds += anime.id
                runningDrifted = true
            }
            // Same fail-closed seeding decision as the
            // manga side above.
            if (attemptedAnimeFingerprints[anime.id] != fingerprint &&
                resolvedAdult["anime-${anime.id}"] != true &&
                workMetadataService.persistedAdultVerdict(
                    isAnime = true,
                    entrySourceId = anime.source,
                    entryUrl = anime.url,
                    identityFingerprint = fingerprint,
                )
            ) {
                resolvedAdult["anime-${anime.id}"] = true
            }
        }
        return IdentityDetectResult(changedMangaIds, changedAnimeIds, runningDrifted)
    }

    /** Outcome of one locked identity-detection sweep. */
    private data class IdentityDetectResult(
        val changedMangaIds: Set<Long>,
        val changedAnimeIds: Set<Long>,
        /** A title's fingerprint moved vs the running pass snapshot. */
        val runningDrifted: Boolean,
    )

    /**
     * Whether a landing's fingerprint no longer matches the
     * newest row detection (or the pass's own re-reads) has
     * seen for this id. Judged inside the mutation lock, so
     * the check and the flag mutation it gates are atomic
     * against detection. Caller must hold [resolveLock].
     */
    private fun mangaLandingDriftedLocked(mangaId: Long, fingerprint: String): Boolean {
        val known = knownMangaRows[mangaId] ?: return false
        return mangaFingerprint(known) != fingerprint
    }

    /** Anime twin of [mangaLandingDriftedLocked]. */
    private fun animeLandingDriftedLocked(animeId: Long, fingerprint: String): Boolean {
        val known = knownAnimeRows[animeId] ?: return false
        return animeFingerprint(known) != fingerprint
    }

    // Landing staleness is judged by a DB re-read
    // (getManga/getAnime await), never by the
    // lastLibraryManga/lastLibraryAnime snapshots: the
    // snapshots lag a just-committed identity change
    // until the next collect lands, so a verdict for
    // identity A could otherwise clear identity B's
    // retained flag and persisted record. History and
    // Updates re-read the same way.

    /**
     * Abandons the running pass for an expedited restart: the
     * changed title resolves first in the rerun, so its
     * visibility window is one lookup. Always throws.
     */
    private fun restartResolveForIdentityChange(mangaId: Long?, animeId: Long?): Nothing {
        synchronized(resolveLock) {
            mangaId?.let { priorityMangaIds += it }
            animeId?.let { priorityAnimeIds += it }
            resolveRestartRequested = true
            resolveQueued = true
        }
        throw CancellationException("Library entry identity changed")
    }

    /**
     * Completes a manga landing whose mutation-lock
     * re-validation found the entry already re-identified:
     * A's flag mutation was skipped inside the lock (the
     * retained flag stands), an adult verdict is
     * re-recorded at the current identity when a record
     * existed pre-landing (under A's fingerprint, or
     * under the current one), and the expedited rerun
     * settles the current identity. Always throws.
     */
    private fun finishMangaDriftedLanding(
        mangaId: Long,
        knownRow: Manga?,
        persistedBefore: Boolean,
        fallbackSource: Long,
        fallbackUrl: String,
        fallbackFingerprint: String,
    ): Nothing {
        val knownFingerprint = knownRow?.let { mangaFingerprint(it) }
        val persistedNow = knownRow != null &&
            knownFingerprint != null &&
            workMetadataService.persistedAdultVerdict(
                isAnime = false,
                entrySourceId = knownRow.source,
                entryUrl = knownRow.url,
                identityFingerprint = knownFingerprint,
            )
        if (persistedNow) {
            synchronized(resolveLock) { resolvedAdult["manga-$mangaId"] = true }
        }
        if (persistedBefore || persistedNow) {
            workMetadataService.recordSettledAdultVerdict(
                isAnime = false,
                entrySourceId = knownRow?.source ?: fallbackSource,
                entryUrl = knownRow?.url ?: fallbackUrl,
                identityFingerprint = knownFingerprint ?: fallbackFingerprint,
                isAdult = true,
            )
        }
        typeResolutionVersion.update { it + 1 }
        restartResolveForIdentityChange(mangaId = mangaId, animeId = null)
    }

    /** Anime twin of [finishMangaDriftedLanding]. */
    private fun finishAnimeDriftedLanding(
        animeId: Long,
        knownRow: Anime?,
        persistedBefore: Boolean,
        fallbackSource: Long,
        fallbackUrl: String,
        fallbackFingerprint: String,
    ): Nothing {
        val knownFingerprint = knownRow?.let { animeFingerprint(it) }
        val persistedNow = knownRow != null &&
            knownFingerprint != null &&
            workMetadataService.persistedAdultVerdict(
                isAnime = true,
                entrySourceId = knownRow.source,
                entryUrl = knownRow.url,
                identityFingerprint = knownFingerprint,
            )
        if (persistedNow) {
            synchronized(resolveLock) { resolvedAdult["anime-$animeId"] = true }
        }
        if (persistedBefore || persistedNow) {
            workMetadataService.recordSettledAdultVerdict(
                isAnime = true,
                entrySourceId = knownRow?.source ?: fallbackSource,
                entryUrl = knownRow?.url ?: fallbackUrl,
                identityFingerprint = knownFingerprint ?: fallbackFingerprint,
                isAdult = true,
            )
        }
        typeResolutionVersion.update { it + 1 }
        restartResolveForIdentityChange(mangaId = null, animeId = animeId)
    }

    /**
     * Resolves AniList types for manga entries that do not have one yet,
     * and AniList scores for both sides, one at a time. The metadata
     * service caches for a week and cools down on rate limits, so this
     * stays cheap after the first pass; entries whose metadata cannot
     * be matched stay manga and show no rating.
     *
     * Attempted is marked only on a terminal metadata answer
     * (Success or NoMatch), fingerprinted by entry identity. A
     * Failure — offline cold start, a 429 cooldown — leaves the
     * title unattempted: bounded retries run inside the pass,
     * and the next library emission or a reconnect retries it
     * again, mirroring History and Updates. Retry spacing
     * grows (15s, 30s, 45s) so the chain spans the metadata
     * service's 60s rate-limit cooldown, and one final retry
     * follows five quiet minutes after the chain exhausts.
     * An identity change mid-pass cancels and restarts the
     * pass with the changed titles first — only when the
     * priority set gained ids the running pass does not
     * already head with, so an emission burst cannot
     * re-cancel the expedited rerun — retaining a
     * proven-adult flag until the new identity's answer
     * settles.
     */
    private fun resolveTypesInBackground(
        libraryManga: List<tachiyomi.domain.library.manga.LibraryManga>,
        libraryAnime: List<tachiyomi.domain.library.anime.LibraryAnime>,
        attempt: Int = 0,
        isFinalRetry: Boolean = false,
    ) {
        // A fresh trigger (emission, reconnect, manual retry)
        // supersedes a scheduled bounded retry, final included.
        // Cancelled under the lock, mirroring History: the
        // retry chain assigns retryJob under the same lock,
        // so a fresh trigger can never race a chain that is
        // publishing its next job.
        if (attempt == 0 && !isFinalRetry) {
            synchronized(resolveLock) {
                retryJob?.cancel()
                retryJob = null
            }
        }
        // Identity changes are detected before the active-job
        // check, under the lock: a manual match that lands
        // mid-pass must not wait out the whole pass with a
        // stale badge showing. Detection clears the stale
        // resolution at once (a proven-adult flag is retained
        // until the new answer settles) and queues the changed
        // titles first; an active pass is cancelled and
        // restarted so a title changed to an adult identity
        // hides within one lookup, not one pass.
        val pending = synchronized(resolveLock) {
            val detected = detectIdentityChangesLocked(libraryManga, libraryAnime)
            val identityChanged = detected.changedMangaIds.isNotEmpty() ||
                detected.changedAnimeIds.isNotEmpty()
            // Expedite on a fresh identity change, on
            // priority ids the running pass does not already
            // head with, or on a fingerprint that moved away
            // from the running pass's snapshot: an id the
            // pass already went past (or whose change the
            // collect-side detection consumed first, leaving
            // its attempted mark null) must not wait out the
            // pass's tail. During an emission burst the
            // rerun keeps its snapshot, so later emissions
            // queue behind it instead of cancelling it again,
            // and the priority title hides within one lookup.
            val priorityGained = priorityMangaIds.any { it !in runningPriorityMangaIds } ||
                priorityAnimeIds.any { it !in runningPriorityAnimeIds }
            val expedite = identityChanged || priorityGained || detected.runningDrifted
            if (resolveJob?.isActive == true || resolveStarting) {
                // Never drop the ask: one more pass runs when
                // the current job completes, recomputing what
                // is pending. An identity change also cancels
                // the running pass now; a pass still starting
                // cancels itself once its job is published.
                resolveQueued = true
                if (expedite) {
                    resolveRestartRequested = true
                    resolveJob?.cancel()
                }
                return@synchronized ResolveStart.Queued(identityChanged)
            }
            val pendingManga = libraryManga
                .distinctBy { it.manga.id }
                .filter { entry ->
                    val manga = entry.manga
                    manga.id !in resolvedTypes &&
                        attemptedTypeFingerprints[manga.id] != mangaFingerprint(manga)
                }
                .sortedBy { entry ->
                    if (entry.manga.id in priorityMangaIds) 0 else 1
                }
            val pendingAnime = libraryAnime
                .distinctBy { it.anime.id }
                .filter { entry ->
                    val anime = entry.anime
                    attemptedAnimeFingerprints[anime.id] != animeFingerprint(anime)
                }
                .sortedBy { entry ->
                    if (entry.anime.id in priorityAnimeIds) 0 else 1
                }
            resolveRestartRequested = false
            if (pendingManga.isEmpty() && pendingAnime.isEmpty()) {
                ResolveStart.Empty(identityChanged)
            } else {
                resolveStarting = true
                runningPriorityMangaIds = priorityMangaIds.toSet()
                runningPriorityAnimeIds = priorityAnimeIds.toSet()
                runningMangaFingerprints.clear()
                pendingManga.forEach { entry ->
                    runningMangaFingerprints[entry.manga.id] =
                        mangaFingerprint(entry.manga)
                }
                runningAnimeFingerprints.clear()
                pendingAnime.forEach { entry ->
                    runningAnimeFingerprints[entry.anime.id] =
                        animeFingerprint(entry.anime)
                }
                ResolveStart.Start(pendingManga, pendingAnime, identityChanged)
            }
        }
        val (pendingManga, pendingAnime, identityChanged) = when (pending) {
            is ResolveStart.Queued -> {
                if (pending.identityChanged) typeResolutionVersion.update { it + 1 }
                return
            }

            is ResolveStart.Empty -> {
                if (pending.identityChanged) typeResolutionVersion.update { it + 1 }
                return
            }

            is ResolveStart.Start -> Triple(
                pending.pendingManga,
                pending.pendingAnime,
                pending.identityChanged,
            )
        }
        if (identityChanged) typeResolutionVersion.update { it + 1 }
        // Titles being identified say so on their cards; until
        // identification succeeds a card shows no type word at all,
        // so nothing is ever guessed under the user. Titles a
        // previous pass left failed are identifying again, so
        // their failed row clears while this pass runs.
        val pendingMangaIds = pendingManga.map { it.manga.id }.toSet()
        val failedSnapshots = synchronized(resolveLock) {
            failedTypeIds.removeAll(pendingMangaIds)
            softFailedTypeIds.removeAll(pendingMangaIds)
            visibleFailedSnapshotsLocked()
        }
        mutableState.update { state ->
            state.copy(
                // Titles that left the library mid-pass lose
                // their identifying mark with their card, and
                // tier-hidden titles carry no identifying mark
                // the user could act on.
                identifyingIds = (
                    (
                        state.identifyingIds intersect
                            libraryManga.map { it.manga.id }.toSet()
                        ) +
                        pendingMangaIds
                    )
                    .filter { it in lastVisibleMangaIds }.toSet(),
                failedTypeIds = failedSnapshots.first,
                softFailedTypeIds = failedSnapshots.second,
            )
        }
        val job = try {
            screenModelScope.launchIO {
                val failedMangaIds = mutableListOf<Long>()
                val failedAnimeIds = mutableListOf<Long>()
                pendingManga.forEach { libraryEntry ->
                    // Re-read the entry row before the
                    // lookup, mirroring History: the pending
                    // snapshot can lag a manual confirm
                    // committed after the pass was decided,
                    // and the lookup must answer for the
                    // identity the entry has now.
                    val manga = try {
                        getManga.await(libraryEntry.manga.id)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                    if (manga == null) {
                        if (lastLibraryManga.any {
                                it.manga.id == libraryEntry.manga.id
                            }
                        ) {
                            failedMangaIds += libraryEntry.manga.id
                        }
                        return@forEach
                    }
                    if (!manga.favorite) return@forEach
                    val fingerprint = mangaFingerprint(manga)
                    val alreadyAttempted = synchronized(resolveLock) {
                        knownMangaRows[manga.id] = manga
                        runningMangaFingerprints[manga.id] = fingerprint
                        attemptedTypeFingerprints[manga.id] == fingerprint
                    }
                    if (alreadyAttempted) {
                        mutableState.update { state ->
                            state.copy(
                                identifyingIds = state.identifyingIds - manga.id,
                            )
                        }
                        return@forEach
                    }
                    val result = try {
                        workMetadataService.getMetadataResult(
                            title = manga.title,
                            isAnime = false,
                            anilistId = manga.anilistId,
                            entrySourceId = manga.source,
                            entryUrl = manga.url,
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        WorkMetadataService.MetadataResult.Failure()
                    }
                    // Stale-landing guard: re-read the
                    // entry row. A verdict for an identity
                    // the entry no longer has is discarded,
                    // never published or recorded, and the
                    // expedited rerun resolves the current
                    // identity first. A title that left the
                    // library needs no restart; its stale
                    // answer is discarded.
                    val current = try {
                        getManga.await(manga.id)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                    if (current == null) {
                        if (lastLibraryManga.any { it.manga.id == manga.id }) {
                            failedMangaIds += manga.id
                        }
                        return@forEach
                    }
                    if (!current.favorite) return@forEach
                    if (mangaFingerprint(current) != fingerprint) {
                        restartResolveForIdentityChange(mangaId = manga.id, animeId = null)
                    }
                    synchronized(resolveLock) { knownMangaRows[manga.id] = current }
                    // The retained state this landing must
                    // not clear for a newer identity: a
                    // verdict settled for identity A never
                    // clears identity B's retained flag, and
                    // the fingerprint-scoped record below
                    // settles A only (the post-record and
                    // mutation-lock checks restore B).
                    val retainedBefore = synchronized(resolveLock) {
                        resolvedAdult["manga-${manga.id}"] == true
                    }
                    val persistedBefore = workMetadataService.persistedAdultVerdict(
                        isAnime = false,
                        entrySourceId = current.source,
                        entryUrl = current.url,
                        identityFingerprint = fingerprint,
                    )
                    val settledMetadata = (
                        result as?
                            WorkMetadataService.MetadataResult.Success
                        )
                        ?.metadata?.takeIf { it.matchConfidence == 3 }
                    val settled = settledMetadata != null ||
                        result is WorkMetadataService.MetadataResult.NoMatch
                    // Record, then re-verify by DB re-read:
                    // identity B can commit between the
                    // landing re-read and the record. The
                    // record is fingerprint-scoped, so it
                    // settles A only; on drift the retained
                    // flag stands, an adult verdict is
                    // re-recorded at B when a record existed
                    // pre-landing, and the expedited rerun
                    // settles B. This re-read narrows the
                    // verify→mutate window but cannot close
                    // it alone — B can still commit after
                    // it — so the flag mutation below
                    // re-validates against the
                    // detection-maintained known row inside
                    // the mutation lock, and a change landing
                    // after both checks is seeded back by
                    // detection before any publish computes
                    // pages. An unreadable re-read fails
                    // closed the same way; the rerun
                    // retries it.
                    if (settled) {
                        workMetadataService.recordSettledAdultVerdict(
                            isAnime = false,
                            entrySourceId = current.source,
                            entryUrl = current.url,
                            identityFingerprint = fingerprint,
                            isAdult = settledMetadata?.isAdult,
                        )
                        val verified = try {
                            getManga.await(manga.id)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        }
                        val verifiedFingerprint = verified?.let {
                            mangaFingerprint(it)
                        }
                        if (verifiedFingerprint != fingerprint) {
                            synchronized(resolveLock) {
                                if (verified != null) {
                                    knownMangaRows[manga.id] = verified
                                }
                                resolvedTypes.remove(manga.id)
                                resolvedScores.remove("manga-${manga.id}")
                                if (retainedBefore ||
                                    persistedBefore ||
                                    settledMetadata?.isAdult == true
                                ) {
                                    resolvedAdult["manga-${manga.id}"] = true
                                }
                                failedTypeIds.remove(manga.id)
                                softFailedTypeIds.remove(manga.id)
                                manualRetriedIds.remove(manga.id)
                            }
                            if (persistedBefore) {
                                workMetadataService.recordSettledAdultVerdict(
                                    isAnime = false,
                                    entrySourceId = verified?.source
                                        ?: current.source,
                                    entryUrl = verified?.url ?: current.url,
                                    identityFingerprint = verifiedFingerprint
                                        ?: fingerprint,
                                    isAdult = true,
                                )
                            }
                            typeResolutionVersion.update { it + 1 }
                            restartResolveForIdentityChange(
                                mangaId = manga.id,
                                animeId = null,
                            )
                        }
                    }
                    // Mutation-lock re-validation: each flag
                    // mutation below first re-checks this
                    // landing's fingerprint against the
                    // detection-maintained known row inside
                    // the same lock acquisition. A drifted
                    // landing applies nothing of A's — the
                    // retained flag stands — and finishes
                    // through the restore path instead.
                    var driftedAtMutation = false
                    var driftedKnownManga: Manga? = null
                    when (result) {
                        is WorkMetadataService.MetadataResult.Success -> {
                            val metadata = result.metadata
                            // Exact metadata that calls a manga-side
                            // entry ANIME or OTHER contradicts the
                            // shelf it sits on: it resolves nothing
                            // (no badge, no score) and follows the
                            // failed path, instead of being coerced
                            // into a guessed MANGA badge. Its adult
                            // flag still counts — hiding is the
                            // safe side. A guarded match resolves
                            // nothing either; both are terminal
                            // answers, so the identity is attempted.
                            val contradictory = metadata.matchConfidence == 3 &&
                                (
                                    metadata.type == WorkType.ANIME ||
                                        metadata.type == WorkType.OTHER
                                    )
                            // The settled verdict was recorded
                            // and re-verified above; guarded
                            // matches record nothing.
                            if (metadata.matchConfidence == 3 && !contradictory) {
                                val snapshots = synchronized(resolveLock) {
                                    if (mangaLandingDriftedLocked(manga.id, fingerprint)) {
                                        driftedAtMutation = true
                                        driftedKnownManga = knownMangaRows[manga.id]
                                        resolvedTypes.remove(manga.id)
                                        resolvedScores.remove("manga-${manga.id}")
                                        if (retainedBefore ||
                                            persistedBefore ||
                                            metadata.isAdult
                                        ) {
                                            resolvedAdult["manga-${manga.id}"] = true
                                        }
                                        failedTypeIds.remove(manga.id)
                                        softFailedTypeIds.remove(manga.id)
                                        manualRetriedIds.remove(manga.id)
                                    } else {
                                        attemptedTypeFingerprints[manga.id] = fingerprint
                                        priorityMangaIds -= manga.id
                                        resolvedTypes[manga.id] = metadata.type
                                        resolvedAdult["manga-${manga.id}"] = metadata.isAdult
                                        resolvedMetadataGenres["manga-${manga.id}"] =
                                            metadata.genres
                                        metadata.averageScore?.let { score ->
                                            resolvedScores["manga-${manga.id}"] = score
                                        }
                                        failedTypeIds -= manga.id
                                        softFailedTypeIds -= manga.id
                                        manualRetriedIds -= manga.id
                                    }
                                    visibleFailedSnapshotsLocked()
                                }
                                if (driftedAtMutation) {
                                    finishMangaDriftedLanding(
                                        mangaId = manga.id,
                                        knownRow = driftedKnownManga,
                                        persistedBefore = persistedBefore,
                                        fallbackSource = current.source,
                                        fallbackUrl = current.url,
                                        fallbackFingerprint = fingerprint,
                                    )
                                }
                                mutableState.update { state ->
                                    state.copy(
                                        identifyingIds = state.identifyingIds - manga.id,
                                        failedTypeIds = snapshots.first,
                                        softFailedTypeIds = snapshots.second,
                                    )
                                }
                                typeResolutionVersion.update { it + 1 }
                            } else {
                                synchronized(resolveLock) {
                                    if (mangaLandingDriftedLocked(manga.id, fingerprint)) {
                                        driftedAtMutation = true
                                        driftedKnownManga = knownMangaRows[manga.id]
                                        resolvedTypes.remove(manga.id)
                                        resolvedScores.remove("manga-${manga.id}")
                                        if (retainedBefore ||
                                            persistedBefore ||
                                            (contradictory && metadata.isAdult)
                                        ) {
                                            resolvedAdult["manga-${manga.id}"] = true
                                        }
                                        failedTypeIds.remove(manga.id)
                                        softFailedTypeIds.remove(manga.id)
                                        manualRetriedIds.remove(manga.id)
                                    } else {
                                        attemptedTypeFingerprints[manga.id] = fingerprint
                                        priorityMangaIds -= manga.id
                                        if (contradictory) {
                                            resolvedAdult["manga-${manga.id}"] =
                                                metadata.isAdult
                                            resolvedMetadataGenres["manga-${manga.id}"] =
                                                metadata.genres
                                        }
                                    }
                                }
                                if (driftedAtMutation) {
                                    finishMangaDriftedLanding(
                                        mangaId = manga.id,
                                        knownRow = driftedKnownManga,
                                        persistedBefore = persistedBefore,
                                        fallbackSource = current.source,
                                        fallbackUrl = current.url,
                                        fallbackFingerprint = fingerprint,
                                    )
                                }
                                if (contradictory) {
                                    typeResolutionVersion.update { it + 1 }
                                }
                                markTypeFailed(manga.id)
                            }
                        }

                        is WorkMetadataService.MetadataResult.NoMatch -> {
                            // Settled NoMatch clears a stale adult
                            // flag from the previous identity: the
                            // flag was retained while the new
                            // identity resolved, and only a settled
                            // non-adult answer (this, or conf-3
                            // isAdult=false) may clear it. A guarded
                            // match above retains it (fail-closed).
                            // The persisted verdict was cleared
                            // by the record above.
                            val settledChange = synchronized(resolveLock) {
                                if (mangaLandingDriftedLocked(manga.id, fingerprint)) {
                                    driftedAtMutation = true
                                    driftedKnownManga = knownMangaRows[manga.id]
                                    resolvedTypes.remove(manga.id)
                                    resolvedScores.remove("manga-${manga.id}")
                                    if (retainedBefore || persistedBefore) {
                                        resolvedAdult["manga-${manga.id}"] = true
                                    }
                                    failedTypeIds.remove(manga.id)
                                    softFailedTypeIds.remove(manga.id)
                                    manualRetriedIds.remove(manga.id)
                                    false
                                } else {
                                    attemptedTypeFingerprints[manga.id] = fingerprint
                                    priorityMangaIds -= manga.id
                                    val wasAdult =
                                        resolvedAdult.remove("manga-${manga.id}") == true
                                    val hadScore =
                                        resolvedScores.remove("manga-${manga.id}") != null
                                    val hadExplicitGenres = AdultPolicy.hasExplicitTag(
                                        resolvedMetadataGenres.remove("manga-${manga.id}"),
                                    )
                                    wasAdult || hadScore || hadExplicitGenres
                                }
                            }
                            if (driftedAtMutation) {
                                finishMangaDriftedLanding(
                                    mangaId = manga.id,
                                    knownRow = driftedKnownManga,
                                    persistedBefore = persistedBefore,
                                    fallbackSource = current.source,
                                    fallbackUrl = current.url,
                                    fallbackFingerprint = fingerprint,
                                )
                            }
                            if (settledChange) {
                                typeResolutionVersion.update { it + 1 }
                            }
                            markTypeFailed(manga.id)
                        }

                        is WorkMetadataService.MetadataResult.Failure -> {
                            // Not attempted, not failed yet: the
                            // title stays identifying while the
                            // bounded retries below run.
                            failedMangaIds += manga.id
                        }
                    }
                }
                pendingAnime.forEach { libraryEntry ->
                    // Re-read the entry row before the
                    // lookup, mirroring the manga side.
                    val anime = try {
                        getAnime.await(libraryEntry.anime.id)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                    if (anime == null) {
                        if (lastLibraryAnime.any {
                                it.anime.id == libraryEntry.anime.id
                            }
                        ) {
                            failedAnimeIds += libraryEntry.anime.id
                        }
                        return@forEach
                    }
                    if (!anime.favorite) return@forEach
                    val fingerprint = animeFingerprint(anime)
                    val alreadyAttempted = synchronized(resolveLock) {
                        knownAnimeRows[anime.id] = anime
                        runningAnimeFingerprints[anime.id] = fingerprint
                        attemptedAnimeFingerprints[anime.id] == fingerprint
                    }
                    if (alreadyAttempted) return@forEach
                    val result = try {
                        workMetadataService.getMetadataResult(
                            title = anime.title,
                            isAnime = true,
                            anilistId = anime.anilistId,
                            entrySourceId = anime.source,
                            entryUrl = anime.url,
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        WorkMetadataService.MetadataResult.Failure()
                    }
                    // Stale-landing guard: re-read the
                    // entry row, mirroring the manga side.
                    val current = try {
                        getAnime.await(anime.id)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                    if (current == null) {
                        if (lastLibraryAnime.any { it.anime.id == anime.id }) {
                            failedAnimeIds += anime.id
                        }
                        return@forEach
                    }
                    if (!current.favorite) return@forEach
                    if (animeFingerprint(current) != fingerprint) {
                        restartResolveForIdentityChange(mangaId = null, animeId = anime.id)
                    }
                    synchronized(resolveLock) { knownAnimeRows[anime.id] = current }
                    val retainedBefore = synchronized(resolveLock) {
                        resolvedAdult["anime-${anime.id}"] == true
                    }
                    val persistedBefore = workMetadataService.persistedAdultVerdict(
                        isAnime = true,
                        entrySourceId = current.source,
                        entryUrl = current.url,
                        identityFingerprint = fingerprint,
                    )
                    val settledMetadata = (
                        result as?
                            WorkMetadataService.MetadataResult.Success
                        )
                        ?.metadata?.takeIf { it.matchConfidence == 3 }
                    val settled = settledMetadata != null ||
                        result is WorkMetadataService.MetadataResult.NoMatch
                    // Record, then re-verify by DB re-read,
                    // mirroring the manga side: the re-read
                    // narrows the verify→mutate window, and
                    // the mutation-lock re-validation below
                    // is the gate that closes it.
                    if (settled) {
                        workMetadataService.recordSettledAdultVerdict(
                            isAnime = true,
                            entrySourceId = current.source,
                            entryUrl = current.url,
                            identityFingerprint = fingerprint,
                            isAdult = settledMetadata?.isAdult,
                        )
                        val verified = try {
                            getAnime.await(anime.id)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        }
                        val verifiedFingerprint = verified?.let {
                            animeFingerprint(it)
                        }
                        if (verifiedFingerprint != fingerprint) {
                            synchronized(resolveLock) {
                                if (verified != null) {
                                    knownAnimeRows[anime.id] = verified
                                }
                                resolvedScores.remove("anime-${anime.id}")
                                if (retainedBefore ||
                                    persistedBefore ||
                                    settledMetadata?.isAdult == true
                                ) {
                                    resolvedAdult["anime-${anime.id}"] = true
                                }
                            }
                            if (persistedBefore) {
                                workMetadataService.recordSettledAdultVerdict(
                                    isAnime = true,
                                    entrySourceId = verified?.source
                                        ?: current.source,
                                    entryUrl = verified?.url ?: current.url,
                                    identityFingerprint = verifiedFingerprint
                                        ?: fingerprint,
                                    isAdult = true,
                                )
                            }
                            typeResolutionVersion.update { it + 1 }
                            restartResolveForIdentityChange(
                                mangaId = null,
                                animeId = anime.id,
                            )
                        }
                    }
                    // Mutation-lock re-validation, mirroring
                    // the manga side.
                    var driftedAtMutation = false
                    var driftedKnownAnime: Anime? = null
                    when (result) {
                        is WorkMetadataService.MetadataResult.Success -> {
                            val exact = result.metadata.takeIf {
                                it.matchConfidence == 3
                            }
                            // The settled verdict was recorded
                            // and re-verified above.
                            synchronized(resolveLock) {
                                if (animeLandingDriftedLocked(anime.id, fingerprint)) {
                                    driftedAtMutation = true
                                    driftedKnownAnime = knownAnimeRows[anime.id]
                                    resolvedScores.remove("anime-${anime.id}")
                                    if (retainedBefore ||
                                        persistedBefore ||
                                        exact?.isAdult == true
                                    ) {
                                        resolvedAdult["anime-${anime.id}"] = true
                                    }
                                } else {
                                    attemptedAnimeFingerprints[anime.id] = fingerprint
                                    priorityAnimeIds -= anime.id
                                    exact?.let { metadata ->
                                        resolvedAdult["anime-${anime.id}"] = metadata.isAdult
                                        resolvedMetadataGenres["anime-${anime.id}"] =
                                            metadata.genres
                                        metadata.averageScore?.let { score ->
                                            resolvedScores["anime-${anime.id}"] = score
                                        }
                                    }
                                }
                            }
                            if (driftedAtMutation) {
                                finishAnimeDriftedLanding(
                                    animeId = anime.id,
                                    knownRow = driftedKnownAnime,
                                    persistedBefore = persistedBefore,
                                    fallbackSource = current.source,
                                    fallbackUrl = current.url,
                                    fallbackFingerprint = fingerprint,
                                )
                            }
                            if (exact != null) {
                                typeResolutionVersion.update { it + 1 }
                            }
                        }

                        is WorkMetadataService.MetadataResult.NoMatch -> {
                            // Settled NoMatch clears a stale adult
                            // flag, mirroring the manga side: the
                            // title unhides only now that the new
                            // identity's answer has settled. The
                            // persisted verdict was cleared by
                            // the record above.
                            val settledChange = synchronized(resolveLock) {
                                if (animeLandingDriftedLocked(anime.id, fingerprint)) {
                                    driftedAtMutation = true
                                    driftedKnownAnime = knownAnimeRows[anime.id]
                                    resolvedScores.remove("anime-${anime.id}")
                                    if (retainedBefore || persistedBefore) {
                                        resolvedAdult["anime-${anime.id}"] = true
                                    }
                                    false
                                } else {
                                    attemptedAnimeFingerprints[anime.id] = fingerprint
                                    priorityAnimeIds -= anime.id
                                    val wasAdult =
                                        resolvedAdult.remove("anime-${anime.id}") == true
                                    val hadScore =
                                        resolvedScores.remove("anime-${anime.id}") != null
                                    val hadExplicitGenres = AdultPolicy.hasExplicitTag(
                                        resolvedMetadataGenres.remove("anime-${anime.id}"),
                                    )
                                    wasAdult || hadScore || hadExplicitGenres
                                }
                            }
                            if (driftedAtMutation) {
                                finishAnimeDriftedLanding(
                                    animeId = anime.id,
                                    knownRow = driftedKnownAnime,
                                    persistedBefore = persistedBefore,
                                    fallbackSource = current.source,
                                    fallbackUrl = current.url,
                                    fallbackFingerprint = fingerprint,
                                )
                            }
                            if (settledChange) {
                                typeResolutionVersion.update { it + 1 }
                            }
                        }

                        is WorkMetadataService.MetadataResult.Failure -> {
                            failedAnimeIds += anime.id
                        }
                    }
                }
                // Bounded retry for failed lookups: the next
                // emission and a reconnect retry too, but a
                // quiet screen must not wait for one — an
                // offline cold start heals itself once the
                // network answers. Spacing grows (15s, 30s,
                // 45s; 90s cumulative) so the chain spans the
                // 60s rate-limit cooldown: a 429 at pass 0
                // heals at +90s with no tap or restart, and
                // ids stay unattempted if even that fails.
                if (failedMangaIds.isNotEmpty() || failedAnimeIds.isNotEmpty()) {
                    if (attempt < MAX_METADATA_RETRIES) {
                        synchronized(resolveLock) {
                            retryJob?.cancel()
                            retryJob = screenModelScope.launchIO {
                                delay(METADATA_RETRY_DELAY_MS * (attempt + 1))
                                resolveTypesInBackground(
                                    lastLibraryManga,
                                    lastLibraryAnime,
                                    attempt + 1,
                                )
                            }
                        }
                    } else {
                        // Retries exhausted: manga titles surface
                        // the failed row (manual Retry). Every
                        // failed id stays unattempted, so the
                        // next emission or reconnect retries it
                        // without process death.
                        failedMangaIds.forEach { markTypeFailed(it) }
                        if (!isFinalRetry) {
                            // One final retry after five quiet
                            // minutes: a double rate-limit can
                            // exhaust the chain on a screen that
                            // never emits again, and the anime
                            // side has no manual affordance to
                            // heal by. A fresh trigger supersedes
                            // it; if it fails too, the next
                            // trigger owns the heal.
                            synchronized(resolveLock) {
                                retryJob?.cancel()
                                retryJob = screenModelScope.launchIO {
                                    delay(FINAL_METADATA_RETRY_DELAY_MS)
                                    resolveTypesInBackground(
                                        lastLibraryManga,
                                        lastLibraryAnime,
                                        attempt = MAX_METADATA_RETRIES,
                                        isFinalRetry = true,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } catch (_: Exception) {
            // A launch that never happened must not wedge every
            // later pass behind the starting flag.
            synchronized(resolveLock) { resolveStarting = false }
            return
        }
        val restartOnPublish = synchronized(resolveLock) {
            resolveJob = job
            resolveStarting = false
            // An identity change that landed while this pass
            // was starting could not cancel it yet; cancel now
            // so the expedited rerun starts at once.
            resolveRestartRequested
        }
        job.invokeOnCompletion {
            val rerun = synchronized(resolveLock) {
                if (resolveJob === job) {
                    resolveJob = null
                    runningPriorityMangaIds = emptySet()
                    runningPriorityAnimeIds = emptySet()
                    runningMangaFingerprints.clear()
                    runningAnimeFingerprints.clear()
                }
                // Exactly one follow-up pass: the flags are
                // consumed before relaunching, and the new pass
                // recomputes pending work (changed titles
                // first) from the latest library.
                val queued = resolveQueued || resolveRestartRequested
                resolveQueued = false
                resolveRestartRequested = false
                queued
            }
            if (rerun) {
                resolveTypesInBackground(lastLibraryManga, lastLibraryAnime)
            }
        }
        if (restartOnPublish) job.cancel()
    }

    /** Outcome of the locked resolve decision. */
    private sealed interface ResolveStart {
        data class Queued(val identityChanged: Boolean) : ResolveStart
        data class Empty(val identityChanged: Boolean) : ResolveStart
        data class Start(
            val pendingManga: List<tachiyomi.domain.library.manga.LibraryManga>,
            val pendingAnime: List<tachiyomi.domain.library.anime.LibraryAnime>,
            val identityChanged: Boolean,
        ) : ResolveStart
    }

    /**
     * The failed sets as the UI may show them: only titles
     * the tier currently lets through. A tier-hidden title's
     * guarded failure stays in the internal sets (its manual
     * retry still re-resolves it) but never raises the
     * identify-failed row. Caller must hold [resolveLock].
     */
    private fun visibleFailedSnapshotsLocked(): Pair<Set<Long>, Set<Long>> {
        return failedTypeIds.filter { it in lastVisibleMangaIds }.toSet() to
            softFailedTypeIds.filter { it in lastVisibleMangaIds }.toSet()
    }

    /**
     * Puts a manga title in the failed state. A title soft-fails
     * only when its own manual retry fails; a first-time failure
     * always gets the plain failed state, whatever other titles
     * were retried before.
     */
    private fun markTypeFailed(mangaId: Long) {
        val snapshots = synchronized(resolveLock) {
            if (mangaId in manualRetriedIds) {
                softFailedTypeIds += mangaId
            } else {
                failedTypeIds += mangaId
            }
            visibleFailedSnapshotsLocked()
        }
        mutableState.update { state ->
            state.copy(
                identifyingIds = state.identifyingIds - mangaId,
                failedTypeIds = snapshots.first,
                softFailedTypeIds = snapshots.second,
            )
        }
    }

    fun search(query: String?) {
        mutableState.update { it.copy(searchQuery = query) }
    }

    fun setTypeFilter(filter: LibraryTypeFilter) {
        mutableState.update { it.copy(typeFilter = filter) }
    }

    fun setStatusFilter(filter: UnifiedLibraryLogic.StatusFilter) {
        mutableState.update { it.copy(statusFilter = filter) }
    }

    fun startSelection() {
        mutableState.update { it.copy(selectionActive = true) }
    }

    fun toggleSelection(entry: UnifiedLibraryLogic.Entry) {
        mutableState.update { state ->
            val selection = if (entry.key in state.selection) {
                state.selection - entry.key
            } else {
                state.selection + entry.key
            }
            state.copy(selection = selection, selectionActive = true)
        }
    }

    fun selectAll(page: Int) {
        val entries = state.value.pages.getOrNull(page)?.entries.orEmpty()
        mutableState.update {
            it.copy(
                // Union, never replace: titles selected on other
                // lists or under other filters stay selected.
                selection = it.selection + entries.map { entry -> entry.key }.toSet(),
                selectionActive = true,
            )
        }
    }

    fun clearSelection() {
        mutableState.update { it.copy(selection = emptySet(), selectionActive = false) }
    }

    private fun selectedEntries(): List<UnifiedLibraryLogic.Entry> {
        val selection = state.value.selection
        if (selection.isEmpty()) return emptyList()
        // Built from the full library, not the visible pages: titles
        // in hidden lists and titles hidden by the current filter
        // are counted in the selection, so they must take part in
        // selection actions too.
        val mangaEntries = lastLibraryManga
            .distinctBy { it.manga.id }
            .map { libraryManga ->
                UnifiedLibraryLogic.mangaEntry(libraryManga).withResolvedType()
            }
        val animeEntries = lastLibraryAnime
            .distinctBy { it.anime.id }
            .map { UnifiedLibraryLogic.animeEntry(it) }
        return (mangaEntries + animeEntries).filter { it.key in selection }
    }

    fun markSelectionRead(read: Boolean) {
        val entries = selectedEntries()
        if (entries.isEmpty()) return
        screenModelScope.launchNonCancellable {
            try {
                entries.forEach { entry ->
                    entry.manga?.let { setReadStatus.await(manga = it.manga, read = read) }
                    entry.anime?.let { setSeenStatus.await(anime = it.anime, seen = read) }
                }
                clearSelection()
            } catch (_: Exception) {
                mutableState.update { it.copy(actionError = true) }
            }
        }
    }

    /**
     * Bulk download for the selection: queues the next [amount]
     * unread chapters / unseen episodes of every selected title
     * (null = all of them), skipping already downloaded or
     * queued items — the action the legacy per-side libraries
     * had and the unified selection was missing.
     */
    fun downloadSelection(amount: Int?) {
        val entries = selectedEntries()
        if (entries.isEmpty()) return
        clearSelection()
        screenModelScope.launchNonCancellable {
            try {
                entries.forEach { entry ->
                    entry.manga?.let { libraryManga ->
                        val manga = libraryManga.manga
                        val chapters = getNextChapters.await(manga.id)
                            .filterNot { chapter ->
                                mangaDownloadManager.getQueuedDownloadOrNull(chapter.id) != null ||
                                    mangaDownloadManager.isChapterDownloaded(
                                        chapter.name,
                                        chapter.scanlator,
                                        manga.title,
                                        manga.source,
                                    )
                            }
                            .let { if (amount != null) it.take(amount) else it }
                        if (chapters.isNotEmpty()) {
                            mangaDownloadManager.downloadChapters(manga, chapters)
                        }
                    }
                    entry.anime?.let { libraryAnime ->
                        val anime = libraryAnime.anime
                        val episodes = getNextEpisodes.await(anime.id)
                            .filterNot { episode ->
                                animeDownloadManager.getQueuedDownloadOrNull(episode.id) != null ||
                                    animeDownloadManager.isEpisodeDownloaded(
                                        episode.name,
                                        episode.scanlator,
                                        anime.title,
                                        anime.source,
                                    )
                            }
                            .let { if (amount != null) it.take(amount) else it }
                        if (episodes.isNotEmpty()) {
                            animeDownloadManager.downloadEpisodes(anime, episodes)
                        }
                    }
                }
            } catch (_: Exception) {
                mutableState.update { it.copy(actionError = true) }
            }
        }
    }

    fun openDeleteDialog() {
        mutableState.update { it.copy(dialog = Dialog.Delete) }
    }

    fun openChangeCategoryDialog() {
        mutableState.update { it.copy(dialog = Dialog.ChangeCategory) }
    }

    fun dismissDialog() {
        mutableState.update { it.copy(dialog = null) }
    }

    fun removeSelectionFromLibrary() {
        val entries = selectedEntries()
        if (entries.isEmpty()) {
            dismissDialog()
            return
        }
        val removed = RemovedSelection(
            mangaIds = entries.mapNotNull { it.manga?.manga?.id }.distinct(),
            animeIds = entries.mapNotNull { it.anime?.anime?.id }.distinct(),
        )
        dismissDialog()
        screenModelScope.launchNonCancellable {
            try {
                val mangaUpdates = removed.mangaIds.map { MangaUpdate(favorite = false, id = it) }
                if (mangaUpdates.isNotEmpty()) updateManga.awaitAll(mangaUpdates)

                val animeUpdates = removed.animeIds.map { AnimeUpdate(favorite = false, id = it) }
                if (animeUpdates.isNotEmpty()) updateAnime.awaitAll(animeUpdates)

                clearSelection()
                // The UI turns this into a Snackbar with Undo. A
                // second remove while that snackbar is up adds to
                // the pending undo instead of replacing it, so one
                // Undo restores everything removed in the window.
                mutableState.update { state ->
                    val pending = state.removedSelection
                    state.copy(
                        removedSelection = if (pending == null) {
                            removed
                        } else {
                            RemovedSelection(
                                mangaIds = (pending.mangaIds + removed.mangaIds).distinct(),
                                animeIds = (pending.animeIds + removed.animeIds).distinct(),
                            )
                        },
                    )
                }
            } catch (_: Exception) {
                mutableState.update { it.copy(actionError = true) }
            }
        }
    }

    /** Restores the titles the last remove took out of the library. */
    fun undoRemove() {
        val removed = state.value.removedSelection ?: return
        mutableState.update { it.copy(removedSelection = null) }
        screenModelScope.launchNonCancellable {
            try {
                val mangaUpdates = removed.mangaIds.map { MangaUpdate(favorite = true, id = it) }
                if (mangaUpdates.isNotEmpty()) updateManga.awaitAll(mangaUpdates)

                val animeUpdates = removed.animeIds.map { AnimeUpdate(favorite = true, id = it) }
                if (animeUpdates.isNotEmpty()) updateAnime.awaitAll(animeUpdates)
            } catch (_: Exception) {
                mutableState.update { it.copy(actionError = true) }
            }
        }
    }

    /**
     * Clears the pending undo only when it is still [removed]: a
     * snackbar dismissed because a newer remove replaced it must
     * not wipe the accumulated undo.
     */
    fun consumeRemovedSelection(removed: RemovedSelection) {
        mutableState.update { state ->
            if (state.removedSelection == removed) {
                state.copy(removedSelection = null)
            } else {
                state
            }
        }
    }

    fun consumeActionError() {
        mutableState.update { it.copy(actionError = false) }
    }

    /** Moves the selection to one unified category (per-side category ids). */
    fun moveSelectionToCategory(category: UnifiedLibraryLogic.UnifiedCategory) {
        val entries = selectedEntries()
        if (entries.isEmpty()) {
            dismissDialog()
            return
        }
        dismissDialog()
        screenModelScope.launchNonCancellable {
            try {
                // The selection clears only after a real move.
                if (moveEntriesToCategory(entries, category)) {
                    clearSelection()
                } else {
                    mutableState.update { it.copy(actionError = true) }
                }
            } catch (_: Exception) {
                mutableState.update { it.copy(actionError = true) }
            }
        }
    }

    /**
     * Creates a new list from inside the Move dialog, then moves into
     * it. A list with the same name is reused, never duplicated.
     */
    fun createCategoryAndMove(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        val entries = selectedEntries()
        dismissDialog()
        screenModelScope.launchNonCancellable {
            try {
                val moved = moveEntriesToCategory(
                    entries,
                    UnifiedLibraryLogic.UnifiedCategory(
                        key = trimmed.lowercase(),
                        displayName = trimmed,
                        mangaCategoryId = null,
                        animeCategoryId = null,
                        isSystem = false,
                    ),
                )
                if (moved) {
                    clearSelection()
                } else {
                    mutableState.update { it.copy(actionError = true) }
                }
            } catch (_: Exception) {
                mutableState.update { it.copy(actionError = true) }
            }
        }
    }

    /**
     * Moves entries into a unified category. When the target list has
     * no category on an entry's side, that side's category is created
     * (or a same-name one reused) instead of dumping the entry into
     * the default list. Returns false when a needed category could
     * not be created, so callers keep the selection and say so.
     */
    private suspend fun moveEntriesToCategory(
        entries: List<UnifiedLibraryLogic.Entry>,
        category: UnifiedLibraryLogic.UnifiedCategory,
    ): Boolean {
        val mangaCategoryId = if (category.isSystem) {
            category.mangaCategoryId?.takeIf { it != 0L }
        } else {
            category.mangaCategoryId?.takeIf { it != 0L }
                ?: if (entries.any { it.manga != null }) {
                    ensureMangaCategoryId(category.displayName)
                } else {
                    null
                }
        }
        val animeCategoryId = if (category.isSystem) {
            category.animeCategoryId?.takeIf { it != 0L }
        } else {
            category.animeCategoryId?.takeIf { it != 0L }
                ?: if (entries.any { it.anime != null }) {
                    ensureAnimeCategoryId(category.displayName)
                } else {
                    null
                }
        }
        if (!category.isSystem) {
            if (entries.any { it.manga != null } && mangaCategoryId == null) return false
            if (entries.any { it.anime != null } && animeCategoryId == null) return false
        }
        entries.forEach { entry ->
            entry.manga?.let {
                val ids = mangaCategoryId?.let { id -> listOf(id) } ?: emptyList()
                setMangaCategories.await(it.manga.id, ids)
            }
            entry.anime?.let {
                val ids = animeCategoryId?.let { id -> listOf(id) } ?: emptyList()
                setAnimeCategories.await(it.anime.id, ids)
            }
        }
        return true
    }

    /**
     * The manga category with this name, creating it when missing. A
     * same-name hidden list is shown again and reused, so moved
     * titles never vanish into a hidden list.
     */
    private suspend fun ensureMangaCategoryId(name: String): Long? {
        val existing = getAllMangaCategories.await()
            .firstOrNull { it.name.equals(name, ignoreCase = true) }
        if (existing != null) {
            if (existing.hidden) {
                // A failed unhide must not hand back the id: titles
                // would move into a still-hidden list while the move
                // reports success. Null makes the caller surface
                // the failure and keep the selection.
                val result = hideMangaCategory.await(existing)
                if (result is HideMangaCategory.Result.InternalError) return null
            }
            return existing.id
        }
        createMangaCategory.await(name)
        return getAllMangaCategories.await()
            .firstOrNull { it.name.equals(name, ignoreCase = true) }?.id
    }

    /** Anime twin of [ensureMangaCategoryId]. */
    private suspend fun ensureAnimeCategoryId(name: String): Long? {
        val existing = getAllAnimeCategories.await()
            .firstOrNull { it.name.equals(name, ignoreCase = true) }
        if (existing != null) {
            if (existing.hidden) {
                // Same rule as the manga side: a failed unhide
                // returns null so the move fails honestly.
                val result = hideAnimeCategory.await(existing)
                if (result is HideAnimeCategory.Result.InternalError) return null
            }
            return existing.id
        }
        createAnimeCategory.await(name)
        return getAllAnimeCategories.await()
            .firstOrNull { it.name.equals(name, ignoreCase = true) }?.id
    }

    /** Shows a hidden list again (both sides when both are hidden). */
    fun unhideCategory(hidden: HiddenCategory) {
        screenModelScope.launchNonCancellable {
            try {
                // The hide interactors report failure as a Result,
                // not an exception; a failed unhide must surface.
                var failed = false
                hidden.mangaCategory?.let {
                    if (hideMangaCategory.await(it) is HideMangaCategory.Result.InternalError) {
                        failed = true
                    }
                }
                hidden.animeCategory?.let {
                    if (hideAnimeCategory.await(it) is HideAnimeCategory.Result.InternalError) {
                        failed = true
                    }
                }
                if (failed) {
                    mutableState.update { it.copy(actionError = true) }
                }
            } catch (_: Exception) {
                mutableState.update { it.copy(actionError = true) }
            }
        }
    }

    /**
     * Retries type identification for titles whose lookup failed.
     * Only ever runs from the user's tap; a title that fails again
     * is soft-failed and never retried automatically.
     */
    fun retryTypeResolution() {
        synchronized(resolveLock) {
            if (failedTypeIds.isEmpty() && softFailedTypeIds.isEmpty()) return
            // Only the titles in this retry may soft-fail afterwards.
            manualRetriedIds += failedTypeIds
            manualRetriedIds += softFailedTypeIds
            failedTypeIds.forEach { attemptedTypeFingerprints.remove(it) }
            softFailedTypeIds.forEach { attemptedTypeFingerprints.remove(it) }
            failedTypeIds.clear()
            softFailedTypeIds.clear()
        }
        mutableState.update {
            it.copy(failedTypeIds = emptySet(), softFailedTypeIds = emptySet())
        }
        // When a pass is already running this queues exactly one
        // follow-up pass on its completion; the retried titles are
        // pending again, so that pass picks them up.
        resolveTypesInBackground(lastLibraryManga, lastLibraryAnime)
    }

    suspend fun getNextUnreadChapter(manga: Manga): Chapter? {
        return getChaptersByMangaId.await(manga.id, applyScanlatorFilter = true)
            .getNextUnread(manga, mangaDownloadManager)
    }

    suspend fun getNextUnseenEpisode(anime: Anime): Episode? {
        return getEpisodesByAnimeId.await(anime.id).getNextUnseen(anime, animeDownloadManager)
    }

    fun setSort(sort: MangaLibrarySort) {
        libraryPreferences.mangaSortingMode().set(sort)
    }

    fun getRandomEntry(page: Int): UnifiedLibraryLogic.Entry? {
        return state.value.pages.getOrNull(page)?.entries?.randomOrNull()
    }

    /**
     * Type chips shown above the grid: at most four choices. Manhua
     * sits under Manga (its cards still badge it as Manhua).
     */
    enum class LibraryTypeFilter {
        ALL,
        MANHWA,
        MANGA,
        ANIME,
    }

    /** A list hidden on one or both sides, with its way back. */
    @Immutable
    data class HiddenCategory(
        val name: String,
        val mangaCategory: Category?,
        val animeCategory: Category?,
    )

    /** Titles the last remove took out, kept for Undo. */
    @Immutable
    data class RemovedSelection(
        val mangaIds: List<Long>,
        val animeIds: List<Long>,
    ) {
        val count: Int
            get() = mangaIds.size + animeIds.size
    }

    @Immutable
    data class Page(
        val category: UnifiedLibraryLogic.UnifiedCategory,
        /** Entries before search/type filtering; drives the chip count. */
        val totalCount: Int,
        val entries: List<UnifiedLibraryLogic.Entry>,
    )

    sealed interface Dialog {
        data object Delete : Dialog
        data object ChangeCategory : Dialog
    }

    @Immutable
    private data class ComputedLibrary(
        val pages: List<Page>,
        val allPages: List<Page>,
        val categories: List<UnifiedLibraryLogic.UnifiedCategory>,
        val totalCount: Int,
        val rawTotalCount: Int,
        val hiddenAdultCount: Int,
        val searchMatchesExist: Boolean,
        val typeMatchesExist: Boolean,
        val pagesWithSearchMatches: Set<String>,
        val pagesWithTypeMatches: Set<String>,
        val searchMatchesInHiddenLists: Boolean,
        val typeMatchesInHiddenLists: Boolean,
        val extensionsReady: Boolean,
        val sortMode: MangaLibrarySort,
        val libraryManga: List<tachiyomi.domain.library.manga.LibraryManga>,
        val libraryAnime: List<tachiyomi.domain.library.anime.LibraryAnime>,
        val visibleEntryKeys: Set<String>,
        val hiddenCategories: List<HiddenCategory>,
        val visibleCategoryCount: Int,
        val totalCategoryCount: Int,
        val downloadedTitlesCount: Int,
        val totalDownloadedBytes: Long,
    )

    /** Tier state for the explicit-hentai filter, derived live. */
    @Immutable
    private data class TierInputs(
        val tier: MangaContentTier,
        val mangaWarnings: Map<Long, MangaContentWarning>,
        val animeWarnings: Map<Long, MangaContentWarning>,
        val mangaReady: Boolean,
        val animeReady: Boolean,
    )

    @Immutable
    private data class LibraryInputs(
        val searchQuery: String?,
        val typeFilter: LibraryTypeFilter,
        val libraryManga: List<tachiyomi.domain.library.manga.LibraryManga>,
        val libraryAnime: List<tachiyomi.domain.library.anime.LibraryAnime>,
        val categories: Pair<
            Pair<List<Category>, List<Category>>,
            Pair<List<Category>, List<Category>>,
            >,
    )

    data class State(
        val isLoading: Boolean = true,
        val hasError: Boolean = false,
        val pages: List<Page> = emptyList(),
        /** Every list, before search/filter hiding; the filter sheet lists these. */
        val allPages: List<Page> = emptyList(),
        val categories: List<UnifiedLibraryLogic.UnifiedCategory> = emptyList(),
        /** Titles the tier lets through; subtitles count these. */
        val totalCount: Int = 0,
        /** Every saved title, tier-hidden ones included. */
        val rawTotalCount: Int = 0,
        /** Explicit titles the content tier is hiding below ALL. */
        val hiddenAdultCount: Int = 0,
        /** The search matches something once the type chip is ignored. */
        val searchMatchesExist: Boolean = false,
        /** The type chip matches something once the search is ignored. */
        val typeMatchesExist: Boolean = false,
        /** Lists holding a search match (type chip ignored). */
        val pagesWithSearchMatches: Set<String> = emptySet(),
        /** Lists holding a type-chip match (search ignored). */
        val pagesWithTypeMatches: Set<String> = emptySet(),
        /** The search matches only inside lists the user hid. */
        val searchMatchesInHiddenLists: Boolean = false,
        /** The type chip matches only inside lists the user hid. */
        val typeMatchesInHiddenLists: Boolean = false,
        /** Extension managers initialized; counts settle only then. */
        val extensionsReady: Boolean = false,
        val searchQuery: String? = null,
        val typeFilter: LibraryTypeFilter = LibraryTypeFilter.ALL,
        val statusFilter: UnifiedLibraryLogic.StatusFilter = UnifiedLibraryLogic.StatusFilter.ALL,
        val downloadedTitlesCount: Int = 0,
        val totalDownloadedBytes: Long = 0L,
        val selection: Set<String> = emptySet(),
        val selectionActive: Boolean = false,
        val sortMode: MangaLibrarySort = MangaLibrarySort.default,
        val scores: Map<String, Int> = emptyMap(),
        val dialog: Dialog? = null,
        val hiddenCategories: List<HiddenCategory> = emptyList(),
        val visibleCategoryCount: Int = 0,
        val totalCategoryCount: Int = 0,
        val identifyingIds: Set<Long> = emptySet(),
        val failedTypeIds: Set<Long> = emptySet(),
        val softFailedTypeIds: Set<Long> = emptySet(),
        val removedSelection: RemovedSelection? = null,
        val actionError: Boolean = false,
    ) {
        val isLibraryEmpty: Boolean
            get() = rawTotalCount == 0

        /** Saved titles exist, but the tier hides every one. */
        val isAllHiddenByTier: Boolean
            get() = rawTotalCount > 0 && totalCount == 0 && hiddenAdultCount > 0

        val selectionMode: Boolean
            get() = selectionActive || selection.isNotEmpty()
    }
}

// Retry spacing grows 15s/30s/45s (90s cumulative), spanning
// the metadata service's 60s rate-limit cooldown.
private const val MAX_METADATA_RETRIES = 3
private const val METADATA_RETRY_DELAY_MS = 15_000L

// One final retry five quiet minutes after the chain
// exhausts, for screens that never emit again.
private const val FINAL_METADATA_RETRY_DELAY_MS = 5 * 60 * 1000L
