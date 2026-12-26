package eu.kanade.tachiyomi.ui.system

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Visual identity of every System collectible. Luxury escalates with
 * rank across material, light and motion: flat slate (E) -> iron (D)
 * -> bronze (C) -> silver gradient (B) -> crystal (A) -> gold (S)
 * -> diamond shimmer (SS) -> opal nebula (SSS) -> eclipse monarch
 * (Monarch) -> radiant winged Asgard gold. All drawn in Compose,
 * no image assets, cheap on low-end phones.
 */
data class SystemVisual(
    val id: String,
    val primary: Color,
    val secondary: Color,
    val background: Color,
    val luxury: Int, // 0..9 rank tier
    val animated: Boolean = luxury >= 5,
)

object SystemVisuals {
    private val byId: Map<String, SystemVisual> =
        listOf(
            // Themes
            SystemVisual("theme_verse_gold", Color(0xFFD8A93B), Color(0xFF8A6A1F), Color(0xFF0B0F1A), 0),
            SystemVisual("theme_midnight_cyan", Color(0xFF38D6FF), Color(0xFF1565C0), Color(0xFF04121E), 1),
            SystemVisual("theme_crimson_alert", Color(0xFFFF2E3E), Color(0xFF7A0E18), Color(0xFF16060A), 2),
            SystemVisual("theme_violet_gate", Color(0xFFA970FF), Color(0xFF4A148C), Color(0xFF0E0618), 3),
            SystemVisual("theme_emerald_archive", Color(0xFF2EE6A8), Color(0xFF00695C), Color(0xFF04140F), 4),
            SystemVisual("theme_solar_monarch", Color(0xFFFFB52E), Color(0xFFFF6D00), Color(0xFF170D02), 5),
            SystemVisual("theme_void_sovereign", Color(0xFFB388FF), Color(0xFF311B92), Color(0xFF070312), 6),
            SystemVisual("theme_shadow_monarch", Color(0xFF7C4DFF), Color(0xFF12002E), Color(0xFF05010F), 7),
            SystemVisual("theme_monarch_eclipse", Color(0xFFFFD36A), Color(0xFF3E2723), Color(0xFF0A0503), 8),
            SystemVisual("theme_asgard_winged", Color(0xFFFFE082), Color(0xFFD8A93B), Color(0xFF02081A), 9),
            // Banners
            SystemVisual("banner_dark_library", Color(0xFF5C6675), Color(0xFF232A38), Color(0xFF0B0F1A), 0),
            SystemVisual("banner_golden_wings", Color(0xFFD8A93B), Color(0xFF6D4C00), Color(0xFF120C02), 2),
            SystemVisual("banner_red_grid", Color(0xFFFF2E3E), Color(0xFF4A060D), Color(0xFF12040A), 3),
            SystemVisual("banner_starfall", Color(0xFF82B1FF), Color(0xFF1A237E), Color(0xFF04061A), 4),
            SystemVisual("banner_shadow_archive", Color(0xFF9575CD), Color(0xFF311B92), Color(0xFF0A0418), 5),
            SystemVisual("banner_crown", Color(0xFFFFCA28), Color(0xFF8D6E00), Color(0xFF140E00), 6),
            SystemVisual("banner_monarch_throne", Color(0xFFFF8F00), Color(0xFF3E2723), Color(0xFF0D0500), 8),
            SystemVisual("banner_asgard_gate", Color(0xFFFFE082), Color(0xFFB8860B), Color(0xFF02081A), 9),
            // Frames
            SystemVisual("frame_bronze", Color(0xFFB08D57), Color(0xFF6D4C2F), Color(0xFF14100A), 0),
            SystemVisual("frame_cyan_system", Color(0xFF38D6FF), Color(0xFF006064), Color(0xFF02141A), 2),
            SystemVisual("frame_crimson_alert", Color(0xFFFF2E3E), Color(0xFF7A0E18), Color(0xFF16060A), 3),
            SystemVisual("frame_violet_rift", Color(0xFFA970FF), Color(0xFF4A148C), Color(0xFF0E0618), 4),
            SystemVisual("frame_golden_laurel", Color(0xFFFFD36A), Color(0xFF8A6A1F), Color(0xFF140E00), 5),
            SystemVisual("frame_sovereign_crown", Color(0xFFFFB52E), Color(0xFFFF6D00), Color(0xFF170D02), 6),
            SystemVisual("frame_void_animated", Color(0xFFB388FF), Color(0xFF311B92), Color(0xFF070312), 7),
            SystemVisual("frame_asgard_wings", Color(0xFFFFE082), Color(0xFFD8A93B), Color(0xFF02081A), 9),
            // Titles
            SystemVisual("title_awakened", Color(0xFF9AA7B8), Color(0xFF5C6675), Color(0xFF0B0F1A), 0),
            SystemVisual("title_seeker", Color(0xFF38D6FF), Color(0xFF1565C0), Color(0xFF04121E), 1),
            SystemVisual("title_hunter", Color(0xFFFF7043), Color(0xFFBF360C), Color(0xFF160806), 3),
            SystemVisual("title_vanguard", Color(0xFF2EE6A8), Color(0xFF00695C), Color(0xFF04140F), 4),
            SystemVisual("title_sovereign", Color(0xFFFFB52E), Color(0xFFFF6D00), Color(0xFF170D02), 5),
            SystemVisual("title_monarch", Color(0xFFFFD36A), Color(0xFF3E2723), Color(0xFF0A0503), 8),
            SystemVisual("title_asgard", Color(0xFFFFE082), Color(0xFFD8A93B), Color(0xFF02081A), 9),
            SystemVisual("banner_iron_gate", Color(0xFF90A4AE), Color(0xFF37474F), Color(0xFF0A0E12), 1),
            SystemVisual("banner_nebula_throne", Color(0xFFB388FF), Color(0xFF311B92), Color(0xFF070312), 7),
            SystemVisual("frame_iron", Color(0xFF90A4AE), Color(0xFF37474F), Color(0xFF0A0E12), 1),
            SystemVisual("frame_monarch_eclipse", Color(0xFFFFD36A), Color(0xFF3E2723), Color(0xFF0A0503), 8),
            SystemVisual("title_adept", Color(0xFFFF2E3E), Color(0xFF7A0E18), Color(0xFF16060A), 2),
            SystemVisual("title_ascendant", Color(0xFFB388FF), Color(0xFF311B92), Color(0xFF070312), 6),
            SystemVisual("title_shadow", Color(0xFF7C4DFF), Color(0xFF12002E), Color(0xFF05010F), 7),
        ).associateBy { it.id }

