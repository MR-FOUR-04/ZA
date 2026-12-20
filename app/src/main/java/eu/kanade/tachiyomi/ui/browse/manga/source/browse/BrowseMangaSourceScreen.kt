package eu.kanade.tachiyomi.ui.browse.manga.source.browse

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isFinite
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.core.util.ifMangaSourcesLoaded
import eu.kanade.presentation.browse.manga.MissingSourceScreen
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.theme.VerseRadius
import eu.kanade.presentation.theme.VerseSpacing
import eu.kanade.presentation.theme.components.CoverCard
import eu.kanade.presentation.theme.components.EmptyState
import eu.kanade.presentation.theme.components.ErrorState
import eu.kanade.presentation.theme.components.VerseFilterChip
import eu.kanade.presentation.theme.components.VerseSecondaryButton
import eu.kanade.presentation.theme.verseGoldTextColor
import eu.kanade.presentation.util.AssistContentScreen
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.ui.browse.manga.extension.details.MangaSourcePreferencesScreen
import eu.kanade.tachiyomi.ui.browse.manga.source.browse.BrowseMangaSourceScreenModel.Listing
import eu.kanade.tachiyomi.ui.browse.verse.CompactErrorRow
import eu.kanade.tachiyomi.ui.browse.verse.SkeletonCoverCell
import eu.kanade.tachiyomi.ui.browse.verse.SkeletonGrid
import eu.kanade.tachiyomi.ui.browse.verse.VerseGenres
import eu.kanade.tachiyomi.ui.browse.verse.VerseWorkClassifier
import eu.kanade.tachiyomi.ui.entries.manga.MangaScreen
import eu.kanade.tachiyomi.ui.sources.ContentTierDialog
import eu.kanade.tachiyomi.ui.webview.WebViewScreen
import eu.kanade.tachiyomi.util.system.LocaleHelper
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.receiveAsFlow
import mihon.presentation.core.util.collectAsLazyPagingItems
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.entries.manga.model.asMangaCover
import tachiyomi.domain.source.manga.model.StubMangaSource
import tachiyomi.domain.work.model.WorkType
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_retry
import tachiyomi.i18n.browse_genre_all
import tachiyomi.i18n.latest
import tachiyomi.i18n.loading
import tachiyomi.i18n.local_source_help_guide
import tachiyomi.i18n.popular
import tachiyomi.i18n.unified_search_hint
import tachiyomi.i18n.verse_catalogue_tier_hidden
import tachiyomi.i18n.verse_discover_catalogue_empty
import tachiyomi.i18n.verse_discover_catalogue_error
import tachiyomi.i18n.verse_discover_change_content_setting
import tachiyomi.i18n.verse_discover_clear_search
import tachiyomi.i18n.verse_discover_filters
import tachiyomi.i18n.verse_discover_genres
import tachiyomi.i18n.verse_discover_in_library
import tachiyomi.i18n.verse_discover_more_genres
import tachiyomi.i18n.verse_discover_website
import tachiyomi.i18n.work_type_anime
import tachiyomi.i18n.work_type_manga
import tachiyomi.i18n.work_type_manhua
import tachiyomi.i18n.work_type_manhwa
import tachiyomi.i18n.work_type_novel
import tachiyomi.i18n.work_type_other
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.LoadingScreen
import tachiyomi.source.local.entries.manga.LocalMangaSource

/**
 * Verse source catalogue: one source's titles as a cover grid.
 * Popular/Latest and the Filters button sit in their own row at
 * the top of the grid; genre chips sit in theirs, localized,
 * with the full genre set behind "More genres". Search runs as
 * the user types. Every cover opens that source entry itself.
 * Failures are one plain sentence with a Retry; loading is a
 * skeleton grid.
 */
