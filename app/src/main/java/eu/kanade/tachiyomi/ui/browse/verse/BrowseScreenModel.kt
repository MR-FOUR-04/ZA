package eu.kanade.tachiyomi.ui.browse.verse

import androidx.compose.runtime.Immutable
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.domain.entries.anime.model.toDomainAnime
import eu.kanade.domain.entries.manga.model.toDomainManga
import eu.kanade.domain.source.anime.interactor.GetEnabledAnimeSources
import eu.kanade.domain.source.manga.interactor.GetEnabledMangaSources
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.animesource.AnimeCatalogueSource
import eu.kanade.tachiyomi.animesource.model.AnimeFilter
import eu.kanade.tachiyomi.animesource.model.AnimeFilterList
import eu.kanade.tachiyomi.data.metadata.WorkMetadataService
import eu.kanade.tachiyomi.extension.anime.AnimeExtensionManager
import eu.kanade.tachiyomi.extension.manga.MangaExtensionManager
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import logcat.LogPriority
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.entries.anime.interactor.NetworkToLocalAnime
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.entries.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.source.anime.service.AnimeSourceManager
import tachiyomi.domain.source.manga.service.MangaSourceManager
import tachiyomi.domain.work.AdultPolicy
import tachiyomi.domain.work.model.TrendingWork
import tachiyomi.domain.work.model.WorkType
import tachiyomi.source.local.entries.anime.LocalAnimeSource
import tachiyomi.source.local.entries.manga.LocalMangaSource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.concurrent.ConcurrentHashMap

/**
 * Discover state: a trending grid plus one popular section per
 * installed source. Trending covers come from WorkMetadataService
 * metadata; source sections come from the user's own sources and are
 * labeled with the source name. Type and genre chips filter both.
 *
 * Genre matching goes through [VerseGenres]: chips carry AniList's
 * canonical names, source filters and entry tags are matched by
 * normalized synonyms, and a section with no titles for the active
 * genre stays visible as a compact empty row instead of vanishing.
 * Sections load in batches, first screen first; [loadMoreSections]
 * brings in the next batch.
 */
