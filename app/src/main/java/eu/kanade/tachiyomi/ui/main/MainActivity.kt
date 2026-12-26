package eu.kanade.tachiyomi.ui.main

import android.animation.ValueAnimator
import android.app.Activity
import android.app.Application
import android.app.SearchManager
import android.app.assist.AssistContent
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.core.animation.doOnEnd
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.core.splashscreen.SplashScreen
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.util.Consumer
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import androidx.interpolator.view.animation.LinearOutSlowInInterpolator
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.Navigator
import cafe.adriel.voyager.navigator.NavigatorDisposeBehavior
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.domain.base.BasePreferences
import eu.kanade.domain.source.anime.interactor.GetAnimeIncognitoState
import eu.kanade.domain.source.manga.interactor.GetMangaIncognitoState
import eu.kanade.presentation.components.AppStateBanners
import eu.kanade.presentation.components.DownloadedOnlyBannerBackgroundColor
import eu.kanade.presentation.components.IncognitoModeBannerBackgroundColor
import eu.kanade.presentation.components.IndexingBannerBackgroundColor
import eu.kanade.presentation.more.settings.screen.browse.AnimeExtensionStoresScreen
import eu.kanade.presentation.more.settings.screen.browse.MangaExtensionStoresScreen
import eu.kanade.presentation.theme.verseGoldTextColor
import eu.kanade.presentation.util.AssistContentScreen
import eu.kanade.presentation.util.DefaultNavigatorScreenTransition
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.animesource.model.Hoster
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.core.common.Constants
import eu.kanade.tachiyomi.data.backend.VerseAuthManager
import eu.kanade.tachiyomi.data.backend.VerseAuthState
import eu.kanade.tachiyomi.data.backend.VerseUpdateChecker
import eu.kanade.tachiyomi.data.backend.VerseUpdateState
import eu.kanade.tachiyomi.data.cache.ChapterCache
import eu.kanade.tachiyomi.data.calendar.CalendarPreferences
import eu.kanade.tachiyomi.data.calendar.ReleaseNotifier
import eu.kanade.tachiyomi.data.calendar.ReleaseReminderWorker
import eu.kanade.tachiyomi.data.download.anime.AnimeDownloadCache
import eu.kanade.tachiyomi.data.download.manga.MangaDownloadCache
import eu.kanade.tachiyomi.data.notification.NotificationReceiver
import eu.kanade.tachiyomi.data.notification.weekly.WeeklyReportWorker
import eu.kanade.tachiyomi.data.player.service.HttpServerService
import eu.kanade.tachiyomi.data.updater.AppUpdateChecker
import eu.kanade.tachiyomi.data.updater.AppUpdateDownloadJob
import eu.kanade.tachiyomi.data.updater.DownloadedAppUpdate
import eu.kanade.tachiyomi.data.updater.OFFICIAL_UPDATE_URL
import eu.kanade.tachiyomi.extension.anime.api.AnimeExtensionApi
import eu.kanade.tachiyomi.extension.manga.api.MangaExtensionApi
import eu.kanade.tachiyomi.security.AppSignatureGuard
import eu.kanade.tachiyomi.security.VerseUpdateIntegrity
import eu.kanade.tachiyomi.ui.base.activity.BaseActivity
import eu.kanade.tachiyomi.ui.browse.anime.source.browse.BrowseAnimeSourceScreen
import eu.kanade.tachiyomi.ui.browse.manga.source.browse.BrowseMangaSourceScreen
import eu.kanade.tachiyomi.ui.browse.unified.UnifiedSearchScreen
import eu.kanade.tachiyomi.ui.deeplink.DeepLinkScreenType
import eu.kanade.tachiyomi.ui.deeplink.anime.DeepLinkAnimeScreen
import eu.kanade.tachiyomi.ui.deeplink.manga.DeepLinkMangaScreen
import eu.kanade.tachiyomi.ui.entries.anime.AnimeScreen
import eu.kanade.tachiyomi.ui.entries.manga.MangaScreen
import eu.kanade.tachiyomi.ui.firstrun.LanguagePickerScreen
import eu.kanade.tachiyomi.ui.firstrun.VerseOnboardingLogic
import eu.kanade.tachiyomi.ui.firstrun.VerseTourController
import eu.kanade.tachiyomi.ui.firstrun.VerseTourOverlay
import eu.kanade.tachiyomi.ui.home.HomeScreen
import eu.kanade.tachiyomi.ui.home.VerseDestinations
import eu.kanade.tachiyomi.ui.more.NewUpdateScreen
import eu.kanade.tachiyomi.ui.more.VerseRestoreScreen
import eu.kanade.tachiyomi.ui.party.PartyManager
import eu.kanade.tachiyomi.ui.party.PartyNotice
import eu.kanade.tachiyomi.ui.party.PartyScreen
import eu.kanade.tachiyomi.ui.player.ExternalIntents
import eu.kanade.tachiyomi.ui.player.PlayerActivity
import eu.kanade.tachiyomi.ui.stats.verse.WeeklyReportScreen
import eu.kanade.tachiyomi.ui.system.SystemQuestHost
import eu.kanade.tachiyomi.ui.updates.UpdatesTab
import eu.kanade.tachiyomi.util.system.copyToClipboard
import eu.kanade.tachiyomi.util.system.dpToPx
import eu.kanade.tachiyomi.util.system.isNavigationBarNeedsScrim
import eu.kanade.tachiyomi.util.system.openInBrowser
import eu.kanade.tachiyomi.util.system.toast
import eu.kanade.tachiyomi.util.system.updaterEnabled
import eu.kanade.tachiyomi.util.view.setComposeContent
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import logcat.LogPriority
import mihon.core.migration.Migrator
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.lang.withUIContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.data.Database
import tachiyomi.domain.backend.model.VerseUpdateLogic
import tachiyomi.domain.entries.anime.interactor.GetAnime
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.release.interactor.GetApplicationRelease
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_install
import tachiyomi.i18n.action_not_now
import tachiyomi.i18n.action_ok
import tachiyomi.i18n.action_retry
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.i18n.aniyomi.http_server_start_failure
import tachiyomi.i18n.unknown_error
import tachiyomi.i18n.update_check_notification_download_complete
import tachiyomi.i18n.verse_copied
import tachiyomi.i18n.verse_local_import_failed
import tachiyomi.i18n.verse_local_imported
import tachiyomi.i18n.verse_local_importing
import tachiyomi.i18n.verse_party_adult_blocked
import tachiyomi.i18n.verse_party_notice_ended
import tachiyomi.i18n.verse_party_notice_expired
import tachiyomi.i18n.verse_party_notice_host_left
import tachiyomi.i18n.verse_party_notice_kicked
import tachiyomi.i18n.verse_storage_full_body
import tachiyomi.i18n.verse_storage_full_open_settings
import tachiyomi.i18n.verse_storage_full_title
import tachiyomi.i18n.verse_tamper_get_official
import tachiyomi.i18n.verse_tamper_message
import tachiyomi.i18n.verse_tamper_title
import tachiyomi.i18n.verse_update_available_message
import tachiyomi.i18n.verse_update_available_title
import tachiyomi.i18n.verse_update_blocked_tamper
import tachiyomi.i18n.verse_update_check_code
import tachiyomi.i18n.verse_update_copy_code
import tachiyomi.i18n.verse_update_later
import tachiyomi.i18n.verse_update_now
import tachiyomi.i18n.verse_update_required_message
import tachiyomi.i18n.verse_update_required_title
import tachiyomi.i18n.verse_update_verify_failed_message
import tachiyomi.i18n.verse_update_verify_failed_title
import tachiyomi.mi.data.AnimeDatabase
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.TextButton
import tachiyomi.presentation.core.util.collectAsState
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import uy.kohesive.injekt.injectLazy
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