data class BrowseMangaSourceScreen(
    val sourceId: Long,
    private val listingQuery: String?,
    private val initialGenre: String? = null,
) : Screen(), AssistContentScreen {

    private var assistUrl: String? = null

    override fun onProvideAssistUrl() = assistUrl

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content() {
        if (!ifMangaSourcesLoaded()) {
            LoadingScreen()
            return
        }

        val screenModel = rememberScreenModel {
            BrowseMangaSourceScreenModel(sourceId, listingQuery, initialGenre)
        }
        val state by screenModel.state.collectAsState()

        val navigator = LocalNavigator.currentOrThrow
        // Back first leaves the search or genre listing for
        // Popular; only from Popular/Latest does it leave the
        // catalogue. The AppBar back and the system back agree.
        // A missing source has no listing to clear back to, and
        // a tier-hidden catalogue shows no listing either: in
        // both states back leaves at once.
        // Missing covers both arrivals: a source already gone
        // at entry (the stub the manager hands back) and one
        // uninstalled while this catalogue sat in the back
        // stack (the model tracks it live). Either way the
        // missing-source state owns the screen, never the
        // tier-hidden one.
        val stubSource = screenModel.source as? StubMangaSource
            ?: if (state.sourceMissing) StubMangaSource.from(screenModel.source) else null
        val isMissingSource = stubSource != null
        val canClearSearch = state.listing is Listing.Search ||
            state.selectedGenre != null ||
            !state.toolbarQuery.isNullOrEmpty()
        val navigateUp: () -> Unit = {
            if (canClearSearch && !isMissingSource && !state.tierHidden) {
                screenModel.clearSearch()
            } else {
                navigator.pop()
            }
        }
        BackHandler(enabled = canClearSearch && !isMissingSource && !state.tierHidden) {
            screenModel.clearSearch()
        }

        if (stubSource != null) {
            MissingSourceScreen(
                source = stubSource,
                navigateUp = navigateUp,
            )
            return
        }

        if (state.tierHidden) {
            TierHiddenCatalogue(
                sourceName = screenModel.source.name,
                sourceLang = screenModel.source.lang.trim(),
                navigateUp = navigateUp,
            )
            return
        }

        val uriHandler = LocalUriHandler.current
        val onHelpClick = { uriHandler.openUri(LocalMangaSource.HELP_URL) }
        val onWebViewClick = f@{
            val source = screenModel.source as? HttpSource ?: return@f
            navigator.push(
                WebViewScreen(
                    url = source.baseUrl,
                    initialTitle = source.name,
                    sourceId = source.id,
                ),
            )
        }

        LaunchedEffect(screenModel.source) {
            assistUrl = (screenModel.source as? HttpSource)?.baseUrl
        }

        // Live search: typing searches after a short pause, so the
        // grid answers without a submit tap. Programmatic query
        // changes (genre taps, arriving with a query) already match
        // the listing and never re-trigger.
        LaunchedEffect(state.toolbarQuery) {
            val typed = state.toolbarQuery ?: return@LaunchedEffect
            val listingQuery = (state.listing as? Listing.Search)?.query
            if (typed == listingQuery) return@LaunchedEffect
            delay(SEARCH_DEBOUNCE_MS)
            if (typed.isBlank()) {
                if (state.selectedGenre != null) {
                    // Clearing the text over a genre listing
                    // keeps the genre: the listing returns to
                    // its genre-only results with the chip still
                    // selected. Only "All" (or the field's ✕)
                    // clears text and genre together.
                    screenModel.search("")
                } else {
                    screenModel.resetFilters()
                    screenModel.setListing(Listing.Popular)
                }
            } else {
                screenModel.search(typed)
            }
        }

        val mangaList = screenModel.mangaPagerFlowFlow.collectAsLazyPagingItems()
        // An empty or failed grid carries its own gold primary
        // (the empty state's action, the error state's Retry):
        // while one is on screen the Website text action goes
        // neutral instead of competing with it.
        val emptyPrimaryShown = mangaList.itemCount == 0 &&
            mangaList.loadState.refresh !is LoadState.Loading

        val keyboardController = LocalSoftwareKeyboardController.current
        val density = LocalDensity.current
        val imeVisible = WindowInsets.ime.getBottom(density) > 0
        // A terminal grid (empty or failed) ends the typing
        // task: the keyboard hides as it lands so the message
        // and its recovery button are on screen at arrival
        // instead of behind the keyboard at short heights. A
        // grid landing through the debounce keeps the keyboard
        // — the user may still be refining the query — and the
        // field stays visible for the next tap.
        LaunchedEffect(emptyPrimaryShown, mangaList.loadState.refresh) {
            if (emptyPrimaryShown) keyboardController?.hide()
        }

        Scaffold(
            topBar = {
                Column(modifier = Modifier.background(MaterialTheme.colorScheme.surface)) {
                    AppBar(
                        title = screenModel.source.name,
                        subtitle = LocaleHelper.getLocalizedDisplayName(screenModel.source.lang.trim()),
                        navigateUp = navigateUp,
                        actions = {
                            if (screenModel.source is HttpSource) {
                                TextButton(
                                    colors = ButtonDefaults.textButtonColors(
                                        contentColor = if (emptyPrimaryShown) {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        } else {
                                            verseGoldTextColor()
                                        },
                                    ),
                                    onClick = onWebViewClick,
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Public,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Spacer(modifier = Modifier.size(VerseSpacing.xs))
                                    Text(
                                        text = stringResource(MR.strings.verse_discover_website),
                                        style = MaterialTheme.typography.labelLarge,
                                    )
                                }
                            }
                        },
                    )
                    CatalogueSearchField(
                        query = state.toolbarQuery.orEmpty(),
                        // The field's ✕ (null) returns to the
                        // default Popular listing, not just an
                        // empty field over stale results.
                        onQueryChange = { query ->
                            if (query == null) {
                                screenModel.clearSearch()
                            } else {
                                screenModel.setToolbarQuery(query)
                            }
                        },
                        onSearch = { screenModel.search(it) },
                    )
                    // The controls live in the grid as its first
                    // item, not in this fixed column: fixed, the
                    // app bar, field, and two control rows could
                    // leave the grid a sliver of viewport at
                    // short heights and large font scales. The
                    // search field stays here — it is the one
                    // control the keyboard task needs fixed.
                }
            },
        ) { paddingValues ->
            CatalogueGrid(
                mangaList = mangaList,
                listing = state.listing,
                sourceLang = screenModel.source.lang.trim(),
                contentPadding = paddingValues,
                // While the keyboard is up the controls step
                // aside so the covers own the small viewport;
                // dismissing it brings them back at the top.
                showControls = !imeVisible,
                controls = {
                    CatalogueControls(
                        listing = state.listing,
                        supportsLatest = (screenModel.source as? CatalogueSource)
                            ?.supportsLatest == true,
                        genreOptions = state.genreOptions,
                        appendedGenreOptions = state.appendedGenreOptions,
                        selectedGenre = state.selectedGenre,
                        onPopularClick = {
                            screenModel.resetFilters()
                            screenModel.setListing(Listing.Popular)
                        },
                        onLatestClick = {
                            screenModel.resetFilters()
                            screenModel.setListing(Listing.Latest)
                        },
                        onGenreSelect = screenModel::selectGenre,
                        onFiltersClick = screenModel::openFilterSheet,
                    )
                },
                isLocalSource = screenModel.source is LocalMangaSource,
                onLocalSourceHelpClick = onHelpClick,
                onMangaClick = { manga ->
                    // The tapped entry itself opens: identity
                    // travels with the tap, never a title match.
                    navigator.push(MangaScreen(manga.id, fromSource = true))
                },
                onShowPopular = {
                    screenModel.resetFilters()
                    screenModel.setListing(Listing.Popular)
                },
            )
        }

        if (state.dialog is BrowseMangaSourceScreenModel.Dialog.Filter) {
            SourceFilterMangaDialog(
                onDismissRequest = { screenModel.setDialog(null) },
                // The sheet edits its own copy; only Apply
                // commits it to the listing and the genre chip.
                filters = state.sheetFilters ?: state.filters,
                onReset = screenModel::resetSheetFilters,
                onFilter = screenModel::applySheetFilters,
                onUpdate = screenModel::setSheetFilters,
                onOpenSettings = {
                    screenModel.setDialog(null)
                    navigator.push(MangaSourcePreferencesScreen(sourceId))
                },
            )
        }

        LaunchedEffect(Unit) {
            queryEvent.receiveAsFlow()
                .collectLatest {
                    when (it) {
                        is SearchType.Genre -> screenModel.searchGenre(it.txt)
                        is SearchType.Text -> screenModel.search(it.txt)
                    }
                }
        }
    }

    suspend fun search(query: String) = queryEvent.send(SearchType.Text(query))
    suspend fun searchGenre(name: String) = queryEvent.send(SearchType.Genre(name))

    companion object {
        private val queryEvent = Channel<SearchType>()
    }

    sealed class SearchType(val txt: String) {
        class Text(txt: String) : SearchType(txt)
        class Genre(txt: String) : SearchType(txt)
    }
}

