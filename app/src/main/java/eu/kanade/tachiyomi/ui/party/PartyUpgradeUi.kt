package eu.kanade.tachiyomi.ui.party

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tachiyomi.domain.party.PartyLogic
import tachiyomi.i18n.MR
import tachiyomi.i18n.verse_party_auto_chapter
import tachiyomi.i18n.verse_party_auto_chapter_body
import tachiyomi.i18n.verse_party_chat_bubbles
import tachiyomi.i18n.verse_party_chat_mute
import tachiyomi.i18n.verse_party_chat_slow
import tachiyomi.i18n.verse_party_chat_slow_off
import tachiyomi.i18n.verse_party_chat_slow_seconds
import tachiyomi.i18n.verse_party_chat_unmute
import tachiyomi.i18n.verse_party_control_all
import tachiyomi.i18n.verse_party_control_host
import tachiyomi.i18n.verse_party_control_mode
import tachiyomi.i18n.verse_party_control_vote
import tachiyomi.i18n.verse_party_countdown_cancel
import tachiyomi.i18n.verse_party_countdown_starting
import tachiyomi.i18n.verse_party_host_settings
import tachiyomi.i18n.verse_party_queue_empty
import tachiyomi.i18n.verse_party_queue_next
import tachiyomi.i18n.verse_party_queue_pin
import tachiyomi.i18n.verse_party_queue_propose
import tachiyomi.i18n.verse_party_queue_proposed_by
import tachiyomi.i18n.verse_party_queue_remove
import tachiyomi.i18n.verse_party_queue_title
import tachiyomi.i18n.verse_party_queue_unpin
import tachiyomi.i18n.verse_party_queue_vote
import tachiyomi.i18n.verse_party_ready
import tachiyomi.i18n.verse_party_ready_count
import tachiyomi.i18n.verse_party_vote_approve
import tachiyomi.i18n.verse_party_vote_pending
import tachiyomi.i18n.verse_party_vote_reject
import tachiyomi.presentation.core.i18n.stringResource

/**
 * Floating party layer over reader/player: reactions rise and
 * fade over ~2s, optional chat bubbles stack bottom-start, and a
 * countdown (queue next / ready start) counts in server time
 * using the manager's clock offset. Pointer-transparent except
 * the countdown cancel button (host).
 */
