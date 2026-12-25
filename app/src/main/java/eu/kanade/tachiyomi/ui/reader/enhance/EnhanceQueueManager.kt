package eu.kanade.tachiyomi.ui.reader.enhance

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.download.manga.MangaDownloadManager
import eu.kanade.tachiyomi.data.download.manga.MangaDownloadProvider
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.ui.reader.loader.ChapterLoader
import eu.kanade.tachiyomi.ui.reader.loader.PageLoader
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.util.system.notificationBuilder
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
import kotlinx.coroutines.ensureActive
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
import tachiyomi.domain.enhance.EnhanceConfig
import tachiyomi.domain.enhance.EnhanceLogic
import tachiyomi.domain.enhance.EnhanceMode
import tachiyomi.domain.entries.manga.interactor.GetManga
import tachiyomi.domain.items.chapter.interactor.GetChapter
import tachiyomi.domain.source.manga.service.MangaSourceManager
import tachiyomi.domain.work.AdultPolicy
import tachiyomi.i18n.MR
import tachiyomi.i18n.verse_enhance_notification_progress
import tachiyomi.i18n.verse_enhance_notification_title
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.Collections
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Persistent multi-chapter enhance/colorize/upscale queue.
 *
 * Jobs survive reader exit and process death (JSON snapshot in filesDir;
 * RUNNING jobs resume as QUEUED). Chapters are fetched through the
 * reader's own [ChapterLoader] path, so downloaded and local chapters
 * process exactly like online ones and page identity matches the
 * reader. One job at a time, `config.concurrency` pages in parallel;
 * the shared [EnhanceManager] owns the model pack and page processing.
 *
 * A job needing the model pack parks in WAITING_PACK until the pack
 * installs (observed via the pack manager's state flow); a
 * charging-only job parks in WAITING_CHARGING and the engine polls
 * charging state. Low battery alone never hard-blocks (the UI warns);
 * only an explicit charging-only choice parks. Adult clearance is
 * per-job and rechecked against the CURRENT content tier at process
 * time (chapter start and every page): lowering the tier after enqueue
 * fails the job as `adult_blocked` before further fetch/processing,
 * raising it allows the job. The queue never reads or consumes
 * [EnhanceManager]'s global reader adult flag; it passes explicit
 * per-call clearance instead. Partial failures end PARTIAL with the failed page indices
 * recorded, so [retryFailed] redoes only those pages (offline files
 * from the earlier run are preserved and verified). A foreground
 * service + progress notification guard runnable work; if the system
 * denies the foreground start the queue still runs in-app
 * ([foregroundServiceFailed]).
 */
class EnhanceQueueManager(
    private val appContext: Context,
    /** Shared page processor/model pack (same instance the reader uses). */
    val enhanceManager: EnhanceManager,
) {

    private val sourceManager: MangaSourceManager by lazy { Injekt.get() }
    private val getChapter: GetChapter by lazy { Injekt.get() }
    private val getManga: GetManga by lazy { Injekt.get() }
    private val downloadManager: MangaDownloadManager by lazy { Injekt.get() }
    private val downloadProvider: MangaDownloadProvider by lazy { Injekt.get() }
    private val sourcePreferences: SourcePreferences by lazy { Injekt.get() }

    private val storeFile = File(appContext.filesDir, "enhance-queue.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Snapshot writes are serialized on one IO thread, latest-wins, so a
    // mutation on the UI thread never blocks on file IO and an older
    // snapshot can never overwrite a newer one.
    private val persistScope = CoroutineScope(
        SupervisorJob() +
            Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "enhance-queue-persist").apply { isDaemon = true }
            }.asCoroutineDispatcher(),
    )
    private class PendingSnapshot(val seq: Long, val snapshot: EnhanceQueueSnapshot)

    private val pendingSnapshot = AtomicReference<PendingSnapshot?>(null)
    private val lock = Any()

    // Monotonic mutation sequence (guarded by [lock]) and the newest
    // sequence known written (guarded by [persistLock]): an async write
    // that grabbed an older snapshot can never land after a newer
    // synchronous flush and resurrect stale state.
    private var mutationSeq = 0L
    private var lastWrittenSeq = 0L

    // Serializes snapshot file writes (async progress ticks vs
    // synchronous flushes) so the shared tmp file is never raced and
    // an older snapshot can never land after a newer one.
    private val persistLock = Any()

    private val _snapshot = MutableStateFlow(loadSnapshot())
    val snapshot: StateFlow<EnhanceQueueSnapshot> = _snapshot.asStateFlow()

    val jobs: List<EnhanceJob> get() = _snapshot.value.jobs
    val registry: List<ColoredChapterRecord> get() = _snapshot.value.registry

    private var engineJob: Job? = null

    @Volatile
    private var currentJobId: String? = null

    @Volatile
    private var cancelRequestedId: String? = null

    // Rolling per-page processing time for ETAs. In-memory only: after a
    // restart the ETA simply stays unknown until the first page lands.
    private val etaTotalMs = AtomicLong(0L)
    private val etaSamples = AtomicInteger(0)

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
        // process died goes back to QUEUED (already-written offline
        // pages are overwritten in place; cached pages return fast).
        // WAITING_PACK/WAITING_CHARGING jobs stay parked; ensureEngine
        // and the pack observer requeue them when their gate opens.
        mutate { snap ->
            snap.copy(
                jobs = pruneTerminal(
                    snap.jobs.map { job ->
                        if (job.state == EnhanceJobState.RUNNING) {
                            job.copy(state = EnhanceJobState.QUEUED, updatedAt = now())
                        } else {
                            job
                        }
                    },
                ),
            )
        }
        observePack()
        ensureEngine()
    }

    // ------------------------------------------------------------------ API

    /**
     * Enqueues chapters; returns how many were newly added. At most
     * [EnhanceLogic.MAX_BATCH] fresh chapters are accepted per batch
     * (the UI already prevents selecting more; this is belt-and-braces).
     * Chapters already active, PARTIAL, DONE or in the registry under
     * the current model version are skipped; FAILED and CANCELLED
     * chapters may be enqueued again. Jobs with no mode selected are
     * skipped. Incoming jobs are normalized to a fresh QUEUED state.
     */
    fun enqueue(newJobs: List<EnhanceJob>): Int {
        var added = 0
        // No-mode jobs are rejected here (filtered out, not counted).
        mutate(flushSynchronously = true) { snap ->
            // Active work blocks an exact duplicate. DONE/PARTIAL jobs
            // and registry rows block only when what they actually
            // applied covers every requested mode: a chapter that
            // applied a subset (e.g. enhance only, pack was missing
            // for colorize) may be enqueued again for the rest.
            val activeKeys = snap.jobs
                .filter { it.isActive }
                .map { registryKeyFor(it) }.toMutableSet()
            val fresh = newJobs
                .filter { it.config().anyMode }
                .filter { job ->
                    activeKeys.add(registryKeyFor(job)) &&
                        snap.registry.none { recordCovers(it, job) } &&
                        snap.jobs.none { jobCovers(it, job) }
                }
                .take(EnhanceLogic.MAX_BATCH)
                .map {
                    it.copy(
                        state = EnhanceJobState.QUEUED,
                        pagesDone = 0,
                        failedPages = emptyList(),
                        retryOnlyFailed = false,
                        donePages = emptyList(),
                        appliedModes = emptyList(),
                        error = null,
                        updatedAt = now(),
                    )
                }
            added = fresh.size
            snap.copy(jobs = snap.jobs + fresh)
        }
        if (added > 0) ensureEngine()
        return added
    }

    /** Registry identity incl. combined model hash (see [EnhanceLogic]). */
    private fun registryKeyFor(job: EnhanceJob): String =
        job.registryKey(
            currentModelVersion(),
            enhanceManager.modelHashFor(job.config()),
        )

    private fun parseAppliedModes(names: Collection<String>): Set<EnhanceMode> =
        names.mapNotNull { name ->
            EnhanceMode.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
        }.toSet()

    private fun parseAppliedModes(joined: String): Set<EnhanceMode> =
        parseAppliedModes(joined.split(',').map { it.trim() }.filter { it.isNotEmpty() })

    /**
     * True when [record] already applied every mode [job] requests for
     * the same chapter/style/intensity/model, so re-enqueueing would
     * redo finished work. Applied-subset records do not cover.
     */
    private fun recordCovers(record: ColoredChapterRecord, job: EnhanceJob): Boolean {
        if (record.mangaId != job.mangaId || record.chapterId != job.chapterId) {
            return false
        }
        if (record.style != job.style) return false
        if (EnhanceLogic.intensityBucket(record.intensity) !=
            EnhanceLogic.intensityBucket(job.intensity)
        ) {
            return false
        }
        if (record.modelVersion.isNotEmpty() &&
            record.modelVersion != currentModelVersion()
        ) {
            return false
        }
        val requestedHash = enhanceManager.modelHashFor(job.config()) ?: ""
        if (record.modelHash.isNotEmpty() && record.modelHash != requestedHash) {
            return false
        }
        return parseAppliedModes(record.modes).containsAll(job.config().modes)
    }

    /** Same coverage rule for a finished job's actually-applied modes. */
    private fun jobCovers(existing: EnhanceJob, job: EnhanceJob): Boolean {
        if (existing.state != EnhanceJobState.DONE &&
            existing.state != EnhanceJobState.PARTIAL
        ) {
            return false
        }
        if (existing.mangaId != job.mangaId ||
            existing.chapterId != job.chapterId ||
            existing.style != job.style ||
            EnhanceLogic.intensityBucket(existing.intensity) !=
            EnhanceLogic.intensityBucket(job.intensity)
        ) {
            return false
        }
        return parseAppliedModes(existing.appliedModes)
            .containsAll(job.config().modes)
    }

    fun cancel(jobId: String) {
        val job = jobs.firstOrNull { it.id == jobId } ?: return
        if (!job.isActive) return
        val wasCurrent = currentJobId == jobId
        if (wasCurrent) {
            cancelRequestedId = jobId
            engineJob?.cancel()
        }
        mutate(flushSynchronously = true) { snap ->
            snap.copy(
                jobs = pruneTerminal(
                    snap.jobs.map {
                        if (it.id == jobId && it.isActive) {
                            it.copy(
                                state = EnhanceJobState.CANCELLED,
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

    /** Full re-run of a job (cached pages return fast). */
    fun retry(jobId: String) {
        updateJob(jobId, flushSynchronously = true) {
            if (it.state == EnhanceJobState.RUNNING) {
                it
            } else {
                it.copy(
                    state = EnhanceJobState.QUEUED,
                    retryOnlyFailed = false,
                    failedPages = emptyList(),
                    // Full re-run re-attempts every page; earlier
                    // verified-done/applied truth no longer applies.
                    donePages = emptyList(),
                    appliedModes = emptyList(),
                    pagesDone = 0,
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
        updateJob(jobId, flushSynchronously = true) {
            if ((
                    it.state == EnhanceJobState.PARTIAL ||
                        it.state == EnhanceJobState.FAILED
                    ) &&
                it.failedPages.isNotEmpty()
            ) {
                requeued = true
                it.copy(
                    state = EnhanceJobState.QUEUED,
                    retryOnlyFailed = true,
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
        mutate(flushSynchronously = true) { snap ->
            snap.copy(jobs = snap.jobs.filterNot { it.id == jobId })
        }
        // Same single-engine rule as cancel(): the unwinding engine's
        // finally restarts it if work remains.
        if (!wasCurrent && engineJob?.isCompleted != false) ensureEngine()
    }

    /** Chapters written to local files, newest first. */
    fun downloadedRecords(): List<ColoredChapterRecord> =
        registry.filter { it.downloaded }.sortedByDescending { it.processedAt }

    /**
     * Deletes only the offline files of [record] and clears its
     * downloaded flags; the registry row remains, so the chapter still
     * counts as processed (and is not re-enqueued as a duplicate).
     */
    fun deleteDownloaded(record: ColoredChapterRecord) {
        // File deletion runs on the IO scope, never the caller's
        // (usually UI) thread; the registry row is only updated after
        // the delete attempt, and that update is flushed synchronously.
        scope.launch {
            val current = registry.firstOrNull { it.registryKey == record.registryKey }
            val storedPath = current?.localPath ?: record.localPath
            // Both the stored path and the canonical per-key dir are
            // candidates, but only paths confined inside the
            // colored-downloads root are ever deleted: a tampered
            // registry row (`..`, an absolute path elsewhere) can
            // never turn this into an arbitrary recursive delete.
            val candidates = listOfNotNull(
                storedPath?.let { File(it) },
                downloadedDir(record.registryKey),
            ).distinctBy { runCatching { it.canonicalPath }.getOrNull() }
            candidates.forEach { dir ->
                if (isInsideColoredDownloads(dir)) {
                    deleteLocalDir(dir)
                } else {
                    logcat(LogPriority.WARN) {
                        "Enhance queue: refusing to delete outside " +
                            "colored-downloads: $dir"
                    }
                }
            }
            mutate(flushSynchronously = true) { snap ->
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
    }

    private fun coloredDownloadsRoot(): File =
        File(appContext.filesDir, "colored-downloads")

    /** True only for a proper descendant of the colored-downloads root. */
    private fun isInsideColoredDownloads(dir: File): Boolean = runCatching {
        val root = coloredDownloadsRoot().canonicalFile
        val candidate = dir.canonicalFile
        candidate != root &&
            candidate.path.startsWith(root.path + File.separator)
    }.getOrDefault(false)

    fun jobsForWork(workKey: String): List<EnhanceJob> =
        jobs.filter { it.workKey == workKey }

    fun registryForWork(workKey: String): List<ColoredChapterRecord> =
        registry.filter { it.workKey == workKey }
            .sortedByDescending { it.chapterNumber }

    /**
     * Estimated seconds left for [job] from the rolling per-page
     * average, divided by the job's page concurrency. Null until at
     * least one page has been timed or the page total is unknown;
     * 0 when nothing remains.
     */
    fun etaSeconds(job: EnhanceJob): Long? {
        val remaining = when {
            job.retryOnlyFailed && job.failedPages.isNotEmpty() -> job.failedPages.size
            job.pagesTotal > 0 -> job.remainingPages
            else -> return null
        }
        val samples = etaSamples.get()
        val avgMs = if (samples > 0) etaTotalMs.get() / samples else null
        return EnhanceLogic.etaSeconds(remaining, avgMs, job.config().concurrency)
    }

    private fun recordPageTiming(processingMs: Long) {
        if (processingMs <= 0L) return
        etaTotalMs.addAndGet(processingMs)
        etaSamples.incrementAndGet()
    }

    private fun currentModelVersion(): String =
        enhanceManager.packManager.installedVersion() ?: NO_MODEL_VERSION

    // --------------------------------------------------------------- engine

    /**
     * Public resume entry point for app start: (re)starts the engine
     * if persisted QUEUED/WAITING work exists. Safe to call anytime;
     * a no-op while an engine is already running. [init] also calls
     * this, but the manager is a lazy singleton, so App must touch it
     * at startup for persisted jobs to resume without user action.
     */
    fun resumeIfNeeded() {
        ensureEngine()
    }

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
            // a cancelled/dead engine; parked jobs whose gate has opened
            // (pack installed / now charging) can run again.
            requeueUnblocked()
            val hasQueued = jobs.any { it.state == EnhanceJobState.QUEUED }
            val hasWaitingCharging = jobs.any {
                it.state == EnhanceJobState.WAITING_CHARGING
            }
            if (hasQueued || hasWaitingCharging) {
                if (hasQueued) startService()
                // LAZY + assign + start under the lock: the engine body
                // can never run (and clear/replace engineJob in its
                // finally) before its own Job is registered here.
                val newEngine = scope.launch(start = CoroutineStart.LAZY) { runEngine() }
                engineJob = newEngine
                newEngine.start()
            } else {
                // Nothing runnable: idle, or only WAITING_PACK jobs,
                // which the pack observer wakes. No foreground service
                // is held while parked/idle.
                stopService()
            }
        }
    }

    /** WAITING_PACK/WAITING_CHARGING jobs whose gate opened go QUEUED. */
    private fun requeueUnblocked() {
        val packInstalled = enhanceManager.packManager.isInstalled()
        val charging = enhanceManager.isCharging()
        mutate { snap ->
            snap.copy(
                jobs = snap.jobs.map { job ->
                    when {
                        job.state == EnhanceJobState.RUNNING ->
                            job.copy(state = EnhanceJobState.QUEUED, updatedAt = now())

                        job.state == EnhanceJobState.WAITING_PACK && packInstalled ->
                            job.copy(state = EnhanceJobState.QUEUED, updatedAt = now())

                        job.state == EnhanceJobState.WAITING_CHARGING &&
                            (charging || !job.chargingOnly) ->
                            job.copy(state = EnhanceJobState.QUEUED, updatedAt = now())

                        else -> job
                    }
                },
            )
        }
    }

    private suspend fun runEngine() {
        val self = currentCoroutineContext()[Job]
        try {
            while (true) {
                requeueUnblocked()
                // QUEUED jobs first; parked jobs never head-of-line block.
                val next = jobs
                    .filter { it.state == EnhanceJobState.QUEUED }
                    .sortedBy { it.createdAt }
                    .firstOrNull()
                if (next == null) {
                    // Nothing runnable. Drop the foreground service;
                    // WAITING_CHARGING jobs keep this engine alive
                    // polling (60s), WAITING_PACK jobs are woken by
                    // the pack observer, so the engine can exit.
                    stopService()
                    val waitingCharging = jobs.any {
                        it.state == EnhanceJobState.WAITING_CHARGING
                    }
                    if (!waitingCharging) break
                    if (!awaitChargingOrQueued()) break
                    continue
                }
                startService()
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

    /**
     * Polls charging state for up to [CHARGING_POLL_MS], waking early if
     * fresh QUEUED work arrives so it is never stuck behind the poll.
     * Returns false when no WAITING_CHARGING job remains (cancelled or
     * removed while waiting) and the engine should exit.
     */
    private suspend fun awaitChargingOrQueued(): Boolean {
        var waitedMs = 0L
        while (waitedMs < CHARGING_POLL_MS) {
            delay(CHARGING_POLL_STEP_MS)
            waitedMs += CHARGING_POLL_STEP_MS
            if (jobs.any { it.state == EnhanceJobState.QUEUED }) return true
            if (jobs.none { it.state == EnhanceJobState.WAITING_CHARGING }) return false
            if (enhanceManager.isCharging()) return true
        }
        return jobs.any { it.state == EnhanceJobState.WAITING_CHARGING }
    }

    private fun observePack() {
        // Background pack verification finishing also wakes parked
        // jobs: state alone may not change (Installed -> Installed).
        scope.launch {
            try {
                enhanceManager.packManager.verifiedInstalled.collect { verified ->
                    if (verified == true) wakeWaitingPack()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) {
                    "Enhance queue pack verification observer stopped"
                }
            }
        }
        scope.launch {
            try {
                enhanceManager.packManager.state.collect {
                    // Any pack-state change may mean "just installed";
                    // isInstalled() is the authority, so the exact state
                    // type does not matter here.
                    if (enhanceManager.packManager.isInstalled()) {
                        wakeWaitingPack()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) {
                    "Enhance queue pack observer stopped; WAITING_PACK jobs " +
                        "will resume on next manual retry or app restart"
                }
            }
        }
    }

    private fun wakeWaitingPack() {
        var changed = false
        mutate { snap ->
            snap.copy(
                jobs = snap.jobs.map { job ->
                    if (job.state == EnhanceJobState.WAITING_PACK) {
                        changed = true
                        job.copy(
                            state = EnhanceJobState.QUEUED,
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

    /**
     * Per-job adult clearance against the CURRENT content tier: a
     * non-adult job is always clear; an adult job is clear only while
     * the tier is ALL ([SourcePreferences.animeNsfwVisible]). The
     * enqueue-time `adultAllowed` snapshot and [EnhanceManager]'s
     * global reader flag are deliberately not consulted.
     */
    private fun adultClearance(job: EnhanceJob): Boolean =
        !job.isAdult || sourcePreferences.animeNsfwVisible()

    /** Throws when this job was cancelled or the engine was cancelled. */
    private suspend fun checkNotCancelled(job: EnhanceJob) {
        if (cancelRequestedId == job.id) throw CancellationException()
        currentCoroutineContext().ensureActive()
    }

    private suspend fun processJob(job: EnhanceJob) {
        currentJobId = job.id
        var started = false
        updateJob(job.id) {
            if (it.state == EnhanceJobState.QUEUED) {
                started = true
                it.copy(state = EnhanceJobState.RUNNING, updatedAt = now(), error = null)
            } else {
                it
            }
        }
        if (!started) {
            // Cancelled/removed between picking and starting.
            if (currentJobId == job.id) currentJobId = null
            return
        }

        val config = job.config()
        try {
            // Adult gate first, before any fetch or processing, against
            // the tier as it is NOW: lowering it after enqueue blocks
            // the job, raising it allows a job enqueued while blocked.
            if (!adultClearance(job)) {
                failJob(job.id, "adult_blocked")
                return
            }
            if (!config.anyMode) {
                failJob(job.id, "no_mode")
                return
            }
            if (config.needsPack && !enhanceManager.packManager.isInstalled()) {
                parkJob(job.id, EnhanceJobState.WAITING_PACK)
                return
            }
            // Low battery alone is not a hard block (UI warns); only an
            // explicit charging-only choice parks the job.
            if (job.chargingOnly && !enhanceManager.isCharging()) {
                parkJob(job.id, EnhanceJobState.WAITING_CHARGING)
                return
            }
            processPages(job, config)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // Never let one job kill the engine / resurrect as RUNNING.
            logcat(LogPriority.ERROR, e) { "Enhance queue job ${job.id} crashed" }
            failJob(job.id, "fetch_failed")
        } finally {
            if (currentJobId == job.id) currentJobId = null
        }
    }

    private suspend fun processPages(job: EnhanceJob, config: EnhanceConfig) {
        val doneCount = AtomicInteger(0)
        val failedPages = Collections.synchronizedSet(mutableSetOf<Int>())
        // Verified-complete indices: earlier runs (retry) plus this run.
        // DONE requires every page index in here — a page that was never
        // attempted (adult/pack/charging gate, exception) is remaining,
        // never silently counted done.
        val successPages = Collections.synchronizedSet(mutableSetOf<Int>())
        val appliedModes = Collections.synchronizedSet(mutableSetOf<EnhanceMode>())
        val packMissing = AtomicBoolean(false)
        val adultBlocked = AtomicBoolean(false)
        val chargingBlocked = AtomicBoolean(false)
        val failure = AtomicReference<String?>(null)
        var totalPages = 0
        var allIndices: Set<Int> = emptySet()

        fun remainingPages(): List<Int> {
            val success = synchronized(successPages) { successPages.toSet() }
            return (allIndices - success).sorted()
        }

        fun donePagesSnapshot(): List<Int> =
            synchronized(successPages) { successPages.sorted() }

        fun appliedModesSnapshot(): List<String> =
            synchronized(appliedModes) {
                appliedModes.sortedBy { it.ordinal }.map { it.name }
            }

        try {
            if (!adultClearance(job)) {
                failJob(job.id, "adult_blocked")
                return
            }
            val fetched = fetchPages(job)
            try {
                val pages = fetched.pages
                if (pages.isEmpty()) {
                    failJob(job.id, "no_pages")
                    return
                }
                totalPages = pages.size
                allIndices = pages.map { it.index }.toSet()
                val failedSet = job.failedPages.toSet()
                var indices = if (job.retryOnlyFailed && failedSet.isNotEmpty()) {
                    pages.filter { it.index in failedSet }
                } else {
                    pages
                }
                // Retry runs: only pages recorded done in an earlier run
                // (and, offline, still present as files) count as done.
                // Pages neither scheduled nor recorded done are
                // unverified — schedule them instead of assuming.
                val verifiedDone = mutableSetOf<Int>()
                if (job.retryOnlyFailed && failedSet.isNotEmpty()) {
                    val recordedDone = job.donePages.filter { it in allIndices }.toSet()
                    var scheduled = indices.map { it.index }.toSet()
                    val unverified = pages.filter {
                        it.index !in scheduled && it.index !in recordedDone
                    }
                    if (unverified.isNotEmpty()) {
                        indices = (indices + unverified).sortedBy { it.index }
                        scheduled = indices.map { it.index }.toSet()
                    }
                    if (job.downloadOffline) {
                        val dir = downloadedDir(registryKeyFor(job))
                        val missingRecorded = recordedDone.filter { index ->
                            index !in scheduled &&
                                !File(dir, "$index.jpg").let {
                                    it.isFile && it.length() > 0L
                                }
                        }
                        if (missingRecorded.isNotEmpty()) {
                            indices = (
                                indices + pages.filter { it.index in missingRecorded }
                                ).sortedBy { it.index }
                            scheduled = indices.map { it.index }.toSet()
                        }
                    }
                    verifiedDone += recordedDone - scheduled
                    appliedModes += parseAppliedModes(job.appliedModes)
                }
                if (indices.isEmpty() && verifiedDone.size < pages.size) {
                    failJob(job.id, "failed_pages_missing")
                    return
                }
                successPages += verifiedDone
                val initialDone = verifiedDone.size
                doneCount.set(initialDone)
                updateJobIfRunning(job.id) {
                    it.copy(
                        pagesTotal = pages.size,
                        pagesDone = initialDone,
                        donePages = donePagesSnapshot(),
                        appliedModes = appliedModesSnapshot(),
                        updatedAt = now(),
                    )
                }
                updateNotification(jobs.firstOrNull { it.id == job.id } ?: job)

                // Tier may have been lowered while the chapter was
                // fetching; every unattempted page is recorded failed
                // so retryFailed can redo exactly those.
                if (!adultClearance(job)) {
                    finishJob(job.id) {
                        it.copy(
                            state = EnhanceJobState.FAILED,
                            pagesDone = initialDone,
                            pagesTotal = pages.size,
                            failedPages = remainingPages(),
                            donePages = donePagesSnapshot(),
                            appliedModes = appliedModesSnapshot(),
                            retryOnlyFailed = false,
                            updatedAt = now(),
                            error = "adult_blocked",
                        )
                    }
                    return
                }

                val semaphore = Semaphore(config.concurrency.coerceIn(1, MAX_PAGE_CONCURRENCY))
                coroutineScope {
                    indices.map { page ->
                        async {
                            semaphore.withPermit {
                                processPage(
                                    job = job,
                                    config = config,
                                    page = page,
                                    totalPages = pages.size,
                                    doneCount = doneCount,
                                    failedPages = failedPages,
                                    successPages = successPages,
                                    appliedModes = appliedModes,
                                    packMissing = packMissing,
                                    adultBlocked = adultBlocked,
                                    chargingBlocked = chargingBlocked,
                                    failure = failure,
                                )
                            }
                        }
                    }.awaitAll()
                }

                val failed = synchronized(failedPages) { failedPages.sorted() }
                val remaining = remainingPages()
                val successCount = synchronized(successPages) { successPages.size }
                when {
                    cancelRequestedId == job.id -> {
                        cancelRequestedId = null
                        finishJob(job.id) {
                            it.copy(
                                state = EnhanceJobState.CANCELLED,
                                pagesDone = successCount.coerceAtMost(pages.size),
                                pagesTotal = pages.size,
                                failedPages = remaining,
                                donePages = donePagesSnapshot(),
                                appliedModes = appliedModesSnapshot(),
                                retryOnlyFailed = false,
                                updatedAt = now(),
                                error = null,
                            )
                        }
                    }

                    adultBlocked.get() -> {
                        finishJob(job.id) {
                            it.copy(
                                state = EnhanceJobState.FAILED,
                                pagesDone = successCount.coerceAtMost(pages.size),
                                pagesTotal = pages.size,
                                // Unattempted pages are failed pages:
                                // retryFailed after raising the tier
                                // redoes exactly the remainder.
                                failedPages = remaining,
                                donePages = donePagesSnapshot(),
                                appliedModes = appliedModesSnapshot(),
                                retryOnlyFailed = false,
                                updatedAt = now(),
                                error = "adult_blocked",
                            )
                        }
                    }

                    chargingBlocked.get() -> {
                        // Park with the exact remainder recorded; the
                        // charging poll requeues and retry-only-failed
                        // resumes from verified done pages.
                        finishJob(job.id, terminal = false) {
                            it.copy(
                                state = EnhanceJobState.WAITING_CHARGING,
                                pagesDone = successCount.coerceAtMost(pages.size),
                                pagesTotal = pages.size,
                                failedPages = remaining,
                                donePages = donePagesSnapshot(),
                                appliedModes = appliedModesSnapshot(),
                                retryOnlyFailed = remaining.isNotEmpty(),
                                updatedAt = now(),
                                error = null,
                            )
                        }
                        jobs.firstOrNull { it.id == job.id }
                            ?.let { updateNotification(it) }
                    }

                    packMissing.get() -> {
                        // Park, never fail: pack install resumes the job
                        // over exactly the unattempted remainder.
                        finishJob(job.id, terminal = false) {
                            it.copy(
                                state = EnhanceJobState.WAITING_PACK,
                                pagesDone = successCount.coerceAtMost(pages.size),
                                pagesTotal = pages.size,
                                failedPages = remaining,
                                donePages = donePagesSnapshot(),
                                appliedModes = appliedModesSnapshot(),
                                retryOnlyFailed = remaining.isNotEmpty(),
                                updatedAt = now(),
                                error = null,
                            )
                        }
                    }

                    // DONE only when every index was attempted and
                    // succeeded (online-only included: no file check
                    // can substitute for the success set).
                    remaining.isEmpty() && failed.isEmpty() ->
                        completeJob(
                            job,
                            config,
                            pages.size,
                            synchronized(appliedModes) { appliedModes.toSet() },
                        )

                    else -> {
                        // Any unattempted remainder joins the failed set.
                        val allFailed = (failed + remaining).distinct().sorted()
                        val donePages = pages.size - allFailed.size
                        finishJob(job.id) {
                            it.copy(
                                state = if (donePages > 0) {
                                    EnhanceJobState.PARTIAL
                                } else {
                                    EnhanceJobState.FAILED
                                },
                                pagesDone = donePages,
                                pagesTotal = pages.size,
                                failedPages = allFailed,
                                donePages = donePagesSnapshot(),
                                appliedModes = appliedModesSnapshot(),
                                retryOnlyFailed = false,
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
                        state = EnhanceJobState.CANCELLED,
                        pagesDone = synchronized(successPages) { successPages.size }
                            .coerceAtMost(totalPages),
                        pagesTotal = if (totalPages > 0) totalPages else it.pagesTotal,
                        failedPages = remainingPages(),
                        donePages = donePagesSnapshot(),
                        appliedModes = appliedModesSnapshot(),
                        retryOnlyFailed = false,
                        updatedAt = now(),
                        error = null,
                    )
                }
            }
            throw e
        } catch (e: Throwable) {
            // Throwable, not just Exception: an OOM or linkage error in
            // one job must fail that job, never kill the engine and
            // resurrect the RUNNING job into a crash loop on restart.
            if (cancelRequestedId == job.id) {
                cancelRequestedId = null
                throw CancellationException("enhance job cancelled")
            }
            logcat(LogPriority.ERROR, e) { "Enhance queue job ${job.id} failed" }
            val remaining = remainingPages()
            val successCount = synchronized(successPages) { successPages.size }
            if (totalPages > 0 && successCount > 0 && remaining.size < totalPages) {
                finishJob(job.id) {
                    it.copy(
                        state = EnhanceJobState.PARTIAL,
                        pagesDone = successCount,
                        pagesTotal = totalPages,
                        failedPages = remaining,
                        donePages = donePagesSnapshot(),
                        appliedModes = appliedModesSnapshot(),
                        retryOnlyFailed = false,
                        updatedAt = now(),
                        error = "fetch_failed",
                    )
                }
            } else if (totalPages > 0) {
                finishJob(job.id) {
                    it.copy(
                        state = EnhanceJobState.FAILED,
                        pagesDone = successCount,
                        pagesTotal = totalPages,
                        failedPages = remaining,
                        donePages = donePagesSnapshot(),
                        appliedModes = appliedModesSnapshot(),
                        retryOnlyFailed = false,
                        updatedAt = now(),
                        error = "fetch_failed",
                    )
                }
            } else {
                failJob(job.id, "fetch_failed")
            }
        }
    }

    /**
     * One page: image loading (idempotent) gets up to [PAGE_RETRIES]
     * retries with backoff; on-device processing is not retried (it is
     * the expensive step and a failure is recorded for retryFailed).
     * PACK_MISSING parks the whole job, ADULT_BLOCKED fails it, losing
     * charging on a charging-only job parks it — in all three cases the
     * page stays unattempted and the caller records it in the
     * remainder. Animated pages fail just that page. An already-color
     * page with nothing applied is a successful skip (original bytes
     * are written offline so the page count matches), never a failure.
     * Success is recorded in [successPages] only after processing and
     * any offline write both succeed; [appliedModes] accumulates what
     * actually applied across pages and runs.
     */
    private suspend fun processPage(
        job: EnhanceJob,
        config: EnhanceConfig,
        page: QueuePage,
        totalPages: Int,
        doneCount: AtomicInteger,
        failedPages: MutableSet<Int>,
        successPages: MutableSet<Int>,
        appliedModes: MutableSet<EnhanceMode>,
        packMissing: AtomicBoolean,
        adultBlocked: AtomicBoolean,
        chargingBlocked: AtomicBoolean,
        failure: AtomicReference<String?>,
    ) {
        if (packMissing.get() || adultBlocked.get() || chargingBlocked.get()) return
        checkNotCancelled(job)
        // Per-page gates BEFORE fetching this page: lowering the tier
        // or unplugging mid-chapter stops the job here, not after it.
        if (!adultClearance(job)) {
            adultBlocked.set(true)
            return
        }
        if (job.chargingOnly && !enhanceManager.isCharging()) {
            chargingBlocked.set(true)
            return
        }

        var attempt = 0
        // var: the retry loop below may assign more than once;
        // only read after a successful load breaks the loop.
        var bytes: ByteArray = ByteArray(0)
        while (true) {
            try {
                bytes = page.loadBytes()
                break
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // OOM / oversized page: retrying only repeats the
                // allocation. Fail the page, keep the job alive.
                if (e is OutOfMemoryError || e !is Exception) {
                    logcat(LogPriority.WARN, e) {
                        "Enhance queue: page ${page.index} of job ${job.id} failed to load"
                    }
                    failedPages.add(page.index)
                    failure.compareAndSet(
                        null,
                        if (e is OutOfMemoryError) "out_of_memory" else "unavailable",
                    )
                    return
                }
                if (attempt < PAGE_RETRIES) {
                    delay(RETRY_BACKOFF_MS[attempt])
                    checkNotCancelled(job)
                    if (!adultClearance(job)) {
                        adultBlocked.set(true)
                        return
                    }
                    if (job.chargingOnly && !enhanceManager.isCharging()) {
                        chargingBlocked.set(true)
                        return
                    }
                    attempt++
                    continue
                }
                logcat(LogPriority.WARN, e) {
                    "Enhance queue: page ${page.index} of job ${job.id} failed to load"
                }
                failedPages.add(page.index)
                failure.compareAndSet(null, "unavailable")
                return
            }
        }

        // Animated pages (GIF/WebP/APNG) cannot be processed frame-wise:
        // fail the page with an explicit reason so the chapter ends
        // PARTIAL (or FAILED when every page is animated), never DONE.
        if (ImageUtil.isAnimatedAndSupported(Buffer().write(bytes))) {
            failedPages.add(page.index)
            failure.compareAndSet(null, "animated_unsupported")
            return
        }

        checkNotCancelled(job)
        // Recheck after the fetch too, and pass the clearance
        // explicitly for THIS call: the manager's global reader flag
        // must neither block a cleared queue job nor clear a blocked
        // one. Blocked pages never reach the manager at all.
        val clearance = adultClearance(job)
        if (!clearance) {
            adultBlocked.set(true)
            return
        }
        if (job.chargingOnly && !enhanceManager.isCharging()) {
            chargingBlocked.set(true)
            return
        }
        val startedAt = System.currentTimeMillis()
        val result = try {
            enhanceManager.processBytes(
                bytes,
                config,
                adultAllowedOverride = clearance,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            logcat(LogPriority.WARN, e) {
                "Enhance queue: page ${page.index} of job ${job.id} threw"
            }
            failedPages.add(page.index)
            failure.compareAndSet(
                null,
                if (e is OutOfMemoryError) "out_of_memory" else "unavailable",
            )
            return
        }
        recordPageTiming(
            result.processingMs.takeIf { it > 0L }
                ?: (System.currentTimeMillis() - startedAt),
        )
        // Whatever applied is truth for the registry union, even if a
        // later offline write fails this page.
        appliedModes += result.appliedModes
        // Cancelled while processing: write nothing, count nothing.
        checkNotCancelled(job)

        val failureKind = result.failure
        // Already-color with nothing applied is a successful skip,
        // not a failed page: the chapter can still complete DONE.
        val alreadyColorSkipped = result.alreadyColor &&
            result.appliedModes.isEmpty() &&
            (failureKind == null || failureKind == EnhanceFailure.ALREADY_COLOR)
        when {
            alreadyColorSkipped -> Unit

            failureKind == null -> Unit

            failureKind == EnhanceFailure.PACK_MISSING -> {
                packMissing.set(true)
                return
            }

            failureKind == EnhanceFailure.ADULT_BLOCKED -> {
                adultBlocked.set(true)
                return
            }

            failureKind == EnhanceFailure.ANIMATED -> {
                failedPages.add(page.index)
                failure.compareAndSet(null, "animated_unsupported")
                return
            }

            else -> {
                failedPages.add(page.index)
                failure.compareAndSet(
                    null,
                    failureKind.name.lowercase(),
                )
                return
            }
        }

        // For an already-color skip, write the ORIGINAL bytes so the
        // offline chapter keeps every page; the record stays truthful
        // via appliedModes and this page simply needed none.
        val processed = if (alreadyColorSkipped) bytes else result.bytes
        if (processed.isEmpty()) {
            failedPages.add(page.index)
            failure.compareAndSet(null, "empty_result")
            return
        }

        if (job.downloadOffline) {
            checkNotCancelled(job)
            // A write failure fails the page (PARTIAL + retryFailed can
            // redo it) instead of silently downgrading to online-only,
            // which the user could never re-download past the registry
            // duplicate check.
            val written = writeOfflinePage(job, page.index, processed)
            if (!written) {
                failedPages.add(page.index)
                failure.compareAndSet(null, "offline_write_failed")
                return
            }
        }

        successPages.add(page.index)
        val done = doneCount.incrementAndGet()
        updateJobIfRunning(job.id) {
            it.copy(
                pagesDone = done.coerceAtMost(totalPages),
                pagesTotal = totalPages,
                donePages = synchronized(successPages) { successPages.sorted() },
                appliedModes = synchronized(appliedModes) {
                    appliedModes.sortedBy { mode -> mode.ordinal }.map { mode -> mode.name }
                },
                updatedAt = now(),
            )
        }
        jobs.firstOrNull { it.id == job.id }?.let { updateNotification(it) }
    }

    /**
     * DONE transition + registry row, only if the job is still RUNNING.
     * Offline chapters are verified file-by-file (including pages
     * written by an earlier PARTIAL run) before `downloaded=true`; a
     * missing file downgrades the job to PARTIAL over exactly the
     * missing indices so retryFailed can repair the download.
     * Online-only chapters register with `downloaded=false`.
     */
    private fun completeJob(
        job: EnhanceJob,
        config: EnhanceConfig,
        totalPages: Int,
        appliedModes: Set<EnhanceMode>,
    ) {
        val modelVersion = currentModelVersion()
        val registryKey = registryKeyFor(job)
        var downloaded = false
        var localPath: String? = null
        var sizeBytes = 0L
        if (job.downloadOffline) {
            val dir = downloadedDir(registryKey)
            val files = (0 until totalPages).map { File(dir, "$it.jpg") }
            val missing = files.indices.filter {
                !files[it].isFile || files[it].length() <= 0L
            }
            if (missing.isNotEmpty()) {
                finishJob(job.id) {
                    it.copy(
                        state = if (missing.size < totalPages) {
                            EnhanceJobState.PARTIAL
                        } else {
                            EnhanceJobState.FAILED
                        },
                        pagesDone = totalPages - missing.size,
                        pagesTotal = totalPages,
                        failedPages = missing,
                        donePages = (0 until totalPages).filter { it !in missing },
                        appliedModes = appliedModes
                            .sortedBy { it.ordinal }.map { it.name },
                        retryOnlyFailed = false,
                        updatedAt = now(),
                        error = "offline_write_failed",
                    )
                }
                return
            }
            dir.listFiles()
                ?.filter { file ->
                    file.name.endsWith(".tmp") ||
                        (file.name.removeSuffix(".jpg").toIntOrNull() ?: -1) >= totalPages
                }
                ?.forEach { runCatching { it.delete() } }
            downloaded = true
            localPath = dir.absolutePath
            sizeBytes = files.sumOf { it.length() }
        }
        val record = ColoredChapterRecord(
            registryKey = registryKey,
            workKey = job.workKey,
            mangaId = job.mangaId,
            sourceId = job.sourceId,
            workTitle = job.workTitle,
            coverUrl = job.coverUrl,
            chapterId = job.chapterId,
            chapterName = job.chapterName,
            chapterNumber = job.chapterNumber,
            chapterUrl = job.chapterUrl,
            // Actually applied union, not requested flags: an
            // already-color chapter records no COLORIZE here, so a
            // later enqueue for the missing mode is not blocked.
            modes = appliedModes.sortedBy { it.ordinal }
                .joinToString(",") { it.name },
            style = job.style,
            intensity = job.intensity,
            pagesTotal = totalPages,
            processedAt = now(),
            downloaded = downloaded,
            localPath = localPath,
            sizeBytes = sizeBytes,
            modelVersion = modelVersion,
            modelHash = enhanceManager.modelHashFor(config) ?: "",
            isAdult = job.isAdult,
            genres = job.genres,
            explicitPolicy = job.explicitPolicy,
        )
        // Completion (DONE + registry row) is flushed synchronously:
        // a process death right after must not resurrect the job or
        // lose the registry row.
        mutate(flushSynchronously = true) { snap ->
            val current = snap.jobs.firstOrNull { it.id == job.id }
            if (current?.state != EnhanceJobState.RUNNING) {
                // Cancelled/removed/re-queued while finishing: the
                // user's newer state wins, no registry row is written.
                snap
            } else {
                snap.copy(
                    jobs = pruneTerminal(
                        snap.jobs.map {
                            if (it.id == job.id) {
                                it.copy(
                                    state = EnhanceJobState.DONE,
                                    pagesDone = totalPages,
                                    pagesTotal = totalPages,
                                    failedPages = emptyList(),
                                    donePages = (0 until totalPages).toList(),
                                    appliedModes = appliedModes
                                        .sortedBy { it.ordinal }.map { it.name },
                                    retryOnlyFailed = false,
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
     * Writes one processed page to
     * filesDir/colored-downloads/<sanitized registryKey>/<index>.jpg via
     * a tmp file + rename, so a process death mid-write never leaves a
     * truncated page that later counts as downloaded.
     */
    private fun writeOfflinePage(job: EnhanceJob, index: Int, bytes: ByteArray): Boolean {
        return try {
            val dir = downloadedDir(registryKeyFor(job))
            if (!dir.isDirectory && !dir.mkdirs()) {
                throw IOException("could not create $dir")
            }
            val tmp = File(dir, "$index.jpg.tmp")
            tmp.writeBytes(bytes)
            val dest = File(dir, "$index.jpg")
            if (!tmp.renameTo(dest)) {
                dest.delete()
                if (!tmp.renameTo(dest)) throw IOException("could not move $tmp to $dest")
            }
            true
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) {
                "Enhance queue: offline page $index of job ${job.id} not written"
            }
            false
        }
    }

    private fun downloadedDir(registryKey: String): File {
        val sanitized = registryKey.replace(Regex("[^A-Za-z0-9._-]"), "_")
        // Sanitizing strips separators, but "." / ".." would still
        // escape the root; never let a key resolve outside it.
        val safe = sanitized.takeIf { it.isNotBlank() && it != "." && it != ".." }
            ?: "_"
        return File(coloredDownloadsRoot(), safe)
    }

    private fun deleteLocalDir(dir: File) {
        runCatching {
            if (dir.exists() && !dir.deleteRecursively()) {
                logcat(LogPriority.WARN) { "Enhance queue: could not delete $dir" }
            }
        }.onFailure { e ->
            logcat(LogPriority.WARN, e) { "Enhance queue: could not delete $dir" }
        }
    }

    private fun failJob(jobId: String, error: String) {
        finishJob(jobId) {
            it.copy(
                state = EnhanceJobState.FAILED,
                retryOnlyFailed = false,
                updatedAt = now(),
                error = error,
            )
        }
    }

    private fun parkJob(jobId: String, state: EnhanceJobState) {
        finishJob(jobId, terminal = false) {
            it.copy(state = state, updatedAt = now(), error = null)
        }
        jobs.firstOrNull { it.id == jobId }?.let { updateNotification(it) }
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
        transform: (EnhanceJob) -> EnhanceJob,
    ) {
        // End-of-run transitions (DONE via completeJob, PARTIAL,
        // FAILED, CANCELLED, parked) flush synchronously; only
        // per-page progress ticks persist asynchronously.
        mutate(flushSynchronously = true) { snap ->
            val current = snap.jobs.firstOrNull { it.id == jobId }
            if (current?.state != EnhanceJobState.RUNNING) {
                snap
            } else {
                val updated = snap.jobs.map { if (it.id == jobId) transform(it) else it }
                snap.copy(jobs = if (terminal) pruneTerminal(updated) else updated)
            }
        }
    }

    /** Keeps the newest [MAX_TERMINAL_JOBS] terminal jobs by updatedAt. */
    private fun pruneTerminal(jobs: List<EnhanceJob>): List<EnhanceJob> {
        val terminal = jobs.filter { it.isTerminal }.sortedByDescending { it.updatedAt }
        if (terminal.size <= MAX_TERMINAL_JOBS) return jobs
        val keepIds = terminal.take(MAX_TERMINAL_JOBS).map { it.id }.toSet()
        return jobs.filter { !it.isTerminal || it.id in keepIds }
    }

    private class QueuePage(
        val index: Int,
        val loadBytes: suspend () -> ByteArray,
    )

    private class FetchedChapter(
        val readerChapter: ReaderChapter,
        val pages: List<QueuePage>,
    )

    /**
     * Headless page fetch through the reader's [ChapterLoader], so
     * downloaded chapters, local-source chapters and online chapters all
     * work and page identity matches the reader exactly. The caller
     * recycles the loader after the job, whatever the outcome.
     */
    private suspend fun fetchPages(job: EnhanceJob): FetchedChapter {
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
            // A cancel that landed during the chapter fetch stops here
            // instead of going on to fetch/process pages.
            checkNotCancelled(job)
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
                QueuePage(index = index) { loadPageBytes(pageLoader, page) }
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
        // Stream with a hard cap: a hostile/broken source page must
        // abort at 64MB instead of allocating unbounded heap (OOM
        // crash-loop through the persisted RUNNING job).
        val bytes = stream().use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(STREAM_BUFFER_BYTES)
            var total = 0L
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > MAX_PAGE_BYTES) {
                    throw IOException("page_too_large")
                }
                out.write(buffer, 0, read)
            }
            out.toByteArray()
        }
        if (bytes.isEmpty()) throw IOException("empty_page")
        return bytes
    }

    // ------------------------------------------------------------ persistence

    private fun loadSnapshot(): EnhanceQueueSnapshot {
        if (!storeFile.isFile) return EnhanceQueueSnapshot()
        return try {
            val decoded = json.decodeFromString(
                EnhanceQueueSnapshot.serializer(),
                storeFile.readText(),
            )
            // Re-derive the explicit verdict from stored genres:
            // legacy jobs/records snapshotted broad/unknown-fail-
            // closed adult flags, which owner policy no longer
            // blocks. No stored genres = no explicit evidence =
            // allowed (unknown verdicts are allowed).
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
                "Enhance queue snapshot corrupt; backing it up and starting empty"
            }
            runCatching {
                storeFile.copyTo(
                    File(appContext.filesDir, "enhance-queue.json.bak"),
                    overwrite = true,
                )
            }.onFailure { backupError ->
                logcat(LogPriority.ERROR, backupError) {
                    "Enhance queue snapshot backup failed"
                }
            }
            EnhanceQueueSnapshot()
        }
    }

    /**
     * Updates the in-memory snapshot synchronously (UI sees it at once).
     * By default persistence is asynchronous on the single-thread
     * persist scope (per-page progress ticks). With
     * [flushSynchronously] the snapshot file is written before this
     * returns — used for enqueue/cancel/remove/retry/complete and
     * other end-of-run transitions, where a process death must not
     * lose or resurrect the mutation. The write happens under [lock]
     * (and [persistLock] inside [writeSnapshot]) so it can never be
     * overtaken by an older queued async write; the snapshot is a
     * small JSON file, so the brief block is bounded.
     */
    private fun mutate(
        flushSynchronously: Boolean = false,
        transform: (EnhanceQueueSnapshot) -> EnhanceQueueSnapshot,
    ) {
        synchronized(lock) {
            val updated = transform(_snapshot.value)
            if (updated == _snapshot.value) {
                if (flushSynchronously) {
                    // Nothing changed, but the caller asked for a
                    // durable snapshot: flush the current sequence
                    // before returning (seq guard makes it a no-op if
                    // an async write already landed it).
                    pendingSnapshot.set(null)
                    writeSnapshot(updated, mutationSeq)
                }
                return
            }
            _snapshot.value = updated
            val seq = ++mutationSeq
            if (flushSynchronously) {
                pendingSnapshot.set(null)
                writeSnapshot(updated, seq)
                return
            }
            pendingSnapshot.set(PendingSnapshot(seq, updated))
            persistScope.launch {
                // Grab pending inside the mutation lock, then write
                // under the seq guard: whichever queued write runs
                // first takes the newest snapshot, later ones no-op,
                // and a stale grab can never overwrite a newer flush.
                val toWrite = synchronized(lock) {
                    pendingSnapshot.getAndSet(null)
                } ?: return@launch
                writeSnapshot(toWrite.snapshot, toWrite.seq)
            }
        }
    }

    private fun writeSnapshot(snapshot: EnhanceQueueSnapshot, seq: Long) {
        // Serialized: async and synchronous flushes share one tmp file.
        // Monotonic seq: older snapshots never land after newer ones.
        synchronized(persistLock) {
            if (seq <= lastWrittenSeq) return
            writeSnapshotLocked(snapshot)
            lastWrittenSeq = seq
        }
    }

    private fun writeSnapshotLocked(snapshot: EnhanceQueueSnapshot) {
        try {
            val tmp = File(appContext.filesDir, "enhance-queue.tmp")
            tmp.writeText(json.encodeToString(EnhanceQueueSnapshot.serializer(), snapshot))
            if (!tmp.renameTo(storeFile)) {
                // renameTo can fail when the destination exists on some
                // filesystems; retry after deleting it, and log loudly
                // if the snapshot still cannot be persisted.
                storeFile.delete()
                if (!tmp.renameTo(storeFile)) {
                    logcat(LogPriority.ERROR) {
                        "Enhance queue snapshot could not be renamed into place"
                    }
                }
            }
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Enhance queue snapshot write failed" }
        }
    }

    private fun updateJob(
        jobId: String,
        flushSynchronously: Boolean = false,
        transform: (EnhanceJob) -> EnhanceJob,
    ) {
        mutate(flushSynchronously = flushSynchronously) { snap ->
            snap.copy(jobs = snap.jobs.map { if (it.id == jobId) transform(it) else it })
        }
    }

    private fun updateJobIfRunning(jobId: String, transform: (EnhanceJob) -> EnhanceJob) {
        mutate { snap ->
            snap.copy(
                jobs = snap.jobs.map {
                    if (it.id == jobId && it.state == EnhanceJobState.RUNNING) {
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
                Intent(appContext, EnhanceQueueService::class.java),
            )
            foregroundServiceFailed = false
        } catch (e: Exception) {
            // Includes ForegroundServiceStartNotAllowedException on
            // Android 12+ background starts. The engine still runs
            // in-app; only background protection is lost.
            foregroundServiceFailed = true
            logcat(LogPriority.ERROR, e) {
                "Enhance queue foreground service start denied; " +
                    "queue continues in-app"
            }
        }
    }

    private fun stopService() {
        runCatching {
            appContext.stopService(Intent(appContext, EnhanceQueueService::class.java))
            NotificationManagerCompat.from(appContext)
                .cancel(EnhanceQueueService.NOTIFICATION_ID)
        }
    }

    private fun updateNotification(job: EnhanceJob) {
        runCatching {
            EnhanceQueueService.ensureChannel(appContext)
            val eta = etaSeconds(job)
            val etaText = if (eta != null && eta > 0) {
                "~" + EnhanceLogic.formatEta(eta)
            } else {
                "—"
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
                EnhanceQueueService.CHANNEL_ID,
            ) {
                setSmallIcon(R.drawable.ic_ani)
                setOngoing(true)
                if (contentIntent != null) {
                    setContentIntent(contentIntent)
                }
                setShowWhen(false)
                setContentTitle(
                    appContext.stringResource(MR.strings.verse_enhance_notification_title),
                )
                setContentText(
                    appContext.stringResource(
                        MR.strings.verse_enhance_notification_progress,
                        job.pagesDone,
                        job.pagesTotal,
                        etaText,
                    ),
                )
                if (job.pagesTotal > 0) {
                    setProgress(job.pagesTotal, job.pagesDone, false)
                } else {
                    setProgress(0, 0, true)
                }
            }.build()
            NotificationManagerCompat.from(appContext)
                .notify(EnhanceQueueService.NOTIFICATION_ID, notification)
        }
    }

    companion object {
        private const val PAGE_RETRIES = 2
        private val RETRY_BACKOFF_MS = longArrayOf(2_000L, 5_000L)
        private const val PAGE_LOAD_TIMEOUT_MS = 60_000L
        private const val MAX_TERMINAL_JOBS = 100
        private const val MAX_PAGE_CONCURRENCY = 8
        private const val CHARGING_POLL_MS = 60_000L
        private const val CHARGING_POLL_STEP_MS = 2_000L
        private const val NO_MODEL_VERSION = "none"
        private const val MAX_PAGE_BYTES = 64L * 1024 * 1024
        private const val STREAM_BUFFER_BYTES = 64 * 1024

        fun newJob(
            mangaId: Long,
            sourceId: Long,
            workTitle: String,
            coverUrl: String?,
            chapterId: Long,
            chapterName: String,
            chapterNumber: Double,
            chapterUrl: String,
            config: EnhanceConfig,
            downloadOffline: Boolean = false,
            isAdult: Boolean = false,
            adultAllowed: Boolean = false,
            genres: List<String> = emptyList(),
        ): EnhanceJob {
            val now = System.currentTimeMillis()
            return EnhanceJob(
                id = UUID.randomUUID().toString(),
                workKey = "$sourceId/$mangaId",
                mangaId = mangaId,
                sourceId = sourceId,
                workTitle = workTitle,
                coverUrl = coverUrl,
                chapterId = chapterId,
                chapterName = chapterName,
                chapterNumber = chapterNumber,
                chapterUrl = chapterUrl,
                enhance = config.enhance,
                colorize = config.colorize,
                upscale = config.upscale,
                style = config.style.name,
                intensity = config.intensity,
                downloadOffline = downloadOffline,
                chargingOnly = config.chargingOnly,
                isAdult = isAdult,
                adultAllowed = adultAllowed,
                genres = genres,
                explicitPolicy = true,
                createdAt = now,
                updatedAt = now,
            )
        }
    }
}
