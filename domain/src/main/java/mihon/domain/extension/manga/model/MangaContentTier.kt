package mihon.domain.extension.manga.model

/**
 * User-facing discovery tier for manga extensions (Verse phase 5).
 *
 * Verse is clean by default: [SAFE_ONLY] hides MIXED and NSFW extensions
 * from discovery lists. Installed and untrusted extensions are never
 * filtered by tier, and loaders never block manually installed extensions.
 */
enum class MangaContentTier {
    SAFE_ONLY,
    SAFE_AND_MIXED,
    ALL,
    ;

    /** Content-warning levels visible in discovery at this tier. */
    fun enabledWarnings(): Set<MangaContentWarning> = when (this) {
        SAFE_ONLY -> setOf(MangaContentWarning.SAFE)
        SAFE_AND_MIXED -> setOf(MangaContentWarning.SAFE, MangaContentWarning.MIXED)
        ALL -> MangaContentWarning.entries.toSet()
    }

    companion object {
        /** Pre-phase-5 Boolean migration: opt-in meant every tier was visible. */
        fun fromLegacyBoolean(showNsfwSources: Boolean): MangaContentTier {
            return if (showNsfwSources) ALL else SAFE_ONLY
        }

        /**
         * Resolves the effective tier from the stored ordinal, falling back
         * to the legacy Boolean when the tier preference was never set
         * (stored < 0) or holds an unknown value.
         */
        fun resolve(storedOrdinal: Int, legacyShowNsfwSources: Boolean): MangaContentTier {
            return entries.getOrNull(storedOrdinal) ?: fromLegacyBoolean(legacyShowNsfwSources)
        }
    }
}
