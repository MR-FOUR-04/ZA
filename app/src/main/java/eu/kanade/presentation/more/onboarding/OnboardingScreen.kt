package eu.kanade.presentation.more.onboarding

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import eu.kanade.tachiyomi.R
import tachiyomi.i18n.MR
import tachiyomi.i18n.onboarding_action_finish
import tachiyomi.i18n.verse_guide_subtitle
import tachiyomi.i18n.verse_guide_title
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource

/**
 * Optional guide reachable from Settings only. First launch never
 * shows this screen and nothing here asks for setup decisions or
 * permissions: every default (storage, reader, player,
 * notifications, update checks) applies automatically, and
 * permissions are requested contextually by the feature that needs
 * them. Restore-backup also lives in Settings > Data and storage.
 */
@Composable
fun OnboardingScreen(
    onComplete: () -> Unit,
    onRestoreBackup: () -> Unit,
) {
    val guidesStep = remember { GuidesStep(onRestoreBackup = onRestoreBackup) }

    Scaffold(
        bottomBar = {
            // The Scaffold pins the bar to the physical bottom
            // and expects it to inset itself, or Finish sits
            // under the system nav bar on 3-button devices.
            Surface(tonalElevation = 3.dp) {
                Button(
                    onClick = onComplete,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.navigationBars)
                        .padding(
                            horizontal = MaterialTheme.padding.medium,
                            vertical = MaterialTheme.padding.mediumSmall,
                        )
                        .height(52.dp),
                ) {
                    Text(
                        text = stringResource(MR.strings.onboarding_action_finish),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }
        },
    ) { paddingValues ->
        // Scrollable: at font scale 2.0 or short landscape
        // heights the header plus guide panel outgrow the
        // viewport, and a fixed column clipped the
        // Restore-backup action off-screen with no way to
        // reach it.
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = MaterialTheme.padding.medium),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
        ) {
            Image(
                painter = painterResource(R.drawable.ic_verse_launcher_foreground),
                contentDescription = null,
                modifier = Modifier
                    .padding(top = MaterialTheme.padding.large)
                    .size(72.dp)
                    .clip(RoundedCornerShape(16.dp)),
            )
            Text(
                text = stringResource(MR.strings.verse_guide_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            Text(
                text = stringResource(MR.strings.verse_guide_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            // Width only: inside the scrollable column the
            // panel wraps the guide content and the page
            // scrolls to it, instead of the panel claiming
            // the viewport height and clipping its tail.
            Box(
                modifier = Modifier
                    .padding(vertical = MaterialTheme.padding.small)
                    .clip(RoundedCornerShape(16.dp))
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            ) {
                guidesStep.Content()
            }
        }
    }
}