    fun of(id: String): SystemVisual =
        byId[id] ?: SystemVisual(id, Color(0xFFD8A93B), Color(0xFF8A6A1F), Color(0xFF0B0F1A), 0)

    val gold = Color(0xFFD8A93B)
    val goldBright = Color(0xFFFFD36A)
    val alertRed = Color(0xFFFF2E3E)
    val panel = Color(0xFF0B1220)
    val panelRaised = Color(0xFF111A2B)
    val textPrimary = Color(0xFFF7F3E8)
    val textSecondary = Color(0xFFAAB4C4)
}

/** Animated shimmer phase 0..1, or 0 when reduced motion. */
@Composable
fun rememberSystemPhase(
    enabled: Boolean,
    durationMs: Int = 3200,
): Float {
    if (!enabled) return 0f
    val transition = rememberInfiniteTransition(label = "systemPhase")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec =
        infiniteRepeatable(
            animation = tween(durationMs, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "phase",
    )
    return phase
}

/**
 * Living banner scene drawn in code: night sky, glowing moon, layered
 * mountain silhouettes, a stone gate with light pillar, feathered
 * wings, rising embers and a shimmer sweep. Luxury adds wings, gate,
 * crown and denser embers. No image assets, cheap on low-end phones.
 */
@Composable
fun SystemBannerArt(
    visual: SystemVisual,
    modifier: Modifier = Modifier,
    reducedMotion: Boolean = false,
) {
    val phase = rememberSystemPhase(!reducedMotion, 5200)
    Box(
        modifier.background(
            Brush.verticalGradient(
                listOf(visual.background, visual.secondary.copy(alpha = 0.75f), visual.background),
            ),
        ),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            // Stars
            for (i in 0 until 26) {
                val sx = w * ((i * 41 % 100) / 100f)
                val sy = h * ((i * 29 % 55) / 100f)
                val tw = 0.35f + 0.65f * kotlin.math.abs(kotlin.math.sin((phase + i * 0.13f) * 6.28f))
                drawCircle(
                    Color.White.copy(alpha = 0.55f * tw),
                    radius = 1.1f + (i % 3) * 0.7f,
                    center = Offset(sx, sy),
                )
            }
            // Moon with halo
            val moon = Offset(w * 0.5f, h * 0.34f)
            drawCircle(visual.primary.copy(alpha = 0.16f), radius = h * 0.42f, center = moon)
            drawCircle(visual.primary.copy(alpha = 0.28f), radius = h * 0.3f, center = moon)
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(Color.White.copy(alpha = 0.95f), visual.primary.copy(alpha = 0.85f)),
                    center = moon,
                    radius = h * 0.24f,
                ),
                radius = h * 0.22f,
                center = moon,
            )
            // Light pillar from gate to sky
            drawRect(
                brush = Brush.horizontalGradient(
                    listOf(Color.Transparent, visual.primary.copy(alpha = 0.3f), Color.Transparent),
                    startX = w * 0.42f,
                    endX = w * 0.58f,
                ),
            )
            // Feathered wings behind gate
            val feathers = 3 + visual.luxury / 2
            for (side in listOf(-1f, 1f)) {
                for (i in 0 until feathers) {
                    val t = i.toFloat() / feathers.coerceAtLeast(1)
                    val root = Offset(w * 0.5f, h * (0.72f - t * 0.1f))
                    val tip = Offset(w * (0.5f + side * (0.2f + t * 0.26f)), h * (0.52f - t * 0.34f))
                    val path = Path().apply {
                        moveTo(root.x, root.y)
                        quadraticTo(
                            w * (0.5f + side * (0.16f + t * 0.2f)),
                            h * (0.58f - t * 0.3f),
                            tip.x,
                            tip.y,
                        )
                        quadraticTo(
                            w * (0.5f + side * (0.14f + t * 0.16f)),
                            h * (0.72f - t * 0.16f),
                            root.x,
                            root.y + h * 0.06f,
                        )
                        close()
                    }
                    drawPath(path, visual.primary.copy(alpha = (0.62f - t * 0.3f).coerceIn(0.2f, 0.65f)))
                    drawLine(
                        visual.background.copy(alpha = 0.35f),
                        root,
                        tip,
                        strokeWidth = 1.2f,
                    )
                }
            }
            // Stone gate: two pillars + arch (luxury 3+), simple pillars below
            val pillarW = w * 0.045f
            val gateTop = h * 0.3f
            val gateBottom = h * 0.92f
            for (side in listOf(-1f, 1f)) {
                val px = w * 0.5f + side * w * 0.13f - pillarW / 2
                drawRect(
                    brush = Brush.verticalGradient(
                        listOf(visual.secondary, visual.background),
                        startY = gateTop,
                        endY = gateBottom,
                    ),
                    topLeft = Offset(px, gateTop),
                    size = androidx.compose.ui.geometry.Size(pillarW, gateBottom - gateTop),
                )
                drawRect(
                    visual.primary.copy(alpha = 0.85f),
                    topLeft = Offset(px - pillarW * 0.25f, gateTop - h * 0.025f),
                    size = androidx.compose.ui.geometry.Size(pillarW * 1.5f, h * 0.035f),
                )
                // Rune lights down pillar
                for (r in 0 until 4) {
                    val ry = gateTop + (gateBottom - gateTop) * (0.18f + r * 0.2f)
                    val glow = 0.4f + 0.6f * kotlin.math.abs(kotlin.math.sin((phase * 2f + r * 0.25f) * 6.28f))
                    drawCircle(visual.primary.copy(alpha = glow), radius = 2.2f, center = Offset(px + pillarW / 2, ry))
                }
            }
            if (visual.luxury >= 3) {
                val arch = Path().apply {
                    moveTo(w * 0.37f, gateTop + h * 0.04f)
                    quadraticTo(w * 0.5f, gateTop - h * 0.16f, w * 0.63f, gateTop + h * 0.04f)
                    lineTo(w * 0.63f, gateTop + h * 0.1f)
                    quadraticTo(w * 0.5f, gateTop - h * 0.08f, w * 0.37f, gateTop + h * 0.1f)
                    close()
                }
                drawPath(arch, visual.secondary.copy(alpha = 0.95f))
                drawCircle(SystemVisuals.goldBright, radius = 3.5f, center = Offset(w * 0.5f, gateTop - h * 0.07f))
            }
            // Crown for high tiers
            if (visual.luxury >= 6) {
                val cw = w * 0.13f
                val cx = w * 0.5f
                val cy = h * 0.13f
                val crown = Path().apply {
                    moveTo(cx - cw / 2, cy + h * 0.09f)
                    lineTo(cx - cw / 2, cy)
                    lineTo(cx - cw / 6, cy + h * 0.045f)
                    lineTo(cx, cy - h * 0.055f)
                    lineTo(cx + cw / 6, cy + h * 0.045f)
                    lineTo(cx + cw / 2, cy)
                    lineTo(cx + cw / 2, cy + h * 0.09f)
                    close()
                }
                drawPath(crown, SystemVisuals.goldBright.copy(alpha = 0.95f))
            }
            // Mountain silhouettes, two layers
            for (layer in 0..1) {
                val base = h * (0.86f + layer * 0.07f)
                val amp = h * (0.16f - layer * 0.05f)
                val m = Path().apply {
                    moveTo(0f, h)
                    lineTo(0f, base)
                    for (i in 1..6) {
                        val x = w * i / 6f
                        val peak = base - amp * (0.4f + ((i * (37 + layer * 17)) % 60) / 100f)
                        lineTo(x - w / 12f, peak)
                        lineTo(x, base)
                    }
                    lineTo(w, h)
                    close()
                }
                drawPath(m, visual.background.copy(alpha = 0.55f + layer * 0.35f))
            }
            // Rising embers
            val embers = 8 + visual.luxury * 3
            for (i in 0 until embers) {
                val seedX = (i * 37 % 100) / 100f
                val rise = (phase * (0.25f + (i % 4) * 0.12f) + (i * 53 % 100) / 100f) % 1f
                val x = w * seedX + kotlin.math.sin((phase * 4f + i) * 6.28f) * 4f
                val y = h * (1f - rise)
                drawCircle(
                    visual.primary.copy(alpha = 0.75f * (1f - rise)),
                    radius = 1.4f + (i % 3),
                    center = Offset(x, y),
                )
            }
            // Shimmer sweep
            val sweepX = -w * 0.3f + phase * w * 1.6f
            drawRect(
                brush = Brush.horizontalGradient(
                    listOf(Color.Transparent, Color.White.copy(alpha = 0.07f), Color.Transparent),
                    startX = sweepX,
                    endX = sweepX + w * 0.3f,
                ),
            )
        }
    }
}

