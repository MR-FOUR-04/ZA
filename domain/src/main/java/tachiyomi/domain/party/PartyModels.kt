package tachiyomi.domain.party

import kotlinx.serialization.Serializable
import tachiyomi.domain.work.AdultPolicy
import kotlin.math.abs

/**
 * Read/Watch Party wire models + pure sync logic (batch 4).
 *
 * Privacy contract mirrors panel comments: a work is addressed by
 * its canonical Verse work key plus title; source names and source
 * URLs never leave the device. Every member reads/watches from
 * their own sources — the room only carries position, chat and
 * reactions.
 */
object PartyLogic {
    const val CODE_LENGTH = 6
    const val MAX_MEMBERS = 12

    /** Unambiguous alphabet: no 0/O, 1/I/L confusables. */
    const val CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"

    /** Anime drift beyond this (seconds) triggers a corrective seek. */
    const val ANIME_DRIFT_TOLERANCE_SECONDS = 2.5

    /** Normalizes user-typed/pasted codes; null when invalid. */
    fun normalizeCode(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        // Anything link-shaped must pass the strict invite-link
        // check; never mine a code out of a lookalike URL.
        if (trimmed.contains("://") || trimmed.contains("/")) {
            return parseInviteLink(trimmed)
        }
        val candidate = trimmed.uppercase()
            .replace(" ", "").replace("-", "")
        if (candidate.length != CODE_LENGTH) return null
        return candidate.takeIf { code -> code.all { it in CODE_ALPHABET } }
    }

    fun inviteUrl(code: String): String = "https://asgardverse.com/party/$code"

    /**
     * Strict invite link: exactly
     * `https://asgardverse.com/party/<CODE>` (one optional trailing
     * slash). Apex host only — `www.` and every other subdomain,
     * lookalike hosts, userinfo, ports, queries and fragments are
     * rejected, so a pasted link can never smuggle a code from a
     * host we do not control.
     */
    fun parseInviteLink(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val match = INVITE_LINK_REGEX.matchEntire(raw.trim()) ?: return null
        val code = match.groupValues[1].uppercase()
        return code.takeIf { c -> c.all { it in CODE_ALPHABET } }
    }

    private val INVITE_LINK_REGEX =
        Regex("""https://asgardverse\.com/party/([A-Za-z0-9]{6})/?""")

    /**
     * Owner adult policy (2026-12-25), delegated to
     * [AdultPolicy]: mature/ecchi/violence/+18 works are
     * allowed in a party; only literal hentai is declared
     * adult. AniList isAdult alone never declares a room
     * adult — it only counts with an NSFW source, as do
     * exact adult/smut/erotica/r18 entry tags. Metadata
     * explicit tags need a confident identity match
     * (matchConfidence >= 3); unknown verdicts allow.
     */
    fun hasExplicitHentaiTag(genres: List<String>): Boolean =
        AdultPolicy.hasExplicitTag(genres)

    fun explicitHentaiIsAdult(
        genres: List<String>,
        metadataGenres: List<String> = emptyList(),
        metadataAdult: Boolean? = null,
        metadataConfidence: Int = 0,
        sourceIsNsfw: Boolean = false,
    ): Boolean = AdultPolicy.isExplicitHentai(
        entryGenres = genres,
        metadataGenres = metadataGenres,
        metadataIsAdult = metadataAdult == true,
        metadataConfidence = metadataConfidence,
        sourceIsNsfw = sourceIsNsfw,
    )

    /** Result of merging chat messages: kept list + poll cursor. */
    data class ChatMerge(
        val messages: List<PartyMessage>,
        val cursor: Long,
    )

    /**
     * Merges [incoming] into [existing], deduped by seq. The poll
     * cursor only advances over contiguous seqs: an own message
     * whose seq jumps past unseen messages must not move the
     * cursor, or the gap would never be fetched. On [reset] the
     * server sent the newest window because the gap was too
     * large: the list is replaced and the cursor jumps to
     * [serverLastSeq] (the authoritative newest seq).
     */
    fun mergeChat(
        existing: List<PartyMessage>,
        incoming: List<PartyMessage>,
        cursor: Long,
        reset: Boolean = false,
        serverLastSeq: Long = 0L,
        maxKept: Int = 200,
    ): ChatMerge {
        if (reset) {
            val replaced = incoming.distinctBy { it.seq }
                .sortedBy { it.seq }
                .takeLast(maxKept)
            val newest = maxOf(serverLastSeq, replaced.maxOfOrNull { it.seq } ?: 0L)
            return ChatMerge(replaced, maxOf(cursor, newest))
        }
        if (incoming.isEmpty()) return ChatMerge(existing, cursor)
        val known = existing.mapTo(HashSet()) { it.seq }
        val merged = (existing + incoming.filter { it.seq !in known })
            .distinctBy { it.seq }
            .sortedBy { it.seq }
        val seqs = merged.mapTo(HashSet()) { it.seq }
        var next = cursor
        while (next + 1 in seqs) next++
        return ChatMerge(merged.takeLast(maxKept), next)
    }

