package eu.kanade.tachiyomi.extension.anime.util

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import eu.kanade.tachiyomi.extension.InstallStep
import eu.kanade.tachiyomi.extension.InstallTierGate
import eu.kanade.tachiyomi.extension.anime.AnimeExtensionManager
import eu.kanade.tachiyomi.util.system.hasMiuiPackageInstaller
import eu.kanade.tachiyomi.util.system.toast
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import kotlin.time.Duration.Companion.seconds

/**
 * Activity used to install extensions, because we can only receive the result of the installation
 * with [startActivityForResult], which we need to update the UI.
 */
class AnimeExtensionInstallActivity : Activity() {

    // MIUI package installer bug workaround
    private var ignoreUntil = 0L
    private var ignoreResult = false
    private var hasIgnoredResult = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Tier gate before the system install prompt is
        // launched: once the prompt is on screen it cannot be
        // recalled, so a bulk run's lowering that landed while
        // the download ran is honoured here instead of asking
        // the user to install a source the setting now hides.
        val pkgName = intent.getStringExtra(AnimeExtensionInstaller.EXTRA_PKG_NAME)
        val downloadId = intent.getLongExtra(AnimeExtensionInstaller.EXTRA_DOWNLOAD_ID, -1L)
        // Entry-aware when the entry is named: judged by
        // the metadata captured at its dispatch.
        val permitted = if (downloadId >= 0) {
            InstallTierGate.isPermitted(pkgName, downloadId)
        } else {
            InstallTierGate.isPermitted(pkgName)
        }
        if (!permitted) {
            if (downloadId >= 0) {
                Injekt.get<AnimeExtensionManager>()
                    .updateInstallStep(downloadId, InstallStep.Idle)
            } else {
                // No flow to settle: settle the tier gate
                // entry directly so it cannot outlive this
                // dead start.
                InstallTierGate.onInstallerEntrySettled(pkgName)
            }
            finish()
            return
        }

        // Accepted residual (explicit tap): once the system
        // prompt below is on screen it cannot be recalled, so
        // a tier lowering after this point no longer stops
        // the install if the user taps Install. The gate
        // stays registered until the result settles the
        // entry, and a late Installed result clears any
        // stale failed mark through the installed-extensions
        // reconciliation.

        @Suppress("DEPRECATION")
        val installIntent = Intent(Intent.ACTION_INSTALL_PACKAGE)
            .setDataAndType(intent.data, intent.type)
            .putExtra(Intent.EXTRA_RETURN_RESULT, true)
            .setFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

        if (hasMiuiPackageInstaller) {
            ignoreResult = true
            ignoreUntil = System.nanoTime() + 1.seconds.inWholeNanoseconds
        }

        try {
            startActivityForResult(installIntent, INSTALL_REQUEST_CODE)
        } catch (error: Exception) {
            // Either install package can't be found (probably bots) or there's a security exception
            // with the download manager. Nothing we can workaround.
            toast(error.message)
            // Settle the entry: without a terminal step the
            // collector waits for the timeout and the tier
            // gate entry marked at dispatch never settles.
            val downloadId = intent.getLongExtra(AnimeExtensionInstaller.EXTRA_DOWNLOAD_ID, -1L)
            if (downloadId >= 0) {
                Injekt.get<AnimeExtensionManager>()
                    .updateInstallStep(downloadId, InstallStep.Error)
            } else {
                InstallTierGate.onInstallerEntrySettled(pkgName)
            }
            finish()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (ignoreResult && System.nanoTime() < ignoreUntil) {
            hasIgnoredResult = true
            return
        }
        if (requestCode == INSTALL_REQUEST_CODE) {
            checkInstallationResult(resultCode)
        }
        finish()
    }

    override fun onStart() {
        super.onStart()
        if (hasIgnoredResult) {
            checkInstallationResult(RESULT_CANCELED)
            finish()
        }
    }

    private fun checkInstallationResult(resultCode: Int) {
        val downloadId = intent.extras!!.getLong(AnimeExtensionInstaller.EXTRA_DOWNLOAD_ID)
        val extensionManager = Injekt.get<AnimeExtensionManager>()
        val newStep = when (resultCode) {
            RESULT_OK -> InstallStep.Installed
            RESULT_CANCELED -> InstallStep.Idle
            else -> InstallStep.Error
        }
        extensionManager.updateInstallStep(downloadId, newStep)
    }
}

private const val INSTALL_REQUEST_CODE = 500
