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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
 * Banner artwork drawn in code: gradient sky, rising light pillar,
 * wing arcs and star sparks scaled by luxury tier. Higher tiers get
 * more wings, a crown/gate silhouette and moving sparks.
 */
@Composable
fun SystemBannerArt(
    visual: SystemVisual,
    modifier: Modifier = Modifier,
    reducedMotion: Boolean = false,
) {
    val phase = rememberSystemPhase(visual.animated && !reducedMotion)
    Box(modifier.background(Brush.verticalGradient(listOf(visual.background, visual.secondary.copy(alpha = 0.55f))))) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            // Light pillar
            drawRect(
                brush =
                Brush.horizontalGradient(
                    listOf(Color.Transparent, visual.primary.copy(alpha = 0.28f), Color.Transparent),
                    startX = w * 0.38f,
                    endX = w * 0.62f,
                ),
            )
            // Wing arcs, count grows with luxury
            val wings = 1 + visual.luxury / 2
            for (i in 0 until wings) {
                val spread = 0.16f + i * 0.09f
                val lift = h * (0.52f - i * 0.07f)
                val alpha = 0.75f - i * 0.1f
                for (side in listOf(-1f, 1f)) {
                    val path =
                        Path().apply {
                            moveTo(w * 0.5f, h * 0.78f)
                            quadraticTo(
                                w * (0.5f + side * spread),
                                lift,
                                w * (0.5f + side * (spread + 0.16f)),
                                h * (0.34f - i * 0.04f),
                            )
                            quadraticTo(
                                w * (0.5f + side * spread * 0.7f),
                                h * 0.62f,
                                w * 0.5f,
                                h * 0.86f,
                            )
                            close()
                        }
                    drawPath(path, visual.primary.copy(alpha = alpha.coerceIn(0.15f, 0.8f)))
                }
            }
            // Crown for high tiers
            if (visual.luxury >= 6) {
                val cw = w * 0.16f
                val cx = w * 0.5f
                val cy = h * 0.3f
                val crown =
                    Path().apply {
                        moveTo(cx - cw / 2, cy + h * 0.1f)
                        lineTo(cx - cw / 2, cy)
                        lineTo(cx - cw / 6, cy + h * 0.05f)
                        lineTo(cx, cy - h * 0.06f)
                        lineTo(cx + cw / 6, cy + h * 0.05f)
                        lineTo(cx + cw / 2, cy)
                        lineTo(cx + cw / 2, cy + h * 0.1f)
                        close()
                    }
                drawPath(crown, SystemVisuals.goldBright.copy(alpha = 0.95f))
            }
            // Sparks
            val sparks = 4 + visual.luxury * 3
            for (i in 0 until sparks) {
                val seed = (i * 37 % 100) / 100f
                val x = w * ((seed + phase * (0.02f + (i % 5) * 0.01f)) % 1f)
                val y = h * (((i * 53 % 100) / 100f + phase * 0.05f) % 1f)
                drawCircle(
                    color = visual.primary.copy(alpha = 0.5f),
                    radius = 1.6f + (i % 3),
                    center = Offset(x, y),
                )
            }
        }
    }
}

