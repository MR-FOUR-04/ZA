package eu.kanade.presentation.work

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.PlaylistAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.theme.VerseRadius
import eu.kanade.presentation.theme.VerseSpacing
import eu.kanade.presentation.theme.components.VersePrimaryButton
import eu.kanade.presentation.theme.components.VerseSecondaryButton
import eu.kanade.presentation.theme.verseGoldTextColor
import eu.kanade.presentation.theme.verseShimmer
import eu.kanade.tachiyomi.data.backend.VerseWorkRatingState
import kotlinx.coroutines.delay
import tachiyomi.domain.backend.model.CreateListRequest
import tachiyomi.domain.backend.model.VerseListResponse
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_retry
import tachiyomi.i18n.loading
import tachiyomi.i18n.verse_add_to_list
import tachiyomi.i18n.verse_cancel
import tachiyomi.i18n.verse_create_list
import tachiyomi.i18n.verse_list_private
import tachiyomi.i18n.verse_list_public
import tachiyomi.i18n.verse_list_title_hint
import tachiyomi.i18n.verse_no_lists_yet
import tachiyomi.i18n.verse_rating_anilist
import tachiyomi.i18n.verse_ratings
import tachiyomi.i18n.verse_work_average_rating
import tachiyomi.i18n.verse_work_list_visibility
import tachiyomi.i18n.verse_work_rating_mal
import tachiyomi.i18n.verse_work_ratings_load_failed
import tachiyomi.i18n.verse_work_ratings_unavailable
import tachiyomi.presentation.core.components.material.TextButton
import tachiyomi.presentation.core.i18n.stringResource