class MainActivity : BaseActivity() {

    private val libraryPreferences: LibraryPreferences by injectLazy()
    private val preferences: BasePreferences by injectLazy()

    private val animeDownloadCache: AnimeDownloadCache by injectLazy()
    private val downloadCache: MangaDownloadCache by injectLazy()
    private val chapterCache: ChapterCache by injectLazy()

    private val getAnimeIncognitoState: GetAnimeIncognitoState by injectLazy()
    private val getMangaIncognitoState: GetMangaIncognitoState by injectLazy()

    // To be checked by splash screen. If true then splash screen will be removed.
    var ready = false

    private var navigator: Navigator? = null

    /**
     * Weekly-report deep link that arrived before the navigator
     * had any screens (cold start race). Consumed once the
     * Navigator composes; never persisted.
     */
    private var pendingWeeklyReport: Pair<String, Boolean>? = null

    init {
        registerSecureActivity(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val isLaunch = savedInstanceState == null

        // Prevent splash screen showing up on configuration changes
        val splashScreen = if (isLaunch) installSplashScreen() else null

        super.onCreate(savedInstanceState)

        Migrator.awaitAndRelease()

        // Do not let the launcher create a new activity http://stackoverflow.com/questions/16283079
        if (!isTaskRoot) {
            finish()
            return
        }

        // Force both databases open here, at a guarded boundary: a
        // disk-full failure during a pending SQLDelight schema
        // migration would otherwise throw during first composition
        // and crash-loop every launch with no reachable recovery UI.
        if (isDatabaseUnavailableDueToStorage()) {
            ready = true
            setComposeContent {
                StorageFullScreen(onRetry = { recreate() })
            }
            return
        }

        setComposeContent {
            val context = LocalContext.current

            var incognito by remember { mutableStateOf(getMangaIncognitoState.await(null)) }
            var incognitoAnime by remember { mutableStateOf(getAnimeIncognitoState.await(null)) }
            val downloadOnly by preferences.downloadedOnly().collectAsState()
            val indexing by downloadCache.isInitializing.collectAsState()
            val indexingAnime by animeDownloadCache.isInitializing.collectAsState()

            val isSystemInDarkTheme = isSystemInDarkTheme()
            val statusBarBackgroundColor = when {
                indexing || indexingAnime -> IndexingBannerBackgroundColor
                downloadOnly -> DownloadedOnlyBannerBackgroundColor
                incognito || incognitoAnime -> IncognitoModeBannerBackgroundColor
                else -> MaterialTheme.colorScheme.surface
            }
            LaunchedEffect(isSystemInDarkTheme, statusBarBackgroundColor) {
                // Draw edge-to-edge and set system bars color to transparent
                val lightStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.BLACK)
                val darkStyle = SystemBarStyle.dark(Color.TRANSPARENT)
                enableEdgeToEdge(
                    statusBarStyle = if (statusBarBackgroundColor.luminance() > 0.5) lightStyle else darkStyle,
                    navigationBarStyle = if (isSystemInDarkTheme) darkStyle else lightStyle,
                )
            }

            // Update prompts and the changelog wait until the first-run
            // language picker and tour are both done, so nothing stacks
            // over them.
            var firstRunDone by remember {
                mutableStateOf(
                    preferences.firstRunV2LanguageDone().get() &&
                        preferences.firstRunV2TourDone().get() &&
                        preferences.onboardingVersion().get() >=
                        VerseOnboardingLogic.CURRENT_VERSION,
                )
            }

            Navigator(
                screen = HomeScreen,
                disposeBehavior = NavigatorDisposeBehavior(
                    disposeNestedNavigators = false,
                    disposeSteps = true,
                ),
            ) { navigator ->

                LaunchedEffect(navigator) {
                    this@MainActivity.navigator = navigator

                    if (isLaunch) {
                        // Set start screen
                        handleIntentAction(intent, navigator)

                        // Reset Incognito Mode on relaunch
                        preferences.incognitoMode().set(false)
                    }
                    pendingWeeklyReport?.let { (weekKey, share) ->
                        pendingWeeklyReport = null
                        navigator.push(WeeklyReportScreen(weekKey, share))
                    }
                }
                LaunchedEffect(navigator.lastItem) {
                    (navigator.lastItem as? BrowseMangaSourceScreen)?.sourceId
                        .let(getMangaIncognitoState::subscribe)
                        .collectLatest { incognito = it }
                }

                LaunchedEffect(navigator.lastItem) {
                    (navigator.lastItem as? BrowseAnimeSourceScreen)?.sourceId
                        .let(getAnimeIncognitoState::subscribe)
                        .collectLatest { incognitoAnime = it }
                }

                val scaffoldInsets = WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal)
                Scaffold(
                    topBar = {
                        AppStateBanners(
                            downloadedOnlyMode = downloadOnly,
                            incognitoMode = incognito || incognitoAnime,
                            indexing = indexing || indexingAnime,
                            modifier = Modifier.windowInsetsPadding(scaffoldInsets),
                        )
                    },
                    contentWindowInsets = scaffoldInsets,
                ) { contentPadding ->
                    // Consume insets already used by app state banners
                    Box {
                        // Shows current screen
                        DefaultNavigatorScreenTransition(
                            navigator = navigator,
                            modifier = Modifier
                                .padding(contentPadding)
                                .consumeWindowInsets(contentPadding),
                        )
                        // Draw navigation bar scrim when needed
                        if (remember { isNavigationBarNeedsScrim() }) {
                            Spacer(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .windowInsetsBottomHeight(WindowInsets.navigationBars)
                                    .alpha(0.8f)
                                    .background(MaterialTheme.colorScheme.surfaceContainer),
                            )
                        }
                    }
                }

                // Pop source-related screens when incognito mode is turned off
                LaunchedEffect(Unit) {
                    preferences.incognitoMode().changes()
                        .drop(1)
                        .filter { !it }
                        .onEach {
                            val currentScreen = navigator.lastItem
                            if ((
                                    currentScreen is BrowseMangaSourceScreen ||
                                        (currentScreen is MangaScreen && currentScreen.fromSource)
                                    ) ||
                                (
                                    currentScreen is BrowseAnimeSourceScreen ||
                                        (currentScreen is AnimeScreen && currentScreen.fromSource)
                                    )
                            ) {
                                navigator.popUntilRoot()
                            }
                        }
                        .launchIn(this)
                }

                HandleOnNewIntent(context = context, navigator = navigator)

                // Party invite deep link: the code is persisted
                // by PartyManager and consumed only once
                // onboarding is done and the user is signed in,
                // so a cold-start / logged-out invite is never
                // lost or stacked over the tour.
                val partyManager = remember { Injekt.get<PartyManager>() }
                val verseAuthManager = remember { Injekt.get<VerseAuthManager>() }
                val pendingPartyCode by partyManager.pendingJoinCode.collectAsState()
                val pendingPartyLobby by partyManager.pendingLobbyOpen.collectAsState()
                LaunchedEffect(pendingPartyLobby, firstRunDone) {
                    if (pendingPartyLobby && firstRunDone &&
                        partyManager.consumePendingLobbyOpen()
                    ) {
                        navigator.push(PartyScreen())
                    }
                }
                val verseAuthState by verseAuthManager.state.collectAsState()
                LaunchedEffect(pendingPartyCode, firstRunDone, verseAuthState) {
                    if (pendingPartyCode != null && firstRunDone &&
                        verseAuthState is VerseAuthState.SignedIn
                    ) {
                        val code = partyManager.consumePendingJoinCode()
                        if (code != null) {
                            navigator.push(PartyScreen(code))
                        }
                    }
                }
                // Terminal party notices toast once here, covering
                // lobby/detail/More. Lifecycle-gated so reader/
                // player (their own collectors) never double-toast
                // while MainActivity is stopped behind them.
                val partyLifecycleOwner = LocalLifecycleOwner.current
                LaunchedEffect(partyLifecycleOwner) {
                    partyLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                        partyManager.notices.collect { event ->
                            when (event.notice) {
                                PartyNotice.KICKED ->
                                    context.toast(MR.strings.verse_party_notice_kicked)

                                PartyNotice.ENDED ->
                                    context.toast(MR.strings.verse_party_notice_ended)

                                PartyNotice.EXPIRED ->
                                    context.toast(MR.strings.verse_party_notice_expired)

                                PartyNotice.HOST_LEFT -> context.toast(
                                    MR.strings.verse_party_notice_host_left,
                                )

                                PartyNotice.ADULT_BLOCKED -> context.toast(
                                    MR.strings.verse_party_adult_blocked,
                                )

                                else -> Unit
                            }
                        }
                    }
                }

                // Mutual exclusion for the update prompts: a downloaded
                // update's Install dialog supersedes the soft browser
                // prompt, and the two never compose together.
                var softPromptVisible by remember { mutableStateOf(false) }
                var downloadedUpdateReady by remember { mutableStateOf(false) }

                // Update prompts also wait out a Settings replay
                // of the tour, not just first run: nothing stacks
                // over the tour dialog.
                val promptsAllowed = firstRunDone && !VerseTourController.active
                CheckForUpdates(firstRunDone = promptsAllowed)
                CheckVerseForceUpdate(
                    firstRunDone = promptsAllowed,
                    downloadedUpdateReady = downloadedUpdateReady,
                    onSoftPromptVisibleChange = { softPromptVisible = it },
                )
                CheckDownloadedUpdate(
                    firstRunDone = promptsAllowed,
                    softPromptVisible = softPromptVisible,
                    onDownloadedUpdateReadyChange = { downloadedUpdateReady = it },
                )
                ShowFirstRun()
                // System quest: anywhere in the app, animated red
                // glowing edges, claim/postpone with next time.
                // Paused while the guided tour owns the screen, so a
                // quest popup never stacks under the tour scrim.
                // Outside the reader/player, "Later" opens the
                // System dashboard pushed on this navigator, so Back
                // returns to the exact screen the user was on.
                if (!VerseTourController.active) {
                    SystemQuestHost(
                        onLater = { VerseDestinations.openSystem(navigator) },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                VerseTourOverlay(
                    navigator = navigator,
                    onFinished = {
                        preferences.firstRunV2TourDone().set(true)
                        preferences.onboardingVersion()
                            .set(VerseOnboardingLogic.CURRENT_VERSION)
                        firstRunDone = preferences.firstRunV2LanguageDone().get()
                    },
                )
            }

            // Declared last so the tamper warning draws over any other
            // launch dialog instead of hiding behind it.
            CheckAppSignature()
        }

        val startTime = System.currentTimeMillis()
        splashScreen?.setKeepOnScreenCondition {
            // No artificial minimum: the splash leaves as soon as
            // the first frame is ready (handleIntentAction sets
            // ready on every path); the cap only guards a path
            // that never signals readiness.
            val elapsed = System.currentTimeMillis() - startTime
            !ready && elapsed <= SPLASH_MAX_DURATION
        }
        setSplashScreenExitAnimation(splashScreen)

        if (isLaunch && libraryPreferences.autoClearItemCache().get()) {
            lifecycleScope.launchIO {
                chapterCache.clear()
            }
        }

        externalPlayerResult = registerForActivityResult(
            ActivityResultContracts.StartActivityForResult(),
        ) { result: ActivityResult ->
            if (result.resultCode == Activity.RESULT_OK) {
                val animeId = savedInstanceState?.getLong(SAVED_STATE_ANIME_KEY)
                val episodeId = savedInstanceState?.getLong(SAVED_STATE_EPISODE_KEY)

                if (animeId != null && episodeId != null) {
                    runBlocking {
                        ExternalIntents.externalIntents.initAnime(animeId, episodeId)
                    }
                }

                ExternalIntents.externalIntents.onActivityResult(result.data)
            }
        }
    }

