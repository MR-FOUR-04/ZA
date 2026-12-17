package eu.kanade.tachiyomi.ui.browse.unified

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.library.components.EntryComfortableGridItem
import eu.kanade.presentation.util.Screen
import eu.kanade.presentation.work.WorkLanguageBadge
import eu.kanade.presentation.work.workTypeLabel
import eu.kanade.tachiyomi.ui.browse.anime.source.browse.BrowseAnimeSourceScreen
import eu.kanade.tachiyomi.ui.browse.manga.source.browse.BrowseMangaSourceScreen
import eu.kanade.tachiyomi.ui.entries.anime.AnimeScreen
import eu.kanade.tachiyomi.ui.entries.manga.MangaScreen
import eu.kanade.tachiyomi.util.system.LocaleHelper
import tachiyomi.domain.entries.anime.model.asAnimeCover
import tachiyomi.domain.entries.manga.model.asMangaCover
import tachiyomi.domain.work.model.SectionStatus
import tachiyomi.domain.work.model.UnifiedSearchLanguage
import tachiyomi.domain.work.model.UnifiedSearchSection
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource

/**
 * Unified search (phase 7): one section per installed source (anime and
 * manga together), language tabs on top, progressive per-section results.
 * Arriving from a related work highlights exact matches and opens the
 * single exact match directly when there is exactly one.
 */
data class UnifiedSearchScreen(
    val initialQuery: String = "",
    val highlightTitles: List<String> = emptyList(),
    val autoOpenSingleExact: Boolean = false,
) : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val screenModel = rememberScreenModel {
            UnifiedSearchScreenModel(
                initialQuery = initialQuery,
                highlightTitles = highlightTitles,
                autoOpenSingleExact = autoOpenSingleExact,
            )
        }
        val state by screenModel.state.collectAsState()

        LaunchedEffect(state.autoOpenItem) {
            val item = state.autoOpenItem ?: return@LaunchedEffect
            screenModel.consumeAutoOpen()
            openItem(navigator, item)
        }

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = stringResource(MR.strings.unified_search_title),
                    navigateUp = navigator::pop,
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { paddingValues ->
            Column(
                modifier = Modifier.padding(paddingValues),
            ) {
                SearchField(
                    query = state.query,
                    onQueryChange = screenModel::updateQuery,
                    onSearch = screenModel::search,
                )
                LanguageTabs(
                    selected = state.language,
                    onSelect = screenModel::setLanguage,
                )
                ResultsList(
                    state = state,
                    onItemClick = { openItem(navigator, it) },
                    onShowMore = { section ->
                        if (section.isAnime) {
                            navigator.push(BrowseAnimeSourceScreen(section.sourceId, state.query))
                        } else {
                            navigator.push(BrowseMangaSourceScreen(section.sourceId, state.query))
                        }
                    },
                )
            }
        }
    }

    private fun openItem(
        navigator: cafe.adriel.voyager.navigator.Navigator,
        item: UnifiedSearchScreenModel.UnifiedItem,
    ) {
        when {
            item.manga != null -> navigator.push(MangaScreen(item.manga.id, true))
            item.anime != null -> navigator.push(AnimeScreen(item.anime.id, true))
        }
    }
}

@Composable
private fun SearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        if (query.isEmpty()) focusRequester.requestFocus()
    }
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        placeholder = { Text(stringResource(MR.strings.unified_search_hint)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearch() }),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MaterialTheme.padding.medium, vertical = MaterialTheme.padding.small)
            .focusRequester(focusRequester),
    )
}

@Composable
private fun LanguageTabs(
    selected: UnifiedSearchLanguage,
    onSelect: (UnifiedSearchLanguage) -> Unit,
) {
    val tabs = listOf(
        UnifiedSearchLanguage.ALL to MR.strings.unified_search_tab_all,
        UnifiedSearchLanguage.ARABIC to MR.strings.unified_search_tab_arabic,
        UnifiedSearchLanguage.ENGLISH to MR.strings.unified_search_tab_english,
    )
    PrimaryTabRow(selectedTabIndex = tabs.indexOfFirst { it.first == selected }) {
        tabs.forEach { (language, labelRes) ->
            Tab(
                selected = language == selected,
                onClick = { onSelect(language) },
                text = { Text(stringResource(labelRes)) },
            )
        }
    }
}

