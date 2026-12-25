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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import tachiyomi.domain.party.PartyChatEditRequest
import tachiyomi.domain.party.PartyChatMuteRequest
import tachiyomi.domain.party.PartyChatRequest
import tachiyomi.domain.party.PartyChatSeqRequest
import tachiyomi.domain.party.PartyCountdown
import tachiyomi.domain.party.PartyCountdownRequest
import tachiyomi.domain.party.PartyCreateRequest
import tachiyomi.domain.party.PartyEvent
import tachiyomi.domain.party.PartyJoinRequest
import tachiyomi.domain.party.PartyKickRequest
import tachiyomi.domain.party.PartyLogic
import tachiyomi.domain.party.PartyMember
import tachiyomi.domain.party.PartyMessage
import tachiyomi.domain.party.PartyMessageReaction
import tachiyomi.domain.party.PartyPreviewResponse
import tachiyomi.domain.party.PartyQueueItem
import tachiyomi.domain.party.PartyQueueRequest
import tachiyomi.domain.party.PartyReactRequest
import tachiyomi.domain.party.PartyReadyRequest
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

enum class PartyTransport { NONE, WEBSOCKET, POLLING }

/** Floating reaction over reader/player (2s fade in UI). */
data class PartyFloatingReaction(
    val id: Long,
    val reaction: String,
    val displayName: String,
    val atMs: Long,
)

/** Transient chat bubble over reader/player (optional). */
data class PartyChatBubble(
    val seq: Long,
    val displayName: String,
    val body: String,
    val atMs: Long,
)

