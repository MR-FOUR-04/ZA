package eu.kanade.tachiyomi.data.updater

import android.content.Context
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.data.backend.VerseUpdateChecker
import eu.kanade.tachiyomi.security.AppSignatureGuard
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.domain.release.interactor.GetApplicationRelease
import tachiyomi.domain.release.model.Release
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * Manual/launch update check against the Verse backend config — the
 * same source of truth as the force-update gate.
 *
 * This used to query the upstream Aniyomi GitHub repository and
 * compare Verse's version name against Aniyomi's tags, which could
 * offer another app's APK as a "Verse update" (then fail package
 * verification after a full download) or report no update while the
 * backend already published one. Version comparison is by version
 * code against `latestVersionCode`, never by version-name strings.
 */
class AppUpdateChecker {

    suspend fun checkForUpdate(context: Context, forceCheck: Boolean = false): GetApplicationRelease.Result {
        return withIOContext {
            // A re-signed copy never enters the update path: an official
            // update cannot install over a different signer, and
            // offering one would mask the tampering.
            if (AppSignatureGuard.isTampered(context)) {
                return@withIOContext GetApplicationRelease.Result.NoNewUpdate
            }

            val checker = runCatching { Injekt.get<VerseUpdateChecker>() }.getOrNull()
                ?: return@withIOContext GetApplicationRelease.Result.NoNewUpdate
            // A manual check always fetches fresh config; a launch
            // check reuses the stored one (the launch gate owns the
            // fetch cadence and the prompt).
            val config = if (forceCheck) {
                checker.refreshConfig() ?: checker.cachedConfig()
            } else {
                checker.cachedConfig()
            } ?: return@withIOContext GetApplicationRelease.Result.NoNewUpdate

            if (config.latestVersionCode <= BuildConfig.VERSION_CODE ||
                config.downloadUrl.isBlank()
            ) {
                return@withIOContext GetApplicationRelease.Result.NoNewUpdate
            }

            val release = Release(
                version = config.latestVersionCode.toString(),
                info = config.updateMessage,
                releaseLink = OFFICIAL_UPDATE_URL,
                downloadLink = config.downloadUrl,
            )
            // No notification here: every caller already surfaces the
            // result in-app (launch gate dialog / About update
            // screen), and posting one too duplicates the alert.
            GetApplicationRelease.Result.NewUpdate(release)
        }
    }
}

/** Official Verse download/install page; the only website the update flow opens. */
const val OFFICIAL_UPDATE_URL = "https://asgardverse.com/#install"
