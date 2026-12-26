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
    /** Plain-text synopsis (HTML stripped), when the provider has one. */
    val description: String? = null,
    val genres: List<String> = emptyList(),
    val bannerUrl: String? = null,
    /** Provider status label (e.g. RELEASING, FINISHED), when known. */
    val status: String? = null,
    /** Provider average score on a 0-100 scale, when known. */
    val averageScore: Int? = null,
    /**
     * Provider adult flag (AniList isAdult / Jikan Rx-hentai).
     * Unknown values are allowed (false) per owner policy:
     * only literal hentai is hidden below the ALL tier.
     */
    val isAdult: Boolean = false,
    /**
     * How confidently this metadata is the queried work (see
     * [TitleNormalizer.confidentScore]): 3 = exact identity, safe to
     * persist, attach ratings to, and display in full; 2 = guarded
     * prefix match, which may only fill fields the opened work left
     * empty — never override its own synopsis, genres, banner, year,
     * or rating, and never key ratings, links, or auto-open to it;
     * 0 = unrated (provider-native data).
     */
    val matchConfidence: Int = 0,
    val characters: List<WorkCharacter>,
    val related: List<RelatedWork>,
) {
    /** The adaptation (manga ↔ anime) jump target, when one exists. */
    val adaptation: RelatedWork?
        get() = related.firstOrNull { it.relation == RelationKind.ADAPTATION }
}

/**
 * One AniList search result offered in the manual-match picker. A
 * candidate is a suggestion, never identity: it becomes identity only
 * when the user taps it, which the service then treats as a
 * user-confirmed confidence-3 match.
 */
data class WorkMatchCandidate(
    val anilistId: Long,
    val title: String,
    val titleVariants: List<String>,
    val type: WorkType,
    val format: String?,
    val year: Int?,
    val coverUrl: String?,
    /** Provider adult flag; unknown is allowed (false), only literal hentai hides below ALL. */
    val isAdult: Boolean = false,
    /**
     * Provider genres, carried so the picker can hide only
     * literally hentai candidates below ALL (explicit tag);
     * the broad provider adult flag alone never hides.
     */
    val genres: List<String> = emptyList(),
)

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
    /** Provider adult flag; unknown is allowed (false), only literal hentai hides below ALL. */
    val isAdult: Boolean = false,
    /** AniList release status (e.g. NOT_YET_RELEASED, RELEASING, FINISHED). */
    val status: String? = null,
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

    // True franchise relations only. CHARACTER = shares a character
    // (crossover, e.g. Dragon Ball Z inside One Piece), OTHER =
    // unknown: neither belongs in watch/read order.
    val isFranchise: Boolean
        get() = this in franchiseKinds

    companion object {
        val franchiseKinds = setOf(
            SEQUEL,
            PREQUEL,
            ADAPTATION,
            SIDE_STORY,
            SPIN_OFF,
            ALTERNATIVE,
            PARENT,
            SUMMARY,
        )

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
