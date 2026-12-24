package eu.kanade.domain.extension.manga.model

import eu.kanade.tachiyomi.extension.manga.model.MangaExtension

data class MangaExtensions(
    val updates: List<MangaExtension.Installed>,
    val installed: List<MangaExtension.Installed>,
    val available: List<MangaExtension.Available>,
    val untrusted: List<MangaExtension.Untrusted>,
    /** Catalog entries hidden by the content tier (explained in the UI, never silent). */
    val hiddenByContentFilter: Int = 0,
    /** Catalog entries hidden because their language is not enabled. */
    val hiddenByLanguage: Int = 0,
    /** Installed but failed to load; shown with reason + uninstall. */
    val failed: List<MangaExtension.Failed> = emptyList(),
)
