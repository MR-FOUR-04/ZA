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
import androidx.compose.material.icons.automirrored.outlined.ChromeReaderMode
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.VideoSettings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.more.settings.screen.SettingsAdvancedScreen
import eu.kanade.presentation.more.settings.screen.SettingsAppearanceScreen
import eu.kanade.presentation.more.settings.screen.SettingsBrowseScreen
import eu.kanade.presentation.more.settings.screen.SettingsDataScreen
import eu.kanade.presentation.more.settings.screen.SettingsDownloadScreen
import eu.kanade.presentation.more.settings.screen.SettingsLibraryScreen
import eu.kanade.presentation.more.settings.screen.SettingsReaderScreen
import eu.kanade.presentation.more.settings.screen.SettingsSecurityScreen
import eu.kanade.presentation.more.settings.screen.SettingsTrackingScreen
import eu.kanade.presentation.theme.VerseRadius
import eu.kanade.presentation.theme.VerseSpacing
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.ui.setting.PlayerSettingsScreen
import tachiyomi.i18n.MR
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.i18n.aniyomi.label_player
import tachiyomi.i18n.browse
import tachiyomi.i18n.label_data_storage
import tachiyomi.i18n.pref_category_advanced
import tachiyomi.i18n.pref_category_appearance
import tachiyomi.i18n.pref_category_downloads
import tachiyomi.i18n.pref_category_library
import tachiyomi.i18n.pref_category_reader
import tachiyomi.i18n.pref_category_security
import tachiyomi.i18n.pref_category_tracking
import tachiyomi.i18n.verse_advanced_advanced_subtitle
import tachiyomi.i18n.verse_advanced_appearance_subtitle
import tachiyomi.i18n.verse_advanced_browse_subtitle
import tachiyomi.i18n.verse_advanced_data_subtitle
import tachiyomi.i18n.verse_advanced_downloads_subtitle
import tachiyomi.i18n.verse_advanced_library_subtitle
import tachiyomi.i18n.verse_advanced_player_subtitle
import tachiyomi.i18n.verse_advanced_reader_subtitle
import tachiyomi.i18n.verse_advanced_security_subtitle
import tachiyomi.i18n.verse_advanced_tracking_subtitle
import tachiyomi.i18n.verse_profile_advanced_title
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource

/**
 * The single Advanced entry behind the pruned settings hub. The hub
 * covers language, theme, content level, downloads and backup in
 * plain words; the technical groups live here, including the full
 * legacy appearance and download screens. Everything here already
 * has a sensible automatic default; this screen exists for people
 * who go looking for it.
 */
class AdvancedSettingsScreen : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = stringResource(MR.strings.verse_profile_advanced_title),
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
                    Surface(
                        shape = RoundedCornerShape(VerseRadius.card),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column {
                            AdvancedEntryRow(
                                icon = Icons.Outlined.Palette,
                                label = stringResource(MR.strings.pref_category_appearance),
                                subtitle = stringResource(
                                    MR.strings.verse_advanced_appearance_subtitle,
                                ),
                                onClick = { navigator.push(SettingsAppearanceScreen) },
                            )
                            AdvancedEntryRow(
                                icon = Icons.Outlined.Download,
                                label = stringResource(MR.strings.pref_category_downloads),
                                subtitle = stringResource(
                                    MR.strings.verse_advanced_downloads_subtitle,
                                ),
                                onClick = { navigator.push(SettingsDownloadScreen) },
                            )
                            AdvancedEntryRow(
                                icon = Icons.Outlined.CollectionsBookmark,
                                label = stringResource(MR.strings.pref_category_library),
                                subtitle = stringResource(
                                    MR.strings.verse_advanced_library_subtitle,
                                ),
                                onClick = { navigator.push(SettingsLibraryScreen) },
                            )
                            AdvancedEntryRow(
                                icon = Icons.AutoMirrored.Outlined.ChromeReaderMode,
                                label = stringResource(MR.strings.pref_category_reader),
                                subtitle = stringResource(
                                    MR.strings.verse_advanced_reader_subtitle,
                                ),
                                onClick = { navigator.push(SettingsReaderScreen) },
                            )
                            AdvancedEntryRow(
                                icon = Icons.Outlined.VideoSettings,
                                label = stringResource(AYMR.strings.label_player),
                                subtitle = stringResource(
                                    MR.strings.verse_advanced_player_subtitle,
                                ),
                                onClick = {
                                    navigator.push(PlayerSettingsScreen(mainSettings = true))
                                },
                            )
                            AdvancedEntryRow(
                                icon = Icons.Outlined.Sync,
                                label = stringResource(MR.strings.pref_category_tracking),
                                subtitle = stringResource(
                                    MR.strings.verse_advanced_tracking_subtitle,
                                ),
                                onClick = { navigator.push(SettingsTrackingScreen) },
                            )
                            AdvancedEntryRow(
                                icon = Icons.Outlined.Explore,
                                label = stringResource(MR.strings.browse),
                                subtitle = stringResource(
                                    MR.strings.verse_advanced_browse_subtitle,
                                ),
                                onClick = { navigator.push(SettingsBrowseScreen) },
                            )
                            AdvancedEntryRow(
                                icon = Icons.Outlined.Security,
                                label = stringResource(MR.strings.pref_category_security),
                                subtitle = stringResource(
                                    MR.strings.verse_advanced_security_subtitle,
                                ),
                                onClick = { navigator.push(SettingsSecurityScreen) },
                            )
                            AdvancedEntryRow(
                                icon = Icons.Outlined.Storage,
                                label = stringResource(MR.strings.label_data_storage),
                                subtitle = stringResource(
                                    MR.strings.verse_advanced_data_subtitle,
                                ),
                                onClick = { navigator.push(SettingsDataScreen) },
                            )
                            AdvancedEntryRow(
                                icon = Icons.Outlined.Code,
                                label = stringResource(MR.strings.pref_category_advanced),
                                subtitle = stringResource(
                                    MR.strings.verse_advanced_advanced_subtitle,
                                ),
                                onClick = { navigator.push(SettingsAdvancedScreen) },
                                showDivider = false,
                            )
                        }
                    }
                }
                item { Spacer(modifier = Modifier.height(VerseSpacing.lg)) }
            }
        }
    }
}

@Composable
private fun AdvancedEntryRow(
    icon: ImageVector,
    label: String,
    subtitle: String,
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
                    role = Role.Button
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
            // content and must never lose glyphs to an ellipsis
            // (several locales overflowed the caps at 320dp even
            // at fontScale 1.0). The row sits in a LazyColumn
            // item with only a height floor, so it grows.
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
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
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
