package eu.kanade.tachiyomi.ui.library.unified

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FilterAlt
import androidx.compose.material.icons.outlined.LibraryBooks
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RemoveDone
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isFinite
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.Navigator
import cafe.adriel.voyager.navigator.currentOrThrow
import cafe.adriel.voyager.navigator.tab.TabOptions
import eu.kanade.presentation.entries.components.ItemCover
import eu.kanade.presentation.theme.VerseCover
import eu.kanade.presentation.theme.VerseRadius
import eu.kanade.presentation.theme.VerseShimmerProvider
import eu.kanade.presentation.theme.VerseSpacing
import eu.kanade.presentation.theme.components.EmptyState
import eu.kanade.presentation.theme.components.ErrorState
import eu.kanade.presentation.theme.components.VerseFilterChip
import eu.kanade.presentation.theme.components.VersePrimaryButton
import eu.kanade.presentation.theme.components.VerseSecondaryButton
import eu.kanade.presentation.theme.components.formatVerseRating
import eu.kanade.presentation.theme.verseAccentTextColor
import eu.kanade.presentation.theme.verseGoldTextColor
import eu.kanade.presentation.theme.verseShimmer
import eu.kanade.presentation.util.Tab
import eu.kanade.presentation.work.workTypeLabel
import eu.kanade.tachiyomi.data.library.anime.AnimeLibraryUpdateJob
import eu.kanade.tachiyomi.data.library.manga.MangaLibraryUpdateJob
import eu.kanade.tachiyomi.ui.entries.anime.AnimeScreen
import eu.kanade.tachiyomi.ui.entries.manga.MangaScreen
import eu.kanade.tachiyomi.ui.home.HomeScreen
import eu.kanade.tachiyomi.ui.main.MainActivity
import eu.kanade.tachiyomi.ui.more.VerseDownloadsScreen
import eu.kanade.tachiyomi.ui.reader.ReaderActivity
import eu.kanade.tachiyomi.ui.sources.ContentTierDialog
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.domain.entries.anime.model.asAnimeCover
import tachiyomi.domain.entries.manga.model.asMangaCover
import tachiyomi.domain.library.manga.model.MangaLibrarySort
import tachiyomi.domain.library.unified.UnifiedLibraryLogic
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_cancel
import tachiyomi.i18n.action_download
import tachiyomi.i18n.action_move_category
import tachiyomi.i18n.action_select_all
import tachiyomi.i18n.action_sort
import tachiyomi.i18n.action_sort_alpha
import tachiyomi.i18n.action_sort_chapter_fetch_date
import tachiyomi.i18n.action_sort_date_added
import tachiyomi.i18n.action_sort_last_manga_update
import tachiyomi.i18n.action_sort_last_read
import tachiyomi.i18n.action_sort_random
import tachiyomi.i18n.action_sort_total
import tachiyomi.i18n.action_sort_unread_count
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.i18n.aniyomi.no_next_episode
import tachiyomi.i18n.check_for_updates
import tachiyomi.i18n.download_unread
import tachiyomi.i18n.home_hero_continue
import tachiyomi.i18n.information_no_entries_found
import tachiyomi.i18n.label_library
import tachiyomi.i18n.library_filter_all
import tachiyomi.i18n.no_next_chapter
import tachiyomi.i18n.sort_direction_ascending
import tachiyomi.i18n.sort_direction_descending
import tachiyomi.i18n.update_already_running
import tachiyomi.i18n.updating_category
import tachiyomi.i18n.verse_discover_change_content_setting
import tachiyomi.i18n.verse_dl_sheet_downloaded
import tachiyomi.i18n.verse_home_progress_chapters
import tachiyomi.i18n.verse_home_progress_episodes
import tachiyomi.i18n.verse_library_action_failed
import tachiyomi.i18n.verse_library_action_move
import tachiyomi.i18n.verse_library_action_read
import tachiyomi.i18n.verse_library_action_unread
import tachiyomi.i18n.verse_library_category_chip
import tachiyomi.i18n.verse_library_category_empty_sentence
import tachiyomi.i18n.verse_library_category_gone
import tachiyomi.i18n.verse_library_category_main
import tachiyomi.i18n.verse_library_clear_search
import tachiyomi.i18n.verse_library_continue
import tachiyomi.i18n.verse_library_create_list
import tachiyomi.i18n.verse_library_discover_titles
import tachiyomi.i18n.verse_library_done
import tachiyomi.i18n.verse_library_download_next
import tachiyomi.i18n.verse_library_empty_sentence
import tachiyomi.i18n.verse_library_error_sentence
import tachiyomi.i18n.verse_library_filter
import tachiyomi.i18n.verse_library_filter_favorites
import tachiyomi.i18n.verse_library_filter_reading
import tachiyomi.i18n.verse_library_identify_failed
import tachiyomi.i18n.verse_library_identify_failed_soft
import tachiyomi.i18n.verse_library_identifying
import tachiyomi.i18n.verse_library_list_hidden
import tachiyomi.i18n.verse_library_list_hidden_filter
import tachiyomi.i18n.verse_library_list_hidden_search
import tachiyomi.i18n.verse_library_list_keep_hidden
import tachiyomi.i18n.verse_library_list_show
import tachiyomi.i18n.verse_library_list_will_show
import tachiyomi.i18n.verse_library_lists_showing
import tachiyomi.i18n.verse_library_lists_title
import tachiyomi.i18n.verse_library_manage_downloads
import tachiyomi.i18n.verse_library_more_options
import tachiyomi.i18n.verse_library_new_list_hint
import tachiyomi.i18n.verse_library_no_results_sentence
import tachiyomi.i18n.verse_library_progress_short
import tachiyomi.i18n.verse_library_random_title
import tachiyomi.i18n.verse_library_remove
import tachiyomi.i18n.verse_library_remove_confirm_many
import tachiyomi.i18n.verse_library_remove_confirm_one
import tachiyomi.i18n.verse_library_removed_count
import tachiyomi.i18n.verse_library_retry
import tachiyomi.i18n.verse_library_search_hidden_lists
import tachiyomi.i18n.verse_library_search_hint
import tachiyomi.i18n.verse_library_search_type_hidden
import tachiyomi.i18n.verse_library_see_your_titles
import tachiyomi.i18n.verse_library_select
import tachiyomi.i18n.verse_library_select_titles
import tachiyomi.i18n.verse_library_selected_count
import tachiyomi.i18n.verse_library_selected_hidden
import tachiyomi.i18n.verse_library_selected_list_a11y
import tachiyomi.i18n.verse_library_show_all
import tachiyomi.i18n.verse_library_storage_summary
import tachiyomi.i18n.verse_library_tier_hidden_count
import tachiyomi.i18n.verse_library_tier_hidden_one
import tachiyomi.i18n.verse_library_titles_all_lists
import tachiyomi.i18n.verse_library_titles_all_lists_one
import tachiyomi.i18n.verse_library_titles_hidden_lists
import tachiyomi.i18n.verse_library_titles_in_list
import tachiyomi.i18n.verse_library_titles_in_list_one
import tachiyomi.i18n.verse_library_type_empty_sentence
import tachiyomi.i18n.verse_library_type_hidden_lists
import tachiyomi.i18n.verse_library_undo
import tachiyomi.i18n.verse_library_unread_count
import tachiyomi.i18n.work_type_anime
import tachiyomi.i18n.work_type_manga
import tachiyomi.i18n.work_type_manhwa
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.TextButton
import tachiyomi.presentation.core.i18n.stringResource

/**
 * Verse's Library: every saved anime and manga title in one covers grid.
 * A beginner should understand this screen in three seconds: a search box,
 * plain filter chips, big covers, and one obvious action when it is empty.
 * Every control carries a text label; there are no mystery icons.
 */
data object UnifiedLibraryTab : Tab {

    override val options: TabOptions
        @Composable
        get() = TabOptions(
            index = 2u,
            title = stringResource(MR.strings.label_library),
            icon = null,
        )

    private val requestScrollTopEvent = kotlinx.coroutines.channels.Channel<Unit>(
        kotlinx.coroutines.channels.Channel.CONFLATED,
    )

    private val queryEvent = kotlinx.coroutines.channels.Channel<String>()

    suspend fun search(query: String) = queryEvent.send(query)

