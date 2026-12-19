package tachiyomi.presentation.core.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/**
 * Verse active-state accent: gold on dark surfaces, deep gold on
 * light ones (DESIGN.md gold-text rule), keyed to the app theme's
 * background rather than the system theme.
 */
val ColorScheme.active: Color
    @Composable
    get() {
        return if (background.luminance() < 0.5f) Color(0xFFE8B84B) else Color(0xFF7A5A12)
    }
