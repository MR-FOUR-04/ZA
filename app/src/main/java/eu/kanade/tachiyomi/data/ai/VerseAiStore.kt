package eu.kanade.tachiyomi.data.ai

import android.content.Context
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.domain.ai.VerseAiCandidate
import tachiyomi.domain.ai.VerseAiConversation
import tachiyomi.domain.ai.VerseAiMemory
import tachiyomi.domain.ai.VerseAiTombstone
import tachiyomi.domain.ai.VerseAiTombstones
import java.io.File

/**
 * Local atomic JSON persistence for Verse AI conversations, transparent user
 * memories, deletion tombstones, and the cached catalog index of the user's
 * installed sources.
 *
 * This is only the on-device copy: it lives in `filesDir`, so clearing app
 * data or uninstalling wipes it (the manifest also sets
 * `android:allowBackup="false"`, so Android Auto Backup never restores it).
 * Surviving a data clear requires the account sync in [VerseAiChatSync],
 * which mirrors this store to the signed-in Verse account.
 *
 * Every write keeps the previous file as `<name>.bak`; a corrupt or
 * half-written main file falls back to that backup instead of silently
 * returning an empty history that the next save would make permanent.
 */
class VerseAiStore(
    context: Context,
    private val json: Json,
) {

    private val dir = File(context.filesDir, "verse_ai")
    private val conversationsFile = File(dir, "conversations.json")
    private val memoriesFile = File(dir, "memories.json")
    private val tombstonesFile = File(dir, "tombstones.json")
    private val sourceIndexFile = File(dir, "source_index.json")
    private val vibeRecentsFile = File(dir, "vibe_recents.json")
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

    suspend fun loadTombstones(): VerseAiTombstones = withIOContext {
        mutex.withLock { readTombstones() }
    }

    suspend fun saveTombstones(tombstones: VerseAiTombstones) = withIOContext {
        mutex.withLock { writeTombstones(tombstones) }
    }

    /** Records a conversation deletion so sync cannot resurrect it. */
    suspend fun addConversationTombstone(id: String) = withIOContext {
        mutex.withLock {
            val current = readTombstones()
            writeTombstones(
                current.copy(
                    conversations = (
                        current.conversations.filterNot { it.id == id } +
                            VerseAiTombstone(id, System.currentTimeMillis())
                        )
                        .takeLast(MAX_TOMBSTONES),
                ),
            )
        }
    }

    /** Records a memory deletion so sync cannot resurrect it. */
    suspend fun addMemoryTombstone(id: String) = withIOContext {
        mutex.withLock {
            val current = readTombstones()
            writeTombstones(
                current.copy(
                    memories = (
                        current.memories.filterNot { it.id == id } +
                            VerseAiTombstone(id, System.currentTimeMillis())
                        )
                        .takeLast(MAX_TOMBSTONES),
                ),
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

    /** Recent vibe-search descriptions, most recent first (local only). */
    suspend fun loadVibeRecents(): List<String> = withIOContext {
        mutex.withLock {
            readList(vibeRecentsFile, ListSerializer(String.serializer()))
        }
    }

    suspend fun saveVibeRecents(recents: List<String>) = withIOContext {
        mutex.withLock {
            writeList(
                vibeRecentsFile,
                ListSerializer(String.serializer()),
                recents.take(MAX_VIBE_RECENTS),
            )
        }
    }

    private fun readTombstones(): VerseAiTombstones {
        return readValue(tombstonesFile, VerseAiTombstones.serializer()) ?: VerseAiTombstones()
    }

    private fun writeTombstones(tombstones: VerseAiTombstones) {
        writeValue(
            tombstonesFile,
            VerseAiTombstones.serializer(),
            tombstones.copy(
                conversations = tombstones.conversations.takeLast(MAX_TOMBSTONES),
                memories = tombstones.memories.takeLast(MAX_TOMBSTONES),
            ),
        )
    }

    private fun <T> readList(
        file: File,
        serializer: kotlinx.serialization.KSerializer<List<T>>,
    ): List<T> {
        return readValue(file, serializer).orEmpty()
    }

    /**
     * Decodes [file], falling back to its `.bak` sibling when the main file
     * is missing, blank, or corrupt. Returns null only when neither copy
     * yields a value (fresh install or both copies unreadable).
     */
    private fun <T> readValue(
        file: File,
        serializer: kotlinx.serialization.KSerializer<T>,
    ): T? {
        decodeFile(file, serializer)?.let { return it }
        return decodeFile(backupFile(file), serializer)
    }

    private fun <T> decodeFile(
        file: File,
        serializer: kotlinx.serialization.KSerializer<T>,
    ): T? {
        if (!file.exists()) return null
        return try {
            val raw = file.readText(Charsets.UTF_8)
            if (raw.isBlank()) null else json.decodeFromString(serializer, raw)
        } catch (_: Exception) {
            null
        }
    }

    private fun <T> writeList(
        file: File,
        serializer: kotlinx.serialization.KSerializer<List<T>>,
        value: List<T>,
    ) {
        writeValue(file, serializer, value)
    }

    private fun <T> writeValue(
        file: File,
        serializer: kotlinx.serialization.KSerializer<T>,
        value: T,
    ) {
        if (!dir.exists()) dir.mkdirs()
        val encoded = json.encodeToString(serializer, value)
        val tmp = File(dir, "${file.name}.tmp")
        tmp.outputStream().use { out ->
            out.write(encoded.toByteArray(Charsets.UTF_8))
            out.flush()
            // Flush to storage before the rename so a process kill or power
            // loss right after sending cannot leave an empty history file.
            runCatching { out.fd.sync() }
        }
        // Keep the previous good copy as .bak before replacing it.
        if (file.exists()) {
            runCatching { file.copyTo(backupFile(file), overwrite = true) }
        }
        if (!tmp.renameTo(file)) {
            file.writeText(encoded, Charsets.UTF_8)
            tmp.delete()
        }
    }

    private fun backupFile(file: File): File = File(dir, "${file.name}.bak")

    private companion object {
        const val MAX_CONVERSATIONS = 50
        const val MAX_VIBE_RECENTS = 10
        const val MAX_MEMORIES = 50
        const val MAX_INDEXED_CANDIDATES = 400
        const val MAX_TOMBSTONES = 500
    }
}