/**
 * Global ratings (AniList / MyAnimeList) and custom lists for work pages.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VerseSocialSection(
    ratingState: VerseWorkRatingState?,
    isSignedIn: Boolean,
    lists: List<VerseListResponse>,
    onRate: (score: Int?, reaction: String?) -> Unit,
    onAddToList: (listId: String) -> Unit,
    onCreateListAndAdd: (title: String, visibility: String) -> Unit,
    modifier: Modifier = Modifier,
    onSignInClick: () -> Unit = {},
    ratingsAvailable: Boolean = true,
    ratingsRetryable: Boolean = false,
    ratingsLoadFailed: Boolean = false,
    onRetryRatings: () -> Unit = {},
    loadGeneration: Int = 0,
    globalScore: Int? = null,
    globalScoreIsMal: Boolean = false,
) {
    // Saveable: rotation keeps the add-to-list dialog (and the
    // retry feedback below) instead of dropping the user back to
    // the page mid-task.
    var showListDialog by rememberSaveable { mutableStateOf(false) }
    // The dialog writes against the identity the rating state
    // is keyed to. When that keying clears (a new identity is
    // resolving), an already-open dialog stays open but
    // switches to its checking state — skeleton, no tappable
    // writes — instead of vanishing mid-task and taking the
    // typed create-list title with it. It becomes tappable
    // again only when a rating state lands for the resolved
    // identity, and the owner's tap-time guards still refuse
    // any write the current identity does not own. A
    // terminally unavailable identity (resolved with no
    // confident id) shows the honest unavailable state in
    // the dialog instead of an endless skeleton.
    val dialogChecking = ratingState == null && ratingsAvailable
    val dialogUnavailable = !ratingsAvailable
    // Transient retry feedback, generation-driven: each Retry
    // tap takes the next retry generation, and the button stays
    // disabled with progress until that generation settles —
    // when the caller's load generation moves (the retry
    // landed, even with equal values) or the section's inputs
    // move. The timeout only guards a caller that never
    // republishes, so the button can never wedge.
    var retryGeneration by rememberSaveable { mutableIntStateOf(0) }
    var settledRetryGeneration by rememberSaveable { mutableIntStateOf(0) }
    val retrying = retryGeneration > settledRetryGeneration
    LaunchedEffect(loadGeneration, ratingState, ratingsAvailable, ratingsRetryable, ratingsLoadFailed) {
        settledRetryGeneration = retryGeneration
    }
    LaunchedEffect(retryGeneration) {
        if (retryGeneration > 0) {
            delay(RETRY_FEEDBACK_TIMEOUT_MS)
            settledRetryGeneration = retryGeneration
        }
    }
    val onRetry: () -> Unit = {
        retryGeneration++
        onRetryRatings()
    }

    Column(modifier = modifier.fillMaxWidth()) {
        WorkSectionHeader(title = stringResource(MR.strings.verse_ratings))
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(VerseRadius.card),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = VerseSpacing.screen),
        ) {
            Column(
                modifier = Modifier.padding(VerseSpacing.screen),
                verticalArrangement = Arrangement.spacedBy(VerseSpacing.md),
            ) {
                if (!ratingsAvailable) {
                    // Transient metadata failure reads as a load
                    // failure; only a resolved no-match (or an
                    // identity with no AniList id) is terminal.
                    Text(
                        text = stringResource(
                            if (ratingsLoadFailed) {
                                MR.strings.verse_work_ratings_load_failed
                            } else {
                                MR.strings.verse_work_ratings_unavailable
                            },
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (ratingsRetryable) {
                        SocialRetryButton(retrying = retrying, onRetry = onRetry)
                    }
                    return@Column
                }

                if (ratingState == null) {
                    // Loading: skeleton lines only, no controls at all.
                    // The shimmer carries no text, so the container
                    // announces the loading state to TalkBack instead
                    // of leaving the header alone on screen.
                    val loadingDescription = stringResource(MR.strings.loading)
                    Column(
                        verticalArrangement = Arrangement.spacedBy(VerseSpacing.md),
                        modifier = Modifier.semantics {
                            contentDescription = loadingDescription
                        },
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.55f)
                                .height(22.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .verseShimmer(),
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.8f)
                                .height(14.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .verseShimmer(),
                        )
                    }
                    return@Column
                }

                if (ratingState.loadFailed) {
                    // A failed fetch is not an empty work: say so and
                    // offer the one recovery that can help. This is
                    // the transient state, so it keeps temporal
                    // load-failure copy; the unavailable copy above
                    // is for works ratings do not exist for.
                    Text(
                        text = stringResource(MR.strings.verse_work_ratings_load_failed),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    SocialRetryButton(retrying = retrying, onRetry = onRetry)
                    return@Column
                }

                // Show global ratings (AniList / MyAnimeList) instead of
                // lonely per-user Verse self-ratings or reactions.
                val anilistAverage = ratingState.anilistStats?.averageScore
                val effectiveGlobalScore = globalScore ?: anilistAverage
                val showMalLabel = globalScore != null && globalScoreIsMal
                when {
                    effectiveGlobalScore != null && showMalLabel -> {
                        RatingSummary(
                            text = formatWorkRating(effectiveGlobalScore / 10.0),
                            suffix = stringResource(MR.strings.verse_work_rating_mal),
                        )
                    }

                    effectiveGlobalScore != null -> {
                        RatingSummary(
                            text = stringResource(
                                MR.strings.verse_rating_anilist,
                                formatWorkRating(effectiveGlobalScore / 10.0),
                            ),
                        )
                    }

                    else -> {
                        Text(
                            text = stringResource(MR.strings.verse_work_ratings_unavailable),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                if (isSignedIn) {
                    VerseSecondaryButton(
                        text = stringResource(MR.strings.verse_add_to_list),
                        onClick = { showListDialog = true },
                        icon = Icons.Outlined.PlaylistAdd,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }

    if (showListDialog) {
        AddToListDialog(
            lists = lists,
            checking = dialogChecking,
            unavailable = dialogUnavailable,
            unavailableLoadFailed = ratingsLoadFailed,
            onDismiss = { showListDialog = false },
            onAdd = { listId ->
                showListDialog = false
                onAddToList(listId)
            },
            onCreateAndAdd = { title, visibility ->
                showListDialog = false
                onCreateListAndAdd(title, visibility)
            },
        )
    }
}

/**
 * Retry with transient feedback: while a retry runs the button
 * disables and a progress indicator shows beside it, so a tap
 * during a provider cooldown never looks dead. [retrying]
 * clears when the retry's generation settles (see the section's
 * load-generation discipline).
 */
@Composable
private fun SocialRetryButton(
    retrying: Boolean,
    onRetry: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
        modifier = Modifier.fillMaxWidth(),
    ) {
        VerseSecondaryButton(
            text = stringResource(MR.strings.action_retry),
            onClick = onRetry,
            enabled = !retrying,
            modifier = Modifier.weight(1f),
        )
        if (retrying) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp))
        }
    }
}

