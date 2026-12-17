package tachiyomi.domain.work.model

/**
 * Franchise metadata for one work (phase 7), resolved from AniList with a
 * Jikan (MyAnimeList) fallback. Drives the characters and related sections
 * on details screens; absent data simply hides those sections.
 */
data class WorkMetadata(
    val anilistId: Long?,
    val malId: Long?,
    val title: String,
    /** Every known title variant, used for cross-source exact matching. */
    val titleVariants: List<String>,
    val type: WorkType,
    val format: String?,
    val year: Int?,
    val coverUrl: String?,
    val characters: List<WorkCharacter>,
    val related: List<RelatedWork>,
) {
    /** The adaptation (manga ↔ anime) jump target, when one exists. */
    val adaptation: RelatedWork?
        get() = related.firstOrNull { it.relation == RelationKind.ADAPTATION }
}

data class WorkCharacter(
    val name: String,
    val imageUrl: String?,
    /** AniList role: MAIN, SUPPORTING or BACKGROUND; null when unknown. */
    val role: String?,
)

data class RelatedWork(
    val anilistId: Long?,
    val malId: Long?,
    val title: String,
    val titleVariants: List<String>,
    val type: WorkType,
    val format: String?,
    val year: Int?,
    val coverUrl: String?,
    val relation: RelationKind,
)

/** AniList relation types, reduced to what the related section displays. */
enum class RelationKind {
    SEQUEL,
    PREQUEL,
    ADAPTATION,
    SIDE_STORY,
    SPIN_OFF,
    ALTERNATIVE,
    PARENT,
    CHARACTER,
    SUMMARY,
    OTHER,
    ;

    companion object {
        fun fromAniList(value: String?): RelationKind = when (value?.uppercase()) {
            "SEQUEL" -> SEQUEL
            "PREQUEL" -> PREQUEL
            "ADAPTATION" -> ADAPTATION
            "SIDE_STORY" -> SIDE_STORY
            "SPIN_OFF" -> SPIN_OFF
            "ALTERNATIVE" -> ALTERNATIVE
            "PARENT" -> PARENT
            "CHARACTER" -> CHARACTER
            "SUMMARY" -> SUMMARY
            else -> OTHER
        }

        /** Display order: direct continuations and adaptations first. */
        val displayOrder: List<RelationKind> = listOf(
            SEQUEL,
            PREQUEL,
            ADAPTATION,
            SIDE_STORY,
            SPIN_OFF,
            ALTERNATIVE,
            PARENT,
            SUMMARY,
            CHARACTER,
            OTHER,
        )
    }
}
