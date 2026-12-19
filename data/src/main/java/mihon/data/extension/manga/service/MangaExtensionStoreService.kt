package mihon.data.extension.manga.service

import eu.kanade.tachiyomi.extension.manga.model.MangaExtension
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.awaitSuccess
import kotlinx.serialization.decodeFromByteArray
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.okio.decodeFromBufferedSource
import kotlinx.serialization.protobuf.ProtoBuf
import logcat.LogPriority
import mihon.data.extension.manga.model.NetworkLegacyMangaExtension
import mihon.data.extension.manga.model.NetworkLegacyMangaExtensionRepo
import mihon.data.extension.manga.model.NetworkMangaExtensionStore
import mihon.data.extension.manga.model.toAvailableExtensions
import mihon.domain.extension.manga.model.MangaExtensionStore
import okio.BufferedSource
import okio.buffer
import okio.gzip
import tachiyomi.core.common.util.system.logcat
import kotlin.coroutines.cancellation.CancellationException

class MangaExtensionStoreService(
    private val network: NetworkHelper,
    private val json: Json,
    private val protoBuf: ProtoBuf,
) {
    suspend fun fetch(indexUrl: String): Result<MangaExtensionStore> {
        // indexV2 redirects are followed in a bounded loop, never
        // by unbounded recursion: a self-referencing or cyclic
        // store index fails fast instead of hanging the add-store
        // flow through thousands of nested fetches.
        val visitedUrls = mutableSetOf<String>()
        var currentIndexUrl = indexUrl
        var hops = 0
        while (true) {
            if (hops > MAX_INDEX_V2_HOPS || !visitedUrls.add(currentIndexUrl)) {
                val error = IllegalStateException(
                    "Extension store indexV2 redirect loop at '$currentIndexUrl'",
                )
                logcat(LogPriority.ERROR, error) { "Failed to add extension store '$currentIndexUrl'" }
                return Result.failure(error)
            }
            hops++
            when (val step = fetchOnce(currentIndexUrl)) {
                is FetchStep.Done -> return step.result
                is FetchStep.Redirect -> currentIndexUrl = step.url
            }
        }
    }

    private sealed interface FetchStep {
        data class Done(val result: Result<MangaExtensionStore>) : FetchStep
        data class Redirect(val url: String) : FetchStep
    }

    private suspend fun fetchOnce(indexUrl: String): FetchStep {
        var updatedIndexUrl: String = indexUrl
        return try {
            val response = network.client.newCall(GET(updatedIndexUrl)).awaitSuccess()
            response.body.source().decompressIfGzipped().use { source ->
                val networkStore = when (source.peek().readByte()) {
                    // "[..."
                    0x5B.toByte() -> run {
                        if (!indexUrl.endsWith("/index.min.json")) {
                            throw IllegalArgumentException("Provided legacy store url is not valid")
                        }
                        updatedIndexUrl = indexUrl.replace("/index.min.json", "/repo.json")
                        network.client.newCall(GET(updatedIndexUrl)).awaitSuccess().body.source().use {
                            json.decodeFromBufferedSource<NetworkLegacyMangaExtensionRepo>(it)
                        }
                    }

                    // "{..."
                    0x7B.toByte() -> try {
                        json.decodeFromBufferedSource<NetworkLegacyMangaExtensionRepo>(source.peek())
                    } catch (_: IllegalArgumentException) {
                        json.decodeFromBufferedSource<NetworkMangaExtensionStore>(source)
                    }

                    else -> protoBuf.decodeFromByteArray<NetworkMangaExtensionStore>(source.readByteArray())
                }

                // A redirect returns before conversion, exactly
                // as the recursive original did: the legacy repo
                // is never converted when its indexV2 is followed.
                val redirectUrl = (networkStore as? NetworkLegacyMangaExtensionRepo)?.indexV2
                if (redirectUrl != null) {
                    FetchStep.Redirect(redirectUrl)
                } else {
                    FetchStep.Done(Result.success(networkStore.toExtensionStore(updatedIndexUrl)))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) {
                "Failed to add extension store '$updatedIndexUrl'"
            }
            FetchStep.Done(Result.failure(e))
        }
    }

    suspend fun getExtensions(store: MangaExtensionStore): Result<List<MangaExtension.Available>> {
        return try {
            val extensions = if (store.extensionListUrl != null) {
                val response = network.client.newCall(GET(store.extensionListUrl!!)).awaitSuccess()
                response.body.source().decompressIfGzipped().use { source ->
                    when (source.peek().readByte()) {
                        // "{..."
                        0x7B.toByte() -> json.decodeFromBufferedSource<NetworkMangaExtensionStore.ExtensionList>(source)

                        else -> protoBuf.decodeFromByteArray<NetworkMangaExtensionStore.ExtensionList>(
                            source.readByteArray(),
                        )
                    }
                        .toAvailableExtensions(store)
                }
            } else if (!store.isLegacy) {
                val response = network.client.newCall(GET(store.indexUrl)).awaitSuccess()
                response.body.source().decompressIfGzipped().use { source ->
                    when (source.peek().readByte()) {
                        // "{..."
                        0x7B.toByte() -> json.decodeFromBufferedSource<NetworkMangaExtensionStore>(source)

                        else -> protoBuf.decodeFromByteArray<NetworkMangaExtensionStore>(source.readByteArray())
                    }
                        .extensionList!!
                        .toAvailableExtensions(store)
                }
            } else {
                val storeBaseUrl = store.indexUrl.removeSuffix("/repo.json")
                val response = network.client.newCall(GET("$storeBaseUrl/index.min.json")).awaitSuccess()
                response.body.source().use { source ->
                    json.decodeFromBufferedSource<List<NetworkLegacyMangaExtension>>(source)
                        .map { it.toAvailableExtension(store, storeBaseUrl) }
                }
            }
            Result.success(extensions)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun BufferedSource.decompressIfGzipped(): BufferedSource {
        val isGzip = peek().use { peeked ->
            try {
                peeked.readShort().toInt() == 0x1f8b
            } catch (_: Exception) {
                false
            }
        }

        return if (isGzip) gzip().buffer() else this
    }

    private companion object {
        const val MAX_INDEX_V2_HOPS = 3
    }
}
