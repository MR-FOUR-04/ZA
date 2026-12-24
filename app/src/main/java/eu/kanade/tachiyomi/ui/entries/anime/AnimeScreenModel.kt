package eu.kanade.tachiyomi.ui.entries.anime

import android.content.Context
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Immutable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.flowWithLifecycle
import aniyomi.core.common.torrent.TorrentPreferences
import aniyomi.core.common.torrent.TorrentServerUtils
import aniyomi.domain.anime.SeasonAnime
import aniyomi.domain.anime.SeasonDisplayMode
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.core.util.addOrRemove
import eu.kanade.core.util.insertSeparators
import eu.kanade.domain.entries.anime.interactor.SetAnimeViewerFlags
import eu.kanade.domain.entries.anime.interactor.SyncRelatedAnimeWithSource
import eu.kanade.domain.entries.anime.interactor.UpdateAnime
import eu.kanade.domain.entries.anime.model.downloadedFilter
import eu.kanade.domain.entries.anime.model.seasonDownloadedFilter
import eu.kanade.domain.items.episode.interactor.SetSeenStatus
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.track.anime.interactor.AddAnimeTracks
import eu.kanade.domain.track.anime.interactor.RefreshAnimeTracks
import eu.kanade.domain.track.anime.interactor.TrackEpisode
import eu.kanade.domain.track.model.AutoTrackState
import eu.kanade.domain.track.service.TrackPreferences
import eu.kanade.presentation.entries.DownloadAction
import eu.kanade.presentation.entries.anime.components.EpisodeDownloadAction
import eu.kanade.presentation.util.formattedMessage
import eu.kanade.presentation.work.WorkItemsFetchError
import eu.kanade.presentation.work.classifyWorkItemsFetchError
import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.animesource.UnmeteredSource
import eu.kanade.tachiyomi.animesource.model.FetchType
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.data.backend.VerseAuthManager
import eu.kanade.tachiyomi.data.backend.VerseRateResult
import eu.kanade.tachiyomi.data.backend.VerseSocialRepository
import eu.kanade.tachiyomi.data.backend.VerseWorkRatingState
import eu.kanade.tachiyomi.data.download.anime.AnimeDownloadCache
import eu.kanade.tachiyomi.data.download.anime.AnimeDownloadManager
import eu.kanade.tachiyomi.data.download.anime.model.AnimeDownload
import eu.kanade.tachiyomi.data.torrent.service.TorrentServerService
import eu.kanade.tachiyomi.data.track.EnhancedAnimeTracker
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.source.anime.isSourceForTorrents
import eu.kanade.tachiyomi.ui.entries.anime.track.AnimeTrackItem
import eu.kanade.tachiyomi.ui.player.settings.GesturePreferences
import eu.kanade.tachiyomi.ui.player.settings.PlayerPreferences
import eu.kanade.tachiyomi.util.AniChartApi
import eu.kanade.tachiyomi.util.episode.getNextUnseen
import eu.kanade.tachiyomi.util.removeCovers
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import logcat.LogPriority
import mihon.domain.items.episode.interactor.FilterEpisodesForDownload
import mihon.domain.source.interactor.UpdateAnimeFromRemote
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.preference.CheckboxState
import tachiyomi.core.common.preference.TriState
import tachiyomi.core.common.preference.mapAsCheckboxState
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.lang.launchNonCancellable
import tachiyomi.core.common.util.lang.withUIContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.backend.model.VerseListResponse
import tachiyomi.domain.category.anime.interactor.GetAnimeCategories
import tachiyomi.domain.category.anime.interactor.SetAnimeCategories
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.entries.anime.interactor.GetAnimeWithEpisodesAndSeasons
import tachiyomi.domain.entries.anime.interactor.GetDuplicateLibraryAnime
import tachiyomi.domain.entries.anime.interactor.GetRelatedAnime
import tachiyomi.domain.entries.anime.interactor.SetAnimeEpisodeFlags
import tachiyomi.domain.entries.anime.interactor.SetAnimeSeasonFlags
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.entries.anime.model.AnimeRelationGroup
import tachiyomi.domain.entries.anime.model.NoSeasonsException
import tachiyomi.domain.entries.anime.repository.AnimeRepository
import tachiyomi.domain.entries.applyFilter
import tachiyomi.domain.items.episode.interactor.GetEpisodesByAnimeId
import tachiyomi.domain.items.episode.interactor.SetAnimeDefaultEpisodeFlags
import tachiyomi.domain.items.episode.interactor.UpdateEpisode
import tachiyomi.domain.items.episode.model.Episode
import tachiyomi.domain.items.episode.model.EpisodeUpdate
import tachiyomi.domain.items.episode.model.NoEpisodesException
import tachiyomi.domain.items.episode.service.calculateEpisodeGap
import tachiyomi.domain.items.episode.service.getEpisodeSort
import tachiyomi.domain.items.season.interactor.SetAnimeDefaultSeasonFlags
import tachiyomi.domain.items.season.service.getSeasonSortComparator
import tachiyomi.domain.items.season.service.seasonSortAlphabetically
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.source.anime.service.AnimeSourceManager
import tachiyomi.domain.track.anime.interactor.GetAnimeTracks
import tachiyomi.domain.work.model.WorkMatchCandidate
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_add
import tachiyomi.i18n.action_delete
import tachiyomi.i18n.action_ok
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.i18n.aniyomi.confirm_tracker_update_anime
import tachiyomi.i18n.aniyomi.delete_downloads_for_anime
import tachiyomi.i18n.aniyomi.episode_settings_updated
import tachiyomi.i18n.aniyomi.season_settings_updated
import tachiyomi.i18n.aniyomi.snack_add_to_anime_library
import tachiyomi.i18n.aniyomi.trackers_updated_summary_anime
import tachiyomi.i18n.track_error
import tachiyomi.i18n.verse_added_to_list
import tachiyomi.i18n.verse_work_list_failed
import tachiyomi.i18n.verse_work_rating_failed
import tachiyomi.source.local.entries.anime.isLocal
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.Calendar
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.floor