    override suspend fun onReselect(navigator: Navigator) {
        requestScrollTopEvent.send(Unit)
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
        val gridState = rememberLazyGridState()
        var showFilterSheet by rememberSaveable { mutableStateOf(false) }
        // A fresh session per opening: staged choices survive
        // rotation inside one opening, never leak into the next.
        var filterSheetSession by rememberSaveable { mutableStateOf(0) }
        var showOverflowMenu by remember { mutableStateOf(false) }
        var showTierDialog by rememberSaveable { mutableStateOf(false) }
        var showDownloadDialog by rememberSaveable { mutableStateOf(false) }
        var selectedCategoryKey by rememberSaveable { mutableStateOf<String?>(null) }

        // -1 when the picked list is hidden by the current
        // search/filter: the screen then says so instead of
        // silently showing the first list. No pick yet (null key)
        // means the first list, never the hidden-list state.
        val selectedPageIndex = state.pages
            .indexOfFirst { it.category.key == selectedCategoryKey }
        val effectivePageIndex = selectedPageIndex.takeIf { it >= 0 } ?: 0

        // The picked list as it exists before search/filter hiding;
        // drives the list chip and the scoped count subtitle. Only
        // a non-default list is named: the common case stays clean.
        val selectedListPage = state.allPages
            .firstOrNull { it.category.key == selectedCategoryKey }
            ?.takeIf { !it.category.isSystem }

        LaunchedEffect(effectivePageIndex) {
            screenModel.activePageIndex = effectivePageIndex
        }

        // A saved list can vanish (deleted or hidden elsewhere): say so
        // and fall back to the first list instead of silently jumping.
        // A list that only vanished from the filtered pages still
        // exists; it is not "gone".
        val categoryGoneText = stringResource(MR.strings.verse_library_category_gone)
        LaunchedEffect(state.allPages, selectedCategoryKey) {
            val key = selectedCategoryKey
            if (key != null &&
                state.allPages.isNotEmpty() &&
                state.allPages.none { it.category.key == key }
            ) {
                selectedCategoryKey = state.allPages.first().category.key
                snackbarHostState.showSnackbar(categoryGoneText)
            }
        }

        val undoText = stringResource(MR.strings.verse_library_undo)
        LaunchedEffect(state.removedSelection) {
            val removed = state.removedSelection ?: return@LaunchedEffect
            val result = snackbarHostState.showSnackbar(
                message = context.stringResource(
                    MR.strings.verse_library_removed_count,
                    removed.count,
                ),
                actionLabel = undoText,
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) {
                screenModel.undoRemove()
            } else {
                // Only this snackbar's own undo expires; a newer
                // remove may have added titles to the pending undo.
                screenModel.consumeRemovedSelection(removed)
            }
        }

        val actionFailedText = stringResource(MR.strings.verse_library_action_failed)
        LaunchedEffect(state.actionError) {
            if (state.actionError) {
                snackbarHostState.showSnackbar(actionFailedText)
                screenModel.consumeActionError()
            }
        }

        LaunchedEffect(Unit) {
            requestScrollTopEvent.receiveAsFlow().collect {
                gridState.animateScrollToItem(0)
            }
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
                    } else {
                        snackbarHostState.showSnackbar(
                            context.stringResource(AYMR.strings.no_next_episode),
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

        val openDiscover: () -> Unit = {
            scope.launch { HomeScreen.openTab(HomeScreen.Tab.Browse()) }
        }

        val visibleSelectedCount = state.pages
            .flatMap { it.entries }
            .count { it.key in state.selection }
        val hiddenSelectedCount = state.selection.size - visibleSelectedCount

        // The selection chrome is budgeted against this
        // Scaffold's own height, not the window: the shell's
        // navigation bar sits below the Scaffold, so the
        // window overstates the room the two selection bars
        // share by the nav bar's height, and the Scaffold
        // measures both bars against its height without
        // reserving the bottom one. The constraints here are
        // the Scaffold's exact bounds (the shell hands the
        // tab the window minus its nav bar), known at first
        // composition; the bottom bar's laid-out height is
        // measured below and gates the top bar's cap, so no
        // frame budgets against a guessed reserve.
        var bottomBarHeightPx by remember(state.selectionMode) { mutableIntStateOf(0) }
        // The header rows' measured heights live here, above
        // the Scaffold, because the selection chrome plan
        // budgets the top bar against the header's minimum
        // height too: the grid sits below the header inside
        // the content area, so reserving only a bare 48dp
        // for the content let a wrapping count grow into
        // the header's room and starve the grid below 48dp
        // in cells where the minimum chrome plus the
        // minimum header still left it a full slice. The
        // rows report their laid-out heights from inside
        // the content below; until the first measurements
        // land the plan caps the top bar at its minimum
        // configuration, so no frame budgets against a
        // guessed header. The -1 sentinels distinguish
        // "measured as zero" (row absent) from "not
        // measured yet".
        var statusStackHeightPx by remember { mutableIntStateOf(0) }
        var filterRowHeightPx by remember { mutableIntStateOf(0) }
        var searchHeightPx by remember { mutableIntStateOf(0) }
        var preStatusHeightPx by remember { mutableIntStateOf(-1) }
        var chipHeightPx by remember { mutableIntStateOf(-1) }
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val headerDensity = LocalDensity.current
            val failedMeasurer = rememberTextMeasurer()
            val failedMessageText = stringResource(
                MR.strings.verse_library_identify_failed,
            )
            val failedRetryText = stringResource(
                MR.strings.verse_library_retry,
            )
            val failedMessageStyle = MaterialTheme.typography.bodySmall
            val failedRetryStyle = MaterialTheme.typography.labelLarge
            val failedLayoutDirection = LocalLayoutDirection.current
            val failedRowWidthPx = with(headerDensity) {
                (maxWidth - VerseSpacing.screen * 2).roundToPx()
            }
            val failedMinPlan = remember(
                failedMessageText,
                failedRetryText,
                failedRowWidthPx,
                failedMeasurer,
                headerDensity.density,
                headerDensity.fontScale,
                failedLayoutDirection,
                failedMessageStyle,
                failedRetryStyle,
            ) {
                identifyFailedPlan(
                    measurer = failedMeasurer,
                    density = headerDensity,
                    layoutDirection = failedLayoutDirection,
                    messageText = failedMessageText,
                    retryText = failedRetryText,
                    messageStyle = failedMessageStyle,
                    retryStyle = failedRetryStyle,
                    rowWidthPx = failedRowWidthPx,
                    maxRowHeight = 0.dp,
                )
            }
            // The header's minimum height: the search block
            // without its hint (the hint shows only where it
            // still leaves the grid its floor, so it never
            // needs reserving), the filter row's measured
            // height, and the status stack's floor (the rows
            // above and below the failed row plus the failed
            // row's minimum configuration — the stack is
            // capped at that floor and scrolls, so it can
            // never take less, and its cap leaves the grid
            // its floor whenever the content leaves room).
            val headerMinMeasured = searchHeightPx > 0 &&
                filterRowHeightPx > 0 &&
                preStatusHeightPx >= 0 &&
                chipHeightPx >= 0
            val headerMinPx = if (headerMinMeasured) {
                val fieldPx = with(headerDensity) {
                    maxOf(56.dp, (21 * headerDensity.fontScale + 32).dp).roundToPx()
                }
                val failedFloorPx = if (state.failedTypeIds.isNotEmpty()) {
                    with(headerDensity) { failedMinPlan.minRowHeight.roundToPx() }
                } else {
                    0
                }
                with(headerDensity) { 16.dp.roundToPx() } +
                    fieldPx +
                    filterRowHeightPx +
                    preStatusHeightPx +
                    chipHeightPx +
                    failedFloorPx
            } else {
                0
            }
            val chromePlan = if (state.selectionMode) {
                selectionChromePlan(
                    selectedCount = state.selection.size,
                    hiddenCount = hiddenSelectedCount,
                    scaffoldWidth = maxWidth,
                    scaffoldHeight = maxHeight,
                    measuredBottomPx = bottomBarHeightPx,
                    headerMinPx = headerMinPx,
                    headerMeasured = headerMinMeasured,
                )
            } else {
                null
            }
            Scaffold(
                topBar = {
                    if (state.selectionMode) {
                        SelectionTopBar(
                            selectedCount = state.selection.size,
                            hiddenCount = hiddenSelectedCount,
                            sideBySide = chromePlan?.sideBySide ?: true,
                            actionsStacked = chromePlan?.topActionsStacked ?: false,
                            topScrollable = chromePlan?.topScrollable ?: false,
                            topCap = chromePlan?.topCap ?: Dp.Infinity,
                            onSelectAll = {
                                if (selectedCategoryKey != null && selectedPageIndex < 0) {
                                    // The picked list is hidden by the
                                    // current search/filter: say so
                                    // instead of selecting page 0.
                                    scope.launch {
                                        snackbarHostState.showSnackbar(
                                            context.stringResource(
                                                if (state.searchQuery.isNullOrBlank()) {
                                                    MR.strings.verse_library_list_hidden_filter
                                                } else {
                                                    MR.strings.verse_library_list_hidden_search
                                                },
                                            ),
                                        )
                                    }
                                } else {
                                    screenModel.selectAll(effectivePageIndex)
                                }
                            },
                            onDone = screenModel::clearSelection,
                        )
                    } else {
                        TopAppBar(
                            title = {
                                Column {
                                    Text(
                                        text = stringResource(MR.strings.label_library),
                                        style = MaterialTheme.typography.headlineMedium,
                                        maxLines = 1,
                                    )
                                    if (state.totalCount > 0) {
                                        // The count names its scope: the
                                        // picked list's own size when a
                                        // non-default list is showing,
                                        // otherwise every list's total.
                                        Text(
                                            text = when {
                                                selectedListPage != null -> {
                                                    val listCount = selectedListPage.totalCount
                                                    if (listCount == 1) {
                                                        stringResource(
                                                            MR.strings.verse_library_titles_in_list_one,
                                                        )
                                                    } else {
                                                        stringResource(
                                                            MR.strings.verse_library_titles_in_list,
                                                            listCount,
                                                        )
                                                    }
                                                }

                                                state.totalCount == 1 -> stringResource(
                                                    MR.strings.verse_library_titles_all_lists_one,
                                                )

                                                else -> stringResource(
                                                    MR.strings.verse_library_titles_all_lists,
                                                    state.totalCount,
                                                )
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            },
                            actions = {
                                if (state.totalCount > 0) {
                                    Box {
                                        IconButton(onClick = { showOverflowMenu = true }) {
                                            Icon(
                                                imageVector = Icons.Outlined.MoreVert,
                                                contentDescription = stringResource(
                                                    MR.strings.verse_library_more_options,
                                                ),
                                            )
                                        }
                                        DropdownMenu(
                                            expanded = showOverflowMenu,
                                            onDismissRequest = { showOverflowMenu = false },
                                        ) {
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = stringResource(
                                                            MR.strings.verse_library_select_titles,
                                                        ),
                                                    )
                                                },
                                                leadingIcon = {
                                                    Icon(
                                                        imageVector = Icons.Outlined.SelectAll,
                                                        contentDescription = null,
                                                    )
                                                },
                                                onClick = {
                                                    showOverflowMenu = false
                                                    screenModel.startSelection()
                                                },
                                            )
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = stringResource(
                                                            MR.strings.check_for_updates,
                                                        ),
                                                    )
                                                },
                                                leadingIcon = {
                                                    Icon(
                                                        imageVector = Icons.Outlined.Refresh,
                                                        contentDescription = null,
                                                    )
                                                },
                                                onClick = {
                                                    showOverflowMenu = false
                                                    onClickRefresh()
                                                },
                                            )
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = stringResource(
                                                            MR.strings.verse_library_random_title,
                                                        ),
                                                    )
                                                },
                                                leadingIcon = {
                                                    Icon(
                                                        imageVector = Icons.Outlined.Shuffle,
                                                        contentDescription = null,
                                                    )
                                                },
                                                onClick = {
                                                    showOverflowMenu = false
                                                    if (selectedCategoryKey != null &&
                                                        selectedPageIndex < 0
                                                    ) {
                                                        scope.launch {
                                                            snackbarHostState.showSnackbar(
                                                                context.stringResource(
                                                                    if (state.searchQuery
                                                                            .isNullOrBlank()
                                                                    ) {
                                                                        MR.strings
                                                                            .verse_library_list_hidden_filter
                                                                    } else {
                                                                        MR.strings
                                                                            .verse_library_list_hidden_search
                                                                    },
                                                                ),
                                                            )
                                                        }
                                                    } else {
                                                        val random = screenModel.getRandomEntry(
                                                            effectivePageIndex,
                                                        )
                                                        if (random != null) {
                                                            openEntry(random)
                                                        } else {
                                                            scope.launch {
                                                                snackbarHostState.showSnackbar(
                                                                    context.stringResource(
                                                                        MR.strings
                                                                            .information_no_entries_found,
                                                                    ),
                                                                )
                                                            }
                                                        }
                                                    }
                                                },
                                            )
                                        }
                                    }
                                }
                            },
                        )
                    }
                },
                bottomBar = {
                    if (state.selectionMode) {
                        SelectionBottomBar(
                            enabled = state.selection.isNotEmpty(),
                            stacked = chromePlan?.bottomStacked ?: false,
                            maxHeight = chromePlan?.bottomCap,
                            onHeightChanged = { bottomBarHeightPx = it },
                            onCategories = screenModel::openChangeCategoryDialog,
                            onDownload = { showDownloadDialog = true },
                            onMarkRead = { screenModel.markSelectionRead(true) },
                            onMarkUnread = { screenModel.markSelectionRead(false) },
                            onRemove = screenModel::openDeleteDialog,
                        )
                    }
                },
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            ) { contentPadding ->
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(contentPadding),
                ) {
                    val contentHeight = maxHeight
                    Column(modifier = Modifier.fillMaxSize()) {
                        when {
                            state.isLoading -> {
                                Box(modifier = Modifier.weight(1f)) {
                                    LibrarySkeleton()
                                }
                            }

                            state.hasError -> {
                                LibraryTerminalState {
                                    ErrorState(
                                        message = stringResource(MR.strings.verse_library_error_sentence),
                                        onRetry = screenModel::retry,
                                        retryLabel = stringResource(MR.strings.verse_library_retry),
                                    )
                                }
                            }

                            state.isLibraryEmpty -> {
                                LibraryTerminalState {
                                    EmptyState(
                                        message = stringResource(MR.strings.verse_library_empty_sentence),
                                        actionLabel = stringResource(MR.strings.verse_library_discover_titles),
                                        onAction = openDiscover,
                                        icon = Icons.Outlined.LibraryBooks,
                                    )
                                }
                            }

                            else -> {
                                // The search hint's visibility plan is fed
                                // the header rows' measured heights, not a
                                // fixed reserve: the status stack's real
                                // height varies with locale, font scale,
                                // width and which rows are present (a tier
                                // notice plus the list chip alone outgrew
                                // the old 120dp reserve), so any constant
                                // either starved the list under a shown
                                // hint or hid the hint where it would have
                                // fit. Both rows below report their laid-out
                                // height here, and the hint waits for the
                                // first measurement whenever rows are
                                // present, so no frame plans against a
                                // guessed reserve.
                                // The failed row's height cap is fed
                                // the header rows' measured heights
                                // too (search block, the status rows
                                // above it, the list chip below it),
                                // so the row is bounded by what the
                                // real header leaves the list. The
                                // measured heights themselves are
                                // hoisted above the Scaffold, where
                                // the selection chrome plan budgets
                                // against the header's minimum.
                                val hasStatusRows = (
                                    state.hiddenAdultCount > 0 &&
                                        !state.isAllHiddenByTier &&
                                        state.extensionsReady
                                    ) ||
                                    state.identifyingIds.isNotEmpty() ||
                                    state.failedTypeIds.isNotEmpty() ||
                                    state.softFailedTypeIds.isNotEmpty() ||
                                    selectedListPage != null
                                val headerMeasured = filterRowHeightPx > 0 &&
                                    (!hasStatusRows || statusStackHeightPx > 0)
                                val failedCapMeasured = searchHeightPx > 0 &&
                                    filterRowHeightPx > 0 &&
                                    preStatusHeightPx >= 0 &&
                                    (selectedListPage == null || chipHeightPx >= 0)
                                // The status stack is capped at
                                // what the measured search block
                                // and filter row leave the list
                                // above its 48dp floor, floored
                                // at the stack's minimum (the
                                // rows above and below the
                                // failed row plus its minimum
                                // configuration); past the cap
                                // the stack scrolls, so Retry
                                // stays reachable and the list
                                // keeps its floor wherever the
                                // minimum header physically
                                // leaves room. Until the first
                                // measurements land the stack is
                                // uncapped and the failed row
                                // holds its minimum. The failed
                                // row's minimum plan is hoisted
                                // above the Scaffold with the
                                // header measurements.
                                val failedFloor = if (state.failedTypeIds.isNotEmpty()) {
                                    failedMinPlan.minRowHeight
                                } else {
                                    0.dp
                                }
                                val statusCap = if (failedCapMeasured) {
                                    with(headerDensity) {
                                        val preDp = preStatusHeightPx.toDp()
                                        val chipDp = if (selectedListPage != null) {
                                            chipHeightPx.toDp()
                                        } else {
                                            0.dp
                                        }
                                        maxOf(
                                            contentHeight -
                                                searchHeightPx.toDp() -
                                                filterRowHeightPx.toDp() -
                                                48.dp,
                                            preDp + chipDp + failedFloor,
                                        )
                                    }
                                } else {
                                    Dp.Infinity
                                }
                                // The hint plan reserves the stack
                                // height the shown-hint cap would
                                // leave it, not the height measured
                                // under the omitted hint (whose
                                // taller cap lets the stack grow):
                                // the floor below is the cap's
                                // search-independent minimum, so
                                // the plan's reserve is the smaller
                                // of the measured stack and the
                                // shown-state cap. The hint also
                                // waits for the cap's own first
                                // measurements whenever status rows
                                // are present, so no frame plans
                                // against an unmeasured floor.
                                val statusFloor = if (failedCapMeasured) {
                                    with(headerDensity) {
                                        val preDp = preStatusHeightPx.toDp()
                                        val chipDp = if (selectedListPage != null) {
                                            chipHeightPx.toDp()
                                        } else {
                                            0.dp
                                        }
                                        preDp + chipDp + failedFloor
                                    }
                                } else {
                                    0.dp
                                }
                                val hintGate = headerMeasured &&
                                    (!hasStatusRows || failedCapMeasured)
                                val failedPlan = remember(
                                    failedMinPlan,
                                    statusCap,
                                    preStatusHeightPx,
                                    chipHeightPx,
                                    selectedListPage,
                                    failedCapMeasured,
                                ) {
                                    if (!failedCapMeasured) {
                                        failedMinPlan
                                    } else {
                                        with(headerDensity) {
                                            val preDp = preStatusHeightPx.toDp()
                                            val chipDp = if (selectedListPage != null) {
                                                chipHeightPx.toDp()
                                            } else {
                                                0.dp
                                            }
                                            identifyFailedPlan(
                                                measurer = failedMeasurer,
                                                density = headerDensity,
                                                layoutDirection = failedLayoutDirection,
                                                messageText = failedMessageText,
                                                retryText = failedRetryText,
                                                messageStyle = failedMessageStyle,
                                                retryStyle = failedRetryStyle,
                                                rowWidthPx = failedRowWidthPx,
                                                maxRowHeight = statusCap - preDp - chipDp,
                                            )
                                        }
                                    }
                                }
                                Box(
                                    modifier = Modifier.onSizeChanged {
                                        searchHeightPx = it.height
                                    },
                                ) {
                                    LibrarySearchField(
                                        query = state.searchQuery.orEmpty(),
                                        onQueryChange = { screenModel.search(it.ifBlank { null }) },
                                        statusReserve = with(headerDensity) {
                                            statusStackHeightPx.toDp()
                                        },
                                        statusFloor = statusFloor,
                                        filterHeight = with(headerDensity) {
                                            filterRowHeightPx.toDp()
                                        },
                                        headerMeasured = hintGate,
                                    )
                                }
                                Box(
                                    modifier = Modifier.onSizeChanged {
                                        filterRowHeightPx = it.height
                                    },
                                ) {
                                    LibraryFilterRow(
                                        selected = state.typeFilter,
                                        selectedStatus = state.statusFilter,
                                        filterActive = state.sortMode != MangaLibrarySort.default ||
                                            state.allPages.firstOrNull {
                                                it.category.key == selectedCategoryKey
                                            }?.category?.isSystem == false,
                                        onSelect = screenModel::setTypeFilter,
                                        onSelectStatus = screenModel::setStatusFilter,
                                        onFilterClick = {
                                            filterSheetSession += 1
                                            showFilterSheet = true
                                        },
                                        onSelectClick = screenModel::startSelection,
                                    )
                                }
                                // Status rows animate their size change so
                                // the grid below glides instead of jumping
                                // when a row arrives or leaves. Identifying
                                // progress and a failed Retry can both be
                                // true at once; the Retry must stay reachable
                                // while a pass runs, so the rows stack
                                // instead of hiding each other. The size
                                // reporter sits outside the size animation,
                                // so the hint plan always reserves the
                                // height the stack actually takes from the
                                // list at each frame.
                                Column(
                                    modifier = Modifier
                                        .onSizeChanged { statusStackHeightPx = it.height }
                                        .heightIn(max = statusCap)
                                        .animateContentSize()
                                        .verticalScroll(rememberScrollState()),
                                ) {
                                    Box(
                                        modifier = Modifier.onSizeChanged {
                                            preStatusHeightPx = it.height
                                        },
                                    ) {
                                        Column {
                                            if (state.hiddenAdultCount > 0 &&
                                                !state.isAllHiddenByTier
                                            ) {
                                                VerseTierHiddenNotice(
                                                    hiddenCount = state.hiddenAdultCount,
                                                    onChangeSetting = { showTierDialog = true },
                                                    extensionsReady = state.extensionsReady,
                                                )
                                            }
                                            if (state.identifyingIds.isNotEmpty()) {
                                                IdentifyingRow()
                                            }
                                        }
                                    }
                                    if (state.failedTypeIds.isNotEmpty()) {
                                        IdentifyFailedRow(
                                            onRetry = screenModel::retryTypeResolution,
                                            plan = failedPlan,
                                        )
                                    } else if (state.softFailedTypeIds.isNotEmpty()) {
                                        IdentifySoftFailedRow(
                                            onRetry = screenModel::retryTypeResolution,
                                        )
                                    }
                                    Box(
                                        modifier = Modifier.onSizeChanged {
                                            chipHeightPx = it.height
                                        },
                                    ) {
                                        if (selectedListPage != null) {
                                            SelectedListChip(
                                                listName = selectedListPage.category.displayName,
                                                onDismiss = {
                                                    selectedCategoryKey = state.allPages
                                                        .firstOrNull { it.category.isSystem }
                                                        ?.category?.key
                                                },
                                            )
                                        }
                                    }
                                }
                                // Null key = no pick yet: show the first
                                // list. The page==null empty state below is
                                // only for a picked list the current
                                // search/filter hides.
                                val page = if (selectedCategoryKey == null) {
                                    state.pages.firstOrNull()
                                } else {
                                    state.pages.getOrNull(selectedPageIndex)
                                }
                                val anyEntries = state.pages.any { it.entries.isNotEmpty() }
                                val firstNonEmptyPage = state.pages
                                    .firstOrNull { it.entries.isNotEmpty() }
                                val searchActive = !state.searchQuery.isNullOrBlank()
                                val jumpToTitles: () -> Unit = {
                                    firstNonEmptyPage?.let { target ->
                                        selectedCategoryKey = target.category.key
                                    }
                                }
                                when {
                                    state.isAllHiddenByTier && !state.extensionsReady -> {
                                        // Pre-init the hidden count is
                                        // computed against fail-closed
                                        // warnings and spikes before
                                        // settling: show loading, not
                                        // a wrong count.
                                        Box(modifier = Modifier.weight(1f)) {
                                            LibrarySkeleton()
                                        }
                                    }

                                    state.isAllHiddenByTier -> {
                                        LibraryTerminalState {
                                            LibraryEmptyState(
                                                message = if (state.hiddenAdultCount == 1) {
                                                    stringResource(
                                                        MR.strings.verse_library_tier_hidden_one,
                                                    )
                                                } else {
                                                    stringResource(
                                                        MR.strings.verse_library_tier_hidden_count,
                                                        state.hiddenAdultCount,
                                                    )
                                                },
                                                primaryLabel = stringResource(
                                                    MR.strings.verse_discover_change_content_setting,
                                                ),
                                                onPrimary = { showTierDialog = true },
                                                icon = Icons.Outlined.FilterAlt,
                                            )
                                        }
                                    }

                                    !anyEntries && searchActive && !state.searchMatchesExist -> {
                                        LibraryTerminalState {
                                            if (state.searchMatchesInHiddenLists) {
                                                // Matches exist, but only
                                                // in lists the user hid:
                                                // say so and lead to the
                                                // lists instead of claiming
                                                // nothing matches.
                                                LibraryEmptyState(
                                                    message = stringResource(
                                                        MR.strings
                                                            .verse_library_search_hidden_lists,
                                                    ),
                                                    primaryLabel = stringResource(
                                                        MR.strings.verse_library_see_your_titles,
                                                    ),
                                                    onPrimary = {
                                                        filterSheetSession += 1
                                                        showFilterSheet = true
                                                    },
                                                    secondaryLabel = stringResource(
                                                        MR.strings.verse_library_clear_search,
                                                    ),
                                                    onSecondary = { screenModel.search(null) },
                                                    icon = Icons.Outlined.Search,
                                                )
                                            } else {
                                                EmptyState(
                                                    message = stringResource(
                                                        MR.strings.verse_library_no_results_sentence,
                                                    ),
                                                    actionLabel = stringResource(
                                                        MR.strings.verse_library_clear_search,
                                                    ),
                                                    onAction = { screenModel.search(null) },
                                                    icon = Icons.Outlined.Search,
                                                )
                                            }
                                        }
                                    }

                                    !anyEntries && searchActive -> {
                                        // Matches exist, but the type chip
                                        // hides every one of them.
                                        LibraryTerminalState {
                                            LibraryEmptyState(
                                                message = stringResource(
                                                    MR.strings.verse_library_search_type_hidden,
                                                ),
                                                primaryLabel = stringResource(
                                                    MR.strings.verse_library_show_all,
                                                ),
                                                onPrimary = {
                                                    screenModel.setTypeFilter(
                                                        UnifiedLibraryScreenModel.LibraryTypeFilter.ALL,
                                                    )
                                                    screenModel.setStatusFilter(
                                                        UnifiedLibraryLogic.StatusFilter.ALL,
                                                    )
                                                },
                                                secondaryLabel = stringResource(
                                                    MR.strings.verse_library_clear_search,
                                                ),
                                                onSecondary = { screenModel.search(null) },
                                                icon = Icons.Outlined.FilterAlt,
                                            )
                                        }
                                    }

                                    !anyEntries &&
                                        state.typeFilter ==
                                        UnifiedLibraryScreenModel.LibraryTypeFilter.ALL &&
                                        state.statusFilter ==
                                        UnifiedLibraryLogic.StatusFilter.ALL -> {
                                        LibraryTerminalState {
                                            if (state.typeMatchesInHiddenLists) {
                                                // No type filter is hiding
                                                // anything: the titles sit
                                                // in hidden lists. Lead to
                                                // the lists, not Discover.
                                                LibraryEmptyState(
                                                    message = stringResource(
                                                        MR.strings
                                                            .verse_library_titles_hidden_lists,
                                                    ),
                                                    primaryLabel = stringResource(
                                                        MR.strings.verse_library_see_your_titles,
                                                    ),
                                                    onPrimary = {
                                                        filterSheetSession += 1
                                                        showFilterSheet = true
                                                    },
                                                    secondaryLabel = stringResource(
                                                        MR.strings.verse_library_discover_titles,
                                                    ),
                                                    onSecondary = openDiscover,
                                                    icon = Icons.Outlined.LibraryBooks,
                                                )
                                            } else {
                                                // Truly empty: no titles in
                                                // hidden lists either, so
                                                // Discover leads and the
                                                // lists sheet stays
                                                // secondary.
                                                LibraryEmptyState(
                                                    message = stringResource(
                                                        MR.strings
                                                            .verse_library_category_empty_sentence,
                                                    ),
                                                    primaryLabel = stringResource(
                                                        MR.strings.verse_library_discover_titles,
                                                    ),
                                                    onPrimary = openDiscover,
                                                    secondaryLabel = stringResource(
                                                        MR.strings.verse_library_see_your_titles,
                                                    ),
                                                    onSecondary = {
                                                        filterSheetSession += 1
                                                        showFilterSheet = true
                                                    },
                                                    icon = Icons.Outlined.LibraryBooks,
                                                )
                                            }
                                        }
                                    }

                                    !anyEntries -> {
                                        LibraryTerminalState {
                                            if (state.typeMatchesInHiddenLists) {
                                                // Titles of this type
                                                // exist, but only in
                                                // hidden lists.
                                                LibraryEmptyState(
                                                    message = stringResource(
                                                        MR.strings
                                                            .verse_library_type_hidden_lists,
                                                    ),
                                                    primaryLabel = stringResource(
                                                        MR.strings.verse_library_see_your_titles,
                                                    ),
                                                    onPrimary = {
                                                        filterSheetSession += 1
                                                        showFilterSheet = true
                                                    },
                                                    secondaryLabel = stringResource(
                                                        MR.strings.verse_library_show_all,
                                                    ),
                                                    onSecondary = {
                                                        screenModel.setTypeFilter(
                                                            UnifiedLibraryScreenModel
                                                                .LibraryTypeFilter.ALL,
                                                        )
                                                        screenModel.setStatusFilter(
                                                            UnifiedLibraryLogic.StatusFilter.ALL,
                                                        )
                                                    },
                                                    icon = Icons.Outlined.FilterAlt,
                                                )
                                            } else {
                                                EmptyState(
                                                    message = stringResource(
                                                        MR.strings.verse_library_type_empty_sentence,
                                                    ),
                                                    actionLabel = stringResource(
                                                        MR.strings.verse_library_show_all,
                                                    ),
                                                    onAction = {
                                                        screenModel.setTypeFilter(
                                                            UnifiedLibraryScreenModel
                                                                .LibraryTypeFilter.ALL,
                                                        )
                                                        screenModel.setStatusFilter(
                                                            UnifiedLibraryLogic.StatusFilter.ALL,
                                                        )
                                                    },
                                                    icon = Icons.Outlined.FilterAlt,
                                                )
                                            }
                                        }
                                    }

                                    page == null -> {
                                        // The picked list exists but the
                                        // current search/filter hides it:
                                        // name the actual cause and offer
                                        // the matching way back.
                                        val pickedKey = selectedCategoryKey
                                        val typeHidPickedList = !searchActive ||
                                            (
                                                pickedKey != null &&
                                                    pickedKey in state.pagesWithSearchMatches
                                                )
                                        LibraryTerminalState {
                                            if (typeHidPickedList) {
                                                LibraryEmptyState(
                                                    message = stringResource(
                                                        MR.strings.verse_library_list_hidden_filter,
                                                    ),
                                                    primaryLabel = stringResource(
                                                        MR.strings.verse_library_show_all,
                                                    ),
                                                    onPrimary = {
                                                        screenModel.setTypeFilter(
                                                            UnifiedLibraryScreenModel
                                                                .LibraryTypeFilter.ALL,
                                                        )
                                                    },
                                                    secondaryLabel = if (firstNonEmptyPage != null) {
                                                        stringResource(
                                                            MR.strings.verse_library_see_your_titles,
                                                        )
                                                    } else {
                                                        null
                                                    },
                                                    onSecondary = if (firstNonEmptyPage != null) {
                                                        jumpToTitles
                                                    } else {
                                                        null
                                                    },
                                                    icon = Icons.Outlined.FilterAlt,
                                                )
                                            } else {
                                                LibraryEmptyState(
                                                    message = stringResource(
                                                        MR.strings.verse_library_list_hidden_search,
                                                    ),
                                                    primaryLabel = stringResource(
                                                        MR.strings.verse_library_see_your_titles,
                                                    ),
                                                    onPrimary = jumpToTitles,
                                                    secondaryLabel = stringResource(
                                                        MR.strings.verse_library_clear_search,
                                                    ),
                                                    onSecondary = { screenModel.search(null) },
                                                    icon = Icons.Outlined.Search,
                                                )
                                            }
                                        }
                                    }

                                    page.entries.isEmpty() -> {
                                        LibraryTerminalState {
                                            if (firstNonEmptyPage != null &&
                                                firstNonEmptyPage.category.key != page.category.key
                                            ) {
                                                // This list is empty but the
                                                // user's titles are in other
                                                // lists: lead there first.
                                                LibraryEmptyState(
                                                    message = stringResource(
                                                        MR.strings
                                                            .verse_library_category_empty_sentence,
                                                    ),
                                                    primaryLabel = stringResource(
                                                        MR.strings.verse_library_see_your_titles,
                                                    ),
                                                    onPrimary = jumpToTitles,
                                                    secondaryLabel = stringResource(
                                                        MR.strings.verse_library_discover_titles,
                                                    ),
                                                    onSecondary = openDiscover,
                                                    icon = Icons.Outlined.LibraryBooks,
                                                )
                                            } else {
                                                EmptyState(
                                                    message = stringResource(
                                                        MR.strings
                                                            .verse_library_category_empty_sentence,
                                                    ),
                                                    actionLabel = stringResource(
                                                        MR.strings.verse_library_discover_titles,
                                                    ),
                                                    onAction = openDiscover,
                                                    icon = Icons.Outlined.LibraryBooks,
                                                )
                                            }
                                        }
                                    }

                                    else -> {
                                        LazyVerticalGrid(
                                            state = gridState,
                                            columns = GridCells.Adaptive(110.dp),
                                            contentPadding = PaddingValues(
                                                start = VerseSpacing.screen,
                                                end = VerseSpacing.screen,
                                                top = VerseSpacing.sm,
                                                bottom = VerseSpacing.xl,
                                            ),
                                            horizontalArrangement = Arrangement.spacedBy(
                                                VerseSpacing.coverGap,
                                            ),
                                            verticalArrangement = Arrangement.spacedBy(VerseSpacing.lg),
                                            modifier = Modifier
                                                .weight(1f)
                                                .fillMaxWidth(),
                                        ) {
                                            if (
                                                !state.selectionMode &&
                                                (
                                                    state.downloadedTitlesCount > 0 ||
                                                        state.statusFilter ==
                                                        UnifiedLibraryLogic.StatusFilter.DOWNLOADED
                                                    )
                                            ) {
                                                item(
                                                    key = "verse_library_storage_summary",
                                                    span = { GridItemSpan(maxLineSpan) },
                                                ) {
                                                    LibraryStorageSummaryCard(
                                                        downloadedTitlesCount = state.downloadedTitlesCount,
                                                        totalDownloadedBytes = state.totalDownloadedBytes,
                                                        onManageClick = { navigator.push(VerseDownloadsScreen()) },
                                                    )
                                                }
                                            }
                                            items(page.entries, key = { it.key }) { entry ->
                                                VerseLibraryCard(
                                                    entry = entry,
                                                    isSelected = entry.key in state.selection,
                                                    inSelectionMode = state.selectionMode,
                                                    isIdentifying = entry.manga?.manga?.id
                                                        ?.let { it in state.identifyingIds } == true,
                                                    score = state.scores[entry.key],
                                                    onClick = {
                                                        if (state.selectionMode) {
                                                            screenModel.toggleSelection(entry)
                                                        } else {
                                                            openEntry(entry)
                                                        }
                                                    },
                                                    onLongClick = {
                                                        screenModel.toggleSelection(entry)
                                                        haptic.performHapticFeedback(
                                                            HapticFeedbackType.LongPress,
                                                        )
                                                    },
                                                    onContinueClick = if (state.selectionMode) {
                                                        null
                                                    } else {
                                                        { continueEntry(entry) }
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
            }
        }

        if (showFilterSheet) {
            LibraryFilterSheet(
                state = state,
                session = filterSheetSession,
                selectedCategoryKey = selectedCategoryKey
                    ?: state.pages.firstOrNull()?.category?.key,
                onSortChange = screenModel::setSort,
                onSelectCategory = { page -> selectedCategoryKey = page.category.key },
                onUnhideCategory = screenModel::unhideCategory,
                onStagedListGone = {
                    scope.launch {
                        snackbarHostState.showSnackbar(categoryGoneText)
                    }
                },
                onDismiss = { showFilterSheet = false },
            )
        }

        if (showDownloadDialog) {
            AlertDialog(
                onDismissRequest = { showDownloadDialog = false },
                title = {
                    Text(text = stringResource(MR.strings.action_download))
                },
                text = {
                    Column {
                        listOf(1, 5, 10, 25).forEach { amount ->
                            TextButton(
                                onClick = {
                                    showDownloadDialog = false
                                    screenModel.downloadSelection(amount)
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = stringResource(
                                        MR.strings.verse_library_download_next,
                                        amount,
                                    ),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                        TextButton(
                            onClick = {
                                showDownloadDialog = false
                                screenModel.downloadSelection(null)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = stringResource(MR.strings.download_unread),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = { showDownloadDialog = false }) {
                        Text(text = stringResource(MR.strings.action_cancel))
                    }
                },
            )
        }

        if (showTierDialog) {
            ContentTierDialog(onDismiss = { showTierDialog = false })
        }

        when (state.dialog) {
            UnifiedLibraryScreenModel.Dialog.Delete -> {
                AlertDialog(
                    onDismissRequest = screenModel::dismissDialog,
                    text = {
                        // The title scrolls with the body instead
                        // of sitting in the dialog's title slot:
                        // at short heights and large font scales
                        // the fixed chrome (title lines plus
                        // stacked buttons) squeezed the text slot
                        // to a sliver. With the title as the first
                        // scroll item the buttons stay pinned and
                        // fully visible, and every line stays
                        // reachable; when everything fits there is
                        // no scroll range.
                        Column(
                            verticalArrangement = Arrangement.spacedBy(VerseSpacing.lg),
                            modifier = Modifier.verticalScroll(rememberScrollState()),
                        ) {
                            Text(
                                text = stringResource(MR.strings.verse_library_remove),
                                style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.semantics { heading() },
                            )
                            Text(
                                text = if (state.selection.size == 1) {
                                    stringResource(MR.strings.verse_library_remove_confirm_one)
                                } else {
                                    stringResource(
                                        MR.strings.verse_library_remove_confirm_many,
                                        state.selection.size,
                                    )
                                },
                            )
                        }
                    },
                    confirmButton = {
                        TextButton(
                            onClick = screenModel::removeSelectionFromLibrary,
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            ),
                        ) {
                            Text(text = stringResource(MR.strings.verse_library_remove))
                        }
                    },
                    dismissButton = {
                        // Cancel stays neutral: Remove is the
                        // destructive action, never a second gold.
                        TextButton(
                            onClick = screenModel::dismissDialog,
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                        ) {
                            Text(text = stringResource(MR.strings.action_cancel))
                        }
                    },
                )
            }

            UnifiedLibraryScreenModel.Dialog.ChangeCategory -> {
                ChangeUnifiedCategoryDialog(
                    categories = state.categories,
                    onSelect = screenModel::moveSelectionToCategory,
                    onCreateAndMove = screenModel::createCategoryAndMove,
                    onDismiss = screenModel::dismissDialog,
                )
            }

            null -> Unit
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectionTopBar(
    selectedCount: Int,
    hiddenCount: Int,
    sideBySide: Boolean,
    actionsStacked: Boolean,
    topScrollable: Boolean,
    topCap: Dp,
    onSelectAll: () -> Unit,
    onDone: () -> Unit,
) {
    val countText = stringResource(MR.strings.verse_library_selected_count, selectedCount)
    val hiddenText = if (hiddenCount > 0) {
        stringResource(MR.strings.verse_library_selected_hidden, hiddenCount)
    } else {
        null
    }
    val selectAllText = stringResource(MR.strings.action_select_all)
    val doneText = stringResource(MR.strings.verse_library_done)
    // The count and the two actions share one 64dp bar only
    // while they truly fit it: ported over all 67 locales, the
    // actions' intrinsic widths starved the single-line count
    // in 53 cells at fontScale 1.0 alone (the clipped tail ate
    // the number in suffix-number locales), and at large font
    // scales the count plus the hidden line outgrew the bar's
    // height as well. The shape is measured, not guessed: the
    // real labels are measured with a [TextMeasurer], side by
    // side survives only where the count and the hidden line
    // fit the width the actions leave, in one line each and
    // within the bar's height, and everywhere else the actions
    // stack in a second row under a wrapping count, so the
    // number is never clipped. TalkBack follows the layout in
    // both shapes: count, hidden line, then the actions.
    //
    // The stacked shape follows the dialogs' pattern (scrolling
    // text, pinned actions): at a 360dp window and fontScale
    // 2.0 the wrapping count plus the two half-width actions
    // outgrew the window and the actions row was clipped at
    // the bottom edge, truncating its text and targets while
    // the count stayed whole. Now the count block scrolls in
    // the height the pinned actions leave it, so both actions
    // stay fully visible without scrolling.
    //
    // The bar's height is capped by the chrome plan: the
    // Scaffold measures both selection bars against its own
    // height (the window minus the shell's navigation bar)
    // without reserving the bottom bar, so a bar budgeted
    // against the window overran the bottom bar and covered
    // Select all and Done. The cap is the Scaffold height
    // minus the bottom bar's measured height, the header's
    // minimum height and a 48dp grid reserve, floored at
    // the minimum configuration (status inset, one full
    // count line, pinned actions), so the count slot always
    // holds a full line, the actions are never covered,
    // and the grid keeps its reserve wherever the minimum
    // configuration physically leaves room.
    //
    // Where even that minimum configuration plus the
    // bottom bar's 64dp viewport floor exceed the Scaffold
    // height, the floor would push the cap past the
    // Scaffold height itself: the Scaffold then coerces
    // the bar to its own height, the pinned actions squeeze
    // the count slot below one line, and the bottom bar's
    // remainder goes negative and measures zero, taking
    // its four actions out of reach. There the plan caps
    // this bar at the Scaffold height minus the bottom
    // floor instead and the whole column scrolls — count
    // first, then the actions — in a viewport that always
    // holds the status inset, the top padding and one
    // full count line, so every glyph and every action
    // stays reachable and the bottom bar keeps its floor.
    if (sideBySide) {
        TopAppBar(
            title = {
                Column {
                    Text(
                        text = countText,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                    )
                    if (hiddenText != null) {
                        Text(
                            text = hiddenText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            },
            actions = {
                TextButton(
                    onClick = onSelectAll,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = verseGoldTextColor(),
                    ),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(text = selectAllText)
                }
                TextButton(
                    onClick = onDone,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = verseGoldTextColor(),
                    ),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(text = doneText)
                }
            },
        )
    } else {
        // One count block and one actions block feed both
        // stacked shapes, so their order — count, hidden
        // line, Select all, Done — is the TalkBack order
        // in each.
        val countBlock: @Composable () -> Unit = {
            Text(
                text = countText,
                style = MaterialTheme.typography.titleLarge,
            )
            if (hiddenText != null) {
                Text(
                    text = hiddenText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        val actionsBlock: @Composable () -> Unit = {
            if (actionsStacked) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = VerseSpacing.screen,
                            vertical = VerseSpacing.sm,
                        ),
                ) {
                    TextButton(
                        onClick = onSelectAll,
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = verseGoldTextColor(),
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                    ) {
                        Text(text = selectAllText)
                    }
                    TextButton(
                        onClick = onDone,
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = verseGoldTextColor(),
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                    ) {
                        Text(text = doneText)
                    }
                }
            } else {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = VerseSpacing.screen,
                            vertical = VerseSpacing.sm,
                        ),
                ) {
                    TextButton(
                        onClick = onSelectAll,
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = verseGoldTextColor(),
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                    ) {
                        Text(text = selectAllText)
                    }
                    TextButton(
                        onClick = onDone,
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = verseGoldTextColor(),
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                    ) {
                        Text(text = doneText)
                    }
                }
            }
        }
        Surface(color = MaterialTheme.colorScheme.surface) {
            if (topScrollable) {
                // The minimum configuration cannot fit
                // beside the bottom bar's floor, so the
                // count and the actions share one scroll
                // column inside the cap: the count's first
                // line is fully visible at rest (the cap
                // always leaves the status inset, the top
                // padding and one full line), and the
                // actions scroll into reach below it
                // instead of squeezing the slot or pushing
                // the bottom bar to zero height.
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = topCap)
                        .statusBarsPadding()
                        .verticalScroll(rememberScrollState()),
                ) {
                    Column(
                        modifier = Modifier.padding(
                            start = VerseSpacing.screen,
                            end = VerseSpacing.screen,
                            top = VerseSpacing.sm,
                        ),
                    ) {
                        countBlock()
                    }
                    actionsBlock()
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = topCap)
                        .statusBarsPadding(),
                ) {
                    // The count block takes the height the
                    // pinned actions leave it inside the cap
                    // (weight without fill: it wraps when it
                    // fits and scrolls when it does not), so
                    // the bar never exceeds its budget and the
                    // actions below are never clipped, covered
                    // or pushed out.
                    Column(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                            .padding(
                                start = VerseSpacing.screen,
                                end = VerseSpacing.screen,
                                top = VerseSpacing.sm,
                            ),
                    ) {
                        countBlock()
                    }
                    actionsBlock()
                }
            }
        }
    }
}

/**
 * The selection chrome's measured plan: which shapes the two
 * selection bars take and how tall each may grow. [topCap]
 * bounds the stacked top bar (status inset included);
 * [bottomCap] bounds the bottom bar only where even the
 * minimum configuration (one count line plus pinned actions
 * above, the shortest bottom bar below) cannot fit the
 * Scaffold height — there the bottom bar scrolls inside the
 * remainder instead of covering the top actions.
 * [topScrollable] marks the tighter cells where the minimum
 * configuration plus the bottom bar's 64dp viewport floor
 * exceed the Scaffold height: the top bar is capped at the
 * Scaffold height minus that floor and its count and
 * actions scroll together, so the Scaffold never coerces
 * the bar, the count slot keeps a full line, and the bottom
 * bar never measures zero.
 */
private data class SelectionChromePlan(
    val sideBySide: Boolean,
    val topActionsStacked: Boolean,
    val bottomStacked: Boolean,
    val topScrollable: Boolean,
    val topCap: Dp,
    val bottomCap: Dp?,
)

/**
 * Measures the selection chrome against the Scaffold's own
 * height. The bottom bar's height is predicted from its
 * labels (each action's icon, spacing and wrapped label at
 * the column width its shape gives it) to choose the shapes,
 * and its laid-out height is measured by the caller: until
 * that first measurement lands the top bar is capped at its
 * minimum configuration, so no frame budgets against a
 * guessed reserve; afterwards the cap is the Scaffold height
 * minus the larger of the measured and predicted bottom
 * heights, the header's minimum height and a 48dp grid
 * reserve, floored at the minimum configuration. The header
 * minimum is the caller's measured floor for the search
 * block, filter row and status stack inside the content
 * area — the grid lives below that header, so reserving a
 * bare 48dp for the content let the count grow into the
 * header's room and starved the grid where the minimum
 * chrome plus the minimum header still left it a full
 * slice. Until the header's first measurements land the
 * top bar likewise holds its minimum configuration.
 *
 * Shapes are chosen by measured minimum height: the top
 * actions keep their row wherever the row plus one count
 * line fits the budget with the grid reserve intact, and
 * stack full-width only where the stacked pair is shorter;
 * the bottom actions stack 2x2 only where the 2x2 grid is
 * shorter than the four-across row. Where the minimum
 * configuration plus the shortest bottom bar still exceed
 * the Scaffold height, the bottom bar is capped at the
 * remainder and scrolls, so the top actions and one full
 * count line are guaranteed and the bars never overlap.
 * The remainder is budgeted from the chosen minimum
 * configuration, never from a shorter unchosen shape, and
 * it is floored at the bottom bar's 64dp viewport minimum:
 * where the minimum configuration plus that floor exceed
 * the Scaffold height, the top bar gives the room back —
 * capped at the Scaffold height minus the floor, its
 * count and actions scrolling together in a viewport that
 * always holds one full count line — instead of letting
 * the Scaffold coerce it and squeeze the count slot below
 * a line while the bottom remainder goes negative.
 */
@Composable
private fun selectionChromePlan(
    selectedCount: Int,
    hiddenCount: Int,
    scaffoldWidth: Dp,
    scaffoldHeight: Dp,
    measuredBottomPx: Int,
    headerMinPx: Int,
    headerMeasured: Boolean,
): SelectionChromePlan {
    val countText = stringResource(MR.strings.verse_library_selected_count, selectedCount)
    val hiddenText = if (hiddenCount > 0) {
        stringResource(MR.strings.verse_library_selected_hidden, hiddenCount)
    } else {
        null
    }
    val selectAllText = stringResource(MR.strings.action_select_all)
    val doneText = stringResource(MR.strings.verse_library_done)
    val bottomLabels = listOf(
        stringResource(MR.strings.verse_library_action_move),
        stringResource(MR.strings.action_download),
        stringResource(MR.strings.verse_library_action_read),
        stringResource(MR.strings.verse_library_action_unread),
        stringResource(MR.strings.verse_library_remove),
    )
    val titleStyle = MaterialTheme.typography.titleLarge
    val hiddenStyle = MaterialTheme.typography.bodySmall
    val actionStyle = MaterialTheme.typography.labelLarge
    val bottomStyle = MaterialTheme.typography.titleSmall
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val measurer = rememberTextMeasurer()
    val statusTopPx = WindowInsets.statusBars.getTop(density)
    return remember(
        countText,
        hiddenText,
        selectAllText,
        doneText,
        bottomLabels,
        scaffoldWidth,
        scaffoldHeight,
        measuredBottomPx,
        headerMinPx,
        headerMeasured,
        statusTopPx,
        measurer,
        density.density,
        density.fontScale,
        layoutDirection,
        titleStyle,
        hiddenStyle,
        actionStyle,
        bottomStyle,
    ) {
        val sideBySide = selectionTopBarSideBySide(
            measurer = measurer,
            density = density,
            layoutDirection = layoutDirection,
            countText = countText,
            hiddenText = hiddenText,
            selectAllText = selectAllText,
            doneText = doneText,
            titleStyle = titleStyle,
            hiddenStyle = hiddenStyle,
            actionStyle = actionStyle,
            barWidth = scaffoldWidth,
        )
        val (rowActionsPx, stackedActionsPx) = selectionTopActionsHeightsPx(
            measurer = measurer,
            density = density,
            layoutDirection = layoutDirection,
            selectAllText = selectAllText,
            doneText = doneText,
            actionStyle = actionStyle,
            barWidth = scaffoldWidth,
        )
        val oneLinePx = selectionCountLinePx(
            measurer = measurer,
            density = density,
            layoutDirection = layoutDirection,
            countText = countText,
            hiddenText = hiddenText,
            titleStyle = titleStyle,
            hiddenStyle = hiddenStyle,
        )
        val (bottomRowPx, bottomGridPx) = selectionBottomHeightsPx(
            measurer = measurer,
            density = density,
            layoutDirection = layoutDirection,
            labels = bottomLabels,
            labelStyle = bottomStyle,
            barWidth = scaffoldWidth,
        )
        val scaffoldPx = with(density) { scaffoldHeight.roundToPx() }
        val reservePx = with(density) { 48.dp.roundToPx() }
        // The content reserve the grid needs below the top
        // bar: the header's measured minimum plus the 48dp
        // grid floor. Until the header has reported its
        // first measurements the reserve is the bare floor
        // for shape choice only, and the top cap below
        // holds the minimum configuration instead of
        // budgeting against a guessed header.
        val contentReservePx = if (headerMeasured) headerMinPx + reservePx else reservePx
        val topPadPx = with(density) { VerseSpacing.sm.roundToPx() }
        val topMinRowPx = statusTopPx + topPadPx + oneLinePx + rowActionsPx
        val topMinStackedPx = statusTopPx + topPadPx + oneLinePx + stackedActionsPx
        val topMinPx = minOf(topMinRowPx, topMinStackedPx)
        val topFixedPx = statusTopPx + with(density) { 64.dp.roundToPx() }
        val bottomMinPx = minOf(bottomRowPx, bottomGridPx)
        // The two-column grid is the fallback where the row shape
        // cannot keep the content reserve: it is used where
        // it measures shorter, and in the capped cells
        // below, where its wider label columns keep two
        // actions fully visible above the scroll fold.
        val bottomStackedPrelim = topMinPx + bottomRowPx + contentReservePx > scaffoldPx &&
            bottomGridPx < bottomRowPx
        val bottomPrelimPx = if (bottomStackedPrelim) bottomGridPx else bottomRowPx
        val topActionsStacked = !sideBySide &&
            topMinRowPx + bottomPrelimPx + contentReservePx > scaffoldPx &&
            stackedActionsPx < rowActionsPx
        val topMinChosenPx = when {
            sideBySide -> topFixedPx
            topActionsStacked -> topMinStackedPx
            else -> topMinRowPx
        }
        // The cap test uses >= so it is stable once capped:
        // a capped bar measures exactly the remainder, and
        // topMinChosen + remainder == scaffoldPx must keep
        // the cap (and the 2x2 shape) instead of releasing
        // it into an uncapped frame that re-triggers it.
        // The test and the remainder both budget from the
        // chosen minimum configuration: budgeting from the
        // shorter unchosen shape handed the bottom bar room
        // the chosen top bar already occupied.
        val bottomCapActive = topMinChosenPx + maxOf(bottomMinPx, measuredBottomPx) >= scaffoldPx
        val bottomStacked = bottomCapActive || bottomStackedPrelim
        val bottomPredictedPx = if (bottomStacked) bottomGridPx else bottomRowPx
        val bottomEffectivePx = maxOf(bottomPredictedPx, measuredBottomPx)
        // The bottom bar's viewport floor: capped, it
        // scrolls in at least this much height, so its
        // actions stay touch-reachable in slices instead
        // of measuring zero. The top bar's own floor is
        // the status inset, the top padding and one full
        // count line — the smallest viewport that still
        // shows a complete first line at rest.
        val bottomFloorPx = with(density) { 64.dp.roundToPx() }
        val topSlotMinPx = statusTopPx + topPadPx + oneLinePx
        val topScrollable = !sideBySide && topMinChosenPx + bottomFloorPx > scaffoldPx
        val bottomCapPx: Int?
        val topCapPx: Int
        if (topScrollable) {
            // The minimum configuration plus the bottom
            // floor exceed the Scaffold height: cap the
            // top bar at what the floor leaves it (never
            // below its own one-line floor) and give the
            // bottom bar the rest, so the two caps always
            // sum to the Scaffold height and neither bar
            // is coerced or squeezed to zero.
            topCapPx = maxOf(scaffoldPx - bottomFloorPx, topSlotMinPx)
            bottomCapPx = scaffoldPx - topCapPx
        } else {
            bottomCapPx = if (topMinChosenPx + bottomEffectivePx >= scaffoldPx) {
                maxOf(scaffoldPx - topMinChosenPx, bottomFloorPx)
            } else {
                null
            }
            topCapPx = if (measuredBottomPx <= 0 || !headerMeasured) {
                topMinChosenPx
            } else {
                // The larger of the measured and predicted
                // bottom heights: the prediction tracks the
                // current width immediately (rotation), the
                // measurement covers any prediction error.
                // The header minimum and the grid floor are
                // reserved below the cap, so a wrapping
                // count scrolls instead of starving the
                // grid wherever the minimum chrome plus the
                // minimum header leave it a full slice.
                maxOf(
                    scaffoldPx - bottomEffectivePx - headerMinPx - reservePx,
                    topMinChosenPx,
                )
            }
        }
        SelectionChromePlan(
            sideBySide = sideBySide,
            topActionsStacked = topActionsStacked,
            bottomStacked = bottomStacked,
            topScrollable = topScrollable,
            topCap = with(density) { topCapPx.toDp() },
            bottomCap = bottomCapPx?.let { with(density) { it.toDp() } },
        )
    }
}

/**
 * The stacked top bar's two action-block heights in pixels,
 * vertical padding included: the shared row (each half-width
 * button wraps its label at the width left after the screen
 * padding, the 8dp gap and the button's 24dp of horizontal
 * padding, with the 48dp target floor and 16dp of vertical
 * button padding) and the full-width stacked pair (each
 * label wraps at the full row width). Neither is always
 * shorter — the pair sums two buttons, the row wraps each
 * label in half the width — so the plan measures both.
 */
private fun selectionTopActionsHeightsPx(
    measurer: TextMeasurer,
    density: Density,
    layoutDirection: LayoutDirection,
    selectAllText: String,
    doneText: String,
    actionStyle: TextStyle,
    barWidth: Dp,
): Pair<Int, Int> {
    fun buttonHeightPx(text: String, textAvailPx: Int): Int {
        val textHeightPx = measurer.measure(
            text = AnnotatedString(text),
            style = actionStyle,
            constraints = Constraints(maxWidth = textAvailPx.coerceAtLeast(1)),
            layoutDirection = layoutDirection,
            density = density,
        ).size.height
        return maxOf(
            with(density) { 48.dp.roundToPx() },
            textHeightPx + with(density) { 16.dp.roundToPx() },
        )
    }
    val rowTextAvailPx = with(density) { ((barWidth - 88.dp) / 2).roundToPx() }
    val rowPx = maxOf(
        buttonHeightPx(selectAllText, rowTextAvailPx),
        buttonHeightPx(doneText, rowTextAvailPx),
    ) +
        with(density) { 16.dp.roundToPx() }
    val stackedTextAvailPx = with(density) { (barWidth - 56.dp).roundToPx() }
    val stackedPx = buttonHeightPx(selectAllText, stackedTextAvailPx) +
        with(density) { VerseSpacing.sm.roundToPx() } +
        buttonHeightPx(doneText, stackedTextAvailPx) +
        with(density) { 16.dp.roundToPx() }
    return rowPx to stackedPx
}

/**
 * One full count line's height in pixels: the taller of the
 * count's and the hidden line's single-line heights, so a
 * slot of this height always shows a complete first line
 * with no glyph clipped.
 */
private fun selectionCountLinePx(
    measurer: TextMeasurer,
    density: Density,
    layoutDirection: LayoutDirection,
    countText: String,
    hiddenText: String?,
    titleStyle: TextStyle,
    hiddenStyle: TextStyle,
): Int {
    fun lineHeightPx(text: String, style: TextStyle): Int = measurer.measure(
        text = AnnotatedString(text),
        style = style,
        softWrap = false,
        layoutDirection = layoutDirection,
        density = density,
    ).size.height
    return maxOf(
        lineHeightPx(countText, titleStyle),
        hiddenText?.let { lineHeightPx(it, hiddenStyle) } ?: 0,
    )
}

/**
 * The bottom bar's two shape heights in pixels, surface
 * padding included: all actions across (each label wraps
 * at its share of the bar width) and the two-column grid
 * (each label wraps at half width; a trailing odd action
 * spans full width). An action's height
 * is its 56dp floor or its vertical padding, 24dp icon, 4dp
 * spacing and wrapped label, whichever is taller.
 */
private fun selectionBottomHeightsPx(
    measurer: TextMeasurer,
    density: Density,
    layoutDirection: LayoutDirection,
    labels: List<String>,
    labelStyle: TextStyle,
    barWidth: Dp,
): Pair<Int, Int> {
    fun actionHeightPx(text: String, colWidthPx: Int): Int {
        val textHeightPx = measurer.measure(
            text = AnnotatedString(text),
            style = labelStyle,
            constraints = Constraints(maxWidth = colWidthPx.coerceAtLeast(1)),
            layoutDirection = layoutDirection,
            density = density,
        ).size.height
        return maxOf(
            with(density) { 56.dp.roundToPx() },
            with(density) { 44.dp.roundToPx() } + textHeightPx,
        )
    }
    val barPx = with(density) { barWidth.roundToPx() }
    val padPx = with(density) { VerseSpacing.sm.roundToPx() }
    val rowColPx = (barPx - padPx * 2) / labels.size
    val rowPx = padPx * 2 + labels.maxOf { actionHeightPx(it, rowColPx) }
    val gridColPx = (barPx - padPx * 2 - padPx) / 2
    // Grid rows of two; a trailing odd action spans the full
    // width, so its label wraps at the wider column.
    val gridRowsPx = labels.chunked(2).sumOf { row ->
        if (row.size == 2) {
            maxOf(actionHeightPx(row[0], gridColPx), actionHeightPx(row[1], gridColPx))
        } else {
            actionHeightPx(row[0], barPx - padPx * 2)
        }
    }
    val gridPx = padPx * 2 + gridRowsPx + padPx * (labels.chunked(2).size - 1)
    return rowPx to gridPx
}

/**
 * True when the selection bar's count and actions may share the
 * 64dp top bar: each action keeps its intrinsic width (label
 * plus 24dp of button padding, at least the 58dp button floor),
 * the count and the hidden line must fit the width left after
 * the 16dp title inset and the actions' 4dp end padding, with
 * an 8dp safety margin, and their single-line heights must fit
 * the bar. An unbounded bar width (no call site has one) keeps
 * the side-by-side shape.
 */
private fun selectionTopBarSideBySide(
    measurer: TextMeasurer,
    density: Density,
    layoutDirection: LayoutDirection,
    countText: String,
    hiddenText: String?,
    selectAllText: String,
    doneText: String,
    titleStyle: TextStyle,
    hiddenStyle: TextStyle,
    actionStyle: TextStyle,
    barWidth: Dp,
): Boolean {
    if (!barWidth.isFinite) return true
    fun intrinsic(text: String, style: TextStyle): Int = measurer.measure(
        text = AnnotatedString(text),
        style = style,
        softWrap = false,
        layoutDirection = layoutDirection,
        density = density,
    ).size.width
    fun lineHeight(text: String, style: TextStyle): Int = measurer.measure(
        text = AnnotatedString(text),
        style = style,
        softWrap = false,
        layoutDirection = layoutDirection,
        density = density,
    ).size.height
    val chromePx = with(density) { 24.dp.roundToPx() }
    val minButtonPx = with(density) { 58.dp.roundToPx() }
    val actionsPx = maxOf(intrinsic(selectAllText, actionStyle) + chromePx, minButtonPx) +
        maxOf(intrinsic(doneText, actionStyle) + chromePx, minButtonPx) +
        with(density) { 4.dp.roundToPx() }
    val availPx = with(density) { barWidth.roundToPx() } -
        with(density) { 16.dp.roundToPx() } -
        actionsPx
    val marginPx = with(density) { 8.dp.roundToPx() }
    if (intrinsic(countText, titleStyle) + marginPx > availPx) return false
    if (hiddenText != null && intrinsic(hiddenText, hiddenStyle) + marginPx > availPx) {
        return false
    }
    val barPx = with(density) { 64.dp.roundToPx() }
    val titleHeightPx = lineHeight(countText, titleStyle) +
        (hiddenText?.let { lineHeight(it, hiddenStyle) } ?: 0)
    return titleHeightPx <= barPx
}

@Composable
private fun SelectionBottomBar(
    enabled: Boolean,
    stacked: Boolean,
    maxHeight: Dp?,
    onHeightChanged: (Int) -> Unit,
    onCategories: () -> Unit,
    onDownload: () -> Unit,
    onMarkRead: () -> Unit,
    onMarkUnread: () -> Unit,
    onRemove: () -> Unit,
) {
    // The bar reports its laid-out height so the chrome plan
    // can budget the top bar against the Scaffold height
    // minus this bar. The grid shape (rows of two) is the
    // plan's fallback where it measures shorter than the
    // four-across row; the height cap applies only where
    // even the minimum chrome cannot fit the Scaffold
    // height, and there the actions scroll inside the
    // remainder instead of covering the top bar's actions.
    // The plan floors that remainder at a 64dp viewport —
    // capping the top bar and scrolling its actions where
    // the minimum chrome leaves less — so this cap never
    // goes to zero and the actions stay touch-reachable.
    // The content also insets itself for the navigation
    // bar: on phones the home shell's NavigationBar already
    // consumed that inset, so this adds nothing there, but
    // the tablet rail layout leaves the bar on the physical
    // bottom, where its labels would sit under a 3-button
    // nav bar. The inset stays outside the height cap so
    // the plan's action viewport keeps its floor, and the
    // measured height reported above includes it.
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.onSizeChanged { onHeightChanged(it.height) },
    ) {
        Box(
            modifier = Modifier
                .windowInsetsPadding(WindowInsets.navigationBars)
                .then(
                    if (maxHeight != null) {
                        Modifier
                            .heightIn(max = maxHeight)
                            .verticalScroll(rememberScrollState())
                    } else {
                        Modifier
                    },
                ),
        ) {
            if (stacked) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = VerseSpacing.sm, vertical = VerseSpacing.sm),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm)) {
                        SelectionAction(
                            icon = Icons.AutoMirrored.Outlined.Label,
                            label = stringResource(MR.strings.verse_library_action_move),
                            onClick = onCategories,
                            enabled = enabled,
                            modifier = Modifier.weight(1f),
                        )
                        SelectionAction(
                            icon = Icons.Outlined.Download,
                            label = stringResource(MR.strings.action_download),
                            onClick = onDownload,
                            enabled = enabled,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm)) {
                        SelectionAction(
                            icon = Icons.Outlined.DoneAll,
                            label = stringResource(MR.strings.verse_library_action_read),
                            onClick = onMarkRead,
                            enabled = enabled,
                            modifier = Modifier.weight(1f),
                        )
                        SelectionAction(
                            icon = Icons.Outlined.RemoveDone,
                            label = stringResource(MR.strings.verse_library_action_unread),
                            onClick = onMarkUnread,
                            enabled = enabled,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    SelectionAction(
                        icon = Icons.Outlined.Delete,
                        label = stringResource(MR.strings.verse_library_remove),
                        onClick = onRemove,
                        enabled = enabled,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = VerseSpacing.sm, vertical = VerseSpacing.sm),
                ) {
                    SelectionAction(
                        icon = Icons.AutoMirrored.Outlined.Label,
                        label = stringResource(MR.strings.verse_library_action_move),
                        onClick = onCategories,
                        enabled = enabled,
                        modifier = Modifier.weight(1f),
                    )
                    SelectionAction(
                        icon = Icons.Outlined.Download,
                        label = stringResource(MR.strings.action_download),
                        onClick = onDownload,
                        enabled = enabled,
                        modifier = Modifier.weight(1f),
                    )
                    SelectionAction(
                        icon = Icons.Outlined.DoneAll,
                        label = stringResource(MR.strings.verse_library_action_read),
                        onClick = onMarkRead,
                        enabled = enabled,
                        modifier = Modifier.weight(1f),
                    )
                    SelectionAction(
                        icon = Icons.Outlined.RemoveDone,
                        label = stringResource(MR.strings.verse_library_action_unread),
                        onClick = onMarkUnread,
                        enabled = enabled,
                        modifier = Modifier.weight(1f),
                    )
                    SelectionAction(
                        icon = Icons.Outlined.Delete,
                        label = stringResource(MR.strings.verse_library_remove),
                        onClick = onRemove,
                        enabled = enabled,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SelectionAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = MaterialTheme.colorScheme.onSurface,
) {
    val contentColor = if (enabled) tint else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(VerseSpacing.xs),
        modifier = modifier
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(VerseRadius.cover))
            .semantics(mergeDescendants = true) {
                contentDescription = label
                role = Role.Button
            }
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = VerseSpacing.sm),
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = contentColor)
        // No line cap: the two-line cap ellipsized these labels
        // at fontScale 1.6 and above. The bar grows instead.
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            color = contentColor,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun LibrarySearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    statusReserve: Dp,
    statusFloor: Dp,
    filterHeight: Dp,
    headerMeasured: Boolean,
) {
    // The hint rides as supporting text under the field, not as
    // a placeholder: a single-line placeholder ellipsized the
    // hint in ten cells at fontScale 1.0 alone, while supporting
    // text wraps in full. TalkBack keeps the association
    // through the field's content description, and the visible
    // hint is cleared from semantics so it is not announced
    // twice.
    //
    // The supporting hint costs header height, so its presence
    // is measured like the sheet's button split: it shows only
    // where the header (search block, the filter row's measured
    // height, and the status stack's measured height) still
    // leaves the list a usable viewport. At short heights and
    // large font scales the hint would otherwise starve the
    // list to nothing; there it is omitted and the field keeps
    // the hint as its TalkBack label. The constraints here are
    // the content area's: this field sits in the screen's
    // column, which measures it against the full content
    // height. Until the header rows have reported their first
    // measured heights the hint stays hidden, so the plan
    // never runs on a guessed reserve; when it then appears,
    // the size animation glides the list instead of jumping.
    val searchHint = stringResource(MR.strings.verse_library_search_hint)
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(),
    ) {
        val hintStyle = MaterialTheme.typography.bodySmall
        val density = LocalDensity.current
        val layoutDirection = LocalLayoutDirection.current
        val measurer = rememberTextMeasurer()
        val showHint = headerMeasured &&
            remember(
                searchHint,
                statusReserve,
                statusFloor,
                filterHeight,
                maxWidth,
                maxHeight,
                measurer,
                density.density,
                density.fontScale,
                layoutDirection,
                hintStyle,
            ) {
                librarySearchHintVisible(
                    measurer = measurer,
                    density = density,
                    layoutDirection = layoutDirection,
                    hintText = searchHint,
                    hintStyle = hintStyle,
                    statusReserve = statusReserve,
                    statusFloor = statusFloor,
                    filterHeight = filterHeight,
                    width = maxWidth,
                    height = maxHeight,
                )
            }
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            supportingText = if (showHint) {
                {
                    Text(
                        text = searchHint,
                        modifier = Modifier.clearAndSetSemantics {},
                    )
                }
            } else {
                null
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            trailingIcon = if (query.isNotEmpty()) {
                {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = stringResource(
                                MR.strings.verse_library_clear_search,
                            ),
                        )
                    }
                }
            } else {
                null
            },
            singleLine = true,
            shape = RoundedCornerShape(VerseRadius.card),
            colors = OutlinedTextFieldDefaults.colors(
                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                focusedBorderColor = verseGoldTextColor(),
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = VerseSpacing.screen, vertical = VerseSpacing.sm)
                .semantics { contentDescription = searchHint },
        )
    }
}

/**
 * True when the search hint may show as supporting text: the
 * header (search block with the measured hint height, the
 * filter row's measured height, and the status stack) must
 * still leave the list at least 48dp of viewport in the
 * content area. The stack's reserve is the smaller of its
 * measured height and the cap the shown hint would impose
 * on it (the content height minus the shown search block,
 * the filter row and the 48dp floor, floored at the
 * stack's search-independent minimum): the stack is capped
 * and scrolls, so under the shown hint it can never take
 * more than that cap, and reserving the taller height it
 * takes while the hint is omitted would hide the hint
 * where it truly fits. A shown hint therefore leaves the
 * floor by construction, and an omitted hint is omitted
 * only where the real header truly starves the list. An
 * unbounded content area (no call site has one) keeps the
 * hint.
 */
private fun librarySearchHintVisible(
    measurer: TextMeasurer,
    density: Density,
    layoutDirection: LayoutDirection,
    hintText: String,
    hintStyle: TextStyle,
    statusReserve: Dp,
    statusFloor: Dp,
    filterHeight: Dp,
    width: Dp,
    height: Dp,
): Boolean {
    if (!width.isFinite || !height.isFinite) return true
    // The hint wraps inside the field's supporting-text
    // slot, which Material 3 insets 16dp at the start and
    // end of the field; the field itself sits inside the
    // screen padding (16dp a side), so the real wrap width
    // is the content width minus 64dp. Measuring at the
    // field width alone understated the hint's height
    // wherever the narrower slot wrapped it to another
    // line, and the shown hint then starved the list below
    // its floor.
    val hintAvailPx = with(density) { (width - 64.dp).roundToPx() }
    if (hintAvailPx <= 0) return false
    val hintHeightPx = measurer.measure(
        text = AnnotatedString(hintText),
        style = hintStyle,
        constraints = Constraints(maxWidth = hintAvailPx),
        layoutDirection = layoutDirection,
        density = density,
    ).size.height
    val fs = density.fontScale
    val fieldPx = with(density) { maxOf(56.dp, (21 * fs + 32).dp).roundToPx() }
    val searchPx = with(density) { 16.dp.roundToPx() } +
        fieldPx +
        with(density) { 4.dp.roundToPx() } +
        hintHeightPx
    val filterPx = with(density) { filterHeight.roundToPx() }
    val floorPx = with(density) { 48.dp.roundToPx() }
    val heightPx = with(density) { height.roundToPx() }
    val shownCapPx = maxOf(
        heightPx - searchPx - filterPx - floorPx,
        with(density) { statusFloor.roundToPx() },
    )
    val reservePx = minOf(with(density) { statusReserve.roundToPx() }, shownCapPx)
    return heightPx - searchPx - filterPx - reservePx >= floorPx
}

/**
 * The one filter row: at most four type choices (All, Manhwa, Manga,
 * Anime — Manhua sits under Manga), then Filter (sort and lists in a
 * sheet) and Select, so selection is discoverable without long-press.
 */
@Composable
private fun LibraryFilterRow(
    selected: UnifiedLibraryScreenModel.LibraryTypeFilter,
    selectedStatus: UnifiedLibraryLogic.StatusFilter,
    filterActive: Boolean,
    onSelect: (UnifiedLibraryScreenModel.LibraryTypeFilter) -> Unit,
    onSelectStatus: (UnifiedLibraryLogic.StatusFilter) -> Unit,
    onFilterClick: () -> Unit,
    onSelectClick: () -> Unit,
) {
    fun toggleStatus(target: UnifiedLibraryLogic.StatusFilter) {
        onSelectStatus(
            if (selectedStatus == target) {
                UnifiedLibraryLogic.StatusFilter.ALL
            } else {
                target
            },
        )
    }

    LazyRow(
        contentPadding = PaddingValues(
            horizontal = VerseSpacing.screen,
            vertical = VerseSpacing.xs,
        ),
        horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
    ) {
        item {
            VerseFilterChip(
                label = stringResource(MR.strings.library_filter_all),
                selected = selected == UnifiedLibraryScreenModel.LibraryTypeFilter.ALL &&
                    selectedStatus == UnifiedLibraryLogic.StatusFilter.ALL,
                onClick = {
                    onSelect(UnifiedLibraryScreenModel.LibraryTypeFilter.ALL)
                    onSelectStatus(UnifiedLibraryLogic.StatusFilter.ALL)
                },
            )
        }
        item {
            VerseFilterChip(
                label = stringResource(MR.strings.verse_dl_sheet_downloaded),
                selected = selectedStatus == UnifiedLibraryLogic.StatusFilter.DOWNLOADED,
                onClick = { toggleStatus(UnifiedLibraryLogic.StatusFilter.DOWNLOADED) },
            )
        }
        item {
            VerseFilterChip(
                label = stringResource(MR.strings.verse_library_filter_reading),
                selected = selectedStatus == UnifiedLibraryLogic.StatusFilter.READING,
                onClick = { toggleStatus(UnifiedLibraryLogic.StatusFilter.READING) },
            )
        }
        item {
            VerseFilterChip(
                label = stringResource(MR.strings.verse_library_filter_favorites),
                selected = selectedStatus == UnifiedLibraryLogic.StatusFilter.FAVORITES,
                onClick = { toggleStatus(UnifiedLibraryLogic.StatusFilter.FAVORITES) },
            )
        }
        item {
            VerseFilterChip(
                label = stringResource(MR.strings.work_type_manhwa),
                selected = selected == UnifiedLibraryScreenModel.LibraryTypeFilter.MANHWA,
                onClick = { onSelect(UnifiedLibraryScreenModel.LibraryTypeFilter.MANHWA) },
            )
        }
        item {
            VerseFilterChip(
                label = stringResource(MR.strings.work_type_manga),
                selected = selected == UnifiedLibraryScreenModel.LibraryTypeFilter.MANGA,
                onClick = { onSelect(UnifiedLibraryScreenModel.LibraryTypeFilter.MANGA) },
            )
        }
        item {
            VerseFilterChip(
                label = stringResource(MR.strings.work_type_anime),
                selected = selected == UnifiedLibraryScreenModel.LibraryTypeFilter.ANIME,
                onClick = { onSelect(UnifiedLibraryScreenModel.LibraryTypeFilter.ANIME) },
            )
        }
        item {
            VerseFilterChip(
                label = stringResource(MR.strings.verse_library_filter),
                selected = filterActive,
                onClick = onFilterClick,
            )
        }
        item {
            VerseFilterChip(
                label = stringResource(MR.strings.verse_library_select),
                selected = false,
                onClick = onSelectClick,
            )
        }
    }
}

@Composable
private fun LibraryStorageSummaryCard(
    downloadedTitlesCount: Int,
    totalDownloadedBytes: Long,
    onManageClick: () -> Unit,
) {
    val context = LocalContext.current
    val formattedSize = remember(totalDownloadedBytes) {
        Formatter.formatShortFileSize(context, totalDownloadedBytes.coerceAtLeast(0L))
    }
    Surface(
        shape = RoundedCornerShape(VerseRadius.card),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = VerseSpacing.xs),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = VerseSpacing.md, vertical = VerseSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
        ) {
            Icon(
                imageVector = Icons.Outlined.Storage,
                contentDescription = null,
                tint = verseAccentTextColor(),
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = stringResource(
                    MR.strings.verse_library_storage_summary,
                    downloadedTitlesCount,
                    formattedSize,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = onManageClick,
                contentPadding = PaddingValues(horizontal = VerseSpacing.sm, vertical = 0.dp),
            ) {
                Text(
                    text = stringResource(MR.strings.verse_library_manage_downloads),
                    style = MaterialTheme.typography.labelMedium,
                    color = verseAccentTextColor(),
                )
            }
        }
    }
}

/**
 * Names the list on screen when it is not the default one, with
 * the way back: tapping returns to the default list. Neutral
 * surface, never gold — the filter row owns the gold here.
 */
@Composable
private fun SelectedListChip(
    listName: String,
    onDismiss: () -> Unit,
) {
    val chipDescription = stringResource(
        MR.strings.verse_library_selected_list_a11y,
        listName,
    )
    Row(
        modifier = Modifier.padding(
            horizontal = VerseSpacing.screen,
            vertical = VerseSpacing.xs,
        ),
    ) {
        Surface(
            shape = RoundedCornerShape(VerseRadius.pill),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier
                .heightIn(min = 48.dp)
                .semantics(mergeDescendants = true) {
                    contentDescription = chipDescription
                    role = Role.Button
                }
                .clickable(onClick = onDismiss),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(VerseSpacing.xs),
                modifier = Modifier.padding(
                    horizontal = VerseSpacing.md,
                    vertical = VerseSpacing.sm,
                ),
            ) {
                Text(
                    text = listName,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun IdentifyingRow() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
        modifier = Modifier.padding(
            horizontal = VerseSpacing.screen,
            vertical = VerseSpacing.xs,
        ),
    ) {
        // The words wrap at large font scales; the bar keeps a
        // fixed width instead of squeezing the text to one
        // clipped line.
        Text(
            text = stringResource(MR.strings.verse_library_identifying),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        LinearProgressIndicator(
            modifier = Modifier
                .width(96.dp)
                .height(4.dp),
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        )
    }
}

/**
 * Terminal library state container: centers its state when it fits
 * and scrolls when it does not, so the recovery button is always
 * fully visible and tappable above the nav bar. In a plain centered
 * box the state column overflowed at large font scales on short
 * screens and the primary button landed under the nav bar.
 *
 * Construction: a weighted BoxWithConstraints gives the scroll
 * column a bounded viewport of exactly the remaining height. The
 * state box takes a minimum height of that viewport: content that
 * fits centers with zero scroll range, taller content grows the
 * box and the column scrolls to the button. A weight cannot center
 * inside a scroll column (children get unbounded height), so the
 * minimum is the measured viewport height. Reading order stays
 * message, then primary, then secondary.
 */
@Composable
private fun ColumnScope.LibraryTerminalState(content: @Composable () -> Unit) {
    BoxWithConstraints(
        modifier = Modifier
            .weight(1f)
            .fillMaxWidth(),
    ) {
        val viewportHeight = maxHeight
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = viewportHeight),
                contentAlignment = Alignment.Center,
            ) {
                content()
            }
        }
    }
}

/**
 * Library empty state with a primary way back and an optional
 * secondary one, for states where two honest recoveries exist
 * (for example: show all types, or clear the search).
 */
@Composable
private fun LibraryEmptyState(
    message: String,
    primaryLabel: String,
    onPrimary: () -> Unit,
    modifier: Modifier = Modifier,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
    icon: ImageVector = Icons.Outlined.LibraryBooks,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = VerseSpacing.xl, vertical = VerseSpacing.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = verseGoldTextColor(),
            modifier = Modifier.size(64.dp),
        )
        Spacer(modifier = Modifier.height(VerseSpacing.sm))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(VerseSpacing.xl))
        VersePrimaryButton(
            text = primaryLabel,
            onClick = onPrimary,
        )
        if (secondaryLabel != null && onSecondary != null) {
            Spacer(modifier = Modifier.height(VerseSpacing.sm))
            VerseSecondaryButton(
                text = secondaryLabel,
                onClick = onSecondary,
            )
        }
    }
}

