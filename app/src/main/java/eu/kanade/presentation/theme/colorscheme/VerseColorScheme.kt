package eu.kanade.presentation.theme.colorscheme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/**
 * Verse identity theme: content-first darkness with Brick Red accents.
 * Deep navy surfaces (Abyss -> Navy -> Raised) where covers supply the
 * color; brick red marks only what the user can act on.
 *
 * Dark tokens: Abyss #0A0F1E, Navy #111A30, Raised #1A2440,
 * Line #26325A, Brick Red #C94635, Brick Red Deep #A83526,
 * On Brick Red #FFFFFF, Brick Red Text #F06E5B,
 * White #FFFFFF, Mist #A9B4D0, Faint #6E7CA3,
 * Error #F3727F, Info #6FB3FF.
 */
internal object VerseColorScheme : BaseColorScheme() {

    override val darkScheme = darkColorScheme(
        primary = Color(0xFFC94635), // Verse Brick Red: CTA fill, badges, active chips (4.76:1 with white)
        onPrimary = Color(0xFFFFFFFF), // White on Brick Red
        primaryContainer = Color(0xFFA83526), // Brick Red Deep (pressed, 6.56:1 with white)
        onPrimaryContainer = Color(0xFFFFFFFF),
        inversePrimary = Color(0xFFA83526), // 6.56:1 on inverseSurface (#FFFFFF)
        secondary = Color(0xFFC94635), // Unread badge
        onSecondary = Color(0xFFFFFFFF), // Unread badge text
        secondaryContainer = Color(0xFFC94635), // Selected chip fill
        onSecondaryContainer = Color(0xFFFFFFFF), // Selected chip text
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
        primary = Color(0xFFC94635), // Verse Brick Red fill (4.76:1 with white)
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFA83526), // Brick Red Deep (6.56:1 with white)
        onPrimaryContainer = Color(0xFFFFFFFF),
        inversePrimary = Color(0xFFF06E5B), // 6.06:1 on inverseSurface (#10162A)
        secondary = Color(0xFFC94635), // Unread badge
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFC94635), // Selected chip fill
        onSecondaryContainer = Color(0xFFFFFFFF),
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
