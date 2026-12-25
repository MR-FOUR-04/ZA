package eu.kanade.presentation.work

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import eu.kanade.presentation.entries.components.ItemCover
import eu.kanade.presentation.theme.VerseRadius
import eu.kanade.presentation.theme.VerseSpacing
import eu.kanade.presentation.theme.components.VersePrimaryButton
import eu.kanade.presentation.theme.components.VerseSecondaryButton
import eu.kanade.presentation.theme.verseGoldTextColor
import tachiyomi.domain.work.AdultPolicy
import tachiyomi.domain.work.model.WorkMatchCandidate
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_retry
import tachiyomi.i18n.verse_manual_match_action
import tachiyomi.i18n.verse_manual_match_confirm_failed
import tachiyomi.i18n.verse_manual_match_confirming
import tachiyomi.i18n.verse_manual_match_explain
import tachiyomi.i18n.verse_manual_match_failed
import tachiyomi.i18n.verse_manual_match_no_results
import tachiyomi.i18n.verse_manual_match_none
import tachiyomi.i18n.verse_manual_match_search_action
import tachiyomi.i18n.verse_manual_match_search_hint
import tachiyomi.i18n.verse_manual_match_searching
import tachiyomi.i18n.verse_work_no_extra_info
import tachiyomi.presentation.core.components.material.TextButton
import tachiyomi.presentation.core.i18n.stringResource

/**
 * No-match prompt: automatic matching found nothing trustworthy, so
 * the page says so plainly and offers the manual picker. On entry
 * pages the primary action stays Read/Watch, so this action is
 * secondary. With [primary] it takes the gold primary style, full
 * width, for states where finding the title is the screen's one
 * recovery (the tier-hidden work page after no match); exactly
 * one gold action per state still holds, because the tier card's
 * action stays secondary there.
 */
