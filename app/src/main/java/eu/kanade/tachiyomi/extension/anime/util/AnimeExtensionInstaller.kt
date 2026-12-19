package eu.kanade.tachiyomi.extension.anime.util

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Environment
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import androidx.core.net.toUri
import eu.kanade.domain.base.BasePreferences
import eu.kanade.tachiyomi.extension.InstallStep
import eu.kanade.tachiyomi.extension.InstallTierGate
import eu.kanade.tachiyomi.extension.anime.AnimeExtensionManager
import eu.kanade.tachiyomi.extension.anime.installer.InstallerAnime
import eu.kanade.tachiyomi.extension.anime.model.AnimeExtension
import eu.kanade.tachiyomi.util.storage.getUriCompat
import eu.kanade.tachiyomi.util.system.isPackageInstalled
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.launch
import logcat.LogPriority
import tachiyomi.core.common.util.lang.withUIContext
import tachiyomi.core.common.util.system.logcat
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration.Companion.seconds

/**
 * The installer which installs, updates and uninstalls the extensions.
 *
 * @param context The application context.
 */
internal class AnimeExtensionInstaller(private val context: Context) {

    /**
     * The system's download manager
     */
    private val downloadManager = context.getSystemService<DownloadManager>()!!

    /**
     * The broadcast receiver which listens to download completion events.
     */
    private val downloadReceiver = DownloadCompletionReceiver()

    /**
     * The currently requested downloads, with the package name (unique id) as key, and the id
     * returned by the download manager.
     */
    // Concurrent maps: these are touched from download
    // receivers, install collectors, and cancel paths on
    // different threads, and a plain HashMap can corrupt or
    // lose entries under that access.
    private val activeDownloads = ConcurrentHashMap<String, Long>()

    private val downloadsStateFlows = ConcurrentHashMap<Long, MutableStateFlow<InstallStep>>()

    // Downloads an installer entry has taken over (service,
    // LEGACY prompt, or PRIVATE), by download id. While an
    // entry owns a download, only the entry's own terminal
    // step may settle it: a cancel must not emit a synthetic
    // Idle that would complete the collector and detach the
    // tier gate from an install still in flight. The entry's
    // terminal step also settles its tier gate here, tying
    // the gate's lifetime to the entry instead of the
    // collector.
    private val gateEntryDownloads = ConcurrentHashMap<Long, String>()

    // PRIVATE installs in flight, by download id, and the
    // ones the user cancelled mid-copy. A PRIVATE entry has
    // no service queue to cancel through, so the cancel
    // flags it here and its copy checks the flag between
    // chunks (and before the final move into the private
    // extension dir): a cancelled copy aborts, cleans its
    // partial file, and settles Idle instead of landing a
    // package the user just stopped. The copy runs on IO —
    // on the receiver's main thread the cancel tap itself
    // could not deliver until the copy finished.
    private val privateScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val privateInstalls = ConcurrentHashMap.newKeySet<Long>()
    private val privateCancels = ConcurrentHashMap.newKeySet<Long>()

    private val extensionInstaller = Injekt.get<BasePreferences>().extensionInstaller()

    /**
     * Adds the given extension to the downloads queue and returns an observable containing its
     * step in the installation process.
     *
     * @param url The url of the apk.
     * @param extension The extension to install.
     */
    fun downloadAndInstall(url: String, extension: AnimeExtension): Flow<InstallStep> {
        val pkgName = extension.pkgName

        val oldDownload = activeDownloads[pkgName]
        if (oldDownload != null) {
            deleteDownload(pkgName)
        }

        // Register the receiver after removing (and unregistering) the previous download
        downloadReceiver.register()

        val downloadUri = url.toUri()
        val request = DownloadManager.Request(downloadUri)
            .setTitle(extension.name)
            .setMimeType(APK_MIME)
            .setDestinationInExternalFilesDir(
                context,
                Environment.DIRECTORY_DOWNLOADS,
                downloadUri.lastPathSegment,
            )
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)

        val id = downloadManager.enqueue(request)
        activeDownloads[pkgName] = id

        val downloadStateFlow = MutableStateFlow(InstallStep.Pending)
        downloadsStateFlows[id] = downloadStateFlow

