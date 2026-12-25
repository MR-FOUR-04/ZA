package eu.kanade.tachiyomi.ui.party

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tachiyomi.domain.party.PartyLogic
import tachiyomi.domain.party.PartyMessage
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_cancel
import tachiyomi.i18n.verse_panel_block
import tachiyomi.i18n.verse_panel_blocked
import tachiyomi.i18n.verse_panel_report
import tachiyomi.i18n.verse_panel_report_abuse
import tachiyomi.i18n.verse_panel_report_other
import tachiyomi.i18n.verse_panel_report_spam
import tachiyomi.i18n.verse_panel_report_spoiler
import tachiyomi.i18n.verse_panel_report_title
import tachiyomi.i18n.verse_panel_reported
import tachiyomi.i18n.verse_party_chat_delete
import tachiyomi.i18n.verse_party_chat_deleted
import tachiyomi.i18n.verse_party_chat_edit
import tachiyomi.i18n.verse_party_chat_edited
import tachiyomi.i18n.verse_party_chat_hint
import tachiyomi.i18n.verse_party_chat_load_older
import tachiyomi.i18n.verse_party_chat_muted
import tachiyomi.i18n.verse_party_chat_pin
import tachiyomi.i18n.verse_party_chat_pinned
import tachiyomi.i18n.verse_party_chat_react
import tachiyomi.i18n.verse_party_chat_reply
import tachiyomi.i18n.verse_party_chat_replying_to
import tachiyomi.i18n.verse_party_chat_slow_wait
import tachiyomi.i18n.verse_party_chat_title
import tachiyomi.i18n.verse_party_chat_typing
import tachiyomi.i18n.verse_party_chat_typing_many
import tachiyomi.i18n.verse_party_chat_unpin
import tachiyomi.i18n.verse_party_held_message
import tachiyomi.presentation.core.i18n.stringResource

