package eu.kanade.tachiyomi.ui.party

import android.content.Context
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.backend.VerseAuthManager
import eu.kanade.tachiyomi.data.backend.VerseAuthState
import eu.kanade.tachiyomi.data.backend.VersePanelApi
import eu.kanade.tachiyomi.data.backend.VersePartyApi
import eu.kanade.tachiyomi.data.backend.VersePartyException
import eu.kanade.tachiyomi.data.metadata.WorkMetadataService
import eu.kanade.tachiyomi.data.stats.ActivityRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import tachiyomi.domain.party.PartyChatRequest
import tachiyomi.domain.party.PartyCreateRequest
import tachiyomi.domain.party.PartyEvent
import tachiyomi.domain.party.PartyJoinRequest
import tachiyomi.domain.party.PartyKickRequest
import tachiyomi.domain.party.PartyLogic
import tachiyomi.domain.party.PartyMember
import tachiyomi.domain.party.PartyMessage
import tachiyomi.domain.party.PartyPreviewResponse
import tachiyomi.domain.party.PartyReactRequest
import tachiyomi.domain.party.PartyRoom
import tachiyomi.domain.party.PartySettingsRequest
import tachiyomi.domain.party.PartyStateResponse
import tachiyomi.domain.party.PartySyncRequest
import tachiyomi.domain.party.PartySyncState
import tachiyomi.domain.work.AdultPolicy
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** Work context a party is created from (reader/player/detail). */
data class PartyCreateContext(
    val kind: String,
    val workKey: String,
    val title: String,
    val chapter: Double,
    val page: Int = 0,
    val positionSeconds: Double = 0.0,
    val playing: Boolean = false,
    /** Explicit-hentai verdict only (owner policy):
     * mature/ecchi/unknown pass false. */
    val isAdult: Boolean,
    /** Own library progress, sent as myChapter when joining a
     * room for this same work from the lobby instead. */
    val myChapter: Double? = null,
    /** Own page within [myChapter] (manga spoiler check). */
    val myPage: Int = 0,
    /** Own position within [myChapter] episode (anime check). */
    val myPositionSeconds: Double = 0.0,
    /** Entry genres, for the create-time explicit re-check. */
    val entryGenres: List<String> = emptyList(),
    /** Metadata lookup identity, used when [metadataSettled]
     * is false: create awaits the verdict instead of declaring
     * the room non-adult on a half-loaded detail page. */
    val anilistId: Long? = null,
    val sourceId: Long? = null,
    val entryUrl: String? = null,
    /** False while provider metadata is still loading at the
     * entry point; [PartyManager.create] awaits it (bounded)
     * and re-runs the explicit verdict before declaring. */
    val metadataSettled: Boolean = true,
    /** NSFW-declared source: completes AdultPolicy's combo arm
     * (settled metadata adult / strong tag + NSFW source). */
    val sourceIsNsfw: Boolean = false,
    /** Settled provider metadata, re-derived in create so the
     * combo arm holds even when the site verdict omitted it. */
    val metadataGenres: List<String> = emptyList(),
    val metadataIsAdult: Boolean = false,
    val metadataConfidence: Int = 0,
)

enum class PartyConnection { IDLE, CONNECTED, RECONNECTING }

/** Terminal poll outcome: shown until dismissed, never retried. */
enum class PartyTerminal { SIGN_IN_REQUIRED, ROOM_ENDED, KICKED, ADULT_BLOCKED }

enum class PartyNotice {
    KICKED,
    ENDED,
    EXPIRED,
    HOST_LEFT,
    CHAPTER_CHANGED,
    REACTION,
    JOINED,
    LEFT,
    ADULT_BLOCKED,
    SYNC_FAILED,
}

data class PartyUiState(
    val room: PartyRoom? = null,
    val members: List<PartyMember> = emptyList(),
    val messages: List<PartyMessage> = emptyList(),
    val connection: PartyConnection = PartyConnection.IDLE,
    val followHost: Boolean = true,
    val serverNow: Long = 0L,
    /** Device time [serverNow] was received (extrapolation). */
    val serverNowReceivedAtMs: Long = 0L,
    val busy: Boolean = false,
    val errorCode: String? = null,
    val terminal: PartyTerminal? = null,
    /** Host sync pushes are failing persistently. */
    val syncFailed: Boolean = false,
    val blockedUserIds: Set<String> = emptySet(),
) {
    val inRoom: Boolean get() = room != null
    val onlineCount: Int get() = members.count { it.online }
}

data class PartyNoticeEvent(
    val notice: PartyNotice,
    val displayName: String = "",
    val reaction: String = "",
    val chapter: Double = 0.0,
)

/** Saved-room resume needs a fresh spoiler acknowledgement. */
data class PartyResumePrompt(
    val code: String,
    val title: String,
    val hostChapter: Double,
)

