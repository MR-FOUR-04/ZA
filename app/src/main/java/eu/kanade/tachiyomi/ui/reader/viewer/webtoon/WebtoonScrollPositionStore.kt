package eu.kanade.tachiyomi.ui.reader.viewer.webtoon

import android.content.Context
import androidx.core.content.edit

/**
 * Lightweight persistent store of intra-page vertical scroll offsets per chapter,
 * enabling silent smart resume inside the same chapter without database schema changes.
 */
internal class WebtoonScrollPositionStore(context: Context) {

    data class SavedPosition(
        val anchorPageIndex: Int,
        val anchorTopOffsetPx: Int,
        val lastReadPageIndex: Int,
    )

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(chapterId: Long): SavedPosition? {
        val raw = prefs.getString(key(chapterId), null) ?: return null
        val parts = raw.split(':')
        if (parts.size < 3) return null
        val anchorPageIndex = parts[0].toIntOrNull() ?: return null
        val anchorTopOffsetPx = parts[1].toIntOrNull() ?: return null
        val lastReadPageIndex = parts[2].toIntOrNull() ?: return null
        return SavedPosition(
            anchorPageIndex = anchorPageIndex,
            anchorTopOffsetPx = anchorTopOffsetPx,
            lastReadPageIndex = lastReadPageIndex,
        )
    }

    fun save(chapterId: Long, anchorPageIndex: Int, anchorTopOffsetPx: Int, lastReadPageIndex: Int) {
        val now = System.currentTimeMillis()
        val entry = "$anchorPageIndex:$anchorTopOffsetPx:$lastReadPageIndex:$now"
        val existingKeys = prefs.all
        val keysToPrune = if (existingKeys.size >= MAX_ENTRIES && !existingKeys.containsKey(key(chapterId))) {
            existingKeys.entries
                .map { (k, v) ->
                    val ts = (v as? String)?.substringAfterLast(':')?.toLongOrNull() ?: 0L
                    k to ts
                }
                .sortedBy { it.second }
                .take((existingKeys.size - MAX_ENTRIES + PRUNE_BATCH).coerceAtLeast(1))
                .map { it.first }
        } else {
            emptyList()
        }
        prefs.edit {
            keysToPrune.forEach { remove(it) }
            putString(key(chapterId), entry)
        }
    }

    fun clear(chapterId: Long) {
        prefs.edit { remove(key(chapterId)) }
    }

    private fun key(chapterId: Long): String = "ch_$chapterId"

    companion object {
        private const val PREFS_NAME = "verse_webtoon_scroll_positions"
        private const val MAX_ENTRIES = 250
        private const val PRUNE_BATCH = 50
    }
}
