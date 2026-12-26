package eu.kanade.presentation.work

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.AppBarTitle
import eu.kanade.tachiyomi.extension.anime.AnimeExtensionManager
import eu.kanade.tachiyomi.extension.manga.MangaExtensionManager
import eu.kanade.tachiyomi.ui.sources.ContentTierDialog
import mihon.domain.extension.manga.model.MangaContentWarning
import tachiyomi.domain.work.AdultPolicy
import tachiyomi.domain.work.FranchiseOrder
import tachiyomi.domain.work.model.RelatedWork
import tachiyomi.domain.work.model.WorkMetadata
import tachiyomi.i18n.MR
import tachiyomi.i18n.verse_discover_change_content_setting
import tachiyomi.i18n.verse_work_hidden_title
import tachiyomi.i18n.verse_work_similar
import tachiyomi.i18n.verse_work_tier_hidden
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

// Franchise, characters, and related sections for work pages.
//
// The franchise is ONE numbered chain: anime seasons/movies/OVAs and
// manga/manhwa/novel entries together in watch/read order, with the
// opened work marked "you are here" in place. Nothing franchise-related
// renders in a separate section. Every tap opens that work's page.
// Absent metadata simply hides the section; the rest of the page
// stays full.

/**
 * Whether the ALL content tier is active. Below ALL only literally
 * hentai/pornographic works hide (see [AdultPolicy]); mature, ecchi,
 * violent, 18+-rated, adult-tagged and unknown works stay visible
 * everywhere, so callers gate on an explicit verdict combined with
 * this flag, never on a provider adult flag alone.
 */
@Composable
fun rememberShowAdultContent(): Boolean {
    val sourcePreferences = remember { Injekt.get<SourcePreferences>() }
    val showAdult by sourcePreferences.animeNsfwVisibleChanges()
        .collectAsState(initial = sourcePreferences.animeNsfwVisible())
    return showAdult
}

/**
 * Whether the manga source's installed extension declares the NSFW
 * content warning. An NSFW source alone never hides a work; it only
 * completes [AdultPolicy]'s combination arm (strong tag or confirmed
 * provider adult flag on an NSFW source). Unknown sources (local,
 * uninstalled, id-throwing) read as not NSFW: unknown is allowed.
 */
@Composable
fun rememberMangaSourceIsNsfw(sourceId: Long): Boolean {
    val extensionManager = remember { Injekt.get<MangaExtensionManager>() }
    val extensions by extensionManager.installedExtensionsFlow.collectAsState()
    return extensions.any { extension ->
        extension.contentWarning == MangaContentWarning.NSFW &&
            extension.sources.any { source ->
                runCatching { source.id == sourceId }.getOrDefault(false)
            }
    }
}

/** Anime twin of [rememberMangaSourceIsNsfw]. */
@Composable
fun rememberAnimeSourceIsNsfw(sourceId: Long): Boolean {
    val extensionManager = remember { Injekt.get<AnimeExtensionManager>() }
    val extensions by extensionManager.installedExtensionsFlow.collectAsState()
    return extensions.any { extension ->
        extension.contentWarning == MangaContentWarning.NSFW &&
            extension.sources.any { source ->
                runCatching { source.id == sourceId }.getOrDefault(false)
            }
    }
}

/**
 * The masked page for an explicit hentai/pornographic work below the
 * ALL tier, mirroring WorkDetails' proven-adult state: neutral title,
 * no cover/banner/genres, no reading or watching actions — only the
 * tier card, whose Change action opens the content setting. Raising
 * the tier to ALL restores the full page in place.
 */