@Composable
fun PartyFloatingOverlay(
    manager: PartyManager,
    modifier: Modifier = Modifier,
) {
    val state by manager.state.collectAsState()
    val adultAllowed by manager.adultAllowedFlow.collectAsState()
    val room = state.room?.takeIf { !it.isAdult || adultAllowed } ?: return
    val scope = rememberCoroutineScope()
    Box(modifier.fillMaxSize()) {
        // Floating reactions, bottom-end, rising + fading.
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 20.dp, bottom = 120.dp),
        ) {
            state.floatingReactions.forEach { item ->
                key(item.id) {
                    val rise = remember(item.id) { Animatable(0f) }
                    val fade = remember(item.id) { Animatable(1f) }
                    LaunchedEffect(item.id) {
                        launch { rise.animateTo(-140f, tween(2_000)) }
                        launch {
                            delay(1_200)
                            fade.animateTo(0f, tween(800))
                        }
                    }
                    val xJitter = ((item.id % 5) - 2).toInt() * 14
                    Text(
                        text = partyReactionEmoji(item.reaction),
                        fontSize = 30.sp,
                        modifier = Modifier
                            .offset(x = xJitter.dp, y = rise.value.dp)
                            .alpha(fade.value),
                    )
                }
            }
        }
        // Optional chat bubbles, bottom-start.
        if (state.chatBubblesEnabled && state.chatBubbles.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 14.dp, bottom = 120.dp)
                    .width(260.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                state.chatBubbles.forEach { bubble ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                            .copy(alpha = 0.92f),
                    ) {
                        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                            Text(
                                text = bubble.displayName,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = bubble.body,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 3,
                            )
                        }
                    }
                }
            }
        }
        // Countdown overlay in server time.
        state.countdown?.let { countdown ->
            var nowMs by remember(countdown.executeAt) {
                mutableLongStateOf(System.currentTimeMillis())
            }
            LaunchedEffect(countdown.executeAt) {
                while (true) {
                    nowMs = System.currentTimeMillis()
                    delay(100)
                }
            }
            val remainingMs = countdown.executeAt -
                (nowMs + state.clockOffsetMs)
            if (remainingMs > -500) {
                val seconds = ((remainingMs + 999) / 1000).coerceAtLeast(0)
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .background(
                            MaterialTheme.colorScheme.surfaceContainerHigh
                                .copy(alpha = 0.94f),
                            RoundedCornerShape(20.dp),
                        )
                        .padding(horizontal = 28.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    countdown.title?.takeIf { it.isNotBlank() }?.let { title ->
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                    Text(
                        text = stringResource(
                            MR.strings.verse_party_countdown_starting,
                            seconds.toInt(),
                        ),
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    if (manager.isHost(room)) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    runCatching { manager.cancelCountdown() }
                                }
                            },
                        ) {
                            Text(
                                stringResource(
                                    MR.strings.verse_party_countdown_cancel,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Up-next queue: propose, vote, host pin/remove/next. */
@Composable
fun PartyQueueSection(
    manager: PartyManager,
    onPropose: (() -> Unit)?,
    onError: (Throwable) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by manager.state.collectAsState()
    val room = state.room ?: return
    val scope = rememberCoroutineScope()
    Column(modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = stringResource(MR.strings.verse_party_queue_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            if (onPropose != null) {
                TextButton(onClick = onPropose) {
                    Text(stringResource(MR.strings.verse_party_queue_propose))
                }
            }
        }
        if (state.queue.isEmpty()) {
            Text(
                text = stringResource(MR.strings.verse_party_queue_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 240.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(state.queue, key = { it.id }) { item ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = item.title +
                                        if (item.pinned) " 📌" else "",
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                )
                                Text(
                                    text = partyPositionText(
                                        item.kind,
                                        item.chapter,
                                        0,
                                        0.0,
                                    ) + " · " + stringResource(
                                        MR.strings.verse_party_queue_proposed_by,
                                        item.proposedByName,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme
                                        .onSurfaceVariant,
                                )
                            }
                            FilterChip(
                                selected = item.votedByMe,
                                onClick = {
                                    scope.launch {
                                        runCatching {
                                            manager.queueAction("vote", item)
                                        }.onFailure(onError)
                                    }
                                },
                                label = {
                                    Text(
                                        stringResource(
                                            MR.strings.verse_party_queue_vote,
                                        ) + " " + item.votes,
                                    )
                                },
                            )
                        }
                        if (manager.isHost(room)) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                TextButton(
                                    onClick = {
                                        scope.launch {
                                            runCatching {
                                                manager.queueAction("pin", item)
                                            }.onFailure(onError)
                                        }
                                    },
                                ) {
                                    Text(
                                        stringResource(
                                            if (item.pinned) {
                                                MR.strings.verse_party_queue_unpin
                                            } else {
                                                MR.strings.verse_party_queue_pin
                                            },
                                        ),
                                    )
                                }
                                TextButton(
                                    onClick = {
                                        scope.launch {
                                            runCatching {
                                                manager.queueAction("remove", item)
                                            }.onFailure(onError)
                                        }
                                    },
                                ) {
                                    Text(
                                        stringResource(
                                            MR.strings.verse_party_queue_remove,
                                        ),
                                    )
                                }
                                TextButton(
                                    onClick = {
                                        scope.launch {
                                            runCatching {
                                                manager.queueNext(item)
                                            }.onFailure(onError)
                                        }
                                    },
                                ) {
                                    Text(
                                        stringResource(
                                            MR.strings.verse_party_queue_next,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Ready check row: toggle own ready, see who is ready. */
@Composable
fun PartyReadyRow(
    manager: PartyManager,
    onError: (Throwable) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by manager.state.collectAsState()
    if (state.room == null) return
    val scope = rememberCoroutineScope()
    val meReady = manager.myUserId in state.readyUserIds
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth(),
    ) {
        Text(
            text = stringResource(
                MR.strings.verse_party_ready_count,
                state.readyUserIds.size,
                state.members.size,
            ),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        FilterChip(
            selected = meReady,
            onClick = {
                scope.launch {
                    runCatching { manager.toggleReady() }.onFailure(onError)
                }
            },
            label = { Text(stringResource(MR.strings.verse_party_ready)) },
        )
    }
}

/** Pending control-vote banner (vote mode). */
@Composable
fun PartyVoteBanner(
    manager: PartyManager,
    onError: (Throwable) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by manager.state.collectAsState()
    val pending = state.pendingVote ?: return
    val scope = rememberCoroutineScope()
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(
                text = stringResource(
                    MR.strings.verse_party_vote_pending,
                    pending.displayName,
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        scope.launch {
                            runCatching { manager.castVote(true) }
                                .onFailure(onError)
                        }
                    },
                ) {
                    Text(stringResource(MR.strings.verse_party_vote_approve))
                }
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            runCatching { manager.castVote(false) }
                                .onFailure(onError)
                        }
                    },
                ) {
                    Text(stringResource(MR.strings.verse_party_vote_reject))
                }
            }
        }
    }
}

/**
 * Host settings sheet: control mode, auto chapter follow, chat
 * slow mode, per-member chat mute; plus the personal chat-bubbles
 * toggle (any member). Adult policy is not a setting here:
 * explicit-hentai rooms stay gated by the content tier.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PartyHostSettingsSheet(
    manager: PartyManager,
    onDismissRequest: () -> Unit,
    onError: (Throwable) -> Unit,
) {
    val state by manager.state.collectAsState()
    val room = state.room ?: return
    val scope = rememberCoroutineScope()
    val isHost = manager.isHost(room)
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        ) {
            Text(
                text = stringResource(MR.strings.verse_party_host_settings),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(16.dp))
            if (isHost) {
                Text(
                    text = stringResource(MR.strings.verse_party_control_mode),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        PartyLogic.CONTROL_HOST to
                            MR.strings.verse_party_control_host,
                        PartyLogic.CONTROL_ALL to
                            MR.strings.verse_party_control_all,
                        PartyLogic.CONTROL_VOTE to
                            MR.strings.verse_party_control_vote,
                    ).forEach { (mode, label) ->
                        FilterChip(
                            selected = room.controlMode == mode,
                            onClick = {
                                scope.launch {
                                    runCatching {
                                        manager.updateSettings(controlMode = mode)
                                    }.onFailure(onError)
                                }
                            },
                            label = { Text(stringResource(label)) },
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                PartyToggleRow(
                    title = stringResource(MR.strings.verse_party_auto_chapter),
                    body = stringResource(
                        MR.strings.verse_party_auto_chapter_body,
                    ),
                    checked = room.autoChapterFollow,
                    onCheckedChange = { enabled ->
                        scope.launch {
                            runCatching {
                                manager.updateSettings(autoChapterFollow = enabled)
                            }.onFailure(onError)
                        }
                    },
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = stringResource(MR.strings.verse_party_chat_slow),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0, 5, 10, 30).forEach { seconds ->
                        FilterChip(
                            selected = room.chatSlowSeconds == seconds,
                            onClick = {
                                scope.launch {
                                    runCatching {
                                        manager.updateSettings(
                                            chatSlowSeconds = seconds,
                                        )
                                    }.onFailure(onError)
                                }
                            },
                            label = {
                                Text(
                                    if (seconds == 0) {
                                        stringResource(
                                            MR.strings.verse_party_chat_slow_off,
                                        )
                                    } else {
                                        stringResource(
                                            MR.strings
                                                .verse_party_chat_slow_seconds,
                                            seconds,
                                        )
                                    },
                                )
                            },
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                state.members
                    .filter { it.userId != room.hostId }
                    .forEach { member ->
                        val muted = member.userId in room.chatMutedUserIds
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    scope.launch {
                                        runCatching {
                                            manager.updateSettings(
                                                muteUserId = member.userId,
                                                muted = !muted,
                                            )
                                        }.onFailure(onError)
                                    }
                                }
                                .padding(vertical = 6.dp),
                        ) {
                            Text(
                                text = member.displayName.ifBlank {
                                    member.username.orEmpty()
                                },
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = stringResource(
                                    if (muted) {
                                        MR.strings.verse_party_chat_unmute
                                    } else {
                                        MR.strings.verse_party_chat_mute
                                    },
                                ),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                Spacer(Modifier.height(12.dp))
            }
            PartyToggleRow(
                title = stringResource(MR.strings.verse_party_chat_bubbles),
                body = "",
                checked = state.chatBubblesEnabled,
                onCheckedChange = manager::setChatBubblesEnabled,
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}