@Composable
private fun IdentifyFailedRow(onRetry: () -> Unit, plan: IdentifyFailedPlan) {
    val messageText = stringResource(MR.strings.verse_library_identify_failed)
    val retryText = stringResource(MR.strings.verse_library_retry)
    // The message and the Retry button share a row only
    // while the message keeps a readable column: side by
    // side, the unweighted button takes its intrinsic width
    // first and starved the weighted message below 140dp
    // in over a third of the ported cells (below 48dp in
    // hundreds), wrapping it into a screen-tall stack that
    // clipped the words and left the list no viewport
    // while the failed state persisted. The shape is
    // measured like the tier notice's: the button's real
    // label is measured, and the row stacks (message, then
    // a full-width Retry below) whenever the column the
    // button would leave falls under 140dp.
    //
    // The row's height is bounded by the caller's budget —
    // what the measured header leaves the list above its
    // 48dp floor — with the dialogs' pattern: the message
    // scrolls in the height the pinned Retry leaves it, in
    // a slot of at least one full line, so no glyph is
    // clipped and Retry stays fully visible and tappable.
    // A non-positive budget means the header has not
    // reported its first measurements yet; the row then
    // holds its minimum configuration (one message line
    // plus Retry) until the budget lands.
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = VerseSpacing.screen, vertical = VerseSpacing.xs),
    ) {
        if (plan.stacked) {
            Column(
                verticalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = plan.contentCap),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        text = messageText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                VerseSecondaryButton(
                    text = retryText,
                    onClick = onRetry,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = plan.contentCap),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(max = plan.contentCap)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        text = messageText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                VerseSecondaryButton(
                    text = retryText,
                    onClick = onRetry,
                )
            }
        }
    }
}

