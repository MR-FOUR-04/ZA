package eu.kanade.tachiyomi.ui.firstrun

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.ImageSearch
import androidx.compose.material.icons.filled.ImportExport
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import cafe.adriel.voyager.navigator.Navigator
import dev.icerock.moko.resources.StringResource
import eu.kanade.domain.base.BasePreferences
import eu.kanade.presentation.more.settings.screen.data.ImportLibraryScreen
import eu.kanade.presentation.theme.components.VersePrimaryButton
import eu.kanade.tachiyomi.data.backend.VerseAuthManager
import eu.kanade.tachiyomi.data.backend.VerseAuthState
import eu.kanade.tachiyomi.data.backend.VerseBackendConfig
import eu.kanade.tachiyomi.data.backend.VerseSignInResult
import eu.kanade.tachiyomi.ui.browse.unified.UnifiedSearchScreen
import eu.kanade.tachiyomi.ui.coachmark.CoachCardSlot
import eu.kanade.tachiyomi.ui.coachmark.CoachGold
import eu.kanade.tachiyomi.ui.coachmark.CoachSpotlight
import eu.kanade.tachiyomi.ui.download.DownloadsTab
import eu.kanade.tachiyomi.ui.home.HomeScreen
import eu.kanade.tachiyomi.ui.party.PartyScreen
import eu.kanade.tachiyomi.ui.sources.SourcesScreen
import eu.kanade.tachiyomi.ui.stats.StatsTab
import eu.kanade.tachiyomi.ui.updates.UpdatesTab
import kotlinx.coroutines.launch
import tachiyomi.i18n.MR
import tachiyomi.i18n.verse_generic_error
import tachiyomi.i18n.verse_onboard_back
import tachiyomi.i18n.verse_onboard_calendar_body
import tachiyomi.i18n.verse_onboard_calendar_title
import tachiyomi.i18n.verse_onboard_colorize_title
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
import tachiyomi.i18n.verse_sign_in_google
import tachiyomi.i18n.verse_system_title
import tachiyomi.i18n.verse_tour_colorize_body
import tachiyomi.i18n.verse_tour_downloads_body
import tachiyomi.i18n.verse_tour_downloads_title
import tachiyomi.i18n.verse_tour_finish_body
import tachiyomi.i18n.verse_tour_gate_sign_in_hint
import tachiyomi.i18n.verse_tour_gate_username_hint
import tachiyomi.i18n.verse_tour_hint_reader
import tachiyomi.i18n.verse_tour_hint_recap
import tachiyomi.i18n.verse_tour_hint_translate
import tachiyomi.i18n.verse_tour_system_body
import tachiyomi.i18n.verse_tour_updates_body
import tachiyomi.i18n.verse_tour_updates_title
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * Verse guided tour: the app itself is the classroom. Each stop
 * navigates to the real screen, spotlights the real control with
 * the shared coach-mark cut-out ([CoachSpotlight], the same engine
 * the party lobby uses), and explains it in a card that slides in
 * beside the spotlight. No book of pages: the user sees where
 * everything actually lives.
 *
 * Two modes share the stop machinery:
 * - [Mode.FULL]: first launch (after the language picker) and
 *   Settings replay. Stop 2 is the identity gate: the tour waits
 *   on the Profile tab, spotlighting the real sign-in button and
 *   then the real choose-username box, and only continues once the
 *   user is signed in with a username. There is no Skip before
 *   that point; Skip appears for every stop after it. A user who
 *   is already signed in with a username passes straight through
 *   and can skip from the first stop.
 * - [Mode.WHATS_NEW]: a short guided pass over the newest
 *   features for users who finished an earlier tour. No gate:
 *   existing users are never held up.
 *
 * Completion (finish or skip) is reported once through the
 * `onFinished` callback wired in MainActivity, which persists the
 * seen onboarding version. Nothing is persisted before that, so
 * process death mid-tour resumes at the saved stop; a resume past
 * the gate without a signed-in username is pulled back to the
 * gate stop.
 */
object VerseTourController {

    const val TARGET_HOME = "tab_home"
    const val TARGET_DISCOVER = "tab_discover"

