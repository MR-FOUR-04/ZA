/*
 * Copyright 2024 Abdallah Mehiz
 * https://github.com/abdallahmehiz/mpvKt
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

/*
 * Code is a mix between PlayerViewModel from mpvKt and the former
 * PlayerViewModel from Aniyomi.
 */

package eu.kanade.tachiyomi.ui.player

import android.app.Application
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.media.AudioManager
import android.net.Uri
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.os.ConfigurationCompat
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import dev.icerock.moko.resources.StringResource
import eu.kanade.domain.base.BasePreferences
import eu.kanade.domain.entries.anime.interactor.SetAnimeViewerFlags
import eu.kanade.domain.items.episode.model.toDbEpisode
import eu.kanade.domain.source.anime.interactor.GetAnimeIncognitoState
import eu.kanade.domain.track.anime.interactor.TrackEpisode
import eu.kanade.domain.track.service.TrackPreferences
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.presentation.more.settings.screen.player.custombutton.CustomButtonFetchState
import eu.kanade.presentation.more.settings.screen.player.custombutton.getButtons
import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.animesource.model.ChapterType
import eu.kanade.tachiyomi.animesource.model.Hoster
import eu.kanade.tachiyomi.animesource.model.SerializableHoster.Companion.toHosterList
import eu.kanade.tachiyomi.animesource.model.ThumbnailInfo
import eu.kanade.tachiyomi.animesource.model.TileInfo
import eu.kanade.tachiyomi.animesource.model.TimeStamp
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import eu.kanade.tachiyomi.crash.CrashReporter
import eu.kanade.tachiyomi.data.database.models.anime.Episode
import eu.kanade.tachiyomi.data.database.models.anime.isRecognizedNumber
import eu.kanade.tachiyomi.data.database.models.anime.toDomainEpisode
import eu.kanade.tachiyomi.data.download.anime.AnimeDownloadManager
import eu.kanade.tachiyomi.data.download.anime.model.AnimeDownload
import eu.kanade.tachiyomi.data.saver.Image
import eu.kanade.tachiyomi.data.saver.ImageSaver
import eu.kanade.tachiyomi.data.saver.Location
import eu.kanade.tachiyomi.data.stats.ActivityRepository
import eu.kanade.tachiyomi.data.stats.ActivityTemplate
import eu.kanade.tachiyomi.data.stats.PlayerActivityRecorder
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.data.track.anilist.Anilist
import eu.kanade.tachiyomi.data.track.myanimelist.MyAnimeList
import eu.kanade.tachiyomi.ui.player.controls.components.IndexedSegment
import eu.kanade.tachiyomi.ui.player.controls.components.sheets.HosterState
import eu.kanade.tachiyomi.ui.player.controls.components.sheets.getChangedAt
import eu.kanade.tachiyomi.ui.player.loader.EpisodeLoader
import eu.kanade.tachiyomi.ui.player.loader.HosterLoader
import eu.kanade.tachiyomi.ui.player.settings.GesturePreferences
import eu.kanade.tachiyomi.ui.player.settings.PlayerPreferences
import eu.kanade.tachiyomi.ui.player.utils.AniSkipApi
import eu.kanade.tachiyomi.ui.player.utils.ChapterUtils.Companion.getStringRes
import eu.kanade.tachiyomi.ui.player.utils.TrackSelect
import eu.kanade.tachiyomi.ui.reader.SaveImageNotifier
import eu.kanade.tachiyomi.util.editBackground
import eu.kanade.tachiyomi.util.editCover
import eu.kanade.tachiyomi.util.editThumbnail
import eu.kanade.tachiyomi.util.episode.filterDownloadedEpisodes
import eu.kanade.tachiyomi.util.lang.byteSize
import eu.kanade.tachiyomi.util.lang.takeBytes
import eu.kanade.tachiyomi.util.storage.DiskUtil
import eu.kanade.tachiyomi.util.storage.cacheImageDir
import eu.kanade.tachiyomi.util.system.toast
import `is`.xyz.mpv.MPVLib
import `is`.xyz.mpv.Utils
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import logcat.LogPriority
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.lang.launchNonCancellable
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.lang.withUIContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.category.anime.interactor.GetAnimeCategories
import tachiyomi.domain.custombuttons.interactor.GetCustomButtons
import tachiyomi.domain.custombuttons.model.CustomButton
import tachiyomi.domain.download.AnimeQualitySelector
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.entries.anime.interactor.GetAnime
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.history.anime.interactor.GetNextEpisodes
import tachiyomi.domain.history.anime.interactor.UpsertAnimeHistory
import tachiyomi.domain.history.anime.model.AnimeHistoryUpdate
import tachiyomi.domain.items.episode.interactor.GetEpisodesByAnimeId
import tachiyomi.domain.items.episode.interactor.UpdateEpisode
import tachiyomi.domain.items.episode.model.EpisodeUpdate
import tachiyomi.domain.items.episode.service.getEpisodeSort
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.source.anime.service.AnimeSourceManager
import tachiyomi.domain.stats.VerseActivityKind
import tachiyomi.domain.track.anime.interactor.GetAnimeTracks
import tachiyomi.i18n.MR
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.i18n.aniyomi.disable_auto_play
import tachiyomi.i18n.aniyomi.enable_auto_play
import tachiyomi.i18n.aniyomi.no_hosters
import tachiyomi.i18n.aniyomi.player_aniskip_dontskip
import tachiyomi.i18n.aniyomi.player_aniskip_dontskip_toast
import tachiyomi.i18n.aniyomi.player_aniskip_skip
import tachiyomi.i18n.aniyomi.player_intro_skipped
import tachiyomi.i18n.aniyomi.player_skip_action
import tachiyomi.i18n.aniyomi.select_hoster_from_empty_list
import tachiyomi.i18n.aniyomi.toast_sleep_timer_ended
import tachiyomi.i18n.error_saving_picture
import tachiyomi.i18n.off
import tachiyomi.i18n.verse_playback_failed
import tachiyomi.i18n.verse_player_episodes_finished
import tachiyomi.i18n.verse_player_first_episode
import tachiyomi.source.local.entries.anime.isLocal
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.Date
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.seconds

class PlayerViewModelProviderFactory : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
        return PlayerViewModel(extras.createSavedStateHandle()) as T
    }
}

/**
 * Operations that genuinely need the live [PlayerActivity]: its window
 * (brightness, status bars, display metrics, requested orientation),
 * PiP params, and the activity-owned playback entry points ([setVideo],
 * [changeEpisode], [setupCustomButtons]). String resolution also goes
 * through the host: Verse forces per-app locales via
 * AppCompatDelegate.setApplicationLocales, which before API 33 apply
 * only through the activity's attachBaseContext, so the application
 * context alone would resolve the system locale on API 26-32.
 *
 * The activity registers itself in onCreate and unregisters in
 * onDestroy, so the ViewModel never retains a destroyed activity
 * across a configuration change. Everything else the ViewModel needs
 * is served by the application context or by MPVLib directly.
 */
interface PlayerHost {
    fun setVideo(video: Video, generation: Int)
    fun changeEpisode(episodeId: Long, autoPlay: Boolean)
    fun setupCustomButtons(buttons: List<CustomButton>)
    fun refreshPipParams()
    fun setStatusBarsVisible(visible: Boolean)
    fun setWindowBrightness(brightness: Float)
    fun displayAspectRatio(): Double
    fun currentRequestedOrientation(): Int
    fun setRequestedOrientation(orientation: Int)
    fun localizedString(resource: StringResource, vararg args: Any): String
}

