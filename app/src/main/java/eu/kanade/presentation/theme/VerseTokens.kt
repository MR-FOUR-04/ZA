package eu.kanade.presentation.theme

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Verse visual system tokens (UI rebuild). One spacing scale, one cover
 * radius, one type scale for every screen so the app reads as a single
 * premium product. Builders: use these instead of ad-hoc dp values.
 */
object VerseSpacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
    val xxl = 32.dp

    /** Horizontal screen padding on every screen. */
    val screen = 16.dp

    /** Gap between covers inside a horizontal row. */
    val coverGap = 12.dp

    /** Vertical gap between Home/Discover sections. */
    val sectionGap = 24.dp
}

object VerseRadius {
    val cover = 12.dp
    val card = 12.dp
    val hero = 12.dp
    val pill = 50.dp
}

object VerseCover {
    /** Standard cover width inside horizontal rows. */
    val rowWidth = 104.dp

    /** Slightly narrower cover used beside Top 10 rank numbers. */
    val rankedWidth = 108.dp

    /** Book cover aspect ratio (width / height). */
    const val ASPECT_RATIO = 2f / 3f
}

/**
 * Verse type scale, codified in DESIGN.md §3: Display 28/700,
 * Title 22/700, Section 18/700, Body 15/400, Body Bold 15/700,
 * Caption 13/400, Caption Bold 13/700, Micro 11/400. Hierarchy by
 * weight first; body text never below 13sp. Line heights: titles
 * 1.15, body 1.4.
 */
val VerseTypography = Typography(
    displayLarge = TextStyle(
        fontSize = 28.sp,
        lineHeight = 32.sp,
        fontWeight = FontWeight.Bold,
    ),
    displayMedium = TextStyle(
        fontSize = 28.sp,
        lineHeight = 32.sp,
        fontWeight = FontWeight.Bold,
    ),
    displaySmall = TextStyle(
        fontSize = 28.sp,
        lineHeight = 32.sp,
        fontWeight = FontWeight.Bold,
    ),
    headlineLarge = TextStyle(
        fontSize = 22.sp,
        lineHeight = 25.sp,
        fontWeight = FontWeight.Bold,
    ),
    headlineMedium = TextStyle(
        fontSize = 22.sp,
        lineHeight = 25.sp,
        fontWeight = FontWeight.Bold,
    ),
    headlineSmall = TextStyle(
        fontSize = 18.sp,
        lineHeight = 21.sp,
        fontWeight = FontWeight.Bold,
    ),
    titleLarge = TextStyle(
        fontSize = 18.sp,
        lineHeight = 21.sp,
        fontWeight = FontWeight.Bold,
    ),
    titleMedium = TextStyle(
        fontSize = 15.sp,
        lineHeight = 21.sp,
        fontWeight = FontWeight.Bold,
    ),
    titleSmall = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Bold,
    ),
    bodyLarge = TextStyle(
        fontSize = 15.sp,
        lineHeight = 21.sp,
    ),
    bodyMedium = TextStyle(
        fontSize = 15.sp,
        lineHeight = 21.sp,
    ),
    bodySmall = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    labelLarge = TextStyle(
        fontSize = 15.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Bold,
    ),
    labelMedium = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 14.sp,
    ),
)

val VerseShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(VerseRadius.cover),
    medium = RoundedCornerShape(VerseRadius.card),
    large = RoundedCornerShape(VerseRadius.hero),
    extraLarge = RoundedCornerShape(28.dp),
)

/** Base color for skeleton placeholders in the current color scheme. */
@Composable
fun verseSkeletonColor(): Color = MaterialTheme.colorScheme.surfaceContainerHigh

/**
 * Gold for text and icons (DESIGN.md §2/§9.6). Gold #E8B84B reads at
 * 10.35:1 on the dark navy surfaces but only 1.72–1.84:1 on light
 * surfaces, so in the light theme gold text/icons use the deep gold
 * #7A5A12 (≥5.63:1 on every light surface). Gold FILLS (buttons,
 * indicators, stars on cover overlays) always stay #E8B84B with
 * on-gold content — use colorScheme.primary for those, this for
 * anything drawn as text or icon strokes on a surface.
 */
@Composable
fun verseGoldTextColor(): Color {
    val scheme = MaterialTheme.colorScheme
    return if (scheme.background.luminance() < 0.5f) {
        scheme.primary
    } else {
        Color(0xFF7A5A12)
    }
}

/**
 * Highlight color swept across skeleton placeholders. Always lighter
 * than the base: on dark navy the Highest container step is lighter,
 * while on light surfaces that step is darker than the base, so the
 * light theme sweeps the plain (white) surface instead.
 */
@Composable
fun verseSkeletonHighlightColor(): Color {
    val scheme = MaterialTheme.colorScheme
    return if (scheme.background.luminance() < 0.5f) {
        scheme.surfaceContainerHighest
    } else {
        scheme.surface
    }
}

/** Shared shimmer sweep fraction, provided by [VerseShimmerProvider]. */
val LocalVerseShimmerFraction = compositionLocalOf<Float?> { null }

/**
 * Runs ONE shimmer transition for a whole skeleton (hero + rows), so
 * every placeholder sweeps in sync instead of each element animating
 * on its own clock. Wrap skeleton content in this provider.
 */
@Composable
fun VerseShimmerProvider(content: @Composable () -> Unit) {
    val transition = rememberInfiniteTransition(label = "verseShimmer")
    val fraction by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "verseShimmerFraction",
    )
    CompositionLocalProvider(LocalVerseShimmerFraction provides fraction) {
        content()
    }
}

/**
 * Animated shimmer background for skeleton placeholders: a soft
 * highlight band sweeps across [verseSkeletonColor]. The sweep range
 * derives from the element's own layout width (never a fixed pixel
 * range) and mirrors in RTL so it always travels start-to-end.
 * Inside a [VerseShimmerProvider] the sweep shares the provider's
 * single transition; standalone elements animate on their own.
 */
@Composable
fun Modifier.verseShimmer(): Modifier {
    val sharedFraction = LocalVerseShimmerFraction.current
    return if (sharedFraction != null) {
        verseShimmerBand(sharedFraction)
    } else {
        verseShimmerAnimated()
    }
}

@Composable
private fun Modifier.verseShimmerAnimated(): Modifier {
    val transition = rememberInfiniteTransition(label = "verseShimmer")
    val fraction by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "verseShimmerFraction",
    )
    return verseShimmerBand(fraction)
}

@Composable
private fun Modifier.verseShimmerBand(fraction: Float): Modifier {
    val base = verseSkeletonColor()
    val highlight = verseSkeletonHighlightColor()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    return drawBehind {
        val band = size.width * 0.6f
        val travel = size.width + band
        val startX = if (rtl) {
            size.width - fraction * travel
        } else {
            -band + fraction * travel
        }
        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(base, highlight, base),
                start = Offset(startX, 0f),
                end = Offset(startX + band, 0f),
            ),
        )
    }
}
