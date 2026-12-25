package eu.kanade.presentation.entries.anime

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FilterListOff
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.FastForward
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.TrackChanges
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.compose.ui.util.fastAll
import androidx.compose.ui.util.fastAny
import androidx.compose.ui.util.fastMap
import aniyomi.domain.anime.SeasonAnime
import aniyomi.domain.anime.SeasonDisplayMode
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.relativeDateTimeText
import eu.kanade.presentation.entries.DownloadAction
import eu.kanade.presentation.entries.EntryScreenItem
import eu.kanade.presentation.entries.anime.components.AnimeEpisodeListItem
import eu.kanade.presentation.entries.anime.components.AnimeSeasonListItem
import eu.kanade.presentation.entries.anime.components.EpisodeDownloadAction
import eu.kanade.presentation.entries.anime.components.NextEpisodeAiringListItem
import eu.kanade.presentation.entries.anime.components.RelatedAnimeRows
import eu.kanade.presentation.entries.components.EntryBottomActionMenu
import eu.kanade.presentation.entries.components.EntryToolbar
import eu.kanade.presentation.entries.components.ItemHeader
import eu.kanade.presentation.entries.components.MissingItemCountListItem
import eu.kanade.presentation.entries.components.VerseAnimeDownloadSheetHost
import eu.kanade.presentation.entries.components.entrySortLabel
import eu.kanade.presentation.theme.VerseRadius
import eu.kanade.presentation.theme.VerseSpacing
import eu.kanade.presentation.util.formatEpisodeNumber
import eu.kanade.presentation.work.SourcePill
import eu.kanade.presentation.work.VerseSocialSection
import eu.kanade.presentation.work.WorkCharactersSection
import eu.kanade.presentation.work.WorkEmptyState
import eu.kanade.presentation.work.WorkFact
import eu.kanade.presentation.work.WorkFactsCard
import eu.kanade.presentation.work.WorkFranchiseSection
import eu.kanade.presentation.work.WorkGenreChips
import eu.kanade.presentation.work.WorkHeroHeader
import eu.kanade.presentation.work.WorkItemsBelt
import eu.kanade.presentation.work.WorkItemsFailureState
import eu.kanade.presentation.work.WorkItemsFetchError
import eu.kanade.presentation.work.WorkManualMatchPrompt
import eu.kanade.presentation.work.WorkMenuItem
import eu.kanade.presentation.work.WorkPrimaryActions
import eu.kanade.presentation.work.WorkRelatedSection
import eu.kanade.presentation.work.WorkSectionHeader
import eu.kanade.presentation.work.WorkStatsRow
import eu.kanade.presentation.work.WorkSynopsis
import eu.kanade.presentation.work.WorkTierHiddenPage
import eu.kanade.presentation.work.rememberAnimeSourceIsNsfw
import eu.kanade.presentation.work.rememberShowAdultContent
import eu.kanade.presentation.work.workFormatLabel
import eu.kanade.presentation.work.workHeroRating
import eu.kanade.presentation.work.workProviderStatusLabel
import eu.kanade.presentation.work.workStatusLabel
import eu.kanade.tachiyomi.animesource.ConfigurableAnimeSource
import eu.kanade.tachiyomi.animesource.model.FetchType
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.data.download.anime.model.AnimeDownload
import eu.kanade.tachiyomi.ui.browse.anime.extension.details.AnimeSourcePreferencesScreen
import eu.kanade.tachiyomi.ui.entries.anime.AnimeScreenModel
import eu.kanade.tachiyomi.ui.entries.anime.AnimeSeasonItem
import eu.kanade.tachiyomi.ui.entries.anime.EpisodeList
import eu.kanade.tachiyomi.ui.party.PartyCreateContext
import eu.kanade.tachiyomi.ui.party.PartyEntryCard
import eu.kanade.tachiyomi.ui.recap.RecapEntryCard
import kotlinx.coroutines.delay
import tachiyomi.domain.backend.model.VerseWorkKey
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.items.episode.model.Episode
import tachiyomi.domain.items.episode.service.missingEntriesCount
import tachiyomi.domain.library.model.LibraryDisplayMode
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.party.PartyLogic
import tachiyomi.domain.work.AdultPolicy
import tachiyomi.domain.work.model.RelatedWork
import tachiyomi.domain.work.model.TitleNormalizer
import tachiyomi.domain.work.model.WorkType
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_edit_categories
import tachiyomi.i18n.action_resume
import tachiyomi.i18n.action_start
import tachiyomi.i18n.action_webview_refresh
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.i18n.aniyomi.anime_num_episodes
import tachiyomi.i18n.aniyomi.anime_num_seasons
import tachiyomi.i18n.aniyomi.display_mode_episode
import tachiyomi.i18n.aniyomi.episode_progress
import tachiyomi.i18n.aniyomi.episodes
import tachiyomi.i18n.aniyomi.pref_category_intro_skip
import tachiyomi.i18n.aniyomi.pref_library_season
import tachiyomi.i18n.artist
import tachiyomi.i18n.author
import tachiyomi.i18n.status
import tachiyomi.i18n.title
import tachiyomi.i18n.verse_work_airing_in
import tachiyomi.i18n.verse_work_clear_filters
import tachiyomi.i18n.verse_work_continue_season
import tachiyomi.i18n.verse_work_continue_watching
import tachiyomi.i18n.verse_work_continue_watching_plain
import tachiyomi.i18n.verse_work_episode_fallback
import tachiyomi.i18n.verse_work_filtered_empty_episodes
import tachiyomi.i18n.verse_work_filtered_empty_seasons
import tachiyomi.i18n.verse_work_find_other_sources
import tachiyomi.i18n.verse_work_migrate_plain
import tachiyomi.i18n.verse_work_next_update
import tachiyomi.i18n.verse_work_no_episodes
import tachiyomi.i18n.verse_work_no_seasons
import tachiyomi.i18n.verse_work_open_season
import tachiyomi.i18n.verse_work_related_on_source
import tachiyomi.i18n.verse_work_source_settings
import tachiyomi.i18n.verse_work_start_watching
import tachiyomi.i18n.verse_work_tracking
import tachiyomi.i18n.verse_work_update_interval_plain
import tachiyomi.i18n.verse_work_watch_from_start
import tachiyomi.presentation.core.components.FastScrollLazyVerticalGrid
import tachiyomi.presentation.core.components.TwoPanelBox
import tachiyomi.presentation.core.components.material.ExtendedFloatingActionButton
import tachiyomi.presentation.core.components.material.PullRefresh
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.shouldExpandFAB
import tachiyomi.source.local.entries.anime.isLocal
import java.time.Instant
import java.util.concurrent.TimeUnit

/**
 * Anime work page. Cover, title, rating, and one big Watch button first;
 * Watch starts immediately at the smart resume point with default player
 * settings — no picker dialogs before content. Then synopsis, franchise
 * order, episodes or seasons, characters, related works, and ratings.
 */