/** Avatar with a luxury frame: ring gradient, corner gems, wing ticks. */
@Composable
fun SystemAvatarFrame(
    visual: SystemVisual,
    initial: String,
    modifier: Modifier = Modifier,
    reducedMotion: Boolean = false,
) {
    val phase = rememberSystemPhase(visual.animated && !reducedMotion, 4200)
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2f
            val c = Offset(size.width / 2f, size.height / 2f)
            drawCircle(
                brush =
                Brush.sweepGradient(
                    listOf(visual.primary, visual.secondary, visual.primary),
                    center = c,
                ),
                radius = r - 2f,
                center = c,
                style = Stroke(width = 3f + visual.luxury * 0.5f),
            )
            if (visual.luxury >= 3) {
                drawCircle(
                    color = visual.primary.copy(alpha = 0.35f),
                    radius = r - 7f,
                    center = c,
                    style = Stroke(width = 1.5f),
                )
            }
            // Orbit gems for high tiers
            if (visual.luxury >= 5) {
                val gems = 3 + visual.luxury - 5
                for (i in 0 until gems) {
                    val angle = (phase + i.toFloat() / gems) * 2f * PI.toFloat()
                    drawCircle(
                        color = SystemVisuals.goldBright,
                        radius = 3.2f,
                        center = Offset(c.x + cos(angle) * (r - 2f), c.y + sin(angle) * (r - 2f)),
                    )
                }
            }
            // Wing ticks
            if (visual.luxury >= 7) {
                for (side in listOf(-1f, 1f)) {
                    for (i in 0 until 3) {
                        val y = c.y - r * 0.35f + i * r * 0.3f
                        drawLine(
                            color = visual.primary.copy(alpha = 0.9f - i * 0.2f),
                            start = Offset(c.x + side * r * 0.82f, y),
                            end = Offset(c.x + side * r * 1.08f, y - r * 0.16f),
                            strokeWidth = 3f,
                        )
                    }
                }
            }
        }
        Box(
            Modifier
                .fillMaxSize()
                .padding(7.dp)
                .clip(CircleShape)
                .background(Brush.verticalGradient(listOf(visual.secondary, visual.background))),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = initial.take(1).uppercase(),
                color = SystemVisuals.textPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 22.sp,
            )
        }
    }
}

/** Theme preview swatch: gradient panel with accent bar and glow dot. */
@Composable
fun SystemThemeArt(
    visual: SystemVisual,
    modifier: Modifier = Modifier,
    reducedMotion: Boolean = false,
) {
    val phase = rememberSystemPhase(visual.animated && !reducedMotion)
    Box(
        modifier
            .clip(RoundedCornerShape(8.dp))
            .background(
                Brush.linearGradient(
                    listOf(visual.background, visual.secondary.copy(alpha = 0.8f), visual.background),
                    start = Offset(phase * 220f, 0f),
                    end = Offset(220f + phase * 220f, 160f),
                ),
            ).border(1.dp, visual.primary.copy(alpha = 0.8f), RoundedCornerShape(8.dp)),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            drawRect(
                visual.primary,
                topLeft = Offset(w * 0.08f, h * 0.18f),
                size =
                androidx.compose.ui.geometry
                    .Size(w * 0.42f, 5f),
            )
            drawRect(
                visual.primary.copy(alpha = 0.45f),
                topLeft = Offset(w * 0.08f, h * 0.38f),
                size =
                androidx.compose.ui.geometry
                    .Size(w * 0.66f, 4f),
            )
            drawRect(
                visual.primary.copy(alpha = 0.25f),
                topLeft = Offset(w * 0.08f, h * 0.55f),
                size =
                androidx.compose.ui.geometry
                    .Size(w * 0.52f, 4f),
            )
            if (visual.luxury >= 5) {
                drawCircle(visual.primary.copy(alpha = 0.5f), radius = h * 0.3f, center = Offset(w * 0.84f, h * 0.3f))
                drawCircle(SystemVisuals.goldBright, radius = 4f, center = Offset(w * 0.84f, h * 0.3f))
            }
            if (visual.luxury >= 8) {
                for (side in listOf(-1f, 1f)) {
                    val path =
                        Path().apply {
                            moveTo(w * 0.5f, h * 0.92f)
                            quadraticTo(w * (0.5f + side * 0.22f), h * 0.55f, w * (0.5f + side * 0.42f), h * 0.3f)
                            quadraticTo(w * (0.5f + side * 0.18f), h * 0.72f, w * 0.5f, h)
                            close()
                        }
                    drawPath(path, visual.primary.copy(alpha = 0.55f))
                }
            }
        }
    }
}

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
    Box(
        modifier
            .size(56.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(Brush.verticalGradient(listOf(visual.secondary, visual.background)))
            .border(1.5.dp, visual.primary, RoundedCornerShape(6.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = rank,
            color = visual.primary,
            fontWeight = FontWeight.Black,
            fontSize = if (rank.length > 3) 13.sp else 20.sp,
        )
        Text(
            text = "I".repeat(grade.coerceIn(1, 5)).replace("IIIII", "V").replace("IIII", "IV"),
            color = SystemVisuals.textSecondary,
            fontSize = 9.sp,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 2.dp),
        )
    }
}
