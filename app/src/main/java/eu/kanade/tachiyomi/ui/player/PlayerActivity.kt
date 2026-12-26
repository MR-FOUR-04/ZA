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
 * Code is a mix between PlayerActivity from mpvKt and the former
 * PlayerActivity from Aniyomi.
 */

package eu.kanade.tachiyomi.ui.player

import android.annotation.SuppressLint
import android.app.PictureInPictureParams
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.AssetManager
import android.content.res.Configuration
import android.graphics.Rect
import android.media.AudioManager
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.DisplayMetrics
import android.util.Rational
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import androidx.media.AudioAttributesCompat
import androidx.media.AudioFocusRequestCompat
import androidx.media.AudioManagerCompat
import aniyomi.core.common.torrent.TorrentPreferences
import aniyomi.core.common.torrent.TorrentServerApi
import aniyomi.core.common.torrent.TorrentServerUtils
import com.hippo.unifile.UniFile
import dev.icerock.moko.resources.StringResource
import eu.kanade.presentation.theme.TachiyomiTheme
import eu.kanade.tachiyomi.animesource.model.ChapterType
import eu.kanade.tachiyomi.animesource.model.Hoster
import eu.kanade.tachiyomi.animesource.model.HttpServer
import eu.kanade.tachiyomi.animesource.model.SerializableHoster.Companion.serialize
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import eu.kanade.tachiyomi.crash.CrashReporter
import eu.kanade.tachiyomi.data.notification.NotificationReceiver
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.data.torrent.service.TorrentServerService
import eu.kanade.tachiyomi.databinding.PlayerLayoutBinding
import eu.kanade.tachiyomi.network.HeaderSanitizer
import eu.kanade.tachiyomi.network.NetworkPreferences
import eu.kanade.tachiyomi.ui.base.activity.BaseActivity
import eu.kanade.tachiyomi.ui.coachmark.CoachStep
import eu.kanade.tachiyomi.ui.coachmark.FeatureCoachMarkHost
import eu.kanade.tachiyomi.ui.main.MainActivity
import eu.kanade.tachiyomi.ui.party.PartyManager
import eu.kanade.tachiyomi.ui.party.PartyPlayerOverlay
import eu.kanade.tachiyomi.ui.player.controls.PlayerControls
import eu.kanade.tachiyomi.ui.player.controls.components.sheets.HosterState
import eu.kanade.tachiyomi.ui.player.settings.AdvancedPlayerPreferences
import eu.kanade.tachiyomi.ui.player.settings.AudioPreferences
import eu.kanade.tachiyomi.ui.player.settings.GesturePreferences
import eu.kanade.tachiyomi.ui.player.settings.PlayerPreferences
import eu.kanade.tachiyomi.ui.player.utils.ChapterUtils
import eu.kanade.tachiyomi.ui.player.utils.ChapterUtils.Companion.getStringRes
import eu.kanade.tachiyomi.ui.system.attachSystemQuestOverlay
import eu.kanade.tachiyomi.util.system.powerManager
import eu.kanade.tachiyomi.util.system.toShareIntent
import eu.kanade.tachiyomi.util.system.toast
import `is`.xyz.mpv.MPVLib
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import logcat.LogPriority
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.lang.launchNonCancellable
import tachiyomi.core.common.util.lang.launchUI
import tachiyomi.core.common.util.lang.withUIContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.custombuttons.model.CustomButton
import tachiyomi.domain.resume.VerseSmartResume
import tachiyomi.domain.storage.service.StorageManager
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_share
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.i18n.aniyomi.background_updated
import tachiyomi.i18n.aniyomi.http_server_start_failure
import tachiyomi.i18n.aniyomi.mpv_media_title
import tachiyomi.i18n.aniyomi.no_available_videos
import tachiyomi.i18n.aniyomi.share_screenshot_info
import tachiyomi.i18n.aniyomi.thumbnail_updated
import tachiyomi.i18n.cover_updated
import tachiyomi.i18n.notification_cover_update_failed
import tachiyomi.i18n.notification_first_add_to_library
import tachiyomi.i18n.picture_saved
import tachiyomi.i18n.unknown_error
import tachiyomi.i18n.verse_player_coach_bottom_body
import tachiyomi.i18n.verse_player_coach_bottom_title
import tachiyomi.i18n.verse_player_coach_episode_body
import tachiyomi.i18n.verse_player_coach_episode_title
import tachiyomi.i18n.verse_player_coach_more_body
import tachiyomi.i18n.verse_player_coach_more_title
import tachiyomi.i18n.verse_player_coach_party_body
import tachiyomi.i18n.verse_player_coach_party_title
import tachiyomi.i18n.verse_player_coach_play_body
import tachiyomi.i18n.verse_player_coach_play_title
import tachiyomi.i18n.verse_player_coach_quality_body
import tachiyomi.i18n.verse_player_coach_quality_title
import tachiyomi.i18n.verse_player_coach_seek_body
import tachiyomi.i18n.verse_player_coach_seek_title
import tachiyomi.i18n.verse_player_coach_tracks_body
import tachiyomi.i18n.verse_player_coach_tracks_title
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.time.Duration.Companion.seconds

class PlayerActivity : BaseActivity(), PlayerHost {
    private val viewModel by viewModels<PlayerViewModel>(factoryProducer = { PlayerViewModelProviderFactory() })
    private val binding by lazy { PlayerLayoutBinding.inflate(layoutInflater) }
    private val partyManager: PartyManager by lazy { Injekt.get() }
    private val playerObserver by lazy { PlayerObserver(this) }
    val player by lazy { binding.player }
    val windowInsetsController by lazy { WindowCompat.getInsetsController(window, window.decorView) }
    val audioManager by lazy { getSystemService(Context.AUDIO_SERVICE) as AudioManager }

    private var mediaSession: MediaSession? = null
    private val gesturePreferences: GesturePreferences by lazy { viewModel.gesturePreferences }
    private val playerPreferences: PlayerPreferences by lazy { viewModel.playerPreferences }
    private val audioPreferences: AudioPreferences = Injekt.get()
    private val advancedPlayerPreferences: AdvancedPlayerPreferences = Injekt.get()
    private val networkPreferences: NetworkPreferences = Injekt.get()
    private val storageManager: StorageManager = Injekt.get()
    private val torrentServerApi: TorrentServerApi = Injekt.get()
    private val torrentServerUtils: TorrentServerUtils = Injekt.get()
    private val torrentPreferences: TorrentPreferences = Injekt.get()

    private var audioFocusRequest: AudioFocusRequestCompat? = null
    private var restoreAudioFocus: () -> Unit = {}

    private var hostRegistered = false

    // Whether playback was running when the System quest popup
    // paused it. "Later" resumes only then, so a user who had
    // already paused stays paused exactly where they were.
    private var systemQuestResumeOnLater = false

    @Volatile
    private var pendingVideoGeneration: Int = Int.MIN_VALUE

    @Volatile
    private var loadedEpisodeGeneration: Int = Int.MIN_VALUE

    // Incremented on every MPV file-loaded; the load watchdog
    // compares its capture so a server switch (same episode
    // generation) is still distinguishable from a dead load.
    @Volatile
    private var fileLoadedCount: Int = 0

    // Incremented on every setVideo; an mpv end-file error is
    // handled once per load serial, so duplicate error events for
    // the same dead stream cannot burn the fallback chain, while
    // the next server's own failure (new serial) still advances it.
    @Volatile
    private var loadSerial: Int = 0

    @Volatile
    private var handledFailureSerial: Int = -1

    @Volatile
    private var stallWatchdogSerial: Int = -1

