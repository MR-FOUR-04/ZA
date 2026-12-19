package eu.kanade.tachiyomi.network

import android.os.SystemClock
import okhttp3.Call
import okhttp3.Headers
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.util.ArrayDeque

/**
 * The one app-wide AniList rate budget, shared by every call
 * path to `graphql.anilist.co` on the shared [NetworkHelper]
 * client: the AniList tracker, work metadata, AniSkip id
 * resolution, AniChart airing lookups — and user-added source
 * extensions, which run against the same shared client.
 * AniList limits per client IP, so separate per-path budgets
 * would still sum past the limit; every path therefore paces
 * through this single budget.
 *
 * Verified live 2026-12-19 (https://docs.anilist.co/guide/rate-limiting):
 * the normal limit is 90 requests/minute, but the API is in a
 * degraded state limited to 30 requests/minute "until the API
 * is fully restored". The budget therefore starts at the
 * degraded limit minus a safety buffer and adapts to the
 * `X-RateLimit-Limit` header on every response, so it rises
 * back automatically when AniList restores the normal limit.
 * A 429 (including the burst limiter) starts a cooldown from
 * the `Retry-After` header, falling back to
 * `X-RateLimit-Reset`, then to a fixed one-minute timeout —
 * the timeout AniList documents. Clients that persistently
 * ignore 429/`Retry-After` may be automatically blocked, so
 * no path may bypass this budget.
 *
 * The Verse backend's AniList stats fetcher runs server-side
 * under its own IP budget and is not governed here.
 */
@Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
object AniListRateBudget {

    /** AniList's normal documented limit, requests per minute. */
    const val NORMAL_LIMIT_PER_MINUTE = 90

    /** The live degraded limit (docs banner, verified 2026-12-19). */
    const val DEGRADED_LIMIT_PER_MINUTE = 30

    /** Headroom kept below the server limit for clock skew and bursts. */
    private const val SAFETY_BUFFER = 5

    /** Never pace below this, even if a header reports a tiny limit. */
    private const val MIN_BUDGET_PER_MINUTE = 10

    private const val WINDOW_MS = 60_000L

    /** AniList's documented timeout after a 429, used when headers are absent. */
    const val FALLBACK_COOLDOWN_MS = 60_000L

    private const val MIN_COOLDOWN_MS = 1_000L
    private const val MAX_COOLDOWN_MS = 300_000L
    private const val MAX_COOLDOWN_SECONDS = 300L

    /** Longest single Retry-After wait a retry loop may sleep through. */
    const val MAX_RETRY_AFTER_MS = 120_000L

    /**
     * Longest pacing wait any call may queue for. Kept below
     * [NetworkHelper]'s 120 s call timeout (which covers
     * interceptor time) so an admitted call still has time to
     * reach the network instead of dying in the queue.
     */
    const val MAX_PACING_WAIT_MS = 110_000L

    /** Waiters re-check at most this often so header updates wake them early. */
    private const val MAX_WAIT_SLICE_MS = 1_000L

    private val lock = Any()

    /** Elapsed-realtime timestamps of admitted requests, oldest first. Guarded by [lock]. */
    private val requestTimes = ArrayDeque<Long>()

    /** Current admitted-requests-per-minute budget. Guarded by [lock]. */
    private var budgetPerMinute = DEGRADED_LIMIT_PER_MINUTE - SAFETY_BUFFER

    /** Elapsed-realtime instant before which no request may start. Guarded by [lock]. */
    private var cooldownUntilElapsedMs = 0L

    /**
     * Records one AniList response: adapts the budget to
     * `X-RateLimit-Limit`, and on 429 (or a spent
     * `X-RateLimit-Remaining`) starts the cooldown the headers
     * ask for. Called by [AniListRateLimitInterceptor] for
     * every response, success or failure.
     */
    fun onResponse(response: Response) {
        onResponse(
            code = response.code,
            limit = response.header("X-RateLimit-Limit")?.toIntOrNull(),
            remaining = response.header("X-RateLimit-Remaining")?.toIntOrNull(),
            resetEpochSeconds = response.header("X-RateLimit-Reset")?.toLongOrNull(),
            retryAfterSeconds = response.header("Retry-After")?.toLongOrNull(),
        )
    }

