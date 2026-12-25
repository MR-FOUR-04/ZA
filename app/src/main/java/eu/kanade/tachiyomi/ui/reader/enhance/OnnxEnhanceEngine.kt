package eu.kanade.tachiyomi.ui.reader.enhance

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtException
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tachiyomi.domain.enhance.EnhanceLogic
import tachiyomi.domain.enhance.EnhanceSlice
import java.io.File
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Model-side failure carrying the [EnhanceFailure] the manager should report. */
class EnhanceModelException(
    val failure: EnhanceFailure,
    cause: Throwable? = null,
) : Exception(failure.name, cause)

/**
 * ONNX Runtime inference for the optional model pack: DDColor colorization
 * and Real-ESRGAN upscaling.
 *
 * Sessions are created lazily per model file and cached; replacing the pack
 * on disk (different size/mtime) invalidates the cached session. XNNPACK is
 * tried first and any failure falls back to the plain CPU provider. All
 * inference is serialized behind one mutex: two heavy models on a phone GPU/
 * CPU contend for memory bandwidth anyway, and serialization keeps peak RAM
 * predictable. Callers get [EnhanceModelException] for missing/invalid packs
 * and inference failures; [OutOfMemoryError] propagates to the manager,
 * which falls back to the original page.
 *
 * Ownership: the caller's bitmap is never recycled or mutated. Android's
 * `createBitmap` (full-page crop) and `createScaledBitmap` (same size) may
 * return the source instance itself, so every recycle of a derived bitmap
 * is guarded by an identity (`!==`) check against the caller bitmap (and
 * against intermediate aliases).
 *
 * Model contract (stock DDColor tiny int8 export, per its publisher):
 * - DDColor: float NCHW input, square (manifest `inputSize`, else the static
 *   input shape, else 512), 3 channels (1 tolerated) holding the grey sRGB
 *   image of Lab(L, 0, 0) in 0..1 — NOT replicated L/100. ImageNet mean/std
 *   normalization is baked into the graph, so no normalization is applied
 *   here. The int8 graph also requires the session config entry
 *   `session.disable_quant_qdq=1` (see [createSession]). Output is raw Lab
 *   a-star/b-star: 1x2xHxW chroma planes, or 1x3xHxW Lab whose L plane is
 *   ignored (the original page L always wins). Values are clamped to
 *   [-128, 127]; there is no normalized-output variant to guess at.
 * - ESRGAN: float NCHW RGB 0..1 in, RGB out (0..1, or -1..1 detected by
 *   negative values), integer upscale factor inferred from the first tile
 *   (4x expected). Dynamic input size preferred; a static square input is
 *   handled by edge-padding tiles, and only the unpadded fraction of the
 *   model output is sampled back (see [accumulateUpscaleTile]).
 * Both models must use float32 inputs and outputs.
 */
class OnnxEnhanceEngine(private val packManager: ModelPackManager) {

    private val sessionMutex = Mutex()
    private val sessions = mutableMapOf<String, CachedSession>()

    /**
     * Bumped by [close] so a session whose creation raced a pack deletion
     * is discarded instead of resurrecting a session for deleted files.
     * Guarded by `synchronized(sessions)`.
     */
    private var sessionGeneration = 0

    private class CachedSession(
        val key: String,
        val session: OrtSession,
        // Retained for the session's whole lifetime and closed after it:
        // ORT options back native state the session may still reference.
        val options: OrtSession.SessionOptions,
        val inputName: String,
        val inputShape: LongArray?,
        val withXnnpack: Boolean,
    )

    /**
     * Model file keys whose XNNPACK session failed at inference time;
     * those kinds go straight to a CPU session instead of retrying
     * XNNPACK (and failing) on every page. Guarded by
     * `synchronized(sessions)`.
     */
    private val cpuFallbackKeys = mutableMapOf<String, String>()

    private val closeScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // -- colorize ---------------------------------------------------------------

