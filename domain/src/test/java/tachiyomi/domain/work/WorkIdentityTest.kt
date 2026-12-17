package tachiyomi.domain.work

import io.kotest.matchers.shouldBe
import mihon.domain.extension.manga.model.MangaContentTier
import mihon.domain.extension.manga.model.MangaContentWarning
import org.junit.jupiter.api.Test
import tachiyomi.domain.work.model.RelationKind
import tachiyomi.domain.work.model.TitleNormalizer
import tachiyomi.domain.work.model.UnifiedSearchLanguage
import tachiyomi.domain.work.model.UnifiedSearchRules
import tachiyomi.domain.work.model.WorkType

class WorkIdentityTest {

    @Test
    fun `normalization folds case accents and punctuation`() {
        TitleNormalizer.normalize("Solo Leveling: Ragnarök!") shouldBe "solo leveling ragnarok"
        TitleNormalizer.normalize("  ONE   PIECE ") shouldBe "one piece"
    }

    @Test
    fun `normalization folds Arabic letters and drops the article`() {
        TitleNormalizer.normalize("المدرسة") shouldBe TitleNormalizer.normalize("مدرسه")
        TitleNormalizer.normalize("الفتى") shouldBe TitleNormalizer.normalize("فتي")
        TitleNormalizer.normalize("إمبراطور") shouldBe TitleNormalizer.normalize("امبراطور")
    }

    @Test
    fun `match score ranks exact above prefix above containment`() {
        TitleNormalizer.matchScore("One Piece", "One Piece") shouldBe 3
        TitleNormalizer.matchScore("One Piece", "One Piece Film Red") shouldBe 2
        TitleNormalizer.matchScore("Piece", "One Piece") shouldBe 1
        TitleNormalizer.matchScore("Naruto", "One Piece") shouldBe 0
    }

    @Test
    fun `exact match uses normalized titles`() {
        TitleNormalizer.isExactMatch("solo leveling", listOf("Solo Leveling", "Na Honjaman Level-Up")) shouldBe true
        TitleNormalizer.isExactMatch("Solo Leveling Ragnarok", listOf("Solo Leveling")) shouldBe false
    }

    @Test
    fun `work type maps AniList fields`() {
        WorkType.fromAniList("ANIME", "TV", "JP") shouldBe WorkType.ANIME
        WorkType.fromAniList("MANGA", "MANGA", "KR") shouldBe WorkType.MANHWA
        WorkType.fromAniList("MANGA", "MANGA", "CN") shouldBe WorkType.MANHUA
        WorkType.fromAniList("MANGA", "NOVEL", "JP") shouldBe WorkType.NOVEL
        WorkType.fromAniList("MANGA", "MANGA", "JP") shouldBe WorkType.MANGA
        WorkType.fromAniList(null, null, null) shouldBe WorkType.OTHER
    }

    @Test
    fun `relation kinds map from AniList strings`() {
        RelationKind.fromAniList("SEQUEL") shouldBe RelationKind.SEQUEL
        RelationKind.fromAniList("ADAPTATION") shouldBe RelationKind.ADAPTATION
        RelationKind.fromAniList("SOURCE") shouldBe RelationKind.OTHER
        RelationKind.fromAniList(null) shouldBe RelationKind.OTHER
    }

    @Test
    fun `language tabs filter source languages`() {
        UnifiedSearchLanguage.ALL.includes("ar") shouldBe true
        UnifiedSearchLanguage.ALL.includes("ja") shouldBe true
        UnifiedSearchLanguage.ARABIC.includes("ar") shouldBe true
        UnifiedSearchLanguage.ARABIC.includes("en") shouldBe false
        UnifiedSearchLanguage.ENGLISH.includes("EN") shouldBe true
        UnifiedSearchLanguage.ENGLISH.includes("ar") shouldBe false
    }

    @Test
    fun `manga source visibility follows the content tier`() {
        UnifiedSearchRules.isMangaSourceVisible(
            MangaContentWarning.SAFE,
            MangaContentTier.SAFE_ONLY,
        ) shouldBe true
        UnifiedSearchRules.isMangaSourceVisible(
            MangaContentWarning.MIXED,
            MangaContentTier.SAFE_ONLY,
        ) shouldBe false
        UnifiedSearchRules.isMangaSourceVisible(
            MangaContentWarning.MIXED,
            MangaContentTier.SAFE_AND_MIXED,
        ) shouldBe true
        UnifiedSearchRules.isMangaSourceVisible(
            MangaContentWarning.NSFW,
            MangaContentTier.SAFE_AND_MIXED,
        ) shouldBe false
        UnifiedSearchRules.isMangaSourceVisible(
            MangaContentWarning.NSFW,
            MangaContentTier.ALL,
        ) shouldBe true
        UnifiedSearchRules.isMangaSourceVisible(null, MangaContentTier.SAFE_ONLY) shouldBe true
    }

    @Test
    fun `anime source visibility follows the NSFW Boolean`() {
        UnifiedSearchRules.isAnimeSourceVisible(isNsfw = true, showNsfwSources = false) shouldBe false
        UnifiedSearchRules.isAnimeSourceVisible(isNsfw = true, showNsfwSources = true) shouldBe true
        UnifiedSearchRules.isAnimeSourceVisible(isNsfw = false, showNsfwSources = false) shouldBe true
    }

    @Test
    fun `exact match indices find normalized matches only`() {
        val items = listOf("Solo Leveling", "Solo Leveling: Ragnarok", "Tower of God")
        UnifiedSearchRules.exactMatchIndices(items, listOf("solo leveling")) shouldBe setOf(0)
        UnifiedSearchRules.exactMatchIndices(items, emptyList()) shouldBe emptySet()
    }
}
