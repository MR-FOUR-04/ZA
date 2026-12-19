package tachiyomi.domain.work.model

/**
 * Kind of a work shown across Verse's unified surfaces (phase 7). The app
 * does not split into separate manhwa/anime/manga worlds; works carry their
 * type as a badge instead.
 */
enum class WorkType {
    ANIME,
    MANGA,
    MANHWA,
    MANHUA,
    NOVEL,
    OTHER,
    ;

    companion object {
        /**
         * Maps AniList media fields to a work type. AniList `type` is ANIME
         * or MANGA; manga is refined by format/country: KR → manhwa,
         * CN/TW → manhua, NOVEL format → novel, everything else manga.
         */
        fun fromAniList(type: String?, format: String?, countryOfOrigin: String?): WorkType {
            return when (type?.uppercase()) {
                "ANIME" -> ANIME

                "MANGA" -> when {
                    format?.uppercase() == "NOVEL" -> NOVEL
                    countryOfOrigin?.uppercase() == "KR" -> MANHWA
                    countryOfOrigin?.uppercase() in setOf("CN", "TW") -> MANHUA
                    else -> MANGA
                }

                else -> OTHER
            }
        }

        /** Fallback when no metadata match exists: the source kind decides. */
        fun fromSourceKind(isAnime: Boolean): WorkType = if (isAnime) ANIME else MANGA

        /**
         * Language proxy for surfaces that must guess a source's kind
         * before any metadata exists (discover/source lists): Korean
         * sources carry manhwa, Chinese sources manhua, everything
         * else manga. This is a guess about a source, never an
         * identity claim about a work — library badges come from
         * exact metadata only.
         */
        fun fromSourceLanguage(sourceLanguage: String): WorkType {
            // Trimmed here so every caller passing a raw
            // source lang ("ko ") proxies the same type
            // as the clean code instead of falling back
            // to manga on padding alone.
            return when (sourceLanguage.trim().lowercase()) {
                "ko" -> MANHWA
                "zh", "zh-hans", "zh-hant", "zh-cn", "zh-tw" -> MANHUA
                else -> MANGA
            }
        }
    }
}