/**
 * Professional party chat: typing indicator, reply quotes,
 * per-message reactions, pinned banner, slow mode + host mute,
 * own edit/delete, history pagination, @mention highlight.
 * Safety filters stay server-side (moderation in every app
 * language, held messages, block/report) — this layer only
 * renders verdicts; blocked users hide locally at once.
 * Adult policy: explicit-hentai rooms are gated by tier in the
 * manager/sheet before this ever renders.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PartyChatPro(
    manager: PartyManager,
    modifier: Modifier = Modifier,
    onError: (Throwable) -> Unit,
) {
    val state by manager.state.collectAsState()
    val room = state.room ?: return
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val visible = state.messages.filter { it.userId !in state.blockedUserIds }
    val listState = rememberLazyListState()
    var menuTarget by remember { mutableStateOf<PartyMessage?>(null) }
    var reportTarget by remember { mutableStateOf<PartyMessage?>(null) }
    var replyTarget by remember { mutableStateOf<PartyMessage?>(null) }
    var editTarget by remember { mutableStateOf<PartyMessage?>(null) }
    var draft by remember { mutableStateOf("") }
    var lastSentMs by remember { mutableLongStateOf(0L) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val myName = state.members.firstOrNull { it.userId == manager.myUserId }
        ?.let { it.displayName.ifBlank { it.username.orEmpty() } }
        .orEmpty()
    val muted = manager.myUserId in room.chatMutedUserIds
    val slowWaitSeconds = if (room.chatSlowSeconds > 0 &&
        lastSentMs > 0L && !manager.isHost(room)
    ) {
        ((room.chatSlowSeconds * 1000L - (nowMs - lastSentMs) + 999) / 1000)
            .coerceAtLeast(0L)
    } else {
        0L
    }

    DisposableEffect(Unit) {
        manager.setChatOpen(true)
        onDispose {
            manager.setChatOpen(false)
            manager.sendTyping(false)
        }
    }
    LaunchedEffect(visible.lastOrNull()?.seq) {
        if (visible.isNotEmpty()) {
            listState.animateScrollToItem(visible.lastIndex)
        }
    }
    LaunchedEffect(slowWaitSeconds > 0) {
        while (slowWaitSeconds > 0) {
            delay(250)
            nowMs = System.currentTimeMillis()
        }
    }

    Column(modifier) {
        Text(
            text = stringResource(MR.strings.verse_party_chat_title) +
                if (state.unreadCount > 0) " (${state.unreadCount})" else "",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        // Pinned banner.
        val pinned = visible.firstOrNull {
            it.pinned || it.seq == room.pinnedMessageSeq
        } ?: state.pinnedMessage?.takeIf {
            it.seq == room.pinnedMessageSeq &&
                it.userId !in state.blockedUserIds
        }
        if (pinned != null && !pinned.deleted) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.secondaryContainer)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(
                    text = "📌 " + stringResource(
                        MR.strings.verse_party_chat_pinned,
                    ) + ": " + pinned.body,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    modifier = Modifier.weight(1f),
                )
                if (manager.isHost(room)) {
                    IconButton(
                        onClick = {
                            scope.launch {
                                runCatching {
                                    manager.pinMessage(pinned.seq, false)
                                }.onFailure(onError)
                            }
                        },
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = null)
                    }
                }
            }
        }
        if (state.chatHasMoreHistory && visible.isNotEmpty()) {
            TextButton(
                onClick = {
                    scope.launch {
                        runCatching { manager.loadOlderChat() }
                            .onFailure(onError)
                    }
                },
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) {
                Text(stringResource(MR.strings.verse_party_chat_load_older))
            }
        }
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(visible, key = { it.seq }) { message ->
                val mine = message.mine || message.userId == manager.myUserId
                Box {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (mine) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainer
                                },
                            )
                            .combinedClickable(
                                onClick = {},
                                onLongClick = { menuTarget = message },
                            )
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = message.displayName.ifBlank {
                                message.username.orEmpty()
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                        )
                        if (message.replyBody != null && !message.deleted) {
                            Text(
                                text = "↩ " +
                                    (message.replyDisplayName.orEmpty()) +
                                    ": " + message.replyBody,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                                maxLines = 2,
                                modifier = Modifier
                                    .padding(top = 2.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(
                                        MaterialTheme.colorScheme
                                            .surfaceContainerHigh,
                                    )
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                        if (message.deleted) {
                            Text(
                                text = stringResource(
                                    MR.strings.verse_party_chat_deleted,
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                fontStyle = FontStyle.Italic,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                            )
                        } else {
                            Text(
                                text = mentionAnnotated(message.body, myName),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        if ((message.editedAt ?: 0L) > 0L && !message.deleted) {
                            Text(
                                text = stringResource(
                                    MR.strings.verse_party_chat_edited,
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                            )
                        }
                        if (message.held) {
                            Text(
                                text = stringResource(
                                    MR.strings.verse_party_held_message,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        val reactionEntries = message.reactionCounts
                            .filterValues { it > 0 }
                        if (reactionEntries.isNotEmpty()) {
                            Row(
                                horizontalArrangement =
                                Arrangement.spacedBy(4.dp),
                                modifier = Modifier.padding(top = 4.dp),
                            ) {
                                reactionEntries.forEach { (code, count) ->
                                    FilterChip(
                                        selected = code in message.myReactions,
                                        onClick = {
                                            scope.launch {
                                                runCatching {
                                                    manager.reactToMessage(
                                                        message.seq,
                                                        code,
                                                    )
                                                }.onFailure(onError)
                                            }
                                        },
                                        label = {
                                            Text(
                                                partyReactionEmoji(code) +
                                                    " " + count,
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    }
                    DropdownMenu(
                        expanded = menuTarget?.seq == message.seq,
                        onDismissRequest = { menuTarget = null },
                    ) {
                        if (!message.deleted) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(
                                            MR.strings.verse_party_chat_reply,
                                        ),
                                    )
                                },
                                onClick = {
                                    menuTarget = null
                                    replyTarget = message
                                    editTarget = null
                                },
                            )
                            PartyLogic.REACTION_CODES.forEach { code ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            stringResource(
                                                MR.strings
                                                    .verse_party_chat_react,
                                            ) + " " + partyReactionEmoji(code),
                                        )
                                    },
                                    onClick = {
                                        menuTarget = null
                                        scope.launch {
                                            runCatching {
                                                manager.reactToMessage(
                                                    message.seq,
                                                    code,
                                                )
                                            }.onFailure(onError)
                                        }
                                    },
                                )
                            }
                            if (mine) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            stringResource(
                                                MR.strings
                                                    .verse_party_chat_edit,
                                            ),
                                        )
                                    },
                                    onClick = {
                                        menuTarget = null
                                        editTarget = message
                                        replyTarget = null
                                        draft = message.body
                                    },
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            stringResource(
                                                MR.strings
                                                    .verse_party_chat_delete,
                                            ),
                                        )
                                    },
                                    onClick = {
                                        menuTarget = null
                                        scope.launch {
                                            runCatching {
                                                manager.deleteChat(message.seq)
                                            }.onFailure(onError)
                                        }
                                    },
                                )
                            }
                            if (manager.isHost(room)) {
                                val isPinned = message.pinned ||
                                    message.seq == room.pinnedMessageSeq
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            stringResource(
                                                if (isPinned) {
                                                    MR.strings
                                                        .verse_party_chat_unpin
                                                } else {
                                                    MR.strings
                                                        .verse_party_chat_pin
                                                },
                                            ),
                                        )
                                    },
                                    onClick = {
                                        menuTarget = null
                                        scope.launch {
                                            runCatching {
                                                manager.pinMessage(
                                                    message.seq,
                                                    !isPinned,
                                                )
                                            }.onFailure(onError)
                                        }
                                    },
                                )
                            }
                        }
                        if (!mine) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(
                                            MR.strings.verse_panel_block,
                                        ),
                                    )
                                },
                                onClick = {
                                    menuTarget = null
                                    scope.launch {
                                        runCatching {
                                            manager.blockUser(message.userId)
                                        }.onSuccess {
                                            context.toast(
                                                MR.strings.verse_panel_blocked,
                                            )
                                        }.onFailure(onError)
                                    }
                                },
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(
                                            MR.strings.verse_panel_report,
                                        ),
                                    )
                                },
                                onClick = {
                                    menuTarget = null
                                    reportTarget = message
                                },
                            )
                        }
                    }
                }
            }
        }
        // Typing indicator.
        if (state.typingNames.isNotEmpty()) {
            Text(
                text = if (state.typingNames.size == 1) {
                    stringResource(
                        MR.strings.verse_party_chat_typing,
                        state.typingNames.first(),
                    )
                } else {
                    stringResource(
                        MR.strings.verse_party_chat_typing_many,
                        state.typingNames.size,
                    )
                },
                style = MaterialTheme.typography.bodySmall,
                fontStyle = FontStyle.Italic,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 2.dp),
            )
        }
        // Reply / edit context bar.
        val contextTarget = replyTarget ?: editTarget
        if (contextTarget != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(start = 10.dp, top = 4.dp, bottom = 4.dp),
            ) {
                Text(
                    text = if (editTarget != null) {
                        stringResource(MR.strings.verse_party_chat_edit) +
                            ": " + contextTarget.body
                    } else {
                        stringResource(
                            MR.strings.verse_party_chat_replying_to,
                            contextTarget.displayName,
                        ) + ": " + contextTarget.body
                    },
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = {
                        replyTarget = null
                        editTarget = null
                        draft = ""
                    },
                ) {
                    Icon(Icons.Filled.Close, contentDescription = null)
                }
            }
        }
        if (muted) {
            Text(
                text = stringResource(MR.strings.verse_party_chat_muted),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(vertical = 4.dp),
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            OutlinedTextField(
                value = draft,
                onValueChange = { value ->
                    draft = value.take(500)
                    if (value.isNotBlank()) manager.sendTyping(true)
                },
                placeholder = {
                    Text(
                        when {
                            muted -> stringResource(
                                MR.strings.verse_party_chat_muted,
                            )

                            slowWaitSeconds > 0 -> stringResource(
                                MR.strings.verse_party_chat_slow_wait,
                                slowWaitSeconds.toInt(),
                            )

                            else -> stringResource(
                                MR.strings.verse_party_chat_hint,
                            )
                        },
                    )
                },
                singleLine = true,
                enabled = !muted,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            IconButton(
                onClick = {
                    val body = draft.trim()
                    if (body.isEmpty()) return@IconButton
                    val edit = editTarget
                    val reply = replyTarget
                    draft = ""
                    replyTarget = null
                    editTarget = null
                    lastSentMs = System.currentTimeMillis()
                    nowMs = lastSentMs
                    scope.launch {
                        runCatching {
                            if (edit != null) {
                                manager.editChat(edit.seq, body)
                            } else {
                                manager.sendChat(body, reply?.seq)
                            }
                        }.onFailure(onError)
                    }
                },
                enabled = draft.isNotBlank() && !muted && slowWaitSeconds == 0L,
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null)
            }
        }
    }
    reportTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { reportTarget = null },
            title = { Text(stringResource(MR.strings.verse_panel_report_title)) },
            text = {
                Column {
                    listOf(
                        "spam" to MR.strings.verse_panel_report_spam,
                        "abuse" to MR.strings.verse_panel_report_abuse,
                        "spoiler" to MR.strings.verse_panel_report_spoiler,
                        "other" to MR.strings.verse_panel_report_other,
                    ).forEach { (code, label) ->
                        TextButton(
                            onClick = {
                                reportTarget = null
                                scope.launch {
                                    runCatching {
                                        manager.reportMessage(target, code)
                                    }.onSuccess {
                                        context.toast(
                                            MR.strings.verse_panel_reported,
                                        )
                                    }.onFailure(onError)
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(label))
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { reportTarget = null }) {
                    Text(stringResource(MR.strings.action_cancel))
                }
            },
        )
    }
}

/** Highlights @mentions; own mention gets the accent color. */
@Composable
private fun mentionAnnotated(body: String, myName: String) =
    buildAnnotatedString {
        val mentionColor = MaterialTheme.colorScheme.primary
        var index = 0
        val regex = Regex("@[\\p{L}\\p{N}_.-]+")
        for (match in regex.findAll(body)) {
            append(body.substring(index, match.range.first))
            val mention = match.value
            val isMine = myName.isNotBlank() &&
                mention.equals("@$myName", ignoreCase = true)
            withStyle(
                SpanStyle(
                    color = mentionColor,
                    fontWeight = if (isMine) FontWeight.Bold else FontWeight.SemiBold,
                ),
            ) {
                append(mention)
            }
            index = match.range.last + 1
        }
        append(body.substring(index))
    }
