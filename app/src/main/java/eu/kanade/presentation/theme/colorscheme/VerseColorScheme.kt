package eu.kanade.presentation.theme.colorscheme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/**
 * Verse identity theme, codified in DESIGN.md: content-first darkness.
 * Deep navy surfaces (Abyss -> Navy -> Raised) where covers supply the
 * color; gold marks only what the user can act on.
 *
 * Dark tokens: Abyss #0A0F1E, Navy #111A30, Raised #1A2440,
 * Line #26325A, Gold #E8B84B, Gold Deep #C99A2E, On Gold #0A0F1E,
 * White #FFFFFF, Mist #A9B4D0, Faint #6E7CA3,
 * Error #F3727F, Info #6FB3FF.
 */
internal object VerseColorScheme : BaseColorScheme() {

    override val darkScheme = darkColorScheme(
        primary = Color(0xFFE8B84B), // Verse Gold: CTA fill, active state, rating
        onPrimary = Color(0xFF0A0F1E), // On Gold
        primaryContainer = Color(0xFFC99A2E), // Gold Deep (pressed)
        onPrimaryContainer = Color(0xFF0A0F1E),
        inversePrimary = Color(0xFFC99A2E),
        secondary = Color(0xFFE8B84B), // Unread badge
        onSecondary = Color(0xFF0A0F1E), // Unread badge text
        secondaryContainer = Color(0xFFE8B84B), // Selected chip fill
        onSecondaryContainer = Color(0xFF0A0F1E), // Selected chip text
        tertiary = Color(0xFF6FB3FF), // Downloaded badge (Info)
        onTertiary = Color(0xFF0A0F1E), // Downloaded badge text
        tertiaryContainer = Color(0xFF1A2440), // Raised
        onTertiaryContainer = Color(0xFFA9B4D0), // Mist
        background = Color(0xFF0A0F1E), // Abyss canvas
        onBackground = Color(0xFFFFFFFF), // White
        surface = Color(0xFF0A0F1E), // Abyss
        onSurface = Color(0xFFFFFFFF), // White
        surfaceVariant = Color(0xFF1A2440), // Raised
        onSurfaceVariant = Color(0xFFA9B4D0), // Mist (tinted secondary text)
        surfaceTint = Color(0xFF111A30),
        inverseSurface = Color(0xFFFFFFFF),
        inverseOnSurface = Color(0xFF0A0F1E),
        error = Color(0xFFF3727F),
        onError = Color(0xFF0A0F1E),
        errorContainer = Color(0xFF5E1F28),
        onErrorContainer = Color(0xFFFFB3BC), // 7.30:1 on errorContainer
        outline = Color(0xFF6E7CA3), // Faint (prominent borders only)
        outlineVariant = Color(0xFF26325A), // Line hairlines
        surfaceContainerLowest = Color(0xFF0A0F1E), // Abyss
        surfaceContainerLow = Color(0xFF0D1428),
        surfaceContainer = Color(0xFF111A30), // Navy: cards, bottom bar
        surfaceContainerHigh = Color(0xFF1A2440), // Raised: interactive, sheets
        surfaceContainerHighest = Color(0xFF26325A), // Line tone: skeleton highlight
    )

    override val lightScheme = lightColorScheme(
        primary = Color(0xFFE8B84B), // Gold unchanged (fill + on-gold text)
        onPrimary = Color(0xFF0A0F1E),
        primaryContainer = Color(0xFFC99A2E), // Gold Deep
        onPrimaryContainer = Color(0xFF0A0F1E),
        inversePrimary = Color(0xFFC99A2E),
        secondary = Color(0xFFE8B84B), // Unread badge
        onSecondary = Color(0xFF0A0F1E),
        secondaryContainer = Color(0xFFE8B84B), // Selected chip fill
        onSecondaryContainer = Color(0xFF0A0F1E),
        tertiary = Color(0xFF6FB3FF), // Downloaded badge (Info)
        onTertiary = Color(0xFF0A0F1E),
        tertiaryContainer = Color(0xFFEEF1F8), // Raised
        onTertiaryContainer = Color(0xFF4A5570), // Mist
        background = Color(0xFFF6F7FB), // Canvas
        onBackground = Color(0xFF10162A), // Text
        surface = Color(0xFFFFFFFF), // Surface
        onSurface = Color(0xFF10162A),
        surfaceVariant = Color(0xFFEEF1F8), // Raised
        onSurfaceVariant = Color(0xFF4A5570), // Mist
        surfaceTint = Color(0xFFFFFFFF),
        inverseSurface = Color(0xFF10162A),
        inverseOnSurface = Color(0xFFF6F7FB),
        error = Color(0xFFB3261E), // >=4.5:1 on light surfaces
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFDE3E6),
        onErrorContainer = Color(0xFF8C1D2C),
        outline = Color(0xFF8A94AD),
        outlineVariant = Color(0xFFD8DEEC), // Line
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF6F7FB), // Canvas
        surfaceContainer = Color(0xFFFFFFFF), // Surface
        surfaceContainerHigh = Color(0xFFEEF1F8), // Raised
        surfaceContainerHighest = Color(0xFFD8DEEC), // Line tone: skeleton highlight
    )
}
