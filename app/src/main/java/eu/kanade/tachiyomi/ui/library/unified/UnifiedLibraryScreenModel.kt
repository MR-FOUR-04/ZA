package eu.kanade.tachiyomi.ui.library.unified

import androidx.compose.runtime.Immutable
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.domain.entries.anime.interactor.UpdateAnime
import eu.kanade.domain.entries.manga.interactor.UpdateManga
import eu.kanade.domain.items.chapter.interactor.SetReadStatus
import eu.kanade.domain.items.episode.interactor.SetSeenStatus
import eu.kanade.presentation.components.SEARCH_DEBOUNCE_MILLIS
import eu.kanade.tachiyomi.data.download.anime.AnimeDownloadManager
import eu.kanade.tachiyomi.data.download.manga.MangaDownloadManager
import eu.kanade.tachiyomi.util.chapter.getNextUnread
import eu.kanade.tachiyomi.util.episode.getNextUnseen
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.lang.launchNonCancellable
import tachiyomi.domain.category.anime.interactor.GetVisibleAnimeCategories
import tachiyomi.domain.category.anime.interactor.SetAnimeCategories
import tachiyomi.domain.category.manga.interactor.GetVisibleMangaCategories
import tachiyomi.domain.category.manga.interactor.SetMangaCategories
import tachiyomi.domain.entries.anime.interactor.GetLibraryAnime
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.entries.anime.model.AnimeUpdate
import tachiyomi.domain.entries.manga.interactor.GetLibraryManga
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.entries.manga.model.MangaUpdate
import tachiyomi.domain.items.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.items.chapter.model.Chapter
import tachiyomi.domain.items.episode.interactor.GetEpisodesByAnimeId
import tachiyomi.domain.items.episode.model.Episode
import tachiyomi.domain.library.model.LibraryDisplayMode
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.library.unified.UnifiedLibraryLogic
import tachiyomi.domain.source.manga.service.MangaSourceManager
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * Unified library: manga and anime favorites merged into one list of
 * category pages. Categories with the same name on both sides share a page;
 * the type filter chips narrow a page to anime, manga, or manhwa. Sorting
 * and display mode follow the existing library preferences so nothing the
 * user configured is lost.
 */
