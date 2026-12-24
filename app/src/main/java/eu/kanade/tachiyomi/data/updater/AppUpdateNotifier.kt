package eu.kanade.tachiyomi.data.updater

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.net.toUri
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.notification.NotificationReceiver
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.util.system.notificationBuilder
import eu.kanade.tachiyomi.util.system.notify
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.domain.release.model.Release
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_cancel
import tachiyomi.i18n.action_download
import tachiyomi.i18n.action_install
import tachiyomi.i18n.action_retry
import tachiyomi.i18n.update_check_notification_download_complete
import tachiyomi.i18n.update_check_notification_download_error
import tachiyomi.i18n.update_check_notification_download_in_progress
import tachiyomi.i18n.update_check_notification_update_available
import tachiyomi.i18n.verse_tamper_title
import tachiyomi.i18n.verse_update_blocked_tamper
import tachiyomi.i18n.verse_update_verify_failed_message
import tachiyomi.i18n.verse_update_verify_failed_title
import tachiyomi.i18n.whats_new

internal class AppUpdateNotifier(private val context: Context) {

    private val notificationBuilder = context.notificationBuilder(Notifications.CHANNEL_APP_UPDATE)

    /**
     * Call to show notification.
     *
     * @param id id of the notification channel.
     */
    private fun NotificationCompat.Builder.show(id: Int = Notifications.ID_APP_UPDATER) {
        context.notify(id, build())
    }

    fun cancel() {
        NotificationReceiver.dismissNotification(context, Notifications.ID_APP_UPDATER)
    }

    /** Cancels the install prompt, e.g. after verification refused the file. */
    fun cancelInstallPrompt() {
        NotificationReceiver.dismissNotification(context, Notifications.ID_APP_UPDATE_PROMPT)
    }

