package eu.kanade.tachiyomi.ui.system

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cafe.adriel.voyager.core.model.ScreenModel
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.theme.SystemEquippedState
import eu.kanade.presentation.theme.SystemEquippedStore
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.data.backend.SystemLeaderboard
import eu.kanade.tachiyomi.data.backend.SystemState
import eu.kanade.tachiyomi.data.backend.VerseSystemApi
import eu.kanade.tachiyomi.data.backend.VerseSystemException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tachiyomi.i18n.MR
import tachiyomi.i18n.verse_system_ad_not_completed
import tachiyomi.i18n.verse_system_ad_unavailable
import tachiyomi.i18n.verse_system_already_claimed
import tachiyomi.i18n.verse_system_banners
import tachiyomi.i18n.verse_system_chat_preview
import tachiyomi.i18n.verse_system_chat_preview_body
import tachiyomi.i18n.verse_system_claimed
import tachiyomi.i18n.verse_system_collection
import tachiyomi.i18n.verse_system_consent_title
import tachiyomi.i18n.verse_system_daily_quest
import tachiyomi.i18n.verse_system_donation_body
import tachiyomi.i18n.verse_system_donation_title
import tachiyomi.i18n.verse_system_equip
import tachiyomi.i18n.verse_system_equipped
import tachiyomi.i18n.verse_system_extra_video
import tachiyomi.i18n.verse_system_frames
import tachiyomi.i18n.verse_system_how_body
import tachiyomi.i18n.verse_system_item_banner_asgard_gate
import tachiyomi.i18n.verse_system_item_banner_crown
import tachiyomi.i18n.verse_system_item_banner_dark_library
import tachiyomi.i18n.verse_system_item_banner_golden_wings
import tachiyomi.i18n.verse_system_item_banner_iron_gate
import tachiyomi.i18n.verse_system_item_banner_monarch_throne
import tachiyomi.i18n.verse_system_item_banner_nebula_throne
import tachiyomi.i18n.verse_system_item_banner_red_grid
import tachiyomi.i18n.verse_system_item_banner_shadow_archive
import tachiyomi.i18n.verse_system_item_banner_starfall
import tachiyomi.i18n.verse_system_item_frame_asgard_wings
import tachiyomi.i18n.verse_system_item_frame_bronze
import tachiyomi.i18n.verse_system_item_frame_crimson_alert
import tachiyomi.i18n.verse_system_item_frame_cyan_system
import tachiyomi.i18n.verse_system_item_frame_golden_laurel
import tachiyomi.i18n.verse_system_item_frame_iron
import tachiyomi.i18n.verse_system_item_frame_monarch_eclipse
import tachiyomi.i18n.verse_system_item_frame_sovereign_crown
import tachiyomi.i18n.verse_system_item_frame_violet_rift
import tachiyomi.i18n.verse_system_item_frame_void_animated
import tachiyomi.i18n.verse_system_item_theme_asgard_winged
import tachiyomi.i18n.verse_system_item_theme_crimson_alert
import tachiyomi.i18n.verse_system_item_theme_emerald_archive
import tachiyomi.i18n.verse_system_item_theme_midnight_cyan
import tachiyomi.i18n.verse_system_item_theme_monarch_eclipse
import tachiyomi.i18n.verse_system_item_theme_shadow_monarch
import tachiyomi.i18n.verse_system_item_theme_solar_monarch
import tachiyomi.i18n.verse_system_item_theme_verse_gold
import tachiyomi.i18n.verse_system_item_theme_violet_gate
import tachiyomi.i18n.verse_system_item_theme_void_sovereign
import tachiyomi.i18n.verse_system_item_title_adept
import tachiyomi.i18n.verse_system_item_title_ascendant
import tachiyomi.i18n.verse_system_item_title_asgard
import tachiyomi.i18n.verse_system_item_title_awakened
import tachiyomi.i18n.verse_system_item_title_hunter
import tachiyomi.i18n.verse_system_item_title_monarch
import tachiyomi.i18n.verse_system_item_title_seeker
import tachiyomi.i18n.verse_system_item_title_shadow
import tachiyomi.i18n.verse_system_item_title_sovereign
import tachiyomi.i18n.verse_system_item_title_vanguard
import tachiyomi.i18n.verse_system_leaderboard
import tachiyomi.i18n.verse_system_leaderboard_position
import tachiyomi.i18n.verse_system_leaderboard_updates
import tachiyomi.i18n.verse_system_leaderboard_you
import tachiyomi.i18n.verse_system_loading_error
import tachiyomi.i18n.verse_system_locked_xp
import tachiyomi.i18n.verse_system_next_rank
import tachiyomi.i18n.verse_system_rank_up_subtitle
import tachiyomi.i18n.verse_system_rank_up_title
import tachiyomi.i18n.verse_system_recent
import tachiyomi.i18n.verse_system_resets_midnight
import tachiyomi.i18n.verse_system_retry
import tachiyomi.i18n.verse_system_sign_in_body
import tachiyomi.i18n.verse_system_sign_in_required
import tachiyomi.i18n.verse_system_support_now
import tachiyomi.i18n.verse_system_themes
import tachiyomi.i18n.verse_system_title
import tachiyomi.i18n.verse_system_titles
import tachiyomi.i18n.verse_system_watch_claim
import tachiyomi.i18n.verse_system_xp_gained
import tachiyomi.i18n.verse_system_xp_progress
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class SystemDashboardScreenModel(
    private val api: VerseSystemApi = Injekt.get(),
) : ScreenModel {
    data class State(
        val loading: Boolean = true,
        val system: SystemState? = null,
        val signInRequired: Boolean = false,
        val error: Boolean = false,
        val busyKind: String? = null,
        val leaderboard: SystemLeaderboard? = null,
        val message: Message? = null,
    )

    sealed interface Message {
        data class XpGained(
            val xp: Int,
            val rankUp: Boolean,
        ) : Message

        data object AdUnavailable : Message

        data object AdNotCompleted : Message

        data object AlreadyClaimed : Message
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    fun load(context: android.content.Context? = null) {
        _state.update { it.copy(loading = true, error = false) }
        screenModelScope.launch {
            try {
                val system = api.state()
                if (context != null) syncEquipped(context, system)
                val board = runCatching { api.leaderboard() }.getOrNull()
                _state.update {
                    it.copy(
                        loading = false,
                        system = system,
                        signInRequired = false,
                        leaderboard = board,
                    )
                }
            } catch (e: VerseSystemException) {
                _state.update {
                    it.copy(
                        loading = false,
                        signInRequired = e.isSignInRequired,
                        error = !e.isSignInRequired,
                    )
                }
            } catch (_: Exception) {
                _state.update { it.copy(loading = false, error = true) }
            }
        }
    }

    /** Full rewarded flow: server nonce -> ad -> server credit. */
    fun watchAd(
        context: android.content.Context,
        kind: String,
    ) {
        if (_state.value.busyKind != null) return
        _state.update { it.copy(busyKind = kind) }
        screenModelScope.launch {
            try {
                val start = api.adStart(kind)
                when (StartIoRewarded.show(context)) {
                    StartIoRewarded.Result.Completed -> {
                        // Respect the server minimum watch window even if
                        // the SDK callback lands early.
                        val elapsed = System.currentTimeMillis()
                        val wait = start.minWatchMs - 1_000
                        if (wait > 0) {
                            kotlinx.coroutines.delay(wait.coerceAtMost(25_000))
                        }
                        check(elapsed > 0)
                        val result = api.adComplete(start.nonce)
                        syncEquipped(context, result.state)
                        _state.update {
                            it.copy(
                                system = result.state,
                                message = Message.XpGained(result.xpGained, result.rankUp),
                            )
                        }
                        SystemPopupManager.onDailyClaimed()
                    }

                    StartIoRewarded.Result.NotCompleted -> {
                        _state.update { it.copy(message = Message.AdNotCompleted) }
                    }

                    StartIoRewarded.Result.Unavailable -> {
                        _state.update { it.copy(message = Message.AdUnavailable) }
                    }
                }
            } catch (e: VerseSystemException) {
                _state.update {
                    it.copy(
                        message =
                        if (e.isAlreadyClaimed) {
                            Message.AlreadyClaimed
                        } else {
                            Message.AdUnavailable
                        },
                    )
                }
                load()
            } catch (_: Exception) {
                _state.update { it.copy(message = Message.AdUnavailable) }
            } finally {
                _state.update { it.copy(busyKind = null) }
            }
        }
    }

    fun equip(
        context: android.content.Context,
        itemId: String,
    ) {
        screenModelScope.launch {
            try {
                val result = api.equip(itemId)
                syncEquipped(context, result.state)
                _state.update { it.copy(system = result.state) }
            } catch (_: Exception) {
                // Locked or offline: state stays as the server last said.
            }
        }
    }

    fun clearMessage() = _state.update { it.copy(message = null) }

    private fun syncEquipped(
        context: android.content.Context,
        system: SystemState,
    ) {
        SystemEquippedStore.update(
            context,
            SystemEquippedState(
                theme = system.equipped.theme,
                banner = system.equipped.banner,
                frame = system.equipped.frame,
                title = system.equipped.title,
                rank = system.rank,
                grade = system.grade,
            ),
        )
    }
}

/**
 * Verse System dashboard: rank, XP, daily quest, extra video,
 * collection of themes/banners/frames/titles with escalating luxury,
 * future-chat identity preview, donation XP explainer and ledger.
 */
class SystemDashboardScreen : Screen() {
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current
        val screenModel = rememberScreenModel { SystemDashboardScreenModel() }
        val state by screenModel.state.collectAsState()
        LaunchedEffect(Unit) {
            screenModel.load(context)
            StartIoRewarded.preload(context)
        }
        val snackbar = remember { SnackbarHostState() }
        var pendingWatchKind by remember { mutableStateOf<String?>(null) }
        var showConsentSettings by remember { mutableStateOf(false) }
        if (showConsentSettings) {
            SystemAdConsentSheet { showConsentSettings = false }
        }
        if (pendingWatchKind != null) {
            SystemAdConsentSheet { choice ->
                val kind = pendingWatchKind
                pendingWatchKind = null
                if (choice != null && kind != null) screenModel.watchAd(context, kind)
            }
        }

        val xpGainedText =
            state.message?.let { msg ->
                when (msg) {
                    is SystemDashboardScreenModel.Message.XpGained -> {
                        stringResource(MR.strings.verse_system_xp_gained, msg.xp)
                    }

                    SystemDashboardScreenModel.Message.AdUnavailable -> {
                        stringResource(MR.strings.verse_system_ad_unavailable)
                    }

                    SystemDashboardScreenModel.Message.AdNotCompleted -> {
                        stringResource(MR.strings.verse_system_ad_not_completed)
                    }

                    SystemDashboardScreenModel.Message.AlreadyClaimed -> {
                        stringResource(MR.strings.verse_system_already_claimed)
                    }
                }
            }
        val rankUpMessage =
            state.message as? SystemDashboardScreenModel.Message.XpGained
        LaunchedEffect(xpGainedText) {
            if (xpGainedText != null && rankUpMessage?.rankUp != true) {
                snackbar.showSnackbar(xpGainedText)
                screenModel.clearMessage()
            }
        }

        Scaffold(
            topBar = {
                AppBar(
                    navigateUp = navigator::pop,
                    title = stringResource(MR.strings.verse_system_title),
                )
            },
            snackbarHost = { SnackbarHost(snackbar) },
            containerColor = Color(0xFF05070D),
        ) { padding ->
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .background(Color(0xFF05070D)),
            ) {
                when {
                    state.loading -> {
                        CircularProgressIndicator(
                            Modifier.align(Alignment.Center),
                            color = SystemVisuals.gold,
                        )
                    }

                    state.signInRequired -> {
                        SystemNotice(
                            title = stringResource(MR.strings.verse_system_sign_in_required),
                            body = stringResource(MR.strings.verse_system_sign_in_body),
                        )
                    }

                    state.error || state.system == null -> {
                        SystemNotice(
                            title = stringResource(MR.strings.verse_system_loading_error),
                            body = "",
                            actionLabel = stringResource(MR.strings.verse_system_retry),
                            onAction = { screenModel.load(context) },
                        )
                    }

                    else -> {
                        SystemDashboardContent(
                            system = state.system!!,
                            leaderboard = state.leaderboard,
                            busyKind = state.busyKind,
                            onWatch = { kind ->
                                if (StartIoRewarded.consentChoice(context) == null) {
                                    pendingWatchKind = kind
                                } else {
                                    screenModel.watchAd(context, kind)
                                }
                            },
                            onEquip = { screenModel.equip(context, it) },
                            onPrivacy = { showConsentSettings = true },
                            onSupport = {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse("https://asgardverse.com/support")),
                                )
                            },
                        )
                    }
                }
                if (rankUpMessage?.rankUp == true && state.system != null) {
                    SystemRankUpCeremony(
                        rank = state.system!!.rank,
                        grade = state.system!!.grade,
                        title = stringResource(MR.strings.verse_system_rank_up_title),
                        subtitle = stringResource(MR.strings.verse_system_rank_up_subtitle),
                        onDismiss = { screenModel.clearMessage() },
                    )
                }
            }
        }
    }
}

