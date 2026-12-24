package eu.kanade.tachiyomi.ui.entries.manga

import android.content.Context
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.util.fastAny
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.flowWithLifecycle
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.core.preference.asState
import eu.kanade.core.util.addOrRemove
import eu.kanade.core.util.insertSeparators
import eu.kanade.domain.entries.manga.interactor.GetExcludedScanlators
import eu.kanade.domain.entries.manga.interactor.SetExcludedScanlators
import eu.kanade.domain.entries.manga.interactor.UpdateManga
import eu.kanade.domain.entries.manga.model.chaptersFiltered
import eu.kanade.domain.entries.manga.model.downloadedFilter
import eu.kanade.domain.entries.manga.model.toSManga
import eu.kanade.domain.items.chapter.interactor.GetAvailableScanlators
import eu.kanade.domain.items.chapter.interactor.SetReadStatus
import eu.kanade.domain.items.chapter.interactor.SyncChaptersWithSource
import eu.kanade.domain.items.chapter.model.toSChapter
import eu.kanade.domain.track.manga.interactor.AddMangaTracks
import eu.kanade.domain.track.manga.interactor.RefreshMangaTracks
import eu.kanade.domain.track.manga.interactor.TrackChapter
import eu.kanade.domain.track.model.AutoTrackState
import eu.kanade.domain.track.service.TrackPreferences
import eu.kanade.presentation.entries.DownloadAction
import eu.kanade.presentation.entries.manga.components.ChapterDownloadAction
import eu.kanade.presentation.util.formattedMessage
import eu.kanade.presentation.work.WorkItemsFetchError
import eu.kanade.presentation.work.classifyWorkItemsFetchError
import eu.kanade.tachiyomi.data.backend.VerseAuthManager
import eu.kanade.tachiyomi.data.backend.VerseRateResult
import eu.kanade.tachiyomi.data.backend.VerseSocialRepository
import eu.kanade.tachiyomi.data.backend.VerseWorkRatingState
import eu.kanade.tachiyomi.data.download.manga.MangaDownloadCache
import eu.kanade.tachiyomi.data.download.manga.MangaDownloadManager
import eu.kanade.tachiyomi.data.download.manga.model.MangaDownload
import eu.kanade.tachiyomi.data.metadata.WorkMetadataService
import eu.kanade.tachiyomi.data.track.EnhancedMangaTracker
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.MangaSource
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import eu.kanade.tachiyomi.util.chapter.getNextUnread
import eu.kanade.tachiyomi.util.removeCovers
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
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
import mihon.domain.items.chapter.interactor.FilterChaptersForDownload
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.preference.CheckboxState
import tachiyomi.core.common.preference.TriState
import tachiyomi.core.common.preference.mapAsCheckboxState
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.lang.launchNonCancellable
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.lang.withUIContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.backend.model.VerseListResponse
import tachiyomi.domain.category.manga.interactor.GetMangaCategories
import tachiyomi.domain.category.manga.interactor.SetMangaCategories
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.entries.applyFilter
import tachiyomi.domain.entries.manga.interactor.GetDuplicateLibraryManga
import tachiyomi.domain.entries.manga.interactor.GetMangaWithChapters
import tachiyomi.domain.entries.manga.interactor.SetMangaChapterFlags
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.entries.manga.model.MangaUpdate
import tachiyomi.domain.entries.manga.repository.MangaRepository
import tachiyomi.domain.items.chapter.interactor.SetMangaDefaultChapterFlags
import tachiyomi.domain.items.chapter.interactor.UpdateChapter
import tachiyomi.domain.items.chapter.model.Chapter
import tachiyomi.domain.items.chapter.model.ChapterUpdate
import tachiyomi.domain.items.chapter.model.NoChaptersException
import tachiyomi.domain.items.chapter.service.calculateChapterGap
import tachiyomi.domain.items.chapter.service.getChapterSort
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.source.manga.service.MangaSourceManager
import tachiyomi.domain.track.manga.interactor.GetMangaTracks
import tachiyomi.domain.work.model.WorkMatchCandidate
import tachiyomi.domain.work.model.WorkMetadata
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_add
import tachiyomi.i18n.action_delete
import tachiyomi.i18n.action_ok
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.i18n.aniyomi.snack_add_to_manga_library
import tachiyomi.i18n.aniyomi.trackers_updated_summary_manga
import tachiyomi.i18n.chapter_settings_updated
import tachiyomi.i18n.confirm_tracker_update
import tachiyomi.i18n.delete_downloads_for_manga
import tachiyomi.i18n.no_chapters_error
import tachiyomi.i18n.track_error
import tachiyomi.i18n.verse_added_to_list
import tachiyomi.i18n.verse_work_list_failed
import tachiyomi.i18n.verse_work_rating_failed
import tachiyomi.source.local.entries.manga.isLocal
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.floor