/**
 * Terminal empty/error container for the catalogue: centers its
 * state when it fits the height under the top bar and scrolls when
 * it does not, so the recovery button is always fully visible and
 * tappable. Without it the state sat in a plain Box, where Compose
 * coerced the button below its wrapped content height at large
 * font scales (label clipped, tap target shrunk). The viewport is
 * measured with BoxWithConstraints — the real height left after
 * the Scaffold's top bar and insets, never an assumed constant —
 * and the inner box takes that height as its minimum: fitting
 * content centers with zero scroll range, taller content grows
 * the box and the column scrolls to the button. No
 * pull-to-refresh wraps these branches, so the scroll column
 * fights nothing; reading order stays message, then button.
 */
@Composable
private fun CatalogueTerminalState(content: @Composable () -> Unit) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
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
 * The catalogue while the content setting hides its source: the
 * grid is gone, the setting is named plainly, and its own dialog
 * is the way back. Raising the tier there restores the listing
 * underneath; back leaves the catalogue.
 */
@Composable
private fun TierHiddenCatalogue(
    sourceName: String,
    sourceLang: String,
    navigateUp: () -> Unit,
) {
    var showTierDialog by rememberSaveable { mutableStateOf(false) }
    if (showTierDialog) {
        ContentTierDialog(onDismiss = { showTierDialog = false })
    }
    val keyboardController = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        // The tier-hidden catalogue has no search field: a
        // keyboard left up from the listing hides so the
        // message and its action land visible.
        keyboardController?.hide()
    }
    Scaffold(
        topBar = {
            AppBar(
                title = sourceName,
                subtitle = LocaleHelper.getLocalizedDisplayName(sourceLang.trim()),
                navigateUp = navigateUp,
            )
        },
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
        ) {
            CatalogueTerminalState {
                EmptyState(
                    message = stringResource(MR.strings.verse_catalogue_tier_hidden),
                    actionLabel = stringResource(MR.strings.verse_discover_change_content_setting),
                    onAction = { showTierDialog = true },
                    // Same treatment as the work page's tier-hidden
                    // state: Shield for the setting, Tune on its action.
                    icon = Icons.Outlined.Shield,
                    actionIcon = Icons.Outlined.Tune,
                )
            }
        }
    }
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

