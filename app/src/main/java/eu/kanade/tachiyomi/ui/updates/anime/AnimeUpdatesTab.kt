package eu.kanade.tachiyomi.ui.updates.anime

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.FilterAlt
import androidx.compose.material.icons.outlined.FlipToBack
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material3.SnackbarHost
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.NavigatorAdaptiveSheet
import eu.kanade.presentation.components.TabContent
import eu.kanade.presentation.entries.anime.EpisodeOptionsDialogScreen
import eu.kanade.presentation.theme.components.EmptyState
import eu.kanade.presentation.updates.UpdatesDeleteConfirmationDialog
import eu.kanade.presentation.updates.anime.AnimeUpdateScreen
import eu.kanade.tachiyomi.ui.entries.anime.AnimeScreen
import eu.kanade.tachiyomi.ui.home.HomeScreen
import eu.kanade.tachiyomi.ui.library.unified.VerseTierHiddenNotice
import eu.kanade.tachiyomi.ui.main.MainActivity
import eu.kanade.tachiyomi.ui.player.settings.PlayerPreferences
import eu.kanade.tachiyomi.ui.sources.ContentTierDialog
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import mihon.feature.upcoming.anime.UpcomingAnimeScreen
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_select_all
import tachiyomi.i18n.action_select_inverse
import tachiyomi.i18n.action_update_library
import tachiyomi.i18n.action_view_upcoming
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.i18n.aniyomi.label_anime_updates
import tachiyomi.i18n.internal_error
import tachiyomi.i18n.update_already_running
import tachiyomi.i18n.updating_library
import tachiyomi.i18n.verse_discover_change_content_setting
import tachiyomi.i18n.verse_library_tier_hidden_count
import tachiyomi.i18n.verse_library_tier_hidden_one
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.LoadingScreen
import uy.kohesive.injekt.injectLazy

