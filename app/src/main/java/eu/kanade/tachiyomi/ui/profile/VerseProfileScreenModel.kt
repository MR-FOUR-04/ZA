package eu.kanade.tachiyomi.ui.profile

import android.app.Activity
import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import cafe.adriel.voyager.core.model.ScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.backend.VerseAuthManager
import eu.kanade.tachiyomi.data.backend.VerseAuthState
import eu.kanade.tachiyomi.data.backend.VerseBackendConfig
import eu.kanade.tachiyomi.data.backend.VerseBackendException
import eu.kanade.tachiyomi.data.backend.VerseSignInResult
import eu.kanade.tachiyomi.data.backend.VerseSocialRepository
import eu.kanade.tachiyomi.data.backend.VerseSyncManager
import eu.kanade.tachiyomi.data.backend.VerseSyncState
import eu.kanade.tachiyomi.data.metadata.WorkMetadataService
import eu.kanade.tachiyomi.extension.anime.AnimeExtensionManager
import eu.kanade.tachiyomi.extension.manga.MangaExtensionManager
import eu.kanade.tachiyomi.util.system.activeNetworkState
import eu.kanade.tachiyomi.util.system.networkStateFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import logcat.LogPriority
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.backend.model.CreateListRequest
import tachiyomi.domain.backend.model.SyncLibraryEntry
import tachiyomi.domain.backend.model.UpdateProfileRequest
import tachiyomi.domain.backend.model.VerseListResponse
import tachiyomi.domain.backend.model.VerseUser
import tachiyomi.domain.entries.anime.interactor.GetLibraryAnime
import tachiyomi.domain.entries.manga.interactor.GetLibraryManga
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicInteger

/**
 * Reading totals computed from the on-device library, so the profile
 * stats row is real even before the backend profile finishes loading.
 */
data class VerseLocalStats(
    val titlesFollowed: Long = 0,
    val chaptersRead: Long = 0,
    val episodesWatched: Long = 0,
)

/** Long-running profile operations, so the working dialog can name them. */
enum class VerseWorkingOp {
    SigningIn,
    SavingProfile,
    UploadingAvatar,
    CreatingList,
    DeletingAccount,
}

/**
 * One list's tier-filtered preview: only titles the content
 * tier lets through, plus how many it hides. The profile
 * "My lists" rows render exactly this — never raw item
 * titles — so a known-adult title cannot leak below ALL.
 */
data class VerseListPreview(
    val visibleTitles: List<String> = emptyList(),
    val hiddenCount: Int = 0,
    val totalCount: Int = 0,
    /** A metadata lookup failed; a bounded retry is pending. */
    val hasUnresolved: Boolean = false,
    /** Extension managers were ready; counts settle only then. */
    val extensionsReady: Boolean = false,
    /**
     * Titles hidden only because their identity drifted
     * mid-lookup: not proven adult, so they never join
     * [hiddenCount], but the preview names them as still
     * being checked instead of silently dropping them.
     */
    val checkingCount: Int = 0,
)

data class VerseProfileUiState(
    val isLoading: Boolean = true,
    val backendConfigured: Boolean = false,
    val signInConfigured: Boolean = false,
    val user: VerseUser? = null,
    val needsUsername: Boolean = false,
    val localStats: VerseLocalStats = VerseLocalStats(),
    val lists: List<VerseListResponse> = emptyList(),
    /** Tier-filtered previews by list id; absent = resolving. */
    val listPreviews: Map<String, VerseListPreview> = emptyMap(),
    val listsError: Boolean = false,
    val following: List<VerseUser> = emptyList(),
    val followingError: Boolean = false,
    val syncState: VerseSyncState = VerseSyncState.Idle,
    val isWorking: Boolean = false,
    val workingOp: VerseWorkingOp? = null,
    val error: String? = null,
    val showDeleteConfirm: Boolean = false,
    val showEditProfile: Boolean = false,
    val showCreateList: Boolean = false,
)

