package tachiyomi.domain.backend.model

import java.text.Normalizer

/**
 * Pure sync/auth decisions for the Verse backend, kept DI-free so unit
 * tests cover them without Android or network. The merge rules mirror
 * backend/src/sync.ts: last-write-wins per entry by client updatedAt.
 * Plain stamp comparison keeps ties stable, but pull-apply uses the
 * tie-break below: on a same-millisecond tie with differing payloads
 * the server copy is the authority, otherwise the losing local payload
 * would diverge from the server forever (Wave 0b fix2, critic P2).
 */
object VerseSyncLogic {

    /** Incoming entry wins iff strictly newer; ties keep stored (stable). */
    fun incomingWins(incomingUpdatedAt: Long, storedUpdatedAt: Long?): Boolean {
        return storedUpdatedAt == null || incomingUpdatedAt > storedUpdatedAt
    }

    /**
     * Pull-merge winner: strictly newer wins, and a tie with a
     * *different* payload also wins — the incoming (server) copy is
     * the tie-break authority so a same-millisecond cross-device tie
     * converges instead of leaving the local DB showing a payload the
     * server will never accept (its push guard blocks re-push at an
     * equal stamp). A tie with the same payload stays a no-op.
     */
    fun incomingWinsTieBreak(incoming: SyncLibraryEntry, stored: SyncLibraryEntry?): Boolean {
        if (stored == null) return true
        if (incoming.updatedAt != stored.updatedAt) return incoming.updatedAt > stored.updatedAt
        return !samePayload(incoming, stored)
    }

    /**
     * Whether a pulled server entry must be applied to the local DB.
     *
     * The comparison target depends on whether the local DB holds an
     * unsynced edit (payload differs from the last synced snapshot):
     * - Unsynced local edit: LWW against the local entry's stamp, with
     *   the server winning ties (see [incomingWinsTieBreak]).
     * - No unsynced edit (local payload == snapshot payload): LWW
     *   against the snapshot stamp. The local history-derived stamp
     *   must not be the target here — a fast-clock device's local
     *   stamp stays in the future long after the server clamped its
     *   push, and comparing against it would blind the device to
     *   other devices' newer edits (Wave 0b fix2, critic P2).
     */
    fun shouldApplyServerEntry(
        serverEntry: SyncLibraryEntry,
        localEntry: SyncLibraryEntry?,
        knownEntry: SyncLibraryEntry?,
    ): Boolean {
        if (localEntry == null) return incomingWinsTieBreak(serverEntry, knownEntry)
        val localHasUnsyncedEdit = knownEntry == null || !samePayload(localEntry, knownEntry)
        return if (localHasUnsyncedEdit) {
            incomingWinsTieBreak(serverEntry, localEntry)
        } else {
            incomingWinsTieBreak(serverEntry, knownEntry)
        }
    }

    /**
     * Whether the heal pass must apply the synced snapshot entry over
     * the local DB entry.
     *
     * Heal repairs pre-existing snapshot/DB divergence (e.g. a tie
     * the old strict-newer guard blocked, whose seq the pull cursor
     * has already passed): where the DB payload differs from the
     * snapshot at an equal-or-older local stamp, the snapshot copy
     * wins and is applied now.
     *
     * One payload difference is never divergence: a pending local
     * unfavorite (local entry deleted, snapshot entry live). The
     * unfavorite is an unsynced edit whose tombstone push — stamped
     * on the server-corrected clock via [nextUpdatedAt] — orders it
     * correctly. Healing over it would re-favorite the entry before
     * the tombstone can fire; on a slow-clock device the unfavorite's
     * trigger stamp trails the snapshot stamp (inside the tolerated
     * 5-minute skew), so the stamp guard cannot tell the two apart
     * (Wave 0b fix4, critic P2). The guard is deliberately narrow:
     * the symmetric case (snapshot tombstone vs a stale local
     * favorite) still heals, applying the server delete over the
     * older local favorite — correct LWW — and a local favorite
     * stamped newer than the tombstone takes the push path
     * instead, where [mergedForPush] carries the furthest
     * progress/completion past the tombstone (Wave 0b fix5,
     * critic P2). Pull-apply tie semantics are untouched: a competing
     * server write tied with the unfavorite still wins there
     * ([shouldApplyServerEntry]); heal has no competing write, it
     * would manufacture the apply from an already-synced snapshot.
     */
    fun shouldHealApply(localEntry: SyncLibraryEntry, knownEntry: SyncLibraryEntry): Boolean {
        if (localEntry.deleted && !knownEntry.deleted) return false
        if (samePayload(localEntry, knownEntry)) return false
        return localEntry.updatedAt <= knownEntry.updatedAt
    }

