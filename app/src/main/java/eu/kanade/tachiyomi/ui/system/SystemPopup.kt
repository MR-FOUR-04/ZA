package eu.kanade.tachiyomi.ui.system

import android.app.Activity
import android.content.Context
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.kanade.presentation.theme.TachiyomiTheme
import eu.kanade.tachiyomi.data.backend.VerseSystemApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tachiyomi.i18n.MR
import tachiyomi.i18n.verse_system_ad_not_completed
import tachiyomi.i18n.verse_system_ad_unavailable
import tachiyomi.i18n.verse_system_claim
import tachiyomi.i18n.verse_system_later
import tachiyomi.i18n.verse_system_next_in
import tachiyomi.i18n.verse_system_popup_body
import tachiyomi.i18n.verse_system_popup_title
import tachiyomi.i18n.verse_system_quest_complete
import tachiyomi.i18n.verse_system_support_later
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.time.Instant
import java.time.ZoneOffset

/**
 * Timed System quest popup. Schedule (owner spec): first after 4
 * minutes in the app, then 10, 20, 40, 80... Each postponement shows
 * when it returns. Once the daily video is claimed it never shows
 * again that UTC day. It can appear anywhere, including over the
 * reader/player; "Later" then only dismisses it and resumes in
 * place, while outside the reader/player "Later" opens the System
 * dashboard (see [SystemQuestHost]).
 */
object SystemPopupManager {
    private val thresholdsMinutes = listOf(4, 10, 20, 40, 80, 160)
    private var sessionStartMs: Long = 0
    private var postponements: Int = 0
    private var claimedToday: Boolean = false
    private var checkedDay: String = ""

    private val _visible = MutableStateFlow(false)
    val visible: StateFlow<Boolean> = _visible

    fun nextThresholdMinutes(): Int = thresholdsMinutes[postponements.coerceAtMost(thresholdsMinutes.lastIndex)]

    fun onDailyClaimed() {
        claimedToday = true
        _visible.value = false
    }

    fun postpone() {
        postponements++
        _visible.value = false
    }

    /** Called every few seconds by each composed quest host. */
    suspend fun tick(api: VerseSystemApi) {
        val today =
            Instant
                .now()
                .atZone(ZoneOffset.UTC)
                .toLocalDate()
                .toString()
        if (today != checkedDay) {
            checkedDay = today
            claimedToday = false
            postponements = 0
            sessionStartMs = System.currentTimeMillis()
            // Ask the server once per day whether daily is claimed.
            try {
                claimedToday = api.state().daily.claimed
            } catch (_: Exception) {
                // Signed out / offline: no popup, dashboard explains.
                claimedToday = true
            }
        }
        if (sessionStartMs == 0L) sessionStartMs = System.currentTimeMillis()
        if (claimedToday || _visible.value) return
        val elapsedMinutes = (System.currentTimeMillis() - sessionStartMs) / 60_000
        if (elapsedMinutes >= nextThresholdMinutes()) {
            _visible.value = true
        }
    }
}

/**
 * Attach the System quest overlay to any activity (reader, player):
 * it draws above everything with the red glowing edges and animated
 * panel, without breaking reading/watching. [onVisible] lets the
 * player pause playback while the quest is up. "Later" here never
 * navigates away: the popup is dismissed and [onLater] resumes
 * exactly where the user was (the player unpauses if it was
 * playing; the reader needs nothing, its page never moved).
 */
