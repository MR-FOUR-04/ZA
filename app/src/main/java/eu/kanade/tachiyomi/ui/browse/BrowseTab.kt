package eu.kanade.tachiyomi.ui.browse

import androidx.compose.animation.graphics.ExperimentalAnimationGraphicsApi
import androidx.compose.animation.graphics.res.animatedVectorResource
import androidx.compose.animation.graphics.res.rememberAnimatedVectorPainter
import androidx.compose.animation.graphics.vector.AnimatedImageVector
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.SortByAlpha
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.Navigator
import cafe.adriel.voyager.navigator.currentOrThrow
import cafe.adriel.voyager.navigator.tab.LocalTabNavigator
import cafe.adriel.voyager.navigator.tab.TabOptions
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.presentation.entries.components.ItemCover
import eu.kanade.presentation.more.settings.screen.SettingsBrowseScreen
import eu.kanade.presentation.util.Tab
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.ui.browse.anime.source.browse.BrowseAnimeSourceScreen
import eu.kanade.tachiyomi.ui.browse.manga.source.browse.BrowseMangaSourceScreen
import eu.kanade.tachiyomi.ui.browse.unified.UnifiedSearchScreen
import eu.kanade.tachiyomi.ui.browse.verse.BrowseScreenModel
import eu.kanade.tachiyomi.ui.entries.anime.AnimeScreen
import eu.kanade.tachiyomi.ui.entries.manga.MangaScreen
import eu.kanade.tachiyomi.ui.library.unified.TypeBadge
import eu.kanade.tachiyomi.ui.sources.SourcesScreen
import tachiyomi.domain.entries.anime.model.asAnimeCover
import tachiyomi.domain.entries.manga.model.asMangaCover
import tachiyomi.domain.home.HomeSectionLogic
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * Verse Browse: the full catalogue of the user's own sources with
 * per-source tabs, genre/status filters from the source itself, sorting,
 * and grid/list views. Verse hosts nothing — results come from the
 * selected source and are labeled with its name.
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
                title = stringResource(MR.strings.browse),
                icon = rememberAnimatedVectorPainter(image, isSelected),
            )
        }

    override suspend fun onReselect(navigator: Navigator) {
        navigator.push(UnifiedSearchScreen())
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val screenModel = rememberScreenModel { BrowseScreenModel() }
        val state by screenModel.state.collectAsState()

        Scaffold(
            topBar = {
                BrowseTopBar(
                    onSearchClick = { navigator.push(UnifiedSearchScreen()) },
                )
            },
        ) { paddingValues ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
            ) {
                if (state.sources.isEmpty() && !state.isLoading) {
                    BrowseNoSources(
                        onAddSources = { navigator.push(SourcesScreen()) },
                    )
                    return@Column
                }

                FormatChips(
                    formatFilter = state.formatFilter,
                    onFormatFilterChange = screenModel::setFormatFilter,
                    onTierClick = { navigator.push(SettingsBrowseScreen) },
                )

                SourceTabs(
                    sources = state.visibleSources,
                    selected = state.selectedSource,
                    onSelect = screenModel::selectSource,
                )

                BrowseControls(
                    state = state,
                    onListingChange = screenModel::setListing,
                    onSortToggle = {
                        screenModel.setSort(
                            if (state.sort == BrowseScreenModel.Sort.SOURCE_ORDER) {
                                BrowseScreenModel.Sort.ALPHABETICAL
                            } else {
                                BrowseScreenModel.Sort.SOURCE_ORDER
                            },
                        )
                    },
                    onViewModeToggle = {
                        screenModel.setViewMode(
                            if (state.viewMode == BrowseScreenModel.ViewMode.GRID) {
                                BrowseScreenModel.ViewMode.LIST
                            } else {
                                BrowseScreenModel.ViewMode.GRID
                            },
                        )
                    },
                    onOpenFullFilters = {
                        val source = state.selectedSource ?: return@BrowseControls
                        if (source.isAnime) {
                            navigator.push(BrowseAnimeSourceScreen(source.id, null))
                        } else {
                            navigator.push(BrowseMangaSourceScreen(source.id, null))
                        }
                    },
                )

                if (state.genres.isNotEmpty()) {
                    GenreChips(
                        genres = state.genres,
                        selectedGenre = state.selectedGenre,
                        onSelect = screenModel::selectGenre,
                    )
                }

                ResultsLine(
                    state = state,
                    onClearFilters = screenModel::clearFilters,
                )

                Box(modifier = Modifier.fillMaxSize()) {
                    when {
                        state.isLoading -> {
                            CircularProgressIndicator(
                                modifier = Modifier.align(Alignment.Center),
                            )
                        }
                        state.error != null -> {
                            BrowseError(
                                message = state.error,
                                onRetry = screenModel::loadFirstPage,
                            )
                        }
                        state.resultCount == 0 -> {
                            BrowseEmptyResults(
                                hasActiveFilters = state.hasActiveFilters,
                                onClearFilters = screenModel::clearFilters,
                                onSearch = { navigator.push(UnifiedSearchScreen()) },
                            )
                        }
                        state.viewMode == BrowseScreenModel.ViewMode.GRID -> {
                            BrowseGrid(
                                state = state,
                                onMangaClick = { navigator.push(MangaScreen(it)) },
                                onAnimeClick = { navigator.push(AnimeScreen(it)) },
                                onLoadMore = screenModel::loadNextPage,
                            )
                        }
                        else -> {
                            BrowseList(
                                state = state,
                                onMangaClick = { navigator.push(MangaScreen(it)) },
                                onAnimeClick = { navigator.push(AnimeScreen(it)) },
                                onLoadMore = screenModel::loadNextPage,
                            )
                        }
                    }

                    if (state.isLoadingMore) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(MaterialTheme.padding.medium)
                                .size(28.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BrowseTopBar(onSearchClick: () -> Unit) {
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
                text = stringResource(MR.strings.browse),
                style = MaterialTheme.typography.titleLarge,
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
        }
    }
}

@Composable
private fun FormatChips(
    formatFilter: HomeSectionLogic.FormatFilter,
    onFormatFilterChange: (HomeSectionLogic.FormatFilter) -> Unit,
    onTierClick: () -> Unit,
) {
    val sourcePreferences = androidx.compose.runtime.remember { Injekt.get<SourcePreferences>() }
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
                            when (tier) {
                                mihon.domain.extension.manga.model.MangaContentTier.SAFE_ONLY ->
                                    stringResource(MR.strings.pref_manga_content_tier_safe_only)
                                mihon.domain.extension.manga.model.MangaContentTier.SAFE_AND_MIXED ->
                                    stringResource(MR.strings.pref_manga_content_tier_safe_mixed)
                                mihon.domain.extension.manga.model.MangaContentTier.ALL ->
                                    stringResource(MR.strings.pref_manga_content_tier_all)
                            },
                        ),
                    )
                },
            )
        }
    }
}