/**
 * Localized label for a source-side genre name: known genres label
 * through the shared strings whatever language the source used;
 * unknown names stay as the source wrote them.
 */
@Composable
private fun localizedGenreLabel(rawGenre: String?): String? {
    if (rawGenre.isNullOrBlank()) return null
    // A combined option ("Action, Adventure") labels every
    // part it names: labeling it by its first part alone
    // would present a two-genre option as a plain one.
    val parts = VerseGenres.genreParts(rawGenre)
    if (parts.size <= 1) {
        val labelRes = VerseGenres.labelResForRaw(rawGenre)
        return if (labelRes != null) stringResource(labelRes) else rawGenre
    }
    val labels = ArrayList<String>(parts.size)
    for (part in parts) {
        val labelRes = VerseGenres.labelResForRaw(part)
        labels += if (labelRes != null) stringResource(labelRes) else part
    }
    return labels.joinToString(", ")
}

@Composable
private fun CatalogueSearchField(
    query: String,
    onQueryChange: (String?) -> Unit,
    onSearch: (String) -> Unit,
) {
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    OutlinedTextField(
        value = query,
        onValueChange = { onQueryChange(it) },
        placeholder = { Text(stringResource(MR.strings.unified_search_hint)) },
        leadingIcon = {
            Icon(
                imageVector = Icons.Filled.Search,
                contentDescription = null,
                modifier = Modifier.size(22.dp),
            )
        },
        trailingIcon = if (query.isNotEmpty()) {
            {
                IconButton(onClick = { onQueryChange(null) }) {
                    Icon(
                        imageVector = Icons.Filled.Clear,
                        contentDescription = stringResource(MR.strings.verse_discover_clear_search),
                    )
                }
            }
        } else {
            null
        },
        singleLine = true,
        shape = RoundedCornerShape(VerseRadius.card),
        // The focused edge uses the gold text token so it keeps
        // contrast on light surfaces too.
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = verseGoldTextColor(),
            cursorColor = verseGoldTextColor(),
        ),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(
            onSearch = {
                // The Search action ends the typing task: the
                // keyboard hides so the grid it asked for lands
                // on a full viewport.
                keyboardController?.hide()
                focusManager.clearFocus()
                onSearch(query)
            },
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = VerseSpacing.screen, vertical = VerseSpacing.sm),
    )
}

