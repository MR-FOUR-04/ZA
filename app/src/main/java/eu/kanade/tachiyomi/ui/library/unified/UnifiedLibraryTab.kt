package eu.kanade.tachiyomi.ui.library.unified

import androidx.activity.compose.BackHandler
import androidx.compose.animation.graphics.res.animatedVectorResource
import androidx.compose.animation.graphics.vector.AnimatedImageVector
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.LibraryBooks
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.Navigator
import cafe.adriel.voyager.navigator.currentOrThrow
import cafe.adriel.voyager.navigator.tab.TabOptions
import eu.kanade.presentation.entries.components.ItemCover
import eu.kanade.presentation.entries.components.LibraryBottomActionMenu
import eu.kanade.presentation.library.components.LibraryToolbar
import eu.kanade.presentation.library.components.LibraryToolbarTitle
import eu.kanade.presentation.util.Tab
import eu.kanade.presentation.work.workTypeLabel
import eu.kanade.tachiyomi.data.library.anime.AnimeLibraryUpdateJob
import eu.kanade.tachiyomi.data.library.manga.MangaLibraryUpdateJob
import eu.kanade.tachiyomi.ui.entries.anime.AnimeScreen
import eu.kanade.tachiyomi.ui.entries.manga.MangaScreen
import eu.kanade.tachiyomi.ui.home.HomeScreen
import eu.kanade.tachiyomi.ui.main.MainActivity
import eu.kanade.tachiyomi.ui.reader.ReaderActivity
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.domain.entries.anime.model.asAnimeCover
import tachiyomi.domain.entries.manga.model.asMangaCover
import tachiyomi.domain.library.manga.model.MangaLibrarySort
import tachiyomi.domain.library.model.LibraryDisplayMode
import tachiyomi.domain.library.unified.UnifiedLibraryLogic
import tachiyomi.domain.work.model.WorkType
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.LoadingScreen
import uy.kohesive.injekt.api.get

/**
 * Verse's single Library tab: anime and manga favorites together, with
 * type filter chips, category pages, search, sorting, and bulk actions.
 */
data object UnifiedLibraryTab : Tab {

    @androidx.compose.animation.graphics.ExperimentalAnimationGraphicsApi
    override val options: TabOptions
        @Composable
        get() {
            val isSelected =
                cafe.adriel.voyager.navigator.tab.LocalTabNavigator.current.current.key == key
            val image = AnimatedImageVector.animatedVectorResource(
                eu.kanade.tachiyomi.R.drawable.anim_library_enter,
            )
            return TabOptions(
                index = 2u,
                title = stringResource(MR.strings.label_library),
                icon = androidx.compose.animation.graphics.res.rememberAnimatedVectorPainter(
                    image,
                    isSelected,
                ),
            )
        }

    private val requestSettingsSheetEvent = kotlinx.coroutines.channels.Channel<Unit>(
        kotlinx.coroutines.channels.Channel.CONFLATED,
    )

    private val queryEvent = kotlinx.coroutines.channels.Channel<String>()

    suspend fun search(query: String) = queryEvent.send(query)

    override suspend fun onReselect(navigator: Navigator) {
        requestSettingsSheetEvent.send(Unit)
    }

    @OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val haptic = LocalHapticFeedback.current

        val screenModel = rememberScreenModel {
            UnifiedLibraryScreenModel()
        }
        val state by screenModel.state.collectAsState()
        val snackbarHostState = remember { SnackbarHostState() }
        var showSettingsDialog by remember { mutableStateOf(false) }

        LaunchedEffect(Unit) {
            requestSettingsSheetEvent.receiveAsFlow().collect { showSettingsDialog = true }
        }

        LaunchedEffect(Unit) {
            queryEvent.receiveAsFlow().collect { screenModel.search(it) }
        }

        BackHandler(enabled = state.selectionMode) {
            screenModel.clearSelection()
        }

        val onClickRefresh: () -> Unit = {
            val mangaStarted = MangaLibraryUpdateJob.startNow(context, null)
            val animeStarted = AnimeLibraryUpdateJob.startNow(context, null)
            scope.launch {
                val msgRes = if (mangaStarted || animeStarted) {
                    MR.strings.updating_category
                } else {
                    MR.strings.update_already_running
                }
                snackbarHostState.showSnackbar(context.stringResource(msgRes))
            }
        }

