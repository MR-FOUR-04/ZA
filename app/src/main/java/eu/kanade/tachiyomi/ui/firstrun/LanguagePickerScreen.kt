package eu.kanade.tachiyomi.ui.firstrun

import android.app.Activity
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.domain.base.BasePreferences
import eu.kanade.presentation.theme.VerseRadius
import eu.kanade.presentation.theme.components.VersePrimaryButton
import eu.kanade.presentation.theme.verseGoldTextColor
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.util.system.LocaleHelper
import kotlinx.coroutines.flow.first
import org.xmlpull.v1.XmlPullParser
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_search
import tachiyomi.i18n.app_name
import tachiyomi.i18n.verse_first_run_continue
import tachiyomi.i18n.verse_first_run_subtitle
import tachiyomi.i18n.verse_first_run_title
import tachiyomi.i18n.verse_language_no_match
import tachiyomi.i18n.verse_language_results_count
import tachiyomi.i18n.verse_language_search_hint
import tachiyomi.i18n.verse_sources_clear_search
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.TextButton
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.Locale

/**
 * First thing a user sees on the redesigned first run: pick a language.
 * The current app language is pre-selected, so existing users only
 * confirm. Continuing applies the locale and starts the guided tour.
 */
class LanguagePickerScreen : Screen() {

