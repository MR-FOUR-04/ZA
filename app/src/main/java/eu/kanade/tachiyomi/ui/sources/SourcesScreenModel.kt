package eu.kanade.tachiyomi.ui.sources

import androidx.compose.runtime.Immutable
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.domain.extension.anime.interactor.GetAnimeExtensionsByType
import eu.kanade.domain.extension.manga.interactor.GetMangaExtensionsByType
import eu.kanade.domain.source.anime.interactor.GetEnabledAnimeSources
import eu.kanade.domain.source.anime.interactor.ToggleAnimeSource
import eu.kanade.domain.source.anime.interactor.ToggleAnimeSourcePin
import eu.kanade.domain.source.manga.interactor.GetEnabledMangaSources
import eu.kanade.domain.source.manga.interactor.ToggleMangaSource
import eu.kanade.domain.source.manga.interactor.ToggleMangaSourcePin
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.domain.library.unified.UnifiedLibraryLogic
import tachiyomi.domain.work.model.WorkType
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * Consolidated sources management: the user's installed sources (anime and
 * manga together), extension catalogs, and stores. Verse hosts nothing —
 * sources belong to the user and appear here the moment their extension
 * is installed and trusted.
 */
class SourcesScreenModel(
    private val getEnabledMangaSources: GetEnabledMangaSources = Injekt.get(),
    private val getEnabledAnimeSources: GetEnabledAnimeSources = Injekt.get(),
    private val getMangaExtensions: GetMangaExtensionsByType = Injekt.get(),
    private val getAnimeExtensions: GetAnimeExtensionsByType = Injekt.get(),
    private val toggleMangaSource: ToggleMangaSource = Injekt.get(),
    private val toggleAnimeSource: ToggleAnimeSource = Injekt.get(),
    private val toggleMangaSourcePin: ToggleMangaSourcePin = Injekt.get(),
    private val toggleAnimeSourcePin: ToggleAnimeSourcePin = Injekt.get(),
) : StateScreenModel<SourcesScreenModel.State>(State()) {

    @Immutable
    data class SourceItem(
        val id: Long,
        val name: String,
        val lang: String,
        val isAnime: Boolean,
        val type: WorkType,
        val isPinned: Boolean,
        val mangaSource: tachiyomi.domain.source.manga.model.Source? = null,
        val animeSource: tachiyomi.domain.source.anime.model.AnimeSource? = null,
    ) {
        val key: String
            get() = "${if (isAnime) "anime" else "manga"}-$id"
    }

    init {
        screenModelScope.launchIO {
            combine(
                getEnabledMangaSources.subscribe(),
                getEnabledAnimeSources.subscribe(),
                getMangaExtensions.subscribe(),
                getAnimeExtensions.subscribe(),
            ) { mangaSources, animeSources, mangaExtensions, animeExtensions ->
                val sources = mangaSources.map { source ->
                    SourceItem(
                        id = source.id,
                        name = source.name,
                        lang = source.lang,
                        isAnime = false,
                        type = UnifiedLibraryLogic.classifyMangaType(source.lang),
                        isPinned = tachiyomi.domain.source.manga.model.Pin.Pinned in source.pin,
                        mangaSource = source,
                    )
                } +
                    animeSources.map { source ->
                        SourceItem(
                            id = source.id,
                            name = source.name,
                            lang = source.lang,
                            isAnime = true,
                            type = WorkType.ANIME,
                            isPinned = tachiyomi.domain.source.anime.model.Pin.Pinned in source.pin,
                            animeSource = source,
                        )
                    }
                State(
                    isLoading = false,
                    sources = sources,
                    mangaAvailableCount = mangaExtensions.available.size,
                    mangaUpdatesCount = mangaExtensions.updates.size,
                    mangaUntrustedCount = mangaExtensions.untrusted.size,
                    animeAvailableCount = animeExtensions.available.size,
                    animeUpdatesCount = animeExtensions.updates.size,
                    animeUntrustedCount = animeExtensions.untrusted.size,
                )
            }.collect { newState ->
                mutableState.update { current ->
                    newState.copy(searchQuery = current.searchQuery)
                }
            }
        }
    }

    fun search(query: String) {
        mutableState.update { it.copy(searchQuery = query) }
    }

    fun togglePin(source: SourceItem) {
        screenModelScope.launchIO {
            if (source.isAnime) {
                source.animeSource?.let { toggleAnimeSourcePin.await(it) }
            } else {
                source.mangaSource?.let { toggleMangaSourcePin.await(it) }
            }
        }
    }

    fun disableSource(source: SourceItem) {
        screenModelScope.launchIO {
            if (source.isAnime) {
                toggleAnimeSource.await(source.id)
            } else {
                toggleMangaSource.await(source.id)
            }
        }
    }

    @Immutable
    data class State(
        val isLoading: Boolean = true,
        val sources: List<SourceItem> = emptyList(),
        val searchQuery: String = "",
        val mangaAvailableCount: Int = 0,
        val mangaUpdatesCount: Int = 0,
        val mangaUntrustedCount: Int = 0,
        val animeAvailableCount: Int = 0,
        val animeUpdatesCount: Int = 0,
        val animeUntrustedCount: Int = 0,
    ) {
        val filteredSources: List<SourceItem>
            get() {
                val query = searchQuery.trim()
                val filtered = if (query.isEmpty()) {
                    sources
                } else {
                    sources.filter {
                        it.name.contains(query, ignoreCase = true) ||
                            it.lang.contains(query, ignoreCase = true)
                    }
                }
                return filtered.sortedWith(
                    compareByDescending<SourceItem> { it.isPinned }
                        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name },
                )
            }

        val mangaSources: List<SourceItem>
            get() = filteredSources.filter { !it.isAnime }

        val animeSources: List<SourceItem>
            get() = filteredSources.filter { it.isAnime }
    }
}