/** Guest control proposal awaiting votes (vote mode). */
data class PartyPendingVote(
    val actorId: String,
    val displayName: String,
    val kind: String,
    val chapter: Double? = null,
    /** Proposed state: approving re-sends it as a sync, which
     * is how the backend tallies control votes (majority of
     * active members within 10s executes). */
    val state: PartySyncState? = null,
    val actionKey: String = "",
    val votes: Int = 0,
    val needed: Int = 1,
    val expiresAt: Long = 0L,
)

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
    val transport: PartyTransport = PartyTransport.NONE,
    val rttMs: Long? = null,
    val clockOffsetMs: Long = 0L,
    val unreadCount: Int = 0,
    val typingNames: List<String> = emptyList(),
    val queue: List<PartyQueueItem> = emptyList(),
    val countdown: PartyCountdown? = null,
    val pinnedMessage: PartyMessage? = null,
    val readyUserIds: Set<String> = emptySet(),
    val floatingReactions: List<PartyFloatingReaction> = emptyList(),
    val chatBubbles: List<PartyChatBubble> = emptyList(),
    val chatBubblesEnabled: Boolean = false,
    val pendingVote: PartyPendingVote? = null,
    /** Bumped by guest resync button; follow effects key on it. */
    val resyncCounter: Int = 0,
    val chatHasMoreHistory: Boolean = true,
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
    private val json: Json = Injekt.get(),
) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val _state = MutableStateFlow(
        PartyUiState(
            followHost = prefs.getBoolean(KEY_FOLLOW, true),
            chatBubblesEnabled = prefs.getBoolean(KEY_CHAT_BUBBLES, false),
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
    private var transportJob: Job? = null
    private var wsRetryJob: Job? = null
    private var lastWsSeq = 0L
    private var chatOpen = false
    private var lastReactionSentMs = 0L
    private var lastTypingSentMs = 0L
    private var lastChatSentMs = 0L
    private val typingExpiry = mutableMapOf<String, Pair<String, Long>>()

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

    // Assigned first in init: its event lambda launches into
    // applySocketEvent, which touches the state vars above, so
    // they must initialize before the socket exists.
    private lateinit var socket: PartySocket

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
        socket = PartySocket(api, scope, json) { event ->
            scope.launch { applySocketEvent(event) }
        }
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
                    _state.value.room?.code?.let { startTransport(it) }
                }

                override fun onStop(owner: LifecycleOwner) {
                    foreground = false
                    pollJob?.cancel()
                    pollJob = null
                    wsRetryJob?.cancel()
                    socket.stop()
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

    suspend fun setSyncEnabled(enabled: Boolean) =
        updateSettings(syncEnabled = enabled)

    /**
     * Host room settings. Backend contract: POST/WS "settings"
     * {syncEnabled, slowModeSeconds, controlMode,
     * autoChapterFollow}; chat mute is the separate
     * "chat-mute" {userId, seconds} action (0 unmutes, 3600 =
     * the UI's mute). Optimistic local apply; broadcast/ack
     * confirms, ack error triggers a catch-up poll.
     */
    suspend fun updateSettings(
        syncEnabled: Boolean? = null,
        controlMode: String? = null,
        autoChapterFollow: Boolean? = null,
        chatSlowSeconds: Int? = null,
        muteUserId: String? = null,
        muted: Boolean? = null,
    ) {
        val room = _state.value.room ?: return
        _state.update { current ->
            val currentRoom = current.room ?: return@update current
            current.copy(
                room = currentRoom.copy(
                    syncEnabled = syncEnabled ?: currentRoom.syncEnabled,
                    controlMode = controlMode ?: currentRoom.controlMode,
                    autoChapterFollow = autoChapterFollow
                        ?: currentRoom.autoChapterFollow,
                    chatSlowSeconds = chatSlowSeconds
                        ?: currentRoom.chatSlowSeconds,
                    chatMutedUserIds = when {
                        muteUserId == null || muted == null ->
                            currentRoom.chatMutedUserIds

                        muted -> (currentRoom.chatMutedUserIds + muteUserId)
                            .distinct()

                        else -> currentRoom.chatMutedUserIds - muteUserId
                    },
                ),
                members = if (muteUserId != null && muted != null) {
                    current.members.map { member ->
                        if (member.userId == muteUserId) {
                            member.copy(
                                mutedUntil = if (muted) {
                                    System.currentTimeMillis() + 3_600_000L
                                } else {
                                    0L
                                },
                            )
                        } else {
                            member
                        }
                    }
                } else {
                    current.members
                },
            )
        }
        if (muteUserId != null && muted != null) {
            val seconds = if (muted) 3600 else 0
            val sent = socket.send(
                "chat-mute",
                buildJsonObject {
                    put("adultAllowed", adultAllowed)
                    put("userId", muteUserId)
                    put("seconds", seconds)
                },
            )
            if (!sent) {
                val response = api.chatMute(
                    room.code,
                    PartyChatMuteRequest(adultAllowed, muteUserId, seconds),
                )
                if (response.members.isNotEmpty()) {
                    applyMembers(response.members)
                }
            }
        }
        val hasSettings = syncEnabled != null || controlMode != null ||
            autoChapterFollow != null || chatSlowSeconds != null
        if (!hasSettings) return
        val payload = buildJsonObject {
            put("adultAllowed", adultAllowed)
            syncEnabled?.let { put("syncEnabled", it) }
            controlMode?.let { put("controlMode", it) }
            autoChapterFollow?.let { put("autoChapterFollow", it) }
            chatSlowSeconds?.let { put("slowModeSeconds", it) }
        }
        if (socket.send("settings", payload)) return
        val response = api.settings(
            room.code,
            PartySettingsRequest(
                adultAllowed = adultAllowed,
                syncEnabled = syncEnabled,
                controlMode = controlMode,
                autoChapterFollow = autoChapterFollow,
                chatSlowSeconds = chatSlowSeconds,
            ),
        )
        if (response.room.code == room.code &&
            response.room.stateSeq >= lastStateSeq
        ) {
            lastStateSeq = response.room.stateSeq
            _state.update { current ->
                if (current.room?.code == room.code) {
                    current.copy(
                        room = mergeRoom(response.room, current.members),
                        countdown = response.room.countdown,
                    )
                } else {
                    current
                }
            }
        }
    }

    fun canControl(room: PartyRoom? = _state.value.room): Boolean =
        room != null && (isHost(room) || room.controlMode == PartyLogic.CONTROL_ALL)

    /** Guest resync: follow effects re-apply host state at once. */
    fun requestResync() {
        _state.update { it.copy(resyncCounter = it.resyncCounter + 1) }
    }

    fun setChatOpen(open: Boolean) {
        chatOpen = open
        if (open) {
            _state.update { it.copy(unreadCount = 0) }
            val room = _state.value.room ?: return
            val seq = maxOf(
                lastMessageSeq,
                _state.value.messages.maxOfOrNull { it.seq } ?: 0L,
            )
            if (seq <= 0L) return
            val sent = socket.send(
                "read",
                buildJsonObject {
                    put("adultAllowed", adultAllowed)
                    put("seq", seq)
                },
            )
            if (!sent) {
                scope.launch {
                    runCatching { api.read(room.code, adultAllowed, seq) }
                }
            }
        }
    }

    fun setChatBubblesEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_CHAT_BUBBLES, enabled).apply()
        _state.update {
            it.copy(
                chatBubblesEnabled = enabled,
                chatBubbles = if (enabled) it.chatBubbles else emptyList(),
            )
        }
    }

    suspend fun sendChat(body: String, replyToSeq: Long? = null) {
        val room = _state.value.room ?: return
        if (room.isAdult && !adultAllowed) {
            throw VersePartyException(403, "adult_blocked")
        }
        if (myUserId != null && myUserId in room.chatMutedUserIds) {
            throw VersePartyException(403, "party_muted")
        }
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return
        // Backend slow mode exempts the host.
        val slowMs = if (isHost(room)) 0L else room.chatSlowSeconds * 1000L
        val now = System.currentTimeMillis()
        if (slowMs > 0 && lastChatSentMs > 0L && now - lastChatSentMs < slowMs) {
            throw VersePartyException(
                429,
                "party_slow_mode",
                retryAfterMs = slowMs - (now - lastChatSentMs),
            )
        }
        lastChatSentMs = now
        val sent = socket.send(
            "chat",
            buildJsonObject {
                put("adultAllowed", adultAllowed)
                put("body", trimmed)
                replyToSeq?.let { put("replyToSeq", it) }
            },
        )
        if (sent) {
            // Own message arrives via broadcast echo (or the ack
            // when held, which is never broadcast). Ack errors
            // (muted/slow/blocked) surface via errorCode + poll.
            sendTyping(false)
            return
        }
        val response = api.chat(
            room.code,
            PartyChatRequest(adultAllowed, trimmed, replyToSeq),
        )
        mergeMessages(
            listOf(normalizeMessage(response.message)),
            reset = false,
            serverLastSeq = 0L,
        )
    }

    /** Typing indicator, throttled to one event per 2s. The
     * backend has no typing=false: indicators expire by TTL. */
    fun sendTyping(typing: Boolean = true) {
        if (!typing) return
        _state.value.room ?: return
        val now = System.currentTimeMillis()
        if (now - lastTypingSentMs < TYPING_THROTTLE_MS) return
        lastTypingSentMs = now
        socket.send(
            "typing",
            buildJsonObject { put("adultAllowed", adultAllowed) },
        )
    }

    suspend fun editChat(seq: Long, body: String) {
        val room = _state.value.room ?: return
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return
        if (socket.send(
                "chat-edit",
                buildJsonObject {
                    put("adultAllowed", adultAllowed)
                    put("seq", seq)
                    put("body", trimmed)
                },
            )
        ) {
            updateMessage(seq) {
                it.copy(body = trimmed, editedAt = System.currentTimeMillis())
            }
            return
        }
        val response = api.chatEdit(
            room.code,
            PartyChatEditRequest(adultAllowed, seq, trimmed),
        )
        updateMessage(seq) { normalizeMessage(response.message, it) }
    }

    suspend fun deleteChat(seq: Long) {
        val room = _state.value.room ?: return
        if (!socket.send(
                "chat-delete",
                buildJsonObject {
                    put("adultAllowed", adultAllowed)
                    put("seq", seq)
                },
            )
        ) {
            api.chatDelete(room.code, PartyChatSeqRequest(adultAllowed, seq))
        }
        updateMessage(seq) {
            it.copy(deleted = true, body = "", reactions = emptyList(), pinned = false)
        }
        _state.update { current ->
            current.copy(
                room = if (current.room?.pinnedMessageSeq == seq) {
                    current.room.copy(pinnedMessageSeq = null)
                } else {
                    current.room
                },
                pinnedMessage = current.pinnedMessage
                    ?.takeIf { it.seq != seq },
            )
        }
    }

    suspend fun reactToMessage(seq: Long, reaction: String) {
        val room = _state.value.room ?: return
        if (socket.send(
                "chat-react",
                buildJsonObject {
                    put("adultAllowed", adultAllowed)
                    put("seq", seq)
                    put("reaction", reaction)
                },
            )
        ) {
            updateMessage(seq) { message ->
                message.copy(
                    reactions = toggleReaction(message.reactions, reaction),
                )
            }
            return
        }
        val response = api.chatReact(
            room.code,
            PartyChatSeqRequest(adultAllowed, seq, reaction = reaction),
        )
        updateMessage(seq) { it.copy(reactions = response.reactions) }
    }

    private fun toggleReaction(
        reactions: List<PartyMessageReaction>,
        reaction: String,
    ): List<PartyMessageReaction> {
        val existing = reactions.firstOrNull { it.reaction == reaction }
        return when {
            existing == null -> reactions + PartyMessageReaction(reaction, 1, true)

            existing.mine -> reactions.mapNotNull {
                when {
                    it.reaction != reaction -> it
                    it.count <= 1 -> null
                    else -> it.copy(count = it.count - 1, mine = false)
                }
            }

            else -> reactions.map {
                if (it.reaction == reaction) {
                    it.copy(count = it.count + 1, mine = true)
                } else {
                    it
                }
            }
        }
    }

    suspend fun pinMessage(seq: Long, pinned: Boolean) {
        val room = _state.value.room ?: return
        if (!socket.send(
                "chat-pin",
                buildJsonObject {
                    put("adultAllowed", adultAllowed)
                    if (pinned) put("seq", seq) else put("seq", JsonNull)
                },
            )
        ) {
            val response = api.chatPin(
                room.code,
                PartyChatSeqRequest(adultAllowed, if (pinned) seq else null),
            )
            _state.update { current ->
                current.copy(
                    pinnedMessage = response.pinnedMessage
                        ?.let { normalizeMessage(it) },
                )
            }
        }
        _state.update { current ->
            current.copy(
                room = current.room?.copy(
                    pinnedMessageSeq = if (pinned) seq else null,
                ),
                messages = current.messages.map {
                    it.copy(pinned = pinned && it.seq == seq)
                },
                pinnedMessage = if (pinned) {
                    current.messages.firstOrNull { it.seq == seq }
                        ?.copy(pinned = true) ?: current.pinnedMessage
                } else {
                    null
                },
            )
        }
    }

    /** History pagination: older page before the oldest kept seq. */
    suspend fun loadOlderChat(): Boolean {
        val room = _state.value.room ?: return false
        val oldest = _state.value.messages.minOfOrNull { it.seq } ?: return false
        val response = api.chatHistory(room.code, adultAllowed, oldest)
        _state.update { current ->
            val known = current.messages.mapTo(HashSet()) { it.seq }
            current.copy(
                messages = (
                    response.messages.filter { it.seq !in known } +
                        current.messages
                    ).sortedBy { it.seq },
                chatHasMoreHistory = response.hasMore &&
                    response.messages.isNotEmpty(),
            )
        }
        return response.hasMore
    }

    suspend fun react(reaction: String) {
        val room = _state.value.room ?: return
        if (room.isAdult && !adultAllowed) {
            throw VersePartyException(403, "adult_blocked")
        }
        val now = System.currentTimeMillis()
        if (now - lastReactionSentMs < REACTION_RATE_MS) return
        lastReactionSentMs = now
        addFloatingReaction(reaction, "")
        if (socket.send(
                "react",
                buildJsonObject {
                    put("adultAllowed", adultAllowed)
                    put("reaction", reaction)
                },
            )
        ) {
            return
        }
        api.react(room.code, PartyReactRequest(adultAllowed, reaction))
    }

    // ---- Queue / ready / countdown / vote ----

    suspend fun proposeQueue(context: PartyCreateContext) {
        val room = _state.value.room ?: return
        if (context.isAdult && !adultAllowed) {
            throw VersePartyException(403, "adult_blocked")
        }
        val sent = socket.send(
            "queue",
            buildJsonObject {
                put("adultAllowed", adultAllowed)
                put("kind", context.kind)
                put("workKey", context.workKey)
                put("title", context.title)
                put("chapter", context.chapter)
                put("isAdult", context.isAdult)
            },
        )
        if (!sent) {
            val response = api.queuePropose(
                room.code,
                PartyQueueRequest(
                    adultAllowed = adultAllowed,
                    kind = context.kind,
                    workKey = context.workKey,
                    title = context.title,
                    chapter = context.chapter,
                    isAdult = context.isAdult,
                ),
            )
            _state.update { it.copy(queue = sortQueue(response.queue)) }
        }
    }

    /**
     * Queue actions map to distinct backend endpoints/WS types:
     * vote toggles server-side, pin is exclusive (itemId null
     * unpins all), remove is host-or-proposer. "next" is the
     * countdown flow in [queueNext], never an instant switch
     * from the UI.
     */
    suspend fun queueAction(action: String, item: PartyQueueItem) {
        val room = _state.value.room ?: return
        if (action == "next") {
            queueNext(item)
            return
        }
        val vote = if (action == "vote") !item.votedByMe else null
        val pinned = if (action == "pin") !item.pinned else null
        _state.update { current ->
            current.copy(
                queue = sortQueue(
                    when (action) {
                        "remove" -> current.queue.filterNot { it.id == item.id }

                        "vote" -> current.queue.map {
                            if (it.id == item.id) {
                                it.copy(
                                    myVote = vote == true,
                                    votes = (
                                        it.votes +
                                            if (vote == true) 1 else -1
                                        )
                                        .coerceAtLeast(0),
                                )
                            } else {
                                it
                            }
                        }

                        "pin" -> current.queue.map {
                            it.copy(pinned = pinned == true && it.id == item.id)
                        }

                        else -> current.queue
                    },
                ),
            )
        }
        val wsType = when (action) {
            "vote" -> "queue-vote"
            "pin" -> "queue-pin"
            "remove" -> "queue-remove"
            else -> return
        }
        val sent = socket.send(
            wsType,
            buildJsonObject {
                put("adultAllowed", adultAllowed)
                if (action == "pin" && pinned != true) {
                    put("itemId", JsonNull)
                } else {
                    put("itemId", item.id)
                }
            },
        )
        if (!sent) {
            val response = api.queueAction(
                room.code,
                action,
                adultAllowed,
                if (action == "pin" && pinned != true) null else item.id,
            )
            _state.update {
                it.copy(
                    queue = sortQueue(preserveMyVotes(response.queue)),
                    countdown = response.room?.countdown ?: it.countdown,
                )
            }
        }
    }

    /**
     * Host: play this queue item next after a 5s cancellable
     * countdown. The backend countdown "next" advances to the
     * pinned/top item, so pin the chosen item first when it is
     * not already pinned.
     */
    suspend fun queueNext(item: PartyQueueItem) {
        val room = _state.value.room ?: return
        if (!item.pinned) queueAction("pin", item)
        val executeAt = System.currentTimeMillis() +
            _state.value.clockOffsetMs + COUNTDOWN_NEXT_MS
        _state.update {
            it.copy(
                countdown = PartyCountdown(
                    action = "next",
                    executeAt = executeAt,
                    queueItemId = item.id.toString(),
                    title = item.title,
                ),
            )
        }
        val sent = socket.send(
            "countdown",
            buildJsonObject {
                put("adultAllowed", adultAllowed)
                put("seconds", 5)
                put("action", "next")
            },
        )
        if (!sent) {
            val response = api.countdown(
                room.code,
                PartyCountdownRequest(
                    adultAllowed = adultAllowed,
                    seconds = 5,
                    action = "next",
                ),
            )
            response.countdown?.let { cd ->
                _state.update {
                    it.copy(
                        countdown = cd.copy(
                            queueItemId = item.id.toString(),
                            title = item.title,
                        ),
                    )
                }
            }
        }
    }

    suspend fun cancelCountdown() {
        val room = _state.value.room ?: return
        _state.update { it.copy(countdown = null) }
        if (!socket.send(
                "countdown",
                buildJsonObject {
                    put("adultAllowed", adultAllowed)
                    put("cancel", true)
                },
            )
        ) {
            api.cancelCountdown(room.code, adultAllowed)
        }
    }

    suspend fun toggleReady() {
        val room = _state.value.room ?: return
        val me = myUserId ?: return
        val ready = me !in _state.value.readyUserIds
        _state.update { current ->
            current.copy(
                readyUserIds = if (ready) {
                    current.readyUserIds + me
                } else {
                    current.readyUserIds - me
                },
                members = current.members.map {
                    if (it.userId == me) it.copy(ready = ready) else it
                },
            )
        }
        if (!socket.send(
                "ready",
                buildJsonObject {
                    put("adultAllowed", adultAllowed)
                    put("ready", ready)
                },
            )
        ) {
            val response = api.ready(
                room.code,
                PartyReadyRequest(adultAllowed, ready),
            )
            if (response.members.isNotEmpty()) {
                applyMembers(response.members)
            }
        }
    }

    /**
     * Approve a pending control vote by re-sending the proposed
     * state as a sync: the backend tallies identical proposals
     * and executes at majority. Reject is local dismissal only
     * (the backend has no reject vote; expiry clears it).
     */
    suspend fun castVote(approve: Boolean) {
        val room = _state.value.room ?: return
        val pending = _state.value.pendingVote ?: return
        _state.update { it.copy(pendingVote = null) }
        if (!approve) return
        val state = pending.state ?: room.state
        val sent = socket.send(
            "sync",
            buildJsonObject {
                put("adultAllowed", adultAllowed)
                put("chapter", state.chapter)
                put("page", state.page)
                put("positionSeconds", state.positionSeconds)
                put("playing", state.playing)
            },
        )
        if (!sent) {
            api.sync(
                room.code,
                PartySyncRequest(
                    adultAllowed = adultAllowed,
                    chapter = state.chapter,
                    page = state.page,
                    positionSeconds = state.positionSeconds,
                    playing = state.playing,
                ),
            )
        }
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
        if (!room.syncEnabled) return
        val now = System.currentTimeMillis()
        val prev = lastPushedState
        val material = prev == null ||
            prev.chapter != state.chapter ||
            prev.page != state.page ||
            prev.playing != state.playing ||
            kotlin.math.abs(prev.positionSeconds - state.positionSeconds) >=
            SEEK_JUMP_SECONDS
        if (!canControl(room)) {
            // Vote mode: a guest's material change becomes a
            // control proposal members vote on; steady ticks and
            // host mode guests never propose.
            if (room.controlMode == PartyLogic.CONTROL_VOTE && material &&
                now - lastSyncPushMs >= VOTE_PROPOSAL_THROTTLE_MS
            ) {
                lastSyncPushMs = now
                lastPushedState = state
                // Vote mode: a guest sync IS the proposal; the
                // backend tallies it and broadcasts the open
                // vote via a settings event. 202 = still voting.
                val sent = socket.send(
                    "sync",
                    buildJsonObject {
                        put("adultAllowed", adultAllowed)
                        put("chapter", state.chapter)
                        put("page", state.page)
                        put("positionSeconds", state.positionSeconds)
                        put("playing", state.playing)
                    },
                )
                if (!sent) {
                    scope.launch {
                        runCatching {
                            api.sync(
                                room.code,
                                PartySyncRequest(
                                    adultAllowed = adultAllowed,
                                    chapter = state.chapter,
                                    page = state.page,
                                    positionSeconds = state.positionSeconds,
                                    playing = state.playing,
                                ),
                            )
                        }
                    }
                }
            }
            return
        }
        // Manga page/chapter changes are material and instant.
        // Anime steady playback heartbeats every 1s while
        // playing (guests extrapolate + band-correct between).
        val heartbeatMs = if (state.kind == PartyLogic.KIND_ANIME && state.playing) {
            ANIME_HEARTBEAT_MS
        } else {
            SYNC_THROTTLE_MS
        }
        if (!force && !material && now - lastSyncPushMs < heartbeatMs) return
        if (!force && prev != null && !material &&
            state.kind != PartyLogic.KIND_ANIME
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
            // WS first: instant, no HTTP round trip. Optimistic
            // local state; guests receive the broadcast event.
            val wsSent = socket.send(
                "sync",
                buildJsonObject {
                    put("adultAllowed", adultAllowed)
                    put("kind", state.kind)
                    put("chapter", state.chapter)
                    put("page", state.page)
                    put("positionSeconds", state.positionSeconds)
                    put("playing", state.playing)
                },
            )
            if (wsSent) {
                if (pendingSyncState == state) pendingSyncState = null
                _state.update { current ->
                    val currentRoom = current.room ?: return@update current
                    if (currentRoom.code != code) {
                        current
                    } else {
                        current.copy(
                            room = currentRoom.copy(state = state),
                            syncFailed = false,
                        )
                    }
                }
                if (pendingSyncState == null) return
                continue
            }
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
                // 202 vote tally (guest proposal in vote mode)
                // carries no room: nothing applied yet.
                val responseRoom = response.room
                if (responseRoom == null) {
                    _state.update { it.copy(syncFailed = false) }
                } else if (responseRoom.stateSeq >= lastStateSeq) {
                    // Stale sync response (a newer poll already
                    // landed) must not regress room state; still
                    // advance the seq watermark when it is newer.
                    lastStateSeq = responseRoom.stateSeq
                    _state.update { current ->
                        if (current.room?.code == code) {
                            current.copy(
                                room = mergeRoom(
                                    responseRoom,
                                    current.members,
                                ),
                                countdown = responseRoom.countdown,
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
                room = mergeRoom(response.room, response.members),
                members = response.members,
                messages = response.messages
                    .map { normalizeMessage(it) }
                    .distinctBy { m -> m.seq }.sortedBy { m -> m.seq },
                connection = PartyConnection.CONNECTED,
                serverNow = response.serverNow,
                serverNowReceivedAtMs = System.currentTimeMillis(),
                busy = false,
                errorCode = null,
                terminal = null,
                syncFailed = false,
                queue = sortQueue(response.queue),
                countdown = response.room.countdown,
                pinnedMessage = response.pinnedMessage
                    ?.let { normalizeMessage(it) },
                readyUserIds = response.members
                    .filter { it.ready }.map { it.userId }.toSet(),
                pendingVote = pendingVoteFrom(
                    response.controlVotes,
                    response.members,
                    response.serverNow,
                ),
                unreadCount = if (chatOpen) 0 else response.unreadCount,
            )
        }
        lastWsSeq = lastEventSeq
        startTransport(response.room.code)
    }

    private fun exitRoom(
        notice: PartyNotice?,
        terminal: PartyTerminal? = null,
        clearSaved: Boolean = true,
    ) {
        pollJob?.cancel()
        pollJob = null
        transportJob?.cancel()
        transportJob = null
        wsRetryJob?.cancel()
        wsRetryJob = null
        socket.stop()
        syncJob?.cancel()
        syncJob = null
        pendingSyncState = null
        typingExpiry.clear()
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
                transport = PartyTransport.NONE,
                unreadCount = 0,
                typingNames = emptyList(),
                queue = emptyList(),
                countdown = null,
                pinnedMessage = null,
                readyUserIds = emptySet(),
                floatingReactions = emptyList(),
                chatBubbles = emptyList(),
                pendingVote = null,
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

    /**
     * WS-first transport: socket connects on room entry; HTTP
     * polling starts only after 3 consecutive socket failures,
     * and WS is retried after 1 minute while polling continues.
     * A live socket cancels polling (events are instant, presence
     * included). Foreground-only, like polling was.
     */
    private fun startTransport(code: String) {
        if (!foreground) return
        transportJob?.cancel()
        socket.start(code, adultAllowed) { maxOf(lastEventSeq, lastWsSeq) }
        transportJob = scope.launch {
            launch {
                socket.connected.collect { connected ->
                    if (_state.value.room?.code != code) return@collect
                    if (connected) {
                        pollJob?.cancel()
                        pollJob = null
                        wsRetryJob?.cancel()
                        // Backend WS has no replay: one state poll
                        // per (re)connect recovers anything missed
                        // while the socket was down.
                        catchUpPoll(code)
                        _state.update {
                            it.copy(
                                connection = PartyConnection.CONNECTED,
                                transport = PartyTransport.WEBSOCKET,
                            )
                        }
                    } else if (_state.value.transport == PartyTransport.WEBSOCKET) {
                        _state.update {
                            it.copy(connection = PartyConnection.RECONNECTING)
                        }
                    }
                }
            }
            launch {
                socket.rttMs.collect { rtt ->
                    _state.update {
                        it.copy(rttMs = rtt, clockOffsetMs = socket.clockOffsetMs.value)
                    }
                }
            }
            socket.consecutiveFailures.collect { failures ->
                if (_state.value.room?.code != code) return@collect
                if (failures >= WS_FAILURES_BEFORE_POLLING && !socket.isConnected) {
                    socket.stop()
                    _state.update {
                        it.copy(
                            connection = PartyConnection.RECONNECTING,
                            transport = PartyTransport.POLLING,
                        )
                    }
                    startPolling(code)
                    wsRetryJob?.cancel()
                    wsRetryJob = scope.launch {
                        delay(WS_RETRY_AFTER_POLLING_MS)
                        if (foreground && _state.value.room?.code == code &&
                            !socket.isConnected
                        ) {
                            socket.start(code, adultAllowed) {
                                maxOf(lastEventSeq, lastWsSeq)
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Server room view + client-derived fields: chatMutedUserIds
     * comes from members' mutedUntil (no such wire field).
     */
    private fun mergeRoom(
        server: PartyRoom,
        members: List<PartyMember>,
    ): PartyRoom {
        val now = System.currentTimeMillis() + _state.value.clockOffsetMs
        return server.copy(
            chatMutedUserIds = members
                .filter { it.mutedUntil > now }
                .map { it.userId },
        )
    }

    private fun applyMembers(members: List<PartyMember>) {
        _state.update { current ->
            current.copy(
                members = members,
                room = current.room?.let { mergeRoom(it, members) },
                readyUserIds = members.filter { it.ready }
                    .map { it.userId }.toSet(),
            )
        }
    }

    /**
     * Generic WS broadcast views carry mine=false and
     * mentioned=false for everyone; re-derive both locally and
     * preserve own message reactions across generic updates.
     */
    private fun normalizeMessage(
        message: PartyMessage,
        existing: PartyMessage? = null,
    ): PartyMessage {
        val me = myUserId
        val myCodes = existing?.myReactions.orEmpty().toSet()
        return message.copy(
            mine = me != null && message.userId == me,
            mentioned = me != null && me in message.mentions,
            reactions = message.reactions.map { entry ->
                if (entry.reaction in myCodes) entry.copy(mine = true) else entry
            },
        )
    }

    /** Generic queue broadcasts carry myVote=null; keep own. */
    private fun preserveMyVotes(
        queue: List<PartyQueueItem>,
    ): List<PartyQueueItem> {
        val own = _state.value.queue.associate { it.id to it.myVote }
        return queue.map { item ->
            if (item.myVote == null && own.containsKey(item.id)) {
                item.copy(myVote = own[item.id])
            } else {
                item
            }
        }
    }

    private fun pendingVoteFrom(
        controlVotes: List<tachiyomi.domain.party.PartyControlVote>,
        members: List<PartyMember>,
        serverNow: Long,
    ): PartyPendingVote? {
        val open = controlVotes.firstOrNull {
            it.expiresAt > serverNow && myUserId !in it.voters
        } ?: return null
        val proposerId = open.voters.firstOrNull().orEmpty()
        val proposer = members.firstOrNull { it.userId == proposerId }
        return PartyPendingVote(
            actorId = proposerId,
            displayName = proposer?.displayName
                ?.ifBlank { proposer.username.orEmpty() }.orEmpty(),
            kind = "control",
            chapter = open.state.chapter,
            state = open.state,
            actionKey = open.actionKey,
            votes = open.votes,
            needed = open.needed,
            expiresAt = open.expiresAt,
        )
    }

    /** One state poll to recover events missed while WS was
     * down (backend socket has no replay). */
    private fun catchUpPoll(code: String) {
        scope.launch {
            try {
                val response = api.state(
                    code = code,
                    adultAllowed = adultAllowed,
                    sinceEvent = lastEventSeq,
                    sinceMessage = lastMessageSeq,
                )
                if (_state.value.room?.code == code) applyPoll(response)
            } catch (e: CancellationException) {
                throw e
            } catch (e: VersePartyException) {
                if (e.isTerminal) handleTerminal(e, code)
            } catch (_: Exception) {
                // WS is live; next reconnect/poll recovers.
            }
        }
    }

    /**
     * WS event application, exact backend envelope contract.
     * Seq namespaces differ per type and must never share one
     * watermark: event types (settings/queue/countdown/ready/
     * reaction/chat actions/presence joined-left-kicked-ended) carry
     * party_events seq; "sync" carries stateSeq; "chat" carries
     * the message seq; typing/presence online-offline/hello/
     * ack/error carry 0.
     */
    private fun applySocketEvent(event: PartySocketEvent) {
        val room = _state.value.room ?: return
        val eventSeqTypes = setOf(
            "settings", "queue", "countdown", "ready", "reaction",
            "chat-edit", "chat-delete", "chat-react", "chat-pin",
            "chat-mute",
        )
        if (event.type in eventSeqTypes && event.seq > 0L) {
            if (event.seq <= lastWsSeq) return
            lastWsSeq = event.seq
            lastEventSeq = maxOf(lastEventSeq, event.seq)
        }
        val payload = event.payload
        if (event.serverTs > 0L) {
            _state.update {
                it.copy(
                    serverNow = event.serverTs,
                    serverNowReceivedAtMs = System.currentTimeMillis(),
                    clockOffsetMs = socket.clockOffsetMs.value,
                    rttMs = socket.rttMs.value,
                )
            }
        }
        when (event.type) {
            "hello", "pong" -> Unit

            "error" -> {
                payload.str("error")?.let { code ->
                    _state.update { it.copy(errorCode = code) }
                }
            }

            "ack" -> applyAck(payload, room.code)

            "sync" -> {
                // Payload {room, state, stateSeq, controlVote?}:
                // room carries kind/work/title switches (queue
                // next) as well as the state itself.
                val serverRoom = decodePayload<PartyRoom>(payload["room"])
                val syncState = serverRoom?.state
                    ?: decodePayload<PartySyncState>(payload["state"])
                    ?: syncStateFromPayload(payload, room.state)
                    ?: return
                val stateSeq = payload.long("stateSeq") ?: event.seq
                if (stateSeq in 1 until lastStateSeq) return
                if (event.actorId == myUserId && serverRoom == null) return
                lastStateSeq = maxOf(lastStateSeq, stateSeq)
                val previousChapter = room.state.chapter
                _state.update { current ->
                    val currentRoom = current.room ?: return@update current
                    current.copy(
                        room = if (serverRoom != null &&
                            serverRoom.code == currentRoom.code
                        ) {
                            mergeRoom(serverRoom, current.members)
                        } else {
                            currentRoom.copy(
                                state = syncState,
                                stateSeq = maxOf(currentRoom.stateSeq, stateSeq),
                            )
                        },
                        countdown = serverRoom?.countdown
                            ?: current.countdown,
                        pendingVote = null,
                        connection = PartyConnection.CONNECTED,
                    )
                }
                if (syncState.chapter != previousChapter) {
                    _state.value.room?.let { maybeNotifyChapterChanged(it) }
                }
            }

            "chat" -> {
                val raw = decodePayload<PartyMessage>(payload["message"])
                    ?: return
                val existing = _state.value.messages
                    .firstOrNull { it.seq == raw.seq }
                val message = normalizeMessage(raw, existing)
                if (existing != null) {
                    updateMessage(message.seq) { message }
                } else {
                    mergeMessages(listOf(message), reset = false, serverLastSeq = 0L)
                    onIncomingChat(message)
                }
            }

            "chat-edit" -> {
                val seq = payload.long("messageSeq") ?: return
                val raw = decodePayload<PartyMessage>(payload["message"])
                if (raw == null) {
                    // Newly held: vanishes for everyone but its
                    // author (whose ack carries the held copy).
                    if (event.actorId != myUserId) {
                        _state.update { current ->
                            current.copy(
                                messages = current.messages
                                    .filterNot { it.seq == seq },
                                pinnedMessage = current.pinnedMessage
                                    ?.takeIf { it.seq != seq },
                            )
                        }
                    }
                } else {
                    val existing = _state.value.messages
                        .firstOrNull { it.seq == seq }
                    val message = normalizeMessage(raw, existing)
                    if (existing != null) {
                        updateMessage(seq) { message }
                    } else {
                        mergeMessages(
                            listOf(message),
                            reset = false,
                            serverLastSeq = 0L,
                        )
                    }
                }
            }

            "chat-delete" -> {
                val seq = payload.long("messageSeq") ?: return
                val raw = decodePayload<PartyMessage>(payload["message"])
                updateMessage(seq) { existing ->
                    raw?.let { normalizeMessage(it, existing) }
                        ?: existing.copy(
                            deleted = true,
                            body = "",
                            reactions = emptyList(),
                            pinned = false,
                        )
                }
                _state.update { current ->
                    current.copy(
                        room = if (current.room?.pinnedMessageSeq == seq) {
                            current.room.copy(pinnedMessageSeq = null)
                        } else {
                            current.room
                        },
                        pinnedMessage = current.pinnedMessage
                            ?.takeIf { it.seq != seq },
                    )
                }
            }

            "chat-react" -> {
                val seq = payload.long("messageSeq") ?: return
                val generic = decodePayload<List<PartyMessageReaction>>(
                    payload["reactions"],
                ) ?: return
                val reaction = payload.str("reaction")
                val added = payload.bool("added") == true
                updateMessage(seq) { existing ->
                    val myCodes = existing.myReactions.toMutableSet()
                    if (event.actorId == myUserId && reaction != null) {
                        if (added) myCodes.add(reaction) else myCodes.remove(reaction)
                    }
                    existing.copy(
                        reactions = generic.map { entry ->
                            entry.copy(mine = entry.reaction in myCodes)
                        },
                    )
                }
            }

            "chat-pin" -> {
                val pinnedSeq = payload.long("pinnedMessageSeq")
                val pinnedMessage = decodePayload<PartyMessage>(
                    payload["pinnedMessage"],
                )?.let { normalizeMessage(it) }
                _state.update { current ->
                    current.copy(
                        room = current.room?.copy(
                            pinnedMessageSeq = pinnedSeq,
                        ),
                        messages = current.messages.map {
                            it.copy(pinned = it.seq == pinnedSeq)
                        },
                        pinnedMessage = pinnedMessage,
                    )
                }
            }

            "chat-mute" -> {
                val userId = payload.str("userId") ?: return
                val mutedUntil = payload.long("mutedUntil") ?: 0L
                applyMembers(
                    _state.value.members.map {
                        if (it.userId == userId) {
                            it.copy(mutedUntil = mutedUntil)
                        } else {
                            it
                        }
                    },
                )
            }

            "reaction" -> {
                val code = payload.str("reaction") ?: return
                if (event.actorId != myUserId) {
                    addFloatingReaction(
                        code,
                        payload.str("displayName").orEmpty(),
                    )
                    _notices.tryEmit(
                        PartyNoticeEvent(
                            PartyNotice.REACTION,
                            payload.str("displayName").orEmpty(),
                            code,
                        ),
                    )
                }
            }

            "typing" -> {
                val actor = event.actorId ?: payload.str("userId") ?: return
                if (actor == myUserId) return
                val name = payload.str("displayName").orEmpty()
                typingExpiry[actor] = name to
                    (System.currentTimeMillis() + TYPING_TTL_MS)
                scope.launch {
                    delay(TYPING_TTL_MS)
                    val expiry = typingExpiry[actor]?.second ?: return@launch
                    if (expiry <= System.currentTimeMillis()) {
                        typingExpiry.remove(actor)
                        publishTyping()
                    }
                }
                publishTyping()
            }

            "presence" -> {
                val actor = event.actorId ?: payload.str("userId")
                val online = payload.bool("online")
                if (actor != null && online != null) {
                    _state.update { current ->
                        current.copy(
                            members = current.members.map { member ->
                                if (member.userId == actor) {
                                    member.copy(online = online)
                                } else {
                                    member
                                }
                            },
                        )
                    }
                }
                when (payload.str("action")) {
                    "joined" -> if (event.actorId != myUserId) {
                        _notices.tryEmit(
                            PartyNoticeEvent(
                                PartyNotice.JOINED,
                                payload.str("displayName").orEmpty(),
                            ),
                        )
                        catchUpPoll(room.code)
                    }

                    "left" -> if (event.actorId != myUserId) {
                        _notices.tryEmit(
                            PartyNoticeEvent(
                                PartyNotice.LEFT,
                                payload.str("displayName").orEmpty(),
                            ),
                        )
                        _state.update { current ->
                            current.copy(
                                members = current.members
                                    .filterNot { it.userId == actor },
                            )
                        }
                    }

                    "kicked" -> if (payload.str("userId") == myUserId) {
                        markKicked(room.code)
                        exitRoom(PartyNotice.KICKED, PartyTerminal.KICKED)
                    } else {
                        _state.update { current ->
                            current.copy(
                                members = current.members.filterNot {
                                    it.userId == payload.str("userId")
                                },
                            )
                        }
                    }

                    "ended" -> exitRoom(
                        notice = if (payload.str("reason") == "host_left") {
                            PartyNotice.HOST_LEFT
                        } else {
                            PartyNotice.ENDED
                        },
                        terminal = PartyTerminal.ROOM_ENDED,
                    )
                }
            }

            "queue" -> {
                val queue = decodePayload<List<PartyQueueItem>>(
                    payload["queue"],
                )
                if (queue != null) {
                    // Own vote/pin actions echo here too: the
                    // generic view has myVote=null, preserved
                    // locally; a voted echo from me confirms it.
                    val merged = preserveMyVotes(queue).map { item ->
                        if (event.actorId == myUserId &&
                            payload.str("action") == "voted" &&
                            payload.long("itemId") == item.id
                        ) {
                            item.copy(myVote = payload.bool("voted"))
                        } else {
                            item
                        }
                    }
                    _state.update { it.copy(queue = sortQueue(merged)) }
                }
            }

            "settings" -> {
                val updated = decodePayload<PartyRoom>(payload["room"])
                val controlVote = payload["controlVote"] as? JsonObject
                _state.update { current ->
                    val currentRoom = current.room ?: return@update current
                    current.copy(
                        room = updated
                            ?.takeIf { it.code == currentRoom.code }
                            ?.let { mergeRoom(it, current.members) }
                            ?: currentRoom.copy(
                                syncEnabled = payload.bool("syncEnabled")
                                    ?: currentRoom.syncEnabled,
                                controlMode = payload.str("controlMode")
                                    ?: currentRoom.controlMode,
                                autoChapterFollow =
                                payload.bool("autoChapterFollow")
                                    ?: currentRoom.autoChapterFollow,
                                chatSlowSeconds = payload.int("slowModeSeconds")
                                    ?: currentRoom.chatSlowSeconds,
                            ),
                        countdown = updated?.countdown ?: current.countdown,
                    )
                }
                if (controlVote != null) {
                    val proposerId = controlVote.str("proposedBy").orEmpty()
                    if (proposerId != myUserId) {
                        val proposer = _state.value.members
                            .firstOrNull { it.userId == proposerId }
                        val voteState = decodePayload<PartySyncState>(
                            controlVote["state"],
                        )
                        _state.update {
                            it.copy(
                                pendingVote = PartyPendingVote(
                                    actorId = proposerId,
                                    displayName = proposer?.displayName
                                        ?.ifBlank {
                                            proposer.username.orEmpty()
                                        }.orEmpty(),
                                    kind = "control",
                                    chapter = voteState?.chapter,
                                    state = voteState,
                                    actionKey = controlVote.str("actionKey")
                                        .orEmpty(),
                                    votes = controlVote.int("votes") ?: 0,
                                    needed = controlVote.int("needed") ?: 1,
                                    expiresAt = controlVote.long("expiresAt")
                                        ?: 0L,
                                ),
                            )
                        }
                    }
                }
            }

            "countdown" -> {
                // Payload {countdown:{executeAt,action}|null,
                // action, executeAt, executed?}: null clears.
                val countdown = decodePayload<PartyCountdown>(
                    payload["countdown"],
                )?.takeIf { it.executeAt > 0L }
                _state.update { current ->
                    val local = current.countdown
                    current.copy(
                        countdown = countdown?.let { cd ->
                            // Keep local title/item annotation when
                            // the server echo matches our arm.
                            if (local != null &&
                                local.action == cd.action &&
                                kotlin.math.abs(
                                    local.executeAt - cd.executeAt,
                                ) < 2_000L
                            ) {
                                cd.copy(
                                    queueItemId = local.queueItemId,
                                    title = local.title,
                                )
                            } else {
                                cd
                            }
                        },
                    )
                }
            }

            "ready" -> {
                val actor = event.actorId ?: payload.str("userId")
                val ready = payload.bool("ready")
                if (actor != null && ready != null) {
                    _state.update { current ->
                        current.copy(
                            readyUserIds = if (ready) {
                                current.readyUserIds + actor
                            } else {
                                current.readyUserIds - actor
                            },
                            members = current.members.map {
                                if (it.userId == actor) {
                                    it.copy(ready = ready)
                                } else {
                                    it
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    /**
     * WS action ack {action, status, body}: the HTTP handler's
     * response. Success bodies merge (held own chat arrives
     * only here); failures surface the error code and resync
     * optimistic state with a catch-up poll.
     */
    private fun applyAck(payload: JsonObject, code: String) {
        val status = payload.int("status") ?: return
        val body = payload["body"] as? JsonObject
        if (status >= 400) {
            val error = body?.str("error") ?: "party_ws_action_failed"
            _state.update { it.copy(errorCode = error) }
            catchUpPoll(code)
            return
        }
        if (body == null) return
        decodePayload<PartyMessage>(body["message"])?.let { raw ->
            val existing = _state.value.messages
                .firstOrNull { it.seq == raw.seq }
            val message = normalizeMessage(raw, existing)
            if (existing != null) {
                updateMessage(message.seq) { message }
            } else {
                mergeMessages(listOf(message), reset = false, serverLastSeq = 0L)
            }
        }
        decodePayload<PartyRoom>(body["room"])?.let { serverRoom ->
            if (serverRoom.code == code &&
                serverRoom.stateSeq >= lastStateSeq
            ) {
                lastStateSeq = maxOf(lastStateSeq, serverRoom.stateSeq)
                _state.update { current ->
                    if (current.room?.code == code) {
                        current.copy(
                            room = mergeRoom(serverRoom, current.members),
                            countdown = serverRoom.countdown,
                        )
                    } else {
                        current
                    }
                }
            }
        }
        decodePayload<List<PartyQueueItem>>(body["queue"])?.let { queue ->
            _state.update {
                it.copy(queue = sortQueue(preserveMyVotes(queue)))
            }
        }
        decodePayload<List<PartyMember>>(body["members"])?.let { members ->
            if (members.isNotEmpty()) applyMembers(members)
        }
        if (body.containsKey("countdown")) {
            val countdown = decodePayload<PartyCountdown>(body["countdown"])
                ?.takeIf { it.executeAt > 0L }
            _state.update { current ->
                current.copy(
                    countdown = countdown?.let { cd ->
                        val local = current.countdown
                        if (local != null && local.action == cd.action) {
                            cd.copy(
                                queueItemId = local.queueItemId,
                                title = local.title,
                            )
                        } else {
                            cd
                        }
                    },
                )
            }
        }
        decodePayload<PartyMessage>(body["pinnedMessage"])?.let { raw ->
            _state.update {
                it.copy(pinnedMessage = normalizeMessage(raw))
            }
        }
    }

    private fun publishTyping() {
        val now = System.currentTimeMillis()
        _state.update {
            it.copy(
                typingNames = typingExpiry.values
                    .filter { (_, expiry) -> expiry > now }
                    .map { (name, _) -> name }
                    .filter { name -> name.isNotBlank() },
            )
        }
    }

    private fun addFloatingReaction(reaction: String, displayName: String) {
        val item = PartyFloatingReaction(
            id = System.nanoTime(),
            reaction = reaction,
            displayName = displayName,
            atMs = System.currentTimeMillis(),
        )
        _state.update {
            it.copy(floatingReactions = (it.floatingReactions + item).takeLast(12))
        }
        scope.launch {
            delay(FLOATING_REACTION_MS)
            _state.update { current ->
                current.copy(
                    floatingReactions =
                    current.floatingReactions.filterNot { it.id == item.id },
                )
            }
        }
    }

    private fun onIncomingChat(message: PartyMessage) {
        if (message.mine || message.userId == myUserId) return
        if (message.userId in _state.value.blockedUserIds) return
        if (!chatOpen) {
            _state.update { it.copy(unreadCount = it.unreadCount + 1) }
        }
        if (_state.value.chatBubblesEnabled && !message.held) {
            val bubble = PartyChatBubble(
                seq = message.seq,
                displayName = message.displayName,
                body = message.body,
                atMs = System.currentTimeMillis(),
            )
            _state.update {
                it.copy(chatBubbles = (it.chatBubbles + bubble).takeLast(3))
            }
            scope.launch {
                delay(CHAT_BUBBLE_MS)
                _state.update { current ->
                    current.copy(
                        chatBubbles =
                        current.chatBubbles.filterNot { it.seq == bubble.seq },
                    )
                }
            }
        }
    }

    private fun updateMessage(seq: Long, transform: (PartyMessage) -> PartyMessage) {
        _state.update { current ->
            current.copy(
                messages = current.messages.map {
                    if (it.seq == seq) transform(it) else it
                },
            )
        }
    }

    private fun sortQueue(queue: List<PartyQueueItem>): List<PartyQueueItem> =
        queue.sortedWith(
            compareByDescending<PartyQueueItem> { it.pinned }
                .thenByDescending { it.votes }
                .thenBy { it.createdAt },
        )

    private inline fun <reified T> decodePayload(
        element: kotlinx.serialization.json.JsonElement?,
    ): T? {
        if (element == null) return null
        return try {
            json.decodeFromJsonElement<T>(element)
        } catch (_: Exception) {
            null
        }
    }

    private fun syncStateFromPayload(
        payload: JsonObject,
        fallback: PartySyncState,
    ): PartySyncState? {
        val chapter = payload.double("chapter") ?: return null
        return PartySyncState(
            kind = payload.str("kind") ?: fallback.kind,
            chapter = chapter,
            page = payload.int("page") ?: 0,
            positionSeconds = payload.double("positionSeconds") ?: 0.0,
            playing = payload.bool("playing") ?: false,
            updatedAt = payload.long("updatedAt") ?: fallback.updatedAt,
            executeAt = payload.long("executeAt") ?: 0L,
        )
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
                lastWsSeq = maxOf(lastWsSeq, event.seq)
                handleEvent(event)
            }
        }
        if (response.lastEventSeq > lastEventSeq && response.events.isEmpty()) {
            // Server cursor ahead with no events for us (e.g. own
            // actions): safe to advance, nothing was skipped.
            lastEventSeq = response.lastEventSeq
            lastWsSeq = maxOf(lastWsSeq, response.lastEventSeq)
        }
        if (_state.value.room == null) return
        if (!staleState) {
            lastStateSeq = maxOf(lastStateSeq, response.room.stateSeq)
            val previousChapter = current.state.chapter
            _state.update {
                it.copy(
                    room = mergeRoom(response.room, response.members),
                    members = response.members,
                    connection = PartyConnection.CONNECTED,
                    serverNow = response.serverNow,
                    serverNowReceivedAtMs = System.currentTimeMillis(),
                    // Queue/countdown/ready are authoritative in
                    // every state response: empty/null clears.
                    queue = sortQueue(response.queue),
                    countdown = response.room.countdown?.let { cd ->
                        val local = it.countdown
                        if (local != null && local.action == cd.action &&
                            kotlin.math.abs(local.executeAt - cd.executeAt) < 2_000L
                        ) {
                            cd.copy(
                                queueItemId = local.queueItemId,
                                title = local.title,
                            )
                        } else {
                            cd
                        }
                    },
                    pinnedMessage = response.pinnedMessage
                        ?.let { msg -> normalizeMessage(msg) },
                    readyUserIds = response.members
                        .filter { m -> m.ready }.map { m -> m.userId }
                        .toSet(),
                    pendingVote = pendingVoteFrom(
                        response.controlVotes,
                        response.members,
                        response.serverNow,
                    ),
                    unreadCount = if (chatOpen) 0 else response.unreadCount,
                )
            }
            if (response.room.state.chapter != previousChapter) {
                maybeNotifyChapterChanged(response.room)
            }
        } else {
            _state.update { it.copy(connection = PartyConnection.CONNECTED) }
        }
        val knownSeqs = _state.value.messages.mapTo(HashSet()) { it.seq }
        val normalized = response.messages.map { msg ->
            normalizeMessage(
                msg,
                _state.value.messages.firstOrNull { it.seq == msg.seq },
            )
        }
        // Edits/deletes/reactions to already-known messages do
        // not ride the message cursor; the poll's window only
        // carries newer seqs. WS events cover those live.
        mergeMessages(normalized, response.messagesReset, response.lastMessageSeq)
        if (!response.messagesReset) {
            normalized
                .filter { it.seq !in knownSeqs }
                .forEach { onIncomingChat(it) }
        }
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

            // Stored upgrade events (polling fallback; WS carries
            // the rich versions). Payloads are minimal by design.
            "ready" -> {
                val actor = event.actorId
                val ready = event.payload.ready
                if (actor != null && ready != null) {
                    _state.update { current ->
                        current.copy(
                            readyUserIds = if (ready) {
                                current.readyUserIds + actor
                            } else {
                                current.readyUserIds - actor
                            },
                            members = current.members.map {
                                if (it.userId == actor) {
                                    it.copy(ready = ready)
                                } else {
                                    it
                                }
                            },
                        )
                    }
                }
            }

            "settings" -> _state.update { current ->
                val currentRoom = current.room ?: return@update current
                current.copy(
                    room = currentRoom.copy(
                        syncEnabled = event.payload.syncEnabled
                            ?: currentRoom.syncEnabled,
                        controlMode = event.payload.controlMode
                            ?: currentRoom.controlMode,
                    ),
                )
            }

            "chat-delete" -> event.payload.messageSeq?.let { seq ->
                updateMessage(seq) {
                    it.copy(
                        deleted = true,
                        body = "",
                        reactions = emptyList(),
                        pinned = false,
                    )
                }
            }

            "chat-pin" -> _state.update { current ->
                current.copy(
                    room = current.room?.copy(
                        pinnedMessageSeq = event.payload.pinnedMessageSeq,
                    ),
                    messages = current.messages.map {
                        it.copy(
                            pinned = it.seq ==
                                event.payload.pinnedMessageSeq,
                        )
                    },
                    pinnedMessage = current.messages.firstOrNull {
                        it.seq == event.payload.pinnedMessageSeq
                    } ?: current.pinnedMessage?.takeIf {
                        it.seq == event.payload.pinnedMessageSeq
                    },
                )
            }

            "chat-mute" -> {
                val userId = event.payload.userId
                if (userId != null) {
                    applyMembers(
                        _state.value.members.map {
                            if (it.userId == userId) {
                                it.copy(
                                    mutedUntil = event.payload.mutedUntil
                                        ?: 0L,
                                )
                            } else {
                                it
                            }
                        },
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
        private const val KEY_CHAT_BUBBLES = "chat_bubbles"
        private const val WS_FAILURES_BEFORE_POLLING = 3
        private const val WS_RETRY_AFTER_POLLING_MS = 60_000L
        private const val ANIME_HEARTBEAT_MS = 1_000L
        private const val VOTE_PROPOSAL_THROTTLE_MS = 5_000L
        private const val REACTION_RATE_MS = 1_000L
        private const val TYPING_THROTTLE_MS = 2_000L
        private const val TYPING_TTL_MS = 4_000L
        private const val FLOATING_REACTION_MS = 2_200L
        private const val CHAT_BUBBLE_MS = 4_000L
        private const val POLL_INTERVAL_MS = 2_000L
        private const val METADATA_AWAIT_MS = 15_000L
        private const val MAX_BACKOFF_MS = 15_000L
        private const val MAX_RETRY_AFTER_MS = 60_000L
        private const val SYNC_THROTTLE_MS = 5_000L
        private const val SEEK_JUMP_SECONDS = 3.0
        private const val MAX_SYNC_RETRIES = 3
        private const val SYNC_RETRY_BASE_MS = 1_000L
        private const val MAX_KEPT_MESSAGES = 200
        private const val COUNTDOWN_NEXT_MS = 5_000L

        /** Reaction codes shared with the backend allow-list. */
        val REACTIONS = PartyLogic.REACTION_CODES
    }
}

private fun JsonObject.str(key: String): String? =
    this[key]?.jsonPrimitive?.contentOrNull

private fun JsonObject.bool(key: String): Boolean? =
    this[key]?.jsonPrimitive?.booleanOrNull

private fun JsonObject.int(key: String): Int? =
    this[key]?.jsonPrimitive?.intOrNull

private fun JsonObject.long(key: String): Long? =
    this[key]?.jsonPrimitive?.longOrNull

private fun JsonObject.double(key: String): Double? =
    this[key]?.jsonPrimitive?.doubleOrNull
