package eu.kanade.tachiyomi.ui.reader.viewer.webtoon

import android.content.res.Resources
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updateMargins
import com.davemorrissey.labs.subscaleview.SubsamplingScaleImageView
import eu.kanade.tachiyomi.databinding.ReaderErrorBinding
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.translate.TranslateChipTicker
import eu.kanade.tachiyomi.ui.reader.translate.TranslateOutcome
import eu.kanade.tachiyomi.ui.reader.translate.createTranslateChip
import eu.kanade.tachiyomi.ui.reader.translate.translateChapterKey
import eu.kanade.tachiyomi.ui.reader.viewer.ReaderPageImageView
import eu.kanade.tachiyomi.ui.reader.viewer.ReaderProgressIndicator
import eu.kanade.tachiyomi.util.system.dpToPx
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
 * Holder of the webtoon reader for a single page of a chapter.
 *
 * @param frame the root view for this holder.
 * @param viewer the webtoon viewer.
 * @constructor creates a new webtoon holder.
 */
class WebtoonPageHolder(
    private val frame: ReaderPageImageView,
    viewer: WebtoonViewer,
) : WebtoonBaseHolder(frame, viewer) {

    /**
     * Loading progress bar to indicate the current progress.
     */
    private val progressIndicator = createProgressIndicator()

    /**
     * Progress bar container. Needed to keep a minimum height size of the holder, otherwise the
     * adapter would create more views to fill the screen, which is not wanted.
     */
    private lateinit var progressContainer: ViewGroup

    /**
     * Error layout to show when the image fails to load.
     */
    private var errorLayout: ReaderErrorBinding? = null

    /**
     * Getter to retrieve the height of the recycler view.
     */
    private val parentHeight
        get() = viewer.recycler.height

    /**
     * Page of a chapter.
     */
    private var page: ReaderPage? = null

    private val scope = MainScope()

    /**
     * Job for loading the page.
     */
    private var loadJob: Job? = null

    private var translateConfigJob: Job? = null
    private var translateRefreshJob: Job? = null

    /**
     * Paint generation: every bind/recycle, config change and setImage
     * run bumps it, so a slow load or translation resolving late can
     * never paint over a newer page, config or language.
     */
    private val paintGeneration = AtomicInteger(0)
    private val translateChip = createTranslateChip(context)
    private val translateChipTicker by lazy {
        TranslateChipTicker(translateChip, viewer.activity.translateManager)
    }

    init {
        frame.addView(
            translateChip,
            FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
                gravity = android.view.Gravity.TOP or android.view.Gravity.START
                topMargin = 12.dpToPx
                marginStart = 12.dpToPx
            },
        )
        refreshLayoutParams()

        frame.onImageLoaded = { onImageDecoded() }
        frame.onImageLoadError = {
            // Record the decode failure on the page itself: status stayed
            // Ready before, so progress marked it read and retry was dropped.
            page?.takeIf { it.status is Page.State.Ready }?.status =
                Page.State.Error(IllegalStateException("Failed to decode page image"))
            setError()
        }
        frame.onScaleChanged = { viewer.activity.hideMenu() }
    }

    /**
     * Binds the given [page] with this view holder, subscribing to its state.
     */
    fun bind(page: ReaderPage) {
        paintGeneration.incrementAndGet()
        this.page = page
        loadJob?.cancel()
        loadJob = scope.launch { loadPageAndProcessStatus() }
        // Re-render this page when translation is toggled or its
        // language/style changes; drop(1) skips the current value,
        // which the initial load already applies.
        translateConfigJob?.cancel()
        translateConfigJob = scope.launch {
            viewer.activity.translateManager.config.drop(1).collect {
                // Invalidate any in-flight paint for the old config at
                // once, before the refresh below even starts.
                paintGeneration.incrementAndGet()
                if (this@WebtoonPageHolder.page?.status is Page.State.Ready) {
                    translateRefreshJob?.cancel()
                    translateRefreshJob = scope.launch { setImage() }
                }
            }
        }
        refreshLayoutParams()
    }

    private fun refreshLayoutParams() {
        frame.layoutParams = FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            if (!viewer.isContinuous) {
                bottomMargin = 15.dpToPx
            }

            val margin = Resources.getSystem().displayMetrics.widthPixels * (viewer.config.sidePadding / 100f)
            marginEnd = margin.toInt()
            marginStart = margin.toInt()
        }
    }

    /**
     * Called when the view is recycled and added to the view pool.
     */
    override fun recycle() {
        paintGeneration.incrementAndGet()
        loadJob?.cancel()
        loadJob = null
        translateConfigJob?.cancel()
        translateConfigJob = null
        translateRefreshJob?.cancel()
        translateRefreshJob = null
        translateChipTicker.stop()
        translateChip.isVisible = false

        removeErrorLayout()
        frame.recycle()
        progressIndicator.setProgress(0)
        progressContainer.isVisible = true
    }

    /**
     * Loads the page and processes changes to the page's status.
     *
     * Returns immediately if there is no page or the page has no PageLoader.
     * Otherwise, this function does not return. It will continue to process status changes until
     * the Job is cancelled.
     */
    private suspend fun loadPageAndProcessStatus() {
        val page = page ?: return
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
                            progressIndicator.setProgress(value)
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
        progressContainer.isVisible = true
        progressIndicator.show()
        removeErrorLayout()
    }

    /**
     * Called when the page is loading.
     */
    private fun setLoading() {
        progressContainer.isVisible = true
        progressIndicator.show()
        removeErrorLayout()
    }

    /**
     * Called when the page is downloading
     */
    private fun setDownloading() {
        progressContainer.isVisible = true
        progressIndicator.show()
        removeErrorLayout()
    }

    /**
     * Called when the page is ready.
     *
     * With translation off this is the original streaming path: the
     * processed source goes straight to the image view, with no
     * full-page byte-array copy. With translation on, the original page
     * paints immediately and the translated rendering swaps in when it
     * resolves; every paint is generation-guarded (and bound-page
     * checked) so a stale load or translation can never overwrite a
     * newer page, config or language.
     */
    private suspend fun setImage() {
        progressIndicator.setProgress(0)

        val boundPage = page ?: return
        val streamFn = boundPage.stream ?: return

        val translateManager = viewer.activity.translateManager
        val translateConfig = translateManager.config.value
        val generation = paintGeneration.incrementAndGet()
        fun isCurrent(): Boolean =
            paintGeneration.get() == generation &&
                page === boundPage &&
                translateManager.config.value == translateConfig

        fun readerConfig() = ReaderPageImageView.Config(
            zoomDuration = viewer.config.doubleTapAnimDuration,
            minimumScaleType = SubsamplingScaleImageView.SCALE_TYPE_FIT_WIDTH,
            cropBorders = viewer.config.imageCropBorders,
        )

        try {
            if (!translateConfig.enabled) {
                val (source, isAnimated) = withIOContext {
                    val source = streamFn().use { process(Buffer().readFrom(it)) }
                    val isAnimated = ImageUtil.isAnimatedAndSupported(source)
                    Pair(source, isAnimated)
                }
                if (!isCurrent()) return
                withUIContext {
                    if (!isCurrent()) return@withUIContext
                    frame.setImage(source, isAnimated, readerConfig())
                    removeErrorLayout()
                }
                return
            }

            // Translation on: bytes are needed for hashing/rendering.
            // Decode and the SHA-256 cache check run on IO, never on
            // the main thread.
            val loaded = withIOContext {
                val source = streamFn().use { process(Buffer().readFrom(it)) }
                val bytes = source.readByteArray()
                val isAnimated = ImageUtil.isAnimatedAndSupported(Buffer().write(bytes))
                LoadedPage(
                    bytes = bytes,
                    isAnimated = isAnimated,
                    cached = !isAnimated && translateManager.isCached(bytes),
                )
            }
            if (!isCurrent()) return

            // Original page first: the user reads while translation
            // resolves instead of staring at a spinner.
            withUIContext {
                if (!isCurrent()) return@withUIContext
                frame.setImage(
                    Buffer().write(loaded.bytes),
                    loaded.isAnimated,
                    readerConfig(),
                )
                removeErrorLayout()
            }
            if (loaded.isAnimated) return

            if (!loaded.cached && isCurrent()) {
                translateChip.bringToFront()
                translateChip.isVisible = true
                translateChipTicker.start(scope, boundPage.translateChapterKey())
            }
            try {
                val outcome = withIOContext {
                    translateManager.renderTranslated(
                        chapterKey = boundPage.translateChapterKey(),
                        pageIndex = boundPage.index,
                        imageBytes = loaded.bytes,
                        workTitle = viewer.activity.translateWorkTitle(),
                        totalPages = boundPage.chapter.pages?.size ?: 0,
                        sourceLang = viewer.activity.translateSourceLang(),
                    )
                }
                if (outcome is TranslateOutcome.Rendered && isCurrent()) {
                    withUIContext {
                        if (!isCurrent()) return@withUIContext
                        frame.setImage(
                            Buffer().write(outcome.bytes),
                            false,
                            readerConfig(),
                        )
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
            boundPage.status = Page.State.Error(e)
            withUIContext {
                if (isCurrent()) setError()
            }
        }
    }

    private class LoadedPage(
        val bytes: ByteArray,
        val isAnimated: Boolean,
        val cached: Boolean,
    )

    private fun process(imageSource: BufferedSource): BufferedSource {
        if (viewer.config.dualPageRotateToFit) {
            return rotateDualPage(imageSource)
        }

        if (viewer.config.dualPageSplit) {
            val isDoublePage = ImageUtil.isWideImage(imageSource)
            if (isDoublePage) {
                val upperSide = if (viewer.config.dualPageInvert) ImageUtil.Side.LEFT else ImageUtil.Side.RIGHT
                return ImageUtil.splitAndMerge(imageSource, upperSide)
            }
        }

        return imageSource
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

    /**
     * Called when the page has an error.
     */
    private fun setError() {
        progressContainer.isVisible = false
        initErrorLayout()
    }

    /**
     * Called when the image is decoded and going to be displayed.
     */
    private fun onImageDecoded() {
        progressContainer.isVisible = false
        removeErrorLayout()
    }

    /**
     * Creates a new progress bar.
     */
    private fun createProgressIndicator(): ReaderProgressIndicator {
        progressContainer = FrameLayout(context)
        frame.addView(progressContainer, MATCH_PARENT, parentHeight)

        val progress = ReaderProgressIndicator(context).apply {
            updateLayoutParams<FrameLayout.LayoutParams> {
                updateMargins(top = parentHeight / 4)
            }
        }
        progressContainer.addView(progress)
        return progress
    }

    /**
     * Initializes a button to retry pages.
     */
    private fun initErrorLayout(): ReaderErrorBinding {
        if (errorLayout == null) {
            errorLayout = ReaderErrorBinding.inflate(LayoutInflater.from(context), frame, true)
            errorLayout?.root?.layoutParams = FrameLayout.LayoutParams(
                MATCH_PARENT,
                (parentHeight * 0.8).toInt(),
            )
            errorLayout?.actionRetry?.setOnClickListener {
                page?.let { it.chapter.pageLoader?.retryPage(it) }
            }
        }

        return errorLayout!!
    }

    /**
     * Removes the decode error layout from the holder, if found.
     */
    private fun removeErrorLayout() {
        errorLayout?.let {
            frame.removeView(it.root)
            errorLayout = null
        }
    }
}