    /**
     * Colorizes [bitmap]: tall pages are cut into [EnhanceLogic.slices], each
     * slice is letterboxed (aspect preserved, edge-padded) into the model's
     * square input, and the resulting chroma — cropped back to the letterbox
     * content rect — is feather-blended across slice overlaps into a
     * reduced-resolution a-star/b-star plane (chroma is low-frequency) before
     * being combined with the original full-resolution L*. [saturationScale]
     * already folds in style and intensity.
     *
     * Limit: an extreme-aspect slice (e.g. an 800x3072 slice into 512x512)
     * letterboxes to a thin content strip (~133px wide), so chroma
     * resolution across the page width is coarse for such slices. That is
     * accepted over squash distortion; narrower slices would need a
     * slicing change in [EnhanceLogic], not here.
     */
    suspend fun colorize(bitmap: Bitmap, saturationScale: Float): Bitmap {
        val entry = packManager.modelEntry(KIND_COLORIZE)
        val inputSize = entry?.inputSize?.takeIf { it in 64..1024 }
            ?: staticInputSize(KIND_COLORIZE)
            ?: DEFAULT_COLORIZE_INPUT
        val channels = staticInputChannels(KIND_COLORIZE) ?: 3

        val width = bitmap.width
        val height = bitmap.height
        val chromaScale = min(
            1f,
            min(
                MAX_CHROMA_WIDTH.toFloat() / width,
                sqrt(MAX_CHROMA_PIXELS.toFloat() / (width.toFloat() * height)),
            ),
        )
        val chromaWidth = max(1, (width * chromaScale).roundToInt())
        val chromaHeight = max(1, (height * chromaScale).roundToInt())
        val chromaA = FloatArray(chromaWidth * chromaHeight)
        val chromaB = FloatArray(chromaWidth * chromaHeight)
        val weights = FloatArray(chromaWidth * chromaHeight)

        val slices = EnhanceLogic.slices(height).ifEmpty {
            listOf(EnhanceSlice(0, height, 0, height))
        }
        for (slice in slices) {
            val top = slice.top.coerceIn(0, height - 1)
            val bottom = slice.bottom.coerceIn(top + 1, height)
            val coreTop = slice.coreTop.coerceIn(top, bottom)
            val coreBottom = slice.coreBottom.coerceIn(coreTop, bottom)
            // Full-page crop returns the caller bitmap itself; never recycle it.
            val crop = Bitmap.createBitmap(bitmap, 0, top, width, bottom - top)
            try {
                val letterbox = letterboxSlice(crop, inputSize)
                val lightness = try {
                    EnhanceRenderer.extractLightness(letterbox.bitmap)
                } finally {
                    // Freshly allocated square; never an alias of crop/bitmap.
                    letterbox.bitmap.recycle()
                }
                // Stock DDColor input: grey sRGB of Lab(L, 0, 0) in 0..1 via
                // the renderer's 256-entry LUT (ImageNet norm is in-graph).
                val greyLut = EnhanceRenderer.GREY_SRGB_FROM_LIGHTNESS
                val input = FloatArray(channels * inputSize * inputSize)
                for (channel in 0 until channels) {
                    val offset = channel * inputSize * inputSize
                    val lutOffset = min(channel, 2) * 256
                    for (i in lightness.indices) {
                        input[offset + i] =
                            greyLut[lutOffset + EnhanceRenderer.lightnessByte(lightness[i])]
                    }
                }
                val (data, shape) = runModel(
                    KIND_COLORIZE,
                    input,
                    longArrayOf(1, channels.toLong(), inputSize.toLong(), inputSize.toLong()),
                )
                val (sliceA, sliceB, outWidth, outHeight) = parseColorOutput(data, shape)
                accumulateSliceChroma(
                    sliceA = sliceA,
                    sliceB = sliceB,
                    sliceWidth = outWidth,
                    sliceHeight = outHeight,
                    contentLeftFraction = letterbox.leftFraction,
                    contentTopFraction = letterbox.topFraction,
                    contentWidthFraction = letterbox.widthFraction,
                    contentHeightFraction = letterbox.heightFraction,
                    top = top,
                    bottom = bottom,
                    coreTop = coreTop,
                    coreBottom = coreBottom,
                    imageHeight = height,
                    chromaA = chromaA,
                    chromaB = chromaB,
                    weights = weights,
                    chromaWidth = chromaWidth,
                    chromaHeight = chromaHeight,
                )
            } finally {
                if (crop !== bitmap) crop.recycle()
            }
        }
        for (i in weights.indices) {
            val weight = weights[i]
            if (weight > 0f) {
                chromaA[i] /= weight
                chromaB[i] /= weight
            }
        }
        return EnhanceRenderer.combineLab(bitmap, chromaA, chromaB, chromaWidth, chromaHeight, saturationScale)
    }

    /** Letterboxed square plus where the real content sits inside it (0..1 fractions). */
    private class Letterbox(
        val bitmap: Bitmap,
        val leftFraction: Float,
        val topFraction: Float,
        val widthFraction: Float,
        val heightFraction: Float,
    )