class MangaScreenModel(
    private val context: Context,
    private val lifecycle: Lifecycle,
    private val mangaId: Long,
    private val isFromSource: Boolean,
    private val libraryPreferences: LibraryPreferences = Injekt.get(),
    private val trackPreferences: TrackPreferences = Injekt.get(),
    readerPreferences: ReaderPreferences = Injekt.get(),
    private val trackerManager: TrackerManager = Injekt.get(),
    private val trackChapter: TrackChapter = Injekt.get(),
    private val downloadManager: MangaDownloadManager = Injekt.get(),
    private val downloadCache: MangaDownloadCache = Injekt.get(),
    private val getMangaAndChapters: GetMangaWithChapters = Injekt.get(),
    private val getDuplicateLibraryManga: GetDuplicateLibraryManga = Injekt.get(),
    private val getAvailableScanlators: GetAvailableScanlators = Injekt.get(),
    private val getExcludedScanlators: GetExcludedScanlators = Injekt.get(),
    private val setExcludedScanlators: SetExcludedScanlators = Injekt.get(),
    private val setMangaChapterFlags: SetMangaChapterFlags = Injekt.get(),
    private val setMangaDefaultChapterFlags: SetMangaDefaultChapterFlags = Injekt.get(),
    private val setReadStatus: SetReadStatus = Injekt.get(),
    private val updateChapter: UpdateChapter = Injekt.get(),
    private val updateManga: UpdateManga = Injekt.get(),
    private val syncChaptersWithSource: SyncChaptersWithSource = Injekt.get(),
    private val getCategories: GetMangaCategories = Injekt.get(),
    private val getTracks: GetMangaTracks = Injekt.get(),
    private val addTracks: AddMangaTracks = Injekt.get(),
    private val setMangaCategories: SetMangaCategories = Injekt.get(),
    private val mangaRepository: MangaRepository = Injekt.get(),
    private val filterChaptersForDownload: FilterChaptersForDownload = Injekt.get(),
    private val workMetadataService: WorkMetadataService = Injekt.get(),
    private val verseSocialRepository: VerseSocialRepository = Injekt.get(),
    private val verseAuthManager: VerseAuthManager = Injekt.get(),
    val snackbarHostState: SnackbarHostState = SnackbarHostState(),
) : StateScreenModel<MangaScreenModel.State>(State.Loading) {

    private val successState: State.Success?
        get() = state.value as? State.Success

    val manga: Manga?
        get() = successState?.manga

    val source: MangaSource?
        get() = successState?.source

    private val isFavorited: Boolean
        get() = manga?.favorite ?: false

    private val allChapters: List<ChapterList.Item>?
        get() = successState?.chapters

    private val filteredChapters: List<ChapterList.Item>?
        get() = successState?.processedChapters

    val chapterSwipeStartAction = libraryPreferences.swipeChapterEndAction().get()
    val chapterSwipeEndAction = libraryPreferences.swipeChapterStartAction().get()
    var autoTrackState = trackPreferences.autoUpdateTrackOnMarkRead().get()

    private val skipFiltered by readerPreferences.skipFiltered().asState(screenModelScope)

    val isUpdateIntervalEnabled =
        LibraryPreferences.ENTRY_OUTSIDE_RELEASE_PERIOD in libraryPreferences.autoUpdateItemRestrictions().get()

    private val selectedPositions: Array<Int> = arrayOf(-1, -1) // first and last selected index in list
    private val selectedChapterIds: HashSet<Long> = HashSet()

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
        get() = successState?.trackingAvailable == true && trackPreferences.trackOnAddingToLibrary().get()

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
                getMangaAndChapters.subscribe(mangaId, applyScanlatorFilter = true).distinctUntilChanged(),
                downloadCache.changes,
                downloadManager.queueState,
            ) { mangaAndChapters, _, _ -> mangaAndChapters }
                .flowWithLifecycle(lifecycle)
                .collectLatest { (manga, chapters) ->
                    updateSuccessState {
                        it.copy(
                            manga = manga,
                            chapters = chapters.toChapterListItems(manga),
                        )
                    }
                }
        }

        // Raw chapter total (before the scanlator filter) so the page can
        // tell "no chapters yet" apart from "your filter hides them all".
        screenModelScope.launchIO {
            getMangaAndChapters.subscribe(mangaId, applyScanlatorFilter = false)
                .flowWithLifecycle(lifecycle)
                .collectLatest { (_, rawChapters) ->
                    updateSuccessState {
                        it.copy(rawChapterCount = rawChapters.size)
                    }
                }
        }

        screenModelScope.launchIO {
            getExcludedScanlators.subscribe(mangaId)
                .flowWithLifecycle(lifecycle)
                .distinctUntilChanged()
                .collectLatest { excludedScanlators ->
                    updateSuccessState {
                        it.copy(excludedScanlators = excludedScanlators)
                    }
                }
        }

        screenModelScope.launchIO {
            getAvailableScanlators.subscribe(mangaId)
                .flowWithLifecycle(lifecycle)
                .distinctUntilChanged()
                .collectLatest { availableScanlators ->
                    updateSuccessState {
                        it.copy(availableScanlators = availableScanlators)
                    }
                }
        }

        observeDownloads()
        loadWorkMetadata()

        screenModelScope.launchIO {
            val manga = getMangaAndChapters.awaitManga(mangaId)
            val chapters = getMangaAndChapters.awaitChapters(mangaId, applyScanlatorFilter = true)
                .toChapterListItems(manga)
            val rawChapterCount = getMangaAndChapters.awaitChapters(mangaId, applyScanlatorFilter = false).size

            if (!manga.favorite) {
                setMangaDefaultChapterFlags.await(manga)
            }

            val needRefreshInfo = !manga.initialized
            // Chapters hidden by the scanlator filter are not missing:
            // refetching the source cannot unhide them.
            val needRefreshChapter = rawChapterCount == 0
            // A cached list was never refreshed on re-entry, so a
            // newly released chapter simply never appeared.
            // Refresh in the background (list stays visible),
            // throttled per work so reopening does not hammer
            // the source.
            val staleRefreshChapter = rawChapterCount > 0 && claimAutoRefresh(mangaId)

            // Show what we have earlier
            mutableState.update {
                State.Success(
                    manga = manga,
                    source = Injekt.get<MangaSourceManager>().getOrStub(manga.source),
                    isFromSource = isFromSource,
                    chapters = chapters,
                    availableScanlators = getAvailableScanlators.await(mangaId),
                    excludedScanlators = getExcludedScanlators.await(mangaId),
                    rawChapterCount = rawChapterCount,
                    isRefreshingData = needRefreshInfo || needRefreshChapter || staleRefreshChapter,
                    dialog = null,
                )
            }

            // Start observe tracking since it only needs mangaId
            observeTrackers()

            // Fetch info-chapters when needed
            if (screenModelScope.isActive &&
                (needRefreshInfo || needRefreshChapter || staleRefreshChapter)
            ) {
                fetchFromSource(
                    fetchDetails = needRefreshInfo,
                    fetchChapters = needRefreshChapter || staleRefreshChapter,
                )
            }

            // Initial loading finished
            updateSuccessState { it.copy(isRefreshingData = false) }
        }
    }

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
            val manga = getMangaAndChapters.awaitManga(mangaId)
            var fingerprint = workMetadataFingerprint(manga)
            val result = workMetadataService.getMetadataResult(
                title = manga.title,
                isAnime = false,
                anilistId = manga.anilistId,
                entrySourceId = manga.source,
                entryUrl = manga.url,
            )
            val metadata = (result as? WorkMetadataService.MetadataResult.Success)?.metadata
            // A stored id the service definitively rejected (by-id
            // title mismatch or 404) is cleared from the entry, or
            // every future open repeats the purge/refetch cycle.
            // Transport failures never reach this branch. The
            // clear itself happens in the publish phase below,
            // under the stale-landing guard.
            val storedIdRejected = when (result) {
                is WorkMetadataService.MetadataResult.Success -> result.storedIdRejected
                is WorkMetadataService.MetadataResult.NoMatch -> result.storedIdRejected
                is WorkMetadataService.MetadataResult.Failure -> result.storedIdRejected
            }
            // Ratings attach to identity, so they need the exact-match
            // id only. A stored id keys ratings only when this load
            // revalidated it exact (the service returns by-id metadata
            // at confidence 3 or not at all); on failure nothing was
            // revalidated, so ratings stay unavailable with zero writes
            // until Retry re-runs the resolution.
            val confidentId = when (result) {
                is WorkMetadataService.MetadataResult.Success ->
                    metadata?.takeIf { it.matchConfidence == 3 }?.anilistId

                is WorkMetadataService.MetadataResult.Failure -> null

                is WorkMetadataService.MetadataResult.NoMatch -> null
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
                val current = getMangaAndChapters.awaitManga(mangaId)
                if (workMetadataFingerprint(current) != fingerprint) {
                    loadWorkMetadata()
                    return@withLock false
                }
                if (storedIdRejected && current.anilistId != null) {
                    updateManga.await(MangaUpdate(id = current.id, clearAnilistId = true))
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
                    val cleared = getMangaAndChapters.awaitManga(mangaId)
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
                        metadataUnmatched = result is WorkMetadataService.MetadataResult.NoMatch ||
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
                verseSocialRepository.ratingFetchGuard(manga.title, isAnime = false, it)
            }
            val sequenceAtFetch = confidentId?.let {
                verseSocialRepository.currentRatingSequence(manga.title, isAnime = false, it)
            } ?: 0L
            val accountAtFetch = verseAuthManager.currentUser?.id
            val rating = confidentId?.let {
                verseSocialRepository.ratingState(manga.title, isAnime = false, it)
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
                val current = getMangaAndChapters.awaitManga(mangaId)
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
                            manga.title,
                            isAnime = false,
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
                        verseMetadataFailed = result is WorkMetadataService.MetadataResult.Failure,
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
                                manga.title,
                                isAnime = false,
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
                // AniList id can never stick to this manga
                // permanently: "Naruto Shippuden" must never
                // persist "Naruto".
                if (matchedId != null &&
                    matchedId != current.anilistId &&
                    metadata.matchConfidence == 3
                ) {
                    updateManga.await(MangaUpdate(id = current.id, anilistId = matchedId))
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
                    val written = getMangaAndChapters.awaitManga(mangaId)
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
                        manga.title,
                        isAnime = false,
                        confidentId,
                    )
                    if (guardNow.inFlightTaps == 0) {
                        refetchRatingAfterIdentityChange(confidentId, manga.title, generation)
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
                    isAnime = false,
                    confidentId,
                )
                if (guard.inFlightTaps > 0) return@launchIO
                if (rereadGeneration == guard.settlementGeneration) return@launchIO
                rereadGeneration = guard.settlementGeneration
                val sequenceAtReread = verseSocialRepository.currentRatingSequence(
                    title,
                    isAnime = false,
                    confidentId,
                )
                val counterAtReread = ratingTapCounter.get()
                val accountAtReread = verseAuthManager.currentUser?.id
                val fresh = verseSocialRepository.ratingState(title, isAnime = false, confidentId)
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
                            isAnime = false,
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
                            isAnime = false,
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
                    isAnime = false,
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
            isAnime = false,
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
                isAnime = false,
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
            isAnime = false,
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
    private fun workMetadataFingerprint(manga: Manga): String {
        val proofKey = workMetadataService.manualMatchProofKey(
            title = manga.title,
            isAnime = false,
            anilistId = manga.anilistId,
            entrySourceId = manga.source,
            entryUrl = manga.url,
        )
        return listOf(
            manga.anilistId?.toString(),
            manga.title,
            manga.source.toString(),
            manga.url,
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
            val manga = getMangaAndChapters.awaitManga(mangaId)
            loadManualMatchCandidates(manga.title)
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
                    isAnime = false,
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
                val manga = getMangaAndChapters.awaitManga(mangaId)
                val result = workMetadataService.confirmManualMatch(
                    title = manga.title,
                    isAnime = false,
                    anilistId = candidate.anilistId,
                    entrySourceId = manga.source,
                    entryUrl = manga.url,
                )
                if (result is WorkMetadataService.MetadataResult.Success) {
                    // Serialized against a metadata load's publish/
                    // persist phases: the user's pick lands either
                    // before a load's guarded write (whose re-read
                    // then sees the new id and discards) or after it
                    // (and this confirm's reload then outranks it) —
                    // never underneath it.
                    workMetadataMutex.withLock {
                        updateManga.await(MangaUpdate(id = manga.id, anilistId = candidate.anilistId))
                    }
                    dismissDialog()
                    loadWorkMetadata()
                } else {
                    showConfirmFailed()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Failed to confirm manual match mangaId=$mangaId" }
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
            title = state.manga.title,
            isAnime = false,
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
            title = state.manga.title,
            isAnime = false,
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
                title = state.manga.title,
                isAnime = false,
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
                                verseRating = baselinePaintAtPaintTime(confidentId, state.manga.title, paintSnapshot),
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
                        launchRereadIfSkeletonWedged(confidentId, state.manga.title)
                    }
                    if (painted && accountCurrent && result.state.aggregateStale) {
                        refetchStaleRating(confidentId, tapCounter, state.manga.title)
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
                        title = state.manga.title,
                        isAnime = false,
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
                        title = state.manga.title,
                        isAnime = false,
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
                                        state.manga.title,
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
                            title = state.manga.title,
                            isAnime = false,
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
                                verseRating = baselinePaintAtPaintTime(confidentId, state.manga.title, paintSnapshot),
                                verseSocialResolved = true,
                            )
                        } else if (terminalRepaint &&
                            it.verseAnilistId == confidentId &&
                            ratingTapCounter.get() == counterSnapshot
                        ) {
                            painted = true
                            it.copy(
                                verseRating = baselinePaintAtPaintTime(confidentId, state.manga.title, paintSnapshot),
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
                                    title = state.manga.title,
                                    isAnime = false,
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
                        launchRereadIfSkeletonWedged(confidentId, state.manga.title)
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
                title = state.manga.title,
                isAnime = false,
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
                    title = state.manga.title,
                    isAnime = false,
                    anilistId = confidentId,
                )
                if (guard.inFlightTaps == 0) {
                    repaintTerminalRating(
                        confidentId = confidentId,
                        title = state.manga.title,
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
            val refreshed = verseSocialRepository.ratingState(title, isAnime = false, confidentId)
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
                title = state.manga.title,
                isAnime = false,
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
                title = state.manga.title,
                isAnime = false,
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

    /** Clears every chapter filter (read/downloaded/bookmarked/scanlator). */
    fun clearFilters() {
        setUnreadFilter(TriState.DISABLED)
        setDownloadedFilter(TriState.DISABLED)
        setBookmarkedFilter(TriState.DISABLED)
        setExcludedScanlators(emptySet())
    }

    fun fetchAllFromSource(manualFetch: Boolean = true) {
        screenModelScope.launch {
            updateSuccessState { it.copy(isRefreshingData = true) }
            fetchFromSource(
                fetchDetails = true,
                fetchChapters = true,
                manualFetch = manualFetch,
            )
            updateSuccessState { it.copy(isRefreshingData = false) }
        }
        // Pull-to-refresh also re-runs identity resolution, so a
        // metadata failure recovers without leaving the page.
        // The fetch re-runs it again after its details write
        // lands, in case the source renamed the entry.
        loadWorkMetadata()
    }

    // Manga info - start

    /*
     * Fetch manga information from source.
     */

    /**
     * Single lib 1.6 update call for details and/or chapters. Legacy sources keep
     * independent failure domains via the shim; a source whose single request
     * fails reports once, through the chapters error path when chapters were
     * requested (it also refreshes state), otherwise the details path.
     */
    private suspend fun fetchFromSource(
        fetchDetails: Boolean,
        fetchChapters: Boolean,
        manualFetch: Boolean = false,
    ) {
        val state = successState ?: return
        val update = try {
            withIOContext {
                state.source.getMangaUpdate(
                    state.manga.toSManga(),
                    getMangaAndChapters.awaitChapters(mangaId).map { it.toSChapter() },
                    fetchDetails = fetchDetails,
                    fetchChapters = fetchChapters,
                )
            }
        } catch (e: Throwable) {
            if (fetchChapters) {
                onFetchChaptersError(e, manualFetch)
            } else {
                onFetchMangaError(e)
            }
            return
        }

        if (fetchDetails) {
            var detailsWritten = false
            try {
                withIOContext {
                    updateManga.awaitUpdateFromSource(state.manga, update.manga(), manualFetch)
                }
                detailsWritten = true
            } catch (e: Throwable) {
                onFetchMangaError(e)
            }
            if (detailsWritten) {
                // The details write may have renamed the entry:
                // re-resolve identity against the written title
                // now, instead of leaving the page on a verdict
                // reached for the pre-fetch title. The load that
                // ran before the fetch can land first and still
                // be outranked by this one — generation
                // discipline makes the extra call safe.
                loadWorkMetadata()
            }
        }

        if (fetchChapters) {
            try {
                withIOContext {
                    val newChapters = syncChaptersWithSource.await(
                        update.chapters(),
                        state.manga,
                        state.source,
                        manualFetch,
                    )

                    if (manualFetch) {
                        downloadNewChapters(newChapters)
                    }
                }
                updateSuccessState { it.copy(itemsFetchError = null) }
            } catch (e: Throwable) {
                onFetchChaptersError(e, manualFetch)
            }
        }
    }

    private fun onFetchMangaError(e: Throwable) {
        // Ignore early hints "errors" that aren't handled by OkHttp
        if (e is HttpException && e.code == 103) return

        logcat(LogPriority.ERROR, e)
        screenModelScope.launch {
            snackbarHostState.showSnackbar(message = with(context) { e.formattedMessage })
        }
    }

    private suspend fun onFetchChaptersError(e: Throwable, manualFetch: Boolean = false) {
        if (e !is NoChaptersException) {
            logcat(LogPriority.ERROR, e)
        }
        val newManga = mangaRepository.getMangaById(mangaId)
        // The in-list failure state is the feedback (plain words
        // + retry/verify/other sources); a raw toast over an
        // empty page told the user nothing actionable. A
        // background stale-refresh failure stays silent while a
        // cached list is on screen — it is still usable.
        val showError = manualFetch || (successState?.rawChapterCount ?: 0) == 0
        updateSuccessState {
            it.copy(
                manga = newManga,
                isRefreshingData = false,
                itemsFetchError = if (showError) classifyWorkItemsFetchError(e) else it.itemsFetchError,
            )
        }
    }
    fun toggleFavorite() {
        toggleFavorite(
            onRemoved = {
                screenModelScope.launch {
                    if (!hasDownloads()) return@launch
                    val result = snackbarHostState.showSnackbar(
                        message = context.stringResource(MR.strings.delete_downloads_for_manga),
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
     * Update favorite status of manga, (removes / adds) manga (to / from) library.
     */
    fun toggleFavorite(
        onRemoved: () -> Unit,
        checkDuplicate: Boolean = true,
    ) {
        val state = successState ?: return
        screenModelScope.launchIO {
            val manga = state.manga

            if (isFavorited) {
                // Remove from library
                if (updateManga.awaitUpdateFavorite(manga.id, false)) {
                    // Remove covers and update last modified in db
                    if (manga.removeCovers() != manga) {
                        updateManga.awaitUpdateCoverLastModified(manga.id)
                    }
                    withUIContext { onRemoved() }
                }
            } else {
                // Add to library
                // First, check if duplicate exists if callback is provided
                if (checkDuplicate) {
                    val duplicate = getDuplicateLibraryManga.await(manga).getOrNull(0)

                    if (duplicate != null) {
                        updateSuccessState {
                            it.copy(
                                dialog = Dialog.DuplicateManga(manga, duplicate),
                            )
                        }
                        return@launchIO
                    }
                }

                // Now check if user previously set categories, when available
                val categories = getCategories()
                val defaultCategoryId = libraryPreferences.defaultMangaCategory().get().toLong()
                val defaultCategory = categories.find { it.id == defaultCategoryId }
                when {
                    // Default category set
                    defaultCategory != null -> {
                        val result = updateManga.awaitUpdateFavorite(manga.id, true)
                        if (!result) return@launchIO
                        moveMangaToCategory(defaultCategory)
                    }

                    // Automatic 'Default' or no categories
                    defaultCategoryId == 0L || categories.isEmpty() -> {
                        val result = updateManga.awaitUpdateFavorite(manga.id, true)
                        if (!result) return@launchIO
                        moveMangaToCategory(null)
                    }

                    // Choose a category
                    else -> {
                        isFromChangeCategory = true
                        showChangeCategoryDialog()
                    }
                }

                // Finally match with enhanced tracking when available
                addTracks.bindEnhancedTrackers(manga, state.source)
                if (autoOpenTrack) {
                    showTrackDialog()
                }
            }
        }
    }

    fun showChangeCategoryDialog() {
        val manga = successState?.manga ?: return
        screenModelScope.launch {
            val categories = getCategories()
            val selection = getMangaCategoryIds(manga)
            updateSuccessState { successState ->
                successState.copy(
                    dialog = Dialog.ChangeCategory(
                        manga = manga,
                        initialSelection = categories.mapAsCheckboxState { it.id in selection }.toImmutableList(),
                    ),
                )
            }
        }
    }

    fun showSetMangaFetchIntervalDialog() {
        val manga = successState?.manga ?: return
        updateSuccessState {
            it.copy(dialog = Dialog.SetMangaFetchInterval(manga))
        }
    }

    fun setFetchInterval(manga: Manga, interval: Int) {
        screenModelScope.launchIO {
            if (
                updateManga.awaitUpdateFetchInterval(
                    // Custom intervals are negative
                    manga.copy(fetchInterval = -interval),
                )
            ) {
                val updatedManga = mangaRepository.getMangaById(manga.id)
                updateSuccessState { it.copy(manga = updatedManga) }
            }
        }
    }

    /**
     * Returns true if the manga has any downloads.
     */
    private fun hasDownloads(): Boolean {
        val manga = successState?.manga ?: return false
        return downloadManager.getDownloadCount(manga) > 0
    }

    /**
     * Deletes all the downloads for the manga.
     */
    private fun deleteDownloads() {
        val state = successState ?: return
        downloadManager.deleteManga(state.manga, state.source)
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
     * Gets the category id's the manga is in, if the manga is not in a category, returns the default id.
     *
     * @param manga the manga to get categories from.
     * @return Array of category ids the manga is in, if none returns default id
     */
    private suspend fun getMangaCategoryIds(manga: Manga): List<Long> {
        return getCategories.await(manga.id)
            .map { it.id }
    }

    fun moveMangaToCategoriesAndAddToLibrary(manga: Manga, categories: List<Long>) {
        moveMangaToCategory(categories)
        if (manga.favorite) return

        screenModelScope.launchIO {
            updateManga.awaitUpdateFavorite(manga.id, true)
        }
    }

    /**
     * Move the given manga to categories.
     *
     * @param categories the selected categories.
     */
    private fun moveMangaToCategories(categories: List<Category>) {
        val categoryIds = categories.map { it.id }
        moveMangaToCategory(categoryIds)
    }

    private fun moveMangaToCategory(categoryIds: List<Long>) {
        screenModelScope.launchIO {
            setMangaCategories.await(mangaId, categoryIds)
        }
    }

    /**
     * Move the given manga to the category.
     *
     * @param category the selected category, or null for default category.
     */
    private fun moveMangaToCategory(category: Category?) {
        moveMangaToCategories(listOfNotNull(category))
    }

    // Manga info - end

    // Chapters list - start

    private fun observeDownloads() {
        screenModelScope.launchIO {
            downloadManager.statusFlow()
                .filter { it.manga.id == successState?.manga?.id }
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
                .filter { it.manga.id == successState?.manga?.id }
                .catch { error -> logcat(LogPriority.ERROR, error) }
                .flowWithLifecycle(lifecycle)
                .collect {
                    withUIContext {
                        updateDownloadState(it)
                    }
                }
        }
    }

    private fun updateDownloadState(download: MangaDownload) {
        updateSuccessState { successState ->
            val modifiedIndex = successState.chapters.indexOfFirst { it.id == download.chapter.id }
            if (modifiedIndex < 0) return@updateSuccessState successState

            val newChapters = successState.chapters.toMutableList().apply {
                val item = removeAt(modifiedIndex)
                    .copy(downloadState = download.status, downloadProgress = download.progress)
                add(modifiedIndex, item)
            }
            successState.copy(chapters = newChapters)
        }
    }

    private fun List<Chapter>.toChapterListItems(manga: Manga): List<ChapterList.Item> {
        val isLocal = manga.isLocal()
        return map { chapter ->
            val activeDownload = if (isLocal) {
                null
            } else {
                downloadManager.getQueuedDownloadOrNull(chapter.id)
            }
            val downloaded = if (isLocal) {
                true
            } else {
                downloadManager.isChapterDownloaded(
                    chapter.name,
                    chapter.scanlator,
                    manga.title,
                    manga.source,
                )
            }
            val downloadState = when {
                activeDownload != null -> activeDownload.status
                downloaded -> MangaDownload.State.DOWNLOADED
                else -> MangaDownload.State.NOT_DOWNLOADED
            }

            ChapterList.Item(
                chapter = chapter,
                downloadState = downloadState,
                downloadProgress = activeDownload?.progress ?: 0,
                selected = chapter.id in selectedChapterIds,
            )
        }
    }

    /**
     * @throws IllegalStateException if the swipe action is [LibraryPreferences.ChapterSwipeAction.Disabled]
     */
    fun chapterSwipe(chapterItem: ChapterList.Item, swipeAction: LibraryPreferences.ChapterSwipeAction) {
        screenModelScope.launch {
            executeChapterSwipeAction(chapterItem, swipeAction)
        }
    }

    /**
     * @throws IllegalStateException if the swipe action is [LibraryPreferences.ChapterSwipeAction.Disabled]
     */
    private fun executeChapterSwipeAction(
        chapterItem: ChapterList.Item,
        swipeAction: LibraryPreferences.ChapterSwipeAction,
    ) {
        val chapter = chapterItem.chapter
        when (swipeAction) {
            LibraryPreferences.ChapterSwipeAction.ToggleRead -> {
                markChaptersRead(listOf(chapter), !chapter.read)
            }

            LibraryPreferences.ChapterSwipeAction.ToggleBookmark -> {
                bookmarkChapters(listOf(chapter), !chapter.bookmark)
            }

            LibraryPreferences.ChapterSwipeAction.Download -> {
                val downloadAction: ChapterDownloadAction = when (chapterItem.downloadState) {
                    MangaDownload.State.ERROR,
                    MangaDownload.State.NOT_DOWNLOADED,
                    -> ChapterDownloadAction.START_NOW

                    MangaDownload.State.QUEUE,
                    MangaDownload.State.DOWNLOADING,
                    -> ChapterDownloadAction.CANCEL

                    MangaDownload.State.DOWNLOADED -> ChapterDownloadAction.DELETE
                }
                runChapterDownloadActions(
                    items = listOf(chapterItem),
                    action = downloadAction,
                )
            }

            LibraryPreferences.ChapterSwipeAction.Disabled -> throw IllegalStateException()
        }
    }

    /**
     * Returns the next unread chapter or null if everything is read.
     */
    fun getNextUnreadChapter(): Chapter? {
        val successState = successState ?: return null
        return successState.chapters.getNextUnread(successState.manga)
    }

    private fun getUnreadChapters(): List<Chapter> {
        val chapterItems = if (skipFiltered) filteredChapters.orEmpty() else allChapters.orEmpty()
        return chapterItems
            .filter { (chapter, dlStatus) -> !chapter.read && dlStatus == MangaDownload.State.NOT_DOWNLOADED }
            .map { it.chapter }
    }

    private fun getUnreadChaptersSorted(): List<Chapter> {
        val manga = successState?.manga ?: return emptyList()
        val chaptersSorted = getUnreadChapters().sortedWith(getChapterSort(manga))
        return if (manga.sortDescending()) chaptersSorted.reversed() else chaptersSorted
    }

    private fun startDownload(
        chapters: List<Chapter>,
        startNow: Boolean,
    ) {
        val successState = successState ?: return

        screenModelScope.launchNonCancellable {
            if (startNow) {
                val chapterId = chapters.singleOrNull()?.id ?: return@launchNonCancellable
                downloadManager.startDownloadNow(chapterId)
            } else {
                downloadChapters(chapters)
            }

            if (!isFavorited && !successState.hasPromptedToAddBefore) {
                updateSuccessState { state ->
                    state.copy(hasPromptedToAddBefore = true)
                }
                val result = snackbarHostState.showSnackbar(
                    message = context.stringResource(AYMR.strings.snack_add_to_manga_library),
                    actionLabel = context.stringResource(MR.strings.action_add),
                    withDismissAction = true,
                )
                if (result == SnackbarResult.ActionPerformed && !isFavorited) {
                    toggleFavorite()
                }
            }
        }
    }

    fun runChapterDownloadActions(
        items: List<ChapterList.Item>,
        action: ChapterDownloadAction,
    ) {
        when (action) {
            ChapterDownloadAction.START -> {
                startDownload(items.map { it.chapter }, false)
                if (items.any { it.downloadState == MangaDownload.State.ERROR }) {
                    downloadManager.startDownloads()
                }
            }

            ChapterDownloadAction.START_NOW -> {
                val chapter = items.singleOrNull()?.chapter ?: return
                startDownload(listOf(chapter), true)
            }

            ChapterDownloadAction.CANCEL -> {
                val chapterId = items.singleOrNull()?.id ?: return
                cancelDownload(chapterId)
            }

            ChapterDownloadAction.DELETE -> {
                deleteChapters(items.map { it.chapter })
            }
        }
    }

    fun runDownloadAction(action: DownloadAction) {
        val chaptersToDownload = when (action) {
            DownloadAction.NEXT_1_ITEM -> getUnreadChaptersSorted().take(1)
            DownloadAction.NEXT_5_ITEMS -> getUnreadChaptersSorted().take(5)
            DownloadAction.NEXT_10_ITEMS -> getUnreadChaptersSorted().take(10)
            DownloadAction.NEXT_25_ITEMS -> getUnreadChaptersSorted().take(25)
            DownloadAction.UNVIEWED_ITEMS -> getUnreadChapters()
        }
        if (chaptersToDownload.isNotEmpty()) {
            startDownload(chaptersToDownload, false)
        }
    }

    private fun cancelDownload(chapterId: Long) {
        val activeDownload = downloadManager.getQueuedDownloadOrNull(chapterId) ?: return
        downloadManager.cancelQueuedDownloads(listOf(activeDownload))
        updateDownloadState(activeDownload.apply { status = MangaDownload.State.NOT_DOWNLOADED })
    }

    fun markPreviousChapterRead(pointer: Chapter) {
        val manga = successState?.manga ?: return
        val chapters = filteredChapters.orEmpty().map { it.chapter }
        val prevChapters = if (manga.sortDescending()) chapters.asReversed() else chapters
        val pointerPos = prevChapters.indexOf(pointer)
        if (pointerPos != -1) markChaptersRead(prevChapters.take(pointerPos), true)
    }

    /**
     * Mark the selected chapter list as read/unread.
     * @param chapters the list of selected chapters.
     * @param read whether to mark chapters as read or unread.
     */
    fun markChaptersRead(chapters: List<Chapter>, read: Boolean) {
        toggleAllSelection(false)
        if (chapters.isEmpty()) return
        screenModelScope.launchIO {
            // A failed DB write (full storage) surfaces as a
            // snackbar instead of escaping the launch and crashing.
            try {
                setReadStatus.await(
                    read = read,
                    chapters = chapters.toTypedArray(),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Failed to mark chapters read mangaId=$mangaId" }
                snackbarHostState.showSnackbar(message = with(context) { e.formattedMessage })
                return@launchIO
            }

            if (!read || successState?.hasLoggedInTrackers == false || autoTrackState == AutoTrackState.NEVER) {
                return@launchIO
            }

            // Tracker tail: the read write above already succeeded,
            // so a DB read failure here (getTracks, or the unguarded
            // getTracks inside TrackChapter) must not escape the
            // launch and crash. Surface it like the write failure
            // above (log + snackbar) rather than silently, since
            // the user opted into tracking and would otherwise
            // assume the tracker was updated; per-service refresh
            // errors already toast separately and do not reach here.
            try {
                refreshTrackers()

                val tracks = getTracks.await(mangaId)
                val maxChapterNumber = chapters.maxOf { it.chapterNumber }
                val shouldPromptTrackingUpdate = tracks.any { track -> maxChapterNumber > track.lastChapterRead }

                if (!shouldPromptTrackingUpdate) return@launchIO

                if (autoTrackState == AutoTrackState.ALWAYS) {
                    trackChapter.await(context, mangaId, maxChapterNumber)
                    withUIContext {
                        context.toast(
                            context.stringResource(
                                AYMR.strings.trackers_updated_summary_manga,
                                maxChapterNumber.toInt(),
                            ),
                        )
                    }
                    return@launchIO
                }

                val result = snackbarHostState.showSnackbar(
                    message = context.stringResource(MR.strings.confirm_tracker_update, maxChapterNumber.toInt()),
                    actionLabel = context.stringResource(MR.strings.action_ok),
                    duration = SnackbarDuration.Short,
                    withDismissAction = true,
                )
                if (result == SnackbarResult.ActionPerformed) {
                    trackChapter.await(context, mangaId, maxChapterNumber)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) {
                    "Failed to update trackers after marking chapters read mangaId=$mangaId"
                }
                snackbarHostState.showSnackbar(message = with(context) { e.formattedMessage })
            }
        }
    }

    private suspend fun refreshTrackers(
        refreshTracks: RefreshMangaTracks = Injekt.get(),
    ) {
        refreshTracks.await(mangaId)
            .filter { it.first != null }
            .forEach { (track, e) ->
                logcat(LogPriority.ERROR, e) {
                    "Failed to refresh track data mangaId=$mangaId for service ${track!!.id}"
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
     * Downloads the given list of chapters with the manager.
     * @param chapters the list of chapters to download.
     */
    private fun downloadChapters(chapters: List<Chapter>) {
        val manga = successState?.manga ?: return
        downloadManager.downloadChapters(manga, chapters)
        toggleAllSelection(false)
    }

    /**
     * Bookmarks the given list of chapters.
     * @param chapters the list of chapters to bookmark.
     */
    fun bookmarkChapters(chapters: List<Chapter>, bookmarked: Boolean) {
        screenModelScope.launchIO {
            chapters
                .filterNot { it.bookmark == bookmarked }
                .map { ChapterUpdate(id = it.id, bookmark = bookmarked) }
                .let { updateChapter.awaitAll(it) }
        }
        toggleAllSelection(false)
    }

    /**
     * Deletes the given list of chapter.
     *
     * @param chapters the list of chapters to delete.
     */
    fun deleteChapters(chapters: List<Chapter>) {
        screenModelScope.launchNonCancellable {
            try {
                successState?.let { state ->
                    downloadManager.deleteChapters(
                        chapters,
                        state.manga,
                        state.source,
                    )
                }
            } catch (e: Throwable) {
                logcat(LogPriority.ERROR, e)
            }
        }
    }

    private fun downloadNewChapters(chapters: List<Chapter>) {
        screenModelScope.launchNonCancellable {
            val manga = successState?.manga ?: return@launchNonCancellable
            val chaptersToDownload = filterChaptersForDownload.await(manga, chapters)

            if (chaptersToDownload.isNotEmpty()) {
                downloadChapters(chaptersToDownload)
            }
        }
    }

    /**
     * Sets the read filter and requests an UI update.
     * @param state whether to display only unread chapters or all chapters.
     */
    fun setUnreadFilter(state: TriState) {
        val manga = successState?.manga ?: return

        val flag = when (state) {
            TriState.DISABLED -> Manga.SHOW_ALL
            TriState.ENABLED_IS -> Manga.CHAPTER_SHOW_UNREAD
            TriState.ENABLED_NOT -> Manga.CHAPTER_SHOW_READ
        }
        screenModelScope.launchNonCancellable {
            setMangaChapterFlags.awaitSetUnreadFilter(manga, flag)
        }
    }

    /**
     * Sets the download filter and requests an UI update.
     * @param state whether to display only downloaded chapters or all chapters.
     */
    fun setDownloadedFilter(state: TriState) {
        val manga = successState?.manga ?: return

        val flag = when (state) {
            TriState.DISABLED -> Manga.SHOW_ALL
            TriState.ENABLED_IS -> Manga.CHAPTER_SHOW_DOWNLOADED
            TriState.ENABLED_NOT -> Manga.CHAPTER_SHOW_NOT_DOWNLOADED
        }

        screenModelScope.launchNonCancellable {
            setMangaChapterFlags.awaitSetDownloadedFilter(manga, flag)
        }
    }

    /**
     * Sets the bookmark filter and requests an UI update.
     * @param state whether to display only bookmarked chapters or all chapters.
     */
    fun setBookmarkedFilter(state: TriState) {
        val manga = successState?.manga ?: return

        val flag = when (state) {
            TriState.DISABLED -> Manga.SHOW_ALL
            TriState.ENABLED_IS -> Manga.CHAPTER_SHOW_BOOKMARKED
            TriState.ENABLED_NOT -> Manga.CHAPTER_SHOW_NOT_BOOKMARKED
        }

        screenModelScope.launchNonCancellable {
            setMangaChapterFlags.awaitSetBookmarkFilter(manga, flag)
        }
    }

    /**
     * Sets the active display mode.
     * @param mode the mode to set.
     */
    fun setDisplayMode(mode: Long) {
        val manga = successState?.manga ?: return

        screenModelScope.launchNonCancellable {
            setMangaChapterFlags.awaitSetDisplayMode(manga, mode)
        }
    }

    /**
     * Sets the sorting method and requests an UI update.
     * @param sort the sorting mode.
     */
    fun setSorting(sort: Long) {
        val manga = successState?.manga ?: return

        screenModelScope.launchNonCancellable {
            setMangaChapterFlags.awaitSetSortingModeOrFlipOrder(manga, sort)
        }
    }

    fun setCurrentSettingsAsDefault(applyToExisting: Boolean) {
        val manga = successState?.manga ?: return
        screenModelScope.launchNonCancellable {
            libraryPreferences.setChapterSettingsDefault(manga)
            if (applyToExisting) {
                setMangaDefaultChapterFlags.awaitAll()
            }
            snackbarHostState.showSnackbar(
                message = context.stringResource(MR.strings.chapter_settings_updated),
            )
        }
    }

    fun resetToDefaultSettings() {
        val manga = successState?.manga ?: return
        screenModelScope.launchNonCancellable {
            setMangaDefaultChapterFlags.await(manga)
        }
    }

    fun toggleSelection(
        item: ChapterList.Item,
        selected: Boolean,
        userSelected: Boolean = false,
        fromLongPress: Boolean = false,
    ) {
        updateSuccessState { successState ->
            val newChapters = successState.processedChapters.toMutableList().apply {
                val selectedIndex = successState.processedChapters.indexOfFirst { it.id == item.chapter.id }
                if (selectedIndex < 0) return@apply

                val selectedItem = get(selectedIndex)
                if ((selectedItem.selected && selected) || (!selectedItem.selected && !selected)) return@apply

                val firstSelection = none { it.selected }
                set(selectedIndex, selectedItem.copy(selected = selected))
                selectedChapterIds.addOrRemove(item.id, selected)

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
                                selectedChapterIds.add(inbetweenItem.id)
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
            successState.copy(chapters = newChapters)
        }
    }

    fun toggleAllSelection(selected: Boolean) {
        updateSuccessState { successState ->
            val newChapters = successState.chapters.map {
                selectedChapterIds.addOrRemove(it.id, selected)
                it.copy(selected = selected)
            }
            selectedPositions[0] = -1
            selectedPositions[1] = -1
            successState.copy(chapters = newChapters)
        }
    }

    fun invertSelection() {
        updateSuccessState { successState ->
            val newChapters = successState.chapters.map {
                selectedChapterIds.addOrRemove(it.id, !it.selected)
                it.copy(selected = !it.selected)
            }
            selectedPositions[0] = -1
            selectedPositions[1] = -1
            successState.copy(chapters = newChapters)
        }
    }

    // Chapters list - end

    // Track sheet - start

    private fun observeTrackers() {
        val manga = successState?.manga ?: return

        screenModelScope.launchIO {
            combine(
                getTracks.subscribe(manga.id).catch { logcat(LogPriority.ERROR, it) },
                trackerManager.loggedInTrackersFlow(),
            ) { mangaTracks, loggedInTrackers ->
                // Show only if the service supports this manga's source
                val supportedTrackers = loggedInTrackers.filter {
                    (it as? EnhancedMangaTracker)?.accept(source!!) ?: true
                }
                val supportedTrackerIds = supportedTrackers.map { it.id }.toHashSet()
                val supportedTrackerTracks = mangaTracks.filter { it.trackerId in supportedTrackerIds }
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
    }

    // Track sheet - end

    sealed interface Dialog {
        data class ChangeCategory(
            val manga: Manga,
            val initialSelection: ImmutableList<CheckboxState<Category>>,
        ) : Dialog
        data class DeleteChapters(val chapters: List<Chapter>) : Dialog
        data class DuplicateManga(val manga: Manga, val duplicate: Manga) : Dialog
        data class Migrate(val newManga: Manga, val oldManga: Manga) : Dialog
        data class SetMangaFetchInterval(val manga: Manga) : Dialog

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
        data object SettingsSheet : Dialog
        data object TrackSheet : Dialog
        data object FullCover : Dialog
    }

    fun dismissDialog() {
        updateSuccessState { it.copy(dialog = null) }
    }

    fun showDeleteChapterDialog(chapters: List<Chapter>) {
        updateSuccessState { it.copy(dialog = Dialog.DeleteChapters(chapters)) }
    }

    fun showSettingsDialog() {
        updateSuccessState { it.copy(dialog = Dialog.SettingsSheet) }
    }

    fun showTrackDialog() {
        updateSuccessState { it.copy(dialog = Dialog.TrackSheet) }
    }

    fun showCoverDialog() {
        updateSuccessState { it.copy(dialog = Dialog.FullCover) }
    }

    fun showMigrateDialog(duplicate: Manga) {
        val manga = successState?.manga ?: return
        updateSuccessState { it.copy(dialog = Dialog.Migrate(newManga = manga, oldManga = duplicate)) }
    }

    fun setExcludedScanlators(excludedScanlators: Set<String>) {
        screenModelScope.launchIO {
            setExcludedScanlators.await(mangaId, excludedScanlators)
        }
    }

    companion object {
        // Per-work background-refresh throttle (process-wide):
        // reopening a detail page refreshes its chapter list at
        // most once per 30 minutes.
        private val lastAutoRefresh = java.util.concurrent.ConcurrentHashMap<Long, Long>()

        fun claimAutoRefresh(mangaId: Long): Boolean {
            val now = System.currentTimeMillis()
            val last = lastAutoRefresh[mangaId] ?: 0L
            if (now - last < 30 * 60 * 1000L) return false
            lastAutoRefresh[mangaId] = now
            return true
        }
    }

    sealed interface State {
        @Immutable
        data object Loading : State

        @Immutable
        data class Success(
            val manga: Manga,
            val source: MangaSource,
            val isFromSource: Boolean,
            val chapters: List<ChapterList.Item>,
            val availableScanlators: Set<String>,
            val excludedScanlators: Set<String>,
            val trackingCount: Int = 0,
            val hasLoggedInTrackers: Boolean = false,
            val isRefreshingData: Boolean = false,
            val dialog: Dialog? = null,
            val hasPromptedToAddBefore: Boolean = false,
            val metadata: WorkMetadata? = null,
            val verseRating: VerseWorkRatingState? = null,
            val verseLists: List<VerseListResponse> = emptyList(),
            val verseSignedIn: Boolean = false,
            /** Chapter total before the scanlator filter hides any of them. */
            val rawChapterCount: Int = 0,
            /**
             * Last chapter-fetch failure, shown as an in-list
             * state with retry/verify/other-sources actions
             * instead of a transient toast. Null after a
             * successful fetch.
             */
            val itemsFetchError: WorkItemsFetchError? = null,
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
        ) : State {
            val processedChapters by lazy {
                chapters.applyFilters(manga).toList()
            }

            /**
             * The chapter Continue opens, computed with the exact filters +
             * sorting logic the reader action uses. Label, highlight, and
             * action all read this one value so they can never diverge.
             */
            val nextUnreadChapter: Chapter? by lazy {
                chapters.getNextUnread(manga)
            }

            /** First chapter in reading order (list order, filters applied). */
            val firstChapter: Chapter? by lazy {
                if (manga.sortDescending()) {
                    processedChapters.lastOrNull()?.chapter
                } else {
                    processedChapters.firstOrNull()?.chapter
                }
            }

            val hasReadAnyChapter: Boolean by lazy {
                chapters.fastAny { it.chapter.read }
            }

            val isAnySelected by lazy {
                chapters.fastAny { it.selected }
            }

            val chapterListItems by lazy {
                processedChapters.insertSeparators { before, after ->
                    val (lowerChapter, higherChapter) = if (manga.sortDescending()) {
                        after to before
                    } else {
                        before to after
                    }
                    if (higherChapter == null) return@insertSeparators null

                    if (lowerChapter == null) {
                        floor(higherChapter.chapter.chapterNumber)
                            .toInt()
                            .minus(1)
                            .coerceAtLeast(0)
                    } else {
                        calculateChapterGap(higherChapter.chapter, lowerChapter.chapter)
                    }
                        .takeIf { it > 0 }
                        ?.let { missingCount ->
                            ChapterList.MissingCount(
                                id = "${lowerChapter?.id}-${higherChapter.id}",
                                count = missingCount,
                            )
                        }
                }
            }

            val scanlatorFilterActive: Boolean
                get() = excludedScanlators.intersect(availableScanlators).isNotEmpty()

            val filterActive: Boolean
                get() = scanlatorFilterActive || manga.chaptersFiltered()

            val trackingAvailable: Boolean
                get() = trackingCount > 0

            /**
             * Applies the view filters to the list of chapters obtained from the database.
             * @return an observable of the list of chapters filtered and sorted.
             */
            private fun List<ChapterList.Item>.applyFilters(manga: Manga): Sequence<ChapterList.Item> {
                val isLocalManga = manga.isLocal()
                val unreadFilter = manga.unreadFilter
                val downloadedFilter = manga.downloadedFilter
                val bookmarkedFilter = manga.bookmarkedFilter
                return asSequence()
                    .filter { (chapter) -> applyFilter(unreadFilter) { !chapter.read } }
                    .filter { (chapter) -> applyFilter(bookmarkedFilter) { chapter.bookmark } }
                    .filter { applyFilter(downloadedFilter) { it.isDownloaded || isLocalManga } }
                    .sortedWith { (chapter1), (chapter2) ->
                        getChapterSort(manga).invoke(
                            chapter1,
                            chapter2,
                        )
                    }
            }
        }
    }
}

@Immutable
sealed class ChapterList {
    @Immutable
    data class MissingCount(
        val id: String,
        val count: Int,
    ) : ChapterList()

    @Immutable
    data class Item(
        val chapter: Chapter,
        val downloadState: MangaDownload.State,
        val downloadProgress: Int,
        val selected: Boolean = false,
    ) : ChapterList() {
        val id = chapter.id
        val isDownloaded = downloadState == MangaDownload.State.DOWNLOADED
    }
}
