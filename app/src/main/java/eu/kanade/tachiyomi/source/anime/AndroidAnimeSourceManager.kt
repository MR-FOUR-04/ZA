package eu.kanade.tachiyomi.source.anime

import android.content.Context
import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import eu.kanade.tachiyomi.data.download.anime.AnimeDownloadManager
import eu.kanade.tachiyomi.extension.anime.AnimeExtensionManager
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
import tachiyomi.domain.source.anime.model.StubAnimeSource
import tachiyomi.domain.source.anime.repository.AnimeStubSourceRepository
import tachiyomi.domain.source.anime.service.AnimeSourceManager
import tachiyomi.source.local.entries.anime.LocalAnimeSource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import uy.kohesive.injekt.injectLazy
import java.util.concurrent.ConcurrentHashMap

class AndroidAnimeSourceManager(
    private val context: Context,
    private val extensionManager: AnimeExtensionManager,
    private val sourceRepository: AnimeStubSourceRepository,
) : AnimeSourceManager {

    private val _isInitialized = MutableStateFlow(false)
    override val isInitialized: StateFlow<Boolean> = _isInitialized.asStateFlow()

    private val downloadManager: AnimeDownloadManager by injectLazy()

    // Supervisor: one collector's failure must neither crash
    // the process nor permanently cancel registration.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val sourcesMapFlow = MutableStateFlow(ConcurrentHashMap<Long, AnimeSource>())

    private val stubSourcesMap = ConcurrentHashMap<Long, StubAnimeSource>()

    override val sources: Flow<List<AnimeSource>> = sourcesMapFlow.map { it.values.toList() }

    init {
        scope.launch {
            try {
                extensionManager.installedExtensionsFlow
                    .collectLatest { extensions ->
                        try {
                            val mutableMap = ConcurrentHashMap<Long, AnimeSource>(
                                mapOf(
                                    LocalAnimeSource.ID to LocalAnimeSource(
                                        context,
                                        Injekt.get(),
                                        Injekt.get(),
                                        Injekt.get(),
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
                                        val stub = StubAnimeSource.from(source)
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
                sourceRepository.subscribeAllAnime()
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

    override fun get(sourceKey: Long): AnimeSource? {
        return sourcesMapFlow.value[sourceKey]
    }

    override fun getOrStub(sourceKey: Long): AnimeSource {
        return sourcesMapFlow.value[sourceKey] ?: stubSourcesMap.getOrPut(sourceKey) {
            // The stub read is a DB round-trip on the caller's
            // thread (catalogue construction): a DB failure
            // degrades to a blank stub instead of crashing.
            runCatching { runBlocking { createStubSource(sourceKey) } }
                .getOrElse { e ->
                    if (e is CancellationException) throw e
                    logcat(LogPriority.ERROR, e) { "Stub source read failed for $sourceKey" }
                    StubAnimeSource(id = sourceKey, lang = "", name = "")
                }
        }
    }

    override fun getAll(): List<AnimeSource> = sourcesMapFlow.value.values.toList()

    override fun getOnlineSources(): List<AnimeHttpSource> {
        return sourcesMapFlow.value.values.filterIsInstance<AnimeHttpSource>()
    }

    override fun getStubSources(): List<StubAnimeSource> {
        val onlineSourceIds = getAll().map { it.id }
        return stubSourcesMap.values.filterNot { it.id in onlineSourceIds }
    }

    private fun registerStubSource(source: StubAnimeSource) {
        scope.launch {
            try {
                val dbSource = sourceRepository.getStubAnimeSource(source.id)
                if (dbSource == source) return@launch
                sourceRepository.upsertStubAnimeSource(source.id, source.lang, source.name)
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

    private suspend fun createStubSource(id: Long): StubAnimeSource {
        sourceRepository.getStubAnimeSource(id)?.let {
            return it
        }
        extensionManager.getSourceData(id)?.let {
            registerStubSource(it)
            return it
        }
        return StubAnimeSource(id = id, lang = "", name = "")
    }
}