    /**
     * Scales [crop] into an [inputSize] square preserving aspect (never
     * squash), padding the remainder by stretching the crop's edge pixels
     * outward over a neutral grey base. [crop] is only read, never recycled
     * or mutated, so it may alias the caller's bitmap. The returned bitmap
     * is always freshly allocated.
     */
    private fun letterboxSlice(crop: Bitmap, inputSize: Int): Letterbox {
        val scale = min(inputSize.toFloat() / crop.width, inputSize.toFloat() / crop.height)
        val contentWidth = (crop.width * scale).roundToInt().coerceIn(1, inputSize)
        val contentHeight = (crop.height * scale).roundToInt().coerceIn(1, inputSize)
        val contentLeft = (inputSize - contentWidth) / 2
        val contentTop = (inputSize - contentHeight) / 2
        val square = Bitmap.createBitmap(inputSize, inputSize, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(square)
            canvas.drawColor(LETTERBOX_GREY)
            val paint = Paint(Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(
                crop,
                null,
                Rect(contentLeft, contentTop, contentLeft + contentWidth, contentTop + contentHeight),
                paint,
            )
            // Side pads: stretch the crop's edge columns (source is the crop,
            // destination the square — distinct bitmaps, safe to draw).
            if (contentLeft > 0) {
                canvas.drawBitmap(
                    crop,
                    Rect(0, 0, 1, crop.height),
                    Rect(0, contentTop, contentLeft, contentTop + contentHeight),
                    paint,
                )
            }
            if (contentLeft + contentWidth < inputSize) {
                canvas.drawBitmap(
                    crop,
                    Rect(crop.width - 1, 0, crop.width, crop.height),
                    Rect(contentLeft + contentWidth, contentTop, inputSize, contentTop + contentHeight),
                    paint,
                )
            }
            // Top/bottom pads stretch the square's own edge content row
            // (including the side pads, so corners replicate the corner
            // pixel). Drawing a bitmap onto itself is undefined, so copy
            // the edge row out first, draw from the copy, then recycle it.
            if (contentTop > 0) {
                val edgeRow = Bitmap.createBitmap(square, 0, contentTop, inputSize, 1)
                try {
                    canvas.drawBitmap(edgeRow, Rect(0, 0, inputSize, 1), Rect(0, 0, inputSize, contentTop), paint)
                } finally {
                    edgeRow.recycle()
                }
            }
            if (contentTop + contentHeight < inputSize) {
                val edgeRow = Bitmap.createBitmap(square, 0, contentTop + contentHeight - 1, inputSize, 1)
                try {
                    canvas.drawBitmap(
                        edgeRow,
                        Rect(0, 0, inputSize, 1),
                        Rect(0, contentTop + contentHeight, inputSize, inputSize),
                        paint,
                    )
                } finally {
                    edgeRow.recycle()
                }
            }
        } catch (e: Throwable) {
            square.recycle()
            throw e
        }
        return Letterbox(
            bitmap = square,
            leftFraction = contentLeft.toFloat() / inputSize,
            topFraction = contentTop.toFloat() / inputSize,
            widthFraction = contentWidth.toFloat() / inputSize,
            heightFraction = contentHeight.toFloat() / inputSize,
        )
    }

    private fun accumulateSliceChroma(
        sliceA: FloatArray,
        sliceB: FloatArray,
        sliceWidth: Int,
        sliceHeight: Int,
        contentLeftFraction: Float,
        contentTopFraction: Float,
        contentWidthFraction: Float,
        contentHeightFraction: Float,
        top: Int,
        bottom: Int,
        coreTop: Int,
        coreBottom: Int,
        imageHeight: Int,
        chromaA: FloatArray,
        chromaB: FloatArray,
        weights: FloatArray,
        chromaWidth: Int,
        chromaHeight: Int,
    ) {
        val firstRow = max(0, top * chromaHeight / imageHeight - 1)
        val lastRow = min(chromaHeight - 1, bottom * chromaHeight / imageHeight + 1)
        for (cy in firstRow..lastRow) {
            val originalY = (cy + 0.5f) * imageHeight / chromaHeight - 0.5f
            if (originalY < top - 0.5f || originalY > bottom - 0.5f) continue
            // Feather: ramp in over [top, coreTop], full weight in the core,
            // ramp out over [coreBottom, bottom].
            var weight = 1f
            if (coreTop > top && originalY < coreTop) {
                weight = min(weight, ((originalY - top + 0.5f) / (coreTop - top)).coerceIn(0f, 1f))
            }
            if (bottom > coreBottom && originalY > coreBottom) {
                weight = min(weight, ((bottom - originalY - 0.5f) / (bottom - coreBottom)).coerceIn(0f, 1f))
            }
            if (weight <= 0f) continue
            // Map into the letterbox content rect only: the padded border of
            // the model output is cropped away by these fractions.
            val sliceV = ((originalY - top + 0.5f) / (bottom - top)).coerceIn(0f, 1f)
            val vFraction = contentTopFraction + sliceV * contentHeightFraction
            val sy = (vFraction * sliceHeight - 0.5f).coerceIn(0f, (sliceHeight - 1).toFloat())
            val y0 = sy.toInt().coerceIn(0, sliceHeight - 1)
            val y1 = min(sliceHeight - 1, y0 + 1)
            val wy = (sy - y0).coerceIn(0f, 1f)
            val rowOffset = cy * chromaWidth
            for (cx in 0 until chromaWidth) {
                val u = (cx + 0.5f) / chromaWidth
                val uFraction = contentLeftFraction + u * contentWidthFraction
                val sx = (uFraction * sliceWidth - 0.5f).coerceIn(0f, (sliceWidth - 1).toFloat())
                val x0 = sx.toInt().coerceIn(0, sliceWidth - 1)
                val x1 = min(sliceWidth - 1, x0 + 1)
                val wx = (sx - x0).coerceIn(0f, 1f)
                val i00 = y0 * sliceWidth + x0
                val i10 = y0 * sliceWidth + x1
                val i01 = y1 * sliceWidth + x0
                val i11 = y1 * sliceWidth + x1
                val a = bilinear(sliceA[i00], sliceA[i10], sliceA[i01], sliceA[i11], wx, wy)
                val b = bilinear(sliceB[i00], sliceB[i10], sliceB[i01], sliceB[i11], wx, wy)
                val index = rowOffset + cx
                chromaA[index] += a * weight
                chromaB[index] += b * weight
                weights[index] += weight
            }
        }
    }

    private data class ColorPlanes(val a: FloatArray, val b: FloatArray, val width: Int, val height: Int)

    /** Validated NCHW-without-batch output geometry; [plane] is height*width. */
    private class OutputDims(val channels: Int, val height: Int, val width: Int, val plane: Int)

    /**
     * Validates a model output [shape] against [data] with Long math before
     * any Int multiplication can overflow: batch must be 1 (or absent),
     * every dim positive and bounded, plane at most [MAX_OUTPUT_PLANE_PIXELS],
     * and the declared element count must fit the data actually returned.
     */
    private fun outputDims(data: FloatArray, shape: LongArray): OutputDims {
        val dims = if (shape.size == 4 && shape[0] == 1L) shape.drop(1) else shape.toList()
        if (dims.size != 3) throw EnhanceModelException(EnhanceFailure.MODEL_FAILED)
        val channels = dims[0]
        val outHeight = dims[1]
        val outWidth = dims[2]
        if (channels !in 1..MAX_OUTPUT_CHANNELS ||
            outHeight !in 1..MAX_OUTPUT_DIMENSION ||
            outWidth !in 1..MAX_OUTPUT_DIMENSION
        ) {
            throw EnhanceModelException(EnhanceFailure.MODEL_FAILED)
        }
        val plane = outHeight * outWidth
        if (plane > MAX_OUTPUT_PLANE_PIXELS || channels * plane > data.size.toLong()) {
            throw EnhanceModelException(EnhanceFailure.MODEL_FAILED)
        }
        return OutputDims(channels.toInt(), outHeight.toInt(), outWidth.toInt(), plane.toInt())
    }

    /** NaN/Inf from a broken model become 0; `coerceIn` alone passes NaN through. */
    private fun finiteOrZero(value: Float): Float = if (value.isFinite()) value else 0f

    /** Extracts raw Lab a-star/b-star planes from the stock DDColor output. */
    private fun parseColorOutput(data: FloatArray, shape: LongArray): ColorPlanes {
        val dims = outputDims(data, shape)
        // Stock contract: raw Lab a-star/b-star, always. 2 channels are the
        // chroma planes directly; 3 channels are Lab with the L plane
        // ignored. No magnitude guessing: a quiet page legitimately outputs
        // small |ab| and must not be rescaled as if normalized.
        if (dims.channels != 2 && dims.channels != 3) {
            throw EnhanceModelException(EnhanceFailure.MODEL_FAILED)
        }
        val plane = dims.plane
        val a = FloatArray(plane)
        val b = FloatArray(plane)
        val aOffset = if (dims.channels == 3) plane else 0
        for (i in 0 until plane) {
            a[i] = finiteOrZero(data[aOffset + i]).coerceIn(-128f, 127f)
            b[i] = finiteOrZero(data[aOffset + plane + i]).coerceIn(-128f, 127f)
        }
        return ColorPlanes(a, b, dims.width, dims.height)
    }

    // -- upscale ------------------------------------------------------------------

    private class Tile(val left: Int, val top: Int, val width: Int, val height: Int)

    private class TileOutput(
        val data: FloatArray,
        val shape: LongArray,
        /** Actual model input size; larger than the tile when edge-padded to a static size. */
        val inputWidth: Int,
        val inputHeight: Int,
    )

    /**
     * Tiled ESRGAN upscale: 256px tiles with 16px overlap, feather-blended.
     * The model's native factor (4x expected) is downscaled to an effective
     * 2x, further limited so the output stays within a device-dependent
     * pixel cap ([maxUpscalePixels]). Alpha is carried over from a plain
     * scale of the original.
     *
     * Memory: accumulation is streamed in horizontal bands (at most
     * [MAX_BAND_ROWS] output rows, shrunk on low-heap devices / very wide
     * pages), so the float sums/weights are band-sized instead of
     * full-output (~192MB at the 16MP ceiling). Feather weights are computed
     * from global tile geometry, so band edges blend exactly like the
     * full-frame version. Limit: a tile intersecting two bands is inferred
     * once per band it touches — with the default 512-row band and ~512-row
     * tile targets that is at most ~2x tile inferences in the worst
     * alignment, more only if the band is forced far smaller than a tile.
     * The output bitmap and the alpha-carrier scaled original remain
     * full-size (native bitmap memory).
     */
    suspend fun upscale(bitmap: Bitmap): Bitmap {
        val width = bitmap.width
        val height = bitmap.height
        val effectiveScale = min(
            TARGET_UPSCALE_FACTOR,
            sqrt(maxUpscalePixels().toFloat() / (width.toFloat() * height)),
        ).coerceAtLeast(1f)
        val outWidth = max(1, (width * effectiveScale).roundToInt())
        val outHeight = max(1, (height * effectiveScale).roundToInt())
        val scaleX = outWidth.toFloat() / width
        val scaleY = outHeight.toFloat() / height

        val staticSize = staticInputSize(KIND_UPSCALE)
        // A static-input model smaller than the usual tile gets smaller
        // tiles: padding can only grow a tile, never shrink it into the
        // static square without losing content.
        val tileSize = if (staticSize != null) min(TILE_SIZE, staticSize) else TILE_SIZE
        val overlap = min(TILE_OVERLAP, tileSize / 4).coerceAtLeast(1)
        val step = tileSize - overlap
        val tiles = mutableListOf<Tile>()
        var tileTop = 0
        while (tileTop < height) {
            val tileHeight = min(tileSize, height - tileTop)
            var tileLeft = 0
            while (tileLeft < width) {
                val tileWidth = min(tileSize, width - tileLeft)
                tiles += Tile(tileLeft, tileTop, tileWidth, tileHeight)
                if (tileLeft + tileWidth >= width) break
                tileLeft += step
            }
            if (tileTop + tileHeight >= height) break
            tileTop += step
        }

        // Same-size scale returns the caller bitmap itself; read-only use
        // here, and the recycle below is identity-guarded.
        val scaledOriginal = Bitmap.createScaledBitmap(bitmap, outWidth, outHeight, true)
        val out = try {
            Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.ARGB_8888)
        } catch (e: Throwable) {
            if (scaledOriginal !== bitmap) scaledOriginal.recycle()
            throw e
        }
        try {
            val bandRows = bandRows(outWidth)
            var bandTop = 0
            while (bandTop < outHeight) {
                val bandBottom = min(outHeight, bandTop + bandRows)
                val bandHeight = bandBottom - bandTop
                val sums = FloatArray(outWidth * bandHeight * 3)
                val weights = FloatArray(outWidth * bandHeight)
                for (tile in tiles) {
                    val targetTop = targetTop(tile, scaleY, outHeight)
                    val targetBottom = targetBottom(tile, scaleY, outHeight, targetTop)
                    if (targetBottom <= bandTop || targetTop >= bandBottom) continue
                    val tileOutput = runUpscaleTile(bitmap, tile, staticSize)
                    accumulateUpscaleTile(
                        tileOutput = tileOutput,
                        tile = tile,
                        imageWidth = width,
                        imageHeight = height,
                        scaleX = scaleX,
                        scaleY = scaleY,
                        overlap = overlap,
                        sums = sums,
                        weights = weights,
                        outWidth = outWidth,
                        outHeight = outHeight,
                        bandTop = bandTop,
                        bandBottom = bandBottom,
                    )
                }
                val pixels = IntArray(outWidth * bandHeight)
                scaledOriginal.getPixels(pixels, 0, outWidth, 0, bandTop, outWidth, bandHeight)
                for (i in pixels.indices) {
                    val weight = weights[i]
                    if (weight <= 0f) continue
                    val base = i * 3
                    val r = (sums[base] / weight * 255f).roundToInt().coerceIn(0, 255)
                    val g = (sums[base + 1] / weight * 255f).roundToInt().coerceIn(0, 255)
                    val b = (sums[base + 2] / weight * 255f).roundToInt().coerceIn(0, 255)
                    pixels[i] = (pixels[i] and ALPHA_MASK) or (r shl 16) or (g shl 8) or b
                }
                out.setPixels(pixels, 0, outWidth, 0, bandTop, outWidth, bandHeight)
                bandTop = bandBottom
            }
        } catch (e: Throwable) {
            out.recycle()
            throw e
        } finally {
            if (scaledOriginal !== bitmap) scaledOriginal.recycle()
        }
        return out
    }