/**
 * Singleton party session: owns the poll loop (2s foreground
 * only, exponential backoff to 15s on transient failure,
 * terminal stop on 401/403/404/410), message/event cursors,
 * host sync pushes (throttled, bounded retry, latest wins) and
 * the guest follow switch.
 *
 * The last room is persisted bound to the account that joined
 * it plus the spoiler-acknowledged chapter: process death
 * resumes only for the same account and only silently when the
 * host has not moved past the acknowledged chapter. Account
 * switch/logout and tier lowering below an adult room exit
 * immediately, even offline.
 */
class PartyManager(
    context: Context,
    private val api: VersePartyApi,
    private val panelApi: VersePanelApi,
    private val authManager: VerseAuthManager,
    private val sourcePreferences: SourcePreferences,
    private val metadataService: WorkMetadataService = Injekt.get(),
) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val _state = MutableStateFlow(
        PartyUiState(
            followHost = prefs.getBoolean(KEY_FOLLOW, true),
            blockedUserIds = loadBlocked(authManager.currentUser?.id),
        ),
    )
    val state: StateFlow<PartyUiState> = _state.asStateFlow()

    private val _notices = MutableSharedFlow<PartyNoticeEvent>(extraBufferCapacity = 16)
    val notices: SharedFlow<PartyNoticeEvent> = _notices.asSharedFlow()

    private val _adultAllowed = MutableStateFlow(sourcePreferences.animeNsfwVisible())
    val adultAllowedFlow: StateFlow<Boolean> = _adultAllowed.asStateFlow()

    private val _resumePrompt = MutableStateFlow<PartyResumePrompt?>(null)
    val resumePrompt: StateFlow<PartyResumePrompt?> = _resumePrompt.asStateFlow()

    private val _pendingJoinCode = MutableStateFlow(prefs.getString(KEY_PENDING_CODE, null))
    val pendingJoinCode: StateFlow<String?> = _pendingJoinCode.asStateFlow()

    /** Create context handed over from reader/player/detail entry. */
    var pendingCreateContext: PartyCreateContext? = null

    /** Reader/player asked for the lobby before MainActivity's
     * navigator existed (cold start): consumed by composition. */
    private val _pendingLobbyOpen = MutableStateFlow(false)
    val pendingLobbyOpen: StateFlow<Boolean> = _pendingLobbyOpen.asStateFlow()

    fun setPendingLobbyOpen() {
        _pendingLobbyOpen.value = true
    }

    fun consumePendingLobbyOpen(): Boolean {
        val pending = _pendingLobbyOpen.value
        _pendingLobbyOpen.value = false
        return pending
    }

    private var pollJob: Job? = null
    private var syncJob: Job? = null
    private var foreground =
        ProcessLifecycleOwner.get().lifecycle.currentState
            .isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
    private var lastEventSeq = 0L
    private var lastMessageSeq = 0L
    private var lastStateSeq = -1L
    private var lastSyncPushMs = 0L
    private var lastPushedState: PartySyncState? = null
    private var pendingSyncState: PartySyncState? = null
    private var lastNotifiedHostChapter: Double? = null

    /** Account that owns the live room session (enterRoom). */
    private var liveRoomOwner: String? = null

    /** Last auth emission seen; distinguishes first emission
     * (restore) from a real switch/logout. */
    private var authSeen = false
    private var lastAuthUserId: String? = null

    private fun blockedKey(userId: String?): String =
        if (userId == null) KEY_BLOCKED else "${KEY_BLOCKED}_$userId"

    private fun loadBlocked(userId: String?): Set<String> =
        prefs.getStringSet(blockedKey(userId), emptySet()).orEmpty()

    val isSignedIn: Boolean get() = authManager.isSignedIn
    val myUserId: String? get() = authManager.currentUser?.id
    val adultAllowed: Boolean get() = _adultAllowed.value

    /** Saved room code, only while it belongs to this account. */
    val savedRoomCode: String?
        get() {
            val code = prefs.getString(KEY_ROOM_CODE, null) ?: return null
            val owner = prefs.getString(KEY_ROOM_USER, null)
            return code.takeIf { owner != null && owner == myUserId }
        }

    private val savedAckedChapter: Double
        get() = prefs.getFloat(KEY_ACKED_CHAPTER, 0f).toDouble()

    init {
        // Tier lowering: leave an adult room at once, even
        // offline (render gates also hide it before this runs).
        scope.launch {
            sourcePreferences.animeNsfwVisibleChanges().collect { allowed ->
                _adultAllowed.value = allowed
                val room = _state.value.room
                if (!allowed && room != null && room.isAdult) {
                    leaveBestEffort(room.code)
                    exitRoom(
                        notice = PartyNotice.ADULT_BLOCKED,
                        terminal = PartyTerminal.ADULT_BLOCKED,
                    )
                }
            }
        }
        // Account switch/logout: saved room and live session are
        // bound to the account that joined.
        scope.launch {
            authManager.state.collect { auth ->
                val userId = (auth as? VerseAuthState.SignedIn)?.user?.id
                val switched = authSeen && lastAuthUserId != userId
                val wasSignedIn = lastAuthUserId != null
                authSeen = true
                lastAuthUserId = userId
                val savedOwner = prefs.getString(KEY_ROOM_USER, null)
                if (savedOwner != null && savedOwner != userId) {
                    clearSavedRoom()
                    _resumePrompt.value = null
                }
                // Live room belongs to its owner account: ANY
                // owner change (switch to another account, not
                // only logout) exits at once, before the new
                // account can poll/chat as the old member.
                if (_state.value.room != null && liveRoomOwner != userId) {
                    exitRoom(
                        notice = null,
                        terminal = if (userId == null) {
                            PartyTerminal.SIGN_IN_REQUIRED
                        } else {
                            null
                        },
                        clearSaved = userId != null,
                    )
                }
                if (switched && wasSignedIn) {
                    // Per-account leftovers never cross accounts:
                    // pending create/join and the blocked list.
                    // (Signed-out -> sign-in keeps the pending
                    // invite code so deep links survive login.)
                    pendingCreateContext = null
                    setPendingJoinCode(null)
                    _resumePrompt.value = null
                    _state.update { it.copy(blockedUserIds = loadBlocked(userId)) }
                } else if (switched) {
                    _state.update { it.copy(blockedUserIds = loadBlocked(userId)) }
                }
            }
        }
        // Poll only while the app is foregrounded; resume with an
        // immediate poll on return.
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    foreground = true
                    _state.value.room?.code?.let { startPolling(it) }
                }

                override fun onStop(owner: LifecycleOwner) {
                    foreground = false
                    pollJob?.cancel()
                    pollJob = null
                }
            },
        )
    }

    fun isHost(room: PartyRoom? = _state.value.room): Boolean =
        room != null && room.hostId == myUserId

    fun setFollowHost(follow: Boolean) {
        prefs.edit().putBoolean(KEY_FOLLOW, follow).apply()
        _state.update { it.copy(followHost = follow) }
    }

    fun clearTerminal() {
        _state.update { it.copy(terminal = null) }
    }

    /** Deep-link code waiting for sign-in/onboarding to finish. */
    fun setPendingJoinCode(code: String?) {
        val normalized = code?.let { PartyLogic.normalizeCode(it) }
        _pendingJoinCode.value = normalized
        prefs.edit().apply {
            if (normalized == null) {
                remove(KEY_PENDING_CODE)
            } else {
                putString(KEY_PENDING_CODE, normalized)
            }
        }.apply()
    }

    fun consumePendingJoinCode(): String? {
        val code = _pendingJoinCode.value
        if (code != null) setPendingJoinCode(null)
        return code
    }

    fun isKickedLocally(code: String): Boolean {
        val userId = myUserId ?: return false
        return "$code|$userId" in prefs.getStringSet(KEY_KICKED, emptySet()).orEmpty()
    }

    private fun markKicked(code: String) {
        val userId = myUserId ?: return
        val kicked = prefs.getStringSet(KEY_KICKED, emptySet()).orEmpty() + "$code|$userId"
        prefs.edit().putStringSet(KEY_KICKED, kicked).apply()
        if (prefs.getString(KEY_ROOM_CODE, null) == code) clearSavedRoom()
    }

    private fun kickedException(): VersePartyException =
        VersePartyException(403, "party_kicked_local")

    suspend fun preview(code: String): PartyPreviewResponse {
        if (isKickedLocally(code)) throw kickedException()
        return try {
            api.preview(code, adultAllowed)
        } catch (e: VersePartyException) {
            if (e.isKicked) markKicked(code)
            throw e
        }
    }

    suspend fun create(context: PartyCreateContext): PartyRoom {
        _state.update { it.copy(busy = true, errorCode = null, terminal = null) }
        try {
            // Metadata still loading at the entry point: await
            // the verdict (bounded) and re-run the explicit
            // check with the NSFW-source combo signal, instead
            // of declaring non-adult from a half-loaded page.
            // Timeout/failure = unknown, which the owner policy
            // allows; entry explicit tags already declared.
            val sourceIsNsfw = context.sourceIsNsfw || (
                context.sourceId?.let { sourceId ->
                    if (context.kind == PartyLogic.KIND_ANIME) {
                        ActivityRepository.isAdultAnimeSource(sourceId)
                    } else {
                        ActivityRepository.isAdultMangaSource(sourceId)
                    }
                } ?: false
                )
            // Always re-derive from settled metadata too: a site
            // verdict that omitted sourceIsNsfw must not lose the
            // combo arm (conf-3 adult + NSFW source).
            var isAdult = context.isAdult || AdultPolicy.isExplicitHentai(
                entryGenres = context.entryGenres,
                metadataGenres = context.metadataGenres,
                metadataIsAdult = context.metadataIsAdult,
                metadataConfidence = context.metadataConfidence,
                sourceIsNsfw = sourceIsNsfw,
            )
            if (!context.metadataSettled) {
                val meta = withTimeoutOrNull(METADATA_AWAIT_MS) {
                    runCatching {
                        metadataService.getMetadata(
                            title = context.title,
                            isAnime = context.kind == PartyLogic.KIND_ANIME,
                            anilistId = context.anilistId,
                            entrySourceId = context.sourceId,
                            entryUrl = context.entryUrl,
                        )
                    }.getOrNull()
                }
                if (meta != null) {
                    isAdult = isAdult || AdultPolicy.isExplicitHentai(
                        entryGenres = context.entryGenres,
                        metadataGenres = meta.genres,
                        metadataIsAdult = meta.isAdult,
                        metadataConfidence = meta.matchConfidence,
                        sourceIsNsfw = sourceIsNsfw,
                    )
                }
            }
            // Explicit-hentai room never creates below the ALL
            // tier (local mirror of the server gate).
            if (isAdult && !adultAllowed) {
                throw VersePartyException(403, "adult_blocked")
            }
            val response = api.create(
                PartyCreateRequest(
                    kind = context.kind,
                    workKey = context.workKey,
                    title = context.title,
                    chapter = context.chapter,
                    page = context.page,
                    positionSeconds = context.positionSeconds,
                    playing = context.playing,
                    isAdult = isAdult,
                    adultAllowed = adultAllowed,
                ),
            )
            enterRoom(
                PartyStateResponse(
                    room = response.room,
                    members = response.members,
                    serverNow = response.serverNow,
                ),
                ackedChapter = context.chapter,
            )
            pendingCreateContext = null
            return response.room
        } catch (e: Exception) {
            _state.update { it.copy(busy = false, errorCode = errorCodeOf(e)) }
            throw e
        }
    }

    suspend fun join(
        code: String,
        myChapter: Double? = null,
        myPage: Int = 0,
        myPositionSeconds: Double = 0.0,
        ackSpoiler: Boolean = false,
        hostChapter: Double? = null,
    ): PartyRoom {
        if (isKickedLocally(code)) throw kickedException()
        // Local adult guard: preview first so an explicit room
        // below ALL never even sends the join. Preview failures
        // other than adult/kicked fall through — the server
        // gate stays authoritative.
        try {
            val preview = preview(code)
            if (preview.isAdult && !adultAllowed) {
                throw VersePartyException(403, "adult_blocked")
            }
        } catch (e: VersePartyException) {
            if (e.isAdultBlocked || e.isKicked || e.isKickedLocal) throw e
        } catch (_: Exception) {
            // Transient preview failure: join decides.
        }
        _state.update { it.copy(busy = true, errorCode = null, terminal = null) }
        try {
            val response = api.join(
                code,
                PartyJoinRequest(
                    adultAllowed = adultAllowed,
                    myChapter = myChapter,
                    myPage = myPage,
                    myPositionSeconds = myPositionSeconds,
                    ackSpoiler = ackSpoiler,
                ),
            )
            val acked = when {
                ackSpoiler -> hostChapter ?: response.room.state.chapter
                myChapter != null -> maxOf(myChapter, response.room.state.chapter)
                else -> response.room.state.chapter
            }
            enterRoom(response, ackedChapter = acked)
            _resumePrompt.value = null
            return response.room
        } catch (e: Exception) {
            if (e is VersePartyException && e.isKicked) markKicked(code)
            _state.update { it.copy(busy = false, errorCode = errorCodeOf(e)) }
            throw e
        }
    }

    /**
     * Resumes the persisted room after process death. Previews
     * first: silent rejoin only when the host has not moved past
     * the chapter this account already acknowledged; otherwise a
     * [resumePrompt] asks for a fresh acknowledgement. Kicked,
     * ended and adult-blocked rooms clear the saved code.
     */
    fun resumeSavedRoom() {
        if (_state.value.inRoom || !isSignedIn) return
        val code = savedRoomCode ?: run {
            // Saved for another account (or legacy unbound): drop.
            if (prefs.getString(KEY_ROOM_CODE, null) != null) clearSavedRoom()
            return
        }
        if (isKickedLocally(code)) {
            clearSavedRoom()
            _state.update { it.copy(terminal = PartyTerminal.KICKED) }
            _notices.tryEmit(PartyNoticeEvent(PartyNotice.KICKED))
            return
        }
        scope.launch {
            try {
                val preview = preview(code)
                if (preview.isAdult && !adultAllowed) {
                    clearSavedRoom()
                    _state.update { it.copy(terminal = PartyTerminal.ADULT_BLOCKED) }
                    _notices.tryEmit(PartyNoticeEvent(PartyNotice.ADULT_BLOCKED))
                    return@launch
                }
                val hostChapter = preview.effectiveHostChapter
                val acked = savedAckedChapter
                if (hostChapter > 1.0 && acked < hostChapter) {
                    _resumePrompt.value = PartyResumePrompt(
                        code = code,
                        title = preview.title,
                        hostChapter = hostChapter,
                    )
                } else {
                    join(
                        code,
                        myChapter = acked.takeIf { it > 0.0 },
                        ackSpoiler = acked >= hostChapter && hostChapter > 1.0,
                        hostChapter = hostChapter,
                    )
                }
            } catch (e: VersePartyException) {
                when {
                    e.isKicked || e.isKickedLocal -> {
                        markKicked(code)
                        _state.update { it.copy(terminal = PartyTerminal.KICKED) }
                        _notices.tryEmit(PartyNoticeEvent(PartyNotice.KICKED))
                    }

                    e.isEnded || e.isNotFound -> {
                        clearSavedRoom()
                        _state.update { it.copy(terminal = PartyTerminal.ROOM_ENDED) }
                        _notices.tryEmit(PartyNoticeEvent(PartyNotice.ENDED))
                    }

                    e.isAdultBlocked -> {
                        clearSavedRoom()
                        _state.update { it.copy(terminal = PartyTerminal.ADULT_BLOCKED) }
                        _notices.tryEmit(PartyNoticeEvent(PartyNotice.ADULT_BLOCKED))
                    }

                    e.isSignInRequired ->
                        _state.update { it.copy(terminal = PartyTerminal.SIGN_IN_REQUIRED) }

                    else -> Unit // Transient: saved room stays for retry.
                }
            } catch (_: Exception) {
                // Transient: saved room stays for the next attempt.
            }
        }
    }

    fun dismissResumePrompt() {
        _resumePrompt.value = null
    }

    /**
     * Leaves the room. State clears only on success; a terminal
     * 404/410 (room already gone) also clears. Other failures
     * throw so the UI can surface them and the user can retry.
     * Host leave ends the room for everyone (backend behavior,
     * mirrored by the HOST_LEFT notice guests receive).
     */
    suspend fun leave() {
        val room = _state.value.room ?: return
        try {
            api.leave(room.code, adultAllowed)
        } catch (e: VersePartyException) {
            if (!e.isNotFound && !e.isEnded) throw e
        }
        exitRoom(notice = null)
    }

    suspend fun endRoom() {
        val room = _state.value.room ?: return
        try {
            api.end(room.code, adultAllowed)
        } catch (e: VersePartyException) {
            if (!e.isNotFound && !e.isEnded) throw e
        }
        exitRoom(notice = null)
    }

    private fun leaveBestEffort(code: String) {
        scope.launch {
            runCatching { api.leave(code, adultAllowed = false) }
        }
    }

    suspend fun kick(userId: String) {
        val room = _state.value.room ?: return
        val response = api.kick(room.code, PartyKickRequest(adultAllowed, userId))
        if (response.members.isNotEmpty()) {
            _state.update { it.copy(members = response.members) }
        }
    }

    suspend fun setSyncEnabled(enabled: Boolean) {
        val room = _state.value.room ?: return
        val response = api.settings(room.code, PartySettingsRequest(adultAllowed, enabled))
        // Out-of-order response must not regress newer poll state.
        if (response.room.code == room.code &&
            response.room.stateSeq >= lastStateSeq
        ) {
            lastStateSeq = response.room.stateSeq
            _state.update { current ->
                if (current.room?.code == room.code) {
                    current.copy(room = response.room)
                } else {
                    current
                }
            }
        }
    }

    suspend fun sendChat(body: String) {
        val room = _state.value.room ?: return
        // Local guard: tier lowered under an explicit room —
        // no chat leaves the device below ALL.
        if (room.isAdult && !adultAllowed) {
            throw VersePartyException(403, "adult_blocked")
        }
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return
        val response = api.chat(room.code, PartyChatRequest(adultAllowed, trimmed))
        // Own seq may jump past unseen messages: mergeChat keeps
        // the cursor at the contiguous maximum so the gap is
        // still fetched by the next poll.
        mergeMessages(listOf(response.message), reset = false, serverLastSeq = 0L)
    }

    suspend fun react(reaction: String) {
        val room = _state.value.room ?: return
        if (room.isAdult && !adultAllowed) {
            throw VersePartyException(403, "adult_blocked")
        }
        api.react(room.code, PartyReactRequest(adultAllowed, reaction))
    }

    /** Blocks locally at once (messages hide immediately), then
     * records the block server-side via the panel block API. */
    suspend fun blockUser(userId: String) {
        val blocked = _state.value.blockedUserIds + userId
        prefs.edit().putStringSet(blockedKey(myUserId), blocked).apply()
        _state.update { it.copy(blockedUserIds = blocked) }
        panelApi.blockUser(userId)
    }

    suspend fun reportMessage(message: PartyMessage, reason: String) {
        val room = _state.value.room ?: return
        val targetId = "${message.code.ifBlank { room.code }}:${message.seq}"
        panelApi.reportPartyMessage(targetId, reason)
    }

    /**
     * Host position push. Page/chapter/pause/seek changes go at
     * once (seek passes force); steady playback position is
     * throttled to one push per 5s (guests extrapolate between
     * ticks). Failures retry bounded with backoff; a newer state
     * always wins over a retrying older one, and persistent
     * failure surfaces via [PartyUiState.syncFailed] + notice.
     */
    fun pushHostSync(state: PartySyncState, force: Boolean = false) {
        val room = _state.value.room ?: return
        if (!isHost(room) || !room.syncEnabled) return
        val now = System.currentTimeMillis()
        val prev = lastPushedState
        val material = prev == null ||
            prev.chapter != state.chapter ||
            prev.page != state.page ||
            prev.playing != state.playing ||
            kotlin.math.abs(prev.positionSeconds - state.positionSeconds) >= SEEK_JUMP_SECONDS
        if (!force && !material && now - lastSyncPushMs < SYNC_THROTTLE_MS) return
        if (!force && prev != null && !material &&
            kotlin.math.abs(prev.positionSeconds - state.positionSeconds) < 1.0
        ) {
            return
        }
        lastSyncPushMs = now
        lastPushedState = state
        pendingSyncState = state
        if (syncJob?.isActive == true) return // Retry loop picks up latest.
        syncJob = scope.launch { pushPendingSync(room.code) }
    }

    private suspend fun pushPendingSync(code: String) {
        var failures = 0
        while (true) {
            val state = pendingSyncState ?: return
            if (_state.value.room?.code != code) return
            try {
                val response = api.sync(
                    code,
                    PartySyncRequest(
                        adultAllowed = adultAllowed,
                        chapter = state.chapter,
                        page = state.page,
                        positionSeconds = state.positionSeconds,
                        playing = state.playing,
                    ),
                )
                failures = 0
                if (pendingSyncState == state) pendingSyncState = null
                // Stale sync response (a newer poll already
                // landed) must not regress room state; still
                // advance the seq watermark when it is newer.
                if (response.room.stateSeq >= lastStateSeq) {
                    lastStateSeq = response.room.stateSeq
                    _state.update { current ->
                        if (current.room?.code == code) {
                            current.copy(
                                room = response.room,
                                serverNow = response.serverNow,
                                serverNowReceivedAtMs = System.currentTimeMillis(),
                                syncFailed = false,
                            )
                        } else {
                            current
                        }
                    }
                } else {
                    _state.update { it.copy(syncFailed = false) }
                }
                if (pendingSyncState == null) return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is VersePartyException && e.isTerminal) {
                    pendingSyncState = null
                    handleTerminal(e, code)
                    return
                }
                failures++
                if (failures > MAX_SYNC_RETRIES) {
                    pendingSyncState = null
                    _state.update { it.copy(syncFailed = true) }
                    _notices.tryEmit(PartyNoticeEvent(PartyNotice.SYNC_FAILED))
                    return
                }
                delay(SYNC_RETRY_BASE_MS * failures)
            }
        }
    }

    private fun enterRoom(response: PartyStateResponse, ackedChapter: Double) {
        liveRoomOwner = myUserId
        lastEventSeq = response.lastEventSeq
        // Join/create catch-up: server sends the newest window;
        // its lastMessageSeq is the authoritative cursor.
        lastMessageSeq = maxOf(
            response.lastMessageSeq,
            response.messages.maxOfOrNull { it.seq } ?: 0L,
        )
        lastStateSeq = response.room.stateSeq
        lastPushedState = response.room.state
        lastNotifiedHostChapter = null
        val previousAcked = if (savedRoomCode == response.room.code) savedAckedChapter else 0.0
        prefs.edit()
            .putString(KEY_ROOM_CODE, response.room.code)
            .putString(KEY_ROOM_USER, myUserId)
            .putFloat(KEY_ACKED_CHAPTER, maxOf(previousAcked, ackedChapter).toFloat())
            .apply()
        _state.update {
            it.copy(
                room = response.room,
                members = response.members,
                messages = response.messages.distinctBy { m -> m.seq }.sortedBy { m -> m.seq },
                connection = PartyConnection.CONNECTED,
                serverNow = response.serverNow,
                serverNowReceivedAtMs = System.currentTimeMillis(),
                busy = false,
                errorCode = null,
                terminal = null,
                syncFailed = false,
            )
        }
        startPolling(response.room.code)
    }

    private fun exitRoom(
        notice: PartyNotice?,
        terminal: PartyTerminal? = null,
        clearSaved: Boolean = true,
    ) {
        pollJob?.cancel()
        pollJob = null
        syncJob?.cancel()
        syncJob = null
        pendingSyncState = null
        liveRoomOwner = null
        if (clearSaved) clearSavedRoom()
        _resumePrompt.value = null
        lastEventSeq = 0L
        lastMessageSeq = 0L
        lastStateSeq = -1L
        lastPushedState = null
        lastNotifiedHostChapter = null
        _state.update {
            it.copy(
                room = null,
                members = emptyList(),
                messages = emptyList(),
                connection = PartyConnection.IDLE,
                busy = false,
                terminal = terminal,
                syncFailed = false,
            )
        }
        if (notice != null) _notices.tryEmit(PartyNoticeEvent(notice))
    }

    private fun clearSavedRoom() {
        prefs.edit()
            .remove(KEY_ROOM_CODE)
            .remove(KEY_ROOM_USER)
            .remove(KEY_ACKED_CHAPTER)
            .apply()
    }

    private fun startPolling(code: String) {
        pollJob?.cancel()
        if (!foreground) return
        pollJob = scope.launch {
            var backoffMs = POLL_INTERVAL_MS
            var first = true
            while (true) {
                if (!first) delay(backoffMs)
                first = false
                if (!foreground || _state.value.room?.code != code) break
                try {
                    val response = api.state(
                        code = code,
                        adultAllowed = adultAllowed,
                        sinceEvent = lastEventSeq,
                        sinceMessage = lastMessageSeq,
                    )
                    backoffMs = POLL_INTERVAL_MS
                    applyPoll(response)
                    if (_state.value.room == null) break
                } catch (e: CancellationException) {
                    throw e
                } catch (e: VersePartyException) {
                    when {
                        e.isTerminal -> {
                            handleTerminal(e, code)
                            break
                        }

                        e.isRateLimited -> {
                            _state.update {
                                it.copy(connection = PartyConnection.RECONNECTING)
                            }
                            backoffMs = e.retryAfterMs.coerceIn(POLL_INTERVAL_MS, MAX_RETRY_AFTER_MS)
                        }

                        else -> {
                            _state.update {
                                it.copy(connection = PartyConnection.RECONNECTING)
                            }
                            backoffMs = minOf(backoffMs * 2, MAX_BACKOFF_MS)
                        }
                    }
                } catch (_: Exception) {
                    _state.update { it.copy(connection = PartyConnection.RECONNECTING) }
                    backoffMs = minOf(backoffMs * 2, MAX_BACKOFF_MS)
                }
            }
        }
    }

    /** 401/403/404/410: stop polling, terminal UI, no reconnect. */
    private fun handleTerminal(e: VersePartyException, code: String) {
        when {
            e.isKicked -> {
                markKicked(code)
                exitRoom(PartyNotice.KICKED, PartyTerminal.KICKED)
            }

            e.isAdultBlocked -> {
                leaveBestEffort(code)
                exitRoom(PartyNotice.ADULT_BLOCKED, PartyTerminal.ADULT_BLOCKED)
            }

            e.isSignInRequired -> exitRoom(
                notice = null,
                terminal = PartyTerminal.SIGN_IN_REQUIRED,
                clearSaved = false,
            )

            e.isEnded || e.isNotFound -> exitRoom(
                notice = if (e.errorCode == "party_expired") {
                    PartyNotice.EXPIRED
                } else {
                    PartyNotice.ENDED
                },
                terminal = PartyTerminal.ROOM_ENDED,
            )

            // Generic 403 (not kicked/adult): terminal, but do
            // not claim the room ended — exit quietly.
            else -> exitRoom(notice = null, terminal = null)
        }
    }

    private fun applyPoll(response: PartyStateResponse) {
        val current = _state.value.room ?: return
        if (response.room.code != current.code) return
        // Stale state (out-of-order poll) never overwrites newer
        // room state; events/messages still merge by their own
        // cursors. A messages reset always applies.
        val staleState = response.room.stateSeq < lastStateSeq && !response.messagesReset
        for (event in response.events) {
            if (event.seq > lastEventSeq) {
                lastEventSeq = event.seq
                handleEvent(event)
            }
        }
        if (response.lastEventSeq > lastEventSeq && response.events.isEmpty()) {
            // Server cursor ahead with no events for us (e.g. own
            // actions): safe to advance, nothing was skipped.
            lastEventSeq = response.lastEventSeq
        }
        if (_state.value.room == null) return
        if (!staleState) {
            lastStateSeq = maxOf(lastStateSeq, response.room.stateSeq)
            val previousChapter = current.state.chapter
            _state.update {
                it.copy(
                    room = response.room,
                    members = response.members,
                    connection = PartyConnection.CONNECTED,
                    serverNow = response.serverNow,
                    serverNowReceivedAtMs = System.currentTimeMillis(),
                )
            }
            if (response.room.state.chapter != previousChapter) {
                maybeNotifyChapterChanged(response.room)
            }
        } else {
            _state.update { it.copy(connection = PartyConnection.CONNECTED) }
        }
        mergeMessages(response.messages, response.messagesReset, response.lastMessageSeq)
    }

    private fun maybeNotifyChapterChanged(room: PartyRoom) {
        if (isHost(room) || !_state.value.followHost || !room.syncEnabled) return
        val chapter = room.state.chapter
        if (lastNotifiedHostChapter == chapter) return
        lastNotifiedHostChapter = chapter
        _notices.tryEmit(
            PartyNoticeEvent(PartyNotice.CHAPTER_CHANGED, chapter = chapter),
        )
    }

    private fun handleEvent(event: PartyEvent) {
        when (event.type) {
            "ended" -> exitRoom(
                notice = if (event.payload.reason == "host_left") {
                    PartyNotice.HOST_LEFT
                } else {
                    PartyNotice.ENDED
                },
                terminal = PartyTerminal.ROOM_ENDED,
            )

            "kicked" -> if (event.payload.userId == myUserId) {
                _state.value.room?.code?.let { markKicked(it) }
                exitRoom(PartyNotice.KICKED, PartyTerminal.KICKED)
            }

            "joined" -> if (event.actorId != myUserId) {
                _notices.tryEmit(
                    PartyNoticeEvent(PartyNotice.JOINED, event.payload.displayName.orEmpty()),
                )
            }

            "left" -> if (event.actorId != myUserId) {
                _notices.tryEmit(
                    PartyNoticeEvent(PartyNotice.LEFT, event.payload.displayName.orEmpty()),
                )
            }

            "reaction" -> if (event.actorId != myUserId) {
                _notices.tryEmit(
                    PartyNoticeEvent(
                        PartyNotice.REACTION,
                        event.payload.displayName.orEmpty(),
                        event.payload.reaction.orEmpty(),
                    ),
                )
            }

            "chapter" -> _state.value.room?.let { room ->
                // State-diff in applyPoll is the primary signal;
                // the event covers a change whose state tick was
                // already applied. Deduped by chapter value.
                val chapter = event.payload.chapter ?: room.state.chapter
                if (!isHost(room) && _state.value.followHost && room.syncEnabled &&
                    lastNotifiedHostChapter != chapter
                ) {
                    lastNotifiedHostChapter = chapter
                    _notices.tryEmit(
                        PartyNoticeEvent(PartyNotice.CHAPTER_CHANGED, chapter = chapter),
                    )
                }
            }
        }
    }

    private fun mergeMessages(
        incoming: List<PartyMessage>,
        reset: Boolean,
        serverLastSeq: Long,
    ) {
        val merged = PartyLogic.mergeChat(
            existing = _state.value.messages,
            incoming = incoming,
            cursor = lastMessageSeq,
            reset = reset,
            serverLastSeq = serverLastSeq,
            maxKept = MAX_KEPT_MESSAGES,
        )
        lastMessageSeq = merged.cursor
        if (merged.messages != _state.value.messages) {
            _state.update { it.copy(messages = merged.messages) }
        }
    }

    private fun errorCodeOf(e: Exception): String =
        (e as? VersePartyException)?.errorCode ?: "unknown_error"

    companion object {
        private const val PREFS_NAME = "verse_party"
        private const val KEY_ROOM_CODE = "room_code"
        private const val KEY_ROOM_USER = "room_user_id"
        private const val KEY_ACKED_CHAPTER = "room_acked_chapter"
        private const val KEY_KICKED = "kicked_rooms"
        private const val KEY_BLOCKED = "blocked_users"
        private const val KEY_PENDING_CODE = "pending_join_code"
        private const val KEY_FOLLOW = "follow_host"
        private const val POLL_INTERVAL_MS = 2_000L
        private const val METADATA_AWAIT_MS = 15_000L
        private const val MAX_BACKOFF_MS = 15_000L
        private const val MAX_RETRY_AFTER_MS = 60_000L
        private const val SYNC_THROTTLE_MS = 5_000L
        private const val SEEK_JUMP_SECONDS = 3.0
        private const val MAX_SYNC_RETRIES = 3
        private const val SYNC_RETRY_BASE_MS = 1_000L
        private const val MAX_KEPT_MESSAGES = 200

        /** Reaction codes shared with the backend allow-list. */
        val REACTIONS = PartyLogic.REACTION_CODES
    }
}
