package eu.kanade.tachiyomi.ui.reader.translate

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.backend.VerseAuthManager
import eu.kanade.tachiyomi.data.backend.VerseAuthState
import eu.kanade.tachiyomi.data.download.manga.MangaDownloadManager
import eu.kanade.tachiyomi.data.download.manga.MangaDownloadProvider
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.ui.reader.loader.ChapterLoader
import eu.kanade.tachiyomi.ui.reader.loader.PageLoader
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.util.system.notificationBuilder
import eu.kanade.tachiyomi.util.system.workManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import logcat.LogPriority
import okio.Buffer
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.system.ImageUtil
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.ai.VerseTranslateBubble
import tachiyomi.domain.entries.manga.interactor.GetManga
import tachiyomi.domain.items.chapter.interactor.GetChapter
import tachiyomi.domain.source.manga.service.MangaSourceManager
import tachiyomi.domain.work.AdultPolicy
import tachiyomi.i18n.MR
import tachiyomi.i18n.verse_translate_notification_title
import tachiyomi.i18n.verse_translate_waiting_limit_short
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File
import java.io.IOException
import java.util.Collections
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Persistent multi-chapter translation queue.
 *
 * Jobs survive reader exit and process death (JSON snapshot in filesDir;
 * RUNNING jobs resume as QUEUED, WAITING_LIMIT jobs resume at the daily
 * reset via [TranslateResumeWorker], WAITING_AUTH jobs resume on
 * sign-in). Chapters are fetched through the reader's own [ChapterLoader]
 * path, so downloaded and local chapters translate exactly like online
 * ones and page identity matches the reader. One job at a time,
 * [PAGE_CONCURRENCY] pages in parallel; the shared DI
 * [ReaderTranslateManager] owns the bubble cache.
 *
 * Daily quota is 50 chapters/day per user per device: hitting it parks
 * the job in WAITING_LIMIT
 * (never FAILED, never DONE) and the engine stops its foreground service
 * until the reset wake-up. SIGN_IN parks in WAITING_AUTH the same way.
 * Partial failures end PARTIAL with the failed page indices recorded, so
 * [retryFailed] redoes only those pages. A foreground service + progress
 * notification guard runnable work; if the system denies the foreground
 * start the queue still runs in-app ([foregroundServiceFailed]).
 */
