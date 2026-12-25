package eu.kanade.tachiyomi.ui.browse.manga.source.browse

import android.content.res.Configuration
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.cachedIn
import androidx.paging.filter
import androidx.paging.map
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.core.preference.asState
import eu.kanade.domain.entries.manga.interactor.UpdateManga
import eu.kanade.domain.entries.manga.model.toDomainManga
import eu.kanade.domain.source.manga.interactor.GetMangaIncognitoState
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.track.manga.interactor.AddMangaTracks
import eu.kanade.presentation.util.ioCoroutineScope
import eu.kanade.tachiyomi.data.cache.MangaCoverCache
import eu.kanade.tachiyomi.extension.manga.MangaExtensionManager
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.ui.browse.verse.VerseGenres
import eu.kanade.tachiyomi.util.removeCovers
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import logcat.LogPriority
import mihon.domain.extension.manga.model.MangaContentTier
import tachiyomi.core.common.preference.CheckboxState
import tachiyomi.core.common.preference.mapAsCheckboxState
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.category.manga.interactor.GetMangaCategories
import tachiyomi.domain.category.manga.interactor.SetMangaCategories
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.entries.manga.interactor.GetDuplicateLibraryManga
import tachiyomi.domain.entries.manga.interactor.GetManga
import tachiyomi.domain.entries.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.entries.manga.model.toMangaUpdate
import tachiyomi.domain.items.chapter.interactor.SetMangaDefaultChapterFlags
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.source.manga.interactor.GetRemoteManga
import tachiyomi.domain.source.manga.service.MangaSourceManager
import tachiyomi.domain.work.AdultPolicy
import tachiyomi.source.local.entries.manga.LocalMangaSource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.time.Instant

