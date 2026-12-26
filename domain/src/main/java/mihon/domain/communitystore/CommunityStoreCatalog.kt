package mihon.domain.communitystore

import mihon.domain.communitystore.model.CommunityStore
import mihon.domain.communitystore.model.CommunityStore.ContentTier
import mihon.domain.communitystore.model.CommunityStore.Side

/**
 * The ten coordinated community-store slots (five per side) from the Verse source
 * coordination design (2026-12-17). Only Secozzi is enabled by default (seeded in
 * AnimeExtensionStoreRepositoryImpl); every other entry is added solely by the
 * user's own tap in the directory.
 *
 * URLs and fingerprints below were verified live on 2026-12-17 by reading each
 * store's repo.json / index. Entries whose fingerprint could not be read from a
 * live repo.json keep a null fingerprint and say so in their comment; never
 * fabricate one.
 */
object CommunityStoreCatalog {

    const val CURATED_REPO_HOST = "verse-backend.priyasharma123150.workers.dev"

    fun isCuratedRepoUrl(url: String): Boolean {
        val trimmed = url.trim().lowercase()
        return trimmed.startsWith("https://$CURATED_REPO_HOST/repo/")
    }

    val secozzi = CommunityStore(
        id = "secozzi",
        side = Side.ANIME,
        name = "Secozzi (Jellyfin / Stremio / Torbox)",
        storeUrl = "https://raw.githubusercontent.com/Secozzi/aniyomi-extensions/refs/heads/repo/index.min.json",
        // Verified live 2026-12-17 from repo.json. The legacy index is now a
        // placeholder, but repo.json carries index_v2 -> index.pb, which
        // AnimeExtensionStoreService.fetch follows, so seeding stays compatible.
        signingKeyFingerprint = "480e90b05421e4f92fb789af27760718796e57b87c1a1ad66c55fa1f0a82df3e",
        languages = listOf("all"),
        hasVerifiedArabic = false,
        contentTier = ContentTier.SAFE,
        selfHosted = true,
    )

    val verseAnime = CommunityStore(
        id = "verse-anime",
        side = Side.ANIME,
        name = "Asgard Verse Anime",
        storeUrl = "https://verse-backend.priyasharma123150.workers.dev/repo/anime/index.min.json",
        signingKeyFingerprint = "cbec121aa82ebb02aaa73806992e0368a97d47b5451ed6524816d03084c45905",
        languages = listOf("en", "ar"),
        hasVerifiedArabic = true,
        contentTier = ContentTier.SAFE,
    )

    val verseManga = CommunityStore(
        id = "verse-manga",
        side = Side.MANGA,
        name = "Asgard Verse Manga",
        storeUrl = "https://verse-backend.priyasharma123150.workers.dev/repo/manga/index.min.json",
        signingKeyFingerprint = "9add655a78e96c4ec7a53ef89dccb557cb5d767489fac5e785d671a5a75d4da2",
        languages = listOf("en", "ar", "ko"),
        hasVerifiedArabic = true,
        contentTier = ContentTier.SAFE,
    )

