package eu.kanade.tachiyomi.ui.home

import androidx.compose.runtime.Immutable
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.domain.entries.anime.model.toDomainAnime
import eu.kanade.domain.entries.manga.model.toDomainManga
import eu.kanade.domain.source.anime.interactor.GetEnabledAnimeSources
import eu.kanade.domain.source.manga.interactor.GetEnabledMangaSources
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.animesource.AnimeCatalogueSource
import eu.kanade.tachiyomi.data.metadata.WorkMetadataService
import eu.kanade.tachiyomi.extension.anime.AnimeExtensionManager
import eu.kanade.tachiyomi.extension.manga.MangaExtensionManager
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.await
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.util.chapter.getNextUnread
import eu.kanade.tachiyomi.util.episode.getNextUnseen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import logcat.LogPriority
import mihon.domain.communitystore.CommunityStoreCatalog
import mihon.domain.communitystore.CommunityStoreMatcher
import mihon.domain.extension.anime.interactor.GetAnimeExtensionStores
import mihon.domain.extension.manga.interactor.GetMangaExtensionStores
import mihon.domain.extension.manga.model.MangaContentTier
import mihon.domain.extension.manga.model.MangaContentWarning
import okhttp3.Request
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.entries.anime.interactor.GetLibraryAnime
import tachiyomi.domain.entries.anime.interactor.NetworkToLocalAnime
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.entries.manga.interactor.GetLibraryManga
import tachiyomi.domain.entries.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.home.HomeSectionLogic
import tachiyomi.domain.library.unified.UnifiedLibraryLogic
import tachiyomi.domain.source.anime.service.AnimeSourceManager
import tachiyomi.domain.source.manga.service.MangaSourceManager
import tachiyomi.domain.work.AdultPolicy
import tachiyomi.domain.work.model.TrendingWork
import tachiyomi.domain.work.model.WorkType
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * Home (discover) state. Verse hosts nothing: trending rows are AniList
 * metadata, popular rows come from the user's own installed sources and
 * are labeled with the source name, and every tap either resumes the
 * user's library or searches the user's sources.
 */
