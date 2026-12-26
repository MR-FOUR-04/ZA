package eu.kanade.tachiyomi.ui.party

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.PersonRemove
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.tachiyomi.data.backend.VersePartyException
import eu.kanade.tachiyomi.ui.browse.unified.UnifiedSearchScreen
import eu.kanade.tachiyomi.ui.coachmark.CoachStep
import eu.kanade.tachiyomi.ui.coachmark.FeatureCoachMarkHost
import eu.kanade.tachiyomi.ui.coachmark.coachTargetHere
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.launch
import tachiyomi.domain.party.PartyLogic
import tachiyomi.domain.party.PartyPreviewResponse
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_cancel
import tachiyomi.i18n.action_ok
import tachiyomi.i18n.verse_panel_block
import tachiyomi.i18n.verse_panel_blocked
import tachiyomi.i18n.verse_panel_report
import tachiyomi.i18n.verse_panel_report_abuse
import tachiyomi.i18n.verse_panel_report_other
import tachiyomi.i18n.verse_panel_report_spam
import tachiyomi.i18n.verse_panel_report_spoiler
import tachiyomi.i18n.verse_panel_report_title
import tachiyomi.i18n.verse_panel_reported
import tachiyomi.i18n.verse_party_adult_blocked
import tachiyomi.i18n.verse_party_bar_search_title
import tachiyomi.i18n.verse_party_chapter_changed
import tachiyomi.i18n.verse_party_chat_banned
import tachiyomi.i18n.verse_party_chat_daily_limit
import tachiyomi.i18n.verse_party_chat_duplicate
import tachiyomi.i18n.verse_party_chat_hint
import tachiyomi.i18n.verse_party_chat_muted
import tachiyomi.i18n.verse_party_chat_slow
import tachiyomi.i18n.verse_party_chat_title
import tachiyomi.i18n.verse_party_coach_code_body
import tachiyomi.i18n.verse_party_coach_code_title
import tachiyomi.i18n.verse_party_coach_create_body
import tachiyomi.i18n.verse_party_coach_create_title
import tachiyomi.i18n.verse_party_coach_join_body
import tachiyomi.i18n.verse_party_coach_join_title
import tachiyomi.i18n.verse_party_code_hint
import tachiyomi.i18n.verse_party_code_label
import tachiyomi.i18n.verse_party_create
import tachiyomi.i18n.verse_party_create_body
import tachiyomi.i18n.verse_party_create_from_work
import tachiyomi.i18n.verse_party_create_title
import tachiyomi.i18n.verse_party_end
import tachiyomi.i18n.verse_party_end_confirm
import tachiyomi.i18n.verse_party_error_generic
import tachiyomi.i18n.verse_party_follow_host
import tachiyomi.i18n.verse_party_follow_host_body
import tachiyomi.i18n.verse_party_full
import tachiyomi.i18n.verse_party_held_message
import tachiyomi.i18n.verse_party_host_badge
import tachiyomi.i18n.verse_party_host_leave_confirm
import tachiyomi.i18n.verse_party_host_settings
import tachiyomi.i18n.verse_party_invalid_code
import tachiyomi.i18n.verse_party_invite_share_text
import tachiyomi.i18n.verse_party_join
import tachiyomi.i18n.verse_party_join_title
import tachiyomi.i18n.verse_party_kick
import tachiyomi.i18n.verse_party_kick_confirm
import tachiyomi.i18n.verse_party_kicked_blocked
import tachiyomi.i18n.verse_party_leave
import tachiyomi.i18n.verse_party_leave_confirm
import tachiyomi.i18n.verse_party_leave_failed
import tachiyomi.i18n.verse_party_members_count
import tachiyomi.i18n.verse_party_not_found
import tachiyomi.i18n.verse_party_notice_ended
import tachiyomi.i18n.verse_party_notice_kicked
import tachiyomi.i18n.verse_party_offline_member
import tachiyomi.i18n.verse_party_online_member
import tachiyomi.i18n.verse_party_own_source_note
import tachiyomi.i18n.verse_party_position_anime
import tachiyomi.i18n.verse_party_position_manga
import tachiyomi.i18n.verse_party_preview_chapter
import tachiyomi.i18n.verse_party_preview_host
import tachiyomi.i18n.verse_party_reconnecting
import tachiyomi.i18n.verse_party_sign_in_required
import tachiyomi.i18n.verse_party_spoiler_body
import tachiyomi.i18n.verse_party_spoiler_join_anyway
import tachiyomi.i18n.verse_party_spoiler_title
import tachiyomi.i18n.verse_party_switch_confirm
import tachiyomi.i18n.verse_party_sync_failed
import tachiyomi.i18n.verse_party_sync_toggle
import tachiyomi.i18n.verse_party_sync_toggle_body
import tachiyomi.i18n.verse_party_title
import tachiyomi.i18n.verse_party_transport_live
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * Party lobby: create (from a pending reader/player context), join
 * by code or invite link, then members + chat + reactions + host
 * controls. Position sync itself happens in the reader/player bar;
 * this screen is the room home.
 */
