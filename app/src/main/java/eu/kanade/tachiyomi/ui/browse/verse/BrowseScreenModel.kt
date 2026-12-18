package eu.kanade.tachiyomi.ui.browse.verse

import androidx.compose.runtime.Immutable
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.domain.entries.anime.model.toDomainAnime
import eu.kanade.domain.entries.manga.model.toDomainManga
import eu.kanade.domain.source.anime.interactor.GetEnabledAnimeSources
import eu.kanade.domain.source.manga.interactor.GetEnabledMangaSources
import eu.kanade.tachiyomi.animesource.AnimeCatalogueSource
import eu.kanade.tachiyomi.animesource.model.AnimeFilter
import eu.kanade.tachiyomi.animesource.model.AnimeFilterList
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.domain.entries.anime.interactor.NetworkToLocalAnime
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.entries.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.home.HomeSectionLogic
import tachiyomi.domain.library.unified.UnifiedLibraryLogic
import tachiyomi.domain.source.anime.service.AnimeSourceManager
import tachiyomi.domain.source.manga.service.MangaSourceManager
import tachiyomi.domain.work.model.WorkType
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * Verse Browse: full-catalogue browsing over the user's own installed
 * sources — per-source tabs, Popular/Latest listings, genre chips from
 * the source's own filters, A–Z sorting, and grid/list views. Verse
 * hosts nothing; every result comes from the selected source.
 */
