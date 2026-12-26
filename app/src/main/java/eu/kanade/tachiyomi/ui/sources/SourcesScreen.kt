package eu.kanade.tachiyomi.ui.sources

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.domain.base.BasePreferences
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.TabbedScreen
import eu.kanade.presentation.more.settings.screen.browse.CommunityStoresScreenModel
import eu.kanade.presentation.more.settings.screen.browse.CommunityStoresState
import eu.kanade.presentation.more.settings.screen.browse.LanguageSourceItem
import eu.kanade.presentation.more.settings.screen.browse.MangaExtensionStoresScreen
import eu.kanade.presentation.theme.VerseRadius
import eu.kanade.presentation.theme.components.SectionHeader
import eu.kanade.presentation.theme.components.VersePrimaryButton
import eu.kanade.presentation.theme.components.VerseSecondaryButton
import eu.kanade.presentation.theme.verseGoldTextColor
import eu.kanade.presentation.theme.verseShimmer
import eu.kanade.presentation.util.Screen
import eu.kanade.presentation.work.workTypeLabel
import eu.kanade.tachiyomi.ui.browse.anime.extension.details.AnimeSourcePreferencesScreen
import eu.kanade.tachiyomi.ui.browse.anime.migration.sources.migrateAnimeSourceTab
import eu.kanade.tachiyomi.ui.browse.anime.source.browse.BrowseAnimeSourceScreen
import eu.kanade.tachiyomi.ui.browse.manga.extension.details.MangaSourcePreferencesScreen
import eu.kanade.tachiyomi.ui.browse.manga.migration.sources.migrateMangaSourceTab
import eu.kanade.tachiyomi.ui.browse.manga.source.browse.BrowseMangaSourceScreen
import eu.kanade.tachiyomi.ui.firstrun.VerseTourController
import eu.kanade.tachiyomi.ui.firstrun.tourTarget
import eu.kanade.tachiyomi.util.system.animatorDurationScale
import eu.kanade.tachiyomi.util.system.launchRequestPackageInstallsPermission
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.launch
import mihon.domain.communitystore.CommunityStoreCatalog
import mihon.domain.communitystore.model.CommunityStore
import mihon.domain.extension.manga.model.MangaContentTier
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_cancel
import tachiyomi.i18n.action_close
import tachiyomi.i18n.action_pin
import tachiyomi.i18n.action_retry
import tachiyomi.i18n.action_settings
import tachiyomi.i18n.action_unpin
import tachiyomi.i18n.communityStores_sectionAnime
import tachiyomi.i18n.communityStores_sectionManga
import tachiyomi.i18n.ext_counts_available
import tachiyomi.i18n.ext_permission_install_apps_warning
import tachiyomi.i18n.ext_uninstall
import tachiyomi.i18n.migrate
import tachiyomi.i18n.pref_manga_content_tier
import tachiyomi.i18n.pref_manga_content_tier_all
import tachiyomi.i18n.pref_manga_content_tier_safe_only
import tachiyomi.i18n.sources_add_extensions
import tachiyomi.i18n.sources_anime_extensions
import tachiyomi.i18n.sources_disable_source
import tachiyomi.i18n.sources_manga_extensions
import tachiyomi.i18n.sources_none_installed
import tachiyomi.i18n.sources_open_source
import tachiyomi.i18n.sources_search_hint
import tachiyomi.i18n.sources_updates_count
import tachiyomi.i18n.verse_sources_advanced_stores
import tachiyomi.i18n.verse_sources_clear_search
import tachiyomi.i18n.verse_sources_extensions_off
import tachiyomi.i18n.verse_sources_hero_title
import tachiyomi.i18n.verse_sources_hidden_by_tier_count
import tachiyomi.i18n.verse_sources_hidden_by_tier_one
import tachiyomi.i18n.verse_sources_language_tip
import tachiyomi.i18n.verse_sources_load_failed
import tachiyomi.i18n.verse_sources_manage_extensions
import tachiyomi.i18n.verse_sources_more_options_for
import tachiyomi.i18n.verse_sources_no_search_results
import tachiyomi.i18n.verse_sources_only_local
import tachiyomi.i18n.verse_sources_see_stores
import tachiyomi.i18n.verse_sources_title
import tachiyomi.i18n.verse_sources_uninstall_message
import tachiyomi.i18n.verse_sources_uninstall_title
import tachiyomi.i18n.verse_sources_untrusted_plain
import tachiyomi.i18n.verse_store_change_content_setting
import tachiyomi.i18n.verse_stores_intro_short
import tachiyomi.i18n.verse_stores_self_hosted_intro
import tachiyomi.i18n.verse_stores_self_hosted_title
import tachiyomi.i18n.verse_your_sources
import tachiyomi.i18n.work_type_anime
import tachiyomi.i18n.work_type_manga
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.TextButton
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * The sources room, rebuilt beginner-first: a hero with one gold
 * "Download all sources" button, the content setting directly
 * under it, your own sources first (search at the top, reachable
 * without scrolling past store cards), then compact store cards —
 * manga before anime — and the extension catalogs. Your sources
 * and the stores load and fail independently: a store problem
 * never hides sources the user already has.
 */
