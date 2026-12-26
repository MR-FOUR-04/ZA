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

    enum class Decision {
        /** Up to date or unconfigured: show nothing. */
        NONE,

        /** A newer build exists: dismissible prompt with Update / Later. */
        SOFT_PROMPT,

        /** Below the minimum supported build: blocking dialog, update only. */
        BLOCKED,
    }

    /** True when a fresh config fetch is due (never checked, or interval elapsed). */
    fun shouldCheck(nowMs: Long, lastCheckMs: Long): Boolean {
        if (lastCheckMs <= 0) return true
        val elapsed = nowMs - lastCheckMs
        // A last-check stamp far in the future (clock moved backwards)
        // must not suppress checks until real time catches up.
        return elapsed >= CHECK_INTERVAL_MS || elapsed <= -CHECK_INTERVAL_MS
    }

    /**
     * Decide what (if anything) to show for [currentVersionCode] given the
     * last known [config] (null when never fetched). "Later" only
     * dismisses the prompt for the current app entry: it is shown again
     * on every entry until the user updates, so the legacy snooze
     * parameters are ignored. A missing or all-zero config never prompts.
     */
    fun decide(
        currentVersionCode: Int,
        config: VerseRemoteConfig?,
        @Suppress("UNUSED_PARAMETER") nowMs: Long,
        @Suppress("UNUSED_PARAMETER") snoozedUntilMs: Long,
        @Suppress("UNUSED_PARAMETER") snoozedVersionCode: Int = 0,
    ): Decision {
        if (config == null) return Decision.NONE
        if (config.minSupportedVersionCode > 0 && currentVersionCode < config.minSupportedVersionCode) {
            return Decision.BLOCKED
        }
        if (config.latestVersionCode > 0 && currentVersionCode < config.latestVersionCode) {
            return Decision.SOFT_PROMPT
        }
        return Decision.NONE
    }
}