class BrowseScreenModel(
    private val getEnabledMangaSources: GetEnabledMangaSources = Injekt.get(),
    private val getEnabledAnimeSources: GetEnabledAnimeSources = Injekt.get(),
    private val mangaSourceManager: MangaSourceManager = Injekt.get(),
    private val animeSourceManager: AnimeSourceManager = Injekt.get(),
    private val networkToLocalManga: NetworkToLocalManga = Injekt.get(),
    private val networkToLocalAnime: NetworkToLocalAnime = Injekt.get(),
) : StateScreenModel<BrowseScreenModel.State>(State()) {

    enum class Listing {
        POPULAR,
        LATEST,
    }

    enum class Sort {
        SOURCE_ORDER,
        ALPHABETICAL,
    }

    enum class ViewMode {
        GRID,
        LIST,
    }

    @Immutable
    data class BrowseSource(
        val id: Long,
        val name: String,
        val lang: String,
        val isAnime: Boolean,
        val type: WorkType,
        val supportsLatest: Boolean,
    )

    private var loadJob: Job? = null

    init {
        screenModelScope.launchIO {
            combine(
                getEnabledMangaSources.subscribe(),
                getEnabledAnimeSources.subscribe(),
            ) { mangaSources, animeSources ->
                val sources = mangaSources.map { source ->
                    BrowseSource(
                        id = source.id,
                        name = source.name,
                        lang = source.lang,
                        isAnime = false,
                        type = UnifiedLibraryLogic.classifyMangaType(source.lang),
                        supportsLatest = source.supportsLatest,
                    )
                } +
                    animeSources.map { source ->
                        BrowseSource(
                            id = source.id,
                            name = source.name,
                            lang = source.lang,
                            isAnime = true,
                            type = WorkType.ANIME,
                            supportsLatest = source.supportsLatest,
                        )
                    }
                sources
            }.collect { sources ->
                val selected = state.value.selectedSource?.takeIf { current ->
                    sources.any { it.id == current.id && it.isAnime == current.isAnime }
                } ?: sources.firstOrNull { !it.isAnime } ?: sources.firstOrNull()
                mutableState.update {
                    it.copy(sources = sources, selectedSource = selected)
                }
                if (selected != null && state.value.loadedSourceKey != selected.key()) {
                    loadFirstPage()
                }
            }
        }
    }

    private fun BrowseSource.key(): String = "${if (isAnime) "anime" else "manga"}-$id"

    fun selectSource(source: BrowseSource) {
        if (state.value.selectedSource?.key() == source.key()) return
        mutableState.update {
            it.copy(
                selectedSource = source,
                listing = Listing.POPULAR,
                selectedGenre = null,
            )
        }
        loadFirstPage()
    }

    fun setListing(listing: Listing) {
        if (state.value.listing == listing) return
        mutableState.update { it.copy(listing = listing, selectedGenre = null) }
        loadFirstPage()
    }

    fun setSort(sort: Sort) {
        mutableState.update { it.copy(sort = sort) }
    }

    fun setViewMode(mode: ViewMode) {
        mutableState.update { it.copy(viewMode = mode) }
    }

    fun setFormatFilter(filter: HomeSectionLogic.FormatFilter) {
        mutableState.update { state ->
            val filteredSources = state.sources.filter {
                HomeSectionLogic.matchesFormat(it.type, filter)
            }
            val selected = state.selectedSource?.takeIf { current ->
                filteredSources.any { it.key() == current.key() }
            } ?: filteredSources.firstOrNull()
            state.copy(formatFilter = filter, selectedSource = selected)
        }
        loadFirstPage()
    }

    fun selectGenre(genre: String?) {
        if (state.value.selectedGenre == genre) return
        mutableState.update { it.copy(selectedGenre = genre) }
        loadFirstPage()
    }

    fun clearFilters() {
        mutableState.update {
            it.copy(
                selectedGenre = null,
                sort = Sort.SOURCE_ORDER,
                formatFilter = HomeSectionLogic.FormatFilter.ALL,
            )
        }
        loadFirstPage()
    }

    fun loadFirstPage() {
        loadJob?.cancel()
        loadJob = screenModelScope.launchIO {
            val source = state.value.selectedSource ?: return@launchIO
            mutableState.update {
                it.copy(
                    isLoading = true,
                    error = null,
                    mangaItems = emptyList(),
                    animeItems = emptyList(),
                    page = 0,
                    hasNextPage = false,
                    loadedSourceKey = source.key(),
                )
            }
            loadGenres(source)
            loadPage(source, page = 1, append = false)
        }
    }

    fun loadNextPage() {
        val state = state.value
        if (state.isLoading || state.isLoadingMore || !state.hasNextPage) return
        val source = state.selectedSource ?: return
        loadJob = screenModelScope.launchIO {
            mutableState.update { it.copy(isLoadingMore = true) }
            loadPage(source, page = state.page + 1, append = true)
        }
    }

    private suspend fun loadPage(source: BrowseSource, page: Int, append: Boolean) {
        val genre = state.value.selectedGenre
        try {
            if (source.isAnime) {
                val catalogue = animeSourceManager.get(source.id) as? AnimeCatalogueSource
                    ?: throw IllegalStateException("Source unavailable")
                val result = when {
                    genre != null -> catalogue.getSearchAnime(
                        page,
                        "",
                        animeFiltersWithGenre(catalogue, genre),
                    )
                    state.value.listing == Listing.LATEST && source.supportsLatest ->
                        catalogue.getLatestUpdates(page)
                    else -> catalogue.getPopularAnime(page)
                }
                val entries = result.animes.map {
                    networkToLocalAnime.await(it.toDomainAnime(source.id))
                }
                mutableState.update { current ->
                    current.copy(
                        isLoading = false,
                        isLoadingMore = false,
                        animeItems = if (append) {
                            (current.animeItems + entries).distinctBy { it.id }
                        } else {
                            entries
                        },
                        page = page,
                        hasNextPage = result.hasNextPage,
                    )
                }
            } else {
                val catalogue = mangaSourceManager.get(source.id) as? CatalogueSource
                    ?: throw IllegalStateException("Source unavailable")
                val result = when {
                    genre != null -> catalogue.getSearchManga(
                        page,
                        "",
                        mangaFiltersWithGenre(catalogue, genre),
                    )
                    state.value.listing == Listing.LATEST && source.supportsLatest ->
                        catalogue.getLatestUpdates(page)
                    else -> catalogue.getPopularManga(page)
                }
                val entries = result.mangas.map {
                    networkToLocalManga.await(it.toDomainManga(source.id))
                }
                mutableState.update { current ->
                    current.copy(
                        isLoading = false,
                        isLoadingMore = false,
                        mangaItems = if (append) {
                            (current.mangaItems + entries).distinctBy { it.id }
                        } else {
                            entries
                        },
                        page = page,
                        hasNextPage = result.hasNextPage,
                    )
                }
            }
        } catch (e: Exception) {
            mutableState.update {
                it.copy(
                    isLoading = false,
                    isLoadingMore = false,
                    error = e.message,
                )
            }
        }
    }

    private fun loadGenres(source: BrowseSource) {
        val genres = runCatching {
            if (source.isAnime) {
                val catalogue = animeSourceManager.get(source.id) as? AnimeCatalogueSource
                catalogue?.getFilterList()?.let { animeGenreOptions(it) }.orEmpty()
            } else {
                val catalogue = mangaSourceManager.get(source.id) as? CatalogueSource
                catalogue?.getFilterList()?.let { mangaGenreOptions(it) }.orEmpty()
            }
        }.getOrDefault(emptyList())
        mutableState.update { it.copy(genres = genres) }
    }

    private fun mangaGenreOptions(filters: FilterList): List<String> {
        for (filter in filters) {
            if (!filter.name.contains("genre", ignoreCase = true)) continue
            when (filter) {
                is Filter.Group<*> -> return filter.state.mapNotNull { child ->
                    (child as? Filter<*>)?.name
                }
                is Filter.Select<*> -> return filter.values.map { it.toString() }
                else -> Unit
            }
        }
        return emptyList()
    }

    private fun mangaFiltersWithGenre(source: CatalogueSource, genre: String): FilterList {
        val filters = source.getFilterList()
        for (filter in filters) {
            if (!filter.name.contains("genre", ignoreCase = true)) continue
            when (filter) {
                is Filter.Group<*> -> {
                    filter.state.forEach { child ->
                        when (child) {
                            is Filter.TriState -> child.state = if (child.name == genre) {
                                Filter.TriState.STATE_INCLUDE
                            } else {
                                Filter.TriState.STATE_IGNORE
                            }
                            is Filter.CheckBox -> child.state = child.name == genre
                            else -> Unit
                        }
                    }
                }
                is Filter.Select<*> -> {
                    val index = filter.values.indexOfFirst { it.toString() == genre }
                    if (index >= 0) filter.state = index
                }
                else -> Unit
            }
        }
        return filters
    }

    private fun animeGenreOptions(filters: AnimeFilterList): List<String> {
        for (filter in filters) {
            if (!filter.name.contains("genre", ignoreCase = true)) continue
            when (filter) {
                is AnimeFilter.Group<*> -> return filter.state.mapNotNull { child ->
                    (child as? AnimeFilter<*>)?.name
                }
                is AnimeFilter.Select<*> -> return filter.values.map { it.toString() }
                else -> Unit
            }
        }
        return emptyList()
    }

    private fun animeFiltersWithGenre(source: AnimeCatalogueSource, genre: String): AnimeFilterList {
        val filters = source.getFilterList()
        for (filter in filters) {
            if (!filter.name.contains("genre", ignoreCase = true)) continue
            when (filter) {
                is AnimeFilter.Group<*> -> {
                    filter.state.forEach { child ->
                        when (child) {
                            is AnimeFilter.TriState -> child.state = if (child.name == genre) {
                                AnimeFilter.TriState.STATE_INCLUDE
                            } else {
                                AnimeFilter.TriState.STATE_IGNORE
                            }
                            is AnimeFilter.CheckBox -> child.state = child.name == genre
                            else -> Unit
                        }
                    }
                }
                is AnimeFilter.Select<*> -> {
                    val index = filter.values.indexOfFirst { it.toString() == genre }
                    if (index >= 0) filter.state = index
                }
                else -> Unit
            }
        }
        return filters
    }

    @Immutable
    data class State(
        val isLoading: Boolean = true,
        val isLoadingMore: Boolean = false,
        val error: String? = null,
        val sources: List<BrowseSource> = emptyList(),
        val selectedSource: BrowseSource? = null,
        val loadedSourceKey: String? = null,
        val listing: Listing = Listing.POPULAR,
        val sort: Sort = Sort.SOURCE_ORDER,
        val viewMode: ViewMode = ViewMode.GRID,
        val formatFilter: HomeSectionLogic.FormatFilter = HomeSectionLogic.FormatFilter.ALL,
        val genres: List<String> = emptyList(),
        val selectedGenre: String? = null,
        val mangaItems: List<Manga> = emptyList(),
        val animeItems: List<Anime> = emptyList(),
        val page: Int = 0,
        val hasNextPage: Boolean = false,
    ) {
        val visibleSources: List<BrowseSource>
            get() = sources.filter { HomeSectionLogic.matchesFormat(it.type, formatFilter) }

        val sortedMangaItems: List<Manga>
            get() = if (sort == Sort.ALPHABETICAL) {
                mangaItems.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
            } else {
                mangaItems
            }

        val sortedAnimeItems: List<Anime>
            get() = if (sort == Sort.ALPHABETICAL) {
                animeItems.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
            } else {
                animeItems
            }

        val resultCount: Int
            get() = mangaItems.size + animeItems.size

        val hasActiveFilters: Boolean
            get() = selectedGenre != null ||
                sort != Sort.SOURCE_ORDER ||
                formatFilter != HomeSectionLogic.FormatFilter.ALL
    }
}
