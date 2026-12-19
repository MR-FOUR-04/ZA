package eu.kanade.presentation.more.settings.screen.browse

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.ui.sources.SourcesScreen
import tachiyomi.presentation.core.screens.LoadingScreen

/**
 * Legacy entry point kept for existing links (Settings > Browse and
 * the extension catalogs). The community stores now live inside the
 * rebuilt sources room, so this screen simply forwards there.
 */
class CommunityStoresScreen : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        LaunchedEffect(Unit) {
            navigator.replace(SourcesScreen())
        }
        LoadingScreen()
    }
}
