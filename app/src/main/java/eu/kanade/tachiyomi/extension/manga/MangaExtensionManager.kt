package eu.kanade.tachiyomi.extension.manga

import android.content.Context
import android.graphics.drawable.Drawable
import eu.kanade.domain.extension.manga.interactor.TrustMangaExtension
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.extension.ExtensionUpdateNotifier
import eu.kanade.tachiyomi.extension.InstallStep
import eu.kanade.tachiyomi.extension.manga.api.MangaExtensionApi
import eu.kanade.tachiyomi.extension.manga.model.MangaExtension
import eu.kanade.tachiyomi.extension.manga.model.MangaLoadResult
import eu.kanade.tachiyomi.extension.manga.util.MangaExtensionInstallReceiver
import eu.kanade.tachiyomi.extension.manga.util.MangaExtensionInstaller
import eu.kanade.tachiyomi.extension.manga.util.MangaExtensionLoader
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import logcat.LogPriority
import mihon.domain.extension.StoreFetchFailure
import tachiyomi.core.common.util.lang.withUIContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.source.manga.model.StubMangaSource
import tachiyomi.i18n.MR
import tachiyomi.i18n.extension_api_error
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.Locale

/**
 * The manager of extensions installed as another apk which extend the available sources. It handles
 * the retrieval of remotely available extensions as well as installing, updating and removing them.
 * To avoid malicious distribution, every extension must be signed and it will only be loaded if its
 * signature is trusted, otherwise the user will be prompted with a warning to trust it before being
 * loaded.
 */
