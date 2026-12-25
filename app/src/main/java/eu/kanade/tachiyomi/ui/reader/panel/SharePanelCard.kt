package eu.kanade.tachiyomi.ui.reader.panel

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.content.getSystemService
import eu.kanade.presentation.components.AdaptiveSheet
import eu.kanade.tachiyomi.data.saver.Image
import eu.kanade.tachiyomi.data.saver.ImageSaver
import eu.kanade.tachiyomi.data.saver.Location
import eu.kanade.tachiyomi.util.system.toShareIntent
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tachiyomi.domain.ai.VerseTranslateBubble
import tachiyomi.domain.panel.PanelCropRect
import tachiyomi.domain.panel.PanelIdentity
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_copy_to_clipboard
import tachiyomi.i18n.action_save
import tachiyomi.i18n.action_share
import tachiyomi.i18n.verse_enhance_ai_colored_tag
import tachiyomi.i18n.verse_panel_caption
import tachiyomi.i18n.verse_panel_chapter_page
import tachiyomi.i18n.verse_panel_copied
import tachiyomi.i18n.verse_panel_crop_drag
import tachiyomi.i18n.verse_panel_crop_drag_hint
import tachiyomi.i18n.verse_panel_crop_label
import tachiyomi.i18n.verse_panel_crop_smart
import tachiyomi.i18n.verse_panel_crop_viewport
import tachiyomi.i18n.verse_panel_crop_whole
import tachiyomi.i18n.verse_panel_image_unavailable
import tachiyomi.i18n.verse_panel_quote_from_bubble
import tachiyomi.i18n.verse_panel_quote_hint
import tachiyomi.i18n.verse_panel_quote_label
import tachiyomi.i18n.verse_panel_saved
import tachiyomi.i18n.verse_panel_share_failed
import tachiyomi.i18n.verse_panel_share_title
import tachiyomi.i18n.verse_panel_show_title
import tachiyomi.i18n.verse_panel_smart_unavailable
import tachiyomi.i18n.verse_panel_spoiler_blur
import tachiyomi.i18n.verse_panel_style_dark
import tachiyomi.i18n.verse_panel_style_gold
import tachiyomi.i18n.verse_panel_style_label
import tachiyomi.i18n.verse_panel_viewport_unavailable
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Everything the share-panel editor needs, prepared by the reader.
 * [pageBytes] is the original page image; [translatedBytes] is the
 * same page with translation patches baked in when cached bubbles
 * exist; [viewportBitmap] is a capture of the visible viewer area.
 * No source id or URL is carried here — the card and its caption only
 * ever name the work, chapter, and page.
 */
class PanelShareRequest(
    val title: String,
    val chapterNumber: Double,
    val pageIndex: Int,
    val pageBytes: ByteArray?,
    val translatedBytes: ByteArray?,
    val viewportBitmap: Bitmap?,
    val bubbles: List<VerseTranslateBubble>,

    /** Page was AI-colorized by Enhance; card + caption carry the tag. */
    val aiColored: Boolean = false,

    /**
     * The [viewportBitmap] capture itself shows the AI-colorized
     * page. Defaults false: a capture can predate the enhanced
     * paint (original shows first) or Enhance can fail on screen
     * while share preparation succeeds, so [aiColored] alone never
     * proves the viewport is colorized. Only set when the caller
     * can prove the captured pixels are the colorized rendering.
     */
    val viewportAiColored: Boolean = false,
) {
    val chapterLabel: String
        get() = if (chapterNumber >= 0) {
            PanelIdentity.formatChapterNumber(chapterNumber)
        } else {
            ""
        }

    val deepLink: String
        get() = PanelIdentity.deepLink(title, chapterNumber, pageIndex)
}

enum class PanelCropMode { WHOLE, VIEWPORT, DRAG, SMART }
enum class PanelCardStyle { DARK, GOLD }

data class PanelCardOptions(
    val crop: PanelCropRect = PanelCropRect.WHOLE_PAGE,
    val showTitle: Boolean = true,
    val spoilerBlur: Boolean = false,
    val quote: String = "",
    val style: PanelCardStyle = PanelCardStyle.DARK,
    val title: String = "",
    val chapterPageText: String = "",

    /** Localized AI-colored tag drawn in the footer; empty = none. */
    val aiColoredTag: String = "",
)

