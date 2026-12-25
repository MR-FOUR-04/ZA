package eu.kanade.tachiyomi.data.coil

import androidx.core.net.toUri
import coil3.Extras
import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.disk.DiskCache
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.getOrDefault
import coil3.request.Options
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import eu.kanade.tachiyomi.data.cache.AnimeBackgroundCache
import eu.kanade.tachiyomi.data.cache.AnimeCoverCache
import eu.kanade.tachiyomi.data.coil.AnimeImageFetcher.Companion.USE_CUSTOM_COVER_KEY
import eu.kanade.tachiyomi.network.await
import logcat.LogPriority
import okhttp3.CacheControl
import okhttp3.Call
import okhttp3.Request
import okhttp3.Response
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import okio.Source
import okio.buffer
import okio.sink
import okio.source
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.entries.anime.model.AnimeCover
import tachiyomi.domain.source.anime.service.AnimeSourceManager
import uy.kohesive.injekt.injectLazy
import java.io.File
import java.io.IOException

/**
 * A [Fetcher] that fetches cover image for [Anime] object.
 *
 * It uses [Anime.thumbnailUrl] if custom cover is not set by the user.
 * Disk caching for library items is handled by [AnimeCoverCache], otherwise
 * handled by Coil's [DiskCache].
 *
 * Available request parameter:
 * - [USE_CUSTOM_COVER_KEY]: Use custom cover if set by user, default is true
 */