@Composable
private fun SourceTabs(
    sources: List<BrowseScreenModel.BrowseSource>,
    selected: BrowseScreenModel.BrowseSource?,
    onSelect: (BrowseScreenModel.BrowseSource) -> Unit,
) {
    if (sources.isEmpty()) return
    val selectedIndex = sources.indexOfFirst {
        it.id == selected?.id && it.isAnime == selected.isAnime
    }.coerceAtLeast(0)
    PrimaryScrollableTabRow(
        selectedTabIndex = selectedIndex,
        modifier = Modifier.fillMaxWidth(),
    ) {
        sources.forEach { source ->
            Tab(
                selected = source.id == selected?.id && source.isAnime == selected.isAnime,
                onClick = { onSelect(source) },
                text = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = source.name,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = source.lang.uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
            )
        }
    }
}

@Composable
private fun BrowseControls(
    state: BrowseScreenModel.State,
    onListingChange: (BrowseScreenModel.Listing) -> Unit,
    onSortToggle: () -> Unit,
    onViewModeToggle: () -> Unit,
    onOpenFullFilters: () -> Unit,
) {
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
        FilterChip(
            selected = state.listing == BrowseScreenModel.Listing.POPULAR,
            onClick = { onListingChange(BrowseScreenModel.Listing.POPULAR) },
            label = { Text(text = stringResource(MR.strings.browse_listing_popular)) },
        )
        if (state.selectedSource?.supportsLatest == true) {
            FilterChip(
                selected = state.listing == BrowseScreenModel.Listing.LATEST,
                onClick = { onListingChange(BrowseScreenModel.Listing.LATEST) },
                label = { Text(text = stringResource(MR.strings.browse_listing_latest)) },
            )
        }
        Spacer(modifier = Modifier.weight(1f))
        IconButton(onClick = onSortToggle) {
            Icon(
                imageVector = Icons.Outlined.SortByAlpha,
                contentDescription = stringResource(MR.strings.action_sort),
                tint = if (state.sort == BrowseScreenModel.Sort.ALPHABETICAL) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
        IconButton(onClick = onViewModeToggle) {
            Icon(
                imageVector = if (state.viewMode == BrowseScreenModel.ViewMode.GRID) {
                    Icons.AutoMirrored.Outlined.ViewList
                } else {
                    Icons.Outlined.GridView
                },
                contentDescription = stringResource(MR.strings.action_display_mode),
            )
        }
        IconButton(onClick = onOpenFullFilters) {
            Icon(
                imageVector = Icons.Outlined.FilterList,
                contentDescription = stringResource(MR.strings.action_filter),
            )
        }
    }
}

@Composable
private fun GenreChips(
    genres: List<String>,
    selectedGenre: String?,
    onSelect: (String?) -> Unit,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = MaterialTheme.padding.medium),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
    ) {
        item {
            FilterChip(
                selected = selectedGenre == null,
                onClick = { onSelect(null) },
                label = { Text(text = stringResource(MR.strings.browse_genre_all)) },
            )
        }
        items(genres, key = { it }) { genre ->
            FilterChip(
                selected = selectedGenre == genre,
                onClick = { onSelect(if (selectedGenre == genre) null else genre) },
                label = { Text(text = genre) },
            )
        }
    }
}

