package mihon.domain.extension.manga.model

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class MangaContentTierTest {

    @Test
    fun `safe only shows SAFE extensions in discovery`() {
        MangaContentTier.SAFE_ONLY.enabledWarnings() shouldBe setOf(MangaContentWarning.SAFE)
    }

    @Test
    fun `safe and mixed adds MIXED but not NSFW`() {
        MangaContentTier.SAFE_AND_MIXED.enabledWarnings() shouldBe setOf(
            MangaContentWarning.SAFE,
            MangaContentWarning.MIXED,
        )
    }

    @Test
    fun `all shows every tier`() {
        MangaContentTier.ALL.enabledWarnings() shouldBe MangaContentWarning.entries.toSet()
    }

    @Test
    fun `legacy opt-in migrates to ALL and opt-out to SAFE_ONLY`() {
        MangaContentTier.fromLegacyBoolean(true) shouldBe MangaContentTier.ALL
        MangaContentTier.fromLegacyBoolean(false) shouldBe MangaContentTier.SAFE_ONLY
    }

    @Test
    fun `unset stored ordinal resolves from the legacy Boolean`() {
        MangaContentTier.resolve(-1, legacyShowNsfwSources = true) shouldBe MangaContentTier.ALL
        MangaContentTier.resolve(-1, legacyShowNsfwSources = false) shouldBe MangaContentTier.SAFE_ONLY
    }

    @Test
    fun `stored ordinal wins over the legacy Boolean`() {
        MangaContentTier.resolve(
            MangaContentTier.SAFE_AND_MIXED.ordinal,
            legacyShowNsfwSources = false,
        ) shouldBe MangaContentTier.SAFE_AND_MIXED
        MangaContentTier.resolve(
            MangaContentTier.SAFE_ONLY.ordinal,
            legacyShowNsfwSources = true,
        ) shouldBe MangaContentTier.SAFE_ONLY
    }

    @Test
    fun `unknown stored ordinal falls back to the legacy Boolean`() {
        MangaContentTier.resolve(99, legacyShowNsfwSources = true) shouldBe MangaContentTier.ALL
        MangaContentTier.resolve(99, legacyShowNsfwSources = false) shouldBe MangaContentTier.SAFE_ONLY
    }
}
