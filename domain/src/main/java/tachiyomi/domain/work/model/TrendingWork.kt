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
     * Provider 18+ flag. Adult works surface only at the ALL
     * content tier; unknown values fail closed (hidden below ALL).
     */
    val isAdult: Boolean = true,
) {
    val isAnime: Boolean
        get() = type == WorkType.ANIME
}
