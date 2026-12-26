package eu.kanade.tachiyomi.ui.browse.unified

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.DragInteraction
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
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.ImageSearch
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isFinite
import androidx.compose.ui.unit.sp
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.Navigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.theme.VerseCover
import eu.kanade.presentation.theme.VerseRadius
import eu.kanade.presentation.theme.VerseSpacing
import eu.kanade.presentation.theme.components.CoverCard
import eu.kanade.presentation.theme.components.EmptyState
import eu.kanade.presentation.theme.components.ErrorState
import eu.kanade.presentation.theme.components.SectionHeader
import eu.kanade.presentation.theme.components.SkeletonRow
import eu.kanade.presentation.theme.components.VerseFilterChip
import eu.kanade.presentation.theme.components.formatVerseRating
import eu.kanade.presentation.theme.verseGoldTextColor
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.ui.browse.anime.source.browse.BrowseAnimeSourceScreen
import eu.kanade.tachiyomi.ui.browse.manga.source.browse.BrowseMangaSourceScreen
import eu.kanade.tachiyomi.ui.browse.verse.CompactErrorRow
import eu.kanade.tachiyomi.ui.browse.verse.VerseGenres
import eu.kanade.tachiyomi.ui.browse.vibe.VibeSearchScreen
import eu.kanade.tachiyomi.ui.entries.anime.AnimeScreen
import eu.kanade.tachiyomi.ui.entries.manga.MangaScreen
import eu.kanade.tachiyomi.ui.firstrun.VerseTourController
import eu.kanade.tachiyomi.ui.firstrun.tourTarget
import eu.kanade.tachiyomi.ui.sources.ContentTierDialog
import eu.kanade.tachiyomi.ui.sources.SourcesScreen
import eu.kanade.tachiyomi.ui.work.WorkDetailsScreen
import eu.kanade.tachiyomi.util.system.LocaleHelper
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import tachiyomi.domain.entries.anime.model.asAnimeCover
import tachiyomi.domain.entries.manga.model.asMangaCover
import tachiyomi.domain.work.model.SectionStatus
import tachiyomi.domain.work.model.TrendingWork
import tachiyomi.domain.work.model.UnifiedSearchSection
import tachiyomi.domain.work.model.WorkType
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_cancel
import tachiyomi.i18n.action_search
import tachiyomi.i18n.browse_clear_filters
import tachiyomi.i18n.home_empty_add_sources
import tachiyomi.i18n.library_filter_all
import tachiyomi.i18n.unified_search_exact_match
import tachiyomi.i18n.unified_search_hint
import tachiyomi.i18n.unified_search_show_more
import tachiyomi.i18n.unified_search_tab_all
import tachiyomi.i18n.verse_discover_change_content_setting
import tachiyomi.i18n.verse_discover_clear_search
import tachiyomi.i18n.verse_discover_found_in
import tachiyomi.i18n.verse_discover_found_in_explore
import tachiyomi.i18n.verse_discover_languages
import tachiyomi.i18n.verse_discover_no_match
import tachiyomi.i18n.verse_discover_no_results
import tachiyomi.i18n.verse_discover_open_sources
import tachiyomi.i18n.verse_discover_popular_searches
import tachiyomi.i18n.verse_discover_search_no_match_no_sources
import tachiyomi.i18n.verse_discover_search_no_sources
import tachiyomi.i18n.verse_discover_search_partial_empty
import tachiyomi.i18n.verse_discover_search_prompt
import tachiyomi.i18n.verse_discover_search_sources_off
import tachiyomi.i18n.verse_discover_search_unreachable
import tachiyomi.i18n.verse_discover_sources_language_hidden
import tachiyomi.i18n.verse_discover_sources_tier_hidden
import tachiyomi.i18n.verse_discover_trending
import tachiyomi.i18n.verse_discover_trending_error
import tachiyomi.i18n.verse_discover_trending_tier_hidden
import tachiyomi.i18n.verse_search_clear_genre
import tachiyomi.i18n.verse_search_genre_by_name
import tachiyomi.i18n.verse_search_genre_chip
import tachiyomi.i18n.verse_search_locals_only_language_hidden
import tachiyomi.i18n.verse_search_locals_only_sources_off
import tachiyomi.i18n.verse_search_locals_only_tier_hidden
import tachiyomi.i18n.verse_vibe_cover_subtitle
import tachiyomi.i18n.verse_vibe_cover_title
import tachiyomi.i18n.verse_vibe_entry
import tachiyomi.i18n.verse_vibe_entry_subtitle
import tachiyomi.i18n.work_type_anime
import tachiyomi.i18n.work_type_manga
import tachiyomi.i18n.work_type_manhua
import tachiyomi.i18n.work_type_manhwa
import tachiyomi.i18n.work_type_novel
import tachiyomi.i18n.work_type_other
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.TextButton
import tachiyomi.presentation.core.i18n.stringResource

/**
 * Unified search: one query across every installed source, results
 * grouped by source with covers. Language and type chips narrow the
 * sources shown; each source loads, fails, and retries on its own.
 * Arriving from a related work pins the exact-match section first,
 * highlights the match, and announces the opening so it can be
 * cancelled instead of surprising the user.
 */