/** The failed row's measured shape and height bound. */
private data class IdentifyFailedPlan(
    val stacked: Boolean,
    val contentCap: Dp,
    val minRowHeight: Dp,
)

/**
 * Measures the failed row's shape: stacked when the Retry
 * button's intrinsic width (label plus 48dp of button
 * padding) and the 8dp gap would leave the message under
 * 140dp. The content cap is the caller's row budget minus
 * the row's vertical padding, floored at the minimum
 * configuration (one full message line plus the pinned
 * Retry, stacked or beside it), so the message slot never
 * clips a glyph and Retry keeps its full target.
 */
private fun identifyFailedPlan(
    measurer: TextMeasurer,
    density: Density,
    layoutDirection: LayoutDirection,
    messageText: String,
    retryText: String,
    messageStyle: TextStyle,
    retryStyle: TextStyle,
    rowWidthPx: Int,
    maxRowHeight: Dp,
): IdentifyFailedPlan {
    fun textHeightPx(text: String, style: TextStyle, availPx: Int): Int = measurer.measure(
        text = AnnotatedString(text),
        style = style,
        constraints = Constraints(maxWidth = availPx.coerceAtLeast(1)),
        layoutDirection = layoutDirection,
        density = density,
    ).size.height
    fun buttonHeightPx(availPx: Int): Int = maxOf(
        with(density) { 48.dp.roundToPx() },
        textHeightPx(retryText, retryStyle, availPx) +
            with(density) { 16.dp.roundToPx() },
    )
    val retryLabelPx = measurer.measure(
        text = AnnotatedString(retryText),
        style = retryStyle,
        softWrap = false,
        layoutDirection = layoutDirection,
        density = density,
    ).size.width
    val buttonChromePx = with(density) { 48.dp.roundToPx() }
    val gapPx = with(density) { VerseSpacing.sm.roundToPx() }
    val messageAvailPx = rowWidthPx - retryLabelPx - buttonChromePx - gapPx
    val stacked = messageAvailPx < with(density) { 140.dp.roundToPx() }
    val oneLinePx = measurer.measure(
        text = AnnotatedString(messageText),
        style = messageStyle,
        softWrap = false,
        layoutDirection = layoutDirection,
        density = density,
    ).size.height
    val minContentPx = if (stacked) {
        oneLinePx + gapPx + buttonHeightPx(rowWidthPx - buttonChromePx)
    } else {
        maxOf(oneLinePx, buttonHeightPx(retryLabelPx))
    }
    val budgetPx = with(density) { maxRowHeight.roundToPx() } -
        with(density) { (VerseSpacing.xs * 2).roundToPx() }
    val contentCapPx = maxOf(budgetPx, minContentPx)
    return IdentifyFailedPlan(
        stacked = stacked,
        contentCap = with(density) { contentCapPx.toDp() },
        minRowHeight = with(density) {
            (minContentPx + (VerseSpacing.xs * 2).roundToPx()).toDp()
        },
    )
}

