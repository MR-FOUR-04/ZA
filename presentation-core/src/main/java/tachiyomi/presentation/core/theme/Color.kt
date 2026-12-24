package tachiyomi.presentation.core.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/**
 * Text/icon-safe accent. The Verse palette's primary (#C94635) is a
 * fill token: as text on dark navy surfaces it only reaches
 * 3.22:1-4.01:1, below the 4.5:1 floor for normal text, so Verse
 * surfaces use #F06E5B on dark (>=5.17:1) and #AE3525 on light
 * (>=5.57:1), keyed to the app theme's background rather than the
 * system theme. Legacy palettes keep their own primary, whose
 * tokens were designed to double as text.
 */
val ColorScheme.active: Color
    @Composable
    get() {
        if (primary != Color(0xFFC94635)) return primary
        return if (background.luminance() < 0.5f) Color(0xFFF06E5B) else Color(0xFFAE3525)
    }
