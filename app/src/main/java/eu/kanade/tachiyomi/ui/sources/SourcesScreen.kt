package eu.kanade.tachiyomi.ui.sources

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Store
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.TabbedScreen
import eu.kanade.presentation.more.settings.screen.SettingsBrowseScreen
import eu.kanade.presentation.more.settings.screen.browse.AnimeExtensionStoresScreen
import eu.kanade.presentation.more.settings.screen.browse.CommunityStoresDialog
import eu.kanade.presentation.more.settings.screen.browse.CommunityStoresScreen
import eu.kanade.presentation.more.settings.screen.browse.CommunityStoresScreenModel
import eu.kanade.presentation.more.settings.screen.browse.CommunityStoresState
import eu.kanade.presentation.more.settings.screen.browse.MangaExtensionStoresScreen
import eu.kanade.presentation.more.settings.screen.browse.components.community.CommunityStoresEnableAllDialog
import eu.kanade.presentation.more.settings.screen.browse.components.community.CommunityStoresSummaryDialog
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.ui.browse.anime.extension.details.AnimeSourcePreferencesScreen
import eu.kanade.tachiyomi.ui.browse.anime.migration.sources.migrateAnimeSourceTab
import eu.kanade.tachiyomi.ui.browse.anime.source.browse.BrowseAnimeSourceScreen
import eu.kanade.tachiyomi.ui.browse.manga.extension.details.MangaSourcePreferencesScreen
import eu.kanade.tachiyomi.ui.browse.manga.migration.sources.migrateMangaSourceTab
import eu.kanade.tachiyomi.ui.browse.manga.source.browse.BrowseMangaSourceScreen
import eu.kanade.tachiyomi.ui.library.unified.TypeBadge
import kotlinx.collections.immutable.persistentListOf
import mihon.domain.communitystore.model.CommunityStore
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.LoadingScreen

/**
 * Sources & extensions, consolidated: your installed sources, the
 * extension catalogs to add more, and the stores behind them. Verse
 * hosts nothing — your library, your sources.
 */
