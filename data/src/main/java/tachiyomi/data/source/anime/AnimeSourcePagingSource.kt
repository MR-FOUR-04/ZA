package tachiyomi.data.source.anime

import androidx.paging.PagingState
import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.animesource.model.AnimeFilterList
import eu.kanade.tachiyomi.animesource.model.AnimesPage
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.network.HttpException
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.domain.source.anime.repository.AnimeSourcePagingSourceType

class AnimeSourceSearchPagingSource(
    source: AnimeSource,
    val query: String,
    val filters: AnimeFilterList,
) : AnimeSourcePagingSource(source) {
    override suspend fun requestNextPage(currentPage: Int): AnimesPage {
        return source.getSearchAnime(currentPage, query, filters)
    }
}

class AnimeSourcePopularPagingSource(source: AnimeSource) : AnimeSourcePagingSource(source) {
    override suspend fun requestNextPage(currentPage: Int): AnimesPage {
        return source.getPopularAnime(currentPage)
    }
}

class AnimeSourceLatestPagingSource(source: AnimeSource) : AnimeSourcePagingSource(source) {
    override suspend fun requestNextPage(currentPage: Int): AnimesPage {
        return source.getLatestUpdates(currentPage)
    }
}

abstract class AnimeSourcePagingSource(
    protected val source: AnimeSource,
) : AnimeSourcePagingSourceType() {

    abstract suspend fun requestNextPage(currentPage: Int): AnimesPage

    /**
     * Entry urls already handed to the presenter by this
     * instance. Dedupe lives here, in [load], never in a
     * PagingData transform: a stateful transform re-runs when
     * a cached generation is re-presented (rotation, back
     * navigation, returning after a tier raise) and would
     * filter out every item it had already seen. A new
     * PagingSource instance is created per refresh/generation
     * by the paging source factory, so the set starts clean
     * on refresh and persists across the append (and any
     * prepend) loads of one generation; re-presentation
     * replays the loaded pages without re-running [load].
     * The url is the dedupe key because the catalogue grid
     * keys by local DB id, and that id derives from the
     * entry url through network-to-local conversion: two
     * entries with the same url are the same grid item.
     */
    private val seenUrls = mutableSetOf<String>()

    /**
     * Loads in a row that returned no new entry. A source
     * that repeats itself forever would otherwise churn
     * appends without limit — every load returns an empty
     * page with a next key, and the presenter asks again.
     * After [MAX_CONSECUTIVE_ALL_DUPLICATE_LOADS] such
     * loads pagination ends instead; any load carrying a
     * new entry resets the count.
     */
    private var consecutiveAllDuplicateLoads = 0

    override suspend fun load(params: LoadParams<Long>): LoadResult<Long, SAnime> {
        var page = params.key ?: 1
        var duplicatePages = 0

        while (true) {
            val animesPage = try {
                // Bounded automatic retry for transient failures
                // (network drops, 408/429/5xx) honoring a short
                // Retry-After. An empty successful page is an
                // empty state, not an error: the catalogue UI
                // already owns that presentation.
                requestPageWithRetry(page.toInt())
            } catch (e: CancellationException) {
                // Only this load's own cancellation propagates:
                // ensureActive rethrows when the load's job is
                // cancelled, so a real cancellation reaches the
                // caller and never surfaces as a retryable
                // error page. A CancellationException the
                // source raised internally (its own timeout)
                // while this load is still active is a load
                // failure like any other: a retryable error.
                currentCoroutineContext().ensureActive()
                return LoadResult.Error(e)
            } catch (e: Exception) {
                // Nothing was added to the seen set for this
                // page, so a retry of the same key starts from
                // the same state.
                return LoadResult.Error(e)
            }

            // First occurrence wins, within the page and
            // across every page this generation has loaded.
            val unique = synchronized(seenUrls) {
                animesPage.animes.filter { seenUrls.add(it.url) }
            }

            if (unique.isNotEmpty()) {
                synchronized(seenUrls) { consecutiveAllDuplicateLoads = 0 }
                return LoadResult.Page(
                    data = unique,
                    prevKey = null,
                    nextKey = if (animesPage.hasNextPage) page + 1 else null,
                )
            }
            if (!animesPage.hasNextPage) {
                return LoadResult.Page(
                    data = unique,
                    prevKey = null,
                    nextKey = null,
                )
            }
            if (duplicatePages >= MAX_DUPLICATE_PAGES) {
                // This load carried nothing new: it counts
                // against the cross-load budget, and the
                // budget's end is the catalogue's end.
                val budgetExhausted = synchronized(seenUrls) {
                    ++consecutiveAllDuplicateLoads >=
                        MAX_CONSECUTIVE_ALL_DUPLICATE_LOADS
                }
                return LoadResult.Page(
                    data = unique,
                    prevKey = null,
                    nextKey = if (budgetExhausted) null else page + 1,
                )
            }

            // The whole page repeated entries from earlier
            // pages: keep paging inside this load so the grid
            // never stalls on an empty page while more of the
            // catalogue remains. The bound keeps a source that
            // repeats itself forever from looping one load
            // without limit; the next append continues from
            // the returned key with the seen set intact,
            // until the cross-load budget above ends it.
            duplicatePages++
            page++
        }
    }


    private suspend fun requestPageWithRetry(page: Int): AnimesPage {
        var attempt = 0
        while (true) {
            try {
                return withIOContext { requestNextPage(page) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val waitMs = transientRetryWaitMs(e, attempt) ?: throw e
                attempt++
                delay(waitMs)
            }
        }
    }

    /**
     * Wait before the next automatic retry, or null when the
     * failure is not transient or the retry budget is spent.
     * A long Retry-After is respected by not retrying inline:
     * the error surfaces and the user retries when ready.
     */
    private fun transientRetryWaitMs(error: Exception, attempt: Int): Long? {
        if (attempt >= MAX_TRANSIENT_RETRIES) return null
        return when {
            error is HttpException && error.code == 429 -> {
                val retryAfterMs = error.retryAfterSeconds?.times(1000)
                when {
                    retryAfterMs == null -> RETRY_WAITS_MS[attempt]
                    retryAfterMs <= MAX_INLINE_RETRY_AFTER_MS -> retryAfterMs
                    else -> null
                }
            }

            error is HttpException && error.code in TRANSIENT_HTTP_CODES ->
                RETRY_WAITS_MS[attempt]

            error is IOException -> RETRY_WAITS_MS[attempt]

            else -> null
        }
    }

    override fun getRefreshKey(state: PagingState<Long, SAnime>): Long? {
        // Refresh always restarts at page 1. Pages are keyed
        // forward-only (prevKey is always null), so resuming
        // at the anchor's next key would strand every
        // earlier page of the catalogue.
        return null
    }

    private companion object {
        /** All-duplicate pages one load skips before returning. */
        const val MAX_DUPLICATE_PAGES = 10

        /** Consecutive all-duplicate loads that end pagination. */
        const val MAX_CONSECUTIVE_ALL_DUPLICATE_LOADS = 3

        /** Automatic retries for one transient page failure. */
        const val MAX_TRANSIENT_RETRIES = 2

        val RETRY_WAITS_MS = longArrayOf(600L, 1_400L)
        val TRANSIENT_HTTP_CODES = setOf(408, 500, 502, 503, 504)
        const val MAX_INLINE_RETRY_AFTER_MS = 3_000L
    }
}