/** Avatar frame: rotating rune ring, feather wings, crown, gems. */
@Composable
fun SystemAvatarFrame(
    visual: SystemVisual,
    initial: String,
    avatarUrl: String? = null,
    modifier: Modifier = Modifier,
    reducedMotion: Boolean = false,
) {
    val phase = rememberSystemPhase(!reducedMotion, 6000)
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2f
            val c = Offset(size.width / 2f, size.height / 2f)
            // Feather wings
            if (visual.luxury >= 4) {
                for (side in listOf(-1f, 1f)) {
                    for (i in 0 until 3) {
                        val t = i / 3f
                        val root = Offset(c.x + side * r * 0.72f, c.y + r * (0.25f - t * 0.35f))
                        val tip = Offset(c.x + side * r * 1.18f, c.y - r * (0.45f - t * 0.3f))
                        val path = Path().apply {
                            moveTo(root.x, root.y)
                            quadraticTo(c.x + side * r * 1.05f, root.y - r * 0.3f, tip.x, tip.y)
                            quadraticTo(c.x + side * r * 0.95f, root.y + r * 0.05f, root.x, root.y + r * 0.14f)
                            close()
                        }
                        drawPath(path, visual.primary.copy(alpha = 0.75f - t * 0.25f))
                    }
                }
            }
            // Glow + main ring
            drawCircle(visual.primary.copy(alpha = 0.22f), radius = r - 1f, center = c, style = Stroke(width = 7f))
            drawCircle(
                brush = Brush.sweepGradient(listOf(visual.primary, visual.secondary, visual.primary), center = c),
                radius = r - 3f,
                center = c,
                style = Stroke(width = 3.5f + visual.luxury * 0.45f),
            )
            // Rotating rune dashes
            val dashes = 12
            for (i in 0 until dashes) {
                val a = (phase + i.toFloat() / dashes) * 2f * PI.toFloat()
                val inner = r - 9f
                val outer = r - 5.5f
                drawLine(
                    visual.primary.copy(alpha = if (i % 3 == 0) 0.95f else 0.45f),
                    Offset(c.x + cos(a) * inner, c.y + sin(a) * inner),
                    Offset(c.x + cos(a) * outer, c.y + sin(a) * outer),
                    strokeWidth = 2f,
                )
            }
            // Orbit gems
            if (visual.luxury >= 5) {
                val gems = 3 + visual.luxury - 5
                for (i in 0 until gems) {
                    val angle = (phase * 1.6f + i.toFloat() / gems) * 2f * PI.toFloat()
                    drawCircle(
                        SystemVisuals.goldBright,
                        radius = 3.4f,
                        center = Offset(c.x + cos(angle) * (r - 3f), c.y + sin(angle) * (r - 3f)),
                    )
                }
            }
            // Crown on top
            if (visual.luxury >= 6) {
                val cw = r * 0.62f
                val cy = c.y - r * 0.98f
                val crown = Path().apply {
                    moveTo(c.x - cw / 2, cy + r * 0.2f)
                    lineTo(c.x - cw / 2, cy)
                    lineTo(c.x - cw / 6, cy + r * 0.1f)
                    lineTo(c.x, cy - r * 0.12f)
                    lineTo(c.x + cw / 6, cy + r * 0.1f)
                    lineTo(c.x + cw / 2, cy)
                    lineTo(c.x + cw / 2, cy + r * 0.2f)
                    close()
                }
                drawPath(crown, SystemVisuals.goldBright)
            }
        }
        Box(
            Modifier
                .fillMaxSize()
                .padding(8.dp)
                .clip(CircleShape)
                .background(Brush.radialGradient(listOf(visual.secondary, visual.background))),
            contentAlignment = Alignment.Center,
        ) {
            if (avatarUrl != null) {
                AsyncImage(
                    model = avatarUrl,
                    contentDescription = initial,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().clip(CircleShape),
                )
            }
            if (avatarUrl == null) {
                Text(
                    text = initial.take(1).uppercase(),
                    color = SystemVisuals.textPrimary,
                    fontWeight = FontWeight.Black,
                    fontSize = 22.sp,
                )
            }
        }
    }
}

