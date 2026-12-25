package tachiyomi.domain.enhance

import java.security.MessageDigest
import kotlin.math.roundToInt

/**
 * One enhancement pass that can run on a reader page.
 *
 * [ENHANCE] is a lightweight on-device cleanup (contrast/sharpness) and needs
 * no downloaded model pack. [COLORIZE] and [UPSCALE] run neural models from
 * the optional model pack, see [EnhanceConfig.needsPack].
 */
enum class EnhanceMode {
    ENHANCE,
    COLORIZE,
    UPSCALE,
}

/**
 * Color grading applied after colorization.
 *
 * [saturation] multiplies the model's raw Lab a-star/b-star chroma. The
 * stock DDColor tiny export over-saturates at scale 1.0 (publisher-tuned
 * chroma is ~0.6), so the presets sit below/at raw output instead of above
 * it: [NATURAL] is the tuned everyday look, [VIVID] is the unscaled model
 * output, and [SOFT] mutes toward pastel. The intensity slider multiplies
 * the preset (see EnhanceManager), so Natural at intensity 1.5 reaches
 * ~1.05 and Vivid at 0.6 lands near the tuned value.
 */
enum class EnhanceStyle(val saturation: Float) {
    NATURAL(0.70f),
    VIVID(1.00f),
    SOFT(0.50f),
}

/**
 * User configuration for page enhancement.
 *
 * [enabled] is the master switch; the three mode flags select which passes
 * run. [intensity] is the blend strength of the result against the original
 * page, clamped by [EnhanceLogic.clampIntensity] to `0.0..1.5` where `1.0`
 * is full strength. [wifiOnly] and [chargingOnly] only constrain when batch
 * work may run; they never change the produced pixels, so they are excluded
 * from cache and registry keys.
 */
data class EnhanceConfig(
    val enabled: Boolean = false,
    val enhance: Boolean = true,
    val colorize: Boolean = false,
    val upscale: Boolean = false,
    val style: EnhanceStyle = EnhanceStyle.NATURAL,
    val intensity: Float = 1.0f,
    val wifiOnly: Boolean = true,
    val chargingOnly: Boolean = false,
) {
    /** True when at least one mode is selected, regardless of [enabled]. */
    val anyMode: Boolean
        get() = enhance || colorize || upscale

    /** True when a selected mode needs the downloaded neural model pack. */
    val needsPack: Boolean
        get() = colorize || upscale

    /** Selected modes in [EnhanceMode] declaration order. */
    val modes: Set<EnhanceMode>
        get() = buildSet {
            if (enhance) add(EnhanceMode.ENHANCE)
            if (colorize) add(EnhanceMode.COLORIZE)
            if (upscale) add(EnhanceMode.UPSCALE)
        }

    /**
     * Pages that may be processed in parallel. Neural passes are heavy
     * (memory and thermals), so they run one page at a time; the lightweight
     * enhance pass may run two.
     */
    val concurrency: Int
        get() = if (colorize || upscale) 1 else 2
}

/**
 * Color statistics sampled from a page, used to decide whether the page is
 * already colored and colorization should be skipped.
 *
 * Sampling contract for whoever computes these values:
 * - [meanSaturation]: mean HSV saturation (`0..1`) over all sampled pixels.
 * - [colorfulFraction]: fraction of sampled pixels that are clearly colored,
 *   i.e. saturation `>= 0.20` and value `>= 0.15`, so near-black ink and
 *   white paper never count as color.
 * - [hueDiversity]: number of the 12 hue buckets (30 degrees each) that hold
 *   at least 2% of the colorful pixels.
 * - [dominantHueFraction]: share of the colorful pixels in the single
 *   largest hue bucket; `0` when there are no colorful pixels.
 * - [sampledPixels]: number of pixels sampled; `0` means "no data".
 */
data class EnhanceColorStats(
    val meanSaturation: Float,
    val colorfulFraction: Float,
    val hueDiversity: Int,
    val dominantHueFraction: Float,
    val sampledPixels: Int,
)

/**
 * One horizontal slice of a tall page.
 *
 * The slice fed to a model is rows `[top, bottom)`, which includes context
 * overlap with its neighbours. Only rows `[coreTop, coreBottom)` are kept
 * when stitching the processed slices back together; the cores of all slices
 * of a page tile the page exactly, with no gaps and no overlap.
 */
data class EnhanceSlice(
    val top: Int,
    val bottom: Int,
    val coreTop: Int,
    val coreBottom: Int,
)

/**
 * Pure decisions for page enhancement: color detection, cache identity,
 * tall-page slicing, and batch estimates. No Android or model dependencies,
 * so every rule here is unit-testable.
 */
object EnhanceLogic {

    /** Maximum chapters accepted in one enhancement batch. */
    const val MAX_BATCH = 50

    /** On-disk cap for cached enhanced pages; evict least recently used. */
    const val CACHE_LIMIT_BYTES = 500L * 1024 * 1024

    /**
     * Pages larger than this many pixels must be downscaled (or skipped)
     * before a neural pass, to bound memory on low-end devices.
     */
    const val MAX_PIXELS = 16_000_000L