/**
 * Two calm rows instead of one chip wall: listings plus the
 * labeled Filters button first, then genres — a few localized
 * chips with the selected one kept in view, and the full set
 * behind "More genres". The controls render as the grid's
 * first item (the grid's content padding owns the horizontal
 * inset), so they scroll away with the covers instead of
 * starving the grid viewport from a fixed top bar.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun CatalogueControls(
    listing: Listing,
    supportsLatest: Boolean,
    genreOptions: List<String>,
    appendedGenreOptions: List<String>,
    selectedGenre: String?,
    onPopularClick: () -> Unit,
    onLatestClick: () -> Unit,
    onGenreSelect: (String?) -> Unit,
    onFiltersClick: () -> Unit,
) {
    var showAllGenres by rememberSaveable { mutableStateOf(false) }
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        // The listing chips and the Filters button share the
        // row only where their measured demand fits: the chips
        // at full intrinsic width, so a chip label never
        // squeezes, plus Filters at the smallest width where
        // its label fits two lines with no word broken. The
        // width/fontScale heuristic this replaces missed the
        // cells where the labels themselves overflowed — in
        // 107 ported cells Filters squeezed beside the chips
        // and wrapped past two lines, to eleven lines and
        // 456dp tall in the worst. Stacked, the chips wrap in
        // a flow row and Filters takes the full width under
        // them. TalkBack order is chips, then Filters, in
        // both shapes, and the controls stay the grid's first
        // item, stepping aside with the keyboard as before.
        val popularText = stringResource(MR.strings.popular)
        val latestText = stringResource(MR.strings.latest)
        val filtersText = stringResource(MR.strings.verse_discover_filters)
        val chipStyle = MaterialTheme.typography.titleSmall
        val labelStyle = MaterialTheme.typography.labelLarge
        val density = LocalDensity.current
        val layoutDirection = LocalLayoutDirection.current
        val measurer = rememberTextMeasurer()
        val plan = remember(
            popularText,
            latestText,
            filtersText,
            listing,
            supportsLatest,
            maxWidth,
            measurer,
            density.density,
            density.fontScale,
            layoutDirection,
            chipStyle,
            labelStyle,
        ) {
            catalogueControlsPlan(
                measurer = measurer,
                density = density,
                layoutDirection = layoutDirection,
                popularText = popularText,
                latestText = latestText,
                filtersText = filtersText,
                chipStyle = chipStyle,
                labelStyle = labelStyle,
                popularSelected = listing == Listing.Popular,
                latestSelected = listing == Listing.Latest,
                supportsLatest = supportsLatest,
                rowWidth = maxWidth,
            )
        }
        if (!plan.sideBySide) {
            Column(modifier = Modifier.padding(vertical = VerseSpacing.sm)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
                ) {
                    ListingChips(
                        listing = listing,
                        supportsLatest = supportsLatest,
                        onPopularClick = onPopularClick,
                        onLatestClick = onLatestClick,
                    )
                }
                Spacer(modifier = Modifier.height(VerseSpacing.sm))
                VerseSecondaryButton(
                    text = filtersText,
                    onClick = onFiltersClick,
                    icon = Icons.Outlined.Tune,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = VerseSpacing.sm),
                horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ListingChips(
                    listing = listing,
                    supportsLatest = supportsLatest,
                    onPopularClick = onPopularClick,
                    onLatestClick = onLatestClick,
                )
                Spacer(modifier = Modifier.weight(1f))
                VerseSecondaryButton(
                    text = filtersText,
                    onClick = onFiltersClick,
                    icon = Icons.Outlined.Tune,
                    modifier = Modifier.widthIn(max = plan.filtersMaxWidth),
                )
            }
        }
    }
    // The full chip set: the genre filter's options plus
    // the appended claims enforced through a second
    // filter. Row and sheet read this one set, so an
    // appended genre stays re-selectable in "More genres"
    // after it is toggled off.
    val allGenres = (genreOptions + appendedGenreOptions)
        .distinctBy { VerseGenres.genreOptionKey(it) }
    if (allGenres.isNotEmpty()) {
        // Membership is by option key (the option's part
        // set): a claimed genre the options already carry
        // under another spelling ("ACTION" claimed,
        // "Action" offered, or "Romance" beside "رومانسي")
        // must not add a second same-label chip beside it,
        // while a combined option ("Action, Adventure")
        // never stands in for the plain claim.
        val selectedKey = selectedGenre?.let { VerseGenres.genreOptionKey(it) }
        val visibleGenres = buildList {
            addAll(genreOptions.take(VISIBLE_GENRE_CHIPS))
            allGenres.forEach { genre ->
                if (none {
                        VerseGenres.genreOptionKey(it) ==
                            VerseGenres.genreOptionKey(genre)
                    } &&
                    (
                        genre in appendedGenreOptions ||
                            VerseGenres.genreOptionKey(genre) == selectedKey
                        )
                ) {
                    add(genre)
                }
            }
        }
        val listState = rememberLazyListState()
        LaunchedEffect(selectedGenre) {
            // A selected genre absent from the row (stale
            // claim) leaves the scroll where it is instead
            // of jumping to the All chip as if it were picked.
            val index = if (selectedKey == null) {
                0
            } else {
                visibleGenres.indexOfFirst {
                    VerseGenres.genreOptionKey(it) == selectedKey
                }.takeIf { it >= 0 }?.plus(1)
            }
            if (index != null) listState.animateScrollToItem(index)
        }
        LazyRow(
            state = listState,
            // The grid's content padding owns the horizontal
            // inset, so the chips align with the covers.
            contentPadding = PaddingValues(vertical = VerseSpacing.sm),
            horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
        ) {
            // Sentinel keys live in their own namespace: a
            // source option literally named "all" or "more"
            // keys as a genre option and can never collide
            // with the All / More-genres sentinels.
            item(key = "genre-sentinel-all") {
                VerseFilterChip(
                    label = stringResource(MR.strings.browse_genre_all),
                    selected = selectedGenre == null && listing !is Listing.Search,
                    onClick = { onGenreSelect(null) },
                )
            }
            items(visibleGenres, key = { "genre-option-$it" }) { genre ->
                // Selection compares option keys, so the chip
                // that highlights and toggles is the one the
                // claim names, whatever spelling it used.
                val isSelected = selectedKey != null &&
                    VerseGenres.genreOptionKey(genre) == selectedKey
                VerseFilterChip(
                    label = localizedGenreLabel(genre) ?: genre,
                    selected = isSelected,
                    onClick = { onGenreSelect(if (isSelected) null else genre) },
                )
            }
            if (allGenres.size > VISIBLE_GENRE_CHIPS) {
                item(key = "genre-sentinel-more") {
                    VerseFilterChip(
                        label = stringResource(MR.strings.verse_discover_more_genres),
                        selected = false,
                        onClick = { showAllGenres = true },
                    )
                }
            }
        }
    }
    if (showAllGenres) {
        GenreSheet(
            genreOptions = allGenres,
            selectedGenre = selectedGenre,
            listing = listing,
            onSelect = { genre ->
                onGenreSelect(genre)
                showAllGenres = false
            },
            onDismiss = { showAllGenres = false },
        )
    }
}

/**
 * The Popular/Latest listing chips, shared by both control
 * layouts. Each chip holds the 48dp touch-target width as
 * well as its height: the shortest labels measure under it
 * on their own. The controls plan budgets the same floor.
 */
