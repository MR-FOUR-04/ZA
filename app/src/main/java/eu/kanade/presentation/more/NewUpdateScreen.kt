package eu.kanade.presentation.more

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import com.halilibo.richtext.markdown.Markdown
import com.halilibo.richtext.ui.RichTextStyle
import com.halilibo.richtext.ui.material3.RichText
import com.halilibo.richtext.ui.string.RichTextStringStyle
import eu.kanade.presentation.theme.TachiyomiPreviewTheme
import eu.kanade.presentation.theme.verseGoldTextColor
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_not_now
import tachiyomi.i18n.update_check_confirm
import tachiyomi.i18n.update_check_notification_update_available
import tachiyomi.i18n.verse_update_in_app_body
import tachiyomi.i18n.verse_update_open_settings
import tachiyomi.i18n.verse_update_open_website
import tachiyomi.i18n.verse_update_safety_body
import tachiyomi.i18n.verse_update_safety_title
import tachiyomi.i18n.verse_update_scan_caption
import tachiyomi.i18n.verse_update_step_allow
import tachiyomi.i18n.verse_update_tab_in_app
import tachiyomi.i18n.verse_update_tab_website
import tachiyomi.i18n.verse_update_unknown_body
import tachiyomi.i18n.verse_update_unknown_title
import tachiyomi.i18n.verse_update_website_body
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.InfoScreen

/**
 * Update screen with two clear paths:
 *  - In-app update (recommended): download + safety-code check here.
 *  - From website: download the APK from asgardverse.com.
 *
 * Both paths explain Android's "Install unknown apps" prompt in
 * plain words and show the phone security scan of the Verse APK,
 * so the system warning never looks like a danger sign.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewUpdateScreen(
    versionName: String,
    changelogInfo: String,
    onOpenInBrowser: () -> Unit,
    onRejectUpdate: () -> Unit,
    onAcceptUpdate: () -> Unit,
    canInstall: Boolean = true,
    onOpenInstallSettings: () -> Unit = {},
) {
    // 0 = in-app, 1 = website
    var tab by rememberSaveable { mutableIntStateOf(0) }

    InfoScreen(
        icon = Icons.Outlined.NewReleases,
        headingText = stringResource(MR.strings.update_check_notification_update_available),
        subtitleText = versionName,
        acceptText = if (tab == 0) {
            stringResource(MR.strings.update_check_confirm)
        } else {
            stringResource(MR.strings.verse_update_open_website)
        },
        onAcceptClick = if (tab == 0) onAcceptUpdate else onOpenInBrowser,
        rejectText = stringResource(MR.strings.action_not_now),
        onRejectClick = onRejectUpdate,
    ) {
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = MaterialTheme.padding.small),
        ) {
            SegmentedButton(
                selected = tab == 0,
                onClick = { tab = 0 },
                shape = SegmentedButtonDefaults.itemShape(0, 2),
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(text = stringResource(MR.strings.verse_update_tab_in_app))
            }
            SegmentedButton(
                selected = tab == 1,
                onClick = { tab = 1 },
                shape = SegmentedButtonDefaults.itemShape(1, 2),
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(text = stringResource(MR.strings.verse_update_tab_website))
            }
        }

        Text(
            text = stringResource(
                if (tab == 0) {
                    MR.strings.verse_update_in_app_body
                } else {
                    MR.strings.verse_update_website_body
                },
            ),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(top = MaterialTheme.padding.medium),
        )

        // Android install-permission explainer. Always shown on the
        // website path (the browser needs the grant there); on the
        // in-app path only while Verse itself lacks the grant.
        if (tab == 1 || !canInstall) {
            UpdateInfoCard(
                title = stringResource(MR.strings.verse_update_unknown_title),
                body = stringResource(MR.strings.verse_update_unknown_body) +
                    "\n\n" + stringResource(MR.strings.verse_update_step_allow),
            ) {
                if (!canInstall) {
                    OutlinedButton(
                        onClick = onOpenInstallSettings,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = MaterialTheme.padding.small),
                    ) {
                        Text(text = stringResource(MR.strings.verse_update_open_settings))
                    }
                }
            }
        }

        UpdateInfoCard(
            title = stringResource(MR.strings.verse_update_safety_title),
            body = stringResource(MR.strings.verse_update_safety_body),
            showShield = true,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = MaterialTheme.padding.small),
                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
            ) {
                Image(
                    bitmap = rememberProofBitmap(SecurityProofImages.SCAN_JPEG_BASE64),
                    contentDescription = stringResource(MR.strings.verse_update_scan_caption),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .weight(1f)
                        .height(240.dp)
                        .clip(RoundedCornerShape(12.dp)),
                )
                Image(
                    bitmap = rememberProofBitmap(SecurityProofImages.PASSED_JPEG_BASE64),
                    contentDescription = stringResource(MR.strings.verse_update_scan_caption),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .weight(1f)
                        .height(240.dp)
                        .clip(RoundedCornerShape(12.dp)),
                )
            }
            Text(
                text = stringResource(MR.strings.verse_update_scan_caption),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = MaterialTheme.padding.extraSmall),
            )
        }

        if (changelogInfo.isNotBlank()) {
            RichText(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = MaterialTheme.padding.large),
                style = RichTextStyle(
                    stringStyle = RichTextStringStyle(
                        linkStyle = SpanStyle(color = verseGoldTextColor()),
                    ),
                ),
            ) {
                Markdown(content = changelogInfo)
            }
        } else {
            Spacer(modifier = Modifier.height(MaterialTheme.padding.large))
        }
    }
}

@Composable
private fun UpdateInfoCard(
    title: String,
    body: String,
    showShield: Boolean = false,
    content: @Composable () -> Unit = {},
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = MaterialTheme.padding.medium),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(modifier = Modifier.padding(MaterialTheme.padding.medium)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (showShield) {
                    Icon(
                        imageVector = Icons.Outlined.Shield,
                        contentDescription = null,
                        tint = verseGoldTextColor(),
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(modifier = Modifier.width(MaterialTheme.padding.small))
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = MaterialTheme.padding.extraSmall),
            )
            content()
        }
    }
}

@PreviewLightDark
@Composable
private fun NewUpdateScreenPreview() {
    TachiyomiPreviewTheme {
        NewUpdateScreen(
            versionName = "v0.99.9",
            changelogInfo = """
                ## Yay
                Foobar
            """.trimIndent(),
            onOpenInBrowser = {},
            onRejectUpdate = {},
            onAcceptUpdate = {},
            canInstall = false,
        )
    }
}

@Composable
private fun rememberProofBitmap(base64: String) = remember(base64) {
    val bytes = Base64.decode(base64, Base64.DEFAULT)
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size).asImageBitmap()
}
