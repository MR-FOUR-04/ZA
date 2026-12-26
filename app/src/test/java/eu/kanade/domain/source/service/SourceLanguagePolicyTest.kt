package eu.kanade.domain.source.service

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class SourceLanguagePolicyTest {

    @Test
    fun `normalize trims lowercases and keeps the base language`() {
        SourceLanguagePolicy.normalize(" EN ") shouldBe "en"
        SourceLanguagePolicy.normalize("en-US") shouldBe "en"
        SourceLanguagePolicy.normalize("ar-EG") shouldBe "ar"
        SourceLanguagePolicy.normalize(" AR-dz ") shouldBe "ar"
        SourceLanguagePolicy.normalize("") shouldBe ""
        SourceLanguagePolicy.normalize(null) shouldBe ""
    }

    @Test
    fun `only English, Arabic, and Korean base languages are allowed`() {
        SourceLanguagePolicy.isAllowed("en") shouldBe true
        SourceLanguagePolicy.isAllowed("en-GB") shouldBe true
        SourceLanguagePolicy.isAllowed("ar") shouldBe true
        SourceLanguagePolicy.isAllowed("ar-EG") shouldBe true
        SourceLanguagePolicy.isAllowed("ko") shouldBe true
        SourceLanguagePolicy.isAllowed("ko-KR") shouldBe true
        SourceLanguagePolicy.isAllowed("fr") shouldBe false
        SourceLanguagePolicy.isAllowed("all") shouldBe false
        SourceLanguagePolicy.isAllowed("") shouldBe false
        SourceLanguagePolicy.isAllowed(null) shouldBe false
    }

    @Test
    fun `English ranks before Arabic and Korean, and other languages rank last`() {
        SourceLanguagePolicy.rank("en") shouldBe 0
        SourceLanguagePolicy.rank("en-US") shouldBe 0
        SourceLanguagePolicy.rank("ar") shouldBe 1
        SourceLanguagePolicy.rank("ar-EG") shouldBe 1
        SourceLanguagePolicy.rank("ko") shouldBe 2
        SourceLanguagePolicy.rank("fr") shouldBe 3
        SourceLanguagePolicy.rank(null) shouldBe 3
    }

    @Test
    fun `enabled languages are intersected after base normalization`() {
        SourceLanguagePolicy.intersectEnabled(
            setOf("en-US", " AR-EG ", "ko-KR", "fr", "all"),
        ) shouldBe setOf("en", "ar", "ko")
    }
}