data class SourcesScreen(
    val initialSection: Section = Section.Sources,
) : Screen() {

    enum class Section {
        Sources,
        MangaExtensions,
        AnimeExtensions,
    }

    @OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val screenModel = rememberScreenModel { SourcesScreenModel() }
        val state by screenModel.state.collectAsState()

        val storesModel = rememberScreenModel { CommunityStoresScreenModel() }
        val storesState by storesModel.state.collectAsState()
        val noStoresEnabled = (storesState as? CommunityStoresState.Success)
            ?.enabledIds?.isEmpty() == true

        var optionsSource by remember { mutableStateOf<SourcesScreenModel.SourceItem?>(null) }

        androidx.compose.runtime.LaunchedEffect(initialSection) {
            when (initialSection) {
                Section.MangaExtensions -> navigator.push(MangaExtensionsScreen())
                Section.AnimeExtensions -> navigator.push(AnimeExtensionsScreen())
                Section.Sources -> Unit
            }
        }

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = stringResource(MR.strings.sources_title),
                    navigateUp = navigator::pop,
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { paddingValues ->
            if (state.isLoading) {
                LoadingScreen(Modifier.padding(paddingValues))
                return@Scaffold
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
                contentPadding = PaddingValues(bottom = MaterialTheme.padding.large),
            ) {
                item(key = "intro") {
                    Text(
                        text = stringResource(MR.strings.sources_intro),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(
                            horizontal = MaterialTheme.padding.medium,
                            vertical = MaterialTheme.padding.small,
                        ),
                    )
                }

                if (noStoresEnabled) {
                    item(key = "setup") {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(
                                    horizontal = MaterialTheme.padding.medium,
                                    vertical = MaterialTheme.padding.small,
                                ),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            ),
                        ) {
                            Column(
                                modifier = Modifier.padding(MaterialTheme.padding.medium),
                                verticalArrangement = Arrangement.spacedBy(
                                    MaterialTheme.padding.small,
                                ),
                            ) {
                                Text(
                                    text = stringResource(MR.strings.home_setup_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                                Text(
                                    text = stringResource(MR.strings.home_setup_message),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                                Button(
                                    onClick = {
                                        storesModel.showEnableAllDialog(CommunityStore.Side.MANGA)
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(text = stringResource(MR.strings.home_setup_enable_manga))
                                }
                                Button(
                                    onClick = {
                                        storesModel.showEnableAllDialog(CommunityStore.Side.ANIME)
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(text = stringResource(MR.strings.home_setup_enable_anime))
                                }
                            }
                        }
                    }
                }

                item(key = "my-sources-header") {
                    SectionTitle(text = stringResource(MR.strings.sources_my_sources))
                }

                item(key = "search") {
                    OutlinedTextField(
                        value = state.searchQuery,
                        onValueChange = screenModel::search,
                        placeholder = { Text(text = stringResource(MR.strings.sources_search_hint)) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = null,
                            )
                        },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = MaterialTheme.padding.medium),
                    )
                }

                if (state.filteredSources.isEmpty()) {
                    item(key = "no-sources") {
                        Text(
                            text = stringResource(MR.strings.sources_none_installed),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(MaterialTheme.padding.medium),
                        )
                    }
                }

                if (state.mangaSources.isNotEmpty()) {
                    item(key = "manga-sources-header") {
                        SubSectionTitle(text = stringResource(MR.strings.work_type_manga))
                    }
                    items(state.mangaSources, key = { it.key }) { source ->
                        SourceRow(
                            source = source,
                            onClick = {
                                navigator.push(BrowseMangaSourceScreen(source.id, null))
                            },
                            onLongClick = { optionsSource = source },
                            onTogglePin = { screenModel.togglePin(source) },
                        )
                    }
                }

                if (state.animeSources.isNotEmpty()) {
                    item(key = "anime-sources-header") {
                        SubSectionTitle(text = stringResource(MR.strings.work_type_anime))
                    }
                    items(state.animeSources, key = { it.key }) { source ->
                        SourceRow(
                            source = source,
                            onClick = {
                                navigator.push(BrowseAnimeSourceScreen(source.id, null))
                            },
                            onLongClick = { optionsSource = source },
                            onTogglePin = { screenModel.togglePin(source) },
                        )
                    }
                }

                item(key = "extensions-header") {
                    SectionTitle(text = stringResource(MR.strings.sources_add_extensions))
                }

                item(key = "manga-extensions") {
                    NavigationRow(
                        title = stringResource(MR.strings.sources_manga_extensions),
                        subtitle = extensionsSubtitle(
                            available = state.mangaAvailableCount,
                            updates = state.mangaUpdatesCount,
                            untrusted = state.mangaUntrustedCount,
                        ),
                        icon = { Icon(Icons.Outlined.Extension, contentDescription = null) },
                        onClick = { navigator.push(MangaExtensionsScreen()) },
                    )
                }

                item(key = "anime-extensions") {
                    NavigationRow(
                        title = stringResource(MR.strings.sources_anime_extensions),
                        subtitle = extensionsSubtitle(
                            available = state.animeAvailableCount,
                            updates = state.animeUpdatesCount,
                            untrusted = state.animeUntrustedCount,
                        ),
                        icon = { Icon(Icons.Outlined.Extension, contentDescription = null) },
                        onClick = { navigator.push(AnimeExtensionsScreen()) },
                    )
                }

                item(key = "stores-header") {
                    SectionTitle(text = stringResource(MR.strings.sources_stores))
                }

                item(key = "community-stores") {
                    NavigationRow(
                        title = stringResource(MR.strings.communityStores_title),
                        subtitle = stringResource(MR.strings.sources_community_stores_subtitle),
                        icon = { Icon(Icons.Outlined.Store, contentDescription = null) },
                        onClick = { navigator.push(CommunityStoresScreen()) },
                    )
                }

                item(key = "manga-stores") {
                    NavigationRow(
                        title = stringResource(MR.strings.sources_manga_stores),
                        subtitle = stringResource(MR.strings.sources_manage_stores_subtitle),
                        icon = { Icon(Icons.Outlined.Store, contentDescription = null) },
                        onClick = { navigator.push(MangaExtensionStoresScreen()) },
                    )
                }

                item(key = "anime-stores") {
                    NavigationRow(
                        title = stringResource(MR.strings.sources_anime_stores),
                        subtitle = stringResource(MR.strings.sources_manage_stores_subtitle),
                        icon = { Icon(Icons.Outlined.Store, contentDescription = null) },
                        onClick = { navigator.push(AnimeExtensionStoresScreen()) },
                    )
                }

                item(key = "tier") {
                    NavigationRow(
                        title = stringResource(MR.strings.pref_manga_content_tier),
                        subtitle = stringResource(MR.strings.sources_tier_subtitle),
                        icon = { Icon(Icons.Outlined.Store, contentDescription = null) },
                        onClick = { navigator.push(SettingsBrowseScreen) },
                    )
                }
            }
        }

        optionsSource?.let { source ->
            SourceOptionsDialog(
                source = source,
                onDismiss = { optionsSource = null },
                onOpen = {
                    optionsSource = null
                    if (source.isAnime) {
                        navigator.push(BrowseAnimeSourceScreen(source.id, null))
                    } else {
                        navigator.push(BrowseMangaSourceScreen(source.id, null))
                    }
                },
                onTogglePin = {
                    screenModel.togglePin(source)
                    optionsSource = null
                },
                onDisable = {
                    screenModel.disableSource(source)
                    optionsSource = null
                },
                onSettings = {
                    optionsSource = null
                    if (source.isAnime) {
                        navigator.push(AnimeSourcePreferencesScreen(source.id))
                    } else {
                        navigator.push(MangaSourcePreferencesScreen(source.id))
                    }
                },
            )
        }

        val successState = storesState as? CommunityStoresState.Success
        when (val dialog = successState?.dialog) {
            is CommunityStoresDialog.ConfirmEnableAll -> {
                CommunityStoresEnableAllDialog(
                    side = dialog.side,
                    onDismissRequest = storesModel::dismissDialog,
                    onConfirm = storesModel::confirmEnableAll,
                )
            }
            is CommunityStoresDialog.Summary -> {
                CommunityStoresSummaryDialog(
                    outcomes = dialog.outcomes,
                    onDismissRequest = storesModel::dismissDialog,
                )
            }
            null -> Unit
        }
    }
}

