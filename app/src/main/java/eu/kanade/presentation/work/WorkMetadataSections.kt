package eu.kanade.presentation.work

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import eu.kanade.domain.source.service.SourcePreferences
import tachiyomi.domain.work.model.RelatedWork
import tachiyomi.domain.work.model.RelationKind
import tachiyomi.domain.work.model.WorkMetadata
import tachiyomi.i18n.verse_work_similar
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * Franchise, characters, and related sections for work pages.
 *
 * The franchise is one chain (prequels/parents → this work → sequels).
 * Chain members and the adaptation are excluded from the Related row so
 * nothing appears twice. Every tap opens that work's page. Absent metadata
 * simply hides the sections; the rest of the page stays full.
 */

private val franchiseChainKinds = setOf(
    RelationKind.PREQUEL,
    RelationKind.PARENT,
    RelationKind.SEQUEL,
    RelationKind.SIDE_STORY,
    RelationKind.SPIN_OFF,
    RelationKind.ADAPTATION,
)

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
 * Builds the watch/read order across the whole franchise:
 * prequels/parents -> this work -> sequels -> side stories -> spin-offs -> adaptations (manhwa/manga/anime),
 * breaking ties by release year so prequels are always ordered before sequels
 * even if released later in real-world chronology.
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
        .filter { it.relation in franchiseChainKinds }
        .filter { related ->
            related.titleVariants.none {
                tachiyomi.domain.work.model.TitleNormalizer.normalize(it) in excludedNormalizedTitles
            }
        }
        .distinctBy { it.identityKey() }
        .filter { it.identityKey() != selfKey }
    if (chainMembers.isEmpty()) return emptyList()

    fun relationRank(related: RelatedWork?): Int = when (related?.relation) {
        RelationKind.PREQUEL -> 0
        RelationKind.PARENT -> 1
        null -> 2
        RelationKind.SEQUEL -> 3
        RelationKind.SIDE_STORY -> 4
        RelationKind.SPIN_OFF -> 5
        RelationKind.ADAPTATION -> 6
        else -> 7
    }

    val useOpenedSelf = metadata.matchConfidence != 3 || (metadata.isAdult && !showAdult)
    val self = WorkFranchiseItem(
        title = if (useOpenedSelf) selfTitle?.takeIf { it.isNotBlank() } ?: metadata.title else metadata.title,
        coverUrl = if (useOpenedSelf) selfCoverUrl ?: metadata.coverUrl else metadata.coverUrl,
        year = metadata.year,
        related = null,
    )
    val merged = chainMembers.map { WorkFranchiseItem(it.title, it.coverUrl, it.year, it) } + self
    return merged.sortedWith(
        compareBy<WorkFranchiseItem> { relationRank(it.related) }
            .thenBy { it.year ?: metadata.year ?: Int.MAX_VALUE }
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

@Composable
fun WorkRelatedSection(
    metadata: WorkMetadata?,
    onRelatedClick: (RelatedWork) -> Unit,
    modifier: Modifier = Modifier,
    excludedNormalizedTitles: Set<String> = emptySet(),
) {
    if (metadata == null) return
    val showAdult = rememberShowAdultContent()
    // Related and adaptation rows are relation artwork of this
    // work: for a proven-adult work they follow the tier like the
    // banner and characters, hidden entirely below ALL. Filtering
    // each entry by its own flag is not enough — a non-adult
    // sequel's cover still advertises the adult work's franchise.
    if (metadata.isAdult && !showAdult) return
    // Provider entries the page already shows from another relation
    // source (the anime page's source relations) are dropped here, so
    // the same work never appears in two rows.
    val visible = metadata.related.filter { related ->
        related.titleVariants.none {
            tachiyomi.domain.work.model.TitleNormalizer.normalize(it) in excludedNormalizedTitles
        }
    }
    // Every adaptation stays reachable: the first gets the banner, the
    // rest join the related row. Nothing appears twice.
    val adaptations = visible
        .filter { (showAdult || !it.isAdult) && it.relation == RelationKind.ADAPTATION }
        .distinctBy { it.identityKey() }
    val adaptation = adaptations.firstOrNull()
    val related = visible.filter {
        (showAdult || !it.isAdult) && it.relation !in franchiseChainKinds
    }
        .distinctBy { it.identityKey() }
        .filter { it.identityKey() != adaptation?.identityKey() }
        .sortedBy { RelationKind.displayOrder.indexOf(it.relation) }
    if (related.isEmpty() && adaptation == null) return
    Column(modifier = modifier) {
        if (adaptation != null) {
            WorkAdaptationBanner(
                adaptation = adaptation,
                onClick = { onRelatedClick(adaptation) },
            )
        }
        WorkRelatedRow(
            related = related,
            onClick = onRelatedClick,
        )
    }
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
