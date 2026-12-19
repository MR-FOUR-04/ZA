package mihon.domain.extension.manga.model

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class MangaContentTierTest {

    @Test
    fun `safe only hides explicit adult but shows MIXED`() {
        // Rabah's 2026-12-18 decision: SAFE_ONLY hides only
        // NSFW-warning sources; MIXED stays visible.
        MangaContentTier.SAFE_ONLY.enabledWarnings() shouldBe setOf(
            MangaContentWarning.SAFE,
            MangaContentWarning.MIXED,
        )
    }

    @Test
    fun `safe and mixed is a legacy alias of safe only visibility`() {
        MangaContentTier.SAFE_AND_MIXED.enabledWarnings() shouldBe
            MangaContentTier.SAFE_ONLY.enabledWarnings()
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

    @Test
    fun `restoring a higher tier never raises the current tier`() {
        MangaContentTier.clampRestored(
            MangaContentTier.SAFE_ONLY,
            MangaContentTier.ALL,
        ) shouldBe MangaContentTier.SAFE_ONLY
        MangaContentTier.clampRestored(
            MangaContentTier.SAFE_ONLY,
            MangaContentTier.SAFE_AND_MIXED,
        ) shouldBe MangaContentTier.SAFE_ONLY
        MangaContentTier.clampRestored(
            MangaContentTier.SAFE_AND_MIXED,
            MangaContentTier.ALL,
        ) shouldBe MangaContentTier.SAFE_AND_MIXED
    }

    @Test
    fun `restoring a lower tier lowers the current tier`() {
        MangaContentTier.clampRestored(
            MangaContentTier.ALL,
            MangaContentTier.SAFE_ONLY,
        ) shouldBe MangaContentTier.SAFE_ONLY
        MangaContentTier.clampRestored(
            MangaContentTier.ALL,
            MangaContentTier.SAFE_AND_MIXED,
        ) shouldBe MangaContentTier.SAFE_AND_MIXED
        MangaContentTier.clampRestored(
            MangaContentTier.SAFE_AND_MIXED,
            MangaContentTier.SAFE_ONLY,
        ) shouldBe MangaContentTier.SAFE_ONLY
    }

    @Test
    fun `restoring the same tier keeps it`() {
        MangaContentTier.entries.forEach { tier ->
            MangaContentTier.clampRestored(tier, tier) shouldBe tier
        }
    }

    @Test
    fun `legacy-only backup resolves then clamps like a stored tier`() {
        // A pre-tier backup carries only show_nsfw_source=true,
        // which resolves to ALL; onto a SAFE_ONLY device the
        // restore must still not raise the tier.
        val legacyAll = MangaContentTier.resolve(-1, legacyShowNsfwSources = true)
        MangaContentTier.clampRestored(
            MangaContentTier.SAFE_ONLY,
            legacyAll,
        ) shouldBe MangaContentTier.SAFE_ONLY
        // A legacy opt-out backup resolves to SAFE_ONLY and
        // lowers an ALL device.
        val legacySafe = MangaContentTier.resolve(-1, legacyShowNsfwSources = false)
        MangaContentTier.clampRestored(
            MangaContentTier.ALL,
            legacySafe,
        ) shouldBe MangaContentTier.SAFE_ONLY
    }

    @Test
    fun `malformed backup ordinal falls back before clamping`() {
        // An unknown ordinal resolves from the legacy Boolean
        // first, so a corrupt backup value can neither raise
        // a SAFE_ONLY device nor keep an ALL device raised
        // when its legacy flag says opt-out.
        val malformedOptIn = MangaContentTier.resolve(99, legacyShowNsfwSources = true)
        MangaContentTier.clampRestored(
            MangaContentTier.SAFE_ONLY,
            malformedOptIn,
        ) shouldBe MangaContentTier.SAFE_ONLY
        val malformedOptOut = MangaContentTier.resolve(99, legacyShowNsfwSources = false)
        MangaContentTier.clampRestored(
            MangaContentTier.ALL,
            malformedOptOut,
        ) shouldBe MangaContentTier.SAFE_ONLY
        val negative = MangaContentTier.resolve(-5, legacyShowNsfwSources = true)
        MangaContentTier.clampRestored(
            MangaContentTier.SAFE_AND_MIXED,
            negative,
        ) shouldBe MangaContentTier.SAFE_AND_MIXED
    }
}
