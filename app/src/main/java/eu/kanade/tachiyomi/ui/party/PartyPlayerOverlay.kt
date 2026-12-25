package eu.kanade.tachiyomi.ui.party

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import eu.kanade.tachiyomi.data.metadata.WorkMetadataService
import eu.kanade.tachiyomi.data.stats.ActivityRepository
import eu.kanade.tachiyomi.ui.player.PlayerViewModel
import eu.kanade.tachiyomi.util.system.toast
import `is`.xyz.mpv.MPVLib
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import tachiyomi.domain.backend.model.VerseWorkKey
import tachiyomi.domain.party.PartyLogic
import tachiyomi.domain.party.PartySyncState
import tachiyomi.i18n.MR
import tachiyomi.i18n.verse_party_adult_blocked
import tachiyomi.i18n.verse_party_chapter_changed
import tachiyomi.i18n.verse_party_error_generic
import tachiyomi.i18n.verse_party_notice_ended
import tachiyomi.i18n.verse_party_notice_expired
import tachiyomi.i18n.verse_party_notice_host_left
import tachiyomi.i18n.verse_party_notice_kicked
import tachiyomi.i18n.verse_party_sync_failed
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * Watch-party glue inside the player: host position/play-state
 * pushes (manager throttles steady ticks to 5s, pause/seek/episode
 * changes are material and go at once) and guest follow with drift
 * correction (seek only beyond 2.5s, play/pause matched at once).
 * Episode changes surface in the bar; the guest loads the episode
 * from their own source — Verse hosts no content.
 */
