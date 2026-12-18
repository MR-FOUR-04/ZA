package eu.kanade.tachiyomi.ui.sources

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.browse.anime.AnimeExtensionScreen
import eu.kanade.presentation.browse.manga.MangaExtensionScreen
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.extension.anime.model.AnimeExtension
import eu.kanade.tachiyomi.extension.manga.model.MangaExtension
import eu.kanade.tachiyomi.ui.browse.anime.extension.AnimeExtensionsScreenModel
import eu.kanade.tachiyomi.ui.browse.anime.extension.details.AnimeExtensionDetailsScreen
import eu.kanade.tachiyomi.ui.browse.manga.extension.MangaExtensionsScreenModel
import eu.kanade.tachiyomi.ui.browse.manga.extension.details.MangaExtensionDetailsScreen
import eu.kanade.tachiyomi.ui.webview.WebViewScreen
import eu.kanade.tachiyomi.util.system.isPackageInstalled
import tachiyomi.i18n.MR
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource

/**
 * Full-screen manga extensions (formerly a Browse pager tab). Available
 * extensions show a prominent Install button; untrusted ones explain
 * themselves and offer one-tap trust or "add the matching store".
 */
class MangaExtensionsScreen : Screen() {

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current
        val screenModel = rememberScreenModel { MangaExtensionsScreenModel() }
        val state by screenModel.state.collectAsState()
        var searchVisible by remember { mutableStateOf(false) }
        var privateExtensionToUninstall by remember { mutableStateOf<MangaExtension?>(null) }

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = stringResource(AYMR.strings.label_manga_extensions),
                    navigateUp = navigator::pop,
                    scrollBehavior = scrollBehavior,
                    actions = {
                        IconButton(onClick = { searchVisible = !searchVisible }) {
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
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = androidx.compose.material3.MaterialTheme.padding.medium),
                    )
                }
                MangaExtensionScreen(
                    state = state,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(),
                    searchQuery = state.searchQuery,
                    onLongClickItem = { extension ->
                        when (extension) {
                            is MangaExtension.Available -> screenModel.installExtension(extension)
                            else -> {
                                if (context.isPackageInstalled(extension.pkgName)) {
                                    screenModel.uninstallExtension(extension)
                                } else {
                                    privateExtensionToUninstall = extension
                                }
                            }
                        }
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

        privateExtensionToUninstall?.let { extension ->
            AlertDialog(
                title = { Text(text = stringResource(MR.strings.ext_confirm_remove)) },
                text = {
                    Text(
                        text = stringResource(
                            MR.strings.remove_private_extension_message,
                            extension.name,
                        ),
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            screenModel.uninstallExtension(extension)
                            privateExtensionToUninstall = null
                        },
                    ) {
                        Text(text = stringResource(MR.strings.ext_remove))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { privateExtensionToUninstall = null }) {
                        Text(text = stringResource(MR.strings.action_cancel))
                    }
                },
                onDismissRequest = { privateExtensionToUninstall = null },
            )
        }
    }
}

/** Full-screen anime extensions; see [MangaExtensionsScreen]. */
class AnimeExtensionsScreen : Screen() {

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current
        val screenModel = rememberScreenModel { AnimeExtensionsScreenModel() }
        val state by screenModel.state.collectAsState()
        var searchVisible by remember { mutableStateOf(false) }
        var privateExtensionToUninstall by remember { mutableStateOf<AnimeExtension?>(null) }

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = stringResource(AYMR.strings.label_anime_extensions),
                    navigateUp = navigator::pop,
                    scrollBehavior = scrollBehavior,
                    actions = {
                        IconButton(onClick = { searchVisible = !searchVisible }) {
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
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = androidx.compose.material3.MaterialTheme.padding.medium),
                    )
                }
                AnimeExtensionScreen(
                    state = state,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(),
                    searchQuery = state.searchQuery,
                    onLongClickItem = { extension ->
                        when (extension) {
                            is AnimeExtension.Available -> screenModel.installExtension(extension)
                            else -> {
                                if (context.isPackageInstalled(extension.pkgName)) {
                                    screenModel.uninstallExtension(extension)
                                } else {
                                    privateExtensionToUninstall = extension
                                }
                            }
                        }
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

        privateExtensionToUninstall?.let { extension ->
            AlertDialog(
                title = { Text(text = stringResource(MR.strings.ext_confirm_remove)) },
                text = {
                    Text(
                        text = stringResource(
                            MR.strings.remove_private_extension_message,
                            extension.name,
                        ),
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            screenModel.uninstallExtension(extension)
                            privateExtensionToUninstall = null
                        },
                    ) {
                        Text(text = stringResource(MR.strings.ext_remove))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { privateExtensionToUninstall = null }) {
                        Text(text = stringResource(MR.strings.action_cancel))
                    }
                },
                onDismissRequest = { privateExtensionToUninstall = null },
            )
        }
    }
}
