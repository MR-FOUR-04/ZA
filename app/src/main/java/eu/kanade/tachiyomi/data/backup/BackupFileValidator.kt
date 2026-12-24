package eu.kanade.tachiyomi.data.backup

import android.content.Context
import android.net.Uri
import eu.kanade.tachiyomi.data.track.TrackerManager
import tachiyomi.domain.source.anime.service.AnimeSourceManager
import tachiyomi.domain.source.manga.service.MangaSourceManager
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class BackupFileValidator(
    private val context: Context,
    private val animeSourceManager: AnimeSourceManager = Injekt.get(),
    private val mangaSourceManager: MangaSourceManager = Injekt.get(),
    private val trackerManager: TrackerManager = Injekt.get(),
) {

    /**
     * Checks for critical backup file data.
     *
     * @return List of missing sources or missing trackers.
     */
    fun validate(uri: Uri): Results {
        val backup = try {
            BackupDecoder(context).decode(uri, MAX_BACKUP_BYTES)
        } catch (e: Exception) {
            throw IllegalStateException(e)
        }

        val sources = backup.backupSources.associate { it.sourceId to it.name }
        val animesources = backup.backupAnimeSources.associate { it.sourceId to it.name }
        val missingSources = sources
            .filter { mangaSourceManager.get(it.key) == null }
            .values.map {
                val id = it.toLongOrNull()
                if (id == null) {
                    it
                } else {
                    mangaSourceManager.getOrStub(id).toString()
                }
            }
            .distinct()
            .sorted() +
            animesources
                .filter { animeSourceManager.get(it.key) == null }
                .values.map {
                    val id = it.toLongOrNull()
                    if (id == null) {
                        it
                    } else {
                        animeSourceManager.getOrStub(id).toString()
                    }
                }
                .distinct()
                .sorted()

        val animeTrackers = backup.backupAnime
            .flatMap { it.tracking }
            .map { it.syncId }
        val mangaTrackers = backup.backupManga
            .flatMap { it.tracking }
            .map { it.syncId }
        val trackers = (animeTrackers + mangaTrackers).distinct()
        // Unknown tracker ids (removed service, backup
        // from another app) are reported too: silently
        // dropping them promised a clean restore while
        // that tracking data would not come back.
        val missingTrackers = trackers
            .mapNotNull { syncId ->
                val tracker = trackerManager.get(syncId.toLong())
                when {
                    tracker == null -> "Tracker $syncId"
                    !tracker.isLoggedIn -> tracker.name
                    else -> null
                }
            }
            .sorted()

        return Results(missingSources, missingTrackers)
    }

    data class Results(
        val missingSources: List<String>,
        val missingTrackers: List<String>,
    )

    private companion object {
        /**
         * Decompressed-size bound for validation. A real
         * backup is protobuf library metadata — a few MB
         * even for very large libraries — so 128 MB is
         * more than ten times any honest file while
         * stopping a gzip bomb from expanding into an
         * out-of-memory crash before validation can
         * reject it as an invalid file. Exceeding it
         * surfaces as the same invalid-file failure as
         * any other unreadable backup.
         */
        const val MAX_BACKUP_BYTES = 128L * 1024 * 1024
    }
}
