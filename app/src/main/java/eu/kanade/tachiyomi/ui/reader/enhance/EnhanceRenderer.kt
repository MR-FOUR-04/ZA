package eu.kanade.tachiyomi.ui.reader.enhance

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.media.ExifInterface
import tachiyomi.domain.enhance.EnhanceColorStats
import tachiyomi.domain.enhance.EnhanceLogic
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.math.cbrt
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Decode failure carrying the [EnhanceFailure] the manager should report. */
class EnhanceDecodeException(val failure: EnhanceFailure) : Exception(failure.name)

/**
 * Classical (non-ML) page processing: capped decode, color analysis, the
 * ENHANCE pipeline (white-point / de-yellow, light denoise, CLAHE-like local
 * contrast, ink gamma, unsharp mask), JPEG encoding, and the CIE Lab (D65)
 * conversions used to marry the original lightness with model chroma.
 *
 * Everything here is blocking CPU work on full-resolution pixel arrays; call
 * off the main thread. Alpha is preserved through the classical pipeline and
 * composited over white only at JPEG encode time.
 */
object EnhanceRenderer {

    const val JPEG_QUALITY = 90

    // -- decode / encode ------------------------------------------------------

    /** Bounds-only validity check for cached bytes (corrupt-cache eviction). */
    fun isDecodableImage(bytes: ByteArray): Boolean {
        if (bytes.isEmpty()) return false
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        return bounds.outWidth > 0 && bounds.outHeight > 0
    }

    /**
     * Decodes [bytes] capped at [maxPixelsCap] pixels (device-scaled, see
     * [EnhanceLogic.maxPixelsForHeap]): bounds first, power-of-two
     * subsample, exact scale for the remainder, EXIF orientation baked in.
     * Throws [EnhanceDecodeException] DECODE_FAILED / TOO_LARGE.
     */
    fun decode(bytes: ByteArray, maxPixelsCap: Long = EnhanceLogic.MAX_PIXELS): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val width = bounds.outWidth
        val height = bounds.outHeight
        if (width <= 0 || height <= 0) {
            throw EnhanceDecodeException(EnhanceFailure.DECODE_FAILED)
        }
        val maxPixels = maxPixelsCap.coerceAtLeast(1_000_000L)
        // Subsample close to the cap (within 25% over): the exact cap is
        // then applied by one scale, so the transient peak is roughly
        // decoded(<=1.25x cap) + scaled(cap), never a multi-hundred-MB
        // intermediate. Extreme-aspect pages also obey a per-dimension
        // cap, so a 100x1,000,000 strip cannot slip under the pixel cap
        // with a dimension no downstream array/texture path tolerates.
        var sampleSize = 1
        while ((width / sampleSize).toLong() * (height / sampleSize) > maxPixels * 5 / 4 ||
            width / sampleSize > MAX_DIMENSION ||
            height / sampleSize > MAX_DIMENSION
        ) {
            sampleSize *= 2
            if (sampleSize > 64) throw EnhanceDecodeException(EnhanceFailure.TOO_LARGE)
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            ?: throw EnhanceDecodeException(EnhanceFailure.DECODE_FAILED)
        // One exact scale first (subsampling lands on powers of two),
        // then at most one config copy and one EXIF copy, each at the
        // capped size — never stacked full-size copies of the transient.
        var argb = decoded
        val pixels = argb.width.toLong() * argb.height
        if (pixels > maxPixels || argb.width > MAX_DIMENSION || argb.height > MAX_DIMENSION) {
            // Decoder rounding can land a hair over either cap; one scale
            // enforces both pixel and per-dimension caps exactly.
            val scale = min(
                sqrt(maxPixels.toDouble() / pixels.toDouble()),
                MAX_DIMENSION.toDouble() / max(argb.width, argb.height),
            ).coerceAtMost(1.0)
            val targetWidth = max(1, (argb.width * scale).toInt())
            val targetHeight = max(1, (argb.height * scale).toInt())
            val scaled = Bitmap.createScaledBitmap(argb, targetWidth, targetHeight, true)
            if (scaled !== argb) argb.recycle()
            argb = scaled
        }
        if (argb.config != Bitmap.Config.ARGB_8888) {
            val copy = argb.copy(Bitmap.Config.ARGB_8888, false)
                ?: throw EnhanceDecodeException(EnhanceFailure.DECODE_FAILED)
            if (copy !== argb) argb.recycle()
            argb = copy
        }
        // EXIF orientation: camera/scan pages may store rotation only in
        // metadata; processing (and JPEG re-encode, which drops EXIF)
        // must bake it in or the page comes back sideways.
        val oriented = applyExifOrientation(argb, bytes)
        if (oriented !== argb) argb.recycle()
        return oriented
    }

