package eu.kanade.tachiyomi.ui.system

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import tachiyomi.i18n.MR
import tachiyomi.i18n.verse_system_consent_agree
import tachiyomi.i18n.verse_system_consent_body
import tachiyomi.i18n.verse_system_consent_cancel
import tachiyomi.i18n.verse_system_consent_disagree
import tachiyomi.i18n.verse_system_consent_title
import tachiyomi.presentation.core.i18n.stringResource

/**
 * Our own simple, localized explanation shown BEFORE the ad SDK is
 * initialized. The SDK consent box wording is fixed by Start.io and
 * cannot be edited, so this sheet explains it calmly first, in the
 * app language, only when the user chooses to watch. Reward is never
 * conditioned on Agree: both choices proceed to the video.
 * onChoice: true = advanced data, false = no advanced data,
 * null = not now (no SDK init at all).
 */
@Composable
fun SystemAdConsentSheet(onChoice: (Boolean?) -> Unit) {
    val context = LocalContext.current
    Dialog(onDismissRequest = { onChoice(null) }) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(SystemVisuals.panel)
                .border(1.dp, SystemVisuals.gold.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
                .padding(20.dp),
        ) {
            Text(
                stringResource(MR.strings.verse_system_consent_title),
                color = SystemVisuals.goldBright,
                fontWeight = FontWeight.Black,
                fontSize = 18.sp,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                stringResource(MR.strings.verse_system_consent_body),
                color = SystemVisuals.textSecondary,
                fontSize = 14.sp,
                lineHeight = 20.sp,
            )
            Spacer(Modifier.height(18.dp))
            Button(
                onClick = {
                    StartIoRewarded.saveConsentChoice(context, true)
                    onChoice(true)
                },
                modifier = Modifier.fillMaxWidth().height(50.dp),
                colors = ButtonDefaults.buttonColors(containerColor = SystemVisuals.gold),
            ) {
                Text(
                    stringResource(MR.strings.verse_system_consent_agree),
                    color = Color.Black,
                    fontWeight = FontWeight.Bold,
                )
            }
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = {
                    StartIoRewarded.saveConsentChoice(context, false)
                    onChoice(false)
                },
                modifier = Modifier.fillMaxWidth().height(50.dp),
            ) {
                Text(
                    stringResource(MR.strings.verse_system_consent_disagree),
                    color = SystemVisuals.goldBright,
                    fontWeight = FontWeight.Bold,
                )
            }
            TextButton(
                onClick = { onChoice(null) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    stringResource(MR.strings.verse_system_consent_cancel),
                    color = SystemVisuals.textSecondary,
                )
            }
        }
    }
}
