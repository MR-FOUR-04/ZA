package eu.kanade.tachiyomi.source.manga

import android.content.Context
import eu.kanade.tachiyomi.data.download.manga.MangaDownloadManager
import eu.kanade.tachiyomi.extension.manga.MangaExtensionManager
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.MangaSource
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.source.manga.model.StubMangaSource
import tachiyomi.domain.source.manga.repository.MangaStubSourceRepository
import tachiyomi.domain.source.manga.service.MangaSourceManager
import tachiyomi.source.local.entries.manga.LocalMangaSource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import uy.kohesive.injekt.injectLazy
import java.util.concurrent.ConcurrentHashMap

class AndroidMangaSourceManager(
    private val context: Context,
    private val extensionManager: MangaExtensionManager,
    private val sourceRepository: MangaStubSourceRepository,
) : MangaSourceManager {

    private val _isInitialized = MutableStateFlow(false)
    override val isInitialized: StateFlow<Boolean> = _isInitialized.asStateFlow()

    private val downloadManager: MangaDownloadManager by injectLazy()

    // Supervisor: one collector's failure must neither crash
    // the process nor permanently cancel registration.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val sourcesMapFlow = MutableStateFlow(ConcurrentHashMap<Long, MangaSource>())

    private val stubSourcesMap = ConcurrentHashMap<Long, StubMangaSource>()

    override val catalogueSources: Flow<List<CatalogueSource>> = sourcesMapFlow.map {
        it.values.filterIsInstance<CatalogueSource>()
    }

    init {
        scope.launch {
            try {
                extensionManager.installedExtensionsFlow
                    .collectLatest { extensions ->
                        try {
                            val mutableMap = ConcurrentHashMap<Long, MangaSource>(
                                mapOf(
                                    LocalMangaSource.ID to LocalMangaSource(
                                        context,
                                        Injekt.get(),
                                        Injekt.get(),
                                    ),
                                ),
                            )
                            extensions.forEach { extension ->
                                extension.sources.forEach { source ->
                                    // Extension getters are third-party
                                    // code: a source whose id/lang/name
                                    // throws (or returns null from Java)
                                    // is skipped, never allowed to crash
                                    // registration at cold start.
                                    runCatching {
                                        // Stub first: a source whose
                                        // name/lang throws must not
                                        // stay in the raw catalogue.
                                        val stub = StubMangaSource.from(source)
                                        mutableMap[stub.id] = source
                                        registerStubSource(stub)
                                    }.onFailure { e ->
                                        if (e is CancellationException) throw e
                                        logcat(LogPriority.ERROR, e) {
                                            "Skipping source with unreadable identity"
                                        }
                                    }
                                }
                            }
                            sourcesMapFlow.value = mutableMap
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            logcat(LogPriority.ERROR, e) { "Source registration failed" }
                        }
                        _isInitialized.value = true
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Source registration collector failed" }
                _isInitialized.value = true
            }
        }

        scope.launch {
            try {
                sourceRepository.subscribeAllManga()
                    .collectLatest { sources ->
                        val mutableMap = stubSourcesMap.toMutableMap()
                        sources.forEach {
                            mutableMap[it.id] = it
                        }
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Stub source collector failed" }
            }
        }
    }

    override fun get(sourceKey: Long): MangaSource? {
        return sourcesMapFlow.value[sourceKey]
    }

    override fun getOrStub(sourceKey: Long): MangaSource {
        return sourcesMapFlow.value[sourceKey] ?: stubSourcesMap.getOrPut(sourceKey) {
            // The stub read is a DB round-trip on the caller's
            // thread (catalogue construction): a DB failure
            // degrades to a blank stub instead of crashing.
            runCatching { runBlocking { createStubSource(sourceKey) } }
                .getOrElse { e ->
                    if (e is CancellationException) throw e
                    logcat(LogPriority.ERROR, e) { "Stub source read failed for $sourceKey" }
                    StubMangaSource(id = sourceKey, lang = "", name = "")
                }
        }
    }

    override fun getOnlineSources() = sourcesMapFlow.value.values.filterIsInstance<HttpSource>()

    override fun getCatalogueSources() = sourcesMapFlow.value.values.filterIsInstance<CatalogueSource>()

    override fun getStubSources(): List<StubMangaSource> {
        val onlineSourceIds = getOnlineSources().map { it.id }
        return stubSourcesMap.values.filterNot { it.id in onlineSourceIds }
    }

    private fun registerStubSource(source: StubMangaSource) {
        scope.launch {
            try {
                val dbSource = sourceRepository.getStubMangaSource(source.id)
                if (dbSource == source) return@launch
                sourceRepository.upsertStubMangaSource(source.id, source.lang, source.name)
                if (dbSource != null) {
                    downloadManager.renameSource(dbSource, source)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Stub source registration failed for ${source.id}" }
            }
        }
    }

    private suspend fun createStubSource(id: Long): StubMangaSource {
        sourceRepository.getStubMangaSource(id)?.let {
            return it
        }
        extensionManager.getSourceData(id)?.let {
            registerStubSource(it)
            return it
        }
        return StubMangaSource(id = id, lang = "", name = "")
    }
}