@Composable
private fun SystemNotice(
    title: String,
    body: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(title, color = SystemVisuals.textPrimary, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        if (body.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(body, color = SystemVisuals.textSecondary, textAlign = TextAlign.Center)
        }
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = onAction,
                colors = ButtonDefaults.buttonColors(containerColor = SystemVisuals.gold),
            ) { Text(actionLabel, color = Color.Black) }
        }
    }
}

@Composable
private fun SystemPanel(content: @Composable () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(SystemVisuals.panel)
            .border(1.dp, SystemVisuals.gold.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
            .padding(16.dp),
    ) { content() }
}

@Composable
private fun SystemDashboardContent(
    system: SystemState,
    leaderboard: SystemLeaderboard?,
    busyKind: String?,
    onWatch: (String) -> Unit,
    onEquip: (String) -> Unit,
    onPrivacy: () -> Unit,
    onSupport: () -> Unit,
) {
    var tab by remember { mutableIntStateOf(0) }
    val slots = listOf("theme", "banner", "frame", "title")
    val themeVisual = SystemVisuals.of(system.equipped.theme)
    val bannerVisual = SystemVisuals.of(system.equipped.banner)
    val frameVisual = SystemVisuals.of(system.equipped.frame)

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding =
        androidx.compose.foundation.layout
            .PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            // Player status over equipped banner
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .border(1.dp, themeVisual.primary.copy(alpha = 0.7f), RoundedCornerShape(6.dp)),
            ) {
                SystemBannerArt(bannerVisual, Modifier.fillMaxWidth().height(190.dp))
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SystemAvatarFrame(
                            frameVisual,
                            system.username ?: "V",
                            modifier = Modifier.size(72.dp),
                        )
                        Spacer(Modifier.size(14.dp))
                        Column {
                            Text(
                                system.username ?: "Verse",
                                color = SystemVisuals.textPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 20.sp,
                            )
                            Text(
                                systemItemName(system.equipped.title),
                                color = SystemVisuals.of(system.equipped.title).primary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        SystemRankEmblem(system.rank, system.grade)
                    }
                    Spacer(Modifier.height(14.dp))
                    val nextXp = system.nextRankXp ?: system.xp
                    Text(
                        stringResource(
                            MR.strings.verse_system_xp_progress,
                            system.xp.toInt(),
                            nextXp.toInt(),
                        ),
                        color = SystemVisuals.textPrimary,
                        fontSize = 13.sp,
                    )
                    Spacer(Modifier.height(6.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(Color.White.copy(alpha = 0.12f)),
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth(system.progress.toFloat().coerceIn(0f, 1f))
                                .height(10.dp)
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(themeVisual.primary, SystemVisuals.goldBright),
                                    ),
                                ),
                        )
                    }
                    if (system.nextRank != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            stringResource(MR.strings.verse_system_next_rank, system.nextRank!!),
                            color = SystemVisuals.textSecondary,
                            fontSize = 12.sp,
                        )
                    }
                }
            }
        }

        if (system.isAdmin) {
            item {
                SystemPanel { SystemAdminPanel() }
            }
        }

        item {
            SystemPanel {
                Column {
                    Text(
                        stringResource(MR.strings.verse_system_daily_quest),
                        color = SystemVisuals.goldBright,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(MR.strings.verse_system_how_body),
                        color = SystemVisuals.textSecondary,
                        fontSize = 13.sp,
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = { onWatch("daily") },
                        enabled = !system.daily.claimed && busyKind == null,
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = SystemVisuals.gold),
                    ) {
                        Text(
                            if (system.daily.claimed) {
                                stringResource(MR.strings.verse_system_claimed)
                            } else {
                                stringResource(MR.strings.verse_system_watch_claim, system.daily.xp)
                            },
                            color = Color.Black,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = { onWatch("extra") },
                        enabled = !system.daily.extraClaimed && busyKind == null,
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                    ) {
                        Text(
                            if (system.daily.extraClaimed) {
                                stringResource(MR.strings.verse_system_claimed)
                            } else {
                                stringResource(MR.strings.verse_system_extra_video, system.daily.extraXp)
                            },
                            color = SystemVisuals.goldBright,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(MR.strings.verse_system_resets_midnight),
                        color = SystemVisuals.textSecondary,
                        fontSize = 12.sp,
                    )
                    if (busyKind != null) {
                        Spacer(Modifier.height(10.dp))
                        CircularProgressIndicator(color = SystemVisuals.gold, modifier = Modifier.size(22.dp))
                    }
                }
            }
        }

        item {
            SystemPanel {
                Column {
                    Text(
                        stringResource(MR.strings.verse_system_collection),
                        color = SystemVisuals.goldBright,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                    )
                    TabRow(selectedTabIndex = tab, containerColor = Color.Transparent) {
                        slots.forEachIndexed { index, slot ->
                            Tab(
                                selected = tab == index,
                                onClick = { tab = index },
                                text = {
                                    Text(
                                        stringResource(
                                            when (slot) {
                                                "theme" -> MR.strings.verse_system_themes
                                                "banner" -> MR.strings.verse_system_banners
                                                "frame" -> MR.strings.verse_system_frames
                                                else -> MR.strings.verse_system_titles
                                            },
                                        ),
                                        color =
                                        if (tab == index) {
                                            SystemVisuals.goldBright
                                        } else {
                                            SystemVisuals.textSecondary
                                        },
                                        fontSize = 12.sp,
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }

        val slotItems = system.catalog.filter { it.slot == slots[tab] }
        items(slotItems.chunked(2)) { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                pair.forEach { item ->
                    val visual = SystemVisuals.of(item.id)
                    val equipped =
                        when (item.slot) {
                            "theme" -> system.equipped.theme == item.id
                            "banner" -> system.equipped.banner == item.id
                            "frame" -> system.equipped.frame == item.id
                            else -> system.equipped.title == item.id
                        }
                    Column(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(6.dp))
                            .background(SystemVisuals.panelRaised)
                            .border(
                                1.dp,
                                if (equipped) visual.primary else Color.White.copy(alpha = 0.12f),
                                RoundedCornerShape(6.dp),
                            ).clickable(enabled = item.unlocked && !equipped) { onEquip(item.id) }
                            .padding(10.dp),
                    ) {
                        // Real previews: theme paints a mini Verse phone,
                        // banner/frame/title sit on a real profile card.
                        when (item.slot) {
                            "banner" -> {
                                SystemProfilePreview(
                                    username = system.username ?: "Verse",
                                    rank = system.rank,
                                    grade = system.grade,
                                    titleName = systemItemName(system.equipped.title),
                                    banner = visual,
                                    frame = frameVisual,
                                    title = SystemVisuals.of(system.equipped.title),
                                    modifier = Modifier.fillMaxWidth().height(104.dp),
                                )
                            }

                            "frame" -> {
                                SystemProfilePreview(
                                    username = system.username ?: "Verse",
                                    rank = system.rank,
                                    grade = system.grade,
                                    titleName = systemItemName(system.equipped.title),
                                    banner = bannerVisual,
                                    frame = visual,
                                    title = SystemVisuals.of(system.equipped.title),
                                    modifier = Modifier.fillMaxWidth().height(104.dp),
                                )
                            }

                            "title" -> {
                                SystemProfilePreview(
                                    username = system.username ?: "Verse",
                                    rank = system.rank,
                                    grade = system.grade,
                                    titleName = systemItemName(item.id),
                                    banner = bannerVisual,
                                    frame = frameVisual,
                                    title = visual,
                                    modifier = Modifier.fillMaxWidth().height(104.dp),
                                )
                            }

                            else -> {
                                SystemThemeArt(visual, Modifier.fillMaxWidth().height(104.dp))
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            systemItemName(item.id),
                            color = SystemVisuals.textPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                        )
                        Text(
                            when {
                                equipped -> {
                                    stringResource(MR.strings.verse_system_equipped)
                                }

                                item.unlocked -> {
                                    stringResource(MR.strings.verse_system_equip)
                                }

                                else -> {
                                    stringResource(
                                        MR.strings.verse_system_locked_xp,
                                        item.unlockXp.toInt(),
                                    )
                                }
                            },
                            color = if (equipped) visual.primary else SystemVisuals.textSecondary,
                            fontSize = 12.sp,
                        )
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }

        if (leaderboard != null && leaderboard.top.isNotEmpty()) {
            item {
                SystemPanel {
                    Column {
                        Text(
                            stringResource(MR.strings.verse_system_leaderboard),
                            color = SystemVisuals.goldBright,
                            fontWeight = FontWeight.Black,
                            fontSize = 17.sp,
                        )
                        val minsLeft =
                            ((leaderboard.nextUpdateMs - System.currentTimeMillis()) / 60_000)
                                .coerceIn(0, 60)
                        Text(
                            stringResource(
                                MR.strings.verse_system_leaderboard_updates,
                                minsLeft.toInt(),
                            ),
                            color = SystemVisuals.textSecondary,
                            fontSize = 12.sp,
                        )
                        Spacer(Modifier.height(12.dp))
                        leaderboard.top.forEach { entry ->
                            val medal =
                                when (entry.position) {
                                    1 -> Color(0xFFFFD36A)
                                    2 -> Color(0xFFCFD8DC)
                                    3 -> Color(0xFFCD7F32)
                                    else -> SystemVisuals.textSecondary
                                }
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .border(
                                        if (entry.isMe) 1.5.dp else 1.dp,
                                        if (entry.isMe) {
                                            SystemVisuals.goldBright
                                        } else {
                                            Color.White.copy(alpha = 0.1f)
                                        },
                                        RoundedCornerShape(10.dp),
                                    ),
                            ) {
                                SystemProfilePreview(
                                    username = entry.username,
                                    avatarUrl = entry.avatarUrl,
                                    rank = entry.rank,
                                    grade = entry.grade,
                                    titleName = systemItemName(entry.equipped.title),
                                    banner = SystemVisuals.of(entry.equipped.banner),
                                    frame = SystemVisuals.of(entry.equipped.frame),
                                    title = SystemVisuals.of(entry.equipped.title),
                                    modifier = Modifier.fillMaxWidth().height(86.dp),
                                )
                                Text(
                                    "#${entry.position}",
                                    color = medal,
                                    fontWeight = FontWeight.Black,
                                    fontSize = 18.sp,
                                    modifier = Modifier.align(Alignment.TopStart).padding(10.dp),
                                )
                                Text(
                                    "${entry.xp} XP" +
                                        if (entry.isMe) {
                                            " · " + stringResource(MR.strings.verse_system_leaderboard_you)
                                        } else {
                                            ""
                                        },
                                    color = SystemVisuals.goldBright,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp),
                                )
                            }
                        }
                        val me = leaderboard.me
                        if (me != null && leaderboard.top.none { it.isMe }) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                stringResource(
                                    MR.strings.verse_system_leaderboard_position,
                                    me.position,
                                ) + " · ${me.xp} XP",
                                color = SystemVisuals.goldBright,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                            )
                        }
                    }
                }
            }
        }

        item {
            SystemPanel {
                Column {
                    Text(
                        stringResource(MR.strings.verse_system_chat_preview),
                        color = SystemVisuals.goldBright,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(MR.strings.verse_system_chat_preview_body),
                        color = SystemVisuals.textSecondary,
                        fontSize = 13.sp,
                    )
                    Spacer(Modifier.height(12.dp))
                    SystemProfilePreview(
                        username = system.username ?: "Verse",
                        rank = system.rank,
                        grade = system.grade,
                        titleName = systemItemName(system.equipped.title),
                        banner = bannerVisual,
                        frame = frameVisual,
                        title = SystemVisuals.of(system.equipped.title),
                        modifier = Modifier.fillMaxWidth().height(110.dp),
                    )
                }
            }
        }

        item {
            SystemPanel {
                Column {
                    Text(
                        stringResource(MR.strings.verse_system_donation_title),
                        color = SystemVisuals.goldBright,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(
                            MR.strings.verse_system_donation_body,
                            system.donationXpPerUsd,
                        ),
                        color = SystemVisuals.textSecondary,
                        fontSize = 13.sp,
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = onSupport,
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = SystemVisuals.gold),
                    ) {
                        Text(
                            stringResource(MR.strings.verse_system_support_now),
                            color = Color.Black,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }

        item {
            Button(
                onClick = onPrivacy,
                modifier = Modifier.fillMaxWidth().height(48.dp),
                colors =
                ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF101827),
                    contentColor = SystemVisuals.textSecondary,
                ),
            ) {
                Text(stringResource(MR.strings.verse_system_consent_title))
            }
        }

        if (system.recent.isNotEmpty()) {
            item {
                Text(
                    stringResource(MR.strings.verse_system_recent),
                    color = SystemVisuals.goldBright,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                )
            }
            items(system.recent) { entry ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(entry.kind, color = SystemVisuals.textSecondary, fontSize = 13.sp)
                    Text(
                        "+${entry.xp} XP",
                        color = SystemVisuals.goldBright,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
fun systemItemName(id: String): String {
    val res =
        when (id) {
            "theme_verse_gold" -> MR.strings.verse_system_item_theme_verse_gold
            "theme_midnight_cyan" -> MR.strings.verse_system_item_theme_midnight_cyan
            "theme_crimson_alert" -> MR.strings.verse_system_item_theme_crimson_alert
            "theme_violet_gate" -> MR.strings.verse_system_item_theme_violet_gate
            "theme_emerald_archive" -> MR.strings.verse_system_item_theme_emerald_archive
            "theme_solar_monarch" -> MR.strings.verse_system_item_theme_solar_monarch
            "theme_void_sovereign" -> MR.strings.verse_system_item_theme_void_sovereign
            "theme_shadow_monarch" -> MR.strings.verse_system_item_theme_shadow_monarch
            "theme_monarch_eclipse" -> MR.strings.verse_system_item_theme_monarch_eclipse
            "theme_asgard_winged" -> MR.strings.verse_system_item_theme_asgard_winged
            "banner_dark_library" -> MR.strings.verse_system_item_banner_dark_library
            "banner_iron_gate" -> MR.strings.verse_system_item_banner_iron_gate
            "banner_golden_wings" -> MR.strings.verse_system_item_banner_golden_wings
            "banner_red_grid" -> MR.strings.verse_system_item_banner_red_grid
            "banner_starfall" -> MR.strings.verse_system_item_banner_starfall
            "banner_shadow_archive" -> MR.strings.verse_system_item_banner_shadow_archive
            "banner_crown" -> MR.strings.verse_system_item_banner_crown
            "banner_nebula_throne" -> MR.strings.verse_system_item_banner_nebula_throne
            "banner_monarch_throne" -> MR.strings.verse_system_item_banner_monarch_throne
            "banner_asgard_gate" -> MR.strings.verse_system_item_banner_asgard_gate
            "frame_bronze" -> MR.strings.verse_system_item_frame_bronze
            "frame_iron" -> MR.strings.verse_system_item_frame_iron
            "frame_cyan_system" -> MR.strings.verse_system_item_frame_cyan_system
            "frame_crimson_alert" -> MR.strings.verse_system_item_frame_crimson_alert
            "frame_violet_rift" -> MR.strings.verse_system_item_frame_violet_rift
            "frame_golden_laurel" -> MR.strings.verse_system_item_frame_golden_laurel
            "frame_sovereign_crown" -> MR.strings.verse_system_item_frame_sovereign_crown
            "frame_void_animated" -> MR.strings.verse_system_item_frame_void_animated
            "frame_monarch_eclipse" -> MR.strings.verse_system_item_frame_monarch_eclipse
            "frame_asgard_wings" -> MR.strings.verse_system_item_frame_asgard_wings
            "title_awakened" -> MR.strings.verse_system_item_title_awakened
            "title_seeker" -> MR.strings.verse_system_item_title_seeker
            "title_adept" -> MR.strings.verse_system_item_title_adept
            "title_hunter" -> MR.strings.verse_system_item_title_hunter
            "title_vanguard" -> MR.strings.verse_system_item_title_vanguard
            "title_sovereign" -> MR.strings.verse_system_item_title_sovereign
            "title_ascendant" -> MR.strings.verse_system_item_title_ascendant
            "title_shadow" -> MR.strings.verse_system_item_title_shadow
            "title_monarch" -> MR.strings.verse_system_item_title_monarch
            "title_asgard" -> MR.strings.verse_system_item_title_asgard
            else -> MR.strings.verse_system_title
        }
    return stringResource(res)
}