class AnimeImageFetcher(
    private val url: String?,
    private val isLibraryAnime: Boolean,
    private val options: Options,
    private val coverFileLazy: Lazy<File?>,
    private val customCoverFileLazy: Lazy<File>,
    private val diskCacheKeyLazy: Lazy<String>,
    private val sourceLazy: Lazy<AnimeHttpSource?>,
    private val callFactoryLazy: Lazy<Call.Factory>,
    private val imageLoader: ImageLoader,
) : Fetcher {

    private val diskCacheKey: String
        get() = diskCacheKeyLazy.value

    override suspend fun fetch(): FetchResult {
        // Use custom cover if exists
        val useCustomCover = options.extras.getOrDefault(USE_CUSTOM_COVER_KEY)
        if (useCustomCover) {
            val customCoverFile = customCoverFileLazy.value
            if (customCoverFile.exists()) {
                return fileLoader(customCoverFile)
            }
        }

        // diskCacheKey is thumbnail_url
        if (url == null) error("No cover specified")
        // Relative/protocol-relative thumbnails resolve against the
        // owning source's site root; only a non-network value (local
        // file path, content URI) falls through to file handling.
        val resolvedUrl = CoverFetchSupport.resolveCoverUrl(url, sourceLazy.value?.baseUrl)
        return when {
            resolvedUrl != null -> httpLoader(resolvedUrl)

            url.startsWith("file://") || url.startsWith("/") ->
                fileLoader(File(url.substringAfter("file://")))

            url.startsWith("content") -> uniFileLoader(url)

            else -> error("Invalid image")
        }
    }

    private fun uniFileLoader(urlString: String): FetchResult {
        val uniFile = UniFile.fromUri(options.context, urlString.toUri())!!
        val tempFile = uniFile.openInputStream().source().buffer()
        return SourceFetchResult(
            source = ImageSource(source = tempFile, fileSystem = FileSystem.SYSTEM),
            mimeType = "image/*",
            dataSource = DataSource.DISK,
        )
    }

    private fun fileLoader(file: File): FetchResult {
        return SourceFetchResult(
            source = ImageSource(
                file = file.toOkioPath(),
                fileSystem = FileSystem.SYSTEM,
                diskCacheKey = diskCacheKey,
            ),
            mimeType = "image/*",
            dataSource = DataSource.DISK,
        )
    }

    private suspend fun httpLoader(resolvedUrl: String): FetchResult {
        // Only cache separately if it's a library item
        val libraryCoverCacheFile = if (isLibraryAnime) {
            coverFileLazy.value ?: error("No cover specified")
        } else {
            null
        }
        if (libraryCoverCacheFile?.exists() == true && options.diskCachePolicy.readEnabled) {
            if (CoverFetchSupport.isImageFile(libraryCoverCacheFile)) {
                return fileLoader(libraryCoverCacheFile)
            }
            // A cached non-image (HTML challenge page, empty body)
            // would decode-fail forever and suppress re-download.
            libraryCoverCacheFile.delete()
        }

        var snapshot = readFromDiskCache()
        if (snapshot != null && !CoverFetchSupport.isImageFile(snapshot.data.toFile())) {
            snapshot.close()
            imageLoader.diskCache?.remove(diskCacheKey)
            snapshot = null
        }
        try {
            // Fetch from disk cache
            if (snapshot != null) {
                val snapshotCoverCache = moveSnapshotToCoverCache(snapshot, libraryCoverCacheFile)
                if (snapshotCoverCache != null) {
                    // Read from cover cache after added to library
                    return fileLoader(snapshotCoverCache)
                }

                // Read from snapshot
                return SourceFetchResult(
                    source = snapshot.toImageSource(),
                    mimeType = "image/*",
                    dataSource = DataSource.DISK,
                )
            }

            // Fetch from network
            val response = executeNetworkRequest(resolvedUrl)
            val responseBody = checkNotNull(response.body) { "Null response source" }
            try {
                // Read from cover cache after library manga cover updated
                val responseCoverCache = writeResponseToCoverCache(response, libraryCoverCacheFile)
                if (responseCoverCache != null) {
                    return fileLoader(responseCoverCache)
                }

                // Read from disk cache
                snapshot = writeToDiskCache(response)
                if (snapshot != null) {
                    return SourceFetchResult(
                        source = snapshot.toImageSource(),
                        mimeType = "image/*",
                        dataSource = DataSource.NETWORK,
                    )
                }

                // Read from response if cache is unused or unusable
                return SourceFetchResult(
                    source = ImageSource(source = responseBody.source(), fileSystem = FileSystem.SYSTEM),
                    mimeType = "image/*",
                    dataSource = if (response.cacheResponse != null) DataSource.DISK else DataSource.NETWORK,
                )
            } catch (e: Exception) {
                responseBody.close()
                throw e
            }
        } catch (e: Exception) {
            snapshot?.close()
            throw e
        }
    }

    private suspend fun executeNetworkRequest(resolvedUrl: String): Response {
        // First attempt: the source's own client (cookies/Cloudflare
        // state) with its sanitized headers plus a site-root Referer
        // for hotlink-protected cover CDNs.
        val source = sourceLazy.value
        val firstFailure = try {
            val response = (source?.client ?: callFactoryLazy.value)
                .newCall(
                    newRequest(
                        resolvedUrl,
                        CoverFetchSupport.coverHeaders(source?.headers, source?.baseUrl),
                    ),
                )
                .await()
            if (response.isSuccessful || response.code == HTTP_NOT_MODIFIED) {
                if (response.code == HTTP_NOT_MODIFIED ||
                    CoverFetchSupport.isImageResponse(response)
                ) {
                    return response
                }
                response.close()
                IOException("Cover response is not an image")
            } else {
                val code = response.code
                response.close()
                IOException("Cover request failed: HTTP $code")
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            e
        }

        // One bare retry, never more: generic client, User-Agent
        // only (no Referer/session headers some CDNs reject), and
        // http upgraded to https. A 403 from hotlink protection or
        // a dead cleartext host often succeeds this way.
        val retryUrl = CoverFetchSupport.httpsUpgraded(resolvedUrl)
        val retry = callFactoryLazy.value
            .newCall(newRequest(retryUrl, CoverFetchSupport.minimalHeaders(source?.headers)))
            .await()
        if ((retry.isSuccessful || retry.code == HTTP_NOT_MODIFIED) &&
            (retry.code == HTTP_NOT_MODIFIED || CoverFetchSupport.isImageResponse(retry))
        ) {
            return retry
        }
        retry.close()
        throw firstFailure
    }

    private fun newRequest(requestUrl: String, headers: okhttp3.Headers): Request {
        val request = Request.Builder().apply {
            url(requestUrl)
            headers(headers)
        }

        when {
            options.networkCachePolicy.readEnabled -> {
                // don't take up okhttp cache
                request.cacheControl(CACHE_CONTROL_NO_STORE)
            }

            else -> {
                // This causes the request to fail with a 504 Unsatisfiable Request.
                request.cacheControl(CACHE_CONTROL_NO_NETWORK_NO_CACHE)
            }
        }

        return request.build()
    }

    private fun moveSnapshotToCoverCache(snapshot: DiskCache.Snapshot, cacheFile: File?): File? {
        if (cacheFile == null) return null
        return try {
            imageLoader.diskCache?.run {
                fileSystem.source(snapshot.data).use { input ->
                    writeSourceToCoverCache(input, cacheFile)
                }
                remove(diskCacheKey)
            }
            cacheFile.takeIf { it.exists() }
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Failed to write snapshot data to cover cache ${cacheFile.name}" }
            null
        }
    }

    private fun writeResponseToCoverCache(response: Response, cacheFile: File?): File? {
        if (cacheFile == null || !options.diskCachePolicy.writeEnabled) return null
        return try {
            response.peekBody(Long.MAX_VALUE).source().use { input ->
                writeSourceToCoverCache(input, cacheFile)
            }
            cacheFile.takeIf { it.exists() }
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Failed to write response data to cover cache ${cacheFile.name}" }
            null
        }
    }

    private fun writeSourceToCoverCache(input: Source, cacheFile: File) {
        cacheFile.parentFile?.mkdirs()
        cacheFile.delete()
        try {
            cacheFile.sink().buffer().use { output ->
                output.writeAll(input)
            }
        } catch (e: Exception) {
            cacheFile.delete()
            throw e
        }
    }

    private fun readFromDiskCache(): DiskCache.Snapshot? {
        return if (options.diskCachePolicy.readEnabled) {
            imageLoader.diskCache?.openSnapshot(diskCacheKey)
        } else {
            null
        }
    }

    private fun writeToDiskCache(
        response: Response,
    ): DiskCache.Snapshot? {
        val diskCache = imageLoader.diskCache
        val editor = diskCache?.openEditor(diskCacheKey) ?: return null
        try {
            diskCache.fileSystem.write(editor.data) {
                response.body.source().readAll(this)
            }
            return editor.commitAndOpenSnapshot()
        } catch (e: Exception) {
            try {
                editor.abort()
            } catch (ignored: Exception) {
            }
            throw e
        }
    }

    private fun DiskCache.Snapshot.toImageSource(): ImageSource {
        return ImageSource(
            file = data,
            fileSystem = FileSystem.SYSTEM,
            diskCacheKey = diskCacheKey,
            closeable = this,
        )
    }

    class AnimeFactory(
        private val callFactoryLazy: Lazy<Call.Factory>,
    ) : Fetcher.Factory<Anime> {

        private val coverCache: AnimeCoverCache by injectLazy()
        private val backgroundCache: AnimeBackgroundCache by injectLazy()
        private val sourceManager: AnimeSourceManager by injectLazy()

        override fun create(data: Anime, options: Options, imageLoader: ImageLoader): Fetcher {
            val isBackground = options.useBackground
            val url = if (isBackground) data.backgroundUrl else data.thumbnailUrl

            val coverCacheLazy = if (isBackground) {
                lazy { backgroundCache.getBackgroundFile(url) }
            } else {
                lazy { coverCache.getCoverFile(url) }
            }

            val customCoverCacheLazy = if (isBackground) {
                lazy { backgroundCache.getCustomBackgroundFile(data.id) }
            } else {
                lazy { coverCache.getCustomCoverFile(data.id) }
            }

            return AnimeImageFetcher(
                url = url,
                isLibraryAnime = data.favorite,
                options = options,
                coverFileLazy = coverCacheLazy,
                customCoverFileLazy = customCoverCacheLazy,
                diskCacheKeyLazy = lazy { imageLoader.components.key(data, options)!! },
                sourceLazy = lazy { sourceManager.get(data.source) as? AnimeHttpSource },
                callFactoryLazy = callFactoryLazy,
                imageLoader = imageLoader,
            )
        }
    }

    class AnimeCoverFactory(
        private val callFactoryLazy: Lazy<Call.Factory>,
    ) : Fetcher.Factory<AnimeCover> {

        private val coverCache: AnimeCoverCache by injectLazy()
        private val sourceManager: AnimeSourceManager by injectLazy()

        override fun create(data: AnimeCover, options: Options, imageLoader: ImageLoader): Fetcher {
            return AnimeImageFetcher(
                url = data.url,
                isLibraryAnime = data.isAnimeFavorite,
                options = options,
                coverFileLazy = lazy { coverCache.getCoverFile(data.url) },
                customCoverFileLazy = lazy { coverCache.getCustomCoverFile(data.animeId) },
                diskCacheKeyLazy = lazy { imageLoader.components.key(data, options)!! },
                sourceLazy = lazy { sourceManager.get(data.sourceId) as? AnimeHttpSource },
                callFactoryLazy = callFactoryLazy,
                imageLoader = imageLoader,
            )
        }
    }

    companion object {
        val USE_CUSTOM_COVER_KEY = Extras.Key(true)

        private val CACHE_CONTROL_NO_STORE = CacheControl.Builder().noStore().build()
        private val CACHE_CONTROL_NO_NETWORK_NO_CACHE = CacheControl.Builder().noCache().onlyIfCached().build()

        private const val HTTP_NOT_MODIFIED = 304
    }
}
