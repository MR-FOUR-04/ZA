package mihon.data.extension.anime.repository

import eu.kanade.tachiyomi.extension.anime.model.AnimeExtension
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import logcat.LogPriority
import mihon.data.extension.anime.service.AnimeExtensionStoreService
import mihon.domain.communitystore.CommunityStoreCatalog
import mihon.domain.extension.StoreFetchFailure
import mihon.domain.extension.StoreFetchReport
import mihon.domain.extension.anime.model.AnimeExtensionStore
import mihon.domain.extension.anime.repository.AnimeExtensionStoreRepository
import tachiyomi.core.common.util.system.logcat
import tachiyomi.data.handlers.anime.AnimeDatabaseHandler

class AnimeExtensionStoreRepositoryImpl(
    private val service: AnimeExtensionStoreService,
    private val handler: AnimeDatabaseHandler,
) : AnimeExtensionStoreRepository {

    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    init {
        repoScope.launch {
            try {
                purgeExternalStores()
                val existingStores = handler.awaitList { extension_storeQueries.getAll(::extensionStoreMapper) }
                if (existingStores.isEmpty()) {
                    // Only Asgard Verse curated Worker repo is ever seeded.
                    insert(CommunityStoreCatalog.verseAnime.storeUrl).onFailure {
                        logcat(LogPriority.ERROR, it) {
                            "Failed to pre-populate curated anime extension store"
                        }
                    }
                }
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Failed to sync curated anime extension store" }
            }
        }
    }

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

    private suspend fun upsert(store: AnimeExtensionStore) {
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
            )
        }
    }

    override suspend fun fetchExtensions(): List<AnimeExtension.Available> {
        return fetchExtensionsWithReport().extensions
    }

    override suspend fun fetchExtensionsWithReport(): StoreFetchReport<AnimeExtension.Available> {
        return try {
            purgeExternalStores()
            supervisorScope {
                val results = handler.awaitList { extension_storeQueries.getAll(::extensionStoreMapper) }
                    .filter { CommunityStoreCatalog.isCuratedRepoUrl(it.indexUrl) }
                    .map { store ->
                        async {
                            store to service.getExtensions(store).onFailure {
                                this@AnimeExtensionStoreRepositoryImpl.logcat(LogPriority.ERROR, it) {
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

    override suspend fun getAll(): List<AnimeExtensionStore> {
        return handler.awaitList { extension_storeQueries.getAll(::extensionStoreMapper) }
            .filter { CommunityStoreCatalog.isCuratedRepoUrl(it.indexUrl) }
    }

    override fun getAllAsFlow(): Flow<List<AnimeExtensionStore>> {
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
    ): AnimeExtensionStore = AnimeExtensionStore(
        indexUrl = indexUrl,
        name = name,
        badgeLabel = badgeLabel,
        signingKey = signingKey,
        contact = AnimeExtensionStore.Contact(
            website = contactWebsite,
            discord = contactDiscord,
        ),
        isLegacy = isLegacy,
        extensionListUrl = extensionListUrl,
    )
}
