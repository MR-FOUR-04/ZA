package tachiyomi.domain.enhance

import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test

class EnhanceLogicTest {

    private fun stats(
        meanSaturation: Float,
        colorfulFraction: Float,
        hueDiversity: Int,
        dominantHueFraction: Float,
        sampledPixels: Int = 10_000,
    ) = EnhanceColorStats(
        meanSaturation = meanSaturation,
        colorfulFraction = colorfulFraction,
        hueDiversity = hueDiversity,
        dominantHueFraction = dominantHueFraction,
        sampledPixels = sampledPixels,
    )

    @Test
    fun `multi-hue color pages are already color`() {
        // Vivid full-color page.
        EnhanceLogic.isAlreadyColor(stats(0.32f, 0.45f, 8, 0.28f)) shouldBe true
        // Pastel page with a lot of white paper: low means, still real color.
        EnhanceLogic.isAlreadyColor(stats(0.09f, 0.18f, 5, 0.40f)) shouldBe true
        // Warm sunset page: one hue family leads, others are present.
        EnhanceLogic.isAlreadyColor(stats(0.30f, 0.50f, 5, 0.72f)) shouldBe true
        // Sparse pastel official color on mostly white paper: protected.
        EnhanceLogic.isAlreadyColor(stats(0.03f, 0.035f, 4, 0.45f)) shouldBe true
    }

    @Test
    fun `sepia and duotone pages are not already color`() {
        // Sepia: strongly saturated, but a single brown hue.
        EnhanceLogic.isAlreadyColor(stats(0.28f, 0.62f, 1, 0.97f)) shouldBe false
        // Sepia with paper tint spreading into a neighbouring bucket.
        EnhanceLogic.isAlreadyColor(stats(0.25f, 0.55f, 2, 0.71f)) shouldBe false
        // Duotone (e.g. blue ink on cream): two hues only.
        EnhanceLogic.isAlreadyColor(stats(0.22f, 0.50f, 2, 0.62f)) shouldBe false
        // Diverse on paper, but one hue still swamps everything else:
        // dominant-hue guard is strict (sepia with tint spill stays out).
        EnhanceLogic.isAlreadyColor(stats(0.30f, 0.50f, 4, 0.93f)) shouldBe false
        EnhanceLogic.isAlreadyColor(stats(0.30f, 0.50f, 6, 0.82f)) shouldBe false
        // Three buckets is not enough hue diversity either.
        EnhanceLogic.isAlreadyColor(stats(0.28f, 0.55f, 3, 0.60f)) shouldBe false
    }

    @Test
    fun `grayscale, tiny color accents and empty samples are not already color`() {
        EnhanceLogic.isAlreadyColor(stats(0.01f, 0.00f, 0, 0.00f)) shouldBe false
        // Black-and-white page with a small colored logo or credit.
        EnhanceLogic.isAlreadyColor(stats(0.02f, 0.01f, 4, 0.30f)) shouldBe false
        // No data sampled: never claim the page is colored.
        EnhanceLogic.isAlreadyColor(stats(0.32f, 0.45f, 8, 0.28f, sampledPixels = 0)) shouldBe false
    }

    @Test
    fun `config derived properties follow the selected modes`() {
        val enhanceOnly = EnhanceConfig()
        enhanceOnly.anyMode shouldBe true
        enhanceOnly.needsPack shouldBe false
        enhanceOnly.modes shouldBe setOf(EnhanceMode.ENHANCE)
        enhanceOnly.concurrency shouldBe 2

        val neural = EnhanceConfig(colorize = true, upscale = true)
        neural.needsPack shouldBe true
        neural.modes shouldBe setOf(EnhanceMode.ENHANCE, EnhanceMode.COLORIZE, EnhanceMode.UPSCALE)
        neural.concurrency shouldBe 1

        val none = EnhanceConfig(enhance = false)
        none.anyMode shouldBe false
        none.needsPack shouldBe false
        none.modes shouldBe emptySet()
        none.concurrency shouldBe 2
    }

