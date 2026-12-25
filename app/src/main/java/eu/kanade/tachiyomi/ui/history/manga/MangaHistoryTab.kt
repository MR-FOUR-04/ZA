package eu.kanade.tachiyomi.ui.history.manga

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.FilterAlt
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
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
import eu.kanade.presentation.category.components.ChangeCategoryDialog
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.TabContent
import eu.kanade.presentation.entries.manga.DuplicateMangaDialog
import eu.kanade.presentation.history.HistoryDeleteAllDialog
import eu.kanade.presentation.history.HistoryDeleteDialog
import eu.kanade.presentation.history.manga.MangaHistoryScreen
import eu.kanade.presentation.history.manga.MangaHistoryUiModel
import eu.kanade.presentation.theme.components.EmptyState
import eu.kanade.tachiyomi.ui.browse.manga.migration.search.MigrateMangaDialog
import eu.kanade.tachiyomi.ui.browse.manga.migration.search.MigrateMangaDialogScreenModel
import eu.kanade.tachiyomi.ui.category.CategoriesTab
import eu.kanade.tachiyomi.ui.entries.manga.MangaScreen
import eu.kanade.tachiyomi.ui.home.HomeScreen
import eu.kanade.tachiyomi.ui.library.unified.VerseTierHiddenNotice
import eu.kanade.tachiyomi.ui.main.MainActivity
import eu.kanade.tachiyomi.ui.reader.ReaderActivity
import eu.kanade.tachiyomi.ui.sources.ContentTierDialog
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.domain.items.chapter.model.Chapter
import tachiyomi.i18n.MR
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.i18n.aniyomi.label_history
import tachiyomi.i18n.clear_history_completed
import tachiyomi.i18n.internal_error
import tachiyomi.i18n.no_next_chapter
import tachiyomi.i18n.pref_clear_history
import tachiyomi.i18n.verse_discover_change_content_setting
import tachiyomi.i18n.verse_library_tier_hidden_count
import tachiyomi.i18n.verse_library_tier_hidden_one
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.LoadingScreen

val resumeLastChapterReadEvent = Channel<Unit>()

