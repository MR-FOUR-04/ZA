package eu.kanade.tachiyomi.ui.coachmark

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.icerock.moko.resources.StringResource
import eu.kanade.domain.base.BasePreferences
import eu.kanade.tachiyomi.ui.firstrun.VerseTourController
import kotlinx.coroutines.delay
import tachiyomi.i18n.MR
import tachiyomi.i18n.verse_onboard_back
import tachiyomi.i18n.verse_onboard_got_it
import tachiyomi.i18n.verse_onboard_next
import tachiyomi.i18n.verse_onboard_progress
import tachiyomi.i18n.verse_onboard_skip
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * Generic first-entry coach marks for any feature: spotlight ring on
 * the real control + short step card (Skip/Back/Next). Shown once
 * per [featureId]/[version]; missing targets auto-skip so conditional
 * UI never traps the user. Reuse for every new feature.
 *
 * The spotlight itself ([CoachSpotlight]) is shared with the guided
 * first-run tour: a dim scrim with a clear cut-out over the real
 * control, a gold ring that glides between targets, and a gentle
 * pulse. While the tour runs it owns the spotlight, so feature
 * coach marks wait their turn instead of stacking two scrims.
 */
data class CoachStep(
    val targetId: String,
    val titleRes: StringResource,
    val bodyRes: StringResource,
)

private val LocalCoachTargets = staticCompositionLocalOf<MutableMap<String, Rect>?> { null }

/**
 * Marks a real control as a coach-mark target. Registers with the
 * enclosing [FeatureCoachMarkHost] when there is one, and always
 * with the guided tour, so a control annotated for its feature
 * (party create/join) can be spotlighted by the tour as-is.
 */
@Composable
fun Modifier.coachTargetHere(id: String): Modifier {
    val targets = LocalCoachTargets.current
    return this.onGloballyPositioned { coordinates ->
        val rect = coordinates.boundsInRoot()
        targets?.set(id, rect)
        VerseTourController.registerTarget(id, rect)
    }
}

object CoachMarkLogic {
    fun shouldShow(seenVersion: Int, version: Int, enabled: Boolean): Boolean =
        enabled && seenVersion < version
}

/** Verse gold used by every spotlight ring. */
val CoachGold = Color(0xFFF2C94C)

/**
 * Dim scrim with a clear, gold-ringed cut-out over [target] (root
 * coordinates). The ring glides to the next target instead of
 * jumping; with no target yet the whole screen dims and the card
 * carries the step alone.
 *
 * Touches are consumed everywhere except, when [interactiveHole] is
 * set, inside the cut-out: the real control underneath stays
 * tappable (the tour's sign-in gate depends on this). [onScrimTap]
 * fires for taps outside the cut-out.
 */
@Composable
fun CoachSpotlight(
    target: Rect?,
    interactiveHole: Boolean = false,
    reducedMotion: Boolean = false,
    onScrimTap: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val padPx = with(density) { 6.dp.toPx() }
    val hole = target?.let {
        Rect(
            left = it.left - padPx,
            top = it.top - padPx,
            right = it.right + padPx,
            bottom = it.bottom + padPx,
        )
    }

    // Glide between targets: animate each edge. The first target
    // appears in place (no flight from a corner), and reduced
    // motion snaps.
    var lastHole by remember { mutableStateOf<Rect?>(null) }
    val glide = if (reducedMotion) tween<Float>(0) else tween<Float>(450)
    val animatedLeft by animateFloatAsState(
        targetValue = hole?.left ?: lastHole?.left ?: 0f,
        animationSpec = glide,
        label = "spotlightLeft",
    )
    val animatedTop by animateFloatAsState(
        targetValue = hole?.top ?: lastHole?.top ?: 0f,
        animationSpec = glide,
        label = "spotlightTop",
    )
    val animatedRight by animateFloatAsState(
        targetValue = hole?.right ?: lastHole?.right ?: 0f,
        animationSpec = glide,
        label = "spotlightRight",
    )
    val animatedBottom by animateFloatAsState(
        targetValue = hole?.bottom ?: lastHole?.bottom ?: 0f,
        animationSpec = glide,
        label = "spotlightBottom",
    )
    LaunchedEffect(hole) {
        if (hole != null && lastHole == null) {
            lastHole = hole
        }
    }
    val shownHole = when {
        hole == null -> null
        lastHole == null -> hole
        else -> Rect(animatedLeft, animatedTop, animatedRight, animatedBottom)
    }

    val pulse = if (reducedMotion) {
        0f
    } else {
        val transition = rememberInfiniteTransition(label = "spotlightPulse")
        val value by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(1400, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "spotlightPulseValue",
        )
        value
    }

    // The hole moves every frame while gliding; read it through
    // updated state so the pointer handler never restarts mid-tap.
    val currentHole by rememberUpdatedState(shownHole)
    val currentOnScrimTap by rememberUpdatedState(onScrimTap)
    Canvas(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer { alpha = 0.99f }
            .pointerInput(interactiveHole) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val position = event.changes.firstOrNull()?.position
                        val holeNow = currentHole
                        val insideHole = holeNow != null && position != null &&
                            holeNow.contains(position)
                        if (!interactiveHole || !insideHole) {
                            if (event.type == PointerEventType.Press && !insideHole) {
                                currentOnScrimTap?.invoke()
                            }
                            event.changes.forEach { it.consume() }
                        }
                    }
                }
            },
    ) {
        drawRect(color = Color(0xB302081A))
        if (shownHole != null) {
            val corner = CornerRadius(16.dp.toPx(), 16.dp.toPx())
            val topLeft = Offset(shownHole.left, shownHole.top)
            val holeSize = Size(shownHole.width, shownHole.height)
            // Clear the cut-out so the real control shows through
            // undimmed; the layer alpha above makes Clear punch
            // through the scrim only, not the app beneath.
            drawRoundRect(
                color = Color.Transparent,
                topLeft = topLeft,
                size = holeSize,
                cornerRadius = corner,
                blendMode = BlendMode.Clear,
            )
            // Soft outer glow that breathes, then the crisp ring.
            val glowExpand = (4f + pulse * 6f) * density.density
            drawRoundRect(
                color = CoachGold.copy(alpha = 0.35f - pulse * 0.2f),
                topLeft = Offset(topLeft.x - glowExpand, topLeft.y - glowExpand),
                size = Size(holeSize.width + glowExpand * 2, holeSize.height + glowExpand * 2),
                cornerRadius = CornerRadius(corner.x + glowExpand, corner.y + glowExpand),
                style = Stroke(width = 2.dp.toPx()),
            )
            drawRoundRect(
                color = CoachGold,
                topLeft = topLeft,
                size = holeSize,
                cornerRadius = corner,
                style = Stroke(width = 2.5.dp.toPx()),
            )
        }
    }
}

