package eu.kanade.tachiyomi.ui.firstrun

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.ImageSearch
import androidx.compose.material.icons.filled.ImportExport
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import cafe.adriel.voyager.navigator.Navigator
import dev.icerock.moko.resources.StringResource
import eu.kanade.domain.base.BasePreferences
import eu.kanade.presentation.theme.components.VersePrimaryButton
import eu.kanade.tachiyomi.ui.profile.VerseProfileScreen
import kotlinx.coroutines.launch
import tachiyomi.i18n.MR
import tachiyomi.i18n.verse_onboard_back
import tachiyomi.i18n.verse_onboard_calendar_body
import tachiyomi.i18n.verse_onboard_calendar_title
import tachiyomi.i18n.verse_onboard_colorize_body
import tachiyomi.i18n.verse_onboard_colorize_title
import tachiyomi.i18n.verse_onboard_finish_body
import tachiyomi.i18n.verse_onboard_finish_title
import tachiyomi.i18n.verse_onboard_got_it
import tachiyomi.i18n.verse_onboard_identity_body
import tachiyomi.i18n.verse_onboard_identity_title
import tachiyomi.i18n.verse_onboard_import_body
import tachiyomi.i18n.verse_onboard_import_title
import tachiyomi.i18n.verse_onboard_next
import tachiyomi.i18n.verse_onboard_notifications
import tachiyomi.i18n.verse_onboard_notifications_on
import tachiyomi.i18n.verse_onboard_party_body
import tachiyomi.i18n.verse_onboard_party_title
import tachiyomi.i18n.verse_onboard_progress
import tachiyomi.i18n.verse_onboard_recap_body
import tachiyomi.i18n.verse_onboard_recap_title
import tachiyomi.i18n.verse_onboard_share_body
import tachiyomi.i18n.verse_onboard_share_title
import tachiyomi.i18n.verse_onboard_sign_in
import tachiyomi.i18n.verse_onboard_skip
import tachiyomi.i18n.verse_onboard_sources_body
import tachiyomi.i18n.verse_onboard_sources_title
import tachiyomi.i18n.verse_onboard_start
import tachiyomi.i18n.verse_onboard_stats_body
import tachiyomi.i18n.verse_onboard_stats_title
import tachiyomi.i18n.verse_onboard_translate_body
import tachiyomi.i18n.verse_onboard_translate_title
import tachiyomi.i18n.verse_onboard_vibe_body
import tachiyomi.i18n.verse_onboard_vibe_title
import tachiyomi.i18n.verse_onboard_welcome_body
import tachiyomi.i18n.verse_onboard_welcome_title
import tachiyomi.i18n.verse_onboard_whatsnew_title
import tachiyomi.i18n.verse_onboard_wn1_body
import tachiyomi.i18n.verse_onboard_wn1_title
import tachiyomi.i18n.verse_onboard_wn2_body
import tachiyomi.i18n.verse_onboard_wn2_title
import tachiyomi.i18n.verse_onboard_wn3_body
import tachiyomi.i18n.verse_onboard_wn3_title
import tachiyomi.i18n.verse_onboard_wn4_body
import tachiyomi.i18n.verse_onboard_wn4_title
import tachiyomi.presentation.core.i18n.stringResource

/**
 * Verse onboarding: a full-screen, swipeable tour that explains every
 * feature in one short idea per page. It replaces the old spotlight
 * tour; the controller keeps its old public surface (targets,
 * [tourTarget]) so Home/Sources call sites compile unchanged, but
 * nothing spotlights anymore.
 *
 * Two modes share one pager:
 * - [Mode.FULL]: 11 pages for first launch (after the language
 *   picker) and for Settings replay.
 * - [Mode.WHATS_NEW]: a condensed 4-page sheet shown once to users
 *   who finished the old tour before this onboarding version.
 *
 * Completion (finish, skip, or back-out on page 1) is reported once
 * through the `onFinished` callback wired in MainActivity, which
 * persists the seen onboarding version. Nothing is persisted before
 * that, so process death mid-tour simply shows the tour again,
 * resuming at the saved page.
 */
object VerseTourController {

    const val TARGET_HOME = "tab_home"
    const val TARGET_DISCOVER = "tab_discover"

    /** Legacy alias for the Discover tab target. */
    const val TARGET_BROWSE = TARGET_DISCOVER
    const val TARGET_LIBRARY = "tab_library"
    const val TARGET_DOWNLOAD_ALL = "sources_download_all"

    enum class Mode { FULL, WHATS_NEW }

    var active by mutableStateOf(false)
        private set

    var mode by mutableStateOf(Mode.FULL)
        private set

    var stepIndex by mutableIntStateOf(0)
        private set

    /** Kept for source compatibility; the pager tour spotlights nothing. */
    val targets = mutableStateMapOf<String, Rect>()

