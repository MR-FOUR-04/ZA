package eu.kanade.presentation.entries.manga

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FilterListOff
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.TrackChanges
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastAll
import androidx.compose.ui.util.fastAny
import androidx.compose.ui.util.fastMap
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.relativeDateTimeText
import eu.kanade.presentation.entries.DownloadAction
import eu.kanade.presentation.entries.EntryScreenItem
import eu.kanade.presentation.entries.components.EntryBottomActionMenu
import eu.kanade.presentation.entries.components.EntryToolbar
import eu.kanade.presentation.entries.components.ItemHeader
import eu.kanade.presentation.entries.components.MissingItemCountListItem
import eu.kanade.presentation.entries.components.VerseMangaDownloadSheetHost
import eu.kanade.presentation.entries.components.VerseTranslateChaptersButton
import eu.kanade.presentation.entries.components.VerseTranslateSection
import eu.kanade.presentation.entries.components.entrySortLabel
import eu.kanade.presentation.entries.manga.components.ChapterDownloadAction
import eu.kanade.presentation.entries.manga.components.MangaChapterListItem
import eu.kanade.presentation.theme.VerseRadius
import eu.kanade.presentation.theme.VerseSpacing
import eu.kanade.presentation.util.formatChapterNumber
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
import eu.kanade.presentation.work.WorkStatsRow
import eu.kanade.presentation.work.WorkSynopsis
import eu.kanade.presentation.work.WorkTierHiddenPage
import eu.kanade.presentation.work.rememberMangaSourceIsNsfw
import eu.kanade.presentation.work.rememberShowAdultContent
import eu.kanade.presentation.work.workFormatLabel
import eu.kanade.presentation.work.workHeroRating
import eu.kanade.presentation.work.workProviderStatusLabel
import eu.kanade.presentation.work.workStatusLabel
import eu.kanade.tachiyomi.data.download.manga.model.MangaDownload
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.ui.browse.manga.extension.details.MangaSourcePreferencesScreen
import eu.kanade.tachiyomi.ui.entries.manga.ChapterList
import eu.kanade.tachiyomi.ui.entries.manga.MangaScreenModel
import eu.kanade.tachiyomi.ui.party.PartyCreateContext
import eu.kanade.tachiyomi.ui.party.PartyEntryCard
import eu.kanade.tachiyomi.ui.recap.RecapEntryCard
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.items.chapter.model.Chapter
import tachiyomi.domain.items.chapter.service.missingChaptersCount
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.panel.PanelIdentity
import tachiyomi.domain.party.PartyLogic
import tachiyomi.domain.work.AdultPolicy
import tachiyomi.domain.work.model.RelatedWork
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_edit_categories
import tachiyomi.i18n.action_resume
import tachiyomi.i18n.action_start
import tachiyomi.i18n.action_webview_refresh
import tachiyomi.i18n.artist
import tachiyomi.i18n.author
import tachiyomi.i18n.chapter_progress
import tachiyomi.i18n.chapters
import tachiyomi.i18n.display_mode_chapter
import tachiyomi.i18n.manga_num_chapters
import tachiyomi.i18n.status
import tachiyomi.i18n.title
import tachiyomi.i18n.verse_work_chapter_fallback
import tachiyomi.i18n.verse_work_clear_filters
import tachiyomi.i18n.verse_work_continue_reading
import tachiyomi.i18n.verse_work_continue_reading_plain
import tachiyomi.i18n.verse_work_filtered_empty_chapters
import tachiyomi.i18n.verse_work_find_other_sources
import tachiyomi.i18n.verse_work_migrate_plain
import tachiyomi.i18n.verse_work_next_update
import tachiyomi.i18n.verse_work_no_chapters
import tachiyomi.i18n.verse_work_read_from_start
import tachiyomi.i18n.verse_work_scanlator_hidden_chapters
import tachiyomi.i18n.verse_work_source_settings
import tachiyomi.i18n.verse_work_start_reading
import tachiyomi.i18n.verse_work_tracking
import tachiyomi.i18n.verse_work_update_interval_plain
import tachiyomi.presentation.core.components.TwoPanelBox
import tachiyomi.presentation.core.components.VerticalFastScroller
import tachiyomi.presentation.core.components.material.ExtendedFloatingActionButton
import tachiyomi.presentation.core.components.material.PullRefresh
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.shouldExpandFAB
import tachiyomi.source.local.entries.manga.isLocal
import java.time.Instant

/**
 * Manga work page. Within three seconds a beginner sees the cover, the
 * title, the rating, and one big Read button — then synopsis, chapters,
 * franchise order, characters, related works, and ratings. The primary
 * button's label, the highlighted chapter, and the tap target all come
 * from the same next-unread chapter the ScreenModel computed, so they can
 * never disagree. Read starts immediately; no dialogs stand before content.
 */
