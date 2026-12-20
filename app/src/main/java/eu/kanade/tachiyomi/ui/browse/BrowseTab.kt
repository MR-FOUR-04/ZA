package eu.kanade.tachiyomi.ui.browse

import androidx.compose.animation.graphics.ExperimentalAnimationGraphicsApi
import androidx.compose.animation.graphics.res.animatedVectorResource
import androidx.compose.animation.graphics.res.rememberAnimatedVectorPainter
import androidx.compose.animation.graphics.vector.AnimatedImageVector
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.Navigator
import cafe.adriel.voyager.navigator.currentOrThrow
import cafe.adriel.voyager.navigator.tab.LocalTabNavigator
import cafe.adriel.voyager.navigator.tab.TabOptions
import eu.kanade.presentation.theme.VerseRadius
import eu.kanade.presentation.theme.VerseSpacing
import eu.kanade.presentation.theme.components.CoverCard
import eu.kanade.presentation.theme.components.EmptyState
import eu.kanade.presentation.theme.components.ErrorState
import eu.kanade.presentation.theme.components.SectionHeader
import eu.kanade.presentation.theme.components.SkeletonRow
import eu.kanade.presentation.theme.components.VerseFilterChip
import eu.kanade.presentation.theme.components.VersePrimaryButton
import eu.kanade.presentation.theme.components.VerseSecondaryButton
import eu.kanade.presentation.theme.components.formatVerseRating
import eu.kanade.presentation.theme.verseGoldTextColor
import eu.kanade.presentation.util.Tab
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.ui.browse.anime.source.browse.BrowseAnimeSourceScreen
import eu.kanade.tachiyomi.ui.browse.manga.source.browse.BrowseMangaSourceScreen
import eu.kanade.tachiyomi.ui.browse.unified.UnifiedSearchScreen
import eu.kanade.tachiyomi.ui.browse.verse.BrowseScreenModel
import eu.kanade.tachiyomi.ui.browse.verse.CompactEmptyRow
import eu.kanade.tachiyomi.ui.browse.verse.CompactErrorRow
import eu.kanade.tachiyomi.ui.browse.verse.SkeletonGrid
import eu.kanade.tachiyomi.ui.browse.verse.VerseGenres
import eu.kanade.tachiyomi.ui.entries.anime.AnimeScreen
import eu.kanade.tachiyomi.ui.entries.manga.MangaScreen
import eu.kanade.tachiyomi.ui.sources.ContentTierDialog
import eu.kanade.tachiyomi.ui.sources.SourcesScreen
import eu.kanade.tachiyomi.ui.work.WorkDetailsScreen
import eu.kanade.tachiyomi.util.system.LocaleHelper
import kotlinx.coroutines.flow.MutableStateFlow
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.entries.anime.model.asAnimeCover
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.entries.manga.model.asMangaCover
import tachiyomi.domain.work.model.TrendingWork
import tachiyomi.domain.work.model.WorkType
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_retry
import tachiyomi.i18n.browse_clear_filters
import tachiyomi.i18n.browse_genre_all
import tachiyomi.i18n.browse_listing_popular
import tachiyomi.i18n.home_empty_add_sources
import tachiyomi.i18n.home_see_all
import tachiyomi.i18n.library_filter_all
import tachiyomi.i18n.verse_discover_change_content_setting
import tachiyomi.i18n.verse_discover_genres
import tachiyomi.i18n.verse_discover_more_genres
import tachiyomi.i18n.verse_discover_more_sources
import tachiyomi.i18n.verse_discover_no_genre_in_source
import tachiyomi.i18n.verse_discover_no_results
import tachiyomi.i18n.verse_discover_no_sources
import tachiyomi.i18n.verse_discover_nothing_loaded
import tachiyomi.i18n.verse_discover_offline_banner
import tachiyomi.i18n.verse_discover_open_sources
import tachiyomi.i18n.verse_discover_section_empty
import tachiyomi.i18n.verse_discover_see_all_trending
import tachiyomi.i18n.verse_discover_show_less
import tachiyomi.i18n.verse_discover_source_load_error
import tachiyomi.i18n.verse_discover_sources
import tachiyomi.i18n.verse_discover_sources_language_hidden
import tachiyomi.i18n.verse_discover_sources_off
import tachiyomi.i18n.verse_discover_sources_tier_hidden
import tachiyomi.i18n.verse_discover_title
import tachiyomi.i18n.verse_discover_trending
import tachiyomi.i18n.verse_discover_trending_error
import tachiyomi.i18n.verse_discover_trending_no_genre
import tachiyomi.i18n.verse_discover_trending_tier_hidden
import tachiyomi.i18n.verse_home_search_hint
import tachiyomi.i18n.work_type_anime
import tachiyomi.i18n.work_type_manga
import tachiyomi.i18n.work_type_manhua
import tachiyomi.i18n.work_type_manhwa
import tachiyomi.i18n.work_type_novel
import tachiyomi.i18n.work_type_other
import tachiyomi.presentation.core.components.material.PullRefresh
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource

