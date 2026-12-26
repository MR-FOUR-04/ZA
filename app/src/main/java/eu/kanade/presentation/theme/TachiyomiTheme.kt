package eu.kanade.presentation.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material.ripple.RippleAlpha
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RippleConfiguration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.SoundEffectOnInteraction
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.domain.ui.model.AppTheme
import eu.kanade.presentation.theme.colorscheme.BaseColorScheme
import eu.kanade.presentation.theme.colorscheme.CloudflareColorScheme
import eu.kanade.presentation.theme.colorscheme.CottoncandyColorScheme
import eu.kanade.presentation.theme.colorscheme.DoomColorScheme
import eu.kanade.presentation.theme.colorscheme.GreenAppleColorScheme
import eu.kanade.presentation.theme.colorscheme.LavenderColorScheme
import eu.kanade.presentation.theme.colorscheme.MatrixColorScheme
import eu.kanade.presentation.theme.colorscheme.MidnightDuskColorScheme
import eu.kanade.presentation.theme.colorscheme.MochaColorScheme
import eu.kanade.presentation.theme.colorscheme.MonetColorScheme
import eu.kanade.presentation.theme.colorscheme.MonochromeColorScheme
import eu.kanade.presentation.theme.colorscheme.NordColorScheme
import eu.kanade.presentation.theme.colorscheme.SapphireColorScheme
import eu.kanade.presentation.theme.colorscheme.StrawberryColorScheme
import eu.kanade.presentation.theme.colorscheme.TachiyomiColorScheme
import eu.kanade.presentation.theme.colorscheme.TakoColorScheme
import eu.kanade.presentation.theme.colorscheme.TealTurqoiseColorScheme
import eu.kanade.presentation.theme.colorscheme.TidalWaveColorScheme
import eu.kanade.presentation.theme.colorscheme.VerseColorScheme
import eu.kanade.presentation.theme.colorscheme.YinYangColorScheme
import eu.kanade.presentation.theme.colorscheme.YotsubaColorScheme
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

@Composable
fun TachiyomiTheme(
    appTheme: AppTheme? = null,
    amoled: Boolean? = null,
    content: @Composable () -> Unit,
) {
    val uiPreferences = Injekt.get<UiPreferences>()
    BaseTachiyomiTheme(
        appTheme = appTheme ?: uiPreferences.appTheme().get(),
        isAmoled = amoled ?: uiPreferences.themeDarkAmoled().get(),
        content = content,
    )
}

@Composable
fun TachiyomiPreviewTheme(
    appTheme: AppTheme = AppTheme.DEFAULT,
    isAmoled: Boolean = false,
    content: @Composable () -> Unit,
) = BaseTachiyomiTheme(appTheme, isAmoled, content)

@Composable
private fun BaseTachiyomiTheme(
    appTheme: AppTheme,
    isAmoled: Boolean,
    content: @Composable () -> Unit,
) {
    // Equipped System theme recolors the whole app: accents, surfaces
    // and background follow the collectible the user equipped.
    val context = LocalContext.current
    SystemEquippedStore.load(context)
    val equipped by SystemEquippedStore.state.collectAsState()
    val palette = SystemThemePalette.of(equipped.theme)
    val baseScheme = getThemeColorScheme(appTheme, isAmoled)
    val scheme =
        if (equipped.theme == "theme_verse_gold") {
            baseScheme
        } else {
            baseScheme.copy(
                primary = palette.primary,
                onPrimary = Color.Black,
                secondary = palette.secondary,
                tertiary = palette.primary,
                background = palette.background,
                surface = palette.background,
                surfaceVariant = palette.secondary.copy(alpha = 0.35f),
                surfaceContainer = palette.background,
                surfaceContainerHigh = palette.secondary.copy(alpha = 0.45f),
                surfaceContainerHighest = palette.secondary.copy(alpha = 0.55f),
                outline = palette.primary.copy(alpha = 0.6f),
                surfaceTint = palette.primary,
            )
        }
    MaterialTheme(
        colorScheme = scheme,
        // Verse type scale and shapes always apply, so the design
        // system holds even if a legacy palette is somehow active.
        typography = VerseTypography,
        shapes = VerseShapes,
    ) {
        // Compose 1.13 plays interaction click sounds by default;
        // Verse has always been silent, so keep it that way.
        SoundEffectOnInteraction(enabled = false) {
            content()
        }
    }
}

@Composable
@ReadOnlyComposable
private fun getThemeColorScheme(
    appTheme: AppTheme,
    isAmoled: Boolean,
): ColorScheme {
    val uiPreferences = Injekt.get<UiPreferences>()
    val colorScheme =
        if (appTheme == AppTheme.MONET) {
            MonetColorScheme(LocalContext.current)
        } else {
            colorSchemes.getOrDefault(appTheme, TachiyomiColorScheme)
        }
    val scheme =
        colorScheme.getColorScheme(
            isSystemInDarkTheme(),
            isAmoled,
        )
    // Legacy palettes stay available under Advanced, but their
    // tonal-elevation tint must never wash gold over Verse surfaces:
    // non-Verse schemes tint with their own surface color.
    return if (appTheme == AppTheme.VERSE) {
        scheme
    } else {
        scheme.copy(surfaceTint = scheme.surface)
    }
}

private const val RIPPLE_DRAGGED_ALPHA = .1f
private const val RIPPLE_FOCUSED_ALPHA = .1f
private const val RIPPLE_HOVERED_ALPHA = .1f
private const val RIPPLE_PRESSED_ALPHA = .1f

val playerRippleConfiguration
    @Composable get() =
        RippleConfiguration(
            color = if (isSystemInDarkTheme()) Color.White else Color.Black,
            rippleAlpha =
            RippleAlpha(
                draggedAlpha = RIPPLE_DRAGGED_ALPHA,
                focusedAlpha = RIPPLE_FOCUSED_ALPHA,
                hoveredAlpha = RIPPLE_HOVERED_ALPHA,
                pressedAlpha = RIPPLE_PRESSED_ALPHA,
            ),
        )

private val colorSchemes: Map<AppTheme, BaseColorScheme> =
    mapOf(
        AppTheme.VERSE to VerseColorScheme,
        AppTheme.DEFAULT to TachiyomiColorScheme,
        AppTheme.CLOUDFLARE to CloudflareColorScheme,
        AppTheme.COTTONCANDY to CottoncandyColorScheme,
        AppTheme.DOOM to DoomColorScheme,
        AppTheme.GREEN_APPLE to GreenAppleColorScheme,
        AppTheme.LAVENDER to LavenderColorScheme,
        AppTheme.MATRIX to MatrixColorScheme,
        AppTheme.MIDNIGHT_DUSK to MidnightDuskColorScheme,
        AppTheme.MONOCHROME to MonochromeColorScheme,
        AppTheme.MOCHA to MochaColorScheme,
        AppTheme.SAPPHIRE to SapphireColorScheme,
        AppTheme.NORD to NordColorScheme,
        AppTheme.STRAWBERRY_DAIQUIRI to StrawberryColorScheme,
        AppTheme.TAKO to TakoColorScheme,
        AppTheme.TEALTURQUOISE to TealTurqoiseColorScheme,
        AppTheme.TIDAL_WAVE to TidalWaveColorScheme,
        AppTheme.YINYANG to YinYangColorScheme,
        AppTheme.YOTSUBA to YotsubaColorScheme,
    )
