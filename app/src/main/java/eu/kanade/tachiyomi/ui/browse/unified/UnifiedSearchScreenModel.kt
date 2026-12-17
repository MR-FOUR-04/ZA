package eu.kanade.tachiyomi.ui.browse.unified

import androidx.compose.runtime.Immutable
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.domain.entries.anime.model.toDomainAnime
import eu.kanade.domain.entries.manga.model.toDomainManga
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.animesource.AnimeCatalogueSource
import eu.kanade.tachiyomi.extension.anime.AnimeExtensionManager
import eu.kanade.tachiyomi.extension.manga.MangaExtensionManager
import eu.kanade.tachiyomi.source.CatalogueSource
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.domain.entries.anime.interactor.NetworkToLocalAnime
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.entries.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.source.anime.service.AnimeSourceManager
import tachiyomi.domain.source.manga.service.MangaSourceManager
import tachiyomi.domain.work.model.SectionStatus
import tachiyomi.domain.work.model.UnifiedSearchLanguage
import tachiyomi.domain.work.model.UnifiedSearchRules
import tachiyomi.domain.work.model.UnifiedSearchSection
import tachiyomi.domain.work.model.WorkType
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * Unified cross-source search (phase 7): every installed anime and manga
 * catalogue source is searched concurrently and results stream in per
 * source section. Only installed sources appear. Per-source timeouts keep
 * a dead source from hanging the screen.
 */