/** Reselecting the Discover tab scrolls back to the top. */
private object DiscoverReselectSignal {
    val requests = MutableStateFlow(0)

    fun request() {
        requests.value += 1
    }
}

/**
 * Discover: search on top, type and genre chips, a trending cover
 * grid, then one popular row per installed source. Covers lead;
 * every cover opens the same rich work page, and every source row
 * opens its full catalogue.
 */
data object BrowseTab : Tab {

    @OptIn(ExperimentalAnimationGraphicsApi::class)
    override val options: TabOptions
        @Composable
        get() {
            val isSelected = LocalTabNavigator.current.current is BrowseTab
            val image = AnimatedImageVector.animatedVectorResource(R.drawable.anim_browse_enter)
            return TabOptions(
                index = 1u,
                title = stringResource(MR.strings.verse_discover_title),
                icon = rememberAnimatedVectorPainter(image, isSelected),
            )
        }

    override suspend fun onReselect(navigator: Navigator) {
        DiscoverReselectSignal.request()
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val screenModel = rememberScreenModel { BrowseScreenModel() }
        val state by screenModel.state.collectAsState()
        var showTierDialog by rememberSaveable { mutableStateOf(false) }
        if (showTierDialog) {
            ContentTierDialog(onDismiss = { showTierDialog = false })
        }
        // Scroll position survives rotation and tab switches.
        val gridState = rememberSaveable(saver = LazyGridState.Saver) { LazyGridState() }

        LaunchedEffect(Unit) {
            DiscoverReselectSignal.requests.collect { request ->
                if (request > 0) gridState.animateScrollToItem(0)
            }
        }

        // One gold action owns each state: when a banner or a
        // dead-end recovery carries the state's gold primary (or
        // the offline banner its gold retry), the top-bar Sources
        // action goes neutral instead of competing with it. The
        // banner and dead-end conditions live on State, computed
        // once, so every gold decision reads the same answer.
        val sourcesGold = !state.bannerShown && !state.everythingFailed && !state.deadEndShown

        Scaffold(
            topBar = {
                DiscoverTopBar(
                    onSearchClick = { navigator.push(UnifiedSearchScreen()) },
                    onSourcesClick = { navigator.push(SourcesScreen()) },
                    sourcesGold = sourcesGold,
                )
            },
        ) { paddingValues ->
            PullRefresh(
                refreshing = state.isRefreshing,
                enabled = true,
                onRefresh = screenModel::refresh,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
            ) {
                DiscoverGrid(
                    state = state,
                    gridState = gridState,
                    onTypeFilterChange = screenModel::setTypeFilter,
                    onGenreSelect = screenModel::selectGenre,
                    onClearFilters = screenModel::clearFilters,
                    onRefresh = screenModel::refresh,
                    onRetryTrending = screenModel::retryTrending,
                    onRetrySection = screenModel::retrySection,
                    onTrendingExpandedChange = screenModel::setTrendingExpanded,
                    onLoadMoreSources = screenModel::loadMoreSections,
                    onAddSources = { navigator.push(SourcesScreen()) },
                    onChangeTier = { showTierDialog = true },
                    onTrendingClick = { work -> openTrendingWork(navigator, work) },
                    // A source cover opens that source entry itself:
                    // its identity (entry id, source, URL) travels
                    // with the tap, never a fuzzy title match.
                    onMangaClick = { _, manga ->
                        navigator.push(MangaScreen(manga.id, fromSource = true))
                    },
                    onAnimeClick = { anime ->
                        navigator.push(AnimeScreen(anime.id, fromSource = true))
                    },
                    onSeeAllSource = { source ->
                        // "See all" continues the section the user
                        // is looking at: a genre-filtered section
                        // opens its catalogue on that genre, with
                        // the genre chip selected there.
                        if (source.isAnime) {
                            navigator.push(
                                BrowseAnimeSourceScreen(
                                    source.id,
                                    null,
                                    initialGenre = state.selectedGenre,
                                ),
                            )
                        } else {
                            navigator.push(
                                BrowseMangaSourceScreen(
                                    source.id,
                                    null,
                                    initialGenre = state.selectedGenre,
                                ),
                            )
                        }
                    },
                )
            }
        }
    }
}