data class UnifiedSearchScreen(
    val initialQuery: String = "",
    val initialGenre: String? = null,
    val highlightTitles: List<String> = emptyList(),
    val autoOpenSingleExact: Boolean = false,
) : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val screenModel = rememberScreenModel {
            UnifiedSearchScreenModel(
                initialQuery = initialQuery,
                initialGenre = initialGenre,
                highlightTitles = highlightTitles,
                autoOpenSingleExact = autoOpenSingleExact,
            )
        }
        val state by screenModel.state.collectAsState()
        var showTierDialog by rememberSaveable { mutableStateOf(false) }
        if (showTierDialog) {
            ContentTierDialog(onDismiss = { showTierDialog = false })
        }

        val keyboardController = LocalSoftwareKeyboardController.current
        val density = LocalDensity.current
        val imeVisible = WindowInsets.ime.getBottom(density) > 0
        // A terminal state (empty, error, no sources) ends the
        // typing task: the keyboard hides as it lands so the
        // message and its recovery button are on screen at
        // arrival instead of behind the keyboard at short
        // heights. A results list landing through the debounce
        // keeps the keyboard — the user may still be refining
        // the query — and so does the prompt. The field stays
        // visible; tapping it brings the keyboard back. The
        // searched key and the searching flag ride along so a
        // re-search that lands terminal again hides it again,
        // while typing over a terminal state (the query goes
        // stale, the state un-lands) never fights the user.
        val terminalShown = when {
            !state.hasSources -> !state.sourcesDiagnosisPending

            !state.hasSearched || state.isSearching || state.isQueryStale -> false

            // A retry in flight renders the list's skeletons,
            // never a terminal verdict, so the keyboard stays
            // as the user left it until the flight lands; the
            // landing flips this true again and hides it then.
            state.isRetrying -> false

            state.totalFailure -> true

            !state.hasAnyResults -> !state.sourcesDiagnosisPending

            else -> false
        }
        LaunchedEffect(terminalShown, state.isSearching, state.searchedKey) {
            if (terminalShown) keyboardController?.hide()
        }

        // Dismissing the keyboard while the field keeps focus
        // (the hide-keyboard key, system back) is the user
        // taking over from an announced opening: the opening
        // must not navigate over the results they just
        // uncovered. The Search press also hides the keyboard
        // but clears focus first, so it never reads as this
        // dismissal and keeps its dedup exception. Only the
        // visible-to-hidden transition counts, so an opening
        // that arms after the keyboard is already down — the
        // user dismissed it while waiting for results — still
        // opens.
        var fieldFocused by remember { mutableStateOf(false) }
        var wasImeVisible by remember { mutableStateOf(false) }
        LaunchedEffect(imeVisible, fieldFocused, state.pendingAutoOpen) {
            if (wasImeVisible &&
                !imeVisible &&
                fieldFocused &&
                state.pendingAutoOpen != null
            ) {
                screenModel.cancelAutoOpen()
            }
            wasImeVisible = imeVisible
        }

        // The opening is announced first; any takeover cancels
        // it through the model's interaction hooks — a scroll
        // in any direction, a press anywhere on the results, a
        // tap on a result, a chip, a Retry, or a banner action,
        // reaching for the field, or dismissing the keyboard
        // all end the countdown instead of racing it. The one
        // press that keeps it is Search on the question the
        // opening already answers: it affirms that question,
        // and the opening is its answer.
        //
        // While accessibility exploration is active (TalkBack
        // touch exploration, or any accessibility service such
        // as Switch Access dwelling on controls — the same
        // gate that pauses the Home hero's auto-rotation) the
        // countdown does not run at all: a swipe through the
        // results takes longer than the sighted window, the
        // Polite announcement queues behind current speech,
        // and Cancel sits many traversal swipes from the
        // field, so a timed opening would navigate over the
        // exploration almost every time. The banner and the
        // exact-match highlight persist instead, and the
        // opening happens only when the user activates the
        // card; Cancel and every scroll cancel keep working.
        // Exploration turning on mid-countdown cancels the
        // delay (the effect relaunches suppressed), and
        // turning off resumes sighted behaviour with a fresh
        // full window. The fire-time re-check reads the
        // manager directly, so a toggle that raced the
        // listeners still cannot be navigated over.
        val context = LocalContext.current
        val explorationActive = rememberExplorationActive(context)
        LaunchedEffect(state.pendingAutoOpen, explorationActive) {
            val item = state.pendingAutoOpen ?: return@LaunchedEffect
            if (explorationActive) return@LaunchedEffect
            delay(AUTO_OPEN_DELAY_MS)
            if (accessibilityExplorationActive(context)) {
                return@LaunchedEffect
            }
            screenModel.consumeAutoOpen()
            openItem(navigator, item)
        }

        var firstQueryEffect by remember { mutableStateOf(true) }
        LaunchedEffect(state.query) {
            // The model already searched initialQuery in init; only react to edits.
            if (firstQueryEffect) {
                firstQueryEffect = false
                return@LaunchedEffect
            }
            if (state.query.isBlank()) {
                // Genre mode keeps its results with an empty field;
                // only a cleared text search returns to the prompt.
                if (state.activeGenre == null) screenModel.clearResults()
            } else {
                delay(SEARCH_DEBOUNCE_MS)
                screenModel.search()
            }
        }

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = stringResource(MR.strings.action_search),
                    navigateUp = navigator::pop,
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { paddingValues ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
            ) {
                SearchField(
                    query = state.query,
                    onQueryChange = screenModel::updateQuery,
                    onSearch = { screenModel.search() },
                    onFocusChanged = { focused ->
                        fieldFocused = focused
                        // Reaching for the field takes over from
                        // an announced opening: the user is about
                        // to type a new question, and the opening
                        // must not navigate over their first
                        // keystrokes. Guarded on an opening being
                        // armed — the entry autofocus fires before
                        // any opening can arm, and recording a
                        // cancel there would poison the opening
                        // the arrival search is about to arm.
                        if (focused && state.pendingAutoOpen != null) {
                            screenModel.cancelAutoOpen()
                        }
                    },
                    // A press or key-down inside the field is
                    // the same takeover when focus is already
                    // there: hunting the cursor or the keyboard
                    // without changing the text still ends the
                    // countdown. Armed-guarded like the focus
                    // gain, for the same entry reason.
                    onTakeover = {
                        if (state.pendingAutoOpen != null) {
                            screenModel.cancelAutoOpen()
                        }
                    },
                    // Arriving for a genre opens on its results,
                    // and arriving on a terminal state opens on
                    // its message — not on a keyboard covering
                    // either.
                    autoFocus = initialGenre == null && !terminalShown,
                )
                val terminalDiagnosisShown = state.hasSearched &&
                    !state.isSearching &&
                    !state.isRetrying &&
                    !state.isQueryStale &&
                    !state.hasAnyResults &&
                    !state.totalFailure &&
                    !state.partialFailure &&
                    (
                        state.tierHiddenBehindLocals ||
                            state.languageHiddenBehindLocals ||
                            state.turnedOffBehindLocals
                        )
                // The chips and banners above the results travel
                // into ResultsList as one header: beside scrolling
                // results they form the list's first item, and a
                // terminal state scrolls them jointly with itself
                // (see TerminalState), so tall guidance can never
                // starve the results viewport or the state's
                // recovery button at large font scales. Fixed
                // above the list, the chip rows and the keyboard
                // together could shrink the viewport below zero
                // at short heights; as scroll content the list
                // keeps every dp the keyboard leaves, and the
                // chips return by scrolling back to the top.
                // While the keyboard is up the chips step aside
                // entirely: the user is typing, the viewport is
                // at its smallest, and dismissing the keyboard
                // brings them back at the top.
                val header: @Composable () -> Unit = {
                    // Language chips govern source search, not
                    // AniList trending, so they appear only once
                    // a search runs; showing them over the
                    // prompt would offer a control with nothing
                    // to act on.
                    if (!imeVisible &&
                        state.hasSearched &&
                        state.availableLanguages.size >= 2
                    ) {
                        LanguageChips(
                            languages = state.availableLanguages,
                            selected = state.languageCode,
                            onSelect = screenModel::setLanguageCode,
                            onUserScroll = screenModel::cancelAutoOpen,
                            explorationActive = explorationActive,
                            autoOpenArmed = { state.pendingAutoOpen != null },
                        )
                    }
                    // With no source able to search, the type
                    // chips would sit visible but inert over
                    // the add-sources empty state — a control
                    // with nothing to act on, like the language
                    // chips before a search runs.
                    if (!imeVisible && state.hasSources) {
                        TypeChips(
                            selected = state.typeFilter,
                            onSelect = screenModel::setTypeFilter,
                            onUserScroll = screenModel::cancelAutoOpen,
                            explorationActive = explorationActive,
                            autoOpenArmed = { state.pendingAutoOpen != null },
                        )
                    }
                    // The banner names the question the sections
                    // answer: the searched genre, which outlives the
                    // live genre's first-keystroke clearing, until
                    // the debounce replaces the question with the
                    // typed one. Keying on the live genre made the
                    // banner vanish while its results were still on
                    // screen.
                    (state.searchedGenre ?: state.activeGenre)?.let { genre ->
                        GenreBanner(
                            genre = genre,
                            onClear = screenModel::clearGenre,
                        )
                    }
                    // One explanation and one recovery action per
                    // state: while the prompt's tier-hidden
                    // trending state is showing, its EmptyState
                    // owns both, so the locals-mask banner stays
                    // down. In the terminal no-results state the
                    // behind-locals diagnoses (tier first, then
                    // language-hidden, then turned-off — the
                    // model's precedence everywhere) own the
                    // screen as its EmptyState, so their banner
                    // stays down there too; beside a partial
                    // failure it stays up, naming the sources that
                    // never searched while the retry covers the
                    // locals that failed.
                    when {
                        state.tierHiddenBehindLocals &&
                            !state.promptTrendingTierHidden &&
                            !terminalDiagnosisShown -> BehindLocalsBanner(
                            message = stringResource(
                                MR.strings.verse_search_locals_only_tier_hidden,
                            ),
                            actionLabel = stringResource(
                                MR.strings.verse_discover_change_content_setting,
                            ),
                            // The tap takes over from the
                            // announced opening: the dialog (and
                            // any re-search its change triggers)
                            // must never be navigated over by
                            // the opening timer.
                            onAction = {
                                screenModel.cancelAutoOpen()
                                showTierDialog = true
                            },
                            // Tune: the action opens the content
                            // setting, matching every other
                            // Change-setting action.
                            actionIcon = Icons.Outlined.Tune,
                        )

                        state.languageHiddenBehindLocals &&
                            !terminalDiagnosisShown -> BehindLocalsBanner(
                            message = stringResource(
                                MR.strings.verse_search_locals_only_language_hidden,
                            ),
                            actionLabel = stringResource(
                                MR.strings.verse_discover_open_sources,
                            ),
                            // Same takeover as the tier banner:
                            // leaving for the Sources room ends
                            // the announced opening.
                            onAction = {
                                screenModel.cancelAutoOpen()
                                navigator.push(SourcesScreen())
                            },
                            actionIcon = Icons.Filled.Add,
                        )

                        state.turnedOffBehindLocals &&
                            !terminalDiagnosisShown -> BehindLocalsBanner(
                            message = stringResource(
                                MR.strings.verse_search_locals_only_sources_off,
                            ),
                            actionLabel = stringResource(
                                MR.strings.verse_discover_open_sources,
                            ),
                            onAction = {
                                screenModel.cancelAutoOpen()
                                navigator.push(SourcesScreen())
                            },
                            actionIcon = Icons.Filled.Add,
                        )
                    }
                    state.pendingAutoOpen?.let { item ->
                        AutoOpenBanner(
                            sourceName = state.sourceNameOf(item).orEmpty(),
                            explorationActive = explorationActive,
                            onCancel = screenModel::cancelAutoOpen,
                        )
                    }
                }
                ResultsList(
                    header = header,
                    state = state,
                    onUserScroll = screenModel::cancelAutoOpen,
                    onRetryPrompt = screenModel::retryPromptTrending,
                    onItemClick = { item ->
                        screenModel.cancelAutoOpen()
                        openItem(navigator, item)
                    },
                    onTrendingClick = { work ->
                        // The user's own pick replaces the
                        // announced opening, like a result tap.
                        screenModel.cancelAutoOpen()
                        openTrendingWork(navigator, work)
                    },
                    onPopularSearchClick = { title ->
                        screenModel.updateQuery(title)
                        screenModel.search()
                    },
                    onVibeSearchClick = { coverFirst ->
                        screenModel.cancelAutoOpen()
                        navigator.push(VibeSearchScreen(coverFirst = coverFirst))
                    },
                    onShowMore = { section ->
                        screenModel.cancelAutoOpen()
                        // The catalogue continues the question the
                        // sections answer, not a half-typed newer
                        // one still waiting out its debounce: the
                        // genre comes from the searched question
                        // too, because the first keystroke clears
                        // the live genre while the sections still
                        // answer it until the debounce fires.
                        if (section.isAnime) {
                            navigator.push(
                                BrowseAnimeSourceScreen(
                                    section.sourceId,
                                    state.searchedQuery,
                                    initialGenre = state.searchedGenre,
                                ),
                            )
                        } else {
                            navigator.push(
                                BrowseMangaSourceScreen(
                                    section.sourceId,
                                    state.searchedQuery,
                                    initialGenre = state.searchedGenre,
                                ),
                            )
                        }
                    },
                    onRetryAll = screenModel::retryAllFailed,
                    // The recovery actions take over from the
                    // announced opening exactly like the
                    // banners above the results: no timer may
                    // navigate over the dialog or the Sources
                    // room the tap just opened.
                    onAddSources = {
                        screenModel.cancelAutoOpen()
                        navigator.push(SourcesScreen())
                    },
                    onChangeTier = {
                        screenModel.cancelAutoOpen()
                        showTierDialog = true
                    },
                    // In genre mode the field is already empty:
                    // clearing must leave genre mode, not re-set
                    // an empty query over the same results.
                    onClearSearch = {
                        if (state.activeGenre != null) {
                            screenModel.clearGenre()
                        } else {
                            screenModel.updateQuery("")
                        }
                    },
                    onClearFilters = screenModel::clearFilters,
                    uninstalledSourcesFooter = {
                        SearchUninstalledSourcesSection(typeFilter = state.typeFilter)
                    },
                )
            }
        }
    }

    /**
     * A result tap opens that source entry itself — entry id,
     * source and URL travel with the tap, so the page that opens
     * is always the work the user tapped, never a title lookalike.
     */
    private fun openItem(
        navigator: Navigator,
        item: UnifiedSearchScreenModel.UnifiedItem,
    ) {
        val manga = item.manga
        val anime = item.anime
        when {
            manga != null -> navigator.push(MangaScreen(manga.id, fromSource = true))
            anime != null -> navigator.push(AnimeScreen(anime.id, fromSource = true))
        }
    }

    private companion object {
        const val SEARCH_DEBOUNCE_MS = 700L
        const val AUTO_OPEN_DELAY_MS = 1_800L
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

/**
 * Trending taps open the work page only with a real AniList id;
 * anything else searches the title in the user's sources instead.
 * WorkDetails is never reached without an id.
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

/** Localized label for a canonical genre, or the raw name. */
@Composable
private fun genreLabel(canonicalGenre: String): String {
    val labelRes = VerseGenres.labelRes(canonicalGenre)
    return if (labelRes != null) stringResource(labelRes) else canonicalGenre
}

/**
 * Shared banner shell: message beside its action on wide screens,
 * stacked (message above, action end-aligned below) when the row
 * would squeeze the weighted message to a few characters per line —
 * narrow widths and large font scales, where a long label leaves the
 * message a sliver and the banner grows taller than the space above
 * the results. Stacking keeps both texts at full width; the scroll
 * containers around terminal states guarantee reachability either
 * way, stacking only shortens the scroll.
 */
@Composable
private fun BannerSurface(
    text: @Composable (Modifier) -> Unit,
    action: @Composable () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(VerseRadius.card),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = VerseSpacing.screen, vertical = VerseSpacing.sm),
    ) {
        BoxWithConstraints {
            val stacked = maxWidth < 360.dp ||
                (LocalDensity.current.fontScale > 1.3f && maxWidth < 420.dp)
            if (stacked) {
                Column(
                    modifier = Modifier.padding(
                        start = VerseSpacing.lg,
                        end = VerseSpacing.sm,
                        top = VerseSpacing.sm,
                        bottom = VerseSpacing.sm,
                    ),
                    horizontalAlignment = Alignment.End,
                ) {
                    text(Modifier.fillMaxWidth())
                    Spacer(modifier = Modifier.height(VerseSpacing.sm))
                    action()
                }
            } else {
                Row(
                    modifier = Modifier.padding(
                        start = VerseSpacing.lg,
                        end = VerseSpacing.sm,
                        top = VerseSpacing.sm,
                        bottom = VerseSpacing.sm,
                    ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    text(Modifier.weight(1f))
                    action()
                }
            }
        }
    }
}

