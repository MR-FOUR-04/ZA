package eu.kanade.tachiyomi.ui.home

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.Navigator
import cafe.adriel.voyager.navigator.currentOrThrow
import cafe.adriel.voyager.navigator.tab.LocalTabNavigator
import cafe.adriel.voyager.navigator.tab.TabOptions
import coil3.compose.AsyncImage
import eu.kanade.presentation.theme.VerseCover
import eu.kanade.presentation.theme.VerseRadius
import eu.kanade.presentation.theme.VerseShimmerProvider
import eu.kanade.presentation.theme.VerseSpacing
import eu.kanade.presentation.theme.components.CoverCard
import eu.kanade.presentation.theme.components.EmptyState
import eu.kanade.presentation.theme.components.ErrorState
import eu.kanade.presentation.theme.components.SectionHeader
import eu.kanade.presentation.theme.components.SkeletonRow
import eu.kanade.presentation.theme.components.VersePrimaryButton
import eu.kanade.presentation.theme.components.VerseSecondaryButton
import eu.kanade.presentation.theme.components.formatVerseRating
import eu.kanade.presentation.theme.verseGoldTextColor
import eu.kanade.presentation.theme.verseShimmer
import eu.kanade.presentation.util.Tab
import eu.kanade.presentation.util.rememberResourceBitmapPainter
import eu.kanade.presentation.work.workTypeLabel
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.ui.browse.BrowseTab
import eu.kanade.tachiyomi.ui.browse.anime.source.browse.BrowseAnimeSourceScreen
import eu.kanade.tachiyomi.ui.browse.manga.source.browse.BrowseMangaSourceScreen
import eu.kanade.tachiyomi.ui.browse.unified.UnifiedSearchScreen
import eu.kanade.tachiyomi.ui.entries.anime.AnimeScreen
import eu.kanade.tachiyomi.ui.entries.manga.MangaScreen
import eu.kanade.tachiyomi.ui.library.unified.UnifiedLibraryTab
import eu.kanade.tachiyomi.ui.library.unified.VerseLibraryCard
import eu.kanade.tachiyomi.ui.main.MainActivity
import eu.kanade.tachiyomi.ui.player.settings.PlayerPreferences
import eu.kanade.tachiyomi.ui.reader.ReaderActivity
import eu.kanade.tachiyomi.ui.sources.ContentTierDialog
import eu.kanade.tachiyomi.ui.sources.SourcesScreen
import eu.kanade.tachiyomi.ui.work.WorkDetailsScreen
import eu.kanade.tachiyomi.util.system.animatorDurationScale
import eu.kanade.tachiyomi.util.system.isOnline
import eu.kanade.tachiyomi.util.system.networkStateFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tachiyomi.domain.entries.anime.model.asAnimeCover
import tachiyomi.domain.entries.manga.model.asMangaCover
import tachiyomi.domain.library.unified.UnifiedLibraryLogic
import tachiyomi.domain.work.model.TrendingWork
import tachiyomi.domain.work.model.WorkType
import tachiyomi.i18n.MR
import tachiyomi.i18n.app_name
import tachiyomi.i18n.home_because_title
import tachiyomi.i18n.home_continue_title
import tachiyomi.i18n.home_empty_add_sources
import tachiyomi.i18n.home_empty_title
import tachiyomi.i18n.home_hero_continue
import tachiyomi.i18n.home_hero_details
import tachiyomi.i18n.home_new_chapters_title
import tachiyomi.i18n.home_popular_on_source
import tachiyomi.i18n.home_trending_title
import tachiyomi.i18n.label_home
import tachiyomi.i18n.label_library
import tachiyomi.i18n.verse_discover_change_content_setting
import tachiyomi.i18n.verse_home_empty_message
import tachiyomi.i18n.verse_home_error_message
import tachiyomi.i18n.verse_home_featured_page
import tachiyomi.i18n.verse_home_hero_view
import tachiyomi.i18n.verse_home_offline_note
import tachiyomi.i18n.verse_home_progress_chapters
import tachiyomi.i18n.verse_home_progress_episodes
import tachiyomi.i18n.verse_home_search_hint
import tachiyomi.i18n.verse_home_top_ten_trending
import tachiyomi.i18n.verse_library_tier_hidden_count
import tachiyomi.i18n.verse_library_tier_hidden_one
import tachiyomi.presentation.core.components.material.PullRefresh
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.injectLazy

/**
 * Verse Home (UI rebuild): a premium, beginner-first front page.
 *
 * Within three seconds a new user sees: the Verse wordmark, a search
 * pill, a big featured hero with one obvious Read/Watch button, and
 * cover rows they can tap. No disclaimer lines, no filler buttons.
 *
 * Layout: hero carousel (auto-rotating featured) -> Continue (when
 * the user has progress) -> Trending now -> New chapters & episodes
 * -> Because you read (when seeded) -> Top 10 trending (numbered
 * climax last). Popular source rows appear only as a fallback when
 * trending is unavailable.
 */
data object HomeTab : Tab {

    private val playerPreferences: PlayerPreferences by injectLazy()

    private val requestScrollTopEvent = kotlinx.coroutines.channels.Channel<Unit>(
        kotlinx.coroutines.channels.Channel.CONFLATED,
    )

    override suspend fun onReselect(navigator: Navigator) {
        requestScrollTopEvent.send(Unit)
    }

    override val options: TabOptions
        @Composable
        get() = TabOptions(
            index = 0u,
            title = stringResource(MR.strings.label_home),
            icon = rememberVectorPainter(Icons.Filled.Home),
        )

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val tabNavigator = LocalTabNavigator.current
        val context = LocalContext.current
        val scope = rememberCoroutineScope()

        val screenModel = rememberScreenModel { HomeScreenModel() }
        val state by screenModel.state.collectAsState()
        val noStoresEnabled by screenModel.noStoresEnabled.collectAsState()
        // The hidden-titles note opens the shared content
        // tier dialog (the same one Library's notice opens,
        // biometric gate on raises included) instead of
        // naming a count the user cannot act on.
        var showTierDialog by rememberSaveable { mutableStateOf(false) }

        val openEntry: (UnifiedLibraryLogic.Entry) -> Unit = { entry ->
            entry.anime?.let { navigator.push(AnimeScreen(it.anime.id)) }
                ?: entry.manga?.let { navigator.push(MangaScreen(it.manga.id)) }
        }

        val continueEntry: (UnifiedLibraryLogic.Entry) -> Unit = { entry ->
            scope.launch {
                val anime = entry.anime?.anime
                val manga = entry.manga?.manga
                // Continue never silently no-ops: when the next
                // unread item resolves to null (filters, all read),
                // open the entry page instead. The one deliberate
                // no-op: the entry became hidden during the
                // next-item lookup (an adult verdict landed, the
                // tier dropped, the entry left the library). The
                // rows have already corrected themselves, and
                // launching the reader/player — or even the entry
                // page — for a row that no longer shows would
                // defeat the hiding, so the tap does nothing.
                // Known residual (documented, round 10): the
                // visibility re-check and the launch below are
                // not atomic, so a verdict landing in the
                // sub-frame window between check and launch can
                // still open the reader/player once. Closing it
                // needs a re-check inside the reader/player
                // entry points, which live outside Home's area;
                // the window is bounded by the next-item lookup
                // having just completed and the entry page
                // itself re-gating on open.
                if (anime != null) {
                    val episode = withContext(Dispatchers.IO) {
                        screenModel.getNextUnseenEpisode(anime)
                    }
                    if (!screenModel.isEntryVisibleNow(entry.key)) return@launch
                    if (episode != null) {
                        MainActivity.startPlayerActivity(
                            context,
                            episode.animeId,
                            episode.id,
                            playerPreferences.alwaysUseExternalPlayer().get(),
                        )
                    } else {
                        openEntry(entry)
                    }
                } else if (manga != null) {
                    val chapter = withContext(Dispatchers.IO) {
                        screenModel.getNextUnreadChapter(manga)
                    }
                    if (!screenModel.isEntryVisibleNow(entry.key)) return@launch
                    if (chapter != null) {
                        context.startActivity(
                            ReaderActivity.newIntent(context, chapter.mangaId, chapter.id),
                        )
                    } else {
                        openEntry(entry)
                    }
                } else {
                    openEntry(entry)
                }
            }
        }

        val openWork: (TrendingWork) -> Unit = { work ->
            // The work page opens only with a real AniList id;
            // anything else searches the title in the user's
            // sources instead (same guard as Discover).
            if (work.anilistId > 0) {
                navigator.push(
                    WorkDetailsScreen(
                        anilistId = work.anilistId,
                        title = work.title,
                        type = work.type,
                        coverUrl = work.coverUrl,
                        year = work.year,
                        averageScore = work.averageScore,
                        titleVariants = work.titleVariants,
                        navIsAdult = work.isAdult,
                    ),
                )
            } else {
                navigator.push(
                    UnifiedSearchScreen(
                        initialQuery = work.title,
                        highlightTitles = work.titleVariants.ifEmpty { listOf(work.title) },
                        autoOpenSingleExact = true,
                    ),
                )
            }
        }