    /** Legacy alias for the Discover tab target. */
    const val TARGET_BROWSE = TARGET_DISCOVER
    const val TARGET_LIBRARY = "tab_library"
    const val TARGET_AI = "tab_ai"
    const val TARGET_PROFILE = "tab_profile"
    const val TARGET_HOME_SEARCH = "home_search"
    const val TARGET_SYSTEM = "home_system"
    const val TARGET_SIGN_IN = "profile_sign_in"
    const val TARGET_USERNAME = "profile_username"
    const val TARGET_PROFILE_HEADER = "profile_header"
    const val TARGET_SOURCES = "sources_picker"
    const val TARGET_DOWNLOAD_ALL = "sources_download_all"
    const val TARGET_VIBE = "search_vibe"
    const val TARGET_IMPORT = "import_choose_file"
    const val TARGET_DOWNLOADS = "downloads_tabs"
    const val TARGET_TRANSLATED = "downloads_translated_tab"
    const val TARGET_COLORED = "downloads_colored_tab"
    const val TARGET_UPDATES = "updates_segments"
    const val TARGET_STATS = "stats_hero"

    /** Registered by the party lobby's own coachTargetHere. */
    const val TARGET_PARTY_CREATE = "party_create"

    enum class Mode { FULL, WHATS_NEW }

    var active by mutableStateOf(false)
        private set

    var mode by mutableStateOf(Mode.FULL)
        private set

    var stepIndex by mutableIntStateOf(0)
        private set

    /** Increments on every start, so a replay never inherits the last run. */
    var session by mutableIntStateOf(0)
        private set

    /** Root-coordinate bounds of every annotated real control. */
    val targets = mutableStateMapOf<String, Rect>()

    /** Starts the full tour from the first stop (first run, replay). */
    fun start() {
        session++
        mode = Mode.FULL
        stepIndex = 0
        targets.clear()
        active = true
    }

    fun startWhatsNew() {
        session++
        mode = Mode.WHATS_NEW
        stepIndex = 0
        targets.clear()
        active = true
    }

    /**
     * Starts (or resumes after recreation/process death) at [step] in
     * [startMode]. If the tour is already running in-process, the
     * current stop wins so rotation never restarts it.
     */
    fun startAt(step: Int, startMode: Mode = Mode.FULL) {
        if (!active) {
            session++
            mode = startMode
            stepIndex = step.coerceIn(0, VerseOnboardingLogic.stopCount(startMode) - 1)
            targets.clear()
            active = true
        }
    }

    fun registerTarget(id: String, rect: Rect) {
        if (targets[id] != rect) {
            targets[id] = rect
        }
    }

    internal fun clearTargets() {
        targets.clear()
    }

    internal fun setStep(index: Int) {
        stepIndex = index
    }

    internal fun stop() {
        active = false
        stepIndex = 0
        targets.clear()
    }
}

/** Which onboarding, if any, a launch should show. Pure and unit-tested. */
object VerseOnboardingLogic {

    /** Bump when a major feature release deserves a What's New pass. */
    const val CURRENT_VERSION = 2
    const val FULL_STOP_COUNT = 16
    const val WHATS_NEW_STOP_COUNT = 4

    /** Index of the identity gate inside the full tour. */
    const val GATE_STEP = 1

    enum class Gate { NONE, FULL_TOUR, WHATS_NEW }

    fun stopCount(mode: VerseTourController.Mode): Int = when (mode) {
        VerseTourController.Mode.FULL -> FULL_STOP_COUNT
        VerseTourController.Mode.WHATS_NEW -> WHATS_NEW_STOP_COUNT
    }

    /**
     * - Already saw this onboarding version: never nag again.
     * - Language picker not done yet: it goes first and starts the
     *   full tour itself when finished.
     * - Finished an earlier tour but not this version: What's New once.
     * - Everyone else (new install, or stopped mid-tour): full tour.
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

    /**
     * The identity gate is passed only by a signed-in user who has
     * chosen a username. The one exception is a build where sign-in
     * is not configured at all: there is no button to tap, so the
     * gate must not wedge the tour forever.
     */
    fun gatePassed(signedIn: Boolean, needsUsername: Boolean, signInConfigured: Boolean): Boolean =
        !signInConfigured || (signedIn && !needsUsername)

    /** Skip exists only after the gate (full tour) or always (What's New). */
    fun canSkip(mode: VerseTourController.Mode, gatePassed: Boolean): Boolean =
        mode == VerseTourController.Mode.WHATS_NEW || gatePassed

