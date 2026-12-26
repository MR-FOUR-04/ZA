package eu.kanade.tachiyomi.data.backend

import android.content.Context
import android.content.SharedPreferences
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.crash.CrashReporter
import eu.kanade.tachiyomi.security.AppSignatureGuard
import eu.kanade.tachiyomi.security.VerseUpdateIntegrity
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import tachiyomi.domain.backend.model.VerseRemoteConfig
import tachiyomi.domain.backend.model.VerseUpdateLogic

/** Outcome of a launch-time update check, ready for the UI to render. */
data class VerseUpdateState(
    val decision: VerseUpdateLogic.Decision,
    val config: VerseRemoteConfig?,
)

/**
 * Launch-time force-update check against the Verse backend's `GET /config`.
 *
 * Fetches at most once per check interval and persists the last known config, so a
 * build below the minimum supported version stays blocked on every launch
 * (including offline ones) until it updates. When the backend is not
 * configured, or a fetch fails with no stored config, the result is always
 * [VerseUpdateLogic.Decision.NONE]: offline users are never blocked or
 * annoyed by a check that could not run.
 *
 * The last verifiable `(versionCode, apkSha256)` pair the backend published
 * is persisted alongside the config and never downgraded: if a later config
 * for the same version carries an empty or malformed hash, the persisted
 * hash is used instead of silently dropping verification for that version.
 */
