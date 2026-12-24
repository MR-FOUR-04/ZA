package tachiyomi.domain.work

import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tachiyomi.domain.work.model.UnifiedSearchRules

class UnifiedSearchRulesTest {

    @Test
    fun `regional and multi-language sources are always searchable`() {
        UnifiedSearchRules.isSearchableLanguage("en-US", setOf("ar")) shouldBe true
        UnifiedSearchRules.isSearchableLanguage("ar-EG", setOf("en")) shouldBe true
        UnifiedSearchRules.isSearchableLanguage("all", emptySet()) shouldBe true
        UnifiedSearchRules.isSearchableLanguage(" EN ", emptySet()) shouldBe true
    }

    @Test
    fun `other languages need explicit enablement`() {
        UnifiedSearchRules.isSearchableLanguage("fr", setOf("en", "ar")) shouldBe false
        UnifiedSearchRules.isSearchableLanguage("fr-FR", setOf("fr")) shouldBe true
        UnifiedSearchRules.isSearchableLanguage("", setOf("en")) shouldBe false
        UnifiedSearchRules.isSearchableLanguage(null, setOf("en")) shouldBe false
    }

    @Test
    fun `query variants keep the typed title first and add spellings`() {
        val variants = UnifiedSearchRules.queryVariants(
            "The Beginning After the End",
        )
        variants.first() shouldBe "The Beginning After the End"
        variants shouldContain "Beginning After the End"

        val apostrophe = UnifiedSearchRules.queryVariants(
            "Omniscient Reader's Viewpoint",
        )
        apostrophe shouldContain "Omniscient Readers Viewpoint"
    }

    @Test
    fun `query variants include alternate titles and strip Arabic marks`() {
        val variants = UnifiedSearchRules.queryVariants(
            "البِداية بعد النهاية",
            alternateTitles = listOf("The Beginning After the End"),
        )
        variants.first() shouldBe "البداية بعد النهاية"
        variants shouldContain "The Beginning After the End"
        UnifiedSearchRules.containsArabic("البداية بعد النهاية") shouldBe true
        UnifiedSearchRules.containsArabic("Solo Leveling") shouldBe false
    }
}