    /** Maximum height of one slice fed to a model. */
    const val SLICE_HEIGHT = 3072

    /** Rows shared between consecutive slices as model context. */
    const val SLICE_OVERLAP = 128

    // A page counts as already colored only with a real spread of hues.
    // Sepia and duotone pages can be strongly saturated, but their colorful
    // pixels sit in one or two hue buckets with one dominant hue, so the
    // diversity and dominance gates below reject them and they still get
    // colorized. A mostly black-and-white page with a small colored logo
    // fails the colorful-fraction gate for the same reason.
    // Deliberately protective of official color: a sparse pastel page
    // (mostly white paper, a few percent clearly-colored pixels spread
    // over several hues) must be skipped, because recolorizing official
    // color damages it, while skipping a borderline B&W page only loses
    // an optional effect. Sepia/duotone stay excluded by hue diversity.
    private const val MIN_COLORFUL_FRACTION = 0.03f
    private const val MIN_MEAN_SATURATION = 0.025f
    private const val MIN_HUE_DIVERSITY = 4
    private const val MAX_DOMINANT_HUE_FRACTION = 0.75f

    private const val MAX_INTENSITY = 1.5f
    private const val INTENSITY_BUCKETS_PER_UNIT = 20

    /**
     * True when [stats] describe a genuinely multi-hue colored page, in
     * which case colorization must be skipped. Sepia/duotone (one-hue)
     * pages return false. No sampled pixels also returns false: with no
     * evidence of color, colorizing is the safe default.
     */
    fun isAlreadyColor(stats: EnhanceColorStats): Boolean {
        return stats.sampledPixels > 0 &&
            stats.colorfulFraction >= MIN_COLORFUL_FRACTION &&
            stats.meanSaturation >= MIN_MEAN_SATURATION &&
            stats.hueDiversity >= MIN_HUE_DIVERSITY &&
            stats.dominantHueFraction <= MAX_DOMINANT_HUE_FRACTION
    }

    /**
     * Identity of one processed page image in the cache.
     *
     * Changes with the page content, the selected modes, the style, the
     * intensity bucket, and the model pack version. Deliberately ignores
     * [EnhanceConfig.enabled], [EnhanceConfig.wifiOnly], and
     * [EnhanceConfig.chargingOnly]: toggling those must not invalidate
     * already processed pages. Style and model version are included even
     * when the selected modes do not use them; a redundant cache miss is
     * safe, a stale hit is not.
     */
    fun cacheKey(
        contentHash: String,
        config: EnhanceConfig,
        modelVersion: String?,
        screenWidthBucket: Int = 0,
        modelFileHash: String? = null,
    ): String {
        val fingerprint = configFingerprint(config, modelVersion, screenWidthBucket, modelFileHash)
        return "enh3|${sanitizeKeyPart(contentHash)}|$fingerprint"
    }

    /**
     * Screen-width bucket for cache identity: upscale skip/scale decisions
     * depend on display width, so results processed for one width class
     * must not be served to another. 160px buckets; unknown width is 0.
     */
    fun screenWidthBucket(screenWidth: Int): Int =
        if (screenWidth <= 0) 0 else (screenWidth + 159) / 160

    /** Exact intensity value processing must use for [intensity]'s bucket. */
    fun bucketedIntensity(intensity: Float): Float =
        intensityBucket(intensity).toFloat() / INTENSITY_BUCKETS_PER_UNIT

    /**
     * Pixel cap scaled to the app heap: low-memory devices get a smaller
     * working page so classical/model arrays stay bounded.
     */
    fun maxPixelsForHeap(maxHeapBytes: Long): Long = when {
        maxHeapBytes <= 256L * 1024 * 1024 -> 8_000_000L
        maxHeapBytes <= 512L * 1024 * 1024 -> 12_000_000L
        else -> MAX_PIXELS
    }

    /**
     * Identity of one chapter in the processed-chapters registry: the same
     * configuration fingerprint as [cacheKey], scoped to a manga/chapter
     * pair instead of a single page's content.
     */
    fun registryKey(
        mangaId: Long,
        chapterId: Long,
        config: EnhanceConfig,
        modelVersion: String?,
        screenWidthBucket: Int = 0,
        modelFileHash: String? = null,
    ): String {
        val fingerprint = configFingerprint(config, modelVersion, screenWidthBucket, modelFileHash)
        return "reg2|$mangaId|$chapterId|$fingerprint"
    }