@Composable
fun AnimeScreen(
    state: AnimeScreenModel.State.Success,
    snackbarHostState: SnackbarHostState,
    nextUpdate: Instant?,
    isTabletUi: Boolean,
    episodeSwipeStartAction: LibraryPreferences.EpisodeSwipeAction,
    episodeSwipeEndAction: LibraryPreferences.EpisodeSwipeAction,
    showNextEpisodeAirTime: Boolean,
    alwaysUseExternalPlayer: Boolean,
    navigateUp: () -> Unit,
    onEpisodeClicked: (episode: Episode, alt: Boolean) -> Unit,
    onDownloadEpisode: ((List<EpisodeList.Item>, EpisodeDownloadAction) -> Unit)?,
    onAddToLibraryClicked: () -> Unit,
    onTrackingClicked: (() -> Unit)?,
    onTagSearch: (String) -> Unit,
    onFilterButtonClicked: () -> Unit,
    onRefresh: () -> Unit,
    onContinueWatching: () -> Unit,
    onSearch: (query: String, global: Boolean) -> Unit,
    onCoverClicked: () -> Unit,
    onDownloadActionClicked: ((DownloadAction) -> Unit)?,
    onEditCategoryClicked: (() -> Unit)?,
    onEditFetchIntervalClicked: (() -> Unit)?,
    onMigrateClicked: (() -> Unit)?,
    changeAnimeSkipIntro: (() -> Unit)?,
    onMultiBookmarkClicked: (List<Episode>, bookmarked: Boolean) -> Unit,
    onMultiFillermarkClicked: (List<Episode>, fillermarked: Boolean) -> Unit,
    onMultiMarkAsSeenClicked: (List<Episode>, markAsSeen: Boolean) -> Unit,
    onMarkPreviousAsSeenClicked: (Episode) -> Unit,
    onMultiDeleteClicked: (List<Episode>) -> Unit,
    onEpisodeSwipe: (EpisodeList.Item, LibraryPreferences.EpisodeSwipeAction) -> Unit,
    onEpisodeSelected: (EpisodeList.Item, Boolean, Boolean, Boolean) -> Unit,
    onAllEpisodeSelected: (Boolean) -> Unit,
    onInvertSelection: () -> Unit,
    onFranchiseClick: (RelatedWork) -> Unit = {},
    onRelatedClick: (RelatedWork) -> Unit = {},
    onSortToggle: () -> Unit = {},
    onClearFilters: () -> Unit = {},
    onFindInOtherSources: () -> Unit = {},
    onVerifyInSource: (() -> Unit)? = null,
    onVerseRate: (score: Int?, reaction: String?) -> Unit = { _, _ -> },
    onVerseRetryRatings: () -> Unit = {},
    onVerseAddToList: (listId: String) -> Unit = {},
    onVerseCreateListAndAdd: (title: String, visibility: String) -> Unit = { _, _ -> },
    onVerseSignInClick: () -> Unit = {},
    onManualMatchClick: () -> Unit = {},
    onSeasonClicked: (SeasonAnime) -> Unit,
    onContinueWatchingClicked: ((SeasonAnime) -> Unit)?,
    onRelatedAnimeClicked: (Anime) -> Unit,
    onRelatedAnimeLongClicked: (Anime) -> Unit,
    relatedAnimeDisplayMode: LibraryDisplayMode,
) {
    val navigator = LocalNavigator.currentOrThrow
    val onSettingsClicked: (() -> Unit)? = {
        navigator.push(AnimeSourcePreferencesScreen(state.source.id))
    }.takeIf { state.source is ConfigurableAnimeSource }
    var showDownloadSheet by rememberSaveable { mutableStateOf(false) }
    val onOpenDownloadSheet: (() -> Unit)? = if (
        onDownloadEpisode != null &&
        state.anime.fetchType == FetchType.Episodes &&
        state.episodes.isNotEmpty()
    ) {
        { showDownloadSheet = true }
    } else {
        null
    }

    // Owner policy page gate: below ALL only an explicit
    // hentai/pornographic verdict masks this page (neutral title,
    // no cover, watching blocked — the chapter/episode list and
    // primary action never compose). The verdict is an explicit
    // entry genre tag, confidence-3 provider metadata proving
    // explicit, or AdultPolicy's NSFW-source combination.
    // Unknown, mature, ecchi, violent, 18+-rated, adult-tagged
    // and NSFW-source-alone entries stay fully visible and
    // readable/watchable; metadata landing later can still mask
    // an entry whose own genres carried no explicit tag.
    val showAdult = rememberShowAdultContent()
    val sourceIsNsfw = rememberAnimeSourceIsNsfw(state.source.id)
    val explicitHidden = !showAdult &&
        AdultPolicy.isExplicitHentai(
            entryGenres = state.anime.genre,
            metadataGenres = state.metadata?.genres,
            metadataIsAdult = state.metadata?.isAdult ?: false,
            metadataConfidence = state.metadata?.matchConfidence ?: 0,
            sourceIsNsfw = sourceIsNsfw,
        )
    if (explicitHidden) {
        WorkTierHiddenPage(navigateUp = navigateUp)
        return
    }

    if (!isTabletUi) {
        AnimeScreenSmallImpl(
            state = state,
            snackbarHostState = snackbarHostState,
            nextUpdate = nextUpdate,
            episodeSwipeStartAction = episodeSwipeStartAction,
            episodeSwipeEndAction = episodeSwipeEndAction,
            showNextEpisodeAirTime = showNextEpisodeAirTime,
            alwaysUseExternalPlayer = alwaysUseExternalPlayer,
            navigateUp = navigateUp,
            onEpisodeClicked = onEpisodeClicked,
            onDownloadEpisode = onDownloadEpisode,
            onAddToLibraryClicked = onAddToLibraryClicked,
            onTrackingClicked = onTrackingClicked,
            onTagSearch = onTagSearch,
            onFilterClicked = onFilterButtonClicked,
            onRefresh = onRefresh,
            onContinueWatching = onContinueWatching,
            onSearch = onSearch,
            onCoverClicked = onCoverClicked,
            onDownloadActionClicked = onDownloadActionClicked,
            onEditCategoryClicked = onEditCategoryClicked,
            onEditIntervalClicked = onEditFetchIntervalClicked,
            onMigrateClicked = onMigrateClicked,
            changeAnimeSkipIntro = changeAnimeSkipIntro,
            onMultiBookmarkClicked = onMultiBookmarkClicked,
            onMultiFillermarkClicked = onMultiFillermarkClicked,
            onMultiMarkAsSeenClicked = onMultiMarkAsSeenClicked,
            onMarkPreviousAsSeenClicked = onMarkPreviousAsSeenClicked,
            onMultiDeleteClicked = onMultiDeleteClicked,
            onEpisodeSwipe = onEpisodeSwipe,
            onEpisodeSelected = onEpisodeSelected,
            onAllEpisodeSelected = onAllEpisodeSelected,
            onInvertSelection = onInvertSelection,
            onFranchiseClick = onFranchiseClick,
            onRelatedClick = onRelatedClick,
            onSortToggle = onSortToggle,
            onClearFilters = onClearFilters,
            onFindInOtherSources = onFindInOtherSources,
            onVerifyInSource = onVerifyInSource,
            onVerseRate = onVerseRate,
            onVerseRetryRatings = onVerseRetryRatings,
            onVerseAddToList = onVerseAddToList,
            onVerseCreateListAndAdd = onVerseCreateListAndAdd,
            onVerseSignInClick = onVerseSignInClick,
            onManualMatchClick = onManualMatchClick,
            onSettingsClicked = onSettingsClicked,
            onSeasonClicked = onSeasonClicked,
            onClickContinueWatching = onContinueWatchingClicked,
            onRelatedAnimeClicked = onRelatedAnimeClicked,
            onRelatedAnimeLongClicked = onRelatedAnimeLongClicked,
            relatedAnimeDisplayMode = relatedAnimeDisplayMode,
            onOpenDownloadSheet = onOpenDownloadSheet,
        )
    } else {
        AnimeScreenLargeImpl(
            state = state,
            snackbarHostState = snackbarHostState,
            nextUpdate = nextUpdate,
            episodeSwipeStartAction = episodeSwipeStartAction,
            episodeSwipeEndAction = episodeSwipeEndAction,
            showNextEpisodeAirTime = showNextEpisodeAirTime,
            alwaysUseExternalPlayer = alwaysUseExternalPlayer,
            navigateUp = navigateUp,
            onEpisodeClicked = onEpisodeClicked,
            onDownloadEpisode = onDownloadEpisode,
            onAddToLibraryClicked = onAddToLibraryClicked,
            onTrackingClicked = onTrackingClicked,
            onTagSearch = onTagSearch,
            onFilterButtonClicked = onFilterButtonClicked,
            onRefresh = onRefresh,
            onContinueWatching = onContinueWatching,
            onSearch = onSearch,
            onCoverClicked = onCoverClicked,
            onDownloadActionClicked = onDownloadActionClicked,
            onEditCategoryClicked = onEditCategoryClicked,
            onEditIntervalClicked = onEditFetchIntervalClicked,
            onMigrateClicked = onMigrateClicked,
            changeAnimeSkipIntro = changeAnimeSkipIntro,
            onMultiBookmarkClicked = onMultiBookmarkClicked,
            onMultiFillermarkClicked = onMultiFillermarkClicked,
            onMultiMarkAsSeenClicked = onMultiMarkAsSeenClicked,
            onMarkPreviousAsSeenClicked = onMarkPreviousAsSeenClicked,
            onMultiDeleteClicked = onMultiDeleteClicked,
            onEpisodeSwipe = onEpisodeSwipe,
            onEpisodeSelected = onEpisodeSelected,
            onAllEpisodeSelected = onAllEpisodeSelected,
            onInvertSelection = onInvertSelection,
            onFranchiseClick = onFranchiseClick,
            onRelatedClick = onRelatedClick,
            onSortToggle = onSortToggle,
            onClearFilters = onClearFilters,
            onFindInOtherSources = onFindInOtherSources,
            onVerifyInSource = onVerifyInSource,
            onVerseRate = onVerseRate,
            onVerseRetryRatings = onVerseRetryRatings,
            onVerseAddToList = onVerseAddToList,
            onVerseCreateListAndAdd = onVerseCreateListAndAdd,
            onVerseSignInClick = onVerseSignInClick,
            onManualMatchClick = onManualMatchClick,
            onSettingsClicked = onSettingsClicked,
            onSeasonClicked = onSeasonClicked,
            onClickContinueWatching = onContinueWatchingClicked,
            onRelatedAnimeClicked = onRelatedAnimeClicked,
            onRelatedAnimeLongClicked = onRelatedAnimeLongClicked,
            relatedAnimeDisplayMode = relatedAnimeDisplayMode,
            onOpenDownloadSheet = onOpenDownloadSheet,
        )
    }

    if (showDownloadSheet && onDownloadEpisode != null) {
        VerseAnimeDownloadSheetHost(
            state = state,
            onDownloadEpisode = onDownloadEpisode,
            onDismissRequest = { showDownloadSheet = false },
        )
    }
}

@Composable
private fun AnimeWorkHeader(
    state: AnimeScreenModel.State.Success,
    nextUpdate: Instant?,
    onCoverClicked: () -> Unit,
    onTagSearch: (String) -> Unit,
    onAddToLibraryClicked: () -> Unit,
    primaryLabel: String,
    primaryIcon: ImageVector,
    onPrimary: () -> Unit,
    moreItems: List<WorkMenuItem>,
    onSearch: (query: String, global: Boolean) -> Unit,
    onRefresh: (() -> Unit)?,
    appBarPadding: Dp,
    modifier: Modifier = Modifier,
    onOpenDownloadSheet: (() -> Unit)? = null,
    onFindInOtherSources: () -> Unit = {},
) {
    val anime = state.anime
    val metadata = state.metadata
    val nextUpdateText = nextUpdate?.let { relativeDateTimeText(it.toEpochMilli()) }
    // The opened work's own fields are primary. Metadata fills only
    // what the source left empty, so a guarded (confidence 2) match
    // can never replace this work's synopsis, genres, banner, or
    // status with a neighboring work's. Provider fill follows the
    // owner policy like the banner below: below ALL only an
    // explicit hentai/pornographic verdict hides the provider
    // synopsis, genres, and status; a mature/18+/unknown work
    // keeps them. Hero counts are totals; the list header shows
    // filtered counts separately.
    val showAdult = rememberShowAdultContent()
    val sourceIsNsfw = rememberAnimeSourceIsNsfw(state.source.id)
    // Fill keys its gate on AdultPolicy: an explicit entry tag,
    // confidence-3 metadata proving explicit, or the NSFW-source
    // combination. A guarded (confidence 2) neighbor's adult flag
    // or genres never hide fill, and a provider 18+ flag alone is
    // mature, not hentai, so it never hides fill either.
    val providerMetadata = metadata?.takeIf {
        showAdult ||
            !AdultPolicy.isExplicitHentai(
                entryGenres = anime.genre,
                metadataGenres = it.genres,
                metadataIsAdult = it.isAdult,
                metadataConfidence = it.matchConfidence,
                sourceIsNsfw = sourceIsNsfw,
            )
    }
    val statusText = workStatusLabel(anime.status, isAnime = true)
        ?: workProviderStatusLabel(providerMetadata?.status)
    val sourceGenres = anime.genre.orEmpty()
    val genres = sourceGenres.takeIf { it.isNotEmpty() }
        ?: providerMetadata?.genres.orEmpty()
    val synopsis = anime.description?.takeIf { it.isNotBlank() }
        ?: providerMetadata?.description
    // Hero identity fields (type, banner, year, format, AniList
    // score) are identity claims: they come from metadata only at
    // confidence 3. Below that the hero shows source data only —
    // the entry's own side for type, its own background artwork —
    // never a guarded neighbor's facts. Verse's own rating is safe
    // either way: the model only loads it for a confidence-3 id.
    val identityMetadata = metadata?.takeIf { it.matchConfidence == 3 }
    // Provider identity facts (year, format, AniList score) follow
    // the same explicit-only gate as provider fill above. The type
    // badge stays — it names the entry's own manga/anime kind, an
    // honest source-side fact.
    val identityProviderMetadata = identityMetadata?.takeIf {
        showAdult ||
            !AdultPolicy.isExplicitHentai(
                entryGenres = anime.genre,
                metadataGenres = it.genres,
                metadataIsAdult = it.isAdult,
                metadataConfidence = it.matchConfidence,
                sourceIsNsfw = sourceIsNsfw,
            )
    }
    val heroRating = if (identityMetadata != null && identityProviderMetadata == null) {
        null
    } else {
        workHeroRating(
            // A stale aggregate predates the just-saved
            // rating: drop it so the hero never presents
            // its average as current (the AniList/metadata
            // fallbacks inside stay honest).
            state.verseRating?.let { if (it.aggregateStale) it.copy(aggregate = null) else it },
            identityProviderMetadata?.averageScore,
            // A Jikan-only identity's score is MyAnimeList's, not
            // AniList's: label it by its real source.
            metadataScoreIsMal = identityProviderMetadata?.let {
                it.averageScore != null && it.anilistId == null && it.malId != null
            } == true,
        )
    }
    val totalCount = when (anime.fetchType) {
        FetchType.Seasons -> state.seasons.size
        FetchType.Episodes -> state.episodes.size
    }
    Column(modifier = modifier) {
        WorkHeroHeader(
            title = anime.title,
            type = identityMetadata?.type ?: WorkType.ANIME,
            coverModel = anime,
            fallbackCoverModel = identityProviderMetadata?.coverUrl,
            // Provider artwork hides below ALL only on an explicit
            // verdict (identityProviderMetadata above); the source
            // background (or cover) stays.
            bannerModel = anime.backgroundUrl?.takeIf { it.isNotBlank() }
                ?: identityProviderMetadata?.bannerUrl,
            rating = heroRating?.first,
            ratingLabel = heroRating?.second,
            year = identityProviderMetadata?.year,
            statusText = statusText,
            formatText = workFormatLabel(identityProviderMetadata?.format),
            countText = if (totalCount > 0) {
                when (anime.fetchType) {
                    FetchType.Seasons -> pluralStringResource(
                        AYMR.plurals.anime_num_seasons,
                        count = totalCount,
                        totalCount,
                    )

                    FetchType.Episodes -> pluralStringResource(
                        AYMR.plurals.anime_num_episodes,
                        count = totalCount,
                        totalCount,
                    )
                }
            } else {
                null
            },
            onCoverClick = onCoverClicked,
            appBarPadding = appBarPadding,
        )
        // Clean stat cards under the hero (rating / episodes or
        // seasons / status-year); these facts no longer ride on
        // the artwork.
        Spacer(modifier = Modifier.height(VerseSpacing.md))
        WorkStatsRow(
            rating = heroRating?.first,
            ratingLabel = heroRating?.second,
            countValue = totalCount.takeIf { it > 0 }?.toString(),
            countLabel = stringResource(
                when (anime.fetchType) {
                    FetchType.Seasons -> AYMR.strings.pref_library_season
                    FetchType.Episodes -> AYMR.strings.episodes
                },
            ),
            statusText = statusText,
            year = identityProviderMetadata?.year,
            formatText = workFormatLabel(identityProviderMetadata?.format),
        )
        // Source pill under the stats: the source name lives
        // here only, never on Home cards. Then the primary action.
        Spacer(modifier = Modifier.height(VerseSpacing.md))
        SourcePill(
            sourceName = state.source.name,
            sourceLang = state.source.lang,
            onFindInOtherSources = onFindInOtherSources,
            // With no episodes/seasons the big primary button
            // already says "Find in other sources"; the pill
            // stays informational instead of duplicating it.
            showFindAction = totalCount > 0,
        )
        Spacer(modifier = Modifier.height(VerseSpacing.md))
        val downloadedEpisodes = remember(state.episodes) { state.episodes.count { it.isDownloaded } }
        WorkPrimaryActions(
            primaryLabel = primaryLabel,
            primaryIcon = primaryIcon,
            onPrimary = onPrimary,
            inLibrary = anime.favorite,
            onToggleLibrary = onAddToLibraryClicked,
            moreItems = moreItems,
            onDownloadClick = onOpenDownloadSheet,
            downloadedCount = downloadedEpisodes,
        )
        if (genres.isNotEmpty()) {
            Spacer(modifier = Modifier.height(VerseSpacing.screen))
            WorkGenreChips(
                genres = genres,
                onGenreClick = onTagSearch,
            )
        }
        WorkSynopsis(
            description = synopsis,
            onRefresh = onRefresh,
        )
        // Characters directly under the story (owner request),
        // before details/episodes. Identity claim: confidence 3
        // only, tier-gated inside the section.
        if (identityMetadata?.characters.orEmpty().isNotEmpty()) {
            WorkCharactersSection(metadata = identityMetadata)
        }
        WorkFactsCard(
            facts = buildList {
                add(
                    WorkFact(
                        label = stringResource(MR.strings.title),
                        value = anime.title,
                    ),
                )
                anime.author?.takeIf { it.isNotBlank() }?.let { author ->
                    add(
                        WorkFact(
                            label = stringResource(MR.strings.author),
                            value = author,
                            onClick = { onSearch(author, false) },
                        ),
                    )
                }
                anime.artist?.takeIf { it.isNotBlank() }?.let { artist ->
                    add(
                        WorkFact(
                            label = stringResource(MR.strings.artist),
                            value = artist,
                            onClick = { onSearch(artist, false) },
                        ),
                    )
                }
                // An "Unknown" status tells the user nothing; hide the row.
                statusText?.let { status ->
                    add(
                        WorkFact(
                            label = stringResource(MR.strings.status),
                            value = status,
                        ),
                    )
                }
                if (state.trackingCount > 0) {
                    add(
                        WorkFact(
                            label = stringResource(MR.strings.verse_work_tracking),
                            value = state.trackingCount.toString(),
                        ),
                    )
                }
                nextUpdateText?.let { updateText ->
                    add(
                        WorkFact(
                            label = stringResource(MR.strings.verse_work_next_update),
                            value = updateText,
                        ),
                    )
                }
            },
        )
    }
}

