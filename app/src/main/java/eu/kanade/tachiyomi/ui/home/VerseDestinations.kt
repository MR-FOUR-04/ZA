package eu.kanade.tachiyomi.ui.home

import cafe.adriel.voyager.navigator.Navigator
import eu.kanade.tachiyomi.ui.browse.unified.UnifiedSearchScreen
import eu.kanade.tachiyomi.ui.download.DownloadsTab
import eu.kanade.tachiyomi.ui.history.HistoriesTab
import eu.kanade.tachiyomi.ui.more.SettingsHubScreen
import eu.kanade.tachiyomi.ui.sources.SourcesScreen
import eu.kanade.tachiyomi.ui.system.SystemDashboardScreen
import eu.kanade.tachiyomi.ui.updates.UpdatesTab

/**
 * Navigation intents for destinations that no longer sit in the bottom
 * bar after the UI rebuild (Home | Discover | Library | Profile).
 *
 * The Profile list (builder d) and any other surface should call these
 * instead of referencing screen classes directly, so the shell stays
 * the single owner of the navigation map:
 *
 * - Updates  -> [UpdatesTab] (pushed screen, class kept alive)
 * - History  -> [HistoriesTab] (pushed screen, class kept alive)
 * - Sources  -> [SourcesScreen]
 * - Settings -> [SettingsHubScreen] (the plain-words hub)
 * - Downloads -> [DownloadsTab] (pushed screen)
 * - Search   -> [UnifiedSearchScreen] (Discover search entry point;
 *   builder b may swap the internals behind this intent)
 */
object VerseDestinations {
    fun openUpdates(navigator: Navigator) {
        navigator.push(UpdatesTab)
    }

    fun openHistory(navigator: Navigator) {
        navigator.push(HistoriesTab)
    }

    fun openSources(navigator: Navigator) {
        navigator.push(SourcesScreen())
    }

    fun openSettings(navigator: Navigator) {
        navigator.push(SettingsHubScreen())
    }

    fun openDownloads(navigator: Navigator) {
        navigator.push(DownloadsTab)
    }

    fun openSearch(navigator: Navigator) {
        navigator.push(UnifiedSearchScreen())
    }

    /**
     * Push (never replace or pop to root) so Back from the dashboard
     * returns to the exact screen, tab and scroll state the user
     * came from. The guard keeps a quest popup shown over the
     * dashboard itself, or a double tap, from stacking a second
     * dashboard that Back would land on instead.
     */
    fun openSystem(navigator: Navigator) {
        if (navigator.lastItem is SystemDashboardScreen) return
        navigator.push(SystemDashboardScreen())
    }
}