class AnimeScreenModel(
    private val context: Context,
    private val lifecycle: Lifecycle,
    private val animeId: Long,
    private val isFromSource: Boolean,
    private val downloadPreferences: DownloadPreferences = Injekt.get(),
    private val libraryPreferences: LibraryPreferences = Injekt.get(),
    private val trackPreferences: TrackPreferences = Injekt.get(),
    internal val playerPreferences: PlayerPreferences = Injekt.get(),
    internal val gesturePreferences: GesturePreferences = Injekt.get(),
    private val torrentPreferences: TorrentPreferences = Injekt.get(),
    private val sourcePreferences: SourcePreferences = Injekt.get(),
    private val trackerManager: TrackerManager = Injekt.get(),
    private val trackEpisode: TrackEpisode = Injekt.get(),
    private val sourceManager: AnimeSourceManager = Injekt.get(),
    private val downloadManager: AnimeDownloadManager = Injekt.get(),
    private val downloadCache: AnimeDownloadCache = Injekt.get(),
    private val getAnimeAndEpisodesAndSeasons: GetAnimeWithEpisodesAndSeasons = Injekt.get(),
    private val getDuplicateLibraryAnime: GetDuplicateLibraryAnime = Injekt.get(),
    private val setAnimeEpisodeFlags: SetAnimeEpisodeFlags = Injekt.get(),
    private val setAnimeDefaultEpisodeFlags: SetAnimeDefaultEpisodeFlags = Injekt.get(),
    private val setAnimeSeasonFlags: SetAnimeSeasonFlags = Injekt.get(),
    private val setAnimeDefaultSeasonFlags: SetAnimeDefaultSeasonFlags = Injekt.get(),
    private val getRelatedAnime: GetRelatedAnime = Injekt.get(),
    private val syncRelatedAnimeWithSource: SyncRelatedAnimeWithSource = Injekt.get(),
    private val setSeenStatus: SetSeenStatus = Injekt.get(),
    private val updateEpisode: UpdateEpisode = Injekt.get(),
    private val updateAnime: UpdateAnime = Injekt.get(),
    private val getCategories: GetAnimeCategories = Injekt.get(),
    private val getTracks: GetAnimeTracks = Injekt.get(),
    private val addTracks: AddAnimeTracks = Injekt.get(),
    private val setAnimeCategories: SetAnimeCategories = Injekt.get(),
    private val animeRepository: AnimeRepository = Injekt.get(),
    private val getEpisodesByAnimeId: GetEpisodesByAnimeId = Injekt.get(),
    private val filterEpisodesForDownload: FilterEpisodesForDownload = Injekt.get(),
    private val workMetadataService: eu.kanade.tachiyomi.data.metadata.WorkMetadataService = Injekt.get(),
    private val verseSocialRepository: VerseSocialRepository = Injekt.get(),
    private val verseAuthManager: VerseAuthManager = Injekt.get(),
    private val updateAnimeFromRemote: UpdateAnimeFromRemote = Injekt.get(),
    private val torrentServerUtils: TorrentServerUtils = Injekt.get(),
    internal val setAnimeViewerFlags: SetAnimeViewerFlags = Injekt.get(),
    val snackbarHostState: SnackbarHostState = SnackbarHostState(),
) : StateScreenModel<AnimeScreenModel.State>(State.Loading) {

    private val successState: State.Success?
        get() = state.value as? State.Success

    val anime: Anime?
        get() = successState?.anime

    val source: AnimeSource?
        get() = successState?.source

    private val isFavorited: Boolean
        get() = anime?.favorite ?: false

    private val processedEpisodes: List<EpisodeList.Item>?
        get() = successState?.processedEpisodes

    val episodeSwipeStartAction = libraryPreferences.swipeEpisodeEndAction().get()
    val episodeSwipeEndAction = libraryPreferences.swipeEpisodeStartAction().get()
    var autoTrackState = trackPreferences.autoUpdateTrackOnMarkRead().get()

    val showNextEpisodeAirTime = trackPreferences.showNextEpisodeAiringTime().get()
    val alwaysUseExternalPlayer = playerPreferences.alwaysUseExternalPlayer().get()
    val useExternalDownloader = downloadPreferences.useExternalDownloader().get()

    val relatedAnimeDisplayMode = sourcePreferences.sourceDisplayMode().get()

    val isUpdateIntervalEnabled =
        LibraryPreferences.ENTRY_OUTSIDE_RELEASE_PERIOD in libraryPreferences.autoUpdateItemRestrictions().get()

    private val selectedPositions: Array<Int> = arrayOf(-1, -1) // first and last selected index in list
    private val selectedEpisodeIds: HashSet<Long> = HashSet()

    /**
     * Identity-resolution discipline: every [loadWorkMetadata]
     * call takes the next generation, and only the latest
     * generation may publish metadata, key ratings, or write the
     * stored AniList id. [workMetadataMutex] serializes a load's
     * publish/persist phases against a manual-match confirm's
     * entry write, so a load that started before the confirm can
     * never persist its stale id over the user's pick.
     */
    private val workMetadataGeneration = AtomicInteger(0)
    private val workMetadataMutex = Mutex()

    /**
     * Rating-tap discipline: [ratingTapCounter] increments
     * synchronously per tap, and only the latest tap's
     * completion may paint or roll back the rating state —
     * the repository sequence (claimed at the same moment)
     * makes the server write last-tapped-wins, this counter
     * makes the UI application last-tapped-wins.
     * [ratingBaseline] is the last server-confirmed rating
     * state for [ratingBaselineIdentity]: a superseded write
     * that still landed advances it, so the latest tap's
     * failure rolls back to what the server holds, never to
     * a superseded tap's optimistic snapshot. Taps run on
     * the UI thread and completions on IO, so the baseline
     * pair is guarded by [ratingBaselineLock].
     * [ratingBaselineTap] is the tap counter value whose
     * outcome [ratingBaseline] reflects: a completion only
     * advances the baseline when its tap is at least that
     * new — or when its repository sequence is newer than
     * the baseline watermark, the case a claim re-key
     * creates by stamping the tap watermark past an
     * in-flight older tap whose landing the baseline has
     * not absorbed — so an older tap's late landing (its
     * refetch now runs outside the repository mutex) can
     * never regress the baseline past a newer tap's
     * confirmed state, and a landing the baseline has
     * not absorbed still reaches it.
     * [ratingBaselineSequence] is the repository sequence
     * watermark the baseline reflects: every handler
     * paint snapshot carries the watermark it was read
     * under and re-reads it inside its paint update,
     * because a baseline advance needs no claim — the
     * counter gates cannot see it — so a snapshot
     * taken before another handler's landing would
     * otherwise paint the pre-landing score over it.
     * [ratingFailedTap] is the latest tap that settled as
     * Failed: a landed older tap can still be refetching
     * when a newer tap fails, so the Failed handler first
     * applies the landed snapshot the repository recorded
     * at PUT time, and a landed completion arriving after
     * that failure repaints the baseline it just advanced
     * instead of leaving the rollback's stale paint up.
     * [ratingBaselineAccountId] keys the baseline to the
     * account it was confirmed for: an account swap
     * without a reload must never roll the new account's
     * failed tap back to the previous account's score.
     * A fetch seeds the baseline only across a clean
     * window (no tap claimed, settled, or in flight, same
     * account throughout — see the repository fetch
     * guard), because the fetched score reads the local
     * store, which holds an in-flight tap's write-ahead.
     * [ratingCancelledTap] is the latest tap whose write
     * never started (its job was cancelled before rate()
     * was entered): the baseline is truth for it like a
     * failure, minus the toast, so an older tap's landing
     * repaints the baseline past it and the terminal
     * settlement repaints confirmed truth.
     * [ratingPendingFailureToastTap] with
     * [ratingPendingFailureToastIdentity] is a failed
     * tap whose toast a paint window suppressed: the
     * keying-null window (its handler ran after a
     * flip-back publish cleared the keying but before
     * the persist re-keyed), or the skeleton wedge
     * window (a double identity flip rekeyed this work
     * to skeleton while another work's tap had
     * superseded the global counter, so the handler's
     * paint gate stayed shut). The next truth paint
     * for that same identity replays it once. The
     * marker is keyed to the tap's identity, so a
     * paint for another work neither fires nor clears
     * it; only a matching replay, a newer tap claim
     * (which supersedes the pending feedback), or an
     * account change (the failure is the previous
     * account's and must never surface under the new
     * one) clears it. An identity flip alone never
     * clears it: the failure still earns its toast
     * when its work returns to screen.
     * [ratingPendingFailureToastCounterAtSet] is the
     * global tap counter when the marker was recorded:
     * a claim moves the counter and clears the marker
     * under the same lock, so a replay only fires
     * while the counter still equals it — for the
     * keying-null marker that is the failed tap's own
     * counter, for the wedge marker the superseding
     * counter it was recorded under.
     * [ratingPendingFailureToastAccountId] is the
     * account the failed write targeted: the replay
     * fires only while that account is still signed
     * in.
     */
    private val ratingTapCounter = AtomicInteger(0)
    private val ratingBaselineLock = Any()
    private var ratingBaselineIdentity: Long? = null
    private var ratingBaselineAccountId: String? = null
    private var ratingBaseline: VerseWorkRatingState? = null
    private var ratingBaselineTap: Int = 0
    private var ratingBaselineSequence: Long = 0L
    private var ratingFailedTap: Int = 0
    private var ratingCancelledTap: Int = 0
    private var ratingPendingFailureToastTap: Int = 0
    private var ratingPendingFailureToastIdentity: Long? = null
    private var ratingPendingFailureToastCounterAtSet: Int = 0
    private var ratingPendingFailureToastAccountId: String? = null

    internal var isFromChangeCategory: Boolean = false

    internal val autoOpenTrack: Boolean
        get() = successState?.hasLoggedInTrackers == true && trackPreferences.trackOnAddingToLibrary().get()

    /**
     * Helper function to update the UI state only if it's currently in success state
     */
    private inline fun updateSuccessState(func: (State.Success) -> State.Success) {
        mutableState.update {
            when (it) {
                State.Loading -> it
                is State.Success -> func(it)
            }
        }
    }

    init {
        // An account change re-runs the social load: ratings
        // are per-account, so a swap without a reload would
        // leave the previous account's score and sign-in
        // state on screen. The reload's fetch guard keeps
        // any in-flight tap's outcome authoritative.
        screenModelScope.launchIO {
            var lastAccountId = verseAuthManager.currentUser?.id
            verseAuthManager.state
                .flowWithLifecycle(lifecycle)
                .collectLatest {
                    val accountId = verseAuthManager.currentUser?.id
                    if (accountId != lastAccountId) {
                        lastAccountId = accountId
                        // A pending failure toast is the
                        // previous account's feedback: clear
                        // it before the reload so it can
                        // never fire under the new account.
                        // The clear keys on the marker's own
                        // account against the live account,
                        // re-read inside the lock: this
                        // collector segment can run after a
                        // handler already recorded a marker
                        // for the new account, and a stale
                        // segment from an earlier swap must
                        // not clear a marker whose account
                        // is live again after a swap back.
                        synchronized(ratingBaselineLock) {
                            if (ratingPendingFailureToastAccountId != verseAuthManager.currentUser?.id) {
                                ratingPendingFailureToastTap = 0
                                ratingPendingFailureToastIdentity = null
                                ratingPendingFailureToastCounterAtSet = 0
                                ratingPendingFailureToastAccountId = null
                            }
                        }
                        loadWorkMetadata()
                    }
                }
        }

        screenModelScope.launchIO {
            combine(
                getAnimeAndEpisodesAndSeasons.subscribe(animeId).distinctUntilChanged(),
                downloadCache.changes,
                downloadManager.queueState,
            ) { animeAndEpisodesAndSeasons, _, _ -> animeAndEpisodesAndSeasons }
                .flowWithLifecycle(lifecycle)
                .collectLatest { (anime, episodes, seasons) ->
                    updateSuccessState {
                        it.copy(
                            anime = anime,
                            episodes = episodes.toEpisodeListItems(anime),
                            seasons = seasons.toAnimeSeasonItems(),
                        )
                    }
                }
        }

        observeDownloads()
        loadWorkMetadata()

        screenModelScope.launchIO {
            val anime = getAnimeAndEpisodesAndSeasons.awaitAnime(animeId)
            val source = sourceManager.getOrStub(anime.source)

            val episodes = if (anime.fetchType == FetchType.Seasons) {
                emptyList()
            } else {
                getAnimeAndEpisodesAndSeasons.awaitEpisodes(animeId)
                    .toEpisodeListItems(anime)
            }

            val seasons = if (anime.fetchType == FetchType.Episodes) {
                emptyList()
            } else {
                getAnimeAndEpisodesAndSeasons.awaitSeasons(animeId)
                    .toAnimeSeasonItems()
            }

            if (!anime.favorite) {
                setAnimeDefaultEpisodeFlags.await(anime)
                setAnimeDefaultSeasonFlags.await(anime)
            }

            val needRefreshInfo = !anime.initialized
            val needRefreshEpisode = episodes.isEmpty() && anime.fetchType == FetchType.Episodes
            val needRefreshSeason = seasons.isEmpty() && anime.fetchType == FetchType.Seasons
            // A cached list was never refreshed on re-entry, so a
            // newly released episode simply never appeared.
            // Refresh in the background (list stays visible),
            // throttled per work so reopening does not hammer
            // the source.
            val staleRefresh = !needRefreshEpisode && !needRefreshSeason && claimAutoRefresh(animeId)
            val staleRefreshEpisode = staleRefresh && anime.fetchType == FetchType.Episodes
            val staleRefreshSeason = staleRefresh && anime.fetchType == FetchType.Seasons

            // Show what we have earlier
            mutableState.update {
                State.Success(
                    anime = anime,
                    source = source,
                    isFromSource = isFromSource,
                    episodes = episodes,
                    seasons = seasons,
                    isRefreshingData = needRefreshInfo || needRefreshEpisode || needRefreshSeason || staleRefresh,
                    dialog = null,
                )
            }
            // Start observe tracking since it only needs animeId
            observeTrackers()

            observeRelatedAnime()
            syncRelatedAnime()

            // Fetch info-episodes when needed
            if ((needRefreshInfo || needRefreshEpisode || needRefreshSeason || staleRefresh) &&
                screenModelScope.isActive
            ) {
                fetchAllFromSource(
                    manualFetch = false,
                    fetchDetails = needRefreshInfo,
                    fetchEpisodes = needRefreshEpisode || staleRefreshEpisode,
                    fetchSeasons = needRefreshSeason || staleRefreshSeason,
                )
            }

            // Initial loading finished
            updateSuccessState { it.copy(isRefreshingData = false) }
        }
    }

    fun fetchAllFromSource(manualFetch: Boolean = true) {
        screenModelScope.launch {
            updateSuccessState { it.copy(isRefreshingData = true) }
            fetchAllFromSource(
                manualFetch = manualFetch,
                fetchDetails = true,
                fetchEpisodes = true,
                fetchSeasons = true,
            )
            updateSuccessState { it.copy(isRefreshingData = false) }
            successState?.let { updateAiringTime(it.anime, it.trackItems, manualFetch) }
        }
        // Pull-to-refresh also re-runs identity resolution, so a
        // metadata failure recovers without leaving the page.
        // The fetch re-runs it again after its details write
        // lands, in case the source renamed the entry.
        loadWorkMetadata()
    }

    private suspend fun fetchAllFromSource(
        manualFetch: Boolean,
        fetchDetails: Boolean,
        fetchEpisodes: Boolean,
        fetchSeasons: Boolean,
    ) {
        val state = successState ?: return

        startTorrentServer(state.source)

        if (fetchDetails) {
            syncRelatedAnime(forceRefresh = true)
        }

        try {
            withUIContext {
                when (state.anime.fetchType) {
                    FetchType.Episodes -> {
                        val update = updateAnimeFromRemote.awaitEpisodesUpdate(
                            source = state.source,
                            anime = state.anime,
                            fetchDetails = fetchDetails,
                            fetchEpisodes = fetchEpisodes,
                            manualFetch = manualFetch,
                        )
                            .getOrThrow()

                        if (manualFetch) {
                            downloadNewEpisodes(update.newEpisodes)
                        }
                    }

                    FetchType.Seasons -> {
                        val update = updateAnimeFromRemote.awaitSeasonsUpdate(
                            source = state.source,
                            anime = state.anime,
                            fetchDetails = fetchDetails,
                            fetchSeasons = fetchSeasons,
                            manualFetch = manualFetch,
                        )
                            .getOrThrow()

                        if (libraryPreferences.updateSeasonOnRefresh().get()) {
                            fetchEpisodesFromSeasons(update.newSeasons, manualFetch)
                        }
                    }
                }
            }
            updateSuccessState { it.copy(itemsFetchError = null) }
            if (fetchDetails) {
                // The details write may have renamed the entry:
                // re-resolve identity against the written title
                // now, instead of leaving the page on a verdict
                // reached for the pre-fetch title. The load that
                // ran before the fetch can land first and still
                // be outranked by this one — generation
                // discipline makes the extra call safe.
                loadWorkMetadata()
            }
        } catch (_: CancellationException) {
            // ignore
        } catch (e: Exception) {
            if (e !is NoEpisodesException && e !is NoSeasonsException) {
                logcat(LogPriority.ERROR, e)
            }
            // The in-list failure state is the feedback (plain
            // words + retry/verify/other sources); a raw toast
            // over an empty page told the user nothing
            // actionable. A background stale-refresh failure
            // stays silent while a cached list is on screen.
            val listEmpty = successState?.let {
                it.episodes.isEmpty() && it.seasons.isEmpty()
            } ?: true
            if (manualFetch || listEmpty) {
                updateSuccessState {
                    it.copy(itemsFetchError = classifyWorkItemsFetchError(e))
                }
            }
        }
    }
    // Anime info - start

    fun toggleFavorite() {
        toggleFavorite(
            onRemoved = {
                screenModelScope.launch {
                    if (!hasDownloads()) return@launch
                    val result = snackbarHostState.showSnackbar(
                        message = context.stringResource(AYMR.strings.delete_downloads_for_anime),
                        actionLabel = context.stringResource(MR.strings.action_delete),
                        withDismissAction = true,
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        deleteDownloads()
                    }
                }
            },
        )
    }

    /**
     * Update favorite status of anime, (removes / adds) anime (to / from) library.
     */
    fun toggleFavorite(
        onRemoved: () -> Unit,
        checkDuplicate: Boolean = true,
    ) {
        val state = successState ?: return
        screenModelScope.launchIO {
            val anime = state.anime

            if (isFavorited) {
                // Remove from library
                if (updateAnime.awaitUpdateFavorite(anime.id, false)) {
                    // Remove covers and update last modified in db
                    if (anime.removeCovers() != anime) {
                        updateAnime.awaitUpdateCoverLastModified(anime.id)
                    }
                    withUIContext { onRemoved() }
                }
            } else {
                // Add to library
                // First, check if duplicate exists if callback is provided
                if (checkDuplicate) {
                    val duplicate = getDuplicateLibraryAnime.await(anime).getOrNull(0)
                    if (duplicate != null) {
                        updateSuccessState {
                            it.copy(
                                dialog = Dialog.DuplicateAnime(anime, duplicate),
                            )
                        }
                        return@launchIO
                    }
                }

                // Now check if user previously set categories, when available
                val categories = getCategories()
                val defaultCategoryId = libraryPreferences.defaultAnimeCategory().get().toLong()
                val defaultCategory = categories.find { it.id == defaultCategoryId }
                when {
                    // Default category set
                    defaultCategory != null -> {
                        val result = updateAnime.awaitUpdateFavorite(anime.id, true)
                        if (!result) return@launchIO
                        moveAnimeToCategory(defaultCategory)
                    }

                    // Automatic 'Default' or no categories
                    defaultCategoryId == 0L || categories.isEmpty() -> {
                        val result = updateAnime.awaitUpdateFavorite(anime.id, true)
                        if (!result) return@launchIO
                        moveAnimeToCategory(null)
                    }

                    // Choose a category
                    else -> {
                        isFromChangeCategory = true
                        showChangeCategoryDialog()
                    }
                }

                // Finally match with enhanced tracking when available
                addTracks.bindEnhancedTrackers(anime, state.source)
                if (autoOpenTrack) {
                    showTrackDialog()
                }
            }
        }
    }

    fun showChangeCategoryDialog() {
        val anime = successState?.anime ?: return
        screenModelScope.launch {
            val categories = getCategories()
            val selection = getAnimeCategoryIds(anime)
            updateSuccessState { successState ->
                successState.copy(
                    dialog = Dialog.ChangeCategory(
                        anime = anime,
                        initialSelection = categories.mapAsCheckboxState { it.id in selection }.toImmutableList(),
                    ),
                )
            }
        }
    }

    fun showSetAnimeFetchIntervalDialog() {
        val anime = successState?.anime ?: return
        updateSuccessState {
            it.copy(dialog = Dialog.SetAnimeFetchInterval(anime))
        }
    }

    fun setFetchInterval(anime: Anime, interval: Int) {
        screenModelScope.launchIO {
            if (
                updateAnime.awaitUpdateFetchInterval(
                    // Custom intervals are negative
                    anime.copy(fetchInterval = -interval),
                )
            ) {
                val updatedAnime = animeRepository.getAnimeById(anime.id)
                updateSuccessState { it.copy(anime = updatedAnime) }
            }
        }
    }

    /**
     * Returns true if the anime has any downloads.
     */
    private fun hasDownloads(): Boolean {
        val anime = successState?.anime ?: return false
        return downloadManager.getDownloadCount(anime) > 0
    }

    /**
     * Deletes all the downloads for the anime.
     */
    private fun deleteDownloads() {
        val state = successState ?: return
        downloadManager.deleteAnime(state.anime, state.source)
    }

    /**
     * Get user categories.
     *
     * @return List of categories, not including the default category
     */
    suspend fun getCategories(): List<Category> {
        return getCategories.await().filterNot { it.isSystemCategory }
    }

    /**
     * Gets the category id's the anime is in, if the anime is not in a category, returns the default id.
     *
     * @param anime the anime to get categories from.
     * @return Array of category ids the anime is in, if none returns default id
     */
    private suspend fun getAnimeCategoryIds(anime: Anime): List<Long> {
        return getCategories.await(anime.id)
            .map { it.id }
    }

    fun moveAnimeToCategoriesAndAddToLibrary(anime: Anime, categories: List<Long>) {
        moveAnimeToCategory(categories)
        if (anime.favorite) return

        screenModelScope.launchIO {
            updateAnime.awaitUpdateFavorite(anime.id, true)
        }
    }

    /**
     * Move the given anime to categories.
     *
     * @param categories the selected categories.
     */
    private fun moveAnimeToCategories(categories: List<Category>) {
        val categoryIds = categories.map { it.id }
        moveAnimeToCategory(categoryIds)
    }

    private fun moveAnimeToCategory(categoryIds: List<Long>) {
        screenModelScope.launchIO {
            setAnimeCategories.await(animeId, categoryIds)
        }
    }

    /**
     * Move the given anime to the category.
     *
     * @param category the selected category, or null for default category.
     */
    private fun moveAnimeToCategory(category: Category?) {
        moveAnimeToCategories(listOfNotNull(category))
    }

    // Anime info - end

    // Episodes list - start

    /**
     * Resolves franchise metadata (characters + related works) in the
     * background. Failures leave the sections hidden; a confident AniList
     * match is stored on the entry for future opens.
     */
    private fun loadWorkMetadata() {
        // Generation first, before the launch: call order is
        // generation order, so a load started later always
        // outranks one started earlier.
        val generation = workMetadataGeneration.incrementAndGet()
        screenModelScope.launchIO {
            val anime = getAnimeAndEpisodesAndSeasons.awaitAnime(animeId)
            var fingerprint = workMetadataFingerprint(anime)
            val result = workMetadataService.getMetadataResult(
                title = anime.title,
                isAnime = true,
                anilistId = anime.anilistId,
                entrySourceId = anime.source,
                entryUrl = anime.url,
            )
            val metadata = (
                result as? eu.kanade.tachiyomi.data.metadata.WorkMetadataService
                    .MetadataResult.Success
                )?.metadata
            // A stored id the service definitively rejected (by-id
            // title mismatch or 404) is cleared from the entry, or
            // every future open repeats the purge/refetch cycle.
            // Transport failures never reach this branch. The
            // clear itself happens in the publish phase below,
            // under the stale-landing guard.
            val storedIdRejected = when (result) {
                is eu.kanade.tachiyomi.data.metadata.WorkMetadataService.MetadataResult.Success ->
                    result.storedIdRejected

                is eu.kanade.tachiyomi.data.metadata.WorkMetadataService.MetadataResult.NoMatch ->
                    result.storedIdRejected

                is eu.kanade.tachiyomi.data.metadata.WorkMetadataService.MetadataResult.Failure ->
                    result.storedIdRejected
            }
            // Ratings attach to identity, so they need the exact-match
            // id only. A stored id keys ratings only when this load
            // revalidated it exact (the service returns by-id metadata
            // at confidence 3 or not at all); on failure nothing was
            // revalidated, so ratings stay unavailable with zero writes
            // until Retry re-runs the resolution.
            val confidentId = when (result) {
                is eu.kanade.tachiyomi.data.metadata.WorkMetadataService.MetadataResult.Success ->
                    metadata?.takeIf { it.matchConfidence == 3 }?.anilistId

                is eu.kanade.tachiyomi.data.metadata.WorkMetadataService.MetadataResult.Failure ->
                    null

                is eu.kanade.tachiyomi.data.metadata.WorkMetadataService.MetadataResult.NoMatch ->
                    null
            }
            // A cache hit can resolve before the initial Success state lands.
            state.first { it is State.Success }
            // Publish phase, serialized against a confirm's entry
            // write. Overlapping loads (init, pull-to-refresh,
            // Retry, confirm) must never land stale: a load that
            // is no longer the latest generation, or whose entry
            // identity drifted under it — a source refresh
            // renamed the entry, a confirm stored a new id, or
            // this very load rekeyed its manual proof — is
            // discarded touching nothing: no metadata publish, no
            // stored-id clear or write, no ratings key. Drift
            // under the still-latest generation re-resolves once
            // under the new identity instead of stranding the
            // page on the previous load's state; the rekey case
            // converges because the rekeyed record then reads
            // back unchanged.
            val published = workMetadataMutex.withLock {
                if (!isCurrentWorkMetadataLoad(generation)) return@withLock false
                val current = getAnimeAndEpisodesAndSeasons.awaitAnime(animeId)
                if (workMetadataFingerprint(current) != fingerprint) {
                    loadWorkMetadata()
                    return@withLock false
                }
                if (storedIdRejected && current.anilistId != null) {
                    updateAnime.await(
                        tachiyomi.domain.entries.anime.model.AnimeUpdate(
                            id = current.id,
                            clearAnilistId = true,
                        ),
                    )
                    // The clear awaited: a newer load may have
                    // started (generation moved) or the entry may
                    // have drifted under the await. Recheck
                    // before publishing anything — a stale
                    // publish here would show this load's
                    // metadata and clear social keying for an
                    // identity a newer load already superseded.
                    // The clear itself is a definitive rejection
                    // write and stands either way.
                    if (!isCurrentWorkMetadataLoad(generation)) return@withLock false
                    val cleared = getAnimeAndEpisodesAndSeasons.awaitAnime(animeId)
                    val rebased = workMetadataFingerprint(cleared)
                    if (rebased != workMetadataFingerprint(current.copy(anilistId = null))) {
                        loadWorkMetadata()
                        return@withLock false
                    }
                    // The clear is this load's own write: rebase
                    // the fingerprint on the cleared entry so the
                    // persist phase does not read it as drift.
                    fingerprint = rebased
                }
                // Metadata publishes before social: the social
                // section's tier gate reads this metadata, so
                // social must never render a frame ahead of the
                // verdict that gates it. On failure or no-match
                // the metadata sections clear too: the page must
                // not keep showing a previous load's enrichment
                // while ratings say unavailable. A guarded
                // (confidence 2) match is unmatched for identity
                // too: its enrichment stays hidden, so the page
                // offers the manual picker instead of dead-ending
                // at "unavailable". When this load's confident id
                // differs from the id the social state is keyed
                // to, the previous identity's social keying
                // clears in this same publish: until the persist
                // phase re-keys social to the new identity, the
                // controls skeleton and no rating or list write
                // can land on the previous work.
                updateSuccessState {
                    val socialKeyingStale = confidentId != it.verseAnilistId
                    it.copy(
                        metadata = metadata,
                        metadataUnmatched = result is eu.kanade.tachiyomi.data.metadata
                            .WorkMetadataService.MetadataResult.NoMatch ||
                            (metadata != null && metadata.matchConfidence != 3),
                        verseRating = if (socialKeyingStale) null else it.verseRating,
                        verseAnilistId = if (socialKeyingStale) null else it.verseAnilistId,
                        verseSocialResolved = if (socialKeyingStale) {
                            false
                        } else {
                            it.verseSocialResolved
                        },
                    )
                }
                true
            }
            if (!published) return@launchIO
            // Social fetch outside the mutex: it is network-bound
            // and must not block a confirm's entry write. Without
            // a confident id the section stays honestly
            // unavailable: no rating is read or written against a
            // guessed identity. The tap counter, the
            // repository fetch guard, and the account are
            // captured before the fetch: the fetched score
            // reads the local store, which holds an
            // in-flight tap's write-ahead, so a tap claimed
            // before this fetch that settles during it (or
            // is still in flight at persist) makes the
            // snapshot unfit to paint over the tap's own
            // outcome or to seed the confirmed baseline.
            // Only a clean window — counter, settlement
            // generation, and account all unchanged, no tap
            // in flight — may do either.
            val tapCounterAtFetch = ratingTapCounter.get()
            val guardAtFetch = confidentId?.let {
                verseSocialRepository.ratingFetchGuard(anime.title, isAnime = true, it)
            }
            val sequenceAtFetch = confidentId?.let {
                verseSocialRepository.currentRatingSequence(anime.title, isAnime = true, it)
            } ?: 0L
            val accountAtFetch = verseAuthManager.currentUser?.id
            val rating = confidentId?.let {
                verseSocialRepository.ratingState(anime.title, isAnime = true, it)
            }
            val lists = verseSocialRepository.myLists()
            // Persist phase: the same discipline again, because
            // the fetch above opened a drift window. Ratings key
            // and the stored id write only for the identity this
            // load resolved, still current at write time.
            var identityChanged = false
            var paintedFetched = false
            var skeletonRekey = false
            var skeletonLeft = false
            workMetadataMutex.withLock {
                if (!isCurrentWorkMetadataLoad(generation)) return@withLock
                val current = getAnimeAndEpisodesAndSeasons.awaitAnime(animeId)
                if (workMetadataFingerprint(current) != fingerprint) {
                    loadWorkMetadata()
                    return@withLock
                }
                // The clean-window decision is re-evaluated
                // live inside the paint update and again
                // inside the baseline lock below: a tap
                // claiming or settling between persist entry
                // and the paint (handlers run outside this
                // mutex) must not be painted or seeded over
                // by booleans evaluated before it settled.
                // The repository guard covers taps claimed
                // before the fetch that settled during it,
                // which the counter alone cannot see. An
                // identity change still paints its fetched
                // state when this work's own guard is clean
                // (the new identity needs its state on
                // screen); when this work's tap crossed the
                // window or the account changed, the
                // snapshot may be that tap's write-ahead, a
                // pre-landing read, or the previous
                // account's score, so the persist rekeys to
                // skeleton instead: a tap still in flight
                // paints its outcome post-rekey, and a
                // drained flight gets one bounded re-read.
                updateSuccessState {
                    identityChanged = it.verseAnilistId != confidentId
                    val repoCleanNow = confidentId == null ||
                        guardAtFetch == null ||
                        verseSocialRepository.ratingFetchClean(
                            guardAtFetch,
                            anime.title,
                            isAnime = true,
                            confidentId,
                        )
                    val accountSameNow = verseAuthManager.currentUser?.id == accountAtFetch
                    val counterSameNow = ratingTapCounter.get() == tapCounterAtFetch
                    val fetchCleanNow = repoCleanNow && accountSameNow && counterSameNow
                    skeletonRekey = rating != null &&
                        identityChanged &&
                        (!repoCleanNow || !accountSameNow)
                    paintedFetched = rating != null &&
                        !skeletonRekey &&
                        (fetchCleanNow || identityChanged)
                    // A tap owns the rating state across a
                    // non-clean same-identity window
                    // (optimistic, or already settled by its
                    // write): keep the current state instead
                    // of painting the fetch's snapshot, whose
                    // score may be that tap's write-ahead or
                    // a pre-landing read.
                    val paintedRating = when {
                        skeletonRekey -> null
                        rating != null && !fetchCleanNow && !identityChanged -> it.verseRating
                        else -> rating
                    }
                    // The section skeletons on a null rating
                    // state: a persist that leaves it null
                    // (the rekey above, or a same-identity
                    // persist keeping a rekey's null across
                    // an account-swap reload) still owes the
                    // bounded re-read once the flight drains.
                    skeletonLeft = rating != null && paintedRating == null
                    it.copy(
                        verseRating = paintedRating,
                        verseLists = lists,
                        verseSignedIn = verseAuthManager.isSignedIn,
                        verseAnilistId = confidentId,
                        verseSocialResolved = !skeletonRekey,
                        verseMetadataFailed = result is eu.kanade.tachiyomi.data.metadata
                            .WorkMetadataService.MetadataResult.Failure,
                        verseSocialGeneration = it.verseSocialGeneration + 1,
                    )
                }
                // The persisted fetch is the confirmed baseline
                // for this identity only across a clean
                // window: seeding from a snapshot that read
                // an in-flight tap's write-ahead would absorb
                // the unconfirmed score as truth and stamp
                // the watermark past the landed snapshot the
                // tap's failure needs for its rollback. An
                // identity change seeds on its own work's
                // clean guard even when a previous work's
                // tap crossed the window. Cleanliness is
                // re-checked under the lock, and the stamped
                // sequence is the one captured at fetch
                // start — never a fresh read that could
                // stamp past a landing the snapshot predates.
                if (confidentId != null && paintedFetched) {
                    synchronized(ratingBaselineLock) {
                        val repoCleanNow = guardAtFetch == null ||
                            verseSocialRepository.ratingFetchClean(
                                guardAtFetch,
                                anime.title,
                                isAnime = true,
                                confidentId,
                            )
                        val accountSameNow = verseAuthManager.currentUser?.id == accountAtFetch
                        val counterSameNow = ratingTapCounter.get() == tapCounterAtFetch
                        if (repoCleanNow &&
                            accountSameNow &&
                            (counterSameNow || identityChanged)
                        ) {
                            ratingBaselineIdentity = confidentId
                            ratingBaselineAccountId = accountAtFetch
                            ratingBaseline = rating
                            ratingBaselineTap = tapCounterAtFetch
                            ratingBaselineSequence = sequenceAtFetch
                            ratingFailedTap = 0
                        }
                    }
                }
                if (metadata == null) return@withLock
                val matchedId = metadata.anilistId
                // Only an exact identity match (confidence 3) may
                // be stored on the entry. Confidence 3 already
                // covers canonical-equal spellings ("S2" ==
                // "Season 2"), so it is the whole bar; guarded
                // prefix matches stay display-only so a wrong
                // AniList id can never stick to this anime
                // permanently.
                if (matchedId != null &&
                    matchedId != current.anilistId &&
                    metadata.matchConfidence == 3
                ) {
                    updateAnime.await(
                        tachiyomi.domain.entries.anime.model.AnimeUpdate(
                            id = current.id,
                            anilistId = matchedId,
                        ),
                    )
                    // The write awaited: a newer load may have
                    // started, or the entry may have drifted
                    // under the await (a source refresh renamed
                    // it). Recheck before treating this persist
                    // as settled — drift re-resolves under the
                    // new identity instead of leaving this
                    // load's social publish keyed to a stale
                    // fingerprint until the next load happens
                    // to revalidate it. The stored-id write
                    // itself stands either way: it stored the
                    // id this load proved exact for the entry
                    // as read, and the re-resolve revalidates
                    // it under the drifted identity.
                    if (!isCurrentWorkMetadataLoad(generation)) return@withLock
                    val written = getAnimeAndEpisodesAndSeasons.awaitAnime(animeId)
                    if (workMetadataFingerprint(written) !=
                        workMetadataFingerprint(current.copy(anilistId = matchedId))
                    ) {
                        loadWorkMetadata()
                        return@withLock
                    }
                }
            }
            if (confidentId != null && isCurrentWorkMetadataLoad(generation)) {
                if (paintedFetched) {
                    replayPendingFailureToast(confidentId)
                }
                if (skeletonLeft) {
                    // A drained flight (its handler already
                    // ran blocked by the keying-null window,
                    // or an account-swap reload kept the
                    // rekey's null) gets the bounded re-read
                    // now; a flight still active arms it
                    // from its handler when the settlement
                    // drains it with the paint still blocked
                    // (the skeleton wedge: another
                    // identity's tap superseded the global
                    // counter, so the handler's paint gate
                    // never opens). A stale load generation
                    // (an account change reloaded meanwhile)
                    // arms nothing: the current-load check
                    // above already excluded it.
                    val guardNow = verseSocialRepository.ratingFetchGuard(
                        anime.title,
                        isAnime = true,
                        confidentId,
                    )
                    if (guardNow.inFlightTaps == 0) {
                        refetchRatingAfterIdentityChange(confidentId, anime.title, generation)
                    }
                }
            }
        }
    }

    /**
     * One bounded re-read after an identity-change
     * persist rekeyed to skeleton: the tap handler's
     * paint never landed — it ran while the keying was
     * null, or its paint gate stayed shut because
     * another identity's tap superseded the global
     * counter (the skeleton wedge). Armed by the
     * persist when the flight is already drained, and
     * by a Success/Failed handler whose paint was
     * blocked while the skeleton is up and its
     * settlement drained the flight. The re-read
     * paints and seeds settled local truth under the
     * same clean-window discipline, re-evaluated at
     * paint and seed time, and replays a pending
     * failure toast the wedge window recorded.
     * Bounded by settlement generation: each pass
     * consumes one generation, and the loop re-arms
     * only when the generation moved with the flight
     * drained again. Claims are blocked under the
     * skeleton (rating writes require resolved
     * keying), so the flight only shrinks: the
     * generations it can consume are the settlements
     * of taps claimed before the rekey, a finite set,
     * and the loop terminates. A flight still active
     * owns the paint through its handler, and an
     * account change is owned by the auth reload. A
     * failed re-read fetch paints the load-failed
     * state with its Retry instead of skeletoning
     * forever.
     */
    private fun refetchRatingAfterIdentityChange(
        confidentId: Long,
        title: String,
        loadGeneration: Int,
    ) {
        screenModelScope.launchIO {
            var rereadGeneration: Long? = null
            while (true) {
                if (!isCurrentWorkMetadataLoad(loadGeneration)) return@launchIO
                val guard = verseSocialRepository.ratingFetchGuard(
                    title,
                    isAnime = true,
                    confidentId,
                )
                if (guard.inFlightTaps > 0) return@launchIO
                if (rereadGeneration == guard.settlementGeneration) return@launchIO
                rereadGeneration = guard.settlementGeneration
                val sequenceAtReread = verseSocialRepository.currentRatingSequence(
                    title,
                    isAnime = true,
                    confidentId,
                )
                val counterAtReread = ratingTapCounter.get()
                val accountAtReread = verseAuthManager.currentUser?.id
                val fresh = verseSocialRepository.ratingState(title, isAnime = true, confidentId)
                var painted = false
                updateSuccessState {
                    if (it.verseAnilistId != confidentId ||
                        !isCurrentWorkMetadataLoad(loadGeneration)
                    ) {
                        it
                    } else {
                        val repoCleanNow = verseSocialRepository.ratingFetchClean(
                            guard,
                            title,
                            isAnime = true,
                            confidentId,
                        )
                        val accountSameNow = verseAuthManager.currentUser?.id == accountAtReread
                        val counterSameNow = ratingTapCounter.get() == counterAtReread
                        if (repoCleanNow && accountSameNow && counterSameNow) {
                            painted = true
                            it.copy(
                                verseRating = fresh,
                                verseSocialResolved = true,
                                verseSocialGeneration = it.verseSocialGeneration + 1,
                            )
                        } else {
                            it
                        }
                    }
                }
                if (painted) {
                    synchronized(ratingBaselineLock) {
                        val repoCleanNow = verseSocialRepository.ratingFetchClean(
                            guard,
                            title,
                            isAnime = true,
                            confidentId,
                        )
                        val accountSameNow = verseAuthManager.currentUser?.id == accountAtReread
                        val counterSameNow = ratingTapCounter.get() == counterAtReread
                        if (repoCleanNow && accountSameNow && counterSameNow) {
                            ratingBaselineIdentity = confidentId
                            ratingBaselineAccountId = accountAtReread
                            ratingBaseline = fresh
                            ratingBaselineTap = counterAtReread
                            ratingBaselineSequence = sequenceAtReread
                            ratingFailedTap = 0
                        }
                    }
                    replayPendingFailureToast(confidentId)
                    return@launchIO
                }
                val guardNow = verseSocialRepository.ratingFetchGuard(
                    title,
                    isAnime = true,
                    confidentId,
                )
                if (guardNow.inFlightTaps > 0) return@launchIO
                if (verseAuthManager.currentUser?.id != accountAtReread) return@launchIO
                if (guardNow.settlementGeneration == rereadGeneration) return@launchIO
            }
        }
    }

    /**
     * Fires a failure toast a paint window suppressed
     * (keying-null or skeleton wedge), once, when a
     * truth paint for the tap's own identity lands.
     * The marker carries the tap's identity: a replay
     * for another identity leaves it untouched, so the
     * toast can never surface on another work's screen
     * and survives a flip away and back. The pending
     * tap is recorded only when the metadata identity
     * at handler time was already the tap's identity
     * (a flip-back publish landed), so a tap settling
     * while another work is on screen keeps the
     * attribution bound and never replays here. The
     * claim requires the counter recorded with the
     * marker (any claim since would have cleared it),
     * the write's account still signed in, and the
     * live keying on this identity; a flip landing
     * between the claim and the display re-arms the
     * marker instead of dropping the toast: only a
     * newer tap claim or an account change supersedes
     * it.
     */
    private suspend fun replayPendingFailureToast(confidentId: Long) {
        var counterAtClaim = 0
        var accountAtClaim: String? = null
        val toastTap = synchronized(ratingBaselineLock) {
            val pending = ratingPendingFailureToastTap
            if (pending != 0 &&
                ratingPendingFailureToastIdentity == confidentId &&
                ratingPendingFailureToastAccountId == verseAuthManager.currentUser?.id &&
                ratingTapCounter.get() == ratingPendingFailureToastCounterAtSet &&
                successState?.verseAnilistId == confidentId
            ) {
                counterAtClaim = ratingTapCounter.get()
                accountAtClaim = ratingPendingFailureToastAccountId
                ratingPendingFailureToastTap = 0
                ratingPendingFailureToastIdentity = null
                ratingPendingFailureToastCounterAtSet = 0
                ratingPendingFailureToastAccountId = null
                pending
            } else {
                0
            }
        }
        if (toastTap == 0) return
        if (successState?.verseAnilistId == confidentId &&
            ratingTapCounter.get() == counterAtClaim &&
            verseAuthManager.currentUser?.id == accountAtClaim
        ) {
            snackbarHostState.showSnackbar(
                message = context.stringResource(MR.strings.verse_work_rating_failed),
            )
        } else {
            synchronized(ratingBaselineLock) {
                if (ratingTapCounter.get() == counterAtClaim &&
                    verseAuthManager.currentUser?.id == accountAtClaim &&
                    ratingPendingFailureToastTap == 0
                ) {
                    ratingPendingFailureToastTap = toastTap
                    ratingPendingFailureToastIdentity = confidentId
                    ratingPendingFailureToastCounterAtSet = counterAtClaim
                    ratingPendingFailureToastAccountId = accountAtClaim
                }
            }
        }
    }

    /**
     * Arms the bounded re-read from a rating handler
     * whose paint was blocked while this identity's
     * section still skeletons and the settlement
     * drained its flight: without it the skeleton
     * wedges, because the persist armed its re-read
     * only for an already-drained flight and the
     * handler's paint gate (the global counter, which
     * another identity's tap superseded) never opens.
     * No-ops when the paint landed, the identity moved
     * on, the section already resolved (a persist
     * painted truth), or a tap is still in flight —
     * that tap's handler arms the re-read when it
     * drains the flight, or paints truth itself.
     */
    private fun launchRereadIfSkeletonWedged(confidentId: Long, title: String) {
        val state = successState ?: return
        // The section skeletons while the rating state
        // is null, which a same-identity persist can
        // leave behind with the resolved flag already
        // true (an account-swap reload keeping a
        // rekey's null): either signal wedges.
        if (state.verseAnilistId != confidentId ||
            (state.verseSocialResolved && state.verseRating != null)
        ) {
            return
        }
        val guard = verseSocialRepository.ratingFetchGuard(
            title = title,
            isAnime = true,
            anilistId = confidentId,
        )
        if (guard.inFlightTaps == 0) {
            refetchRatingAfterIdentityChange(confidentId, title, workMetadataGeneration.get())
        }
    }

    /**
     * A handler paint snapshot: the rating state a
     * handler derived for its paint, the account that
     * state belongs to, and the baseline watermark
     * (identity, account, [ratingBaselineTap],
     * [ratingBaselineSequence]) it was read under.
     * Completions run on IO threads, so another
     * handler can advance the baseline between the
     * snapshot and the paint — a baseline advance
     * needs no claim, so the counter gates cannot
     * see it — and the snapshot would paint a score
     * the server no longer holds (a settled 9
     * regressing to the pre-landing 5).
     * [baselinePaintAtPaintTime] re-reads the
     * watermark inside the paint update and paints
     * the current baseline instead when it moved.
     */
    private class BaselinePaintSnapshot(
        val state: VerseWorkRatingState?,
        val stateAccountId: String?,
        val baselineIdentity: Long?,
        val baselineAccountId: String?,
        val baselineTap: Int,
        val baselineSequence: Long,
    )

    /**
     * The state a [BaselinePaintSnapshot] may paint
     * now, resolved inside the paint update under
     * [ratingBaselineLock] so the re-read and the
     * paint cannot straddle another handler's
     * baseline advance. A moved watermark paints
     * the current baseline; either way the painted
     * personal rating is adjusted against the
     * account signed in at paint time — a state
     * belonging to another account paints its
     * aggregate with the personal rating cleared.
     * While the baseline slot holds another
     * identity at paint time — it held one at
     * capture, or a claim on the other work
     * re-keyed it after capture and this work's
     * flip-back persist has not re-seeded it — the
     * snapshot's personal rating can be stale in a
     * way the watermark cannot express: a landing
     * after capture reaches the repository's
     * landed record without reaching the baseline
     * (its handler's advance is identity-blocked).
     * The paint therefore re-derives the personal
     * rating from the landed record for the live
     * account over the snapshot's aggregate when a
     * record exists; without one, the snapshot
     * stands account-adjusted below (its fallback
     * derivation is this work's truth, and the
     * paint gates keep it off another work's
     * screen).
     */
    private fun baselinePaintAtPaintTime(
        confidentId: Long,
        title: String,
        snapshot: BaselinePaintSnapshot,
    ): VerseWorkRatingState? = synchronized(ratingBaselineLock) {
        val liveAccountId = verseAuthManager.currentUser?.id
        val watermarkMoved = ratingBaselineIdentity == confidentId &&
            (
                snapshot.baselineIdentity != confidentId ||
                    ratingBaselineAccountId != snapshot.baselineAccountId ||
                    ratingBaselineTap != snapshot.baselineTap ||
                    ratingBaselineSequence != snapshot.baselineSequence
                )
        val landedWhileSlotElsewhere = if (ratingBaselineIdentity != confidentId) {
            verseSocialRepository.landedRatingFor(
                title = title,
                isAnime = true,
                anilistId = confidentId,
                accountId = liveAccountId,
            )
        } else {
            null
        }
        if (landedWhileSlotElsewhere != null) {
            (snapshot.state ?: VerseWorkRatingState()).copy(
                myScore = landedWhileSlotElsewhere.score,
                myReaction = landedWhileSlotElsewhere.reaction,
            )
        } else if (watermarkMoved && ratingBaseline != null) {
            if (ratingBaselineAccountId == liveAccountId) {
                ratingBaseline
            } else {
                ratingBaseline?.copy(myScore = null, myReaction = null)
            }
        } else if (snapshot.stateAccountId == liveAccountId) {
            snapshot.state
        } else {
            snapshot.state?.copy(myScore = null, myReaction = null)
        }
    }

    /**
     * Paints confirmed truth at a terminal settlement
     * (no tap in flight): the baseline when it is keyed
     * to this identity, otherwise the repository's
     * landed record for the current account over the
     * tap-time predecessor. Account-adjusted like every
     * handler paint. The counter snapshot keeps a tap
     * claimed after the caller's guard read from being
     * painted over, and the baseline watermark keeps
     * a baseline advance landing between the snapshot
     * and the paint from being regressed.
     */
    private fun repaintTerminalRating(
        confidentId: Long,
        title: String,
        previousState: VerseWorkRatingState?,
        tapAccountId: String?,
    ) {
        val currentAccountId = verseAuthManager.currentUser?.id
        val landed = verseSocialRepository.landedRatingFor(
            title = title,
            isAnime = true,
            anilistId = confidentId,
            accountId = currentAccountId,
        )
        val snapshot = synchronized(ratingBaselineLock) {
            val state = if (ratingBaselineIdentity == confidentId) {
                ratingBaseline
            } else if (landed != null) {
                previousState?.copy(myScore = landed.score, myReaction = landed.reaction)
            } else if (tapAccountId == currentAccountId) {
                previousState
            } else {
                previousState?.copy(myScore = null, myReaction = null)
            }
            BaselinePaintSnapshot(
                state = state,
                stateAccountId = if (ratingBaselineIdentity == confidentId) {
                    ratingBaselineAccountId
                } else {
                    currentAccountId
                },
                baselineIdentity = ratingBaselineIdentity,
                baselineAccountId = ratingBaselineAccountId,
                baselineTap = ratingBaselineTap,
                baselineSequence = ratingBaselineSequence,
            )
        }
        val counterSnapshot = ratingTapCounter.get()
        var painted = false
        updateSuccessState {
            if (it.verseAnilistId == confidentId &&
                ratingTapCounter.get() == counterSnapshot
            ) {
                painted = true
                it.copy(
                    verseRating = baselinePaintAtPaintTime(confidentId, title, snapshot),
                    verseSocialResolved = true,
                )
            } else {
                it
            }
        }
        if (painted) {
            screenModelScope.launchIO { replayPendingFailureToast(confidentId) }
        }
    }

    private fun isCurrentWorkMetadataLoad(generation: Int): Boolean =
        generation == workMetadataGeneration.get()

    /**
     * The AniList id social writes may target right now: the
     * social state must be resolved and keyed to the identity
     * the current metadata proves at confidence 3. Between a
     * load's metadata publish and its social re-keying the
     * keying is cleared, so this is null and every rating or
     * list write no-ops instead of landing on the previous
     * identity's work.
     */
    private fun currentSocialAnilistId(state: State.Success): Long? {
        if (!state.verseSocialResolved) return null
        val confidentId = state.metadata
            ?.takeIf { it.matchConfidence == 3 }
            ?.anilistId
        return state.verseAnilistId?.takeIf { it == confidentId }
    }

    /**
     * Length-prefixed fingerprint of every entry input identity
     * resolution reads: stored AniList id, title, source, URL,
     * and the manual-match proof key. A load compares its
     * start-of-load fingerprint against a re-read entry before
     * publishing or persisting; any drift discards the load.
     */
    private fun workMetadataFingerprint(anime: Anime): String {
        val proofKey = workMetadataService.manualMatchProofKey(
            title = anime.title,
            isAnime = true,
            anilistId = anime.anilistId,
            entrySourceId = anime.source,
            entryUrl = anime.url,
        )
        return listOf(
            anime.anilistId?.toString(),
            anime.title,
            anime.source.toString(),
            anime.url,
            proofKey,
        ).joinToString("|") { field ->
            if (field == null) "-1:" else "${field.length}:$field"
        }
    }

    /**
     * Retries after a failure by re-running the whole identity
     * resolution: a metadata failure may have left ratings without a
     * revalidated id, and only a fresh lookup can win one back.
     */
    fun reloadVerseSocial() {
        // Visible feedback while the retry runs: ratings drop to
        // their loading skeleton instead of sitting on a Retry
        // that looks dead during a provider cooldown.
        updateSuccessState {
            it.copy(verseRating = null, verseSocialResolved = false)
        }
        loadWorkMetadata()
    }

    /**
     * Opens the manual-match picker for a title automatic matching
     * could not resolve (e.g. an Arabic-script source title AniList
     * cannot spell). Candidates are suggestions only; nothing is
     * stored until the user taps one.
     */
    fun showManualMatchDialog() {
        screenModelScope.launchIO {
            val anime = getAnimeAndEpisodesAndSeasons.awaitAnime(animeId)
            loadManualMatchCandidates(anime.title)
        }
    }

    /** Re-searches candidates with text the user typed (e.g. romaji). */
    fun searchManualMatch(query: String) {
        loadManualMatchCandidates(query)
    }

    private fun loadManualMatchCandidates(query: String) {
        updateSuccessState { it.copy(dialog = Dialog.ManualMatch(query = query)) }
        screenModelScope.launchIO {
            val candidates = runCatching {
                workMetadataService.searchMatchCandidates(
                    title = query,
                    alternateTitles = emptyList(),
                    isAnime = true,
                )
            }.onFailure {
                // Cancellation is not a load failure: rethrow so a
                // cancelled search never lands as "couldn't load"
                // over the state that replaced it.
                if (it is CancellationException) throw it
            }.getOrNull()
            updateSuccessState { state ->
                val dialog = state.dialog as? Dialog.ManualMatch
                if (dialog != null && dialog.query == query) {
                    state.copy(
                        dialog = dialog.copy(
                            candidates = candidates,
                            loadFailed = candidates == null,
                        ),
                    )
                } else {
                    state
                }
            }
        }
    }

    /**
     * The user's tap is the identity authority: the picked AniList id
     * is stored on the entry as a user-confirmed confidence-3 match
     * and metadata reloads, lighting up ratings and enrichment.
     */
    fun confirmManualMatch(candidate: WorkMatchCandidate) {
        val dialog = successState?.dialog as? Dialog.ManualMatch ?: return
        // One confirm at a time: a second tap while the first is
        // saving must not race it.
        if (dialog.confirmingId != null) return
        updateSuccessState {
            it.copy(
                dialog = dialog.copy(
                    confirmingId = candidate.anilistId,
                    confirmFailed = false,
                    failedCandidateId = null,
                ),
            )
        }
        screenModelScope.launchIO {
            fun showConfirmFailed() {
                // The candidate list stays up: only the save failed,
                // so the dialog says so and offers to retry the tap.
                updateSuccessState { state ->
                    val current = state.dialog as? Dialog.ManualMatch
                        ?: return@updateSuccessState state
                    state.copy(
                        dialog = current.copy(
                            confirmingId = null,
                            confirmFailed = true,
                            failedCandidateId = candidate.anilistId,
                        ),
                    )
                }
            }
            // A throwing DB read/write (full storage, missing row)
            // lands in the same retry state as a failed save
            // instead of escaping the launch and crashing.
            try {
                val anime = getAnimeAndEpisodesAndSeasons.awaitAnime(animeId)
                val result = workMetadataService.confirmManualMatch(
                    title = anime.title,
                    isAnime = true,
                    anilistId = candidate.anilistId,
                    entrySourceId = anime.source,
                    entryUrl = anime.url,
                )
                if (result is eu.kanade.tachiyomi.data.metadata.WorkMetadataService
                        .MetadataResult.Success
                ) {
                    // Serialized against a metadata load's publish/
                    // persist phases: the user's pick lands either
                    // before a load's guarded write (whose re-read
                    // then sees the new id and discards) or after it
                    // (and this confirm's reload then outranks it) —
                    // never underneath it.
                    workMetadataMutex.withLock {
                        updateAnime.await(
                            tachiyomi.domain.entries.anime.model.AnimeUpdate(
                                id = anime.id,
                                anilistId = candidate.anilistId,
                            ),
                        )
                    }
                    dismissDialog()
                    loadWorkMetadata()
                } else {
                    showConfirmFailed()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Failed to confirm manual match animeId=$animeId" }
                showConfirmFailed()
            }
        }
    }

    /** Re-runs the confirm whose save failed, for the same candidate. */
    fun retryConfirmManualMatch() {
        val dialog = successState?.dialog as? Dialog.ManualMatch ?: return
        val candidate = dialog.candidates
            ?.firstOrNull { it.anilistId == dialog.failedCandidateId }
            ?: return
        confirmManualMatch(candidate)
    }

    fun rateWork(score: Int?, reaction: String?) {
        val state = successState ?: return
        // No social keying for the current confident identity:
        // ratings are unavailable and nothing is written. The
        // keying clears the moment a load publishes a different
        // identity, so a tap in that window can never write to
        // the previous work.
        val confidentId = currentSocialAnilistId(state) ?: return
        // Claim both sequences synchronously at tap time: the
        // repository sequence orders the server writes, the
        // local counter orders UI application. Either alone
        // would let a slow first tap overwrite the final one.
        val tapCounter = ratingTapCounter.incrementAndGet()
        val sequence = verseSocialRepository.claimRatingSequence(
            title = state.anime.title,
            isAnime = true,
            anilistId = confidentId,
        )
        val tapAccountId = verseAuthManager.currentUser?.id
        // The first tap of a chain captures the confirmed
        // baseline; later taps keep it (a landed superseded
        // write advances it below), so a failure never rolls
        // back to a superseded tap's optimistic snapshot.
        // The capture also re-keys on an account change:
        // after a swap without a reload the on-screen
        // score is the previous account's, while the local
        // store was cleared at sign-out, so the new
        // account's confirmed baseline is the aggregate
        // with no personal rating — never the previous
        // account's score. The clear applies on any
        // account change, even when the baseline slot
        // holds another identity (a swap+flip ordering can
        // leave it keyed elsewhere while the screen still
        // shows the previous account's score). One truth
        // survives the clear: this account's own landed
        // record. A write of this account may have landed
        // while its handler's baseline advance was
        // blocked (the slot keyed elsewhere, or a newer
        // claim's tap watermark past it) and the screen
        // may show a newer tap's optimistic score over
        // it, so the on-screen score need not match the
        // record for the record to be this account's
        // confirmed rating. The re-key absorbs the
        // record — score, reaction, and its sequence as
        // the watermark — instead of clearing past it:
        // clearing would stamp the watermark to zero
        // over a landing the server and local store
        // hold, and later paints would clear the score
        // back to no rating.
        val landedForAccount = verseSocialRepository.landedRatingFor(
            title = state.anime.title,
            isAnime = true,
            anilistId = confidentId,
            accountId = tapAccountId,
        )
        synchronized(ratingBaselineLock) {
            ratingFailedTap = 0
            ratingCancelledTap = 0
            // A new claim supersedes any pending failure
            // toast: only the latest tap earns feedback.
            ratingPendingFailureToastTap = 0
            ratingPendingFailureToastIdentity = null
            ratingPendingFailureToastCounterAtSet = 0
            ratingPendingFailureToastAccountId = null
            if (ratingBaselineIdentity != confidentId ||
                ratingBaselineAccountId != tapAccountId
            ) {
                val accountChanged = ratingBaselineAccountId != tapAccountId
                ratingBaselineIdentity = confidentId
                ratingBaselineAccountId = tapAccountId
                ratingBaseline = when {
                    landedForAccount != null -> state.verseRating?.copy(
                        myScore = landedForAccount.score,
                        myReaction = landedForAccount.reaction,
                    )

                    accountChanged -> state.verseRating?.copy(
                        myScore = null,
                        myReaction = null,
                    )

                    else -> state.verseRating
                }
                ratingBaselineTap = tapCounter - 1
                ratingBaselineSequence = landedForAccount?.sequence ?: 0L
            }
        }
        // The confirmed baseline rides along so a landed
        // PUT whose refetch fails can present its aggregate
        // with the saved score instead of load-failed.
        val previousState = synchronized(ratingBaselineLock) {
            ratingBaseline.takeIf {
                ratingBaselineIdentity == confidentId &&
                    ratingBaselineAccountId == tapAccountId
            }
        }
        // Optimistic update so the tapped chip responds instantly; a null
        // score + reaction is a real "remove my rating" request, not a
        // refresh. On failure the confirmed baseline is restored.
        // Guarded by the social keying: if a load published a
        // different identity between the tap snapshot and this
        // update, the optimistic copy must not paint this
        // work's tap onto the new identity's rating state.
        updateSuccessState {
            if (it.verseAnilistId == confidentId) {
                it.copy(
                    verseRating = it.verseRating?.copy(myScore = score, myReaction = reaction),
                )
            } else {
                it
            }
        }
        val rateEntered = AtomicBoolean(false)
        val rateJob = screenModelScope.launchIO {
            rateEntered.set(true)
            val result = verseSocialRepository.rate(
                title = state.anime.title,
                isAnime = true,
                anilistId = confidentId,
                score = score,
                reaction = reaction,
                sequence = sequence,
                previousState = previousState,
            )
            when (result) {
                is VerseRateResult.Success -> {
                    // The baseline re-keys to the account the
                    // PUT actually wrote for: a swap between
                    // claim and write makes the landing the
                    // new account's, and the baseline must
                    // say so or the next tap recaptures over
                    // a landed score.
                    var baselineIdentityMatches = false
                    var baselineSnapshot: VerseWorkRatingState? = null
                    var baselineIdentitySnapshot: Long? = null
                    var baselineAccountSnapshot: String? = null
                    var baselineTapSnapshot = 0
                    var baselineSequenceSnapshot = 0L
                    val advanced = synchronized(ratingBaselineLock) {
                        baselineIdentityMatches = ratingBaselineIdentity == confidentId
                        val didAdvance = if (baselineIdentityMatches &&
                            (
                                tapCounter >= ratingBaselineTap ||
                                    sequence > ratingBaselineSequence
                                )
                        ) {
                            ratingBaseline = result.state
                            ratingBaselineAccountId = result.accountId
                            ratingBaselineTap = maxOf(ratingBaselineTap, tapCounter)
                            ratingBaselineSequence = maxOf(ratingBaselineSequence, sequence)
                            true
                        } else {
                            false
                        }
                        baselineSnapshot = ratingBaseline
                        baselineIdentitySnapshot = ratingBaselineIdentity
                        baselineAccountSnapshot = ratingBaselineAccountId
                        baselineTapSnapshot = ratingBaselineTap
                        baselineSequenceSnapshot = ratingBaselineSequence
                        didAdvance
                    }
                    val (failedTap, cancelledTap) = synchronized(ratingBaselineLock) {
                        ratingFailedTap to ratingCancelledTap
                    }
                    // Apply while this tap is still the latest
                    // — or while the latest tap already
                    // settled Failed and this landing just
                    // advanced the baseline past the rollback
                    // paint, which would otherwise keep
                    // showing the pre-landing score — or while
                    // the latest tap was cancelled before its
                    // write started, whose optimistic paint
                    // this landing's truth replaces. The
                    // cancelled branch paints the baseline
                    // when a newer landing already advanced
                    // it past this tap (this handler did not
                    // advance it): this tap's older refetch
                    // would regress the settled score, and
                    // painting nothing would leave the
                    // cancelled tap's optimistic score up
                    // when this handler drains the last
                    // flight. A newer
                    // tap still in flight owns the UI either
                    // way: its counter matches none of these.
                    // An account swap since the write makes
                    // the landed personal score the previous
                    // account's: paint the aggregate with the
                    // personal rating cleared (the local store
                    // was cleared at sign-out) instead of
                    // presenting it as the current account's.
                    // Keyed to the write account, not the
                    // tap-time one: a swap between claim and
                    // write makes the landing the current
                    // account's own. The snapshot carries
                    // the baseline watermark, re-read inside
                    // the paint: a baseline advance landing
                    // between the snapshot and the paint
                    // (another handler's settlement — no
                    // claim, so the counter gates below
                    // cannot see it) paints the current
                    // baseline instead of regressing to
                    // this snapshot.
                    val accountCurrent = verseAuthManager.currentUser?.id == result.accountId
                    val paintSnapshot = BaselinePaintSnapshot(
                        state = if (advanced || !baselineIdentityMatches) {
                            result.state
                        } else {
                            baselineSnapshot
                        },
                        stateAccountId = if (advanced || !baselineIdentityMatches) {
                            result.accountId
                        } else {
                            baselineAccountSnapshot
                        },
                        baselineIdentity = baselineIdentitySnapshot,
                        baselineAccountId = baselineAccountSnapshot,
                        baselineTap = baselineTapSnapshot,
                        baselineSequence = baselineSequenceSnapshot,
                    )
                    var painted = false
                    updateSuccessState {
                        if (it.verseAnilistId == confidentId &&
                            (
                                ratingTapCounter.get() == tapCounter ||
                                    ratingTapCounter.get() == cancelledTap ||
                                    (advanced && ratingTapCounter.get() == failedTap)
                                )
                        ) {
                            painted = true
                            it.copy(
                                verseRating = baselinePaintAtPaintTime(confidentId, state.anime.title, paintSnapshot),
                                verseSocialResolved = true,
                            )
                        } else {
                            it
                        }
                    }
                    if (painted && advanced && ratingTapCounter.get() == failedTap) {
                        replayPendingFailureToast(confidentId)
                    }
                    if (!painted) {
                        // The paint gate stayed shut (another
                        // identity's tap superseded the
                        // counter): if this identity still
                        // skeletons with its flight drained,
                        // the bounded re-read paints settled
                        // truth instead of wedging.
                        launchRereadIfSkeletonWedged(confidentId, state.anime.title)
                    }
                    if (painted && accountCurrent && result.state.aggregateStale) {
                        refetchStaleRating(confidentId, tapCounter, state.anime.title)
                    }
                }

                is VerseRateResult.Superseded -> {
                    // Silent by design: the newer tap owns the
                    // UI and its feedback. A landed write
                    // advances the confirmed baseline to what
                    // the server now holds — and repaints it
                    // when the newer tap already settled
                    // Failed, whose rollback painted the
                    // baseline from before this landing. The
                    // repaint also runs for a write that never
                    // landed: when the failed tap is the last
                    // word (no newer tap claimed), this silent
                    // settlement is the final flight, and a
                    // reload fetch blocked by it will not run
                    // again — so an account swap since the
                    // rollback must still clear the previous
                    // account's score here.
                    val currentAccountId = verseAuthManager.currentUser?.id
                    val landedForCurrent = verseSocialRepository.landedRatingFor(
                        title = state.anime.title,
                        isAnime = true,
                        anilistId = confidentId,
                        accountId = currentAccountId,
                    )
                    val paintSnapshot = synchronized(ratingBaselineLock) {
                        if (result.landed &&
                            ratingBaselineIdentity == confidentId &&
                            (
                                tapCounter >= ratingBaselineTap ||
                                    sequence > ratingBaselineSequence
                                )
                        ) {
                            ratingBaseline = (ratingBaseline ?: VerseWorkRatingState()).copy(
                                myScore = result.score,
                                myReaction = result.reaction,
                            )
                            ratingBaselineAccountId = result.accountId
                            ratingBaselineTap = maxOf(ratingBaselineTap, tapCounter)
                            ratingBaselineSequence = maxOf(ratingBaselineSequence, sequence)
                        }
                        val state = if (ratingBaselineIdentity == confidentId) {
                            ratingBaseline
                        } else {
                            // The baseline slot holds another
                            // identity, but this settlement can
                            // still be the terminal one (a swap
                            // landed after the last handler
                            // paint, or the latest tap was
                            // cancelled): repaint this work's
                            // landed truth — the record for the
                            // current account over the tap-time
                            // predecessor — instead of leaving
                            // the previous account's paint up.
                            when {
                                landedForCurrent != null -> previousState?.copy(
                                    myScore = landedForCurrent.score,
                                    myReaction = landedForCurrent.reaction,
                                )

                                tapAccountId == currentAccountId -> previousState

                                else -> previousState?.copy(myScore = null, myReaction = null)
                            }
                        }
                        BaselinePaintSnapshot(
                            state = state,
                            stateAccountId = if (ratingBaselineIdentity == confidentId) {
                                ratingBaselineAccountId
                            } else {
                                currentAccountId
                            },
                            baselineIdentity = ratingBaselineIdentity,
                            baselineAccountId = ratingBaselineAccountId,
                            baselineTap = ratingBaselineTap,
                            baselineSequence = ratingBaselineSequence,
                        )
                    }
                    // Terminal repaint only when this
                    // settlement leaves no tap in flight:
                    // a newer tap still flying owns the UI
                    // and paints its own outcome. The
                    // counter snapshot keeps a tap claimed
                    // after the guard read from being
                    // painted over, and the baseline
                    // watermark keeps a baseline advance
                    // landing between the snapshot and
                    // the paint — a newer tap's handler
                    // painting its landing first — from
                    // being regressed by this snapshot.
                    val guard = verseSocialRepository.ratingFetchGuard(
                        title = state.anime.title,
                        isAnime = true,
                        anilistId = confidentId,
                    )
                    val counterSnapshot = ratingTapCounter.get()
                    if (guard.inFlightTaps == 0) {
                        var repainted = false
                        updateSuccessState {
                            if (it.verseAnilistId == confidentId &&
                                ratingTapCounter.get() == counterSnapshot
                            ) {
                                repainted = true
                                it.copy(
                                    verseRating = baselinePaintAtPaintTime(
                                        confidentId,
                                        state.anime.title,
                                        paintSnapshot,
                                    ),
                                    verseSocialResolved = true,
                                )
                            } else {
                                it
                            }
                        }
                        if (repainted) {
                            replayPendingFailureToast(confidentId)
                        }
                    }
                }

                is VerseRateResult.Failed -> {
                    // The repository returns Failed only for
                    // the latest tap; the counter recheck
                    // covers a tap claimed after the failure
                    // landed but before this handler ran. The
                    // landed snapshot still applies to the
                    // baseline when a newer tap owns the UI
                    // (its rollback needs the landing), and
                    // when the newer tap was cancelled before
                    // its write started this settlement is
                    // the terminal one and repaints truth.
                    val isLatestCounter = ratingTapCounter.get() == tapCounter
                    // An older tap may have landed while this
                    // failure settled: its completion is still
                    // refetching, so the baseline has not
                    // absorbed the landing. Apply the landed
                    // snapshot the repository recorded at PUT
                    // time first, so the rollback paints what
                    // the server holds.
                    val paintSnapshot = synchronized(ratingBaselineLock) {
                        val landed = result.landed
                        val writeAccountId = result.accountId
                        if (ratingBaselineIdentity == confidentId) {
                            if (ratingBaselineAccountId == writeAccountId) {
                                if (landed != null &&
                                    landed.sequence > ratingBaselineSequence
                                ) {
                                    ratingBaseline =
                                        (ratingBaseline ?: VerseWorkRatingState()).copy(
                                            myScore = landed.score,
                                            myReaction = landed.reaction,
                                        )
                                    ratingBaselineSequence = landed.sequence
                                }
                            } else if (landed != null &&
                                landed.sequence >= ratingBaselineSequence
                            ) {
                                // The baseline belongs to another
                                // account than the write (a swap
                                // between claim and write, or a
                                // re-keyed slot): re-key its
                                // score to the write account's
                                // confirmed rating instead of
                                // rolling back to the other
                                // account's score — but only
                                // when that confirmed rating is
                                // at least as new as the baseline
                                // watermark. An older landed
                                // snapshot must not overwrite a
                                // newer landing's baseline: the
                                // baseline would regress to the
                                // previous account's truth, and
                                // later paints adjusting it
                                // against the current account
                                // would clear the score the
                                // server and local store hold.
                                // Skipping the re-key keeps the
                                // newer baseline; the snapshot
                                // below keys its state to the
                                // baseline's own account, so
                                // this write's rollback still
                                // clears instead of painting the
                                // other account's score.
                                ratingBaseline =
                                    (ratingBaseline ?: VerseWorkRatingState()).copy(
                                        myScore = landed.score,
                                        myReaction = landed.reaction,
                                    )
                                ratingBaselineAccountId = writeAccountId
                                ratingBaselineSequence = landed.sequence
                            }
                        }
                        if (isLatestCounter) {
                            ratingFailedTap = tapCounter
                        }
                        // Roll back to this write's confirmed
                        // baseline. When the baseline slot was
                        // re-keyed to another identity
                        // mid-flight, the tap-time capture is
                        // the truth for this tap, re-keyed to
                        // the write account's confirmed rating
                        // when the write went to another
                        // account than the claim. The
                        // snapshot carries the baseline
                        // watermark: the paint re-reads it,
                        // so a baseline advance landing
                        // between here and the paint paints
                        // the current baseline instead, and
                        // a swap since the write clears the
                        // personal score at paint time — the
                        // current account never held it.
                        val confirmed = if (ratingBaselineIdentity == confidentId) {
                            ratingBaseline
                        } else if (writeAccountId == tapAccountId) {
                            previousState?.let { captured ->
                                if (landed != null) {
                                    captured.copy(
                                        myScore = landed.score,
                                        myReaction = landed.reaction,
                                    )
                                } else {
                                    captured
                                }
                            }
                        } else {
                            previousState?.copy(
                                myScore = landed?.score,
                                myReaction = landed?.reaction,
                            )
                        }
                        BaselinePaintSnapshot(
                            state = confirmed,
                            // A baseline-derived state belongs
                            // to the baseline's account (the
                            // re-key above may have been
                            // skipped for a newer baseline);
                            // the tap-time fallback was
                            // re-keyed to the write account.
                            stateAccountId = if (ratingBaselineIdentity == confidentId) {
                                ratingBaselineAccountId
                            } else {
                                writeAccountId
                            },
                            baselineIdentity = ratingBaselineIdentity,
                            baselineAccountId = ratingBaselineAccountId,
                            baselineTap = ratingBaselineTap,
                            baselineSequence = ratingBaselineSequence,
                        )
                    }
                    val cancelledTap = synchronized(ratingBaselineLock) { ratingCancelledTap }
                    val terminalRepaint = !isLatestCounter &&
                        ratingTapCounter.get() == cancelledTap &&
                        verseSocialRepository.ratingFetchGuard(
                            title = state.anime.title,
                            isAnime = true,
                            anilistId = confidentId,
                        ).inFlightTaps == 0
                    val counterSnapshot = ratingTapCounter.get()
                    var painted = false
                    updateSuccessState {
                        if (it.verseAnilistId == confidentId &&
                            ratingTapCounter.get() == tapCounter
                        ) {
                            painted = true
                            it.copy(
                                verseRating = baselinePaintAtPaintTime(confidentId, state.anime.title, paintSnapshot),
                                verseSocialResolved = true,
                            )
                        } else if (terminalRepaint &&
                            it.verseAnilistId == confidentId &&
                            ratingTapCounter.get() == counterSnapshot
                        ) {
                            painted = true
                            it.copy(
                                verseRating = baselinePaintAtPaintTime(confidentId, state.anime.title, paintSnapshot),
                                verseSocialResolved = true,
                            )
                        } else {
                            it
                        }
                    }
                    // Feedback is attributed to the identity
                    // at tap time: if the page's identity
                    // changed mid-flight, the failure message
                    // would blame the work now on screen for a
                    // write aimed at the previous one, so it
                    // is dropped. The identity and the tap
                    // counter are two sequential reads, not
                    // one atomic snapshot, and showSnackbar
                    // suspends until the message displays —
                    // so a tap or identity change landing
                    // after both checks pass can still see
                    // this generic failure message surface.
                    // The bound is that post-check window;
                    // state application above is separately
                    // guarded inside its own update. When the
                    // keying is null but the metadata identity
                    // is already this tap's (a flip-back
                    // publish landed), the toast is not
                    // dropped: it replays once when a truth
                    // paint for this identity lands.
                    val landingIdentity = successState?.verseAnilistId
                    // Feedback belongs to the write's
                    // account: a swap since the write makes
                    // this failure the previous account's,
                    // and the auth reload already owns the
                    // screen — the toast is dropped rather
                    // than fired under the new account.
                    val accountStillWriteAccount =
                        verseAuthManager.currentUser?.id == result.accountId
                    if (landingIdentity == confidentId &&
                        ratingTapCounter.get() == tapCounter
                    ) {
                        if (accountStillWriteAccount) {
                            snackbarHostState.showSnackbar(
                                message = context.stringResource(MR.strings.verse_work_rating_failed),
                            )
                        }
                    } else if (isLatestCounter &&
                        ratingTapCounter.get() == tapCounter &&
                        successState?.metadata
                            ?.takeIf { it.matchConfidence == 3 }
                            ?.anilistId == confidentId
                    ) {
                        val markerSet = synchronized(ratingBaselineLock) {
                            // Re-check under the lock: a claim
                            // landing between the checks above
                            // and this lock supersedes the
                            // pending toast instead of leaving
                            // a stale marker behind.
                            if (ratingTapCounter.get() == tapCounter &&
                                accountStillWriteAccount
                            ) {
                                ratingPendingFailureToastTap = tapCounter
                                ratingPendingFailureToastIdentity = confidentId
                                ratingPendingFailureToastCounterAtSet = tapCounter
                                ratingPendingFailureToastAccountId = result.accountId
                                true
                            } else {
                                false
                            }
                        }
                        if (markerSet && successState?.verseSocialResolved == true) {
                            // Truth is already on screen: the
                            // persist that painted it replayed
                            // before this marker existed (its
                            // claim no-oped), so replay now
                            // instead of waiting for a paint
                            // that already landed. When the
                            // persist's replay is still ahead,
                            // the claim inside the replay
                            // keeps the toast exactly-once
                            // between the two.
                            replayPendingFailureToast(confidentId)
                        }
                    } else if (!painted &&
                        landingIdentity == confidentId &&
                        accountStillWriteAccount
                    ) {
                        // Skeleton wedge window: this
                        // identity's latest write failed
                        // while its section skeletons (or a
                        // persist just painted truth) and
                        // another identity's tap superseded
                        // the global counter, so the paint
                        // gate stayed shut. The failure is
                        // still this work's latest word:
                        // record the marker so the truth
                        // paint replays its toast once on
                        // this work. The sequence re-check
                        // keeps a newer claim for this
                        // identity (possible only once the
                        // section resolved) from being
                        // superseded by a stale marker.
                        val markerSet = synchronized(ratingBaselineLock) {
                            if (ratingPendingFailureToastTap == 0 &&
                                verseSocialRepository.currentRatingSequence(
                                    title = state.anime.title,
                                    isAnime = true,
                                    anilistId = confidentId,
                                ) == sequence
                            ) {
                                ratingPendingFailureToastTap = tapCounter
                                ratingPendingFailureToastIdentity = confidentId
                                ratingPendingFailureToastCounterAtSet = ratingTapCounter.get()
                                ratingPendingFailureToastAccountId = result.accountId
                                true
                            } else {
                                false
                            }
                        }
                        if (markerSet && successState?.verseSocialResolved == true) {
                            // Truth is already on screen (a
                            // persist painted it): replay now
                            // instead of waiting for a paint
                            // that already landed.
                            replayPendingFailureToast(confidentId)
                        }
                    }
                    if (!painted) {
                        launchRereadIfSkeletonWedged(confidentId, state.anime.title)
                    }
                }
            }
        }
        rateJob.invokeOnCompletion {
            // A job cancelled before its body started runs
            // neither rate() nor its finally: settle the
            // claimed tap here so its in-flight count
            // cannot leak. Settlement is idempotent, so
            // the normal path's second settle no-ops. A
            // tap that never entered rate() never wrote:
            // mark it cancelled (the baseline is truth for
            // it) and, when this settlement drains the
            // last flight, repaint confirmed truth over
            // its optimistic paint.
            verseSocialRepository.settleRatingTapIfUnsettled(
                title = state.anime.title,
                isAnime = true,
                anilistId = confidentId,
                sequence = sequence,
            )
            if (!rateEntered.get()) {
                if (ratingTapCounter.get() == tapCounter) {
                    synchronized(ratingBaselineLock) {
                        ratingCancelledTap = tapCounter
                    }
                }
                val guard = verseSocialRepository.ratingFetchGuard(
                    title = state.anime.title,
                    isAnime = true,
                    anilistId = confidentId,
                )
                if (guard.inFlightTaps == 0) {
                    repaintTerminalRating(
                        confidentId = confidentId,
                        title = state.anime.title,
                        previousState = previousState,
                        tapAccountId = tapAccountId,
                    )
                }
            }
        }
    }

    /**
     * One background refetch after a landed rating whose
     * aggregate reload failed: the stale aggregate is
     * suppressed in the UI while it rides along, and this
     * replaces it as soon as the backend answers. Guarded
     * like the Success that triggered it — a newer tap or
     * identity owns the state by then and settles it
     * through its own outcome. A failed refetch keeps the
     * stale state (honest chip, suppressed average) until
     * the next load.
     */
    private fun refetchStaleRating(confidentId: Long, tapCounter: Int, title: String) {
        screenModelScope.launchIO {
            val refreshed = verseSocialRepository.ratingState(title, isAnime = true, confidentId)
            if (refreshed.loadFailed) return@launchIO
            // Baseline and paint share the strict guard: this
            // tap must still be the latest. A newer tap's
            // write-ahead sits in the local store this
            // refetch just read, so absorbing the read as
            // confirmed baseline (the old monotonic guard
            // allowed exactly that) would make the newer
            // tap's failure roll back to its own
            // unconfirmed score.
            synchronized(ratingBaselineLock) {
                val matches = ratingBaselineAccountId == verseAuthManager.currentUser?.id
                if (ratingBaselineIdentity == confidentId &&
                    matches &&
                    ratingTapCounter.get() == tapCounter
                ) {
                    ratingBaseline = refreshed
                    ratingBaselineTap = tapCounter
                }
            }
            updateSuccessState {
                // The account match is re-evaluated live at
                // paint time: a swap between the seed check
                // and this paint must not paint the previous
                // account's refreshed score.
                val accountMatchesNow = synchronized(ratingBaselineLock) {
                    ratingBaselineAccountId == verseAuthManager.currentUser?.id
                }
                if (it.verseAnilistId == confidentId &&
                    accountMatchesNow &&
                    ratingTapCounter.get() == tapCounter
                ) {
                    it.copy(verseRating = refreshed, verseSocialResolved = true)
                } else {
                    it
                }
            }
        }
    }

    fun addToVerseList(listId: String) {
        val state = successState ?: return
        val confidentId = currentSocialAnilistId(state) ?: return
        screenModelScope.launchIO {
            val added = verseSocialRepository.addToList(
                listId = listId,
                title = state.anime.title,
                isAnime = true,
                anilistId = confidentId,
            )
            // Toast only while the tap-time identity still
            // owns the page: an identity change mid-flight
            // would attribute this add to the wrong work.
            if (successState?.verseAnilistId == confidentId) {
                context.toast(
                    context.stringResource(
                        if (added) MR.strings.verse_added_to_list else MR.strings.verse_work_list_failed,
                    ),
                )
            }
        }
    }

    fun createVerseListAndAdd(title: String, visibility: String) {
        val state = successState ?: return
        val confidentId = currentSocialAnilistId(state) ?: return
        screenModelScope.launchIO {
            val listId = verseSocialRepository.createList(
                title = title,
                visibility = visibility,
            )
            if (listId == null) {
                if (successState?.verseAnilistId == confidentId) {
                    context.toast(context.stringResource(MR.strings.verse_work_list_failed))
                }
                return@launchIO
            }
            val added = verseSocialRepository.addToList(
                listId = listId,
                title = state.anime.title,
                isAnime = true,
                anilistId = confidentId,
            )
            if (successState?.verseAnilistId == confidentId) {
                context.toast(
                    context.stringResource(
                        if (added) MR.strings.verse_added_to_list else MR.strings.verse_work_list_failed,
                    ),
                )
            }
            val lists = verseSocialRepository.myLists()
            updateSuccessState { it.copy(verseLists = lists) }
        }
    }

    /** Clears every episode and season filter. */
    fun clearFilters() {
        setUnseenFilter(TriState.DISABLED)
        setDownloadedFilter(TriState.DISABLED)
        setBookmarkedFilter(TriState.DISABLED)
        setFillermarkedFilter(TriState.DISABLED)
        setSeasonUnseenFilter(TriState.DISABLED)
        setSeasonDownloadedFilter(TriState.DISABLED)
        setSeasonStartedFilter(TriState.DISABLED)
        setSeasonBookmarkedFilter(TriState.DISABLED)
        setSeasonFillermarkedFilter(TriState.DISABLED)
        setSeasonCompletedFilter(TriState.DISABLED)
    }

    private fun observeDownloads() {
        screenModelScope.launchIO {
            downloadManager.statusFlow()
                .filter { it.anime.id == successState?.anime?.id }
                .catch { error -> logcat(LogPriority.ERROR, error) }
                .flowWithLifecycle(lifecycle)
                .collect {
                    withUIContext {
                        updateDownloadState(it)
                    }
                }
        }

        screenModelScope.launchIO {
            downloadManager.progressFlow()
                .filter { it.anime.id == successState?.anime?.id }
                .catch { error -> logcat(LogPriority.ERROR, error) }
                .flowWithLifecycle(lifecycle)
                .collect {
                    withUIContext {
                        updateDownloadState(it)
                    }
                }
        }
    }

    private fun updateDownloadState(download: AnimeDownload) {
        updateSuccessState { successState ->
            val modifiedIndex = successState.episodes.indexOfFirst { it.id == download.episode.id }
            if (modifiedIndex < 0) return@updateSuccessState successState

            val newEpisodes = successState.episodes.toMutableList().apply {
                val item = removeAt(modifiedIndex)
                    .copy(downloadState = download.status, downloadProgress = download.progress)
                add(modifiedIndex, item)
            }
            successState.copy(episodes = newEpisodes)
        }
    }

    private fun List<Episode>.toEpisodeListItems(anime: Anime): List<EpisodeList.Item> {
        val isLocal = anime.isLocal()
        return map { episode ->
            val activeDownload = if (isLocal) {
                null
            } else {
                downloadManager.getQueuedDownloadOrNull(episode.id)
            }
            val downloaded = if (isLocal) {
                true
            } else {
                downloadManager.isEpisodeDownloaded(
                    episode.name,
                    episode.scanlator,
                    anime.title,
                    anime.source,
                )
            }
            val downloadState = when {
                activeDownload != null -> activeDownload.status
                downloaded -> AnimeDownload.State.DOWNLOADED
                else -> AnimeDownload.State.NOT_DOWNLOADED
            }

            EpisodeList.Item(
                episode = episode,
                downloadState = downloadState,
                downloadProgress = activeDownload?.progress ?: 0,
                selected = episode.id in selectedEpisodeIds,
            )
        }
    }

    private fun List<SeasonAnime>.toAnimeSeasonItems(): List<AnimeSeasonItem> {
        return map { seasonAnime ->
            AnimeSeasonItem(
                seasonAnime = seasonAnime,
                downloadCount = downloadManager.getDownloadCount(seasonAnime.anime).toLong(),
                unseenCount = seasonAnime.unseenCount,
                isLocal = seasonAnime.anime.isLocal(),
                sourceLanguage = sourceManager.getOrStub(seasonAnime.anime.source).lang,
                showContinueOverlay = false,
            )
        }
    }

    fun isTorrentEnabled(): Boolean {
        return torrentPreferences.torrServerEnable().get()
    }

    private suspend fun startTorrentServer(source: AnimeSource?) {
        if (isTorrentEnabled() && source.isSourceForTorrents()) {
            TorrentServerService.start()
            TorrentServerService.wait(10)
            torrentServerUtils.setTrackersList()
        }
    }

    /**
     * Fetch episodes from all seasons of an anime.
     */
    private suspend fun CoroutineScope.fetchEpisodesFromSeasons(seasons: List<Anime>, manualFetch: Boolean) {
        val state = successState ?: return

        val fetch: suspend (Anime) -> Unit = { s ->
            // Only fetch seasons with `Episodes` fetch type and only for non completed, unless they
            // haven't been fetched at all.
            if (s.fetchType === FetchType.Episodes && (s.lastUpdate == 0L || s.status.toInt() != SAnime.COMPLETED)) {
                try {
                    updateAnimeFromRemote.awaitEpisodesUpdate(
                        source = state.source,
                        anime = s,
                        fetchEpisodes = true,
                        manualFetch = manualFetch,
                    )
                } catch (e: Throwable) {
                    logcat(LogPriority.ERROR, e)
                }
            }
        }

        if (state.source is UnmeteredSource) {
            seasons.map { s ->
                async(Dispatchers.IO) {
                    fetch(s)
                }
            }.awaitAll()
        } else {
            seasons.forEach { s ->
                ensureActive()
                fetch(s)
            }
        }
    }

    /**
     * @throws IllegalStateException if the swipe action is [LibraryPreferences.EpisodeSwipeAction.Disabled]
     */
    fun episodeSwipe(episodeItem: EpisodeList.Item, swipeAction: LibraryPreferences.EpisodeSwipeAction) {
        screenModelScope.launch {
            executeEpisodeSwipeAction(episodeItem, swipeAction)
        }
    }

    /**
     * @throws IllegalStateException if the swipe action is [LibraryPreferences.EpisodeSwipeAction.Disabled]
     */
    private fun executeEpisodeSwipeAction(
        episodeItem: EpisodeList.Item,
        swipeAction: LibraryPreferences.EpisodeSwipeAction,
    ) {
        val episode = episodeItem.episode
        when (swipeAction) {
            LibraryPreferences.EpisodeSwipeAction.ToggleSeen -> {
                markEpisodesSeen(listOf(episode), !episode.seen)
            }

            LibraryPreferences.EpisodeSwipeAction.ToggleBookmark -> {
                bookmarkEpisodes(listOf(episode), !episode.bookmark)
            }

            LibraryPreferences.EpisodeSwipeAction.ToggleFillermark -> {
                fillermarkEpisodes(listOf(episode), !episode.fillermark)
            }

            LibraryPreferences.EpisodeSwipeAction.Download -> {
                val downloadAction: EpisodeDownloadAction = when (episodeItem.downloadState) {
                    AnimeDownload.State.ERROR,
                    AnimeDownload.State.NOT_DOWNLOADED,
                    -> EpisodeDownloadAction.START_NOW

                    AnimeDownload.State.QUEUE,
                    AnimeDownload.State.DOWNLOADING,
                    -> EpisodeDownloadAction.CANCEL

                    AnimeDownload.State.DOWNLOADED -> EpisodeDownloadAction.DELETE
                }
                runEpisodeDownloadActions(
                    items = listOf(episodeItem),
                    action = downloadAction,
                )
            }

            LibraryPreferences.EpisodeSwipeAction.Disabled -> throw IllegalStateException()
        }
    }

    suspend fun getNextUnseenEpisode(anime: Anime): Episode? {
        return getEpisodesByAnimeId.await(anime.id).getNextUnseen(anime, downloadManager)
    }

    /**
     * Continue-watching target for a season: the next unseen episode,
     * falling back to the first unseen episode ignoring the
     * downloaded-only filter so the tap always plays something. Null
     * only when every episode is seen; callers then open the season.
     */
    suspend fun getNextUnseenEpisodeWithFallback(anime: Anime): Episode? {
        val episodes = getEpisodesByAnimeId.await(anime.id)
        episodes.getNextUnseen(anime, downloadManager)?.let { return it }
        val unseen = episodes.filter { !it.seen }
        return unseen.filter { it.isRecognizedNumber }.minByOrNull { it.episodeNumber }
            ?: unseen.minByOrNull { it.episodeNumber }
    }

    /**
     * Returns the next unseen episode or null if everything is seen.
     */
    fun getNextUnseenEpisode(): Episode? {
        val successState = successState ?: return null
        return successState.episodes.getNextUnseen(successState.anime)
    }

    private fun getUnseenEpisodes(): List<Episode> {
        return successState?.processedEpisodes
            ?.filter { (episode, dlStatus) -> !episode.seen && dlStatus == AnimeDownload.State.NOT_DOWNLOADED }
            ?.map { it.episode }
            ?.toList()
            ?: emptyList()
    }

    private fun getUnseenEpisodesSorted(): List<Episode> {
        val anime = successState?.anime ?: return emptyList()
        val episodes = getUnseenEpisodes().sortedWith(getEpisodeSort(anime))
        return if (anime.sortDescending()) episodes.reversed() else episodes
    }

    private fun startDownload(
        episodes: List<Episode>,
        startNow: Boolean,
        video: Video? = null,
    ) {
        val successState = successState ?: return

        screenModelScope.launchNonCancellable {
            if (startNow) {
                val episodeId = episodes.singleOrNull()?.id ?: return@launchNonCancellable
                downloadManager.startDownloadNow(episodeId)
            } else {
                downloadEpisodes(episodes, false, video)
            }
            if (!isFavorited && !successState.hasPromptedToAddBefore) {
                updateSuccessState { state ->
                    state.copy(hasPromptedToAddBefore = true)
                }
                val result = snackbarHostState.showSnackbar(
                    message = context.stringResource(AYMR.strings.snack_add_to_anime_library),
                    actionLabel = context.stringResource(MR.strings.action_add),
                    withDismissAction = true,
                )
                if (result == SnackbarResult.ActionPerformed && !isFavorited) {
                    toggleFavorite()
                }
            }
        }
    }

    fun runEpisodeDownloadActions(
        items: List<EpisodeList.Item>,
        action: EpisodeDownloadAction,
    ) {
        when (action) {
            EpisodeDownloadAction.START -> {
                startDownload(items.map { it.episode }, false)
                if (items.any { it.downloadState == AnimeDownload.State.ERROR }) {
                    downloadManager.startDownloads()
                }
            }

            EpisodeDownloadAction.START_NOW -> {
                val episode = items.singleOrNull()?.episode ?: return
                startDownload(listOf(episode), true)
            }

            EpisodeDownloadAction.CANCEL -> {
                val episodeId = items.singleOrNull()?.id ?: return
                cancelDownload(episodeId)
            }

            EpisodeDownloadAction.DELETE -> {
                deleteEpisodes(items.map { it.episode })
            }

            EpisodeDownloadAction.SHOW_QUALITIES -> {
                val episode = items.singleOrNull()?.episode ?: return
                showQualitiesDialog(episode)
            }
        }
    }

    fun runDownloadAction(action: DownloadAction) {
        val episodesToDownload = when (action) {
            DownloadAction.NEXT_1_ITEM -> getUnseenEpisodesSorted().take(1)
            DownloadAction.NEXT_5_ITEMS -> getUnseenEpisodesSorted().take(5)
            DownloadAction.NEXT_10_ITEMS -> getUnseenEpisodesSorted().take(10)
            DownloadAction.NEXT_25_ITEMS -> getUnseenEpisodesSorted().take(25)
            DownloadAction.UNVIEWED_ITEMS -> getUnseenEpisodes()
        }
        if (episodesToDownload.isNotEmpty()) {
            startDownload(episodesToDownload, false)
        }
    }

    private fun cancelDownload(episodeId: Long) {
        val activeDownload = downloadManager.getQueuedDownloadOrNull(episodeId) ?: return
        downloadManager.cancelQueuedDownloads(listOf(activeDownload))
        updateDownloadState(activeDownload.apply { status = AnimeDownload.State.NOT_DOWNLOADED })
    }

    fun markPreviousEpisodeSeen(pointer: Episode) {
        val anime = successState?.anime ?: return
        val episodes = processedEpisodes.orEmpty().map { it.episode }.toList()
        val prevEpisodes = if (anime.sortDescending()) episodes.asReversed() else episodes
        val pointerPos = prevEpisodes.indexOf(pointer)
        if (pointerPos != -1) markEpisodesSeen(prevEpisodes.take(pointerPos), true)
    }

    /**
     * Mark the selected episode list as seen/unseen.
     * @param episodes the list of selected episodes.
     * @param seen whether to mark episodes as seen or unseen.
     */
    fun markEpisodesSeen(episodes: List<Episode>, seen: Boolean) {
        toggleAllSelection(false)
        if (episodes.isEmpty()) return
        screenModelScope.launchIO {
            // A failed DB write (full storage) surfaces as a
            // snackbar instead of escaping the launch and crashing.
            try {
                setSeenStatus.await(
                    seen = seen,
                    episodes = episodes.toTypedArray(),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Failed to mark episodes seen animeId=$animeId" }
                snackbarHostState.showSnackbar(message = with(context) { e.formattedMessage })
                return@launchIO
            }

            if (!seen || successState?.hasLoggedInTrackers == false || autoTrackState == AutoTrackState.NEVER) {
                return@launchIO
            }

            // Tracker tail: the seen write above already succeeded,
            // so a DB read failure here (getTracks, or the unguarded
            // getTracks inside TrackEpisode) must not escape the
            // launch and crash. Surface it like the write failure
            // above (log + snackbar) rather than silently, since
            // the user opted into tracking and would otherwise
            // assume the tracker was updated; per-service refresh
            // errors already toast separately and do not reach here.
            try {
                refreshTrackers()

                val tracks = getTracks.await(animeId)
                val maxEpisodeNumber = episodes.maxOf { it.episodeNumber }
                val shouldPromptTrackingUpdate = tracks.any { track -> maxEpisodeNumber > track.lastEpisodeSeen }

                if (!shouldPromptTrackingUpdate) return@launchIO

                if (autoTrackState == AutoTrackState.ALWAYS) {
                    trackEpisode.await(context, animeId, maxEpisodeNumber)
                    withUIContext {
                        context.toast(
                            context.stringResource(
                                AYMR.strings.trackers_updated_summary_anime,
                                maxEpisodeNumber.toInt(),
                            ),
                        )
                    }
                    return@launchIO
                }

                val result = snackbarHostState.showSnackbar(
                    message = context.stringResource(
                        AYMR.strings.confirm_tracker_update_anime,
                        maxEpisodeNumber.toInt(),
                    ),
                    actionLabel = context.stringResource(MR.strings.action_ok),
                    duration = SnackbarDuration.Short,
                    withDismissAction = true,
                )

                if (result == SnackbarResult.ActionPerformed) {
                    trackEpisode.await(context, animeId, maxEpisodeNumber)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) {
                    "Failed to update trackers after marking episodes seen animeId=$animeId"
                }
                snackbarHostState.showSnackbar(message = with(context) { e.formattedMessage })
            }
        }
    }

    private suspend fun refreshTrackers(
        refreshTracks: RefreshAnimeTracks = Injekt.get(),
    ) {
        refreshTracks.await(animeId)
            .filter { it.first != null }
            .forEach { (track, e) ->
                logcat(LogPriority.ERROR, e) {
                    "Failed to refresh track data animeId=$animeId for service ${track!!.id}"
                }
                withUIContext {
                    context.toast(
                        context.stringResource(
                            MR.strings.track_error,
                            track!!.name,
                            e.message ?: "",
                        ),
                    )
                }
            }
    }

    /**
     * Downloads the given list of episodes with the manager.
     * @param episodes the list of episodes to download.
     */
    private fun downloadEpisodes(
        episodes: List<Episode>,
        alt: Boolean = false,
        video: Video? = null,
    ) {
        val anime = successState?.anime ?: return
        downloadManager.downloadEpisodes(anime, episodes, true, alt, video)
        toggleAllSelection(false)
    }

    /**
     * Bookmarks the given list of episodes.
     * @param episodes the list of episodes to bookmark.
     */
    fun bookmarkEpisodes(episodes: List<Episode>, bookmarked: Boolean) {
        screenModelScope.launchIO {
            episodes
                .filterNot { it.bookmark == bookmarked }
                .map { EpisodeUpdate(id = it.id, bookmark = bookmarked) }
                .let { updateEpisode.awaitAll(it) }
        }
        toggleAllSelection(false)
    }

    /**
     * Fillermarks the given list of episodes.
     * @param episodes the list of episodes to fillermark.
     */
    fun fillermarkEpisodes(episodes: List<Episode>, fillermarked: Boolean) {
        screenModelScope.launchIO {
            episodes
                .filterNot { it.fillermark == fillermarked }
                .map { EpisodeUpdate(id = it.id, fillermark = fillermarked) }
                .let { updateEpisode.awaitAll(it) }
        }
        toggleAllSelection(false)
    }

    /**
     * Deletes the given list of episode.
     *
     * @param episodes the list of episodes to delete.
     */
    fun deleteEpisodes(episodes: List<Episode>) {
        screenModelScope.launchNonCancellable {
            try {
                successState?.let { state ->
                    downloadManager.deleteEpisodes(
                        episodes,
                        state.anime,
                        state.source,
                    )
                }
            } catch (e: Throwable) {
                logcat(LogPriority.ERROR, e)
            }
        }
    }

    private fun downloadNewEpisodes(episodes: List<Episode>) {
        screenModelScope.launchNonCancellable {
            val anime = successState?.anime ?: return@launchNonCancellable
            val episodesToDownload = filterEpisodesForDownload.await(anime, episodes)

            if (episodesToDownload.isNotEmpty()) {
                downloadEpisodes(episodesToDownload)
            }
        }
    }

    /**
     * Sets the seen filter and requests an UI update.
     * @param state whether to display only unseen episodes or all episodes.
     */
    fun setUnseenFilter(state: TriState) {
        val anime = successState?.anime ?: return

        val flag = when (state) {
            TriState.DISABLED -> Anime.SHOW_ALL
            TriState.ENABLED_IS -> Anime.EPISODE_SHOW_UNSEEN
            TriState.ENABLED_NOT -> Anime.EPISODE_SHOW_SEEN
        }
        screenModelScope.launchNonCancellable {
            setAnimeEpisodeFlags.awaitSetUnseenFilter(anime, flag)
        }
    }

    /**
     * Sets the download filter and requests an UI update.
     * @param state whether to display only downloaded episodes or all episodes.
     */
    fun setDownloadedFilter(state: TriState) {
        val anime = successState?.anime ?: return

        val flag = when (state) {
            TriState.DISABLED -> Anime.SHOW_ALL
            TriState.ENABLED_IS -> Anime.EPISODE_SHOW_DOWNLOADED
            TriState.ENABLED_NOT -> Anime.EPISODE_SHOW_NOT_DOWNLOADED
        }

        screenModelScope.launchNonCancellable {
            setAnimeEpisodeFlags.awaitSetDownloadedFilter(anime, flag)
        }
    }

    /**
     * Sets the bookmark filter and requests an UI update.
     * @param state whether to display only bookmarked episodes or all episodes.
     */
    fun setBookmarkedFilter(state: TriState) {
        val anime = successState?.anime ?: return

        val flag = when (state) {
            TriState.DISABLED -> Anime.SHOW_ALL
            TriState.ENABLED_IS -> Anime.EPISODE_SHOW_BOOKMARKED
            TriState.ENABLED_NOT -> Anime.EPISODE_SHOW_NOT_BOOKMARKED
        }

        screenModelScope.launchNonCancellable {
            setAnimeEpisodeFlags.awaitSetBookmarkFilter(anime, flag)
        }
    }

    /**
     * Sets the fillermark filter and requests an UI update.
     * @param state whether to display only fillermarked episodes or all episodes.
     */
    fun setFillermarkedFilter(state: TriState) {
        val anime = successState?.anime ?: return

        val flag = when (state) {
            TriState.DISABLED -> Anime.SHOW_ALL
            TriState.ENABLED_IS -> Anime.EPISODE_SHOW_FILLERMARKED
            TriState.ENABLED_NOT -> Anime.EPISODE_SHOW_NOT_FILLERMARKED
        }

        screenModelScope.launchNonCancellable {
            setAnimeEpisodeFlags.awaitSetFillermarkFilter(anime, flag)
        }
    }

    /**
     * Sets the active display mode.
     * @param mode the mode to set.
     */
    fun setDisplayMode(mode: Long) {
        val anime = successState?.anime ?: return

        screenModelScope.launchNonCancellable {
            setAnimeEpisodeFlags.awaitSetDisplayMode(anime, mode)
        }
    }

    /**
     * Sets the sorting method and requests an UI update.
     * @param sort the sorting mode.
     */
    fun setSorting(sort: Long) {
        val anime = successState?.anime ?: return

        screenModelScope.launchNonCancellable {
            setAnimeEpisodeFlags.awaitSetSortingModeOrFlipOrder(anime, sort)
        }
    }

    /**
     * Sets whether previews are to be shown or not.
     * @param flag to show previews.
     */
    fun showEpisodePreviews(flag: Long) {
        val anime = successState?.anime ?: return

        screenModelScope.launchNonCancellable {
            setAnimeEpisodeFlags.awaitShowEpisodePreviews(anime, flag)
        }
    }

    /**
     * Sets whether summaries are to be shown or not.
     * @param flag to show summaries.
     */
    fun showEpisodeSummaries(flag: Long) {
        val anime = successState?.anime ?: return

        screenModelScope.launchNonCancellable {
            setAnimeEpisodeFlags.awaitShowEpisodeSummaries(anime, flag)
        }
    }

    fun setCurrentSettingsAsDefault(applyToExisting: Boolean) {
        val anime = successState?.anime ?: return
        screenModelScope.launchNonCancellable {
            libraryPreferences.setEpisodeSettingsDefault(anime)
            if (applyToExisting) {
                setAnimeDefaultEpisodeFlags.awaitAll()
            }
            snackbarHostState.showSnackbar(
                message = context.stringResource(AYMR.strings.episode_settings_updated),
            )
        }
    }

    /**
     * Sets the season download filter and requests an UI update.
     * @param state whether to display only downloaded seasons or all seasons.
     */
    fun setSeasonDownloadedFilter(state: TriState) {
        val anime = successState?.anime ?: return

        val flag = when (state) {
            TriState.DISABLED -> Anime.SHOW_ALL
            TriState.ENABLED_IS -> Anime.SEASON_SHOW_DOWNLOADED
            TriState.ENABLED_NOT -> Anime.SEASON_SHOW_NOT_DOWNLOADED
        }

        screenModelScope.launchNonCancellable {
            setAnimeSeasonFlags.awaitSetDownloadedFilter(anime, flag)
        }
    }

    /**
     * Sets the season seen filter and requests an UI update.
     * @param state whether to display only unseen seasons or all seasons.
     */
    fun setSeasonUnseenFilter(state: TriState) {
        val anime = successState?.anime ?: return

        val flag = when (state) {
            TriState.DISABLED -> Anime.SHOW_ALL
            TriState.ENABLED_IS -> Anime.SEASON_SHOW_UNSEEN
            TriState.ENABLED_NOT -> Anime.SEASON_SHOW_SEEN
        }

        screenModelScope.launchNonCancellable {
            setAnimeSeasonFlags.awaitSetUnseenFilter(anime, flag)
        }
    }

    /**
     * Sets the season started filter and requests an UI update.
     * @param state whether to display only started seasons or all seasons.
     */
    fun setSeasonStartedFilter(state: TriState) {
        val anime = successState?.anime ?: return

        val flag = when (state) {
            TriState.DISABLED -> Anime.SHOW_ALL
            TriState.ENABLED_IS -> Anime.SEASON_SHOW_STARTED
            TriState.ENABLED_NOT -> Anime.SEASON_SHOW_NOT_STARTED
        }

        screenModelScope.launchNonCancellable {
            setAnimeSeasonFlags.awaitSetStartedFilter(anime, flag)
        }
    }

    /**
     * Sets the season bookmarked filter and requests an UI update.
     * @param state whether to display only bookmarked seasons or all seasons.
     */
    fun setSeasonBookmarkedFilter(state: TriState) {
        val anime = successState?.anime ?: return

        val flag = when (state) {
            TriState.DISABLED -> Anime.SHOW_ALL
            TriState.ENABLED_IS -> Anime.SEASON_SHOW_BOOKMARKED
            TriState.ENABLED_NOT -> Anime.SEASON_SHOW_NOT_BOOKMARKED
        }

        screenModelScope.launchNonCancellable {
            setAnimeSeasonFlags.awaitSetBookmarkedFilter(anime, flag)
        }
    }

    /**
     * Sets the season fillermarked filter and requests an UI update.
     * @param state whether to display only fillermarked seasons or all seasons.
     */
    fun setSeasonFillermarkedFilter(state: TriState) {
        val anime = successState?.anime ?: return

        val flag = when (state) {
            TriState.DISABLED -> Anime.SHOW_ALL
            TriState.ENABLED_IS -> Anime.SEASON_SHOW_FILLERMARKED
            TriState.ENABLED_NOT -> Anime.SEASON_SHOW_NOT_FILLERMARKED
        }

        screenModelScope.launchNonCancellable {
            setAnimeSeasonFlags.awaitSetFillermarkedFilter(anime, flag)
        }
    }

    /**
     * Sets the season completed filter and requests an UI update.
     * @param state whether to display only completed seasons or all seasons.
     */
    fun setSeasonCompletedFilter(state: TriState) {
        val anime = successState?.anime ?: return

        val flag = when (state) {
            TriState.DISABLED -> Anime.SHOW_ALL
            TriState.ENABLED_IS -> Anime.SEASON_SHOW_COMPLETED
            TriState.ENABLED_NOT -> Anime.SEASON_SHOW_NOT_COMPLETED
        }

        screenModelScope.launchNonCancellable {
            setAnimeSeasonFlags.awaitSetCompletedFilter(anime, flag)
        }
    }

    /**
     * Sets the season sorting method and requests an UI update.
     * @param sort the sorting mode.
     */
    fun setSeasonSorting(sort: Long) {
        val anime = successState?.anime ?: return

        screenModelScope.launchNonCancellable {
            setAnimeSeasonFlags.awaitSetSortingModeOrFlipOrder(anime, sort)
        }
    }

    /**
     * Sets the season grid display method and requests an UI update.
     * @param mode the display mode.
     */
    fun setSeasonDisplayGridMode(mode: SeasonDisplayMode) {
        val anime = successState?.anime ?: return

        screenModelScope.launchNonCancellable {
            setAnimeSeasonFlags.awaitSetGridMode(anime, mode)
        }
    }

    /**
     * Sets the season grid size and requests an UI update.
     * @param size the size.
     */
    fun setSeasonDisplayGridSize(size: Int) {
        val anime = successState?.anime ?: return

        screenModelScope.launchNonCancellable {
            setAnimeSeasonFlags.awaitSetGridSize(anime, size)
        }
    }

    /**
     * Sets the season download overlay and requests an UI update.
     * @param visible the visibility.
     */
    fun setSeasonDownloadOverlay(visible: Boolean) {
        val anime = successState?.anime ?: return

        screenModelScope.launchNonCancellable {
            setAnimeSeasonFlags.awaitSetDownloadedOverlay(anime, visible)
        }
    }

    /**
     * Sets the season unseen overlay and requests an UI update.
     * @param visible the visibility.
     */
    fun setSeasonUnseenOverlay(visible: Boolean) {
        val anime = successState?.anime ?: return

        screenModelScope.launchNonCancellable {
            setAnimeSeasonFlags.awaitSetUnseenOverlay(anime, visible)
        }
    }

    /**
     * Sets the season local overlay and requests an UI update.
     * @param visible the visibility.
     */
    fun setSeasonLocalOverlay(visible: Boolean) {
        val anime = successState?.anime ?: return

        screenModelScope.launchNonCancellable {
            setAnimeSeasonFlags.awaitSetLocalOverlay(anime, visible)
        }
    }

    /**
     * Sets the season lang overlay and requests an UI update.
     * @param visible the visibility.
     */
    fun setSeasonLangOverlay(visible: Boolean) {
        val anime = successState?.anime ?: return

        screenModelScope.launchNonCancellable {
            setAnimeSeasonFlags.awaitSetLangOverlay(anime, visible)
        }
    }

    /**
     * Sets the season continue overlay and requests an UI update.
     * @param visible the visibility.
     */
    fun setSeasonContinueOverlay(visible: Boolean) {
        val anime = successState?.anime ?: return

        screenModelScope.launchNonCancellable {
            setAnimeSeasonFlags.awaitSetContinueOverlay(anime, visible)
        }
    }

    /**
     * Sets the active season display mode.
     * @param mode the mode to set.
     */
    fun setSeasonDisplayMode(mode: Long) {
        val anime = successState?.anime ?: return

        screenModelScope.launchNonCancellable {
            setAnimeSeasonFlags.awaitSetDisplayMode(anime, mode)
        }
    }

    fun setSeasonCurrentSettingsAsDefault(applyToExisting: Boolean) {
        val anime = successState?.anime ?: return

        screenModelScope.launchNonCancellable {
            libraryPreferences.setSeasonSettingsDefault(anime)
            if (applyToExisting) {
                setAnimeDefaultSeasonFlags.awaitAll()
            }
            snackbarHostState.showSnackbar(
                message = context.stringResource(AYMR.strings.season_settings_updated),
            )
        }
    }

    fun toggleSelection(
        item: EpisodeList.Item,
        selected: Boolean,
        userSelected: Boolean = false,
        fromLongPress: Boolean = false,
    ) {
        updateSuccessState { successState ->
            val newEpisodes = successState.processedEpisodes.toMutableList().apply {
                val selectedIndex = successState.processedEpisodes.indexOfFirst { it.id == item.episode.id }
                if (selectedIndex < 0) return@apply

                val selectedItem = get(selectedIndex)
                if ((selectedItem.selected && selected) || (!selectedItem.selected && !selected)) return@apply

                val firstSelection = none { it.selected }
                set(selectedIndex, selectedItem.copy(selected = selected))
                selectedEpisodeIds.addOrRemove(item.id, selected)

                if (selected && userSelected && fromLongPress) {
                    if (firstSelection) {
                        selectedPositions[0] = selectedIndex
                        selectedPositions[1] = selectedIndex
                    } else {
                        // Try to select the items in-between when possible
                        val range: IntRange
                        if (selectedIndex < selectedPositions[0]) {
                            range = selectedIndex + 1..<selectedPositions[0]
                            selectedPositions[0] = selectedIndex
                        } else if (selectedIndex > selectedPositions[1]) {
                            range = (selectedPositions[1] + 1)..<selectedIndex
                            selectedPositions[1] = selectedIndex
                        } else {
                            // Just select itself
                            range = IntRange.EMPTY
                        }

                        range.forEach {
                            val inbetweenItem = get(it)
                            if (!inbetweenItem.selected) {
                                selectedEpisodeIds.add(inbetweenItem.id)
                                set(it, inbetweenItem.copy(selected = true))
                            }
                        }
                    }
                } else if (userSelected && !fromLongPress) {
                    if (!selected) {
                        if (selectedIndex == selectedPositions[0]) {
                            selectedPositions[0] = indexOfFirst { it.selected }
                        } else if (selectedIndex == selectedPositions[1]) {
                            selectedPositions[1] = indexOfLast { it.selected }
                        }
                    } else {
                        if (selectedIndex < selectedPositions[0]) {
                            selectedPositions[0] = selectedIndex
                        } else if (selectedIndex > selectedPositions[1]) {
                            selectedPositions[1] = selectedIndex
                        }
                    }
                }
            }
            successState.copy(episodes = newEpisodes)
        }
    }

    fun toggleAllSelection(selected: Boolean) {
        updateSuccessState { successState ->
            val newEpisodes = successState.episodes.map {
                selectedEpisodeIds.addOrRemove(it.id, selected)
                it.copy(selected = selected)
            }
            selectedPositions[0] = -1
            selectedPositions[1] = -1
            successState.copy(episodes = newEpisodes)
        }
    }

    fun invertSelection() {
        updateSuccessState { successState ->
            val newEpisodes = successState.episodes.map {
                selectedEpisodeIds.addOrRemove(it.id, !it.selected)
                it.copy(selected = !it.selected)
            }
            selectedPositions[0] = -1
            selectedPositions[1] = -1
            successState.copy(episodes = newEpisodes)
        }
    }

    // Episodes list - end

    // Related anime - start

    private fun observeRelatedAnime() {
        screenModelScope.launchIO {
            getRelatedAnime.subscribe(animeId)
                .flowWithLifecycle(lifecycle)
                .distinctUntilChanged()
                .collectLatest { relations ->
                    updateSuccessState { it.copy(relatedAnime = relations) }
                }
        }
    }

    fun syncRelatedAnime(forceRefresh: Boolean = false) {
        val state = successState ?: return
        if (!state.source.supportsRelatedAnime) return

        screenModelScope.launchIO {
            updateSuccessState { it.copy(isLoadingRelatedAnime = true) }
            try {
                syncRelatedAnimeWithSource.await(state.anime, forceRefresh)
            } catch (e: Throwable) {
                logcat(LogPriority.ERROR, e) { "Failed to fetch related anime" }
            } finally {
                updateSuccessState { it.copy(isLoadingRelatedAnime = false) }
            }
        }
    }

    // Related anime - end

    // Track sheet - start

    private fun observeTrackers() {
        val anime = successState?.anime ?: return

        screenModelScope.launchIO {
            combine(
                getTracks.subscribe(anime.id).catch { logcat(LogPriority.ERROR, it) },
                trackerManager.loggedInTrackersFlow(),
            ) { animeTracks, loggedInTrackers ->
                // Show only if the service supports this manga's source
                val supportedTrackers = loggedInTrackers.filter {
                    (it as? EnhancedAnimeTracker)?.accept(source!!) ?: true
                }
                val supportedTrackerIds = supportedTrackers.map { it.id }.toHashSet()
                val supportedTrackerTracks = animeTracks.filter { it.trackerId in supportedTrackerIds }
                supportedTrackerTracks.size to supportedTrackers.isNotEmpty()
            }
                .flowWithLifecycle(lifecycle)
                .distinctUntilChanged()
                .collectLatest { (trackingCount, hasLoggedInTrackers) ->
                    updateSuccessState {
                        it.copy(
                            trackingCount = trackingCount,
                            hasLoggedInTrackers = hasLoggedInTrackers,
                        )
                    }
                }
        }

        screenModelScope.launchIO {
            combine(
                getTracks.subscribe(anime.id).catch { logcat(LogPriority.ERROR, it) },
                trackerManager.loggedInTrackersFlow(),
            ) { animeTracks, loggedInTrackers ->
                loggedInTrackers
                    .map { service -> AnimeTrackItem(animeTracks.find { it.trackerId == service.id }, service) }
            }
                .distinctUntilChanged()
                .collectLatest { trackItems ->
                    updateAiringTime(anime, trackItems, manualFetch = false)
                }
        }
    }

    private suspend fun updateAiringTime(
        anime: Anime,
        trackItems: List<AnimeTrackItem>,
        manualFetch: Boolean,
    ) {
        // Runs on every tracked-anime page open: a network, parse
        // or DB-write failure keeps the stored airing data instead
        // of escaping the collector launch and crashing.
        try {
            val airingEpisodeData = AniChartApi().loadAiringTime(anime, trackItems, manualFetch)
            setAnimeViewerFlags.awaitSetNextEpisodeAiring(anime.id, airingEpisodeData)
            updateSuccessState { it.copy(nextAiringEpisode = airingEpisodeData) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Failed to update airing time animeId=${anime.id}" }
        }
    }

    // Track sheet - end

    sealed interface Dialog {
        data class ChangeCategory(
            val anime: Anime,
            val initialSelection: ImmutableList<CheckboxState<Category>>,
        ) : Dialog
        data class DeleteEpisodes(val episodes: List<Episode>) : Dialog
        data class DuplicateAnime(val anime: Anime, val duplicate: Anime) : Dialog
        data class Migrate(val newAnime: Anime, val oldAnime: Anime) : Dialog
        data class SetAnimeFetchInterval(val anime: Anime) : Dialog
        data class ShowQualities(val episode: Episode, val anime: Anime, val source: AnimeSource) : Dialog

        /** Manual-match picker; null [candidates] means still searching. */
        data class ManualMatch(
            val candidates: List<WorkMatchCandidate>? = null,
            val loadFailed: Boolean = false,
            val query: String = "",
            /** Candidate whose confirm is saving; rows lock meanwhile. */
            val confirmingId: Long? = null,
            /** The last confirm failed to save; the list stays up. */
            val confirmFailed: Boolean = false,
            /** Candidate [confirmFailed] refers to, for the retry. */
            val failedCandidateId: Long? = null,
        ) : Dialog
        data object ChangeAnimeSkipIntro : Dialog
        data object EpisodeSettingsSheet : Dialog
        data object SeasonSettingsSheet : Dialog
        data object TrackSheet : Dialog
        data object FullImages : Dialog
    }

    fun dismissDialog() {
        updateSuccessState { it.copy(dialog = null) }
    }

    fun showDeleteEpisodeDialog(episodes: List<Episode>) {
        updateSuccessState { it.copy(dialog = Dialog.DeleteEpisodes(episodes)) }
    }

    fun showSettingsDialog() {
        updateSuccessState {
            when (it.anime.fetchType) {
                FetchType.Seasons -> it.copy(dialog = Dialog.SeasonSettingsSheet)
                FetchType.Episodes -> it.copy(dialog = Dialog.EpisodeSettingsSheet)
            }
        }
    }

    fun showTrackDialog() {
        updateSuccessState { it.copy(dialog = Dialog.TrackSheet) }
    }

    fun showImagesDialog() {
        updateSuccessState { it.copy(dialog = Dialog.FullImages) }
    }

    fun showMigrateDialog(duplicate: Anime) {
        val anime = successState?.anime ?: return
        updateSuccessState { it.copy(dialog = Dialog.Migrate(newAnime = anime, oldAnime = duplicate)) }
    }

    fun showAnimeSkipIntroDialog() {
        updateSuccessState { it.copy(dialog = Dialog.ChangeAnimeSkipIntro) }
    }

    private fun showQualitiesDialog(episode: Episode) {
        updateSuccessState { it.copy(dialog = Dialog.ShowQualities(episode, it.anime, it.source)) }
    }

    companion object {
        // Per-work background-refresh throttle (process-wide):
        // reopening a detail page refreshes its episode list at
        // most once per 30 minutes.
        private val lastAutoRefresh = java.util.concurrent.ConcurrentHashMap<Long, Long>()

        fun claimAutoRefresh(animeId: Long): Boolean {
            val now = System.currentTimeMillis()
            val last = lastAutoRefresh[animeId] ?: 0L
            if (now - last < 30 * 60 * 1000L) return false
            lastAutoRefresh[animeId] = now
            return true
        }
    }

    sealed interface State {
        @Immutable
        data object Loading : State

        @Immutable
        data class Success(
            val anime: Anime,
            val source: AnimeSource,
            val isFromSource: Boolean,
            val episodes: List<EpisodeList.Item>,
            val seasons: List<AnimeSeasonItem>,
            val trackingCount: Int = 0,
            val hasLoggedInTrackers: Boolean = false,
            val relatedAnime: List<AnimeRelationGroup> = emptyList(),
            val isLoadingRelatedAnime: Boolean = false,
            val isRefreshingData: Boolean = false,
            /**
             * Last episode/season fetch failure, shown as an
             * in-list state with retry/verify/other-sources
             * actions instead of a transient toast. Null after
             * a successful fetch.
             */
            val itemsFetchError: WorkItemsFetchError? = null,
            val dialog: Dialog? = null,
            val hasPromptedToAddBefore: Boolean = false,
            val metadata: tachiyomi.domain.work.model.WorkMetadata? = null,
            val verseRating: VerseWorkRatingState? = null,
            val verseLists: List<VerseListResponse> = emptyList(),
            val verseSignedIn: Boolean = false,
            /**
             * The one AniList id ratings may use: set only for an exact
             * (confidence 3) identity match. Null means ratings are
             * unavailable and nothing may be written against a guess.
             */
            val verseAnilistId: Long? = null,
            /** True once metadata + ratings resolution has finished. */
            val verseSocialResolved: Boolean = false,
            /**
             * True when the metadata lookup itself failed (network), as
             * opposed to honestly finding no match: ratings then offer
             * Retry, which re-runs the whole identity resolution.
             */
            val verseMetadataFailed: Boolean = false,
            /**
             * Incremented every time a social load lands, success
             * or failure, including landings whose values equal
             * the previous state: the social section keys its
             * Retry feedback on it, so a retry that republishes
             * identical state still re-enables the button instead
             * of wedging it until a timeout.
             */
            val verseSocialGeneration: Int = 0,
            /**
             * True when providers answered but no exact identity
             * exists for this title — no match at all, or only a
             * guarded one whose enrichment stays hidden: the page
             * offers the manual-match picker instead of a Retry
             * that can never succeed.
             */
            val metadataUnmatched: Boolean = false,
            val trackItems: List<AnimeTrackItem> = emptyList(),
            val nextAiringEpisode: Pair<Int, Long> = Pair(
                anime.nextEpisodeToAir,
                anime.nextEpisodeAiringAt,
            ),
        ) : State {

            val processedSeasons by lazy {
                seasons.applySeasonFilters(anime).toList()
            }

            val processedEpisodes by lazy {
                episodes.applyFilters(anime).toList()
            }

            /**
             * The episode Continue opens, computed with the exact filters +
             * sorting logic the player action uses. Label, highlight, and
             * action all read this one value so they can never diverge.
             */
            val nextUnseenEpisode: Episode? by lazy {
                episodes.getNextUnseen(anime)
            }

            /** First episode in watching order (list order, filters applied). */
            val firstEpisode: Episode? by lazy {
                if (anime.sortDescending()) {
                    processedEpisodes.lastOrNull()?.episode
                } else {
                    processedEpisodes.firstOrNull()?.episode
                }
            }

            val hasSeenAnyEpisode: Boolean by lazy {
                episodes.any { it.episode.seen }
            }

            val episodeListItems by lazy {
                processedEpisodes.insertSeparators { before, after ->
                    val (lowerEpisode, higherEpisode) = if (anime.sortDescending()) {
                        after to before
                    } else {
                        before to after
                    }
                    if (higherEpisode == null) return@insertSeparators null

                    if (lowerEpisode == null) {
                        floor(higherEpisode.episode.episodeNumber)
                            .toInt()
                            .minus(1)
                            .coerceAtLeast(0)
                    } else {
                        calculateEpisodeGap(higherEpisode.episode, lowerEpisode.episode)
                    }
                        .takeIf { it > 0 }
                        ?.let { missingCount ->
                            EpisodeList.MissingCount(
                                id = "${lowerEpisode?.id}-${higherEpisode.id}",
                                count = missingCount,
                            )
                        }
                }
            }

            val trackingAvailable: Boolean
                get() = trackItems.isNotEmpty()

            val airingEpisodeNumber: Double
                get() = nextAiringEpisode.first.toDouble()

            val airingTime: Long
                get() = nextAiringEpisode.second.times(1000L).minus(
                    Calendar.getInstance().timeInMillis,
                )
            val showPreviews: Boolean
                get() = anime.showPreviews()

            val showSummaries: Boolean
                get() = anime.showSummaries()

            /**
             * Applies the view filters to the list of episodes obtained from the database.
             * @return an observable of the list of episodes filtered and sorted.
             */
            private fun List<EpisodeList.Item>.applyFilters(anime: Anime): Sequence<EpisodeList.Item> {
                val isLocalAnime = anime.isLocal()
                val unseenFilter = anime.unseenFilter
                val downloadedFilter = anime.downloadedFilter
                val bookmarkedFilter = anime.bookmarkedFilter
                val fillermarkedFilter = anime.fillermarkedFilter
                return asSequence()
                    .filter { (episode) -> applyFilter(unseenFilter) { !episode.seen } }
                    .filter { (episode) -> applyFilter(bookmarkedFilter) { episode.bookmark } }
                    .filter { (episode) -> applyFilter(fillermarkedFilter) { episode.fillermark } }
                    .filter { applyFilter(downloadedFilter) { it.isDownloaded || isLocalAnime } }
                    .sortedWith { (episode1), (episode2) ->
                        getEpisodeSort(anime).invoke(
                            episode1,
                            episode2,
                        )
                    }
            }

            private fun List<AnimeSeasonItem>.applySeasonFilters(anime: Anime): Sequence<AnimeSeasonItem> {
                val unseenFilter = anime.seasonUnseenFilter
                val downloadedFilter = anime.seasonDownloadedFilter
                val startedFilter = anime.seasonStartedFilter
                val completedFilter = anime.seasonCompletedFilter
                val bookmarkedFilter = anime.seasonBookmarkedFilter
                val fillermarkedFilter = anime.seasonFillermarkedFilter

                val comparator = getSeasonSortComparator(anime)
                    .let { if (anime.seasonSortDescending()) it.reversed() else it }
                    .thenComparator(seasonSortAlphabetically)

                return asSequence()
                    .filter { (season) -> applyFilter(unseenFilter) { !season.seen } }
                    .filter { (season) -> applyFilter(startedFilter) { season.hasStarted } }
                    .filter { (season) ->
                        applyFilter(completedFilter) { season.anime.status.toInt() == SAnime.COMPLETED }
                    }
                    .filter { (season) -> applyFilter(bookmarkedFilter) { season.hasBookmarks } }
                    .filter { (season) -> applyFilter(fillermarkedFilter) { season.hasFillermarks } }
                    .filter { applyFilter(downloadedFilter) { it.downloadCount > 0 || it.seasonAnime.anime.isLocal() } }
                    .sortedWith(compareBy(comparator) { it.seasonAnime })
                    .map {
                        val itemAnime = it.seasonAnime.anime
                        AnimeSeasonItem(
                            seasonAnime = it.seasonAnime,
                            downloadCount = if (anime.seasonDownloadedOverlay) it.downloadCount else -1L,
                            unseenCount = if (anime.seasonUnseenOverlay) it.unseenCount else -1L,
                            isLocal = anime.seasonLocalOverlay && it.isLocal,
                            sourceLanguage = if (anime.seasonLangOverlay) it.sourceLanguage else "",
                            showContinueOverlay =
                            anime.seasonContinueOverlay &&
                                it.unseenCount > 0 &&
                                itemAnime.fetchType == FetchType.Episodes,
                        )
                    }
            }
        }
    }
}

@Immutable
sealed class EpisodeList {
    @Immutable
    data class MissingCount(
        val id: String,
        val count: Int,
    ) : EpisodeList()

    @Immutable
    data class Item(
        val episode: Episode,
        val downloadState: AnimeDownload.State,
        val downloadProgress: Int,
        val selected: Boolean = false,
    ) : EpisodeList() {
        val id = episode.id
        val isDownloaded = downloadState == AnimeDownload.State.DOWNLOADED
    }
}