private data class AnimePrimary(
    val label: String,
    val icon: ImageVector,
    val onClick: () -> Unit,
)

/**
 * The primary action, driven by the ScreenModel's single next-unseen
 * computation: the label, the highlighted row, and the tap target agree.
 * Empty states are honest: nothing at all points to other sources, items
 * hidden by filters point to clearing the filters. Season pages name the
 * season they will open.
 */
@Composable
private fun rememberAnimePrimary(
    state: AnimeScreenModel.State.Success,
    seasons: List<AnimeSeasonItem>,
    onContinueWatching: () -> Unit,
    onEpisodeClicked: (Episode, Boolean) -> Unit,
    onSeasonClicked: (SeasonAnime) -> Unit,
    onClickContinueWatching: ((SeasonAnime) -> Unit)?,
    onRefresh: () -> Unit,
    onClearFilters: () -> Unit,
    onFindInOtherSources: () -> Unit,
): AnimePrimary {
    val nextUnseen = state.nextUnseenEpisode
    val firstEpisode = state.firstEpisode
    val hasSeenAny = state.hasSeenAnyEpisode
    val continueSeason = remember(seasons) {
        seasons
            .filter { it.seasonAnime.seenCount > 0 && !it.seasonAnime.seen }
            .maxByOrNull { it.seasonAnime.lastSeen }
    }
    // Season numbers at or below zero are source noise, never a real
    // "Season 0": ordering skips them, and the label falls back to a
    // number-free Continue/Start when no valid number exists.
    val firstSeason = remember(seasons) {
        seasons
            .filter { it.seasonAnime.anime.seasonNumber > 0 }
            .minByOrNull { it.seasonAnime.anime.seasonNumber }
            ?: seasons.firstOrNull()
    }
    val nextSeason = remember(seasons) {
        seasons
            .filter { !it.seasonAnime.seen && it.seasonAnime.anime.seasonNumber > 0 }
            .minByOrNull { it.seasonAnime.anime.seasonNumber }
            ?: seasons.firstOrNull { !it.seasonAnime.seen }
    }
    return when (state.anime.fetchType) {
        FetchType.Episodes -> {
            val rawEmpty = state.episodes.isEmpty()
            val filteredEmpty = !rawEmpty && state.processedEpisodes.isEmpty()
            val label = when {
                rawEmpty -> stringResource(MR.strings.verse_work_find_other_sources)

                filteredEmpty -> stringResource(MR.strings.verse_work_clear_filters)

                nextUnseen != null && !hasSeenAny && nextUnseen.id == firstEpisode?.id ->
                    stringResource(MR.strings.verse_work_start_watching)

                nextUnseen != null && nextUnseen.isRecognizedNumber -> stringResource(
                    MR.strings.verse_work_continue_watching,
                    formatEpisodeNumber(nextUnseen.episodeNumber),
                )

                nextUnseen != null && hasSeenAny ->
                    stringResource(MR.strings.verse_work_continue_watching_plain)

                nextUnseen != null -> stringResource(MR.strings.verse_work_start_watching)

                else -> stringResource(MR.strings.verse_work_watch_from_start)
            }
            val icon = when {
                rawEmpty -> Icons.Filled.Search
                filteredEmpty -> Icons.Filled.FilterListOff
                else -> Icons.Filled.PlayArrow
            }
            val onClick: () -> Unit = {
                when {
                    rawEmpty -> onFindInOtherSources()
                    filteredEmpty -> onClearFilters()
                    nextUnseen != null -> onContinueWatching()
                    firstEpisode != null -> onEpisodeClicked(firstEpisode, false)
                    else -> onRefresh()
                }
            }
            AnimePrimary(label = label, icon = icon, onClick = onClick)
        }

        FetchType.Seasons -> {
            val rawEmpty = state.seasons.isEmpty()
            val filteredEmpty = !rawEmpty && seasons.isEmpty()
            val label = when {
                rawEmpty -> stringResource(MR.strings.verse_work_find_other_sources)

                filteredEmpty -> stringResource(MR.strings.verse_work_clear_filters)

                continueSeason != null && continueSeason.seasonAnime.anime.seasonNumber > 0 ->
                    stringResource(
                        MR.strings.verse_work_continue_season,
                        formatEpisodeNumber(continueSeason.seasonAnime.anime.seasonNumber),
                    )

                continueSeason != null ->
                    stringResource(MR.strings.verse_work_continue_watching_plain)

                nextSeason != null && nextSeason.seasonAnime.anime.seasonNumber > 0 ->
                    stringResource(
                        MR.strings.verse_work_open_season,
                        formatEpisodeNumber(nextSeason.seasonAnime.anime.seasonNumber),
                    )

                nextSeason != null -> stringResource(MR.strings.verse_work_start_watching)

                firstSeason != null && firstSeason.seasonAnime.anime.seasonNumber > 0 ->
                    stringResource(
                        MR.strings.verse_work_open_season,
                        formatEpisodeNumber(firstSeason.seasonAnime.anime.seasonNumber),
                    )

                firstSeason != null -> stringResource(MR.strings.verse_work_start_watching)

                else -> stringResource(MR.strings.verse_work_watch_from_start)
            }
            val icon = when {
                rawEmpty -> Icons.Filled.Search
                filteredEmpty -> Icons.Filled.FilterListOff
                else -> Icons.Filled.PlayArrow
            }
            val onClick: () -> Unit = {
                when {
                    rawEmpty -> onFindInOtherSources()

                    filteredEmpty -> onClearFilters()

                    continueSeason != null -> {
                        onClickContinueWatching?.invoke(continueSeason.seasonAnime)
                            ?: onSeasonClicked(continueSeason.seasonAnime)
                    }

                    nextSeason != null -> onSeasonClicked(nextSeason.seasonAnime)

                    firstSeason != null -> onSeasonClicked(firstSeason.seasonAnime)

                    else -> onRefresh()
                }
            }
            AnimePrimary(label = label, icon = icon, onClick = onClick)
        }
    }
}

@Composable
private fun rememberAnimeMoreItems(
    onTrackingClicked: (() -> Unit)?,
    onEditCategoryClicked: (() -> Unit)?,
    onEditIntervalClicked: (() -> Unit)?,
    onRefresh: () -> Unit,
    onMigrateClicked: (() -> Unit)?,
    onSettingsClicked: (() -> Unit)?,
    changeAnimeSkipIntro: (() -> Unit)?,
): List<WorkMenuItem> {
    val trackingLabel = stringResource(MR.strings.verse_work_tracking)
    val categoriesLabel = stringResource(MR.strings.action_edit_categories)
    val intervalLabel = stringResource(MR.strings.verse_work_update_interval_plain)
    val refreshLabel = stringResource(MR.strings.action_webview_refresh)
    val migrateLabel = stringResource(MR.strings.verse_work_migrate_plain)
    val settingsLabel = stringResource(MR.strings.verse_work_source_settings)
    val skipIntroLabel = stringResource(AYMR.strings.pref_category_intro_skip)
    return remember(
        onTrackingClicked,
        onEditCategoryClicked,
        onEditIntervalClicked,
        onRefresh,
        onMigrateClicked,
        onSettingsClicked,
        changeAnimeSkipIntro,
        trackingLabel,
        categoriesLabel,
        intervalLabel,
        refreshLabel,
        migrateLabel,
        settingsLabel,
        skipIntroLabel,
    ) {
        buildList {
            onTrackingClicked?.let { add(WorkMenuItem(trackingLabel, Icons.Outlined.TrackChanges, it)) }
            onEditCategoryClicked?.let { add(WorkMenuItem(categoriesLabel, Icons.Outlined.Folder, it)) }
            onEditIntervalClicked?.let { add(WorkMenuItem(intervalLabel, Icons.Outlined.Schedule, it)) }
            add(WorkMenuItem(refreshLabel, Icons.Filled.Refresh, onRefresh))
            changeAnimeSkipIntro?.let { add(WorkMenuItem(skipIntroLabel, Icons.Outlined.FastForward, it)) }
            onMigrateClicked?.let { add(WorkMenuItem(migrateLabel, Icons.Outlined.SwapHoriz, it)) }
            onSettingsClicked?.let { add(WorkMenuItem(settingsLabel, Icons.Outlined.Settings, it)) }
        }
    }
}

