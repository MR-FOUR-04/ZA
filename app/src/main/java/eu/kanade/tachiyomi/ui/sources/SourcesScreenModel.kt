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
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.extension.anime.AnimeExtensionManager
import eu.kanade.tachiyomi.extension.anime.model.AnimeExtension
import eu.kanade.tachiyomi.extension.manga.MangaExtensionManager
import eu.kanade.tachiyomi.extension.manga.model.MangaExtension
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import mihon.domain.extension.manga.model.MangaContentWarning
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.domain.work.model.UnifiedSearchRules
import tachiyomi.domain.work.model.WorkType
import tachiyomi.source.local.entries.anime.LocalAnimeSource
import tachiyomi.source.local.entries.manga.LocalMangaSource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * The user's installed sources (anime and manga together) and the
 * extension catalog counts for the sources room. Loading and
 * failure here are independent from the stores below them: a store
 * problem never hides sources the user already has, and a sources
 * problem offers its own Retry.
 *
 * Browsing is tier-filtered with the same policy as unified search:
 * a manga source is browsable only when its extension's content
 * warning is enabled at the user's tier, and an NSFW anime source
 * only at the ALL tier. Installed sources the tier hides are never
 * silently dropped — [State.hiddenByTierCount] lets the room say
 * how many are hidden and offer the content setting. Extension
 * management (install/uninstall) stays unfiltered elsewhere.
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
    private val sourcePreferences: SourcePreferences = Injekt.get(),
    private val mangaExtensionManager: MangaExtensionManager = Injekt.get(),
    private val animeExtensionManager: AnimeExtensionManager = Injekt.get(),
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
        /** Package of the installed extension providing this source, if known. */
        val extensionPkgName: String? = null,
        /** Installed extension version, shown beside the language. */
        val extensionVersionName: String? = null,
    ) {
        /**
         * The user can remove this source's extension from the
         * sources room. Local sources are built in and stay;
         * a source whose extension is unknown (still loading,
         * or untrusted) offers no uninstall here.
         */
        val canUninstall: Boolean
            get() = !isLocal && extensionPkgName != null

        val key: String
            get() = "${if (isAnime) "anime" else "manga"}-$id"

        /**
         * The built-in local-files source. Locals are always
         * present and always browsable, so every "no sources"
         * diagnosis must ignore them and key on extension
         * sources alone.
         */
        val isLocal: Boolean
            get() = if (isAnime) id == LocalAnimeSource.ID else id == LocalMangaSource.ID
    }

    private var observeJob: Job? = null

    /**
     * Latest installed extensions per side, kept so an uninstall
     * tap (a source row, or an installed picker row that only
     * knows its package) resolves the exact extension object
     * the managers uninstall. Refreshed by the same flows that
     * build the room state, so a removed extension drops out
     * and its rows disappear with it.
     */
    @Volatile
    private var installedMangaExtensions: List<MangaExtension.Installed> = emptyList()

    @Volatile
    private var installedAnimeExtensions: List<AnimeExtension.Installed> = emptyList()

    init {
        observe()
    }

    /** Starts the sources observation again after a failure. */
    fun retry() {
        observeJob?.cancel()
        mutableState.update { it.copy(isLoading = true, error = false) }
        observe()
    }

    private fun observe() {
        observeJob = screenModelScope.launchIO {
            try {
                // Until both extension managers finish their first
                // load, warning lookups can miss sources that are
                // already registered. Fail-closed filtering still
                // applies, but the room stays in its loading state so
                // no hidden-by-tier notice or hero diagnosis flashes
                // on incomplete data.
                val extensionsReady = combine(
                    mangaExtensionManager.isInitialized,
                    animeExtensionManager.isInitialized,
                ) { mangaReady, animeReady -> mangaReady && animeReady }
                val roomState = combine(
                    getEnabledMangaSources.subscribe(),
                    getEnabledAnimeSources.subscribe(),
                    getMangaExtensions.subscribe(),
                    getAnimeExtensions.subscribe(),
                    sourcePreferences.mangaContentTierChanges(),
                ) { mangaSources, animeSources, mangaExtensions, animeExtensions, tier ->
                    // Same tier policy as unified search: both sides by
                    // extension content warning.
                    // Unknown warnings fail closed (hidden below the
                    // ALL tier) until the extension's warning lands;
                    // only the local sources are whitelisted.
                    // Per-source id guards: an id-throwing
                    // source drops out of the warnings map
                    // instead of killing this derivation. The
                    // browsable filter below already fails
                    // closed on a missing warning; the failure
                    // propagates into the hidden count so the
                    // hiding stays explained while a broken
                    // source is installed.
                    installedMangaExtensions =
                        mangaExtensions.installed + mangaExtensions.updates
                    installedAnimeExtensions =
                        animeExtensions.installed + animeExtensions.updates
                    // Source id -> its installed extension, so each
                    // row knows its package (uninstall) and version.
                    val mangaExtensionBySourceId = installedMangaExtensions
                        .flatMap { extension ->
                            extension.sources.mapNotNull { source ->
                                runCatching { source.id }.getOrNull()
                                    ?.let { it to extension }
                            }
                        }
                        .toMap()
                    val animeExtensionBySourceId = installedAnimeExtensions
                        .flatMap { extension ->
                            extension.sources.mapNotNull { source ->
                                runCatching { source.id }.getOrNull()
                                    ?.let { it to extension }
                            }
                        }
                        .toMap()
                    var mangaIdFailure = false
                    val mangaWarnings = (mangaExtensions.installed + mangaExtensions.updates)
                        .flatMap { extension ->
                            extension.sources.mapNotNull { source ->
                                val id = runCatching { source.id }.getOrNull()
                                if (id == null) {
                                    mangaIdFailure = true
                                }
                                id?.let { it to extension.contentWarning }
                            }
                        }
                        .toMap()
                    var animeIdFailure = false
                    val animeWarnings = (animeExtensions.installed + animeExtensions.updates)
                        .flatMap { extension ->
                            extension.sources.mapNotNull { source ->
                                val id = runCatching { source.id }.getOrNull()
                                if (id == null) {
                                    animeIdFailure = true
                                }
                                id?.let { it to extension.contentWarning }
                            }
                        }
                        .toMap()
                    val allSources = (
                        mangaSources.map { source ->
                            SourceItem(
                                id = source.id,
                                name = source.name,
                                lang = source.lang,
                                isAnime = false,
                                type = WorkType.fromSourceLanguage(source.lang),
                                isPinned = tachiyomi.domain.source.manga.model.Pin.Pinned in source.pin,
                                mangaSource = source,
                                extensionPkgName = mangaExtensionBySourceId[source.id]?.pkgName,
                                extensionVersionName = mangaExtensionBySourceId[source.id]
                                    ?.versionName,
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
                                    extensionPkgName = animeExtensionBySourceId[source.id]
                                        ?.pkgName,
                                    extensionVersionName = animeExtensionBySourceId[source.id]
                                        ?.versionName,
                                )
                            }
                        ).distinctBy { it.key }
                    val sources = allSources.filter { item ->
                        if (item.isAnime) {
                            UnifiedSearchRules.isAnimeSourceVisible(
                                warning = animeWarnings[item.id],
                                tier = tier,
                                isLocalSource = item.id == LocalAnimeSource.ID,
                            )
                        } else {
                            UnifiedSearchRules.isMangaSourceVisible(
                                warning = mangaWarnings[item.id],
                                tier = tier,
                                isLocalSource = item.id == LocalMangaSource.ID,
                            )
                        }
                    }
                    // Only sources the tier is known to hide are
                    // counted. A source whose warning has not landed
                    // yet is fail-closed out of the list, but the
                    // content setting is never blamed for it. Local
                    // sources carry no warning and never count.
                    // While an installed source's id read fails,
                    // a missing warning is no longer transient:
                    // it resolves NSFW (the same fail-closed
                    // reading the filter applies), so the count
                    // explains the hiding instead of dropping
                    // it silently.
                    val hiddenByTierCount = allSources.count { item ->
                        if (item.isLocal) {
                            false
                        } else if (item.isAnime) {
                            val warning = animeWarnings[item.id]
                                ?: MangaContentWarning.NSFW.takeIf { animeIdFailure }
                            warning != null && warning !in tier.enabledWarnings()
                        } else {
                            val warning = mangaWarnings[item.id]
                                ?: MangaContentWarning.NSFW.takeIf { mangaIdFailure }
                            warning != null && warning !in tier.enabledWarnings()
                        }
                    }
                    // Extension sources installed but not enabled
                    // (turned off, or kept out by the language
                    // setting): installed-extension source ids the
                    // enabled lists do not carry. Per side, so the
                    // hero can send an anime-only problem to the
                    // anime extensions, not the manga ones.
                    val enabledMangaIds = mangaSources.map { it.id }.toSet()
                    val enabledAnimeIds = animeSources.map { it.id }.toSet()
                    val disabledMangaExtensionCount = mangaWarnings.keys
                        .count { it !in enabledMangaIds }
                    val disabledAnimeExtensionCount = animeWarnings.keys
                        .count { it !in enabledAnimeIds }
                    State(
                        isLoading = false,
                        sources = sources,
                        hasEnabledExtensionSources = allSources.any { !it.isLocal },
                        disabledMangaExtensionCount = disabledMangaExtensionCount,
                        disabledAnimeExtensionCount = disabledAnimeExtensionCount,
                        hiddenByTierCount = hiddenByTierCount,
                        mangaAvailableCount = mangaExtensions.available.size,
                        mangaUpdatesCount = mangaExtensions.updates.size,
                        mangaUntrustedCount = mangaExtensions.untrusted.size,
                        animeAvailableCount = animeExtensions.available.size,
                        animeUpdatesCount = animeExtensions.updates.size,
                        animeUntrustedCount = animeExtensions.untrusted.size,
                    )
                }
                combine(roomState, extensionsReady) { state, ready ->
                    state.copy(
                        isLoading = !ready,
                        extensionsReady = ready,
                        hiddenByTierCount = if (ready) state.hiddenByTierCount else 0,
                        disabledMangaExtensionCount = if (ready) {
                            state.disabledMangaExtensionCount
                        } else {
                            0
                        },
                        disabledAnimeExtensionCount = if (ready) {
                            state.disabledAnimeExtensionCount
                        } else {
                            0
                        },
                    )
                }.collect { newState ->
                    mutableState.update { current ->
                        newState.copy(searchQuery = current.searchQuery)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                mutableState.update { it.copy(isLoading = false, error = true) }
            }
        }
    }

    fun search(query: String) {
        mutableState.update { it.copy(searchQuery = query) }
    }

    fun togglePin(source: SourceItem) {
        screenModelScope.launchIO {
            try {
                if (source.isAnime) {
                    source.animeSource?.let { toggleAnimeSourcePin.await(it) }
                } else {
                    source.mangaSource?.let { toggleMangaSourcePin.await(it) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The list refreshes from its flows; a failed pin
                // toggle simply leaves the pin as it was.
            }
        }
    }

    fun disableSource(source: SourceItem) {
        screenModelScope.launchIO {
            try {
                if (source.isAnime) {
                    toggleAnimeSource.await(source.id)
                } else {
                    toggleMangaSource.await(source.id)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The list refreshes from its flows; a failed toggle
                // simply leaves the source as it was.
            }
        }
    }

    /**
     * Uninstalls the extension behind an installed source row,
     * through the same extension managers the extension screens
     * use. The room and picker refresh from their flows once
     * the package is gone, and the source can be installed
     * again later from the picker above.
     */
    fun uninstallSource(source: SourceItem) {
        val pkgName = source.extensionPkgName ?: return
        uninstallExtension(pkgName, source.isAnime)
    }

    /** Uninstalls an installed extension by package (picker rows). */
    fun uninstallExtension(pkgName: String, isAnime: Boolean) {
        try {
            if (isAnime) {
                installedAnimeExtensions.firstOrNull { it.pkgName == pkgName }
                    ?.let { animeExtensionManager.uninstallExtension(it) }
            } else {
                installedMangaExtensions.firstOrNull { it.pkgName == pkgName }
                    ?.let { mangaExtensionManager.uninstallExtension(it) }
            }
        } catch (_: Exception) {
            // The list refreshes from its flows; a failed
            // uninstall simply leaves the source as it was.
        }
    }

    @Immutable
    data class State(
        val isLoading: Boolean = true,
        val error: Boolean = false,
        /**
         * Both extension managers finished their first load, so
         * content warnings are authoritative. Bounds the hero's
         * diagnosis-pending state the same way Discover bounds
         * its banner diagnosis.
         */
        val extensionsReady: Boolean = false,
        /** Installed sources the current content tier allows browsing. */
        val sources: List<SourceItem> = emptyList(),
        /**
         * An extension source is enabled, whether or not the tier
         * lets it browse. The local sources never count: they are
         * always present, so diagnoses keyed on "any source"
         * would never fire for a user with no extensions.
         */
        val hasEnabledExtensionSources: Boolean = false,
        /** Installed manga extension sources that are not enabled. */
        val disabledMangaExtensionCount: Int = 0,
        /** Installed anime extension sources that are not enabled. */
        val disabledAnimeExtensionCount: Int = 0,
        /** Installed sources the tier is known to hide; explained, never silent. */
        val hiddenByTierCount: Int = 0,
        val searchQuery: String = "",
        val mangaAvailableCount: Int = 0,
        val mangaUpdatesCount: Int = 0,
        val mangaUntrustedCount: Int = 0,
        val animeAvailableCount: Int = 0,
        val animeUpdatesCount: Int = 0,
        val animeUntrustedCount: Int = 0,
    ) {
        /**
         * An extension source can actually browse right now
         * (enabled and allowed by the tier). This — never "any
         * source", which the always-present locals would satisfy —
         * is what every hero diagnosis keys on.
         */
        val hasExtensionSources: Boolean
            get() = sources.any { !it.isLocal }

        /** Any extension source is installed, browsable or not. */
        val hasInstalledExtensionSources: Boolean
            get() = hasEnabledExtensionSources ||
                disabledMangaExtensionCount > 0 ||
                disabledAnimeExtensionCount > 0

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
