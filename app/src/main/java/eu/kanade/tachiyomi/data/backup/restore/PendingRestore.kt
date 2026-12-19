package eu.kanade.tachiyomi.data.backup.restore

import android.content.Context
import android.os.SystemClock
import androidx.core.net.toUri
import androidx.work.WorkInfo
import eu.kanade.tachiyomi.util.system.isMainProcess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import java.util.UUID

/**
 * A restore the user asked for that WorkManager does not own yet
 * (or owns, once [workId] is set). Persisted the moment Restore is
 * tapped, before any waiting, so leaving the screen — or the
 * process dying — during the wait can never silently abandon the
 * restore: the record is resumed on the next app start and on the
 * next restore-screen entry.
 *
 * Lifecycle: saved with no [workId] (pending) → the orchestrator
 * waits out foreign restore work, enqueues ours, and stores the
 * request id → the record is deleted when that work reaches a
 * terminal state or the orchestration terminally fails. Keeping
 * the id in the record is what lets a relaunched screen attach
 * its verdict to exactly its own work instead of guessing.
 *
 * [attemptedIds] keeps every enqueue attempt's request id, not
 * just the last one: an attempt that lands late (after the
 * enqueue grace window, or after a later attempt started) is
 * still adopted instead of being forgotten and duplicated by
 * another enqueue.
 */
data class PendingRestore(
    val uri: String,
    val requestedAtMs: Long,
    val workId: UUID? = null,
    val attemptedIds: Set<UUID> = emptySet(),
    /**
     * The restore finished but its clamped content-tier
     * write failed. Kept on the record (instead of clearing
     * it) so the partial outcome reaches the restore
     * screen even if WorkManager prunes the finished work
     * before the screen reads its output data.
     */
    val tierWriteFailed: Boolean = false,
)

object PendingRestoreStore {

    private const val PREFS_NAME = "verse_pending_restore"
    private const val KEY_URI = "uri"
    private const val KEY_REQUESTED_AT = "requested_at_ms"
    private const val KEY_WORK_ID = "work_id"
    private const val KEY_ATTEMPTED_IDS = "attempted_ids"
    private const val KEY_TIER_WRITE_FAILED = "tier_write_failed"

    fun save(context: Context, record: PendingRestore) {
        // commit(), not apply(): the record must be on disk before
        // the wait begins, or a process death right after the tap
        // could still lose it.
        prefs(context).edit()
            .putString(KEY_URI, record.uri)
            .putLong(KEY_REQUESTED_AT, record.requestedAtMs)
            .putString(KEY_WORK_ID, record.workId?.toString())
            .putString(KEY_ATTEMPTED_IDS, record.attemptedIds.joinToString(","))
            .putBoolean(KEY_TIER_WRITE_FAILED, record.tierWriteFailed)
            .commit()
    }

    fun load(context: Context): PendingRestore? {
        val prefs = prefs(context)
        val uri = prefs.getString(KEY_URI, null) ?: return null
        val workId = prefs.getString(KEY_WORK_ID, null)?.let {
            try {
                UUID.fromString(it)
            } catch (_: IllegalArgumentException) {
                null
            }
        }
        val attemptedIds = prefs.getString(KEY_ATTEMPTED_IDS, null)
            .orEmpty()
            .split(",")
            .mapNotNull { token ->
                try {
                    UUID.fromString(token.trim())
                } catch (_: IllegalArgumentException) {
                    null
                }
            }
            .toSet()
        return PendingRestore(
            uri = uri,
            requestedAtMs = prefs.getLong(KEY_REQUESTED_AT, 0L),
            workId = workId,
            attemptedIds = attemptedIds,
            tierWriteFailed = prefs.getBoolean(KEY_TIER_WRITE_FAILED, false),
        )
    }

    fun clear(context: Context) {
        prefs(context).edit().clear().commit()
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}

/**
 * App-scoped restore orchestration: waits out foreign restore
 * work, then enqueues the pending restore and records its work
 * id. Runs outside any screen's scope, so popping the restore
 * screen never cancels the wait. [resume] is idempotent and is
 * called on app start, on restore-screen entry, and when Restore
 * is tapped.
 */
object PendingRestoreResumer {

    private const val POLL_INTERVAL_MS = 500L
    private const val MAX_WAIT_MS = 10 * 60 * 1000L
    private const val MAX_POLL_FAILURES = 20
    private const val ENQUEUE_GRACE_POLLS = 20

    // Missing-work grace: WorkManager prunes finished work, so a
    // record whose work id never appears again must become
    // terminal instead of wedging in Waiting forever. The bound
    // is elapsed wall-clock time, like orchestrate's deadline:
    // slow WorkManager reads count toward it, so the grace
    // always settles within MAX_UNSEEN_MS of real time.
    private const val MAX_UNSEEN_MS = 2 * 60 * 1000L

