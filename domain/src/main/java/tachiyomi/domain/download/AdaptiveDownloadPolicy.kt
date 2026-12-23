package tachiyomi.domain.download

import kotlin.math.min
import kotlin.math.roundToLong

/**
 * Pure domain logic for Verse's adaptive parallel downloader, rolling
 * speed/ETA telemetry, and anime download quality selection.
 */
object AdaptiveDownloadPolicy {

    const val DEFAULT_PAGE_CONCURRENCY = 4
    const val MAX_PAGE_CONCURRENCY = 6
    const val MIN_PAGE_CONCURRENCY = 1
    const val SUCCESSES_TO_RECOVER = 6

    private const val BASE_BACKOFF_MS = 2_000L
    private const val MAX_BACKOFF_MS = 30_000L

    data class SourceThrottleState(
        val concurrency: Int = DEFAULT_PAGE_CONCURRENCY,
        val consecutiveSuccesses: Int = 0,
        val consecutiveFailures: Int = 0,
        val backoffUntilMs: Long = 0L,
    )

    /**
     * Records a successful page fetch for a source, gradually stepping
     * concurrency back up toward [MAX_PAGE_CONCURRENCY] when the source
     * stays healthy.
     */
    fun onSuccess(state: SourceThrottleState): SourceThrottleState {
        val successes = state.consecutiveSuccesses + 1
        return if (successes >= SUCCESSES_TO_RECOVER && state.concurrency < MAX_PAGE_CONCURRENCY) {
            state.copy(
                concurrency = (state.concurrency + 1).coerceAtMost(MAX_PAGE_CONCURRENCY),
                consecutiveSuccesses = 0,
                consecutiveFailures = 0,
            )
        } else {
            state.copy(
                consecutiveSuccesses = successes,
                consecutiveFailures = 0,
            )
        }
    }

    /**
     * Records a throttle or network failure for a source. Immediately halves
     * concurrency (down to [MIN_PAGE_CONCURRENCY]) and computes a safe backoff
     * deadline, honoring server-provided [retryAfterSeconds] when present.
     */
    fun onFailure(
        state: SourceThrottleState,
        httpStatusCode: Int?,
        retryAfterSeconds: Long?,
        nowMs: Long,
    ): SourceThrottleState {
        val failures = state.consecutiveFailures + 1
        val isRateLimited = httpStatusCode == 429 || httpStatusCode == 503
        val reducedConcurrency = if (isRateLimited) {
            MIN_PAGE_CONCURRENCY
        } else {
            (state.concurrency / 2).coerceAtLeast(MIN_PAGE_CONCURRENCY)
        }
        val exponentialDelayMs = (BASE_BACKOFF_MS shl min(failures - 1, 4)).coerceAtMost(MAX_BACKOFF_MS)
        val serverDelayMs = retryAfterSeconds?.coerceIn(1L, 60L)?.times(1_000L)
        val delayMs = maxOf(exponentialDelayMs, serverDelayMs ?: 0L)
        return SourceThrottleState(
            concurrency = reducedConcurrency,
            consecutiveSuccesses = 0,
            consecutiveFailures = failures,
            backoffUntilMs = maxOf(state.backoffUntilMs, nowMs + delayMs),
        )
    }

    /** Parses an HTTP `Retry-After` delta-seconds header value safely. */
    fun parseRetryAfterSeconds(headerValue: String?): Long? {
        val trimmed = headerValue?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        return trimmed.toLongOrNull()?.takeIf { it > 0L }
    }

    /** Remaining backoff wait in milliseconds at [nowMs], or `0` if ready. */
    fun remainingBackoffMs(state: SourceThrottleState, nowMs: Long): Long {
        return (state.backoffUntilMs - nowMs).coerceAtLeast(0L)
    }
}

/**
 * Rolling-window download speed and ETA calculator (thread-safe).
 */
class DownloadSpeedTracker(
    private val windowMs: Long = 5_000L,
) {
    private data class Sample(val timestampMs: Long, val bytes: Long)

    private val lock = Any()
    private val samples = ArrayDeque<Sample>()

    fun recordBytes(bytes: Long, nowMs: Long) {
        if (bytes <= 0L) return
        synchronized(lock) {
            samples.addLast(Sample(nowMs, bytes))
            pruneLocked(nowMs)
        }
    }

    fun reset() {
        synchronized(lock) {
            samples.clear()
        }
    }

    /** Current speed in bytes per second over the active rolling window. */
    fun bytesPerSecond(nowMs: Long): Long {
        synchronized(lock) {
            pruneLocked(nowMs)
            if (samples.isEmpty()) return 0L
            val totalBytes = samples.sumOf { it.bytes }
            val oldest = samples.first().timestampMs
            val elapsedMs = (nowMs - oldest).coerceAtLeast(1_000L)
            return (totalBytes * 1_000L) / elapsedMs
        }
    }

    /** Estimates remaining seconds given [remainingBytes] and current speed, or `null` if unknown. */
    fun estimateEtaSeconds(remainingBytes: Long, nowMs: Long): Long? {
        if (remainingBytes <= 0L) return null
        val speed = bytesPerSecond(nowMs)
        if (speed <= 0L) return null
        return (remainingBytes.toDouble() / speed.toDouble()).roundToLong().coerceAtLeast(1L)
    }

    private fun pruneLocked(nowMs: Long) {
        val cutoff = nowMs - windowMs
        while (samples.isNotEmpty() && samples.first().timestampMs < cutoff) {
            samples.removeFirst()
        }
    }
}

