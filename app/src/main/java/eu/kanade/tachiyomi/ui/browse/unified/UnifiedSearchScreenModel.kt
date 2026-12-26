package eu.kanade.tachiyomi.ui.browse.unified

import androidx.compose.runtime.Immutable
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.domain.entries.anime.model.toDomainAnime
import eu.kanade.domain.entries.manga.model.toDomainManga
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.animesource.AnimeCatalogueSource
import eu.kanade.tachiyomi.animesource.model.AnimeFilter
import eu.kanade.tachiyomi.animesource.model.AnimeFilterList
import eu.kanade.tachiyomi.data.backend.VerseTranslator
import eu.kanade.tachiyomi.data.metadata.WorkMetadataService
import eu.kanade.tachiyomi.extension.anime.AnimeExtensionManager
import eu.kanade.tachiyomi.extension.manga.MangaExtensionManager
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.ui.browse.verse.VerseGenres
import eu.kanade.tachiyomi.ui.browse.verse.VerseWorkClassifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import logcat.LogPriority
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.entries.anime.interactor.NetworkToLocalAnime
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.entries.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.source.anime.service.AnimeSourceManager
import tachiyomi.domain.source.manga.service.MangaSourceManager
import tachiyomi.domain.work.AdultPolicy
import tachiyomi.domain.work.model.SectionStatus
import tachiyomi.domain.work.model.TrendingWork
import tachiyomi.domain.work.model.UnifiedSearchRules
import tachiyomi.domain.work.model.UnifiedSearchSection
import tachiyomi.domain.work.model.WorkType
import tachiyomi.source.local.entries.anime.LocalAnimeSource
import tachiyomi.source.local.entries.manga.LocalMangaSource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * Unified cross-source search (phase 7): every installed anime and
 * manga catalogue source is searched concurrently and results stream
 * in per source section. Only installed sources appear. Per-source
 * timeouts keep a dead source from hanging the screen.
 *
 * Sections are ordered results first, then loading, then failures;
 * empty sections collapse into one summary line. Language chips come
 * from the languages the installed sources actually speak. When the
 * screen arrives from a related work and exactly one visible exact
 * match exists, [State.pendingAutoOpen] asks the UI to announce the
 * opening so the user can cancel it.
 *
 * Arrival precedence: an initial genre wins over an initial text
 * query — with both set, the genre search opens and the text query
 * is ignored (the catalogue screens follow the same rule).
 */