    @Composable
    override fun Content() {
        val context = LocalContext.current
        val navigator = LocalNavigator.currentOrThrow
        val basePreferences = remember { Injekt.get<BasePreferences>() }

        val languages = remember { getLanguages(context) }
        // Saveable: applying a locale recreates the activity, and the
        // choice (and any search text) must survive that.
        var selected by rememberSaveable { mutableStateOf(initialSelection(languages)) }
        var searchQuery by rememberSaveable { mutableStateOf("") }
        val listState = rememberLazyListState()

        val visibleLanguages = remember(languages, searchQuery) {
            val query = searchQuery.trim()
            if (query.isEmpty()) {
                languages
            } else {
                languages.filter { language ->
                    language.nativeName.contains(query, ignoreCase = true) ||
                        language.englishName?.contains(query, ignoreCase = true) == true ||
                        language.tag.contains(query, ignoreCase = true)
                }
            }
        }

        // Open with the current language in view, with a little
        // context above it instead of glued to the top edge.
        // Header and search are the first two list items, plus
        // the result count while a search is active. The first
        // language (the English default) has no scroll target
        // of its own, but on short screens at large font
        // scales the header and search push it below the
        // fold, so once the first layout lands the list
        // nudges just far enough to show the selected row
        // whole — and moves nothing when it already fits.
        // The same nudge covers tall wrapped rows deeper in
        // the list whose context window overflows the
        // viewport.
        LaunchedEffect(Unit) {
            val index = visibleLanguages.indexOfFirst { it.tag == selected }
            if (index < 0) return@LaunchedEffect
            val headerItems = if (searchQuery.isNotBlank()) 3 else 2
            val selectedItemIndex = headerItems + index
            val layoutInfo = if (index > 0) {
                val scrollTarget = headerItems + (index - 2).coerceAtLeast(0)
                listState.scrollToItem(scrollTarget)
                // Wait for the layout that reflects the scroll,
                // not a stale pre-scroll frame.
                snapshotFlow { listState.layoutInfo }
                    .first { it.visibleItemsInfo.firstOrNull()?.index == scrollTarget }
            } else {
                snapshotFlow { listState.layoutInfo }
                    .first { it.visibleItemsInfo.isNotEmpty() }
            }
            val selectedItem = layoutInfo.visibleItemsInfo
                .firstOrNull { it.index == selectedItemIndex }
            when {
                // Fully below the fold: bring the row itself
                // to the top.
                selectedItem == null -> listState.scrollToItem(selectedItemIndex)

                // Cut off at the bottom edge: scroll by
                // exactly the cut-off amount.
                selectedItem.offset + selectedItem.size > layoutInfo.viewportEndOffset ->
                    listState.scrollBy(
                        (selectedItem.offset + selectedItem.size - layoutInfo.viewportEndOffset)
                            .toFloat(),
                    )
            }
        }

        // A language must be chosen before entering the app, so Back
        // leaves the app instead of slipping past the picker.
        BackHandler { (context as? Activity)?.finish() }

        Scaffold(
            bottomBar = {
                // The Scaffold pins the bar to the physical bottom
                // and expects it to inset itself: without the
                // navigation-bar padding the Continue button sits
                // under the system nav bar on 3-button devices
                // and first launch wedges (Back exits, the done
                // flag is only set here).
                Surface(tonalElevation = 3.dp) {
                    VersePrimaryButton(
                        text = stringResource(MR.strings.verse_first_run_continue),
                        onClick = {
                            // The locale was already applied on row tap;
                            // Continue only records the choice.
                            basePreferences.firstRunV2LanguageDone().set(true)
                            basePreferences.shownOnboardingFlow().set(true)
                            navigator.pop()
                            VerseTourController.start()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.navigationBars)
                            .padding(
                                horizontal = MaterialTheme.padding.medium,
                                vertical = MaterialTheme.padding.mediumSmall,
                            ),
                    )
                }
            },
        ) { paddingValues ->
            // Header and search are list items, not a fixed
            // column above the list: pinned, they starved the
            // list viewport to nothing at large font scales on
            // short screens. In the list they scroll away with
            // the languages and return on scroll-to-top, the
            // list keeps the full height above the pinned
            // Continue bar, and TalkBack order stays header,
            // search, languages, Continue.
            LazyColumn(
                state = listState,
                // One radio group: TalkBack announces the list
                // as a single choice among languages.
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .selectableGroup(),
            ) {
                item(key = "picker-header") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .padding(
                                horizontal = MaterialTheme.padding.large,
                                vertical = MaterialTheme.padding.large,
                            ),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                    ) {
                        Image(
                            painter = painterResource(R.drawable.ic_verse_launcher_foreground),
                            contentDescription = null,
                            modifier = Modifier
                                .size(88.dp)
                                .clip(RoundedCornerShape(VerseRadius.card)),
                        )
                        Text(
                            text = stringResource(MR.strings.app_name),
                            style = MaterialTheme.typography.headlineLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(MR.strings.verse_first_run_title),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onBackground,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = stringResource(MR.strings.verse_first_run_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                item(key = "picker-search") {
                    val searchLabel = stringResource(MR.strings.verse_language_search_hint)
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text(text = stringResource(MR.strings.action_search)) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = null,
                            )
                        },
                        trailingIcon = if (searchQuery.isNotEmpty()) {
                            {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = stringResource(
                                            MR.strings.verse_sources_clear_search,
                                        ),
                                    )
                                }
                            }
                        } else {
                            null
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(VerseRadius.card),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                horizontal = MaterialTheme.padding.medium,
                                vertical = MaterialTheme.padding.small,
                            )
                            .semantics { contentDescription = searchLabel },
                    )
                }
                // Polite live region: the result count is
                // announced as the search narrows, so a
                // screen-reader user hears the summary without
                // swiping through the list to discover it.
                if (searchQuery.isNotBlank()) {
                    item(key = "picker-result-count") {
                        Text(
                            text = stringResource(
                                MR.strings.verse_language_results_count,
                                visibleLanguages.size,
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = MaterialTheme.padding.medium)
                                .semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                }
                if (visibleLanguages.isEmpty()) {
                    item(key = "no-language-match") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(
                                    horizontal = MaterialTheme.padding.medium,
                                    vertical = MaterialTheme.padding.small,
                                ),
                            verticalArrangement = Arrangement.spacedBy(
                                MaterialTheme.padding.small,
                            ),
                        ) {
                            Text(
                                text = stringResource(
                                    MR.strings.verse_language_no_match,
                                    searchQuery,
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            // Neutral: clearing a search is
                            // not the primary action beside
                            // the gold Continue button.
                            TextButton(
                                colors = ButtonDefaults.textButtonColors(
                                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                                onClick = { searchQuery = "" },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text(text = stringResource(MR.strings.verse_sources_clear_search))
                            }
                        }
                    }
                }
                itemsIndexed(
                    visibleLanguages,
                    key = { _, language -> language.tag },
                ) { _, language ->
                    LanguageRow(
                        language = language,
                        isSelected = selected == language.tag,
                        onClick = {
                            selected = language.tag
                            // Apply right away: the whole picker
                            // re-renders in the tapped language.
                            AppCompatDelegate.setApplicationLocales(
                                LocaleListCompat.forLanguageTags(
                                    LocaleHelper.withLatinDigitsForArabic(language.tag),
                                ),
                            )
                        },
                    )
                }
            }
        }
    }

