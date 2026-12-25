package eu.kanade.tachiyomi.ui.recap

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Login
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.theme.VerseRadius
import eu.kanade.presentation.theme.VerseSpacing
import eu.kanade.presentation.theme.components.VersePrimaryButton
import eu.kanade.presentation.theme.verseAccentTextColor
import eu.kanade.presentation.work.rememberShowAdultContent
import eu.kanade.tachiyomi.data.backend.VerseBackendConfig
import eu.kanade.tachiyomi.data.backend.VerseSignInResult
import kotlinx.coroutines.launch
import tachiyomi.domain.ai.VerseRecapLogic
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_cancel
import tachiyomi.i18n.verse_generic_error
import tachiyomi.i18n.verse_profile_sign_in_unavailable
import tachiyomi.i18n.verse_profile_signing_in
import tachiyomi.i18n.verse_recap_adult_blocked
import tachiyomi.i18n.verse_recap_ask_hint
import tachiyomi.i18n.verse_recap_ask_send
import tachiyomi.i18n.verse_recap_ask_title
import tachiyomi.i18n.verse_recap_asking
import tachiyomi.i18n.verse_recap_asks_remaining
import tachiyomi.i18n.verse_recap_boundary_chapter
import tachiyomi.i18n.verse_recap_boundary_episode
import tachiyomi.i18n.verse_recap_boundary_label
import tachiyomi.i18n.verse_recap_cached
import tachiyomi.i18n.verse_recap_characters
import tachiyomi.i18n.verse_recap_confidence_high
import tachiyomi.i18n.verse_recap_confidence_low
import tachiyomi.i18n.verse_recap_confidence_medium
import tachiyomi.i18n.verse_recap_confidence_unknown
import tachiyomi.i18n.verse_recap_daily_limit_body
import tachiyomi.i18n.verse_recap_daily_limit_title
import tachiyomi.i18n.verse_recap_disclaimer
import tachiyomi.i18n.verse_recap_feedback_spoiler
import tachiyomi.i18n.verse_recap_feedback_thanks
import tachiyomi.i18n.verse_recap_feedback_wrong
import tachiyomi.i18n.verse_recap_generate
import tachiyomi.i18n.verse_recap_generating
import tachiyomi.i18n.verse_recap_insufficient_body
import tachiyomi.i18n.verse_recap_insufficient_title
import tachiyomi.i18n.verse_recap_last_ended
import tachiyomi.i18n.verse_recap_length_full
import tachiyomi.i18n.verse_recap_length_short
import tachiyomi.i18n.verse_recap_loading_work
import tachiyomi.i18n.verse_recap_no_progress
import tachiyomi.i18n.verse_recap_open_threads
import tachiyomi.i18n.verse_recap_rate_limited
import tachiyomi.i18n.verse_recap_regenerate
import tachiyomi.i18n.verse_recap_remaining
import tachiyomi.i18n.verse_recap_retry
import tachiyomi.i18n.verse_recap_sign_in_body
import tachiyomi.i18n.verse_recap_spoiler_confirm_action
import tachiyomi.i18n.verse_recap_spoiler_confirm_body
import tachiyomi.i18n.verse_recap_spoiler_confirm_title
import tachiyomi.i18n.verse_recap_spoiler_refusal_label
import tachiyomi.i18n.verse_recap_story
import tachiyomi.i18n.verse_recap_suggested_last
import tachiyomi.i18n.verse_recap_suggested_threads
import tachiyomi.i18n.verse_recap_suggested_who
import tachiyomi.i18n.verse_recap_title
import tachiyomi.i18n.verse_recap_unavailable
import tachiyomi.i18n.verse_sign_in_google
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.text.DateFormat
import java.util.Date

/**
 * "Previously on" bottom sheet: spoiler boundary stepper, Short/Full
 * recap with confidence + disclaimer always visible, honest abstention /
 * limit / unavailable states, and spoiler-safe Q&A under the recap.
 * Lowering the boundary is free; raising it past finished progress asks
 * for explicit confirmation first.
 */