    /** Next is held only on the gate stop itself, until it is passed. */
    fun canAdvance(mode: VerseTourController.Mode, stepIndex: Int, gatePassed: Boolean): Boolean =
        mode == VerseTourController.Mode.WHATS_NEW || stepIndex != GATE_STEP || gatePassed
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
 * Marks a real control as a tour spotlight target. Bounds are in
 * root coordinates, matching the overlay. Stale bounds are dropped
 * by the tour on every destination change, so a disposed screen
 * never leaves a spotlight floating over the next one.
 */
fun Modifier.tourTarget(id: String): Modifier =
    this.onGloballyPositioned { VerseTourController.registerTarget(id, it.boundsInRoot()) }

/** Where a stop takes the user before it explains anything. */
private enum class Destination {
    HOME,
    PROFILE,
    AI,
    LIBRARY,
    SOURCES,
    SEARCH,
    IMPORT,
    DOWNLOADS,
    UPDATES,
    CALENDAR,
    STATS,
    PARTY,
}

private data class TourStop(
    val destination: Destination,
    val targetId: String,
    val icon: ImageVector,
    val titleRes: StringResource,
    val bodyRes: StringResource,
    val hintRes: StringResource? = null,
)

private val fullStops = listOf(
    TourStop(
        Destination.HOME,
        VerseTourController.TARGET_HOME_SEARCH,
        Icons.AutoMirrored.Filled.MenuBook,
        MR.strings.verse_onboard_welcome_title,
        MR.strings.verse_onboard_welcome_body,
    ),
    // Identity gate: sign in and claim a username on the real
    // Profile tab. The spotlight target follows the auth state.
    TourStop(
        Destination.PROFILE,
        VerseTourController.TARGET_SIGN_IN,
        Icons.Filled.Badge,
        MR.strings.verse_onboard_identity_title,
        MR.strings.verse_onboard_identity_body,
    ),
    TourStop(
        Destination.HOME,
        VerseTourController.TARGET_SYSTEM,
        Icons.Filled.Insights,
        MR.strings.verse_system_title,
        MR.strings.verse_tour_system_body,
    ),
    TourStop(
        Destination.SOURCES,
        VerseTourController.TARGET_SOURCES,
        Icons.Filled.Extension,
        MR.strings.verse_onboard_sources_title,
        MR.strings.verse_onboard_sources_body,
    ),
    TourStop(
        Destination.SEARCH,
        VerseTourController.TARGET_VIBE,
        Icons.Filled.ImageSearch,
        MR.strings.verse_onboard_vibe_title,
        MR.strings.verse_onboard_vibe_body,
    ),
    TourStop(
        Destination.IMPORT,
        VerseTourController.TARGET_IMPORT,
        Icons.Filled.ImportExport,
        MR.strings.verse_onboard_import_title,
        MR.strings.verse_onboard_import_body,
    ),
    TourStop(
        Destination.DOWNLOADS,
        VerseTourController.TARGET_DOWNLOADS,
        Icons.Filled.Download,
        MR.strings.verse_tour_downloads_title,
        MR.strings.verse_tour_downloads_body,
    ),
    TourStop(
        Destination.DOWNLOADS,
        VerseTourController.TARGET_TRANSLATED,
        Icons.Filled.Translate,
        MR.strings.verse_onboard_translate_title,
        MR.strings.verse_onboard_translate_body,
        hintRes = MR.strings.verse_tour_hint_translate,
    ),
    TourStop(
        Destination.DOWNLOADS,
        VerseTourController.TARGET_COLORED,
        Icons.Filled.Palette,
        MR.strings.verse_onboard_colorize_title,
        MR.strings.verse_tour_colorize_body,
    ),
    // Panel share/comments live inside the reader, which needs a
    // chapter; the stop lands on the Library, where chapters open,
    // and the hint says exactly where the buttons are.
    TourStop(
        Destination.LIBRARY,
        VerseTourController.TARGET_LIBRARY,
        Icons.Filled.Forum,
        MR.strings.verse_onboard_share_title,
        MR.strings.verse_onboard_share_body,
        hintRes = MR.strings.verse_tour_hint_reader,
    ),
    TourStop(
        Destination.AI,
        VerseTourController.TARGET_AI,
        Icons.Filled.History,
        MR.strings.verse_onboard_recap_title,
        MR.strings.verse_onboard_recap_body,
        hintRes = MR.strings.verse_tour_hint_recap,
    ),
    TourStop(
        Destination.UPDATES,
        VerseTourController.TARGET_UPDATES,
        Icons.Filled.SystemUpdate,
        MR.strings.verse_tour_updates_title,
        MR.strings.verse_tour_updates_body,
    ),
    TourStop(
        Destination.CALENDAR,
        VerseTourController.TARGET_UPDATES,
        Icons.Filled.CalendarMonth,
        MR.strings.verse_onboard_calendar_title,
        MR.strings.verse_onboard_calendar_body,
    ),
    TourStop(
        Destination.STATS,
        VerseTourController.TARGET_STATS,
        Icons.Filled.Insights,
        MR.strings.verse_onboard_stats_title,
        MR.strings.verse_onboard_stats_body,
    ),
    TourStop(
        Destination.PARTY,
        VerseTourController.TARGET_PARTY_CREATE,
        Icons.Filled.Groups,
        MR.strings.verse_onboard_party_title,
        MR.strings.verse_onboard_party_body,
    ),
    TourStop(
        Destination.HOME,
        VerseTourController.TARGET_HOME,
        Icons.Filled.CheckCircle,
        MR.strings.verse_onboard_finish_title,
        MR.strings.verse_tour_finish_body,
    ),
)

private val whatsNewStops = listOf(
    fullStops[7], // Translate
    fullStops[9], // Share panels, comments
    fullStops[12], // Calendar
    fullStops[13], // Stats
)

// Verse identity, fixed in both themes like the splash/share card.
private val CardNavy = Color(0xFF0B1226)
private val OnNavy = Color.White
private val OnNavyMuted = Color(0xFFC9D2E8)

@Composable
fun VerseTourOverlay(
    navigator: Navigator,
    onFinished: () -> Unit,
) {
    if (!VerseTourController.active) return

    val mode = VerseTourController.mode
    val stops = if (mode == VerseTourController.Mode.WHATS_NEW) whatsNewStops else fullStops
    val isWhatsNew = mode == VerseTourController.Mode.WHATS_NEW
    val stepIndex = VerseTourController.stepIndex.coerceIn(0, stops.lastIndex)
    val stop = stops[stepIndex]
    val isLastStop = stepIndex == stops.lastIndex
    val context = LocalContext.current
    val layoutDirection = LocalLayoutDirection.current

    val authManager = remember { Injekt.get<VerseAuthManager>() }
    val backendConfig = remember { Injekt.get<VerseBackendConfig>() }
    val authState by authManager.state.collectAsState()
    val signedIn = authState is VerseAuthState.SignedIn
    val needsUsername = (authState as? VerseAuthState.SignedIn)?.needsUsername == true
    val gatePassed = VerseOnboardingLogic.gatePassed(
        signedIn = signedIn,
        needsUsername = needsUsername,
        signInConfigured = backendConfig.isSignInConfigured,
    )
    val isGateStop = !isWhatsNew && stepIndex == VerseOnboardingLogic.GATE_STEP
    val canSkip = VerseOnboardingLogic.canSkip(mode, gatePassed)
    val canAdvance = VerseOnboardingLogic.canAdvance(mode, stepIndex, gatePassed)

    // Respect the system animator-duration setting: 0 means the user
    // asked for reduced motion, so transitions snap instead of glide.
    val reducedMotion = remember {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        ) == 0f
    }