    /**
     * Splits a page of [height] rows into slices of at most [SLICE_HEIGHT]
     * rows. Pages no taller than [SLICE_HEIGHT] return a single slice
     * covering the whole page; non-positive heights return an empty list.
     *
     * Consecutive slices overlap by [SLICE_OVERLAP] rows, and each core
     * boundary sits in the middle of the overlap, so every kept row had
     * context on both sides (except at the page edges) and the cores tile
     * `[0, height)` exactly.
     */
    fun slices(height: Int): List<EnhanceSlice> {
        if (height <= 0) return emptyList()
        if (height <= SLICE_HEIGHT) {
            return listOf(EnhanceSlice(top = 0, bottom = height, coreTop = 0, coreBottom = height))
        }
        val step = SLICE_HEIGHT - SLICE_OVERLAP
        val tops = mutableListOf<Int>()
        var top = 0
        while (true) {
            tops += top
            if (top + SLICE_HEIGHT >= height) break
            top += step
        }
        return tops.mapIndexed { index, sliceTop ->
            val bottom = minOf(sliceTop + SLICE_HEIGHT, height)
            val coreTop = if (index == 0) {
                0
            } else {
                (tops[index - 1] + SLICE_HEIGHT + sliceTop) / 2
            }
            val coreBottom = if (index == tops.lastIndex) {
                height
            } else {
                (bottom + tops[index + 1]) / 2
            }
            EnhanceSlice(top = sliceTop, bottom = bottom, coreTop = coreTop, coreBottom = coreBottom)
        }
    }

    /**
     * Estimated seconds to finish [remainingPages] pages at
     * [averagePageMs] per page spread over [concurrency] workers, rounded
     * up. Returns `0` when nothing remains, and null when there is no
     * measured average yet (callers should show an indeterminate state
     * instead of inventing a number).
     */
    fun etaSeconds(remainingPages: Int, averagePageMs: Long?, concurrency: Int): Long? {
        if (remainingPages <= 0) return 0L
        if (averagePageMs == null || averagePageMs <= 0L) return null
        val workers = concurrency.coerceAtLeast(1).toLong()
        val wallMs = (remainingPages.toLong() * averagePageMs + workers - 1) / workers
        return (wallMs + 999L) / 1000L
    }

    /**
     * Intensity quantized to steps of `0.05`, so small slider movements do
     * not bust the cache. `1.0` maps to bucket `20`; the full clamped range
     * maps to `0..30`.
     */
    fun intensityBucket(intensity: Float): Int {
        return (clampIntensity(intensity) * INTENSITY_BUCKETS_PER_UNIT).roundToInt()
    }

    /**
     * Clamps [value] to the supported intensity range `0.0..1.5`.
     * `NaN` falls back to full strength `1.0`.
     */
    fun clampIntensity(value: Float): Float {
        return if (value.isNaN()) 1.0f else value.coerceIn(0.0f, MAX_INTENSITY)
    }

    /**
     * True when upscaling a page of [pageWidth] pixels would gain nothing
     * on a screen [screenWidth] pixels wide because the page already meets
     * or exceeds the display width. An unknown screen width (`<= 0`) never
     * skips; an invalid page width (`<= 0`) always does.
     */
    fun shouldSkipUpscale(pageWidth: Int, screenWidth: Int): Boolean {
        if (pageWidth <= 0) return true
        if (screenWidth <= 0) return false
        return pageWidth >= screenWidth
    }

    /**
     * Compact Western-digit duration for batch progress, e.g. `45s`,
     * `2m 05s`, `1h 01m`. Seconds are dropped once hours are shown, and
     * negative input is treated as `0s`.
     */
    fun formatEta(seconds: Long): String {
        val total = seconds.coerceAtLeast(0L)
        val hours = total / 3600
        val minutes = (total % 3600) / 60
        val secs = total % 60
        return when {
            hours > 0 && minutes > 0 -> "${hours}h ${minutes.toString().padStart(2, '0')}m"
            hours > 0 -> "${hours}h"
            minutes > 0 && secs > 0 -> "${minutes}m ${secs.toString().padStart(2, '0')}s"
            minutes > 0 -> "${minutes}m"
            else -> "${secs}s"
        }
    }

    private fun configFingerprint(
        config: EnhanceConfig,
        modelVersion: String?,
        screenWidthBucket: Int = 0,
        modelFileHash: String? = null,
    ): String {
        val modes = config.modes.joinToString("+") { it.name }.ifEmpty { "NONE" }
        val model = modelVersion?.let(::sanitizeKeyPart)?.takeIf { it.isNotEmpty() } ?: "none"
        // Model file hash (not just pack version): a re-hosted pack with
        // the same version string but different weights must not serve
        // stale output. The combined hash input (one hash per selected
        // model) is digested whole and only the digest is truncated to
        // 16 hex chars, so hashes differing past char 16 still split.
        val hash = modelFileHash?.trim()?.takeIf { it.isNotEmpty() }?.let { combined ->
            MessageDigest.getInstance("SHA-256")
                .digest(combined.lowercase().toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
                .take(16)
        } ?: "none"
        return "$modes|${config.style.name}|i${intensityBucket(config.intensity)}|$model|w$screenWidthBucket|h$hash"
    }

    /** Keeps key parts free of separators and whitespace; empty becomes `none`. */
    private fun sanitizeKeyPart(value: String): String {
        val sanitized = value.trim()
            .map { if (it.isLetterOrDigit() || it in "._-") it else '_' }
            .joinToString("")
        return sanitized.ifEmpty { "none" }
    }
}
