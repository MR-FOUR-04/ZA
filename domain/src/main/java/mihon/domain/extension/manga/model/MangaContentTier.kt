package mihon.domain.extension.manga.model

/**
 * User-facing content tier for extension discovery and title
 * visibility (Verse phase 5).
 *
 * Verse is clean by default: [SAFE_ONLY] hides only explicit
 * adult content — NSFW-warning sources and conf-3 adult
 * titles. MIXED-warning sources stay visible at [SAFE_ONLY]
 * (Rabah's product decision, 2026-12-18 20:53). Installed and
 * untrusted extensions are never filtered by tier, and loaders
 * never block manually installed extensions.
 *
 * [SAFE_AND_MIXED] is a legacy stored value kept for
 * ordinal/restore-clamp compatibility: since the 2026-12-18
 * decision it has exactly [SAFE_ONLY]'s visibility, and the
 * content-tier dialog offers two choices (hide 18+, or show
 * everything). Ordinal order is preserved, so restore still
 * never raises the tier.
 */
enum class MangaContentTier {
    SAFE_ONLY,
    SAFE_AND_MIXED,
    ALL,
    ;

    /** Content-warning levels visible at this tier. */
    fun enabledWarnings(): Set<MangaContentWarning> = when (this) {
        SAFE_ONLY -> setOf(MangaContentWarning.SAFE, MangaContentWarning.MIXED)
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

        /**
         * The tier a backup restore may write: the lower of
         * the device's current tier and the backup's tier.
         * Restoring may lower the tier but never raise it —
         * raising stays behind the content-tier dialog's
         * biometric gate, so a restored ALL-tier backup can
         * never widen discovery on a SAFE_ONLY device.
         */
        fun clampRestored(
            current: MangaContentTier,
            restored: MangaContentTier,
        ): MangaContentTier {
            return if (restored.ordinal < current.ordinal) restored else current
        }
    }
}