@Composable
fun WorkTierHiddenPage(navigateUp: () -> Unit) {
    var showTierDialog by rememberSaveable { mutableStateOf(false) }
    val hiddenTitle = stringResource(MR.strings.verse_work_hidden_title)
    Scaffold(
        topBar = {
            AppBar(
                titleContent = { AppBarTitle(hiddenTitle) },
                navigateUp = navigateUp,
            )
        },
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
        ) {
            WorkHeroHeader(
                title = hiddenTitle,
                type = null,
                coverModel = null,
                bannerModel = null,
                rating = null,
                year = null,
                statusText = null,
                formatText = null,
                countText = null,
                onCoverClick = null,
                compact = true,
            )
            WorkEmptyState(
                message = stringResource(MR.strings.verse_work_tier_hidden),
                actionLabel = stringResource(
                    MR.strings.verse_discover_change_content_setting,
                ),
                onAction = { showTierDialog = true },
                actionIcon = Icons.Outlined.Tune,
                icon = Icons.Outlined.Shield,
                primaryAction = true,
                centered = true,
            )
        }
    }
    if (showTierDialog) {
        ContentTierDialog(onDismiss = { showTierDialog = false })
    }
}

/** Identity key for deduping related works: AniList id, else normalized title. */
private fun RelatedWork.identityKey(): String =
    anilistId?.let { "anilist-$it" }
        ?: "title-${tachiyomi.domain.work.model.TitleNormalizer.normalize(title)}"

/**
 * Builds the single watch/read order across the whole franchise —
 * every relation kind (sequels, prequels, adaptations, side stories,
 * spin-offs, alternatives, summaries...) in one list, ordered by
 * [FranchiseOrder]: release year first, relation chronology for
 * same-year ties, opened work marked in place. No entry is split
 * into a separate manga/anime section.
 */
fun franchiseChain(
    metadata: WorkMetadata,
    showAdult: Boolean = false,
    selfTitle: String? = null,
    selfCoverUrl: String? = null,
    excludedNormalizedTitles: Set<String> = emptySet(),
): List<WorkFranchiseItem> {
    val selfKey = metadata.anilistId?.let { "anilist-$it" }
        ?: "title-${tachiyomi.domain.work.model.TitleNormalizer.normalize(metadata.title)}"
    // Related works stay visible below ALL unless explicit, and
    // RelatedWork carries no genres — a provider 18+ flag alone is
    // mature, not hentai, so nothing here can prove explicit and
    // nothing is filtered. Tapping one lands on its work page,
    // which masks only on an explicit metadata verdict.
    val chainMembers = metadata.related
        .filter { it.relation.isFranchise }
        .filter { related ->
            related.titleVariants.none {
                tachiyomi.domain.work.model.TitleNormalizer.normalize(it) in excludedNormalizedTitles
            }
        }
        // Same work listed twice (e.g. once as adaptation, once as
        // other): keep the chronologically strongest relation label.
        .sortedBy { FranchiseOrder.rank(it.relation) }
        .distinctBy { it.identityKey() }
        .distinctBy {
            // Provider duplicates with different ids: same normalized
            // title, type and year is the same entry. Seasons share a
            // title but differ by year, so they survive.
            "${tachiyomi.domain.work.model.TitleNormalizer.normalize(it.title)}|${it.type}|${it.year}"
        }
        .filter { it.identityKey() != selfKey }
    if (chainMembers.isEmpty()) return emptyList()

    val selfExplicitHidden = !showAdult &&
        AdultPolicy.isExplicitHentai(
            metadataGenres = metadata.genres,
            metadataIsAdult = metadata.isAdult,
            metadataConfidence = metadata.matchConfidence,
        )
    val useOpenedSelf = metadata.matchConfidence != 3 || selfExplicitHidden
    val self = WorkFranchiseItem(
        title = if (useOpenedSelf) selfTitle?.takeIf { it.isNotBlank() } ?: metadata.title else metadata.title,
        coverUrl = if (useOpenedSelf) selfCoverUrl ?: metadata.coverUrl else metadata.coverUrl,
        year = metadata.year,
        type = metadata.type,
        related = null,
    )
    val merged = chainMembers.map {
        WorkFranchiseItem(it.title, it.coverUrl, it.year, it.type, it)
    } + self
    return merged.sortedWith(
        compareBy<WorkFranchiseItem> {
            FranchiseOrder.effectiveYear(it.year, it.related?.relation, metadata.year)
        }
            .thenBy { FranchiseOrder.rank(it.related?.relation) }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title },
    )
}