class HomeScreenModel(
    private val workMetadataService: WorkMetadataService = Injekt.get(),
    private val sourcePreferences: SourcePreferences = Injekt.get(),
    private val getLibraryManga: GetLibraryManga = Injekt.get(),
    private val getLibraryAnime: GetLibraryAnime = Injekt.get(),
    private val getEnabledMangaSources: GetEnabledMangaSources = Injekt.get(),
    private val getEnabledAnimeSources: GetEnabledAnimeSources = Injekt.get(),
    private val mangaSourceManager: MangaSourceManager = Injekt.get(),
    private val animeSourceManager: AnimeSourceManager = Injekt.get(),
    private val mangaExtensionManager: MangaExtensionManager = Injekt.get(),
    private val animeExtensionManager: AnimeExtensionManager = Injekt.get(),
    private val networkToLocalManga: NetworkToLocalManga = Injekt.get(),
    private val networkToLocalAnime: NetworkToLocalAnime = Injekt.get(),
    private val getAnimeExtensionStores: GetAnimeExtensionStores = Injekt.get(),
    private val getMangaExtensionStores: GetMangaExtensionStores = Injekt.get(),
    private val getChaptersByMangaId: tachiyomi.domain.items.chapter.interactor.GetChaptersByMangaId =
        Injekt.get(),
    private val getEpisodesByAnimeId: tachiyomi.domain.items.episode.interactor.GetEpisodesByAnimeId =
        Injekt.get(),
    private val mangaDownloadManager: eu.kanade.tachiyomi.data.download.manga.MangaDownloadManager =
        Injekt.get(),
    private val animeDownloadManager: eu.kanade.tachiyomi.data.download.anime.AnimeDownloadManager =
        Injekt.get(),
    private val network: NetworkHelper = Injekt.get(),
    private val json: Json = Injekt.get(),
) : StateScreenModel<HomeScreenModel.State>(State()) {
    /**
     * True once the stores load and none is enabled; false once they
     * load and at least one is enabled; null while still unknown.
     * Home uses this to pick between the "add sources" empty state
     * and the load-error state. Starting unknown (null) keeps the
     * skeleton up instead of flashing the wrong state first.
     */
    val noStoresEnabled: StateFlow<Boolean?> =
        combine(
            getAnimeExtensionStores.subscribe(),
            getMangaExtensionStores.subscribe(),
        ) { animeStores, mangaStores ->
            CommunityStoreMatcher
                .enabledIds(
                    CommunityStoreCatalog.entries,
                    animeStores,
                    mangaStores,
                ).isEmpty()
        }.stateIn(screenModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * True once at least one enabled source can feed the Home
     * catalog (English or Arabic, the catalog languages); false
     * when the user has no such source installed/enabled; null
     * while unknown. Home uses this — not store enablement — to
     * choose between the "add sources" empty state and the
     * network error state: having a store enabled but no source
     * installed is not a connection failure.
     */
    val hasCatalogSources: StateFlow<Boolean?> =
        combine(
            getEnabledMangaSources.subscribe(),
            getEnabledAnimeSources.subscribe(),
        ) { mangaSources, animeSources ->
            fun isCatalogLanguage(lang: String): Boolean {
                val base =
                    lang
                        .trim()
                        .lowercase()
                        .substringBefore('-')
                        .substringBefore('_')
                return base == "en" || base == "ar"
            }
            mangaSources.any { isCatalogLanguage(it.lang) } ||
                animeSources.any { isCatalogLanguage(it.lang) }
        }.stateIn(screenModelScope, SharingStarted.WhileSubscribed(5_000), null)

    suspend fun getNextUnreadChapter(manga: tachiyomi.domain.entries.manga.model.Manga): tachiyomi.domain.items.chapter.model.Chapter? =
        getChaptersByMangaId
            .await(manga.id, applyScanlatorFilter = true)
            .getNextUnread(manga, mangaDownloadManager)

    suspend fun getNextUnseenEpisode(anime: tachiyomi.domain.entries.anime.model.Anime): tachiyomi.domain.items.episode.model.Episode? =
        getEpisodesByAnimeId
            .await(anime.id)
            .getNextUnseen(anime, animeDownloadManager)

    /**
     * True when the library entry [key] is still visible under
     * the visibility in force right now. Continue taps re-check
     * this after their next-item lookup resolves: an adult
     * verdict landing (or a tier drop) during the await hides
     * the entry, and the tap must not launch the reader/player
     * for a row that no longer shows.
     */
    fun isEntryVisibleNow(key: String): Boolean {
        val entry = rawLibraryEntries.firstOrNull { it.key == key } ?: return false
        return isEntryVisible(entry, currentEntryVisibility())
    }

    // Unfiltered provider rows, retained so a tier change can
    // re-filter without a network round trip. Volatile: the
    // library, tier, and refresh collectors run on parallel IO
    // threads and read/write these across threads.
    @Volatile
    private var rawTrending: List<tachiyomi.domain.work.model.TrendingWork> = emptyList()

    // Retained popular fallback rows with their per-entry
    // conf-3 adult verdicts, re-derived at every publish so a
    // tier change drops or restores adult entries without a
    // refetch.
    @Volatile
    private var rawPopularRows: List<PopularRow> = emptyList()

    // A pull-refresh (or Retry) that arrived while a load was
    // already running: queued instead of swallowed, so the
    // forced reload runs as soon as the in-flight load settles.
    @Volatile
    private var pendingForceRefresh: Boolean = false

    @Volatile
    private var rawBecauseRows: List<BecauseRow> = emptyList()

    @Volatile
    private var rawLibraryEntries: List<UnifiedLibraryLogic.Entry> = emptyList()

    @Volatile
    private var refreshJob: Job? = null

    @Volatile
    private var popularJob: Job? = null

    // Infinite-scroll cursors for the Home catalog grid: one per
    // (source, side, feed), written by the initial catalog fetch
    // and advanced by loadMoreCatalog. Guarded by catalogCursorLock;
    // catalogFetchGeneration stops a cancelled fetch's late cursor
    // writes from clobbering a fresher fetch's cursors.
    private val catalogCursorLock = Any()
    private val catalogCursors = mutableMapOf<CatalogCursorKey, CatalogCursor>()

    @Volatile
    private var catalogFetchGeneration: Int = 0

    // For You / catalog mix seed: drawn once per app process
    // (companion init, in-memory only, never persisted) so
    // leaving and re-entering the app reshuffles, and redrawn
    // on pull-refresh. Returning from a work detail within the
    // session reuses it, keeping the grid order stable.
    @Volatile
    private var catalogSeed: Long = processCatalogSeed

    @Volatile
    private var catalogLoadingMore: Boolean = false

    @Volatile
    private var recommendationsJob: Job? = null

    @Volatile
    private var recommendationsCache: List<HomeRecommendation> = emptyList()

    // Last extension visibility snapshot the re-filter ran
    // against, so extension-flow emissions that move no
    // warning stay no-ops.
    @Volatile
    private var lastExtensionVisibility: ExtensionVisibility? = null

    // Visibility generation (tier + manga warnings + anime NSFW
    // snapshot) the last completed popular fetch asked under.
    // Refilter-triggered popular fetches (adult-flag landings)
    // run only when the generation moved or no fetch has
    // completed: adult landings re-derive rows from the retained
    // raw rows, so restarting the fetch for them would pay three
    // source calls plus up to 45 metadata lookups per burst and
    // flicker the error state, for rows the publish already
    // corrected. Tier/extension changes pass restartPopular=true
    // and stay forced regardless.
    @Volatile
    private var lastCompletedPopularGeneration: PopularVisibilityGeneration? = null

    // Conf-3 metadata 18+ flags by entry key ("manga-<id>" /
    // "anime-<id>"); only exact matches land here, absent
    // means unknown. Guarded by [adultLock]: the library
    // collector, the resolve pass, and row derivations run
    // on parallel IO threads.
    private val adultLock = Any()
    private val resolvedAdult = mutableMapOf<String, Boolean>()

    // Settled resolution attempts, keyed by entry key to the
    // identity fingerprint the attempt resolved (see
    // [adultFingerprint]). A mark only suppresses re-resolution
    // while the entry's identity evidence is unchanged: a manual
    // match confirmed in-session, a source-side title edit, or a
    // stored AniList id landing changes the fingerprint, and the
    // next pass voids the mark and resolves the entry afresh — a
    // title that becomes known-adult mid-session must still
    // leave Continue and New below ALL instead of riding a stale
    // NoMatch. A landed adult verdict in [resolvedAdult] is NOT
    // voided with the mark: it is retained (fail closed) until
    // the fresh verdict settles, and cleared only by a settled
    // conf-3 non-adult verdict or a NoMatch, so a proven-adult
    // entry never republishes as unknown-visible while its
    // re-resolution is in flight or failing.
    private val attemptedAdultFingerprints = mutableMapOf<String, String>()

    // Entries a resolution pass is fetching right now, keyed to
    // the fingerprint being fetched, so parallel passes (library
    // emission + pull-refresh) never fetch the same entry twice.
    // A key leaves this map when its fetch settles; only
    // Success/NoMatch also lands it in
    // [attemptedAdultFingerprints], under the claimed
    // fingerprint, so an identity change mid-flight re-resolves
    // on the next pass instead of inheriting the old verdict.
    private val inFlightAdultFingerprints = mutableMapOf<String, String>()

    // Per-entry failure cooldown (epoch ms until which
    // passive passes skip the entry's current fingerprint),
    // keyed by entry key plus fingerprint (see
    // [adultCooldownKey]). A persistent 429 must not turn
    // every library emission into a fresh AniList request; a
    // changed fingerprint is a new identity and retries at
    // once. The entry-key half keeps the map side-safe: the
    // fingerprint alone does not name a side (its proof key
    // reads "manual:none" on both), so a manga and an anime
    // entry with the same AniList id, title, source id, and
    // URL share one fingerprint, and a fingerprint-only key
    // would let one side's Failure cool down, flag, or
    // settle-clear the other side's marker. The keys double
    // as the outstanding-failure markers behind
    // [adultResolutionFailing]: a key lands on Failure and
    // leaves only when a lookup settles or the identity
    // leaves the library, so expiry alone never erases the
    // record that resolution is failing — the timestamp
    // gates passive retries, the key's presence reports the
    // failure.
    private val adultFailureCooldownUntilMs = mutableMapOf<String, Long>()

    // generation. Identity is entry key plus identity
    // fingerprint per seed (see [becauseSeedIdentity]): a seed
    // re-identified in-session (manual match to a different
    // work, title edit, stored id landing) is a new seed set
    // that refetches and relabels instead of serving the old
    // work's picks under the old title. Only touched under
    // [becauseMutex], which guards just the claim/publish
    // bookkeeping: the network fetch runs outside the lock, so
    // a slow fetch never blocks a tier-change refilter from
    // claiming fresh seeds. A fetch that fails (a null
    // recommendations result: offline, cooldown, transport)
    // records its seed identity and a retry cooldown instead
    // of marking it loaded, so library emissions do not hammer
    // a failing endpoint while connectivity recovery and
    // pull-refresh retry at once. A forced retry arriving
    // during an in-flight fetch is recorded in
    // [becausePendingForceRetry] and requeues immediately when
    // that fetch publishes a failure, so one pull after
    // reconnecting recovers the rows.
    private var becauseSeedIdentityLoaded: List<String> = emptyList()
    private var becauseInFlightIdentity: List<String>? = null
    private var becauseFailedSeedIdentity: List<String>? = null
    private var becausePendingForceRetry: Boolean = false
    private var becauseRetryCooldownUntilMs: Long = 0L
    private var becauseGeneration: Int = 0
    private val becauseMutex = Mutex()

    private val popularPublishLock = Any()

    init {
        screenModelScope.launchIO {
            combine(
                getLibraryManga.subscribe(),
                getLibraryAnime.subscribe(),
            ) { libraryManga, libraryAnime ->
                val entries =
                    libraryManga.map {
                        UnifiedLibraryLogic.mangaEntry(it)
                    } +
                        libraryAnime.map { UnifiedLibraryLogic.animeEntry(it) }
                entries
            }.catch { e ->
                // A derivation failure (library mapping) must
                // not kill Home: keep the last good rows.
                logcat(LogPriority.ERROR, e) { "Home library collector failed" }
            }.collect { entries ->
                // Per-emission guard: .catch above covers only
                // upstream failures; a throw in this body must
                // keep the last good rows, not kill Home.
                try {
                    rawLibraryEntries = entries
                    // A library emission is also the manual-match
                    // signal: confirming a match on an entry page
                    // writes the stored AniList id, which emits
                    // here even when the id value is unchanged.
                    // Popular stamps keyed to the old proof must
                    // re-resolve on the same emission.
                    applyLibraryRows(retryPopular = true)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logcat(LogPriority.ERROR, e) { "Home library emission handling failed" }
                }
            }
        }

        // Lowering the content tier must hide adult discovery
        // immediately, not at the next manual refresh: re-filter
        // every retained row (trending, popular, library rows,
        // Because seeds) whenever the tier changes. Raising the
        // tier restores rows the same way, refetching popular
        // rows when trending is empty at the new tier.
        screenModelScope.launchIO {
            sourcePreferences
                .mangaContentTierChanges()
                .catch { e ->
                    logcat(LogPriority.ERROR, e) { "Home tier collector failed" }
                }.collect {
                    try {
                        refilterRowsForVisibilityChange()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logcat(LogPriority.ERROR, e) { "Home tier emission handling failed" }
                    }
                }
        }

        // An extension update can flip a source's content
        // warning and an uninstall removes its warning entirely;
        // both change which Home rows are visible without any
        // tier or library emission. Collect the installed-
        // extension flows (as Discover does) and re-run the same
        // re-filter on emission, so entries from a source that
        // just turned NSFW leave Continue, New, and the Because
        // seed titles at once instead of lingering until the
        // next refresh. Manager initialization is collected
        // too: until it completes a missing warning fails
        // closed, and the flip to ready re-derives rows under
        // the unknown-provenance rule Library applies.
        screenModelScope.launchIO {
            combine(
                mangaExtensionManager.installedExtensionsFlow,
                animeExtensionManager.installedExtensionsFlow,
                mangaExtensionManager.isInitialized,
                animeExtensionManager.isInitialized,
            ) { mangaExtensions, animeExtensions, mangaReady, animeReady ->
                // Per-source id guards: an id-throwing
                // source is skipped instead of killing the
                // visibility watch (a .catch would end it).
                // The skip alone would leak: absent from the
                // map after initialization reads as unknown
                // provenance (visible), so an id failure
                // holds readiness down and absent fails
                // closed while the broken source is
                // installed. The readiness flip also makes
                // the snapshot compare unequal, so the
                // re-filter runs when a source breaks or is
                // fixed.
                var mangaIdFailure = false
                val warnings =
                    mangaExtensions
                        .flatMap { extension ->
                            extension.sources.mapNotNull { source ->
                                val id = runCatching { source.id }.getOrNull()
                                if (id == null) {
                                    mangaIdFailure = true
                                }
                                id?.let { it to extension.contentWarning }
                            }
                        }.toMap()
                var animeIdFailure = false
                val animeWarnings =
                    animeExtensions
                        .flatMap { extension ->
                            extension.sources.mapNotNull { source ->
                                val id = runCatching { source.id }.getOrNull()
                                if (id == null) {
                                    animeIdFailure = true
                                }
                                id?.let { it to extension.contentWarning }
                            }
                        }.toMap()
                ExtensionVisibility(
                    warnings = warnings,
                    animeWarnings = animeWarnings,
                    mangaReady = mangaReady && !mangaIdFailure,
                    animeReady = animeReady && !animeIdFailure,
                )
            }.catch { e ->
                // Extension identity reads (source.id) feed
                // this derivation: a throwing extension must
                // not kill Home's visibility watch.
                logcat(LogPriority.ERROR, e) { "Home extension-visibility collector failed" }
            }.collect { visibility ->
                try {
                    // The flows also emit for changes that do not
                    // move any warning (installs of unrelated
                    // extensions, trust flips); only a changed
                    // visibility snapshot can change Home's rows.
                    if (visibility == lastExtensionVisibility) return@collect
                    refilterRowsForVisibilityChange()
                    // Claim the snapshot only after the refilter
                    // succeeds: a throw above must not dedupe
                    // away the retry on the next emission.
                    lastExtensionVisibility = visibility
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logcat(LogPriority.ERROR, e) { "Home visibility emission handling failed" }
                }
            }
        }

        refresh()
    }

    /**
     * Side-safe cooldown/marker key: entry key (which names
     * the side) plus the identity fingerprint the failure
     * belongs to. Entry keys never contain '#', so the entry
     * half parses back unambiguously (see
     * [nextAdultRetryDelayMs]).
     */
    private fun adultCooldownKey(
        entryKey: String,
        fingerprint: String,
    ): String = "$entryKey#$fingerprint"

    /*
     * Re-derives every Home row from the retained raw rows at
     * the visibility in force right now. Shared by the tier
     * collector, the extension collector, and adult-flag
     * resolution: each changes which entries are visible,
     * and each must clean Home without a network round trip
     * or a pull-refresh.
     *
     * Everything is derived inside the update from the state
     * being replaced plus a fresh [rawTrending] read. The
     * collectors run on parallel IO threads, so a snapshot
     * computed before the update could land after a concurrent
     * refresh publish and overwrite it — including sticking
     * [State.loadFailed] on after a successful load. Deriving
     * at write time makes the last writer correct either way.
     */

    /**
     * [restartPopular] is true only for tier/extension changes,
     * which change which sources the popular fallback may ask.
     * Adult-flag landings pass false: they arrive in bursts (one
     * per resolved entry), and cancelling/restarting the popular
     * fetch on each would starve it while trending is empty.
     * An in-flight fetch still publishes tier-current rows (it
     * re-filters at write time), so letting it finish is safe.
     */
    private fun refilterRowsForVisibilityChange(restartPopular: Boolean = true) {
        mutableState.update { state ->
            val visibility = currentEntryVisibility()
            val tier = visibility.tier
            val warnings = visibility.warnings
            val animeWarnings = visibility.animeWarnings
            val trending = emptyList<tachiyomi.domain.work.model.TrendingWork>()
            val popular =
                rawPopularRows.mapNotNull { row ->
                    visiblePopularRow(row, tier, warnings, animeWarnings)
                }
            val fetchPopular = state.hasLoadedOnce && refreshJob?.isActive != true
            val generation = PopularVisibilityGeneration(tier, warnings, animeWarnings)
            val willFetchPopular =
                fetchPopular &&
                    (
                        restartPopular ||
                            lastCompletedPopularGeneration == null ||
                            lastCompletedPopularGeneration != generation
                    )
            val popularPending = willFetchPopular || popularJob?.isActive == true
            state.copy(
                trending = trending,
                featured = emptyList(),
                popularRows = popular,
                loadFailed =
                    state.hasLoadedOnce &&
                        popular.isEmpty() &&
                        !popularPending &&
                        refreshJob?.isActive != true,
                becauseRows = pruneBecauseRows(rawBecauseRows, visibility),
                // Tier change re-derives picks from the full
                // cached server list (explicit marks only).
                recommendations = recommendationsCache.visibleAtTier(tier),
            )
        }
        applyLibraryRows()
        val current = state.value
        if (current.hasLoadedOnce && refreshJob?.isActive != true) {
            fetchPopularRows(forceRestart = restartPopular)
        }
    }

    /** Source-id to extension content warning, mirroring Discover. */
    private fun mangaWarnings(): Map<Long, MangaContentWarning> = mangaWarningsWithFailure().first

    /** Source-id to extension content warning, mirroring Discover. */
    private fun animeWarnings(): Map<Long, MangaContentWarning> = animeWarningsWithFailure().first

    /**
     * Warnings plus whether any installed source's id read
     * threw while building them. An id-throwing source drops
     * out of the map; callers that resolve a missing warning
     * through readiness must hold readiness down on failure,
     * or the broken source's entries read as unknown
     * provenance (visible) below ALL.
     */
    private fun mangaWarningsWithFailure(): Pair<Map<Long, MangaContentWarning>, Boolean> {
        var anyIdFailure = false
        val warnings =
            mangaExtensionManager.installedExtensionsFlow.value
                .flatMap { extension ->
                    extension.sources.mapNotNull { source ->
                        val id = runCatching { source.id }.getOrNull()
                        if (id == null) {
                            anyIdFailure = true
                        }
                        id?.let { it to extension.contentWarning }
                    }
                }.toMap()
        return warnings to anyIdFailure
    }

    /** Anime twin of [mangaWarningsWithFailure]. */
    private fun animeWarningsWithFailure(): Pair<Map<Long, MangaContentWarning>, Boolean> {
        var anyIdFailure = false
        val warnings =
            animeExtensionManager.installedExtensionsFlow.value
                .flatMap { extension ->
                    extension.sources.mapNotNull { source ->
                        val id = runCatching { source.id }.getOrNull()
                        if (id == null) {
                            anyIdFailure = true
                        }
                        id?.let { it to extension.contentWarning }
                    }
                }.toMap()
        return warnings to anyIdFailure
    }

    /**
     * Source visibility on Home. Owner policy: an
     * NSFW-declared or unknown-warning source is allowed at
     * every tier — only literal hentai/pornographic items
     * hide below ALL, per item. The parameters stay so the
     * publish paths keep one derivation shape.
     */
    private fun isMangaSourceVisible(
        sourceId: Long,
        tier: MangaContentTier,
        warnings: Map<Long, MangaContentWarning>,
    ): Boolean = true

    /** Anime twin of [isMangaSourceVisible]: always visible. */
    private fun isAnimeSourceVisible(
        sourceId: Long,
        tier: MangaContentTier,
        warnings: Map<Long, MangaContentWarning>,
    ): Boolean = true

    /**
     * Explicit-hentai verdict for one entry from its own
     * genres plus already-resolved metadata (conf-3 only,
     * per [AdultPolicy]). Mature/ecchi/18+/adult-tag and
     * unknown all read non-explicit.
     */
    private fun explicitVerdict(
        entryGenres: Collection<String>?,
        metadata: tachiyomi.domain.work.model.WorkMetadata,
        sourceId: Long,
        isAnime: Boolean,
    ): Boolean {
        val warning = if (isAnime) animeWarnings()[sourceId] else mangaWarnings()[sourceId]
        return AdultPolicy.isExplicitHentai(
            entryGenres = entryGenres,
            metadataGenres = metadata.genres,
            metadataIsAdult = metadata.isAdult,
            metadataConfidence = metadata.matchConfidence,
            sourceIsNsfw = warning == MangaContentWarning.NSFW,
        )
    }

    /**
     * Visibility inputs read fresh at write time: tier,
     * installed-extension warnings and readiness, and the
     * conf-3 adult flags resolved so far. Every publish path
     * derives its rows from one snapshot, so the last writer
     * is correct whichever collector ran.
     */
    private fun currentEntryVisibility(): EntryVisibility {
        val (warnings, mangaIdFailure) = mangaWarningsWithFailure()
        val (animeWarnings, animeIdFailure) = animeWarningsWithFailure()
        return EntryVisibility(
            tier = sourcePreferences.mangaContentTier(),
            warnings = warnings,
            animeWarnings = animeWarnings,
            // Readiness holds down while an installed
            // source's id read fails, so its entries fail
            // closed instead of reading as uninstalled.
            mangaReady = mangaExtensionManager.isInitialized.value && !mangaIdFailure,
            animeReady = animeExtensionManager.isInitialized.value && !animeIdFailure,
            adult = synchronized(adultLock) { resolvedAdult.toMap() },
        )
    }

    /**
     * Visibility for one library entry (Continue/New/Because
     * seeds). Owner policy: below ALL only literal
     * hentai/pornographic entries hide — an explicit genre
     * tag on the entry itself, or a settled conf-3 explicit
     * verdict in [EntryVisibility.adult]. Mature, ecchi,
     * violence, 18+, an "adult" tag, an NSFW-declared source
     * and unknown verdicts are all visible at every tier.
     */
    private fun isEntryVisible(
        entry: UnifiedLibraryLogic.Entry,
        visibility: EntryVisibility,
    ): Boolean {
        if (visibility.tier == MangaContentTier.ALL) return true
        if (visibility.adult[entry.key] == true) return false
        val genres = entry.anime?.anime?.genre ?: entry.manga?.manga?.genre
        return !AdultPolicy.hasExplicitTag(genres)
    }

    /**
     * Derives the visible form of one retained popular row at
     * [tier]: null when the row's source is not visible, else
     * the row with conf-3 adult entries dropped below ALL
     * (null when nothing remains). Entry-level verdicts ride
     * on the retained raw row ([PopularRow.adultKeys]), so a
     * tier change re-derives both ways without a refetch.
     */
    private fun visiblePopularRow(
        row: PopularRow,
        tier: MangaContentTier,
        warnings: Map<Long, MangaContentWarning>,
        animeWarnings: Map<Long, MangaContentWarning>,
    ): PopularRow? {
        val sourceVisible =
            if (row.isAnime) {
                isAnimeSourceVisible(row.sourceId, tier, animeWarnings)
            } else {
                isMangaSourceVisible(row.sourceId, tier, warnings)
            }
        if (!sourceVisible) return null
        if (tier == MangaContentTier.ALL) return row
        // Explicit only: a settled explicit verdict key, or an
        // explicit genre tag on the entry itself (which hides
        // even while metadata resolution is unsettled).
        val mangaEntries =
            row.mangaEntries.filter {
                "manga-${it.id}" !in row.adultKeys && !AdultPolicy.hasExplicitTag(it.genre)
            }
        val animeEntries =
            row.animeEntries.filter {
                "anime-${it.id}" !in row.adultKeys && !AdultPolicy.hasExplicitTag(it.genre)
            }
        if (mangaEntries.isEmpty() && animeEntries.isEmpty()) return null
        return row.copy(mangaEntries = mangaEntries, animeEntries = animeEntries)
    }

    private fun visibleEntries(
        entries: List<UnifiedLibraryLogic.Entry>,
        visibility: EntryVisibility,
    ): List<UnifiedLibraryLogic.Entry> = entries.filter { isEntryVisible(it, visibility) }

    /**
     * Library entries the content tier currently hides,
     * counted over the whole library: the count behind
     * Home's hidden-titles note. The note reuses Library's
     * tier-hidden strings ("N titles are hidden by your
     * content setting"), whose scope is every saved title
     * and whose rule is the full tier rule — a conf-3 adult
     * verdict OR a source warning not enabled at the tier
     * (NSFW-warning source below ALL on either side; MIXED
     * stays visible) — so the count matches that scope and wording
     * exactly: each distinct entry [isEntryVisible] hides.
     * Counting verdict-hidden entries only understated the
     * number beside Library's count for the same library,
     * and a library hidden entirely by source warnings
     * counted zero, leaving an empty Home to blame the
     * network or missing stores for rows the tier rule hid.
     * Counting only the entries that would otherwise sit in
     * Continue or New would understate it too — a hidden
     * title with no progress and no recent chapter is still
     * a hidden title. Zero at ALL, where nothing hides.
     * The UI shows the count whenever it is positive, on
     * the content branch and an empty Home alike — the
     * same always-show rule as Library's notice — so a
     * warning-arm change (extension flip, uninstall,
     * source update) never shrinks Continue silently.
     */
    private fun hiddenByTierCount(
        entries: List<UnifiedLibraryLogic.Entry>,
        visibility: EntryVisibility,
    ): Int {
        if (visibility.tier == MangaContentTier.ALL) return 0
        return entries.distinctBy { it.key }.count { entry ->
            isCountedHiddenByTier(entry, visibility)
        }
    }

    /**
     * Whether one tier-hidden entry counts toward
     * [hiddenByTierCount]. The verdict arm always counts: a
     * landed conf-3 adult verdict hides below ALL whatever
     * the source, and verdicts do not depend on extension
     * state. The source-warning arm counts only once that
     * side's extension manager has initialized: before
     * initialization [isEntryVisible] fails closed on a
     * missing warning, so every entry from a not-yet-loaded
     * source would spike the count, and Home would print a
     * wrong number for the seconds until extensions load —
     * the same pre-init spike Library suppresses behind its
     * skeleton. The extension collector republishes the
     * count the moment readiness flips, so the gate costs
     * only that brief window. Visibility itself stays
     * fail-closed throughout; only the printed number
     * waits for trustworthy warnings.
     */
    private fun isCountedHiddenByTier(
        entry: UnifiedLibraryLogic.Entry,
        visibility: EntryVisibility,
    ): Boolean {
        // Explicit evidence (entry tag or settled verdict)
        // does not depend on extension readiness.
        return !isEntryVisible(entry, visibility)
    }

    /**
     * True while some library entry's adult resolution is
     * unsettled in a way that leaves a verdict suppressing
     * rows without a settled answer behind it. Two shapes:
     * an outstanding Failure (its current identity
     * fingerprint is unresolved and carries a recorded
     * failure whose retry is pending or in flight), and a
     * drift re-resolution holding a retained adult verdict
     * (identity evidence moved, the fresh lookup has not
     * settled, and the retained verdict is hiding the entry
     * below ALL meanwhile). [adultFailureCooldownUntilMs]
     * keys are exactly the failure markers — a key lands on
     * Failure and leaves only when a lookup settles (or the
     * identity leaves the library), so the flag survives the
     * cooldown expiring and the retry lookup running, and
     * clears the moment the last failing entry settles. The
     * retained-verdict arm covers the window the marker
     * cannot: drift voids the settled mark before any fresh
     * Failure exists, and without it the flag would read
     * settled while a retained verdict hides entries behind
     * an in-flight re-resolution. A first attempt still in
     * flight with no verdict retained is not a failure, and
     * a settled sub-conf-3 attempt is settled: neither
     * raises the flag. Runs on IO: fingerprints read the
     * proof key.
     */
    private fun adultResolutionFailing(entries: List<UnifiedLibraryLogic.Entry>): Boolean {
        // A retained verdict hides only below ALL; at ALL the
        // drift arm must not raise the flag for entries the
        // tier shows anyway.
        val verdictHides = sourcePreferences.mangaContentTier() != MangaContentTier.ALL
        return entries.distinctBy { it.key }.any { entry ->
            val fingerprint = adultFingerprint(entry)
            synchronized(adultLock) {
                val unsettled = attemptedAdultFingerprints[entry.key] != fingerprint
                val failureOutstanding =
                    adultFailureCooldownUntilMs.containsKey(
                        adultCooldownKey(entry.key, fingerprint),
                    )
                val retainedVerdictHiding = verdictHides && resolvedAdult[entry.key] == true
                unsettled && (failureOutstanding || retainedVerdictHiding)
            }
        }
    }

    /**
     * Milliseconds until the earliest outstanding failure
     * cooldown expires, or null when no entry carries a
     * failure marker whose retry is not already running
     * (resolution may still be failing on a drift
     * re-resolution, whose pass is already running). Home's
     * expiry tick waits this long — bounded by the caller —
     * then runs [retryExpiredAdultResolution], so an
     * AniList recovery heals without user action. A null
     * makes the tick poll instead of claiming. Reads only
     * the marker keys, settled marks, and in-flight keys
     * (entry keys parse back out of the composite keys),
     * never a fingerprint: the tick runs on the composition
     * thread, where the proof-key store must not load.
     *
     * Known residual: a marker left by an identity that has
     * since drifted (proof-key change with no library
     * emission) still reports its old cooldown here, so the
     * tick can wait out that cooldown — bounded by the
     * caller's 60s ceiling — instead of polling at 5s and
     * healing the drift sooner. Detecting the staleness
     * needs the entry's current fingerprint, which this
     * thread must not compute, and the settled marks cannot
     * distinguish it (an identity can drift back to the
     * marked fingerprint). The next claim prunes the stale
     * marker and resolves the current identity at once, and
     * a retained verdict keeps visibility fail-closed
     * meanwhile, so the cost is a bounded delay to a
     * background heal, never a wrong row.
     */
    fun nextAdultRetryDelayMs(): Long? {
        val nowMs = System.currentTimeMillis()
        val currentKeys = rawLibraryEntries.mapTo(mutableSetOf()) { it.key }
        return synchronized(adultLock) {
            adultFailureCooldownUntilMs.entries
                .mapNotNull { (key, untilMs) ->
                    val separator = key.indexOf('#')
                    if (separator < 0) return@mapNotNull null
                    val entryKey = key.substring(0, separator)
                    val fingerprint = key.substring(separator + 1)
                    // A marker whose entry's retry pass is already
                    // running must not report an expired 0: the
                    // claim would filter the in-flight entry out
                    // and no-op, and the tick would spin at its
                    // floor recomputing fingerprints each round.
                    // Excluding it leaves null when every
                    // outstanding marker is in flight, and the
                    // tick polls until a landing republishes.
                    if (entryKey in inFlightAdultFingerprints) {
                        return@mapNotNull null
                    }
                    if (entryKey in currentKeys &&
                        attemptedAdultFingerprints[entryKey] != fingerprint
                    ) {
                        (untilMs - nowMs).coerceAtLeast(0L)
                    } else {
                        null
                    }
                }.minOrNull()
        }
    }

    /**
     * Passive retry for the expiry tick: claims exactly the
     * entries whose failure cooldown has expired (live
     * cooldowns still wait), unlike [retryAdultResolution],
     * which force-retries everything on connectivity
     * recovery and pull-refresh.
     */
    fun retryExpiredAdultResolution() {
        resolveAdultInBackground(rawLibraryEntries)
    }

    /**
     * Republishes [State.adultResolutionFailing] after a
     * resolution landing changed the failure bookkeeping. A
     * Failure landing changes no visibility, so it triggers
     * no row re-derivation — without this publish the flag
     * would keep whatever value the last library emission
     * derived, and the online-but-AniList-down window would
     * stay silent. Settlements publish too: a settle that
     * moves no visibility (a conf-3 non-adult verdict on an
     * entry that was never hidden) still clears the last
     * outstanding failure. Derived inside the update from
     * the entries in force at write time, so parallel passes
     * landing out of order still leave the last writer
     * correct; an unchanged value publishes an equal state,
     * which the flow conflates away.
     */
    private fun publishAdultResolutionFailing() {
        mutableState.update {
            it.copy(adultResolutionFailing = adultResolutionFailing(rawLibraryEntries))
        }
    }

    /**
     * Drops Because rows whose seed is not visible under
     * [visibility], rows whose seed identity drifted since the
     * fetch (a title edit or a manual match to a different
     * work: the row's label and picks describe the old
     * identity and must not ride under the new one), and adult
     * works below ALL. A seed title is content: "Because you
     * read <title>" must never name an entry the current tier
     * hides — including a conf-3 adult title from a SAFE
     * source — so every publish path prunes seeds against the
     * visibility in force at write time, not fetch time.
     */
    private fun pruneBecauseRows(
        rows: List<BecauseRow>,
        visibility: EntryVisibility,
    ): List<BecauseRow> {
        val showExplicit = visibility.tier == MangaContentTier.ALL
        // Seeds are keyed by entry identity, not title: an adult
        // entry hidden below ALL whose title duplicates a visible
        // safe entry must not keep its seeded row alive through
        // the shared title string. The fingerprint half drops a
        // row whose seed was re-identified (title edit, manual
        // match) until the refetch relabels it.
        val visibleSeedFingerprints =
            visibleEntries(rawLibraryEntries, visibility)
                .associate { it.key to adultFingerprint(it) }
        return rows
            .filter { row -> visibleSeedFingerprints[row.seedKey] == row.seedFingerprint }
            .mapNotNull { row ->
                val works =
                    row.works.filter { work ->
                        showExplicit || !AdultPolicy.hasExplicitTag(work.genres)
                    }
                if (works.isEmpty()) null else row.copy(works = works)
            }
    }

    /**
     * Home's library rows (Continue, New, Because seeds) show
     * only entries the known-adult rule lets through at the
     * current tier — the same rule the Library tab applies,
     * so a conf-3 adult title from a SAFE source hides here
     * exactly as it hides there. Adult flags resolve in the
     * background; until an entry's exact metadata lands it
     * counts as unknown and stays visible, the same
     * documented exception Library applies.
     */
    private fun applyLibraryRows(retryPopular: Boolean = false) {
        // Seed retained adult verdicts persisted by an earlier
        // session before anything publishes: process death plus
        // an expired metadata cache plus an offline open must
        // not resurrect a proven-adult entry into Continue/New
        // while its fresh lookup cannot settle. Runs on the IO
        // collectors that call this; the persisted store may
        // load its file once.
        seedPersistedAdultVerdicts(rawLibraryEntries)
        // Re-filter inside the update against the entries and
        // visibility read at write time: collectors run on
        // parallel IO threads, so a stale write landing after a
        // fresher one must still publish current rows.
        mutableState.update { state ->
            val entries = rawLibraryEntries
            val visibility = currentEntryVisibility()
            val visible = visibleEntries(entries, visibility)
            val now = System.currentTimeMillis()
            state.copy(
                continueEntries = UnifiedLibraryLogic.continueEntries(visible),
                newChapters = HomeSectionLogic.newChapters(visible, now),
                // The tier rule can suppress Continue/New
                // entries — by adult verdict (seeded from the
                // persisted store included) while fresh
                // resolution cannot settle, offline or online
                // with AniList failing, or by source warning
                // alone; the count and the failing flag let
                // Home name the hidden titles instead of
                // shrinking silently. Both derive from this
                // same entries snapshot, so the always-shown
                // note's number never describes a different
                // publish than the rows beside it.
                hiddenByTierCount = hiddenByTierCount(entries, visibility),
                adultResolutionFailing = adultResolutionFailing(entries),
                // Prune Because rows in this same publish: a
                // seed whose identity drifted (manual match,
                // title edit) or that left the library loses
                // its row now, not only when the refetch
                // publishes, so the stale label never rides
                // beside the corrected Continue/New rows.
                becauseRows = pruneBecauseRows(rawBecauseRows, visibility),
            )
        }
        resolveAdultInBackground(rawLibraryEntries)
        loadBecauseRows()
        if (retryPopular) {
            retryPopularAdultResolution(allowFetchWhenEmpty = false)
        }
    }

    /**
     * Seeds [resolvedAdult] from persisted conf-3 adult
     * verdicts (see [WorkMetadataService.persistedAdultVerdict])
     * for entries with no settled verdict for their current
     * identity fingerprint. A seeded verdict is retained
     * exactly like an in-session landed one: it clears only
     * when a fresh lookup settles conf-3 non-adult or NoMatch,
     * so an offline cold start keeps proven-adult entries
     * hidden instead of republishing them as unknown-visible.
     * Entries whose current fingerprint already settled (the
     * attempt mark matches) are never re-seeded over their
     * settled truth.
     */
    private fun seedPersistedAdultVerdicts(entries: List<UnifiedLibraryLogic.Entry>) {
        val distinct = entries.distinctBy { it.key }
        if (distinct.isEmpty()) return
        // Fingerprints first, outside the lock: the proof key
        // may load the manual-match store once, and the lock
        // must not be held across it.
        val fingerprints = distinct.associate { it.key to adultFingerprint(it) }
        val candidates =
            synchronized(adultLock) {
                distinct.filter { entry ->
                    resolvedAdult[entry.key] != true &&
                        attemptedAdultFingerprints[entry.key] != fingerprints[entry.key]
                }
            }
        if (candidates.isEmpty()) return
        val seededKeys =
            candidates
                .filter { entry ->
                    // The verdict is scoped to the identity fingerprint
                    // in force now: a settled-adult record under this
                    // fingerprint seeds the hide, and an incomplete
                    // store hides an identity unsettled under it. The
                    // candidates above already exclude fingerprints
                    // settled this session.
                    val fingerprint = fingerprints[entry.key] ?: return@filter false
                    try {
                        if (entry.isAnime) {
                            val anime = entry.anime!!.anime
                            workMetadataService.persistedAdultVerdict(
                                true,
                                anime.source,
                                anime.url,
                                fingerprint,
                            )
                        } else {
                            val manga = entry.manga!!.manga
                            workMetadataService.persistedAdultVerdict(
                                false,
                                manga.source,
                                manga.url,
                                fingerprint,
                            )
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // A store failure seeds nothing; fresh
                        // resolution still converges the entry.
                        false
                    }
                }.map { it.key }
        if (seededKeys.isEmpty()) return
        // Identity may have drifted while the store was read;
        // seed only entries still unsettled for the identity in
        // force now (fingerprints computed outside the lock).
        val currentFingerprints =
            rawLibraryEntries
                .filter { it.key in seededKeys }
                .associate { it.key to adultFingerprint(it) }
        synchronized(adultLock) {
            currentFingerprints.forEach { (key, fingerprint) ->
                if (attemptedAdultFingerprints[key] != fingerprint) {
                    resolvedAdult[key] = true
                }
            }
        }
    }

    /**
     * Persists a settled adult verdict (conf-3 Success or
     * NoMatch only, after the caller's fingerprint drift
     * check passed) so the next cold start seeds it before
     * first publish. Best-effort: a store failure loses only
     * the cross-session seed, never the in-session verdict.
     */
    private fun recordSettledVerdict(
        isAnime: Boolean,
        sourceId: Long,
        url: String,
        fingerprint: String,
        isAdult: Boolean?,
    ) {
        try {
            workMetadataService.recordSettledAdultVerdict(
                isAnime,
                sourceId,
                url,
                fingerprint,
                isAdult,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Persistence is a seed for the next session; the
            // settled in-session verdict stands without it.
        }
    }

    /**
     * Identity fingerprint for adult resolution: every input the
     * exact-match proof reads (stored AniList id, title, entry
     * source id, entry URL, and the manual-match proof key), as
     * full strings. A 32-bit hashCode fingerprint is forgeable
     * by construction (the classic "Aa"/"BB" block collision),
     * so a crafted title could keep a settled attempt alive
     * across an identity change; full strings cannot collide
     * that way. Length prefixes keep the field boundaries
     * unambiguous even when a title or URL contains the
     * separator. Any change to these inputs is new identity
     * evidence, so a settled attempt under the old fingerprint
     * must not suppress resolution under the new one.
     *
     * The proof key is load-bearing: confirming a manual match
     * to the AniList id already stored on the entry changes
     * none of id/title/source/url, yet it turns a guarded
     * non-proof into a user-confirmed conf-3 identity. Without
     * the proof key in the fingerprint, a newly proven-adult
     * entry would keep its settled NoMatch mark and stay in
     * Continue, New, and the Because seeds below ALL until
     * process death. Because seed identity derives from this
     * fingerprint, it inherits the proof change the same way.
     *
     * Callers run on IO: the proof key may load the manual-
     * match store file once, so no composition or main-thread
     * path may compute a fingerprint (resolution claims its
     * fingerprints inside its IO launch for exactly this).
     */
    private fun adultFingerprint(entry: UnifiedLibraryLogic.Entry): String =
        if (entry.isAnime) {
            val anime = entry.anime!!.anime
            identityFingerprint(
                anilistId = anime.anilistId,
                title = anime.title,
                isAnime = true,
                sourceId = anime.source,
                url = anime.url,
            )
        } else {
            val manga = entry.manga!!.manga
            identityFingerprint(
                anilistId = manga.anilistId,
                title = manga.title,
                isAnime = false,
                sourceId = manga.source,
                url = manga.url,
            )
        }

    /** Full-string identity fingerprint shared by library and popular entries. */
    private fun identityFingerprint(
        anilistId: Long?,
        title: String,
        isAnime: Boolean,
        sourceId: Long,
        url: String,
    ): String {
        val proofKey =
            workMetadataService.manualMatchProofKey(
                title,
                isAnime,
                anilistId,
                sourceId,
                url,
            )
        return "${anilistId ?: 0}|${title.length}:$title|$sourceId|${url.length}:$url|" +
            "${proofKey.length}:$proofKey"
    }

    /**
     * Retries conf-3 adult resolution for entries whose last
     * attempt failed (offline cold start, rate limit) and any
     * Because fetch that failed with them. Called when
     * connectivity returns; pull-refresh retries through the
     * same forced path, library emissions through the
     * cooldown-respecting one.
     */
    fun retryAdultResolution() {
        resolveAdultInBackground(rawLibraryEntries, forceRetry = true)
        loadBecauseRows(forceRetry = true)
        retryPopularAdultResolution(allowFetchWhenEmpty = true)
    }

    /**
     * Resolves conf-3 18+ flags for library entries in the
     * background: exact metadata only, entry source id + URL
     * passed for the rank-2 identity proof, one entry at a
     * time. An entry is marked attempted only when the lookup
     * settles — Success or NoMatch — and the mark carries the
     * identity fingerprint it resolved, so changed identity
     * evidence (a manual match confirmed in-session, a title
     * edited to an exact match, a stored AniList id written)
     * voids it and resolves afresh. Voiding the mark never
     * voids a landed adult verdict: [resolvedAdult] retains it
     * (fail closed) until the fresh verdict settles, clearing
     * only on a settled conf-3 non-adult verdict or a NoMatch,
     * so a proven-adult entry stays hidden through its whole
     * re-resolution window — online, and offline when the
     * fresh lookup keeps failing. A Failure (offline, rate
     * limit) leaves the fingerprint unmarked under a short
     * cooldown: passive library emissions wait it out instead
     * of hammering a failing endpoint, while connectivity
     * recovery and pull-refresh ([forceRetry]) retry at once,
     * so an offline cold start never keeps conf-3 adult titles
     * from SAFE sources on Home below ALL until process death.
     * Unknown stays visible below ALL until a flag lands; the
     * moment one marks an entry adult, every Home row
     * re-derives, so a title rendered before its resolution
     * completed still leaves Continue, New, and the Because
     * seeds without waiting for the rest of the pass.
     *
     * Entries that will actually render in Continue/New resolve
     * first, then the Because seeds, shrinking the window where
     * a visible adult title is still unresolved; the rest
     * follow in library order.
     */
    private fun resolveAdultInBackground(
        entries: List<UnifiedLibraryLogic.Entry>,
        forceRetry: Boolean = false,
    ) {
        // The whole claim runs on IO: fingerprints read the
        // manual-match proof key, which may load its store
        // file once, and callers include main-thread retry
        // triggers (connectivity, pull-refresh).
        screenModelScope.launchIO {
            val distinct = entries.distinctBy { it.key }
            val nowMs = System.currentTimeMillis()
            var voidedSettledMark = false
            val pending =
                synchronized(adultLock) {
                    // Reconcile settled marks against the identity
                    // evidence in force now. A changed fingerprint
                    // (manual match confirmed, title edited, stored
                    // AniList id written or cleared) voids the old
                    // attempt mark so the entry resolves afresh below —
                    // but a landed adult verdict is retained until the
                    // fresh verdict settles (fail closed): voiding it
                    // here would republish a proven-adult entry as
                    // unknown-visible in Continue, New, and the Because
                    // seeds for the whole re-resolution window, and
                    // indefinitely when re-resolution keeps failing. The
                    // verdict clears only when the fresh lookup settles
                    // as conf-3 non-adult or NoMatch. Retention changes
                    // no visibility, so no re-derivation is needed here.
                    for (entry in distinct) {
                        val fingerprint = adultFingerprint(entry)
                        val attempted = attemptedAdultFingerprints[entry.key]
                        if (attempted != null && attempted != fingerprint) {
                            attemptedAdultFingerprints.remove(entry.key)
                            voidedSettledMark = true
                        }
                    }
                    // Prune bookkeeping for entries that left the
                    // library, so removed titles cannot accumulate
                    // verdicts, marks, or cooldowns for the session.
                    val currentKeys = distinct.map { it.key }.toSet()
                    resolvedAdult.keys.retainAll(currentKeys)
                    attemptedAdultFingerprints.keys.retainAll(currentKeys)
                    val currentCooldownKeys =
                        distinct
                            .map { adultCooldownKey(it.key, adultFingerprint(it)) }
                            .toSet()
                    // Prune only identities that left the library.
                    // Expired cooldowns stay: their keys are the
                    // outstanding-failure markers, and the claim
                    // filter below already retries an expired
                    // timestamp. Erasing them at expiry would
                    // report "not failing" while the retry is
                    // still pending or in flight.
                    adultFailureCooldownUntilMs.keys.retainAll(currentCooldownKeys)
                    distinct
                        .filter { entry ->
                            val fingerprint = adultFingerprint(entry)
                            entry.key !in attemptedAdultFingerprints &&
                                entry.key !in inFlightAdultFingerprints &&
                                (
                                    forceRetry ||
                                        (
                                            adultFailureCooldownUntilMs[
                                                adultCooldownKey(entry.key, fingerprint),
                                            ] ?: 0L
                                        ) <= nowMs
                                )
                        }.also { fresh ->
                            fresh.forEach { inFlightAdultFingerprints[it.key] = adultFingerprint(it) }
                        }
                }
            if (pending.isEmpty()) {
                // A proof-only drift (manual-match proof key
                // moved with no library emission) can void a
                // settled mark here while claiming nothing —
                // the drifted entry's re-resolution is already
                // in flight, or its fresh cooldown still runs.
                // Publish the failing flag anyway: without it
                // the flag keeps its stale settled value until
                // the next emission or landing, and Home's
                // retry tick never starts behind the retained
                // verdict. Visibility is unaffected (the
                // retained verdict hides either way); only the
                // tick's start heals now.
                if (voidedSettledMark) publishAdultResolutionFailing()
                return@launchIO
            }
            // The claim may have voided settled marks for
            // drifted identities whose retained verdicts are
            // hiding entries behind the re-resolution about to
            // run. Publish the failing flag now, not only at
            // the first landing, so Home's retry tick covers
            // the whole drift window.
            publishAdultResolutionFailing()
            val visible = visibleEntries(distinct, currentEntryVisibility())
            // Continue and New render first, then the Because seeds:
            // a seed's adult verdict gates its whole "Because you
            // read X" row, so seeds resolve ahead of the long tail.
            val priorityKeys =
                (
                    UnifiedLibraryLogic.continueEntries(visible) +
                        HomeSectionLogic.newChapters(visible, System.currentTimeMillis()) +
                        HomeSectionLogic.becauseSeeds(visible)
                ).map { it.key }
                    .distinct()
            val priorityIndex = priorityKeys.withIndex().associate { (index, key) -> key to index }
            val ordered = pending.sortedBy { priorityIndex[it.key] ?: Int.MAX_VALUE }
            screenModelScope.launchIO {
                var identityDrifted = false
                try {
                    ordered.forEach { entry ->
                        val claimedFingerprint =
                            synchronized(adultLock) {
                                inFlightAdultFingerprints[entry.key]
                            } ?: adultFingerprint(entry)
                        try {
                            val result =
                                try {
                                    if (entry.isAnime) {
                                        val anime = entry.anime!!.anime
                                        workMetadataService.getMetadataResult(
                                            title = anime.title,
                                            isAnime = true,
                                            anilistId = anime.anilistId,
                                            entrySourceId = anime.source,
                                            entryUrl = anime.url,
                                        )
                                    } else {
                                        val manga = entry.manga!!.manga
                                        workMetadataService.getMetadataResult(
                                            title = manga.title,
                                            isAnime = false,
                                            anilistId = manga.anilistId,
                                            entrySourceId = manga.source,
                                            entryUrl = manga.url,
                                        )
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    // A thrown lookup is a Failure: leave the
                                    // fingerprint unmarked so a later pass
                                    // retries after its cooldown.
                                    WorkMetadataService.MetadataResult.Failure()
                                }
                            // Verdict-write drift check: identity
                            // evidence may have moved while the lookup
                            // ran, and a verdict describes the claimed
                            // fingerprint only. Writing it under a
                            // drifted identity could clear a retained
                            // adult verdict with evidence about the
                            // old identity, so drifted writes are
                            // skipped and the drift pass below resolves
                            // the current identity. An entry that left
                            // the library needs no writes at all.
                            val currentEntry = rawLibraryEntries.firstOrNull { it.key == entry.key }
                            if (currentEntry == null) {
                                // Removed mid-flight: nothing to settle.
                            } else if (adultFingerprint(currentEntry) != claimedFingerprint) {
                                identityDrifted = true
                                // The drift pass below re-resolves
                                // the current identity; until it
                                // settles, a retained verdict may
                                // be hiding the entry. Publish
                                // the failing flag for that
                                // window instead of leaving the
                                // last settled value up.
                                publishAdultResolutionFailing()
                            } else {
                                var visibilityChanged = false
                                when (result) {
                                    is WorkMetadataService.MetadataResult.Success -> {
                                        val metadata = result.metadata
                                        synchronized(adultLock) {
                                            attemptedAdultFingerprints[entry.key] = claimedFingerprint
                                            adultFailureCooldownUntilMs.remove(
                                                adultCooldownKey(entry.key, claimedFingerprint),
                                            )
                                            if (metadata.matchConfidence == 3) {
                                                // Settled exact verdict: the
                                                // only Success shape that may
                                                // replace a retained verdict.
                                                // The verdict is explicit-only:
                                                // a mature/18+ conf-3 adult
                                                // flag alone never hides.
                                                val explicit =
                                                    explicitVerdict(
                                                        entryGenres =
                                                            entry.anime?.anime?.genre
                                                                ?: entry.manga?.manga?.genre,
                                                        metadata = metadata,
                                                        sourceId =
                                                            entry.anime?.anime?.source
                                                                ?: entry.manga!!.manga.source,
                                                        isAnime = entry.isAnime,
                                                    )
                                                val previous = resolvedAdult[entry.key]
                                                resolvedAdult[entry.key] = explicit
                                                visibilityChanged = previous == true || explicit
                                            }
                                            // A sub-conf-3 Success is not an
                                            // exact proof either way: the
                                            // attempt settles, but a retained
                                            // adult verdict stays (fail
                                            // closed) until exact evidence
                                            // or a NoMatch replaces it.
                                        }
                                        if (metadata.matchConfidence == 3) {
                                            // Persist the settled verdict
                                            // (drift check passed above)
                                            // so the next cold start
                                            // seeds it before publish.
                                            recordSettledVerdict(
                                                isAnime = entry.isAnime,
                                                sourceId =
                                                    entry.anime?.anime?.source
                                                        ?: entry.manga!!.manga.source,
                                                url =
                                                    entry.anime?.anime?.url
                                                        ?: entry.manga!!.manga.url,
                                                fingerprint = claimedFingerprint,
                                                isAdult =
                                                    explicitVerdict(
                                                        entryGenres =
                                                            entry.anime?.anime?.genre
                                                                ?: entry.manga?.manga?.genre,
                                                        metadata = metadata,
                                                        sourceId =
                                                            entry.anime?.anime?.source
                                                                ?: entry.manga!!.manga.source,
                                                        isAnime = entry.isAnime,
                                                    ),
                                            )
                                        }
                                    }

                                    is WorkMetadataService.MetadataResult.NoMatch -> {
                                        synchronized(adultLock) {
                                            attemptedAdultFingerprints[entry.key] = claimedFingerprint
                                            adultFailureCooldownUntilMs.remove(
                                                adultCooldownKey(entry.key, claimedFingerprint),
                                            )
                                            // Settled "no exact match":
                                            // clears a retained verdict.
                                            visibilityChanged =
                                                resolvedAdult.remove(entry.key) == true
                                        }
                                        // Settled NoMatch clears the
                                        // persisted verdict too
                                        // (drift check passed above).
                                        recordSettledVerdict(
                                            isAnime = entry.isAnime,
                                            sourceId =
                                                entry.anime?.anime?.source
                                                    ?: entry.manga!!.manga.source,
                                            url =
                                                entry.anime?.anime?.url
                                                    ?: entry.manga!!.manga.url,
                                            fingerprint = claimedFingerprint,
                                            isAdult = null,
                                        )
                                    }

                                    is WorkMetadataService.MetadataResult.Failure -> {
                                        // Lookup failed: retain any landed
                                        // verdict (fail closed) and cool
                                        // this entry's fingerprint down.
                                        synchronized(adultLock) {
                                            adultFailureCooldownUntilMs[
                                                adultCooldownKey(entry.key, claimedFingerprint),
                                            ] = System.currentTimeMillis() + ADULT_RETRY_COOLDOWN_MS
                                        }
                                    }
                                }
                                if (visibilityChanged) {
                                    // Re-derive rows under the new
                                    // verdict at once. If the re-derive
                                    // throws after the flag write, rows
                                    // would stay stale while the settled
                                    // mark suppresses every later pass:
                                    // retry once, and if that fails too,
                                    // void the mark so a later pass
                                    // re-resolves and re-derives. The
                                    // landed verdict itself is retained
                                    // either way.
                                    try {
                                        refilterRowsForVisibilityChange(restartPopular = false)
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                        try {
                                            refilterRowsForVisibilityChange(restartPopular = false)
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (_: Exception) {
                                            synchronized(adultLock) {
                                                attemptedAdultFingerprints.remove(entry.key)
                                                adultFailureCooldownUntilMs[
                                                    adultCooldownKey(entry.key, claimedFingerprint),
                                                ] = System.currentTimeMillis() +
                                                    ADULT_RETRY_COOLDOWN_MS
                                            }
                                        }
                                    }
                                }
                                // The landing moved the failure
                                // bookkeeping (a Failure recorded
                                // one, a settle cleared one). A
                                // visibility-changing landing
                                // already republished the flag
                                // through the re-derivation above;
                                // this publish covers the rest,
                                // above all Failures, which change
                                // no visibility and would otherwise
                                // leave the retry tick reading a
                                // stale failing flag.
                                publishAdultResolutionFailing()
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            // One entry's handling failure must not
                            // abort the pass or strand the remaining
                            // claimed keys. Void any settled mark this
                            // attempt may have written (so a later pass
                            // re-derives rows instead of trusting a
                            // half-handled verdict), cool the
                            // fingerprint down, and move on.
                            synchronized(adultLock) {
                                attemptedAdultFingerprints.remove(entry.key)
                                adultFailureCooldownUntilMs[
                                    adultCooldownKey(entry.key, claimedFingerprint),
                                ] = System.currentTimeMillis() + ADULT_RETRY_COOLDOWN_MS
                            }
                            // The voided attempt is an outstanding
                            // failure now; publish it like a
                            // lookup Failure.
                            publishAdultResolutionFailing()
                        } finally {
                            synchronized(adultLock) {
                                inFlightAdultFingerprints.remove(entry.key)
                            }
                        }
                        // Identity evidence moved while this entry was
                        // in flight: its verdict describes the old
                        // fingerprint, so one more pass must run
                        // against the current entries.
                        val current = rawLibraryEntries.firstOrNull { it.key == entry.key }
                        if (current != null && adultFingerprint(current) != claimedFingerprint) {
                            identityDrifted = true
                        }
                    }
                } finally {
                    // Cancellation mid-pass must not wedge the keys
                    // claimed up front in flight forever.
                    synchronized(adultLock) {
                        ordered.forEach { inFlightAdultFingerprints.remove(it.key) }
                    }
                }
                if (identityDrifted) {
                    resolveAdultInBackground(rawLibraryEntries)
                }
            }
        }
    }

    /**
     * Fetches the popular fallback rows for the current tier.
     * With [forceRestart] false an in-flight fetch is left
     * alone (adult-landing refilters must not starve it); tier
     * and extension changes force a restart so newly visible
     * sources are asked.
     */
    private fun fetchPopularRows(forceRestart: Boolean = true) {
        if (!forceRestart) {
            if (popularJob?.isActive == true) return
            // Generation guard: an adult-flag landing re-derives
            // popular rows from the retained raw rows at publish
            // time, so a fresh fetch under an unchanged
            // visibility generation (tier + warnings + NSFW
            // snapshot) would only re-ask the same sources and
            // re-run the same lookups. Fetch only when the
            // generation moved or no fetch has completed yet.
            // Tier/extension changes pass forceRestart=true and
            // always fetch.
            val completed = lastCompletedPopularGeneration
            if (completed != null && completed == currentPopularGeneration()) return
        }
        popularJob?.cancel()
        popularJob =
            screenModelScope.launchIO {
                val fetchGeneration = currentPopularGeneration()
                var fetchSucceeded = false
                val popular =
                    try {
                        loadPopularRows(onRow = ::publishPopularRow).also { fetchSucceeded = true }
                    } catch (e: CancellationException) {
                        // A force-restart cancelled this fetch: publish
                        // nothing instead of wiping the retained rows
                        // with an empty result.
                        throw e
                    } catch (_: Exception) {
                        emptyList()
                    }
                // Only a completed fetch stamps its generation: a
                // failed one leaves the guard open so the next
                // refilter or retry can ask again.
                if (fetchSucceeded) {
                    lastCompletedPopularGeneration = fetchGeneration
                }
                val retainedPopular = retainLateVerdicts(popular)
                mutableState.update {
                    // Re-derive at write time so a tier lowered while
                    // this fetch ran cannot be overwritten by rows
                    // fetched under the old tier.
                    val writeTier = sourcePreferences.mangaContentTier()
                    val visiblePopular =
                        retainedPopular.mapNotNull { row ->
                            visiblePopularRow(row, writeTier, mangaWarnings(), animeWarnings())
                        }
                    it.copy(
                        popularRows = visiblePopular,
                        // Never raise the error state while a
                        // pull-refresh is in flight: its publish
                        // decides the final load state.
                        loadFailed =
                            it.hasLoadedOnce &&
                                it.trending.isEmpty() &&
                                visiblePopular.isEmpty() &&
                                refreshJob?.isActive != true,
                    )
                }
            }
    }

    /**
     * Reloads the network-backed rows. [forceRefresh] is true only
     * for an explicit pull-to-refresh (or Retry), which bypasses the
     * trending cache TTL; the initial load may serve the cache.
     */
    fun refresh(forceRefresh: Boolean = false) {
        if (forceRefresh) {
            // Pull-refresh (or Retry) reshuffles For You: a fresh
            // seed before the reload publishes new rows.
            catalogSeed = kotlin.random.Random.nextLong()
        }
        // Server-driven Asgard Verse picks: refetched on every
        // refresh so the owner can change them without an app
        // update; failures keep the last good list.
        loadRecommendations()
        // Pull-refresh is a retry trigger for adult resolution
        // and Because fetches whose last attempt failed (offline
        // cold start): run both even when the re-entrancy guard
        // below returns.
        resolveAdultInBackground(rawLibraryEntries, forceRetry = true)
        loadBecauseRows(forceRetry = true)
        // Popular entries whose adult lookup failed re-resolve
        // on the same gesture; the refresh below refetches the
        // rows themselves, so no empty-row fetch is needed here.
        retryPopularAdultResolution(allowFetchWhenEmpty = false)
        // Re-entrancy guard: pull-to-refresh and Retry can fire while
        // a load is already running; one load at a time is enough.
        // A forced refresh arriving during the initial load is
        // queued, not swallowed: the in-flight load may be
        // serving cache, and the user's pull must still produce
        // a forced reload once it settles.
        if (refreshJob?.isActive == true) {
            if (forceRefresh) pendingForceRefresh = true
            return
        }
        popularJob?.cancel()
        refreshJob =
            screenModelScope.launchIO {
                mutableState.update { it.copy(isLoading = true) }
                try {
                    // Home is powered directly by the user's installed sources.
                    rawTrending = emptyList()
                    val tierAtPopularFetch = sourcePreferences.mangaContentTier()
                    var popularFetchGeneration: PopularVisibilityGeneration? = null
                    val generation = currentPopularGeneration()
                    val result = runCatching { loadPopularRows(onRow = ::publishPopularRow) }
                    if (result.isSuccess) popularFetchGeneration = generation
                    val popular = result.getOrDefault(emptyList())
                    val freshPopular =
                        if (sourcePreferences.mangaContentTier() != tierAtPopularFetch) {
                            val freshGen = currentPopularGeneration()
                            val freshResult = runCatching { loadPopularRows(onRow = ::publishPopularRow) }
                            if (freshResult.isSuccess) popularFetchGeneration = freshGen
                            freshResult.getOrDefault(popular)
                        } else {
                            popular
                        }
                    if (popularFetchGeneration != null) {
                        lastCompletedPopularGeneration = popularFetchGeneration
                    }
                    val retainedFresh = retainLateVerdicts(freshPopular)
                    mutableState.update {
                        val writeTier = sourcePreferences.mangaContentTier()
                        val writePopular =
                            retainedFresh.mapNotNull { row ->
                                visiblePopularRow(row, writeTier, mangaWarnings(), animeWarnings())
                            }
                        it.copy(
                            loadFailed = writePopular.isEmpty(),
                            hasLoadedOnce = true,
                            trending = emptyList(),
                            featured = emptyList(),
                            popularRows = writePopular,
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // A derivation failure mid-load (tier reads,
                    // row filtering) settles as a failed load the
                    // UI can retry, never as a crash.
                    logcat(LogPriority.ERROR, e) { "Home refresh failed" }
                    mutableState.update { it.copy(loadFailed = true, hasLoadedOnce = true) }
                } finally {
                    mutableState.update { it.copy(isLoading = false) }
                    // Run a forced refresh queued during this load
                    // (pull-refresh during the initial load). The
                    // job handle is cleared first so the guard in
                    // refresh() sees no active load.
                    if (pendingForceRefresh) {
                        pendingForceRefresh = false
                        refreshJob = null
                        refresh(forceRefresh = true)
                    }
                }
            }
    }

    // Seed identity the Because rows were last built from, the
    // identity a fetch is currently running for, and the claim

    /** Because seed identity: entry key plus identity fingerprint per seed. */
    private fun becauseSeedIdentity(seeds: List<UnifiedLibraryLogic.Entry>): List<String> =
        seeds.map { "${it.key}#${adultFingerprint(it)}" }

    private fun loadBecauseRows(forceRetry: Boolean = false) {
        screenModelScope.launchIO {
            // Claim phase, under the lock: seeds are computed
            // from the retained library entries at the tier in
            // force now — never from a call-time snapshot. A
            // coroutine queued under ALL that acquires the lock
            // after the tier dropped therefore builds SAFE seeds
            // (and finds them already loaded) instead of
            // overwriting the SAFE publish and dropping a
            // legitimate seed row.
            val claim =
                becauseMutex.withLock {
                    val visible = visibleEntries(rawLibraryEntries, currentEntryVisibility())
                    val seeds = HomeSectionLogic.becauseSeeds(visible)
                    val seedIdentity = becauseSeedIdentity(seeds)
                    when {
                        seedIdentity == becauseSeedIdentityLoaded -> {
                            null
                        }

                        seedIdentity == becauseInFlightIdentity -> {
                            // A forced retry (connectivity recovery,
                            // pull-refresh) arriving during an
                            // in-flight fetch for the same seeds is
                            // recorded, not swallowed: when that
                            // fetch publishes a failure, the publish
                            // phase requeues at once instead of
                            // waiting out the cooldown for a second
                            // pull.
                            if (forceRetry) becausePendingForceRetry = true
                            null
                        }

                        seeds.isEmpty() -> {
                            becauseSeedIdentityLoaded = seedIdentity
                            becauseFailedSeedIdentity = null
                            becausePendingForceRetry = false
                            rawBecauseRows = emptyList()
                            mutableState.update { it.copy(becauseRows = emptyList()) }
                            null
                        }

                        // The same seed set failed recently and this
                        // is a passive trigger (library emission):
                        // wait out the cooldown instead of hammering
                        // a failing endpoint. A changed seed set, a
                        // connectivity recovery, or a pull-refresh
                        // (forceRetry) fetches at once.
                        !forceRetry &&
                            seedIdentity == becauseFailedSeedIdentity &&
                            System.currentTimeMillis() < becauseRetryCooldownUntilMs -> {
                            null
                        }

                        else -> {
                            becauseInFlightIdentity = seedIdentity
                            BecauseClaim(seeds, seedIdentity, ++becauseGeneration)
                        }
                    }
                } ?: return@launchIO
            // Fetch phase, outside the lock. Recommendations key
            // on the seed entry's proven identity (stored AniList
            // id + source id + URL), never title-only lending, so
            // a same-title neighbor cannot lend its picks. A null
            // result is a fetch failure (offline, cooldown,
            // transport); an empty list is a settled "no
            // recommendations" for that seed. Only a fully
            // settled fetch marks the seeds loaded.
            val results =
                try {
                    supervisorScope {
                        claim.seeds
                            .map { seed ->
                                async {
                                    workMetadataService.getRecommendations(
                                        title = seed.title,
                                        isAnime = seed.isAnime,
                                        seedAnilistId =
                                            seed.anime?.anime?.anilistId
                                                ?: seed.manga?.manga?.anilistId,
                                        entrySourceId =
                                            seed.anime?.anime?.source
                                                ?: seed.manga?.manga?.source,
                                        entryUrl = seed.anime?.anime?.url ?: seed.manga?.manga?.url,
                                    )
                                }
                            }.awaitAll()
                    }
                } catch (e: CancellationException) {
                    // Cancellation is not a fetch failure and must
                    // not publish as one: release the in-flight
                    // claim so a later pass can claim these seeds
                    // again, then propagate.
                    withContext(NonCancellable) {
                        becauseMutex.withLock {
                            if (claim.generation == becauseGeneration) {
                                becauseInFlightIdentity = null
                            }
                        }
                    }
                    throw e
                } catch (_: Exception) {
                    null
                }
            // Publish phase, under the lock: publish only if this
            // claim is still the current generation and its seeds
            // are still the seeds in force. Otherwise discard and
            // requeue, so the fresh seed set refetches instead of
            // the stale fetch overwriting it.
            var requeue = false
            var retryNow = false
            becauseMutex.withLock {
                if (claim.generation != becauseGeneration) {
                    // A newer claim owns the in-flight slot.
                    return@withLock
                }
                becauseInFlightIdentity = null
                // A forced retry recorded during this fetch
                // applies to this publish: on failure it
                // requeues immediately below; on success the
                // rows are fresh and it is spent.
                retryNow = becausePendingForceRetry
                becausePendingForceRetry = false
                val currentIdentity =
                    becauseSeedIdentity(
                        HomeSectionLogic.becauseSeeds(
                            visibleEntries(rawLibraryEntries, currentEntryVisibility()),
                        ),
                    )
                if (currentIdentity != claim.seedIdentity) {
                    requeue = true
                    return@withLock
                }
                // Merge per seed: a settled seed (empty list
                // included) replaces its row with the fresh
                // truth; a failed seed (null result, or the
                // whole fetch threw) keeps its previously
                // published row instead of flickering out —
                // only while the seed identity still matches,
                // so picks fetched for a previous identity
                // never ride under a re-identified seed.
                val mergedRows =
                    claim.seeds.mapIndexedNotNull { index, seed ->
                        val recommendations = results?.getOrNull(index)
                        when {
                            results == null || recommendations == null -> {
                                rawBecauseRows.firstOrNull {
                                    it.seedKey == seed.key &&
                                        it.seedFingerprint == adultFingerprint(seed)
                                }
                            }

                            recommendations.isEmpty() -> {
                                null
                            }

                            else -> {
                                BecauseRow(
                                    seedKey = seed.key,
                                    seedTitle = seed.title,
                                    seedFingerprint = adultFingerprint(seed),
                                    // Duplicate AniList ids would crash
                                    // the row's lazy keys; dedupe at
                                    // consumption regardless of provider.
                                    works = recommendations.distinctBy { it.anilistId },
                                )
                            }
                        }
                    }
                val anyFailed = results == null || results.any { it == null }
                if (anyFailed) {
                    // Fetch failure: seeds stay unloaded so
                    // connectivity recovery and pull-refresh
                    // retry them, with a cooldown keeping
                    // passive library emissions from hammering
                    // the endpoint meanwhile. Settled seeds
                    // still publish above, pruned against the
                    // tier in force now — a tier lowered
                    // mid-fetch may have hidden a seed the
                    // on-screen rows still name.
                    becauseFailedSeedIdentity = claim.seedIdentity
                    becauseRetryCooldownUntilMs =
                        System.currentTimeMillis() + BECAUSE_RETRY_COOLDOWN_MS
                    rawBecauseRows = mergedRows
                    mutableState.update {
                        it.copy(
                            becauseRows =
                                pruneBecauseRows(
                                    mergedRows,
                                    currentEntryVisibility(),
                                ),
                        )
                    }
                    // A forced retry recorded during this fetch
                    // (connectivity returned, user pulled)
                    // requeues at once, bypassing the cooldown
                    // just recorded: one pull recovers the rows.
                    if (retryNow) requeue = true
                    return@withLock
                }
                // Mark the seeds loaded only after every seed
                // settled, so a failed load retries instead of
                // sticking empty for the session.
                becauseSeedIdentityLoaded = claim.seedIdentity
                becauseFailedSeedIdentity = null
                rawBecauseRows = mergedRows
                mutableState.update {
                    // Prune at publish time against the current
                    // tier: a tier lowered while this fetch was
                    // in flight hides its seeds, and a row
                    // naming a hidden seed must never publish.
                    it.copy(
                        becauseRows = pruneBecauseRows(mergedRows, currentEntryVisibility()),
                    )
                }
            }
            if (requeue) loadBecauseRows(forceRetry = retryNow)
        }
    }

    /** One Because fetch claim: seeds, their identity, and its generation. */
    private data class BecauseClaim(
        val seeds: List<UnifiedLibraryLogic.Entry>,
        val seedIdentity: List<String>,
        val generation: Int,
    )

    /**
     * Dedupe key for popular-fallback URLs: scheme and host
     * lowercased and trailing path slashes trimmed, so one
     * work listed as "HTTPS://EXAMPLE.com/manga/x/" and
     * "https://example.com/manga/x" dedupes to one row slot
     * instead of two. Only the key is normalized — mapping
     * keeps the entry's original URL (first element wins),
     * and everything case-sensitive stays untouched: the
     * path, the query, the fragment, and any userinfo,
     * whose password half may be case-sensitive. The port
     * is preserved verbatim. Trailing slashes come off the
     * path portion only (before any '?' or '#'), so a slash
     * ending a query value survives and a bare "https://"
     * never degenerates. Relative URLs (no scheme) only
     * lose their trailing path slashes; protocol-relative
     * "//host/..." URLs get the same host treatment. The
     * scheme match is anchored: "://" counts only behind a
     * valid ASCII scheme token (RFC 3986) at the very
     * start — a Unicode letter never opens a scheme — so a
     * relative
     * URL whose query merely contains "://" (a redirect
     * target, say) stays relative instead of having its
     * path and query prefix lowercased as a fake scheme
     * and host. A bracketed IPv6 zone id ("%25eth0") is
     * case-sensitive interface naming, not address text:
     * only the address half lowercases, the zone rides
     * verbatim, so "%25ETH0" and "%25eth0" stay distinct.
     */
    private fun popularUrlDedupeKey(url: String): String {
        val schemeSeparator = url.indexOf("://")
        // ASCII only (RFC 3986 scheme grammar): Char.isLetter
        // is Unicode-wide and would let "éhttp://…" pose as
        // a scheme, lowercasing a relative URL's host-like
        // prefix into a fake authority.
        val schemeEnd =
            if (
                schemeSeparator > 0 &&
                (url[0] in 'a'..'z' || url[0] in 'A'..'Z') &&
                url.substring(0, schemeSeparator).all {
                    it in 'a'..'z' ||
                        it in 'A'..'Z' ||
                        it in '0'..'9' ||
                        it == '+' ||
                        it == '-' ||
                        it == '.'
                }
            ) {
                schemeSeparator
            } else {
                -1
            }
        val authorityStart =
            when {
                schemeEnd >= 0 -> schemeEnd + 3
                url.startsWith("//") -> 2
                else -> -1
            }
        if (authorityStart < 0) {
            return trimPathTrailingSlashes(url, 0)
        }
        var authorityEnd = url.length
        for (i in authorityStart until url.length) {
            val c = url[i]
            if (c == '/' || c == '?' || c == '#') {
                authorityEnd = i
                break
            }
        }
        val scheme =
            if (schemeEnd >= 0) {
                url.substring(0, schemeEnd).lowercase() + "://"
            } else {
                "//"
            }
        val authority = url.substring(authorityStart, authorityEnd)
        // Userinfo (up to the last '@') is case-sensitive
        // and stays verbatim; only the host lowercases. The
        // port rides along verbatim after the host — after
        // the ']' of a bracketed IPv6 literal, or after the
        // first ':' of a plain host.
        val userinfoEnd = authority.lastIndexOf('@') + 1
        val hostPort = authority.substring(userinfoEnd)
        val hostEnd =
            if (hostPort.startsWith("[")) {
                val bracketEnd = hostPort.indexOf(']')
                if (bracketEnd >= 0) bracketEnd + 1 else hostPort.length
            } else {
                val portStart = hostPort.indexOf(':')
                if (portStart >= 0) portStart else hostPort.length
            }
        val host = hostPort.substring(0, hostEnd)
        val normalizedHost =
            if (host.startsWith("[")) {
                val zoneStart = host.indexOf("%25")
                if (zoneStart >= 0) {
                    host.substring(0, zoneStart).lowercase() +
                        host.substring(zoneStart)
                } else {
                    host.lowercase()
                }
            } else {
                host.lowercase()
            }
        val normalizedAuthority =
            authority.substring(0, userinfoEnd) +
                normalizedHost +
                hostPort.substring(hostEnd)
        return scheme +
            normalizedAuthority +
            trimPathTrailingSlashes(url.substring(authorityEnd), 0)
    }

    /**
     * [url] with trailing slashes removed from its path
     * portion — the part from [pathStart] up to any '?' or
     * '#' — leaving query and fragment byte-identical.
     */
    private fun trimPathTrailingSlashes(
        url: String,
        pathStart: Int,
    ): String {
        var pathEnd = url.length
        for (i in pathStart until url.length) {
            val c = url[i]
            if (c == '?' || c == '#') {
                pathEnd = i
                break
            }
        }
        var trimmedEnd = pathEnd
        while (trimmedEnd > pathStart && url[trimmedEnd - 1] == '/') {
            trimmedEnd--
        }
        return url.substring(0, trimmedEnd) + url.substring(pathEnd)
    }

    /**
     * Merges one freshly landed popular row into the retained set
     * and publishes immediately, so Home shows the first source's
     * works while slower sources are still fetching. Visibility
     * is re-derived at write time exactly like the final publish.
     */
    private fun publishPopularRow(row: PopularRow) {
        synchronized(popularPublishLock) {
            rawPopularRows = rawPopularRows.filterNot {
                it.sourceId == row.sourceId && it.isAnime == row.isAnime && it.feed == row.feed
            } + row
            val snapshot = rawPopularRows
            mutableState.update { state ->
                val writeTier = sourcePreferences.mangaContentTier()
                val visible =
                    snapshot.mapNotNull { candidate ->
                        // No shuffle here: the catalog tabs (For You /
                        // Most viewed / Most popular) order rows in
                        // the UI; publishing presents the
                        // sources' own ranking, so entry order is
                        // meaningful and must survive publishing.
                        visiblePopularRow(candidate, writeTier, mangaWarnings(), animeWarnings())
                    }
                state.copy(
                    popularRows = visible,
                    hasLoadedOnce = true,
                    loadFailed = false,
                )
            }
        }
    }

    /**
     * Merges verdicts that finished after their row's early
     * publish into the retained rows, atomically with the
     * generation check so a concurrent publish/final-write
     * can neither lose the verdicts nor be overwritten by a
     * stale snapshot.
     */
    private fun mergeLateVerdicts(
        late: PopularRow,
        generation: Int,
    ) {
        synchronized(popularPublishLock) {
            if (generation != catalogFetchGeneration) return
            val merged =
                rawPopularRows.map { current ->
                    if (current.sourceId == late.sourceId &&
                        current.isAnime == late.isAnime &&
                        current.feed == late.feed
                    ) {
                        mergePopularVerdicts(current, late)
                    } else {
                        current
                    }
                }
            if (merged == rawPopularRows) return
            rawPopularRows = merged
        }
        refilterRowsForVisibilityChange(restartPopular = false)
    }

    /**
     * Final-write form of a fetched row set: verdicts that
     * landed in the retained rows while the fetch ran (early
     * publish + background merge) survive the overwrite.
     * Assigns and returns the retained set under the publish
     * lock.
     */
    private fun retainLateVerdicts(fresh: List<PopularRow>): List<PopularRow> {
        synchronized(popularPublishLock) {
            val retained =
                fresh.map { row ->
                    rawPopularRows
                        .firstOrNull {
                            it.sourceId == row.sourceId &&
                                it.isAnime == row.isAnime &&
                                it.feed == row.feed
                        }?.let { mergePopularVerdicts(row, it) } ?: row
                }
            rawPopularRows = retained
            return retained
        }
    }

    /**
     * Fetches one catalog page from a manga source. [fill] is the
     * initial load: a duplicate-heavy first page that cannot fill
     * the row fetches page 2 once (bounded, never a paging loop).
     * Later pages (infinite scroll) fetch exactly one page and
     * keep more entries, since the grid appends them.
     */
    private suspend fun fetchMangaCatalogPage(
        source: tachiyomi.domain.source.manga.model.Source,
        feed: CatalogFeed,
        page: Int,
        fill: Boolean,
    ): CatalogPageFetch {
        val catalogue =
            mangaSourceManager.get(source.id) as? CatalogueSource
                ?: return CatalogPageFetch(null, hasNextPage = false, nextPage = page)
        if (feed == CatalogFeed.LATEST && !catalogue.supportsLatest) {
            return CatalogPageFetch(null, hasNextPage = false, nextPage = page)
        }

        suspend fun fetchPage(p: Int) =
            withTimeoutOrNull(POPULAR_TIMEOUT_MS) {
                runCatching {
                    if (feed == CatalogFeed.LATEST) {
                        catalogue.getLatestUpdates(p)
                    } else {
                        catalogue.getPopularManga(p)
                    }
                }.getOrNull()
            }
        val firstPage =
            fetchPage(page)
                ?: return CatalogPageFetch(null, hasNextPage = false, nextPage = page)
        var fetched = firstPage.mangas.distinctBy { popularUrlDedupeKey(it.url) }
        var hasNextPage = firstPage.hasNextPage
        var nextPage = page + 1
        if (fill && fetched.size < 8 && firstPage.hasNextPage) {
            val secondPage =
                withTimeoutOrNull(POPULAR_PAGE2_TIMEOUT_MS) {
                    runCatching {
                        if (feed == CatalogFeed.LATEST) {
                            catalogue.getLatestUpdates(page + 1)
                        } else {
                            catalogue.getPopularManga(page + 1)
                        }
                    }.getOrNull()
                }
            if (secondPage != null) {
                fetched =
                    (fetched + secondPage.mangas)
                        .distinctBy { popularUrlDedupeKey(it.url) }
                hasNextPage = secondPage.hasNextPage
                nextPage = page + 2
            }
        }
        val entries =
            fetched
                .take(if (fill) POPULAR_ROW_SIZE else CATALOG_PAGE_SIZE)
                .map { sManga -> networkToLocalManga.await(sManga.toDomainManga(source.id)) }
                .distinctBy { it.id }
        val row =
            if (entries.isEmpty()) {
                null
            } else {
                PopularRow(
                    sourceId = source.id,
                    sourceName = source.name,
                    isAnime = false,
                    type = WorkType.fromSourceLanguage(source.lang),
                    sourceLang = source.lang,
                    feed = feed,
                    mangaEntries = entries,
                    animeEntries = emptyList(),
                )
            }
        return CatalogPageFetch(row, hasNextPage, nextPage)
    }

    /** Anime twin of [fetchMangaCatalogPage]. */
    private suspend fun fetchAnimeCatalogPage(
        source: tachiyomi.domain.source.anime.model.AnimeSource,
        feed: CatalogFeed,
        page: Int,
        fill: Boolean,
    ): CatalogPageFetch {
        val catalogue =
            animeSourceManager.get(source.id) as? AnimeCatalogueSource
                ?: return CatalogPageFetch(null, hasNextPage = false, nextPage = page)
        if (feed == CatalogFeed.LATEST && !catalogue.supportsLatest) {
            return CatalogPageFetch(null, hasNextPage = false, nextPage = page)
        }

        suspend fun fetchPage(p: Int) =
            withTimeoutOrNull(POPULAR_TIMEOUT_MS) {
                runCatching {
                    if (feed == CatalogFeed.LATEST) {
                        catalogue.getLatestUpdates(p)
                    } else {
                        catalogue.getPopularAnime(p)
                    }
                }.getOrNull()
            }
        val firstPage =
            fetchPage(page)
                ?: return CatalogPageFetch(null, hasNextPage = false, nextPage = page)
        var fetched = firstPage.animes.distinctBy { popularUrlDedupeKey(it.url) }
        var hasNextPage = firstPage.hasNextPage
        var nextPage = page + 1
        if (fill && fetched.size < 8 && firstPage.hasNextPage) {
            val secondPage =
                withTimeoutOrNull(POPULAR_PAGE2_TIMEOUT_MS) {
                    runCatching {
                        if (feed == CatalogFeed.LATEST) {
                            catalogue.getLatestUpdates(page + 1)
                        } else {
                            catalogue.getPopularAnime(page + 1)
                        }
                    }.getOrNull()
                }
            if (secondPage != null) {
                fetched =
                    (fetched + secondPage.animes)
                        .distinctBy { popularUrlDedupeKey(it.url) }
                hasNextPage = secondPage.hasNextPage
                nextPage = page + 2
            }
        }
        val entries =
            fetched
                .take(if (fill) POPULAR_ROW_SIZE else CATALOG_PAGE_SIZE)
                .map { sAnime -> networkToLocalAnime.await(sAnime.toDomainAnime(source.id)) }
                .distinctBy { it.id }
        val row =
            if (entries.isEmpty()) {
                null
            } else {
                PopularRow(
                    sourceId = source.id,
                    sourceName = source.name,
                    isAnime = true,
                    type = WorkType.ANIME,
                    sourceLang = source.lang,
                    feed = feed,
                    mangaEntries = emptyList(),
                    animeEntries = entries,
                )
            }
        return CatalogPageFetch(row, hasNextPage, nextPage)
    }

    /**
     * Infinite scroll: appends the next page of [feed] from every
     * catalog source that still has one, merging into the retained
     * rows (deduped by entry id; the UI dedupes by title) and
     * publishing progressively per source. Concurrent calls and
     * calls during the initial load are ignored; a feed whose
     * sources are all exhausted is marked so the UI stops asking.
     */
    fun loadMoreCatalog(feed: CatalogFeed) {
        synchronized(catalogCursorLock) {
            if (catalogLoadingMore) return
            if (feed in state.value.catalogExhaustedFeeds) return
            if (popularJob?.isActive == true || refreshJob?.isActive == true) return
            catalogLoadingMore = true
        }
        val generation = catalogFetchGeneration
        mutableState.update { it.copy(catalogLoadingMoreFeed = feed) }
        screenModelScope.launchIO {
            try {
                val tier = sourcePreferences.mangaContentTier()
                val mangaSources =
                    runCatching { getEnabledMangaSources.subscribe().first() }
                        .getOrDefault(emptyList())
                        .distinctBy { it.id }
                val animeSources =
                    runCatching { getEnabledAnimeSources.subscribe().first() }
                        .getOrDefault(emptyList())
                        .distinctBy { it.id }
                val targets =
                    synchronized(catalogCursorLock) {
                        catalogCursors.entries
                            .filter { it.key.feed == feed && it.value.hasNextPage }
                            .map { it.key to it.value }
                    }
                if (targets.isEmpty()) {
                    mutableState.update {
                        it.copy(catalogExhaustedFeeds = it.catalogExhaustedFeeds + feed)
                    }
                    return@launchIO
                }
                val verdictSemaphore = Semaphore(POPULAR_ADULT_PARALLELISM)
                val fetchSemaphore = Semaphore(CATALOG_FETCH_PARALLELISM)
                supervisorScope {
                    targets
                        .map { (key, cursor) ->
                            async {
                                val fetch =
                                    if (key.isAnime) {
                                        val source =
                                            animeSources.firstOrNull { it.id == key.sourceId }
                                                ?: return@async
                                        fetchSemaphore.withPermit {
                                            fetchAnimeCatalogPage(
                                                source,
                                                feed,
                                                cursor.nextPage,
                                                fill = false,
                                            )
                                        }
                                    } else {
                                        val source =
                                            mangaSources.firstOrNull { it.id == key.sourceId }
                                                ?: return@async
                                        fetchSemaphore.withPermit {
                                            fetchMangaCatalogPage(
                                                source,
                                                feed,
                                                cursor.nextPage,
                                                fill = false,
                                            )
                                        }
                                    }
                                synchronized(catalogCursorLock) {
                                    if (generation == catalogFetchGeneration) {
                                        catalogCursors[key] =
                                            CatalogCursor(fetch.nextPage, fetch.hasNextPage)
                                    }
                                }
                                val newRow = fetch.row ?: return@async
                                // Merge appended entries into the
                                // retained row for this source/feed,
                                // keeping source ranking order.
                                val existing =
                                    rawPopularRows.firstOrNull {
                                        it.sourceId == key.sourceId &&
                                            it.isAnime == key.isAnime &&
                                            it.feed == feed
                                    }
                                val merged =
                                    if (existing == null) {
                                        newRow
                                    } else {
                                        existing.copy(
                                            mangaEntries =
                                                (existing.mangaEntries + newRow.mangaEntries)
                                                    .distinctBy { it.id },
                                            animeEntries =
                                                (existing.animeEntries + newRow.animeEntries)
                                                    .distinctBy { it.id },
                                        )
                                    }
                                val resolved =
                                    if (tier == MangaContentTier.ALL) {
                                        merged
                                    } else {
                                        resolvePopularRowVerdicts(merged, verdictSemaphore)
                                    }
                                publishPopularRow(resolved)
                            }
                        }.awaitAll()
                }
                val exhausted =
                    synchronized(catalogCursorLock) {
                        generation == catalogFetchGeneration &&
                            catalogCursors.entries.none {
                                it.key.feed == feed && it.value.hasNextPage
                            }
                    }
                if (exhausted) {
                    mutableState.update {
                        it.copy(catalogExhaustedFeeds = it.catalogExhaustedFeeds + feed)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // A failed append keeps what is on screen; the
                // next scroll near the end retries.
            } finally {
                synchronized(catalogCursorLock) { catalogLoadingMore = false }
                mutableState.update { it.copy(catalogLoadingMoreFeed = null) }
            }
        }
    }

    /**
     * Loads the server-driven Asgard Verse picks. The last good
     * response is cached in memory; any failure keeps it (or the
     * elegant empty state when nothing ever loaded).
     */
    private fun loadRecommendations() {
        if (recommendationsJob?.isActive == true) return
        recommendationsJob =
            screenModelScope.launchIO {
                val fetched =
                    runCatching {
                        withTimeoutOrNull(RECOMMENDATIONS_TIMEOUT_MS) {
                            fetchHomeRecommendations(network, json)
                        }
                    }.getOrNull()
                if (!fetched.isNullOrEmpty()) {
                    recommendationsCache = fetched
                }
                mutableState.update {
                    it.copy(
                        // Explicit-marked picks hide below ALL;
                        // the cache keeps the full server list so
                        // raising the tier restores them.
                        recommendations =
                            recommendationsCache.visibleAtTier(
                                sourcePreferences.mangaContentTier(),
                            ),
                        recommendationsLoaded = true,
                    )
                }
            }
    }

    private suspend fun loadPopularRows(onRow: ((PopularRow) -> Unit)? = null): List<PopularRow> {
        // Every enabled source is asked, NSFW-declared and
        // unknown-warning included; only explicit items hide
        // below ALL, per item at publish. Wait (bounded) for
        // both extension managers to finish initializing so
        // the enabled-source lists are complete: asking before
        // the manga manager was ready silently dropped every
        // manhwa/manga source from the catalog while anime
        // (ready sooner) showed alone.
        withTimeoutOrNull(EXTENSION_READY_TIMEOUT_MS) {
            supervisorScope {
                val mangaReady =
                    async {
                        mangaExtensionManager.isInitialized.first { it }
                    }
                val animeReady =
                    async {
                        animeExtensionManager.isInitialized.first { it }
                    }
                mangaReady.await()
                animeReady.await()
            }
        }
        val tier = sourcePreferences.mangaContentTier()
        val warnings = mangaWarnings()
        val animeWarnings = animeWarnings()
        // The enabled-sources flows repeat the last-used source
        // (a second copy flagged isUsedLast); dedupe by id so one
        // source never builds two popular rows with the same
        // LazyColumn key.
        val mangaSources =
            runCatching { getEnabledMangaSources.subscribe().first() }
                .getOrDefault(emptyList())
                .distinctBy { it.id }
                .filter { isMangaSourceVisible(it.id, tier, warnings) }
        val animeSources =
            runCatching { getEnabledAnimeSources.subscribe().first() }
                .getOrDefault(emptyList())
                .distinctBy { it.id }
                .filter { isAnimeSourceVisible(it.id, tier, animeWarnings) }

        // Unified catalog fetch: English and Arabic sources are
        // mixed together (no language toggle on Home) and EVERY
        // enabled source feeds the grid — no first-N cap, which
        // silently starved a user's manhwa source whenever three
        // English manga sources sorted ahead of it. Fan-out is
        // bounded by fetch concurrency instead (see
        // [CATALOG_FETCH_PARALLELISM]), and rows publish
        // progressively as each source lands. Base-language
        // match only (en-US -> en, ar-EG -> ar); "all" and every
        // other language stay out of the catalog. Each selected
        // source is asked for BOTH feeds the tabs need: POPULAR
        // (Most viewed / Most popular / Top rated fallback) and
        // LATEST (with POPULAR, the For You shuffle pool). Page
        // cursors are recorded per
        // source so infinite scroll can append further pages.
        fun baseLanguage(lang: String): String =
            lang
                .trim()
                .lowercase()
                .substringBefore('-')
                .substringBefore('_')
        val selectedMangaSources =
            mangaSources.filter {
                baseLanguage(it.lang) == "en" || baseLanguage(it.lang) == "ar"
            }
        val selectedAnimeSources =
            animeSources.filter {
                baseLanguage(it.lang) == "en" || baseLanguage(it.lang) == "ar"
            }
        val generation =
            synchronized(catalogCursorLock) {
                catalogCursors.clear()
                ++catalogFetchGeneration
            }
        mutableState.update {
            it.copy(
                catalogLoadingMoreFeed = null,
                catalogExhaustedFeeds = emptySet(),
                catalogMixSeed = catalogSeed,
            )
        }

        fun recordCursor(
            key: CatalogCursorKey,
            fetch: CatalogPageFetch,
        ) {
            synchronized(catalogCursorLock) {
                if (generation == catalogFetchGeneration) {
                    catalogCursors[key] = CatalogCursor(fetch.nextPage, fetch.hasNextPage)
                }
            }
        }
        val rows =
            supervisorScope {
                // Every enabled source is asked, but only a bounded
                // number of source requests run at once so a large
                // installed set cannot fan out unbounded.
                val fetchSemaphore = Semaphore(CATALOG_FETCH_PARALLELISM)
                // Job creation order is the semaphore queue order:
                // POPULAR for every source before LATEST (the tabs
                // paint from POPULAR; LATEST only widens the For You
                // pool), and manga/anime interleaved so the mixed
                // first screen never waits behind one side's whole
                // source list.
                val catalogJobs = mutableListOf<Deferred<PopularRow?>>()
                CatalogFeed.entries.forEach { feed ->
                    val rounds = maxOf(selectedMangaSources.size, selectedAnimeSources.size)
                    for (i in 0 until rounds) {
                        selectedMangaSources.getOrNull(i)?.let { source ->
                            catalogJobs +=
                                async {
                                    try {
                                        val fetch =
                                            fetchSemaphore.withPermit {
                                                fetchMangaCatalogPage(source, feed, page = 1, fill = true)
                                            }
                                        recordCursor(
                                            CatalogCursorKey(source.id, false, feed),
                                            fetch,
                                        )
                                        fetch.row
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                        null
                                    }
                                }
                        }
                        selectedAnimeSources.getOrNull(i)?.let { source ->
                            catalogJobs +=
                                async {
                                    try {
                                        val fetch =
                                            fetchSemaphore.withPermit {
                                                fetchAnimeCatalogPage(source, feed, page = 1, fill = true)
                                            }
                                        recordCursor(
                                            CatalogCursorKey(source.id, true, feed),
                                            fetch,
                                        )
                                        fetch.row
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                        null
                                    }
                                }
                        }
                    }
                }
                // Progressive publish: rows are handed to [onRow] as
                // each source lands (after that row's own adult
                // verdicts), so the slowest source never gates the
                // whole catalog. Verdict jobs run beside the
                // remaining fetches under one shared semaphore.
                val verdictSemaphore = Semaphore(POPULAR_ADULT_PARALLELISM)
                val pending = catalogJobs.toMutableList()
                val finishJobs = mutableListOf<Deferred<PopularRow?>>()
                while (pending.isNotEmpty()) {
                    val (done, row) =
                        select {
                            pending.forEach { deferred ->
                                deferred.onAwait { deferred to it }
                            }
                        }
                    pending.remove(done)
                    if (row != null) {
                        finishJobs +=
                            async {
                                if (tier == MangaContentTier.ALL) {
                                    onRow?.invoke(row)
                                    row
                                } else {
                                    // Adult verdicts must not gate the
                                    // first paint: AniList/Jikan lookups
                                    // can take tens of seconds per row.
                                    // Give cached/fast verdicts a short
                                    // bounded window; past it, publish
                                    // with explicit-tag + persisted
                                    // verdicts applied (the same unknown-
                                    // visible rule as library entries)
                                    // and merge the finished verdicts in
                                    // the background, dropping any proven
                                    // explicit entry without moving the
                                    // survivors (stableAppend).
                                    val verdictJob =
                                        screenModelScope.async(Dispatchers.IO) {
                                            resolvePopularRowVerdicts(row, verdictSemaphore)
                                        }
                                    val resolved =
                                        try {
                                            withTimeoutOrNull(
                                                VERDICT_PUBLISH_WAIT_MS,
                                            ) { verdictJob.await() }
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (_: Exception) {
                                            null
                                        }
                                    if (resolved != null) {
                                        onRow?.invoke(resolved)
                                        resolved
                                    } else {
                                        val seeded = seedPersistedAdultKeys(row)
                                        onRow?.invoke(seeded)
                                        screenModelScope.launchIO {
                                            val late =
                                                runCatching { verdictJob.await() }
                                                    .getOrNull() ?: return@launchIO
                                            mergeLateVerdicts(late, generation)
                                        }
                                        seeded
                                    }
                                }
                            }
                    }
                }
                finishJobs.awaitAll().filterNotNull()
            }
        // Per-entry conf-3 adult resolution, the same exact
        // pass library entries get: source-level gating alone
        // would let a conf-3 adult title from a SAFE source
        // ride the popular fallback below ALL. Verdicts ride
        // on the retained rows ([PopularRow.adultKeys]) and
        // every publish re-derives, so a tier change drops or
        // restores entries without a refetch. Unknown entries
        // (Failure, sub-conf-3) stay, the same documented
        // exception library entries get. The pass is bounded:
        // at most ten rows of [POPULAR_ROW_SIZE] entries,
        // four lookups at a time, and it runs only on this
        // trending-empty fallback path.
        val resolvedRows = rows
        // Re-check after the fetch: a tier lowered mid-fetch
        // drops rows from sources that are no longer visible.
        // Derivation (source + entry verdicts) is repeated at
        // every publish; this filter only keeps dead rows out
        // of the retained set.
        val freshTier = sourcePreferences.mangaContentTier()
        val freshWarnings = mangaWarnings()
        val freshAnimeWarnings = animeWarnings()
        return resolvedRows.filter { row ->
            visiblePopularRow(row, freshTier, freshWarnings, freshAnimeWarnings) != null
        }
    }

    /**
     * Resolves conf-3 adult verdicts for popular-fallback
     * entries and stamps each row with [PopularRow.adultKeys],
     * [PopularRow.unresolvedKeys], and the identity fingerprint
     * each stamp was made under. Exact metadata only, entry
     * source id + URL passed for the rank-2 identity proof —
     * the same lookup library resolution uses, with the same
     * settlement rules: a conf-3 Success or a NoMatch settles
     * (and persists) the verdict, a sub-conf-3 Success settles
     * the attempt while retaining a landed adult key, and a
     * Failure leaves the entry unresolved with its retained
     * verdict (seeded from the persisted store, fail closed)
     * so connectivity recovery and pull-refresh re-resolve it
     * instead of leaving a proven-adult entry visible below
     * ALL for the session. Entries already settled under their
     * current fingerprint are skipped, so a retry pass costs
     * only the entries that still need it. Every verdict write
     * re-checks the fingerprint: a manual match confirmed
     * mid-lookup changes the proof key, and the stale verdict
     * must not land.
     */
    private suspend fun resolvePopularAdultVerdicts(rows: List<PopularRow>): List<PopularRow> {
        if (rows.isEmpty()) return rows
        val semaphore = Semaphore(POPULAR_ADULT_PARALLELISM)
        return supervisorScope {
            rows
                .map { row ->
                    async { resolvePopularRowVerdicts(row, semaphore) }
                }.awaitAll()
        }
    }

    /** One popular entry's resolution inputs. */
    private data class PopularEntryRef(
        val key: String,
        val fingerprint: String,
        val isAnime: Boolean,
        val title: String,
        val anilistId: Long?,
        val sourceId: Long,
        val url: String,
        val genres: List<String>?,
    )

    private fun popularEntryRefs(row: PopularRow): List<PopularEntryRef> =
        row.mangaEntries.map { manga ->
            PopularEntryRef(
                key = "manga-${manga.id}",
                fingerprint =
                    identityFingerprint(
                        manga.anilistId,
                        manga.title,
                        false,
                        manga.source,
                        manga.url,
                    ),
                isAnime = false,
                title = manga.title,
                anilistId = manga.anilistId,
                sourceId = manga.source,
                url = manga.url,
                genres = manga.genre,
            )
        } +
            row.animeEntries.map { anime ->
                PopularEntryRef(
                    key = "anime-${anime.id}",
                    fingerprint =
                        identityFingerprint(
                            anime.anilistId,
                            anime.title,
                            true,
                            anime.source,
                            anime.url,
                        ),
                    isAnime = true,
                    title = anime.title,
                    anilistId = anime.anilistId,
                    sourceId = anime.source,
                    url = anime.url,
                    genres = anime.genre,
                )
            }

    /**
     * Row with only the persisted proven-adult verdicts applied
     * (no network): the early-publish form used while fresh
     * verdicts finish in the background.
     */
    private fun seedPersistedAdultKeys(row: PopularRow): PopularRow {
        val adultKeys = row.adultKeys.toMutableSet()
        popularEntryRefs(row).forEach { ref ->
            val persisted =
                try {
                    workMetadataService.persistedAdultVerdict(
                        ref.isAnime,
                        ref.sourceId,
                        ref.url,
                        ref.fingerprint,
                    )
                } catch (_: Exception) {
                    false
                }
            if (persisted) adultKeys.add(ref.key)
        }
        return if (adultKeys == row.adultKeys) row else row.copy(adultKeys = adultKeys)
    }

    private suspend fun resolvePopularRowVerdicts(
        row: PopularRow,
        semaphore: Semaphore,
    ): PopularRow {
        val refs = popularEntryRefs(row)
        val needing =
            refs.filter { ref ->
                ref.key in row.unresolvedKeys ||
                    row.adultFingerprints[ref.key] != ref.fingerprint
            }
        if (needing.isEmpty()) return row
        val adultKeys = row.adultKeys.toMutableSet()
        val unresolvedKeys = row.unresolvedKeys.toMutableSet()
        val fingerprints = row.adultFingerprints.toMutableMap()
        // Seed retained verdicts from the persisted store
        // before any lookup settles, so a proven-adult entry
        // stays hidden through an offline retry window.
        needing.forEach { ref ->
            val persisted =
                try {
                    workMetadataService.persistedAdultVerdict(
                        ref.isAnime,
                        ref.sourceId,
                        ref.url,
                        ref.fingerprint,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    false
                }
            if (persisted) adultKeys.add(ref.key)
        }
        val outcomes =
            supervisorScope {
                needing
                    .map { ref ->
                        async {
                            semaphore.withPermit {
                                val result =
                                    try {
                                        workMetadataService.getMetadataResult(
                                            title = ref.title,
                                            isAnime = ref.isAnime,
                                            anilistId = ref.anilistId,
                                            entrySourceId = ref.sourceId,
                                            entryUrl = ref.url,
                                        )
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                        WorkMetadataService.MetadataResult.Failure()
                                    }
                                ref to result
                            }
                        }
                    }.awaitAll()
            }
        outcomes.forEach { (ref, result) ->
            // Drift check: the proof key may have moved while
            // the lookup ran (manual match confirmed on the
            // entry page). A verdict for the old fingerprint
            // never lands; the entry stays unresolved under
            // its current fingerprint for the next pass.
            val currentFingerprint =
                identityFingerprint(
                    ref.anilistId,
                    ref.title,
                    ref.isAnime,
                    ref.sourceId,
                    ref.url,
                )
            if (currentFingerprint != ref.fingerprint) {
                fingerprints[ref.key] = currentFingerprint
                unresolvedKeys.add(ref.key)
                return@forEach
            }
            when (result) {
                is WorkMetadataService.MetadataResult.Success -> {
                    val metadata = result.metadata
                    fingerprints[ref.key] = ref.fingerprint
                    unresolvedKeys.remove(ref.key)
                    if (metadata.matchConfidence == 3) {
                        // Explicit-only verdict: mature/18+ alone
                        // never stamps the entry hidden.
                        val explicit =
                            explicitVerdict(
                                entryGenres = ref.genres,
                                metadata = metadata,
                                sourceId = ref.sourceId,
                                isAnime = ref.isAnime,
                            )
                        if (explicit) {
                            adultKeys.add(ref.key)
                        } else {
                            adultKeys.remove(ref.key)
                        }
                        recordSettledVerdict(
                            ref.isAnime,
                            ref.sourceId,
                            ref.url,
                            ref.fingerprint,
                            explicit,
                        )
                    }
                    // Sub-conf-3: attempt settles, retained
                    // adult key stays (fail closed).
                }

                is WorkMetadataService.MetadataResult.NoMatch -> {
                    fingerprints[ref.key] = ref.fingerprint
                    unresolvedKeys.remove(ref.key)
                    adultKeys.remove(ref.key)
                    recordSettledVerdict(
                        ref.isAnime,
                        ref.sourceId,
                        ref.url,
                        ref.fingerprint,
                        null,
                    )
                }

                is WorkMetadataService.MetadataResult.Failure -> {
                    fingerprints[ref.key] = ref.fingerprint
                    unresolvedKeys.add(ref.key)
                }
            }
        }
        // Drop stamps for entries no longer on the row.
        val currentKeys = refs.map { it.key }.toSet()
        return row.copy(
            adultKeys = adultKeys.intersect(currentKeys),
            unresolvedKeys = unresolvedKeys.intersect(currentKeys),
            adultFingerprints = fingerprints.filterKeys { it in currentKeys },
        )
    }

    /**
     * Re-resolves popular-fallback entries whose adult lookup
     * failed (or whose identity drifted since their stamp) on
     * the retained rows, then republishes through the normal
     * per-publish re-derivation. Called on connectivity
     * recovery and pull-refresh: trending empty plus lookups
     * failing in an outage must still hide a conf-3 adult
     * popular entry unaided once AniList recovers. With
     * [allowFetchWhenEmpty], an explicit retry with no retained
     * rows at all (the source fetch itself failed offline)
     * refetches the fallback instead of resolving nothing.
     */
    private fun retryPopularAdultResolution(allowFetchWhenEmpty: Boolean) {
        screenModelScope.launchIO {
            val snapshot = rawPopularRows
            if (snapshot.isEmpty()) {
                val current = state.value
                if (allowFetchWhenEmpty &&
                    current.trending.isEmpty() &&
                    current.hasLoadedOnce &&
                    refreshJob?.isActive != true
                ) {
                    fetchPopularRows(forceRestart = true)
                }
                return@launchIO
            }
            val resolved = resolvePopularAdultVerdicts(snapshot)
            // Merge into the rows retained right now: a fetch
            // may have published fresher rows while this pass
            // ran, and a verdict adopts only where the current
            // entry still carries the fingerprint it was
            // stamped under.
            synchronized(popularPublishLock) {
                val merged =
                    rawPopularRows.map { current ->
                        val match =
                            resolved.firstOrNull {
                                it.sourceId == current.sourceId &&
                                    it.isAnime == current.isAnime &&
                                    it.feed == current.feed
                            } ?: return@map current
                        mergePopularVerdicts(current, match)
                    }
                if (merged == rawPopularRows) return@launchIO
                rawPopularRows = merged
            }
            refilterRowsForVisibilityChange(restartPopular = false)
        }
    }

    private fun mergePopularVerdicts(
        current: PopularRow,
        resolved: PopularRow,
    ): PopularRow {
        val adultKeys = current.adultKeys.toMutableSet()
        val unresolvedKeys = current.unresolvedKeys.toMutableSet()
        val fingerprints = current.adultFingerprints.toMutableMap()
        popularEntryRefs(current).forEach { ref ->
            val stamped = resolved.adultFingerprints[ref.key] ?: return@forEach
            if (stamped != ref.fingerprint) {
                // The entry drifted since the resolved stamp:
                // keep the retained verdict, mark unresolved
                // under the current fingerprint.
                fingerprints[ref.key] = ref.fingerprint
                unresolvedKeys.add(ref.key)
                return@forEach
            }
            fingerprints[ref.key] = stamped
            if (ref.key in resolved.adultKeys) {
                adultKeys.add(ref.key)
            } else {
                adultKeys.remove(ref.key)
            }
            if (ref.key in resolved.unresolvedKeys) {
                unresolvedKeys.add(ref.key)
            } else {
                unresolvedKeys.remove(ref.key)
            }
        }
        return current.copy(
            adultKeys = adultKeys,
            unresolvedKeys = unresolvedKeys,
            adultFingerprints = fingerprints,
        )
    }

    /** Visibility inputs a popular fetch asks under; compared by the fetch guard. */
    private fun currentPopularGeneration(): PopularVisibilityGeneration =
        PopularVisibilityGeneration(
            tier = sourcePreferences.mangaContentTier(),
            warnings = mangaWarnings(),
            animeWarnings = animeWarnings(),
        )

    @Immutable
    data class PopularRow(
        val sourceId: Long,
        val sourceName: String,
        val isAnime: Boolean,
        val type: WorkType,
        val sourceLang: String = "",
        /** Which catalog feed this row came from (popular or latest). */
        val feed: CatalogFeed = CatalogFeed.POPULAR,
        val mangaEntries: List<Manga>,
        val animeEntries: List<Anime>,
        /**
         * Conf-3 adult entry keys ("manga-<id>" / "anime-<id>")
         * resolved for this row; dropped below ALL at publish
         * time, restored at ALL from the retained raw row.
         */
        val adultKeys: Set<String> = emptySet(),
        /**
         * Entry keys whose adult lookup has not settled for
         * their stamped fingerprint (Failure, or identity
         * drifted since the stamp). Connectivity recovery and
         * pull-refresh re-resolve exactly these entries.
         */
        val unresolvedKeys: Set<String> = emptySet(),
        /** Identity fingerprint each entry stamp was made under, by entry key. */
        val adultFingerprints: Map<String, String> = emptyMap(),
    )

    /** Home catalog feeds fetched per source for the tabbed grid. */
    enum class CatalogFeed { POPULAR, LATEST }

    private data class CatalogCursorKey(
        val sourceId: Long,
        val isAnime: Boolean,
        val feed: CatalogFeed,
    )

    private data class CatalogCursor(
        val nextPage: Int,
        val hasNextPage: Boolean,
    )

    /** One fetched catalog page: the row (null when empty/failed) plus paging state. */
    private data class CatalogPageFetch(
        val row: PopularRow?,
        val hasNextPage: Boolean,
        val nextPage: Int,
    )

    @Immutable
    data class BecauseRow(
        /** Seed entry identity ([UnifiedLibraryLogic.Entry.key]). */
        val seedKey: String,
        /** Seed entry title, for the "Because you read X" label. */
        val seedTitle: String,
        /** Seed identity fingerprint the row was fetched under. */
        val seedFingerprint: String,
        val works: List<TrendingWork>,
    )

    @Immutable
    data class State(
        val isLoading: Boolean = true,
        val loadFailed: Boolean = false,
        /** True after the first refresh completes (success or failure). */
        val hasLoadedOnce: Boolean = false,
        val trending: List<TrendingWork> = emptyList(),
        /** Featured works for the hero, decided once per load. */
        val featured: List<TrendingWork> = emptyList(),
        val continueEntries: List<UnifiedLibraryLogic.Entry> = emptyList(),
        val newChapters: List<UnifiedLibraryLogic.Entry> = emptyList(),
        val becauseRows: List<BecauseRow> = emptyList(),
        val popularRows: List<PopularRow> = emptyList(),
        /**
         * Seed for the catalog's random mixing (For You weighted
         * shuffle + tab mixing): drawn once per app process and
         * redrawn on pull-refresh, in-memory only. Stable across
         * recomposition, pagination appends, and returning from
         * a work detail, so the grid never reshuffles under the
         * user's finger within a session.
         */
        val catalogMixSeed: Long = 0L,
        /** Feed currently appending a page for infinite scroll, if any. */
        val catalogLoadingMoreFeed: CatalogFeed? = null,
        /** Feeds whose sources have no further pages. */
        val catalogExhaustedFeeds: Set<CatalogFeed> = emptySet(),
        /** Asgard Verse picks from the server (see HomeRecommendation.kt). */
        val recommendations: List<HomeRecommendation> = emptyList(),
        /** True once a recommendations fetch settled (success or failure). */
        val recommendationsLoaded: Boolean = false,
        /**
         * Library entries hidden by the content tier below
         * ALL — adult verdict or source warning — counted
         * over the whole library (see [hiddenByTierCount]).
         * Drives Home's hidden-titles note; the UI shows it
         * whenever it is positive, on the content branch and
         * an empty Home alike.
         */
        val hiddenByTierCount: Int = 0,
        /**
         * True while some library entry's adult resolution is
         * unsettled behind a suppressing verdict: an
         * outstanding Failure with its retry pending, or a
         * drift re-resolution holding a retained verdict (see
         * [HomeScreenModel.adultResolutionFailing]). Online
         * with AniList down, retained verdicts keep hiding
         * entries while fresh lookups fail; this flag drives
         * Home's retry tick so an AniList recovery heals
         * without user action. It no longer gates the
         * hidden-titles note, which shows whenever the
         * count is positive.
         */
        val adultResolutionFailing: Boolean = false,
    ) {
        /**
         * True when Home renders at least one row. Computed from the
         * exact lists the UI renders (hero needs [featured] or a
         * continue entry; popular rows render when trending is
         * empty), so it can never disagree with what is on screen.
         */
        val hasAnyContent: Boolean
            get() =
                continueEntries.isNotEmpty() ||
                    trending.isNotEmpty() ||
                    newChapters.isNotEmpty() ||
                    becauseRows.isNotEmpty() ||
                    popularRows.isNotEmpty()
    }

    /** Visibility generation a popular fetch asked under (fetch guard). */
    @Immutable
    private data class PopularVisibilityGeneration(
        val tier: MangaContentTier,
        val warnings: Map<Long, MangaContentWarning>,
        val animeWarnings: Map<Long, MangaContentWarning>,
    )

    /** Installed-extension visibility inputs; compared to skip no-op emissions. */
    @Immutable
    private data class ExtensionVisibility(
        val warnings: Map<Long, MangaContentWarning>,
        val animeWarnings: Map<Long, MangaContentWarning>,
        val mangaReady: Boolean,
        val animeReady: Boolean,
    )

    /** Everything known-adult filtering needs, snapshotted at write time. */
    @Immutable
    private data class EntryVisibility(
        val tier: MangaContentTier,
        val warnings: Map<Long, MangaContentWarning>,
        val animeWarnings: Map<Long, MangaContentWarning>,
        val mangaReady: Boolean,
        val animeReady: Boolean,
        val adult: Map<String, Boolean>,
    )

    private companion object {
        /**
         * One random catalog seed per app process. Companion
         * init runs on first model creation after process
         * start; nothing is persisted, so a fresh app entry
         * always reshuffles For You.
         */
        val processCatalogSeed: Long = kotlin.random.Random.nextLong()

        const val POPULAR_TIMEOUT_MS = 6_000L
        const val POPULAR_PAGE2_TIMEOUT_MS = 4_000L
        const val POPULAR_ROW_SIZE = 15
        const val CATALOG_PAGE_SIZE = 30
        const val RECOMMENDATIONS_TIMEOUT_MS = 8_000L
        const val FEATURED_COUNT = 5

        /** Concurrent popular-entry adult lookups. */
        const val POPULAR_ADULT_PARALLELISM = 8

        /** Concurrent catalog source page fetches (all sources asked). */
        const val CATALOG_FETCH_PARALLELISM = 8

        /** Max time adult verdicts may delay a row's first publish. */
        const val VERDICT_PUBLISH_WAIT_MS = 900L

        /** Bounded wait for extension managers before catalog filtering. */
        const val EXTENSION_READY_TIMEOUT_MS = 3_000L

        /** Skip a failed adult-resolution fingerprint this long. */
        const val ADULT_RETRY_COOLDOWN_MS = 60_000L

        /** Skip a failed Because seed set this long on passive triggers. */
        const val BECAUSE_RETRY_COOLDOWN_MS = 60_000L
    }
}
