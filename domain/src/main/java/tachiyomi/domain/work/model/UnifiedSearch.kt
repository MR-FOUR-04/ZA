package tachiyomi.domain.work.model

import mihon.domain.extension.manga.model.MangaContentTier
import mihon.domain.extension.manga.model.MangaContentWarning

/** Language tab of the unified search screen; persisted as the user's default. */
enum class UnifiedSearchLanguage {
    ALL,
    ARABIC,
    ENGLISH,
    ;

    fun includes(sourceLang: String): Boolean = when (this) {
        ALL -> true
        ARABIC -> sourceLang.equals("ar", ignoreCase = true)
        ENGLISH -> sourceLang.equals("en", ignoreCase = true)
    }
}

/** One source's slice of a unified search: a section in the results list. */
data class UnifiedSearchSection<T>(
    val sourceId: Long,
    val sourceName: String,
    val sourceLang: String,
    val isAnime: Boolean,
    val status: SectionStatus,
    val items: List<T> = emptyList(),
) {
    val isLoading: Boolean
        get() = status == SectionStatus.LOADING
}

enum class SectionStatus {
    LOADING,
    RESULTS,
    EMPTY,
    ERROR,
}

/**
 * Pure helpers for unified search: NSFW tier filtering of sources and
 * exact-match detection for the related-work tap flow.
 */
object UnifiedSearchRules {

    /**
     * A manga source participates in unified search when its extension's
     * content warning is enabled at the user's tier (phase 5). Sources
     * whose extension is unknown stay visible: installed sources are never
     * silently dropped.
     */
    fun isMangaSourceVisible(warning: MangaContentWarning?, tier: MangaContentTier): Boolean {
        return warning == null || warning in tier.enabledWarnings()
    }

    /** Anime sources follow the legacy NSFW Boolean, as in anime discovery. */
    fun isAnimeSourceVisible(isNsfw: Boolean, showNsfwSources: Boolean): Boolean {
        return showNsfwSources || !isNsfw
    }

    /**
     * Indices of items whose title exactly matches one of [titles] after
     * normalization. Used to highlight related-work matches in results.
     */
    fun exactMatchIndices(itemTitles: List<String>, titles: List<String>): Set<Int> {
        if (titles.isEmpty()) return emptySet()
        return itemTitles.indices
            .filter { TitleNormalizer.isExactMatch(itemTitles[it], titles) }
            .toSet()
    }
}