@Composable
fun WorkFranchiseSection(
    metadata: WorkMetadata?,
    onFranchiseClick: (RelatedWork) -> Unit,
    modifier: Modifier = Modifier,
    selfTitle: String? = null,
    selfCoverUrl: String? = null,
    excludedNormalizedTitles: Set<String> = emptySet(),
) {
    if (metadata == null) return
    val showAdult = rememberShowAdultContent()
    // The chain is relation artwork of this work: for an explicit
    // hentai/pornographic work it hides entirely below ALL instead
    // of surfacing its sequels and prequels on the entry page.
    // A merely mature/18+ work keeps its chain.
    if (!showAdult &&
        AdultPolicy.isExplicitHentai(
            metadataGenres = metadata.genres,
            metadataIsAdult = metadata.isAdult,
            metadataConfidence = metadata.matchConfidence,
        )
    ) {
        return
    }
    WorkFranchiseStrip(
        items = franchiseChain(
            metadata,
            showAdult = showAdult,
            selfTitle = selfTitle,
            selfCoverUrl = selfCoverUrl,
            excludedNormalizedTitles = excludedNormalizedTitles,
        ),
        onClick = onFranchiseClick,
        modifier = modifier,
    )
}

@Composable
fun WorkCharactersSection(
    metadata: WorkMetadata?,
    modifier: Modifier = Modifier,
) {
    val showAdult = rememberShowAdultContent()
    if (metadata == null || metadata.characters.isEmpty()) return
    // Character portraits are provider artwork: for an explicit
    // hentai/pornographic work they hide entirely below ALL; a
    // mature/18+ work keeps its characters.
    if (!showAdult &&
        AdultPolicy.isExplicitHentai(
            metadataGenres = metadata.genres,
            metadataIsAdult = metadata.isAdult,
            metadataConfidence = metadata.matchConfidence,
        )
    ) {
        return
    }
    WorkCharactersRow(
        characters = metadata.characters,
        modifier = modifier,
    )
}

/**
 * Kept for call-site compatibility: related works and adaptations no
 * longer render in a separate section or banner — every franchise
 * entry lives in the one numbered [WorkFranchiseSection] chain.
 */
@Composable
fun WorkRelatedSection(
    metadata: WorkMetadata?,
    onRelatedClick: (RelatedWork) -> Unit,
    modifier: Modifier = Modifier,
    excludedNormalizedTitles: Set<String> = emptySet(),
) {
    // Intentionally empty: see WorkFranchiseSection.
}

@Composable
fun WorkSimilarSection(
    similarWorks: List<tachiyomi.domain.work.model.TrendingWork>,
    onWorkClick: (tachiyomi.domain.work.model.TrendingWork) -> Unit,
    modifier: Modifier = Modifier,
) {
    val showAdult = rememberShowAdultContent()
    val visible = remember(similarWorks, showAdult) {
        similarWorks
            // Similar works: unknown and mature/18+ stay visible
            // below ALL; only an explicit hentai/pornographic genre
            // tag hides one (no source/confidence context exists
            // here for AdultPolicy's combination arm).
            .filter { showAdult || !AdultPolicy.hasExplicitTag(it.genres) }
            .distinctBy { it.anilistId }
    }
    if (visible.isEmpty()) return
    Column(modifier = modifier) {
        WorkSectionHeader(
            title = tachiyomi.presentation.core.i18n.stringResource(
                tachiyomi.i18n.MR.strings.verse_work_similar,
            ),
        )
        androidx.compose.foundation.lazy.LazyRow(
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                horizontal = eu.kanade.presentation.theme.VerseSpacing.screen,
            ),
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(
                eu.kanade.presentation.theme.VerseSpacing.coverGap,
            ),
        ) {
            items(visible.size) { idx ->
                val work = visible[idx]
                eu.kanade.presentation.theme.components.CoverCard(
                    coverData = work.coverUrl,
                    title = work.title,
                    onClick = { onWorkClick(work) },
                    badge = workTypeLabel(work.type),
                    subtitle = work.averageScore?.takeIf { it > 0 }?.let { score ->
                        String.format(java.util.Locale.US, "★ %.1f", score / 10.0)
                    },
                    width = eu.kanade.presentation.theme.VerseCover.rowWidth,
                )
            }
        }
    }
}