    /** Starts the full tour from page 1 (first run, Settings replay). */
    fun start() {
        mode = Mode.FULL
        stepIndex = 0
        active = true
    }

    fun startWhatsNew() {
        mode = Mode.WHATS_NEW
        stepIndex = 0
        active = true
    }

    /**
     * Starts (or resumes after recreation/process death) at [step] in
     * [startMode]. If the tour is already running in-process, the
     * current page wins so rotation never restarts it.
     */
    fun startAt(step: Int, startMode: Mode = Mode.FULL) {
        if (!active) {
            mode = startMode
            stepIndex = step.coerceIn(0, VerseOnboardingLogic.pageCount(startMode) - 1)
            active = true
        }
    }

    fun registerTarget(id: String, rect: Rect) {
        if (targets[id] != rect) {
            targets[id] = rect
        }
    }

    internal fun setStep(index: Int) {
        stepIndex = index
    }

    internal fun stop() {
        active = false
        stepIndex = 0
        targets.clear()
    }

    internal fun clearTarget(id: String) {
        targets.remove(id)
    }
}

/** Which onboarding, if any, a launch should show. Pure and unit-tested. */
object VerseOnboardingLogic {

    /** Bump when a major feature release deserves a What's New sheet. */
    const val CURRENT_VERSION = 2
    const val FULL_PAGE_COUNT = 12
    const val WHATS_NEW_PAGE_COUNT = 4

    enum class Gate { NONE, FULL_TOUR, WHATS_NEW }

    fun pageCount(mode: VerseTourController.Mode): Int = when (mode) {
        VerseTourController.Mode.FULL -> FULL_PAGE_COUNT
        VerseTourController.Mode.WHATS_NEW -> WHATS_NEW_PAGE_COUNT
    }

    /**
     * - Already saw this onboarding version: never nag again.
     * - Language picker not done yet: it goes first and starts the
     *   full tour itself when finished.
     * - Finished the old tour but not this version: What's New once.
     * - Everyone else (new install, or stopped mid old tour): full tour.
     */
    fun decide(
        languageDone: Boolean,
        oldTourDone: Boolean,
        seenVersion: Int,
        currentVersion: Int = CURRENT_VERSION,
    ): Gate = when {
        seenVersion >= currentVersion -> Gate.NONE
        !languageDone -> Gate.NONE
        oldTourDone -> Gate.WHATS_NEW
        else -> Gate.FULL_TOUR
    }
}

/**
 * Replay trigger for Settings: opens the full tour again. It does not
 * clear any persisted flag, so killing the app mid-replay never makes
 * the tour reappear on its own.
 */
fun BasePreferences.replayVerseTour() {
    VerseTourController.start()
}

/**
 * Legacy spotlight-target marker. The pager tour highlights no
 * control, so this is now a no-op kept for existing call sites.
 */
fun Modifier.tourTarget(id: String): Modifier = this

private data class OnboardPage(
    val icon: ImageVector,
    val titleRes: StringResource,
    val bodyRes: StringResource,
)

private val fullPages = listOf(
    OnboardPage(
        Icons.AutoMirrored.Filled.MenuBook,
        MR.strings.verse_onboard_welcome_title,
        MR.strings.verse_onboard_welcome_body,
    ),
    // Identity first: sign in and claim a username so progress, rank
    // and rewards are saved to the user from the start.
    OnboardPage(
        Icons.Filled.Badge,
        MR.strings.verse_onboard_identity_title,
        MR.strings.verse_onboard_identity_body,
    ),
    OnboardPage(
        Icons.Filled.Extension,
        MR.strings.verse_onboard_sources_title,
        MR.strings.verse_onboard_sources_body,
    ),
    OnboardPage(
        Icons.Filled.Translate,
        MR.strings.verse_onboard_translate_title,
        MR.strings.verse_onboard_translate_body,
    ),
    OnboardPage(
        Icons.Filled.ImportExport,
        MR.strings.verse_onboard_import_title,
        MR.strings.verse_onboard_import_body,
    ),
    OnboardPage(
        Icons.Filled.ImageSearch,
        MR.strings.verse_onboard_vibe_title,
        MR.strings.verse_onboard_vibe_body,
    ),
    OnboardPage(
        Icons.Filled.Forum,
        MR.strings.verse_onboard_share_title,
        MR.strings.verse_onboard_share_body,
    ),
    OnboardPage(
        Icons.Filled.History,
        MR.strings.verse_onboard_recap_title,
        MR.strings.verse_onboard_recap_body,
    ),
    OnboardPage(
        Icons.Filled.CalendarMonth,
        MR.strings.verse_onboard_calendar_title,
        MR.strings.verse_onboard_calendar_body,
    ),
    OnboardPage(
        Icons.Filled.Palette,
        MR.strings.verse_onboard_colorize_title,
        MR.strings.verse_onboard_colorize_body,
    ),
    OnboardPage(
        Icons.Filled.Insights,
        MR.strings.verse_onboard_stats_title,
        MR.strings.verse_onboard_stats_body,
    ),
    OnboardPage(
        Icons.Filled.Groups,
        MR.strings.verse_onboard_party_title,
        MR.strings.verse_onboard_party_body,
    ),
    OnboardPage(
        Icons.Filled.CheckCircle,
        MR.strings.verse_onboard_finish_title,
        MR.strings.verse_onboard_finish_body,
    ),
)

