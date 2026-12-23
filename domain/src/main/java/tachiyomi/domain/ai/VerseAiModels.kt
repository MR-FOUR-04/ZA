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