/**
 * After a retry also failed: softer words, and the whole line is the
 * retry. Nothing retries on its own from here.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun IdentifySoftFailedRow(onRetry: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .semantics(mergeDescendants = true) {
                role = Role.Button
            }
            .clickable(onClick = onRetry)
            .padding(horizontal = VerseSpacing.screen, vertical = VerseSpacing.xs),
    ) {
        Text(
            text = stringResource(MR.strings.verse_library_identify_failed_soft),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun LibrarySkeleton() {
    VerseShimmerProvider { LibrarySkeletonContent() }
}

@Composable
private fun LibrarySkeletonContent() {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(110.dp),
        contentPadding = PaddingValues(VerseSpacing.screen),
        horizontalArrangement = Arrangement.spacedBy(VerseSpacing.coverGap),
        verticalArrangement = Arrangement.spacedBy(VerseSpacing.lg),
        modifier = Modifier.fillMaxSize(),
        userScrollEnabled = false,
    ) {
        items(12) {
            Column {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(VerseCover.ASPECT_RATIO)
                        .clip(RoundedCornerShape(VerseRadius.cover))
                        .verseShimmer(),
                )
                Spacer(modifier = Modifier.height(VerseSpacing.sm))
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.85f)
                        .height(12.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .verseShimmer(),
                )
            }
        }
    }
}

/**
 * Library cover card per DESIGN.md §4: 2:3 cover with 12dp corners,
 * title (2 lines max) and one metadata line (rating, type, progress).
 * Gold appears only on the unread badge and the progress bar; the
 * Continue pill is a Raised surface. [score] is the AniList average
 * (0–100) when known.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun VerseLibraryCard(
    entry: UnifiedLibraryLogic.Entry,
    isSelected: Boolean,
    inSelectionMode: Boolean = false,
    showTitle: Boolean = true,
    isIdentifying: Boolean = false,
    onClick: () -> Unit,
    // Null means no long-press action exists (Home rows): the
    // card then registers a plain click, never a no-op long-press.
    onLongClick: (() -> Unit)? = null,
    onContinueClick: (() -> Unit)? = null,
    score: Int? = null,
) {
    val cardRating = formatVerseRating(score)
    // TalkBack follows the same rule as the visible metadata
    // line: an unresolved title is never spoken as a guessed type.
    val typeDescription = when {
        isIdentifying -> stringResource(MR.strings.verse_library_identifying)
        entry.typeResolved -> workTypeLabel(entry.type)
        else -> null
    }
    val progressDescription = if (entry.readCount > 0 && entry.totalCount > 0) {
        stringResource(
            if (entry.isAnime) {
                MR.strings.verse_home_progress_episodes
            } else {
                MR.strings.verse_home_progress_chapters
            },
            entry.readCount,
            entry.totalCount,
        )
    } else {
        null
    }
    val unreadDescription = if (entry.unreadCount > 0) {
        stringResource(MR.strings.verse_library_unread_count, entry.unreadCount)
    } else {
        null
    }
    // Same spoken pattern as CoverCard: title, rating when known,
    // type, then progress and unread state.
    val cardDescription = listOfNotNull(
        entry.title,
        cardRating,
        typeDescription,
        progressDescription,
        unreadDescription,
    ).joinToString(", ")
    // Merged semantics collapse the card to one TalkBack node, so
    // Continue is exposed as a custom action on that node instead
    // of hiding inside it unreachable.
    val continueLabel = stringResource(MR.strings.home_hero_continue)
    val showContinue = onContinueClick != null && entry.readCount > 0 && entry.unreadCount > 0
    Column(
        modifier = Modifier
            .semantics(mergeDescendants = true) {
                // In selection mode the card is a checkbox:
                // TalkBack announces its selected state
                // instead of treating it as a plain button.
                if (inSelectionMode) {
                    role = Role.Checkbox
                    toggleableState = ToggleableState(isSelected)
                } else {
                    role = Role.Button
                }
                contentDescription = cardDescription
                if (showContinue) {
                    customActions = listOf(
                        CustomAccessibilityAction(continueLabel) {
                            onContinueClick?.invoke()
                            true
                        },
                    )
                }
            }
            .then(
                if (onLongClick != null) {
                    Modifier.combinedClickable(
                        onClick = onClick,
                        onLongClick = onLongClick,
                    )
                } else {
                    Modifier.clickable(onClick = onClick)
                },
            ),
    ) {
        Box {
            ItemCover.Book(
                data = if (entry.isAnime) {
                    entry.anime!!.anime.asAnimeCover()
                } else {
                    entry.manga!!.manga.asMangaCover()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (isSelected) {
                            Modifier.border(
                                width = 2.dp,
                                color = verseGoldTextColor(),
                                shape = RoundedCornerShape(VerseRadius.cover),
                            )
                        } else {
                            Modifier
                        },
                    ),
                shape = RoundedCornerShape(VerseRadius.cover),
            )
            if (entry.downloadCount > 0 && !isSelected) {
                Surface(
                    shape = RoundedCornerShape(VerseRadius.pill),
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Download,
                            contentDescription = null,
                            modifier = Modifier.size(12.dp),
                        )
                        Text(
                            text = entry.downloadCount.toString(),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
            if (entry.unreadCount > 0 && !isSelected) {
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
                    tint = verseGoldTextColor(),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(26.dp)
                        .background(MaterialTheme.colorScheme.surface, CircleShape),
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
                    trackColor = MaterialTheme.colorScheme.scrim.copy(alpha = 0.35f),
                )
            }
            if (onContinueClick != null && entry.readCount > 0 && entry.unreadCount > 0) {
                // Height floor, not a fixed height: the label
                // wraps inside the cover's width (the box cannot
                // outgrow the card cell) and the pill grows
                // downward within the cell instead of clipping
                // the label's glyphs at large font scales.
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .heightIn(min = 48.dp)
                        .widthIn(min = 48.dp)
                        .clickable(onClick = onContinueClick),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(VerseRadius.pill))
                            // Raised surface, not gold: the hero owns
                            // the screen's one gold primary (P1-2).
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .padding(
                                horizontal = VerseSpacing.md,
                                vertical = VerseSpacing.sm,
                            ),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PlayArrow,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(16.dp),
                        )
                        // No line cap: the label is real content
                        // and wraps centered inside the pill
                        // instead of losing glyphs to a clip.
                        Text(
                            text = stringResource(MR.strings.verse_library_continue),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
        if (showTitle) {
            Text(
                text = entry.title,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(top = VerseSpacing.sm)
                    .heightIn(min = 40.dp),
            )
            LibraryMetadataLine(entry = entry, score = score, isIdentifying = isIdentifying)
        }
    }
}

/**
 * One metadata line under the title: gold star + rating when the score
 * is known, then the type, then reading progress when started.
 * Segments that do not apply are simply absent; the line height is
 * reserved so grid rows stay aligned. The type word appears only
 * when the type is known for sure: while a title is being
 * identified the line says so, and a failed or unresolved title
 * shows progress only — never a guessed type.
 */