    // A tierWriteFailed record carries a partial outcome
    // the restore screen has not read yet: it is exempt
    // from the unseen grace above and retained until the
    // screen reads it (and clears it on Done) or this
    // bound passes, whichever comes first. The bound
    // runs from the restore request time
    // ([PendingRestore.requestedAtMs]) — not from when
    // the tier write failed or the work finished — so a
    // restore requested long before it finished still
    // clears 7 days after the request. Clearing it on
    // the 2-minute grace would silently drop the
    // partial outcome when WorkManager prunes the
    // finished work before the screen reopens.
    private const val TIER_FAILED_RETENTION_MS = 7L * 24 * 60 * 60 * 1000

    /**
     * Whether [record]'s tierWriteFailed retention bound
     * has passed. The bound runs from the restore request
     * time, so every housekeeping path — the resumer's
     * and the restore screen's foreign-file one — clears
     * the record at the same moment.
     */
    fun tierFailedRetentionExpired(record: PendingRestore): Boolean {
        return System.currentTimeMillis() - record.requestedAtMs >=
            TIER_FAILED_RETENTION_MS
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var resumeJob: Job? = null

    fun resume(context: Context) {
        val appContext = context.applicationContext
        // Main process only, like the download-all
        // resume: App.onCreate also runs in the
        // :error_handler process, and two orchestrations
        // from two processes could enqueue the restore
        // twice. The synchronized check below only
        // dedupes within one process.
        if (!appContext.isMainProcess()) return
        // Check-and-set is atomic: screen entry and app start
        // can call resume() at the same moment, and two
        // orchestrations must never run side by side.
        synchronized(this) {
            if (resumeJob?.isActive == true) return
            val record = PendingRestoreStore.load(appContext) ?: return
            resumeJob = scope.launch {
                if (record.workId != null) {
                    clearIfTerminal(appContext, record.workId)
                } else {
                    orchestrate(appContext)
                }
            }
        }
    }

    /**
     * Already-enqueued work is WorkManager's; the only
     * housekeeping left is clearing the record once that work
     * is terminal, so a finished restore never blocks the next
     * one when its screen is never reopened. Work that is
     * missing entirely counts as terminal after a grace bound:
     * WorkManager prunes finished work, and without the bound
     * a pruned id would leave the record (and every other
     * file's screen) waiting on work that no longer exists.
     * A tierWriteFailed record is the one exception: its
     * partial outcome must survive pruning until the screen
     * reads it, bounded by [TIER_FAILED_RETENTION_MS]
     * counted from the restore request time.
     */
    private suspend fun clearIfTerminal(context: Context, workId: UUID) {
        // The unseen bound is a wall-clock deadline from the
        // first poll, not a poll count: slow reads shorten
        // the remaining grace instead of extending it.
        val unseenDeadlineMs = SystemClock.elapsedRealtime() + MAX_UNSEEN_MS
        while (true) {
            val record = PendingRestoreStore.load(context)
            if (record?.workId != workId) {
                // The record moved on while we polled: a fresh
                // ask supersedes this housekeeping.
                if (record != null && record.workId == null) {
                    orchestrate(context)
                }
                return
            }
            val info = try {
                BackupRestoreJob.restoreWorkInfos(context)
                    .firstOrNull { it.id == workId }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            when {
                info != null && info.state.isFinished -> {
                    val tierFailed = info.state == WorkInfo.State.SUCCEEDED &&
                        info.outputData.getBoolean(
                            BackupRestoreJob.TIER_WRITE_FAILED_KEY,
                            false,
                        )
                    if (tierFailed && record != null) {
                        if (tierFailedRetentionExpired(record)) {
                            // The retention bound passes
                            // here too, not only once
                            // WorkManager prunes the work:
                            // finished work can stay visible
                            // past the bound, and re-saving
                            // would retain the record until a
                            // restore screen next opens.
                            PendingRestoreStore.clear(context)
                        } else {
                            // Keep the record: the partial
                            // outcome must reach the restore
                            // screen even if WorkManager
                            // prunes this work before the
                            // screen reads it. The screen
                            // clears the record when it
                            // shows Done.
                            PendingRestoreStore.save(
                                context,
                                record.copy(tierWriteFailed = true),
                            )
                        }
                    } else {
                        PendingRestoreStore.clear(context)
                    }
                    return
                }

                info != null -> return

                else -> {
                    if (record?.tierWriteFailed == true) {
                        // Unseen work, but the record holds
                        // an unread partial outcome: retain
                        // it past the unseen grace. Only the
                        // screen reading it or the bound —
                        // 7 days from the restore request —
                        // clears it.
                        if (tierFailedRetentionExpired(record)) {
                            PendingRestoreStore.clear(context)
                        }
                        return
                    }
                    if (SystemClock.elapsedRealtime() >= unseenDeadlineMs) {
                        PendingRestoreStore.clear(context)
                        return
                    }
                    delay(POLL_INTERVAL_MS)
                }
            }
        }
    }

    private suspend fun orchestrate(context: Context) {
        // The wait bound is elapsed wall-clock time, not poll
        // cycles: slow WorkManager reads and enqueue grace
        // windows count toward it, so the orchestration
        // always settles within MAX_WAIT_MS of real time.
        val deadlineMs = SystemClock.elapsedRealtime() + MAX_WAIT_MS
        fun waitExpired(): Boolean = SystemClock.elapsedRealtime() >= deadlineMs
        var pollFailures = 0
        while (true) {
            val record = PendingRestoreStore.load(context) ?: return
            if (record.workId != null) return
            val infos = try {
                BackupRestoreJob.restoreWorkInfos(context)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                pollFailures++
                if (pollFailures > MAX_POLL_FAILURES || waitExpired()) {
                    logcat(LogPriority.ERROR, e) { "Pending restore poll failed" }
                    failTerminally(context)
                    return
                }
                delay(POLL_INTERVAL_MS)
                continue
            }
            pollFailures = 0
            // Adopt any earlier attempt that landed, however
            // late: a running or succeeded attempt is this ask's
            // restore, and enqueueing again would restore twice.
            // An attempt that finished failed or cancelled is
            // not adopted — a fresh enqueue below is correct.
            val adoptable = infos.firstOrNull { info ->
                info.id in record.attemptedIds &&
                    (!info.state.isFinished || info.state == WorkInfo.State.SUCCEEDED)
            }
            if (adoptable != null) {
                PendingRestoreStore.save(context, record.copy(workId = adoptable.id))
                return
            }
            if (infos.any { !it.state.isFinished }) {
                // Foreign work is running or queued. KEEP would
                // drop our enqueue, so wait it out (bounded by
                // the wall-clock deadline above).
                if (waitExpired()) {
                    failTerminally(context)
                    return
                }
                delay(POLL_INTERVAL_MS)
                continue
            }
            val workId = BackupRestoreJob.start(
                context = context,
                uri = record.uri.toUri(),
                options = RestoreOptions(),
            )
            // Persist the attempt before awaiting it, so a
            // process death mid-grace still adopts this id if
            // it lands after relaunch.
            val attempted = record.copy(attemptedIds = record.attemptedIds + workId)
            PendingRestoreStore.save(context, attempted)
            val adoptedId = awaitEnqueued(context, attempted.attemptedIds, deadlineMs)
            if (adoptedId != null) {
                val current = PendingRestoreStore.load(context) ?: return
                PendingRestoreStore.save(context, current.copy(workId = adoptedId))
                return
            }
            // No attempt landed: a foreign enqueue raced us and
            // KEEP dropped ours, or visibility is slower than
            // the grace window. Loop back: the adoption check
            // above still catches a late landing before any
            // new enqueue, and the wall-clock bound applies
            // across races.
            if (waitExpired()) {
                failTerminally(context)
                return
            }
            delay(POLL_INTERVAL_MS)
        }
    }

    /**
     * The attempted id to adopt once any attempt is visible as
     * running or succeeded, or null when other unfinished work
     * exists but no attempt does (KEEP dropped us), when
     * nothing appears within the grace window, or when the
     * orchestration's wall-clock deadline passes.
     */
    private suspend fun awaitEnqueued(
        context: Context,
        attemptedIds: Set<UUID>,
        deadlineMs: Long,
    ): UUID? {
        repeat(ENQUEUE_GRACE_POLLS) {
            if (SystemClock.elapsedRealtime() >= deadlineMs) return null
            val infos = try {
                BackupRestoreJob.restoreWorkInfos(context)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            val adoptable = infos.firstOrNull { info ->
                info.id in attemptedIds &&
                    (!info.state.isFinished || info.state == WorkInfo.State.SUCCEEDED)
            }
            if (adoptable != null) return adoptable.id
            if (infos.any { it.id !in attemptedIds && !it.state.isFinished }) return null
            delay(POLL_INTERVAL_MS)
        }
        return null
    }

    /**
     * The orchestration gave up (wait bound or repeated poll
     * failures): clear the record so the next launch does not
     * retry forever. A restore screen that is watching observes
     * the cleared record and shows Failed with Retry, which
     * re-saves a fresh record.
     */
    private fun failTerminally(context: Context) {
        PendingRestoreStore.clear(context)
    }
}
