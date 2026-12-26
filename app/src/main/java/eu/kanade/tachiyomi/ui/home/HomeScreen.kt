package eu.kanade.tachiyomi.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isFinite
import androidx.compose.ui.unit.sp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import cafe.adriel.voyager.navigator.tab.LocalTabNavigator
import cafe.adriel.voyager.navigator.tab.TabNavigator
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.presentation.theme.verseAccentTextColor
import eu.kanade.presentation.util.Screen
import eu.kanade.presentation.util.isTabletUi
import eu.kanade.tachiyomi.data.metadata.WorkMetadataService
import eu.kanade.tachiyomi.extension.anime.AnimeExtensionManager
import eu.kanade.tachiyomi.extension.manga.MangaExtensionManager
import eu.kanade.tachiyomi.ui.ai.VerseAiTab
import eu.kanade.tachiyomi.ui.browse.BrowseTab
import eu.kanade.tachiyomi.ui.download.DownloadsTab
import eu.kanade.tachiyomi.ui.entries.anime.AnimeScreen
import eu.kanade.tachiyomi.ui.entries.manga.MangaScreen
import eu.kanade.tachiyomi.ui.firstrun.VerseTourController
import eu.kanade.tachiyomi.ui.firstrun.tourTarget
import eu.kanade.tachiyomi.ui.library.unified.UnifiedLibraryTab
import eu.kanade.tachiyomi.ui.profile.VerseProfileTab
import eu.kanade.tachiyomi.ui.sources.SourcesScreen
import eu.kanade.tachiyomi.util.system.isOnline
import eu.kanade.tachiyomi.util.system.networkStateFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mihon.domain.extension.manga.model.MangaContentWarning
import tachiyomi.domain.entries.anime.interactor.GetLibraryAnime
import tachiyomi.domain.entries.manga.interactor.GetLibraryManga
import tachiyomi.domain.library.anime.LibraryAnime
import tachiyomi.domain.library.manga.LibraryManga
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.library.unified.UnifiedLibraryLogic
import tachiyomi.i18n.MR
import tachiyomi.i18n.update_check_notification_ext_updates
import tachiyomi.i18n.verse_home_badge_unread
import tachiyomi.presentation.core.components.material.NavigationBar
import tachiyomi.presentation.core.components.material.NavigationRail
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.source.local.entries.anime.LocalAnimeSource
import tachiyomi.source.local.entries.manga.LocalMangaSource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import uy.kohesive.injekt.injectLazy

/**
 * Verse navigation shell.
 *
 * Bottom bar (icons always labeled): Home | Discover | AI | Library | Profile.
 *
 * Tab -> screen map:
 * - Home     -> [HomeTab]
 * - Discover -> [BrowseTab] (titles itself "Discover")
 * - AI       -> [VerseAiTab]
 * - Library  -> [UnifiedLibraryTab]
 * - Profile  -> [VerseProfileTab]
 *
 * Updates, History, Sources, Settings and Downloads are no longer
 * tabs; they stay reachable as pushed screens through
 * [VerseDestinations] (used by the Profile list) and through the
 * shortcut intents handled in [openTab]. Their screen classes
 * (UpdatesTab, HistoriesTab, MoreTab) are kept alive untouched.
 */
object HomeScreen : Screen() {

    private val librarySearchEvent = Channel<String>()
    private val openTabEvent = Channel<Tab>(Channel.BUFFERED)
    private val showBottomNavEvent = Channel<Boolean>()

    // Pull-refresh signal for the Library badge's adult pass:
    // Home's pull-to-refresh and Retry bump this tick so the
    // badge re-runs its unresolved keys alongside the rows,
    // instead of waiting for a library emission that may never
    // come while the user idles on Home.
    private val badgeRetryTick = MutableStateFlow(0)

    /** Home pull-refresh/Retry hook: re-run the badge adult pass. */
    fun requestBadgeAdultRetry() {
        badgeRetryTick.update { it + 1 }
    }

    private const val TAB_NAVIGATOR_KEY = "HomeTabs"

    /** Split points for unbreakable label segments: after space, hyphen, slash. */
    private val NAV_SEGMENT_REGEX = Regex("(?<=[\\s\\-/])")

    private val uiPreferences: UiPreferences by injectLazy()

    /** The five Verse tabs, in bottom-bar order. */
    private val tabs: List<eu.kanade.presentation.util.Tab> = listOf(
        HomeTab,
        BrowseTab,
        VerseAiTab,
        UnifiedLibraryTab,
        VerseProfileTab,
    )