class UnifiedSearchScreenModel(
    initialQuery: String = "",
    private val highlightTitles: List<String> = emptyList(),
    private val autoOpenSingleExact: Boolean = false,
    private val sourcePreferences: SourcePreferences = Injekt.get(),
    private val mangaSourceManager: MangaSourceManager = Injekt.get(),
    private val animeSourceManager: AnimeSourceManager = Injekt.get(),
    private val mangaExtensionManager: MangaExtensionManager = Injekt.get(),
    private val animeExtensionManager: AnimeExtensionManager = Injekt.get(),
    private val networkToLocalManga: NetworkToLocalManga = Injekt.get(),
    private val networkToLocalAnime: NetworkToLocalAnime = Injekt.get(),
) : StateScreenModel<UnifiedSearchScreenModel.State>(
    State(
        query = initialQuery,
        language = sourcePreferences.unifiedSearchLanguage().get(),
    ),
) {

    private var searchJob: Job? = null

    init {
        if (initialQuery.isNotBlank()) {
            search()
        }
    }

    fun updateQuery(query: String) {
        mutableState.update { it.copy(query = query) }
    }

    /** Selecting a tab also saves it as the user's default for next time. */
    fun setLanguage(language: UnifiedSearchLanguage) {
        sourcePreferences.unifiedSearchLanguage().set(language)
        mutableState.update { it.copy(language = language) }
    }

    fun consumeAutoOpen() {
        mutableState.update { it.copy(autoOpenItem = null) }
    }

    fun search() {
        val query = state.value.query.trim()
        if (query.isBlank()) return
        searchJob?.cancel()

        val sources = collectSources()
        mutableState.update {
            it.copy(
                sections = sources.map { source ->
                    UnifiedSearchSection(
                        sourceId = source.id,
                        sourceName = source.name,
                        sourceLang = source.lang,
                        isAnime = source.isAnime,
                        status = SectionStatus.LOADING,
                    )
                },
                isSearching = true,
                autoOpenItem = null,
            )
        }

        val semaphore = Semaphore(MAX_CONCURRENT_SOURCES)
        searchJob = screenModelScope.launch {
            sources.map { source ->
                async {
                    semaphore.withPermit {
                        val result = withTimeoutOrNull(SOURCE_TIMEOUT_MS) {
                            runCatching { searchSource(source, query) }
                        }
                        if (!isActive) return@withPermit
                        updateSection(source) { section ->
                            when {
                                result == null -> section.copy(status = SectionStatus.ERROR)
                                result.isFailure -> section.copy(status = SectionStatus.ERROR)
                                result.getOrThrow().isEmpty() -> section.copy(status = SectionStatus.EMPTY)
                                else -> section.copy(
                                    status = SectionStatus.RESULTS,
                                    items = result.getOrThrow(),
                                )
                            }
                        }
                    }
                }
            }.awaitAll()

            if (isActive) {
                mutableState.update { current ->
                    current.copy(
                        isSearching = false,
                        autoOpenItem = if (autoOpenSingleExact) current.singleExactMatch() else null,
                    )
                }
            }
        }
    }

    private suspend fun searchSource(source: SearchSource, query: String): List<UnifiedItem> {
        return withIOContext {
            if (source.isAnime) {
                val animeSource = source.animeSource ?: return@withIOContext emptyList()
                animeSource.getSearchAnime(1, query, animeSource.getFilterList())
                    .animes
                    .map { networkToLocalAnime.await(it.toDomainAnime(animeSource.id)) }
                    .map { anime ->
                        UnifiedItem(
                            key = "anime-${anime.source}-${anime.url}",
                            title = anime.title,
                            thumbnailUrl = anime.thumbnailUrl,
                            type = WorkType.ANIME,
                            isExactMatch = isExact(anime.title),
                            manga = null,
                            anime = anime,
                        )
                    }
            } else {
                val mangaSource = source.mangaSource ?: return@withIOContext emptyList()
                mangaSource.getSearchManga(1, query, mangaSource.getFilterList())
                    .mangas
                    .map { networkToLocalManga.await(it.toDomainManga(mangaSource.id)) }
                    .map { manga ->
                        UnifiedItem(
                            key = "manga-${manga.source}-${manga.url}",
                            title = manga.title,
                            thumbnailUrl = manga.thumbnailUrl,
                            type = WorkType.MANGA,
                            isExactMatch = isExact(manga.title),
                            manga = manga,
                            anime = null,
                        )
                    }
            }
        }
    }

    private fun isExact(title: String): Boolean {
        val titles = highlightTitles.ifEmpty { listOf(state.value.query) }
        return UnifiedSearchRules.exactMatchIndices(listOf(title), titles).isNotEmpty()
    }

    private fun updateSection(
        source: SearchSource,
        transform: (UnifiedSearchSection<UnifiedItem>) -> UnifiedSearchSection<UnifiedItem>,
    ) {
        mutableState.update { current ->
            current.copy(
                sections = current.sections.map { section ->
                    if (section.sourceId == source.id && section.isAnime == source.isAnime) {
                        transform(section)
                    } else {
                        section
                    }
                },
            )
        }
    }

    private fun collectSources(): List<SearchSource> {
        val enabledLanguages = sourcePreferences.enabledLanguages().get()
        val tier = sourcePreferences.mangaContentTier()
        val showNsfwAnime = sourcePreferences.showNsfwSource().get()
        val disabledManga = sourcePreferences.disabledMangaSources().get()
        val disabledAnime = sourcePreferences.disabledAnimeSources().get()
        val pinnedManga = sourcePreferences.pinnedMangaSources().get()
        val pinnedAnime = sourcePreferences.pinnedAnimeSources().get()

        val mangaWarnings = mangaExtensionManager.installedExtensionsFlow.value
            .flatMap { extension -> extension.sources.map { it.id to extension.contentWarning } }
            .toMap()
        val animeNsfw = animeExtensionManager.installedExtensionsFlow.value
            .flatMap { extension -> extension.sources.map { it.id to extension.isNsfw } }
            .toMap()

        val mangaSources = mangaSourceManager.getCatalogueSources()
            .filter { source ->
                source.lang in enabledLanguages &&
                    "${source.id}" !in disabledManga &&
                    UnifiedSearchRules.isMangaSourceVisible(mangaWarnings[source.id], tier)
            }
            .map { source ->
                SearchSource(
                    id = source.id,
                    name = source.name,
                    lang = source.lang,
                    isAnime = false,
                    pinned = "${source.id}" in pinnedManga,
                    mangaSource = source,
                    animeSource = null,
                )
            }

        val animeSources = animeSourceManager.getAll()
            .filterIsInstance<AnimeCatalogueSource>()
            .filter { source ->
                source.lang in enabledLanguages &&
                    "${source.id}" !in disabledAnime &&
                    UnifiedSearchRules.isAnimeSourceVisible(animeNsfw[source.id] ?: false, showNsfwAnime)
            }
            .map { source ->
                SearchSource(
                    id = source.id,
                    name = source.name,
                    lang = source.lang,
                    isAnime = true,
                    pinned = "${source.id}" in pinnedAnime,
                    mangaSource = null,
                    animeSource = source,
                )
            }

        return (mangaSources + animeSources).sortedWith(
            compareBy<SearchSource> { !it.pinned }
                .thenBy { it.lang }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name },
        )
    }

    private data class SearchSource(
        val id: Long,
        val name: String,
        val lang: String,
        val isAnime: Boolean,
        val pinned: Boolean,
        val mangaSource: CatalogueSource?,
        val animeSource: AnimeCatalogueSource?,
    )

    @Immutable
    data class UnifiedItem(
        val key: String,
        val title: String,
        val thumbnailUrl: String?,
        val type: WorkType,
        val isExactMatch: Boolean,
        val manga: Manga?,
        val anime: Anime?,
    )

    @Immutable
    data class State(
        val query: String = "",
        val language: UnifiedSearchLanguage = UnifiedSearchLanguage.ALL,
        val sections: List<UnifiedSearchSection<UnifiedItem>> = emptyList(),
        val isSearching: Boolean = false,
        val autoOpenItem: UnifiedItem? = null,
    ) {
        val visibleSections: List<UnifiedSearchSection<UnifiedItem>>
            get() = sections.filter { language.includes(it.sourceLang) }

        fun singleExactMatch(): UnifiedItem? {
            val exact = sections.flatMap { it.items }.filter { it.isExactMatch }
            return exact.singleOrNull()
        }
    }

    companion object {
        private const val SOURCE_TIMEOUT_MS = 8_000L
        private const val MAX_CONCURRENT_SOURCES = 5
    }
}
