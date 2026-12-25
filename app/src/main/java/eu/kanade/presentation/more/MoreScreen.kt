package eu.kanade.presentation.more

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
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.outlined.GetApp
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Tune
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
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.theme.VerseRadius
import eu.kanade.presentation.theme.VerseSpacing
import tachiyomi.i18n.MR
import tachiyomi.i18n.label_settings
import tachiyomi.i18n.pref_app_language
import tachiyomi.i18n.pref_category_about
import tachiyomi.i18n.pref_category_downloads
import tachiyomi.i18n.pref_category_theme
import tachiyomi.i18n.pref_manga_content_tier
import tachiyomi.i18n.verse_onboard_replay
import tachiyomi.i18n.verse_party_entry_subtitle
import tachiyomi.i18n.verse_party_title
import tachiyomi.i18n.verse_profile_advanced
import tachiyomi.i18n.verse_profile_advanced_subtitle
import tachiyomi.i18n.verse_profile_backup_storage
import tachiyomi.i18n.verse_profile_downloads_subtitle
import tachiyomi.i18n.verse_profile_group_data
import tachiyomi.i18n.verse_profile_group_help
import tachiyomi.i18n.verse_profile_group_your_app
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource

/**
 * Verse settings, pruned to what people genuinely change: language,
 * theme, content level, account, downloads and backup, help and about.
 * Everything else has a sensible automatic default and lives behind the
 * single Advanced entry. Settings never gates content; it is reached
 * from Profile when the user wants it, not before.
 */
@Composable
fun MoreScreen(
    languageLabel: String,
    contentTierLabel: String,
    themeLabel: String,
    onClickLanguage: () -> Unit,
    onClickTheme: () -> Unit,
    onClickContentTier: () -> Unit,
    onClickDownloads: () -> Unit,
    onClickBackup: () -> Unit,
    onClickReplayTour: () -> Unit,
    onClickParty: () -> Unit = {},
    onClickAbout: () -> Unit,
    onClickAdvanced: () -> Unit,
    showBackButton: Boolean = false,
    onBack: () -> Unit = {},
) {
    Scaffold(
        topBar = { scrollBehavior ->
            AppBar(
                title = stringResource(MR.strings.label_settings),
                navigateUp = if (showBackButton) onBack else null,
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
                    SettingsGroupHeader(
                        text = stringResource(MR.strings.verse_profile_group_your_app),
                    )
                    Spacer(modifier = Modifier.height(VerseSpacing.sm))
                    SettingsGroupCard {
                        SettingsEntryRow(
                            icon = Icons.Outlined.Language,
                            label = stringResource(MR.strings.pref_app_language),
                            subtitle = languageLabel,
                            onClick = onClickLanguage,
                        )
                        SettingsEntryRow(
                            icon = Icons.Outlined.Palette,
                            label = stringResource(MR.strings.pref_category_theme),
                            subtitle = themeLabel,
                            onClick = onClickTheme,
                        )
                        SettingsEntryRow(
                            icon = Icons.Outlined.Shield,
                            label = stringResource(MR.strings.pref_manga_content_tier),
                            subtitle = contentTierLabel,
                            onClick = onClickContentTier,
                            showDivider = false,
                        )
                    }
                }
            }

            item {
                Column {
                    SettingsGroupHeader(
                        text = stringResource(MR.strings.verse_profile_group_data),
                    )
                    Spacer(modifier = Modifier.height(VerseSpacing.sm))
                    SettingsGroupCard {
                        SettingsEntryRow(
                            icon = Icons.Outlined.GetApp,
                            label = stringResource(MR.strings.pref_category_downloads),
                            subtitle = stringResource(
                                MR.strings.verse_profile_downloads_subtitle,
                            ),
                            onClick = onClickDownloads,
                        )
                        SettingsEntryRow(
                            icon = Icons.Outlined.Storage,
                            label = stringResource(MR.strings.verse_profile_backup_storage),
                            onClick = onClickBackup,
                            showDivider = false,
                        )
                    }
                }
            }

            item {
                Column {
                    SettingsGroupHeader(
                        text = stringResource(MR.strings.verse_profile_group_help),
                    )
                    Spacer(modifier = Modifier.height(VerseSpacing.sm))
                    SettingsGroupCard {
                        SettingsEntryRow(
                            icon = Icons.Filled.Groups,
                            label = stringResource(MR.strings.verse_party_title),
                            subtitle = stringResource(
                                MR.strings.verse_party_entry_subtitle,
                            ),
                            onClick = onClickParty,
                        )
                        SettingsEntryRow(
                            icon = Icons.Outlined.PlayCircleOutline,
                            label = stringResource(MR.strings.verse_onboard_replay),
                            onClick = onClickReplayTour,
                        )
                        SettingsEntryRow(
                            icon = Icons.Outlined.Info,
                            label = stringResource(MR.strings.pref_category_about),
                            onClick = onClickAbout,
                            showDivider = false,
                        )
                    }
                }
            }

            item {
                SettingsGroupCard {
                    SettingsEntryRow(
                        icon = Icons.Outlined.Tune,
                        label = stringResource(MR.strings.verse_profile_advanced),
                        subtitle = stringResource(MR.strings.verse_profile_advanced_subtitle),
                        onClick = onClickAdvanced,
                        showDivider = false,
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(VerseSpacing.lg)) }
        }
    }
}

@Composable
private fun SettingsGroupHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleLarge,
    )
}

@Composable
private fun SettingsGroupCard(
    content: @Composable () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(VerseRadius.card),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column { content() }
    }
}

@Composable
private fun SettingsEntryRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    subtitle: String? = null,
    showDivider: Boolean = true,
) {
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .semantics(mergeDescendants = true) {
                    contentDescription = if (subtitle != null) "$label. $subtitle" else label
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
            // (several locales overflowed one line at 320dp even
            // at fontScale 1.0). The row sits in a LazyColumn
            // item with only a height floor, so it grows.
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyLarge,
                )
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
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
