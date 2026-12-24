package eu.kanade.tachiyomi.data.backend

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import tachiyomi.domain.backend.model.AddListItemRequest
import tachiyomi.domain.backend.model.AnilistStats
import tachiyomi.domain.backend.model.CreateListRequest
import tachiyomi.domain.backend.model.PublicProfileResponse
import tachiyomi.domain.backend.model.RatingRequest
import tachiyomi.domain.backend.model.SyncLibraryEntry
import tachiyomi.domain.backend.model.VerseListResponse
import tachiyomi.domain.backend.model.VerseUser
import tachiyomi.domain.backend.model.VerseWorkKey
import tachiyomi.domain.backend.model.WorkAggregate

/** Aggregate shown on details: Verse ratings first, AniList stats as fallback. */
data class VerseWorkRatingState(
    val aggregate: WorkAggregate? = null,
    val anilistStats: AnilistStats? = null,
    val myScore: Int? = null,
    val myReaction: String? = null,
    /** The ratings fetch itself failed (offline): show unavailable, not "be the first". */
    val loadFailed: Boolean = false,
    /**
     * The aggregate predates the just-saved rating: the PUT
     * landed but its refetch failed, so the previous
     * aggregate rides along with the saved score applied
     * instead of a load-failed card over a successful
     * rating. While it is set the aggregate must not
     * present as current: the ratings section suppresses
     * the Verse average and reaction counts (the saved
     * chip stays — it is the truth), and the surface that
     * received the stale state fires one guarded
     * background refetch to replace it.
     */
    val aggregateStale: Boolean = false,
) {
    /**
     * Verse average when Verse users rated the work, else
     * AniList (0–100 → 0–10). A stale aggregate never
     * contributes: its average predates the saved rating.
     */
    val displayAverage: Double?
        get() = aggregate?.takeIf { it.count > 0 && !aggregateStale }?.average
            ?: anilistStats?.averageScore?.let { it / 10.0 }

    val hasVerseRatings: Boolean
        get() = (aggregate?.count ?: 0) > 0
}

/**
 * Outcome of one sequenced rating write (see
 * [VerseSocialRepository.rate]).
 */
sealed interface VerseRateResult {
    /**
     * The write landed and was still the latest tap:
     * [state] is authoritative. [accountId] is the
     * account the PUT actually wrote for — captured
     * inside the write mutex, so it can differ from the
     * account signed in at tap time when a swap lands
     * between the claim and the write. Callers key
     * baseline advances and paint decisions to it, not
     * to the tap-time account.
     */
    data class Success(
        val state: VerseWorkRatingState,
        val accountId: String?,
    ) : VerseRateResult

    /**
     * A newer tap superseded this write. [landed] is true when
     * this write's PUT reached the server before the newer tap
     * claimed its sequence (the newer write, serialized after
     * this one, still overwrites it); false when the stale PUT
     * was skipped entirely. Either way the caller must not roll
     * back, toast, or paint this result: the newer tap owns the
     * UI and its feedback. A landed superseded write only
     * advances the caller's confirmed baseline, so a later
     * failure of the newer tap rolls back to what the server
     * actually holds.
     */
    data class Superseded(
        val landed: Boolean,
        val score: Int?,
        val reaction: String?,
        /** The account the PUT wrote for; null when no PUT was attempted. */
        val accountId: String?,
    ) : VerseRateResult

    /**
     * The latest tap's write failed: roll back and surface
     * feedback. [landed] is the newest rating this account
     * verifiably landed for the work before this tap's
     * failure settled, or null when none did. It exists
     * because a landed older tap's completion can still be
     * in its post-PUT refetch when this failure returns:
     * the caller's baseline has not absorbed that landing
     * yet, so rolling back to the baseline alone would
     * paint the pre-landing score while the server and
     * the local store already hold the landed one. The
     * caller applies [landed] to its baseline (identity-
     * and sequence-guarded) before painting the rollback.
     * [landed] is the confirmed rating for the account
     * the write actually attempted ([accountId], captured
     * inside the write mutex): the newest landed record
     * for that account, or the local rating the write
     * captured before its write-ahead when none landed
     * yet — the truth the restore reinstated. It is null
     * only when no write was attempted (signed-out
     * refusal). [accountId] can differ from the tap-time
     * account when a swap lands between claim and write;
     * the rollback paints [landed] as-is only while
     * [accountId] is still the signed-in account.
     */
    data class Failed(
        val landed: VerseLandedRating?,
        val accountId: String?,
    ) : VerseRateResult
}

