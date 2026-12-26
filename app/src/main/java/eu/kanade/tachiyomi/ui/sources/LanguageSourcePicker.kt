package eu.kanade.tachiyomi.ui.sources

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import eu.kanade.presentation.more.settings.screen.browse.LanguageSourceItem
import eu.kanade.presentation.theme.VerseRadius
import eu.kanade.presentation.theme.components.VerseSecondaryButton
import eu.kanade.presentation.theme.verseShimmer
import eu.kanade.tachiyomi.data.backend.VerseTranslator
import eu.kanade.tachiyomi.ui.firstrun.VerseTourController
import eu.kanade.tachiyomi.ui.firstrun.tourTarget
import eu.kanade.tachiyomi.util.system.LocaleHelper
import mihon.domain.communitystore.model.CommunityStore
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_cancel
import tachiyomi.i18n.action_retry
import tachiyomi.i18n.ext_install
import tachiyomi.i18n.ext_installed
import tachiyomi.i18n.ext_uninstall
import tachiyomi.i18n.ext_update
import tachiyomi.i18n.ext_update_all
import tachiyomi.i18n.sources_search_hint
import tachiyomi.i18n.verse_picker_all_languages
import tachiyomi.i18n.verse_picker_empty_lang
import tachiyomi.i18n.verse_picker_loading
import tachiyomi.i18n.verse_picker_show_all
import tachiyomi.i18n.verse_picker_subtitle
import tachiyomi.i18n.verse_picker_title
import tachiyomi.i18n.verse_sources_clear_search
import tachiyomi.i18n.work_type_anime
import tachiyomi.i18n.work_type_manga
import tachiyomi.presentation.core.components.material.TextButton
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import java.util.Locale

internal fun popularSourceRank(item: LanguageSourceItem): Int {
    val key = "${item.name} ${item.pkgName.substringAfterLast('.')}".lowercase(Locale.ROOT)
    val prioritized = listOf(
        // Arabic manga & manhwa favorites
        "teamx", "team x", "azora", "azoramoon", "3asq", "asq", "mangalek", "lekmanga",
        "mangaswat", "swatmanga", "olympus", "dilar", "mangastarz", "queenscans",
        "lavascans", "gmanga", "areamanga", "areascans", "kenmanga", "onma",
        // Arabic anime favorites
        "witanime", "anime4up", "anime3rb", "animelek", "animeblkom", "animeslayer",
        "okanime", "xsanime", "animewitcher",
        // English & global manga/manhwa favorites
        "mangadex", "asura", "flame", "reaper", "luminous", "manhwatop", "toonily",
        "manganato", "mangakakalot", "mangasee", "manga4life", "weebcentral", "bato",
        "comick", "mangaplus", "webtoons",
        // English & global anime favorites
        "hianime", "aniwatch", "animepahe", "gogoanime", "allanime", "anikoto",
        "animeonsen", "anidap", "anizone", "miruro", "anikai",
        // French / Spanish / Portuguese favorites
        "sushiscan", "scantrad", "mangascantrad", "anime-sama", "voiranime",
        "tmo", "lectormanga", "olympusscanlation", "monoschinos", "animeflv",
    )
    val idx = prioritized.indexOfFirst { token -> key.contains(token) }
    return if (idx >= 0) idx else Int.MAX_VALUE
}

private const val PICKER_ALL_LANG = "__all__"
private const val PICKER_SIDE_ALL = 0
private const val PICKER_SIDE_MANGA = 1
private const val PICKER_SIDE_ANIME = 2
private const val PICKER_INITIAL_LIMIT = 15

/**
 * Beginner-first Language-First Source Picker:
 * 1. User picks their preferred source language (defaults to app language, e.g. Arabic)
 * 2. Optionally filters All / Manga & Manhwa / Anime or types a source name
 * 3. Installs ONLY the exact sources they want, one by one, with a single tap.
 */