@Composable
private fun ResultsList(
    state: UnifiedSearchScreenModel.State,
    onItemClick: (UnifiedSearchScreenModel.UnifiedItem) -> Unit,
    onShowMore: (UnifiedSearchSection<UnifiedSearchScreenModel.UnifiedItem>) -> Unit,
) {
    val sections = state.visibleSections
    if (sections.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(MaterialTheme.padding.large),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (state.sections.isEmpty()) {
                    stringResource(MR.strings.unified_search_no_sources)
                } else {
                    stringResource(MR.strings.no_results_found)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    LazyColumn(
        contentPadding = PaddingValues(bottom = MaterialTheme.padding.medium),
    ) {
        items(
            items = sections,
            key = { "${it.isAnime}-${it.sourceId}" },
        ) { section ->
            SourceSection(
                section = section,
                onItemClick = onItemClick,
                onShowMore = { onShowMore(section) },
            )
        }
    }
}

@Composable
private fun SourceSection(
    section: UnifiedSearchSection<UnifiedSearchScreenModel.UnifiedItem>,
    onItemClick: (UnifiedSearchScreenModel.UnifiedItem) -> Unit,
    onShowMore: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = MaterialTheme.padding.medium,
                    end = MaterialTheme.padding.extraSmall,
                    top = MaterialTheme.padding.small,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = section.sourceName,
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = LocaleHelper.getLocalizedDisplayName(section.sourceLang),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (section.status == SectionStatus.RESULTS) {
                TextButton(onClick = onShowMore) {
                    Text(stringResource(MR.strings.unified_search_show_more))
                }
            }
        }

        when (section.status) {
            SectionStatus.LOADING -> SkeletonRow()
            SectionStatus.EMPTY -> CompactState(stringResource(MR.strings.no_results_found))
            SectionStatus.ERROR -> CompactState(stringResource(MR.strings.unified_search_source_error))
            SectionStatus.RESULTS -> LazyRow(
                contentPadding = PaddingValues(MaterialTheme.padding.small),
                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall),
            ) {
                items(section.items, key = { it.key }) { item ->
                    UnifiedItemCard(
                        item = item,
                        sourceLang = section.sourceLang,
                        onClick = { onItemClick(item) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SkeletonRow() {
    LazyRow(
        contentPadding = PaddingValues(MaterialTheme.padding.small),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall),
        userScrollEnabled = false,
    ) {
        items(3) {
            Box(
                modifier = Modifier
                    .width(112.dp)
                    .height(168.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            )
        }
    }
}

@Composable
private fun CompactState(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(
            horizontal = MaterialTheme.padding.medium,
            vertical = MaterialTheme.padding.small,
        ),
    )
}

@Composable
private fun UnifiedItemCard(
    item: UnifiedSearchScreenModel.UnifiedItem,
    sourceLang: String,
    onClick: () -> Unit,
) {
    val coverData = item.manga?.asMangaCover() ?: item.anime?.asAnimeCover()
    Column(
        modifier = Modifier
            .width(112.dp)
            .then(
                if (item.isExactMatch) {
                    Modifier.border(
                        width = 2.dp,
                        color = MaterialTheme.colorScheme.primary,
                        shape = RoundedCornerShape(8.dp),
                    )
                } else {
                    Modifier
                },
            ),
    ) {
        if (coverData != null) {
            EntryComfortableGridItem(
                title = item.title,
                titleMaxLines = 2,
                coverData = coverData,
                coverBadgeStart = {
                    WorkLanguageBadge(sourceLang)
                },
                onClick = onClick,
                onLongClick = onClick,
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = MaterialTheme.padding.extraSmall),
        ) {
            Text(
                text = workTypeLabel(item.type),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (item.isExactMatch) {
                Text(
                    text = stringResource(MR.strings.unified_search_exact_match),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        Spacer(Modifier.height(MaterialTheme.padding.extraSmall))
    }
}