/** The active genre search, named plainly, with its way out. */
@Composable
private fun GenreBanner(
    genre: String,
    onClear: () -> Unit,
) {
    BannerSurface(
        text = { modifier ->
            Text(
                text = stringResource(MR.strings.verse_search_genre_chip, genreLabel(genre)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = modifier,
            )
        },
        action = {
            TextButton(
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
                onClick = onClear,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(text = stringResource(MR.strings.verse_search_clear_genre))
            }
        },
    )
}

/**
 * Local files can search, but no extension source can (hidden
 * by the content setting, turned off, or hidden by the
 * language setting): said plainly at the top of whatever the
 * locals answer, first on screen before any result. The
 * action stays neutral — searching the locals is
 * allowed and ongoing, so the banner informs instead of taking
 * the screen's one gold primary from the results' own states.
 */
@Composable
private fun BehindLocalsBanner(
    message: String,
    actionLabel: String,
    onAction: () -> Unit,
    actionIcon: ImageVector,
) {
    BannerSurface(
        text = { modifier ->
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = modifier,
            )
        },
        action = {
            TextButton(
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
                onClick = onAction,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Icon(
                    imageVector = actionIcon,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(VerseSpacing.xs))
                Text(text = actionLabel)
            }
        },
    )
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
private fun SearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onFocusChanged: (Boolean) -> Unit,
    onTakeover: () -> Unit,
    autoFocus: Boolean,
) {
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    LaunchedEffect(Unit) {
        if (autoFocus && query.isEmpty()) focusRequester.requestFocus()
    }
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        placeholder = {
            SearchFieldPlaceholder(stringResource(MR.strings.unified_search_hint))
        },
        leadingIcon = {
            Icon(
                imageVector = Icons.Filled.Search,
                contentDescription = null,
                modifier = Modifier.size(22.dp),
            )
        },
        trailingIcon = if (query.isNotEmpty()) {
            {
                IconButton(onClick = { onQueryChange("") }) {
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
                // keyboard hides so the results it asked for
                // land on a full viewport.
                keyboardController?.hide()
                focusManager.clearFocus()
                onSearch()
            },
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = VerseSpacing.screen,
                vertical = VerseSpacing.sm,
            )
            .focusRequester(focusRequester)
            .onFocusChanged { onFocusChanged(it.isFocused) }
            // A key-down that changes no text (a hardware key,
            // an IME key event) is still the user at work in
            // the field; text-changing keys cancel through
            // onValueChange already. Nothing is consumed.
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown) onTakeover()
                false
            }
            .cancelOnPressDown(onTakeover),
    )
}

