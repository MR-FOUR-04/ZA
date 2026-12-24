package eu.kanade.tachiyomi.data.backend

import android.content.Context
import android.content.SharedPreferences
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import tachiyomi.domain.backend.model.SyncLibraryEntry

@Serializable
data class VerseSyncSnapshot(
    /**
     * Legacy client-timestamp pull cursor. No longer read or written:
     * the pull cursor is the server sequence, stored separately under
     * its own preference key (see [VerseLocalSocialStore.loadSeqCursor]).
     * The field stays so snapshots written by older builds still decode;
     * their timestamp cursor is ignored, which costs one full seq pull
     * after upgrade (the merge is idempotent).
     */
    val cursor: Long = 0,
    val entries: List<SyncLibraryEntry> = emptyList(),
)

@Serializable
data class VerseMyRating(
    val score: Int? = null,
    val reaction: String? = null,
)

/**
 * Small local store for Verse social/sync bookkeeping that the backend
 * does not expose queries for: the last synced library snapshot + pull
 * cursor, IDs of lists this device created (the API has no "my lists"
 * endpoint), and the user's own ratings per work key.
 */
class VerseLocalSocialStore(
    context: Context,
    private val json: Json,
) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadSnapshot(): VerseSyncSnapshot {
        val raw = prefs.getString(KEY_SNAPSHOT, null) ?: return VerseSyncSnapshot()
        return try {
            json.decodeFromString<VerseSyncSnapshot>(raw)
        } catch (_: Exception) {
            VerseSyncSnapshot()
        }
    }

    fun saveSnapshot(snapshot: VerseSyncSnapshot) {
        prefs.edit()
            .putString(KEY_SNAPSHOT, json.encodeToString(VerseSyncSnapshot.serializer(), snapshot))
            .apply()
    }

    /**
     * Server-sequence pull cursor, in its own preference key so the
     * legacy timestamp cursor inside the snapshot JSON is never mistaken
     * for it. Absent (fresh install or upgrade) reads as 0: the next
     * sync performs one full pull, which the LWW merge absorbs.
     */
    fun loadSeqCursor(): Long {
        return prefs.getLong(KEY_SEQ_CURSOR, 0L)
    }

    fun saveSeqCursor(seqCursor: Long) {
        prefs.edit().putLong(KEY_SEQ_CURSOR, seqCursor).apply()
    }

    fun clearSnapshot() {
        prefs.edit().remove(KEY_SNAPSHOT).remove(KEY_SEQ_CURSOR).apply()
    }

    /**
     * Binds the stored sync snapshot/cursor to [userId]. The snapshot
     * is per-account state: if a different account signs in without a
     * clean sign-out (process death, token restore, raced clear), the
     * previous account's snapshot must never diff against the new
     * account — entries known only to the old account would be pushed
     * as tombstones into the new account's library. Returns true when
     * the stored state belongs to [userId] (or was just claimed by
     * it); on mismatch the snapshot/cursor are cleared first and
     * false is returned so the caller can restart from a full pull.
     */
    fun bindSyncOwner(userId: String): Boolean {
        val owner = prefs.getString(KEY_SYNC_OWNER, null)
        if (owner == userId) return true
        val editor = prefs.edit().putString(KEY_SYNC_OWNER, userId)
        if (owner != null) {
            editor.remove(KEY_SNAPSHOT).remove(KEY_SEQ_CURSOR)
        }
        editor.commit()
        return owner == null
    }

    fun knownListIds(): List<String> {
        return prefs.getStringSet(KEY_LIST_IDS, emptySet())?.toList().orEmpty()
    }

    fun rememberListId(listId: String) {
        val updated = knownListIds().toMutableSet().apply { add(listId) }
        prefs.edit().putStringSet(KEY_LIST_IDS, updated).apply()
    }

    fun myRating(workKey: String): VerseMyRating? {
        val raw = prefs.getString(KEY_RATING_PREFIX + workKey, null) ?: return null
        return try {
            json.decodeFromString<VerseMyRating>(raw)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Rating saves are strict commit() writes, not
     * apply(): the write-ahead save must be durable
     * before the rating PUT it precedes, or process death
     * in between restarts on the pre-tap score while the
     * server holds the new one. Callers run on IO (the
     * screen models launch on IO; VerseSocialRepository
     * hops its write phase to IO), so the synchronous
     * disk write never janks the main thread. The
     * in-memory value updates either way; commit()'s
     * result only reports the disk outcome, and a failed
     * disk write degrades to the same durability apply()
     * would have given.
     */
    fun saveMyRating(workKey: String, rating: VerseMyRating) {
        prefs.edit()
            .putString(
                KEY_RATING_PREFIX + workKey,
                json.encodeToString(VerseMyRating.serializer(), rating),
            )
            .commit()
    }

    /** Removes one work's rating entry (sign-out raced an in-flight write). */
    fun removeMyRating(workKey: String) {
        prefs.edit().remove(KEY_RATING_PREFIX + workKey).commit()
    }

    /**
     * Clears per-account bookkeeping on sign-out /
     * account deletion. commit() so the clear is durable
     * before sign-out completes: an apply() flush lost
     * to process death would resurrect the previous
     * account's ratings on the next cold start.
     */
    fun clearAccountData() {
        val editor = prefs.edit()
        editor.remove(KEY_SNAPSHOT)
        editor.remove(KEY_SEQ_CURSOR)
        editor.remove(KEY_SYNC_OWNER)
        editor.remove(KEY_LIST_IDS)
        prefs.all.keys
            .filter { it.startsWith(KEY_RATING_PREFIX) }
            .forEach { editor.remove(it) }
        editor.commit()
    }

    private companion object {
        const val PREFS_NAME = "verse_social_local"
        const val KEY_SNAPSHOT = "sync_snapshot_v1"
        const val KEY_SEQ_CURSOR = "sync_seq_cursor_v1"
        const val KEY_SYNC_OWNER = "sync_owner_v1"
        const val KEY_LIST_IDS = "known_list_ids"
        const val KEY_RATING_PREFIX = "my_rating_"
    }
}
