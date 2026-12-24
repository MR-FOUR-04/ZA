package eu.kanade.tachiyomi.ui.more

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.PermissionChecker
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.more.NewUpdateScreen
import eu.kanade.presentation.util.Screen
import eu.kanade.presentation.util.rememberRequestPackageInstallsPermissionState
import eu.kanade.tachiyomi.data.updater.AppUpdateDownloadJob
import eu.kanade.tachiyomi.util.system.openInBrowser
import eu.kanade.tachiyomi.util.system.toast
import tachiyomi.i18n.MR
import tachiyomi.i18n.verse_update_blocked_tamper

private const val OFFICIAL_SITE_URL = "https://asgardverse.com/#install"

class NewUpdateScreen(
    private val versionName: String,
    private val changelogInfo: String,
    private val releaseLink: String,
    private val downloadLink: String,
) : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current
        val changelogInfoNoChecksum = remember {
            changelogInfo.replace("""---(\R|.)*Checksums(\R|.)*""".toRegex(), "")
        }
        // Guards against a double tap launching the permission
        // request (or the download) twice.
        var acceptHandled by rememberSaveable { mutableStateOf(false) }

        fun startDownload() {
            val started = AppUpdateDownloadJob.start(
                context = context,
                url = downloadLink,
                title = versionName,
            )
            if (!started) {
                // Re-signed copy: say why nothing is downloading.
                context.toast(MR.strings.verse_update_blocked_tamper)
            }
            navigator.pop()
        }

        // The download progress and install prompt are delivered as
        // notifications, so ask for the notification permission at the
        // moment the user accepts the download. The download starts
        // either way: if the permission is denied, the downloaded
        // update is still offered for install inside the app.
        val notificationPermissionLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission(),
        ) {
            startDownload()
        }

        val canInstall = rememberRequestPackageInstallsPermissionState()

        NewUpdateScreen(
            versionName = versionName,
            changelogInfo = changelogInfoNoChecksum,
            // Website path always goes to the official site, never a
            // raw release URL, so users learn one trusted address.
            onOpenInBrowser = { context.openInBrowser(OFFICIAL_SITE_URL) },
            canInstall = canInstall,
            onOpenInstallSettings = {
                val intent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + context.packageName),
                )
                runCatching { context.startActivity(intent) }
            },
            onRejectUpdate = navigator::pop,
            onAcceptUpdate = {
                if (acceptHandled) return@NewUpdateScreen
                acceptHandled = true
                val needsNotificationPermission =
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        PermissionChecker.checkSelfPermission(
                            context,
                            Manifest.permission.POST_NOTIFICATIONS,
                        ) != PermissionChecker.PERMISSION_GRANTED
                if (needsNotificationPermission) {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    startDownload()
                }
            },
        )
    }
}
