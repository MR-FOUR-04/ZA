package eu.kanade.tachiyomi.data.metadata

import android.content.Context
import android.system.Os
import android.system.OsConstants
import eu.kanade.tachiyomi.network.AniListPacingTag
import eu.kanade.tachiyomi.network.AniListRateBudget
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.POST
import eu.kanade.tachiyomi.network.awaitSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import logcat.LogPriority
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.work.AdultPolicy
import tachiyomi.domain.work.model.ManualMatchIdentity
import tachiyomi.domain.work.model.RelatedWork
import tachiyomi.domain.work.model.RelationKind
import tachiyomi.domain.work.model.TitleNormalizer
import tachiyomi.domain.work.model.TrendingWork
import tachiyomi.domain.work.model.WorkCharacter
import tachiyomi.domain.work.model.WorkMatchCandidate
import tachiyomi.domain.work.model.WorkMetadata
import tachiyomi.domain.work.model.WorkType
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Resolves franchise metadata (characters + related works) for details
 * screens from the public AniList GraphQL API, with a Jikan (MyAnimeList)
 * fallback when AniList has no confident match.
 *
 * Responses are cached in memory and on disk (7-day TTL) so details
 * screens never block on the network. AniList calls pace through
 * the shared app-wide [AniListRateBudget] (live degraded limit
 * 30 requests/minute, verified 2026-12-19; normal 90, adapted
 * from `X-RateLimit-Limit` headers). HTTP 429 starts a cooldown
 * from the server's `Retry-After` during which only cached data
 * is served, and Jikan failures start a Jikan cooldown with the
 * same discipline. Every failure degrades to null: the details
 * sections simply stay hidden.
 */