/**
 * Renders the shareable panel card: the cropped panel at 1080px wide
 * over a deep-navy (#02081A) or gold frame, optional quote line, and a
 * footer with the golden winged-V mark, title, chapter/page, and
 * "Verse · asgardverse.com". Western digits are the caller's job
 * (chapter/page text arrives pre-formatted).
 */
object PanelCardRenderer {

    const val CARD_WIDTH = 1080
    private const val MAX_IMAGE_HEIGHT = 2048
    private const val FOOTER_HEIGHT = 168
    private const val NAVY = 0xFF02081A.toInt()
    private const val GOLD = 0xFFC9A227.toInt()
    private const val GOLD_LIGHT = 0xFFE8C766.toInt()

    fun decodeSampled(bytes: ByteArray, maxDimension: Int = 2048): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > maxDimension) {
            sample *= 2
        }
        return BitmapFactory.decodeByteArray(
            bytes,
            0,
            bytes.size,
            BitmapFactory.Options().apply { inSampleSize = sample },
        )
    }

    fun render(source: Bitmap, options: PanelCardOptions): Bitmap {
        val pixels = options.crop.toPixels(source.width, source.height)
        var panel = Bitmap.createBitmap(source, pixels[0], pixels[1], pixels[2], pixels[3])
        if (options.spoilerBlur) {
            val blurred = blur(panel)
            // Whole-page crop may alias the caller's bitmap:
            // never recycle it, only our own crop copy.
            if (blurred !== panel && panel !== source) panel.recycle()
            panel = blurred
        }
        // Fit the panel inside 1080 x MAX_IMAGE_HEIGHT, never upscale
        // past 1080 wide; tall webtoon slices shrink to fit height.
        val scale = min(
            CARD_WIDTH.toFloat() / panel.width,
            MAX_IMAGE_HEIGHT.toFloat() / panel.height,
        )
        val imageWidth = max(1, (panel.width * scale).roundToInt())
        val imageHeight = max(1, (panel.height * scale).roundToInt())

        // Spoiler blur hides the quote too: a quoted line is the
        // spoiler in text form.
        val quote = if (options.spoilerBlur) "" else options.quote.trim().take(120)
        val quoteHeight = if (quote.isEmpty()) 0 else 132
        val cardHeight = imageHeight + quoteHeight + FOOTER_HEIGHT
        val card = Bitmap.createBitmap(CARD_WIDTH, cardHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(card)
        val gold = options.style == PanelCardStyle.GOLD
        canvas.drawColor(if (gold) GOLD else NAVY)

        val imageLeft = (CARD_WIDTH - imageWidth) / 2f
        canvas.drawBitmap(
            panel,
            null,
            RectF(imageLeft, 0f, imageLeft + imageWidth, imageHeight.toFloat()),
            Paint(Paint.FILTER_BITMAP_FLAG),
        )
        // Whole-page crop can return the source bitmap itself;
        // recycling it would kill the caller's page/preview.
        if (panel !== source) panel.recycle()

        var cursorY = imageHeight.toFloat()
        if (quote.isNotEmpty()) {
            val quotePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (gold) NAVY else Color.WHITE
                textSize = 42f
                typeface = Typeface.create(Typeface.SERIF, Typeface.ITALIC)
                textAlign = Paint.Align.CENTER
            }
            drawWrappedCentered(
                canvas = canvas,
                text = "“$quote”",
                paint = quotePaint,
                centerX = CARD_WIDTH / 2f,
                top = cursorY + 24f,
                maxWidth = CARD_WIDTH - 128f,
                maxLines = 2,
            )
            cursorY += quoteHeight
        }

        drawFooter(canvas, cursorY, gold, options)
        return card
    }

    private fun drawFooter(
        canvas: Canvas,
        top: Float,
        gold: Boolean,
        options: PanelCardOptions,
    ) {
        val footerPaint = Paint().apply { color = if (gold) GOLD else NAVY }
        canvas.drawRect(0f, top, CARD_WIDTH.toFloat(), top + FOOTER_HEIGHT, footerPaint)
        // Hairline separating panel from footer.
        val linePaint = Paint().apply { color = if (gold) NAVY else GOLD }
        canvas.drawRect(0f, top, CARD_WIDTH.toFloat(), top + 4f, linePaint)

        drawWingedV(
            canvas = canvas,
            left = 44f,
            top = top + 34f,
            size = 100f,
            color = if (gold) NAVY else GOLD_LIGHT,
        )

        val textColor = if (gold) NAVY else Color.WHITE
        val subColor = if (gold) NAVY else GOLD_LIGHT
        // Spoiler blur also hides footer title/chapter/page: the
        // card must not name what it is blurring. Brand stays.
        val showTitle = options.showTitle && !options.spoilerBlur
        var textY = top + 74f
        if (showTitle && options.title.isNotBlank()) {
            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = textColor
                textSize = 44f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            canvas.drawText(
                ellipsize(options.title, titlePaint, CARD_WIDTH - 340f),
                176f,
                textY,
                titlePaint,
            )
            textY += 52f
        }
        if (showTitle && options.chapterPageText.isNotBlank()) {
            val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = subColor
                textSize = 36f
            }
            canvas.drawText(options.chapterPageText, 176f, textY, subPaint)
        }

        if (options.aiColoredTag.isNotBlank()) {
            val tagPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = subColor
                textSize = 26f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            canvas.drawText(
                ellipsize(options.aiColoredTag, tagPaint, CARD_WIDTH - 340f),
                176f,
                top + FOOTER_HEIGHT - 14f,
                tagPaint,
            )
        }

        val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textColor
            textSize = 40f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText("Verse", CARD_WIDTH - 44f, top + 74f, brandPaint)
        val sitePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = subColor
            textSize = 32f
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText("asgardverse.com", CARD_WIDTH - 44f, top + 122f, sitePaint)
    }

    /** Golden winged-V mark: a bold V with two wing strokes per side. */
    private fun drawWingedV(canvas: Canvas, left: Float, top: Float, size: Float, color: Int) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.STROKE
            strokeWidth = size * 0.13f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val v = Path().apply {
            moveTo(left + size * 0.18f, top + size * 0.08f)
            lineTo(left + size * 0.5f, top + size * 0.92f)
            lineTo(left + size * 0.82f, top + size * 0.08f)
        }
        canvas.drawPath(v, paint)
        paint.strokeWidth = size * 0.07f
        for (i in 0..1) {
            val wingY = top + size * (0.22f + i * 0.2f)
            val wing = Path().apply {
                moveTo(left + size * 0.16f, wingY)
                lineTo(left - size * 0.02f, wingY - size * 0.1f)
                moveTo(left + size * 0.84f, wingY)
                lineTo(left + size * 1.02f, wingY - size * 0.1f)
            }
            canvas.drawPath(wing, paint)
        }
    }

    /** Strong spoiler blur: shrink hard, scale back, darken. */
    fun blur(source: Bitmap): Bitmap {
        val smallWidth = max(8, source.width / 28)
        val smallHeight = max(8, source.height / 28)
        val small = Bitmap.createScaledBitmap(source, smallWidth, smallHeight, true)
        var blurred = Bitmap.createScaledBitmap(small, source.width, source.height, true)
        if (small !== source && small !== blurred) small.recycle()
        // Tiny sources can alias all the way through
        // createScaledBitmap; drawing the dark overlay must never
        // mutate the caller's bitmap, so force a copy then.
        if (blurred === source) {
            blurred = source.copy(Bitmap.Config.ARGB_8888, true)
        }
        val canvas = Canvas(blurred)
        canvas.drawColor(Color.argb(70, 2, 8, 26))
        return blurred
    }

    private fun drawWrappedCentered(
        canvas: Canvas,
        text: String,
        paint: Paint,
        centerX: Float,
        top: Float,
        maxWidth: Float,
        maxLines: Int,
    ) {
        val words = text.split(" ")
        val lines = mutableListOf<String>()
        var current = ""
        for (word in words) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (paint.measureText(candidate) <= maxWidth || current.isEmpty()) {
                current = candidate
            } else {
                lines += current
                current = word
                if (lines.size == maxLines) break
            }
        }
        if (lines.size < maxLines && current.isNotEmpty()) lines += current
        val lineHeight = paint.textSize * 1.25f
        lines.take(maxLines).forEachIndexed { index, line ->
            val shown = if (index == maxLines - 1) {
                ellipsize(line, paint, maxWidth)
            } else {
                line
            }
            canvas.drawText(shown, centerX, top + lineHeight * (index + 1) - 10f, paint)
        }
    }

    private fun ellipsize(text: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        var end = text.length
        while (end > 0 && paint.measureText(text.substring(0, end) + "…") > maxWidth) {
            end--
        }
        return text.substring(0, end).trimEnd() + "…"
    }

    fun toPngBytes(bitmap: Bitmap): ByteArray {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        return out.toByteArray()
    }
}