/**
 * The field's hint, sized so it always shows whole. At the
 * shipped bodyLarge size the single-line field truncated the
 * hint in 32 of 201 locale-width cells at fontScale 1.0 (23
 * of 67 locales at 320dp) and 192 of 201 at fontScale 2.0.
 * The size now shrinks in measured steps — the largest size
 * whose single-line width fits the exact text slot the
 * placeholder renders in (the BoxWithConstraints width
 * inside the placeholder slot, so plan and render measure
 * the same pixels) — down to an effective 11sp floor. Where
 * even the floor overflows (the Tamil and Malayalam hints
 * at 320dp, which need under 10sp), the placeholder is
 * omitted visually instead of showing clipped glyphs; the
 * Text still carries the full hint, so TalkBack reads it
 * whole either way. The line height stays at the base
 * style's, so the field's height never moves with the
 * placeholder size.
 */
@Composable
private fun SearchFieldPlaceholder(hint: String) {
    BoxWithConstraints {
        val baseStyle = MaterialTheme.typography.bodyLarge
        val density = LocalDensity.current
        val layoutDirection = LocalLayoutDirection.current
        val measurer = rememberTextMeasurer()
        val plan = remember(
            hint,
            maxWidth,
            measurer,
            density.density,
            density.fontScale,
            layoutDirection,
            baseStyle,
        ) {
            placeholderPlan(
                measurer = measurer,
                density = density,
                layoutDirection = layoutDirection,
                baseStyle = baseStyle,
                hint = hint,
                slotWidth = maxWidth,
            )
        }
        Text(
            text = hint,
            style = baseStyle.copy(fontSize = plan.fontSizeSp.sp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = if (plan.shown) Modifier else Modifier.alpha(0f),
        )
    }
}

/** How [SearchFieldPlaceholder] renders: its size, and whether it shows. */
private class PlaceholderPlan(
    val fontSizeSp: Float,
    val shown: Boolean,
)

/**
 * Measures the real hint and picks the largest size, in
 * quarter-sp steps from the base size down to an effective
 * 11sp floor, whose single-line width fits [slotWidth].
 * Below the floor the plan omits the placeholder visually;
 * the hint text itself is never shortened. An unbounded
 * slot (no call site has one) keeps the base size shown.
 */
private fun placeholderPlan(
    measurer: TextMeasurer,
    density: Density,
    layoutDirection: LayoutDirection,
    baseStyle: TextStyle,
    hint: String,
    slotWidth: Dp,
): PlaceholderPlan {
    val baseSp = baseStyle.fontSize.value
    if (!slotWidth.isFinite) return PlaceholderPlan(baseSp, shown = true)
    val availPx = with(density) { slotWidth.coerceAtLeast(1.dp).roundToPx() }
    fun fitsAt(fontSizeSp: Float): Boolean {
        return measurer.measure(
            text = AnnotatedString(hint),
            style = baseStyle.copy(fontSize = fontSizeSp.sp),
            softWrap = false,
            layoutDirection = layoutDirection,
            density = density,
        ).size.width <= availPx
    }
    // The floor is an effective 11sp on screen: the base
    // size before the user's font scale applies.
    val floorSp = 11f / density.fontScale
    var fontSizeSp = baseSp
    while (fontSizeSp > floorSp && !fitsAt(fontSizeSp)) {
        fontSizeSp -= 0.25f
    }
    val chosenSp = fontSizeSp.coerceAtLeast(floorSp)
    return PlaceholderPlan(chosenSp, shown = fitsAt(chosenSp))
}

/**
 * Cancels an announced auto-open the moment a press lands:
 * a press-and-hold, a press on non-clickable text, and the
 * down of every click and drag all end the countdown at
 * press time instead of at click or drag time. The detector
 * only observes the Initial pass and consumes nothing, so
 * clicks still deliver, drags still start (their
 * DragInteraction still fires), and the press's cancel is
 * idempotent with the click's own.
 */
@Composable
private fun Modifier.cancelOnPressDown(onPressDown: () -> Unit): Modifier {
    val currentOnPressDown by rememberUpdatedState(onPressDown)
    return pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.any { it.changedToDown() }) {
                    currentOnPressDown()
                }
            }
        }
    }
}

/**
 * True while accessibility exploration is active: touch
 * exploration is on, or any accessibility service is enabled
 * (Switch Access and Voice Access dwell on controls without
 * touch exploration). The same gate that pauses the Home
 * hero's auto-rotation, read fresh from the
 * AccessibilityManager so a toggle that raced composition
 * is still seen at fire time.
 */
private fun accessibilityExplorationActive(context: Context): Boolean {
    val manager = context.getSystemService(AccessibilityManager::class.java)
        ?: return false
    if (manager.isTouchExplorationEnabled) return true
    if (!manager.isEnabled) return false
    return manager
        .getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        .isNotEmpty()
}

/**
 * [accessibilityExplorationActive] as composition state,
 * kept current by the manager's listeners so a service
 * toggling mid-session gates (or releases) the auto-open
 * countdown at once.
 */
@Composable
private fun rememberExplorationActive(context: Context): Boolean {
    var explorationActive by remember {
        mutableStateOf(accessibilityExplorationActive(context))
    }
    DisposableEffect(context) {
        val accessibilityManager =
            context.getSystemService(AccessibilityManager::class.java)
        explorationActive = accessibilityExplorationActive(context)
        val touchListener =
            AccessibilityManager.TouchExplorationStateChangeListener {
                explorationActive = accessibilityExplorationActive(context)
            }
        val stateListener =
            AccessibilityManager.AccessibilityStateChangeListener {
                explorationActive = accessibilityExplorationActive(context)
            }
        accessibilityManager?.addTouchExplorationStateChangeListener(touchListener)
        accessibilityManager?.addAccessibilityStateChangeListener(stateListener)
        onDispose {
            accessibilityManager?.removeTouchExplorationStateChangeListener(touchListener)
            accessibilityManager?.removeAccessibilityStateChangeListener(stateListener)
        }
    }
    return explorationActive
}

/**
 * Cancels an announced auto-open when a horizontal row
 * scrolls by the user's hand: a drag cancels at its start
 * (DragInteraction fires only for real drags), and the
 * scroll-progress backstop catches flings and TalkBack
 * scroll actions, which scroll the row without a drag.
 * [programmaticScroll] guards the backstop while the app
 * itself scrolls the row (the chip rows' selection jump),
 * mirroring the vertical list's auto-open guard; the drag
 * collector needs no guard because a programmatic scroll
 * emits no drag interaction.
 *
 * The guard has one blind spot: a TalkBack scroll action
 * landing inside the selection jump's animation window
 * finds scroll already in progress, so the backstop never
 * re-fires and the guard reads the whole movement as the
 * app's own. While exploration is active the countdown is
 * suppressed, so the escape could no longer navigate over
 * anyone — but the scroll must still cancel, so under
 * exploration any row movement while an opening is armed
 * cancels through the offset collector below. The armed
 * guard keeps the entry selection jump (before any opening
 * can arm) from recording a cancel that would poison the
 * opening the arrival search is about to arm; a selection
 * change while armed already cancelled through the model,
 * so the collector can never fire on the jump alone.
 */
@Composable
private fun CancelOnRowScroll(
    listState: LazyListState,
    onUserScroll: () -> Unit,
    programmaticScroll: () -> Boolean = { false },
    explorationActive: Boolean = false,
    autoOpenArmed: () -> Boolean = { false },
) {
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress && !programmaticScroll()) {
            onUserScroll()
        }
    }
    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start) onUserScroll()
        }
    }
    val currentAutoOpenArmed by rememberUpdatedState(autoOpenArmed)
    LaunchedEffect(listState, explorationActive) {
        if (!explorationActive) return@LaunchedEffect
        // The first emission is the offset at collection
        // start, not a movement: dropping it keeps
        // exploration turning on mid-arming from reading as
        // a scroll and cancelling the opening it should
        // only hold.
        snapshotFlow {
            listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        }.drop(1).collect {
            if (currentAutoOpenArmed()) onUserScroll()
        }
    }
}

