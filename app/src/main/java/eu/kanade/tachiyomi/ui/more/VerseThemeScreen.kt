package eu.kanade.tachiyomi.ui.more

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.BrightnessAuto
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.domain.ui.model.AppTheme
import eu.kanade.domain.ui.model.ThemeMode
import eu.kanade.domain.ui.model.setAppCompatDelegateThemeMode
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.theme.VerseRadius
import eu.kanade.presentation.theme.VerseSpacing
import eu.kanade.presentation.theme.verseGoldTextColor
import eu.kanade.presentation.util.Screen
import tachiyomi.i18n.MR
import tachiyomi.i18n.pref_category_theme
import tachiyomi.i18n.theme_dark
import tachiyomi.i18n.theme_light
import tachiyomi.i18n.theme_system
import tachiyomi.i18n.verse_theme_colors_off
import tachiyomi.i18n.verse_theme_colors_on
import tachiyomi.i18n.verse_theme_dark_subtitle
import tachiyomi.i18n.verse_theme_light_subtitle
import tachiyomi.i18n.verse_theme_sentence
import tachiyomi.i18n.verse_theme_system_subtitle
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.collectAsState
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * Verse theme, in plain words: Light, Dark, or follow the phone.
 * The Verse colors always apply; the old theme zoo, pure-black toggle
 * and display decisions live under Advanced for people who go looking.
 * Picking a row applies it at once and stays on this screen.
 */
class VerseThemeScreen : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val uiPreferences = remember { Injekt.get<UiPreferences>() }
        val themeMode by uiPreferences.themeMode().collectAsState()
        val appTheme by uiPreferences.appTheme().collectAsState()
        val amoled by uiPreferences.themeDarkAmoled().collectAsState()
        val verseColorsActive = appTheme == AppTheme.VERSE && !amoled

        val applyMode: (ThemeMode) -> Unit = { mode ->
            // Re-tapping the row that is already fully active changes
            // nothing; it must not silently reset anything.
            if (mode != themeMode || !verseColorsActive) {
                uiPreferences.themeMode().set(mode)
                setAppCompatDelegateThemeMode(mode)
                // Picking a mode here means the Verse look, as the
                // status line below says; other color schemes stay
                // an Advanced choice.
                uiPreferences.appTheme().set(AppTheme.VERSE)
                uiPreferences.themeDarkAmoled().set(false)
            }
        }

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = stringResource(MR.strings.pref_category_theme),
                    navigateUp = navigator::pop,
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { contentPadding ->
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(contentPadding)
                    .padding(horizontal = VerseSpacing.screen),
                verticalArrangement = Arrangement.spacedBy(VerseSpacing.sectionGap),
            ) {
                item { Spacer(modifier = Modifier.height(VerseSpacing.xs)) }
                item {
                    Column {
                        Text(
                            text = stringResource(MR.strings.verse_theme_sentence),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(VerseSpacing.sm))
                        Text(
                            text = stringResource(
                                if (verseColorsActive) {
                                    MR.strings.verse_theme_colors_on
                                } else {
                                    MR.strings.verse_theme_colors_off
                                },
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(VerseSpacing.md))
                        Surface(
                            shape = RoundedCornerShape(VerseRadius.card),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column {
                                ThemeModeRow(
                                    icon = Icons.Outlined.BrightnessAuto,
                                    label = stringResource(MR.strings.theme_system),
                                    subtitle = stringResource(
                                        MR.strings.verse_theme_system_subtitle,
                                    ),
                                    selected = themeMode == ThemeMode.SYSTEM,
                                    onClick = { applyMode(ThemeMode.SYSTEM) },
                                )
                                ThemeModeRow(
                                    icon = Icons.Outlined.LightMode,
                                    label = stringResource(MR.strings.theme_light),
                                    subtitle = stringResource(
                                        MR.strings.verse_theme_light_subtitle,
                                    ),
                                    selected = themeMode == ThemeMode.LIGHT,
                                    onClick = { applyMode(ThemeMode.LIGHT) },
                                )
                                ThemeModeRow(
                                    icon = Icons.Outlined.DarkMode,
                                    label = stringResource(MR.strings.theme_dark),
                                    subtitle = stringResource(
                                        MR.strings.verse_theme_dark_subtitle,
                                    ),
                                    selected = themeMode == ThemeMode.DARK,
                                    onClick = { applyMode(ThemeMode.DARK) },
                                    showDivider = false,
                                )
                            }
                        }
                    }
                }
                item { Spacer(modifier = Modifier.height(VerseSpacing.lg)) }
            }
        }
    }
}

@Composable
private fun ThemeModeRow(
    icon: ImageVector,
    label: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
    showDivider: Boolean = true,
) {
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .semantics(mergeDescendants = true) {
                    contentDescription = "$label. $subtitle"
                    role = Role.RadioButton
                    this.selected = selected
                }
                .clickable(onClick = onClick)
                .padding(horizontal = VerseSpacing.lg, vertical = VerseSpacing.md),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(modifier = Modifier.size(VerseSpacing.md))
            // No line caps: the label and subtitle are real
            // content and must never lose glyphs to a cap. The
            // row sits in a LazyColumn item with only a height
            // floor, so it grows.
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (selected) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = null,
                    tint = verseGoldTextColor(),
                    modifier = Modifier.size(24.dp),
                )
            }
        }
        if (showDivider) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = VerseSpacing.lg + 40.dp + VerseSpacing.md,
                        end = VerseSpacing.lg,
                    )
                    .height(1.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant),
            )
        }
    }
}