    override fun onProvideAssistContent(outContent: AssistContent) {
        super.onProvideAssistContent(outContent)
        when (val screen = navigator?.lastItem) {
            is AssistContentScreen -> {
                screen.onProvideAssistUrl()?.let { outContent.webUri = it.toUri() }
            }
        }
    }

    @Composable
    private fun HandleOnNewIntent(context: Context, navigator: Navigator) {
        LaunchedEffect(Unit) {
            callbackFlow {
                val componentActivity = context as ComponentActivity
                val consumer = Consumer<Intent> { trySend(it) }
                componentActivity.addOnNewIntentListener(consumer)
                awaitClose { componentActivity.removeOnNewIntentListener(consumer) }
            }
                .collectLatest { handleIntentAction(it, navigator) }
        }
    }

    @Composable
    private fun CheckForUpdates(firstRunDone: Boolean) {
        val context = LocalContext.current
        val navigator = LocalNavigator.currentOrThrow
        // Session static so rotation does not push the update screen
        // again, but every new app entry does until the user updates:
        // tapping "Later" on the update screen defers to next entry.
        var entryCount by remember { mutableIntStateOf(0) }
        DisposableEffect(Unit) {
            var firstStart = true
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_START) {
                    if (firstStart) {
                        firstStart = false
                    } else {
                        updateScreenShownThisEntry = false
                        entryCount++
                    }
                }
            }
            val lifecycle = ProcessLifecycleOwner.get().lifecycle
            lifecycle.addObserver(observer)
            onDispose { lifecycle.removeObserver(observer) }
        }

        // App updates wait until first-run is over.
        LaunchedEffect(firstRunDone, entryCount) {
            if (!firstRunDone || updateScreenShownThisEntry) return@LaunchedEffect
            // Let Home's first catalog load win the network and
            // main thread; the prompt loses nothing by arriving
            // a couple of seconds after the first frame.
            delay(UPDATE_CHECK_DELAY_MS)
            if (updaterEnabled) {
                try {
                    // A downloaded update is offered for install by
                    // CheckDownloadedUpdate; re-offering the download
                    // here would loop download -> silence when the
                    // install notification cannot be delivered.
                    val downloaded = withIOContext {
                        AppUpdateDownloadJob.downloadedUpdate(context)
                    }
                    if (downloaded != null) return@LaunchedEffect
                    val result = AppUpdateChecker().checkForUpdate(context)
                    if (result is GetApplicationRelease.Result.NewUpdate) {
                        updateScreenShownThisEntry = true
                        val updateScreen = NewUpdateScreen(
                            versionName = result.release.version,
                            changelogInfo = result.release.info,
                            releaseLink = result.release.releaseLink,
                            downloadLink = result.release.downloadLink,
                        )
                        navigator.push(updateScreen)
                    }
                } catch (e: Exception) {
                    logcat(LogPriority.ERROR, e)
                }
            }
        }

        // Extensions updates
        LaunchedEffect(Unit) {
            try {
                AnimeExtensionApi().checkForUpdates(context)
                MangaExtensionApi().checkForUpdates(context)
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e)
            }
        }
    }

    /**
     * Signing-certificate self-check surface: when this copy of Verse
     * was re-signed by someone else, warn plainly and point at the
     * official download page. The update path is refused separately
     * (see [AppSignatureGuard]); the app itself stays usable. Silent
     * on genuine builds and whenever the check cannot conclude.
     */
    @Composable
    private fun CheckAppSignature() {
        val context = LocalContext.current
        var tampered by remember { mutableStateOf(false) }
        // Saveable so rotating after a dismissal does not resurrect
        // the warning; it returns on the next launch instead.
        var dismissed by rememberSaveable { mutableStateOf(false) }

        LaunchedEffect(Unit) {
            tampered = withIOContext { AppSignatureGuard.isTampered(context) }
        }

        if (tampered && !dismissed) {
            AlertDialog(
                onDismissRequest = { dismissed = true },
                title = {
                    Text(text = stringResource(MR.strings.verse_tamper_title))
                },
                text = {
                    Text(text = stringResource(MR.strings.verse_tamper_message))
                },
                dismissButton = {
                    TextButton(
                        colors = ButtonDefaults.textButtonColors(contentColor = verseGoldTextColor()),
                        onClick = { dismissed = true },
                    ) {
                        Text(text = stringResource(MR.strings.action_ok))
                    }
                },
                confirmButton = {
                    TextButton(
                        colors = ButtonDefaults.textButtonColors(contentColor = verseGoldTextColor()),
                        onClick = { context.openInBrowser(OFFICIAL_DOWNLOAD_URL) },
                    ) {
                        Text(text = stringResource(MR.strings.verse_tamper_get_official))
                    }
                },
            )
        }
    }

    /**
     * The update safety code (the SHA-256 the backend published for the
     * update APK) inside an update dialog: shortened for display, with
     * the full value one tap away on the clipboard. Renders nothing
     * when the backend has published no usable code.
     */
    @Composable
    private fun UpdateCheckCode(apkSha256: String) {
        if (!VerseUpdateIntegrity.isVerifiable(apkSha256)) return
        val context = LocalContext.current
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = stringResource(
                MR.strings.verse_update_check_code,
                VerseUpdateIntegrity.shortenedSha256(apkSha256),
            ),
        )
        TextButton(
            colors = ButtonDefaults.textButtonColors(contentColor = verseGoldTextColor()),
            onClick = {
                context.copyToClipboard(
                    "Verse update safety code",
                    VerseUpdateIntegrity.normalizeSha256(apkSha256),
                )
                context.toast(MR.strings.verse_copied)
            },
        ) {
            Text(text = stringResource(MR.strings.verse_update_copy_code))
        }
    }

    /**
     * Verse force-update gate: polls the backend remote config (at most
     * once a day) and either blocks builds below the minimum supported
     * version or softly prompts when a newer build exists. Silent when
     * the backend is unconfigured or unreachable.
     */
    @Composable
    private fun CheckVerseForceUpdate(
        firstRunDone: Boolean,
        downloadedUpdateReady: Boolean,
        onSoftPromptVisibleChange: (Boolean) -> Unit,
    ) {
        val context = LocalContext.current
        val navigator = LocalNavigator.currentOrThrow
        var updateState by remember { mutableStateOf<VerseUpdateState?>(null) }
        // Session-only dismissal held in a static: survives rotation,
        // dies with the process. "Later" hides the prompt for this
        // entry only; it returns on every app entry until updated.
        var softDismissed by remember { mutableStateOf(updatePromptDismissedThisEntry) }
        // Process lifecycle, not activity: returning from the reader or
        // player (separate activities) is not a new app entry.
        val processLifecycle = ProcessLifecycleOwner.get().lifecycle
        val scope = rememberCoroutineScope()

        LaunchedEffect(Unit) {
            try {
                delay(UPDATE_CHECK_DELAY_MS)
                updateState = Injekt.get<VerseUpdateChecker>().checkOnLaunch()
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e)
            }
        }

        // Re-entering the app (returning to the foreground after it was
        // backgrounded) shows the prompt again if an update is pending,
        // even when the process/activity was never recreated.
        DisposableEffect(processLifecycle) {
            var firstStart = true
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_START) {
                    if (firstStart) {
                        firstStart = false
                    } else {
                        updatePromptDismissedThisEntry = false
                        softDismissed = false
                        scope.launch {
                            try {
                                updateState = Injekt.get<VerseUpdateChecker>().checkOnLaunch()
                            } catch (e: Exception) {
                                logcat(LogPriority.ERROR, e)
                            }
                        }
                    }
                }
            }
            processLifecycle.addObserver(observer)
            onDispose { processLifecycle.removeObserver(observer) }
        }

        val state = updateState
        val remoteConfig = state?.config

        // The soft prompt waits until first-run is over, yields to
        // the update screen, and yields to a downloaded update
        // (Install supersedes the browser prompt), so two update
        // prompts for the same event never stack. The blocking gate
        // below is unaffected: it stays composed under the Install
        // dialog and is revealed by "Not now". Visibility is
        // reported on every path so the Install dialog's guard can
        // never be left stale.
        val softPromptVisible = state?.decision == VerseUpdateLogic.Decision.SOFT_PROMPT &&
            !softDismissed &&
            firstRunDone &&
            navigator.lastItem !is NewUpdateScreen &&
            !downloadedUpdateReady
        SideEffect { onSoftPromptVisibleChange(softPromptVisible) }

        if (state == null || remoteConfig == null) return
        val serverMessage = remoteConfig.updateMessage.takeIf { it.isNotBlank() }

        // Both dialogs route to the two-tab update screen (in-app
        // download / official website) instead of starting a bare
        // download: the screen carries the install-permission and
        // safety explanation, and a second tap can no longer restart
        // an in-flight download (the old blocked dialog stayed up
        // with a live button that re-enqueued REPLACE work per tap).
        // With no published download URL the only honest path is the
        // official site.
        val openUpdateScreen = {
            if (remoteConfig.downloadUrl.isBlank()) {
                context.openInBrowser(OFFICIAL_UPDATE_URL)
            } else {
                navigator.push(
                    NewUpdateScreen(
                        versionName = remoteConfig.latestVersionCode.toString(),
                        changelogInfo = serverMessage.orEmpty(),
                        releaseLink = OFFICIAL_UPDATE_URL,
                        downloadLink = remoteConfig.downloadUrl,
                    ),
                )
            }
        }

        when (state.decision) {
            VerseUpdateLogic.Decision.BLOCKED -> {
                // Yield while the update screen is on top; backing out
                // of it reveals the gate again.
                if (navigator.lastItem is NewUpdateScreen) return
                AlertDialog(
                    onDismissRequest = {},
                    properties = DialogProperties(
                        dismissOnBackPress = false,
                        dismissOnClickOutside = false,
                    ),
                    title = {
                        Text(text = stringResource(MR.strings.verse_update_required_title))
                    },
                    text = {
                        Column {
                            Text(
                                text = serverMessage
                                    ?: stringResource(MR.strings.verse_update_required_message),
                            )
                            UpdateCheckCode(remoteConfig.apkSha256)
                        }
                    },
                    confirmButton = {
                        TextButton(
                            colors = ButtonDefaults.textButtonColors(contentColor = verseGoldTextColor()),
                            onClick = openUpdateScreen,
                        ) {
                            Text(text = stringResource(MR.strings.verse_update_now))
                        }
                    },
                )
            }

            VerseUpdateLogic.Decision.SOFT_PROMPT -> {
                if (softPromptVisible) {
                    // Any dismissal (Later, Back, tap outside) hides the
                    // prompt for this entry only; it returns on the next
                    // app entry until the user updates.
                    val dismissSoftPrompt = {
                        updatePromptDismissedThisEntry = true
                        softDismissed = true
                    }
                    AlertDialog(
                        onDismissRequest = dismissSoftPrompt,
                        title = {
                            Text(text = stringResource(MR.strings.verse_update_available_title))
                        },
                        text = {
                            Column {
                                Text(
                                    text = serverMessage
                                        ?: stringResource(MR.strings.verse_update_available_message),
                                )
                                UpdateCheckCode(remoteConfig.apkSha256)
                            }
                        },
                        dismissButton = {
                            TextButton(
                                colors = ButtonDefaults.textButtonColors(contentColor = verseGoldTextColor()),
                                onClick = dismissSoftPrompt,
                            ) {
                                Text(text = stringResource(MR.strings.verse_update_later))
                            }
                        },
                        confirmButton = {
                            TextButton(
                                colors = ButtonDefaults.textButtonColors(contentColor = verseGoldTextColor()),
                                onClick = {
                                    updatePromptDismissedThisEntry = true
                                    softDismissed = true
                                    openUpdateScreen()
                                },
                            ) {
                                Text(text = stringResource(MR.strings.verse_update_now))
                            }
                        },
                    )
                }
            }

            VerseUpdateLogic.Decision.NONE -> Unit
        }
    }

    /**
     * In-app install surface for a downloaded update, so installing
     * never depends solely on the install notification being
     * delivered (it is silently dropped without the notification
     * permission on Android 13+). Appears on launch and as soon as a
     * download finishes; dismissing it leaves the install entry in
     * Settings > About.
     */
    @Composable
    private fun CheckDownloadedUpdate(
        firstRunDone: Boolean,
        softPromptVisible: Boolean,
        onDownloadedUpdateReadyChange: (Boolean) -> Unit,
    ) {
        val context = LocalContext.current
        val navigator = LocalNavigator.currentOrThrow
        val scope = rememberCoroutineScope()
        var downloadedUpdate by remember { mutableStateOf<DownloadedAppUpdate?>(null) }
        // Saveable so rotation does not resurrect a dismissed prompt.
        // The dismissal is keyed to the downloaded version code (-1
        // means nothing dismissed yet), so a newer download in the
        // same session prompts again instead of staying silenced by
        // an earlier "Not now".
        var dismissedVersionCode by rememberSaveable { mutableStateOf(-1L) }
        var verifyFailed by rememberSaveable { mutableStateOf(false) }
        var expectedSha256 by remember { mutableStateOf("") }

        LaunchedEffect(firstRunDone) {
            if (!firstRunDone) return@LaunchedEffect
            AppUpdateDownloadJob.observeDownloadedUpdate(context)
                .collectLatest { downloadedUpdate = it }
        }

        LaunchedEffect(Unit) {
            expectedSha256 = withIOContext {
                runCatching { Injekt.get<VerseUpdateChecker>().expectedApkSha256() }
                    .getOrDefault("")
            }
        }

        // Readiness is reported before any early return: the soft
        // prompt must yield as soon as a download is ready (and stay
        // yielded while the verification-failed refusal below is
        // shown), even though the Install dialog itself waits for
        // the soft prompt to clear further down.
        SideEffect {
            onDownloadedUpdateReadyChange(downloadedUpdate != null || verifyFailed)
        }

        // Shown even after the failed file's deletion clears the
        // install prompt below, so the refusal is never silent.
        if (verifyFailed) {
            AlertDialog(
                onDismissRequest = { verifyFailed = false },
                title = {
                    Text(text = stringResource(MR.strings.verse_update_verify_failed_title))
                },
                text = {
                    Text(text = stringResource(MR.strings.verse_update_verify_failed_message))
                },
                confirmButton = {
                    TextButton(
                        colors = ButtonDefaults.textButtonColors(contentColor = verseGoldTextColor()),
                        onClick = { verifyFailed = false },
                    ) {
                        Text(text = stringResource(MR.strings.action_ok))
                    }
                },
            )
        }

        val update = downloadedUpdate ?: return
        // Never stack over the update screen itself, the soft
        // prompt, or the verification-failed refusal; it appears
        // once that screen is rejected, the download it started
        // finishes, or the soft prompt yields to this ready
        // download.
        if (dismissedVersionCode == update.versionCode ||
            navigator.lastItem is NewUpdateScreen ||
            softPromptVisible ||
            verifyFailed
        ) {
            return
        }

        AlertDialog(
            onDismissRequest = { dismissedVersionCode = update.versionCode },
            title = {
                Text(text = stringResource(MR.strings.verse_update_available_title))
            },
            text = {
                Column {
                    Text(
                        text = stringResource(
                            MR.strings.update_check_notification_download_complete,
                        ),
                    )
                    UpdateCheckCode(expectedSha256)
                }
            },
            dismissButton = {
                TextButton(
                    colors = ButtonDefaults.textButtonColors(contentColor = verseGoldTextColor()),
                    onClick = { dismissedVersionCode = update.versionCode },
                ) {
                    Text(text = stringResource(MR.strings.action_not_now))
                }
            },
            confirmButton = {
                TextButton(
                    colors = ButtonDefaults.textButtonColors(contentColor = verseGoldTextColor()),
                    onClick = {
                        scope.launch {
                            when (AppUpdateDownloadJob.install(context, update)) {
                                AppUpdateDownloadJob.InstallResult.STARTED -> Unit

                                AppUpdateDownloadJob.InstallResult.FAILED ->
                                    context.toast(MR.strings.unknown_error)

                                AppUpdateDownloadJob.InstallResult.BLOCKED_TAMPERED ->
                                    context.toast(MR.strings.verse_update_blocked_tamper)

                                AppUpdateDownloadJob.InstallResult.VERIFICATION_FAILED -> {
                                    // install() deleted the bad file; clear it
                                    // here because the download flow only
                                    // re-emits on WorkManager state changes,
                                    // so stale state would keep this dialog
                                    // composed over the refusal below and
                                    // hold the soft prompt suppressed.
                                    downloadedUpdate = null
                                    verifyFailed = true
                                }
                            }
                        }
                    },
                ) {
                    Text(text = stringResource(MR.strings.action_install))
                }
            },
        )
    }

    /**
     * Opens both SQLDelight databases (running any pending schema
     * migration) and reports whether the open failed because storage
     * is full or the database file cannot be opened. Other failures
     * keep their previous behavior and propagate.
     */
    private fun isDatabaseUnavailableDueToStorage(): Boolean {
        return try {
            Injekt.get<Database>().transaction { }
            Injekt.get<AnimeDatabase>().transaction { }
            false
        } catch (e: Exception) {
            if (e.isStorageDatabaseFailure()) {
                logcat(LogPriority.ERROR, e) { "Database unavailable due to storage" }
                true
            } else {
                throw e
            }
        }
    }

    private fun Throwable.isStorageDatabaseFailure(): Boolean {
        var cause: Throwable? = this
        while (cause != null) {
            val name = cause.javaClass.simpleName
            val message = cause.message.orEmpty()
            if (name.contains("SQLiteFull") ||
                name.contains("SQLiteCantOpen") ||
                message.contains("database or disk is full", ignoreCase = true) ||
                message.contains("unable to open database", ignoreCase = true)
            ) {
                return true
            }
            cause = cause.cause
        }
        return false
    }

    @Composable
    private fun StorageFullScreen(onRetry: () -> Unit) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = stringResource(MR.strings.verse_storage_full_title),
                style = MaterialTheme.typography.headlineSmall,
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = stringResource(MR.strings.verse_storage_full_body),
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(modifier = Modifier.height(24.dp))
            TextButton(onClick = onRetry) {
                Text(text = stringResource(MR.strings.action_retry))
            }
            TextButton(
                onClick = {
                    try {
                        startActivity(Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS))
                    } catch (e: Exception) {
                        logcat(LogPriority.ERROR, e) { "Failed to open storage settings" }
                    }
                },
            ) {
                Text(text = stringResource(MR.strings.verse_storage_full_open_settings))
            }
        }
    }

    /**
     * Verse first-run v2: language picker first, then the guided tour.
     * Shown once to every user of this version (new flags, independent
     * of the old onboarding flag).
     */
    @Composable
    private fun ShowFirstRun() {
        val navigator = LocalNavigator.currentOrThrow

        // Persist the tour step across activity recreation and
        // process death so the tour resumes instead of restarting
        // at step 0 on every rotation.
        var savedTourStep by rememberSaveable { mutableIntStateOf(0) }
        LaunchedEffect(VerseTourController.stepIndex) {
            if (VerseTourController.active) {
                savedTourStep = VerseTourController.stepIndex
            }
        }
        // Once the tour finishes (seen version persisted), forget
        // the saved step: a later What's New or replay must start
        // at the first stop, not resume mid-tour from a stale step. The
        // seen-version check keeps a mid-tour process death (not
        // yet persisted) resuming where it left off.
        LaunchedEffect(VerseTourController.active) {
            if (!VerseTourController.active &&
                preferences.onboardingVersion().get() >=
                VerseOnboardingLogic.CURRENT_VERSION
            ) {
                savedTourStep = 0
            }
        }

        LaunchedEffect(Unit) {
            if (!preferences.firstRunV2LanguageDone().get()) {
                if (navigator.lastItem !is LanguagePickerScreen) {
                    navigator.push(LanguagePickerScreen())
                }
            } else {
                // New users get the full guided tour; users who
                // finished the old tour get What's New once. The
                // seen version is only persisted on finish/skip, so
                // process death resumes instead of losing the tour.
                when (
                    VerseOnboardingLogic.decide(
                        languageDone = true,
                        oldTourDone = preferences.firstRunV2TourDone().get(),
                        seenVersion = preferences.onboardingVersion().get(),
                    )
                ) {
                    VerseOnboardingLogic.Gate.FULL_TOUR ->
                        VerseTourController.startAt(
                            savedTourStep,
                            VerseTourController.Mode.FULL,
                        )

                    VerseOnboardingLogic.Gate.WHATS_NEW ->
                        VerseTourController.startAt(
                            savedTourStep,
                            VerseTourController.Mode.WHATS_NEW,
                        )

                    VerseOnboardingLogic.Gate.NONE -> Unit
                }
            }
        }
    }

    /**
     * Sets custom splash screen exit animation on devices prior to Android 12.
     *
     * When custom animation is used, status and navigation bar color will be set to transparent and will be restored
     * after the animation is finished.
     */
    @Suppress("Deprecation")
    private fun setSplashScreenExitAnimation(splashScreen: SplashScreen?) {
        val root = findViewById<View>(android.R.id.content)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && splashScreen != null) {
            window.statusBarColor = Color.TRANSPARENT
            window.navigationBarColor = Color.TRANSPARENT

            splashScreen.setOnExitAnimationListener { splashProvider ->
                // For some reason the SplashScreen applies (incorrect) Y translation to the iconView
                splashProvider.iconView.translationY = 0F

                val activityAnim = ValueAnimator.ofFloat(1F, 0F).apply {
                    interpolator = LinearOutSlowInInterpolator()
                    duration = SPLASH_EXIT_ANIM_DURATION
                    addUpdateListener { va ->
                        val value = va.animatedValue as Float
                        root.translationY = value * 16.dpToPx
                    }
                }

                val splashAnim = ValueAnimator.ofFloat(1F, 0F).apply {
                    interpolator = FastOutSlowInInterpolator()
                    duration = SPLASH_EXIT_ANIM_DURATION
                    addUpdateListener { va ->
                        val value = va.animatedValue as Float
                        splashProvider.view.alpha = value
                    }
                    doOnEnd {
                        splashProvider.remove()
                    }
                }

                activityAnim.start()
                splashAnim.start()
            }
        }
    }

    /**
     * Applies a release-calendar mute from a notification action.
     * [workKey] is "anime:<id>" / "manga:<id>" (CalendarItem.workKey);
     * anything malformed is ignored rather than crashing the launch.
     */
    private fun applyCalendarMute(workKey: String) {
        runCatching {
            CalendarPreferences().setMuted(workKey, true)
            val kind = workKey.substringBefore(':').uppercase()
            val workId = workKey.substringAfter(':').toLongOrNull()
            if (workId != null && (kind == "ANIME" || kind == "MANGA")) {
                NotificationManagerCompat.from(applicationContext)
                    .cancel(ReleaseNotifier.TAG_AIRING + kind, workId.hashCode())
            }
            ReleaseReminderWorker.setup(applicationContext)
        }
    }

    private fun handleIntentAction(intent: Intent, navigator: Navigator): Boolean {
        // The finally guarantees ready even if a malformed
        // parcelable extra (or anything else) throws mid-body:
        // the exception still propagates (no catch), but the
        // splash is never held to the 5s cap by a crash path.
        try {
            // Every exit sets ready: the splash keep-on-screen
            // condition holds until ready or the 5s cap, so an
            // exit that skips it (a plain launcher launch hits
            // the else branch) holds the splash the full 5s on
            // every cold launch.
            val notificationId = intent.getIntExtra("notificationId", -1)
            if (notificationId > -1) {
                NotificationReceiver.dismissNotification(
                    applicationContext,
                    notificationId,
                    intent.getIntExtra("groupId", 0),
                )
            }

            // Weekly stats report notification: open that week's
            // report (share action opens it with the share sheet).
            // Extras are consumed so a recreate never reopens it.
            val weeklyWeekKey =
                intent.getStringExtra(WeeklyReportWorker.EXTRA_WEEKLY_REPORT_WEEK_KEY)
            if (weeklyWeekKey != null) {
                val share = intent.getBooleanExtra(
                    WeeklyReportWorker.EXTRA_WEEKLY_REPORT_SHARE,
                    false,
                )
                intent.removeExtra(WeeklyReportWorker.EXTRA_WEEKLY_REPORT_WEEK_KEY)
                intent.removeExtra(WeeklyReportWorker.EXTRA_WEEKLY_REPORT_SHARE)
                if (navigator.items.isEmpty()) {
                    pendingWeeklyReport = weeklyWeekKey to share
                } else {
                    navigator.push(WeeklyReportScreen(weeklyWeekKey, share))
                }
                ready = true
                return true
            }

            // Party invite link: persist the code; composition
            // consumes it after onboarding + sign-in (cold start
            // and logged-out invites included). Reader/player
            // lobby entry opens the lobby directly. Extras
            // consumed so recreate never reopens.
            val partyCode = intent.getStringExtra(EXTRA_PARTY_CODE)
            val partyOpen = intent.getBooleanExtra(EXTRA_PARTY_OPEN, false)
            if (partyCode != null || partyOpen) {
                intent.removeExtra(EXTRA_PARTY_CODE)
                intent.removeExtra(EXTRA_PARTY_OPEN)
                if (partyCode != null) {
                    Injekt.get<PartyManager>().setPendingJoinCode(partyCode)
                } else if (navigator.items.isNotEmpty()) {
                    navigator.push(PartyScreen())
                } else {
                    Injekt.get<PartyManager>().setPendingLobbyOpen()
                }
                ready = true
                return true
            }

            // Release-calendar "Mute this work" action: apply the
            // mute, cancel that work's reminder notification, and
            // re-plan reminders without it. The same intent also
            // carries EXTRA_OPEN_CALENDAR, handled just below.
            intent.getStringExtra(ReleaseNotifier.EXTRA_MUTE_WORK)?.let { workKey ->
                intent.removeExtra(ReleaseNotifier.EXTRA_MUTE_WORK)
                applyCalendarMute(workKey)
            }
            val openCalendar =
                intent.getBooleanExtra(ReleaseNotifier.EXTRA_OPEN_CALENDAR, false)
            if (openCalendar) {
                intent.removeExtra(ReleaseNotifier.EXTRA_OPEN_CALENDAR)
                UpdatesTab.requestCalendar()
            }

            val tabToOpen = when (intent.action) {
                Constants.SHORTCUT_ANIMELIB -> HomeScreen.Tab.AnimeLib()

                Constants.SHORTCUT_LIBRARY -> HomeScreen.Tab.Library()

                Constants.SHORTCUT_MANGA -> {
                    val idToOpen = intent.extras?.getLong(Constants.MANGA_EXTRA)
                    if (idToOpen == null) {
                        ready = true
                        return false
                    }
                    navigator.popUntilRoot()
                    HomeScreen.Tab.Library(idToOpen)
                }

                Constants.SHORTCUT_ANIME -> {
                    val idToOpen = intent.extras?.getLong(Constants.ANIME_EXTRA)
                    if (idToOpen == null) {
                        ready = true
                        return false
                    }
                    navigator.popUntilRoot()
                    HomeScreen.Tab.AnimeLib(idToOpen)
                }

                Constants.SHORTCUT_UPDATES -> HomeScreen.Tab.Updates

                Constants.SHORTCUT_HISTORY -> HomeScreen.Tab.History

                Constants.SHORTCUT_SOURCES -> HomeScreen.Tab.Browse(false)

                Constants.SHORTCUT_ANIMEEXTENSIONS -> HomeScreen.Tab.Browse(true, true)

                Constants.SHORTCUT_EXTENSIONS -> HomeScreen.Tab.Browse(true)

                Constants.SHORTCUT_DOWNLOADS -> {
                    navigator.popUntilRoot()
                    HomeScreen.Tab.More(toDownloads = true)
                }

                Constants.SHORTCUT_ANIME_DOWNLOADS -> {
                    navigator.popUntilRoot()
                    HomeScreen.Tab.More(toDownloads = true)
                }

                Intent.ACTION_SEARCH, Intent.ACTION_SEND, "com.google.android.gms.actions.SEARCH_ACTION" -> {
                    // If the intent match the "standard" Android search intent
                    // or the Google-specific search intent (triggered by saying or typing "search *query* on *Tachiyomi*" in Google Search/Google Assistant)

                    // Get the search query provided in extras, and if not null, perform a global search with it.
                    val query = intent.getStringExtra(SearchManager.QUERY)
                        ?: intent.getStringExtra(Intent.EXTRA_TEXT)

                    if (!query.isNullOrEmpty()) {
                        navigator.popUntilRoot()

                        // A malformed extra from another app must
                        // never crash the search: fall back to the
                        // default screen type instead.
                        val screenType = intent.getStringExtra(INTENT_SEARCH_TYPE).orEmpty()
                            .ifBlank { "ANIME" }
                            .let { raw ->
                                runCatching { DeepLinkScreenType.valueOf(raw) }
                                    .getOrDefault(DeepLinkScreenType.ANIME)
                            }

                        // The deep-link screen resolves to the entry
                        // itself, or to unified search when nothing
                        // matches exactly.
                        when (screenType) {
                            DeepLinkScreenType.MANGA -> {
                                navigator.push(DeepLinkMangaScreen(query))
                            }

                            DeepLinkScreenType.ANIME -> {
                                navigator.push(DeepLinkAnimeScreen(query))
                            }
                        }
                    }
                    null
                }

                INTENT_SEARCH -> { // Used by extensions (url intent handlers)
                    val query = intent.getStringExtra(INTENT_SEARCH_QUERY)
                    if (!query.isNullOrEmpty()) {
                        navigator.popUntilRoot()
                        // Panel-card deep links ask for exact-match
                        // auto-open; extension searches keep the
                        // plain results list.
                        val autoOpen = intent.getBooleanExtra("verse_auto_open", false)
                        navigator.push(
                            UnifiedSearchScreen(
                                initialQuery = query,
                                highlightTitles = if (autoOpen) listOf(query) else emptyList(),
                                autoOpenSingleExact = autoOpen,
                            ),
                        )
                    }
                    null
                }

                INTENT_ANIMESEARCH -> { // Same as above
                    val query = intent.getStringExtra(INTENT_SEARCH_QUERY)
                    if (!query.isNullOrEmpty()) {
                        navigator.popUntilRoot()
                        navigator.push(UnifiedSearchScreen(initialQuery = query))
                    }
                    null
                }

                Intent.ACTION_VIEW -> {
                    val data = intent.data
                    // Handling opening of backup files. Match on
                    // the path, case-insensitively: the raw URI
                    // string missed ".TACHIBK" and any URI with a
                    // query/fragment appended by the sender.
                    if (data?.path?.endsWith(".tachibk", ignoreCase = true) == true) {
                        navigator.popUntilRoot()
                        navigator.push(VerseRestoreScreen(data.toString()))
                    }
                    // Deep link to add anime extension repo.
                    // Only https repo URLs: a plain-http (or
                    // file/javascript) repo index would let a
                    // network attacker or another app feed
                    // extension code into the confirm flow.
                    else if (intent.isAddAnimeExtensionStoreIntent()) {
                        intent.data?.getQueryParameter("url")
                            ?.takeIf { it.startsWith("https://", ignoreCase = true) }
                            ?.let { repoUrl ->
                                navigator.popUntilRoot()
                                navigator.push(AnimeExtensionStoresScreen(repoUrl))
                            }
                    } // Deep link to add extension repo
                    else if (intent.scheme == "tachiyomi" && intent.data?.host == "add-repo") {
                        intent.data?.getQueryParameter("url")
                            ?.takeIf { it.startsWith("https://", ignoreCase = true) }
                            ?.let { repoUrl ->
                                navigator.popUntilRoot()
                                navigator.push(MangaExtensionStoresScreen(repoUrl))
                            }
                    }
                    // A cbz/epub/video file opened from another
                    // app: copy it into the local source, then
                    // open search for its title.
                    else if (data != null && LocalFileImport.isImportable(data, intent.type)) {
                        navigator.popUntilRoot()
                        toast(MR.strings.verse_local_importing)
                        lifecycleScope.launchIO {
                            val title = LocalFileImport.import(applicationContext, data, intent.type)
                            withUIContext {
                                if (title != null) {
                                    toast(MR.strings.verse_local_imported)
                                    navigator.push(UnifiedSearchScreen(initialQuery = title))
                                } else {
                                    toast(MR.strings.verse_local_import_failed)
                                }
                            }
                        }
                    }
                    null
                }

                else -> {
                    // Calendar notification without a shortcut
                    // action still lands on Updates > Calendar.
                    if (openCalendar) {
                        HomeScreen.Tab.Updates
                    } else {
                        ready = true
                        return false
                    }
                }
            }

            if (tabToOpen != null) {
                lifecycleScope.launch { HomeScreen.openTab(tabToOpen) }
            }

            ready = true
            return true
        } finally {
            ready = true
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)

        ExternalIntents.externalIntents.animeId?.let {
            outState.putLong(SAVED_STATE_ANIME_KEY, it)
        }
        ExternalIntents.externalIntents.episodeId?.let {
            outState.putLong(SAVED_STATE_EPISODE_KEY, it)
        }
    }

    private fun Intent.isAddAnimeExtensionStoreIntent(): Boolean {
        return scheme == "aniyomi" && (data?.host == "add-repo" || data?.host == "extension-store")
    }

    companion object {
        const val INTENT_SEARCH = "eu.kanade.tachiyomi.SEARCH"
        const val INTENT_ANIMESEARCH = "eu.kanade.tachiyomi.ANIMESEARCH"
        const val INTENT_SEARCH_QUERY = "query"
        const val INTENT_SEARCH_FILTER = "filter"
        const val INTENT_SEARCH_TYPE = "type"
        const val EXTRA_PARTY_CODE = "verse_party_code"
        const val EXTRA_PARTY_OPEN = "verse_party_open"

        const val SAVED_STATE_ANIME_KEY = "saved_state_anime_key"
        const val SAVED_STATE_EPISODE_KEY = "saved_state_episode_key"

        private var externalPlayerResult: ActivityResultLauncher<Intent>? = null

        /** Update prompt dismissed for the current app entry only. */
        private var updatePromptDismissedThisEntry = false

        /** Full update screen shown for the current app entry only. */
        private var updateScreenShownThisEntry = false

        suspend fun startPlayerActivity(
            context: Context,
            animeId: Long,
            episodeId: Long,
            extPlayer: Boolean,
            sourceId: Long? = null,
            video: Video? = null,
            hosterIndex: Int = -1,
            videoIndex: Int = -1,
            hosterList: List<Hoster>? = null,
        ) {
            if (extPlayer) {
                val sourceId = sourceId ?: (Injekt.get<GetAnime>().await(animeId)?.source ?: -1L)
                val (success, port) = startHttpServerService(context, sourceId)
                if (!success) {
                    withUIContext { Injekt.get<Application>().toast(AYMR.strings.http_server_start_failure) }
                    return
                }

                val video = video?.copyHttpServer(port)
                val intent = try {
                    ExternalIntents.newIntent(context, animeId, episodeId, video)
                } catch (e: Exception) {
                    logcat(LogPriority.ERROR, e)
                    withUIContext { Injekt.get<Application>().toast(e.message) }
                    null
                } ?: return
                externalPlayerResult?.launch(intent) ?: return
            } else {
                context.startActivity(
                    PlayerActivity.newIntent(
                        context,
                        animeId,
                        episodeId,
                        hosterList,
                        hosterIndex,
                        videoIndex,
                    ),
                )
            }
        }

        suspend fun startHttpServerService(
            context: Context,
            sourceId: Long,
            timeout: Duration = 5.seconds,
        ): Pair<Boolean, Int> {
            HttpServerService.resetIsRunning()
            try {
                // startForegroundService: a plain startService throws
                // IllegalStateException if the app was backgrounded
                // during the async work leading here (API 26+).
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, HttpServerService::class.java)
                        .putExtra(HttpServerService.EXTRA_SOURCE_ID, sourceId),
                )
            } catch (e: IllegalStateException) {
                logcat(LogPriority.ERROR, e) { "Failed to start HTTP server service" }
                return Pair(false, HttpServerService.port)
            }

            val ready = withTimeoutOrNull(timeout) {
                HttpServerService.isRunning.first { it }
            }

            return Pair(ready == true, HttpServerService.port)
        }
    }
}

// Official Verse download page, offered by the tamper warning.
private const val OFFICIAL_DOWNLOAD_URL = "https://asgardverse.com"

// Splash screen
private const val SPLASH_MAX_DURATION = 5000 // ms
private const val UPDATE_CHECK_DELAY_MS = 2500L
private const val SPLASH_EXIT_ANIM_DURATION = 400L // ms
