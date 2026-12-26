package eu.kanade.presentation.more.settings.screen.browse

import androidx.compose.runtime.Immutable
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.extension.anime.AnimeExtensionManager
import eu.kanade.tachiyomi.extension.anime.model.AnimeExtension
import eu.kanade.tachiyomi.extension.manga.MangaExtensionManager
import eu.kanade.tachiyomi.extension.manga.model.MangaExtension
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import logcat.LogPriority
import mihon.domain.communitystore.CommunityStoreCatalog
import mihon.domain.communitystore.CommunityStoreMatcher
import mihon.domain.communitystore.model.CommunityStore
import mihon.domain.extension.anime.interactor.GetAnimeExtensionStores
import mihon.domain.extension.manga.interactor.GetMangaExtensionStores
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.system.logcat
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * Backs the beginner-first sources room: one-tap "Download all
 * sources", per-store install, and per-extension install. Every
 * install runs in the app-scoped [DownloadAllManager], so leaving
 * the room never cancels work in flight; this model only derives
 * what the cards show. A store counts as done when every curated
 * extension the user's content tier allows from it is installed —
 * including the case where the tier allows nothing new but
 * installed extensions are hidden by the setting, which the card
 * explains instead of looping on a dead Install button.
 */
class CommunityStoresScreenModel(
    private val getAnimeExtensionStores: GetAnimeExtensionStores = Injekt.get(),
    private val getMangaExtensionStores: GetMangaExtensionStores = Injekt.get(),
    private val animeExtensionManager: AnimeExtensionManager = Injekt.get(),
    private val mangaExtensionManager: MangaExtensionManager = Injekt.get(),
    private val sourcePreferences: SourcePreferences = Injekt.get(),
) : StateScreenModel<CommunityStoresState>(CommunityStoresState.Loading) {

    private val backendApi: eu.kanade.tachiyomi.data.backend.VerseBackendApi = Injekt.get()

    // Latest snapshots from the managers, used to derive the per-store
    // extension lists and installed flags whenever any input changes.
    private var mangaAvailable: List<MangaExtension.Available> = emptyList()
    private var mangaInstalledPkgs: Set<String> = emptySet()
    private var mangaInstalledByPkg: Map<String, eu.kanade.tachiyomi.extension.manga.model.MangaExtension.Installed> =
        emptyMap()
    private var animeAvailable: List<AnimeExtension.Available> = emptyList()
    private var animeInstalledPkgs: Set<String> = emptySet()
    private var animeInstalledByPkg: Map<String, eu.kanade.tachiyomi.extension.anime.model.AnimeExtension.Installed> =
        emptyMap()
    private var enabledIdsSnapshot: Set<String> = emptySet()
    private var liveCuratedCatalog: List<eu.kanade.tachiyomi.data.backend.CuratedSourceDto> = emptyList()

    private var observeJobs: List<Job> = emptyList()
    private var countJob: Job? = null

    init {
        observe()
        refreshCuratedCatalog()
    }

    fun retry() {
        mutableState.value = CommunityStoresState.Loading
        observeJobs.forEach { it.cancel() }
        observeJobs = emptyList()
        DownloadAllManager.clearFetchedSides()
        observe()
        refreshCuratedCatalog()
    }

    private fun observe() {
        if (observeJobs.isNotEmpty()) return
        observeJobs = listOf(
            screenModelScope.launchIO {
                try {
                    combine(
                        getAnimeExtensionStores.subscribe(),
                        getMangaExtensionStores.subscribe(),
                    ) { animeStores, mangaStores ->
                        CommunityStoreMatcher.enabledIds(
                            CommunityStoreCatalog.entries,
                            animeStores,
                            mangaStores,
                        )
                    }.collect { enabledIds ->
                        enabledIdsSnapshot = enabledIds
                        refreshDerived()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    if (state.value is CommunityStoresState.Loading) {
                        mutableState.value = CommunityStoresState.Error
                    }
                }
            },
            screenModelScope.launchIO {
                try {
                    combine(
                        mangaExtensionManager.availableExtensionsFlow,
                        mangaExtensionManager.installedExtensionsFlow,
                        animeExtensionManager.availableExtensionsFlow,
                        animeExtensionManager.installedExtensionsFlow,
                    ) { mangaAvail, mangaInstalled, animeAvail, animeInstalled ->
                        mangaAvailable = mangaAvail
                        mangaInstalledPkgs = mangaInstalled.map { it.pkgName }.toSet()
                        mangaInstalledByPkg = mangaInstalled.associateBy { it.pkgName }
                        animeAvailable = animeAvail
                        animeInstalledPkgs = animeInstalled.map { it.pkgName }.toSet()
                        animeInstalledByPkg = animeInstalled.associateBy { it.pkgName }
                    }.collect { refreshDerived() }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    if (state.value is CommunityStoresState.Loading) {
                        mutableState.value = CommunityStoresState.Error
                    }
                }
            },
            // One content setting drives both sides; when it changes,
            // every store list and the download-all count follow.
            screenModelScope.launchIO {
                try {
                    sourcePreferences.mangaContentTierChanges().collect { refreshDerived() }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // The tier row still works; lists refresh on the next input.
                }
            },
            // Install work lives in the app-scoped manager; this
            // screen only mirrors it.
            // Mirror collectors carry the same guard as the
            // collectors above: a derivation failure surfaces as
            // the Error state while loading, and as a logged
            // no-op afterwards, never as a crash.
            screenModelScope.launchIO {
                try {
                    combine(
                        DownloadAllManager.progress,
                        DownloadAllManager.summary,
                        DownloadAllManager.installingPkgs,
                        DownloadAllManager.plannedPkgs,
                    ) { progress, summary, installingPkgs, plannedPkgs ->
                        DownloadMirror(progress, summary, installingPkgs, plannedPkgs)
                    }.collect { mirror ->
                        updateSuccessState {
                            it.copy(
                                downloadAll = mirror.progress,
                                downloadSummary = mirror.summary,
                                managerInstallingPkgs = mirror.installingPkgs,
                                plannedPkgs = mirror.plannedPkgs,
                            )
                        }
                        if (mirror.progress == null && mirror.summary != null) refreshDerived()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logcat(LogPriority.ERROR, e) { "Download progress mirror failed" }
                    if (state.value is CommunityStoresState.Loading) {
                        mutableState.value = CommunityStoresState.Error
                    }
                }
            },
            screenModelScope.launchIO {
                try {
                    DownloadAllManager.installingStoreIds.collect { ids ->
                        updateSuccessState { it.copy(installingStoreIds = ids) }
                        refreshDerived()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logcat(LogPriority.ERROR, e) { "Installing-stores mirror failed" }
                    if (state.value is CommunityStoresState.Loading) {
                        mutableState.value = CommunityStoresState.Error
                    }
                }
            },
            screenModelScope.launchIO {
                try {
                    DownloadAllManager.enablingIds.collect { ids ->
                        updateSuccessState { it.copy(enablingIds = ids) }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logcat(LogPriority.ERROR, e) { "Enabling-stores mirror failed" }
                }
            },
            screenModelScope.launchIO {
                try {
                    DownloadAllManager.fetchingStoreIds.collect { ids ->
                        updateSuccessState { it.copy(fetchingStoreIds = ids) }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logcat(LogPriority.ERROR, e) { "Fetching-stores mirror failed" }
                }
            },
            screenModelScope.launchIO {
                try {
                    DownloadAllManager.failedPkgs.collect { pkgs ->
                        updateSuccessState { it.copy(failedExtensionPkgs = pkgs) }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logcat(LogPriority.ERROR, e) { "Failed-packages mirror failed" }
                }
            },
            screenModelScope.launchIO {
                try {
                    DownloadAllManager.failures.collect { failures ->
                        updateSuccessState { it.copy(failures = failures) }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logcat(LogPriority.ERROR, e) { "Failures mirror failed" }
                }
            },
            screenModelScope.launchIO {
                try {
                    DownloadAllManager.fetchedSides.collect { refreshDerived() }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logcat(LogPriority.ERROR, e) { "Fetched-sides mirror failed" }
                    if (state.value is CommunityStoresState.Loading) {
                        mutableState.value = CommunityStoresState.Error
                    }
                }
            },
            screenModelScope.launchIO {
                try {
                    DownloadAllManager.fetchSide(CommunityStore.Side.MANGA)
                    DownloadAllManager.fetchSide(CommunityStore.Side.ANIME)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    if (state.value is CommunityStoresState.Loading) {
                        mutableState.value = CommunityStoresState.Error
                    }
                }
            },
        )
    }

    private data class DownloadMirror(
        val progress: DownloadAllProgress?,
        val summary: DownloadSummary?,
        val installingPkgs: Set<String>,
        val plannedPkgs: Set<String>,
    )

    private var coreCatalogsSynced = false

    /**
     * Auto-registers ONLY our two curated Worker repos (verse-manga & verse-anime)
     * so users never receive thousands of unfiltered third-party extensions.
     */
    fun ensureCoreCatalogsSynced() {
        if (coreCatalogsSynced) return
        coreCatalogsSynced = true
        val coreIds = setOf(CommunityStoreCatalog.verseManga.id, CommunityStoreCatalog.verseAnime.id)
        screenModelScope.launchIO {
            try {
                CommunityStoreCatalog.entries
                    .filter { it.id in coreIds && it.id !in enabledIdsSnapshot }
                    .forEach { entry ->
                        DownloadAllManager.enableStoreOnly(entry, enabledIdsSnapshot)
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Non-fatal: already-enabled stores still populate the picker.
            }
        }
    }

    /**
     * Fetches GET /api/sources/catalog fresh (no stale cache) and triggers a background
     * repo index sync so admin panel edits are immediately visible and installable.
     */
    fun refreshCuratedCatalog() {
        screenModelScope.launchIO {
            try {
                val fresh = backendApi.getCuratedSourcesCatalog()
                if (!fresh.isNullOrEmpty()) {
                    liveCuratedCatalog = fresh
                    refreshDerived()
                }
                DownloadAllManager.fetchSide(CommunityStore.Side.MANGA)
                DownloadAllManager.fetchSide(CommunityStore.Side.ANIME)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Keep existing catalog if offline.
            }
        }
    }

    /** Rebuilds per-store extension lists and store states from the snapshots. */
    private fun refreshDerived() {
        val fetchedSides = DownloadAllManager.fetchedSides.value
        val storeExtensions = CommunityStoreCatalog.entries.associate { entry ->
            entry.id to extensionsFor(entry)
        }
        val catalogSources = buildCatalogSources()
        // Beginner-facing progress counts the recommended set, not
        // the store's whole catalog ("12 of 800" reads unfinished).
        val curatedCounts = CommunityStoreCatalog.entries.associate { entry ->
            val members = curatedMembersFor(entry)
            entry.id to CuratedStoreCount(
                installed = members.count { it.installed },
                total = members.size,
            )
        }
        val tierEmptyStores = mutableSetOf<String>()
        val emptyFetchStores = mutableSetOf<String>()
        val loadingStores = mutableSetOf<String>()
        val installedStores = mutableSetOf<String>()
        CommunityStoreCatalog.entries
            .filter { it.id in enabledIdsSnapshot }
            .forEach { entry ->
                val fetchedCount = fetchedCountFor(entry)
                val allowed = storeExtensions[entry.id].orEmpty()
                when {
                    entry.side !in fetchedSides -> loadingStores += entry.id

                    fetchedCount == 0 -> emptyFetchStores += entry.id

                    allowed.isEmpty() -> {
                        // The store loaded, but the content setting
                        // allows nothing from it: explain, don't loop.
                        tierEmptyStores += entry.id
                        installedStores += entry.id
                    }

                    else -> {
                        val members = curatedMembersFor(entry)
                        when {
                            members.isEmpty() -> tierEmptyStores += entry.id
                            members.all { it.installed } -> installedStores += entry.id
                        }
                    }
                }
            }
        mutableState.update { state ->
            when (state) {
                CommunityStoresState.Loading -> CommunityStoresState.Success(
                    enabledIds = enabledIdsSnapshot,
                    installedStoreIds = installedStores,
                    tierEmptyStoreIds = tierEmptyStores,
                    emptyFetchStoreIds = emptyFetchStores,
                    loadingStoreIds = loadingStores,
                    storeExtensions = storeExtensions,
                    catalogSources = catalogSources,
                    curatedCounts = curatedCounts,
                    downloadAll = DownloadAllManager.progress.value,
                    downloadSummary = DownloadAllManager.summary.value,
                    managerInstallingPkgs = DownloadAllManager.installingPkgs.value,
                    plannedPkgs = DownloadAllManager.plannedPkgs.value,
                    installingStoreIds = DownloadAllManager.installingStoreIds.value,
                    enablingIds = DownloadAllManager.enablingIds.value,
                    fetchingStoreIds = DownloadAllManager.fetchingStoreIds.value,
                    failedExtensionPkgs = DownloadAllManager.failedPkgs.value,
                    failures = DownloadAllManager.failures.value,
                )

                is CommunityStoresState.Success -> state.copy(
                    enabledIds = enabledIdsSnapshot,
                    installedStoreIds = installedStores,
                    tierEmptyStoreIds = tierEmptyStores,
                    emptyFetchStoreIds = emptyFetchStores,
                    loadingStoreIds = loadingStores,
                    storeExtensions = storeExtensions,
                    catalogSources = catalogSources,
                    curatedCounts = curatedCounts,
                )

                CommunityStoresState.Error -> state
            }
        }
        schedulePlanCount()
    }

    private fun buildCatalogSources(): List<LanguageSourceItem> {
        val curated = liveCuratedCatalog
        if (curated.isNotEmpty()) {
            return curated.mapNotNull { dto ->
                val isAnime = dto.mediaType.equals("anime", ignoreCase = true)
                val lang = dto.displayLang.trim().lowercase()
                // Rule: Korean is strictly for manga (manhwa) ONLY
                if (lang == "ko" && isAnime) return@mapNotNull null
                val side = if (isAnime) CommunityStore.Side.ANIME else CommunityStore.Side.MANGA
                val store = if (isAnime) CommunityStoreCatalog.verseAnime else CommunityStoreCatalog.verseManga
                val installed = if (isAnime) dto.pkg in animeInstalledPkgs else dto.pkg in mangaInstalledPkgs
                val hasUpdate = if (isAnime) {
                    val inst = animeInstalledByPkg[dto.pkg]
                    inst != null && (inst.hasUpdate || (dto.code > 0L && dto.code > inst.versionCode))
                } else {
                    val inst = mangaInstalledByPkg[dto.pkg]
                    inst != null && (inst.hasUpdate || (dto.code > 0L && dto.code > inst.versionCode))
                }
                LanguageSourceItem(
                    pkgName = dto.pkg,
                    name = dto.name,
                    iconUrl = dto.iconUrl,
                    lang = lang,
                    side = side,
                    store = store,
                    installed = installed,
                    hasUpdate = hasUpdate,
                    sortOrder = dto.sortOrder,
                )
            }
        }

        val seenPkgs = mutableSetOf<String>()
        val items = mutableListOf<LanguageSourceItem>()
        val publicStores = listOf(CommunityStoreCatalog.verseManga, CommunityStoreCatalog.verseAnime)

        // Manga / Manhwa / Manhua sources (strictly safe, curated AR 10 / EN 20)
        val filteredManga = eu.kanade.tachiyomi.extension.util.SafeExtensionFilter.filterMangaList(
            mangaAvailable.filter { !it.isNsfw },
        )
        for (extension in filteredManga) {
            val installed = extension.pkgName in mangaInstalledPkgs
            val inst = mangaInstalledByPkg[extension.pkgName]
            val hasUpdate = inst != null && (inst.hasUpdate || extension.versionCode > inst.versionCode)
            val store = publicStores.firstOrNull {
                it.side == CommunityStore.Side.MANGA && belongsTo(extension, it)
            } ?: continue
            if (!seenPkgs.add(extension.pkgName)) continue
            items.add(
                LanguageSourceItem(
                    pkgName = extension.pkgName,
                    name = extension.name,
                    iconUrl = extension.iconUrl,
                    lang = extension.lang.trim().lowercase().ifBlank { "all" },
                    side = CommunityStore.Side.MANGA,
                    store = store,
                    installed = installed,
                    hasUpdate = hasUpdate,
                ),
            )
        }

        // Anime sources (strictly safe, curated AR 10 / EN 20, no AniList tracker or junk)
        val filteredAnime = eu.kanade.tachiyomi.extension.util.SafeExtensionFilter.filterAnimeList(
            animeAvailable.filter { !it.isNsfw },
        )
        for (extension in filteredAnime) {
            val installed = extension.pkgName in animeInstalledPkgs
            val inst = animeInstalledByPkg[extension.pkgName]
            val hasUpdate = inst != null && (inst.hasUpdate || extension.versionCode > inst.versionCode)
            val store = publicStores.firstOrNull {
                it.side == CommunityStore.Side.ANIME && belongsTo(extension, it)
            } ?: continue
            if (!seenPkgs.add(extension.pkgName)) continue
            items.add(
                LanguageSourceItem(
                    pkgName = extension.pkgName,
                    name = extension.name,
                    iconUrl = extension.iconUrl,
                    lang = extension.lang.trim().lowercase().ifBlank { "all" },
                    side = CommunityStore.Side.ANIME,
                    store = store,
                    installed = installed,
                    hasUpdate = hasUpdate,
                ),
            )
        }

        return items.sortedWith(
            compareByDescending<LanguageSourceItem> { it.installed }
                .thenBy { it.name.lowercase() },
        )
    }

    /** Recomputes the exact pre-tap download-all total from the snapshots. */
    private fun schedulePlanCount() {
        if (state.value !is CommunityStoresState.Success) return
        countJob?.cancel()
        countJob = screenModelScope.launchIO {
            try {
                val plan = DownloadAllManager.countPlan(
                    enabledIds = enabledIdsSnapshot,
                    mangaAvailable = mangaAvailable,
                    animeAvailable = animeAvailable,
                    mangaInstalledPkgs = mangaInstalledPkgs,
                    animeInstalledPkgs = animeInstalledPkgs,
                )
                updateSuccessState {
                    it.copy(
                        downloadAllCount = plan.extensions,
                        downloadAllStoreCount = plan.stores,
                        downloadAllCountComplete = plan.complete,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Keep the non-count wording instead of a wrong number.
                updateSuccessState { it.copy(downloadAllCountComplete = false) }
            }
        }
    }

    private fun fetchedCountFor(entry: CommunityStore): Int {
        return when (entry.side) {
            CommunityStore.Side.MANGA -> mangaAvailable.count { belongsTo(it, entry) }
            CommunityStore.Side.ANIME -> animeAvailable.count { belongsTo(it, entry) }
        }
    }

    private fun curatedMembersFor(entry: CommunityStore): List<StoreExtensionItem> {
        return when (entry.side) {
            CommunityStore.Side.MANGA ->
                DownloadAllManager
                    .curatedMangaMembers(mangaAvailable, entry)
                    .map {
                        StoreExtensionItem(
                            pkgName = it.pkgName,
                            name = it.name,
                            iconUrl = it.iconUrl,
                            installed = it.pkgName in mangaInstalledPkgs,
                        )
                    }

            CommunityStore.Side.ANIME ->
                DownloadAllManager
                    .curatedAnimeMembers(animeAvailable, entry)
                    .filterNot {
                        mihon.domain.extension.NonAnimeExtensionFilter.isNonAnimeJunk(it.name, it.pkgName)
                    }
                    .map {
                        StoreExtensionItem(
                            pkgName = it.pkgName,
                            name = it.name,
                            iconUrl = it.iconUrl,
                            installed = it.pkgName in animeInstalledPkgs,
                        )
                    }
        }
    }

    private fun belongsTo(extension: MangaExtension.Available, entry: CommunityStore): Boolean {
        return CommunityStoreMatcher.extensionBelongsTo(
            entry = entry,
            storeIndexUrl = extension.store.indexUrl,
            storeExtensionListUrl = extension.store.extensionListUrl,
            storeSigningKey = extension.store.signingKey,
        )
    }

    private fun belongsTo(extension: AnimeExtension.Available, entry: CommunityStore): Boolean {
        return CommunityStoreMatcher.extensionBelongsTo(
            entry = entry,
            storeIndexUrl = extension.store.indexUrl,
            storeExtensionListUrl = extension.store.extensionListUrl,
            storeSigningKey = extension.store.signingKey,
        )
    }

    private fun extensionsFor(entry: CommunityStore): List<StoreExtensionItem> {
        return when (entry.side) {
            CommunityStore.Side.MANGA -> {
                val allowedWarnings = sourcePreferences.mangaContentTier().enabledWarnings()
                mangaAvailable
                    .filter { belongsTo(it, entry) }
                    .filter { it.pkgName in mangaInstalledPkgs || it.contentWarning in allowedWarnings }
                    .map { extension ->
                        val installed = extension.pkgName in mangaInstalledPkgs
                        StoreExtensionItem(
                            pkgName = extension.pkgName,
                            name = extension.name,
                            iconUrl = extension.iconUrl,
                            installed = installed,
                            hiddenByTier = installed &&
                                extension.contentWarning !in allowedWarnings,
                        )
                    }
            }

            CommunityStore.Side.ANIME -> {
                val allowedWarnings = sourcePreferences.mangaContentTier().enabledWarnings()
                animeAvailable
                    .filter { belongsTo(it, entry) }
                    .filterNot {
                        mihon.domain.extension.NonAnimeExtensionFilter.isNonAnimeJunk(it.name, it.pkgName)
                    }
                    .filter { it.pkgName in animeInstalledPkgs || it.contentWarning in allowedWarnings }
                    .map { extension ->
                        val installed = extension.pkgName in animeInstalledPkgs
                        StoreExtensionItem(
                            pkgName = extension.pkgName,
                            name = extension.name,
                            iconUrl = extension.iconUrl,
                            installed = installed,
                            hiddenByTier = installed &&
                                extension.contentWarning !in allowedWarnings,
                        )
                    }
            }
        }.sortedWith(
            compareByDescending<StoreExtensionItem> { it.installed }
                .thenBy { it.name.lowercase() },
        )
    }

    /**
     * One tap: enable every recommended store, then install its
     * curated extensions. The run itself is app-scoped (see
     * [DownloadAllManager]); this only starts it.
     */
    fun downloadAll() {
        val state = state.value as? CommunityStoresState.Success ?: return
        if (state.downloadAll != null) return
        // Install-permission pre-flight: with a system
        // installer selected and the install-unknown-apps
        // grant missing, the run would prompt (or fail)
        // per extension. Ask once, up front, instead: the
        // dialog sends the user to the grant screen, and
        // the next tap starts the run.
        if (DownloadAllManager.installPermissionMissing()) {
            updateSuccessState { it.copy(installPermissionNeeded = true) }
            return
        }
        updateSuccessState { it.copy(installPermissionNeeded = false) }
        DownloadAllManager.start(state.enabledIds)
    }

    /** Dismisses the install-permission pre-flight dialog. */
    fun dismissInstallPermissionNeeded() {
        updateSuccessState { it.copy(installPermissionNeeded = false) }
    }

    /** Stops the running download-all; installed sources stay. */
    fun cancelDownloadAll() {
        DownloadAllManager.cancelDownloadAll()
    }

    /** Install one store in the app scope; see [DownloadAllManager.installStore]. */
    fun installStore(entry: CommunityStore) {
        if (state.value !is CommunityStoresState.Success) return
        // Same pre-flight as download-all: one grant flow
        // up front, never a prompt storm per extension.
        if (DownloadAllManager.installPermissionMissing()) {
            updateSuccessState { it.copy(installPermissionNeeded = true) }
            return
        }
        updateSuccessState { it.copy(installPermissionNeeded = false) }
        DownloadAllManager.installStore(entry, enabledIdsSnapshot)
    }

    /** Stops one store's running install; installed sources stay. */
    fun cancelStoreRun(entry: CommunityStore) {
        DownloadAllManager.cancelStoreRun(entry)
    }

    /** Enable a store without installing; see [DownloadAllManager.enableStoreOnly]. */
    fun enableStoreOnly(entry: CommunityStore) {
        if (state.value !is CommunityStoresState.Success) return
        DownloadAllManager.enableStoreOnly(entry, enabledIdsSnapshot)
    }

    /** Re-fetch one store's side; see [DownloadAllManager.retryStore]. */
    fun retryStore(entry: CommunityStore) {
        if (state.value !is CommunityStoresState.Success) return
        DownloadAllManager.retryStore(entry)
    }

    /** Install a single extension; see [DownloadAllManager.installExtension]. */
    fun installExtension(entry: CommunityStore, pkgName: String) {
        if (state.value !is CommunityStoresState.Success) return
        if (DownloadAllManager.installPermissionMissing()) {
            updateSuccessState { it.copy(installPermissionNeeded = true) }
            return
        }
        updateSuccessState { it.copy(installPermissionNeeded = false) }
        DownloadAllManager.installExtension(entry, pkgName, enabledIdsSnapshot)
    }

    fun updateExtension(item: LanguageSourceItem) {
        if (state.value !is CommunityStoresState.Success) return
        if (DownloadAllManager.installPermissionMissing()) {
            updateSuccessState { it.copy(installPermissionNeeded = true) }
            return
        }
        updateSuccessState { it.copy(installPermissionNeeded = false) }
        if (item.side == CommunityStore.Side.ANIME) {
            val inst = animeInstalledByPkg[item.pkgName]
            if (inst != null && inst.hasUpdate) {
                animeExtensionManager.updateExtension(inst)
                return
            }
        } else {
            val inst = mangaInstalledByPkg[item.pkgName]
            if (inst != null && inst.hasUpdate) {
                mangaExtensionManager.updateExtension(inst)
                return
            }
        }
        DownloadAllManager.installExtension(item.store, item.pkgName, enabledIdsSnapshot)
    }

    fun updateAllOutdatedSources() {
        val current = state.value as? CommunityStoresState.Success ?: return
        if (DownloadAllManager.installPermissionMissing()) {
            updateSuccessState { it.copy(installPermissionNeeded = true) }
            return
        }
        updateSuccessState { it.copy(installPermissionNeeded = false) }
        current.catalogSources
            .filter { it.hasUpdate }
            .forEach { item -> updateExtension(item) }
    }

    /**
     * Cancel one in-flight extension install from its row;
     * see [DownloadAllManager.cancelExtensionInstall].
     */
    fun cancelExtensionInstall(pkgName: String) {
        DownloadAllManager.cancelExtensionInstall(pkgName)
    }

    fun dismissDownloadSummary() {
        DownloadAllManager.dismissSummary()
    }

    private inline fun updateSuccessState(
        func: (CommunityStoresState.Success) -> CommunityStoresState.Success,
    ) {
        mutableState.update {
            when (it) {
                CommunityStoresState.Loading -> it
                is CommunityStoresState.Success -> func(it)
                CommunityStoresState.Error -> it
            }
        }
    }
}

sealed interface EnableResult {
    data object Success : EnableResult
    data class Failed(val failure: EnableFailure) : EnableResult
}

sealed interface EnableFailure {
    /** Raw detail stays available for the Details section only. */
    data class Network(val message: String) : EnableFailure
    data object InstallFailed : EnableFailure
}

@Immutable
data class DownloadAllProgress(
    val phase: Phase,
    val total: Int,
    val done: Int,
    val currentName: String?,
) {
    enum class Phase { ENABLING, INSTALLING }

    val percent: Int
        get() = if (total <= 0) 0 else done * 100 / total
}

/**
 * A finished run's accounting, frozen at emit time: each
 * package counts as its claim settled it when the summary
 * was written. Rows are live and reconcile afterwards — a
 * package that lands after the emit (a LEGACY prompt
 * tapped late, a service settle racing Stop) shows
 * installed on its row and loses any failed mark through
 * reconciliation, while this summary keeps its at-emit
 * count. The two can therefore differ by a late landing;
 * that is the summary being a record of the run, not a
 * live recount, and it is deliberate: recounting would
 * rewrite history the user already read.
 */
@Immutable
data class DownloadSummary(
    val installed: Int,
    val failed: Int,
    val stopped: Boolean = false,
    /** Targets not installed because the content setting was lowered mid-run. */
    val skippedByContentSetting: Int = 0,
    /**
     * The run itself failed before any install was attempted
     * (store enabling or fetching): reported as a run error,
     * never folded into the failed-package count.
     */
    val runError: Boolean = false,
)

/** Progress toward one store's recommended set; the beginner-facing denominator. */
@Immutable
data class CuratedStoreCount(
    val installed: Int,
    val total: Int,
)

/** One extension row inside a store card: name + install state only. */
@Immutable
data class StoreExtensionItem(
    val pkgName: String,
    val name: String,
    val iconUrl: String,
    val installed: Boolean,
    /** Installed, but the current content setting hides it. */
    val hiddenByTier: Boolean = false,
)

/** One extension row in the Language-First Source Picker. */
@Immutable
data class LanguageSourceItem(
    val pkgName: String,
    val name: String,
    val iconUrl: String,
    val lang: String,
    val side: CommunityStore.Side,
    val store: CommunityStore,
    val installed: Boolean,
    val hasUpdate: Boolean = false,
    val sortOrder: Int = 100,
)

sealed class CommunityStoresState {

    @Immutable
    data object Loading : CommunityStoresState()

    @Immutable
    data object Error : CommunityStoresState()

    @Immutable
    data class Success(
        val enabledIds: Set<String> = emptySet(),
        val installedStoreIds: Set<String> = emptySet(),
        val enablingIds: Set<String> = emptySet(),
        val installingStoreIds: Set<String> = emptySet(),
        val fetchingStoreIds: Set<String> = emptySet(),
        val loadingStoreIds: Set<String> = emptySet(),
        val emptyFetchStoreIds: Set<String> = emptySet(),
        val tierEmptyStoreIds: Set<String> = emptySet(),
        val failures: Map<String, EnableFailure> = emptyMap(),
        val downloadAll: DownloadAllProgress? = null,
        val downloadSummary: DownloadSummary? = null,
        val downloadAllCount: Int? = null,
        val downloadAllStoreCount: Int = 0,
        val downloadAllCountComplete: Boolean = false,
        val storeExtensions: Map<String, List<StoreExtensionItem>> = emptyMap(),
        val catalogSources: List<LanguageSourceItem> = emptyList(),
        val curatedCounts: Map<String, CuratedStoreCount> = emptyMap(),
        val managerInstallingPkgs: Set<String> = emptySet(),
        val plannedPkgs: Set<String> = emptySet(),
        val failedExtensionPkgs: Set<String> = emptySet(),
        /**
         * A bulk run was tapped while the selected system
         * installer lacks the install-unknown-apps grant:
         * the run waits for the one up-front grant flow.
         */
        val installPermissionNeeded: Boolean = false,
    ) : CommunityStoresState() {
        /** Extensions installing right now, from any flow. */
        val allInstallingPkgs: Set<String>
            get() = managerInstallingPkgs
    }
}
