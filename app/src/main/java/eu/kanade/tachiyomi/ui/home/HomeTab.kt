package eu.kanade.tachiyomi.ui.home

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import cafe.adriel.voyager.navigator.tab.LocalTabNavigator
import cafe.adriel.voyager.navigator.tab.TabOptions
import coil3.compose.AsyncImage
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.presentation.entries.components.ItemCover
import eu.kanade.presentation.more.settings.screen.SettingsBrowseScreen
import eu.kanade.presentation.more.settings.screen.browse.CommunityStoresDialog
import eu.kanade.presentation.more.settings.screen.browse.CommunityStoresScreen
import eu.kanade.presentation.more.settings.screen.browse.CommunityStoresScreenModel
import eu.kanade.presentation.more.settings.screen.browse.CommunityStoresState
import eu.kanade.presentation.more.settings.screen.browse.components.community.CommunityStoresEnableAllDialog
import eu.kanade.presentation.more.settings.screen.browse.components.community.CommunityStoresSummaryDialog
import eu.kanade.presentation.util.Tab
import eu.kanade.tachiyomi.ui.browse.anime.source.browse.BrowseAnimeSourceScreen
import eu.kanade.tachiyomi.ui.browse.manga.source.browse.BrowseMangaSourceScreen
import eu.kanade.tachiyomi.ui.browse.unified.UnifiedSearchScreen
import eu.kanade.tachiyomi.ui.entries.anime.AnimeScreen
import eu.kanade.tachiyomi.ui.entries.manga.MangaScreen
import eu.kanade.tachiyomi.ui.library.unified.TypeBadge
import eu.kanade.tachiyomi.ui.library.unified.UnifiedLibraryTab
import eu.kanade.tachiyomi.ui.library.unified.VerseLibraryCard
import eu.kanade.tachiyomi.ui.main.MainActivity
import eu.kanade.tachiyomi.ui.more.MoreTab
import eu.kanade.tachiyomi.ui.reader.ReaderActivity
import eu.kanade.tachiyomi.ui.updates.UpdatesTab
import eu.kanade.tachiyomi.ui.work.WorkDetailsScreen
import kotlinx.coroutines.launch
import mihon.domain.communitystore.model.CommunityStore
import mihon.domain.extension.manga.model.MangaContentTier
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.domain.entries.anime.model.asAnimeCover
import tachiyomi.domain.entries.manga.model.asMangaCover
import tachiyomi.domain.home.HomeSectionLogic
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.library.unified.UnifiedLibraryLogic
import tachiyomi.domain.work.model.TrendingWork
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.collectAsState
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * Verse Home: a discover surface over the user's own library and sources.
 * Verse hosts nothing — trending rows are AniList metadata, popular rows
 * are labeled with the user's source that provided them, and every tap
 * resumes the library or searches the user's sources.
 */
data object HomeTab : Tab {

    override val options: TabOptions
        @Composable
        get() = TabOptions(
            index = 0u,
            title = stringResource(MR.strings.label_home),
            icon = androidx.compose.ui.graphics.vector.rememberVectorPainter(
                Icons.Outlined.Explore,
            ),
        )

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val tabNavigator = LocalTabNavigator.current
        val context = LocalContext.current
        val scope = rememberCoroutineScope()

        val screenModel = rememberScreenModel { HomeScreenModel() }
        val state by screenModel.state.collectAsState()

        val storesModel = rememberScreenModel { CommunityStoresScreenModel() }
        val storesState by storesModel.state.collectAsState()
        val noStoresEnabled = (storesState as? CommunityStoresState.Success)
            ?.enabledIds?.isEmpty() == true

        var showCustomizeDialog by remember { mutableStateOf(false) }
        var showTierDialog by remember { mutableStateOf(false) }

        val libraryPreferences = remember { Injekt.get<LibraryPreferences>() }
        val mangaUpdates by libraryPreferences.newMangaUpdatesCount().collectAsState()
        val animeUpdates by libraryPreferences.newAnimeUpdatesCount().collectAsState()
        val updatesCount = mangaUpdates + animeUpdates

        val openEntry: (UnifiedLibraryLogic.Entry) -> Unit = { entry ->
            if (entry.isAnime) {
                navigator.push(AnimeScreen(entry.anime!!.anime.id))
            } else {
                navigator.push(MangaScreen(entry.manga!!.manga.id))
            }
        }