data class SourcesScreen(
    val initialSection: Section = Section.Sources,
) : Screen() {

    enum class Section {
        Sources,
        MangaExtensions,
        AnimeExtensions,
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val screenModel = rememberScreenModel { SourcesScreenModel() }
        val state by screenModel.state.collectAsState()

        val storesModel = rememberScreenModel { CommunityStoresScreenModel() }
        val storesState by storesModel.state.collectAsState()
        val storesSuccess = storesState as? CommunityStoresState.Success

        val context = LocalContext.current

        var optionsSource by remember { mutableStateOf<SourcesScreenModel.SourceItem?>(null) }
        var uninstallSource by remember { mutableStateOf<SourcesScreenModel.SourceItem?>(null) }
        var uninstallPickerItem by remember { mutableStateOf<LanguageSourceItem?>(null) }
        var showTierDialog by remember { mutableStateOf(false) }
        var showAdvancedStores by remember { mutableStateOf(false) }

        val sourcePreferences = remember { Injekt.get<SourcePreferences>() }
        val languageTipPref = remember {
            Injekt.get<BasePreferences>().sourcesLanguageTipDismissed()
        }
        val languageTipDismissed by languageTipPref.changes()
            .collectAsState(initial = languageTipPref.get())
        val contentTier by sourcePreferences.mangaContentTierChanges()
            .collectAsState(initial = sourcePreferences.mangaContentTier())

        val listState = rememberLazyListState()
        val scope = rememberCoroutineScope()

        LaunchedEffect(storesSuccess != null) {
            if (storesSuccess != null) {
                storesModel.ensureCoreCatalogsSynced()
                storesModel.refreshCuratedCatalog()
            }
        }

        LaunchedEffect(initialSection) {
            when (initialSection) {
                Section.MangaExtensions -> navigator.push(MangaExtensionsScreen())
                Section.AnimeExtensions -> navigator.push(AnimeExtensionsScreen())
                Section.Sources -> Unit
            }
        }

        val downloadAllActive = storesSuccess?.downloadAll != null

        // "Manage extensions" lands on the side that actually
        // has the problem: anime-only disabled goes to the anime
        // extensions; manga (the app default) otherwise.
        val openExtensions: () -> Unit = {
            if (state.disabledAnimeExtensionCount > 0 &&
                state.disabledMangaExtensionCount == 0
            ) {
                navigator.push(AnimeExtensionsScreen())
            } else {
                navigator.push(MangaExtensionsScreen())
            }
        }

        val showOnlyLocalGuidance = !state.isLoading &&
            !state.error &&
            !state.hasInstalledExtensionSources &&
            state.sources.isNotEmpty() &&
            state.searchQuery.isEmpty()
        val showExtensionsOffGuidance = !state.isLoading &&
            !state.error &&
            !state.hasExtensionSources &&
            !state.hasEnabledExtensionSources &&
            state.hiddenByTierCount == 0 &&
            state.sources.isNotEmpty() &&
            state.searchQuery.isEmpty() &&
            (state.disabledMangaExtensionCount > 0 || state.disabledAnimeExtensionCount > 0)

        val storesHeaderIndex = 0

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = stringResource(MR.strings.verse_sources_title),
                    navigateUp = navigator::pop,
                    scrollBehavior = scrollBehavior,
                )
            },
            bottomBar = {
                storesSuccess?.downloadAll?.let { progress ->
                    DownloadProgressBar(
                        progress = progress,
                        onCancel = storesModel::cancelDownloadAll,
                    )
                }
            },
        ) { paddingValues ->
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
                contentPadding = PaddingValues(bottom = MaterialTheme.padding.large),
            ) {
                item(key = "sources-language-tip") {
                    SourcesLanguageTipBanner(
                        dismissed = languageTipDismissed,
                        onDismiss = { languageTipPref.set(true) },
                    )
                }

                item(key = "language-source-picker") {
                    when {
                        storesState is CommunityStoresState.Error -> SourcesHeroError(
                            onRetry = storesModel::retry,
                        )

                        storesSuccess == null -> Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(
                                    horizontal = MaterialTheme.padding.medium,
                                    vertical = MaterialTheme.padding.small,
                                )
                                .height(180.dp)
                                .clip(RoundedCornerShape(VerseRadius.card))
                                .verseShimmer()
                                .tourTarget(VerseTourController.TARGET_DOWNLOAD_ALL),
                        )

                        else -> {
                            val success = storesSuccess
                            val isSyncing = success.enablingIds.isNotEmpty() ||
                                success.fetchingStoreIds.isNotEmpty() ||
                                success.loadingStoreIds.isNotEmpty()
                            Box(
                                Modifier.tourTarget(
                                    VerseTourController.TARGET_SOURCES,
                                ),
                            ) {
                                LanguageSourcePickerCard(
                                    sources = success.catalogSources,
                                    isSyncing = isSyncing,
                                    installingPkgs = success.allInstallingPkgs,
                                    failedPkgs = success.failedExtensionPkgs,
                                    onInstall = { item ->
                                        storesModel.installExtension(item.store, item.pkgName)
                                    },
                                    onUpdate = storesModel::updateExtension,
                                    onUpdateAll = storesModel::updateAllOutdatedSources,
                                    onCancelInstall = storesModel::cancelExtensionInstall,
                                    onUninstall = { item -> uninstallPickerItem = item },
                                    onRetrySync = storesModel::retry,
                                )
                            }
                        }
                    }
                }

                item(key = "my-sources-header") {
                    SectionHeader(title = stringResource(MR.strings.verse_your_sources))
                }

                if (!state.isLoading && !state.error && state.hiddenByTierCount > 0) {
                    item(key = "hidden-by-tier") {
                        HiddenByTierNotice(
                            hiddenCount = state.hiddenByTierCount,
                            onChangeSetting = { showTierDialog = true },
                        )
                    }
                }

                if (!state.isLoading && !state.error && state.sources.isNotEmpty()) {
                    stickyHeader(key = "search") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.background)
                                .padding(vertical = MaterialTheme.padding.small),
                        ) {
                            OutlinedTextField(
                                value = state.searchQuery,
                                onValueChange = screenModel::search,
                                placeholder = {
                                    Text(text = stringResource(MR.strings.sources_search_hint))
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Filled.Search,
                                        contentDescription = null,
                                    )
                                },
                                trailingIcon = if (state.searchQuery.isNotEmpty()) {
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
                    }
                }

                when {
                    state.isLoading -> item(key = "my-sources-loading") {
                        Column(
                            modifier = Modifier.padding(horizontal = MaterialTheme.padding.medium),
                            verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                        ) {
                            repeat(3) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(56.dp)
                                        .clip(RoundedCornerShape(VerseRadius.card))
                                        .verseShimmer(),
                                )
                            }
                        }
                    }

                    state.error -> item(key = "my-sources-error") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(
                                    horizontal = MaterialTheme.padding.medium,
                                    vertical = MaterialTheme.padding.small,
                                ),
                            verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                        ) {
                            Text(
                                text = stringResource(MR.strings.verse_sources_load_failed),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            VerseSecondaryButton(
                                text = stringResource(MR.strings.action_retry),
                                onClick = screenModel::retry,
                            )
                        }
                    }

                    // When every installed source is hidden by the
                    // tier, the hidden notice above is the empty
                    // state — "none installed" would be a lie.
                    state.sources.isEmpty() && state.hiddenByTierCount > 0 -> Unit

                    state.sources.isEmpty() -> item(key = "no-sources") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(
                                    horizontal = MaterialTheme.padding.medium,
                                    vertical = MaterialTheme.padding.small,
                                ),
                            verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                        ) {
                            // Truly empty means even the locals are
                            // off. Installed-but-off extension
                            // sources are not "none installed".
                            Text(
                                text = stringResource(
                                    if (state.hasInstalledExtensionSources) {
                                        MR.strings.verse_sources_extensions_off
                                    } else {
                                        MR.strings.sources_none_installed
                                    },
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (state.hasInstalledExtensionSources) {
                                VerseSecondaryButton(
                                    text = stringResource(
                                        MR.strings.verse_sources_manage_extensions,
                                    ),
                                    onClick = openExtensions,
                                )
                            } else if (storesSuccess != null) {
                                VerseSecondaryButton(
                                    text = stringResource(MR.strings.verse_sources_see_stores),
                                    onClick = {
                                        scope.launch {
                                            listState.animateScrollToItem(storesHeaderIndex)
                                        }
                                    },
                                )
                            }
                        }
                    }

                    else -> {
                        // The locals below are always listed; this
                        // line says honestly why they are all the
                        // user has, and the hero above holds the
                        // gold next step.
                        if (showOnlyLocalGuidance) {
                            item(key = "only-local-guidance") {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(
                                            horizontal = MaterialTheme.padding.medium,
                                            vertical = MaterialTheme.padding.small,
                                        ),
                                    verticalArrangement = Arrangement.spacedBy(
                                        MaterialTheme.padding.small,
                                    ),
                                ) {
                                    Text(
                                        text = stringResource(
                                            MR.strings.verse_sources_only_local,
                                        ),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    if (storesSuccess != null) {
                                        VerseSecondaryButton(
                                            text = stringResource(
                                                MR.strings.verse_sources_see_stores,
                                            ),
                                            onClick = {
                                                scope.launch {
                                                    listState.animateScrollToItem(
                                                        storesHeaderIndex,
                                                    )
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        }
                        if (showExtensionsOffGuidance) {
                            item(key = "extensions-off-guidance") {
                                Text(
                                    text = stringResource(
                                        MR.strings.verse_sources_extensions_off,
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(
                                        horizontal = MaterialTheme.padding.medium,
                                        vertical = MaterialTheme.padding.small,
                                    ),
                                )
                            }
                        }
                        if (state.filteredSources.isEmpty()) {
                            item(key = "no-search-results") {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(
                                            horizontal = MaterialTheme.padding.medium,
                                            vertical = MaterialTheme.padding.small,
                                        ),
                                    verticalArrangement = Arrangement.spacedBy(
                                        MaterialTheme.padding.small,
                                    ),
                                ) {
                                    Text(
                                        text = stringResource(
                                            MR.strings.verse_sources_no_search_results,
                                            state.searchQuery,
                                        ),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    // Neutral: clearing a search is
                                    // not the screen's primary action,
                                    // so it never shares the hero's gold.
                                    TextButton(
                                        colors = ButtonDefaults.textButtonColors(
                                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        ),
                                        onClick = { screenModel.search("") },
                                        modifier = Modifier.heightIn(min = 48.dp),
                                    ) {
                                        Text(text = stringResource(MR.strings.verse_sources_clear_search))
                                    }
                                }
                            }
                        }

                        if (state.mangaSources.isNotEmpty()) {
                            item(key = "manga-sources-header") {
                                SourceGroupLabel(text = stringResource(MR.strings.work_type_manga))
                            }
                            items(state.mangaSources, key = { it.key }) { source ->
                                SourceRow(
                                    source = source,
                                    onClick = {
                                        navigator.push(BrowseMangaSourceScreen(source.id, null))
                                    },
                                    onShowOptions = { optionsSource = source },
                                    onTogglePin = { screenModel.togglePin(source) },
                                )
                            }
                        }

                        if (state.animeSources.isNotEmpty()) {
                            item(key = "anime-sources-header") {
                                SourceGroupLabel(text = stringResource(MR.strings.work_type_anime))
                            }
                            items(state.animeSources, key = { it.key }) { source ->
                                SourceRow(
                                    source = source,
                                    onClick = {
                                        navigator.push(BrowseAnimeSourceScreen(source.id, null))
                                    },
                                    onShowOptions = { optionsSource = source },
                                    onTogglePin = { screenModel.togglePin(source) },
                                )
                            }
                        }
                    }
                }

                if (false && showAdvancedStores) {
                    if (storesSuccess == null && storesState !is CommunityStoresState.Error) {
                        item(key = "stores-loading-header") {
                            SectionHeader(
                                title = stringResource(MR.strings.communityStores_sectionManga),
                                subtitle = stringResource(MR.strings.verse_stores_intro_short),
                            )
                        }
                        item(key = "stores-loading") {
                            Column(
                                modifier = Modifier.padding(horizontal = MaterialTheme.padding.medium),
                                verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                            ) {
                                repeat(3) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(96.dp)
                                            .clip(RoundedCornerShape(VerseRadius.card))
                                            .verseShimmer(),
                                    )
                                }
                            }
                        }
                    }

                    if (storesSuccess != null) {
                        val success = storesSuccess
                        for (side in listOf(CommunityStore.Side.MANGA, CommunityStore.Side.ANIME)) {
                            val entries = CommunityStoreCatalog.bySide(side).filter { !it.selfHosted }
                            item(key = "stores-header-$side") {
                                SectionHeader(
                                    title = stringResource(
                                        if (side == CommunityStore.Side.ANIME) {
                                            MR.strings.communityStores_sectionAnime
                                        } else {
                                            MR.strings.communityStores_sectionManga
                                        },
                                    ),
                                    subtitle = if (side == CommunityStore.Side.MANGA) {
                                        stringResource(MR.strings.verse_stores_intro_short)
                                    } else {
                                        null
                                    },
                                )
                            }
                            items(entries, key = { "store-${it.id}" }) { entry ->
                                StoreCard(
                                    entry = entry,
                                    enabled = entry.id in success.enabledIds,
                                    installed = entry.id in success.installedStoreIds,
                                    installing = entry.id in success.installingStoreIds,
                                    choosing = entry.id in success.enablingIds,
                                    loading = entry.id in success.loadingStoreIds,
                                    emptyFetch = entry.id in success.emptyFetchStoreIds,
                                    tierEmpty = entry.id in success.tierEmptyStoreIds,
                                    fetching = entry.id in success.fetchingStoreIds,
                                    downloadAllActive = downloadAllActive,
                                    extensions = success.storeExtensions[entry.id].orEmpty(),
                                    curatedCount = success.curatedCounts[entry.id],
                                    installingExtensionPkgs = success.allInstallingPkgs,
                                    plannedExtensionPkgs = success.plannedPkgs,
                                    failedExtensionPkgs = success.failedExtensionPkgs,
                                    failure = success.failures[entry.id],
                                    onInstall = { storesModel.installStore(entry) },
                                    onStop = { storesModel.cancelStoreRun(entry) },
                                    onChooseExtensions = { storesModel.enableStoreOnly(entry) },
                                    onInstallExtension = { pkgName ->
                                        storesModel.installExtension(entry, pkgName)
                                    },
                                    onCancelExtension = { pkgName ->
                                        storesModel.cancelExtensionInstall(pkgName)
                                    },
                                    onRetryStore = { storesModel.retryStore(entry) },
                                    onOpenTierSettings = { showTierDialog = true },
                                    onOpenMangaRepos = { navigator.push(MangaExtensionStoresScreen()) },
                                    modifier = Modifier.animateItem(),
                                )
                            }
                        }

                        val selfHostedEntries = CommunityStoreCatalog.entries.filter { it.selfHosted }
                        if (selfHostedEntries.isNotEmpty()) {
                            item(key = "self-hosted-header") {
                                SectionHeader(
                                    title = stringResource(MR.strings.verse_stores_self_hosted_title),
                                    subtitle = stringResource(MR.strings.verse_stores_self_hosted_intro),
                                )
                            }
                            items(selfHostedEntries, key = { "store-${it.id}" }) { entry ->
                                StoreCard(
                                    entry = entry,
                                    enabled = entry.id in success.enabledIds,
                                    installed = entry.id in success.installedStoreIds,
                                    installing = entry.id in success.installingStoreIds,
                                    choosing = entry.id in success.enablingIds,
                                    loading = entry.id in success.loadingStoreIds,
                                    emptyFetch = entry.id in success.emptyFetchStoreIds,
                                    tierEmpty = entry.id in success.tierEmptyStoreIds,
                                    fetching = entry.id in success.fetchingStoreIds,
                                    downloadAllActive = downloadAllActive,
                                    extensions = success.storeExtensions[entry.id].orEmpty(),
                                    curatedCount = success.curatedCounts[entry.id],
                                    installingExtensionPkgs = success.allInstallingPkgs,
                                    plannedExtensionPkgs = success.plannedPkgs,
                                    failedExtensionPkgs = success.failedExtensionPkgs,
                                    failure = success.failures[entry.id],
                                    onInstall = { storesModel.installStore(entry) },
                                    onStop = { storesModel.cancelStoreRun(entry) },
                                    onChooseExtensions = { storesModel.enableStoreOnly(entry) },
                                    onInstallExtension = { pkgName ->
                                        storesModel.installExtension(entry, pkgName)
                                    },
                                    onCancelExtension = { pkgName ->
                                        storesModel.cancelExtensionInstall(pkgName)
                                    },
                                    onRetryStore = { storesModel.retryStore(entry) },
                                    onOpenTierSettings = { showTierDialog = true },
                                    onOpenMangaRepos = { navigator.push(MangaExtensionStoresScreen()) },
                                    modifier = Modifier.animateItem(),
                                )
                            }
                        }
                    }

                    item(key = "extensions-header") {
                        SectionHeader(title = stringResource(MR.strings.sources_add_extensions))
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
                }
            }
        }

        if (showTierDialog) {
            ContentTierDialog(onDismiss = { showTierDialog = false })
        }

        // Install-permission pre-flight: a bulk run tapped
        // without the install-unknown-apps grant waits here
        // for the one up-front grant instead of prompting
        // per extension mid-run.
        if (storesSuccess?.installPermissionNeeded == true) {
            AlertDialog(
                onDismissRequest = storesModel::dismissInstallPermissionNeeded,
                text = {
                    Text(
                        text = stringResource(
                            MR.strings.ext_permission_install_apps_warning,
                        ),
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            storesModel.dismissInstallPermissionNeeded()
                            context.launchRequestPackageInstallsPermission()
                        },
                    ) {
                        Text(text = stringResource(MR.strings.action_settings))
                    }
                },
                dismissButton = {
                    TextButton(onClick = storesModel::dismissInstallPermissionNeeded) {
                        Text(text = stringResource(MR.strings.action_cancel))
                    }
                },
            )
        }

        // Uninstall always confirms first: private extensions
        // are removed without a system dialog, so this is the
        // one place the user can back out. Reinstalling later
        // from the picker above is named in the message.
        uninstallSource?.let { source ->
            UninstallSourceDialog(
                name = source.name,
                onDismiss = { uninstallSource = null },
                onConfirm = {
                    uninstallSource = null
                    screenModel.uninstallSource(source)
                },
            )
        }

        uninstallPickerItem?.let { item ->
            UninstallSourceDialog(
                name = item.name,
                onDismiss = { uninstallPickerItem = null },
                onConfirm = {
                    uninstallPickerItem = null
                    screenModel.uninstallExtension(
                        pkgName = item.pkgName,
                        isAnime = item.side == CommunityStore.Side.ANIME,
                    )
                },
            )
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
                onUninstall = if (source.canUninstall) {
                    {
                        optionsSource = null
                        uninstallSource = source
                    }
                } else {
                    null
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
    }
}

/**
 * Beginner tip at the very top of the Sources room: install every
 * source in your language for richer results and better data. It
 * slides in from the start side, then sways gently side to side
 * (يمين يسار) to catch a new user's eye — slow and small, never a
 * shake — and the close button dismisses it for good (persisted).
 * Reduced motion (animator scale 0) gets a plain fade and no sway.
 * The sway is symmetric and mirrored in RTL, so it reads the same
 * in both directions.
 */
@Composable
private fun SourcesLanguageTipBanner(
    dismissed: Boolean,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val reducedMotion = remember { context.animatorDurationScale == 0f }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // Start hidden so the enter animation actually plays on the
    // first frame instead of the banner simply being there.
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }

    val swayTransition = rememberInfiniteTransition(label = "sourcesTipSway")
    val swayDp by swayTransition.animateFloat(
        initialValue = -6f,
        targetValue = 6f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "sourcesTipSwayOffset",
    )
    val density = LocalDensity.current

    AnimatedVisibility(
        visible = entered && !dismissed,
        enter = if (reducedMotion) {
            fadeIn(tween(durationMillis = 200))
        } else {
            slideInHorizontally(
                animationSpec = tween(durationMillis = 450, easing = FastOutSlowInEasing),
                initialOffsetX = { fullWidth -> if (rtl) fullWidth else -fullWidth },
            ) + fadeIn(tween(durationMillis = 450))
        },
        exit = if (reducedMotion) {
            fadeOut(tween(durationMillis = 200))
        } else {
            slideOutHorizontally(
                animationSpec = tween(durationMillis = 350, easing = FastOutSlowInEasing),
                targetOffsetX = { fullWidth -> if (rtl) -fullWidth else fullWidth },
            ) + fadeOut(tween(durationMillis = 350))
        },
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = MaterialTheme.padding.medium,
                    vertical = MaterialTheme.padding.small,
                )
                .graphicsLayer {
                    translationX = if (reducedMotion) {
                        0f
                    } else {
                        with(density) { (if (rtl) -swayDp else swayDp).dp.toPx() }
                    }
                },
            shape = RoundedCornerShape(VerseRadius.card),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
            ),
        ) {
            Row(
                modifier = Modifier.padding(
                    start = MaterialTheme.padding.medium,
                    end = MaterialTheme.padding.extraSmall,
                    top = MaterialTheme.padding.small,
                    bottom = MaterialTheme.padding.small,
                ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(22.dp),
                )
                Text(
                    text = stringResource(MR.strings.verse_sources_language_tip),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringResource(MR.strings.action_close),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        }
    }
}

@Composable
private fun SourcesHeroError(onRetry: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = MaterialTheme.padding.medium,
                vertical = MaterialTheme.padding.small,
            ),
        shape = RoundedCornerShape(VerseRadius.card),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
    ) {
        Column(
            modifier = Modifier.padding(MaterialTheme.padding.large),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
        ) {
            Text(
                text = stringResource(MR.strings.verse_sources_hero_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = stringResource(MR.strings.verse_sources_load_failed),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            VersePrimaryButton(
                text = stringResource(MR.strings.action_retry),
                onClick = onRetry,
                // The tour's Sources step spotlights this
                // Retry when the hero is in its error state:
                // without a target the step's card centers
                // with no hole, and the beginner is never
                // shown what to tap next.
                modifier = Modifier
                    .fillMaxWidth()
                    .tourTarget(VerseTourController.TARGET_DOWNLOAD_ALL),
            )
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
            append(stringResource(MR.strings.verse_sources_untrusted_plain, untrusted))
        }
    }
}

/**
 * Installed sources the content tier hides from browsing: one
 * honest line plus the way out. The hidden sources themselves are
 * never listed as browsable below the ALL tier.
 *
 * Stacked (count line, then a full-width button below) whenever
 * the notice's row is under 512dp wide or the font scale is
 * above 1.0 — the same threshold VerseTierHiddenNotice uses, so
 * the tier speaks with one shape everywhere. Side by side, the
 * unweighted button takes its wrapped width first and starves
 * the weighted count (at 320dp and fontScale 1.0 the count
 * collapsed to 0dp in Georgian and under 60dp in 21 locales,
 * words broken mid-word), so side by side survives only where
 * both stay intact. Ported with real Roboto/Noto metrics over
 * all 67 locales: the widest button label (Bulgarian) measures
 * 292dp, so label + button padding (24dp) + row gap (8dp) + a
 * count reserve of 144dp — the widest count word (Tamil) at
 * bodySmall, above the 140dp readability floor — needs 468dp
 * of row, inside the shared 512dp line. The count is bodySmall
 * like VerseTierHiddenNotice's: at bodyMedium the Tamil count
 * word measures 167dp (334dp at fontScale 2.0, wider than a
 * 320dp row can ever give it), at bodySmall 144dp (289dp at
 * fontScale 2.0, inside the stacked row). In a container
 * 320dp wide or narrower the notice's own padding steps down
 * to 8dp a side (4dp under 280dp) so the widest stacked
 * button word stays unbroken at fontScale 2.0. The count
 * wraps unbounded in both shapes; the button is the only
 * clickable.
 */
@Composable
private fun HiddenByTierNotice(
    hiddenCount: Int,
    onChangeSetting: () -> Unit,
) {
    if (hiddenCount <= 0) return
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val horizontalPadding = when {
            maxWidth < 280.dp -> MaterialTheme.padding.extraSmall
            maxWidth <= 320.dp -> MaterialTheme.padding.small
            else -> MaterialTheme.padding.medium
        }
        val rowWidth = maxWidth - horizontalPadding * 2
        val stacked = rowWidth < 512.dp || LocalDensity.current.fontScale > 1f
        Box(modifier = Modifier.padding(horizontal = horizontalPadding)) {
            if (stacked) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                ) {
                    HiddenByTierCountText(
                        hiddenCount = hiddenCount,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    HiddenByTierChangeButton(
                        onChangeSetting = onChangeSetting,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                ) {
                    HiddenByTierCountText(
                        hiddenCount = hiddenCount,
                        modifier = Modifier.weight(1f),
                    )
                    HiddenByTierChangeButton(onChangeSetting = onChangeSetting)
                }
            }
        }
    }
}

