package eu.kanade.tachiyomi.extension.manga.api

import android.content.Context
import eu.kanade.tachiyomi.extension.ExtensionUpdateNotifier
import eu.kanade.tachiyomi.extension.manga.MangaExtensionManager
import eu.kanade.tachiyomi.extension.manga.model.MangaExtension
import eu.kanade.tachiyomi.extension.manga.model.MangaLoadResult
import eu.kanade.tachiyomi.extension.manga.util.MangaExtensionLoader
import eu.kanade.tachiyomi.extension.util.SafeExtensionFilter
import mihon.domain.extension.StoreFetchReport
import mihon.domain.extension.manga.repository.MangaExtensionStoreRepository
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.core.common.util.lang.withIOContext
import uy.kohesive.injekt.injectLazy
import java.time.Instant
import kotlin.time.Duration.Companion.days

internal class MangaExtensionApi {

    private val preferenceStore: PreferenceStore by injectLazy()
    private val storeRepository: MangaExtensionStoreRepository by injectLazy()
    private val extensionManager: MangaExtensionManager by injectLazy()

    private val lastExtCheck: Preference<Long> by lazy {
        preferenceStore.getLong("last_ext_check", 0)
    }

    suspend fun findExtensions(): List<MangaExtension.Available> {
        return findExtensionsWithReport().extensions
    }

    suspend fun findExtensionsWithReport(): StoreFetchReport<MangaExtension.Available> {
        return withIOContext {
            val report = storeRepository.fetchExtensionsWithReport()
            val supported = report.extensions
                .filter { it.libVersion in MangaExtensionLoader.SUPPORTED_LIB_VERSIONS }
            report.copy(
                extensions = SafeExtensionFilter.filterMangaList(supported),
            )
        }
    }

    suspend fun checkForUpdates(
        context: Context,
        fromAvailableExtensionList: Boolean = false,
    ): List<MangaExtension.Installed>? {
        // Limit checks to once a day at most. The gate used to apply
        // only to the available-list path, so the launch check (the
        // only caller) refreshed every store on every app start.
        if (Instant.now().toEpochMilli() < lastExtCheck.get() + 1.days.inWholeMilliseconds) {
            return null
        }

        // Refresh store details (legacy stores auto-upgrade via index_v2)
        storeRepository.refreshAll()

        val extensions = if (fromAvailableExtensionList) {
            extensionManager.availableExtensionsFlow.value
        } else {
            findExtensions().also { lastExtCheck.set(Instant.now().toEpochMilli()) }
        }

        val installedExtensions = MangaExtensionLoader.loadMangaExtensions(context)
            .filterIsInstance<MangaLoadResult.Success>()
            .map { it.extension }

        val extensionsWithUpdate = mutableListOf<MangaExtension.Installed>()
        for (installedExt in installedExtensions) {
            val pkgName = installedExt.pkgName
            val availableExt = extensions.find { it.pkgName == pkgName } ?: continue
            val hasUpdatedVer = availableExt.versionCode > installedExt.versionCode
            val hasUpdatedLib = availableExt.libVersion > installedExt.libVersion
            val hasUpdate = hasUpdatedVer || hasUpdatedLib
            if (hasUpdate) {
                extensionsWithUpdate.add(installedExt)
            }
        }

        if (extensionsWithUpdate.isNotEmpty()) {
            ExtensionUpdateNotifier(context).promptUpdates(extensionsWithUpdate.map { it.name })
        }

        return extensionsWithUpdate
    }

    fun getApkUrl(extension: MangaExtension.Available): String {
        return extension.apkUrl
    }
}