    /**
     * True when the guest's own progress is behind the host state,
     * so joining/following would spoil. Unknown guest progress
     * (null chapter) is treated as behind: warn, never assume.
     */
    fun isBehindHost(
        kind: String,
        host: PartySyncState,
        myChapter: Double?,
        myPage: Int = 0,
        myPositionSeconds: Double = 0.0,
    ): Boolean {
        if (myChapter == null) return host.chapter > 0 || host.page > 0
        if (myChapter < host.chapter) return true
        if (myChapter > host.chapter) return false
        return when (kind) {
            KIND_ANIME -> myPositionSeconds < host.positionSeconds - 30.0
            else -> myPage < host.page
        }
    }

    /** Guest follow decision for one host state tick. */
    sealed interface FollowAction {
        data object None : FollowAction
        data class MoveToPage(val page: Int) : FollowAction
        data class ChapterChanged(val chapter: Double) : FollowAction
        data class SeekTo(val positionSeconds: Double, val playing: Boolean) : FollowAction
        data class SetPlaying(val playing: Boolean) : FollowAction
    }

    /**
     * Manga follow: same chapter -> move page; different chapter ->
     * surface the change (the reader loads chapters explicitly, a
     * silent auto-load could skip content the guest has not read).
     */
    fun mangaFollowAction(
        host: PartySyncState,
        myChapter: Double,
        myPage: Int,
    ): FollowAction {
        if (host.chapter != myChapter) return FollowAction.ChapterChanged(host.chapter)
        return if (host.page != myPage) {
            FollowAction.MoveToPage(host.page)
        } else {
            FollowAction.None
        }
    }

    /**
     * Anime follow with drift correction: expected host position is
     * extrapolated from the state timestamp while playing; seek
     * only beyond tolerance, play/pause mismatch corrected at once.
     */
    fun animeFollowAction(
        host: PartySyncState,
        myEpisode: Double,
        myPositionSeconds: Double,
        myPlaying: Boolean,
        nowMs: Long,
        serverNowMs: Long,
        serverNowReceivedAtMs: Long = 0L,
    ): FollowAction {
        if (host.chapter != myEpisode) return FollowAction.ChapterChanged(host.chapter)
        val expected = expectedPosition(host, nowMs, serverNowMs, serverNowReceivedAtMs)
        val drift = abs(expected - myPositionSeconds)
        if (drift > ANIME_DRIFT_TOLERANCE_SECONDS) {
            return FollowAction.SeekTo(expected, host.playing)
        }
        if (host.playing != myPlaying) return FollowAction.SetPlaying(host.playing)
        return FollowAction.None
    }

    /**
     * Host position extrapolated to now. [host].updatedAt and
     * [serverNowMs] are server-clock; [serverNowReceivedAtMs] is
     * the device time that poll landed, so elapsed time since the
     * poll (device clock delta, skew-free) ages the position
     * between polls instead of freezing it at the last tick.
     */
    fun expectedPosition(
        host: PartySyncState,
        nowMs: Long,
        serverNowMs: Long,
        serverNowReceivedAtMs: Long = 0L,
    ): Double {
        if (!host.playing) return host.positionSeconds
        val serverAgeMs = (serverNowMs - host.updatedAt).coerceAtLeast(0L)
        val sincePollMs = if (serverNowReceivedAtMs > 0L) {
            (nowMs - serverNowReceivedAtMs).coerceAtLeast(0L)
        } else {
            0L
        }
        return host.positionSeconds + (serverAgeMs + sincePollMs) / 1000.0
    }

    const val KIND_MANGA = "manga"
    const val KIND_ANIME = "anime"
    val REACTION_CODES = listOf("love", "laugh", "shock", "sad", "angry", "fire")
}

@Serializable
data class PartySyncState(
    val kind: String = PartyLogic.KIND_MANGA,
    /** Chapter number (manga) or episode number (anime). */
    val chapter: Double = 0.0,
    val page: Int = 0,
    val positionSeconds: Double = 0.0,
    val playing: Boolean = false,
    val updatedAt: Long = 0L,
)