class PlayerViewModel @JvmOverloads constructor(
    private val savedState: SavedStateHandle,
    private val application: Application = Injekt.get(),
    private val sourceManager: AnimeSourceManager = Injekt.get(),
    private val downloadManager: AnimeDownloadManager = Injekt.get(),
    private val imageSaver: ImageSaver = Injekt.get(),
    private val downloadPreferences: DownloadPreferences = Injekt.get(),
    private val trackPreferences: TrackPreferences = Injekt.get(),
    private val trackEpisode: TrackEpisode = Injekt.get(),
    private val getAnime: GetAnime = Injekt.get(),
    private val getNextEpisodes: GetNextEpisodes = Injekt.get(),
    private val getEpisodesByAnimeId: GetEpisodesByAnimeId = Injekt.get(),
    private val getAnimeCategories: GetAnimeCategories = Injekt.get(),
    private val getTracks: GetAnimeTracks = Injekt.get(),
    private val upsertHistory: UpsertAnimeHistory = Injekt.get(),
    private val updateEpisode: UpdateEpisode = Injekt.get(),
    private val setAnimeViewerFlags: SetAnimeViewerFlags = Injekt.get(),
    internal val playerPreferences: PlayerPreferences = Injekt.get(),
    internal val gesturePreferences: GesturePreferences = Injekt.get(),
    private val basePreferences: BasePreferences = Injekt.get(),
    private val getCustomButtons: GetCustomButtons = Injekt.get(),
    private val trackSelect: TrackSelect = Injekt.get(),
    private val getIncognitoState: GetAnimeIncognitoState = Injekt.get(),
    private val libraryPreferences: LibraryPreferences = Injekt.get(),
    uiPreferences: UiPreferences = Injekt.get(),
) : ViewModel() {

    // The live activity, registered for exactly its lifetime (see
    // PlayerHost). Volatile: loadVideo reads it from IO threads while
    // register/unregister run on the main thread.
    @Volatile
    private var host: PlayerHost? = null

    // Custom buttons fetched in init, replayed to each newly
    // registered host: setupPlayerMPV recreates the scripts directory
    // on every activity creation, so a recreated activity's MPV
    // instance needs the buttons script written again.
    @Volatile
    private var fetchedCustomButtons: List<CustomButton>? = null

    // Guards the (host, fetchedCustomButtons, buttonsDeliveredHost)
    // triple so the init fetch (IO thread) and registerHost (main
    // thread) cannot interleave into a double setupCustomButtons:
    // whichever side claims delivery under the lock is the one that
    // calls it, exactly once per host instance.
    private val hostLock = Any()
    private var buttonsDeliveredHost: PlayerHost? = null

    fun registerHost(host: PlayerHost) {
        val buttons = synchronized(hostLock) {
            this.host = host
            fetchedCustomButtons?.takeIf { buttonsDeliveredHost !== host }
                ?.also { buttonsDeliveredHost = host }
        }
        buttons?.let { host.setupCustomButtons(it) }
    }

    fun unregisterHost(host: PlayerHost) {
        synchronized(hostLock) {
            if (this.host === host) {
                this.host = null
            }
            if (buttonsDeliveredHost === host) {
                buttonsDeliveredHost = null
            }
        }
    }

    /**
     * Resolve a player string in the app locale. The host (live
     * activity) is primary: its context carries the per-app locales
     * on every API level. The fallback wraps the application context
     * with AppCompatDelegate's application locales the same way
     * AppCompat's attachBaseContext does pre-API 33, so even the
     * no-host path (destroy/recreate gap) respects the app locale.
     */
    private fun localizedString(resource: StringResource, vararg args: Any): String =
        host?.localizedString(resource, *args)
            ?: fallbackLocalizedContext().stringResource(resource, *args)

    @Volatile
    private var fallbackContextCache: Pair<String, Context>? = null

    private fun fallbackLocalizedContext(): Context {
        val locales = AppCompatDelegate.getApplicationLocales()
        if (locales.isEmpty) return application
        val key = locales.toLanguageTags()
        fallbackContextCache?.let { (cachedKey, cached) ->
            if (cachedKey == key) return cached
        }
        val config = Configuration(application.resources.configuration)
        ConfigurationCompat.setLocales(config, locales)
        return application.createConfigurationContext(config).also {
            fallbackContextCache = key to it
        }
    }

    private val audioManager: AudioManager =
        application.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val _currentPlaylist = MutableStateFlow<List<Episode>>(emptyList())
    val currentPlaylist = _currentPlaylist.asStateFlow()

    private val _hasPreviousEpisode = MutableStateFlow(false)
    val hasPreviousEpisode = _hasPreviousEpisode.asStateFlow()

    private val _hasNextEpisode = MutableStateFlow(false)
    val hasNextEpisode = _hasNextEpisode.asStateFlow()

    private val _currentEpisode = MutableStateFlow<Episode?>(null)
    val currentEpisode = _currentEpisode.asStateFlow()

    private val _currentAnime = MutableStateFlow<Anime?>(null)
    val currentAnime = _currentAnime.asStateFlow()

    private val _currentSource = MutableStateFlow<AnimeSource?>(null)
    val currentSource = _currentSource.asStateFlow()

    private val _isEpisodeOnline = MutableStateFlow(false)
    val isEpisodeOnline = _isEpisodeOnline.asStateFlow()

    private val _isLoadingEpisode = MutableStateFlow(false)
    val isLoadingEpisode = _isLoadingEpisode.asStateFlow()

    private val _currentDecoder = MutableStateFlow(getDecoderFromValue(MPVLib.getPropertyString("hwdec")))
    val currentDecoder = _currentDecoder.asStateFlow()

    val mediaTitle = MutableStateFlow("")
    val animeTitle = MutableStateFlow("")

    val isLoading = MutableStateFlow(true)
    val playbackSpeed = MutableStateFlow(playerPreferences.playerSpeed().get())

    // Speed to re-apply when the next episode's file loads:
    // snapshotted at episode change so an mpv speed reset on
    // loadfile (or the pause in between) cannot silently drop
    // the user back to 1x on the new episode.
    @Volatile
    private var desiredPlaybackSpeed: Float = playbackSpeed.value

    // Verse stats recorder (idea 8): lazy, incognito never starts it.
    private val statsRecorder by lazy { PlayerActivityRecorder() }

    // Highest recognized episode number in the FULL unfiltered episode
    // list, cached per anime, for the stats work-completed bonus.
    private var statsFinalEpisodeCache: Pair<Long, Double>? = null

    private fun statsFinalEpisodeNumber(animeId: Long): Double {
        statsFinalEpisodeCache?.let { (cachedId, number) ->
            if (cachedId == animeId) return number
        }
        val number = runBlocking { getEpisodesByAnimeId.await(animeId) }
            .map { it.episodeNumber }.filter { it >= 0 }.maxOrNull() ?: -1.0
        statsFinalEpisodeCache = animeId to number
        return number
    }

    private val _subtitleTracks = MutableStateFlow<List<VideoTrack>>(emptyList())
    val subtitleTracks = _subtitleTracks.asStateFlow()
    private val _selectedSubtitles = MutableStateFlow(Pair(-1, -1))
    val selectedSubtitles = _selectedSubtitles.asStateFlow()

    private val _audioTracks = MutableStateFlow<List<VideoTrack>>(emptyList())
    val audioTracks = _audioTracks.asStateFlow()
    private val _selectedAudio = MutableStateFlow(-1)
    val selectedAudio = _selectedAudio.asStateFlow()

    val isLoadingTracks = MutableStateFlow(true)

    private val _hosterList = MutableStateFlow<List<Hoster>>(emptyList())
    val hosterList = _hosterList.asStateFlow()
    private val _isLoadingHosters = MutableStateFlow(true)
    val isLoadingHosters = _isLoadingHosters.asStateFlow()
    private val _hosterState = MutableStateFlow<List<HosterState>>(emptyList())
    val hosterState = _hosterState.asStateFlow()
    private val _hosterExpandedList = MutableStateFlow<List<Boolean>>(emptyList())
    val hosterExpandedList = _hosterExpandedList.asStateFlow()
    private val _selectedHosterVideoIndex = MutableStateFlow(Pair(-1, -1))
    val selectedHosterVideoIndex = _selectedHosterVideoIndex.asStateFlow()
    private val _currentVideo = MutableStateFlow<Video?>(null)
    val currentVideo = _currentVideo.asStateFlow()

    private val _chapters = MutableStateFlow<List<IndexedSegment>>(emptyList())
    val chapters = _chapters.asStateFlow()
    private val _currentChapter = MutableStateFlow<IndexedSegment?>(null)
    val currentChapter = _currentChapter.asStateFlow()
    private val _skipIntroText = MutableStateFlow<String?>(null)
    val skipIntroText = _skipIntroText.asStateFlow()

    private val _pos = MutableStateFlow(0f)
    val pos = _pos.asStateFlow()

    private val _seekPosition = MutableStateFlow(0f)
    val seekPosition = _seekPosition.asStateFlow()

    private val _isSeeking = MutableStateFlow(false)
    val isSeeking = _isSeeking.asStateFlow()

    private val _thumbnailImage = MutableStateFlow<ImageBitmap?>(null)
    val thumbnailImage = _thumbnailImage.asStateFlow()

    private val thumbnailInfo = MutableStateFlow<ThumbnailInfo?>(null)
    private val thumbnailTileCache =
        object : LinkedHashMap<Int, Bitmap>(4, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, Bitmap>?) = size > 3
        }
    private var thumbnailFetchJob: Job? = null

    val duration = MutableStateFlow(0f)

    private val _readAhead = MutableStateFlow(0f)
    val readAhead = _readAhead.asStateFlow()

    private val _paused = MutableStateFlow(false)
    val paused = _paused.asStateFlow()

    // False because the video shouldn't start paused
    private val _pausedState = MutableStateFlow<Boolean?>(false)
    val pausedState = _pausedState.asStateFlow()

    private val _controlsShown = MutableStateFlow(!playerPreferences.hideControls().get())
    val controlsShown = _controlsShown.asStateFlow()
    private val _seekBarShown = MutableStateFlow(!playerPreferences.hideControls().get())
    val seekBarShown = _seekBarShown.asStateFlow()
    private val _areControlsLocked = MutableStateFlow(false)
    val areControlsLocked = _areControlsLocked.asStateFlow()

    val playerUpdate = MutableStateFlow<PlayerUpdates>(PlayerUpdates.None)
    val isBrightnessSliderShown = MutableStateFlow(false)
    val isVolumeSliderShown = MutableStateFlow(false)
    val currentBrightness = MutableStateFlow(
        runCatching {
            Settings.System.getFloat(application.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
                .normalize(0f, 255f, 0f, 1f)
        }.getOrElse { 0f },
    )
    val currentVolume = MutableStateFlow(audioManager.getStreamVolume(AudioManager.STREAM_MUSIC))
    val currentMPVVolume = MutableStateFlow(MPVLib.getPropertyInt("volume"))
    var volumeBoostCap: Int = MPVLib.getPropertyInt("volume-max")

    // Pair(startingPosition, seekAmount)
    val gestureSeekAmount = MutableStateFlow<Pair<Int, Int>?>(null)

    val sheetShown = MutableStateFlow(Sheets.None)
    val panelShown = MutableStateFlow(Panels.None)
    val dialogShown = MutableStateFlow<Dialogs>(Dialogs.None)

    private val _dismissSheet = MutableStateFlow(false)
    val dismissSheet = _dismissSheet.asStateFlow()

    private val _seekText = MutableStateFlow<String?>(null)
    val seekText = _seekText.asStateFlow()
    private val _doubleTapSeekAmount = MutableStateFlow(0)
    val doubleTapSeekAmount = _doubleTapSeekAmount.asStateFlow()
    private val _isSeekingForwards = MutableStateFlow(false)
    val isSeekingForwards = _isSeekingForwards.asStateFlow()

    private var timerJob: Job? = null
    private val _remainingTime = MutableStateFlow(0)
    val remainingTime = _remainingTime.asStateFlow()

    val cachePath: String = application.cacheDir.path

    private val _customButtons = MutableStateFlow<CustomButtonFetchState>(CustomButtonFetchState.Loading)
    val customButtons = _customButtons.asStateFlow()

    private val _primaryButtonTitle = MutableStateFlow("")
    val primaryButtonTitle = _primaryButtonTitle.asStateFlow()

    private val _primaryButton = MutableStateFlow<CustomButton?>(null)
    val primaryButton = _primaryButton.asStateFlow()

    init {
        viewModelScope.launchIO {
            try {
                val buttons = getCustomButtons.getAll()
                // The old seeded '+85 s' button is removed by
                // migration; never surface it as the primary
                // button even if a database still carries it.
                buttons.firstOrNull {
                    it.isFavorite &&
                        !(
                            it.content.contains("user-data/current-anime/intro-length") &&
                                it.name.matches(Regex("""\+\d+ s"""))
                            )
                }?.let {
                    _primaryButton.update { _ -> it }
                    // If the button text is not empty, it has been set buy a lua script in which
                    // case we don't want to override it
                    if (_primaryButtonTitle.value.isEmpty()) {
                        setPrimaryCustomButtonTitle(it)
                    }
                }
                val deliverTo = synchronized(hostLock) {
                    fetchedCustomButtons = buttons
                    host?.takeIf { buttonsDeliveredHost !== it }
                        ?.also { buttonsDeliveredHost = it }
                }
                deliverTo?.setupCustomButtons(buttons)
                _customButtons.update { _ -> CustomButtonFetchState.Success(buttons.toImmutableList()) }
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e)
                _customButtons.update { _ -> CustomButtonFetchState.Error(e.message ?: "Unable to fetch buttons") }
            }
        }
    }

    /**
     * Starts a sleep timer/cancels the current timer if [seconds] is less than 1.
     */
    fun startTimer(seconds: Int) {
        timerJob?.cancel()
        _remainingTime.value = seconds
        if (seconds < 1) return
        timerJob = viewModelScope.launch {
            for (time in seconds downTo 0) {
                _remainingTime.value = time
                delay(1000)
            }
            pause()
            withUIContext { application.toast(localizedString(AYMR.strings.toast_sleep_timer_ended)) }
        }
    }

    fun isEpisodeOnline(): Boolean? {
        val anime = currentAnime.value ?: return null
        val episode = currentEpisode.value ?: return null
        val source = currentSource.value ?: return null
        return source is AnimeHttpSource &&
            !EpisodeLoader.isDownload(
                episode.toDomainEpisode()!!,
                anime,
            )
    }

    fun updateIsLoadingEpisode(value: Boolean) {
        _isLoadingEpisode.update { _ -> value }
    }

    /**
     * Write the filtered [episodeList] to the playlist flow.
     * With [generation] >= 0 the write is a generation-gated CAS
     * (see [updateIfCurrent]): a stale generation writes nothing
     * and returns null, so the caller aborts before its next
     * write. [selectedEpisodeId] >= 0 pins the filter's selected
     * episode to the caller's local episode instead of the
     * [episodeId] field, which a concurrent init may have
     * overwritten. Returns the filtered playlist that was
     * written, for the caller's local episode/index lookups.
     */
    private fun updateEpisodeList(
        episodeList: List<Episode>,
        generation: Int = -1,
        selectedEpisodeId: Long = -1L,
    ): List<Episode>? {
        val filtered = filterEpisodeList(
            episodeList,
            if (selectedEpisodeId != -1L) selectedEpisodeId else episodeId,
        )
        val applied = if (generation >= 0) {
            _currentPlaylist.updateIfCurrent(generation) { _ -> filtered }
        } else {
            _currentPlaylist.update { _ -> filtered }
            true
        }
        return if (applied) filtered else null
    }

    fun getDecoder() {
        _currentDecoder.update { getDecoderFromValue(MPVLib.getPropertyString("hwdec-current") ?: "no") }
    }

    // Mirrors AniyomiMPVView.TrackDelegate: -1 selects "no" track.
    private fun setMpvTrack(property: String, id: Int) {
        if (id == -1) {
            MPVLib.setPropertyString(property, "no")
        } else {
            MPVLib.setPropertyInt(property, id)
        }
    }

    fun updateDecoder(decoder: Decoder) {
        MPVLib.setPropertyString("hwdec", decoder.value)
    }

    val getTrackLanguage: (Int) -> String = {
        if (it != -1) {
            MPVLib.getPropertyString("track-list/$it/lang") ?: ""
        } else {
            localizedString(MR.strings.off)
        }
    }
    val getTrackTitle: (Int) -> String = {
        if (it != -1) {
            MPVLib.getPropertyString("track-list/$it/title") ?: ""
        } else {
            localizedString(MR.strings.off)
        }
    }
    val getTrackMPVId: (Int) -> Int = {
        if (it != -1) {
            MPVLib.getPropertyInt("track-list/$it/id")
        } else {
            -1
        }
    }
    val getTrackType: (Int) -> String? = {
        MPVLib.getPropertyString("track-list/$it/type")
    }

    private var trackLoadingJob: Job? = null
    fun loadTracks() {
        trackLoadingJob?.cancel()
        trackLoadingJob = viewModelScope.launch {
            val possibleTrackTypes = listOf("audio", "sub")
            val subTracks = mutableListOf<VideoTrack>()
            val audioTracks = mutableListOf(
                VideoTrack(-1, localizedString(MR.strings.off), null),
            )
            try {
                val tracksCount = MPVLib.getPropertyInt("track-list/count") ?: 0
                for (i in 0..<tracksCount) {
                    val type = getTrackType(i)
                    if (!possibleTrackTypes.contains(type) || type == null) continue
                    when (type) {
                        "sub" -> subTracks.add(VideoTrack(getTrackMPVId(i), getTrackTitle(i), getTrackLanguage(i)))
                        "audio" -> audioTracks.add(VideoTrack(getTrackMPVId(i), getTrackTitle(i), getTrackLanguage(i)))
                        else -> error("Unrecognized track type")
                    }
                }
            } catch (e: NullPointerException) {
                logcat(LogPriority.ERROR) { "Couldn't load tracks, probably cause mpv was destroyed" }
                return@launch
            }
            _subtitleTracks.update { subTracks }
            _audioTracks.update { audioTracks }

            if (!isLoadingTracks.value) {
                onFinishLoadingTracks()
            }
        }
    }

    /**
     * When all subtitle/audio tracks are loaded, select the preferred one based on preferences,
     * or select the first one in the list if trackSelect fails.
     */
    fun onFinishLoadingTracks() {
        val preferredSubtitle = trackSelect.getPreferredTrackIndex(subtitleTracks.value)
        (preferredSubtitle ?: subtitleTracks.value.firstOrNull())?.let {
            setMpvTrack("sid", it.id)
            setMpvTrack("secondary-sid", -1)
        }

        val preferredAudio = trackSelect.getPreferredTrackIndex(audioTracks.value, subtitle = false)
        (preferredAudio ?: audioTracks.value.getOrNull(1))?.let {
            setMpvTrack("aid", it.id)
        }

        isLoadingTracks.update { _ -> true }
        updateIsLoadingEpisode(false)
        setPausedState()
    }

    @Immutable
    data class VideoTrack(
        val id: Int,
        val name: String,
        val language: String?,
    )

    fun loadChapters() {
        val chapters = mutableListOf<IndexedSegment>()
        // A queued chapter-list observer event can run after the file
        // was unloaded, when MPV no longer reports these properties.
        // Mirror loadTracks: bail out / skip instead of force-unwrapping.
        val count = MPVLib.getPropertyInt("chapter-list/count") ?: return
        for (i in 0 until count) {
            val title = MPVLib.getPropertyString("chapter-list/$i/title")
            val time = MPVLib.getPropertyInt("chapter-list/$i/time") ?: continue
            chapters.add(
                IndexedSegment(
                    name = title,
                    start = time.toFloat(),
                    index = 0,
                ),
            )
        }
        updateChapters(chapters.sortedBy { it.start })
    }

    fun updateChapters(chapters: List<IndexedSegment>) {
        _chapters.update { _ -> chapters }
    }

    fun selectChapter(index: Int) {
        // The chapter sheet can hold a stale index after the chapter
        // list was replaced by a shorter one.
        val time = chapters.value.getOrNull(index)?.start ?: return
        seekTo(time.toInt())
    }

    fun updateChapter(index: Long) {
        if (chapters.value.isEmpty() || index == -1L) return
        _currentChapter.update { chapters.value.getOrNull(index.toInt()) ?: return }
    }

    fun addAudio(uri: Uri) {
        val url = uri.toString()
        val isContentUri = url.startsWith("content://")
        val path = (if (isContentUri) uri.openContentFd(application) else url)
            ?: return
        val name = if (isContentUri) uri.getFileName(application) else null
        if (name == null) {
            MPVLib.command(arrayOf("audio-add", path, "cached"))
        } else {
            MPVLib.command(arrayOf("audio-add", path, "cached", name))
        }
    }

    fun selectAudio(id: Int) {
        setMpvTrack("aid", id)
    }

    fun updateAudio(id: Int) {
        _selectedAudio.update { id }
    }

    fun addSubtitle(uri: Uri) {
        val url = uri.toString()
        val isContentUri = url.startsWith("content://")
        val path = (if (isContentUri) uri.openContentFd(application) else url)
            ?: return
        val name = if (isContentUri) uri.getFileName(application) else null
        if (name == null) {
            MPVLib.command(arrayOf("sub-add", path, "cached"))
        } else {
            MPVLib.command(arrayOf("sub-add", path, "cached", name))
        }
    }

    fun selectSub(id: Int) {
        val selectedSubs = selectedSubtitles.value
        _selectedSubtitles.update {
            when (id) {
                selectedSubs.first -> Pair(selectedSubs.second, -1)

                selectedSubs.second -> Pair(selectedSubs.first, -1)

                else -> {
                    if (selectedSubs.first != -1) {
                        Pair(selectedSubs.first, id)
                    } else {
                        Pair(id, -1)
                    }
                }
            }
        }
        setMpvTrack("secondary-sid", _selectedSubtitles.value.second)
        setMpvTrack("sid", _selectedSubtitles.value.first)
    }

    fun updateSubtitle(sid: Int, secondarySid: Int) {
        _selectedSubtitles.update { Pair(sid, secondarySid) }
    }

    fun updatePlayBackPos(pos: Float) {
        onSecondReached(pos.toInt(), duration.value.toInt())
        _pos.update { pos }
    }

    private var lastThumbnailFetch = 0L

    fun updateSeekPos(pos: Float) {
        _seekPosition.update { _ -> pos }

        val thumbInfo = thumbnailInfo.value ?: return
        val info = thumbInfo.tileInfo.lastOrNull { it.timeMs <= pos * 1000L }
        if (info != null) {
            val tileBitmap = thumbnailTileCache[info.imageIndex]
            if (tileBitmap != null) {
                createThumbnail(tileBitmap, info)
            } else {
                val now = System.currentTimeMillis()
                if (now - lastThumbnailFetch < 2.seconds.inWholeMilliseconds) return
                lastThumbnailFetch = now

                thumbnailFetchJob?.cancel()
                // Capture the generation before the fetch suspends:
                // resetState() cancels this job and clears the
                // cache on episode change, but a non-cooperative
                // getImageTile can still return after the change,
                // and its tile (indexed by the old episode's tile
                // info) must not seed the new episode's cache.
                val generation = hosterGeneration.get()
                thumbnailFetchJob = viewModelScope.launchIO {
                    val source = currentSource.value as? AnimeHttpSource ?: return@launchIO

                    try {
                        val tileUrl = thumbInfo.imageTileUrls[info.imageIndex]
                        val bitmap = source.getImageTile(tileUrl)
                        if (bitmap != null) {
                            withUIContext {
                                // Re-check on the UI thread, where
                                // the cache is confined and
                                // resetState() clears it: a check
                                // on IO could race the clear and
                                // reseed the new episode's cache
                                // with the old episode's tile.
                                if (isCurrentGeneration(generation)) {
                                    thumbnailTileCache[info.imageIndex] = bitmap
                                    createThumbnail(bitmap, info)
                                }
                            }
                        }
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        logcat(LogPriority.ERROR, e) { "Failed to fetch thumbnails tiles" }
                    }
                }
            }
        }
    }

    private fun createThumbnail(tileBitmap: Bitmap, tileInfo: TileInfo) {
        // Tile rects are extension-supplied and can disagree with the
        // served sheet; createBitmap throws on an out-of-bounds or
        // non-positive rect. The cache-hit path in updateSeekPos has no
        // try/catch, so validate here and skip the thumbnail instead.
        // Compare against bitmap.size - tile.size instead of
        // x + width: an extension-supplied width near Int.MAX_VALUE
        // overflows the sum negative and passes the check. With
        // width > 0 established first, bitmap.width - width cannot
        // overflow, and an oversized tile makes the range empty.
        val inBounds = tileInfo.width > 0 &&
            tileInfo.height > 0 &&
            tileInfo.x in 0..(tileBitmap.width - tileInfo.width) &&
            tileInfo.y in 0..(tileBitmap.height - tileInfo.height)
        if (!inBounds) {
            logcat(LogPriority.WARN) { "Skipping seek thumbnail with out-of-bounds tile rect" }
            return
        }
        val thumbnail = Bitmap.createBitmap(tileBitmap, tileInfo.x, tileInfo.y, tileInfo.width, tileInfo.height)
        _thumbnailImage.update { _ -> thumbnail.asImageBitmap() }
    }

    fun updateIsSeeking(value: Boolean) {
        _isSeeking.update { _ -> value }
        if (!value) {
            _thumbnailImage.update { _ -> null }
        }
    }

    fun updateReadAhead(value: Long) {
        _readAhead.update { value.toFloat() }
    }

    // Sole caller is loadVideo: capture the pre-load pause
    // state only for that load's generation, so a superseded
    // load cannot seed the new episode's restore state.
    private fun updatePausedState(generation: Int) {
        _pausedState.updateIfCurrent(generation) { current -> current ?: paused.value }
    }

    private fun setPausedState() {
        pausedState.value?.let {
            if (it) {
                pause()
            } else {
                unpause()
            }

            _pausedState.update { _ -> null }
        }
    }

    /** mpv speed observer: keep the restore snapshot in sync. */
    fun updatePlaybackSpeed(value: Float) {
        playbackSpeed.update { _ -> value }
        if (value > 0f) desiredPlaybackSpeed = value
    }

    /**
     * The new episode's file actually loaded in mpv. This is the
     * deterministic playback-start point: clear the loading state,
     * restore the chosen speed, and apply the autoplay intent
     * captured at the episode change. Previously unpausing waited
     * solely for subtitle/audio track loading to finish, and a
     * track-list event that arrived while tracks were marked
     * loading was dropped -- the title changed to the next
     * episode, the spinner stayed, and playback never started.
     * Generation-gated so a stale file-loaded cannot unpause or
     * clear the loading state of a newer episode change.
     */
    fun onPlaybackFileLoaded(generation: Int) {
        if (generation >= 0 && !isCurrentGeneration(generation)) return
        _isLoadingEpisode.update { _ -> false }
        isLoading.update { _ -> false }
        val speed = desiredPlaybackSpeed.takeIf { it > 0f }
            ?: playerPreferences.playerSpeed().get()
        if (speed > 0f) {
            MPVLib.setPropertyDouble("speed", speed.toDouble())
            playbackSpeed.update { _ -> speed }
        }
        setPausedState()
    }

    fun pauseUnpause() {
        if (paused.value) {
            unpause()
        } else {
            pause()
        }
    }

    fun pause(generation: Int = -1) {
        if (generation >= 0) {
            // Generation-gated form (loadVideo): the MPV write
            // cannot CAS, so re-gate immediately before it; the
            // flow write drops inside its CAS lambda if an
            // episode change lands between the two.
            if (!isCurrentGeneration(generation)) return
            MPVLib.setPropertyBoolean("pause", true)
            _paused.updateIfCurrent(generation) { _ -> true }
        } else {
            MPVLib.setPropertyBoolean("pause", true)
            _paused.update { true }
        }
        host?.refreshPipParams()
    }

    fun unpause() {
        MPVLib.setPropertyBoolean("pause", false)
        _paused.update { false }
    }

    private val showStatusBar = playerPreferences.showSystemStatusBar().get()
    fun showControls() {
        if (sheetShown.value != Sheets.None ||
            panelShown.value != Panels.None ||
            dialogShown.value != Dialogs.None
        ) {
            return
        }
        if (showStatusBar) {
            host?.setStatusBarsVisible(true)
        }
        _controlsShown.update { true }
    }

    fun hideControls() {
        host?.setStatusBarsVisible(false)
        _controlsShown.update { false }
    }

    fun hideSeekBar() {
        _seekBarShown.update { false }
    }

    fun showSeekBar() {
        if (sheetShown.value != Sheets.None) return
        _seekBarShown.update { true }
    }

    fun lockControls() {
        _areControlsLocked.update { true }
    }

    fun unlockControls() {
        _areControlsLocked.update { false }
    }

    fun dismissSheet() {
        _dismissSheet.update { _ -> true }
    }

    private fun resetDismissSheet() {
        _dismissSheet.update { _ -> false }
    }

    fun showSheet(sheet: Sheets) {
        sheetShown.update { sheet }
        if (sheet == Sheets.None) {
            resetDismissSheet()
            showControls()
        } else {
            hideControls()
            panelShown.update { Panels.None }
            dialogShown.update { Dialogs.None }
        }
    }

    fun showPanel(panel: Panels) {
        panelShown.update { panel }
        if (panel == Panels.None) {
            showControls()
        } else {
            hideControls()
            sheetShown.update { Sheets.None }
            dialogShown.update { Dialogs.None }
        }
    }

    fun showDialog(dialog: Dialogs) {
        dialogShown.update { dialog }
        if (dialog == Dialogs.None) {
            showControls()
        } else {
            hideControls()
            sheetShown.update { Sheets.None }
            panelShown.update { Panels.None }
        }
    }

    fun seekBy(offset: Int, precise: Boolean = false) {
        MPVLib.command(arrayOf("seek", offset.toString(), if (precise) "relative+exact" else "relative"))
    }

    fun seekTo(position: Int, precise: Boolean = true) {
        if (position !in 0..(MPVLib.getPropertyInt("duration") ?: 0)) return
        MPVLib.command(arrayOf("seek", position.toString(), if (precise) "absolute" else "absolute+keyframes"))
    }

    /**
     * Party guest follow: fractional-second seek, no Int
     * truncation. MPV accepts a decimal absolute position;
     * Locale.US keeps the decimal point ASCII in every locale.
     */
    fun seekToSeconds(positionSeconds: Double) {
        val duration = MPVLib.getPropertyInt("duration") ?: 0
        if (duration <= 0) return
        val target = positionSeconds.coerceIn(0.0, duration.toDouble())
        MPVLib.command(
            arrayOf(
                "seek",
                String.format(java.util.Locale.US, "%.3f", target),
                "absolute+exact",
            ),
        )
    }

    /**
     * Party guest follow: switches to the episode with this
     * number from the current playlist via the host (same path
     * as next/previous). False when this source's playlist has
     * no such episode.
     */
    fun loadEpisodeByNumber(episodeNumber: Double): Boolean {
        val target = currentPlaylist.value.firstOrNull {
            kotlin.math.abs(it.episode_number.toDouble() - episodeNumber) < 0.001
        } ?: return false
        if (target.id == currentEpisode.value?.id) return true
        val episodeId = target.id ?: return false
        val host = host ?: return false
        host.changeEpisode(episodeId = episodeId, autoPlay = !paused.value)
        return true
    }

    fun changeBrightnessTo(
        brightness: Float,
    ) {
        currentBrightness.update { _ -> brightness.coerceIn(-0.75f, 1f) }
        host?.setWindowBrightness(brightness.coerceIn(0f, 1f))
    }

    fun displayBrightnessSlider() {
        isBrightnessSliderShown.update { true }
    }

    val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    fun changeVolumeBy(change: Int) {
        val mpvVolume = MPVLib.getPropertyInt("volume")
        if (volumeBoostCap > 0 && currentVolume.value == maxVolume) {
            if (mpvVolume == 100 && change < 0) changeVolumeTo(currentVolume.value + change)
            val finalMPVVolume = (mpvVolume + change).coerceAtLeast(100)
            if (finalMPVVolume in 100..volumeBoostCap + 100) {
                changeMPVVolumeTo(finalMPVVolume)
                return
            }
        }
        changeVolumeTo(currentVolume.value + change)
    }

    fun changeVolumeTo(volume: Int) {
        val newVolume = volume.coerceIn(0..maxVolume)
        audioManager.setStreamVolume(
            AudioManager.STREAM_MUSIC,
            newVolume,
            0,
        )
        currentVolume.update { newVolume }
    }

    fun changeMPVVolumeTo(volume: Int) {
        MPVLib.setPropertyInt("volume", volume)
    }

    fun setMPVVolume(volume: Int) {
        if (volume != currentMPVVolume.value) displayVolumeSlider()
        currentMPVVolume.update { volume }
    }

    fun displayVolumeSlider() {
        isVolumeSliderShown.update { true }
    }

    fun setAutoPlay(value: Boolean) {
        val textRes = if (value) {
            AYMR.strings.enable_auto_play
        } else {
            AYMR.strings.disable_auto_play
        }
        playerUpdate.update { PlayerUpdates.ShowTextResource(textRes) }
        playerPreferences.autoplayEnabled().set(value)
    }

    fun changeVideoAspect(aspect: VideoAspect) {
        var ratio = -1.0
        var pan = 1.0
        when (aspect) {
            VideoAspect.Crop -> {
                pan = 1.0
            }

            VideoAspect.Fit -> {
                pan = 0.0
                MPVLib.setPropertyDouble("panscan", 0.0)
            }

            VideoAspect.Stretch -> {
                // Host path is exact (real display metrics). The
                // fallback only runs in the destroy/recreate gap
                // with no live activity; application display
                // metrics cover the full display there, close
                // enough for a stretch ratio until the recreated
                // host reapplies the aspect on configuration
                // change.
                ratio = host?.displayAspectRatio() ?: application.resources.displayMetrics.let {
                    it.widthPixels / it.heightPixels.toDouble()
                }
                pan = 0.0
            }
        }
        MPVLib.setPropertyDouble("panscan", pan)
        MPVLib.setPropertyDouble("video-aspect-override", ratio)
        playerPreferences.aspectState().set(aspect)
        playerUpdate.update { PlayerUpdates.AspectRatio }
    }

    fun cycleScreenRotations() {
        val host = host ?: return
        host.setRequestedOrientation(
            when (host.currentRequestedOrientation()) {
                ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,
                ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE,
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
                -> {
                    playerPreferences.defaultPlayerOrientationType().set(PlayerOrientation.SensorPortrait)
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                }

                else -> {
                    playerPreferences.defaultPlayerOrientationType().set(PlayerOrientation.SensorLandscape)
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                }
            },
        )
    }

    fun handleLuaInvocation(property: String, value: String) {
        val data = value
            .removePrefix("\"")
            .removeSuffix("\"")
            .ifEmpty { return }

        when (property.substringAfterLast("/")) {
            "show_text" -> playerUpdate.update { PlayerUpdates.ShowText(data) }

            "toggle_ui" -> {
                when (data) {
                    "show" -> showControls()

                    "toggle" -> {
                        if (controlsShown.value) hideControls() else showControls()
                    }

                    "hide" -> {
                        sheetShown.update { Sheets.None }
                        panelShown.update { Panels.None }
                        dialogShown.update { Dialogs.None }
                        hideControls()
                    }
                }
            }

            "show_panel" -> {
                when (data) {
                    "subtitle_settings" -> showPanel(Panels.SubtitleSettings)
                    "subtitle_delay" -> showPanel(Panels.SubtitleDelay)
                    "audio_delay" -> showPanel(Panels.AudioDelay)
                    "video_filters" -> showPanel(Panels.VideoFilters)
                }
            }

            "set_button_title" -> {
                _primaryButtonTitle.update { _ -> data }
            }

            "reset_button_title" -> {
                _customButtons.value.getButtons().firstOrNull { it.isFavorite }?.let {
                    setPrimaryCustomButtonTitle(it)
                }
            }

            "switch_episode" -> {
                when (data) {
                    "n" -> changeEpisode(false)
                    "p" -> changeEpisode(true)
                }
            }

            "launch_int_picker" -> {
                val (title, nameFormat, start, stop, step, pickerProperty) = data.split("|")
                val defaultValue = MPVLib.getPropertyInt(pickerProperty)
                showDialog(
                    Dialogs.IntegerPicker(
                        defaultValue = defaultValue,
                        minValue = start.toInt(),
                        maxValue = stop.toInt(),
                        step = step.toInt(),
                        nameFormat = nameFormat,
                        title = title,
                        onChange = { MPVLib.setPropertyInt(pickerProperty, it) },
                        onDismissRequest = { showDialog(Dialogs.None) },
                    ),
                )
            }

            "pause" -> {
                when (data) {
                    "pause" -> pause()
                    "unpause" -> unpause()
                    "pauseunpause" -> pauseUnpause()
                }
            }

            "seek_to_with_text" -> {
                val (seekValue, text) = data.split("|", limit = 2)
                seekToWithText(seekValue.toInt(), text)
            }

            "seek_by_with_text" -> {
                val (seekValue, text) = data.split("|", limit = 2)
                seekByWithText(seekValue.toInt(), text)
            }

            "seek_by" -> seekByWithText(data.toInt(), null)

            "seek_to" -> seekToWithText(data.toInt(), null)

            "toggle_button" -> {
                fun showButton() {
                    if (_primaryButton.value == null) {
                        _primaryButton.update {
                            customButtons.value.getButtons().firstOrNull { it.isFavorite }
                        }
                    }
                }

                when (data) {
                    "show" -> showButton()
                    "hide" -> _primaryButton.update { null }
                    "toggle" -> if (_primaryButton.value == null) showButton() else _primaryButton.update { null }
                }
            }

            "software_keyboard" -> when (data) {
                "show" -> forceShowSoftwareKeyboard()

                "hide" -> forceHideSoftwareKeyboard()

                "toggle" -> if (inputMethodManager.isActive) {
                    forceHideSoftwareKeyboard()
                } else {
                    forceShowSoftwareKeyboard()
                }
            }
        }

        MPVLib.setPropertyString(property, "")
    }

    private operator fun <T> List<T>.component6(): T = get(5)

    private val inputMethodManager = application.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
    private fun forceShowSoftwareKeyboard() {
        inputMethodManager.toggleSoftInput(InputMethodManager.SHOW_FORCED, 0)
    }

    private fun forceHideSoftwareKeyboard() {
        inputMethodManager.toggleSoftInput(InputMethodManager.SHOW_IMPLICIT, 0)
    }

    private val doubleTapToSeekDuration = gesturePreferences.skipLengthPreference().get()
    private val preciseSeek = gesturePreferences.playerSmoothSeek().get()
    private val showSeekBar = gesturePreferences.showSeekBar().get()

    private fun seekToWithText(seekValue: Int, text: String?) {
        _isSeekingForwards.value = seekValue > 0
        _doubleTapSeekAmount.value = seekValue - pos.value.toInt()
        _seekText.update { _ -> text }
        seekTo(seekValue, preciseSeek)
        if (showSeekBar) showSeekBar()
    }

    private fun seekByWithText(value: Int, text: String?) {
        _doubleTapSeekAmount.update {
            if ((value < 0 && it < 0) ||
                pos.value + value > duration.value
            ) {
                0
            } else {
                it + value
            }
        }
        _seekText.update { text }
        _isSeekingForwards.value = value > 0
        seekBy(value, preciseSeek)
        if (showSeekBar) showSeekBar()
    }

    fun updateSeekAmount(amount: Int) {
        _doubleTapSeekAmount.update { _ -> amount }
    }

    fun updateSeekText(value: String?) {
        _seekText.update { _ -> value }
    }

    fun leftSeek() {
        if (pos.value > 0) {
            _doubleTapSeekAmount.value -= doubleTapToSeekDuration
        }
        _isSeekingForwards.value = false
        seekBy(-doubleTapToSeekDuration, preciseSeek)
        if (showSeekBar) showSeekBar()
    }

    fun rightSeek() {
        if (pos.value < duration.value) {
            _doubleTapSeekAmount.value += doubleTapToSeekDuration
        }
        _isSeekingForwards.value = true
        seekBy(doubleTapToSeekDuration, preciseSeek)
        if (showSeekBar) showSeekBar()
    }

    /**
     * Reset state when changing episodes. Returns the new hoster
     * generation: the caller captures it synchronously (main
     * thread, immediately after the bump) as its load's
     * generation, so the load stays tagged with THIS change's
     * generation even if a further change lands before the
     * load's coroutine starts.
     */
    fun resetState(autoPlay: Boolean = true): Int {
        // Invalidate in-flight hoster loads first: cancellation is
        // cooperative, and a load blocked in a non-cooperative
        // getVideos call returns after this reset with the old
        // episode's result. Jobs capture the generation at launch
        // and drop their writes when it has moved on.
        val generation = hosterGeneration.incrementAndGet()
        // Cancel directly rather than relying on the caller: the
        // generation gate drops stale writes, but cancelling also
        // stops the wasted network work behind them.
        getHosterVideoLinksJob?.cancel()
        getHosterVideoLinksJob = null
        lazyHosterJobs.forEach { it.cancel() }
        lazyHosterJobs.clear()
        // Autoplay intent for THIS change: an explicit next /
        // previous tap and EOF autoplay play the new episode;
        // only a caller that passes autoPlay=false (party guest
        // following while paused) lands paused. loadVideo keeps
        // this value (updatePausedState only fills a null), and
        // onPlaybackFileLoaded applies it when the file loads.
        _pausedState.update { _ -> !autoPlay }
        desiredPlaybackSpeed = playbackSpeed.value
        // The previous episode's video must not survive the
        // change: loadVideo's cross-server fallback only runs
        // while currentVideo is null, so a stale video turned a
        // failed first server on the new episode into a dead end
        // (new title, no playback, spinner forever) instead of
        // trying the next server.
        _currentVideo.update { _ -> null }
        _chapters.update { _ -> emptyList() }
        _currentChapter.update { _ -> null }
        _skipIntroText.update { _ -> null }
        _pos.update { _ -> 0f }
        duration.update { _ -> 0f }
        _readAhead.update { _ -> 0f }
        _hosterState.update { _ -> emptyList() }
        _hosterList.update { _ -> emptyList() }
        _hosterExpandedList.update { _ -> emptyList() }
        _selectedHosterVideoIndex.update { _ -> Pair(-1, -1) }
        selectionClaimOwner.set(0)
        streamRetriedVideos.clear()
        streamTriedVideos.clear()
        streamAttemptedHosters.clear()
        thumbnailInfo.update { null }
        thumbnailTileCache.clear()
        thumbnailFetchJob?.cancel()
        lastThumbnailFetch = 0L
        return generation
    }

    fun changeEpisode(previous: Boolean, autoPlay: Boolean = true) {
        // One switch at a time: a second tap while the new
        // episode is still loading would compute its target from
        // a half-switched state and churn generations, which is
        // how a switch ended with the new title but no playback.
        // The buttons are disabled in the same window; this also
        // covers gestures, PiP and lua callers.
        if (isLoadingEpisode.value) return

        // The playlist itself is authoritative, not the
        // hasNext/hasPrevious flags: those were refreshed from
        // the OLD episode after a switch, so the last episode
        // still offered Next (which paused and cleared the
        // player, then found nothing) and episode 2 offered no
        // Previous at all.
        val adjacentId = getAdjacentEpisodeId(previous = previous)
        if (adjacentId == -1L) {
            if (previous) {
                showToast(localizedString(MR.strings.verse_player_first_episode))
            } else {
                onEpisodesFinished()
            }
            return
        }

        // No host means the activity is between destroy and recreate;
        // the recreated activity re-initializes playback itself, and
        // every caller of this function (controls, PiP receiver,
        // media session, EOF observer) is activity-owned, so there
        // is no switch to lose.
        host?.changeEpisode(
            episodeId = adjacentId,
            autoPlay = autoPlay,
        ) ?: logcat(LogPriority.WARN) { "changeEpisode with no registered host" }
    }

    // Episode id the finished message was last shown for, so a
    // repeated EOF event does not toast over and over.
    @Volatile
    private var episodesFinishedShownFor: Long = -1L

    /**
     * No next episode: say so clearly (localized), show the
     * controls so Previous / back are one tap away, and make
     * sure no loading state is left spinning. The Next button
     * itself is disabled by hasNextEpisode on the last episode.
     */
    fun onEpisodesFinished() {
        val episodeId = currentEpisode.value?.id ?: -1L
        _hasNextEpisode.update { _ -> false }
        _isLoadingEpisode.update { _ -> false }
        isLoading.update { _ -> false }
        showControls()
        if (episodesFinishedShownFor == episodeId) return
        episodesFinishedShownFor = episodeId
        showToast(localizedString(MR.strings.verse_player_episodes_finished))
    }

    /**
     * The new episode could not be loaded from any server.
     * Never leave the spinner up or kill the player: clear the
     * loading state, name the source in a localized message,
     * and open the server picker when there is one so another
     * server / previous episode / back are all reachable.
     */
    fun onEpisodeLoadFailed(sourceName: String?, generation: Int) {
        if (generation >= 0 && !isCurrentGeneration(generation)) return
        if (generation >= 0) {
            _isLoadingEpisode.updateIfCurrent(generation) { _ -> false }
        } else {
            _isLoadingEpisode.update { _ -> false }
        }
        isLoading.update { _ -> false }
        showToast(
            localizedString(
                MR.strings.verse_playback_failed,
                sourceName ?: "",
            ),
        )
        if (_hosterState.value.isNotEmpty()) {
            showSheet(Sheets.QualityTracks)
        } else {
            showControls()
        }
    }

    private fun showToast(message: String) {
        viewModelScope.launch {
            withUIContext { application.toast(message) }
        }
    }

    fun handleLeftDoubleTap() {
        when (gesturePreferences.leftDoubleTapGesture().get()) {
            SingleActionGesture.Seek -> {
                leftSeek()
            }

            SingleActionGesture.PlayPause -> {
                pauseUnpause()
            }

            SingleActionGesture.Custom -> {
                MPVLib.command(arrayOf("keypress", CustomKeyCodes.DoubleTapLeft.keyCode))
            }

            SingleActionGesture.None -> {}

            SingleActionGesture.Switch -> changeEpisode(true)
        }
    }

    fun handleCenterDoubleTap() {
        when (gesturePreferences.centerDoubleTapGesture().get()) {
            SingleActionGesture.PlayPause -> {
                pauseUnpause()
            }

            SingleActionGesture.Custom -> {
                MPVLib.command(arrayOf("keypress", CustomKeyCodes.DoubleTapCenter.keyCode))
            }

            SingleActionGesture.Seek -> {}

            SingleActionGesture.None -> {}

            SingleActionGesture.Switch -> {}
        }
    }

    fun handleRightDoubleTap() {
        when (gesturePreferences.rightDoubleTapGesture().get()) {
            SingleActionGesture.Seek -> {
                rightSeek()
            }

            SingleActionGesture.PlayPause -> {
                pauseUnpause()
            }

            SingleActionGesture.Custom -> {
                MPVLib.command(arrayOf("keypress", CustomKeyCodes.DoubleTapRight.keyCode))
            }

            SingleActionGesture.None -> {}

            SingleActionGesture.Switch -> changeEpisode(false)
        }
    }

    override fun onCleared() {
        if (!incognitoMode) {
            statsRecorder.finish(
                completed = currentEpisode.value?.let {
                    it.seen || completedEpisodeIds.contains(it.id ?: -1L)
                } ?: false,
            )
        }
        synchronized(hostLock) {
            host = null
            fetchedCustomButtons = null
            buttonsDeliveredHost = null
        }
        if (currentEpisode.value != null) {
            saveWatchingProgress(currentEpisode.value!!)
            episodeToDownload?.let {
                downloadManager.addDownloadsToStartOfQueue(listOf(it))
            }
        }
    }

    // ====== OLD ======

    private val eventChannel = Channel<Event>()
    val eventFlow = eventChannel.receiveAsFlow()

    private val incognitoMode: Boolean by lazy { getIncognitoState.await(currentAnime.value?.source) }
    private val downloadAheadAmount = downloadPreferences.autoDownloadWhileWatching().get()

    internal val relativeTime = uiPreferences.relativeTime().get()
    internal val dateFormat = UiPreferences.dateFormat(uiPreferences.dateFormat().get())

    /**
     * The position in the current video. Used to restore from process kill.
     */
    private var episodePosition = savedState.get<Long>("episode_position")
        set(value) {
            savedState["episode_position"] = value
            field = value
        }

    /**
     * The current video's quality index. Used to restore from process kill.
     */
    private var qualityIndex = savedState.get<Pair<Int, Int>>("quality_index") ?: Pair(-1, -1)
        set(value) {
            savedState["quality_index"] = value
            field = value
        }

    /**
     * The episode id of the currently loaded episode. Used to restore from process kill.
     */
    private var episodeId = savedState.get<Long>("episode_id") ?: -1L
        set(value) {
            savedState["episode_id"] = value
            field = value
        }

    private var episodeToDownload: AnimeDownload? = null

    private var lastProgressSavedSecond: Int = -5
    private val completedEpisodeIds: MutableSet<Long> = ConcurrentHashMap.newKeySet()
    private val downloadAheadEpisodeIds: MutableSet<Long> = ConcurrentHashMap.newKeySet()

    private fun filterEpisodeList(episodes: List<Episode>, selectedEpisodeId: Long): List<Episode> {
        val anime = currentAnime.value ?: return episodes
        val selectedEpisode = episodes.find { it.id == selectedEpisodeId }
            ?: error("Requested episode of id $selectedEpisodeId not found in episode list")

        val episodesForPlayer = episodes.filterNot {
            (anime.unseenFilterRaw == Anime.EPISODE_SHOW_SEEN && !it.seen) ||
                (anime.unseenFilterRaw == Anime.EPISODE_SHOW_UNSEEN && it.seen) ||
                (
                    anime.downloadedFilterRaw == Anime.EPISODE_SHOW_DOWNLOADED &&
                        !downloadManager.isEpisodeDownloaded(
                            it.name,
                            it.scanlator,
                            anime.title,
                            anime.source,
                        )
                    ) ||
                (
                    anime.downloadedFilterRaw == Anime.EPISODE_SHOW_NOT_DOWNLOADED &&
                        downloadManager.isEpisodeDownloaded(
                            it.name,
                            it.scanlator,
                            anime.title,
                            anime.source,
                        )
                    ) ||
                (anime.bookmarkedFilterRaw == Anime.EPISODE_SHOW_BOOKMARKED && !it.bookmark) ||
                (anime.bookmarkedFilterRaw == Anime.EPISODE_SHOW_NOT_BOOKMARKED && it.bookmark) ||
                (anime.fillermarkedFilterRaw == Anime.EPISODE_SHOW_FILLERMARKED && !it.fillermark) ||
                (anime.fillermarkedFilterRaw == Anime.EPISODE_SHOW_NOT_FILLERMARKED && it.fillermark)
        }.toMutableList()

        if (episodesForPlayer.all { it.id != selectedEpisodeId }) {
            episodesForPlayer += listOf(selectedEpisode)
        }

        return episodesForPlayer
    }

    fun getCurrentEpisodeIndex(): Int {
        return currentPlaylist.value.indexOfFirst { currentEpisode.value?.id == it.id }
    }

    private fun getAdjacentEpisodeId(previous: Boolean): Long {
        val newIndex = if (previous) getCurrentEpisodeIndex() - 1 else getCurrentEpisodeIndex() + 1

        return when {
            previous && getCurrentEpisodeIndex() == 0 -> -1L
            !previous && currentPlaylist.value.lastIndex == getCurrentEpisodeIndex() -> -1L
            else -> currentPlaylist.value.getOrNull(newIndex)?.id ?: -1L
        }
    }

    fun updateHasNextEpisode(value: Boolean) {
        _hasNextEpisode.update { _ -> value }
    }

    fun updateHasPreviousEpisode(value: Boolean) {
        _hasPreviousEpisode.update { _ -> value }
    }

    fun showEpisodeListDialog() {
        if (currentAnime.value != null) {
            showDialog(Dialogs.EpisodeList)
        }
    }

    /**
     * Called when the activity is saved and not changing configurations. It updates the database
     * to persist the current progress of the active episode.
     */
    fun onSaveInstanceStateNonConfigurationChange() {
        val currentEpisode = currentEpisode.value ?: return
        viewModelScope.launchNonCancellable {
            saveEpisodeProgress(currentEpisode)
        }
    }

    // ====== Initialize anime, episode, hoster, and video list ======

    fun updateIsLoadingHosters(value: Boolean) {
        _isLoadingHosters.update { _ -> value }
    }

    /**
     * Whether this viewModel is initialized with the correct episode.
     */
    private fun needsInit(animeId: Long, episodeId: Long): Boolean {
        // The fast path returns currentHosterList as-is, so it is
        // only sound when that list exists and belongs to this
        // episode. A second onNewIntent during the first init's
        // getHosters window (anime/episode flows already written,
        // list not yet) — or during loadEpisode's fetch, when the
        // list still holds the previous episode's hosters — must
        // run the full init instead of handing loadHosters a null
        // or stale list.
        return currentAnime.value?.id != animeId ||
            currentEpisode.value?.id != episodeId ||
            currentHosterList == null ||
            currentHosterListEpisodeId != episodeId
    }

    data class InitResult(
        val hosterList: List<Hoster>?,
        val videoIndex: Pair<Int, Int>,
        val position: Long?,
    )

    private var currentHosterList: List<Hoster>? = null

    // Episode [currentHosterList] belongs to; written after the list
    // itself under the same re-gates, so a stale tag can only force
    // a redundant full init, never a wrong fast path.
    private var currentHosterListEpisodeId: Long = -1L

    class ExceptionWithStringResource(
        message: String,
        val stringResource: StringResource,
    ) : Exception(message)

    /**
     * Initialize the player for [initialEpisodeId].
     *
     * [generation] is captured by the caller via
     * [bumpHosterGeneration] on the main thread before dispatch.
     * Two inits can run concurrently (a second onNewIntent
     * while the first is still in its network phase; both run
     * NonCancellable on IO), so every state write below is
     * generation-gated atomically, not just group-checked:
     * each StateFlow write goes through [updateIfCurrent],
     * whose CAS lambda re-checks the generation at write time,
     * and a failed CAS aborts the init immediately — per-write
     * atomicity suffices because the newer init rewrites every
     * field the older one wrote — except when the newer init
     * fails, whose generation-gated error path finishes the
     * player so no stale field survives into playback, or when
     * it returns via needsInit=false, which rewrites nothing
     * because the flows already hold its target anime and
     * episode. Plain fields and MPV writes
     * cannot CAS, so each is re-gated immediately before its
     * single write; the residual check-then-write window is
     * one instruction of this thread's execution. A bump
     * landing inside it lets that one stale write land, but
     * the newer init — dispatched only after the bump —
     * writes the same field later in its own run and
     * overwrites it, unless the stale thread is preempted
     * inside the window across the newer init's whole
     * remaining run; that pathological ordering is the
     * accepted residual for plain/MPV writes.
     * Group gates after suspensions/blocking calls remain as
     * early aborts that skip wasted work. Episode, playlist
     * and index values are computed from locals, never re-read
     * from flows a concurrent init may have replaced. The
     * abort returns a success-shaped stale result: the caller
     * hands it to loadHosters, which entry-drops on the stale
     * generation, and its error and loading-flag paths are
     * generation-gated too, so an abort can neither
     * toast/finish nor clear the new load's flag. No mutex:
     * gating lets the newer init proceed without waiting out
     * the older one's network phase.
     */
    suspend fun init(
        animeId: Long,
        initialEpisodeId: Long,
        hostList: String,
        hostIndex: Int,
        vidIndex: Int,
        generation: Int,
    ): Pair<InitResult, Result<Boolean>> {
        val defaultResult = InitResult(currentHosterList, qualityIndex, null)
        if (!needsInit(animeId, initialEpisodeId)) return Pair(defaultResult, Result.success(true))
        val staleResult = Pair(defaultResult, Result.success(true))
        if (!isCurrentGeneration(generation)) return staleResult
        return try {
            val anime = getAnime.await(animeId)
            if (!isCurrentGeneration(generation)) return staleResult
            if (anime != null) {
                if (!_currentAnime.updateIfCurrent(generation) { _ -> anime }) return staleResult
                if (!animeTitle.updateIfCurrent(generation) { _ -> anime.title }) return staleResult
                sourceManager.isInitialized.first { it }
                if (!isCurrentGeneration(generation)) return staleResult
                episodeId = initialEpisodeId

                if (!checkTrackers(anime, generation)) return staleResult

                // initEpisodeList blocks on a database read;
                // compute first, then CAS the playlist write.
                val episodeList = initEpisodeList(anime)
                if (!isCurrentGeneration(generation)) return staleResult
                val playlist = updateEpisodeList(episodeList, generation, initialEpisodeId)
                    ?: return staleResult

                // Look up in the local playlist by the
                // parameter, not the flows or the episodeId
                // field: a concurrent init may have replaced
                // all three with its own episode.
                val episode = playlist.first { it.id == initialEpisodeId }
                val source = sourceManager.getOrStub(anime.source)
                val episodeIndex = playlist.indexOfFirst { it.id == initialEpisodeId }

                if (!isCurrentGeneration(generation)) return staleResult
                if (!_currentEpisode.updateIfCurrent(generation) { _ -> episode }) return staleResult
                if (!_currentSource.updateIfCurrent(generation) { _ -> source }) return staleResult

                if (!updateEpisode(episode, generation)) return staleResult

                // From the local playlist/index, not a flow
                // re-read: mid-group, the flows can already
                // hold the newer init's episode.
                if (!_hasPreviousEpisode.updateIfCurrent(generation) { _ -> episodeIndex != 0 }) {
                    return staleResult
                }
                if (!_hasNextEpisode.updateIfCurrent(generation) { _ -> episodeIndex != playlist.size - 1 }) {
                    return staleResult
                }

                // Write to mpv table; MPV writes cannot CAS,
                // so re-gate immediately before each one.
                if (!isCurrentGeneration(generation)) return staleResult
                MPVLib.setPropertyString("user-data/current-anime/anime-title", anime.title)
                val introLength = getAnimeSkipIntroLength()
                if (!isCurrentGeneration(generation)) return staleResult
                MPVLib.setPropertyInt("user-data/current-anime/intro-length", introLength)
                val categories = getAnimeCategories.await(anime.id).joinToString {
                    it.name
                }
                if (!isCurrentGeneration(generation)) return staleResult
                MPVLib.setPropertyString("user-data/current-anime/category", categories)

                // Fetch hosters for the local [episode], not a
                // fresh currentEpisode read: a concurrent init
                // could have replaced it, pairing this init's
                // generation with the newer episode.
                val loadedHosters: List<Hoster>
                val loadedQualityIndex: Pair<Int, Int>
                if (hostList.isNotBlank()) {
                    loadedHosters = hostList.toHosterList().ifEmpty {
                        if (isCurrentGeneration(generation)) {
                            currentHosterList = null
                            currentHosterListEpisodeId = -1L
                        }
                        throw ExceptionWithStringResource(
                            "Hoster selected from empty list",
                            AYMR.strings.select_hoster_from_empty_list,
                        )
                    }
                    loadedQualityIndex = Pair(hostIndex, vidIndex)
                } else {
                    loadedHosters = EpisodeLoader.getHosters(episode.toDomainEpisode()!!, anime, source)
                        .takeIf { it.isNotEmpty() }
                        ?: run {
                            if (isCurrentGeneration(generation)) {
                                currentHosterList = null
                                currentHosterListEpisodeId = -1L
                            }
                            throw ExceptionWithStringResource("Hoster list is empty", AYMR.strings.no_hosters)
                        }
                    loadedQualityIndex = qualityIndex
                }

                // Plain fields: re-gate immediately before
                // each write. currentHosterList goes last with
                // the freshest gate — a stale late write of it
                // would poison the needsInit=false fast path's
                // defaultResult.
                if (!isCurrentGeneration(generation)) return staleResult
                qualityIndex = loadedQualityIndex
                if (!isCurrentGeneration(generation)) return staleResult
                currentHosterList = loadedHosters
                if (!isCurrentGeneration(generation)) return staleResult
                currentHosterListEpisodeId = initialEpisodeId

                val result = InitResult(
                    hosterList = loadedHosters,
                    videoIndex = loadedQualityIndex,
                    position = episodePosition,
                )
                Pair(result, Result.success(true))
            } else {
                // Unlikely but okay
                Pair(defaultResult, Result.success(false))
            }
        } catch (e: Throwable) {
            Pair(defaultResult, Result.failure(e))
        }
    }

    /**
     * Publish [episode]'s title/online flag/MPV number. With
     * [generation] >= 0 every flow write is a generation-gated
     * CAS and the MPV write is re-gated immediately before;
     * the first failed gate stops the helper and returns
     * false so the caller aborts before its next write.
     */
    private fun updateEpisode(episode: Episode, generation: Int = -1): Boolean {
        if (generation >= 0) {
            if (!mediaTitle.updateIfCurrent(generation) { _ -> episode.name }) return false
            // Computed after the title CAS: if a bump lands
            // before the online CAS, that CAS fails and the
            // possibly newer-episode value is dropped.
            val online = isEpisodeOnline() == true
            if (!_isEpisodeOnline.updateIfCurrent(generation) { _ -> online }) return false
            if (!isCurrentGeneration(generation)) return false
            MPVLib.setPropertyDouble("user-data/current-anime/episode-number", episode.episode_number.toDouble())
            return true
        }
        mediaTitle.update { _ -> episode.name }
        _isEpisodeOnline.update { _ -> isEpisodeOnline() == true }
        MPVLib.setPropertyDouble("user-data/current-anime/episode-number", episode.episode_number.toDouble())
        return true
    }

    private fun initEpisodeList(anime: Anime): List<Episode> {
        val episodes = runBlocking { getEpisodesByAnimeId.await(anime.id) }

        return episodes
            .sortedWith(getEpisodeSort(anime, sortDescending = false))
            .run {
                if (basePreferences.downloadedOnly().get()) {
                    filterDownloadedEpisodes(anime)
                } else {
                    this
                }
            }
            .map { it.toDbEpisode() }
    }

    private var hasTrackers: Boolean = false
    private val checkTrackers: (Anime, Int) -> Boolean = { anime, generation ->
        val tracks = runBlocking { getTracks.await(anime.id) }
        // The blocking read above can outlive an episode
        // change; a stale init must not overwrite the newer
        // init's tracker flag. Returns false when stale so
        // the caller aborts instead of doing further work.
        if (isCurrentGeneration(generation)) {
            hasTrackers = tracks.isNotEmpty()
            true
        } else {
            false
        }
    }

    private var getHosterVideoLinksJob: Job? = null

    // Lazy-hoster loads started from onHosterClicked; tracked so an
    // episode change can cancel them before their stale index lands.
    private val lazyHosterJobs: MutableSet<Job> = ConcurrentHashMap.newKeySet()

    // Bumped by resetState() on every episode change. Hoster loads
    // capture it at launch and check it before writing state, so a
    // load that outlives cancellation (non-cooperative source call)
    // cannot write the previous episode's Ready into the new
    // episode's list at a coincidentally valid index.
    private val hosterGeneration = AtomicInteger(0)

    // Selection ownership token: two loads can select the same
    // index concurrently (auto-load and a user click), and index
    // equality alone cannot tell whose selection a restore would
    // undo. Each loadVideo takes the next claim before writing the
    // selection and stamps it as owner once its write has landed,
    // so the load whose write lands owns the selection and only
    // its failure may restore the previous index. Owner 0 means
    // no load owns the selection (initial state, resetState).
    private val selectionClaimSeq = AtomicInteger(0)
    private val selectionClaimOwner = AtomicInteger(0)

    fun cancelHosterVideoLinksJob() {
        getHosterVideoLinksJob?.cancel()
    }

    /**
     * Set the video list for hosters.
     *
     * [generation] is captured by the caller at its episode load
     * start (loadEpisode, or init) and is never re-captured here:
     * an episode change in the handoff window between the
     * caller's currency check and this call bumps the generation,
     * and re-capturing would adopt the NEW episode's generation
     * for the OLD episode's list, letting every downstream gate
     * (including setVideo) pass for the wrong episode.
     */
    fun loadHosters(
        source: AnimeSource,
        hosterList: List<Hoster>,
        hosterIndex: Int,
        videoIndex: Int,
        generation: Int,
    ) {
        // Entry segment is main-synchronous in both callers and
        // resetState() is main-confined, so this early check
        // cannot be raced by an episode change landing mid-entry;
        // the gated writes below re-check inside their CAS
        // lambdas anyway, keeping the entry writes safe even if a
        // future caller reaches them off the main thread.
        if (!isCurrentGeneration(generation)) return
        val hasFoundPreferredVideo = AtomicBoolean(false)

        val hosterListApplied = _hosterList.updateIfCurrent(generation) { _ -> hosterList }
        if (!hosterListApplied) return
        val expandedApplied = _hosterExpandedList.updateIfCurrent(generation) { _ ->
            List(hosterList.size) { true }
        }
        if (!expandedApplied) return

        getHosterVideoLinksJob?.cancel()
        getHosterVideoLinksJob = viewModelScope.launchIO {
            // An episode change between this call and the launch
            // running makes every write below stale. The gated
            // write re-checks inside its CAS lambda, closing the
            // window between this pre-check and the write landing.
            if (!isCurrentGeneration(generation)) return@launchIO
            val initialApplied = updateHosterStateIfCurrent(generation) {
                hosterList.map { hoster ->
                    if (hoster.lazy) {
                        HosterState.Idle(hoster.hosterName)
                    } else if (hoster.videoList == null) {
                        HosterState.Loading(hoster.hosterName)
                    } else {
                        val videoList = hoster.videoList!!
                        HosterState.Ready(
                            hoster.hosterName,
                            videoList,
                            List(videoList.size) { Video.State.QUEUE },
                        )
                    }
                }
            }
            if (!initialApplied) return@launchIO

            try {
                coroutineScope {
                    // Fast start: every server loads in parallel
                    // (bounded so a source with dozens of hosters
                    // cannot thundering-herd itself), each server's
                    // best candidate resolves in parallel too, and
                    // the FIRST resolve to succeed starts playback.
                    // Previously the first hoster to answer claimed
                    // the start and its (possibly 30s) resolve then
                    // blocked every faster server behind it; lazy
                    // hosters never joined at all until tapped.
                    val hosterSemaphore = Semaphore(6)
                    val hasNonLazyHoster = hosterList.any { !it.lazy }
                    hosterList.mapIndexed { hosterIdx, hoster ->
                        async {
                            if (hoster.lazy && hasNonLazyHoster && hosterIdx != hosterIndex) {
                                // Lazy extraction is expensive
                                // (often a WebView solve): give the
                                // cheap servers a short head start,
                                // then join the race only if nothing
                                // has started yet.
                                delay(1_500)
                                if (hasFoundPreferredVideo.get() ||
                                    selectedHosterVideoIndex.value != Pair(-1, -1) ||
                                    !isCurrentGeneration(generation)
                                ) {
                                    return@async
                                }
                                updateHosterStateAtIfCurrent(generation, hosterIdx) {
                                    HosterState.Loading(hoster.hosterName)
                                }
                            }
                            val hosterState = hosterSemaphore.withPermit {
                                EpisodeLoader.loadHosterVideos(source, hoster, force = true)
                            }

                            // Drop a result that returns after an
                            // episode change: its index may be
                            // valid in the new episode's list. The
                            // gated write re-checks inside its CAS
                            // lambda, so a change landing between
                            // this pre-check and the write still
                            // drops the stale result.
                            if (!isCurrentGeneration(generation)) return@async
                            if (!updateHosterStateAtIfCurrent(generation, hosterIdx) { hosterState }) {
                                return@async
                            }

                            if (hosterState !is HosterState.Ready) return@async

                            if (hosterIdx == hosterIndex) {
                                hosterState.videoList.getOrNull(videoIndex)?.let {
                                    hasFoundPreferredVideo.set(true)
                                    val success = loadVideo(source, it, hosterIndex, videoIndex, generation)
                                    if (!success) {
                                        hasFoundPreferredVideo.set(false)
                                    }
                                }
                                return@async
                            }
                            if (hosterIndex != -1 || hasFoundPreferredVideo.get()) return@async

                            // This server's champion: its preferred
                            // video, else first playable, else first
                            // unresolved (resolve may still succeed).
                            val candidateIndex = hosterState.videoList.indexOfFirst { it.preferred }
                                .takeIf { it != -1 }
                                ?: hosterState.videoList.indexOfFirst {
                                    it.videoUrl.isNotEmpty() && it.videoUrl != "null"
                                }.takeIf { it != -1 }
                                ?: hosterState.videoList.indices.firstOrNull()
                                ?: return@async

                            // Resolve BEFORE claiming the start, in
                            // parallel with every other server: the
                            // fastest successful resolve wins, a hung
                            // one (12s race budget) blocks nobody.
                            val resolved = HosterLoader.getResolvedVideo(
                                source,
                                hosterState.videoList[candidateIndex],
                                timeoutMs = 12_000,
                            ) ?: return@async
                            if (!isCurrentGeneration(generation)) return@async
                            updateHosterStateAtIfCurrent(generation, hosterIdx) { current ->
                                (current as? HosterState.Ready)
                                    ?.takeIf { candidateIndex in it.videoList.indices }
                                    ?.getChangedAt(candidateIndex, resolved, Video.State.READY)
                            }
                            if (!hasFoundPreferredVideo.compareAndSet(false, true)) return@async
                            if (selectedHosterVideoIndex.value != Pair(-1, -1)) {
                                hasFoundPreferredVideo.set(false)
                                return@async
                            }
                            val success = loadVideo(source, resolved, hosterIdx, candidateIndex, generation)
                            if (!success) {
                                hasFoundPreferredVideo.set(false)
                            }
                        }
                    }.awaitAll()

                    if (isCurrentGeneration(generation) &&
                        hasFoundPreferredVideo.compareAndSet(false, true)
                    ) {
                        if (selectedHosterVideoIndex.value == Pair(-1, -1)) {
                            // One snapshot for selection and
                            // extraction: re-reading hosterState
                            // between them could index a list an
                            // episode change replaced, and a bare
                            // cast/index would throw instead of
                            // dropping the stale selection.
                            val states = hosterState.value
                            val (hosterIdx, videoIdx) = HosterLoader.selectBestVideo(states)
                            val video = (states.getOrNull(hosterIdx) as? HosterState.Ready)
                                ?.videoList?.getOrNull(videoIdx)
                            if (video == null && isCurrentGeneration(generation)) {
                                // Every server failed to resolve:
                                // report it and clear the loading
                                // state instead of throwing out of
                                // the load job, which left the new
                                // episode's title on a dead player.
                                onEpisodeLoadFailed(source.name, generation)
                            }

                            if (video != null) {
                                loadVideo(source, video, hosterIdx, videoIdx, generation)
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                // Only reset to Idle for the current episode: a
                // job cancelled by an episode change must not
                // overwrite the new episode's state with the old
                // episode's hoster names. The gated write checks
                // the generation inside its CAS lambda.
                updateHosterStateIfCurrent(generation) {
                    hosterList.map { HosterState.Idle(it.hosterName) }
                }

                throw e
            } catch (e: ExceptionWithStringResource) {
                // A failure thrown by a stale generation (episode
                // changed mid-load) must not tear down the player:
                // the new episode's load is already running. The
                // current generation's failure is reported with
                // the loading state cleared, never rethrown out
                // of the job to die silently / crash.
                if (isCurrentGeneration(generation)) {
                    onEpisodeLoadFailed(source.name, generation)
                }
            } catch (e: Exception) {
                if (isCurrentGeneration(generation)) {
                    logcat(LogPriority.ERROR, e) { "Failed to load episode servers" }
                    onEpisodeLoadFailed(source.name, generation)
                }
            }
        }
    }

    private suspend fun loadVideo(
        source: AnimeSource?,
        video: Video,
        hosterIndex: Int,
        videoIndex: Int,
        generation: Int,
        forceFresh: Boolean = false,
    ): Boolean {
        // Entry gate: an episode change between the caller's check
        // and this (IO-thread) entry makes every write below stale.
        if (!isCurrentGeneration(generation)) return false

        val entryState = (_hosterState.value.getOrNull(hosterIndex) as? HosterState.Ready) ?: return false
        if (videoIndex !in entryState.videoList.indices || videoIndex !in entryState.videoState.indices) {
            return false
        }
        // CAS-gated like every StateFlow write below: a stale
        // generation must not re-set the flag after the newer
        // load cleared it (stuck spinner), and a failed CAS
        // aborts this superseded load exactly like the entry
        // gate above.
        if (!_isLoadingEpisode.updateIfCurrent(generation) { _ -> true }) return false

        // Take the selection ownership claim before writing: if a
        // concurrent load selects the same index, only the claim
        // stamped by the write that lands may later restore.
        val myClaim = selectionClaimSeq.incrementAndGet()
        var oldSelectedIndex = Pair(-1, -1)

        // Every pre-suspension StateFlow write in this function
        // (loading flag above; selection and LOAD_VIDEO mark
        // here; pause-state writes below) is gated inside its
        // CAS lambda: if the episode changed after the entry
        // check, it drops instead of landing in the new
        // episode's state. The replaced index is captured
        // inside the lambda so a later restore undoes exactly
        // the value this write replaced. The claim stamp stays
        // outside the lambda: the CAS loop may run the lambda
        // and then retry into a stale generation, and a stamp
        // from that discarded attempt would claim ownership for
        // a write that never landed.
        if (!_selectedHosterVideoIndex.updateIfCurrent(generation) { current ->
                oldSelectedIndex = current
                Pair(hosterIndex, videoIndex)
            }
        ) {
            return false
        }
        if (isCurrentGeneration(generation)) {
            selectionClaimOwner.set(myClaim)
        }

        val markedLoading = updateHosterStateAtIfCurrent(generation, hosterIndex) { current ->
            (current as? HosterState.Ready)?.getChangedAt(videoIndex, video, Video.State.LOAD_VIDEO)
        }
        if (!markedLoading) {
            restoreSelectedIndexIfOurs(generation, myClaim, hosterIndex, videoIndex, oldSelectedIndex)
            return false
        }

        // Pause until everything has loaded. The helpers'
        // StateFlow writes are CAS-gated on [generation]; the
        // MPV pause write cannot CAS, so pause(generation)
        // re-gates immediately before it (the accepted
        // one-instruction residual, as in init). Abort first
        // if already stale so no network work runs superseded.
        if (!isCurrentGeneration(generation)) return false
        updatePausedState(generation)
        pause(generation)

        // Fallback loads force a fresh extraction: a preloaded or
        // previously-resolved link may carry an expired token, and
        // retrying it verbatim is why playback worked sometimes and
        // not others on the same server.
        val resolvedVideo = if (forceFresh || entryState.videoState[videoIndex] != Video.State.READY) {
            HosterLoader.getResolvedVideo(source, video, forceFresh = forceFresh)
        } else {
            video
        }

        // Authoritative post-suspension gate: an episode change
        // during resolveVideo (network) invalidates every write
        // below, including setVideo with the old episode's video.
        if (!isCurrentGeneration(generation)) return false

        if (resolvedVideo == null || resolvedVideo.videoUrl.isEmpty() || resolvedVideo.videoUrl == "null") {
            if (currentVideo.value == null) {
                updateHosterStateAtIfCurrent(generation, hosterIndex) { current ->
                    (current as? HosterState.Ready)?.getChangedAt(videoIndex, video, Video.State.ERROR)
                }

                // Re-check before acting on the snapshot below: the
                // ERROR write is gated, but selection, the throw,
                // and the recursive load must not run stale.
                if (!isCurrentGeneration(generation)) return false

                val states = hosterState.value
                val (newHosterIdx, newVideoIdx) = HosterLoader.selectBestVideo(states)
                val newVideo = (states.getOrNull(newHosterIdx) as? HosterState.Ready)
                    ?.videoList?.getOrNull(newVideoIdx)
                if (newVideo == null) {
                    if (states.any { it is HosterState.Loading }) {
                        // Clear only our own selection: a newer
                        // click's selection must survive so the
                        // auto-select checks stay suppressed.
                        restoreSelectedIndexIfOurs(generation, myClaim, hosterIndex, videoIndex, Pair(-1, -1))
                        return false
                    } else {
                        // The snapshot above can go stale between
                        // the re-check and here; a stale failure
                        // returns quietly instead of reporting
                        // over the new episode's load. The current
                        // generation gets the localized failure
                        // with the server picker, loading cleared.
                        if (!isCurrentGeneration(generation)) return false
                        onEpisodeLoadFailed(source?.name, generation)
                        return false
                    }
                }

                return loadVideo(source, newVideo, newHosterIdx, newVideoIdx, generation)
            } else {
                restoreSelectedIndexIfOurs(generation, myClaim, hosterIndex, videoIndex, oldSelectedIndex)
                updateHosterStateAtIfCurrent(generation, hosterIndex) { current ->
                    (current as? HosterState.Ready)?.getChangedAt(videoIndex, video, Video.State.ERROR)
                }
                return false
            }
        }

        // Derive READY from the CURRENT hoster entry, not the entry
        // snapshot, so concurrent marks on sibling videos survive
        // and a stale generation drops the write inside the lambda.
        val readyLanded = updateHosterStateAtIfCurrent(generation, hosterIndex) { current ->
            (current as? HosterState.Ready)?.getChangedAt(videoIndex, resolvedVideo, Video.State.READY)
        }
        if (!readyLanded) {
            restoreSelectedIndexIfOurs(generation, myClaim, hosterIndex, videoIndex, oldSelectedIndex)
            return false
        }

        if (!_currentVideo.updateIfCurrent(generation) { resolvedVideo }) return false

        // Final gate before the side effects: quality memory,
        // thumbnails, and handing the video to the player.
        if (!isCurrentGeneration(generation)) return false

        qualityIndex = Pair(hosterIndex, videoIndex)

        viewModelScope.launchIO {
            loadThumbnails(resolvedVideo, source, generation)
        }

        preloadAfterStart(source, generation)

        // A null host here means the activity is mid-recreation; the
        // recreated activity's init bumps the generation and loads
        // the episode itself, superseding this load.
        host?.setVideo(resolvedVideo, generation)
            ?: logcat(LogPriority.WARN) { "loadVideo finished with no registered host" }
        return true
    }

    fun updateVideo(video: Video, generation: Int = -1) {
        // Generation-gated when the caller tags the video with
        // its episode's generation (-1 is the untagged legacy
        // value): the check runs inside the CAS lambda, so an
        // episode change between the caller's stale check and
        // this write cannot be overwritten by the old video.
        if (generation == -1) {
            _currentVideo.update { _ -> video }
        } else {
            _currentVideo.updateIfCurrent(generation) { _ -> video }
        }
    }

    fun onVideoClicked(hosterIndex: Int, videoIndex: Int) {
        // Capture the generation and source at click time: reading
        // them inside the IO launch could pair the old episode's
        // video with the new episode's source after a change.
        val generation = hosterGeneration.get()
        val source = currentSource.value
        val hosterState = _hosterState.value.getOrNull(hosterIndex) as? HosterState.Ready
        val video = hosterState?.videoList
            ?.getOrNull(videoIndex)
            ?: return // Shouldn't happen, but just in case™

        val videoState = hosterState.videoState
            .getOrNull(videoIndex)
            ?: return

        // ERROR videos stay tappable: a dead link is often
        // transient (expired token, server hiccup), and
        // loadVideo re-resolves non-READY videos, so tapping
        // again is the user's manual retry. It also resets
        // the automatic stream-failure retry budget below.
        if (videoState == Video.State.ERROR) {
            streamRetriedVideos.remove(Pair(hosterIndex, videoIndex))
            // Manual retry re-arms the whole fallback chain.
            streamTriedVideos.clear()
            streamAttemptedHosters.clear()
        }

        viewModelScope.launchIO {
            val success = loadVideo(source, video, hosterIndex, videoIndex, generation)
            // Post-suspension writes belong to the clicked episode
            // only: a stale failure must not clear the new
            // episode's loading state, nor dismiss its sheet.
            if (!isCurrentGeneration(generation)) return@launchIO
            if (success) {
                if (sheetShown.value == Sheets.QualityTracks) {
                    dismissSheet()
                }
            } else {
                // CAS-gated clear: the check above and this
                // write are separate steps on IO, and an episode
                // change landing between them must not let this
                // stale clear hide the new load's spinner.
                _isLoadingEpisode.updateIfCurrent(generation) { _ -> false }
            }
        }
    }

    /**
     * Quality buckets the one-tap cycle walks: 360 -> 480 -> 720
     * -> 1080 -> back to 360. A source resolution maps to the
     * nearest bucket at or below the standard ladder (540 counts
     * as 480, 1440/2160 as the 1080 top bucket).
     */
    private fun qualityBucket(video: Video): Int? {
        val resolution = AnimeQualitySelector.parseResolution(video.resolution, video.videoTitle)
            ?: return null
        return when {
            resolution <= 360 -> 360
            resolution <= 540 -> 480
            resolution <= 720 -> 720
            else -> 1080
        }
    }

    /** Clear current-quality label for the top bar, e.g. "720p". */
    fun currentQualityLabel(): String? {
        val video = currentVideo.value ?: return null
        val resolution = AnimeQualitySelector.parseResolution(video.resolution, video.videoTitle)
        return resolution?.let { "${it}p" }
    }

    /**
     * One tap on the quality pill: jump to the next quality bucket
     * (wrapping 1080 -> 360), preferring the current server so the
     * switch is a same-host reload, then a preferred/ready video.
     * Long-press opens the full server/quality list instead. With
     * fewer than two buckets there is nothing to cycle, so the
     * list opens directly.
     */
    fun cycleQuality() {
        val selected = selectedHosterVideoIndex.value
        val candidates = _hosterState.value.withIndex().flatMap { (hosterIdx, state) ->
            if (state !is HosterState.Ready) {
                emptyList()
            } else {
                state.videoList.withIndex().mapNotNull { (videoIdx, video) ->
                    if (state.videoState.getOrNull(videoIdx) == Video.State.ERROR) {
                        null
                    } else {
                        qualityBucket(video)?.let { bucket ->
                            Triple(bucket, hosterIdx, videoIdx)
                        }
                    }
                }
            }
        }
        val buckets = candidates.map { it.first }.distinct().sorted()
        if (buckets.size < 2) {
            showSheet(Sheets.QualityTracks)
            return
        }
        val currentBucket = currentVideo.value?.let(::qualityBucket)
        val nextBucket = buckets.firstOrNull { currentBucket == null || it > currentBucket }
            ?: buckets.first()
        val target = candidates
            .filter { it.first == nextBucket }
            .minWithOrNull(
                compareBy<Triple<Int, Int, Int>>(
                    { if (it.second == selected.first) 0 else 1 },
                    {
                        val state = _hosterState.value.getOrNull(it.second) as? HosterState.Ready
                        if (state?.videoState?.getOrNull(it.third) == Video.State.READY) 0 else 1
                    },
                    {
                        val state = _hosterState.value.getOrNull(it.second) as? HosterState.Ready
                        if (state?.videoList?.getOrNull(it.third)?.preferred == true) 0 else 1
                    },
                ),
            ) ?: return
        if (target.second == selected.first && target.third == selected.second) return
        playerUpdate.update { PlayerUpdates.ShowText("${nextBucket}p") }
        onVideoClicked(target.second, target.third)
    }

    /**
     * After playback starts, quietly pre-resolve the other quality
     * buckets of this server and the champion of each other ready
     * server (bounded), so a quality tap or a server switch is
     * instant instead of a fresh extraction. Also warms the next
     * episode's hoster list into [EpisodeLoader]'s cache.
     * Failures are silent: preloaded entries simply stay QUEUE.
     */
    private fun preloadAfterStart(source: AnimeSource?, generation: Int) {
        viewModelScope.launchIO {
            delay(1_500)
            if (!isCurrentGeneration(generation)) return@launchIO
            val selected = selectedHosterVideoIndex.value
            val seenBuckets = mutableSetOf<Int>()
            val targets = mutableListOf<Pair<Int, Int>>()
            _hosterState.value.withIndex().forEach { (hosterIdx, state) ->
                if (state !is HosterState.Ready) return@forEach
                state.videoList.withIndex().forEach { (videoIdx, video) ->
                    if (targets.size >= 6) return@forEach
                    if (hosterIdx == selected.first && videoIdx == selected.second) return@forEach
                    if (state.videoState.getOrNull(videoIdx) != Video.State.QUEUE) return@forEach
                    val bucket = qualityBucket(video)
                    val isChampion = video.preferred ||
                        state.videoList.indexOfFirst {
                            it.videoUrl.isNotEmpty() && it.videoUrl != "null"
                        } == videoIdx
                    if (hosterIdx == selected.first) {
                        if (bucket != null && seenBuckets.add(bucket)) {
                            targets.add(hosterIdx to videoIdx)
                        }
                    } else if (isChampion) {
                        targets.add(hosterIdx to videoIdx)
                    }
                }
            }
            val semaphore = Semaphore(3)
            coroutineScope {
                targets.map { (hosterIdx, videoIdx) ->
                    async {
                        semaphore.withPermit {
                            if (!isCurrentGeneration(generation)) return@withPermit
                            val state = _hosterState.value.getOrNull(hosterIdx)
                                as? HosterState.Ready ?: return@withPermit
                            val video = state.videoList.getOrNull(videoIdx) ?: return@withPermit
                            val resolved = HosterLoader.getResolvedVideo(
                                source,
                                video,
                                timeoutMs = 15_000,
                            ) ?: return@withPermit
                            updateHosterStateAtIfCurrent(generation, hosterIdx) { current ->
                                (current as? HosterState.Ready)
                                    ?.takeIf {
                                        videoIdx in it.videoList.indices &&
                                            it.videoState.getOrNull(videoIdx) == Video.State.QUEUE
                                    }
                                    ?.getChangedAt(videoIdx, resolved, Video.State.READY)
                            }
                        }
                    }
                }.awaitAll()
            }

            // Warm the next episode's hoster list (one request,
            // cached by EpisodeLoader) so autoplay / next-episode
            // starts without the extraction round-trip.
            if (!isCurrentGeneration(generation)) return@launchIO
            val anime = currentAnime.value ?: return@launchIO
            val nextEpisodeId = getAdjacentEpisodeId(previous = false)
            if (nextEpisodeId == -1L) return@launchIO
            val nextEpisode = currentPlaylist.value.firstOrNull { it.id == nextEpisodeId }
                ?: return@launchIO
            val domainEpisode = nextEpisode.toDomainEpisode() ?: return@launchIO
            val preloadSource = source ?: return@launchIO
            runCatching {
                EpisodeLoader.getHosters(domainEpisode, anime, preloadSource)
            }
        }
    }

    // Videos already given one automatic same-server retry after
    // a stream failure this episode; cleared on episode change.
    private val streamRetriedVideos: MutableSet<Pair<Int, Int>> =
        ConcurrentHashMap.newKeySet()

    // Every video the automatic fallback has consumed this
    // episode, and lazy/error hosters it already force-loaded.
    // Together they bound the chain: each failure consumes one
    // video or one hoster, so it always terminates.
    private val streamTriedVideos: MutableSet<Pair<Int, Int>> =
        ConcurrentHashMap.newKeySet()
    private val streamAttemptedHosters: MutableSet<Int> =
        ConcurrentHashMap.newKeySet()
    private val streamFallbackRunning = AtomicBoolean(false)

    private val maxStreamFallbackAttempts = 10

    /**
     * The stream failed to load or died (mpv end-file error,
     * premature EOF, load watchdog). The user tapped the episode
     * and picked nothing, so recovery is fully automatic across
     * ALL servers of the source:
     *  1. re-resolve the same server once (expired token/hiccup);
     *  2. then try untried videos from every hoster in turn
     *     (preferred first, then across hosters), force-loading
     *     lazy/error hosters when no ready candidate remains;
     *  3. bounded at 10 video loads.
     * A load that reaches mpv returns here; if that stream also
     * fails, mpv's next error event re-enters and the tried-set
     * advances the chain. Only on exhaustion does the user see a
     * localized failure naming the source, with the server picker
     * open — never a stuck spinner or raw mpv English.
     */
    fun onPlaybackStreamFailed() {
        if (!streamFallbackRunning.compareAndSet(false, true)) return
        val generation = hosterGeneration.get()
        val source = currentSource.value
        viewModelScope.launchIO {
            try {
                var attempts = 0
                while (attempts < maxStreamFallbackAttempts) {
                    if (!isCurrentGeneration(generation)) return@launchIO
                    val (hosterIndex, videoIndex) = selectedHosterVideoIndex.value
                    val ready = _hosterState.value.getOrNull(hosterIndex) as? HosterState.Ready
                    val video = ready?.videoList?.getOrNull(videoIndex)

                    // 1) Same-server re-resolve once.
                    if (video != null && streamRetriedVideos.add(Pair(hosterIndex, videoIndex))) {
                        updateHosterStateAtIfCurrent(generation, hosterIndex) { current ->
                            (current as? HosterState.Ready)
                                ?.getChangedAt(videoIndex, video, Video.State.ERROR)
                        }
                        attempts++
                        if (loadVideo(source, video, hosterIndex, videoIndex, generation, forceFresh = true)) {
                            return@launchIO
                        }
                        streamTriedVideos.add(Pair(hosterIndex, videoIndex))
                        continue
                    }

                    // Consume the failed selection.
                    if (video != null) {
                        streamTriedVideos.add(Pair(hosterIndex, videoIndex))
                        updateHosterStateAtIfCurrent(generation, hosterIndex) { current ->
                            (current as? HosterState.Ready)
                                ?.getChangedAt(videoIndex, video, Video.State.ERROR)
                        }
                    }
                    if (!isCurrentGeneration(generation)) return@launchIO

                    // 2) Next untried candidate across all hosters:
                    // preferred first, then first videos of each
                    // hoster before second videos of one hoster.
                    val candidate = _hosterState.value.withIndex()
                        .flatMap { (hIdx, state) ->
                            if (state !is HosterState.Ready) {
                                emptyList()
                            } else {
                                state.videoList.withIndex().mapNotNull { (vIdx, candidateVideo) ->
                                    val stateAt = state.videoState.getOrNull(vIdx)
                                    val usable = stateAt == Video.State.READY ||
                                        stateAt == Video.State.QUEUE
                                    if (!usable || Pair(hIdx, vIdx) in streamTriedVideos) {
                                        null
                                    } else {
                                        Triple(hIdx, vIdx, candidateVideo)
                                    }
                                }
                            }
                        }
                        .sortedWith(
                            compareByDescending<Triple<Int, Int, Video>> { it.third.preferred }
                                .thenBy { it.second }
                                .thenBy { it.first },
                        )
                        .firstOrNull()
                    if (candidate != null) {
                        val (nextHoster, nextVideo, next) = candidate
                        streamTriedVideos.add(Pair(nextHoster, nextVideo))
                        attempts++
                        if (loadVideo(source, next, nextHoster, nextVideo, generation, forceFresh = true)) {
                            return@launchIO
                        }
                        updateHosterStateAtIfCurrent(generation, nextHoster) { current ->
                            (current as? HosterState.Ready)
                                ?.getChangedAt(nextVideo, next, Video.State.ERROR)
                        }
                        continue
                    }

                    // 3) No ready candidate: force-load a lazy or
                    // errored hoster the chain has not touched yet.
                    val lazyIndex = _hosterState.value.withIndex()
                        .firstOrNull { (hIdx, state) ->
                            (state is HosterState.Idle || state is HosterState.Error) &&
                                hIdx !in streamAttemptedHosters &&
                                _hosterList.value.getOrNull(hIdx) != null
                        }?.index
                    if (lazyIndex != null && source != null) {
                        streamAttemptedHosters.add(lazyIndex)
                        val hoster = _hosterList.value[lazyIndex]
                        updateHosterStateAtIfCurrent(generation, lazyIndex) {
                            HosterState.Loading(hoster.hosterName)
                        }
                        val loaded = EpisodeLoader.loadHosterVideos(
                            source = source,
                            hoster = hoster,
                            force = true,
                        )
                        if (!isCurrentGeneration(generation)) return@launchIO
                        updateHosterStateAtIfCurrent(generation, lazyIndex) { loaded }
                        continue
                    }

                    break
                }

                // Exhausted: plain localized failure naming the
                // source, spinner off, server picker open so retry /
                // another server / back are all one tap away.
                if (!isCurrentGeneration(generation)) return@launchIO
                _isLoadingEpisode.updateIfCurrent(generation) { _ -> false }
                isLoading.update { _ -> false }
                CrashReporter.recordPlaybackFailure(
                    application,
                    listOf(
                        "summary: fallback exhausted",
                        "anime: ${currentAnime.value?.title ?: "?"}",
                        "episode: ${currentEpisode.value?.name ?: "?"}",
                        "source: ${source?.name ?: "?"} (id=${source?.id ?: "?"})",
                        "videosTried: ${streamTriedVideos.size}",
                        "hosters: " + _hosterState.value.joinToString(", ") { it.name },
                    ),
                )
                showToast(
                    localizedString(
                        MR.strings.verse_playback_failed,
                        source?.name ?: "",
                    ),
                )
                if (_hosterState.value.isNotEmpty()) {
                    showSheet(Sheets.QualityTracks)
                } else {
                    showControls()
                }
            } finally {
                streamFallbackRunning.set(false)
            }
        }
    }

    fun onHosterClicked(index: Int) {
        when (hosterState.value.getOrNull(index)) {
            is HosterState.Ready -> {
                val expanded = _hosterExpandedList.value.getOrNull(index) ?: return
                _hosterExpandedList.updateAt(index, !expanded)
            }

            is HosterState.Idle, is HosterState.Error -> {
                // Capture the hoster and source now: reading them by
                // index inside the coroutine races an episode change
                // that empties the lists, and the job is tracked so
                // resetState() can cancel it on episode change.
                val hoster = hosterList.value.getOrNull(index) ?: return
                val source = currentSource.value ?: return
                val generation = hosterGeneration.get()
                if (!updateHosterStateAtIfCurrent(generation, index) { HosterState.Loading(hoster.hosterName) }) {
                    return
                }

                val job = viewModelScope.launchIO {
                    val hosterState = EpisodeLoader.loadHosterVideos(
                        source = source,
                        hoster = hoster,
                        force = true,
                    )
                    // Cancellation alone is not enough: a source
                    // call that blocks non-cooperatively returns
                    // after resetState() cancelled this job, and
                    // its index can be valid in the new episode's
                    // list. Drop the stale result.
                    if (!isCurrentGeneration(generation)) return@launchIO
                    updateHosterStateAtIfCurrent(generation, index) { hosterState }
                }
                lazyHosterJobs.add(job)
                job.invokeOnCompletion { lazyHosterJobs.remove(job) }
            }

            is HosterState.Loading, null -> {}
        }
    }

    suspend fun loadThumbnails(video: Video, source: AnimeSource?, generation: Int) {
        if (source is AnimeHttpSource) {
            try {
                val thumbInfo = source.getVideoThumbnails(video)
                if (thumbInfo != null) {
                    // Thumbnails belong to the video's episode: an
                    // episode change during the fetch drops them
                    // instead of seeding the new episode's cache
                    // (resetState cleared it for the new episode).
                    if (!isCurrentGeneration(generation)) return
                    thumbnailInfo.updateIfCurrent(generation) {
                        ThumbnailInfo(
                            tileInfo = thumbInfo.tileInfo.sortedBy { it.timeMs },
                            imageTileUrls = thumbInfo.imageTileUrls,
                        )
                    }

                    // Preload first 2 tilemaps. The cache is
                    // main-confined (updateSeekPos reads it on the
                    // main thread), so the put hops to the UI
                    // context and re-checks the generation there:
                    // a check on IO followed by a put could race
                    // resetState's clear and reseed the new
                    // episode's cache with the old episode's tiles.
                    thumbInfo.imageTileUrls.take(2).forEachIndexed { index, tileUrl ->
                        val bitmap = source.getImageTile(tileUrl)
                        if (bitmap != null) {
                            withUIContext {
                                if (isCurrentGeneration(generation)) {
                                    thumbnailTileCache[index] = bitmap
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                logcat(LogPriority.ERROR, e) { "Failed to fetch thumbnails" }
            }
        }
    }

    private fun isCurrentGeneration(generation: Int): Boolean = hosterGeneration.get() == generation

    /**
     * Generation check for [PlayerActivity.setVideo]: the activity
     * re-checks before its async loadfile so a video handed over
     * just before an episode change cannot start playing over the
     * new episode.
     */
    internal fun isCurrentHosterGeneration(generation: Int): Boolean = isCurrentGeneration(generation)

    /**
     * Invalidate in-flight hoster loads and return the new
     * generation, for a fresh episode load starting outside
     * [resetState] (the init path): the caller captures the
     * returned value as its load's generation, so any earlier
     * load still in flight drops its writes and errors instead
     * of finishing or overwriting the new episode. Unlike
     * [resetState] this only bumps the counter; it does not
     * cancel jobs or clear episode state, which init() is
     * about to rewrite.
     */
    internal fun bumpHosterGeneration(): Int = hosterGeneration.incrementAndGet()

    /**
     * Generation-gated StateFlow write: the generation check runs
     * inside the CAS lambda, so an episode change landing between a
     * caller's pre-check and this write cannot be overwritten — a
     * stale generation leaves the current value untouched. Returns
     * true when the transform was applied.
     */
    private fun <T> MutableStateFlow<T>.updateIfCurrent(generation: Int, transform: (T) -> T): Boolean {
        var applied = false
        update { value ->
            if (hosterGeneration.get() != generation) {
                applied = false
                value
            } else {
                applied = true
                transform(value)
            }
        }
        return applied
    }

    /**
     * Generation-gated hoster-list write; see [updateIfCurrent].
     */
    private fun updateHosterStateIfCurrent(
        generation: Int,
        transform: (List<HosterState>) -> List<HosterState>,
    ): Boolean = _hosterState.updateIfCurrent(generation, transform)

    /**
     * Generation-gated single-hoster write. [transform] receives the
     * CURRENT entry at write time (never a captured snapshot) and
     * returns its replacement, or null to leave it unchanged.
     * Returns true only when a replacement actually landed; a stale
     * generation, an out-of-range index, or a null transform result
     * all return false.
     */
    private fun updateHosterStateAtIfCurrent(
        generation: Int,
        index: Int,
        transform: (HosterState) -> HosterState?,
    ): Boolean {
        var landed = false
        _hosterState.update { values ->
            landed = false
            if (hosterGeneration.get() != generation) {
                values
            } else {
                val newValue = values.getOrNull(index)?.let(transform)
                if (newValue == null) {
                    values
                } else {
                    landed = true
                    values.toMutableList().apply { this[index] = newValue }
                }
            }
        }
        return landed
    }

    /**
     * Undo a selection this load made, but only if the selection
     * is still this load's: it must still point at this load's
     * video AND this load's claim must still own it. Index
     * equality alone is not enough — a concurrent load (user
     * click, fallback) can select the same index, and its
     * selection must survive this load's failure. Both checks run
     * inside the gated CAS lambda, so ownership cannot change
     * between the check and the restore landing.
     */
    private fun restoreSelectedIndexIfOurs(
        generation: Int,
        claim: Int,
        hosterIndex: Int,
        videoIndex: Int,
        previous: Pair<Int, Int>,
    ) {
        _selectedHosterVideoIndex.updateIfCurrent(generation) { current ->
            if (current == Pair(hosterIndex, videoIndex) && selectionClaimOwner.get() == claim) {
                previous
            } else {
                current
            }
        }
    }

    private fun <T> MutableStateFlow<List<T>>.updateAt(index: Int, newValue: T) {
        this.update { values ->
            // A stale index from a previous episode's list must not
            // throw IndexOutOfBoundsException after resetState()
            // emptied or replaced the list.
            if (index !in values.indices) {
                values
            } else {
                values.toMutableList().apply {
                    this[index] = newValue
                }
            }
        }
    }

    data class EpisodeLoadResult(
        val hosterList: List<Hoster>?,
        val episodeTitle: String,
        val source: AnimeSource,
        // The generation the caller captured at the episode
        // change's start (resetState's return value). It travels
        // with the result so loadHosters gates on the SAME
        // generation: re-capturing a fresh one at the handoff
        // would adopt the new episode's generation for this
        // (possibly stale) result.
        val generation: Int,
    )

    suspend fun loadEpisode(episodeId: Long?, generation: Int): EpisodeLoadResult? {
        val anime = currentAnime.value ?: return null
        val source = sourceManager.getOrStub(anime.source)

        val chosenEpisode = currentPlaylist.value.firstOrNull { ep -> ep.id == episodeId } ?: return null

        // [generation] was captured by the caller on the main
        // thread immediately after resetState's bump, before
        // this load was dispatched. Capturing it here instead
        // would read whatever generation is current when this
        // coroutine starts: a second episode change landing in
        // between would tag this (older) episode's load with
        // the newer generation, letting its writes pass every
        // gate. The entry writes are gated on it for the same
        // reason — this coroutine may start after that second
        // change, and writing the older episode over the newer
        // one would misattribute title and progress.
        if (_currentEpisode.updateIfCurrent(generation) { _ -> chosenEpisode }) {
            updateEpisode(chosenEpisode, generation)
        }
        // Next/Previous availability follows the CHOSEN episode,
        // computed from the playlist here -- refreshing it in the
        // activity right after dispatching this load read the old
        // episode, so the flags were always one episode behind.
        val chosenIndex = currentPlaylist.value.indexOfFirst { it.id == chosenEpisode.id }
        if (chosenIndex != -1) {
            _hasPreviousEpisode.updateIfCurrent(generation) { _ -> chosenIndex != 0 }
            _hasNextEpisode.updateIfCurrent(generation) { _ ->
                chosenIndex != currentPlaylist.value.lastIndex
            }
        }

        return withIOContext {
            var loadedHosters: List<Hoster>? = null
            try {
                // Fetch for the episode captured at entry, not a
                // fresh currentEpisode read: a second change could
                // have replaced it, pairing this load's generation
                // with the newer episode.
                var hosters = EpisodeLoader.getHosters(
                    chosenEpisode.toDomainEpisode()!!,
                    anime,
                    source,
                )
                if (hosters.isEmpty() && isCurrentGeneration(generation)) {
                    // One fresh retry: a transient extraction
                    // failure on the next episode must not dead-end
                    // the switch. Empty results are not cached by
                    // EpisodeLoader, so this really re-fetches.
                    delay(600)
                    if (isCurrentGeneration(generation)) {
                        hosters = EpisodeLoader.getHosters(
                            chosenEpisode.toDomainEpisode()!!,
                            anime,
                            source,
                        )
                    }
                }

                // Post-fetch plain writes run after an IO
                // suspension: re-gate immediately before each
                // single write, as in init(). episodeId goes
                // first; currentHosterList last with the
                // freshest gate, and loadedHosters is set only
                // when that write lands.
                if (isCurrentGeneration(generation)) {
                    this@PlayerViewModel.episodeId = chosenEpisode.id!!
                }
                if (isCurrentGeneration(generation)) {
                    currentHosterList = hosters
                    loadedHosters = hosters
                }
                if (isCurrentGeneration(generation)) {
                    currentHosterListEpisodeId = chosenEpisode.id!!
                }
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { e.message ?: "Error getting links" }
            }

            EpisodeLoadResult(
                hosterList = loadedHosters,
                episodeTitle = anime.title + " - " + chosenEpisode.name,
                source = source,
                generation = generation,
            )
        }
    }

    private fun recordStatsSecond(currentEp: Episode, position: Int, duration: Int) {
        if (incognitoMode) return
        val anime = currentAnime.value ?: return
        val epId = currentEp.id ?: return
        if (statsRecorder.activeItemId != epId) {
            val genres = anime.genre.orEmpty()
            statsRecorder.start(
                template = ActivityTemplate(
                    kind = VerseActivityKind.ANIME,
                    entryId = anime.id,
                    itemId = epId,
                    workKey = "anime:${anime.source}/${anime.id}",
                    title = anime.title,
                    genres = genres,
                    isAdult = ActivityRepository.isAdultGenres(genres),
                    workCompleted = anime.status == 2L &&
                        statsFinalEpisodeNumber(anime.id) >= 0 &&
                        currentEp.episode_number.toDouble() >=
                        statsFinalEpisodeNumber(anime.id) - 0.001,
                ),
                initialPosition = position,
                duration = duration,
            )
        }
        statsRecorder.onSecond(position, duration, playbackSpeed.value)
    }

    /**
     * Called every time a second is reached in the player. Used to mark the flag of episode being
     * seen, update tracking services, enqueue downloaded episode deletion and download next episode.
     */
    private fun onSecondReached(position: Int, duration: Int) {
        if (isLoadingEpisode.value) return
        val currentEp = currentEpisode.value ?: return
        if (episodeId == -1L) return
        if (duration == 0) return

        recordStatsSecond(currentEp, position, duration)

        val seconds = position * 1000L
        val totalSeconds = duration * 1000L
        // Save last second seen and mark as seen if needed
        currentEp.last_second_seen = seconds
        currentEp.total_seconds = totalSeconds

        episodePosition = seconds

        val progress = playerPreferences.progressPreference().get()
        val shouldTrack = !incognitoMode || hasTrackers
        // Once per episode: this runs every second past the
        // threshold, and completion does tracker + duplicate
        // DB work that must not repeat every tick.
        if (seconds >= totalSeconds * progress && shouldTrack &&
            completedEpisodeIds.add(currentEp.id ?: -1L)
        ) {
            viewModelScope.launchNonCancellable {
                updateEpisodeProgressOnComplete(currentEp)
            }
        }

        // Persist at most every 5s of playback (in-memory
        // position above updates every tick; pause/exit/episode
        // change save immediately via their own paths). Two DB
        // writes per second for a whole episode is pure battery
        // and flash wear on low-end phones.
        if (position - lastProgressSavedSecond >= 5 ||
            position < lastProgressSavedSecond
        ) {
            lastProgressSavedSecond = position
            saveWatchingProgress(currentEp)
        }

        val inDownloadRange = seconds.toDouble() / totalSeconds > 0.35
        if (inDownloadRange && downloadAheadEpisodeIds.add(currentEp.id ?: -1L)) {
            downloadNextEpisodes()
        }
    }

    private suspend fun updateEpisodeProgressOnComplete(currentEp: Episode) {
        currentEp.seen = true
        updateTrackEpisodeSeen(currentEp)
        deleteEpisodeIfNeeded(currentEp)

        val markDuplicateAsSeen = libraryPreferences.markDuplicateSeenEpisodeAsSeen().get()
            .contains(LibraryPreferences.MARK_DUPLICATE_EPISODE_SEEN_EXISTING)
        if (!markDuplicateAsSeen) return

        val duplicateUnseenEpisodes = currentPlaylist.value
            .mapNotNull { episode ->
                if (
                    !episode.seen &&
                    episode.isRecognizedNumber &&
                    episode.episode_number == currentEp.episode_number
                ) {
                    EpisodeUpdate(id = episode.id!!, seen = true)
                } else {
                    null
                }
            }
        updateEpisode.awaitAll(duplicateUnseenEpisodes)
    }

    private fun downloadNextEpisodes() {
        if (downloadAheadAmount == 0) return
        val anime = currentAnime.value ?: return

        // Only download ahead if current + next episode is already downloaded too to avoid jank
        if (getCurrentEpisodeIndex() == currentPlaylist.value.lastIndex) return
        val currentEpisode = currentEpisode.value ?: return

        val nextEpisode = currentPlaylist.value[getCurrentEpisodeIndex() + 1]
        val episodesAreDownloaded =
            EpisodeLoader.isDownload(currentEpisode.toDomainEpisode()!!, anime) &&
                EpisodeLoader.isDownload(nextEpisode.toDomainEpisode()!!, anime)

        viewModelScope.launchIO {
            if (!episodesAreDownloaded) {
                return@launchIO
            }
            val episodesToDownload = getNextEpisodes.await(anime.id, nextEpisode.id!!)
                .take(downloadAheadAmount)
            downloadManager.downloadEpisodes(anime, episodesToDownload)
        }
    }

    /**
     * Determines if deleting option is enabled and nth to last episode actually exists.
     * If both conditions are satisfied enqueues episode for delete
     * @param chosenEpisode current episode, which is going to be marked as seen.
     */
    private fun deleteEpisodeIfNeeded(chosenEpisode: Episode) {
        // Determine which episode should be deleted and enqueue
        val currentEpisodePosition = currentPlaylist.value.indexOf(chosenEpisode)
        val removeAfterSeenSlots = downloadPreferences.removeAfterReadSlots().get()
        val episodeToDelete = currentPlaylist.value.getOrNull(
            currentEpisodePosition - removeAfterSeenSlots,
        )
        // If episode is completely seen no need to download it
        episodeToDownload = null

        // Check if deleting option is enabled and episode exists
        if (removeAfterSeenSlots != -1 && episodeToDelete != null) {
            enqueueDeleteSeenEpisodes(episodeToDelete)
        }
    }

    fun saveCurrentEpisodeWatchingProgress() {
        currentEpisode.value?.let { saveWatchingProgress(it) }
    }

    /**
     * Called when episode is changed in player or when activity is paused.
     */
    private fun saveWatchingProgress(episode: Episode) {
        viewModelScope.launchNonCancellable {
            saveEpisodeProgress(episode)
            saveEpisodeHistory(episode)
        }
    }

    /**
     * Saves this [episode] progress (last second seen and whether it's seen).
     * If incognito mode isn't on or has at least 1 tracker
     */
    private suspend fun saveEpisodeProgress(episode: Episode) {
        if (!incognitoMode || hasTrackers) {
            updateEpisode.await(
                EpisodeUpdate(
                    id = episode.id!!,
                    seen = episode.seen,
                    bookmark = episode.bookmark,
                    fillermark = episode.fillermark,
                    lastSecondSeen = episode.last_second_seen,
                    totalSeconds = episode.total_seconds,
                ),
            )
        }
    }

    /**
     * Saves this [episode] last seen history if incognito mode isn't on.
     */
    private suspend fun saveEpisodeHistory(episode: Episode) {
        if (!incognitoMode) {
            val episodeId = episode.id!!
            val seenAt = Date()
            upsertHistory.await(
                AnimeHistoryUpdate(episodeId, seenAt),
            )
        }
    }

    /**
     * Bookmarks the currently active episode.
     */
    fun bookmarkEpisode(episodeId: Long?, bookmarked: Boolean) {
        viewModelScope.launchNonCancellable {
            updateEpisode.await(
                EpisodeUpdate(
                    id = episodeId!!,
                    bookmark = bookmarked,
                ),
            )
        }
    }

    /**
     * Fillermarks the currently active episode.
     */
    fun fillermarkEpisode(episodeId: Long?, fillermarked: Boolean) {
        viewModelScope.launchNonCancellable {
            updateEpisode.await(
                EpisodeUpdate(
                    id = episodeId!!,
                    fillermark = fillermarked,
                ),
            )
        }
    }

    fun takeScreenshot(cachePath: String, showSubtitles: Boolean): InputStream? {
        val filename = cachePath + "/${System.currentTimeMillis()}_mpv_screenshot_tmp.png"
        val subtitleFlag = if (showSubtitles) "subtitles" else "video"

        MPVLib.command(arrayOf("screenshot-to-file", filename, subtitleFlag))
        val tempFile = File(filename).takeIf { it.exists() } ?: return null
        val newFile = File("$cachePath/mpv_screenshot.png")

        newFile.delete()
        tempFile.renameTo(newFile)
        return newFile.takeIf { it.exists() }?.inputStream()
    }

    /**
     * Saves the screenshot on the pictures directory and notifies the UI of the result.
     * There's also a notification to allow sharing the image somewhere else or deleting it.
     */
    fun saveImage(imageStream: () -> InputStream?, timePos: Int?) {
        val anime = currentAnime.value ?: return

        val context = Injekt.get<Application>()
        val notifier = SaveImageNotifier(context)
        notifier.onClear()

        val seconds = timePos?.let { Utils.prettyTime(it) } ?: return
        val filename = generateFilename(anime, seconds) ?: return

        // Pictures directory.
        val relativePath = DiskUtil.buildValidFilename(anime.title)

        // Copy file in background.
        viewModelScope.launchNonCancellable {
            try {
                val uri = imageSaver.save(
                    image = Image.Page(
                        // A null stream (MPV produced no frame) becomes
                        // the error notification below, not an NPE.
                        inputStream = {
                            imageStream() ?: throw IOException("Screenshot unavailable")
                        },
                        name = filename,
                        location = Location.Pictures(relativePath),
                    ),
                )
                notifier.onComplete(uri)
                eventChannel.send(Event.SavedImage(SaveImageResult.Success(uri)))
            } catch (e: Throwable) {
                notifier.onError(e.message)
                eventChannel.send(Event.SavedImage(SaveImageResult.Error(e)))
            }
        }
    }

    /**
     * Shares the screenshot and notifies the UI with the path of the file to share.
     * The image must be first copied to the internal partition because there are many possible
     * formats it can come from, like a zipped chapter, in which case it's not possible to directly
     * get a path to the file and it has to be decompressed somewhere first. Only the last shared
     * image will be kept so it won't be taking lots of internal disk space.
     */
    fun shareImage(imageStream: () -> InputStream?, timePos: Int?) {
        val anime = currentAnime.value ?: return

        val context = Injekt.get<Application>()
        val destDir = context.cacheImageDir

        val seconds = timePos?.let { Utils.prettyTime(it) } ?: return
        val filename = generateFilename(anime, seconds) ?: return

        viewModelScope.launchIO {
            // The try must live inside the coroutine: wrapping only the
            // launch call let a null screenshot stream escape as an
            // uncaught NPE that finished the player.
            try {
                destDir.deleteRecursively()
                val uri = imageSaver.save(
                    image = Image.Page(
                        inputStream = {
                            imageStream() ?: throw IOException("Screenshot unavailable")
                        },
                        name = filename,
                        location = Location.Cache,
                    ),
                )
                eventChannel.send(Event.ShareImage(uri, seconds))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                logcat(LogPriority.ERROR, e)
                withUIContext {
                    application.toast(localizedString(MR.strings.error_saving_picture))
                }
            }
        }
    }

    /**
     * Sets the screenshot as art and notifies the UI of the result.
     */
    fun setAsArt(artType: ArtType, imageStream: () -> InputStream?) {
        val anime = currentAnime.value ?: return
        val episode = currentEpisode.value ?: return

        viewModelScope.launchNonCancellable {
            val result = try {
                // A null stream (MPV produced no frame) is the Error
                // result below, not an NPE.
                val stream = imageStream() ?: throw IOException("Screenshot unavailable")
                when (artType) {
                    ArtType.Cover -> anime.editCover(Injekt.get(), stream)
                    ArtType.Background -> anime.editBackground(Injekt.get(), stream)
                    ArtType.Thumbnail -> episode.editThumbnail(anime, Injekt.get(), stream)
                }

                if (anime.isLocal() || anime.favorite) {
                    SetAsArt.Success
                } else {
                    SetAsArt.AddToLibraryFirst
                }
            } catch (e: Exception) {
                SetAsArt.Error
            }
            eventChannel.send(Event.SetArtResult(result, artType))
        }
    }

    /**
     * Results of the save image feature.
     */
    sealed class SaveImageResult {
        class Success(val uri: Uri) : SaveImageResult()
        class Error(val error: Throwable) : SaveImageResult()
    }

    private fun updateTrackEpisodeSeen(episode: Episode) {
        if (basePreferences.incognitoMode().get() || !hasTrackers) return
        if (!trackPreferences.autoUpdateTrack().get()) return

        val anime = currentAnime.value ?: return
        val context = Injekt.get<Application>()

        viewModelScope.launchNonCancellable {
            trackEpisode.await(context, anime.id, episode.episode_number.toDouble())
        }
    }

    /**
     * Enqueues this [episode] to be deleted when [deletePendingEpisodes] is called. The download
     * manager handles persisting it across process deaths.
     */
    private fun enqueueDeleteSeenEpisodes(episode: Episode) {
        if (!episode.seen) return
        val anime = currentAnime.value ?: return
        viewModelScope.launchNonCancellable {
            downloadManager.enqueueEpisodesToDelete(listOf(episode.toDomainEpisode()!!), anime)
        }
    }

    /**
     * Deletes all the pending episodes. This operation will run in a background thread and errors
     * are ignored.
     */
    fun deletePendingEpisodes() {
        viewModelScope.launchNonCancellable {
            downloadManager.deletePendingEpisodes()
        }
    }

    /**
     * Returns the skipIntroLength used by this anime or the default one.
     */
    fun getAnimeSkipIntroLength(): Int {
        val default = gesturePreferences.defaultIntroLength().get()
        val anime = currentAnime.value ?: return default
        val skipIntroLength = anime.skipIntroLength
        val skipIntroDisable = anime.skipIntroDisable
        return when {
            skipIntroDisable -> 0
            skipIntroLength <= 0 -> default
            else -> anime.skipIntroLength
        }
    }

    /**
     * Updates the skipIntroLength for the open anime.
     */
    fun setAnimeSkipIntroLength(skipIntroLength: Long) {
        val anime = currentAnime.value ?: return
        if (!anime.favorite) return
        // Skip unnecessary database operation
        if (skipIntroLength == getAnimeSkipIntroLength().toLong()) return
        viewModelScope.launchIO {
            setAnimeViewerFlags.awaitSetSkipIntroLength(anime.id, skipIntroLength)
            _currentAnime.update { _ -> getAnime.await(anime.id) }
        }
    }

    /**
     * Generate a filename for the given [anime] and [timePos]
     */
    private fun generateFilename(
        anime: Anime,
        timePos: String,
    ): String? {
        val episode = currentEpisode.value ?: return null
        val filenameSuffix = " - $timePos"
        return DiskUtil.buildValidFilename(
            "${anime.title} - ${episode.name}".takeBytes(
                DiskUtil.MAX_FILE_NAME_BYTES - filenameSuffix.byteSize(),
            ),
        ) +
            filenameSuffix
    }

    /**
     * Returns the response of the AniSkipApi for this episode.
     * just works if tracking is enabled.
     */
    suspend fun aniSkipResponse(playerDuration: Int?): List<TimeStamp>? {
        val animeId = currentAnime.value?.id ?: return null
        val trackerManager = Injekt.get<TrackerManager>()
        var malId: Long?
        val episodeNumber = currentEpisode.value?.episode_number?.toInt() ?: return null
        if (getTracks.await(animeId).isEmpty()) {
            logcat { "AniSkip: No tracks found for anime $animeId" }
            return null
        }

        getTracks.await(animeId).map { track ->
            val tracker = trackerManager.get(track.trackerId)
            malId = when (tracker) {
                is MyAnimeList -> track.remoteId
                is Anilist -> AniSkipApi().getMalIdFromAL(track.remoteId)
                else -> null
            }
            val duration = playerDuration ?: return null
            return malId?.let {
                AniSkipApi().getResult(it.toInt(), episodeNumber, duration.toLong())
            }
        }
        return null
    }

    val introSkipEnabled = playerPreferences.enableSkipIntro().get()
    private val autoSkip = playerPreferences.autoSkipIntro().get()
    private val netflixStyle = playerPreferences.enableNetflixStyleIntroSkip().get()

    private val defaultWaitingTime = playerPreferences.waitingTimeIntroSkip().get()
    var waitingSkipIntro = defaultWaitingTime

    fun setChapter(position: Float) {
        getCurrentChapter(position)?.let { (chapterIndex, chapter) ->
            if (currentChapter.value != chapter) {
                _currentChapter.update { _ -> chapter }
            }

            if (!introSkipEnabled) {
                return
            }

            if (chapter.chapterType == ChapterType.Other) {
                _skipIntroText.update { _ -> null }
                waitingSkipIntro = defaultWaitingTime
            } else {
                val nextChapterPos = chapters.value.getOrNull(chapterIndex + 1)?.start ?: pos.value

                if (netflixStyle) {
                    // show a toast with the seconds before the skip
                    if (waitingSkipIntro == defaultWaitingTime) {
                        showToast(
                            "Skip Intro: ${localizedString(
                                AYMR.strings.player_aniskip_dontskip_toast,
                                chapter.name,
                                waitingSkipIntro,
                            )}",
                        )
                    }
                    showSkipIntroButton(chapter, nextChapterPos, waitingSkipIntro)
                    waitingSkipIntro--
                } else if (autoSkip) {
                    seekToWithText(
                        seekValue = nextChapterPos.toInt(),
                        text = localizedString(AYMR.strings.player_intro_skipped, chapter.name),
                    )
                } else {
                    updateSkipIntroButton(chapter.chapterType)
                }
            }
        }
    }

    private fun updateSkipIntroButton(chapterType: ChapterType) {
        val skipButtonString = chapterType.getStringRes()

        _skipIntroText.update { _ ->
            skipButtonString?.let {
                localizedString(
                    AYMR.strings.player_skip_action,
                    localizedString(skipButtonString),
                )
            }
        }
    }

    private fun showSkipIntroButton(chapter: IndexedSegment, nextChapterPos: Float, waitingTime: Int) {
        if (waitingTime > -1) {
            if (waitingTime > 0) {
                _skipIntroText.update { _ -> localizedString(AYMR.strings.player_aniskip_dontskip) }
            } else {
                seekToWithText(
                    seekValue = nextChapterPos.toInt(),
                    text = localizedString(AYMR.strings.player_aniskip_skip, chapter.name),
                )
            }
        } else {
            // when waitingTime is -1, it means that the user cancelled the skip
            updateSkipIntroButton(chapter.chapterType)
        }
    }

    fun onSkipIntro() {
        getCurrentChapter()?.let { (chapterIndex, chapter) ->
            // this stops the counter
            if (waitingSkipIntro > 0 && netflixStyle) {
                waitingSkipIntro = -1
                return
            }

            val nextChapterPos = chapters.value.getOrNull(chapterIndex + 1)?.start ?: pos.value

            seekToWithText(
                seekValue = nextChapterPos.toInt(),
                text = localizedString(AYMR.strings.player_aniskip_skip, chapter.name),
            )
        }
    }

    private fun getCurrentChapter(position: Float? = null): IndexedValue<IndexedSegment>? {
        return chapters.value.withIndex()
            .filter { it.value.start <= (position ?: pos.value) }
            .maxByOrNull { it.value.start }
    }

    fun setPrimaryCustomButtonTitle(button: CustomButton) {
        _primaryButtonTitle.update { _ -> button.name }
    }

    sealed class Event {
        data class SetArtResult(val result: SetAsArt, val artType: ArtType) : Event()
        data class SavedImage(val result: SaveImageResult) : Event()
        data class ShareImage(val uri: Uri, val seconds: String) : Event()
    }
}

fun CustomButton.execute() {
    MPVLib.command(arrayOf("script-message", "call_button_$id"))
}

fun CustomButton.executeLongPress() {
    MPVLib.command(arrayOf("script-message", "call_button_${id}_long"))
}

fun Float.normalize(inMin: Float, inMax: Float, outMin: Float, outMax: Float): Float {
    return (this - inMin) * (outMax - outMin) / (inMax - inMin) + outMin
}