/**
 * Theme preview = a real mini Verse phone: status bar, search pill,
 * tabs, cover cards and bottom nav, all painted in the theme colors
 * so the user sees exactly how the app will look.
 */
@Composable
fun SystemThemeArt(
    visual: SystemVisual,
    modifier: Modifier = Modifier,
    reducedMotion: Boolean = false,
) {
    val phase = rememberSystemPhase(!reducedMotion, 4200)
    Box(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Brush.verticalGradient(listOf(visual.background, visual.secondary.copy(alpha = 0.45f))))
            .border(1.dp, visual.primary.copy(alpha = 0.85f), RoundedCornerShape(10.dp)),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val pad = w * 0.07f
            // Phone frame inset
            drawRoundRect(
                color = visual.primary.copy(alpha = 0.5f),
                topLeft = Offset(pad * 0.5f, h * 0.04f),
                size = androidx.compose.ui.geometry.Size(w - pad, h * 0.92f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(14f, 14f),
                style = Stroke(width = 1.6f),
            )
            // Search pill + V badge
            drawRoundRect(
                color = Color.White.copy(alpha = 0.1f),
                topLeft = Offset(pad, h * 0.09f),
                size = androidx.compose.ui.geometry.Size(w * 0.62f, h * 0.11f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(20f, 20f),
            )
            drawCircle(visual.primary, radius = h * 0.055f, center = Offset(w * 0.86f, h * 0.145f))
            drawCircle(visual.background, radius = h * 0.028f, center = Offset(w * 0.86f, h * 0.145f))
            // Tabs
            for (i in 0 until 4) {
                val tx = pad + i * w * 0.22f
                drawRoundRect(
                    color = if (i == 0) visual.primary else Color.White.copy(alpha = 0.28f),
                    topLeft = Offset(tx, h * 0.26f),
                    size = androidx.compose.ui.geometry.Size(w * 0.16f, 4.5f),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(3f, 3f),
                )
            }
            // Cover cards with mini scenes
            val cardW = (w - pad * 2 - w * 0.06f) / 3f
            val cardH = h * 0.4f
            val cardY = h * 0.33f
            for (i in 0 until 3) {
                val cx = pad + i * (cardW + w * 0.03f)
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        listOf(visual.secondary.copy(alpha = 0.9f - i * 0.18f), visual.background),
                        startY = cardY,
                        endY = cardY + cardH,
                    ),
                    topLeft = Offset(cx, cardY),
                    size = androidx.compose.ui.geometry.Size(cardW, cardH),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(8f, 8f),
                )
                // Moon + mountain on cover
                drawCircle(
                    visual.primary.copy(alpha = 0.9f),
                    radius = cardW * 0.16f,
                    center = Offset(cx + cardW * (0.3f + i * 0.2f), cardY + cardH * 0.28f),
                )
                val m = Path().apply {
                    moveTo(cx, cardY + cardH)
                    lineTo(cx + cardW * 0.45f, cardY + cardH * 0.55f)
                    lineTo(cx + cardW * 0.7f, cardY + cardH * 0.78f)
                    lineTo(cx + cardW, cardY + cardH * 0.6f)
                    lineTo(cx + cardW, cardY + cardH)
                    close()
                }
                drawPath(m, visual.background.copy(alpha = 0.75f))
                // Title lines
                drawRoundRect(
                    Color.White.copy(alpha = 0.75f),
                    topLeft = Offset(cx + 3f, cardY + cardH + h * 0.025f),
                    size = androidx.compose.ui.geometry.Size(cardW * 0.85f, 4f),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(2f, 2f),
                )
                drawRoundRect(
                    visual.primary.copy(alpha = 0.8f),
                    topLeft = Offset(cx + 3f, cardY + cardH + h * 0.07f),
                    size = androidx.compose.ui.geometry.Size(cardW * 0.5f, 3.5f),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(2f, 2f),
                )
            }
            // Bottom nav
            drawRect(
                Color.Black.copy(alpha = 0.35f),
                topLeft = Offset(pad * 0.5f, h * 0.88f),
                size = androidx.compose.ui.geometry.Size(w - pad, h * 0.08f),
            )
            for (i in 0 until 5) {
                drawCircle(
                    if (i == 4) visual.primary else Color.White.copy(alpha = 0.4f),
                    radius = 3.6f,
                    center = Offset(w * (0.14f + i * 0.18f), h * 0.92f),
                )
            }
            // Shine sweep
            val sweepX = -w * 0.35f + phase * w * 1.7f
            drawRect(
                brush = Brush.horizontalGradient(
                    listOf(Color.Transparent, Color.White.copy(alpha = 0.09f), Color.Transparent),
                    startX = sweepX,
                    endX = sweepX + w * 0.35f,
                ),
            )
        }
    }
}