    private fun targetTop(tile: Tile, scaleY: Float, outHeight: Int): Int {
        return (tile.top * scaleY).roundToInt().coerceIn(0, outHeight - 1)
    }

    private fun targetBottom(tile: Tile, scaleY: Float, outHeight: Int, targetTop: Int): Int {
        return ((tile.top + tile.height) * scaleY).roundToInt().coerceIn(targetTop + 1, outHeight)
    }

    /**
     * Output pixel ceiling by heap size. The engine has no Context, so
     * [Runtime.maxMemory] (the app heap limit) is the device proxy: small
     * heaps get a smaller ceiling because the full-size output/alpha
     * bitmaps and tile tensors still have to coexist with the reader.
     */
    private fun maxUpscalePixels(): Int {
        val maxMemory = Runtime.getRuntime().maxMemory()
        return when {
            maxMemory <= 192L * 1024 * 1024 -> 6_000_000
            maxMemory <= 384L * 1024 * 1024 -> 10_000_000
            else -> MAX_UPSCALE_PIXELS
        }
    }

    /**
     * Band height keeping sums+weights+pixels (20 bytes per output pixel)
     * within an eighth of the heap, at most [MAX_BAND_ROWS]. Very wide
     * pages on tiny heaps still get [MIN_BAND_ROWS] when that fits the
     * hard accumulator ceiling — below that, tile re-inference per band
     * costs more than the memory saves.
     */
    private fun bandRows(outWidth: Int): Int {
        val budgetBytes = (Runtime.getRuntime().maxMemory() / 8).coerceIn(
            8L * 1024 * 1024,
            48L * 1024 * 1024,
        )
        val bytesPerRow = outWidth.toLong() * BAND_BYTES_PER_PIXEL
        val budgeted = (budgetBytes / bytesPerRow).toInt().coerceIn(1, MAX_BAND_ROWS)
        // Prefer at least MIN_BAND_ROWS (tile re-inference cost), but never
        // past a hard accumulator ceiling on extreme-aspect pages.
        return if (budgeted < MIN_BAND_ROWS && bytesPerRow * MIN_BAND_ROWS <= MAX_BAND_BYTES) {
            MIN_BAND_ROWS
        } else {
            budgeted
        }
    }

