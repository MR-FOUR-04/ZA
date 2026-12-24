package eu.kanade.tachiyomi.ui.reader.loader

import aniyomi.util.DataSaver
import aniyomi.util.DataSaver.Companion.getImage
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.cache.ChapterCache
import eu.kanade.tachiyomi.data.database.models.manga.toDomainChapter
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.suspendCancellableCoroutine
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.lang.withIOContext
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.IOException
import java.util.Collections
import java.util.concurrent.PriorityBlockingQueue
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.min

/**
 * Loader used to load chapters from an online source.
 */
internal class HttpPageLoader(
    private val chapter: ReaderChapter,
    private val source: HttpSource,
    private val chapterCache: ChapterCache = Injekt.get(),
    // SY -->
    private val sourcePreferences: SourcePreferences = Injekt.get(),
    // SY <--
) : PageLoader() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * A queue used to manage requests one by one while allowing priorities.
     */
    private val queue = PriorityBlockingQueue<PriorityPage>()

    private val preloadSize = 4

    // SY -->
    private val dataSaver = DataSaver(source, sourcePreferences)
    // SY <--

    // Pages currently being fetched, so duplicate queue entries (visible page +
    // preload, or a manual retry racing a preload) never download twice.
    private val inFlight = Collections.synchronizedSet(mutableSetOf<ReaderPage>())

    init {
        // Two workers: a single serial queue meant one slow preload image
        // blocked the page the user is actually looking at on weak networks.
        // Priority still orders pending work; concurrency stays low so sources
        // are not hammered.
        repeat(WORKER_COUNT) {
            scope.launchIO {
                flow {
                    while (true) {
                        emit(runInterruptible { queue.take() }.page)
                    }
                }
                    .filter { it.status == Page.State.Queue && inFlight.add(it) }
                    .collect { page ->
                        try {
                            internalLoadPage(page)
                        } finally {
                            inFlight.remove(page)
                        }
                    }
            }
        }
    }

    override var isLocal: Boolean = false

    /**
     * Returns the page list for a chapter. It tries to return the page list from the local cache,
     * otherwise fallbacks to network.
     */
    override suspend fun getPages(): List<ReaderPage> {
        val cached = try {
            chapterCache.getPageListFromCache(chapter.chapter.toDomainChapter()!!)
        } catch (e: Throwable) {
            if (e is CancellationException) {
                throw e
            }
            null
        }
        // A cached empty/blank list (source hiccup saved on recycle) must not
        // blank the chapter forever: fall through to the network.
        val pages = cached?.takeIf { list -> list.any { it.url.isNotBlank() || !it.imageUrl.isNullOrBlank() } }
            ?: source.getPageList(chapter.chapter)
        return pages.mapIndexed { index, page ->
            // Don't trust sources and use our own indexing
            ReaderPage(index, page.url, page.imageUrl, page.musicKey)
        }
    }

    /**
     * Loads a page through the queue. Handles re-enqueueing pages if they were evicted from the cache.
     */
    override suspend fun loadPage(page: ReaderPage) = withIOContext {
        val imageUrl = page.imageUrl

        // Check if the image has been deleted
        if (page.status == Page.State.Ready &&
            imageUrl != null &&
            !chapterCache.isImageInCache(
                imageUrl,
            )
        ) {
            page.status = Page.State.Queue
        }

        // Automatically retry failed pages when subscribed to this page.
        // A cached image alongside an error means the cached bytes failed to
        // decode; evict them (and re-resolve the URL when possible) or the
        // retry would serve the same corrupt bytes forever.
        if (page.status is Page.State.Error) {
            page.imageUrl?.takeIf { chapterCache.isImageInCache(it) }?.let {
                chapterCache.removeImage(it)
                if (page.url.isNotBlank() && page.url != it) {
                    page.imageUrl = null
                }
            }
            page.status = Page.State.Queue
        }

        val queuedPages = mutableListOf<PriorityPage>()
        if (page.status == Page.State.Queue) {
            queuedPages += PriorityPage(page, 1).also { queue.offer(it) }
        }
        queuedPages += preloadNextPages(page, preloadSize)

        suspendCancellableCoroutine<Nothing> { continuation ->
            continuation.invokeOnCancellation {
                queuedPages.forEach {
                    if (it.page.status == Page.State.Queue) {
                        queue.remove(it)
                    }
                }
            }
        }
    }

    /**
     * Retries a page. This method is only called from user interaction on the viewer.
     */
    override fun retryPage(page: ReaderPage) {
        // Force a real retry even when the page is Ready but failed to decode
        // (corrupt/non-image bytes in cache): previously the queue filter
        // dropped the entry because status was not Queue, so the retry
        // button did nothing. Evict the cached bytes and, when the page URL
        // can re-resolve it, drop the image URL too so an expired signed URL
        // is refreshed instead of failing identically forever.
        page.imageUrl?.let { chapterCache.removeImage(it) }
        if (page.url.isNotBlank() && page.url != page.imageUrl) {
            page.imageUrl = null
        }
        page.stream = null
        page.status = Page.State.Queue
        queue.offer(PriorityPage(page, 2))
    }

    override fun recycle() {
        super.recycle()
        scope.cancel()
        queue.clear()

        // Cache current page list progress for online chapters to allow a faster reopen
        chapter.pages?.let { pages ->
            launchIO {
                try {
                    // Convert to pages without reader information
                    val pagesToSave = pages.map { Page(it.index, it.url, it.imageUrl, it.musicKey) }
                    chapterCache.putPageListToCache(
                        chapter.chapter.toDomainChapter()!!,
                        pagesToSave,
                    )
                } catch (e: Throwable) {
                    if (e is CancellationException) {
                        throw e
                    }
                }
            }
        }
    }

    /**
     * Preloads the given [amount] of pages after the [currentPage] with a lower priority.
     *
     * @return a list of [PriorityPage] that were added to the [queue]
     */
    private fun preloadNextPages(currentPage: ReaderPage, amount: Int): List<PriorityPage> {
        val pageIndex = currentPage.index
        val pages = currentPage.chapter.pages ?: return emptyList()
        if (pageIndex == pages.lastIndex) return emptyList()

        return pages
            .subList(pageIndex + 1, min(pageIndex + 1 + amount, pages.size))
            .mapNotNull {
                if (it.status == Page.State.Queue) {
                    PriorityPage(it, 0).apply { queue.offer(this) }
                } else {
                    null
                }
            }
    }

    /**
     * Loads the page, retrieving the image URL and downloading the image if necessary.
     * Downloaded images are stored in the chapter cache.
     *
     * @param page the page whose source image has to be downloaded.
     */
    private suspend fun internalLoadPage(page: ReaderPage) {
        var attempt = 0
        while (true) {
            try {
                if (page.imageUrl.isNullOrEmpty()) {
                    page.status = Page.State.LoadPage
                    page.imageUrl = source.getImageUrl(page)
                }
                val imageUrl = page.imageUrl?.takeIf { it.isNotBlank() }
                    ?: throw IOException("Source returned no image URL for page ${page.number}")

                if (!chapterCache.isImageInCache(imageUrl)) {
                    page.status = Page.State.DownloadImage
                    val imageResponse = source.getImage(page, dataSaver)
                    chapterCache.putImageToCache(imageUrl, imageResponse)
                }

                page.stream = { chapterCache.getImageFile(imageUrl).inputStream() }
                page.status = Page.State.Ready
                return
            } catch (e: CancellationException) {
                if (page.status !is Page.State.Ready) {
                    page.status = Page.State.Queue
                }
                throw e
            } catch (e: Throwable) {
                attempt++
                val httpCode = (e as? HttpException)?.code
                // Expired signed image URLs answer 403/410; re-resolving from
                // the page URL once gets a fresh one.
                val canReResolve = page.url.isNotBlank() && !page.imageUrl.isNullOrEmpty() && page.url != page.imageUrl
                if (canReResolve && (httpCode == 403 || httpCode == 410) && attempt <= MAX_ATTEMPTS) {
                    page.imageUrl?.let { chapterCache.removeImage(it) }
                    page.imageUrl = null
                    continue
                }
                val transient = e is IOException ||
                    httpCode == 408 || httpCode == 429 || (httpCode != null && httpCode >= 500)
                if (transient && attempt < MAX_ATTEMPTS) {
                    val retryAfterMs = (e as? HttpException)?.retryAfterSeconds
                        ?.times(1000)?.coerceIn(0, MAX_RETRY_AFTER_MS)
                    delay(retryAfterMs ?: (RETRY_BASE_DELAY_MS shl (attempt - 1)))
                    continue
                }
                // Leave the page re-resolvable so a manual retry does not
                // replay the same dead image URL.
                if (canReResolve) {
                    page.imageUrl = null
                }
                page.status = Page.State.Error(e)
                return
            }
        }
    }

    private companion object {
        const val WORKER_COUNT = 2
        const val MAX_ATTEMPTS = 3
        const val RETRY_BASE_DELAY_MS = 800L
        const val MAX_RETRY_AFTER_MS = 15_000L
    }
}

/**
 * Data class used to keep ordering of pages in order to maintain priority.
 */
private class PriorityPage(
    val page: ReaderPage,
    val priority: Int,
) : Comparable<PriorityPage> {
    companion object {
        private val idGenerator = AtomicInteger()
    }

    private val identifier = idGenerator.incrementAndGet()

    override fun compareTo(other: PriorityPage): Int {
        val p = other.priority.compareTo(priority)
        return if (p != 0) p else identifier.compareTo(other.identifier)
    }
}
