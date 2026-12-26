package eu.kanade.tachiyomi.extension.util

import eu.kanade.tachiyomi.extension.anime.model.AnimeExtension
import eu.kanade.tachiyomi.extension.manga.model.MangaExtension
import mihon.domain.extension.NonAnimeExtensionFilter
import java.util.Locale

/**
 * Package-based safe allowlist filter for available manga/manhwa and anime extensions.
 *
 * Rules:
 * - Strictly blocks NSFW extensions (`isNsfw == true`).
 * - Matches by stable technical package ID (`pkgName`) rather than mutable display names.
 * - Curates 4 active buckets and hides all other languages/extensions:
 *   1. Arabic Manga/Manhwa: top 10 active sources
 *   2. English Manga/Manhwa: top 20 active sources (including multi-lang `all` packages like MangaDex/Comick)
 *   3. Arabic Anime: all safe, real anime sources (up to 10, excluding non-anime movie/drama junk)
 *   4. English Anime: top 20 active sources
 */
object SafeExtensionFilter {

    const val MAX_AR_MANGA = 10
    const val MAX_EN_MANGA = 20
    const val MAX_AR_ANIME = 10
    const val MAX_EN_ANIME = 20

    // 1. Top 10 Arabic manga/manhwa sources (ordered by priority; includes common pkg aliases)
    private val ALLOWED_AR_MANGA_GROUPS: List<Set<String>> = listOf(
        setOf("teamx", "teamxnovel"),
        setOf("azoramanga", "azora"),
        setOf("3asq", "asq"),
        setOf("mangaswat", "swatmanga"),
        setOf("dilar", "dilartube"),
        setOf("mangalek", "lekmanga"),
        setOf("lavascans", "lavatoons"),
        setOf("mangastarz", "starzmanga"),
        setOf("areamanga", "areascans"),
        setOf("olympusstaff", "olympus", "olympusv2"),
    )

    // 2. Top 20 English manga/manhwa sources (ordered by priority; includes multi-lang `all` pkg IDs)
    private val ALLOWED_EN_MANGA_GROUPS: List<Set<String>> = listOf(
        setOf("comick", "comickfun"),
        setOf("mangadex"),
        setOf("asurascans", "asura"),
        setOf("mangafire"),
        setOf("weebcentral", "mangasee"),
        setOf("mangahub"),
        setOf("mangatana", "mangakatana"),
        setOf("mangakakalot", "manganato", "mangabox"),
        setOf("manhuaplus"),
        setOf("mangaplus"),
        setOf("flamecomics", "flamescans"),
        setOf("rizzfables", "rizzcomic"),
        setOf("reaperscans", "reaper"),
        setOf("allanime"),
        setOf("mangapill"),
        setOf("toonily"),
        setOf("batoto", "bato"),
        setOf("mangabuddy"),
        setOf("webtoons", "webtoon"),
        setOf("tapas"),
    )

    // 3. Top 10 Arabic anime sources (ordered by priority; only real anime streaming sites)
    private val ALLOWED_AR_ANIME_GROUPS: List<Set<String>> = listOf(
        setOf("anime4up"),
        setOf("witanime"),
        setOf("okanime"),
        setOf("animelek"),
        setOf("animeblkom"),
        setOf("animerco"),
        setOf("arabanime"),
        setOf("xsanime"),
        setOf("animeiat"),
        setOf("arabseed", "faselhd", "egydead"),
    )

    // 4. Top 20 English anime sources (verified live in Kholbi Revived & Yuzono; excludes AniList tracker)
    private val ALLOWED_EN_ANIME_GROUPS: List<Set<String>> = listOf(
        setOf("hianime", "zoro", "aniwatch"),
        setOf("animepahe"),
        setOf("gogoanime", "anitaku"),
        setOf("allanime"),
        setOf("kickassanime"),
        setOf("nineanime", "aniwave"),
        setOf("animeheaven"),
        setOf("animegg"),
        setOf("animeowl"),
        setOf("animeonsen"),
        setOf("sudatchi"),
        setOf("kaido"),
        setOf("animesuge"),
        setOf("animeparadise"),
        setOf("animetake"),
        setOf("animex"),
        setOf("animekhor"),
        setOf("anizone"),
        setOf("hikari"),
        setOf("kayoanime"),
        setOf("animension"),
        setOf("animeflix"),
        setOf("anigato"),
        setOf("anichan"),
        setOf("bestdubbedanime"),
        setOf("donghuastream"),
        setOf("kissanime"),
        setOf("subsplease"),
    )