class PartyScreen(
    private val joinCode: String? = null,
) : Screen {

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val manager = remember { Injekt.get<PartyManager>() }
        val state by manager.state.collectAsState()
        val adultAllowed by manager.adultAllowedFlow.collectAsState()
        val resumePrompt by manager.resumePrompt.collectAsState()
        var codeInput by remember { mutableStateOf(joinCode.orEmpty()) }
        var preview by remember { mutableStateOf<PartyPreviewResponse?>(null) }
        // Spoiler dialog: (code, hostChapter) awaiting ack.
        var spoilerTarget by remember { mutableStateOf<Pair<String, Double>?>(null) }
        var switchTarget by remember { mutableStateOf<String?>(null) }
        var chapterBanner by remember { mutableStateOf<Double?>(null) }
        var localError by remember { mutableStateOf<String?>(null) }
        var kickTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
        var showEndConfirm by remember { mutableStateOf(false) }
        var showLeaveConfirm by remember { mutableStateOf(false) }
        var showSwitchCreate by remember { mutableStateOf(false) }
        var showSettings by remember { mutableStateOf(false) }

        // Own progress for the previewed work, when the entry
        // point (detail/reader/player) handed it over. A bare
        // code join has no library lookup, so it stays unknown
        // and the spoiler dialog decides.
        // Strict identity: same kind AND same canonical work
        // key. A title match alone could borrow progress from
        // a different work with the same name and skip the
        // spoiler warning.
        fun myProgressFor(p: PartyPreviewResponse): PartyCreateContext? {
            val pending = manager.pendingCreateContext ?: return null
            return pending.takeIf {
                it.kind == p.kind && it.workKey == p.workKey &&
                    it.myChapter != null
            }
        }

        fun myChapterFor(p: PartyPreviewResponse): Double? =
            myProgressFor(p)?.myChapter

        fun doJoinAck(
            code: String,
            hostChapter: Double,
            myChapter: Double?,
            myPage: Int = 0,
            myPositionSeconds: Double = 0.0,
        ) {
            scope.launch {
                runCatching {
                    manager.join(
                        code,
                        myChapter = myChapter,
                        myPage = myPage,
                        myPositionSeconds = myPositionSeconds,
                        ackSpoiler = true,
                        hostChapter = hostChapter,
                    )
                }.onSuccess {
                    preview = null
                    spoilerTarget = null
                    localError = null
                }.onFailure { localError = partyErrorText(it) }
            }
        }

        // Preview-first join: adult gate and spoiler check run
        // locally before any join request; a server 409 still
        // re-opens the ack dialog with its hostChapter.
        fun doJoinFlow(rawCode: String) {
            val code = PartyLogic.normalizeCode(rawCode) ?: run {
                localError = "invalid"
                return
            }
            if (manager.isKickedLocally(code)) {
                localError = "party_kicked_local"
                return
            }
            scope.launch {
                runCatching { manager.preview(code) }
                    .onSuccess { p ->
                        preview = p
                        when {
                            p.isAdult && !manager.adultAllowed ->
                                localError = "adult_blocked"

                            p.effectiveHostChapter > 1.0 &&
                                (
                                    myChapterFor(p) == null ||
                                        myChapterFor(p)!! < p.effectiveHostChapter
                                    ) ->
                                spoilerTarget = code to p.effectiveHostChapter

                            else -> runCatching {
                                val mine = myProgressFor(p)
                                manager.join(
                                    code,
                                    myChapter = mine?.myChapter,
                                    myPage = mine?.myPage ?: 0,
                                    myPositionSeconds =
                                    mine?.myPositionSeconds ?: 0.0,
                                )
                            }.onSuccess {
                                preview = null
                                localError = null
                            }.onFailure { e ->
                                if (e is VersePartyException &&
                                    e.isSpoilerAckRequired
                                ) {
                                    spoilerTarget = code to
                                        (e.hostChapter ?: p.effectiveHostChapter)
                                } else {
                                    localError = partyErrorText(e)
                                }
                            }
                        }
                    }
                    .onFailure { localError = partyErrorText(it) }
            }
        }

        LaunchedEffect(Unit) {
            val pending = joinCode?.let { PartyLogic.normalizeCode(it) }
            val currentRoom = manager.state.value.room
            when {
                // Invite while already in another room: confirm
                // the switch instead of silently replacing it.
                pending != null && currentRoom != null &&
                    pending != currentRoom.code -> switchTarget = pending

                pending != null && currentRoom == null && manager.isSignedIn ->
                    runCatching { preview = manager.preview(pending) }
                        .onFailure { localError = partyErrorText(it) }

                else -> manager.resumeSavedRoom()
            }
        }

        // Lobby notices: chapter banner + member/reaction toasts.
        // Terminal notices (kicked/ended) toast once from
        // MainActivity, which also covers detail/More surfaces.
        LaunchedEffect(Unit) {
            manager.notices.collect { event ->
                when (event.notice) {
                    PartyNotice.CHAPTER_CHANGED -> chapterBanner = event.chapter

                    PartyNotice.REACTION -> context.toast(
                        partyReactionEmoji(event.reaction) + " " + event.displayName,
                    )

                    PartyNotice.SYNC_FAILED ->
                        context.toast(MR.strings.verse_party_sync_failed)

                    else -> Unit
                }
            }
        }

        FeatureCoachMarkHost(
            featureId = "party_lobby",
            version = 1,
            enabled = manager.isSignedIn && state.room == null && !state.busy,
            steps = listOf(
                CoachStep(
                    "party_create",
                    MR.strings.verse_party_coach_create_title,
                    MR.strings.verse_party_coach_create_body,
                ),
                CoachStep(
                    "party_code",
                    MR.strings.verse_party_coach_code_title,
                    MR.strings.verse_party_coach_code_body,
                ),
                CoachStep(
                    "party_join",
                    MR.strings.verse_party_coach_join_title,
                    MR.strings.verse_party_coach_join_body,
                ),
            ),
        ) {
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = { Text(stringResource(MR.strings.verse_party_title)) },
                        navigationIcon = {
                            IconButton(onClick = navigator::pop) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                            }
                        },
                    )
                },
            ) { padding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .padding(horizontal = 16.dp),
                ) {
                    if (!manager.isSignedIn) {
                        PartyInfoCard(
                            title = stringResource(MR.strings.verse_party_title),
                            body = stringResource(MR.strings.verse_party_sign_in_required),
                        )
                        return@Column
                    }

                    // Render gate: never show an adult room below
                    // the ALL tier, even offline / before exit lands.
                    val room = state.room?.takeIf { !it.isAdult || adultAllowed }
                    if (room == null) {
                        state.terminal?.let { terminal ->
                            PartyInfoCard(
                                title = stringResource(MR.strings.verse_party_title),
                                body = stringResource(
                                    when (terminal) {
                                        PartyTerminal.SIGN_IN_REQUIRED ->
                                            MR.strings.verse_party_sign_in_required

                                        PartyTerminal.KICKED ->
                                            MR.strings.verse_party_notice_kicked

                                        PartyTerminal.ADULT_BLOCKED ->
                                            MR.strings.verse_party_adult_blocked

                                        PartyTerminal.ROOM_ENDED ->
                                            MR.strings.verse_party_notice_ended
                                    },
                                ),
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = { manager.clearTerminal() },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(stringResource(MR.strings.action_ok))
                            }
                            Spacer(Modifier.height(16.dp))
                        }
                        // ---- Create / join ----
                        val pending = manager.pendingCreateContext
                        if (pending != null) {
                            PartyInfoCard(
                                title = stringResource(MR.strings.verse_party_create_title),
                                body = stringResource(
                                    MR.strings.verse_party_create_from_work,
                                    pending.title,
                                ) + if (pending.isAdult && !adultAllowed) {
                                    "\n" + stringResource(
                                        MR.strings.verse_party_adult_blocked,
                                    )
                                } else {
                                    ""
                                },
                            )
                            Spacer(Modifier.height(8.dp))
                            Button(
                                onClick = {
                                    scope.launch {
                                        runCatching { manager.create(pending) }
                                            .onFailure { localError = partyErrorText(it) }
                                    }
                                },
                                enabled = !state.busy,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(stringResource(MR.strings.verse_party_create))
                            }
                            Spacer(Modifier.height(16.dp))
                        } else {
                            Box(Modifier.coachTargetHere("party_create")) {
                                PartyInfoCard(
                                    title = stringResource(MR.strings.verse_party_create_title),
                                    body = stringResource(MR.strings.verse_party_create_body),
                                )
                            }
                            Spacer(Modifier.height(16.dp))
                        }

                        Text(
                            text = stringResource(MR.strings.verse_party_join_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = codeInput,
                            onValueChange = { codeInput = it.uppercase().take(80) },
                            label = { Text(stringResource(MR.strings.verse_party_code_label)) },
                            placeholder = { Text(stringResource(MR.strings.verse_party_code_hint)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().coachTargetHere("party_code"),
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    val code = PartyLogic.normalizeCode(codeInput)
                                    if (code == null) {
                                        localError = "invalid"
                                    } else {
                                        scope.launch {
                                            runCatching { preview = manager.preview(code) }
                                                .onFailure { localError = partyErrorText(it) }
                                        }
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(stringResource(MR.strings.verse_party_join_title))
                            }
                            Button(
                                onClick = { doJoinFlow(codeInput) },
                                enabled = !state.busy,
                                modifier = Modifier.weight(1f).coachTargetHere("party_join"),
                            ) {
                                Text(stringResource(MR.strings.verse_party_join))
                            }
                        }

                        preview?.let { p ->
                            Spacer(Modifier.height(12.dp))
                            if (p.isAdult && !adultAllowed) {
                                // Explicit room below ALL: title, host
                                // and chapter all masked — the code
                                // holder learns only that it is
                                // blocked, nothing about the work.
                                PartyInfoCard(
                                    title = stringResource(
                                        MR.strings.verse_party_title,
                                    ),
                                    body = stringResource(
                                        MR.strings.verse_party_adult_blocked,
                                    ),
                                )
                            } else {
                                // Preview never shows exact
                                // page/position (redacted
                                // server-side): host chapter only,
                                // for the spoiler decision.
                                PartyInfoCard(
                                    title = p.title,
                                    body = stringResource(
                                        MR.strings.verse_party_preview_host,
                                        p.hostName,
                                        p.memberCount,
                                        p.maxMembers,
                                    ) + "\n" + stringResource(
                                        MR.strings.verse_party_preview_chapter,
                                        formatChapter(p.effectiveHostChapter),
                                    ),
                                )
                            }
                        }
                    } else {
                        // ---- In room ----
                        if (state.connection == PartyConnection.RECONNECTING) {
                            PartyInfoCard(
                                title = stringResource(MR.strings.verse_party_reconnecting),
                                body = "",
                            )
                            Spacer(Modifier.height(8.dp))
                        }
                        if (state.syncFailed) {
                            PartyInfoCard(
                                title = stringResource(MR.strings.verse_party_sync_failed),
                                body = "",
                            )
                            Spacer(Modifier.height(8.dp))
                        }
                        chapterBanner?.takeIf {
                            !manager.isHost(room) && state.followHost && room.syncEnabled
                        }?.let { hostChapter ->
                            PartyInfoCard(
                                title = stringResource(
                                    MR.strings.verse_party_chapter_changed,
                                    formatChapter(hostChapter),
                                ),
                                body = "",
                            )
                            Spacer(Modifier.height(8.dp))
                            Button(
                                onClick = {
                                    chapterBanner = null
                                    navigator.push(UnifiedSearchScreen(room.title))
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    stringResource(MR.strings.verse_party_bar_search_title),
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                        }
                        manager.pendingCreateContext?.takeIf {
                            it.workKey != room.workKey
                        }?.let { pending ->
                            PartyInfoCard(
                                title = stringResource(
                                    MR.strings.verse_party_create_title,
                                ),
                                body = stringResource(
                                    MR.strings.verse_party_create_from_work,
                                    pending.title,
                                ),
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = { showSwitchCreate = true },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(stringResource(MR.strings.verse_party_create))
                            }
                            Spacer(Modifier.height(8.dp))
                        }
                        PartyInfoCard(
                            title = room.title,
                            body = partyPositionText(
                                room.kind,
                                room.state.chapter,
                                room.state.page,
                                room.state.positionSeconds,
                            ) + "\n" + stringResource(MR.strings.verse_party_own_source_note),
                        )
                        Spacer(Modifier.height(12.dp))

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(MR.strings.verse_party_code_label),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = room.code,
                                    style = MaterialTheme.typography.headlineMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            IconButton(onClick = { copyToClipboard(context, room.code) }) {
                                Icon(Icons.Filled.ContentCopy, contentDescription = null)
                            }
                            val inviteText = stringResource(
                                MR.strings.verse_party_invite_share_text,
                                room.title,
                                room.code,
                                PartyLogic.inviteUrl(room.code),
                            )
                            IconButton(onClick = { shareInvite(context, inviteText) }) {
                                Icon(Icons.Filled.Share, contentDescription = null)
                            }
                        }
                        Spacer(Modifier.height(12.dp))

                        if (manager.isHost(room)) {
                            PartyToggleRow(
                                title = stringResource(MR.strings.verse_party_sync_toggle),
                                body = stringResource(MR.strings.verse_party_sync_toggle_body),
                                checked = room.syncEnabled,
                                onCheckedChange = { enabled ->
                                    scope.launch {
                                        runCatching { manager.setSyncEnabled(enabled) }
                                            .onFailure { localError = partyErrorText(it) }
                                    }
                                },
                            )
                        } else {
                            PartyToggleRow(
                                title = stringResource(MR.strings.verse_party_follow_host),
                                body = stringResource(MR.strings.verse_party_follow_host_body),
                                checked = state.followHost,
                                onCheckedChange = manager::setFollowHost,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (state.transport == PartyTransport.WEBSOCKET) {
                                Text(
                                    text = "● " + stringResource(
                                        MR.strings.verse_party_transport_live,
                                    ) + (state.rttMs?.let { " · ${it}ms" } ?: ""),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.weight(1f),
                                )
                            } else {
                                Spacer(Modifier.weight(1f))
                            }
                            TextButton(onClick = { showSettings = true }) {
                                Text(
                                    stringResource(
                                        MR.strings.verse_party_host_settings,
                                    ),
                                )
                            }
                        }
                        PartyVoteBanner(
                            manager = manager,
                            onError = { localError = partyErrorText(it) },
                        )
                        PartyReadyRow(
                            manager = manager,
                            onError = { localError = partyErrorText(it) },
                        )
                        Spacer(Modifier.height(8.dp))
                        PartyQueueSection(
                            manager = manager,
                            onPropose = manager.pendingCreateContext?.let { pending ->
                                {
                                    scope.launch {
                                        runCatching {
                                            manager.proposeQueue(pending)
                                        }.onFailure {
                                            localError = partyErrorText(it)
                                        }
                                    }
                                }
                            },
                            onError = { localError = partyErrorText(it) },
                        )
                        Spacer(Modifier.height(12.dp))

                        Text(
                            text = stringResource(
                                MR.strings.verse_party_members_count,
                                state.onlineCount,
                                state.members.size,
                            ),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(4.dp))
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 220.dp),
                        ) {
                            items(state.members, key = { it.userId }) { member ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 6.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (member.online) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.outline
                                                },
                                            ),
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = member.displayName.ifBlank {
                                                member.username.orEmpty()
                                            } + if (member.userId == room.hostId) {
                                                " · " + stringResource(MR.strings.verse_party_host_badge)
                                            } else {
                                                ""
                                            },
                                            style = MaterialTheme.typography.bodyLarge,
                                        )
                                        Text(
                                            text = stringResource(
                                                if (member.online) {
                                                    MR.strings.verse_party_online_member
                                                } else {
                                                    MR.strings.verse_party_offline_member
                                                },
                                            ),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    if (manager.isHost(room) && member.userId != room.hostId) {
                                        IconButton(
                                            onClick = {
                                                kickTarget = member.userId to member.displayName
                                            },
                                        ) {
                                            Icon(
                                                Icons.Filled.PersonRemove,
                                                contentDescription = stringResource(
                                                    MR.strings.verse_party_kick,
                                                ),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))

                        PartyReactionRow(onReact = { reaction ->
                            scope.launch { runCatching { manager.react(reaction) } }
                        })
                        Spacer(Modifier.height(8.dp))

                        PartyChatPro(
                            manager = manager,
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            onError = { localError = partyErrorText(it) },
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { showLeaveConfirm = true },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(stringResource(MR.strings.verse_party_leave))
                            }
                            if (manager.isHost(room)) {
                                Button(
                                    onClick = { showEndConfirm = true },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(stringResource(MR.strings.verse_party_end))
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                    }

                    if (state.busy) {
                        Spacer(Modifier.height(12.dp))
                        CircularProgressIndicator()
                    }
                    localError?.let { error ->
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = when (error) {
                                "invalid" -> stringResource(MR.strings.verse_party_invalid_code)

                                "adult_blocked" -> stringResource(
                                    MR.strings.verse_party_adult_blocked,
                                )

                                "party_not_found" -> stringResource(
                                    MR.strings.verse_party_not_found,
                                )

                                "party_full" -> stringResource(MR.strings.verse_party_full)

                                "party_kicked", "party_kicked_local" -> stringResource(
                                    MR.strings.verse_party_kicked_blocked,
                                )

                                "comment_banned" -> stringResource(
                                    MR.strings.verse_party_chat_banned,
                                )

                                "party_chat_duplicate" -> stringResource(
                                    MR.strings.verse_party_chat_duplicate,
                                )

                                "party_chat_daily_limit" -> stringResource(
                                    MR.strings.verse_party_chat_daily_limit,
                                )

                                "party_leave_failed" -> stringResource(
                                    MR.strings.verse_party_leave_failed,
                                )

                                "sign_in_required", "unauthorized" -> stringResource(
                                    MR.strings.verse_party_sign_in_required,
                                )

                                else -> stringResource(MR.strings.verse_party_error_generic)
                            },
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }

        spoilerTarget?.let { (code, hostChapter) ->
            AlertDialog(
                onDismissRequest = { spoilerTarget = null },
                title = { Text(stringResource(MR.strings.verse_party_spoiler_title)) },
                text = {
                    Text(
                        stringResource(
                            MR.strings.verse_party_spoiler_body,
                            formatChapter(hostChapter),
                        ),
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            val mine = preview?.let { myProgressFor(it) }
                            doJoinAck(
                                code,
                                hostChapter,
                                mine?.myChapter,
                                mine?.myPage ?: 0,
                                mine?.myPositionSeconds ?: 0.0,
                            )
                        },
                    ) {
                        Text(stringResource(MR.strings.verse_party_spoiler_join_anyway))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { spoilerTarget = null }) {
                        Text(stringResource(MR.strings.action_cancel))
                    }
                },
            )
        }

        resumePrompt?.let { prompt ->
            AlertDialog(
                onDismissRequest = { manager.dismissResumePrompt() },
                title = { Text(stringResource(MR.strings.verse_party_spoiler_title)) },
                text = {
                    Text(
                        stringResource(
                            MR.strings.verse_party_spoiler_body,
                            formatChapter(prompt.hostChapter),
                        ),
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            manager.dismissResumePrompt()
                            doJoinAck(prompt.code, prompt.hostChapter, null)
                        },
                    ) {
                        Text(stringResource(MR.strings.verse_party_spoiler_join_anyway))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { manager.dismissResumePrompt() }) {
                        Text(stringResource(MR.strings.action_cancel))
                    }
                },
            )
        }

        switchTarget?.let { code ->
            AlertDialog(
                onDismissRequest = { switchTarget = null },
                title = { Text(stringResource(MR.strings.verse_party_title)) },
                text = {
                    Column {
                        Text(
                            stringResource(
                                MR.strings.verse_party_switch_confirm,
                                code,
                            ),
                        )
                        if (manager.isHost()) {
                            Text(
                                stringResource(
                                    MR.strings.verse_party_host_leave_confirm,
                                ),
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            switchTarget = null
                            scope.launch {
                                runCatching { manager.leave() }
                                    .onSuccess { doJoinFlow(code) }
                                    .onFailure { localError = "party_leave_failed" }
                            }
                        },
                    ) {
                        Text(stringResource(MR.strings.verse_party_join))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { switchTarget = null }) {
                        Text(stringResource(MR.strings.action_cancel))
                    }
                },
            )
        }

        if (showLeaveConfirm) {
            val isHost = manager.isHost()
            AlertDialog(
                onDismissRequest = { showLeaveConfirm = false },
                title = { Text(stringResource(MR.strings.verse_party_leave)) },
                text = {
                    Text(
                        stringResource(
                            if (isHost) {
                                MR.strings.verse_party_host_leave_confirm
                            } else {
                                MR.strings.verse_party_leave_confirm
                            },
                        ),
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showLeaveConfirm = false
                            scope.launch {
                                runCatching { manager.leave() }
                                    .onFailure { localError = "party_leave_failed" }
                            }
                        },
                    ) {
                        Text(stringResource(MR.strings.verse_party_leave))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showLeaveConfirm = false }) {
                        Text(stringResource(MR.strings.action_cancel))
                    }
                },
            )
        }

        if (showSwitchCreate) {
            val pending = manager.pendingCreateContext
            AlertDialog(
                onDismissRequest = { showSwitchCreate = false },
                title = { Text(stringResource(MR.strings.verse_party_create_title)) },
                text = {
                    Column {
                        Text(
                            stringResource(
                                MR.strings.verse_party_switch_confirm,
                                pending?.title.orEmpty(),
                            ),
                        )
                        if (manager.isHost()) {
                            Text(
                                stringResource(
                                    MR.strings.verse_party_host_leave_confirm,
                                ),
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showSwitchCreate = false
                            if (pending != null) {
                                scope.launch {
                                    runCatching {
                                        manager.leave()
                                        manager.create(pending)
                                    }.onFailure {
                                        localError = partyErrorText(it)
                                    }
                                }
                            }
                        },
                    ) {
                        Text(stringResource(MR.strings.verse_party_create))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showSwitchCreate = false }) {
                        Text(stringResource(MR.strings.action_cancel))
                    }
                },
            )
        }

        if (showSettings) {
            PartyHostSettingsSheet(
                manager = manager,
                onDismissRequest = { showSettings = false },
                onError = { localError = partyErrorText(it) },
            )
        }
        kickTarget?.let { (userId, name) ->
            AlertDialog(
                onDismissRequest = { kickTarget = null },
                title = { Text(stringResource(MR.strings.verse_party_kick)) },
                text = { Text(stringResource(MR.strings.verse_party_kick_confirm, name)) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            kickTarget = null
                            scope.launch {
                                runCatching { manager.kick(userId) }
                                    .onFailure { localError = partyErrorText(it) }
                            }
                        },
                    ) {
                        Text(stringResource(MR.strings.verse_party_kick))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { kickTarget = null }) {
                        Text(stringResource(MR.strings.action_cancel))
                    }
                },
            )
        }

        if (showEndConfirm) {
            AlertDialog(
                onDismissRequest = { showEndConfirm = false },
                title = { Text(stringResource(MR.strings.verse_party_end)) },
                text = { Text(stringResource(MR.strings.verse_party_end_confirm)) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showEndConfirm = false
                            scope.launch {
                                runCatching { manager.endRoom() }
                                    .onFailure { localError = "party_leave_failed" }
                            }
                        },
                    ) {
                        Text(stringResource(MR.strings.verse_party_end))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showEndConfirm = false }) {
                        Text(stringResource(MR.strings.action_cancel))
                    }
                },
            )
        }
    }
}