@Composable
fun PartyPlayerOverlay(
    manager: PartyManager,
    viewModel: PlayerViewModel,
    onOpenLobby: (PartyCreateContext?) -> Unit,
    onSearchTitle: (String) -> Unit,
) {
    val context = LocalContext.current
    val partyState by manager.state.collectAsState()
    val adultAllowed by manager.adultAllowedFlow.collectAsState()
    val anime by viewModel.currentAnime.collectAsState()
    val episode by viewModel.currentEpisode.collectAsState()
    val position by viewModel.pos.collectAsState()
    val paused by viewModel.paused.collectAsState()
    val controlsShown by viewModel.controlsShown.collectAsState()

    // Render gate: adult room hidden below ALL tier at once.
    val room = partyState.room?.takeIf { !it.isAdult || adultAllowed }
    val workKey = anime?.let { VerseWorkKey.forWork(it.anilistId, it.title, "anime") }
    val matchesWork = room != null &&
        room.kind == PartyLogic.KIND_ANIME &&
        room.workKey == workKey
    val episodeNumber = episode?.episode_number?.toDouble()

    // Party adult verdict, owner policy via AdultPolicy:
    // only literal hentai/pornographic works are adult
    // (explicit tag; metadata signals need matchConfidence
    // >= 3, AniList isAdult only with an NSFW source).
    // Mature/ecchi/violence/unknown/clean genres and an NSFW
    // source by itself are allowed. Create awaits metadata
    // while [metadataSettled] is false.
    var metadataExplicit by remember(anime?.id) { mutableStateOf(false) }
    var metadataSettled by remember(anime?.id) { mutableStateOf(false) }
    LaunchedEffect(anime?.id) {
        val current = anime ?: return@LaunchedEffect
        metadataExplicit = false
        metadataSettled = false
        try {
            val meta = Injekt.get<WorkMetadataService>().getMetadata(
                title = current.title,
                isAnime = true,
                anilistId = current.anilistId,
                entrySourceId = current.source,
                entryUrl = current.url,
            )
            metadataExplicit = meta != null &&
                PartyLogic.explicitHentaiIsAdult(
                    genres = emptyList(),
                    metadataGenres = meta.genres,
                    metadataAdult = meta.isAdult,
                    metadataConfidence = meta.matchConfidence,
                    sourceIsNsfw = ActivityRepository
                        .isAdultAnimeSource(current.source),
                )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            metadataExplicit = false
        } finally {
            metadataSettled = true
        }
    }

    // Notices on the player surface (kicked/ended/chapter/...).
    val noticeKicked = stringResource(MR.strings.verse_party_notice_kicked)
    val noticeEnded = stringResource(MR.strings.verse_party_notice_ended)
    val noticeExpired = stringResource(MR.strings.verse_party_notice_expired)
    val noticeHostLeft = stringResource(MR.strings.verse_party_notice_host_left)
    val noticeAdult = stringResource(MR.strings.verse_party_adult_blocked)
    val noticeSyncFailed = stringResource(MR.strings.verse_party_sync_failed)
    val noticeChapter = stringResource(
        MR.strings.verse_party_chapter_changed,
        "%1\$s",
    )
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            manager.notices.collect { event ->
                when (event.notice) {
                    PartyNotice.KICKED -> context.toast(noticeKicked)

                    PartyNotice.ENDED -> context.toast(noticeEnded)

                    PartyNotice.EXPIRED -> context.toast(noticeExpired)

                    PartyNotice.HOST_LEFT -> context.toast(noticeHostLeft)

                    PartyNotice.ADULT_BLOCKED -> context.toast(noticeAdult)

                    PartyNotice.SYNC_FAILED -> context.toast(noticeSyncFailed)

                    PartyNotice.CHAPTER_CHANGED -> context.toast(
                        noticeChapter.replace("%1\$s", formatChapter(event.chapter)),
                    )

                    PartyNotice.REACTION -> context.toast(
                        partyReactionEmoji(event.reaction) + " " + event.displayName,
                    )

                    else -> Unit
                }
            }
        }
    }

    // Host sync push. Position stays fractional seconds
    // end-to-end; a material seek (jump beyond normal playback
    // advance) forces an immediate push instead of waiting for
    // the steady-state throttle. Pause/play/episode changes are
    // material in the manager and also go at once.
    var lastHostPosition by remember(room?.code) { mutableStateOf<Float?>(null) }
    var lastHostTickMs by remember(room?.code) { mutableStateOf(0L) }
    LaunchedEffect(
        room?.code,
        room?.syncEnabled,
        episode?.id,
        paused,
        position.toInt(),
    ) {
        val nowMs = System.currentTimeMillis()
        val prevPosition = lastHostPosition
        val elapsedSeconds = if (lastHostTickMs > 0L) {
            (nowMs - lastHostTickMs) / 1000.0
        } else {
            0.0
        }
        val expectedAdvance = if (paused) 0.0 else elapsedSeconds
        val seeked = prevPosition != null &&
            kotlin.math.abs(
                (position - prevPosition).toDouble() - expectedAdvance,
            ) > 3.0
        lastHostPosition = position
        lastHostTickMs = nowMs
        if (matchesWork && manager.canControl(room) &&
            episodeNumber != null && episodeNumber >= 0
        ) {
            manager.pushHostSync(
                PartySyncState(
                    kind = PartyLogic.KIND_ANIME,
                    chapter = episodeNumber,
                    positionSeconds = position.toDouble(),
                    playing = !paused,
                ),
                force = seeked,
            )
        }
    }

    // Guest follow with drift correction, checked every second
    // (not only on host ticks): a seek that landed before the
    // duration was known retries once duration > 0, and manual
    // pause/play or drift away from a static host state is
    // corrected while follow + sync are on. Reads the latest
    // manager state each tick, never a stale closure.
    // Base speed captured when follow engages; rate nudges are
    // relative to it and restored when drift closes / follow ends.
    var baseSpeed by remember(room?.code) { mutableStateOf<Float?>(null) }
    var rateNudged by remember(room?.code) { mutableStateOf(false) }
    fun restoreRate() {
        if (rateNudged) {
            baseSpeed?.let { MPVLib.setPropertyDouble("speed", it.toDouble()) }
            rateNudged = false
        }
    }
    LaunchedEffect(
        room?.code,
        partyState.followHost,
        matchesWork,
        episode?.id,
        partyState.resyncCounter,
    ) {
        var resyncPending = partyState.resyncCounter > 0
        while (true) {
            val currentState = manager.state.value
            val currentRoom = currentState.room
                ?.takeIf { !it.isAdult || manager.adultAllowed }
            val currentEpisode = viewModel.currentEpisode.value
                ?.episode_number?.toDouble()
            if (currentRoom != null && currentState.followHost &&
                currentRoom.syncEnabled &&
                !manager.canControl(currentRoom) &&
                currentRoom.kind == PartyLogic.KIND_ANIME &&
                currentRoom.workKey == workKey &&
                currentEpisode != null
            ) {
                // Countdown sync: hold application until executeAt
                // (server time via clock offset).
                val executeAt = currentRoom.state.executeAt
                val serverNowEst = System.currentTimeMillis() +
                    currentState.clockOffsetMs
                if (executeAt > serverNowEst) {
                    delay((executeAt - serverNowEst).coerceAtMost(1_000L))
                    continue
                }
                if (baseSpeed == null) {
                    baseSpeed = viewModel.playbackSpeed.value
                }
                when (
                    val action = PartyLogic.animeFollowActionV2(
                        host = currentRoom.state,
                        myEpisode = currentEpisode,
                        myPositionSeconds = viewModel.pos.value.toDouble(),
                        myPlaying = !viewModel.paused.value,
                        deviceNowMs = System.currentTimeMillis(),
                        clockOffsetMs = currentState.clockOffsetMs,
                        force = resyncPending,
                    )
                ) {
                    is PartyLogic.FollowAction.SeekTo -> {
                        restoreRate()
                        if (viewModel.duration.value > 0f) {
                            viewModel.seekToSeconds(action.positionSeconds)
                            resyncPending = false
                        }
                        if (action.playing) {
                            viewModel.unpause()
                        } else {
                            viewModel.pause()
                        }
                    }

                    is PartyLogic.FollowAction.SetPlaying -> {
                        restoreRate()
                        if (action.playing) {
                            viewModel.unpause()
                        } else {
                            viewModel.pause()
                        }
                    }

                    is PartyLogic.FollowAction.AdjustRate -> {
                        val base = baseSpeed ?: viewModel.playbackSpeed.value
                        MPVLib.setPropertyDouble(
                            "speed",
                            (base * action.rateFactor).toDouble(),
                        )
                        rateNudged = true
                    }

                    is PartyLogic.FollowAction.ChapterChanged -> {
                        restoreRate()
                        if (currentRoom.autoChapterFollow) {
                            viewModel.loadEpisodeByNumber(action.chapter)
                        }
                    }

                    else -> restoreRate()
                }
            } else {
                restoreRate()
            }
            delay(250L)
        }
    }

    if (controlsShown || room != null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 84.dp),
            contentAlignment = Alignment.BottomCenter,
        ) {
            PartyFloatingOverlay(manager = manager)
            PartyBar(
                manager = manager,
                matchesWork = matchesWork,
                onOpenLobby = {
                    val currentAnime = anime
                    val context = if (currentAnime != null && episodeNumber != null &&
                        room == null && manager.savedRoomCode == null
                    ) {
                        PartyCreateContext(
                            kind = PartyLogic.KIND_ANIME,
                            workKey = VerseWorkKey.forWork(
                                currentAnime.anilistId,
                                currentAnime.title,
                                "anime",
                            ),
                            title = currentAnime.title,
                            chapter = episodeNumber.coerceAtLeast(0.0),
                            positionSeconds = position.toDouble(),
                            playing = !paused,
                            // Owner policy: explicit hentai
                            // only (entry tag or metadata
                            // signal above).
                            isAdult = PartyLogic
                                .hasExplicitHentaiTag(
                                    currentAnime.genre.orEmpty(),
                                ) || metadataExplicit,
                            myChapter = episodeNumber,
                            myPositionSeconds = position.toDouble(),
                            entryGenres = currentAnime.genre.orEmpty(),
                            anilistId = currentAnime.anilistId,
                            sourceId = currentAnime.source,
                            entryUrl = currentAnime.url,
                            metadataSettled = metadataSettled,
                            sourceIsNsfw = ActivityRepository
                                .isAdultAnimeSource(currentAnime.source),
                        )
                    } else {
                        null
                    }
                    onOpenLobby(context)
                },
                onSearchTitle = onSearchTitle,
                hostChapterMismatch = room?.takeIf {
                    matchesWork && !manager.isHost(it) &&
                        partyState.followHost && it.syncEnabled &&
                        episodeNumber != null &&
                        it.state.chapter != episodeNumber
                }?.state?.chapter,
                onLoadHostChapter = {
                    val hostChapter = room?.state?.chapter
                    if (hostChapter == null ||
                        !viewModel.loadEpisodeByNumber(hostChapter)
                    ) {
                        context.toast(MR.strings.verse_party_error_generic)
                    }
                },
            )
        }
    }
}
