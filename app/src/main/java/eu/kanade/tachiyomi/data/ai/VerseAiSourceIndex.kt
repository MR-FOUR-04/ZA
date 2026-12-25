package eu.kanade.tachiyomi.data.ai

import eu.kanade.tachiyomi.animesource.model.AnimeFilterList
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.domain.ai.VerseAiCandidate
import tachiyomi.domain.ai.VerseAiParser
import tachiyomi.domain.entries.anime.interactor.GetLibraryAnime
import tachiyomi.domain.entries.manga.interactor.GetLibraryManga
import tachiyomi.domain.source.anime.service.AnimeSourceManager
import tachiyomi.domain.source.manga.service.MangaSourceManager
import tachiyomi.domain.work.AdultPolicy

/**
 * Builds and refreshes a source-grounded candidate pool strictly from the user's
 * library and installed manga/anime sources, with bounded live-search fallback.
 */
class VerseAiSourceIndex(
    private val store: VerseAiStore,
    private val getLibraryManga: GetLibraryManga,
    private val getLibraryAnime: GetLibraryAnime,
    private val mangaSourceManager: MangaSourceManager,
    private val animeSourceManager: AnimeSourceManager,
) {

    /**
     * Collects up to [VerseAiParser.MAX_CANDIDATES] real works from:
     * 1. User's library (manga/manhwa/anime)
     * 2. Cached local catalog index from installed sources
     * 3. Live popular/search probe across top installed sources when needed
     */
    suspend fun gatherCandidates(query: String): List<VerseAiCandidate> = withIOContext {
        val pool = mutableListOf<VerseAiCandidate>()

        // 1. User's library works
        val libraryManga = getLibraryManga.await().distinctBy { it.manga.id }
        for (lib in libraryManga) {
            val m = lib.manga
            val sourceName = mangaSourceManager.get(m.source)?.name.orEmpty()
            pool.add(
                VerseAiCandidate(
                    id = "manga:${m.source}:${m.url}",
                    title = m.title,
                    type = inferMangaType(m.genre),
                    status = mangaStatusLabel(m.status),
                    chapters = lib.totalChapters.toInt(),
                    genres = capGenres(m.genre.orEmpty()),
                    sourceId = m.source,
                    sourceName = sourceName,
                    url = m.url,
                    thumbnailUrl = resolveThumbnailUrl(
                        m.thumbnailUrl,
                        (mangaSourceManager.get(m.source) as? HttpSource)?.baseUrl,
                    ),
                    localId = m.id,
                ),
            )
        }

        val libraryAnime = getLibraryAnime.await().distinctBy { it.anime.id }
        for (lib in libraryAnime) {
            val a = lib.anime
            val sourceName = animeSourceManager.get(a.source)?.name.orEmpty()
            pool.add(
                VerseAiCandidate(
                    id = "anime:${a.source}:${a.url}",
                    title = a.title,
                    type = "anime",
                    status = animeStatusLabel(a.status),
                    chapters = lib.totalCount.toInt(),
                    genres = capGenres(a.genre.orEmpty()),
                    sourceId = a.source,
                    sourceName = sourceName,
                    url = a.url,
                    thumbnailUrl = resolveThumbnailUrl(
                        a.thumbnailUrl,
                        (animeSourceManager.get(a.source) as? AnimeHttpSource)?.baseUrl,
                    ),
                    localId = a.id,
                ),
            )
        }

        // 2. Cached catalog index from previously browsed/probed installed sources
        // Older cached candidates may hold relative thumbnail URLs saved
        // before resolution existed; absolutize them against their source.
        val cached = store.loadSourceIndex().map { candidate ->
            val baseUrl = (mangaSourceManager.get(candidate.sourceId) as? HttpSource)?.baseUrl
                ?: (animeSourceManager.get(candidate.sourceId) as? AnimeHttpSource)?.baseUrl
            candidate.copy(thumbnailUrl = resolveThumbnailUrl(candidate.thumbnailUrl, baseUrl))
        }
        pool.addAll(cached)

        // 3. Live probe across top installed online sources (popular if index is thin + search fallback)
        val liveProbed = probeInstalledSources(
            query = extractSearchTerm(query),
            includePopular = cached.size < 25,
        )
        if (liveProbed.isNotEmpty()) {
            pool.addAll(liveProbed)
            val mergedCache = (liveProbed + cached)
                .distinctBy { it.id }
                .take(300)
            store.saveSourceIndex(mergedCache)
        }

        VerseAiParser.rankCandidates(query, pool, limit = VerseAiParser.MAX_CANDIDATES)
    }

    private suspend fun probeInstalledSources(
        query: String,
        includePopular: Boolean,
    ): List<VerseAiCandidate> = coroutineScope {
        val appLang = java.util.Locale.getDefault().language.lowercase(java.util.Locale.ROOT)
        val mangaSources = mangaSourceManager.getOnlineSources()
            .sortedByDescending { it.lang.equals(appLang, ignoreCase = true) }
            .take(MAX_LIVE_SOURCES_PER_KIND)
        val animeSources = animeSourceManager.getOnlineSources()
            .sortedByDescending { it.lang.equals(appLang, ignoreCase = true) }
            .take(MAX_LIVE_SOURCES_PER_KIND)

        val mangaJobs = mangaSources.map { source ->
            async {
                withTimeoutOrNull(SOURCE_PROBE_TIMEOUT_MS) {
                    val found = mutableListOf<VerseAiCandidate>()
                    if (query.length >= 2) {
                        try {
                            val page = source.getSearchManga(1, query, FilterList())
                            page.mangas.take(8).forEach { s ->
                                found.add(s.toCandidate(source.id, source.name, source.baseUrl))
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            // Ignore individual source search error
                        }
                    }
                    if (includePopular) {
                        try {
                            val page = source.getPopularManga(1)
                            page.mangas.take(10).forEach { s ->
                                found.add(s.toCandidate(source.id, source.name, source.baseUrl))
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            // Ignore individual source popular error
                        }
                    }
                    found
                }.orEmpty()
            }
        }

        val animeJobs = animeSources.map { source ->
            async {
                withTimeoutOrNull(SOURCE_PROBE_TIMEOUT_MS) {
                    val found = mutableListOf<VerseAiCandidate>()
                    if (query.length >= 2) {
                        try {
                            val page = source.getSearchAnime(1, query, AnimeFilterList())
                            page.animes.take(8).forEach { s ->
                                found.add(s.toCandidate(source.id, source.name, source.baseUrl))
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            // Ignore individual source search error
                        }
                    }
                    if (includePopular) {
                        try {
                            val page = source.getPopularAnime(1)
                            page.animes.take(10).forEach { s ->
                                found.add(s.toCandidate(source.id, source.name, source.baseUrl))
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            // Ignore individual source popular error
                        }
                    }
                    found
                }.orEmpty()
            }
        }

        (mangaJobs + animeJobs).awaitAll().flatten()
    }

    private fun SManga.toCandidate(sourceId: Long, sourceName: String, baseUrl: String?): VerseAiCandidate {
        val genreList = capGenres(genres)
        return VerseAiCandidate(
            id = "manga:$sourceId:$url",
            title = title,
            type = inferMangaType(genreList),
            status = mangaStatusLabel(status.toLong()),
            genres = genreList,
            sourceId = sourceId,
            sourceName = sourceName,
            url = url,
            thumbnailUrl = resolveThumbnailUrl(thumbnail_url, baseUrl),
        )
    }

    private fun SAnime.toCandidate(sourceId: Long, sourceName: String, baseUrl: String?): VerseAiCandidate {
        val genreList = capGenres(getGenres().orEmpty())
        return VerseAiCandidate(
            id = "anime:$sourceId:$url",
            title = title,
            type = "anime",
            status = animeStatusLabel(status.toLong()),
            genres = genreList,
            sourceId = sourceId,
            sourceName = sourceName,
            url = url,
            thumbnailUrl = resolveThumbnailUrl(thumbnail_url, baseUrl),
        )
    }

    /**
     * Some sources return relative or protocol-relative thumbnail URLs.
     * Stored as-is they can never load (Coil has no base to resolve them
     * against), so absolutize against the source base URL here, at the
     * single point candidates are created.
     */
    private fun resolveThumbnailUrl(raw: String?, baseUrl: String?): String? {
        val url = raw?.trim().orEmpty()
        if (url.isEmpty()) return null
        return when {
            url.startsWith("http://", ignoreCase = true) ||
                url.startsWith("https://", ignoreCase = true) -> url

            url.startsWith("//") -> "https:$url"

            baseUrl.isNullOrBlank() -> url

            url.startsWith("/") -> {
                val origin = baseUrl.substringBefore("://") + "://" +
                    baseUrl.substringAfter("://").substringBefore("/")
                origin + url
            }

            else -> baseUrl.trimEnd('/') + "/" + url
        }
    }

    private fun extractSearchTerm(rawQuery: String): String {
        val cleaned = rawQuery.trim()
        if (cleaned.length <= 40) return cleaned
        return cleaned.split(Regex("""\s+""")).take(4).joinToString(" ")
    }

    /**
     * Caps genres for the candidate payload WITHOUT dropping the
     * tags the explicit-hentai pre-check needs: an explicit tag
     * (or a strong adult/smut/erotica/r18 tag, which counts with
     * an NSFW source) past position 6 is kept, so truncation can
     * never smuggle a literal hentai work into the AI pool.
     */
    private fun capGenres(genres: List<String>): List<String> {
        if (genres.size <= 6) return genres
        val head = genres.take(6)
        val tail = genres.drop(6).filter { genre ->
            AdultPolicy.hasExplicitTag(listOf(genre)) ||
                genre.trim().lowercase(java.util.Locale.ROOT)
                    .replace(Regex("[^a-z0-9]+"), " ").trim() in
                setOf("adult", "adults only", "smut", "erotica", "r18", "r 18")
        }
        return (head + tail).distinct()
    }

    private fun inferMangaType(genres: List<String>?): String {
        val joined = genres.orEmpty().joinToString(" ").lowercase(java.util.Locale.ROOT)
        return when {
            joined.contains("manhwa") || joined.contains("webtoon") -> "manhwa"
            joined.contains("manhua") -> "manhua"
            else -> "manga"
        }
    }

    private fun mangaStatusLabel(status: Long): String = when (status.toInt()) {
        SManga.ONGOING -> "Ongoing"
        SManga.COMPLETED -> "Completed"
        SManga.ON_HIATUS -> "Hiatus"
        else -> ""
    }

    private fun animeStatusLabel(status: Long): String = when (status.toInt()) {
        SAnime.ONGOING -> "Ongoing"
        SAnime.COMPLETED -> "Completed"
        SAnime.ON_HIATUS -> "Hiatus"
        else -> ""
    }

    private companion object {
        const val MAX_LIVE_SOURCES_PER_KIND = 5
        const val SOURCE_PROBE_TIMEOUT_MS = 5_000L
    }
}
