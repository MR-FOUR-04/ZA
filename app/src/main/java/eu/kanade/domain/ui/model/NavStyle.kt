package eu.kanade.domain.ui.model

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import dev.icerock.moko.resources.StringResource
import eu.kanade.presentation.util.Tab
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.ui.browse.BrowseTab
import eu.kanade.tachiyomi.ui.home.HomeTab
import eu.kanade.tachiyomi.ui.library.unified.UnifiedLibraryTab
import eu.kanade.tachiyomi.ui.more.MoreTab
import eu.kanade.tachiyomi.ui.updates.UpdatesTab
import tachiyomi.i18n.MR
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.i18n.aniyomi.pref_bottom_nav_no_browse
import tachiyomi.i18n.aniyomi.pref_bottom_nav_no_history
import tachiyomi.i18n.aniyomi.pref_bottom_nav_no_manga
import tachiyomi.i18n.aniyomi.pref_bottom_nav_no_updates
import tachiyomi.i18n.nav_style_verse

/**
 * Verse navigation is fixed: Home, Browse, Library, More. The legacy
 * entries remain so stored preferences keep deserializing; every style
 * resolves to the same Verse tabs, with Updates as the More shortcut.
 */
enum class NavStyle(
    val titleRes: StringResource,
    val moreTab: Tab,
) {
    VERSE(titleRes = MR.strings.nav_style_verse, moreTab = UpdatesTab),
    MOVE_MANGA_TO_MORE(titleRes = AYMR.strings.pref_bottom_nav_no_manga, moreTab = UpdatesTab),
    MOVE_UPDATES_TO_MORE(titleRes = AYMR.strings.pref_bottom_nav_no_updates, moreTab = UpdatesTab),
    MOVE_HISTORY_TO_MORE(titleRes = AYMR.strings.pref_bottom_nav_no_history, moreTab = UpdatesTab),
    MOVE_BROWSE_TO_MORE(titleRes = AYMR.strings.pref_bottom_nav_no_browse, moreTab = UpdatesTab),
    ;

    val moreIcon: ImageVector
        @Composable
        get() = ImageVector.vectorResource(id = R.drawable.ic_updates_outline_24dp)

    val tabs: List<Tab>
        get() = listOf(
            HomeTab,
            BrowseTab,
            UnifiedLibraryTab,
            MoreTab,
        )
}