@Composable
fun Screen.mangaHistoryTab(
    context: Context,
    fromMore: Boolean,
): TabContent {
    val snackbarHostState = SnackbarHostState()

    val navigator = LocalNavigator.currentOrThrow
    val screenModel = rememberScreenModel { MangaHistoryScreenModel() }
    val state by screenModel.state.collectAsState()
    val searchQuery by screenModel.query.collectAsState()

    suspend fun openChapter(context: Context, chapter: Chapter?) {
        if (chapter != null) {
            val intent = ReaderActivity.newIntent(context, chapter.mangaId, chapter.id)
            context.startActivity(intent)
        } else {
            snackbarHostState.showSnackbar(context.stringResource(MR.strings.no_next_chapter))
        }
    }

    val scope = rememberCoroutineScope()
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

    return TabContent(
        titleRes = AYMR.strings.label_history,
        searchEnabled = true,
        content = { contentPadding, _ ->
            var showTierDialog by rememberSaveable { mutableStateOf(false) }
            // All-hidden is a tier state, not "nothing read
            // recently": when every loaded title is hidden,
            // the tier copy leads and the notice steps aside.
            // No extensionsReady gate: unknown warnings
            // never hide a title, so all-hidden already
            // means every title is proven explicit, even
            // before the extension managers load.
            val tierAllHidden = state.hiddenAdultCount > 0 &&
                state.list?.none { it is MangaHistoryUiModel.Item } == true
            Column(modifier = Modifier.fillMaxSize()) {
                if (!tierAllHidden) {
                    VerseTierHiddenNotice(
                        hiddenCount = state.hiddenAdultCount,
                        onChangeSetting = { showTierDialog = true },
                        extensionsReady = state.extensionsReady,
                    )
                }
                Box(modifier = Modifier.weight(1f)) {
                    if (state.list == null) {
                        // Nothing has published yet; an empty
                        // published list is a real empty (or
                        // all-explicit-hidden) state, not a
                        // pre-init artifact.
                        LoadingScreen(modifier = Modifier.fillMaxSize())
                        SnackbarHost(
                            hostState = snackbarHostState,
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
                            hostState = snackbarHostState,
                            modifier = Modifier.align(Alignment.BottomCenter),
                        )
                    } else {
                        MangaHistoryScreen(
                            state = state,
                            searchQuery = searchQuery,
                            onClearSearch = { screenModel.search(null) },
                            snackbarHostState = snackbarHostState,
                            onClickCover = { navigator.push(MangaScreen(it)) },
                            onClickResume = screenModel::getNextChapterForManga,
                            onDialogChange = screenModel::setDialog,
                            onClickFavorite = screenModel::addFavorite,
                        )
                    }
                }
            }
            if (showTierDialog) {
                ContentTierDialog(onDismiss = { showTierDialog = false })
            }

            val onDismissRequest = { screenModel.setDialog(null) }
            when (val dialog = state.dialog) {
                is MangaHistoryScreenModel.Dialog.Delete -> {
                    HistoryDeleteDialog(
                        onDismissRequest = onDismissRequest,
                        onDelete = { all ->
                            if (all) {
                                screenModel.removeAllFromHistory(dialog.history.mangaId)
                            } else {
                                screenModel.removeFromHistory(dialog.history)
                            }
                        },
                        isManga = true,
                    )
                }

                is MangaHistoryScreenModel.Dialog.DeleteAll -> {
                    HistoryDeleteAllDialog(
                        onDismissRequest = onDismissRequest,
                        onDelete = screenModel::removeAllHistory,
                    )
                }

                is MangaHistoryScreenModel.Dialog.DuplicateManga -> {
                    DuplicateMangaDialog(
                        onDismissRequest = onDismissRequest,
                        onConfirm = {
                            screenModel.addFavorite(dialog.manga)
                        },
                        onOpenManga = { navigator.push(MangaScreen(dialog.duplicate.id)) },
                        onMigrate = {
                            screenModel.showMigrateDialog(dialog.manga, dialog.duplicate)
                        },
                    )
                }

                is MangaHistoryScreenModel.Dialog.ChangeCategory -> {
                    ChangeCategoryDialog(
                        initialSelection = dialog.initialSelection,
                        onDismissRequest = onDismissRequest,
                        onEditCategories = {
                            navigator.push(CategoriesTab)
                            CategoriesTab.showMangaCategory()
                        },
                        onConfirm = { include, _ ->
                            screenModel.moveMangaToCategoriesAndAddToLibrary(dialog.manga, include)
                        },
                    )
                }

                is MangaHistoryScreenModel.Dialog.Migrate -> {
                    MigrateMangaDialog(
                        oldManga = dialog.oldManga,
                        newManga = dialog.newManga,
                        screenModel = MigrateMangaDialogScreenModel(),
                        onDismissRequest = onDismissRequest,
                        onClickTitle = { navigator.push(MangaScreen(dialog.oldManga.id)) },
                        onPopScreen = { navigator.replace(MangaScreen(dialog.newManga.id)) },
                    )
                }

                null -> {}
            }

            LaunchedEffect(state.list) {
                if (state.list != null) {
                    (context as? MainActivity)?.ready = true
                }
            }

            LaunchedEffect(Unit) {
                screenModel.events.collectLatest { e ->
                    when (e) {
                        MangaHistoryScreenModel.Event.InternalError ->
                            snackbarHostState.showSnackbar(context.stringResource(MR.strings.internal_error))

                        MangaHistoryScreenModel.Event.HistoryCleared ->
                            snackbarHostState.showSnackbar(context.stringResource(MR.strings.clear_history_completed))

                        is MangaHistoryScreenModel.Event.OpenChapter -> openChapter(context, e.chapter)
                    }
                }
            }

            LaunchedEffect(Unit) {
                resumeLastChapterReadEvent.receiveAsFlow().collectLatest {
                    openChapter(context, screenModel.getNextChapter())
                }
            }
        },
        actions =
        persistentListOf(
            AppBar.Action(
                title = stringResource(MR.strings.pref_clear_history),
                icon = Icons.Outlined.DeleteSweep,
                onClick = { screenModel.setDialog(MangaHistoryScreenModel.Dialog.DeleteAll) },
            ),
        ),
        navigateUp = navigateUp,
    )
}