    private fun matchesToken(lowerPkg: String, token: String): Boolean {
        return lowerPkg.endsWith(".$token") || lowerPkg.contains(".$token.")
    }

    private fun rankInGroups(pkgName: String, groups: List<Set<String>>): Int {
        val lowerPkg = pkgName.lowercase(Locale.ROOT)
        return groups.indexOfFirst { group -> group.any { matchesToken(lowerPkg, it) } }
    }

    private fun baseLang(lang: String): String {
        val lower = lang.trim().lowercase(Locale.ROOT)
        return lower.substringBefore('-').substringBefore('_')
    }

    fun filterMangaExtensions(
        pkgName: String,
        lang: String,
        isNsfw: Boolean,
    ): Boolean {
        if (isNsfw) return false
        return when (baseLang(lang)) {
            "ar" -> rankInGroups(pkgName, ALLOWED_AR_MANGA_GROUPS) >= 0

            "en" -> rankInGroups(pkgName, ALLOWED_EN_MANGA_GROUPS) >= 0

            "all" -> {
                rankInGroups(pkgName, ALLOWED_EN_MANGA_GROUPS) >= 0 ||
                    rankInGroups(pkgName, ALLOWED_AR_MANGA_GROUPS) >= 0
            }

            else -> false
        }
    }

    fun filterAnimeExtensions(
        pkgName: String,
        lang: String,
        isNsfw: Boolean,
        name: String = "",
    ): Boolean {
        if (isNsfw) return false
        if (NonAnimeExtensionFilter.isNonAnimeJunk(name, pkgName)) return false
        return when (baseLang(lang)) {
            "ar" -> true
            "en", "all" -> rankInGroups(pkgName, ALLOWED_EN_ANIME_GROUPS) >= 0
            else -> false
        }
    }

    private const val CURATED_WORKER_HOST = "verse-backend.priyasharma123150.workers.dev"

    fun filterMangaList(extensions: List<MangaExtension.Available>): List<MangaExtension.Available> {
        val fromCurated = extensions
            .filter { !it.isNsfw && it.store.indexUrl.contains(CURATED_WORKER_HOST) }
            .distinctBy { it.pkgName }
        if (fromCurated.isNotEmpty()) {
            return fromCurated
        }

        val safe = extensions
            .filter { filterMangaExtensions(it.pkgName, it.lang, it.isNsfw) }
            .distinctBy { it.pkgName }

        val arList = safe
            .filter { baseLang(it.lang) == "ar" }
            .sortedBy { rankInGroups(it.pkgName, ALLOWED_AR_MANGA_GROUPS) }
            .take(MAX_AR_MANGA)

        val enList = safe
            .filter { baseLang(it.lang) != "ar" }
            .sortedBy { rankInGroups(it.pkgName, ALLOWED_EN_MANGA_GROUPS) }
            .take(MAX_EN_MANGA)

        return enList + arList
    }

    fun filterAnimeList(extensions: List<AnimeExtension.Available>): List<AnimeExtension.Available> {
        val fromCurated = extensions
            .filter { !it.isNsfw && it.store.indexUrl.contains(CURATED_WORKER_HOST) }
            .distinctBy { it.pkgName }
        if (fromCurated.isNotEmpty()) {
            return fromCurated
        }

        val safe = extensions
            .filter { filterAnimeExtensions(it.pkgName, it.lang, it.isNsfw, it.name) }
            .distinctBy { it.pkgName }

        val arList = safe
            .filter { baseLang(it.lang) == "ar" }
            .sortedWith(
                compareBy<AnimeExtension.Available> {
                    val rank = rankInGroups(it.pkgName, ALLOWED_AR_ANIME_GROUPS)
                    if (rank >= 0) rank else Int.MAX_VALUE
                }.thenBy { it.name.lowercase(Locale.ROOT) },
            )
            .take(MAX_AR_ANIME)

        val enList = safe
            .filter { baseLang(it.lang) != "ar" }
            .sortedBy { rankInGroups(it.pkgName, ALLOWED_EN_ANIME_GROUPS) }
            .take(MAX_EN_ANIME)

        return enList + arList
    }
}