@Composable
fun MangaScreen(
    state: MangaScreenModel.State.Success,
    snackbarHostState: SnackbarHostState,
    nextUpdate: Instant?,
    isTabletUi: Boolean,
    chapterSwipeStartAction: LibraryPreferences.ChapterSwipeAction,
    chapterSwipeEndAction: LibraryPreferences.ChapterSwipeAction,
    navigateUp: () -> Unit,
    onChapterClicked: (Chapter) -> Unit,
    onDownloadChapter: ((List<ChapterList.Item>, ChapterDownloadAction) -> Unit)?,
    onAddToLibraryClicked: () -> Unit,
    onTrackingClicked: () -> Unit,
    onTagSearch: (String) -> Unit,
    onFilterButtonClicked: () -> Unit,
    onRefresh: () -> Unit,
    onContinueReading: () -> Unit,
    onSearch: (query: String, global: Boolean) -> Unit,
    onCoverClicked: () -> Unit,
    onDownloadActionClicked: ((DownloadAction) -> Unit)?,
    onEditCategoryClicked: (() -> Unit)?,
    onEditFetchIntervalClicked: (() -> Unit)?,
    onMigrateClicked: (() -> Unit)?,
    onMultiBookmarkClicked: (List<Chapter>, bookmarked: Boolean) -> Unit,
    onMultiMarkAsReadClicked: (List<Chapter>, markAsRead: Boolean) -> Unit,
    onMarkPreviousAsReadClicked: (Chapter) -> Unit,
    onMultiDeleteClicked: (List<Chapter>) -> Unit,
    onChapterSwipe: (ChapterList.Item, LibraryPreferences.ChapterSwipeAction) -> Unit,
    onChapterSelected: (ChapterList.Item, Boolean, Boolean, Boolean) -> Unit,
    onAllChapterSelected: (Boolean) -> Unit,
    onInvertSelection: () -> Unit,
    onRelatedClick: (RelatedWork) -> Unit = {},
    onFranchiseClick: (RelatedWork) -> Unit = {},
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
) {
    val navigator = LocalNavigator.currentOrThrow
    val onSettingsClicked: (() -> Unit)? = {
        navigator.push(MangaSourcePreferencesScreen(state.source.id))
    }.takeIf { state.source is ConfigurableSource }
    var showDownloadSheet by rememberSaveable { mutableStateOf(false) }
    val onOpenDownloadSheet: (() -> Unit)? = if (onDownloadChapter != null && state.chapters.isNotEmpty()) {
        { showDownloadSheet = true }
    } else {
        null
    }

    // Owner policy page gate: below ALL only an explicit
    // hentai/pornographic verdict masks this page (neutral title,
    // no cover, reading blocked — the chapter/episode list and
    // primary action never compose). The verdict is an explicit
    // entry genre tag, confidence-3 provider metadata proving
    // explicit, or AdultPolicy's NSFW-source combination.
    // Unknown, mature, ecchi, violent, 18+-rated, adult-tagged
    // and NSFW-source-alone entries stay fully visible and
    // readable/watchable; metadata landing later can still mask
    // an entry whose own genres carried no explicit tag.
    val showAdult = rememberShowAdultContent()
    val sourceIsNsfw = rememberMangaSourceIsNsfw(state.source.id)
    val explicitHidden = !showAdult &&
        AdultPolicy.isExplicitHentai(
            entryGenres = state.manga.genre,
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
        MangaScreenSmallImpl(
            state = state,
            snackbarHostState = snackbarHostState,
            nextUpdate = nextUpdate,
            chapterSwipeStartAction = chapterSwipeStartAction,
            chapterSwipeEndAction = chapterSwipeEndAction,
            navigateUp = navigateUp,
            onChapterClicked = onChapterClicked,
            onDownloadChapter = onDownloadChapter,
            onAddToLibraryClicked = onAddToLibraryClicked,
            onTrackingClicked = onTrackingClicked,
            onTagSearch = onTagSearch,
            onFilterClicked = onFilterButtonClicked,
            onRefresh = onRefresh,
            onContinueReading = onContinueReading,
            onSearch = onSearch,
            onCoverClicked = onCoverClicked,
            onDownloadActionClicked = onDownloadActionClicked,
            onEditCategoryClicked = onEditCategoryClicked,
            onEditIntervalClicked = onEditFetchIntervalClicked,
            onMigrateClicked = onMigrateClicked,
            onSettingsClicked = onSettingsClicked,
            onMultiBookmarkClicked = onMultiBookmarkClicked,
            onMultiMarkAsReadClicked = onMultiMarkAsReadClicked,
            onMarkPreviousAsReadClicked = onMarkPreviousAsReadClicked,
            onMultiDeleteClicked = onMultiDeleteClicked,
            onChapterSwipe = onChapterSwipe,
            onChapterSelected = onChapterSelected,
            onAllChapterSelected = onAllChapterSelected,
            onInvertSelection = onInvertSelection,
            onRelatedClick = onRelatedClick,
            onFranchiseClick = onFranchiseClick,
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
            onOpenDownloadSheet = onOpenDownloadSheet,
        )
    } else {
        MangaScreenLargeImpl(
            state = state,
            snackbarHostState = snackbarHostState,
            nextUpdate = nextUpdate,
            chapterSwipeStartAction = chapterSwipeStartAction,
            chapterSwipeEndAction = chapterSwipeEndAction,
            navigateUp = navigateUp,
            onChapterClicked = onChapterClicked,
            onDownloadChapter = onDownloadChapter,
            onAddToLibraryClicked = onAddToLibraryClicked,
            onTrackingClicked = onTrackingClicked,
            onTagSearch = onTagSearch,
            onFilterButtonClicked = onFilterButtonClicked,
            onRefresh = onRefresh,
            onContinueReading = onContinueReading,
            onSearch = onSearch,
            onCoverClicked = onCoverClicked,
            onDownloadActionClicked = onDownloadActionClicked,
            onEditCategoryClicked = onEditCategoryClicked,
            onEditIntervalClicked = onEditFetchIntervalClicked,
            onMigrateClicked = onMigrateClicked,
            onSettingsClicked = onSettingsClicked,
            onMultiBookmarkClicked = onMultiBookmarkClicked,
            onMultiMarkAsReadClicked = onMultiMarkAsReadClicked,
            onMarkPreviousAsReadClicked = onMarkPreviousAsReadClicked,
            onMultiDeleteClicked = onMultiDeleteClicked,
            onChapterSwipe = onChapterSwipe,
            onChapterSelected = onChapterSelected,
            onAllChapterSelected = onAllChapterSelected,
            onInvertSelection = onInvertSelection,
            onRelatedClick = onRelatedClick,
            onFranchiseClick = onFranchiseClick,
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
            onOpenDownloadSheet = onOpenDownloadSheet,
        )
    }

    if (showDownloadSheet && onDownloadChapter != null) {
        VerseMangaDownloadSheetHost(
            state = state,
            onDownloadChapter = onDownloadChapter,
            onDismissRequest = { showDownloadSheet = false },
        )
    }
}