    private fun applyExifOrientation(bitmap: Bitmap, bytes: ByteArray): Bitmap {
        val orientation = runCatching {
            ExifInterface(ByteArrayInputStream(bytes)).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)

            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)

            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)

            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)

            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)

            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }

            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }

            else -> return bitmap
        }
        return runCatching {
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        }.getOrDefault(bitmap)
    }

    /** Encodes as JPEG (quality [JPEG_QUALITY]); transparency flattens onto white paper. */
    fun encodeJpeg(bitmap: Bitmap): ByteArray {
        val source = if (bitmap.hasAlpha()) {
            val flattened = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
            Canvas(flattened).apply {
                drawColor(Color.WHITE)
                drawBitmap(bitmap, 0f, 0f, null)
            }
            flattened
        } else {
            bitmap
        }
        val out = ByteArrayOutputStream()
        val encoded = try {
            source.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
        } finally {
            if (source !== bitmap) source.recycle()
        }
        // compress() reports failure by return value, not exception: an
        // unchecked empty/truncated result must never reach cache or
        // offline files as a "processed" page.
        val bytes = out.toByteArray()
        if (!encoded || bytes.isEmpty()) {
            throw IllegalStateException("JPEG encode failed")
        }
        return bytes
    }

    // -- color analysis --------------------------------------------------------

    /**
     * Samples up to ~60k opaque pixels and summarizes HSV saturation/hue,
     * following the [EnhanceColorStats] sampling contract: colorful means
     * saturation >= 0.20 and value >= 0.15, and hue diversity counts the
     * 12 hue buckets holding at least 2% of the colorful pixels. Feed the
     * result to [EnhanceLogic.isAlreadyColor].
     */
    fun colorStats(bitmap: Bitmap): EnhanceColorStats {
        val width = bitmap.width
        val height = bitmap.height
        val total = width.toLong() * height
        val stride = max(1, ceil(sqrt(total / TARGET_SAMPLES.toDouble())).toInt())
        val row = IntArray(width)
        var sampled = 0
        var saturationSum = 0.0
        var colorful = 0
        val hueBuckets = IntArray(HUE_BUCKETS)
        var y = 0
        while (y < height) {
            bitmap.getPixels(row, 0, width, 0, y, width, 1)
            var x = 0
            while (x < width) {
                val pixel = row[x]
                if ((pixel ushr 24) >= 128) {
                    val r = (pixel shr 16) and 0xFF
                    val g = (pixel shr 8) and 0xFF
                    val b = pixel and 0xFF
                    val maxC = max(r, max(g, b))
                    val minC = min(r, min(g, b))
                    val saturation = if (maxC == 0) 0f else (maxC - minC).toFloat() / maxC
                    saturationSum += saturation
                    sampled++
                    if (saturation >= COLORFUL_SATURATION && maxC >= COLORFUL_MIN_VALUE) {
                        colorful++
                        hueBuckets[hueBucket(r, g, b, maxC, minC)]++
                    }
                }
                x += stride
            }
            y += stride
        }
        if (sampled == 0) {
            return EnhanceColorStats(
                meanSaturation = 0f,
                colorfulFraction = 0f,
                hueDiversity = 0,
                dominantHueFraction = 0f,
                sampledPixels = 0,
            )
        }
        val activeBuckets = if (colorful == 0) {
            0
        } else {
            hueBuckets.count { it * 50 >= colorful } // at least 2% of colorful pixels
        }
        return EnhanceColorStats(
            meanSaturation = (saturationSum / sampled).toFloat(),
            colorfulFraction = colorful.toFloat() / sampled,
            hueDiversity = activeBuckets,
            dominantHueFraction = if (colorful == 0) 0f else (hueBuckets.maxOrNull() ?: 0).toFloat() / colorful,
            sampledPixels = sampled,
        )
    }

    private fun hueBucket(r: Int, g: Int, b: Int, maxC: Int, minC: Int): Int {
        val delta = (maxC - minC).toFloat()
        if (delta == 0f) return 0
        val hue = when (maxC) {
            r -> 60f * (((g - b) / delta) % 6f)
            g -> 60f * ((b - r) / delta + 2f)
            else -> 60f * ((r - g) / delta + 4f)
        }
        val normalized = if (hue < 0f) hue + 360f else hue
        return min(HUE_BUCKETS - 1, (normalized / (360f / HUE_BUCKETS)).toInt())
    }

    // -- classical enhance ------------------------------------------------------

    /**
     * ENHANCE pipeline at [intensity] (domain range 0..1.5, 1.0 = full
     * strength, already clamped): white-point
     * normalization with de-yellow, luminance denoise on flat areas, CLAHE-like
     * local contrast, ink gamma, and an unsharp mask. Returns a new bitmap;
     * the input is left untouched.
     */
    fun enhance(bitmap: Bitmap, intensity: Float): Bitmap {
        val strength = intensity.coerceIn(0f, 1.5f)
        val width = bitmap.width
        val height = bitmap.height
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        if (strength <= 0f) {
            Canvas(out).drawBitmap(bitmap, 0f, 0f, null)
            return out
        }
        // Strip processing: full-page IntArray + gray + blur planes at the
        // 16MP cap would allocate ~192MB of Java arrays. Global statistics
        // (white point, CLAHE tile LUTs) are gathered streaming row by
        // row; pixels are then processed in horizontal strips with a halo
        // covering denoise (r=1) feeding unsharp (r=2), so strip results
        // match a full-page pass at the seams.
        val whiteLuts = whiteBalanceLuts(bitmap, strength)
        val contrast = contrastLuts(bitmap)
        val stripRows = stripRowsFor(width)
        var coreTop = 0
        while (coreTop < height) {
            val coreBottom = min(height, coreTop + stripRows)
            val top = max(0, coreTop - STRIP_HALO)
            val bottom = min(height, coreBottom + STRIP_HALO)
            val stripHeight = bottom - top
            val pixels = IntArray(width * stripHeight)
            bitmap.getPixels(pixels, 0, width, 0, top, width, stripHeight)
            if (whiteLuts != null) {
                applyChannelLuts(pixels, whiteLuts[0], whiteLuts[1], whiteLuts[2])
            }
            denoise(pixels, width, stripHeight, strength)
            if (contrast != null) {
                applyLocalContrast(pixels, width, top, height, contrast, strength)
            }
            inkGamma(pixels, strength)
            unsharp(pixels, width, stripHeight, strength)
            out.setPixels(
                pixels,
                (coreTop - top) * width,
                width,
                0,
                coreTop,
                width,
                coreBottom - coreTop,
            )
            coreTop = coreBottom
        }
        return out
    }

    /** Rows per strip so strip arrays stay near [STRIP_MAX_PIXELS]. */
    private fun stripRowsFor(width: Int): Int =
        max(32, STRIP_MAX_PIXELS / max(1, width))

    /**
     * White-point gains from bright, near-neutral pixels (paper), gathered
     * streaming. Null when there is no usable paper reference.
     */
    private fun whiteBalanceLuts(bitmap: Bitmap, strength: Float): Array<IntArray>? {
        val width = bitmap.width
        val row = IntArray(width)
        var sumR = 0L
        var sumG = 0L
        var sumB = 0L
        var count = 0L
        for (y in 0 until bitmap.height) {
            bitmap.getPixels(row, 0, width, 0, y, width, 1)
            for (pixel in row) {
                if ((pixel ushr 24) < 128) continue
                val r = (pixel shr 16) and 0xFF
                val g = (pixel shr 8) and 0xFF
                val b = pixel and 0xFF
                val maxC = max(r, max(g, b))
                val minC = min(r, min(g, b))
                if (minC >= 150 && maxC - minC <= 70) {
                    sumR += r
                    sumG += g
                    sumB += b
                    count++
                }
            }
        }
        if (count < 64) return null
        val meanR = sumR.toDouble() / count
        val meanG = sumG.toDouble() / count
        val meanB = sumB.toDouble() / count
        val target = max(meanR, max(meanG, meanB))
        if (target <= 0.0) return null
        // Gains capped so a genuinely tinted page is corrected, not bleached.
        // A yellow cast (low blue) gets the largest allowed lift: de-yellow.
        fun gain(mean: Double): Double {
            val raw = (target / mean).coerceIn(0.85, 1.25)
            return (1.0 + (raw - 1.0) * strength).coerceIn(0.8, 1.35)
        }
        return arrayOf(channelLut(gain(meanR)), channelLut(gain(meanG)), channelLut(gain(meanB)))
    }

    /** Pulls flat areas toward their local mean; edges (ink lines) are left alone. */
    private fun denoise(pixels: IntArray, width: Int, height: Int, strength: Float) {
        val gray = grayOf(pixels)
        val blurred = boxBlur(gray, width, height, radius = 1)
        val blend = min(0.6f, 0.35f * strength)
        for (i in pixels.indices) {
            val diff = blurred[i] - gray[i]
            if (abs(diff) in 1..12) {
                pixels[i] = addDelta(pixels[i], (diff * blend).roundToInt())
            }
        }
    }

    /**
     * CLAHE approximation: per-tile clipped luminance histograms, mappings
     * bilinearly interpolated between tile centers to avoid tile seams. The
     * mapping is blended with identity and its shift capped, so screentone
     * and paper texture are not blown out.
     */
    private class ContrastLuts(val cols: Int, val rows: Int, val luts: Array<IntArray>)

    /**
     * CLAHE tile LUTs from clipped per-tile luminance histograms, gathered
     * streaming row by row from the original page.
     */
    private fun contrastLuts(bitmap: Bitmap): ContrastLuts? {
        val width = bitmap.width
        val height = bitmap.height
        if (width < 16 || height < 16) return null
        val cols = min((width / TILE_TARGET_PX).coerceIn(2, 8), width)
        val rows = min((height / TILE_TARGET_PX).coerceIn(2, 8), height)
        val histograms = Array(rows * cols) { IntArray(256) }
        val row = IntArray(width)
        for (y in 0 until height) {
            bitmap.getPixels(row, 0, width, 0, y, width, 1)
            val tileY = min(rows - 1, y * rows / height)
            for (x in 0 until width) {
                val tileX = min(cols - 1, x * cols / width)
                val pixel = row[x]
                val gray = (
                    ((pixel shr 16) and 0xFF) * 299 +
                        ((pixel shr 8) and 0xFF) * 587 +
                        (pixel and 0xFF) * 114 + 500
                    ) / 1000
                histograms[tileY * cols + tileX][gray]++
            }
        }
        val luts = Array(rows * cols) { IntArray(256) }
        for (tileY in 0 until rows) {
            val y0 = tileY * height / rows
            val y1 = (tileY + 1) * height / rows
            for (tileX in 0 until cols) {
                val x0 = tileX * width / cols
                val x1 = (tileX + 1) * width / cols
                val histogram = histograms[tileY * cols + tileX]
                val tilePixels = max(1, (x1 - x0) * (y1 - y0))
                val clip = max(1, tilePixels * CLIP_FACTOR_NUM / (256 * CLIP_FACTOR_DEN))
                var excess = 0
                for (i in 0..255) {
                    if (histogram[i] > clip) {
                        excess += histogram[i] - clip
                        histogram[i] = clip
                    }
                }
                val redistribute = excess / 256
                var cdf = 0
                val lut = luts[tileY * cols + tileX]
                for (i in 0..255) {
                    cdf += histogram[i] + redistribute
                    lut[i] = (cdf * 255 / tilePixels).coerceIn(0, 255)
                }
            }
        }
        return ContrastLuts(cols, rows, luts)
    }

    /**
     * Applies CLAHE mappings to one strip whose first row is global row
     * [stripTop] of a [fullHeight]-row page; tile interpolation weights use
     * global coordinates so strips agree at seams. Mapping is blended with
     * identity and shift-capped (screentone/paper protection).
     */
    private fun applyLocalContrast(
        pixels: IntArray,
        width: Int,
        stripTop: Int,
        fullHeight: Int,
        contrast: ContrastLuts,
        strength: Float,
    ) {
        val cols = contrast.cols
        val rows = contrast.rows
        val luts = contrast.luts
        val stripHeight = pixels.size / width
        val blend = min(0.9f, 0.55f * strength)
        val maxShift = (36f * strength).roundToInt().coerceAtLeast(1)
        val colTiles = IntArray(width)
        val colWeights = FloatArray(width)
        for (x in 0 until width) {
            val pos = (x + 0.5f) * cols / width - 0.5f
            val base = pos.toInt().coerceIn(0, cols - 1)
            colTiles[x] = base
            colWeights[x] = if (base >= cols - 1) 0f else (pos - base).coerceIn(0f, 1f)
        }
        for (localY in 0 until stripHeight) {
            val y = stripTop + localY
            val pos = (y + 0.5f) * rows / fullHeight - 0.5f
            val ty = pos.toInt().coerceIn(0, rows - 1)
            val wy = if (ty >= rows - 1) 0f else (pos - ty).coerceIn(0f, 1f)
            val tyNext = min(rows - 1, ty + 1)
            val rowOffset = localY * width
            for (x in 0 until width) {
                val tx = colTiles[x]
                val wx = colWeights[x]
                val txNext = min(cols - 1, tx + 1)
                val pixel = pixels[rowOffset + x]
                val g = (
                    ((pixel shr 16) and 0xFF) * 299 +
                        ((pixel shr 8) and 0xFF) * 587 +
                        (pixel and 0xFF) * 114 + 500
                    ) / 1000
                val top = luts[ty * cols + tx][g] * (1f - wx) + luts[ty * cols + txNext][g] * wx
                val bottom = luts[tyNext * cols + tx][g] * (1f - wx) +
                    luts[tyNext * cols + txNext][g] * wx
                val mapped = top * (1f - wy) + bottom * wy
                val shift = ((mapped - g) * blend).roundToInt().coerceIn(-maxShift, maxShift)
                if (shift != 0) {
                    pixels[rowOffset + x] = addDelta(pixel, shift)
                }
            }
        }
    }

    /** Deepens ink: gamma > 1 darkens shadows/midtones while paper white stays put. */
    private fun inkGamma(pixels: IntArray, strength: Float) {
        // Gentle default: gamma 1.15 at full strength; screentone
        // midtones must not crush toward black.
        val gamma = 1.0 + 0.15 * strength
        val lut = IntArray(256) { value ->
            val x = value / 255.0
            (x.pow(gamma) * 255.0).roundToInt().coerceIn(0, 255)
        }
        applyChannelLuts(pixels, lut, lut, lut)
    }

    /** Luminance unsharp mask with a small threshold so paper grain is not amplified. */
    private fun unsharp(pixels: IntArray, width: Int, height: Int, strength: Float) {
        val gray = grayOf(pixels)
        val blurred = boxBlur(gray, width, height, radius = 2)
        // Gentle default: amount 0.35 at full strength, threshold 6 so
        // screentone dot texture is not amplified into halos.
        val amount = min(0.525f, 0.35f * strength)
        for (i in pixels.indices) {
            val diff = gray[i] - blurred[i]
            if (abs(diff) >= 6) {
                pixels[i] = addDelta(pixels[i], (diff * amount).roundToInt())
            }
        }
    }

    // -- Lab (D65) ---------------------------------------------------------------

    /** CIE L* plane (0..100) of [bitmap], row-major. */
    fun extractLightness(bitmap: Bitmap): FloatArray {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val lab = FloatArray(3)
        val lightness = FloatArray(pixels.size)
        for (i in pixels.indices) {
            val pixel = pixels[i]
            rgbToLab((pixel shr 16) and 0xFF, (pixel shr 8) and 0xFF, pixel and 0xFF, lab, 0)
            lightness[i] = lab[0]
        }
        return lightness
    }

    /**
     * Rebuilds [original] keeping its native L* and alpha, taking chroma from
     * the (possibly lower-resolution) [chromaA]/[chromaB] planes with bilinear
     * sampling. [saturationScale] multiplies a-star/b-star. High-frequency luminance
     * areas (screentone dots, hatching) are desaturated toward gray so model
     * chroma does not tint the dot pattern.
     */
    fun combineLab(
        original: Bitmap,
        chromaA: FloatArray,
        chromaB: FloatArray,
        chromaWidth: Int,
        chromaHeight: Int,
        saturationScale: Float,
    ): Bitmap {
        val width = original.width
        val height = original.height
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val scaleX = if (width > 1) (chromaWidth - 1).toFloat() / (width - 1) else 0f
        val scaleY = if (height > 1) (chromaHeight - 1).toFloat() / (height - 1) else 0f
        // Strip processing (halo = blur radius) bounds the pixel/lightness
        // arrays; chroma sampling uses global coordinates.
        val stripRows = stripRowsFor(width)
        var coreTop = 0
        while (coreTop < height) {
            val coreBottom = min(height, coreTop + stripRows)
            val top = max(0, coreTop - 2)
            val bottom = min(height, coreBottom + 2)
            val stripHeight = bottom - top
            val pixels = IntArray(width * stripHeight)
            original.getPixels(pixels, 0, width, 0, top, width, stripHeight)
            val lightness = FloatArray(pixels.size)
            val lab = FloatArray(3)
            for (i in pixels.indices) {
                val pixel = pixels[i]
                rgbToLab((pixel shr 16) and 0xFF, (pixel shr 8) and 0xFF, pixel and 0xFF, lab, 0)
                lightness[i] = lab[0]
            }
            // Local mean L for the screentone/high-frequency mask.
            val lightnessBlur = boxBlur(lightness, width, stripHeight, radius = 2)
            for (y in coreTop until coreBottom) {
                val cy = y * scaleY
                val y0 = cy.toInt().coerceIn(0, chromaHeight - 1)
                val y1 = min(chromaHeight - 1, y0 + 1)
                val wy = (cy - y0).coerceIn(0f, 1f)
                val rowOffset = (y - top) * width
                for (x in 0 until width) {
                    val cx = x * scaleX
                    val x0 = cx.toInt().coerceIn(0, chromaWidth - 1)
                    val x1 = min(chromaWidth - 1, x0 + 1)
                    val wx = (cx - x0).coerceIn(0f, 1f)
                    val i00 = y0 * chromaWidth + x0
                    val i10 = y0 * chromaWidth + x1
                    val i01 = y1 * chromaWidth + x0
                    val i11 = y1 * chromaWidth + x1
                    var a = bilinear(chromaA[i00], chromaA[i10], chromaA[i01], chromaA[i11], wx, wy)
                    var b = bilinear(chromaB[i00], chromaB[i10], chromaB[i01], chromaB[i11], wx, wy)
                    if (!a.isFinite()) a = 0f
                    if (!b.isFinite()) b = 0f
                    val index = rowOffset + x
                    val highFrequency = abs(lightness[index] - lightnessBlur[index])
                    val toneFactor = 1f - 0.55f * min(1f, highFrequency / 22f)
                    val scale = saturationScale * toneFactor
                    a *= scale
                    b *= scale
                    // Cap chroma magnitude (hue preserved) so saturated
                    // model output cannot blow out into gamut clipping.
                    val chroma = sqrt(a * a + b * b)
                    if (chroma > MAX_CHROMA_MAGNITUDE) {
                        val capScale = MAX_CHROMA_MAGNITUDE / chroma
                        a *= capScale
                        b *= capScale
                    }
                    val alpha = pixels[index] and ALPHA_MASK
                    pixels[index] = alpha or labToRgb(lightness[index], a, b)
                }
            }
            out.setPixels(
                pixels,
                (coreTop - top) * width,
                width,
                0,
                coreTop,
                width,
                coreBottom - coreTop,
            )
            coreTop = coreBottom
        }
        return out
    }

    /** sRGB (0..255 each) to CIE Lab D65; writes L (0..100), a, b into [out] at [offset]. */
    fun rgbToLab(r: Int, g: Int, b: Int, out: FloatArray, offset: Int) {
        val rl = SRGB_TO_LINEAR[r]
        val gl = SRGB_TO_LINEAR[g]
        val bl = SRGB_TO_LINEAR[b]
        val x = (rl * 0.4124564 + gl * 0.3575761 + bl * 0.1804375) / XN
        val y = rl * 0.2126729 + gl * 0.7151522 + bl * 0.0721750
        val z = (rl * 0.0193339 + gl * 0.1191920 + bl * 0.9503041) / ZN
        val fx = labF(x)
        val fy = labF(y)
        val fz = labF(z)
        out[offset] = (116.0 * fy - 16.0).toFloat()
        out[offset + 1] = (500.0 * (fx - fy)).toFloat()
        out[offset + 2] = (200.0 * (fy - fz)).toFloat()
    }

    /** CIE Lab D65 to packed sRGB (0xRRGGBB), gamut-clamped per channel. */
    fun labToRgb(lightness: Float, a: Float, b: Float): Int {
        val fy = (lightness + 16f) / 116f
        val fx = fy + a / 500f
        val fz = fy - b / 200f
        val x = XN * labFInverse(fx.toDouble())
        val y = if (lightness > 903.3f * DELTA_CUBED) {
            val t = fy.toDouble()
            t * t * t
        } else {
            lightness / 903.3
        }
        val z = ZN * labFInverse(fz.toDouble())
        val rl = x * 3.2404542 + y * -1.5371385 + z * -0.4985314
        val gl = x * -0.9692660 + y * 1.8760108 + z * 0.0415560
        val bl = x * 0.0556434 + y * -0.2040259 + z * 1.0572252
        val r = linearToSrgb(rl)
        val g = linearToSrgb(gl)
        val blue = linearToSrgb(bl)
        return (r shl 16) or (g shl 8) or blue
    }

    /**
     * DDColor input LUT: for a lightness byte (L* scaled to 0..255), the
     * grey sRGB triple of Lab(L, 0, 0) in 0..1, laid out as three 256-entry
     * channel planes (R, then G, then B). The stock DDColor tiny export
     * expects this grey image (its ImageNet mean/std normalization is baked
     * into the graph); feeding replicated L/100 instead shifts every color.
     */
    val GREY_SRGB_FROM_LIGHTNESS: FloatArray = FloatArray(3 * 256) { index ->
        val channel = index / 256
        val lightness = (index % 256) * 100f / 255f
        val packed = labToRgb(lightness, 0f, 0f)
        val shift = 16 - 8 * channel
        ((packed shr shift) and 0xFF) / 255f
    }

    /** LUT index for a CIE L* value (0..100), clamped. */
    fun lightnessByte(lightness: Float): Int =
        (lightness.coerceIn(0f, 100f) * 255f / 100f).roundToInt().coerceIn(0, 255)

    private fun labF(t: Double): Double {
        return if (t > DELTA_CUBED) cbrt(t) else t / (3.0 * DELTA * DELTA) + 4.0 / 29.0
    }

    private fun labFInverse(t: Double): Double {
        return if (t > DELTA) t * t * t else 3.0 * DELTA * DELTA * (t - 4.0 / 29.0)
    }

    private fun linearToSrgb(linear: Double): Int {
        val clamped = linear.coerceIn(0.0, 1.0)
        val encoded = if (clamped <= 0.0031308) {
            12.92 * clamped
        } else {
            1.055 * clamped.pow(1.0 / 2.4) - 0.055
        }
        return (encoded * 255.0).roundToInt().coerceIn(0, 255)
    }

    // -- helpers ------------------------------------------------------------------

    /** Clamps a config intensity to the domain range 0..1.5 (1.0 = full). */
    fun normalizeIntensity(raw: Float): Float = EnhanceLogic.clampIntensity(raw)

    /** Clamps a style saturation multiplier to a sane range. */
    fun normalizeSaturation(raw: Float): Float = raw.coerceIn(0f, 2f)

    private fun bilinear(v00: Float, v10: Float, v01: Float, v11: Float, wx: Float, wy: Float): Float {
        val top = v00 * (1f - wx) + v10 * wx
        val bottom = v01 * (1f - wx) + v11 * wx
        return top * (1f - wy) + bottom * wy
    }

    private fun channelLut(gain: Double): IntArray {
        return IntArray(256) { (it * gain).roundToInt().coerceIn(0, 255) }
    }

    private fun applyChannelLuts(pixels: IntArray, lutR: IntArray, lutG: IntArray, lutB: IntArray) {
        for (i in pixels.indices) {
            val pixel = pixels[i]
            val r = lutR[(pixel shr 16) and 0xFF]
            val g = lutG[(pixel shr 8) and 0xFF]
            val b = lutB[pixel and 0xFF]
            pixels[i] = (pixel and ALPHA_MASK) or (r shl 16) or (g shl 8) or b
        }
    }

    /** Adds the same luminance [delta] to all channels (hue-preserving), alpha kept. */
    private fun addDelta(pixel: Int, delta: Int): Int {
        if (delta == 0) return pixel
        val r = (((pixel shr 16) and 0xFF) + delta).coerceIn(0, 255)
        val g = (((pixel shr 8) and 0xFF) + delta).coerceIn(0, 255)
        val b = ((pixel and 0xFF) + delta).coerceIn(0, 255)
        return (pixel and ALPHA_MASK) or (r shl 16) or (g shl 8) or b
    }

    private fun grayOf(pixels: IntArray): IntArray {
        val gray = IntArray(pixels.size)
        for (i in pixels.indices) {
            val pixel = pixels[i]
            val r = (pixel shr 16) and 0xFF
            val g = (pixel shr 8) and 0xFF
            val b = pixel and 0xFF
            gray[i] = (r * 299 + g * 587 + b * 114 + 500) / 1000
        }
        return gray
    }

    /** Separable sliding-window box blur over a grayscale plane. */
    private fun boxBlur(gray: IntArray, width: Int, height: Int, radius: Int): IntArray {
        val tmp = IntArray(gray.size)
        val out = IntArray(gray.size)
        val window = radius * 2 + 1
        for (y in 0 until height) {
            val rowOffset = y * width
            var sum = 0
            for (x in -radius..radius) {
                sum += gray[rowOffset + x.coerceIn(0, width - 1)]
            }
            for (x in 0 until width) {
                tmp[rowOffset + x] = sum / window
                val leaving = gray[rowOffset + (x - radius).coerceIn(0, width - 1)]
                val entering = gray[rowOffset + (x + radius + 1).coerceIn(0, width - 1)]
                sum += entering - leaving
            }
        }
        for (x in 0 until width) {
            var sum = 0
            for (y in -radius..radius) {
                sum += tmp[y.coerceIn(0, height - 1) * width + x]
            }
            for (y in 0 until height) {
                out[y * width + x] = sum / window
                val leaving = tmp[(y - radius).coerceIn(0, height - 1) * width + x]
                val entering = tmp[(y + radius + 1).coerceIn(0, height - 1) * width + x]
                sum += entering - leaving
            }
        }
        return out
    }

    /** Separable sliding-window box blur over a float plane. */
    private fun boxBlur(plane: FloatArray, width: Int, height: Int, radius: Int): FloatArray {
        val tmp = FloatArray(plane.size)
        val out = FloatArray(plane.size)
        val window = (radius * 2 + 1).toFloat()
        for (y in 0 until height) {
            val rowOffset = y * width
            var sum = 0f
            for (x in -radius..radius) {
                sum += plane[rowOffset + x.coerceIn(0, width - 1)]
            }
            for (x in 0 until width) {
                tmp[rowOffset + x] = sum / window
                val leaving = plane[rowOffset + (x - radius).coerceIn(0, width - 1)]
                val entering = plane[rowOffset + (x + radius + 1).coerceIn(0, width - 1)]
                sum += entering - leaving
            }
        }
        for (x in 0 until width) {
            var sum = 0f
            for (y in -radius..radius) {
                sum += tmp[y.coerceIn(0, height - 1) * width + x]
            }
            for (y in 0 until height) {
                out[y * width + x] = sum / window
                val leaving = tmp[(y - radius).coerceIn(0, height - 1) * width + x]
                val entering = tmp[(y + radius + 1).coerceIn(0, height - 1) * width + x]
                sum += entering - leaving
            }
        }
        return out
    }

    private const val ALPHA_MASK = -0x1000000 // 0xFF000000 as signed Int

    // Lab chroma magnitude ceiling in combineLab; vivid print colors sit
    // below ~90, so 100 only trims model blowouts.
    private const val MAX_CHROMA_MAGNITUDE = 100f
    private const val MAX_DIMENSION = 32_768
    private const val TARGET_SAMPLES = 60_000
    private const val HUE_BUCKETS = 12
    private const val COLORFUL_SATURATION = 0.20f
    private const val COLORFUL_MIN_VALUE = 39 // ceil(0.15 * 255)
    private const val TILE_TARGET_PX = 160

    // Strip budget: ~1MP per strip keeps each IntArray/FloatArray near
    // 4MB regardless of page size; halo covers denoise+unsharp reach.
    private const val STRIP_MAX_PIXELS = 1_000_000
    private const val STRIP_HALO = 4
    private const val CLIP_FACTOR_NUM = 2 // clip at 2x the average bin count
    private const val CLIP_FACTOR_DEN = 1

    // CIE Lab D65 reference white and delta = 6/29.
    private const val XN = 0.95047
    private const val ZN = 1.08883
    private const val DELTA = 6.0 / 29.0
    private const val DELTA_CUBED = DELTA * DELTA * DELTA

    private val SRGB_TO_LINEAR = DoubleArray(256) { value ->
        val x = value / 255.0
        if (x <= 0.04045) x / 12.92 else ((x + 0.055) / 1.055).pow(2.4)
    }
}
