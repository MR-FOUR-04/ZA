package eu.kanade.tachiyomi.extension.anime.util

import android.app.DownloadManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Environment
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import eu.kanade.domain.base.BasePreferences
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.extension.InstallStep
import eu.kanade.tachiyomi.extension.InstallTierGate
import eu.kanade.tachiyomi.extension.anime.AnimeExtensionManager
import eu.kanade.tachiyomi.extension.anime.installer.InstallerAnime
import eu.kanade.tachiyomi.extension.anime.model.AnimeExtension
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.await
import eu.kanade.tachiyomi.util.storage.getUriCompat
import eu.kanade.tachiyomi.util.system.isPackageInstalled
import eu.kanade.tachiyomi.util.system.notify
import kotlinx.coroutines.CancellationException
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
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.lang.withUIContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.i18n.MR
import tachiyomi.i18n.ext_install_service_notif
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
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
    private val nextPrivateDownloadId = AtomicLong(-1L)

    private val extensionInstaller = Injekt.get<BasePreferences>().extensionInstaller()

    /**
     * Adds the given extension to the downloads queue and returns an observable containing its
     * step in the installation process.
     *
     * @param url The url of the apk.
     * @param extension The extension to install.
     */
    fun downloadAndInstall(
        url: String,
        extension: AnimeExtension,
        onDownloadEnqueued: (Long) -> Unit = {},
    ): Flow<InstallStep> {
        val pkgName = extension.pkgName

        val oldDownload = activeDownloads[pkgName]
        if (oldDownload != null) {
            deleteDownload(pkgName)
        }

        if (extensionInstaller.get() == BasePreferences.ExtensionInstaller.PRIVATE) {
            return downloadAndInstallPrivate(url, extension, onDownloadEnqueued)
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
        // Lets a durable caller (a download-all run) persist
        // the system download id before anything can die:
        // after a process death the download itself lives
        // on in DownloadManager, and the persisted id is
        // what resumeDownload reattaches to. A failing
        // callback must never break the install it observes.
        try {
            onDownloadEnqueued(id)
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Download-enqueued callback failed for $pkgName" }
        }

        val downloadStateFlow = MutableStateFlow(InstallStep.Pending)
        downloadsStateFlows[id] = downloadStateFlow

        return installFlow(id, downloadStateFlow)
    }

    /**
     * Downloads and installs a PRIVATE extension strictly inside app-private [Context.getCacheDir]
     * via OkHttp so no APK files ever appear in the device's Downloads or Recent Files.
     */
    private fun downloadAndInstallPrivate(
        url: String,
        extension: AnimeExtension,
        onDownloadEnqueued: (Long) -> Unit,
    ): Flow<InstallStep> {
        val pkgName = extension.pkgName
        val id = nextPrivateDownloadId.getAndDecrement()
        val downloadStateFlow = MutableStateFlow(InstallStep.Pending)
        activeDownloads[pkgName] = id
        downloadsStateFlows[id] = downloadStateFlow
        privateInstalls += id

        try {
            onDownloadEnqueued(id)
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Download-enqueued callback failed for $pkgName" }
        }

        privateScope.launch {
            val extensionManager = Injekt.get<AnimeExtensionManager>()
            val tempFile = File(context.cacheDir, "ext_private_anime_$id.apk")
            try {
                if (gateEntryDownloads.putIfAbsent(id, pkgName) != null) return@launch
                InstallTierGate.onInstallerEntryStarted(pkgName, id, watchdogBounded = false)
                if (!InstallTierGate.isPermitted(pkgName, id) || id in privateCancels) {
                    extensionManager.updateInstallStep(id, InstallStep.Idle)
                    return@launch
                }

                downloadStateFlow.value = InstallStep.Downloading
                val response = Injekt.get<NetworkHelper>().client.newCall(GET(url)).await()
                val ok = response.use { res ->
                    if (!res.isSuccessful) return@use false
                    val body = res.body ?: return@use false
                    body.byteStream().use { input ->
                        tempFile.outputStream().use { output ->
                            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                            while (true) {
                                if (id in privateCancels) return@use false
                                val read = input.read(buffer)
                                if (read < 0) break
                                output.write(buffer, 0, read)
                            }
                        }
                    }
                    true
                }

                if (id in privateCancels) {
                    extensionManager.updateInstallStep(id, InstallStep.Idle)
                    return@launch
                }
                if (!ok) {
                    extensionManager.updateInstallStep(id, InstallStep.Error)
                    return@launch
                }

                downloadStateFlow.value = InstallStep.Installing
                if (!InstallTierGate.isPermitted(pkgName, id)) {
                    extensionManager.updateInstallStep(id, InstallStep.Idle)
                } else if (
                    AnimeExtensionLoader.installPrivateExtensionFile(context, tempFile) {
                        id in privateCancels
                    }
                ) {
                    extensionManager.updateInstallStep(id, InstallStep.Installed)
                } else if (id in privateCancels) {
                    extensionManager.updateInstallStep(id, InstallStep.Idle)
                } else {
                    extensionManager.updateInstallStep(id, InstallStep.Error)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Private anime extension download/install failed for $pkgName" }
                extensionManager.updateInstallStep(id, InstallStep.Error)
            } finally {
                tempFile.delete()
                privateInstalls -= id
                privateCancels -= id
            }
        }

        return downloadStateFlow
            .transformWhile { step ->
                emit(step)
                !step.isCompleted()
            }
            .onCompletion { deleteDownload(pkgName) }
    }

    /**
     * The step flow for one registered download: the
     * installer's own step state merged with DownloadManager
     * status polling. Shared by fresh downloads and resumed
     * ones so both settle, complete, and clean up alike.
     */
    private fun installFlow(
        id: Long,
        downloadStateFlow: MutableStateFlow<InstallStep>,
    ): Flow<InstallStep> {
        val pkgName = activeDownloads.entries.firstOrNull { it.value == id }?.key

        // Poll download status
        val pollStatusFlow = downloadStatusFlow(id).mapNotNull { downloadStatus ->
            // Map to our model
            when (downloadStatus) {
                DownloadManager.STATUS_PENDING -> InstallStep.Pending

                DownloadManager.STATUS_RUNNING -> InstallStep.Downloading

                // A failed download settles Error at once
                // instead of wedging at Downloading until a
                // receiver or watchdog notices.
                DownloadManager.STATUS_FAILED -> InstallStep.Error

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
                if (pkgName != null) deleteDownload(pkgName)
            }
        }
    }

    /**
     * Reattaches to a DownloadManager download a dead
     * process left behind, for a resumed durable run: the
     * download (and its file) survived in the system
     * service even though this installer's registrations
     * did not. A download that already succeeded installs
     * from its file at once — its completion broadcast
     * fired into a dead process and will never re-fire; a
     * download still running re-registers the completion
     * receiver and the status poll. Returns null when the
     * download is gone, failed, or its file is missing:
     * the caller falls back to a fresh download.
     */
    fun resumeDownload(extension: AnimeExtension, downloadId: Long): Flow<InstallStep>? {
        val pkgName = extension.pkgName
        // Register before querying: a completion landing
        // between the status read and registration would
        // otherwise fire into no receiver and wedge the
        // resumed install at Downloading forever. The
        // installApk re-entry guard makes a broadcast and
        // the direct successful-install below idempotent.
        downloadReceiver.register()
        val oldDownload = activeDownloads[pkgName]
        if (oldDownload != null && oldDownload != downloadId) {
            deleteDownload(pkgName)
            downloadReceiver.register()
        }
        activeDownloads[pkgName] = downloadId
        val downloadStateFlow = MutableStateFlow(InstallStep.Pending)
        downloadsStateFlows[downloadId] = downloadStateFlow

        val status = try {
            val query = DownloadManager.Query().setFilterById(downloadId)
            downloadManager.query(query).use { cursor ->
                if (!cursor.moveToFirst()) {
                    null
                } else {
                    cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                }
            }
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Failed to query resumed download $downloadId" }
            null
        }
        when (status) {
            DownloadManager.STATUS_SUCCESSFUL -> {
                val uri = downloadedFileUri(downloadId)
                if (uri == null) {
                    deleteDownload(pkgName)
                    return null
                }
                installApk(downloadId, uri)
            }

            DownloadManager.STATUS_RUNNING,
            DownloadManager.STATUS_PENDING,
            DownloadManager.STATUS_PAUSED,
            -> Unit

            // Receiver + poll carry it from here.
            else -> {
                // Failed, removed, or unreadable: nothing
                // worth reattaching to.
                deleteDownload(pkgName)
                return null
            }
        }
        return installFlow(downloadId, downloadStateFlow)
    }

    /**
     * The local file URI of a succeeded download, or null
     * when the row or the file itself is gone (system
     * cleanup, storage cleared): resuming must fall back
     * to a fresh download, never install from a dangling
     * URI.
     */
    private fun downloadedFileUri(downloadId: Long): Uri? {
        return try {
            val query = DownloadManager.Query().setFilterById(downloadId)
            downloadManager.query(query).use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                val localUri = cursor.getString(
                    cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_URI),
                )?.removePrefix(FILE_SCHEME) ?: return@use null
                val file = File(localUri)
                if (file.isFile) file.getUriCompat(context) else null
            }
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Failed to locate resumed download $downloadId" }
            null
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
        var consecutiveQueryFailures = 0

        while (true) {
            // Get the current download status. A vanished row
            // (moveToFirst false) settles the install as
            // failed at once. A null cursor or a query
            // exception is a provider transient: keep polling
            // through a bounded run of consecutive failures
            // before settling failed, so a restarting
            // provider never fails a healthy download.
            val downloadStatus = try {
                val cursor = downloadManager.query(query)
                if (cursor == null) {
                    null
                } else {
                    cursor.use {
                        if (!it.moveToFirst()) {
                            DownloadManager.STATUS_FAILED
                        } else {
                            it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Download status query failed for $id" }
                null
            }

            if (downloadStatus == null) {
                consecutiveQueryFailures++
                if (consecutiveQueryFailures >= MAX_CONSECUTIVE_QUERY_FAILURES) {
                    emit(DownloadManager.STATUS_FAILED)
                    return@flow
                }
                delay(1.seconds)
                continue
            }
            consecutiveQueryFailures = 0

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
        // One dispatch per download: a resumed download
        // can reach here twice (the direct
        // already-succeeded install and a completion
        // broadcast racing it), and a second dispatch
        // would double-start the installer entry — two
        // PRIVATE copies writing one temp file, two
        // service entries for one claim.
        if (gateEntryDownloads.putIfAbsent(downloadId, pkgName) != null) {
            return
        }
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

                launchLegacyInstallPrompt(intent, downloadId)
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
     * Launches the LEGACY install prompt. In the foreground the prompt
     * activity starts directly; in the background, Android 10+
     * background-activity-launch restrictions silently drop
     * startActivity (no exception), which used to stall the entry
     * until the gate expiry — so the prompt is surfaced through a
     * notification whose PendingIntent is exempt from those
     * restrictions. The activity re-checks the tier gate before
     * showing the system prompt, so a stale tap after the entry
     * settled installs nothing.
     */
    private fun launchLegacyInstallPrompt(intent: Intent, downloadId: Long) {
        val appInForeground = ProcessLifecycleOwner.get().lifecycle.currentState
            .isAtLeast(Lifecycle.State.STARTED)
        if (appInForeground) {
            try {
                context.startActivity(intent)
            } catch (e: Exception) {
                // The prompt activity cannot start (missing activity):
                // settle Error like the service arm instead of
                // crashing onReceive.
                logcat(LogPriority.ERROR, e) { "Failed to start install prompt" }
                updateInstallStep(downloadId, InstallStep.Error)
            }
            return
        }

        val pendingIntent = PendingIntent.getActivity(
            context,
            downloadId.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        context.notify(downloadId.toInt(), Notifications.CHANNEL_EXTENSIONS_UPDATE) {
            setSmallIcon(R.drawable.ic_ani)
            setContentTitle(context.stringResource(MR.strings.ext_install_service_notif))
            setContentIntent(pendingIntent)
            setAutoCancel(true)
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
        if (downloadId > 0L) {
            downloadManager.remove(downloadId)
        }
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
            try {
                context.startActivity(intent)
            } catch (e: Exception) {
                // No uninstaller activity on this build: fall back
                // to the private removal path instead of crashing
                // the tap's main thread.
                logcat(LogPriority.ERROR, e) { "Uninstall prompt failed for $pkgName" }
                AnimeExtensionLoader.uninstallPrivateExtension(context, pkgName)
                AnimeExtensionInstallReceiver.notifyRemoved(context, pkgName)
            }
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
            if (downloadId > 0L) {
                downloadManager.remove(downloadId)
            }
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

            // The URI probe, null cursor / null local URI and
            // a vanished row all settle Error: provider
            // transients must never throw inside onReceive or
            // leave the install unsettled.
            try {
                val uri = downloadManager.getUriForDownloadedFile(id)
                if (uri == null) {
                    logcat(LogPriority.ERROR) { "Couldn't locate downloaded APK" }
                    updateInstallStep(id, InstallStep.Error)
                    return
                }

                val query = DownloadManager.Query().setFilterById(id)
                val cursor = downloadManager.query(query)
                if (cursor == null) {
                    logcat(LogPriority.ERROR) { "Download query returned no cursor for $id" }
                    updateInstallStep(id, InstallStep.Error)
                    return
                }
                cursor.use {
                    if (!it.moveToFirst()) {
                        logcat(LogPriority.ERROR) { "Download row missing for $id" }
                        updateInstallStep(id, InstallStep.Error)
                        return@use
                    }
                    val localUri = it.getString(
                        it.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_URI),
                    )?.removePrefix(FILE_SCHEME)
                    if (localUri == null) {
                        logcat(LogPriority.ERROR) { "Download local URI missing for $id" }
                        updateInstallStep(id, InstallStep.Error)
                        return@use
                    }

                    installApk(id, File(localUri).getUriCompat(context))
                }
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Download completion handling failed for $id" }
                updateInstallStep(id, InstallStep.Error)
            }
        }
    }

    companion object {
        const val APK_MIME = "application/vnd.android.package-archive"
        const val EXTRA_DOWNLOAD_ID = "AnimeExtensionInstaller.extra.DOWNLOAD_ID"
        const val EXTRA_PKG_NAME = "AnimeExtensionInstaller.extra.PKG_NAME"
        const val FILE_SCHEME = "file://"
        private const val MAX_CONSECUTIVE_QUERY_FAILURES = 10
    }
}
