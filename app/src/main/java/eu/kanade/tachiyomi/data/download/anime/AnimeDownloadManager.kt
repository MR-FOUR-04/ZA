package eu.kanade.tachiyomi.data.download.anime

import android.content.Context
import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.data.download.anime.model.AnimeDownload
import eu.kanade.tachiyomi.util.size
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.runBlocking
import logcat.LogPriority
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.category.anime.interactor.GetAnimeCategories
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.items.episode.model.Episode
import tachiyomi.domain.source.anime.service.AnimeSourceManager
import tachiyomi.domain.storage.service.StorageManager
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.i18n.aniyomi.video_list_empty_error
import tachiyomi.source.local.entries.anime.LocalAnimeSource
import tachiyomi.source.local.io.ArchiveAnime
import tachiyomi.source.local.io.anime.LocalAnimeSourceFileSystem
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * This class is used to manage episode downloads in the application. It must be instantiated once
 * and retrieved through dependency injection. You can use this class to queue new episodes or query
 * downloaded episodes.
 */
class AnimeDownloadManager(
    private val context: Context,
    private val storageManager: StorageManager = Injekt.get(),
    private val provider: AnimeDownloadProvider = Injekt.get(),
    private val cache: AnimeDownloadCache = Injekt.get(),
    private val getCategories: GetAnimeCategories = Injekt.get(),
    private val sourceManager: AnimeSourceManager = Injekt.get(),
    private val downloadPreferences: DownloadPreferences = Injekt.get(),
) {

    /**
     * Downloader whose only task is to download episodes.
     */
    private val downloader = AnimeDownloader(context, provider, cache, sourceManager)

    val isRunning: Boolean
        get() = downloader.isRunning

    /**
     * Queue to delay the deletion of a list of episodes until triggered.
     */
    private val pendingDeleter = AnimeDownloadPendingDeleter(context)

    val queueState
        get() = downloader.queueState

    val downloadSpeedBytesPerSec
        get() = downloader.downloadSpeedBytesPerSec

    val qualityFallbackEvent
        get() = downloader.qualityFallbackEvent

    // For use by DownloadService only
    fun downloaderStart() = downloader.start()
    fun downloaderStop(reason: String? = null) = downloader.stop(reason)
    fun downloaderStopForWorkerStop() = downloader.stopForWorkerStop()
    suspend fun downloaderAwaitRestore() = downloader.awaitRestore()
    val isUserPaused: Boolean
        get() = downloader.isUserPaused
    val hasPendingDownloads: Boolean
        get() = queueState.value.any { it.status != AnimeDownload.State.DOWNLOADED }

    val isDownloaderRunning
        get() = combine(AnimeDownloadJob.isActiveFlow(context), queueState) { workActive, queue ->
            // A worker enqueued behind a network constraint is still
            // "running" from the user's seat: downloads are pending and
            // will resume on their own, so the pause affordance must
            // stay available. A user pause cancels the work, so the
            // latch check only guards the enqueue/cancel race.
            workActive &&
                !isUserPaused &&
                queue.any { it.status != AnimeDownload.State.DOWNLOADED }
        }

    /**
     * Tells the downloader to begin downloads.
     *
     * @param clearUserPause whether this start lifts a user pause.
     * Explicit user starts (queue-screen resume, notification resume,
     * download actions) clear it; automatic starts (library-update
     * auto-download) must not resurrect a pause the user set, so they
     * pass false and only queue while paused.
     */
    fun startDownloads(clearUserPause: Boolean = true) {
        if (downloader.isRunning) return

        if (!clearUserPause && downloader.isUserPaused) return

        // An explicit start lifts any user pause, including for a worker
        // that is only enqueued behind a network constraint.
        if (clearUserPause) {
            downloader.clearUserPaused()
        }

        if (AnimeDownloadJob.isRunning(context)) {
            downloader.start()
        } else {
            AnimeDownloadJob.start(context)
        }
    }

    /**
     * Tells the downloader to pause downloads.
     */
    fun pauseDownloads() {
        // Mark first so a network-resume enqueue racing this pause
        // observes the pause and does not resurrect downloads.
        downloader.markUserPaused()
        downloader.stop()
    }

    /**
     * Empties the download queue.
     */
    fun clearQueue() {
        downloader.clearQueue()
        downloader.stop()
    }

    /**
     * Returns the download from queue if the episode is queued for download
     * else it will return null which means that the episode is not queued for download
     *
     * @param episodeId the episode to check.
     */
    fun getQueuedDownloadOrNull(episodeId: Long): AnimeDownload? {
        return queueState.value.find { it.episode.id == episodeId }
    }

    fun startDownloadNow(episodeId: Long) {
        val existingDownload = getQueuedDownloadOrNull(episodeId)
        // If not in queue try to start a new download
        val toAdd = existingDownload ?: runBlocking { AnimeDownload.fromEpisodeId(episodeId) } ?: return
        queueState.value.toMutableList().apply {
            existingDownload?.let { remove(it) }
            add(0, toAdd)
            reorderQueue(this)
        }
        startDownloads()
    }

    /**
     * Reorders the download queue.
     *
     * @param downloads value to set the download queue to
     */
    fun reorderQueue(downloads: List<AnimeDownload>) {
        downloader.updateQueue(downloads)
    }

    /**
     * Tells the downloader to enqueue the given list of episodes.
     *
     * @param anime the anime of the episodes.
     * @param episodes the list of episodes to enqueue.
     * @param autoStart whether to start the downloader after enqueuing the episodes.
     * @param alt whether to use the alternative downloader
     */
    fun downloadEpisodes(
        anime: Anime,
        episodes: List<Episode>,
        autoStart: Boolean = true,
        alt: Boolean = false,
        video: Video? = null,
    ) {
        val filteredEpisodes = getEpisodesToDownload(episodes)
        downloader.queueEpisodes(anime, filteredEpisodes, autoStart, alt, video)
    }

    /**
     * Tells the downloader to enqueue the given list of downloads at the start of the queue.
     *
     * @param downloads the list of downloads to enqueue.
     */
    fun addDownloadsToStartOfQueue(downloads: List<AnimeDownload>) {
        if (downloads.isEmpty()) return
        queueState.value.toMutableList().apply {
            addAll(0, downloads)
            reorderQueue(this)
        }
        // Only called from an active player session (the user is
        // watching this episode now), so this is a user-explicit start
        // and clears any user pause like the queue-screen resume.
        if (!AnimeDownloadJob.isRunning(context)) startDownloads()
    }

    /**
     * Builds the page list of a downloaded episode.
     *
     * @param source the source of the episode.
     * @param anime the anime of the episode.
     * @param episode the downloaded episode.
     * @return an observable containing the list of pages from the episode.
     */
    fun buildVideo(source: AnimeSource, anime: Anime, episode: Episode): Video {
        val episodeDir =
            provider.findEpisodeDir(episode.name, episode.scanlator, anime.title, source)
        val files = episodeDir?.listFiles().orEmpty()
            .filter { "video" in it.type.orEmpty() }

        if (files.isEmpty()) {
            throw Exception(context.stringResource(AYMR.strings.video_list_empty_error))
        }

        val file = files[0]

        return Video(
            videoUrl = file.uri.toString(),
            videoTitle = "download: " + file.uri.toString(),
            initialized = true,
        ).apply { status = Video.State.READY }
    }

    /**
     * Returns true if the episode is downloaded.
     *
     * @param episodeName the name of the episode to query.
     * @param episodeScanlator scanlator of the episode to query
     * @param animeTitle the title of the anime to query.
     * @param sourceId the id of the source of the episode.
     * @param skipCache whether to skip the directory cache and check in the filesystem.
     */
    fun isEpisodeDownloaded(
        episodeName: String,
        episodeScanlator: String?,
        animeTitle: String,
        sourceId: Long,
        skipCache: Boolean = false,
    ): Boolean {
        return cache.isEpisodeDownloaded(
            episodeName,
            episodeScanlator,
            animeTitle,
            sourceId,
            skipCache,
        )
    }

    /**
     * Returns the amount of downloaded episodes.
     */
    fun getDownloadCount(): Int {
        return cache.getTotalDownloadCount()
    }

    /**
     * Returns the amount of downloaded/local episodes for an anime.
     *
     * @param anime the anime to check.
     */
    fun getDownloadCount(anime: Anime): Int {
        return if (anime.source == LocalAnimeSource.ID) {
            LocalAnimeSourceFileSystem(storageManager).getFilesInAnimeDirectory(anime.url)
                .count { ArchiveAnime.isSupported(it) }
        } else {
            cache.getDownloadCount(anime)
        }
    }

    /**
     * Returns the size of downloaded episodes.
     */
    fun getDownloadSize(): Long {
        return cache.getTotalDownloadSize()
    }

    /**
     * Returns the size of downloaded/local episodes for an anime.
     *
     * @param anime the anime to check.
     */
    fun getDownloadSize(anime: Anime): Long {
        return if (anime.source == LocalAnimeSource.ID) {
            LocalAnimeSourceFileSystem(storageManager).getAnimeDirectory(anime.url)
                ?.size() ?: 0L
        } else {
            cache.getDownloadSize(anime)
        }
    }

    fun cancelQueuedDownloads(downloads: List<AnimeDownload>) {
        removeFromDownloadQueue(downloads.map { it.episode })
    }

    /**
     * Deletes the directories of a list of downloaded episodes.
     *
     * @param episodes the list of episodes to delete.
     * @param anime the anime of the episodes.
     * @param source the source of the episodes.
     */
    fun deleteEpisodes(episodes: List<Episode>, anime: Anime, source: AnimeSource) {
        launchIO {
            val filteredEpisodes = getEpisodesToDelete(episodes, anime)
            if (filteredEpisodes.isEmpty()) {
                return@launchIO
            }

            removeFromDownloadQueue(filteredEpisodes)
            val (animeDir, episodeDirs) = provider.findEpisodeDirs(
                filteredEpisodes,
                anime,
                source,
            )
            // Only drop the cache entries when the files are really
            // gone (see MangaDownloadManager.deleteChapters).
            val allDeleted = episodeDirs.all { it.delete() }
            if (allDeleted) {
                cache.removeEpisodes(filteredEpisodes, anime)
            }

            // Delete anime directory if empty
            if (animeDir?.listFiles()?.isEmpty() == true) {
                deleteAnime(anime, source, removeQueued = false)
            }
        }
    }

    /**
     * Deletes the directory of a downloaded anime.
     *
     * @param anime the anime to delete.
     * @param source the source of the anime.
     * @param removeQueued whether to also remove queued downloads.
     */
    fun deleteAnime(anime: Anime, source: AnimeSource, removeQueued: Boolean = true) {
        launchIO {
            if (removeQueued) {
                downloader.removeFromQueue(anime)
            }
            // The anime can have directories in several known
            // locations; delete every copy or the survivors
            // reappear at the next cache renew.
            val allDeleted = provider.findAnimeDirs(anime.title, source).all { it.delete() }
            if (allDeleted) {
                cache.removeAnime(anime)
            }
            // Delete source directories left empty, in every
            // known location
            val sourceDirs = provider.findSourceDirs(source)
            val emptySourceDirs = sourceDirs.filter { it.listFiles()?.isEmpty() == true }
            emptySourceDirs.forEach { it.delete() }
            if (sourceDirs.isNotEmpty() && emptySourceDirs.size == sourceDirs.size) {
                cache.removeSource(source)
            }
        }
    }

    /**
     * Deletes every downloaded episode and returns the bytes still on
     * disk afterwards, measured directly from the downloads folder.
     * The sweep removes every title directory under the downloads
     * root, including orphans whose anime left the library, and the
     * caller must only report success when the result is 0. The
     * downloads root is shared with manga downloads, so this sweep
     * runs after the manga one and its re-read is final.
     */
    suspend fun deleteAllDownloadsNow(): Long {
        return withIOContext {
            // Join the downloader first: a cancelled-but-still-
            // writing job must not drop a file after the sweep
            // re-reads the folder and reports success.
            downloader.stopAndJoin()
            // Empty the queue and its persisted store as well: with
            // entries left behind, a network-resume enqueued by the
            // worker's cancellation path would re-download everything
            // the sweep is about to delete once connectivity returns.
            downloader.clearQueue()
            val root = storageManager.getDownloadsDirectory()
            root?.listFiles()?.forEach { it.delete() }
            cache.invalidateCache()
            var remaining = root?.size() ?: 0L
            if (remaining > 0L) {
                // One more sweep for anything that landed late,
                // then the verdict is re-read from disk.
                root?.listFiles()?.forEach { it.delete() }
                cache.invalidateCache()
                remaining = root?.size() ?: 0L
            }
            remaining
        }
    }

    private fun removeFromDownloadQueue(episodes: List<Episode>) {
        val wasRunning = downloader.isRunning
        if (wasRunning) {
            downloader.pause()
        }

        downloader.removeFromQueue(episodes)

        if (wasRunning) {
            if (queueState.value.isEmpty()) {
                downloader.stop()
            } else if (queueState.value.isNotEmpty()) {
                downloader.start()
            }
        }
    }

    /**
     * Adds a list of episodes to be deleted later.
     *
     * @param episodes the list of episodes to delete.
     * @param anime the anime of the episodes.
     */
    suspend fun enqueueEpisodesToDelete(episodes: List<Episode>, anime: Anime) {
        pendingDeleter.addEpisodes(getEpisodesToDelete(episodes, anime), anime)
    }

    /**
     * Triggers the execution of the deletion of pending episodes.
     */
    fun deletePendingEpisodes() {
        val pendingEpisodes = pendingDeleter.getPendingEpisodes()
        for ((anime, episodes) in pendingEpisodes) {
            val source = sourceManager.get(anime.source) ?: continue
            deleteEpisodes(episodes, anime, source)
        }
    }

    /**
     * Renames source download folder
     *
     * @param oldSource the old source.
     * @param newSource the new source.
     */
    fun renameSource(oldSource: AnimeSource, newSource: AnimeSource) {
        val oldFolder = provider.findSourceDir(oldSource) ?: return
        val newName = provider.getSourceDirName(newSource)

        if (oldFolder.name == newName) return

        val capitalizationChanged = oldFolder.name.equals(newName, ignoreCase = true)
        if (capitalizationChanged) {
            val tempName = newName + AnimeDownloader.TMP_DIR_SUFFIX
            if (!oldFolder.renameTo(tempName)) {
                logcat(LogPriority.ERROR) { "Failed to rename source download folder: ${oldFolder.name}" }
                return
            }
        }

        if (!oldFolder.renameTo(newName)) {
            logcat(LogPriority.ERROR) { "Failed to rename source download folder: ${oldFolder.name}" }
        }
    }

    /**
     * Renames an already downloaded episode
     *
     * @param source the source of the anime.
     * @param anime the anime of the episode.
     * @param oldEpisode the existing episode with the old name.
     * @param newEpisode the target episode with the new name.
     */
    suspend fun renameEpisode(source: AnimeSource, anime: Anime, oldEpisode: Episode, newEpisode: Episode) {
        val oldNames = provider.getValidEpisodeDirNames(oldEpisode.name, oldEpisode.scanlator)
        val animeDir = provider.getAnimeDir(anime.title, source)

        // Assume there's only 1 version of the episode name formats present
        val oldFolder = oldNames.asSequence()
            .mapNotNull { animeDir.findFile(it) }
            .firstOrNull()

        val newName = provider.getEpisodeDirName(newEpisode.name, newEpisode.scanlator)

        if (oldFolder?.name == newName) return

        if (oldFolder?.renameTo(newName) == true) {
            cache.removeEpisode(oldEpisode, anime)
            cache.addEpisode(newName, animeDir, anime)
        } else {
            logcat(LogPriority.ERROR) { "Could not rename downloaded episode: ${oldNames.joinToString()}" }
        }
    }

    private suspend fun getEpisodesToDelete(episodes: List<Episode>, anime: Anime): List<Episode> {
        // Retrieve the categories that are set to exclude from being deleted on read
        val categoriesToExclude =
            downloadPreferences.removeExcludeAnimeCategories().get().map(String::toLong)

        val categoriesForAnime = getCategories.await(anime.id)
            .map { it.id }
            .ifEmpty { listOf(0) }
        val filteredCategoryAnime = if (categoriesForAnime.intersect(categoriesToExclude).isNotEmpty()) {
            episodes.filterNot { it.seen }
        } else {
            episodes
        }

        return if (!downloadPreferences.removeBookmarkedChapters().get()) {
            filteredCategoryAnime.filterNot { it.bookmark }
        } else {
            filteredCategoryAnime
        }
    }

    private fun getEpisodesToDownload(episodes: List<Episode>): List<Episode> {
        return if (!downloadPreferences.downloadFillermarkedItems().get()) {
            episodes.filterNot { it.fillermark }
        } else {
            episodes
        }
    }

    fun statusFlow(): Flow<AnimeDownload> = queueState
        .flatMapLatest { downloads ->
            downloads
                .map { download ->
                    download.statusFlow.drop(1).map { download }
                }
                .merge()
        }
        .onStart {
            emitAll(
                queueState.value.filter { download -> download.status == AnimeDownload.State.DOWNLOADING }
                    .asFlow(),
            )
        }

    fun progressFlow(): Flow<AnimeDownload> = queueState
        .flatMapLatest { downloads ->
            downloads
                .map { download ->
                    download.progressFlow.drop(1).map { download }
                }
                .merge()
        }
        .onStart {
            emitAll(
                queueState.value.filter { download -> download.status == AnimeDownload.State.DOWNLOADING }
                    .asFlow(),
            )
        }
}
