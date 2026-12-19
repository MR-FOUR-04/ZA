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
import androidx.compose.material3.TextButton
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
import tachiyomi.domain.backend.model.VerseReactions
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
import tachiyomi.i18n.verse_reaction_cry
import tachiyomi.i18n.verse_reaction_dislike
import tachiyomi.i18n.verse_reaction_fire
import tachiyomi.i18n.verse_reaction_like
import tachiyomi.i18n.verse_reaction_love
import tachiyomi.i18n.verse_reaction_meh
import tachiyomi.i18n.verse_work_average_rating
import tachiyomi.i18n.verse_work_be_first
import tachiyomi.i18n.verse_work_list_visibility
import tachiyomi.i18n.verse_work_ratings_count
import tachiyomi.i18n.verse_work_ratings_load_failed
import tachiyomi.i18n.verse_work_ratings_summary
import tachiyomi.i18n.verse_work_ratings_unavailable
import tachiyomi.i18n.verse_work_reaction_count
import tachiyomi.i18n.verse_work_sign_in
import tachiyomi.i18n.verse_work_sign_in_prompt
import tachiyomi.i18n.verse_work_tap_again_remove
import tachiyomi.i18n.verse_work_verse_average
import tachiyomi.i18n.verse_work_your_rating
import tachiyomi.i18n.verse_work_your_reaction
import tachiyomi.presentation.core.i18n.stringResource

/**
 * Verse ratings and lists for work pages, rebuilt beginner-safe.
 *
 * While ratings load, only a skeleton shows — no controls for anyone, so
 * signed-in users never see a sign-in prompt flash and signed-out users
 * never see live rating chips. Signed out: one plain sentence and one
 * Sign in button. Signed in: labeled rating controls driven directly by
 * [ratingState] (the owner updates it optimistically and rolls back on
 * failure). Averages always carry their provenance label. Gold appears
 * only on the rating star and the selected chips (active state).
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
    /**
     * False when this work has no confident identity to attach ratings
     * to: the section shows an honest unavailable state and offers no
     * writes at all.
     */
    ratingsAvailable: Boolean = true,
    /**
     * True when ratings are unavailable but re-running identity
     * resolution may find an id (a Jikan-only identity, or a failed
     * metadata lookup): the unavailable state then offers Retry.
     */
    ratingsRetryable: Boolean = false,
    /**
     * True when ratings are unavailable because the metadata lookup
     * itself failed — a transient failure, not a resolved no-match:
     * the unavailable state then uses load-failure copy instead of
     * the terminal "not available for this title", with or without
     * this section's own Retry (a screen whose error state already
     * offers Retry keeps that single Retry and still gets honest
     * transient copy here). A resolved identity without an AniList
     * id (Jikan-only) and a true no-match keep the terminal copy.
     */
    ratingsLoadFailed: Boolean = false,
    onRetryRatings: () -> Unit = {},
    /**
     * Incremented by the caller every time a metadata/social
     * load lands, including landings whose values equal the
     * previous state. Retry feedback settles on it: a retry
     * during a provider cooldown fails fast and republishes
     * state equal to what was already shown, so effect keys on
     * the values alone never move and the button would wedge
     * disabled until the safety timeout.
     */
    loadGeneration: Int = 0,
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

                // A stale aggregate predates the just-saved
                // rating (its refetch failed): the Verse
                // average and reaction counts must not
                // present as current while it rides along.
                // The saved chip below stays — it is the
                // truth — and the AniList fallback still
                // shows under its own label; the owner's
                // background refetch restores the Verse
                // numbers.
                val aggregateStale = ratingState.aggregateStale
                val verseAverage = ratingState.aggregate?.average
                val verseCount = ratingState.aggregate?.count ?: 0
                val anilistAverage = ratingState.anilistStats?.averageScore
                when {
                    !aggregateStale && ratingState.hasVerseRatings && verseAverage != null -> {
                        RatingSummary(
                            text = stringResource(
                                MR.strings.verse_work_ratings_summary,
                                formatWorkRating(verseAverage),
                                verseCount,
                            ),
                            suffix = stringResource(MR.strings.verse_work_verse_average),
                        )
                    }

                    !aggregateStale && ratingState.hasVerseRatings -> {
                        // Ratings exist but no average was reported: show the
                        // count, never a fabricated 0.0.
                        RatingSummary(
                            text = stringResource(MR.strings.verse_work_ratings_count, verseCount),
                            suffix = stringResource(MR.strings.verse_work_verse_average),
                        )
                    }

                    anilistAverage != null -> {
                        RatingSummary(
                            text = stringResource(
                                MR.strings.verse_rating_anilist,
                                formatWorkRating(anilistAverage / 10.0),
                            ),
                        )
                    }

                    aggregateStale -> {
                        // Stale with no AniList fallback: say
                        // nothing about the average rather
                        // than "be the first" over ratings
                        // that exist. The refetch restores
                        // the summary.
                    }

                    else -> {
                        Text(
                            text = stringResource(MR.strings.verse_work_be_first),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                val reactionCounts = (
                    if (aggregateStale) {
                        emptyMap()
                    } else {
                        ratingState.aggregate?.reactions.orEmpty()
                    }
                    )
                    .filterValues { it > 0 }
                    .entries
                    .sortedByDescending { it.value }
                if (reactionCounts.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(VerseSpacing.xs),
                        verticalArrangement = Arrangement.spacedBy(VerseSpacing.xs),
                    ) {
                        reactionCounts.forEach { (reaction, count) ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                shape = RoundedCornerShape(VerseRadius.pill),
                            ) {
                                Text(
                                    text = stringResource(
                                        MR.strings.verse_work_reaction_count,
                                        reactionLabel(reaction),
                                        count,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(
                                        horizontal = VerseSpacing.md,
                                        vertical = VerseSpacing.xs,
                                    ),
                                )
                            }
                        }
                    }
                }

                if (!isSignedIn) {
                    Text(
                        text = stringResource(MR.strings.verse_work_sign_in_prompt),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    VerseSecondaryButton(
                        text = stringResource(MR.strings.verse_work_sign_in),
                        onClick = onSignInClick,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Text(
                        text = stringResource(MR.strings.verse_work_your_rating),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    FlowRow(
                        maxItemsInEachRow = 5,
                        horizontalArrangement = Arrangement.spacedBy(VerseSpacing.xs),
                        verticalArrangement = Arrangement.spacedBy(VerseSpacing.xs),
                    ) {
                        (1..10).forEach { score ->
                            VerseRatingChip(
                                selected = ratingState.myScore == score,
                                label = score.toString(),
                                onClick = {
                                    onRate(
                                        if (ratingState.myScore == score) null else score,
                                        ratingState.myReaction,
                                    )
                                },
                            )
                        }
                    }
                    Text(
                        text = stringResource(MR.strings.verse_work_your_reaction),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(VerseSpacing.xs),
                        verticalArrangement = Arrangement.spacedBy(VerseSpacing.xs),
                    ) {
                        VerseReactions.all.forEach { reaction ->
                            VerseRatingChip(
                                selected = ratingState.myReaction == reaction,
                                label = reactionLabel(reaction),
                                onClick = {
                                    onRate(
                                        ratingState.myScore,
                                        if (ratingState.myReaction == reaction) null else reaction,
                                    )
                                },
                            )
                        }
                    }
                    if (ratingState.myScore != null || ratingState.myReaction != null) {
                        Text(
                            text = stringResource(MR.strings.verse_work_tap_again_remove),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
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
