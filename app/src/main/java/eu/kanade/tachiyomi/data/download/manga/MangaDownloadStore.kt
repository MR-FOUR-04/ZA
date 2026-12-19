package eu.kanade.tachiyomi.data.download.manga

import android.content.Context
import androidx.core.content.edit
import eu.kanade.tachiyomi.data.download.manga.model.MangaDownload
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import tachiyomi.domain.entries.manga.interactor.GetManga
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.items.chapter.interactor.GetChapter
import tachiyomi.domain.source.manga.service.MangaSourceManager
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * This class is used to persist active downloads across application restarts.
 */
class MangaDownloadStore(
    context: Context,
    private val sourceManager: MangaSourceManager = Injekt.get(),
    private val json: Json = Injekt.get(),
    private val getManga: GetManga = Injekt.get(),
    private val getChapter: GetChapter = Injekt.get(),
) {

    /**
     * Preference file where active downloads are stored. Anime and manga
     * queues used to share one file with raw id keys, so each side's
     * restore dropped the other side's entries and its clear wiped them;
     * each queue now has its own file.
     */
    private val preferences = context.getSharedPreferences("active_manga_downloads", Context.MODE_PRIVATE)

    /**
     * Legacy shared queue file, kept only so [restore] can migrate this
     * side's entries out of it. The anime store migrates its own entries
     * from the same file; neither side ever clears it wholesale.
     */
    private val legacyPreferences = context.getSharedPreferences("active_downloads", Context.MODE_PRIVATE)

    /**
     * Preference file for downloader state that must survive process death
     * independently of the queue file above, whose [clear] wipes it.
     */
    private val statePreferences = context.getSharedPreferences("manga_download_state", Context.MODE_PRIVATE)

    /**
     * Whether the user explicitly paused downloads. Persisted so a download
     * job rescheduled for network return cannot resurrect a user pause
     * after process death; only an explicit user start clears it.
     */
    var userPaused: Boolean
        get() = statePreferences.getBoolean(KEY_USER_PAUSED, false)
        set(value) {
            // commit() so the pause survives an immediate process death.
            statePreferences.edit(commit = true) { putBoolean(KEY_USER_PAUSED, value) }
        }

    /**
     * Counter used to keep the queue order.
     */
    private var counter = 0

    /**
     * Adds a list of downloads to the store.
     *
     * @param downloads the list of downloads to add.
     */
    fun addAll(downloads: List<MangaDownload>) {
        preferences.edit {
            downloads.forEach { putString(getKey(it), serialize(it)) }
        }
    }

    /**
     * Removes a download from the store.
     *
     * @param download the download to remove.
     */
    fun remove(download: MangaDownload) {
        preferences.edit {
            remove(getKey(download))
        }
    }

    /**
     * Removes a list of downloads from the store.
     *
     * @param downloads the download to remove.
     */
    fun removeAll(downloads: List<MangaDownload>) {
        preferences.edit {
            downloads.forEach { remove(getKey(it)) }
        }
    }

    /**
     * Removes all the downloads from the store.
     */
    fun clear() {
        preferences.edit {
            clear()
        }
    }

    /**
     * Returns the preference's key for the given download.
     *
     * @param download the download.
     */
    private fun getKey(download: MangaDownload): String {
        return download.chapter.id.toString()
    }

    /**
     * Moves this side's entries out of the legacy shared queue file into
     * this store's own file. Entries are claimed by JSON shape: only
     * values that deserialize as [DownloadObject] are copied and
     * removed from the legacy file, so the anime side's unmigrated
     * entries survive regardless of which store restores first, and a
     * legacy entry already overwritten by an id collision is simply
     * gone. Re-running is harmless: once this side's legacy keys are
     * removed there is nothing left to claim, and keys already present
     * in the new file are never overwritten.
     */
    private fun migrateLegacyEntries() {
        val legacyEntries = legacyPreferences.all
            .mapNotNull { (key, value) -> (value as? String)?.let { key to it } }
            .filter { (_, value) -> deserialize(value) != null }
        if (legacyEntries.isEmpty()) return

        preferences.edit {
            legacyEntries.forEach { (key, value) ->
                if (!preferences.contains(key)) putString(key, value)
            }
        }
        legacyPreferences.edit {
            legacyEntries.forEach { (key, _) -> remove(key) }
        }
    }

    /**
     * Returns the list of downloads to restore. It should be called in a background thread.
     */
    fun restore(): List<MangaDownload> {
        migrateLegacyEntries()

        // Snapshot the persisted entries. Only keys from this snapshot
        // are ever removed below, so downloads queued while the restore
        // runs (their keys land after the snapshot) are never wiped.
        val snapshot = preferences.all
            .mapNotNull { (key, value) -> (value as? String)?.let { key to it } }
        val objs = snapshot
            .mapNotNull { (key, value) -> deserialize(value)?.let { key to it } }
            .sortedBy { it.second.order }

        val downloads = mutableListOf<MangaDownload>()
        val restoredKeys = mutableSetOf<String>()
        if (objs.isNotEmpty()) {
            val cachedManga = mutableMapOf<Long, Manga?>()
            for ((key, obj) in objs) {
                val (mangaId, chapterId) = obj
                val manga = cachedManga.getOrPut(mangaId) {
                    runBlocking { getManga.await(mangaId) }
                } ?: continue
                val source = sourceManager.get(manga.source) as? HttpSource ?: continue
                val chapter = runBlocking { getChapter.await(chapterId) } ?: continue
                downloads.add(MangaDownload(source, manga, chapter))
                restoredKeys.add(key)
            }
        }

        // Drop only snapshot entries that produced no download (corrupt
        // or no longer resolvable). Restored entries stay persisted
        // until the caller re-adds them to the queue, which overwrites
        // them with fresh ordering; a process death in between simply
        // restores them again next launch.
        val deadKeys = snapshot.map { it.first }.filter { it !in restoredKeys }
        if (deadKeys.isNotEmpty()) {
            preferences.edit {
                deadKeys.forEach { remove(it) }
            }
        }
        return downloads
    }

    /**
     * Converts a download to a string.
     *
     * @param download the download to serialize.
     */
    private fun serialize(download: MangaDownload): String {
        val obj = DownloadObject(download.manga.id, download.chapter.id, counter++)
        return json.encodeToString(obj)
    }

    /**
     * Restore a download from a string.
     *
     * @param string the download as string.
     */
    private fun deserialize(string: String): DownloadObject? {
        return try {
            json.decodeFromString<DownloadObject>(string)
        } catch (e: Exception) {
            null
        }
    }

    private companion object {
        const val KEY_USER_PAUSED = "user_paused"
    }
}

/**
 * Class used for download serialization
 *
 * @param mangaId the id of the manga.
 * @param chapterId the id of the chapter.
 * @param order the order of the download in the queue.
 */
@Serializable
private data class DownloadObject(val mangaId: Long, val chapterId: Long, val order: Int)
