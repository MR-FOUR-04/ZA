package eu.kanade.domain.ui

import eu.kanade.domain.ui.model.AppTheme
import eu.kanade.domain.ui.model.NavStyle
import eu.kanade.domain.ui.model.StartScreen
import eu.kanade.domain.ui.model.TabletUiMode
import eu.kanade.domain.ui.model.ThemeMode
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.core.common.preference.getEnum
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

class UiPreferences(
    private val preferenceStore: PreferenceStore,
) {

    // Dark navy is the Verse look out of the box; existing choices are kept.
    fun themeMode() = preferenceStore.getEnum("pref_theme_mode_key", ThemeMode.DARK)

    // Verse navy/gold is the identity default. Users who already picked a
    // theme have the preference set, so their choice is kept.
    fun appTheme() = preferenceStore.getEnum(
        "pref_app_theme",
        AppTheme.VERSE,
    )

    fun themeDarkAmoled() = preferenceStore.getBoolean("pref_theme_dark_amoled_key", false)

    fun relativeTime() = preferenceStore.getBoolean("relative_time_v2", true)

    fun dateFormat() = preferenceStore.getString("app_date_format", "")

    fun tabletUiMode() = preferenceStore.getEnum("tablet_ui_mode", TabletUiMode.AUTOMATIC)

    fun startScreen() = preferenceStore.getEnum("start_screen", StartScreen.HOME)

    fun navStyle() = preferenceStore.getEnum("bottom_rail_nav_style", NavStyle.VERSE)

    companion object {
        fun dateFormat(format: String): DateTimeFormatter = when (format) {
            "" -> DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT)

            // A restored backup can carry an invalid pattern (unterminated
            // quote/bracket); ofPattern throws on it. Fall back to the
            // localized short date instead of crashing every date surface.
            else -> runCatching {
                DateTimeFormatter.ofPattern(format, Locale.getDefault())
            }.getOrElse {
                DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT)
            }
        }
    }
}