class VerseProfileScreenModel(
    private val config: VerseBackendConfig = Injekt.get(),
    private val authManager: VerseAuthManager = Injekt.get(),
    private val socialRepository: VerseSocialRepository = Injekt.get(),
    private val syncManager: VerseSyncManager = Injekt.get(),
    private val getLibraryManga: GetLibraryManga = Injekt.get(),
    private val getLibraryAnime: GetLibraryAnime = Injekt.get(),
    private val workMetadataService: WorkMetadataService = Injekt.get(),
    private val sourcePreferences: SourcePreferences = Injekt.get(),
    private val mangaExtensionManager: MangaExtensionManager = Injekt.get(),
    private val animeExtensionManager: AnimeExtensionManager = Injekt.get(),
    private val application: Application = Injekt.get(),
) : ScreenModel {

    private val _state = MutableStateFlow(
        VerseProfileUiState(
            backendConfigured = config.isConfigured,
            signInConfigured = config.isSignInConfigured,
        ),
    )
    val state: StateFlow<VerseProfileUiState> = _state.asStateFlow()

    private var workingJob: Job? = null

    /**
     * Working-op publish token, mirroring
     * [previewGeneration]: each working op claims a new
     * generation and publishes only while current, so an
     * op that is past its last suspension when sign-out
     * (or a cancel, or a newer op) lands cannot publish
     * its error or dialog state over the newer state.
     */
    private val workingGeneration = AtomicInteger(0)

    /**
     * Preview publish token: each recompute claims a new
     * generation and publishes only while current, so a pass
     * started under an older tier never overwrites fresher
     * previews with titles the new tier hides.
     */
    private val previewGeneration = AtomicInteger(0)

    /** Running preview compute; a newer recompute cancels it. */
    private var previewJob: Job? = null

    /**
     * Running signed-in refresh; a newer refresh cancels it,
     * mirroring [previewJob]. The refresh only fetches and
     * publishes lists — previews settle through
     * [recomputeListPreviews] — so cancelling it can never
     * strand a half-computed preview publish.
     */
    private var refreshJob: Job? = null

    /**
     * Generation of the job [refreshJob] holds, installed
     * atomically with it under [refreshJobLock]: concurrent
     * refreshes install compare-and-cancel by generation —
     * the compare-and-cancel the preview jobs do by
     * identity (===), generalized because identity alone
     * cannot order two jobs. The variable therefore always
     * holds the newest installed refresh, and the sign-out
     * cancel, taken under the same lock, reaches that job:
     * a refresh installing after the cancel claimed its
     * generation before sign-out's increment (or finds no
     * signed-in user), so its publish stays gated even
     * though the cancel itself did not reach it.
     */
    private var refreshJobGeneration = 0

    /** Guards the [refreshJob]/[refreshJobGeneration] install. */
    private val refreshJobLock = Any()

    /**
     * Signed-in refresh publish token, mirroring
     * [previewGeneration]: each refresh claims a new
     * generation at fetch start and publishes only while
     * current, so an older same-user fetch that finishes
     * after a newer one cannot overwrite the newer state.
     * The identity check alone cannot order two fetches
     * for the same user; the generation does.
     */
    private val refreshGeneration = AtomicInteger(0)

    /** Running bounded preview retry; superseded retries cancel. */
    private var previewRetryJob: Job? = null

    /** Debounces library-driven preview recomputes. */
    private var libraryPreviewJob: Job? = null

    /**
     * Identity fingerprint of the library (ids, sources,
     * AniList ids, titles, urls and manual-match proof
     * keys). Read-count changes leave it untouched; adding
     * or re-identifying a title changes it and recomputes
     * previews. A manual match confirmed to the
     * already-stored id changes only the proof key, and
     * still drops a newly proven-adult title from previews.
     */
    @Volatile
    private var lastLibraryFingerprint: String? = null

    init {
        screenModelScope.launch {
            authManager.state
                .catch { e ->
                    logcat(LogPriority.ERROR, e) { "Profile auth collector failed" }
                    // Never wedge on the loading spinner: an
                    // auth-stream failure settles as an error
                    // the screen can show and retry from.
                    _state.update { it.copy(isLoading = false, error = "profile_load_failed") }
                }
                .collect { auth ->
                    try {
                        onAuthEmission(auth)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logcat(LogPriority.ERROR, e) { "Profile auth emission handling failed" }
                        _state.update { it.copy(isLoading = false, error = "profile_load_failed") }
                    }
                }
        }
        screenModelScope.launch {
            syncManager.state
                .catch { e -> logcat(LogPriority.ERROR, e) { "Profile sync collector failed" } }
                .collect { sync ->
                    try {
                        _state.update { it.copy(syncState = sync) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logcat(LogPriority.ERROR, e) { "Profile sync emission handling failed" }
                    }
                }
        }
        // List previews follow the tier live: lowering the
        // tier (or an extension warning flipping) clears the
        // previews at once — fail-closed, no stale titles —
        // then republishes them filtered under the new tier.
        screenModelScope.launchIO {
            sourcePreferences.mangaContentTierChanges().drop(1)
                .catch { e -> logcat(LogPriority.ERROR, e) { "Profile tier collector failed" } }
                .collect {
                    try {
                        recomputeListPreviews()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logcat(LogPriority.ERROR, e) { "Profile tier emission handling failed" }
                    }
                }
        }
        screenModelScope.launchIO {
            mangaExtensionManager.installedExtensionsFlow.drop(1)
                .catch { e -> logcat(LogPriority.ERROR, e) { "Profile manga-extensions collector failed" } }
                .collect {
                    try {
                        recomputeListPreviews()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logcat(LogPriority.ERROR, e) { "Profile manga-extensions emission handling failed" }
                    }
                }
        }
        screenModelScope.launchIO {
            animeExtensionManager.installedExtensionsFlow.drop(1)
                .catch { e -> logcat(LogPriority.ERROR, e) { "Profile anime-extensions collector failed" } }
                .collect {
                    try {
                        recomputeListPreviews()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logcat(LogPriority.ERROR, e) { "Profile anime-extensions emission handling failed" }
                    }
                }
        }
        screenModelScope.launchIO {
            combine(
                getLibraryManga.subscribe(),
                getLibraryAnime.subscribe(),
            ) { libraryManga, libraryAnime ->
                val manga = libraryManga.distinctBy { it.manga.id }
                val anime = libraryAnime.distinctBy { it.anime.id }
                val stats = VerseLocalStats(
                    titlesFollowed = (manga.size + anime.size).toLong(),
                    chaptersRead = manga.sumOf { it.readCount },
                    episodesWatched = anime.sumOf { it.seenCount },
                )
                // Previews judge list items against library
                // entries, so a library identity change (a
                // title added from an NSFW source, a manual
                // match) must recompute them — stats alone
                // would leave a now-known-adult title in a
                // preview below ALL.
                val fingerprint = buildString {
                    manga.forEach { entry ->
                        val item = entry.manga
                        val proofKey = workMetadataService.manualMatchProofKey(
                            title = item.title,
                            isAnime = false,
                            anilistId = item.anilistId,
                            entrySourceId = item.source,
                            entryUrl = item.url,
                        )
                        append("m${item.id}|${item.source}|${item.anilistId ?: 0}|")
                        append("${item.title.length}:${item.title}|")
                        append("${item.url.length}:${item.url}|")
                        append("${proofKey.length}:$proofKey;")
                    }
                    anime.forEach { entry ->
                        val item = entry.anime
                        val proofKey = workMetadataService.manualMatchProofKey(
                            title = item.title,
                            isAnime = true,
                            anilistId = item.anilistId,
                            entrySourceId = item.source,
                            entryUrl = item.url,
                        )
                        append("a${item.id}|${item.source}|${item.anilistId ?: 0}|")
                        append("${item.title.length}:${item.title}|")
                        append("${item.url.length}:${item.url}|")
                        append("${proofKey.length}:$proofKey;")
                    }
                }
                stats to fingerprint
            }.catch { e ->
                logcat(LogPriority.ERROR, e) { "Profile library collector failed" }
            }.collect { (localStats, fingerprint) ->
                try {
                    onLibraryEmission(localStats, fingerprint)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logcat(LogPriority.ERROR, e) { "Profile library emission handling failed" }
                }
            }
        }
        // Reconnect heals unresolved previews on its own:
        // bounded retries can exhaust while offline, and
        // reconnecting alone emits no library change.
        screenModelScope.launchIO {
            var wasOnline = application.activeNetworkState().isOnline
            application.networkStateFlow()
                .catch { e -> logcat(LogPriority.ERROR, e) { "Profile network collector failed" } }
                .collect { networkState ->
                    try {
                        val online = networkState.isOnline
                        if (online &&
                            !wasOnline &&
                            _state.value.listPreviews.values.any { it.hasUnresolved }
                        ) {
                            recomputeListPreviews()
                        }
                        wasOnline = online
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logcat(LogPriority.ERROR, e) { "Profile network emission handling failed" }
                    }
                }
        }
        if (authManager.isSignedIn) {
            screenModelScope.launchIO {
                try {
                    authManager.refreshProfile()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logcat(LogPriority.ERROR, e) { "Profile refresh failed" }
                }
            }
        }
    }

    private fun onLibraryEmission(localStats: VerseLocalStats, fingerprint: String) {
        _state.update { it.copy(localStats = localStats) }
        if (fingerprint != lastLibraryFingerprint) {
            // Invalidate synchronously, before the
            // debounce: the fingerprint moved, so a
            // preview computed against the old
            // library rows can name a title the
            // library already hides (an identity
            // flip with no proof change is invisible
            // to the compute's own drift check). The
            // debounced recompute below refills the
            // cleared previews.
            invalidatePreviewsForLibraryChange()
            scheduleLibraryPreviewRecompute()
            // Claim the fingerprint only after the
            // invalidation succeeds: a throw above
            // must not dedupe away the retry on the
            // next emission.
            lastLibraryFingerprint = fingerprint
        }
    }

    private fun onAuthEmission(auth: VerseAuthState) {
        when (auth) {
            is VerseAuthState.SignedIn -> {
                _state.update {
                    it.copy(
                        isLoading = false,
                        user = auth.user,
                        needsUsername = auth.needsUsername,
                    )
                }
                refreshSignedInData()
            }

            VerseAuthState.SignedOut -> {
                // In-flight refreshes and preview
                // computes belong to the signed-in
                // session: cancel them and claim a
                // fresh generation so none of them
                // can publish over the cleared state.
                previewGeneration.incrementAndGet()
                refreshGeneration.incrementAndGet()
                // Cancel under the install lock so
                // it reaches the newest installed
                // refresh: an install racing this
                // sign-out either lands first (and
                // is cancelled here) or after (its
                // generation predates the increment
                // above, so its publish stays
                // gated). Reading the variable
                // outside the lock could cancel a
                // job an install had just displaced
                // and miss its replacement.
                synchronized(refreshJobLock) {
                    refreshJob?.cancel()
                }
                previewJob?.cancel()
                previewRetryJob?.cancel()
                libraryPreviewJob?.cancel()
                // Working ops belong to the signed-in
                // session too: claim a fresh working
                // generation and cancel the running
                // one, so an op past its last
                // suspension cannot publish over the
                // cleared state, and free its dialog.
                workingGeneration.incrementAndGet()
                workingJob?.cancel()
                workingJob = null
                _state.update {
                    it.copy(
                        isLoading = false,
                        isWorking = false,
                        workingOp = null,
                        // Signed-in errors and dialogs
                        // die with the session: no
                        // error dialog with signed-in
                        // retry actions may sit on the
                        // signed-out screen. A sign-in
                        // failure after this update
                        // publishes its own error
                        // under its own generation.
                        error = null,
                        showDeleteConfirm = false,
                        showEditProfile = false,
                        showCreateList = false,
                        user = null,
                        needsUsername = false,
                        lists = emptyList(),
                        listPreviews = emptyMap(),
                        listsError = false,
                        following = emptyList(),
                        followingError = false,
                    )
                }
            }
        }
    }

    private fun refreshSignedInData() {
        // The preview retry chain is not cancelled here:
        // it dies only when a successful publish's
        // recompute supersedes it (recomputeListPreviews
        // claims a fresh preview generation and cancels
        // the captured chain). Cancelling up front would
        // kill an unresolved-preview retry chain even
        // when this fetch then fails and the previews it
        // was healing stay on screen unresolved.
        //
        // A newer refresh supersedes the running one, like
        // previewJob: only the latest fetch may publish.
        // Claim the generation at fetch start and launch
        // first; the install below is compare-and-cancel
        // by generation, so a refresh that started in
        // between is never displaced or cancelled by this
        // older call, and the variable always holds the
        // newest job for a later cancel to reach.
        val generation = refreshGeneration.incrementAndGet()
        val newRefreshJob = screenModelScope.launchIO {
            try {
                refreshSignedInDataInternal(generation)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Profile signed-in refresh failed" }
            }
        }
        // Compare-and-cancel install: only a generation
        // newer than the installed one takes the variable
        // (cancelling the job it displaces); an older call
        // that lost the race cancels its own job instead
        // of orphaning the newer one from the variable.
        // Publish correctness never depended on this —
        // the generation check inside the update gates
        // it — but the sign-out cancel, taken under this
        // same lock, reaches the newest installed
        // refresh instead of a job this install just
        // displaced.
        synchronized(refreshJobLock) {
            if (generation > refreshJobGeneration) {
                val displacedJob = refreshJob
                refreshJob = newRefreshJob
                refreshJobGeneration = generation
                displacedJob?.cancel()
            } else {
                newRefreshJob.cancel()
            }
        }
    }

    private suspend fun refreshSignedInDataInternal(generation: Int) {
        val user = authManager.currentUser ?: return
        val listsResult = socialRepository.myListsResult()
        val followingResult = socialRepository.followingResult(user.id)
        // Lists publish with previews cleared in the
        // same update, then a fresh recompute settles
        // them under the current tier. Preview rows
        // render only from previews — never raw item
        // titles — so cleared previews fail closed
        // (rows name no titles while resolving), and a
        // tier lowered mid-fetch can never meet a
        // stale preview publish: the publish itself
        // carries no previews to go stale. The
        // generation and identity checks run inside
        // the update, so check and publish are atomic
        // against a newer refresh publishing first, a
        // sign-out that cleared the state mid-fetch —
        // and against a sign-out/sign-in completing
        // mid-fetch, which must never receive the
        // previous account's lists.
        var published = false
        _state.update { state ->
            if (refreshGeneration.get() != generation ||
                state.user?.id != user.id
            ) {
                published = false
                state
            } else {
                published = true
                state.copy(
                    lists = listsResult.getOrDefault(state.lists),
                    listPreviews = if (listsResult.isSuccess) {
                        emptyMap()
                    } else {
                        state.listPreviews
                    },
                    listsError = listsResult.isFailure,
                    following = followingResult.getOrDefault(state.following),
                    followingError = followingResult.isFailure,
                )
            }
        }
        if (published && listsResult.isSuccess) {
            recomputeListPreviews()
        }
    }

    /**
     * Claims a fresh preview generation and clears the
     * previews at once when the library fingerprint moves:
     * an in-flight compute started against the old rows
     * publishes only under its claimed generation, so the
     * claim drops its publish, and the cleared previews
     * name no titles until the debounced recompute
     * settles them against the new rows. The clear is
     * generation-checked inside the update, like every
     * preview publish.
     */
    private fun invalidatePreviewsForLibraryChange() {
        // Capture the running jobs before claiming, and
        // cancel only the captured ones: a recompute that
        // claimed a newer generation and started its own
        // compute between the claim and the cancel owns
        // the previews now, and cancelling by variable
        // would kill its fresh compute and leave the
        // previews empty until the debounced refill.
        val stalePreviewJob = previewJob
        val staleRetryJob = previewRetryJob
        val generation = previewGeneration.incrementAndGet()
        if (previewJob === stalePreviewJob) stalePreviewJob?.cancel()
        if (previewRetryJob === staleRetryJob) staleRetryJob?.cancel()
        _state.update { state ->
            if (previewGeneration.get() == generation) {
                state.copy(listPreviews = emptyMap())
            } else {
                state
            }
        }
    }

    /**
     * Library-driven recompute, debounced so a burst of
     * library writes (a sync, a batch add) recomputes once.
     * Generation-guarded like every preview publish.
     */
    private fun scheduleLibraryPreviewRecompute() {
        if (_state.value.lists.isEmpty()) return
        libraryPreviewJob?.cancel()
        libraryPreviewJob = screenModelScope.launchIO {
            try {
                delay(LIBRARY_PREVIEW_DEBOUNCE_MS)
                recomputeListPreviews()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Profile library preview recompute failed" }
            }
        }
    }

    /**
     * Recomputes previews for the lists already on screen
     * after a tier or extension change. Previews clear first
     * (rows show no titles while resolving) so a title the
     * new tier hides never lingers from the old tier's pass.
     */
    private fun recomputeListPreviews() {
        val lists = _state.value.lists
        // Claim the generation even with no lists on screen:
        // an in-flight compute under the old tier must notice
        // and stop instead of publishing. Superseded computes
        // are cancelled outright, not just generation-guarded
        // at publish time. The cancels are compare-and-cancel
        // on the jobs captured before the claim, mirroring
        // invalidatePreviewsForLibraryChange: a newer claim
        // that already started its own compute must not have
        // that compute cancelled by this older pass.
        val stalePreviewJob = previewJob
        val staleRetryJob = previewRetryJob
        val generation = previewGeneration.incrementAndGet()
        if (previewJob === stalePreviewJob) stalePreviewJob?.cancel()
        if (previewRetryJob === staleRetryJob) staleRetryJob?.cancel()
        if (lists.isEmpty()) return
        // The clear is generation-checked inside the update,
        // mirroring ListDetail: a recompute that claimed a
        // newer generation between this claim and the clear
        // owns the previews now, and this pass must not
        // launch a compute over it.
        var claimed = false
        _state.update { state ->
            if (previewGeneration.get() == generation) {
                claimed = true
                state.copy(listPreviews = emptyMap())
            } else {
                claimed = false
                state
            }
        }
        if (!claimed) return
        previewJob = screenModelScope.launchIO {
            try {
                computeAndPublishPreviews(lists, generation)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Profile preview compute failed" }
            }
        }
    }

    private suspend fun computeAndPublishPreviews(
        lists: List<VerseListResponse>,
        generation: Int,
    ) {
        val previews = computeListPreviews(lists, generation)
        // The generation check runs inside the update so
        // check and publish are atomic: a tier change
        // that claimed a newer generation between a
        // check and its publish can no longer be
        // overwritten by this pass's stale previews.
        // The retry chain spawns only when this publish
        // landed.
        var published = false
        _state.update { state ->
            if (previewGeneration.get() == generation) {
                published = true
                state.copy(listPreviews = previews)
            } else {
                published = false
                state
            }
        }
        if (published) {
            schedulePreviewRetryIfNeeded(generation, previews)
        }
    }

    private suspend fun runPreviewRetry(generation: Int) {
        var attempt = 0
        var stillUnresolved = true
        while (attempt < MAX_PREVIEW_RETRIES) {
            // Spacing grows (15s, 30s, 45s) so the retries
            // span a 60s rate-limit cooldown instead of
            // exhausting inside it.
            delay(PREVIEW_RETRY_DELAY_MS * (attempt + 1))
            if (previewGeneration.get() != generation) return
            attempt++
            val lists = _state.value.lists
            if (lists.isEmpty()) return
            val retried = computeListPreviews(lists, generation)
            // Atomic publish, mirroring ListDetail: the
            // generation check inside the update is the
            // only guard a tier change racing this retry
            // cannot slip between.
            var published = false
            _state.update { state ->
                if (previewGeneration.get() == generation) {
                    published = true
                    state.copy(listPreviews = retried)
                } else {
                    published = false
                    state
                }
            }
            if (!published) return
            stillUnresolved = retried.values.any { it.hasUnresolved }
            if (!stillUnresolved) return
        }
        if (!stillUnresolved) return
        // One final retry after five quiet minutes: a
        // double rate-limit can exhaust the chain on a
        // profile that never emits again. A fresh
        // recompute cancels this job and supersedes it;
        // if the final retry still fails, the next
        // trigger owns the heal.
        delay(FINAL_PREVIEW_RETRY_DELAY_MS)
        if (previewGeneration.get() != generation) return
        val lists = _state.value.lists
        if (lists.isEmpty()) return
        val retried = computeListPreviews(lists, generation)
        // Same atomic publish as the bounded retries
        // above: check and publish in one update.
        _state.update { state ->
            if (previewGeneration.get() == generation) {
                state.copy(listPreviews = retried)
            } else {
                state
            }
        }
    }

    /**
     * A preview pass whose metadata lookups failed keeps
     * those titles on the unknown-provenance rule for now,
     * then retries a bounded number of times so a cold-start
     * offline pass cannot leave a known-adult title in a
     * preview for the whole session.
     */
    private fun schedulePreviewRetryIfNeeded(
        generation: Int,
        previews: Map<String, VerseListPreview>,
    ) {
        if (!previews.values.any { it.hasUnresolved }) return
        if (previewGeneration.get() != generation) return
        // Launch first, then cancel the job captured
        // before the launch: a retry chain scheduled by a
        // newer generation's publish in between must not
        // be cancelled by this older schedule. A chain
        // orphaned from the variable by such a race
        // still exits on its generation check.
        val staleRetryJob = previewRetryJob
        val retryJob = screenModelScope.launchIO {
            try {
                runPreviewRetry(generation)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Profile preview retry failed" }
            }
        }
        previewRetryJob = retryJob
        staleRetryJob?.cancel()
    }

    /**
     * The identity fingerprint a preview verdict is
     * recorded under: AniList id, title, source, url and
     * manual-match proof, length-prefixed like Library's.
     */
    private fun previewFingerprint(
        title: String,
        isAnime: Boolean,
        anilistId: Long?,
        entrySourceId: Long?,
        entryUrl: String?,
    ): String {
        val proofKey = workMetadataService.manualMatchProofKey(
            title = title,
            isAnime = isAnime,
            anilistId = anilistId,
            entrySourceId = entrySourceId,
            entryUrl = entryUrl,
        )
        val url = entryUrl.orEmpty()
        return "${anilistId ?: 0}|${title.length}:$title|" +
            "${entrySourceId ?: 0}|${url.length}:$url|" +
            "${proofKey.length}:$proofKey"
    }

    /**
     * Applies the list detail screen's known-adult rule to
     * every item of every list: library-matched items are
     * judged by their source's warning, exact metadata marks
     * the rest, unknown provenance stays visible. A
     * persisted adult verdict holds until the item's answer
     * settles, and settled verdicts (conf-3 Success,
     * NoMatch) are recorded only while this compute's
     * generation is current and the item's proof did not
     * drift during its lookup.
     */
    private suspend fun computeListPreviews(
        lists: List<VerseListResponse>,
        generation: Int,
    ): Map<String, VerseListPreview> {
        if (lists.isEmpty()) return emptyMap()
        val snapshot = verseListTierSnapshot(
            sourcePreferences = sourcePreferences,
            mangaExtensionManager = mangaExtensionManager,
            animeExtensionManager = animeExtensionManager,
        )
        val libraryManga = try {
            getLibraryManga.await().distinctBy { it.manga.id }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
        val libraryAnime = try {
            getLibraryAnime.await().distinctBy { it.anime.id }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
        return lists.associate { listResponse ->
            val resolved = coroutineScope {
                listResponse.items.map { item ->
                    async {
                        val isAnime = item.type == SyncLibraryEntry.TYPE_ANIME
                        val libraryMangaId = if (isAnime) {
                            null
                        } else {
                            verseListLibraryMangaIdOf(item, libraryManga.map { it.manga })
                        }
                        val libraryAnimeId = if (isAnime) {
                            verseListLibraryAnimeIdOf(item, libraryAnime.map { it.anime })
                        } else {
                            null
                        }
                        val libraryEntry = libraryManga
                            .firstOrNull { it.manga.id == libraryMangaId }?.manga
                        val libraryAnimeEntry = libraryAnime
                            .firstOrNull { it.anime.id == libraryAnimeId }?.anime
                        val entrySourceId = libraryEntry?.source
                            ?: libraryAnimeEntry?.source
                        val entryUrl = libraryEntry?.url ?: libraryAnimeEntry?.url
                        // A library-matched item is judged as
                        // its entry row — entry title, entry
                        // AniList id, source, url and proof —
                        // so its fingerprint is byte-identical
                        // to Library's and a verdict either
                        // surface records seeds the other. An
                        // unmatched item keeps its own
                        // backend identity.
                        val identityTitle = libraryEntry?.title
                            ?: libraryAnimeEntry?.title ?: item.title
                        val identityAnilistId = when {
                            libraryEntry != null -> libraryEntry.anilistId
                            libraryAnimeEntry != null -> libraryAnimeEntry.anilistId
                            else -> item.anilistId
                        }
                        val fingerprintBefore = previewFingerprint(
                            title = identityTitle,
                            isAnime = isAnime,
                            anilistId = identityAnilistId,
                            entrySourceId = entrySourceId,
                            entryUrl = entryUrl,
                        )
                        val result = try {
                            workMetadataService.getMetadataResult(
                                title = identityTitle,
                                isAnime = isAnime,
                                anilistId = identityAnilistId,
                                entrySourceId = entrySourceId,
                                entryUrl = entryUrl,
                            )
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            WorkMetadataService.MetadataResult.Failure()
                        }
                        val exactMetadata = (
                            result as?
                                WorkMetadataService.MetadataResult.Success
                            )
                            ?.metadata
                            ?.takeIf { it.matchConfidence == 3 }
                        val settled = exactMetadata != null ||
                            result is WorkMetadataService.MetadataResult.NoMatch
                        // Drift check: the proof key is the one
                        // identity input that can change under a
                        // running lookup (a manual confirm). A
                        // drifted verdict is never recorded; the
                        // library fingerprint collector already
                        // scheduled the recompute that settles
                        // the new identity.
                        val fingerprintAfter = previewFingerprint(
                            title = identityTitle,
                            isAnime = isAnime,
                            anilistId = identityAnilistId,
                            entrySourceId = entrySourceId,
                            entryUrl = entryUrl,
                        )
                        val drifted = fingerprintAfter != fingerprintBefore
                        if (settled &&
                            !drifted &&
                            entrySourceId != null &&
                            entryUrl != null &&
                            previewGeneration.get() == generation
                        ) {
                            workMetadataService.recordSettledAdultVerdict(
                                isAnime = isAnime,
                                entrySourceId = entrySourceId,
                                entryUrl = entryUrl,
                                identityFingerprint = fingerprintAfter,
                                isAdult = exactMetadata?.isAdult,
                            )
                        }
                        // A persisted adult verdict holds until
                        // the answer settles: guarded matches
                        // and failures keep the title hidden
                        // below ALL, a settled answer replaces it.
                        // Owner policy: unknown/unsettled reads as
                        // allowed (persistedAdultVerdict answers
                        // false), never adult by default.
                        val persistedAdult = if (
                            entrySourceId != null &&
                            entryUrl != null &&
                            workMetadataService.persistedAdultVerdict(
                                isAnime = isAnime,
                                entrySourceId = entrySourceId,
                                entryUrl = entryUrl,
                                identityFingerprint = fingerprintAfter,
                            )
                        ) {
                            true
                        } else {
                            null
                        }
                        // A drifted verdict publishes the persisted
                        // verdict if one exists, else allowed
                        // (unknown never hides, owner policy)
                        // until the recompute settles the
                        // current proof. Recording stays
                        // skipped on drift (above).
                        val metadataAdult = when {
                            drifted -> persistedAdult ?: false
                            settled -> exactMetadata?.isAdult
                            else -> persistedAdult
                        }
                        val hidden = if (isAnime) {
                            verseListAnimeHidden(
                                snapshot,
                                libraryAnimeEntry?.source,
                                metadataAdult,
                            )
                        } else {
                            verseListMangaHidden(
                                snapshot,
                                libraryEntry?.source,
                                metadataAdult,
                            )
                        }
                        // The hidden count names only
                        // settled-adult titles: hidden by
                        // the source's own warning, or by an
                        // adult verdict settled for the
                        // current identity (this lookup's
                        // conf-3 answer, or a persisted
                        // record under the current
                        // fingerprint). A drifted title hidden
                        // only by a persisted verdict stays
                        // uncounted until its recompute
                        // settles — counting it would claim
                        // a proven-adult title the tier may
                        // not be hiding at all.
                        val sourceHidden = if (isAnime) {
                            verseListAnimeHidden(
                                snapshot,
                                libraryAnimeEntry?.source,
                                null,
                            )
                        } else {
                            verseListMangaHidden(
                                snapshot,
                                libraryEntry?.source,
                                null,
                            )
                        }
                        val settledAdultProof = !drifted &&
                            (exactMetadata?.isAdult == true || persistedAdult == true)
                        PreviewItemResolution(
                            title = item.title,
                            hidden = hidden,
                            unresolved = drifted ||
                                result is
                                    WorkMetadataService.MetadataResult.Failure,
                            countedHidden = hidden &&
                                (sourceHidden || settledAdultProof),
                            // Hidden only by a persisted verdict
                            // on drift (the source
                            // itself does not hide it): the
                            // preview names it as checking
                            // instead of dropping it silently.
                            checking = hidden && drifted && !sourceHidden,
                        )
                    }
                }.awaitAll()
            }
            listResponse.list.id to VerseListPreview(
                visibleTitles = resolved.filterNot { it.hidden }.map { it.title },
                hiddenCount = resolved.count { it.countedHidden },
                totalCount = resolved.size,
                hasUnresolved = resolved.any { it.unresolved },
                extensionsReady = snapshot.extensionsReady,
                checkingCount = resolved.count { it.checking },
            )
        }
    }

    private data class PreviewItemResolution(
        val title: String,
        val hidden: Boolean,
        val unresolved: Boolean,
        /** Hidden with settled-adult proof; drives the count. */
        val countedHidden: Boolean,
        /** Hidden by persisted verdict on drift; named as checking. */
        val checking: Boolean,
    )

    /** Retries the lists and following loads after a failure. */
    fun retrySignedInData() {
        _state.update { it.copy(listsError = false, followingError = false) }
        refreshSignedInData()
    }

    /**
     * Publishes a working op's state only while its
     * claimed generation is still current: the check
     * runs inside the update, so check and publish are
     * atomic against a sign-out, a cancel or a newer op
     * claiming a fresher generation in between. Returns
     * whether the publish landed.
     */
    private fun publishWorking(
        generation: Int,
        transform: (VerseProfileUiState) -> VerseProfileUiState,
    ): Boolean {
        var published = false
        _state.update { state ->
            if (workingGeneration.get() == generation) {
                published = true
                transform(state)
            } else {
                published = false
                state
            }
        }
        return published
    }

    /** Cancels the running profile operation and frees the dialog. */
    fun cancelWorking(timedOut: Boolean = false) {
        // Claim a fresh generation first: a job past its
        // last suspension cannot be stopped by cancel
        // alone, and its publish must not resurrect the
        // working state or overwrite the timeout error.
        workingGeneration.incrementAndGet()
        workingJob?.cancel()
        workingJob = null
        _state.update {
            it.copy(
                isWorking = false,
                workingOp = null,
                error = if (timedOut) "working_timeout" else it.error,
            )
        }
    }

    fun signIn(activity: Activity) {
        if (_state.value.isWorking) return
        val generation = workingGeneration.incrementAndGet()
        publishWorking(generation) {
            it.copy(isWorking = true, workingOp = VerseWorkingOp.SigningIn, error = null)
        }
        workingJob = screenModelScope.launch {
            if (workingGeneration.get() != generation) return@launch
            when (val result = authManager.signIn(activity)) {
                is VerseSignInResult.Success -> {
                    publishWorking(generation) {
                        it.copy(isWorking = false, workingOp = null)
                    }
                }

                VerseSignInResult.Cancelled -> {
                    publishWorking(generation) {
                        it.copy(isWorking = false, workingOp = null)
                    }
                }

                is VerseSignInResult.Failure -> {
                    publishWorking(generation) {
                        it.copy(
                            isWorking = false,
                            workingOp = null,
                            error = result.errorCode,
                        )
                    }
                }
            }
        }
    }

    fun saveUsername(username: String) {
        updateProfile(UpdateProfileRequest(username = cleanUsername(username)))
    }

    fun saveProfile(username: String, displayName: String, bio: String) {
        updateProfile(
            UpdateProfileRequest(
                username = cleanUsername(username).ifBlank { null },
                displayName = displayName.trim(),
                bio = bio.trim(),
            ),
        )
    }

    /** Usernames are stored bare; a typed leading @ is display only. */
    private fun cleanUsername(username: String): String {
        return username.trim().removePrefix("@").trim()
    }

    private fun updateProfile(request: UpdateProfileRequest) {
        // Entry guard, like signIn/avatar: a second tap
        // while an op runs is ignored, so the profile
        // write cannot double-run; the running op owns
        // the dialog and closes it on publish.
        if (_state.value.isWorking) return
        val generation = workingGeneration.incrementAndGet()
        publishWorking(generation) {
            it.copy(
                isWorking = true,
                workingOp = VerseWorkingOp.SavingProfile,
                error = null,
            )
        }
        workingJob = screenModelScope.launchIO {
            if (workingGeneration.get() != generation) return@launchIO
            try {
                authManager.updateProfile(request)
                val published = publishWorking(generation) {
                    it.copy(
                        isWorking = false,
                        workingOp = null,
                        showEditProfile = false,
                    )
                }
                if (published) refreshSignedInData()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // A username conflict/invalid name is the one
                // profile failure the user can fix by typing:
                // name it instead of the generic error.
                val code = (e as? VerseBackendException)?.errorCode.orEmpty()
                publishWorking(generation) {
                    it.copy(
                        isWorking = false,
                        workingOp = null,
                        error = if (code.contains("username")) {
                            "username_unavailable"
                        } else {
                            "profile_update_failed"
                        },
                    )
                }
            }
        }
    }

    /**
     * Reads and uploads a picked avatar in the screen-model
     * scope: rotation or leaving the composition mid-read
     * cannot drop the pick, and every failure surfaces as a
     * plain error state (Retry reopens the picker; a too-large
     * pick says so by name).
     */
    fun onAvatarPicked(context: Context, uri: Uri) {
        if (_state.value.isWorking) return
        val generation = workingGeneration.incrementAndGet()
        publishWorking(generation) {
            it.copy(
                isWorking = true,
                workingOp = VerseWorkingOp.UploadingAvatar,
                error = null,
            )
        }
        val appContext = context.applicationContext
        workingJob = screenModelScope.launchIO {
            if (workingGeneration.get() != generation) return@launchIO
            try {
                val raw = readAvatarBytes(appContext, uri)
                val bytes = raw?.let { normalizeAvatar(it) }
                val contentType = "image/jpeg"
                when {
                    bytes == null -> publishWorking(generation) {
                        it.copy(
                            isWorking = false,
                            workingOp = null,
                            error = "avatar_upload_failed",
                        )
                    }

                    bytes.isEmpty() -> publishWorking(generation) {
                        it.copy(
                            isWorking = false,
                            workingOp = null,
                            error = "avatar_too_large",
                        )
                    }

                    else -> {
                        authManager.uploadAvatar(bytes, contentType)
                        publishWorking(generation) {
                            it.copy(isWorking = false, workingOp = null)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: VerseBackendException) {
                publishWorking(generation) {
                    it.copy(
                        isWorking = false,
                        workingOp = null,
                        error =
                        when {
                            e.statusCode == 413 -> "avatar_too_large"
                            e.statusCode == 415 -> "avatar_type_invalid"
                            e.statusCode == 401 -> "avatar_sign_in_required"
                            else -> "avatar_upload_failed"
                        },
                    )
                }
            } catch (_: Exception) {
                publishWorking(generation) {
                    it.copy(
                        isWorking = false,
                        workingOp = null,
                        error = "network_error",
                    )
                }
            }
        }
    }

    fun createList(title: String, isPublic: Boolean) {
        // Entry guard, like signIn/avatar: a second tap
        // while an op runs is ignored, so one tap can
        // never create two lists; the running op owns
        // the dialog and settles it on publish.
        if (_state.value.isWorking) return
        val generation = workingGeneration.incrementAndGet()
        publishWorking(generation) {
            it.copy(
                isWorking = true,
                workingOp = VerseWorkingOp.CreatingList,
                error = null,
            )
        }
        workingJob = screenModelScope.launchIO {
            if (workingGeneration.get() != generation) return@launchIO
            val id = socialRepository.createList(
                title = title.trim(),
                visibility = if (isPublic) {
                    CreateListRequest.VISIBILITY_PUBLIC
                } else {
                    CreateListRequest.VISIBILITY_PRIVATE
                },
            )
            val published = publishWorking(generation) {
                it.copy(
                    isWorking = false,
                    workingOp = null,
                    // A failed create keeps the dialog open with
                    // the typed title intact, like Edit profile.
                    showCreateList = id == null,
                    error = if (id == null) "list_create_failed" else null,
                )
            }
            if (published && id != null) refreshSignedInData()
        }
    }

    fun syncNow() {
        syncManager.syncNow()
    }

    fun signOut() {
        screenModelScope.launchIO { authManager.signOut() }
    }

    fun deleteAccount() {
        // Entry guard, like signIn/avatar: a second tap
        // while an op runs is ignored, so the delete
        // cannot double-run against an account the
        // first call already removed.
        if (_state.value.isWorking) return
        val generation = workingGeneration.incrementAndGet()
        publishWorking(generation) {
            it.copy(
                isWorking = true,
                workingOp = VerseWorkingOp.DeletingAccount,
                error = null,
                showDeleteConfirm = false,
            )
        }
        workingJob = screenModelScope.launchIO {
            if (workingGeneration.get() != generation) return@launchIO
            try {
                authManager.deleteAccount()
                publishWorking(generation) {
                    it.copy(isWorking = false, workingOp = null)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                publishWorking(generation) {
                    it.copy(
                        isWorking = false,
                        workingOp = null,
                        error = "delete_failed",
                    )
                }
            }
        }
    }

    fun setShowDeleteConfirm(show: Boolean) {
        _state.update { it.copy(showDeleteConfirm = show) }
    }

    fun setShowEditProfile(show: Boolean) {
        _state.update { it.copy(showEditProfile = show) }
    }

    fun setShowCreateList(show: Boolean) {
        _state.update { it.copy(showCreateList = show) }
    }

    fun dismissError() {
        _state.update { it.copy(error = null) }
    }

    private companion object {
        const val MAX_PREVIEW_RETRIES = 3
        const val PREVIEW_RETRY_DELAY_MS = 15_000L
        const val LIBRARY_PREVIEW_DEBOUNCE_MS = 800L

        // One final preview retry five quiet minutes after
        // the chain exhausts.
        const val FINAL_PREVIEW_RETRY_DELAY_MS = 5 * 60 * 1000L
    }
}

/** Largest avatar the upload accepts; bigger picks are refused plainly. */
private const val MAX_AVATAR_BYTES = 25 * 1024 * 1024

/**
 * Reads an avatar pick with a hard size cap: the stream is read
 * in chunks and abandoned past [MAX_AVATAR_BYTES], so a huge
 * image can never exhaust memory. Returns null when the pick
 * cannot be read at all, and an empty array when it is too
 * large — the caller turns each into its own plain message.
 */
private fun readAvatarBytes(context: Context, uri: Uri): ByteArray? {
    val input = context.contentResolver.openInputStream(uri) ?: return null
    input.use { stream ->
        val buffer = ByteArray(64 * 1024)
        val output = ByteArrayOutputStream()
        while (true) {
            val read = stream.read(buffer)
            if (read < 0) break
            if (output.size() + read > MAX_AVATAR_BYTES) {
                return ByteArray(0)
            }
            output.write(buffer, 0, read)
        }
        val bytes = output.toByteArray()
        // A genuinely empty pick is unreadable, not too large.
        return bytes.takeIf { it.isNotEmpty() }
    }
}

/**
 * Normalize any picked image (PNG/WebP/HEIC-decoded/huge camera photo)
 * to a center-cropped 512x512 JPEG under the server cap, so format
 * and size can never make the upload fail. Null = undecodable image.
 */
private fun normalizeAvatar(raw: ByteArray): ByteArray? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= 512 && bounds.outHeight / (sample * 2) >= 512) {
        sample *= 2
    }
    val bitmap =
        BitmapFactory.decodeByteArray(
            raw,
            0,
            raw.size,
            BitmapFactory.Options().apply { inSampleSize = sample },
        ) ?: return null
    val side = minOf(bitmap.width, bitmap.height)
    val cropped =
        Bitmap.createBitmap(
            bitmap,
            (bitmap.width - side) / 2,
            (bitmap.height - side) / 2,
            side,
            side,
        )
    val scaled = Bitmap.createScaledBitmap(cropped, 512, 512, true)
    val out = ByteArrayOutputStream()
    scaled.compress(Bitmap.CompressFormat.JPEG, 85, out)
    return out.toByteArray().takeIf { it.isNotEmpty() }
}