private val whatsNewPages = listOf(
    OnboardPage(
        Icons.Filled.Translate,
        MR.strings.verse_onboard_wn1_title,
        MR.strings.verse_onboard_wn1_body,
    ),
    OnboardPage(
        Icons.Filled.Share,
        MR.strings.verse_onboard_wn2_title,
        MR.strings.verse_onboard_wn2_body,
    ),
    OnboardPage(
        Icons.Filled.CalendarMonth,
        MR.strings.verse_onboard_wn3_title,
        MR.strings.verse_onboard_wn3_body,
    ),
    OnboardPage(
        Icons.Filled.Insights,
        MR.strings.verse_onboard_wn4_title,
        MR.strings.verse_onboard_wn4_body,
    ),
)

// Verse identity, fixed in both themes like the splash/share card:
// deep navy canvas, gold accent, white text.
private val NavyTop = Color(0xFF0A1430)
private val NavyBottom = Color(0xFF02081A)
private val VerseGold = Color(0xFFF2C94C)
private val OnNavy = Color.White
private val OnNavyMuted = Color(0xFFB8C0D8)

@Composable
fun VerseTourOverlay(
    navigator: Navigator,
    onFinished: () -> Unit,
) {
    if (!VerseTourController.active) return

    val mode = VerseTourController.mode
    val pages = if (mode == VerseTourController.Mode.WHATS_NEW) whatsNewPages else fullPages
    val isWhatsNew = mode == VerseTourController.Mode.WHATS_NEW
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    // Respect the system animator-duration setting: 0 means the user
    // asked for reduced motion, so page changes jump instead of slide.
    val reducedMotion = remember {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        ) == 0f
    }

    val pagerState = rememberPagerState(
        initialPage = VerseTourController.stepIndex.coerceIn(0, pages.lastIndex),
        pageCount = { pages.size },
    )
    // Keep the controller (and MainActivity's saved step) in sync so
    // recreation/process death resumes on the same page.
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }.collect { page ->
            VerseTourController.setStep(page)
        }
    }

    val currentPage = pagerState.currentPage.coerceIn(0, pages.lastIndex)
    val isLastPage = currentPage == pages.lastIndex

    fun finish(openProfile: Boolean = false) {
        VerseTourController.stop()
        onFinished()
        if (openProfile) {
            navigator.push(VerseProfileScreen())
        }
    }

    fun goTo(page: Int) {
        scope.launch {
            if (reducedMotion) {
                pagerState.scrollToPage(page)
            } else {
                pagerState.animateScrollToPage(page)
            }
        }
    }

    // Back steps one page back; on the first page it leaves the tour
    // (same as Skip). The tour never traps the user.
    fun backOrSkip() {
        if (currentPage > 0) goTo(currentPage - 1) else finish()
    }

    Dialog(
        onDismissRequest = { backOrSkip() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(NavyTop, NavyBottom)))
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            // Header: golden V + progress + skip.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GoldenV(modifier = Modifier.size(34.dp))
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    if (isWhatsNew) {
                        Text(
                            text = stringResource(MR.strings.verse_onboard_whatsnew_title),
                            color = VerseGold,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Text(
                        text = stringResource(
                            MR.strings.verse_onboard_progress,
                            currentPage + 1,
                            pages.size,
                        ),
                        color = OnNavyMuted,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                if (!isLastPage) {
                    TextButton(
                        onClick = { finish() },
                        modifier = Modifier.heightIn(min = 48.dp),
                        colors = ButtonDefaults.textButtonColors(contentColor = OnNavyMuted),
                    ) {
                        Text(text = stringResource(MR.strings.verse_onboard_skip))
                    }
                }
            }
            LinearProgressIndicator(
                progress = { (currentPage + 1).toFloat() / pages.size },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .height(4.dp)
                    .clearAndSetSemantics {},
                color = VerseGold,
                trackColor = OnNavyMuted.copy(alpha = 0.25f),
            )

            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                beyondViewportPageCount = 1,
            ) { pageIndex ->
                val page = pages[pageIndex]
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 32.dp, vertical = 24.dp)
                        .semantics {
                            // TalkBack announces each page as it settles.
                            liveRegion = LiveRegionMode.Polite
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(120.dp)
                            .background(VerseGold.copy(alpha = 0.14f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = page.icon,
                            contentDescription = null,
                            tint = VerseGold,
                            modifier = Modifier.size(56.dp),
                        )
                    }
                    Spacer(Modifier.height(28.dp))
                    Text(
                        text = stringResource(page.titleRes),
                        color = OnNavy,
                        fontSize = 28.sp,
                        lineHeight = 34.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.semantics { heading() },
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = stringResource(page.bodyRes),
                        color = OnNavyMuted,
                        fontSize = 17.sp,
                        lineHeight = 25.sp,
                        textAlign = TextAlign.Center,
                    )
                    if (!isWhatsNew && pageIndex == 1) {
                        Spacer(Modifier.height(28.dp))
                        FinishActions(
                            onSignIn = { finish(openProfile = true) },
                        )
                    }
                    if (!isWhatsNew && pageIndex == pages.lastIndex) {
                        Spacer(Modifier.height(28.dp))
                        FinishActions(
                            onSignIn = { finish(openProfile = true) },
                        )
                    }
                }
            }

            // Dots (decorative; the progress text above carries the
            // same information for screen readers).
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
                    .clearAndSetSemantics {},
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                pages.indices.forEach { index ->
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 3.dp)
                            .size(width = if (index == currentPage) 22.dp else 8.dp, height = 8.dp)
                            .background(
                                if (index == currentPage) {
                                    VerseGold
                                } else {
                                    OnNavyMuted.copy(alpha = 0.35f)
                                },
                                RoundedCornerShape(4.dp),
                            ),
                    )
                }
            }

            // Back / Next (last page: one clear primary action).
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (currentPage > 0) {
                    TextButton(
                        onClick = { goTo(currentPage - 1) },
                        modifier = Modifier.heightIn(min = 48.dp),
                        colors = ButtonDefaults.textButtonColors(contentColor = OnNavy),
                    ) {
                        Text(text = stringResource(MR.strings.verse_onboard_back))
                    }
                } else {
                    Spacer(Modifier.width(88.dp))
                }
                VersePrimaryButton(
                    text = stringResource(
                        when {
                            isLastPage && isWhatsNew -> MR.strings.verse_onboard_got_it
                            isLastPage -> MR.strings.verse_onboard_start
                            else -> MR.strings.verse_onboard_next
                        },
                    ),
                    onClick = {
                        if (isLastPage) finish() else goTo(currentPage + 1)
                    },
                    modifier = Modifier.heightIn(min = 52.dp),
                )
            }
        }
    }
}

