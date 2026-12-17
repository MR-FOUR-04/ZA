package eu.kanade.tachiyomi.data.backend

import android.content.Context
import android.content.SharedPreferences
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import tachiyomi.domain.backend.model.SyncLibraryEntry

@Serializable
data class VerseSyncSnapshot(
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

    fun clearSnapshot() {
        prefs.edit().remove(KEY_SNAPSHOT).apply()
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

    fun saveMyRating(workKey: String, rating: VerseMyRating) {
        prefs.edit()
            .putString(
                KEY_RATING_PREFIX + workKey,
                json.encodeToString(VerseMyRating.serializer(), rating),
            )
            .apply()
    }

    /** Clears per-account bookkeeping on sign-out / account deletion. */
    fun clearAccountData() {
        val editor = prefs.edit()
        editor.remove(KEY_SNAPSHOT)
        editor.remove(KEY_LIST_IDS)
        prefs.all.keys
            .filter { it.startsWith(KEY_RATING_PREFIX) }
            .forEach { editor.remove(it) }
        editor.apply()
    }

    private companion object {
        const val PREFS_NAME = "verse_social_local"
        const val KEY_SNAPSHOT = "sync_snapshot_v1"
        const val KEY_LIST_IDS = "known_list_ids"
        const val KEY_RATING_PREFIX = "my_rating_"
    }
}