        val continueEntry: (UnifiedLibraryLogic.Entry) -> Unit = { entry ->
            scope.launchIO {
                if (entry.isAnime) {
                    val episode = screenModel.getNextUnseenEpisode(entry.anime!!.anime)
                    if (episode != null) {
                        val playerPreferences: eu.kanade.tachiyomi.ui.player.settings.PlayerPreferences by
                            uy.kohesive.injekt.injectLazy()
                        MainActivity.startPlayerActivity(
                            context,
                            episode.animeId,
                            episode.id,
                            playerPreferences.alwaysUseExternalPlayer().get(),
                        )
                    }
                } else {
                    val chapter = screenModel.getNextUnreadChapter(entry.manga!!.manga)
                    if (chapter != null) {
                        context.startActivity(
                            ReaderActivity.newIntent(context, chapter.mangaId, chapter.id),
                        )
                    }
                }
            }
        }

        val openWork: (TrendingWork) -> Unit = { work ->
            navigator.push(
                WorkDetailsScreen(
                    anilistId = work.anilistId,
                    title = work.title,
                    type = work.type,
                    coverUrl = work.coverUrl,
                    year = work.year,
                    averageScore = work.averageScore,
                    titleVariants = work.titleVariants,
                ),
            )
        }

        val findWorkInSources: (TrendingWork) -> Unit = { work ->
            navigator.push(
                UnifiedSearchScreen(
                    initialQuery = work.title,
                    highlightTitles = work.titleVariants,
                    autoOpenSingleExact = true,
                ),
            )
        }

