package eu.kanade.tachiyomi.ui.reader.translate

import android.app.PendingIntent
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.util.system.notificationBuilder
import eu.kanade.tachiyomi.util.system.setForegroundSafely
import kotlinx.coroutines.CancellationException
import logcat.LogPriority
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.system.logcat
import tachiyomi.i18n.MR
import tachiyomi.i18n.verse_translate_notification_title
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * One-time delayed wake-up scheduled by [TranslateQueueManager] when the
 * queue holds only WAITING_LIMIT jobs: fires at the earliest daily-quota
 * reset (network constraint), flips due jobs back to QUEUED and restarts
 * the engine, even if the app process was dead in between.
 *
 * The worker runs in the foreground (long-running worker, dataSync) and
 * awaits the engine drain, so resumed chapters reliably complete in the
 * background instead of racing process reaping after a fire-and-forget
 * kick. It is deliberately NOT expedited work: expedited requests cannot
 * carry the initial delay until the quota reset, so scheduling one would
 * be rejected; foreground promotion at fire time is the supported path,
 * with the queue's own foreground service as a second guard. If
 * foreground promotion is denied (quota/background restrictions),
 * [setForegroundSafely] logs and the drain still proceeds best-effort.
 */
class TranslateResumeWorker(
    context: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(context, workerParams) {

    override suspend fun doWork(): Result {
        return try {
            setForegroundSafely()
            Injekt.get<TranslateQueueManager>().onResumeWakeAndDrain()
            Result.success()
        } catch (e: CancellationException) {
            // System stopped the worker; the engine lives in the queue
            // manager's scope (guarded by its foreground service) and
            // any remaining work resumes on next wake/app open.
            throw e
        } catch (e: Exception) {
            // DI/engine not ready in this process yet: let WorkManager
            // retry with backoff instead of silently losing the wake-up.
            // (Opening the app also re-checks due jobs, so this is a
            // belt-and-braces path, not the only resume route.)
            logcat(LogPriority.ERROR, e) { "TranslateResumeWorker failed; will retry" }
            Result.retry()
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val contentIntent = applicationContext.packageManager
            .getLaunchIntentForPackage(applicationContext.packageName)
            ?.let { launchIntent ->
                PendingIntent.getActivity(
                    applicationContext,
                    0,
                    launchIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            }
        val notification = applicationContext
            .notificationBuilder(Notifications.CHANNEL_TRANSLATE_PROGRESS) {
                setSmallIcon(R.drawable.ic_ani)
                setOngoing(true)
                setShowWhen(false)
                setContentTitle(
                    applicationContext.stringResource(
                        MR.strings.verse_translate_notification_title,
                    ),
                )
                setProgress(0, 0, true)
                if (contentIntent != null) {
                    setContentIntent(contentIntent)
                }
            }
            .build()
        return ForegroundInfo(
            Notifications.ID_TRANSLATE_RESUME,
            notification,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            },
        )
    }

    companion object {
        const val TAG = "translate-queue-resume"
    }
}