    // A resume (process death, saved step) past the gate without a
    // signed-in username goes back to the gate: the tour never
    // continues past it unsigned.
    LaunchedEffect(gatePassed, stepIndex) {
        if (!isWhatsNew && !gatePassed && stepIndex > VerseOnboardingLogic.GATE_STEP) {
            VerseTourController.setStep(VerseOnboardingLogic.GATE_STEP)
        }
    }

    // Navigate to the stop's real screen. Consecutive stops on the
    // same destination (Downloads tabs, Updates/Calendar) keep the
    // screen and only move the spotlight. The destination key is
    // saveable so rotation never re-pushes the screen.
    var shownDestination by rememberSaveable(VerseTourController.session) {
        mutableStateOf<String?>(null)
    }
    LaunchedEffect(stepIndex, mode) {
        val destination = stop.destination
        if (shownDestination == destination.name) return@LaunchedEffect
        // Updates and Calendar are one screen with two segments:
        // flip the segment in place instead of re-pushing the screen.
        val updatesPair = setOf<String?>(Destination.UPDATES.name, Destination.CALENDAR.name)
        if (shownDestination in updatesPair && destination.name in updatesPair) {
            shownDestination = destination.name
            if (destination == Destination.CALENDAR) {
                UpdatesTab.requestCalendar()
            } else {
                UpdatesTab.requestUpdates()
            }
            return@LaunchedEffect
        }
        shownDestination = destination.name
        VerseTourController.clearTargets()
        if (navigator.items.size > 1) {
            navigator.popUntilRoot()
        }
        when (destination) {
            Destination.HOME -> HomeScreen.openTab(HomeScreen.Tab.Home)

            Destination.PROFILE -> HomeScreen.openTab(HomeScreen.Tab.More(toDownloads = false))

            Destination.AI -> HomeScreen.openTab(HomeScreen.Tab.Ai)

            Destination.LIBRARY -> HomeScreen.openTab(HomeScreen.Tab.Library())

            Destination.SOURCES -> navigator.push(SourcesScreen())

            Destination.SEARCH -> navigator.push(UnifiedSearchScreen())

            Destination.IMPORT -> navigator.push(ImportLibraryScreen())

            Destination.DOWNLOADS -> navigator.push(DownloadsTab)

            Destination.UPDATES -> navigator.push(UpdatesTab)

            Destination.CALENDAR -> {
                UpdatesTab.requestCalendar()
                navigator.push(UpdatesTab)
            }

            Destination.STATS -> navigator.push(StatsTab)

            Destination.PARTY -> navigator.push(PartyScreen())
        }
    }

