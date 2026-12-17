package tachiyomi.domain.backend.model

import java.text.Normalizer

/**
 * Pure sync/auth decisions for the Verse backend, kept DI-free so unit
 * tests cover them without Android or network. The merge rules mirror
 * backend/src/sync.ts: last-write-wins per entry by client updatedAt,
 * ties keep the stored entry.
 */
object VerseSyncLogic {

    /** Incoming entry wins iff strictly newer; ties keep stored (stable). */
    fun incomingWins(incomingUpdatedAt: Long, storedUpdatedAt: Long?): Boolean {
        return storedUpdatedAt == null || incomingUpdatedAt > storedUpdatedAt
    }

    /**
     * Merges [incoming] into [stored] by entry key with LWW. Returns the
     * merged map; entries absent from [incoming] are kept as-is.
     */
    fun merge(
        stored: Map<String, SyncLibraryEntry>,
        incoming: List<SyncLibraryEntry>,
    ): Map<String, SyncLibraryEntry> {
        val merged = stored.toMutableMap()
        for (entry in incoming) {
            val current = merged[entry.key]
            if (incomingWins(entry.updatedAt, current?.updatedAt)) {
                merged[entry.key] = entry
            }
        }
        return merged
    }

    /**
     * Next updatedAt for a locally changed entry: never moves backwards,
     * even if the device clock does.
     */
    fun nextUpdatedAt(previousUpdatedAt: Long?, nowMs: Long): Long {
        val previous = previousUpdatedAt ?: 0L
        return if (nowMs > previous) nowMs else previous + 1
    }

    /**
     * Entries whose payload differs from the last synced snapshot, plus
     * soft-delete tombstones for keys that vanished locally. Payload
     * comparison ignores updatedAt (timestamps are assigned on change).
     */
    fun diff(
        previous: Map<String, SyncLibraryEntry>,
        current: Map<String, SyncLibraryEntry>,
        nowMs: Long,
    ): List<SyncLibraryEntry> {
        val changed = mutableListOf<SyncLibraryEntry>()
        for ((key, entry) in current) {
            val before = previous[key]
            if (before == null || !samePayload(before, entry)) {
                changed += entry.copy(updatedAt = nextUpdatedAt(before?.updatedAt, nowMs))
            }
        }
        for ((key, before) in previous) {
            if (key !in current && !before.deleted) {
                changed += before.copy(
                    deleted = true,
                    updatedAt = nextUpdatedAt(before.updatedAt, nowMs),
                )
            }
        }
        return changed
    }

    /** Payload equality for sync purposes (everything except updatedAt). */
    fun samePayload(a: SyncLibraryEntry, b: SyncLibraryEntry): Boolean {
        return a.copy(updatedAt = 0) == b.copy(updatedAt = 0)
    }

    /** Chunks a push payload to the backend's 500-entry batch limit. */
    fun chunkForPush(entries: List<SyncLibraryEntry>): List<List<SyncLibraryEntry>> {
        return entries.chunked(MAX_PUSH_BATCH)
    }

    const val MAX_PUSH_BATCH = 500

    /** Retry delay for sync failures: 30s, 2m, 10m, then capped at 30m. */
    fun backoffMs(attempt: Int): Long {
        return when {
            attempt <= 0 -> 30_000L
            attempt == 1 -> 120_000L
            attempt == 2 -> 600_000L
            else -> 1_800_000L
        }
    }
}

/** Access-token refresh decisions (backend access TTL is 1h). */
object VerseAuthLogic {

    /** Refresh proactively when the access token expires within a minute. */
    const val REFRESH_SKEW_MS = 60_000L

    fun shouldRefresh(expiresAtMs: Long, nowMs: Long): Boolean {
        return expiresAtMs - nowMs <= REFRESH_SKEW_MS
    }

    /** A 401 triggers exactly one refresh + retry; other codes never do. */
    fun shouldRetryAfterRefresh(statusCode: Int, alreadyRetried: Boolean): Boolean {
        return statusCode == 401 && !alreadyRetried
    }
}

/**
 * Work-key computation mirroring backend/src/sync.ts workKeyFor, so the
 * app can address /works/:key/aggregate without a prior rating round-trip.
 */
object VerseWorkKey {

    fun forWork(anilistId: Long?, title: String, type: String): String {
        if (anilistId != null && anilistId > 0) return "anilist:$anilistId"
        return "title:${normalizeTitle(title)}|$type"
    }

    fun normalizeTitle(title: String): String {
        val decomposed = Normalizer.normalize(title, Normalizer.Form.NFKD)
        val stripped = decomposed.replace(COMBINING_MARKS, "")
        return stripped
            .lowercase()
            .replace(NON_KEY_CHARS, " ")
            .trim()
            .replace(WHITESPACE, " ")
    }

    private val COMBINING_MARKS = Regex("[\\u0300-\\u036f]")
    private val NON_KEY_CHARS = Regex("[^a-z0-9\\u0600-\\u06FF]+")
    private val WHITESPACE = Regex("\\s+")
}
