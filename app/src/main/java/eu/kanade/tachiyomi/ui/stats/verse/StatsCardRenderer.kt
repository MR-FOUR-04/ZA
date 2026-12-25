package eu.kanade.tachiyomi.ui.stats.verse

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import eu.kanade.tachiyomi.data.saver.Image
import eu.kanade.tachiyomi.data.saver.ImageSaver
import eu.kanade.tachiyomi.data.saver.Location
import eu.kanade.tachiyomi.util.system.toShareIntent
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.ByteArrayOutputStream

/**
 * Navy/gold share-card renderer for weekly reports and Wrapped, matching
 * the share-panel card identity (#02081A, golden winged-V, asgardverse.com).
 * Text is drawn with Western digits as supplied by callers.
 */
object StatsCardRenderer {

    private val NAVY = Color.parseColor("#02081A")
    private val GOLD = Color.parseColor("#E8B84B")
    private val WHITE = Color.WHITE
    private val MUTED = Color.parseColor("#9AA7C7")

    data class CardLine(
        val label: String,
        val value: String,
    )

    /**
     * Renders a card. [width]x[height] is 1080x1350 for weekly summary and
     * 1080x1920 (9:16 story) for Wrapped.
     */
    fun render(
        width: Int,
        height: Int,
        title: String,
        subtitle: String,
        headlineValue: String,
        headlineLabel: String,
        lines: List<CardLine>,
        personaLabel: String? = null,
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(NAVY)

        val goldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = GOLD
            style = Paint.Style.FILL
        }
        // Golden winged-V mark, top center.
        drawWingedV(canvas, width / 2f, height * 0.07f, width * 0.16f, goldPaint)

        val titlePaint = textPaint(WHITE, width * 0.062f, bold = true)
        val subtitlePaint = textPaint(MUTED, width * 0.036f, bold = false)
        val headlinePaint = textPaint(GOLD, width * 0.14f, bold = true)
        val headlineLabelPaint = textPaint(WHITE, width * 0.04f, bold = false)
        val labelPaint = textPaint(MUTED, width * 0.038f, bold = false)
        val valuePaint = textPaint(WHITE, width * 0.046f, bold = true)
        val personaPaint = textPaint(GOLD, width * 0.05f, bold = true)
        val footerPaint = textPaint(MUTED, width * 0.034f, bold = false)

        var y = height * 0.20f
        canvas.drawText(ellipsize(title, titlePaint, width * 0.88f), width / 2f, y, titlePaint)
        y += height * 0.045f
        canvas.drawText(ellipsize(subtitle, subtitlePaint, width * 0.88f), width / 2f, y, subtitlePaint)

        y += height * 0.13f
        canvas.drawText(headlineValue, width / 2f, y, headlinePaint)
        y += height * 0.05f
        canvas.drawText(headlineLabel, width / 2f, y, headlineLabelPaint)

        y += height * 0.07f
        val leftX = width * 0.12f
        val rightX = width * 0.88f
        val rowHeight = height * 0.062f
        for (line in lines.take(6)) {
            labelPaint.textAlign = Paint.Align.LEFT
            valuePaint.textAlign = Paint.Align.RIGHT
            canvas.drawText(
                ellipsize(line.label, labelPaint, width * 0.5f),
                leftX,
                y,
                labelPaint,
            )
            canvas.drawText(
                ellipsize(line.value, valuePaint, width * 0.34f),
                rightX,
                y,
                valuePaint,
            )
            y += rowHeight
        }

        if (!personaLabel.isNullOrBlank()) {
            y += height * 0.03f
            personaPaint.textAlign = Paint.Align.CENTER
            canvas.drawText(
                ellipsize(personaLabel, personaPaint, width * 0.88f),
                width / 2f,
                y,
                personaPaint,
            )
        }

        footerPaint.textAlign = Paint.Align.CENTER
        canvas.drawText("Verse — asgardverse.com", width / 2f, height * 0.955f, footerPaint)
        return bitmap
    }

    /** Saves to cache and opens the system share sheet. */
    suspend fun share(context: Context, bitmap: Bitmap, name: String) {
        val bytes = ByteArrayOutputStream().use { stream ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
            stream.toByteArray()
        }
        val uri = Injekt.get<ImageSaver>().save(
            Image.Page(
                inputStream = { bytes.inputStream() },
                name = name,
                location = Location.Cache,
            ),
        )
        context.startActivity(uri.toShareIntent(context))
    }

    fun formatDuration(activeSeconds: Long): String {
        val hours = activeSeconds / 3600
        val minutes = (activeSeconds % 3600) / 60
        return if (hours > 0) "${hours}h ${minutes}m" else "${minutes}m"
    }

    private fun textPaint(color: Int, size: Float, bold: Boolean): Paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = size
            textAlign = Paint.Align.CENTER
            typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }

    private fun ellipsize(text: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        var trimmed = text
        while (trimmed.isNotEmpty() && paint.measureText("$trimmed…") > maxWidth) {
            trimmed = trimmed.dropLast(1)
        }
        return "$trimmed…"
    }

    private fun drawWingedV(canvas: Canvas, centerX: Float, centerY: Float, size: Float, paint: Paint) {
        val half = size / 2f
        val path = Path().apply {
            // Left wing + V body + right wing, single filled silhouette.
            moveTo(centerX - half * 1.6f, centerY - half * 0.55f)
            lineTo(centerX - half * 0.35f, centerY - half * 0.1f)
            lineTo(centerX - half * 0.55f, centerY - half * 0.75f)
            lineTo(centerX, centerY + half * 0.75f)
            lineTo(centerX + half * 0.55f, centerY - half * 0.75f)
            lineTo(centerX + half * 0.35f, centerY - half * 0.1f)
            lineTo(centerX + half * 1.6f, centerY - half * 0.55f)
            lineTo(centerX + half * 0.5f, centerY + half * 0.15f)
            lineTo(centerX, centerY + half * 1.05f)
            lineTo(centerX - half * 0.5f, centerY + half * 0.15f)
            close()
        }
        canvas.drawPath(path, paint)
    }
}