class WorkMetadataService(
    context: Context,
    private val network: NetworkHelper,
    private val json: Json,
) {

    // v5: v4 caches predate the yuri/yaoi expansion (2026-12-26)
    // and carry no AniList tag evidence, so a BL/GL work cached
    // as allowed would stay visible below ALL. v4 in turn held
    // pre-policy adult flags (absent AniList
    // isAdult stored adult, any Jikan explicit genre stored
    // adult) that hide mature/ecchi works the owner policy
    // allows; they must never be served again, so the legacy
    // read dir bumps too. Lives in filesDir, not
    // cacheDir: the system may purge cacheDir under storage
    // pressure, and a purged metadata cache is exactly how a
    // previously-rated work goes blank offline. The legacy
    // cacheDir location is still read (never written) so an
    // upgrade does not cold-start every details page.
    private val cacheDir = File(context.filesDir, "work_metadata_v5")
    private val legacyCacheDir = File(context.cacheDir, "work_metadata_v5")

    /**
     * User-confirmed manual matches. User data, not cache: it lives
     * in filesDir and never expires, so a title the user matched by
     * hand stays matched. Each entry records the confirming entry's
     * source id and URL alongside the title it was confirmed under,
     * so a match survives source title edits and can never leak to
     * a different work that shares the normalized title.
     */
    private val manualMatchFile = File(context.filesDir, "manual_work_matches.json")
    private val manualMatchLock = Any()
    private var manualMatchesCache: MutableList<ManualMatchEntry>? = null

    /**
     * Corrupt-store quarantine is attempted once per process: a
     * rename that keeps failing must not retry on every access.
     * After the first failed attempt the store stays unreadable
     * for the process, so [manualMatchProofKey] keeps answering
     * "manual:unreadable" instead of flip-flopping. Guarded by
     * [manualMatchLock].
     */
    private var manualMatchQuarantineAttempted = false

    /**
     * Cached unreadable marker, set when the one quarantine
     * attempt failed to move the corrupt store aside. While
     * it is set and the file's stat (modified time + length)
     * is unchanged, accesses answer unreadable immediately
     * instead of re-reading and re-parsing the same corrupt
     * file on every proof-key call; a changed stat retries
     * the load, so an externally repaired store can heal.
     * The marker itself is cleared only by a successful load
     * or a successful persist, so the proof key stays
     * "manual:unreadable" consistently instead of
     * flip-flopping or spamming parses. Guarded by
     * [manualMatchLock].
     */
    private var manualMatchUnreadable = false
    private var manualMatchUnreadableStat: Pair<Long, Long>? = null

    /**
     * Settled adult verdicts, persisted across process death. A
     * verdict a conf-3 load proved adult must survive a cold start
     * with an expired metadata cache and no network: without this
     * store, reopening the app offline would resurrect a
     * known-adult entry below the ALL tier until a fresh verdict
     * could settle. The store is an envelope
     * {complete, records}: every settlement persists a record in
     * both directions (adult and non-adult) with the identity
     * fingerprint it settled under, and [AdultVerdictStoreState]
     * carries whether the record set is known complete. Like the
     * manual-match store this is user data in filesDir, never
     * cache.
     */
    // v3: v2 settlements predate the yuri/yaoi expansion and
    // may settle a BL/GL work non-adult; discarding the old
    // store lets every entry re-settle under the current
    // forbidden-set derivation.
    private val adultVerdictFile = File(context.filesDir, "adult_verdicts_v3.json")
    private val adultVerdictLock = Any()
    private var adultVerdictStoreCache: AdultVerdictStoreState? = null

    /**
     * True when the in-memory verdict state is not yet durably
     * persisted: a load found the store incomplete and its
     * repaired envelope could not be written, or a settlement's
     * persist failed. While dirty, the next
     * [recordSettledAdultVerdict] call retries the persist even
     * when its own record is otherwise unchanged, so a verdict
     * is never stranded in memory by one failed write. Guarded
     * by [adultVerdictLock].
     */
    private var adultVerdictStoreDirty = false

    /**
     * True when the cached verdict state came from a read-IO
     * failure: the store file exists but could not be read, so
     * the in-memory state is an empty incomplete placeholder
     * over a file that may be intact. While it is set, no
     * persist may write that placeholder over the file:
     * [recordSettledAdultVerdict] re-reads the file first and
     * either adopts the on-disk records (merging the pending
     * settlement) or skips the persist entirely. Guarded by
     * [adultVerdictLock].
     */
    private var adultVerdictStoreFromReadFailure = false

    /**
     * Verdicts settled this session, keyed by the full record
     * identity (side + source id + URL + fingerprint) → the
     * settled adult flag, recorded by
     * [recordSettledAdultVerdict] on every settlement,
     * including settlements whose record could not persist.
     * Keying per fingerprint — not per entry — is what keeps
     * flip-flop retention in-session: settling identity B
     * never evicts identity A's settled verdict, so flipping
     * back to A answers A's settlement without a fresh load.
     * A settled non-adult entry reappears below ALL this
     * session even while the store is incomplete, a settled
     * adult entry stays hidden even when its record never
     * reached disk, and a drifted identity never inherits
     * another fingerprint's verdict. Capped like the record
     * store: the latest [MAX_VERDICT_RECORDS_PER_IDENTITY]
     * fingerprints per entry are kept, oldest pruned with
     * the same eviction preference as the record store.
     * Membership invariant: after every settlement the
     * map's keys are a subset of the record keys with
     * equal values — record evictions mirror into the map
     * (see [pruneAdultVerdictRecords]) — so the map-first
     * verdict can never disagree with the records a
     * restart would read. Guarded by [adultVerdictLock].
     */
    private val settledAdultVerdicts =
        mutableMapOf<AdultVerdictKey, Boolean>()

    /**
     * True once an adult verdict has been evicted from the
     * settled map or the record store by the per-entry cap:
     * an evicted adult fingerprint can no longer answer for
     * itself, so unsettled fingerprints fail closed for the
     * rest of the session (and, via the persisted envelope,
     * across restarts) instead of answering non-adult
     * offline. Never returns to false. Guarded by
     * [adultVerdictLock].
     */
    private var settledVerdictIncomplete = false

    /**
     * Corrupt-store quarantine is attempted once per process: a
     * rename that keeps failing must not retry on every access.
     * Guarded by [adultVerdictLock].
     */
    private var adultVerdictQuarantineAttempted = false

    /** Memory entries carry their write time so they expire like disk. */
    private val memoryCache = mutableMapOf<String, Pair<Long, WorkMetadata>>()

    // Read and written from parallel metadata lookups outside
    // [mutex], so it must be safe for concurrent access.
    private val negativeCache = ConcurrentHashMap<String, Long>()
    private val mutex = Mutex()

    /**
     * In-flight metadata loads by full request identity. Detail,
     * library, history, and home surfaces routinely ask for the
     * same work in the same frame; without coalescing each one
     * burns AniList budget (30/min degraded) and the burst
     * itself triggers the 429 that blanks ratings.
     */
    private val inFlight =
        ConcurrentHashMap<String, CompletableDeferred<MetadataResult>>()

    /**
     * AniList calls go through the shared client, whose
     * interceptor paces them through the shared app-wide
     * budget. Requests are tagged in [executeAniList] with a
     * short pacing bound: a details load that would queue
     * behind a long cooldown fails fast to cache/Jikan instead
     * of hanging the screen.
     */
    // Bounded per-call timeout: the shared client's 2-minute
    // callTimeout is for downloads; a metadata call hanging that
    // long reads as "ratings never load". Derived client keeps
    // the shared AniList pacing interceptor exactly once.
    private val aniListClient = network.client.newBuilder()
        .callTimeout(METADATA_CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .build()
    private val jikanClient = network.client.newBuilder()
        .callTimeout(METADATA_CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .build()

    /**
     * AniList cooldown deadline (wall clock), owned by the
     * shared [AniListRateBudget]: set from `Retry-After` /
     * `X-RateLimit-Reset` headers by the pacing interceptor,
     * never by a fixed local guess. While it runs, AniList
     * calls short-circuit and only cached data is served.
     */
    private val cooldownUntilMs: Long
        get() = AniListRateBudget.cooldownUntilWallMs()

    /**
     * Jikan's own cooldown, same discipline as AniList's: a Jikan
     * failure (429, transport, parse) starts it, and while it runs
     * Jikan calls short-circuit to Failure without touching the
     * network. Without it, a persistent AniList 429 fell through
     * to Jikan on every emission and hammered the fallback too.
     */
    @Volatile
    private var jikanCooldownUntilMs: Long = 0L

    /** Outcome of a metadata lookup: found, honestly absent, or failed. */
    sealed interface MetadataResult {
        /**
         * [storedIdRejected] is true when the caller-supplied stored
         * AniList id was definitively rejected by a fresh by-id answer
         * (title mismatch or 404): the caller must clear that id from
         * the entry, or every future open repeats the rejection.
         * Transport failures never set it.
         */
        data class Success(
            val metadata: WorkMetadata,
            val storedIdRejected: Boolean = false,
        ) : MetadataResult

        /** Providers answered, but no confident match exists for the title. */
        data class NoMatch(val storedIdRejected: Boolean = false) : MetadataResult

        /** The lookup itself failed (network, rate limit): worth a retry. */
        data class Failure(val storedIdRejected: Boolean = false) : MetadataResult
    }

    /**
     * Metadata for [title]. When [anilistId] is known (stored on the
     * library entry) it is used directly; otherwise AniList search is
     * validated with [TitleNormalizer] before being trusted.
     * [entrySourceId] and [entryUrl] identify the library entry being
     * loaded, when the caller has one: they are what lets a
     * title-keyed manual match be trusted for this entry and no
     * other. Callers without an entry (badges, recommendations)
     * omit them; a manual record then proves identity only under
     * its recorded title, never by id equality alone.
     */
    suspend fun getMetadata(
        title: String,
        isAnime: Boolean,
        anilistId: Long?,
        entrySourceId: Long? = null,
        entryUrl: String? = null,
    ): WorkMetadata? {
        val result = getMetadataResult(title, isAnime, anilistId, entrySourceId, entryUrl)
        return (result as? MetadataResult.Success)?.metadata
    }

    /**
     * Like [getMetadata], but distinguishes "no confident match" from a
     * network failure so pages can show an honest no-info state instead
     * of a Retry that can never succeed. A search match is accepted
     * only at [TitleNormalizer.confidentScore] 3, or guarded 2; anything
     * weaker is [MetadataResult.NoMatch] and is never cached as identity.
     */
    suspend fun getMetadataResult(
        title: String,
        isAnime: Boolean,
        anilistId: Long?,
        entrySourceId: Long? = null,
        entryUrl: String? = null,
    ): MetadataResult {
        // Coalesce concurrent identical loads onto one network
        // round-trip. The leader runs shielded from its own
        // caller's cancellation (bounded by the call timeouts),
        // so one screen closing cannot fail every waiter; a
        // waiter's cancellation only cancels its own await.
        val flightKey = listOf(
            if (isAnime) "anime" else "manga",
            TitleNormalizer.normalize(title),
            anilistId?.toString().orEmpty(),
            entrySourceId?.toString().orEmpty(),
            entryUrl.orEmpty(),
        ).joinToString("|")
        val flight = CompletableDeferred<MetadataResult>()
        inFlight.putIfAbsent(flightKey, flight)?.let { return it.await() }
        try {
            val result = withContext(NonCancellable) {
                getMetadataResultCoalesced(title, isAnime, anilistId, entrySourceId, entryUrl)
            }
            flight.complete(result)
            return result
        } catch (e: Throwable) {
            flight.completeExceptionally(e)
            throw e
        } finally {
            inFlight.remove(flightKey, flight)
        }
    }

    private suspend fun getMetadataResultCoalesced(
        title: String,
        isAnime: Boolean,
        anilistId: Long?,
        entrySourceId: Long? = null,
        entryUrl: String? = null,
    ): MetadataResult {
        // A user-confirmed manual match is identity by the user's own
        // tap: the by-id fetch needs no title revalidation, which is
        // the only way titles AniList cannot spell (Arabic-script
        // source titles) can ever resolve. Two proofs can establish
        // it, and only these two:
        // 1. By id, with the record bound to this entry: the stored
        //    id has a manual record whose recorded identity (source
        //    id + URL) is this entry — so a source-side title edit
        //    can never orphan the match — or whose recorded title
        //    key still equals the current title where identity
        //    cannot decide (a legacy identity-less record on first
        //    load). Id equality alone is never the proof: a legacy
        //    poisoned stored id whose work was manually matched
        //    from a different entry fails closed here and continues
        //    as an ordinary stored-id validation below, which
        //    rejects the id and offers the manual prompt.
        // 2. By title + entry identity: a manual entry recorded for
        //    this exact entry (same source id and URL). A title-only
        //    hit without matching identity may belong to a different
        //    work sharing the normalized title, so it is ignored and
        //    the load falls through to normal search.
        // One candidate computation feeds both this load and
        // [manualMatchProofKey], so the proof a caller fingerprints
        // is exactly the proof this load reads. An unreadable store
        // reads as no proof for the load (the proof key still
        // distinguishes it from an empty store).
        val manualCandidates = manualProofCandidates(
            title = title,
            isAnime = isAnime,
            anilistId = anilistId,
            entrySourceId = entrySourceId,
            entryUrl = entryUrl,
            matches = manualMatchesSnapshot() ?: emptyList(),
        )
        val byIdEntry = manualCandidates.byIdEntry
        val byTitleEntry = manualCandidates.byTitleEntry
        val manualEntry = byIdEntry ?: byTitleEntry
        val manualId = manualEntry?.anilistId
        val userConfirmed = manualId != null && (anilistId == null || anilistId == manualId)
        // A stored id is revalidated on every load, cache hits included:
        // metadata cached under it must still exact-match this title, or
        // the entry is purged and the load continues to the network,
        // where a fresh by-id answer definitively confirms or rejects
        // the stored id. A legacy id persisted by an older fuzzy rule
        // can therefore never dress the wrong work in this page again.
        val activeAnilistId = if (userConfirmed) manualId else anilistId
        var cacheKey = cacheKeyFor(title, isAnime, activeAnilistId)
        var staleFallback: WorkMetadata? = null
        var staleIsFallback = false
        // Expired cache is still proof this work once resolved:
        // keep it as the safety net so a refresh that fails
        // (429, offline, provider 5xx) serves stale ratings
        // instead of a blank page. Freshness only decides
        // whether a refresh is attempted, never whether known
        // data may be shown.
        readStaleCache(cacheKey)?.let { stale ->
            revalidateCached(stale, title, activeAnilistId, userConfirmed)?.let {
                staleFallback = it
                staleIsFallback = it.anilistId == null && it.malId != null
            }
        }
        readCache(cacheKey)?.let { cached ->
            val revalidated = revalidateCached(cached, title, activeAnilistId, userConfirmed)
            if (revalidated != null) {
                // A Jikan-only identity is provisional: it was cached
                // while AniList could not answer (cooldown or
                // transport failure) or had no match. Once AniList's
                // cooldown has passed, re-run the lookup instead of
                // serving the fallback for its whole TTL — ratings
                // need the AniList id only a fresh AniList answer
                // can win. The cached fallback stays as the safety
                // net below if AniList still cannot answer.
                val jikanOnly = revalidated.anilistId == null && revalidated.malId != null
                if (jikanOnly && System.currentTimeMillis() >= cooldownUntilMs) {
                    staleFallback = revalidated
                    staleIsFallback = true
                } else {
                    if (byIdEntry != null) {
                        rekeyManualMatch(byIdEntry, title, entrySourceId, entryUrl)
                    }
                    return MetadataResult.Success(revalidated)
                }
            } else {
                purgeCache(cacheKey, cached)
                staleFallback = null
                staleIsFallback = false
            }
        }
        // A blank title is unprovable by title: without a proven
        // manual record (identity-bound, checked above) there is
        // nothing to validate a stored id or a search hit against,
        // so the load is an honest NoMatch and the manual prompt is
        // the way forward. A stored id here is rejected so the
        // caller clears it instead of re-trusting it every open.
        if (title.isBlank() && !userConfirmed) {
            return MetadataResult.NoMatch(storedIdRejected = activeAnilistId != null)
        }
        // Short-lived negative cache: repeated opens of an unmatchable title
        // must not hammer both providers on every visit.
        negativeCache[cacheKey]?.let { missedAt ->
            // A cached Jikan identity outranks a stale negative
            // entry: the re-lookup below decides, not the miss log.
            if (staleFallback == null &&
                System.currentTimeMillis() - missedAt < NEGATIVE_TTL_MS
            ) {
                return MetadataResult.NoMatch()
            }
        }

        var storedIdRejected = false
        var rejectedAnilistId: Long? = null
        var fromFallback = false
        var lookupFailed = System.currentTimeMillis() < cooldownUntilMs
        val fetchedMetadata = withIOContext {
            runCatching {
                val storedId = activeAnilistId
                if (storedId != null) {
                    when (val byId = fetchAniListById(storedId)) {
                        is AniListById.Found -> {
                            // Only a proven manual record skips title
                            // validation. A blank title never does: it
                            // reaches this fetch only when userConfirmed
                            // already proved it (unproven blank titles
                            // returned NoMatch above).
                            val confidence = if (userConfirmed) {
                                3
                            } else {
                                TitleNormalizer.confidentScore(title, byId.metadata.titleVariants)
                            }
                            // By-id identity must be exact: a guarded
                            // prefix here means the stored id names a
                            // neighboring installment, so the load
                            // continues as an unstored title search.
                            if (confidence == 3) {
                                byId.metadata.copy(matchConfidence = 3)
                            } else {
                                storedIdRejected = true
                                rejectedAnilistId = storedId
                                fetchAniListSearch(title, isAnime)
                            }
                        }

                        AniListById.NotFound -> {
                            storedIdRejected = true
                            rejectedAnilistId = storedId
                            fetchAniListSearch(title, isAnime)
                        }

                        // No usable answer (cooldown): not a rejection.
                        AniListById.NoAnswer -> fetchAniListSearch(title, isAnime)
                    }
                } else {
                    fetchAniListSearch(title, isAnime)
                }
            }.onFailure {
                // Cancellation is not a lookup failure: rethrow so a
                // cancelled load never lands as Failure or a Jikan
                // fetch nobody is waiting for.
                if (it is CancellationException) throw it
                // A provider 404 is an honest "no such work", never a
                // failure: obscure works must not loop on Retry.
                if (it !is AniListNotFoundException) {
                    lookupFailed = true
                    logcat(LogPriority.WARN, it) { "AniList metadata lookup failed" }
                }
            }
                .getOrNull()
                // AniList answered with no match and a Jikan identity
                // is already cached: keep it instead of refetching
                // Jikan on every open. AniList was still retried
                // above, which is the point of the re-lookup.
                ?: staleFallback?.takeIf { !lookupFailed }?.also { fromFallback = staleIsFallback }
                ?: runCatching { fetchJikan(title, isAnime) }
                    .onFailure {
                        if (it is CancellationException) throw it
                        lookupFailed = true
                        logcat(LogPriority.WARN, it) { "Jikan metadata lookup failed" }
                    }
                    .getOrNull()
                    ?.also { fromFallback = true }
        }
        if (storedIdRejected) {
            // The replacement is cached under the search key only:
            // writing it under the rejected id's key would make every
            // future open revalidate, fail, and purge forever. The
            // result also tells the caller to clear the stored id.
            cacheKey = cacheKeyFor(title, isAnime, null)
            // A user-confirmed id AniList now 404s is a dead
            // confirmation: drop exactly that entry (by id, whatever
            // title it sits under), never a same-title neighbor's.
            if (userConfirmed) manualId?.let { removeManualMatchesById(it, isAnime) }
        }
        // The cached Jikan identity is the safety net for the
        // re-lookup: it wins when both providers failed this time,
        // and a guarded AniList neighbor never replaces it — the
        // re-lookup exists to win an AniList id at confidence 3,
        // not to trade proven enrichment for a guess.
        val metadata = when {
            fetchedMetadata == null -> staleFallback?.also { fromFallback = staleIsFallback }

            staleFallback != null &&
                fetchedMetadata.matchConfidence < 3 &&
                staleFallback.matchConfidence == 3 ->
                staleFallback.also { fromFallback = staleIsFallback }

            else -> fetchedMetadata
        }
        if (metadata == null) {
            // Failures are not negative-cached: Retry must be able to win.
            if (lookupFailed) return MetadataResult.Failure(storedIdRejected)
            negativeCache[cacheKey] = System.currentTimeMillis()
            return MetadataResult.NoMatch(storedIdRejected)
        }

        // Serving the stale safety net must not refresh its TTL:
        // the entry stays expired so the next open retries the
        // providers instead of pinning old ratings for a week.
        if (metadata === staleFallback) {
            // No cache write; fall through to the success return.
        } else if (fromFallback) {
            // Jikan data must never poison an AniList key for the full TTL:
            // store it under its own short-lived key so AniList gets retried.
            writeCache("jikan-$cacheKey", metadata)
        } else {
            writeCache(cacheKey, metadata)
            // Never alias a result under a rejected id's key: a renamed
            // work's guarded search hit carries the same id, and caching
            // it there would resurrect the purge/refetch cycle.
            metadata.anilistId?.takeIf { it != rejectedAnilistId }
                ?.let { writeCache("anilist-$it", metadata) }
        }
        // The by-id load proved the manual match still names this
        // entry: re-key its store entry to the title the source
        // shows today (and backfill the entry identity on legacy
        // entries), so the next open hits directly even if the
        // stored id is ever lost.
        if (byIdEntry != null && metadata.anilistId == byIdEntry.anilistId) {
            rekeyManualMatch(byIdEntry, title, entrySourceId, entryUrl)
        }
        return MetadataResult.Success(metadata, storedIdRejected)
    }

    /**
     * AniList candidates for the manual-match picker: a plain search
     * whose results are suggestions only. Nothing is cached as fact
     * here; identity begins at the user's tap in [confirmManualMatch].
     * Alternate titles are tried in order until one returns results.
     * Throws on transport failure or cooldown so the picker can offer
     * Retry instead of a false "nothing found".
     */
    suspend fun searchMatchCandidates(
        title: String,
        alternateTitles: List<String>,
        isAnime: Boolean,
    ): List<WorkMatchCandidate> {
        val queries = (listOf(title) + alternateTitles)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        return withIOContext {
            for (query in queries) {
                val candidates = fetchMatchCandidates(query, isAnime)
                if (candidates.isNotEmpty()) return@withIOContext candidates
            }
            emptyList()
        }
    }

    /**
     * Records the user's manual-match tap: [anilistId] becomes this
     * entry's identity at confidence 3, persisted in the manual-match
     * store so future loads resolve by id without title validation.
     * [entrySourceId] and [entryUrl] record which entry confirmed
     * it, so the match is bound to that entry and survives source
     * title edits. The caller persists the id on the entry itself.
     */
    suspend fun confirmManualMatch(
        title: String,
        isAnime: Boolean,
        anilistId: Long,
        entrySourceId: Long? = null,
        entryUrl: String? = null,
    ): MetadataResult {
        if (anilistId <= 0) return MetadataResult.Failure()
        val byId = withIOContext {
            runCatching { fetchAniListById(anilistId) }
                .onFailure {
                    if (it is CancellationException) throw it
                    logcat(LogPriority.WARN, it) { "Manual match confirmation failed" }
                }
                .getOrNull()
        }
        return when (byId) {
            is AniListById.Found -> {
                val confirmed = byId.metadata.copy(matchConfidence = 3)
                storeManualMatch(title, isAnime, anilistId, entrySourceId, entryUrl)
                writeCache("anilist-$anilistId", confirmed)
                writeCache(cacheKeyFor(title, isAnime, null), confirmed)
                MetadataResult.Success(confirmed)
            }

            AniListById.NotFound -> MetadataResult.NoMatch()

            else -> MetadataResult.Failure()
        }
    }

    private fun manualMatchKey(title: String, isAnime: Boolean): String {
        return "${if (isAnime) "anime" else "manga"}-${TitleNormalizer.normalize(title)}"
    }

    /**
     * The loaded manual-match store, or null when the store file
     * exists but could not be read or parsed. A failed load is
     * never cached as an empty store: the next access retries the
     * read, and writers skip persisting rather than overwrite a
     * store they could not read with only the newest entry. A
     * truly absent file is an empty store, cached as such.
     */
    private fun manualMatchesOrNull(): MutableList<ManualMatchEntry>? = synchronized(manualMatchLock) {
        manualMatchesCache?.let { return it }
        // The cached unreadable marker answers immediately
        // while the corrupt file is unchanged: after a failed
        // quarantine it is not re-read and re-parsed on every
        // access. A changed stat retries the load below, and
        // only a successful load or persist clears the marker
        // (see loadManualMatches and persistManualMatches).
        if (manualMatchUnreadable && manualMatchFileStat() == manualMatchUnreadableStat) {
            return null
        }
        val loaded = loadManualMatches() ?: return null
        manualMatchUnreadable = false
        manualMatchUnreadableStat = null
        manualMatchesCache = loaded
        loaded
    }

    /**
     * Loads the manual-match store, migrating the legacy shape
     * (normalized title → id, no entry identity) in place. Legacy
     * entries keep working through the by-id path under their
     * recorded title — the confirm that wrote them also persisted
     * the id on the entry — and backfill identity on first load.
     * A file that parses as neither shape is corrupt: it is moved
     * aside once per process (see [quarantineManualMatchStore])
     * and the store starts fresh, so future confirms can persist
     * again. Null means the read itself failed, or the corrupt
     * file could not be moved aside: the caller must not treat
     * that as an empty store. After a failed quarantine the
     * rename is never retried this process — the load keeps
     * returning null, so proof keys stay "manual:unreadable"
     * consistently instead of spamming renames on every access.
     */
    private fun loadManualMatches(): MutableList<ManualMatchEntry>? {
        if (!manualMatchFile.exists()) return mutableListOf()
        val text = runCatching { manualMatchFile.readText() }.getOrNull() ?: return null
        if (text.isBlank()) return mutableListOf()
        runCatching { json.decodeFromString<ManualMatchStore>(text).matches }
            .getOrNull()
            ?.let { return it.filter { entry -> entry.anilistId > 0 }.toMutableList() }
        runCatching {
            json.decodeFromString<LegacyManualMatchStore>(text).matches
                .filterValues { it > 0 }
                .map { (key, id) -> ManualMatchEntry(titleKey = key, anilistId = id) }
                .toMutableList()
        }.getOrNull()?.let { return it }
        // The file exists and is not blank, yet neither shape
        // parses: it is corrupt, and retrying the same read on
        // every access would wedge the store forever (confirms
        // could never persist again). Move it aside once per
        // process and start fresh; the quarantined copy stays for
        // forensics. A failed move is not retried: the store
        // stays unreadable (null) for the process, so callers see
        // one consistent unreadable state, and the unreadable
        // marker is cached so later accesses answer without
        // re-parsing the corrupt file. A read failure above
        // stays null instead — that may be transient and must not
        // destroy a healthy store, so it never sets the marker.
        if (manualMatchQuarantineAttempted) {
            markManualMatchUnreadable()
            return null
        }
        manualMatchQuarantineAttempted = true
        if (quarantineManualMatchStore()) return mutableListOf()
        markManualMatchUnreadable()
        return null
    }

    /**
     * Renames the corrupt manual-match store to a `.bak` sibling
     * (replacing any older quarantine) so a fresh store can take
     * its place. True when the file was moved aside.
     */
    private fun quarantineManualMatchStore(): Boolean {
        val backup = File(manualMatchFile.parentFile, "${manualMatchFile.name}.bak")
        val moved = runCatching {
            if (backup.exists()) backup.delete()
            manualMatchFile.renameTo(backup)
        }.getOrDefault(false)
        if (moved) {
            logcat(LogPriority.WARN) {
                "Manual match store was corrupt; moved aside to ${backup.name}, starting fresh"
            }
        } else {
            logcat(LogPriority.WARN) { "Manual match store was corrupt and could not be moved aside" }
        }
        return moved
    }

    /**
     * A full-string, deterministic fingerprint of every manual-match
     * proof input [getMetadataResult] reads for this entry: every
     * proof-bearing record (by-id candidates with positive
     * [ManualMatchIdentity.proofRank], plus the by-title
     * exact-identity record), each rendered length-prefixed as
     * rank|anilistId|titleKey|sourceId|entryUrl and sorted. The
     * sorted rendering is order-insensitive, but selection is
     * not — the by-title entry is the first exact-identity
     * record in store order and the by-id entry the
     * strongest-ranked — so the selected (anilistId, rank) pair
     * of each path is folded into the key explicitly: two loads
     * agree on the key exactly when they would read the same
     * proof. The key changes when a match is confirmed, removed,
     * rekeyed, or backfilled with entry identity — including
     * confirming the AniList id already stored on the entry, where
     * nothing else about the entry changes. Callers append it to
     * their adult-resolution fingerprints so a new proof re-runs
     * resolution instead of reusing a verdict reached without it.
     * "manual:none" means no proof-bearing record exists;
     * "manual:unreadable" means the store could not be loaded,
     * which must never fingerprint as "none".
     *
     * A load may itself rekey a record (source title edit, legacy
     * identity backfill), changing the key after lookup: callers
     * re-resolve once under the new key and converge, because the
     * rekeyed record then reads back unchanged. Rekeying is never
     * suppressed to stabilize the key.
     */
    fun manualMatchProofKey(
        title: String,
        isAnime: Boolean,
        anilistId: Long?,
        entrySourceId: Long?,
        entryUrl: String?,
    ): String {
        val matches = manualMatchesSnapshot() ?: return "manual:unreadable"
        val candidates = manualProofCandidates(
            title = title,
            isAnime = isAnime,
            anilistId = anilistId,
            entrySourceId = entrySourceId,
            entryUrl = entryUrl,
            matches = matches,
        )
        if (candidates.proofBearing.isEmpty()) return "manual:none"
        val rendered = candidates.proofBearing.map { candidate ->
            val entry = candidate.entry
            listOf(
                candidate.rank.toString(),
                entry.anilistId.toString(),
                entry.titleKey,
                entry.sourceId?.toString(),
                entry.entryUrl,
            ).joinToString("|") { field -> lengthPrefixed(field) }
        }.sorted()

        // Selection is order-sensitive where the sorted rendering
        // is not: the same records in a different store order can
        // select a different by-title entry (first exact-identity
        // record wins) and prove a different id. Fold each path's
        // selected (anilistId, rank) — the exact selection
        // [ManualProofCandidates.byIdEntry] and
        // [ManualProofCandidates.byTitleEntry] make — into the
        // key, length-prefixed like every other field, so the key
        // changes exactly when the proof a load reads changes.
        fun selectedField(candidate: ManualProofCandidate?): String =
            candidate?.let { "${it.entry.anilistId}:${it.rank}" } ?: "none"
        val selected = listOf(
            selectedField(candidates.byIdCandidates.maxByOrNull { it.rank }),
            selectedField(candidates.byTitleCandidates.firstOrNull()),
        ).joinToString("|") { field -> lengthPrefixed(field) }
        return rendered.joinToString(";", prefix = "manual:") { record ->
            lengthPrefixed(record)
        } +
            ";sel:" +
            lengthPrefixed(selected)
    }

    /** Length-prefixes one proof-key field; null is "-1:", never an empty field. */
    private fun lengthPrefixed(value: String?): String {
        return if (value == null) "-1:" else "${value.length}:$value"
    }

    /**
     * A copy of the loaded manual-match store, or null when the
     * store could not be loaded. Proof computation reads a
     * snapshot so a concurrent confirm or rekey can never mutate
     * the list mid-computation.
     */
    private fun manualMatchesSnapshot(): List<ManualMatchEntry>? =
        synchronized(manualMatchLock) { manualMatchesOrNull()?.toList() }

    /** One manual record that can prove identity for a load, with its proof rank. */
    private data class ManualProofCandidate(
        val entry: ManualMatchEntry,
        val rank: Int,
    )

    /**
     * Every manual record that can affect one load's proof,
     * computed once so [getMetadataResult] and
     * [manualMatchProofKey] can never diverge: the by-id
     * candidates (records for the stored id whose proof rank is
     * positive) and the by-title exact-identity records.
     * [byIdEntry] is the strongest by-id candidate — an
     * entry-identity match wins, a title-key match counts only
     * where identity cannot decide, and a record belonging to a
     * different entry proves nothing, so id equality alone never
     * confirms and a legacy poisoned stored id fails closed.
     * [byTitleEntry] is the first exact-identity record in store
     * order: a title-only hit without matching identity may
     * belong to a different work sharing the normalized title, so
     * it is never a candidate, and legacy entries without a
     * recorded identity resolve through the by-id proof under
     * their recorded title instead.
     */
    private data class ManualProofCandidates(
        val byIdCandidates: List<ManualProofCandidate>,
        val byTitleCandidates: List<ManualProofCandidate>,
    ) {
        val byIdEntry: ManualMatchEntry? =
            byIdCandidates.maxByOrNull { it.rank }?.entry
        val byTitleEntry: ManualMatchEntry? =
            byTitleCandidates.firstOrNull()?.entry

        /** All proof-bearing records, deduplicated across both paths. */
        val proofBearing: List<ManualProofCandidate> =
            (byIdCandidates + byTitleCandidates).distinctBy { it.entry }
    }

    private fun manualProofCandidates(
        title: String,
        isAnime: Boolean,
        anilistId: Long?,
        entrySourceId: Long?,
        entryUrl: String?,
        matches: List<ManualMatchEntry>,
    ): ManualProofCandidates {
        val kindPrefix = if (isAnime) "anime-" else "manga-"
        val currentTitleKey = manualMatchKey(title, isAnime)
        fun rankOf(entry: ManualMatchEntry): Int = ManualMatchIdentity.proofRank(
            recordedTitleKey = entry.titleKey,
            recordedSourceId = entry.sourceId,
            recordedEntryUrl = entry.entryUrl,
            currentTitleKey = currentTitleKey,
            entrySourceId = entrySourceId,
            entryUrl = entryUrl,
        )
        val byIdCandidates = if (anilistId == null || anilistId <= 0) {
            emptyList()
        } else {
            matches
                .filter { it.anilistId == anilistId && it.titleKey.startsWith(kindPrefix) }
                .map { entry -> ManualProofCandidate(entry, rankOf(entry)) }
                .filter { it.rank > 0 }
        }
        val byTitleCandidates = if (entrySourceId == null || entryUrl == null) {
            emptyList()
        } else {
            matches
                .filter {
                    it.titleKey == currentTitleKey &&
                        it.sourceId == entrySourceId &&
                        it.entryUrl == entryUrl
                }
                .map { entry -> ManualProofCandidate(entry, rankOf(entry)) }
        }
        return ManualProofCandidates(byIdCandidates, byTitleCandidates)
    }

    private fun storeManualMatch(
        title: String,
        isAnime: Boolean,
        anilistId: Long,
        entrySourceId: Long?,
        entryUrl: String?,
    ) {
        synchronized(manualMatchLock) {
            // An unreadable store is never overwritten with only
            // this entry: the confirm still applies for the session
            // through the caller's stored id and the cache writes.
            val matches = manualMatchesOrNull() ?: run {
                logcat(LogPriority.WARN) { "Manual match store unreadable; skipping persist" }
                return
            }
            val key = manualMatchKey(title, isAnime)
            // Re-confirming replaces this entry's own record and
            // upgrades a legacy identity-less record of the same
            // confirmation; other entries' records — including a
            // same-title neighbor's — are untouched.
            matches.removeAll {
                it.titleKey == key &&
                    (
                        (it.sourceId == entrySourceId && it.entryUrl == entryUrl) ||
                            (it.anilistId == anilistId && it.sourceId == null && it.entryUrl == null)
                        )
            }
            matches += ManualMatchEntry(
                titleKey = key,
                anilistId = anilistId,
                sourceId = entrySourceId,
                entryUrl = entryUrl,
            )
            persistManualMatches(matches)
        }
    }

    /**
     * Re-keys [entry] to the title the source shows today after a
     * by-id load proved it still names this entry, backfilling the
     * entry identity on legacy records. Only the identity owner
     * rekeys or backfills: a caller whose identity is not the
     * record's leaves it untouched, so duplicate entries for the
     * same work cannot flip-flop one record between their titles.
     * A same-title neighbor's record is never touched: entries
     * coexist per identity.
     */
    private fun rekeyManualMatch(
        entry: ManualMatchEntry,
        title: String,
        entrySourceId: Long?,
        entryUrl: String?,
    ) {
        if (!ManualMatchIdentity.canRekey(entry.sourceId, entry.entryUrl, entrySourceId, entryUrl)) {
            return
        }
        synchronized(manualMatchLock) {
            val matches = manualMatchesOrNull() ?: return
            val index = matches.indexOf(entry)
            if (index < 0) return
            val isAnime = entry.titleKey.startsWith("anime-")
            val rekeyed = entry.copy(
                titleKey = manualMatchKey(title, isAnime),
                sourceId = entry.sourceId ?: entrySourceId,
                entryUrl = entry.entryUrl ?: entryUrl,
            )
            if (rekeyed != entry) {
                matches[index] = rekeyed
                persistManualMatches(matches)
            }
        }
    }

    private fun removeManualMatchesById(anilistId: Long, isAnime: Boolean) {
        synchronized(manualMatchLock) {
            val matches = manualMatchesOrNull() ?: return
            val kindPrefix = if (isAnime) "anime-" else "manga-"
            if (matches.removeAll { it.anilistId == anilistId && it.titleKey.startsWith(kindPrefix) }) {
                persistManualMatches(matches)
            }
        }
    }

    private fun persistManualMatches(matches: List<ManualMatchEntry>) {
        val persisted = persistJsonAtomically(
            manualMatchFile,
            json.encodeToString(ManualMatchStore(matches)),
            "Manual match store",
        )
        // A successful persist proves the store readable
        // again: it is one of only two events that clear the
        // cached unreadable marker (the other is a successful
        // load). Called under manualMatchLock by every writer.
        if (persisted) {
            manualMatchUnreadable = false
            manualMatchUnreadableStat = null
        }
    }

    /** The manual store's (modified time, length) stat, for the unreadable marker. */
    private fun manualMatchFileStat(): Pair<Long, Long> =
        manualMatchFile.lastModified() to manualMatchFile.length()

    /**
     * Caches the unreadable marker with the file's current
     * stat. Called under [manualMatchLock] when the corrupt
     * store could not be quarantined aside.
     */
    private fun markManualMatchUnreadable() {
        manualMatchUnreadable = true
        manualMatchUnreadableStat = manualMatchFileStat()
    }

    /**
     * Persists [text] to [file]: the new content is written to a
     * temp file in the same directory, fsynced, and renamed over
     * the store, and the parent directory is fsynced after the
     * rename (best-effort) so the rename itself survives power
     * loss. On POSIX the rename replaces the store atomically,
     * so a crash or kill mid-write can never leave a truncated
     * store behind. If the direct rename fails while a store
     * exists, the fallback swaps through a uniquely named
     * sibling: the current store is renamed aside, the temp
     * renamed into place, and the aside copy deleted (restored
     * if the second rename fails). That path is not atomic —
     * the store path is briefly absent — but the previous
     * content survives in the sibling until the new content is
     * in place, unlike a delete-then-rename, which destroys the
     * old store before the new one lands. True when the new
     * content is in place; callers that must not strand state
     * in memory retry on false.
     */
    private fun persistJsonAtomically(file: File, text: String, storeLabel: String): Boolean {
        return runCatching {
            val parent = file.parentFile
            parent?.mkdirs()
            val tempFile = File(parent, "${file.name}.tmp")
            FileOutputStream(tempFile).use { stream ->
                stream.write(text.toByteArray())
                stream.flush()
                stream.fd.sync()
            }
            if (!tempFile.renameTo(file)) {
                if (file.exists()) {
                    // Zero-padded so sibling names sort in
                    // creation order even before the recovery
                    // comparator parses the numeric suffix; a
                    // negative nanoTime (arbitrary origin)
                    // keeps its plain form and the comparator's
                    // numeric parse still orders it correctly.
                    val nanoSuffix = System.nanoTime().let { nano ->
                        if (nano >= 0) nano.toString().padStart(19, '0') else nano.toString()
                    }
                    val aside = File(parent, "${file.name}.old-$nanoSuffix")
                    check(file.renameTo(aside)) { "$storeLabel rename-aside failed" }
                    if (!tempFile.renameTo(file)) {
                        // Restore the previous store rather than
                        // leave the path empty.
                        aside.renameTo(file)
                        error("$storeLabel rename failed")
                    }
                    aside.delete()
                } else {
                    check(tempFile.renameTo(file)) { "$storeLabel rename failed" }
                }
            }
            fsyncDirectory(parent)
        }.onFailure {
            logcat(LogPriority.WARN, it) { "$storeLabel write failed" }
        }.isSuccess
    }

    /**
     * Best-effort fsync of [directory] so a rename inside it
     * survives power loss. Failure is ignored: the rename
     * already landed, and not every filesystem supports
     * directory fsync.
     */
    private fun fsyncDirectory(directory: File?) {
        if (directory == null) return
        runCatching {
            val fd = Os.open(directory.absolutePath, OsConstants.O_RDONLY, 0)
            try {
                Os.fsync(fd)
            } finally {
                Os.close(fd)
            }
        }
    }

    /**
     * The persisted adult verdict for this entry under
     * [identityFingerprint], the caller's fingerprint of the
     * entry identity it is seeding for. Callers seed their
     * retained adult state from this at cold start: the entry
     * stays hidden below the ALL tier until a fresh verdict
     * settles. The contract, exactly:
     *
     * - An identity settled this session under this same
     *   fingerprint answers its settlement, including a settled
     *   non-adult (false) and a settled adult whose record
     *   could not persist yet. Settlements are kept per
     *   fingerprint, so settling another fingerprint of the
     *   same entry never evicts this one.
     * - Otherwise a stored record keyed by the full identity
     *   (side + source id + URL + fingerprint) answers its
     *   stored verdict, in either direction. Records are
     *   stored per fingerprint (latest few per entry), so a
     *   flip back to a previously settled fingerprint hits
     *   its retained record.
     * - Records under other fingerprints only (identity
     *   drifted since settlement), or no record at all,
     *   answers false: owner policy allows unknown/unsettled
     *   works, so an incomplete store never hides an entry
     *   by itself. The caller revalidates and settles it.
     *
     * A null source id or URL has no identity to key on and
     * never matches (false). Only per-identity settlement
     * clears an identity under an incomplete store: a later
     * successful persist for one entry proves nothing about
     * the others, and `complete` never returns to true on its
     * own.
     */
    fun persistedAdultVerdict(
        isAnime: Boolean,
        entrySourceId: Long?,
        entryUrl: String?,
        identityFingerprint: String,
    ): Boolean {
        if (entrySourceId == null || entryUrl == null) return false
        synchronized(adultVerdictLock) {
            val key = AdultVerdictKey(
                side = isAnime,
                sourceId = entrySourceId,
                entryUrl = entryUrl,
                fingerprint = identityFingerprint,
            )
            settledAdultVerdicts[key]?.let { return it }
            val state = loadAdultVerdictStore()
            val record = state.records.firstOrNull { it.key() == key }
            if (record != null) {
                return record.isAdult
            }
            // Owner policy: an unsettled identity is allowed,
            // never adult by default — even when the record
            // set is incomplete. Only a settled explicit-
            // hentai verdict hides a work below ALL.
            return false
        }
    }

    /**
     * Records a settled adult verdict for this entry: the
     * settlement upserts the record keyed by the full
     * identity (side + source id + URL + [identityFingerprint])
     * with the settled direction — a true verdict stores
     * isAdult=true, a false or null verdict stores
     * isAdult=false, so a settled non-adult verdict survives
     * restart exactly like a settled adult one. Only the
     * same-fingerprint record is replaced: other
     * fingerprints' records for the entry survive (latest
     * [MAX_VERDICT_RECORDS_PER_IDENTITY] kept), so settling
     * identity A never evicts identity B's retained verdict.
     * Callers record ONLY on a settled confidence-3 Success
     * or a NoMatch, after their own identity-drift checks —
     * sub-confidence-3 results and Failures never record, so
     * an unproven or failed lookup can neither create nor
     * clear a verdict. Every settlement also marks its
     * fingerprint settled for this session (see
     * [settledAdultVerdicts]), including settlements whose
     * record cannot persist yet. A settlement that changes
     * nothing — same fingerprint, same direction, already
     * the entry's newest record — skips the persist instead
     * of rewriting the whole store, but only while the store
     * is not dirty: a failed earlier persist is retried by
     * the next record call even when that call is otherwise
     * a no-op.
     *
     * When the cached state came from a read-IO failure, the
     * file is re-read before anything persists: a successful
     * re-read adopts the on-disk records, merges this
     * settlement (plus any settlements recorded during the
     * glitch), and carries glitch-time adult evictions into
     * the healed `complete` (see
     * [healAdultVerdictStoreAfterReadFailure]), while a
     * still-failing re-read skips the persist — the state
     * stays dirty and the settled map governs in-session —
     * so a transient read glitch can never overwrite intact
     * records with the empty placeholder. A null source id
     * or URL is a no-op: there is no identity to key the
     * record on.
     */
    fun recordSettledAdultVerdict(
        isAnime: Boolean,
        entrySourceId: Long?,
        entryUrl: String?,
        identityFingerprint: String,
        isAdult: Boolean?,
    ) {
        if (entrySourceId == null || entryUrl == null) return
        synchronized(adultVerdictLock) {
            val settledAdult = isAdult == true
            val record = AdultVerdictRecord(
                side = isAnime,
                sourceId = entrySourceId,
                entryUrl = entryUrl,
                fingerprint = identityFingerprint,
                isAdult = settledAdult,
            )
            var droppedAdult = putSettledAdultVerdict(record.key(), settledAdult)
            var state = loadAdultVerdictStore()
            if (adultVerdictStoreFromReadFailure) {
                val healed = healAdultVerdictStoreAfterReadFailure(state) ?: run {
                    // The file still cannot be read: persist
                    // nothing over it. The settlement lives in
                    // the settled map (and this in-memory
                    // state) for the session, dirty, and the
                    // next record call retries the heal.
                    droppedAdult = upsertAdultVerdictRecord(
                        state.records,
                        record,
                        preferAdultVictims = preferAdultVictims(state.complete),
                    ) ||
                        droppedAdult
                    if (droppedAdult) state = markAdultVerdictStoreIncomplete(state)
                    adultVerdictStoreDirty = true
                    return
                }
                state = healed
            }
            val existingIndex = state.records.indexOfFirst { it.key() == record.key() }
            val existing = state.records.getOrNull(existingIndex)
            val isNewestForIdentity = existing != null &&
                state.records.lastOrNull {
                    it.side == isAnime && it.sourceId == entrySourceId && it.entryUrl == entryUrl
                }?.key() == record.key()
            val unchanged = existing != null &&
                existing.isAdult == settledAdult &&
                isNewestForIdentity
            if (unchanged && !adultVerdictStoreDirty && !droppedAdult) return
            if (!unchanged) {
                droppedAdult = upsertAdultVerdictRecord(
                    state.records,
                    record,
                    preferAdultVictims = preferAdultVictims(state.complete),
                ) ||
                    droppedAdult
            }
            // An adult record evicted by the cap can no
            // longer answer for its fingerprint: the store
            // turns incomplete (persisted below) so that
            // fingerprint — and any never-seen one — fails
            // closed instead of reading non-adult offline.
            if (droppedAdult) state = markAdultVerdictStoreIncomplete(state)
            adultVerdictStoreDirty = !persistAdultVerdictStore(state)
        }
    }

    /**
     * Re-reads the verdict store after a read-IO failure.
     * On a successful re-read (the file reads and parses),
     * the on-disk records are adopted and every record
     * settled during the glitch is merged in settlement
     * order; the healed state replaces the placeholder as
     * the cached state and the read-failure flag clears.
     * The healed `complete` is the on-disk value only when
     * nothing was lost meanwhile: a merge-time adult
     * eviction, or any adult eviction during the glitch
     * (carried by [settledVerdictIncomplete] — every
     * glitch-time eviction, from the settled map or from
     * the placeholder records, sets it), turns the healed
     * state incomplete before it persists, so a settled
     * adult evicted from the placeholder can never
     * resurrect below ALL after a restart under a
     * `complete=true` envelope that no longer holds its
     * record. The placeholder's own `complete=false` does
     * not force incompleteness: for a read-failure
     * placeholder it means "unreadable, unknown", and the
     * successful re-read is exactly what resolves that
     * unknown from disk — a glitch with no eviction heals
     * back to the on-disk completeness legitimately. Null
     * when the file still cannot be read or parsed — the
     * caller must not persist over it. Called under
     * [adultVerdictLock].
     */
    private fun healAdultVerdictStoreAfterReadFailure(
        placeholder: AdultVerdictStoreState,
    ): AdultVerdictStoreState? {
        // Bound: if the file is deleted externally during
        // the glitch, this returns null forever and the
        // placeholder never persists in-session (the settled
        // map still governs, fail-closed). No app path can
        // reach that state — every write holds
        // [adultVerdictLock] and the atomic rename never
        // unlinks the store — so only an external actor
        // (user clearing app data mid-glitch) can wedge it,
        // and the next process recovers via the absent-store
        // path.
        if (!adultVerdictFile.exists()) return null
        val text = runCatching { adultVerdictFile.readText() }.getOrNull() ?: return null
        if (text.isBlank()) return null
        val adopted = parseAdultVerdictStore(text) ?: return null
        var droppedAdult = false
        placeholder.records.forEach { settledDuringGlitch ->
            droppedAdult = upsertAdultVerdictRecord(
                adopted.records,
                settledDuringGlitch,
                preferAdultVictims = preferAdultVictims(adopted.complete),
            ) ||
                droppedAdult
        }
        // Glitch-time loss propagates into the healed
        // completeness: an adult evicted from the placeholder
        // records (or the settled map) during the glitch is
        // absent from both the placeholder merge above and
        // the adopted disk records, so adopting the disk
        // `complete=true` would persist a record set missing
        // a settled adult. The latch is store-global, so an
        // eviction on any entry during the glitch makes the
        // healed state incomplete whichever entry's
        // settlement triggers the heal. The settled map is
        // untouched here: an evicted fingerprint answers
        // true in-session via the latch, and the persisted
        // incomplete envelope answers true after restart.
        val healed = if (droppedAdult || settledVerdictIncomplete) {
            markAdultVerdictStoreIncomplete(adopted)
        } else {
            adopted
        }
        adultVerdictStoreCache = healed
        adultVerdictStoreFromReadFailure = false
        // The adopted state has not been persisted with the
        // merged settlements yet; the caller's persist does
        // that, so the store is dirty until it lands.
        adultVerdictStoreDirty = true
        return healed
    }

    /**
     * Turns [state] incomplete after an adult record was
     * evicted by the per-entry cap: `complete` is a val, so
     * the cached state is replaced by an incomplete one
     * sharing the same records, and the session latch is
     * set. Only ever moves complete true→false. Called
     * under [adultVerdictLock].
     */
    private fun markAdultVerdictStoreIncomplete(
        state: AdultVerdictStoreState,
    ): AdultVerdictStoreState {
        settledVerdictIncomplete = true
        if (!state.complete) return state
        val incomplete = AdultVerdictStoreState(complete = false, records = state.records)
        adultVerdictStoreCache = incomplete
        return incomplete
    }

    /**
     * The loaded adult-verdict store, cached after the first
     * load. Every load path yields a state: damage to the store
     * yields an incomplete state (see [loadAdultVerdictStoreFromDisk])
     * rather than a null callers could misread as "no verdicts".
     * Called under [adultVerdictLock].
     */
    private fun loadAdultVerdictStore(): AdultVerdictStoreState {
        adultVerdictStoreCache?.let { return it }
        val loaded = loadAdultVerdictStoreFromDisk()
        adultVerdictStoreCache = loaded
        return loaded
    }

    /**
     * Loads the adult-verdict store from disk, repairing what
     * it safely can. The envelope's `complete` flag is the
     * persisted fail-closed latch: it is set false — and the
     * repaired envelope persisted, so the latch survives
     * restart — whenever the record set may have lost
     * settlements:
     *
     * - the file exists but does not parse (quarantined aside
     *   once per process first, for forensics);
     * - the file exists but is blank (something truncated it;
     *   an atomic write never produces a blank store);
     * - the file is absent while a `.old-*` sibling-swap
     *   leftover or a quarantine `.bak` is present (a crash
     *   mid-swap, or an earlier quarantine whose repaired
     *   envelope never landed). A parseable `.old-*` sibling
     *   is recovered instead: its records and its own
     *   `complete` value are adopted and persisted back to the
     *   store path, so the swap crash loses nothing.
     *
     * A read-IO failure also yields an incomplete state, but
     * the repaired envelope is not forced over a file that
     * merely could not be read: the state is marked dirty
     * and flagged as read-failure-sourced, so the next
     * settlement re-reads the file before persisting —
     * adopting the intact records if the glitch healed, or
     * skipping the persist while it has not — instead of
     * overwriting intact records with the empty placeholder.
     * A truly
     * absent store with no siblings is a first run: complete,
     * empty. `complete` never returns to true on its own —
     * only a store parsed as complete, or a recovered sibling
     * that was complete, yields true. Called under
     * [adultVerdictLock].
     */
    private fun loadAdultVerdictStoreFromDisk(): AdultVerdictStoreState {
        if (!adultVerdictFile.exists()) {
            return recoverAbsentAdultVerdictStore()
        }
        val text = runCatching { adultVerdictFile.readText() }.getOrNull() ?: run {
            // A verdict may exist and cannot be read: unsettled
            // identities fail closed. The placeholder state is
            // flagged read-failure-sourced so no persist writes
            // it over the possibly intact file (see
            // healAdultVerdictStoreAfterReadFailure).
            adultVerdictStoreDirty = true
            adultVerdictStoreFromReadFailure = true
            return AdultVerdictStoreState(complete = false, records = mutableListOf())
        }
        if (text.isBlank()) {
            val state = AdultVerdictStoreState(complete = false, records = mutableListOf())
            adultVerdictStoreDirty = !persistAdultVerdictStore(state)
            return state
        }
        parseAdultVerdictStore(text)?.let { return it }
        // Parse failure: the record set is lost with the file.
        // Quarantine the corrupt copy once per process, then
        // persist the incomplete envelope so the latch survives
        // restart. If the quarantine rename fails, the state
        // stays dirty and the next record call's persist
        // replaces the corrupt file through the atomic rename.
        val state = AdultVerdictStoreState(complete = false, records = mutableListOf())
        if (!adultVerdictQuarantineAttempted) {
            adultVerdictQuarantineAttempted = true
            if (quarantineAdultVerdictStore()) {
                adultVerdictStoreDirty = !persistAdultVerdictStore(state)
            } else {
                adultVerdictStoreDirty = true
            }
        } else {
            adultVerdictStoreDirty = true
        }
        return state
    }

    /**
     * The numeric nanoTime suffix of a `.old-*` sibling
     * name, or null when it does not parse (a foreign file
     * sharing the prefix). Tolerant of legacy unpadded
     * suffixes: parsing, not lexicographic order, decides
     * which same-millisecond sibling is newest.
     */
    private fun siblingNanoSuffix(name: String): Long? =
        name.substringAfter(".old-", "").toLongOrNull()

    /**
     * The store path is absent. With no swap or quarantine
     * siblings this is a first run (complete, empty). A
     * `.old-*` sibling is the previous store renamed aside by
     * a sibling-swap persist that crashed before the new
     * content landed: the newest sibling — and only the
     * newest — is adopted whole (records and its own
     * `complete` value) and persisted back to the store
     * path, deleting the siblings once the store is
     * restored. An unparseable newest sibling is never
     * skipped for an older one: the newest is the store as
     * of the last swap, so its damage means settlements may
     * be lost, and adopting an older sibling would silently
     * resurrect a superseded record set as if it were
     * complete. A directory listing that fails is likewise
     * incomplete, never a first run: siblings may exist
     * that the listing could not see. A quarantine `.bak`
     * with no recoverable sibling also means settlements
     * may be lost: incomplete, persisted. Called under
     * [adultVerdictLock].
     */
    private fun recoverAbsentAdultVerdictStore(): AdultVerdictStoreState {
        val parent = adultVerdictFile.parentFile
        val listed = parent?.let { runCatching { it.listFiles() }.getOrNull() }
        if (listed == null) {
            // The directory could not be listed: siblings may
            // exist unseen, so this is not a first run.
            val state = AdultVerdictStoreState(complete = false, records = mutableListOf())
            adultVerdictStoreDirty = !persistAdultVerdictStore(state)
            return state
        }
        val oldSiblings = listed
            .filter { it.name.startsWith("${adultVerdictFile.name}.old-") }
            .sortedWith(
                compareByDescending<File> { it.lastModified() }
                    // Same-millisecond siblings tie-break on
                    // the parsed nanoTime suffix (numeric, so
                    // legacy unpadded names order correctly
                    // too); unparseable suffixes sort last
                    // and fall through to the name. Equal
                    // parsed nanos prefer the longer name:
                    // the current zero-padded suffix is
                    // longer than a legacy unpadded one, so
                    // the newer format wins the tie instead
                    // of name-desc picking the unpadded name.
                    .thenByDescending { siblingNanoSuffix(it.name) }
                    .thenByDescending { it.name.length }
                    .thenByDescending { it.name },
            )
        val quarantineExists = listed.any { it.name == "${adultVerdictFile.name}.bak" }
        if (oldSiblings.isEmpty() && !quarantineExists) {
            return AdultVerdictStoreState(complete = true, records = mutableListOf())
        }
        val newest = oldSiblings.firstOrNull()
        if (newest != null) {
            val text = runCatching { newest.readText() }.getOrNull()
            val recovered = text?.takeIf { it.isNotBlank() }
                ?.let { parseAdultVerdictStore(it) }
            if (recovered != null) {
                if (persistAdultVerdictStore(recovered)) {
                    oldSiblings.forEach { runCatching { it.delete() } }
                    adultVerdictStoreDirty = false
                } else {
                    // The sibling stays for the next process to
                    // recover again; the in-memory state already
                    // carries the recovered records.
                    adultVerdictStoreDirty = true
                }
                return recovered
            }
            // The newest sibling is damaged: fall through to
            // incomplete without adopting any older sibling.
        }
        val state = AdultVerdictStoreState(complete = false, records = mutableListOf())
        adultVerdictStoreDirty = !persistAdultVerdictStore(state)
        return state
    }

    /**
     * Parses one verdict-store text, or null when neither the
     * envelope shape nor the legacy shape parses. The shapes
     * are told apart by their top-level keys so neither can
     * misread the other: a text carrying envelope keys must
     * decode as a full envelope, and a legacy text (the
     * pre-envelope verdict list, wrapped or bare, true
     * verdicts only) decodes as complete with every record
     * adult. Records with a blank URL are dropped; the rest
     * are normalized to the multi-record discipline —
     * deduplicated by full key (side + source id + URL +
     * fingerprint, latest occurrence wins) and pruned to the
     * per-entry cap — so a store written by any older shape
     * loads under the same invariants settlements maintain.
     * Normalization evicts non-adult records first; when it
     * must drop an adult record the parsed store is
     * incomplete, exactly as a settlement-time eviction
     * would leave it (legacy stores included: complete only
     * when normalization dropped no adult record).
     */
    private fun parseAdultVerdictStore(text: String): AdultVerdictStoreState? {
        val element = runCatching { json.parseToJsonElement(text) }.getOrNull() ?: return null
        // A bare top-level list is the legacy shape without its
        // wrapper object: same migration, complete with every
        // record adult.
        if (element is JsonArray) {
            val legacy = runCatching {
                json.decodeFromString<List<LegacyAdultVerdictEntry>>(text)
            }.getOrNull() ?: return null
            val normalized = legacy.toAdultVerdictRecords()
            return AdultVerdictStoreState(
                complete = !normalized.droppedAdult,
                records = normalized.records,
            )
        }
        val root = element as? JsonObject ?: return null
        if (root.containsKey("complete") || root.containsKey("records")) {
            val envelope = runCatching {
                json.decodeFromString<AdultVerdictEnvelope>(text)
            }.getOrNull() ?: return null
            val normalized = normalizeAdultVerdictRecords(
                envelope.records,
                preferAdultVictims = preferAdultVictims(envelope.complete),
            )
            return AdultVerdictStoreState(
                complete = envelope.complete && !normalized.droppedAdult,
                records = normalized.records,
            )
        }
        val legacy = runCatching {
            json.decodeFromString<LegacyAdultVerdictStore>(text).verdicts
        }.getOrNull() ?: return null
        val normalized = legacy.toAdultVerdictRecords()
        return AdultVerdictStoreState(
            complete = !normalized.droppedAdult,
            records = normalized.records,
        )
    }

    /**
     * Normalizes parsed records to the store invariants:
     * blank-URL records dropped, duplicates by full key
     * collapsed to their latest occurrence, each entry
     * pruned to the per-entry cap. File order is settlement
     * order, so replaying upserts in order reproduces the
     * recency the writer maintained. A dropped blank-URL
     * adult record counts as droppedAdult: no query can
     * key on a blank URL today, but an adult record the
     * store cannot keep must fail closed, not vanish
     * under a `complete=true` envelope.
     */
    private fun normalizeAdultVerdictRecords(
        parsed: List<AdultVerdictRecord>,
        preferAdultVictims: Boolean,
    ): NormalizedVerdictRecords {
        val records = mutableListOf<AdultVerdictRecord>()
        var droppedAdult = false
        parsed.forEach {
            if (it.entryUrl.isBlank()) {
                if (it.isAdult) droppedAdult = true
            } else {
                droppedAdult = upsertAdultVerdictRecord(
                    records,
                    it,
                    preferAdultVictims = preferAdultVictims,
                ) ||
                    droppedAdult
            }
        }
        return NormalizedVerdictRecords(records = records, droppedAdult = droppedAdult)
    }

    /** Legacy records (true verdicts only) as envelope records. */
    private fun List<LegacyAdultVerdictEntry>.toAdultVerdictRecords(): NormalizedVerdictRecords {
        return normalizeAdultVerdictRecords(
            parsed = map {
                AdultVerdictRecord(
                    side = it.isAnime,
                    sourceId = it.sourceId,
                    entryUrl = it.entryUrl,
                    fingerprint = it.identityFingerprint,
                    isAdult = true,
                )
            },
            preferAdultVictims = settledVerdictIncomplete,
        )
    }

    /**
     * Renames the corrupt adult-verdict store to a `.bak` sibling
     * (replacing any older quarantine) so a fresh store can take
     * its place. True when the file was moved aside.
     */
    private fun quarantineAdultVerdictStore(): Boolean {
        val backup = File(adultVerdictFile.parentFile, "${adultVerdictFile.name}.bak")
        val moved = runCatching {
            if (backup.exists()) backup.delete()
            adultVerdictFile.renameTo(backup)
        }.getOrDefault(false)
        if (moved) {
            logcat(LogPriority.WARN) {
                "Adult verdict store was corrupt; moved aside to ${backup.name}, starting fresh"
            }
        } else {
            logcat(LogPriority.WARN) { "Adult verdict store was corrupt and could not be moved aside" }
        }
        return moved
    }

    /** The full record key of [record]. */
    private fun AdultVerdictRecord.key(): AdultVerdictKey =
        AdultVerdictKey(side = side, sourceId = sourceId, entryUrl = entryUrl, fingerprint = fingerprint)

    /**
     * Upserts [record] into [records] keyed by its full
     * [AdultVerdictKey]: only a record with the same
     * fingerprint is replaced — other fingerprints' records
     * for the same entry survive, which is what makes
     * flip-flop retention work (B's adult record survives A's
     * settlement, and flipping back to B hits B's record).
     * The upserted record moves to the end (insertion order
     * is settlement recency), then the entry is pruned to
     * the per-entry cap. True when pruning evicted an adult
     * record: the caller must turn the store incomplete,
     * because that fingerprint can no longer answer for
     * itself. A same-fingerprint replacement is never an
     * eviction, whatever direction it changes.
     */
    private fun upsertAdultVerdictRecord(
        records: MutableList<AdultVerdictRecord>,
        record: AdultVerdictRecord,
        preferAdultVictims: Boolean,
    ): Boolean {
        records.removeAll { it.key() == record.key() }
        records += record
        return pruneAdultVerdictRecords(
            records,
            record.side,
            record.sourceId,
            record.entryUrl,
            protectedKey = record.key(),
            preferAdultVictims = preferAdultVictims,
        )
    }

    /**
     * Which direction cap eviction prefers for a record
     * set whose completeness is [recordsComplete]. While
     * the set is complete (and no adult loss has latched
     * this session), non-adult records go first: losing
     * one changes no answer under a complete store, and
     * sparing adult records keeps their fingerprints
     * answering for themselves. Once the set is
     * incomplete or the latch is set, adult records go
     * first: an evicted adult fingerprint still answers
     * true through the incomplete store on both sides of
     * a restart, while an evicted non-adult record would
     * flip its fingerprint to fail-closed after restart
     * — the answer-changing direction the settled map
     * must never diverge on. Called under
     * [adultVerdictLock].
     */
    private fun preferAdultVictims(recordsComplete: Boolean): Boolean =
        settledVerdictIncomplete || !recordsComplete

    /**
     * Drops records of one entry beyond the per-entry cap.
     * List order is settlement recency (every upsert moves
     * its record to the end), so the first records of the
     * entry are its oldest. Victim preference follows
     * [preferAdultVictims]: under a complete store the
     * oldest non-adult goes first, so a known-adult
     * fingerprint survives identity churn while any
     * non-adult record can be spared; under an incomplete
     * store (or the session latch) the oldest adult goes
     * first, because its loss is fail-closed on both
     * sides of a restart while a non-adult record's loss
     * would flip its fingerprint's answer after restart.
     * An evicted adult returns true so the caller turns
     * the store incomplete instead of letting the evicted
     * fingerprint read as non-adult offline. The record
     * just upserted ([protectedKey]) is never a victim:
     * re-settling an evicted fingerprint as non-adult
     * against a full set of adult records must keep the
     * fresh record (evicting the oldest adult instead),
     * or the settlement could never clear its own
     * fingerprint. Every eviction also leaves the settled
     * map: map membership stays a subset of record
     * membership, so the map-first verdict can never
     * answer a fingerprint the persisted records no
     * longer hold. Called under [adultVerdictLock].
     */
    private fun pruneAdultVerdictRecords(
        records: MutableList<AdultVerdictRecord>,
        side: Boolean,
        sourceId: Long,
        entryUrl: String,
        protectedKey: AdultVerdictKey,
        preferAdultVictims: Boolean,
    ): Boolean {
        val wantedSide = side
        val wantedSourceId = sourceId
        val wantedUrl = entryUrl
        fun AdultVerdictRecord.isEntry() =
            this.side == wantedSide &&
                this.sourceId == wantedSourceId &&
                this.entryUrl == wantedUrl
        var excess = records.count { it.isEntry() } - MAX_VERDICT_RECORDS_PER_IDENTITY
        var droppedAdult = false
        while (excess > 0) {
            val victim = records.firstOrNull {
                it.isEntry() && it.isAdult == preferAdultVictims && it.key() != protectedKey
            } ?: records.firstOrNull { it.isEntry() && it.key() != protectedKey }
                ?: break
            if (victim.isAdult) droppedAdult = true
            records.remove(victim)
            settledAdultVerdicts.remove(victim.key())
            excess--
        }
        return droppedAdult
    }

    /**
     * Records [key]'s settled verdict in the in-session
     * settled map, moving it to the newest position and
     * pruning the entry to the same per-entry cap and
     * eviction preference as the record store, so
     * in-session answers mirror persisted ones. The
     * preference reads the cached store's completeness:
     * the map prune runs before the record upsert, and
     * by the time the map can exceed the cap the store
     * has been loaded, so the cached completeness is the
     * one the record prune is about to use. True when
     * pruning evicted an adult verdict. Called under
     * [adultVerdictLock].
     */
    private fun putSettledAdultVerdict(key: AdultVerdictKey, isAdult: Boolean): Boolean {
        settledAdultVerdicts.remove(key)
        settledAdultVerdicts[key] = isAdult
        val preferAdult = preferAdultVictims(adultVerdictStoreCache?.complete ?: true)
        val identityKeys = settledAdultVerdicts.keys.filter {
            it.side == key.side && it.sourceId == key.sourceId && it.entryUrl == key.entryUrl
        }
        var excess = identityKeys.size - MAX_VERDICT_RECORDS_PER_IDENTITY
        var droppedAdult = false
        while (excess > 0) {
            // The just-settled key is never a victim, for
            // the same reason as in the record store.
            val victim = identityKeys.firstOrNull {
                it != key && it in settledAdultVerdicts && settledAdultVerdicts[it] == preferAdult
            } ?: identityKeys.firstOrNull { it != key && it in settledAdultVerdicts } ?: break
            if (settledAdultVerdicts[victim] == true) droppedAdult = true
            settledAdultVerdicts.remove(victim)
            excess--
        }
        if (droppedAdult) settledVerdictIncomplete = true
        return droppedAdult
    }

    /**
     * Persists the whole verdict state as one envelope. True
     * when the envelope is durably in place; false leaves the
     * state dirty for the next record call to retry.
     *
     * Cost note: every persist rewrites the whole envelope,
     * so a write is O(n) in the total record count and a
     * burst of settlements is O(n²) in writes. The per-entry
     * cap bounds growth per entry, and settlements that
     * change nothing skip the persist (see
     * [recordSettledAdultVerdict]), but the total still
     * grows with distinct entries. Batching or debouncing
     * writes is deliberately out of scope: a settlement must
     * be durable before the caller seeds from it at the next
     * cold start, and the record count is bounded by the
     * user's library size.
     */
    private fun persistAdultVerdictStore(state: AdultVerdictStoreState): Boolean {
        return persistJsonAtomically(
            adultVerdictFile,
            json.encodeToString(
                AdultVerdictEnvelope(complete = state.complete, records = state.records),
            ),
            "Adult verdict store",
        )
    }

    private fun cacheKeyFor(title: String, isAnime: Boolean, anilistId: Long?): String {
        return anilistId?.let { "anilist-$it" }
            ?: "search-${if (isAnime) "anime" else "manga"}-${TitleNormalizer.normalize(title)}"
    }

    /**
     * Revalidates cached metadata against the title being opened. A
     * stored-id hit must exact-match (confidence 3); a search hit must
     * still pass the confidence gate under current rules, and its
     * stored confidence is refreshed to the recomputed value so every
     * consumer keys on today's verdict. Null means poisoned: purge.
     */
    private fun revalidateCached(
        cached: WorkMetadata,
        title: String,
        storedAnilistId: Long?,
        userConfirmed: Boolean = false,
    ): WorkMetadata? {
        // A user-confirmed match revalidates against the id its
        // proof established (record identity or recorded title,
        // checked before this call): the source title will never
        // exact-match AniList's variants, by design.
        if (userConfirmed) {
            return cached.takeIf { it.anilistId == storedAnilistId }
                ?.copy(matchConfidence = 3)
        }
        // A blank title proves nothing: cached metadata under it is
        // unprovable and must be purged, never served as identity.
        if (title.isBlank()) return null
        val confidence = TitleNormalizer.confidentScore(title, cached.titleVariants) ?: return null
        if (storedAnilistId != null && confidence != 3) return null
        return cached.copy(matchConfidence = confidence)
    }

    /** Removes a poisoned entry from memory and disk, aliases included. */
    private suspend fun purgeCache(key: String, cached: WorkMetadata) {
        mutex.withLock {
            val keys = buildSet {
                add(key)
                add("jikan-$key")
                cached.anilistId?.let {
                    add("anilist-$it")
                    add("jikan-anilist-$it")
                }
            }
            keys.forEach { purgeKey ->
                memoryCache.remove(purgeKey)
                runCatching { cacheFile(purgeKey).delete() }
                runCatching { legacyCacheFile(purgeKey).delete() }
            }
        }
    }

    /** AniList answered 404: the work does not exist there. Not a failure. */
    private class AniListNotFoundException : Exception("AniList returned 404")

    /**
     * Trending anime + manga from AniList for the Home screen. Metadata
     * only: Verse hosts nothing, so opening a trending work searches the
     * user's own sources. Cached for six hours in memory and on
     * disk; when AniList is unreachable, rate-limited, or in
     * cooldown, the last successful list is served stale at any
     * age instead of an empty error section. Only a device that
     * has never fetched trending successfully gets an empty list.
     */
    suspend fun getTrending(forceRefresh: Boolean = false): List<TrendingWork> {
        if (trendingCache == null) {
            trendingCache = withIOContext { readTrendingCacheFile() }
        }
        if (!forceRefresh) {
            trendingCache?.let { (fetchedAt, works) ->
                if (System.currentTimeMillis() - fetchedAt < TRENDING_TTL_MS) return works
            }
        }
        val works = withIOContext {
            runCatching { fetchTrending() }
                .onFailure {
                    if (it is CancellationException) throw it
                    logcat(LogPriority.WARN, it) { "AniList trending lookup failed" }
                }
                .getOrNull()
        }
        if (!works.isNullOrEmpty()) {
            trendingCache = System.currentTimeMillis() to works
            withIOContext { writeTrendingCacheFile(works) }
            return works
        }
        return trendingCache?.second ?: emptyList()
    }

    private var trendingCache: Pair<Long, List<TrendingWork>>? = null

    private fun readTrendingCacheFile(): Pair<Long, List<TrendingWork>>? {
        val file = cacheFile(TRENDING_CACHE_KEY)
        if (!file.exists()) return null
        val works = runCatching {
            json.decodeFromString<List<TrendingWorkDto>>(file.readText())
                .map { it.toTrendingWork() }
        }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return null
        return file.lastModified() to works
    }

    private fun writeTrendingCacheFile(works: List<TrendingWork>) {
        runCatching {
            cacheDir.mkdirs()
            cacheFile(TRENDING_CACHE_KEY).writeText(
                json.encodeToString(works.map { TrendingWorkDto.from(it) }),
            )
        }
    }

    private suspend fun fetchTrending(): List<TrendingWork> {
        val response = aniListTrendingQuery() ?: return emptyList()
        val anime = response.data?.animePage?.media.orEmpty()
        val manga = response.data?.mangaPage?.media.orEmpty()
        // Interleave by rank so the hero and Top 10 mix both kinds.
        val interleaved = mutableListOf<AniListMedia>()
        val maxSize = maxOf(anime.size, manga.size)
        for (i in 0 until maxSize) {
            manga.getOrNull(i)?.let { interleaved += it }
            anime.getOrNull(i)?.let { interleaved += it }
        }
        return interleaved
            .filter { it.status != "NOT_YET_RELEASED" }
            .mapNotNull { it.toTrendingWork() }
    }

    private suspend fun aniListTrendingQuery(): AniListTrendingResponse? {
        if (System.currentTimeMillis() < cooldownUntilMs) return null
        val payload = json.encodeToString(
            GraphQlRequest(query = TRENDING_QUERY, variables = emptyMap<String, Any>().toJsonObject()),
        )
        val request = POST(ANILIST_URL, body = payload.toRequestBody(JSON_MEDIA_TYPE))
        // A 429's cooldown is already recorded in the shared
        // budget by the pacing interceptor (from Retry-After);
        // the failure itself just propagates to the caller.
        val response = executeAniList(request)
        return response.use { json.decodeFromString<AniListTrendingResponse>(it.body.string()) }
    }

    /**
     * AniList recommendations for a library title ("Because you read X").
     * Resolves the seed's identity first, then asks AniList for
     * recommended works. Callers that have the seed entry pass its
     * identity ([seedAnilistId], [entrySourceId], [entryUrl]) so the
     * proven-id path decides: a stored id is revalidated exactly, a
     * user-confirmed manual match proves by its record, and a
     * poisoned stored id is rejected instead of lending a
     * same-title neighbor's picks (or thrashing the cache aliases
     * between the entry page and this row). Without seed identity
     * the lookup falls back to title-only resolution, fail-closed:
     * only an exact (confidence 3) title match may lend its id.
     *
     * Null means the fetch itself failed (offline, cooldown,
     * transport or parse failure): the caller may retry later. An
     * empty list means the providers answered and there are
     * legitimately no recommendations — no exact seed identity, a
     * Jikan-only seed with no AniList id to ask about, or AniList
     * returned none.
     */
    suspend fun getRecommendations(
        title: String,
        isAnime: Boolean,
        seedAnilistId: Long? = null,
        entrySourceId: Long? = null,
        entryUrl: String? = null,
    ): List<TrendingWork>? {
        // Recommendations key on identity: only an exact match may
        // lend its id, or the row would recommend a neighbor's picks.
        val metadata = when (
            val result = getMetadataResult(title, isAnime, seedAnilistId, entrySourceId, entryUrl)
        ) {
            is MetadataResult.Success -> result.metadata
            is MetadataResult.NoMatch -> return emptyList()
            is MetadataResult.Failure -> return null
        }
        if (metadata.matchConfidence != 3) return emptyList()
        val mediaId = metadata.anilistId ?: return emptyList()
        return withIOContext {
            runCatching { fetchRecommendations(mediaId) }
                .onFailure {
                    if (it is CancellationException) throw it
                    logcat(LogPriority.WARN, it) { "AniList recommendations lookup failed" }
                }
                .getOrNull()
        }
    }

    /** Null on cooldown; transport and parse failures throw. */
    private suspend fun fetchRecommendations(mediaId: Long): List<TrendingWork>? {
        if (System.currentTimeMillis() < cooldownUntilMs) return null
        val payload = json.encodeToString(
            GraphQlRequest(
                query = RECOMMENDATIONS_QUERY,
                variables = mapOf("id" to mediaId).toJsonObject(),
            ),
        )
        val request = POST(ANILIST_URL, body = payload.toRequestBody(JSON_MEDIA_TYPE))
        val response = executeAniList(request)
        val parsed = response.use { json.decodeFromString<AniListRecommendationsResponse>(it.body.string()) }
        return parsed.data?.media?.recommendations?.nodes.orEmpty()
            .mapNotNull { it.mediaRecommendation?.toTrendingWork() }
    }

    // AniList

    /** By-id fetch outcome: found, definitively absent, or no answer. */
    private sealed interface AniListById {
        data class Found(val metadata: WorkMetadata) : AniListById

        /** AniList answered 404: the id is dead. A definitive rejection. */
        data object NotFound : AniListById

        /** No usable answer (cooldown): never treated as a rejection. */
        data object NoAnswer : AniListById
    }

    /**
     * Fetches by a caller-supplied AniList id without validating it:
     * callers decide what the answer means (exact-title validation for
     * stored ids, unconditional trust for user-confirmed matches).
     * Transport failures throw; a 404 is [AniListById.NotFound].
     */
    private suspend fun fetchAniListById(id: Long): AniListById {
        val response = try {
            aniListQuery(MEDIA_BY_ID_QUERY, mapOf("id" to id))
        } catch (_: AniListNotFoundException) {
            return AniListById.NotFound
        }
        val media = response?.data?.media ?: return AniListById.NoAnswer
        return AniListById.Found(media.toMetadata())
    }

    private suspend fun fetchMatchCandidates(query: String, isAnime: Boolean): List<WorkMatchCandidate> {
        if (System.currentTimeMillis() < cooldownUntilMs) {
            throw IllegalStateException("AniList is cooling down")
        }
        val payload = json.encodeToString(
            GraphQlRequest(
                query = CANDIDATE_SEARCH_QUERY,
                variables = mapOf(
                    "search" to query,
                    "type" to if (isAnime) "ANIME" else "MANGA",
                ).toJsonObject(),
            ),
        )
        val request = POST(ANILIST_URL, body = payload.toRequestBody(JSON_MEDIA_TYPE))
        val response = try {
            executeAniList(request)
        } catch (e: Exception) {
            if ((e as? HttpException)?.code == 404) return emptyList()
            throw e
        }
        val parsed = response.use { json.decodeFromString<AniListCandidateResponse>(it.body.string()) }
        return parsed.data?.page?.media.orEmpty()
            .mapNotNull { it.toMatchCandidate() }
            .distinctBy { it.anilistId }
            .take(MAX_CANDIDATES)
    }

    private suspend fun fetchAniListSearch(title: String, isAnime: Boolean): WorkMetadata? {
        // Nothing can exact-match a blank title; skip the call.
        if (title.isBlank()) return null
        // AniList's single-result Media(search:) returns its own
        // fuzzy top hit, which is often a franchise neighbor;
        // when that hit fails the confidence gate the work read
        // as "no ratings" even though the exact work sat second
        // in the results. Fetch a page and score every candidate
        // ourselves: exact (3) beats guarded prefix (2), then
        // popularity, then having a score at all. Source-title
        // decorations ("Title (2025)", "Title [Subbed]") get
        // cleaned retry variants, bounded and only spent when
        // the raw title produced no confident match.
        for (variant in searchTitleVariants(title)) {
            val response = aniListQuery(
                MEDIA_SEARCH_QUERY,
                mapOf("search" to variant, "type" to if (isAnime) "ANIME" else "MANGA"),
            ) ?: return null
            val best = response.data?.page?.media.orEmpty()
                .mapNotNull { media ->
                    val metadata = media.toMetadata()
                    TitleNormalizer.confidentScore(title, metadata.titleVariants)
                        ?.let { confidence -> Triple(metadata, confidence, media.popularity ?: 0) }
                }
                .maxWithOrNull(
                    compareBy<Triple<WorkMetadata, Int, Int>> { it.second }
                        .thenBy { it.third }
                        .thenBy { it.first.averageScore != null },
                )
            if (best != null) {
                return best.first.copy(matchConfidence = best.second)
            }
        }
        return null
    }

    /**
     * Raw title first, then decorations stripped: bracketed
     * suffixes, a trailing year, and a trailing " - subtitle"
     * segment. Identity is still judged against the raw title
     * by [TitleNormalizer.confidentScore]; variants only widen
     * what the provider is asked, never what is accepted.
     */
    private fun searchTitleVariants(title: String): List<String> {
        val variants = linkedSetOf(title.trim())
        val unbracketed = title
            .replace(Regex("""\s*[\[(][^\])]*[\])]\s*$"""), "")
            .trim()
        if (unbracketed.isNotEmpty()) variants += unbracketed
        val deyeared = unbracketed.replace(Regex("""\s+(19|20)\d{2}$"""), "").trim()
        if (deyeared.isNotEmpty()) variants += deyeared
        val head = deyeared.substringBefore(" - ").trim()
        if (head.length >= 4) variants += head
        return variants.take(3)
    }

    /**
     * One AniList call through the shared-budget client. A 429
     * whose `Retry-After` is short (the burst limiter) is
     * waited out and retried once inline; a long one (the
     * documented one-minute timeout) throws at once — the
     * pacing interceptor has already recorded the cooldown in
     * [AniListRateBudget], so callers degrade to cache/Jikan
     * and [cooldownUntilMs] gates the next attempt. Details
     * screens must never hang on a minute-long server timeout.
     */
    private suspend fun executeAniList(request: Request): Response {
        val taggedRequest = request.newBuilder()
            .tag(AniListPacingTag::class.java, AniListPacingTag(METADATA_MAX_PACING_WAIT_MS))
            .build()
        try {
            return aniListClient.newCall(taggedRequest).awaitSuccess()
        } catch (e: HttpException) {
            when {
                e.code == 429 -> {
                    val retryMs = AniListRateBudget.retryAfterMs(e.retryAfterSeconds)
                    if (retryMs > MAX_INLINE_RETRY_MS) throw e
                    delay(retryMs)
                }

                // One bounded retry for provider-side 5xx: a
                // single AniList hiccup must not blank ratings
                // until the next manual Retry.
                e.code in 500..599 -> delay(TRANSIENT_RETRY_DELAY_MS)

                else -> throw e
            }
            return aniListClient.newCall(taggedRequest).awaitSuccess()
        } catch (e: IOException) {
            // Transport blip (reset, timeout): same one retry.
            delay(TRANSIENT_RETRY_DELAY_MS)
            return aniListClient.newCall(taggedRequest).awaitSuccess()
        }
    }

    private suspend fun aniListQuery(query: String, variables: Map<String, Any>): AniListResponse? {
        if (System.currentTimeMillis() < cooldownUntilMs) return null
        val payload = json.encodeToString(
            GraphQlRequest(query = query, variables = variables.toJsonObject()),
        )
        val request = POST(ANILIST_URL, body = payload.toRequestBody(JSON_MEDIA_TYPE))
        val response = try {
            executeAniList(request)
        } catch (e: Exception) {
            // Media(search:) and Media(id:) answer 404 for works AniList
            // does not have. That is NoMatch, not Failure: only
            // transport errors, 5xx, and exhausted 429s may fail.
            if ((e as? HttpException)?.code == 404) throw AniListNotFoundException()
            throw e
        }
        val parsed = response.use { json.decodeFromString<AniListResponse>(it.body.string()) }
        // AniList can answer 200 with a GraphQL errors payload
        // and null data (rate-limit and validation errors both
        // do this). Reading that as "no such work" negative-
        // cached real works as unmatchable; it is a failure.
        if (parsed.data?.media == null && parsed.data?.page == null &&
            !parsed.errors.isNullOrEmpty()
        ) {
            val status = parsed.errors.firstNotNullOfOrNull { it.status }
            if (status == 404) throw AniListNotFoundException()
            throw IOException(
                "AniList GraphQL error: " +
                    parsed.errors.joinToString { it.message.orEmpty() },
            )
        }
        return parsed
    }

    // Jikan fallback

    private suspend fun fetchJikan(title: String, isAnime: Boolean): WorkMetadata? {
        // Nothing can exact-match a blank title; skip the call.
        if (title.isBlank()) return null
        val kind = if (isAnime) "anime" else "manga"
        // Same cleaned-variant discipline as AniList search:
        // variants widen the question, the raw title still
        // judges identity. First variant with a confident
        // candidate wins; a transport failure throws at once
        // (cooldown discipline lives in jikanGet).
        var bestPair: Pair<JikanMedia, Int>? = null
        for (variant in searchTitleVariants(title)) {
            val query = URLEncoder.encode(variant, "UTF-8")
            val search = jikanGet<JikanSearchResponse>(
                "$JIKAN_URL/$kind?q=$query&limit=10",
            ) ?: continue
            // Same confidence gate as AniList: fuzzy containment
            // is not identity. Ties break toward a scored,
            // newer entry instead of provider order.
            bestPair = search.data.orEmpty()
                .mapNotNull { candidate ->
                    TitleNormalizer.confidentScore(title, candidate.titleVariants())
                        ?.let { confidence -> candidate to confidence }
                }
                .maxWithOrNull(
                    compareBy<Pair<JikanMedia, Int>> { it.second }
                        .thenBy { it.first.score != null }
                        .thenBy { it.first.year ?: 0 },
                )
            if (bestPair != null) break
        }
        val best = bestPair ?: return null
        val (bestMedia, confidence) = best

        val malId = bestMedia.malId ?: return null
        // Characters and relations fail independently: one broken sub-call
        // must not discard the whole fallback result.
        val characters = runCatching {
            jikanGet<JikanCharactersResponse>("$JIKAN_URL/$kind/$malId/characters")
        }.onFailure {
            // Cancellation is not a sub-call failure: rethrow so a
            // cancelled load stops here instead of building a
            // result nobody is waiting for.
            if (it is CancellationException) throw it
            logcat(LogPriority.WARN, it) { "Jikan characters lookup failed" }
        }
            .getOrNull()
            ?.data.orEmpty()
            .sortedBy { if (it.role == "Main") 0 else 1 }
            .take(MAX_CHARACTERS)
            .map { entry ->
                WorkCharacter(
                    name = entry.character?.name.orEmpty(),
                    imageUrl = entry.character?.images?.jpg?.imageUrl,
                    role = entry.role?.uppercase(),
                )
            }
            .filter { it.name.isNotBlank() }
        val related = runCatching {
            jikanGet<JikanRelationsResponse>("$JIKAN_URL/$kind/$malId/relations")
        }.onFailure {
            if (it is CancellationException) throw it
            logcat(LogPriority.WARN, it) { "Jikan relations lookup failed" }
        }
            .getOrNull()
            ?.data.orEmpty()
            .flatMap { group ->
                group.entry.orEmpty().map { entry ->
                    RelatedWork(
                        anilistId = null,
                        malId = entry.malId,
                        title = entry.name.orEmpty(),
                        titleVariants = listOfNotNull(entry.name),
                        type = jikanRelatedWorkType(entry.type, isAnime),
                        format = entry.type,
                        year = null,
                        coverUrl = null,
                        relation = jikanRelationKind(group.relation),
                        // Jikan relations carry no per-entry rating;
                        // unknown is allowed per owner policy.
                        isAdult = false,
                    )
                }
            }
            .filter { it.title.isNotBlank() }

        return WorkMetadata(
            anilistId = null,
            malId = malId,
            title = bestMedia.title.orEmpty(),
            titleVariants = bestMedia.titleVariants(),
            type = jikanWorkType(bestMedia.type, isAnime),
            format = bestMedia.type,
            year = bestMedia.year ?: bestMedia.published?.from?.take(4)?.toIntOrNull()
                ?: bestMedia.aired?.from?.take(4)?.toIntOrNull(),
            coverUrl = bestMedia.images?.jpg?.largeImageUrl ?: bestMedia.images?.jpg?.imageUrl,
            description = bestMedia.synopsis?.stripHtml(),
            genres = (bestMedia.genres.orEmpty() + bestMedia.explicitGenres.orEmpty())
                .mapNotNull { it.name }
                .distinct(),
            bannerUrl = null,
            status = bestMedia.status,
            averageScore = bestMedia.score?.let { (it * 10).toInt() },
            // Owner policy: literal hentai or yuri/yaoi is
            // forbidden — an Rx rating or a forbidden genre
            // (Hentai, Boys Love, Girls Love...). Erotica/smut
            // explicit genres and R+ ratings allow.
            isAdult = bestMedia.rating?.startsWith("Rx") == true ||
                AdultPolicy.hasExplicitTag(
                    (bestMedia.genres.orEmpty() + bestMedia.explicitGenres.orEmpty())
                        .mapNotNull { it.name },
                ),
            matchConfidence = confidence,
            characters = characters,
            related = related.sortedBy { RelationKind.displayOrder.indexOf(it.relation) },
        )
    }

    private suspend inline fun <reified T> jikanGet(url: String): T? {
        // Cooling down: fail without a network call, so callers
        // land on Failure instead of hammering Jikan per emission.
        if (System.currentTimeMillis() < jikanCooldownUntilMs) {
            throw IllegalStateException("Jikan is cooling down")
        }
        val response = try {
            jikanCallWithRetry(url)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A Jikan 404 means the work is absent there, not a failure.
            val httpException = e as? HttpException
            if (httpException?.code == 404) return null
            // 429 and transport failures start the Jikan cooldown,
            // mirroring AniList's rate-limit discipline: a 429
            // waits the server's bounded Retry-After, other
            // failures the fixed cooldown.
            val cooldownMs = if (httpException?.code == 429) {
                AniListRateBudget.retryAfterMs(httpException.retryAfterSeconds)
            } else {
                RATE_LIMIT_COOLDOWN_MS
            }
            jikanCooldownUntilMs = System.currentTimeMillis() + cooldownMs
            throw e
        }
        return try {
            response.use { json.decodeFromString<T>(it.body.string()) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A parse failure would repeat verbatim on the next
            // emission; cool down instead of re-fetching it.
            jikanCooldownUntilMs = System.currentTimeMillis() + RATE_LIMIT_COOLDOWN_MS
            throw e
        }
    }

    /**
     * One Jikan GET with a single bounded retry: short
     * `Retry-After` 429s wait it out, 5xx/transport blips wait
     * a fixed beat. Anything else throws to [jikanGet]'s
     * cooldown handling, so a persistent failure still cools
     * down instead of looping.
     */
    private suspend fun jikanCallWithRetry(url: String): Response {
        fun newCall() = jikanClient.newCall(
            okhttp3.Request.Builder().url(url).build(),
        )
        try {
            return newCall().awaitSuccess()
        } catch (e: HttpException) {
            val retryMs = when {
                e.code == 429 -> AniListRateBudget.retryAfterMs(e.retryAfterSeconds)
                    .takeIf { it <= JIKAN_SHORT_RETRY_AFTER_MS }

                e.code in 500..599 -> TRANSIENT_RETRY_DELAY_MS

                else -> null
            } ?: throw e
            delay(retryMs)
            return newCall().awaitSuccess()
        } catch (e: IOException) {
            delay(TRANSIENT_RETRY_DELAY_MS)
            return newCall().awaitSuccess()
        }
    }

    // Cache

    /** Memory hits expire on the same TTL as their disk entry. */
    private fun memoryHit(key: String, ttlMs: Long): WorkMetadata? {
        val (writtenAt, metadata) = memoryCache[key] ?: return null
        if (System.currentTimeMillis() - writtenAt > ttlMs) {
            memoryCache.remove(key)
            return null
        }
        return metadata
    }

    private suspend fun readCache(key: String): WorkMetadata? = mutex.withLock {
        memoryHit(key, CACHE_TTL_MS)?.let { return it }
        // Fallback data lives under its own key with a short TTL; a fresh
        // AniList answer is always preferred when one exists.
        val fallback = readCacheFile("jikan-$key", FALLBACK_TTL_MS)
        readCacheFile(key, CACHE_TTL_MS) ?: fallback
    }

    /**
     * Last known metadata for [key] at any age, AniList entry
     * preferred over the Jikan fallback entry. Only ever a
     * safety net behind a refresh attempt (stale-on-error);
     * freshness is [readCache]'s job.
     */
    private suspend fun readStaleCache(key: String): WorkMetadata? = mutex.withLock {
        memoryCache[key]?.second
            ?: readCacheFile(key, Long.MAX_VALUE)
            ?: memoryCache["jikan-$key"]?.second
            ?: readCacheFile("jikan-$key", Long.MAX_VALUE)
    }

    private fun readCacheFile(key: String, ttlMs: Long): WorkMetadata? {
        memoryHit(key, ttlMs)?.let { return it }
        // New persistent dir first, legacy cacheDir second.
        val file = listOf(cacheFile(key), legacyCacheFile(key))
            .firstOrNull { it.exists() } ?: return null
        if (System.currentTimeMillis() - file.lastModified() > ttlMs) return null
        return runCatching {
            json.decodeFromString<WorkMetadataDto>(file.readText()).toMetadata()
        }.getOrNull()?.also { memoryCache[key] = file.lastModified() to it }
    }

    private suspend fun writeCache(key: String, metadata: WorkMetadata) {
        mutex.withLock {
            memoryCache[key] = System.currentTimeMillis() to metadata
            runCatching {
                cacheDir.mkdirs()
                cacheFile(key).writeText(json.encodeToString(WorkMetadataDto.from(metadata)))
            }
        }
    }

    /**
     * Jikan `type` is a format (TV, Movie, Manhwa…), not a media kind, so
     * the kind comes from the endpoint that was queried.
     */
    private fun jikanWorkType(type: String?, isAnime: Boolean): WorkType {
        if (isAnime) return WorkType.ANIME
        return when (type?.lowercase()) {
            "manhwa" -> WorkType.MANHWA
            "manhua" -> WorkType.MANHUA
            "novel", "light novel", "light_novel" -> WorkType.NOVEL
            else -> WorkType.MANGA
        }
    }

    /** Jikan relation entries carry a media kind ("anime"/"manga") as type. */
    private fun jikanRelatedWorkType(type: String?, parentIsAnime: Boolean): WorkType {
        return when (type?.lowercase()) {
            "anime" -> WorkType.ANIME
            "manga" -> WorkType.MANGA
            else -> if (parentIsAnime) WorkType.ANIME else WorkType.MANGA
        }
    }

    /** Jikan relation names ("Spin-off", "Parent story"…) to [RelationKind]. */
    private fun jikanRelationKind(relation: String?): RelationKind {
        return when (relation?.lowercase()?.replace('-', ' ')?.trim()) {
            "sequel" -> RelationKind.SEQUEL
            "prequel" -> RelationKind.PREQUEL
            "adaptation" -> RelationKind.ADAPTATION
            "side story" -> RelationKind.SIDE_STORY
            "spin off" -> RelationKind.SPIN_OFF
            "alternative version", "alternative setting", "alternative" -> RelationKind.ALTERNATIVE
            "parent story", "parent" -> RelationKind.PARENT
            "character" -> RelationKind.CHARACTER
            "summary" -> RelationKind.SUMMARY
            else -> RelationKind.OTHER
        }
    }

    private fun cacheFile(key: String): File = File(cacheDir, "${cacheHash(key)}.json")

    private fun legacyCacheFile(key: String): File =
        File(legacyCacheDir, "${cacheHash(key)}.json")

    private fun cacheHash(key: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(key.toByteArray())
            .joinToString("") { "%02x".format(it) }

    private fun Map<String, Any>.toJsonObject(): kotlinx.serialization.json.JsonObject {
        return kotlinx.serialization.json.JsonObject(
            mapValues { (_, value) ->
                when (value) {
                    is Long -> kotlinx.serialization.json.JsonPrimitive(value)
                    is Int -> kotlinx.serialization.json.JsonPrimitive(value)
                    else -> kotlinx.serialization.json.JsonPrimitive(value.toString())
                }
            },
        )
    }

    companion object {
        private const val ANILIST_URL = "https://graphql.anilist.co"
        private const val JIKAN_URL = "https://api.jikan.moe/v4"
        private const val CACHE_TTL_MS = 7L * 24 * 60 * 60 * 1000

        // Short on purpose: a Jikan-only identity must not block
        // AniList retries (and the ratings id they can win) for a
        // day. Loads also re-lookup past the cooldown regardless;
        // this bounds how long the fallback file alone is served.
        private const val FALLBACK_TTL_MS = 30L * 60 * 1000
        private const val NEGATIVE_TTL_MS = 3L * 60 * 1000

        // Jikan's fixed cooldown for non-429 failures; AniList's
        // cooldown is header-driven in AniListRateBudget.
        private const val RATE_LIMIT_COOLDOWN_MS = 60_000L

        // Longest pacing wait an AniList metadata call queues
        // for before failing fast to cache/Jikan.
        private const val METADATA_MAX_PACING_WAIT_MS = 15_000L

        // Longest Retry-After a metadata call waits out inline
        // for one retry; longer 429s degrade immediately.
        private const val MAX_INLINE_RETRY_MS = 15_000L

        // Per-call ceiling for metadata requests; the shared
        // client's 2-minute callTimeout is download-sized.
        private const val METADATA_CALL_TIMEOUT_MS = 20_000L

        // One bounded retry for transient provider failures
        // (transport, 5xx, short 429) before degrading.
        private const val TRANSIENT_RETRY_DELAY_MS = 800L
        private const val JIKAN_SHORT_RETRY_AFTER_MS = 3_000L
        private const val MAX_CHARACTERS = 12
        private val JSON_MEDIA_TYPE = "application/json".toMediaType()

        private const val MEDIA_FIELDS = """
            id
            idMal
            type
            format
            countryOfOrigin
            startDate { year }
            title { romaji english native }
            synonyms
            coverImage { extraLarge large }
            bannerImage
            description(asHtml: false)
            status
            averageScore
            popularity
            isAdult
            genres
            tags { name }
            characters(sort: ROLE, perPage: 12) {
              edges { role node { id name { full } image { large } } }
            }
            relations {
              edges {
                relationType
                node {
                  id
                  idMal
                  type
                  format
                  countryOfOrigin
                  startDate { year }
                  title { romaji english native }
                  synonyms
                  coverImage { extraLarge large }
                  isAdult
                  status
                }
              }
            }
        """

        private const val MEDIA_BY_ID_QUERY = """
            query (${'$'}id: Int) { Media(id: ${'$'}id) { $MEDIA_FIELDS } }
        """

        private const val MEDIA_SEARCH_QUERY = """
            query (${'$'}search: String, ${'$'}type: MediaType) {
              Page(page: 1, perPage: 10) {
                media(search: ${'$'}search, type: ${'$'}type) { $MEDIA_FIELDS }
              }
            }
        """

        private const val MAX_CANDIDATES = 10

        /**
         * Records kept per entry (side + source id + URL) in
         * the adult-verdict store, newest first by settlement
         * order. Flip-flop retention needs more than one
         * fingerprint's record per entry, but unbounded
         * retention would grow the store with every identity
         * drift: six covers A→B→A→B-style oscillation while
         * bounding per-entry growth. Eviction prefers
         * non-adult records, and evicting an adult record
         * turns the store incomplete, so cap churn can
         * never reopen a known-adult fingerprint offline.
         */
        private const val MAX_VERDICT_RECORDS_PER_IDENTITY = 6

        private const val CANDIDATE_FIELDS = """
            id
            type
            format
            countryOfOrigin
            startDate { year }
            title { romaji english native }
            synonyms
            coverImage { extraLarge large }
            isAdult
            genres
            tags { name }
        """

        private const val CANDIDATE_SEARCH_QUERY = """
            query (${'$'}search: String, ${'$'}type: MediaType) {
              Page(page: 1, perPage: 10) {
                media(search: ${'$'}search, type: ${'$'}type) { $CANDIDATE_FIELDS }
              }
            }
        """

        private const val TRENDING_TTL_MS = 6L * 60 * 60 * 1000
        private const val TRENDING_CACHE_KEY = "anilist-trending-v3"

        private const val TRENDING_FIELDS = """
            id
            type
            format
            countryOfOrigin
            startDate { year }
            title { romaji english native }
            synonyms
            coverImage { extraLarge large }
            bannerImage
            averageScore
            isAdult
            genres
            tags { name }
            status
        """

        private const val TRENDING_QUERY = """
            query {
              animePage: Page(page: 1, perPage: 25) {
                media(sort: TRENDING_DESC, type: ANIME) { $TRENDING_FIELDS }
              }
              mangaPage: Page(page: 1, perPage: 25) {
                media(sort: TRENDING_DESC, type: MANGA) { $TRENDING_FIELDS }
              }
            }
        """

        private const val RECOMMENDATIONS_QUERY = """
            query (${'$'}id: Int) {
              Media(id: ${'$'}id) {
                recommendations(sort: RATING_DESC, perPage: 12) {
                  nodes {
                    mediaRecommendation { $TRENDING_FIELDS }
                  }
                }
              }
            }
        """
    }
}

@Serializable
private data class GraphQlRequest(
    val query: String,
    val variables: kotlinx.serialization.json.JsonObject,
)

@Serializable
private data class AniListResponse(
    val data: AniListData? = null,
    val errors: List<AniListGraphQlError>? = null,
)

@Serializable
private data class AniListGraphQlError(
    val message: String? = null,
    val status: Int? = null,
)

@Serializable
private data class AniListData(
    @SerialName("Media") val media: AniListMedia? = null,
    @SerialName("Page") val page: AniListPage? = null,
)

@Serializable
private data class AniListMedia(
    val id: Long? = null,
    val idMal: Long? = null,
    val type: String? = null,
    val format: String? = null,
    val countryOfOrigin: String? = null,
    val startDate: AniListStartDate? = null,
    val title: AniListTitle? = null,
    val synonyms: List<String>? = null,
    val coverImage: AniListCover? = null,
    val characters: AniListCharacters? = null,
    val relations: AniListRelations? = null,
    val averageScore: Int? = null,
    val popularity: Int? = null,
    val genres: List<String>? = null,
    val tags: List<AniListTag>? = null,
    val bannerImage: String? = null,
    val description: String? = null,
    val status: String? = null,
    val isAdult: Boolean? = null,
) {
    fun titleVariants(): List<String> = listOfNotNull(
        title?.english,
        title?.romaji,
        title?.native,
    ) +
        synonyms.orEmpty()

    fun preferredTitle(): String = title?.english ?: title?.romaji ?: title?.native ?: ""

    /**
     * Genres plus forbidden-tag evidence. AniList carries
     * Boys' Love / Girls' Love as tags, not genres, so without
     * this a BL/GL work reads unknown and stays visible below
     * ALL. Only forbidden tags merge in — the full tag list
     * would pollute every genre display.
     */
    fun genresWithForbiddenTags(): List<String> =
        (
            genres.orEmpty() + tags.orEmpty().mapNotNull { it.name }
                .filter { AdultPolicy.hasExplicitTag(listOf(it)) }
            )
            .distinct()

    fun toMatchCandidate(): WorkMatchCandidate? {
        val mediaId = id ?: return null
        val candidateTitle = preferredTitle().takeIf { it.isNotEmpty() } ?: return null
        return WorkMatchCandidate(
            anilistId = mediaId,
            title = candidateTitle,
            titleVariants = titleVariants(),
            type = WorkType.fromAniList(type, format, countryOfOrigin),
            format = format,
            year = startDate?.year,
            coverUrl = coverImage?.best,
            // Absent flag is allowed (owner policy): only an
            // explicit AniList isAdult=true marks the work.
            isAdult = isAdult == true,
            genres = genresWithForbiddenTags(),
        )
    }

    fun toTrendingWork(): TrendingWork? {
        val mediaId = id ?: return null
        val workTitle = preferredTitle().takeIf { it.isNotEmpty() } ?: return null
        return TrendingWork(
            anilistId = mediaId,
            title = workTitle,
            titleVariants = titleVariants(),
            type = WorkType.fromAniList(type, format, countryOfOrigin),
            format = format,
            year = startDate?.year,
            coverUrl = coverImage?.best,
            bannerUrl = bannerImage,
            averageScore = averageScore,
            genres = genresWithForbiddenTags(),
            // Absent flag is allowed (owner policy): only an
            // explicit AniList isAdult=true marks the work.
            isAdult = isAdult == true,
        )
    }

    fun toMetadata(): WorkMetadata {
        val related = relations?.edges.orEmpty().mapNotNull { edge ->
            val node = edge.node ?: return@mapNotNull null
            val nodeTitle = node.preferredTitle()
            if (nodeTitle.isBlank()) return@mapNotNull null
            RelatedWork(
                anilistId = node.id,
                malId = node.idMal,
                title = nodeTitle,
                titleVariants = node.titleVariants(),
                type = WorkType.fromAniList(node.type, node.format, node.countryOfOrigin),
                format = node.format,
                year = node.startDate?.year,
                coverUrl = node.coverImage?.best,
                relation = RelationKind.fromAniList(edge.relationType),
                isAdult = node.isAdult == true,
                status = node.status,
            )
        }.sortedBy { RelationKind.displayOrder.indexOf(it.relation) }

        return WorkMetadata(
            anilistId = id,
            malId = idMal,
            title = preferredTitle(),
            titleVariants = titleVariants(),
            type = WorkType.fromAniList(type, format, countryOfOrigin),
            format = format,
            year = startDate?.year,
            coverUrl = coverImage?.best,
            description = description?.stripHtml(),
            genres = genresWithForbiddenTags(),
            bannerUrl = bannerImage,
            status = status,
            averageScore = averageScore,
            isAdult = isAdult == true,
            characters = characters?.edges.orEmpty().mapNotNull { edge ->
                val node = edge.node ?: return@mapNotNull null
                val name = node.name?.full ?: return@mapNotNull null
                WorkCharacter(
                    name = name,
                    imageUrl = node.image?.large,
                    role = edge.role,
                )
            },
            related = related,
        )
    }
}

@Serializable
private data class AniListTag(val name: String? = null)

@Serializable
private data class AniListStartDate(val year: Int? = null)

@Serializable
private data class AniListTitle(
    val romaji: String? = null,
    val english: String? = null,
    val native: String? = null,
)

@Serializable
private data class AniListCover(
    val extraLarge: String? = null,
    val large: String? = null,
) {
    /** Highest-resolution cover AniList offers; [large] alone upscales blurry in the tall hero. */
    val best: String? get() = extraLarge ?: large
}

@Serializable
private data class AniListCharacters(val edges: List<AniListCharacterEdge>? = null)

@Serializable
private data class AniListCharacterEdge(
    val role: String? = null,
    val node: AniListCharacterNode? = null,
)

@Serializable
private data class AniListCharacterNode(
    val id: Long? = null,
    val name: AniListCharacterName? = null,
    val image: AniListCover? = null,
)

@Serializable
private data class AniListCharacterName(val full: String? = null)

@Serializable
private data class AniListRelations(val edges: List<AniListRelationEdge>? = null)

@Serializable
private data class AniListRelationEdge(
    val relationType: String? = null,
    val node: AniListMedia? = null,
)

@Serializable
private data class JikanSearchResponse(val data: List<JikanMedia>? = null)

@Serializable
private data class JikanMedia(
    @SerialName("mal_id") val malId: Long? = null,
    val title: String? = null,
    @SerialName("title_english") val titleEnglish: String? = null,
    @SerialName("title_japanese") val titleJapanese: String? = null,
    @SerialName("title_synonyms") val titleSynonyms: List<String>? = null,
    val titles: List<JikanTitle>? = null,
    val type: String? = null,
    val year: Int? = null,
    val images: JikanImages? = null,
    val synopsis: String? = null,
    val score: Double? = null,
    val status: String? = null,
    val genres: List<JikanGenre>? = null,
    @SerialName("explicit_genres") val explicitGenres: List<JikanGenre>? = null,
    val rating: String? = null,
    val published: JikanDateRange? = null,
    val aired: JikanDateRange? = null,
) {
    fun titleVariants(): List<String> =
        listOfNotNull(titleEnglish, title, titleJapanese) +
            titleSynonyms.orEmpty() +
            titles.orEmpty().mapNotNull { it.title }
}

@Serializable
private data class JikanTitle(
    val type: String? = null,
    val title: String? = null,
)

@Serializable
private data class JikanDateRange(val from: String? = null)

@Serializable
private data class JikanImages(val jpg: JikanJpg? = null)

@Serializable
private data class JikanJpg(
    @SerialName("image_url") val imageUrl: String? = null,
    @SerialName("large_image_url") val largeImageUrl: String? = null,
)

@Serializable
private data class JikanCharactersResponse(val data: List<JikanCharacterEntry>? = null)

@Serializable
private data class JikanCharacterEntry(
    val character: JikanCharacter? = null,
    val role: String? = null,
)

@Serializable
private data class JikanCharacter(
    val name: String? = null,
    val images: JikanImages? = null,
)

@Serializable
private data class JikanRelationsResponse(val data: List<JikanRelationGroup>? = null)

@Serializable
private data class JikanRelationGroup(
    val relation: String? = null,
    val entry: List<JikanRelationEntry>? = null,
)

@Serializable
private data class JikanGenre(val name: String? = null)

@Serializable
private data class JikanRelationEntry(
    @SerialName("mal_id") val malId: Long? = null,
    val type: String? = null,
    val name: String? = null,
)

/** Serializable mirror of [WorkMetadata] for the disk cache. */
@Serializable
private data class WorkMetadataDto(
    val anilistId: Long?,
    val malId: Long?,
    val title: String,
    val titleVariants: List<String>,
    val type: String,
    val format: String?,
    val year: Int?,
    val coverUrl: String?,
    val description: String? = null,
    val genres: List<String> = emptyList(),
    val bannerUrl: String? = null,
    val status: String? = null,
    val averageScore: Int? = null,
    // Unknown/absent is allowed per owner policy (false);
    // stale caches are invalidated by the v5 cache dir.
    val isAdult: Boolean = false,
    val matchConfidence: Int = 0,
    val characters: List<CharacterDto>,
    val related: List<RelatedDto>,
) {
    fun toMetadata(): WorkMetadata = WorkMetadata(
        anilistId = anilistId,
        malId = malId,
        title = title,
        titleVariants = titleVariants,
        type = runCatching { WorkType.valueOf(type) }.getOrDefault(WorkType.OTHER),
        format = format,
        year = year,
        coverUrl = coverUrl,
        description = description,
        genres = genres,
        bannerUrl = bannerUrl,
        status = status,
        averageScore = averageScore,
        isAdult = isAdult,
        matchConfidence = matchConfidence,
        characters = characters.map { WorkCharacter(it.name, it.imageUrl, it.role) },
        related = related.map {
            RelatedWork(
                anilistId = it.anilistId,
                malId = it.malId,
                title = it.title,
                titleVariants = it.titleVariants,
                type = runCatching { WorkType.valueOf(it.type) }.getOrDefault(WorkType.OTHER),
                format = it.format,
                year = it.year,
                coverUrl = it.coverUrl,
                relation = runCatching { RelationKind.valueOf(it.relation) }
                    .getOrDefault(RelationKind.OTHER),
                isAdult = it.isAdult,
                status = it.status,
            )
        },
    )

    companion object {
        fun from(metadata: WorkMetadata): WorkMetadataDto = WorkMetadataDto(
            anilistId = metadata.anilistId,
            malId = metadata.malId,
            title = metadata.title,
            titleVariants = metadata.titleVariants,
            type = metadata.type.name,
            format = metadata.format,
            year = metadata.year,
            coverUrl = metadata.coverUrl,
            description = metadata.description,
            genres = metadata.genres,
            bannerUrl = metadata.bannerUrl,
            status = metadata.status,
            averageScore = metadata.averageScore,
            isAdult = metadata.isAdult,
            matchConfidence = metadata.matchConfidence,
            characters = metadata.characters.map { CharacterDto(it.name, it.imageUrl, it.role) },
            related = metadata.related.map {
                RelatedDto(
                    anilistId = it.anilistId,
                    malId = it.malId,
                    title = it.title,
                    titleVariants = it.titleVariants,
                    type = it.type.name,
                    format = it.format,
                    year = it.year,
                    coverUrl = it.coverUrl,
                    relation = it.relation.name,
                    isAdult = it.isAdult,
                    status = it.status,
                )
            },
        )
    }
}

@Serializable
private data class CharacterDto(val name: String, val imageUrl: String?, val role: String?)

@Serializable
private data class RelatedDto(
    val anilistId: Long?,
    val malId: Long?,
    val title: String,
    val titleVariants: List<String>,
    val type: String,
    val format: String?,
    val year: Int?,
    val coverUrl: String?,
    val relation: String,
    // Unknown/absent is allowed per owner policy (false).
    val isAdult: Boolean = false,
    val status: String? = null,
)

/**
 * One persisted user-confirmed manual match: the AniList id the
 * user picked, the normalized title it was confirmed under
 * ("anime-…"/"manga-…"), and the confirming entry's source id and
 * URL. Null identity marks a legacy record written before entry
 * identity was recorded; those resolve by id under their
 * recorded title and backfill identity on first load.
 */
@Serializable
private data class ManualMatchEntry(
    val titleKey: String,
    val anilistId: Long,
    val sourceId: Long? = null,
    val entryUrl: String? = null,
)

/** Persisted user-confirmed manual matches. */
@Serializable
private data class ManualMatchStore(
    val matches: List<ManualMatchEntry> = emptyList(),
)

/**
 * One persisted settled adult verdict: the entry it belongs to
 * (side — true for anime, false for manga — plus source id and
 * URL), the identity fingerprint the verdict settled under,
 * and the settled direction. Both directions persist, so a
 * settled non-adult verdict survives restart exactly like a
 * settled adult one. An entry holds several records at once —
 * one per settled fingerprint, latest few kept — so a verdict
 * retained for one identity is never evicted by settling
 * another.
 */
@Serializable
private data class AdultVerdictRecord(
    val side: Boolean,
    val sourceId: Long,
    val entryUrl: String,
    val fingerprint: String,
    val isAdult: Boolean,
)

/**
 * The full key of one verdict record: entry identity (side +
 * source id + URL) plus the identity fingerprint the verdict
 * settled under. Records are keyed by all four, so settling
 * one fingerprint never evicts another fingerprint's record
 * for the same entry.
 */
private data class AdultVerdictKey(
    val side: Boolean,
    val sourceId: Long,
    val entryUrl: String,
    val fingerprint: String,
)

/**
 * The persisted verdict-store envelope. [complete] is false
 * when the record set may have lost settlements (corruption,
 * truncation, a crashed swap with no recoverable sibling):
 * identities without a fingerprint-matching record then fail
 * closed. It never returns to true on its own. Both fields
 * are required so a legacy store can never decode as an
 * envelope and a damaged envelope can never decode as legacy.
 */
@Serializable
private data class AdultVerdictEnvelope(
    val complete: Boolean,
    val records: List<AdultVerdictRecord>,
)

/**
 * The loaded verdict store. [complete] is fixed at load: no
 * settlement or persist can raise it back to true, so an
 * incomplete store stays fail-closed for unsettled identities
 * until each one settles under its own fingerprint.
 */
private class AdultVerdictStoreState(
    val complete: Boolean,
    val records: MutableList<AdultVerdictRecord>,
)

/**
 * Records after parse normalization, plus whether
 * normalization evicted an adult record at the per-entry
 * cap: the parsed store is incomplete in that case, so
 * the evicted fingerprint fails closed like a
 * settlement-time eviction.
 */
private class NormalizedVerdictRecords(
    val records: MutableList<AdultVerdictRecord>,
    val droppedAdult: Boolean,
)

/** One pre-envelope verdict record: true verdicts only were stored. */
@Serializable
private data class LegacyAdultVerdictEntry(
    val isAnime: Boolean,
    val sourceId: Long,
    val entryUrl: String,
    val identityFingerprint: String,
)

/** Pre-envelope verdict store shape, migrated on load as complete. */
@Serializable
private data class LegacyAdultVerdictStore(
    val verdicts: List<LegacyAdultVerdictEntry> = emptyList(),
)

/** Legacy store shape (normalized title → AniList id), migrated on load. */
@Serializable
private data class LegacyManualMatchStore(
    val matches: Map<String, Long> = emptyMap(),
)

@Serializable
private data class AniListCandidateResponse(
    val data: AniListCandidateData? = null,
)

@Serializable
private data class AniListCandidateData(
    @SerialName("Page") val page: AniListPage? = null,
)

@Serializable
private data class TrendingWorkDto(
    val anilistId: Long,
    val title: String,
    val titleVariants: List<String> = emptyList(),
    val type: String,
    val format: String? = null,
    val year: Int? = null,
    val coverUrl: String? = null,
    val bannerUrl: String? = null,
    val averageScore: Int? = null,
    val genres: List<String> = emptyList(),
    val isAdult: Boolean = false,
) {
    fun toTrendingWork(): TrendingWork = TrendingWork(
        anilistId = anilistId,
        title = title,
        titleVariants = titleVariants,
        type = runCatching { WorkType.valueOf(type) }.getOrDefault(WorkType.OTHER),
        format = format,
        year = year,
        coverUrl = coverUrl,
        bannerUrl = bannerUrl,
        averageScore = averageScore,
        genres = genres,
        isAdult = isAdult,
    )

    companion object {
        fun from(work: TrendingWork): TrendingWorkDto = TrendingWorkDto(
            anilistId = work.anilistId,
            title = work.title,
            titleVariants = work.titleVariants,
            type = work.type.name,
            format = work.format,
            year = work.year,
            coverUrl = work.coverUrl,
            bannerUrl = work.bannerUrl,
            averageScore = work.averageScore,
            genres = work.genres,
            isAdult = work.isAdult,
        )
    }
}

@Serializable
private data class AniListTrendingResponse(
    val data: AniListTrendingData? = null,
)

@Serializable
private data class AniListTrendingData(
    val animePage: AniListPage? = null,
    val mangaPage: AniListPage? = null,
)

@Serializable
private data class AniListPage(
    val media: List<AniListMedia>? = null,
)

@Serializable
private data class AniListRecommendationsResponse(
    val data: AniListRecommendationsData? = null,
)

@Serializable
private data class AniListRecommendationsData(
    @SerialName("Media") val media: AniListRecommendationsMedia? = null,
)

@Serializable
private data class AniListRecommendationsMedia(
    val recommendations: AniListRecommendations? = null,
)

@Serializable
private data class AniListRecommendations(
    val nodes: List<AniListRecommendationNode>? = null,
)

@Serializable
private data class AniListRecommendationNode(
    val mediaRecommendation: AniListMedia? = null,
)

/**
 * AniList descriptions can carry light HTML even with asHtml=false, plus
 * ~!spoiler!~ spans; MAL synopses end with "[Written by MAL Rewrite]".
 * Returns "" when nothing readable remains so callers can hide the section.
 */
private fun String.stripHtml(): String {
    return replace(Regex("~!.*?!~", RegexOption.DOT_MATCHES_ALL), "")
        .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("<[^>]+>"), "")
        .replace(Regex("\\[Written by[^]]*]", RegexOption.IGNORE_CASE), "")
        .replace("&nbsp;", " ")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#039;", "'")
        .replace("&#39;", "'")
        // &amp; decodes last so "&amp;lt;" stays literal text, not "<".
        .replace("&amp;", "&")
        .replace(Regex("[ \\t]{2,}"), " ")
        .replace(Regex("\\n{3,}"), "\n\n")
        .trim()
}
