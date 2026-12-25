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

    @Test
    fun `junk fallback section with no token overlap is not relevant`() {
        // Field report 2026-12-25: the source answered this query
        // with unrelated popular works. Stopword overlap ("all",
        // "the") and a shared prefix ("villainous") prove nothing.
        val junk = listOf(
            "Unexpected Romance",
            "Lord Preston's Secret Tutor",
            "The Oracle of the Villainous",
            "All Hail the Sect Leader",
            "The Last Place Hero's Return",
        )
        UnifiedSearchRules.hasRelevantResult(
            junk,
            listOf("My Disciples Are All Villains"),
        ) shouldBe false
    }

    @Test
    fun `one relevant result keeps the whole section`() {
        val mixed = listOf(
            "Unexpected Romance",
            "My Disciples Are All Villains",
            "All Hail the Sect Leader",
        )
        UnifiedSearchRules.hasRelevantResult(
            mixed,
            listOf("My Disciples Are All Villains"),
        ) shouldBe true
        // Apostrophe spelling shares the joined token.
        UnifiedSearchRules.hasRelevantResult(
            listOf("Omniscient Reader's Viewpoint"),
            listOf("omniscient readers viewpoint"),
        ) shouldBe true
    }

    @Test
    fun `arabic title found via translated variant is relevant`() {
        UnifiedSearchRules.hasRelevantResult(
            listOf("تلاميذي جميعهم أشرار", "قصة حب وليدة الصدفة"),
            listOf("My Disciples Are All Villains", "تلاميذي جميعهم أشرار"),
        ) shouldBe true
        // Same Arabic junk, judged against the translated variant.
        UnifiedSearchRules.hasRelevantResult(
            listOf("قصة حب وليدة الصدفة", "زواج الشاب فيرتر المزيف"),
            listOf("My Disciples Are All Villains", "تلاميذي جميعهم أشرار"),
        ) shouldBe false
    }

    @Test
    fun `cross-script results without a translated variant are kept`() {
        // Latin query, all-Arabic titles, no translation sent:
        // relevance cannot be judged from titles alone.
        UnifiedSearchRules.hasRelevantResult(
            listOf("تلاميذي جميعهم أشرار"),
            listOf("My Disciples Are All Villains"),
        ) shouldBe true
        UnifiedSearchRules.hasRelevantResult(emptyList(), listOf("Solo")) shouldBe true
        UnifiedSearchRules.hasRelevantResult(listOf("Solo Leveling"), emptyList()) shouldBe true
    }
}