    val entries: List<CommunityStore> = listOf(
        // ---- Anime ----
        verseAnime,
        CommunityStore(
            id = "yuzono-anime",
            side = Side.ANIME,
            name = "Yūzōnō Anime",
            storeUrl = "https://raw.githubusercontent.com/yuzono/anime-repo/repo/index.min.json",
            // Verified live 2026-12-17 from repo.json (index_v2 -> index.pb).
            signingKeyFingerprint = "cbec121aa82ebb02aaa73806992e0368a97d47b5451ed6524816d03084c45905",
            languages = listOf("ar", "en", "zh", "pt", "es", "fr", "de", "it", "hi", "id", "ko", "ru", "tr"),
            hasVerifiedArabic = true,
            contentTier = ContentTier.MIXED_18PLUS,
        ),
        CommunityStore(
            id = "kholbi-anime",
            side = Side.ANIME,
            name = "Kholbi Revived Anime",
            storeUrl = "https://raw.githubusercontent.com/Kholbi/aniyomi-extensions-revived/repo/index.min.json",
            // Verified live 2026-12-24 (HTTP 200); repo.json is absent so fingerprint stays null.
            signingKeyFingerprint = null,
            languages = listOf("ar", "en"),
            hasVerifiedArabic = true,
            contentTier = ContentTier.MIXED_18PLUS,
        ),
        secozzi,
        CommunityStore(
            id = "salmanbappi-anime",
            side = Side.ANIME,
            name = "SalmanBappi Extensions (AniZen)",
            storeUrl = "https://raw.githubusercontent.com/salmanbappi/extensions-repo/main/index.min.json",
            // Verified live 2026-12-17 from repo.json.
            signingKeyFingerprint = "c7ebe223044970f2f9738f600dc25c180d3ed03994e088aaf5709338c57b93af",
            // Arabic is claimed by the maintainer but was not verified, so it is
            // deliberately not listed or highlighted here.
            languages = listOf("en", "hi", "bn", "es"),
            hasVerifiedArabic = false,
            contentTier = ContentTier.MIXED,
        ),
        CommunityStore(
            id = "project-nox-anime",
            side = Side.ANIME,
            name = "Project Nox Anime",
            storeUrl = "https://raw.githubusercontent.com/ProjectNox-org/anime-extensoes/repo/index.min.json",
            // Verified live 2026-12-17 from repo.json; the live index contains
            // Arabic sources (e.g. Anime4Up, AnimeBlKom) and nsfw=1 entries.
            signingKeyFingerprint = "144f44e865cbfae6bde110489ef7ec142f0b1681f627a093a218650e21db5dad",
            languages = listOf("pt-BR", "en", "ar", "es", "zh"),
            hasVerifiedArabic = true,
            contentTier = ContentTier.MIXED_18PLUS,
        ),
        CommunityStore(
            id = "amrkmn-x-anime",
            side = Side.ANIME,
            name = "amrkmn/x (Yuzono mirror)",
            // Resilience mirror of the Yuzono anime store, synced every 4 hours.
            // URL fetched live 2026-12-17 (binary protobuf index); no repo.json is
            // published for the mirror, so the fingerprint stays unverified (null)
            // and matching relies on the URL only.
            storeUrl = "https://x.ujol.dev/yuzono/anime/index.pb",
            signingKeyFingerprint = null,
            languages = listOf("ar", "en", "zh"),
            hasVerifiedArabic = true,
            contentTier = ContentTier.MIXED_18PLUS,
        ),

        // ---- Manga / manhwa / manhua ----
        verseManga,
        CommunityStore(
            id = "keiyoushi",
            side = Side.MANGA,
            name = "Keiyoushi",
            storeUrl = "https://raw.githubusercontent.com/keiyoushi/extensions/repo/index.pb",
            // Modern protobuf store index (the legacy index.min.json only
            // carries "Outdated App" placeholders and repo.json is 404,
            // verified 2026-12-17). The store fetch reads the signing key
            // from index.pb itself, so no fingerprint is pinned here.
            signingKeyFingerprint = null,
            languages = listOf("en", "ar", "zh", "ko", "ja", "es", "pt-BR", "fr", "id", "vi", "tr"),
            hasVerifiedArabic = true,
            contentTier = ContentTier.MIXED_18PLUS,
            requiresStoreUpgrade = false,
        ),
        CommunityStore(
            id = "bilalmesk",
            side = Side.MANGA,
            name = "Bilalmesk Arabic Extensions",
            storeUrl = "https://raw.githubusercontent.com/Bilalmesk/mihon-extensions/repo/index.min.json",
            // Verified live 2026-12-17 from repo.json. Lib 1.6 APKs run
            // through the manga store stack.
            signingKeyFingerprint = "20710cd90e482b7b176d59be0e25ad18dc151635a1b88009e39904e1a5fd2f61",
            languages = listOf("ar"),
            hasVerifiedArabic = true,
            contentTier = ContentTier.MIXED,
            requiresStoreUpgrade = false,
        ),
        CommunityStore(
            id = "kavita",
            side = Side.MANGA,
            name = "Kavita (your own server)",
            storeUrl = "https://raw.githubusercontent.com/Kareadita/tach-extension/repo/index.min.json",
            // Verified live 2026-12-17 from repo.json. Self-hosted: the extension
            // reads the user's own Kavita library; there is no public catalog.
            signingKeyFingerprint = "5887aee6597996821a1f05ec0d88cac45ec2847143278ac6b1efc657bfad6be0",
            languages = listOf("all"),
            hasVerifiedArabic = false,
            contentTier = ContentTier.SAFE,
            selfHosted = true,
        ),
        CommunityStore(
            id = "mhrepo",
            side = Side.MANGA,
            name = "MHRepo (MarBou)",
            storeUrl = "https://raw.githubusercontent.com/marbou92/MHRepo/main/index.min.json",
            // Verified live 2026-12-17 from repo.json (index_v2 -> index.pb). The
            // legacy index.min.json is a placeholder; Arabic depth unverified.
            signingKeyFingerprint = "b6e621b40ac65e148b4b1213523e30a4ebba336f62e7243cd2851e700a911285",
            languages = listOf("en"),
            hasVerifiedArabic = false,
            contentTier = ContentTier.MIXED,
            requiresStoreUpgrade = false,
        ),
        CommunityStore(
            id = "nyora",
            side = Side.MANGA,
            name = "Nyora (on-device sources)",
            storeUrl = "https://raw.githubusercontent.com/Nyora-Manga/nyora-mihon/main/index.min.json",
            // Verified live 2026-12-17 from repo.json. Ships a separate 18+
            // extension next to the SFW one; Arabic quality not yet audited.
            signingKeyFingerprint = "8321e917421dc8b1a68d6a2d4d6a858856382f81d6ccdc209f5122276306d0f1",
            languages = listOf("en"),
            hasVerifiedArabic = false,
            contentTier = ContentTier.MIXED_18PLUS,
        ),
    )

    fun bySide(side: Side): List<CommunityStore> = entries.filter { it.side == side }
}