    @Test
    fun `cache key changes with model, intensity and mode but not scheduling flags`() {
        val base = EnhanceConfig(enabled = true, colorize = true)
        val key = EnhanceLogic.cacheKey("abc123", base, "pack-v1")

        EnhanceLogic.cacheKey("abc123", base, "pack-v2") shouldNotBe key
        EnhanceLogic.cacheKey("abc123", base, null) shouldNotBe key
        EnhanceLogic.cacheKey("abc123", base.copy(intensity = 0.5f), "pack-v1") shouldNotBe key
        EnhanceLogic.cacheKey("abc123", base.copy(upscale = true), "pack-v1") shouldNotBe key
        EnhanceLogic.cacheKey("abc123", base.copy(colorize = false), "pack-v1") shouldNotBe key
        EnhanceLogic.cacheKey("abc123", base.copy(style = EnhanceStyle.VIVID), "pack-v1") shouldNotBe key
        EnhanceLogic.cacheKey("def456", base, "pack-v1") shouldNotBe key

        // Master switch and scheduling constraints do not change pixels.
        EnhanceLogic.cacheKey("abc123", base.copy(enabled = false), "pack-v1") shouldBe key
        EnhanceLogic.cacheKey("abc123", base.copy(wifiOnly = false), "pack-v1") shouldBe key
        EnhanceLogic.cacheKey("abc123", base.copy(chargingOnly = true), "pack-v1") shouldBe key
        // Slider jitter inside one intensity bucket keeps the same key.
        EnhanceLogic.cacheKey("abc123", base.copy(intensity = 1.02f), "pack-v1") shouldBe key

        // Screen-width bucket and exact model file hash are identity.
        EnhanceLogic.cacheKey("abc123", base, "pack-v1", screenWidthBucket = 7) shouldNotBe key
        EnhanceLogic.cacheKey(
            "abc123",
            base,
            "pack-v1",
            modelFileHash = "0123456789abcdef00",
        ) shouldNotBe key
        // The combined model hash is digested whole: hashes that only
        // differ past char 16 must still produce different keys.
        EnhanceLogic.cacheKey(
            "abc123",
            base,
            "pack-v1",
            modelFileHash = "0123456789abcdef99",
        ) shouldNotBe EnhanceLogic.cacheKey(
            "abc123",
            base,
            "pack-v1",
            modelFileHash = "0123456789abcdef00",
        )
        // Same combined input (two model hashes) is stable.
        EnhanceLogic.cacheKey(
            "abc123",
            base,
            "pack-v1",
            modelFileHash = "aaaa+bbbb",
        ) shouldBe EnhanceLogic.cacheKey(
            "abc123",
            base,
            "pack-v1",
            modelFileHash = "aaaa+bbbb",
        )
    }

    @Test
    fun `screen bucket, bucketed intensity and heap pixel cap`() {
        EnhanceLogic.screenWidthBucket(0) shouldBe 0
        EnhanceLogic.screenWidthBucket(1080) shouldBe 7
        EnhanceLogic.screenWidthBucket(1120) shouldBe 7
        EnhanceLogic.screenWidthBucket(1121) shouldBe 8

        // Processing uses the exact bucket value the key encodes.
        EnhanceLogic.bucketedIntensity(1.02f) shouldBe 1.0f
        EnhanceLogic.bucketedIntensity(1.04f) shouldBe 1.05f
        EnhanceLogic.bucketedIntensity(Float.NaN) shouldBe 1.0f

        EnhanceLogic.maxPixelsForHeap(128L * 1024 * 1024) shouldBe 8_000_000L
        EnhanceLogic.maxPixelsForHeap(384L * 1024 * 1024) shouldBe 12_000_000L
        EnhanceLogic.maxPixelsForHeap(1024L * 1024 * 1024) shouldBe EnhanceLogic.MAX_PIXELS
    }

    @Test
    fun `registry key is scoped to manga and chapter with the same fingerprint rules`() {
        val config = EnhanceConfig(enabled = true, colorize = true)
        val key = EnhanceLogic.registryKey(mangaId = 7L, chapterId = 42L, config, "pack-v1")

        EnhanceLogic.registryKey(8L, 42L, config, "pack-v1") shouldNotBe key
        EnhanceLogic.registryKey(7L, 43L, config, "pack-v1") shouldNotBe key
        EnhanceLogic.registryKey(7L, 42L, config, "pack-v2") shouldNotBe key
        EnhanceLogic.registryKey(7L, 42L, config.copy(intensity = 0.5f), "pack-v1") shouldNotBe key
        EnhanceLogic.registryKey(7L, 42L, config.copy(upscale = true), "pack-v1") shouldNotBe key

        EnhanceLogic.registryKey(7L, 42L, config.copy(enabled = false), "pack-v1") shouldBe key
        EnhanceLogic.registryKey(7L, 42L, config.copy(wifiOnly = false), "pack-v1") shouldBe key
        EnhanceLogic.registryKey(7L, 42L, config.copy(chargingOnly = true), "pack-v1") shouldBe key
    }

    @Test
    fun `short pages are a single slice and invalid heights are empty`() {
        EnhanceLogic.slices(0) shouldBe emptyList()
        EnhanceLogic.slices(-100) shouldBe emptyList()
        EnhanceLogic.slices(1200) shouldBe listOf(
            EnhanceSlice(top = 0, bottom = 1200, coreTop = 0, coreBottom = 1200),
        )
        EnhanceLogic.slices(EnhanceLogic.SLICE_HEIGHT) shouldBe listOf(
            EnhanceSlice(
                top = 0,
                bottom = EnhanceLogic.SLICE_HEIGHT,
                coreTop = 0,
                coreBottom = EnhanceLogic.SLICE_HEIGHT,
            ),
        )
    }

