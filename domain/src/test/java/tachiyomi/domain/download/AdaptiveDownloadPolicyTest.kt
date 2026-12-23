package tachiyomi.domain.download

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class AdaptiveDownloadPolicyTest {

    @Test
    fun `throttle reduces concurrency immediately on 429 and honors Retry-After`() {
        val initial = AdaptiveDownloadPolicy.SourceThrottleState()
        initial.concurrency shouldBe AdaptiveDownloadPolicy.DEFAULT_PAGE_CONCURRENCY

        val throttled = AdaptiveDownloadPolicy.onFailure(
            state = initial,
            httpStatusCode = 429,
            retryAfterSeconds = 12L,
            nowMs = 1_000L,
        )
        throttled.concurrency shouldBe AdaptiveDownloadPolicy.MIN_PAGE_CONCURRENCY
        AdaptiveDownloadPolicy.remainingBackoffMs(throttled, nowMs = 1_000L) shouldBe 12_000L
        AdaptiveDownloadPolicy.remainingBackoffMs(throttled, nowMs = 14_000L) shouldBe 0L
    }

    @Test
    fun `healthy successes gradually recover concurrency up to max`() {
        var state = AdaptiveDownloadPolicy.SourceThrottleState(concurrency = 2)
        repeat(AdaptiveDownloadPolicy.SUCCESSES_TO_RECOVER) {
            state = AdaptiveDownloadPolicy.onSuccess(state)
        }
        state.concurrency shouldBe 3

        repeat(AdaptiveDownloadPolicy.SUCCESSES_TO_RECOVER * 10) {
            state = AdaptiveDownloadPolicy.onSuccess(state)
        }
        state.concurrency shouldBe AdaptiveDownloadPolicy.MAX_PAGE_CONCURRENCY
    }

    @Test
    fun `speed tracker computes rolling speed and ETA`() {
        val tracker = DownloadSpeedTracker(windowMs = 5_000L)
        tracker.recordBytes(1_000_000L, nowMs = 10_000L)
        tracker.recordBytes(1_000_000L, nowMs = 12_000L)

        // 2 MB over 2 seconds = 1 MB/s
        tracker.bytesPerSecond(nowMs = 12_000L) shouldBe 1_000_000L
        tracker.estimateEtaSeconds(remainingBytes = 5_000_000L, nowMs = 12_000L) shouldBe 5L
    }

    @Test
    fun `anime quality selector matches exact quality and gracefully falls back when missing`() {
        val streams = listOf(
            "Mirror A - 1080p",
            "Mirror B - 720p",
            "Mirror C - 480p",
            "Mirror D - 360p",
        )

        val exact = AnimeQualitySelector.selectCandidate(
            candidates = streams,
            preferredResolution = 720,
            resolutionOf = { null },
            titleOf = { it },
        )!!
        exact.chosen shouldBe "Mirror B - 720p"
        exact.resolvedResolution shouldBe 720
        exact.usedFallback shouldBe false

        val fallbackLower = AnimeQualitySelector.selectCandidate(
            candidates = listOf("Mirror A - 1080p", "Mirror C - 480p"),
            preferredResolution = 720,
            resolutionOf = { null },
            titleOf = { it },
        )!!
        fallbackLower.chosen shouldBe "Mirror C - 480p"
        fallbackLower.resolvedResolution shouldBe 480
        fallbackLower.usedFallback shouldBe true

        val fallbackHigher = AnimeQualitySelector.selectCandidate(
            candidates = listOf("Mirror A - 1080p", "Mirror B - 720p"),
            preferredResolution = 480,
            resolutionOf = { null },
            titleOf = { it },
        )!!
        fallbackHigher.chosen shouldBe "Mirror B - 720p"
        fallbackHigher.resolvedResolution shouldBe 720
        fallbackHigher.usedFallback shouldBe true
    }

    @Test
    fun `extractOptions deduplicates and sorts descending`() {
        val options = AnimeQualitySelector.extractOptions(
            candidates = listOf("Server 1 - 720p", "Server 2 - 1080p", "Server 3 - 720p", "Server 4 - 360p"),
            resolutionOf = { null },
            titleOf = { it },
        )
        options.map { it.resolution } shouldBe listOf(1080, 720, 360)
    }
}
