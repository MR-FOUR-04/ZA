package mihon.domain.communitystore.model

/**
 * A third-party extension repository listed in Verse's community-store directory.
 *
 * Verse ships with only legal-safe stores enabled by default. Community stores are
 * never pre-seeded: the user adds them explicitly from the directory, so Verse does
 * not bundle or endorse their content. Enabled state is always derived from the
 * stores/repos already present in the database (see CommunityStoreMatcher); it is
 * never stored separately.
 */
data class CommunityStore(
    /** Stable identifier, also used to map UI strings. */
    val id: String,
    val side: Side,
    /** Display name (proper noun, not translated). */
    val name: String,
    /** Index URL handed to the existing add-store / add-repo interactors. */
    val storeUrl: String,
    /** Signing-key fingerprint read from the live repo.json, or null when unverified. */
    val signingKeyFingerprint: String?,
    /** Human-readable language coverage codes, e.g. "ar", "en", "pt-BR". */
    val languages: List<String>,
    /** True only when Arabic coverage was verified, never on a maintainer's claim alone. */
    val hasVerifiedArabic: Boolean,
    val contentTier: ContentTier,
    /** True when the store only connects to a server/library the user runs themselves. */
    val selfHosted: Boolean = false,
    /**
     * True when the store's extensions need the Mihon 0.20+ store format / lib 1.6
     * upgrade before they can run in Verse. Adding the repo may still succeed; the UI
     * must say honestly that content arrives with the upgrade.
     */
    val requiresStoreUpgrade: Boolean = false,
) {
    enum class Side { ANIME, MANGA }

    enum class ContentTier {
        /** Clean by construction (self-hosted user library or curated safe catalog). */
        SAFE,

        /** Mixed catalog; adult titles may exist inside sources. */
        MIXED,

        /** Catalog explicitly includes 18+ extensions/sources (still gated by the NSFW preference). */
        MIXED_18PLUS,
    }
}