class BrowseScreenModel(
    private val workMetadataService: WorkMetadataService = Injekt.get(),
    private val sourcePreferences: SourcePreferences = Injekt.get(),
    private val getEnabledMangaSources: GetEnabledMangaSources = Injekt.get(),
    private val getEnabledAnimeSources: GetEnabledAnimeSources = Injekt.get(),
    private val mangaSourceManager: MangaSourceManager = Injekt.get(),
    private val animeSourceManager: AnimeSourceManager = Injekt.get(),
    private val networkToLocalManga: NetworkToLocalManga = Injekt.get(),
    private val networkToLocalAnime: NetworkToLocalAnime = Injekt.get(),
    private val mangaExtensionManager: MangaExtensionManager = Injekt.get(),
    private val animeExtensionManager: AnimeExtensionManager = Injekt.get(),
) : StateScreenModel<BrowseScreenModel.State>(State()) {

    enum class TypeFilter {
        ALL,
        ANIME,
        MANGA,
        MANHWA,
        ;

        /** Manga covers manga, manhua and novels; badges still show the true type. */
        fun matches(type: WorkType): Boolean = when (this) {
            ALL -> true

            ANIME -> type == WorkType.ANIME

            MANGA ->
                type == WorkType.MANGA ||
                    type == WorkType.MANHUA ||
                    type == WorkType.NOVEL ||
                    type == WorkType.OTHER

            MANHWA -> type == WorkType.MANHWA
        }
    }

    enum class SectionStatus {
        LOADING,
        RESULTS,
        EMPTY,
        ERROR,
    }

    @Immutable
    data class DiscoverSource(
        val id: Long,
        val name: String,
        val lang: String,
        val isAnime: Boolean,
        /** Language-proxy type; only used until content tags classify the entries. */
        val proxyType: WorkType,
    ) {
        val key: String
            get() = "${if (isAnime) "anime" else "manga"}-$id"
    }

    @Immutable
    data class SourceSection(
        val source: DiscoverSource,
        val status: SectionStatus = SectionStatus.LOADING,
        val mangaItems: List<Manga> = emptyList(),
        val animeItems: List<Anime> = emptyList(),
        /** Content-derived section type; null while only the language proxy speaks. */
        val contentType: WorkType? = null,
        /**
         * A refresh of this section failed while its covers
         * stayed on screen: the row keeps them and names the
         * failure inline instead of collapsing to an error.
         */
        val refreshFailed: Boolean = false,
    ) {
        /** The type this section answers to under the type chips. */
        val effectiveType: WorkType
            get() = contentType ?: source.proxyType

        fun mangaTypeOf(manga: Manga): VerseWorkClassifier.ClassifiedType {
            return VerseWorkClassifier.classifyManga(manga.genre, source.lang)
        }

        /**
         * Entries the active type chip lets through, classified
         * by content. An entry whose format is unproven (no
         * format tag; the type is only a language proxy) stays
         * visible under both the Manga and Manhwa chips: an
         * untagged manhwa in an Arabic/English source must not
         * vanish from the Manhwa chip just because the source
         * never tagged it. Proven formats still filter
         * strictly, and the cover badge only ever names a
         * proven type.
         */
        fun visibleMangaItems(typeFilter: TypeFilter): List<Manga> {
            return mangaItems.filter { manga ->
                val classified = mangaTypeOf(manga)
                typeFilter.matches(classified.type) ||
                    (
                        !classified.contentDerived &&
                            (typeFilter == TypeFilter.MANGA || typeFilter == TypeFilter.MANHWA)
                        )
            }
        }

        fun matchesType(typeFilter: TypeFilter): Boolean {
            if (typeFilter == TypeFilter.ALL) return true
            if (source.isAnime) return typeFilter.matches(WorkType.ANIME)
            // A section answers the chip when its content does, not
            // only when its language proxy does: an English source
            // full of manhwa-tagged entries is a manhwa section.
            return visibleMangaItems(typeFilter).isNotEmpty() ||
                typeFilter.matches(effectiveType)
        }
    }

    private var sectionsJob: Job? = null

    // Every "More sources" batch runs to completion: a new batch
    // never cancels the one before it, so no section is stranded
    // in LOADING. Only a full section reload cancels them.
    // Concurrent registries: the IO source collector cancels
    // and clears these while Main-thread UI actions add to and
    // iterate them, and completion handlers remove off-Main.
    private val loadMoreJobs = ConcurrentHashMap.newKeySet<Job>()

    // Unfiltered trending, retained so a tier change re-filters
    // immediately instead of waiting for the next refresh.
    private var rawTrending: List<tachiyomi.domain.work.model.TrendingWork> = emptyList()

    private var trendingJob: Job? = null
    private val retryJobs = ConcurrentHashMap<String, Job>()

    // A pull-to-refresh keeps the loaded covers on screen and
    // swaps each section as its reload lands, so the refresh
    // indicator alone cannot say when it is done: these track
    // the loads still in flight for it. Section keys are
    // added and removed from IO coroutines, hence the
    // concurrent set.
    @Volatile
    private var trendingLoadInFlight = false

    // Only the newest trending load may clear the in-flight
    // flag: a cancelled predecessor finishing late must not
    // end a refresh its successor is still running.
    @Volatile
    private var trendingGeneration = 0
    private val refreshPendingSections = ConcurrentHashMap.newKeySet<String>()

    /**
     * Genre option names per source key; filter lists themselves
     * are re-read per load. Entries die with the extension set
     * that produced them: an extension update can change a
     * source's filters, so [extensionFingerprint] changing clears
     * the cache instead of serving stale genre options.
     */
    private val genreOptionsCache = ConcurrentHashMap<String, List<String>>()

    // Written by the source collector, read by section loads on
    // other threads: volatile so a load's stamp check never reads
    // a stale fingerprint.
    @Volatile
    private var extensionFingerprint: String = ""

    private val sectionLoadSemaphore = Semaphore(MAX_CONCURRENT_SECTION_LOADS)

    // Last ALL-tier value the tier collector acted on: only a
    // real raise to ALL reloads sections to restore explicit
    // items dropped below ALL.
    @Volatile
    private var lastShowExplicit: Boolean = sourcePreferences.animeNsfwVisible()

    init {
        // Tier changes re-filter immediately. Owner policy:
        // only literal hentai/pornographic works hide below
        // ALL; mature/ecchi/18+/adult-tag/unknown stay, and
        // NSFW-declared sources keep their sections.
        // Explicit-filtered-to-empty trending is not an
        // error: only a raw empty fetch is.
        screenModelScope.launchIO {
            try {
                sourcePreferences.animeNsfwVisibleChanges().collect { showExplicit ->
                    val previous = lastShowExplicit
                    lastShowExplicit = showExplicit
                    if (!showExplicit &&
                        state.value.selectedGenre?.let {
                            AdultPolicy.hasExplicitTag(listOf(it))
                        } == true
                    ) {
                        selectGenre(null)
                    }
                    val trending = rawTrending.filter { work ->
                        showExplicit || !AdultPolicy.hasExplicitTag(work.genres)
                    }
                    mutableState.update { state ->
                        state.copy(
                            trending = if (rawTrending.isEmpty()) {
                                state.trending
                            } else {
                                trending
                            },
                            trendingError = if (rawTrending.isEmpty()) {
                                state.trendingError
                            } else {
                                false
                            },
                            // The fetch succeeded and the tier alone
                            // emptied it: said plainly, never silent.
                            trendingHiddenByTier = rawTrending.isNotEmpty() &&
                                trending.isEmpty(),
                            sections = if (showExplicit) {
                                state.sections
                            } else {
                                state.sections.map { explicitFiltered(it) }
                            },
                        )
                    }
                    // Raising to ALL restores explicit section
                    // items dropped below ALL.
                    if (showExplicit && !previous && state.value.sections.isNotEmpty()) {
                        loadSections(keepContent = true)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                logcat(LogPriority.ERROR, e) { "Trending tier collector failed" }
            }
        }
        loadTrending()
        screenModelScope.launchIO {
            try {
                // Until both extension managers finish their
                // first load, the diagnosis below is held so
                // the banner never flashes a guessed blocker
                // on incomplete data.
                val extensionsReady = combine(
                    mangaExtensionManager.isInitialized,
                    animeExtensionManager.isInitialized,
                ) { mangaReady, animeReady -> mangaReady && animeReady }
                val derivedSources = combine(
                    getEnabledMangaSources.subscribe(),
                    getEnabledAnimeSources.subscribe(),
                    // No tier gate on sources: NSFW-declared and
                    // unknown-warning sources keep their sections
                    // at every tier; only explicit items filter
                    // below ALL. Extension flows still re-derive
                    // on install/update (fingerprint below).
                    mangaExtensionManager.installedExtensionsFlow,
                    animeExtensionManager.installedExtensionsFlow,
                ) { mangaSources, animeSources, mangaExtensions, animeExtensions ->
                    // The enabled-sources interactors list the
                    // last-used source twice (the source itself plus
                    // an isUsedLast copy for the sources list's
                    // "last used" row). Discover keys its grid by
                    // source, so the duplicate must die here, at the
                    // derivation every consumer reads: first
                    // occurrence wins, and the interleaved list, the
                    // batch counts and the retry keys all stay
                    // single-entry per source.
                    val enabledMangaSources = mangaSources.distinctBy { it.id }
                    val enabledAnimeSources = animeSources.distinctBy { it.id }
                    val manga = enabledMangaSources
                        .filter { source -> source.id != LocalMangaSource.ID }
                        .mapNotNull { source ->
                            // Language codes are trimmed once, at
                            // storage: a padded code ("ko ") must
                            // proxy, classify and render as the
                            // language it names, not fall through
                            // as an unknown one. Identity reads are
                            // guarded per source: an unreadable
                            // source is skipped, never a crash.
                            runCatching {
                                val lang = source.lang.trim()
                                DiscoverSource(
                                    id = source.id,
                                    name = source.name,
                                    lang = lang,
                                    isAnime = false,
                                    proxyType = WorkType.fromSourceLanguage(lang),
                                )
                            }.getOrElse { e ->
                                if (e is CancellationException) throw e
                                logcat(LogPriority.ERROR, e) { "Skipping source with unreadable identity" }
                                null
                            }
                        }
                    val anime = enabledAnimeSources
                        .filter { source ->
                            source.id != LocalAnimeSource.ID &&
                                !mihon.domain.extension.NonAnimeExtensionFilter.isNonAnimeJunk(source.name)
                        }
                        .mapNotNull { source ->
                            runCatching {
                                DiscoverSource(
                                    id = source.id,
                                    name = source.name,
                                    lang = source.lang.trim(),
                                    isAnime = true,
                                    proxyType = WorkType.ANIME,
                                )
                            }.getOrElse { e ->
                                if (e is CancellationException) throw e
                                logcat(LogPriority.ERROR, e) { "Skipping source with unreadable identity" }
                                null
                            }
                        }
                    // Why no extension source can browse matters
                    // for the banner's honesty: sources a language
                    // setting hides are not "turned off". The
                    // built-in local sources are always present,
                    // so every diagnosis keys on extension sources
                    // alone — locals never mask a stranded user.
                    val hasExtensionSources = manga.any { it.id != LocalMangaSource.ID } ||
                        anime.any { it.id != LocalAnimeSource.ID }
                    val hasEnabledExtensionSources =
                        enabledMangaSources.any { it.id != LocalMangaSource.ID } ||
                            enabledAnimeSources.any { it.id != LocalAnimeSource.ID }
                    // The tier never hides a source (explicit
                    // items filter per item instead), so it is
                    // never the diagnosis.
                    val hiddenByTier = false
                    val hiddenByLanguage = !hiddenByTier &&
                        !hasExtensionSources &&
                        !hasEnabledExtensionSources &&
                        hasLanguageHiddenSources()
                    // Enabled extension sources exist but none
                    // can browse yet: the registration pipeline
                    // is still landing. The diagnosis waits
                    // (bounded by the managers' first load)
                    // instead of guessing a blocker.
                    val diagnosisPending = hasEnabledExtensionSources &&
                        !hasExtensionSources &&
                        !hiddenByTier
                    DerivedSources(
                        sources = interleave(manga, anime),
                        hasExtensionSources = hasExtensionSources,
                        hasEnabledExtensionSources = hasEnabledExtensionSources,
                        hiddenByTier = hiddenByTier,
                        hiddenByLanguage = hiddenByLanguage,
                        diagnosisPending = diagnosisPending,
                        // Package + version of every installed
                        // extension: any install, update or removal
                        // changes it and retires cached genre options.
                        extensionFingerprint = (
                            mangaExtensions.map {
                                "${it.pkgName}:${it.versionCode}"
                            } +
                                animeExtensions.map {
                                    "${it.pkgName}:${it.versionCode}"
                                }
                            ).sorted().joinToString(","),
                    )
                }
                // Sources count as loaded only once the whole
                // registration pipeline has landed: both extension
                // managers finished their first load, both source
                // managers report initialized, and their catalogues
                // match the installed extensions. The catalogues
                // rebuild a beat after each extension emission, so
                // the first derived emission can carry an empty
                // enabled list while sources are still landing;
                // gating on the match (Unified search's
                // catalogueStale rule, mirrored) keeps the
                // add-sources banner from flashing on that beat.
                // Collecting the catalogue flows makes the landing
                // itself re-derive the gate.
                val sourcesReadyFlow = combine(
                    extensionsReady,
                    mangaSourceManager.catalogueSources,
                    animeSourceManager.sources,
                    mangaSourceManager.isInitialized,
                    animeSourceManager.isInitialized,
                ) { ready, _, _, mangaCatalogueReady, animeCatalogueReady ->
                    ready && mangaCatalogueReady && animeCatalogueReady && !catalogueStale()
                }
                combine(derivedSources, sourcesReadyFlow) { derived, sourcesReady ->
                    derived.copy(
                        diagnosisPending = derived.diagnosisPending && !sourcesReady,
                        sourcesReady = sourcesReady,
                    )
                }.collect { derived ->
                    val sources = derived.sources
                    val previous = state.value
                    val changed = sources != previous.sources
                    val fingerprintChanged =
                        derived.extensionFingerprint != extensionFingerprint
                    if (fingerprintChanged) {
                        extensionFingerprint = derived.extensionFingerprint
                        genreOptionsCache.clear()
                        // Loads in flight are answering with the old
                        // extension set's genre options: stop them
                        // here, and let the reconcile below restart
                        // every section still loading. A load that
                        // slips past cancellation is dropped by its
                        // fingerprint stamp when it lands.
                        sectionsJob?.cancel()
                        sectionsJob = null
                        loadMoreJobs.forEach { it.cancel() }
                        loadMoreJobs.clear()
                        retryJobs.values.forEach { it.cancel() }
                        retryJobs.clear()
                        // The cancelled loads will never land: their
                        // refresh-pending entries die with them, and
                        // the reconcile below restarts what still
                        // needs loading.
                        refreshPendingSections.clear()
                    }
                    // The user's expansion intent survives a source-set
                    // change: the shown count is the intent capped by
                    // what exists, so a shrink caps the display
                    // without forgetting the expansion, and a regrow
                    // restores it instead of collapsing Discover back
                    // to the shrunk count.
                    val nextDesiredCount = if (previous.desiredShownCount == 0) {
                        SECTION_BATCH_SIZE
                    } else {
                        previous.desiredShownCount
                    }
                    val nextShownCount = minOf(nextDesiredCount, sources.size)
                    mutableState.update {
                        it.copy(
                            sources = sources,
                            // Loaded is monotonic: once the pipeline
                            // has landed, a later catalogue rebuild
                            // (an install landing) never unloads the
                            // screen back into its pending state.
                            sourcesLoaded = it.sourcesLoaded || derived.sourcesReady,
                            hasInstalledSources = hasInstalledSources(),
                            hasExtensionSources = derived.hasExtensionSources,
                            hasEnabledExtensionSources = derived.hasEnabledExtensionSources,
                            hiddenByTier = derived.hiddenByTier,
                            hiddenByLanguage = derived.hiddenByLanguage,
                            sourcesDiagnosisPending = derived.diagnosisPending,
                            shownSourceCount = nextShownCount,
                            desiredShownCount = nextDesiredCount,
                        )
                    }
                    if (changed || fingerprintChanged) {
                        reconcileSections(
                            sources.take(nextShownCount),
                            reloadLoading = fingerprintChanged,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                logcat(LogPriority.ERROR, e) { "Discover source collector failed" }
            }
        }
    }

    /**
     * Extension sources are installed. The local sources are
     * always in the catalogues, so they never count here.
     */
    private fun hasInstalledSources(): Boolean {
        // Identity reads are guarded per source: an unreadable
        // source counts for nothing instead of crashing the
        // derivation that reads it.
        return mangaSourceManager.getCatalogueSources()
            .any { runCatching { it.id != LocalMangaSource.ID }.getOrDefault(false) } ||
            animeSourceManager.getAll()
                .filterIsInstance<AnimeCatalogueSource>()
                .any { runCatching { it.id != LocalAnimeSource.ID }.getOrDefault(false) }
    }

    /** Installed sources exist that only the language setting keeps out. */
    private fun hasLanguageHiddenSources(): Boolean {
        // Codes compare trimmed and case-insensitively, the
        // same normalization the enabled-sources gate and
        // Unified search apply: a source reporting "en "
        // with English enabled is not language-hidden.
        val enabledLanguages = sourcePreferences.enabledLanguages().get()
            .map { it.trim().lowercase() }
            .toSet()
        val disabledManga = sourcePreferences.disabledMangaSources().get()
        val disabledAnime = sourcePreferences.disabledAnimeSources().get()
        // A source whose language cannot be read is not blamed
        // on the language setting: the diagnosis stays honest
        // and the read never crashes the derivation.
        val mangaHidden = mangaSourceManager.getCatalogueSources().any { source ->
            runCatching {
                source.id != LocalMangaSource.ID &&
                    "${source.id}" !in disabledManga &&
                    source.lang.trim().lowercase() !in enabledLanguages
            }.getOrDefault(false)
        }
        val animeHidden = animeSourceManager.getAll()
            .filterIsInstance<AnimeCatalogueSource>()
            .any { source ->
                runCatching {
                    source.id != LocalAnimeSource.ID &&
                        "${source.id}" !in disabledAnime &&
                        source.lang.trim().lowercase() !in enabledLanguages
                }.getOrDefault(false)
            }
        return mangaHidden || animeHidden
    }

    private data class DerivedSources(
        val sources: List<DiscoverSource>,
        val hasExtensionSources: Boolean,
        val hasEnabledExtensionSources: Boolean,
        val hiddenByTier: Boolean,
        val hiddenByLanguage: Boolean,
        val diagnosisPending: Boolean,
        val extensionFingerprint: String,
        /** The registration pipeline landed; set by the gate combine. */
        val sourcesReady: Boolean = false,
    )

    /**
     * The source-manager catalogues have not landed the latest
     * installed-extension set yet: they rebuild from the
     * extension flows on IO, a beat behind the emission that
     * triggers a re-derivation here, so the catalogue id sets
     * still disagree with the installed ones (Unified search's
     * rule, mirrored).
     */
    private fun catalogueStale(): Boolean {
        // An unreadable identity reads as stale: the diagnosis
        // stays pending instead of guessing a blocker, and the
        // read never crashes the gate that calls it.
        return runCatching {
            // Per-source id reads: an id-throwing source is
            // excluded on both sides instead of wedging the
            // diagnosis as stale forever.
            val mangaCatalogueIds = mangaSourceManager.getCatalogueSources()
                .mapNotNull { runCatching { it.id }.getOrNull() }.toSet() -
                LocalMangaSource.ID
            val mangaExtensionIds = mangaExtensionManager.installedExtensionsFlow.value
                .flatMap { extension -> extension.sources }
                .filterIsInstance<CatalogueSource>()
                .mapNotNull { runCatching { it.id }.getOrNull() }.toSet()
            if (mangaCatalogueIds != mangaExtensionIds) return@runCatching true
            val animeCatalogueIds = animeSourceManager.getAll()
                .filterIsInstance<AnimeCatalogueSource>()
                .mapNotNull { runCatching { it.id }.getOrNull() }.toSet() -
                LocalAnimeSource.ID
            val animeExtensionIds = animeExtensionManager.installedExtensionsFlow.value
                .flatMap { extension -> extension.sources }
                .filterIsInstance<AnimeCatalogueSource>()
                .mapNotNull { runCatching { it.id }.getOrNull() }.toSet()
            animeCatalogueIds != animeExtensionIds
        }.getOrElse { e ->
            if (e is CancellationException) throw e
            logcat(LogPriority.ERROR, e) { "Catalogue staleness check failed" }
            true
        }
    }

    fun refresh() {
        mutableState.update { it.copy(isRefreshing = true) }
        // Refresh keeps what is on screen: covers stay while
        // the reloads run (the pull indicator shows progress)
        // and each section swaps as its answer lands, instead
        // of the whole grid collapsing to skeletons.
        loadTrending(keepContent = true)
        loadSections(keepContent = true)
    }

    fun setTypeFilter(filter: TypeFilter) {
        mutableState.update { it.copy(typeFilter = filter) }
    }

    fun selectGenre(genre: String?) {
        // An explicit genre only opens at the ALL tier;
        // mature/ecchi genres always open.
        if (genre != null &&
            !sourcePreferences.animeNsfwVisible() &&
            AdultPolicy.hasExplicitTag(listOf(genre))
        ) {
            return
        }
        if (state.value.selectedGenre == genre) return
        mutableState.update { it.copy(selectedGenre = genre) }
        loadSections()
    }

    fun clearFilters() {
        mutableState.update { it.copy(selectedGenre = null, typeFilter = TypeFilter.ALL) }
        loadSections()
    }

    fun setTrendingExpanded(expanded: Boolean) {
        mutableState.update { it.copy(trendingExpanded = expanded) }
    }

    /** Brings the next batch of sources into Discover and loads their sections. */
    fun loadMoreSections() {
        val current = state.value
        if (current.shownSourceCount >= current.sources.size) return
        // The expansion intent grows by a batch; the shown count
        // is the intent capped by what exists, so a later shrink
        // and regrow restores this expansion.
        val nextDesiredCount = current.desiredShownCount + SECTION_BATCH_SIZE
        val nextCount = minOf(nextDesiredCount, current.sources.size)
        val newSources = current.sources.subList(current.shownSourceCount, nextCount)
        mutableState.update {
            it.copy(
                shownSourceCount = nextCount,
                desiredShownCount = nextDesiredCount,
                // A rapid double tap or a source-set reconcile
                // landing mid-tap must never append a section
                // twice: duplicate source keys would collide
                // in the grid.
                sections = it.sections + newSources
                    .filter { source -> it.sections.none { section -> section.source.key == source.key } }
                    .map { source -> SourceSection(source = source) },
            )
        }
        val genre = current.selectedGenre
        val fingerprint = extensionFingerprint
        val job = screenModelScope.launchIO {
            supervisorScope {
                newSources.map { source ->
                    async {
                        val loaded = loadSection(source, genre)
                        applyLoadedSection(source, genre, fingerprint, loaded)
                    }
                }.awaitAll()
            }
        }
        loadMoreJobs += job
        job.invokeOnCompletion { loadMoreJobs.remove(job) }
    }

    fun retryTrending() {
        loadTrending()
    }

    fun retrySection(source: DiscoverSource) {
        retryJobs[source.key]?.cancel()
        val genre = state.value.selectedGenre
        val fingerprint = extensionFingerprint
        retryJobs[source.key] = screenModelScope.launchIO {
            // A retry over covers already on screen keeps them
            // (with their inline failure note) until the new
            // answer lands; only an empty section skeletons.
            updateSection(source) { section ->
                if (section.mangaItems.isEmpty() && section.animeItems.isEmpty()) {
                    section.copy(status = SectionStatus.LOADING)
                } else {
                    section
                }
            }
            val loaded = loadSection(source, genre)
            applyLoadedSection(source, genre, fingerprint, loaded)
        }
    }

    private fun loadTrending(keepContent: Boolean = false) {
        trendingJob?.cancel()
        val generation = ++trendingGeneration
        trendingLoadInFlight = true
        trendingJob = screenModelScope.launchIO {
            // A refresh with covers already on screen keeps
            // them: the loading flag (and its skeleton grid)
            // only rises when there is nothing to keep.
            mutableState.update {
                it.copy(
                    isLoadingTrending = !(keepContent && it.trending.isNotEmpty()),
                    trendingError = false,
                )
            }
            val previousRaw = rawTrending
            val fetched = try {
                workMetadataService.getTrending()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            // A refresh that came back empty keeps the covers
            // it was refreshing instead of swapping them for an
            // error row; the error still registers, so a total
            // failure (sections down too) names itself.
            val keptPrevious = keepContent && fetched.isEmpty() && previousRaw.isNotEmpty()
            rawTrending = if (keptPrevious) previousRaw else fetched
            // The tier is read at update time, not before the
            // fetch: a tier lowered mid-fetch must win over this
            // completion, never be overwritten by a stale read.
            val showExplicit = sourcePreferences.animeNsfwVisible()
            val trending = rawTrending.filter {
                showExplicit || !AdultPolicy.hasExplicitTag(it.genres)
            }
            mutableState.update { current ->
                // The selected genre survives a trending refresh:
                // genre chips offer the standard genre set, not
                // whatever trending happens to carry, so the chip
                // the user picked is always still on screen.
                current.copy(
                    isLoadingTrending = false,
                    trending = trending,
                    // Only a raw empty fetch is an error; explicit
                    // works filtered out by tier are not a failure.
                    // A kept-previous refresh registers its failed
                    // fetch here while its covers stay on screen.
                    trendingError = fetched.isEmpty(),
                    // Raw trending arrived but the tier filtered
                    // every title out: the section names the
                    // content setting instead of vanishing.
                    trendingHiddenByTier = rawTrending.isNotEmpty() && trending.isEmpty(),
                )
            }
            if (generation == trendingGeneration) trendingLoadInFlight = false
            finishRefreshIfDone()
        }
    }

    private fun loadSections(keepContent: Boolean = false) {
        sectionsJob?.cancel()
        loadMoreJobs.forEach { it.cancel() }
        loadMoreJobs.clear()
        retryJobs.values.forEach { it.cancel() }
        retryJobs.clear()
        refreshPendingSections.clear()
        val shown = state.value.shownSources
        val genre = state.value.selectedGenre
        if (keepContent) {
            // Refresh: sections keep their loaded covers (and
            // their errors) until each reload lands and swaps
            // in; only a shown source with no section yet
            // starts as a skeleton. The pending keys say when
            // the refresh is actually done.
            refreshPendingSections.addAll(shown.map { it.key })
            mutableState.update { current ->
                current.copy(
                    sections = shown.map { source ->
                        current.sections.firstOrNull { it.source.key == source.key }
                            ?: SourceSection(source = source)
                    },
                )
            }
        } else {
            mutableState.update {
                it.copy(sections = shown.map { source -> SourceSection(source = source) })
            }
        }
        if (shown.isEmpty()) {
            finishRefreshIfDone()
            return
        }
        val fingerprint = extensionFingerprint
        sectionsJob = screenModelScope.launchIO {
            supervisorScope {
                shown.map { source ->
                    async {
                        val loaded = loadSection(source, genre)
                        applyLoadedSection(source, genre, fingerprint, loaded)
                    }
                }.awaitAll()
            }
            finishRefreshIfDone()
        }
    }

    /**
     * Brings the shown sections in line with a changed source
     * set without reloading the world: sections of sources that
     * stayed keep their loaded covers (no skeleton flash), only
     * new or changed sources load, and loads for sources that
     * left Discover stop. A section still loading keeps its
     * in-flight load, which applies by source key when it lands
     * — unless [reloadLoading] says the extension set changed
     * under it: that load was cancelled and its genre options
     * retired, so the section starts over instead of stranding
     * in LOADING or landing a pre-update answer.
     */
    private fun reconcileSections(shown: List<DiscoverSource>, reloadLoading: Boolean = false) {
        val genre = state.value.selectedGenre
        val fingerprint = extensionFingerprint
        val oldByKey = state.value.sections.associateBy { it.source.key }
        val shownKeys = shown.map { it.key }.toSet()
        retryJobs.keys.filter { it !in shownKeys }.forEach { key ->
            retryJobs.remove(key)?.cancel()
        }
        val toLoad = mutableListOf<DiscoverSource>()
        val sections = shown.map { source ->
            val old = oldByKey[source.key]
            if (old != null &&
                old.source == source &&
                !(reloadLoading && old.status == SectionStatus.LOADING)
            ) {
                old
            } else {
                toLoad += source
                SourceSection(source = source)
            }
        }
        mutableState.update { it.copy(sections = sections) }
        if (toLoad.isEmpty()) {
            finishRefreshIfDone()
            return
        }
        toLoad.forEach { source ->
            retryJobs[source.key]?.cancel()
            retryJobs[source.key] = screenModelScope.launchIO {
                val loaded = loadSection(source, genre)
                applyLoadedSection(source, genre, fingerprint, loaded)
            }
        }
    }

    /**
     * Applies a loaded section only while its genre is still the
     * active one and the extension set it loaded against is
     * still installed: a load stamped with a retired fingerprint
     * answered with pre-update genre options and never lands.
     */
    private fun applyLoadedSection(
        source: DiscoverSource,
        genre: String?,
        fingerprint: String,
        loaded: SourceSection,
    ) {
        // The load finished either way: a dropped answer
        // (genre moved on, extension set retired) still ends
        // its refresh-pending entry, or the pull indicator
        // would spin on a load nobody is waiting for.
        refreshPendingSections.remove(source.key)
        if (state.value.selectedGenre != genre) {
            finishRefreshIfDone()
            return
        }
        if (extensionFingerprint != fingerprint) {
            finishRefreshIfDone()
            return
        }
        // The tier in force when the answer lands wins: a
        // tier lowered mid-load must not let explicit items
        // the load fetched at ALL reach the row.
        val visibleLoaded = explicitFiltered(loaded)
        updateSection(source) { current ->
            // A failed refresh keeps the covers it was
            // refreshing and flags the failure inline, like
            // trending keeps its grid; only a section with
            // nothing on screen becomes the plain error row.
            if (visibleLoaded.status == SectionStatus.ERROR &&
                (current.mangaItems.isNotEmpty() || current.animeItems.isNotEmpty())
            ) {
                current.copy(refreshFailed = true)
            } else {
                visibleLoaded
            }
        }
        finishRefreshIfDone()
    }

    /** [section] with explicit items dropped below ALL. */
    private fun explicitFiltered(section: SourceSection): SourceSection {
        if (sourcePreferences.animeNsfwVisible()) return section
        val mangaItems = section.mangaItems.filter {
            !AdultPolicy.hasExplicitTag(it.genre)
        }
        val animeItems = section.animeItems.filter {
            !AdultPolicy.hasExplicitTag(it.genre)
        }
        return section.copy(
            mangaItems = mangaItems,
            animeItems = animeItems,
            status = if (
                section.status == SectionStatus.RESULTS &&
                mangaItems.isEmpty() &&
                animeItems.isEmpty()
            ) {
                SectionStatus.EMPTY
            } else {
                section.status
            },
        )
    }

    private fun finishRefreshIfDone() {
        mutableState.update { current ->
            val done = !trendingLoadInFlight &&
                refreshPendingSections.isEmpty() &&
                current.sections.none { it.status == SectionStatus.LOADING }
            if (done) current.copy(isRefreshing = false) else current
        }
    }

    private suspend fun loadSection(source: DiscoverSource, genre: String?): SourceSection {
        val section = sectionLoadSemaphore.withPermit {
            withTimeoutOrNull(SECTION_TIMEOUT_MS) {
                try {
                    if (source.isAnime) {
                        loadAnimeSection(source, genre)
                    } else {
                        loadMangaSection(source, genre)
                    }
                } catch (e: CancellationException) {
                    // A cancelled load is not a failed source: it
                    // must never land as a transient ERROR section.
                    throw e
                } catch (e: Throwable) {
                    // Source code can throw Errors too: any failure
                    // settles this section as ERROR, never a crash.
                    logcat(LogPriority.ERROR, e) { "Discover section load failed for source ${source.id}" }
                    null
                }
            }
        }
        return section ?: SourceSection(source = source, status = SectionStatus.ERROR)
    }

    private suspend fun loadMangaSection(source: DiscoverSource, genre: String?): SourceSection {
        val catalogue = mangaSourceManager.get(source.id) as? CatalogueSource
            ?: return SourceSection(source = source, status = SectionStatus.ERROR)
        // Genre matching reads the network entries' own tags,
        // and conversion to local entries is capped: a source
        // page can carry a hundred entries, but the row shows
        // SECTION_ROW_SIZE — converting the whole page wasted
        // database writes and section-timeout budget on covers
        // nobody sees. Duplicates die by url before conversion
        // (the local id derives from it), with headroom above
        // the row size for entries conversion drops.
        val networkEntries = if (genre != null &&
            VerseGenres.offersGenre(mangaGenreOptions(source, catalogue), genre)
        ) {
            catalogue.getSearchManga(1, "", mangaFiltersWithGenre(catalogue, genre)).mangas
        } else {
            val popular = catalogue.getPopularManga(1).mangas
            if (genre == null) {
                popular
            } else {
                // No genre filter speaks this genre: keep the popular
                // titles whose own tags do, checking a second page
                // before calling the section empty for the genre.
                val matched = popular.filter { VerseGenres.matchesAny(it.genres, genre) }
                if (matched.isNotEmpty()) {
                    matched
                } else {
                    val secondPage = try {
                        catalogue.getPopularManga(2).mangas
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        emptyList()
                    }
                    secondPage.filter { VerseGenres.matchesAny(it.genres, genre) }
                }
            }
        }
        // Explicit items hide below ALL before conversion, so
        // they never occupy row slots; mature/ecchi/18+ and
        // untagged items stay.
        val showExplicit = sourcePreferences.animeNsfwVisible()
        val entries = networkEntries
            .filter { showExplicit || !AdultPolicy.hasExplicitTag(it.genres) }
            .distinctBy { it.url }
            .take(SECTION_CONVERT_LIMIT)
            .toLocalManga(source.id)
        // A source returning the same entry twice must not
        // produce duplicate lazy keys in the cover row: the
        // first occurrence wins, here at derivation.
        val shown = entries.distinctBy { it.id }.take(SECTION_ROW_SIZE)
        return SourceSection(
            source = source,
            status = if (shown.isEmpty()) SectionStatus.EMPTY else SectionStatus.RESULTS,
            mangaItems = shown,
            contentType = VerseWorkClassifier.dominantContentType(
                shown.map { VerseWorkClassifier.classifyManga(it.genre, source.lang) },
            ),
        )
    }

    private suspend fun loadAnimeSection(source: DiscoverSource, genre: String?): SourceSection {
        val catalogue = animeSourceManager.get(source.id) as? AnimeCatalogueSource
            ?: return SourceSection(source = source, status = SectionStatus.ERROR)
        // Same pre-conversion genre filter and conversion cap
        // as the manga section: only covers the row can show
        // are written to the local database.
        val networkEntries = if (genre != null &&
            VerseGenres.offersGenre(animeGenreOptions(source, catalogue), genre)
        ) {
            catalogue.getSearchAnime(1, "", animeFiltersWithGenre(catalogue, genre)).animes
        } else {
            val popular = catalogue.getPopularAnime(1).animes
            if (genre == null) {
                popular
            } else {
                val matched = popular.filter { VerseGenres.matchesAny(it.getGenres(), genre) }
                if (matched.isNotEmpty()) {
                    matched
                } else {
                    val secondPage = try {
                        catalogue.getPopularAnime(2).animes
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        emptyList()
                    }
                    secondPage.filter { VerseGenres.matchesAny(it.getGenres(), genre) }
                }
            }
        }
        val showExplicit = sourcePreferences.animeNsfwVisible()
        val entries = networkEntries
            .filter { showExplicit || !AdultPolicy.hasExplicitTag(it.getGenres()) }
            .distinctBy { it.url }
            .take(SECTION_CONVERT_LIMIT)
            .toLocalAnime(source.id)
        val shown = entries.distinctBy { it.id }.take(SECTION_ROW_SIZE)
        return SourceSection(
            source = source,
            status = if (shown.isEmpty()) SectionStatus.EMPTY else SectionStatus.RESULTS,
            animeItems = shown,
            contentType = WorkType.ANIME,
        )
    }

    // One malformed entry (or one failed database write) drops
    // that entry alone: it must not error the whole section
    // and hide every cover the source did return.
    private suspend fun List<eu.kanade.tachiyomi.source.model.SManga>.toLocalManga(
        sourceId: Long,
    ): List<Manga> = coroutineScope {
        map { entry ->
            async {
                runCatching { networkToLocalManga.await(entry.toDomainManga(sourceId)) }
                    .getOrElse { e ->
                        if (e is CancellationException) throw e
                        logcat(LogPriority.ERROR, e) { "Discover entry conversion failed" }
                        null
                    }
            }
        }.awaitAll().filterNotNull()
    }

    private suspend fun List<eu.kanade.tachiyomi.animesource.model.SAnime>.toLocalAnime(
        sourceId: Long,
    ): List<Anime> = coroutineScope {
        map { entry ->
            async {
                runCatching { networkToLocalAnime.await(entry.toDomainAnime(sourceId)) }
                    .getOrElse { e ->
                        if (e is CancellationException) throw e
                        logcat(LogPriority.ERROR, e) { "Discover entry conversion failed" }
                        null
                    }
            }
        }.awaitAll().filterNotNull()
    }

    private fun updateSection(source: DiscoverSource, transform: (SourceSection) -> SourceSection) {
        mutableState.update { current ->
            current.copy(
                sections = current.sections.map { section ->
                    if (section.source.key == source.key) transform(section) else section
                },
            )
        }
    }

    private fun interleave(
        manga: List<DiscoverSource>,
        anime: List<DiscoverSource>,
    ): List<DiscoverSource> {
        val result = mutableListOf<DiscoverSource>()
        val maxSize = maxOf(manga.size, anime.size)
        for (i in 0 until maxSize) {
            manga.getOrNull(i)?.let { result += it }
            anime.getOrNull(i)?.let { result += it }
        }
        return result
    }

    private fun mangaGenreOptions(source: DiscoverSource, catalogue: CatalogueSource): List<String> {
        // A load that started before an extension update can
        // finish computing options after the cache was cleared;
        // its options describe the old extension, so they are
        // handed to that (stamp-dropped) load but never left in
        // the cache for the next one.
        val fingerprint = extensionFingerprint
        val options = genreOptionsCache.computeIfAbsent(source.key) {
            // Every filter's settable options, flattened:
            // the Discover gate asks whether ANY filter
            // offers the genre — the same any-filter test
            // target selection uses — so a genre living on
            // a second filter ("Tags" beside "Genres")
            // takes the filter path instead of falling to
            // popular-tag matching behind a false "no
            // genre in source" row.
            catalogue.getFilterList().flatMap { filter ->
                mangaFilterShape(filter).optionNames
            }
        }
        if (extensionFingerprint != fingerprint) {
            genreOptionsCache.remove(source.key, options)
        }
        return options
    }

    private fun animeGenreOptions(
        source: DiscoverSource,
        catalogue: AnimeCatalogueSource,
    ): List<String> {
        // Same pre-update guard as the manga options: options
        // computed against a retired extension set never stay
        // cached for the next load.
        val fingerprint = extensionFingerprint
        val options = genreOptionsCache.computeIfAbsent(source.key) {
            // Same any-filter flattening as manga.
            catalogue.getFilterList().flatMap { filter ->
                animeFilterShape(filter).optionNames
            }
        }
        if (extensionFingerprint != fingerprint) {
            genreOptionsCache.remove(source.key, options)
        }
        return options
    }

    /** A manga filter reduced to the shared genre shape: name + settable options. */
    private fun mangaFilterShape(filter: Filter<*>): VerseGenres.GenreFilterShape {
        return VerseGenres.GenreFilterShape(
            name = filter.name,
            optionNames = when (filter) {
                // Only settable children are genre options: a
                // header or text child named like a genre can
                // never be switched on.
                is Filter.Group<*> -> filter.state.mapNotNull { child ->
                    when (child) {
                        is Filter.TriState -> child.name
                        is Filter.CheckBox -> child.name
                        else -> null
                    }
                }

                is Filter.Select<*> -> filter.values.map { it.toString() }

                else -> emptyList()
            },
        )
    }

    /** An anime filter reduced to the shared genre shape: name + settable options. */
    private fun animeFilterShape(filter: AnimeFilter<*>): VerseGenres.GenreFilterShape {
        return VerseGenres.GenreFilterShape(
            name = filter.name,
            optionNames = when (filter) {
                is AnimeFilter.Group<*> -> filter.state.mapNotNull { child ->
                    when (child) {
                        is AnimeFilter.TriState -> child.name
                        is AnimeFilter.CheckBox -> child.name
                        else -> null
                    }
                }

                is AnimeFilter.Select<*> -> filter.values.map { it.toString() }

                else -> emptyList()
            },
        )
    }

    private fun mangaFiltersWithGenre(source: CatalogueSource, genre: String): FilterList {
        val filters = source.getFilterList()
        // The filter that actually offers this genre gets it set —
        // the genre-named filter when there is one, otherwise any
        // filter offering the genre. Setting only genre-named
        // filters would leave the search unfiltered while the UI
        // presents it as genre results. Target choice, matched
        // option and the genre-speaking qualification all come
        // from the one shared implementation in VerseGenres.
        val shapes = filters.map { mangaFilterShape(it) }
        val targetIndex = VerseGenres.genreTargetIndex(shapes, genre)
        when (val target = filters.getOrNull(targetIndex)) {
            is Filter.Group<*> -> {
                // The searched genre on, its genre-speaking
                // siblings off; non-genre children (a
                // "Completed" status default) and TriState
                // exclusions keep their state — the same
                // enforcement the catalogue chip tap and
                // Unified search apply.
                val primaryOrNamed =
                    VerseGenres.isPrimaryOrNamedGenreFilter(targetIndex, shapes)
                val settable = target.state.mapNotNull { child ->
                    when (child) {
                        is Filter.TriState -> child
                        is Filter.CheckBox -> child
                        else -> null
                    }
                }
                val matched = settable.getOrNull(
                    VerseGenres.matchedOptionIndex(settable.map { it.name }, genre),
                )
                target.state.forEach { child ->
                    when (child) {
                        is Filter.TriState -> {
                            if (child === matched) {
                                child.state = Filter.TriState.STATE_INCLUDE
                            } else if (
                                child.state == Filter.TriState.STATE_INCLUDE &&
                                VerseGenres.isGenreSpeakingOption(child.name, primaryOrNamed)
                            ) {
                                child.state = Filter.TriState.STATE_IGNORE
                            }
                        }

                        is Filter.CheckBox -> {
                            if (child === matched) {
                                child.state = true
                            } else if (
                                child.state &&
                                VerseGenres.isGenreSpeakingOption(child.name, primaryOrNamed)
                            ) {
                                child.state = false
                            }
                        }

                        else -> Unit
                    }
                }
            }

            is Filter.Select<*> -> {
                val index = VerseGenres.matchedOptionIndex(
                    target.values.map { it.toString() },
                    genre,
                )
                if (index >= 0) target.state = index
            }

            else -> Unit
        }
        return filters
    }

    private fun animeFiltersWithGenre(source: AnimeCatalogueSource, genre: String): AnimeFilterList {
        val filters = source.getFilterList()
        // Same rule as manga: set the genre on the filter that
        // offers it, genre-named first, never leave the search
        // unfiltered behind a genre label.
        val shapes = filters.map { animeFilterShape(it) }
        val targetIndex = VerseGenres.genreTargetIndex(shapes, genre)
        when (val target = filters.getOrNull(targetIndex)) {
            is AnimeFilter.Group<*> -> {
                // Same genre-sibling rule as manga.
                val primaryOrNamed =
                    VerseGenres.isPrimaryOrNamedGenreFilter(targetIndex, shapes)
                val settable = target.state.mapNotNull { child ->
                    when (child) {
                        is AnimeFilter.TriState -> child
                        is AnimeFilter.CheckBox -> child
                        else -> null
                    }
                }
                val matched = settable.getOrNull(
                    VerseGenres.matchedOptionIndex(settable.map { it.name }, genre),
                )
                target.state.forEach { child ->
                    when (child) {
                        is AnimeFilter.TriState -> {
                            if (child === matched) {
                                child.state = AnimeFilter.TriState.STATE_INCLUDE
                            } else if (
                                child.state == AnimeFilter.TriState.STATE_INCLUDE &&
                                VerseGenres.isGenreSpeakingOption(child.name, primaryOrNamed)
                            ) {
                                child.state = AnimeFilter.TriState.STATE_IGNORE
                            }
                        }

                        is AnimeFilter.CheckBox -> {
                            if (child === matched) {
                                child.state = true
                            } else if (
                                child.state &&
                                VerseGenres.isGenreSpeakingOption(child.name, primaryOrNamed)
                            ) {
                                child.state = false
                            }
                        }

                        else -> Unit
                    }
                }
            }

            is AnimeFilter.Select<*> -> {
                val index = VerseGenres.matchedOptionIndex(
                    target.values.map { it.toString() },
                    genre,
                )
                if (index >= 0) target.state = index
            }

            else -> Unit
        }
        return filters
    }

    @Immutable
    data class State(
        val isLoadingTrending: Boolean = true,
        val isRefreshing: Boolean = false,
        val trendingError: Boolean = false,
        /**
         * Trending fetched fine but the content setting
         * filtered every title out (all-adult trending below
         * ALL): the section says so instead of silently
         * disappearing. Distinct from a chip-filtered grid
         * (trending non-empty, filtered empty) and from a
         * failed fetch ([trendingError]).
         */
        val trendingHiddenByTier: Boolean = false,
        val trending: List<TrendingWork> = emptyList(),
        val trendingExpanded: Boolean = false,
        val sourcesLoaded: Boolean = false,
        /** Extension sources are installed; the locals never count. */
        val hasInstalledSources: Boolean = false,
        /** An extension source can browse right now; locals never count. */
        val hasExtensionSources: Boolean = false,
        /** An extension source is enabled, browsable or not. */
        val hasEnabledExtensionSources: Boolean = false,
        /** Every enabled extension source is known-hidden by the content setting. */
        val hiddenByTier: Boolean = false,
        /** Every installed extension source is hidden by the language setting. */
        val hiddenByLanguage: Boolean = false,
        /**
         * Enabled extension sources cannot browse yet and no
         * blocker is known (warnings still landing): the banner
         * waits instead of guessing.
         */
        val sourcesDiagnosisPending: Boolean = false,
        val sources: List<DiscoverSource> = emptyList(),
        /** Sources on screen: [desiredShownCount] capped by what exists. */
        val shownSourceCount: Int = 0,
        /**
         * The user's expansion intent ("More sources" taps), kept
         * apart from the shown count so a source-set shrink caps
         * the display without forgetting the expansion and a
         * regrow restores it.
         */
        val desiredShownCount: Int = 0,
        val sections: List<SourceSection> = emptyList(),
        val typeFilter: TypeFilter = TypeFilter.ALL,
        val selectedGenre: String? = null,
    ) {
        /** Sources whose sections are on screen; the rest wait behind "More sources". */
        val shownSources: List<DiscoverSource>
            get() = sources.take(shownSourceCount)

        val hasMoreSources: Boolean
            get() = shownSourceCount < sources.size

        /** Enabled sources exist and can load sections. */
        val hasSources: Boolean
            get() = sources.isNotEmpty()

        /**
         * Extension sources are installed and on, but the content
         * setting hides every one of them. The banner names the
         * setting and offers to change it instead of looping the
         * user through a Sources room that hides them too.
         */
        val sourcesHiddenByTier: Boolean
            get() = sourcesLoaded && !hasExtensionSources && hiddenByTier

        /** Extension sources are installed, but the language setting hides every one. */
        val sourcesHiddenByLanguage: Boolean
            get() = sourcesLoaded && !hasExtensionSources && hiddenByLanguage

        /** Extension sources are installed but every one is turned off. */
        val sourcesTurnedOff: Boolean
            get() = sourcesLoaded &&
                hasInstalledSources &&
                !hasEnabledExtensionSources &&
                !hiddenByLanguage

        /**
         * The add-sources banner is on screen: sources are
         * derived, no extension source can browse, and the
         * diagnosis is not pending. One definition drives the
         * banner, the top-bar gold and every neutral action
         * under it, so gold ownership cannot drift between
         * copies of the condition.
         */
        val bannerShown: Boolean
            get() = sourcesLoaded && !hasExtensionSources && !sourcesDiagnosisPending

        /**
         * Nothing loaded and nothing on screen explains why:
         * the dead-end recovery block owns the state (the
         * banner and the offline banner own theirs, so it
         * never adds a second gold primary beside them).
         */
        val deadEndShown: Boolean
            get() = !isLoading &&
                !everythingFailed &&
                !bannerShown &&
                visibleTrending.isEmpty() &&
                visibleSections.isEmpty()

        /**
         * Genre chips offer the standard AniList genre set, not
         * only the genres trending happens to carry today.
         */
        val genres: List<String>
            get() = VerseGenres.canonical

        val filteredTrending: List<TrendingWork>
            get() = trending
                .filter { typeFilter.matches(it.type) }
                .filter { work ->
                    selectedGenre == null ||
                        work.genres.any { VerseGenres.matches(it, selectedGenre) }
                }

        val visibleTrending: List<TrendingWork>
            get() = filteredTrending.take(
                if (trendingExpanded) MAX_TRENDING else TRENDING_PREVIEW_COUNT,
            )

        val hasHiddenTrending: Boolean
            get() = filteredTrending.size > TRENDING_PREVIEW_COUNT

        /**
         * Sections the chips let through. RESULTS sections are
         * narrowed by the type chip through their content. A manga
         * section's type is only known once its entries classify,
         * so its LOADING, ERROR and EMPTY states always stay
         * visible: a failure or a genre-empty row must never be
         * hidden by a language-proxy guess, so "no titles for
         * this genre here" holds under type + genre together and
         * a broken source never silently vanishes. An anime
         * section's type is a fact from the start, so it follows
         * the type chip in every state instead of showing its
         * skeleton or failure under another type's chip and
         * vanishing when results land.
         */
        val visibleSections: List<SourceSection>
            get() = sections.filter { section ->
                when (section.status) {
                    SectionStatus.RESULTS -> section.matchesType(typeFilter) &&
                        (
                            section.source.isAnime ||
                                section.visibleMangaItems(typeFilter).isNotEmpty()
                            )

                    SectionStatus.LOADING, SectionStatus.ERROR, SectionStatus.EMPTY ->
                        !section.source.isAnime || typeFilter.matches(WorkType.ANIME)
                }
            }

        val hasVisibleResults: Boolean
            get() = visibleTrending.isNotEmpty() ||
                visibleSections.any { it.status == SectionStatus.RESULTS }

        val hasSectionError: Boolean
            get() = sections.any { it.status == SectionStatus.ERROR }

        /** Every load failed: trending and all shown sections. */
        val everythingFailed: Boolean
            get() = trendingError &&
                sections.isNotEmpty() &&
                sections.all { it.status == SectionStatus.ERROR }

        val isLoading: Boolean
            get() = isLoadingTrending ||
                !sourcesLoaded ||
                sections.any { it.status == SectionStatus.LOADING }

        val hasActiveFilters: Boolean
            get() = selectedGenre != null || typeFilter != TypeFilter.ALL
    }

    private companion object {
        const val MAX_CONCURRENT_SECTION_LOADS = 4
        const val SECTION_BATCH_SIZE = 6
        const val MAX_TRENDING = 30
        const val TRENDING_PREVIEW_COUNT = 9
        const val SECTION_ROW_SIZE = 15

        /** Network entries converted per section: row size plus drop headroom. */
        const val SECTION_CONVERT_LIMIT = SECTION_ROW_SIZE * 2
        const val SECTION_TIMEOUT_MS = 10_000L
    }
}