@Composable
private fun LanguageChips(
    languages: List<String>,
    selected: String?,
    onSelect: (String?) -> Unit,
    onUserScroll: () -> Unit,
    explorationActive: Boolean = false,
    autoOpenArmed: () -> Boolean = { false },
) {
    // A blank language names no chip: it would render an
    // empty label and key as a bare option. Blank entries
    // are dropped before the row is built.
    val visibleLanguages = languages.filter { it.isNotBlank() }
    Column {
        Text(
            text = stringResource(MR.strings.verse_discover_languages),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(
                start = VerseSpacing.screen,
                top = VerseSpacing.sm,
                bottom = VerseSpacing.xs,
            ),
        )
        val listState = rememberLazyListState()
        // The selection jump below is programmatic: it must
        // not read as the user scrolling away from an
        // announced opening (the chip tap itself already
        // cancelled through the model).
        var programmaticScroll by remember { mutableStateOf(false) }
        CancelOnRowScroll(
            listState = listState,
            onUserScroll = onUserScroll,
            programmaticScroll = { programmaticScroll },
            explorationActive = explorationActive,
            autoOpenArmed = autoOpenArmed,
        )
        LaunchedEffect(selected) {
            // A selected language absent from the row (stale
            // selection) leaves the scroll where it is
            // instead of jumping to the All chip as if it
            // were picked.
            val index = if (selected == null) {
                0
            } else {
                visibleLanguages.indexOfFirst {
                    it.equals(selected, ignoreCase = true)
                }.takeIf { it >= 0 }?.plus(1)
            }
            if (index != null) {
                programmaticScroll = true
                try {
                    listState.animateScrollToItem(index)
                } finally {
                    programmaticScroll = false
                }
            }
        }
        LazyRow(
            state = listState,
            contentPadding = PaddingValues(horizontal = VerseSpacing.screen),
            horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
        ) {
            // The All sentinel keys apart from the options: a
            // language literally named "all" keys as an option
            // and can never collide with the sentinel.
            item(key = "language-all") {
                VerseFilterChip(
                    label = stringResource(MR.strings.unified_search_tab_all),
                    selected = selected == null,
                    onClick = { onSelect(null) },
                )
            }
            items(visibleLanguages, key = { "language-option-$it" }) { language ->
                VerseFilterChip(
                    label = LocaleHelper.getLocalizedDisplayName(language),
                    selected = selected.equals(language, ignoreCase = true),
                    onClick = {
                        onSelect(
                            if (selected.equals(language, ignoreCase = true)) {
                                null
                            } else {
                                language
                            },
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun TypeChips(
    selected: UnifiedSearchScreenModel.TypeFilter,
    onSelect: (UnifiedSearchScreenModel.TypeFilter) -> Unit,
    onUserScroll: () -> Unit,
    explorationActive: Boolean = false,
    autoOpenArmed: () -> Boolean = { false },
) {
    val chips = listOf(
        UnifiedSearchScreenModel.TypeFilter.ALL to MR.strings.library_filter_all,
        UnifiedSearchScreenModel.TypeFilter.ANIME to MR.strings.work_type_anime,
        UnifiedSearchScreenModel.TypeFilter.MANGA to MR.strings.work_type_manga,
        UnifiedSearchScreenModel.TypeFilter.MANHWA to MR.strings.work_type_manhwa,
    )
    val listState = rememberLazyListState()
    // Programmatic selection jump, guarded like the
    // language row's: only a user's scroll cancels.
    var programmaticScroll by remember { mutableStateOf(false) }
    CancelOnRowScroll(
        listState = listState,
        onUserScroll = onUserScroll,
        programmaticScroll = { programmaticScroll },
        explorationActive = explorationActive,
        autoOpenArmed = autoOpenArmed,
    )
    LaunchedEffect(selected) {
        val index = chips.indexOfFirst { it.first == selected }
        if (index >= 0) {
            programmaticScroll = true
            try {
                listState.animateScrollToItem(index)
            } finally {
                programmaticScroll = false
            }
        }
    }
    LazyRow(
        state = listState,
        contentPadding = PaddingValues(
            horizontal = VerseSpacing.screen,
            vertical = VerseSpacing.xs,
        ),
        horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
    ) {
        items(chips, key = { it.first.name }) { (filter, labelRes) ->
            VerseFilterChip(
                label = stringResource(labelRes),
                selected = filter == selected,
                onClick = { onSelect(filter) },
            )
        }
    }
}

@Composable
private fun AutoOpenBanner(
    sourceName: String,
    explorationActive: Boolean,
    onCancel: () -> Unit,
) {
    BannerSurface(
        text = { modifier ->
            Text(
                // Under exploration no countdown runs, so the
                // banner must not promise an opening that is
                // not coming: it names the find and points at
                // the results, and the highlighted card opens
                // only when the user activates it.
                text = if (explorationActive) {
                    stringResource(MR.strings.verse_discover_found_in_explore, sourceName)
                } else {
                    stringResource(MR.strings.verse_discover_found_in, sourceName)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                // The banner is the announcement: a TalkBack
                // user exploring the results hears it the
                // moment it appears, with the Cancel action
                // next in traversal order, instead of the
                // opening navigating over their exploration
                // unannounced.
                modifier = modifier.semantics {
                    liveRegion = LiveRegionMode.Polite
                },
            )
        },
        action = {
            // The cancel affordance is always visible while the
            // opening is armed — counting down, or held under
            // exploration — and scrolling the results cancels too.
            TextButton(
                colors = ButtonDefaults.textButtonColors(contentColor = verseGoldTextColor()),
                onClick = onCancel,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(text = stringResource(MR.strings.action_cancel))
            }
        },
    )
}

@Composable
private fun ColumnScope.ResultsList(
    header: @Composable () -> Unit,
    state: UnifiedSearchScreenModel.State,
    onUserScroll: () -> Unit,
    onRetryPrompt: () -> Unit,
    onItemClick: (UnifiedSearchScreenModel.UnifiedItem) -> Unit,
    onTrendingClick: (TrendingWork) -> Unit,
    onPopularSearchClick: (String) -> Unit,
    onVibeSearchClick: (Boolean) -> Unit,
    onShowMore: (UnifiedSearchSection<UnifiedSearchScreenModel.UnifiedItem>) -> Unit,
    onRetryAll: () -> Unit,
    onAddSources: () -> Unit,
    onChangeTier: () -> Unit,
    onClearSearch: () -> Unit,
    onClearFilters: () -> Unit,
    uninstalledSourcesFooter: (@Composable () -> Unit)? = null,
) {
    // Scroll position survives rotation; scrolling also cancels
    // any announced auto-open. Hoisted above every early return
    // so the hook order never depends on the screen state.
    val listState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    // The auto-open scroll below is programmatic: it must not
    // read as the user scrolling away from the announcement.
    var autoOpenScroll by remember { mutableStateOf(false) }
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress && !autoOpenScroll) onUserScroll()
    }
    // A user drag cancels the announcement the moment it
    // starts, even when the drag begins inside the frame of
    // the programmatic jump below: the scroll-progress effect
    // above reads the jump's guard there, and the progress
    // flag never toggles while the drag holds it true, so
    // that drag's cancel would be missed entirely. Drag
    // interactions fire only for real user drags — the
    // programmatic jump emits none — so this collector
    // cancels every user drag in the window without ever
    // cancelling on the jump itself.
    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start) onUserScroll()
        }
    }
    // What the current sections answer, named for the user: the
    // searched genre while they answer a genre question (the
    // live genre clears on the first keystroke, before the
    // sections stop answering it), the searched query otherwise.
    val searchLabel = state.searchedGenre?.let { genreLabel(it) } ?: state.searchedQuery
    when {
        !state.hasSources -> {
            // While the source diagnosis is pending (source
            // lists still landing on cold start) skeletons hold
            // the screen: no blocker is guessed. Once it lands, the
            // empty state names the real blocker: sources the
            // content setting hides get the setting's own dialog
            // (the Sources room hides them too, so sending the
            // user there would loop); language-hidden and
            // turned-off sources go to the Sources room.
            when {
                state.sourcesDiagnosisPending -> {
                    // The skeletons scroll jointly with the
                    // header, like every other branch: fixed,
                    // the header and the keyboard together
                    // could squeeze them out of the viewport
                    // entirely at short heights.
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                    ) {
                        header()
                        // Only the first skeleton announces the
                        // loading state; the second stays silent.
                        SkeletonRow()
                        SkeletonRow(announce = false)
                    }
                }

                state.sourcesHiddenByTier -> TerminalState(header = header) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        EmptyState(
                            message = stringResource(MR.strings.verse_discover_sources_tier_hidden),
                            actionLabel = stringResource(
                                MR.strings.verse_discover_change_content_setting,
                            ),
                            onAction = onChangeTier,
                            // Shield for the setting, Tune on its action:
                            // the same tier-hidden treatment app-wide.
                            icon = Icons.Outlined.Shield,
                            actionIcon = Icons.Outlined.Tune,
                        )
                        VibeEntryCards(onVibeSearchClick = onVibeSearchClick)
                    }
                }

                state.sourcesHiddenByLanguage -> TerminalState(header = header) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        EmptyState(
                            message = stringResource(MR.strings.verse_discover_sources_language_hidden),
                            actionLabel = stringResource(MR.strings.verse_discover_open_sources),
                            onAction = onAddSources,
                        )
                        VibeEntryCards(onVibeSearchClick = onVibeSearchClick)
                    }
                }

                else -> TerminalState(header = header) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        EmptyState(
                            message = stringResource(
                                if (state.hasInstalledSources) {
                                    MR.strings.verse_discover_search_sources_off
                                } else {
                                    MR.strings.verse_discover_search_no_sources
                                },
                            ),
                            actionLabel = stringResource(
                                if (state.hasInstalledSources) {
                                    MR.strings.verse_discover_open_sources
                                } else {
                                    MR.strings.home_empty_add_sources
                                },
                            ),
                            onAction = onAddSources,
                        )
                        VibeEntryCards(onVibeSearchClick = onVibeSearchClick)
                    }
                }
            }
            return
        }

        !state.hasSearched -> {
            // The header scrolls with the prompt: a behind-locals
            // banner can stand over the prompt before any search
            // runs, and at large font scales it must not starve
            // the prompt's own recovery button of viewport.
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                header()
                SearchPrompt(
                    trending = state.visiblePromptTrending,
                    isLoading = state.promptLoading,
                    hasError = state.promptError,
                    promptTierHidden = state.promptTrendingTierHidden,
                    onUserScroll = onUserScroll,
                    onRetry = onRetryPrompt,
                    onTrendingClick = onTrendingClick,
                    onPopularSearchClick = onPopularSearchClick,
                    onVibeSearchClick = onVibeSearchClick,
                    onClearFilters = onClearFilters,
                    onChangeTier = onChangeTier,
                )
            }
            return
        }

        // Terminal states wait for the search to finish, for
        // any retry flight to land, and for the typed query to
        // be the searched one: while any is pending the list
        // below shows skeletons or the previous results, never
        // a false "no results" pronounced over a source that
        // is still answering.
        !state.isSearching &&
            !state.isRetrying &&
            !state.isQueryStale &&
            state.totalFailure -> {
            TerminalState(header = header) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    ErrorState(
                        message = stringResource(MR.strings.verse_discover_search_unreachable),
                        onRetry = onRetryAll,
                    )
                    VibeEntryCards(onVibeSearchClick = onVibeSearchClick)
                }
            }
            return
        }

        !state.isSearching &&
            !state.isRetrying &&
            !state.isQueryStale &&
            !state.hasAnyResults -> {
            when {
                // The source lists are still landing: skeletons
                // hold the screen instead of a guessed verdict.
                state.sourcesDiagnosisPending -> {
                    // Jointly scrolled with the header, like
                    // the no-sources skeleton above.
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                    ) {
                        header()
                        SkeletonRow()
                        SkeletonRow(announce = false)
                    }
                }

                // Some sources answered empty, others failed: a
                // partial result, said plainly, with one retry.
                // It outranks the no-sources diagnosis below: a
                // local source that failed must not be masked
                // by "add sources" when a retry is its fix.
                state.partialFailure -> TerminalState(header = header) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        ErrorState(
                            message = stringResource(
                                MR.strings.verse_discover_search_partial_empty,
                                searchLabel,
                            ),
                            onRetry = onRetryAll,
                        )
                        VibeEntryCards(onVibeSearchClick = onVibeSearchClick)
                    }
                }

                // The content setting hides every extension
                // source, so only the locals searched: the
                // state names that blocker and its one fix —
                // the content setting, as the gold primary —
                // instead of blaming the query. First among
                // the behind-locals diagnoses, mirroring the
                // banner's precedence; a partial failure above
                // still outranks it, with the banner naming
                // this blocker beside the retry.
                state.tierHiddenBehindLocals -> TerminalState(header = header) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        EmptyState(
                            message = stringResource(
                                MR.strings.verse_search_locals_only_tier_hidden,
                            ),
                            actionLabel = stringResource(
                                MR.strings.verse_discover_change_content_setting,
                            ),
                            onAction = onChangeTier,
                            actionIcon = Icons.Outlined.Tune,
                        )
                        VibeEntryCards(onVibeSearchClick = onVibeSearchClick)
                    }
                }

                // Extension sources are installed but the
                // language setting hides every one, so only the
                // locals searched: the state names that blocker
                // and its one fix instead of blaming the query.
                // Second among the behind-locals diagnoses,
                // mirroring the banner's precedence.
                state.languageHiddenBehindLocals -> TerminalState(header = header) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        EmptyState(
                            message = stringResource(
                                MR.strings.verse_search_locals_only_language_hidden,
                            ),
                            actionLabel = stringResource(
                                MR.strings.verse_discover_open_sources,
                            ),
                            onAction = onAddSources,
                            actionIcon = Icons.Filled.Add,
                        )
                        VibeEntryCards(onVibeSearchClick = onVibeSearchClick)
                    }
                }

                // Extension sources are installed but every one
                // is turned off, so only the locals searched:
                // same treatment, last of the three.
                state.turnedOffBehindLocals -> TerminalState(header = header) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        EmptyState(
                            message = stringResource(
                                MR.strings.verse_search_locals_only_sources_off,
                            ),
                            actionLabel = stringResource(
                                MR.strings.verse_discover_open_sources,
                            ),
                            onAction = onAddSources,
                            actionIcon = Icons.Filled.Add,
                        )
                        VibeEntryCards(onVibeSearchClick = onVibeSearchClick)
                    }
                }

                // No extension source is installed, so only the
                // local files were searched (the locals always
                // enter the source list, which is why this state
                // is not the no-sources one above). The empty
                // state names that blocker and its one fix —
                // adding sources — instead of blaming the query.
                !state.hasInstalledSources -> TerminalState(header = header) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        EmptyState(
                            message = stringResource(
                                MR.strings.verse_discover_search_no_match_no_sources,
                                searchLabel,
                            ),
                            actionLabel = stringResource(MR.strings.home_empty_add_sources),
                            onAction = onAddSources,
                        )
                        VibeEntryCards(onVibeSearchClick = onVibeSearchClick)
                    }
                }

                state.hasActiveFilters -> TerminalState(header = header) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        EmptyState(
                            message = stringResource(MR.strings.verse_discover_no_results),
                            actionLabel = stringResource(MR.strings.browse_clear_filters),
                            onAction = onClearFilters,
                        )
                        VibeEntryCards(onVibeSearchClick = onVibeSearchClick)
                    }
                }

                else -> TerminalState(header = header) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        EmptyState(
                            message = stringResource(
                                MR.strings.verse_discover_no_match,
                                searchLabel,
                            ),
                            // In genre mode this button clears the genre,
                            // and says so.
                            actionLabel = stringResource(
                                if (state.activeGenre != null) {
                                    MR.strings.verse_search_clear_genre
                                } else {
                                    MR.strings.verse_discover_clear_search
                                },
                            ),
                            onAction = onClearSearch,
                        )
                        VibeEntryCards(onVibeSearchClick = onVibeSearchClick)
                    }
                }
            }
            return
        }
    }

    // Failed and empty sources never render: no per-source
    // error card, no empty header. Only when nothing at all
    // answered do the terminal states above speak, with the
    // single retry-all action.
    val shownSections = state.visibleSections.filter {
        it.status == SectionStatus.LOADING || it.status == SectionStatus.RESULTS
    }
    // One polite "Loading…" announcement per loading state:
    // only the first loading section announces; later skeletons
    // stay silent instead of stacking duplicates.
    val firstLoadingSectionKey = shownSections
        .firstOrNull { it.status == SectionStatus.LOADING }
        ?.let { "${it.isAnime}-${it.sourceId}" }
    // The announced opening lives in the header item: when it
    // arms, bring the list back to the top so the banner is on
    // screen for its whole window instead of firing unseen
    // above a deep scroll. The jump is instant — an animated
    // scroll would eat the window and read as a user scroll.
    // This effect sits in the list branch, the only branch
    // that can hold a pending opening (typing and chip taps
    // cancel it in the model, and it only arms beside
    // results), so no scroll is ever attempted on a list
    // that is not composed; already at the top, the jump is
    // a no-op. A user scroll after the jump still cancels
    // through the effects above — including a drag that
    // begins inside the jump's own frame — and the opening
    // itself is consumed once by the timer in Content.
    LaunchedEffect(state.pendingAutoOpen) {
        if (state.pendingAutoOpen != null) {
            autoOpenScroll = true
            try {
                listState.scrollToItem(0)
            } finally {
                autoOpenScroll = false
            }
        }
    }
    // The header is the list's first item, not a fixed sibling
    // above it: at scroll position 0 the guidance stands exactly
    // where it stood fixed, but it now consumes scroll content
    // instead of viewport. Fixed, the chips and the stacked
    // banner (genre, behind-locals, auto-open) could shrink the
    // list viewport below one result row at short heights and
    // large font scales, leaving the locals' answers effectively
    // unusable; as an item the list keeps the full remaining
    // height and the guidance returns by scrolling back to the
    // top. TalkBack order is unchanged (chips, banners, then
    // sections), and the item lives in the same scroll
    // container, so nothing fights the list's own scrolling —
    // including the scroll that cancels an announced auto-open,
    // whose banner scrolls with it.
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(bottom = VerseSpacing.lg),
        // A press anywhere on the results — a hold on a
        // card, a press on a section title, the down of a
        // drag — takes over from an announced opening at
        // press time. The detector consumes nothing, so
        // every click and drag below still lands.
        modifier = Modifier.cancelOnPressDown(onUserScroll),
    ) {
        item(key = "results-header") {
            // A column, not a box: the header can carry the
            // chips, the genre banner, a behind-locals banner,
            // and the auto-open banner together, stacked as
            // they stood fixed.
            Column(modifier = Modifier.fillMaxWidth()) {
                header()
            }
        }
        if (shownSections.isEmpty()) {
            // Searching with every section filtered out by language:
            // skeletons hold the screen, not a false empty state.
            item(key = "searching-skeleton") {
                Column {
                    SkeletonRow()
                    SkeletonRow(announce = false)
                }
            }
        }
        items(
            items = shownSections,
            key = { "${it.isAnime}-${it.sourceId}" },
        ) { section ->
            SourceSection(
                section = section,
                // The subtitle describes the question the section
                // answers: the searched genre, which outlives the
                // live genre's first-keystroke clearing.
                genreSearchedByName = state.searchedGenre != null &&
                    !state.genreByFilter(section),
                announceLoading = "${section.isAnime}-${section.sourceId}" ==
                    firstLoadingSectionKey,
                onItemClick = onItemClick,
                onShowMore = { onShowMore(section) },
            )
        }
        if (uninstalledSourcesFooter != null &&
            !state.isSearching &&
            !state.isQueryStale &&
            state.searchedQuery.isNotBlank()
        ) {
            item(key = "uninstalled-sources-footer") {
                uninstalledSourcesFooter()
            }
        }
    }
}