@Composable
private fun ListingChips(
    listing: Listing,
    supportsLatest: Boolean,
    onPopularClick: () -> Unit,
    onLatestClick: () -> Unit,
) {
    VerseFilterChip(
        label = stringResource(MR.strings.popular),
        selected = listing == Listing.Popular,
        onClick = onPopularClick,
        modifier = Modifier.widthIn(min = 48.dp),
    )
    if (supportsLatest) {
        VerseFilterChip(
            label = stringResource(MR.strings.latest),
            selected = listing == Listing.Latest,
            onClick = onLatestClick,
            modifier = Modifier.widthIn(min = 48.dp),
        )
    }
}

/** How the catalogue controls lay out. */
private class CatalogueControlsPlan(
    val sideBySide: Boolean,
    val filtersMaxWidth: Dp,
)

/**
 * Measures the real chip and Filters labels and decides
 * whether they share the row (the SourceFilter header
 * pattern). The chips keep their full intrinsic width —
 * label, chip chrome, the selected chip's check slot, and
 * the 48dp target floor — so a chip label is never
 * squeezed or ellipsized by the row. Filters survives
 * beside them only where its two-line-clean minimum (the
 * smallest width fitting its label in two lines with no
 * word broken, plus the button's chrome) fits what the
 * chips and the three 8dp gaps leave; it then takes that
 * remainder, capped at its intrinsic width and never
 * below its minimum, so its label stays within two lines
 * and its height within 96dp. Otherwise the controls
 * stack. An unbounded row (no call site has one) keeps
 * the side-by-side shape.
 */
private fun catalogueControlsPlan(
    measurer: TextMeasurer,
    density: Density,
    layoutDirection: LayoutDirection,
    popularText: String,
    latestText: String,
    filtersText: String,
    chipStyle: TextStyle,
    labelStyle: TextStyle,
    popularSelected: Boolean,
    latestSelected: Boolean,
    supportsLatest: Boolean,
    rowWidth: Dp,
): CatalogueControlsPlan {
    if (!rowWidth.isFinite) {
        return CatalogueControlsPlan(
            sideBySide = true,
            filtersMaxWidth = Dp.Infinity,
        )
    }
    val rowPx = with(density) { rowWidth.roundToPx() }
    val gapPx = with(density) { VerseSpacing.sm.roundToPx() }
    // Chrome around the labels: a FilterChip pads 16dp a
    // side, and the selected chip's check slot (18dp icon,
    // 8dp gap, 8dp start pad instead of 16dp) adds 18dp
    // net, reserved here so the plan stays honest if the
    // chip draws its checkmark. The Filters button pads
    // 24dp a side and carries a 20dp icon with an 8dp gap.
    val chipChromePx = with(density) { 32.dp.roundToPx() }
    val checkmarkPx = with(density) { 18.dp.roundToPx() }
    val chipFloorPx = with(density) { 48.dp.roundToPx() }
    val filtersChromePx = with(density) { 76.dp.roundToPx() }
    fun labelWidthPx(text: String, style: TextStyle): Int = measurer.measure(
        text = AnnotatedString(text),
        style = style,
        softWrap = false,
        layoutDirection = layoutDirection,
        density = density,
    ).size.width
    fun chipWidthPx(text: String, selected: Boolean): Int = maxOf(
        chipFloorPx,
        labelWidthPx(text, chipStyle) +
            chipChromePx +
            if (selected) checkmarkPx else 0,
    )
    val chipsPx = chipWidthPx(popularText, popularSelected) +
        if (supportsLatest) {
            gapPx + chipWidthPx(latestText, latestSelected)
        } else {
            0
        }
    // The row's remaining gaps: last chip to spacer, spacer
    // to Filters. The Popular–Latest gap rides in chipsPx.
    val gapsPx = 2 * gapPx
    val filtersMinPx = catalogueMinWidthPx(
        measurer = measurer,
        density = density,
        layoutDirection = layoutDirection,
        text = filtersText,
        style = labelStyle,
        maxLines = 2,
        rowPx = rowPx,
    ) +
        filtersChromePx
    if (chipsPx + gapsPx + filtersMinPx <= rowPx) {
        val filtersAllocPx = minOf(
            labelWidthPx(filtersText, labelStyle) + filtersChromePx,
            rowPx - chipsPx - gapsPx,
        )
        return CatalogueControlsPlan(
            sideBySide = true,
            filtersMaxWidth = with(density) { filtersAllocPx.toDp() },
        )
    }
    return CatalogueControlsPlan(
        sideBySide = false,
        filtersMaxWidth = Dp.Infinity,
    )
}