@Composable
fun RecapSheet(
    input: RecapWorkInput,
    onDismissRequest: () -> Unit,
) {
    val context = LocalContext.current
    val showAdult = rememberShowAdultContent()
    val model = remember(input.workKey, input.currentChapterNumber) {
        RecapSheetModel(initialInput = input, showAdult = showAdult, context = context)
    }
    DisposableEffect(model) {
        model.start()
        onDispose { model.close() }
    }
    val state by model.state.collectAsState()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var pendingBoundary by remember { mutableStateOf<Double?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 720.dp)
                .navigationBarsPadding()
                .padding(horizontal = VerseSpacing.screen),
            verticalArrangement = Arrangement.spacedBy(VerseSpacing.md),
        ) {
            item(key = "recap_header") {
                RecapHeader(
                    state = state,
                    onStep = { direction ->
                        val target = model.stepTarget(direction) ?: return@RecapHeader
                        if (VerseRecapLogic.needsSpoilerConfirm(
                                target,
                                state.progressBoundary,
                            )
                        ) {
                            pendingBoundary = target
                        } else {
                            model.applyBoundary(target)
                        }
                    },
                    onLength = model::setLength,
                )
            }

            item(key = "recap_body") {
                RecapBody(state = state, model = model)
            }

            if (state.phase == RecapPhase.RECAP || state.turns.isNotEmpty()) {
                item(key = "recap_ask") {
                    RecapAskSection(state = state, model = model)
                }
            }

            item(key = "recap_footer") {
                Spacer(modifier = Modifier.height(VerseSpacing.lg))
            }
        }
    }

    pendingBoundary?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingBoundary = null },
            title = { Text(stringResource(MR.strings.verse_recap_spoiler_confirm_title)) },
            text = {
                Text(
                    stringResource(
                        MR.strings.verse_recap_spoiler_confirm_body,
                        VerseRecapLogic.formatBoundary(target),
                        VerseRecapLogic.formatBoundary(state.progressBoundary ?: 0.0),
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingBoundary = null
                        model.applyBoundary(target)
                    },
                ) {
                    Text(stringResource(MR.strings.verse_recap_spoiler_confirm_action))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingBoundary = null }) {
                    Text(stringResource(MR.strings.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun RecapHeader(
    state: RecapSheetState,
    onStep: (Int) -> Unit,
    onLength: (String) -> Unit,
) {
    val boundaryText = VerseRecapLogic.formatBoundary(state.boundary)
    Column(verticalArrangement = Arrangement.spacedBy(VerseSpacing.sm)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Filled.AutoAwesome,
                contentDescription = null,
                tint = verseAccentTextColor(),
                modifier = Modifier.size(24.dp),
            )
            Spacer(modifier = Modifier.width(VerseSpacing.sm))
            Column {
                Text(
                    text = stringResource(MR.strings.verse_recap_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = state.input.title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (state.phase != RecapPhase.LOADING_WORK &&
            state.phase != RecapPhase.NO_PROGRESS &&
            state.phase != RecapPhase.ADULT_BLOCKED &&
            state.boundary > 0.0
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text(
                        text = stringResource(MR.strings.verse_recap_boundary_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = stringResource(
                            if (state.isEpisode) {
                                MR.strings.verse_recap_boundary_episode
                            } else {
                                MR.strings.verse_recap_boundary_chapter
                            },
                            boundaryText,
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { onStep(-1) }) {
                        Icon(Icons.Outlined.Remove, contentDescription = null)
                    }
                    IconButton(onClick = { onStep(1) }) {
                        Icon(Icons.Outlined.Add, contentDescription = null)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm)) {
                FilterChip(
                    selected = state.length == "short",
                    onClick = { onLength("short") },
                    label = { Text(stringResource(MR.strings.verse_recap_length_short)) },
                )
                FilterChip(
                    selected = state.length == "full",
                    onClick = { onLength("full") },
                    label = { Text(stringResource(MR.strings.verse_recap_length_full)) },
                )
            }
        }
    }
}

@Composable
private fun RecapBody(state: RecapSheetState, model: RecapSheetModel) {
    when (state.phase) {
        RecapPhase.LOADING_WORK -> RecapCentered {
            CircularProgressIndicator(color = verseAccentTextColor())
            Text(stringResource(MR.strings.verse_recap_loading_work))
        }

        RecapPhase.ADULT_BLOCKED -> RecapCentered {
            Text(
                text = stringResource(MR.strings.verse_recap_adult_blocked),
                textAlign = TextAlign.Center,
            )
        }

        RecapPhase.NO_PROGRESS -> RecapCentered {
            Text(
                text = stringResource(MR.strings.verse_recap_no_progress),
                textAlign = TextAlign.Center,
            )
        }

        RecapPhase.SIGN_IN -> RecapSignIn(model = model)

        RecapPhase.READY_TO_GENERATE -> Column(
            verticalArrangement = Arrangement.spacedBy(VerseSpacing.md),
        ) {
            state.recap?.let { RecapContent(state = state, model = model) }
            VersePrimaryButton(
                text = stringResource(
                    if (state.recap == null) {
                        MR.strings.verse_recap_generate
                    } else {
                        MR.strings.verse_recap_regenerate
                    },
                ),
                icon = Icons.Filled.AutoAwesome,
                onClick = model::generate,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        RecapPhase.GENERATING -> if (state.recap != null) {
            // Regenerating never blanks the recap already on screen.
            Column(verticalArrangement = Arrangement.spacedBy(VerseSpacing.md)) {
                RecapContent(state = state, model = model)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
                ) {
                    CircularProgressIndicator(
                        color = verseAccentTextColor(),
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                    )
                    Text(stringResource(MR.strings.verse_recap_generating))
                    TextButton(onClick = model::cancelGenerate) {
                        Text(stringResource(MR.strings.action_cancel))
                    }
                }
            }
        } else {
            RecapCentered {
                CircularProgressIndicator(color = verseAccentTextColor())
                Text(stringResource(MR.strings.verse_recap_generating))
                TextButton(onClick = model::cancelGenerate) {
                    Text(stringResource(MR.strings.action_cancel))
                }
            }
        }

        RecapPhase.RECAP -> Column(
            verticalArrangement = Arrangement.spacedBy(VerseSpacing.md),
        ) {
            state.errorBanner?.let { banner ->
                RecapErrorBanner(state = state, banner = banner, model = model)
            }
            RecapContent(state = state, model = model)
            if (state.stale) {
                // Length-only change: the server cache may answer
                // instantly; say so instead of implying a fresh charge.
                if (state.recapBoundary != null &&
                    VerseRecapLogic.normalizeNumber(state.recapBoundary) ==
                    VerseRecapLogic.normalizeNumber(state.boundary)
                ) {
                    AssistChip(
                        onClick = {},
                        label = { Text(stringResource(MR.strings.verse_recap_cached)) },
                    )
                }
                VersePrimaryButton(
                    text = stringResource(MR.strings.verse_recap_regenerate),
                    icon = Icons.Filled.AutoAwesome,
                    onClick = model::generate,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        RecapPhase.INSUFFICIENT -> RecapMessage(
            // Boundary 0 = unnumbered library: no chapter number may
            // be shown or sent, and retry cannot help.
            title = stringResource(
                if (state.boundary > 0.0) {
                    MR.strings.verse_recap_insufficient_title
                } else {
                    MR.strings.verse_recap_title
                },
            ),
            body = insufficientBodyText(state),
            onRetry = if (state.boundary > 0.0) model::generate else null,
        )

        RecapPhase.DAILY_LIMIT -> RecapMessage(
            title = stringResource(MR.strings.verse_recap_daily_limit_title),
            body = stringResource(
                MR.strings.verse_recap_daily_limit_body,
                formatResetTime(state.resetAtMs),
            ),
            onRetry = null,
        )

        RecapPhase.RATE_LIMITED -> RecapMessage(
            title = stringResource(MR.strings.verse_recap_title),
            body = stringResource(MR.strings.verse_recap_rate_limited),
            onRetry = model::generate,
        )

        // Malformed request: distinct state, no futile retry button.
        // Boundary/length changes in the header re-arm generation.
        RecapPhase.INVALID_REQUEST -> RecapMessage(
            title = stringResource(MR.strings.verse_generic_error),
            body = stringResource(MR.strings.verse_recap_unavailable),
            onRetry = null,
        )

        RecapPhase.UNAVAILABLE -> RecapMessage(
            title = stringResource(MR.strings.verse_recap_title),
            body = stringResource(MR.strings.verse_recap_unavailable),
            onRetry = model::generate,
        )
    }
}

@Composable
private fun RecapContent(state: RecapSheetState, model: RecapSheetModel) {
    val recap = state.recap ?: return
    Column(verticalArrangement = Arrangement.spacedBy(VerseSpacing.md)) {
        // Confidence, boundary and disclaimer are always shown with a recap.
        Row(
            horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AssistChip(
                onClick = {},
                label = {
                    Text(
                        stringResource(
                            when (state.confidence) {
                                VerseRecapLogic.Confidence.HIGH ->
                                    MR.strings.verse_recap_confidence_high

                                VerseRecapLogic.Confidence.MEDIUM ->
                                    MR.strings.verse_recap_confidence_medium

                                VerseRecapLogic.Confidence.LOW ->
                                    MR.strings.verse_recap_confidence_low

                                VerseRecapLogic.Confidence.UNKNOWN ->
                                    MR.strings.verse_recap_confidence_unknown
                            },
                        ),
                    )
                },
            )
            AssistChip(
                onClick = {},
                label = {
                    Text(
                        stringResource(
                            if (state.isEpisode) {
                                MR.strings.verse_recap_boundary_episode
                            } else {
                                MR.strings.verse_recap_boundary_chapter
                            },
                            VerseRecapLogic.formatBoundary(
                                state.recapBoundary ?: state.boundary,
                            ),
                        ),
                    )
                },
            )
            if (state.cached) {
                AssistChip(
                    onClick = {},
                    label = { Text(stringResource(MR.strings.verse_recap_cached)) },
                )
            }
        }

        if (recap.story.isNotBlank()) {
            RecapSection(title = stringResource(MR.strings.verse_recap_story)) {
                Text(recap.story, style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (recap.characters.isNotEmpty()) {
            RecapSection(title = stringResource(MR.strings.verse_recap_characters)) {
                recap.characters.forEach { character ->
                    Text(
                        text = if (character.note.isBlank()) {
                            character.name
                        } else {
                            "${character.name} — ${character.note}"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
        if (recap.openThreads.isNotEmpty()) {
            RecapSection(title = stringResource(MR.strings.verse_recap_open_threads)) {
                recap.openThreads.forEach { thread ->
                    Text("• $thread", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (recap.lastEndedWith.isNotBlank()) {
            RecapSection(title = stringResource(MR.strings.verse_recap_last_ended)) {
                Text(recap.lastEndedWith, style = MaterialTheme.typography.bodyMedium)
            }
        }

        Text(
            text = stringResource(
                MR.strings.verse_recap_disclaimer,
                VerseRecapLogic.formatBoundary(state.recapBoundary ?: state.boundary),
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        state.generationsRemaining?.let { remaining ->
            Text(
                text = stringResource(MR.strings.verse_recap_remaining, remaining),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        RecapFeedbackRow(
            cacheKey = state.cacheKey,
            boundary = state.recapBoundary ?: state.boundary,
            feedbackSent = state.feedbackSent,
            onFeedback = model::sendFeedback,
        )
    }
}

@Composable
private fun RecapSection(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(VerseSpacing.xs)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = verseAccentTextColor(),
        )
        content()
    }
}

@Composable
private fun RecapFeedbackRow(
    cacheKey: String?,
    boundary: Double,
    feedbackSent: Set<String>,
    onFeedback: (String?, String, Double) -> Unit,
) {
    if (cacheKey.isNullOrBlank()) return
    val wrongSent = "$cacheKey:wrong" in feedbackSent
    val spoilerSent = "$cacheKey:spoiler" in feedbackSent
    if (wrongSent || spoilerSent) {
        Text(
            text = stringResource(MR.strings.verse_recap_feedback_thanks),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    Row(horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm)) {
        AssistChip(
            onClick = { onFeedback(cacheKey, "wrong", boundary) },
            label = { Text(stringResource(MR.strings.verse_recap_feedback_wrong)) },
        )
        AssistChip(
            onClick = { onFeedback(cacheKey, "spoiler", boundary) },
            label = { Text(stringResource(MR.strings.verse_recap_feedback_spoiler)) },
        )
    }
}

@Composable
private fun RecapAskSection(state: RecapSheetState, model: RecapSheetModel) {
    var question by remember { mutableStateOf("") }
    // Only names evidenced in recap/dialogue/titles at the generated
    // boundary; metadata roles alone never suggest a character.
    val evidencedNames = state.visibleSuggestedNames
    Column(verticalArrangement = Arrangement.spacedBy(VerseSpacing.md)) {
        HorizontalDivider()
        Text(
            text = stringResource(MR.strings.verse_recap_ask_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )

        state.turns.forEach { turn ->
            Surface(
                shape = RoundedCornerShape(VerseRadius.card),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(VerseSpacing.md),
                    verticalArrangement = Arrangement.spacedBy(VerseSpacing.xs),
                ) {
                    Text(
                        text = turn.question,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (turn.spoilerRefusal) {
                        Text(
                            text = stringResource(
                                MR.strings.verse_recap_spoiler_refusal_label,
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = verseAccentTextColor(),
                        )
                    }
                    if (turn.answer.isNotBlank()) {
                        Text(turn.answer, style = MaterialTheme.typography.bodyMedium)
                    }
                    RecapFeedbackRow(
                        cacheKey = turn.cacheKey,
                        boundary = turn.boundary,
                        feedbackSent = state.feedbackSent,
                        onFeedback = model::sendFeedback,
                    )
                }
            }
        }

        state.askError?.let { error ->
            val errorText = when (error) {
                RecapPhase.INSUFFICIENT -> insufficientBodyText(state)

                RecapPhase.DAILY_LIMIT -> stringResource(
                    MR.strings.verse_recap_daily_limit_body,
                    formatResetTime(state.resetAtMs),
                )

                RecapPhase.RATE_LIMITED -> stringResource(MR.strings.verse_recap_rate_limited)

                RecapPhase.INVALID_REQUEST ->
                    stringResource(MR.strings.verse_generic_error)

                else -> stringResource(MR.strings.verse_recap_unavailable)
            }
            Text(
                text = errorText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm)) {
            items(evidencedNames) { name ->
                val label = stringResource(MR.strings.verse_recap_suggested_who, name)
                AssistChip(onClick = { model.ask(label) }, label = { Text(label) })
            }
            if (!state.isEpisode) {
                item {
                    val label = stringResource(MR.strings.verse_recap_suggested_last)
                    AssistChip(onClick = { model.ask(label) }, label = { Text(label) })
                }
            }
            item {
                val label = stringResource(MR.strings.verse_recap_suggested_threads)
                AssistChip(onClick = { model.ask(label) }, label = { Text(label) })
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
        ) {
            OutlinedTextField(
                value = question,
                onValueChange = { question = it.take(VerseRecapLogic.MAX_QUESTION_CHARS) },
                placeholder = {
                    Text(
                        stringResource(
                            if (state.isEpisode) {
                                MR.strings.verse_recap_boundary_episode
                            } else {
                                MR.strings.verse_recap_ask_hint
                            },
                            VerseRecapLogic.formatBoundary(state.boundary),
                        ),
                    )
                },
                enabled = !state.asking,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(VerseRadius.card),
            )
            if (state.asking) {
                CircularProgressIndicator(
                    color = verseAccentTextColor(),
                    modifier = Modifier.size(28.dp),
                    strokeWidth = 3.dp,
                )
                TextButton(onClick = model::cancelAsk) {
                    Text(stringResource(MR.strings.action_cancel))
                }
            } else {
                IconButton(
                    onClick = {
                        // Clear only when accepted: an early return
                        // (gate/backoff/sign-in) keeps the question.
                        if (model.ask(question)) question = ""
                    },
                    enabled = question.isNotBlank(),
                ) {
                    Icon(
                        Icons.Outlined.Send,
                        contentDescription = stringResource(MR.strings.verse_recap_ask_send),
                    )
                }
            }
        }
        if (state.asking) {
            Text(
                text = stringResource(MR.strings.verse_recap_asking),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        state.asksRemaining?.let { remaining ->
            Text(
                text = stringResource(MR.strings.verse_recap_asks_remaining, remaining),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun RecapSignIn(model: RecapSheetModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val backendConfig = remember { Injekt.get<VerseBackendConfig>() }
    var isSigningIn by remember { mutableStateOf(false) }
    var signInError by remember { mutableStateOf<String?>(null) }
    val unavailableError = stringResource(MR.strings.verse_profile_sign_in_unavailable)
    val genericError = stringResource(MR.strings.verse_generic_error)

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(VerseSpacing.md),
    ) {
        Text(
            text = stringResource(MR.strings.verse_recap_sign_in_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        signInError?.let { error ->
            Text(
                text = error,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
            )
        }
        if (isSigningIn) {
            CircularProgressIndicator(
                color = verseAccentTextColor(),
                modifier = Modifier.size(32.dp),
                strokeWidth = 3.dp,
            )
            Text(stringResource(MR.strings.verse_profile_signing_in))
        } else {
            VersePrimaryButton(
                text = stringResource(MR.strings.verse_sign_in_google),
                icon = Icons.Outlined.Login,
                enabled = backendConfig.isSignInConfigured,
                onClick = {
                    val activity = context.findRecapActivity()
                    if (activity == null || !backendConfig.isSignInConfigured) {
                        signInError = unavailableError
                        return@VersePrimaryButton
                    }
                    signInError = null
                    isSigningIn = true
                    scope.launch {
                        val result = try {
                            model.authManager.signIn(activity)
                        } finally {
                            isSigningIn = false
                        }
                        signInError = when (result) {
                            is VerseSignInResult.Success -> null

                            VerseSignInResult.Cancelled -> null

                            is VerseSignInResult.Failure ->
                                if (result.errorCode == "sign_in_not_configured") {
                                    unavailableError
                                } else {
                                    genericError
                                }
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            if (!backendConfig.isSignInConfigured) {
                Text(
                    text = unavailableError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun RecapCentered(content: @Composable () -> Unit) {
    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(VerseSpacing.md),
            modifier = Modifier.padding(vertical = VerseSpacing.xl),
        ) {
            content()
        }
    }
}

@Composable
private fun RecapMessage(title: String, body: String, onRetry: (() -> Unit)?) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (onRetry != null) {
            VersePrimaryButton(
                text = stringResource(MR.strings.verse_recap_retry),
                onClick = onRetry,
            )
        }
    }
}

/**
 * Error over a retained recap: the recap stays readable, the banner
 * explains and offers retry only where retry can help (never for a
 * malformed request or before the daily reset).
 */
@Composable
private fun RecapErrorBanner(state: RecapSheetState, banner: RecapPhase, model: RecapSheetModel) {
    val body = when (banner) {
        RecapPhase.INSUFFICIENT -> insufficientBodyText(state)

        RecapPhase.DAILY_LIMIT -> stringResource(
            MR.strings.verse_recap_daily_limit_body,
            formatResetTime(state.resetAtMs),
        )

        RecapPhase.RATE_LIMITED -> stringResource(MR.strings.verse_recap_rate_limited)

        RecapPhase.INVALID_REQUEST -> stringResource(MR.strings.verse_generic_error)

        else -> stringResource(MR.strings.verse_recap_unavailable)
    }
    Surface(
        shape = RoundedCornerShape(VerseRadius.card),
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(VerseSpacing.md),
            verticalArrangement = Arrangement.spacedBy(VerseSpacing.xs),
        ) {
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            if (banner == RecapPhase.RATE_LIMITED ||
                banner == RecapPhase.UNAVAILABLE ||
                banner == RecapPhase.INSUFFICIENT
            ) {
                TextButton(onClick = model::generate) {
                    Text(stringResource(MR.strings.verse_recap_retry))
                }
            }
        }
    }
}

/**
 * Insufficient-evidence body without inventing wording: unnumbered
 * works (boundary 0) get the plain insufficient title, anime reuses
 * the episode boundary string instead of chapter-worded body text.
 */
@Composable
private fun insufficientBodyText(state: RecapSheetState): String = when {
    state.boundary <= 0.0 ->
        stringResource(MR.strings.verse_recap_insufficient_title)

    state.isEpisode -> stringResource(
        MR.strings.verse_recap_boundary_episode,
        VerseRecapLogic.formatBoundary(state.boundary),
    )

    else -> stringResource(
        MR.strings.verse_recap_insufficient_body,
        VerseRecapLogic.formatBoundary(state.boundary),
    )
}

private fun formatResetTime(resetAtMs: Long): String {
    if (resetAtMs <= 0L) return ""
    // App locale for words, Western digits always (app rule): force
    // the latn numbering system onto the current locale.
    val appLocale = androidx.appcompat.app.AppCompatDelegate
        .getApplicationLocales().get(0) ?: java.util.Locale.getDefault()
    val westernDigits = try {
        java.util.Locale.Builder()
            .setLocale(appLocale)
            .setUnicodeLocaleKeyword("nu", "latn")
            .build()
    } catch (_: Exception) {
        java.util.Locale.US
    }
    return DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, westernDigits)
        .format(Date(resetAtMs))
}

private tailrec fun Context.findRecapActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findRecapActivity()
    else -> null
}
