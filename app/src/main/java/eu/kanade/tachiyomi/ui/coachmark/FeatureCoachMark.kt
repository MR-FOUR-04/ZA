package eu.kanade.tachiyomi.ui.coachmark

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.icerock.moko.resources.StringResource
import eu.kanade.domain.base.BasePreferences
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
import kotlin.math.roundToInt

/**
 * Generic first-entry coach marks for any feature: spotlight ring on
 * the real control + short step card (Skip/Back/Next). Shown once
 * per [featureId]/[version]; missing targets auto-skip so conditional
 * UI never traps the user. Reuse for every new feature.
 */
data class CoachStep(
    val targetId: String,
    val titleRes: StringResource,
    val bodyRes: StringResource,
)

private val LocalCoachTargets = staticCompositionLocalOf<MutableMap<String, Rect>?> { null }

@Composable
fun Modifier.coachTargetHere(id: String): Modifier {
    val targets = LocalCoachTargets.current ?: return this
    return this.onGloballyPositioned { targets[id] = it.boundsInRoot() }
}

object CoachMarkLogic {
    fun shouldShow(seenVersion: Int, version: Int, enabled: Boolean): Boolean =
        enabled && seenVersion < version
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
    val show = !dismissed && CoachMarkLogic.shouldShow(pref.get(), version, enabled) &&
        steps.isNotEmpty()

    fun finish() {
        pref.set(version)
        dismissed = true
    }

    // Auto-skip steps whose target never composes (conditional UI).
    LaunchedEffect(show, stepIndex) {
        if (!show) return@LaunchedEffect
        delay(700)
        if (steps.getOrNull(stepIndex)?.targetId !in targets) {
            if (stepIndex >= steps.lastIndex) finish() else stepIndex++
        }
    }

    CompositionLocalProvider(LocalCoachTargets provides targets) {
        Box(Modifier.fillMaxSize()) {
            content()
            if (show) {
                val step = steps[stepIndex.coerceIn(0, steps.lastIndex)]
                val rect = targets[step.targetId]
                val density = LocalDensity.current
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color(0xB302081A))
                        .clickable {
                            if (stepIndex >= steps.lastIndex) finish() else stepIndex++
                        },
                )
                if (rect != null) {
                    with(density) {
                        Box(
                            Modifier
                                .offset {
                                    IntOffset(
                                        (rect.left - 6.dp.toPx()).roundToInt(),
                                        (rect.top - 6.dp.toPx()).roundToInt(),
                                    )
                                }
                                .size(
                                    (rect.width + 12.dp.toPx()).toDp(),
                                    (rect.height + 12.dp.toPx()).toDp(),
                                )
                                .border(2.dp, Color(0xFFD4AF37), RoundedCornerShape(16.dp)),
                        )
                    }
                }
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(16.dp)
                        .background(Color(0xFF0B1226), RoundedCornerShape(20.dp))
                        .border(1.dp, Color(0xFFD4AF37), RoundedCornerShape(20.dp))
                        .padding(20.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                ) {
                    Text(
                        text = stringResource(
                            MR.strings.verse_onboard_progress,
                            stepIndex + 1,
                            steps.size,
                        ),
                        color = Color(0xFFD4AF37),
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
                            Button(
                                onClick = {
                                    if (stepIndex >= steps.lastIndex) {
                                        finish()
                                    } else {
                                        stepIndex++
                                    }
                                },
                            ) {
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