/**
 * The smallest width where [text] fits [maxLines] lines
 * with no word broken, by binary search (fit only improves
 * as the width grows). Returns rowPx + 1 when even the
 * full row cannot keep it whole, which fails the
 * side-by-side sum and stacks the controls.
 */
private fun catalogueMinWidthPx(
    measurer: TextMeasurer,
    density: Density,
    layoutDirection: LayoutDirection,
    text: String,
    style: TextStyle,
    maxLines: Int,
    rowPx: Int,
): Int {
    fun fits(widthPx: Int): Boolean = catalogueTextFits(
        measurer = measurer,
        density = density,
        layoutDirection = layoutDirection,
        text = text,
        style = style,
        maxWidthPx = widthPx,
        maxLines = maxLines,
    )
    if (!fits(rowPx)) return rowPx + 1
    var lo = 1
    var hi = rowPx
    while (lo < hi) {
        val mid = (lo + hi) / 2
        if (fits(mid)) {
            hi = mid
        } else {
            lo = mid + 1
        }
    }
    return lo
}

/**
 * True when [text] fits [maxWidthPx] in at most [maxLines]
 * lines with no word broken: the wrapped line count covers
 * ellipsis, and the widest unbreakable segment (split after
 * spaces, hyphens and slashes, where line breaking may
 * split) covers mid-word breaks the line count hides.
 * Scripts without spaces read as one segment and fail safe
 * toward stacking.
 */