    var forward by remember { mutableStateOf(true) }

    fun goTo(index: Int) {
        forward = index > stepIndex
        VerseTourController.setStep(index.coerceIn(0, stops.lastIndex))
    }

    fun finish() {
        // Navigate home synchronously: stopping the tour disposes
        // this overlay (and its coroutine scope) immediately.
        if (navigator.items.size > 1) {
            navigator.popUntilRoot()
        }
        HomeScreen.openTabNow(HomeScreen.Tab.Home)
        VerseTourController.stop()
        onFinished()
    }

    // Back walks the stops backwards. Before the gate is passed it
    // never leaves the tour; after it, Back on the first stop ends
    // the tour like Skip.
    BackHandler {
        when {
            stepIndex > 0 -> goTo(stepIndex - 1)
            canSkip -> finish()
            else -> Unit
        }
    }

    // The gate spotlight follows the auth state: sign-in button,
    // then the choose-username box, then the finished profile.
    val targetId = if (isGateStop) {
        when {
            !signedIn -> VerseTourController.TARGET_SIGN_IN
            needsUsername -> VerseTourController.TARGET_USERNAME
            else -> VerseTourController.TARGET_PROFILE_HEADER
        }
    } else {
        stop.targetId
    }
    val target = VerseTourController.targets[targetId]

