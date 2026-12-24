package eu.kanade.domain.extension.anime.model

import eu.kanade.tachiyomi.extension.anime.model.AnimeExtension

data class AnimeExtensions(
    val updates: List<AnimeExtension.Installed>,
    val installed: List<AnimeExtension.Installed>,
    val available: List<AnimeExtension.Available>,
    val untrusted: List<AnimeExtension.Untrusted>,
    /** Catalog entries hidden by the NSFW filter (explained in the UI, never silent). */
    val hiddenByContentFilter: Int = 0,
    /** Catalog entries hidden because their language is not enabled. */
    val hiddenByLanguage: Int = 0,
    /** Installed but failed to load; shown with reason + uninstall. */
    val failed: List<AnimeExtension.Failed> = emptyList(),
)
