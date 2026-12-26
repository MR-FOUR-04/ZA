package eu.kanade.tachiyomi.ui.system

import android.app.Activity
import android.content.Context
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
 * again that UTC day. Shown only from a safe surface (Home), never
 * over reader/player. Reduced motion: fade only, steady edge.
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

    fun dismiss() {
        _visible.value = false
    }

    /** Called every few seconds while Home is visible. */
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
 * player pause playback while the quest is up.
 */
fun attachSystemQuestOverlay(
    activity: Activity,
    onVisible: () -> Unit = {},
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
                    onOpenDashboard = { SystemPopupManager.dismiss() },
                    onVisible = onVisible,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
    decor.addView(view)
}

@Composable
fun SystemQuestHost(
    onOpenDashboard: () -> Unit,
    modifier: Modifier = Modifier,
    onVisible: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val api = remember { Injekt.get<VerseSystemApi>() }
    val visible by SystemPopupManager.visible.collectAsState()
    var busy by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    val adUnavailable = stringResource(MR.strings.verse_system_ad_unavailable)
    val adNotCompleted = stringResource(MR.strings.verse_system_ad_not_completed)

    LaunchedEffect(Unit) {
        while (true) {
            SystemPopupManager.tick(api)
            delay(10_000)
        }
    }
    LaunchedEffect(visible) {
        if (visible) onVisible()
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(220)),
        exit = fadeOut(tween(180)),
        modifier = modifier,
    ) {
        val glow by animateFloatAsState(
            targetValue = if (visible) 1f else 0f,
            animationSpec = tween(900),
            label = "redGlow",
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.72f))
                .border(
                    width = 3.dp,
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
                enter = fadeIn(tween(320)) + scaleIn(tween(320), initialScale = 0.94f),
                exit = fadeOut(tween(180)) + scaleOut(tween(180), targetScale = 0.96f),
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(SystemVisuals.panel)
                        .border(1.5.dp, SystemVisuals.alertRed, RoundedCornerShape(6.dp))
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
                    Text(
                        stringResource(MR.strings.verse_system_quest_complete),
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
                        onClick = {
                            SystemPopupManager.postpone()
                            onOpenDashboard()
                        },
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
                            .clickable { SystemPopupManager.postpone() }
                            .padding(8.dp),
                    )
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
