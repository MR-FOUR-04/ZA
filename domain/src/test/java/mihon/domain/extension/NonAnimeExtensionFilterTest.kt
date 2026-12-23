package mihon.domain.extension

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class NonAnimeExtensionFilterTest {

    @Test
    fun `blocks short-drama and movie streaming extensions`() {
        val junk = listOf(
            "1MinDrama" to "eu.kanade.tachiyomi.animeextension.all.onemindrama",
            "Pixar" to "eu.kanade.tachiyomi.animeextension.en.pixar",
            "Prime Video" to "eu.kanade.tachiyomi.animeextension.all.primevideo",
            "Star Wars" to "eu.kanade.tachiyomi.animeextension.en.starwars",
            "1Shows" to "eu.kanade.tachiyomi.animeextension.en.oneshows",
            "4KHDHub" to "eu.kanade.tachiyomi.animeextension.en.fourkhdhub",
            "DramaBox" to "eu.kanade.tachiyomi.animeextension.all.dramabox",
        )
        junk.forEach { (name, pkg) ->
            NonAnimeExtensionFilter.isNonAnimeJunk(name, pkg) shouldBe true
        }
    }

    @Test
    fun `keeps genuine anime extensions`() {
        val anime = listOf(
            "Anime4Up" to "eu.kanade.tachiyomi.animeextension.ar.anime4up",
            "WitAnime" to "eu.kanade.tachiyomi.animeextension.ar.witanime",
            "HiAnime" to "eu.kanade.tachiyomi.animeextension.en.hianime",
            "AnimePahe" to "eu.kanade.tachiyomi.animeextension.en.animepahe",
            "AnimeOnsen" to "eu.kanade.tachiyomi.animeextension.all.animeonsen",
            "Anime3rb" to "eu.kanade.tachiyomi.animeextension.ar.anime3rb",
        )
        anime.forEach { (name, pkg) ->
            NonAnimeExtensionFilter.isNonAnimeJunk(name, pkg) shouldBe false
        }
    }
}
