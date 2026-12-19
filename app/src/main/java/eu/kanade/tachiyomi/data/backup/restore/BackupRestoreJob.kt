package eu.kanade.tachiyomi.data.backup.restore

import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import androidx.core.net.toUri
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import eu.kanade.tachiyomi.data.backup.BackupNotifier
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.util.system.cancelNotification
import eu.kanade.tachiyomi.util.system.isRunning
import eu.kanade.tachiyomi.util.system.workManager
import kotlinx.coroutines.CancellationException
import logcat.LogPriority
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.system.logcat
import tachiyomi.i18n.MR
import tachiyomi.i18n.restoring_backup_canceled
import java.util.UUID

class BackupRestoreJob(private val context: Context, workerParams: WorkerParameters) :
    CoroutineWorker(context, workerParams) {

    private val notifier = BackupNotifier(context)

    override suspend fun doWork(): Result {
        val uri = inputData.getString(LOCATION_URI_KEY)?.toUri()

        if (uri == null) {
            return Result.failure()
        }

        val isSync = inputData.getBoolean(SYNC_KEY, false)

        try {
            setForeground(getForegroundInfo())
        } catch (e: IllegalStateException) {
            logcat(LogPriority.ERROR, e) { "Not allowed to run on foreground service" }
        }

        return try {
            // Decoded inside the try: persisted input can be malformed or
            // from an older build, and a decode failure must reach the
            // error notification below instead of failing silently.
            val options = inputData.getBooleanArray(OPTIONS_KEY)
                ?.let { RestoreOptions.fromBooleanArray(it) }
                ?: return Result.failure()
            val tierWriteFailed = BackupRestorer(context, notifier, isSync)
                .restore(uri, options)
            // The partial flag rides the work's output
            // data, matched to this request by work id
            // through the pending-restore record, so the
            // restore screen can name it on Done.
            Result.success(
                workDataOf(TIER_WRITE_FAILED_KEY to tierWriteFailed),
            )
        } catch (e: Exception) {
            if (e is CancellationException) {
                notifier.showRestoreError(context.stringResource(MR.strings.restoring_backup_canceled))
                // Rethrow so WorkManager marks the work CANCELLED:
                // a cancelled restore must never report success.
                throw e
            } else {
                logcat(LogPriority.ERROR, e)
                notifier.showRestoreError(e.message)
                Result.failure()
            }
        } finally {
            context.cancelNotification(Notifications.ID_RESTORE_PROGRESS)
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        return ForegroundInfo(
            Notifications.ID_RESTORE_PROGRESS,
            notifier.showRestoreProgress().build(),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            },
        )
    }

    companion object {
        /** Output-data key: the clamped tier write failed. */
        const val TIER_WRITE_FAILED_KEY = "tier_write_failed"

        fun isRunning(context: Context): Boolean {
            return context.workManager.isRunning(TAG)
        }

        /**
         * Snapshot of restore work known to WorkManager, newest
         * last. Blocking; call off the main thread. Lets a caller
         * tell its own restore apart from an older finished one
         * by work id.
         */
        fun restoreWorkInfos(context: Context): List<WorkInfo> {
            return context.workManager.getWorkInfosByTag(TAG).get()
        }

        /**
         * Enqueues the restore and returns the request's work id,
         * so callers match completion to exactly this request
         * instead of guessing by exclusion. With KEEP, an enqueue
         * made while other restore work exists is dropped and the
         * returned id never appears in [restoreWorkInfos] — callers
         * that must not lose the request wait for existing work to
         * finish first and verify the id landed.
         */
        fun start(
            context: Context,
            uri: Uri,
            options: RestoreOptions,
            sync: Boolean = false,
        ): UUID {
            val inputData = workDataOf(
                LOCATION_URI_KEY to uri.toString(),
                SYNC_KEY to sync,
                OPTIONS_KEY to options.asBooleanArray(),
            )
            val request = OneTimeWorkRequestBuilder<BackupRestoreJob>()
                .addTag(TAG)
                .setInputData(inputData)
                .build()
            context.workManager.enqueueUniqueWork(TAG, ExistingWorkPolicy.KEEP, request)
            return request.id
        }

        fun stop(context: Context) {
            context.workManager.cancelUniqueWork(TAG)
        }
    }
}

private const val TAG = "BackupRestore"

private const val LOCATION_URI_KEY = "location_uri" // String

private const val SYNC_KEY = "sync" // Boolean
private const val OPTIONS_KEY = "options" // BooleanArray
