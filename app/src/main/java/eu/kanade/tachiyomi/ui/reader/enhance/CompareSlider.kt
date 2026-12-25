package eu.kanade.tachiyomi.ui.reader.enhance

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import tachiyomi.i18n.MR
import tachiyomi.i18n.verse_enhance_after
import tachiyomi.i18n.verse_enhance_before
import tachiyomi.presentation.core.i18n.stringResource

/**
 * Tallest frame allowed, as width/height. A webtoon page can be
 * 10x taller than wide; capping the frame here and cropping (never
 * squashing) shows its top slice at full width instead.
 */
private const val MIN_FRAME_ASPECT = 0.55f

/**
 * Before/after comparison: the processed page fills the frame and the
 * original is clipped to the left of a draggable vertical divider, so
 * the user can wipe across the page and judge the enhancement (or the
 * colorization) against the untouched original. Physical left/right
 * is kept even in RTL locales — a wipe is a spatial gesture, not text.
 *
 * The frame keeps the page's true aspect ratio (fit width); pages
 * taller than [MIN_FRAME_ASPECT] are cropped to their top slice at
 * full width rather than squashed into the frame. Both sides use
 * the same crop, so the wipe stays pixel-aligned.
 *
 * Ownership: the caller hands both bitmaps over. They are recycled
 * when replaced or when this leaves composition, so the caller must
 * not reuse them afterwards (reading them in a sibling while this
 * is composed, e.g. a hold-to-peek overlay, is fine). [processed]
 * may alias [original] when processing produced nothing.
 */
@Composable
fun EnhanceCompareSlider(
    original: Bitmap,
    processed: Bitmap,
    modifier: Modifier = Modifier,
) {
    var fraction by remember(original, processed) { mutableFloatStateOf(0.5f) }
    val aspect = if (processed.height > 0) {
        processed.width.toFloat() / processed.height.toFloat()
    } else {
        0.7f
    }

    // Preview bitmaps are ours alone once handed over; recycle the
    // replaced/disposed pair instead of leaking a full page decode
    // per config change. Aliasing guard: processed === original
    // when processing fell back to the original bitmap.
    DisposableEffect(original, processed) {
        onDispose {
            if (processed !== original && !processed.isRecycled) {
                processed.recycle()
            }
            if (!original.isRecycled) {
                original.recycle()
            }
        }
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(
            modifier = modifier
                .fillMaxWidth()
                .aspectRatio(aspect.coerceAtLeast(MIN_FRAME_ASPECT))
                .clip(RoundedCornerShape(12.dp))
                .background(Color.Black)
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { offset ->
                            fraction = (offset.x / size.width).coerceIn(0f, 1f)
                        },
                        onDrag = { change, _ ->
                            // Consume so the sheet scroll / reader
                            // gestures never fight the wipe.
                            change.consume()
                            fraction = (change.position.x / size.width).coerceIn(0f, 1f)
                        },
                    )
                },
        ) {
            val frameWidth = maxWidth
            Image(
                bitmap = processed.asImageBitmap(),
                contentDescription = stringResource(MR.strings.verse_enhance_after),
                // Crop, not FillBounds: a tall page keeps its true
                // proportions (top slice, full width) instead of
                // being squashed vertically into the capped frame.
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize(),
            )
            // Original clipped to the left of the divider; the inner
            // image keeps the full frame width so it never squashes.
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(fraction)
                    .clip(RoundedCornerShape(topStart = 12.dp, bottomStart = 12.dp)),
            ) {
                Image(
                    bitmap = original.asImageBitmap(),
                    contentDescription = stringResource(MR.strings.verse_enhance_before),
                    // Same crop as the processed side so both slices
                    // line up exactly under the divider.
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.TopCenter,
                    modifier = Modifier
                        .width(frameWidth)
                        .fillMaxHeight(),
                )
            }

            // Divider + handle.
            Box(
                modifier = Modifier
                    .offset(x = frameWidth * fraction - 1.dp)
                    .width(2.dp)
                    .fillMaxHeight()
                    .background(Color.White),
            )
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .offset(x = frameWidth * fraction - 14.dp)
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "↔",
                    color = MaterialTheme.colorScheme.onPrimary,
                    style = MaterialTheme.typography.labelMedium,
                )
            }

            CompareLabel(
                text = stringResource(MR.strings.verse_enhance_before),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp),
            )
            CompareLabel(
                text = stringResource(MR.strings.verse_enhance_after),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp),
            )
        }
    }
}

@Composable
private fun CompareLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        color = Color.White,
        style = MaterialTheme.typography.labelMedium,
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(Color.Black.copy(alpha = 0.55f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}
