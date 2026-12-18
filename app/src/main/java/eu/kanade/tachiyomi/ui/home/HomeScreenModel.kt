package eu.kanade.tachiyomi.ui.home

import androidx.compose.runtime.Immutable
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.domain.entries.anime.model.toDomainAnime
import eu.kanade.domain.entries.manga.model.toDomainManga
import eu.kanade.domain.source.anime.interactor.GetEnabledAnimeSources
import eu.kanade.domain.source.manga.interactor.GetEnabledMangaSources
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.tachiyomi.animesource.AnimeCatalogueSource
import eu.kanade.tachiyomi.data.metadata.WorkMetadataService
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.util.chapter.getNextUnread
import eu.kanade.tachiyomi.util.episode.getNextUnseen
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withTimeoutOrNull
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.domain.entries.anime.interactor.GetLibraryAnime
import tachiyomi.domain.entries.anime.interactor.NetworkToLocalAnime
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.entries.manga.interactor.GetLibraryManga
import tachiyomi.domain.entries.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.home.HomeSectionLogic
import tachiyomi.domain.library.unified.UnifiedLibraryLogic
import tachiyomi.domain.source.anime.service.AnimeSourceManager
import tachiyomi.domain.source.manga.service.MangaSourceManager
import tachiyomi.domain.work.model.TrendingWork
import tachiyomi.domain.work.model.WorkType
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * Home (discover) state. Verse hosts nothing: trending rows are AniList
 * metadata, popular rows come from the user's own installed sources and
 * are labeled with the source name, and every tap either resumes the
 * user's library or searches the user's sources.
 */