@Composable
private fun LibraryMetadataLine(
    entry: UnifiedLibraryLogic.Entry,
    score: Int?,
    isIdentifying: Boolean = false,
) {
    val rating = formatVerseRating(score)
    val typeText = when {
        isIdentifying -> stringResource(MR.strings.verse_library_identifying)
        entry.typeResolved -> workTypeLabel(entry.type)
        else -> null
    }
    val hasProgress = entry.readCount > 0 && entry.totalCount > 0
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(VerseSpacing.xs),
        modifier = Modifier.heightIn(min = 18.dp),
    ) {
        if (rating != null) {
            Icon(
                imageVector = Icons.Filled.Star,
                contentDescription = null,
                tint = verseGoldTextColor(),
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = rating,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
            )
            if (typeText != null || hasProgress) {
                MetadataSeparator()
            }
        }
        if (typeText != null) {
            Text(
                text = typeText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
        if (hasProgress) {
            // The rating block already separated rating from what
            // follows; only a type word needs its own separator.
            if (typeText != null) {
                MetadataSeparator()
            }
            Text(
                text = stringResource(
                    MR.strings.verse_library_progress_short,
                    entry.readCount,
                    entry.totalCount,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                // Weighted so large font scales shrink this segment
                // instead of clipping it off the card.
                modifier = Modifier.weight(1f, fill = false),
            )
        }
    }
}

@Composable
private fun MetadataSeparator() {
    Text(
        text = "·",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
    )
}

@Composable
internal fun UnreadBadge(
    count: Long,
    modifier: Modifier = Modifier,
) {
    val unreadDescription = stringResource(MR.strings.verse_library_unread_count, count)
    Box(
        modifier = modifier
            .semantics { contentDescription = unreadDescription }
            .clip(RoundedCornerShape(VerseRadius.pill))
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChangeUnifiedCategoryDialog(
    categories: List<UnifiedLibraryLogic.UnifiedCategory>,
    onSelect: (UnifiedLibraryLogic.UnifiedCategory) -> Unit,
    onCreateAndMove: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var newListName by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        text = {
            // The list is the slot root so the create block
            // scrolls with the categories at short heights
            // instead of squeezing the list to a sliver. The
            // title is the first list item for the same reason:
            // in the dialog's title slot its lines ate the
            // fixed chrome budget at short heights and large
            // font scales, while as a scroll item the dismiss
            // button stays pinned and fully visible.
            LazyColumn {
                item(key = "title") {
                    Text(
                        text = stringResource(MR.strings.action_move_category),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .padding(bottom = VerseSpacing.lg)
                            .semantics { heading() },
                    )
                }
                item(key = "create-row") {
                    // Side by side only where the field stays
                    // usable: the unweighted Create button is
                    // measured first and a narrow slot left the
                    // field a sliver (96dp at 320dp wide, nothing
                    // at fontScale 1.6). 400dp is the widest
                    // locale pair's price, ported over all 67
                    // locales: Tamil's Create label measures
                    // 130dp at 15sp Bold by advance sum (120dp
                    // shaped), so label + button padding (48dp)
                    // + row gap (8dp) + the 140dp field floor
                    // needs 326dp of slot, 345dp with 15% shaping
                    // slack — the 400dp line covers it. Below
                    // 400dp, or at any raised font scale, the
                    // field and Create stack full-width (the
                    // field keeps the whole slot, at least 224dp
                    // at 320dp wide).
                    BoxWithConstraints(
                        modifier = Modifier.padding(bottom = VerseSpacing.md),
                    ) {
                        val stacked = maxWidth < 400.dp ||
                            LocalDensity.current.fontScale > 1f
                        // The field label sits above the field,
                        // not in its label slot: the slot
                        // ellipsized this hint in 124 cells at
                        // fontScale 2.0 alone, while a label above
                        // wraps in full. TalkBack keeps the
                        // association through the field's content
                        // description; the visible label is
                        // cleared from semantics so it is not
                        // announced twice.
                        val newListHint = stringResource(
                            MR.strings.verse_library_new_list_hint,
                        )
                        if (stacked) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
                            ) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(
                                        VerseSpacing.xs,
                                    ),
                                ) {
                                    Text(
                                        text = newListHint,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.clearAndSetSemantics {},
                                    )
                                    OutlinedTextField(
                                        value = newListName,
                                        onValueChange = { newListName = it },
                                        singleLine = true,
                                        shape = RoundedCornerShape(VerseRadius.card),
                                        colors = OutlinedTextFieldDefaults.colors(
                                            unfocusedBorderColor = MaterialTheme.colorScheme
                                                .outlineVariant,
                                            focusedBorderColor = verseGoldTextColor(),
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .semantics { contentDescription = newListHint },
                                    )
                                }
                                VerseSecondaryButton(
                                    text = stringResource(MR.strings.verse_library_create_list),
                                    onClick = { onCreateAndMove(newListName) },
                                    enabled = newListName.isNotBlank(),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        } else {
                            Row(
                                verticalAlignment = Alignment.Bottom,
                                horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
                            ) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(
                                        VerseSpacing.xs,
                                    ),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(
                                        text = newListHint,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.clearAndSetSemantics {},
                                    )
                                    OutlinedTextField(
                                        value = newListName,
                                        onValueChange = { newListName = it },
                                        singleLine = true,
                                        shape = RoundedCornerShape(VerseRadius.card),
                                        colors = OutlinedTextFieldDefaults.colors(
                                            unfocusedBorderColor = MaterialTheme.colorScheme
                                                .outlineVariant,
                                            focusedBorderColor = verseGoldTextColor(),
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .semantics { contentDescription = newListHint },
                                    )
                                }
                                VerseSecondaryButton(
                                    text = stringResource(MR.strings.verse_library_create_list),
                                    onClick = { onCreateAndMove(newListName) },
                                    enabled = newListName.isNotBlank(),
                                )
                            }
                        }
                    }
                }
                items(categories, key = { it.key }) { category ->
                    val categoryName = if (category.isSystem) {
                        stringResource(MR.strings.verse_library_category_main)
                    } else {
                        category.displayName
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .semantics(mergeDescendants = true) {
                                contentDescription = categoryName
                                role = Role.Button
                            }
                            .clickable { onSelect(category) }
                            .padding(vertical = VerseSpacing.md, horizontal = VerseSpacing.xs),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.Label,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(modifier = Modifier.size(VerseSpacing.md))
                        Text(
                            text = categoryName,
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            ) {
                Text(text = stringResource(MR.strings.action_cancel))
            }
        },
    )
}

/** Separator for staged hidden-list names kept in one saveable string. */
private const val UNHIDE_SEPARATOR = "\u0001"

/**
 * Filter sheet: sort, list choice and showing hidden lists are all
 * staged until Done; Cancel discards every staged change. Staging
 * survives rotation within one opening (keyed by [session]). The
 * list radios cover every list, empty ones included, with true
 * list sizes, so nothing is silently missing while searching.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun LibraryFilterSheet(
    state: UnifiedLibraryScreenModel.State,
    session: Int,
    selectedCategoryKey: String?,
    onSortChange: (MangaLibrarySort) -> Unit,
    onSelectCategory: (UnifiedLibraryScreenModel.Page) -> Unit,
    onUnhideCategory: (UnifiedLibraryScreenModel.HiddenCategory) -> Unit,
    onStagedListGone: () -> Unit,
    onDismiss: () -> Unit,
) {
    var stagedSortSerialized by rememberSaveable(session) {
        mutableStateOf(state.sortMode.serialize())
    }
    val stagedSort = MangaLibrarySort.deserialize(stagedSortSerialized)
    var stagedCategoryKey by rememberSaveable(session) {
        mutableStateOf(selectedCategoryKey)
    }
    // Hidden lists the user chose to show, staged like everything
    // else in this sheet: applied on Done, discarded on Cancel.
    // Names ride in one saveable string so staging survives
    // rotation within the opening.
    var stagedUnhideJoined by rememberSaveable(session) { mutableStateOf("") }
    val stagedUnhideNames = stagedUnhideJoined
        .split(UNHIDE_SEPARATOR)
        .filter { it.isNotBlank() }
        .toSet()
    fun toggleStagedUnhide(name: String) {
        val updated = if (name in stagedUnhideNames) {
            stagedUnhideNames - name
        } else {
            stagedUnhideNames + name
        }
        stagedUnhideJoined = updated.joinToString(UNHIDE_SEPARATOR)
    }
    val sortOptions = listOf(
        MangaLibrarySort.Type.Alphabetical to MR.strings.action_sort_alpha,
        MangaLibrarySort.Type.LastRead to MR.strings.action_sort_last_read,
        MangaLibrarySort.Type.LastUpdate to MR.strings.action_sort_last_manga_update,
        MangaLibrarySort.Type.UnreadCount to MR.strings.action_sort_unread_count,
        MangaLibrarySort.Type.TotalChapters to MR.strings.action_sort_total,
        MangaLibrarySort.Type.ChapterFetchDate to MR.strings.action_sort_chapter_fetch_date,
        MangaLibrarySort.Type.DateAdded to MR.strings.action_sort_date_added,
        MangaLibrarySort.Type.Random to MR.strings.action_sort_random,
    )
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        LazyColumn(
            contentPadding = PaddingValues(
                start = VerseSpacing.screen,
                end = VerseSpacing.screen,
                bottom = VerseSpacing.xl,
            ),
            verticalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
        ) {
            item {
                Text(
                    text = stringResource(MR.strings.verse_library_filter),
                    style = MaterialTheme.typography.titleLarge,
                )
            }
            item {
                Text(
                    text = stringResource(MR.strings.action_sort),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = VerseSpacing.md),
                )
            }
            items(sortOptions) { (type, labelRes) ->
                val sortLabel = stringResource(labelRes)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .semantics(mergeDescendants = true) {
                            contentDescription = sortLabel
                            role = Role.RadioButton
                            selected = stagedSort.type == type
                        }
                        .clickable {
                            stagedSortSerialized =
                                MangaLibrarySort(type, stagedSort.direction).serialize()
                        }
                        .padding(vertical = VerseSpacing.xs),
                ) {
                    // The row is the one radio stop; the button
                    // only shows state.
                    RadioButton(
                        selected = stagedSort.type == type,
                        onClick = null,
                        colors = RadioButtonDefaults.colors(
                            selectedColor = verseGoldTextColor(),
                        ),
                    )
                    Text(text = sortLabel)
                }
            }
            item {
                val directionLabel = stringResource(
                    if (stagedSort.isAscending) {
                        MR.strings.sort_direction_ascending
                    } else {
                        MR.strings.sort_direction_descending
                    },
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .semantics(mergeDescendants = true) {
                            contentDescription = directionLabel
                            role = Role.Button
                        }
                        .clickable {
                            stagedSortSerialized = MangaLibrarySort(
                                stagedSort.type,
                                if (stagedSort.isAscending) {
                                    MangaLibrarySort.Direction.Descending
                                } else {
                                    MangaLibrarySort.Direction.Ascending
                                },
                            ).serialize()
                        }
                        .padding(vertical = VerseSpacing.md, horizontal = VerseSpacing.xs),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.SwapVert,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.size(VerseSpacing.md))
                    Text(text = directionLabel)
                }
            }
            item {
                Text(
                    text = stringResource(MR.strings.verse_library_lists_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = VerseSpacing.md),
                )
            }
            if (state.hiddenCategories.isNotEmpty()) {
                item {
                    Text(
                        text = stringResource(
                            MR.strings.verse_library_lists_showing,
                            state.visibleCategoryCount,
                            state.totalCategoryCount,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(state.allPages, key = { it.category.key }) { page ->
                val name = if (page.category.isSystem) {
                    stringResource(MR.strings.verse_library_category_main)
                } else {
                    page.category.displayName
                }
                val chipLabel = stringResource(
                    MR.strings.verse_library_category_chip,
                    name,
                    page.totalCount,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .semantics(mergeDescendants = true) {
                            contentDescription = chipLabel
                            role = Role.RadioButton
                            selected = page.category.key == stagedCategoryKey
                        }
                        .clickable { stagedCategoryKey = page.category.key }
                        .padding(vertical = VerseSpacing.xs),
                ) {
                    RadioButton(
                        selected = page.category.key == stagedCategoryKey,
                        onClick = null,
                        colors = RadioButtonDefaults.colors(
                            selectedColor = verseGoldTextColor(),
                        ),
                    )
                    Text(
                        text = chipLabel,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            items(state.hiddenCategories, key = { it.name }) { hidden ->
                val stagedToShow = hidden.name in stagedUnhideNames
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .padding(vertical = VerseSpacing.xs),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = hidden.name,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = stringResource(
                                if (stagedToShow) {
                                    MR.strings.verse_library_list_will_show
                                } else {
                                    MR.strings.verse_library_list_hidden
                                },
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    VerseSecondaryButton(
                        text = stringResource(
                            if (stagedToShow) {
                                MR.strings.verse_library_list_keep_hidden
                            } else {
                                MR.strings.verse_library_list_show
                            },
                        ),
                        onClick = { toggleStagedUnhide(hidden.name) },
                    )
                }
            }
            item {
                // Cancel and Done share the row only while both
                // labels stay whole in it. Split evenly, each
                // label gets 92dp at 320dp wide (112 at 360, 128
                // at 393) after the 8dp gap and the buttons' 48dp
                // of horizontal padding, and ported over all 67
                // locales the widest single words (Malayalam Done
                // at 227dp, Sorani Cancel at 195dp, fontScale 2.0)
                // break mid-word inside that share while the
                // unbounded labels grow tall. The split is
                // measured, not guessed: the real labels are
                // measured with a [TextMeasurer], side by side
                // survives only where both fit three lines with
                // no word broken, and everywhere else Done stacks
                // full width above Cancel, where each label gets
                // 240dp or more and every locale fits two lines
                // whole. The buttons are the last item of this
                // scrolling list, so the taller stack only extends
                // the scroll range (the whole block is at most
                // 136dp with its top padding, far under a 568dp
                // screen's sheet viewport) and both actions stay
                // reachable at the scroll end. TalkBack follows
                // the layout in both shapes: Cancel then Done
                // side by side, Done then Cancel stacked. The
                // staged semantics are untouched: Done applies,
                // Cancel discards, exactly as before.
                val cancelText = stringResource(MR.strings.action_cancel)
                val doneText = stringResource(MR.strings.verse_library_done)
                val applyDone = {
                    onSortChange(stagedSort)
                    state.hiddenCategories
                        .filter { it.name in stagedUnhideNames }
                        .forEach(onUnhideCategory)
                    stagedCategoryKey?.let { key ->
                        val stagedPage = state.allPages
                            .firstOrNull { it.category.key == key }
                        if (stagedPage != null) {
                            onSelectCategory(stagedPage)
                        } else {
                            // The staged list was deleted
                            // while the sheet was open: say
                            // so instead of silently
                            // keeping the old list.
                            onStagedListGone()
                        }
                    }
                    onDismiss()
                }
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = VerseSpacing.lg),
                ) {
                    val labelStyle = MaterialTheme.typography.labelLarge
                    val density = LocalDensity.current
                    val layoutDirection = LocalLayoutDirection.current
                    val measurer = rememberTextMeasurer()
                    val sideBySide = remember(
                        cancelText,
                        doneText,
                        maxWidth,
                        measurer,
                        density.density,
                        density.fontScale,
                        layoutDirection,
                        labelStyle,
                    ) {
                        librarySheetSideBySide(
                            measurer = measurer,
                            density = density,
                            layoutDirection = layoutDirection,
                            cancelText = cancelText,
                            doneText = doneText,
                            labelStyle = labelStyle,
                            rowWidth = maxWidth,
                        )
                    }
                    if (sideBySide) {
                        Row(
                            horizontalArrangement =
                            Arrangement.spacedBy(VerseSpacing.sm),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            VerseSecondaryButton(
                                text = cancelText,
                                onClick = onDismiss,
                                modifier = Modifier.weight(1f),
                            )
                            VersePrimaryButton(
                                text = doneText,
                                onClick = applyDone,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    } else {
                        Column(
                            verticalArrangement =
                            Arrangement.spacedBy(VerseSpacing.sm),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            VersePrimaryButton(
                                text = doneText,
                                onClick = applyDone,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            VerseSecondaryButton(
                                text = cancelText,
                                onClick = onDismiss,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * True when the filter sheet's Cancel and Done buttons may sit
 * side by side: each takes half the row after the 8dp gap, and
 * each label keeps 48dp of button padding (24dp a side), so both
 * labels must fit that share in at most three lines with no word
 * broken. An unbounded row (no call site has one) keeps the old
 * side-by-side shape.
 */
private fun librarySheetSideBySide(
    measurer: TextMeasurer,
    density: Density,
    layoutDirection: LayoutDirection,
    cancelText: String,
    doneText: String,
    labelStyle: TextStyle,
    rowWidth: Dp,
): Boolean {
    if (!rowWidth.isFinite) return true
    val rowPx = with(density) { rowWidth.roundToPx() }
    val gapPx = with(density) { VerseSpacing.sm.roundToPx() }
    // Button chrome around the label: 24dp of horizontal padding
    // on both sides, no icon on either button.
    val chromePx = with(density) { 48.dp.roundToPx() }
    val availPx = (rowPx - gapPx) / 2 - chromePx
    return librarySheetLabelFits(
        measurer,
        density,
        layoutDirection,
        cancelText,
        labelStyle,
        availPx,
    ) &&
        librarySheetLabelFits(
            measurer,
            density,
            layoutDirection,
            doneText,
            labelStyle,
            availPx,
        )
}

/**
 * True when [text] fits [maxWidthPx] in at most three lines with
 * no word broken: the wrapped line count covers tall wrapping,
 * and the widest unbreakable segment (split after spaces, hyphens
 * and slashes, where line breaking may split) covers mid-word
 * breaks the line count hides. Scripts without spaces read as
 * one segment and fail safe toward stacking.
 */
private fun librarySheetLabelFits(
    measurer: TextMeasurer,
    density: Density,
    layoutDirection: LayoutDirection,
    text: String,
    style: TextStyle,
    maxWidthPx: Int,
): Boolean {
    if (maxWidthPx <= 0) return false
    val layout = measurer.measure(
        text = AnnotatedString(text),
        style = style,
        constraints = Constraints(maxWidth = maxWidthPx),
        layoutDirection = layoutDirection,
        density = density,
    )
    if (layout.lineCount > 3) return false
    return text.split(LIBRARY_SHEET_SEGMENT_REGEX).all { segment ->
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
private val LIBRARY_SHEET_SEGMENT_REGEX = Regex("(?<=[\\s\\-/])")