/** Title plaque: notched nameplate with shine, like a game title tag. */
@Composable
fun SystemTitlePlaque(
    visual: SystemVisual,
    title: String,
    modifier: Modifier = Modifier,
    reducedMotion: Boolean = false,
) {
    val phase = rememberSystemPhase(!reducedMotion, 3600)
    Box(
        modifier
            .clip(RoundedCornerShape(4.dp))
            .background(
                Brush.horizontalGradient(
                    listOf(visual.background, visual.secondary.copy(alpha = 0.85f), visual.background),
                ),
            ).border(1.dp, visual.primary.copy(alpha = 0.9f), RoundedCornerShape(4.dp))
            .padding(horizontal = 14.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val sweepX = -size.width * 0.4f + phase * size.width * 1.8f
            drawRect(
                brush = Brush.horizontalGradient(
                    listOf(Color.Transparent, Color.White.copy(alpha = 0.14f), Color.Transparent),
                    startX = sweepX,
                    endX = sweepX + size.width * 0.4f,
                ),
            )
            // Side gems
            drawCircle(visual.primary, radius = 2.6f, center = Offset(7f, size.height / 2f))
            drawCircle(visual.primary, radius = 2.6f, center = Offset(size.width - 7f, size.height / 2f))
        }
        Text(
            text = title,
            color = visual.primary,
            fontWeight = FontWeight.Black,
            fontSize = 13.sp,
            letterSpacing = 0.6.sp,
        )
    }
}

