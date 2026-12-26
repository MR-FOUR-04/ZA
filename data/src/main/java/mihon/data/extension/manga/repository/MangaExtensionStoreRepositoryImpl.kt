package mihon.data.extension.manga.repository

import eu.kanade.tachiyomi.extension.manga.model.MangaExtension
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.supervisorScope
import logcat.LogPriority
import mihon.data.extension.manga.service.MangaExtensionStoreService
import mihon.domain.communitystore.CommunityStoreCatalog
import mihon.domain.extension.StoreFetchFailure
import mihon.domain.extension.StoreFetchReport
import mihon.domain.extension.manga.model.MangaExtensionStore
import mihon.domain.extension.manga.repository.MangaExtensionStoreRepository
import tachiyomi.core.common.util.system.logcat
import tachiyomi.data.handlers.manga.MangaDatabaseHandler

class MangaExtensionStoreRepositoryImpl(
    private val service: MangaExtensionStoreService,
    private val handler: MangaDatabaseHandler,
) : MangaExtensionStoreRepository {

    // Only Asgard Verse curated Worker repos are permitted; external/user repos are disabled.

    private suspend fun purgeExternalStores() {
        val existing = handler.awaitList { extension_storeQueries.getAll(::extensionStoreMapper) }
        existing
            .filterNot { CommunityStoreCatalog.isCuratedRepoUrl(it.indexUrl) }
            .forEach { store ->
                handler.await { extension_storeQueries.delete(store.indexUrl) }
            }
    }

    override suspend fun insert(indexUrl: String): Result<Unit> {
        if (!CommunityStoreCatalog.isCuratedRepoUrl(indexUrl)) {
            return Result.failure(SecurityException("External extension repositories are disabled."))
        }
        return service.fetch(indexUrl).mapCatching { upsert(it) }
    }

    override suspend fun insertFromPreference(indexUrl: String, name: String) {
        if (!CommunityStoreCatalog.isCuratedRepoUrl(indexUrl)) return
        handler.await {
            extension_storeQueries.upsert(
                indexUrl = indexUrl,
                name = name,
                badgeLabel = name,
                signingKey = "NO_SIGNING_KEY",
                contactWebsite = indexUrl,
                contactDiscord = null,
                isLegacy = false,
                extensionListUrl = null,
                iconUrl = null,
            )
        }
    }

    override suspend fun refreshAll() {
        try {
            purgeExternalStores()
            handler.awaitList { extension_storeQueries.getAll() }
                .filter { CommunityStoreCatalog.isCuratedRepoUrl(it.index_url) }
                .forEach { store ->
                    service.fetch(store.index_url)
                        .mapCatching { upsert(it) }
                        .onFailure {
                            logcat(LogPriority.ERROR, it) {
                                "Failed to refresh extension store '${store.name} (${store.index_url})'"
                            }
                        }
                }
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e)
        }
    }

    private suspend fun upsert(store: MangaExtensionStore) {
        if (!CommunityStoreCatalog.isCuratedRepoUrl(store.indexUrl)) return
        handler.await {
            extension_storeQueries.upsert(
                indexUrl = store.indexUrl,
                name = store.name,
                badgeLabel = store.badgeLabel,
                signingKey = store.signingKey,
                contactWebsite = store.contact.website,
                contactDiscord = store.contact.discord,
                isLegacy = store.isLegacy,
                extensionListUrl = store.extensionListUrl,
                iconUrl = store.iconUrl,
            )
        }
    }

    override suspend fun fetchExtensions(): List<MangaExtension.Available> {
        return fetchExtensionsWithReport().extensions
    }

    override suspend fun fetchExtensionsWithReport(): StoreFetchReport<MangaExtension.Available> {
        return try {
            purgeExternalStores()
            supervisorScope {
                val results = handler.awaitList { extension_storeQueries.getAll(::extensionStoreMapper) }
                    .filter { CommunityStoreCatalog.isCuratedRepoUrl(it.indexUrl) }
                    .map { store ->
                        async {
                            store to service.getExtensions(store).onFailure {
                                this@MangaExtensionStoreRepositoryImpl.logcat(LogPriority.ERROR, it) {
                                    "Failed to fetch extensions for store '${store.name} (${store.indexUrl})'"
                                }
                            }
                        }
                    }
                    .awaitAll()
                StoreFetchReport(
                    extensions = results.flatMap { it.second.getOrDefault(emptyList()) },
                    failures = results.mapNotNull { (store, result) ->
                        result.exceptionOrNull()?.let { error ->
                            StoreFetchFailure(
                                storeName = store.name,
                                indexUrl = store.indexUrl,
                                message = error.message,
                            )
                        }
                    },
                )
            }
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e)
            StoreFetchReport(
                extensions = emptyList(),
                failures = listOf(
                    StoreFetchFailure(
                        storeName = "",
                        indexUrl = "",
                        message = e.message,
                    ),
                ),
            )
        }
    }

    override suspend fun getAll(): List<MangaExtensionStore> {
        return handler.awaitList { extension_storeQueries.getAll(::extensionStoreMapper) }
            .filter { CommunityStoreCatalog.isCuratedRepoUrl(it.indexUrl) }
    }

    override fun getAllAsFlow(): Flow<List<MangaExtensionStore>> {
        return handler.subscribeToList { extension_storeQueries.getAll(::extensionStoreMapper) }
            .map { list -> list.filter { CommunityStoreCatalog.isCuratedRepoUrl(it.indexUrl) } }
    }

    override fun getCountAsFlow(): Flow<Long> {
        return getAllAsFlow().map { it.size.toLong() }
    }

    override suspend fun remove(indexUrl: String) {
        handler.await { extension_storeQueries.delete(indexUrl) }
    }

    private fun extensionStoreMapper(
        indexUrl: String,
        name: String,
        badgeLabel: String,
        signingKey: String,
        contactWebsite: String,
        contactDiscord: String?,
        isLegacy: Boolean,
        extensionListUrl: String?,
        iconUrl: String?,
    ): MangaExtensionStore = MangaExtensionStore(
        indexUrl = indexUrl,
        name = name,
        badgeLabel = badgeLabel,
        signingKey = signingKey,
        contact = MangaExtensionStore.Contact(
            website = contactWebsite,
            discord = contactDiscord,
        ),
        isLegacy = isLegacy,
        extensionListUrl = extensionListUrl,
        iconUrl = iconUrl,
    )
}
