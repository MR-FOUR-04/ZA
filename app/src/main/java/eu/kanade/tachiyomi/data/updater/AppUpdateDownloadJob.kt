package eu.kanade.tachiyomi.data.updater

import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkQuery
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.crash.CrashReporter
import eu.kanade.tachiyomi.data.backend.VerseUpdateChecker
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.extension.manga.util.MangaExtensionInstaller
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.ProgressListener
import eu.kanade.tachiyomi.network.await
import eu.kanade.tachiyomi.network.newCachelessCallWithProgress
import eu.kanade.tachiyomi.security.AppSignatureGuard
import eu.kanade.tachiyomi.security.VerseUpdateIntegrity
import eu.kanade.tachiyomi.util.storage.getUriCompat
import eu.kanade.tachiyomi.util.storage.saveTo
import eu.kanade.tachiyomi.util.system.cancelNotification
import eu.kanade.tachiyomi.util.system.workManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import logcat.LogPriority
import okhttp3.internal.http2.ErrorCode
import okhttp3.internal.http2.StreamResetException
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.i18n.MR
import tachiyomi.i18n.app_name
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import uy.kohesive.injekt.injectLazy
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

class AppUpdateDownloadJob(private val context: Context, workerParams: WorkerParameters) :
    CoroutineWorker(context, workerParams) {

    private val notifier = AppUpdateNotifier(context)
    private val network: NetworkHelper by injectLazy()

    override suspend fun doWork(): Result {
        val url = inputData.getString(EXTRA_DOWNLOAD_URL)
        val title = inputData.getString(EXTRA_DOWNLOAD_TITLE) ?: context.stringResource(MR.strings.app_name)

        if (url.isNullOrEmpty()) {
            return Result.failure()
        }

        try {
            setForeground(getForegroundInfo())
        } catch (e: IllegalStateException) {
            logcat(LogPriority.ERROR, e) { "Not allowed to run on foreground service" }
        }

        withIOContext {
            downloadApk(title, url)
        }

        return Result.success()
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        return ForegroundInfo(
            Notifications.ID_APP_UPDATER,
            notifier.onDownloadStarted().build(),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            },
        )
    }

    /**
     * Called to start downloading apk of new update
     *
     * @param url url location of file
     */
    private suspend fun downloadApk(title: String, url: String) {
        // Show notification download starting.
        notifier.onDownloadStarted(title)

        val progressListener = object : ProgressListener {
            // Progress of the download
            var savedProgress = 0

            // Keep track of the last notification sent to avoid posting too many.
            var lastTick = 0L

            override fun update(bytesRead: Long, contentLength: Long, done: Boolean) {
                val progress = (100 * (bytesRead.toFloat() / contentLength)).toInt()
                val currentTime = System.currentTimeMillis()
                if (progress > savedProgress && currentTime - 200 > lastTick) {
                    savedProgress = progress
                    lastTick = currentTime
                    notifier.onProgressChange(progress)
                }
            }
        }

        try {
            val apkFile = updateApkFile(context)
            // Try a tiny VDLT1 delta patch first when the backend publishes one
            // for this exact installed version. Any failure silently falls back
            // to downloading the full APK so updates never break.
            val appliedDelta = tryDownloadAndApplyDelta(apkFile, progressListener)
            if (!appliedDelta) {
                // Download the full update APK.
                val response = network.client.newCachelessCallWithProgress(GET(url), progressListener)
                    .await()

                if (response.isSuccessful) {
                    response.body.source().saveTo(apkFile)
                } else {
                    response.close()
                    throw Exception("Unsuccessful response")
                }
            }
            // The internal copy supersedes any update left in the legacy
            // cache locations by an older build.
            deleteLegacyUpdateFiles(context, keep = apkFile)

            // A re-signed copy never installs updates: drop the file
            // instead of offering an install that would mask the
            // tampering (and fail Android's signer check anyway).
            if (AppSignatureGuard.isTampered(context)) {
                deleteQuietly(apkFile)
                notifier.cancel()
                notifier.cancelInstallPrompt()
                notifier.onUpdateBlocked()
                return
            }

            // Verify the downloaded bytes before any install prompt: the
            // archive must be signed by the Verse release key, and its
            // SHA-256 must match the hash the backend published for this
            // exact version (see verifyDownloadedApk). A mismatch means
            // the file is not the update Verse published: delete it,
            // tell the user plainly, and report.
            val downloadedVersionCode = archiveVersionCode(context, apkFile)
            val verification = if (downloadedVersionCode == null) {
                // Not even a readable APK archive: refuse it like a
                // mismatch instead of prompting an install that cannot
                // be verified.
                CrashReporter.reportError(
                    context,
                    "update-verify",
                    IllegalStateException("Downloaded APK archive unreadable"),
                )
                VerseUpdateIntegrity.Verification.MISMATCH
            } else {
                verifyDownloadedApk(context, apkFile, downloadedVersionCode)
            }
            when (verification) {
                VerseUpdateIntegrity.Verification.MISMATCH -> {
                    deleteQuietly(apkFile)
                    notifier.cancel()
                    notifier.cancelInstallPrompt()
                    notifier.onVerificationFailed(url)
                }

                VerseUpdateIntegrity.Verification.MATCH,
                VerseUpdateIntegrity.Verification.UNVERIFIABLE,
                -> {
                    notifier.cancel()
                    notifier.promptInstall()
                }
            }
        } catch (e: Exception) {
            val shouldCancel = e is CancellationException ||
                (e is StreamResetException && e.errorCode == ErrorCode.CANCEL)
            if (shouldCancel) {
                notifier.cancel()
            } else {
                notifier.onDownloadError(url)
            }
        }
    }

    /**
     * Attempts to download and apply a VDLT1 delta patch for the currently
     * installed version. Returns true only when [outputApk] holds a complete,
     * reconstructed target APK; any error cleans up temp files and returns
     * false so the caller seamlessly falls back to the full APK download.
     */
    private suspend fun tryDownloadAndApplyDelta(
        outputApk: File,
        progressListener: ProgressListener,
    ): Boolean {
        val checker = runCatching { Injekt.get<VerseUpdateChecker>() }.getOrNull() ?: return false
        val config = checker.refreshConfig() ?: checker.cachedConfig() ?: return false
        val deltaUrl = config.deltaUrl
        if (deltaUrl.isBlank()) return false
        if (config.deltaFromVersionCode != BuildConfig.VERSION_CODE) return false
        if (config.deltaToVersionCode <= BuildConfig.VERSION_CODE) return false

        val patchFile = File(context.cacheDir, "update.vpatch")
        val tempApk = File(context.filesDir, "update.apk.tmp")
        return try {
            val response = network.client.newCachelessCallWithProgress(GET(deltaUrl), progressListener).await()
            if (!response.isSuccessful) {
                response.close()
                return false
            }
            response.body.source().saveTo(patchFile)

            if (VerseUpdateIntegrity.isVerifiable(config.deltaSha256)) {
                val check = VerseUpdateIntegrity.verifyApk(patchFile, config.deltaSha256)
                if (check == VerseUpdateIntegrity.Verification.MISMATCH) {
                    return false
                }
            }

            val installedApk = File(context.applicationInfo.sourceDir)
            VerseDeltaPatcher.applyPatch(
                oldApk = installedApk,
                patchFile = patchFile,
                outputApk = tempApk,
                expectedFromVersionCode = config.deltaFromVersionCode,
                expectedToVersionCode = config.deltaToVersionCode,
            )

            deleteQuietly(outputApk)
            if (!tempApk.renameTo(outputApk)) {
                tempApk.copyTo(outputApk, overwrite = true)
                deleteQuietly(tempApk)
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            logcat(LogPriority.WARN, e) { "Delta update failed; falling back to full APK" }
            false
        } finally {
            deleteQuietly(patchFile)
            deleteQuietly(tempApk)
        }
    }

    /** Outcome of an install attempt, ready for the UI to render. */
    enum class InstallResult {
        /** The system installer was launched. */
        STARTED,

        /** This copy is re-signed; updates are refused. */
        BLOCKED_TAMPERED,

        /** The file failed verification and was deleted. */
        VERIFICATION_FAILED,

        /** The installer could not be started. */
        FAILED,
    }

    companion object {
        private const val TAG = "AppUpdateDownload"
        private const val UPDATE_APK_NAME = "update.apk"

        const val EXTRA_DOWNLOAD_URL = "DOWNLOAD_URL"
        const val EXTRA_DOWNLOAD_TITLE = "DOWNLOAD_TITLE"

        /**
         * File the downloaded update is written to. Internal storage
         * ([Context.getFilesDir]) keeps the APK out of reach of other
         * apps and of shared-storage tampering between download and
         * install; the location is covered by the FileProvider paths
         * (`provider_paths.xml`), so the install intent works.
         */
        fun updateApkFile(context: Context): File {
            return File(context.filesDir, UPDATE_APK_NAME)
        }

        /**
         * Every location a downloaded update may live in, newest first:
         * the internal files dir, then the legacy cache locations older
         * builds downloaded to, so an update fetched before the move to
         * internal storage is still found.
         */
        private fun updateApkCandidates(context: Context): List<File> {
            return listOfNotNull(context.filesDir, context.externalCacheDir, context.cacheDir)
                .map { File(it, UPDATE_APK_NAME) }
                .distinctBy { it.absolutePath }
        }

        /**
         * The downloaded update ready to install, or null when there is none.
         * A file only counts when it is a readable APK of this app with a
         * higher version code than the running build, so a stale APK left
         * behind by an already-installed update never prompts again. As
         * defense in depth the archive signer is checked here too: a file
         * not signed by the Verse release key is deleted and never offered,
         * even if it was swapped in after the download-time verification.
         */
        @Suppress("DEPRECATION")
        fun downloadedUpdate(context: Context): DownloadedAppUpdate? {
            // A re-signed copy is never offered an update to install.
            if (AppSignatureGuard.isTampered(context)) return null
            for (file in updateApkCandidates(context)) {
                if (!file.isFile || file.length() == 0L) continue
                val info = runCatching {
                    context.packageManager.getPackageArchiveInfo(file.absolutePath, 0)
                }.getOrNull() ?: continue
                if (info.packageName != context.packageName) continue
                val archiveVersionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    info.longVersionCode
                } else {
                    info.versionCode.toLong()
                }
                if (archiveVersionCode <= BuildConfig.VERSION_CODE) continue
                if (AppSignatureGuard.archiveSignerCheck(context, file) ==
                    AppSignatureGuard.SignerCheck.MISMATCH
                ) {
                    deleteQuietly(file)
                    CrashReporter.reportError(
                        context,
                        "update-verify",
                        IllegalStateException("Downloaded APK signer mismatch"),
                    )
                    continue
                }
                return DownloadedAppUpdate(file, info.versionName, archiveVersionCode)
            }
            return null
        }

        /**
         * Emits the ready-to-install downloaded update now and whenever the
         * download work changes state, so an in-app install surface can
         * appear as soon as a download finishes without relying on the
         * install notification being delivered.
         */
        fun observeDownloadedUpdate(context: Context): Flow<DownloadedAppUpdate?> {
            return context.workManager
                .getWorkInfosFlow(WorkQuery.Builder.fromTags(listOf(TAG)).build())
                .map { withIOContext { downloadedUpdate(context) } }
                .distinctUntilChanged()
        }

        /**
         * Launches the system installer for a downloaded update, after
         * re-verifying it: the signature guard must not report a
         * re-signed copy, the archive must be signed by the Verse
         * release key, and the file must still hash to the SHA-256 the
         * backend published for its version (when one is published).
         * Verification runs again here, not only at download time, so
         * the install intent never fires for a file that was swapped
         * or corrupted after the download finished. A failed file is
         * deleted and reported; the intent is never fired for it. A
         * refused install also cancels any install-prompt notification
         * still pointing at the file.
         */
        suspend fun install(context: Context, update: DownloadedAppUpdate): InstallResult {
            val blocked = withIOContext {
                when {
                    AppSignatureGuard.isTampered(context) -> InstallResult.BLOCKED_TAMPERED

                    verifyDownloadedApk(context, update.file, update.versionCode) ==
                        VerseUpdateIntegrity.Verification.MISMATCH -> {
                        deleteQuietly(update.file)
                        InstallResult.VERIFICATION_FAILED
                    }

                    else -> null
                }
            }
            if (blocked != null) {
                context.cancelNotification(Notifications.ID_APP_UPDATE_PROMPT)
                return blocked
            }
            return runCatching {
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(update.file.getUriCompat(context), MangaExtensionInstaller.APK_MIME)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
                }
                context.startActivity(intent)
            }.fold(
                onSuccess = { InstallResult.STARTED },
                onFailure = { InstallResult.FAILED },
            )
        }

        /**
         * Starts the update download. Returns false when this copy is
         * re-signed and the update path is refused, so the caller can
         * surface the blocked message instead of failing silently.
         */
        fun start(context: Context, url: String, title: String? = null): Boolean {
            // A re-signed copy never enters the update path.
            if (AppSignatureGuard.isTampered(context)) return false
            val constraints = Constraints(
                requiredNetworkType = NetworkType.CONNECTED,
            )

            val request = OneTimeWorkRequestBuilder<AppUpdateDownloadJob>()
                .setConstraints(constraints)
                .addTag(TAG)
                .setInputData(
                    workDataOf(
                        EXTRA_DOWNLOAD_URL to url,
                        EXTRA_DOWNLOAD_TITLE to title,
                    ),
                )
                .build()

            context.workManager.enqueueUniqueWork(TAG, ExistingWorkPolicy.REPLACE, request)
            return true
        }

        fun stop(context: Context) {
            context.workManager.cancelUniqueWork(TAG)
        }

        /**
         * Full verification of a downloaded update [file] of
         * [downloadedVersionCode]: the archive signer must be the Verse
         * release key (a signer mismatch is decisive; an unreadable
         * signer falls back to the hash result), and the file must hash
         * to the SHA-256 bound to its exact version. The published hash
         * belongs to one build, so when the downloaded version disagrees
         * with the stored config the config is refetched once before
         * deciding; a failed refetch, or a version that still cannot be
         * bound to a published hash, is
         * [VerseUpdateIntegrity.Verification.UNVERIFIABLE] — the update
         * proceeds under the signer check rather than being deleted on
         * a hash that was never published for it. Mismatches are
         * reported here; callers delete the file and notify the user.
         */
        private suspend fun verifyDownloadedApk(
            context: Context,
            file: File,
            downloadedVersionCode: Long,
        ): VerseUpdateIntegrity.Verification {
            val signer = AppSignatureGuard.archiveSignerCheck(context, file)
            if (signer == AppSignatureGuard.SignerCheck.MISMATCH) {
                CrashReporter.reportError(
                    context,
                    "update-verify",
                    IllegalStateException("Downloaded APK signer mismatch"),
                )
                return VerseUpdateIntegrity.Verification.MISMATCH
            }

            val checker = runCatching { Injekt.get<VerseUpdateChecker>() }.getOrNull()
            var binding = VerseUpdateIntegrity.hashBinding(
                downloadedVersionCode = downloadedVersionCode,
                configLatestVersionCode = checker?.cachedConfig()?.latestVersionCode,
                persistedHashVersionCode = checker?.persistedHashVersionCode(),
                alreadyRefetched = false,
            )
            if (binding == VerseUpdateIntegrity.HashBinding.REFETCH_CONFIG) {
                val freshConfig = checker?.refreshConfig()
                    ?: return VerseUpdateIntegrity.Verification.UNVERIFIABLE
                binding = VerseUpdateIntegrity.hashBinding(
                    downloadedVersionCode = downloadedVersionCode,
                    configLatestVersionCode = freshConfig.latestVersionCode,
                    persistedHashVersionCode = checker?.persistedHashVersionCode(),
                    alreadyRefetched = true,
                )
            }

            val hashResult = when (binding) {
                VerseUpdateIntegrity.HashBinding.VERIFY_AGAINST_HASH -> {
                    VerseUpdateIntegrity.verifyApk(
                        file,
                        checker?.expectedApkSha256(downloadedVersionCode).orEmpty(),
                    )
                }

                VerseUpdateIntegrity.HashBinding.REFETCH_CONFIG,
                VerseUpdateIntegrity.HashBinding.UNVERIFIABLE,
                -> VerseUpdateIntegrity.Verification.UNVERIFIABLE
            }
            if (hashResult == VerseUpdateIntegrity.Verification.MISMATCH) {
                CrashReporter.reportError(
                    context,
                    "update-verify",
                    IllegalStateException("Downloaded APK SHA-256 mismatch"),
                )
            }
            return VerseUpdateIntegrity.combineVerification(hashResult, signer)
        }

        /**
         * Version code of the APK archive at [file], or null when the
         * archive is unreadable or is not this app.
         */
        @Suppress("DEPRECATION")
        private fun archiveVersionCode(context: Context, file: File): Long? {
            val info = runCatching {
                context.packageManager.getPackageArchiveInfo(file.absolutePath, 0)
            }.getOrNull() ?: return null
            if (info.packageName != context.packageName) return null
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode
            } else {
                info.versionCode.toLong()
            }
        }

        /** Deletes update files in the legacy cache locations, keeping [keep]. */
        private fun deleteLegacyUpdateFiles(context: Context, keep: File) {
            updateApkCandidates(context)
                .filter { it.absolutePath != keep.absolutePath }
                .forEach { deleteQuietly(it) }
        }

        private fun deleteQuietly(file: File) {
            runCatching { file.delete() }
        }
    }
}

/** A downloaded app update that is newer than the running build. */
data class DownloadedAppUpdate(
    val file: File,
    val versionName: String?,
    val versionCode: Long,
)