class UnifiedLibraryScreenModel(
    private val getLibraryManga: GetLibraryManga = Injekt.get(),
    private val getLibraryAnime: GetLibraryAnime = Injekt.get(),
    private val getMangaCategories: GetVisibleMangaCategories = Injekt.get(),
    private val getAnimeCategories: GetVisibleAnimeCategories = Injekt.get(),
    private val setMangaCategories: SetMangaCategories = Injekt.get(),
    private val setAnimeCategories: SetAnimeCategories = Injekt.get(),
    private val updateManga: UpdateManga = Injekt.get(),
    private val updateAnime: UpdateAnime = Injekt.get(),
    private val setReadStatus: SetReadStatus = Injekt.get(),
    private val setSeenStatus: SetSeenStatus = Injekt.get(),
    private val getChaptersByMangaId: GetChaptersByMangaId = Injekt.get(),
    private val getEpisodesByAnimeId: GetEpisodesByAnimeId = Injekt.get(),
    private val mangaDownloadManager: MangaDownloadManager = Injekt.get(),
    private val animeDownloadManager: AnimeDownloadManager = Injekt.get(),
    private val mangaSourceManager: MangaSourceManager = Injekt.get(),
    private val libraryPreferences: LibraryPreferences = Injekt.get(),
) : StateScreenModel<UnifiedLibraryScreenModel.State>(State()) {

    var activePageIndex: Int = 0

    init {
        screenModelScope.launchIO {
            combine(
                combine(
                    state.map { it.searchQuery }.distinctUntilChanged().debounce(SEARCH_DEBOUNCE_MILLIS),
                    state.map { it.typeFilter }.distinctUntilChanged(),
                    getLibraryManga.subscribe(),
                    getLibraryAnime.subscribe(),
                    combine(
                        getMangaCategories.subscribe(),
                        getAnimeCategories.subscribe(),
                    ) { mangaCategories, animeCategories -> mangaCategories to animeCategories },
                ) { searchQuery, typeFilter, libraryManga, libraryAnime, categories ->
                    LibraryInputs(searchQuery, typeFilter, libraryManga, libraryAnime, categories)
                },
                combine(
                    libraryPreferences.mangaSortingMode().changes(),
                    libraryPreferences.randomMangaSortSeed().changes(),
                ) { sort, seed -> sort to seed },
            ) { inputs, sortAndSeed ->
                val searchQuery = inputs.searchQuery
                val typeFilter = inputs.typeFilter
                val libraryManga = inputs.libraryManga
                val libraryAnime = inputs.libraryAnime
                val (mangaCategories, animeCategories) = inputs.categories
                val (sort, seed) = sortAndSeed
                val unifiedCategories = UnifiedLibraryLogic.mergeCategories(
                    mangaCategories = mangaCategories,
                    animeCategories = animeCategories,
                )
                val mangaByCategory = libraryManga.groupBy { it.category }
                val animeByCategory = libraryAnime.groupBy { it.category }
                val pages = unifiedCategories.map { category ->
                    val entries = UnifiedLibraryLogic.entriesForCategory(
                        category = category,
                        mangaByCategoryId = mangaByCategory,
                        animeByCategoryId = animeByCategory,
                        mangaSourceLanguage = { sourceId ->
                            mangaSourceManager.getOrStub(sourceId).lang
                        },
                    )
                    Page(
                        category = category,
                        entries = UnifiedLibraryLogic.sortEntries(
                            UnifiedLibraryLogic.searchEntries(
                                UnifiedLibraryLogic.filterEntries(entries, typeFilter),
                                searchQuery.orEmpty(),
                            ),
                            sort,
                            seed,
                        ),
                    )
                }.filter { page ->
                    // Hide empty pages while searching/filtering; keep the
                    // full category list otherwise so pages stay stable.
                    if (searchQuery.isNullOrEmpty() && typeFilter == UnifiedLibraryLogic.TypeFilter.ALL) {
                        true
                    } else {
                        page.entries.isNotEmpty()
                    }
                }

                val totalCount = (libraryManga.map { it.manga.id } to libraryAnime.map { it.anime.id })
                    .let { (mangaIds, animeIds) -> mangaIds.distinct().size + animeIds.distinct().size }

                Triple(pages, unifiedCategories, totalCount)
            }.collect { (pages, categories, totalCount) ->
                mutableState.update { state ->
                    state.copy(
                        isLoading = false,
                        pages = pages,
                        categories = categories,
                        totalCount = totalCount,
                        selection = state.selection.filter { key ->
                            pages.any { page -> page.entries.any { it.key == key } }
                        }.toSet(),
                    )
                }
            }
        }

        libraryPreferences.displayMode().changes()
            .onEach { mode -> mutableState.update { it.copy(displayMode = mode) } }
            .launchIn(screenModelScope)
    }

    fun search(query: String?) {
        mutableState.update { it.copy(searchQuery = query) }
    }

    fun setTypeFilter(filter: UnifiedLibraryLogic.TypeFilter) {
        mutableState.update { it.copy(typeFilter = filter) }
    }

    fun toggleSelection(entry: UnifiedLibraryLogic.Entry) {
        mutableState.update { state ->
            val selection = if (entry.key in state.selection) {
                state.selection - entry.key
            } else {
                state.selection + entry.key
            }
            state.copy(selection = selection)
        }
    }

    fun selectAll(page: Int) {
        val entries = state.value.pages.getOrNull(page)?.entries.orEmpty()
        mutableState.update { it.copy(selection = entries.map { entry -> entry.key }.toSet()) }
    }

    fun invertSelection(page: Int) {
        val entries = state.value.pages.getOrNull(page)?.entries.orEmpty()
        mutableState.update { state ->
            val pageKeys = entries.map { it.key }.toSet()
            state.copy(selection = (state.selection - pageKeys) + (pageKeys - state.selection))
        }
    }

    fun clearSelection() {
        mutableState.update { it.copy(selection = emptySet()) }
    }

    private fun selectedEntries(): List<UnifiedLibraryLogic.Entry> {
        val selection = state.value.selection
        return state.value.pages.flatMap { it.entries }.filter { it.key in selection }
    }

    fun markSelectionRead(read: Boolean) {
        val entries = selectedEntries()
        screenModelScope.launchNonCancellable {
            entries.forEach { entry ->
                entry.manga?.let { setReadStatus.await(manga = it.manga, read = read) }
                entry.anime?.let { setSeenStatus.await(anime = it.anime, seen = read) }
            }
        }
        clearSelection()
    }

    fun openDeleteDialog() {
        mutableState.update { it.copy(dialog = Dialog.Delete) }
    }

    fun openChangeCategoryDialog() {
        mutableState.update { it.copy(dialog = Dialog.ChangeCategory) }
    }

    fun dismissDialog() {
        mutableState.update { it.copy(dialog = null) }
    }

    fun removeSelectionFromLibrary() {
        val entries = selectedEntries()
        screenModelScope.launchNonCancellable {
            val mangaUpdates = entries.mapNotNull { it.manga?.manga }
                .distinctBy { it.id }
                .map { MangaUpdate(favorite = false, id = it.id) }
            if (mangaUpdates.isNotEmpty()) updateManga.awaitAll(mangaUpdates)

            val animeUpdates = entries.mapNotNull { it.anime?.anime }
                .distinctBy { it.id }
                .map { AnimeUpdate(favorite = false, id = it.id) }
            if (animeUpdates.isNotEmpty()) updateAnime.awaitAll(animeUpdates)
        }
        dismissDialog()
        clearSelection()
    }

    /** Moves the selection to one unified category (per-side category ids). */
    fun moveSelectionToCategory(category: UnifiedLibraryLogic.UnifiedCategory) {
        val entries = selectedEntries()
        screenModelScope.launchNonCancellable {
            entries.forEach { entry ->
                entry.manga?.let {
                    val ids = category.mangaCategoryId?.takeIf { id -> id != 0L }
                        ?.let { id -> listOf(id) } ?: emptyList()
                    setMangaCategories.await(it.manga.id, ids)
                }
                entry.anime?.let {
                    val ids = category.animeCategoryId?.takeIf { id -> id != 0L }
                        ?.let { id -> listOf(id) } ?: emptyList()
                    setAnimeCategories.await(it.anime.id, ids)
                }
            }
        }
        dismissDialog()
        clearSelection()
    }

    suspend fun getNextUnreadChapter(manga: Manga): Chapter? {
        return getChaptersByMangaId.await(manga.id, applyScanlatorFilter = true)
            .getNextUnread(manga, mangaDownloadManager)
    }

    suspend fun getNextUnseenEpisode(anime: Anime): Episode? {
        return getEpisodesByAnimeId.await(anime.id).getNextUnseen(anime, animeDownloadManager)
    }

    fun setSort(sort: tachiyomi.domain.library.manga.model.MangaLibrarySort) {
        libraryPreferences.mangaSortingMode().set(sort)
    }

    fun setDisplayMode(mode: LibraryDisplayMode) {
        libraryPreferences.displayMode().set(mode)
    }

    fun getRandomEntry(page: Int): UnifiedLibraryLogic.Entry? {
        return state.value.pages.getOrNull(page)?.entries?.randomOrNull()
    }

    @Immutable
    data class Page(
        val category: UnifiedLibraryLogic.UnifiedCategory,
        val entries: List<UnifiedLibraryLogic.Entry>,
    )

    sealed interface Dialog {
        data object Delete : Dialog
        data object ChangeCategory : Dialog
    }

    @Immutable
    private data class LibraryInputs(
        val searchQuery: String?,
        val typeFilter: UnifiedLibraryLogic.TypeFilter,
        val libraryManga: List<tachiyomi.domain.library.manga.LibraryManga>,
        val libraryAnime: List<tachiyomi.domain.library.anime.LibraryAnime>,
        val categories: Pair<
            List<tachiyomi.domain.category.model.Category>,
            List<tachiyomi.domain.category.model.Category>,
            >,
    )

    data class State(
        val isLoading: Boolean = true,
        val pages: List<Page> = emptyList(),
        val categories: List<UnifiedLibraryLogic.UnifiedCategory> = emptyList(),
        val totalCount: Int = 0,
        val searchQuery: String? = null,
        val typeFilter: UnifiedLibraryLogic.TypeFilter = UnifiedLibraryLogic.TypeFilter.ALL,
        val selection: Set<String> = emptySet(),
        val displayMode: LibraryDisplayMode = LibraryDisplayMode.default,
        val dialog: Dialog? = null,
    ) {
        val isLibraryEmpty: Boolean
            get() = totalCount == 0

        val selectionMode: Boolean
            get() = selection.isNotEmpty()
    }
}
