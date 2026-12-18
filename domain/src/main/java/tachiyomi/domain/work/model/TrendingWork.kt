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
    val averageScore: Int?,
    val genres: List<String>,
) {
    val isAnime: Boolean
        get() = type == WorkType.ANIME
}
