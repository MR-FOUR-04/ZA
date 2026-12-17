package eu.kanade.tachiyomi.data.backend

import android.content.Context
import android.content.SharedPreferences
import eu.kanade.tachiyomi.BuildConfig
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
 * Fetches at most once per day and persists the last known config, so a
 * build below the minimum supported version stays blocked on every launch
 * (including offline ones) until it updates. When the backend is not
 * configured, or a fetch fails with no stored config, the result is always
 * [VerseUpdateLogic.Decision.NONE]: offline users are never blocked or
 * annoyed by a check that could not run.
 */
class VerseUpdateChecker(
    context: Context,
    private val config: VerseBackendConfig,
    private val api: VerseBackendApi,
    private val json: Json,
) {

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
        var remoteConfig = loadConfig()
        if (VerseUpdateLogic.shouldCheck(nowMs, prefs.getLong(KEY_LAST_CHECK, 0L))) {
            // Record the attempt first so a failing network is retried
            // tomorrow, not on every launch.
            prefs.edit().putLong(KEY_LAST_CHECK, nowMs).apply()
            try {
                remoteConfig = api.getRemoteConfig()
                saveConfig(remoteConfig)
            } catch (_: Exception) {
                // Keep the last known config (possibly null): a blocked
                // build stays blocked, everyone else sees nothing.
            }
        }
        val decision = VerseUpdateLogic.decide(
            currentVersionCode = BuildConfig.VERSION_CODE,
            config = remoteConfig,
            nowMs = nowMs,
            snoozedUntilMs = prefs.getLong(KEY_SNOOZED_UNTIL, 0L),
        )
        return VerseUpdateState(decision, remoteConfig)
    }

    /** Snoozes the soft prompt for three days after the user taps "Later". */
    fun snoozeSoftPrompt(nowMs: Long = System.currentTimeMillis()) {
        prefs.edit().putLong(KEY_SNOOZED_UNTIL, VerseUpdateLogic.snoozeUntil(nowMs)).apply()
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
        prefs.edit()
            .putString(KEY_CONFIG, json.encodeToString(VerseRemoteConfig.serializer(), remoteConfig))
            .apply()
    }

    private companion object {
        const val PREFS_NAME = "verse_update_check"
        const val KEY_LAST_CHECK = "last_check_ms"
        const val KEY_SNOOZED_UNTIL = "snoozed_until_ms"
        const val KEY_CONFIG = "remote_config"
    }
}
