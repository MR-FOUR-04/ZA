package mihon.domain.communitystore

import mihon.domain.communitystore.model.CommunityStore

/**
 * Matches an untrusted extension's signing-certificate SHA-256 hash against
 * the verified fingerprints in [CommunityStoreCatalog], so the UI can offer
 * "add the matching store" instead of leaving the user with a red
 * UNTRUSTED mark and no explanation. Pure and unit-testable.
 */
object StoreTrustMatcher {

    /**
     * The catalog entry (same side) whose verified fingerprint equals
     * [signatureHash], or null when no store matches. Entries without a
     * verified fingerprint never match by hash.
     */
    fun match(
        signatureHash: String,
        side: CommunityStore.Side,
        entries: List<CommunityStore> = CommunityStoreCatalog.entries,
    ): CommunityStore? {
        if (signatureHash.isBlank()) return null
        return entries.firstOrNull { entry ->
            entry.side == side &&
                entry.signingKeyFingerprint?.equals(signatureHash, ignoreCase = true) == true
        }
    }

    /** One untrusted extension that a known community store can vouch for. */
    data class StoreMatch(
        val pkgName: String,
        val store: CommunityStore,
    )

    /**
     * All matches for a set of untrusted extensions, keyed by package name.
     * Extensions already vouched for by an enabled store are excluded by
     * the caller (they would not be untrusted anymore).
     */
    fun matches(
        untrusted: List<Pair<String, String>>,
        side: CommunityStore.Side,
        entries: List<CommunityStore> = CommunityStoreCatalog.entries,
    ): List<StoreMatch> {
        return untrusted.mapNotNull { (pkgName, signatureHash) ->
            match(signatureHash, side, entries)?.let { StoreMatch(pkgName, it) }
        }
    }
}
