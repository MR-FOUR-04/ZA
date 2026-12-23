package tachiyomi.domain.backend.model

/**
 * Pure decision logic for the Verse force-update mechanism. The app polls
 * `GET /config` at most once per [CHECK_INTERVAL_MS]; the last fetched
 * config is persisted so a blocked build stays blocked on every launch,
 * even offline and inside the check window.
 */
object VerseUpdateLogic {

    /** Fetch the remote config at most once per 10 minutes. */
    const val CHECK_INTERVAL_MS = 10 * 60 * 1000L

    /** "Later" on the soft prompt snoozes it for three days. */
    const val SNOOZE_MS = 3 * 24 * 60 * 60 * 1000L

    enum class Decision {
        /** Up to date, unconfigured, or snoozed: show nothing. */
        NONE,

        /** A newer build exists: dismissible prompt with Update / Later. */
        SOFT_PROMPT,

        /** Below the minimum supported build: blocking dialog, update only. */
        BLOCKED,
    }

    /** True when a fresh config fetch is due (never checked, or interval elapsed). */
    fun shouldCheck(nowMs: Long, lastCheckMs: Long): Boolean {
        return lastCheckMs <= 0 || nowMs - lastCheckMs >= CHECK_INTERVAL_MS
    }

    /**
     * Decide what (if anything) to show for [currentVersionCode] given the
     * last known [config] (null when never fetched) and the soft-prompt
     * snooze deadline. Blocking always wins over snoozing; a missing or
     * all-zero config never prompts.
     */
    fun decide(
        currentVersionCode: Int,
        config: VerseRemoteConfig?,
        nowMs: Long,
        snoozedUntilMs: Long,
    ): Decision {
        if (config == null) return Decision.NONE
        if (config.minSupportedVersionCode > 0 && currentVersionCode < config.minSupportedVersionCode) {
            return Decision.BLOCKED
        }
        if (config.latestVersionCode > 0 && currentVersionCode < config.latestVersionCode) {
            return if (nowMs < snoozedUntilMs) Decision.NONE else Decision.SOFT_PROMPT
        }
        return Decision.NONE
    }

    /** Snooze deadline after the user taps "Later". */
    fun snoozeUntil(nowMs: Long): Long = nowMs + SNOOZE_MS
}