class VerseUpdateChecker(
    context: Context,
    private val config: VerseBackendConfig,
    private val api: VerseBackendApi,
    private val json: Json,
) {

    private val appContext: Context = context.applicationContext

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /**
     * Refreshes the remote config when due, then evaluates the update
     * decision for this build. Safe to call on every launch.
     */
    suspend fun checkOnLaunch(nowMs: Long = System.currentTimeMillis()): VerseUpdateState {
        if (!config.isConfigured) {
            return VerseUpdateState(VerseUpdateLogic.Decision.NONE, null)
        }
        clearLegacySnooze()
        var remoteConfig = loadConfig()
        if (VerseUpdateLogic.shouldCheck(nowMs, prefs.getLong(KEY_LAST_CHECK, 0L))) {
            // Record the attempt first so a failing network is retried
            // tomorrow, not on every launch.
            prefs.edit().putLong(KEY_LAST_CHECK, nowMs).apply()
            try {
                remoteConfig = api.getRemoteConfig()
                saveConfig(remoteConfig)
            } catch (e: Exception) {
                // Keep the last known config (possibly null): a blocked
                // build stays blocked, everyone else sees nothing.
                CrashReporter.reportError(appContext, "update-check", e)
            }
        }
        val decision = VerseUpdateLogic.decide(
            currentVersionCode = BuildConfig.VERSION_CODE,
            config = remoteConfig,
            nowMs = nowMs,
            snoozedUntilMs = prefs.getLong(KEY_SNOOZED_UNTIL, 0L),
            snoozedVersionCode = prefs.getInt(KEY_SNOOZED_VERSION, 0),
        )
        // A re-signed copy never enters the update path: an official
        // update cannot install over a different signer, and prompting
        // for one would mask the tampering the signature warning exists
        // to surface. The config is still fetched and stored above so
        // its integrity data stays current.
        val effectiveDecision = if (AppSignatureGuard.isTampered(appContext)) {
            VerseUpdateLogic.Decision.NONE
        } else {
            decision
        }
        return VerseUpdateState(effectiveDecision, remoteConfig)
    }

    /** The last stored remote config, without any network access. */
    fun cachedConfig(): VerseRemoteConfig? = loadConfig()

    /**
     * Fetches `GET /config` now, outside the once-per-day launch cadence,
     * and persists the result. Used when a downloaded update's version
     * does not match the stored config, so verification binds to the
     * config the backend serves today rather than a stale one. Returns
     * the fresh config, or null when the backend is unconfigured or the
     * fetch fails; the stored config is left untouched on failure.
     */
    suspend fun refreshConfig(): VerseRemoteConfig? {
        if (!config.isConfigured) return null
        return try {
            val fresh = api.getRemoteConfig()
            saveConfig(fresh)
            fresh
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            CrashReporter.reportError(appContext, "update-check", e)
            null
        }
    }

    /**
     * SHA-256 the backend published for the current update APK, or empty
     * when none is known. Read from the stored config, so it is available
     * offline and inside background work.
     */
    fun expectedApkSha256(): String {
        return expectedApkSha256(loadConfig()?.latestVersionCode?.toLong() ?: 0L)
    }

    /**
     * SHA-256 bound to [versionCode]: the stored config's hash when the
     * config is for exactly this version (or publishes a hash without a
     * version), falling back to the persisted verifiable hash for this
     * version so a config that lost its hash cannot downgrade a known
     * hash to unverifiable. Empty when no hash is known for the version.
     */
    fun expectedApkSha256(versionCode: Long): String {
        val remoteConfig = loadConfig()
        val configHash = remoteConfig?.apkSha256.orEmpty()
        val configApplies = remoteConfig != null &&
            (
                remoteConfig.latestVersionCode == 0 ||
                    remoteConfig.latestVersionCode.toLong() == versionCode
                )
        if (configApplies && VerseUpdateIntegrity.isVerifiable(configHash)) {
            return configHash
        }
        if (persistedHashVersionCode() == versionCode) {
            val persistedHash = prefs.getString(KEY_VERIFIED_HASH, "").orEmpty()
            if (VerseUpdateIntegrity.isVerifiable(persistedHash)) {
                return persistedHash
            }
        }
        return if (configApplies) configHash else ""
    }

    /** Version of the persisted verifiable hash, or null when none is stored. */
    fun persistedHashVersionCode(): Long? {
        return prefs.getLong(KEY_VERIFIED_HASH_VERSION, 0L).takeIf { it > 0 }
    }

    /**
     * "Later" no longer snoozes: the prompt returns on every app entry
     * until the user updates. Clear any legacy three-day snooze written
     * by older builds so it cannot hide the prompt.
     */
    fun clearLegacySnooze() {
        if (prefs.contains(KEY_SNOOZED_UNTIL) || prefs.contains(KEY_SNOOZED_VERSION)) {
            prefs.edit().remove(KEY_SNOOZED_UNTIL).remove(KEY_SNOOZED_VERSION).apply()
        }
    }

    private fun loadConfig(): VerseRemoteConfig? {
        val raw = prefs.getString(KEY_CONFIG, null) ?: return null
        return try {
            json.decodeFromString<VerseRemoteConfig>(raw)
        } catch (_: Exception) {
            null
        }
    }

    private fun saveConfig(remoteConfig: VerseRemoteConfig) {
        val editor = prefs.edit()
            .putString(KEY_CONFIG, json.encodeToString(VerseRemoteConfig.serializer(), remoteConfig))
        // Persist the last verifiable (version, hash) pair so a later
        // config for the same version with a missing or malformed hash
        // cannot downgrade verification to unverifiable.
        if (remoteConfig.latestVersionCode > 0 &&
            VerseUpdateIntegrity.isVerifiable(remoteConfig.apkSha256)
        ) {
            editor.putLong(KEY_VERIFIED_HASH_VERSION, remoteConfig.latestVersionCode.toLong())
                .putString(
                    KEY_VERIFIED_HASH,
                    VerseUpdateIntegrity.normalizeSha256(remoteConfig.apkSha256),
                )
        }
        editor.apply()
    }

    private companion object {
        const val PREFS_NAME = "verse_update_check"
        const val KEY_LAST_CHECK = "last_check_ms"
        const val KEY_SNOOZED_UNTIL = "snoozed_until_ms"
        const val KEY_SNOOZED_VERSION = "snoozed_version_code"
        const val KEY_CONFIG = "remote_config"
        const val KEY_VERIFIED_HASH_VERSION = "verified_hash_version_code"
        const val KEY_VERIFIED_HASH = "verified_hash_sha256"
    }
}
