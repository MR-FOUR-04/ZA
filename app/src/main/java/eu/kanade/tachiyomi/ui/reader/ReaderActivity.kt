package eu.kanade.tachiyomi.ui.reader

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.View.LAYER_TYPE_HARDWARE
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.getSystemService
import androidx.core.graphics.ColorUtils
import androidx.core.net.toUri
import androidx.core.transition.doOnEnd
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.davemorrissey.labs.subscaleview.SubsamplingScaleImageView
import com.google.android.material.elevation.SurfaceColors
import com.google.android.material.transition.platform.MaterialContainerTransform
import com.hippo.unifile.UniFile
import eu.kanade.core.util.ifMangaSourcesLoaded
import eu.kanade.domain.base.BasePreferences
import eu.kanade.presentation.reader.DisplayRefreshHost
import eu.kanade.presentation.reader.OrientationSelectDialog
import eu.kanade.presentation.reader.PageIndicatorText
import eu.kanade.presentation.reader.ReaderContentOverlay
import eu.kanade.presentation.reader.ReaderPageActionsDialog
import eu.kanade.presentation.reader.ReadingModeSelectDialog
import eu.kanade.presentation.reader.appbars.ReaderAppBars
import eu.kanade.presentation.reader.settings.ReaderSettingsDialog
import eu.kanade.presentation.work.rememberShowAdultContent
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.core.common.Constants
import eu.kanade.tachiyomi.data.coil.TachiyomiImageDecoder
import eu.kanade.tachiyomi.data.metadata.WorkMetadataService
import eu.kanade.tachiyomi.data.notification.NotificationReceiver
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.databinding.ReaderActivityBinding
import eu.kanade.tachiyomi.extension.manga.MangaExtensionManager
import eu.kanade.tachiyomi.ui.base.activity.BaseActivity
import eu.kanade.tachiyomi.ui.main.MainActivity
import eu.kanade.tachiyomi.ui.party.PartyBar
import eu.kanade.tachiyomi.ui.party.PartyCreateContext
import eu.kanade.tachiyomi.ui.party.PartyFloatingOverlay
import eu.kanade.tachiyomi.ui.party.PartyManager
import eu.kanade.tachiyomi.ui.party.PartyNotice
import eu.kanade.tachiyomi.ui.party.formatChapter
import eu.kanade.tachiyomi.ui.party.partyReactionEmoji
import eu.kanade.tachiyomi.ui.reader.ReaderViewModel.SetAsCoverResult.AddToLibraryFirst
import eu.kanade.tachiyomi.ui.reader.ReaderViewModel.SetAsCoverResult.Error
import eu.kanade.tachiyomi.ui.reader.ReaderViewModel.SetAsCoverResult.Success
import eu.kanade.tachiyomi.ui.reader.enhance.EnhanceFailure
import eu.kanade.tachiyomi.ui.reader.enhance.EnhanceManager
import eu.kanade.tachiyomi.ui.reader.enhance.EnhanceQueueManager
import eu.kanade.tachiyomi.ui.reader.enhance.EnhanceSheet
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.model.ViewerChapters
import eu.kanade.tachiyomi.ui.reader.panel.PanelCommentsSheet
import eu.kanade.tachiyomi.ui.reader.panel.PanelShareRequest
import eu.kanade.tachiyomi.ui.reader.panel.PanelThreadIdentity
import eu.kanade.tachiyomi.ui.reader.panel.SharePanelSheet
import eu.kanade.tachiyomi.ui.reader.panel.createPanelCommentsController
import eu.kanade.tachiyomi.ui.reader.setting.ReaderOrientation
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import eu.kanade.tachiyomi.ui.reader.setting.ReaderSettingsScreenModel
import eu.kanade.tachiyomi.ui.reader.setting.ReadingMode
import eu.kanade.tachiyomi.ui.reader.translate.ReaderTranslateManager
import eu.kanade.tachiyomi.ui.reader.translate.TranslateFailKind
import eu.kanade.tachiyomi.ui.reader.translate.TranslateLanguageDialog
import eu.kanade.tachiyomi.ui.reader.translate.TranslateOverlayRenderer
import eu.kanade.tachiyomi.ui.reader.translate.translateChapterKey
import eu.kanade.tachiyomi.ui.reader.viewer.ReaderProgressIndicator
import eu.kanade.tachiyomi.ui.recap.RecapSheet
import eu.kanade.tachiyomi.ui.recap.recapInputFromReader
import eu.kanade.tachiyomi.ui.system.attachSystemQuestOverlay
import eu.kanade.tachiyomi.util.system.hasDisplayCutout
import eu.kanade.tachiyomi.util.system.isNightMode
import eu.kanade.tachiyomi.util.system.toShareIntent
import eu.kanade.tachiyomi.util.system.toast
import eu.kanade.tachiyomi.util.view.setComposeContent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import logcat.LogPriority
import mihon.domain.extension.manga.model.MangaContentWarning
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.lang.launchNonCancellable
import tachiyomi.core.common.util.lang.withUIContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.ai.VerseTranslateBubble
import tachiyomi.domain.enhance.EnhanceMode
import tachiyomi.domain.panel.PanelIdentity
import tachiyomi.domain.party.PartyLogic
import tachiyomi.domain.party.PartySyncState
import tachiyomi.domain.source.manga.service.MangaSourceManager
import tachiyomi.domain.work.AdultPolicy
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_ok
import tachiyomi.i18n.action_share
import tachiyomi.i18n.cover_updated
import tachiyomi.i18n.loading
import tachiyomi.i18n.notification_cover_update_failed
import tachiyomi.i18n.notification_first_add_to_library
import tachiyomi.i18n.off
import tachiyomi.i18n.on
import tachiyomi.i18n.picture_saved
import tachiyomi.i18n.share_page_info
import tachiyomi.i18n.unknown_error
import tachiyomi.i18n.verse_enhance_adult_gate
import tachiyomi.i18n.verse_panel_adult_gate
import tachiyomi.i18n.verse_party_adult_blocked
import tachiyomi.i18n.verse_party_chapter_changed
import tachiyomi.i18n.verse_party_error_generic
import tachiyomi.i18n.verse_party_notice_ended
import tachiyomi.i18n.verse_party_notice_expired
import tachiyomi.i18n.verse_party_notice_host_left
import tachiyomi.i18n.verse_party_notice_kicked
import tachiyomi.i18n.verse_party_sync_failed
import tachiyomi.i18n.verse_reader_mode_tip
import tachiyomi.i18n.verse_reader_mode_tip_dismiss
import tachiyomi.i18n.verse_reader_mode_tip_settings
import tachiyomi.i18n.verse_translate_daily_limit_body
import tachiyomi.i18n.verse_translate_daily_limit_title
import tachiyomi.i18n.verse_translate_disabled
import tachiyomi.i18n.verse_translate_enabled
import tachiyomi.i18n.verse_translate_rate_limited
import tachiyomi.i18n.verse_translate_sign_in
import tachiyomi.i18n.verse_translate_unavailable
import tachiyomi.i18n.verse_work_source_incompatible
import tachiyomi.presentation.core.components.material.TextButton
import tachiyomi.presentation.core.util.collectAsState
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.DateFormat
import java.util.Date

class ReaderActivity : BaseActivity() {