fun attachSystemQuestOverlay(
    activity: Activity,
    onVisible: () -> Unit = {},
    onLater: () -> Unit = {},
) {
    val decor = activity.window.decorView as? ViewGroup ?: return
    if (decor.findViewWithTag<ComposeView>("verse_system_quest") != null) return
    val view = ComposeView(activity).apply {
        tag = "verse_system_quest"
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
        layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
        setContent {
            TachiyomiTheme {
                SystemQuestHost(
                    onLater = onLater,
                    onVisible = onVisible,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
    decor.addView(view)
}

/**
 * Hosts the quest popup. Both "Later" controls share one action:
 * postpone (which dismisses the popup), then [onLater]. The caller
 * decides what that means for its surface: MainActivity opens the
 * System dashboard by pushing it, so Back returns to the exact
 * screen the user was on; the reader/player overlay only resumes
 * in place and never navigates.
 */
@Composable
fun SystemQuestHost(
    onLater: () -> Unit,
    modifier: Modifier = Modifier,
    onVisible: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val api = remember { Injekt.get<VerseSystemApi>() }
    val visible by SystemPopupManager.visible.collectAsState()
    var busy by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var showConsent by remember { mutableStateOf(false) }
    // Single-shot per showing: the exit animation keeps the panel
    // composed briefly, and a second tap there must not postpone
    // twice or run onLater twice (e.g. stack a second dashboard,
    // which would make Back land on it instead of where the user
    // was).
    var laterHandled by remember { mutableStateOf(false) }
    val later = {
        if (!busy && !laterHandled) {
            laterHandled = true
            SystemPopupManager.postpone()
            onLater()
        }
    }
    val adUnavailable = stringResource(MR.strings.verse_system_ad_unavailable)
    val adNotCompleted = stringResource(MR.strings.verse_system_ad_not_completed)

    LaunchedEffect(Unit) {
        while (true) {
            SystemPopupManager.tick(api)
            delay(10_000)
        }
    }
    LaunchedEffect(visible) {
        if (visible) {
            laterHandled = false
            onVisible()
        }
    }

    if (showConsent) {
        SystemAdConsentSheet { choice ->
            showConsent = false
            if (choice != null && !busy) {
                busy = true
                errorText = null
                scope.launch {
                    claimDaily(context, api) { result ->
                        busy = false
                        when (result) {
                            ClaimResult.Done -> SystemPopupManager.onDailyClaimed()
                            ClaimResult.Unavailable -> errorText = adUnavailable
                            ClaimResult.NotCompleted -> errorText = adNotCompleted
                        }
                    }
                }
            }
        }
    }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(160)),
        exit = fadeOut(tween(260)) + scaleOut(tween(260), targetScale = 0.9f),
        modifier = modifier,
    ) {
        // Anime System sequence: edges ignite and pulse, panel
        // materializes with glitch slices + scanline, title types in.
        val pulse = rememberInfiniteTransition(label = "edgePulse")
        val glow by pulse.animateFloat(
            initialValue = 0.45f,
            targetValue = 1f,
            animationSpec =
            infiniteRepeatable(
                animation = tween(650, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "redGlow",
        )
        val materialize = remember { Animatable(0f) }
        LaunchedEffect(visible) {
            if (visible) {
                materialize.snapTo(0f)
                materialize.animateTo(1f, tween(620, easing = LinearEasing))
            }
        }
        val m = materialize.value
        val glitch = if (m < 0.55f) (0.55f - m) * 26f else 0f
        Box(
            Modifier
                .fillMaxSize()
                // Modal scrim: consume touches so nothing behind the
                // popup moves (reader page turn, player seek/pause)
                // and "Later" resumes exactly where the user was.
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) {}
                .background(Color.Black.copy(alpha = 0.72f))
                .border(
                    width = (2 + glow * 2).dp,
                    brush =
                    Brush.linearGradient(
                        listOf(
                            SystemVisuals.alertRed.copy(alpha = glow),
                            SystemVisuals.alertRed.copy(alpha = 0.25f),
                            SystemVisuals.alertRed.copy(alpha = glow),
                        ),
                    ),
                    shape = RoundedCornerShape(0.dp),
                ).padding(20.dp),
            contentAlignment = Alignment.Center,
        ) {
            AnimatedVisibility(
                visible = visible,
                enter =
                fadeIn(tween(200)) +
                    scaleIn(
                        spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessMediumLow,
                        ),
                        initialScale = 0.72f,
                    ),
                exit = fadeOut(tween(240)) + scaleOut(tween(240), targetScale = 0.88f),
            ) {
                Box {
                    // Glitch ghost slices during materialize
                    if (glitch > 0.5f) {
                        Box(
                            Modifier
                                .matchParentSize()
                                .graphicsLayer { translationX = glitch }
                                .border(1.5.dp, Color(0xFF38D6FF).copy(alpha = 0.7f), RoundedCornerShape(8.dp)),
                        )
                        Box(
                            Modifier
                                .matchParentSize()
                                .graphicsLayer { translationX = -glitch }
                                .border(1.5.dp, SystemVisuals.alertRed.copy(alpha = 0.8f), RoundedCornerShape(8.dp)),
                        )
                    }
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .graphicsLayer {
                                scaleY = 0.25f + 0.75f * m
                                alpha = m.coerceIn(0f, 1f)
                            }.clip(RoundedCornerShape(8.dp))
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color(0xFF16060A), SystemVisuals.panel, Color(0xFF05070D)),
                                ),
                            ).border(1.5.dp, SystemVisuals.alertRed.copy(alpha = glow), RoundedCornerShape(8.dp))
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            stringResource(MR.strings.verse_system_popup_title),
                            color = SystemVisuals.alertRed,
                            fontWeight = FontWeight.Black,
                            fontSize = 13.sp,
                            letterSpacing = 2.sp,
                        )
                        Spacer(Modifier.height(8.dp))
                        val questTitle = stringResource(MR.strings.verse_system_quest_complete)
                        Text(
                            questTitle.take((questTitle.length * m).toInt().coerceAtLeast(1)),
                            color = SystemVisuals.textPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 22.sp,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            stringResource(MR.strings.verse_system_popup_body, 100),
                            color = SystemVisuals.textSecondary,
                            textAlign = TextAlign.Center,
                            fontSize = 14.sp,
                        )
                        if (errorText != null) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                errorText!!,
                                color = SystemVisuals.alertRed,
                                textAlign = TextAlign.Center,
                                fontSize = 13.sp,
                            )
                        }
                        Spacer(Modifier.height(18.dp))
                        Button(
                            onClick = {
                                if (busy) return@Button
                                if (StartIoRewarded.consentChoice(context) == null) {
                                    showConsent = true
                                    return@Button
                                }
                                busy = true
                                errorText = null
                                scope.launch {
                                    claimDaily(context, api) { result ->
                                        busy = false
                                        when (result) {
                                            ClaimResult.Done -> SystemPopupManager.onDailyClaimed()
                                            ClaimResult.Unavailable -> errorText = adUnavailable
                                            ClaimResult.NotCompleted -> errorText = adNotCompleted
                                        }
                                    }
                                }
                            },
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth().height(54.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = SystemVisuals.gold),
                        ) {
                            Text(
                                stringResource(MR.strings.verse_system_claim),
                                color = Color.Black,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp,
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = later,
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth().height(50.dp),
                        ) {
                            Text(
                                stringResource(MR.strings.verse_system_support_later),
                                color = SystemVisuals.goldBright,
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            stringResource(
                                MR.strings.verse_system_next_in,
                                SystemPopupManager.nextThresholdMinutes(),
                            ),
                            color = SystemVisuals.textSecondary,
                            fontSize = 12.sp,
                            modifier = Modifier.alpha(0.9f),
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            stringResource(MR.strings.verse_system_later),
                            color = SystemVisuals.textSecondary,
                            fontSize = 13.sp,
                            modifier =
                            Modifier
                                .clickable(enabled = !busy) { later() }
                                .padding(8.dp),
                        )
                    }
                    // Scanline sweep + rising particles over panel
                    Canvas(Modifier.matchParentSize()) {
                        val scanY = size.height * m
                        drawLine(
                            SystemVisuals.alertRed.copy(alpha = 0.85f * (1f - m)),
                            Offset(0f, scanY),
                            Offset(size.width, scanY),
                            strokeWidth = 3f,
                        )
                        for (i in 0 until 22) {
                            val px = size.width * ((i * 43 % 100) / 100f)
                            val rise = (m * 1.4f + (i * 31 % 100) / 100f) % 1f
                            drawCircle(
                                SystemVisuals.alertRed.copy(alpha = 0.55f * (1f - rise)),
                                radius = 1.6f + (i % 3),
                                center = Offset(px, size.height * (1f - rise)),
                            )
                        }
                        // Corner brackets, anime HUD style
                        val bl = 26f
                        val bc = SystemVisuals.alertRed.copy(alpha = glow)
                        drawLine(bc, Offset(0f, bl), Offset(0f, 0f), 3.5f)
                        drawLine(bc, Offset(0f, 0f), Offset(bl, 0f), 3.5f)
                        drawLine(bc, Offset(size.width - bl, 0f), Offset(size.width, 0f), 3.5f)
                        drawLine(bc, Offset(size.width, 0f), Offset(size.width, bl), 3.5f)
                        drawLine(bc, Offset(0f, size.height - bl), Offset(0f, size.height), 3.5f)
                        drawLine(bc, Offset(0f, size.height), Offset(bl, size.height), 3.5f)
                        drawLine(bc, Offset(size.width - bl, size.height), Offset(size.width, size.height), 3.5f)
                        drawLine(bc, Offset(size.width, size.height), Offset(size.width, size.height - bl), 3.5f)
                    }
                }
            }
        }
    }
}

private enum class ClaimResult { Done, Unavailable, NotCompleted }

private suspend fun claimDaily(
    context: Context,
    api: VerseSystemApi,
    onResult: (ClaimResult) -> Unit,
) {
    try {
        val start = api.adStart("daily")
        when (StartIoRewarded.show(context)) {
            StartIoRewarded.Result.Completed -> {
                delay(start.minWatchMs.coerceAtMost(25_000))
                api.adComplete(start.nonce)
                onResult(ClaimResult.Done)
            }

            StartIoRewarded.Result.NotCompleted -> {
                onResult(ClaimResult.NotCompleted)
            }

            StartIoRewarded.Result.Unavailable -> {
                onResult(ClaimResult.Unavailable)
            }
        }
    } catch (_: Exception) {
        onResult(ClaimResult.Unavailable)
    }
}
