package eu.kanade.tachiyomi.extension.manga.util

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import eu.kanade.domain.base.BasePreferences
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.extension.InstallStep
import eu.kanade.tachiyomi.extension.InstallTierGate
import eu.kanade.tachiyomi.extension.LivePackageInstallerSessions
import eu.kanade.tachiyomi.extension.manga.MangaExtensionManager
import eu.kanade.tachiyomi.extension.manga.installer.InstallerManga
import eu.kanade.tachiyomi.extension.manga.installer.PackageInstallerInstallerManga
import eu.kanade.tachiyomi.extension.manga.installer.ShizukuInstallerManga
import eu.kanade.tachiyomi.extension.manga.util.MangaExtensionInstaller.Companion.EXTRA_DOWNLOAD_ID
import eu.kanade.tachiyomi.util.system.getSerializableExtraCompat
import eu.kanade.tachiyomi.util.system.notificationBuilder
import logcat.LogPriority
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.system.logcat
import tachiyomi.i18n.MR
import tachiyomi.i18n.ext_install_service_notif
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class MangaExtensionInstallService : Service() {

    private var installer: InstallerManga? = null

    override fun onCreate() {
        val notification = notificationBuilder(Notifications.CHANNEL_EXTENSIONS_UPDATE) {
            setSmallIcon(R.drawable.ic_ani)
            setAutoCancel(false)
            setOngoing(true)
            setShowWhen(false)
            setContentTitle(stringResource(MR.strings.ext_install_service_notif))
            setProgress(100, 100, true)
        }.build()
        // dataSync (manifest): the queue and the Shizuku
        // permission wait legitimately outlive
        // shortService's ~3-minute budget.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                Notifications.ID_EXTENSION_INSTALLER,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(Notifications.ID_EXTENSION_INSTALLER, notification)
        }
        // Sessions a dead process or service left staged
        // are abandoned now, before this service creates
        // any of its own; the other side's live session is
        // registered and never touched.
        LivePackageInstallerSessions.abandonOrphans(packageManager.packageInstaller)
    }

    // API 34 timeout callback. Settles the installer's
    // entries and stops instead of letting the system
    // kill the process with sessions orphaned.
    override fun onTimeout(startId: Int) {
        handleTimeout()
    }

    // API 35+ timeout callback (dataSync budget): same
    // settle-and-stop as the API 34 form.
    override fun onTimeout(startId: Int, fgsType: Int) {
        handleTimeout()
    }

    private fun handleTimeout() {
        logcat(LogPriority.ERROR) { "Install service timed out by the system; settling" }
        val current = installer
        if (current != null) {
            current.settleAllAndStop()
        } else {
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val uri = intent?.data
        val id = intent?.getLongExtra(EXTRA_DOWNLOAD_ID, -1)?.takeIf { it != -1L }
        val installerUsed = intent?.getSerializableExtraCompat<BasePreferences.ExtensionInstaller>(
            EXTRA_INSTALLER,
        )
        if (uri == null || id == null || installerUsed == null) {
            // No entry will ever settle this install: settle
            // the flow (and with it the tier gate entry marked
            // at dispatch) instead of leaving both hanging.
            settleDeadStart(intent, id)
            stopSelf()
            return START_NOT_STICKY
        }

        if (installer == null) {
            installer = when (installerUsed) {
                BasePreferences.ExtensionInstaller.PACKAGEINSTALLER -> PackageInstallerInstallerManga(
                    this,
                )

                BasePreferences.ExtensionInstaller.SHIZUKU -> ShizukuInstallerManga(this)

                else -> {
                    logcat(LogPriority.ERROR) { "Not implemented for installer $installerUsed" }
                    settleDeadStart(intent, id)
                    stopSelf()
                    return START_NOT_STICKY
                }
            }
        }
        installer!!.addToQueue(id, uri, intent?.getStringExtra(EXTRA_PKG_NAME))
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        installer?.onDestroy()
        installer = null
    }

    override fun onBind(i: Intent?): IBinder? = null

    private fun settleDeadStart(intent: Intent?, id: Long?) {
        if (id != null) {
            Injekt.get<MangaExtensionManager>().updateInstallStep(id, InstallStep.Error)
        } else {
            intent?.getStringExtra(EXTRA_PKG_NAME)?.let {
                InstallTierGate.onInstallerEntrySettled(it)
            }
        }
    }

    companion object {
        private const val EXTRA_INSTALLER = "EXTRA_INSTALLER"
        private const val EXTRA_PKG_NAME = "EXTRA_PKG_NAME"

        fun getIntent(
            context: Context,
            downloadId: Long,
            uri: Uri,
            installer: BasePreferences.ExtensionInstaller,
            pkgName: String? = null,
        ): Intent {
            return Intent(context, MangaExtensionInstallService::class.java)
                .setDataAndType(uri, MangaExtensionInstaller.APK_MIME)
                .putExtra(EXTRA_DOWNLOAD_ID, downloadId)
                .putExtra(EXTRA_INSTALLER, installer)
                .putExtra(EXTRA_PKG_NAME, pkgName)
        }
    }
}