/**
 * Terminal empty/error container: centers its state when it fits
 * and scrolls when it does not, so the recovery button is always
 * fully visible and tappable. Without it the state sat in the
 * screen's non-scrolling column, where Compose coerced the button
 * below its wrapped content height at large font scales (label
 * clipped, tap target shrunk to a sliver).
 *
 * Construction: a weighted BoxWithConstraints gives the scroll
 * column a bounded viewport of exactly the remaining height. The
 * header (chips, genre / behind-locals banners) is measured
 * first at its natural height — the Home empty-branch pattern —
 * and the state
 * box takes a minimum height of the viewport space left under it:
 * content that fits centers with zero scroll range, taller content
 * grows the layout and the column scrolls to the button. A weight
 * cannot center inside a scroll column (children get unbounded
 * height), so the minimum is computed from the measured header.
 * Reading order stays header, then message, then button; the
 * header sits at the top, first on screen at scroll position 0.
 * No pull-to-refresh wraps these branches, so the scroll column
 * fights nothing.
 */
@Composable
private fun ColumnScope.TerminalState(
    header: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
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
            Layout(
                content = {
                    // A column, not a box: the header can carry
                    // the chips, the genre banner, and a
                    // behind-locals banner together, stacked as
                    // they stood fixed.
                    Column(modifier = Modifier.fillMaxWidth()) {
                        header()
                    }
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        content()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { measurables, constraints ->
                val headerPlaceable = measurables[0].measure(
                    constraints.copy(minHeight = 0),
                )
                val statePlaceable = measurables[1].measure(
                    constraints.copy(
                        minHeight = (viewportHeight.roundToPx() - headerPlaceable.height)
                            .coerceAtLeast(0),
                    ),
                )
                layout(
                    width = constraints.maxWidth,
                    height = headerPlaceable.height + statePlaceable.height,
                ) {
                    headerPlaceable.placeRelative(0, 0)
                    statePlaceable.placeRelative(0, headerPlaceable.height)
                }
            }
        }
    }
}

