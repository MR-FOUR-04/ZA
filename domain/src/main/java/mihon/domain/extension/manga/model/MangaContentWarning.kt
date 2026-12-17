package mihon.domain.extension.manga.model

/**
 * Three-level content warning for a manga extension, mirroring Mihon's
 * `ContentWarning`. Verse defaults discovery to [SAFE] only; [MIXED] and
 * [NSFW] follow the user's NSFW opt-in preference, and manually installed
 * extensions are never blocked by their warning level.
 */
enum class MangaContentWarning {
    SAFE,
    MIXED,
    NSFW,
    ;

    companion object {
        /**
         * Store-index mapping (`NetworkMangaExtensionStore.ContentWarning`):
         * 0 UNSPECIFIED / 1 SAFE / 2 MIXED / 3 NSFW. UNSPECIFIED and unknown
         * values map to [SAFE], matching Mihon's `toAvailableExtensions`.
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

        /** Legacy `index.min.json` / `tachiyomi.extension.nsfw` mapping: 1 means NSFW. */
        fun fromLegacyNsfw(value: Int): MangaContentWarning = if (value == 1) NSFW else SAFE
    }
}
