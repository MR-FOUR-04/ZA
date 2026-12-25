package tachiyomi.domain.ai

import kotlinx.serialization.Serializable

@Serializable
data class VerseAiCandidate(
    val id: String,
    val title: String,
    val type: String,
    val status: String = "",
    val chapters: Int = 0,
    val genres: List<String> = emptyList(),
    val sourceId: Long = 0L,
    val sourceName: String = "",
    val url: String = "",
    val thumbnailUrl: String? = null,
    val localId: Long? = null,
)

@Serializable
data class VerseAiApiMessage(
    val role: String,
    val content: String,
    val images: List<String> = emptyList(),
)

@Serializable
data class VerseAiChatRequest(
    val messages: List<VerseAiApiMessage>,
    val candidates: List<VerseAiCandidate>,
    val memories: List<String>,
    val userLanguage: String,
    val isRecommendationIntent: Boolean,
    /**
     * True only at the ALL content tier. Optional backend field:
     * below ALL the client already drops explicit-hentai candidates
     * and gates SEARCH picks, mature/unknown works stay allowed.
     * Default false is omitted on the wire (encodeDefaults off).
     */
    val adultAllowed: Boolean = false,
)

@Serializable
data class VerseAiChatResponse(
    val reply: String,
    val recommendedIds: List<String> = emptyList(),
    val newMemories: List<String> = emptyList(),
    val model: String = "",
)

@Serializable
data class VerseAiLimitErrorResponse(
    val error: String = "",
    val resetAt: Long = 0L,
)

@Serializable
data class VerseAiCardRef(
    val id: String,
    val title: String,
    val type: String,
    val status: String = "",
    val chapters: Int = 0,
    val sourceId: Long = 0L,
    val sourceName: String = "",
    val url: String = "",
    val thumbnailUrl: String? = null,
    val localId: Long? = null,
)

@Serializable
data class VerseAiMessage(
    val id: String,
    val role: String,
    val content: String,
    val cards: List<VerseAiCardRef> = emptyList(),
    val imageUris: List<String> = emptyList(),
    val timestampMs: Long,
    val isError: Boolean = false,
    val errorKind: String? = null,
    val resetAtMs: Long = 0L,
)

@Serializable
data class VerseAiConversation(
    val id: String,
    val title: String,
    val updatedAtMs: Long,
    val messages: List<VerseAiMessage> = emptyList(),
)

@Serializable
data class VerseAiMemory(
    val id: String,
    val text: String,
    val createdAtMs: Long,
)

enum class VerseAiStepStatus {
    PENDING,
    ACTIVE,
    DONE,
}

enum class VerseAiStepKind {
    UNDERSTANDING,
    SEARCHING_SOURCES,
    WRITING_REPLY,
}

data class VerseAiThinkingStep(
    val kind: VerseAiStepKind,
    val status: VerseAiStepStatus,
)

sealed interface VerseAiSegment {
    data class Text(val content: String) : VerseAiSegment
    data class Card(val card: VerseAiCardRef) : VerseAiSegment
    data class SearchPick(val title: String) : VerseAiSegment
}

@Serializable
data class VerseAiTombstone(
    val id: String,
    val deletedAtMs: Long,
)

/**
 * Deletion markers kept locally and exchanged with the backend so a chat
 * deleted on one device is not resurrected by another device's copy.
 */
@Serializable
data class VerseAiTombstones(
    val conversations: List<VerseAiTombstone> = emptyList(),
    val memories: List<VerseAiTombstone> = emptyList(),
)

/**
 * Account sync payload for AI chat history (PUT /sync/ai-chats).
 * The server merges by conversation id, keeping the copy with the
 * greatest [VerseAiConversation.updatedAtMs], and honours tombstones.
 */
@Serializable
data class VerseAiSyncPushRequest(
    val conversations: List<VerseAiConversation>,
    val memories: List<VerseAiMemory>,
    val tombstones: VerseAiTombstones = VerseAiTombstones(),
)

/** Account sync snapshot returned by GET /sync/ai-chats. */
@Serializable
data class VerseAiSyncPullResponse(
    val conversations: List<VerseAiConversation> = emptyList(),
    val memories: List<VerseAiMemory> = emptyList(),
    val tombstones: VerseAiTombstones = VerseAiTombstones(),
)