@Composable
private fun AnimeEpisodesEmptyState(
    state: AnimeScreenModel.State.Success,
    onRefresh: () -> Unit,
    onClearFilters: () -> Unit,
    modifier: Modifier = Modifier,
    onFindInOtherSources: () -> Unit = {},
    onVerifyInSource: (() -> Unit)? = null,
) {
    if (state.episodes.isEmpty()) {
        // Failure/empty explained in-list with retry, verify
        // (when blocked), and other-sources actions; quiet
        // placeholder only while the first fetch still runs.
        if (state.itemsFetchError != null || !state.isRefreshingData) {
            WorkItemsFailureState(
                error = state.itemsFetchError ?: WorkItemsFetchError.EMPTY,
                isManga = false,
                isRefreshing = state.isRefreshingData,
                onRetry = onRefresh,
                onFindInOtherSources = onFindInOtherSources,
                onVerifyInSource = onVerifyInSource,
                modifier = modifier,
            )
        } else {
            WorkEmptyState(
                message = stringResource(MR.strings.verse_work_no_episodes),
                actionLabel = stringResource(MR.strings.action_webview_refresh),
                onAction = onRefresh,
                modifier = modifier,
                actionEnabled = !state.isRefreshingData,
            )
        }
    } else {
        WorkEmptyState(
            message = stringResource(MR.strings.verse_work_filtered_empty_episodes),
            actionLabel = stringResource(MR.strings.verse_work_clear_filters),
            onAction = onClearFilters,
            modifier = modifier,
            actionIcon = Icons.Filled.FilterListOff,
        )
    }
}