/**
 * Real profile-card preview: equipped banner scene behind, framed
 * avatar, username, title plaque and rank chip — exactly how the
 * identity will look in profile and the future global chat.
 */
@Composable
fun SystemProfilePreview(
    username: String,
    avatarUrl: String? = null,
    rank: String,
    grade: Int,
    titleName: String,
    banner: SystemVisual,
    frame: SystemVisual,
    title: SystemVisual,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .border(1.dp, frame.primary.copy(alpha = 0.75f), RoundedCornerShape(10.dp)),
    ) {
        SystemBannerArt(banner, Modifier.fillMaxSize())
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)),
                    ),
                ),
        )
        androidx.compose.foundation.layout.Row(
            Modifier
                .align(Alignment.BottomStart)
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SystemAvatarFrame(frame, username, avatarUrl, Modifier.size(56.dp))
            Spacer(Modifier.size(10.dp))
            androidx.compose.foundation.layout.Column {
                Text(
                    username,
                    color = SystemVisuals.textPrimary,
                    fontWeight = FontWeight.Black,
                    fontSize = 16.sp,
                )
                Spacer(Modifier.size(4.dp))
                SystemTitlePlaque(title, titleName)
            }
        }
        Box(Modifier.align(Alignment.TopEnd).padding(10.dp)) {
            SystemRankEmblem(rank, grade, Modifier.size(44.dp))
        }
    }
}