        // Poll download status
        val pollStatusFlow = downloadStatusFlow(id).mapNotNull { downloadStatus ->
            // Map to our model
            when (downloadStatus) {
                DownloadManager.STATUS_PENDING -> InstallStep.Pending
                DownloadManager.STATUS_RUNNING -> InstallStep.Downloading
                else -> null
            }
        }

        return merge(downloadStateFlow, pollStatusFlow).transformWhile {
            emit(it)
            // Stop when the application is installed or errors
            !it.isCompleted()
        }.onCompletion {
            // Always notify on main thread
            withUIContext {
                // Always remove the download when unsubscribed
                deleteDownload(pkgName)
            }
        }
    }

    /**
     * Returns a flow that polls the given download id for its status every second, as the
     * manager doesn't have any notification system. It'll stop once the download finishes.
     *
     * @param id The id of the download to poll.
     */
    private fun downloadStatusFlow(id: Long): Flow<Int> = flow {
        val query = DownloadManager.Query().setFilterById(id)

        while (true) {
            // Get the current download status
            val downloadStatus = downloadManager.query(query).use { cursor ->
                if (!cursor.moveToFirst()) return@flow
                cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            }

            emit(downloadStatus)

            // Stop polling when the download fails or finishes
            if (downloadStatus == DownloadManager.STATUS_SUCCESSFUL ||
                downloadStatus == DownloadManager.STATUS_FAILED
            ) {
                return@flow
            }

            delay(1.seconds)
        }
    }
        // Ignore duplicate results
        .distinctUntilChanged()

    /**
     * Starts an intent to install the extension at the given uri.
     *
     * @param uri The uri of the extension to install.
     */
    fun installApk(downloadId: Long, uri: Uri) {
        // The download is done; the package install has not
        // started. A bulk run's tier gate gets its say here:
        // if the content setting dropped below this extension
        // mid-download, abort before anything lands. The Idle
        // step completes the install flow, whose completion
        // handling removes the downloaded file.
        val pkgName = activeDownloads.entries.firstOrNull { it.value == downloadId }?.key
        if (pkgName == null) {
            // Fail closed: without a package the tier gate
            // cannot be consulted and the install cannot be
            // tracked, so nothing may be installed.
            logcat(LogPriority.ERROR) { "No package for download $downloadId; refusing to install" }
            updateInstallStep(downloadId, InstallStep.Error)
            return
        }
        // From here an installer entry owns this install: the
        // tier gate now lives and dies with the entry (its
        // terminal step settles the gate in updateInstallStep),
        // never with the collector. Dispatch alone does not
        // start the gate's expiry clock: service entries
        // activate when their queue check arms the watchdog,
        // so an entry queued behind a wedged install (or
        // waiting for Shizuku permission) keeps its gate
        // however long the wait. The entry starts before the
        // gate check below so the check is entry-aware: a
        // bulk dispatch captures its live bulk gate, while a
        // manual dispatch arriving after a bulk owner settled
        // (its entry still queued) captures the permissive
        // manual record and is never refused by the dead
        // run's gate.
        gateEntryDownloads[downloadId] = pkgName
        val installer = extensionInstaller.get()
        InstallTierGate.onInstallerEntryStarted(
            pkgName,
            downloadId,
            watchdogBounded = installer == BasePreferences.ExtensionInstaller.PACKAGEINSTALLER ||
                installer == BasePreferences.ExtensionInstaller.SHIZUKU,
        )
        if (!InstallTierGate.isPermitted(pkgName, downloadId)) {
            updateInstallStep(downloadId, InstallStep.Idle)
            return
        }
        when (installer) {
            BasePreferences.ExtensionInstaller.LEGACY -> {
                // The prompt launch is this entry's activation:
                // the gate's expiry belt runs from here, so a
                // prompt never answered cannot leak the gate
                // forever. Accepted residual: the gate is
                // re-checked in the activity before the system
                // prompt is launched, but once the prompt is on
                // screen it cannot be recalled — an explicit
                // Install tap after a later tier lowering still
                // installs. The late Installed step settles the
                // gate and the failed-mark reconciliation clears
                // any stale failure mark for the landed package.
                InstallTierGate.onInstallerEntryActivated(pkgName, downloadId)
                val intent = Intent(context, AnimeExtensionInstallActivity::class.java)
                    .setDataAndType(uri, APK_MIME)
                    .putExtra(EXTRA_DOWNLOAD_ID, downloadId)
                    .putExtra(EXTRA_PKG_NAME, pkgName)
                    .setFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )

                context.startActivity(intent)
            }
            BasePreferences.ExtensionInstaller.PRIVATE -> {
                // Registered synchronously, before the IO
                // launch, so a cancel arriving at any point
                // from here flags this entry.
                privateInstalls += downloadId
                privateScope.launch {
                    installPrivate(downloadId, pkgName, uri)
                }
            }
            else -> {
                val intent =
                    AnimeExtensionInstallService.getIntent(context, downloadId, uri, installer, pkgName)
                try {
                    ContextCompat.startForegroundService(context, intent)
                } catch (e: Exception) {
                    // No entry will ever settle this install:
                    // settle it here so the collector and the
                    // tier gate are released.
                    logcat(LogPriority.ERROR, e) { "Failed to start install service" }
                    updateInstallStep(downloadId, InstallStep.Error)
                }
            }
        }
    }

    /**
     * The PRIVATE install body, on IO: copy the downloaded
     * APK to a temp file in chunks, then move it into the
     * private extension dir. The cancel flag is checked
     * between chunks, after the copy, and inside the final
     * move (through the loader's predicate): a cancelled
     * install aborts, deletes its partial files, and
     * settles Idle — never Installed, never Error.
     */
    private fun installPrivate(downloadId: Long, pkgName: String, uri: Uri) {
        val extensionManager = Injekt.get<AnimeExtensionManager>()
        val tempFile = File(context.cacheDir, "temp_$downloadId")
        try {
            if (tempFile.exists() && !tempFile.delete()) {
                // Unlikely but just in case
                extensionManager.updateInstallStep(downloadId, InstallStep.Error)
                return
            }

            val input = context.contentResolver.openInputStream(uri)
            if (input == null) {
                extensionManager.updateInstallStep(downloadId, InstallStep.Error)
                return
            }
            var cancelled = false
            input.use { stream ->
                tempFile.outputStream().use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        if (downloadId in privateCancels) {
                            cancelled = true
                            break
                        }
                        val read = stream.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                    }
                }
            }
            if (cancelled || downloadId in privateCancels) {
                extensionManager.updateInstallStep(downloadId, InstallStep.Idle)
                return
            }

            // Re-check the tier gate after the copy,
            // immediately before the private install
            // lands the extension — entry-aware, judged
            // by the metadata captured at dispatch.
            if (!InstallTierGate.isPermitted(pkgName, downloadId)) {
                extensionManager.updateInstallStep(downloadId, InstallStep.Idle)
            } else if (
                AnimeExtensionLoader.installPrivateExtensionFile(context, tempFile) {
                    downloadId in privateCancels
                }
            ) {
                // Accepted residual: a cancel landing after
                // the loader's final cancel check (the file
                // fully copied) still returns Installed —
                // honest accounting, the same accepted class
                // as the commit-exec residual.
                extensionManager.updateInstallStep(downloadId, InstallStep.Installed)
            } else if (downloadId in privateCancels) {
                // Cancelled during the final move: the
                // loader already removed its partial.
                extensionManager.updateInstallStep(downloadId, InstallStep.Idle)
            } else {
                extensionManager.updateInstallStep(downloadId, InstallStep.Error)
            }
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Failed to read downloaded extension file." }
            extensionManager.updateInstallStep(downloadId, InstallStep.Error)
        } finally {
            tempFile.delete()
            privateInstalls -= downloadId
            privateCancels -= downloadId
        }
    }

    /**
     * Cancels extension install and remove from download manager and installer.
     */
    fun cancelInstall(pkgName: String) {
        val downloadId = activeDownloads[pkgName] ?: return
        downloadManager.remove(downloadId)
        InstallerAnime.cancelInstallQueue(context, downloadId)
        if (downloadId in privateInstalls) {
            // A PRIVATE entry owns this install and has no
            // queue to cancel through: flag it — its copy
            // checks the flag between chunks and before
            // the final move, then settles Idle itself
            // (settling the tier gate through its terminal
            // step). Emitting a synthetic Idle here would
            // complete the collector while the copy still
            // runs.
            privateCancels += downloadId
            return
        }
        if (gateEntryDownloads.containsKey(downloadId)) {
            // An installer entry owns this install: the queue
            // cancel above reaches it (abandoned session,
            // flagged Shizuku entry, LEGACY result), and the
            // entry's own terminal step settles the flow and
            // the tier gate. Emitting a synthetic Idle here
            // would complete the collector and detach the
            // gate while the entry is still installing, so a
            // tier lowering after this cancel could no longer
            // stop the package from landing.
            return
        }
        activeDownloads.remove(pkgName)
        // Still downloading: a cancel must settle the install
        // flow, or its collectors wait forever on a download
        // that no longer exists.
        updateInstallStep(downloadId, InstallStep.Idle)
    }

    /**
     * Starts an intent to uninstall the extension by the given package name.
     *
     * @param pkgName The package name of the extension to uninstall
     */
    fun uninstallApk(pkgName: String) {
        if (context.isPackageInstalled(pkgName)) {
            @Suppress("DEPRECATION")
            val intent = Intent(Intent.ACTION_UNINSTALL_PACKAGE, "package:$pkgName".toUri())
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } else {
            AnimeExtensionLoader.uninstallPrivateExtension(context, pkgName)
            AnimeExtensionInstallReceiver.notifyRemoved(context, pkgName)
        }
    }

    /**
     * Sets the step of the installation of an extension.
     *
     * @param downloadId The id of the download.
     * @param step New install step.
     */
    fun updateInstallStep(downloadId: Long, step: InstallStep) {
        downloadsStateFlows[downloadId]?.let { it.value = step }
        if (step.isCompleted()) {
            // The entry settled: its tier gate settles with
            // it, even if the collector already left (Stop,
            // timeout) — gateEntryDownloads outlives the
            // collector precisely for this late settle.
            gateEntryDownloads.remove(downloadId)?.let {
                InstallTierGate.onInstallerEntrySettled(it, downloadId)
            }
        }
    }

    /**
     * Deletes the download for the given package name.
     *
     * @param pkgName The package name of the download to delete.
     */
    private fun deleteDownload(pkgName: String) {
        val downloadId = activeDownloads.remove(pkgName)
        if (downloadId != null) {
            downloadManager.remove(downloadId)
            downloadsStateFlows.remove(downloadId)
        }
        if (activeDownloads.isEmpty()) {
            downloadReceiver.unregister()
        }
    }

    /**
     * Receiver that listens to download status events.
     */
    private inner class DownloadCompletionReceiver : BroadcastReceiver() {

        /**
         * Whether this receiver is currently registered.
         * Atomic: register/unregister race across download
         * threads, and a plain flag lets two callers both
         * register (or unregister an unregistered receiver).
         */
        private val isRegistered = AtomicBoolean(false)

        /**
         * Registers this receiver if it's not already.
         */
        fun register() {
            if (!isRegistered.compareAndSet(false, true)) return

            val filter = IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
            ContextCompat.registerReceiver(context, this, filter, ContextCompat.RECEIVER_EXPORTED)
        }

        /**
         * Unregisters this receiver if it's not already.
         */
        fun unregister() {
            if (!isRegistered.compareAndSet(true, false)) return

            context.unregisterReceiver(this)
        }

        /**
         * Called when a download event is received. It looks for the download in the current active
         * downloads and notifies its installation step.
         */
        override fun onReceive(context: Context, intent: Intent?) {
            val id = intent?.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, 0) ?: return

            // Avoid events for downloads we didn't request
            if (id !in activeDownloads.values) return

            val uri = downloadManager.getUriForDownloadedFile(id)

            // Set next installation step
            if (uri == null) {
                logcat(LogPriority.ERROR) { "Couldn't locate downloaded APK" }
                updateInstallStep(id, InstallStep.Error)
                return
            }

            val query = DownloadManager.Query().setFilterById(id)
            downloadManager.query(query).use { cursor ->
                if (cursor.moveToFirst()) {
                    val localUri = cursor.getString(
                        cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_URI),
                    ).removePrefix(FILE_SCHEME)

                    installApk(id, File(localUri).getUriCompat(context))
                }
            }
        }
    }

    companion object {
        const val APK_MIME = "application/vnd.android.package-archive"
        const val EXTRA_DOWNLOAD_ID = "AnimeExtensionInstaller.extra.DOWNLOAD_ID"
        const val EXTRA_PKG_NAME = "AnimeExtensionInstaller.extra.PKG_NAME"
        const val FILE_SCHEME = "file://"
    }
}
