package eu.kanade.tachiyomi.ui.browse.anime.extension

import android.app.Application
import androidx.compose.runtime.Immutable
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import dev.icerock.moko.resources.StringResource
import eu.kanade.domain.base.BasePreferences
import eu.kanade.domain.extension.anime.interactor.GetAnimeExtensionsByType
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.presentation.components.SEARCH_DEBOUNCE_MILLIS
import eu.kanade.presentation.more.settings.screen.browse.DownloadAllManager
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import eu.kanade.tachiyomi.extension.InstallStep
import eu.kanade.tachiyomi.extension.anime.AnimeExtensionManager
import eu.kanade.tachiyomi.extension.anime.model.AnimeExtension
import eu.kanade.tachiyomi.util.system.LocaleHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import logcat.LogPriority
import mihon.domain.communitystore.StoreTrustMatcher
import mihon.domain.communitystore.model.CommunityStore
import mihon.domain.extension.StoreFetchFailure
import mihon.domain.extension.anime.interactor.AddAnimeExtensionStore
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.system.logcat
import tachiyomi.i18n.MR
import tachiyomi.i18n.ext_installed
import tachiyomi.i18n.ext_updates_pending
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import kotlin.time.Duration.Companion.seconds

class AnimeExtensionsScreenModel(
    preferences: SourcePreferences = Injekt.get(),
    basePreferences: BasePreferences = Injekt.get(),
    private val extensionManager: AnimeExtensionManager = Injekt.get(),
    private val getExtensions: GetAnimeExtensionsByType = Injekt.get(),
    private val addExtensionStore: AddAnimeExtensionStore = Injekt.get(),
) : StateScreenModel<AnimeExtensionsScreenModel.State>(State()) {

    private val currentDownloads = MutableStateFlow<Map<String, InstallStep>>(hashMapOf())

    // Which claim wrote each package's download state, so a
    // non-owner finishing its wait can never wipe the state
    // the owner is still driving (and vice versa): removal
    // only happens for the claim that last wrote the entry.
    private val downloadStateLock = Any()
    private val downloadStateClaims = mutableMapOf<String, DownloadAllManager.InstallClaim>()

    // Owner claims taken by this screen, so a user Cancel can
    // settle the claim directly instead of depending on the
    // install flow ever emitting again.
    private val ownerClaims = mutableMapOf<String, DownloadAllManager.InstallClaim>()

    // The owner claim's last emitted step per package. A user
    // Cancel can settle the claim before the installed-
    // extensions flow reflects an Installed step that already
    // emitted; the cancel path consults this so a landed
    // package is never settled as not installed.
    private val lastOwnerSteps = mutableMapOf<String, InstallStep>()

    // Packages the user cancelled from this screen whose owner
    // collect has not settled yet: their settle records no
    // failure, whichever path releases the claim first.
    private val userCancelledPkgs = mutableSetOf<String>()

    init {
        val context = Injekt.get<Application>()
        val extensionMapper: (Map<String, InstallStep>) -> ((AnimeExtension) -> AnimeExtensionUiModel.Item) = { map ->
            {
                AnimeExtensionUiModel.Item(it, map[it.pkgName] ?: InstallStep.Idle)
            }
        }
        val queryFilter: (String) -> ((AnimeExtension) -> Boolean) = { query ->
            filter@{ extension ->
                if (query.isEmpty()) return@filter true
                query.split(",").any { _input ->
                    val input = _input.trim()
                    if (input.isEmpty()) return@any false
                    // Source name/url/id reads are extension
                    // code (the home URL can be computed): an
                    // unreadable source simply does not match
                    // instead of crashing the extensions screen.
                    fun sourceMatches(name: () -> String, url: () -> String?, id: () -> Long): Boolean {
                        return runCatching {
                            name().contains(input, ignoreCase = true) ||
                                url()?.contains(input, ignoreCase = true) == true ||
                                id() == input.toLongOrNull()
                        }.getOrDefault(false)
                    }
                    when (extension) {
                        is AnimeExtension.Available -> {
                            extension.sources.any {
                                sourceMatches({ it.name }, { it.baseUrl }, { it.id })
                            } ||
                                extension.name.contains(input, ignoreCase = true)
                        }

                        is AnimeExtension.Installed -> {
                            extension.sources.any { source ->
                                sourceMatches(
                                    { source.name },
                                    { (source as? AnimeHttpSource)?.getHomeUrl() },
                                    { source.id },
                                )
                            } ||
                                extension.name.contains(input, ignoreCase = true)
                        }

                        is AnimeExtension.Failed -> extension.name.contains(
                            input,
                            ignoreCase = true,
                        )

                        is AnimeExtension.Untrusted -> extension.name.contains(
                            input,
                            ignoreCase = true,
                        )
                    }
                }
            }
        }

        screenModelScope.launchIO {
            try {
                combine(
                    state.map { it.searchQuery }.distinctUntilChanged().debounce(SEARCH_DEBOUNCE_MILLIS),
                    currentDownloads,
                    getExtensions.subscribe(),
                    extensionManager.storeFetchFailures,
                ) { query, downloads, extensions, storeFailures ->
                    val (_updates, _installed, _available, _untrusted) = extensions
                    val searchQuery = query ?: ""

                    val itemsGroups: ItemGroups = mutableMapOf()

                    val updates = _updates.filter(queryFilter(searchQuery)).map(
                        extensionMapper(downloads),
                    )
                    if (updates.isNotEmpty()) {
                        itemsGroups[AnimeExtensionUiModel.Header.Resource(MR.strings.ext_updates_pending)] = updates
                    }

                    val installed = _installed.filter(queryFilter(searchQuery)).map(
                        extensionMapper(downloads),
                    )
                    val untrusted = _untrusted.filter(queryFilter(searchQuery)).map(
                        extensionMapper(downloads),
                    )
                    // Failed-to-load extensions sit with the installed
                    // ones: visible with their reason, never missing.
                    val failed = extensions.failed.filter(queryFilter(searchQuery)).map(
                        extensionMapper(downloads),
                    )
                    if (installed.isNotEmpty() || untrusted.isNotEmpty() || failed.isNotEmpty()) {
                        val installedHeader =
                            AnimeExtensionUiModel.Header.Resource(MR.strings.ext_installed)
                        itemsGroups[installedHeader] = installed + untrusted + failed
                    }

                    val languagesWithExtensions = _available
                        .filter { !mihon.domain.extension.NonAnimeExtensionFilter.isNonAnimeJunk(it.name, it.pkgName) }
                        .filter(queryFilter(searchQuery))
                        // Group by the normalized code so "en " and "en"
                        // share one section instead of two "English" rows.
                        .groupBy { it.lang.trim().lowercase() }
                        .toSortedMap(LocaleHelper.comparator)
                        .map { (lang, exts) ->
                            AnimeExtensionUiModel.Header.Text(
                                LocaleHelper.getSourceDisplayName(lang, context),
                            ) to exts.map(extensionMapper(downloads))
                        }

                    if (languagesWithExtensions.isNotEmpty()) {
                        itemsGroups.putAll(languagesWithExtensions)
                    }

                    Triple(itemsGroups, extensions, storeFailures)
                }
                    .collectLatest { (itemsGroups, extensions, storeFailures) ->
                        mutableState.update { state ->
                            state.copy(
                                isLoading = false,
                                items = itemsGroups,
                                availableCount = extensions.available.size,
                                hiddenByContentFilter = extensions.hiddenByContentFilter,
                                hiddenByLanguage = extensions.hiddenByLanguage,
                                storeFailures = storeFailures,
                                storeMatches = StoreTrustMatcher.matches(
                                    untrusted = extensions.untrusted.map { it.pkgName to it.signatureHash },
                                    side = CommunityStore.Side.ANIME,
                                ).associate { it.pkgName to it.store },
                            )
                        }
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Extensions derivation failed" }
                mutableState.update { it.copy(isLoading = false) }
            }
        }
        screenModelScope.launchIO { findAvailableExtensions() }

        preferences.animeExtensionUpdatesCount().changes()
            .onEach { mutableState.update { state -> state.copy(updates = it) } }
            .launchIn(screenModelScope)

        basePreferences.extensionInstaller().changes()
            .onEach { mutableState.update { state -> state.copy(installer = it) } }
            .launchIn(screenModelScope)
    }

    fun search(query: String?) {
        mutableState.update {
            it.copy(searchQuery = query)
        }
    }

    fun updateAllExtensions() {
        screenModelScope.launchIO {
            state.value.items.values.flatten()
                .map { it.extension }
                .filterIsInstance<AnimeExtension.Installed>()
                .filter { it.hasUpdate }
                .forEach(::updateExtension)
        }
    }

    fun installExtension(extension: AnimeExtension.Available) {
        installClaimed(extension) { extensionManager.installExtension(extension) }
    }

    fun updateExtension(extension: AnimeExtension.Installed) {
        installClaimed(extension) { extensionManager.updateExtension(extension) }
    }

    /**
     * Runs one install or update through the sources room's claim
     * mechanism, so a management-screen install can never run in
     * parallel with a download-all (or store) install of the same
     * package. The claim is taken synchronously; a non-owner shows
     * the in-flight state and awaits the owner's real outcome.
     */
    private fun installClaimed(
        extension: AnimeExtension,
        install: () -> Flow<InstallStep>,
    ) {
        val claim = DownloadAllManager.claimManagementInstall(extension.pkgName)
        if (claim.owner) {
            synchronized(downloadStateLock) {
                ownerClaims[extension.pkgName] = claim
                lastOwnerSteps.remove(extension.pkgName)
                // A fresh install starts clean: a cancel mark
                // left by an earlier settle must not mute this
                // install's failure recording.
                userCancelledPkgs.remove(extension.pkgName)
            }
            // Show Installing (with its Cancel) from the
            // claim instant, before the baseline await:
            // the owner otherwise writes state only on the
            // install flow's first step, leaving the row on
            // Install through the whole baseline window.
            // Every exit clears or replaces this state as
            // before — the owner finally and the cancel
            // settle remove it under the claim identity
            // guard, and the first collected step replaces
            // it — so no state leaks past a settle.
            addDownloadState(extension, InstallStep.Installing, claim)
        }
        screenModelScope.launchIO {
            if (!claim.owner) {
                addDownloadState(extension, InstallStep.Installing, claim)
                try {
                    // Bounded wait: an owner that never settles
                    // must not leave this row installing forever.
                    withTimeoutOrNull(DownloadAllManager.INSTALL_TIMEOUT_MS) {
                        claim.deferred.await()
                    }
                } finally {
                    synchronized(downloadStateLock) {
                        userCancelledPkgs.remove(extension.pkgName)
                    }
                    removeDownloadState(extension, claim)
                }
                return@launchIO
            }
            var success = false
            var cancelled = false
            try {
                // The claim's witness baseline is read on IO
                // at claim time (never on the tap's main
                // thread); dispatch only after it lands, so
                // it always predates any landing. A failed
                // (or hung, bounded as failed) read
                // dispatches nothing: its witnesses prove
                // nothing, so the finally settles Error and
                // releases the claim. A Cancel tapped in the
                // baseline window is re-checked after the
                // await: every Cancel path notes it
                // synchronously (this screen's set, and the
                // manager's note for a sources-room row
                // Cancel), while the installer's own cancel
                // has nothing to reach before dispatch —
                // without the re-check the install would
                // dispatch and land against the explicit
                // Cancel. A claim the cancel path already
                // settled (its deferred completed) likewise
                // dispatches nothing. An explicit cancel
                // outranks a failed baseline: the finally
                // settles Cancelled with no failure mark.
                var dispatch = !isClaimCancelled(extension.pkgName, claim)
                if (dispatch) {
                    val baseline = claim.awaitBaseline()
                    dispatch = baseline !is DownloadAllManager.BaselineRead.Failed &&
                        !isClaimCancelled(extension.pkgName, claim)
                }
                if (dispatch) {
                    // Bounded collect, mirroring the bulk runner: a
                    // silent installer (or a cancel that emits no
                    // terminal step) settles as failed within the
                    // timeout instead of wedging the claim forever.
                    val finished = withTimeoutOrNull(DownloadAllManager.INSTALL_TIMEOUT_MS) {
                        install().collect { installStep ->
                            addDownloadState(extension, installStep, claim)
                            if (installStep == InstallStep.Installed) success = true
                        }
                        true
                    }
                    // A timed-out collect may still have landed
                    // (a LEGACY prompt tapped late, a watchdog
                    // settle landing the package at the same
                    // bound): poll the version-aware landed
                    // witness briefly before settling as failed
                    // — witnessing only at the timeout instant
                    // would count a package landing a moment
                    // later as failed, and a failed update's old
                    // version is still installed and must not
                    // count as landed.
                    if (finished == null) {
                        success = DownloadAllManager.awaitLandedSinceClaim(
                            extension.pkgName,
                            claim,
                        )
                    }
                }
            } catch (e: CancellationException) {
                cancelled = true
                throw e
            } catch (_: Exception) {
                success = false
            } finally {
                val userCancelled = synchronized(downloadStateLock) {
                    if (ownerClaims[extension.pkgName] === claim) {
                        ownerClaims.remove(extension.pkgName)
                        lastOwnerSteps.remove(extension.pkgName)
                        userCancelledPkgs.remove(extension.pkgName)
                    } else {
                        // Superseded by a newer claim: this
                        // claim was already settled (the
                        // cancel path released it), so leave
                        // the newer claim's registration,
                        // last step, and cancel mark
                        // untouched; this finally's release
                        // below is a no-op either way.
                        true
                    }
                }
                removeDownloadState(extension, claim)
                // Idempotent in the manager: if the cancel path
                // already settled this claim, this is a no-op.
                DownloadAllManager.releaseManagementInstall(
                    extension.pkgName,
                    claim,
                    success = success,
                    recordFailure = !cancelled && !userCancelled,
                )
            }
        }
    }

    fun cancelInstallUpdateExtension(extension: AnimeExtension) {
        val ownerClaim = synchronized(downloadStateLock) {
            userCancelledPkgs += extension.pkgName
            ownerClaims[extension.pkgName]
        }
        // A bulk run may own this install instead: note the
        // cancel there too, so its settle records no failure
        // and its summary counts the package neither
        // installed nor failed.
        DownloadAllManager.noteInstallCancelled(extension.pkgName)
        extensionManager.cancelInstallUpdateExtension(extension)
        // A claim still in its baseline window cannot have
        // dispatched (every owner awaits the baseline and
        // re-checks the note above), so settle it at once
        // instead of holding the row Installing for a hung
        // read's full bound — for a bulk/store/manual owner
        // exactly as for this screen's own claim below. The
        // installer cancel above already issued while the
        // claim held the package, so it cannot reach a
        // fresher claim this release lets start.
        DownloadAllManager.releaseClaimIfBaselinePending(extension.pkgName)
        // Settle our own claim right away: cancelling removes
        // the download but the install flow may never emit
        // again, and the claim must not wait on it. Awaiters
        // (a bulk run on the same package) wake with the real
        // outcome — installed only if it actually landed.
        // The witness reads parse private extension archives,
        // so the settle runs on IO, never on this tap's main
        // thread; the cancel marks above are already noted
        // synchronously, and release is first-release-wins,
        // so the owner's own finally racing this settle
        // records the same no-failure outcome.
        if (ownerClaim != null) {
            screenModelScope.launchIO {
                settleCancelledClaim(extension, ownerClaim)
            }
        }
    }

    /**
     * Whether [claim]'s install was cancelled before
     * dispatch: this screen's Cancel set, the manager's
     * note (a sources-room row Cancel reaches the claim
     * only there), or the cancel path having already
     * settled the claim.
     */
    private fun isClaimCancelled(
        pkgName: String,
        claim: DownloadAllManager.InstallClaim,
    ): Boolean {
        val local = synchronized(downloadStateLock) { pkgName in userCancelledPkgs }
        return local ||
            DownloadAllManager.isInstallUserCancelled(pkgName) ||
            claim.deferred.isCompleted
    }

    private suspend fun settleCancelledClaim(
        extension: AnimeExtension,
        ownerClaim: DownloadAllManager.InstallClaim,
    ) {
        // A baseline still pending proves the owner never
        // dispatched: it collects the install only after
        // the baseline lands, and the cancel notes were
        // recorded synchronously before this settle
        // launched, so its post-baseline re-check (this
        // screen's cancel set, the manager's note, the
        // completed deferred) bars dispatch even if the
        // read lands now. Nothing can have landed from
        // this claim and every witness below would answer
        // false against the pending read, so release at
        // once instead of holding the row "Installing"
        // for a hung read's full bound. A ready baseline
        // keeps the witnessed settle: dispatch may have
        // happened, and only the witnesses can tell.
        if (!ownerClaim.baselineReady) {
            DownloadAllManager.releaseManagementInstall(
                extension.pkgName,
                ownerClaim,
                success = false,
                recordFailure = false,
            )
            removeDownloadState(extension, ownerClaim)
            return
        }
        // The baseline predates dispatch (the owner awaited
        // it before collecting); awaiting orders a cancel
        // tapped in the claim's first instants, when
        // nothing can have landed yet. The read is ready
        // here, so the await returns at once; a failed
        // read proves nothing: the witnesses below all
        // answer false against it.
        ownerClaim.awaitBaseline()
        // First release wins, so this settle must see the
        // owner's last emitted step as well as the installed
        // flow: a cancel tapped in the Installed instant
        // settles as installed even while the flow lags.
        val lastStep = synchronized(downloadStateLock) {
            lastOwnerSteps[extension.pkgName]
        }
        // Synchronous witnesses too: an Installed step may
        // have emitted without this screen collecting it
        // yet, and the installed flow can lag the package
        // actually landing. Presence witnesses are
        // version-aware against the claim baseline: a
        // cancelled update's old version never proves the
        // update landed.
        val installed = lastStep == InstallStep.Installed ||
            extensionManager.installedExtensionsFlow.value
                .any {
                    it.pkgName == extension.pkgName &&
                        ownerClaim.landedVersionProves(it.versionCode)
                } ||
            DownloadAllManager.landedSinceClaim(extension.pkgName, ownerClaim)
        DownloadAllManager.releaseManagementInstall(
            extension.pkgName,
            ownerClaim,
            success = installed,
            recordFailure = false,
        )
        removeDownloadState(extension, ownerClaim)
    }

    private fun addDownloadState(
        extension: AnimeExtension,
        installStep: InstallStep,
        claim: DownloadAllManager.InstallClaim,
    ) {
        synchronized(downloadStateLock) {
            // Token-aware: a non-owner's generic Installing
            // never overwrites the owner's live step (e.g.
            // Downloading) for the same package. When no owner
            // state is present on this screen — the owner is a
            // bulk run elsewhere — the non-owner's Installing
            // is the row's only state and is written as before.
            val existing = downloadStateClaims[extension.pkgName]
            if (!claim.owner && existing != null && existing !== claim && existing.owner) {
                return@synchronized
            }
            downloadStateClaims[extension.pkgName] = claim
            if (claim.owner) lastOwnerSteps[extension.pkgName] = installStep
            currentDownloads.update { it + Pair(extension.pkgName, installStep) }
        }
    }

    /** Removes the state only if [claim] is the one that wrote it. */
    private fun removeDownloadState(
        extension: AnimeExtension,
        claim: DownloadAllManager.InstallClaim,
    ) {
        synchronized(downloadStateLock) {
            if (downloadStateClaims[extension.pkgName] === claim) {
                downloadStateClaims.remove(extension.pkgName)
                currentDownloads.update { it - extension.pkgName }
            }
        }
    }

    fun uninstallExtension(extension: AnimeExtension) {
        // Synchronous tap path: a missing uninstaller activity
        // degrades to a logged no-op (the installer itself also
        // guards its startActivity with the private fallback).
        runCatching { extensionManager.uninstallExtension(extension) }
            .onFailure { e ->
                if (e is CancellationException) throw e
                logcat(LogPriority.ERROR, e) { "Uninstall failed for ${extension.pkgName}" }
            }
    }

    fun findAvailableExtensions() {
        screenModelScope.launchIO {
            mutableState.update { it.copy(isRefreshing = true) }

            try {
                extensionManager.findAvailableExtensions()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Extension refresh failed" }
            }

            // Fake slower refresh so it doesn't seem like it's not doing anything
            delay(1.seconds)

            mutableState.update { it.copy(isRefreshing = false) }
        }
    }

    fun trustExtension(extension: AnimeExtension.Untrusted) {
        screenModelScope.launch {
            try {
                extensionManager.trust(extension)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Trust failed for ${extension.pkgName}" }
            }
        }
    }

    /**
     * One-tap fix for an untrusted extension signed by a known community
     * store: adds the store, trusts the extension, and refreshes the
     * catalog so its sources appear right away.
     */
    fun addStoreAndTrust(extension: AnimeExtension.Untrusted) {
        val store = state.value.storeMatches[extension.pkgName] ?: return
        screenModelScope.launchIO {
            try {
                addExtensionStore(store.storeUrl)
                extensionManager.trust(extension)
                extensionManager.findAvailableExtensions()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Add-store-and-trust failed for ${extension.pkgName}" }
            }
        }
    }

    @Immutable
    data class State(
        val isLoading: Boolean = true,
        val isRefreshing: Boolean = false,
        val items: ItemGroups = mutableMapOf(),
        val updates: Int = 0,
        val installer: BasePreferences.ExtensionInstaller? = null,
        val searchQuery: String? = null,
        val availableCount: Int = 0,
        val hiddenByContentFilter: Int = 0,
        val hiddenByLanguage: Int = 0,
        val storeFailures: List<StoreFetchFailure> = emptyList(),
        val storeMatches: Map<String, CommunityStore> = emptyMap(),
    ) {
        val isEmpty = items.isEmpty()
    }
}

typealias ItemGroups = MutableMap<AnimeExtensionUiModel.Header, List<AnimeExtensionUiModel.Item>>

object AnimeExtensionUiModel {
    sealed interface Header {
        data class Resource(val textRes: StringResource) : Header
        data class Text(val text: String) : Header
    }
    data class Item(
        val extension: AnimeExtension,
        val installStep: InstallStep,
    )
}