        val openEntry: (UnifiedLibraryLogic.Entry) -> Unit = { entry ->
            when {
                entry.isAnime -> navigator.push(AnimeScreen(entry.anime!!.anime.id))
                else -> navigator.push(MangaScreen(entry.manga!!.manga.id))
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
                    } else {
                        snackbarHostState.showSnackbar(
                            context.stringResource(MR.strings.no_next_chapter),
                        )
                    }
                }
            }
        }

        Scaffold(
            topBar = { scrollBehavior ->
                LibraryToolbar(
                    hasActiveFilters = state.typeFilter != UnifiedLibraryLogic.TypeFilter.ALL,
                    selectedCount = state.selection.size,
                    title = LibraryToolbarTitle(
                        text = stringResource(MR.strings.label_library),
                        numberOfEntries = state.totalCount.takeIf { it > 0 },
                    ),
                    onClickUnselectAll = screenModel::clearSelection,
                    onClickSelectAll = { screenModel.selectAll(screenModel.activePageIndex) },
                    onClickInvertSelection = { screenModel.invertSelection(screenModel.activePageIndex) },
                    onClickFilter = { showSettingsDialog = true },
                    onClickRefresh = onClickRefresh,
                    onClickGlobalUpdate = onClickRefresh,
                    onClickOpenRandomEntry = {
                        val random = screenModel.getRandomEntry(screenModel.activePageIndex)
                        if (random != null) {
                            openEntry(random)
                        } else {
                            scope.launch {
                                snackbarHostState.showSnackbar(
                                    context.stringResource(MR.strings.information_no_entries_found),
                                )
                            }
                        }
                    },
                    searchQuery = state.searchQuery,
                    onSearchQueryChange = screenModel::search,
                    scrollBehavior = scrollBehavior,
                )
            },
            bottomBar = {
                LibraryBottomActionMenu(
                    visible = state.selectionMode,
                    onChangeCategoryClicked = screenModel::openChangeCategoryDialog,
                    onMarkAsViewedClicked = { screenModel.markSelectionRead(true) },
                    onMarkAsUnviewedClicked = { screenModel.markSelectionRead(false) },
                    onDownloadClicked = null,
                    onDeleteClicked = screenModel::openDeleteDialog,
                    isManga = true,
                )
            },
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        ) { contentPadding ->
            when {
                state.isLoading -> LoadingScreen(Modifier.padding(contentPadding))
                state.isLibraryEmpty && state.searchQuery.isNullOrEmpty() -> {
                    EmptyLibrary(
                        modifier = Modifier.padding(contentPadding),
                        onBrowseSources = {
                            scope.launch { HomeScreen.openTab(HomeScreen.Tab.Browse()) }
                        },
                        onDiscover = {
                            scope.launch { HomeScreen.openTab(HomeScreen.Tab.Home) }
                        },
                    )
                }
                else -> {
                    UnifiedLibraryContent(
                        state = state,
                        contentPadding = contentPadding,
                        activePageIndex = screenModel.activePageIndex,
                        onPageChange = { screenModel.activePageIndex = it },
                        onTypeFilterChange = screenModel::setTypeFilter,
                        onEntryClick = { entry ->
                            if (state.selectionMode) {
                                screenModel.toggleSelection(entry)
                            } else {
                                openEntry(entry)
                            }
                        },
                        onEntryLongClick = { entry ->
                            screenModel.toggleSelection(entry)
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        },
                        onContinueClick = continueEntry,
                    )
                }
            }
        }

        if (showSettingsDialog) {
            UnifiedLibrarySettingsDialog(
                currentSort = remember {
                    val libraryPreferences: tachiyomi.domain.library.service.LibraryPreferences =
                        uy.kohesive.injekt.Injekt.get()
                    libraryPreferences.mangaSortingMode().get()
                },
                currentDisplayMode = state.displayMode,
                onSortChange = screenModel::setSort,
                onDisplayModeChange = screenModel::setDisplayMode,
                onDismiss = { showSettingsDialog = false },
            )
        }

        when (state.dialog) {
            UnifiedLibraryScreenModel.Dialog.Delete -> {
                AlertDialog(
                    onDismissRequest = screenModel::dismissDialog,
                    title = { Text(text = stringResource(MR.strings.action_delete)) },
                    text = { Text(text = stringResource(MR.strings.library_remove_confirmation)) },
                    confirmButton = {
                        TextButton(onClick = screenModel::removeSelectionFromLibrary) {
                            Text(text = stringResource(MR.strings.action_delete))
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = screenModel::dismissDialog) {
                            Text(text = stringResource(MR.strings.action_cancel))
                        }
                    },
                )
            }
            UnifiedLibraryScreenModel.Dialog.ChangeCategory -> {
                ChangeUnifiedCategoryDialog(
                    categories = state.categories,
                    onSelect = screenModel::moveSelectionToCategory,
                    onDismiss = screenModel::dismissDialog,
                )
            }
            null -> Unit
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun UnifiedLibraryContent(
    state: UnifiedLibraryScreenModel.State,
    contentPadding: PaddingValues,
    activePageIndex: Int,
    onPageChange: (Int) -> Unit,
    onTypeFilterChange: (UnifiedLibraryLogic.TypeFilter) -> Unit,
    onEntryClick: (UnifiedLibraryLogic.Entry) -> Unit,
    onEntryLongClick: (UnifiedLibraryLogic.Entry) -> Unit,
    onContinueClick: (UnifiedLibraryLogic.Entry) -> Unit,
) {
    val pages = state.pages
    if (pages.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(contentPadding),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(MR.strings.no_results_found),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    val pagerState = rememberPagerState(
        initialPage = activePageIndex.coerceIn(0, pages.lastIndex),
        pageCount = { pages.size },
    )
    LaunchedEffect(pagerState.currentPage) {
        onPageChange(pagerState.currentPage)
    }
    val scope = rememberCoroutineScope()

    Column(modifier = Modifier.padding(contentPadding)) {
        if (pages.size > 1) {
            PrimaryTabRow(selectedTabIndex = pagerState.currentPage) {
                pages.forEachIndexed { index, page ->
                    Tab(
                        selected = pagerState.currentPage == index,
                        onClick = { scope.launch { pagerState.animateScrollToPage(index) } },
                        text = {
                            Text(
                                text = if (page.category.isSystem) {
                                    stringResource(MR.strings.label_default)
                                } else {
                                    page.category.displayName
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
            }
        }

        TypeFilterChips(
            selected = state.typeFilter,
            onSelect = onTypeFilterChange,
        )

        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            beyondViewportPageCount = 1,
        ) { pageIndex ->
            val page = pages[pageIndex]
            if (page.entries.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(MR.strings.library_category_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else if (state.displayMode == LibraryDisplayMode.List) {
                LazyColumn(
                    contentPadding = PaddingValues(vertical = MaterialTheme.padding.small),
                ) {
                    items(page.entries, key = { it.key }) { entry ->
                        VerseLibraryListItem(
                            entry = entry,
                            isSelected = entry.key in state.selection,
                            onClick = { onEntryClick(entry) },
                            onLongClick = { onEntryLongClick(entry) },
                            onContinueClick = { onContinueClick(entry) },
                        )
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(120.dp),
                    contentPadding = PaddingValues(MaterialTheme.padding.small),
                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                    verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                ) {
                    items(page.entries, key = { it.key }) { entry ->
                        VerseLibraryCard(
                            entry = entry,
                            isSelected = entry.key in state.selection,
                            showTitle = state.displayMode != LibraryDisplayMode.CoverOnlyGrid,
                            onClick = { onEntryClick(entry) },
                            onLongClick = { onEntryLongClick(entry) },
                            onContinueClick = { onContinueClick(entry) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TypeFilterChips(
    selected: UnifiedLibraryLogic.TypeFilter,
    onSelect: (UnifiedLibraryLogic.TypeFilter) -> Unit,
) {
    LazyRow(
        contentPadding = PaddingValues(
            horizontal = MaterialTheme.padding.medium,
            vertical = MaterialTheme.padding.small,
        ),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
    ) {
        item {
            FilterChip(
                selected = selected == UnifiedLibraryLogic.TypeFilter.ALL,
                onClick = { onSelect(UnifiedLibraryLogic.TypeFilter.ALL) },
                label = { Text(text = stringResource(MR.strings.library_filter_all)) },
            )
        }
        item {
            FilterChip(
                selected = selected == UnifiedLibraryLogic.TypeFilter.ANIME,
                onClick = { onSelect(UnifiedLibraryLogic.TypeFilter.ANIME) },
                label = { Text(text = stringResource(MR.strings.work_type_anime)) },
            )
        }
        item {
            FilterChip(
                selected = selected == UnifiedLibraryLogic.TypeFilter.MANGA,
                onClick = { onSelect(UnifiedLibraryLogic.TypeFilter.MANGA) },
                label = { Text(text = stringResource(MR.strings.work_type_manga)) },
            )
        }
        item {
            FilterChip(
                selected = selected == UnifiedLibraryLogic.TypeFilter.MANHWA,
                onClick = { onSelect(UnifiedLibraryLogic.TypeFilter.MANHWA) },
                label = { Text(text = stringResource(MR.strings.work_type_manhwa)) },
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun VerseLibraryCard(
    entry: UnifiedLibraryLogic.Entry,
    isSelected: Boolean,
    showTitle: Boolean = true,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
    onContinueClick: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier.combinedClickable(
            onClick = onClick,
            onLongClick = onLongClick,
        ),
    ) {
        Box {
            ItemCover.Book(
                data = if (entry.isAnime) {
                    entry.anime!!.anime.asAnimeCover()
                } else {
                    entry.manga!!.manga.asMangaCover()
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            )
            TypeBadge(
                type = entry.type,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp),
            )
            if (entry.unreadCount > 0) {
                UnreadBadge(
                    count = entry.unreadCount,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp),
                )
            }
            if (isSelected) {
                Icon(
                    imageVector = Icons.Filled.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(24.dp)
                        .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(50)),
                )
            }
            if (entry.progress > 0f) {
                LinearProgressIndicator(
                    progress = { entry.progress },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(4.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = Color.Black.copy(alpha = 0.35f),
                )
            }
            if (onContinueClick != null && entry.readCount > 0 && entry.unreadCount > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .size(36.dp)
                        .clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.primary)
                        .combinedClickable(onClick = onContinueClick, onLongClick = {}),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = stringResource(MR.strings.action_resume),
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
        if (showTitle) {
            Text(
                text = entry.title,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp),
            )
            if (entry.totalCount > 0) {
                Text(
                    text = stringResource(
                        MR.strings.library_progress_count,
                        entry.readCount,
                        entry.totalCount,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VerseLibraryListItem(
    entry: UnifiedLibraryLogic.Entry,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onContinueClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .background(
                if (isSelected) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    Color.Transparent
                },
            )
            .padding(horizontal = MaterialTheme.padding.medium, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ItemCover.Book(
            data = if (entry.isAnime) {
                entry.anime!!.anime.asAnimeCover()
            } else {
                entry.manga!!.manga.asMangaCover()
            },
            modifier = Modifier.size(width = 44.dp, height = 66.dp),
            shape = RoundedCornerShape(6.dp),
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = MaterialTheme.padding.medium),
        ) {
            Text(
                text = entry.title,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 4.dp),
            ) {
                TypeBadge(type = entry.type)
                if (entry.totalCount > 0) {
                    Text(
                        text = stringResource(
                            MR.strings.library_progress_count,
                            entry.readCount,
                            entry.totalCount,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (entry.progress > 0f) {
                LinearProgressIndicator(
                    progress = { entry.progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                        .height(3.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
            }
        }
        if (entry.unreadCount > 0) {
            UnreadBadge(count = entry.unreadCount)
        }
        if (entry.readCount > 0 && entry.unreadCount > 0) {
            Box(
                modifier = Modifier
                    .padding(start = MaterialTheme.padding.small)
                    .size(36.dp)
                    .clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colorScheme.primary)
                    .combinedClickable(onClick = onContinueClick, onLongClick = {}),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.PlayArrow,
                    contentDescription = stringResource(MR.strings.action_resume),
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
internal fun TypeBadge(
    type: WorkType,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.92f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text = workTypeLabel(type).uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onPrimary,
            maxLines = 1,
        )
    }
}

@Composable
internal fun UnreadBadge(
    count: Long,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.secondary)
            .padding(horizontal = 7.dp, vertical = 2.dp),
    ) {
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSecondary,
            maxLines = 1,
        )
    }
}

@Composable
private fun EmptyLibrary(
    modifier: Modifier = Modifier,
    onBrowseSources: () -> Unit,
    onDiscover: () -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(MaterialTheme.padding.large),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Outlined.LibraryBooks,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(72.dp),
        )
        Spacer(modifier = Modifier.height(MaterialTheme.padding.medium))
        Text(
            text = stringResource(MR.strings.library_empty_title),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(MaterialTheme.padding.small))
        Text(
            text = stringResource(MR.strings.library_empty_message),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(MaterialTheme.padding.large))
        Button(onClick = onBrowseSources) {
            Text(text = stringResource(MR.strings.library_empty_browse_sources))
        }
        Spacer(modifier = Modifier.height(MaterialTheme.padding.small))
        TextButton(onClick = onDiscover) {
            Text(text = stringResource(MR.strings.library_empty_discover))
        }
    }
}

@Composable
private fun ChangeUnifiedCategoryDialog(
    categories: List<UnifiedLibraryLogic.UnifiedCategory>,
    onSelect: (UnifiedLibraryLogic.UnifiedCategory) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(MR.strings.action_move_category)) },
        text = {
            LazyColumn {
                items(categories, key = { it.key }) { category ->
                    ListItem(
                        headlineContent = {
                            Text(
                                text = if (category.isSystem) {
                                    stringResource(MR.strings.label_default)
                                } else {
                                    category.displayName
                                },
                            )
                        },
                        modifier = Modifier.combinedClickable(
                            onClick = { onSelect(category) },
                            onLongClick = {},
                        ),
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(MR.strings.action_cancel))
            }
        },
    )
}

@Composable
private fun UnifiedLibrarySettingsDialog(
    currentSort: MangaLibrarySort,
    currentDisplayMode: LibraryDisplayMode,
    onSortChange: (MangaLibrarySort) -> Unit,
    onDisplayModeChange: (LibraryDisplayMode) -> Unit,
    onDismiss: () -> Unit,
) {
    var sort by remember { mutableStateOf(currentSort) }
    val sortOptions = listOf(
        MangaLibrarySort.Type.Alphabetical to MR.strings.action_sort_alpha,
        MangaLibrarySort.Type.LastRead to MR.strings.action_sort_last_read,
        MangaLibrarySort.Type.LastUpdate to MR.strings.action_sort_latest_chapter,
        MangaLibrarySort.Type.UnreadCount to MR.strings.action_sort_unread_count,
        MangaLibrarySort.Type.TotalChapters to MR.strings.action_sort_total,
        MangaLibrarySort.Type.DateAdded to MR.strings.action_sort_date_added,
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(MR.strings.action_sort)) },
        text = {
            LazyColumn {
                item {
                    Text(
                        text = stringResource(MR.strings.action_sort),
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
                items(sortOptions) { (type, labelRes) ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .combinedClickable(
                                onClick = {
                                    sort = MangaLibrarySort(type, sort.direction)
                                    onSortChange(sort)
                                },
                                onLongClick = {},
                            )
                            .padding(vertical = 4.dp),
                    ) {
                        RadioButton(
                            selected = sort.type == type,
                            onClick = {
                                sort = MangaLibrarySort(type, sort.direction)
                                onSortChange(sort)
                            },
                        )
                        Text(text = stringResource(labelRes))
                    }
                }
                item {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .combinedClickable(
                                onClick = {
                                    sort = MangaLibrarySort(
                                        sort.type,
                                        if (sort.isAscending) {
                                            MangaLibrarySort.Direction.Descending
                                        } else {
                                            MangaLibrarySort.Direction.Ascending
                                        },
                                    )
                                    onSortChange(sort)
                                },
                                onLongClick = {},
                            )
                            .padding(vertical = 4.dp),
                    ) {
                        Text(
                            text = stringResource(
                                if (sort.isAscending) {
                                    MR.strings.sort_direction_ascending
                                } else {
                                    MR.strings.sort_direction_descending
                                },
                            ),
                        )
                    }
                }
                item {
                    Spacer(modifier = Modifier.height(MaterialTheme.padding.medium))
                    Text(
                        text = stringResource(MR.strings.action_display_mode),
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
                items(
                    listOf(
                        LibraryDisplayMode.ComfortableGrid to MR.strings.action_display_comfortable_grid,
                        LibraryDisplayMode.CompactGrid to MR.strings.action_display_grid,
                        LibraryDisplayMode.CoverOnlyGrid to MR.strings.action_display_cover_only_grid,
                        LibraryDisplayMode.List to MR.strings.action_display_list,
                    ),
                ) { (mode, labelRes) ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .combinedClickable(
                                onClick = { onDisplayModeChange(mode) },
                                onLongClick = {},
                            )
                            .padding(vertical = 4.dp),
                    ) {
                        RadioButton(
                            selected = currentDisplayMode == mode,
                            onClick = { onDisplayModeChange(mode) },
                        )
                        Text(text = stringResource(labelRes))
                    }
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