/**
 * Trending taps open the work page only with a real AniList id;
 * anything else falls back to finding the title in the user's
 * sources. WorkDetails is never reached without an id.
 */
private fun openTrendingWork(navigator: Navigator, work: TrendingWork) {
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
                genres = work.genres,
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

/**
 * Localized label for a source-side genre name: known genres label
 * through the shared strings whatever language the source used;
 * unknown names stay as the source wrote them.
 */
@Composable
private fun localizedGenreLabel(rawGenre: String?): String? {
    if (rawGenre.isNullOrBlank()) return null
    val labelRes = VerseGenres.labelResForRaw(rawGenre)
    return if (labelRes != null) stringResource(labelRes) else rawGenre
}

@Composable
private fun workTypeLabel(type: WorkType): String = stringResource(
    when (type) {
        WorkType.ANIME -> MR.strings.work_type_anime
        WorkType.MANGA -> MR.strings.work_type_manga
        WorkType.MANHWA -> MR.strings.work_type_manhwa
        WorkType.MANHUA -> MR.strings.work_type_manhua
        WorkType.NOVEL -> MR.strings.work_type_novel
        WorkType.OTHER -> MR.strings.work_type_other
    },
)

@Composable
private fun genreLabel(canonicalGenre: String): String {
    val labelRes = VerseGenres.labelRes(canonicalGenre)
    return if (labelRes != null) stringResource(labelRes) else canonicalGenre
}

@Composable
private fun DiscoverTopBar(
    onSearchClick: () -> Unit,
    onSourcesClick: () -> Unit,
    sourcesGold: Boolean,
) {
    Surface(color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // Edge-to-edge shell: the top bar owns the status-bar
                // inset (same contract as Home's top bar).
                .statusBarsPadding()
                .padding(
                    horizontal = VerseSpacing.screen,
                    vertical = VerseSpacing.sm,
                ),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(MR.strings.verse_discover_title),
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontWeight = FontWeight.Bold,
                    ),
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = if (sourcesGold) {
                            verseGoldTextColor()
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    ),
                    onClick = onSourcesClick,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(VerseSpacing.xs))
                    Text(text = stringResource(MR.strings.verse_discover_sources))
                }
            }
            Spacer(modifier = Modifier.height(VerseSpacing.sm))
            // The bar is a floor, not a fixed height: the hint
            // wraps to a second line at large font scales
            // instead of ellipsizing, and the bar grows with it
            // (two body lines at the largest scale, never more).
            Surface(
                onClick = onSearchClick,
                shape = RoundedCornerShape(VerseRadius.card),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp),
            ) {
                Row(
                    modifier = Modifier.padding(
                        horizontal = VerseSpacing.lg,
                        vertical = VerseSpacing.sm,
                    ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp),
                    )
                    Text(
                        text = stringResource(MR.strings.verse_home_search_hint),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun DiscoverGrid(
    state: BrowseScreenModel.State,
    gridState: androidx.compose.foundation.lazy.grid.LazyGridState,
    onTypeFilterChange: (BrowseScreenModel.TypeFilter) -> Unit,
    onGenreSelect: (String?) -> Unit,
    onClearFilters: () -> Unit,
    onRefresh: () -> Unit,
    onRetryTrending: () -> Unit,
    onRetrySection: (BrowseScreenModel.DiscoverSource) -> Unit,
    onTrendingExpandedChange: (Boolean) -> Unit,
    onLoadMoreSources: () -> Unit,
    onAddSources: () -> Unit,
    onChangeTier: () -> Unit,
    onTrendingClick: (TrendingWork) -> Unit,
    onMangaClick: (BrowseScreenModel.SourceSection, Manga) -> Unit,
    onAnimeClick: (Anime) -> Unit,
    onSeeAllSource: (BrowseScreenModel.DiscoverSource) -> Unit,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(110.dp),
        state = gridState,
        contentPadding = PaddingValues(vertical = VerseSpacing.md),
        verticalArrangement = Arrangement.spacedBy(VerseSpacing.md),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }, key = "type-chips") {
            TypeChips(
                selected = state.typeFilter,
                onSelect = onTypeFilterChange,
            )
        }

        item(span = { GridItemSpan(maxLineSpan) }, key = "genre-chips") {
            GenreChips(
                genres = state.genres,
                selectedGenre = state.selectedGenre,
                onSelect = onGenreSelect,
            )
        }

        // The banner keys on extension sources: the always-
        // present local sources must not suppress it for a user
        // with nothing installed. While a diagnosis is pending
        // (warnings still landing) it waits rather than guess.
        // While it shows, its gold primary owns the screen state:
        // text actions below it (See all, Show more) go neutral.
        if (state.bannerShown) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "add-sources") {
                AddSourcesBanner(
                    hiddenByTier = state.sourcesHiddenByTier,
                    hiddenByLanguage = state.sourcesHiddenByLanguage,
                    sourcesTurnedOff = state.sourcesTurnedOff,
                    onAddSources = onAddSources,
                    onChangeTier = onChangeTier,
                )
            }
        }

        if (state.everythingFailed) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "offline-banner") {
                // Beside the add-sources banner the banner's
                // primary owns the state's gold, so the offline
                // retry goes neutral instead of adding a second.
                OfflineBanner(onRetry = onRefresh, goldRetry = !state.bannerShown)
            }
        }

        // Trending loaded but the chips filtered every title
        // out: the header stays and one plain line says why, so
        // trending never silently vanishes — least of all under
        // the add-sources banner, where the dead-end block that
        // would explain it is suppressed.
        val trendingFilteredOut = !state.isLoadingTrending &&
            !state.trendingError &&
            state.trending.isNotEmpty() &&
            state.filteredTrending.isEmpty()
        val showTrendingHeader = state.isLoadingTrending ||
            state.visibleTrending.isNotEmpty() ||
            state.trendingError ||
            state.trendingHiddenByTier ||
            trendingFilteredOut
        if (showTrendingHeader) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "trending-header") {
                SectionHeader(
                    title = stringResource(MR.strings.verse_discover_trending),
                    subtitle = state.selectedGenre?.let { genreLabel(it) },
                )
            }
        }

        when {
            state.isLoadingTrending -> {
                item(span = { GridItemSpan(maxLineSpan) }, key = "trending-loading") {
                    SkeletonGrid()
                }
            }

            state.visibleTrending.isNotEmpty() -> {
                item(span = { GridItemSpan(maxLineSpan) }, key = "trending-grid") {
                    TrendingGrid(
                        works = state.visibleTrending,
                        onWorkClick = onTrendingClick,
                    )
                }
                if (state.hasHiddenTrending) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "trending-expand") {
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center,
                        ) {
                            TextButton(
                                colors = ButtonDefaults.textButtonColors(
                                    contentColor = if (state.bannerShown) {
                                        // The add-sources banner owns
                                        // this state's gold primary.
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    } else {
                                        verseGoldTextColor()
                                    },
                                ),
                                onClick = { onTrendingExpandedChange(!state.trendingExpanded) },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text(
                                    text = stringResource(
                                        if (state.trendingExpanded) {
                                            MR.strings.verse_discover_show_less
                                        } else {
                                            MR.strings.verse_discover_see_all_trending
                                        },
                                    ),
                                )
                            }
                        }
                    }
                }
            }

            state.trendingError -> {
                item(span = { GridItemSpan(maxLineSpan) }, key = "trending-error") {
                    CompactErrorRow(
                        message = stringResource(MR.strings.verse_discover_trending_error),
                        onRetry = onRetryTrending,
                        modifier = Modifier.padding(horizontal = VerseSpacing.screen),
                    )
                }
            }

            state.trendingHiddenByTier -> {
                // The fetch succeeded; the content setting alone
                // emptied trending. The line names it with the
                // way back — unless the banner above already
                // offers that same Change-setting action, in
                // which case the line explains and the banner
                // owns the action.
                item(span = { GridItemSpan(maxLineSpan) }, key = "trending-tier-hidden") {
                    if (state.bannerShown && state.sourcesHiddenByTier) {
                        Text(
                            text = stringResource(
                                MR.strings.verse_discover_trending_tier_hidden,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = VerseSpacing.screen),
                        )
                    } else {
                        CompactEmptyRow(
                            message = stringResource(
                                MR.strings.verse_discover_trending_tier_hidden,
                            ),
                            actionLabel = stringResource(
                                MR.strings.verse_discover_change_content_setting,
                            ),
                            onAction = onChangeTier,
                            modifier = Modifier.padding(horizontal = VerseSpacing.screen),
                            // Tune: the action opens the content
                            // setting, matching every other
                            // Change-setting action app-wide.
                            actionIcon = Icons.Outlined.Tune,
                        )
                    }
                }
            }

            trendingFilteredOut -> {
                item(span = { GridItemSpan(maxLineSpan) }, key = "trending-filtered-out") {
                    Text(
                        text = if (state.selectedGenre != null) {
                            stringResource(
                                MR.strings.verse_discover_trending_no_genre,
                                genreLabel(state.selectedGenre),
                            )
                        } else {
                            stringResource(MR.strings.verse_discover_no_results)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = VerseSpacing.screen),
                    )
                }
            }
        }

        // Sources still landing (the registration pipeline has
        // not matched the catalogues yet): one skeleton row
        // holds their place and announces the wait, instead of
        // the screen sitting silent under a loaded trending
        // grid with nothing saying more is coming.
        if (!state.sourcesLoaded) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "sources-loading") {
                SkeletonRow(
                    showTitle = false,
                    announce = !state.isLoadingTrending,
                )
            }
        }

        // One polite "Loading…" announcement per loading
        // state: the trending grid announces while it loads;
        // otherwise the first loading section does, and every
        // later skeleton stays silent instead of stacking
        // duplicate announcements.
        val firstLoadingSectionKey = state.visibleSections
            .firstOrNull { it.status == BrowseScreenModel.SectionStatus.LOADING }
            ?.source?.key
        state.visibleSections.forEach { section ->
            item(
                span = { GridItemSpan(maxLineSpan) },
                key = "section-header-${section.source.key}",
            ) {
                SectionHeader(
                    title = section.source.name,
                    subtitle = sectionSubtitle(state, section),
                    actionLabel = stringResource(MR.strings.home_see_all),
                    onAction = { onSeeAllSource(section.source) },
                    // Under the add-sources banner the banner's
                    // gold primary owns the state, and beside
                    // the offline banner its gold retry does, so
                    // See all goes neutral like the trending
                    // expand and the top-bar Sources action do.
                    actionGold = !state.bannerShown && !state.everythingFailed,
                )
            }
            item(
                span = { GridItemSpan(maxLineSpan) },
                key = "section-body-${section.source.key}",
            ) {
                when (section.status) {
                    BrowseScreenModel.SectionStatus.LOADING -> SkeletonRow(
                        showTitle = false,
                        // The sources-loading row owns the
                        // announcement until sources land, so
                        // a section skeleton never announces
                        // over it.
                        announce = state.sourcesLoaded &&
                            !state.isLoadingTrending &&
                            section.source.key == firstLoadingSectionKey,
                    )

                    BrowseScreenModel.SectionStatus.ERROR -> CompactErrorRow(
                        message = stringResource(
                            MR.strings.verse_discover_source_load_error,
                            section.source.name,
                        ),
                        onRetry = { onRetrySection(section.source) },
                        modifier = Modifier.padding(horizontal = VerseSpacing.screen),
                    )

                    BrowseScreenModel.SectionStatus.RESULTS -> Column {
                        SourceCoverRow(
                            section = section,
                            typeFilter = state.typeFilter,
                            onMangaClick = { manga -> onMangaClick(section, manga) },
                            onAnimeClick = onAnimeClick,
                        )
                        if (section.refreshFailed) {
                            // The refresh failed but the covers
                            // above are still the section's: the
                            // failure is named inline with its
                            // retry, not by replacing the row.
                            Spacer(modifier = Modifier.height(VerseSpacing.sm))
                            CompactErrorRow(
                                message = stringResource(
                                    MR.strings.verse_discover_source_load_error,
                                    section.source.name,
                                ),
                                onRetry = { onRetrySection(section.source) },
                                modifier = Modifier.padding(
                                    horizontal = VerseSpacing.screen,
                                ),
                            )
                        }
                    }

                    BrowseScreenModel.SectionStatus.EMPTY -> CompactEmptyRow(
                        message = if (state.selectedGenre != null) {
                            stringResource(
                                MR.strings.verse_discover_no_genre_in_source,
                                genreLabel(state.selectedGenre),
                                section.source.name,
                            )
                        } else {
                            stringResource(MR.strings.verse_discover_section_empty)
                        },
                        actionLabel = stringResource(MR.strings.home_see_all),
                        onAction = { onSeeAllSource(section.source) },
                        modifier = Modifier.padding(horizontal = VerseSpacing.screen),
                    )
                }
            }
        }

        if (state.hasMoreSources) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "more-sources") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = VerseSpacing.lg),
                    contentAlignment = Alignment.Center,
                ) {
                    VerseSecondaryButton(
                        text = stringResource(MR.strings.verse_discover_more_sources),
                        onClick = onLoadMoreSources,
                    )
                }
            }
        }

        // One recovery action per state: the add-sources banner and
        // the offline banner already own their states, so the
        // dead-end block never adds a second gold primary beside
        // them, and the filters message only appears when filters
        // are actually active.
        if (state.deadEndShown) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "dead-end") {
                when {
                    state.hasActiveFilters -> EmptyState(
                        message = stringResource(MR.strings.verse_discover_no_results),
                        actionLabel = stringResource(MR.strings.browse_clear_filters),
                        onAction = onClearFilters,
                    )

                    state.trendingError || state.hasSectionError -> ErrorState(
                        message = stringResource(MR.strings.verse_discover_nothing_loaded),
                        onRetry = onRefresh,
                    )

                    state.hasSources -> EmptyState(
                        message = stringResource(MR.strings.verse_discover_section_empty),
                        actionLabel = stringResource(MR.strings.action_retry),
                        onAction = onRefresh,
                    )

                    else -> Unit
                }
            }
        }
    }
}

