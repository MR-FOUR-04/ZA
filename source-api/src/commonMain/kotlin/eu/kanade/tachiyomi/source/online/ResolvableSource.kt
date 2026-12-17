// Adapted from https://github.com/mihonapp/mihon
// Copyright Mihon contributors, Apache License 2.0

package eu.kanade.tachiyomi.source.online

import eu.kanade.tachiyomi.source.MangaSource
import eu.kanade.tachiyomi.source.ResolvableSource as SourceResolvableSource
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga

/**
 * A source that may handle opening an SManga or SChapter for a given URI.
 *
 * Pre-1.6 shape, kept so existing sources and deep-link code keep working
 * unchanged. It also satisfies the 1.6 [SourceResolvableSource] API through
 * the bridging defaults below, so both fully-qualified names resolve.
 *
 * @since extensions-lib 1.5
 */
@Deprecated("Use eu.kanade.tachiyomi.source.ResolvableSource instead")
interface ResolvableSource : MangaSource, SourceResolvableSource {

    /**
     * Returns what the given URI may open.
     * Returns [UriType.Unknown] if the source is not able to resolve the URI.
     *
     * @since extensions-lib 1.5
     */
    fun getUriType(uri: String): UriType

    /**
     * Called if [getUriType] is [UriType.Manga].
     * Returns the corresponding SManga, if possible.
     *
     * @since extensions-lib 1.5
     */
    suspend fun getManga(uri: String): SManga?

    /**
     * Called if [getUriType] is [UriType.Chapter].
     * Returns the corresponding SChapter, if possible.
     *
     * @since extensions-lib 1.5
     */
    suspend fun getChapter(uri: String): SChapter?

    override fun isResolvable(url: String): Boolean = getUriType(url) != UriType.Unknown

    override suspend fun resolve(url: String): SourceResolvableSource.Resource =
        when (getUriType(url)) {
            UriType.Manga -> SourceResolvableSource.Resource.Manga(
                getManga(url) ?: throw IllegalStateException("Could not resolve manga for $url"),
            )
            UriType.Chapter -> SourceResolvableSource.Resource.Manga(
                getManga(url) ?: throw IllegalStateException("Could not resolve manga for $url"),
                getChapter(url),
            )
            UriType.Unknown -> throw IllegalStateException("Could not resolve $url")
        }
}

sealed interface UriType {
    data object Manga : UriType
    data object Chapter : UriType
    data object Unknown : UriType
}