        val listState = rememberLazyListState()
        LaunchedEffect(Unit) {
            requestScrollTopEvent.receiveAsFlow().collect {
                listState.animateScrollToItem(0)
            }
        }
        // Live connectivity: the offline note follows the network
        // mid-session instead of freezing at the last load. The
        // flow only emits on changes, so seed it with the current
        // state and re-read isOnline() on each emission to keep
        // the same "online" definition as the rest of the app.
        val isOffline by produceState(initialValue = !context.isOnline()) {
            context.networkStateFlow().collect { value = !context.isOnline() }
        }
        // Connectivity returning is a retry trigger for adult
        // resolution and Because fetches whose attempts failed
        // while offline, so an offline cold start converges
        // without process death even before the next
        // pull-refresh or library emission. (The Library badge
        // runs its own connectivity collector in the shell.)
        LaunchedEffect(isOffline) {
            if (!isOffline) screenModel.retryAdultResolution()
        }
        // Cooldown-expiry retry tick: while adult resolution is
        // failing, wake at the earliest failure-cooldown expiry
        // and run the passive (cooldown-respecting) pass, so an
        // AniList recovery heals the hidden rows without a
        // pull-refresh, a library emission, or a connectivity
        // flap. The delay is bounded both ways: the floor keeps
        // a just-expired marker from spinning the loop (a
        // marker whose retry is already in flight reports no
        // delay at all and takes the poll branch below), the
        // ceiling keeps a backward wall clock from parking the
        // tick. Keyed on the flag, so the tick cancels the
        // moment resolution settles, and composition disposal
        // cancels it with Home.
        LaunchedEffect(state.adultResolutionFailing) {
            if (!state.adultResolutionFailing) return@LaunchedEffect
            while (true) {
                val delayMs = screenModel.nextAdultRetryDelayMs()
                if (delayMs == null) {
                    // Failing without a cooldown marker (a
                    // drift re-resolution holding a retained
                    // verdict): its pass is already running or
                    // queued, so poll for a marker landing
                    // instead of retrying blind.
                    delay(ADULT_RETRY_TICK_POLL_MS)
                    continue
                }
                delay(
                    delayMs.coerceIn(ADULT_RETRY_TICK_MIN_MS, ADULT_RETRY_TICK_MAX_MS),
                )
                screenModel.retryExpiredAdultResolution()
            }
        }

        if (showTierDialog) {
            ContentTierDialog(onDismiss = { showTierDialog = false })
        }