    @SuppressLint("LaunchActivityFromNotification")
    fun promptUpdate(release: Release) {
        val updateIntent = NotificationReceiver.downloadAppUpdatePendingBroadcast(
            context,
            release.downloadLink,
            release.version,
        )

        // Official site only, never a raw release URL (owner rule:
        // no external-website leads except asgardverse.com).
        val releaseIntent = Intent(Intent.ACTION_VIEW, OFFICIAL_UPDATE_URL.toUri()).run {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            PendingIntent.getActivity(
                context,
                release.hashCode(),
                this,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        with(notificationBuilder) {
            setContentTitle(context.stringResource(MR.strings.update_check_notification_update_available))
            setContentText(release.version)
            setSmallIcon(android.R.drawable.stat_sys_download_done)
            setContentIntent(updateIntent)

            clearActions()
            addAction(
                android.R.drawable.stat_sys_download_done,
                context.stringResource(MR.strings.action_download),
                updateIntent,
            )
            addAction(
                R.drawable.ic_info_24dp,
                context.stringResource(MR.strings.whats_new),
                releaseIntent,
            )
        }
        notificationBuilder.show()
    }

    /**
     * Call when apk download starts.
     *
     * @param title tile of notification.
     */
    fun onDownloadStarted(title: String? = null): NotificationCompat.Builder {
        with(notificationBuilder) {
            title?.let { setContentTitle(title) }
            setContentText(
                context.stringResource(MR.strings.update_check_notification_download_in_progress),
            )
            setSmallIcon(android.R.drawable.stat_sys_download)
            setOngoing(true)

            clearActions()
            addAction(
                R.drawable.ic_close_24dp,
                context.stringResource(MR.strings.action_cancel),
                NotificationReceiver.cancelDownloadAppUpdatePendingBroadcast(context),
            )
        }
        notificationBuilder.show()
        return notificationBuilder
    }

    /**
     * Call when apk download progress changes.
     *
     * @param progress progress of download (xx%/100).
     */
    fun onProgressChange(progress: Int) {
        with(notificationBuilder) {
            setProgress(100, progress, false)
            setOnlyAlertOnce(true)
        }
        notificationBuilder.show()
    }

    /**
     * Call when apk download is finished. The install action routes
     * through [NotificationReceiver], which re-verifies the downloaded
     * file via [AppUpdateDownloadJob.install] before any installer
     * intent fires; the notification never carries a direct installer
     * intent for a file that could have been swapped since the
     * download-time verification.
     */
    fun promptInstall() {
        val installIntent = NotificationReceiver.installAppUpdatePendingBroadcast(context)
        with(notificationBuilder) {
            setContentText(context.stringResource(MR.strings.update_check_notification_download_complete))
            setSmallIcon(android.R.drawable.stat_sys_download_done)
            setOnlyAlertOnce(false)
            setProgress(0, 0, false)
            setContentIntent(installIntent)
            setOngoing(true)

            clearActions()
            addAction(
                R.drawable.ic_system_update_alt_white_24dp,
                context.stringResource(MR.strings.action_install),
                installIntent,
            )
            addAction(
                R.drawable.ic_close_24dp,
                context.stringResource(MR.strings.action_cancel),
                NotificationReceiver.dismissNotificationPendingBroadcast(
                    context,
                    Notifications.ID_APP_UPDATE_PROMPT,
                ),
            )
        }
        notificationBuilder.show(Notifications.ID_APP_UPDATE_PROMPT)
    }

    /**
     * Call when the downloaded apk does not match the safety code the
     * backend published. The file has already been deleted; the user
     * is told plainly and offered a fresh download.
     *
     * @param url web location of apk to download again.
     */
    fun onVerificationFailed(url: String) {
        val message = context.stringResource(MR.strings.verse_update_verify_failed_message)
        with(notificationBuilder) {
            setContentTitle(context.stringResource(MR.strings.verse_update_verify_failed_title))
            setContentText(message)
            setStyle(NotificationCompat.BigTextStyle().bigText(message))
            setSmallIcon(R.drawable.ic_warning_white_24dp)
            setOnlyAlertOnce(false)
            setProgress(0, 0, false)

            clearActions()
            addAction(
                R.drawable.ic_refresh_24dp,
                context.stringResource(MR.strings.action_retry),
                NotificationReceiver.downloadAppUpdatePendingBroadcast(context, url),
            )
            addAction(
                R.drawable.ic_close_24dp,
                context.stringResource(MR.strings.action_cancel),
                NotificationReceiver.dismissNotificationPendingBroadcast(context, Notifications.ID_APP_UPDATE_ERROR),
            )
        }
        notificationBuilder.show(Notifications.ID_APP_UPDATE_ERROR)
    }

    /**
     * Call when an update download finished inside a copy of Verse that
     * failed the signing-certificate self-check. The file has already
     * been deleted; updates stay off in this copy, so there is no
     * retry action.
     */
    fun onUpdateBlocked() {
        val message = context.stringResource(MR.strings.verse_update_blocked_tamper)
        with(notificationBuilder) {
            setContentTitle(context.stringResource(MR.strings.verse_tamper_title))
            setContentText(message)
            setStyle(NotificationCompat.BigTextStyle().bigText(message))
            setSmallIcon(R.drawable.ic_warning_white_24dp)
            setOnlyAlertOnce(false)
            setProgress(0, 0, false)

            clearActions()
            addAction(
                R.drawable.ic_close_24dp,
                context.stringResource(MR.strings.action_cancel),
                NotificationReceiver.dismissNotificationPendingBroadcast(context, Notifications.ID_APP_UPDATE_ERROR),
            )
        }
        notificationBuilder.show(Notifications.ID_APP_UPDATE_ERROR)
    }

    /**
     * Call when apk download throws a error
     *
     * @param url web location of apk to download.
     */
    fun onDownloadError(url: String) {
        with(notificationBuilder) {
            setContentText(context.stringResource(MR.strings.update_check_notification_download_error))
            setSmallIcon(R.drawable.ic_warning_white_24dp)
            setOnlyAlertOnce(false)
            setProgress(0, 0, false)

            clearActions()
            addAction(
                R.drawable.ic_refresh_24dp,
                context.stringResource(MR.strings.action_retry),
                NotificationReceiver.downloadAppUpdatePendingBroadcast(context, url),
            )
            addAction(
                R.drawable.ic_close_24dp,
                context.stringResource(MR.strings.action_cancel),
                NotificationReceiver.dismissNotificationPendingBroadcast(context, Notifications.ID_APP_UPDATE_ERROR),
            )
        }
        notificationBuilder.show(Notifications.ID_APP_UPDATE_ERROR)
    }
}
