package eu.kanade.presentation.theme

import android.content.Context
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * Local mirror of the server-equipped System collectibles. The server
 * is the source of truth; this store lets the whole app (theme colors,
 * profile banner/frame) react instantly after equipping and survive
 * restarts offline.
 */
data class SystemEquippedState(
    val theme: String = "theme_verse_gold",
    val banner: String = "banner_dark_library",
    val frame: String = "frame_bronze",
    val title: String = "title_awakened",
    val rank: String = "E",
    val grade: Int = 1,
)

object SystemEquippedStore {
    private const val PREFS = "verse_system_equipped"
    private val _state = MutableStateFlow(SystemEquippedState())
    val state: StateFlow<SystemEquippedState> = _state
    private var loaded = false

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        _state.value =
            SystemEquippedState(
                theme = prefs.getString("theme", "theme_verse_gold") ?: "theme_verse_gold",
                banner = prefs.getString("banner", "banner_dark_library") ?: "banner_dark_library",
                frame = prefs.getString("frame", "frame_bronze") ?: "frame_bronze",
                title = prefs.getString("title", "title_awakened") ?: "title_awakened",
                rank = prefs.getString("rank", "E") ?: "E",
                grade = prefs.getInt("grade", 1),
            )
    }

    fun update(
        context: Context,
        next: SystemEquippedState,
    ) {
        _state.update { next }
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString("theme", next.theme)
            .putString("banner", next.banner)
            .putString("frame", next.frame)
            .putString("title", next.title)
            .putString("rank", next.rank)
            .putInt("grade", next.grade)
            .apply()
    }
}

/** Accent palette per System theme; luxury escalates with rank. */
object SystemThemePalette {
    data class Palette(
        val primary: Color,
        val secondary: Color,
        val background: Color,
    )

    private val palettes =
        mapOf(
            "theme_verse_gold" to Palette(Color(0xFFD8A93B), Color(0xFF8A6A1F), Color(0xFF0B0F1A)),
            "theme_midnight_cyan" to Palette(Color(0xFF38D6FF), Color(0xFF1565C0), Color(0xFF04121E)),
            "theme_crimson_alert" to Palette(Color(0xFFFF2E3E), Color(0xFF7A0E18), Color(0xFF16060A)),
            "theme_violet_gate" to Palette(Color(0xFFA970FF), Color(0xFF4A148C), Color(0xFF0E0618)),
            "theme_emerald_archive" to Palette(Color(0xFF2EE6A8), Color(0xFF00695C), Color(0xFF04140F)),
            "theme_solar_monarch" to Palette(Color(0xFFFFB52E), Color(0xFFFF6D00), Color(0xFF170D02)),
            "theme_void_sovereign" to Palette(Color(0xFFB388FF), Color(0xFF311B92), Color(0xFF070312)),
            "theme_shadow_monarch" to Palette(Color(0xFF7C4DFF), Color(0xFF12002E), Color(0xFF05010F)),
            "theme_monarch_eclipse" to Palette(Color(0xFFFFD36A), Color(0xFF3E2723), Color(0xFF0A0503)),
            "theme_asgard_winged" to Palette(Color(0xFFFFE082), Color(0xFFD8A93B), Color(0xFF02081A)),
        )

    fun of(themeId: String): Palette = palettes[themeId] ?: palettes.getValue("theme_verse_gold")
}
