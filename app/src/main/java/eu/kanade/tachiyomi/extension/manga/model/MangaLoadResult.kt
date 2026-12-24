package eu.kanade.tachiyomi.extension.manga.model

sealed interface MangaLoadResult {
    data class Success(val extension: MangaExtension.Installed) : MangaLoadResult
    data class Untrusted(val extension: MangaExtension.Untrusted) : MangaLoadResult

    /** [extension] is null only when the package itself is unknown. */
    data class Error(val extension: MangaExtension.Failed? = null) : MangaLoadResult
}