    private suspend fun runUpscaleTile(bitmap: Bitmap, tile: Tile, staticSize: Int?): TileOutput {
        // Single-tile full-page crop returns the caller bitmap itself.
        val crop = Bitmap.createBitmap(bitmap, tile.left, tile.top, tile.width, tile.height)
        var inputBitmap: Bitmap? = null
        try {
            inputBitmap = if (staticSize != null && (tile.width != staticSize || tile.height != staticSize)) {
                padWithEdges(crop, staticSize)
            } else {
                crop
            }
            val inWidth = inputBitmap.width
            val inHeight = inputBitmap.height
            val pixels = IntArray(inWidth * inHeight)
            inputBitmap.getPixels(pixels, 0, inWidth, 0, 0, inWidth, inHeight)
            val plane = inWidth * inHeight
            val input = FloatArray(3 * plane)
            for (i in pixels.indices) {
                val pixel = pixels[i]
                // Flatten transparency onto white: the model has no alpha channel.
                val alpha = (pixel ushr 24) / 255f
                fun channel(value: Int): Float = (value / 255f) * alpha + (1f - alpha)
                input[i] = channel((pixel shr 16) and 0xFF)
                input[plane + i] = channel((pixel shr 8) and 0xFF)
                input[2 * plane + i] = channel(pixel and 0xFF)
            }
            val (data, shape) = runModel(
                KIND_UPSCALE,
                input,
                longArrayOf(1, 3, inHeight.toLong(), inWidth.toLong()),
            )
            return TileOutput(data, shape, inWidth, inHeight)
        } finally {
            // Recycle only bitmaps we allocated: never the caller's, and
            // never twice when input and crop are the same instance.
            val input = inputBitmap
            if (input != null && input !== bitmap && input !== crop) input.recycle()
            if (crop !== bitmap) crop.recycle()
        }
    }

