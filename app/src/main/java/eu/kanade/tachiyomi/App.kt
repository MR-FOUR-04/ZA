package eu.kanade.tachiyomi

import android.annotation.SuppressLint
import android.app.Application
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Looper
import android.webkit.WebView
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.allowRgb565
import coil3.request.crossfade
import coil3.util.DebugLogger
import dev.mihon.injekt.patchInjekt
import eu.kanade.domain.DomainModule
import eu.kanade.domain.SYDomainModule
import eu.kanade.domain.base.BasePreferences
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.domain.ui.model.setAppCompatDelegateThemeMode
import eu.kanade.presentation.more.settings.screen.browse.DownloadAllManager
import eu.kanade.tachiyomi.crash.CrashActivity
import eu.kanade.tachiyomi.crash.CrashReporter
import eu.kanade.tachiyomi.crash.GlobalExceptionHandler
import eu.kanade.tachiyomi.data.backend.VerseAuthManager
import eu.kanade.tachiyomi.data.backend.VerseAuthState
import eu.kanade.tachiyomi.data.backend.VerseSyncManager
import eu.kanade.tachiyomi.data.backup.restore.PendingRestoreResumer
import eu.kanade.tachiyomi.data.calendar.ReleaseReminderWorker
import eu.kanade.tachiyomi.data.coil.AnimeCoverKeyer
import eu.kanade.tachiyomi.data.coil.AnimeImageFetcher
import eu.kanade.tachiyomi.data.coil.AnimeKeyer
import eu.kanade.tachiyomi.data.coil.BufferedSourceFetcher
import eu.kanade.tachiyomi.data.coil.MangaCoverFetcher
import eu.kanade.tachiyomi.data.coil.MangaCoverKeyer
import eu.kanade.tachiyomi.data.coil.MangaKeyer
import eu.kanade.tachiyomi.data.coil.TachiyomiImageDecoder
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.data.notification.weekly.WeeklyReportScheduler
import eu.kanade.tachiyomi.di.AppModule
import eu.kanade.tachiyomi.di.PreferenceModule
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.NetworkPreferences
import eu.kanade.tachiyomi.security.AppSignatureGuard
import eu.kanade.tachiyomi.ui.base.delegate.SecureActivityDelegate
import eu.kanade.tachiyomi.ui.reader.enhance.EnhanceQueueManager
import eu.kanade.tachiyomi.ui.reader.panel.PanelCommentsController
import eu.kanade.tachiyomi.ui.reader.translate.TranslateQueueManager
import eu.kanade.tachiyomi.util.system.GLUtil
import eu.kanade.tachiyomi.util.system.LocaleHelper
import eu.kanade.tachiyomi.util.system.WebViewUtil
import eu.kanade.tachiyomi.util.system.cancelNotification
import eu.kanade.tachiyomi.util.system.notify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import logcat.AndroidLogcatLogger
import logcat.LogPriority
import logcat.LogcatLogger
import mihon.core.migration.Migrator
import mihon.core.migration.migrations.migrations
import org.conscrypt.Conscrypt
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.system.ImageUtil
import tachiyomi.core.common.util.system.logcat
import tachiyomi.i18n.MR
import tachiyomi.i18n.notification_incognito_text
import tachiyomi.i18n.pref_incognito_mode
import tachiyomi.presentation.widget.entries.anime.AnimeWidgetManager
import tachiyomi.presentation.widget.entries.manga.MangaWidgetManager
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import uy.kohesive.injekt.injectLazy
import java.security.Security

class App : Application(), DefaultLifecycleObserver, SingletonImageLoader.Factory {

    private val basePreferences: BasePreferences by injectLazy()
    private val networkPreferences: NetworkPreferences by injectLazy()

    private val disableIncognitoReceiver = DisableIncognitoReceiver()

