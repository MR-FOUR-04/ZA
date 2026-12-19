package mihon.domain.communitystore

import mihon.domain.communitystore.model.CommunityStore
import mihon.domain.extension.anime.model.AnimeExtensionStore
import mihon.domain.extension.manga.model.MangaExtensionStore

/**
 * Derives community-store enabled state from the stores/repos already in the
 * database. Matching is by signing-key fingerprint when one is verified, and by
 * canonicalized store URL otherwise (a store added via its legacy index URL is
 * stored under its repo.json / index_v2 URL after fetching, so raw string
 * equality is not enough).
 */
object CommunityStoreMatcher {

    fun isEnabled(
        entry: CommunityStore,
        animeStores: List<AnimeExtensionStore>,
        mangaStores: List<MangaExtensionStore>,
    ): Boolean {
        return when (entry.side) {
            CommunityStore.Side.ANIME -> animeStores.any { store ->
                fingerprintMatches(entry.signingKeyFingerprint, store.signingKey) ||
                    canonicalBase(store.indexUrl) == canonicalBase(entry.storeUrl) ||
                    store.extensionListUrl?.let { canonicalBase(it) == canonicalBase(entry.storeUrl) } == true
            }

            CommunityStore.Side.MANGA -> mangaStores.any { store ->
                fingerprintMatches(entry.signingKeyFingerprint, store.signingKey) ||
                    canonicalBase(store.indexUrl) == canonicalBase(entry.storeUrl) ||
                    store.extensionListUrl?.let { canonicalBase(it) == canonicalBase(entry.storeUrl) } == true
            }
        }
    }

    fun enabledIds(
        entries: List<CommunityStore>,
        animeStores: List<AnimeExtensionStore>,
        mangaStores: List<MangaExtensionStore>,
    ): Set<String> {
        return entries.filter { isEnabled(it, animeStores, mangaStores) }.map { it.id }.toSet()
    }

    /**
     * True when an extension's store is the given catalog entry, using the
     * same fingerprint/URL matching as [isEnabled]. Lets the UI install
     * exactly one store's extensions.
     */
    fun extensionBelongsTo(
        entry: CommunityStore,
        storeIndexUrl: String,
        storeExtensionListUrl: String?,
        storeSigningKey: String,
    ): Boolean {
        return fingerprintMatches(entry.signingKeyFingerprint, storeSigningKey) ||
            canonicalBase(storeIndexUrl) == canonicalBase(entry.storeUrl) ||
            storeExtensionListUrl?.let { canonicalBase(it) == canonicalBase(entry.storeUrl) } == true
    }

    /**
     * Entries an "enable all" run should attempt: everything not already enabled,
     * deduplicated by id so a store is never added twice in one run.
     */
    fun planEnableAll(
        entries: List<CommunityStore>,
        enabledIds: Set<String>,
    ): List<CommunityStore> {
        return entries
            .filter { it.id !in enabledIds }
            .distinctBy { it.id }
    }

    private fun fingerprintMatches(entryFingerprint: String?, storedFingerprint: String): Boolean {
        if (entryFingerprint.isNullOrBlank() || storedFingerprint.isBlank()) return false
        return entryFingerprint.equals(storedFingerprint, ignoreCase = true)
    }

    /**
     * Canonical form of a store/repo URL with the index file name removed, so the
     * legacy index URL, its sibling repo.json, the v2 index and GitHub raw aliases
     * of the same store all compare equal.
     */
    internal fun canonicalBase(url: String): String {
        var result = url.trim()
            .removePrefix("https://")
            .removePrefix("http://")
            .trimEnd('/')

        // github.com/<owner>/<repo>/raw/<branch>/... -> raw.githubusercontent.com/<owner>/<repo>/<branch>/...
        if (result.startsWith("github.com/")) {
            result = result.removePrefix("github.com/")
                .replaceFirst("/raw/", "/")
            result = "raw.githubusercontent.com/$result"
        }
        result = result.replace("/refs/heads/", "/")

        for (suffix in INDEX_SUFFIXES) {
            if (result.endsWith(suffix)) {
                result = result.removeSuffix(suffix)
                break
            }
        }

        // Hosts are case-insensitive; paths keep their case.
        val hostEnd = result.indexOf('/')
        return if (hostEnd > 0) {
            result.substring(0, hostEnd).lowercase() + result.substring(hostEnd)
        } else {
            result.lowercase()
        }
    }

    private val INDEX_SUFFIXES = listOf("/index.min.json", "/index.json", "/repo.json", "/index.pb")
}
