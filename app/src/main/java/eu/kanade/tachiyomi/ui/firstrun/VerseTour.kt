package eu.kanade.tachiyomi.ui.firstrun

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isFinite
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import cafe.adriel.voyager.navigator.Navigator
import dev.icerock.moko.resources.StringResource
import eu.kanade.domain.base.BasePreferences
import eu.kanade.presentation.theme.VerseRadius
import eu.kanade.presentation.theme.components.VersePrimaryButton
import eu.kanade.tachiyomi.ui.home.HomeScreen
import eu.kanade.tachiyomi.ui.sources.SourcesScreen
import kotlinx.coroutines.launch
import tachiyomi.i18n.MR
import tachiyomi.i18n.verse_sources_language_tip
import tachiyomi.i18n.verse_tour_browse
import tachiyomi.i18n.verse_tour_browse_title
import tachiyomi.i18n.verse_tour_done
import tachiyomi.i18n.verse_tour_done_title
import tachiyomi.i18n.verse_tour_finish
import tachiyomi.i18n.verse_tour_home
import tachiyomi.i18n.verse_tour_home_title
import tachiyomi.i18n.verse_tour_library
import tachiyomi.i18n.verse_tour_library_title
import tachiyomi.i18n.verse_tour_next
import tachiyomi.i18n.verse_tour_skip
import tachiyomi.i18n.verse_tour_sources_hint
import tachiyomi.i18n.verse_tour_sources_title
import tachiyomi.i18n.verse_tour_start_reading
import tachiyomi.i18n.verse_tour_step_progress
import tachiyomi.presentation.core.components.material.TextButton
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import kotlin.math.roundToInt

/**
 * Guided first-run tour: dims the screen, spotlights one control at a
 * time and explains it in one short sentence. The tour really navigates
 * (Discover tab, Sources room, Library tab) so a total beginner ends up
 * exactly where sources are downloaded.
 *
 * Replay: Settings should call [BasePreferences.replayVerseTour]
 * (clears the `first_run_v2_tour_done` flag and starts the tour).
 * Finishing or skipping the tour sets the flag again via the
 * `onFinished` callback wired in MainActivity.
 */
object VerseTourController {

    const val TARGET_HOME = "tab_home"
    const val TARGET_DISCOVER = "tab_discover"

    /** Legacy alias for the Discover tab target. */
    const val TARGET_BROWSE = TARGET_DISCOVER
    const val TARGET_LIBRARY = "tab_library"
    const val TARGET_DOWNLOAD_ALL = "sources_download_all"

    var active by mutableStateOf(false)
        private set

    var stepIndex by mutableIntStateOf(0)
        private set

    val targets = mutableStateMapOf<String, Rect>()

    /**
     * Starts the tour, or restarts it from the first step when a
     * replay is tapped mid-tour. There is only ever one tour: a
     * replay never stacks a second prompt over the first.
     */
    fun start() {
        stepIndex = 0
        active = true
    }