@Composable
private fun ResultsLine(
    state: BrowseScreenModel.State,
    onClearFilters: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = MaterialTheme.padding.medium,
                vertical = MaterialTheme.padding.small,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = buildString {
                append(stringResource(MR.strings.browse_results_count, state.resultCount))
                state.selectedSource?.let { source ->
                    append(" · ")
                    append(stringResource(MR.strings.browse_from_source, source.name))
                }
                state.selectedGenre?.let { genre ->
                    append(" · ")
                    append(genre)
                }
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        if (state.hasActiveFilters) {
            TextButton(onClick = onClearFilters) {
                Text(text = stringResource(MR.strings.browse_clear_filters))
            }
        }
    }
}

@Composable
private fun BrowseGrid(
    state: BrowseScreenModel.State,
    onMangaClick: (Long) -> Unit,
    onAnimeClick: (Long) -> Unit,
    onLoadMore: () -> Unit,
) {
    val gridState = rememberLazyGridState()
    LaunchedEffect(gridState) {
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index }
            .collect { lastIndex ->
                val total = gridState.layoutInfo.totalItemsCount
                if (lastIndex != null && total > 0 && lastIndex >= total - 6) {
                    onLoadMore()
                }
            }
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(120.dp),
        state = gridState,
        contentPadding = PaddingValues(MaterialTheme.padding.small),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (state.selectedSource?.isAnime == true) {
            items(state.sortedAnimeItems, key = { "anime-${it.id}" }) { anime ->
                BrowseCard(
                    title = anime.title,
                    coverData = anime.asAnimeCover(),
                    type = state.selectedSource.type,
                    onClick = { onAnimeClick(anime.id) },
                )
            }
        } else {
            items(state.sortedMangaItems, key = { "manga-${it.id}" }) { manga ->
                BrowseCard(
                    title = manga.title,
                    coverData = manga.asMangaCover(),
                    type = state.selectedSource?.type
                        ?: tachiyomi.domain.work.model.WorkType.MANGA,
                    onClick = { onMangaClick(manga.id) },
                )
            }
        }
    }
}

