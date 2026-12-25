package eu.kanade.tachiyomi.ui.party

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import tachiyomi.i18n.MR
import tachiyomi.i18n.verse_party_bar_create
import tachiyomi.i18n.verse_party_bar_host_syncing
import tachiyomi.i18n.verse_party_bar_members
import tachiyomi.i18n.verse_party_bar_search_title
import tachiyomi.i18n.verse_party_bar_wrong_work
import tachiyomi.i18n.verse_party_chapter_changed
import tachiyomi.i18n.verse_party_entry_subtitle
import tachiyomi.i18n.verse_party_follow_host
import tachiyomi.i18n.verse_party_load_host_chapter
import tachiyomi.i18n.verse_party_reconnecting
import tachiyomi.i18n.verse_party_resume
import tachiyomi.i18n.verse_party_resync
import tachiyomi.i18n.verse_party_sync_failed
import tachiyomi.i18n.verse_party_title
import tachiyomi.i18n.verse_party_transport_live
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * In-reader / in-player party bar. Three states:
 * - not in a room: a single entry chip (create/join via lobby);
 * - in a room on the party's work: members, chat, follow toggle
 *   (guest) or syncing indicator (host), reconnect banner;
 * - in a room but on a different work (guest lacks it / opened
 *   something else): honest state + search-the-title action —
 *   Verse never hosts content, each member uses their own source.
 */
@Composable
fun PartyBar(
    manager: PartyManager,
    matchesWork: Boolean,
    onOpenLobby: () -> Unit,
    onSearchTitle: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** Host chapter/episode when it differs from the guest's
     * (follow + sync on, same work): shows the load banner. */
    hostChapterMismatch: Double? = null,
    onLoadHostChapter: (() -> Unit)? = null,
) {
    val state by manager.state.collectAsState()
    val adultAllowed by manager.adultAllowedFlow.collectAsState()
    var showChat by remember { mutableStateOf(false) }
    // Render gate: an adult room never renders below the ALL
    // tier, even before the manager's exit lands (offline too).
    val room = state.room?.takeIf { !it.isAdult || adultAllowed }
    val savedCode = manager.savedRoomCode

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.95f),
        shadowElevation = 6.dp,
        modifier = modifier,
    ) {
        if (room == null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clickable(onClick = onOpenLobby)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Icon(
                    Icons.Filled.Groups,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (savedCode != null) {
                        stringResource(MR.strings.verse_party_resume, savedCode)
                    } else {
                        stringResource(MR.strings.verse_party_bar_create)
                    },
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                )
            }
            return@Surface
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.Groups,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = room.code + " · " + stringResource(
                            MR.strings.verse_party_bar_members,
                            state.onlineCount,
                            state.members.size,
                        ),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = when {
                            state.connection == PartyConnection.RECONNECTING ->
                                stringResource(MR.strings.verse_party_reconnecting)

                            state.transport == PartyTransport.WEBSOCKET &&
                                manager.isHost(room) ->
                                stringResource(
                                    MR.strings.verse_party_transport_live,
                                ) + " · " + stringResource(
                                    MR.strings.verse_party_bar_host_syncing,
                                )

                            !matchesWork -> stringResource(
                                MR.strings.verse_party_bar_wrong_work,
                                room.title,
                            )

                            manager.isHost(room) -> stringResource(
                                MR.strings.verse_party_bar_host_syncing,
                            )

                            else -> partyPositionText(
                                room.kind,
                                room.state.chapter,
                                room.state.page,
                                room.state.positionSeconds,
                            )
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!matchesWork) {
                    Text(
                        text = stringResource(MR.strings.verse_party_bar_search_title),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clickable { onSearchTitle(room.title) }
                            .padding(8.dp),
                    )
                }
                if (!manager.isHost(room) && matchesWork) {
                    Text(
                        text = stringResource(MR.strings.verse_party_resync),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clickable { manager.requestResync() }
                            .padding(8.dp),
                    )
                }
                Box {
                    IconButton(onClick = { showChat = true }) {
                        Icon(
                            Icons.Outlined.ChatBubbleOutline,
                            contentDescription = null,
                        )
                    }
                    if (state.unreadCount > 0) {
                        Text(
                            text = state.unreadCount.coerceAtMost(99).toString(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onError,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .background(
                                    MaterialTheme.colorScheme.error,
                                    RoundedCornerShape(10.dp),
                                )
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier
                        .background(
                            MaterialTheme.colorScheme.surfaceContainer,
                            RoundedCornerShape(16.dp),
                        )
                        .padding(start = 8.dp, end = 4.dp),
                ) {
                    if (!manager.isHost(room)) {
                        Text(
                            text = stringResource(MR.strings.verse_party_follow_host),
                            style = MaterialTheme.typography.labelMedium,
                        )
                        Switch(
                            checked = state.followHost,
                            onCheckedChange = manager::setFollowHost,
                        )
                    }
                }
            }
            if (state.syncFailed) {
                Text(
                    text = stringResource(MR.strings.verse_party_sync_failed),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (hostChapterMismatch != null && onLoadHostChapter != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(
                            MR.strings.verse_party_chapter_changed,
                            formatChapter(hostChapterMismatch),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = stringResource(MR.strings.verse_party_load_host_chapter),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clickable { onLoadHostChapter() }
                            .padding(8.dp),
                    )
                }
            }
        }
    }

    if (showChat) {
        PartyChatSheet(manager = manager, onDismissRequest = { showChat = false })
    }
}

/**
 * Work-detail entry card: opens the lobby with a create context for
 * this work (chapter/episode 1 by default; starting from the reader
 * or player carries the exact position instead).
 */
@Composable
fun PartyEntryCard(createContext: PartyCreateContext) {
    val navigator = cafe.adriel.voyager.navigator.LocalNavigator.current
    val manager = remember { Injekt.get<PartyManager>() }
    val partyState by manager.state.collectAsState()
    val adultAllowed by manager.adultAllowedFlow.collectAsState()
    val resumeCode = partyState.room
        ?.takeIf { !it.isAdult || adultAllowed }?.code
        ?: manager.savedRoomCode
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clickable {
                manager.pendingCreateContext = createContext
                navigator?.push(PartyScreen())
            },
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.Groups,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Column {
                Text(
                    text = stringResource(MR.strings.verse_party_title),
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = if (resumeCode != null) {
                        stringResource(MR.strings.verse_party_resume, resumeCode)
                    } else {
                        stringResource(MR.strings.verse_party_entry_subtitle)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
