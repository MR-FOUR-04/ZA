package eu.kanade.presentation.theme.colorscheme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/**
 * Verse identity theme: deep navy surfaces with gold accents, matching
 * the app icon and the download site.
 *
 * Key colors:
 * Primary (gold) #F5B544
 * Background (navy) #0A1128
 * Surface navy steps #0E1B3D / #14234F
 */
internal object VerseColorScheme : BaseColorScheme() {

    override val darkScheme = darkColorScheme(
        primary = Color(0xFFF5B544),
        onPrimary = Color(0xFF3A2503),
        primaryContainer = Color(0xFF5C3D08),
        onPrimaryContainer = Color(0xFFFFE3B3),
        inversePrimary = Color(0xFF8A5E10),
        secondary = Color(0xFFF5B544), // Unread badge
        onSecondary = Color(0xFF3A2503), // Unread badge text
        secondaryContainer = Color(0xFF27406E), // Navigation bar selector pill & progress
        onSecondaryContainer = Color(0xFFD9E4FF), // Navigation bar selector icon
        tertiary = Color(0xFF9BC3FF), // Downloaded badge
        onTertiary = Color(0xFF0A2447), // Downloaded badge text
        tertiaryContainer = Color(0xFF1C3D6E),
        onTertiaryContainer = Color(0xFFD6E6FF),
        background = Color(0xFF0A1128),
        onBackground = Color(0xFFE8ECF8),
        surface = Color(0xFF0A1128),
        onSurface = Color(0xFFE8ECF8),
        surfaceVariant = Color(0xFF14234F), // Navigation bar background (ThemePrefWidget)
        onSurfaceVariant = Color(0xFFB9C4DE),
        surfaceTint = Color(0xFFF5B544),
        inverseSurface = Color(0xFFE8ECF8),
        inverseOnSurface = Color(0xFF0A1128),
        error = Color(0xFFFFB4AB),
        onError = Color(0xFF690005),
        errorContainer = Color(0xFF93000A),
        onErrorContainer = Color(0xFFFFDAD6),
        outline = Color(0xFF7E8DB0),
        outlineVariant = Color(0xFF2A3A63),
        surfaceContainerLowest = Color(0xFF070D20),
        surfaceContainerLow = Color(0xFF0D1733),
        surfaceContainer = Color(0xFF0E1B3D), // Navigation bar background
        surfaceContainerHigh = Color(0xFF14234F),
        surfaceContainerHighest = Color(0xFF1B2E5E),
    )

    override val lightScheme = lightColorScheme(
        primary = Color(0xFF8A5E10),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFFFE3B3),
        onPrimaryContainer = Color(0xFF3A2503),
        inversePrimary = Color(0xFFF5B544),
        secondary = Color(0xFF8A5E10), // Unread badge
        onSecondary = Color(0xFFFFFFFF), // Unread badge text
        secondaryContainer = Color(0xFFD9E4FF), // Navigation bar selector pill & progress
        onSecondaryContainer = Color(0xFF0E1B3D), // Navigation bar selector icon
        tertiary = Color(0xFF2C5FA8), // Downloaded badge
        onTertiary = Color(0xFFFFFFFF), // Downloaded badge text
        tertiaryContainer = Color(0xFFD6E6FF),
        onTertiaryContainer = Color(0xFF0A2447),
        background = Color(0xFFFBF8F1),
        onBackground = Color(0xFF0E1B3D),
        surface = Color(0xFFFBF8F1),
        onSurface = Color(0xFF0E1B3D),
        surfaceVariant = Color(0xFFF1E9D8), // Navigation bar background (ThemePrefWidget)
        onSurfaceVariant = Color(0xFF4A5878),
        surfaceTint = Color(0xFF8A5E10),
        inverseSurface = Color(0xFF14234F),
        inverseOnSurface = Color(0xFFF5EFE2),
        error = Color(0xFFBA1A1A),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFFDAD6),
        onErrorContainer = Color(0xFF410002),
        outline = Color(0xFF6B7799),
        outlineVariant = Color(0xFFC9D2E8),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF7F2E6),
        surfaceContainer = Color(0xFFF1E9D8), // Navigation bar background
        surfaceContainerHigh = Color(0xFFFBF8F1),
        surfaceContainerHighest = Color(0xFFFFFFFF),
    )
}