/**
 * Finish-page optional actions: sign-in (sync, comments, lists) and a
 * contextual notification-permission ask. Both are skippable; the
 * Start button below remains the way out.
 */
@Composable
private fun FinishActions(onSignIn: () -> Unit) {
    val context = LocalContext.current
    var notificationsOn by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) == PackageManager.PERMISSION_GRANTED,
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> notificationsOn = granted }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OutlinedButton(
            onClick = onSignIn,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp),
            shape = RoundedCornerShape(50),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = VerseGold),
        ) {
            Text(text = stringResource(MR.strings.verse_onboard_sign_in))
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            TextButton(
                onClick = {
                    if (!notificationsOn) {
                        permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                },
                enabled = !notificationsOn,
                modifier = Modifier.heightIn(min = 48.dp),
                colors = ButtonDefaults.textButtonColors(
                    contentColor = OnNavy,
                    disabledContentColor = VerseGold,
                ),
            ) {
                Text(
                    text = stringResource(
                        if (notificationsOn) {
                            MR.strings.verse_onboard_notifications_on
                        } else {
                            MR.strings.verse_onboard_notifications
                        },
                    ),
                )
            }
        }
    }
}

/** The golden winged-V mark, drawn as vector strokes (no image asset). */
@Composable
private fun GoldenV(modifier: Modifier = Modifier) {
    val description = stringResource(MR.strings.verse_onboard_welcome_title)
    Canvas(
        modifier = modifier.semantics { contentDescription = description },
    ) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(
            width = w * 0.11f,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        )
        // The V itself.
        val v = Path().apply {
            moveTo(w * 0.18f, h * 0.22f)
            lineTo(w * 0.5f, h * 0.88f)
            lineTo(w * 0.82f, h * 0.22f)
        }
        drawPath(v, VerseGold, style = stroke)
        // Wing strokes sweeping up from each arm.
        drawLine(
            VerseGold,
            Offset(w * 0.02f, h * 0.34f),
            Offset(w * 0.24f, h * 0.16f),
            strokeWidth = w * 0.07f,
            cap = StrokeCap.Round,
        )
        drawLine(
            VerseGold,
            Offset(w * 0.98f, h * 0.34f),
            Offset(w * 0.76f, h * 0.16f),
            strokeWidth = w * 0.07f,
            cap = StrokeCap.Round,
        )
    }
}