    /**
     * Starts the tour at [step] unless it is already running.
     * Activity recreation (rotation, font scale, multi-window)
     * re-runs the first-run effect while this controller survives
     * in-process: resuming must keep the current step instead of
     * restarting at step 0. After process death the caller passes
     * the saved step so the tour continues where it left off.
     * Stale target rects are dropped either way: after recreation
     * they describe the old window geometry.
     */
    fun startAt(step: Int) {
        if (!active) {
            stepIndex = step.coerceAtLeast(0)
            active = true
        }
        targets.clear()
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

    /** Drops a stale spotlight rect so the step waits for a fresh one. */
    internal fun clearTarget(id: String) {
        targets.remove(id)
    }
}

/** Replay trigger for Settings: reset the tour flag and start the tour. */
fun BasePreferences.replayVerseTour() {
    firstRunV2TourDone().set(false)
    VerseTourController.start()
}

fun Modifier.tourTarget(id: String): Modifier {
    return composed {
        // Drop the rect when the target leaves composition (e.g.
        // rotation disposes the old window): a stale rect would
        // spotlight the wrong place until re-registration.
        DisposableEffect(id) {
            onDispose { VerseTourController.clearTarget(id) }
        }
        Modifier.onGloballyPositioned { coordinates ->
            // Screen-absolute rect: the overlay lives in its own
            // popup window whose root origin can differ from the
            // activity window's, so root-relative coordinates on
            // the two sides would misalign the spotlight by the
            // window-origin delta. Screen coordinates on both
            // sides cancel that delta statically.
            val position = coordinates.positionOnScreen()
            VerseTourController.registerTarget(
                id,
                Rect(
                    left = position.x,
                    top = position.y,
                    right = position.x + coordinates.size.width,
                    bottom = position.y + coordinates.size.height,
                ),
            )
        }
    }
}

private data class TourStep(
    val targetId: String?,
    val textRes: StringResource,
    val titleRes: StringResource? = null,
    val icon: ImageVector,
    /** Optional short tip shown in a highlighted box under the body. */
    val tipRes: StringResource? = null,
)

private val tourSteps = listOf(
    TourStep(
        VerseTourController.TARGET_HOME,
        MR.strings.verse_tour_home,
        MR.strings.verse_tour_home_title,
        Icons.Filled.Home,
    ),
    TourStep(
        VerseTourController.TARGET_DISCOVER,
        MR.strings.verse_tour_browse,
        MR.strings.verse_tour_browse_title,
        Icons.Filled.Explore,
    ),
    // Honest copy: the spotlight tap advances the tour; the real
    // download happens from the button after the tour ends.
    TourStep(
        VerseTourController.TARGET_DOWNLOAD_ALL,
        MR.strings.verse_tour_sources_hint,
        MR.strings.verse_tour_sources_title,
        Icons.Filled.Download,
        // Beginner tip: every source in their language means
        // richer search results and better data everywhere.
        tipRes = MR.strings.verse_sources_language_tip,
    ),
    TourStep(
        VerseTourController.TARGET_LIBRARY,
        MR.strings.verse_tour_library,
        MR.strings.verse_tour_library_title,
        Icons.Filled.LibraryBooks,
    ),
    TourStep(
        null,
        MR.strings.verse_tour_done,
        MR.strings.verse_tour_done_title,
        Icons.Filled.CheckCircle,
    ),
)

@Composable
fun VerseTourOverlay(
    navigator: Navigator,
    onFinished: () -> Unit,
) {
    if (!VerseTourController.active) return

    val scope = rememberCoroutineScope()
    val stepIndex = VerseTourController.stepIndex.coerceIn(0, tourSteps.lastIndex)
    val step = tourSteps[stepIndex]
    val isLastStep = stepIndex == tourSteps.lastIndex

    fun finish(landOnSources: Boolean) {
        VerseTourController.stop()
        onFinished()
        if (landOnSources) {
            if (navigator.lastItem !is SourcesScreen) {
                navigator.push(SourcesScreen())
            }
        } else if (navigator.lastItem is SourcesScreen) {
            navigator.pop()
        }
    }

    /**
     * Skip — and Back, which means the same — ends the tour
     * where the user is looking: on the Sources step that is
     * the Sources room itself, so finishing there stays on
     * Sources instead of popping it away.
     */
    fun skip() {
        finish(landOnSources = stepIndex == 2)
    }

    /** "Start reading" ends the tour on Home, where titles are. */
    fun startReading() {
        VerseTourController.stop()
        onFinished()
        if (navigator.lastItem is SourcesScreen) {
            navigator.pop()
        }
        scope.launch { HomeScreen.openTab(HomeScreen.Tab.Home) }
    }

    fun next() {
        when (stepIndex) {
            0 -> {
                VerseTourController.setStep(1)
                scope.launch {
                    withFrameNanos {}
                    HomeScreen.openTab(HomeScreen.Tab.Browse())
                }
            }

            1 -> {
                // The spotlight must wait for the download button's
                // fresh position, not a stale rect from an earlier visit.
                VerseTourController.clearTarget(VerseTourController.TARGET_DOWNLOAD_ALL)
                VerseTourController.setStep(2)
                scope.launch {
                    withFrameNanos {}
                    if (navigator.lastItem !is SourcesScreen) {
                        navigator.push(SourcesScreen())
                    }
                }
            }

            2 -> {
                VerseTourController.setStep(3)
                scope.launch {
                    withFrameNanos {}
                    if (navigator.lastItem is SourcesScreen) {
                        navigator.pop()
                    }
                    HomeScreen.openTab(HomeScreen.Tab.Library())
                }
            }

            3 -> VerseTourController.setStep(4)

            else -> finish(landOnSources = true)
        }
    }

    val cardFocusRequester = remember { FocusRequester() }

    // A replay from Settings starts on the Home tab, not over Settings
    // or whatever tab the user was on.
    LaunchedEffect(stepIndex) {
        if (stepIndex == 0) {
            if (navigator.lastItem !is HomeScreen) {
                navigator.popUntilRoot()
            }
            HomeScreen.openTab(HomeScreen.Tab.Home)
        }
        // Step 3 must show the real Sources room even if the user reached
        // it through a replay from Settings.
        if (stepIndex == 2 && navigator.lastItem !is SourcesScreen) {
            withFrameNanos {}
            if (navigator.lastItem !is SourcesScreen) {
                navigator.push(SourcesScreen())
            }
        }
        // Accessibility focus lands on the card at every
        // step, so a screen-reader user starts from the
        // step text instead of hunting for it. One frame
        // first: the card must be placed before it can take
        // focus.
        withFrameNanos {}
        runCatching { cardFocusRequester.requestFocus() }
    }

    var overlayOrigin by remember { mutableStateOf(Offset.Zero) }
    // False until the popup root's first layout reports
    // its screen origin: translating a target rect by the
    // initial Offset.Zero would draw the spotlight hole
    // shifted by the popup window's origin for one frame.
    var overlayMeasured by remember { mutableStateOf(false) }
    var cardHeightPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val targetRect = if (!overlayMeasured) {
        null
    } else {
        step.targetId?.let { VerseTourController.targets[it] }
            ?.translate(-overlayOrigin.x, -overlayOrigin.y)
    }

    // The tour runs in its own focusable popup window:
    // accessibility (and keyboard) focus is confined to
    // this window while the tour is up, so TalkBack swipe
    // traversal cannot wander into the content behind the
    // scrim. Spotlight geometry is screen-absolute on both
    // sides (target rects via positionOnScreen, popup root
    // via positionOnScreen), so the popup window's own
    // origin never shifts the hole. Back during the tour
    // means "skip", never a half-open navigation state:
    // the popup's dismiss request skips, exactly like the
    // Skip button — on the Sources step both stay on
    // Sources.
    Popup(
        alignment = Alignment.TopStart,
        offset = IntOffset(0, 0),
        onDismissRequest = { skip() },
        properties = PopupProperties(
            focusable = true,
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
        ),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                // One traversal group for the whole tour, so
                // accessibility traversal stays ordered inside
                // the popup window.
                .semantics { isTraversalGroup = true }
                .onGloballyPositioned {
                    val origin = it.positionOnScreen()
                    if (overlayOrigin != origin) overlayOrigin = origin
                    if (!overlayMeasured) overlayMeasured = true
                },
        ) {
            val tourMaxWidth = maxWidth
            val maxWidthPx = with(density) { tourMaxWidth.toPx() }
            val maxHeightPx = with(density) { maxHeight.toPx() }
            val holePadding = with(density) { 8.dp.toPx() }
            // Null until the overlay origin is first
            // measured (targetRect is null then), and null
            // while a targeted step's target has not
            // rendered yet: the scrim then has no spotlight
            // hole or ring — never a hole at the wrong
            // origin — and the card centers instead (see
            // the card's alpha below).
            val hole = targetRect?.let {
                Rect(
                    left = (it.left - holePadding).coerceAtLeast(0f),
                    top = (it.top - holePadding).coerceAtLeast(0f),
                    right = (it.right + holePadding).coerceAtMost(maxWidthPx),
                    bottom = (it.bottom + holePadding).coerceAtMost(maxHeightPx),
                )
            }
            // The spotlight glides between targets instead of
            // teleporting: the animated rect is read inside the
            // Canvas draw block, so animation frames redraw the
            // scrim only and never recompose the overlay. The
            // first hole snaps (no glide from a stale position);
            // a null hole (target not rendered yet) keeps the
            // last rect parked while the scrim shows no hole.
            val holeLeft = remember { Animatable(0f) }
            val holeTop = remember { Animatable(0f) }
            val holeRight = remember { Animatable(0f) }
            val holeBottom = remember { Animatable(0f) }
            var holeSnapped by remember { mutableStateOf(false) }
            LaunchedEffect(hole) {
                if (hole != null) {
                    if (!holeSnapped) {
                        holeLeft.snapTo(hole.left)
                        holeTop.snapTo(hole.top)
                        holeRight.snapTo(hole.right)
                        holeBottom.snapTo(hole.bottom)
                        holeSnapped = true
                    } else {
                        val spec = spring<Float>(stiffness = Spring.StiffnessMediumLow)
                        launch { holeLeft.animateTo(hole.left, spec) }
                        launch { holeTop.animateTo(hole.top, spec) }
                        launch { holeRight.animateTo(hole.right, spec) }
                        launch { holeBottom.animateTo(hole.bottom, spec) }
                    }
                }
            }
            val ringColor = MaterialTheme.colorScheme.primary
            val scrimPath = remember { Path() }

            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .clearAndSetSemantics {},
            ) {
                scrimPath.reset()
                scrimPath.fillType = PathFillType.EvenOdd
                scrimPath.addRect(Rect(0f, 0f, size.width, size.height))
                if (hole != null) {
                    scrimPath.addRoundRect(
                        RoundRect(
                            rect = Rect(holeLeft.value, holeTop.value, holeRight.value, holeBottom.value),
                            cornerRadius = CornerRadius(VerseRadius.card.toPx()),
                        ),
                    )
                }
                drawPath(path = scrimPath, color = Color.Black.copy(alpha = 0.72f))
                if (hole != null) {
                    drawRoundRect(
                        color = ringColor,
                        topLeft = Offset(holeLeft.value, holeTop.value),
                        size = androidx.compose.ui.geometry.Size(
                            holeRight.value - holeLeft.value,
                            holeBottom.value - holeTop.value,
                        ),
                        cornerRadius = CornerRadius(VerseRadius.card.toPx()),
                        style = Stroke(width = 2.dp.toPx()),
                    )
                }
            }

            // Block touches everywhere except the highlighted control and the card.
            // A pointer consumer, not a clickable: the blocker has
            // no action to announce, so it stays out of the
            // accessibility tree instead of landing as an
            // unlabeled button.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clearAndSetSemantics {}
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                awaitPointerEvent().changes.forEach { it.consume() }
                            }
                        }
                    },
            )
            if (hole != null) {
                val spotlightLabel = stringResource(MR.strings.verse_tour_next)
                Box(
                    modifier = Modifier
                        .offset {
                            IntOffset(hole.left.roundToInt(), hole.top.roundToInt())
                        }
                        .size(
                            width = with(density) { hole.width.toDp() },
                            height = with(density) { hole.height.toDp() },
                        )
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClickLabel = spotlightLabel,
                            role = Role.Button,
                        ) {
                            // Tapping the spotlight advances the tour on
                            // every step. The copy never promises the tap
                            // itself downloads anything.
                            next()
                        },
                )
            }

            val cardVisible = overlayMeasured && (hole == null || cardHeightPx > 0)
            val cardAlpha by animateFloatAsState(
                targetValue = if (cardVisible) 1f else 0f,
                animationSpec = tween(durationMillis = 220),
                label = "tourCardAlpha",
            )
            val marginPx = with(density) { MaterialTheme.padding.medium.toPx() }
            val gapPx = with(density) { MaterialTheme.padding.medium.toPx() }
            val cardModifier = if (hole == null) {
                Modifier.align(Alignment.Center)
            } else {
                val belowTarget = hole.center.y < maxHeightPx / 2
                val cardTopPx = if (belowTarget) {
                    hole.bottom + gapPx
                } else {
                    hole.top - gapPx - cardHeightPx
                }
                Modifier.offset {
                    IntOffset(
                        x = marginPx.roundToInt(),
                        y = cardTopPx.roundToInt()
                            .coerceIn(0, (maxHeightPx - cardHeightPx).roundToInt().coerceAtLeast(0)),
                    )
                }
            }

            Card(
                modifier = cardModifier
                    .width(maxWidth - MaterialTheme.padding.medium * 2)
                    // The card never grows past the viewport: at
                    // fontScale 2.0 the tallest step measures
                    // 828dp on a 568dp screen and Next/Skip fell
                    // off the bottom. Capped at the viewport less
                    // the card's own margins, the content scrolls
                    // instead; when it fits, the card keeps its
                    // natural height and centers as before.
                    .heightIn(max = maxHeight - MaterialTheme.padding.medium * 2)
                    // Focus lands here at every step (see the
                    // step effect): the card leads traversal
                    // inside the tour window.
                    .focusRequester(cardFocusRequester)
                    .focusable()
                    .semantics {
                        isTraversalGroup = true
                        traversalIndex = -1f
                    }
                    // Stay invisible only until the overlay
                    // origin is measured (and, when a hole
                    // anchors the card, until the card itself
                    // is measured), so no frame ever shows
                    // the spotlight or the card at a stale
                    // position. A targeted step whose target
                    // has not rendered yet — the Sources room
                    // still loading, or its error hero — has
                    // no hole: the card shows centered over
                    // the dimmed screen with Skip/Next
                    // visible instead of leaving a sighted
                    // beginner facing a dimmed void whose
                    // touches are consumed. When the target
                    // renders, its rect arrives and the card
                    // moves to the spotlight. TalkBack is
                    // unaffected: alpha never removed the
                    // card from the semantics tree.
                    .graphicsLayer {
                        alpha = cardAlpha
                        translationY = (1f - cardAlpha) * 24.dp.toPx()
                    }
                    .onSizeChanged { cardHeightPx = it.height },
                shape = RoundedCornerShape(VerseRadius.card),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
            ) {
                // Each step starts unscrolled: a scroll position
                // earned on a tall step must not hide the next
                // step's first line.
                val cardScrollState = rememberScrollState()
                LaunchedEffect(stepIndex) { cardScrollState.scrollTo(0) }
                run {
                    Column(
                        modifier = Modifier
                            .verticalScroll(cardScrollState)
                            .padding(MaterialTheme.padding.large),
                        verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                    ) {
                        // Live region: each new step's text is
                        // announced as it appears, so a screen-reader
                        // user hears the step change without hunting
                        // for the card.
                        AnimatedContent(
                            targetState = stepIndex,
                            transitionSpec = {
                                (fadeIn(tween(180)) + slideInVertically { it / 6 })
                                    .togetherWith(fadeOut(tween(120)))
                            },
                            label = "tourStepContent",
                        ) { index ->
                            val animatedStep = tourSteps[index]
                            Column(
                                modifier = Modifier.semantics {
                                    liveRegion = LiveRegionMode.Polite
                                },
                                verticalArrangement = Arrangement.spacedBy(
                                    MaterialTheme.padding.small,
                                ),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(
                                        MaterialTheme.padding.small,
                                    ),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .background(
                                                MaterialTheme.colorScheme.primaryContainer,
                                                CircleShape,
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = animatedStep.icon,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.size(22.dp),
                                        )
                                    }
                                    Column {
                                        Text(
                                            text = stringResource(
                                                MR.strings.verse_tour_step_progress,
                                                index + 1,
                                                tourSteps.size,
                                            ),
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        animatedStep.titleRes?.let { titleRes ->
                                            Text(
                                                text = stringResource(titleRes),
                                                style = MaterialTheme.typography.titleLarge,
                                                fontWeight = FontWeight.Bold,
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = stringResource(animatedStep.textRes),
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                animatedStep.tipRes?.let { tipRes ->
                                    Surface(
                                        shape = RoundedCornerShape(VerseRadius.card),
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(
                                                MaterialTheme.padding.small,
                                            ),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(
                                                MaterialTheme.padding.small,
                                            ),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Info,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme
                                                    .onPrimaryContainer,
                                                modifier = Modifier.size(20.dp),
                                            )
                                            Text(
                                                text = stringResource(tipRes),
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme
                                                    .onPrimaryContainer,
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            tourSteps.indices.forEach { index ->
                                val dotWidth by animateDpAsState(
                                    targetValue = if (index == stepIndex) 24.dp else 8.dp,
                                    animationSpec = spring(
                                        stiffness = Spring.StiffnessMediumLow,
                                    ),
                                    label = "tourDot",
                                )
                                Surface(
                                    shape = RoundedCornerShape(4.dp),
                                    color = if (index == stepIndex) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant
                                    },
                                    modifier = Modifier.size(width = dotWidth, height = 8.dp),
                                ) {}
                            }
                        }
                        TourButtons(
                            isLastStep = isLastStep,
                            textWidth = tourMaxWidth -
                                MaterialTheme.padding.medium *
                                2 -
                                MaterialTheme.padding.large *
                                2,
                            onSkip = { skip() },
                            onNext = { next() },
                            onStartReading = { startReading() },
                            onFinish = { finish(landOnSources = true) },
                        )
                    }
                }
            }
        }
    }
}

/**
 * The card's Skip/Next (last step: Start reading/Finish)
 * pair. The pair shared one row with the progress dots, and
 * the neutral button was measured before the gold primary:
 * at 320dp the primary's label starved into its three-line
 * ellipsis cap in most locales. The dots now sit on their
 * own row and the split is measured from the real labels:
 * side by side (primary capped to what remains) only where
 * the primary label stays whole in three lines, stacked —
 * neutral above a full-width primary — everywhere else.
 * TalkBack order (neutral, then primary) is the composition
 * order in both shapes.
 */
@Composable
private fun TourButtons(
    isLastStep: Boolean,
    textWidth: Dp,
    onSkip: () -> Unit,
    onNext: () -> Unit,
    onStartReading: () -> Unit,
    onFinish: () -> Unit,
) {
    val neutralText = stringResource(
        if (isLastStep) MR.strings.verse_tour_start_reading else MR.strings.verse_tour_skip,
    )
    val primaryText = stringResource(
        if (isLastStep) MR.strings.verse_tour_finish else MR.strings.verse_tour_next,
    )
    val labelStyle = MaterialTheme.typography.labelLarge
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val measurer = rememberTextMeasurer()
    val plan = remember(
        neutralText,
        primaryText,
        labelStyle,
        textWidth,
        measurer,
        density.density,
        density.fontScale,
        layoutDirection,
    ) {
        tourButtonsPlan(
            measurer = measurer,
            density = density,
            layoutDirection = layoutDirection,
            neutralText = neutralText,
            primaryText = primaryText,
            labelStyle = labelStyle,
            textWidth = textWidth,
        )
    }
    val neutralButton = @Composable { modifier: Modifier ->
        // Neutral beside the gold primary: gold marks the one
        // main action, never two.
        TextButton(
            colors = ButtonDefaults.textButtonColors(
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
            onClick = if (isLastStep) onStartReading else onSkip,
            modifier = modifier.heightIn(min = 48.dp),
        ) {
            Text(text = neutralText)
        }
    }
    val primaryButton = @Composable { modifier: Modifier ->
        VersePrimaryButton(
            text = primaryText,
            onClick = if (isLastStep) onFinish else onNext,
            modifier = modifier,
        )
    }
    if (plan.stacked) {
        Column(
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
        ) {
            neutralButton(Modifier)
            primaryButton(Modifier.fillMaxWidth())
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            neutralButton(Modifier)
            primaryButton(Modifier.widthIn(max = plan.primaryMaxWidth))
        }
    }
}

/** How the tour buttons lay out: stacked, or side by side under a primary cap. */
private class TourButtonsPlan(
    val stacked: Boolean,
    val primaryMaxWidth: Dp,
)

/**
 * Measures the real neutral and primary labels: side by side
 * at natural width when both fit the text width, side by
 * side with the primary capped to what the neutral button
 * leaves when its label still fits three lines with no word
 * broken (the primary's own ellipsis cap), stacked
 * otherwise. Chrome: the neutral TextButton carries 24dp of
 * padding, the primary 48dp, with an 8dp gap between them.
 * An unbounded width (no call site has one) keeps the
 * side-by-side shape.
 */
private fun tourButtonsPlan(
    measurer: TextMeasurer,
    density: Density,
    layoutDirection: LayoutDirection,
    neutralText: String,
    primaryText: String,
    labelStyle: TextStyle,
    textWidth: Dp,
): TourButtonsPlan {
    if (!textWidth.isFinite) {
        return TourButtonsPlan(stacked = false, primaryMaxWidth = Dp.Infinity)
    }
    fun labelWidthPx(text: String): Int = measurer.measure(
        text = AnnotatedString(text),
        style = labelStyle,
        softWrap = false,
        layoutDirection = layoutDirection,
        density = density,
    ).size.width
    val textPx = with(density) { textWidth.roundToPx() }
    val gapPx = with(density) { 8.dp.roundToPx() }
    val neutralPx = labelWidthPx(neutralText) + with(density) { 24.dp.roundToPx() }
    val primaryPx = labelWidthPx(primaryText) + with(density) { 48.dp.roundToPx() }
    if (neutralPx + gapPx + primaryPx <= textPx) {
        return TourButtonsPlan(stacked = false, primaryMaxWidth = Dp.Infinity)
    }
    val cappedPx = textPx - gapPx - neutralPx
    val minPrimaryPx = with(density) { 96.dp.roundToPx() }
    val paddingPx = with(density) { 48.dp.roundToPx() }
    val cappedFits = cappedPx >= minPrimaryPx &&
        tourTextFits(
            measurer = measurer,
            density = density,
            layoutDirection = layoutDirection,
            text = primaryText,
            style = labelStyle,
            maxWidthPx = cappedPx - paddingPx,
            maxLines = 3,
        )
    return if (cappedFits) {
        TourButtonsPlan(
            stacked = false,
            primaryMaxWidth = with(density) { cappedPx.toDp() },
        )
    } else {
        TourButtonsPlan(stacked = true, primaryMaxWidth = Dp.Infinity)
    }
}

/**
 * True when [text] fits [maxWidthPx] in at most [maxLines]
 * lines with no word broken: the wrapped line count covers
 * ellipsis, and the widest unbreakable segment covers the
 * mid-word breaks the line count hides. Scripts without
 * spaces read as one segment and fail safe toward stacking.
 */
private fun tourTextFits(
    measurer: TextMeasurer,
    density: Density,
    layoutDirection: LayoutDirection,
    text: String,
    style: TextStyle,
    maxWidthPx: Int,
    maxLines: Int,
): Boolean {
    if (maxWidthPx <= 0) return false
    val layout = measurer.measure(
        text = AnnotatedString(text),
        style = style,
        constraints = Constraints(maxWidth = maxWidthPx),
        layoutDirection = layoutDirection,
        density = density,
    )
    if (layout.lineCount > maxLines) return false
    return text.split(TOUR_SEGMENT_REGEX).all { segment ->
        val word = segment.trimEnd()
        word.isEmpty() ||
            measurer.measure(
                text = AnnotatedString(word),
                style = style,
                softWrap = false,
                layoutDirection = layoutDirection,
                density = density,
            ).size.width <= maxWidthPx
    }
}

/** Split points for unbreakable segments: after space, hyphen, slash. */
private val TOUR_SEGMENT_REGEX = Regex("(?<=[\\s\\-/])")