@Composable
private fun MangaWorkHeader(
    state: MangaScreenModel.State.Success,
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
    onOpenDownloadSheet: (() -> Unit)? = null,
    onFindInOtherSources: () -> Unit = {},
) {
    val manga = state.manga
    val metadata = state.metadata
    val nextUpdateText = nextUpdate?.let { relativeDateTimeText(it.toEpochMilli()) }
    // The opened work's own fields are primary. Metadata fills only
    // what the source left empty, so a guarded (confidence 2) match
    // can never replace this work's synopsis, genres, or status with
    // a neighboring work's. Provider fill follows the owner
    // policy like the banner below: below ALL only an explicit
    // hentai/pornographic verdict hides the provider synopsis,
    // genres, and status; a mature/18+/unknown work keeps them.
    val showAdult = rememberShowAdultContent()
    val sourceIsNsfw = rememberMangaSourceIsNsfw(state.source.id)
    // Fill keys its gate on AdultPolicy: an explicit entry tag,
    // confidence-3 metadata proving explicit, or the NSFW-source
    // combination. A guarded (confidence 2) neighbor's adult flag
    // or genres never hide fill, and a provider 18+ flag alone is
    // mature, not hentai, so it never hides fill either.
    val providerMetadata = metadata?.takeIf {
        showAdult ||
            !AdultPolicy.isExplicitHentai(
                entryGenres = manga.genre,
                metadataGenres = it.genres,
                metadataIsAdult = it.isAdult,
                metadataConfidence = it.matchConfidence,
                sourceIsNsfw = sourceIsNsfw,
            )
    }
    val statusText = workStatusLabel(manga.status, isAnime = false)
        ?: workProviderStatusLabel(providerMetadata?.status)
    val sourceGenres = manga.genre.orEmpty()
    val genres = sourceGenres.takeIf { it.isNotEmpty() }
        ?: providerMetadata?.genres.orEmpty()
    val synopsis = manga.description?.takeIf { it.isNotBlank() }
        ?: providerMetadata?.description
    // Hero count is the pre-scanlator total; the list header shows the
    // filtered count separately.
    val totalChapters = state.rawChapterCount
    // Hero identity fields (type, banner, year, format, AniList
    // score) are identity claims: they come from metadata only at
    // confidence 3. Below that the hero shows source data only —
    // its cover as the banner fallback — never a guarded neighbor's
    // facts. The type badge hides below confidence 3: guessing the
    // type from the source language would label every manhwa on an
    // Arabic or English source "Manga", presenting a guess as fact.
    // Verse's own rating is safe either way: the model only loads
    // it for a confidence-3 id.
    val identityMetadata = metadata?.takeIf { it.matchConfidence == 3 }
    // Provider identity facts (year, format, AniList score) follow
    // the same explicit-only gate as provider fill above. The type
    // badge stays — it names the entry's own manga/anime kind, an
    // honest source-side fact.
    val identityProviderMetadata = identityMetadata?.takeIf {
        showAdult ||
            !AdultPolicy.isExplicitHentai(
                entryGenres = manga.genre,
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
    Column {
        WorkHeroHeader(
            title = manga.title,
            type = identityMetadata?.type,
            coverModel = manga,
            fallbackCoverModel = identityProviderMetadata?.coverUrl,
            // Provider artwork hides below ALL only on an explicit
            // verdict (identityProviderMetadata above); the hero
            // then falls back to the source cover.
            bannerModel = identityProviderMetadata?.bannerUrl,
            rating = heroRating?.first,
            ratingLabel = heroRating?.second,
            year = identityProviderMetadata?.year,
            statusText = statusText,
            formatText = workFormatLabel(identityProviderMetadata?.format, identityMetadata?.type),
            countText = if (totalChapters > 0) {
                pluralStringResource(MR.plurals.manga_num_chapters, count = totalChapters, totalChapters)
            } else {
                null
            },
            onCoverClick = onCoverClicked,
            appBarPadding = appBarPadding,
        )
        // Clean stat cards under the hero (rating / chapters /
        // status-year); these facts no longer ride on the artwork.
        Spacer(modifier = Modifier.height(VerseSpacing.md))
        WorkStatsRow(
            rating = heroRating?.first,
            ratingLabel = heroRating?.second,
            countValue = totalChapters.takeIf { it > 0 }?.toString(),
            countLabel = stringResource(MR.strings.chapters),
            statusText = statusText,
            year = identityProviderMetadata?.year,
            formatText = workFormatLabel(identityProviderMetadata?.format, identityMetadata?.type),
        )
        // Source pill under the stats: the source name lives
        // here only, never on Home cards. Then the primary action.
        Spacer(modifier = Modifier.height(VerseSpacing.md))
        SourcePill(
            sourceName = state.source.name,
            sourceLang = state.source.lang,
            onFindInOtherSources = onFindInOtherSources,
            // With no chapters the big primary button already
            // says "Find in other sources"; the pill stays
            // informational instead of duplicating the CTA.
            showFindAction = state.rawChapterCount > 0,
        )
        Spacer(modifier = Modifier.height(VerseSpacing.md))
        val downloadedChapters = remember(state.chapters) { state.chapters.count { it.isDownloaded } }
        WorkPrimaryActions(
            primaryLabel = primaryLabel,
            primaryIcon = primaryIcon,
            onPrimary = onPrimary,
            inLibrary = manga.favorite,
            onToggleLibrary = onAddToLibraryClicked,
            moreItems = moreItems,
            onDownloadClick = onOpenDownloadSheet,
            downloadedCount = downloadedChapters,
        )
        Spacer(modifier = Modifier.height(VerseSpacing.md))
        VerseTranslateChaptersButton(
            state = state,
            modifier = Modifier.padding(horizontal = VerseSpacing.screen),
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
        // before details/chapters. Identity claim: confidence 3
        // only, tier-gated inside the section.
        if (identityMetadata?.characters.orEmpty().isNotEmpty()) {
            WorkCharactersSection(metadata = identityMetadata)
        }
        WorkFactsCard(
            facts = buildList {
                manga.author?.takeIf { it.isNotBlank() }?.let { author ->
                    add(
                        WorkFact(
                            label = stringResource(MR.strings.author),
                            value = author,
                            onClick = { onSearch(author, false) },
                        ),
                    )
                }
                manga.artist?.takeIf { it.isNotBlank() }?.let { artist ->
                    add(
                        WorkFact(
                            label = stringResource(MR.strings.artist),
                            value = artist,
                            onClick = { onSearch(artist, false) },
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

private data class MangaPrimary(
    val label: String,
    val icon: ImageVector,
    val onClick: () -> Unit,
)

/**
 * The primary action, driven by the ScreenModel's single next-unread
 * computation: the label, the highlighted row, and the tap target agree.
 * Empty states are honest: no chapters at all points to other sources,
 * chapters hidden by filters point to clearing the filters.
 */
@Composable
private fun rememberMangaPrimary(
    state: MangaScreenModel.State.Success,
    onContinueReading: () -> Unit,
    onChapterClicked: (Chapter) -> Unit,
    onRefresh: () -> Unit,
    onClearFilters: () -> Unit,
    onFindInOtherSources: () -> Unit,
): MangaPrimary {
    val rawEmpty = state.rawChapterCount == 0
    // Chapters exist but the scanlator filter hides every one of them:
    // the fix is clearing filters, never "find in other sources".
    val scanlatorEmpty = !rawEmpty && state.chapters.isEmpty()
    val filteredEmpty = scanlatorEmpty || (!rawEmpty && state.processedChapters.isEmpty())
    val nextUnread = state.nextUnreadChapter
    val firstChapter = state.firstChapter
    val hasReadAny = state.hasReadAnyChapter

    val label = when {
        rawEmpty -> stringResource(MR.strings.verse_work_find_other_sources)

        filteredEmpty -> stringResource(MR.strings.verse_work_clear_filters)

        nextUnread != null && !hasReadAny && nextUnread.id == firstChapter?.id ->
            stringResource(MR.strings.verse_work_start_reading)

        nextUnread != null && nextUnread.isRecognizedNumber -> stringResource(
            MR.strings.verse_work_continue_reading,
            formatChapterNumber(nextUnread.chapterNumber),
        )

        nextUnread != null && hasReadAny -> stringResource(MR.strings.verse_work_continue_reading_plain)

        nextUnread != null -> stringResource(MR.strings.verse_work_start_reading)

        else -> stringResource(MR.strings.verse_work_read_from_start)
    }
    val icon = when {
        rawEmpty -> Icons.Filled.Search
        filteredEmpty -> Icons.Filled.FilterListOff
        else -> Icons.Filled.MenuBook
    }
    val onClick: () -> Unit = {
        when {
            rawEmpty -> onFindInOtherSources()
            filteredEmpty -> onClearFilters()
            nextUnread != null -> onContinueReading()
            firstChapter != null -> onChapterClicked(firstChapter)
            else -> onRefresh()
        }
    }
    return MangaPrimary(label = label, icon = icon, onClick = onClick)
}

@Composable
private fun rememberMangaMoreItems(
    onTrackingClicked: () -> Unit,
    onEditCategoryClicked: (() -> Unit)?,
    onEditIntervalClicked: (() -> Unit)?,
    onRefresh: () -> Unit,
    onMigrateClicked: (() -> Unit)?,
    onSettingsClicked: (() -> Unit)?,
): List<WorkMenuItem> {
    val trackingLabel = stringResource(MR.strings.verse_work_tracking)
    val categoriesLabel = stringResource(MR.strings.action_edit_categories)
    val intervalLabel = stringResource(MR.strings.verse_work_update_interval_plain)
    val refreshLabel = stringResource(MR.strings.action_webview_refresh)
    val migrateLabel = stringResource(MR.strings.verse_work_migrate_plain)
    val settingsLabel = stringResource(MR.strings.verse_work_source_settings)
    return remember(
        onTrackingClicked,
        onEditCategoryClicked,
        onEditIntervalClicked,
        onRefresh,
        onMigrateClicked,
        onSettingsClicked,
        trackingLabel,
        categoriesLabel,
        intervalLabel,
        refreshLabel,
        migrateLabel,
        settingsLabel,
    ) {
        buildList {
            add(WorkMenuItem(trackingLabel, Icons.Outlined.TrackChanges, onTrackingClicked))
            onEditCategoryClicked?.let { add(WorkMenuItem(categoriesLabel, Icons.Outlined.Folder, it)) }
            onEditIntervalClicked?.let { add(WorkMenuItem(intervalLabel, Icons.Outlined.Schedule, it)) }
            add(WorkMenuItem(refreshLabel, Icons.Filled.Refresh, onRefresh))
            onMigrateClicked?.let { add(WorkMenuItem(migrateLabel, Icons.Outlined.SwapHoriz, it)) }
            onSettingsClicked?.let { add(WorkMenuItem(settingsLabel, Icons.Outlined.Settings, it)) }
        }
    }
}

@Composable
private fun MangaChaptersEmptyState(
    state: MangaScreenModel.State.Success,
    onRefresh: () -> Unit,
    onClearFilters: () -> Unit,
    onFindInOtherSources: () -> Unit = {},
    onVerifyInSource: (() -> Unit)? = null,
) {
    if (state.rawChapterCount == 0) {
        // Failure/empty is explained in the list with retry,
        // verify (when blocked), and other-sources actions —
        // never a toast over a blank void. While the first
        // fetch is still running, keep the quiet placeholder.
        if (state.itemsFetchError != null || !state.isRefreshingData) {
            WorkItemsFailureState(
                error = state.itemsFetchError ?: WorkItemsFetchError.EMPTY,
                isManga = true,
                isRefreshing = state.isRefreshingData,
                onRetry = onRefresh,
                onFindInOtherSources = onFindInOtherSources,
                onVerifyInSource = onVerifyInSource,
            )
        } else {
            WorkEmptyState(
                message = stringResource(MR.strings.verse_work_no_chapters),
                actionLabel = stringResource(MR.strings.action_webview_refresh),
                onAction = onRefresh,
                actionEnabled = !state.isRefreshingData,
            )
        }
    } else if (state.chapters.isEmpty()) {
        WorkEmptyState(
            message = stringResource(MR.strings.verse_work_scanlator_hidden_chapters),
            actionLabel = stringResource(MR.strings.verse_work_clear_filters),
            onAction = onClearFilters,
            actionIcon = Icons.Filled.FilterListOff,
        )
    } else {
        WorkEmptyState(
            message = stringResource(MR.strings.verse_work_filtered_empty_chapters),
            actionLabel = stringResource(MR.strings.verse_work_clear_filters),
            onAction = onClearFilters,
            actionIcon = Icons.Filled.FilterListOff,
        )
    }
}

@Composable
private fun MangaScreenSmallImpl(
    state: MangaScreenModel.State.Success,
    snackbarHostState: SnackbarHostState,
    nextUpdate: Instant?,
    chapterSwipeStartAction: LibraryPreferences.ChapterSwipeAction,
    chapterSwipeEndAction: LibraryPreferences.ChapterSwipeAction,
    navigateUp: () -> Unit,
    onChapterClicked: (Chapter) -> Unit,
    onDownloadChapter: ((List<ChapterList.Item>, ChapterDownloadAction) -> Unit)?,
    onAddToLibraryClicked: () -> Unit,
    onTrackingClicked: () -> Unit,
    onTagSearch: (String) -> Unit,
    onFilterClicked: () -> Unit,
    onRefresh: () -> Unit,
    onContinueReading: () -> Unit,
    onSearch: (query: String, global: Boolean) -> Unit,
    onCoverClicked: () -> Unit,
    onDownloadActionClicked: ((DownloadAction) -> Unit)?,
    onEditCategoryClicked: (() -> Unit)?,
    onEditIntervalClicked: (() -> Unit)?,
    onMigrateClicked: (() -> Unit)?,
    onSettingsClicked: (() -> Unit)?,
    onMultiBookmarkClicked: (List<Chapter>, bookmarked: Boolean) -> Unit,
    onMultiMarkAsReadClicked: (List<Chapter>, markAsRead: Boolean) -> Unit,
    onMarkPreviousAsReadClicked: (Chapter) -> Unit,
    onMultiDeleteClicked: (List<Chapter>) -> Unit,
    onChapterSwipe: (ChapterList.Item, LibraryPreferences.ChapterSwipeAction) -> Unit,
    onChapterSelected: (ChapterList.Item, Boolean, Boolean, Boolean) -> Unit,
    onAllChapterSelected: (Boolean) -> Unit,
    onInvertSelection: () -> Unit,
    onRelatedClick: (RelatedWork) -> Unit = {},
    onFranchiseClick: (RelatedWork) -> Unit = {},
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
    onOpenDownloadSheet: (() -> Unit)? = null,
) {
    val chapterListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }

    // Provider enrichment gates on the exact (confidence 3)
    // identity and the live tier: below ALL an explicit entry
    // (already page-masked above; this keeps the standalone
    // layout honest) shows no AniList score, no rating writes,
    // and no related artwork. Mature/18+/unknown entries keep
    // every section, chapters included.
    // A Jikan-only identity (exact, but no AniList id) keeps
    // ratings retryable: Retry re-runs identity resolution, which
    // retries AniList once its cooldown has passed.
    val showAdult = rememberShowAdultContent()
    val identityMetadata = state.metadata?.takeIf { it.matchConfidence == 3 }
    val explicitEnrichmentHidden = !showAdult &&
        AdultPolicy.isExplicitHentai(
            entryGenres = state.manga.genre,
            metadataGenres = identityMetadata?.genres,
            metadataIsAdult = identityMetadata?.isAdult ?: false,
            metadataConfidence = identityMetadata?.matchConfidence ?: 0,
            sourceIsNsfw = rememberMangaSourceIsNsfw(state.source.id),
        )
    val jikanOnlyIdentity = identityMetadata != null && identityMetadata.anilistId == null

    val (chapters, listItem, isAnySelected) = remember(state) {
        Triple(
            first = state.processedChapters,
            second = state.chapterListItems,
            third = state.isAnySelected,
        )
    }
    var chapterQuery by rememberSaveable { mutableStateOf("") }
    val displayedListItem = remember(listItem, chapterQuery) {
        if (chapterQuery.isBlank()) {
            listItem
        } else {
            listItem.filter {
                it is ChapterList.Item &&
                    it.chapter.chapterNumber.toString().removeSuffix(".0")
                        .startsWith(chapterQuery)
            }
        }
    }
    val primary = rememberMangaPrimary(
        state = state,
        onContinueReading = onContinueReading,
        onChapterClicked = onChapterClicked,
        onRefresh = onRefresh,
        onClearFilters = onClearFilters,
        onFindInOtherSources = onFindInOtherSources,
    )
    val moreItems = rememberMangaMoreItems(
        onTrackingClicked = onTrackingClicked,
        onEditCategoryClicked = onEditCategoryClicked,
        onEditIntervalClicked = onEditIntervalClicked,
        onRefresh = onRefresh,
        onMigrateClicked = onMigrateClicked,
        onSettingsClicked = onSettingsClicked,
    )

    BackHandler(onBack = {
        if (isAnySelected) {
            onAllChapterSelected(false)
        } else {
            navigateUp()
        }
    })

    Scaffold(
        topBar = {
            val selectedChapterCount: Int = remember(chapters) {
                chapters.count { it.selected }
            }
            val isFirstItemVisible by remember {
                derivedStateOf { chapterListState.firstVisibleItemIndex == 0 }
            }
            val isFirstItemScrolled by remember {
                derivedStateOf { chapterListState.firstVisibleItemScrollOffset > 0 }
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
                title = state.manga.title,
                navigateUp = navigateUp,
                actionModeCounter = selectedChapterCount,
                onCancelActionMode = { onAllChapterSelected(false) },
                onSelectAll = { onAllChapterSelected(true) },
                onInvertSelection = { onInvertSelection() },
                titleAlphaProvider = { titleAlpha },
                backgroundAlphaProvider = { backgroundAlpha },
            )
        },
        bottomBar = {
            val selectedChapters = remember(chapters) {
                chapters.filter { it.selected }
            }
            SharedMangaBottomActionMenu(
                selected = selectedChapters,
                onMultiBookmarkClicked = onMultiBookmarkClicked,
                onMultiMarkAsReadClicked = onMultiMarkAsReadClicked,
                onMarkPreviousAsReadClicked = onMarkPreviousAsReadClicked,
                onDownloadChapter = onDownloadChapter,
                onMultiDeleteClicked = onMultiDeleteClicked,
                fillFraction = 1f,
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        floatingActionButton = {
            // The floating button only appears once the page's own Read
            // button has scrolled away — never two primaries at once.
            val primaryScrolledOff by remember {
                derivedStateOf { chapterListState.firstVisibleItemIndex > 0 }
            }
            val isFABVisible = primaryScrolledOff &&
                state.nextUnreadChapter != null &&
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
                                if (state.hasReadAnyChapter) {
                                    MR.strings.action_resume
                                } else {
                                    MR.strings.action_start
                                },
                            ),
                        )
                    },
                    icon = { Icon(imageVector = Icons.Filled.PlayArrow, contentDescription = null) },
                    onClick = onContinueReading,
                    // The scrolled-off primary: gold pill (DESIGN.md §4).
                    shape = RoundedCornerShape(VerseRadius.pill),
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    expanded = chapterListState.shouldExpandFAB(),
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
            VerticalFastScroller(
                listState = chapterListState,
                topContentPadding = topPadding,
                endContentPadding = contentPadding.calculateEndPadding(layoutDirection),
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxHeight(),
                    state = chapterListState,
                    contentPadding = PaddingValues(
                        start = contentPadding.calculateStartPadding(layoutDirection),
                        end = contentPadding.calculateEndPadding(layoutDirection),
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
                    ) {
                        MangaWorkHeader(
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
                            // With zero chapters the empty state below owns
                            // the single Refresh; the synopsis stays quiet.
                            onRefresh = onRefresh.takeIf { state.chapters.isNotEmpty() },
                            appBarPadding = topPadding,
                            onOpenDownloadSheet = onOpenDownloadSheet,
                            onFindInOtherSources = onFindInOtherSources,
                        )
                    }

                    if (identityMetadata?.related.orEmpty().isNotEmpty()) {
                        item(
                            key = "work_franchise_section",
                            contentType = "work_franchise_section",
                        ) {
                            WorkFranchiseSection(
                                metadata = identityMetadata,
                                onFranchiseClick = onFranchiseClick,
                                selfTitle = state.manga.title,
                                selfCoverUrl = state.manga.thumbnailUrl,
                            )
                        }
                    }

                    item(
                        key = EntryScreenItem.ITEM_HEADER,
                        contentType = EntryScreenItem.ITEM_HEADER,
                    ) {
                        val missingChaptersCount = remember(state.chapters) {
                            state.chapters.map { it.chapter.chapterNumber }.missingChaptersCount()
                        }
                        ItemHeader(
                            enabled = !isAnySelected,
                            itemCount = chapters.size,
                            totalCount = state.rawChapterCount,
                            missingItemsCount = missingChaptersCount,
                            onClick = onFilterClicked,
                            isManga = true,
                            sortLabel = entrySortLabel(
                                sorting = state.manga.sorting,
                                descending = state.manga.sortDescending(),
                                isManga = true,
                            ),
                            onSortToggle = onSortToggle,
                            onDownloadClicked = onDownloadActionClicked,
                            showSelectHint = chapters.isNotEmpty() && !isAnySelected,
                            searchQuery = chapterQuery,
                            onSearchQueryChange = { chapterQuery = it },
                            modifier = Modifier.padding(top = VerseSpacing.sectionGap),
                        )
                    }

                    if (chapters.isEmpty()) {
                        item(
                            key = "chapters_empty",
                            contentType = "chapters_empty",
                        ) {
                            MangaChaptersEmptyState(
                                state = state,
                                onRefresh = onRefresh,
                                onClearFilters = onClearFilters,
                                onFindInOtherSources = onFindInOtherSources,
                                onVerifyInSource = onVerifyInSource,
                            )
                        }
                    }
                    if (chapters.isNotEmpty() && state.itemsFetchError != null) {
                        item(key = "chapters_fetch_error", contentType = "chapters_fetch_error") {
                            WorkItemsFailureState(
                                error = state.itemsFetchError!!,
                                isManga = true,
                                isRefreshing = state.isRefreshingData,
                                onRetry = onRefresh,
                                onFindInOtherSources = onFindInOtherSources,
                                onVerifyInSource = onVerifyInSource,
                            )
                        }
                    }
                    if (chapters.isNotEmpty()) {
                        item(
                            key = "chapters_belt",
                            contentType = "chapters_belt",
                        ) {
                            // Bounded inner-scroll belt: about ten
                            // compact rows visible, the rest scroll
                            // inside the frame instead of stretching
                            // the whole page (581 chapters). Starts
                            // positioned at the next unread chapter.
                            val beltState = rememberLazyListState()
                            var beltPositioned by rememberSaveable { mutableStateOf(false) }
                            val nextUnreadId = state.nextUnreadChapter?.id
                            LaunchedEffect(listItem, nextUnreadId) {
                                if (!beltPositioned && listItem.isNotEmpty()) {
                                    val nextIndex = listItem.indexOfFirst {
                                        it is ChapterList.Item && it.id == nextUnreadId
                                    }
                                    if (nextIndex > 2) {
                                        beltState.scrollToItem(nextIndex - 2)
                                    }
                                    beltPositioned = true
                                }
                            }
                            WorkItemsBelt(
                                itemCount = displayedListItem.size,
                                estimatedRowHeight = 62.dp,
                            ) {
                                LazyColumn(
                                    state = beltState,
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(vertical = 6.dp),
                                ) {
                                    sharedChapterItems(
                                        manga = state.manga,
                                        chapters = displayedListItem,
                                        nextUnreadId = nextUnreadId,
                                        isAnyChapterSelected = chapters.fastAny { it.selected },
                                        chapterSwipeStartAction = chapterSwipeStartAction,
                                        chapterSwipeEndAction = chapterSwipeEndAction,
                                        onChapterClicked = onChapterClicked,
                                        onDownloadChapter = onDownloadChapter,
                                        onChapterSelected = onChapterSelected,
                                        onChapterSwipe = onChapterSwipe,
                                        compact = true,
                                    )
                                }
                            }
                        }
                    }

                    item(
                        key = "verse_recap_card",
                        contentType = "verse_recap_card",
                    ) {
                        RecapEntryCard(state = state)
                        PartyEntryCard(
                            createContext = PartyCreateContext(
                                kind = PartyLogic.KIND_MANGA,
                                workKey = PanelIdentity.workKey(
                                    state.manga.anilistId,
                                    state.manga.title,
                                ),
                                title = state.manga.title,
                                chapter = 1.0,
                                // Owner policy: adult only on
                                // explicit hentai signals;
                                // mature/ecchi/unknown allowed.
                                isAdult = PartyLogic
                                    .explicitHentaiIsAdult(
                                        genres = state.manga.genre
                                            .orEmpty(),
                                        metadataGenres = state
                                            .metadata?.genres
                                            .orEmpty(),
                                        metadataAdult = state
                                            .metadata?.isAdult,
                                        metadataConfidence = state
                                            .metadata
                                            ?.matchConfidence ?: 0,
                                        sourceIsNsfw = rememberMangaSourceIsNsfw(state.source.id),
                                    ),
                                myChapter = state.chapters
                                    .map { it.chapter }
                                    .filter {
                                        it.read || it.lastPageRead > 0L
                                    }
                                    .maxOfOrNull { it.chapterNumber }
                                    ?.takeIf { it > 0.0 },
                                entryGenres = state.manga.genre.orEmpty(),
                                anilistId = state.manga.anilistId,
                                sourceId = state.manga.source,
                                entryUrl = state.manga.url,
                                metadataSettled = state.verseSocialResolved,
                                sourceIsNsfw = rememberMangaSourceIsNsfw(state.source.id),
                                metadataGenres = state.metadata?.genres.orEmpty(),
                                metadataIsAdult = state.metadata?.isAdult == true,
                                metadataConfidence = state.metadata?.matchConfidence ?: 0,
                            ),
                        )
                    }

                    item(
                        key = "verse_translated_section",
                        contentType = "verse_translated_section",
                    ) {
                        VerseTranslateSection(state = state)
                    }

                    // Related stays below the chapter belt; franchise
                    // sits above it and characters ride in the header
                    // under the story. Franchise and related are identity
                    // claims: they render only for an exact (confidence
                    // 3) match, never for a guarded neighbor, and each
                    // section hides itself for a explicit entry
                    // below ALL (see explicitEnrichmentHidden above).
                    if (identityMetadata?.related.orEmpty().isNotEmpty()) {
                        item(
                            key = "work_related_section",
                            contentType = "work_related_section",
                        ) {
                            WorkRelatedSection(
                                metadata = identityMetadata,
                                onRelatedClick = onRelatedClick,
                            )
                        }
                    }

                    if (state.metadataUnmatched) {
                        item(
                            key = "manual_match_prompt",
                            contentType = "manual_match_prompt",
                        ) {
                            WorkManualMatchPrompt(onFindClick = onManualMatchClick)
                        }
                    }

                    // Ratings are provider enrichment too: an
                    // explicit entry below ALL offers no AniList
                    // score display and no rating or list writes;
                    // mature/18+/unknown entries keep ratings.
                    if (!explicitEnrichmentHidden) {
                        item(
                            key = "verse_social_section",
                            contentType = "verse_social_section",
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
                                modifier = Modifier.padding(bottom = VerseSpacing.sectionGap),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MangaScreenLargeImpl(
    state: MangaScreenModel.State.Success,
    snackbarHostState: SnackbarHostState,
    nextUpdate: Instant?,
    chapterSwipeStartAction: LibraryPreferences.ChapterSwipeAction,
    chapterSwipeEndAction: LibraryPreferences.ChapterSwipeAction,
    navigateUp: () -> Unit,
    onChapterClicked: (Chapter) -> Unit,
    onDownloadChapter: ((List<ChapterList.Item>, ChapterDownloadAction) -> Unit)?,
    onAddToLibraryClicked: () -> Unit,
    onTrackingClicked: () -> Unit,
    onTagSearch: (String) -> Unit,
    onFilterButtonClicked: () -> Unit,
    onRefresh: () -> Unit,
    onContinueReading: () -> Unit,
    onSearch: (query: String, global: Boolean) -> Unit,
    onCoverClicked: () -> Unit,
    onDownloadActionClicked: ((DownloadAction) -> Unit)?,
    onEditCategoryClicked: (() -> Unit)?,
    onEditIntervalClicked: (() -> Unit)?,
    onMigrateClicked: (() -> Unit)?,
    onSettingsClicked: (() -> Unit)?,
    onMultiBookmarkClicked: (List<Chapter>, bookmarked: Boolean) -> Unit,
    onMultiMarkAsReadClicked: (List<Chapter>, markAsRead: Boolean) -> Unit,
    onMarkPreviousAsReadClicked: (Chapter) -> Unit,
    onMultiDeleteClicked: (List<Chapter>) -> Unit,
    onChapterSwipe: (ChapterList.Item, LibraryPreferences.ChapterSwipeAction) -> Unit,
    onChapterSelected: (ChapterList.Item, Boolean, Boolean, Boolean) -> Unit,
    onAllChapterSelected: (Boolean) -> Unit,
    onInvertSelection: () -> Unit,
    onRelatedClick: (RelatedWork) -> Unit = {},
    onFranchiseClick: (RelatedWork) -> Unit = {},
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
    onOpenDownloadSheet: (() -> Unit)? = null,
) {
    val layoutDirection = LocalLayoutDirection.current
    val density = LocalDensity.current

    val (chapters, listItem, isAnySelected) = remember(state) {
        Triple(
            first = state.processedChapters,
            second = state.chapterListItems,
            third = state.isAnySelected,
        )
    }
    var chapterQuery by rememberSaveable { mutableStateOf("") }
    val displayedListItem = remember(listItem, chapterQuery) {
        if (chapterQuery.isBlank()) {
            listItem
        } else {
            listItem.filter {
                it is ChapterList.Item &&
                    it.chapter.chapterNumber.toString().removeSuffix(".0")
                        .startsWith(chapterQuery)
            }
        }
    }
    val primary = rememberMangaPrimary(
        state = state,
        onContinueReading = onContinueReading,
        onChapterClicked = onChapterClicked,
        onRefresh = onRefresh,
        onClearFilters = onClearFilters,
        onFindInOtherSources = onFindInOtherSources,
    )
    val moreItems = rememberMangaMoreItems(
        onTrackingClicked = onTrackingClicked,
        onEditCategoryClicked = onEditCategoryClicked,
        onEditIntervalClicked = onEditIntervalClicked,
        onRefresh = onRefresh,
        onMigrateClicked = onMigrateClicked,
        onSettingsClicked = onSettingsClicked,
    )

    val insetPadding = WindowInsets.systemBars.only(WindowInsetsSides.Horizontal).asPaddingValues()
    var topBarHeight by remember { mutableIntStateOf(0) }

    val chapterListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }

    // Same provider-enrichment gate as the phone layout: below
    // ALL a explicit entry shows no ratings section and no
    // related artwork; a Jikan-only identity keeps ratings
    // retryable so AniList is retried after its cooldown.
    val showAdult = rememberShowAdultContent()
    val identityMetadata = state.metadata?.takeIf { it.matchConfidence == 3 }
    val explicitEnrichmentHidden = !showAdult &&
        AdultPolicy.isExplicitHentai(
            entryGenres = state.manga.genre,
            metadataGenres = identityMetadata?.genres,
            metadataIsAdult = identityMetadata?.isAdult ?: false,
            metadataConfidence = identityMetadata?.matchConfidence ?: 0,
            sourceIsNsfw = rememberMangaSourceIsNsfw(state.source.id),
        )
    val jikanOnlyIdentity = identityMetadata != null && identityMetadata.anilistId == null

    BackHandler(onBack = {
        if (isAnySelected) {
            onAllChapterSelected(false)
        } else {
            navigateUp()
        }
    })

    Scaffold(
        topBar = {
            val selectedChapterCount = remember(chapters) {
                chapters.count { it.selected }
            }
            EntryToolbar(
                modifier = Modifier.onSizeChanged { topBarHeight = it.height },
                title = state.manga.title,
                navigateUp = navigateUp,
                onCancelActionMode = { onAllChapterSelected(false) },
                actionModeCounter = selectedChapterCount,
                onSelectAll = { onAllChapterSelected(true) },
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
                val selectedChapters = remember(chapters) {
                    chapters.filter { it.selected }
                }
                SharedMangaBottomActionMenu(
                    selected = selectedChapters,
                    onMultiBookmarkClicked = onMultiBookmarkClicked,
                    onMultiMarkAsReadClicked = onMultiMarkAsReadClicked,
                    onMarkPreviousAsReadClicked = onMarkPreviousAsReadClicked,
                    onDownloadChapter = onDownloadChapter,
                    onMultiDeleteClicked = onMultiDeleteClicked,
                    fillFraction = 0.5f,
                )
            }
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        // No floating button on tablets: the Read button stays visible in
        // the side panel, so a second primary would only duplicate it.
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
                            .verticalScroll(
                                rememberSaveable(saver = ScrollState.Saver) { ScrollState(0) },
                            )
                            .padding(bottom = contentPadding.calculateBottomPadding()),
                    ) {
                        MangaWorkHeader(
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
                            onRefresh = onRefresh.takeIf { state.chapters.isNotEmpty() },
                            appBarPadding = contentPadding.calculateTopPadding(),
                            onOpenDownloadSheet = onOpenDownloadSheet,
                            onFindInOtherSources = onFindInOtherSources,
                        )
                        // Same section order as the phone layout:
                        // characters ride in the header under the
                        // story; then franchise, related, ratings.
                        // Identity sections render only at confidence 3
                        // and hide themselves for a explicit entry
                        // below ALL.
                        if (identityMetadata?.related.orEmpty().isNotEmpty()) {
                            WorkFranchiseSection(
                                metadata = identityMetadata,
                                onFranchiseClick = onFranchiseClick,
                                selfTitle = state.manga.title,
                                selfCoverUrl = state.manga.thumbnailUrl,
                            )
                        }
                        if (identityMetadata?.related.orEmpty().isNotEmpty()) {
                            WorkRelatedSection(
                                metadata = identityMetadata,
                                onRelatedClick = onRelatedClick,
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
                                ratingsRetryable = state.verseMetadataFailed || jikanOnlyIdentity,
                                ratingsLoadFailed = state.verseMetadataFailed,
                                onRetryRatings = onVerseRetryRatings,
                                loadGeneration = state.verseSocialGeneration,
                                onRate = onVerseRate,
                                onAddToList = onVerseAddToList,
                                onCreateListAndAdd = onVerseCreateListAndAdd,
                                onSignInClick = onVerseSignInClick,
                                modifier = Modifier.padding(bottom = VerseSpacing.sectionGap),
                            )
                        }
                    }
                },
                endContent = {
                    VerticalFastScroller(
                        listState = chapterListState,
                        topContentPadding = contentPadding.calculateTopPadding(),
                    ) {
                        LazyColumn(
                            modifier = Modifier.fillMaxHeight(),
                            state = chapterListState,
                            contentPadding = PaddingValues(
                                top = contentPadding.calculateTopPadding(),
                                bottom = contentPadding.calculateBottomPadding(),
                            ),
                        ) {
                            item(
                                key = EntryScreenItem.ITEM_HEADER,
                                contentType = EntryScreenItem.ITEM_HEADER,
                            ) {
                                val missingChaptersCount = remember(state.chapters) {
                                    state.chapters.map { it.chapter.chapterNumber }.missingChaptersCount()
                                }
                                ItemHeader(
                                    enabled = !isAnySelected,
                                    itemCount = chapters.size,
                                    totalCount = state.rawChapterCount,
                                    missingItemsCount = missingChaptersCount,
                                    onClick = onFilterButtonClicked,
                                    isManga = true,
                                    sortLabel = entrySortLabel(
                                        sorting = state.manga.sorting,
                                        descending = state.manga.sortDescending(),
                                        isManga = true,
                                    ),
                                    onSortToggle = onSortToggle,
                                    onDownloadClicked = onDownloadActionClicked,
                                    showSelectHint = chapters.isNotEmpty() && !isAnySelected,
                                    searchQuery = chapterQuery,
                                    onSearchQueryChange = { chapterQuery = it },
                                )
                            }

                            if (chapters.isEmpty()) {
                                item(
                                    key = "chapters_empty",
                                    contentType = "chapters_empty",
                                ) {
                                    MangaChaptersEmptyState(
                                        state = state,
                                        onRefresh = onRefresh,
                                        onClearFilters = onClearFilters,
                                        onFindInOtherSources = onFindInOtherSources,
                                        onVerifyInSource = onVerifyInSource,
                                    )
                                }
                            }
                            if (chapters.isNotEmpty() && state.itemsFetchError != null) {
                                item(key = "chapters_fetch_error", contentType = "chapters_fetch_error") {
                                    WorkItemsFailureState(
                                        error = state.itemsFetchError!!,
                                        isManga = true,
                                        isRefreshing = state.isRefreshingData,
                                        onRetry = onRefresh,
                                        onFindInOtherSources = onFindInOtherSources,
                                        onVerifyInSource = onVerifyInSource,
                                    )
                                }
                            }
                            if (chapters.isNotEmpty()) {
                                sharedChapterItems(
                                    manga = state.manga,
                                    chapters = displayedListItem,
                                    nextUnreadId = state.nextUnreadChapter?.id,
                                    isAnyChapterSelected = chapters.fastAny { it.selected },
                                    chapterSwipeStartAction = chapterSwipeStartAction,
                                    chapterSwipeEndAction = chapterSwipeEndAction,
                                    onChapterClicked = onChapterClicked,
                                    onDownloadChapter = onDownloadChapter,
                                    onChapterSelected = onChapterSelected,
                                    onChapterSwipe = onChapterSwipe,
                                )
                            }
                            item(
                                key = "verse_recap_card",
                                contentType = "verse_recap_card",
                            ) {
                                RecapEntryCard(state = state)
                                PartyEntryCard(
                                    createContext = PartyCreateContext(
                                        kind = PartyLogic.KIND_MANGA,
                                        workKey = PanelIdentity.workKey(
                                            state.manga.anilistId,
                                            state.manga.title,
                                        ),
                                        title = state.manga.title,
                                        chapter = 1.0,
                                        // Owner policy: adult only on
                                        // explicit hentai signals;
                                        // mature/ecchi/unknown allowed.
                                        isAdult = PartyLogic
                                            .explicitHentaiIsAdult(
                                                genres = state.manga.genre
                                                    .orEmpty(),
                                                metadataGenres = state
                                                    .metadata?.genres
                                                    .orEmpty(),
                                                metadataAdult = state
                                                    .metadata?.isAdult,
                                                metadataConfidence = state
                                                    .metadata
                                                    ?.matchConfidence ?: 0,
                                                sourceIsNsfw = rememberMangaSourceIsNsfw(state.source.id),
                                            ),
                                        myChapter = state.chapters
                                            .map { it.chapter }
                                            .filter {
                                                it.read || it.lastPageRead > 0L
                                            }
                                            .maxOfOrNull { it.chapterNumber }
                                            ?.takeIf { it > 0.0 },
                                        entryGenres = state.manga.genre.orEmpty(),
                                        anilistId = state.manga.anilistId,
                                        sourceId = state.manga.source,
                                        entryUrl = state.manga.url,
                                        metadataSettled = state.verseSocialResolved,
                                        sourceIsNsfw = rememberMangaSourceIsNsfw(state.source.id),
                                        metadataGenres = state.metadata?.genres.orEmpty(),
                                        metadataIsAdult = state.metadata?.isAdult == true,
                                        metadataConfidence = state.metadata?.matchConfidence ?: 0,
                                    ),
                                )
                            }
                            item(
                                key = "verse_translated_section",
                                contentType = "verse_translated_section",
                            ) {
                                VerseTranslateSection(state = state)
                            }
                        }
                    }
                },
            )
        }
    }
}

@Composable
private fun SharedMangaBottomActionMenu(
    selected: List<ChapterList.Item>,
    onMultiBookmarkClicked: (List<Chapter>, bookmarked: Boolean) -> Unit,
    onMultiMarkAsReadClicked: (List<Chapter>, markAsRead: Boolean) -> Unit,
    onMarkPreviousAsReadClicked: (Chapter) -> Unit,
    onDownloadChapter: ((List<ChapterList.Item>, ChapterDownloadAction) -> Unit)?,
    onMultiDeleteClicked: (List<Chapter>) -> Unit,
    fillFraction: Float,
    modifier: Modifier = Modifier,
) {
    EntryBottomActionMenu(
        visible = selected.isNotEmpty(),
        modifier = modifier.fillMaxWidth(fillFraction),
        onBookmarkClicked = {
            onMultiBookmarkClicked.invoke(selected.fastMap { it.chapter }, true)
        }.takeIf { selected.fastAny { !it.chapter.bookmark } },
        onRemoveBookmarkClicked = {
            onMultiBookmarkClicked.invoke(selected.fastMap { it.chapter }, false)
        }.takeIf { selected.fastAll { it.chapter.bookmark } },
        onMarkAsViewedClicked = {
            onMultiMarkAsReadClicked(selected.fastMap { it.chapter }, true)
        }.takeIf { selected.fastAny { !it.chapter.read } },
        onMarkAsUnviewedClicked = {
            onMultiMarkAsReadClicked(selected.fastMap { it.chapter }, false)
        }.takeIf { selected.fastAny { it.chapter.read || it.chapter.lastPageRead > 0L } },
        onMarkPreviousAsViewedClicked = {
            onMarkPreviousAsReadClicked(selected[0].chapter)
        }.takeIf { selected.size == 1 },
        onDownloadClicked = {
            onDownloadChapter!!(selected.toList(), ChapterDownloadAction.START)
        }.takeIf {
            onDownloadChapter != null && selected.fastAny { it.downloadState != MangaDownload.State.DOWNLOADED }
        },
        onDeleteClicked = {
            onMultiDeleteClicked(selected.fastMap { it.chapter })
        }.takeIf {
            selected.fastAny { it.downloadState == MangaDownload.State.DOWNLOADED }
        },
        isManga = true,
    )
}

private fun LazyListScope.sharedChapterItems(
    manga: Manga,
    chapters: List<ChapterList>,
    nextUnreadId: Long?,
    isAnyChapterSelected: Boolean,
    chapterSwipeStartAction: LibraryPreferences.ChapterSwipeAction,
    chapterSwipeEndAction: LibraryPreferences.ChapterSwipeAction,
    onChapterClicked: (Chapter) -> Unit,
    onDownloadChapter: ((List<ChapterList.Item>, ChapterDownloadAction) -> Unit)?,
    onChapterSelected: (ChapterList.Item, Boolean, Boolean, Boolean) -> Unit,
    onChapterSwipe: (ChapterList.Item, LibraryPreferences.ChapterSwipeAction) -> Unit,
    compact: Boolean = false,
) {
    items(
        items = chapters,
        key = { item ->
            when (item) {
                is ChapterList.MissingCount -> "missing-count-${item.id}"
                is ChapterList.Item -> "chapter-${item.id}"
            }
        },
        contentType = { EntryScreenItem.ITEM },
    ) { item ->
        val haptic = LocalHapticFeedback.current

        when (item) {
            is ChapterList.MissingCount -> {
                MissingItemCountListItem(count = item.count)
            }

            is ChapterList.Item -> {
                // A generic source name whose number disagrees
                // with the recognized number is broken source
                // data ("Chapter 0" for chapter 137): show the
                // localized real number instead of repeating
                // the lie. Real chapter titles are untouched.
                val genericNameNumber = genericChapterNameNumber(item.chapter.name)
                val title = when {
                    item.chapter.name.isBlank() -> {
                        // Never render "Chapter -1" for unrecognized numbers.
                        if (item.chapter.isRecognizedNumber) {
                            stringResource(
                                MR.strings.display_mode_chapter,
                                formatChapterNumber(item.chapter.chapterNumber),
                            )
                        } else {
                            stringResource(MR.strings.verse_work_chapter_fallback)
                        }
                    }

                    genericNameNumber != null &&
                        item.chapter.isRecognizedNumber &&
                        genericNameNumber != item.chapter.chapterNumber -> stringResource(
                        MR.strings.display_mode_chapter,
                        formatChapterNumber(item.chapter.chapterNumber),
                    )

                    else -> item.chapter.name
                }
                MangaChapterListItem(
                    title = title,
                    date = relativeDateTimeText(item.chapter.dateUpload),
                    readProgress = item.chapter.lastPageRead
                        .takeIf { !item.chapter.read && it > 0L }
                        ?.let {
                            stringResource(
                                MR.strings.chapter_progress,
                                it + 1,
                            )
                        },
                    scanlator = item.chapter.scanlator.takeIf { !it.isNullOrBlank() },
                    read = item.chapter.read,
                    bookmark = item.chapter.bookmark,
                    selected = item.selected,
                    downloadIndicatorEnabled = !isAnyChapterSelected && !manga.isLocal(),
                    downloadStateProvider = { item.downloadState },
                    downloadProgressProvider = { item.downloadProgress },
                    chapterSwipeStartAction = chapterSwipeStartAction,
                    chapterSwipeEndAction = chapterSwipeEndAction,
                    onLongClick = {
                        onChapterSelected(item, !item.selected, true, true)
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    },
                    onClick = {
                        onChapterItemClick(
                            chapterItem = item,
                            isAnyChapterSelected = isAnyChapterSelected,
                            onToggleSelection = { onChapterSelected(item, !item.selected, true, false) },
                            onChapterClicked = onChapterClicked,
                        )
                    },
                    onDownloadClick = if (onDownloadChapter != null) {
                        { onDownloadChapter(listOf(item), it) }
                    } else {
                        null
                    },
                    onChapterSwipe = {
                        onChapterSwipe(item, it)
                    },
                    chapterNumberLabel = if (item.chapter.isRecognizedNumber) {
                        formatChapterNumber(item.chapter.chapterNumber)
                    } else {
                        null
                    },
                    coverUrl = manga.thumbnailUrl,
                    isNextUnread = item.id == nextUnreadId,
                    compact = compact,
                )
            }
        }
    }
}

private val GENERIC_CHAPTER_NAME = Regex(
    """^(?:chapter|chap\.?|ch\.?|episode|ep\.?|الفصل|فصل|الحلقة|حلقة)\s*[-_:/\#]?\s*([0-9٠-٩۰-۹]+(?:\.[0-9]+)?)$""",
    RegexOption.IGNORE_CASE,
)

/** Number from a bare generic name ("Chapter 0", "الفصل ١٣٧"), else null. */
private fun genericChapterNameNumber(name: String): Double? {
    val raw = GENERIC_CHAPTER_NAME.matchEntire(name.trim())?.groupValues?.get(1)
        ?: return null
    val normalized = buildString(raw.length) {
        for (char in raw) {
            append(
                when (char) {
                    in '٠'..'٩' -> '0' + (char - '٠')
                    in '۰'..'۹' -> '0' + (char - '۰')
                    else -> char
                },
            )
        }
    }
    return normalized.toDoubleOrNull()
}

private fun onChapterItemClick(
    chapterItem: ChapterList.Item,
    isAnyChapterSelected: Boolean,
    onToggleSelection: (Boolean) -> Unit,
    onChapterClicked: (Chapter) -> Unit,
) {
    when {
        chapterItem.selected -> onToggleSelection(false)
        isAnyChapterSelected -> onToggleSelection(true)
        else -> onChapterClicked(chapterItem.chapter)
    }
}
