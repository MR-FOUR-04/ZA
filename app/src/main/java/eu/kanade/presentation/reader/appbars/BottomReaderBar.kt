package eu.kanade.presentation.reader.appbars

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.ui.reader.setting.ReaderOrientation
import eu.kanade.tachiyomi.ui.reader.setting.ReadingMode
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_settings
import tachiyomi.i18n.pref_crop_borders
import tachiyomi.i18n.rotation_type
import tachiyomi.i18n.verse_enhance_action
import tachiyomi.i18n.verse_panel_comments
import tachiyomi.i18n.verse_translate_action
import tachiyomi.i18n.viewer
import tachiyomi.presentation.core.i18n.stringResource

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BottomReaderBar(
    backgroundColor: Color,
    readingMode: ReadingMode,
    onClickReadingMode: () -> Unit,
    orientation: ReaderOrientation,
    onClickOrientation: () -> Unit,
    cropEnabled: Boolean,
    onClickCropBorder: () -> Unit,
    translateEnabled: Boolean,
    onClickTranslate: () -> Unit,
    onLongClickTranslate: () -> Unit,
    onClickSettings: () -> Unit,
    commentsCount: Int? = null,
    onClickComments: () -> Unit = {},
    enhanceEnabled: Boolean = false,
    onClickEnhance: () -> Unit = {},
    onLongClickEnhance: () -> Unit = {},
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(backgroundColor)
            .padding(8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClickReadingMode) {
            Icon(
                painter = painterResource(readingMode.iconRes),
                contentDescription = stringResource(MR.strings.viewer),
            )
        }

        IconButton(onClick = onClickOrientation) {
            Icon(
                imageVector = orientation.icon,
                contentDescription = stringResource(MR.strings.rotation_type),
            )
        }

        IconButton(onClick = onClickCropBorder) {
            Icon(
                painter = painterResource(if (cropEnabled) R.drawable.ic_crop_24dp else R.drawable.ic_crop_off_24dp),
                contentDescription = stringResource(MR.strings.pref_crop_borders),
            )
        }

        // Tap toggles chapter translation; long-press picks the language.
        Column(
            modifier = Modifier
                .combinedClickable(
                    role = Role.Button,
                    onClick = onClickTranslate,
                    onLongClick = onLongClickTranslate,
                )
                .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = Icons.Outlined.Translate,
                contentDescription = stringResource(MR.strings.verse_translate_action),
                tint = if (translateEnabled) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(24.dp),
            )
            Text(
                text = stringResource(MR.strings.verse_translate_action),
                fontSize = 10.sp,
                color = if (translateEnabled) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }

        // Tap opens the Enhance sheet (enhance / colorize / upscale);
        // long-press quick-toggles the last used mode.
        Column(
            modifier = Modifier
                .combinedClickable(
                    role = Role.Button,
                    onClick = onClickEnhance,
                    onLongClick = onLongClickEnhance,
                )
                .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = Icons.Outlined.Palette,
                contentDescription = stringResource(MR.strings.verse_enhance_action),
                tint = if (enhanceEnabled) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(24.dp),
            )
            Text(
                text = stringResource(MR.strings.verse_enhance_action),
                fontSize = 10.sp,
                color = if (enhanceEnabled) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }

        // Panel comments for the current page; badge is the page
        // comment count when the summary has loaded.
        Column(
            modifier = Modifier
                .combinedClickable(
                    role = Role.Button,
                    onClick = onClickComments,
                )
                .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            BadgedBox(
                badge = {
                    if (commentsCount != null && commentsCount > 0) {
                        Badge { Text(commentsCount.toString()) }
                    }
                },
            ) {
                Icon(
                    imageVector = Icons.Outlined.ChatBubbleOutline,
                    contentDescription = stringResource(MR.strings.verse_panel_comments),
                    modifier = Modifier.size(24.dp),
                )
            }
            Text(
                text = stringResource(MR.strings.verse_panel_comments),
                fontSize = 10.sp,
            )
        }

        IconButton(onClick = onClickSettings) {
            Icon(
                imageVector = Icons.Outlined.Settings,
                contentDescription = stringResource(MR.strings.action_settings),
            )
        }
    }
}
