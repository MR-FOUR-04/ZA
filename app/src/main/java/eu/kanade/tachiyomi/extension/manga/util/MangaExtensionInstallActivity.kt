package eu.kanade.tachiyomi.extension.manga.util

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import eu.kanade.tachiyomi.extension.InstallStep
import eu.kanade.tachiyomi.extension.InstallTierGate
import eu.kanade.tachiyomi.extension.manga.MangaExtensionManager
import eu.kanade.tachiyomi.util.system.hasMiuiPackageInstaller
import eu.kanade.tachiyomi.util.system.toast
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import kotlin.time.Duration.Companion.seconds

/**
 * Activity used to install extensions, because we can only receive the result of the installation
 * with [startActivityForResult], which we need to update the UI.
 */
class MangaExtensionInstallActivity : Activity() {

    // MIUI package installer bug workaround
    private var ignoreUntil = 0L
    private var ignoreResult = false
    private var hasIgnoredResult = false

    // Whether the system install prompt was already
    // launched for this entry. Persisted across recreation
    // (rotation, process death while the prompt shows):
    // a recreated activity must wait for the prompt's
    // result, never launch a second prompt or re-judge the
    // tier gate against an install already in flight.
    private var launchedPrompt = false

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_LAUNCHED_PROMPT, launchedPrompt)
        outState.putBoolean(KEY_HAS_IGNORED_RESULT, hasIgnoredResult)
        outState.putBoolean(KEY_IGNORE_RESULT, ignoreResult)
        // nanoTime is boot-monotonic, so the deadline
        // survives process death within the same boot.
        outState.putLong(KEY_IGNORE_UNTIL_NANOS, ignoreUntil)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (savedInstanceState != null) {
            launchedPrompt = savedInstanceState.getBoolean(KEY_LAUNCHED_PROMPT, false)
            hasIgnoredResult = savedInstanceState.getBoolean(KEY_HAS_IGNORED_RESULT, false)
            ignoreResult = savedInstanceState.getBoolean(KEY_IGNORE_RESULT, false)
            ignoreUntil = savedInstanceState.getLong(KEY_IGNORE_UNTIL_NANOS, 0L)
            if (launchedPrompt) {
                // Recreated while the prompt is (or was) on
                // screen: the system delivers its result to
                // onActivityResult. Launching again would
                // stack a duplicate prompt, and re-running
                // the tier gate could settle this entry Idle
                // while its install is still in flight.
                return
            }
        }

        // Tier gate before the system install prompt is
        // launched: once the prompt is on screen it cannot be
        // recalled, so a bulk run's lowering that landed while
        // the download ran is honoured here instead of asking
        // the user to install a source the setting now hides.
        val pkgName = intent.getStringExtra(MangaExtensionInstaller.EXTRA_PKG_NAME)
        val downloadId = intent.getLongExtra(MangaExtensionInstaller.EXTRA_DOWNLOAD_ID, -1L)
        // Entry-aware when the entry is named: judged by
        // the metadata captured at its dispatch.
        val permitted = if (downloadId >= 0) {
            InstallTierGate.isPermitted(pkgName, downloadId)
        } else {
            InstallTierGate.isPermitted(pkgName)
        }
        if (!permitted) {
            if (downloadId >= 0) {
                Injekt.get<MangaExtensionManager>()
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

        // Marked before the launch: the save that follows
        // (this activity stopping behind the prompt)
        // persists it, so a recreation from here on waits
        // for the result instead of re-firing.
        launchedPrompt = true
        try {
            startActivityForResult(installIntent, INSTALL_REQUEST_CODE)
        } catch (error: Exception) {
            // Either install package can't be found (probably bots) or there's a security exception
            // with the download manager. Nothing we can workaround.
            toast(error.message)
            // Settle the entry: without a terminal step the
            // collector waits for the timeout and the tier
            // gate entry marked at dispatch never settles.
            val downloadId = intent.getLongExtra(MangaExtensionInstaller.EXTRA_DOWNLOAD_ID, -1L)
            if (downloadId >= 0) {
                Injekt.get<MangaExtensionManager>()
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
        val downloadId = intent.extras!!.getLong(MangaExtensionInstaller.EXTRA_DOWNLOAD_ID)
        val extensionManager = Injekt.get<MangaExtensionManager>()
        val newStep = when (resultCode) {
            RESULT_OK -> InstallStep.Installed
            RESULT_CANCELED -> InstallStep.Idle
            else -> InstallStep.Error
        }
        extensionManager.updateInstallStep(downloadId, newStep)
    }
}

private const val INSTALL_REQUEST_CODE = 500
private const val KEY_LAUNCHED_PROMPT = "launched_prompt"
private const val KEY_HAS_IGNORED_RESULT = "has_ignored_result"
private const val KEY_IGNORE_RESULT = "ignore_result"
private const val KEY_IGNORE_UNTIL_NANOS = "ignore_until_nanos"