class TranslateQueueManager(
    private val appContext: Context,
    /** Shared page translator/cache (same instance the reader uses). */
    val translator: ReaderTranslateManager,
) {

    private val sourceManager: MangaSourceManager by lazy { Injekt.get() }
    private val getChapter: GetChapter by lazy { Injekt.get() }
    private val getManga: GetManga by lazy { Injekt.get() }
    private val downloadManager: MangaDownloadManager by lazy { Injekt.get() }
    private val downloadProvider: MangaDownloadProvider by lazy { Injekt.get() }
    private val authManager: VerseAuthManager by lazy { Injekt.get() }
    private val sourcePreferences: SourcePreferences by lazy { Injekt.get() }

    /** Explicit job clears only at ALL; mature/unknown always clear. */
    private fun adultClearance(job: TranslateJob): Boolean =
        !job.isAdult || sourcePreferences.animeNsfwVisible()

    private val storeFile = File(appContext.filesDir, "translate-queue.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Snapshot writes are serialized on one IO thread, latest-wins, so a
    // mutation on the UI thread never blocks on file IO and an older
    // snapshot can never overwrite a newer one.
    private val persistScope = CoroutineScope(
        SupervisorJob() +
            Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "translate-queue-persist").apply { isDaemon = true }
            }.asCoroutineDispatcher(),
    )
    private val pendingSnapshot = AtomicReference<TranslateQueueSnapshot?>(null)
    private val lock = Any()

    private val _snapshot = MutableStateFlow(loadSnapshot())
    val snapshot: StateFlow<TranslateQueueSnapshot> = _snapshot.asStateFlow()

    val jobs: List<TranslateJob> get() = _snapshot.value.jobs
    val registry: List<TranslatedChapterRecord> get() = _snapshot.value.registry

    private var engineJob: Job? = null

    @Volatile
    private var currentJobId: String? = null

    @Volatile
    private var cancelRequestedId: String? = null

    /**
     * True when the last foreground-service start was denied (e.g.
     * background-start restrictions). The queue keeps running in-app;
     * UI can surface that background progress is not guaranteed.
     */
    @Volatile
    var foregroundServiceFailed: Boolean = false
        private set

    init {
        // Recover interrupted work: a job that was RUNNING when the
        // process died goes back to QUEUED (cached pages are skipped, no
        // re-charge); a WAITING_LIMIT job whose reset already passed
        // goes back to QUEUED with its resume time cleared.
        mutate { snap ->
            snap.copy(
                jobs = pruneTerminal(
                    snap.jobs.map { job ->
                        when (job.state) {
                            TranslateJobState.RUNNING ->
                                job.copy(state = TranslateJobState.QUEUED, updatedAt = now())

                            TranslateJobState.WAITING_LIMIT ->
                                if (job.resumeAtMs <= now()) {
                                    job.copy(
                                        state = TranslateJobState.QUEUED,
                                        resumeAtMs = 0L,
                                        updatedAt = now(),
                                    )
                                } else {
                                    job
                                }

                            else -> job
                        }
                    },
                ),
            )
        }
        observeAuth()
        observeAdultTier()
        ensureEngine()
    }

    // ------------------------------------------------------------------ API

    /**
     * Enqueues chapters; returns how many were newly added. At most
     * [MAX_BATCH] fresh chapters are accepted per batch (the UI already
     * prevents selecting more; this is belt-and-braces). Chapters already
     * active, PARTIAL, DONE or in the registry are skipped; FAILED and
     * CANCELLED chapters may be enqueued again.
     */
    fun enqueue(newJobs: List<TranslateJob>): Int {
        // Explicit hentai below ALL never enqueues. Mature/unknown
        // jobs pass; explicit jobs enqueued at ALL park in
        // WAITING_ADULT if the tier later drops.
        val accepted = newJobs.filter { adultClearance(it) }
        var added = 0
        mutate { snap ->
            val known = snap.jobs
                .filter {
                    it.isActive ||
                        it.state == TranslateJobState.DONE ||
                        it.state == TranslateJobState.PARTIAL
                }
                .map { it.registryKey() }.toMutableSet()
            known += snap.registry.map { it.registryKey }
            val fresh = accepted.filter { known.add(it.registryKey()) }.take(MAX_BATCH)
            added = fresh.size
            snap.copy(jobs = snap.jobs + fresh)
        }
        if (added > 0) ensureEngine()
        return added
    }

    fun cancel(jobId: String) {
        val job = jobs.firstOrNull { it.id == jobId } ?: return
        if (!job.isActive) return
        val wasCurrent = currentJobId == jobId
        if (wasCurrent) {
            cancelRequestedId = jobId
            engineJob?.cancel()
        }
        mutate { snap ->
            snap.copy(
                jobs = pruneTerminal(
                    snap.jobs.map {
                        if (it.id == jobId && it.isActive) {
                            it.copy(
                                state = TranslateJobState.CANCELLED,
                                resumeAtMs = 0L,
                                retryOnlyFailed = false,
                                updatedAt = now(),
                                error = null,
                            )
                        } else {
                            it
                        }
                    },
                ),
            )
        }
        // Cancelling the running job cancels the engine; its finally
        // restarts for remaining work. Calling ensureEngine here while
        // it unwinds could start a second engine, so only kick an idle
        // engine (cancel of a non-current job never disturbs a run).
        if (!wasCurrent && engineJob?.isCompleted != false) ensureEngine()
    }

    /** Full re-run of a job (cached pages are skipped, no re-charge). */
    fun retry(jobId: String) {
        updateJob(jobId) {
            if (it.state == TranslateJobState.RUNNING) {
                it
            } else {
                it.copy(
                    state = TranslateJobState.QUEUED,
                    retryOnlyFailed = false,
                    failedPages = emptyList(),
                    resumeAtMs = 0L,
                    updatedAt = now(),
                    error = null,
                )
            }
        }
        ensureEngine()
    }

    /** Re-runs only the failed pages of a PARTIAL/FAILED job. */
    fun retryFailed(jobId: String) {
        var requeued = false
        updateJob(jobId) {
            if ((
                    it.state == TranslateJobState.PARTIAL ||
                        it.state == TranslateJobState.FAILED
                    ) &&
                it.failedPages.isNotEmpty()
            ) {
                requeued = true
                it.copy(
                    state = TranslateJobState.QUEUED,
                    retryOnlyFailed = true,
                    resumeAtMs = 0L,
                    updatedAt = now(),
                    error = null,
                )
            } else {
                it
            }
        }
        if (requeued) ensureEngine()
    }

    fun remove(jobId: String) {
        val wasCurrent = currentJobId == jobId
        if (wasCurrent) {
            cancelRequestedId = jobId
            engineJob?.cancel()
        }
        mutate { snap -> snap.copy(jobs = snap.jobs.filterNot { it.id == jobId }) }
        // Same single-engine rule as cancel(): the unwinding engine's
        // finally restarts it if work remains.
        if (!wasCurrent && engineJob?.isCompleted != false) ensureEngine()
    }

    /**
     * Deletes a translated chapter everywhere: registry row, terminal
     * jobs for it, its bubble-cache entries and any offline-rendered
     * files. Afterwards the chapter can be enqueued again.
     */
    fun deleteTranslated(record: TranslatedChapterRecord) {
        mutate { snap ->
            snap.copy(
                jobs = snap.jobs.filterNot {
                    it.isTerminal && it.registryKey() == record.registryKey
                },
                registry = snap.registry.filterNot { it.registryKey == record.registryKey },
            )
        }
        translator.deleteCacheKeys(record.pageCacheKeys)
        deleteLocalDir(record.localPath?.let { File(it) } ?: downloadedDir(record.registryKey))
    }

    /** Deletes the translated chapter and enqueues a fresh translation. */
    fun retranslate(record: TranslatedChapterRecord): Int {
        deleteTranslated(record)
        return enqueue(
            listOf(
                newJob(
                    mangaId = record.mangaId,
                    sourceId = record.sourceId,
                    workTitle = record.workTitle,
                    coverUrl = record.coverUrl,
                    chapterId = record.chapterId,
                    chapterName = record.chapterName,
                    chapterNumber = record.chapterNumber,
                    chapterUrl = record.chapterUrl,
                    targetLang = record.targetLang,
                    style = record.style,
                    sourceLang = null,
                    downloadOffline = record.downloaded,
                    isAdult = record.isAdult,
                    genres = record.genres,
                ),
            ),
        )
    }

    /** True when every cached page of [record] is still present. */
    fun recordCachePresent(record: TranslatedChapterRecord): Boolean =
        translator.hasCacheKeys(record.pageCacheKeys)

    /** Chapters rendered to local files, newest first. */
    fun downloadedRecords(): List<TranslatedChapterRecord> =
        registry.filter { it.downloaded }.sortedByDescending { it.translatedAt }

    /**
     * Deletes only the offline-rendered files of [record] and clears its
     * downloaded flags; the registry row and online bubble cache remain,
     * so the chapter still opens translated.
     */
    fun deleteDownloaded(record: TranslatedChapterRecord) {
        val current = registry.firstOrNull { it.registryKey == record.registryKey }
        val dir = when {
            current != null -> current.localPath?.let { File(it) }
                ?: downloadedDir(record.registryKey)

            else -> record.localPath?.let { File(it) } ?: downloadedDir(record.registryKey)
        }
        deleteLocalDir(dir)
        mutate { snap ->
            snap.copy(
                registry = snap.registry.map {
                    if (it.registryKey == record.registryKey) {
                        it.copy(downloaded = false, localPath = null, sizeBytes = 0L)
                    } else {
                        it
                    }
                },
            )
        }
    }

    /**
     * Wake-up entry point for [TranslateResumeWorker] (and any manual
     * resume): due WAITING_LIMIT jobs go back to QUEUED, then the engine
     * is kicked (or the next wake-up is scheduled if none are due yet).
     */
    fun onResumeWake() {
        mutate { snap ->
            snap.copy(
                jobs = snap.jobs.map { job ->
                    if (job.state == TranslateJobState.WAITING_LIMIT &&
                        job.resumeAtMs <= now()
                    ) {
                        job.copy(
                            state = TranslateJobState.QUEUED,
                            resumeAtMs = 0L,
                            updatedAt = now(),
                        )
                    } else {
                        job
                    }
                },
            )
        }
        ensureEngine()
    }

    /**
     * [onResumeWake] plus waiting until the engine fully drains (no
     * QUEUED/RUNNING work left; parked WAITING_LIMIT/WAITING_AUTH jobs
     * do not block). [TranslateResumeWorker] awaits this in the
     * foreground so a background wake-up reliably finishes the resumed
     * chapters instead of the process being reaped once doWork returns.
     * The engine's finally may start a successor engine for remaining
     * work, so loop until no live engine remains.
     */
    suspend fun onResumeWakeAndDrain() {
        onResumeWake()
        while (true) {
            val engine = synchronized(lock) { engineJob } ?: return
            if (engine.isCompleted) {
                // Give the finally/ensureEngine handoff a chance to
                // register a successor before declaring drained.
                ensureEngine()
                val successor = synchronized(lock) { engineJob }
                if (successor == null || successor === engine || successor.isCompleted) {
                    return
                }
            } else {
                engine.join()
            }
        }
    }

    fun jobsForWork(workKey: String): List<TranslateJob> =
        jobs.filter { it.workKey == workKey }

    fun registryForWork(workKey: String): List<TranslatedChapterRecord> =
        registry.filter { it.workKey == workKey }
            .sortedByDescending { it.chapterNumber }

    fun isTranslated(mangaId: Long, chapterId: Long, targetLang: String, style: String): Boolean {
        val key = TranslateLogic.registryKey(mangaId, chapterId, targetLang, style)
        return registry.any { it.registryKey == key }
    }

    /**
     * Total remaining pages across active jobs (queued, running and
     * parked), for a global ETA. Jobs whose page count is not known yet
     * are estimated from this work's translated chapters, else
     * [DEFAULT_PAGES_ESTIMATE].
     */
    fun activeRemainingPages(): Int =
        jobs.filter { it.isActive }.sumOf { estimatedRemainingPages(it) }

    private fun estimatedRemainingPages(job: TranslateJob): Int {
        if (job.pagesTotal > 0) return job.remainingPages
        val knownTotals = registry
            .filter { it.workKey == job.workKey && it.pagesTotal > 0 }
            .map { it.pagesTotal }
        val estimate = if (knownTotals.isEmpty()) {
            DEFAULT_PAGES_ESTIMATE
        } else {
            knownTotals.average().toInt().coerceAtLeast(1)
        }
        return (estimate - job.pagesDone).coerceAtLeast(0)
    }

    // --------------------------------------------------------------- engine

    private fun ensureEngine() {
        synchronized(lock) {
            // A cancelled engine is no longer isActive while it is still
            // unwinding; only its finally (which clears engineJob if it
            // still owns it, then calls ensureEngine) may start the next
            // engine. Checking isCompleted instead of isActive is what
            // keeps exactly one engine alive across cancel/remove.
            val current = engineJob
            if (current != null && !current.isCompleted) return
            engineJob = null
            // No engine is running, so any RUNNING job is an orphan from
            // a cancelled/dead engine and any due WAITING_LIMIT job can
            // run now.
            mutate { snap ->
                snap.copy(
                    jobs = snap.jobs.map { job ->
                        when {
                            job.state == TranslateJobState.RUNNING ->
                                job.copy(state = TranslateJobState.QUEUED, updatedAt = now())

                            job.state == TranslateJobState.WAITING_LIMIT &&
                                job.resumeAtMs <= now() ->
                                job.copy(
                                    state = TranslateJobState.QUEUED,
                                    resumeAtMs = 0L,
                                    updatedAt = now(),
                                )

                            else -> job
                        }
                    },
                )
            }
            if (jobs.any { it.state == TranslateJobState.QUEUED }) {
                startService()
                // LAZY + assign + start under the lock: the engine body
                // can never run (and clear/replace engineJob in its
                // finally) before its own Job is registered here.
                val newEngine = scope.launch(start = CoroutineStart.LAZY) { runEngine() }
                engineJob = newEngine
                newEngine.start()
            } else {
                // Nothing runnable: only parked jobs (or none). Parked
                // WAITING_LIMIT jobs get a delayed WorkManager wake-up;
                // WAITING_AUTH jobs resume from the auth observer. No
                // foreground service is held while parked/idle.
                scheduleResumeWorker()
                stopService()
            }
        }
    }

    private suspend fun runEngine() {
        val self = currentCoroutineContext()[Job]
        try {
            while (true) {
                // QUEUED jobs first; parked WAITING_LIMIT/WAITING_AUTH
                // jobs are skipped, never head-of-line blocking.
                val next = jobs
                    .filter { it.state == TranslateJobState.QUEUED }
                    .sortedBy { it.createdAt }
                    .firstOrNull()
                if (next == null) {
                    // No runnable work. If a parked job's reset has
                    // passed meanwhile, requeue it and keep going;
                    // otherwise schedule the wake-up, drop the
                    // foreground service and exit.
                    val due = jobs.any {
                        it.state == TranslateJobState.WAITING_LIMIT &&
                            it.resumeAtMs <= now()
                    }
                    if (due) {
                        onResumeWakeLocked()
                        continue
                    }
                    scheduleResumeWorker()
                    stopService()
                    break
                }
                processJob(next)
            }
        } catch (_: CancellationException) {
            // Cancel/remove of the current job; the finally restarts the
            // engine for any remaining work.
        } finally {
            currentJobId = null
            synchronized(lock) {
                // Only clear our own registration: a newer engine may
                // already have replaced us and must not be clobbered.
                if (engineJob === self) engineJob = null
            }
            ensureEngine()
        }
    }

    /** onResumeWake's requeue step without re-entering ensureEngine. */
    private fun onResumeWakeLocked() {
        mutate { snap ->
            snap.copy(
                jobs = snap.jobs.map { job ->
                    if (job.state == TranslateJobState.WAITING_LIMIT &&
                        job.resumeAtMs <= now()
                    ) {
                        job.copy(
                            state = TranslateJobState.QUEUED,
                            resumeAtMs = 0L,
                            updatedAt = now(),
                        )
                    } else {
                        job
                    }
                },
            )
        }
    }

    private fun observeAuth() {
        scope.launch {
            try {
                authManager.state.collect { state ->
                    if (state is VerseAuthState.SignedIn) {
                        var changed = false
                        mutate { snap ->
                            snap.copy(
                                jobs = snap.jobs.map { job ->
                                    if (job.state == TranslateJobState.WAITING_AUTH) {
                                        changed = true
                                        job.copy(
                                            state = TranslateJobState.QUEUED,
                                            resumeAtMs = 0L,
                                            updatedAt = now(),
                                        )
                                    } else {
                                        job
                                    }
                                },
                            )
                        }
                        if (changed) ensureEngine()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) {
                    "Translate queue auth observer stopped; WAITING_AUTH jobs " +
                        "will resume on next manual retry or app restart"
                }
            }
        }
    }

    /** Raising the tier to ALL resumes parked explicit jobs. */
    private fun observeAdultTier() {
        scope.launch {
            try {
                sourcePreferences.animeNsfwVisibleChanges().collect { visible ->
                    if (visible) {
                        var changed = false
                        mutate { snap ->
                            snap.copy(
                                jobs = snap.jobs.map { job ->
                                    if (job.state == TranslateJobState.WAITING_ADULT) {
                                        changed = true
                                        job.copy(
                                            state = TranslateJobState.QUEUED,
                                            resumeAtMs = 0L,
                                            updatedAt = now(),
                                        )
                                    } else {
                                        job
                                    }
                                },
                            )
                        }
                        if (changed) ensureEngine()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) {
                    "Translate queue tier observer stopped; WAITING_ADULT " +
                        "jobs will resume on next manual retry or app restart"
                }
            }
        }
    }

    private suspend fun processJob(job: TranslateJob) {
        currentJobId = job.id
        var started = false
        updateJob(job.id) {
            if (it.state == TranslateJobState.QUEUED) {
                started = true
                it.copy(state = TranslateJobState.RUNNING, updatedAt = now(), error = null)
            } else {
                it
            }
        }
        if (!started) {
            // Cancelled/removed between picking and starting.
            if (currentJobId == job.id) currentJobId = null
            return
        }
        if (!adultClearance(job)) {
            // Tier dropped after enqueue: park, never fail.
            finishJob(job.id, terminal = false) {
                it.copy(
                    state = TranslateJobState.WAITING_ADULT,
                    resumeAtMs = 0L,
                    updatedAt = now(),
                    error = null,
                )
            }
            if (currentJobId == job.id) currentJobId = null
            return
        }

        val doneCount = AtomicInteger(0)
        val failedPages = Collections.synchronizedSet(mutableSetOf<Int>())
        val cacheKeys = ConcurrentHashMap<Int, String>()
        job.pageCacheKeys.forEachIndexed { index, key ->
            if (key.isNotBlank()) cacheKeys[index] = key
        }
        val limitHit = AtomicBoolean(false)
        val limitResetAt = AtomicLong(0L)
        val authHit = AtomicBoolean(false)
        val adultHit = AtomicBoolean(false)
        val failure = AtomicReference<String?>(null)
        val offlineFailed = AtomicBoolean(false)
        var totalPages = 0

        try {
            val fetched = fetchPages(job)
            try {
                val pages = fetched.pages
                if (pages.isEmpty()) {
                    failJob(job.id, "no_pages")
                    return
                }
                totalPages = pages.size
                val failedSet = job.failedPages.toSet()
                val indices = if (job.retryOnlyFailed && failedSet.isNotEmpty()) {
                    pages.filter { it.index in failedSet }
                } else {
                    pages
                }
                if (indices.isEmpty()) {
                    failJob(job.id, "failed_pages_missing")
                    return
                }
                // Pages outside this run (retry-only-failed) are already
                // done; a full run recounts from zero as cached pages
                // succeed instantly.
                val initialDone = (pages.size - indices.size).coerceAtLeast(0)
                doneCount.set(initialDone)
                updateJobIfRunning(job.id) {
                    it.copy(pagesTotal = pages.size, pagesDone = initialDone, updatedAt = now())
                }
                translator.registerChapterTotal(chapterKeyOf(job), pages.size)
                updateNotification(jobs.firstOrNull { it.id == job.id } ?: job)

                val semaphore = Semaphore(PAGE_CONCURRENCY)
                coroutineScope {
                    indices.map { page ->
                        async {
                            semaphore.withPermit {
                                translatePage(
                                    job = job,
                                    page = page,
                                    totalPages = pages.size,
                                    doneCount = doneCount,
                                    failedPages = failedPages,
                                    cacheKeys = cacheKeys,
                                    limitHit = limitHit,
                                    limitResetAt = limitResetAt,
                                    authHit = authHit,
                                    adultHit = adultHit,
                                    failure = failure,
                                    offlineFailed = offlineFailed,
                                )
                            }
                        }
                    }.awaitAll()
                }

                val failed = synchronized(failedPages) { failedPages.sorted() }
                val keyList = pageCacheKeyList(cacheKeys, pages.size)
                when {
                    cancelRequestedId == job.id -> {
                        cancelRequestedId = null
                        finishJob(job.id) {
                            it.copy(
                                state = TranslateJobState.CANCELLED,
                                pagesDone = displayDone(job, doneCount, pages.size),
                                pagesTotal = pages.size,
                                failedPages = failed,
                                pageCacheKeys = keyList,
                                resumeAtMs = 0L,
                                updatedAt = now(),
                                error = null,
                            )
                        }
                    }

                    adultHit.get() -> {
                        // Tier dropped mid-job (or server gate):
                        // park in WAITING_ADULT, never fail.
                        finishJob(job.id, terminal = false) {
                            it.copy(
                                state = TranslateJobState.WAITING_ADULT,
                                pagesDone = displayDone(job, doneCount, pages.size),
                                pagesTotal = pages.size,
                                failedPages = failed,
                                pageCacheKeys = keyList,
                                resumeAtMs = 0L,
                                updatedAt = now(),
                                error = null,
                            )
                        }
                    }

                    authHit.get() -> {
                        // Park, never fail: sign-in resumes the job.
                        finishJob(job.id, terminal = false) {
                            it.copy(
                                state = TranslateJobState.WAITING_AUTH,
                                pagesDone = displayDone(job, doneCount, pages.size),
                                pagesTotal = pages.size,
                                failedPages = failed,
                                pageCacheKeys = keyList,
                                resumeAtMs = 0L,
                                updatedAt = now(),
                                error = null,
                            )
                        }
                    }

                    limitHit.get() -> {
                        // Park, never fail and never DONE: auto-resume
                        // after the daily reset. effectiveResetAt already
                        // fell back to a sane future time when the server
                        // sent none.
                        val resumeAt = TranslateLogic.effectiveResetAt(
                            limitResetAt.get(),
                            now(),
                        )
                        finishJob(job.id, terminal = false) {
                            it.copy(
                                state = TranslateJobState.WAITING_LIMIT,
                                pagesDone = displayDone(job, doneCount, pages.size),
                                pagesTotal = pages.size,
                                failedPages = failed,
                                pageCacheKeys = keyList,
                                resumeAtMs = resumeAt,
                                updatedAt = now(),
                                error = null,
                            )
                        }
                        jobs.firstOrNull { it.id == job.id }?.let { updateNotification(it) }
                    }

                    failed.isEmpty() -> {
                        completeJob(job, pages.size, keyList, offlineFailed.get())
                    }

                    failed.size < pages.size -> {
                        finishJob(job.id) {
                            it.copy(
                                state = TranslateJobState.PARTIAL,
                                pagesDone = pages.size - failed.size,
                                pagesTotal = pages.size,
                                failedPages = failed,
                                retryOnlyFailed = false,
                                pageCacheKeys = keyList,
                                resumeAtMs = 0L,
                                updatedAt = now(),
                                error = failure.get() ?: "unavailable",
                            )
                        }
                    }

                    else -> {
                        finishJob(job.id) {
                            it.copy(
                                state = TranslateJobState.FAILED,
                                pagesDone = 0,
                                pagesTotal = pages.size,
                                failedPages = failed,
                                retryOnlyFailed = false,
                                pageCacheKeys = keyList,
                                resumeAtMs = 0L,
                                updatedAt = now(),
                                error = failure.get() ?: "unavailable",
                            )
                        }
                    }
                }
            } finally {
                // Release the reader loader (archive readers, HTTP queue)
                // whatever the outcome was.
                runCatching { fetched.readerChapter.pageLoader?.recycle() }
                fetched.readerChapter.pageLoader = null
            }
        } catch (e: CancellationException) {
            if (cancelRequestedId == job.id) {
                cancelRequestedId = null
                finishJob(job.id) {
                    it.copy(
                        state = TranslateJobState.CANCELLED,
                        pagesDone = if (totalPages > 0) {
                            displayDone(job, doneCount, totalPages)
                        } else {
                            it.pagesDone
                        },
                        failedPages = synchronized(failedPages) { failedPages.sorted() },
                        pageCacheKeys = if (totalPages > 0) {
                            pageCacheKeyList(cacheKeys, totalPages)
                        } else {
                            it.pageCacheKeys
                        },
                        resumeAtMs = 0L,
                        updatedAt = now(),
                        error = null,
                    )
                }
            }
            throw e
        } catch (e: Exception) {
            if (cancelRequestedId == job.id) {
                cancelRequestedId = null
                throw CancellationException("translate job cancelled")
            }
            logcat(LogPriority.ERROR, e) { "Translate queue job ${job.id} failed" }
            val failed = synchronized(failedPages) { failedPages.sorted() }
            if (totalPages > 0 && doneCount.get() > 0 && failed.size < totalPages) {
                finishJob(job.id) {
                    it.copy(
                        state = TranslateJobState.PARTIAL,
                        pagesDone = totalPages - failed.size,
                        pagesTotal = totalPages,
                        failedPages = failed,
                        retryOnlyFailed = false,
                        pageCacheKeys = pageCacheKeyList(cacheKeys, totalPages),
                        resumeAtMs = 0L,
                        updatedAt = now(),
                        error = "fetch_failed",
                    )
                }
            } else {
                failJob(job.id, "fetch_failed")
            }
        } finally {
            if (currentJobId == job.id) currentJobId = null
        }
    }

    /**
     * One page with bounded retries: image loading (idempotent) and
     * retryable translation failures get up to [PAGE_RETRIES] retries
     * with backoff. A non-retryable translation failure is never
     * retried: the POST may already have been processed/charged
     * server-side, so replaying it could double-charge the quota.
     * DAILY_LIMIT/SIGN_IN park the whole job instead of failing pages.
     */
    private suspend fun translatePage(
        job: TranslateJob,
        page: TranslateQueuePage,
        totalPages: Int,
        doneCount: AtomicInteger,
        failedPages: MutableSet<Int>,
        cacheKeys: ConcurrentHashMap<Int, String>,
        limitHit: AtomicBoolean,
        limitResetAt: AtomicLong,
        authHit: AtomicBoolean,
        adultHit: AtomicBoolean,
        failure: AtomicReference<String?>,
        offlineFailed: AtomicBoolean,
    ) {
        var attempt = 0
        while (true) {
            if (limitHit.get() || authHit.get() || adultHit.get()) return
            if (!adultClearance(job)) {
                adultHit.set(true)
                return
            }
            if (cancelRequestedId == job.id) throw CancellationException()

            val bytes = try {
                page.loadBytes()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (attempt < PAGE_RETRIES) {
                    delay(RETRY_BACKOFF_MS[attempt])
                    attempt++
                    continue
                }
                logcat(LogPriority.WARN, e) {
                    "Translate queue: page ${page.index} of job ${job.id} failed to load"
                }
                failedPages.add(page.index)
                failure.compareAndSet(null, TranslateFailKind.UNAVAILABLE.name.lowercase())
                return
            }

            // Animated pages (GIF/WebP/APNG) cannot be patch-rendered:
            // fail the page with an explicit reason so the chapter ends
            // PARTIAL (or FAILED when every page is animated), never
            // DONE/registered as translated.
            if (ImageUtil.isAnimatedAndSupported(Buffer().write(bytes))) {
                failedPages.add(page.index)
                failure.compareAndSet(null, "animated_unsupported")
                return
            }

            val result = try {
                translator.translatePageToCache(
                    chapterKey = chapterKeyOf(job),
                    pageIndex = page.index,
                    imageBytes = bytes,
                    workTitle = job.workTitle,
                    targetLang = job.targetLang,
                    style = job.style,
                    sourceLang = job.sourceLang,
                    // Lets the backend count this chapter once against
                    // the 50-chapters/day quota.
                    pagesTotal = totalPages,
                    isAdult = job.isAdult,
                    adultAllowed = sourcePreferences.animeNsfwVisible(),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Ambiguous: the request may have reached the server.
                // Do not retry (double-charge risk); record the page.
                logcat(LogPriority.WARN, e) {
                    "Translate queue: page ${page.index} of job ${job.id} threw"
                }
                failedPages.add(page.index)
                failure.compareAndSet(null, TranslateFailKind.UNAVAILABLE.name.lowercase())
                return
            }

            when (result) {
                is ReaderTranslateManager.BubblesResult.Ok -> {
                    cacheKeys[page.index] =
                        translator.cacheKeyFor(bytes, job.targetLang, job.style)
                    if (job.downloadOffline) {
                        writeOfflinePage(job, page.index, bytes, result.bubbles, offlineFailed)
                    }
                    val done = doneCount.incrementAndGet()
                    updateJobIfRunning(job.id) {
                        it.copy(
                            pagesDone = maxOf(
                                job.pagesDone.coerceIn(0, totalPages),
                                done,
                            ).coerceAtMost(totalPages),
                            pagesTotal = totalPages,
                            updatedAt = now(),
                        )
                    }
                    jobs.firstOrNull { it.id == job.id }?.let { updateNotification(it) }
                    return
                }

                is ReaderTranslateManager.BubblesResult.Failed -> {
                    when (result.outcome.kind) {
                        TranslateFailKind.DAILY_LIMIT -> {
                            val effective = TranslateLogic.effectiveResetAt(
                                result.outcome.resetAtMs,
                                now(),
                            )
                            limitResetAt.updateAndGet { maxOf(it, effective) }
                            limitHit.set(true)
                            return
                        }

                        TranslateFailKind.SIGN_IN -> {
                            authHit.set(true)
                            return
                        }

                        TranslateFailKind.ADULT_BLOCKED -> {
                            adultHit.set(true)
                            return
                        }

                        else -> {
                            if (result.outcome.retryable && attempt < PAGE_RETRIES) {
                                delay(RETRY_BACKOFF_MS[attempt])
                                attempt++
                                continue
                            }
                            failedPages.add(page.index)
                            failure.compareAndSet(
                                null,
                                result.outcome.kind.name.lowercase(),
                            )
                            return
                        }
                    }
                }
            }
        }
    }

    /** DONE transition + registry row, only if the job is still RUNNING. */
    private fun completeJob(
        job: TranslateJob,
        totalPages: Int,
        keyList: List<String>,
        offlineFailed: Boolean,
    ) {
        var downloaded = false
        var localPath: String? = null
        var sizeBytes = 0L
        if (job.downloadOffline) {
            val dir = downloadedDir(job.registryKey())
            val files = (0 until totalPages).map { File(dir, "$it.jpg") }
            // Verify every page file (including pages rendered in an
            // earlier PARTIAL run) before claiming the download; a
            // render/write failure downgrades to online-only, it does
            // not fail the translated chapter.
            if (!offlineFailed && files.all { it.isFile && it.length() > 0L }) {
                dir.listFiles()
                    ?.filter { file ->
                        file.name.endsWith(".tmp") ||
                            (file.name.removeSuffix(".jpg").toIntOrNull() ?: -1) >= totalPages
                    }
                    ?.forEach { runCatching { it.delete() } }
                downloaded = true
                localPath = dir.absolutePath
                sizeBytes = files.sumOf { it.length() }
            } else {
                logcat(LogPriority.WARN) {
                    "Translate queue: offline render incomplete for job ${job.id}; " +
                        "chapter stays online-only"
                }
            }
        }
        val record = TranslatedChapterRecord(
            registryKey = job.registryKey(),
            workKey = job.workKey,
            mangaId = job.mangaId,
            sourceId = job.sourceId,
            workTitle = job.workTitle,
            coverUrl = job.coverUrl,
            chapterId = job.chapterId,
            chapterName = job.chapterName,
            chapterNumber = job.chapterNumber,
            chapterUrl = job.chapterUrl,
            targetLang = job.targetLang,
            style = job.style,
            pagesTotal = totalPages,
            translatedAt = now(),
            pageCacheKeys = keyList.filter { it.isNotBlank() },
            downloaded = downloaded,
            localPath = localPath,
            sizeBytes = sizeBytes,
            isAdult = job.isAdult,
            genres = job.genres,
            explicitPolicy = job.explicitPolicy,
        )
        mutate { snap ->
            val current = snap.jobs.firstOrNull { it.id == job.id }
            if (current?.state != TranslateJobState.RUNNING) {
                // Cancelled/removed/re-queued while finishing: the
                // user's newer state wins, no registry row is written.
                snap
            } else {
                snap.copy(
                    jobs = pruneTerminal(
                        snap.jobs.map {
                            if (it.id == job.id) {
                                it.copy(
                                    state = TranslateJobState.DONE,
                                    pagesDone = totalPages,
                                    pagesTotal = totalPages,
                                    failedPages = emptyList(),
                                    retryOnlyFailed = false,
                                    pageCacheKeys = keyList,
                                    resumeAtMs = 0L,
                                    updatedAt = now(),
                                    error = null,
                                )
                            } else {
                                it
                            }
                        },
                    ),
                    registry = snap.registry
                        .filterNot { it.registryKey == record.registryKey } + record,
                )
            }
        }
    }

    /**
     * Renders one translated page to
     * filesDir/translated-downloads/<registryKey>/<index>.jpg via a tmp
     * file + rename, so a process death mid-write never leaves a
     * truncated page that later counts as downloaded. Failures only
     * downgrade the chapter to online-only.
     */
    private fun writeOfflinePage(
        job: TranslateJob,
        index: Int,
        bytes: ByteArray,
        bubbles: List<VerseTranslateBubble>,
        offlineFailed: AtomicBoolean,
    ) {
        try {
            val rendered = TranslateOverlayRenderer.render(
                bytes,
                bubbles,
                TranslateLogic.isRtlLanguage(job.targetLang),
            ) ?: throw IOException("offline render returned null")
            val dir = downloadedDir(job.registryKey())
            if (!dir.isDirectory && !dir.mkdirs()) {
                throw IOException("could not create $dir")
            }
            val tmp = File(dir, "$index.jpg.tmp")
            tmp.writeBytes(rendered)
            val dest = File(dir, "$index.jpg")
            if (!tmp.renameTo(dest)) {
                dest.delete()
                if (!tmp.renameTo(dest)) throw IOException("could not move $tmp to $dest")
            }
        } catch (e: Exception) {
            offlineFailed.set(true)
            logcat(LogPriority.WARN, e) {
                "Translate queue: offline page $index of job ${job.id} not written"
            }
        }
    }

    private fun downloadedDir(registryKey: String): File {
        val sanitized = registryKey.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return File(File(appContext.filesDir, "translated-downloads"), sanitized)
    }

    private fun deleteLocalDir(dir: File) {
        runCatching {
            if (dir.exists() && !dir.deleteRecursively()) {
                logcat(LogPriority.WARN) { "Translate queue: could not delete $dir" }
            }
        }.onFailure { e ->
            logcat(LogPriority.WARN, e) { "Translate queue: could not delete $dir" }
        }
    }

    private fun displayDone(job: TranslateJob, doneCount: AtomicInteger, totalPages: Int): Int =
        maxOf(job.pagesDone.coerceIn(0, totalPages), doneCount.get()).coerceAtMost(totalPages)

    private fun pageCacheKeyList(
        cacheKeys: ConcurrentHashMap<Int, String>,
        totalPages: Int,
    ): List<String> = (0 until totalPages).map { cacheKeys[it] ?: "" }

    private fun failJob(jobId: String, error: String) {
        finishJob(jobId) {
            it.copy(
                state = TranslateJobState.FAILED,
                resumeAtMs = 0L,
                updatedAt = now(),
                error = error,
            )
        }
    }

    /**
     * Applies an end-of-run transition only while the job is still
     * RUNNING, so a cancel/remove/retry that landed during the run is
     * never overwritten by the finishing engine. Terminal transitions
     * also prune old terminal jobs.
     */
    private fun finishJob(
        jobId: String,
        terminal: Boolean = true,
        transform: (TranslateJob) -> TranslateJob,
    ) {
        mutate { snap ->
            val current = snap.jobs.firstOrNull { it.id == jobId }
            if (current?.state != TranslateJobState.RUNNING) {
                snap
            } else {
                val updated = snap.jobs.map { if (it.id == jobId) transform(it) else it }
                snap.copy(jobs = if (terminal) pruneTerminal(updated) else updated)
            }
        }
    }

    /** Keeps the newest [MAX_TERMINAL_JOBS] terminal jobs by updatedAt. */
    private fun pruneTerminal(jobs: List<TranslateJob>): List<TranslateJob> {
        val terminal = jobs.filter { it.isTerminal }.sortedByDescending { it.updatedAt }
        if (terminal.size <= MAX_TERMINAL_JOBS) return jobs
        val keepIds = terminal.take(MAX_TERMINAL_JOBS).map { it.id }.toSet()
        return jobs.filter { !it.isTerminal || it.id in keepIds }
    }

    private fun chapterKeyOf(job: TranslateJob): String =
        "${job.mangaId}/${job.chapterId}/${job.chapterUrl}"

    private class FetchedChapter(
        val readerChapter: ReaderChapter,
        val pages: List<TranslateQueuePage>,
    )

    /**
     * Headless page fetch through the reader's [ChapterLoader], so
     * downloaded chapters, local-source chapters and online chapters all
     * work and page identity matches the reader exactly. The caller
     * recycles the loader after the job, whatever the outcome.
     */
    private suspend fun fetchPages(job: TranslateJob): FetchedChapter {
        sourceManager.isInitialized.first { it }
        val manga = getManga.await(job.mangaId)
            ?: throw IllegalStateException("manga_missing")
        val source = sourceManager.getOrStub(job.sourceId)
        val chapter = getChapter.await(job.chapterId)
            ?: throw IllegalStateException("chapter_missing")
        val readerChapter = ReaderChapter(chapter)
        val loader = ChapterLoader(
            appContext,
            downloadManager,
            downloadProvider,
            manga,
            source,
        )
        try {
            loader.loadChapter(readerChapter)
        } catch (e: Throwable) {
            runCatching { readerChapter.pageLoader?.recycle() }
            readerChapter.pageLoader = null
            throw e
        }
        val readerPages = readerChapter.pages
            ?: throw IllegalStateException("no_pages")
        val pageLoader = readerChapter.pageLoader
            ?: throw IllegalStateException("no_page_loader")
        return FetchedChapter(
            readerChapter = readerChapter,
            pages = readerPages.mapIndexed { index, page ->
                TranslateQueuePage(index = index) { loadPageBytes(pageLoader, page) }
            },
        )
    }

    /**
     * Bytes of one reader page: read the stream directly when it is
     * ready (downloaded/local pages), otherwise drive the page loader
     * (launched async because HttpPageLoader.loadPage never completes)
     * and await Ready/Error with a timeout.
     */
    private suspend fun loadPageBytes(
        loader: PageLoader,
        page: ReaderPage,
    ): ByteArray {
        if (page.status == Page.State.Ready && page.stream != null) {
            return readPageStream(page)
        }
        if (page.status is Page.State.Error) {
            // Local loaders re-emit Ready; the HTTP loader evicts the
            // corrupt cache entry and re-queues the page.
            loader.retryPage(page)
            if (page.status == Page.State.Ready && page.stream != null) {
                return readPageStream(page)
            }
        }
        coroutineScope {
            val loadJob = launch {
                try {
                    loader.loadPage(page)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (page.status !is Page.State.Ready) {
                        page.status = Page.State.Error(e)
                    }
                }
            }
            try {
                withTimeout(PAGE_LOAD_TIMEOUT_MS) {
                    page.statusFlow.first {
                        it is Page.State.Ready || it is Page.State.Error
                    }
                }
            } catch (e: TimeoutCancellationException) {
                throw IOException("page_load_timeout", e)
            } finally {
                loadJob.cancel()
            }
        }
        return when (val status = page.status) {
            is Page.State.Ready -> readPageStream(page)
            is Page.State.Error -> throw IOException("page_load_failed", status.error)
            else -> throw IOException("page_load_incomplete")
        }
    }

    private fun readPageStream(page: ReaderPage): ByteArray {
        val stream = page.stream ?: throw IOException("page_stream_missing")
        val bytes = stream().use { it.readBytes() }
        if (bytes.isEmpty()) throw IOException("empty_page")
        return bytes
    }

    // ------------------------------------------------------------ persistence

    private fun loadSnapshot(): TranslateQueueSnapshot {
        if (!storeFile.isFile) return TranslateQueueSnapshot()
        return try {
            val decoded = json.decodeFromString(
                TranslateQueueSnapshot.serializer(),
                storeFile.readText(),
            )
            // Legacy rows predate the explicit snapshot (isAdult
            // defaults false, unknown allowed); policy rows keep
            // their verdict, which may rest on metadata not stored.
            // A non-policy row with stored genres re-derives from
            // the explicit tag alone.
            decoded.copy(
                jobs = decoded.jobs.map { job ->
                    if (job.explicitPolicy) {
                        job
                    } else {
                        job.copy(isAdult = AdultPolicy.hasExplicitTag(job.genres))
                    }
                },
                registry = decoded.registry.map { record ->
                    if (record.explicitPolicy) {
                        record
                    } else {
                        record.copy(
                            isAdult = AdultPolicy.hasExplicitTag(record.genres),
                        )
                    }
                },
            )
        } catch (e: Exception) {
            // Never silently lose the queue: keep the corrupt file for
            // inspection/recovery before starting from an empty snapshot.
            logcat(LogPriority.ERROR, e) {
                "Translate queue snapshot corrupt; backing it up and starting empty"
            }
            runCatching {
                storeFile.copyTo(
                    File(appContext.filesDir, "translate-queue.json.bak"),
                    overwrite = true,
                )
            }.onFailure { backupError ->
                logcat(LogPriority.ERROR, backupError) {
                    "Translate queue snapshot backup failed"
                }
            }
            TranslateQueueSnapshot()
        }
    }

    /**
     * Updates the in-memory snapshot synchronously (UI sees it at once)
     * and persists it asynchronously on the single-thread persist scope.
     */
    private fun mutate(transform: (TranslateQueueSnapshot) -> TranslateQueueSnapshot) {
        synchronized(lock) {
            val updated = transform(_snapshot.value)
            _snapshot.value = updated
            pendingSnapshot.set(updated)
            persistScope.launch {
                // Latest-wins: whichever queued write runs first takes
                // the newest snapshot; later queued writes no-op. Writes
                // are serialized, so snapshots land in monotonic order.
                val toWrite = pendingSnapshot.getAndSet(null) ?: return@launch
                writeSnapshot(toWrite)
            }
        }
    }

    private fun writeSnapshot(snapshot: TranslateQueueSnapshot) {
        try {
            val tmp = File(appContext.filesDir, "translate-queue.tmp")
            tmp.writeText(json.encodeToString(TranslateQueueSnapshot.serializer(), snapshot))
            if (!tmp.renameTo(storeFile)) {
                // renameTo can fail when the destination exists on some
                // filesystems; retry after deleting it, and log loudly
                // if the snapshot still cannot be persisted.
                storeFile.delete()
                if (!tmp.renameTo(storeFile)) {
                    logcat(LogPriority.ERROR) {
                        "Translate queue snapshot could not be renamed into place"
                    }
                }
            }
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Translate queue snapshot write failed" }
        }
    }

    private fun updateJob(jobId: String, transform: (TranslateJob) -> TranslateJob) {
        mutate { snap ->
            snap.copy(jobs = snap.jobs.map { if (it.id == jobId) transform(it) else it })
        }
    }

    private fun updateJobIfRunning(jobId: String, transform: (TranslateJob) -> TranslateJob) {
        mutate { snap ->
            snap.copy(
                jobs = snap.jobs.map {
                    if (it.id == jobId && it.state == TranslateJobState.RUNNING) {
                        transform(it)
                    } else {
                        it
                    }
                },
            )
        }
    }

    private fun now(): Long = System.currentTimeMillis()

    // ------------------------------------------------------- service + notif

    private fun startService() {
        try {
            ContextCompat.startForegroundService(
                appContext,
                Intent(appContext, TranslateQueueService::class.java),
            )
            foregroundServiceFailed = false
        } catch (e: Exception) {
            // Includes ForegroundServiceStartNotAllowedException on
            // Android 12+ background starts. The engine still runs
            // in-app; only background protection is lost.
            foregroundServiceFailed = true
            logcat(LogPriority.ERROR, e) {
                "Translate queue foreground service start denied; " +
                    "queue continues in-app"
            }
        }
    }

    private fun stopService() {
        runCatching {
            appContext.stopService(Intent(appContext, TranslateQueueService::class.java))
            NotificationManagerCompat.from(appContext)
                .cancel(Notifications.ID_TRANSLATE_QUEUE)
        }
    }

    /**
     * Schedules the one-time delayed wake-up at the earliest
     * WAITING_LIMIT reset (unique work, REPLACE, network constraint), or
     * cancels it when no parked job remains.
     */
    private fun scheduleResumeWorker() {
        val earliest = jobs
            .filter { it.state == TranslateJobState.WAITING_LIMIT && it.resumeAtMs > now() }
            .minOfOrNull { it.resumeAtMs }
        if (earliest == null) {
            runCatching { appContext.workManager.cancelUniqueWork(TranslateResumeWorker.TAG) }
            return
        }
        val request = OneTimeWorkRequestBuilder<TranslateResumeWorker>()
            .setInitialDelay((earliest - now()).coerceAtLeast(0L), TimeUnit.MILLISECONDS)
            .setConstraints(
                Constraints(requiredNetworkType = NetworkType.CONNECTED),
            )
            .addTag(TranslateResumeWorker.TAG)
            .build()
        runCatching {
            appContext.workManager.enqueueUniqueWork(
                TranslateResumeWorker.TAG,
                ExistingWorkPolicy.REPLACE,
                request,
            )
        }.onFailure { e ->
            logcat(LogPriority.ERROR, e) {
                "Translate queue resume worker could not be scheduled; " +
                    "jobs will resume on next app open"
            }
        }
    }

    private fun updateNotification(job: TranslateJob) {
        runCatching {
            // Global remaining pages (this job plus everything queued
            // behind it); stats.etaSeconds is already concurrency-aware.
            val eta = TranslateEtaTracker.stats.value.etaSeconds(activeRemainingPages())
            val text = when {
                job.state == TranslateJobState.WAITING_LIMIT ->
                    appContext.stringResource(MR.strings.verse_translate_waiting_limit_short)

                job.pagesTotal > 0 -> {
                    val base = "${job.workTitle} • ${job.pagesDone}/${job.pagesTotal}"
                    if (eta != null && eta > 0) {
                        "$base • ~${TranslateLogic.formatEta(eta)}"
                    } else {
                        base
                    }
                }

                else -> job.workTitle
            }
            val contentIntent = appContext.packageManager
                .getLaunchIntentForPackage(appContext.packageName)
                ?.let { launchIntent ->
                    PendingIntent.getActivity(
                        appContext,
                        0,
                        launchIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    )
                }
            val notification = appContext.notificationBuilder(
                Notifications.CHANNEL_TRANSLATE_PROGRESS,
            ) {
                setSmallIcon(R.drawable.ic_ani)
                setOngoing(true)
                if (contentIntent != null) {
                    setContentIntent(contentIntent)
                }
                setShowWhen(false)
                setContentTitle(
                    appContext.stringResource(MR.strings.verse_translate_notification_title),
                )
                setContentText(text)
                if (job.pagesTotal > 0) {
                    setProgress(job.pagesTotal, job.pagesDone, false)
                } else {
                    setProgress(0, 0, true)
                }
            }.build()
            NotificationManagerCompat.from(appContext)
                .notify(Notifications.ID_TRANSLATE_QUEUE, notification)
        }
    }

    companion object {
        private const val PAGE_CONCURRENCY = 3
        private const val PAGE_RETRIES = 2
        private val RETRY_BACKOFF_MS = longArrayOf(2_000L, 5_000L)
        private const val PAGE_LOAD_TIMEOUT_MS = 60_000L
        private const val MAX_BATCH = 50
        private const val MAX_TERMINAL_JOBS = 100
        private const val DEFAULT_PAGES_ESTIMATE = 70

        fun newJob(
            mangaId: Long,
            sourceId: Long,
            workTitle: String,
            coverUrl: String?,
            chapterId: Long,
            chapterName: String,
            chapterNumber: Double,
            chapterUrl: String,
            targetLang: String,
            style: String,
            sourceLang: String?,
            downloadOffline: Boolean = false,
            isAdult: Boolean = false,
            genres: List<String> = emptyList(),
        ): TranslateJob {
            val now = System.currentTimeMillis()
            return TranslateJob(
                id = UUID.randomUUID().toString(),
                workKey = TranslateLogic.workKey(sourceId, mangaId),
                mangaId = mangaId,
                sourceId = sourceId,
                workTitle = workTitle,
                coverUrl = coverUrl,
                chapterId = chapterId,
                chapterName = chapterName,
                chapterNumber = chapterNumber,
                chapterUrl = chapterUrl,
                targetLang = targetLang,
                style = style,
                sourceLang = sourceLang,
                downloadOffline = downloadOffline,
                isAdult = isAdult,
                genres = genres,
                explicitPolicy = true,
                createdAt = now,
                updatedAt = now,
            )
        }
    }
}
