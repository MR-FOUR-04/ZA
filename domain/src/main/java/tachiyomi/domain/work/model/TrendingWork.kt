package tachiyomi.domain.work.model

/**
 * One trending title from AniList (metadata only — Verse hosts no media;
 * opening a trending work searches the user's own sources for it).
 */
data class TrendingWork(
    val anilistId: Long,
    val title: String,
    val titleVariants: List<String>,
    val type: WorkType,
    val format: String?,
    val year: Int?,
    val coverUrl: String?,
    /** Wide 16:9 banner artwork for the Home hero; null falls back to the cover. */
    val bannerUrl: String? = null,
    val averageScore: Int?,
    val genres: List<String>,
    /**
     * Provider adult flag (AniList isAdult / Jikan Rx-hentai).
     * Unknown values are allowed (false) per owner policy:
     * only literal hentai is hidden below the ALL tier.
     */
    val isAdult: Boolean = false,
) {
    val isAnime: Boolean
        get() = type == WorkType.ANIME
}