/**
 * Places the step card on whichever side of [target] has more room,
 * so the card never covers the spotlighted control, and hands the
 * content the height available on that side: a tall target (the
 * choose-username box) leaves a short slot, and the card must
 * shrink/scroll inside it instead of covering the control's own
 * button. With no target the card sits at the bottom.
 */
@Composable
fun CoachCardSlot(
    target: Rect?,
    modifier: Modifier = Modifier,
    content: @Composable (maxCardHeight: Dp) -> Unit,
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val spaceAbove = if (target == null) {
            0.dp
        } else {
            with(density) { target.top.toDp() }
        }
        val spaceBelow = if (target == null) {
            maxHeight
        } else {
            maxHeight - with(density) { target.bottom.toDp() }
        }
        val cardAtTop = spaceAbove > spaceBelow
        val available = (if (cardAtTop) spaceAbove else spaceBelow) - 32.dp
        Box(
            modifier = Modifier
                .align(if (cardAtTop) Alignment.TopCenter else Alignment.BottomCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(16.dp),
        ) {
            content(available.coerceAtLeast(160.dp))
        }
    }
}

@Composable
fun FeatureCoachMarkHost(
    featureId: String,
    version: Int,
    steps: List<CoachStep>,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val preferences = remember { Injekt.get<BasePreferences>() }
    val pref = remember(featureId) { preferences.coachMarkSeenVersion(featureId) }
    var dismissed by remember(featureId, version) { mutableStateOf(false) }
    var stepIndex by remember(featureId, version) { mutableIntStateOf(0) }
    val targets = remember { mutableStateMapOf<String, Rect>() }
    // The guided tour owns the spotlight while it runs; feature
    // coach marks resume on a later visit instead of stacking.
    val show = !dismissed && !VerseTourController.active &&
        CoachMarkLogic.shouldShow(pref.get(), version, enabled) &&
        steps.isNotEmpty()

    fun finish() {
        pref.set(version)
        dismissed = true
    }

    fun advance() {
        if (stepIndex >= steps.lastIndex) finish() else stepIndex++
    }

    // Auto-skip steps whose target never composes (conditional UI).
    LaunchedEffect(show, stepIndex) {
        if (!show) return@LaunchedEffect
        delay(700)
        val targetId = steps.getOrNull(stepIndex)?.targetId
        if (targetId == null || targetId !in targets) {
            advance()
        }
    }

    CompositionLocalProvider(LocalCoachTargets provides targets) {
        Box(Modifier.fillMaxSize()) {
            content()
            if (show) {
                val step = steps[stepIndex.coerceIn(0, steps.lastIndex)]
                val rect = targets[step.targetId]
                CoachSpotlight(target = rect, onScrimTap = { advance() })
                CoachCardSlot(target = rect) { _ ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF0B1226), RoundedCornerShape(20.dp))
                            .border(1.dp, CoachGold, RoundedCornerShape(20.dp))
                            .padding(20.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite },
                    ) {
                        Text(
                            text = stringResource(
                                MR.strings.verse_onboard_progress,
                                stepIndex + 1,
                                steps.size,
                            ),
                            color = CoachGold,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = stringResource(step.titleRes),
                            color = Color.White,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.semantics { heading() },
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = stringResource(step.bodyRes),
                            color = Color(0xFFC9D2E8),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Spacer(Modifier.height(14.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TextButton(onClick = { finish() }) {
                                Text(stringResource(MR.strings.verse_onboard_skip))
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (stepIndex > 0) {
                                    TextButton(onClick = { stepIndex-- }) {
                                        Text(stringResource(MR.strings.verse_onboard_back))
                                    }
                                }
                                Button(onClick = { advance() }) {
                                    Text(
                                        stringResource(
                                            if (stepIndex >= steps.lastIndex) {
                                                MR.strings.verse_onboard_got_it
                                            } else {
                                                MR.strings.verse_onboard_next
                                            },
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
