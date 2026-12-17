package eu.kanade.tachiyomi.extension.manga.util

import eu.kanade.tachiyomi.source.MangaSource
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.SMangaUpdate
import eu.kanade.tachiyomi.source.online.ResolvableSource
import eu.kanade.tachiyomi.source.online.UriType
import rx.Observable

/**
 * Adapts a lib 1.6 [Source] (which does not implement the pre-1.6
 * [MangaSource]) to the transition [MangaSource] surface the app still
 * consumes. The legacy details/chapters pair is served from
 * [Source.getMangaUpdate]; everything else delegates unchanged.
 *
 * Deep links: when the delegate implements the 1.6
 * [eu.kanade.tachiyomi.source.ResolvableSource], the legacy
 * [ResolvableSource] surface is bridged from it. Chapter-level deep links
 * degrade to manga-level for such sources because [getUriType] cannot
 * know about a chapter without resolving first.
 */
@Suppress("DEPRECATION")
internal class SourceToMangaSourceAdapter(
    private val delegate: Source,
) : ResolvableSource {

    private val resolvableDelegate: eu.kanade.tachiyomi.source.ResolvableSource?
        get() = delegate as? eu.kanade.tachiyomi.source.ResolvableSource

    override fun getUriType(uri: String): UriType {
        return if (resolvableDelegate?.isResolvable(uri) == true) UriType.Manga else UriType.Unknown
    }

    override suspend fun getManga(uri: String): SManga? {
        val resource = resolvableDelegate?.resolve(uri) as? eu.kanade.tachiyomi.source.ResolvableSource.Resource.Manga
        return resource?.manga
    }

    override suspend fun getChapter(uri: String): SChapter? {
        val resource = resolvableDelegate?.resolve(uri) as? eu.kanade.tachiyomi.source.ResolvableSource.Resource.Manga
        return resource?.chapter
    }

    override fun isResolvable(url: String): Boolean = resolvableDelegate?.isResolvable(url) ?: false

    override suspend fun resolve(url: String): eu.kanade.tachiyomi.source.ResolvableSource.Resource {
        return resolvableDelegate?.resolve(url)
            ?: throw IllegalStateException("Source does not resolve URLs")
    }

    override val id: Long
        get() = delegate.id

    override val name: String
        get() = delegate.name

    override val lang: String
        get() = delegate.lang

    override val language: String
        get() = delegate.language

    override val supportsLatest: Boolean
        get() = delegate.supportsLatest

    override fun getFilterList(): FilterList = delegate.getFilterList()

    override suspend fun getPopularManga(page: Int): MangasPage = delegate.getPopularManga(page)

    override suspend fun getLatestUpdates(page: Int): MangasPage = delegate.getLatestUpdates(page)

    override suspend fun getSearchManga(page: Int, query: String, filters: FilterList): MangasPage =
        delegate.getSearchManga(page, query, filters)

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = delegate.getMangaUpdate(manga, chapters, fetchDetails, fetchChapters)

    override suspend fun getPageList(chapter: SChapter): List<Page> = delegate.getPageList(chapter)

    override suspend fun getMangaDetails(manga: SManga): SManga =
        delegate.getMangaUpdate(manga, emptyList(), fetchDetails = true, fetchChapters = false).manga()

    override suspend fun getChapterList(manga: SManga): List<SChapter> =
        delegate.getMangaUpdate(manga, emptyList(), fetchDetails = false, fetchChapters = true).chapters()

    override fun fetchMangaDetails(manga: SManga): Observable<SManga> = delegate.fetchMangaDetails(manga)

    override fun fetchChapterList(manga: SManga): Observable<List<SChapter>> = delegate.fetchChapterList(manga)

    override fun fetchPageList(chapter: SChapter): Observable<List<Page>> = delegate.fetchPageList(chapter)
}