    Box(modifier = Modifier.fillMaxSize()) {
        CoachSpotlight(
            target = target,
            // Only the gate lets touches through the cut-out, so the
            // real sign-in button and username box stay usable.
            // Everywhere else the scrim holds the user on the tour.
            interactiveHole = isGateStop && !gatePassed,
            reducedMotion = reducedMotion,
        )
        CoachCardSlot(target = target) { maxCardHeight ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    // Never taller than the free side of the
                    // spotlight: the whole card scrolls inside the
                    // slot instead of covering the real control.
                    .heightIn(max = maxCardHeight)
                    .clip(RoundedCornerShape(24.dp))
                    .background(CardNavy)
                    .border(1.dp, CoachGold, RoundedCornerShape(24.dp))
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isWhatsNew) {
                        Text(
                            text = stringResource(MR.strings.verse_onboard_whatsnew_title),
                            color = CoachGold,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(
                        text = stringResource(
                            MR.strings.verse_onboard_progress,
                            stepIndex + 1,
                            stops.size,
                        ),
                        color = OnNavyMuted,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { (stepIndex + 1).toFloat() / stops.size },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clearAndSetSemantics {},
                    color = CoachGold,
                    trackColor = OnNavyMuted.copy(alpha = 0.25f),
                )
                Spacer(Modifier.height(14.dp))

                // Stop content slides in from the reading direction
                // of travel; RTL mirrors it.
                val slideSign = when {
                    reducedMotion -> 0
                    forward == (layoutDirection == LayoutDirection.Ltr) -> 1
                    else -> -1
                }
                AnimatedContent(
                    targetState = stepIndex,
                    transitionSpec = {
                        if (slideSign == 0) {
                            fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                        } else {
                            (
                                slideInHorizontally(tween(320)) { it / 3 * slideSign } +
                                    fadeIn(tween(320))
                                ) togetherWith (
                                slideOutHorizontally(tween(320)) { -it / 3 * slideSign } +
                                    fadeOut(tween(320))
                                )
                        }
                    },
                    label = "tourStop",
                ) { index ->
                    val shownStop = stops[index.coerceIn(0, stops.lastIndex)]
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .background(CoachGold.copy(alpha = 0.14f), CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = shownStop.icon,
                                    contentDescription = null,
                                    tint = CoachGold,
                                    modifier = Modifier.size(24.dp),
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = stringResource(shownStop.titleRes),
                                color = OnNavy,
                                fontSize = 20.sp,
                                lineHeight = 26.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .weight(1f)
                                    .semantics { heading() },
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = stringResource(shownStop.bodyRes),
                            color = OnNavyMuted,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        val hintRes = when {
                            isGateStop && !signedIn -> MR.strings.verse_tour_gate_sign_in_hint
                            isGateStop && needsUsername -> MR.strings.verse_tour_gate_username_hint
                            else -> shownStop.hintRes
                        }
                        if (hintRes != null) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = stringResource(hintRes),
                                color = CoachGold,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        if (!isWhatsNew && index == stops.lastIndex) {
                            Spacer(Modifier.height(12.dp))
                            NotificationsAction()
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // Skip appears only once the gate is passed
                        // (or in What's New); before that there is
                        // simply no way past the identity stop.
                        AnimatedVisibility(
                            visible = canSkip && !isLastStop,
                            enter = fadeIn() + expandVertically(),
                            exit = fadeOut() + shrinkVertically(),
                        ) {
                            TextButton(
                                onClick = { finish() },
                                modifier = Modifier.heightIn(min = 48.dp),
                                colors = ButtonDefaults.textButtonColors(
                                    contentColor = OnNavyMuted,
                                ),
                            ) {
                                Text(text = stringResource(MR.strings.verse_onboard_skip))
                            }
                        }
                        if (stepIndex > 0) {
                            TextButton(
                                onClick = { goTo(stepIndex - 1) },
                                modifier = Modifier.heightIn(min = 48.dp),
                                colors = ButtonDefaults.textButtonColors(contentColor = OnNavy),
                            ) {
                                Text(text = stringResource(MR.strings.verse_onboard_back))
                            }
                        }
                    }
                    if (isGateStop && !signedIn && backendConfig.isSignInConfigured) {
                        // Same action as the spotlighted real button,
                        // for anyone who reaches for the card first.
                        GateSignInButton(authManager = authManager)
                    } else {
                        AnimatedVisibility(
                            visible = canAdvance,
                            enter = fadeIn() + expandVertically(),
                            exit = fadeOut() + shrinkVertically(),
                        ) {
                            VersePrimaryButton(
                                text = stringResource(
                                    when {
                                        isLastStop && isWhatsNew -> MR.strings.verse_onboard_got_it
                                        isLastStop -> MR.strings.verse_onboard_start
                                        else -> MR.strings.verse_onboard_next
                                    },
                                ),
                                onClick = {
                                    if (isLastStop) finish() else goTo(stepIndex + 1)
                                },
                                modifier = Modifier.heightIn(min = 52.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Card-side sign-in for the gate stop; the spotlighted profile button does the same. */
@Composable
private fun GateSignInButton(authManager: VerseAuthManager) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var signingIn by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }

    Column(horizontalAlignment = Alignment.End) {
        if (failed) {
            Text(
                text = stringResource(MR.strings.verse_generic_error),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(6.dp))
        }
        VersePrimaryButton(
            text = stringResource(MR.strings.verse_sign_in_google),
            enabled = !signingIn,
            onClick = {
                val activity = context as? Activity ?: return@VersePrimaryButton
                signingIn = true
                failed = false
                scope.launch {
                    val result = try {
                        authManager.signIn(activity)
                    } finally {
                        signingIn = false
                    }
                    if (result is VerseSignInResult.Failure) {
                        failed = true
                    }
                }
            },
            modifier = Modifier.heightIn(min = 52.dp),
        )
    }
}

/** Finish-stop notification permission ask; the Start button remains the way out. */
@Composable
private fun NotificationsAction() {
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
                disabledContentColor = CoachGold,
            ),
        ) {
            Icon(
                imageVector = Icons.Filled.Notifications,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(8.dp))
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