    /** One failure handling per load, whatever the trigger was. */
    private fun handleStreamFailureOnce(): Boolean {
        if (handledFailureSerial == loadSerial) return false
        handledFailureSerial = loadSerial
        viewModel.onPlaybackStreamFailed()
        return true
    }
    private var pipRect: Rect? = null
    val isPipSupportedAndEnabled by lazy {
        packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) &&
            playerPreferences.enablePip().get()
    }

    private var pipReceiver: BroadcastReceiver? = null

    // Written on the main thread (setVideo, onDestroy) and read
    // from IO launches (stopHttpServerIfOwned after torrent
    // uploads); volatile so a stale launch never acts on a
    // cached reference.
    @Volatile
    private var httpServer: HttpServer? = null

    // The process default handler displaced by the player's own handler
    // (installed in onCreate), plus the player's handler instance itself
    // for identity checks. onDestroy restores the displaced handler so
    // crashes after the player exits reach the app-level handler (crash
    // screen + report) instead of being swallowed by a lambda capturing
    // this destroyed activity for the rest of the process lifetime.
    private var previousUncaughtExceptionHandler: Thread.UncaughtExceptionHandler? = null
    private var playerUncaughtExceptionHandler: Thread.UncaughtExceptionHandler? = null

    private val noisyReceiver = object : BroadcastReceiver() {
        var initialized = false
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                viewModel.pause()
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    companion object {
        fun newIntent(
            context: Context,
            animeId: Long?,
            episodeId: Long?,
            hostList: List<Hoster>? = null,
            hostIndex: Int? = null,
            vidIndex: Int? = null,
        ): Intent {
            return Intent(context, PlayerActivity::class.java).apply {
                putExtra("animeId", animeId)
                putExtra("episodeId", episodeId)
                hostIndex?.let { putExtra("hostIndex", it) }
                vidIndex?.let { putExtra("vidIndex", it) }
                hostList?.let { putExtra("hostList", it.serialize()) }
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
        }

        internal const val MPV_DIR = "mpv"
        private const val MPV_FONTS_DIR = "fonts"
        private const val MPV_SCRIPTS_DIR = "scripts"
        private const val MPV_SCRIPTS_OPTS_DIR = "script-opts"
        private const val MPV_SHADERS_DIR = "shaders"
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)

        val animeId = intent.extras?.getLong("animeId") ?: -1
        val episodeId = intent.extras?.getLong("episodeId") ?: -1
        val hostList = intent.extras?.getString("hostList") ?: ""
        val hostIndex = intent.extras?.getInt("hostIndex") ?: -1
        val vidIndex = intent.extras?.getInt("vidIndex") ?: -1
        if (animeId == -1L || episodeId == -1L) {
            finish()
            return
        }
        NotificationReceiver.dismissNotification(
            this,
            animeId.hashCode(),
            Notifications.ID_NEW_EPISODES,
        )

        viewModel.saveCurrentEpisodeWatchingProgress()

        // Bump and capture the generation here, on the main
        // thread, before dispatching: launchNonCancellable runs
        // on IO, so a capture inside the block could land after
        // a main-thread episode change (resetState's bump) and
        // tag this init's old episode with the new generation.
        // The bump also invalidates any earlier load still in
        // flight (a previous init or changeEpisode), so its
        // hosters and errors drop instead of finishing or
        // overwriting this episode. On the first load
        // (onCreate -> onNewIntent) the bump only moves the
        // counter past its initial value; this load captures
        // the post-bump value and is current at loadHosters.
        val initGeneration = viewModel.bumpHosterGeneration()

        lifecycleScope.launchNonCancellable {
            // This block runs on IO and can be dispatched
            // late: gate the true-writes like the clears
            // below, or a stale block landing after the
            // current load cleared the flags would leave a
            // stuck spinner (its clears are gated off). A
            // superseding load sets its own true-writes under
            // its own current generation.
            if (viewModel.isCurrentHosterGeneration(initGeneration)) {
                viewModel.updateIsLoadingEpisode(true)
            }
            if (viewModel.isCurrentHosterGeneration(initGeneration)) {
                viewModel.updateIsLoadingHosters(true)
            }

            val initResult = viewModel.init(animeId, episodeId, hostList, hostIndex, vidIndex, initGeneration)
            if (!initResult.second.getOrDefault(false)) {
                val exception = initResult.second.exceptionOrNull() ?: IllegalStateException(
                    "Unknown error",
                )
                withUIContext {
                    // An episode change during init() makes
                    // this failure stale: finishing here would
                    // kill the new episode's player.
                    if (viewModel.isCurrentHosterGeneration(initGeneration)) {
                        setInitialEpisodeError(exception)
                    }
                }
                // Init failed before a source was set: stop here instead
                // of falling through to loadHosters on a null source,
                // which clobbered the real error with an NPE toast.
                // A stale init must not clear the new episode's
                // loading flag either.
                if (viewModel.isCurrentHosterGeneration(initGeneration)) {
                    viewModel.updateIsLoadingHosters(false)
                }
                return@launchNonCancellable
            }

            val source = viewModel.currentSource.value
            if (source == null) {
                withUIContext {
                    if (viewModel.isCurrentHosterGeneration(initGeneration)) {
                        setInitialEpisodeError(IllegalStateException("Unknown error"))
                    }
                }
                if (viewModel.isCurrentHosterGeneration(initGeneration)) {
                    viewModel.updateIsLoadingHosters(false)
                }
                return@launchNonCancellable
            }

            if (viewModel.isCurrentHosterGeneration(initGeneration)) {
                viewModel.updateIsLoadingHosters(false)
            }

            lifecycleScope.launch {
                viewModel.loadHosters(
                    source = source,
                    hosterList = initResult.first.hosterList ?: emptyList(),
                    hosterIndex = initResult.first.videoIndex.first,
                    videoIndex = initResult.first.videoIndex.second,
                    generation = initGeneration,
                )
            }
        }

        setIntent(intent)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        registerSecureActivity(this)
        super.onCreate(savedInstanceState)
        onBackPressedDispatcher.addCallback(this, pipBackCallback)
        setContentView(binding.root)
        // Quest popup over the player: pause while it is up, and
        // "Later" dismisses it and resumes directly where the user
        // was — no dashboard, no navigation away from the episode.
        attachSystemQuestOverlay(
            this,
            onVisible = {
                systemQuestResumeOnLater = !viewModel.paused.value
                runCatching { viewModel.pause() }
            },
            onLater = {
                if (systemQuestResumeOnLater) {
                    runCatching { viewModel.unpause() }
                }
                systemQuestResumeOnLater = false
            },
        )

        if (!setupPlayerMPV()) return
        // Register after setupPlayerMPV: creating the ViewModel starts
        // its custom-buttons fetch, and the host replay writes the
        // buttons script into the scripts directory setupPlayerMPV
        // has just recreated.
        viewModel.registerHost(this)
        hostRegistered = true
        setupPlayerAudio()
        setupMediaSession()
        setupPlayerOrientation()

        // Player-local crash handling while the player is open: toast
        // the error and finish instead of showing the app-level crash
        // screen. The displaced handler (the app-level
        // GlobalExceptionHandler installed by App) is saved here and
        // restored in onDestroy; without the restore, every later
        // uncaught exception in the process would be routed to this
        // lambda — no crash screen, no crash report, execution
        // continuing in whatever state the exception left behind.
        val handler = Thread.UncaughtExceptionHandler { _, throwable ->
            // Report as non-fatal: the process survives (toast + finish),
            // but the crash must still reach the problem reporter instead
            // of being swallowed while the player is open. Reporting is
            // file-write based and safe on the crashing thread; the
            // runCatching guarantees it can never break this handler.
            runCatching { CrashReporter.reportError(applicationContext, "player", throwable) }
            runOnUiThread {
                toast(AYMR.strings.no_available_videos)
            }
            logcat(LogPriority.ERROR, throwable)
            finish()
        }
        previousUncaughtExceptionHandler = Thread.getDefaultUncaughtExceptionHandler()
        playerUncaughtExceptionHandler = handler
        Thread.setDefaultUncaughtExceptionHandler(handler)

        viewModel.eventFlow
            .onEach { event ->
                when (event) {
                    is PlayerViewModel.Event.SavedImage -> {
                        onSaveImageResult(event.result)
                    }

                    is PlayerViewModel.Event.ShareImage -> {
                        onShareImageResult(event.uri, event.seconds)
                    }

                    is PlayerViewModel.Event.SetArtResult -> {
                        onSetAsArtResult(event.result, event.artType)
                    }
                }
            }
            .launchIn(lifecycleScope)

        binding.controls.setContent {
            TachiyomiTheme {
                // First player open: quick coach tour spotlighting
                // every control group once (Skip/Back/Next, missing
                // conditional targets auto-skip).
                FeatureCoachMarkHost(
                    featureId = "player_controls",
                    version = 1,
                    steps = listOf(
                        CoachStep(
                            "player_episode",
                            MR.strings.verse_player_coach_episode_title,
                            MR.strings.verse_player_coach_episode_body,
                        ),
                        CoachStep(
                            "player_party",
                            MR.strings.verse_player_coach_party_title,
                            MR.strings.verse_player_coach_party_body,
                        ),
                        CoachStep(
                            "player_tracks",
                            MR.strings.verse_player_coach_tracks_title,
                            MR.strings.verse_player_coach_tracks_body,
                        ),
                        CoachStep(
                            "player_quality",
                            MR.strings.verse_player_coach_quality_title,
                            MR.strings.verse_player_coach_quality_body,
                        ),
                        CoachStep(
                            "player_more",
                            MR.strings.verse_player_coach_more_title,
                            MR.strings.verse_player_coach_more_body,
                        ),
                        CoachStep(
                            "player_play",
                            MR.strings.verse_player_coach_play_title,
                            MR.strings.verse_player_coach_play_body,
                        ),
                        CoachStep(
                            "player_seek",
                            MR.strings.verse_player_coach_seek_title,
                            MR.strings.verse_player_coach_seek_body,
                        ),
                        CoachStep(
                            "player_bottom",
                            MR.strings.verse_player_coach_bottom_title,
                            MR.strings.verse_player_coach_bottom_body,
                        ),
                    ),
                ) {
                    Box(Modifier.fillMaxSize()) {
                        PlayerControls(
                            viewModel = viewModel,
                            onBackPress = {
                                if (isPipSupportedAndEnabled && player.paused == false &&
                                    playerPreferences.pipOnExit().get()
                                ) {
                                    enterPictureInPictureMode(createPipParams())
                                } else {
                                    finish()
                                }
                            },
                            modifier = Modifier.onGloballyPositioned {
                                pipRect = run {
                                    val boundsInWindow = it.boundsInWindow()
                                    Rect(
                                        boundsInWindow.left.toInt(),
                                        boundsInWindow.top.toInt(),
                                        boundsInWindow.right.toInt(),
                                        boundsInWindow.bottom.toInt(),
                                    )
                                }
                            },
                        )
                        PartyPlayerOverlay(
                            manager = partyManager,
                            viewModel = viewModel,
                            onOpenLobby = { createContext ->
                                partyManager.pendingCreateContext = createContext
                                startActivity(
                                    Intent(this@PlayerActivity, MainActivity::class.java).apply {
                                        putExtra(MainActivity.EXTRA_PARTY_OPEN, true)
                                        flags = Intent.FLAG_ACTIVITY_CLEAR_TOP
                                    },
                                )
                            },
                            onSearchTitle = { title ->
                                startActivity(
                                    Intent(this@PlayerActivity, MainActivity::class.java).apply {
                                        action = MainActivity.INTENT_SEARCH
                                        putExtra(MainActivity.INTENT_SEARCH_QUERY, title)
                                        flags = Intent.FLAG_ACTIVITY_CLEAR_TOP
                                    },
                                )
                            },
                        )
                    }
                }
            }
        }

        onNewIntent(this.intent)
    }

    override fun onDestroy() {
        if (hostRegistered) {
            viewModel.unregisterHost(this)
            hostRegistered = false
        }

        // Restore the default handler displaced in onCreate, before any
        // teardown that could itself fail. Identity-guarded: restore
        // only while our handler is still the installed default, so a
        // newer install is never clobbered, a destroy after a failed
        // onCreate (handler never installed) is a no-op, and repeated
        // init/destroy cycles never stack handlers.
        if (Thread.getDefaultUncaughtExceptionHandler() === playerUncaughtExceptionHandler) {
            Thread.setDefaultUncaughtExceptionHandler(previousUncaughtExceptionHandler)
        }
        playerUncaughtExceptionHandler = null
        previousUncaughtExceptionHandler = null

        player.isExiting = true

        httpServer?.stop()
        httpServer = null

        audioFocusRequest?.let {
            AudioManagerCompat.abandonAudioFocusRequest(audioManager, it)
        }
        audioFocusRequest = null

        mediaSession?.let {
            it.isActive = false
            it.release()
        }

        if (noisyReceiver.initialized) {
            unregisterReceiver(noisyReceiver)
            noisyReceiver.initialized = false
        }

        MPVLib.removeLogObserver(playerObserver)
        MPVLib.removeObserver(playerObserver)
        player.destroy()

        super.onDestroy()
    }

    override fun onPause() {
        viewModel.saveCurrentEpisodeWatchingProgress()

        if (isInPictureInPictureMode) {
            super.onPause()
            return
        }

        player.isExiting = true
        if (isFinishing) {
            viewModel.deletePendingEpisodes()
            MPVLib.command(arrayOf("stop"))
        } else {
            viewModel.pause()
        }

        super.onPause()
    }

    override fun onStop() {
        window.attributes.screenBrightness.let {
            if (playerPreferences.rememberPlayerBrightness().get() && it != -1f) {
                playerPreferences.playerBrightnessValue().set(it)
            }
        }

        if (isInPictureInPictureMode && powerManager.isInteractive) {
            viewModel.deletePendingEpisodes()
        }

        super.onStop()
    }

    override fun onUserLeaveHint() {
        if (isPipSupportedAndEnabled && player.paused == false && playerPreferences.pipOnExit().get()) {
            enterPictureInPictureMode()
        }
        super.onUserLeaveHint()
    }

    // Predictive back (enableOnBackInvokedCallback=true, targetSdk 36)
    // routes Back through the OnBackPressedDispatcher on API 33+, so the
    // PiP-on-exit logic must live in a callback: an onBackPressed()
    // override is never invoked on that path and Back would finish the
    // activity instead of entering PiP.
    private val pipBackCallback = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            if (isPipSupportedAndEnabled && player.paused == false && playerPreferences.pipOnExit().get()) {
                if (viewModel.sheetShown.value == Sheets.None &&
                    viewModel.panelShown.value == Panels.None &&
                    viewModel.dialogShown.value == Dialogs.None
                ) {
                    enterPictureInPictureMode()
                }
                // A sheet/panel/dialog is up: swallow Back here exactly
                // as the old override did (their own BackHandlers are
                // registered later and run before this callback).
            } else {
                isEnabled = false
                try {
                    onBackPressedDispatcher.onBackPressed()
                } finally {
                    // Dispatch is synchronous: if another
                    // callback handled Back without finishing
                    // the activity, re-arm this one or every
                    // later Back would skip PiP and finish.
                    if (!isFinishing) {
                        isEnabled = true
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        setPictureInPictureParams(createPipParams())
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.setFlags(
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        )
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        binding.root.systemUiVisibility =
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_LOW_PROFILE
        windowInsetsController.hide(WindowInsetsCompat.Type.systemBars())
        windowInsetsController.hide(WindowInsetsCompat.Type.navigationBars())
        windowInsetsController.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode = if (playerPreferences.playerFullscreen().get()) {
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            } else {
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER
            }
        }

        if (playerPreferences.rememberPlayerBrightness().get()) {
            playerPreferences.playerBrightnessValue().get().let {
                if (it != -1f) viewModel.changeBrightnessTo(it)
            }
        }
    }

    private fun executeMPVCommand(commands: Array<String>) {
        if (!player.isExiting) {
            MPVLib.command(commands)
        }
    }

    private fun UniFile.writeText(text: String) {
        this.openOutputStream().use {
            it.write(text.toByteArray())
        }
    }

    /**
     * Sets up the MPV config directory and initializes the player.
     *
     * This runs before the player's uncaught-exception handler is
     * installed, so a storage failure here (full disk, IO error) used to
     * crash the whole process. Returns false after toasting and
     * finishing when the config directory cannot be prepared; the
     * caller must stop onCreate in that case.
     */
    private fun setupPlayerMPV(): Boolean {
        val logLevel = if (networkPreferences.verboseLogging().get()) "info" else "warn"

        val mpvDir = UniFile.fromFile(applicationContext.filesDir)?.createDirectory(MPV_DIR)
        val configDirPath = mpvDir?.filePath
        if (mpvDir == null || configDirPath == null) {
            logcat(LogPriority.ERROR) { "Failed to create MPV config directory" }
            toast(MR.strings.unknown_error)
            finish()
            return false
        }

        try {
            mpvDir.createFile("mpv.conf")?.let { mpvConfFile ->
                advancedPlayerPreferences.mpvConf().get().let { mpvConfFile.writeText(it) }
            }
            mpvDir.createFile("input.conf")?.let { mpvInputFile ->
                advancedPlayerPreferences.mpvInput().get().let { mpvInputFile.writeText(it) }
            }
        } catch (e: IOException) {
            logcat(LogPriority.ERROR, e) { "Failed to write MPV config files" }
            toast(MR.strings.unknown_error)
            finish()
            return false
        }

        copyUserFiles(mpvDir)
        copyAssets(mpvDir)
        copyFontsDirectory(mpvDir)

        MPVLib.setOptionString("sub-ass-force-margins", "yes")
        MPVLib.setOptionString("sub-use-margins", "yes")

        player.initialize(
            configDir = configDirPath,
            cacheDir = applicationContext.cacheDir.path,
            logLvl = logLevel,
        )
        MPVLib.addLogObserver(playerObserver)
        MPVLib.addObserver(playerObserver)
        return true
    }

    private fun copyUserFiles(mpvDir: UniFile) {
        // Storage failures here (full disk, revoked SAF grant) must not
        // crash player startup: user scripts/shaders are optional, so
        // log and continue without them.
        try {
            // First, delete all present scripts
            val scriptsDir = { mpvDir.createDirectory(MPV_SCRIPTS_DIR) }
            val scriptOptsDir = { mpvDir.createDirectory(MPV_SCRIPTS_OPTS_DIR) }
            val shadersDir = { mpvDir.createDirectory(MPV_SHADERS_DIR) }

            scriptsDir()?.delete()
            scriptOptsDir()?.delete()
            shadersDir()?.delete()

            // Then, copy the user files from the Aniyomi directory
            if (advancedPlayerPreferences.mpvUserFiles().get()) {
                storageManager.getScriptsDirectory()?.listFiles()?.forEach { file ->
                    val outFile = scriptsDir()?.createFile(file.name)
                    outFile?.let {
                        file.openInputStream().copyTo(it.openOutputStream())
                    }
                }
                storageManager.getScriptOptsDirectory()?.listFiles()?.forEach { file ->
                    val outFile = scriptOptsDir()?.createFile(file.name)
                    outFile?.let {
                        file.openInputStream().copyTo(it.openOutputStream())
                    }
                }
                storageManager.getShadersDirectory()?.listFiles()?.forEach { file ->
                    val outFile = shadersDir()?.createFile(file.name)
                    outFile?.let {
                        file.openInputStream().copyTo(it.openOutputStream())
                    }
                }
            }

            // Copy over the bridge file
            val luaFile = scriptsDir()?.createFile("aniyomi.lua")
            val luaBridge = assets.open("aniyomi.lua")
            luaFile?.openOutputStream()?.bufferedWriter()?.use { scriptLua ->
                luaBridge.bufferedReader().use { scriptLua.write(it.readText()) }
            }
        } catch (e: IOException) {
            logcat(LogPriority.ERROR, e) { "Failed to copy MPV user files" }
        }
    }

    private fun copyAssets(mpvDir: UniFile) {
        val assetManager = this.assets
        val files = arrayOf("subfont.ttf", "cacert.pem")
        for (filename in files) {
            var ins: InputStream? = null
            var out: OutputStream? = null
            try {
                ins = assetManager.open(filename, AssetManager.ACCESS_STREAMING)
                val outFile = mpvDir.createFile(filename)
                if (outFile == null) {
                    logcat(LogPriority.ERROR) { "Failed to create asset file: $filename" }
                    continue
                }
                // Note that .available() officially returns an *estimated* number of bytes available
                // this is only true for generic streams, asset streams return the full file size
                if (outFile.length() == ins.available().toLong()) {
                    logcat(LogPriority.VERBOSE) { "Skipping copy of asset file (exists same size): $filename" }
                    continue
                }
                out = outFile.openOutputStream()
                ins.copyTo(out)
                logcat(LogPriority.WARN) { "Copied asset file: $filename" }
            } catch (e: IOException) {
                logcat(LogPriority.ERROR, e) { "Failed to copy asset file: $filename" }
            } finally {
                ins?.close()
                out?.close()
            }
        }
    }

    private fun copyFontsDirectory(mpvDir: UniFile) {
        // TODO: I think this is a bad hack.
        //  We need to find a way to let MPV directly access our fonts directory.
        CoroutineScope(Dispatchers.IO).launchIO {
            try {
                val fontsDirectory = mpvDir.createDirectory(MPV_FONTS_DIR) ?: return@launchIO

                storageManager.getFontsDirectory()?.listFiles()?.forEach { font ->
                    val outFile = fontsDirectory.createFile(font.name)
                    outFile?.let {
                        font.openInputStream().copyTo(it.openOutputStream())
                    }
                }

                fontsDirectory.filePath?.let { fontsPath ->
                    MPVLib.setPropertyString("sub-fonts-dir", fontsPath)
                    MPVLib.setPropertyString("osd-fonts-dir", fontsPath)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                logcat(LogPriority.ERROR, e) { "Failed to copy MPV fonts" }
            }
        }
    }

    override fun setupCustomButtons(buttons: List<CustomButton>) {
        CoroutineScope(Dispatchers.IO).launchIO {
            val scriptsDir = {
                UniFile.fromFile(applicationContext.filesDir)
                    ?.createDirectory(MPV_DIR)
                    ?.createDirectory(MPV_SCRIPTS_DIR)
            }

            val scriptsDirPath = scriptsDir()?.filePath
            if (scriptsDirPath == null) {
                logcat(LogPriority.ERROR) { "Failed to create MPV scripts directory" }
                return@launchIO
            }

            val primaryButtonId = viewModel.primaryButton.value?.id ?: 0L

            val customButtonsContent = buildString {
                append(
                    """
                        local lua_modules = mp.find_config_file('scripts')
                        if lua_modules then
                            package.path = package.path .. ';' .. lua_modules .. '/?.lua;' .. lua_modules .. '/?/init.lua;' .. '$scriptsDirPath' .. '/?.lua'
                        end
                        local aniyomi = require 'aniyomi'
                    """.trimIndent(),
                )

                buttons.forEach { button ->
                    append(
                        """
                            ${button.getButtonOnStartup(primaryButtonId)}
                            function button${button.id}()
                                ${button.getButtonContent(primaryButtonId)}
                            end
                            mp.register_script_message('call_button_${button.id}', button${button.id})
                            function button${button.id}long()
                                ${button.getButtonLongPressContent(primaryButtonId)}
                            end
                            mp.register_script_message('call_button_${button.id}_long', button${button.id}long)
                        """.trimIndent(),
                    )
                }
            }

            try {
                val file = scriptsDir()?.createFile("custombuttons.lua")
                file?.openOutputStream()?.bufferedWriter()?.use {
                    it.write(customButtonsContent)
                }

                file?.filePath?.let { filePath ->
                    MPVLib.command(arrayOf("load-script", filePath))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                logcat(LogPriority.ERROR, e) { "Failed to write custom buttons script" }
            }
        }
    }

    private fun setupPlayerAudio() {
        with(audioPreferences) {
            audioChannels().get().let { MPVLib.setPropertyString(it.property, it.value) }

            val request = AudioFocusRequestCompat.Builder(AudioManagerCompat.AUDIOFOCUS_GAIN).also {
                it.setAudioAttributes(
                    AudioAttributesCompat.Builder().setUsage(AudioAttributesCompat.USAGE_MEDIA)
                        .setContentType(AudioAttributesCompat.CONTENT_TYPE_MUSIC).build(),
                )
                it.setOnAudioFocusChangeListener(audioFocusChangeListener)
            }.build()
            AudioManagerCompat.requestAudioFocus(audioManager, request).let {
                if (it == AudioManager.AUDIOFOCUS_REQUEST_FAILED) return@let
                audioFocusRequest = request
            }
        }
    }

    private val audioFocusChangeListener = AudioManager.OnAudioFocusChangeListener {
        when (it) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            -> {
                val oldRestore = restoreAudioFocus
                val wasPlayerPaused = player.paused ?: false
                viewModel.pause()
                restoreAudioFocus = {
                    oldRestore()
                    if (!wasPlayerPaused) viewModel.unpause()
                }
            }

            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                MPVLib.command(arrayOf("multiply", "volume", "0.5"))
                restoreAudioFocus = {
                    MPVLib.command(arrayOf("multiply", "volume", "2"))
                }
            }

            AudioManager.AUDIOFOCUS_GAIN -> {
                restoreAudioFocus()
                restoreAudioFocus = {}
            }

            AudioManager.AUDIOFOCUS_REQUEST_FAILED -> {
                logcat(LogPriority.DEBUG) { "didn't get audio focus" }
            }
        }
    }

    override fun onResume() {
        if (!player.isExiting) {
            super.onResume()
            return
        }

        player.isExiting = false
        super.onResume()

        viewModel.currentVolume.update {
            audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).also {
                if (it < viewModel.maxVolume) viewModel.changeMPVVolumeTo(100)
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        if (!isInPictureInPictureMode) {
            viewModel.changeVideoAspect(playerPreferences.aspectState().get())
        } else {
            viewModel.hideControls()
        }
        super.onConfigurationChanged(newConfig)
    }

    // PlayerHost: window/PiP operations the ViewModel delegates to
    // the live activity instead of holding it.

    override fun setVideo(video: Video, generation: Int) {
        setVideo(video, null, generation)
    }

    override fun changeEpisode(episodeId: Long, autoPlay: Boolean) {
        switchEpisode(episodeId, autoPlay)
    }

    override fun refreshPipParams() {
        runCatching {
            setPictureInPictureParams(createPipParams())
        }
    }

    override fun setStatusBarsVisible(visible: Boolean) {
        if (visible) {
            windowInsetsController.show(WindowInsetsCompat.Type.statusBars())
        } else {
            windowInsetsController.hide(WindowInsetsCompat.Type.statusBars())
        }
    }

    override fun setWindowBrightness(brightness: Float) {
        window.attributes = window.attributes.apply {
            screenBrightness = brightness
        }
    }

    @Suppress("DEPRECATION")
    override fun displayAspectRatio(): Double {
        val dm = DisplayMetrics()
        windowManager.defaultDisplay.getRealMetrics(dm)
        return dm.widthPixels / dm.heightPixels.toDouble()
    }

    override fun currentRequestedOrientation(): Int = requestedOrientation

    override fun setRequestedOrientation(orientation: Int) {
        super.setRequestedOrientation(orientation)
    }

    // Resolves against this activity's context, which carries the
    // per-app locales on every API level (AppCompat attachBaseContext
    // pre-33, framework per-app locales from 33).
    override fun localizedString(resource: StringResource, vararg args: Any): String =
        stringResource(resource, *args)

    // A bunch of observers

    internal fun onObserverEvent(property: String, value: Long) {
        if (player.isExiting) return
        when (property) {
            "time-pos" -> {
                viewModel.updatePlayBackPos(value.toFloat())
                viewModel.setChapter(value.toFloat())
            }

            "demuxer-cache-time" -> viewModel.updateReadAhead(value = value)

            "volume" -> viewModel.setMPVVolume(value.toInt())

            "volume-max" -> viewModel.volumeBoostCap = value.toInt() - 100

            // "chapter" -> viewModel.updateChapter(value)
            "duration" -> viewModel.duration.update { value.toFloat() }

            "user-data/current-anime/intro-length" -> viewModel.setAnimeSkipIntroLength(value)
        }
    }

    internal fun onObserverEvent(property: String) {
        if (player.isExiting) return
        when (property) {
            "chapter-list" -> {
                viewModel.loadChapters()
                viewModel.updateChapter(0)
            }

            "track-list" -> viewModel.loadTracks()
        }
    }

    internal fun onObserverEvent(property: String, value: Boolean) {
        if (player.isExiting) return
        when (property) {
            "pause" -> {
                if (value && player.paused == true) {
                    viewModel.pause()
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else if (!value && player.paused == false) {
                    viewModel.unpause()
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }

                runCatching {
                    setPictureInPictureParams(createPipParams())
                }
            }

            "paused-for-cache" -> {
                viewModel.isLoading.update { value }
                if (value && viewModel.paused.value != true) {
                    // Mid-playback stall recovery: a stream that
                    // buffers forever without an mpv error used to
                    // spin forever. 25s of cache-pause with no
                    // recovery hands over to server fallback.
                    val serial = loadSerial
                    if (stallWatchdogSerial != serial) {
                        stallWatchdogSerial = serial
                        lifecycleScope.launch {
                            delay(25_000)
                            if (!player.isExiting &&
                                loadSerial == serial &&
                                player.pausedForCache == true &&
                                viewModel.paused.value != true
                            ) {
                                handleStreamFailureOnce()
                            }
                        }
                    }
                }
            }

            "seeking" -> {
                viewModel.isLoading.update { value }
            }

            "eof-reached" -> {
                endFile(value)
            }
        }
    }

    val trackId: (String) -> Int? = {
        when (it) {
            "auto" -> null
            "no" -> -1
            else -> it.toInt()
        }
    }

    internal fun onObserverEvent(property: String, value: String) {
        if (player.isExiting) return
        when (property.substringBeforeLast("/")) {
            "aid" -> trackId(value)?.let { viewModel.updateAudio(it) }

            "sid" -> trackId(value)?.let { viewModel.updateSubtitle(it, viewModel.selectedSubtitles.value.second) }

            "secondary-sid" -> trackId(value)?.let {
                viewModel.updateSubtitle(viewModel.selectedSubtitles.value.first, it)
            }

            "hwdec", "hwdec-current" -> viewModel.getDecoder()

            "user-data/aniyomi" -> viewModel.handleLuaInvocation(property, value)
        }
    }

    @SuppressLint("NewApi")
    internal fun onObserverEvent(property: String, value: Double) {
        if (player.isExiting) return
        when (property) {
            "speed" -> viewModel.updatePlaybackSpeed(value.toFloat())
            "video-params/aspect" -> if (isPipSupportedAndEnabled) createPipParams()
        }
    }

    internal fun event(eventId: Int) {
        if (player.isExiting) return
        when (eventId) {
            MPVLib.mpvEventId.MPV_EVENT_FILE_LOADED -> {
                viewModel.viewModelScope.launchIO { fileLoaded() }
            }

            MPVLib.mpvEventId.MPV_EVENT_SEEK -> viewModel.isLoading.update { true }

            MPVLib.mpvEventId.MPV_EVENT_PLAYBACK_RESTART -> player.isExiting = false
        }
    }

    fun createPipParams(): PictureInPictureParams {
        val builder = PictureInPictureParams.Builder()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val anime = viewModel.currentAnime.value
            val episode = viewModel.currentEpisode.value

            if (anime != null && episode != null) {
                builder.setTitle(anime.title).setSubtitle(episode.name)
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val autoEnter = playerPreferences.pipOnExit().get()
            builder.setAutoEnterEnabled(player.paused == false && autoEnter)
            builder.setSeamlessResizeEnabled(player.paused == false && autoEnter)
        }
        builder.setActions(
            createPipActions(
                context = this,
                isPaused = player.paused ?: true,
                replaceWithPrevious = playerPreferences.pipReplaceWithPrevious().get(),
                playlistCount = viewModel.currentPlaylist.value.size,
                playlistPosition = viewModel.getCurrentEpisodeIndex(),
            ),
        )
        builder.setSourceRectHint(pipRect)
        player.videoH?.let {
            val height = it
            // Only build the aspect ratio from positive dimensions: a
            // missing/zero aspect during load transitions would otherwise
            // NPE on the !! or throw building Rational(height, 0).
            val aspect = player.getVideoOutAspect()
            val width = aspect?.let { height * it }?.toInt() ?: 0
            if (height > 0 && width > 0) {
                val rational = Rational(height, width).toFloat()
                if (rational in 0.42..2.38) builder.setAspectRatio(Rational(width, height))
            }
        }
        return builder.build()
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        if (!isInPictureInPictureMode) {
            pipReceiver?.let {
                unregisterReceiver(pipReceiver)
                pipReceiver = null
            }
        } else {
            setPictureInPictureParams(createPipParams())
            viewModel.hideControls()
            viewModel.hideSeekBar()
            viewModel.isBrightnessSliderShown.update { false }
            viewModel.isVolumeSliderShown.update { false }
            viewModel.sheetShown.update { Sheets.None }
            pipReceiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    if (intent == null || intent.action != PIP_INTENTS_FILTER) return
                    when (intent.getIntExtra(PIP_INTENT_ACTION, 0)) {
                        PIP_PAUSE -> viewModel.pause()
                        PIP_PLAY -> viewModel.unpause()
                        PIP_NEXT -> viewModel.changeEpisode(false)
                        PIP_PREVIOUS -> viewModel.changeEpisode(true)
                        PIP_SKIP -> viewModel.seekBy(10)
                    }
                    setPictureInPictureParams(createPipParams())
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(pipReceiver, IntentFilter(PIP_INTENTS_FILTER), RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(pipReceiver, IntentFilter(PIP_INTENTS_FILTER))
            }
        }

        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
    }

    private fun setupPlayerOrientation() {
        if (player.isExiting) return
        requestedOrientation = when (playerPreferences.defaultPlayerOrientationType().get()) {
            PlayerOrientation.Free -> ActivityInfo.SCREEN_ORIENTATION_SENSOR

            PlayerOrientation.Video -> if ((player.getVideoOutAspect() ?: 0.0) > 1.0) {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            } else {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            }

            PlayerOrientation.Portrait -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT

            PlayerOrientation.ReversePortrait -> ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT

            PlayerOrientation.SensorPortrait -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT

            PlayerOrientation.Landscape -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE

            PlayerOrientation.ReverseLandscape -> ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT

            PlayerOrientation.SensorLandscape -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> {
                viewModel.changeVolumeBy(1)
                viewModel.displayVolumeSlider()
            }

            KeyEvent.KEYCODE_VOLUME_DOWN -> {
                viewModel.changeVolumeBy(-1)
                viewModel.displayVolumeSlider()
            }

            KeyEvent.KEYCODE_DPAD_LEFT -> viewModel.handleLeftDoubleTap()

            KeyEvent.KEYCODE_DPAD_RIGHT -> viewModel.handleRightDoubleTap()

            KeyEvent.KEYCODE_SPACE -> viewModel.pauseUnpause()

            KeyEvent.KEYCODE_MEDIA_STOP -> finishAndRemoveTask()

            KeyEvent.KEYCODE_MEDIA_REWIND -> viewModel.handleLeftDoubleTap()

            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> viewModel.handleRightDoubleTap()

            // other keys should be bound by the user in input.conf ig
            else -> {
                event?.let { player.onKey(it) }
                super.onKeyDown(keyCode, event)
            }
        }
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        if (player.onKey(event!!)) return true
        return super.onKeyUp(keyCode, event)
    }

    private fun setupMediaSession() {
        val previousAction = gesturePreferences.mediaPreviousGesture().get()
        val playAction = gesturePreferences.mediaPlayPauseGesture().get()
        val nextAction = gesturePreferences.mediaNextGesture().get()

        mediaSession = MediaSession(this, "PlayerActivity").apply {
            setCallback(
                object : MediaSession.Callback() {
                    override fun onPlay() {
                        when (playAction) {
                            SingleActionGesture.None -> {}

                            SingleActionGesture.Seek -> {}

                            SingleActionGesture.PlayPause -> {
                                super.onPlay()
                                viewModel.unpause()
                                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                            }

                            SingleActionGesture.Custom -> {
                                MPVLib.command(arrayOf("keypress", CustomKeyCodes.MediaPlay.keyCode))
                            }

                            SingleActionGesture.Switch -> {}
                        }
                    }

                    override fun onPause() {
                        when (playAction) {
                            SingleActionGesture.None -> {}

                            SingleActionGesture.Seek -> {}

                            SingleActionGesture.PlayPause -> {
                                super.onPause()
                                viewModel.pause()
                                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                            }

                            SingleActionGesture.Custom -> {
                                MPVLib.command(arrayOf("keypress", CustomKeyCodes.MediaPlay.keyCode))
                            }

                            SingleActionGesture.Switch -> {}
                        }
                    }

                    override fun onSkipToPrevious() {
                        when (previousAction) {
                            SingleActionGesture.None -> {}

                            SingleActionGesture.Seek -> {
                                viewModel.leftSeek()
                            }

                            SingleActionGesture.PlayPause -> {
                                viewModel.pauseUnpause()
                            }

                            SingleActionGesture.Custom -> {
                                MPVLib.command(arrayOf("keypress", CustomKeyCodes.MediaPrevious.keyCode))
                            }

                            SingleActionGesture.Switch -> viewModel.changeEpisode(true)
                        }
                    }

                    override fun onSkipToNext() {
                        when (nextAction) {
                            SingleActionGesture.None -> {}

                            SingleActionGesture.Seek -> {
                                viewModel.rightSeek()
                            }

                            SingleActionGesture.PlayPause -> {
                                viewModel.pauseUnpause()
                            }

                            SingleActionGesture.Custom -> {
                                MPVLib.command(arrayOf("keypress", CustomKeyCodes.MediaNext.keyCode))
                            }

                            SingleActionGesture.Switch -> viewModel.changeEpisode(false)
                        }
                    }

                    override fun onStop() {
                        super.onStop()
                        isActive = false
                        this@PlayerActivity.onStop()
                    }
                },
            )
            setPlaybackState(
                PlaybackState.Builder()
                    .setActions(
                        PlaybackState.ACTION_PLAY or
                            PlaybackState.ACTION_PAUSE or
                            PlaybackState.ACTION_STOP or
                            PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                            PlaybackState.ACTION_SKIP_TO_NEXT,
                    )
                    .build(),
            )
            isActive = true
        }

        val filter = IntentFilter().apply { addAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY) }
        registerReceiver(noisyReceiver, filter)
        noisyReceiver.initialized = true
    }

    // ==== END MPVKT ====

    override fun onSaveInstanceState(outState: Bundle) {
        if (!isChangingConfigurations) {
            viewModel.onSaveInstanceStateNonConfigurationChange()
        }
        super.onSaveInstanceState(outState)
    }

    /**
     * Switches to the episode based on [episodeId],
     * @param episodeId id of the episode to switch the player to
     * @param autoPlay whether the episode is switching due to auto play
     */
    internal fun switchEpisode(episodeId: Long?, autoPlay: Boolean = true) {
        // Never tear down a playing episode for a target that
        // does not exist: pausing + clearing state first and
        // only then discovering there is no such episode is how
        // Next on the last episode killed playback. The caller
        // (changeEpisode) already showed the finished / first
        // episode message.
        val playlist = viewModel.currentPlaylist.value
        val targetIndex = playlist.indexOfFirst { it.id == episodeId }
        if (episodeId == null || episodeId == -1L ||
            (playlist.isNotEmpty() && targetIndex == -1)
        ) {
            return
        }
        viewModel.sheetShown.update { _ -> Sheets.None }
        viewModel.panelShown.update { _ -> Panels.None }
        viewModel.pause()
        // Loading state synchronously, before dispatching: the
        // spinner and the disabled Next/Previous must be up in
        // the same frame as the tap, not when the coroutine runs.
        viewModel.isLoading.update { _ -> true }
        viewModel.updateIsLoadingEpisode(true)
        viewModel.updateIsLoadingHosters(true)
        // Capture this change's generation synchronously, right
        // after resetState's bump and before dispatching: the
        // launch below runs later, and a second change landing
        // in between must not re-tag this load with its
        // generation. autoPlay is the intent the new episode
        // lands with (explicit next/previous and EOF autoplay
        // play; a paused party follow stays paused).
        val episodeGeneration = viewModel.resetState(autoPlay)
        // Availability follows the TARGET episode immediately;
        // loadEpisode re-asserts it from the playlist as well.
        if (targetIndex != -1) {
            viewModel.updateHasPreviousEpisode(targetIndex != 0)
            viewModel.updateHasNextEpisode(targetIndex != playlist.lastIndex)
        }

        lifecycleScope.launch {
            viewModel.cancelHosterVideoLinksJob()

            val pipEpisodeToasts = playerPreferences.pipEpisodeToasts().get()
            val switchMethod = viewModel.loadEpisode(episodeId, episodeGeneration)

            // loadEpisode suspended; a superseded load resuming
            // here must not clear the newer load's loading flag
            // (its QualitySheet spinner would hide early). A
            // null result never suspended, so it still clears.
            if (switchMethod == null || viewModel.isCurrentHosterGeneration(switchMethod.generation)) {
                viewModel.updateIsLoadingHosters(false)
            }

            when (switchMethod) {
                null -> {
                    // Target vanished between the guard and the
                    // load: clear every loading flag so the player
                    // is usable again instead of spinning forever.
                    if (viewModel.isCurrentHosterGeneration(episodeGeneration)) {
                        viewModel.updateIsLoadingEpisode(false)
                        viewModel.isLoading.update { _ -> false }
                        viewModel.showControls()
                    }
                }

                else -> {
                    if (switchMethod.hosterList != null) {
                        when {
                            switchMethod.hosterList.isEmpty() -> {
                                // No servers for the new episode:
                                // report it in place (localized,
                                // loading cleared, controls up)
                                // instead of finishing the whole
                                // player over a next-episode tap.
                                viewModel.onEpisodeLoadFailed(
                                    switchMethod.source.name,
                                    switchMethod.generation,
                                )
                            }

                            else -> {
                                viewModel.loadHosters(
                                    source = switchMethod.source,
                                    hosterList = switchMethod.hosterList,
                                    hosterIndex = -1,
                                    videoIndex = -1,
                                    generation = switchMethod.generation,
                                )
                            }
                        }
                    } else {
                        // Fetch failed (after loadEpisode's retry):
                        // same in-place failure, never a stuck
                        // spinner under the new episode's title.
                        logcat(LogPriority.ERROR) { "Error getting links" }
                        viewModel.onEpisodeLoadFailed(
                            switchMethod.source.name,
                            switchMethod.generation,
                        )
                    }

                    if (isInPictureInPictureMode && pipEpisodeToasts) {
                        launchUI {
                            // launchUI posts asynchronously: an
                            // episode change before it runs makes
                            // this result's title stale, and
                            // toasting it would announce the
                            // wrong episode.
                            if (viewModel.isCurrentHosterGeneration(switchMethod.generation)) {
                                toast(switchMethod.episodeTitle)
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * True when [generation] tags a video from an episode the
     * player has already moved past. -1 is the untagged legacy
     * value and is never stale.
     */
    private fun isStaleVideoGeneration(generation: Int): Boolean =
        generation != -1 && !viewModel.isCurrentHosterGeneration(generation)

    /**
     * Stop [server], the instance one setVideo launch created,
     * and clear the [httpServer] field only when it still
     * references that instance: a newer episode's launch may
     * already have assigned its own server to the field, and
     * stopping or clearing through the field would kill the new
     * episode's server instead of the stale one.
     */
    private fun stopHttpServerIfOwned(server: HttpServer?) {
        if (server == null) return
        if (httpServer === server) {
            httpServer = null
        }
        server.stop()
    }

    fun setVideo(video: Video?, position: Long? = null, generation: Int = -1) {
        // A video handed over just before an episode change must
        // not stop the new episode's HTTP server or start playing
        // over it.
        if (isStaleVideoGeneration(generation)) return
        if (player.isExiting) return
        if (video == null) return
        httpServer?.stop()
        httpServer = null

        setHttpOptions(video)

        val isMidPlaybackStreamSwitch = generation != -1 && loadedEpisodeGeneration == generation
        pendingVideoGeneration = generation
        loadSerial++

        // Load watchdog: a server that never delivers a file
        // (dead host, hard 403, hung connection) otherwise
        // leaves a black screen with a spinner forever — mpv
        // gives no error callback here. 40s without file-loaded
        // for THIS load hands over to the view model's
        // retry-then-next-server recovery, position preserved.
        val watchdogCount = fileLoadedCount
        val watchdogSerial = loadSerial
        val watchdogExempt = video.videoUrl.startsWith("magnet") ||
            video.videoUrl.endsWith("torrent") ||
            video.videoUrl.startsWith("content://") ||
            video.videoUrl.startsWith("file://")
        if (!watchdogExempt) {
            lifecycleScope.launch {
                delay(40_000)
                if (!player.isExiting &&
                    fileLoadedCount == watchdogCount &&
                    loadSerial == watchdogSerial &&
                    pendingVideoGeneration == generation
                ) {
                    handleStreamFailureOnce()
                }
            }
        }

        if (isMidPlaybackStreamSwitch) {
            val exactStartSec = player.timePos?.toFloat()
                ?: viewModel.currentEpisode.value?.let { it.last_second_seen / 1000F }
            exactStartSec?.let {
                MPVLib.command(arrayOf("set", "start", "$it"))
            }
        } else if (viewModel.isLoadingEpisode.value) {
            viewModel.currentEpisode.value?.let { episode ->
                val preservePos = playerPreferences.preserveWatchingPosition().get()
                val resumePosition = VerseSmartResume.computeAnimeResumePositionMs(
                    lastSecondSeenMs = episode.last_second_seen,
                    seen = episode.seen,
                    preserveWatchingPosition = preservePos,
                    explicitPositionMs = position,
                )
                MPVLib.command(arrayOf("set", "start", "${resumePosition / 1000F}"))
            }
        } else {
            player.timePos?.let {
                MPVLib.command(arrayOf("set", "start", "${player.timePos}"))
            }
        }

        val videoOptions = video.mpvArgs.joinToString(",") { (option, value) ->
            "$option=\"$value\""
        }

        if (torrentPreferences.torrServerEnable().get() &&
            (
                video.videoUrl.startsWith(torrentServerApi.hostUrl) ||
                    video.videoUrl.startsWith("magnet") ||
                    video.videoUrl.endsWith("torrent")
                )
        ) {
            launchIO {
                // Guarded: this is a GlobalScope launch, so a torrent
                // server failure (server down, revoked content grant,
                // FGS start denied) would otherwise escape uncaught and
                // kill the playback session instead of surfacing an error.
                try {
                    // An episode change while this launch was
                    // queued makes the torrent load stale; drop it
                    // before starting the server for the old
                    // episode.
                    if (isStaleVideoGeneration(generation)) return@launchIO
                    TorrentServerService.start()
                    torrentLinkHandler(video.videoUrl, video.videoTitle, videoOptions, generation)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logcat(LogPriority.ERROR, e) { "Failed to load torrent video" }
                    // A stale torrent failure (episode changed
                    // mid-load) must not toast over the new
                    // episode or clear its loading state; the new
                    // episode's own load owns both now.
                    if (isStaleVideoGeneration(generation)) return@launchIO
                    viewModel.isLoading.update { _ -> false }
                    launchUI {
                        toast(MR.strings.unknown_error)
                    }
                }
            }
        } else {
            launchIO {
                // Re-check before reading currentSource: pairing
                // this video with a newer episode's source (or
                // starting its HTTP server) is exactly the stale
                // write this gate exists to drop.
                if (isStaleVideoGeneration(generation)) return@launchIO
                val httpSource = viewModel.currentSource.value as? AnimeHttpSource
                var videoUrl: String = video.videoUrl
                // The server instance THIS launch creates, kept
                // in a local so every exit path below stops
                // exactly it: the httpServer field may already
                // point at a newer episode's server, which must
                // keep running (setVideo's entry stop already
                // retired the previous field server before this
                // launch was queued).
                var createdServer: HttpServer? = null
                if (video.usesHttpServer() && httpSource != null) {
                    val port = try {
                        val server = httpSource.createHttpServer()
                        createdServer = server
                        httpServer = server
                        server?.start()
                        server?.listeningPort ?: 0
                    } catch (e: Exception) {
                        logcat(LogPriority.ERROR, e) { "Failed to start http server" }
                        stopHttpServerIfOwned(createdServer)
                        // A stale launch's failure must not toast
                        // over the new episode.
                        if (!isStaleVideoGeneration(generation)) {
                            launchUI {
                                toast(AYMR.strings.http_server_start_failure)
                            }
                        }
                        return@launchIO
                    }

                    val newVideo = video.copyHttpServer(port)
                    videoUrl = newVideo.videoUrl
                    // Server startup suspended; an episode change
                    // during it makes this video stale. Stop the
                    // server this launch started instead of
                    // leaving it running (and field-assigned)
                    // for the old episode.
                    if (isStaleVideoGeneration(generation)) {
                        stopHttpServerIfOwned(createdServer)
                        return@launchIO
                    }
                    viewModel.updateVideo(newVideo, generation)
                }

                // Last gate before playback starts: a stale
                // loadfile would play the old episode's video
                // over the new episode.
                if (isStaleVideoGeneration(generation)) {
                    stopHttpServerIfOwned(createdServer)
                    return@launchIO
                }
                MPVLib.command(
                    arrayOf(
                        "loadfile",
                        parseVideoUrl(videoUrl),
                        "replace",
                        "0",
                        videoOptions,
                    ),
                )
            }
        }
    }

    /**
     * Called from the presenter if the initial load couldn't load the videos of the episode. In
     * this case the activity is closed and a toast is shown to the user.
     */
    private fun setInitialEpisodeError(error: Throwable) {
        when {
            error is PlayerViewModel.ExceptionWithStringResource -> toast(error.stringResource)

            // Never show the raw OkHttp header exception ("Unexpected
            // char 0x627 ... in Referer value") to the user.
            HeaderSanitizer.isHeaderValueError(error) -> toast(AYMR.strings.no_available_videos)

            else -> toast(AYMR.strings.no_available_videos)
        }
        logcat(LogPriority.ERROR, error)
        finish()
    }

    private suspend fun torrentLinkHandler(videoUrl: String, title: String, videoOptions: String, generation: Int) {
        var index = 0

        // check if link is from localSource
        if (videoUrl.startsWith("content://")) {
            // openInputStream returns null (or throws) when the local
            // torrent file was deleted or its grant revoked; the caller
            // turns the throw into a playback error.
            val videoInputStream = applicationContext.contentResolver.openInputStream(videoUrl.toUri())
                ?: throw IOException("Unable to open torrent file")
            val torrent = videoInputStream.use { stream ->
                torrentServerApi.uploadTorrent(stream, title, false)
            }
            val torrentUrl = torrentServerUtils.getTorrentPlayLink(torrent, 0)

            // The upload suspended; an episode change during it
            // makes this loadfile stale.
            if (isStaleVideoGeneration(generation)) return
            MPVLib.command(
                arrayOf(
                    "loadfile",
                    torrentUrl,
                    "replace",
                    "0",
                    videoOptions,
                ),
            )
            return
        }

        // check if link is from magnet, in that check if index is present
        if (videoUrl.startsWith("magnet")) {
            if (videoUrl.contains("index=")) {
                index = try {
                    videoUrl.substringAfter("index=").substringBefore("&").toInt()
                } catch (_: NumberFormatException) {
                    0
                }
            }
        }

        val currentTorrent = torrentServerApi.addTorrent(videoUrl, title, "", "", false)
        val videoTorrentUrl = torrentServerUtils.getTorrentPlayLink(currentTorrent, index)

        // addTorrent suspended; an episode change during it
        // makes this loadfile stale.
        if (isStaleVideoGeneration(generation)) return
        MPVLib.command(
            arrayOf(
                "loadfile",
                videoTorrentUrl,
                "replace",
                "0",
                videoOptions,
            ),
        )
    }

    fun parseVideoUrl(videoUrl: String?): String? {
        return videoUrl?.toUri()?.resolveUri(this)
            ?: videoUrl
    }

    fun setHttpOptions(video: Video) {
        if (viewModel.isEpisodeOnline() != true) return
        val source = viewModel.currentSource.value as? AnimeHttpSource ?: return

        // Merge source + video headers (video wins): extensions often
        // put Referer/User-Agent on the source and only a token header
        // on the video; sending either set alone gets CDN 403s.
        val merged = LinkedHashMap<String, String>()
        source.headers.toMultimap().forEach { (name, values) ->
            values.firstOrNull()?.let { merged[name] = it }
        }
        video.headers?.toMultimap()?.forEach { (name, values) ->
            values.firstOrNull()?.let { merged[name] = it }
        }
        if (merged.keys.none { it.equals("referer", ignoreCase = true) }) {
            merged["Referer"] = source.baseUrl + "/"
        }
        if (merged.keys.none { it.equals("cookie", ignoreCase = true) }) {
            // Cookies earned during extraction (Cloudflare clearance,
            // session) live in the WebView cookie store; mpv never
            // saw them, so header-gated CDNs rejected every stream.
            runCatching {
                android.webkit.CookieManager.getInstance().getCookie(video.videoUrl)
            }.getOrNull()?.takeIf { it.isNotBlank() }?.let { merged["Cookie"] = it }
        }
        val headers = merged

        // Sanitize before handing to mpv: a non-ASCII Referer (Arabic
        // episode slug) must reach the server percent-encoded, and
        // CR/LF/comma must not break mpv's header-fields list syntax.
        val httpHeaderString = HeaderSanitizer.sanitizePairs(headers.entries.map { it.key to it.value })
            .joinToString(",") { (name, value) ->
                name + ": " + value.replace(",", "\\,")
            }

        MPVLib.setOptionString("http-header-fields", httpHeaderString)

        // need to fix the cache
        // MPVLib.setOptionString("cache-on-disk", "yes")
        // val cacheDir = File(applicationContext.filesDir, "media").path
        // MPVLib.setOptionString("cache-dir", cacheDir)
    }

    /**
     * Called from the presenter when a screenshot is ready to be shared. It shows Android's
     * default sharing tool.
     */
    private fun onShareImageResult(uri: Uri, seconds: String) {
        val anime = viewModel.currentAnime.value ?: return
        val episode = viewModel.currentEpisode.value ?: return

        val intent = uri.toShareIntent(
            context = applicationContext,
            message = stringResource(AYMR.strings.share_screenshot_info, anime.title, episode.name, seconds),
        )
        startActivity(Intent.createChooser(intent, stringResource(MR.strings.action_share)))
    }

    /**
     * Called from the presenter when a screenshot is saved or fails. It shows a message
     * or logs the event depending on the [result].
     */
    private fun onSaveImageResult(result: PlayerViewModel.SaveImageResult) {
        when (result) {
            is PlayerViewModel.SaveImageResult.Success -> {
                toast(MR.strings.picture_saved)
            }

            is PlayerViewModel.SaveImageResult.Error -> {
                logcat(LogPriority.ERROR, result.error)
            }
        }
    }

    /**
     * Called from the presenter when a screenshot is set as art or fails.
     * It shows a different message depending on the [result].
     */
    private fun onSetAsArtResult(result: SetAsArt, artType: ArtType) {
        toast(
            when (result) {
                SetAsArt.Success ->
                    when (artType) {
                        ArtType.Cover -> MR.strings.cover_updated
                        ArtType.Background -> AYMR.strings.background_updated
                        ArtType.Thumbnail -> AYMR.strings.thumbnail_updated
                    }

                SetAsArt.AddToLibraryFirst -> MR.strings.notification_first_add_to_library

                SetAsArt.Error -> MR.strings.notification_cover_update_failed
            },
        )
    }

    // TODO: exception java.util.ConcurrentModificationException:
    //  UPDATE: MAY HAVE BEEN FIXED
    // at java.lang.Object java.util.ArrayList$Itr.next() (ArrayList.java:860)
    // at void eu.kanade.tachiyomi.ui.player.PlayerActivity.fileLoaded() (PlayerActivity.kt:1874)
    // at void eu.kanade.tachiyomi.ui.player.PlayerActivity.event(int) (PlayerActivity.kt:1566)
    // at void is.xyz.mpv.MPVLib.event(int) (MPVLib.java:86)
    private fun fileLoaded() {
        if (player.isExiting) return
        fileLoadedCount++
        val generation = pendingVideoGeneration
        if (generation != Int.MIN_VALUE && generation != -1) {
            loadedEpisodeGeneration = generation
        }
        setMpvOptions()
        setMpvMediaTitle()
        setupPlayerOrientation()
        setupChapters()
        setupTracks()
        // Playback starts here, deterministically: loading off,
        // speed restored, autoplay intent applied. Track loading
        // finishing is no longer the only path that unpauses --
        // a dropped track-list event left the next episode
        // titled, paused and spinning.
        viewModel.onPlaybackFileLoaded(generation)

        // aniSkip stuff
        viewModel.waitingSkipIntro = playerPreferences.waitingTimeIntroSkip().get()
        runBlocking {
            if (
                viewModel.introSkipEnabled &&
                playerPreferences.aniSkipEnabled().get() &&
                !(playerPreferences.disableAniSkipOnChapters().get() && viewModel.chapters.value.isNotEmpty())
            ) {
                viewModel.aniSkipResponse(player.duration)?.let {
                    viewModel.updateChapters(
                        ChapterUtils.mergeChapters(
                            currentChapters = viewModel.chapters.value,
                            stamps = it,
                            duration = player.duration,
                        ),
                    )
                    viewModel.setChapter(viewModel.pos.value)
                }
            }
        }
    }

    private fun setMpvOptions() {
        if (player.isExiting) return
        val video = viewModel.currentVideo.value ?: return

        // Only check for `MPV_ARGS_TAG` on downloaded videos
        if (listOf("file", "content", "data").none { video.videoUrl.startsWith(it) }) {
            return
        }

        try {
            val metadata = Json.decodeFromString<Map<String, String>>(
                MPVLib.getPropertyString("metadata"),
            )

            val opts = metadata[Video.MPV_ARGS_TAG]
                ?.split(";")
                ?.map { it.split("=", limit = 2) }
                ?: return

            opts.forEach { (option, value) ->
                MPVLib.setPropertyString(option, value)
            }
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Failed to read video metadata" }
        }
    }

    private fun setupTracks() {
        if (player.isExiting) return
        viewModel.isLoadingTracks.update { _ -> true }

        val audioTracks = viewModel.currentVideo.value?.audioTracks?.takeIf { it.isNotEmpty() }
        val subtitleTracks = viewModel.currentVideo.value?.subtitleTracks?.takeIf { it.isNotEmpty() }

        // If no external audio or subtitle tracks are present, loadTracks() won't be
        // called and we need to call onFinishLoadingTracks() manually
        if (audioTracks == null && subtitleTracks == null) {
            viewModel.onFinishLoadingTracks()
            return
        }

        audioTracks?.forEach { audio ->
            executeMPVCommand(arrayOf("audio-add", audio.url, "auto", audio.lang))
        }
        subtitleTracks?.forEach { sub ->
            executeMPVCommand(arrayOf("sub-add", sub.url, "auto", sub.lang))
        }

        viewModel.isLoadingTracks.update { _ -> false }
        // Read the track list explicitly instead of waiting for
        // a track-list observer event that may already have
        // fired (and been dropped) while tracks were marked
        // loading; later events still refresh the lists.
        viewModel.loadTracks()
    }

    private fun setupChapters() {
        if (player.isExiting) return

        val timestamps = viewModel.currentVideo.value?.timestamps?.takeIf { it.isNotEmpty() }
            ?.map { timestamp ->
                if (timestamp.name.isEmpty() && timestamp.type != ChapterType.Other) {
                    timestamp.copy(
                        name = timestamp.type.getStringRes()?.let(::stringResource) ?: "",
                    )
                } else {
                    timestamp
                }
            }
            ?: return

        viewModel.updateChapters(
            ChapterUtils.mergeChapters(
                currentChapters = viewModel.chapters.value,
                stamps = timestamps,
                duration = player.duration,
            ),
        )
        viewModel.setChapter(viewModel.pos.value)
    }

    private fun setMpvMediaTitle() {
        if (player.isExiting) return
        val anime = viewModel.currentAnime.value ?: return
        val episode = viewModel.currentEpisode.value ?: return

        // Write to mpv table
        MPVLib.setPropertyString("user-data/current-anime/episode-title", episode.name)

        val epNumber = episode.episode_number.let { number ->
            if (ceil(number) == floor(number)) number.toInt() else number
        }.toString().padStart(2, '0')

        val title = stringResource(
            AYMR.strings.mpv_media_title,
            anime.title,
            epNumber,
            episode.name,
        )

        MPVLib.setPropertyString("force-media-title", title)
    }

    /**
     * mpv reported end-file with an error ("loading failed" for a
     * dead/403/unparseable stream URL). Record the attempt naming
     * source + hoster + host (the user tapped the episode and
     * cannot know these), then run the view model's cross-server
     * fallback immediately. Normal end reasons (eof/stop/quit/
     * redirect, null) are not failures: eof-reached handles them.
     */
    internal fun onEndFileError(err: String?, httpError: String?) {
        if (player.isExiting) return
        val reason = err?.trim()?.lowercase()
        if (reason.isNullOrEmpty() || reason in setOf("eof", "stop", "quit", "redirect")) return
        // Finished (or nearly): a late error after the credits is
        // not a playback failure to recover from.
        val durationSec = viewModel.duration.value
        val posSec = viewModel.pos.value
        if (durationSec > 60f && posSec >= durationSec * 0.92f) return
        if (handledFailureSerial == loadSerial) return

        val source = viewModel.currentSource.value
        val (hosterIndex, videoIndex) = viewModel.selectedHosterVideoIndex.value
        val hoster = viewModel.hosterState.value.getOrNull(hosterIndex) as? HosterState.Ready
        val video = hoster?.videoList?.getOrNull(videoIndex) ?: viewModel.currentVideo.value
        val httpCode = httpError?.let { Regex("HTTP error (\\d+)").find(it)?.groupValues?.get(1) }
        CrashReporter.recordPlaybackFailure(
            applicationContext,
            listOf(
                "anime: ${viewModel.currentAnime.value?.title ?: "?"}",
                "episode: ${viewModel.currentEpisode.value?.name ?: "?"}",
                "source: ${source?.name ?: "?"} (id=${source?.id ?: "?"})",
                "hoster: ${hoster?.name ?: "?"}",
                "video: ${video?.videoTitle?.ifBlank { "?" } ?: "?"}",
                "host: ${video?.videoUrl?.let { runCatching { java.net.URI(it).host }.getOrNull() } ?: "?"}",
                "error: $err" + (httpCode?.let { " (HTTP $it)" } ?: ""),
                "positionSec: ${posSec.toInt()} durationSec: ${durationSec.toInt()}",
            ),
        )
        handleStreamFailureOnce()
    }

    private fun endFile(eofReached: Boolean) {
        if (!eofReached) return
        val durationSec = viewModel.duration.value
        val posSec = viewModel.pos.value
        // EOF well before the real end means the stream died
        // (expired link, server cut): recover on this episode
        // instead of autoplay-skipping to the next one or
        // sitting on a black frame. Short clips keep the old
        // behaviour; their duration is too small to judge.
        if (durationSec > 60f && posSec < durationSec * 0.92f) {
            handleStreamFailureOnce()
            return
        }
        if (!viewModel.hasNextEpisode.value) {
            // Last episode finished: clear localized message +
            // controls, Next stays disabled. Shown whether or
            // not autoplay is on -- the user is at the end.
            viewModel.onEpisodesFinished()
        } else if (playerPreferences.autoplayEnabled().get()) {
            viewModel.changeEpisode(previous = false, autoPlay = true)
        } else {
            viewModel.showControls()
        }
    }
}
