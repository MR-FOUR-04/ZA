package eu.kanade.tachiyomi.data.download.manga

import android.content.Context
import aniyomi.util.DataSaver
import aniyomi.util.DataSaver.Companion.getImage
import com.hippo.unifile.UniFile
import eu.kanade.domain.entries.manga.model.getComicInfo
import eu.kanade.domain.items.chapter.model.toSChapter
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.cache.ChapterCache
import eu.kanade.tachiyomi.data.download.manga.model.MangaDownload
import eu.kanade.tachiyomi.data.library.manga.MangaLibraryUpdateNotifier
import eu.kanade.tachiyomi.data.notification.NotificationHandler
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.UnmeteredSource
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.util.storage.DiskUtil
import eu.kanade.tachiyomi.util.storage.DiskUtil.NOMEDIA_FILE
import eu.kanade.tachiyomi.util.storage.saveTo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapMerge
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import logcat.LogPriority
import mihon.core.archive.ZipWriter
import nl.adaptivity.xmlutil.serialization.XML
import okhttp3.Response
import okio.Throttler
import okio.buffer
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.storage.extension
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.system.ImageUtil
import tachiyomi.core.common.util.system.logcat
import tachiyomi.core.metadata.comicinfo.COMIC_INFO_FILE
import tachiyomi.core.metadata.comicinfo.ComicInfo
import tachiyomi.domain.category.manga.interactor.GetMangaCategories
import tachiyomi.domain.download.AdaptiveDownloadPolicy
import tachiyomi.domain.download.DownloadSpeedTracker
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.items.chapter.model.Chapter
import tachiyomi.domain.source.manga.service.MangaSourceManager
import tachiyomi.domain.track.manga.interactor.GetMangaTracks
import tachiyomi.i18n.MR
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.i18n.aniyomi.download_insufficient_space
import tachiyomi.i18n.aniyomi.download_queue_size_warning
import tachiyomi.i18n.download_notifier_split_page_not_found
import tachiyomi.i18n.download_notifier_unknown_error
import tachiyomi.i18n.page_list_empty_error
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File
import java.io.IOException
import java.util.Locale

/**
 * This class is the one in charge of downloading chapters.
 *
 * Its queue contains the list of chapters to download. In order to download them, the downloader
 * subscription must be running and the list of chapters must be sent to them by [downloadsRelay].
 *
 * The queue manipulation must be done in one thread (currently the main thread) to avoid unexpected
 * behavior, but it's safe to read it from multiple threads.
 */