@Composable
fun Screen.animeUpdatesTab(
    context: Context,
    fromMore: Boolean,
): TabContent {
    val navigator = LocalNavigator.currentOrThrow
    val screenModel = rememberScreenModel { AnimeUpdatesScreenModel() }
    val scope = rememberCoroutineScope()
    val state by screenModel.state.collectAsState()

    val navigateUp: (() -> Unit)? = if (fromMore) {
        {
            if (navigator.lastItem == HomeScreen) {
                scope.launch { HomeScreen.openTab(HomeScreen.Tab.More(toDownloads = false)) }
            } else {
                navigator.pop()
            }
        }
    } else {
        null
    }

    suspend fun openEpisode(updateItem: AnimeUpdatesItem, altPlayer: Boolean = false) {
        val playerPreferences: PlayerPreferences by injectLazy()
        val update = updateItem.update
        val extPlayer = playerPreferences.alwaysUseExternalPlayer().get() != altPlayer
        MainActivity.startPlayerActivity(context, update.animeId, update.episodeId, extPlayer, update.sourceId)
    }

    return TabContent(
        titleRes = AYMR.strings.label_anime_updates,
        searchEnabled = false,
        content = { contentPadding, _ ->
            var showTierDialog by rememberSaveable { mutableStateOf(false) }
            // All-hidden in the shown day scope is a tier
            // state, not "no recent updates": the tier copy
            // leads and the notice steps aside.
            val tierAllHidden = state.extensionsReady &&
                !state.isLoading &&
                state.hiddenAdultCount > 0 &&
                state.shownScopeEmpty
            // The inner screen owns a Scaffold (selection bar +
            // snackbar host): it must sit in a weighted Box so
            // both stay inside the visible area, like History.
            Column(modifier = Modifier.fillMaxSize()) {
                if (!tierAllHidden) {
                    VerseTierHiddenNotice(
                        hiddenCount = state.hiddenAdultCount,
                        onChangeSetting = { showTierDialog = true },
                        extensionsReady = state.extensionsReady,
                    )
                }
                eu.kanade.presentation.updates.UpdatesDayFilterChips(
                    selected = state.dayFilter,
                    onSelect = screenModel::setDayFilter,
                )
                Box(modifier = Modifier.weight(1f)) {
                    if (!state.extensionsReady &&
                        !state.isLoading &&
                        state.shownScopeEmpty
                    ) {
                        // Pre-init the filter runs fail-closed:
                        // an empty scope here is not "no
                        // recent updates" yet, so show loading
                        // until the counts settle.
                        LoadingScreen(modifier = Modifier.fillMaxSize())
                        SnackbarHost(
                            hostState = screenModel.snackbarHostState,
                            modifier = Modifier.align(Alignment.BottomCenter),
                        )
                    } else if (tierAllHidden) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            EmptyState(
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
                                actionLabel = stringResource(
                                    MR.strings.verse_discover_change_content_setting,
                                ),
                                onAction = { showTierDialog = true },
                                icon = Icons.Outlined.FilterAlt,
                            )
                        }
                        SnackbarHost(
                            hostState = screenModel.snackbarHostState,
                            modifier = Modifier.align(Alignment.BottomCenter),
                        )
                    } else {
                        AnimeUpdateScreen(
                            state = state,
                            snackbarHostState = screenModel.snackbarHostState,
                            lastUpdated = screenModel.lastUpdated,
                            onClickCover = { item -> navigator.push(AnimeScreen(item.update.animeId)) },
                            onSelectAll = screenModel::toggleAllSelection,
                            onInvertSelection = screenModel::invertSelection,
                            onUpdateLibrary = screenModel::updateLibrary,
                            onDownloadEpisode = screenModel::downloadEpisodes,
                            onMultiBookmarkClicked = screenModel::bookmarkUpdates,
                            onMultiFillermarkClicked = screenModel::fillermarkUpdates,
                            onMultiMarkAsSeenClicked = screenModel::markUpdatesSeen,
                            onMultiDeleteClicked = screenModel::showConfirmDeleteEpisodes,
                            onUpdateSelected = screenModel::toggleSelection,
                            onOpenEpisode = { updateItem: AnimeUpdatesItem, altPlayer: Boolean ->
                                scope.launchIO {
                                    openEpisode(updateItem, altPlayer)
                                }
                                Unit
                            },
                        )
                    }
                }
            }

            if (showTierDialog) {
                ContentTierDialog(onDismiss = { showTierDialog = false })
            }

            val onDismissDialog = { screenModel.setDialog(null) }
            when (val dialog = state.dialog) {
                is AnimeUpdatesScreenModel.Dialog.DeleteConfirmation -> {
                    UpdatesDeleteConfirmationDialog(
                        onDismissRequest = onDismissDialog,
                        onConfirm = { screenModel.deleteEpisodes(dialog.toDelete) },
                        isManga = false,
                    )
                }

                is AnimeUpdatesScreenModel.Dialog.ShowQualities -> {
                    EpisodeOptionsDialogScreen.onDismissDialog = onDismissDialog
                    NavigatorAdaptiveSheet(
                        screen = EpisodeOptionsDialogScreen(
                            useExternalDownloader = screenModel.useExternalDownloader,
                            episodeTitle = dialog.episodeTitle,
                            episodeId = dialog.episodeId,
                            animeId = dialog.animeId,
                            sourceId = dialog.sourceId,
                        ),
                        onDismissRequest = onDismissDialog,
                    )
                }

                null -> {}
            }

            LaunchedEffect(Unit) {
                screenModel.events.collectLatest { event ->
                    when (event) {
                        AnimeUpdatesScreenModel.Event.InternalError -> screenModel.snackbarHostState.showSnackbar(
                            context.stringResource(
                                MR.strings.internal_error,
                            ),
                        )

                        is AnimeUpdatesScreenModel.Event.LibraryUpdateTriggered -> {
                            val msg = if (event.started) {
                                MR.strings.updating_library
                            } else {
                                MR.strings.update_already_running
                            }
                            screenModel.snackbarHostState.showSnackbar(context.stringResource(msg))
                        }
                    }
                }
            }

            LaunchedEffect(state.selectionMode) {
                HomeScreen.showBottomNav(!state.selectionMode)
            }

            LaunchedEffect(state.isLoading) {
                if (!state.isLoading) {
                    (context as? MainActivity)?.ready = true
                }
            }
            DisposableEffect(Unit) {
                screenModel.resetNewUpdatesCount()

                onDispose {
                    screenModel.resetNewUpdatesCount()
                }
            }
        },
        actions =
        if (screenModel.state.collectAsState().value.selected.isNotEmpty()) {
            persistentListOf(
                AppBar.Action(
                    title = stringResource(MR.strings.action_select_all),
                    icon = Icons.Outlined.SelectAll,
                    onClick = { screenModel.toggleAllSelection(true) },
                ),
                AppBar.Action(
                    title = stringResource(MR.strings.action_select_inverse),
                    icon = Icons.Outlined.FlipToBack,
                    onClick = { screenModel.invertSelection() },
                ),
            )
        } else {
            persistentListOf(
                AppBar.Action(
                    title = stringResource(MR.strings.action_view_upcoming),
                    icon = Icons.Outlined.CalendarMonth,
                    onClick = { navigator.push(UpcomingAnimeScreen()) },
                ),
                AppBar.Action(
                    title = stringResource(MR.strings.action_update_library),
                    icon = Icons.Outlined.Refresh,
                    onClick = { screenModel.updateLibrary() },
                ),
            )
        },
        navigateUp = navigateUp,
    )
}
