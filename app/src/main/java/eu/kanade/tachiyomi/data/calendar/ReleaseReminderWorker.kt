package eu.kanade.tachiyomi.data.calendar

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import eu.kanade.domain.source.service.SourcePreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import mihon.domain.extension.manga.model.MangaContentTier
import tachiyomi.domain.calendar.ReleaseReminderPlanner
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Release-reminder sweep. Two chained shapes, both inexact
 * WorkManager work — no SCHEDULE_EXACT_ALARM, no wake locks:
 *
 * - a periodic sweep (12h, network) that refreshes the AniList
 *   cache and posts anything due;
 * - a one-time wake at the next due reminder/digest computed by
 *   [ReleaseReminderPlanner], rescheduled after every run.
 *
 * WorkManager survives reboot and process death; OEM battery
 * killers can still delay it, which the settings copy states
 * plainly. The dedupe ledger in [CalendarPreferences] makes
 * every reminder fire at most once however often this runs:
 * runs serialize on [runMutex] and claim ledger keys atomically
 * before posting, rolling the claim back if nothing posted.
 */
class ReleaseReminderWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val preferences = CalendarPreferences()
        val airingOn = preferences.airingReminders().get()
        val digestOn = preferences.mangaDigest().get()
        if (!airingOn && !digestOn) {
            // Both opt-ins off: stop everything, periodic sweep
            // included. setup() re-creates it if the user opts in
            // again; a 12h wakeup for a disabled feature is waste.
            val workManager = WorkManager.getInstance(applicationContext)
            workManager.cancelUniqueWork(WORK_NAME_NEXT)
            workManager.cancelUniqueWork(WORK_NAME_SWEEP)
            return Result.success()
        }
        // The periodic sweep and the one-time wake are different
        // unique works and can overlap; serialize the whole
        // plan-claim-post cycle so they cannot double-post.
        return runMutex.withLock {
            try {
                preferences.lastWorkerRunMs().set(System.currentTimeMillis())
                val adultVisible = Injekt.get<SourcePreferences>()
                    .mangaContentTier() == MangaContentTier.ALL
                val settings = preferences.reminderSettings(adultVisible)
                val sweep = inputData.getBoolean(KEY_SWEEP, false)
                val data = ReleaseCalendarRepository().load(forceRefresh = sweep)
                val now = System.currentTimeMillis()
                val zone = ZoneId.systemDefault()
                val plan = ReleaseReminderPlanner.plan(
                    items = data.items,
                    settings = settings,
                    notifiedKeys = preferences.notifiedKeys().get(),
                    nowMs = now,
                    zone = zone,
                )
                val quietNow = settings.quietHours.contains(now, zone)
                val notifier = ReleaseNotifier(applicationContext, preferences)

                // Claim before posting: only keys this run won may
                // post. A denied permission claims nothing, so the
                // reminder is not burned forever; a post that
                // reports failure (or throws) releases its claim.
                if (hasNotificationPermission()) {
                    val airingKeys = plan.airingDue.associateWith { plan.airingKey(it) }
                    val claimed = preferences.claimNotified(
                        airingKeys.values + listOfNotNull(plan.digestKey),
                    )
                    // Keys whose notification actually posted. An
                    // exception after a successful post (e.g. the
                    // digest throws after airing posted) must release
                    // only the unposted claims, or the posted ones
                    // would fire again on the retry.
                    val posted = mutableSetOf<String>()
                    try {
                        val dueAiring = plan.airingDue.filter {
                            airingKeys[it] in claimed
                        }
                        if (dueAiring.isNotEmpty()) {
                            if (notifier.notifyAiring(dueAiring, quietNow)) {
                                posted += dueAiring.mapNotNull { airingKeys[it] }
                            } else {
                                preferences.releaseNotified(
                                    dueAiring.mapNotNull { airingKeys[it] },
                                )
                            }
                        }
                        val digestKey = plan.digestKey
                        if (digestKey != null && digestKey in claimed &&
                            plan.digestDue.isNotEmpty()
                        ) {
                            if (notifier.notifyDigest(plan.digestDue, quietNow)) {
                                posted += digestKey
                            } else {
                                preferences.releaseNotified(listOf(digestKey))
                            }
                        }
                    } catch (e: CancellationException) {
                        preferences.releaseNotified(claimed - posted)
                        throw e
                    } catch (e: Exception) {
                        preferences.releaseNotified(claimed - posted)
                        throw e
                    }
                }
                preferences.pruneNotified(now)
                scheduleNext(applicationContext, plan.nextWakeAtMs, now)
                Result.success()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Transient failures (DB busy, network) retry with
                // backoff; the ledger prevents duplicate posts.
                if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.failure()
            }
        }
    }

    private fun hasNotificationPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                applicationContext,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED

    companion object {
        private const val WORK_NAME_SWEEP = "verse_release_reminder_sweep"
        private const val WORK_NAME_NEXT = "verse_release_reminder_next"
        private const val KEY_SWEEP = "sweep"
        private const val MAX_ATTEMPTS = 3

        /** Serializes overlapping sweep/wake runs in-process. */
        private val runMutex = Mutex()

        /** Last runSoon setup, for tap debouncing. */
        private val lastRunSoonAtMs = AtomicLong(0L)

        /**
         * Idempotent setup that never does heavy work itself and
         * does not queue an immediate full sweep on every app
         * start or settings tap:
         *
         * - both opt-ins off: cancels periodic + one-time work;
         * - otherwise (re)arms the 12h periodic sweep;
         * - [runSoon] (a toggle/quiet-hours/mute change) queues one
         *   debounced run a few seconds out, coalescing rapid
         *   taps — it reads the latest preferences when it runs;
         * - plain setup (app start) only queues a run when the
         *   chain looks dead (no worker run for [STALE_CHAIN_MS]),
         *   with KEEP so an already-scheduled wake is untouched.
         */
        fun setup(context: Context, runSoon: Boolean = false) {
            val preferences = CalendarPreferences()
            val workManager = WorkManager.getInstance(context)
            if (!preferences.airingReminders().get() &&
                !preferences.mangaDigest().get()
            ) {
                workManager.cancelUniqueWork(WORK_NAME_NEXT)
                workManager.cancelUniqueWork(WORK_NAME_SWEEP)
                return
            }
            val sweep = PeriodicWorkRequestBuilder<ReleaseReminderWorker>(
                12,
                TimeUnit.HOURS,
                1,
                TimeUnit.HOURS,
            )
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build(),
                )
                .setInputData(workDataOf(KEY_SWEEP to true))
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
                .build()
            workManager.enqueueUniquePeriodicWork(
                WORK_NAME_SWEEP,
                ExistingPeriodicWorkPolicy.UPDATE,
                sweep,
            )
            if (runSoon) {
                val now = System.currentTimeMillis()
                val last = lastRunSoonAtMs.get()
                if (now - last < RUN_SOON_DEBOUNCE_MS) {
                    // A run is already queued from a tap moments
                    // ago; it will read the newest preferences.
                    return
                }
                if (!lastRunSoonAtMs.compareAndSet(last, now)) {
                    return
                }
                val soon = OneTimeWorkRequestBuilder<ReleaseReminderWorker>()
                    .setInitialDelay(RUN_SOON_DELAY_MS, TimeUnit.MILLISECONDS)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                    .build()
                workManager.enqueueUniqueWork(
                    WORK_NAME_NEXT,
                    ExistingWorkPolicy.REPLACE,
                    soon,
                )
            } else {
                val lastRun = preferences.lastWorkerRunMs().get()
                if (System.currentTimeMillis() - lastRun > STALE_CHAIN_MS) {
                    val revive = OneTimeWorkRequestBuilder<ReleaseReminderWorker>()
                        .setInitialDelay(REVIVE_DELAY_MS, TimeUnit.MILLISECONDS)
                        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                        .build()
                    // KEEP: never disturb a wake already scheduled.
                    workManager.enqueueUniqueWork(
                        WORK_NAME_NEXT,
                        ExistingWorkPolicy.KEEP,
                        revive,
                    )
                }
            }
        }

        private fun scheduleNext(context: Context, nextWakeAtMs: Long?, nowMs: Long) {
            if (nextWakeAtMs == null) return
            val delayMs = (nextWakeAtMs - nowMs).coerceAtLeast(MIN_DELAY_MS)
            val request = OneTimeWorkRequestBuilder<ReleaseReminderWorker>()
                .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                .build()
            // APPEND_OR_REPLACE: this runs inside the current
            // unique work; REPLACE would cancel the running worker
            // itself, appending chains the wake after it finishes.
            WorkManager.getInstance(context).enqueueUniqueWork(
                WORK_NAME_NEXT,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                request,
            )
        }

        private const val MIN_DELAY_MS = 60_000L
        private const val RUN_SOON_DELAY_MS = 15_000L
        private const val RUN_SOON_DEBOUNCE_MS = 60_000L
        private const val REVIVE_DELAY_MS = 60_000L
        private const val STALE_CHAIN_MS = 6L * 60 * 60 * 1000
    }
}
