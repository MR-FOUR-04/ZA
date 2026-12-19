package eu.kanade.tachiyomi.ui.sources

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.browse.anime.AnimeExtensionScreen
import eu.kanade.presentation.browse.manga.MangaExtensionScreen
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.theme.VerseRadius
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.ui.browse.anime.extension.AnimeExtensionsScreenModel
import eu.kanade.tachiyomi.ui.browse.anime.extension.details.AnimeExtensionDetailsScreen
import eu.kanade.tachiyomi.ui.browse.manga.extension.MangaExtensionsScreenModel
import eu.kanade.tachiyomi.ui.browse.manga.extension.details.MangaExtensionDetailsScreen
import eu.kanade.tachiyomi.ui.webview.WebViewScreen
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_search
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.i18n.aniyomi.label_anime_extensions
import tachiyomi.i18n.aniyomi.label_manga_extensions
import tachiyomi.i18n.verse_sources_clear_search
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource

/**
 * Full-screen manga extensions (formerly a Browse pager tab). Available
 * extensions show a prominent Install button; untrusted ones explain
 * themselves and offer one-tap trust or "add the matching store".
 * Search never traps the user: Back (or the top-bar arrow) clears
 * an active search first, and hiding the field clears its query.
 */
class MangaExtensionsScreen : Screen() {

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val screenModel = rememberScreenModel { MangaExtensionsScreenModel() }
        val state by screenModel.state.collectAsState()
        var searchVisible by remember { mutableStateOf(false) }

        fun clearSearch() {
            screenModel.search(null)
            searchVisible = false
        }

        BackHandler(enabled = searchVisible) { clearSearch() }

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = stringResource(AYMR.strings.label_manga_extensions),
                    navigateUp = {
                        if (searchVisible) clearSearch() else navigator.pop()
                    },
                    scrollBehavior = scrollBehavior,
                    actions = {
                        IconButton(
                            onClick = {
                                if (searchVisible) {
                                    clearSearch()
                                } else {
                                    searchVisible = true
                                }
                            },
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = stringResource(MR.strings.action_search),
                            )
                        }
                    },
                )
            },
        ) { paddingValues ->
            Column(modifier = Modifier.padding(paddingValues)) {
                if (searchVisible) {
                    OutlinedTextField(
                        value = state.searchQuery.orEmpty(),
                        onValueChange = { screenModel.search(it) },
                        placeholder = { Text(text = stringResource(MR.strings.action_search)) },
                        trailingIcon = if (!state.searchQuery.isNullOrEmpty()) {
                            {
                                IconButton(onClick = { screenModel.search("") }) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = stringResource(
                                            MR.strings.verse_sources_clear_search,
                                        ),
                                    )
                                }
                            }
                        } else {
                            null
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(VerseRadius.card),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = MaterialTheme.padding.medium),
                    )
                }
                MangaExtensionScreen(
                    state = state,
                    contentPadding = PaddingValues(),
                    searchQuery = state.searchQuery,
                    // Long-press opens details; installing only ever
                    // happens from the visible Install button.
                    onLongClickItem = { extension ->
                        navigator.push(MangaExtensionDetailsScreen(extension.pkgName))
                    },
                    onClickItemCancel = screenModel::cancelInstallUpdateExtension,
                    onClickUpdateAll = screenModel::updateAllExtensions,
                    onOpenWebView = { extension ->
                        extension.sources.getOrNull(0)?.let {
                            navigator.push(
                                WebViewScreen(
                                    url = it.baseUrl,
                                    initialTitle = it.name,
                                    sourceId = it.id,
                                ),
                            )
                        }
                    },
                    onInstallExtension = screenModel::installExtension,
                    onOpenExtension = { navigator.push(MangaExtensionDetailsScreen(it.pkgName)) },
                    onTrustExtension = { screenModel.trustExtension(it) },
                    onUninstallExtension = { screenModel.uninstallExtension(it) },
                    onUpdateExtension = screenModel::updateExtension,
                    onRefresh = screenModel::findAvailableExtensions,
                    onAddStoreAndTrust = { screenModel.addStoreAndTrust(it) },
                )
            }
        }
    }
}

/** Full-screen anime extensions; see [MangaExtensionsScreen]. */
class AnimeExtensionsScreen : Screen() {

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val screenModel = rememberScreenModel { AnimeExtensionsScreenModel() }
        val state by screenModel.state.collectAsState()
        var searchVisible by remember { mutableStateOf(false) }

        fun clearSearch() {
            screenModel.search(null)
            searchVisible = false
        }

        BackHandler(enabled = searchVisible) { clearSearch() }

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = stringResource(AYMR.strings.label_anime_extensions),
                    navigateUp = {
                        if (searchVisible) clearSearch() else navigator.pop()
                    },
                    scrollBehavior = scrollBehavior,
                    actions = {
                        IconButton(
                            onClick = {
                                if (searchVisible) {
                                    clearSearch()
                                } else {
                                    searchVisible = true
                                }
                            },
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = stringResource(MR.strings.action_search),
                            )
                        }
                    },
                )
            },
        ) { paddingValues ->
            Column(modifier = Modifier.padding(paddingValues)) {
                if (searchVisible) {
                    OutlinedTextField(
                        value = state.searchQuery.orEmpty(),
                        onValueChange = { screenModel.search(it) },
                        placeholder = { Text(text = stringResource(MR.strings.action_search)) },
                        trailingIcon = if (!state.searchQuery.isNullOrEmpty()) {
                            {
                                IconButton(onClick = { screenModel.search("") }) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = stringResource(
                                            MR.strings.verse_sources_clear_search,
                                        ),
                                    )
                                }
                            }
                        } else {
                            null
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(VerseRadius.card),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = MaterialTheme.padding.medium),
                    )
                }
                AnimeExtensionScreen(
                    state = state,
                    contentPadding = PaddingValues(),
                    searchQuery = state.searchQuery,
                    // Long-press opens details; installing only ever
                    // happens from the visible Install button.
                    onLongClickItem = { extension ->
                        navigator.push(AnimeExtensionDetailsScreen(extension.pkgName))
                    },
                    onClickItemCancel = screenModel::cancelInstallUpdateExtension,
                    onClickUpdateAll = screenModel::updateAllExtensions,
                    onOpenWebView = { extension ->
                        extension.sources.getOrNull(0)?.let {
                            navigator.push(
                                WebViewScreen(
                                    url = it.baseUrl,
                                    initialTitle = it.name,
                                    sourceId = it.id,
                                ),
                            )
                        }
                    },
                    onInstallExtension = screenModel::installExtension,
                    onOpenExtension = { navigator.push(AnimeExtensionDetailsScreen(it.pkgName)) },
                    onTrustExtension = { screenModel.trustExtension(it) },
                    onUninstallExtension = { screenModel.uninstallExtension(it) },
                    onUpdateExtension = screenModel::updateExtension,
                    onRefresh = screenModel::findAvailableExtensions,
                    onAddStoreAndTrust = { screenModel.addStoreAndTrust(it) },
                )
            }
        }
    }
}