class BrowseMangaSourceScreenModel(
    private val sourceId: Long,
    listingQuery: String?,
    initialGenre: String? = null,
    sourceManager: MangaSourceManager = Injekt.get(),
    private val sourcePreferences: SourcePreferences = Injekt.get(),
    private val mangaExtensionManager: MangaExtensionManager = Injekt.get(),
    private val libraryPreferences: LibraryPreferences = Injekt.get(),
    private val coverCache: MangaCoverCache = Injekt.get(),
    private val getRemoteManga: GetRemoteManga = Injekt.get(),
    private val getDuplicateLibraryManga: GetDuplicateLibraryManga = Injekt.get(),
    private val getCategories: GetMangaCategories = Injekt.get(),
    private val setMangaCategories: SetMangaCategories = Injekt.get(),
    private val setMangaDefaultChapterFlags: SetMangaDefaultChapterFlags = Injekt.get(),
    private val getManga: GetManga = Injekt.get(),
    private val networkToLocalManga: NetworkToLocalManga = Injekt.get(),
    private val updateManga: UpdateManga = Injekt.get(),
    private val addTracks: AddMangaTracks = Injekt.get(),
    private val getIncognitoState: GetMangaIncognitoState = Injekt.get(),
) : StateScreenModel<BrowseMangaSourceScreenModel.State>(State(Listing.valueOf(listingQuery))) {

    var displayMode by sourcePreferences.sourceDisplayMode().asState(screenModelScope)

    val source = sourceManager.getOrStub(sourceId)

    /**
     * The source's fresh filter list. [CatalogueSource.getFilterList]
     * is extension code: a throwing implementation (broken
     * extension, null values from Java) degrades to an empty
     * filter list instead of crashing catalogue construction
     * or any later filter read.
     */
    private fun freshFilterList(): FilterList {
        val catalogueSource = source as? CatalogueSource ?: return FilterList()
        val filters = runCatching { catalogueSource.getFilterList() }
            .getOrElse { e ->
                if (e is CancellationException) throw e
                logcat(LogPriority.ERROR, e) { "getFilterList failed for source $sourceId" }
                FilterList()
            }
        // A fresh default explicit genre must not enforce
        // below ALL.
        clearExplicitSelections(filters)
        return filters
    }

    init {
        if (source is CatalogueSource) {
            mutableState.update {
                var query: String? = null
                var listing = it.listing
                val freshFilters = freshFilterList()

                if (listing is Listing.Search) {
                    query = listing.query
                    listing = Listing.Search(query, freshFilters)
                }

                // A Search listing enforces the fresh
                // defaults from the first frame, so the
                // chip claims the genre they enforce by
                // default instead of showing none while
                // the results are already narrowed.
                // Popular/Latest run unfiltered and
                // claim nothing.
                val claimedGenre = if (listing is Listing.Search) {
                    genreSelectionOf(freshFilters)
                } else {
                    null
                }
                it.copy(
                    listing = listing,
                    filters = freshFilters,
                    toolbarQuery = query,
                    genreOptions = genreOptionsOf(freshFilters),
                    selectedGenre = claimedGenre,
                    appendedGenreOptions = appendedWith(
                        current = it.appendedGenreOptions,
                        options = genreOptionsOf(freshFilters),
                        claimed = claimedGenre,
                    ),
                )
            }
        }

        // Fail closed: an unreadable incognito state (extension
        // identity read, preference failure) records no last-used
        // source instead of crashing construction.
        val incognito = runCatching { getIncognitoState.await(source.id) }
            .getOrElse { e ->
                if (e is CancellationException) throw e
                logcat(LogPriority.ERROR, e) { "Incognito state read failed for source $sourceId" }
                true
            }
        if (!incognito) {
            runCatching { sourcePreferences.lastUsedMangaSource().set(source.id) }
                .onFailure { e ->
                    if (e is CancellationException) throw e
                    logcat(LogPriority.ERROR, e) { "Last-used source write failed for $sourceId" }
                }
        }

        // The tier gate follows this catalogue for its whole
        // life, including time in the back stack: lowering the
        // content setting elsewhere replaces the grid with the
        // tier-hidden state on return, and raising it again
        // restores the listing. The first value is computed
        // synchronously so a hidden source never flashes its
        // grid for a frame. An uninstall while this catalogue
        // sits in the back stack is a different state — the
        // source is gone, not tier-hidden — and is tracked
        // beside it so the screen names the real reason.
        mutableState.update {
            val missing = isSourceMissing()
            it.copy(
                sourceMissing = missing,
                tierHidden = !missing && isTierHidden(sourcePreferences.mangaContentTier()),
            )
        }
        screenModelScope.launch {
            try {
                combine(
                    sourcePreferences.mangaContentTierChanges(),
                    mangaExtensionManager.installedExtensionsFlow,
                    mangaExtensionManager.isInitialized,
                ) { tier, _, _ -> tier }.collect { tier ->
                    // Extension identity reads inside the gate
                    // checks are guarded per emission so one
                    // bad read neither crashes nor kills the
                    // tier collector.
                    runCatching {
                        if (tier != MangaContentTier.ALL) {
                            // Below ALL explicit genre options
                            // hide and stop enforcing: clear any
                            // explicit selection the sheet or a
                            // default left on, and close an
                            // explicit genre listing to Popular.
                            clearExplicitSelections(state.value.filters)
                            clearExplicitSelections(state.value.listing.filters)
                            state.value.sheetFilters?.let(::clearExplicitSelections)
                            if (state.value.selectedGenre?.let {
                                    AdultPolicy.hasExplicitTag(listOf(it))
                                } == true
                            ) {
                                selectGenre(null)
                            }
                        }
                        mutableState.update {
                            val missing = isSourceMissing()
                            val showExplicit = tier == MangaContentTier.ALL
                            it.copy(
                                sourceMissing = missing,
                                tierHidden = !missing && isTierHidden(tier),
                                genreOptions = genreOptionsOf(it.filters),
                                appendedGenreOptions = it.appendedGenreOptions.filter { option ->
                                    showExplicit ||
                                        !AdultPolicy.hasExplicitTag(listOf(option))
                                },
                                selectedGenre = it.selectedGenre?.takeIf { genre ->
                                    showExplicit ||
                                        !AdultPolicy.hasExplicitTag(listOf(genre))
                                },
                            )
                        }
                    }.onFailure { e ->
                        if (e is CancellationException) throw e
                        logcat(LogPriority.ERROR, e) { "Tier gate update failed for source $sourceId" }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Tier gate collector failed for source $sourceId" }
            }
        }

        // Arriving from a genre search opens the genre listing.
        // Genre wins over a text listing query: when both arrive,
        // the genre listing opens and the text query is ignored.
        if (initialGenre != null) {
            searchGenre(initialGenre)
        }
    }

    /*
     * The content setting never hides this catalogue: only
     * explicit items/options filter below ALL.
     */

    /**
     * True when this catalogue's source is no longer installed
     * (uninstalled while the screen sat in the back stack).
     * The local source is built in and never missing. Until
     * the extension manager finishes its first load the
     * installed set is not evidence, so nothing is missing yet.
     */
    private fun isSourceMissing(): Boolean {
        if (sourceId == LocalMangaSource.ID) return false
        if (!mangaExtensionManager.isInitialized.value) return false
        // An unreadable source identity proves nothing about
        // presence: fail closed as missing rather than crash.
        return runCatching {
            mangaExtensionManager.installedExtensionsFlow.value
                .none { extension -> extension.sources.any { it.id == sourceId } }
        }.getOrElse { e ->
            if (e is CancellationException) throw e
            logcat(LogPriority.ERROR, e) { "Source presence check failed for $sourceId" }
            true
        }
    }

    private fun isTierHidden(tier: MangaContentTier): Boolean {
        // Owner policy: this catalogue is never tier-hidden,
        // NSFW-declared and unknown-warning sources included.
        // Only explicit items and explicit genre options hide
        // below ALL (pager filter + genreOptionsOf + sheet).
        return false
    }

    /**
     * Below ALL, switches off explicit genre selections
     * (hentai/pornographic options) in [filters] so a hidden
     * option never keeps enforcing. Mature/ecchi options
     * stay untouched. No-op at ALL.
     */
    private fun clearExplicitSelections(filters: FilterList) {
        if (sourcePreferences.animeNsfwVisible()) return
        fun clear(filter: Filter<*>) {
            when (filter) {
                is Filter.Group<*> ->
                    filter.state.filterIsInstance<Filter<*>>().forEach(::clear)

                is Filter.TriState -> if (
                    filter.state == Filter.TriState.STATE_INCLUDE &&
                    AdultPolicy.hasExplicitTag(listOf(filter.name))
                ) {
                    filter.state = Filter.TriState.STATE_IGNORE
                }

                is Filter.CheckBox -> if (
                    filter.state && AdultPolicy.hasExplicitTag(listOf(filter.name))
                ) {
                    filter.state = false
                }

                is Filter.Select<*> -> {
                    val value = filter.values.getOrNull(filter.state)?.toString()
                    if (value != null && AdultPolicy.hasExplicitTag(listOf(value))) {
                        val index = filter.values.indexOfFirst {
                            !AdultPolicy.hasExplicitTag(listOf(it.toString()))
                        }
                        if (index >= 0) filter.state = index
                    }
                }

                else -> Unit
            }
        }
        filters.forEach(::clear)
    }

    /**
     * Flow of Pager flow tied to [State.listing]
     */
    // The hide-in-library setting is read live, not frozen at
    // init: toggling it in Settings re-derives the pager, so
    // returning to this catalogue honors the new value.
    val mangaPagerFlowFlow = combine(
        state.map { it.listing }.distinctUntilChanged(),
        sourcePreferences.hideInMangaLibraryItems().changes(),
        // Tier changes re-derive the pager so explicit items
        // drop below ALL and return at ALL without leaving
        // the catalogue.
        sourcePreferences.animeNsfwVisibleChanges(),
    ) { listing, hideInLibraryItems, showExplicit ->
        Triple(listing, hideInLibraryItems, showExplicit)
    }
        .map { (listing, hideInLibraryItems, showExplicit) ->
            Pager(PagingConfig(pageSize = 25)) {
                getRemoteManga.subscribe(sourceId, listing.query ?: "", listing.filters)
            }.flow.map { pagingData ->
                // Duplicate entries across pages are removed
                // inside the paging source's load(), keyed by
                // entry url: a stateful dedupe here would
                // re-run when a cached generation is
                // re-presented and filter the whole grid out.
                // The only transform left is stateless — the
                // hide-in-library preference reads each entry
                // on its own, so replaying a generation yields
                // the same items.
                pagingData.map {
                    networkToLocalManga.await(it.toDomainManga(sourceId))
                        .let { localManga -> getManga.subscribe(localManga.url, localManga.source) }
                        .filterNotNull()
                        .stateIn(ioCoroutineScope)
                }
                    .filter { entry ->
                        (!hideInLibraryItems || !entry.value.favorite) &&
                            (
                                showExplicit ||
                                    !AdultPolicy.hasExplicitTag(entry.value.genre)
                                )
                    }
            }
                .cachedIn(ioCoroutineScope)
        }
        .stateIn(ioCoroutineScope, SharingStarted.Lazily, emptyFlow())

    fun getColumnsPreference(orientation: Int): GridCells {
        val isLandscape = orientation == Configuration.ORIENTATION_LANDSCAPE
        val columns = if (isLandscape) {
            libraryPreferences.mangaLandscapeColumns()
        } else {
            libraryPreferences.mangaPortraitColumns()
        }.get()
        return if (columns == 0) GridCells.Adaptive(128.dp) else GridCells.Fixed(columns)
    }

    // returns the number from the size slider
    fun getColumnsPreferenceForCurrentOrientation(orientation: Int): Int {
        val isLandscape = orientation == Configuration.ORIENTATION_LANDSCAPE
        return if (isLandscape) {
            libraryPreferences.mangaLandscapeColumns()
        } else {
            libraryPreferences.mangaPortraitColumns()
        }.get()
    }

    fun resetFilters() {
        if (source !is CatalogueSource) return

        mutableState.update {
            it.copy(filters = freshFilterList(), selectedGenre = null, sheetFilters = null)
        }
    }

    fun setListing(listing: Listing) {
        mutableState.update {
            it.copy(listing = listing, toolbarQuery = null, selectedGenre = null)
        }
    }

    /** The search field's ✕: back to the default Popular listing. */
    fun clearSearch() {
        resetFilters()
        setListing(Listing.Popular)
    }

    /** Genre chip tap: a plain genre listing, or back to Popular for "All". */
    fun selectGenre(genre: String?) {
        if (genre == null) {
            resetFilters()
            setListing(Listing.Popular)
        } else {
            searchGenre(genre)
        }
    }

    /*
     * Option names of the source's genre filter, for the simplified
     * genre chips: the filter named as a genre filter in its own
     * language, falling back to any filter offering a known genre.
     */
    /*
     * The source's genre filter itself: the filter named as a
     * genre filter in its own language, falling back to any
     * filter offering a known genre. Chip options and the
     * enforced-genre reading both go through this one filter
     * by identity, so a second filter that merely shares the
     * same option names can never be mistaken for it.
     */

    /**
     * True when a filter is named as a genre filter in
     * its own language and offers settable options that
     * are not format names: such a filter speaks for
     * every option it offers, known genre or not,
     * wherever the claim is counted or the unfiltered
     * sheet seed is built.
     */
    private fun isGenreNamedFilter(filter: Filter<*>): Boolean {
        return VerseGenres.isGenreNamedFilter(filter.name, genreOptionNames(filter))
    }

    private fun genreFilterOf(filters: FilterList): Filter<*>? {
        val shapes = filters.map { filter ->
            VerseGenres.GenreFilterShape(filter.name, genreOptionNames(filter))
        }
        return filters.getOrNull(VerseGenres.genreFilterIndex(shapes))
    }

    private fun genreOptionsOf(filters: FilterList): List<String> {
        // Duplicate option names would produce duplicate
        // genre-chip lazy keys: first occurrence wins. The
        // dedupe is by option key (the option's part set),
        // not exact spelling, so "Action" and "ACTION" (or
        // "Romance" and "رومانسي") never render as two
        // same-label chips, while a combined option
        // ("Action, Adventure") stays its own chip beside
        // the plain "Action" instead of hiding it. Only
        // genre-speaking options become chips: a
        // non-genre child inside the genre filter (a
        // "Completed" status option) would enforce a
        // state the claim cannot name, so its chip could
        // never highlight — the filter sheet still lists
        // it as a filter option; only the genre chips
        // exclude it. No-genre sentinels ("All", "الكل",
        // placeholders) have no speaking parts either, so
        // this one filter covers them: the row's own All
        // chip already covers them, and a source option
        // literally named "all" or "more" must not
        // collide with the row's sentinel keys or render
        // a second All chip.
        // Filter content is extension data: a malformed filter
        // (null name/state from Java, a throwing toString)
        // degrades to no genre chips instead of crashing
        // catalogue construction.
        return runCatching {
            val genreFilter = genreFilterOf(filters) ?: return@runCatching emptyList()
            val primaryOrNamed = isPrimaryOrNamedGenreFilter(genreFilter, filters)
            val showExplicit = sourcePreferences.animeNsfwVisible()
            genreOptionNames(genreFilter)
                .filter { VerseGenres.isGenreSpeakingOption(it, primaryOrNamed) }
                .filter { showExplicit || !AdultPolicy.hasExplicitTag(listOf(it)) }
                .distinctBy { VerseGenres.genreOptionKey(it) }
        }.getOrElse { e ->
            if (e is CancellationException) throw e
            logcat(LogPriority.ERROR, e) { "Genre options derivation failed for source $sourceId" }
            emptyList()
        }
    }

    private fun genreOptionNames(filter: Filter<*>): List<String> {
        return when (filter) {
            // Only settable children are genre options.
            is Filter.Group<*> -> filter.state.mapNotNull { child ->
                when (child) {
                    is Filter.TriState -> child.name
                    is Filter.CheckBox -> child.name
                    else -> null
                }
            }

            is Filter.Select<*> -> filter.values.map { it.toString() }

            else -> emptyList()
        }
    }

    /**
     * True when [filter] speaks for its options as genres in
     * full: it is the source's genre filter (the one the chips
     * come from) or it is named as a genre filter. Any other
     * filter is a fallback and speaks only for its
     * known-genre parts. Claim counting, chip-tap sibling
     * clearing and the unfiltered sheet seed all judge
     * "genre-speaking" through this one qualification, so
     * clearing and counting can never disagree.
     */
    private fun isPrimaryOrNamedGenreFilter(
        filter: Filter<*>,
        filters: FilterList,
    ): Boolean {
        return filter === genreFilterOf(filters) || isGenreNamedFilter(filter)
    }

    /**
     * The parts of one option name that speak as genres under
     * the [primaryOrNamed] qualification. A primary or
     * genre-named filter speaks for every part except
     * no-genre sentinels and known non-genre vocabulary (a
     * "Completed" status child is enforced by the results
     * but is not a genre). A fallback filter speaks only for
     * parts known to be genres: an unknown part of a
     * combined fallback option ("Cyberpunk" in "Cyberpunk,
     * Action") never speaks, so the option claims only its
     * canonical part.
     */
    private fun speakingGenreParts(option: String, primaryOrNamed: Boolean): List<String> {
        return VerseGenres.speakingGenreParts(option, primaryOrNamed)
    }

    /** True when an option speaks as at least one genre under the qualification. */
    private fun isGenreSpeakingOption(option: String, primaryOrNamed: Boolean): Boolean {
        return VerseGenres.isGenreSpeakingOption(option, primaryOrNamed)
    }

    /**
     * The appended genre options after a new claim: a claimed
     * genre the genre filter itself does not offer (enforced
     * through a second filter) joins the appended set, so the
     * chip row and the "More genres" sheet both list it — and
     * keep listing it after it is toggled off, ready to be
     * re-selected. Membership is by option key, so a claim
     * the options already carry under another spelling never
     * appends a duplicate.
     */
    private fun appendedWith(
        current: List<String>,
        options: List<String>,
        claimed: String?,
    ): List<String> {
        if (claimed == null) return current
        // An explicit claim never appends a chip below ALL.
        if (!sourcePreferences.animeNsfwVisible() &&
            AdultPolicy.hasExplicitTag(listOf(claimed))
        ) {
            return current.filter { !AdultPolicy.hasExplicitTag(listOf(it)) }
        }
        val claimedKey = VerseGenres.genreOptionKey(claimed)
        val alreadyListed = options.any {
            VerseGenres.genreOptionKey(it) == claimedKey
        } ||
            current.any { VerseGenres.genreOptionKey(it) == claimedKey }
        return if (alreadyListed) current else current + claimed
    }

    /**
     * The genre the applied filters actually enforce, or
     * null when they enforce none or several. The chip
     * never claims a genre the results do not enforce, and
     * never claims one of several: a genre is claimed only
     * when exactly one genre is enforced across all
     * filters together — every genre-named filter speaks
     * for all of its options, known genre or not, and a
     * fallback filter speaks for its known-genre options
     * (a genre set on a "Tags" group in the sheet is
     * enforced by the results, so the chip reflects it
     * rather than pretending no genre is on — but when two
     * filters enforce two genres, claiming either one
     * would lie about the other). A combined option
     * ("Action, Adventure") enforces every genre it
     * names, so it claims only when its parts are one
     * genre, never its first part alone. The same genre
     * enforced
     * under two spellings is one genre. The claim takes
     * the genre filter's own spelling when it offers that
     * genre, so the chip that highlights is the chip that
     * exists.
     *
     * A filter still sitting at its fresh-default state —
     * a Select at its default index, a Group whose checked
     * set equals its fresh default checked set — enforces
     * its default genre on the results whether or not the
     * user touched the sheet, so the chip claims it, and
     * the same filter state claims the same genre however
     * it was reached (chip tap, sheet apply, text search).
     * No-genre sentinels ("All", placeholders) still read
     * as no selection at any index, default or not. The
     * enforced count keys on the genre key, so one genre
     * enforced as "Romance" on one filter and "رومانسي"
     * on another is one genre, and the claim takes the
     * genre filter's spelling of it when offered.
     */
    private fun genreSelectionOf(filters: FilterList): String? {
        // Same malformed-filter guard as genreOptionsOf: an
        // unreadable derivation claims no genre.
        return runCatching { genreSelectionOfInternal(filters) }
            .getOrElse { e ->
                if (e is CancellationException) throw e
                logcat(LogPriority.ERROR, e) { "Genre selection derivation failed for source $sourceId" }
                null
            }
    }

    private fun genreSelectionOfInternal(filters: FilterList): String? {
        // Enforced genres by key, each keeping the
        // spelling that first enforced it, so the claim
        // carries a real source spelling even when the
        // genre filter does not offer that genre itself.
        val enforcedByKey = linkedMapOf<String, String>()
        filters.forEach { filter ->
            val primaryOrNamed = isPrimaryOrNamedGenreFilter(filter, filters)
            enforcedOptionNames(filter).forEach { option ->
                // Only the parts that speak as genres enter
                // the count: a fallback option's unknown
                // parts and a status child ("Completed")
                // inside a genre-named group are enforced
                // by the results but are not genres, so
                // they neither claim nor block a claim.
                speakingGenreParts(option, primaryOrNamed).forEach { spelling ->
                    enforcedByKey.getOrPut(VerseGenres.genreKey(spelling)) { spelling }
                }
            }
        }
        val claimed = enforcedByKey.entries.singleOrNull() ?: return null
        // The claim takes the genre option whose part set is
        // exactly the claimed genre: a combined option
        // ("Action, Adventure") never stands in for the
        // plain "Action" claim, and a plain option never
        // stands in for a combined one.
        return genreOptionsOf(filters).firstOrNull {
            VerseGenres.genreOptionKey(it) == claimed.key
        } ?: claimed.value
    }

    /**
     * The genre options one filter enforces. No-genre
     * sentinels never count at any position, and a Select
     * state outside its options list counts as nothing.
     * A filter at its fresh-default state enforces its
     * default genre like any other state: the results
     * enforce it whether or not the user touched it.
     */
    private fun enforcedOptionNames(filter: Filter<*>): List<String> {
        return when (filter) {
            is Filter.Group<*> ->
                checkedOptionNames(filter).filterNot { isAllGenreOption(it) }

            is Filter.Select<*> -> {
                // A state outside the options list names no
                // option at all: not a selection.
                val value = filter.values.getOrNull(filter.state)?.toString()
                    ?: return emptyList()
                // An "All"/placeholder sentinel is not a
                // selection at any index.
                if (isAllGenreOption(value)) return emptyList()
                listOf(value)
            }

            else -> emptyList()
        }
    }

    /** Genre option names switched on in a Group filter. */
    private fun checkedOptionNames(group: Filter.Group<*>): List<String> {
        return group.state.mapNotNull { child ->
            when (child) {
                is Filter.TriState ->
                    child.name.takeIf { child.state == Filter.TriState.STATE_INCLUDE }

                is Filter.CheckBox -> child.name.takeIf { child.state }

                else -> null
            }
        }
    }

    /**
     * True when a value names "no genre" ("All" and its kin,
     * placeholders like "Select genre", blanks) rather than
     * a genre: such a value is a sentinel at any index,
     * never a selection and never a chip.
     */
    private fun isAllGenreOption(value: String): Boolean {
        // One sentinel list lives in VerseGenres; the
        // catalogue reads it instead of keeping a copy
        // that could drift from the claim's reading.
        return VerseGenres.isSentinelOptionName(value)
    }

    fun setFilters(filters: FilterList) {
        if (source !is CatalogueSource) return

        mutableState.update {
            it.copy(
                filters = filters,
            )
        }
    }

    fun search(query: String? = null, filters: FilterList? = null) {
        if (source !is CatalogueSource) return
        // Sheet-applied explicit selections stop enforcing
        // below ALL (their options are hidden there).
        filters?.let(::clearExplicitSelections)

        val input = state.value.listing as? Listing.Search
            ?: Listing.Search(query = null, filters = freshFilterList())

        // An identical text search never restarts: the IME action
        // on an already-searched query keeps the current results.
        if (query != null && filters == null && input.query == query) return

        mutableState.update {
            val claimedGenre = when {
                // Sheet filters applied: the chip follows what
                // the sheet actually enforces, under the same
                // default-state reading as a text search over
                // Popular/Latest below — a filter still at its
                // fresh-default state enforces its default
                // genre on the results, so applying an
                // untouched sheet claims that genre instead
                // of pretending none is on. Sentinels ("All",
                // placeholders) claim nothing at any index.
                filters != null -> genreSelectionOf(filters)

                // A text search keeps the listing's filters
                // enforced, so the chip follows them too:
                // typing over a genre listing is an honest
                // text-within-genre search, and clearing the
                // text keeps the genre it still enforces.
                // The claim is derived from the enforced
                // filters rather than kept, so it matches
                // enforcement however the listing was
                // reached — over a Search listing the
                // filters are unchanged and the derivation
                // returns the claim they already carried,
                // and over Popular/Latest the input filters
                // are fresh defaults whose default genre
                // is claimed the same way a sheet apply
                // claims it. The "All" chip stays honest
                // the same way — it selects only on the
                // plain Popular/Latest listings, never
                // over a Search listing.
                query != null -> genreSelectionOf(input.filters)

                else -> it.selectedGenre
            }
            it.copy(
                listing = input.copy(
                    query = query ?: input.query,
                    filters = filters ?: input.filters,
                    revision = input.revision + 1,
                ),
                // Applied filters become the state's filters too,
                // so the sheet, the chip and the listing can never
                // disagree about what is enforced.
                filters = filters ?: it.filters,
                toolbarQuery = query ?: input.query,
                selectedGenre = claimedGenre,
                appendedGenreOptions = appendedWith(
                    current = it.appendedGenreOptions,
                    options = it.genreOptions,
                    claimed = claimedGenre,
                ),
            )
        }
    }

    fun searchGenre(genreName: String) {
        if (source !is CatalogueSource) return
        // An explicit genre only opens at the ALL tier;
        // mature/ecchi genres always open.
        if (!sourcePreferences.animeNsfwVisible() &&
            AdultPolicy.hasExplicitTag(listOf(genreName))
        ) {
            return
        }

        val defaultFilters = freshFilterList()
        // The genre-named filter speaks first; any other filter
        // offering the genre is the fallback. Either way the genre
        // is set on a filter that actually offers it — the same
        // target choice Unified search and Discover make, read
        // from the one shared implementation in VerseGenres.
        val shapes = defaultFilters.map { filter ->
            VerseGenres.GenreFilterShape(filter.name, genreOptionNames(filter))
        }
        val targetIndex = VerseGenres.genreTargetIndex(shapes, genreName)
        var matchedOption: String? = null

        when (val target = defaultFilters.getOrNull(targetIndex)) {
            is Filter.Group<*> -> {
                // The genre exists only when a settable
                // option was actually switched on; other
                // children named like the genre never count.
                // An option whose part set is exactly the
                // tapped genre wins over a combined option
                // that merely contains it, so tapping the
                // plain "Action" chip never switches on
                // "Action, Adventure".
                val settable = target.state.mapNotNull { child ->
                    when (child) {
                        is Filter.TriState -> child
                        is Filter.CheckBox -> child
                        else -> null
                    }
                }
                val matched = settable.getOrNull(
                    VerseGenres.matchedOptionIndex(settable.map { it.name }, genreName),
                )
                if (matched != null) {
                    when (matched) {
                        is Filter.TriState -> {
                            matched.state = Filter.TriState.STATE_INCLUDE
                            matchedOption = matched.name
                        }

                        is Filter.CheckBox -> {
                            matched.state = true
                            matchedOption = matched.name
                        }

                        else -> {}
                    }
                    // A chip tap means THIS genre: genre-
                    // speaking siblings in the matched group
                    // switch off, so a default-checked Action
                    // never rides along beside the tapped
                    // Romance (the same enforcement Unified
                    // search applies, so arriving here from
                    // Unified lands on the same claim).
                    // Non-genre children (a "Completed"
                    // status default) and TriState exclusions
                    // keep their state: they are not genre
                    // claims, and the sheet shows them.
                    // Sheet Apply is untouched by this: it
                    // may still enforce several genres.
                    val primaryOrNamed =
                        VerseGenres.isPrimaryOrNamedGenreFilter(targetIndex, shapes)
                    settable.forEach { child ->
                        if (child === matched) return@forEach
                        when (child) {
                            is Filter.TriState -> if (
                                child.state == Filter.TriState.STATE_INCLUDE &&
                                isGenreSpeakingOption(child.name, primaryOrNamed)
                            ) {
                                child.state = Filter.TriState.STATE_IGNORE
                            }

                            is Filter.CheckBox -> if (
                                child.state &&
                                isGenreSpeakingOption(child.name, primaryOrNamed)
                            ) {
                                child.state = false
                            }

                            else -> Unit
                        }
                    }
                }
            }

            is Filter.Select<*> -> {
                // Select values are not always Strings; the
                // option's own text is what names the genre, and
                // its index in the full values array is the state.
                // An exact part-set value wins over a combined
                // value that merely contains the genre.
                val index = VerseGenres.matchedOptionIndex(
                    target.values.map { it.toString() },
                    genreName,
                )
                if (index >= 0) {
                    target.state = index
                    matchedOption = target.values[index].toString()
                }
            }

            else -> Unit
        }

        // The claim is derived from the resulting filters,
        // exactly as a sheet apply or a text search derives
        // it. The matched group's genre siblings were
        // cleared above, so the tapped genre is the one
        // enforced; a second genre can still ride along
        // from another filter's defaults, and then no chip
        // claims either one. A text fallback enforces only
        // the fresh defaults beside the text query: when
        // those defaults enforce a genre, the results are
        // the text query narrowed by that genre and the
        // claim names it — honest, even though the chip
        // shows the default genre rather than the tapped
        // one the text searched for.
        val claimedGenre = genreSelectionOf(defaultFilters)

        mutableState.update {
            val revision = (it.listing as? Listing.Search)?.revision ?: 0
            val listing = if (matchedOption != null) {
                Listing.Search(query = null, filters = defaultFilters, revision = revision + 1)
            } else {
                // No filter speaks this genre: search its name in
                // the source's own language, shown as the plain
                // text search it is.
                Listing.Search(
                    query = VerseGenres.textQueryFor(genreName, source.lang),
                    filters = defaultFilters,
                    revision = revision + 1,
                )
            }
            it.copy(
                filters = defaultFilters,
                listing = listing,
                toolbarQuery = listing.query,
                selectedGenre = claimedGenre,
                appendedGenreOptions = appendedWith(
                    current = it.appendedGenreOptions,
                    options = it.genreOptions,
                    claimed = claimedGenre,
                ),
            )
        }
    }

    /**
     * Adds or removes a manga from the library.
     *
     * @param manga the manga to update.
     */
    fun changeMangaFavorite(manga: Manga) {
        screenModelScope.launch {
            try {
                var new = manga.copy(
                    favorite = !manga.favorite,
                    dateAdded = when (manga.favorite) {
                        true -> 0
                        false -> Instant.now().toEpochMilli()
                    },
                )

                if (!new.favorite) {
                    new = new.removeCovers(coverCache)
                } else {
                    setMangaDefaultChapterFlags.await(manga)
                    addTracks.bindEnhancedTrackers(manga, source)
                }

                updateManga.await(new.toMangaUpdate())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Favorite toggle failed for manga ${manga.id}" }
            }
        }
    }

    fun addFavorite(manga: Manga) {
        screenModelScope.launch {
            try {
                addFavoriteInternal(manga)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Add favorite failed for manga ${manga.id}" }
            }
        }
    }

    private suspend fun addFavoriteInternal(manga: Manga) {
        val categories = getCategories()
        val defaultCategoryId = libraryPreferences.defaultMangaCategory().get()
        val defaultCategory = categories.find { it.id == defaultCategoryId.toLong() }

        when {
            // Default category set
            defaultCategory != null -> {
                moveMangaToCategories(manga, defaultCategory)

                changeMangaFavorite(manga)
            }

            // Automatic 'Default' or no categories
            defaultCategoryId == 0 || categories.isEmpty() -> {
                moveMangaToCategories(manga)

                changeMangaFavorite(manga)
            }

            // Choose a category
            else -> {
                val preselectedIds = getCategories.await(manga.id).map { it.id }
                setDialog(
                    Dialog.ChangeMangaCategory(
                        manga,
                        categories.mapAsCheckboxState { it.id in preselectedIds }.toImmutableList(),
                    ),
                )
            }
        }
    }

    /**
     * Get user categories.
     *
     * @return List of categories, not including the default category
     */
    suspend fun getCategories(): List<Category> {
        return getCategories.subscribe()
            .firstOrNull()
            ?.filterNot { it.isSystemCategory }
            .orEmpty()
    }

    suspend fun getDuplicateLibraryManga(manga: Manga): Manga? {
        return getDuplicateLibraryManga.await(manga).getOrNull(0)
    }

    private fun moveMangaToCategories(manga: Manga, vararg categories: Category) {
        moveMangaToCategories(manga, categories.filter { it.id != 0L }.map { it.id })
    }

    fun moveMangaToCategories(manga: Manga, categoryIds: List<Long>) {
        screenModelScope.launchIO {
            try {
                setMangaCategories.await(
                    mangaId = manga.id,
                    categoryIds = categoryIds.toList(),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Category move failed for manga ${manga.id}" }
            }
        }
    }

    /**
     * Opens the filter sheet on a copy of the applied filters.
     * Sheet edits touch only the copy: dismissing discards them,
     * Reset resets the copy alone, and only Apply commits — so
     * the genre chip and the results never move before Apply,
     * and an abandoned edit can never leak into a later search.
     * Over Popular/Latest the copy opens genre-unselected
     * instead: those listings run unfiltered, so the sheet
     * must not read the source's default genre as applied.
     */
    fun openFilterSheet() {
        if (source !is CatalogueSource) return
        mutableState.update {
            it.copy(
                dialog = Dialog.Filter,
                sheetFilters = if (it.listing is Listing.Search) {
                    copyFilterStates(it.filters, freshFilterList())
                } else {
                    unfilteredSheetFilters(freshFilterList())
                },
            )
        }
    }

    /**
     * A fresh filter list with no genre selected: a genre
     * Select at its All sentinel and genre-speaking Group
     * options unchecked, so applying the untouched copy
     * searches with no genre enforced and claims none.
     * Only genre-speaking state clears — the same
     * qualification the claim counts with: a non-genre
     * child (a "Completed" status default inside a
     * genre-named group) keeps its default, shown in the
     * sheet and enforced honestly, and a TriState
     * exclusion keeps excluding (an exclusion is not a
     * genre claim). A genre Select offering no All
     * sentinel cannot express "none"; it keeps its
     * default, shown selected in the sheet, and the
     * claim follows what it enforces.
     */
    private fun unfilteredSheetFilters(fresh: FilterList): FilterList {
        fresh.forEach { filter ->
            val primaryOrNamed = isPrimaryOrNamedGenreFilter(filter, fresh)
            when (filter) {
                is Filter.Group<*> -> filter.state.forEach { child ->
                    when (child) {
                        is Filter.TriState -> if (
                            child.state == Filter.TriState.STATE_INCLUDE &&
                            isGenreSpeakingOption(child.name, primaryOrNamed)
                        ) {
                            child.state = Filter.TriState.STATE_IGNORE
                        }

                        is Filter.CheckBox -> if (
                            child.state &&
                            isGenreSpeakingOption(child.name, primaryOrNamed)
                        ) {
                            child.state = false
                        }

                        else -> Unit
                    }
                }

                is Filter.Select<*> -> {
                    val speaksGenre = filter.values.any {
                        isGenreSpeakingOption(it.toString(), primaryOrNamed)
                    }
                    if (speaksGenre) {
                        val sentinel = filter.values.indexOfFirst {
                            isAllGenreOption(it.toString())
                        }
                        if (sentinel >= 0) filter.state = sentinel
                    }
                }

                else -> Unit
            }
        }
        return fresh
    }

    /** Sheet edits land on the sheet copy only. */
    fun setSheetFilters(filters: FilterList) {
        mutableState.update { it.copy(sheetFilters = filters) }
    }

    /**
     * Sheet Reset: the copy returns to the source defaults
     * over a Search listing, or to the unfiltered seed over
     * Popular/Latest. Over Popular/Latest that is exactly
     * the state reopening the sheet would show; over a
     * Search listing it is not — reopening shows the
     * applied filters, while Reset deliberately goes back
     * to the defaults. Chip and results wait for Apply.
     */
    fun resetSheetFilters() {
        if (source !is CatalogueSource) return
        mutableState.update {
            it.copy(
                sheetFilters = if (it.listing is Listing.Search) {
                    freshFilterList()
                } else {
                    unfilteredSheetFilters(freshFilterList())
                },
            )
        }
    }

    /** Apply commits the sheet copy as the enforced filters. */
    fun applySheetFilters() {
        val sheet = state.value.sheetFilters ?: return
        mutableState.update { it.copy(sheetFilters = null) }
        search(filters = sheet)
    }

    /** Copies filter states onto a fresh filter list, matched by position and name. */
    private fun copyFilterStates(from: FilterList, to: FilterList): FilterList {
        from.zip(to).forEach { (source, target) -> copyFilterState(source, target) }
        return to
    }

    private fun copyFilterState(from: Filter<*>, to: Filter<*>) {
        if (from.name != to.name) return
        when (to) {
            is Filter.CheckBox -> if (from is Filter.CheckBox) to.state = from.state

            is Filter.TriState -> if (from is Filter.TriState) to.state = from.state

            is Filter.Text -> if (from is Filter.Text) to.state = from.state

            // Indices clamp to the fresh list's bounds: a source
            // whose filter values shrank between the applied list
            // and the sheet list must not carry an out-of-range
            // index into the dialog or the extension's search.
            is Filter.Select<*> -> if (from is Filter.Select<*>) {
                to.state = if (to.values.isEmpty()) 0 else from.state.coerceIn(to.values.indices)
            }

            is Filter.Sort -> if (from is Filter.Sort) {
                to.state = from.state?.let { selection ->
                    if (to.values.isEmpty()) {
                        null
                    } else {
                        selection.copy(index = selection.index.coerceIn(to.values.indices))
                    }
                }
            }

            is Filter.Group<*> -> if (from is Filter.Group<*>) {
                val fromChildren = from.state.filterIsInstance<Filter<*>>()
                val toChildren = to.state.filterIsInstance<Filter<*>>()
                fromChildren.zip(toChildren).forEach { (source, target) ->
                    copyFilterState(source, target)
                }
            }

            else -> Unit
        }
    }

    fun setDialog(dialog: Dialog?) {
        // Closing the sheet without Apply discards its copy.
        mutableState.update {
            it.copy(dialog = dialog, sheetFilters = if (dialog == null) null else it.sheetFilters)
        }
    }

    fun setToolbarQuery(query: String?) {
        mutableState.update { it.copy(toolbarQuery = query) }
    }

    sealed class Listing(open val query: String?, open val filters: FilterList) {
        data object Popular : Listing(query = GetRemoteManga.QUERY_POPULAR, filters = FilterList())
        data object Latest : Listing(query = GetRemoteManga.QUERY_LATEST, filters = FilterList())
        data class Search(
            override val query: String?,
            override val filters: FilterList,
            /**
             * Bumped on every explicit search: filter objects are
             * edited in place, so without a revision a re-applied
             * filter set would compare equal and never reload.
             */
            val revision: Int = 0,
        ) : Listing(
            query = query,
            filters = filters,
        )

        companion object {
            fun valueOf(query: String?): Listing {
                return when {
                    // "See all" and source rows arrive with no
                    // query: they mean the Popular catalogue, not
                    // a blank search with no chip selected.
                    query.isNullOrBlank() -> Popular

                    query == GetRemoteManga.QUERY_POPULAR -> Popular

                    query == GetRemoteManga.QUERY_LATEST -> Latest

                    else -> Search(query = query, filters = FilterList()) // filters are filled in later
                }
            }
        }
    }

    sealed interface Dialog {
        data object Filter : Dialog
        data class RemoveManga(val manga: Manga) : Dialog
        data class AddDuplicateManga(val manga: Manga, val duplicate: Manga) : Dialog
        data class ChangeMangaCategory(
            val manga: Manga,
            val initialSelection: ImmutableList<CheckboxState.State<Category>>,
        ) : Dialog
        data class Migrate(val newManga: Manga, val oldManga: Manga) : Dialog
    }

    @Immutable
    data class State(
        val listing: Listing,
        val filters: FilterList = FilterList(),
        /** The filter sheet's working copy; null while the sheet is closed. */
        val sheetFilters: FilterList? = null,
        val toolbarQuery: String? = null,
        val dialog: Dialog? = null,
        val genreOptions: List<String> = emptyList(),
        /**
         * Claimed genres the genre filter itself does not
         * offer (enforced through a second filter), kept so
         * the chip row and the "More genres" sheet list them
         * beside the filter's own options — including after
         * they are toggled off, ready to re-select.
         */
        val appendedGenreOptions: List<String> = emptyList(),
        val selectedGenre: String? = null,
        /** The content setting hides this source; the grid gives way to the tier state. */
        val tierHidden: Boolean = false,
        /** The source was uninstalled; the missing-source state owns the screen. */
        val sourceMissing: Boolean = false,
    ) {
        val isUserQuery get() = listing is Listing.Search && !listing.query.isNullOrEmpty()
    }
}