@Composable
private fun BrowseList(
    state: BrowseScreenModel.State,
    onMangaClick: (Long) -> Unit,
    onAnimeClick: (Long) -> Unit,
    onLoadMore: () -> Unit,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(listState) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index }
            .collect { lastIndex ->
                val total = listState.layoutInfo.totalItemsCount
                if (lastIndex != null && total > 0 && lastIndex >= total - 6) {
                    onLoadMore()
                }
            }
    }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = MaterialTheme.padding.small),
    ) {
        if (state.selectedSource?.isAnime == true) {
            items(state.sortedAnimeItems, key = { "anime-${it.id}" }) { anime ->
                BrowseListItem(
                    title = anime.title,
                    coverData = anime.asAnimeCover(),
                    type = state.selectedSource.type,
                    onClick = { onAnimeClick(anime.id) },
                )
            }
        } else {
            items(state.sortedMangaItems, key = { "manga-${it.id}" }) { manga ->
                BrowseListItem(
                    title = manga.title,
                    coverData = manga.asMangaCover(),
                    type = state.selectedSource?.type
                        ?: tachiyomi.domain.work.model.WorkType.MANGA,
                    onClick = { onMangaClick(manga.id) },
                )
            }
        }
    }
}

@Composable
private fun BrowseCard(
    title: String,
    coverData: Any?,
    type: tachiyomi.domain.work.model.WorkType,
    onClick: () -> Unit,
) {
    Column(modifier = Modifier.clickable(onClick = onClick)) {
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
private fun BrowseListItem(
    title: String,
    coverData: Any?,
    type: tachiyomi.domain.work.model.WorkType,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = MaterialTheme.padding.medium, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ItemCover.Book(
            data = coverData,
            modifier = Modifier.size(width = 44.dp, height = 66.dp),
            shape = RoundedCornerShape(6.dp),
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = MaterialTheme.padding.medium),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            TypeBadge(
                type = type,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun BrowseNoSources(onAddSources: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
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
            text = stringResource(MR.strings.browse_no_sources_title),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(MaterialTheme.padding.small))
        Text(
            text = stringResource(MR.strings.browse_no_sources_message),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(MaterialTheme.padding.large))
        Button(onClick = onAddSources) {
            Text(text = stringResource(MR.strings.home_empty_add_sources))
        }
    }
}

@Composable
private fun BrowseError(
    message: String?,
    onRetry: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(MaterialTheme.padding.large),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = stringResource(MR.strings.browse_source_error_title),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        if (!message.isNullOrEmpty()) {
            Spacer(modifier = Modifier.height(MaterialTheme.padding.small))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(modifier = Modifier.height(MaterialTheme.padding.medium))
        Button(onClick = onRetry) {
            Text(text = stringResource(MR.strings.action_retry))
        }
    }
}

@Composable
private fun BrowseEmptyResults(
    hasActiveFilters: Boolean,
    onClearFilters: () -> Unit,
    onSearch: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(MaterialTheme.padding.large),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = stringResource(MR.strings.no_results_found),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(MaterialTheme.padding.small))
        Text(
            text = stringResource(MR.strings.browse_empty_results_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(MaterialTheme.padding.medium))
        if (hasActiveFilters) {
            Button(onClick = onClearFilters) {
                Text(text = stringResource(MR.strings.browse_clear_filters))
            }
            Spacer(modifier = Modifier.height(MaterialTheme.padding.small))
        }
        OutlinedButton(onClick = onSearch) {
            Text(text = stringResource(MR.strings.browse_search_all_sources))
        }
    }
}