    companion object {
        fun newIntent(context: Context, mangaId: Long?, chapterId: Long?): Intent {
            return Intent(context, ReaderActivity::class.java).apply {
                putExtra("manga", mangaId)
                putExtra("chapter", chapterId)
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
        }

        /** Opens a chapter with AI translation already enabled (Translated tab). */
        fun newTranslatedIntent(
            context: Context,
            mangaId: Long,
            chapterId: Long,
            targetLang: String,
            style: String,
        ): Intent {
            return newIntent(context, mangaId, chapterId).apply {
                putExtra(EXTRA_TRANSLATE_LANG, targetLang)
                putExtra(EXTRA_TRANSLATE_STYLE, style)
            }
        }

        private const val MAX_PANEL_PAGE_BYTES = 32 * 1024 * 1024

        const val EXTRA_TRANSLATE_LANG = "translate_lang"
        const val EXTRA_TRANSLATE_STYLE = "translate_style"
    }

    private val readerPreferences = Injekt.get<ReaderPreferences>()
    private val preferences = Injekt.get<BasePreferences>()

    /** Shared AI chapter translation singleton; used by page holders. */
    val translateManager: ReaderTranslateManager by lazy { Injekt.get() }

    /** Shared Enhance (enhance/colorize/upscale) singleton; page holders. */
    val enhanceManager: EnhanceManager by lazy { Injekt.get() }
    private val partyManager: PartyManager by lazy { Injekt.get() }

    private val enhanceQueueManager: EnhanceQueueManager by lazy { Injekt.get() }

    /**
     * Single explicit-hentai verdict for this reader session, mirrored
     * out of composition for the raw-share and translate-toggle entry
     * points. True only when the work is explicit AND the tier is
     * below ALL; mature/ecchi/unknown works never set it.
     */
    @Volatile
    private var readerExplicitAdultBlocked = false

    private val mangaSourceManager: MangaSourceManager by lazy { Injekt.get() }

    fun translateWorkTitle(): String? = viewModel.state.value.manga?.title

    /** Source language of the open work, or null when unknown/multi-language. */
    fun translateSourceLang(): String? {
        val sourceId = viewModel.state.value.manga?.source ?: return null
        val lang = runCatching { mangaSourceManager.getOrStub(sourceId).lang }.getOrNull()
        return lang?.takeIf { it.isNotBlank() && it != "all" }
    }

    /**
     * Opens translation from intent extras (Translated tab) for this
     * session only: setSessionLangStyle does not overwrite saved prefs.
     * A normal open (no extras) first clears any session override left
     * by a previous reader session on the shared singleton — enabled
     * flag and translated-intent language/style alike — so translation
     * always starts off, in the saved language, unless this very intent
     * asked for a translated chapter.
     */
    private fun applyTranslateExtras(sourceIntent: Intent, freshOpen: Boolean = true) {
        // A fresh open always starts from the saved choice, disabled; a
        // translated intent then applies its own language/style on top.
        // Recreation (rotation) is not a new open and keeps the session.
        if (freshOpen) translateManager.resetSessionConfig()
        val lang = sourceIntent.extras?.getString(EXTRA_TRANSLATE_LANG) ?: return
        val style = sourceIntent.extras?.getString(EXTRA_TRANSLATE_STYLE)
            ?: if (lang == "ar") translateManager.config.value.style else "formal"
        translateManager.setSessionLangStyle(lang, style)
        translateManager.setEnabled(true)
    }

    /** Chapter keys whose daily-limit dialog was already shown this session. */
    private val translateLimitShownChapters = mutableSetOf<String>()

    /** Reset time (ms) when the daily-limit notice should show; 0 = hidden. */
    private val translateDailyLimitResetAt = MutableStateFlow(0L)

    lateinit var binding: ReaderActivityBinding

    val viewModel by viewModels<ReaderViewModel>()

    private val hasCutout by lazy { hasDisplayCutout() }

    /**
     * Configuration at reader level, like background color or forced orientation.
     */
    private var config: ReaderConfig? = null

    private var menuToggleToast: Toast? = null
    private var readingModeToast: Toast? = null
    private val displayRefreshHost = DisplayRefreshHost()

    private val windowInsetsController by lazy { WindowInsetsControllerCompat(window, binding.root) }

    private var loadingIndicator: ReaderProgressIndicator? = null

    var isScrollingThroughPages = false
        private set

    /**
     * Called when the activity is created. Initializes the presenter and configuration.
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        registerSecureActivity(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(
                Activity.OVERRIDE_TRANSITION_OPEN,
                R.anim.shared_axis_x_push_enter,
                R.anim.shared_axis_x_push_exit,
            )
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(R.anim.shared_axis_x_push_enter, R.anim.shared_axis_x_push_exit)
        }

        super.onCreate(savedInstanceState)

        // Clear the previous work's explicit-hentai gate on reader
        // entry; composition reapplies this work's sync verdict
        // (entry tag) before holders can act, metadata after.
        enhanceManager.resetAdultBlocked()
        translateManager.resetAdultGate()
        readerExplicitAdultBlocked = false

        binding = ReaderActivityBinding.inflate(layoutInflater)
        setContentView(binding.root)
        // Quest popup over the reader: nothing is paused or
        // navigated, so "Later" (default no-op) just dismisses it
        // and reading resumes on the exact page underneath.
        attachSystemQuestOverlay(this)

        // Opened from the Translated tab: enable translation up front so
        // cached translated pages render immediately. A normal fresh
        // open resets the shared session config instead.
        applyTranslateExtras(intent, freshOpen = savedInstanceState == null)

        if (viewModel.needsInit()) {
            val manga = intent.extras?.getLong("manga", -1) ?: -1L
            val chapter = intent.extras?.getLong("chapter", -1) ?: -1L
            if (manga == -1L || chapter == -1L) {
                finish()
                return
            }
            NotificationReceiver.dismissNotification(
                this,
                manga.hashCode(),
                Notifications.ID_NEW_CHAPTERS,
            )

            lifecycleScope.launchNonCancellable {
                val initResult = viewModel.init(manga, chapter)
                if (!initResult.getOrDefault(false)) {
                    val exception = initResult.exceptionOrNull() ?: IllegalStateException(
                        "Unknown err",
                    )
                    withUIContext {
                        setInitialChapterError(exception)
                    }
                }
            }
        }

        config = ReaderConfig()
        initializeMenu()
        observeTranslateErrors()

        // Finish when incognito mode is disabled
        preferences.incognitoMode().changes()
            .drop(1)
            .onEach { if (!it) finish() }
            .launchIn(lifecycleScope)

        viewModel.state
            .map { it.isLoadingAdjacentChapter }
            .distinctUntilChanged()
            .onEach(::setProgressDialog)
            .launchIn(lifecycleScope)

        viewModel.state
            .map { it.manga }
            .distinctUntilChanged()
            .filterNotNull()
            .onEach { updateViewer() }
            .launchIn(lifecycleScope)

        viewModel.state
            .map { it.viewerChapters }
            .distinctUntilChanged()
            .filterNotNull()
            .onEach(::setChapters)
            .launchIn(lifecycleScope)

        viewModel.eventFlow
            .onEach { event ->
                when (event) {
                    ReaderViewModel.Event.ReloadViewerChapters -> {
                        viewModel.state.value.viewerChapters?.let(::setChapters)
                    }

                    ReaderViewModel.Event.PageChanged -> {
                        displayRefreshHost.flash()
                    }

                    is ReaderViewModel.Event.SetOrientation -> {
                        setOrientation(event.orientation)
                    }

                    is ReaderViewModel.Event.SavedImage -> {
                        onSaveImageResult(event.result)
                    }

                    is ReaderViewModel.Event.ShareImage -> {
                        onShareImageResult(event.uri, event.page)
                    }

                    is ReaderViewModel.Event.CopyImage -> {
                        onCopyImageResult(event.uri)
                    }

                    is ReaderViewModel.Event.SetCoverResult -> {
                        onSetAsCoverResult(event.result)
                    }
                }
            }
            .launchIn(lifecycleScope)
    }

    /**
     * Called when the activity is destroyed. Cleans up the viewer, configuration and any view.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        applyTranslateExtras(intent)
        // viewModel.init() no-ops once a manga is loaded
        // (needsInit() == false), so a redelivered intent can only
        // initialize a not-yet-initialized reader. An already-open
        // reader keeps its current manga/chapter; only the
        // translation extras above take effect on it.
        if (viewModel.needsInit()) {
            val manga = intent.extras?.getLong("manga", -1) ?: -1L
            val chapter = intent.extras?.getLong("chapter", -1) ?: -1L
            if (manga != -1L && chapter != -1L) {
                NotificationReceiver.dismissNotification(
                    this,
                    manga.hashCode(),
                    Notifications.ID_NEW_CHAPTERS,
                )
                lifecycleScope.launchNonCancellable {
                    val initResult = viewModel.init(manga, chapter)
                    if (!initResult.getOrDefault(false)) {
                        val exception = initResult.exceptionOrNull()
                            ?: IllegalStateException("Unknown err")
                        withUIContext {
                            setInitialChapterError(exception)
                        }
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        // Shared singleton: never shut it down with the reader, only
        // stop this session's prefetch warm-up and clear this work's
        // explicit-hentai gate so it cannot leak into the next work.
        enhanceManager.resetAdultBlocked()
        translateManager.resetAdultGate()
        translateManager.cancelPrefetch()
        readerExplicitAdultBlocked = false
        super.onDestroy()
        viewModel.state.value.viewer?.destroy()
        config = null
        menuToggleToast?.cancel()
        readingModeToast?.cancel()
    }

    override fun onPause() {
        viewModel.flushReadTimer()
        super.onPause()
    }

    /**
     * Set menu visibility again on activity resume to apply immersive mode again if needed.
     * Helps with rotations.
     */
    override fun onResume() {
        super.onResume()
        viewModel.restartReadTimer()
        setMenuVisibility(viewModel.state.value.menuVisible)
    }

    /**
     * Called when the window focus changes. It sets the menu visibility to the last known state
     * to apply immersive mode again if needed.
     */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            setMenuVisibility(viewModel.state.value.menuVisible)
        }
    }

    /**
     * Called when the user clicks the back key or the button on the toolbar. The call is
     * delegated to the presenter.
     */
    override fun finish() {
        viewModel.onActivityFinish()
        super.finish()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(
                Activity.OVERRIDE_TRANSITION_CLOSE,
                R.anim.shared_axis_x_pop_enter,
                R.anim.shared_axis_x_pop_exit,
            )
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(R.anim.shared_axis_x_pop_enter, R.anim.shared_axis_x_pop_exit)
        }
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_N) {
            loadNextChapter()
            return true
        } else if (keyCode == KeyEvent.KEYCODE_P) {
            loadPreviousChapter()
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    /**
     * Dispatches a key event. If the viewer doesn't handle it, call the default implementation.
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val handled = viewModel.state.value.viewer?.handleKeyEvent(event) ?: false
        return handled || super.dispatchKeyEvent(event)
    }

    /**
     * Dispatches a generic motion event. If the viewer doesn't handle it, call the default
     * implementation.
     */
    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        val handled = viewModel.state.value.viewer?.handleGenericMotionEvent(event) ?: false
        return handled || super.dispatchGenericMotionEvent(event)
    }

    private fun observeTranslateErrors() {
        translateManager.errors
            .onEach { failed ->
                when (failed.kind) {
                    // Light professional dialog; original pages stay readable.
                    TranslateFailKind.DAILY_LIMIT -> {
                        // Once per chapter per reader session; further
                        // page failures in the same chapter stay silent.
                        val chapter = viewModel.state.value.currentChapter?.chapter
                        val chapterKey = chapter?.id?.toString() ?: chapter?.url ?: "unknown"
                        if (translateLimitShownChapters.add(chapterKey)) {
                            translateDailyLimitResetAt.value =
                                failed.resetAtMs.takeIf { it > 0 } ?: 1L
                        }
                    }

                    TranslateFailKind.SIGN_IN ->
                        toast(stringResource(MR.strings.verse_translate_sign_in))

                    TranslateFailKind.RATE_LIMITED ->
                        toast(stringResource(MR.strings.verse_translate_rate_limited))

                    TranslateFailKind.UNAVAILABLE ->
                        toast(stringResource(MR.strings.verse_translate_unavailable))

                    TranslateFailKind.ADULT_BLOCKED ->
                        toast(stringResource(MR.strings.verse_panel_adult_gate))
                }
            }
            .launchIn(lifecycleScope)
    }

    /**
     * Source-free panel identity for [pageIndex]. [dialogPage]
     * (page-actions dialog on an adjacent chapter's page) brings
     * its own chapter: identity must follow the dialog page, not
     * the chapter currently on screen.
     */
    private fun panelIdentityFor(
        pageIndex: Int,
        dialogPage: ReaderPage? = null,
    ): PanelThreadIdentity? {
        val manga = viewModel.state.value.manga ?: return null
        val chapter = dialogPage?.chapter?.chapter
            ?: viewModel.state.value.currentChapter?.chapter ?: return null
        val workKey = PanelIdentity.workKey(manga.anilistId, manga.title)
        val chapterKey = PanelIdentity.chapterKey(
            chapter.chapter_number.toDouble(),
            chapter.name,
        )
        val safePage = PanelIdentity.clampPageIndex(pageIndex)
        return PanelThreadIdentity(
            workKey = workKey,
            chapterKey = chapterKey,
            panelKey = PanelIdentity.panelKey(workKey, chapterKey, safePage),
            chapterNumber = PanelIdentity.chapterNumber(chapter.chapter_number.toDouble()),
            pageIndex = safePage,
            title = manga.title,
            chapterLabel = if (chapter.chapter_number >= 0f) {
                PanelIdentity.formatChapterNumber(chapter.chapter_number.toDouble())
            } else {
                chapter.name
            },
            chapterRecognized = PanelIdentity.isRecognizedChapter(
                chapter.chapter_number.toDouble(),
            ),
        )
    }

    /**
     * True when the work's source comes from an extension declared
     * NSFW. Per owner policy this alone never blocks anything; it
     * only feeds [AdultPolicy.isExplicitHentai], where it counts
     * together with identity-confirmed metadata `isAdult`.
     */
    private fun isNsfwPanelSource(): Boolean {
        val manga = viewModel.manga ?: return false
        return try {
            Injekt.get<MangaExtensionManager>().installedExtensionsFlow.value.any { extension ->
                extension.contentWarning == MangaContentWarning.NSFW &&
                    extension.sources.any { source ->
                        try {
                            source.id == manga.source
                        } catch (_: Exception) {
                            false
                        }
                    }
            }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Prepares the share-panel editor input for [page]: original bytes,
     * cached translation bubbles (read-only from the translate cache)
     * with patches baked in when present, and a capture of the visible
     * viewer area for the viewport crop mode.
     */
    private suspend fun preparePanelShare(page: ReaderPage): PanelShareRequest {
        val manga = viewModel.manga
        val chapter = page.chapter.chapter
        // The viewport shows the current page only; capturing it for
        // a different (dialog) page would share the wrong panel.
        val isCurrentPage = page.index == viewModel.state.value.currentPage - 1 &&
            page.chapter.chapter.id ==
            viewModel.state.value.currentChapter?.chapter?.id
        val viewport = if (isCurrentPage) captureViewportBitmap() else null
        return withContext(Dispatchers.IO) {
            val originalBytes = loadPageBytesCapped(page)
            // Bubbles are cached against the original page bytes;
            // read them before Enhance changes the image.
            val bubbles = originalBytes?.let { readCachedBubbles(it) }.orEmpty()
            // Composition order: enhance -> colorize -> upscale
            // (inside processBytes), then translation patches on top.
            // Adult-blocked works never enter Enhance.
            val enhanceConfig = enhanceManager.config.value
            var aiColored = false
            val pageBytes = if (
                originalBytes != null &&
                enhanceConfig.enabled &&
                enhanceConfig.anyMode &&
                !enhanceManager.adultBlocked.value
            ) {
                val result = runCatching {
                    enhanceManager.processBytes(originalBytes, enhanceConfig)
                }.getOrNull()
                // Partial results count: ENHANCE applied with the pack
                // missing still improves the shared page (aiColored
                // stays truthful via appliedModes).
                if (result != null && result.appliedModes.isNotEmpty() &&
                    (
                        result.failure == null ||
                            result.failure == EnhanceFailure.PACK_MISSING
                        )
                ) {
                    aiColored = EnhanceMode.COLORIZE in result.appliedModes
                    result.bytes
                } else {
                    originalBytes
                }
            } else {
                originalBytes
            }
            val translatedBytes = if (pageBytes != null && bubbles.isNotEmpty()) {
                val lang = translateManager.config.value.targetLang
                TranslateOverlayRenderer.render(
                    imageBytes = pageBytes,
                    bubbles = bubbles,
                    rtl = lang in setOf("ar", "he", "fa", "ur"),
                )
            } else {
                null
            }
            PanelShareRequest(
                title = manga?.title.orEmpty(),
                chapterNumber = chapter.chapter_number.toDouble(),
                pageIndex = PanelIdentity.clampPageIndex(page.index),
                pageBytes = pageBytes,
                translatedBytes = translatedBytes,
                viewportBitmap = viewport,
                bubbles = bubbles,
                aiColored = aiColored,
            )
        }
    }

    /**
     * Reads a page's image bytes with a hard size cap, or null when
     * the page has no stream, fails, or exceeds the cap. Shared by
     * the share-panel editor and the Enhance compare preview.
     */
    private suspend fun loadPageBytesCapped(page: ReaderPage): ByteArray? =
        withContext(Dispatchers.IO) {
            runCatching {
                page.stream?.invoke()?.use { input ->
                    val out = ByteArrayOutputStream()
                    val buffer = ByteArray(64 * 1024)
                    var total = 0
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_PANEL_PAGE_BYTES) return@runCatching null
                        out.write(buffer, 0, read)
                    }
                    out.toByteArray()
                }
            }.getOrNull()
        }

    /** Read-only peek at cached translation bubbles for these bytes. */
    private fun readCachedBubbles(pageBytes: ByteArray): List<VerseTranslateBubble> {
        val config = translateManager.config.value
        val key = translateManager.cacheKeyFor(pageBytes, config.targetLang, config.style)
        val file = File(File(filesDir, "translate-cache"), "$key.json")
        if (!file.isFile) return emptyList()
        return runCatching {
            Json { ignoreUnknownKeys = true }.decodeFromString(
                ListSerializer(VerseTranslateBubble.serializer()),
                file.readText(),
            )
        }.getOrDefault(emptyList())
    }

    private fun captureViewportBitmap(): Bitmap? {
        val view = binding.viewerContainer
        if (view.width <= 0 || view.height <= 0) return null
        return runCatching {
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            if (bitmap.width > 1080) {
                val scaled = Bitmap.createScaledBitmap(
                    bitmap,
                    1080,
                    (bitmap.height * 1080f / bitmap.width).toInt().coerceAtLeast(1),
                    true,
                )
                bitmap.recycle()
                scaled
            } else {
                bitmap
            }
        }.getOrNull()
    }

    private fun toggleTranslate() {
        val enabled = !translateManager.config.value.enabled
        // Explicit hentai below ALL: translation never turns on.
        // Mature/ecchi/unknown works are unaffected.
        if (enabled && (readerExplicitAdultBlocked || translateManager.adultBlocked.value)) {
            toast(MR.strings.verse_panel_adult_gate)
            return
        }
        translateManager.setEnabled(enabled)
        toast(
            if (enabled) MR.strings.verse_translate_enabled else MR.strings.verse_translate_disabled,
        )
        if (enabled) {
            val state = viewModel.state.value
            val pages = state.currentChapter?.pages ?: return
            prefetchTranslate(pages, fromIndex = state.currentPage - 1)
        }
    }

    /** Warms the translation cache for the next 3 already-loaded pages. */
    private fun prefetchTranslate(pages: List<ReaderPage>, fromIndex: Int) {
        if (!translateManager.config.value.enabled) return
        val sourceLang = translateSourceLang()
        val upcoming = pages
            .filter { it.index in (fromIndex + 1)..(fromIndex + 3) }
            .mapNotNull { page ->
                val stream = page.stream ?: return@mapNotNull null
                ReaderTranslateManager.PrefetchPage(
                    chapterKey = page.translateChapterKey(),
                    pageIndex = PanelIdentity.clampPageIndex(page.index),
                    totalPages = pages.size,
                    workTitle = translateWorkTitle(),
                    sourceLang = sourceLang,
                    stream = stream,
                )
            }
        translateManager.prefetch(upcoming)
    }

    /**
     * Initializes the reader menu. It sets up click listeners and the initial visibility.
     */
    private fun initializeMenu() {
        binding.pageNumber.setComposeContent {
            val state by viewModel.state.collectAsState()
            val showPageNumber by viewModel.readerPreferences.showPageNumber().collectAsState()

            if (!state.menuVisible && showPageNumber) {
                PageIndicatorText(
                    currentPage = state.currentPage,
                    totalPages = state.totalPages,
                )
            }
        }

        binding.dialogRoot.setComposeContent {
            val state by viewModel.state.collectAsState()
            val settingsScreenModel = remember {
                ReaderSettingsScreenModel(
                    readerState = viewModel.state,
                    hasDisplayCutout = hasCutout,
                    onChangeReadingMode = viewModel::setMangaReadingMode,
                    onChangeOrientation = viewModel::setMangaOrientationType,
                )
            }

            if (!ifMangaSourcesLoaded()) {
                return@setComposeContent
            }

            val isFullscreen by readerPreferences.fullscreen().collectAsState()
            val flashOnPageChange by readerPreferences.flashOnPageChange().collectAsState()

            val colorOverlayEnabled by readerPreferences.colorFilter().collectAsState()
            val colorOverlay by readerPreferences.colorFilterValue().collectAsState()
            val colorOverlayMode by readerPreferences.colorFilterMode().collectAsState()
            val colorOverlayBlendMode = remember(colorOverlayMode) {
                ReaderPreferences.ColorFilterMode.getOrNull(colorOverlayMode)?.second
            }

            val cropBorderPaged by readerPreferences.cropBorders().collectAsState()
            val cropBorderWebtoon by readerPreferences.cropBordersWebtoon().collectAsState()
            val isPagerType = ReadingMode.isPagerType(viewModel.getMangaReadingMode())
            val cropEnabled = if (isPagerType) cropBorderPaged else cropBorderWebtoon

            ReaderContentOverlay(
                brightness = state.brightnessOverlayValue,
                color = colorOverlay.takeIf { colorOverlayEnabled },
                colorBlendMode = colorOverlayBlendMode,
            )

            val translateConfig by translateManager.config.collectAsState()
            var showTranslateDialog by remember { mutableStateOf(false) }
            val enhanceConfig by enhanceManager.config.collectAsState()
            var showEnhanceSheet by remember { mutableStateOf(false) }
            var enhancePageBytes by remember { mutableStateOf<ByteArray?>(null) }

            // Panel comments/share for the current page. Identity is
            // source-free (canonical work key + chapter number + page
            // hash); the controller is recreated per panel and the
            // badge summary loads lazily, silently, debounced so page
            // flips do not spam the backend.
            var showPanelComments by remember { mutableStateOf(false) }
            var panelShareRequest by remember { mutableStateOf<PanelShareRequest?>(null) }
            var panelCommentsCount by remember { mutableStateOf<Int?>(null) }
            val panelScope = rememberCoroutineScope()
            // Page-actions dialog targets its own page, which may not
            // be the page currently on screen.
            var panelDialogPage by remember { mutableStateOf<ReaderPage?>(null) }
            val panelIdentity = panelIdentityFor(
                panelDialogPage?.index ?: (state.currentPage - 1),
                dialogPage = panelDialogPage,
            )
            // Single explicit-hentai verdict for panel comments,
            // share (card + raw), enhance, translation and party,
            // recomputed per work and per tier change. Owner policy:
            // mature/ecchi/violence/18+/unknown are ALLOWED; only
            // literal hentai blocks below ALL (entry explicit tag,
            // or confidence-3 metadata explicit tag, or confirmed
            // metadata isAdult + NSFW source). No unknown-fail-closed,
            // no NSFW-source-alone, no broad adult tags.
            val panelShowAdult = rememberShowAdultContent()
            var panelMetadataGenres by remember(state.manga?.id) {
                mutableStateOf<List<String>>(emptyList())
            }
            var panelMetadataIsAdult by remember(state.manga?.id) {
                mutableStateOf<Boolean?>(null)
            }
            var panelMetadataConfidence by remember(state.manga?.id) {
                mutableStateOf<Int?>(null)
            }
            LaunchedEffect(state.manga?.id) {
                val manga = state.manga ?: return@LaunchedEffect
                panelMetadataGenres = emptyList()
                panelMetadataIsAdult = null
                panelMetadataConfidence = null
                try {
                    val meta = Injekt.get<WorkMetadataService>().getMetadata(
                        title = manga.title,
                        isAnime = false,
                        anilistId = manga.anilistId,
                        entrySourceId = manga.source,
                        entryUrl = manga.url,
                    )
                    panelMetadataGenres = meta?.genres.orEmpty()
                    panelMetadataIsAdult = meta?.isAdult
                    panelMetadataConfidence = meta?.matchConfidence
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    panelMetadataGenres = emptyList()
                    panelMetadataIsAdult = null
                    panelMetadataConfidence = null
                }
            }
            val panelSourceIsNsfw = isNsfwPanelSource()
            val panelIsAdult = AdultPolicy.isExplicitHentai(
                entryGenres = state.manga?.genre,
                metadataGenres = panelMetadataGenres,
                metadataIsAdult = panelMetadataIsAdult == true,
                metadataConfidence = panelMetadataConfidence ?: 0,
                sourceIsNsfw = panelSourceIsNsfw,
            )
            val panelAdultBlocked = panelIsAdult && !panelShowAdult
            // Work changed under the reader: apply the sync part of
            // the verdict (entry explicit tag) during composition,
            // before holders can act on the previous work's gate.
            // Unknown/mature works start unblocked, per policy.
            remember(state.manga?.id) {
                val syncExplicit = AdultPolicy.isExplicitHentai(
                    entryGenres = state.manga?.genre,
                    sourceIsNsfw = panelSourceIsNsfw,
                )
                val syncBlocked = syncExplicit && !panelShowAdult
                enhanceManager.setAdultBlocked(syncBlocked)
                translateManager.setAdultVerdict(
                    isAdult = syncExplicit,
                    adultAllowed = panelShowAdult,
                )
                readerExplicitAdultBlocked = syncBlocked
                state.manga?.id
            }
            val panelChapterRecognized = panelIdentity?.chapterRecognized ?: true
            val panelController = panelIdentity?.let { identity ->
                remember(identity.panelKey) {
                    createPanelCommentsController(
                        context = this@ReaderActivity,
                        identity = identity,
                        isAdultWork = panelIsAdult,
                        adultAllowed = panelShowAdult,
                    )
                }
            }
            // Keep the live controller's gate in sync and cancel its
            // requests when the panel identity changes or the reader
            // leaves composition.
            LaunchedEffect(
                panelController,
                panelIsAdult,
                panelAdultBlocked,
                panelShowAdult,
            ) {
                panelController?.isAdultWork = panelIsAdult
                panelController?.adultAllowed = panelShowAdult
                panelController?.adultGateBlocked = panelAdultBlocked
            }
            // Verdict flip to adult-hidden: badge and any open
            // share sheet are rechecked immediately.
            LaunchedEffect(panelAdultBlocked, panelIsAdult, panelShowAdult, state.manga?.id) {
                // Enhance + translation share the single explicit
                // verdict: holders stop at once, open sheets close,
                // translation turns off and prefetch is cancelled.
                enhanceManager.setAdultBlocked(panelAdultBlocked)
                translateManager.setAdultVerdict(
                    isAdult = panelIsAdult,
                    adultAllowed = panelShowAdult,
                )
                readerExplicitAdultBlocked = panelAdultBlocked
                if (panelAdultBlocked) {
                    panelCommentsCount = null
                    panelShareRequest = null
                    showEnhanceSheet = false
                    showTranslateDialog = false
                    if (translateManager.config.value.enabled) {
                        translateManager.setEnabled(false)
                    }
                }
            }
            // Current page bytes for the Enhance compare preview,
            // loaded (size-capped) when the sheet opens or the page
            // changes under it.
            LaunchedEffect(
                showEnhanceSheet,
                state.currentPage,
                state.currentChapter?.chapter?.id,
            ) {
                if (showEnhanceSheet) {
                    val page = state.currentChapter?.pages
                        ?.getOrNull(state.currentPage - 1)
                    enhancePageBytes = page?.let { loadPageBytesCapped(it) }
                }
            }
            DisposableEffect(panelController) {
                onDispose { panelController?.close() }
            }
            LaunchedEffect(panelController) {
                panelCommentsCount = null
                val controller = panelController ?: return@LaunchedEffect
                controller.state.collect { panelState ->
                    panelCommentsCount = if (
                        panelAdultBlocked || !controller.identity.chapterRecognized
                    ) {
                        null
                    } else {
                        panelState.summary
                            ?.commentCountOnPage(controller.identity.pageIndex)
                    }
                }
            }
            LaunchedEffect(
                panelController?.identity?.panelKey,
                state.menuVisible,
                panelAdultBlocked,
            ) {
                if (state.menuVisible && panelController != null && !panelAdultBlocked) {
                    delay(500)
                    panelController.refreshSummary()
                }
            }
            var showRecapSheet by remember { mutableStateOf(false) }

            ReaderAppBars(
                visible = state.menuVisible,
                fullscreen = isFullscreen,

                mangaTitle = state.manga?.title,
                chapterTitle = state.currentChapter?.chapter?.name,
                navigateUp = onBackPressedDispatcher::onBackPressed,
                onClickTopAppBar = ::openMangaScreen,
                bookmarked = state.bookmarked,
                onToggleBookmarked = viewModel::toggleChapterBookmark,
                onClickRecap = { showRecapSheet = true },

                viewer = state.viewer,

                onNextChapter = ::loadNextChapter,
                enabledNext = state.viewerChapters?.nextChapter != null,
                onPreviousChapter = ::loadPreviousChapter,
                enabledPrevious = state.viewerChapters?.prevChapter != null,
                currentPage = state.currentPage,
                totalPages = state.totalPages,
                onPageIndexChange = {
                    isScrollingThroughPages = true
                    moveToPageIndex(it)
                },

                readingMode = ReadingMode.fromPreference(
                    viewModel.getMangaReadingMode(resolveDefault = false),
                ),
                onClickReadingMode = viewModel::openReadingModeSelectDialog,
                orientation = ReaderOrientation.fromPreference(
                    viewModel.getMangaOrientation(resolveDefault = false),
                ),
                onClickOrientation = viewModel::openOrientationModeSelectDialog,
                cropEnabled = cropEnabled,
                onClickCropBorder = {
                    val enabled = viewModel.toggleCropBorders()
                    menuToggleToast?.cancel()
                    menuToggleToast = toast(if (enabled) MR.strings.on else MR.strings.off)
                },
                translateEnabled = translateConfig.enabled,
                onClickTranslate = ::toggleTranslate,
                onLongClickTranslate = { showTranslateDialog = true },
                onClickSettings = viewModel::openSettingsDialog,
                commentsCount = panelCommentsCount,
                onClickComments = {
                    panelDialogPage = null
                    showPanelComments = true
                },
                enhanceEnabled = enhanceConfig.enabled && enhanceConfig.anyMode &&
                    !panelAdultBlocked,
                onClickEnhance = {
                    if (panelAdultBlocked) {
                        toast(MR.strings.verse_enhance_adult_gate)
                    } else {
                        showEnhanceSheet = true
                    }
                },
                onLongClickEnhance = {
                    if (panelAdultBlocked) {
                        toast(MR.strings.verse_enhance_adult_gate)
                    } else {
                        // Quick-toggle the last mode; if that needs
                        // the model pack and it is missing, open the
                        // sheet (download consent) instead of failing
                        // silently on the page.
                        enhanceManager.toggleLastMode()
                        val config = enhanceManager.config.value
                        if (config.enabled && config.needsPack &&
                            !enhanceManager.packManager.isInstalled()
                        ) {
                            showEnhanceSheet = true
                        }
                    }
                },
            )

            // ---- Read Party overlay (batch 4) ----
            val partyState by partyManager.state.collectAsState()
            // Render gate: adult room hidden below ALL tier.
            val partyRoom = partyState.room?.takeIf {
                !it.isAdult || panelShowAdult
            }
            val partyWorkKey = state.manga?.let {
                PanelIdentity.workKey(it.anilistId, it.title)
            }
            val partyMatchesWork = partyRoom != null &&
                partyRoom.kind == PartyLogic.KIND_MANGA &&
                partyRoom.workKey == partyWorkKey
            val partyChapterNumber =
                state.currentChapter?.chapter?.chapter_number?.toDouble()
            // Host: push page/chapter changes as they happen.
            LaunchedEffect(
                partyRoom?.code,
                partyRoom?.syncEnabled,
                state.currentPage,
                state.currentChapter?.chapter?.id,
            ) {
                if (partyMatchesWork && partyManager.canControl(partyRoom) &&
                    partyChapterNumber != null && partyChapterNumber >= 0
                ) {
                    partyManager.pushHostSync(
                        PartySyncState(
                            kind = PartyLogic.KIND_MANGA,
                            chapter = partyChapterNumber,
                            page = (state.currentPage - 1).coerceAtLeast(0),
                        ),
                    )
                }
            }
            // Guest follow: move page within the chapter; a chapter
            // change is surfaced, never silently auto-loaded.
            // Keys include guest chapter id + loaded page count:
            // after loading the host chapter the effect re-runs
            // and applies the host page (moveToPageIndex no-ops
            // until pages exist). Manual page turns do not
            // retrigger, so the guest can look around between
            // host ticks.
            LaunchedEffect(
                partyRoom?.state,
                partyState.followHost,
                partyMatchesWork,
                state.currentChapter?.chapter?.id,
                state.currentChapter?.pages?.size,
                partyState.resyncCounter,
            ) {
                val room = partyRoom ?: return@LaunchedEffect
                if (!partyState.followHost || !room.syncEnabled ||
                    partyManager.canControl(room) ||
                    !partyMatchesWork || partyChapterNumber == null
                ) {
                    return@LaunchedEffect
                }
                // Countdown sync applies at executeAt (server time).
                val executeAt = room.state.executeAt
                val serverNowEst = System.currentTimeMillis() +
                    partyState.clockOffsetMs
                if (executeAt > serverNowEst) {
                    kotlinx.coroutines.delay(
                        (executeAt - serverNowEst).coerceAtMost(5_000L),
                    )
                }
                when (
                    val action = PartyLogic.mangaFollowAction(
                        host = room.state,
                        myChapter = partyChapterNumber,
                        myPage = (state.currentPage - 1).coerceAtLeast(0),
                    )
                ) {
                    is PartyLogic.FollowAction.MoveToPage ->
                        moveToPageIndex(action.page)

                    is PartyLogic.FollowAction.ChapterChanged ->
                        if (room.autoChapterFollow) {
                            viewModel.loadChapterByNumber(action.chapter)
                        }

                    else -> Unit
                }
            }
            val partyNoticeKicked = stringResource(MR.strings.verse_party_notice_kicked)
            val partyNoticeEnded = stringResource(MR.strings.verse_party_notice_ended)
            val partyNoticeExpired = stringResource(MR.strings.verse_party_notice_expired)
            val partyNoticeHostLeft = stringResource(MR.strings.verse_party_notice_host_left)
            val partyNoticeAdult = stringResource(MR.strings.verse_party_adult_blocked)
            val partyNoticeSyncFailed = stringResource(MR.strings.verse_party_sync_failed)
            val partyNoticeChapter = stringResource(
                MR.strings.verse_party_chapter_changed,
                "%1\$s",
            )
            val partyLifecycleOwner = LocalLifecycleOwner.current
            LaunchedEffect(partyLifecycleOwner) {
                partyLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    partyManager.notices.collect { event ->
                        when (event.notice) {
                            PartyNotice.KICKED -> toast(partyNoticeKicked)

                            PartyNotice.ENDED -> toast(partyNoticeEnded)

                            PartyNotice.EXPIRED -> toast(partyNoticeExpired)

                            PartyNotice.HOST_LEFT -> toast(partyNoticeHostLeft)

                            PartyNotice.REACTION -> toast(
                                partyReactionEmoji(event.reaction) + " " + event.displayName,
                            )

                            PartyNotice.CHAPTER_CHANGED -> toast(
                                partyNoticeChapter.replace(
                                    "%1\$s",
                                    formatChapter(event.chapter),
                                ),
                            )

                            PartyNotice.ADULT_BLOCKED -> toast(partyNoticeAdult)

                            PartyNotice.SYNC_FAILED -> toast(partyNoticeSyncFailed)

                            else -> Unit
                        }
                    }
                }
            }
            if (state.menuVisible || partyRoom != null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp, vertical = 84.dp),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    PartyFloatingOverlay(manager = partyManager)
                    PartyBar(
                        manager = partyManager,
                        matchesWork = partyMatchesWork,
                        onOpenLobby = {
                            val manga = state.manga
                            // Resume chip: don't plant a create
                            // context over the saved room.
                            if (manga != null && partyChapterNumber != null &&
                                partyRoom == null &&
                                partyManager.savedRoomCode == null
                            ) {
                                partyManager.pendingCreateContext = PartyCreateContext(
                                    kind = PartyLogic.KIND_MANGA,
                                    workKey = PanelIdentity.workKey(
                                        manga.anilistId,
                                        manga.title,
                                    ),
                                    title = manga.title,
                                    chapter = partyChapterNumber.coerceAtLeast(0.0),
                                    page = (state.currentPage - 1).coerceAtLeast(0),
                                    // Single explicit-hentai
                                    // verdict (see panelIsAdult):
                                    // mature/ecchi/unknown allowed,
                                    // NSFW source alone not adult.
                                    isAdult = panelIsAdult,
                                    myChapter = partyChapterNumber,
                                    myPage = (state.currentPage - 1)
                                        .coerceAtLeast(0),
                                    entryGenres = manga.genre.orEmpty(),
                                    anilistId = manga.anilistId,
                                    sourceId = manga.source,
                                    entryUrl = manga.url,
                                    // Create awaits metadata if
                                    // the verdict has not landed.
                                    metadataSettled =
                                    panelMetadataConfidence != null ||
                                        panelMetadataIsAdult != null,
                                    sourceIsNsfw = panelSourceIsNsfw,
                                    metadataGenres = panelMetadataGenres,
                                    metadataIsAdult =
                                    panelMetadataIsAdult == true,
                                    metadataConfidence =
                                    panelMetadataConfidence ?: 0,
                                )
                            }
                            startActivity(
                                android.content.Intent(
                                    this@ReaderActivity,
                                    MainActivity::class.java,
                                ).apply {
                                    putExtra(MainActivity.EXTRA_PARTY_OPEN, true)
                                    flags = android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP
                                },
                            )
                        },
                        hostChapterMismatch = partyRoom?.takeIf {
                            partyMatchesWork && !partyManager.isHost(it) &&
                                partyState.followHost && it.syncEnabled &&
                                partyChapterNumber != null &&
                                it.state.chapter != partyChapterNumber
                        }?.state?.chapter,
                        onLoadHostChapter = {
                            val hostChapter = partyRoom?.state?.chapter
                            if (hostChapter == null ||
                                !viewModel.loadChapterByNumber(hostChapter)
                            ) {
                                toast(MR.strings.verse_party_error_generic)
                            }
                        },
                        onSearchTitle = { title ->
                            startActivity(
                                android.content.Intent(
                                    this@ReaderActivity,
                                    MainActivity::class.java,
                                ).apply {
                                    action = MainActivity.INTENT_SEARCH
                                    putExtra(MainActivity.INTENT_SEARCH_QUERY, title)
                                    flags = android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP
                                },
                            )
                        },
                    )
                }
            }

            if (showPanelComments && panelController != null) {
                PanelCommentsSheet(
                    controller = panelController,
                    onDismissRequest = {
                        showPanelComments = false
                        panelDialogPage = null
                    },
                    isAdultWork = panelIsAdult,
                )
            }
            if (!panelAdultBlocked) {
                panelShareRequest?.let { shareRequest ->
                    SharePanelSheet(
                        request = shareRequest,
                        onDismissRequest = { panelShareRequest = null },
                    )
                }
            }

            if (showRecapSheet) {
                state.manga?.let { manga ->
                    RecapSheet(
                        input = recapInputFromReader(
                            manga = manga,
                            currentChapterNumber = state.currentChapter?.chapter?.chapter_number?.toDouble(),
                            sourceIsNsfw = panelSourceIsNsfw,
                        ),
                        onDismissRequest = { showRecapSheet = false },
                    )
                }
            }

            val translateQuota by translateManager.quota.collectAsState()
            if (showTranslateDialog) {
                TranslateLanguageDialog(
                    config = translateConfig,
                    chaptersRemaining = translateQuota.chaptersRemaining,
                    onSelectLanguage = { lang ->
                        translateManager.setTargetLang(lang)
                        if (!translateManager.config.value.enabled) toggleTranslate()
                    },
                    onSelectStyle = translateManager::setStyle,
                    onDismissRequest = { showTranslateDialog = false },
                )
            }

            if (showEnhanceSheet) {
                state.manga?.let { manga ->
                    EnhanceSheet(
                        manager = enhanceManager,
                        queueManager = enhanceQueueManager,
                        adultBlocked = panelAdultBlocked,
                        isAdultWork = panelIsAdult,
                        adultAllowed = panelShowAdult,
                        workGenres = (manga.genre.orEmpty() + panelMetadataGenres).distinct(),
                        mangaId = manga.id,
                        sourceId = manga.source,
                        workTitle = manga.title,
                        coverUrl = manga.thumbnailUrl,
                        currentChapterId = state.currentChapter?.chapter?.id ?: -1L,
                        currentPageBytes = enhancePageBytes,
                        onDismiss = { showEnhanceSheet = false },
                    )
                }
            }

            val dailyLimitResetAt by translateDailyLimitResetAt.collectAsState()
            if (dailyLimitResetAt > 0L) {
                val resetText = if (dailyLimitResetAt > 1L) {
                    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                        .format(Date(dailyLimitResetAt))
                } else {
                    ""
                }
                AlertDialog(
                    onDismissRequest = { translateDailyLimitResetAt.value = 0L },
                    title = {
                        Text(stringResource(MR.strings.verse_translate_daily_limit_title))
                    },
                    text = {
                        Text(
                            stringResource(
                                MR.strings.verse_translate_daily_limit_body,
                                translateQuota.dailyLimit,
                                resetText,
                            ),
                        )
                    },
                    confirmButton = {
                        Button(onClick = { translateDailyLimitResetAt.value = 0L }) {
                            Text(stringResource(MR.strings.action_ok))
                        }
                    },
                )
            }

            val hintSeen by readerPreferences.readerModeHintSeen().collectAsState()
            if (!hintSeen) {
                Box(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 24.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        tonalElevation = 6.dp,
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = stringResource(MR.strings.verse_reader_mode_tip),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Button(
                                    onClick = {
                                        readerPreferences.readerModeHintSeen().set(true)
                                        viewModel.openSettingsDialog()
                                    },
                                ) {
                                    Text(stringResource(MR.strings.verse_reader_mode_tip_settings))
                                }
                                TextButton(
                                    onClick = {
                                        readerPreferences.readerModeHintSeen().set(true)
                                    },
                                ) {
                                    Text(stringResource(MR.strings.verse_reader_mode_tip_dismiss))
                                }
                            }
                        }
                    }
                }
            }

            if (flashOnPageChange) {
                DisplayRefreshHost(
                    hostState = displayRefreshHost,
                )
            }

            val onDismissRequest = viewModel::closeDialog
            when (state.dialog) {
                is ReaderViewModel.Dialog.Loading -> {
                    AlertDialog(
                        onDismissRequest = {},
                        confirmButton = {},
                        text = {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CircularProgressIndicator()
                                Text(stringResource(MR.strings.loading))
                            }
                        },
                    )
                }

                is ReaderViewModel.Dialog.Settings -> {
                    ReaderSettingsDialog(
                        onDismissRequest = onDismissRequest,
                        onShowMenus = { setMenuVisibility(true) },
                        onHideMenus = { setMenuVisibility(false) },
                        screenModel = settingsScreenModel,
                    )
                }

                is ReaderViewModel.Dialog.ReadingModeSelect -> {
                    ReadingModeSelectDialog(
                        onDismissRequest = onDismissRequest,
                        screenModel = settingsScreenModel,
                        onChange = { stringRes ->
                            menuToggleToast?.cancel()
                            if (!readerPreferences.showReadingMode().get()) {
                                menuToggleToast = toast(stringRes)
                            }
                        },
                    )
                }

                is ReaderViewModel.Dialog.OrientationModeSelect -> {
                    OrientationSelectDialog(
                        onDismissRequest = onDismissRequest,
                        screenModel = settingsScreenModel,
                        onChange = { stringRes ->
                            menuToggleToast?.cancel()
                            menuToggleToast = toast(stringRes)
                        },
                    )
                }

                is ReaderViewModel.Dialog.PageActions -> {
                    val dialogPage =
                        (state.dialog as? ReaderViewModel.Dialog.PageActions)?.page
                    // Count is for the current page/chapter only;
                    // an adjacent chapter's page hides it rather
                    // than showing the wrong thread's count.
                    val dialogCommentsCount = if (
                        dialogPage != null &&
                        dialogPage.index == state.currentPage - 1 &&
                        dialogPage.chapter.chapter.id ==
                        state.currentChapter?.chapter?.id
                    ) {
                        panelCommentsCount
                    } else {
                        null
                    }
                    ReaderPageActionsDialog(
                        onDismissRequest = onDismissRequest,
                        onSetAsCover = viewModel::setAsCover,
                        onShare = { copyToClipboard ->
                            // Raw page share/copy follows the same
                            // single explicit-hentai gate as the card.
                            if (panelAdultBlocked) {
                                toast(MR.strings.verse_panel_adult_gate)
                            } else {
                                viewModel.shareImage(copyToClipboard)
                            }
                        },
                        onSave = viewModel::saveImage,
                        commentsCount = dialogCommentsCount,
                        onSharePanel = {
                            // Share entry follows the same adult
                            // gate as comments when adult-hidden.
                            if (panelAdultBlocked) {
                                toast(MR.strings.verse_panel_adult_gate)
                            } else {
                                val page =
                                    (state.dialog as? ReaderViewModel.Dialog.PageActions)?.page
                                if (page != null) {
                                    panelScope.launch {
                                        panelShareRequest = preparePanelShare(page)
                                    }
                                }
                            }
                        },
                        onOpenComments = {
                            panelDialogPage =
                                (state.dialog as? ReaderViewModel.Dialog.PageActions)?.page
                            showPanelComments = true
                        },
                    )
                }

                null -> {}
            }
        }

        val toolbarColor = ColorUtils.setAlphaComponent(
            SurfaceColors.SURFACE_2.getColor(this),
            if (isNightMode()) 230 else 242, // 90% dark 95% light
        )
        @Suppress("DEPRECATION")
        window.statusBarColor = toolbarColor
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            @Suppress("DEPRECATION")
            window.navigationBarColor = toolbarColor
        }

        // Set initial visibility
        setMenuVisibility(viewModel.state.value.menuVisible)
    }

    /**
     * Sets the visibility of the menu according to [visible].
     */
    private fun setMenuVisibility(visible: Boolean) {
        viewModel.showMenus(visible)
        if (visible) {
            windowInsetsController.show(WindowInsetsCompat.Type.systemBars())
            window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        } else {
            if (readerPreferences.fullscreen().get()) {
                windowInsetsController.hide(WindowInsetsCompat.Type.systemBars())
                windowInsetsController.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        }
    }

    /**
     * Called from the presenter when a manga is ready. Used to instantiate the appropriate viewer.
     */
    private fun updateViewer() {
        val prevViewer = viewModel.state.value.viewer
        val newViewer = ReadingMode.toViewer(viewModel.getMangaReadingMode(), this)

        if (window.sharedElementEnterTransition is MaterialContainerTransform) {
            // Wait until transition is complete to avoid crash on API 26
            window.sharedElementEnterTransition.doOnEnd {
                setOrientation(viewModel.getMangaOrientation())
            }
        } else {
            setOrientation(viewModel.getMangaOrientation())
        }

        // Destroy previous viewer if there was one
        if (prevViewer != null) {
            prevViewer.destroy()
            binding.viewerContainer.removeAllViews()
        }
        viewModel.onViewerLoaded(newViewer)
        updateViewerInset(readerPreferences.fullscreen().get())
        binding.viewerContainer.addView(newViewer.getView())

        if (readerPreferences.showReadingMode().get()) {
            showReadingModeToast(viewModel.getMangaReadingMode())
        }

        loadingIndicator = ReaderProgressIndicator(this)
        binding.readerContainer.addView(loadingIndicator)

        startPostponedEnterTransition()
    }

    private fun openMangaScreen() {
        viewModel.manga?.id?.let { id ->
            startActivity(
                Intent(this, MainActivity::class.java).apply {
                    action = Constants.SHORTCUT_MANGA
                    putExtra(Constants.MANGA_EXTRA, id)
                    addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                },
            )
        }
    }

    private fun showReadingModeToast(mode: Int) {
        try {
            readingModeToast?.cancel()
            readingModeToast = toast(ReadingMode.fromPreference(mode).stringRes)
        } catch (e: ArrayIndexOutOfBoundsException) {
            logcat(LogPriority.ERROR) { "Unknown reading mode: $mode" }
        }
    }

    /**
     * Called from the presenter whenever a new [viewerChapters] have been set. It delegates the
     * method to the current viewer, but also set the subtitle on the toolbar, and
     * hides or disables the reader prev/next buttons if there's a prev or next chapter
     */
    @SuppressLint("RestrictedApi")
    private fun setChapters(viewerChapters: ViewerChapters) {
        binding.readerContainer.removeView(loadingIndicator)
        viewModel.state.value.viewer?.setChapters(viewerChapters)
    }

    /**
     * Called from the presenter if the initial load couldn't load the pages of the chapter. In
     * this case the activity is closed and a toast is shown to the user.
     */
    private fun setInitialChapterError(error: Throwable) {
        logcat(LogPriority.ERROR, error)
        finish()
        // Never show raw extension English (e.g. "Unsupported
        // encryption protocol version: 17" when a source changed
        // its page protection): explain in the app language and
        // point to updating the source / another source.
        val chain = generateSequence(error) { it.cause }
            .joinToString(" ") { it.message.orEmpty() }
        if (chain.contains("encryption", ignoreCase = true)) {
            toast(MR.strings.verse_work_source_incompatible)
        } else {
            toast(MR.strings.unknown_error)
        }
    }

    /**
     * Called from the presenter whenever it's loading the next or previous chapter. It shows or
     * dismisses a non-cancellable dialog to prevent user interaction according to the value of
     * [show]. This is only used when the next/previous buttons on the toolbar are clicked; the
     * other cases are handled with chapter transitions on the viewers and chapter preloading.
     */
    private fun setProgressDialog(show: Boolean) {
        if (show) {
            viewModel.showLoadingDialog()
        } else {
            viewModel.closeDialog()
        }
    }

    /**
     * Moves the viewer to the given page [index]. It does nothing if the viewer is null or the
     * page is not found.
     */
    private fun moveToPageIndex(index: Int) {
        val viewer = viewModel.state.value.viewer ?: return
        val currentChapter = viewModel.state.value.currentChapter ?: return
        val page = currentChapter.pages?.getOrNull(index) ?: return
        viewer.moveToPage(page)
    }

    /**
     * Tells the presenter to load the next chapter and mark it as active. The progress dialog
     * should be automatically shown.
     */
    private fun loadNextChapter() {
        lifecycleScope.launch {
            viewModel.loadNextChapter()
            moveToPageIndex(0)
        }
    }

    /**
     * Tells the presenter to load the previous chapter and mark it as active. The progress dialog
     * should be automatically shown.
     */
    private fun loadPreviousChapter() {
        lifecycleScope.launch {
            viewModel.loadPreviousChapter()
            moveToPageIndex(0)
        }
    }

    /**
     * Called from the viewer whenever a [page] is marked as active. It updates the values of the
     * bottom menu and delegates the change to the presenter.
     */
    fun onPageSelected(page: ReaderPage) {
        viewModel.onPageSelected(page)
        page.chapter.pages?.let { prefetchTranslate(it, fromIndex = page.index) }
    }

    /**
     * Called from the viewer whenever a [page] is long clicked. A bottom sheet with a list of
     * actions to perform is shown.
     */
    fun onPageLongTap(page: ReaderPage) {
        viewModel.openPageDialog(page)
    }

    /**
     * Called from the viewer when the given [chapter] should be preloaded. It should be called when
     * the viewer is reaching the beginning or end of a chapter or the transition page is active.
     */
    fun requestPreloadChapter(chapter: ReaderChapter) {
        lifecycleScope.launchIO { viewModel.preload(chapter) }
    }

    /**
     * Called from the viewer to toggle the visibility of the menu. It's implemented on the
     * viewer because each one implements its own touch and key events.
     */
    fun toggleMenu() {
        setMenuVisibility(!viewModel.state.value.menuVisible)
    }

    /**
     * Called from the viewer to show the menu.
     */
    fun showMenu() {
        if (!viewModel.state.value.menuVisible) {
            setMenuVisibility(true)
        }
    }

    /**
     * Called from the viewer to hide the menu.
     */
    fun hideMenu() {
        if (viewModel.state.value.menuVisible) {
            setMenuVisibility(false)
        }
    }

    /**
     * Called from the presenter when a page is ready to be shared. It shows Android's default
     * sharing tool.
     */
    private fun onShareImageResult(uri: Uri, page: ReaderPage) {
        // Verdict may have landed while the image was prepared.
        if (readerExplicitAdultBlocked) {
            toast(MR.strings.verse_panel_adult_gate)
            return
        }
        val manga = viewModel.manga ?: return
        val chapter = page.chapter.chapter

        val intent = uri.toShareIntent(
            context = applicationContext,
            message = stringResource(MR.strings.share_page_info, manga.title, chapter.name, page.number),
        )
        startActivity(Intent.createChooser(intent, stringResource(MR.strings.action_share)))
    }

    private fun onCopyImageResult(uri: Uri) {
        if (readerExplicitAdultBlocked) {
            toast(MR.strings.verse_panel_adult_gate)
            return
        }
        val clipboardManager = applicationContext.getSystemService<ClipboardManager>() ?: return
        val clipData = ClipData.newUri(applicationContext.contentResolver, "", uri)
        clipboardManager.setPrimaryClip(clipData)
    }

    /**
     * Called from the presenter when a page is saved or fails. It shows a message or logs the
     * event depending on the [result].
     */
    private fun onSaveImageResult(result: ReaderViewModel.SaveImageResult) {
        when (result) {
            is ReaderViewModel.SaveImageResult.Success -> {
                toast(MR.strings.picture_saved)
            }

            is ReaderViewModel.SaveImageResult.Error -> {
                logcat(LogPriority.ERROR, result.error)
            }
        }
    }

    /**
     * Called from the presenter when a page is set as cover or fails. It shows a different message
     * depending on the [result].
     */
    private fun onSetAsCoverResult(result: ReaderViewModel.SetAsCoverResult) {
        toast(
            when (result) {
                Success -> MR.strings.cover_updated
                AddToLibraryFirst -> MR.strings.notification_first_add_to_library
                Error -> MR.strings.notification_cover_update_failed
            },
        )
    }

    /**
     * Forces the user preferred [orientation] on the activity.
     */
    private fun setOrientation(orientation: Int) {
        val newOrientation = ReaderOrientation.fromPreference(orientation)
        if (newOrientation.flag != requestedOrientation) {
            requestedOrientation = newOrientation.flag
        }
    }

    /**
     * Updates viewer inset depending on fullscreen reader preferences.
     */
    private var insetView: View? = null
    private var insetInitialPadding: IntArray? = null

    private fun updateViewerInset(fullscreen: Boolean) {
        val view = viewModel.state.value.viewer?.getView() ?: return
        if (insetView !== view) {
            insetView = view
            insetInitialPadding = intArrayOf(
                view.paddingLeft,
                view.paddingTop,
                view.paddingRight,
                view.paddingBottom,
            )
        }
        val initial = insetInitialPadding ?: return
        // Pads the viewer by the status and navigation bars unless
        // fullscreen; the view's own padding is always preserved
        // and the insets are left unconsumed for child views.
        ViewCompat.setOnApplyWindowInsetsListener(view) { v, insets ->
            if (fullscreen) {
                v.setPadding(initial[0], initial[1], initial[2], initial[3])
            } else {
                val bars = insets.getInsets(
                    WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.navigationBars(),
                )
                v.setPadding(
                    initial[0] + bars.left,
                    initial[1] + bars.top,
                    initial[2] + bars.right,
                    initial[3] + bars.bottom,
                )
            }
            insets
        }
        ViewCompat.requestApplyInsets(view)
    }

    /**
     * Class that handles the user preferences of the reader.
     */
    private inner class ReaderConfig {

        private fun getCombinedPaint(grayscale: Boolean, invertedColors: Boolean): Paint {
            return Paint().apply {
                colorFilter = ColorMatrixColorFilter(
                    ColorMatrix().apply {
                        if (grayscale) {
                            setSaturation(0f)
                        }
                        if (invertedColors) {
                            postConcat(
                                ColorMatrix(
                                    floatArrayOf(
                                        -1f, 0f, 0f, 0f, 255f,
                                        0f, -1f, 0f, 0f, 255f,
                                        0f, 0f, -1f, 0f, 255f,
                                        0f, 0f, 0f, 1f, 0f,
                                    ),
                                ),
                            )
                        }
                    },
                )
            }
        }

        private val grayBackgroundColor = Color.rgb(0x20, 0x21, 0x25)

        /*
         * Initializes the reader subscriptions.
         */
        init {
            readerPreferences.readerTheme().changes()
                .onEach { theme ->
                    binding.readerContainer.setBackgroundColor(
                        when (theme) {
                            0 -> Color.WHITE
                            2 -> grayBackgroundColor
                            3 -> automaticBackgroundColor()
                            else -> Color.BLACK
                        },
                    )
                }
                .launchIn(lifecycleScope)

            preferences.displayProfile().changes()
                .onEach { setDisplayProfile(it) }
                .launchIn(lifecycleScope)

            readerPreferences.cutoutShort().changes()
                .onEach(::setCutoutShort)
                .launchIn(lifecycleScope)

            readerPreferences.keepScreenOn().changes()
                .onEach(::setKeepScreenOn)
                .launchIn(lifecycleScope)

            readerPreferences.customBrightness().changes()
                .onEach(::setCustomBrightness)
                .launchIn(lifecycleScope)

            merge(readerPreferences.grayscale().changes(), readerPreferences.invertedColors().changes())
                .onEach { setLayerPaint(readerPreferences.grayscale().get(), readerPreferences.invertedColors().get()) }
                .launchIn(lifecycleScope)

            readerPreferences.fullscreen().changes()
                .onEach {
                    WindowCompat.setDecorFitsSystemWindows(window, !it)
                    updateViewerInset(it)
                }
                .launchIn(lifecycleScope)
        }

        /**
         * Picks background color for [ReaderActivity] based on light/dark theme preference
         */
        private fun automaticBackgroundColor(): Int {
            return if (baseContext.isNightMode()) {
                grayBackgroundColor
            } else {
                Color.WHITE
            }
        }

        /**
         * Sets the display profile to [path].
         */
        private fun setDisplayProfile(path: String) {
            val file = UniFile.fromUri(baseContext, path.toUri())
            if (file != null && file.exists()) {
                val inputStream = file.openInputStream()
                val outputStream = ByteArrayOutputStream()
                inputStream.use { input ->
                    outputStream.use { output ->
                        input.copyTo(output)
                    }
                }
                val data = outputStream.toByteArray()
                SubsamplingScaleImageView.setDisplayProfile(data)
                TachiyomiImageDecoder.displayProfile = data
            }
        }

        private fun setCutoutShort(enabled: Boolean) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return

            window.attributes.layoutInDisplayCutoutMode = when (enabled) {
                true -> WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                false -> WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER
            }

            // Trigger relayout
            setMenuVisibility(viewModel.state.value.menuVisible)
        }

        /**
         * Sets the keep screen on mode according to [enabled].
         */
        private fun setKeepScreenOn(enabled: Boolean) {
            if (enabled) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }

        /**
         * Sets the custom brightness overlay according to [enabled].
         */
        private fun setCustomBrightness(enabled: Boolean) {
            if (enabled) {
                readerPreferences.customBrightnessValue().changes()
                    .sample(100)
                    .onEach(::setCustomBrightnessValue)
                    .launchIn(lifecycleScope)
            } else {
                setCustomBrightnessValue(0)
            }
        }

        /**
         * Sets the brightness of the screen. Range is [-75, 100].
         * From -75 to -1 a semi-transparent black view is overlaid with the minimum brightness.
         * From 1 to 100 it sets that value as brightness.
         * 0 sets system brightness and hides the overlay.
         */
        private fun setCustomBrightnessValue(value: Int) {
            // Calculate and set reader brightness.
            val readerBrightness = when {
                value > 0 -> {
                    value / 100f
                }

                value < 0 -> {
                    0.01f
                }

                else -> WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            }
            window.attributes = window.attributes.apply { screenBrightness = readerBrightness }

            viewModel.setBrightnessOverlayValue(value)
        }
        private fun setLayerPaint(grayscale: Boolean, invertedColors: Boolean) {
            val paint = if (grayscale || invertedColors) getCombinedPaint(grayscale, invertedColors) else null
            binding.viewerContainer.setLayerType(LAYER_TYPE_HARDWARE, paint)
        }
    }
}