@Composable
internal fun PartyInfoCard(title: String, body: String) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Groups, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
            if (body.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(text = body, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
internal fun PartyToggleRow(
    title: String,
    body: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
internal fun PartyReactionRow(onReact: (String) -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        for (code in PartyLogic.REACTION_CODES) {
            TextButton(onClick = { onReact(code) }) {
                Text(text = partyReactionEmoji(code))
            }
        }
    }
}

fun partyReactionEmoji(code: String): String = when (code) {
    "love" -> "❤️"
    "laugh" -> "😂"
    "shock" -> "😱"
    "sad" -> "😢"
    "angry" -> "😡"
    "fire" -> "🔥"
    else -> "•"
}

/**
 * Party chat. Blocked users' messages are hidden locally at
 * once; long-press on someone else's message offers Block
 * (panel block API) and Report (reports API, party_message),
 * reusing the panel reason picker strings.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PartyChatList(
    messages: List<tachiyomi.domain.party.PartyMessage>,
    modifier: Modifier = Modifier,
    myUserId: String? = null,
    blockedUserIds: Set<String> = emptySet(),
    onBlock: ((String) -> Unit)? = null,
    onReport: ((tachiyomi.domain.party.PartyMessage, String) -> Unit)? = null,
) {
    val visible = messages.filter { it.userId !in blockedUserIds }
    val listState = rememberLazyListState()
    var menuTarget by remember {
        mutableStateOf<tachiyomi.domain.party.PartyMessage?>(null)
    }
    var reportTarget by remember {
        mutableStateOf<tachiyomi.domain.party.PartyMessage?>(null)
    }
    LaunchedEffect(visible.size) {
        if (visible.isNotEmpty()) listState.animateScrollToItem(visible.lastIndex)
    }
    Column(modifier) {
        Text(
            text = stringResource(MR.strings.verse_party_chat_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(visible, key = { it.seq }) { message ->
                val others = message.userId != myUserId && !message.mine
                Box {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .combinedClickable(
                                onClick = {},
                                onLongClick = {
                                    if (others && (onBlock != null || onReport != null)) {
                                        menuTarget = message
                                    }
                                },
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
                        Text(
                            text = message.body,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (message.held) {
                            Text(
                                text = stringResource(
                                    MR.strings.verse_party_held_message,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                    DropdownMenu(
                        expanded = menuTarget?.seq == message.seq,
                        onDismissRequest = { menuTarget = null },
                    ) {
                        if (onBlock != null) {
                            DropdownMenuItem(
                                text = {
                                    Text(stringResource(MR.strings.verse_panel_block))
                                },
                                onClick = {
                                    menuTarget = null
                                    onBlock(message.userId)
                                },
                            )
                        }
                        if (onReport != null) {
                            DropdownMenuItem(
                                text = {
                                    Text(stringResource(MR.strings.verse_panel_report))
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
                                onReport?.invoke(target, code)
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

@Composable
internal fun PartyChatComposer(onSend: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it.take(500) },
            placeholder = { Text(stringResource(MR.strings.verse_party_chat_hint)) },
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        IconButton(
            onClick = {
                if (text.isNotBlank()) {
                    onSend(text)
                    text = ""
                }
            },
            enabled = text.isNotBlank(),
        ) {
            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null)
        }
    }
}

/** Chat bottom sheet reused by the reader/player party bar. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PartyChatSheet(
    manager: PartyManager,
    onDismissRequest: () -> Unit,
) {
    val state by manager.state.collectAsState()
    val adultAllowed by manager.adultAllowedFlow.collectAsState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    // Tier lowered under an open sheet: close it at once.
    val room = state.room
    LaunchedEffect(room?.isAdult, adultAllowed) {
        if (room != null && room.isAdult && !adultAllowed) onDismissRequest()
    }
    fun toastError(e: Throwable) {
        val code = partyErrorText(e)
        context.toast(
            when (code) {
                "comment_banned" -> MR.strings.verse_party_chat_banned

                "party_chat_duplicate" -> MR.strings.verse_party_chat_duplicate

                "party_chat_daily_limit" -> MR.strings.verse_party_chat_daily_limit

                "party_muted", "party_chat_muted" ->
                    MR.strings.verse_party_chat_muted

                "party_slow_mode", "party_chat_slow" ->
                    MR.strings.verse_party_chat_slow

                "chat_blocked" -> MR.strings.verse_party_error_generic

                "party_kicked", "party_kicked_local" ->
                    MR.strings.verse_party_kicked_blocked

                "adult_blocked" -> MR.strings.verse_party_adult_blocked

                else -> MR.strings.verse_party_error_generic
            },
        )
    }
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 320.dp, max = 560.dp)
                .padding(horizontal = 16.dp),
        ) {
            PartyReactionRow(onReact = { reaction ->
                scope.launch {
                    runCatching { manager.react(reaction) }
                        .onFailure { toastError(it) }
                }
            })
            PartyChatPro(
                manager = manager,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                onError = { toastError(it) },
            )
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
internal fun partyPositionText(
    kind: String,
    chapter: Double,
    page: Int,
    positionSeconds: Double,
): String = if (kind == PartyLogic.KIND_ANIME) {
    stringResource(
        MR.strings.verse_party_position_anime,
        formatChapter(chapter),
        formatClock(positionSeconds),
    )
} else {
    stringResource(
        MR.strings.verse_party_position_manga,
        formatChapter(chapter),
        page + 1,
    )
}

internal fun formatChapter(chapter: Double): String =
    if (chapter == chapter.toLong().toDouble()) {
        chapter.toLong().toString()
    } else {
        chapter.toString().trimEnd('0').trimEnd('.')
    }

internal fun formatClock(totalSeconds: Double): String {
    val total = totalSeconds.toInt().coerceAtLeast(0)
    val minutes = total / 60
    val seconds = total % 60
    return "%d:%02d".format(java.util.Locale.US, minutes, seconds)
}

internal fun partyErrorText(e: Throwable): String =
    (e as? VersePartyException)?.errorCode ?: "unknown_error"

internal fun copyToClipboard(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("party", text))
}

internal fun shareInvite(context: Context, text: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(intent, null))
}
