package eu.kanade.tachiyomi.ui.reader.translate

import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.util.system.notificationBuilder
import logcat.LogPriority
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.system.logcat
import tachiyomi.i18n.MR
import tachiyomi.i18n.verse_translate_notification_title

/**
 * Foreground-service guard for the chapter-translation queue, mirroring
 * DownloadAllService: the engine lives in [TranslateQueueManager]'s app
 * scope; this service only holds foreground importance (dataSync) so
 * screen-off background limits do not kill a multi-chapter run. The
 * manager starts it when runnable work exists, stops it when the queue
 * is idle or only parked (WAITING_LIMIT/WAITING_AUTH), and updates the
 * progress notification (pages x/y + ETA) itself.
 */
class TranslateQueueService : Service() {

    override fun onCreate() {
        promote()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Every startForegroundService() call must be answered with
        // startForeground() promptly, including restarts of an already
        // created service, or the system kills the app with
        // ForegroundServiceDidNotStartInTimeException.
        promote()
        return START_NOT_STICKY
    }

    private fun promote() {
        val contentIntent = packageManager.getLaunchIntentForPackage(packageName)
            ?.let { launchIntent ->
                PendingIntent.getActivity(
                    this,
                    0,
                    launchIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            }
        val notification = notificationBuilder(Notifications.CHANNEL_TRANSLATE_PROGRESS) {
            setSmallIcon(R.drawable.ic_ani)
            setAutoCancel(false)
            setOngoing(true)
            setShowWhen(false)
            setContentTitle(stringResource(MR.strings.verse_translate_notification_title))
            setProgress(0, 0, true)
            if (contentIntent != null) {
                setContentIntent(contentIntent)
            }
        }.build()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    Notifications.ID_TRANSLATE_QUEUE,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
                )
            } else {
                startForeground(Notifications.ID_TRANSLATE_QUEUE, notification)
            }
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) {
                "Failed to promote TranslateQueueService to foreground"
            }
            stopSelf()
        }
    }

    override fun onTimeout(startId: Int) {
        logcat(LogPriority.ERROR) { "Translation queue foreground service timed out" }
        stopSelf()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        logcat(LogPriority.ERROR) { "Translation queue foreground service timed out" }
        stopSelf()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
