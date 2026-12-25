package eu.kanade.tachiyomi.data.calendar

import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.domain.calendar.QuietHours
import tachiyomi.domain.calendar.ReminderSettings
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * Release-calendar choices, all local to the device. Reminders are
 * opt-in: a library can hold hundreds of works and nobody asked to
 * be pinged about all of them. The notified ledger is what makes
 * every reminder fire at most once across reboots and re-runs.
 */
class CalendarPreferences(
    private val preferenceStore: PreferenceStore = Injekt.get(),
) {

    fun airingReminders() = preferenceStore.getBoolean(KEY_AIRING_REMINDERS, false)

    fun mangaDigest() = preferenceStore.getBoolean(KEY_MANGA_DIGEST, false)

    /** Replace explicit-hentai titles with a generic label in notifications. */
    fun hideAdultTitles() = preferenceStore.getBoolean(KEY_HIDE_ADULT_TITLES, true)

    fun quietStartMinute() = preferenceStore.getInt(
        KEY_QUIET_START,
        QuietHours.DEFAULT.startMinute,
    )

    fun quietEndMinute() = preferenceStore.getInt(
        KEY_QUIET_END,
        QuietHours.DEFAULT.endMinute,
    )

    fun quietHours(): QuietHours = QuietHours(
        startMinute = quietStartMinute().get().mod(QuietHours.MINUTES_PER_DAY),
        endMinute = quietEndMinute().get().mod(QuietHours.MINUTES_PER_DAY),
    )

    /** Work keys ("anime:12" / "manga:34") the user muted. */
    fun mutedWorks() = preferenceStore.getStringSet(KEY_MUTED_WORKS, emptySet())

    fun isMuted(workKey: String): Boolean = workKey in mutedWorks().get()

    fun setMuted(workKey: String, muted: Boolean) {
        val current = mutedWorks().get().toMutableSet()
        if (muted) current += workKey else current -= workKey
        mutedWorks().set(current)
    }

    fun notifiedKeys() = preferenceStore.getStringSet(KEY_NOTIFIED, emptySet())

    fun markNotified(keys: Collection<String>) {
        if (keys.isEmpty()) return
        synchronized(LEDGER_LOCK) {
            notifiedKeys().set(notifiedKeys().get() + keys)
        }
    }

    /**
     * Atomically claims [keys] in the dedupe ledger BEFORE posting,
     * returning only the keys this caller won. Two overlapping
     * worker runs (periodic sweep + one-time wake) can therefore
     * never both post the same reminder: the loser sees its keys
     * already claimed and stays silent. Claimants that then fail
     * to post (permission denied, exception) must hand the keys
     * back with [releaseNotified] so the reminder is not burned.
     */
    fun claimNotified(keys: Collection<String>): Set<String> {
        if (keys.isEmpty()) return emptySet()
        synchronized(LEDGER_LOCK) {
            val current = notifiedKeys().get()
            val claimed = keys.filter { it !in current }.toSet()
            if (claimed.isNotEmpty()) {
                notifiedKeys().set(current + claimed)
            }
            return claimed
        }
    }

    /** Rolls back a [claimNotified] that never actually posted. */
    fun releaseNotified(keys: Collection<String>) {
        if (keys.isEmpty()) return
        synchronized(LEDGER_LOCK) {
            notifiedKeys().set(notifiedKeys().get() - keys.toSet())
        }
    }

    /** Last reminder-worker run, for setup() debouncing. */
    fun lastWorkerRunMs() = preferenceStore.getLong(KEY_LAST_WORKER_RUN, 0L)

    /**
     * Drops ledger entries that can never be planned again: digest
     * keys older than a month and airing keys whose broadcast is a
     * week past. Keeps the set bounded without risking a repeat.
     */
    fun pruneNotified(nowMs: Long) {
        synchronized(LEDGER_LOCK) {
            pruneNotifiedLocked(nowMs)
        }
    }

    private fun pruneNotifiedLocked(nowMs: Long) {
        val kept = notifiedKeys().get().filter { key ->
            when {
                key.startsWith("digest:") -> {
                    val date = key.removePrefix("digest:")
                    val parsed = runCatching {
                        java.time.LocalDate.parse(date)
                            .atStartOfDay(java.time.ZoneId.systemDefault())
                            .toInstant().toEpochMilli()
                    }.getOrNull()
                    parsed == null || nowMs - parsed < DIGEST_KEEP_MS
                }

                key.startsWith("airing:") -> {
                    val atMs = key.substringAfterLast(':').toLongOrNull()
                    atMs == null || nowMs - atMs < AIRING_KEEP_MS
                }

                else -> true
            }
        }.toSet()
        if (kept.size != notifiedKeys().get().size) {
            notifiedKeys().set(kept)
        }
    }

    fun reminderSettings(adultVisible: Boolean): ReminderSettings = ReminderSettings(
        airingReminders = airingReminders().get(),
        mangaDigest = mangaDigest().get(),
        quietHours = quietHours(),
        adultVisible = adultVisible,
    )

    private companion object {
        /**
         * One ledger lock per process: screen, sweep worker and
         * one-time worker all build their own CalendarPreferences
         * over the same store, and get-then-set is not atomic.
         */
        val LEDGER_LOCK = Any()

        const val KEY_AIRING_REMINDERS = "verse_calendar_airing_reminders"
        const val KEY_MANGA_DIGEST = "verse_calendar_manga_digest"
        const val KEY_HIDE_ADULT_TITLES = "verse_calendar_hide_adult_titles"
        const val KEY_QUIET_START = "verse_calendar_quiet_start_minute"
        const val KEY_QUIET_END = "verse_calendar_quiet_end_minute"
        const val KEY_MUTED_WORKS = "verse_calendar_muted_works"
        const val KEY_NOTIFIED = "verse_calendar_notified_ledger"
        const val KEY_LAST_WORKER_RUN = "verse_calendar_last_worker_run_ms"
        const val DIGEST_KEEP_MS = 31L * 24 * 60 * 60 * 1000
        const val AIRING_KEEP_MS = 7L * 24 * 60 * 60 * 1000
    }
}