class MangaDownloader(
    private val context: Context,
    private val provider: MangaDownloadProvider,
    private val cache: MangaDownloadCache,
    private val sourceManager: MangaSourceManager = Injekt.get(),
    private val chapterCache: ChapterCache = Injekt.get(),
    private val downloadPreferences: DownloadPreferences = Injekt.get(),
    private val xml: XML = Injekt.get(),
    private val getCategories: GetMangaCategories = Injekt.get(),
    private val getMangaTracks: GetMangaTracks = Injekt.get(),
    // SY -->
    private val sourcePreferences: SourcePreferences = Injekt.get(),
    // SY <--
) {

    /**
     * Store for persisting downloads across restarts.
     */
    private val store = MangaDownloadStore(context)

    /**
     * Queue where active downloads are kept.
     */
    private val _queueState = MutableStateFlow<List<MangaDownload>>(emptyList())
    val queueState = _queueState.asStateFlow()

    /**
     * Notifier for the downloader state and progress.
     */
    private val notifier by lazy { MangaDownloadNotifier(context) }

    /**
     * The throttler used to control the download speed.
     */
    private val throttler = Throttler()

    private val throttleLock = Any()
    private val sourceThrottleStates = mutableMapOf<Long, AdaptiveDownloadPolicy.SourceThrottleState>()
    private val speedTracker = DownloadSpeedTracker()
    private val _downloadSpeedBytesPerSec = MutableStateFlow(0L)
    val downloadSpeedBytesPerSec = _downloadSpeedBytesPerSec.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var downloaderJob: Job? = null

    /**
     * Whether the downloader is running.
     */
    val isRunning: Boolean
        get() = downloaderJob?.isActive ?: false

    /**
     * Whether the downloader is paused
     */
    @Volatile
    var isPaused: Boolean = false

    // Restore on the IO scope like the anime twin: store.restore()
    // does blocking DB reads per queued chapter, which must not
    // run inline on the main thread during startup.
    private val restoreJob: Job = scope.launch {
        try {
            addAllToQueue(store.restore())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Failed to restore download queue" }
        }
    }

    /**
     * Waits until the persisted queue has been restored. The download job
     * awaits this before starting, so a worker rescheduled after process
     * death cannot observe a still-empty queue and give up.
     */
    suspend fun awaitRestore() {
        restoreJob.join()
    }

    /**
     * Whether the user explicitly paused downloads. While set, the download
     * job must neither start downloads nor reschedule itself for network
     * return; only an explicit user start clears it. Internal transient
     * pauses (queue edits) do not set it.
     */
    val isUserPaused: Boolean
        get() = store.userPaused

    fun markUserPaused() {
        store.userPaused = true
    }

    fun clearUserPaused() {
        store.userPaused = false
    }

    /**
     * Starts the downloader. It doesn't do anything if it's already running or there isn't anything
     * to download.
     *
     * @return true if the downloader is started, false otherwise.
     */
    fun start(): Boolean {
        if (isRunning || queueState.value.isEmpty()) {
            return false
        }

        val pending = queueState.value.filter { it.status != MangaDownload.State.DOWNLOADED }
        pending.forEach { if (it.status != MangaDownload.State.QUEUE) it.status = MangaDownload.State.QUEUE }

        isPaused = false

        launchDownloaderJob()

        return pending.isNotEmpty()
    }

    /**
     * Stops the downloader.
     */
    fun stop(reason: String? = null) {
        cancelDownloaderJob()
        queueState.value
            .filter { it.status == MangaDownload.State.DOWNLOADING }
            .forEach { it.status = MangaDownload.State.ERROR }

        if (reason != null) {
            // Network-loss stop: the unique work is deliberately left alone.
            // The download job observes the stopped downloader and
            // reschedules itself for when connectivity returns; cancelling
            // the work here would strand the queue in ERROR state.
            notifier.onWarning(reason)
            // The worker is about to end and its foreground service with
            // it; do not leave the ongoing progress notification behind.
            notifier.dismissProgress()
            return
        }

        if (isPaused && queueState.value.isNotEmpty()) {
            notifier.onPaused()
        } else {
            notifier.onComplete()
        }

        isPaused = false
        speedTracker.reset()
        _downloadSpeedBytesPerSec.value = 0L

        MangaDownloadJob.stop(context)
    }

    /**
     * Stops the downloader because the hosting worker was stopped by the
     * system. Unlike [stop], this does not cancel the unique work, so
     * WorkManager can reschedule it and downloads resume afterwards.
     * Queue entries left in ERROR state are re-queued by [start].
     */
    fun stopForWorkerStop() {
        cancelDownloaderJob()
        speedTracker.reset()
        _downloadSpeedBytesPerSec.value = 0L
        queueState.value
            .filter { it.status == MangaDownload.State.DOWNLOADING }
            .forEach { it.status = MangaDownload.State.ERROR }
        // The worker and its foreground service are ending; progress is
        // re-posted when downloads resume.
        notifier.dismissProgress()
    }

    /**
     * Stops the downloader and waits until its job has fully
     * finished, so no in-flight write can land after the caller
     * starts deleting download files. Queue entries left in ERROR
     * state stay resumable by the user.
     */
    suspend fun stopAndJoin(reason: String? = null) {
        val job = downloaderJob
        stop(reason)
        job?.join()
    }

    /**
     * Pauses the downloader
     */
    fun pause() {
        cancelDownloaderJob()
        speedTracker.reset()
        _downloadSpeedBytesPerSec.value = 0L
        queueState.value
            .filter { it.status == MangaDownload.State.DOWNLOADING }
            .forEach { it.status = MangaDownload.State.QUEUE }
        isPaused = true
    }

    /**
     * Removes everything from the queue.
     */
    fun clearQueue() {
        cancelDownloaderJob()

        internalClearQueue()
        notifier.dismissProgress()
    }

    /**
     * Prepares the subscriptions to start downloading.
     */
    private fun launchDownloaderJob() {
        if (isRunning) return

        downloaderJob = scope.launch {
            val activeDownloadsFlow = queueState.transformLatest { queue ->
                while (true) {
                    val activeDownloads = queue.asSequence()
                        .filter {
                            it.status.value <= MangaDownload.State.DOWNLOADING.value
                        } // Ignore completed downloads, leave them in the queue
                        .groupBy { it.source }
                        .toList().take(5) // Concurrently download from 5 different sources
                        .map { (_, downloads) -> downloads.first() }
                    emit(activeDownloads)

                    if (activeDownloads.isEmpty()) break
                    // Suspend until a download enters the ERROR state
                    val activeDownloadsErroredFlow =
                        combine(activeDownloads.map(MangaDownload::statusFlow)) { states ->
                            states.contains(MangaDownload.State.ERROR)
                        }.filter { it }
                    activeDownloadsErroredFlow.first()
                }
            }.distinctUntilChanged()

            // Use supervisorScope to cancel child jobs when the downloader job is cancelled
            supervisorScope {
                val downloadJobs = mutableMapOf<MangaDownload, Job>()

                activeDownloadsFlow.collectLatest { activeDownloads ->
                    val downloadJobsToStop = downloadJobs.filter { it.key !in activeDownloads }
                    downloadJobsToStop.forEach { (download, job) ->
                        job.cancel()
                        downloadJobs.remove(download)
                    }

                    val downloadsToStart = activeDownloads.filter { it !in downloadJobs }
                    downloadsToStart.forEach { download ->
                        downloadJobs[download] = launchDownloadJob(download)
                    }
                }
            }
        }
    }

    private fun CoroutineScope.launchDownloadJob(download: MangaDownload) = launchIO {
        try {
            downloadChapter(download)

            // Remove successful download from queue
            if (download.status == MangaDownload.State.DOWNLOADED) {
                removeFromQueue(download)
            }
            if (areAllDownloadsFinished()) {
                stop()
            }
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            logcat(LogPriority.ERROR, e)
            notifier.onError(e.message)
            stop()
        }
    }

    /**
     * Destroys the downloader subscriptions.
     */
    private fun cancelDownloaderJob() {
        downloaderJob?.cancel()
        downloaderJob = null
    }

    /**
     * Creates a download object for every chapter and adds them to the downloads queue.
     *
     * @param manga the manga of the chapters to download.
     * @param chapters the list of chapters to download.
     * @param autoStart whether to start the downloader after enqueing the chapters.
     */
    fun queueChapters(manga: Manga, chapters: List<Chapter>, autoStart: Boolean) {
        if (chapters.isEmpty()) return

        val source = sourceManager.get(manga.source) as? HttpSource ?: return
        val wasEmpty = queueState.value.isEmpty()
        val chaptersToQueue = chapters.asSequence()
            // Filter out those already downloaded.
            .filter { provider.findChapterDir(it.name, it.scanlator, manga.title, source) == null }
            // Add chapters to queue from the start.
            .sortedByDescending { it.sourceOrder }
            // Filter out those already enqueued.
            .filter { chapter -> queueState.value.none { it.chapter.id == chapter.id } }
            // Create a download for each one.
            .map { MangaDownload(source, manga, it) }
            .toList()

        if (chaptersToQueue.isNotEmpty()) {
            addAllToQueue(chaptersToQueue)

            // Start downloader if needed
            if (autoStart && wasEmpty) {
                val queuedDownloads = queueState.value.count { it: MangaDownload -> it.source !is UnmeteredSource }
                val maxDownloadsFromSource = queueState.value
                    .groupBy { it.source }
                    .filterKeys { it !is UnmeteredSource }
                    .maxOfOrNull { it.value.size }
                    ?: 0
                if (
                    queuedDownloads > DOWNLOADS_QUEUED_WARNING_THRESHOLD ||
                    maxDownloadsFromSource > CHAPTERS_PER_SOURCE_QUEUE_WARNING_THRESHOLD
                ) {
                    notifier.onWarning(
                        context.stringResource(AYMR.strings.download_queue_size_warning),
                        WARNING_NOTIF_TIMEOUT_MS,
                        NotificationHandler.openUrl(context, MangaLibraryUpdateNotifier.HELP_WARNING_URL),
                    )
                }
                // Explicitly queueing into an empty queue is a user start;
                // a stale user pause must not block these downloads.
                clearUserPaused()
                MangaDownloadJob.start(context)
            }
        }
    }

    /**
     * Downloads a chapter.
     *
     * @param download the chapter to be downloaded.
     */
    private suspend fun downloadChapter(download: MangaDownload) {
        val mangaDir = provider.getMangaDir(download.manga.title, download.source)

        val availSpace = DiskUtil.getAvailableStorageSpace(mangaDir)
        if (availSpace != -1L && availSpace < MIN_DISK_SPACE) {
            download.status = MangaDownload.State.ERROR
            notifier.onError(
                context.stringResource(AYMR.strings.download_insufficient_space),
                download.chapter.name,
                download.manga.title,
                download.manga.id,
            )
            return
        }

        val chapterDirname = provider.getChapterDirName(download.chapter.name, download.chapter.scanlator)
        val tmpDir = mangaDir.createDirectory(chapterDirname + TMP_DIR_SUFFIX)!!

        try {
            // If the page list already exists, start from the file
            val pageList = download.pages ?: run {
                // Otherwise, pull page list from network and add them to download object
                val pages = download.source.getPageList(download.chapter.toSChapter())

                if (pages.isEmpty()) {
                    throw Exception(context.stringResource(MR.strings.page_list_empty_error))
                }
                // Don't trust index from source
                val reIndexedPages = pages.mapIndexed { index, page ->
                    @Suppress("DEPRECATION")
                    Page(
                        index,
                        page.url,
                        page.imageUrl,
                        page.musicKey,
                    ).also { it.uri = page.uri }
                }
                download.pages = reIndexedPages
                reIndexedPages
            }

            val dataSaver = if (sourcePreferences.dataSaverDownloader().get()) {
                DataSaver(download.source, sourcePreferences)
            } else {
                DataSaver.NoOp
            }

            // Delete all temporary (unfinished) files
            tmpDir.listFiles()
                ?.filter { it.extension == "tmp" }
                ?.forEach { it.delete() }

            download.status = MangaDownload.State.DOWNLOADING

            // Start downloading images, consider we can have downloaded images already.
            // Adaptive concurrency starts at 4 parallel pages (up to 6 when healthy)
            // and automatically steps down if the source throttles.
            val pageConcurrency = currentSourceConcurrency(download.source.id)
            pageList.asFlow()
                .flatMapMerge(concurrency = pageConcurrency) { page ->
                    flow {
                        // Fetch image URL if necessary
                        if (page.imageUrl.isNullOrEmpty()) {
                            page.status = Page.State.LoadPage
                            try {
                                page.imageUrl = download.source.getImageUrl(page)
                            } catch (e: Throwable) {
                                page.status = Page.State.Error(e)
                            }
                        }

                        withIOContext { getOrDownloadImage(page, download, tmpDir, dataSaver) }
                        emit(page)
                    }.flowOn(Dispatchers.IO)
                }
                .collect {
                    // Do when page is downloaded.
                    notifier.onProgressChange(download)
                }

            // Do after download completes
            if (!isDownloadSuccessful(download, tmpDir)) {
                download.status = MangaDownload.State.ERROR
                return
            }

            createComicInfoFile(
                tmpDir,
                download.manga,
                download.chapter,
                download.source,
            )

            // Only rename the directory if it's downloaded
            val finalized = if (downloadPreferences.saveChaptersAsCBZ().get()) {
                archiveChapter(mangaDir, chapterDirname, tmpDir)
            } else {
                tmpDir.renameTo(chapterDirname)
            }
            if (!finalized) {
                // Keep the tmp directory so a later resume can finalize it
                // instead of reporting a download that is not on disk.
                download.status = MangaDownload.State.ERROR
                return
            }
            cache.addChapter(chapterDirname, mangaDir, download.manga)

            DiskUtil.createNoMediaFile(tmpDir, context)

            download.status = MangaDownload.State.DOWNLOADED
        } catch (error: Throwable) {
            if (error is CancellationException) throw error
            // If the page list threw, it will resume here
            logcat(LogPriority.ERROR, error)
            download.status = MangaDownload.State.ERROR
            notifier.onError(error.message, download.chapter.name, download.manga.title, download.manga.id)
        }
    }

    /**
     * Gets the image from the filesystem if it exists or downloads it otherwise.
     *
     * @param page the page to download.
     * @param download the download of the page.
     * @param tmpDir the temporary directory of the download.
     */
    private suspend fun getOrDownloadImage(
        page: Page,
        download: MangaDownload,
        tmpDir: UniFile,
        dataSaver: DataSaver,
    ) {
        // An empty image URL can never become a downloaded page.
        // Surface it as a page error (retryable, notified) instead
        // of leaving the page neither Ready nor Error, which failed
        // the whole chapter with no message at all.
        if (page.imageUrl.isNullOrEmpty()) {
            val error = IOException(
                context.stringResource(MR.strings.download_notifier_unknown_error),
            )
            page.progress = 0
            page.status = Page.State.Error(error)
            notifier.onError(error.message, download.chapter.name, download.manga.title, download.manga.id)
            return
        }

        val digitCount = (download.pages?.size ?: 0).toString().length.coerceAtLeast(3)
        val filename = "%0${digitCount}d".format(Locale.ENGLISH, page.index + 1)
        // A leftover .tmp file is a partial download; downloadImage resumes it.

        // Try to find the image file. A leftover ".tmp" partial also matches
        // the "$filename." prefix but is not a downloaded page; it is
        // handled by downloadImage instead.
        val imageFile = tmpDir.listFiles()?.firstOrNull {
            val name = it.name.orEmpty()
            // A zero-byte leftover (killed mid-write, storage full)
            // is not a downloaded page; counting it made the chapter
            // "complete" with a blank page offline.
            it.length() > 0 &&
                !name.endsWith(".tmp") &&
                (
                    name.startsWith("$filename.") ||
                        name.startsWith("${filename}__001")
                    )
        }

        try {
            // If the image is already downloaded, do nothing. Otherwise download from network
            val file = when {
                imageFile != null -> imageFile

                chapterCache.isImageInCache(page.imageUrl!!) -> copyImageFromCache(
                    chapterCache.getImageFile(page.imageUrl!!),
                    tmpDir,
                    filename,
                )

                else -> downloadImage(page, download.source, tmpDir, filename, dataSaver)
            }

            // When the page is ready, set page path, progress (just in case) and status
            splitTallImageIfNeeded(page, tmpDir)
            page.uri = file.uri
            page.progress = 100
            page.status = Page.State.Ready
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            // Mark this page as error and allow to download the remaining
            page.progress = 0
            page.status = Page.State.Error(e)
            notifier.onError(e.message, download.chapter.name, download.manga.title, download.manga.id)
        }
    }

    /**
     * Downloads the image from network to a file in tmpDir.
     *
     * @param page the page to download.
     * @param source the source of the page.
     * @param tmpDir the temporary directory of the download.
     * @param filename the filename of the image.
     */
    private suspend fun downloadImage(
        page: Page,
        source: HttpSource,
        tmpDir: UniFile,
        filename: String,
        dataSaver: DataSaver,
    ): UniFile {
        page.status = Page.State.DownloadImage
        page.progress = 0
        var firstAttempt = true
        return flow {
            val backoffWaitMs = remainingSourceBackoffMs(source.id)
            if (backoffWaitMs > 0L) {
                delay(backoffWaitMs)
            }
            if (firstAttempt) {
                // Drop partials left by earlier runs: the image URL may have
                // changed since, so range-resuming them could splice two
                // different images into one corrupt page. Retries within
                // this run resume their own partials below.
                tmpDir.findFile("$filename.tmp")?.delete()
                firstAttempt = false
            }
            var file = tmpDir.findFile("$filename.tmp") ?: tmpDir.createFile("$filename.tmp")!!
            // Resume only reasonably sized partials; anything larger restarts cleanly.
            var existingSize = file.length()
            if (existingSize > MAX_RESUME_SIZE) {
                file.delete()
                // Recreate the handle: opening an output stream on a
                // deleted SAF document would fail this attempt.
                file = tmpDir.createFile("$filename.tmp")!!
                existingSize = 0L
            }
            val existingBytes = if (existingSize > 0) {
                file.openInputStream()?.use { it.readBytes() } ?: ByteArray(0)
            } else {
                ByteArray(0)
            }
            if (existingBytes.size.toLong() != existingSize) {
                existingSize = 0L
            }
            val response = try {
                source.getImage(page, dataSaver, existingSize)
            } catch (e: HttpException) {
                if (e.code == 416) {
                    // Partial file is beyond the resource size; restart from scratch.
                    file.delete()
                }
                throw e
            }
            try {
                if (response.code == 206 && existingSize > 0) {
                    // Only splice the partial onto a range that starts
                    // exactly where it ends; anything else would corrupt
                    // the page. Dropping the partial makes the retry
                    // below restart the page from scratch.
                    val rangeStart = response.header("Content-Range")
                        ?.substringAfter("bytes ", "")
                        ?.substringBefore("-")
                        ?.toLongOrNull()
                    if (rangeStart != existingSize) {
                        file.delete()
                        throw IOException()
                    }
                }
                throttler.apply {
                    bytesPerSecond(downloadPreferences.downloadSpeedLimit().get().toLong() * 1024)
                }
                val throttledSource = throttler.source(response.body.source()).buffer()
                file.openOutputStream().use { output ->
                    if (response.code == 206 && existingSize > 0) {
                        output.write(existingBytes)
                    }
                    throttledSource.saveTo(output)
                }
                throttledSource.close()
                val writtenBytes = (file.length() - existingSize).coerceAtLeast(0L)
                if (writtenBytes > 0L) {
                    val now = System.currentTimeMillis()
                    speedTracker.recordBytes(writtenBytes, now)
                    _downloadSpeedBytesPerSec.value = speedTracker.bytesPerSecond(now)
                }
                if (file.length() == 0L) {
                    // Empty body (truncated transfer, dead CDN):
                    // fail so the retry runs instead of finalizing a
                    // blank page as downloaded.
                    file.delete()
                    throw IOException()
                }
                val contentType = response.body.contentType()
                if (contentType != null && contentType.type != "image" &&
                    ImageUtil.findImageType { file.openInputStream() } == null
                ) {
                    // A 200 HTML/JSON error or challenge page saved
                    // as ".jpg" is a corrupt page, not a download.
                    // Real images served with a wrong content type
                    // still pass via the magic-byte check.
                    file.delete()
                    throw IOException()
                }
                recordSourceSuccess(source.id)
                val extension = getImageExtension(response, file)
                if (!file.renameTo("$filename.$extension")) {
                    // The page is not finalized under its real name; fail so
                    // the retry below runs instead of counting a ".tmp"
                    // partial as a downloaded page.
                    throw IOException()
                }
            } catch (e: Exception) {
                response.close()
                // Keep the partial file so the retry can resume it.
                throw e
            }
            emit(file)
        }
            // Retry 3 times with adaptive per-source backoff (honoring HTTP 429/503 Retry-After).
            .retryWhen { cause, attempt ->
                val httpCode = (cause as? HttpException)?.code
                val retryAfter = (cause as? HttpException)?.retryAfterSeconds
                val waitMs = recordSourceFailure(source.id, httpCode, retryAfter)
                if (attempt < 3) {
                    delay(maxOf(waitMs, (2L shl attempt.toInt()) * 1000))
                    true
                } else {
                    false
                }
            }
            .flowOn(Dispatchers.IO)
            .first()
    }

    private fun currentSourceConcurrency(sourceId: Long): Int = synchronized(throttleLock) {
        sourceThrottleStates[sourceId]?.concurrency ?: AdaptiveDownloadPolicy.DEFAULT_PAGE_CONCURRENCY
    }

    private fun remainingSourceBackoffMs(sourceId: Long): Long = synchronized(throttleLock) {
        val state = sourceThrottleStates[sourceId] ?: return 0L
        AdaptiveDownloadPolicy.remainingBackoffMs(state, System.currentTimeMillis())
    }

    private fun recordSourceSuccess(sourceId: Long) = synchronized(throttleLock) {
        val current = sourceThrottleStates[sourceId] ?: AdaptiveDownloadPolicy.SourceThrottleState()
        sourceThrottleStates[sourceId] = AdaptiveDownloadPolicy.onSuccess(current)
    }

    private fun recordSourceFailure(sourceId: Long, httpCode: Int?, retryAfterSeconds: Long?): Long {
        return synchronized(throttleLock) {
            val now = System.currentTimeMillis()
            val current = sourceThrottleStates[sourceId] ?: AdaptiveDownloadPolicy.SourceThrottleState()
            val updated = AdaptiveDownloadPolicy.onFailure(current, httpCode, retryAfterSeconds, now)
            sourceThrottleStates[sourceId] = updated
            AdaptiveDownloadPolicy.remainingBackoffMs(updated, now)
        }
    }

    /**
     * Copies the image from cache to file in tmpDir.
     *
     * @param cacheFile the file from cache.
     * @param tmpDir the temporary directory of the download.
     * @param filename the filename of the image.
     */
    private fun copyImageFromCache(cacheFile: File, tmpDir: UniFile, filename: String): UniFile {
        val tmpFile = tmpDir.createFile("$filename.tmp")!!
        cacheFile.inputStream().use { input ->
            tmpFile.openOutputStream().use { output ->
                input.copyTo(output)
            }
        }
        // Unknown magic bytes still finalize under a fallback
        // extension: returning the ".tmp" file marked the page
        // Ready while isDownloadSuccessful excluded it, so the
        // chapter failed every attempt forever. A failed rename is
        // a real error and must surface as one.
        val extension = ImageUtil.findImageType(cacheFile.inputStream())?.extension ?: "jpg"
        if (!tmpFile.renameTo("$filename.$extension")) {
            tmpFile.delete()
            throw IOException()
        }
        cacheFile.delete()
        return tmpFile
    }

    /**
     * Returns the extension of the downloaded image from the network response, or if it's null,
     * analyze the file. If everything fails, assume it's a jpg.
     *
     * @param response the network response of the image.
     * @param file the file where the image is already downloaded.
     */
    private fun getImageExtension(response: Response, file: UniFile): String {
        val mime = response.body.contentType()?.run { if (type == "image") "image/$subtype" else null }
        return ImageUtil.getExtensionFromMimeType(mime) { file.openInputStream() }
    }

    private fun splitTallImageIfNeeded(page: Page, tmpDir: UniFile) {
        if (!downloadPreferences.splitTallImages().get()) return

        try {
            val filenamePrefix = "%03d".format(Locale.ENGLISH, page.index + 1)
            val imageFile = tmpDir.listFiles()?.firstOrNull { it.name.orEmpty().startsWith(filenamePrefix) }
                ?: error(context.stringResource(MR.strings.download_notifier_split_page_not_found, page.index + 1))

            // If the original page was previously split, then skip
            if (imageFile.name.orEmpty().startsWith("${filenamePrefix}__")) return

            ImageUtil.splitTallImage(tmpDir, imageFile, filenamePrefix)
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Failed to split downloaded image" }
        }
    }

    /**
     * Checks if the download was successful.
     *
     * @param download the download to check.
     * @param tmpDir the directory where the download is currently stored.
     */
    private fun isDownloadSuccessful(
        download: MangaDownload,
        tmpDir: UniFile,
    ): Boolean {
        // Page list hasn't been initialized
        val downloadPageCount = download.pages?.size ?: return false
        // Ensure that all pages have been downloaded
        if (download.downloadedImages != downloadPageCount) {
            return false
        }
        // Ensure that the chapter folder has all the pages
        val downloadedImagesCount = tmpDir.listFiles().orEmpty().count {
            if (it.length() == 0L) return@count false
            val fileName = it.name.orEmpty()
            when {
                fileName in listOf(COMIC_INFO_FILE, NOMEDIA_FILE) -> false

                fileName.endsWith(".tmp") -> false

                // Only count the first split page and not the others
                fileName.contains("__") && !fileName.endsWith("__001.jpg") -> false

                else -> true
            }
        }
        return downloadedImagesCount == downloadPageCount
    }

    /**
     * Archive the chapter pages as a CBZ.
     */
    private fun archiveChapter(
        mangaDir: UniFile,
        dirname: String,
        tmpDir: UniFile,
    ): Boolean {
        val zip = mangaDir.createFile("$dirname.cbz$TMP_DIR_SUFFIX")!!
        ZipWriter(context, zip).use { writer ->
            tmpDir.listFiles()?.forEach { file ->
                writer.write(file)
            }
        }
        if (!zip.renameTo("$dirname.cbz")) {
            // Keep the tmp directory intact so a later resume can retry
            // archiving instead of losing the downloaded pages.
            zip.delete()
            return false
        }
        tmpDir.delete()
        return true
    }

    /**
     * Creates a ComicInfo.xml file inside the given directory.
     */
    private suspend fun createComicInfoFile(
        dir: UniFile,
        manga: Manga,
        chapter: Chapter,
        source: HttpSource,
    ) {
        val categories = getCategories.await(manga.id).map { it.name.trim() }.takeUnless { it.isEmpty() }
        val urls = getMangaTracks.await(manga.id)
            .mapNotNull { track ->
                track.remoteUrl.takeUnless { url -> url.isBlank() }?.trim()
            }
            .plus(source.getChapterUrl(chapter.toSChapter()).trim())
            .distinct()

        val comicInfo = getComicInfo(
            manga,
            chapter,
            urls,
            categories,
            source.name,
        )

        // Remove the old file
        dir.findFile(COMIC_INFO_FILE)?.delete()
        dir.createFile(COMIC_INFO_FILE)!!.openOutputStream().use {
            val comicInfoString = xml.encodeToString(ComicInfo.serializer(), comicInfo)
            it.write(comicInfoString.toByteArray())
        }
    }

    /**
     * Returns true if all the queued downloads are in DOWNLOADED or ERROR state.
     */
    private fun areAllDownloadsFinished(): Boolean {
        return queueState.value.none { it.status.value <= MangaDownload.State.DOWNLOADING.value }
    }

    private fun addAllToQueue(downloads: List<MangaDownload>) {
        _queueState.update { queue ->
            // Dedupe here, at add time, against the queue as it stands
            // now: queueing filters against a snapshot taken before the
            // async restore lands, so without this a chapter queued
            // during the restore window would be added twice (two jobs
            // writing the same tmp directory) once the restore merges.
            val queuedIds = queue.map { it.chapter.id }.toSet()
            val fresh = downloads
                .filter { it.chapter.id !in queuedIds }
                .distinctBy { it.chapter.id }
            fresh.forEach { download ->
                download.status = MangaDownload.State.QUEUE
            }
            store.addAll(fresh)
            queue + fresh
        }
    }

    private fun removeFromQueue(download: MangaDownload) {
        _queueState.update {
            store.remove(download)
            if (download.status == MangaDownload.State.DOWNLOADING || download.status == MangaDownload.State.QUEUE) {
                download.status = MangaDownload.State.NOT_DOWNLOADED
            }
            it - download
        }
    }

    private inline fun removeFromQueueIf(predicate: (MangaDownload) -> Boolean) {
        _queueState.update { queue ->
            val downloads = queue.filter { predicate(it) }
            store.removeAll(downloads)
            downloads.forEach { download ->
                if (download.status == MangaDownload.State.DOWNLOADING ||
                    download.status == MangaDownload.State.QUEUE
                ) {
                    download.status = MangaDownload.State.NOT_DOWNLOADED
                }
            }
            queue - downloads
        }
    }

    fun removeFromQueue(chapters: List<Chapter>) {
        val chapterIds = chapters.map { it.id }
        removeFromQueueIf { it.chapter.id in chapterIds }
    }

    fun removeFromQueue(manga: Manga) {
        removeFromQueueIf { it.manga.id == manga.id }
    }

    private fun internalClearQueue() {
        _queueState.update {
            it.forEach { download ->
                if (download.status == MangaDownload.State.DOWNLOADING ||
                    download.status == MangaDownload.State.QUEUE
                ) {
                    download.status = MangaDownload.State.NOT_DOWNLOADED
                }
            }
            store.clear()
            emptyList()
        }
    }

    fun updateQueue(downloads: List<MangaDownload>) {
        val wasRunning = isRunning

        if (downloads.isEmpty()) {
            clearQueue()
            stop()
            return
        }

        pause()
        internalClearQueue()
        addAllToQueue(downloads)

        if (wasRunning) {
            start()
        }
    }

    companion object {
        private const val MAX_RESUME_SIZE = 64L * 1024 * 1024

        const val TMP_DIR_SUFFIX = "_tmp"
        const val WARNING_NOTIF_TIMEOUT_MS = 30_000L
        const val CHAPTERS_PER_SOURCE_QUEUE_WARNING_THRESHOLD = 15
        private const val DOWNLOADS_QUEUED_WARNING_THRESHOLD = 30
    }
}

// Arbitrary minimum required space to start a download: 200 MB
private const val MIN_DISK_SPACE = 200L * 1024 * 1024