private fun catalogueTextFits(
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
    return text.split(CATALOGUE_SEGMENT_REGEX).all { segment ->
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
private val CATALOGUE_SEGMENT_REGEX = Regex("(?<=[\\s\\-/])")

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun GenreSheet(
    genreOptions: List<String>,
    selectedGenre: String?,
    listing: Listing,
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
            // reachable however many genres the source offers.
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
                        // Same rule as the chip row: "All" is the
                        // Popular/Latest state, never a text search
                        // that happens to select no genre.
                        selected = selectedGenre == null && listing !is Listing.Search,
                        onClick = { onSelect(null) },
                    )
                    genreOptions.forEach { genre ->
                        val isSelected = selectedGenre != null &&
                            VerseGenres.genreOptionKey(genre) ==
                            VerseGenres.genreOptionKey(selectedGenre)
                        VerseFilterChip(
                            label = localizedGenreLabel(genre) ?: genre,
                            selected = isSelected,
                            onClick = { onSelect(if (isSelected) null else genre) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CatalogueGrid(
    mangaList: LazyPagingItems<StateFlow<Manga>>,
    listing: Listing,
    sourceLang: String,
    contentPadding: PaddingValues,
    showControls: Boolean,
    controls: @Composable () -> Unit,
    isLocalSource: Boolean,
    onLocalSourceHelpClick: () -> Unit,
    onMangaClick: (Manga) -> Unit,
    onShowPopular: () -> Unit,
) {
    val refreshState = mangaList.loadState.refresh
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(contentPadding),
    ) {
        when {
            mangaList.itemCount == 0 && refreshState is LoadState.Error -> {
                CatalogueTerminalState {
                    ErrorState(
                        message = stringResource(MR.strings.verse_discover_catalogue_error),
                        onRetry = { mangaList.refresh() },
                    )
                }
            }

            mangaList.itemCount == 0 && refreshState is LoadState.Loading -> {
                SkeletonGrid(modifier = Modifier.padding(top = VerseSpacing.lg))
            }

            mangaList.itemCount == 0 -> {
                // Already on Popular, a "Popular" action would
                // change nothing; the honest action is Retry,
                // re-running the listing that came back empty.
                val alreadyPopular = listing == Listing.Popular
                CatalogueTerminalState {
                    EmptyState(
                        message = stringResource(MR.strings.verse_discover_catalogue_empty),
                        actionLabel = when {
                            isLocalSource -> stringResource(MR.strings.local_source_help_guide)
                            alreadyPopular -> stringResource(MR.strings.action_retry)
                            else -> stringResource(MR.strings.popular)
                        },
                        onAction = {
                            when {
                                isLocalSource -> onLocalSourceHelpClick()
                                alreadyPopular -> mangaList.refresh()
                                else -> onShowPopular()
                            }
                        },
                    )
                }
            }

            else -> {
                // Scroll position survives rotation; a listing
                // change (Popular/Latest/genre/search) starts
                // back at the top.
                val gridState = rememberSaveable(saver = LazyGridState.Saver) { LazyGridState() }
                LaunchedEffect(listing) {
                    if (mangaList.itemCount > 0) gridState.scrollToItem(0)
                }
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(110.dp),
                    state = gridState,
                    contentPadding = PaddingValues(VerseSpacing.screen),
                    horizontalArrangement = Arrangement.spacedBy(VerseSpacing.coverGap),
                    verticalArrangement = Arrangement.spacedBy(VerseSpacing.lg),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    // The controls are the grid's first item,
                    // not fixed chrome: at scroll position 0
                    // they stand where they stood in the top
                    // bar, but they consume scroll content
                    // instead of viewport, so the grid keeps
                    // the full remaining height at short
                    // heights and large font scales. The
                    // terminal and skeleton branches carry no
                    // controls — their one recovery action
                    // owns the screen — and while the keyboard
                    // is up the item steps aside so the covers
                    // own the small viewport.
                    if (showControls) {
                        item(
                            span = { GridItemSpan(maxLineSpan) },
                            key = "catalogue-controls",
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                controls()
                            }
                        }
                    }
                    items(
                        count = mangaList.itemCount,
                        key = { index -> mangaList.peek(index)?.value?.id ?: index },
                    ) { index ->
                        val mangaFlow = mangaList[index]
                        if (mangaFlow != null) {
                            val manga by mangaFlow.collectAsState()
                            val classified = VerseWorkClassifier.classifyManga(
                                manga.genre,
                                sourceLang,
                            )
                            CoverCard(
                                coverData = manga.asMangaCover(),
                                title = manga.title,
                                onClick = { onMangaClick(manga) },
                                badge = if (classified.contentDerived) {
                                    workTypeLabel(classified.type)
                                } else {
                                    null
                                },
                                subtitle = if (manga.favorite) {
                                    stringResource(MR.strings.verse_discover_in_library)
                                } else {
                                    // A format tag ("Manhwa") is the
                                    // badge's job; the subtitle names
                                    // a genre or stays empty.
                                    localizedGenreLabel(VerseGenres.subtitleGenre(manga.genre))
                                },
                                width = null,
                            )
                        } else {
                            // A not-yet-loaded cell shows a skeleton,
                            // never a blank hole.
                            SkeletonCoverCell()
                        }
                    }
                    when (mangaList.loadState.append) {
                        is LoadState.Loading -> {
                            item(span = { GridItemSpan(maxLineSpan) }, key = "append-loading") {
                                // Appending shows skeleton covers,
                                // never a bare spinner. TalkBack
                                // hears one polite loading status
                                // for the row, not silence.
                                val loadingDescription = stringResource(MR.strings.loading)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .semantics(mergeDescendants = true) {
                                            contentDescription = loadingDescription
                                            liveRegion = LiveRegionMode.Polite
                                        },
                                    horizontalArrangement = Arrangement.spacedBy(
                                        VerseSpacing.coverGap,
                                    ),
                                ) {
                                    repeat(3) {
                                        SkeletonCoverCell(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }

                        is LoadState.Error -> {
                            item(span = { GridItemSpan(maxLineSpan) }, key = "append-error") {
                                CompactErrorRow(
                                    message = stringResource(
                                        MR.strings.verse_discover_catalogue_error,
                                    ),
                                    onRetry = { mangaList.retry() },
                                )
                            }
                        }

                        else -> Unit
                    }
                }
            }
        }
    }
}

private const val VISIBLE_GENRE_CHIPS = 5
private const val SEARCH_DEBOUNCE_MS = 700L
