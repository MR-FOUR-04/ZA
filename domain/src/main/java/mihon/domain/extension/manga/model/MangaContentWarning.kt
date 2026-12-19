package mihon.domain.extension.manga.model

/**
 * Three-level content warning for an extension, mirroring Mihon's
 * `ContentWarning`. Shared by both sides: manga extensions carry
 * it as their declared warning, and anime extensions carry the
 * same levels so one tier rule drives both. At the default tier
 * [SAFE] and [MIXED] are visible; [NSFW] (explicit adult)
 * follows the user's ALL-tier opt-in, and manually installed
 * extensions are never blocked by their warning level.
 */
enum class MangaContentWarning {
    SAFE,
    MIXED,
    NSFW,
    ;

    companion object {
        /**
         * Store-index mapping (`NetworkMangaExtensionStore.ContentWarning`,
         * mirrored by the anime store): 0 UNSPECIFIED / 1 SAFE /
         * 2 MIXED / 3 NSFW. UNSPECIFIED and unknown values map to
         * [SAFE], matching Mihon's `toAvailableExtensions`; bulk
         * installs still skip unspecified extensions below ALL
         * via `warningSpecified`, because the APK itself may
         * declare a stricter warning once installed.
         */
        fun fromStoreIndex(value: Int): MangaContentWarning = when (value) {
            2 -> MIXED
            3 -> NSFW
            else -> SAFE
        }

        /**
         * APK-metadata mapping (`tachiyomix.contentWarning`):
         * 1 MIXED / 2 NSFW / anything else SAFE. This differs from the
         * store-index mapping; both are verified against Mihon e432937.
         */
        fun fromApkMetadata(value: Int): MangaContentWarning = when (value) {
            1 -> MIXED
            2 -> NSFW
            else -> SAFE
        }

        /**
         * Anime APK-metadata mapping (`aniyomix.contentWarning`):
         * 0 SAFE / 1 MIXED / anything else NSFW. The anime loader
         * has always treated any positive value as a warning
         * (`> 0`), which fixes 0 as the safe value in this
         * metadata space; the 1/2 split mirrors the manga APK
         * mapping above. Values outside 0/1 fail closed to
         * [NSFW] instead of talking an unknown declaration down.
         */
        fun fromAnimeApkMetadata(value: Int): MangaContentWarning = when (value) {
            0 -> SAFE
            1 -> MIXED
            else -> NSFW
        }

        /** Legacy `index.min.json` / `tachiyomi.extension.nsfw` mapping: 1 means NSFW. */
        fun fromLegacyNsfw(value: Int): MangaContentWarning = if (value == 1) NSFW else SAFE
    }
}
