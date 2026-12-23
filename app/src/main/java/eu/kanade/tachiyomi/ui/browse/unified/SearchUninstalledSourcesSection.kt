package eu.kanade.tachiyomi.ui.browse.unified

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.core.screen.Screen
import coil3.compose.AsyncImage
import eu.kanade.presentation.more.settings.screen.browse.CommunityStoresScreenModel
import eu.kanade.presentation.more.settings.screen.browse.CommunityStoresState
import eu.kanade.presentation.more.settings.screen.browse.LanguageSourceItem
import eu.kanade.presentation.theme.VerseRadius
import eu.kanade.presentation.theme.VerseSpacing
import eu.kanade.tachiyomi.data.backend.VerseTranslator
import eu.kanade.tachiyomi.ui.sources.popularSourceRank
import eu.kanade.tachiyomi.util.system.LocaleHelper
import mihon.domain.communitystore.model.CommunityStore
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_cancel
import tachiyomi.i18n.ext_install
import tachiyomi.i18n.ext_installed
import tachiyomi.i18n.verse_search_more_sources_subtitle
import tachiyomi.i18n.verse_search_more_sources_title
import tachiyomi.i18n.work_type_anime
import tachiyomi.i18n.work_type_manga
import tachiyomi.presentation.core.i18n.stringResource
import java.util.Locale

private const val MAX_SUGGESTED_UNINSTALLED = 10

/**
 * Shown directly below installed-source search results once searching finishes.
 * Lets users discover and 1-tap install popular sources in their language (or
 * English) without leaving the search screen.
 */
@Composable
internal fun Screen.SearchUninstalledSourcesSection(
    typeFilter: UnifiedSearchScreenModel.TypeFilter,
    modifier: Modifier = Modifier,
) {
    val storesModel = rememberScreenModel { CommunityStoresScreenModel() }
    val storesState by storesModel.state.collectAsState()
    val success = storesState as? CommunityStoresState.Success ?: return

    LaunchedEffect(Unit) {
        storesModel.ensureCoreCatalogsSynced()
    }

    val appLangBase = remember {
        VerseTranslator.currentAppLanguageTag()
            .lowercase(Locale.ROOT)
            .substringBefore('-')
            .ifBlank { "en" }
    }
    val context = LocalContext.current

    val suggestions = remember(success.catalogSources, typeFilter, appLangBase) {
        success.catalogSources
            .filter { item ->
                if (item.installed) return@filter false
                val sideMatches = when (typeFilter) {
                    UnifiedSearchScreenModel.TypeFilter.ANIME -> item.side == CommunityStore.Side.ANIME

                    UnifiedSearchScreenModel.TypeFilter.MANGA,
                    UnifiedSearchScreenModel.TypeFilter.MANHWA,
                    -> item.side == CommunityStore.Side.MANGA

                    UnifiedSearchScreenModel.TypeFilter.ALL -> true
                }
                if (!sideMatches) return@filter false
                val base = item.lang.substringBefore('-')
                base == appLangBase || base == "en" || item.lang == "all"
            }
            .sortedWith(
                compareByDescending<LanguageSourceItem> { item ->
                    item.lang.substringBefore('-') == appLangBase
                }
                    .thenBy { popularSourceRank(it) }
                    .thenBy { it.name.lowercase(Locale.ROOT) },
            )
            .take(MAX_SUGGESTED_UNINSTALLED)
    }

    if (suggestions.isEmpty()) return

    Surface(
        shape = RoundedCornerShape(VerseRadius.card),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = VerseSpacing.screen, vertical = VerseSpacing.md),
    ) {
        Column(
            modifier = Modifier.padding(VerseSpacing.screen),
            verticalArrangement = Arrangement.spacedBy(VerseSpacing.xs),
        ) {
            Text(
                text = stringResource(MR.strings.verse_search_more_sources_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = stringResource(MR.strings.verse_search_more_sources_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            suggestions.forEachIndexed { idx, item ->
                if (idx > 0) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                    )
                }
                val isInstalling = item.pkgName in success.allInstallingPkgs
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (item.iconUrl.isNotBlank()) {
                            AsyncImage(
                                model = item.iconUrl,
                                contentDescription = item.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(34.dp),
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.Extension,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(1.dp),
                    ) {
                        Text(
                            text = item.name,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val sideLabel = stringResource(
                            if (item.side == CommunityStore.Side.ANIME) {
                                MR.strings.work_type_anime
                            } else {
                                MR.strings.work_type_manga
                            },
                        )
                        val langLabel = LocaleHelper.getSourceDisplayName(item.lang, context)
                        Text(
                            text = "$sideLabel · $langLabel",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    when {
                        item.installed -> {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = stringResource(MR.strings.ext_installed),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                        }

                        isInstalling -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                )
                                IconButton(
                                    onClick = { storesModel.cancelExtensionInstall(item.pkgName) },
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = stringResource(MR.strings.action_cancel),
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }

                        else -> {
                            Button(
                                onClick = { storesModel.installExtension(item.store, item.pkgName) },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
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
        }
    }
}