@Composable
private fun extensionsSubtitle(available: Int, updates: Int, untrusted: Int): String {
    return buildString {
        append(stringResource(MR.strings.ext_counts_available, available))
        if (updates > 0) {
            append(" · ")
            append(stringResource(MR.strings.sources_updates_count, updates))
        }
        if (untrusted > 0) {
            append(" · ")
            append(stringResource(MR.strings.sources_untrusted_count, untrusted))
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(
            start = MaterialTheme.padding.medium,
            end = MaterialTheme.padding.medium,
            top = MaterialTheme.padding.large,
            bottom = MaterialTheme.padding.small,
        ),
    )
}

@Composable
private fun SubSectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(
            start = MaterialTheme.padding.medium,
            end = MaterialTheme.padding.medium,
            top = MaterialTheme.padding.medium,
            bottom = MaterialTheme.padding.extraSmall,
        ),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SourceRow(
    source: SourcesScreenModel.SourceItem,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onTogglePin: () -> Unit,
) {
    ListItem(
        headlineContent = {
            Text(
                text = source.name,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        supportingContent = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TypeBadge(type = source.type)
                Text(
                    text = source.lang.uppercase(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onTogglePin) {
                    Icon(
                        imageVector = if (source.isPinned) {
                            Icons.Filled.PushPin
                        } else {
                            Icons.Outlined.PushPin
                        },
                        contentDescription = stringResource(
                            if (source.isPinned) MR.strings.action_unpin else MR.strings.action_pin,
                        ),
                        tint = if (source.isPinned) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(20.dp),
                    )
                }
                Icon(
                    imageVector = Icons.Outlined.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        modifier = Modifier.combinedClickable(
            onClick = onClick,
            onLongClick = onLongClick,
        ),
    )
}

@Composable
private fun NavigationRow(
    title: String,
    subtitle: String,
    icon: @Composable () -> Unit,
    onClick: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(text = title) },
        supportingContent = {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        leadingContent = icon,
        trailingContent = {
            Icon(
                imageVector = Icons.Outlined.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        modifier = Modifier.combinedClickable(onClick = onClick, onLongClick = {}),
    )
}

@Composable
private fun SourceOptionsDialog(
    source: SourcesScreenModel.SourceItem,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onTogglePin: () -> Unit,
    onDisable: () -> Unit,
    onSettings: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = source.name) },
        text = {
            Column {
                TextButton(onClick = onOpen, modifier = Modifier.fillMaxWidth()) {
                    Text(text = stringResource(MR.strings.sources_open_source))
                }
                TextButton(onClick = onTogglePin, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = stringResource(
                            if (source.isPinned) MR.strings.action_unpin else MR.strings.action_pin,
                        ),
                    )
                }
                TextButton(onClick = onSettings, modifier = Modifier.fillMaxWidth()) {
                    Text(text = stringResource(MR.strings.action_settings))
                }
                TextButton(onClick = onDisable, modifier = Modifier.fillMaxWidth()) {
                    Text(text = stringResource(MR.strings.sources_disable_source))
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

/** Migration entry point (More → Migrate), reusing the existing tabs. */
class MigrateScreen : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        TabbedScreen(
            titleRes = MR.strings.migrate,
            tabs = persistentListOf(
                migrateMangaSourceTab().copy(navigateUp = navigator::pop),
                migrateAnimeSourceTab().copy(navigateUp = navigator::pop),
            ),
        )
    }
}
