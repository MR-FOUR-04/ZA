package eu.kanade.tachiyomi.data.download.manga

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.lifecycle.asFlow
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.util.system.NetworkState
import eu.kanade.tachiyomi.util.system.activeNetworkState
import eu.kanade.tachiyomi.util.system.networkStateFlow
import eu.kanade.tachiyomi.util.system.notificationBuilder
import eu.kanade.tachiyomi.util.system.setForegroundSafely
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.download.service.DownloadPreferences
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.concurrent.TimeUnit

/**
 * This worker is used to manage the downloader. The system can decide to stop the worker, in
 * which case the downloader is also stopped. It's also stopped while there's no network available.
 *
 * Network loss does not end the download session: the worker stops the downloader and
 * reschedules itself behind a network constraint, so downloads resume on their own when
 * connectivity (or wifi, if required) returns.
 */
class MangaDownloadJob(context: Context, workerParams: WorkerParameters) : CoroutineWorker(context, workerParams) {

    private val downloadManager: MangaDownloadManager = Injekt.get()
    private val downloadPreferences: DownloadPreferences = Injekt.get()

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val notification = applicationContext.notificationBuilder(Notifications.CHANNEL_DOWNLOADER_PROGRESS) {
            setContentTitle(applicationContext.getString(tachiyomi.i18n.R.string.download_notifier_downloader_title))
            setSmallIcon(android.R.drawable.stat_sys_download)
        }.build()
        return ForegroundInfo(
            Notifications.ID_DOWNLOAD_CHAPTER_PROGRESS,
            notification,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            },
        )
    }

    override suspend fun doWork(): Result {
        // The queue is restored asynchronously at process start; without
        // waiting for it, a worker rescheduled after process death could
        // see an empty queue and give up before the restore lands.
        downloadManager.downloaderAwaitRestore()

        if (downloadManager.isUserPaused) {
            // A user pause raced this run's enqueue; stay paused until an
            // explicit user start.
            return Result.success()
        }
        if (downloadManager.queueState.value.isEmpty()) {
            return Result.success()
        }

        var lastState = applicationContext.activeNetworkState()
        var networkCheck = isNetworkOk(lastState, downloadPreferences.downloadOnlyOverWifi().get())

        if (!networkCheck) {
            // The network constraint normally keeps this worker from starting
            // offline; a wifi-only block can still reach here on a metered
            // connection, or connectivity dropped after dispatch.
            downloadManager.downloaderStop(networkReason(lastState))
            return networkBlockedResult(lastState)
        }

        val started = downloadManager.downloaderStart()
        if (!started && !downloadManager.isRunning) {
            return Result.failure()
        }

        try {
            setForegroundSafely()

            coroutineScope {
                val networkWatcher = launch {
                    // A watcher failure must not fail the worker (terminal)
                    // while the downloader keeps running unwatched; the
                    // poll below remains the fallback.
                    try {
                        combine(
                            applicationContext.networkStateFlow(),
                            downloadPreferences.downloadOnlyOverWifi().changes(),
                        ) { state, requireWifi -> state to requireWifi }
                            .collect { (state, requireWifi) ->
                                lastState = state
                                val ok = isNetworkOk(state, requireWifi)
                                if (!ok && downloadManager.isRunning) {
                                    downloadManager.downloaderStop(networkReason(state))
                                }
                                networkCheck = ok
                            }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logcat(LogPriority.ERROR, e) { "Network watcher failed" }
                    }
                }

                // Keep the worker running while downloads are active and the
                // network allows them. The watcher above reacts immediately;
                // re-checking directly as well covers the gap where
                // networkStateFlow never emits (no default network at
                // registration time).
                while (!isStopped && downloadManager.isRunning && networkCheck) {
                    delay(500)
                    lastState = applicationContext.activeNetworkState()
                    val ok = isNetworkOk(lastState, downloadPreferences.downloadOnlyOverWifi().get())
                    if (!ok && downloadManager.isRunning) {
                        downloadManager.downloaderStop(networkReason(lastState))
                    }
                    networkCheck = ok
                }

                networkWatcher.cancel()
            }
        } catch (e: CancellationException) {
            // CoroutineWorker.onStopped is final, so a system stop (constraint
            // loss, foreground-service limits, unique-work replace/cancel)
            // surfaces here as cancellation. Settle the downloader without
            // touching WorkManager scheduling so the work can be rescheduled;
            // a downloader that stopped itself (pause/completion) is already
            // settled and this is a no-op.
            if (downloadManager.isRunning) {
                downloadManager.downloaderStopForWorkerStop()
            }
            // If this cancellation came from the downloader's own error
            // stop cancelling this work while the network is down,
            // WorkManager will not reschedule cancelled work, so enqueue
            // the network resume explicitly. The user-pause latch inside
            // networkBlockedResult keeps explicit user cancels cancelled.
            val state = applicationContext.activeNetworkState()
            if (!isNetworkOk(state, downloadPreferences.downloadOnlyOverWifi().get())) {
                networkBlockedResult(state)
            }
            throw e
        }

        // Re-evaluate the network directly: a download that errored on
        // network loss stops the downloader (and cancels this work)
        // possibly before the watcher or the poll above flips
        // networkCheck, and cancelled work is never rescheduled.
        lastState = applicationContext.activeNetworkState()
        networkCheck = isNetworkOk(lastState, downloadPreferences.downloadOnlyOverWifi().get())
        if (!networkCheck) {
            if (!downloadManager.isUserPaused) {
                downloadManager.downloaderStop(networkReason(lastState))
            }
            return networkBlockedResult(lastState)
        }

        if (isStopped) {
            if (downloadManager.isRunning) {
                downloadManager.downloaderStopForWorkerStop()
            }
            // WorkManager ignores the result of a stopped worker and
            // reschedules work stopped by the system; work stopped by an
            // explicit cancel stays cancelled.
            return Result.success()
        }

        return Result.success()
    }

    private fun isNetworkOk(state: NetworkState, requireWifi: Boolean): Boolean {
        return state.isOnline && (!requireWifi || state.isWifi)
    }

    private fun networkReason(state: NetworkState): String {
        return applicationContext.getString(
            if (state.isOnline) {
                tachiyomi.i18n.R.string.download_notifier_text_only_wifi
            } else {
                tachiyomi.i18n.R.string.download_notifier_no_network
            },
        )
    }

    /**
     * Reschedules this worker for when the network allows downloads again.
     *
     * A fresh request replaces this one instead of returning [Result.retry]:
     * its network constraint makes it run as soon as connectivity returns,
     * with no backoff growth across repeated network drops. Whenever any
     * network is connected the CONNECTED constraint may already be met
     * (a wifi-only block, or an unvalidated default network beside a
     * validated one), so those blocks wait out a short fixed delay
     * instead of spinning on the satisfied constraint; only a fully
     * disconnected device enqueues with no delay and lets the
     * constraint itself hold the work.
     */
    private fun networkBlockedResult(state: NetworkState): Result {
        if (downloadManager.isUserPaused || !downloadManager.hasPendingDownloads) {
            return Result.success()
        }
        enqueue(applicationContext, if (state.isConnected) NETWORK_BLOCKED_RESTART_DELAY_SECONDS else 0)
        if (downloadManager.isUserPaused) {
            // A user pause landed while the resume was being enqueued;
            // cancel it again so the pause wins over the resume.
            stop(applicationContext)
        }
        return Result.success()
    }

    companion object {
        private const val TAG = "MangaDownloader"
        private const val NETWORK_BLOCKED_RESTART_DELAY_SECONDS = 30L

        fun start(context: Context) {
            enqueue(context, 0)
        }

        private fun enqueue(context: Context, initialDelaySeconds: Long) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = OneTimeWorkRequestBuilder<MangaDownloadJob>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .setInitialDelay(initialDelaySeconds, TimeUnit.SECONDS)
                .addTag(TAG)
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork(TAG, ExistingWorkPolicy.REPLACE, request)
        }

        fun stop(context: Context) {
            WorkManager.getInstance(context)
                .cancelUniqueWork(TAG)
        }

        fun isRunning(context: Context): Boolean {
            return WorkManager.getInstance(context)
                .getWorkInfosForUniqueWork(TAG)
                .get()
                .let { list -> list.count { it.state == WorkInfo.State.RUNNING } == 1 }
        }

        fun isRunningFlow(context: Context): Flow<Boolean> {
            return WorkManager.getInstance(context)
                .getWorkInfosForUniqueWorkLiveData(TAG)
                .asFlow()
                .map { list -> list.count { it.state == WorkInfo.State.RUNNING } == 1 }
        }

        /**
         * True while the unique work is running or waiting to run
         * (enqueued behind its network constraint). UI-facing only:
         * [isRunning] stays RUNNING-only so explicit starts still go
         * through the constrained enqueue instead of starting the
         * downloader directly past the network check.
         */
        fun isActiveFlow(context: Context): Flow<Boolean> {
            return WorkManager.getInstance(context)
                .getWorkInfosForUniqueWorkLiveData(TAG)
                .asFlow()
                .map { list ->
                    list.any {
                        it.state == WorkInfo.State.RUNNING ||
                            it.state == WorkInfo.State.ENQUEUED ||
                            it.state == WorkInfo.State.BLOCKED
                    }
                }
        }
    }
}