        Scaffold(
            topBar = {
                HomeTopBar(
                    updatesCount = updatesCount,
                    onSearchClick = { navigator.push(UnifiedSearchScreen()) },
                    onUpdatesClick = { navigator.push(UpdatesTab) },
                    onProfileClick = { tabNavigator.current = MoreTab },
                )
            },
        ) { paddingValues ->
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
                contentPadding = PaddingValues(bottom = MaterialTheme.padding.large),
            ) {
                item(key = "chips") {
                    HomeChipsRow(
                        formatFilter = state.formatFilter,
                        onFormatFilterChange = screenModel::setFormatFilter,
                        onTierClick = { showTierDialog = true },
                    )
                }

                if (noStoresEnabled) {
                    item(key = "setup") {
                        SetupSourcesCard(
                            onEnableAllManga = {
                                storesModel.showEnableAllDialog(CommunityStore.Side.MANGA)
                            },
                            onEnableAllAnime = {
                                storesModel.showEnableAllDialog(CommunityStore.Side.ANIME)
                            },
                            onChooseStores = { navigator.push(CommunityStoresScreen()) },
                        )
                    }
                }

                if (state.isLoading && !state.hasAnyContent) {
                    item(key = "skeleton") {
                        HomeSkeleton()
                    }
                } else if (!state.hasAnyContent) {
                    item(key = "empty") {
                        HomeEmptyState(
                            onBrowse = {
                                scope.launch { HomeScreen.openTab(HomeScreen.Tab.Browse()) }
                            },
                            onAddSources = { navigator.push(CommunityStoresScreen()) },
                        )
                    }
                } else {
                    state.hero?.let { hero ->
                        item(key = "hero") {
                            HomeHero(
                                hero = hero,
                                onContinue = { entry -> continueEntry(entry) },
                                onOpenEntry = openEntry,
                                onReadWork = findWorkInSources,
                                onDetailsWork = openWork,
                            )
                        }
                    }

                    state.visibleSections.forEach { section ->
                        when (section) {
                            HomeSectionLogic.SectionId.CONTINUE -> {
                                item(key = "continue") {
                                    SectionHeader(
                                        title = stringResource(MR.strings.home_continue_title),
                                        onSeeAll = { tabNavigator.current = UnifiedLibraryTab },
                                    )
                                    LazyRow(
                                        contentPadding = PaddingValues(
                                            horizontal = MaterialTheme.padding.medium,
                                        ),
                                        horizontalArrangement = Arrangement.spacedBy(
                                            MaterialTheme.padding.small,
                                        ),
                                    ) {
                                        items(state.continueEntries, key = { it.key }) { entry ->
                                            Box(modifier = Modifier.width(120.dp)) {
                                                VerseLibraryCard(
                                                    entry = entry,
                                                    isSelected = false,
                                                    onClick = { openEntry(entry) },
                                                    onContinueClick = { continueEntry(entry) },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            HomeSectionLogic.SectionId.NEW_CHAPTERS -> {
                                item(key = "new-chapters") {
                                    SectionHeader(
                                        title = stringResource(MR.strings.home_new_chapters_title),
                                        subtitle = stringResource(
                                            MR.strings.home_new_chapters_subtitle,
                                        ),
                                        onSeeAll = { navigator.push(UpdatesTab) },
                                    )
                                    LazyRow(
                                        contentPadding = PaddingValues(
                                            horizontal = MaterialTheme.padding.medium,
                                        ),
                                        horizontalArrangement = Arrangement.spacedBy(
                                            MaterialTheme.padding.small,
                                        ),
                                    ) {
                                        items(state.newChapters, key = { it.key }) { entry ->
                                            Box(modifier = Modifier.width(120.dp)) {
                                                VerseLibraryCard(
                                                    entry = entry,
                                                    isSelected = false,
                                                    onClick = { openEntry(entry) },
                                                    onContinueClick = { continueEntry(entry) },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            HomeSectionLogic.SectionId.TOP_TEN -> {
                                item(key = "top-ten") {
                                    SectionHeader(
                                        title = stringResource(MR.strings.home_top_ten_title),
                                        subtitle = stringResource(MR.strings.home_trending_source_note),
                                    )
                                    LazyRow(
                                        contentPadding = PaddingValues(
                                            horizontal = MaterialTheme.padding.medium,
                                        ),
                                        horizontalArrangement = Arrangement.spacedBy(
                                            MaterialTheme.padding.small,
                                        ),
                                    ) {
                                        itemsIndexed(
                                            state.filteredTrending.take(10),
                                            key = { _, work -> "top-${work.anilistId}" },
                                        ) { index, work ->
                                            TopTenCard(
                                                rank = index + 1,
                                                work = work,
                                                onClick = { openWork(work) },
                                            )
                                        }
                                    }
                                }
                            }
                            HomeSectionLogic.SectionId.TRENDING -> {
                                item(key = "trending") {
                                    SectionHeader(
                                        title = stringResource(MR.strings.home_trending_title),
                                        subtitle = stringResource(MR.strings.home_trending_source_note),
                                    )
                                    LazyRow(
                                        contentPadding = PaddingValues(
                                            horizontal = MaterialTheme.padding.medium,
                                        ),
                                        horizontalArrangement = Arrangement.spacedBy(
                                            MaterialTheme.padding.small,
                                        ),
                                    ) {
                                        items(
                                            state.filteredTrending.drop(10),
                                            key = { "trend-${it.anilistId}" },
                                        ) { work ->
                                            TrendingCard(
                                                work = work,
                                                onClick = { openWork(work) },
                                            )
                                        }
                                    }
                                }
                            }
                            HomeSectionLogic.SectionId.BECAUSE -> {
                                state.becauseRows.forEach { row ->
                                    item(key = "because-${row.seedTitle}") {
                                        SectionHeader(
                                            title = stringResource(
                                                MR.strings.home_because_title,
                                                row.seedTitle,
                                            ),
                                            subtitle = stringResource(
                                                MR.strings.home_because_subtitle,
                                            ),
                                        )
                                        LazyRow(
                                            contentPadding = PaddingValues(
                                                horizontal = MaterialTheme.padding.medium,
                                            ),
                                            horizontalArrangement = Arrangement.spacedBy(
                                                MaterialTheme.padding.small,
                                            ),
                                        ) {
                                            items(
                                                row.works,
                                                key = { "because-${row.seedTitle}-${it.anilistId}" },
                                            ) { work ->
                                                TrendingCard(
                                                    work = work,
                                                    onClick = { openWork(work) },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            HomeSectionLogic.SectionId.POPULAR -> {
                                state.filteredPopularRows.forEach { row ->
                                    item(key = "popular-${row.sourceId}") {
                                        SectionHeader(
                                            title = stringResource(
                                                MR.strings.home_popular_on_source,
                                                row.sourceName,
                                            ),
                                            subtitle = stringResource(
                                                MR.strings.home_popular_source_note,
                                            ),
                                            onSeeAll = {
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
                                        )
                                        LazyRow(
                                            contentPadding = PaddingValues(
                                                horizontal = MaterialTheme.padding.medium,
                                            ),
                                            horizontalArrangement = Arrangement.spacedBy(
                                                MaterialTheme.padding.small,
                                            ),
                                        ) {
                                            if (row.isAnime) {
                                                items(row.animeEntries, key = { "a-${it.id}" }) { anime ->
                                                    PopularCard(
                                                        title = anime.title,
                                                        coverData = anime.asAnimeCover(),
                                                        type = row.type,
                                                        onClick = {
                                                            navigator.push(AnimeScreen(anime.id))
                                                        },
                                                    )
                                                }
                                            } else {
                                                items(row.mangaEntries, key = { "m-${it.id}" }) { manga ->
                                                    PopularCard(
                                                        title = manga.title,
                                                        coverData = manga.asMangaCover(),
                                                        type = row.type,
                                                        onClick = {
                                                            navigator.push(MangaScreen(manga.id))
                                                        },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item(key = "footer") {
                        Column(
                            modifier = Modifier.padding(MaterialTheme.padding.medium),
                            verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                        ) {
                            OutlinedButton(
                                onClick = {
                                    scope.launch { HomeScreen.openTab(HomeScreen.Tab.Browse()) }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(text = stringResource(MR.strings.home_browse_all))
                            }
                            TextButton(
                                onClick = { showCustomizeDialog = true },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(text = stringResource(MR.strings.home_customize))
                            }
                        }
                    }
                }
            }
        }

        val successState = storesState as? CommunityStoresState.Success
        when (val dialog = successState?.dialog) {
            is CommunityStoresDialog.ConfirmEnableAll -> {
                CommunityStoresEnableAllDialog(
                    side = dialog.side,
                    onDismissRequest = storesModel::dismissDialog,
                    onConfirm = storesModel::confirmEnableAll,
                )
            }
            is CommunityStoresDialog.Summary -> {
                CommunityStoresSummaryDialog(
                    outcomes = dialog.outcomes,
                    onDismissRequest = storesModel::dismissDialog,
                )
            }
            null -> Unit
        }

        if (showCustomizeDialog) {
            CustomizeHomeDialog(
                hiddenSections = state.hiddenSections,
                pinnedSections = state.pinnedSections,
                onToggleHidden = screenModel::toggleSectionHidden,
                onTogglePinned = screenModel::toggleSectionPinned,
                onDismiss = { showCustomizeDialog = false },
            )
        }

        if (showTierDialog) {
            ContentTierDialog(
                onOpenSettings = {
                    showTierDialog = false
                    navigator.push(SettingsBrowseScreen)
                },
                onDismiss = { showTierDialog = false },
            )
        }
    }
}

@Composable
private fun HomeTopBar(
    updatesCount: Int,
    onSearchClick: () -> Unit,
    onUpdatesClick: () -> Unit,
    onProfileClick: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.background) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = MaterialTheme.padding.medium,
                    vertical = MaterialTheme.padding.small,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
        ) {
            Text(
                text = stringResource(MR.strings.app_name),
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.primary,
            )
            Surface(
                onClick = onSearchClick,
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.weight(1f),
            ) {
                Row(
                    modifier = Modifier.padding(
                        horizontal = MaterialTheme.padding.medium,
                        vertical = 10.dp,
                    ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = stringResource(MR.strings.home_search_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(onClick = onUpdatesClick) {
                BadgedBox(
                    badge = {
                        if (updatesCount > 0) {
                            Badge {
                                Text(
                                    text = if (updatesCount > 9) "9+" else updatesCount.toString(),
                                )
                            }
                        }
                    },
                ) {
                    Icon(
                        imageVector = Icons.Filled.Notifications,
                        contentDescription = stringResource(MR.strings.label_recent_updates),
                    )
                }
            }
            IconButton(onClick = onProfileClick) {
                Icon(
                    imageVector = Icons.Filled.AccountCircle,
                    contentDescription = stringResource(MR.strings.label_more),
                )
            }
        }
    }
}

@Composable
private fun HomeChipsRow(
    formatFilter: HomeSectionLogic.FormatFilter,
    onFormatFilterChange: (HomeSectionLogic.FormatFilter) -> Unit,
    onTierClick: () -> Unit,
) {
    val sourcePreferences = remember { Injekt.get<SourcePreferences>() }
    val tier by sourcePreferences.mangaContentTierChanges().collectAsState(
        initial = sourcePreferences.mangaContentTier(),
    )
    LazyRow(
        contentPadding = PaddingValues(
            horizontal = MaterialTheme.padding.medium,
            vertical = MaterialTheme.padding.small,
        ),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
    ) {
        item {
            FilterChip(
                selected = formatFilter == HomeSectionLogic.FormatFilter.ALL,
                onClick = { onFormatFilterChange(HomeSectionLogic.FormatFilter.ALL) },
                label = { Text(text = stringResource(MR.strings.library_filter_all)) },
            )
        }
        item {
            FilterChip(
                selected = formatFilter == HomeSectionLogic.FormatFilter.MANGA,
                onClick = { onFormatFilterChange(HomeSectionLogic.FormatFilter.MANGA) },
                label = { Text(text = stringResource(MR.strings.work_type_manga)) },
            )
        }
        item {
            FilterChip(
                selected = formatFilter == HomeSectionLogic.FormatFilter.MANHWA,
                onClick = { onFormatFilterChange(HomeSectionLogic.FormatFilter.MANHWA) },
                label = { Text(text = stringResource(MR.strings.work_type_manhwa)) },
            )
        }
        item {
            FilterChip(
                selected = formatFilter == HomeSectionLogic.FormatFilter.MANHUA,
                onClick = { onFormatFilterChange(HomeSectionLogic.FormatFilter.MANHUA) },
                label = { Text(text = stringResource(MR.strings.work_type_manhua)) },
            )
        }
        item {
            FilterChip(
                selected = formatFilter == HomeSectionLogic.FormatFilter.ANIME,
                onClick = { onFormatFilterChange(HomeSectionLogic.FormatFilter.ANIME) },
                label = { Text(text = stringResource(MR.strings.work_type_anime)) },
            )
        }
        item {
            FilterChip(
                selected = true,
                onClick = onTierClick,
                label = {
                    Text(
                        text = stringResource(
                            MR.strings.home_tier_chip,
                            tierLabel(tier),
                        ),
                    )
                },
            )
        }
    }
}

@Composable
private fun tierLabel(tier: MangaContentTier): String = when (tier) {
    MangaContentTier.SAFE_ONLY -> stringResource(MR.strings.pref_manga_content_tier_safe_only)
    MangaContentTier.SAFE_AND_MIXED -> stringResource(MR.strings.pref_manga_content_tier_safe_mixed)
    MangaContentTier.ALL -> stringResource(MR.strings.pref_manga_content_tier_all)
}

@Composable
private fun SetupSourcesCard(
    onEnableAllManga: () -> Unit,
    onEnableAllAnime: () -> Unit,
    onChooseStores: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MaterialTheme.padding.medium, vertical = MaterialTheme.padding.small),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
        ),
    ) {
        Column(
            modifier = Modifier.padding(MaterialTheme.padding.medium),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
        ) {
            Text(
                text = stringResource(MR.strings.home_setup_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Text(
                text = stringResource(MR.strings.home_setup_message),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Button(
                onClick = onEnableAllManga,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(text = stringResource(MR.strings.home_setup_enable_manga))
            }
            Button(
                onClick = onEnableAllAnime,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(text = stringResource(MR.strings.home_setup_enable_anime))
            }
            TextButton(
                onClick = onChooseStores,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(text = stringResource(MR.strings.home_setup_choose))
            }
        }
    }
}

@Composable
private fun HomeHero(
    hero: HomeSectionLogic.Hero,
    onContinue: (UnifiedLibraryLogic.Entry) -> Unit,
    onOpenEntry: (UnifiedLibraryLogic.Entry) -> Unit,
    onReadWork: (TrendingWork) -> Unit,
    onDetailsWork: (TrendingWork) -> Unit,
) {
    when (hero) {
        is HomeSectionLogic.Hero.Continue -> {
            val entry = hero.entry
            HeroScaffold(
                coverData = if (entry.isAnime) {
                    entry.anime!!.anime.asAnimeCover()
                } else {
                    entry.manga!!.manga.asMangaCover()
                },
                title = entry.title,
                type = entry.type,
                metaText = stringResource(
                    MR.strings.library_progress_count,
                    entry.readCount,
                    entry.totalCount,
                ),
                progress = entry.progress,
                primaryLabel = stringResource(MR.strings.home_hero_continue),
                onPrimary = { onContinue(entry) },
                secondaryLabel = stringResource(MR.strings.home_hero_details),
                onSecondary = { onOpenEntry(entry) },
            )
        }
        is HomeSectionLogic.Hero.Trending -> {
            val work = hero.work
            HeroScaffold(
                coverData = work.coverUrl,
                title = work.title,
                type = work.type,
                metaText = buildString {
                    work.year?.let { append(it) }
                    work.averageScore?.let {
                        if (isNotEmpty()) append(" · ")
                        append("★ $it%")
                    }
                },
                progress = 0f,
                primaryLabel = stringResource(MR.strings.home_hero_read),
                onPrimary = { onReadWork(work) },
                secondaryLabel = stringResource(MR.strings.home_hero_details),
                onSecondary = { onDetailsWork(work) },
            )
        }
    }
}

@Composable
private fun HeroScaffold(
    coverData: Any?,
    title: String,
    type: tachiyomi.domain.work.model.WorkType,
    metaText: String,
    progress: Float,
    primaryLabel: String,
    onPrimary: () -> Unit,
    secondaryLabel: String,
    onSecondary: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MaterialTheme.padding.medium, vertical = MaterialTheme.padding.small)
            .heightIn(max = 420.dp)
            .aspectRatio(16f / 11f)
            .clip(RoundedCornerShape(16.dp)),
    ) {
        AsyncImage(
            model = coverData,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f)),
                    ),
                ),
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(MaterialTheme.padding.medium),
        ) {
            TypeBadge(type = type)
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (metaText.isNotEmpty()) {
                Text(
                    text = metaText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            if (progress > 0f) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = MaterialTheme.padding.small)
                        .height(4.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = Color.White.copy(alpha = 0.3f),
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                modifier = Modifier.padding(top = MaterialTheme.padding.medium),
            ) {
                Button(onClick = onPrimary) {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = primaryLabel,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
                OutlinedButton(onClick = onSecondary) {
                    Icon(
                        imageVector = Icons.Outlined.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = Color.White,
                    )
                    Text(
                        text = secondaryLabel,
                        color = Color.White,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(
    title: String,
    subtitle: String? = null,
    onSeeAll: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = MaterialTheme.padding.medium,
                end = MaterialTheme.padding.medium,
                top = MaterialTheme.padding.medium,
                bottom = MaterialTheme.padding.small,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (onSeeAll != null) {
            TextButton(onClick = onSeeAll) {
                Text(text = stringResource(MR.strings.home_see_all))
            }
        }
    }
}

@Composable
private fun TrendingCard(
    work: TrendingWork,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(120.dp)
            .clickable(onClick = onClick),
    ) {
        Box {
            AsyncImage(
                model = work.coverUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(2f / 3f)
                    .clip(RoundedCornerShape(12.dp)),
            )
            TypeBadge(
                type = work.type,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp),
            )
        }
        Text(
            text = work.title,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            work.averageScore?.let { score ->
                Icon(
                    imageVector = Icons.Filled.Star,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = "$score%",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            work.year?.let { year ->
                Text(
                    text = year.toString(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun TopTenCard(
    rank: Int,
    work: TrendingWork,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier.clickable(onClick = onClick),
        verticalAlignment = Alignment.Bottom,
    ) {
        Text(
            text = rank.toString(),
            fontSize = 92.sp,
            fontWeight = FontWeight.Black,
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
            modifier = Modifier.padding(end = 2.dp),
        )
        Column(modifier = Modifier.width(104.dp)) {
            Box {
                AsyncImage(
                    model = work.coverUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(2f / 3f)
                        .clip(RoundedCornerShape(12.dp)),
                )
                TypeBadge(
                    type = work.type,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp),
                )
            }
            Text(
                text = work.title,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

@Composable
private fun PopularCard(
    title: String,
    coverData: Any?,
    type: tachiyomi.domain.work.model.WorkType,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(120.dp)
            .clickable(onClick = onClick),
    ) {
        Box {
            ItemCover.Book(
                data = coverData,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            )
            TypeBadge(
                type = type,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp),
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

@Composable
private fun HomeSkeleton() {
    val transition = rememberInfiniteTransition(label = "skeleton")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.7f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "skeletonAlpha",
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(MaterialTheme.padding.medium)
            .alpha(alpha),
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.medium),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 11f)
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        )
        repeat(2) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
            ) {
                repeat(3) {
                    Box(
                        modifier = Modifier
                            .width(120.dp)
                            .aspectRatio(2f / 3f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeEmptyState(
    onBrowse: () -> Unit,
    onAddSources: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(MaterialTheme.padding.large),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Outlined.Explore,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(72.dp),
        )
        Spacer(modifier = Modifier.height(MaterialTheme.padding.medium))
        Text(
            text = stringResource(MR.strings.home_empty_title),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(MaterialTheme.padding.small))
        Text(
            text = stringResource(MR.strings.home_empty_message),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(MaterialTheme.padding.large))
        Button(onClick = onAddSources) {
            Text(text = stringResource(MR.strings.home_empty_add_sources))
        }
        Spacer(modifier = Modifier.height(MaterialTheme.padding.small))
        TextButton(onClick = onBrowse) {
            Text(text = stringResource(MR.strings.home_empty_browse))
        }
    }
}

@Composable
private fun CustomizeHomeDialog(
    hiddenSections: Set<HomeSectionLogic.SectionId>,
    pinnedSections: Set<HomeSectionLogic.SectionId>,
    onToggleHidden: (HomeSectionLogic.SectionId) -> Unit,
    onTogglePinned: (HomeSectionLogic.SectionId) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(MR.strings.home_customize)) },
        text = {
            Column {
                HomeSectionLogic.canonicalOrder.forEach { section ->
                    ListItem(
                        headlineContent = { Text(text = sectionLabel(section)) },
                        supportingContent = {
                            Text(
                                text = stringResource(
                                    when {
                                        section in hiddenSections -> MR.strings.home_section_hidden
                                        section in pinnedSections -> MR.strings.home_section_pinned
                                        else -> MR.strings.home_section_visible
                                    },
                                ),
                            )
                        },
                        trailingContent = {
                            Row {
                                IconButton(onClick = { onTogglePinned(section) }) {
                                    Icon(
                                        imageVector = Icons.Outlined.PushPin,
                                        contentDescription = stringResource(
                                            MR.strings.home_section_pin,
                                        ),
                                        tint = if (section in pinnedSections) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                    )
                                }
                                IconButton(onClick = { onToggleHidden(section) }) {
                                    Icon(
                                        imageVector = Icons.Outlined.VisibilityOff,
                                        contentDescription = stringResource(
                                            MR.strings.home_section_hide,
                                        ),
                                        tint = if (section in hiddenSections) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                    )
                                }
                            }
                        },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(MR.strings.action_ok))
            }
        },
    )
}

@Composable
private fun sectionLabel(section: HomeSectionLogic.SectionId): String = when (section) {
    HomeSectionLogic.SectionId.CONTINUE -> stringResource(MR.strings.home_continue_title)
    HomeSectionLogic.SectionId.NEW_CHAPTERS -> stringResource(MR.strings.home_new_chapters_title)
    HomeSectionLogic.SectionId.TOP_TEN -> stringResource(MR.strings.home_top_ten_title)
    HomeSectionLogic.SectionId.TRENDING -> stringResource(MR.strings.home_trending_title)
    HomeSectionLogic.SectionId.BECAUSE -> stringResource(MR.strings.home_because_section)
    HomeSectionLogic.SectionId.POPULAR -> stringResource(MR.strings.home_popular_section)
}

@Composable
private fun ContentTierDialog(
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sourcePreferences = remember { Injekt.get<SourcePreferences>() }
    val currentTier = sourcePreferences.mangaContentTier()
    var showNsfwAnime by remember { mutableStateOf(sourcePreferences.showNsfwSource().get()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(MR.strings.pref_manga_content_tier)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small)) {
                Text(
                    text = stringResource(MR.strings.home_tier_dialog_message),
                    style = MaterialTheme.typography.bodyMedium,
                )
                MangaContentTier.entries.forEach { tier ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (tier.ordinal <= currentTier.ordinal) {
                                    sourcePreferences.setMangaContentTier(tier)
                                    onDismiss()
                                } else {
                                    // Raising the tier goes through Settings, where
                                    // the biometric gate lives.
                                    onOpenSettings()
                                }
                            }
                            .padding(vertical = 6.dp),
                    ) {
                        androidx.compose.material3.RadioButton(
                            selected = tier == currentTier,
                            onClick = null,
                        )
                        Text(
                            text = tierLabel(tier),
                            modifier = Modifier.padding(start = MaterialTheme.padding.small),
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(MR.strings.pref_show_nsfw_anime_source),
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = showNsfwAnime,
                        onCheckedChange = { checked ->
                            if (checked) {
                                onOpenSettings()
                            } else {
                                showNsfwAnime = false
                                sourcePreferences.showNsfwSource().set(false)
                            }
                        },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(MR.strings.action_ok))
            }
        },
    )
}
