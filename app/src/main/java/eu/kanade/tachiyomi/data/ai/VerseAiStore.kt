package eu.kanade.tachiyomi.data.ai

import android.content.Context
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.domain.ai.VerseAiCandidate
import tachiyomi.domain.ai.VerseAiConversation
import tachiyomi.domain.ai.VerseAiMemory
import java.io.File

/**
 * Local atomic JSON persistence for Verse AI conversations, transparent user
 * memories, and the cached catalog index of the user's installed sources.
 */
class VerseAiStore(
    context: Context,
    private val json: Json,
) {

    private val dir = File(context.filesDir, "verse_ai")
    private val conversationsFile = File(dir, "conversations.json")
    private val memoriesFile = File(dir, "memories.json")
    private val sourceIndexFile = File(dir, "source_index.json")
    private val mutex = Mutex()

    suspend fun loadConversations(): List<VerseAiConversation> = withIOContext {
        mutex.withLock {
            readList(conversationsFile, ListSerializer(VerseAiConversation.serializer()))
                .sortedByDescending { it.updatedAtMs }
        }
    }

    suspend fun saveConversations(conversations: List<VerseAiConversation>) = withIOContext {
        mutex.withLock {
            writeList(
                conversationsFile,
                ListSerializer(VerseAiConversation.serializer()),
                conversations.sortedByDescending { it.updatedAtMs }.take(MAX_CONVERSATIONS),
            )
        }
    }

    suspend fun loadMemories(): List<VerseAiMemory> = withIOContext {
        mutex.withLock {
            readList(memoriesFile, ListSerializer(VerseAiMemory.serializer()))
                .sortedByDescending { it.createdAtMs }
        }
    }

    suspend fun saveMemories(memories: List<VerseAiMemory>) = withIOContext {
        mutex.withLock {
            writeList(
                memoriesFile,
                ListSerializer(VerseAiMemory.serializer()),
                memories.sortedByDescending { it.createdAtMs }.take(MAX_MEMORIES),
            )
        }
    }

    suspend fun loadSourceIndex(): List<VerseAiCandidate> = withIOContext {
        mutex.withLock {
            readList(sourceIndexFile, ListSerializer(VerseAiCandidate.serializer()))
        }
    }

    suspend fun saveSourceIndex(candidates: List<VerseAiCandidate>) = withIOContext {
        mutex.withLock {
            writeList(
                sourceIndexFile,
                ListSerializer(VerseAiCandidate.serializer()),
                candidates.take(MAX_INDEXED_CANDIDATES),
            )
        }
    }

    private fun <T> readList(
        file: File,
        serializer: kotlinx.serialization.KSerializer<List<T>>,
    ): List<T> {
        if (!file.exists()) return emptyList()
        return try {
            val raw = file.readText(Charsets.UTF_8)
            if (raw.isBlank()) emptyList() else json.decodeFromString(serializer, raw)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun <T> writeList(
        file: File,
        serializer: kotlinx.serialization.KSerializer<List<T>>,
        value: List<T>,
    ) {
        if (!dir.exists()) dir.mkdirs()
        val tmp = File(dir, "${file.name}.tmp")
        val encoded = json.encodeToString(serializer, value)
        tmp.writeText(encoded, Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            file.writeText(encoded, Charsets.UTF_8)
            tmp.delete()
        }
    }

    private companion object {
        const val MAX_CONVERSATIONS = 50
        const val MAX_MEMORIES = 50
        const val MAX_INDEXED_CANDIDATES = 400
    }
}