    @Composable
    private fun LanguageRow(
        language: LanguageOption,
        isSelected: Boolean,
        onClick: () -> Unit,
    ) {
        Surface(
            color = if (isSelected) {
                MaterialTheme.colorScheme.surfaceContainerHigh
            } else {
                MaterialTheme.colorScheme.surface
            },
            shape = RoundedCornerShape(VerseRadius.card),
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = MaterialTheme.padding.medium,
                    vertical = MaterialTheme.padding.extraSmall,
                )
                // A hairline boundary on every row so adjacent rows
                // never blur into one block.
                .border(
                    width = 1.dp,
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    },
                    shape = RoundedCornerShape(VerseRadius.card),
                )
                // Radio semantics, not a plain click: TalkBack
                // announces "selected" on the chosen language and
                // "not selected" on the rest, matching the check.
                .selectable(
                    selected = isSelected,
                    role = Role.RadioButton,
                    onClick = onClick,
                ),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .padding(
                        horizontal = MaterialTheme.padding.medium,
                        vertical = MaterialTheme.padding.mediumSmall,
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    // Language names are the choice itself, so
                    // they wrap whole instead of ellipsizing
                    // the country suffix away at large font
                    // scales; the row grows by a line or two
                    // and the list scrolls.
                    Text(
                        text = language.nativeName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    )
                    language.englishName?.let { name ->
                        Text(
                            text = name,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (isSelected) {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = null,
                            tint = verseGoldTextColor(),
                            modifier = Modifier.size(16.dp),
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .border(
                                width = 1.5.dp,
                                color = MaterialTheme.colorScheme.outline,
                                shape = CircleShape,
                            ),
                    )
                }
            }
        }
    }

    private data class LanguageOption(
        val tag: String,
        val nativeName: String,
        val englishName: String?,
    )

    private fun initialSelection(languages: List<LanguageOption>): String {
        val appTag = AppCompatDelegate.getApplicationLocales().get(0)?.toLanguageTag()
        return matchTag(languages, appTag)
            ?: matchTag(languages, Locale.getDefault().toLanguageTag())
            ?: "en"
    }

    private fun matchTag(languages: List<LanguageOption>, tag: String?): String? {
        if (tag.isNullOrBlank()) return null
        languages.firstOrNull { it.tag.equals(tag, ignoreCase = true) }?.let { return it.tag }
        val languagePart = tag.substringBefore('-')
        return languages.firstOrNull {
            it.tag.substringBefore('-').equals(languagePart, ignoreCase = true)
        }?.tag
    }

    private fun getLanguages(context: Context): List<LanguageOption> {
        val languages = mutableListOf<LanguageOption>()
        val parser = context.resources.getXml(tachiyomi.i18n.R.xml.locales_config)
        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            if (eventType == XmlPullParser.START_TAG && parser.name == "locale") {
                for (i in 0..<parser.attributeCount) {
                    if (parser.getAttributeName(i) == "name") {
                        val tag = parser.getAttributeValue(i)
                        val nativeName = LocaleHelper.getLocalizedDisplayName(tag)
                        if (nativeName.isNotEmpty()) {
                            val englishName = LocaleHelper.getDisplayName(tag)
                            languages.add(
                                LanguageOption(
                                    tag = tag,
                                    nativeName = nativeName,
                                    englishName = englishName.takeIf { it != nativeName },
                                ),
                            )
                        }
                    }
                }
            }
            eventType = parser.next()
        }
        // English first (Verse default), the rest by native name.
        return languages.sortedWith(
            compareBy<LanguageOption> { it.tag != "en" }.thenBy { it.nativeName },
        )
    }
}