/**
 * One rating write the server verifiably holds: the tap
 * [sequence] that landed it and the landed values. The
 * repository records it inside the write mutex the moment
 * a PUT lands — before any refetch — so a newer tap's
 * failure can roll back to server truth even while the
 * landed tap's own completion is still in flight.
 */
data class VerseLandedRating(
    val sequence: Long,
    val score: Int?,
    val reaction: String?,
)

/**
 * Fetch-window guard snapshot for one work: the tap
 * settlement generation and in-flight tap count when
 * the fetch started. See
 * [VerseSocialRepository.ratingFetchGuard].
 */
data class VerseRatingFetchGuard(
    val settlementGeneration: Long,
    val inFlightTaps: Int,
)

/**
 * Social operations against the Verse backend: public profiles, follows,
 * lists, and ratings. Every call is a no-op or empty result when the
 * backend is not configured, so callers never branch on configuration.
 * Cancellation is never swallowed as an empty result: every catch
 * rethrows [CancellationException] so a cancelled caller stops
 * instead of publishing fallback state over its replacement.
 */
class VerseSocialRepository(
    private val config: VerseBackendConfig,
    private val api: VerseBackendApi,
    private val authManager: VerseAuthManager,
    private val localStore: VerseLocalSocialStore,
) {

    /**
     * Rating-write serialization: one mutex for every rating
     * PUT, so writes land in the order they enter [rate]'s
     * critical section, plus the latest claimed tap sequence
     * per work key. A sequence is claimed synchronously at
     * tap time ([claimRatingSequence]), before any coroutine
     * dispatch can reorder the taps, and a write that finds
     * a newer sequence claimed for its work skips its stale
     * PUT instead of overwriting the user's final tap.
     */
    private val ratingWriteMutex = Mutex()
    private val ratingSequenceLock = Any()
    private val latestRatingSequences = mutableMapOf<String, Long>()

    /**
     * Per-work tap settlement tracking for fetch guards:
     * [ratingInFlightTaps] counts taps claimed for the
     * work whose [rate] call has not settled yet, and
     * [ratingSettlementGenerations] advances on every
     * settlement. A fetch's rating snapshot is only
     * trustworthy as a confirmed baseline when no tap
     * was claimed, settled, or in flight across its
     * window: [ratingState] reads the caller's score
     * from the local store, which holds an in-flight
     * tap's write-ahead, so seeding from such a read
     * would absorb an unconfirmed score as confirmed
     * truth (and stamp the watermark past the landed
     * snapshot that would have corrected the rollback).
     * Guarded by [ratingSequenceLock].
     */
    private val ratingInFlightTaps = mutableMapOf<String, Int>()
    private val ratingSettlementGenerations = mutableMapOf<String, Long>()

    /**
     * Claimed tap sequences that have not settled yet, per
     * work key. Settlement is per-sequence idempotent
     * ([settleRatingTap] removes the sequence and only the
     * first settle counts): [rate]'s finally settles every
     * entered call, and the launch site's completion hook
     * ([settleRatingTapIfUnsettled]) settles a tap whose
     * coroutine was cancelled before [rate] was entered —
     * a cancelled-before-start job runs neither the body
     * nor its finally, so without the hook its in-flight
     * count would leak for the process lifetime and no
     * same-identity fetch could ever paint or seed again.
     * Guarded by [ratingSequenceLock].
     */
    private val unsettledRatingTaps = mutableMapOf<String, MutableSet<Long>>()

    /**
     * The newest confirmed rating per work key, tagged
     * with the account it belongs to. Written inside
     * [ratingWriteMutex] on every landed PUT (including a
     * landing whose completion later returns
     * [VerseRateResult.Superseded]) and by [ratingState]
     * when a local read lands outside every tap's flight
     * (settled truth, never a write-ahead), read when a
     * failure settles so its rollback target is what the
     * server holds, not what the caller's baseline has
     * absorbed so far. The account tag keeps one
     * account's score from ever painting as another
     * account's rollback. Guarded by
     * [ratingSequenceLock].
     */
    private val lastLandedRatings = mutableMapOf<String, LandedRatingRecord>()

    private data class LandedRatingRecord(
        val accountId: String?,
        val landed: VerseLandedRating,
    )

    /**
     * Claims the next rating tap sequence for this work.
     * Call synchronously when the tap happens and pass the
     * value to [rate]: claim order is tap order, which is
     * what makes last-tapped win over last-completed.
     */
    fun claimRatingSequence(title: String, isAnime: Boolean, anilistId: Long?): Long {
        val type = if (isAnime) SyncLibraryEntry.TYPE_ANIME else SyncLibraryEntry.TYPE_MANGA
        val workKey = VerseWorkKey.forWork(anilistId, title, type)
        return synchronized(ratingSequenceLock) {
            val next = (latestRatingSequences[workKey] ?: 0L) + 1L
            latestRatingSequences[workKey] = next
            // The tap is in flight from this claim until
            // its rate() settles: fetch guards read this
            // count synchronously at persist time.
            ratingInFlightTaps[workKey] = (ratingInFlightTaps[workKey] ?: 0) + 1
            unsettledRatingTaps.getOrPut(workKey) { mutableSetOf() }.add(next)
            next
        }
    }

    /**
     * Marks one claimed tap settled; called by [rate] on
     * every exit. Idempotent per sequence: only the first
     * settle decrements the in-flight count and bumps the
     * settlement generation, so [rate]'s finally and the
     * launch site's completion hook can both fire safely.
     * The generation bump is part of settlement even when
     * the tap never entered [rate]: a fetch spanning the
     * claim must stay unclean and keep the surface's
     * repainted truth instead of painting its snapshot.
     */
    private fun settleRatingTap(workKey: String, sequence: Long) {
        synchronized(ratingSequenceLock) {
            val unsettled = unsettledRatingTaps[workKey] ?: return
            if (!unsettled.remove(sequence)) return
            if (unsettled.isEmpty()) unsettledRatingTaps.remove(workKey)
            val inFlight = (ratingInFlightTaps[workKey] ?: 0) - 1
            if (inFlight > 0) {
                ratingInFlightTaps[workKey] = inFlight
            } else {
                ratingInFlightTaps.remove(workKey)
            }
            ratingSettlementGenerations[workKey] =
                (ratingSettlementGenerations[workKey] ?: 0L) + 1L
        }
    }

    /**
     * Settles a claimed tap whose [rate] call may never
     * have run. Launch sites attach this to the launched
     * job's completion (`Job.invokeOnCompletion`), which
     * fires even for a job cancelled before its body
     * started — the one path where [rate]'s finally never
     * executes. A no-op when [rate] already settled.
     */
    fun settleRatingTapIfUnsettled(
        title: String,
        isAnime: Boolean,
        anilistId: Long?,
        sequence: Long,
    ) {
        val type = if (isAnime) SyncLibraryEntry.TYPE_ANIME else SyncLibraryEntry.TYPE_MANGA
        settleRatingTap(VerseWorkKey.forWork(anilistId, title, type), sequence)
    }

    /**
     * Snapshot of the fetch guard for this work: capture
     * it before a rating fetch and re-check with
     * [ratingFetchClean] at persist time. The fetch may
     * paint and seed a confirmed baseline only when the
     * guard is still clean — no tap claimed, settled,
     * or in flight across the fetch window — because
     * the fetched score comes from the local store,
     * which holds an in-flight tap's write-ahead.
     */
    fun ratingFetchGuard(title: String, isAnime: Boolean, anilistId: Long?): VerseRatingFetchGuard {
        val type = if (isAnime) SyncLibraryEntry.TYPE_ANIME else SyncLibraryEntry.TYPE_MANGA
        val workKey = VerseWorkKey.forWork(anilistId, title, type)
        return synchronized(ratingSequenceLock) {
            VerseRatingFetchGuard(
                settlementGeneration = ratingSettlementGenerations[workKey] ?: 0L,
                inFlightTaps = ratingInFlightTaps[workKey] ?: 0,
            )
        }
    }

    /** True when [guardAtFetch] still describes a window no tap crossed. */
    fun ratingFetchClean(
        guardAtFetch: VerseRatingFetchGuard,
        title: String,
        isAnime: Boolean,
        anilistId: Long?,
    ): Boolean {
        val current = ratingFetchGuard(title, isAnime, anilistId)
        return current.inFlightTaps == 0 &&
            current.settlementGeneration == guardAtFetch.settlementGeneration &&
            guardAtFetch.inFlightTaps == 0
    }

    private fun isLatestRatingSequence(workKey: String, sequence: Long): Boolean =
        synchronized(ratingSequenceLock) { latestRatingSequences[workKey] == sequence }

    /**
     * The newest tap sequence claimed for this work so
     * far (0 when none). Surfaces stamp it onto a
     * fetch-settled baseline as the watermark of landings
     * that baseline already reflects.
     */
    fun currentRatingSequence(title: String, isAnime: Boolean, anilistId: Long?): Long {
        val type = if (isAnime) SyncLibraryEntry.TYPE_ANIME else SyncLibraryEntry.TYPE_MANGA
        val workKey = VerseWorkKey.forWork(anilistId, title, type)
        return synchronized(ratingSequenceLock) { latestRatingSequences[workKey] ?: 0L }
    }

    /**
     * The newest confirmed rating recorded for this work
     * and account, or null when that account has none.
     * Surfaces use it at tap time to tell whether the
     * on-screen score already is this account's landed
     * truth (a handler painted it while the surface's
     * baseline slot held another identity, so its
     * baseline advance was blocked) before deciding
     * whether an account change must clear it.
     */
    fun landedRatingFor(
        title: String,
        isAnime: Boolean,
        anilistId: Long?,
        accountId: String?,
    ): VerseLandedRating? {
        if (accountId == null) return null
        val type = if (isAnime) SyncLibraryEntry.TYPE_ANIME else SyncLibraryEntry.TYPE_MANGA
        val workKey = VerseWorkKey.forWork(anilistId, title, type)
        return synchronized(ratingSequenceLock) {
            lastLandedRatings[workKey]
                ?.takeIf { it.accountId == accountId }
                ?.landed
        }
    }

    private fun recordLandedRating(
        workKey: String,
        accountId: String?,
        sequence: Long,
        score: Int?,
        reaction: String?,
    ) {
        synchronized(ratingSequenceLock) {
            val current = lastLandedRatings[workKey]
            if (current == null || sequence >= current.landed.sequence) {
                lastLandedRatings[workKey] = LandedRatingRecord(
                    accountId = accountId,
                    landed = VerseLandedRating(sequence, score, reaction),
                )
            }
        }
    }

    /**
     * The confirmed rating a failed write rolls back to:
     * the newest landed record for the account the write
     * attempted, or — when that account landed nothing
     * yet — the local rating captured before the
     * write-ahead, which is exactly what the restore
     * reinstated. Null only when no write was attempted.
     */
    private fun confirmedRatingForWrite(
        workKey: String,
        writeAccountId: String?,
        previousRating: VerseMyRating?,
    ): VerseLandedRating? {
        if (writeAccountId == null) return null
        return synchronized(ratingSequenceLock) {
            lastLandedRatings[workKey]
                ?.takeIf { it.accountId == writeAccountId }
                ?.landed
        } ?: VerseLandedRating(
            sequence = 0L,
            score = previousRating?.score,
            reaction = previousRating?.reaction,
        )
    }

    suspend fun publicProfile(username: String): PublicProfileResponse? {
        if (!config.isConfigured) return null
        return try {
            api.getPublicProfile(username)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    suspend fun isFollowing(userId: String): Boolean {
        val me = authManager.currentUser ?: return false
        if (!config.isConfigured) return false
        return try {
            api.getFollowers(userId).users.any { it.id == me.id }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    suspend fun setFollowing(userId: String, follow: Boolean): Boolean {
        if (!config.isConfigured || !authManager.isSignedIn) return false
        return try {
            if (follow) api.follow(userId) else api.unfollow(userId)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    suspend fun followers(userId: String): List<VerseUser> {
        return followersResult(userId).getOrDefault(emptyList())
    }

    suspend fun following(userId: String): List<VerseUser> {
        return followingResult(userId).getOrDefault(emptyList())
    }

    /**
     * Followers with the failure kept visible: callers that show an
     * empty state must use this so a network failure never masquerades
     * as "no followers yet".
     */
    suspend fun followersResult(userId: String): Result<List<VerseUser>> {
        if (!config.isConfigured) return Result.success(emptyList())
        return try {
            Result.success(api.getFollowers(userId).users)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** Following with the failure kept visible; see [followersResult]. */
    suspend fun followingResult(userId: String): Result<List<VerseUser>> {
        if (!config.isConfigured) return Result.success(emptyList())
        return try {
            Result.success(api.getFollowing(userId).users)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** Lists this device created (the API has no "my lists" endpoint). */
    suspend fun myLists(): List<VerseListResponse> {
        return myListsResult().getOrDefault(emptyList())
    }

    /**
     * My lists with the failure kept visible. A list that 404s (deleted
     * elsewhere) is skipped; any other failure fails the whole load so
     * the UI can offer Retry instead of pretending there are no lists.
     */
    suspend fun myListsResult(): Result<List<VerseListResponse>> {
        if (!config.isConfigured || !authManager.isSignedIn) {
            return Result.success(emptyList())
        }
        val lists = mutableListOf<VerseListResponse>()
        for (listId in localStore.knownListIds()) {
            try {
                lists += api.getList(listId)
            } catch (e: VerseBackendException) {
                // 404 (deleted) and 403 (not ours / made private
                // by another account on this device) skip just
                // that list; failing the whole load would wedge
                // My lists behind one stale id forever.
                if (e.statusCode != 404 && e.statusCode != 403) {
                    return Result.failure(e)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return Result.failure(e)
            }
        }
        return Result.success(lists)
    }

    suspend fun createList(title: String, visibility: String): String? {
        if (!config.isConfigured || !authManager.isSignedIn) return null
        return try {
            val id = api.createList(
                CreateListRequest(title = title, visibility = visibility),
            ).id
            localStore.rememberListId(id)
            id
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    suspend fun addToList(
        listId: String,
        title: String,
        isAnime: Boolean,
        anilistId: Long?,
    ): Boolean {
        if (!config.isConfigured || !authManager.isSignedIn) return false
        return try {
            api.addListItem(
                listId,
                AddListItemRequest(
                    title = title,
                    type = if (isAnime) SyncLibraryEntry.TYPE_ANIME else SyncLibraryEntry.TYPE_MANGA,
                    anilistId = anilistId,
                ),
            )
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Loads the rating state for a work: Verse aggregate first; when Verse
     * has no ratings yet (or the call fails), AniList stats from the
     * backend proxy fill the gap so details never look empty.
     */
    suspend fun ratingState(
        title: String,
        isAnime: Boolean,
        anilistId: Long?,
    ): VerseWorkRatingState {
        if (!config.isConfigured) return VerseWorkRatingState()
        val type = if (isAnime) SyncLibraryEntry.TYPE_ANIME else SyncLibraryEntry.TYPE_MANGA
        val workKey = VerseWorkKey.forWork(anilistId, title, type)
        var loadFailed = false
        val aggregate = try {
            api.getAggregate(workKey)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            loadFailed = true
            null
        }
        val stats = if (aggregate == null || aggregate.count == 0) {
            anilistId?.let {
                try {
                    api.getAnilistStats(it).stats
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }
        } else {
            null
        }
        // A local read taken while no tap is in flight is
        // settled truth (a write-ahead exists only while
        // its tap is in flight), so record it as the
        // work's confirmed snapshot: a later failure can
        // then roll back to it even when the caller's
        // baseline was re-keyed away (identity flip,
        // account swap) after the score was confirmed.
        // The record double-checks at record time: the
        // account must still be the one captured at read
        // time (a swap inside the window must not write
        // the cleared local entry over the previous
        // account's landed record), the local entry is
        // re-read, and the clean/sequence/account checks
        // run again after the re-read — an account cycle
        // A→B→A inside the window then records the
        // cleared local truth, and a tap claimed across
        // the re-read still blocks the record.
        val guardAtRead = ratingFetchGuard(title, isAnime, anilistId)
        val sequenceAtRead = currentRatingSequence(title, isAnime, anilistId)
        val accountAtRead = authManager.currentUser?.id
        val mine = localStore.myRating(workKey)
        if (accountAtRead != null &&
            ratingFetchClean(guardAtRead, title, isAnime, anilistId) &&
            currentRatingSequence(title, isAnime, anilistId) == sequenceAtRead &&
            authManager.currentUser?.id == accountAtRead
        ) {
            val confirmedMine = localStore.myRating(workKey)
            if (ratingFetchClean(guardAtRead, title, isAnime, anilistId) &&
                currentRatingSequence(title, isAnime, anilistId) == sequenceAtRead &&
                authManager.currentUser?.id == accountAtRead
            ) {
                recordLandedRating(
                    workKey,
                    accountAtRead,
                    sequenceAtRead,
                    confirmedMine?.score,
                    confirmedMine?.reaction,
                )
            }
        }
        return VerseWorkRatingState(
            aggregate = aggregate,
            anilistStats = stats,
            myScore = mine?.score,
            myReaction = mine?.reaction,
            loadFailed = loadFailed,
        )
    }

    /** Outcome of the serialized PUT phase of [rate]. */
    private enum class RatingWriteOutcome {
        LANDED,
        FAILED,
        SUPERSEDED_NOT_LANDED,
    }

    /**
     * Writes one rating tap. [sequence] must come from
     * [claimRatingSequence] at tap time; [previousState] is
     * the caller's last server-confirmed state for this
     * work, used only to present a landed rating when its
     * refetch fails (see below).
     *
     * The PUT phase serializes on [ratingWriteMutex] under
     * one latest-sequence discipline: a write superseded
     * before its PUT starts skips the PUT and returns
     * [VerseRateResult.Superseded] silently — never a
     * failure the caller would toast over the newer tap.
     * The unconfigured / signed-out refusal lives under the
     * same discipline (inside the mutex, after the latest
     * check), so a signed-out double-tap surfaces failure
     * feedback only for the latest tap. A failure surfaces
     * as [VerseRateResult.Failed] only when this tap is
     * still the latest when the result returns.
     *
     * The intended rating is written to the local store
     * before the PUT (write-ahead): process death or
     * cancellation after the PUT lands can then never leave
     * a stale local score behind, because the restart read
     * shows the intended score the server already holds.
     * The bounded residual is the mirror case — death
     * before the PUT lands shows an intended score the
     * server may not hold; it reconciles on the next tap's
     * PUT (there is no server my-rating endpoint for a
     * refetch to reconcile against). A PUT that fails
     * outright restores the previously confirmed local
     * rating before the mutex releases, so the next tap
     * captures a truthful predecessor and its own failure
     * rolls back to what the server holds. Cancellation
     * keeps the write-ahead, like death: the PUT may have
     * landed, and restoring could contradict the server.
     *
     * The refetch runs after the mutex releases, so one
     * work's slow refetch never blocks another work's PUT.
     * Latest-ness is re-validated after the refetch before
     * anything returns: a same-work tap claimed meanwhile
     * drops this refetch to [VerseRateResult.Superseded]
     * (landed), and the caller's tap guard plus monotonic
     * baseline keep the newer tap's state authoritative. A
     * landed PUT whose refetch fails returns
     * [VerseRateResult.Success] with [previousState]'s
     * aggregate and the just-saved score applied
     * ([VerseWorkRatingState.aggregateStale]) instead of a
     * load-failed card over a rating that saved.
     *
     * Every landed PUT is recorded as the work's
     * last-landed rating inside the mutex, and a failure
     * settling as [VerseRateResult.Failed] carries that
     * snapshot: an older tap can land and still be
     * refetching when a newer tap fails, and the newer
     * tap's rollback must paint the landed score the
     * server holds, not the baseline from before the
     * landing. The account is re-checked immediately
     * before the write-ahead, confirm, and restore saves,
     * so a sign-out mid-write removes the local entry
     * instead of resurrecting it for the next account;
     * the residual window is the gap between a re-check
     * and its save.
     *
     * The tap counts as in flight from its claim until
     * this call settles (see [ratingFetchGuard]): a
     * fetch overlapping the flight reads the write-ahead
     * from the local store, so surfaces must not seed a
     * confirmed baseline from it.
     */
    suspend fun rate(
        title: String,
        isAnime: Boolean,
        anilistId: Long?,
        score: Int?,
        reaction: String?,
        sequence: Long,
        previousState: VerseWorkRatingState? = null,
    ): VerseRateResult {
        val type = if (isAnime) SyncLibraryEntry.TYPE_ANIME else SyncLibraryEntry.TYPE_MANGA
        val workKey = VerseWorkKey.forWork(anilistId, title, type)
        // Every exit settles the tap for fetch guards —
        // including cancellation, whose write-ahead stays
        // by design but whose flight must not block
        // later fetches from ever seeding again.
        try {
            return rateSequenced(title, isAnime, anilistId, score, reaction, sequence, previousState)
        } finally {
            settleRatingTap(workKey, sequence)
        }
    }

    private suspend fun rateSequenced(
        title: String,
        isAnime: Boolean,
        anilistId: Long?,
        score: Int?,
        reaction: String?,
        sequence: Long,
        previousState: VerseWorkRatingState?,
    ): VerseRateResult {
        val type = if (isAnime) SyncLibraryEntry.TYPE_ANIME else SyncLibraryEntry.TYPE_MANGA
        val workKey = VerseWorkKey.forWork(anilistId, title, type)
        // The write phase runs on IO: the local store's
        // rating saves are strict commit() writes (see
        // VerseLocalSocialStore), and one caller (the work
        // page) launches rate() from the main thread.
        // The write account and its pre-write-ahead local
        // rating are captured inside the mutex and ride
        // the result: a swap between the tap's claim and
        // the write makes the PUT the new account's, and
        // the caller's rollback must key to that account.
        var writeAccountId: String? = null
        var writePreviousRating: VerseMyRating? = null
        val outcome = withContext(Dispatchers.IO) {
            ratingWriteMutex.withLock {
                if (!isLatestRatingSequence(workKey, sequence)) {
                    return@withLock RatingWriteOutcome.SUPERSEDED_NOT_LANDED
                }
                if (!config.isConfigured || !authManager.isSignedIn) {
                    return@withLock RatingWriteOutcome.FAILED
                }
                val accountId = authManager.currentUser?.id
                writeAccountId = accountId
                val previousRating = localStore.myRating(workKey)
                writePreviousRating = previousRating
                // Re-check the account immediately before the
                // write-ahead: a sign-out landing between the
                // check above and this save must not resurrect
                // a rating entry clearAccountData just removed.
                // The residual window is the gap between this
                // re-check and the save itself; the confirm
                // and restore re-checks below close the same
                // hole at every later save in this write.
                if (authManager.currentUser?.id != accountId) {
                    return@withLock RatingWriteOutcome.FAILED
                }
                // Write-ahead: the intended rating persists
                // locally before the PUT, under the read key
                // ratingState uses, so death after a landed PUT
                // restarts on the saved score, not a stale one.
                localStore.saveMyRating(
                    workKey,
                    VerseMyRating(score = score, reaction = reaction),
                )
                try {
                    val response = api.putRating(
                        RatingRequest(
                            title = title,
                            type = type,
                            anilistId = anilistId,
                            score = score,
                            reaction = reaction,
                        ),
                    )
                    // The PUT landed: record the landing now,
                    // inside the mutex, so a newer tap failing
                    // during this tap's refetch rolls back to
                    // this score instead of the caller's
                    // not-yet-advanced baseline.
                    recordLandedRating(workKey, accountId, sequence, score, reaction)
                    if (authManager.currentUser?.id == accountId) {
                        localStore.saveMyRating(
                            response.workKey,
                            VerseMyRating(score = score, reaction = reaction),
                        )
                    } else {
                        // Signed out (or swapped) mid-PUT: the
                        // server holds the rating for the old
                        // account, but no local entry may
                        // survive into the next account.
                        localStore.removeMyRating(workKey)
                        localStore.removeMyRating(response.workKey)
                    }
                    RatingWriteOutcome.LANDED
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // The PUT did not land: restore the confirmed
                    // local rating (an absent one restores as an
                    // empty rating, which reads back identically)
                    // so local and server agree again before the
                    // next tap captures its predecessor. After a
                    // mid-PUT sign-out the restore would resurrect
                    // the cleared entry, so it removes instead.
                    if (authManager.currentUser?.id == accountId) {
                        localStore.saveMyRating(workKey, previousRating ?: VerseMyRating())
                    } else {
                        localStore.removeMyRating(workKey)
                    }
                    RatingWriteOutcome.FAILED
                }
            }
        }
        when (outcome) {
            RatingWriteOutcome.SUPERSEDED_NOT_LANDED -> {
                return VerseRateResult.Superseded(
                    landed = false,
                    score = score,
                    reaction = reaction,
                    accountId = null,
                )
            }

            RatingWriteOutcome.FAILED -> {
                return if (isLatestRatingSequence(workKey, sequence)) {
                    VerseRateResult.Failed(
                        landed = confirmedRatingForWrite(
                            workKey,
                            writeAccountId,
                            writePreviousRating,
                        ),
                        accountId = writeAccountId,
                    )
                } else {
                    VerseRateResult.Superseded(
                        landed = false,
                        score = score,
                        reaction = reaction,
                        accountId = writeAccountId,
                    )
                }
            }

            RatingWriteOutcome.LANDED -> Unit
        }
        // Refetch outside the mutex: another work's rating
        // proceeds while this one reloads. Re-validate
        // latest-ness on both sides of the refetch so a
        // newer same-work tap's write is never overwritten
        // by this older refetch landing after it.
        if (!isLatestRatingSequence(workKey, sequence)) {
            return VerseRateResult.Superseded(
                landed = true,
                score = score,
                reaction = reaction,
                accountId = writeAccountId,
            )
        }
        val refreshed = ratingState(title, isAnime, anilistId)
        if (!isLatestRatingSequence(workKey, sequence)) {
            return VerseRateResult.Superseded(
                landed = true,
                score = score,
                reaction = reaction,
                accountId = writeAccountId,
            )
        }
        val state = if (refreshed.loadFailed) {
            // The rating saved; only the aggregate reload
            // failed. Present the previous aggregate with
            // the saved score applied, never load-failed.
            val base = previousState ?: refreshed
            base.copy(
                anilistStats = base.anilistStats ?: refreshed.anilistStats,
                myScore = score,
                myReaction = reaction,
                loadFailed = false,
                aggregateStale = true,
            )
        } else {
            refreshed
        }
        return VerseRateResult.Success(state, accountId = writeAccountId)
    }
}
