package eu.kanade.tachiyomi.ui.reader.viewer.pager

import android.annotation.SuppressLint
import android.content.Context
import android.view.Gravity
import android.view.LayoutInflater
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import androidx.core.view.isVisible
import eu.kanade.tachiyomi.databinding.ReaderErrorBinding
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.ui.reader.model.InsertPage
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.translate.TranslateChipTicker
import eu.kanade.tachiyomi.ui.reader.translate.TranslateOutcome
import eu.kanade.tachiyomi.ui.reader.translate.createTranslateChip
import eu.kanade.tachiyomi.ui.reader.translate.translateChapterKey
import eu.kanade.tachiyomi.ui.reader.viewer.ReaderPageImageView
import eu.kanade.tachiyomi.ui.reader.viewer.ReaderProgressIndicator
import eu.kanade.tachiyomi.util.system.dpToPx
import eu.kanade.tachiyomi.widget.ViewPagerAdapter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import logcat.LogPriority
import okio.Buffer
import okio.BufferedSource
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.lang.withUIContext
import tachiyomi.core.common.util.system.ImageUtil
import tachiyomi.core.common.util.system.logcat
import java.util.concurrent.atomic.AtomicInteger

/**
 * View of the ViewPager that contains a page of a chapter.
 */
@SuppressLint("ViewConstructor")
class PagerPageHolder(
    readerThemedContext: Context,
    val viewer: PagerViewer,
    val page: ReaderPage,
) : ReaderPageImageView(readerThemedContext), ViewPagerAdapter.PositionableView {

    /**
     * Item that identifies this view. Needed by the adapter to not recreate views.
     */
    override val item
        get() = page

    /**
     * Loading progress bar to indicate the current progress.
     */
    private var progressIndicator: ReaderProgressIndicator? = null // = ReaderProgressIndicator(readerThemedContext)

    /**
     * Error layout to show when the image fails to load.
     */
    private var errorLayout: ReaderErrorBinding? = null

    private val scope = MainScope()

    /**
     * Job for loading the page and processing changes to the page's status.
     */
    private var loadJob: Job? = null

    private var translateConfigJob: Job? = null
    private var translateRefreshJob: Job? = null

    /**
     * Paint generation: every setImage run and every config change /
     * detach bumps it, so a slow load or translation resolving late can
     * never paint over a newer config, language or page state.
     */
    private val paintGeneration = AtomicInteger(0)
    private val translateChip = createTranslateChip(readerThemedContext)
    private val translateChipTicker by lazy {
        TranslateChipTicker(translateChip, viewer.activity.translateManager)
    }

    init {
        addView(
            translateChip,
            FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
                gravity = Gravity.TOP or Gravity.START
                topMargin = 12.dpToPx
                marginStart = 12.dpToPx
            },
        )
        loadJob = scope.launch { loadPageAndProcessStatus() }
        // Re-render when translation is toggled or language/style changes.
        translateConfigJob = scope.launch {
            viewer.activity.translateManager.config.drop(1).collect {
                // Invalidate any in-flight paint for the old config at
                // once, before the refresh below even starts.
                paintGeneration.incrementAndGet()
                if (page.status is Page.State.Ready) {
                    translateRefreshJob?.cancel()
                    translateRefreshJob = scope.launch { setImage() }
                }
            }
        }
    }

    /**
     * Called when this view is detached from the window. Unsubscribes any active subscription.
     */
    @SuppressLint("ClickableViewAccessibility")
    override fun onDetachedFromWindow() {
        paintGeneration.incrementAndGet()
        super.onDetachedFromWindow()
        loadJob?.cancel()
        loadJob = null
        translateConfigJob?.cancel()
        translateConfigJob = null
        translateRefreshJob?.cancel()
        translateRefreshJob = null
        translateChipTicker.stop()
        translateChip.isVisible = false
    }

    private fun initProgressIndicator() {
        if (progressIndicator == null) {
            progressIndicator = ReaderProgressIndicator(context)
            addView(progressIndicator)
        }
    }

    /**
     * Loads the page and processes changes to the page's status.
     *
     * Returns immediately if the page has no PageLoader.
     * Otherwise, this function does not return. It will continue to process status changes until
     * the Job is cancelled.
     */
    private suspend fun loadPageAndProcessStatus() {
        val loader = page.chapter.pageLoader ?: return

        supervisorScope {
            launchIO {
                loader.loadPage(page)
            }
            page.statusFlow.collectLatest { state ->
                when (state) {
                    Page.State.Queue -> setQueued()

                    Page.State.LoadPage -> setLoading()

                    Page.State.DownloadImage -> {
                        setDownloading()
                        page.progressFlow.collectLatest { value ->
                            progressIndicator?.setProgress(value)
                        }
                    }

                    Page.State.Ready -> setImage()

                    is Page.State.Error -> setError()
                }
            }
        }
    }

    /**
     * Called when the page is queued.
     */
    private fun setQueued() {
        initProgressIndicator()
        progressIndicator?.show()
        removeErrorLayout()
    }

    /**
     * Called when the page is loading.
     */
    private fun setLoading() {
        initProgressIndicator()
        progressIndicator?.show()
        removeErrorLayout()
    }

    /**
     * Called when the page is downloading.
     */
    private fun setDownloading() {
        initProgressIndicator()
        progressIndicator?.show()
        removeErrorLayout()
    }

    /**
     * Called when the page is ready.
     *
     * With translation off this is the original streaming path: the
     * processed source goes straight to the image view, with no
     * full-page byte-array copy. With translation on, the original page
     * paints immediately and the translated rendering swaps in when it
     * resolves; every paint is generation-guarded so a stale load or
     * translation can never overwrite a newer config/language.
     */
    private suspend fun setImage() {
        progressIndicator?.setProgress(0)

        val streamFn = page.stream ?: return

        val translateManager = viewer.activity.translateManager
        val translateConfig = translateManager.config.value
        val generation = paintGeneration.incrementAndGet()
        fun isCurrent(): Boolean =
            paintGeneration.get() == generation &&
                translateManager.config.value == translateConfig

        fun readerConfig() = Config(
            zoomDuration = viewer.config.doubleTapAnimDuration,
            minimumScaleType = viewer.config.imageScaleType,
            cropBorders = viewer.config.imageCropBorders,
            zoomStartPosition = viewer.config.imageZoomType,
            landscapeZoom = viewer.config.landscapeZoom,
        )

        try {
            if (!translateConfig.enabled) {
                val (source, isAnimated, background) = withIOContext {
                    val source = streamFn().use { process(item, Buffer().readFrom(it)) }
                    val isAnimated = ImageUtil.isAnimatedAndSupported(source)
                    val background = if (!isAnimated && viewer.config.automaticBackground) {
                        ImageUtil.chooseBackground(context, source.peek().inputStream())
                    } else {
                        null
                    }
                    Triple(source, isAnimated, background)
                }
                if (!isCurrent()) return
                withUIContext {
                    if (!isCurrent()) return@withUIContext
                    setImage(source, isAnimated, readerConfig())
                    if (!isAnimated) {
                        pageBackground = background
                    }
                    removeErrorLayout()
                }
                return
            }

            // Translation on: bytes are needed for hashing/rendering.
            // Decode, SHA-256 cache check and background choice all run
            // on IO, never on the main thread.
            val loaded = withIOContext {
                val source = streamFn().use { process(item, Buffer().readFrom(it)) }
                val bytes = source.readByteArray()
                val isAnimated = ImageUtil.isAnimatedAndSupported(Buffer().write(bytes))
                val background = if (!isAnimated && viewer.config.automaticBackground) {
                    ImageUtil.chooseBackground(context, Buffer().write(bytes).peek().inputStream())
                } else {
                    null
                }
                LoadedPage(
                    bytes = bytes,
                    isAnimated = isAnimated,
                    background = background,
                    cached = !isAnimated && translateManager.isCached(bytes),
                )
            }
            if (!isCurrent()) return

            // Original page first: the user reads while translation
            // resolves instead of staring at a spinner.
            withUIContext {
                if (!isCurrent()) return@withUIContext
                setImage(Buffer().write(loaded.bytes), loaded.isAnimated, readerConfig())
                if (!loaded.isAnimated) {
                    pageBackground = loaded.background
                }
                removeErrorLayout()
            }
            if (loaded.isAnimated) return

            if (!loaded.cached && isCurrent()) {
                translateChip.bringToFront()
                translateChip.isVisible = true
                translateChipTicker.start(scope, page.translateChapterKey())
            }
            try {
                val outcome = withIOContext {
                    translateManager.renderTranslated(
                        chapterKey = page.translateChapterKey(),
                        pageIndex = page.index,
                        imageBytes = loaded.bytes,
                        workTitle = viewer.activity.translateWorkTitle(),
                        totalPages = page.chapter.pages?.size ?: 0,
                        sourceLang = viewer.activity.translateSourceLang(),
                    )
                }
                if (outcome is TranslateOutcome.Rendered && isCurrent()) {
                    withUIContext {
                        if (!isCurrent()) return@withUIContext
                        setImage(Buffer().write(outcome.bytes), false, readerConfig())
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // The original is already on screen; a translation
                // failure must not turn a readable page into an error.
                logcat(LogPriority.ERROR, e)
            } finally {
                // Only the current generation owns the chip; a stale
                // run must not hide a newer run's indicator.
                if (isCurrent()) {
                    translateChipTicker.stop()
                    translateChip.isVisible = false
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (!isCurrent()) return
            logcat(LogPriority.ERROR, e)
            page.status = Page.State.Error(e)
            withUIContext {
                if (isCurrent()) setError()
            }
        }
    }

    private class LoadedPage(
        val bytes: ByteArray,
        val isAnimated: Boolean,
        val background: android.graphics.drawable.Drawable?,
        val cached: Boolean,
    )

    private fun process(page: ReaderPage, imageSource: BufferedSource): BufferedSource {
        if (viewer.config.dualPageRotateToFit) {
            return rotateDualPage(imageSource)
        }

        if (!viewer.config.dualPageSplit) {
            return imageSource
        }

        if (page is InsertPage) {
            return splitInHalf(imageSource)
        }

        val isDoublePage = ImageUtil.isWideImage(imageSource)
        if (!isDoublePage) {
            return imageSource
        }

        onPageSplit(page)

        return splitInHalf(imageSource)
    }

    private fun rotateDualPage(imageSource: BufferedSource): BufferedSource {
        val isDoublePage = ImageUtil.isWideImage(imageSource)
        return if (isDoublePage) {
            val rotation = if (viewer.config.dualPageRotateToFitInvert) -90f else 90f
            ImageUtil.rotateImage(imageSource, rotation)
        } else {
            imageSource
        }
    }

    private fun splitInHalf(imageSource: BufferedSource): BufferedSource {
        var side = when {
            viewer is L2RPagerViewer && page is InsertPage -> ImageUtil.Side.RIGHT
            viewer !is L2RPagerViewer && page is InsertPage -> ImageUtil.Side.LEFT
            viewer is L2RPagerViewer && page !is InsertPage -> ImageUtil.Side.LEFT
            viewer !is L2RPagerViewer && page !is InsertPage -> ImageUtil.Side.RIGHT
            else -> error("We should choose a side!")
        }

        if (viewer.config.dualPageInvert) {
            side = when (side) {
                ImageUtil.Side.RIGHT -> ImageUtil.Side.LEFT
                ImageUtil.Side.LEFT -> ImageUtil.Side.RIGHT
            }
        }

        return ImageUtil.splitInHalf(imageSource, side)
    }

    private fun onPageSplit(page: ReaderPage) {
        val newPage = InsertPage(page)
        viewer.onPageSplit(page, newPage)
    }

    /**
     * Called when the page has an error.
     */
    private fun setError() {
        progressIndicator?.hide()
        showErrorLayout()
    }

    override fun onImageLoaded() {
        super.onImageLoaded()
        progressIndicator?.hide()
    }

    /**
     * Called when an image fails to decode.
     */
    override fun onImageLoadError() {
        super.onImageLoadError()
        if (page.status is Page.State.Ready) {
            page.status = Page.State.Error(IllegalStateException("Failed to decode page image"))
        }
        setError()
    }

    /**
     * Called when an image is zoomed in/out.
     */
    override fun onScaleChanged(newScale: Float) {
        super.onScaleChanged(newScale)
        viewer.activity.hideMenu()
    }

    private fun showErrorLayout(): ReaderErrorBinding {
        if (errorLayout == null) {
            errorLayout = ReaderErrorBinding.inflate(LayoutInflater.from(context), this, true)
            errorLayout?.actionRetry?.viewer = viewer
            errorLayout?.actionRetry?.setOnClickListener {
                page.chapter.pageLoader?.retryPage(page)
            }
        }

        errorLayout?.root?.isVisible = true
        return errorLayout!!
    }

    /**
     * Removes the decode error layout from the holder, if found.
     */
    private fun removeErrorLayout() {
        errorLayout?.root?.isVisible = false
        errorLayout = null
    }
}