    private val defaultTab: eu.kanade.presentation.util.Tab
        get() = uiPreferences.startScreen().get().tab
            .takeIf { start -> tabs.any { it::class == start::class } }
            ?: HomeTab

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        TabNavigator(
            tab = defaultTab,
            key = TAB_NAVIGATOR_KEY,
        ) { tabNavigator ->
            // Provide usable navigator to content screen
            CompositionLocalProvider(LocalNavigator provides navigator) {
                Scaffold(
                    startBar = {
                        if (isTabletUi()) {
                            NavigationRail {
                                val labels = tabs.map { tabLabel(it) }
                                // The rail is 80dp wide; labels
                                // get it minus 4dp padding a side.
                                val labelMaxWidth = 72.dp
                                val labelStyle = navLabelStyle(labels, labelMaxWidth, 80.dp, 1)
                                tabs.forEachIndexed { index, tab ->
                                    NavigationRailItem(tab, labels[index], labelStyle, labelMaxWidth)
                                }
                            }
                        }
                    },
                    bottomBar = {
                        if (!isTabletUi()) {
                            val bottomNavVisible by produceState(initialValue = true) {
                                showBottomNavEvent.receiveAsFlow().collectLatest { value = it }
                            }
                            AnimatedVisibility(
                                visible = bottomNavVisible,
                                enter = expandVertically(),
                                exit = shrinkVertically(),
                            ) {
                                BoxWithConstraints {
                                    val labels = tabs.map { tabLabel(it) }
                                    val density = LocalDensity.current
                                    val layoutDirection = LocalLayoutDirection.current
                                    val itemWidth = if (maxWidth.isFinite) {
                                        // The bar pads itself by the
                                        // navigation-bar insets, so
                                        // the items share what is
                                        // left of them, not the full
                                        // slot width.
                                        val barInsets = WindowInsets.navigationBars
                                        val barWidthPx = with(density) { maxWidth.roundToPx() } -
                                            barInsets.getLeft(density, layoutDirection) -
                                            barInsets.getRight(density, layoutDirection)
                                        with(density) { barWidthPx.toDp() } / tabs.size
                                    } else {
                                        80.dp
                                    }
                                    val labelMaxWidth = (itemWidth - 8.dp).coerceAtLeast(1.dp)
                                    val labelStyle = navLabelStyle(labels, labelMaxWidth, itemWidth, tabs.size)
                                    NavigationBar {
                                        tabs.forEachIndexed { index, tab ->
                                            NavigationBarItem(tab, labels[index], labelStyle, labelMaxWidth)
                                        }
                                    }
                                }
                            }
                        }
                    },
                    contentWindowInsets = WindowInsets(0),
                ) { contentPadding ->
                    Box(
                        modifier = Modifier
                            .padding(contentPadding)
                            .consumeWindowInsets(contentPadding),
                    ) {
                        val currentTab = tabNavigator.current
                        tabNavigator.saveableState(key = "currentTab", currentTab) {
                            currentTab.Content()
                        }
                    }
                }
            }

            BackHandler(
                enabled = tabNavigator.current != HomeTab,
                onBack = { tabNavigator.current = HomeTab },
            )

            LaunchedEffect(Unit) {
                launch {
                    librarySearchEvent.receiveAsFlow().collectLatest {
                        tabNavigator.current = UnifiedLibraryTab
                        UnifiedLibraryTab.search(it)
                    }
                }
                launch {
                    openTabEvent.receiveAsFlow().collectLatest {
                        when (it) {
                            is Tab.Home -> tabNavigator.current = HomeTab

                            is Tab.Ai -> tabNavigator.current = VerseAiTab

                            is Tab.AnimeLib -> {
                                tabNavigator.current = UnifiedLibraryTab
                                it.animeIdToOpen?.let { id -> navigator.push(AnimeScreen(id)) }
                            }

                            is Tab.Library -> {
                                tabNavigator.current = UnifiedLibraryTab
                                it.mangaIdToOpen?.let { id -> navigator.push(MangaScreen(id)) }
                            }

                            // No longer tabs: pushed as screens so every
                            // legacy shortcut keeps working.
                            is Tab.Updates -> VerseDestinations.openUpdates(navigator)

                            is Tab.History -> VerseDestinations.openHistory(navigator)

                            is Tab.Browse -> {
                                tabNavigator.current = BrowseTab
                                if (it.toExtensions) {
                                    navigator.push(
                                        SourcesScreen(
                                            initialSection = if (it.anime) {
                                                SourcesScreen.Section.AnimeExtensions
                                            } else {
                                                SourcesScreen.Section.MangaExtensions
                                            },
                                        ),
                                    )
                                }
                            }

                            is Tab.More -> {
                                tabNavigator.current = VerseProfileTab
                                if (it.toDownloads) {
                                    navigator.push(DownloadsTab)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun RowScope.NavigationBarItem(
        tab: eu.kanade.presentation.util.Tab,
        label: String,
        labelStyle: TextStyle,
        labelMaxWidth: Dp,
    ) {
        val tabNavigator = LocalTabNavigator.current
        val navigator = LocalNavigator.currentOrThrow
        val scope = rememberCoroutineScope()
        val selected = tabNavigator.current::class == tab::class
        NavigationBarItem(
            selected = selected,
            colors = NavigationBarItemDefaults.colors(
                selectedIconColor = verseAccentTextColor(),
                selectedTextColor = verseAccentTextColor(),
                // Subtle pill behind the selected icon so selection
                // is not color-only (accent at 16% over the bar;
                // icon stays >=4.7:1 on the blended pill in dark).
                indicatorColor = verseAccentTextColor().copy(alpha = 0.16f),
                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
            modifier = tourModifierFor(tab),
            onClick = {
                if (!selected) {
                    tabNavigator.current = tab
                } else {
                    scope.launch { tab.onReselect(navigator) }
                }
            },
            icon = { NavigationIconItem(tab) },
            label = {
                Text(
                    text = label,
                    style = labelStyle,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .padding(horizontal = 4.dp)
                        .widthIn(max = labelMaxWidth),
                )
            },
            alwaysShowLabel = true,
        )
    }

    @Composable
    fun NavigationRailItem(
        tab: eu.kanade.presentation.util.Tab,
        label: String,
        labelStyle: TextStyle,
        labelMaxWidth: Dp,
    ) {
        val tabNavigator = LocalTabNavigator.current
        val navigator = LocalNavigator.currentOrThrow
        val scope = rememberCoroutineScope()
        val selected = tabNavigator.current::class == tab::class
        NavigationRailItem(
            selected = selected,
            colors = NavigationRailItemDefaults.colors(
                selectedIconColor = verseAccentTextColor(),
                selectedTextColor = verseAccentTextColor(),
                // Subtle pill behind the selected icon so selection
                // is not color-only (accent at 16% over the bar;
                // icon stays >=4.7:1 on the blended pill in dark).
                indicatorColor = verseAccentTextColor().copy(alpha = 0.16f),
                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
            modifier = tourModifierFor(tab),
            onClick = {
                if (!selected) {
                    tabNavigator.current = tab
                } else {
                    scope.launch { tab.onReselect(navigator) }
                }
            },
            icon = { NavigationIconItem(tab) },
            label = {
                Text(
                    text = label,
                    style = labelStyle,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .padding(horizontal = 4.dp)
                        .widthIn(max = labelMaxWidth),
                )
            },
            alwaysShowLabel = true,
        )
    }

    /**
     * One shared label style for all five nav items, sized
     * so every label fits whole. At the shipped 13sp the
     * one-line cap ellipsized labels even at fontScale 1.0
     * (Georgian Library, Tamil Discover at 320dp), and the
     * Arabic Profile label truncated at fontScale 1.6 at
     * every width. Labels may now take two lines, and the
     * shared size shrinks in measured steps — the largest
     * size at which all five labels fit two lines with no
     * word broken inside [labelMaxWidth] — down to an
     * effective 10sp floor, so the five labels always
     * match each other and none loses glyphs. The bar
     * grows past 80dp when two lines need it (the Scaffold
     * inset follows the measured bar height), the items
     * keep their full-width touch targets, and TalkBack
     * still reads the same label text.
     *
     * The planned width is the smaller of the label cap
     * and the narrowest item slot minus the label's own
     * 4dp-a-side padding, all in pixels: rounding the cap
     * alone can leave the plan 1px wider than the slot
     * the label actually renders in, and a word the plan
     * accepted then breaks mid-word on screen.
     */
    @Composable
    private fun navLabelStyle(
        labels: List<String>,
        labelMaxWidth: Dp,
        itemWidth: Dp,
        itemCount: Int,
    ): TextStyle {
        val baseStyle = MaterialTheme.typography.labelMedium
        val density = LocalDensity.current
        val layoutDirection = LocalLayoutDirection.current
        val measurer = rememberTextMeasurer()
        return remember(
            labels,
            labelMaxWidth,
            itemWidth,
            itemCount,
            measurer,
            density.density,
            density.fontScale,
            layoutDirection,
            baseStyle,
        ) {
            val labelMaxPx = with(density) { labelMaxWidth.coerceAtLeast(1.dp).roundToPx() }
            val itemPx = with(density) { (itemWidth * itemCount).roundToPx() } / itemCount
            val padPx = with(density) { 4.dp.roundToPx() } * 2
            val availPx = minOf(labelMaxPx, itemPx - padPx).coerceAtLeast(1)
            fun fitsAt(fontSizeSp: Float): Boolean {
                val style = baseStyle.copy(
                    fontSize = fontSizeSp.sp,
                    lineHeight = (fontSizeSp * 18f / 13f).sp,
                )
                return labels.all { label ->
                    val layout = measurer.measure(
                        text = AnnotatedString(label),
                        style = style,
                        maxLines = Int.MAX_VALUE,
                        constraints = Constraints(maxWidth = availPx),
                        layoutDirection = layoutDirection,
                        density = density,
                    )
                    layout.lineCount <= 2 &&
                        label.split(NAV_SEGMENT_REGEX).all { segment ->
                            val word = segment.trimEnd()
                            word.isEmpty() ||
                                measurer.measure(
                                    text = AnnotatedString(word),
                                    style = style,
                                    softWrap = false,
                                    layoutDirection = layoutDirection,
                                    density = density,
                                ).size.width <= availPx
                        }
                }
            }
            // The floor is an effective 10sp on screen: the
            // base size before the user's font scale applies.
            val floorSp = 10f / density.fontScale
            var fontSizeSp = 13f
            while (fontSizeSp > floorSp && !fitsAt(fontSizeSp)) {
                fontSizeSp -= 0.25f
            }
            val chosenSp = fontSizeSp.coerceAtLeast(floorSp)
            baseStyle.copy(
                fontSize = chosenSp.sp,
                lineHeight = (chosenSp * 18f / 13f).sp,
            )
        }
    }

    /** Bottom-bar label for [tab]: each tab titles itself. */
    @Composable
    private fun tabLabel(tab: eu.kanade.presentation.util.Tab): String {
        return tab.options.title
    }

    private fun tourModifierFor(tab: eu.kanade.presentation.util.Tab): Modifier {
        return when {
            HomeTab::class.isInstance(tab) -> Modifier.tourTarget(VerseTourController.TARGET_HOME)
            BrowseTab::class.isInstance(tab) -> Modifier.tourTarget(VerseTourController.TARGET_BROWSE)
            UnifiedLibraryTab::class.isInstance(tab) -> Modifier.tourTarget(VerseTourController.TARGET_LIBRARY)
            VerseAiTab::class.isInstance(tab) -> Modifier.tourTarget(VerseTourController.TARGET_AI)
            VerseProfileTab::class.isInstance(tab) -> Modifier.tourTarget(VerseTourController.TARGET_PROFILE)
            else -> Modifier
        }
    }

    @Composable
    private fun NavigationIconItem(tab: eu.kanade.presentation.util.Tab) {
        BadgedBox(
            badge = {
                when {
                    UnifiedLibraryTab::class.isInstance(tab) -> {
                        val badgeContext = LocalContext.current
                        val count by produceState(initialValue = 0) {
                            val pref = Injekt.get<LibraryPreferences>()
                            val sourcePref = Injekt.get<SourcePreferences>()
                            val mangaExtensions = Injekt.get<MangaExtensionManager>()
                            val animeExtensions = Injekt.get<AnimeExtensionManager>()
                            val metadataService = Injekt.get<WorkMetadataService>()
                            // Conf-3 adult entry keys resolved so
                            // far. The badge excludes known-adult
                            // unread below ALL, matching the
                            // filtered Library: a conf-3 adult
                            // title from a SAFE source must not
                            // inflate the count. Resolution
                            // mirrors HomeScreenModel (exact
                            // metadata only, entry source id +
                            // URL for the rank-2 proof, one entry
                            // at a time, service-cached); unknown
                            // entries count until their flag
                            // lands. A settled attempt carries the
                            // identity fingerprint it resolved
                            // (stored AniList id, title, source,
                            // URL): changed identity evidence — a
                            // manual match confirmed in-session, a
                            // title edit, a stored id landing —
                            // voids the mark, and the entry resolves
                            // afresh, so a title that becomes
                            // known-adult mid-session stops
                            // inflating the badge. Voiding the mark
                            // never voids a landed adult verdict:
                            // the adult key is retained (fail
                            // closed) until the fresh verdict
                            // settles, clearing only on a settled
                            // conf-3 non-adult verdict or a NoMatch,
                            // so a proven-adult entry never counts
                            // again while its re-resolution is in
                            // flight or failing offline. Only
                            // entries with unread/unseen items
                            // resolve — a verdict for a fully-read
                            // entry cannot move the count — ordered
                            // unread-first like Home (Continue
                            // entries first, then newest uploads),
                            // and every verdict write re-checks the
                            // fingerprint so a verdict for a drifted
                            // identity never lands. A Failure — an
                            // offline cold start above all —
                            // leaves the fingerprint unmarked
                            // under a short cooldown: passive
                            // library emissions wait it out, while
                            // connectivity recovery and Home
                            // pull-refresh retry at once, so the
                            // badge converges without waiting for
                            // a library change. The whole pass is
                            // gated on the show-count preference:
                            // with the count off there is no badge
                            // to protect, and collectLatest cancels
                            // the pass the moment it turns off.
                            val adultKeys = MutableStateFlow<Set<String>>(emptySet())
                            // The count stays unpublished (0)
                            // until the first reconcile has
                            // seeded persisted adult verdicts:
                            // publishing earlier would count
                            // unread chapters of entries a
                            // previous session already proved
                            // adult, before any lookup settles.
                            val badgeSeeded = MutableStateFlow(false)
                            val attemptedAdultFingerprints = mutableMapOf<String, String>()
                            val adultFailureCooldownUntilMs = mutableMapOf<String, Long>()
                            // Latest identity fingerprint per entry
                            // key, refreshed at every emission and
                            // re-read at verdict-write time: a
                            // verdict describes the fingerprint it
                            // was claimed under, and a drifted
                            // identity must not inherit it. Guarded
                            // by [badgeLock] because a cancelled
                            // pass and its replacement can briefly
                            // overlap while unwinding.
                            val badgeLock = Any()
                            val badgeFingerprints = mutableMapOf<String, String>()
                            fun badgeFingerprint(
                                anilistId: Long?,
                                title: String,
                                isAnime: Boolean,
                                source: Long,
                                url: String,
                            ): String {
                                // Full strings, never 32-bit
                                // hashCodes: the classic "Aa"/"BB"
                                // block collision would let a
                                // crafted title keep a settled
                                // attempt alive across an identity
                                // change. Length prefixes keep the
                                // field boundaries unambiguous.
                                // The manual-match proof key is
                                // part of the fingerprint:
                                // confirming a match to the id
                                // already stored changes no other
                                // input, yet it proves a conf-3
                                // identity the badge must honor
                                // in-session. Callers compute
                                // fingerprints on IO: the proof
                                // key may load its store once.
                                val proofKey = metadataService.manualMatchProofKey(
                                    title,
                                    isAnime,
                                    anilistId,
                                    source,
                                    url,
                                )
                                return "${anilistId ?: 0}|${title.length}:$title|" +
                                    "$source|${url.length}:$url|" +
                                    "${proofKey.length}:$proofKey"
                            }
                            // Same online definition as Home: the
                            // network flow only emits on changes,
                            // so seed it with the current state
                            // and re-read isOnline() per emission.
                            val onlineFlow = badgeContext.networkStateFlow()
                                .map { badgeContext.isOnline() }
                                .onStart { emit(badgeContext.isOnline()) }
                                .distinctUntilChanged()
                            launch {
                                pref.newShowUpdatesCount().changes().collectLatest { showCount ->
                                    if (!showCount) {
                                        // Re-enabling must re-seed
                                        // before the count publishes
                                        // again: verdicts persisted
                                        // while the count was off
                                        // are not in adultKeys yet.
                                        badgeSeeded.value = false
                                        return@collectLatest
                                    }
                                    var wasOnline = false
                                    var lastRetryTick = badgeRetryTick.value
                                    combine(
                                        Injekt.get<GetLibraryManga>().subscribe(),
                                        Injekt.get<GetLibraryAnime>().subscribe(),
                                        onlineFlow,
                                        badgeRetryTick,
                                    ) { libraryManga, libraryAnime, online, retryTick ->
                                        BadgeResolveInput(
                                            libraryManga,
                                            libraryAnime,
                                            online,
                                            retryTick,
                                        )
                                    }.collectLatest { input ->
                                        val libraryManga = input.libraryManga
                                        val libraryAnime = input.libraryAnime
                                        // Connectivity recovery and a
                                        // pull-refresh tick are explicit
                                        // retries: they bypass the
                                        // failure cooldown. A plain
                                        // library emission respects it.
                                        // collectLatest cancels an
                                        // in-flight pass when a newer
                                        // emission lands, so verdicts
                                        // for a stale snapshot stop
                                        // resolving instead of landing
                                        // late.
                                        val forceRetry = (input.online && !wasOnline) ||
                                            input.retryTick != lastRetryTick
                                        wasOnline = input.online
                                        lastRetryTick = input.retryTick
                                        // Reconcile settled marks
                                        // against current identity
                                        // evidence before resolving:
                                        // a changed fingerprint voids
                                        // the old attempt mark, but a
                                        // landed adult verdict is
                                        // retained (fail closed) until
                                        // the fresh verdict settles.
                                        // Fingerprints and persisted-
                                        // verdict seeding run on IO:
                                        // the proof key and the
                                        // verdict store may load
                                        // their files once, and this
                                        // pass otherwise runs on the
                                        // composition scope. Seeding
                                        // happens here, before the
                                        // offline return below, so an
                                        // offline cold start still
                                        // excludes proven-adult
                                        // unread from the count.
                                        val seededKeys = mutableSetOf<String>()
                                        val currentFingerprints = withContext(Dispatchers.IO) {
                                            val fingerprints = mutableMapOf<String, String>()
                                            libraryManga.forEach { entry ->
                                                val manga = entry.manga
                                                fingerprints["manga-${manga.id}"] =
                                                    badgeFingerprint(
                                                        manga.anilistId,
                                                        manga.title,
                                                        false,
                                                        manga.source,
                                                        manga.url,
                                                    )
                                            }
                                            libraryAnime.forEach { entry ->
                                                val anime = entry.anime
                                                fingerprints["anime-${anime.id}"] =
                                                    badgeFingerprint(
                                                        anime.anilistId,
                                                        anime.title,
                                                        true,
                                                        anime.source,
                                                        anime.url,
                                                    )
                                            }
                                            // Seed retained verdicts
                                            // persisted by an earlier
                                            // session for entries with
                                            // no settled verdict for
                                            // their current
                                            // fingerprint. A seeded
                                            // key clears only on a
                                            // settled conf-3 non-adult
                                            // verdict or a NoMatch,
                                            // exactly like a landed
                                            // in-session verdict.
                                            libraryManga.forEach { entry ->
                                                val manga = entry.manga
                                                val key = "manga-${manga.id}"
                                                val settled = synchronized(badgeLock) {
                                                    attemptedAdultFingerprints[key] ==
                                                        fingerprints[key]
                                                }
                                                if (!settled &&
                                                    metadataService.persistedAdultVerdict(
                                                        false,
                                                        manga.source,
                                                        manga.url,
                                                        fingerprints.getValue(key),
                                                    )
                                                ) {
                                                    seededKeys.add(key)
                                                }
                                            }
                                            libraryAnime.forEach { entry ->
                                                val anime = entry.anime
                                                val key = "anime-${anime.id}"
                                                val settled = synchronized(badgeLock) {
                                                    attemptedAdultFingerprints[key] ==
                                                        fingerprints[key]
                                                }
                                                if (!settled &&
                                                    metadataService.persistedAdultVerdict(
                                                        true,
                                                        anime.source,
                                                        anime.url,
                                                        fingerprints.getValue(key),
                                                    )
                                                ) {
                                                    seededKeys.add(key)
                                                }
                                            }
                                            fingerprints
                                        }
                                        val currentKeys = currentFingerprints.keys
                                        synchronized(badgeLock) {
                                            badgeFingerprints.clear()
                                            badgeFingerprints.putAll(currentFingerprints)
                                            currentFingerprints.forEach { (key, fingerprint) ->
                                                val attempted = attemptedAdultFingerprints[key]
                                                if (attempted != null && attempted != fingerprint) {
                                                    attemptedAdultFingerprints.remove(key)
                                                }
                                            }
                                            attemptedAdultFingerprints.keys.retainAll(currentKeys)
                                            adultFailureCooldownUntilMs.keys.retainAll(
                                                currentFingerprints.values.toSet(),
                                            )
                                            val pruneNowMs = System.currentTimeMillis()
                                            adultFailureCooldownUntilMs.entries
                                                .removeAll { it.value <= pruneNowMs }
                                        }
                                        adultKeys.update {
                                            it.intersect(currentKeys) + seededKeys
                                        }
                                        badgeSeeded.value = true
                                        // Offline: reconciliation above
                                        // still corrects the count
                                        // (retention keeps proven-adult
                                        // entries excluded), but no
                                        // lookup can settle; the
                                        // reconnect emission retries.
                                        if (!input.online) return@collectLatest
                                        val nowMs = System.currentTimeMillis()
                                        // Only entries whose verdict can
                                        // move the count resolve: a
                                        // fully-read entry contributes
                                        // zero either way. Order mirrors
                                        // Home priority — Continue
                                        // entries (started, most recent
                                        // activity first), then the
                                        // remaining unread by newest
                                        // upload — so the count
                                        // converges where the user is
                                        // actually reading first.
                                        val pending = (
                                            libraryManga
                                                .distinctBy { it.manga.id }
                                                .filter { it.unreadCount > 0 }
                                                .map { entry ->
                                                    val manga = entry.manga
                                                    BadgePendingEntry(
                                                        key = "manga-${manga.id}",
                                                        fingerprint = currentFingerprints
                                                            .getValue("manga-${manga.id}"),
                                                        isAnime = false,
                                                        title = manga.title,
                                                        anilistId = manga.anilistId,
                                                        source = manga.source,
                                                        url = manga.url,
                                                        readCount = entry.readCount,
                                                        lastActivity = entry.lastRead,
                                                        latestUpload = entry.latestUpload,
                                                    )
                                                } +
                                                libraryAnime
                                                    .distinctBy { it.anime.id }
                                                    .filter { it.unseenCount > 0 }
                                                    .map { entry ->
                                                        val anime = entry.anime
                                                        BadgePendingEntry(
                                                            key = "anime-${anime.id}",
                                                            fingerprint = currentFingerprints
                                                                .getValue("anime-${anime.id}"),
                                                            isAnime = true,
                                                            title = anime.title,
                                                            anilistId = anime.anilistId,
                                                            source = anime.source,
                                                            url = anime.url,
                                                            readCount = entry.seenCount,
                                                            lastActivity = entry.lastSeen,
                                                            latestUpload = entry.latestUpload,
                                                        )
                                                    }
                                            )
                                            .filter { item ->
                                                synchronized(badgeLock) {
                                                    item.key !in attemptedAdultFingerprints &&
                                                        (
                                                            forceRetry ||
                                                                (
                                                                    adultFailureCooldownUntilMs[item.fingerprint]
                                                                        ?: 0L
                                                                    ) <= nowMs
                                                            )
                                                }
                                            }
                                            .sortedWith(
                                                compareByDescending<BadgePendingEntry> {
                                                    it.readCount > 0
                                                }.thenByDescending {
                                                    if (it.readCount > 0) {
                                                        it.lastActivity
                                                    } else {
                                                        it.latestUpload
                                                    }
                                                },
                                            )
                                        pending.forEach { item ->
                                            try {
                                                val result = try {
                                                    metadataService.getMetadataResult(
                                                        title = item.title,
                                                        isAnime = item.isAnime,
                                                        anilistId = item.anilistId,
                                                        entrySourceId = item.source,
                                                        entryUrl = item.url,
                                                    )
                                                } catch (e: CancellationException) {
                                                    throw e
                                                } catch (_: Exception) {
                                                    WorkMetadataService.MetadataResult.Failure()
                                                }
                                                // Verdict-write drift check:
                                                // the entry's identity may
                                                // have moved while the lookup
                                                // ran (a newer emission
                                                // updated the fingerprint
                                                // map and cancelled this
                                                // pass; this check covers
                                                // the unwinding window). A
                                                // verdict for a drifted
                                                // identity never lands; the
                                                // current pass resolves the
                                                // new identity.
                                                val stillCurrent = synchronized(badgeLock) {
                                                    badgeFingerprints[item.key] == item.fingerprint
                                                }
                                                if (!stillCurrent) return@forEach
                                                when (result) {
                                                    is WorkMetadataService.MetadataResult.Success -> {
                                                        synchronized(badgeLock) {
                                                            attemptedAdultFingerprints[item.key] =
                                                                item.fingerprint
                                                            adultFailureCooldownUntilMs
                                                                .remove(item.fingerprint)
                                                        }
                                                        val metadata = result.metadata
                                                        if (metadata.matchConfidence == 3) {
                                                            adultKeys.update {
                                                                if (metadata.isAdult) {
                                                                    it + item.key
                                                                } else {
                                                                    it - item.key
                                                                }
                                                            }
                                                            // Persist the settled
                                                            // verdict (drift
                                                            // check passed
                                                            // above) for the
                                                            // next cold start.
                                                            try {
                                                                withContext(Dispatchers.IO) {
                                                                    metadataService
                                                                        .recordSettledAdultVerdict(
                                                                            item.isAnime,
                                                                            item.source,
                                                                            item.url,
                                                                            item.fingerprint,
                                                                            metadata.isAdult,
                                                                        )
                                                                }
                                                            } catch (e: CancellationException) {
                                                                throw e
                                                            } catch (_: Exception) {
                                                                // Best-effort seed;
                                                                // the in-session
                                                                // verdict stands.
                                                            }
                                                        }
                                                        // A sub-conf-3 Success
                                                        // settles the attempt
                                                        // but retains a landed
                                                        // adult key (fail
                                                        // closed).
                                                    }

                                                    is WorkMetadataService.MetadataResult.NoMatch -> {
                                                        synchronized(badgeLock) {
                                                            attemptedAdultFingerprints[item.key] =
                                                                item.fingerprint
                                                            adultFailureCooldownUntilMs
                                                                .remove(item.fingerprint)
                                                        }
                                                        // Settled "no exact
                                                        // match": clears a
                                                        // retained verdict,
                                                        // persisted included.
                                                        adultKeys.update { it - item.key }
                                                        try {
                                                            withContext(Dispatchers.IO) {
                                                                metadataService
                                                                    .recordSettledAdultVerdict(
                                                                        item.isAnime,
                                                                        item.source,
                                                                        item.url,
                                                                        item.fingerprint,
                                                                        null,
                                                                    )
                                                            }
                                                        } catch (e: CancellationException) {
                                                            throw e
                                                        } catch (_: Exception) {
                                                            // Best-effort seed.
                                                        }
                                                    }

                                                    is WorkMetadataService.MetadataResult.Failure -> {
                                                        synchronized(badgeLock) {
                                                            adultFailureCooldownUntilMs[item.fingerprint] =
                                                                System.currentTimeMillis() +
                                                                BADGE_RETRY_COOLDOWN_MS
                                                        }
                                                    }
                                                }
                                            } catch (e: CancellationException) {
                                                throw e
                                            } catch (_: Exception) {
                                                // One entry's handling
                                                // failure must not abort
                                                // the pass for the rest.
                                                synchronized(badgeLock) {
                                                    adultFailureCooldownUntilMs[item.fingerprint] =
                                                        System.currentTimeMillis() +
                                                        BADGE_RETRY_COOLDOWN_MS
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            val extensionVisibility = combine(
                                mangaExtensions.installedExtensionsFlow,
                                animeExtensions.installedExtensionsFlow,
                                mangaExtensions.isInitialized,
                                animeExtensions.isInitialized,
                            ) { mangaExts, animeExts, mangaReady, animeReady ->
                                // An id-throwing source drops out of
                                // the warnings map; without failure
                                // propagation its absence would read
                                // as unknown provenance once ready
                                // and its unread would count below
                                // ALL. A failure holds readiness
                                // down so absent fails closed while
                                // the broken source is installed.
                                var mangaIdFailure = false
                                val warnings = mangaExts
                                    .flatMap { extension ->
                                        extension.sources.mapNotNull { source ->
                                            val id = runCatching { source.id }.getOrNull()
                                            if (id == null) {
                                                mangaIdFailure = true
                                            }
                                            id?.let { it to extension.contentWarning }
                                        }
                                    }
                                    .toMap()
                                var animeIdFailure = false
                                val animeWarnings = animeExts
                                    .flatMap { extension ->
                                        extension.sources.mapNotNull { source ->
                                            val id = runCatching { source.id }.getOrNull()
                                            if (id == null) {
                                                animeIdFailure = true
                                            }
                                            id?.let { it to extension.contentWarning }
                                        }
                                    }
                                    .toMap()
                                BadgeVisibility(
                                    warnings,
                                    animeWarnings,
                                    mangaReady && !mangaIdFailure,
                                    animeReady && !animeIdFailure,
                                )
                            }
                            combine(
                                pref.newShowUpdatesCount().changes(),
                                sourcePref.mangaContentTierChanges(),
                                Injekt.get<GetLibraryManga>().subscribe(),
                                Injekt.get<GetLibraryAnime>().subscribe(),
                                combine(
                                    extensionVisibility,
                                    adultKeys,
                                    badgeSeeded,
                                ) { visibility, adult, seeded ->
                                    Triple(visibility, adult, seeded)
                                },
                            ) { showCount, tier, libraryManga, libraryAnime, visibilityAndAdult ->
                                if (!showCount || !visibilityAndAdult.third) {
                                    // No count before the first
                                    // reconcile seeds persisted
                                    // verdicts: an early publish
                                    // would count known-adult
                                    // unread a previous session
                                    // already proved.
                                    0
                                } else {
                                    // The badge counts unread chapters
                                    // and episodes the known-adult
                                    // rule lets through, so adult
                                    // activity never surfaces below
                                    // ALL. Local entries count; a
                                    // missing warning fails closed
                                    // only until the extension
                                    // managers initialize, then an
                                    // uninstalled source counts as
                                    // unknown provenance, as in
                                    // Library.
                                    val visibility = visibilityAndAdult.first
                                    val adult = visibilityAndAdult.second
                                    val mangaCount = libraryManga
                                        .filter { entry ->
                                            val warning = when {
                                                entry.manga.source == LocalMangaSource.ID ->
                                                    MangaContentWarning.SAFE

                                                visibility.warnings
                                                    .containsKey(entry.manga.source) ->
                                                    visibility.warnings[entry.manga.source]

                                                !visibility.mangaReady ->
                                                    MangaContentWarning.NSFW

                                                else -> null
                                            }
                                            !UnifiedLibraryLogic.mangaHiddenByTier(
                                                warning,
                                                tier,
                                                if ("manga-${entry.manga.id}" in adult) {
                                                    true
                                                } else {
                                                    null
                                                },
                                            )
                                        }
                                        .count { it.unreadCount > 0 }
                                        .toLong()
                                    val animeCount = libraryAnime
                                        .filter { entry ->
                                            val warning = when {
                                                entry.anime.source == LocalAnimeSource.ID ->
                                                    MangaContentWarning.SAFE

                                                visibility.animeWarnings
                                                    .containsKey(entry.anime.source) ->
                                                    visibility.animeWarnings[entry.anime.source]

                                                !visibility.animeReady -> MangaContentWarning.NSFW

                                                else -> null
                                            }
                                            !UnifiedLibraryLogic.animeHiddenByTier(
                                                warning,
                                                tier,
                                                if ("anime-${entry.anime.id}" in adult) {
                                                    true
                                                } else {
                                                    null
                                                },
                                            )
                                        }
                                        .count { it.unseenCount > 0 }
                                        .toLong()
                                    (mangaCount + animeCount)
                                        .coerceAtMost(Int.MAX_VALUE.toLong())
                                        .toInt()
                                }
                            }.collectLatest { value = it }
                        }
                        if (count > 0) {
                            Badge {
                                // The count is total unread chapters
                                // plus unseen episodes, so the spoken
                                // label says exactly that (full,
                                // uncapped count) instead of borrowing
                                // the new-chapters plural.
                                val desc = stringResource(
                                    MR.strings.verse_home_badge_unread,
                                    count,
                                )
                                Text(
                                    text = if (count > 99) "99+" else count.toString(),
                                    modifier = Modifier.semantics { contentDescription = desc },
                                )
                            }
                        }
                    }

                    BrowseTab::class.isInstance(tab) -> {
                        val count by produceState(initialValue = 0) {
                            val pref = Injekt.get<SourcePreferences>()
                            combine(
                                pref.mangaExtensionUpdatesCount().changes(),
                                pref.animeExtensionUpdatesCount().changes(),
                            ) { extCount, animeExtCount -> extCount + animeExtCount }
                                .collectLatest { value = it }
                        }
                        if (count > 0) {
                            Badge {
                                val desc = pluralStringResource(
                                    MR.plurals.update_check_notification_ext_updates,
                                    count = count,
                                    count,
                                )
                                Text(
                                    text = if (count > 99) "99+" else count.toString(),
                                    modifier = Modifier.semantics { contentDescription = desc },
                                )
                            }
                        }
                    }
                }
            },
        ) {
            // One icon set for the whole bar: Material outlined
            // icons, filled when the tab is active, one stroke
            // weight across Home/Discover/AI/Library/Profile.
            val selected = LocalTabNavigator.current.current::class == tab::class
            val unifiedIcon = verseNavIcon(tab, selected)
            // Icon carries no description: the visible tab label
            // already names the tab, and describing the icon too
            // makes TalkBack announce "Home, Home".
            if (unifiedIcon != null) {
                Icon(
                    imageVector = unifiedIcon,
                    contentDescription = null,
                    tint = LocalContentColor.current,
                )
            } else {
                // Unknown future tab: fall back to its own icon
                // rather than crash or show a blank slot.
                tab.options.icon?.let { icon ->
                    Icon(
                        painter = icon,
                        contentDescription = null,
                        // TODO: https://issuetracker.google.com/u/0/issues/316327367
                        tint = LocalContentColor.current,
                    )
                }
            }
        }
    }

    /** The unified bottom-bar icon for [tab]: outlined, filled when active. */
    private fun verseNavIcon(
        tab: eu.kanade.presentation.util.Tab,
        selected: Boolean,
    ): ImageVector? {
        return when {
            HomeTab::class.isInstance(tab) -> if (selected) Icons.Filled.Home else Icons.Outlined.Home

            BrowseTab::class.isInstance(tab) -> if (selected) Icons.Filled.Explore else Icons.Outlined.Explore

            VerseAiTab::class.isInstance(tab) -> {
                if (selected) Icons.Filled.AutoAwesome else Icons.Outlined.AutoAwesome
            }

            UnifiedLibraryTab::class.isInstance(tab) -> {
                if (selected) Icons.Filled.CollectionsBookmark else Icons.Outlined.CollectionsBookmark
            }

            VerseProfileTab::class.isInstance(tab) -> if (selected) Icons.Filled.Person else Icons.Outlined.Person

            else -> null
        }
    }

    suspend fun search(query: String) {
        librarySearchEvent.send(query)
    }

    suspend fun openTab(tab: Tab) {
        openTabEvent.send(tab)
    }

    /** Fire-and-forget [openTab] for callers about to leave composition. */
    fun openTabNow(tab: Tab) {
        openTabEvent.trySend(tab)
    }

    suspend fun showBottomNav(show: Boolean) {
        showBottomNavEvent.send(show)
    }

    /** One badge adult-resolution candidate, with its Home-priority sort inputs. */
    private data class BadgePendingEntry(
        val key: String,
        val fingerprint: String,
        val isAnime: Boolean,
        val title: String,
        val anilistId: Long?,
        val source: Long,
        val url: String,
        val readCount: Long,
        val lastActivity: Long,
        val latestUpload: Long,
    )

    /** One badge adult-resolution trigger: library state plus retry signals. */
    private data class BadgeResolveInput(
        val libraryManga: List<LibraryManga>,
        val libraryAnime: List<LibraryAnime>,
        val online: Boolean,
        val retryTick: Int,
    )

    /** Skip a failed badge adult-resolution fingerprint this long. */
    private const val BADGE_RETRY_COOLDOWN_MS = 60_000L

    /** Installed-extension inputs for the Library badge's known-adult filter. */
    private data class BadgeVisibility(
        val warnings: Map<Long, MangaContentWarning>,
        val animeWarnings: Map<Long, MangaContentWarning>,
        val mangaReady: Boolean,
        val animeReady: Boolean,
    )

    sealed interface Tab {
        data object Home : Tab
        data object Ai : Tab
        data class AnimeLib(val animeIdToOpen: Long? = null) : Tab
        data class Library(val mangaIdToOpen: Long? = null) : Tab
        data object Updates : Tab
        data object History : Tab
        data class Browse(val toExtensions: Boolean = false, val anime: Boolean = false) : Tab
        data class More(val toDownloads: Boolean) : Tab
    }
}
