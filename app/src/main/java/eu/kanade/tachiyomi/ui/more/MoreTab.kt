package eu.kanade.tachiyomi.ui.more

import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.animation.graphics.res.animatedVectorResource
import androidx.compose.animation.graphics.res.rememberAnimatedVectorPainter
import androidx.compose.animation.graphics.vector.AnimatedImageVector
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import cafe.adriel.voyager.navigator.tab.LocalTabNavigator
import cafe.adriel.voyager.navigator.tab.TabOptions
import eu.kanade.domain.base.BasePreferences
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.domain.ui.model.ThemeMode
import eu.kanade.presentation.more.MoreScreen
import eu.kanade.presentation.more.settings.screen.about.AboutScreen
import eu.kanade.presentation.more.settings.screen.appearance.AppLanguageScreen
import eu.kanade.presentation.util.Screen
import eu.kanade.presentation.util.Tab
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.ui.firstrun.replayVerseTour
import eu.kanade.tachiyomi.ui.party.PartyScreen
import eu.kanade.tachiyomi.ui.sources.ContentTierDialog
import mihon.domain.extension.manga.model.MangaContentTier
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.MR
import tachiyomi.i18n.label_more
import tachiyomi.i18n.pref_manga_content_tier_all
import tachiyomi.i18n.pref_manga_content_tier_safe_only
import tachiyomi.i18n.theme_dark
import tachiyomi.i18n.theme_light
import tachiyomi.i18n.theme_system
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.Locale

/**
 * Settings hub tab. The list itself is pruned to essentials; everything
 * technical lives behind the single Advanced entry (the full settings
 * screens). "Replay tour" clears the first-run tour flag and starts the
 * guided tour again right away.
 */
data object MoreTab : Tab {

    override val options: TabOptions
        @Composable
        get() {
            val isSelected = LocalTabNavigator.current.current.key == key
            val image = AnimatedImageVector.animatedVectorResource(R.drawable.anim_more_enter)
            return TabOptions(
                index = 3u,
                title = stringResource(MR.strings.label_more),
                icon = rememberAnimatedVectorPainter(image, isSelected),
            )
        }

    @Composable
    override fun Content() {
        SettingsHubContent(showBackButton = false)
    }
}

/**
 * The same pruned settings hub as a pushed screen, so Profile's Settings
 * entry opens the short list instead of the full technical one.
 */
class SettingsHubScreen : Screen() {

    @Composable
    override fun Content() {
        SettingsHubContent(showBackButton = true)
    }
}

@Composable
private fun SettingsHubContent(showBackButton: Boolean) {
    val navigator = LocalNavigator.currentOrThrow
    val sourcePreferences = remember { Injekt.get<SourcePreferences>() }
    val contentTier by sourcePreferences.mangaContentTierChanges()
        .collectAsState(initial = sourcePreferences.mangaContentTier())
    val uiPreferences = remember { Injekt.get<UiPreferences>() }
    val themeMode by uiPreferences.themeMode().changes()
        .collectAsState(initial = uiPreferences.themeMode().get())
    var showContentTierDialog by rememberSaveable { mutableStateOf(false) }

    // The language Verse is actually showing, in its own name.
    val languageLabel = remember {
        val locale = AppCompatDelegate.getApplicationLocales().get(0) ?: Locale.getDefault()
        locale.getDisplayName(locale).replaceFirstChar { it.titlecase(locale) }
    }

    MoreScreen(
        languageLabel = languageLabel,
        contentTierLabel = stringResource(
            when (contentTier) {
                // SAFE_AND_MIXED is a legacy stored value with
                // SAFE_ONLY's visibility; both read "Hide 18+".
                MangaContentTier.SAFE_ONLY -> MR.strings.pref_manga_content_tier_safe_only

                MangaContentTier.SAFE_AND_MIXED -> MR.strings.pref_manga_content_tier_safe_only

                MangaContentTier.ALL -> MR.strings.pref_manga_content_tier_all
            },
        ),
        themeLabel = stringResource(
            when (themeMode) {
                ThemeMode.SYSTEM -> MR.strings.theme_system
                ThemeMode.LIGHT -> MR.strings.theme_light
                ThemeMode.DARK -> MR.strings.theme_dark
            },
        ),
        onClickLanguage = { navigator.push(AppLanguageScreen()) },
        onClickTheme = { navigator.push(VerseThemeScreen()) },
        onClickContentTier = { showContentTierDialog = true },
        onClickDownloads = { navigator.push(VerseDownloadsScreen()) },
        onClickBackup = { navigator.push(VerseBackupScreen()) },
        onClickReplayTour = {
            Injekt.get<BasePreferences>().replayVerseTour()
        },
        onClickParty = { navigator.push(PartyScreen()) },
        onClickAbout = { navigator.push(AboutScreen) },
        onClickAdvanced = { navigator.push(AdvancedSettingsScreen()) },
        showBackButton = showBackButton,
        onBack = navigator::pop,
    )

    if (showContentTierDialog) {
        ContentTierDialog(onDismiss = { showContentTierDialog = false })
    }
}