    @SuppressLint("LaunchActivityFromNotification")
    override fun onCreate() {
        super<Application>.onCreate()
        patchInjekt()

        GlobalExceptionHandler.initialize(applicationContext, CrashActivity::class.java)
        CrashReporter.uploadPendingAsync(applicationContext)

        // TLS 1.3 support for Android < 10
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            Security.insertProviderAt(Conscrypt.newProvider(), 1)
        }

        // Avoid potential crashes
        val isErrorHandlerProcess = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val process = getProcessName()
            if (packageName != process) WebView.setDataDirectorySuffix(process)
            process.endsWith(":error_handler")
        } else {
            false
        }

        Injekt.importModule(PreferenceModule(this))
        Injekt.importModule(AppModule(this))
        Injekt.importModule(DomainModule())
        // SY -->
        Injekt.importModule(SYDomainModule())
        // SY <--

        if (isErrorHandlerProcess) {
            setAppCompatDelegateThemeMode(Injekt.get<UiPreferences>().themeMode().get())
            return
        }

        // Instantiate the translation and enhance queues at app start
        // so persisted jobs recover/resume without waiting for a
        // detail screen. Separate runCatching blocks: one queue
        // failing to start must not block the other.
        ProcessLifecycleOwner.get().lifecycleScope.launchIO {
            runCatching { Injekt.get<TranslateQueueManager>() }
            runCatching { Injekt.get<EnhanceQueueManager>().resumeIfNeeded() }
        }

        // Panel comments cache/drafts/blocks are per account:
        // purge other accounts' data at start and on every auth
        // change, so sign-out with the reader closed still
        // clears the previous account from this device.
        ProcessLifecycleOwner.get().lifecycleScope.launchIO {
            runCatching {
                Injekt.get<VerseAuthManager>().state
                    .map { auth -> (auth as? VerseAuthState.SignedIn)?.user?.id }
                    .distinctUntilChanged()
                    .collect { userId ->
                        PanelCommentsController.purgeOtherUsers(
                            applicationContext,
                            userId,
                        )
                    }
            }
        }

        setupNotificationChannels()

        // Release-calendar reminders and the weekly stats report:
        // both idempotent (unique work), safe on every app start.
        // Guarded so a scheduling failure can never block startup.
        runCatching { ReleaseReminderWorker.setup(applicationContext) }
        runCatching { WeeklyReportScheduler.schedule(applicationContext) }

        // Warm the signing-certificate self-check off the main thread,
        // so the tamper warning and the update gates read a ready
        // result. The check itself is fail-safe and never blocks startup.
        ProcessLifecycleOwner.get().lifecycleScope.launchIO {
            AppSignatureGuard.status(applicationContext)
        }
        sendDailyAnonymousAnalyticsPing()
        CrashReporter.reportRecentOsExitsAsync(applicationContext)

        // A restore queued before a process death resumes here:
        // the pending record survives, the wait does not.
        PendingRestoreResumer.resume(this)

        // A download-all run interrupted by process death
        // resumes here from its persisted record, reconciling
        // the system downloads the dead process left behind.
        DownloadAllManager.resumeInterruptedRun()

        ProcessLifecycleOwner.get().lifecycle.addObserver(this)

        val scope = ProcessLifecycleOwner.get().lifecycleScope

        // Show notification to disable Incognito Mode when it's enabled
        basePreferences.incognitoMode().changes()
            .onEach { enabled ->
                try {
                    onIncognitoModeChanged(enabled)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logcat(LogPriority.ERROR, e) { "Incognito notification update failed" }
                }
            }
            .catch { e ->
                logcat(LogPriority.ERROR, e) { "Incognito mode flow failed" }
            }
            .launchIn(ProcessLifecycleOwner.get().lifecycleScope)

        basePreferences.hardwareBitmapThreshold().let { preference ->
            if (!preference.isSet()) preference.set(GLUtil.DEVICE_TEXTURE_LIMIT)
        }

        basePreferences.hardwareBitmapThreshold().changes()
            .onEach { ImageUtil.hardwareBitmapThreshold = it }
            .catch { e ->
                logcat(LogPriority.ERROR, e) { "Hardware bitmap threshold flow failed" }
            }
            .launchIn(scope)

        setAppCompatDelegateThemeMode(Injekt.get<UiPreferences>().themeMode().get())

        // Verse defaults to English on first run; the user can switch anytime
        // in Settings > Appearance > App language (including back to system).
        val verseDefaults = getSharedPreferences("verse_defaults", MODE_PRIVATE)
        if (!verseDefaults.getBoolean("language_initialized", false)) {
            if (AppCompatDelegate.getApplicationLocales().isEmpty) {
                AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags("en"))
            }
            verseDefaults.edit().putBoolean("language_initialized", true).apply()
        }

        // Existing Arabic selections gain Western digits
        // (ar -> ar-u-nu-latn) once; see LocaleHelper.
        val currentLocales = AppCompatDelegate.getApplicationLocales()
        if (!currentLocales.isEmpty) {
            val tags = (0 until currentLocales.size()).mapNotNull {
                currentLocales.get(it)?.toLanguageTag()
            }
            val normalized = tags.map { LocaleHelper.withLatinDigitsForArabic(it) }
            if (normalized != tags) {
                AppCompatDelegate.setApplicationLocales(
                    LocaleListCompat.forLanguageTags(normalized.joinToString(",")),
                )
            }
        }

        // Updates widget update
        with(MangaWidgetManager(Injekt.get(), Injekt.get())) {
            init(ProcessLifecycleOwner.get().lifecycleScope)
        }

        with(AnimeWidgetManager(Injekt.get(), Injekt.get())) {
            init(ProcessLifecycleOwner.get().lifecycleScope)
        }

        if (!LogcatLogger.isInstalled && networkPreferences.verboseLogging().get()) {
            LogcatLogger.install(AndroidLogcatLogger(LogPriority.VERBOSE))
        }

        initializeMigrator()
    }

    /**
     * Sends at most one anonymous daily visit ping per UTC day so the
     * owner can see daily active app users and countries even for users
     * without an account. Never blocks startup and never throws.
     */
    private fun sendDailyAnonymousAnalyticsPing() {
        ProcessLifecycleOwner.get().lifecycleScope.launchIO {
            runCatching {
                val prefs = getSharedPreferences("verse_analytics", MODE_PRIVATE)
                val today = java.time.LocalDate.now(java.time.ZoneOffset.UTC).toString()
                if (prefs.getString("last_ping_day", null) == today) return@runCatching
                val endpoint = "https://verse-backend.priyasharma123150.workers.dev/analytics/hit"
                val conn = (java.net.URL(endpoint).openConnection() as java.net.HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 8_000
                    readTimeout = 8_000
                    doOutput = true
                    setRequestProperty("content-type", "application/json")
                }
                try {
                    conn.outputStream.use { it.write("""{"source":"app"}""".toByteArray(Charsets.UTF_8)) }
                    if (conn.responseCode in 200..299) {
                        prefs.edit().putString("last_ping_day", today).apply()
                    }
                } finally {
                    conn.disconnect()
                }
            }
        }
    }

    private fun onIncognitoModeChanged(enabled: Boolean) {
        if (enabled) {
            disableIncognitoReceiver.register()
            notify(
                Notifications.ID_INCOGNITO_MODE,
                Notifications.CHANNEL_INCOGNITO_MODE,
            ) {
                setContentTitle(stringResource(MR.strings.pref_incognito_mode))
                setContentText(stringResource(MR.strings.notification_incognito_text))
                setSmallIcon(R.drawable.ic_glasses_24dp)
                setOngoing(true)

                val pendingIntent = PendingIntent.getBroadcast(
                    this@App,
                    0,
                    Intent(ACTION_DISABLE_INCOGNITO_MODE),
                    PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE,
                )
                setContentIntent(pendingIntent)
            }
        } else {
            disableIncognitoReceiver.unregister()
            cancelNotification(Notifications.ID_INCOGNITO_MODE)
        }
    }

    private fun initializeMigrator() {
        val preferenceStore = Injekt.get<PreferenceStore>()
        val preference = preferenceStore.getInt(Preference.appStateKey("last_version_code"), 0)
        logcat { "Migration from ${preference.get()} to ${BuildConfig.VERSION_CODE}" }
        Migrator.initialize(
            old = preference.get(),
            new = BuildConfig.VERSION_CODE,
            migrations = migrations,
            onMigrationComplete = {
                logcat { "Updating last version to ${BuildConfig.VERSION_CODE}" }
                preference.set(BuildConfig.VERSION_CODE)
            },
        )
    }

    override fun newImageLoader(context: Context): ImageLoader {
        return ImageLoader.Builder(this).apply {
            val callFactoryLazy = lazy { Injekt.get<NetworkHelper>().client }
            components {
                // NetworkFetcher.Factory
                add(OkHttpNetworkFetcherFactory(callFactoryLazy::value))
                // Decoder.Factory
                add(TachiyomiImageDecoder.Factory())
                // Fetcher.Factory
                add(BufferedSourceFetcher.Factory())
                add(MangaCoverFetcher.MangaFactory(callFactoryLazy))
                add(MangaCoverFetcher.MangaCoverFactory(callFactoryLazy))
                add(AnimeImageFetcher.AnimeFactory(callFactoryLazy))
                add(AnimeImageFetcher.AnimeCoverFactory(callFactoryLazy))
                // Keyer
                add(AnimeKeyer())
                add(MangaKeyer())
                add(AnimeCoverKeyer())
                add(MangaCoverKeyer())
            }

            crossfade(false)
            allowRgb565(true)
            if (networkPreferences.verboseLogging().get()) logger(DebugLogger())

            // Prevent slow/blocked cover hosts from starving the UI or other covers.
            fetcherCoroutineContext(Dispatchers.IO.limitedParallelism(12))
            decoderCoroutineContext(Dispatchers.IO.limitedParallelism(4))
        }
            .build()
    }

    override fun onStart(owner: LifecycleOwner) {
        SecureActivityDelegate.onApplicationStart()
        runCatching {
            Injekt.get<VerseSyncManager>().apply {
                start()
                onForeground()
            }
        }
    }

    override fun onStop(owner: LifecycleOwner) {
        SecureActivityDelegate.onApplicationStopped()
    }

    override fun getPackageName(): String {
        try {
            // Override the value passed as X-Requested-With in WebView requests
            val stackTrace = Looper.getMainLooper().thread.stackTrace
            val isChromiumCall = stackTrace.any { trace ->
                trace.className.equals("org.chromium.base.BuildInfo", ignoreCase = true) &&
                    setOf("getAll", "getPackageName", "<init>").any { trace.methodName.equals(it, ignoreCase = true) }
            }

            if (isChromiumCall) return WebViewUtil.spoofedPackageName(applicationContext)
        } catch (_: Exception) {
        }

        return super.getPackageName()
    }

    private fun setupNotificationChannels() {
        try {
            Notifications.createChannels(this)
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Failed to modify notification channels" }
        }
    }

    private inner class DisableIncognitoReceiver : BroadcastReceiver() {
        private var registered = false

        override fun onReceive(context: Context, intent: Intent) {
            basePreferences.incognitoMode().set(false)
        }

        fun register() {
            if (!registered) {
                ContextCompat.registerReceiver(
                    this@App,
                    this,
                    IntentFilter(ACTION_DISABLE_INCOGNITO_MODE),
                    ContextCompat.RECEIVER_NOT_EXPORTED,
                )
                registered = true
            }
        }

        fun unregister() {
            if (registered) {
                unregisterReceiver(this)
                registered = false
            }
        }
    }
}

private const val ACTION_DISABLE_INCOGNITO_MODE = "tachi.action.DISABLE_INCOGNITO_MODE"
