package tachiyomi.presentation.core.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/**
 * Verse active-state accent: terracotta brick red on dark surfaces
 * (#F06E5B, >=5.17:1 on navy) and deep brick red on light surfaces
 * (#AE3525, >=5.57:1 on light canvas), keyed to the app theme's
 * background rather than the system theme.
 */
val ColorScheme.active: Color
    @Composable
    get() {
        return if (background.luminance() < 0.5f) Color(0xFFF06E5B) else Color(0xFFAE3525)
    }
