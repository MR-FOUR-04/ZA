package eu.kanade.tachiyomi.extension.util

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class SafeExtensionFilterTest {

    @Test
    fun `blocks nsfw extensions regardless of language or package`() {
        SafeExtensionFilter.filterMangaExtensions(
            pkgName = "eu.kanade.tachiyomi.extension.en.mangadex",
            lang = "en",
            isNsfw = true,
        ) shouldBe false
        SafeExtensionFilter.filterAnimeExtensions(
            pkgName = "eu.kanade.tachiyomi.animeextension.ar.anime4up",
            lang = "ar",
            isNsfw = true,
        ) shouldBe false
    }

    @Test
    fun `allows curated arabic and english manga packages including multi-lang all`() {
        SafeExtensionFilter.filterMangaExtensions(
            pkgName = "eu.kanade.tachiyomi.extension.ar.teamx",
            lang = "ar",
            isNsfw = false,
        ) shouldBe true
        SafeExtensionFilter.filterMangaExtensions(
            pkgName = "eu.kanade.tachiyomi.extension.all.mangadex",
            lang = "all",
            isNsfw = false,
        ) shouldBe true
        SafeExtensionFilter.filterMangaExtensions(
            pkgName = "eu.kanade.tachiyomi.extension.fr.japscan",
            lang = "fr",
            isNsfw = false,
        ) shouldBe false
    }

    @Test
    fun `allows safe arabic anime and curated english anime while blocking non-anime junk`() {
        SafeExtensionFilter.filterAnimeExtensions(
            pkgName = "eu.kanade.tachiyomi.animeextension.ar.witanime",
            lang = "ar",
            isNsfw = false,
            name = "WitAnime",
        ) shouldBe true
        SafeExtensionFilter.filterAnimeExtensions(
            pkgName = "eu.kanade.tachiyomi.animeextension.en.animepahe",
            lang = "en",
            isNsfw = false,
            name = "AnimePahe",
        ) shouldBe true
        SafeExtensionFilter.filterAnimeExtensions(
            pkgName = "eu.kanade.tachiyomi.animeextension.es.animeflv",
            lang = "es",
            isNsfw = false,
            name = "AnimeFLV",
        ) shouldBe false
    }
}