/**
 * Section subtitle: the row's type when it is only a language proxy
 * (so the badge lives here, not on every cover), then the active
 * genre or "Popular", then the source language.
 */
@Composable
private fun sectionSubtitle(
    state: BrowseScreenModel.State,
    section: BrowseScreenModel.SourceSection,
): String {
    val parts = mutableListOf<String>()
    if (section.source.isAnime) {
        parts += workTypeLabel(WorkType.ANIME)
    } else if (section.contentType == null) {
        parts += workTypeLabel(section.source.proxyType)
    }
    parts += if (state.selectedGenre != null) {
        genreLabel(state.selectedGenre)
    } else {
        stringResource(MR.strings.browse_listing_popular)
    }
    parts += LocaleHelper.getLocalizedDisplayName(section.source.lang)
    return parts.joinToString(" · ")
}

@Composable
private fun TrendingGrid(
    works: List<TrendingWork>,
    onWorkClick: (TrendingWork) -> Unit,
) {
    // No alpha dimming anywhere: cover titles keep full contrast
    // in both themes, and the add-sources banner above already
    // explains itself when no source is installed.
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = VerseSpacing.screen),
    ) {
        // Adaptive columns at the same ~110dp cover width as the
        // catalogue grids, instead of a fixed three.
        val columns = maxOf(3, (maxWidth / 110.dp).toInt())
        Column(verticalArrangement = Arrangement.spacedBy(VerseSpacing.lg)) {
            works.chunked(columns).forEach { rowWorks ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(VerseSpacing.coverGap),
                ) {
                    rowWorks.forEach { work ->
                        CoverCard(
                            coverData = work.coverUrl,
                            title = work.title,
                            onClick = { onWorkClick(work) },
                            modifier = Modifier.weight(1f),
                            badge = workTypeLabel(work.type),
                            rating = formatVerseRating(work.averageScore),
                            subtitle = work.year?.toString(),
                            width = null,
                        )
                    }
                    // Short last rows keep their shape with
                    // invisible spacers — never shimmering cells
                    // that pretend more covers are loading.
                    repeat(columns - rowWorks.size) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun TypeChips(
    selected: BrowseScreenModel.TypeFilter,
    onSelect: (BrowseScreenModel.TypeFilter) -> Unit,
) {
    val chips = listOf(
        BrowseScreenModel.TypeFilter.ALL to MR.strings.library_filter_all,
        BrowseScreenModel.TypeFilter.ANIME to MR.strings.work_type_anime,
        BrowseScreenModel.TypeFilter.MANGA to MR.strings.work_type_manga,
        BrowseScreenModel.TypeFilter.MANHWA to MR.strings.work_type_manhwa,
    )
    val listState = rememberLazyListState()
    LaunchedEffect(selected) {
        val index = chips.indexOfFirst { it.first == selected }
        if (index >= 0) listState.animateScrollToItem(index)
    }
    LazyRow(
        state = listState,
        contentPadding = PaddingValues(horizontal = VerseSpacing.screen),
        horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
    ) {
        items(chips, key = { it.first.name }) { (filter, labelRes) ->
            VerseFilterChip(
                label = stringResource(labelRes),
                selected = selected == filter,
                onClick = { onSelect(filter) },
            )
        }
    }
}

/**
 * Genre row: "All genres", the first genres of the standard set,
 * the selected genre (always kept in view), and a "More genres"
 * chip opening the full set in a sheet — never an 18-chip wall.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GenreChips(
    genres: List<String>,
    selectedGenre: String?,
    onSelect: (String?) -> Unit,
) {
    var showAllGenres by rememberSaveable { mutableStateOf(false) }
    // Membership is by genre key, the same rule the
    // catalogue rows use: a selected genre already carried
    // under another spelling never adds a second chip.
    val selectedKey = selectedGenre?.let { VerseGenres.genreKey(it) }
    val visibleGenres = buildList {
        addAll(genres.take(VISIBLE_GENRE_CHIPS))
        if (selectedGenre != null &&
            none { VerseGenres.genreKey(it) == selectedKey }
        ) {
            add(selectedGenre)
        }
    }
    val listState = rememberLazyListState()
    LaunchedEffect(selectedGenre) {
        // A selected genre absent from the row (stale
        // claim) leaves the scroll where it is instead of
        // jumping to the All chip as if it were picked.
        val index = if (selectedKey == null) {
            0
        } else {
            visibleGenres.indexOfFirst {
                VerseGenres.genreKey(it) == selectedKey
            }.takeIf { it >= 0 }?.plus(1)
        }
        if (index != null) listState.animateScrollToItem(index)
    }
    LazyRow(
        state = listState,
        contentPadding = PaddingValues(horizontal = VerseSpacing.screen),
        horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
    ) {
        // Sentinel keys live in their own namespace, apart
        // from the genre option keys.
        item(key = "genre-sentinel-all") {
            VerseFilterChip(
                label = stringResource(MR.strings.browse_genre_all),
                selected = selectedGenre == null,
                onClick = { onSelect(null) },
            )
        }
        items(visibleGenres, key = { "genre-option-$it" }) { genre ->
            val isSelected = selectedKey != null &&
                VerseGenres.genreKey(genre) == selectedKey
            VerseFilterChip(
                label = genreLabel(genre),
                selected = isSelected,
                onClick = { onSelect(if (isSelected) null else genre) },
            )
        }
        item(key = "genre-sentinel-more") {
            VerseFilterChip(
                label = stringResource(MR.strings.verse_discover_more_genres),
                selected = false,
                onClick = { showAllGenres = true },
            )
        }
    }
    if (showAllGenres) {
        GenreSheet(
            genres = genres,
            selectedGenre = selectedGenre,
            onSelect = { genre ->
                onSelect(genre)
                showAllGenres = false
            },
            onDismiss = { showAllGenres = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun GenreSheet(
    genres: List<String>,
    selectedGenre: String?,
    onSelect: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = VerseSpacing.screen)
                .padding(bottom = VerseSpacing.xl),
        ) {
            Text(
                text = stringResource(MR.strings.verse_discover_genres),
                style = MaterialTheme.typography.titleLarge,
            )
            Spacer(modifier = Modifier.height(VerseSpacing.md))
            // The full genre set scrolls: every chip stays
            // reachable however many genres there are.
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
                ) {
                    VerseFilterChip(
                        label = stringResource(MR.strings.browse_genre_all),
                        selected = selectedGenre == null,
                        onClick = { onSelect(null) },
                    )
                    genres.forEach { genre ->
                        val isSelected = selectedGenre != null &&
                            VerseGenres.genreKey(genre) ==
                            VerseGenres.genreKey(selectedGenre)
                        VerseFilterChip(
                            label = genreLabel(genre),
                            selected = isSelected,
                            onClick = { onSelect(if (isSelected) null else genre) },
                        )
                    }
                }
            }
        }
    }
}

private const val VISIBLE_GENRE_CHIPS = 5

@Composable
private fun AddSourcesBanner(
    hiddenByTier: Boolean,
    hiddenByLanguage: Boolean,
    sourcesTurnedOff: Boolean,
    onAddSources: () -> Unit,
    onChangeTier: () -> Unit,
) {
    // The banner names the real blocker: sources hidden by the
    // content setting get the setting's own dialog (the Sources
    // room hides them too, so sending the user there would
    // loop); language-hidden and turned-off sources go to the
    // Sources room, where those switches live.
    val messageRes = when {
        hiddenByTier -> MR.strings.verse_discover_sources_tier_hidden
        hiddenByLanguage -> MR.strings.verse_discover_sources_language_hidden
        sourcesTurnedOff -> MR.strings.verse_discover_sources_off
        else -> MR.strings.verse_discover_no_sources
    }
    Surface(
        shape = RoundedCornerShape(VerseRadius.card),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = VerseSpacing.screen),
    ) {
        Column(
            modifier = Modifier.padding(VerseSpacing.lg),
        ) {
            Text(
                text = stringResource(messageRes),
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(VerseSpacing.sm))
            if (hiddenByTier) {
                VersePrimaryButton(
                    text = stringResource(MR.strings.verse_discover_change_content_setting),
                    onClick = onChangeTier,
                    // Tune: the action opens the content setting,
                    // matching the tier-hidden states app-wide.
                    icon = Icons.Outlined.Tune,
                )
            } else {
                VersePrimaryButton(
                    text = stringResource(
                        if (sourcesTurnedOff || hiddenByLanguage) {
                            MR.strings.verse_discover_open_sources
                        } else {
                            MR.strings.home_empty_add_sources
                        },
                    ),
                    onClick = onAddSources,
                    icon = Icons.Filled.Add,
                )
            }
        }
    }
}

/**
 * Offline recovery line. Its retry is gold only while it is the
 * state's one recovery action; beside the add-sources banner
 * ([goldRetry] false) it goes neutral so the banner's primary
 * stays the single gold.
 */
@Composable
private fun OfflineBanner(onRetry: () -> Unit, goldRetry: Boolean = true) {
    Surface(
        shape = RoundedCornerShape(VerseRadius.card),
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = VerseSpacing.screen),
    ) {
        Row(
            modifier = Modifier.padding(
                start = VerseSpacing.lg,
                end = VerseSpacing.sm,
                top = VerseSpacing.sm,
                bottom = VerseSpacing.sm,
            ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(MR.strings.verse_discover_offline_banner),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                colors = ButtonDefaults.textButtonColors(
                    contentColor = if (goldRetry) {
                        verseGoldTextColor()
                    } else {
                        MaterialTheme.colorScheme.onErrorContainer
                    },
                ),
                onClick = onRetry,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(text = stringResource(MR.strings.action_retry))
            }
        }
    }
}

@Composable
private fun SourceCoverRow(
    section: BrowseScreenModel.SourceSection,
    typeFilter: BrowseScreenModel.TypeFilter,
    onMangaClick: (Manga) -> Unit,
    onAnimeClick: (Anime) -> Unit,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = VerseSpacing.screen),
        horizontalArrangement = Arrangement.spacedBy(VerseSpacing.coverGap),
    ) {
        if (section.source.isAnime) {
            items(section.animeItems, key = { "anime-${it.id}" }) { anime ->
                CoverCard(
                    coverData = anime.asAnimeCover(),
                    title = anime.title,
                    onClick = { onAnimeClick(anime) },
                    // A format tag ("Movie") never fills the
                    // genre slot; the type is already named.
                    subtitle = localizedGenreLabel(VerseGenres.subtitleGenre(anime.genre)),
                )
            }
        } else {
            items(
                section.visibleMangaItems(typeFilter),
                key = { "manga-${it.id}" },
            ) { manga ->
                val classified = section.mangaTypeOf(manga)
                CoverCard(
                    coverData = manga.asMangaCover(),
                    title = manga.title,
                    onClick = { onMangaClick(manga) },
                    // Only content-derived types badge the cover; a
                    // language-proxy type is named once in the row
                    // header instead of stamped on every cover.
                    badge = if (classified.contentDerived) {
                        workTypeLabel(classified.type)
                    } else {
                        null
                    },
                    // A format tag ("Manhwa") is the badge's
                    // job; the subtitle names a genre or is empty.
                    subtitle = localizedGenreLabel(VerseGenres.subtitleGenre(manga.genre)),
                )
            }
        }
    }
}
