package eu.kanade.domain.ui.model

import dev.icerock.moko.resources.StringResource
import eu.kanade.presentation.util.Tab
import eu.kanade.tachiyomi.ui.browse.BrowseTab
import eu.kanade.tachiyomi.ui.home.HomeTab
import eu.kanade.tachiyomi.ui.library.unified.UnifiedLibraryTab
import tachiyomi.i18n.MR
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.i18n.aniyomi.label_anime
import tachiyomi.i18n.aniyomi.manga
import tachiyomi.i18n.label_home
import tachiyomi.i18n.label_library
import tachiyomi.i18n.label_recent_manga
import tachiyomi.i18n.label_recent_updates
import tachiyomi.i18n.verse_discover_title

/**
 * Start destinations for the Verse shell. Legacy entries keep stored
 * preferences valid and map onto the unified tabs: Anime/Manga start on
 * the unified Library; Updates/History start on Home (both live under
 * More now, and Home surfaces new chapters first).
 */
enum class StartScreen(val titleRes: StringResource, val tab: Tab) {
    HOME(MR.strings.label_home, HomeTab),
    LIBRARY(MR.strings.label_library, UnifiedLibraryTab),
    BROWSE(MR.strings.verse_discover_title, BrowseTab),
    ANIME(AYMR.strings.label_anime, UnifiedLibraryTab),
    MANGA(AYMR.strings.manga, UnifiedLibraryTab),
    UPDATES(MR.strings.label_recent_updates, HomeTab),
    HISTORY(MR.strings.label_recent_manga, HomeTab),
}
