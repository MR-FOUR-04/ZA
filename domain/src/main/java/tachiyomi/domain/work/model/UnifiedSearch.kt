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
     * content warning is enabled at the user's tier (phase 5; MIXED
     * participates at SAFE_ONLY, NSFW only at ALL). Tier
     * safety fails closed: a source whose extension warning is not
     * known yet (just installed, warning not landed) is treated as the
     * most restrictive level and stays hidden below the ALL tier. The
     * local source has no extension and is whitelisted explicitly.
     */
    fun isMangaSourceVisible(
        warning: MangaContentWarning?,
        tier: MangaContentTier,
        isLocalSource: Boolean = false,
    ): Boolean {
        if (isLocalSource) return true
        val effective = warning ?: MangaContentWarning.NSFW
        return effective in tier.enabledWarnings()
    }

    /**
     * Anime sources follow the same warning rule as manga
     * sources: a declared MIXED source participates at
     * SAFE_ONLY, an NSFW source only at ALL. An unknown warning
     * fails closed (treated as NSFW, hidden below ALL); the
     * local source is whitelisted explicitly.
     */
    fun isAnimeSourceVisible(
        warning: MangaContentWarning?,
        tier: MangaContentTier,
        isLocalSource: Boolean = false,
    ): Boolean {
        if (isLocalSource) return true
        val effective = warning ?: MangaContentWarning.NSFW
        return effective in tier.enabledWarnings()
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