    /**
     * Pads [crop] to a [size] square by stretching its edge pixels outward.
     * [crop] is only read. A crop already at [size] is returned as-is (the
     * caller identity-guards its recycle); an oversized crop is scaled down
     * to the square rather than truncated.
     */
    private fun padWithEdges(crop: Bitmap, size: Int): Bitmap {
        if (crop.width == size && crop.height == size) return crop
        if (crop.width > size || crop.height > size) {
            return Bitmap.createScaledBitmap(crop, size, size, true)
        }
        val padded = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(padded)
            canvas.drawBitmap(crop, 0f, 0f, null)
            if (crop.width < size) {
                canvas.drawBitmap(
                    crop,
                    Rect(crop.width - 1, 0, crop.width, crop.height),
                    Rect(crop.width, 0, size, crop.height),
                    null,
                )
            }
            if (crop.height < size) {
                // Stretch the padded bitmap's own bottom content row
                // (including the right pad, so the corner replicates).
                // Drawing a bitmap onto itself is undefined: copy the edge
                // row out first, draw from the copy, then recycle it.
                val edgeRow = Bitmap.createBitmap(padded, 0, crop.height - 1, size, 1)
                try {
                    canvas.drawBitmap(edgeRow, Rect(0, 0, size, 1), Rect(0, crop.height, size, size), null)
                } finally {
                    edgeRow.recycle()
                }
            }
        } catch (e: Throwable) {
            padded.recycle()
            throw e
        }
        return padded
    }

    private fun accumulateUpscaleTile(
        tileOutput: TileOutput,
        tile: Tile,
        imageWidth: Int,
        imageHeight: Int,
        scaleX: Float,
        scaleY: Float,
        overlap: Int,
        sums: FloatArray,
        weights: FloatArray,
        outWidth: Int,
        outHeight: Int,
        bandTop: Int,
        bandBottom: Int,
    ) {
        val data = tileOutput.data
        val dims = outputDims(data, tileOutput.shape)
        if (dims.channels != 3) throw EnhanceModelException(EnhanceFailure.MODEL_FAILED)
        val modelOutWidth = dims.width
        val modelOutHeight = dims.height
        val plane = dims.plane
        var minValue = Float.POSITIVE_INFINITY
        for (i in 0 until 3 * plane) {
            val value = data[i]
            if (value.isFinite()) minValue = min(minValue, value)
        }
        val remap = minValue < -0.05f

        // Target rect this tile covers; model output is sampled into it, which
        // is where the native 4x becomes the effective ~2x.
        val targetLeft = (tile.left * scaleX).roundToInt().coerceIn(0, outWidth - 1)
        val targetTop = targetTop(tile, scaleY, outHeight)
        val targetRight = ((tile.left + tile.width) * scaleX).roundToInt().coerceIn(targetLeft + 1, outWidth)
        val targetBottom = targetBottom(tile, scaleY, outHeight, targetTop)
        val featherX = max(1f, overlap * scaleX)
        val featherY = max(1f, overlap * scaleY)
        // Static-input padding: the model output covers the padded square,
        // so the tile's real content is only this fraction of the output
        // (top-left anchored, matching padWithEdges). Sampling the full
        // output into the tile would stretch edge tiles. Dynamic tiles
        // have input == tile, so both fractions are 1.
        val contentWidthFraction = tile.width.toFloat() / tileOutput.inputWidth
        val contentHeightFraction = tile.height.toFloat() / tileOutput.inputHeight

        // Only the rows inside the current band are accumulated; feather
        // weights still use global target-rect positions, so a tile split
        // across bands blends identically to full-frame accumulation.
        for (ty in max(targetTop, bandTop) until min(targetBottom, bandBottom)) {
            val weightY = feather(
                pos = ty - targetTop,
                size = targetBottom - targetTop,
                featherPx = featherY,
                rampStart = tile.top > 0,
                rampEnd = tile.top + tile.height < imageHeight,
            )
            if (weightY <= 0f) continue
            val v = (ty - targetTop + 0.5f) / (targetBottom - targetTop)
            val sy = (v * contentHeightFraction * modelOutHeight - 0.5f)
                .coerceIn(0f, (modelOutHeight - 1).toFloat())
            val y0 = sy.toInt()
            val y1 = min(modelOutHeight - 1, y0 + 1)
            val wy = sy - y0
            for (tx in targetLeft until targetRight) {
                val weightX = feather(
                    pos = tx - targetLeft,
                    size = targetRight - targetLeft,
                    featherPx = featherX,
                    rampStart = tile.left > 0,
                    rampEnd = tile.left + tile.width < imageWidth,
                )
                val weight = weightX * weightY
                if (weight <= 0f) continue
                val u = (tx - targetLeft + 0.5f) / (targetRight - targetLeft)
                val sx = (u * contentWidthFraction * modelOutWidth - 0.5f)
                    .coerceIn(0f, (modelOutWidth - 1).toFloat())
                val x0 = sx.toInt()
                val x1 = min(modelOutWidth - 1, x0 + 1)
                val wx = sx - x0
                val index = (ty - bandTop) * outWidth + tx
                val base = index * 3
                for (channel in 0..2) {
                    val offset = channel * plane
                    val value = bilinear(
                        data[offset + y0 * modelOutWidth + x0],
                        data[offset + y0 * modelOutWidth + x1],
                        data[offset + y1 * modelOutWidth + x0],
                        data[offset + y1 * modelOutWidth + x1],
                        wx,
                        wy,
                    )
                    val normalized = if (remap) (value + 1f) / 2f else value
                    sums[base + channel] += finiteOrZero(normalized).coerceIn(0f, 1f) * weight
                }
                weights[index] += weight
            }
        }
    }

    /** Linear ramp over the overlap at interior tile edges, 1 elsewhere. */
    private fun feather(pos: Int, size: Int, featherPx: Float, rampStart: Boolean, rampEnd: Boolean): Float {
        var weight = 1f
        if (rampStart) weight = min(weight, (pos + 0.5f) / featherPx)
        if (rampEnd) weight = min(weight, (size - pos - 0.5f) / featherPx)
        return weight.coerceIn(0f, 1f)
    }

    // -- session management ---------------------------------------------------------

    private suspend fun runModel(kind: String, input: FloatArray, shape: LongArray): Pair<FloatArray, LongArray> {
        return sessionMutex.withLock {
            val cached = sessionLocked(kind)
            try {
                runWithSession(cached, input, shape)
            } catch (e: OrtException) {
                if (!cached.withXnnpack) {
                    throw EnhanceModelException(EnhanceFailure.MODEL_FAILED, e)
                }
                // XNNPACK created fine but failed at inference (seen on
                // some SoCs/graphs): fall back to a plain CPU session
                // once, remember it for this model file, and retry.
                synchronized(sessions) { cpuFallbackKeys[kind] = cached.key }
                val cpuSession = sessionLocked(kind, forceCpu = true)
                try {
                    runWithSession(cpuSession, input, shape)
                } catch (fallbackError: OrtException) {
                    throw EnhanceModelException(EnhanceFailure.MODEL_FAILED, fallbackError)
                }
            }
        }
    }

    /** One inference on [cached]; caller holds [sessionMutex]. */
    private fun runWithSession(
        cached: CachedSession,
        input: FloatArray,
        shape: LongArray,
    ): Pair<FloatArray, LongArray> {
        val environment = OrtEnvironment.getEnvironment()
        var tensor: OnnxTensor? = null
        try {
            tensor = OnnxTensor.createTensor(environment, FloatBuffer.wrap(input), shape)
            return cached.session.run(mapOf(cached.inputName to tensor)).use { result ->
                val output = result[0] as? OnnxTensor
                    ?: throw EnhanceModelException(EnhanceFailure.MODEL_FAILED)
                val outShape = output.info.shape.copyOf()
                val buffer = output.floatBuffer
                // Validate the declared shape (Long math, element cap)
                // before allocating/copying the output into the heap.
                var elements = 1L
                for (dim in outShape) {
                    if (dim <= 0 || dim > MAX_OUTPUT_ELEMENTS) {
                        throw EnhanceModelException(EnhanceFailure.MODEL_FAILED)
                    }
                    elements *= dim
                    if (elements > MAX_OUTPUT_ELEMENTS) {
                        throw EnhanceModelException(EnhanceFailure.MODEL_FAILED)
                    }
                }
                if (elements > buffer.remaining().toLong() ||
                    buffer.remaining().toLong() > MAX_OUTPUT_ELEMENTS
                ) {
                    throw EnhanceModelException(EnhanceFailure.MODEL_FAILED)
                }
                val data = FloatArray(buffer.remaining())
                buffer.get(data)
                data to outShape
            }
        } finally {
            runCatching { tensor?.close() }
        }
    }

    /** Must be called under [sessionMutex]. */
    private fun sessionLocked(kind: String, forceCpu: Boolean = false): CachedSession {
        val file = packManager.modelFile(kind)
            ?: throw EnhanceModelException(EnhanceFailure.PACK_MISSING)
        val key = "${file.absolutePath}|${file.length()}|${file.lastModified()}"
        val generation: Int
        val cpuOnly: Boolean
        synchronized(sessions) {
            generation = sessionGeneration
            cpuOnly = forceCpu || cpuFallbackKeys[kind] == key
            sessions[kind]?.let { existing ->
                if (existing.key == key && (!cpuOnly || !existing.withXnnpack)) {
                    return existing
                }
                sessions.remove(kind)
                closeCached(existing)
            }
        }
        val created = createSession(file, kind, allowXnnpack = !cpuOnly)
        val session = created.session
        val options = created.options
        val inputName = session.inputNames.firstOrNull()
        try {
            if (inputName == null) {
                throw EnhanceModelException(EnhanceFailure.PACK_INVALID)
            }
            validateModelIo(kind, session, inputName)
        } catch (e: Throwable) {
            runCatching { session.close() }
            runCatching { options.close() }
            throw e
        }
        val inputShape = (session.inputInfo[inputName]?.info as? TensorInfo)?.shape?.copyOf()
        val cached = CachedSession(
            key,
            session,
            options,
            inputName,
            inputShape,
            created.withXnnpack,
        )
        synchronized(sessions) {
            if (generation != sessionGeneration) {
                // close() ran while the session was being created (pack
                // deleted): discard instead of caching a session backed by
                // deleted files.
                closeCached(cached)
                throw EnhanceModelException(EnhanceFailure.PACK_MISSING)
            }
            sessions[kind] = cached
        }
        return cached
    }

    private fun closeCached(cached: CachedSession) {
        runCatching { cached.session.close() }
        // Options outlive the session and are released only after it.
        runCatching { cached.options.close() }
    }

    /**
     * Creates a session plus the [OrtSession.SessionOptions] that must be
     * retained alongside it (see [CachedSession]). On failure the options
     * are closed here and nothing leaks to the caller.
     */
    private class CreatedSession(
        val session: OrtSession,
        val options: OrtSession.SessionOptions,
        val withXnnpack: Boolean,
    )

    private fun createSession(
        file: File,
        kind: String,
        allowXnnpack: Boolean,
    ): CreatedSession {
        val environment = OrtEnvironment.getEnvironment()
        val threads = min(4, Runtime.getRuntime().availableProcessors()).coerceAtLeast(1)
        fun options(withXnnpack: Boolean): OrtSession.SessionOptions {
            val sessionOptions = OrtSession.SessionOptions()
            try {
                if (withXnnpack) {
                    // XNNPACK runs its own thread pool; ORT intra-op threads
                    // on top would oversubscribe the cores.
                    sessionOptions.setIntraOpNumThreads(1)
                    sessionOptions.addXnnpack(mapOf("intra_op_num_threads" to threads.toString()))
                } else {
                    sessionOptions.setIntraOpNumThreads(threads)
                }
                // Predictable memory on phones: no CPU arena growth.
                runCatching { sessionOptions.setCPUArenaAllocator(false) }
                if (kind == KIND_COLORIZE) {
                    // Publisher requirement for the int8 DDColor graph:
                    // without it ORT rewrites the QDQ nodes and colors
                    // degrade. Colorize session only; ESRGAN is fp32.
                    runCatching { sessionOptions.addConfigEntry("session.disable_quant_qdq", "1") }
                }
            } catch (e: Throwable) {
                runCatching { sessionOptions.close() }
                throw e
            }
            return sessionOptions
        }
        fun create(withXnnpack: Boolean): CreatedSession {
            val sessionOptions = options(withXnnpack)
            try {
                return CreatedSession(
                    environment.createSession(file.absolutePath, sessionOptions),
                    sessionOptions,
                    withXnnpack,
                )
            } catch (e: Throwable) {
                runCatching { sessionOptions.close() }
                throw e
            }
        }
        if (!allowXnnpack) {
            return try {
                create(withXnnpack = false)
            } catch (e: Throwable) {
                if (e is OutOfMemoryError) throw e
                throw EnhanceModelException(EnhanceFailure.PACK_INVALID, e)
            }
        }
        return try {
            create(withXnnpack = true)
        } catch (e: Throwable) {
            if (e is OutOfMemoryError) throw e
            try {
                create(withXnnpack = false)
            } catch (fallbackError: Throwable) {
                if (fallbackError is OutOfMemoryError) throw fallbackError
                throw EnhanceModelException(EnhanceFailure.PACK_INVALID, fallbackError)
            }
        }
    }

    /**
     * Model contract validation at session creation: float32 in/out,
     * NCHW input with batch 1/dynamic, expected channels, square
     * static size within bounds and matching the manifest inputSize,
     * and an output channel count the parsers understand. Anything
     * else is PACK_INVALID here instead of a cryptic inference failure
     * (or silent wrong-shape feeding) on the first page.
     */
    private fun validateModelIo(kind: String, session: OrtSession, inputName: String) {
        fun invalid(): Nothing =
            throw EnhanceModelException(EnhanceFailure.PACK_INVALID)

        val inputInfo = session.inputInfo[inputName]?.info as? TensorInfo ?: invalid()
        if (inputInfo.type != OnnxJavaType.FLOAT) invalid()
        val shape = inputInfo.shape
        if (shape.size != 4) invalid()
        if (shape[0] != 1L && shape[0] != -1L) invalid()
        val expectedInputChannels = if (kind == KIND_COLORIZE) {
            setOf(1L, 3L)
        } else {
            setOf(3L)
        }
        if (shape[1] !in expectedInputChannels) invalid()
        val height = shape[2]
        val width = shape[3]
        for (dim in listOf(height, width)) {
            if (dim != -1L && dim !in 1..MAX_STATIC_INPUT) invalid()
        }
        if (height > 0 && width > 0) {
            if (height != width) invalid()
            if (height !in MIN_STATIC_INPUT..MAX_STATIC_INPUT) invalid()
            val manifestInputSize = packManager.modelEntry(kind)?.inputSize
            if (manifestInputSize != null && manifestInputSize.toLong() != height) {
                invalid()
            }
        }

        val outputName = session.outputNames.firstOrNull() ?: invalid()
        val outputInfo = session.outputInfo[outputName]?.info as? TensorInfo ?: invalid()
        if (outputInfo.type != OnnxJavaType.FLOAT) invalid()
        val outShape = outputInfo.shape
        val outDims = when {
            outShape.size == 4 -> {
                if (outShape[0] != 1L && outShape[0] != -1L) invalid()
                outShape.drop(1)
            }

            outShape.size == 3 -> outShape.toList()

            else -> invalid()
        }
        val expectedOutputChannels = if (kind == KIND_COLORIZE) {
            setOf(2L, 3L)
        } else {
            setOf(3L)
        }
        if (outDims[0] !in expectedOutputChannels) invalid()
        for (dim in outDims.drop(1)) {
            if (dim != -1L && dim !in 1..MAX_OUTPUT_DIMENSION) invalid()
        }
    }

    /**
     * Static square input edge from the model's declared shape, if it has
     * one. Edges outside 32..1024 are treated as dynamic/unsupported: a
     * larger static square would force multi-megapixel tile tensors, and
     * feeding it tile-sized input fails cleanly as MODEL_FAILED instead.
     */
    private suspend fun staticInputSize(kind: String): Int? {
        val shape = sessionMutex.withLock { sessionLocked(kind).inputShape } ?: return null
        if (shape.size != 4) return null
        val height = shape[2]
        val width = shape[3]
        return if (height == width && height in 32..1024) height.toInt() else null
    }

    private suspend fun staticInputChannels(kind: String): Int? {
        val shape = sessionMutex.withLock { sessionLocked(kind).inputShape } ?: return null
        if (shape.size != 4) return null
        val channels = shape[1]
        return if (channels == 1L || channels == 3L) channels.toInt() else null
    }

    /**
     * Releases cached sessions (and their retained options). Wired to
     * pack deletion via `ModelPackManager.onPackDeleted`. Safe to call
     * anytime, including mid-inference: the generation is invalidated
     * synchronously and the actual close is deferred behind
     * [sessionMutex], so a live session is never closed under a
     * running inference. A session created after this call (pack
     * reinstalled) may also be closed by the deferred pass; the next
     * inference simply recreates it.
     */
    fun close() {
        synchronized(sessions) { sessionGeneration++ }
        closeScope.launch {
            sessionMutex.withLock {
                val cached = synchronized(sessions) {
                    val all = sessions.values.toList()
                    sessions.clear()
                    all
                }
                cached.forEach { closeCached(it) }
            }
        }
    }

    private fun bilinear(v00: Float, v10: Float, v01: Float, v11: Float, wx: Float, wy: Float): Float {
        val top = v00 * (1f - wx) + v10 * wx
        val bottom = v01 * (1f - wx) + v11 * wx
        return top * (1f - wy) + bottom * wy
    }

    companion object {
        const val KIND_COLORIZE = "colorize"
        const val KIND_UPSCALE = "upscale"
        private const val ALPHA_MASK = -0x1000000
        private const val LETTERBOX_GREY = -0x7F7F80 // 0xFF808080
        private const val DEFAULT_COLORIZE_INPUT = 512
        private const val MIN_STATIC_INPUT = 32L
        private const val MAX_STATIC_INPUT = 1024L
        private const val MAX_CHROMA_WIDTH = 1024
        private const val MAX_CHROMA_PIXELS = 2_000_000
        private const val TILE_SIZE = 256
        private const val TILE_OVERLAP = 16
        private const val TARGET_UPSCALE_FACTOR = 2f
        private const val MAX_UPSCALE_PIXELS = 16_000_000
        private const val MAX_BAND_ROWS = 512
        private const val MIN_BAND_ROWS = 64

        // sums (3 floats) + weights (1 float) + band pixels (1 int) per pixel.
        private const val BAND_BYTES_PER_PIXEL = 20
        private const val MAX_BAND_BYTES = 64L * 1024 * 1024
        private const val MAX_OUTPUT_CHANNELS = 16L
        private const val MAX_OUTPUT_DIMENSION = 65_536L
        private const val MAX_OUTPUT_PLANE_PIXELS = 64_000_000L

        // Total float cap checked before copying an output off the tensor:
        // a 3-channel plane is therefore effectively capped near 21MP,
        // far above any tile/slice output these models produce.
        private const val MAX_OUTPUT_ELEMENTS = 64_000_000L
    }
}
