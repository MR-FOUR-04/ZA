package eu.kanade.presentation.work

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import eu.kanade.tachiyomi.data.backend.VerseWorkRatingState
import tachiyomi.domain.backend.model.CreateListRequest
import tachiyomi.domain.backend.model.VerseListResponse
import tachiyomi.domain.backend.model.VerseReactions
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource

/**
 * Verse ratings + lists section for details screens.
 *
 * Shows the Verse aggregate (AniList stats as fallback) whenever the
 * backend is configured; rating and list controls appear only when
 * signed in. Signed-out users see no sign-in prompt here — sign-in
 * lives in Profile only.
 */
@Composable
fun VerseSocialSection(
    ratingState: VerseWorkRatingState?,
    isSignedIn: Boolean,
    lists: List<VerseListResponse>,
    onRate: (score: Int?, reaction: String?) -> Unit,
    onAddToList: (listId: String) -> Unit,
    onCreateListAndAdd: (title: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (ratingState == null) return
    val hasAnything = ratingState.displayAverage != null || isSignedIn
    if (!hasAnything) return

    var showListDialog by remember { mutableStateOf(false) }
    var selectedScore by remember(ratingState.myScore) { mutableStateOf(ratingState.myScore) }
    var selectedReaction by remember(ratingState.myReaction) {
        mutableStateOf(ratingState.myReaction)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = MaterialTheme.padding.medium),
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
    ) {
        Text(
            text = stringResource(MR.strings.verse_ratings),
            style = MaterialTheme.typography.titleMedium,
        )
        ratingState.displayAverage?.let { average ->
            val label = if (ratingState.hasVerseRatings) {
                stringResource(
                    MR.strings.verse_rating_average,
                    "%.1f".format(average),
                    ratingState.aggregate?.count ?: 0,
                )
            } else {
                stringResource(MR.strings.verse_rating_anilist, "%.1f".format(average))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (isSignedIn) {
            Text(
                text = stringResource(MR.strings.verse_rate_this),
                style = MaterialTheme.typography.labelLarge,
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall)) {
                items((1..10).toList()) { score ->
                    FilterChip(
                        selected = selectedScore == score,
                        onClick = {
                            selectedScore = if (selectedScore == score) null else score
                            onRate(selectedScore, selectedReaction)
                        },
                        label = { Text(score.toString()) },
                    )
                }
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall)) {
                items(VerseReactions.all) { reaction ->
                    FilterChip(
                        selected = selectedReaction == reaction,
                        onClick = {
                            selectedReaction = if (selectedReaction == reaction) null else reaction
                            onRate(selectedScore, selectedReaction)
                        },
                        label = { Text(reactionLabel(reaction)) },
                    )
                }
            }
            OutlinedButton(
                onClick = { showListDialog = true },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(MR.strings.verse_add_to_list))
            }
        }
    }

    if (showListDialog) {
        AddToListDialog(
            lists = lists,
            onDismiss = { showListDialog = false },
            onAdd = { listId ->
                showListDialog = false
                onAddToList(listId)
            },
            onCreateAndAdd = { title ->
                showListDialog = false
                onCreateListAndAdd(title)
            },
        )
    }
}

@Composable
private fun reactionLabel(reaction: String): String = when (reaction) {
    VerseReactions.LOVE -> stringResource(MR.strings.verse_reaction_love)
    VerseReactions.LIKE -> stringResource(MR.strings.verse_reaction_like)
    VerseReactions.FIRE -> stringResource(MR.strings.verse_reaction_fire)
    VerseReactions.CRY -> stringResource(MR.strings.verse_reaction_cry)
    VerseReactions.MEH -> stringResource(MR.strings.verse_reaction_meh)
    VerseReactions.DISLIKE -> stringResource(MR.strings.verse_reaction_dislike)
    else -> reaction
}

@Composable
private fun AddToListDialog(
    lists: List<VerseListResponse>,
    onDismiss: () -> Unit,
    onAdd: (listId: String) -> Unit,
    onCreateAndAdd: (title: String) -> Unit,
) {
    var newTitle by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(MR.strings.verse_add_to_list)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small)) {
                if (lists.isEmpty()) {
                    Text(
                        text = stringResource(MR.strings.verse_no_lists_yet),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                lists.forEach { listResponse ->
                    ListItem(
                        headlineContent = { Text(listResponse.list.title) },
                        supportingContent = {
                            Text(
                                text = if (listResponse.list.visibility ==
                                    CreateListRequest.VISIBILITY_PRIVATE
                                ) {
                                    stringResource(MR.strings.verse_list_private)
                                } else {
                                    stringResource(MR.strings.verse_list_public)
                                },
                            )
                        },
                    )
                    Button(
                        onClick = { onAdd(listResponse.list.id) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(MR.strings.verse_add_to_list))
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                ) {
                    OutlinedTextField(
                        value = newTitle,
                        onValueChange = { newTitle = it },
                        label = { Text(stringResource(MR.strings.verse_list_title_hint)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        onClick = { onCreateAndAdd(newTitle) },
                        enabled = newTitle.isNotBlank(),
                    ) {
                        Text(stringResource(MR.strings.verse_create_list))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(MR.strings.verse_cancel))
            }
        },
    )
}
