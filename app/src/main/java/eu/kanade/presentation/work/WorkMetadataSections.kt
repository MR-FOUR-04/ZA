package eu.kanade.presentation.work

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import tachiyomi.domain.work.model.RelatedWork
import tachiyomi.domain.work.model.RelationKind
import tachiyomi.domain.work.model.WorkCharacter
import tachiyomi.domain.work.model.WorkMetadata
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource

/**
 * Characters + related (franchise) sections for details screens (phase 7).
 * Renders nothing when metadata is absent, so details screens degrade
 * silently when AniList/Jikan have no match.
 */
@Composable
fun WorkMetadataSections(
    metadata: WorkMetadata?,
    onRelatedClick: (RelatedWork) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (metadata == null) return
    if (metadata.characters.isEmpty() && metadata.related.isEmpty()) return

    Column(modifier = modifier.fillMaxWidth()) {
        if (metadata.characters.isNotEmpty()) {
            SectionTitle(stringResource(MR.strings.work_characters))
            LazyRow(
                contentPadding = PaddingValues(horizontal = MaterialTheme.padding.medium),
                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
            ) {
                items(metadata.characters) { character ->
                    CharacterItem(character)
                }
            }
            Spacer(Modifier.height(MaterialTheme.padding.medium))
        }

        if (metadata.related.isNotEmpty()) {
            SectionTitle(stringResource(MR.strings.work_related))
            metadata.adaptation?.let { adaptation ->
                Text(
                    text = stringResource(
                        MR.strings.work_also_available_as,
                        workTypeLabel(adaptation.type),
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .padding(horizontal = MaterialTheme.padding.medium)
                        .clickable { onRelatedClick(adaptation) }
                        .padding(vertical = MaterialTheme.padding.extraSmall),
                )
            }
            LazyRow(
                contentPadding = PaddingValues(horizontal = MaterialTheme.padding.medium),
                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
            ) {
                items(metadata.related) { related ->
                    RelatedItem(
                        related = related,
                        onClick = { onRelatedClick(related) },
                    )
                }
            }
            Spacer(Modifier.height(MaterialTheme.padding.medium))
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(
            horizontal = MaterialTheme.padding.medium,
            vertical = MaterialTheme.padding.small,
        ),
    )
}

@Composable
private fun CharacterItem(character: WorkCharacter) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.width(72.dp),
    ) {
        AsyncImage(
            model = character.imageUrl,
            contentDescription = character.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape),
        )
        Spacer(Modifier.height(MaterialTheme.padding.extraSmall))
        Text(
            text = character.name,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        character.role?.let { role ->
            Text(
                text = role.lowercase().replaceFirstChar { it.uppercase() },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun RelatedItem(
    related: RelatedWork,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(112.dp)
            .clickable(onClick = onClick),
    ) {
        AsyncImage(
            model = related.coverUrl,
            contentDescription = related.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(8.dp)),
        )
        Spacer(Modifier.height(MaterialTheme.padding.extraSmall))
        Text(
            text = related.title,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WorkTypeBadge(related.type)
            val formatYear = listOfNotNull(related.format, related.year?.toString())
                .joinToString(" · ")
            if (formatYear.isNotEmpty()) {
                Text(
                    text = formatYear,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
        Text(
            text = relationLabel(related.relation),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun relationLabel(relation: RelationKind): String = when (relation) {
    RelationKind.SEQUEL -> stringResource(MR.strings.work_relation_sequel)
    RelationKind.PREQUEL -> stringResource(MR.strings.work_relation_prequel)
    RelationKind.ADAPTATION -> stringResource(MR.strings.work_relation_adaptation)
    RelationKind.SIDE_STORY -> stringResource(MR.strings.work_relation_side_story)
    RelationKind.SPIN_OFF -> stringResource(MR.strings.work_relation_spin_off)
    RelationKind.ALTERNATIVE -> stringResource(MR.strings.work_relation_alternative)
    RelationKind.PARENT -> stringResource(MR.strings.work_relation_parent)
    RelationKind.CHARACTER -> stringResource(MR.strings.work_relation_character)
    RelationKind.SUMMARY -> stringResource(MR.strings.work_relation_summary)
    RelationKind.OTHER -> stringResource(MR.strings.work_relation_other)
}
