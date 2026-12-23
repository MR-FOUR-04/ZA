package mihon.domain.extension

import java.util.Locale

/**
 * Filters out live-action short-drama apps (DramaBox / 1MinDrama / ReelShort)
 * and Western/regional movie & TV streaming scrapers from Anime extension
 * catalogs and Discover so Verse's Anime experience stays genuinely Anime.
 */
object NonAnimeExtensionFilter {

    private val ANIME_ALLOW_TOKENS = listOf(
        "anime",
        "aniwatch",
        "hianime",
        "anikoto",
        "anidap",
        "anizone",
        "anikai",
        "anix",
        "otaku",
        "crunchyroll",
        "gogo",
        "pahe",
        "witanime",
        "blkom",
        "slayer",
        "anime4up",
        "animelek",
        "anime3rb",
        "donghua",
        "hentai",
        "subsplease",
        "nyaa",
    )

    private val NON_ANIME_BLOCK_TOKENS = listOf(
        // Vertical short-drama soap opera apps
        "1mindrama",
        "onemindrama",
        "dramabox",
        "reelshort",
        "shorttv",
        "flextv",
        "goodshort",
        "moboreels",
        "shortmax",
        "kalostv",
        "netshort",
        "flickreels",
        "vigloo",
        "dramawave",
        "stardusttv",
        "sereal",
        // Live-action movies, Western TV, streaming scrapers
        "pixar",
        "primevideo",
        "prime video",
        "starwars",
        "star wars",
        "netflix",
        "disney",
        "1shows",
        "oneshows",
        "4khdhub",
        "fourkhdhub",
        "himovies",
        "flixhq",
        "sflix",
        "fmovies",
        "moviesmod",
        "hdhub4u",
        "vegamovies",
        "uhdmovies",
        "bollyflix",
        "desicinemas",
        "lookmovie",
        "soap2day",
        "cinezone",
        "vidsrc",
        "braflix",
        "binged",
        "multimovies",
        "streamflix",
        "hollywood",
        "bollywood",
        "dramacool",
        "kissasian",
        "asianload",
        "mydramalist",
        "kdrama",
        "cdrama",
        "cimatube",
        "cima4u",
        "akwam",
        "faselhd",
        "mycima",
        "wecima",
        "shahid",
        "arabseed",
        "egybest",
        "larooza",
        "lodynet",
        "esheeq",
        "qesset",
        "turkish",
    )

    fun isNonAnimeJunk(name: String, pkgName: String = ""): Boolean {
        val pkgLeaf = pkgName.substringAfterLast('.').lowercase(Locale.ROOT)
        val combined = "${name.lowercase(Locale.ROOT)} $pkgLeaf".trim()
        if (combined.isBlank()) return false
        if (ANIME_ALLOW_TOKENS.any { combined.contains(it) }) return false
        return NON_ANIME_BLOCK_TOKENS.any { combined.contains(it) }
    }
}