/** Shield rank emblem with wings and grade pips. */
@Composable
fun SystemRankEmblem(
    rank: String,
    grade: Int,
    modifier: Modifier = Modifier,
) {
    val visual =
        when (rank) {
            "E" -> SystemVisuals.of("title_awakened")
            "D" -> SystemVisuals.of("title_seeker")
            "C" -> SystemVisuals.of("theme_crimson_alert")
            "B" -> SystemVisuals.of("title_hunter")
            "A" -> SystemVisuals.of("title_vanguard")
            "S" -> SystemVisuals.of("title_sovereign")
            "SS" -> SystemVisuals.of("theme_void_sovereign")
            "SSS" -> SystemVisuals.of("theme_shadow_monarch")
            "Monarch" -> SystemVisuals.of("title_monarch")
            else -> SystemVisuals.of("title_asgard")
        }
    val phase = rememberSystemPhase(visual.luxury >= 5, 3800)
    Box(modifier.size(60.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            // Wings
            if (visual.luxury >= 4) {
                for (side in listOf(-1f, 1f)) {
                    for (i in 0 until 3) {
                        val t = i / 3f
                        val root = Offset(w * 0.5f + side * w * 0.2f, h * (0.55f - t * 0.12f))
                        val tip = Offset(w * 0.5f + side * w * 0.52f, h * (0.3f - t * 0.16f))
                        val path = Path().apply {
                            moveTo(root.x, root.y)
                            quadraticTo(w * 0.5f + side * w * 0.45f, root.y - h * 0.18f, tip.x, tip.y)
                            quadraticTo(w * 0.5f + side * w * 0.38f, root.y + h * 0.04f, root.x, root.y + h * 0.1f)
                            close()
                        }
                        drawPath(path, visual.primary.copy(alpha = 0.8f - t * 0.25f))
                    }
                }
            }
            // Shield
            val shield = Path().apply {
                moveTo(w * 0.5f, h * 0.06f)
                lineTo(w * 0.8f, h * 0.16f)
                lineTo(w * 0.8f, h * 0.52f)
                quadraticTo(w * 0.8f, h * 0.82f, w * 0.5f, h * 0.96f)
                quadraticTo(w * 0.2f, h * 0.82f, w * 0.2f, h * 0.52f)
                lineTo(w * 0.2f, h * 0.16f)
                close()
            }
            drawPath(
                shield,
                Brush.verticalGradient(listOf(visual.secondary, visual.background), startY = 0f, endY = h),
            )
            drawPath(shield, visual.primary, style = Stroke(width = 2.4f))
            // Inner shine sweep
            val sweepX = w * 0.1f + phase * w * 0.8f
            drawLine(
                Color.White.copy(alpha = 0.18f),
                Offset(sweepX, h * 0.12f),
                Offset(sweepX - w * 0.12f, h * 0.85f),
                strokeWidth = w * 0.07f,
            )
            // Grade pips
            val pips = grade.coerceIn(1, 5)
            for (i in 0 until pips) {
                val px = w * 0.5f + (i - (pips - 1) / 2f) * w * 0.11f
                drawCircle(SystemVisuals.goldBright, radius = 2.4f, center = Offset(px, h * 0.8f))
            }
        }
        Text(
            text = rank,
            color = visual.primary,
            fontWeight = FontWeight.Black,
            fontSize = if (rank.length > 3) 12.sp else 19.sp,
            modifier = Modifier.padding(bottom = 10.dp),
        )
    }
}