class UnifiedSearchScreenModel(
    initialQuery: String = "",
    initialGenre: String? = null,
    private val highlightTitles: List<String> = emptyList(),
    private val autoOpenSingleExact: Boolean = false,
    private val sourcePreferences: SourcePreferences = Injekt.get(),
    private val mangaSourceManager: MangaSourceManager = Injekt.get(),
    private val animeSourceManager: AnimeSourceManager = Injekt.get(),
    private val mangaExtensionManager: MangaExtensionManager = Injekt.get(),
    private val animeExtensionManager: AnimeExtensionManager = Injekt.get(),
    private val networkToLocalManga: NetworkToLocalManga = Injekt.get(),
    private val networkToLocalAnime: NetworkToLocalAnime = Injekt.get(),
    private val workMetadataService: WorkMetadataService = Injekt.get(),
) : StateScreenModel<UnifiedSearchScreenModel.State>(
    State(
        // Genre wins over text on arrival: with an initial genre
        // the genre search opens and the text query is ignored.
        query = if (initialGenre.isNullOrBlank()) initialQuery else "",
        // An explicit genre (hentai/pornographic) only opens
        // at the ALL tier; mature/ecchi genres always open.
        activeGenre = initialGenre?.let { VerseGenres.canonicalize(it) }
            ?.takeIf {
                it.isNotBlank() &&
                    (
                        sourcePreferences.animeNsfwVisible() ||
                            !AdultPolicy.hasExplicitTag(listOf(it))
                        )
            },
        languageCode = sourcePreferences.unifiedSearchLanguageCode().get()
            .trim().ifBlank { null },
    ),
) {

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

    private var searchJob: Job? = null
    private val retryJobs = mutableMapOf<String, Job>()
    private var lastSources: List<SearchSource> = emptyList()

    // Unfiltered prompt trending, retained for tier re-filtering.
    // Declared before init: the init-launched tier collector reads
    // it, and a synchronous first emission must never see it
    // uninitialized.
    private var rawPromptTrending: List<tachiyomi.domain.work.model.TrendingWork> = emptyList()

    // Last ALL-tier value the tier collector acted on, so its
    // first emission is a no-op re-filter and only a real raise
    // to ALL re-runs a searched screen to restore explicit
    // items dropped below ALL.
    private var lastShowExplicit: Boolean = sourcePreferences.animeNsfwVisible()

    init {
        // Construction-time derivation is total: a catalogue read
        // failure degrades to the pending diagnosis (the live
        // collectors below re-derive on the next emission)
        // instead of crashing ScreenModel construction.
        try {
            val snapshot = catalogueSnapshot()
            val sources = collectSources(snapshot)
            lastSources = sources
            val diagnosis = diagnoseSources(sources, snapshot)
            mutableState.update {
                it.copy(
                    hasSources = sources.isNotEmpty(),
                    hasInstalledSources = hasInstalledSources(snapshot),
                    sourcesHiddenByTier = diagnosis.sourcesHiddenByTier,
                    sourcesHiddenByLanguage = diagnosis.sourcesHiddenByLanguage,
                    tierHiddenBehindLocals = diagnosis.tierHiddenBehindLocals,
                    languageHiddenBehindLocals = diagnosis.languageHiddenBehindLocals,
                    turnedOffBehindLocals = diagnosis.turnedOffBehindLocals,
                    sourcesDiagnosisPending = diagnosis.diagnosisPending,
                    availableLanguages = availableLanguagesOf(sources),
                )
            }
            resetStaleLanguageFilter(sources)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Initial source derivation failed" }
            mutableState.update { it.copy(sourcesDiagnosisPending = true) }
        }
        // Tier changes re-filter immediately. Owner policy:
        // only literal hentai/pornographic works hide below
        // ALL; mature/ecchi/18+/adult-tag/unknown stay. The
        // full filtered trending list is kept: the type chip
        // narrows it for display, and truncating first would
        // starve a chip whose works sit past the cut.
        screenModelScope.launch {
            try {
                sourcePreferences.animeNsfwVisibleChanges().collect { showExplicit ->
                    val previous = lastShowExplicit
                    lastShowExplicit = showExplicit
                    if (!showExplicit &&
                        (
                            state.value.activeGenre?.let {
                                AdultPolicy.hasExplicitTag(listOf(it))
                            } == true ||
                                state.value.searchedGenre?.let {
                                    AdultPolicy.hasExplicitTag(listOf(it))
                                } == true
                            )
                    ) {
                        // The explicit genre search itself closes
                        // below ALL, back to the prompt.
                        searchJob?.cancel()
                        retryJobs.values.forEach { it.cancel() }
                        retryJobs.clear()
                        clearResults()
                    }
                    mutableState.update { state ->
                        var next = state.copy(
                            promptTrending = rawPromptTrending.filter { work ->
                                showExplicit || !AdultPolicy.hasExplicitTag(work.genres)
                            },
                        )
                        if (!showExplicit) {
                            next = next.copy(
                                sections = next.sections.map { section ->
                                    val items = section.items.filter { item ->
                                        !AdultPolicy.hasExplicitTag(item.genres)
                                    }
                                    section.copy(
                                        items = items,
                                        status = if (
                                            section.status == SectionStatus.RESULTS &&
                                            items.isEmpty()
                                        ) {
                                            SectionStatus.EMPTY
                                        } else {
                                            section.status
                                        },
                                    )
                                },
                                pendingAutoOpen = next.pendingAutoOpen?.takeIf { item ->
                                    !AdultPolicy.hasExplicitTag(item.genres)
                                },
                            )
                        }
                        next
                    }
                    // Raising to ALL restores explicit items the
                    // publish-time filter dropped: re-run the
                    // same question (the searched key clears so
                    // the dedupe lets it run).
                    if (showExplicit && !previous && state.value.hasSearched) {
                        mutableState.update { it.copy(searchedKey = "") }
                        search(preserveAutoOpenCancellation = true)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Prompt trending tier collector failed" }
            }
        }
        // Source visibility stays live for the screen's whole
        // life: a tier change, a warning landing, a language or
        // on/off change, or a source installed while this screen
        // sits in the back stack re-derives the source list at
        // once — hidden sections leave immediately (fail closed)
        // and a searched screen re-runs its search.
        screenModelScope.launch {
            combine(
                sourcePreferences.mangaContentTierChanges(),
                mangaExtensionManager.installedExtensionsFlow,
                animeExtensionManager.installedExtensionsFlow,
                // The diagnosis gate reads manager readiness, so
                // the ready flip itself must re-derive it: a
                // warning that landed during the first load only
                // becomes a tier diagnosis once both managers
                // report initialized.
                mangaExtensionManager.isInitialized,
                animeExtensionManager.isInitialized,
            ) { _, _, _, _, _ -> Unit }.collect { onSourceVisibilityChanged() }
        }
        screenModelScope.launch {
            combine(
                sourcePreferences.enabledLanguages().changes(),
                sourcePreferences.disabledMangaSources().changes(),
                sourcePreferences.disabledAnimeSources().changes(),
            ) { _, _, _ -> Unit }.collect { onSourceVisibilityChanged() }
        }
        // The source-manager catalogues rebuild from the
        // extension flows on IO, a beat after the emission that
        // triggers the re-derivation above: collecting the
        // catalogues (and their ready flips) makes the landing
        // itself re-derive, so the visible list and the
        // diagnosis never sit on a stale catalogue waiting for
        // an unrelated change to rescue them.
        screenModelScope.launch {
            combine(
                mangaSourceManager.catalogueSources,
                animeSourceManager.sources,
                mangaSourceManager.isInitialized,
                animeSourceManager.isInitialized,
            ) { _, _, _, _ -> Unit }.collect { onSourceVisibilityChanged() }
        }
        loadPromptTrending()
        if (state.value.query.isNotBlank() || state.value.activeGenre != null) {
            search()
        }
    }

    /**
     * Why extension sources cannot search, derived in one place
     * so the empty state, the locals banner and the pending
     * skeletons can never disagree. The content setting is
     * blamed only when it is known to hide every pre-tier
     * extension source — each warning actually landed and is
     * not permitted at the current tier — and both extension
     * managers finished their first load. Until the managers
     * are ready and the source catalogues have landed the
     * latest extension set, the diagnosis is pending:
     * fail-closed filtering may be holding safe sources, and
     * naming a guessed blocker would flash a wrong
     * explanation on cold start (Discover's gate, mirrored).
     * Every input reads the installed extensions directly,
     * never the catalogues alone: the catalogues rebuild a
     * beat after each extension emission, and a diagnosis
     * read from that stale beat would guess "no sources"
     * while the landing is still in flight.
     */
    // Field order follows the diagnosis precedence (tier,
    // then language, then turned off) used by every reader.
    private data class SourceDiagnosis(
        val sourcesHiddenByTier: Boolean,
        val sourcesHiddenByLanguage: Boolean,
        val tierHiddenBehindLocals: Boolean,
        val languageHiddenBehindLocals: Boolean,
        val turnedOffBehindLocals: Boolean,
        val diagnosisPending: Boolean,
    )

    private fun diagnoseSources(
        visible: List<SearchSource>,
        snapshot: CatalogueSnapshot,
    ): SourceDiagnosis {
        val hasVisibleExtension = visible.any { !it.isLocal }
        val hasPreTier = hasPreTierExtensionSource(snapshot)
        // Owner policy: an NSFW-declared or unknown-warning
        // source is never hidden by the tier — only explicit
        // items filter per item below ALL — so the tier can
        // no longer be why no source can search.
        val tierFires = false
        // No extension source can search and the tier is not
        // known to be the cause: either an extension manager
        // is still on its first load, or the source catalogues
        // have not landed the latest extension set yet, so no
        // blocker is named. The wait is bounded — it resolves
        // once the managers report initialized and the
        // catalogues match the installed extensions, both
        // flips driven by the registration pipeline itself —
        // so a registration change can never hang it.
        val diagnosisPending = !hasVisibleExtension &&
            !tierFires &&
            (!extensionsReady() || catalogueStale(snapshot))
        // Behind-locals diagnoses for the other two blockers,
        // mirroring Discover's precedence (tier, then
        // language, then turned off): extension sources are
        // installed but none can search, while the locals can.
        // Language is blamed when an installed, switched-on
        // source is kept out by its language alone; turned
        // off is what remains when every installed extension
        // source is switched off. Both wait out a pending
        // diagnosis instead of guessing.
        val hasInstalledExtension = snapshot.installedMangaSources.isNotEmpty() ||
            snapshot.installedAnimeSources.isNotEmpty()
        val languageHiddenBehindLocals = visible.isNotEmpty() &&
            !hasVisibleExtension &&
            !tierFires &&
            !diagnosisPending &&
            !hasPreTier &&
            hasLanguageHiddenExtensionSource(snapshot)
        val turnedOffBehindLocals = visible.isNotEmpty() &&
            !hasVisibleExtension &&
            !tierFires &&
            !diagnosisPending &&
            hasInstalledExtension &&
            !hasPreTier &&
            !languageHiddenBehindLocals
        return SourceDiagnosis(
            sourcesHiddenByTier = tierFires && visible.isEmpty(),
            sourcesHiddenByLanguage = visible.isEmpty() &&
                !tierFires &&
                !diagnosisPending &&
                hasLanguageHiddenExtensionSource(snapshot),
            // Only the local sources can search while the
            // content setting hides every extension source: the
            // locals always enter the visible set, so keying
            // the tier diagnosis on "some source is visible"
            // would let local results mask it. The UI surfaces
            // the tier guidance alongside the local results
            // instead; searching locals stays allowed.
            tierHiddenBehindLocals = tierFires && visible.isNotEmpty(),
            languageHiddenBehindLocals = languageHiddenBehindLocals,
            turnedOffBehindLocals = turnedOffBehindLocals,
            diagnosisPending = diagnosisPending,
        )
    }

    /* Both extension managers finished loading installed extensions. */
    private fun extensionsReady(): Boolean {
        return mangaExtensionManager.isInitialized.value &&
            animeExtensionManager.isInitialized.value
    }

    /*
     * An extension source is installed, on, and speaks an enabled
     * language, so only the content setting can be keeping it
     * out. Locals never count: they are not extensions, so
     * keying on them would blame a setting for a user who
     * simply has no extensions.
     */

    /**
     * The enabled language codes, trimmed and lowercased once:
     * every language gate compares trimmed codes, so a source
     * reporting a padded or upper-case code ("en ", " EN")
     * passes the same gate its chip renders under instead of
     * vanishing before the trim that renders it.
     */
    private fun enabledLanguageKeys(): Set<String> {
        return sourcePreferences.enabledLanguages().get()
            .map { it.trim().lowercase() }
            .toSet()
    }

    /**
     * An extension identity read that cannot crash its caller:
     * getters are third-party code and a Java source can return
     * null where Kotlin promises a value. Null means unreadable;
     * every gate treats unreadable as not-enabled / skipped.
     */
    private fun <T> safeValue(block: () -> T): T? {
        return runCatching(block).getOrElse { e ->
            if (e is CancellationException) throw e
            logcat(LogPriority.ERROR, e) { "Unreadable source identity" }
            null
        }
    }

    /**
     * True when a source may be searched: English, Arabic and
     * multi-language ("all") sources always may (regional codes
     * count as their base language), other languages only when
     * explicitly enabled. Exact-code matching here silently
     * dropped en-US/ar-EG/all sources the user had installed,
     * so works they carry were unfindable.
     */
    private fun isLanguageEnabled(lang: String?, enabledKeys: Set<String>): Boolean {
        return UnifiedSearchRules.isSearchableLanguage(lang, enabledKeys)
    }

    private fun hasPreTierExtensionSource(snapshot: CatalogueSnapshot): Boolean {
        val enabledLanguages = enabledLanguageKeys()
        val disabledManga = sourcePreferences.disabledMangaSources().get()
        val disabledAnime = sourcePreferences.disabledAnimeSources().get()
        return snapshot.installedMangaSources.any { source ->
            isLanguageEnabled(safeValue { source.lang }, enabledLanguages) &&
                safeValue { source.id }?.let { "$it" !in disabledManga } == true
        } ||
            snapshot.installedAnimeSources.any { source ->
                isLanguageEnabled(safeValue { source.lang }, enabledLanguages) &&
                    safeValue { source.id }?.let { "$it" !in disabledAnime } == true
            }
    }

    /**
     * An extension source is installed and switched on, but its
     * language alone keeps it out of search: English, Arabic and
     * multi-language sources always participate, so only a
     * readable other language the user has not enabled counts.
     * An unreadable or blank language blames nothing.
     */
    private fun hasLanguageHiddenExtensionSource(snapshot: CatalogueSnapshot): Boolean {
        val enabledLanguages = enabledLanguageKeys()
        val disabledManga = sourcePreferences.disabledMangaSources().get()
        val disabledAnime = sourcePreferences.disabledAnimeSources().get()
        fun languageHidden(lang: String?): Boolean {
            return !lang.isNullOrBlank() && !isLanguageEnabled(lang, enabledLanguages)
        }
        return snapshot.installedMangaSources.any { source ->
            languageHidden(safeValue { source.lang }) &&
                safeValue { source.id }?.let { "$it" !in disabledManga } == true
        } ||
            snapshot.installedAnimeSources.any { source ->
                languageHidden(safeValue { source.lang }) &&
                    safeValue { source.id }?.let { "$it" !in disabledAnime } == true
            }
    }

    /**
     * Catalogue sources of the installed extensions, read from
     * the extension managers rather than the source-manager
     * catalogues: the catalogues rebuild a beat after each
     * extension emission, so a diagnosis read from them can
     * name a blocker the installed set already contradicts.
     * The locals are not extensions and never appear here.
     */
    private fun installedMangaCatalogueSources(): List<CatalogueSource> {
        return mangaExtensionManager.installedExtensionsFlow.value
            .flatMap { extension -> extension.sources }
            .filterIsInstance<CatalogueSource>()
            .filter { safeValue { it.id } != null }
            .distinctBy { it.id }
    }

    private fun installedAnimeCatalogueSources(): List<AnimeCatalogueSource> {
        return animeExtensionManager.installedExtensionsFlow.value
            .flatMap { extension -> extension.sources }
            .filterIsInstance<AnimeCatalogueSource>()
            .filter { safeValue { it.id } != null }
            .distinctBy { it.id }
    }

    /**
     * One read of everything a source re-derivation judges:
     * the source-manager catalogues and the installed
     * extensions' catalogue sources. The visible list, the
     * staleness check and the diagnosis all derive from this
     * single snapshot, so a catalogue landing mid-derivation
     * can never split them across two beats — a stale visible
     * list beside a fresh "not stale" verdict would name a
     * wrong blocker for a frame.
     */
    private data class CatalogueSnapshot(
        val mangaCatalogueSources: List<CatalogueSource>,
        val animeCatalogueSources: List<AnimeCatalogueSource>,
        val installedMangaSources: List<CatalogueSource>,
        val installedAnimeSources: List<AnimeCatalogueSource>,
    )

    private fun catalogueSnapshot(): CatalogueSnapshot {
        return CatalogueSnapshot(
            mangaCatalogueSources = mangaSourceManager.getCatalogueSources(),
            animeCatalogueSources = animeSourceManager.getAll()
                .filterIsInstance<AnimeCatalogueSource>(),
            installedMangaSources = installedMangaCatalogueSources(),
            installedAnimeSources = installedAnimeCatalogueSources(),
        )
    }

    /**
     * The source-manager catalogues have not landed the latest
     * installed-extension set yet: they rebuild from the
     * extension flows on IO, a beat behind the emission that
     * triggers a re-derivation here, so the catalogue id sets
     * still disagree with the installed ones.
     */
    private fun catalogueStale(snapshot: CatalogueSnapshot): Boolean {
        // An unreadable identity reads as stale: the diagnosis
        // stays pending instead of guessing a blocker.
        return runCatching {
            // Per-source id reads: an id-throwing source is
            // excluded on both sides instead of wedging the
            // diagnosis as stale forever.
            val mangaCatalogueIds = snapshot.mangaCatalogueSources
                .mapNotNull { runCatching { it.id }.getOrNull() }.toSet() -
                LocalMangaSource.ID
            val mangaExtensionIds = snapshot.installedMangaSources
                .mapNotNull { runCatching { it.id }.getOrNull() }.toSet()
            if (mangaCatalogueIds != mangaExtensionIds) return@runCatching true
            val animeCatalogueIds = snapshot.animeCatalogueSources
                .mapNotNull { runCatching { it.id }.getOrNull() }.toSet() -
                LocalAnimeSource.ID
            val animeExtensionIds = snapshot.installedAnimeSources
                .mapNotNull { runCatching { it.id }.getOrNull() }.toSet()
            animeCatalogueIds != animeExtensionIds
        }.getOrElse { e ->
            if (e is CancellationException) throw e
            logcat(LogPriority.ERROR, e) { "Catalogue staleness check failed" }
            true
        }
    }

    /** Re-derives source visibility after any tier/source change. */
    private fun onSourceVisibilityChanged() {
        // Total per emission: a derivation failure is logged and
        // the collectors stay alive for the next emission.
        try {
            onSourceVisibilityChangedInternal()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Source visibility re-derivation failed" }
        }
    }

    private fun onSourceVisibilityChangedInternal() {
        // One catalogue snapshot feeds the visible list, the
        // staleness verdict and the diagnosis, so the three
        // can never disagree across a landing beat.
        val snapshot = catalogueSnapshot()
        val sources = collectSources(snapshot)
        val newKeys = sources.map { "${it.isAnime}-${it.id}" }.toSet()
        val oldKeys = lastSources.map { "${it.isAnime}-${it.id}" }.toSet()
        lastSources = sources
        val diagnosis = diagnoseSources(sources, snapshot)
        mutableState.update {
            it.copy(
                hasSources = sources.isNotEmpty(),
                hasInstalledSources = hasInstalledSources(snapshot),
                sourcesHiddenByTier = diagnosis.sourcesHiddenByTier,
                sourcesHiddenByLanguage = diagnosis.sourcesHiddenByLanguage,
                tierHiddenBehindLocals = diagnosis.tierHiddenBehindLocals,
                languageHiddenBehindLocals = diagnosis.languageHiddenBehindLocals,
                turnedOffBehindLocals = diagnosis.turnedOffBehindLocals,
                sourcesDiagnosisPending = diagnosis.diagnosisPending,
                availableLanguages = availableLanguagesOf(sources),
            )
        }
        resetStaleLanguageFilter(sources)
        if (newKeys == oldKeys) return
        // Fail closed at once: sections of sources that just
        // became hidden leave the screen before any re-search
        // completes, and the searched key clears so the same
        // query may run again against the new source set.
        mutableState.update { current ->
            current.copy(
                sections = current.sections.filter { section ->
                    "${section.isAnime}-${section.sourceId}" in newKeys
                },
                genreFilterSources = current.genreFilterSources.intersect(newKeys),
                searchedKey = "",
                pendingAutoOpen = null,
            )
        }
        // A visibility change re-runs the same question; it is not
        // a fresh user query, so a cancelled auto-open stays
        // cancelled instead of re-arming behind the user's back.
        if (state.value.hasSearched) search(preserveAutoOpenCancellation = true)
    }

    /** Extension sources are installed; the locals never count. */
    private fun hasInstalledSources(snapshot: CatalogueSnapshot): Boolean {
        return snapshot.installedMangaSources.isNotEmpty() ||
            snapshot.installedAnimeSources.isNotEmpty()
    }

    /** Trending covers for the prompt state, so search never opens on a void. */
    private fun loadPromptTrending() {
        screenModelScope.launch {
            mutableState.update { it.copy(promptLoading = true, promptError = false) }
            rawPromptTrending = runCatching { workMetadataService.getTrending() }
                .getOrElse { e ->
                    if (e is CancellationException) throw e
                    emptyList()
                }
            if (!isActive) return@launch
            // The tier is read at update time, not before the
            // fetch: a tier lowered mid-fetch must win over this
            // completion, never be overwritten by a stale read.
            val showExplicit = sourcePreferences.animeNsfwVisible()
            val trending = rawPromptTrending.filter {
                showExplicit || !AdultPolicy.hasExplicitTag(it.genres)
            }
            mutableState.update {
                it.copy(
                    promptTrending = trending,
                    promptLoading = false,
                    // Nothing came back: the prompt says so plainly
                    // and offers a retry instead of a silent void.
                    // Explicit works filtered out by tier are not an
                    // error — only a raw empty fetch is.
                    promptError = rawPromptTrending.isEmpty(),
                )
            }
        }
    }

    fun retryPromptTrending() {
        // A tap like every other: it takes over from any
        // announced opening (the prompt itself never arms one,
        // but the contract is "any touch cancels", not a list
        // of exceptions).
        cancelAutoOpen()
        loadPromptTrending()
    }

    /**
     * A saved language filter that matches none of the installed
     * sources would hide every result and force the user to fix a
     * setting they may not remember. The app decides instead: fall
     * back to All.
     */
    private fun resetStaleLanguageFilter(sources: List<SearchSource>) {
        val code = state.value.languageCode ?: return
        // Compared trimmed and lowercased on both sides,
        // like every language gate: a saved "en " (or a
        // source reporting "en ") is the English filter,
        // not a stale one. Only a code matching no source
        // under that comparison falls back to All.
        val normalizedCode = code.trim().lowercase()
        if (sources.none { it.lang.trim().lowercase() == normalizedCode }) {
            setLanguageCode(null)
        }
    }

    /**
     * Language codes for the filter chips, trimmed and
     * deduped case-insensitively: sources disagreeing only
     * on case or surrounding whitespace ("en" beside "EN"
     * or "en ") are one language and render one chip,
     * keeping the first trimmed form seen. Selection
     * already compares codes case-insensitively, so one
     * chip now speaks for every spelling.
     */
    private fun availableLanguagesOf(sources: List<SearchSource>): List<String> {
        return sources.map { source -> UnifiedSearchRules.baseLanguage(source.lang) }
            .filter { it.isNotEmpty() && it != "all" }
            .distinct()
    }

    fun updateQuery(query: String) {
        cancelAutoOpen()
        mutableState.update {
            it.copy(
                query = query,
                // Typing takes over from genre mode: the text
                // search replaces the genre search.
                activeGenre = if (query.isBlank()) it.activeGenre else null,
            )
        }
    }

    /** Leaves genre mode and returns to the search prompt. */
    fun clearGenre() {
        clearResults()
    }

    /**
     * Selecting a language also saves it as the user's default for
     * next time. Every language persists under its own code; no
     * language silently collapses back to All.
     */
    fun setLanguageCode(code: String?) {
        cancelAutoOpen()
        // Codes are kept trimmed, so the chips, the
        // section matching and the stale-filter reset
        // all compare the same normalized value.
        val normalized = code?.trim()?.ifEmpty { null }
        sourcePreferences.unifiedSearchLanguageCode().set(normalized.orEmpty())
        mutableState.update { it.copy(languageCode = normalized) }
    }

    fun setTypeFilter(filter: TypeFilter) {
        cancelAutoOpen()
        mutableState.update { it.copy(typeFilter = filter) }
    }

    fun clearFilters() {
        setLanguageCode(null)
        mutableState.update { it.copy(typeFilter = TypeFilter.ALL) }
    }

    fun clearResults() {
        searchJob?.cancel()
        retryJobs.values.forEach { it.cancel() }
        retryJobs.clear()
        mutableState.update {
            it.copy(
                sections = emptyList(),
                isSearching = false,
                hasSearched = false,
                searchedQuery = "",
                searchedGenre = null,
                searchedKey = "",
                activeGenre = null,
                genreFilterSources = emptySet(),
                pendingAutoOpen = null,
                autoOpenCancelled = false,
            )
        }
    }

    /** Re-runs the search for one source only, after its section failed. */
    fun retrySource(sourceId: Long, isAnime: Boolean) {
        // The tap is the user taking over from the announced
        // opening: retrying a failed section beside the exact
        // match must stop the opening timer, never race it.
        // Every retry path funnels through here (the partial
        // note and the terminals call retryAllFailed), so this
        // one cancel covers them all.
        cancelAutoOpen()
        // A retry answers the question its section was searched
        // with, never a half-typed newer one: mixing the two
        // would put answers to different questions side by side.
        val query = state.value.searchedQuery
        val genre = state.value.searchedGenre
        if (genre == null && query.isBlank()) return
        val source = lastSources.firstOrNull { it.id == sourceId && it.isAnime == isAnime } ?: return
        val key = "${source.isAnime}-${source.id}"
        retryJobs[key]?.cancel()
        updateSection(source) { it.copy(status = SectionStatus.LOADING) }
        retryJobs[key] = screenModelScope.launch {
            val translated = async { fetchTranslatedQuery(query, genre, listOf(source)) }
            val result = withTimeoutOrNull(SOURCE_TIMEOUT_MS) {
                runCatching { searchSource(source, query, genre, translated) }
                    .onFailure { e -> if (e is CancellationException) throw e }
            }
            if (!isActive) return@launch
            applySourceResult(source, result)
        }
    }

    /** Retries every failed source at once. */
    fun retryAllFailed() {
        state.value.sections
            .filter { it.status == SectionStatus.ERROR }
            .forEach { retrySource(it.sourceId, it.isAnime) }
    }

    /** The user touched something: the announced opening is off. */
    fun cancelAutoOpen() {
        // Always record the cancellation: a tap during the search
        // must also stop the opening the finished search would arm.
        mutableState.update {
            it.copy(pendingAutoOpen = null, autoOpenCancelled = true)
        }
    }

    fun consumeAutoOpen() {
        mutableState.update { it.copy(pendingAutoOpen = null) }
    }

    /**
     * Runs the current question. Only a fresh user query re-arms a
     * cancelled auto-open; a re-search the app itself triggered
     * (source visibility changed under the same question) passes
     * [preserveAutoOpenCancellation] so the user's cancel stands.
     */
    fun search(preserveAutoOpenCancellation: Boolean = false) {
        val query = state.value.query.trim()
        val genre = state.value.activeGenre
        if (genre == null && query.isBlank()) return
        // One search per key: an identical search already running
        // or already answered never restarts, so popular-search
        // taps, the IME action and the debounce cannot flicker
        // results back to skeletons. A total failure may retry,
        // and so may a search that ran with no sources at all —
        // adding a source and returning must never dead-end.
        val searchKey = if (genre != null) "genre:$genre" else "text:$query"
        val current = state.value
        if (current.searchedKey == searchKey &&
            current.hasSources &&
            (current.isSearching || (current.hasSearched && !current.totalFailure))
        ) {
            return
        }
        searchJob?.cancel()
        retryJobs.values.forEach { it.cancel() }
        retryJobs.clear()

        val snapshot = catalogueSnapshot()
        val sources = collectSources(snapshot)
        lastSources = sources
        resetStaleLanguageFilter(sources)
        val diagnosis = diagnoseSources(sources, snapshot)
        mutableState.update {
            it.copy(
                hasSources = sources.isNotEmpty(),
                hasInstalledSources = hasInstalledSources(snapshot),
                sourcesHiddenByTier = diagnosis.sourcesHiddenByTier,
                sourcesHiddenByLanguage = diagnosis.sourcesHiddenByLanguage,
                tierHiddenBehindLocals = diagnosis.tierHiddenBehindLocals,
                languageHiddenBehindLocals = diagnosis.languageHiddenBehindLocals,
                turnedOffBehindLocals = diagnosis.turnedOffBehindLocals,
                sourcesDiagnosisPending = diagnosis.diagnosisPending,
                availableLanguages = availableLanguagesOf(sources),
                hasSearched = true,
                searchedQuery = query,
                searchedGenre = genre,
                searchedKey = searchKey,
                genreFilterSources = emptySet(),
                sections = sources.map { source ->
                    UnifiedSearchSection(
                        sourceId = source.id,
                        sourceName = source.name,
                        sourceLang = source.lang.trim(),
                        isAnime = source.isAnime,
                        status = SectionStatus.LOADING,
                    )
                },
                isSearching = true,
                pendingAutoOpen = null,
                autoOpenCancelled = preserveAutoOpenCancellation && it.autoOpenCancelled,
            )
        }

        val semaphore = Semaphore(MAX_CONCURRENT_SOURCES)
        searchJob = screenModelScope.launch {
            // One shared translation of the query into the other
            // catalogue language, fetched beside the source
            // searches: an Arabic query finds nothing in English
            // sources (and vice versa) when titles are indexed in
            // the other language, so sources that come back empty
            // or without an exact match retry with this spelling.
            val translated = async { fetchTranslatedQuery(query, genre, sources) }
            sources.map { source ->
                async {
                    semaphore.withPermit {
                        val result = withTimeoutOrNull(SOURCE_TIMEOUT_MS) {
                            runCatching { searchSource(source, query, genre, translated) }
                                .onFailure { e -> if (e is CancellationException) throw e }
                        }
                        if (!isActive) return@withPermit
                        applySourceResult(source, result)
                    }
                }
            }.awaitAll()

            if (isActive) {
                // A remembered language chip must never present
                // as "found nowhere" while another language's
                // sources did answer: fall back to All, like the
                // stale-filter reset.
                val current = state.value
                val chip = current.languageCode?.trim()?.lowercase()
                if (chip != null &&
                    current.sections.any { it.status == SectionStatus.RESULTS } &&
                    current.sections.none {
                        it.status == SectionStatus.RESULTS &&
                            (
                                it.sourceLang.trim().lowercase() == chip ||
                                    it.sourceLang.trim().lowercase() == "all"
                                )
                    }
                ) {
                    sourcePreferences.unifiedSearchLanguageCode().set("")
                    mutableState.update { it.copy(languageCode = null) }
                }
                mutableState.update { state ->
                    val pending = if (autoOpenSingleExact && !state.autoOpenCancelled) {
                        state.singleVisibleExactMatch()
                    } else {
                        null
                    }
                    state.copy(isSearching = false, pendingAutoOpen = pending)
                }
            }
        }
    }

    private data class SourceResult(
        val items: List<UnifiedItem>,
        /** True when a real genre filter produced these results. */
        val genreByFilter: Boolean = false,
    )

    private fun applySourceResult(source: SearchSource, result: Result<SourceResult>?) {
        val sourceResult = result?.getOrNull()
        // A source returning the same entry twice must not
        // produce duplicate lazy keys in its section row:
        // the first occurrence wins, here at publish.
        // Per-item explicit filter at publish time (the tier
        // in force when the answer lands, not when the search
        // started): only hentai/pornographic-tagged items hide
        // below ALL; NSFW-source, mature, ecchi, 18+ and
        // untagged items all stay.
        val showExplicit = sourcePreferences.animeNsfwVisible()
        val dedupedItems = sourceResult?.items?.distinctBy { it.key }.orEmpty()
            .filter { showExplicit || !AdultPolicy.hasExplicitTag(it.genres) }
        val key = "${source.isAnime}-${source.id}"
        mutableState.update { current ->
            current.copy(
                genreFilterSources = if (sourceResult?.genreByFilter == true) {
                    current.genreFilterSources + key
                } else {
                    current.genreFilterSources - key
                },
            )
        }
        updateSection(source) { section ->
            when {
                sourceResult == null -> section.copy(status = SectionStatus.ERROR)

                dedupedItems.isEmpty() -> section.copy(status = SectionStatus.EMPTY)

                else -> section.copy(
                    status = SectionStatus.RESULTS,
                    items = dedupedItems,
                )
            }
        }
    }

    /**
     * The query translated into the other catalogue language:
     * Arabic queries get an English spelling, Latin queries an
     * Arabic one, only when a searched source speaks that
     * language. Null in genre mode, on timeout, or when the
     * translation adds nothing. Never blocks the first wave:
     * sources await it only after their own spelling fails.
     */
    private suspend fun fetchTranslatedQuery(
        query: String,
        genre: String?,
        sources: List<SearchSource>,
    ): String? {
        if (genre != null || query.isBlank()) return null
        val arabicQuery = UnifiedSearchRules.containsArabic(query)
        val target = if (arabicQuery) "en" else "ar"
        val useful = sources.any { source ->
            val base = UnifiedSearchRules.baseLanguage(source.lang)
            base == target || base == "all"
        }
        if (!useful) return null
        val translated = withTimeoutOrNull(TRANSLATE_TIMEOUT_MS) {
            runCatching { VerseTranslator.translate(query, target) }
                .onFailure { e -> if (e is CancellationException) throw e }
                .getOrNull()
        }?.trim()
        return translated?.takeIf {
            it.isNotEmpty() && !it.equals(query, ignoreCase = true)
        }
    }

    private suspend fun searchSource(
        source: SearchSource,
        query: String,
        genre: String?,
        translatedQuery: Deferred<String?>? = null,
    ): SourceResult {
        return withIOContext {
            if (source.isAnime) {
                val animeSource = source.animeSource
                    ?: return@withIOContext SourceResult(emptyList())
                searchAnimeSource(source, animeSource, query, genre, translatedQuery)
            } else {
                val mangaSource = source.mangaSource
                    ?: return@withIOContext SourceResult(emptyList())
                searchMangaSource(source, mangaSource, query, genre, translatedQuery)
            }
        }
    }

    private suspend fun searchMangaSource(
        source: SearchSource,
        mangaSource: CatalogueSource,
        query: String,
        genre: String?,
        translatedQuery: Deferred<String?>? = null,
    ): SourceResult {
        val genreFilters = genre?.let { mangaFiltersWithGenre(mangaSource, it) }
        val byFilter = genreFilters?.second == true
        var exactTitles: List<String> = emptyList()
        val rawMangas = if (genre != null) {
            val searchQuery = if (byFilter) {
                ""
            } else {
                // No filter speaks this genre: search its name in
                // the source's own language, not in English.
                VerseGenres.textQueryFor(genre, source.lang)
            }
            val filters = genreFilters?.first ?: mangaSource.getFilterList()
            mangaSource.getSearchManga(1, searchQuery, filters).mangas
        } else {
            fetchTextSearch(
                source = source,
                query = query,
                translatedQuery = translatedQuery,
                titleOf = { it.title },
            ) { spelling ->
                // Fresh filter list per spelling: sources may
                // mutate the list they are handed.
                mangaSource.getSearchManga(1, spelling, mangaSource.getFilterList()).mangas
            }.also { exactTitles = it.second }.first
        }
        val items = coroutineScope {
            rawMangas
                .map {
                    async {
                        // One unconvertible entry must not fail
                        // the whole source section.
                        runCatching {
                            networkToLocalManga.await(it.toDomainManga(mangaSource.id))
                        }.onFailure { e ->
                            if (e is CancellationException) throw e
                        }.getOrNull()
                    }
                }
                .awaitAll()
        }.filterNotNull().map { manga ->
            val classified = VerseWorkClassifier.classifyManga(manga.genre, source.lang)
            UnifiedItem(
                key = "manga-${manga.source}-${manga.url}",
                title = manga.title,
                thumbnailUrl = manga.thumbnailUrl,
                type = classified.type,
                typeContentDerived = classified.contentDerived,
                genres = manga.genre.orEmpty(),
                isExactMatch = isExact(manga.title, exactTitles),
                manga = manga,
                anime = null,
            )
        }
        return SourceResult(
            narrowToGenre(guardJunkSection(items, genre, query, exactTitles), genre, byFilter),
            byFilter,
        )
    }

    private suspend fun searchAnimeSource(
        source: SearchSource,
        animeSource: AnimeCatalogueSource,
        query: String,
        genre: String?,
        translatedQuery: Deferred<String?>? = null,
    ): SourceResult {
        val genreFilters = genre?.let { animeFiltersWithGenre(animeSource, it) }
        val byFilter = genreFilters?.second == true
        var exactTitles: List<String> = emptyList()
        val rawAnimes = if (genre != null) {
            val searchQuery = if (byFilter) {
                ""
            } else {
                VerseGenres.textQueryFor(genre, source.lang)
            }
            val filters = genreFilters?.first ?: animeSource.getFilterList()
            animeSource.getSearchAnime(1, searchQuery, filters).animes
        } else {
            fetchTextSearch(
                source = source,
                query = query,
                translatedQuery = translatedQuery,
                titleOf = { it.title },
            ) { spelling ->
                animeSource.getSearchAnime(1, spelling, animeSource.getFilterList()).animes
            }.also { exactTitles = it.second }.first
        }
        val items = coroutineScope {
            rawAnimes
                .map {
                    async {
                        runCatching {
                            networkToLocalAnime.await(it.toDomainAnime(animeSource.id))
                        }.onFailure { e ->
                            if (e is CancellationException) throw e
                        }.getOrNull()
                    }
                }
                .awaitAll()
        }.filterNotNull().map { anime ->
            UnifiedItem(
                key = "anime-${anime.source}-${anime.url}",
                title = anime.title,
                thumbnailUrl = anime.thumbnailUrl,
                type = WorkType.ANIME,
                typeContentDerived = true,
                genres = anime.genre.orEmpty(),
                isExactMatch = isExact(anime.title, exactTitles),
                manga = null,
                anime = anime,
            )
        }
        return SourceResult(
            narrowToGenre(guardJunkSection(items, genre, query, exactTitles), genre, byFilter),
            byFilter,
        )
    }

    /**
     * Text search against one source with every spelling that
     * could plausibly be how the work is indexed there: the query
     * as typed, known alternate titles, punctuation/apostrophe
     * spellings, the season-stripped title, and — when those find
     * nothing exact — the query translated into the source's
     * catalogue language. Fetching stops at the first exact title
     * match; alternate-title seeds are tried even after unrelated
     * results, mere respellings only while empty. A transient
     * failure retries once per source. The section errors only
     * when every spelling failed; a spelling that answered empty
     * is an answer, not an error.
     */
    private suspend fun <T> fetchTextSearch(
        source: SearchSource,
        query: String,
        translatedQuery: Deferred<String?>?,
        titleOf: (T) -> String,
        fetch: suspend (String) -> List<T>,
    ): Pair<List<T>, List<String>> {
        val exactTitles = (listOf(query) + highlightTitles)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .toMutableList()
        val seedCount = exactTitles.size
        val spellings = UnifiedSearchRules.queryVariants(query, highlightTitles)
            .toMutableList()
        seasonFallbackQuery(query)?.let { stripped ->
            if (spellings.none { it.equals(stripped, ignoreCase = true) }) {
                spellings += stripped
            }
        }

        val accumulated = mutableListOf<T>()
        var lastError: Exception? = null
        var anyAnswered = false
        var retried = false

        suspend fun trySpelling(spelling: String): Boolean {
            // True when fetching should stop (exact match found).
            var attempt = 0
            while (true) {
                try {
                    val results = fetch(spelling)
                    anyAnswered = true
                    accumulated += results
                    return results.any { item ->
                        UnifiedSearchRules.exactMatchIndices(
                            listOf(titleOf(item)),
                            exactTitles,
                        ).isNotEmpty()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastError = e
                    if (!retried && attempt == 0) {
                        retried = true
                        attempt++
                        delay(RETRY_DELAY_MS)
                        continue
                    }
                    return false
                }
            }
        }

        for ((index, spelling) in spellings.withIndex()) {
            // Respelling variants only earn a request while the
            // source has returned nothing; alternate-title seeds
            // (the first seedCount spellings) always earn one.
            if (accumulated.isNotEmpty() && index >= seedCount) break
            if (trySpelling(spelling)) return accumulated to exactTitles
        }

        // Cross-language spelling: only when this source speaks
        // the translated language and nothing exact surfaced.
        val base = UnifiedSearchRules.baseLanguage(source.lang)
        val arabicQuery = UnifiedSearchRules.containsArabic(query)
        val wantsTranslation = (arabicQuery && (base == "en" || base == "all")) ||
            (!arabicQuery && (base == "ar" || base == "all"))
        if (wantsTranslation && translatedQuery != null) {
            val translated = translatedQuery.await()
            if (translated != null) {
                val translatedSpellings =
                    UnifiedSearchRules.queryVariants(translated).take(3)
                // The translated title is an exact-match title
                // too, so its hits highlight and can auto-open.
                exactTitles += translated
                for (spelling in translatedSpellings) {
                    if (spellings.any { it.equals(spelling, ignoreCase = true) }) continue
                    if (trySpelling(spelling)) break
                    if (accumulated.isNotEmpty()) break
                }
            }
        }

        if (!anyAnswered) {
            lastError?.let { throw it }
        }
        return accumulated to exactTitles
    }

    /**
     * Junk-fallback guard for text search: a source that answers
     * a no-match query with its popular/latest list produces a
     * section where no title overlaps the query or any spelling
     * actually sent (exactTitles carries the typed query, known
     * alternate titles and the translated variant). Such a
     * section is emptied, so it disappears like a failed source
     * instead of showing unrelated works. Genre searches are
     * exempt: their titles legitimately share no token with the
     * genre name.
     */
    private fun guardJunkSection(
        items: List<UnifiedItem>,
        genre: String?,
        query: String,
        exactTitles: List<String>,
    ): List<UnifiedItem> {
        if (genre != null || items.isEmpty()) return items
        // Per-item relevance: one shared token no longer keeps a
        // whole popular-list section; unrelated items are dropped
        // and real matches rank first, for every source.
        val keep = UnifiedSearchRules.filterAndRankIndices(
            itemTitles = items.map { it.title },
            queryTitles = exactTitles + query,
        )
        return keep.map { items[it] }
    }

    /**
     * Genre searches without a real genre filter fall back to a
     * text search of the genre name; when the returned titles
     * carry genre tags, only the tagged matches stay. The section
     * is labeled as searched-by-name either way.
     */
    private fun narrowToGenre(
        items: List<UnifiedItem>,
        genre: String?,
        byFilter: Boolean,
    ): List<UnifiedItem> {
        if (genre == null || byFilter) return items
        val tagged = items.filter { VerseGenres.matchesAny(it.genres, genre) }
        return tagged.ifEmpty { items }
    }

    /**
     * The source's filter list with [genre] set on the filter that
     * offers it (genre-named first), plus whether a settable
     * TriState/CheckBox/Select option was actually set. Only then
     * may results claim the genre filter produced them.
     */
    private fun mangaFiltersWithGenre(
        source: CatalogueSource,
        genre: String,
    ): Pair<FilterList, Boolean> {
        val filters = source.getFilterList()
        // Target choice, matched option and the
        // genre-speaking qualification all come from the
        // one shared implementation in VerseGenres, so
        // Unified enforces exactly what the catalogue
        // chip tap enforces.
        val shapes = filters.map { mangaFilterShape(it) }
        val targetIndex = VerseGenres.genreTargetIndex(shapes, genre)
        var applied = false
        when (val target = filters.getOrNull(targetIndex)) {
            is Filter.Group<*> -> {
                // The searched genre switches on; only its
                // genre-speaking siblings switch off. A
                // non-genre child (a "Completed" status
                // default) and a TriState exclusion keep
                // their state — the catalogue chip tap
                // enforces identically, so Unified results
                // and the catalogue a "show more" opens
                // claim the same genre.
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
                                applied = true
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
                                applied = true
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
                if (index >= 0) {
                    target.state = index
                    applied = true
                }
            }

            else -> Unit
        }
        return filters to applied
    }

    private fun animeFiltersWithGenre(
        source: AnimeCatalogueSource,
        genre: String,
    ): Pair<AnimeFilterList, Boolean> {
        val filters = source.getFilterList()
        // Same shared target/matched/qualification rules
        // as manga.
        val shapes = filters.map { animeFilterShape(it) }
        val targetIndex = VerseGenres.genreTargetIndex(shapes, genre)
        var applied = false
        when (val target = filters.getOrNull(targetIndex)) {
            is AnimeFilter.Group<*> -> {
                // Same genre-sibling rule as manga: the
                // searched genre on, genre-speaking siblings
                // off, non-genre children and exclusions kept.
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
                                applied = true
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
                                applied = true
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
                if (index >= 0) {
                    target.state = index
                    applied = true
                }
            }

            else -> Unit
        }
        return filters to applied
    }

    /** A manga filter reduced to the shared genre shape: name + settable options. */
    private fun mangaFilterShape(filter: Filter<*>): VerseGenres.GenreFilterShape {
        return VerseGenres.GenreFilterShape(
            name = filter.name,
            optionNames = when (filter) {
                // Only a child that can actually be switched
                // on offers the genre; other children never
                // count.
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

    private fun isExact(title: String, extraTitles: List<String> = emptyList()): Boolean {
        // Genre results are never exact title matches. The
        // searched question decides, so a retry during typing
        // still judges against the question its section answers.
        if (state.value.searchedGenre != null) return false
        val titles = (highlightTitles + extraTitles).ifEmpty { listOf(state.value.searchedQuery) }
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

    private fun collectSources(snapshot: CatalogueSnapshot): List<SearchSource> {
        val enabledLanguages = enabledLanguageKeys()
        val disabledManga = sourcePreferences.disabledMangaSources().get()
        val disabledAnime = sourcePreferences.disabledAnimeSources().get()
        val pinnedManga = sourcePreferences.pinnedMangaSources().get()
        val pinnedAnime = sourcePreferences.pinnedAnimeSources().get()

        // No tier gate on sources: NSFW-declared and
        // unknown-warning sources search at every tier, and
        // only explicit items filter out below ALL (see
        // applySourceResult).

        // Language codes are trimmed once, here at the
        // entry to search state: a source reporting a
        // padded code ("en ") must render, match and
        // reset under the same "en" its chip shows.
        // Per-source derivation is total: identity reads are
        // extension code, so a source whose id/lang/name throws
        // is skipped instead of crashing search construction or
        // a visibility re-derivation.
        val mangaSources = snapshot.mangaCatalogueSources
            .mapNotNull { source ->
                runCatching {
                    // The local-files source speaks "other", which
                    // the default enabled languages do not carry:
                    // like Discover's enabled-sources list, locals
                    // bypass the language gate (the on/off switch
                    // still applies), so local files stay searchable
                    // without enabling "Other".
                    val visible = (
                        isLanguageEnabled(source.lang, enabledLanguages) ||
                            source.id == LocalMangaSource.ID
                        ) &&
                        "${source.id}" !in disabledManga
                    if (!visible) {
                        null
                    } else {
                        SearchSource(
                            id = source.id,
                            name = source.name,
                            lang = UnifiedSearchRules.baseLanguage(source.lang),
                            isAnime = false,
                            isLocal = source.id == LocalMangaSource.ID,
                            pinned = "${source.id}" in pinnedManga,
                            mangaSource = source,
                            animeSource = null,
                        )
                    }
                }.getOrElse { e ->
                    if (e is CancellationException) throw e
                    logcat(LogPriority.ERROR, e) { "Skipping source with unreadable identity" }
                    null
                }
            }

        val animeSources = snapshot.animeCatalogueSources
            .mapNotNull { source ->
                runCatching {
                    // Same local-files language bypass as manga.
                    val visible = (
                        isLanguageEnabled(source.lang, enabledLanguages) ||
                            source.id == LocalAnimeSource.ID
                        ) &&
                        "${source.id}" !in disabledAnime
                    if (!visible) {
                        null
                    } else {
                        SearchSource(
                            id = source.id,
                            name = source.name,
                            lang = UnifiedSearchRules.baseLanguage(source.lang),
                            isAnime = true,
                            isLocal = source.id == LocalAnimeSource.ID,
                            pinned = "${source.id}" in pinnedAnime,
                            mangaSource = null,
                            animeSource = source,
                        )
                    }
                }.getOrElse { e ->
                    if (e is CancellationException) throw e
                    logcat(LogPriority.ERROR, e) { "Skipping source with unreadable identity" }
                    null
                }
            }

        // One section per source: a catalogue listing the
        // same source twice must not produce duplicate
        // section lazy keys.
        return (mangaSources + animeSources).sortedWith(
            compareBy<SearchSource> { !it.pinned }
                .thenBy { it.lang.trim().lowercase() }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name },
        ).distinctBy { "${it.isAnime}-${it.id}" }
    }

    private data class SearchSource(
        val id: Long,
        val name: String,
        val lang: String,
        val isAnime: Boolean,
        /** The built-in local-files source; never an extension. */
        val isLocal: Boolean,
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
        /** False when [type] is only the source-language proxy. */
        val typeContentDerived: Boolean,
        val genres: List<String>,
        val isExactMatch: Boolean,
        val manga: Manga?,
        val anime: Anime?,
    )

    @Immutable
    data class State(
        val query: String = "",
        /** The query the current sections actually answer. */
        val searchedQuery: String = "",
        /** The genre the current sections answer; null in text mode. */
        val searchedGenre: String? = null,
        /** Identity of the current search: "text:<query>" or "genre:<genre>". */
        val searchedKey: String = "",
        /** Canonical genre of a genre search; null in text mode. */
        val activeGenre: String? = null,
        /** Section keys whose results a real genre filter produced. */
        val genreFilterSources: Set<String> = emptySet(),
        /** Selected source language code; null means all languages. */
        val languageCode: String? = null,
        val availableLanguages: List<String> = emptyList(),
        val typeFilter: TypeFilter = TypeFilter.ALL,
        val sections: List<UnifiedSearchSection<UnifiedItem>> = emptyList(),
        val isSearching: Boolean = false,
        val hasSearched: Boolean = false,
        val hasSources: Boolean = true,
        val hasInstalledSources: Boolean = true,
        /** Sources exist and are on, but the content setting hides every one. */
        val sourcesHiddenByTier: Boolean = false,
        /** Sources exist and are on, but the language setting hides every one. */
        val sourcesHiddenByLanguage: Boolean = false,
        /**
         * Only the local sources can search while extension
         * sources exist that the content setting hides: the tier
         * guidance rides above the local results instead of
         * disappearing behind them.
         */
        val tierHiddenBehindLocals: Boolean = false,
        /**
         * Only the local sources can search while the
         * language setting hides every installed extension
         * source: the language guidance rides above the
         * local results and owns the no-results state,
         * instead of the locals masking it. Second of the
         * behind-locals diagnoses, after tier and before
         * turned-off, in the model's precedence everywhere.
         */
        val languageHiddenBehindLocals: Boolean = false,
        /**
         * Only the local sources can search while every
         * installed extension source is turned off: same
         * treatment as [languageHiddenBehindLocals], last
         * of the three.
         */
        val turnedOffBehindLocals: Boolean = false,
        /**
         * Enabled extension sources cannot search yet and no
         * blocker is known (an extension manager still on its
         * first load, or the source catalogues still landing
         * the latest extension set): the screen shows
         * skeletons or neutral local search instead of naming
         * a guessed blocker.
         */
        val sourcesDiagnosisPending: Boolean = true,
        val promptTrending: List<TrendingWork> = emptyList(),
        val promptLoading: Boolean = true,
        val promptError: Boolean = false,
        val pendingAutoOpen: UnifiedItem? = null,
        val autoOpenCancelled: Boolean = false,
    ) {
        /**
         * Prompt trending the type chip lets through, capped for
         * display. The chip governs the prompt too: tapping Anime
         * before any search narrows the trending row at once
         * instead of leaving it unchanged. The language chip does
         * not apply here — AniList trending has no source language
         * — so language chips only appear once a search runs.
         */
        val visiblePromptTrending: List<TrendingWork>
            get() = promptTrending
                .filter { typeFilter.matches(it.type) }
                // Prompt rows key by AniList id: a repeated
                // work must not produce duplicate lazy keys.
                .distinctBy { it.anilistId }
                .take(PROMPT_TRENDING_COUNT)

        /**
         * The prompt's trending fetch succeeded but the content
         * setting hides every title: the prompt shows its
         * tier-hidden explanation with the Change-setting
         * action, and the locals-mask banner stays down so the
         * state carries one explanation and one action. One
         * definition drives both, so they cannot drift apart.
         */
        val promptTrendingTierHidden: Boolean
            get() = !hasSearched &&
                !promptLoading &&
                !promptError &&
                typeFilter == TypeFilter.ALL &&
                visiblePromptTrending.isEmpty()

        /**
         * Sections the chips let through, items narrowed to the type
         * chip, ordered exact-match results, other results, loading,
         * failures, then empties. A manga section's type is only
         * known once its items classify, so its loading and failed
         * states are never hidden by a type guess — a failure must
         * not vanish by proxy. An anime section's type is a fact
         * from the start, so its loading and failed states follow
         * the type chip in every state instead of flickering in
         * under another type's chip and out again on results. A
         * results section whose items the type chip filters out
         * counts as answered-but-empty instead of vanishing, and
         * an empty section stays counted as an answer either way.
         */
        val visibleSections: List<UnifiedSearchSection<UnifiedItem>>
            get() {
                // Language matching is trimmed and
                // case-insensitive on both sides, like the
                // stale-filter reset: an "en " section
                // answers the "en" chip.
                val selectedCode = languageCode?.trim()?.lowercase()
                return sections
                    .filter { section ->
                        selectedCode == null ||
                            section.sourceLang.trim().lowercase() == selectedCode ||
                            section.sourceLang.trim().lowercase() == "all"
                    }
                    .filter { section ->
                        when (section.status) {
                            SectionStatus.LOADING, SectionStatus.ERROR ->
                                !section.isAnime || typeFilter.matches(WorkType.ANIME)

                            SectionStatus.RESULTS, SectionStatus.EMPTY -> true
                        }
                    }
                    .map { section ->
                        when (section.status) {
                            SectionStatus.RESULTS -> {
                                val items = section.items.filter { item ->
                                    typeFilter.matches(item.type) ||
                                        // No format tags: the type is a
                                        // language guess, so the Manhwa
                                        // chip must not hide a manhwa
                                        // the classifier could not prove.
                                        (
                                            typeFilter == TypeFilter.MANHWA &&
                                                item.manga != null &&
                                                !item.typeContentDerived
                                            )
                                }
                                if (items.isEmpty()) {
                                    section.copy(status = SectionStatus.EMPTY, items = emptyList())
                                } else {
                                    section.copy(items = items)
                                }
                            }

                            SectionStatus.LOADING, SectionStatus.ERROR, SectionStatus.EMPTY ->
                                section
                        }
                    }
                    .sortedWith(
                        compareBy<UnifiedSearchSection<UnifiedItem>> { sectionRank(it) }
                            .thenBy { it.sourceName.lowercase() },
                    )
            }

        /**
         * Sections that answered the current view with nothing,
         * collapsed into one "No matches in N other sources"
         * line by the UI. Both ways of answering empty count
         * the same: a section that truly found nothing, and a
         * results section whose titles the type chip narrowed
         * to none — each has no matches for what the user is
         * looking at. An anime section counts only while the
         * chip admits anime: its type is a fact from the start,
         * so under the Manga or Manhwa chip it is out of scope
         * here exactly as its loading and failure states are.
         * A manga section always counts: its type is only known
         * from its titles, and an empty answer means no titles
         * for any chip.
         */
        val emptySectionCount: Int
            get() = visibleSections.count { section ->
                section.status == SectionStatus.EMPTY &&
                    (!section.isAnime || typeFilter.matches(WorkType.ANIME))
            }

        val errorSectionCount: Int
            get() = visibleSections.count { it.status == SectionStatus.ERROR }

        val hasAnyResults: Boolean
            get() = visibleSections.any { it.status == SectionStatus.RESULTS }

        /**
         * A retry is in flight: a visible section is loading
         * outside a search flight. A search holds [isSearching]
         * for its whole flight, so loading sections with the
         * flag down exist only while a retry answers. While a
         * retry runs no verdict is final — a section still
         * answering has not failed and could deliver results —
         * so the terminal derivations below wait for the flight
         * to land instead of pronouncing over it. The check
         * reads the visible sections, like every verdict it
         * gates: a retry the chips filter out of view does not
         * hold back a verdict about the sections on screen.
         */
        val isRetrying: Boolean
            get() = hasSearched &&
                !isSearching &&
                visibleSections.any { it.status == SectionStatus.LOADING }

        /**
         * No source answered at all: every visible source failed
         * and none is still answering. A mix of empty answers
         * and failures is a partial result, never a total
         * outage; a retry in flight is neither, so it holds
         * this verdict until it lands.
         */
        val totalFailure: Boolean
            get() = hasSearched &&
                !isSearching &&
                !isRetrying &&
                visibleSections.any { it.status == SectionStatus.ERROR } &&
                visibleSections.none {
                    it.status == SectionStatus.RESULTS || it.status == SectionStatus.EMPTY
                }

        /** Some sources failed while others answered, and no retry is in flight. */
        val partialFailure: Boolean
            get() = hasSearched &&
                !isSearching &&
                !isRetrying &&
                !totalFailure &&
                errorSectionCount > 0

        /** The typed query has not been searched yet (debounce pending). */
        val isQueryStale: Boolean
            get() = hasSearched && activeGenre == null && query.trim() != searchedQuery

        /** True when [section]'s results came from a real genre filter. */
        fun genreByFilter(section: UnifiedSearchSection<UnifiedItem>): Boolean {
            return "${section.isAnime}-${section.sourceId}" in genreFilterSources
        }

        val hasActiveFilters: Boolean
            get() = languageCode != null || typeFilter != TypeFilter.ALL

        /** The single exact match among visible sections, when there is exactly one. */
        fun singleVisibleExactMatch(): UnifiedItem? {
            val exact = visibleSections.flatMap { it.items }.filter { it.isExactMatch }
            return exact.singleOrNull()
        }

        fun sourceNameOf(item: UnifiedItem): String? {
            return visibleSections
                .firstOrNull { section -> section.items.any { it.key == item.key } }
                ?.sourceName
        }

        private fun sectionRank(section: UnifiedSearchSection<UnifiedItem>): Int {
            return when (section.status) {
                SectionStatus.RESULTS ->
                    if (section.items.any { it.isExactMatch }) 0 else 1

                SectionStatus.LOADING -> 2

                SectionStatus.ERROR -> 3

                SectionStatus.EMPTY -> 4
            }
        }

        companion object {
            private const val PROMPT_TRENDING_COUNT = 12
        }
    }

    companion object {
        private const val SOURCE_TIMEOUT_MS = 25_000L
        private const val MAX_CONCURRENT_SOURCES = 8
        private const val TRANSLATE_TIMEOUT_MS = 5_000L
        private const val RETRY_DELAY_MS = 600L

        private val SEASON_SUFFIX_REGEX = Regex(
            pattern = """\s*(?:[:\-–—]\s*)?(?:\b(?:season|part|cour)\s*\d+\b|""" +
                """\b\d+(?:st|nd|rd|th)\s+season\b|\bs\d+\b|第\s*\d+\s*期|\b(?:ii|iii|iv|v)\b)\s*$""",
            option = RegexOption.IGNORE_CASE,
        )

        /**
         * Strips trailing season/part/cour markers (e.g. "Season 2",
         * "2nd Season", "Part 2", "S2") so sources that only index the
         * base series title still return matches when the exact query
         * yields zero results.
         */
        private fun seasonFallbackQuery(query: String): String? {
            val trimmed = query.trim()
            val stripped = SEASON_SUFFIX_REGEX.replace(trimmed, "").trim()
            return stripped.takeIf { it.length >= 3 && !it.equals(trimmed, ignoreCase = true) }
        }
    }
}