/**
 * The state before the first search: trending covers to open and
 * popular titles to search, so the screen always offers a next tap.
 * Scrolling is owned by the caller, which scrolls the header
 * banners jointly with this content.
 */
@Composable
private fun VibeEntryCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(VerseRadius.card),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier.padding(VerseSpacing.md),
            verticalArrangement = Arrangement.spacedBy(VerseSpacing.xs),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = verseGoldTextColor(),
                modifier = Modifier.size(24.dp),
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Vibe + cover search entry cards, shared by the prompt state and the
 * no-results state: when sources find nothing, describing the mood or
 * picking a cover is exactly the next tap that can still succeed.
 */
@Composable
private fun VibeEntryCards(onVibeSearchClick: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = VerseSpacing.screen, vertical = VerseSpacing.md)
            .tourTarget(VerseTourController.TARGET_VIBE),
        horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
    ) {
        VibeEntryCard(
            icon = Icons.Filled.AutoAwesome,
            title = stringResource(MR.strings.verse_vibe_entry),
            subtitle = stringResource(MR.strings.verse_vibe_entry_subtitle),
            onClick = { onVibeSearchClick(false) },
            modifier = Modifier.weight(1f),
        )
        VibeEntryCard(
            icon = Icons.Outlined.ImageSearch,
            title = stringResource(MR.strings.verse_vibe_cover_title),
            subtitle = stringResource(MR.strings.verse_vibe_cover_subtitle),
            onClick = { onVibeSearchClick(true) },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun SearchPrompt(
    trending: List<TrendingWork>,
    isLoading: Boolean,
    hasError: Boolean,
    promptTierHidden: Boolean,
    onUserScroll: () -> Unit,
    onRetry: () -> Unit,
    onTrendingClick: (TrendingWork) -> Unit,
    onPopularSearchClick: (String) -> Unit,
    onVibeSearchClick: (Boolean) -> Unit,
    onClearFilters: () -> Unit,
    onChangeTier: () -> Unit,
) {
    // The prompt cannot hold an announced opening (openings
    // arm only beside results), but its rows cancel like
    // every other row: the takeover rule has no exceptions
    // to remember.
    val trendingRowState = rememberLazyListState()
    CancelOnRowScroll(trendingRowState, onUserScroll)
    val popularRowState = rememberLazyListState()
    CancelOnRowScroll(popularRowState, onUserScroll)
    Column(
        modifier = Modifier.fillMaxWidth(),
    ) {
        // Vibe + cover search entries: describe the mood or pick a
        // cover and Verse AI does the finding. Above trending because
        // this is the discovery path no source search can answer.
        VibeEntryCards(onVibeSearchClick = onVibeSearchClick)
        Text(
            text = stringResource(MR.strings.verse_discover_search_prompt),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(
                horizontal = VerseSpacing.screen,
                vertical = VerseSpacing.md,
            ),
        )
        when {
            isLoading -> SkeletonRow()

            hasError -> CompactErrorRow(
                message = stringResource(MR.strings.verse_discover_trending_error),
                onRetry = onRetry,
                modifier = Modifier.padding(horizontal = VerseSpacing.screen),
                // The prompt's only recovery action: its one gold retry.
                goldRetry = true,
            )

            trending.isEmpty() -> {
                // Nothing to show is said plainly, with the way
                // back: the content setting is hiding every
                // trending title (the fetch itself succeeded), or
                // the type chip filtered trending out. The
                // tier-hidden case is the state's one definition,
                // shared with the locals-banner suppression above.
                if (promptTierHidden) {
                    EmptyState(
                        message = stringResource(
                            MR.strings.verse_discover_trending_tier_hidden,
                        ),
                        actionLabel = stringResource(
                            MR.strings.verse_discover_change_content_setting,
                        ),
                        onAction = onChangeTier,
                        // Shield for the setting, Tune on its
                        // action: the same tier-hidden treatment
                        // app-wide.
                        icon = Icons.Outlined.Shield,
                        actionIcon = Icons.Outlined.Tune,
                    )
                } else {
                    EmptyState(
                        message = stringResource(MR.strings.verse_discover_no_results),
                        actionLabel = stringResource(MR.strings.browse_clear_filters),
                        onAction = onClearFilters,
                    )
                }
            }

            trending.isNotEmpty() -> {
                SectionHeader(title = stringResource(MR.strings.verse_discover_trending))
                LazyRow(
                    state = trendingRowState,
                    contentPadding = PaddingValues(horizontal = VerseSpacing.screen),
                    horizontalArrangement = Arrangement.spacedBy(VerseSpacing.coverGap),
                ) {
                    items(trending, key = { "prompt-${it.anilistId}" }) { work ->
                        CoverCard(
                            coverData = work.coverUrl,
                            title = work.title,
                            onClick = { onTrendingClick(work) },
                            badge = workTypeLabel(work.type),
                            rating = formatVerseRating(work.averageScore),
                            subtitle = work.year?.toString(),
                        )
                    }
                }
                SectionHeader(title = stringResource(MR.strings.verse_discover_popular_searches))
                LazyRow(
                    state = popularRowState,
                    contentPadding = PaddingValues(horizontal = VerseSpacing.screen),
                    horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
                ) {
                    items(
                        trending.take(POPULAR_SEARCH_COUNT),
                        key = { "chip-${it.anilistId}" },
                    ) { work ->
                        VerseFilterChip(
                            label = work.title,
                            selected = false,
                            onClick = { onPopularSearchClick(work.title) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceSection(
    section: UnifiedSearchSection<UnifiedSearchScreenModel.UnifiedItem>,
    genreSearchedByName: Boolean,
    // Only the first loading section of a search announces
    // "Loading…"; the rest render silent skeletons.
    announceLoading: Boolean,
    onItemClick: (UnifiedSearchScreenModel.UnifiedItem) -> Unit,
    onShowMore: () -> Unit,
) {
    when (section.status) {
        // Pending sources hold a subtle skeleton only; when
        // they answer it becomes results, and when they fail
        // the section disappears without a trace (the caller
        // filters ERROR/EMPTY out entirely).
        SectionStatus.LOADING -> SkeletonRow(announce = announceLoading)

        SectionStatus.RESULTS -> Column(modifier = Modifier.fillMaxWidth()) {
            // The exact-match label belongs to this source, so it
            // stands above its header — under the cards it read as
            // the next source's label.
            val hasExactMatch = section.items.any { it.isExactMatch }
            if (hasExactMatch) {
                Text(
                    text = stringResource(MR.strings.unified_search_exact_match),
                    style = MaterialTheme.typography.titleSmall,
                    color = verseGoldTextColor(),
                    modifier = Modifier.padding(
                        start = VerseSpacing.screen,
                        end = VerseSpacing.screen,
                        top = VerseSpacing.sectionGap,
                    ),
                )
            }
            SectionHeader(
                title = section.sourceName,
                subtitle = sectionSubtitle(section, genreSearchedByName),
                actionLabel = stringResource(MR.strings.unified_search_show_more),
                onAction = onShowMore,
                topPadding = if (hasExactMatch) VerseSpacing.xs else VerseSpacing.sectionGap,
            )
            ResultsGrid(section = section, onItemClick = onItemClick)
        }

        SectionStatus.EMPTY, SectionStatus.ERROR -> Unit
    }
}

/**
 * Clean adaptive cover grid: two rows at catalogue cover width,
 * the rest behind Show more. An exact match beyond the cap
 * takes the last slot so the highlight is never cut off.
 */
@Composable
private fun ResultsGrid(
    section: UnifiedSearchSection<UnifiedSearchScreenModel.UnifiedItem>,
    onItemClick: (UnifiedSearchScreenModel.UnifiedItem) -> Unit,
) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = VerseSpacing.screen),
    ) {
        val columns = maxOf(3, (maxWidth / 110.dp).toInt())
        val cap = columns * 2
        val exact = section.items.firstOrNull { it.isExactMatch }
        val shown = when {
            section.items.size <= cap -> section.items

            exact != null && exact !in section.items.take(cap) ->
                section.items.take(cap - 1) + exact

            else -> section.items.take(cap)
        }
        Column(verticalArrangement = Arrangement.spacedBy(VerseSpacing.lg)) {
            shown.chunked(columns).forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(VerseSpacing.coverGap),
                ) {
                    rowItems.forEach { item ->
                        UnifiedItemCard(
                            item = item,
                            onClick = { onItemClick(item) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    repeat(columns - rowItems.size) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

/**
 * Language and result count. The type lives on every card, so it
 * is not repeated here. Genre sections a text search produced say
 * so: only a real genre filter may present results as genre results.
 */
@Composable
private fun sectionSubtitle(
    section: UnifiedSearchSection<UnifiedSearchScreenModel.UnifiedItem>,
    genreSearchedByName: Boolean,
): String {
    val parts = mutableListOf<String>()
    parts += LocaleHelper.getLocalizedDisplayName(section.sourceLang)
    if (section.status == SectionStatus.RESULTS) {
        parts += section.items.size.toString()
    }
    if (genreSearchedByName) {
        parts += stringResource(MR.strings.verse_search_genre_by_name)
    }
    return parts.joinToString(" · ")
}

@Composable
private fun UnifiedItemCard(
    item: UnifiedSearchScreenModel.UnifiedItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val coverData = item.manga?.asMangaCover() ?: item.anime?.asAnimeCover()
    Column(modifier = modifier) {
        Box {
            CoverCard(
                coverData = coverData,
                title = item.title,
                onClick = onClick,
                modifier = Modifier.fillMaxWidth(),
                width = null,
                // Every card names its type: anime always, manga
                // by format evidence with manga as the fallback.
                badge = workTypeLabel(item.type),
                // A format tag ("Manhwa") is the badge's job;
                // the subtitle names a genre or stays empty.
                subtitle = localizedGenreLabel(VerseGenres.subtitleGenre(item.genres)),
            )
            if (item.isExactMatch) {
                // The highlight frames the cover only, not the title.
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(VerseCover.ASPECT_RATIO)
                        .border(
                            width = 2.dp,
                            color = verseGoldTextColor(),
                            shape = RoundedCornerShape(VerseRadius.cover),
                        ),
                )
            }
        }
    }
}

private const val POPULAR_SEARCH_COUNT = 6
