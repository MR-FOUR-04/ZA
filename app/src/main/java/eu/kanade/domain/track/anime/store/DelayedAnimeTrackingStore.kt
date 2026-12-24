package eu.kanade.domain.track.anime.store

import android.content.Context
import androidx.core.content.edit
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat

class DelayedAnimeTrackingStore(context: Context) {

    /**
     * Preference file where queued tracking updates are stored.
     */
    private val preferences = context.getSharedPreferences("tracking_queue", Context.MODE_PRIVATE)

    fun addAnime(trackId: Long, lastEpisodeSeen: Double) {
        val previousLastEpisodeSeen = preferences.getFloat(trackId.toString(), 0f)
        if (lastEpisodeSeen > previousLastEpisodeSeen) {
            logcat(LogPriority.DEBUG) { "Queuing track item: $trackId, last episode seen: $lastEpisodeSeen" }
            preferences.edit {
                putFloat(trackId.toString(), lastEpisodeSeen.toFloat())
            }
        }
    }

    fun removeAnimeItem(trackId: Long) {
        preferences.edit {
            remove(trackId.toString())
        }
    }

    fun getAnimeItems(): List<DelayedAnimeTrackingItem> {
        return preferences.all.mapNotNull { (key, value) ->
            // A foreign/corrupt entry must not crash the
            // delayed-sync job and strand every queued item.
            val trackId = key.toLongOrNull() ?: return@mapNotNull null
            val progress = (value as? Number)?.toFloat()
                ?: value?.toString()?.toFloatOrNull()
                ?: return@mapNotNull null
            DelayedAnimeTrackingItem(trackId = trackId, lastEpisodeSeen = progress)
        }
    }

    data class DelayedAnimeTrackingItem(
        val trackId: Long,
        val lastEpisodeSeen: Float,
    )
}