@Composable
private fun AnimeSeasonsEmptyState(
    state: AnimeScreenModel.State.Success,
    onRefresh: () -> Unit,
    onClearFilters: () -> Unit,
    modifier: Modifier = Modifier,
    onFindInOtherSources: () -> Unit = {},
    onVerifyInSource: (() -> Unit)? = null,
) {
    if (state.seasons.isEmpty()) {
        if (state.itemsFetchError != null || !state.isRefreshingData) {
            WorkItemsFailureState(
                error = state.itemsFetchError ?: WorkItemsFetchError.EMPTY,
                isManga = false,
                isRefreshing = state.isRefreshingData,
                onRetry = onRefresh,
                onFindInOtherSources = onFindInOtherSources,
                onVerifyInSource = onVerifyInSource,
                modifier = modifier,
            )
        } else {
            WorkEmptyState(
                message = stringResource(MR.strings.verse_work_no_seasons),
                actionLabel = stringResource(MR.strings.action_webview_refresh),
                onAction = onRefresh,
                modifier = modifier,
                actionEnabled = !state.isRefreshingData,
            )
        }
    } else {
        WorkEmptyState(
            message = stringResource(MR.strings.verse_work_filtered_empty_seasons),
            actionLabel = stringResource(MR.strings.verse_work_clear_filters),
            onAction = onClearFilters,
            modifier = modifier,
            actionIcon = Icons.Filled.FilterListOff,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AnimeScreenSmallImpl(
    state: AnimeScreenModel.State.Success,
    snackbarHostState: SnackbarHostState,
    nextUpdate: Instant?,
    episodeSwipeStartAction: LibraryPreferences.EpisodeSwipeAction,
    episodeSwipeEndAction: LibraryPreferences.EpisodeSwipeAction,
    showNextEpisodeAirTime: Boolean,
    alwaysUseExternalPlayer: Boolean,
    navigateUp: () -> Unit,
    onEpisodeClicked: (episode: Episode, alt: Boolean) -> Unit,
    onDownloadEpisode: ((List<EpisodeList.Item>, EpisodeDownloadAction) -> Unit)?,
    onAddToLibraryClicked: () -> Unit,
    onTrackingClicked: (() -> Unit)?,
    onTagSearch: (String) -> Unit,
    onFilterClicked: () -> Unit,
    onRefresh: () -> Unit,
    onContinueWatching: () -> Unit,
    onSearch: (query: String, global: Boolean) -> Unit,
    onCoverClicked: () -> Unit,
    onDownloadActionClicked: ((DownloadAction) -> Unit)?,
    onEditCategoryClicked: (() -> Unit)?,
    onEditIntervalClicked: (() -> Unit)?,
    onMigrateClicked: (() -> Unit)?,
    changeAnimeSkipIntro: (() -> Unit)?,
    onSettingsClicked: (() -> Unit)?,
    onMultiBookmarkClicked: (List<Episode>, bookmarked: Boolean) -> Unit,
    onMultiFillermarkClicked: (List<Episode>, fillermarked: Boolean) -> Unit,
    onMultiMarkAsSeenClicked: (List<Episode>, markAsSeen: Boolean) -> Unit,
    onMarkPreviousAsSeenClicked: (Episode) -> Unit,
    onMultiDeleteClicked: (List<Episode>) -> Unit,
    onEpisodeSwipe: (EpisodeList.Item, LibraryPreferences.EpisodeSwipeAction) -> Unit,
    onEpisodeSelected: (EpisodeList.Item, Boolean, Boolean, Boolean) -> Unit,
    onAllEpisodeSelected: (Boolean) -> Unit,
    onInvertSelection: () -> Unit,
    onFranchiseClick: (RelatedWork) -> Unit = {},
    onRelatedClick: (RelatedWork) -> Unit = {},
    onSortToggle: () -> Unit = {},
    onClearFilters: () -> Unit = {},
    onFindInOtherSources: () -> Unit = {},
    onVerifyInSource: (() -> Unit)? = null,
    onVerseRate: (score: Int?, reaction: String?) -> Unit = { _, _ -> },
    onVerseRetryRatings: () -> Unit = {},
    onVerseAddToList: (listId: String) -> Unit = {},
    onVerseCreateListAndAdd: (title: String, visibility: String) -> Unit = { _, _ -> },
    onVerseSignInClick: () -> Unit = {},
    onManualMatchClick: () -> Unit = {},
    onSeasonClicked: (SeasonAnime) -> Unit,
    onClickContinueWatching: ((SeasonAnime) -> Unit)?,
    onRelatedAnimeClicked: (Anime) -> Unit,
    onRelatedAnimeLongClicked: (Anime) -> Unit,
    relatedAnimeDisplayMode: LibraryDisplayMode,
    onOpenDownloadSheet: (() -> Unit)? = null,
) {
    val density = LocalDensity.current
    val offsetGridPaddingPx = with(density) { GRID_PADDING.roundToPx() }
    val gridSize = remember(state.anime) { state.anime.seasonDisplayGridSize }

    val itemListState = rememberSaveable(saver = LazyGridState.Saver) { LazyGridState() }

    // Provider enrichment gates on the exact (confidence 3)
    // identity and the live tier: below ALL an explicit entry
    // (already page-masked above; this keeps the standalone
    // layout honest) shows no AniList score, no rating writes,
    // and no related artwork. Mature/18+/unknown entries keep
    // every section, episodes included.
    // A Jikan-only identity (exact, but no AniList id) keeps
    // ratings retryable: Retry re-runs identity resolution, which
    // retries AniList once its cooldown has passed.
    val showAdult = rememberShowAdultContent()
    val identityMetadata = state.metadata?.takeIf { it.matchConfidence == 3 }
    val explicitEnrichmentHidden = !showAdult &&
        AdultPolicy.isExplicitHentai(
            entryGenres = state.anime.genre,
            metadataGenres = identityMetadata?.genres,
            metadataIsAdult = identityMetadata?.isAdult ?: false,
            metadataConfidence = identityMetadata?.matchConfidence ?: 0,
            sourceIsNsfw = rememberAnimeSourceIsNsfw(state.source.id),
        )
    val jikanOnlyIdentity = identityMetadata != null && identityMetadata.anilistId == null

    val seasons = remember(state) { state.processedSeasons }
    val episodes = remember(state) { state.processedEpisodes }
    val listItem = remember(state) { state.episodeListItems }
    val primary = rememberAnimePrimary(
        state = state,
        seasons = seasons,
        onContinueWatching = onContinueWatching,
        onEpisodeClicked = onEpisodeClicked,
        onSeasonClicked = onSeasonClicked,
        onClickContinueWatching = onClickContinueWatching,
        onRefresh = onRefresh,
        onClearFilters = onClearFilters,
        onFindInOtherSources = onFindInOtherSources,
    )
    val moreItems = rememberAnimeMoreItems(
        onTrackingClicked = onTrackingClicked,
        onEditCategoryClicked = onEditCategoryClicked,
        onEditIntervalClicked = onEditIntervalClicked,
        onRefresh = onRefresh,
        onMigrateClicked = onMigrateClicked,
        onSettingsClicked = onSettingsClicked,
        changeAnimeSkipIntro = changeAnimeSkipIntro,
    )

    var toolbarHeight by remember { mutableIntStateOf(0) }

    val isAnySelected by remember {
        derivedStateOf {
            episodes.fastAny { it.selected }
        }
    }

    BackHandler(onBack = {
        if (isAnySelected) {
            onAllEpisodeSelected(false)
        } else {
            navigateUp()
        }
    })

    BoxWithConstraints {
        val density = LocalDensity.current
        val containerHeightPx = with(density) { this@BoxWithConstraints.maxHeight.roundToPx() }
        Scaffold(
            topBar = {
                val selectedEpisodeCount: Int = remember(episodes) {
                    episodes.count { it.selected }
                }
                val isFirstItemVisible by remember {
                    derivedStateOf { itemListState.firstVisibleItemIndex == 0 }
                }
                val isFirstItemScrolled by remember {
                    derivedStateOf { itemListState.firstVisibleItemScrollOffset > 0 }
                }
                val titleAlpha by animateFloatAsState(
                    if (!isFirstItemVisible) 1f else 0f,
                    label = "Top Bar Title",
                )
                val backgroundAlpha by animateFloatAsState(
                    if (!isFirstItemVisible || isFirstItemScrolled) 1f else 0f,
                    label = "Top Bar Background",
                )
                EntryToolbar(
                    title = state.anime.title,
                    navigateUp = navigateUp,
                    actionModeCounter = selectedEpisodeCount,
                    onCancelActionMode = { onAllEpisodeSelected(false) },
                    onSelectAll = { onAllEpisodeSelected(true) },
                    onInvertSelection = { onInvertSelection() },
                    titleAlphaProvider = { titleAlpha },
                    backgroundAlphaProvider = { backgroundAlpha },
                    modifier = Modifier.onSizeChanged { toolbarHeight = it.height },
                )
            },
            bottomBar = {
                val selectedEpisodes = remember(episodes) {
                    episodes.filter { it.selected }
                }
                SharedAnimeBottomActionMenu(
                    selected = selectedEpisodes,
                    onEpisodeClicked = onEpisodeClicked,
                    onMultiBookmarkClicked = onMultiBookmarkClicked,
                    onMultiFillermarkClicked = onMultiFillermarkClicked,
                    onMultiMarkAsSeenClicked = onMultiMarkAsSeenClicked,
                    onMarkPreviousAsSeenClicked = onMarkPreviousAsSeenClicked,
                    onDownloadEpisode = onDownloadEpisode,
                    onMultiDeleteClicked = onMultiDeleteClicked,
                    fillFraction = 1f,
                    alwaysUseExternalPlayer = alwaysUseExternalPlayer,
                )
            },
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            floatingActionButton = {
                // The floating button only appears once the page's own Watch
                // button has scrolled away — never two primaries at once.
                val primaryScrolledOff by remember {
                    derivedStateOf { itemListState.firstVisibleItemIndex > 0 }
                }
                val isFABVisible = primaryScrolledOff &&
                    state.nextUnseenEpisode != null &&
                    !isAnySelected
                AnimatedVisibility(
                    visible = isFABVisible,
                    enter = fadeIn(),
                    exit = fadeOut(),
                ) {
                    ExtendedFloatingActionButton(
                        text = {
                            Text(
                                text = stringResource(
                                    if (state.hasSeenAnyEpisode) {
                                        MR.strings.action_resume
                                    } else {
                                        MR.strings.action_start
                                    },
                                ),
                            )
                        },
                        icon = {
                            Icon(
                                imageVector = Icons.Filled.PlayArrow,
                                contentDescription = null,
                            )
                        },
                        onClick = onContinueWatching,
                        // The scrolled-off primary: gold pill (DESIGN.md §4).
                        shape = RoundedCornerShape(VerseRadius.pill),
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        expanded = itemListState.shouldExpandFAB(),
                    )
                }
            },
        ) { contentPadding ->
            val topPadding = contentPadding.calculateTopPadding()

            PullRefresh(
                refreshing = state.isRefreshingData,
                onRefresh = onRefresh,
                enabled = !isAnySelected,
                indicatorPadding = PaddingValues(top = topPadding),
            ) {
                val layoutDirection = LocalLayoutDirection.current
                FastScrollLazyVerticalGrid(
                    modifier = Modifier.fillMaxHeight(),
                    state = itemListState,
                    columns = if (gridSize == 0) GridCells.Adaptive(128.dp) else GridCells.Fixed(gridSize),
                    contentPadding = PaddingValues(
                        start = GRID_PADDING + contentPadding.calculateStartPadding(layoutDirection),
                        end = GRID_PADDING + contentPadding.calculateEndPadding(layoutDirection),
                        // Clearance for the floating Start pill so
                        // the ratings card at the page bottom can
                        // scroll fully above it instead of hiding
                        // under it.
                        bottom = contentPadding.calculateBottomPadding() + 96.dp,
                    ),
                ) {
                    item(
                        key = EntryScreenItem.INFO_BOX,
                        contentType = EntryScreenItem.INFO_BOX,
                        span = { GridItemSpan(maxLineSpan) },
                    ) {
                        AnimeWorkHeader(
                            state = state,
                            nextUpdate = nextUpdate,
                            onCoverClicked = onCoverClicked,
                            onTagSearch = onTagSearch,
                            onAddToLibraryClicked = onAddToLibraryClicked,
                            primaryLabel = primary.label,
                            primaryIcon = primary.icon,
                            onPrimary = primary.onClick,
                            moreItems = moreItems,
                            onSearch = onSearch,
                            // With zero items the empty state below owns the
                            // single Refresh; the synopsis stays quiet.
                            onRefresh = onRefresh.takeIf {
                                when (state.anime.fetchType) {
                                    FetchType.Seasons -> state.seasons.isNotEmpty()
                                    FetchType.Episodes -> state.episodes.isNotEmpty()
                                }
                            },
                            appBarPadding = topPadding,
                            modifier = Modifier.ignorePadding(offsetGridPaddingPx),
                            onOpenDownloadSheet = onOpenDownloadSheet,
                            onFindInOtherSources = onFindInOtherSources,
                        )
                    }

                    if (identityMetadata?.related.orEmpty().isNotEmpty()) {
                        item(
                            key = "work_franchise_section",
                            contentType = "work_franchise_section",
                            span = { GridItemSpan(maxLineSpan) },
                        ) {
                            WorkFranchiseSection(
                                metadata = identityMetadata,
                                onFranchiseClick = onFranchiseClick,
                                modifier = Modifier.ignorePadding(offsetGridPaddingPx),
                                selfTitle = state.anime.title,
                                selfCoverUrl = state.anime.thumbnailUrl,
                                excludedNormalizedTitles = sourceRelationTitles(state),
                            )
                        }
                    }

                    item(
                        key = EntryScreenItem.ITEM_HEADER,
                        contentType = EntryScreenItem.ITEM_HEADER,
                        span = { GridItemSpan(maxLineSpan) },
                    ) {
                        // Missing numbers are counted on the full list, so
                        // filters never invent or hide gaps.
                        val missingCount = remember(state) {
                            when (state.anime.fetchType) {
                                FetchType.Seasons ->
                                    state.seasons
                                        .map { it.seasonAnime.anime.seasonNumber }
                                        .missingEntriesCount()

                                FetchType.Episodes ->
                                    state.episodes
                                        .map { it.episode.episodeNumber }
                                        .missingEntriesCount()
                            }
                        }
                        ItemHeader(
                            enabled = !isAnySelected,
                            itemCount = when (state.anime.fetchType) {
                                FetchType.Seasons -> seasons.size
                                FetchType.Episodes -> episodes.size
                            },
                            totalCount = when (state.anime.fetchType) {
                                FetchType.Seasons -> state.seasons.size
                                FetchType.Episodes -> state.episodes.size
                            },
                            missingItemsCount = missingCount,
                            onClick = onFilterClicked,
                            isManga = false,
                            fetchType = state.anime.fetchType,
                            sortLabel = when (state.anime.fetchType) {
                                FetchType.Seasons -> entrySortLabel(
                                    sorting = state.anime.seasonSorting,
                                    descending = state.anime.seasonSortDescending(),
                                    isManga = false,
                                    isSeasons = true,
                                )

                                FetchType.Episodes -> entrySortLabel(
                                    sorting = state.anime.sorting,
                                    descending = state.anime.sortDescending(),
                                    isManga = false,
                                )
                            },
                            onSortToggle = onSortToggle,
                            onDownloadClicked = onDownloadActionClicked,
                            showSelectHint = episodes.isNotEmpty() && !isAnySelected,
                            modifier = Modifier
                                .ignorePadding(offsetGridPaddingPx)
                                .padding(top = VerseSpacing.sectionGap),
                        )
                    }

                    if (state.itemsFetchError != null &&
                        (state.episodes.isNotEmpty() || state.seasons.isNotEmpty())
                    ) {
                        item(
                            key = "items_fetch_error",
                            contentType = "items_fetch_error",
                            span = { GridItemSpan(maxLineSpan) },
                        ) {
                            WorkItemsFailureState(
                                error = state.itemsFetchError!!,
                                isManga = false,
                                isRefreshing = state.isRefreshingData,
                                onRetry = onRefresh,
                                onFindInOtherSources = onFindInOtherSources,
                                onVerifyInSource = onVerifyInSource,
                                modifier = Modifier.ignorePadding(offsetGridPaddingPx),
                            )
                        }
                    }

                    when (state.anime.fetchType) {
                        FetchType.Seasons -> {
                            if (seasons.isEmpty()) {
                                item(
                                    key = "seasons_empty",
                                    contentType = "seasons_empty",
                                    span = { GridItemSpan(maxLineSpan) },
                                ) {
                                    AnimeSeasonsEmptyState(
                                        state = state,
                                        onRefresh = onRefresh,
                                        onClearFilters = onClearFilters,
                                        modifier = Modifier.ignorePadding(offsetGridPaddingPx),
                                        onFindInOtherSources = onFindInOtherSources,
                                        onVerifyInSource = onVerifyInSource,
                                    )
                                }
                            } else {
                                sharedSeasons(
                                    anime = state.anime,
                                    seasons = seasons,
                                    containerHeight = containerHeightPx - toolbarHeight,
                                    onSeasonClicked = onSeasonClicked,
                                    onClickContinueWatching = onClickContinueWatching,
                                    listItemModifier = Modifier.ignorePadding(offsetGridPaddingPx),
                                )
                            }
                        }

                        FetchType.Episodes -> {
                            if (state.airingTime > 0L) {
                                item(
                                    key = EntryScreenItem.AIRING_TIME,
                                    contentType = EntryScreenItem.AIRING_TIME,
                                    span = { GridItemSpan(maxLineSpan) },
                                ) {
                                    var timer by remember(state.airingTime) {
                                        mutableLongStateOf(state.airingTime)
                                    }
                                    LaunchedEffect(key1 = timer) {
                                        if (timer > 0L) {
                                            delay(1000L)
                                            timer -= 1000L
                                        }
                                    }
                                    if (timer > 0L &&
                                        showNextEpisodeAirTime &&
                                        state.anime.status.toInt() != SAnime.COMPLETED
                                    ) {
                                        NextEpisodeAiringListItem(
                                            title = if (state.airingEpisodeNumber > 0) {
                                                stringResource(
                                                    AYMR.strings.display_mode_episode,
                                                    formatEpisodeNumber(state.airingEpisodeNumber),
                                                )
                                            } else {
                                                stringResource(MR.strings.verse_work_episode_fallback)
                                            },
                                            date = stringResource(
                                                MR.strings.verse_work_airing_in,
                                                formatTime(timer, useDayFormat = true),
                                            ),
                                            modifier = Modifier.ignorePadding(offsetGridPaddingPx),
                                        )
                                    }
                                }
                            }

                            if (episodes.isEmpty()) {
                                item(
                                    key = "episodes_empty",
                                    contentType = "episodes_empty",
                                    span = { GridItemSpan(maxLineSpan) },
                                ) {
                                    AnimeEpisodesEmptyState(
                                        state = state,
                                        onRefresh = onRefresh,
                                        onClearFilters = onClearFilters,
                                        modifier = Modifier.ignorePadding(offsetGridPaddingPx),
                                        onFindInOtherSources = onFindInOtherSources,
                                        onVerifyInSource = onVerifyInSource,
                                    )
                                }
                            } else {
                                item(
                                    key = "episodes_belt",
                                    contentType = "episodes_belt",
                                    span = { GridItemSpan(maxLineSpan) },
                                ) {
                                    // Bounded inner-scroll belt, same
                                    // as chapters: about ten rows
                                    // visible inside the frame, the
                                    // rest scroll inside it. Starts
                                    // at the next unseen episode.
                                    val beltState = rememberLazyGridState()
                                    var beltPositioned by rememberSaveable {
                                        mutableStateOf(false)
                                    }
                                    val nextUnseenId = state.nextUnseenEpisode?.id
                                    LaunchedEffect(listItem, nextUnseenId) {
                                        if (!beltPositioned && listItem.isNotEmpty()) {
                                            val nextIndex = listItem.indexOfFirst {
                                                it is EpisodeList.Item && it.id == nextUnseenId
                                            }
                                            if (nextIndex > 2) {
                                                beltState.scrollToItem(nextIndex - 2)
                                            }
                                            beltPositioned = true
                                        }
                                    }
                                    WorkItemsBelt(
                                        itemCount = listItem.size,
                                        estimatedRowHeight = if (
                                            state.showPreviews || state.showSummaries
                                        ) {
                                            112.dp
                                        } else {
                                            72.dp
                                        },
                                        modifier = Modifier.ignorePadding(offsetGridPaddingPx),
                                    ) {
                                        LazyVerticalGrid(
                                            columns = GridCells.Fixed(1),
                                            state = beltState,
                                            modifier = Modifier.fillMaxSize(),
                                            contentPadding = PaddingValues(vertical = 6.dp),
                                        ) {
                                            sharedEpisodeItems(
                                                anime = state.anime,
                                                episodes = listItem,
                                                nextUnseenId = nextUnseenId,
                                                isAnyEpisodeSelected = episodes.fastAny {
                                                    it.selected
                                                },
                                                showSummaries = state.showSummaries,
                                                showPreviews = state.showPreviews,
                                                episodeSwipeStartAction = episodeSwipeStartAction,
                                                episodeSwipeEndAction = episodeSwipeEndAction,
                                                onEpisodeClicked = onEpisodeClicked,
                                                onDownloadEpisode = onDownloadEpisode,
                                                onEpisodeSelected = onEpisodeSelected,
                                                onEpisodeSwipe = onEpisodeSwipe,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item(
                        key = "verse_recap_card",
                        contentType = "verse_recap_card",
                        span = { GridItemSpan(maxLineSpan) },
                    ) {
                        RecapEntryCard(
                            state = state,
                            modifier = Modifier.ignorePadding(offsetGridPaddingPx),
                        )
                        PartyEntryCard(
                            createContext = PartyCreateContext(
                                kind = PartyLogic.KIND_ANIME,
                                workKey = VerseWorkKey.forWork(
                                    state.anime.anilistId,
                                    state.anime.title,
                                    "anime",
                                ),
                                title = state.anime.title,
                                chapter = 1.0,
                                // Owner policy: adult only on
                                // explicit hentai signals;
                                // mature/ecchi/unknown allowed.
                                isAdult = PartyLogic
                                    .explicitHentaiIsAdult(
                                        genres = state.anime.genre
                                            .orEmpty(),
                                        metadataGenres = state
                                            .metadata?.genres
                                            .orEmpty(),
                                        metadataAdult = state
                                            .metadata?.isAdult,
                                        metadataConfidence = state
                                            .metadata
                                            ?.matchConfidence ?: 0,
                                        sourceIsNsfw = rememberAnimeSourceIsNsfw(state.source.id),
                                    ),
                                myChapter = state.episodes
                                    .map { it.episode }
                                    .filter {
                                        it.seen || it.lastSecondSeen > 0L
                                    }
                                    .maxOfOrNull { it.episodeNumber }
                                    ?.takeIf { it > 0.0 },
                                entryGenres = state.anime.genre.orEmpty(),
                                anilistId = state.anime.anilistId,
                                sourceId = state.anime.source,
                                entryUrl = state.anime.url,
                                metadataSettled = state.verseSocialResolved,
                                sourceIsNsfw = rememberAnimeSourceIsNsfw(state.source.id),
                                metadataGenres = state.metadata?.genres.orEmpty(),
                                metadataIsAdult = state.metadata?.isAdult == true,
                                metadataConfidence = state.metadata?.matchConfidence ?: 0,
                            ),
                        )
                    }

                    // Source relations and related stay below the
                    // episode belt; franchise sits above it and
                    // characters ride in the header under the story.
                    // Franchise and related are identity
                    // claims: they render only for an exact (confidence
                    // 3) match, and each section hides itself for a
                    // explicit entry below ALL (see
                    // explicitEnrichmentHidden above). Source relations
                    // below are source data and always render.
                    if (state.relatedAnime.isNotEmpty()) {
                        item(
                            key = "related_on_source",
                            contentType = "related_on_source",
                            span = { GridItemSpan(maxLineSpan) },
                        ) {
                            Column(modifier = Modifier.ignorePadding(offsetGridPaddingPx)) {
                                WorkSectionHeader(
                                    title = stringResource(MR.strings.verse_work_related_on_source),
                                )
                                RelatedAnimeRows(
                                    relations = state.relatedAnime,
                                    displayMode = relatedAnimeDisplayMode,
                                    onRelatedClick = onRelatedAnimeClicked,
                                    onRelatedLongClick = onRelatedAnimeLongClicked,
                                )
                            }
                        }
                    }

                    if (identityMetadata?.related.orEmpty().isNotEmpty()) {
                        item(
                            key = "work_related_section",
                            contentType = "work_related_section",
                            span = { GridItemSpan(maxLineSpan) },
                        ) {
                            WorkRelatedSection(
                                metadata = identityMetadata,
                                onRelatedClick = onRelatedClick,
                                modifier = Modifier.ignorePadding(offsetGridPaddingPx),
                                excludedNormalizedTitles = sourceRelationTitles(state),
                            )
                        }
                    }

                    if (state.metadataUnmatched) {
                        item(
                            key = "manual_match_prompt",
                            contentType = "manual_match_prompt",
                            span = { GridItemSpan(maxLineSpan) },
                        ) {
                            WorkManualMatchPrompt(
                                onFindClick = onManualMatchClick,
                                modifier = Modifier.ignorePadding(offsetGridPaddingPx),
                            )
                        }
                    }

                    // Ratings are provider enrichment too: a
                    // explicit entry below ALL offers no AniList
                    // score display and no rating or list writes.
                    if (!explicitEnrichmentHidden) {
                        item(
                            key = "verse_social_section",
                            contentType = "verse_social_section",
                            span = { GridItemSpan(maxLineSpan) },
                        ) {
                            VerseSocialSection(
                                ratingState = state.verseRating,
                                isSignedIn = state.verseSignedIn,
                                lists = state.verseLists,
                                ratingsAvailable = state.verseAnilistId != null ||
                                    !state.verseSocialResolved,
                                ratingsRetryable = state.verseMetadataFailed || jikanOnlyIdentity,
                                ratingsLoadFailed = state.verseMetadataFailed,
                                onRetryRatings = onVerseRetryRatings,
                                loadGeneration = state.verseSocialGeneration,
                                onRate = onVerseRate,
                                onAddToList = onVerseAddToList,
                                onCreateListAndAdd = onVerseCreateListAndAdd,
                                onSignInClick = onVerseSignInClick,
                                modifier = Modifier
                                    .ignorePadding(offsetGridPaddingPx)
                                    .padding(bottom = VerseSpacing.sectionGap),
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnimeScreenLargeImpl(
    state: AnimeScreenModel.State.Success,
    snackbarHostState: SnackbarHostState,
    nextUpdate: Instant?,
    episodeSwipeStartAction: LibraryPreferences.EpisodeSwipeAction,
    episodeSwipeEndAction: LibraryPreferences.EpisodeSwipeAction,
    showNextEpisodeAirTime: Boolean,
    alwaysUseExternalPlayer: Boolean,
    navigateUp: () -> Unit,
    onEpisodeClicked: (Episode, Boolean) -> Unit,
    onDownloadEpisode: ((List<EpisodeList.Item>, EpisodeDownloadAction) -> Unit)?,
    onAddToLibraryClicked: () -> Unit,
    onTrackingClicked: (() -> Unit)?,
    onTagSearch: (String) -> Unit,
    onFilterButtonClicked: () -> Unit,
    onRefresh: () -> Unit,
    onContinueWatching: () -> Unit,
    onSearch: (query: String, global: Boolean) -> Unit,
    onCoverClicked: () -> Unit,
    onDownloadActionClicked: ((DownloadAction) -> Unit)?,
    onEditCategoryClicked: (() -> Unit)?,
    onEditIntervalClicked: (() -> Unit)?,
    onMigrateClicked: (() -> Unit)?,
    changeAnimeSkipIntro: (() -> Unit)?,
    onSettingsClicked: (() -> Unit)?,
    onMultiBookmarkClicked: (List<Episode>, bookmarked: Boolean) -> Unit,
    onMultiFillermarkClicked: (List<Episode>, fillermarked: Boolean) -> Unit,
    onMultiMarkAsSeenClicked: (List<Episode>, markAsSeen: Boolean) -> Unit,
    onMarkPreviousAsSeenClicked: (Episode) -> Unit,
    onMultiDeleteClicked: (List<Episode>) -> Unit,
    onEpisodeSwipe: (EpisodeList.Item, LibraryPreferences.EpisodeSwipeAction) -> Unit,
    onEpisodeSelected: (EpisodeList.Item, Boolean, Boolean, Boolean) -> Unit,
    onAllEpisodeSelected: (Boolean) -> Unit,
    onInvertSelection: () -> Unit,
    onFranchiseClick: (RelatedWork) -> Unit = {},
    onRelatedClick: (RelatedWork) -> Unit = {},
    onSortToggle: () -> Unit = {},
    onClearFilters: () -> Unit = {},
    onFindInOtherSources: () -> Unit = {},
    onVerifyInSource: (() -> Unit)? = null,
    onVerseRate: (score: Int?, reaction: String?) -> Unit = { _, _ -> },
    onVerseRetryRatings: () -> Unit = {},
    onVerseAddToList: (listId: String) -> Unit = {},
    onVerseCreateListAndAdd: (title: String, visibility: String) -> Unit = { _, _ -> },
    onVerseSignInClick: () -> Unit = {},
    onManualMatchClick: () -> Unit = {},
    onSeasonClicked: (SeasonAnime) -> Unit,
    onClickContinueWatching: ((SeasonAnime) -> Unit)?,
    onRelatedAnimeClicked: (Anime) -> Unit,
    onRelatedAnimeLongClicked: (Anime) -> Unit,
    relatedAnimeDisplayMode: LibraryDisplayMode,
    onOpenDownloadSheet: (() -> Unit)? = null,
) {
    val layoutDirection = LocalLayoutDirection.current
    val density = LocalDensity.current

    val seasons = remember(state) { state.processedSeasons }
    val episodes = remember(state) { state.processedEpisodes }
    val listItem = remember(state) { state.episodeListItems }
    val primary = rememberAnimePrimary(
        state = state,
        seasons = seasons,
        onContinueWatching = onContinueWatching,
        onEpisodeClicked = onEpisodeClicked,
        onSeasonClicked = onSeasonClicked,
        onClickContinueWatching = onClickContinueWatching,
        onRefresh = onRefresh,
        onClearFilters = onClearFilters,
        onFindInOtherSources = onFindInOtherSources,
    )
    val moreItems = rememberAnimeMoreItems(
        onTrackingClicked = onTrackingClicked,
        onEditCategoryClicked = onEditCategoryClicked,
        onEditIntervalClicked = onEditIntervalClicked,
        onRefresh = onRefresh,
        onMigrateClicked = onMigrateClicked,
        onSettingsClicked = onSettingsClicked,
        changeAnimeSkipIntro = changeAnimeSkipIntro,
    )

    val isAnySelected by remember {
        derivedStateOf {
            episodes.fastAny { it.selected }
        }
    }

    val insetPadding = WindowInsets.systemBars.only(WindowInsetsSides.Horizontal).asPaddingValues()
    var topBarHeight by remember { mutableIntStateOf(0) }
    val offsetGridPaddingPx = with(density) { GRID_PADDING.roundToPx() }
    val gridSize = remember(state.anime) { state.anime.seasonDisplayGridSize }

    val itemListState = rememberSaveable(saver = LazyGridState.Saver) { LazyGridState() }

    // Same provider-enrichment gate as the phone layout: below
    // ALL a explicit entry shows no ratings section and no
    // related artwork; a Jikan-only identity keeps ratings
    // retryable so AniList is retried after its cooldown.
    val showAdult = rememberShowAdultContent()
    val identityMetadata = state.metadata?.takeIf { it.matchConfidence == 3 }
    val explicitEnrichmentHidden = !showAdult &&
        AdultPolicy.isExplicitHentai(
            entryGenres = state.anime.genre,
            metadataGenres = identityMetadata?.genres,
            metadataIsAdult = identityMetadata?.isAdult ?: false,
            metadataConfidence = identityMetadata?.matchConfidence ?: 0,
            sourceIsNsfw = rememberAnimeSourceIsNsfw(state.source.id),
        )
    val jikanOnlyIdentity = identityMetadata != null && identityMetadata.anilistId == null

    BackHandler(onBack = {
        if (isAnySelected) {
            onAllEpisodeSelected(false)
        } else {
            navigateUp()
        }
    })

    BoxWithConstraints {
        val density = LocalDensity.current
        val containerHeightPx = with(density) { this@BoxWithConstraints.maxHeight.roundToPx() }
        Scaffold(
            topBar = {
                val selectedChapterCount = remember(episodes) {
                    episodes.count { it.selected }
                }
                EntryToolbar(
                    modifier = Modifier.onSizeChanged { topBarHeight = it.height },
                    title = state.anime.title,
                    navigateUp = navigateUp,
                    onCancelActionMode = { onAllEpisodeSelected(false) },
                    actionModeCounter = selectedChapterCount,
                    onSelectAll = { onAllEpisodeSelected(true) },
                    onInvertSelection = { onInvertSelection() },
                    titleAlphaProvider = { 1f },
                    backgroundAlphaProvider = { 1f },
                )
            },
            bottomBar = {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.BottomEnd,
                ) {
                    val selectedEpisodes = remember(episodes) {
                        episodes.filter { it.selected }
                    }
                    SharedAnimeBottomActionMenu(
                        selected = selectedEpisodes,
                        onEpisodeClicked = onEpisodeClicked,
                        onMultiBookmarkClicked = onMultiBookmarkClicked,
                        onMultiFillermarkClicked = onMultiFillermarkClicked,
                        onMultiMarkAsSeenClicked = onMultiMarkAsSeenClicked,
                        onMarkPreviousAsSeenClicked = onMarkPreviousAsSeenClicked,
                        onDownloadEpisode = onDownloadEpisode,
                        onMultiDeleteClicked = onMultiDeleteClicked,
                        fillFraction = 0.5f,
                        alwaysUseExternalPlayer = alwaysUseExternalPlayer,
                    )
                }
            },
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            // No floating button on tablets: the Watch button stays visible
            // in the side panel, so a second primary would only duplicate it.
        ) { contentPadding ->
            PullRefresh(
                refreshing = state.isRefreshingData,
                onRefresh = onRefresh,
                enabled = !isAnySelected,
                indicatorPadding = PaddingValues(
                    start = insetPadding.calculateStartPadding(layoutDirection),
                    top = with(density) { topBarHeight.toDp() },
                    end = insetPadding.calculateEndPadding(layoutDirection),
                ),
            ) {
                TwoPanelBox(
                    modifier = Modifier.padding(
                        start = contentPadding.calculateStartPadding(layoutDirection),
                        end = contentPadding.calculateEndPadding(layoutDirection),
                    ),
                    startContent = {
                        Column(
                            modifier = Modifier
                                .verticalScroll(rememberSaveable(saver = ScrollState.Saver) { ScrollState(0) })
                                .padding(bottom = contentPadding.calculateBottomPadding()),
                        ) {
                            AnimeWorkHeader(
                                state = state,
                                nextUpdate = nextUpdate,
                                onCoverClicked = onCoverClicked,
                                onTagSearch = onTagSearch,
                                onAddToLibraryClicked = onAddToLibraryClicked,
                                primaryLabel = primary.label,
                                primaryIcon = primary.icon,
                                onPrimary = primary.onClick,
                                moreItems = moreItems,
                                onSearch = onSearch,
                                onRefresh = onRefresh.takeIf {
                                    when (state.anime.fetchType) {
                                        FetchType.Seasons -> state.seasons.isNotEmpty()
                                        FetchType.Episodes -> state.episodes.isNotEmpty()
                                    }
                                },
                                appBarPadding = contentPadding.calculateTopPadding(),
                                onOpenDownloadSheet = onOpenDownloadSheet,
                                onFindInOtherSources = onFindInOtherSources,
                            )
                            // Same section order as the phone layout:
                            // characters ride in the header under the
                            // story; then franchise, related, ratings. Identity sections render
                            // only at confidence 3 and hide themselves
                            // for a explicit entry below ALL.
                            if (identityMetadata?.related.orEmpty().isNotEmpty()) {
                                WorkFranchiseSection(
                                    metadata = identityMetadata,
                                    onFranchiseClick = onFranchiseClick,
                                    selfTitle = state.anime.title,
                                    selfCoverUrl = state.anime.thumbnailUrl,
                                    excludedNormalizedTitles = sourceRelationTitles(state),
                                )
                            }
                            if (state.relatedAnime.isNotEmpty()) {
                                WorkSectionHeader(
                                    title = stringResource(MR.strings.verse_work_related_on_source),
                                )
                                RelatedAnimeRows(
                                    relations = state.relatedAnime,
                                    displayMode = relatedAnimeDisplayMode,
                                    onRelatedClick = onRelatedAnimeClicked,
                                    onRelatedLongClick = onRelatedAnimeLongClicked,
                                )
                            }
                            if (identityMetadata?.related.orEmpty().isNotEmpty()) {
                                WorkRelatedSection(
                                    metadata = identityMetadata,
                                    onRelatedClick = onRelatedClick,
                                    excludedNormalizedTitles = sourceRelationTitles(state),
                                )
                            }
                            if (state.metadataUnmatched) {
                                WorkManualMatchPrompt(onFindClick = onManualMatchClick)
                            }
                            if (!explicitEnrichmentHidden) {
                                VerseSocialSection(
                                    ratingState = state.verseRating,
                                    isSignedIn = state.verseSignedIn,
                                    lists = state.verseLists,
                                    ratingsAvailable = state.verseAnilistId != null ||
                                        !state.verseSocialResolved,
                                    ratingsRetryable = state.verseMetadataFailed ||
                                        jikanOnlyIdentity,
                                    ratingsLoadFailed = state.verseMetadataFailed,
                                    onRetryRatings = onVerseRetryRatings,
                                    loadGeneration = state.verseSocialGeneration,
                                    onRate = onVerseRate,
                                    onAddToList = onVerseAddToList,
                                    onCreateListAndAdd = onVerseCreateListAndAdd,
                                    onSignInClick = onVerseSignInClick,
                                )
                            }
                            RecapEntryCard(state = state)
                            PartyEntryCard(
                                createContext = PartyCreateContext(
                                    kind = PartyLogic.KIND_ANIME,
                                    workKey = VerseWorkKey.forWork(
                                        state.anime.anilistId,
                                        state.anime.title,
                                        "anime",
                                    ),
                                    title = state.anime.title,
                                    chapter = 1.0,
                                    // Owner policy: adult only on
                                    // explicit hentai signals;
                                    // mature/ecchi/unknown allowed.
                                    isAdult = PartyLogic
                                        .explicitHentaiIsAdult(
                                            genres = state.anime.genre
                                                .orEmpty(),
                                            metadataGenres = state
                                                .metadata?.genres
                                                .orEmpty(),
                                            metadataAdult = state
                                                .metadata?.isAdult,
                                            metadataConfidence = state
                                                .metadata
                                                ?.matchConfidence ?: 0,
                                            sourceIsNsfw = rememberAnimeSourceIsNsfw(state.source.id),
                                        ),
                                    myChapter = state.episodes
                                        .map { it.episode }
                                        .filter {
                                            it.seen || it.lastSecondSeen > 0L
                                        }
                                        .maxOfOrNull { it.episodeNumber }
                                        ?.takeIf { it > 0.0 },
                                    entryGenres = state.anime.genre.orEmpty(),
                                    anilistId = state.anime.anilistId,
                                    sourceId = state.anime.source,
                                    entryUrl = state.anime.url,
                                    metadataSettled = state.verseSocialResolved,
                                    sourceIsNsfw = rememberAnimeSourceIsNsfw(state.source.id),
                                    metadataGenres = state.metadata?.genres.orEmpty(),
                                    metadataIsAdult = state.metadata?.isAdult == true,
                                    metadataConfidence = state.metadata?.matchConfidence ?: 0,
                                ),
                            )
                            Spacer(modifier = Modifier.height(VerseSpacing.sectionGap))
                        }
                    },
                    endContent = {
                        FastScrollLazyVerticalGrid(
                            modifier = Modifier.fillMaxHeight(),
                            state = itemListState,
                            columns = if (gridSize == 0) GridCells.Adaptive(128.dp) else GridCells.Fixed(gridSize),
                            contentPadding = PaddingValues(
                                start = GRID_PADDING,
                                end = GRID_PADDING,
                                top = contentPadding.calculateTopPadding(),
                                bottom = contentPadding.calculateBottomPadding(),
                            ),
                        ) {
                            item(
                                key = EntryScreenItem.ITEM_HEADER,
                                contentType = EntryScreenItem.ITEM_HEADER,
                                span = { GridItemSpan(maxLineSpan) },
                            ) {
                                val missingCount = remember(state) {
                                    when (state.anime.fetchType) {
                                        FetchType.Seasons ->
                                            state.seasons
                                                .map { it.seasonAnime.anime.seasonNumber }
                                                .missingEntriesCount()

                                        FetchType.Episodes ->
                                            state.episodes
                                                .map { it.episode.episodeNumber }
                                                .missingEntriesCount()
                                    }
                                }
                                ItemHeader(
                                    enabled = !isAnySelected,
                                    itemCount = when (state.anime.fetchType) {
                                        FetchType.Seasons -> seasons.size
                                        FetchType.Episodes -> episodes.size
                                    },
                                    totalCount = when (state.anime.fetchType) {
                                        FetchType.Seasons -> state.seasons.size
                                        FetchType.Episodes -> state.episodes.size
                                    },
                                    missingItemsCount = missingCount,
                                    onClick = onFilterButtonClicked,
                                    isManga = false,
                                    fetchType = state.anime.fetchType,
                                    sortLabel = when (state.anime.fetchType) {
                                        FetchType.Seasons -> entrySortLabel(
                                            sorting = state.anime.seasonSorting,
                                            descending = state.anime.seasonSortDescending(),
                                            isManga = false,
                                            isSeasons = true,
                                        )

                                        FetchType.Episodes -> entrySortLabel(
                                            sorting = state.anime.sorting,
                                            descending = state.anime.sortDescending(),
                                            isManga = false,
                                        )
                                    },
                                    onSortToggle = onSortToggle,
                                    onDownloadClicked = onDownloadActionClicked,
                                    showSelectHint = episodes.isNotEmpty() && !isAnySelected,
                                    modifier = Modifier.ignorePadding(offsetGridPaddingPx),
                                )
                            }

                            if (state.itemsFetchError != null &&
                                (state.episodes.isNotEmpty() || state.seasons.isNotEmpty())
                            ) {
                                item(
                                    key = "items_fetch_error",
                                    contentType = "items_fetch_error",
                                    span = { GridItemSpan(maxLineSpan) },
                                ) {
                                    WorkItemsFailureState(
                                        error = state.itemsFetchError!!,
                                        isManga = false,
                                        isRefreshing = state.isRefreshingData,
                                        onRetry = onRefresh,
                                        onFindInOtherSources = onFindInOtherSources,
                                        onVerifyInSource = onVerifyInSource,
                                        modifier = Modifier.ignorePadding(offsetGridPaddingPx),
                                    )
                                }
                            }

                            when (state.anime.fetchType) {
                                FetchType.Seasons -> {
                                    if (seasons.isEmpty()) {
                                        item(
                                            key = "seasons_empty",
                                            contentType = "seasons_empty",
                                            span = { GridItemSpan(maxLineSpan) },
                                        ) {
                                            AnimeSeasonsEmptyState(
                                                state = state,
                                                onRefresh = onRefresh,
                                                onClearFilters = onClearFilters,
                                                modifier = Modifier.ignorePadding(offsetGridPaddingPx),
                                                onFindInOtherSources = onFindInOtherSources,
                                                onVerifyInSource = onVerifyInSource,
                                            )
                                        }
                                    } else {
                                        sharedSeasons(
                                            anime = state.anime,
                                            seasons = seasons,
                                            containerHeight = containerHeightPx - topBarHeight,
                                            onSeasonClicked = onSeasonClicked,
                                            onClickContinueWatching = onClickContinueWatching,
                                            listItemModifier = Modifier.ignorePadding(offsetGridPaddingPx),
                                        )
                                    }
                                }

                                FetchType.Episodes -> {
                                    if (state.airingTime > 0L) {
                                        item(
                                            key = EntryScreenItem.AIRING_TIME,
                                            contentType = EntryScreenItem.AIRING_TIME,
                                        ) {
                                            var timer by remember(state.airingTime) {
                                                mutableLongStateOf(state.airingTime)
                                            }
                                            LaunchedEffect(key1 = timer) {
                                                if (timer > 0L) {
                                                    delay(1000L)
                                                    timer -= 1000L
                                                }
                                            }
                                            if (timer > 0L &&
                                                showNextEpisodeAirTime &&
                                                state.anime.status.toInt() != SAnime.COMPLETED
                                            ) {
                                                NextEpisodeAiringListItem(
                                                    title = if (state.airingEpisodeNumber > 0) {
                                                        stringResource(
                                                            AYMR.strings.display_mode_episode,
                                                            formatEpisodeNumber(state.airingEpisodeNumber),
                                                        )
                                                    } else {
                                                        stringResource(MR.strings.verse_work_episode_fallback)
                                                    },
                                                    date = stringResource(
                                                        MR.strings.verse_work_airing_in,
                                                        formatTime(timer, useDayFormat = true),
                                                    ),
                                                    modifier = Modifier.ignorePadding(offsetGridPaddingPx),
                                                )
                                            }
                                        }
                                    }

                                    if (episodes.isEmpty()) {
                                        item(
                                            key = "episodes_empty",
                                            contentType = "episodes_empty",
                                            span = { GridItemSpan(maxLineSpan) },
                                        ) {
                                            AnimeEpisodesEmptyState(
                                                state = state,
                                                onRefresh = onRefresh,
                                                onClearFilters = onClearFilters,
                                                modifier = Modifier.ignorePadding(offsetGridPaddingPx),
                                                onFindInOtherSources = onFindInOtherSources,
                                                onVerifyInSource = onVerifyInSource,
                                            )
                                        }
                                    } else {
                                        sharedEpisodeItems(
                                            anime = state.anime,
                                            episodes = listItem,
                                            nextUnseenId = state.nextUnseenEpisode?.id,
                                            isAnyEpisodeSelected = episodes.fastAny { it.selected },
                                            showSummaries = state.showSummaries,
                                            showPreviews = state.showPreviews,
                                            episodeSwipeStartAction = episodeSwipeStartAction,
                                            episodeSwipeEndAction = episodeSwipeEndAction,
                                            onEpisodeClicked = onEpisodeClicked,
                                            onDownloadEpisode = onDownloadEpisode,
                                            onEpisodeSelected = onEpisodeSelected,
                                            onEpisodeSwipe = onEpisodeSwipe,
                                            itemModifier = Modifier.ignorePadding(offsetGridPaddingPx),
                                        )
                                    }
                                }
                            }
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun SharedAnimeBottomActionMenu(
    selected: List<EpisodeList.Item>,
    onEpisodeClicked: (Episode, Boolean) -> Unit,
    onMultiBookmarkClicked: (List<Episode>, bookmarked: Boolean) -> Unit,
    onMultiFillermarkClicked: (List<Episode>, fillermarked: Boolean) -> Unit,
    onMultiMarkAsSeenClicked: (List<Episode>, markAsSeen: Boolean) -> Unit,
    onMarkPreviousAsSeenClicked: (Episode) -> Unit,
    onDownloadEpisode: ((List<EpisodeList.Item>, EpisodeDownloadAction) -> Unit)?,
    onMultiDeleteClicked: (List<Episode>) -> Unit,
    fillFraction: Float,
    alwaysUseExternalPlayer: Boolean,
    modifier: Modifier = Modifier,
) {
    EntryBottomActionMenu(
        visible = selected.isNotEmpty(),
        modifier = modifier.fillMaxWidth(fillFraction),
        onBookmarkClicked = {
            onMultiBookmarkClicked.invoke(selected.fastMap { it.episode }, true)
        }.takeIf { selected.fastAny { !it.episode.bookmark } },
        onRemoveBookmarkClicked = {
            onMultiBookmarkClicked.invoke(selected.fastMap { it.episode }, false)
        }.takeIf { selected.fastAll { it.episode.bookmark } },
        onFillermarkClicked = {
            onMultiFillermarkClicked.invoke(selected.fastMap { it.episode }, true)
        }.takeIf { selected.fastAny { !it.episode.fillermark } },
        onRemoveFillermarkClicked = {
            onMultiFillermarkClicked.invoke(selected.fastMap { it.episode }, false)
        }.takeIf { selected.fastAll { it.episode.fillermark } },
        onMarkAsViewedClicked = {
            onMultiMarkAsSeenClicked(selected.fastMap { it.episode }, true)
        }.takeIf { selected.fastAny { !it.episode.seen } },
        onMarkAsUnviewedClicked = {
            onMultiMarkAsSeenClicked(selected.fastMap { it.episode }, false)
        }.takeIf { selected.fastAny { it.episode.seen || it.episode.lastSecondSeen > 0L } },
        onMarkPreviousAsViewedClicked = {
            onMarkPreviousAsSeenClicked(selected[0].episode)
        }.takeIf { selected.size == 1 },
        onDownloadClicked = {
            onDownloadEpisode!!(selected.toList(), EpisodeDownloadAction.START)
        }.takeIf {
            onDownloadEpisode != null && selected.fastAny { it.downloadState != AnimeDownload.State.DOWNLOADED }
        },
        onDeleteClicked = {
            onMultiDeleteClicked(selected.fastMap { it.episode })
        }.takeIf {
            onDownloadEpisode != null && selected.fastAny { it.downloadState == AnimeDownload.State.DOWNLOADED }
        },
        onExternalClicked = {
            onEpisodeClicked(selected.fastMap { it.episode }.first(), true)
        }.takeIf { !alwaysUseExternalPlayer && selected.size == 1 },
        onInternalClicked = {
            onEpisodeClicked(selected.fastMap { it.episode }.first(), true)
        }.takeIf { alwaysUseExternalPlayer && selected.size == 1 },
        isManga = false,
    )
}

private fun LazyGridScope.sharedSeasons(
    anime: Anime,
    seasons: List<AnimeSeasonItem>,
    containerHeight: Int,
    onSeasonClicked: (SeasonAnime) -> Unit,
    onClickContinueWatching: ((SeasonAnime) -> Unit)?,
    listItemModifier: Modifier = Modifier,
) {
    items(
        items = seasons,
        key = { season -> season.seasonAnime.anime },
        span = { GridItemSpan(if (anime.seasonDisplayGridMode == SeasonDisplayMode.List) maxLineSpan else 1) },
    ) { item ->
        AnimeSeasonListItem(
            anime = anime,
            item = item,
            containerHeight = containerHeight,
            onSeasonClicked = onSeasonClicked,
            onClickContinueWatching = onClickContinueWatching,
            listItemModifier = listItemModifier,
        )
    }
}

private fun LazyGridScope.sharedEpisodeItems(
    anime: Anime,
    episodes: List<EpisodeList>,
    nextUnseenId: Long?,
    isAnyEpisodeSelected: Boolean,
    showSummaries: Boolean,
    showPreviews: Boolean,
    episodeSwipeStartAction: LibraryPreferences.EpisodeSwipeAction,
    episodeSwipeEndAction: LibraryPreferences.EpisodeSwipeAction,
    onEpisodeClicked: (Episode, Boolean) -> Unit,
    onDownloadEpisode: ((List<EpisodeList.Item>, EpisodeDownloadAction) -> Unit)?,
    onEpisodeSelected: (EpisodeList.Item, Boolean, Boolean, Boolean) -> Unit,
    onEpisodeSwipe: (EpisodeList.Item, LibraryPreferences.EpisodeSwipeAction) -> Unit,
    itemModifier: Modifier = Modifier,
) {
    items(
        items = episodes,
        key = { episodeItem ->
            when (episodeItem) {
                is EpisodeList.MissingCount -> "missing-count-${episodeItem.id}"
                is EpisodeList.Item -> "episode-${episodeItem.id}"
            }
        },
        contentType = { EntryScreenItem.ITEM },
        span = { GridItemSpan(maxLineSpan) },
    ) { episodeItem ->
        val haptic = LocalHapticFeedback.current

        when (episodeItem) {
            is EpisodeList.MissingCount -> {
                MissingItemCountListItem(
                    count = episodeItem.count,
                    modifier = itemModifier,
                )
            }

            is EpisodeList.Item -> {
                AnimeEpisodeListItem(
                    title = episodeItem.episode.name.ifBlank {
                        // Never render "Episode -1" for unrecognized numbers.
                        if (episodeItem.episode.isRecognizedNumber) {
                            stringResource(
                                AYMR.strings.display_mode_episode,
                                formatEpisodeNumber(episodeItem.episode.episodeNumber),
                            )
                        } else {
                            stringResource(MR.strings.verse_work_episode_fallback)
                        }
                    },
                    date = relativeDateTimeText(episodeItem.episode.dateUpload),
                    watchProgress = episodeItem.episode.lastSecondSeen
                        .takeIf { !episodeItem.episode.seen && it > 0L }
                        ?.let {
                            stringResource(
                                AYMR.strings.episode_progress,
                                formatTime(it),
                                formatTime(episodeItem.episode.totalSeconds),
                            )
                        },
                    scanlator = episodeItem.episode.scanlator.takeIf { !it.isNullOrBlank() },
                    summary = episodeItem.episode.summary.takeIf { !it.isNullOrBlank() && showSummaries },
                    previewUrl = episodeItem.episode.previewUrl.takeIf { !it.isNullOrBlank() && showPreviews },
                    seen = episodeItem.episode.seen,
                    bookmark = episodeItem.episode.bookmark,
                    fillermark = episodeItem.episode.fillermark,
                    selected = episodeItem.selected,
                    isAnyEpisodeSelected = isAnyEpisodeSelected,
                    downloadIndicatorEnabled = !isAnyEpisodeSelected && !anime.isLocal(),
                    downloadStateProvider = { episodeItem.downloadState },
                    downloadProgressProvider = { episodeItem.downloadProgress },
                    episodeSwipeStartAction = episodeSwipeStartAction,
                    episodeSwipeEndAction = episodeSwipeEndAction,
                    onLongClick = {
                        onEpisodeSelected(episodeItem, !episodeItem.selected, true, true)
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    },
                    onClick = {
                        onEpisodeItemClick(
                            episodeItem = episodeItem,
                            isAnyEpisodeSelected = isAnyEpisodeSelected,
                            onToggleSelection = { onEpisodeSelected(episodeItem, !episodeItem.selected, true, false) },
                            onEpisodeClicked = onEpisodeClicked,
                        )
                    },
                    onDownloadClick = if (onDownloadEpisode != null) {
                        { onDownloadEpisode(listOf(episodeItem), it) }
                    } else {
                        null
                    },
                    onEpisodeSwipe = {
                        onEpisodeSwipe(episodeItem, it)
                    },
                    modifier = itemModifier,
                    episodeNumberLabel = if (episodeItem.episode.isRecognizedNumber) {
                        formatEpisodeNumber(episodeItem.episode.episodeNumber)
                    } else {
                        null
                    },
                    coverUrl = anime.thumbnailUrl,
                    isNextUnseen = episodeItem.id == nextUnseenId,
                )
            }
        }
    }
}

private fun onEpisodeItemClick(
    episodeItem: EpisodeList.Item,
    isAnyEpisodeSelected: Boolean,
    onToggleSelection: (Boolean) -> Unit,
    onEpisodeClicked: (Episode, Boolean) -> Unit,
) {
    when {
        episodeItem.selected -> onToggleSelection(false)
        isAnyEpisodeSelected -> onToggleSelection(true)
        else -> onEpisodeClicked(episodeItem.episode, false)
    }
}

private fun formatTime(milliseconds: Long, useDayFormat: Boolean = false): String {
    return if (useDayFormat) {
        String.format(
            java.util.Locale.US,
            "%02dd %02dh %02dm %02ds",
            TimeUnit.MILLISECONDS.toDays(milliseconds),
            TimeUnit.MILLISECONDS.toHours(milliseconds) -
                TimeUnit.DAYS.toHours(TimeUnit.MILLISECONDS.toDays(milliseconds)),
            TimeUnit.MILLISECONDS.toMinutes(milliseconds) -
                TimeUnit.HOURS.toMinutes(TimeUnit.MILLISECONDS.toHours(milliseconds)),
            TimeUnit.MILLISECONDS.toSeconds(milliseconds) -
                TimeUnit.MINUTES.toSeconds(TimeUnit.MILLISECONDS.toMinutes(milliseconds)),
        )
    } else if (milliseconds > 3600000L) {
        String.format(
            java.util.Locale.US,
            "%d:%02d:%02d",
            TimeUnit.MILLISECONDS.toHours(milliseconds),
            TimeUnit.MILLISECONDS.toMinutes(milliseconds) -
                TimeUnit.HOURS.toMinutes(TimeUnit.MILLISECONDS.toHours(milliseconds)),
            TimeUnit.MILLISECONDS.toSeconds(milliseconds) -
                TimeUnit.MINUTES.toSeconds(TimeUnit.MILLISECONDS.toMinutes(milliseconds)),
        )
    } else {
        String.format(
            java.util.Locale.US,
            "%d:%02d",
            TimeUnit.MILLISECONDS.toMinutes(milliseconds),
            TimeUnit.MILLISECONDS.toSeconds(milliseconds) -
                TimeUnit.MINUTES.toSeconds(TimeUnit.MILLISECONDS.toMinutes(milliseconds)),
        )
    }
}

private val GRID_PADDING = 14.dp
private fun Modifier.ignorePadding(gridPadding: Int) = layout { measurable, constraints ->
    val looseConstraints = constraints.offset(gridPadding * 2, 0)
    val placeable = measurable.measure(looseConstraints)

    layout(placeable.width, placeable.height) {
        placeable.placeRelative(0, 0)
    }
}

/**
 * Normalized titles of the source's own relations. AniList related
 * entries matching one of these are hidden, so a work the source
 * already relates never appears twice on the page.
 */
private fun sourceRelationTitles(state: AnimeScreenModel.State.Success): Set<String> {
    return state.relatedAnime
        .flatMap { it.anime }
        .map { TitleNormalizer.normalize(it.title) }
        .toSet()
}
