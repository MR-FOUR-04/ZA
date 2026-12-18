package eu.kanade.tachiyomi.ui.work

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import coil3.compose.AsyncImage
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.util.Screen
import eu.kanade.presentation.work.WorkMetadataSections
import eu.kanade.presentation.work.workTypeLabel
import eu.kanade.tachiyomi.data.metadata.WorkMetadataService
import eu.kanade.tachiyomi.ui.browse.unified.UnifiedSearchScreen
import eu.kanade.tachiyomi.ui.library.unified.TypeBadge
import tachiyomi.domain.work.FranchiseOrder
import tachiyomi.domain.work.model.RelatedWork
import tachiyomi.domain.work.model.WorkMetadata
import tachiyomi.domain.work.model.WorkType
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * Details for a work known only from metadata (AniList trending /
 * recommendations). Verse hosts nothing: the primary action searches the
 * user's own sources for this title. Characters, related works, and the
 * franchise watch/read order come from AniList metadata.
 */
data class WorkDetailsScreen(
    val anilistId: Long?,
    val title: String,
    val type: WorkType,
    val coverUrl: String? = null,
    val year: Int? = null,
    val averageScore: Int? = null,
    val titleVariants: List<String> = emptyList(),
) : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        var metadata by remember { mutableStateOf<WorkMetadata?>(null) }
        var loading by remember { mutableStateOf(true) }

        LaunchedEffect(anilistId, title) {
            val service = Injekt.get<WorkMetadataService>()
            metadata = service.getMetadata(
                title = title,
                isAnime = type == WorkType.ANIME,
                anilistId = anilistId,
            )
            loading = false
        }

        val openInSources: (String, List<String>) -> Unit = { searchTitle, variants ->
            navigator.push(
                UnifiedSearchScreen(
                    initialQuery = searchTitle,
                    highlightTitles = variants.ifEmpty { listOf(searchTitle) },
                    autoOpenSingleExact = true,
                ),
            )
        }

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = title,
                    navigateUp = navigator::pop,
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { paddingValues ->
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
                contentPadding = PaddingValues(bottom = MaterialTheme.padding.large),
            ) {
                item(key = "hero") {
                    WorkHero(
                        title = metadata?.title ?: title,
                        type = metadata?.type ?: type,
                        coverUrl = metadata?.coverUrl ?: coverUrl,
                        year = metadata?.year ?: year,
                        averageScore = averageScore,
                    )
                }

                item(key = "find") {
                    Column(
                        modifier = Modifier.padding(
                            horizontal = MaterialTheme.padding.medium,
                            vertical = MaterialTheme.padding.small,
                        ),
                    ) {
                        Button(
                            onClick = {
                                openInSources(
                                    metadata?.title ?: title,
                                    metadata?.titleVariants ?: titleVariants,
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = stringResource(MR.strings.work_find_in_sources),
                                modifier = Modifier.padding(start = MaterialTheme.padding.small),
                            )
                        }
                        Text(
                            text = stringResource(MR.strings.work_metadata_source_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = MaterialTheme.padding.small),
                        )
                    }
                }

                if (loading) {
                    item(key = "loading") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(MaterialTheme.padding.large),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                }

                item(key = "sections") {
                    WorkMetadataSections(
                        metadata = metadata,
                        onRelatedClick = { related ->
                            openInSources(related.title, related.titleVariants)
                        },
                    )
                }

                val related = metadata?.related.orEmpty()
                if (related.isNotEmpty()) {
                    item(key = "order-title") {
                        Text(
                            text = stringResource(MR.strings.work_franchise_order),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(
                                horizontal = MaterialTheme.padding.medium,
                                vertical = MaterialTheme.padding.small,
                            ),
                        )
                    }
                    itemsIndexed(
                        items = FranchiseOrder.ordered(related),
                        key = { _, item -> "order-${item.anilistId ?: item.title}" },
                    ) { index, item ->
                        FranchiseOrderItem(
                            position = index + 1,
                            related = item,
                            onClick = { openInSources(item.title, item.titleVariants) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkHero(
    title: String,
    type: WorkType,
    coverUrl: String?,
    year: Int?,
    averageScore: Int?,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 10f),
    ) {
        AsyncImage(
            model = coverUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f)),
                    ),
                ),
        )
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(MaterialTheme.padding.medium),
            verticalAlignment = Alignment.Bottom,
        ) {
            AsyncImage(
                model = coverUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .width(92.dp)
                    .aspectRatio(2f / 3f)
                    .clip(RoundedCornerShape(8.dp)),
            )
            Spacer(modifier = Modifier.width(MaterialTheme.padding.medium))
            Column {
                TypeBadge(type = type)
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = Color.White,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 4.dp),
                ) {
                    if (year != null) {
                        Text(
                            text = year.toString(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.85f),
                        )
                    }
                    if (averageScore != null) {
                        Icon(
                            imageVector = Icons.Filled.Star,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(MR.strings.work_score_percent, averageScore),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.85f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FranchiseOrderItem(
    position: Int,
    related: RelatedWork,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(
                horizontal = MaterialTheme.padding.medium,
                vertical = MaterialTheme.padding.small,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = position.toString(),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onPrimary,
            )
        }
        Spacer(modifier = Modifier.width(MaterialTheme.padding.medium))
        AsyncImage(
            model = related.coverUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .width(40.dp)
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(6.dp)),
        )
        Spacer(modifier = Modifier.width(MaterialTheme.padding.medium))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = related.title,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = buildString {
                    append(workTypeLabel(related.type))
                    related.year?.let { append(" · $it") }
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