    /**
     * Whether a local entry the push stamp guard would block must be
     * re-stamped and pushed anyway because this device is strictly
     * ahead in progress.
     *
     * Applying a server copy can never un-read chapters or un-see
     * episodes (furthest-progress model), so when the local progress
     * exceeds the known/server progress at an equal-or-older local
     * stamp, the server copy cannot be implemented locally and the
     * stamp guard would also block the higher local progress from
     * ever reaching the server — permanent divergence (Wave 0b
     * fix3, critic P2). Re-stamping the local entry past the known
     * stamp (see [nextUpdatedAt]) and pushing it makes every device
     * converge on the furthest progress.
     *
     * Guards against re-stamp loops: only a genuinely different
     * payload with strictly greater progress qualifies, tombstones
     * never re-stamp (a delete the server already holds must not be
     * resurrected by reading progress), and a local stamp already
     * newer than the known stamp takes the normal push path. After
     * the re-stamped push applies, the snapshot payload equals the
     * local payload, so the next sync does not re-stamp again.
     */
    fun shouldRestampForFurthestProgress(
        localEntry: SyncLibraryEntry,
        knownEntry: SyncLibraryEntry,
    ): Boolean {
        if (localEntry.deleted || knownEntry.deleted) return false
        if (localEntry.updatedAt > knownEntry.updatedAt) return false
        if (samePayload(localEntry, knownEntry)) return false
        return localEntry.progress.number > knownEntry.progress.number
    }