class HomeScreenModel(
    private val workMetadataService: WorkMetadataService = Injekt.get(),
    private val getLibraryManga: GetLibraryManga = Injekt.get(),
    private val getLibraryAnime: GetLibraryAnime = Injekt.get(),
    private val getEnabledMangaSources: GetEnabledMangaSources = Injekt.get(),
    private val getEnabledAnimeSources: GetEnabledAnimeSources = Injekt.get(),
    private val mangaSourceManager: MangaSourceManager = Injekt.get(),
    private val animeSourceManager: AnimeSourceManager = Injekt.get(),
    private val networkToLocalManga: NetworkToLocalManga = Injekt.get(),
    private val networkToLocalAnime: NetworkToLocalAnime = Injekt.get(),
    private val uiPreferences: UiPreferences = Injekt.get(),
    private val getChaptersByMangaId: tachiyomi.domain.items.chapter.interactor.GetChaptersByMangaId =
        Injekt.get(),
    private val getEpisodesByAnimeId: tachiyomi.domain.items.episode.interactor.GetEpisodesByAnimeId =
        Injekt.get(),
    private val mangaDownloadManager: eu.kanade.tachiyomi.data.download.manga.MangaDownloadManager =
        Injekt.get(),
    private val animeDownloadManager: eu.kanade.tachiyomi.data.download.anime.AnimeDownloadManager =
        Injekt.get(),
) : StateScreenModel<HomeScreenModel.State>(State()) {

    suspend fun getNextUnreadChapter(
        manga: tachiyomi.domain.entries.manga.model.Manga,
    ): tachiyomi.domain.items.chapter.model.Chapter? {
        return getChaptersByMangaId.await(manga.id, applyScanlatorFilter = true)
            .getNextUnread(manga, mangaDownloadManager)
    }

    suspend fun getNextUnseenEpisode(
        anime: tachiyomi.domain.entries.anime.model.Anime,
    ): tachiyomi.domain.items.episode.model.Episode? {
        return getEpisodesByAnimeId.await(anime.id)
            .getNextUnseen(anime, animeDownloadManager)
    }

    init {
        screenModelScope.launchIO {
            combine(
                getLibraryManga.subscribe(),
                getLibraryAnime.subscribe(),
            ) { libraryManga, libraryAnime ->
                val entries = libraryManga.map {
                    UnifiedLibraryLogic.mangaEntry(
                        it,
                        mangaSourceManager.getOrStub(it.manga.source).lang,
                    )
                } +
                    libraryAnime.map { UnifiedLibraryLogic.animeEntry(it) }
                entries
            }.collect { entries ->
                mutableState.update { state ->
                    state.copy(
                        libraryEntries = entries,
                        continueEntries = UnifiedLibraryLogic.continueEntries(entries),
                        newChapters = HomeSectionLogic.newChapters(
                            entries,
                            System.currentTimeMillis(),
                        ),
                    )
                }
                loadBecauseRows(entries)
            }
        }

        combine(
            uiPreferences.homeHiddenSections().changes(),
            uiPreferences.homePinnedSections().changes(),
        ) { hidden, pinned ->
            hidden.mapNotNull { name ->
                HomeSectionLogic.SectionId.entries.firstOrNull { it.name == name }
            }.toSet() to pinned.mapNotNull { name ->
                HomeSectionLogic.SectionId.entries.firstOrNull { it.name == name }
            }.toSet()
        }.onEach { (hidden, pinned) ->
            mutableState.update { it.copy(hiddenSections = hidden, pinnedSections = pinned) }
        }.launchIn(screenModelScope)

        refresh()
    }

    fun refresh() {
        screenModelScope.launchIO {
            mutableState.update { it.copy(isLoading = true) }
            supervisorScope {
                val trendingDeferred = async { workMetadataService.getTrending() }
                val popularDeferred = async { loadPopularRows() }
                val trending = trendingDeferred.await()
                val popular = popularDeferred.await()
                mutableState.update {
                    it.copy(
                        isLoading = false,
                        trending = trending,
                        popularRows = popular,
                    )
                }
            }
        }
    }

    fun setFormatFilter(filter: HomeSectionLogic.FormatFilter) {
        mutableState.update { it.copy(formatFilter = filter) }
    }

    fun toggleSectionHidden(section: HomeSectionLogic.SectionId) {
        val hidden = uiPreferences.homeHiddenSections().get().toMutableSet()
        if (!hidden.remove(section.name)) hidden += section.name
        uiPreferences.homeHiddenSections().set(hidden)
    }

    fun toggleSectionPinned(section: HomeSectionLogic.SectionId) {
        val pinned = uiPreferences.homePinnedSections().get().toMutableSet()
        if (!pinned.remove(section.name)) pinned += section.name
        uiPreferences.homePinnedSections().set(pinned)
    }

    private var becauseSeedsLoaded: List<String> = emptyList()

    private fun loadBecauseRows(entries: List<UnifiedLibraryLogic.Entry>) {
        val seeds = HomeSectionLogic.becauseSeeds(entries)
        val seedTitles = seeds.map { it.title }
        if (seedTitles == becauseSeedsLoaded) return
        becauseSeedsLoaded = seedTitles
        if (seeds.isEmpty()) {
            mutableState.update { it.copy(becauseRows = emptyList()) }
            return
        }
        screenModelScope.launchIO {
            val rows = supervisorScope {
                seeds.map { seed ->
                    async {
                        val recommendations = workMetadataService.getRecommendations(
                            title = seed.title,
                            isAnime = seed.isAnime,
                        )
                        if (recommendations.isEmpty()) {
                            null
                        } else {
                            BecauseRow(seedTitle = seed.title, works = recommendations)
                        }
                    }
                }.awaitAll().filterNotNull()
            }
            mutableState.update { it.copy(becauseRows = rows) }
        }
    }

    private suspend fun loadPopularRows(): List<PopularRow> {
        val mangaSources = runCatching { getEnabledMangaSources.subscribe().first() }.getOrDefault(emptyList())
        val animeSources = runCatching { getEnabledAnimeSources.subscribe().first() }.getOrDefault(emptyList())
        return supervisorScope {
            val mangaJobs = mangaSources.take(2).map { source ->
                async {
                    val catalogue = mangaSourceManager.get(source.id) as? CatalogueSource
                        ?: return@async null
                    val page = withTimeoutOrNull(POPULAR_TIMEOUT_MS) {
                        runCatching { catalogue.getPopularManga(1) }.getOrNull()
                    } ?: return@async null
                    val entries = page.mangas.take(POPULAR_ROW_SIZE).map { sManga ->
                        networkToLocalManga.await(sManga.toDomainManga(source.id))
                    }
                    if (entries.isEmpty()) {
                        null
                    } else {
                        PopularRow(
                            sourceId = source.id,
                            sourceName = source.name,
                            isAnime = false,
                            type = UnifiedLibraryLogic.classifyMangaType(source.lang),
                            mangaEntries = entries,
                            animeEntries = emptyList(),
                        )
                    }
                }
            }
            val animeJobs = animeSources.take(1).map { source ->
                async {
                    val catalogue = animeSourceManager.get(source.id) as? AnimeCatalogueSource
                        ?: return@async null
                    val page = withTimeoutOrNull(POPULAR_TIMEOUT_MS) {
                        runCatching { catalogue.getPopularAnime(1) }.getOrNull()
                    } ?: return@async null
                    val entries = page.animes.take(POPULAR_ROW_SIZE).map { sAnime ->
                        networkToLocalAnime.await(sAnime.toDomainAnime(source.id))
                    }
                    if (entries.isEmpty()) {
                        null
                    } else {
                        PopularRow(
                            sourceId = source.id,
                            sourceName = source.name,
                            isAnime = true,
                            type = WorkType.ANIME,
                            mangaEntries = emptyList(),
                            animeEntries = entries,
                        )
                    }
                }
            }
            (mangaJobs + animeJobs).awaitAll().filterNotNull()
        }
    }

    @Immutable
    data class PopularRow(
        val sourceId: Long,
        val sourceName: String,
        val isAnime: Boolean,
        val type: WorkType,
        val mangaEntries: List<Manga>,
        val animeEntries: List<Anime>,
    )

    @Immutable
    data class BecauseRow(
        val seedTitle: String,
        val works: List<TrendingWork>,
    )

    @Immutable
    data class State(
        val isLoading: Boolean = true,
        val trending: List<TrendingWork> = emptyList(),
        val libraryEntries: List<UnifiedLibraryLogic.Entry> = emptyList(),
        val continueEntries: List<UnifiedLibraryLogic.Entry> = emptyList(),
        val newChapters: List<UnifiedLibraryLogic.Entry> = emptyList(),
        val becauseRows: List<BecauseRow> = emptyList(),
        val popularRows: List<PopularRow> = emptyList(),
        val formatFilter: HomeSectionLogic.FormatFilter = HomeSectionLogic.FormatFilter.ALL,
        val hiddenSections: Set<HomeSectionLogic.SectionId> = emptySet(),
        val pinnedSections: Set<HomeSectionLogic.SectionId> = emptySet(),
    ) {
        val filteredTrending: List<TrendingWork>
            get() = HomeSectionLogic.filterTrending(trending, formatFilter)

        val filteredPopularRows: List<PopularRow>
            get() = popularRows.filter { HomeSectionLogic.matchesFormat(it.type, formatFilter) }

        val hero: HomeSectionLogic.Hero?
            get() = HomeSectionLogic.hero(continueEntries, filteredTrending)

        val visibleSections: List<HomeSectionLogic.SectionId>
            get() {
                val available = buildSet {
                    if (continueEntries.isNotEmpty()) add(HomeSectionLogic.SectionId.CONTINUE)
                    if (newChapters.isNotEmpty()) add(HomeSectionLogic.SectionId.NEW_CHAPTERS)
                    if (filteredTrending.isNotEmpty()) {
                        add(HomeSectionLogic.SectionId.TOP_TEN)
                        add(HomeSectionLogic.SectionId.TRENDING)
                    }
                    if (becauseRows.isNotEmpty()) add(HomeSectionLogic.SectionId.BECAUSE)
                    if (filteredPopularRows.isNotEmpty()) add(HomeSectionLogic.SectionId.POPULAR)
                }
                return HomeSectionLogic.visibleSections(available, hiddenSections, pinnedSections)
            }

        val hasAnyContent: Boolean
            get() = hero != null || visibleSections.isNotEmpty()
    }

    private companion object {
        const val POPULAR_TIMEOUT_MS = 10_000L
        const val POPULAR_ROW_SIZE = 15
    }
}