/** Rating chip: Navy Raised at rest, gold fill when selected (DESIGN.md §4). */
@Composable
private fun VerseRatingChip(
    selected: Boolean,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            // No line cap: a chip label is real content
            // and must never lose glyphs to an ellipsis;
            // long labels wrap and the chip grows.
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
            )
        },
        colors = FilterChipDefaults.filterChipColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            labelColor = MaterialTheme.colorScheme.onSurface,
            selectedContainerColor = MaterialTheme.colorScheme.primary,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
        ),
        modifier = modifier.heightIn(min = 48.dp),
    )
}

@Composable
private fun RatingSummary(
    text: String,
    suffix: String? = null,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
    ) {
        Icon(
            imageVector = Icons.Filled.Star,
            contentDescription = stringResource(MR.strings.verse_work_average_rating),
            tint = verseGoldTextColor(),
            modifier = Modifier.size(22.dp),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (suffix != null) {
            Text(
                text = suffix,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddToListDialog(
    lists: List<VerseListResponse>,
    onDismiss: () -> Unit,
    onAdd: (listId: String) -> Unit,
    onCreateAndAdd: (title: String, visibility: String) -> Unit,
    /**
     * True while the page's identity is re-resolving (the
     * rating keying cleared under an open dialog): the list
     * area shows the checking skeleton and no write is
     * tappable, but the dialog — and the typed create-list
     * title in its saveable state — survives until the
     * identity lands.
     */
    checking: Boolean = false,
    /**
     * True when the identity resolved without a confident id:
     * the dialog shows the honest unavailable state (writes
     * disabled, typed title still preserved) until the user
     * dismisses it, instead of vanishing or skeletoning
     * forever.
     */
    unavailable: Boolean = false,
    /**
     * True when [unavailable] is a transient metadata failure:
     * the dialog uses load-failure copy, matching the section.
     */
    unavailableLoadFailed: Boolean = false,
) {
    // Saveable: rotation (and an identity re-resolve under
    // the open dialog) keeps the typed title and chosen
    // visibility instead of resetting the dialog mid-entry.
    var newTitle by rememberSaveable { mutableStateOf("") }
    // Private by default: a new list is never silently public.
    var visibility by rememberSaveable { mutableStateOf(CreateListRequest.VISIBILITY_PRIVATE) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            // At large font scales on short screens the
            // titleLarge title wraps to two tall lines and
            // starves the text slot; the compact title keeps
            // the create action reachable there. Everywhere
            // else the dialog keeps its standard title.
            val compactTitle = LocalConfiguration.current.screenHeightDp <= 640 &&
                LocalDensity.current.fontScale > 1.5f
            Text(
                text = stringResource(MR.strings.verse_add_to_list),
                style = if (compactTitle) {
                    MaterialTheme.typography.titleSmall
                } else {
                    MaterialTheme.typography.titleLarge
                },
            )
        },
        text = {
            // The dialog text slot bounds this Column to a
            // finite height but does not scroll it, so the
            // column scrolls itself: every row, the field,
            // and Create stay reachable at any slot height
            // or font scale instead of being clipped past
            // the slot bound, and small content wraps
            // without phantom scroll. Nothing in the
            // column truncates: the visibility label and
            // the chip labels wrap, and the field hint
            // rides in supportingText, which wraps too.
            // When the slot is short at a large font scale
            // the column compacts its spacing only.
            // TalkBack order follows the column: list,
            // label, chips, field, Create; Cancel sits in
            // the button row outside the slot and is
            // always reachable.
            BoxWithConstraints {
                val compact = maxHeight < 500.dp &&
                    LocalDensity.current.fontScale > 1f
                val dialogWidth = maxWidth
                Column(
                    modifier = Modifier.verticalScroll(
                        rememberSaveable(saver = ScrollState.Saver) { ScrollState(0) },
                    ),
                    verticalArrangement = Arrangement.spacedBy(
                        if (compact) VerseSpacing.xs else VerseSpacing.md,
                    ),
                ) {
                    if (unavailable) {
                        Text(
                            text = stringResource(
                                if (unavailableLoadFailed) {
                                    MR.strings.verse_work_ratings_load_failed
                                } else {
                                    MR.strings.verse_work_ratings_unavailable
                                },
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else if (checking) {
                        // Checking: skeleton rows only, mirroring
                        // the section's loading state. Typing a
                        // new list title below stays possible —
                        // it is preserved — but nothing writes
                        // until the identity resolves. The shimmer
                        // carries no text, so the container
                        // announces the loading state to TalkBack.
                        val loadingDescription = stringResource(MR.strings.loading)
                        Column(
                            verticalArrangement = Arrangement.spacedBy(VerseSpacing.md),
                            modifier = Modifier.semantics {
                                contentDescription = loadingDescription
                            },
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.7f)
                                    .height(20.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .verseShimmer(),
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.5f)
                                    .height(20.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .verseShimmer(),
                            )
                        }
                    } else if (lists.isEmpty()) {
                        Text(
                            text = stringResource(MR.strings.verse_no_lists_yet),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        // Plain rows inside the scroll column:
                        // every list title wraps in full and
                        // stays readable by scrolling, never
                        // squeezed into a slit viewport.
                        Column {
                            lists.forEach { listResponse ->
                                ListItem(
                                    headlineContent = { Text(text = listResponse.list.title) },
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
                                    modifier = Modifier.clickable(role = Role.Button) {
                                        onAdd(listResponse.list.id)
                                    },
                                )
                            }
                        }
                    }
                    Text(
                        text = stringResource(MR.strings.verse_work_list_visibility),
                        style = if (compact) {
                            MaterialTheme.typography.bodyMedium
                        } else {
                            MaterialTheme.typography.titleMedium
                        },
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(VerseSpacing.xs),
                        verticalArrangement = Arrangement.spacedBy(VerseSpacing.xs),
                    ) {
                        VerseRatingChip(
                            selected = visibility == CreateListRequest.VISIBILITY_PRIVATE,
                            label = stringResource(MR.strings.verse_list_private),
                            onClick = { visibility = CreateListRequest.VISIBILITY_PRIVATE },
                        )
                        VerseRatingChip(
                            selected = visibility == CreateListRequest.VISIBILITY_PUBLIC,
                            label = stringResource(MR.strings.verse_list_public),
                            onClick = { visibility = CreateListRequest.VISIBILITY_PUBLIC },
                        )
                    }
                    // The create button's label wraps to three
                    // lines before ellipsizing, so beside the
                    // field it claims most of a narrow dialog:
                    // ported text-fit arithmetic puts the field
                    // under 120dp at 320/360dp widths and at
                    // fontScale 2.0 in every locale family
                    // (negative in the longest-label locales).
                    // Stack the button under the field wherever
                    // the dialog is narrow or the font is
                    // scaled; side by side survives only where
                    // both keep their width.
                    // The hint rides in supportingText,
                    // which wraps under the field: as the
                    // field label it truncated to one line
                    // at narrow widths and large font
                    // scales.
                    val stacked = dialogWidth < 400.dp ||
                        LocalDensity.current.fontScale > 1f
                    if (stacked) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(
                                if (compact) VerseSpacing.xs else VerseSpacing.sm,
                            ),
                        ) {
                            OutlinedTextField(
                                value = newTitle,
                                onValueChange = { newTitle = it },
                                supportingText = {
                                    Text(
                                        text = stringResource(
                                            MR.strings.verse_list_title_hint,
                                        ),
                                    )
                                },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            VersePrimaryButton(
                                text = stringResource(MR.strings.verse_create_list),
                                onClick = { onCreateAndAdd(newTitle, visibility) },
                                enabled = newTitle.isNotBlank() && !checking && !unavailable,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    } else {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedTextField(
                                value = newTitle,
                                onValueChange = { newTitle = it },
                                supportingText = {
                                    Text(
                                        text = stringResource(
                                            MR.strings.verse_list_title_hint,
                                        ),
                                    )
                                },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            VersePrimaryButton(
                                text = stringResource(MR.strings.verse_create_list),
                                onClick = { onCreateAndAdd(newTitle, visibility) },
                                enabled = newTitle.isNotBlank() && !checking && !unavailable,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                colors = ButtonDefaults.textButtonColors(contentColor = verseGoldTextColor()),
                onClick = onDismiss,
            ) {
                Text(text = stringResource(MR.strings.verse_cancel))
            }
        },
    )
}

/** Safety bound on retry feedback if a caller never republishes state. */
private const val RETRY_FEEDBACK_TIMEOUT_MS = 20_000L
