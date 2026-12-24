package eu.kanade.tachiyomi.data.ai

import eu.kanade.tachiyomi.data.backend.VerseBackendApi
import kotlinx.coroutines.CancellationException
import tachiyomi.domain.ai.VerseAiConversation
import tachiyomi.domain.ai.VerseAiMemory
import tachiyomi.domain.ai.VerseAiSyncPushRequest
import tachiyomi.domain.ai.VerseAiTombstone
import tachiyomi.domain.ai.VerseAiTombstones

/**
 * Mirrors Verse AI chat history to the signed-in account
 * (`GET`/`PUT /sync/ai-chats` on the Verse backend) so conversations
 * survive clearing app data, reinstalling, or switching devices — the
 * local [VerseAiStore] alone cannot, as it lives in `filesDir`.
 *
 * Merge rules, applied identically here and expected server-side:
 * - Conversations merge by id; the copy with the greatest
 *   [VerseAiConversation.updatedAtMs] wins (ties keep more messages).
 * - Memories merge by id.
 * - A tombstone deletes its item unless the item was updated after the
 *   deletion, so a chat deleted on one device is not resurrected by
 *   another device pushing its stale copy.
 *
 * Every operation is best-effort: when signed out, offline, or the backend
 * does not expose the endpoints yet, local history keeps working exactly
 * as before and the next sign-in or mutation retries the sync.
 */
class VerseAiChatSync(
    private val store: VerseAiStore,
    private val backendApi: VerseBackendApi,
) {

    data class Merged(
        val conversations: List<VerseAiConversation>,
        val memories: List<VerseAiMemory>,
        val tombstones: VerseAiTombstones,
    )

    /**
     * Pulls the account snapshot, merges it with the local lists, persists
     * the merged result locally, and pushes it back so chats created
     * before sign-in (or on another device) converge. Returns the merged
     * lists, or null when the pull failed and local state must stand.
     */
    suspend fun sync(
        localConversations: List<VerseAiConversation>,
        localMemories: List<VerseAiMemory>,
    ): Merged? {
        val remote = try {
            backendApi.pullAiChats()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Offline, signed out, or endpoint not deployed yet: still try
            // to push local history up so nothing waits for the next login.
            push(localConversations, localMemories)
            return null
        }

        val tombstones = mergeTombstones(store.loadTombstones(), remote.tombstones)
        val merged = Merged(
            conversations = mergeConversations(
                localConversations,
                remote.conversations,
                tombstones.conversations,
            ),
            memories = mergeMemories(
                localMemories,
                remote.memories,
                tombstones.memories,
            ),
            tombstones = tombstones,
        )
        store.saveTombstones(tombstones)
        store.saveConversations(merged.conversations)
        store.saveMemories(merged.memories)
        push(merged.conversations, merged.memories, tombstones)
        return merged
    }

    /** Pushes the current local snapshot; returns false on failure. */
    suspend fun push(
        conversations: List<VerseAiConversation>,
        memories: List<VerseAiMemory>,
        tombstones: VerseAiTombstones? = null,
    ): Boolean {
        try {
            backendApi.pushAiChats(
                VerseAiSyncPushRequest(
                    // Attached-image content URIs are device-local: they are
                    // meaningless after a data clear or on another device,
                    // so they never leave the phone.
                    conversations = conversations.map { conv ->
                        conv.copy(
                            messages = conv.messages.map { it.copy(imageUris = emptyList()) },
                        )
                    },
                    memories = memories,
                    tombstones = tombstones ?: store.loadTombstones(),
                ),
            )
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Best-effort: local copy is already persisted; the next
            // mutation or sign-in retries.
            return false
        }
    }

    companion object {

        fun mergeConversations(
            local: List<VerseAiConversation>,
            remote: List<VerseAiConversation>,
            tombstones: List<VerseAiTombstone>,
        ): List<VerseAiConversation> {
            val deletedAt = tombstones.associate { it.id to it.deletedAtMs }
            val byId = LinkedHashMap<String, VerseAiConversation>()
            for (conv in local + remote) {
                val existing = byId[conv.id]
                byId[conv.id] = when {
                    existing == null -> conv

                    conv.updatedAtMs > existing.updatedAtMs -> conv

                    conv.updatedAtMs == existing.updatedAtMs &&
                        conv.messages.size > existing.messages.size -> conv

                    else -> existing
                }
            }
            return byId.values
                .filter { conv ->
                    val deleted = deletedAt[conv.id]
                    deleted == null || conv.updatedAtMs > deleted
                }
                .sortedByDescending { it.updatedAtMs }
        }

        fun mergeMemories(
            local: List<VerseAiMemory>,
            remote: List<VerseAiMemory>,
            tombstones: List<VerseAiTombstone>,
        ): List<VerseAiMemory> {
            val deletedAt = tombstones.associate { it.id to it.deletedAtMs }
            return (local + remote)
                .distinctBy { it.id }
                .filter { memory ->
                    val deleted = deletedAt[memory.id]
                    deleted == null || memory.createdAtMs > deleted
                }
                .sortedByDescending { it.createdAtMs }
        }

        fun mergeTombstones(
            local: VerseAiTombstones,
            remote: VerseAiTombstones,
        ): VerseAiTombstones {
            fun merge(
                a: List<VerseAiTombstone>,
                b: List<VerseAiTombstone>,
            ): List<VerseAiTombstone> {
                val byId = LinkedHashMap<String, VerseAiTombstone>()
                for (tombstone in a + b) {
                    val existing = byId[tombstone.id]
                    if (existing == null || tombstone.deletedAtMs > existing.deletedAtMs) {
                        byId[tombstone.id] = tombstone
                    }
                }
                return byId.values.sortedBy { it.deletedAtMs }
            }
            return VerseAiTombstones(
                conversations = merge(local.conversations, remote.conversations),
                memories = merge(local.memories, remote.memories),
            )
        }
    }
}
