package eu.kanade.tachiyomi.ui.setting

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.Navigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.more.settings.screen.SettingsTrackingScreen
import eu.kanade.presentation.more.settings.screen.about.AboutScreen
import eu.kanade.presentation.util.DefaultNavigatorScreenTransition
import eu.kanade.presentation.util.LocalBackPress
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.ui.more.SettingsHubScreen
import eu.kanade.tachiyomi.ui.more.VerseBackupScreen

/**
 * Settings entry kept for deep links. Without a destination it opens
 * the Verse settings hub (the short plain-words list), on phones and
 * tablets alike; the old two-pane dump of every legacy group is gone.
 * Named destinations open their plain Verse screen directly; the
 * legacy data screen is reachable only through Advanced.
 */
class SettingsScreen(
    private val destination: Int? = null,
) : Screen() {

    constructor(destination: Destination) : this(destination.id)

    @Composable
    override fun Content() {
        val parentNavigator = LocalNavigator.currentOrThrow
        val startScreen = when (destination) {
            Destination.About.id -> AboutScreen
            Destination.DataAndStorage.id -> VerseBackupScreen()
            Destination.Tracking.id -> SettingsTrackingScreen
            else -> null
        }
        if (startScreen == null) {
            SettingsHubScreen().Content()
            return
        }
        Navigator(
            screen = startScreen,
            content = {
                val pop: () -> Unit = {
                    if (it.canPop) {
                        it.pop()
                    } else {
                        parentNavigator.pop()
                    }
                }
                CompositionLocalProvider(LocalBackPress provides pop) {
                    DefaultNavigatorScreenTransition(navigator = it)
                }
            },
        )
    }

    sealed class Destination(val id: Int) {
        data object About : Destination(0)
        data object DataAndStorage : Destination(1)
        data object Tracking : Destination(2)
    }
}