    @Test
    fun `tall pages slice with overlap and cores tile the page exactly`() {
        val height = 10_000
        val slices = EnhanceLogic.slices(height)

        slices.size shouldBe 4
        slices.first().top shouldBe 0
        slices.first().coreTop shouldBe 0
        slices.last().bottom shouldBe height
        slices.last().coreBottom shouldBe height
        slices.forEach { slice ->
            (slice.bottom - slice.top <= EnhanceLogic.SLICE_HEIGHT) shouldBe true
            (slice.coreTop >= slice.top && slice.coreBottom <= slice.bottom) shouldBe true
        }
        slices.zipWithNext().forEach { (previous, next) ->
            // Consecutive slices share exactly the context overlap...
            (previous.bottom - next.top) shouldBe EnhanceLogic.SLICE_OVERLAP
            // ...and their cores meet with no gap and no double-kept rows.
            next.coreTop shouldBe previous.coreBottom
        }
        slices.sumOf { it.coreBottom - it.coreTop } shouldBe height
    }

    @Test
    fun `page just over one slice gets a short final slice`() {
        val slices = EnhanceLogic.slices(EnhanceLogic.SLICE_HEIGHT + 1)
        slices.size shouldBe 2
        slices.last().bottom shouldBe EnhanceLogic.SLICE_HEIGHT + 1
        slices.last().coreBottom shouldBe EnhanceLogic.SLICE_HEIGHT + 1
        slices[1].coreTop shouldBe slices[0].coreBottom
    }

    @Test
    fun `eta needs a measured average and scales with concurrency`() {
        EnhanceLogic.etaSeconds(remainingPages = 10, averagePageMs = null, concurrency = 2) shouldBe null
        EnhanceLogic.etaSeconds(remainingPages = 10, averagePageMs = 0L, concurrency = 2) shouldBe null
        EnhanceLogic.etaSeconds(remainingPages = 0, averagePageMs = null, concurrency = 2) shouldBe 0L
        EnhanceLogic.etaSeconds(remainingPages = 10, averagePageMs = 2_000L, concurrency = 2) shouldBe 10L
        EnhanceLogic.etaSeconds(remainingPages = 10, averagePageMs = 2_000L, concurrency = 1) shouldBe 20L
        // Partial seconds round up, never down to a too-optimistic ETA.
        EnhanceLogic.etaSeconds(remainingPages = 3, averagePageMs = 1_500L, concurrency = 1) shouldBe 5L
        // A bogus concurrency is treated as one worker, not a crash or zero.
        EnhanceLogic.etaSeconds(remainingPages = 4, averagePageMs = 1_000L, concurrency = 0) shouldBe 4L
    }

    @Test
    fun `intensity is clamped and bucketed in steps of 0_05`() {
        EnhanceLogic.clampIntensity(1.0f) shouldBe 1.0f
        EnhanceLogic.clampIntensity(0.0f) shouldBe 0.0f
        EnhanceLogic.clampIntensity(-0.5f) shouldBe 0.0f
        EnhanceLogic.clampIntensity(9.0f) shouldBe 1.5f
        EnhanceLogic.clampIntensity(Float.NaN) shouldBe 1.0f

        EnhanceLogic.intensityBucket(0.0f) shouldBe 0
        EnhanceLogic.intensityBucket(0.5f) shouldBe 10
        EnhanceLogic.intensityBucket(1.0f) shouldBe 20
        EnhanceLogic.intensityBucket(1.02f) shouldBe 20
        EnhanceLogic.intensityBucket(1.04f) shouldBe 21
        EnhanceLogic.intensityBucket(1.5f) shouldBe 30
        EnhanceLogic.intensityBucket(9.0f) shouldBe 30
        EnhanceLogic.intensityBucket(Float.NaN) shouldBe 20
    }

    @Test
    fun `upscale is skipped only when the page already meets the screen width`() {
        EnhanceLogic.shouldSkipUpscale(pageWidth = 800, screenWidth = 1080) shouldBe false
        EnhanceLogic.shouldSkipUpscale(pageWidth = 1079, screenWidth = 1080) shouldBe false
        EnhanceLogic.shouldSkipUpscale(pageWidth = 1080, screenWidth = 1080) shouldBe true
        EnhanceLogic.shouldSkipUpscale(pageWidth = 1600, screenWidth = 1080) shouldBe true
        // Unknown screen width must not silently disable the feature.
        EnhanceLogic.shouldSkipUpscale(pageWidth = 800, screenWidth = 0) shouldBe false
        EnhanceLogic.shouldSkipUpscale(pageWidth = 0, screenWidth = 1080) shouldBe true
    }

    @Test
    fun `eta formatting uses compact western digits`() {
        EnhanceLogic.formatEta(-5L) shouldBe "0s"
        EnhanceLogic.formatEta(0L) shouldBe "0s"
        EnhanceLogic.formatEta(45L) shouldBe "45s"
        EnhanceLogic.formatEta(60L) shouldBe "1m"
        EnhanceLogic.formatEta(125L) shouldBe "2m 05s"
        EnhanceLogic.formatEta(3600L) shouldBe "1h"
        EnhanceLogic.formatEta(3660L) shouldBe "1h 01m"
        EnhanceLogic.formatEta(7325L) shouldBe "2h 02m"
    }
}
