package eu.kanade.presentation.more.settings.screen.browse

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
import tachiyomi.i18n.ext_install_service_notif

/**
 * Foreground-service guard for bulk sources runs
 * ("Download all sources" and per-store installs).
 *
 * The run itself lives in [DownloadAllManager]'s app scope;
 * this service does no install work. It exists so the
 * process holds foreground importance for the whole run:
 * without it, screen-off background limits (MIUI/Samsung
 * cached-process kills, stricter from API 31) silently
 * abort the run between installs — the per-install
 * services only guard their own install step, not the
 * enabling, fetching, and downloading around them.
 *
 * The manager starts this service when the first bulk run
 * starts and stops it when the last one ends. If the
 * system still ends the service (dataSync budget on
 * API 35+, force-stop, extreme memory pressure), the
 * manager's persisted run record resumes the run on the
 * next app start, reconciling the system downloads the
 * dead process left behind — this service is the
 * prevention, the record is the recovery.
 */
class DownloadAllService : Service() {

    override fun onCreate() {
        val contentIntent = packageManager.getLaunchIntentForPackage(packageName)?.let { launchIntent ->
            PendingIntent.getActivity(
                this,
                0,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
        val notification = notificationBuilder(Notifications.CHANNEL_EXTENSIONS_UPDATE) {
            setSmallIcon(R.drawable.ic_ani)
            setAutoCancel(false)
            setOngoing(true)
            setShowWhen(false)
            setContentTitle(stringResource(MR.strings.ext_install_service_notif))
            setProgress(100, 100, true)
            if (contentIntent != null) {
                setContentIntent(contentIntent)
            }
        }.build()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    Notifications.ID_DOWNLOAD_ALL,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
                )
            } else {
                startForeground(Notifications.ID_DOWNLOAD_ALL, notification)
            }
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Failed to promote DownloadAllService to foreground" }
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_NOT_STICKY
    }

    // API 34 timeout callback: stop cleanly. The run
    // continues in-process without the guard; if the
    // process dies afterwards, the persisted run record
    // resumes it on the next start.
    override fun onTimeout(startId: Int) {
        logcat(LogPriority.ERROR) { "Download-all foreground service timed out by the system" }
        stopSelf()
    }

    // API 35+ timeout callback (dataSync budget): same
    // clean stop as the API 34 form.
    override fun onTimeout(startId: Int, fgsType: Int) {
        logcat(LogPriority.ERROR) { "Download-all foreground service timed out by the system" }
        stopSelf()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
