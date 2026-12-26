package tachiyomi.domain.work

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class AdultPolicyTest {

    @Test
    fun `explicit entry tags are hentai`() {
        for (tag in listOf(
            "Hentai",
            "hentai manga",
            "Pornographic",
            "Porn",
            "XXX",
            " xxx ",
            "هنتاي",
        )) {
            AdultPolicy.hasExplicitTag(listOf("Action", tag)) shouldBe true
            AdultPolicy.isExplicitHentai(entryGenres = listOf(tag)) shouldBe true
        }
    }

    @Test
    fun `yuri yaoi and bl gl tags are forbidden`() {
        for (tag in listOf(
            "Yuri",
            "Yaoi",
            "Boys Love",
            "Boys' Love",
            "Boy's Love",
            "Girls Love",
            "Girl's Love",
            "Shounen Ai",
            "shounen-ai",
            "Shoujo Ai",
            "shoujo-ai",
            "BL",
            "bl",
            "GL",
            "Action, Yaoi, Romance",
            "يوري",
            "ياوي",
            "حب الفتيان",
            "حب الفتيات",
        )) {
            AdultPolicy.hasExplicitTag(listOf("Romance", tag)) shouldBe true
            AdultPolicy.isExplicitHentai(entryGenres = listOf(tag)) shouldBe true
            // Metadata arm needs the same confident identity.
            AdultPolicy.isExplicitHentai(
                metadataGenres = listOf(tag),
                metadataConfidence = 3,
            ) shouldBe true
            AdultPolicy.isExplicitHentai(
                metadataGenres = listOf(tag),
                metadataConfidence = 2,
            ) shouldBe false
        }
    }

    @Test
    fun `bl gl letters inside other words are allowed`() {
        for (genres in listOf(
            listOf("Black", "Blood"),
            listOf("Glory", "Global"),
            listOf("Yuriko"),
            listOf("Shounen", "Ai"),
            listOf("Love", "Romance"),
            listOf("Boys", "Girls"),
        )) {
            AdultPolicy.hasExplicitTag(genres) shouldBe false
            AdultPolicy.isExplicitHentai(entryGenres = genres) shouldBe false
        }
    }

    @Test
    fun `mature ecchi violence and rating tags are allowed`() {
        for (genres in listOf(
            listOf("Ecchi", "Romance"),
            listOf("Mature", "Violence", "Gore"),
            listOf("Adult", "Drama"),
            listOf("Adult Romance"),
            listOf("Adult Cast"),
            listOf("Erotica", "Smut"),
            listOf("18+", "R18", "NSFW", "Explicit"),
            listOf("Seinen", "Josei"),
            emptyList(),
        )) {
            AdultPolicy.hasExplicitTag(genres) shouldBe false
            AdultPolicy.isExplicitHentai(entryGenres = genres) shouldBe false
        }
        AdultPolicy.hasExplicitTag(null) shouldBe false
        AdultPolicy.isExplicitHentai() shouldBe false
    }

    @Test
    fun `metadata explicit tag needs confident identity`() {
        AdultPolicy.isExplicitHentai(
            metadataGenres = listOf("Hentai"),
            metadataConfidence = 3,
        ) shouldBe true
        AdultPolicy.isExplicitHentai(
            metadataGenres = listOf("Hentai"),
            metadataConfidence = 2,
        ) shouldBe false
        AdultPolicy.isExplicitHentai(
            metadataGenres = listOf("Hentai"),
            metadataConfidence = 0,
        ) shouldBe false
        // Entry tag needs no metadata confidence.
        AdultPolicy.isExplicitHentai(
            entryGenres = listOf("Hentai"),
            metadataConfidence = 0,
        ) shouldBe true
    }

    @Test
    fun `anilist isAdult alone is allowed, with nsfw source is hentai`() {
        AdultPolicy.isExplicitHentai(
            metadataIsAdult = true,
            metadataConfidence = 3,
        ) shouldBe false
        AdultPolicy.isExplicitHentai(
            metadataIsAdult = true,
            metadataConfidence = 3,
            sourceIsNsfw = true,
        ) shouldBe true
        // Sub-confidence metadata never combines.
        AdultPolicy.isExplicitHentai(
            metadataIsAdult = true,
            metadataConfidence = 2,
            sourceIsNsfw = true,
        ) shouldBe false
    }

    @Test
    fun `strong entry tag only counts with nsfw source`() {
        for (tag in listOf("Adult", "adults only", "Smut", "Erotica", "R18", "R-18")) {
            AdultPolicy.isExplicitHentai(entryGenres = listOf(tag)) shouldBe false
            AdultPolicy.isExplicitHentai(
                entryGenres = listOf(tag),
                sourceIsNsfw = true,
            ) shouldBe true
        }
        // Exact-ish: compound adult tags never combine, Adult Cast least of all.
        for (tag in listOf("Adult Romance", "Adult Cast", "Mature", "Ecchi", "18+")) {
            AdultPolicy.isExplicitHentai(
                entryGenres = listOf(tag),
                sourceIsNsfw = true,
            ) shouldBe false
        }
        // NSFW source alone is allowed.
        AdultPolicy.isExplicitHentai(
            entryGenres = listOf("Action"),
            sourceIsNsfw = true,
        ) shouldBe false
        AdultPolicy.isExplicitHentai(sourceIsNsfw = true) shouldBe false
    }
}