/** The notice's count line; wraps unbounded in both shapes. */
@Composable
private fun HiddenByTierCountText(hiddenCount: Int, modifier: Modifier = Modifier) {
    Text(
        text = if (hiddenCount == 1) {
            stringResource(MR.strings.verse_sources_hidden_by_tier_one)
        } else {
            stringResource(MR.strings.verse_sources_hidden_by_tier_count, hiddenCount)
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

/**
 * The notice's way out. Neutral: in the setup-needed state the
 * hero's gold primary is this same action, and gold means one
 * primary per screen — the notice repeats the way out, quietly.
 */
@Composable
private fun HiddenByTierChangeButton(
    onChangeSetting: () -> Unit,
    modifier: Modifier = Modifier,
) {
    TextButton(
        colors = ButtonDefaults.textButtonColors(
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
        onClick = onChangeSetting,
        modifier = modifier.heightIn(min = 48.dp),
    ) {
        Text(text = stringResource(MR.strings.verse_store_change_content_setting))
    }
}

/** Manga / Anime group label inside Your sources, one step below a section header. */
@Composable
private fun SourceGroupLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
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
    onShowOptions: () -> Unit,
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
            Text(
                text = buildString {
                    append(workTypeLabel(source.type))
                    append(" · ")
                    append(source.lang.uppercase())
                    source.extensionVersionName?.takeIf { it.isNotBlank() }?.let { version ->
                        append(" · v")
                        append(version)
                    }
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Pin is a quiet row action: neutral text, with gold
                // reserved for the pinned state indicator alone.
                TextButton(
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                    onClick = onTogglePin,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Icon(
                        imageVector = if (source.isPinned) {
                            Icons.Filled.PushPin
                        } else {
                            Icons.Outlined.PushPin
                        },
                        contentDescription = null,
                        tint = if (source.isPinned) {
                            verseGoldTextColor()
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(
                            if (source.isPinned) MR.strings.action_unpin else MR.strings.action_pin,
                        ),
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(start = MaterialTheme.padding.extraSmall),
                    )
                }
                // Visible way to Disable/Settings: options must
                // never hide behind long-press alone. It replaces
                // the chevron, which only repeated "row is tappable".
                IconButton(onClick = onShowOptions) {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        // Name the source: a list of identical
                        // "More options" buttons tells a screen
                        // reader user nothing about which row
                        // each one opens.
                        contentDescription = stringResource(
                            MR.strings.verse_sources_more_options_for,
                            source.name,
                        ),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        // Long-press stays as a shortcut; the visible overflow
        // button in the trailing row is the discoverable path to
        // the same options.
        modifier = Modifier.combinedClickable(
            onClick = onClick,
            onLongClick = onShowOptions,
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
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick),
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
    onUninstall: (() -> Unit)? = null,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = source.name) },
        text = {
            // The M3 AlertDialog text slot does not scroll: at
            // fontScale 2.0 the Disable button fell below the
            // slot and was clipped away. The slot's height is
            // finite, so a scrolling column wraps when the
            // actions fit and scrolls when they do not; every
            // action stays reachable.
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                // One gold primary (Open); every other action stays
                // neutral so gold keeps meaning "the main action".
                TextButton(
                    colors = ButtonDefaults.textButtonColors(contentColor = verseGoldTextColor()),
                    onClick = onOpen,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text(text = stringResource(MR.strings.sources_open_source))
                }
                TextButton(
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                    onClick = onTogglePin,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text(
                        text = stringResource(
                            if (source.isPinned) MR.strings.action_unpin else MR.strings.action_pin,
                        ),
                    )
                }
                TextButton(
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                    onClick = onSettings,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text(text = stringResource(MR.strings.action_settings))
                }
                TextButton(
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                    onClick = onDisable,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text(text = stringResource(MR.strings.sources_disable_source))
                }
                if (onUninstall != null) {
                    TextButton(
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                        onClick = onUninstall,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                    ) {
                        Text(text = stringResource(MR.strings.ext_uninstall))
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(text = stringResource(MR.strings.action_cancel))
            }
        },
    )
}

/**
 * Confirmation before removing an installed source's extension.
 * Names the source, says the extension (and any other sources it
 * provides) leaves the device, and that it can be installed
 * again later from this same screen.
 */
@Composable
private fun UninstallSourceDialog(
    name: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(text = stringResource(MR.strings.verse_sources_uninstall_title, name))
        },
        text = {
            Text(text = stringResource(MR.strings.verse_sources_uninstall_message))
        },
        confirmButton = {
            TextButton(
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.error,
                ),
                onClick = onConfirm,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(text = stringResource(MR.strings.ext_uninstall))
            }
        },
        dismissButton = {
            TextButton(
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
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