@Composable
fun WorkManualMatchPrompt(
    onFindClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = VerseSpacing.xl, vertical = VerseSpacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(VerseSpacing.md),
    ) {
        Icon(
            imageVector = Icons.Outlined.Explore,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(48.dp),
        )
        Text(
            text = stringResource(MR.strings.verse_work_no_extra_info),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (primary) {
            VersePrimaryButton(
                text = stringResource(MR.strings.verse_manual_match_action),
                onClick = onFindClick,
                icon = Icons.Filled.Search,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            VerseSecondaryButton(
                text = stringResource(MR.strings.verse_manual_match_action),
                onClick = onFindClick,
                icon = Icons.Filled.Search,
            )
        }
    }
}

/**
 * Manual-match picker: AniList candidates for a title automatic
 * matching could not resolve. A candidate is only a suggestion —
 * identity begins at the user's tap, and nothing is stored before
 * it. Only literally hentai candidates (explicit genre tag) hide
 * below ALL; the broad provider adult flag, mature/ecchi works
 * and unknown verdicts stay visible (owner policy). While a
 * confirm saves, the rows lock, the tapped row shows progress,
 * and the dialog itself cannot be dismissed — back, outside tap,
 * and the dismiss button all wait — so the match is never applied
 * silently behind a dialog the user already closed; the outcome
 * (saved, or failed with a retry for the same tap) is always
 * seen. A failed save keeps the list up with that retry.
 */
@Composable
fun ManualMatchDialog(
    candidates: List<WorkMatchCandidate>?,
    loadFailed: Boolean,
    initialQuery: String,
    onCandidateClick: (WorkMatchCandidate) -> Unit,
    onSearchQuery: (String) -> Unit,
    onRetry: () -> Unit,
    onDismissRequest: () -> Unit,
    confirmingId: Long? = null,
    confirmFailed: Boolean = false,
    onConfirmRetry: () -> Unit = {},
    /**
     * True while the opened title itself is tier-hidden: the field
     * shows neutral text instead of the real title, but the search
     * behind it still runs on [initialQuery] until the user types
     * their own text, which then drives the search. A query the
     * user typed themselves is never masked (the caller passes
     * false once the query is theirs).
     */
    maskQuery: Boolean = false,
) {
    val showAdult = rememberShowAdultContent()
    val visibleCandidates = candidates?.filter { showAdult || !AdultPolicy.hasExplicitTag(it.genres) }
    // AniList indexes romaji/English/native titles, so a source title
    // in another script (e.g. Arabic) often finds nothing as-is. The
    // field lets the user search the name they know instead.
    var query by rememberSaveable(initialQuery, maskQuery) {
        mutableStateOf(if (maskQuery) "" else initialQuery)
    }
    // Masked until the first keystroke: the visible field stays
    // neutral while the search runs on the real title behind it.
    var edited by rememberSaveable(initialQuery, maskQuery) { mutableStateOf(false) }
    val confirming = confirmingId != null
    val submitSearch = {
        val effective = if (edited) query.trim() else initialQuery.trim()
        if (effective.isNotEmpty()) onSearchQuery(effective)
    }
    AlertDialog(
        // Locked while a confirm saves: dismissing mid-save would
        // apply the match silently with no outcome shown. The
        // caller dismisses programmatically once the save lands.
        onDismissRequest = { if (!confirming) onDismissRequest() },
        properties = DialogProperties(
            dismissOnBackPress = !confirming,
            dismissOnClickOutside = !confirming,
        ),
        title = { Text(text = stringResource(MR.strings.verse_manual_match_action)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(VerseSpacing.md)) {
                Text(
                    text = stringResource(MR.strings.verse_manual_match_explain),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = query,
                    onValueChange = {
                        query = it
                        edited = true
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    // Locked while a confirm saves: a new search
                    // mid-save would orphan the tap being saved.
                    enabled = !confirming,
                    placeholder = {
                        Text(text = stringResource(MR.strings.verse_manual_match_search_hint))
                    },
                    trailingIcon = {
                        // A blank query searches nothing, so the
                        // action says so by being unavailable instead
                        // of silently doing nothing on tap.
                        IconButton(
                            onClick = submitSearch,
                            // Unedited masked field: the search runs
                            // on the real title, so the action is
                            // available even with neutral text shown.
                            enabled = !confirming &&
                                (if (edited) query.isNotBlank() else initialQuery.isNotBlank()),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = stringResource(
                                    MR.strings.verse_manual_match_search_action,
                                ),
                            )
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { submitSearch() }),
                )
                when {
                    loadFailed -> Text(
                        text = stringResource(MR.strings.verse_manual_match_failed),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    visibleCandidates == null -> Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(VerseSpacing.md),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp))
                        Text(
                            text = stringResource(MR.strings.verse_manual_match_searching),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    visibleCandidates.isEmpty() -> Text(
                        text = stringResource(MR.strings.verse_manual_match_no_results),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    else -> Column(verticalArrangement = Arrangement.spacedBy(VerseSpacing.sm)) {
                        LazyColumn(
                            modifier = Modifier.heightIn(max = 420.dp),
                            verticalArrangement = Arrangement.spacedBy(VerseSpacing.xs),
                        ) {
                            items(visibleCandidates, key = { it.anilistId }) { candidate ->
                                ManualMatchCandidateRow(
                                    candidate = candidate,
                                    confirming = candidate.anilistId == confirmingId,
                                    enabled = !confirming,
                                    onClick = { onCandidateClick(candidate) },
                                )
                            }
                        }
                        if (confirmFailed) {
                            // Only the save failed, so the list stays
                            // up and the remedy retries the same tap.
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
                            ) {
                                Text(
                                    text = stringResource(
                                        MR.strings.verse_manual_match_confirm_failed,
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(
                                    colors = ButtonDefaults.textButtonColors(
                                        contentColor = verseGoldTextColor(),
                                    ),
                                    onClick = onConfirmRetry,
                                ) {
                                    Text(text = stringResource(MR.strings.action_retry))
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (loadFailed) {
                // Retry is the one primary action of the failed state.
                TextButton(
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = verseGoldTextColor(),
                    ),
                    onClick = onRetry,
                ) {
                    Text(text = stringResource(MR.strings.action_retry))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismissRequest, enabled = !confirming) {
                Text(text = stringResource(MR.strings.verse_manual_match_none))
            }
        },
    )
}

@Composable
private fun ManualMatchCandidateRow(
    candidate: WorkMatchCandidate,
    confirming: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val otherTitles = candidate.titleVariants
        .filter { it.isNotBlank() && !it.equals(candidate.title, ignoreCase = true) }
        .distinct()
        .take(2)
    val metaLine = listOfNotNull(
        candidate.year?.toString(),
        workFormatLabel(candidate.format),
    ).joinToString(" · ")
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(VerseRadius.cover))
            // One TalkBack stop for the whole row: descendants merge
            // into the button, and the cover carries no description
            // of its own, so it never lands as a separate stop
            // repeating the title beside it.
            .semantics(mergeDescendants = true) {}
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(VerseSpacing.sm),
    ) {
        Box(
            modifier = Modifier
                .width(48.dp)
                .clearAndSetSemantics {},
        ) {
            ItemCover.Book(data = candidate.coverUrl)
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = VerseSpacing.md),
            verticalArrangement = Arrangement.spacedBy(VerseSpacing.xs),
        ) {
            Text(
                text = candidate.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (otherTitles.isNotEmpty()) {
                Text(
                    text = otherTitles.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (metaLine.isNotBlank()) {
                Text(
                    text = metaLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (confirming) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(VerseSpacing.xs),
                modifier = Modifier.padding(start = VerseSpacing.sm),
            ) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp))
                Text(
                    text = stringResource(MR.strings.verse_manual_match_confirming),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