@Composable
internal fun LanguageSourcePickerCard(
    sources: List<LanguageSourceItem>,
    isSyncing: Boolean,
    installingPkgs: Set<String>,
    failedPkgs: Set<String>,
    onInstall: (LanguageSourceItem) -> Unit,
    onUpdate: (LanguageSourceItem) -> Unit,
    onUpdateAll: () -> Unit,
    onCancelInstall: (String) -> Unit,
    onUninstall: (LanguageSourceItem) -> Unit,
    onRetrySync: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val appLangBase = remember {
        VerseTranslator.currentAppLanguageTag()
            .lowercase(Locale.ROOT)
            .substringBefore('-')
            .ifBlank { "en" }
    }

    // Source policy is English/Arabic: a French (or any
    // other) UI language must not open the picker on a
    // language no source can browse in, which showed an
    // empty list. English is the default then.
    val defaultLang = if (appLangBase in listOf("en", "ar", "ko")) appLangBase else "en"
    var selectedLang by rememberSaveable { mutableStateOf(defaultLang) }
    var selectedSide by rememberSaveable { mutableStateOf(PICKER_SIDE_ALL) }
    var query by rememberSaveable { mutableStateOf("") }
    var expandedAll by rememberSaveable { mutableStateOf(false) }

    val availableLangs = remember(sources, defaultLang) {
        val present = sources
            .map { it.lang.trim().lowercase(Locale.ROOT).substringBefore('-') }
            .toSet()
        val ordered = listOf(defaultLang, "en", "ar", "ko")
            .distinct()
            .filter { it in present || sources.isEmpty() }
            .toMutableList()
        if (ordered.isEmpty()) ordered.add(defaultLang)
        ordered.add(PICKER_ALL_LANG)
        ordered
    }

    val effectiveLang = if (selectedLang in availableLangs || sources.isEmpty()) {
        selectedLang
    } else {
        availableLangs.first()
    }

    val isKorean = effectiveLang == "ko"
    val effectiveSide = if (isKorean) PICKER_SIDE_MANGA else selectedSide

    val filtered = remember(sources, effectiveLang, effectiveSide, query) {
        val q = query.trim().lowercase(Locale.ROOT)
        sources
            .filter { item ->
                val sideOk = when (effectiveSide) {
                    PICKER_SIDE_MANGA -> item.side == CommunityStore.Side.MANGA
                    PICKER_SIDE_ANIME -> item.side == CommunityStore.Side.ANIME
                    else -> true
                }
                if (!sideOk) return@filter false

                val base = item.lang.trim().lowercase(Locale.ROOT).substringBefore('-')
                val langOk = when (effectiveLang) {
                    PICKER_ALL_LANG -> base in listOf("en", "ar", "ko")

                    // Strict display_lang match: never mix English or "all" into Arabic or Korean!
                    else -> base == effectiveLang
                }
                if (!langOk) return@filter false

                q.isEmpty() || item.name.lowercase(Locale.ROOT).contains(q)
            }
            .sortedWith(
                compareBy<LanguageSourceItem> { it.sortOrder }
                    .thenBy { popularSourceRank(it) }
                    .thenByDescending { it.installed }
                    .thenBy { it.name.lowercase(Locale.ROOT) },
            )
    }

    val visibleItems = remember(filtered, expandedAll) {
        if (expandedAll || filtered.size <= PICKER_INITIAL_LIMIT) {
            filtered
        } else {
            filtered.take(PICKER_INITIAL_LIMIT)
        }
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                horizontal = MaterialTheme.padding.medium,
                vertical = MaterialTheme.padding.small,
            ),
        shape = RoundedCornerShape(VerseRadius.card),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
    ) {
        Column(
            modifier = Modifier.padding(MaterialTheme.padding.medium),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
        ) {
            val outdatedCount = remember(sources) { sources.count { it.hasUpdate } }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(MR.strings.verse_picker_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                if (outdatedCount > 0) {
                    FilledTonalButton(
                        onClick = onUpdateAll,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                    ) {
                        Text(
                            text = "${stringResource(MR.strings.ext_update_all)} ($outdatedCount)",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
            Text(
                text = stringResource(MR.strings.verse_picker_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // Step 1: Language pills (Arabic, English, Korean, All)
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 2.dp),
            ) {
                items(availableLangs, key = { it }) { code ->
                    val label = if (code == PICKER_ALL_LANG) {
                        stringResource(MR.strings.verse_picker_all_languages)
                    } else {
                        LocaleHelper.getSourceDisplayName(code, context)
                    }
                    FilterChip(
                        selected = effectiveLang == code,
                        onClick = {
                            selectedLang = code
                            if (code == "ko") {
                                selectedSide = PICKER_SIDE_MANGA
                            }
                            expandedAll = false
                        },
                        label = { Text(text = label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                    )
                }
            }

            // Step 2: Type filter (Korean is strictly Manga/Manhwa only, so Anime chip is hidden)
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                val sideOptions = if (isKorean) {
                    listOf(PICKER_SIDE_MANGA to stringResource(MR.strings.work_type_manga))
                } else {
                    listOf(
                        PICKER_SIDE_ALL to stringResource(MR.strings.verse_picker_all_languages),
                        PICKER_SIDE_MANGA to stringResource(MR.strings.work_type_manga),
                        PICKER_SIDE_ANIME to stringResource(MR.strings.work_type_anime),
                    )
                }
                sideOptions.forEach { (sideKey, sideLabel) ->
                    FilterChip(
                        selected = effectiveSide == sideKey,
                        onClick = {
                            selectedSide = sideKey
                            expandedAll = false
                        },
                        label = { Text(text = sideLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }

            // Quick search inside picker
            OutlinedTextField(
                value = query,
                onValueChange = {
                    query = it
                    expandedAll = false
                },
                placeholder = { Text(text = stringResource(MR.strings.sources_search_hint)) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = if (query.isNotEmpty()) {
                    {
                        IconButton(onClick = { query = "" }) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(MR.strings.verse_sources_clear_search),
                            )
                        }
                    }
                } else {
                    null
                },
                singleLine = true,
                shape = RoundedCornerShape(VerseRadius.card),
                modifier = Modifier.fillMaxWidth(),
            )

            // Step 3: 1-tap source list
            when {
                sources.isEmpty() && isSyncing -> {
                    Text(
                        text = stringResource(MR.strings.verse_picker_loading),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    repeat(3) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .clip(RoundedCornerShape(VerseRadius.cover))
                                .verseShimmer(),
                        )
                    }
                }

                filtered.isEmpty() -> {
                    Text(
                        text = stringResource(MR.strings.verse_picker_empty_lang),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 4.dp),
                    )
                    VerseSecondaryButton(
                        text = stringResource(MR.strings.action_retry),
                        onClick = onRetrySync,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                else -> {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        visibleItems.forEachIndexed { idx, item ->
                            if (idx > 0) {
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                )
                            }
                            LanguageSourceRow(
                                item = item,
                                isInstalling = item.pkgName in installingPkgs,
                                isFailed = item.pkgName in failedPkgs,
                                onInstall = { onInstall(item) },
                                onUpdate = { onUpdate(item) },
                                onCancel = { onCancelInstall(item.pkgName) },
                                onUninstall = { onUninstall(item) },
                            )
                        }
                    }
                    if (!expandedAll && filtered.size > PICKER_INITIAL_LIMIT) {
                        TextButton(
                            onClick = { expandedAll = true },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(text = stringResource(MR.strings.verse_picker_show_all, filtered.size))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LanguageSourceRow(
    item: LanguageSourceItem,
    isInstalling: Boolean,
    isFailed: Boolean,
    onInstall: () -> Unit,
    onUpdate: () -> Unit,
    onCancel: () -> Unit,
    onUninstall: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            if (item.iconUrl.isNotBlank()) {
                AsyncImage(
                    model = item.iconUrl,
                    contentDescription = item.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(38.dp),
                )
            } else {
                Icon(
                    imageVector = Icons.Outlined.Extension,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = item.name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val sideText = stringResource(
                if (item.side == CommunityStore.Side.ANIME) {
                    MR.strings.work_type_anime
                } else {
                    MR.strings.work_type_manga
                },
            )
            Text(
                text = sideText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }

        when {
            isInstalling -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                    )
                    TextButton(
                        onClick = onCancel,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = stringResource(MR.strings.action_cancel),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }

            item.installed && item.hasUpdate -> {
                Column(horizontalAlignment = Alignment.End) {
                    FilledTonalButton(
                        onClick = onUpdate,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                    ) {
                        Text(
                            text = stringResource(MR.strings.ext_update),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    TextButton(
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                        onClick = onUninstall,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = Modifier.heightIn(min = 40.dp),
                    ) {
                        Text(
                            text = stringResource(MR.strings.ext_uninstall),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }

            item.installed -> {
                Column(horizontalAlignment = Alignment.End) {
                    Surface(
                        shape = RoundedCornerShape(VerseRadius.pill),
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = stringResource(MR.strings.ext_installed),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    TextButton(
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                        onClick = onUninstall,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = Modifier.heightIn(min = 40.dp),
                    ) {
                        Text(
                            text = stringResource(MR.strings.ext_uninstall),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }

            isFailed -> {
                OutlinedButton(
                    onClick = onInstall,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = stringResource(MR.strings.action_retry),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }

            else -> {
                Button(
                    onClick = onInstall,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                ) {
                    Text(
                        text = stringResource(MR.strings.ext_install),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}
