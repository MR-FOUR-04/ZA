package eu.kanade.tachiyomi.extension.anime.model

sealed interface AnimeLoadResult {
    data class Success(val extension: AnimeExtension.Installed) : AnimeLoadResult
    data class Untrusted(val extension: AnimeExtension.Untrusted) : AnimeLoadResult

    /** [extension] is null only when the package itself is unknown. */
    data class Error(val extension: AnimeExtension.Failed? = null) : AnimeLoadResult
}
