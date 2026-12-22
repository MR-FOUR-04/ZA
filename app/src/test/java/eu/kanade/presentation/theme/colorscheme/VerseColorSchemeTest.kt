package eu.kanade.presentation.theme.colorscheme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import eu.kanade.presentation.theme.VerseBrickRed
import eu.kanade.presentation.theme.VerseBrickRedDeep
import eu.kanade.presentation.theme.VerseBrickRedTextDark
import eu.kanade.presentation.theme.VerseBrickRedTextLight
import io.kotest.matchers.floats.shouldBeGreaterThanOrEqual
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class VerseColorSchemeTest {

    private fun contrastRatio(foreground: Color, background: Color): Float {
        val l1 = maxOf(foreground.luminance(), background.luminance())
        val l2 = minOf(foreground.luminance(), background.luminance())
        return (l1 + 0.05f) / (l2 + 0.05f)
    }

    @Test
    fun `dark scheme uses brick red accents with WCAG AA contrast`() {
        val scheme = VerseColorScheme.darkScheme

        scheme.primary shouldBe VerseBrickRed
        scheme.primaryContainer shouldBe VerseBrickRedDeep

        contrastRatio(scheme.onPrimary, scheme.primary) shouldBeGreaterThanOrEqual 4.5f
        contrastRatio(scheme.onPrimaryContainer, scheme.primaryContainer) shouldBeGreaterThanOrEqual 4.5f
        contrastRatio(scheme.onSecondary, scheme.secondary) shouldBeGreaterThanOrEqual 4.5f
        contrastRatio(scheme.onSecondaryContainer, scheme.secondaryContainer) shouldBeGreaterThanOrEqual 4.5f
        contrastRatio(scheme.inversePrimary, scheme.inverseSurface) shouldBeGreaterThanOrEqual 4.5f

        contrastRatio(VerseBrickRedTextDark, scheme.background) shouldBeGreaterThanOrEqual 4.5f
        contrastRatio(VerseBrickRedTextDark, scheme.surfaceContainer) shouldBeGreaterThanOrEqual 4.5f
        contrastRatio(VerseBrickRedTextDark, scheme.surfaceContainerHigh) shouldBeGreaterThanOrEqual 4.5f
    }

    @Test
    fun `light scheme uses brick red accents with WCAG AA contrast`() {
        val scheme = VerseColorScheme.lightScheme

        scheme.primary shouldBe VerseBrickRed
        scheme.primaryContainer shouldBe VerseBrickRedDeep

        contrastRatio(scheme.onPrimary, scheme.primary) shouldBeGreaterThanOrEqual 4.5f
        contrastRatio(scheme.onPrimaryContainer, scheme.primaryContainer) shouldBeGreaterThanOrEqual 4.5f
        contrastRatio(scheme.onSecondary, scheme.secondary) shouldBeGreaterThanOrEqual 4.5f
        contrastRatio(scheme.onSecondaryContainer, scheme.secondaryContainer) shouldBeGreaterThanOrEqual 4.5f
        contrastRatio(scheme.inversePrimary, scheme.inverseSurface) shouldBeGreaterThanOrEqual 4.5f

        contrastRatio(VerseBrickRedTextLight, scheme.background) shouldBeGreaterThanOrEqual 4.5f
        contrastRatio(VerseBrickRedTextLight, scheme.surface) shouldBeGreaterThanOrEqual 4.5f
        contrastRatio(VerseBrickRedTextLight, scheme.surfaceContainerHigh) shouldBeGreaterThanOrEqual 4.5f
    }
}
