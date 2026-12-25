package eu.kanade.tachiyomi.ui.reader.translate

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import tachiyomi.domain.ai.VerseTranslateBubble
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.min

/**
 * Renders translation patches directly into a copy of the page bitmap:
 * each bubble box is covered with a rounded rect filled with the median
 * color sampled from the box border (white speech bubbles stay white,
 * colored narration boxes keep their color), then the translation is
 * typeset centered inside with an auto-fitted bold font.
 *
 * Baking patches into the bitmap is what makes the overlay track zoom,
 * pan and scrolling exactly in both pager and webtoon viewers.
 */
object TranslateOverlayRenderer {

    private const val MAX_RENDER_PIXELS = 16_000_000L

    /**
     * Returns JPEG bytes with patches baked in, or null on any failure
     * (including OOM) so the caller shows the original page untouched.
     * Decoded/rendered bitmaps are capped at [MAX_RENDER_PIXELS] and every
     * intermediate is recycled in finally.
     */
    fun render(imageBytes: ByteArray, bubbles: List<VerseTranslateBubble>, rtl: Boolean): ByteArray? {
        var decoded: Bitmap? = null
        var bitmap: Bitmap? = null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while ((bounds.outWidth / sample).toLong() * (bounds.outHeight / sample) >
                MAX_RENDER_PIXELS
            ) {
                sample *= 2
            }
            val decodedBitmap = BitmapFactory.decodeByteArray(
                imageBytes,
                0,
                imageBytes.size,
                BitmapFactory.Options().apply { inSampleSize = sample },
            ) ?: return null
            decoded = decodedBitmap
            val renderBitmap = decodedBitmap.copy(Bitmap.Config.ARGB_8888, true) ?: return null
            bitmap = renderBitmap
            if (renderBitmap !== decodedBitmap) {
                decodedBitmap.recycle()
                decoded = null
            }

            val canvas = Canvas(renderBitmap)
            for (bubble in bubbles) {
                if (bubble.translation.isBlank() || bubble.w <= 0 || bubble.h <= 0) continue
                drawBubble(canvas, renderBitmap, bubble, rtl)
            }

            val out = ByteArrayOutputStream()
            if (!renderBitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)) return null
            out.toByteArray().takeIf { it.isNotEmpty() }
        } catch (_: Throwable) {
            // Rendering must never crash the reader or hide the page:
            // any failure (decode, OOM, canvas) falls back to the original.
            null
        } finally {
            bitmap?.recycle()
            if (decoded !== bitmap) decoded?.recycle()
        }
    }

    private fun drawBubble(canvas: Canvas, bitmap: Bitmap, bubble: VerseTranslateBubble, rtl: Boolean) {
        val isSfx = bubble.kind.equals("sfx", ignoreCase = true)
        val rect = TranslateLogic.mapBox(
            x = bubble.x,
            y = bubble.y,
            w = bubble.w,
            h = bubble.h,
            imageWidth = bitmap.width,
            imageHeight = bitmap.height,
            expandFraction = if (isSfx) 0.08f else 0.18f,
        )
        val left = rect[0]
        val top = rect[1]
        val right = rect[2]
        val bottom = rect[3]
        val boxWidth = right - left
        val boxHeight = bottom - top
        if (boxWidth < 8f || boxHeight < 8f) return

        val fill = sampleBorderColor(bitmap, left, top, right, bottom)
        val patchPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fill
            alpha = 247 // ~0.97
            style = Paint.Style.FILL
        }
        val radius = min(boxWidth, boxHeight) * 0.22f
        canvas.drawRoundRect(RectF(left, top, right, bottom), radius, radius, patchPaint)

        val luminance = (0.299 * Color.red(fill) + 0.587 * Color.green(fill) + 0.114 * Color.blue(fill)) / 255.0
        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (luminance > 0.55) Color.BLACK else Color.WHITE
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            if (isSfx) textSkewX = -0.15f
        }

        val innerWidth = max(8, (boxWidth * 0.92f).toInt())
        val innerHeight = boxHeight * 0.92f
        val maxSize = boxHeight * if (isSfx) 0.62f else 0.8f
        val minSize = max(7f, bitmap.width * 0.011f)

        fun layoutFor(size: Float): StaticLayout {
            textPaint.textSize = size
            return StaticLayout.Builder
                .obtain(bubble.translation, 0, bubble.translation.length, textPaint, innerWidth)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setTextDirection(
                    if (rtl) TextDirectionHeuristics.RTL else TextDirectionHeuristics.FIRSTSTRONG_LTR,
                )
                .setLineSpacing(0f, 1.0f)
                .setIncludePad(false)
                .build()
        }

        val fitted = TranslateLogic.fitTextSize(
            minSize = minSize,
            maxSize = max(maxSize, minSize),
            boxHeight = innerHeight,
            heightFor = { size -> layoutFor(size).height.toFloat() },
        )
        val layout = layoutFor(fitted)
        canvas.save()
        // StaticLayout handles bidi shaping (Arabic/Urdu RTL) itself;
        // centering the block inside the patch is direction-agnostic.
        canvas.translate(left + (boxWidth - innerWidth) / 2f, top + (boxHeight - layout.height) / 2f)
        layout.draw(canvas)
        canvas.restore()
    }

    /** Median per-channel color of pixels sampled along the box border. */
    private fun sampleBorderColor(bitmap: Bitmap, left: Float, top: Float, right: Float, bottom: Float): Int {
        val reds = ArrayList<Int>()
        val greens = ArrayList<Int>()
        val blues = ArrayList<Int>()
        val steps = 24
        fun sample(x: Float, y: Float) {
            val px = x.toInt().coerceIn(0, bitmap.width - 1)
            val py = y.toInt().coerceIn(0, bitmap.height - 1)
            val pixel = bitmap.getPixel(px, py)
            reds.add(Color.red(pixel))
            greens.add(Color.green(pixel))
            blues.add(Color.blue(pixel))
        }
        for (i in 0..steps) {
            val fraction = i / steps.toFloat()
            val x = left + (right - left) * fraction
            val y = top + (bottom - top) * fraction
            sample(x, top)
            sample(x, bottom)
            sample(left, y)
            sample(right, y)
        }
        if (reds.isEmpty()) return Color.WHITE
        fun median(values: ArrayList<Int>): Int = values.sorted()[values.size / 2]
        return Color.rgb(median(reds), median(greens), median(blues))
    }
}