/**
 * Pure anime video quality parser, size estimator, and fallback selector.
 */
object AnimeQualitySelector {

    /** Preference value meaning "always pick the highest available quality". */
    const val QUALITY_AUTO = 0

    private val RESOLUTION_REGEX = Regex("""(?<!\d)(2160|1440|1080|720|540|480|360|240)\s*[pP]?(?!\d)""")

    data class QualityOption(
        val resolution: Int,
        val label: String,
        val estimatedBytes: Long,
        val isExactSize: Boolean,
    )

    data class SelectionResult<T>(
        val chosen: T,
        val resolvedResolution: Int?,
        val usedFallback: Boolean,
    )

    /** Extracts a standard vertical resolution (e.g. 1080, 720, 480, 360) from explicit field or title. */
    fun parseResolution(explicitResolution: Int?, title: String): Int? {
        if (explicitResolution != null && explicitResolution in 144..4320) {
            return normalizeResolution(explicitResolution)
        }
        val match = RESOLUTION_REGEX.find(title) ?: return null
        return match.groupValues[1].toIntOrNull()?.let(::normalizeResolution)
    }

    private fun normalizeResolution(raw: Int): Int = when {
        raw >= 2000 -> 2160
        raw >= 1300 -> 1440
        raw >= 950 -> 1080
        raw >= 640 -> 720
        raw >= 500 -> 540
        raw >= 420 -> 480
        raw >= 300 -> 360
        else -> raw
    }

    /**
     * Estimates a typical ~24-minute anime episode size in bytes when the source
     * does not expose an exact Content-Length or bitrate.
     */
    fun estimateEpisodeSizeBytes(resolution: Int?, bitrateKbps: Int? = null): Long {
        if (bitrateKbps != null && bitrateKbps > 0) {
            // 24 min = 1440 seconds, bits -> bytes
            return (bitrateKbps.toLong() * 1_000L * 1_440L) / 8L
        }
        val mb = when (resolution) {
            2160 -> 1_400L
            1440 -> 950L
            1080 -> 650L
            720 -> 340L
            540 -> 230L
            480 -> 180L
            360 -> 95L
            240 -> 55L
            else -> 300L
        }
        return mb * 1_024L * 1_024L
    }

    /**
     * Builds a deduplicated, descending list of quality options actually present
     * across [candidates].
     */
    fun <T> extractOptions(
        candidates: List<T>,
        resolutionOf: (T) -> Int?,
        titleOf: (T) -> String,
        bitrateOf: (T) -> Int? = { null },
        exactSizeOf: (T) -> Long? = { null },
    ): List<QualityOption> {
        val byResolution = linkedMapOf<Int, QualityOption>()
        for (item in candidates) {
            val res = parseResolution(resolutionOf(item), titleOf(item)) ?: continue
            val exact = exactSizeOf(item)?.takeIf { it > 0L }
            val existing = byResolution[res]
            if (existing == null || (exact != null && !existing.isExactSize)) {
                byResolution[res] = QualityOption(
                    resolution = res,
                    label = "${res}p",
                    estimatedBytes = exact ?: estimateEpisodeSizeBytes(res, bitrateOf(item)),
                    isExactSize = exact != null,
                )
            }
        }
        return byResolution.values.sortedByDescending { it.resolution }
    }

    /**
     * Selects the best video candidate matching [preferredResolution].
     *
     * - When [preferredResolution] == [QUALITY_AUTO], picks the preferred or highest
     *   resolution candidate with `usedFallback = false`.
     * - When an exact resolution match exists, picks it (preferring items marked
     *   `isPreferred = true`) with `usedFallback = false`.
     * - When the requested resolution is missing from this episode, picks the
     *   closest available resolution (preferring the nearest lower quality to avoid
     *   surprising bandwidth spikes, otherwise nearest higher) and returns
     *   `usedFallback = true`.
     */
    fun <T> selectCandidate(
        candidates: List<T>,
        preferredResolution: Int,
        resolutionOf: (T) -> Int?,
        titleOf: (T) -> String,
        isPreferred: (T) -> Boolean = { false },
    ): SelectionResult<T>? {
        if (candidates.isEmpty()) return null
        val annotated = candidates.map { item ->
            Triple(item, parseResolution(resolutionOf(item), titleOf(item)), isPreferred(item))
        }

        if (preferredResolution == QUALITY_AUTO) {
            val best = annotated.firstOrNull { it.third }
                ?: annotated.maxByOrNull { it.second ?: -1 }
                ?: annotated.first()
            return SelectionResult(
                chosen = best.first,
                resolvedResolution = best.second,
                usedFallback = false,
            )
        }

        val exactMatches = annotated.filter { it.second == preferredResolution }
        if (exactMatches.isNotEmpty()) {
            val bestExact = exactMatches.firstOrNull { it.third } ?: exactMatches.first()
            return SelectionResult(
                chosen = bestExact.first,
                resolvedResolution = bestExact.second,
                usedFallback = false,
            )
        }

        val withRes = annotated.filter { it.second != null }
        val fallback = if (withRes.isNotEmpty()) {
            val lower = withRes.filter { (it.second ?: 0) < preferredResolution }
            if (lower.isNotEmpty()) {
                lower.maxByOrNull { it.second ?: 0 }!!
            } else {
                withRes.minByOrNull { it.second ?: Int.MAX_VALUE }!!
            }
        } else {
            annotated.firstOrNull { it.third } ?: annotated.first()
        }

        return SelectionResult(
            chosen = fallback.first,
            resolvedResolution = fallback.second,
            usedFallback = true,
        )
    }
}