class MangaExtensionManager(
    private val context: Context,
    private val preferences: SourcePreferences = Injekt.get(),
    private val trustExtension: TrustMangaExtension = Injekt.get(),
) {

    val scope = CoroutineScope(SupervisorJob())

    private val _isInitialized = MutableStateFlow(false)
    val isInitialized: StateFlow<Boolean> = _isInitialized.asStateFlow()

    /**
     * API where all the available extensions can be found.
     */
    private val api = MangaExtensionApi()

    /**
     * The installer which installs, updates and uninstalls the extensions.
     */
    private val installer by lazy { MangaExtensionInstaller(context) }

    private val iconMap = mutableMapOf<String, Drawable>()

    private val installedExtensionsMapFlow = MutableStateFlow(emptyMap<String, MangaExtension.Installed>())
    val installedExtensionsFlow = installedExtensionsMapFlow.mapExtensions(scope)

    private val availableExtensionsMapFlow = MutableStateFlow(emptyMap<String, MangaExtension.Available>())

    /** Stores whose catalog failed to load on the last fetch; shown with retry in the UI. */
    private val _storeFetchFailures = MutableStateFlow<List<StoreFetchFailure>>(emptyList())
    val storeFetchFailures: StateFlow<List<StoreFetchFailure>> = _storeFetchFailures.asStateFlow()
    val availableExtensionsFlow = availableExtensionsMapFlow.mapExtensions(scope)

    private val untrustedExtensionsMapFlow = MutableStateFlow(emptyMap<String, MangaExtension.Untrusted>())
    val untrustedExtensionsFlow = untrustedExtensionsMapFlow.mapExtensions(scope)

    /**
     * Installed extensions that failed to load, with the plain
     * reason. Visible in the extensions list (with uninstall)
     * instead of silently missing.
     */
    private val failedExtensionsMapFlow = MutableStateFlow(emptyMap<String, MangaExtension.Failed>())
    val failedExtensionsFlow = failedExtensionsMapFlow.mapExtensions(scope)

    init {
        initExtensions()
        MangaExtensionInstallReceiver(InstallationListener()).register(context)
    }

    private var subLanguagesEnabledOnFirstRun = preferences.enabledLanguages().isSet()

    fun getExtensionPackage(sourceId: Long): String? {
        return installedExtensionsFlow.value.find { extension ->
            // Per-source guard: an id-throwing source never
            // matches instead of crashing the lookup.
            extension.sources.any { runCatching { it.id == sourceId }.getOrDefault(false) }
        }
            ?.pkgName
    }

    fun getExtensionPackageAsFlow(sourceId: Long): Flow<String?> {
        return installedExtensionsFlow.map { extensions ->
            extensions.find { extension ->
                extension.sources.any { runCatching { it.id == sourceId }.getOrDefault(false) }
            }
                ?.pkgName
        }
    }

    fun getAppIconForSource(sourceId: Long): Drawable? {
        val pkgName = installedExtensionsMapFlow.value.values
            .find { ext ->
                ext.sources.any { runCatching { it.id == sourceId }.getOrDefault(false) }
            }
            ?.pkgName
            ?: return null

        iconMap[pkgName]?.let { return it }
        // The package can vanish between the map read and the
        // package lookup (uninstalled mid-compose, corrupted
        // private archive): a missing icon degrades to the
        // default icon the composable already handles, never a
        // composition crash.
        val appInfo = runCatching {
            MangaExtensionLoader.getMangaExtensionPackageInfoFromPkgName(context, pkgName)
        }.getOrNull()?.applicationInfo ?: return null
        val icon = runCatching { appInfo.loadIcon(context.packageManager) }.getOrNull()
            ?: return null
        iconMap[pkgName] = icon
        return icon
    }

    private var availableExtensionsSourcesData: Map<Long, StubMangaSource> = emptyMap()

    private fun setupAvailableExtensionsSourcesDataMap(extensions: List<MangaExtension.Available>) {
        if (extensions.isEmpty()) return
        availableExtensionsSourcesData = extensions
            .flatMap { ext -> ext.sources.map { it.toStubSource() } }
            .associateBy { it.id }
    }

    fun getSourceData(id: Long) = availableExtensionsSourcesData[id]

    /**
     * Loads and registers the installed extensions.
     */
    private fun initExtensions() {
        // Belt-and-braces behind the loader's per-extension
        // guards: a loader-level failure (package scan, store
        // DB) degrades to "no extensions" instead of failing
        // construction on the main thread at cold start.
        try {
            val extensions = MangaExtensionLoader.loadMangaExtensions(context)

            installedExtensionsMapFlow.value = extensions
                .filterIsInstance<MangaLoadResult.Success>()
                .associate { it.extension.pkgName to it.extension }

            untrustedExtensionsMapFlow.value = extensions
                .filterIsInstance<MangaLoadResult.Untrusted>()
                .associate { it.extension.pkgName to it.extension }

            failedExtensionsMapFlow.value = extensions
                .filterIsInstance<MangaLoadResult.Error>()
                .mapNotNull { it.extension }
                .associateBy { it.pkgName }
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Failed to load extensions" }
            installedExtensionsMapFlow.value = emptyMap()
            untrustedExtensionsMapFlow.value = emptyMap()
            failedExtensionsMapFlow.value = emptyMap()
        }

        _isInitialized.value = true
    }

    /**
     * Finds the available extensions in the [api] and updates [availableExtensionsMapFlow].
     */
    suspend fun findAvailableExtensions() {
        val report = try {
            api.findExtensionsWithReport()
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e)
            withUIContext { context.toast(MR.strings.extension_api_error) }
            null
        }
        val extensions: List<MangaExtension.Available> = report?.extensions ?: emptyList()
        _storeFetchFailures.value = report?.failures ?: emptyList()

        // Post-processing runs outside the fetch catch above: a
        // failure here degrades to the fetched list as-is
        // instead of escaping into refresh/trust launches.
        try {
            enableAdditionalSubLanguages(extensions)

            availableExtensionsMapFlow.value = extensions.associateBy { it.pkgName }
            updatedInstalledExtensionsStatuses(extensions)
            setupAvailableExtensionsSourcesDataMap(extensions)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Available-extensions post-processing failed" }
            availableExtensionsMapFlow.value = extensions.associateBy { it.pkgName }
        }
    }

    /**
     * Enables the additional sub-languages in the app first run. This addresses
     * the issue where users still need to enable some specific languages even when
     * the device language is inside that major group. As an example, if a user
     * has a zh device language, the app will also enable zh-Hans and zh-Hant.
     *
     * If the user have already changed the enabledLanguages preference value once,
     * the new languages will not be added to respect the user enabled choices.
     */
    private fun enableAdditionalSubLanguages(extensions: List<MangaExtension.Available>) {
        if (subLanguagesEnabledOnFirstRun || extensions.isEmpty()) {
            return
        }

        // Use the source lang as some aren't present on the extension level.
        val availableLanguages = extensions
            .flatMap(MangaExtension.Available::sources)
            .distinctBy(MangaExtension.Available.MangaSource::lang)
            .map(MangaExtension.Available.MangaSource::lang)

        val deviceLanguage = Locale.getDefault().language
        val defaultLanguages = preferences.enabledLanguages().defaultValue()
        val languagesToEnable = availableLanguages.filter {
            it != deviceLanguage && it.startsWith(deviceLanguage)
        }

        preferences.enabledLanguages().set(defaultLanguages + languagesToEnable)
        subLanguagesEnabledOnFirstRun = true
    }

    /**
     * Sets the update field of the installed extensions with the given [availableExtensions].
     *
     * @param availableExtensions The list of extensions given by the [api].
     */
    private fun updatedInstalledExtensionsStatuses(
        availableExtensions: List<MangaExtension.Available>,
    ) {
        if (availableExtensions.isEmpty()) {
            preferences.mangaExtensionUpdatesCount().set(0)
            return
        }

        val installedExtensionsMap = installedExtensionsMapFlow.value.toMutableMap()
        var changed = false

        for ((pkgName, extension) in installedExtensionsMap) {
            val availableExt = availableExtensions.find { it.pkgName == pkgName }

            if (availableExt == null && !extension.isObsolete) {
                installedExtensionsMap[pkgName] = extension.copy(isObsolete = true)
                changed = true
            } else if (availableExt != null) {
                val hasUpdate = extension.updateExists(availableExt)
                // isObsolete clears again: a store that was
                // temporarily unreachable (or re-added) must not
                // leave the extension labelled orphaned forever.
                val updated = extension.copy(
                    hasUpdate = hasUpdate,
                    isObsolete = false,
                    store = availableExt.store,
                )
                if (updated != extension) {
                    installedExtensionsMap[pkgName] = updated
                    changed = true
                }
            }
        }
        if (changed) {
            installedExtensionsMapFlow.value = installedExtensionsMap
        }
        updatePendingUpdatesCount()
    }

    /**
     * Returns a flow of the installation process for the given extension. It will complete
     * once the extension is installed or throws an error. The process will be canceled if
     * unsubscribed before its completion.
     *
     * @param extension The extension to be installed.
     */
    fun installExtension(
        extension: MangaExtension.Available,
        onDownloadEnqueued: (Long) -> Unit = {},
    ): Flow<InstallStep> {
        return installer.downloadAndInstall(api.getApkUrl(extension), extension, onDownloadEnqueued)
    }

    /**
     * Reattaches to the DownloadManager download a dead
     * process left for [extension] (see the installer's
     * resumeDownload), or null when there is nothing worth
     * reattaching to and the caller must download fresh.
     */
    fun resumeInstallExtension(
        extension: MangaExtension.Available,
        downloadId: Long,
    ): Flow<InstallStep>? {
        return installer.resumeDownload(extension, downloadId)
    }

    /**
     * Returns a flow of the installation process for the given extension. It will complete
     * once the extension is updated or throws an error. The process will be canceled if
     * unsubscribed before its completion.
     *
     * @param extension The extension to be updated.
     */
    fun updateExtension(extension: MangaExtension.Installed): Flow<InstallStep> {
        val availableExt = availableExtensionsMapFlow.value[extension.pkgName] ?: return emptyFlow()
        return installExtension(availableExt)
    }

    fun cancelInstallUpdateExtension(extension: MangaExtension) {
        installer.cancelInstall(extension.pkgName)
    }

    /**
     * Sets to "installing" status of an extension installation.
     *
     * @param downloadId The id of the download.
     */
    fun setInstalling(downloadId: Long) {
        installer.updateInstallStep(downloadId, InstallStep.Installing)
    }

    fun updateInstallStep(downloadId: Long, step: InstallStep) {
        installer.updateInstallStep(downloadId, step)
    }

    /**
     * Uninstalls the extension that matches the given package name.
     *
     * @param extension The extension to uninstall.
     */
    fun uninstallExtension(extension: MangaExtension) {
        installer.uninstallApk(extension.pkgName)
    }

    /**
     * Adds the given extension to the list of trusted extensions. It also loads in background the
     * now trusted extensions.
     *
     * @param extension the extension to trust
     */
    suspend fun trust(extension: MangaExtension.Untrusted) {
        untrustedExtensionsMapFlow.value[extension.pkgName] ?: return

        trustExtension.trust(extension.pkgName, extension.versionCode, extension.signatureHash)

        untrustedExtensionsMapFlow.value -= extension.pkgName

        when (val result = MangaExtensionLoader.loadMangaExtensionFromPkgName(context, extension.pkgName)) {
            is MangaLoadResult.Success -> registerNewExtension(result.extension)

            // Trusted but still unloadable (broken classes,
            // unsupported lib): stay visible as Failed with
            // the reason instead of vanishing from every list.
            is MangaLoadResult.Error -> result.extension?.let {
                failedExtensionsMapFlow.value += it
            }

            is MangaLoadResult.Untrusted -> untrustedExtensionsMapFlow.value += result.extension
        }
    }

    /**
     * Registers the given extension in this and the source managers.
     *
     * @param extension The extension to be registered.
     */
    private fun registerNewExtension(extension: MangaExtension.Installed) {
        failedExtensionsMapFlow.value -= extension.pkgName
        iconMap.remove(extension.pkgName)
        installedExtensionsMapFlow.value += extension
    }

    /**
     * Registers the given updated extension in this and the source managers previously removing
     * the outdated ones.
     *
     * @param extension The extension to be registered.
     */
    private fun registerUpdatedExtension(extension: MangaExtension.Installed) {
        failedExtensionsMapFlow.value -= extension.pkgName
        iconMap.remove(extension.pkgName)
        installedExtensionsMapFlow.value += extension
    }

    /**
     * Unregisters the extension in this and the source managers given its package name. Note this
     * method is called for every uninstalled application in the system.
     *
     * @param pkgName The package name of the uninstalled application.
     */
    private fun unregisterExtension(pkgName: String) {
        installedExtensionsMapFlow.value -= pkgName
        untrustedExtensionsMapFlow.value -= pkgName
        failedExtensionsMapFlow.value -= pkgName
        iconMap.remove(pkgName)
    }

    /**
     * Listener which receives events of the extensions being installed, updated or removed.
     */
    private inner class InstallationListener : MangaExtensionInstallReceiver.Listener {

        override fun onExtensionInstalled(extension: MangaExtension.Installed) {
            registerNewExtension(extension.withUpdateCheck())
            updatePendingUpdatesCount()
        }

        override fun onExtensionUpdated(extension: MangaExtension.Installed) {
            registerUpdatedExtension(extension.withUpdateCheck())
            updatePendingUpdatesCount()
        }

        override fun onExtensionUntrusted(extension: MangaExtension.Untrusted) {
            installedExtensionsMapFlow.value -= extension.pkgName
            failedExtensionsMapFlow.value -= extension.pkgName
            untrustedExtensionsMapFlow.value += extension
            updatePendingUpdatesCount()
        }

        override fun onExtensionFailed(extension: MangaExtension.Failed) {
            // An update that broke loading replaces the working
            // entry: sources stop, but the extension stays
            // visible with the reason and an uninstall action.
            installedExtensionsMapFlow.value -= extension.pkgName
            untrustedExtensionsMapFlow.value -= extension.pkgName
            failedExtensionsMapFlow.value += extension
            updatePendingUpdatesCount()
        }

        override fun onPackageUninstalled(pkgName: String) {
            MangaExtensionLoader.uninstallPrivateExtension(context, pkgName)
            unregisterExtension(pkgName)
            updatePendingUpdatesCount()
        }
    }

    /**
     * Extension method to set the update field of an installed extension.
     */
    private fun MangaExtension.Installed.withUpdateCheck(): MangaExtension.Installed {
        return if (updateExists()) {
            copy(hasUpdate = true)
        } else {
            this
        }
    }

    private fun MangaExtension.Installed.updateExists(
        availableExtension: MangaExtension.Available? = null,
    ): Boolean {
        val availableExt = availableExtension
            ?: availableExtensionsMapFlow.value[pkgName]
            ?: return false

        return (availableExt.versionCode > versionCode || availableExt.libVersion > libVersion)
    }

    private fun updatePendingUpdatesCount() {
        val pendingUpdateCount = installedExtensionsMapFlow.value.values.count { it.hasUpdate }
        preferences.mangaExtensionUpdatesCount().set(pendingUpdateCount)
        if (pendingUpdateCount == 0) {
            ExtensionUpdateNotifier(context).dismiss()
        }
    }

    private operator fun <T : MangaExtension> Map<String, T>.plus(extension: T) = plus(extension.pkgName to extension)

    private fun <T : MangaExtension> StateFlow<Map<String, T>>.mapExtensions(
        scope: CoroutineScope,
    ): StateFlow<List<T>> {
        return map { it.values.toList() }.stateIn(scope, SharingStarted.Lazily, value.values.toList())
    }
}