        Scaffold(
            topBar = {
                HomeTopBar(
                    onSearchClick = { VerseDestinations.openSearch(navigator) },
                )
            },
        ) { paddingValues ->
            PullRefresh(
                // Suppress the pull spinner until the first load
                // completes: the skeleton is the first-load signal,
                // never two indicators at once.
                refreshing = state.isLoading && state.hasLoadedOnce,
                enabled = true,
                onRefresh = {
                    screenModel.refresh(forceRefresh = true)
                    // The Library badge's adult pass retries on
                    // the same gesture, so its count converges
                    // with the rows instead of waiting for a
                    // library emission.
                    HomeScreen.requestBadgeAdultRetry()
                },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
            ) {
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val viewportHeight = maxHeight
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = VerseSpacing.xl),
                    ) {
                        // No setup cards or consent-style prompts before
                        // content (hard rule): Home always opens on
                        // content. When there is literally nothing to
                        // show, the empty state below offers the single
                        // "Add sources" action; the first-run tour owns
                        // sources onboarding.
                        if (!state.hasAnyContent && !state.hasLoadedOnce) {
                            item(key = "skeleton") {
                                HomeSkeleton()
                            }
                        } else if (!state.hasAnyContent) {
                            item(key = "empty") {
                                // The hidden-titles note rides above
                                // the empty/error state: when the
                                // tier rule suppresses every library
                                // row — by adult verdict or by source
                                // warning alone — and the network
                                // rows are empty too, this branch is
                                // the whole screen, and without the
                                // note the suppression would be
                                // invisible — the error state alone
                                // would blame the network or missing
                                // stores for rows the tier rule hid.
                                // Any positive count shows here, as
                                // in the content branch: on an empty
                                // Home the note is the explanation,
                                // not noise, and its button opens the
                                // content setting that explains the
                                // empty rows.
                                // Growable, not fixed at the
                                // viewport: fillParentMaxSize
                                // pinned the item to one screen,
                                // so at large font scales the
                                // stacked note plus the empty
                                // state overflowed small
                                // viewports and the Add sources /
                                // Retry action was clipped with
                                // nowhere to scroll. This layout
                                // gives the state box a minimum
                                // height of the viewport space
                                // left under the note (minus the
                                // list's bottom padding, so a
                                // fitting screen does not scroll
                                // by the padding): content that
                                // fits centers exactly as before,
                                // taller content grows the item
                                // and the list scrolls to the
                                // action. A weight cannot do this
                                // here — weights are disregarded
                                // under a lazy item's unbounded
                                // height — so the note is
                                // measured first and the minimum
                                // is computed from its real
                                // height. Reading order is note,
                                // then the centered state, and
                                // the note sits at the top, first
                                // on screen at scroll position 0.
                                Layout(
                                    content = {
                                        Box(modifier = Modifier.fillMaxWidth()) {
                                            if (state.hiddenByTierCount > 0) {
                                                HiddenByTierNoteRow(
                                                    count = state.hiddenByTierCount,
                                                    onClick = { showTierDialog = true },
                                                )
                                            }
                                        }
                                        // Centered in the remaining
                                        // viewport: no void below the
                                        // single sentence + action.
                                        Box(
                                            modifier = Modifier.fillMaxWidth(),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (state.loadFailed && noStoresEnabled == false) {
                                                ErrorState(
                                                    message = stringResource(
                                                        MR.strings.verse_home_error_message,
                                                    ),
                                                    onRetry = {
                                                        screenModel.refresh(forceRefresh = true)
                                                        HomeScreen.requestBadgeAdultRetry()
                                                    },
                                                )
                                            } else if (noStoresEnabled == true) {
                                                EmptyState(
                                                    title = stringResource(
                                                        MR.strings.home_empty_title,
                                                    ),
                                                    message = stringResource(
                                                        MR.strings.verse_home_empty_message,
                                                    ),
                                                    actionLabel = stringResource(
                                                        MR.strings.home_empty_add_sources,
                                                    ),
                                                    onAction = {
                                                        navigator.push(SourcesScreen())
                                                    },
                                                )
                                            } else {
                                                // Stores still unknown: keep the
                                                // skeleton rather than flashing a
                                                // possibly-wrong empty state.
                                                HomeSkeleton()
                                            }
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) { measurables, constraints ->
                                    val notePlaceable = measurables[0].measure(
                                        constraints.copy(minHeight = 0),
                                    )
                                    val viewportMinHeight =
                                        (viewportHeight - VerseSpacing.xl).roundToPx()
                                    val statePlaceable = measurables[1].measure(
                                        constraints.copy(
                                            minHeight = (viewportMinHeight - notePlaceable.height)
                                                .coerceAtLeast(0),
                                        ),
                                    )
                                    layout(
                                        width = constraints.maxWidth,
                                        height = notePlaceable.height + statePlaceable.height,
                                    ) {
                                        notePlaceable.placeRelative(0, 0)
                                        statePlaceable.placeRelative(0, notePlaceable.height)
                                    }
                                }
                            }
                        } else {
                            item(key = "hero") {
                                // Hero space is reserved by the skeleton
                                // until the first load resolves, so the
                                // hero source never swaps with a jump.
                                // animateItem smooths the one collapse
                                // edge (no featured work, no continue
                                // entry) instead of snapping content up.
                                Box(modifier = Modifier.animateItem()) {
                                    if (!state.hasLoadedOnce) {
                                        HeroSkeleton()
                                    } else {
                                        HomeHeroCarousel(
                                            featured = state.featured,
                                            continueEntry = state.continueEntries.firstOrNull(),
                                            onOpenWork = openWork,
                                            onContinue = continueEntry,
                                            onOpenEntry = openEntry,
                                        )
                                    }
                                }
                            }

                            // Offline note whenever offline and any
                            // content row is on screen — library rows
                            // and network-backed rows (trending,
                            // Because, popular fallback) alike: cached
                            // network rows are exactly what the note
                            // explains.
                            if (isOffline &&
                                (
                                    state.continueEntries.isNotEmpty() ||
                                        state.newChapters.isNotEmpty() ||
                                        state.trending.isNotEmpty() ||
                                        state.becauseRows.isNotEmpty() ||
                                        state.popularRows.isNotEmpty()
                                    )
                            ) {
                                item(key = "offline-note") {
                                    OfflineNoteRow()
                                }
                            }

                            // The tier rule suppressing library
                            // rows: name the hidden count instead of
                            // letting Continue/New shrink silently,
                            // whenever the count is positive — the
                            // same always-show rule as Library's
                            // notice. An earlier gate showed it only
                            // offline or while resolution was
                            // failing, which left the warning arm
                            // silent: an extension warning flip (or
                            // uninstall, or source update) could
                            // empty Continue online with every
                            // verdict settled and nothing on Home
                            // naming the cause. Always-show does not
                            // flicker: the count is settled-derived
                            // (landed verdicts, retained across
                            // drift; the warning arm waits for
                            // extension readiness), so it moves in
                            // discrete publishes as verdicts land,
                            // never oscillating — and a count ticking
                            // up during background resolution is the
                            // announcement working, not noise. A
                            // user who lowered the tier themselves
                            // sees the same one quiet line Library
                            // shows: consistent, and it carries the
                            // way back.
                            if (state.hiddenByTierCount > 0) {
                                item(key = "hidden-note") {
                                    HiddenByTierNoteRow(
                                        count = state.hiddenByTierCount,
                                        onClick = { showTierDialog = true },
                                    )
                                }
                            }

                            if (state.continueEntries.isNotEmpty()) {
                                item(key = "continue") {
                                    SectionHeader(
                                        title = stringResource(MR.strings.home_continue_title),
                                        actionLabel = stringResource(MR.strings.label_library),
                                        onAction = { tabNavigator.current = UnifiedLibraryTab },
                                        // Section actions stay neutral on
                                        // Home: gold is reserved for the
                                        // hero CTA, the active nav item,
                                        // and the Top-10 numerals.
                                        actionGold = false,
                                    )
                                    LibraryRow(
                                        entries = state.continueEntries,
                                        onOpenEntry = openEntry,
                                        onContinueEntry = continueEntry,
                                    )
                                }
                            }

                            if (state.trending.isNotEmpty()) {
                                item(key = "trending") {
                                    SectionHeader(
                                        title = stringResource(MR.strings.home_trending_title),
                                        onAction = { tabNavigator.current = BrowseTab },
                                        actionGold = false,
                                    )
                                    WorkRow(
                                        works = state.trending.take(TRENDING_ROW_SIZE),
                                        onOpenWork = openWork,
                                    )
                                }
                            }

                            if (state.newChapters.isNotEmpty()) {
                                item(key = "new-chapters") {
                                    SectionHeader(
                                        title = stringResource(MR.strings.home_new_chapters_title),
                                        onAction = { VerseDestinations.openUpdates(navigator) },
                                        actionGold = false,
                                    )
                                    LibraryRow(
                                        entries = state.newChapters,
                                        onOpenEntry = openEntry,
                                        onContinueEntry = continueEntry,
                                    )
                                }
                            }

                            state.becauseRows.forEach { row ->
                                item(key = "because-${row.seedKey}") {
                                    SectionHeader(
                                        title = stringResource(
                                            MR.strings.home_because_title,
                                            row.seedTitle,
                                        ),
                                    )
                                    WorkRow(
                                        works = row.works,
                                        onOpenWork = openWork,
                                    )
                                }
                            }

                            if (state.trending.isNotEmpty()) {
                                item(key = "top-ten") {
                                    SectionHeader(
                                        title = stringResource(MR.strings.verse_home_top_ten_trending),
                                    )
                                    TopTenRow(
                                        works = state.trending.take(TOP_TEN_SIZE),
                                        onOpenWork = openWork,
                                    )
                                }
                            }

                            // Fallback only: when trending is unavailable,
                            // per-source popular rows keep Home useful.
                            if (state.trending.isEmpty()) {
                                state.popularRows.forEach { row ->
                                    // Side in the key: manga and anime
                                    // source ids share the hash scheme
                                    // and can collide across sides.
                                    item(key = "popular-${row.isAnime}-${row.sourceId}") {
                                        SectionHeader(
                                            title = stringResource(
                                                MR.strings.home_popular_on_source,
                                                row.sourceName,
                                            ),
                                            onAction = {
                                                if (row.isAnime) {
                                                    navigator.push(
                                                        BrowseAnimeSourceScreen(row.sourceId, ""),
                                                    )
                                                } else {
                                                    navigator.push(
                                                        BrowseMangaSourceScreen(row.sourceId, ""),
                                                    )
                                                }
                                            },
                                            actionGold = false,
                                        )
                                        PopularRow(
                                            row = row,
                                            onOpenAnime = { id -> navigator.push(AnimeScreen(id)) },
                                            onOpenManga = { id -> navigator.push(MangaScreen(id)) },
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

    private const val TOP_TEN_SIZE = 10

    /** Trending-now row cap: the top works only, never a 40-cover row. */
    private const val TRENDING_ROW_SIZE = 12
}

@Composable
private fun HomeTopBar(
    onSearchClick: () -> Unit,
) {
    val searchHint = stringResource(MR.strings.verse_home_search_hint)
    Surface(color = MaterialTheme.colorScheme.background) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                // Edge-to-edge shell: the top bar owns the status-bar inset
                // so the wordmark never sits under the clock/battery icons.
                .statusBarsPadding()
                .padding(horizontal = VerseSpacing.screen, vertical = VerseSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(VerseSpacing.md),
        ) {
            Text(
                text = stringResource(MR.strings.app_name),
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = verseGoldTextColor(),
            )
            Surface(
                onClick = onSearchClick,
                shape = RoundedCornerShape(VerseRadius.pill),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp),
            ) {
                Row(
                    modifier = Modifier.padding(
                        horizontal = VerseSpacing.lg,
                        vertical = 14.dp,
                    ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                    BoxWithConstraints(modifier = Modifier.weight(1f)) {
                        Text(
                            text = searchHint,
                            style = searchHintStyle(searchHint, maxWidth),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/** Split points for unbreakable hint segments: after space, hyphen, slash. */
private val SEARCH_HINT_SEGMENT_REGEX = Regex("(?<=[\\s\\-/])")

/**
 * Style for the Home search hint, sized so the hint always
 * shows whole. At the shipped bodyMedium size the one-line
 * cap ellipsized the hint in most locales at large font
 * scales (63 of 67 at 320dp/fontScale 2.0), while letting it
 * wrap unbounded needs four lines there and balloons the
 * top bar. The hint may now take two lines — the pill grows
 * past its 48dp floor when it does — and the size shrinks
 * in measured steps, the largest size at which the hint
 * fits two lines with no word broken inside
 * [availableWidth], down to an effective 10sp floor, so no
 * locale loses glyphs and the bar growth stays bounded at
 * two lines. The available width is the pill text slot
 * itself (the BoxWithConstraints max width the Text will
 * render in), so the plan and the render measure the same
 * pixels. TalkBack still reads the same hint text.
 */
@Composable
private fun searchHintStyle(hint: String, availableWidth: Dp): TextStyle {
    val baseStyle = MaterialTheme.typography.bodyMedium
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val measurer = rememberTextMeasurer()
    return remember(
        hint,
        availableWidth,
        measurer,
        density.density,
        density.fontScale,
        layoutDirection,
        baseStyle,
    ) {
        val availPx = with(density) { availableWidth.coerceAtLeast(1.dp).roundToPx() }
        fun fitsAt(fontSizeSp: Float): Boolean {
            val style = baseStyle.copy(
                fontSize = fontSizeSp.sp,
                lineHeight = (fontSizeSp * 21f / 15f).sp,
            )
            val layout = measurer.measure(
                text = AnnotatedString(hint),
                style = style,
                maxLines = Int.MAX_VALUE,
                constraints = Constraints(maxWidth = availPx),
                layoutDirection = layoutDirection,
                density = density,
            )
            return layout.lineCount <= 2 &&
                hint.split(SEARCH_HINT_SEGMENT_REGEX).all { segment ->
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
        // The floor is an effective 10sp on screen: the
        // base size before the user's font scale applies.
        val floorSp = 10f / density.fontScale
        var fontSizeSp = 15f
        while (fontSizeSp > floorSp && !fitsAt(fontSizeSp)) {
            fontSizeSp -= 0.25f
        }
        val chosenSp = fontSizeSp.coerceAtLeast(floorSp)
        baseStyle.copy(
            fontSize = chosenSp.sp,
            lineHeight = (chosenSp * 21f / 15f).sp,
        )
    }
}

@Composable
private fun HomeHeroCarousel(
    featured: List<TrendingWork>,
    continueEntry: UnifiedLibraryLogic.Entry?,
    onOpenWork: (TrendingWork) -> Unit,
    onContinue: (UnifiedLibraryLogic.Entry) -> Unit,
    onOpenEntry: (UnifiedLibraryLogic.Entry) -> Unit,
) {
    if (featured.isEmpty()) {
        if (continueEntry != null) {
            ContinueHero(
                entry = continueEntry,
                onContinue = { onContinue(continueEntry) },
                onDetails = { onOpenEntry(continueEntry) },
            )
        }
        return
    }

    // Rotation stops, by cause:
    // - Accessibility stop: a settled page change with no drag
    //   and no input focus behind it while an accessibility
    //   service is on is an accessibility scroll (TalkBack).
    //   Auto-rotation stays stopped while accessibility is on —
    //   advancing away from where they are reading would fight
    //   them — and resumes once it turns off (see the listeners
    //   below).
    // - Wheel stop (temporary): the same no-drag, no-focus
    //   settle with no accessibility service on is a mouse
    //   wheel or programmatic page change. It pauses rotation
    //   like a drag and resumes after 30s idle; the permanent
    //   accessibility stop must not kill rotation for the
    //   session over one wheel notch.
    // - Drag stop (temporary): a drag that settles on a different
    //   page pauses rotation; it resumes after 30s without
    //   interaction. A short drag that settles back on the same
    //   page never stops rotation.
    // - Keyboard stop (temporary): a keyboard/D-pad page change
    //   settles without a drag but with input focus inside the
    //   pager. It pauses rotation like a drag and resumes
    //   after 15s without interaction once focus has moved on;
    //   it must not fall into the accessibility stop, which
    //   would kill rotation for the rest of the session over
    //   one arrow-key press.
    // Saveable so rotation/process restore cannot resurrect
    // auto-rotation after the user took control.
    var accessibilityStopped by rememberSaveable { mutableStateOf(false) }
    var lastDragSettleMs by rememberSaveable { mutableStateOf(0L) }
    var lastKeyboardSettleMs by rememberSaveable { mutableStateOf(0L) }
    var pagerHasFocus by remember { mutableStateOf(false) }
    val context = LocalContext.current

    // Accessibility suppresses auto-rotation outright: a user
    // reading the hero title or button with TalkBack, Switch
    // Access, or Voice Access must never have the page
    // advanced out from under their focus (WCAG 2.2.2).
    // Touch exploration alone is not the whole gate — Switch
    // Access and Voice Access dwell on controls without
    // enabling touch exploration — so rotation also pauses
    // while any accessibility service is enabled. Detecting
    // accessibility focus inside the pager subtree would be
    // narrower, but Compose exposes no accessibility-focus
    // callback for semantics nodes, and wrapping the compose
    // view's accessibility delegate to intercept focus events
    // risks breaking the semantics tree; pausing whenever a
    // service is enabled is the safe WCAG reading. It only
    // pauses (manual swiping and the dots still work, and
    // rotation resumes when the service turns off), so a
    // benign service costs auto-rotation, never access.
    // The listeners keep this current when services toggle
    // mid-session, and the rotation tick re-checks before
    // advancing as a second guard.
    var accessibilityActive by remember {
        mutableStateOf(accessibilityRotationBlocked(context))
    }
    // Reduced motion (animatorDurationScale == 0) has no change
    // listener, and a plain composition read would freeze the
    // off->on toggle until Home happens to recompose. Poll it
    // while the hero is composed so rotation resumes within a
    // second of reduced motion turning off (and stops just as
    // promptly when it turns on).
    var reducedMotion by remember {
        mutableStateOf(context.animatorDurationScale == 0f)
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(REDUCED_MOTION_POLL_MS)
            val current = context.animatorDurationScale == 0f
            if (current != reducedMotion) reducedMotion = current
        }
    }
    DisposableEffect(context) {
        val accessibilityManager =
            context.getSystemService(AccessibilityManager::class.java)
        accessibilityActive = accessibilityRotationBlocked(context)
        // Re-registration reconciles the saveable stop against
        // the services in force now. The listeners below only
        // hear toggles while this effect is registered: a
        // service turned off while Home was disposed (another
        // tab in front, or featured momentarily empty) never
        // reaches them, and the restored stop would wedge
        // rotation off for the rest of the session even
        // though accessibilityActive already reads false. The
        // stop means "an accessibility user took control", so
        // it clears whenever no service blocks rotation; the
        // autoRotate gate and the tick re-check still refuse
        // to advance while any service is on.
        if (!accessibilityActive) {
            accessibilityStopped = false
        }
        val touchListener =
            AccessibilityManager.TouchExplorationStateChangeListener {
                accessibilityActive = accessibilityRotationBlocked(context)
                if (!accessibilityActive) {
                    // The last blocking service turned off: the
                    // permanent accessibility stop no longer
                    // applies, so rotation may resume instead
                    // of staying dead for the rest of the
                    // session. Touch exploration alone turning
                    // off while another service still dwells
                    // (Switch Access, Voice Access) keeps the
                    // stop, exactly like the gate.
                    accessibilityStopped = false
                }
            }
        val stateListener =
            AccessibilityManager.AccessibilityStateChangeListener {
                accessibilityActive = accessibilityRotationBlocked(context)
                if (!accessibilityActive) {
                    accessibilityStopped = false
                }
            }
        accessibilityManager?.addTouchExplorationStateChangeListener(touchListener)
        accessibilityManager?.addAccessibilityStateChangeListener(stateListener)
        onDispose {
            accessibilityManager?.removeTouchExplorationStateChangeListener(touchListener)
            accessibilityManager?.removeAccessibilityStateChangeListener(stateListener)
        }
    }

    // Featured work the user is looking at, kept outside the
    // pager key so a featured-set change (refresh, tier change)
    // remounts the pager on the same work instead of snapping
    // back to the first one.
    var currentFeaturedId by rememberSaveable { mutableStateOf<Long?>(null) }

    // Resume after a drag stop: 30s without a new drag-settle.
    // The delay is the time remaining until the saveable
    // settle epoch ages out, not a fresh 30s: this effect
    // relaunches whenever the hero re-registers (tab return,
    // featured repopulating, process restore), and restarting
    // the full delay there would stretch a 30s pause across
    // however long Home sat disposed. An epoch already aged
    // out resumes at once. Clearing the epoch only lifts the
    // drag gate; the accessibility, focus, and
    // reduced-motion gates still decide whether rotation
    // actually advances.
    LaunchedEffect(lastDragSettleMs) {
        val settleMs = lastDragSettleMs
        if (settleMs != 0L) {
            // Clamped to the full pause: a wall clock moved
            // backward after the settle (the saveable epoch
            // sits in the future) would otherwise stretch the
            // remaining delay without bound and wedge rotation
            // off. The pause never exceeds its own length.
            val remainingMs = (
                settleMs +
                    HERO_RESUME_AFTER_DRAG_MS -
                    System.currentTimeMillis()
                ).coerceAtMost(HERO_RESUME_AFTER_DRAG_MS)
            if (remainingMs > 0L) delay(remainingMs)
            lastDragSettleMs = 0L
        }
    }

    // Resume after a keyboard stop: 15s without a new
    // keyboard-settle, on the same remaining-time basis as
    // the drag resume above. While input focus stays inside
    // the pager the focus gate below still holds rotation,
    // so the resume takes effect once focus moves on and the
    // pager sits idle — never under the user's focus.
    LaunchedEffect(lastKeyboardSettleMs) {
        val settleMs = lastKeyboardSettleMs
        if (settleMs != 0L) {
            // Same backward-clock clamp as the drag resume:
            // the pause never exceeds its own length.
            val remainingMs = (
                settleMs +
                    HERO_RESUME_AFTER_KEYBOARD_MS -
                    System.currentTimeMillis()
                ).coerceAtMost(HERO_RESUME_AFTER_KEYBOARD_MS)
            if (remainingMs > 0L) delay(remainingMs)
            lastKeyboardSettleMs = 0L
        }
    }

    // Keyed to the featured works' identity: a refresh with a
    // different featured set starts a fresh pager instead of
    // swapping the hero work mid-read or re-indexing the dots.
    key(featured.map { it.anilistId }) {
        val singlePage = featured.size == 1
        // Forward-only infinite pager: pages map onto featured
        // works by modulo, so auto-rotation never rewinds through
        // every page to get back to the first one. A single
        // featured work gets exactly one page and no scrolling,
        // never an endless swipe through the same page.
        // On remount, start on the work the user was viewing
        // (nearest: the first work when it left the set) instead
        // of always restarting at the first featured work.
        val preservedIndex = featured.indexOfFirst { it.anilistId == currentFeaturedId }
            .takeIf { it >= 0 } ?: 0
        val pagerState = rememberPagerState(
            initialPage = if (singlePage) {
                0
            } else {
                featured.size * HERO_START_MULTIPLIER + preservedIndex
            },
            pageCount = { if (singlePage) 1 else Int.MAX_VALUE },
        )
        val currentIndex = pagerState.currentPage % featured.size
        LaunchedEffect(currentIndex) {
            currentFeaturedId = featured[currentIndex].anilistId
        }

        var expectedAutoPage by remember { mutableStateOf<Int?>(null) }
        var lastSettledPage by remember { mutableStateOf(pagerState.settledPage) }
        var dragSinceSettle by remember { mutableStateOf(false) }
        var lastInteractionMs by remember { mutableStateOf(0L) }

        LaunchedEffect(pagerState) {
            pagerState.interactionSource.interactions.collect { interaction ->
                if (interaction is DragInteraction.Start) {
                    dragSinceSettle = true
                    lastInteractionMs = System.currentTimeMillis()
                }
            }
        }
        // Accessibility scrolls (TalkBack) change the settled page
        // without a DragInteraction and without input focus:
        // onFocusChanged tracks input (touch/keyboard) focus only,
        // not accessibility focus. So the settled page is the
        // signal: any settled change the auto-advance did not
        // initiate is the user taking control. With a drag behind
        // it, rotation pauses and resumes after 30s idle; with
        // input focus inside the pager (keyboard/D-pad), it
        // pauses and resumes after 15s idle; with neither, the
        // accessibility gate decides: a service on means an
        // accessibility scroll (stop while it stays on), no
        // service means a mouse wheel or programmatic settle
        // (temporary drag-class pause).
        LaunchedEffect(pagerState) {
            snapshotFlow { pagerState.settledPage }.collect { settled ->
                val expected = expectedAutoPage
                if (settled != lastSettledPage && settled != expected) {
                    lastInteractionMs = System.currentTimeMillis()
                    when {
                        dragSinceSettle -> {
                            lastDragSettleMs = System.currentTimeMillis()
                        }

                        pagerHasFocus -> {
                            lastKeyboardSettleMs = System.currentTimeMillis()
                        }

                        else -> {
                            if (accessibilityRotationBlocked(context)) {
                                accessibilityStopped = true
                            } else {
                                // No drag, no focus, and no
                                // accessibility service: a mouse
                                // wheel or programmatic settle.
                                // The user took control, but
                                // nothing needs the permanent
                                // accessibility stop — pause like
                                // a drag and resume after the
                                // idle delay. Rotation still
                                // never resumes while a service
                                // is on: autoRotate and the tick
                                // both re-check the gate.
                                lastDragSettleMs = System.currentTimeMillis()
                            }
                        }
                    }
                }
                lastSettledPage = settled
                dragSinceSettle = false
                expectedAutoPage = null
            }
        }
        // Reconcile the flags when a scroll ends back on the
        // settled page: that produces no settled-page emission,
        // so without this a same-page drag (or an interrupted
        // auto-animation) leaves dragSinceSettle/expectedAutoPage
        // stale and the next settle is misclassified. A drag
        // that returns to the same page is not a page choice,
        // so both flags clear and rotation is unaffected.
        LaunchedEffect(pagerState) {
            snapshotFlow { pagerState.isScrollInProgress }.collect { scrolling ->
                if (!scrolling && pagerState.settledPage == lastSettledPage) {
                    expectedAutoPage = null
                    dragSinceSettle = false
                }
            }
        }
        val autoRotate = featured.size > 1 &&
            !accessibilityStopped &&
            lastDragSettleMs == 0L &&
            lastKeyboardSettleMs == 0L &&
            !pagerHasFocus &&
            !accessibilityActive &&
            !reducedMotion
        // Keyed on the page and the last interaction, so any page
        // change or touch restarts the full 7s delay before the
        // next automatic advance.
        LaunchedEffect(autoRotate, pagerState.currentPage, lastInteractionMs) {
            if (autoRotate) {
                delay(HERO_ROTATE_MS)
                // Re-check at the tick, not only at composition:
                // the listeners should already have cancelled
                // this effect, but never advance under an
                // accessibility user or a reduced-motion setting
                // even if a toggle raced the delay. Reading
                // animatorDurationScale here (instead of only
                // in the autoRotate composition read) makes
                // toggling reduced motion stop rotation at the
                // next tick instead of whenever Home happens
                // to recompose.
                val blocked = accessibilityRotationBlocked(context) ||
                    context.animatorDurationScale == 0f
                if (!pagerState.isScrollInProgress && !blocked) {
                    val startPage = pagerState.currentPage
                    expectedAutoPage = startPage + 1
                    try {
                        pagerState.animateScrollToPage(startPage + 1)
                        // Accessibility can turn on (or keyboard
                        // focus can land) during the 300ms
                        // advance, after the tick check: snap
                        // back so the advance the user never
                        // asked for does not stick under their
                        // focus.
                        if (accessibilityRotationBlocked(context) || pagerHasFocus) {
                            pagerState.scrollToPage(startPage)
                        }
                    } catch (e: CancellationException) {
                        // The gate closing mid-animation cancels
                        // this effect; the pager may still settle
                        // on the target page. Snap back in
                        // NonCancellable when accessibility or
                        // keyboard focus caused the cancellation,
                        // then rethrow. A user drag cancelling
                        // the animation leaves the page where the
                        // user put it.
                        withContext(NonCancellable) {
                            if (accessibilityRotationBlocked(context) || pagerHasFocus) {
                                pagerState.scrollToPage(startPage)
                            }
                        }
                        throw e
                    }
                }
            }
        }

        val pageDescription = stringResource(
            MR.strings.verse_home_featured_page,
            currentIndex + 1,
            featured.size,
        )
        Column {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = !singlePage,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = VerseSpacing.md)
                    .onFocusChanged { pagerHasFocus = it.hasFocus }
                    .semantics { contentDescription = pageDescription },
            ) { page ->
                val work = featured[page % featured.size]
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = VerseSpacing.screen),
                    contentAlignment = Alignment.Center,
                ) {
                    HeroScaffold(
                        // 16:9 banner when AniList has one; the cover
                        // (with scrim) is the fallback artwork.
                        coverData = work.bannerUrl ?: work.coverUrl,
                        title = work.title,
                        type = work.type,
                        metaText = buildString {
                            formatVerseRating(work.averageScore)?.let { append(it) }
                            work.year?.let {
                                if (isNotEmpty()) append(" · ")
                                append(it)
                            }
                        },
                        showStar = work.averageScore != null,
                        progress = 0f,
                        // "View" opens the work page; Read/Watch is
                        // reserved for the work page, where playback
                        // actually starts.
                        primaryLabel = stringResource(MR.strings.verse_home_hero_view),
                        // "View" opens the work page, it does not
                        // start playback: no play glyph here.
                        // Play stays on Continue, where reading
                        // or watching actually starts.
                        primaryIcon = Icons.Filled.Info,
                        onPrimary = { onOpenWork(work) },
                    )
                }
            }
            if (featured.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = VerseSpacing.md),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    featured.indices.forEach { index ->
                        val selected = index == currentIndex
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 3.dp)
                                .size(
                                    width = if (selected) 20.dp else 6.dp,
                                    height = 6.dp,
                                )
                                .clip(CircleShape)
                                .background(
                                    if (selected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHighest
                                    },
                                ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ContinueHero(
    entry: UnifiedLibraryLogic.Entry,
    onContinue: () -> Unit,
    onDetails: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = VerseSpacing.screen)
            .padding(top = VerseSpacing.md),
        contentAlignment = Alignment.Center,
    ) {
        HeroScaffold(
            coverData = entry.anime?.anime?.asAnimeCover()
                ?: entry.manga?.manga?.asMangaCover(),
            title = entry.title,
            // An unresolved manga title shows no type word, the
            // same rule as the library cards: never a guess.
            type = entry.type.takeIf { entry.typeResolved },
            metaText = stringResource(
                if (entry.isAnime) {
                    MR.strings.verse_home_progress_episodes
                } else {
                    MR.strings.verse_home_progress_chapters
                },
                entry.readCount,
                entry.totalCount,
            ),
            showStar = false,
            progress = entry.progress,
            primaryLabel = stringResource(MR.strings.home_hero_continue),
            onPrimary = onContinue,
            secondaryLabel = stringResource(MR.strings.home_hero_details),
            onSecondary = onDetails,
        )
    }
}

@Composable
private fun HeroScaffold(
    coverData: Any?,
    title: String,
    // Null hides the type chip entirely (type not known yet).
    type: WorkType?,
    metaText: String,
    showStar: Boolean,
    progress: Float,
    primaryLabel: String,
    onPrimary: () -> Unit,
    primaryIcon: ImageVector = Icons.Filled.PlayArrow,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
) {
    BoxWithConstraints(
        modifier = Modifier
            // Full content width on the 16dp grid; tablets cap at
            // ~720dp, centered by the parent Box.
            .widthIn(max = HERO_MAX_WIDTH)
            .fillMaxWidth(),
    ) {
        // 16:9 is the floor, not the ceiling: on narrow phones the
        // 16:9 height cannot hold a two-line title plus the 52dp
        // primary, so the hero grows instead of squeezing the button.
        // The floor reserves the full two-line title and the
        // meta row at the current font scale, so every page
        // (and the skeleton) is the same height and rows never
        // shift as the carousel rotates.
        val heroWidth = maxWidth
        val heroHeight = maxOf(heroWidth * 9f / 16f, heroMinHeight(heroWidth))
        // Buttons stack below the stack row width or at any
        // enlarged font scale (see HERO_BUTTON_STACK_ROW_WIDTH
        // for the derivation): side by side, the unweighted
        // secondary is measured first and starves the weighted
        // primary into mid-word breaks and ellipsis.
        val stackedButtons = maxWidth - VerseSpacing.lg * 2 <
            HERO_BUTTON_STACK_ROW_WIDTH ||
            LocalDensity.current.fontScale > 1f
        Box(
            modifier = Modifier
                .fillMaxWidth()
                // Minimum, not exact: at large font scales the
                // bottom-anchored text column needs more than the
                // 16:9 height, and the hero (a LazyColumn item)
                // grows instead of clipping the chip and title.
                // The artwork layers use matchParentSize, not
                // fillMaxSize: under the pager's unbounded height
                // fillMaxSize would collapse, while
                // matchParentSize fills the grown box.
                .heightIn(min = heroHeight)
                .clip(RoundedCornerShape(VerseRadius.hero)),
        ) {
            if (coverData == null) {
                // No artwork at all: static error art, never an
                // endless shimmer.
                Image(
                    painter = rememberResourceBitmapPainter(id = R.drawable.cover_error),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize(),
                )
            } else {
                // Shimmer behind the image (visible while the artwork
                // loads); the image itself carries no placeholder,
                // only error art if the load fails.
                Box(modifier = Modifier.matchParentSize().verseShimmer())
                AsyncImage(
                    model = coverData,
                    // The title text below already names the hero; a
                    // second description here would make TalkBack
                    // repeat it.
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    // No opaque placeholder: the shimmer behind stays
                    // visible until the artwork arrives.
                    error = rememberResourceBitmapPainter(id = R.drawable.cover_error),
                    modifier = Modifier.matchParentSize(),
                )
            }
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        // Legibility scrim, not decoration: the stops
                        // keep black at 0.75+ behind the whole text
                        // block (chip, title, meta, buttons) in both
                        // themes, so white text stays readable over
                        // bright artwork, while the top of the banner
                        // still shows through.
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0f to Color.Black.copy(alpha = 0.35f),
                                0.20f to Color.Black.copy(alpha = 0.60f),
                                0.40f to Color.Black.copy(alpha = 0.82f),
                                0.65f to Color.Black.copy(alpha = 0.92f),
                                1f to Color.Black.copy(alpha = 0.96f),
                            ),
                        ),
                    ),
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(VerseSpacing.lg),
            ) {
                if (type != null) {
                    HeroTypeChip(type = type)
                    Spacer(modifier = Modifier.height(VerseSpacing.sm))
                } else {
                    // Reserve the chip's height so the hero stays
                    // the same size whether the chip shows or not.
                    Spacer(
                        modifier = Modifier.height(heroChipHeight(heroWidth) + VerseSpacing.sm),
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.displaySmall,
                    color = Color.White,
                    // Always reserve two lines: a one-line title must
                    // not shrink the hero and shift the rows below
                    // when the carousel rotates to a two-line title.
                    minLines = 2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (metaText.isNotEmpty()) {
                    Row(
                        modifier = Modifier.padding(top = VerseSpacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(VerseSpacing.xs),
                    ) {
                        // The star marks a score; progress text (Continue
                        // hero) is not a score and gets no star.
                        if (showStar) {
                            Icon(
                                imageVector = Icons.Filled.Star,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        Text(
                            text = metaText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.9f),
                            minLines = 1,
                            // Unbounded, budgeted in heroMetaHeight:
                            // progress counts reach four digits in
                            // real libraries, and the one-line cap
                            // ellipsized the count in 87 locale
                            // cells at 320dp/fontScale 2.0; even a
                            // two-line cap ellipsizes the Malayalam
                            // and Tamil progress strings, which
                            // need three lines there.
                            maxLines = Int.MAX_VALUE,
                        )
                    }
                } else {
                    // Reserve the meta line even when there is no
                    // meta text, keeping the hero height constant
                    // across pages.
                    Spacer(
                        modifier = Modifier
                            .padding(top = VerseSpacing.xs)
                            .height(heroMetaHeight(heroWidth)),
                    )
                }
                if (progress <= 0f) {
                    // Reserve the progress bar's space so the
                    // featured hero, the Continue hero, and the
                    // skeleton share one height (see heroMinHeight).
                    Spacer(modifier = Modifier.height(VerseSpacing.md + 4.dp))
                }
                if (progress > 0f) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = VerseSpacing.md)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp)),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = Color.White.copy(alpha = 0.3f),
                    )
                }
                // Stacked, the gold primary keeps the full row on
                // top — it is the hero's one primary action — and
                // the secondary sits below it at full width, so
                // both labels get every dp the hero offers and
                // wrap whole instead of breaking mid-word (Arabic
                // joined letters split under the old squeeze).
                // Side by side survives only where the ported
                // text-fit arithmetic shows both labels intact on
                // one line. Labels wrap without a cap in both
                // shapes (shared buttons), the
                // primary keeps its 52dp floor and the secondary
                // its 48dp floor, and TalkBack order is primary,
                // then secondary, either way. A hero with no
                // secondary (featured) keeps the single
                // full-width row in both shapes.
                if (stackedButtons && secondaryLabel != null && onSecondary != null) {
                    Column(
                        modifier = Modifier.padding(top = VerseSpacing.lg),
                        verticalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
                    ) {
                        VersePrimaryButton(
                            text = primaryLabel,
                            onClick = onPrimary,
                            icon = primaryIcon,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        VerseSecondaryButton(
                            text = secondaryLabel,
                            onClick = onSecondary,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                } else {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(VerseSpacing.md),
                        modifier = Modifier.padding(top = VerseSpacing.lg),
                    ) {
                        // Primary takes the remaining width beside
                        // the secondary's intrinsic width.
                        VersePrimaryButton(
                            text = primaryLabel,
                            onClick = onPrimary,
                            icon = primaryIcon,
                            modifier = Modifier.weight(1f),
                        )
                        if (secondaryLabel != null && onSecondary != null) {
                            VerseSecondaryButton(
                                text = secondaryLabel,
                                onClick = onSecondary,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Hero type chip: black-scrim pill with white text (like a rating
 * chip on artwork), so the hero's only gold is its primary button.
 */
@Composable
private fun HeroTypeChip(type: WorkType) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Color.Black.copy(alpha = 0.65f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text = workTypeLabel(type),
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Subtle offline note shown above the library rows when offline. */
@Composable
private fun OfflineNoteRow() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = VerseSpacing.screen,
                end = VerseSpacing.screen,
                top = VerseSpacing.md,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
    ) {
        Icon(
            imageVector = Icons.Outlined.WifiOff,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = stringResource(MR.strings.verse_home_offline_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            // Unbounded, like the tier count below: the note
            // is real content in a lazy item, and a two-line
            // cap ellipsized it in 8 locales at 320dp/
            // fontScale 1.6 and 36 at fontScale 2.0.
            maxLines = Int.MAX_VALUE,
        )
    }
}

/**
 * One line naming the library titles the content tier hides,
 * in the offline note's neutral pattern (no gold: the note
 * informs first), with the way to change it beside the
 * count — the same shape as Library's tier notice, so the
 * count never names a problem the user cannot act on from
 * here and a sighted beginner sees the fix, not only the
 * cause. Only the button is clickable (the Library twin's
 * shape): TalkBack reads the count, then the button, with
 * no merged or doubled announcement, and the button's own
 * 48dp floor is the touch target.
 *
 * The count wraps without a line cap, like the twin: beside
 * an unweighted button the weighted count is measured last,
 * so a two-line cap ellipsized it mid-phrase at 360dp and
 * starved it to nothing at fontScale 2.0. When space is
 * tight — under 512dp wide, or any enlarged font scale —
 * the button stacks below the count at full width instead,
 * so the count keeps the whole line and the button's label
 * gets every dp the screen offers; side by side survives
 * only where both stay intact. 512dp is the widest locale
 * pair's price, ported with real Roboto/Noto metrics over
 * all 67 locales: Tamil's button label measures 277dp, so
 * label + button padding (48dp) + row gap (8dp) + icon
 * space (26dp) + a count reserve of 145dp — the widest
 * count word in any locale, above the 140dp readability
 * floor — needs 504dp of row; 512dp is that sum on the
 * 8dp grid, with 8dp of slack on the binding word. Below
 * it the old 400dp line starved the count to 40–96dp in
 * ten locales (Tamil: 40dp, words broken mid-word), so
 * phones stack and side by side is left to tablets,
 * landscape and unfolded foldables at fontScale 1.0. The
 * button stays the secondary pill in both shapes: this
 * is a fix path, not the screen's primary action. The
 * VisibilityOff icon
 * stays with the count line in both shapes — stacking
 * removes the width pressure it used to cost, and it keeps
 * the offline note's scanning rhythm. Renders nothing at
 * count <= 0 (twin parity); call-site guards stay harmless.
 */
@Composable
private fun HiddenByTierNoteRow(count: Int, onClick: () -> Unit) {
    if (count <= 0) return
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = VerseSpacing.screen,
                end = VerseSpacing.screen,
                top = VerseSpacing.md,
                bottom = VerseSpacing.xs,
            ),
    ) {
        val stacked = maxWidth < 512.dp || LocalDensity.current.fontScale > 1f
        if (stacked) {
            Column(verticalArrangement = Arrangement.spacedBy(VerseSpacing.sm)) {
                HiddenByTierCountLine(count = count, modifier = Modifier.fillMaxWidth())
                VerseSecondaryButton(
                    text = stringResource(MR.strings.verse_discover_change_content_setting),
                    onClick = onClick,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
            ) {
                HiddenByTierCountLine(count = count, modifier = Modifier.weight(1f))
                VerseSecondaryButton(
                    text = stringResource(MR.strings.verse_discover_change_content_setting),
                    onClick = onClick,
                )
            }
        }
    }
}

/** The note's icon + count line; the count wraps unbounded. */
@Composable
private fun HiddenByTierCountLine(count: Int, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
    ) {
        Icon(
            imageVector = Icons.Outlined.VisibilityOff,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = if (count == 1) {
                stringResource(MR.strings.verse_library_tier_hidden_one)
            } else {
                stringResource(MR.strings.verse_library_tier_hidden_count, count)
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * Measured layout height of [text] in [style] at
 * [availableWidth], from the text measurer's real layout —
 * the same height the rendered Text will occupy. Budgeting
 * lines x lineHeight instead undercounts under Compose's
 * untrimmed line-height style: a text block is taller than
 * its line heights by the font's own ascent/descent excess,
 * once per block, and that excess is large in tall scripts
 * (Arabic, Myanmar, the Indic family), which left the hero
 * skeleton up to 133dp short of the Continue hero at
 * fontScale 2.0. Measuring the layout captures the excess
 * exactly, on the device's real fonts.
 */
private fun heroMeasuredTextHeight(
    textMeasurer: TextMeasurer,
    density: Density,
    text: String,
    style: TextStyle,
    availableWidth: Dp,
    maxLines: Int,
): Dp {
    val maxWidthPx = with(density) { availableWidth.coerceAtLeast(1.dp).roundToPx() }
    val layout = textMeasurer.measure(
        text = text,
        style = style,
        maxLines = maxLines,
        constraints = Constraints(maxWidth = maxWidthPx),
    )
    return with(density) { layout.size.height.toDp() }
}

/**
 * Reserved height of the hero type chip (text + padding):
 * the tallest localized type label measured at the chip's
 * real available width (row minus the chip's 6dp padding a
 * side), plus the 2dp vertical padding a side. The chip
 * text is always a localized type word, so measuring the
 * shipped labels covers every chip the hero can show.
 */
@Composable
private fun heroChipHeight(heroWidth: Dp): Dp {
    val rowWidth = heroWidth - VerseSpacing.lg * 2
    val style = MaterialTheme.typography.labelSmall
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val labels = WorkType.entries.map { workTypeLabel(it) }
    val textHeight = labels.maxOf { label ->
        heroMeasuredTextHeight(textMeasurer, density, label, style, rowWidth - 12.dp, 1)
    }
    return textHeight + 4.dp
}

/**
 * Reserved height of the hero's two-line title. The title
 * is a work title in any script, and the skeleton cannot
 * know it, so the budget is the tallest two-line layout
 * across script probes — one short sample per script
 * family, forced to two lines — measured in the title
 * style at the real row width. Every carousel page and
 * the skeleton share this budget, so pages never change
 * height as titles rotate between scripts.
 */
@Composable
private fun heroTitleHeight(heroWidth: Dp): Dp {
    val rowWidth = heroWidth - VerseSpacing.lg * 2
    val style = MaterialTheme.typography.displaySmall
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    return HERO_TITLE_SCRIPT_PROBES.maxOf { probe ->
        heroMeasuredTextHeight(textMeasurer, density, "$probe\n$probe", style, rowWidth, 2)
    }
}

/**
 * Reserved height of the hero's meta row: the tallest of
 * the localized progress strings at four-digit counts
 * (the widest realistic counts) and the featured
 * rating-plus-year line beside its star, each measured
 * unbounded at the width it will render in — the
 * Malayalam and Tamil progress strings need three lines
 * at 320dp/fontScale 2.0, and the budget follows them.
 * The skeleton and every page share the budget, so a
 * meta line wrapping never shifts the rows.
 */
@Composable
private fun heroMetaHeight(heroWidth: Dp): Dp {
    val rowWidth = heroWidth - VerseSpacing.lg * 2
    val style = MaterialTheme.typography.bodyMedium
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val chaptersProbe = stringResource(MR.strings.verse_home_progress_chapters, 9999, 9999)
    val episodesProbe = stringResource(MR.strings.verse_home_progress_episodes, 9999, 9999)
    val progressHeight = maxOf(
        heroMeasuredTextHeight(textMeasurer, density, chaptersProbe, style, rowWidth, Int.MAX_VALUE),
        heroMeasuredTextHeight(textMeasurer, density, episodesProbe, style, rowWidth, Int.MAX_VALUE),
    )
    // Featured meta: star (16dp) plus gap, then "10.0 · 2024"
    // at its widest (top rating, four-digit year).
    val featuredHeight = maxOf(
        16.dp,
        heroMeasuredTextHeight(textMeasurer, density, "10.0 · 2024", style, rowWidth - 20.dp, Int.MAX_VALUE),
    )
    return maxOf(progressHeight, featuredHeight)
}

/**
 * Minimum hero height with the full text block reserved: chip,
 * two title lines, and the meta row at the current font
 * scale, plus the fixed paddings, spacers, progress bar, and
 * button block. Shared by the hero and its skeleton so both
 * are the same height at any font scale and rotation never
 * shifts rows.
 *
 * Every text height is a measured layout height, not
 * lines x lineHeight: under the untrimmed line-height
 * style a block carries its font's ascent/descent excess
 * once, and budgeting line heights alone left the
 * skeleton short of the real hero in tall scripts. The
 * button block is budgeted at its real height, not a
 * one-line floor: the shared buttons wrap their labels
 * without a cap, and stacked (narrow row or enlarged font
 * scale) the block is two buttons plus their gap. The
 * progress bar (top padding + 4dp bar) is always budgeted
 * and reserved with a spacer when absent, so the featured
 * hero, the Continue hero, and the skeleton match exactly
 * instead of jumping by the bar's 16dp on swap.
 */
@Composable
private fun heroMinHeight(heroWidth: Dp): Dp {
    val textHeight = heroChipHeight(heroWidth) +
        heroTitleHeight(heroWidth) +
        heroMetaHeight(heroWidth)
    val fixedHeight = VerseSpacing.lg *
        2 +
        VerseSpacing.sm +
        VerseSpacing.xs +
        VerseSpacing.md +
        4.dp +
        VerseSpacing.lg +
        heroButtonBlockHeight(heroWidth)
    return maxOf(HERO_MIN_HEIGHT, textHeight + fixedHeight)
}

/**
 * Height of the hero's button block at [heroWidth], measured
 * with the real labels so the budget follows the locale,
 * font, and font scale on the device instead of a ported
 * constant. The taller Continue pair is budgeted on every
 * hero — featured pages and the skeleton included — because
 * the skeleton cannot know which hero it precedes, and
 * carousel pages must share one height; the featured "View"
 * primary is measured too, since a locale's View word can
 * outgrow its Continue word. Heights are the labels'
 * measured layout heights at the same available widths the
 * buttons will see (M3 button padding 24dp a side; the
 * primary's 20dp icon plus 8dp spacer; side by side, the
 * secondary's intrinsic width first, then the primary's
 * remainder) plus the buttons' 8dp vertical padding a
 * side, floored at the 52dp primary and 48dp secondary
 * minima.
 */
@Composable
private fun heroButtonBlockHeight(heroWidth: Dp): Dp {
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelLarge
    val continueLabel = stringResource(MR.strings.home_hero_continue)
    val viewLabel = stringResource(MR.strings.verse_home_hero_view)
    val detailsLabel = stringResource(MR.strings.home_hero_details)
    val rowWidth = heroWidth - VerseSpacing.lg * 2
    val stacked = rowWidth < HERO_BUTTON_STACK_ROW_WIDTH || density.fontScale > 1f

    fun buttonHeight(text: String, availableWidth: Dp, floor: Dp): Dp {
        // Unbounded, matching the Verse buttons' label cap:
        // the budget must predict every line the button will
        // render, or the skeleton-to-hero jump reopens.
        val textHeight = heroMeasuredTextHeight(
            textMeasurer,
            density,
            text,
            labelStyle,
            availableWidth,
            Int.MAX_VALUE,
        )
        return maxOf(floor, textHeight + 16.dp)
    }

    val buttonPadding = 48.dp
    val primaryIconSpace = 28.dp
    val detailsTextWidth = with(density) {
        textMeasurer.measure(detailsLabel, labelStyle).size.width.toDp()
    }
    // The M3 button's 58dp minimum width floors the
    // secondary beside the primary, so the primary's
    // remainder is budgeted against the floored width.
    val detailsWidth = maxOf(58.dp, detailsTextWidth + buttonPadding).coerceAtMost(rowWidth)
    val primaryAvailable = if (stacked) {
        rowWidth - buttonPadding - primaryIconSpace
    } else {
        rowWidth - VerseSpacing.md - detailsWidth - buttonPadding - primaryIconSpace
    }
    val primaryHeight = maxOf(
        buttonHeight(continueLabel, primaryAvailable, 52.dp),
        buttonHeight(viewLabel, rowWidth - buttonPadding - primaryIconSpace, 52.dp),
    )
    val secondaryAvailable = if (stacked) {
        rowWidth - buttonPadding
    } else {
        detailsWidth - buttonPadding
    }
    val secondaryHeight = buttonHeight(detailsLabel, secondaryAvailable, 48.dp)
    return if (stacked) {
        primaryHeight + VerseSpacing.sm + secondaryHeight
    } else {
        maxOf(primaryHeight, secondaryHeight)
    }
}

/**
 * True while auto-rotation must not advance the hero: touch
 * exploration is on, or any accessibility service is enabled
 * (Switch Access and Voice Access dwell without touch
 * exploration). Read fresh from the AccessibilityManager so
 * the rotation tick and the post-animation check see toggles
 * that raced composition. See HomeHeroCarousel for why the
 * gate is service presence rather than pager-subtree focus.
 */
private fun accessibilityRotationBlocked(context: Context): Boolean {
    val manager = context.getSystemService(AccessibilityManager::class.java)
        ?: return false
    if (manager.isTouchExplorationEnabled) return true
    if (!manager.isEnabled) return false
    return manager
        .getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        .isNotEmpty()
}

/** 16:9 hero placeholder reserving the hero's exact space. */
@Composable
private fun HeroSkeleton() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = VerseSpacing.screen)
            .padding(top = VerseSpacing.md),
        contentAlignment = Alignment.Center,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .widthIn(max = HERO_MAX_WIDTH)
                .fillMaxWidth(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    // Same reserved minimum as the real hero, so
                    // the skeleton-to-hero swap never jumps at
                    // large font scales.
                    .height(maxOf(maxWidth * 9f / 16f, heroMinHeight(maxWidth)))
                    .clip(RoundedCornerShape(VerseRadius.hero))
                    .verseShimmer(),
            )
        }
    }
}

@Composable
private fun LibraryRow(
    entries: List<UnifiedLibraryLogic.Entry>,
    onOpenEntry: (UnifiedLibraryLogic.Entry) -> Unit,
    onContinueEntry: (UnifiedLibraryLogic.Entry) -> Unit,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = VerseSpacing.screen),
        horizontalArrangement = Arrangement.spacedBy(VerseSpacing.coverGap),
    ) {
        items(entries, key = { it.key }) { entry ->
            Box(modifier = Modifier.width(VerseCover.rowWidth)) {
                VerseLibraryCard(
                    entry = entry,
                    isSelected = false,
                    onClick = { onOpenEntry(entry) },
                    onContinueClick = { onContinueEntry(entry) },
                )
            }
        }
    }
}

@Composable
private fun WorkRow(
    works: List<TrendingWork>,
    onOpenWork: (TrendingWork) -> Unit,
) {
    // Duplicate AniList ids from a provider would crash the
    // lazy keys; dedupe at the row regardless of upstream.
    val distinctWorks = works.distinctBy { it.anilistId }
    LazyRow(
        contentPadding = PaddingValues(horizontal = VerseSpacing.screen),
        horizontalArrangement = Arrangement.spacedBy(VerseSpacing.coverGap),
    ) {
        items(distinctWorks, key = { it.anilistId }) { work ->
            CoverCard(
                coverData = work.coverUrl,
                title = work.title,
                badge = workTypeLabel(work.type),
                rating = formatVerseRating(work.averageScore),
                subtitle = work.year?.toString(),
                onClick = { onOpenWork(work) },
            )
        }
    }
}

@Composable
private fun TopTenRow(
    works: List<TrendingWork>,
    onOpenWork: (TrendingWork) -> Unit,
) {
    // The numeral is artwork, not reading text: cap its
    // effective size at the 72sp design size so at fontScale
    // 2.0 a two-digit rank cannot outgrow the item width and
    // draw over its neighbor.
    val numeralScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    // Same duplicate-key insurance as WorkRow; ranks renumber
    // over the deduped list so numerals stay sequential.
    val distinctWorks = works.distinctBy { it.anilistId }
    LazyRow(
        contentPadding = PaddingValues(horizontal = VerseSpacing.screen),
        horizontalArrangement = Arrangement.spacedBy(VerseSpacing.coverGap),
    ) {
        itemsIndexed(
            distinctWorks,
            key = { _, work -> "top-${work.anilistId}" },
        ) { index, work ->
            // Overlap style: the rank numeral tucks behind the
            // cover's left edge, so each item stays narrow enough
            // for at least three to show in the viewport.
            Box(modifier = Modifier.width(TOP_TEN_ITEM_WIDTH)) {
                // Numeral layer is exactly cover-height so its
                // baseline lands on the cover's bottom edge.
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .height(TOP_TEN_COVER_WIDTH / VerseCover.ASPECT_RATIO),
                    contentAlignment = Alignment.BottomStart,
                ) {
                    Text(
                        text = (index + 1).toString(),
                        fontSize = (72f / numeralScale).sp,
                        lineHeight = (68f / numeralScale).sp,
                        fontWeight = FontWeight.Black,
                        color = verseGoldTextColor().copy(alpha = 0.9f),
                    )
                }
                CoverCard(
                    coverData = work.coverUrl,
                    title = work.title,
                    badge = workTypeLabel(work.type),
                    rating = formatVerseRating(work.averageScore),
                    subtitle = work.year?.toString(),
                    width = TOP_TEN_COVER_WIDTH,
                    onClick = { onOpenWork(work) },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(start = TOP_TEN_NUMERAL_OVERLAP),
                )
            }
        }
    }
}

@Composable
private fun PopularRow(
    row: HomeScreenModel.PopularRow,
    onOpenAnime: (Long) -> Unit,
    onOpenManga: (Long) -> Unit,
) {
    // Duplicate local ids from a repeating source would crash
    // the lazy keys; dedupe at the row regardless of upstream
    // (loadPopularRows already dedupes at derivation).
    val distinctAnime = row.animeEntries.distinctBy { it.id }
    val distinctManga = row.mangaEntries.distinctBy { it.id }
    LazyRow(
        contentPadding = PaddingValues(horizontal = VerseSpacing.screen),
        horizontalArrangement = Arrangement.spacedBy(VerseSpacing.coverGap),
    ) {
        if (row.isAnime) {
            items(distinctAnime, key = { "a-${it.id}" }) { anime ->
                CoverCard(
                    coverData = anime.asAnimeCover(),
                    title = anime.title,
                    badge = workTypeLabel(row.type),
                    onClick = { onOpenAnime(anime.id) },
                )
            }
        } else {
            items(distinctManga, key = { "m-${it.id}" }) { manga ->
                CoverCard(
                    coverData = manga.asMangaCover(),
                    title = manga.title,
                    badge = workTypeLabel(row.type),
                    onClick = { onOpenManga(manga.id) },
                )
            }
        }
    }
}

@Composable
private fun HomeSkeleton() {
    // One shared shimmer transition across hero + rows.
    VerseShimmerProvider {
        Column(modifier = Modifier.fillMaxWidth()) {
            HeroSkeleton()
            SkeletonRow(itemCount = 3)
            // One loading announcement for the whole skeleton:
            // the second row stays silent instead of stacking a
            // duplicate "Loading…" status.
            SkeletonRow(itemCount = 3, announce = false)
        }
    }
}

private const val HERO_ROTATE_MS = 7_000L

/** Reduced-motion poll interval while the hero is composed. */
private const val REDUCED_MOTION_POLL_MS = 1_000L

/** After a drag stop, rotation resumes once the pager sits idle this long. */
private const val HERO_RESUME_AFTER_DRAG_MS = 30_000L

/** After a keyboard stop, rotation resumes once the pager sits idle this long. */
private const val HERO_RESUME_AFTER_KEYBOARD_MS = 15_000L

/** Floor for the adult-resolution expiry tick: an expired marker
 * whose retry is already in flight must not spin the loop. */
private const val ADULT_RETRY_TICK_MIN_MS = 1_000L

/** Ceiling for the expiry tick: matches the model's failure
 * cooldown, so a backward wall clock cannot park the tick. */
private const val ADULT_RETRY_TICK_MAX_MS = 60_000L

/** Poll while resolution fails without a cooldown marker. */
private const val ADULT_RETRY_TICK_POLL_MS = 5_000L

/** Start deep into the infinite pager so swiping back never hits page 0. */
private const val HERO_START_MULTIPLIER = 100

// Minimum hero height: holds a two-line 28sp title, meta line,
// optional progress bar, and the full 52dp primary on narrow phones.
private val HERO_MIN_HEIGHT = 272.dp

/**
 * One short sample per script family for the hero title
 * budget (see heroTitleHeight): measuring each in the
 * title style makes the budget follow the tallest font
 * the device will use for a work title, instead of the
 * UI locale's font alone.
 */
private val HERO_TITLE_SCRIPT_PROBES = listOf(
    "Ag",
    "اب",
    "אב",
    "अआ",
    "অআ",
    "அஆ",
    "అఆ",
    "ಅಆ",
    "അആ",
    "กข",
    "កខ",
    "ကက",
    "ກຂ",
    "አአ",
    "აბ",
    "աբ",
    "ਅਆ",
    "અઆ",
    "ଅଆ",
    "අආ",
    "漢字",
    "한글",
)

/**
 * Button-row width below which the hero buttons stack (the
 * row is the hero width minus its 16dp padding a side, so
 * this flips at a 432dp screen — the hidden-titles note's
 * breakpoint, one family for both). Derivation (ported
 * text-fit arithmetic, DejaVu bound / Noto Arabic): side
 * by side is clean only when the row holds both labels on
 * one line, rowWidth >= 136dp (button padding, icon,
 * spacing) + primary + secondary label widths. At
 * fontScale 1.0 that needs 244dp in English, 237dp in
 * Arabic, 226dp in German (Roboto estimates; 271dp for
 * English at the DejaVu bound) and 355dp for the widest
 * shipped locale pair (Ukrainian, DejaVu bound); 368dp
 * clears the widest pair with margin. Any enlarged font
 * scale stacks at every width, like the note.
 */
private val HERO_BUTTON_STACK_ROW_WIDTH = 368.dp
private val HERO_MAX_WIDTH = 720.dp

/** Top 10 overlap geometry: cover + the numeral peeking behind it. */
private val TOP_TEN_COVER_WIDTH = 100.dp
private val TOP_TEN_NUMERAL_OVERLAP = 26.dp
private val TOP_TEN_ITEM_WIDTH = TOP_TEN_COVER_WIDTH + TOP_TEN_NUMERAL_OVERLAP
