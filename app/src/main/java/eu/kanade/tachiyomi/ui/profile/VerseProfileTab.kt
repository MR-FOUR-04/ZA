package eu.kanade.tachiyomi.ui.profile

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.tab.TabOptions
import eu.kanade.presentation.util.Tab
import tachiyomi.i18n.MR
import tachiyomi.i18n.verse_profile
import tachiyomi.presentation.core.i18n.stringResource

/**
 * Profile as a bottom-navigation destination (Home | Discover | Library |
 * Profile). Same content as [VerseProfileScreen], without a back button.
 * The navigation shell wires this tab in; the pushed screen stays for
 * deep links from the old More list.
 */
data object VerseProfileTab : Tab {

    override val options: TabOptions
        @Composable
        get() = TabOptions(
            // 4u avoids colliding with MoreTab (3u) while both are
            // registered; the nav shell finalizes order when it drops More.
            index = 4u,
            title = stringResource(MR.strings.verse_profile),
            icon = rememberVectorPainter(Icons.Outlined.AccountCircle),
        )

    @Composable
    override fun Content() {
        val screenModel = rememberScreenModel { VerseProfileScreenModel() }
        VerseProfileContent(showBackButton = false, screenModel = screenModel)
    }
}