    fun onResponse(
        code: Int,
        limit: Int?,
        remaining: Int?,
        resetEpochSeconds: Long?,
        retryAfterSeconds: Long?,
    ) {
        synchronized(lock) {
            if (limit != null && limit > 0) {
                budgetPerMinute = (limit - SAFETY_BUFFER)
                    .coerceIn(MIN_BUDGET_PER_MINUTE, NORMAL_LIMIT_PER_MINUTE - SAFETY_BUFFER)
            }
            val now = SystemClock.elapsedRealtime()
            when {
                code == 429 -> {
                    val waitMs = cooldownMsFor(retryAfterSeconds, resetEpochSeconds)
                    cooldownUntilElapsedMs = maxOf(cooldownUntilElapsedMs, now + waitMs)
                }

                // Budget spent exactly: the next request would 429.
                // Cool down until the window resets instead of
                // spending a request to learn it.
                remaining == 0 && resetEpochSeconds != null -> {
                    val waitMs = cooldownMsFor(null, resetEpochSeconds)
                    cooldownUntilElapsedMs = maxOf(cooldownUntilElapsedMs, now + waitMs)
                }
            }
            (lock as Object).notifyAll()
        }
    }

    /** Milliseconds until requests may start again; 0 when not cooling down. */
    fun cooldownRemainingMs(): Long = synchronized(lock) {
        (cooldownUntilElapsedMs - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
    }

    /**
     * Milliseconds until the next request could start: the
     * longer of the sliding-window wait and the cooldown. This
     * is the actual wait a pacing fail-fast reports, so the
     * message stays truthful when the window, not the
     * cooldown, is the blocker.
     */
    fun nextAvailableInMs(): Long = synchronized(lock) {
        val now = SystemClock.elapsedRealtime()
        pruneLocked(now)
        waitLocked(now)
    }

    /**
     * The cooldown deadline as a wall-clock instant, for callers
     * that compare against [System.currentTimeMillis]. In the
     * past when no cooldown is running.
     */
    fun cooldownUntilWallMs(): Long =
        System.currentTimeMillis() + cooldownRemainingMs()

    /**
     * The bounded wait a 429 retry should sleep: the server's
     * `Retry-After` seconds when present, else the documented
     * one-minute timeout, always clamped so a hostile or broken
     * header can neither spin nor hang a caller. Seconds are
     * clamped before scaling to milliseconds so an absurd
     * header value cannot overflow into a short wait.
     */
    fun retryAfterMs(retryAfterSeconds: Long?): Long {
        val candidate = retryAfterSeconds
            ?.coerceIn(0L, MAX_COOLDOWN_SECONDS)
            ?.times(1000)
            ?: FALLBACK_COOLDOWN_MS
        return candidate.coerceIn(MIN_COOLDOWN_MS, MAX_RETRY_AFTER_MS)
    }

    /**
     * [retryAfterMs] from raw response headers, honoring
     * `X-RateLimit-Reset` when `Retry-After` is absent — the
     * same conversion the tracker and metadata paths get from
     * [HttpException.retryAfterSeconds]. For callers that read
     * a raw [Response] instead of going through `awaitSuccess`.
     */
    fun retryAfterMs(headers: Headers): Long {
        headers["Retry-After"]?.toLongOrNull()?.let { return retryAfterMs(it) }
        val resetEpochSeconds = headers["X-RateLimit-Reset"]?.toLongOrNull()
        if (resetEpochSeconds != null) {
            return cooldownMsFor(null, resetEpochSeconds)
                .coerceIn(MIN_COOLDOWN_MS, MAX_RETRY_AFTER_MS)
        }
        return FALLBACK_COOLDOWN_MS
    }

    /**
     * Blocks until a request slot is free and any cooldown
     * has passed, recording the request on admission. Returns
     * false without recording when the wait would exceed
     * [maxWaitMs]; the caller then fails fast instead of
     * queueing behind a long cooldown. Interruption returns
     * false with the interrupt flag restored.
     *
     * When [call] is cancelled while waiting (screen closed,
     * sync cancelled, call timeout), throws
     * `IOException("Canceled")` — OkHttp's own cancellation
     * signal — instead of parking the dispatcher thread and
     * recording a budget slot for a dead call.
     */
    fun acquireBlocking(maxWaitMs: Long, call: Call? = null): Boolean {
        val deadline = SystemClock.elapsedRealtime() + maxWaitMs
        synchronized(lock) {
            while (true) {
                if (call?.isCanceled() == true) throw IOException("Canceled")
                val now = SystemClock.elapsedRealtime()
                pruneLocked(now)
                val wait = waitLocked(now)
                if (wait <= 0L) {
                    requestTimes.addLast(now)
                    return true
                }
                if (now + wait > deadline) return false
                try {
                    (lock as Object).wait(minOf(wait, MAX_WAIT_SLICE_MS))
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return false
                }
            }
        }
    }

    /** Drops request timestamps that have left the sliding window. Guarded by [lock]. */
    private fun pruneLocked(nowElapsedMs: Long) {
        val windowStart = nowElapsedMs - WINDOW_MS
        while (!requestTimes.isEmpty() && requestTimes.first <= windowStart) {
            requestTimes.removeFirst()
        }
    }

    /** How long until the next request may start; 0 when it may start now. Guarded by [lock]. */
    private fun waitLocked(nowElapsedMs: Long): Long {
        val windowWait = if (requestTimes.size >= budgetPerMinute) {
            requestTimes.first + WINDOW_MS - nowElapsedMs
        } else {
            0L
        }
        val cooldownWait = cooldownUntilElapsedMs - nowElapsedMs
        return maxOf(windowWait, cooldownWait, 0L)
    }

    /**
     * The cooldown a 429 asks for: `Retry-After` seconds first,
     * then the `X-RateLimit-Reset` instant, then AniList's
     * documented one-minute timeout — clamped to a sane range.
     * Header values are clamped in seconds, before scaling,
     * so hostile values cannot overflow the millisecond math.
     */
    private fun cooldownMsFor(retryAfterSeconds: Long?, resetEpochSeconds: Long?): Long {
        val fromRetryAfter = retryAfterSeconds
            ?.coerceIn(0L, MAX_COOLDOWN_SECONDS)
            ?.times(1000)
        val fromReset = resetEpochSeconds?.let { reset ->
            val nowSeconds = System.currentTimeMillis() / 1000
            (reset.coerceIn(0L, nowSeconds + MAX_COOLDOWN_SECONDS) - nowSeconds) * 1000
        }
        val candidate = fromRetryAfter ?: fromReset ?: FALLBACK_COOLDOWN_MS
        return candidate.coerceIn(MIN_COOLDOWN_MS, MAX_COOLDOWN_MS)
    }
}

/**
 * Per-request pacing bound for [AniListRateLimitInterceptor],
 * attached with `Request.Builder.tag(AniListPacingTag::class.java, …)`.
 * Latency-sensitive paths (details metadata, player lookups)
 * tag a short bound so they fail fast to their fallbacks;
 * untagged requests (tracker sync, extension sources) get
 * [AniListRateBudget.MAX_PACING_WAIT_MS]. Bounds are capped
 * at that maximum regardless of the tag.
 */
class AniListPacingTag(val maxWaitMs: Long)

/**
 * A pacing fail-fast: the AniList budget could not admit the
 * call within its bound. Distinct from transport failures so
 * callers (the tracker's circuit breaker) can count
 * rate-limit failures without string-matching. Note OkHttp's
 * coroutine bridge wraps interceptor `IOException`s, so
 * suspend callers may see this as a cause rather than the
 * top-level exception.
 */
class AniListRateLimitException(message: String) : IOException(message)

/**
 * Paces every request to `graphql.anilist.co` through
 * [AniListRateBudget] and feeds each response's rate headers
 * back into it. Other hosts pass through untouched, so the
 * interceptor is safe on shared clients — it lives on
 * [NetworkHelper]'s shared client, which every derived
 * client inherits, so extension sources pace through the
 * same budget as the app's own paths. Exactly one instance
 * belongs in any chain; derived clients must not re-add it.
 *
 * Pacing waits are bounded per request by [AniListPacingTag],
 * defaulting to [AniListRateBudget.MAX_PACING_WAIT_MS]: past
 * that bound the call fails with an [AniListRateLimitException]
 * naming the actual computed wait instead of queueing behind
 * a long cooldown — callers with a fallback (cached metadata,
 * Jikan) degrade immediately, and tracker callers surface an
 * honest failure. Retrying a 429 after its `Retry-After` is
 * the call sites' decision, made with the value
 * [HttpException] carries out of `awaitSuccess`.
 */
class AniListRateLimitInterceptor : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.url.host != ANILIST_HOST) return chain.proceed(request)
        val maxWaitMs = (
            request.tag(AniListPacingTag::class.java)?.maxWaitMs
                ?: AniListRateBudget.MAX_PACING_WAIT_MS
            )
            .coerceIn(0L, AniListRateBudget.MAX_PACING_WAIT_MS)
        if (!AniListRateBudget.acquireBlocking(maxWaitMs, chain.call())) {
            val retryAfterSeconds = AniListRateBudget.nextAvailableInMs() / 1000
            throw AniListRateLimitException(
                "AniList rate limit; retry after ${retryAfterSeconds}s",
            )
        }
        val response = chain.proceed(request)
        AniListRateBudget.onResponse(response)
        return response
    }

    private companion object {
        const val ANILIST_HOST = "graphql.anilist.co"
    }
}