/**
 * Editor sheet for the share-panel card: crop mode (whole page /
 * visible part / drag-select / smart crop from cached translation
 * bubbles), title + spoiler-blur toggles, optional quote line (free
 * text or lifted from a translated bubble), Dark/Gold style, live
 * preview, and Share / Save / Copy with a caption carrying the
 * public deep link.
 */
@Composable
fun SharePanelSheet(
    request: PanelShareRequest,
    onDismissRequest: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Decode off the main thread: a full page decode in
    // composition janks the sheet opening.
    val pageBitmap by produceState<Bitmap?>(null, request) {
        value = withContext(Dispatchers.Default) {
            (request.translatedBytes ?: request.pageBytes)?.let {
                PanelCardRenderer.decodeSampled(it)
            }
        }
    }
    val smartCrop = remember(request) {
        PanelCropRect.smartCrop(
            request.bubbles.map { intArrayOf(it.x, it.y, it.w, it.h) },
        )
    }
    val bubbleQuote = remember(request) {
        request.bubbles
            .map { it.translation.ifBlank { it.original }.trim() }
            .filter { it.length in 4..120 }
            .maxByOrNull { it.length }
    }

    var cropMode by remember { mutableStateOf(PanelCropMode.WHOLE) }
    var dragRect by remember { mutableStateOf(PanelCropRect(0.15f, 0.2f, 0.85f, 0.7f)) }
    var showTitle by remember { mutableStateOf(true) }
    var spoilerBlur by remember { mutableStateOf(false) }
    var quote by remember { mutableStateOf("") }
    var style by remember { mutableStateOf(PanelCardStyle.DARK) }
    var busy by remember { mutableStateOf(false) }

    val activeBitmap: Bitmap? = when (cropMode) {
        PanelCropMode.VIEWPORT -> request.viewportBitmap ?: pageBitmap
        else -> pageBitmap
    }
    val activeCrop: PanelCropRect = when (cropMode) {
        PanelCropMode.WHOLE, PanelCropMode.VIEWPORT -> PanelCropRect.WHOLE_PAGE
        PanelCropMode.DRAG -> dragRect
        PanelCropMode.SMART -> smartCrop ?: PanelCropRect.WHOLE_PAGE
    }

    val chapterPageText = stringResource(
        MR.strings.verse_panel_chapter_page,
        request.chapterLabel.ifBlank { "?" },
        request.pageIndex + 1,
    )
    val fullCaption = stringResource(
        MR.strings.verse_panel_caption,
        request.title,
        request.chapterLabel.ifBlank { "?" },
        request.pageIndex + 1,
        request.deepLink,
    )
    // Title toggle off or spoiler blur: the caption must not name
    // the work — and neither may the link (slug + ?t= carry it).
    // Tag only what is actually shared: page modes share the
    // (possibly colorized) page bitmap, but a viewport capture is
    // tagged only when the capture itself is proven colorized.
    // Viewport mode falling back to the page bitmap keeps the
    // page tag, since that is the bitmap being shared.
    val sharingViewport = request.viewportBitmap != null &&
        activeBitmap === request.viewportBitmap
    val sharedAiColored = if (sharingViewport) {
        request.viewportAiColored
    } else {
        request.aiColored
    }
    val aiColoredTag = if (sharedAiColored) {
        stringResource(MR.strings.verse_enhance_ai_colored_tag)
    } else {
        ""
    }
    // The AI-colored tag is generic (names no work), so it stays on
    // the caption even under spoiler blur / hidden title.
    val baseCaption = if (showTitle && !spoilerBlur) {
        fullCaption
    } else {
        "Verse · asgardverse.com"
    }
    val caption = if (aiColoredTag.isNotBlank()) {
        baseCaption + "\n" + aiColoredTag
    } else {
        baseCaption
    }

    val imageUnavailable = stringResource(MR.strings.verse_panel_image_unavailable)
    val shareFailed = stringResource(MR.strings.verse_panel_share_failed)
    val savedText = stringResource(MR.strings.verse_panel_saved)
    val copiedText = stringResource(MR.strings.verse_panel_copied)
    val viewportUnavailableText = stringResource(MR.strings.verse_panel_viewport_unavailable)
    val smartUnavailableText = stringResource(MR.strings.verse_panel_smart_unavailable)

    val options = PanelCardOptions(
        crop = activeCrop,
        showTitle = showTitle,
        spoilerBlur = spoilerBlur,
        quote = quote,
        style = style,
        title = request.title,
        chapterPageText = chapterPageText,
        aiColoredTag = aiColoredTag,
    )

    val preview by produceState<Bitmap?>(null, activeBitmap, options) {
        value = activeBitmap?.let { bitmap ->
            withContext(Dispatchers.Default) {
                try {
                    PanelCardRenderer.render(bitmap, options)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }
        }
    }

    // Preview cards are ours alone; recycle the replaced one
    // instead of leaking a full card bitmap per option change.
    DisposableEffect(preview) {
        val card = preview
        onDispose { card?.recycle() }
    }
    DisposableEffect(pageBitmap) {
        val decoded = pageBitmap
        onDispose { decoded?.recycle() }
    }

    fun export(action: (ByteArray) -> Unit) {
        val bitmap = activeBitmap
        if (bitmap == null) {
            context.toast(imageUnavailable)
            return
        }
        if (busy) return
        busy = true
        scope.launch {
            val bytes = withContext(Dispatchers.Default) {
                try {
                    val card = PanelCardRenderer.render(bitmap, options)
                    PanelCardRenderer.toPngBytes(card).also { card.recycle() }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }
            busy = false
            if (bytes == null) {
                context.toast(shareFailed)
            } else {
                try {
                    action(bytes)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    context.toast(shareFailed)
                }
            }
        }
    }

    AdaptiveSheet(onDismissRequest = onDismissRequest) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(MR.strings.verse_panel_share_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )

            if (pageBitmap == null && request.viewportBitmap == null) {
                Text(
                    text = imageUnavailable,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            } else if (cropMode == PanelCropMode.DRAG && pageBitmap != null) {
                DragCropPreview(
                    bitmap = pageBitmap!!,
                    rect = dragRect,
                    onRectChange = { dragRect = it },
                )
                Text(
                    text = stringResource(MR.strings.verse_panel_crop_drag_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                preview?.let { card ->
                    Image(
                        bitmap = card.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp)
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                    )
                }
            }

            Text(
                text = stringResource(MR.strings.verse_panel_crop_label),
                style = MaterialTheme.typography.titleSmall,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = cropMode == PanelCropMode.WHOLE,
                    onClick = { cropMode = PanelCropMode.WHOLE },
                    label = { Text(stringResource(MR.strings.verse_panel_crop_whole)) },
                )
                FilterChip(
                    selected = cropMode == PanelCropMode.VIEWPORT,
                    onClick = {
                        if (request.viewportBitmap == null) {
                            context.toast(viewportUnavailableText)
                        } else {
                            cropMode = PanelCropMode.VIEWPORT
                        }
                    },
                    label = { Text(stringResource(MR.strings.verse_panel_crop_viewport)) },
                )
                FilterChip(
                    selected = cropMode == PanelCropMode.DRAG,
                    onClick = { cropMode = PanelCropMode.DRAG },
                    label = { Text(stringResource(MR.strings.verse_panel_crop_drag)) },
                )
                FilterChip(
                    selected = cropMode == PanelCropMode.SMART,
                    onClick = {
                        if (smartCrop == null) {
                            context.toast(smartUnavailableText)
                        } else {
                            cropMode = PanelCropMode.SMART
                        }
                    },
                    label = { Text(stringResource(MR.strings.verse_panel_crop_smart)) },
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(MR.strings.verse_panel_show_title))
                Switch(checked = showTitle, onCheckedChange = { showTitle = it })
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(MR.strings.verse_panel_spoiler_blur))
                Switch(checked = spoilerBlur, onCheckedChange = { spoilerBlur = it })
            }

            OutlinedTextField(
                value = quote,
                onValueChange = { quote = it.take(120) },
                label = { Text(stringResource(MR.strings.verse_panel_quote_label)) },
                placeholder = { Text(stringResource(MR.strings.verse_panel_quote_hint)) },
                supportingText = { Text("${quote.length} / 120") },
                singleLine = false,
                maxLines = 2,
                modifier = Modifier.fillMaxWidth(),
            )
            if (bubbleQuote != null && quote != bubbleQuote) {
                OutlinedButton(onClick = { quote = bubbleQuote }) {
                    Text(stringResource(MR.strings.verse_panel_quote_from_bubble))
                }
            }

            Text(
                text = stringResource(MR.strings.verse_panel_style_label),
                style = MaterialTheme.typography.titleSmall,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = style == PanelCardStyle.DARK,
                    onClick = { style = PanelCardStyle.DARK },
                    label = { Text(stringResource(MR.strings.verse_panel_style_dark)) },
                )
                FilterChip(
                    selected = style == PanelCardStyle.GOLD,
                    onClick = { style = PanelCardStyle.GOLD },
                    label = { Text(stringResource(MR.strings.verse_panel_style_gold)) },
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    enabled = !busy,
                    onClick = {
                        export { bytes ->
                            val uri = Injekt.get<ImageSaver>().save(
                                Image.Page(
                                    inputStream = { bytes.inputStream() },
                                    name = "verse-panel-${System.currentTimeMillis()}",
                                    location = Location.Cache,
                                ),
                            )
                            // toShareIntent already returns a
                            // chooser; wrapping it again stacked
                            // two share sheets.
                            context.startActivity(
                                uri.toShareIntent(context, message = caption),
                            )
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(MR.strings.action_share))
                }
                OutlinedButton(
                    enabled = !busy,
                    onClick = {
                        export { bytes ->
                            Injekt.get<ImageSaver>().save(
                                Image.Page(
                                    inputStream = { bytes.inputStream() },
                                    name = "verse-panel-${System.currentTimeMillis()}",
                                    location = Location.Pictures.create(),
                                ),
                            )
                            context.toast(savedText)
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(MR.strings.action_save))
                }
                OutlinedButton(
                    enabled = !busy,
                    onClick = {
                        export { bytes ->
                            val uri = Injekt.get<ImageSaver>().save(
                                Image.Page(
                                    inputStream = { bytes.inputStream() },
                                    name = "verse-panel-${System.currentTimeMillis()}",
                                    location = Location.Cache,
                                ),
                            )
                            val clipboard = context.getSystemService<ClipboardManager>()
                            clipboard?.setPrimaryClip(ClipData.newUri(context.contentResolver, "", uri))
                            context.toast(copiedText)
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(MR.strings.action_copy_to_clipboard))
                }
            }
        }
    }
}

/** Drag-select crop over the page preview; rect is page-normalized. */
@Composable
private fun DragCropPreview(
    bitmap: Bitmap,
    rect: PanelCropRect,
    onRectChange: (PanelCropRect) -> Unit,
) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    var dragStart by remember { mutableStateOf<Offset?>(null) }
    val density = LocalDensity.current
    val aspect = bitmap.width.toFloat() / bitmap.height.toFloat()

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 420.dp)
            .aspectRatio(aspect.coerceIn(0.3f, 2.5f))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .onSizeChanged { size = it }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { offset ->
                        dragStart = offset
                        if (size.width > 0 && size.height > 0) {
                            onRectChange(
                                PanelCropRect.fromCorners(
                                    offset.x / size.width,
                                    offset.y / size.height,
                                    offset.x / size.width,
                                    offset.y / size.height,
                                ),
                            )
                        }
                    },
                    onDrag = { change, _ ->
                        val start = dragStart ?: return@detectDragGestures
                        if (size.width > 0 && size.height > 0) {
                            onRectChange(
                                PanelCropRect.fromCorners(
                                    start.x / size.width,
                                    start.y / size.height,
                                    change.position.x / size.width,
                                    change.position.y / size.height,
                                ),
                            )
                        }
                    },
                    onDragEnd = { dragStart = null },
                    onDragCancel = { dragStart = null },
                )
            },
    ) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.matchParentSize(),
        )
        if (size.width > 0 && size.height > 0) {
            val rectWidth = with(density) { (rect.width * size.width).toDp() }
            val rectHeight = with(density) { (rect.height * size.height).toDp() }
            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            (rect.left * size.width).roundToInt(),
                            (rect.top * size.height).roundToInt(),
                        )
                    }
                    .size(rectWidth, rectHeight)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f))
                    .border(2.dp, MaterialTheme.colorScheme.primary),
            )
        }
    }
}