    /**
     * The entry to push when a local favorite is stamped newer than
     * a known tombstone (a re-favorite after a cross-device
     * delete), or null when this case does not apply.
     *
     * The tombstone carries the deleting device's furthest
     * progress, but applying it never lands that progress in the
     * local DB (the deleted branch only unfavorites), so a plain
     * re-favorite push trails the tombstone's progress and the
     * push loop's progress/completion guards block it on every
     * sync forever: this device shows the favorite, the server
     * and every other device show it deleted (Wave 0b fix5,
     * critic P2). The merged push resolves the re-favorite by
     * furthest-progress semantics instead of being blocked by
     * them: progress is the greater of the two sides (position
     * from the side supplying it; on a number tie, the greater
     * position — furthest within the same chapter/episode), and
     * the status is completed when either side completed. By
     * construction the merge regresses neither progress nor
     * completion against the tombstone, so the push loop may
     * bypass those guards for it. Everything else is the local
     * entry's (the re-favorite is this device's edit), except a
     * missing anilistId, which the tombstone fills in. The stamp
     * is [nextUpdatedAt] past the tombstone, so the server's
     * strict-newer guard accepts it.
     *
     * Scope guards: only a live local entry against a tombstone
     * merges — live-vs-live pushes keep the existing guards and
     * the [shouldRestampForFurthestProgress] path untouched, and
     * a local tombstone (unfavorite or browsed row) never merges
     * into a live push. The local stamp must be strictly newer
     * than the tombstone's: at an equal-or-older stamp the
     * tombstone is the LWW winner and heal applies it instead.
     * After the merged push applies, the snapshot holds the
     * merged entry; the next pull/heal lands its progress in the
     * local DB (both sides live, local stamp not newer than the
     * merged stamp), the payloads then agree, and the merge does
     * not fire again — no loop.
     */
    fun mergedForPush(localEntry: SyncLibraryEntry, knownEntry: SyncLibraryEntry): SyncLibraryEntry? {
        if (localEntry.deleted || !knownEntry.deleted) return null
        if (localEntry.updatedAt <= knownEntry.updatedAt) return null
        val progress = when {
            localEntry.progress.number > knownEntry.progress.number -> localEntry.progress

            knownEntry.progress.number > localEntry.progress.number -> knownEntry.progress

            else -> SyncProgress(
                number = localEntry.progress.number,
                position = maxOf(localEntry.progress.position, knownEntry.progress.position),
            )
        }
        val completed = localEntry.status == SyncLibraryEntry.STATUS_COMPLETED ||
            knownEntry.status == SyncLibraryEntry.STATUS_COMPLETED
        return localEntry.copy(
            status = if (completed) SyncLibraryEntry.STATUS_COMPLETED else localEntry.status,
            progress = progress,
            anilistId = localEntry.anilistId ?: knownEntry.anilistId,
            updatedAt = nextUpdatedAt(knownEntry.updatedAt, localEntry.updatedAt),
        )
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

    /**
     * The subset of a pushed batch the server actually applied. Only
     * these may be merged into the saved snapshot: a skipped entry (the
     * server kept a newer or tie-winning row) must stay dirty so the
     * next sync re-diffs it against the pulled winner instead of
     * recording the losing payload as synced forever.
     */
    fun appliedOnly(
        pushed: List<SyncLibraryEntry>,
        appliedKeys: Set<String>,
    ): List<SyncLibraryEntry> {
        return pushed.filter { it.key in appliedKeys }
    }

    /**
     * The stamp an applied entry must carry into the saved snapshot:
     * the server's effective (post-clamp) stored stamp when the push
     * response reports one. Against an older backend without
     * appliedStamps, fall back to capping the local stamp at
     * serverTime + [MAX_CLOCK_SKEW_MS] so a fast-clock push cannot
     * leave a far-future stamp in the snapshot (Wave 0b fix2,
     * critic P2). A missing serverTime (0) leaves the stamp as-is.
     */
    fun effectiveAppliedStamp(localUpdatedAt: Long, appliedStamp: Long?, serverTimeMs: Long): Long {
        if (appliedStamp != null) return appliedStamp
        if (serverTimeMs <= 0) return localUpdatedAt
        return minOf(localUpdatedAt, serverTimeMs + MAX_CLOCK_SKEW_MS)
    }

    /**
     * Applied entries rewritten to their effective stamps, ready to
     * merge into the saved snapshot. Skipped entries are excluded
     * (they stay dirty), exactly as in [appliedOnly].
     */
    fun appliedWithEffectiveStamps(
        pushed: List<SyncLibraryEntry>,
        appliedKeys: Set<String>,
        appliedStamps: Map<String, Long>,
        serverTimeMs: Long,
    ): List<SyncLibraryEntry> {
        return appliedOnly(pushed, appliedKeys).map { entry ->
            entry.copy(
                updatedAt = effectiveAppliedStamp(entry.updatedAt, appliedStamps[entry.key], serverTimeMs),
            )
        }
    }

    /**
     * Merges server-confirmed applied entries into the snapshot. An
     * applied entry is the server's stored truth for its key, so it
     * replaces the snapshot entry outright — LWW stamp comparison
     * must not drop it when its effective (clamped) stamp ties or
     * trails a snapshot stamp the server has already overwritten.
     */
    fun mergeApplied(
        stored: Map<String, SyncLibraryEntry>,
        applied: List<SyncLibraryEntry>,
    ): Map<String, SyncLibraryEntry> {
        val merged = stored.toMutableMap()
        for (entry in applied) {
            merged[entry.key] = entry
        }
        return merged
    }

    /** Outcome of one seq-pull page: the cursor to keep and whether to page on. */
    data class SeqPageDecision(val cursor: Long, val continuePaging: Boolean)

    /**
     * Seq-pull paging decision. Normal pages advance the cursor and
     * continue until an empty page. A returned cursor *below* the
     * requested one means the server reset an impossible cursor
     * (client cursor beyond the server counter after a server-state
     * regression): adopt the sane returned cursor — continuing to
     * page when entries came with it, stopping when the page was
     * empty. A page that fails to advance the cursor stops paging
     * defensively instead of looping forever (Wave 0b fix2, P2).
     */
    fun seqPageDecision(requestedCursor: Long, returnedCursor: Long, entryCount: Int): SeqPageDecision {
        if (entryCount == 0) {
            return SeqPageDecision(cursor = minOf(requestedCursor, returnedCursor), continuePaging = false)
        }
        if (returnedCursor == requestedCursor) {
            return SeqPageDecision(cursor = requestedCursor, continuePaging = false)
        }
        return SeqPageDecision(cursor = returnedCursor, continuePaging = true)
    }

    /**
     * Clock offset implied by a server timestamp: serverTime minus the
     * local clock at receipt. A missing serverTime (0, older backend)
     * yields no correction. Network latency inflates the offset by the
     * one-way trip time, which is immaterial against the backend's
     * 5-minute skew allowance.
     */
    fun serverTimeOffsetMs(serverTimeMs: Long, localNowMs: Long): Long {
        return if (serverTimeMs > 0) serverTimeMs - localNowMs else 0L
    }

    /** Local wall clock corrected by a previously learned server offset. */
    fun correctedNowMs(localNowMs: Long, offsetMs: Long): Long {
        return localNowMs + offsetMs
    }

    const val MAX_PUSH_BATCH = 500

    /** Backend clock-skew allowance for updatedAt (mirrors sync.ts MAX_CLOCK_SKEW_MS). */
    const val MAX_CLOCK_SKEW_MS = 5 * 60_000L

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
