package tachiyomi.presentation.core.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import tachiyomi.i18n.MR
import tachiyomi.i18n.loading
import tachiyomi.presentation.core.i18n.stringResource

@Composable
fun LoadingScreen(modifier: Modifier = Modifier) {
    val loadingDescription = stringResource(MR.strings.loading)
    Box(
        modifier = modifier
            .fillMaxSize()
            .semantics {
                liveRegion = LiveRegionMode.Polite
                contentDescription = loadingDescription
            },
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator()
    }
}
