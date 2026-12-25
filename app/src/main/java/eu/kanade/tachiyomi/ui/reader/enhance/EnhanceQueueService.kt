package eu.kanade.tachiyomi.ui.reader.enhance

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.util.system.notificationBuilder
import logcat.LogPriority
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.system.logcat
import tachiyomi.i18n.MR
import tachiyomi.i18n.verse_enhance_notification_title

/**
 * Foreground-service guard for the chapter enhance/colorize queue,
 * mirroring TranslateQueueService: the engine lives in
 * [EnhanceQueueManager]'s app scope; this service only holds foreground
 * importance (dataSync) so screen-off background limits do not kill a
 * multi-chapter on-device processing run. The manager starts it when
 * runnable work exists, stops it when the queue is idle or only parked
 * (WAITING_PACK/WAITING_CHARGING), and updates the progress
 * notification (pages x/y + ETA) itself.
 *
 * Owns its notification channel/id so Notifications.kt stays untouched.
 */
class EnhanceQueueService : Service() {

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
        ensureChannel(this)
        val contentIntent = packageManager.getLaunchIntentForPackage(packageName)
            ?.let { launchIntent ->
                PendingIntent.getActivity(
                    this,
                    0,
                    launchIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            }
        val notification = notificationBuilder(CHANNEL_ID) {
            setSmallIcon(R.drawable.ic_ani)
            setAutoCancel(false)
            setOngoing(true)
            setShowWhen(false)
            setContentTitle(stringResource(MR.strings.verse_enhance_notification_title))
            setProgress(0, 0, true)
            if (contentIntent != null) {
                setContentIntent(contentIntent)
            }
        }.build()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) {
                "Failed to promote EnhanceQueueService to foreground"
            }
            stopSelf()
        }
    }

    override fun onTimeout(startId: Int) {
        logcat(LogPriority.ERROR) { "Enhance queue foreground service timed out" }
        stopSelf()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        logcat(LogPriority.ERROR) { "Enhance queue foreground service timed out" }
        stopSelf()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val CHANNEL_ID = "verse_enhance_progress"
        const val NOTIFICATION_ID = -1101

        /** Creates the progress channel (idempotent; minSdk 26 has channels). */
        fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val manager = context.getSystemService(NotificationManager::class.java)
                ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) != null) return
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.stringResource(MR.strings.verse_enhance_notification_title),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }
}
