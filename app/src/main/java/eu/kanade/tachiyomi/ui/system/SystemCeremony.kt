package eu.kanade.tachiyomi.ui.system

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Rank-up ceremony: the signature System moment. Screen darkens,
 * light rays burst from the emblem, particles rise, the new rank
 * slams in with a shockwave ring, then settles with a slow glow.
 * Tap anywhere to continue. No sound, no chance, no FOMO — pure
 * earned celebration, Solo Leveling style.
 */
@Composable
fun SystemRankUpCeremony(
    rank: String,
    grade: Int,
    title: String,
    subtitle: String,
    onDismiss: () -> Unit,
) {
    val progress = remember { Animatable(0f) }
    var dismissing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        progress.animateTo(1f, tween(1600, easing = FastOutSlowInEasing))
    }
    LaunchedEffect(dismissing) {
        if (dismissing) {
            progress.animateTo(0f, tween(280))
            onDismiss()
        }
    }
    val p = progress.value
    val phase = rememberSystemPhase(true, 3000)
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.88f * p.coerceAtMost(1f)))
            .clickable { dismissing = true },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2f, size.height * 0.42f)
            val maxR = size.minDimension * 0.72f
            // Rotating light rays
            for (i in 0 until 24) {
                val angle = (i / 24f) * 2f * PI.toFloat() + phase * 0.6f
                val inner = maxR * 0.18f
                val outer = maxR * (0.55f + 0.45f * p) * if (i % 2 == 0) 1f else 0.72f
                drawLine(
                    color = SystemVisuals.goldBright.copy(alpha = 0.16f * p),
                    start = Offset(c.x + cos(angle) * inner, c.y + sin(angle) * inner),
                    end = Offset(c.x + cos(angle) * outer, c.y + sin(angle) * outer),
                    strokeWidth = 3f,
                )
            }
            // Shockwave rings
            for (ring in 0 until 3) {
                val rp = ((p * 1.4f) - ring * 0.18f).coerceIn(0f, 1f)
                if (rp > 0f) {
                    drawCircle(
                        color = SystemVisuals.gold.copy(alpha = (1f - rp) * 0.55f),
                        radius = maxR * rp,
                        center = c,
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.5f),
                    )
                }
            }
            // Rising embers
            for (i in 0 until 42) {
                val seed = (i * 37 % 100) / 100f
                val rise = (phase + seed) % 1f
                val x = size.width * ((i * 53 % 100) / 100f) + sin((phase * 6f + i) * 2f) * 14f
                val y = size.height * (1f - rise)
                drawCircle(
                    color = SystemVisuals.goldBright.copy(alpha = (1f - rise) * 0.8f * p),
                    radius = 1.6f + seed * 2.4f,
                    center = Offset(x, y),
                )
            }
            // Core glow
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(SystemVisuals.gold.copy(alpha = 0.35f * p), Color.Transparent),
                    center = c,
                    radius = maxR * 0.8f,
                ),
                radius = maxR * 0.8f,
                center = c,
            )
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.alpha(p.coerceIn(0f, 1f)),
        ) {
            Text(
                title,
                color = SystemVisuals.alertRed,
                fontWeight = FontWeight.Black,
                fontSize = 15.sp,
                letterSpacing = 4.sp,
            )
            Spacer(Modifier.height(18.dp))
            Box(
                Modifier.scale(0.6f + 0.4f * p),
                contentAlignment = Alignment.Center,
            ) {
                SystemRankEmblem(rank, grade, Modifier.size(168.dp))
            }
            Spacer(Modifier.height(20.dp))
            Text(
                rank,
                color = SystemVisuals.goldBright,
                fontWeight = FontWeight.Black,
                fontSize = 54.sp,
                letterSpacing = 6.sp,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                subtitle,
                color = SystemVisuals.textSecondary,
                fontSize = 14.sp,
            )
        }
    }
}