@Serializable
data class PartyRoom(
    val code: String,
    val hostId: String,
    val kind: String,
    val workKey: String,
    val title: String,
    val isAdult: Boolean,
    val syncEnabled: Boolean = true,
    val state: PartySyncState = PartySyncState(),
    val stateSeq: Long = 0L,
    val createdAt: Long = 0L,
    val lastActivityAt: Long = 0L,
    val ended: Boolean = false,
    val inviteUrl: String = "",
)

@Serializable
data class PartyMember(
    val userId: String,
    val username: String? = null,
    val displayName: String = "",
    val avatarUrl: String? = null,
    val joinedAt: Long = 0L,
    val online: Boolean = false,
)

@Serializable
data class PartyEvent(
    val seq: Long,
    val type: String,
    val actorId: String? = null,
    val payload: PartyEventPayload = PartyEventPayload(),
    val createdAt: Long = 0L,
)

@Serializable
data class PartyEventPayload(
    val displayName: String? = null,
    val reaction: String? = null,
    val chapter: Double? = null,
    val syncEnabled: Boolean? = null,
    val userId: String? = null,
    val reason: String? = null,
)

@Serializable
data class PartyMessage(
    val seq: Long,
    /** Room code echoed by server; report target is "<code>:<seq>". */
    val code: String = "",
    val userId: String,
    val username: String? = null,
    val displayName: String = "",
    val avatarUrl: String? = null,
    val body: String,
    val held: Boolean = false,
    val mine: Boolean = false,
    val createdAt: Long = 0L,
)

@Serializable
data class PartyStateResponse(
    val room: PartyRoom,
    val members: List<PartyMember> = emptyList(),
    val events: List<PartyEvent> = emptyList(),
    val messages: List<PartyMessage> = emptyList(),
    /** True when the gap was too large: [messages] is the newest
     * window and replaces the local list (cursor jumps). */
    val messagesReset: Boolean = false,
    val lastEventSeq: Long = 0L,
    val lastMessageSeq: Long = 0L,
    val serverNow: Long = 0L,
)

@Serializable
data class PartyPreviewResponse(
    val code: String,
    val kind: String,
    val workKey: String,
    val title: String,
    val isAdult: Boolean,
    val syncEnabled: Boolean = true,
    val state: PartySyncState = PartySyncState(),
    val memberCount: Int = 0,
    val maxMembers: Int = PartyLogic.MAX_MEMBERS,
    val hostName: String = "",
    val inviteUrl: String = "",
    /** Host chapter/episode for the spoiler check. Preview state
     * page/position are redacted server-side; never render them. */
    val hostChapter: Double = 0.0,
) {
    /** Effective host chapter (older payloads carry it in state). */
    val effectiveHostChapter: Double
        get() = if (hostChapter > 0.0) hostChapter else state.chapter
}

@Serializable
data class PartyCreateRequest(
    val kind: String,
    val workKey: String,
    val title: String,
    val chapter: Double,
    val page: Int = 0,
    val positionSeconds: Double = 0.0,
    val playing: Boolean = false,
    /** Required by the backend, fail-closed: never omitted. */
    val isAdult: Boolean,
    val adultAllowed: Boolean,
)

@Serializable
data class PartyJoinRequest(
    val adultAllowed: Boolean,
    val myChapter: Double? = null,
    val myPage: Int = 0,
    val myPositionSeconds: Double = 0.0,
    val ackSpoiler: Boolean = false,
)

@Serializable
data class PartySyncRequest(
    val adultAllowed: Boolean,
    val chapter: Double,
    val page: Int = 0,
    val positionSeconds: Double = 0.0,
    val playing: Boolean = false,
)

@Serializable
data class PartySettingsRequest(
    val adultAllowed: Boolean,
    val syncEnabled: Boolean,
)

@Serializable
data class PartyChatRequest(
    val adultAllowed: Boolean,
    val body: String,
)

@Serializable
data class PartyChatResponse(val message: PartyMessage)

@Serializable
data class PartyReactRequest(
    val adultAllowed: Boolean,
    val reaction: String,
)

@Serializable
data class PartyKickRequest(
    val adultAllowed: Boolean,
    val userId: String,
)

@Serializable
data class PartySimpleRequest(val adultAllowed: Boolean)

@Serializable
data class PartyOkResponse(
    val ok: Boolean = true,
    val ended: Boolean = false,
    val members: List<PartyMember> = emptyList(),
)

@Serializable
data class PartyRoomResponse(
    val room: PartyRoom,
    val members: List<PartyMember> = emptyList(),
    val serverNow: Long = 0L,
)

@Serializable
data class PartyErrorResponse(
    val error: String = "",
    val retryAfterMs: Long = 0L,
    val hostChapter: Double? = null,
    val hostPage: Int? = null,
    val hostPositionSeconds: Double? = null,
)
