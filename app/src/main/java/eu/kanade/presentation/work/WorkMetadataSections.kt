package eu.kanade.presentation.work

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import eu.kanade.domain.source.service.SourcePreferences
import tachiyomi.domain.work.FranchiseOrder
import tachiyomi.domain.work.model.RelatedWork
import tachiyomi.domain.work.model.WorkMetadata
import tachiyomi.i18n.verse_work_similar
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
 * Adult works from provider metadata are discovery, so they follow the
 * content tier exactly like sources: visible only at the ALL tier.
 * Unknown adult flags fail closed in the data layer.
 */
@Composable
fun rememberShowAdultContent(): Boolean {
    val sourcePreferences = remember { Injekt.get<SourcePreferences>() }
    val showAdult by sourcePreferences.animeNsfwVisibleChanges()
        .collectAsState(initial = sourcePreferences.animeNsfwVisible())
    return showAdult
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
    val chainMembers = metadata.related
        .filter { showAdult || !it.isAdult }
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

    val useOpenedSelf = metadata.matchConfidence != 3 || (metadata.isAdult && !showAdult)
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
    // The chain is relation artwork of this work: for a
    // proven-adult work it follows the tier like the banner and
    // characters, hidden entirely below ALL instead of surfacing
    // the adult work's sequels and prequels on its entry page.
    if (metadata.isAdult && !showAdult) return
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
    // Character portraits are provider artwork: for an adult work
    // they follow the content tier exactly like the banner, hidden
    // entirely below ALL instead of surfacing through this section.
    if (metadata.isAdult && !showAdult) return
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
            .filter { showAdult || !it.isAdult }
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
