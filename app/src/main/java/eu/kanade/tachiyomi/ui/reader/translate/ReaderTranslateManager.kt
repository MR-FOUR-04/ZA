package eu.kanade.tachiyomi.ui.reader.translate

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.provider.Settings
import android.util.Base64
import eu.kanade.tachiyomi.data.backend.VerseBackendApi
import eu.kanade.tachiyomi.data.backend.VerseTranslateResult
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import tachiyomi.domain.ai.VerseOcrBlock
import tachiyomi.domain.ai.VerseTranslateBubble
import tachiyomi.domain.ai.VerseTranslatePageRequest
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentSkipListMap
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.roundToInt

data class ReaderTranslateConfig(
    val enabled: Boolean = false,
    val targetLang: String = "en",
    val style: String = "formal",
)

enum class TranslateFailKind { SIGN_IN, DAILY_LIMIT, RATE_LIMITED, UNAVAILABLE, ADULT_BLOCKED }

sealed interface TranslateOutcome {
    /** Page image bytes with translation patches rendered in. */
    data class Rendered(val bytes: ByteArray) : TranslateOutcome
    data class Failed(
        val kind: TranslateFailKind,
        val resetAtMs: Long = 0L,
        val retryable: Boolean = false,
    ) : TranslateOutcome
    data object Skipped : TranslateOutcome
}

/**
 * Owns AI chapter-translation state: config, memory + disk bubble cache,
 * bounded-concurrency page requests with previous-dialogue context, and
 * prefetch of upcoming pages. Intended as a DI singleton so the reader and
 * the translation queue share one cache, one in-flight registry and one
 * priority-ordered network gate.
 *
 * Cache identity is the SHA-256 of the exact image bytes plus target
 * language and style (see [TranslateLogic.cacheKey]); page names/URLs and
 * byte sizes are never part of it.
 *
 * Translation is rendered into a copy of the page bitmap (see
 * [TranslateOverlayRenderer]) instead of a view overlay, so patches track
 * zoom/pan in the pager and scrolling in webtoon mode exactly, in both
 * viewers, with no coordinate-transform bookkeeping.
 */
class ReaderTranslateManager(
    appContext: Context,
    private val api: VerseBackendApi,
    private val readerPreferences: ReaderPreferences,
) {

    private val cacheDir = File(appContext.filesDir, "translate-cache")
    private val json = Json { ignoreUnknownKeys = true }
    private val bubblesSerializer = ListSerializer(VerseTranslateBubble.serializer())

    /**
     * Device-bound limiting prep: SHA-256 hex of ANDROID_ID, computed once.
     * The raw id never leaves the device; only this hash is sent, as the
     * X-Verse-Device header on translate-page requests.
     */
    private val deviceIdHash: String = TranslateLogic.sha256Hex(
        runCatching {
            Settings.Secure.getString(appContext.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull().orEmpty().ifBlank { "unknown" },
    )

    /** Saved reader choice as a fresh, disabled session config. */
    private fun savedConfig(): ReaderTranslateConfig {
        val targetLang = TranslateLogic.normalizeLang(
            readerPreferences.verseTranslateTargetLang().get()
                .ifBlank { Locale.getDefault().language },
        )
        return ReaderTranslateConfig(
            enabled = false,
            targetLang = targetLang,
            // Dialect styles only exist for Arabic; coerce anything else.
            style = if (targetLang == "ar") {
                readerPreferences.verseTranslateStyle().get().ifBlank { "formal" }
            } else {
                "formal"
            },
        )
    }

    private val _config = MutableStateFlow(savedConfig())
    val config: StateFlow<ReaderTranslateConfig> = _config.asStateFlow()

    /**
     * Reader explicit-hentai gate (owner policy): true only when
     * the open work is literal hentai AND the tier is below ALL.
     * Mature/ecchi/unknown works never set it. The wire verdict
     * ([wireIsAdult]/[wireAdultAllowed]) rides every request so
     * the backend enforces the same gate.
     */
    private val _adultBlocked = MutableStateFlow(false)
    val adultBlocked: StateFlow<Boolean> = _adultBlocked.asStateFlow()

    @Volatile
    private var wireIsAdult = false

    @Volatile
    private var wireAdultAllowed = false

    /** Reader sets its single explicit verdict here. */
    fun setAdultVerdict(isAdult: Boolean, adultAllowed: Boolean) {
        wireIsAdult = isAdult
        wireAdultAllowed = adultAllowed
        val blocked = isAdult && !adultAllowed
        _adultBlocked.value = blocked
        if (blocked) cancelPrefetch()
    }

    /** Clears the gate on reader entry/exit (unknown = allowed). */
    fun resetAdultGate() {
        wireIsAdult = false
        wireAdultAllowed = false
        _adultBlocked.value = false
    }

    /**
     * Last known daily quota, from backend responses: 50 chapters/day
     * per user+device. [dailyLimit] is derived from the server's own
     * numbers (used + remaining) whenever both are known, so a
     * server-side limit change needs no app update; the fallback
     * constant applies only before any quota response has been seen.
     */
    data class Quota(
        val chaptersRemaining: Int?,
        val chaptersUsedToday: Int?,
        val resetAtMs: Long,
        val dailyLimit: Int = if (chaptersUsedToday != null && chaptersRemaining != null) {
            chaptersUsedToday + chaptersRemaining
        } else {
            FALLBACK_DAILY_LIMIT
        },
    ) {
        companion object {
            const val FALLBACK_DAILY_LIMIT = 50
        }
    }

    private val _quota = MutableStateFlow(Quota(null, null, 0L))
    val quota: StateFlow<Quota> = _quota.asStateFlow()

    /** Per-chapter translated-page progress for reader chip + ETA. */
    data class ChapterProgress(val donePages: Set<Int> = emptySet(), val totalPages: Int = 0) {
        val done: Int get() = donePages.size
        val remaining: Int get() = (totalPages - done).coerceAtLeast(0)
    }

    private val _chapterProgress =
        MutableStateFlow<Map<String, ChapterProgress>>(emptyMap())
    val chapterProgress: StateFlow<Map<String, ChapterProgress>> =
        _chapterProgress.asStateFlow()

    fun registerChapterTotal(chapterKey: String, totalPages: Int) {
        if (totalPages <= 0) return
        _chapterProgress.update { progress ->
            val current = progress[chapterKey]
            if (current?.totalPages == totalPages) {
                progress
            } else {
                progress + (
                    chapterKey to (
                        current?.copy(totalPages = totalPages)
                            ?: ChapterProgress(totalPages = totalPages)
                        )
                    )
            }
        }
    }

    private fun markPageDone(chapterKey: String, pageIndex: Int) {
        _chapterProgress.update { progress ->
            val current = progress[chapterKey] ?: ChapterProgress()
            if (pageIndex in current.donePages) {
                progress
            } else {
                progress + (chapterKey to current.copy(donePages = current.donePages + pageIndex))
            }
        }
    }

    private val _errors = MutableSharedFlow<TranslateOutcome.Failed>(extraBufferCapacity = 4)
    val errors: SharedFlow<TranslateOutcome.Failed> = _errors.asSharedFlow()

    private val memoryCache = ConcurrentHashMap<String, List<VerseTranslateBubble>>()
    private val pairsByChapter =
        ConcurrentHashMap<String, ConcurrentSkipListMap<Int, List<Pair<String, String>>>>()

    /**
     * In-flight page translations by cache key. Concurrent requests for the
     * same key share one deferred (one POST sequence); the work runs in the
     * manager [scope], so a caller cancelling only stops its own await and
     * never cancels the shared translation other callers are waiting on.
     * Entries are removed on completion.
     */
    private val inFlight = ConcurrentHashMap<String, Deferred<BubblesResult>>()

    // Permits must match TranslateEtaTracker.EFFECTIVE_CONCURRENCY so the
    // ETA division reflects real parallelism. Admission is priority
    // ordered (visible page > queue > prefetch), never plain FIFO.
    private val networkGate =
        TranslatePriorityGate(TranslateEtaTracker.EFFECTIVE_CONCURRENCY)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var prefetchJob: Job? = null

    private val errorEmitLock = Any()
    private var lastErrorEmitMs = 0L
    private var lastErrorKind: TranslateFailKind? = null

    fun setEnabled(enabled: Boolean) {
        if (!enabled) cancelPrefetch()
        // Explicit hentai below ALL never enables, even via the
        // translated-tab intent extras racing the verdict.
        if (enabled && _adultBlocked.value) return
        _config.update { it.copy(enabled = enabled) }
    }

    fun setTargetLang(lang: String) {
        val normalized = TranslateLogic.normalizeLang(lang)
        readerPreferences.verseTranslateTargetLang().set(normalized)
        // Dialect styles only exist for Arabic: switching away resets style.
        if (normalized != "ar") readerPreferences.verseTranslateStyle().set("formal")
        _config.update {
            it.copy(
                targetLang = normalized,
                style = if (normalized == "ar") it.style else "formal",
            )
        }
    }

    fun setStyle(style: String) {
        val coerced = if (_config.value.targetLang == "ar") style else "formal"
        readerPreferences.verseTranslateStyle().set(coerced)
        _config.update { it.copy(style = coerced) }
    }

    /**
     * Applies a language/style to the live session config WITHOUT persisting
     * preferences (e.g. the queue running a job in its own language must not
     * overwrite the reader's saved choice).
     */
    fun setSessionLangStyle(lang: String, style: String) {
        val normalized = TranslateLogic.normalizeLang(lang)
        _config.update {
            it.copy(
                targetLang = normalized,
                style = if (normalized == "ar") style else "formal",
            )
        }
    }

    /**
     * Clears any live session override (enabled flag plus a translated-
     * intent language/style) back to the saved reader choice, disabled.
     * Called on every normal reader open so translation state from a
     * previous chapter/session can never leak into the next one; only a
     * translated-intent open re-enables it, with its own language/style.
     */
    fun resetSessionConfig() {
        cancelPrefetch()
        _config.value = savedConfig()
    }

    /** Cache key for these exact bytes in this language/style. */
    fun cacheKeyFor(imageBytes: ByteArray, targetLang: String, style: String): String =
        TranslateLogic.cacheKey(imageBytes, targetLang, style)

    /** True when this page's bubbles are already cached in the session language/style. */
    fun isCached(imageBytes: ByteArray): Boolean {
        val cfg = _config.value
        return isCached(imageBytes, cfg.targetLang, cfg.style)
    }

    /** True when bubbles for these bytes/language/style are already cached. */
    fun isCached(imageBytes: ByteArray, targetLang: String, style: String): Boolean {
        val key = cacheKeyFor(imageBytes, targetLang, style)
        return memoryCache.containsKey(key) || diskCacheFile(key)?.isFile == true
    }

    /** Removes these cache entries from memory and disk. */
    fun deleteCacheKeys(keys: Collection<String>) {
        for (key in keys) {
            memoryCache.remove(key)
            diskCacheFile(key)?.delete()
            diskCacheTmpFile(key)?.delete()
        }
    }

    /**
     * True when every key is present in memory or on disk. An empty
     * collection means unknown/legacy (no keys were recorded), which counts
     * as present so legacy chapters are not treated as untranslated.
     */
    fun hasCacheKeys(keys: Collection<String>): Boolean {
        if (keys.isEmpty()) return true
        return keys.all { key ->
            memoryCache.containsKey(key) || diskCacheFile(key)?.isFile == true
        }
    }

    fun cancelPrefetch() {
        prefetchJob?.cancel()
        prefetchJob = null
    }

    fun shutdown() {
        cancelPrefetch()
        scope.cancel()
    }

    class PrefetchPage(
        val chapterKey: String,
        val pageIndex: Int,
        val workTitle: String?,
        val sourceLang: String?,
        val stream: () -> InputStream,
        /** Chapter page count for the backend chapter quota; 0 if unknown. */
        val totalPages: Int = 0,
    )

    /** Translates upcoming pages into cache only; cancelled as a batch. */
    fun prefetch(pages: List<PrefetchPage>) {
        cancelPrefetch()
        val cfg = _config.value
        if (!cfg.enabled || pages.isEmpty() || _adultBlocked.value) return
        prefetchJob = scope.launch {
            coroutineScope {
                pages.map { page ->
                    async {
                        try {
                            val bytes = page.stream().use { it.readBytes() }
                            bubblesFor(
                                chapterKey = page.chapterKey,
                                pageIndex = page.pageIndex,
                                pagesTotal = page.totalPages,
                                imageBytes = bytes,
                                workTitle = page.workTitle,
                                targetLang = cfg.targetLang,
                                style = cfg.style,
                                sourceLang = page.sourceLang,
                                // Prefetch failures are silent: no error
                                // toast for a page the user may never open,
                                // and prefetch yields every network permit
                                // to the visible page and the queue.
                                silent = true,
                                priority = TranslatePriority.PREFETCH,
                            )
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            // Prefetch is best-effort; the visible page
                            // request will surface any real error.
                        }
                    }
                }.awaitAll()
            }
        }
    }

    /**
     * Returns translated page bytes for display, or [TranslateOutcome]
     * describing why the original should be shown instead. Runs blocking
     * decode/render work; call from an IO dispatcher.
     */
    suspend fun renderTranslated(
        chapterKey: String,
        pageIndex: Int,
        imageBytes: ByteArray,
        workTitle: String?,
        totalPages: Int = 0,
        sourceLang: String? = null,
    ): TranslateOutcome {
        val cfg = _config.value
        if (!cfg.enabled || _adultBlocked.value) return TranslateOutcome.Skipped
        registerChapterTotal(chapterKey, totalPages)
        val bubbles = when (
            val result = bubblesFor(
                chapterKey = chapterKey,
                pageIndex = pageIndex,
                pagesTotal = totalPages,
                imageBytes = imageBytes,
                workTitle = workTitle,
                targetLang = cfg.targetLang,
                style = cfg.style,
                sourceLang = sourceLang,
                // On screen now: outranks queue and prefetch work.
                priority = TranslatePriority.VISIBLE,
            )
        ) {
            is BubblesResult.Ok -> result.bubbles
            is BubblesResult.Failed -> return result.outcome
        }
        if (bubbles.isEmpty()) return TranslateOutcome.Skipped
        coroutineContext.ensureActive()
        val rendered = TranslateOverlayRenderer.render(
            imageBytes = imageBytes,
            bubbles = bubbles,
            rtl = TranslateLogic.isRtlLanguage(cfg.targetLang),
        ) ?: return TranslateOutcome.Skipped
        return TranslateOutcome.Rendered(rendered)
    }

    sealed interface BubblesResult {
        data class Ok(val bubbles: List<VerseTranslateBubble>) : BubblesResult
        data class Failed(val outcome: TranslateOutcome.Failed) : BubblesResult
    }

    /**
     * Translates one page into the shared cache with an explicit target
     * language/style, independent of the reader session config. This is
     * the entry point the multi-chapter queue uses; the reader uses the
     * same cache, so queued chapters open already translated.
     */
    suspend fun translatePageToCache(
        chapterKey: String,
        pageIndex: Int,
        imageBytes: ByteArray,
        workTitle: String?,
        targetLang: String,
        style: String,
        sourceLang: String? = null,
        /** Chapter page count for the backend chapter quota; 0 if unknown. */
        pagesTotal: Int = 0,
        /**
         * Queue job's explicit-hentai snapshot + current tier.
         * Null (reader holders) inherits the reader verdict, so
         * the enhance+translate path cannot bypass the gate.
         */
        isAdult: Boolean? = null,
        adultAllowed: Boolean? = null,
    ): BubblesResult = bubblesFor(
        chapterKey = chapterKey,
        pageIndex = pageIndex,
        pagesTotal = pagesTotal,
        imageBytes = imageBytes,
        workTitle = workTitle,
        targetLang = targetLang,
        style = style,
        sourceLang = sourceLang,
        // Queue work is background: it must never raise the reader's
        // daily-limit dialog or error toasts (the queue parks and shows
        // its own state in the Translated section/notification instead).
        // A visible reader caller joining the same in-flight page still
        // surfaces its own error via bubblesFor's joiner path.
        silent = true,
        priority = TranslatePriority.NORMAL,
        isAdult = isAdult ?: wireIsAdult,
        adultAllowed = adultAllowed ?: wireAdultAllowed,
    )

    private suspend fun bubblesFor(
        chapterKey: String,
        pageIndex: Int,
        pagesTotal: Int = 0,
        imageBytes: ByteArray,
        workTitle: String?,
        targetLang: String = _config.value.targetLang,
        style: String = _config.value.style,
        sourceLang: String? = null,
        silent: Boolean = false,
        priority: TranslatePriority = TranslatePriority.NORMAL,
        isAdult: Boolean = wireIsAdult,
        adultAllowed: Boolean = wireAdultAllowed,
    ): BubblesResult {
        // Explicit hentai below ALL: no cache render, no request.
        if (isAdult && !adultAllowed) {
            return failed(TranslateFailKind.ADULT_BLOCKED, silent = silent)
        }
        // SHA-256 of the full page bytes: callers must invoke this off
        // the main thread (reader holders and queue both do).
        val key = TranslateLogic.cacheKey(imageBytes, targetLang, style)

        memoryCache[key]?.let { cached ->
            recordPairs(chapterKey, pageIndex, cached)
            markPageDone(chapterKey, pageIndex)
            return BubblesResult.Ok(cached)
        }

        // Dedupe: the first caller for a key creates the shared work in the
        // manager scope; later concurrent callers join the same deferred.
        // LAZY + putIfAbsent makes exactly one winner without launching
        // duplicate work; the loser's never-started deferred is cancelled.
        val created = scope.async(start = CoroutineStart.LAZY) {
            translateUncached(
                key = key,
                chapterKey = chapterKey,
                pageIndex = pageIndex,
                pagesTotal = pagesTotal,
                imageBytes = imageBytes,
                workTitle = workTitle,
                targetLang = targetLang,
                style = style,
                sourceLang = sourceLang,
                silent = silent,
                priority = priority,
                isAdult = isAdult,
                adultAllowed = adultAllowed,
            )
        }
        val existing = inFlight.putIfAbsent(key, created)
        if (existing != null) {
            // Joining shared work started at a lower priority (e.g.
            // prefetch): raise its place in the permit queue to ours.
            networkGate.promote(key, priority)
        }
        val deferred = if (existing == null) {
            created.invokeOnCompletion { inFlight.remove(key, created) }
            created.start()
            created
        } else {
            created.cancel()
            existing
        }

        // Awaiting a manager-scope deferred: cancelling this caller throws
        // here but does not cancel the shared work.
        val result = deferred.await()
        when (result) {
            is BubblesResult.Ok -> {
                // The leader's chapter was recorded inside the shared work;
                // record this caller's chapter too (same image can appear
                // in another chapter/index).
                recordPairs(chapterKey, pageIndex, result.bubbles)
                markPageDone(chapterKey, pageIndex)
            }

            is BubblesResult.Failed -> {
                // If the shared work was started silently (prefetch) but
                // this caller is visible, surface the error now. The emit
                // throttle dedupes against the leader's own emission.
                if (!silent) emitError(result.outcome)
            }
        }
        return result
    }

    /**
     * The shared, deduped translation of one cache key: disk cache, then
     * (under the priority network gate) prepare/OCR/upload of every segment.
     * Runs in the manager scope on IO.
     */
    private suspend fun translateUncached(
        key: String,
        chapterKey: String,
        pageIndex: Int,
        pagesTotal: Int,
        imageBytes: ByteArray,
        workTitle: String?,
        targetLang: String,
        style: String,
        sourceLang: String?,
        silent: Boolean,
        priority: TranslatePriority,
        isAdult: Boolean,
        adultAllowed: Boolean,
    ): BubblesResult {
        readDiskCache(key)?.let { cached ->
            memoryCache[key] = cached
            recordPairs(chapterKey, pageIndex, cached)
            markPageDone(chapterKey, pageIndex)
            return BubblesResult.Ok(cached)
        }

        return networkGate.withPermit(priority, key) {
            // Timer and pageStarted only AFTER the permit is acquired, so
            // queueing behind other pages never inflates the per-page
            // average. One sample per page, on success only, covering the
            // whole page (all segments and any rate-limit retries).
            val startedMs = System.currentTimeMillis()
            TranslateEtaTracker.pageStarted()
            var succeeded = false
            try {
                val result = translatePageSegments(
                    key = key,
                    chapterKey = chapterKey,
                    pageIndex = pageIndex,
                    pagesTotal = pagesTotal,
                    imageBytes = imageBytes,
                    workTitle = workTitle,
                    targetLang = targetLang,
                    style = style,
                    sourceLang = sourceLang,
                    silent = silent,
                    isAdult = isAdult,
                    adultAllowed = adultAllowed,
                )
                succeeded = result is BubblesResult.Ok
                result
            } finally {
                TranslateEtaTracker.pageFinished(
                    durationMs = if (succeeded) System.currentTimeMillis() - startedMs else null,
                    counted = succeeded,
                )
            }
        }
    }

    private suspend fun translatePageSegments(
        key: String,
        chapterKey: String,
        pageIndex: Int,
        pagesTotal: Int,
        imageBytes: ByteArray,
        workTitle: String?,
        targetLang: String,
        style: String,
        sourceLang: String?,
        silent: Boolean,
        isAdult: Boolean,
        adultAllowed: Boolean,
    ): BubblesResult {
        // Method 1+2 merged: exact on-device OCR blocks ride along with each
        // segment image; the vision translator echoes block ids and the
        // renderer prefers OCR geometry. OCR failure = vision-only.
        // All segments are prepared (decode/scale/slice/OCR/encode) BEFORE
        // the first POST, so a prepare/decode failure is a pre-send failure
        // that consumed no quota and is safe to retry.
        val segments = prepareSegments(imageBytes, sourceLang)
            ?: return failed(TranslateFailKind.UNAVAILABLE, retryable = true, silent = silent)
        val context = buildContext(chapterKey, pageIndex)

        // Backend counts 50 chapters/day per user+device by this hashed
        // chapter identity; identical on every segment of the page (and
        // across reader/queue, whose chapterKey strings share the
        // mangaId/chapterId/chapterUrl shape) so a chapter counts once.
        val hashedChapterKey = TranslateLogic.sha256Hex("$chapterKey|$targetLang|$style")
        val merged = mutableListOf<VerseTranslateBubble>()
        for (segment in segments) {
            val request = VerseTranslatePageRequest(
                image = segment.dataUrl,
                targetLang = targetLang,
                style = style,
                context = context,
                workTitle = workTitle,
                sourceLang = sourceLang,
                ocrBlocks = segment.ocrBlocks,
                chapterKey = hashedChapterKey,
                pageIndex = pageIndex,
                pagesTotal = pagesTotal,
                isAdult = isAdult,
                adultAllowed = adultAllowed,
            )
            // Explicit burst 429 (RateLimited) retries this segment with
            // backoff, up to MAX_ATTEMPTS attempts; already-translated
            // segments are never re-POSTed.
            var attempt = 0
            while (true) {
                attempt++
                when (val result = api.translatePage(request, deviceIdHash)) {
                    is VerseTranslateResult.Success -> {
                        updateQuota(result)
                        val segmentBubbles = TranslateLogic
                            .mergeOcrGeometry(result.bubbles, segment.ocrBlocks)
                            .map { offsetBubble(it, segment) }
                        // Dedupe against earlier segments only: the overlap
                        // band is translated twice and must not double-draw.
                        val fresh = segmentBubbles.filter { candidate ->
                            merged.none { kept -> isOverlapDuplicate(kept, candidate) }
                        }
                        merged += fresh
                        break
                    }

                    is VerseTranslateResult.DailyLimitReached -> {
                        val nowMs = System.currentTimeMillis()
                        val resetAtMs = TranslateLogic.effectiveResetAt(result.resetAtMs, nowMs)
                        _quota.update { previous ->
                            Quota(
                                chaptersRemaining = result.chaptersRemaining ?: 0,
                                chaptersUsedToday = result.chaptersUsedToday
                                    ?: previous.dailyLimit,
                                resetAtMs = resetAtMs,
                            )
                        }
                        return failed(
                            TranslateFailKind.DAILY_LIMIT,
                            resetAtMs = resetAtMs,
                            silent = silent,
                        )
                    }

                    is VerseTranslateResult.RateLimited -> {
                        if (attempt >= MAX_ATTEMPTS) {
                            return failed(TranslateFailKind.RATE_LIMITED, silent = silent)
                        }
                        val serverDelay = result.retryAfterMs.coerceIn(0L, 60_000L)
                        delay(maxOf(serverDelay, RATE_LIMIT_BACKOFF_MS[attempt - 1]))
                    }

                    VerseTranslateResult.SignInRequired ->
                        return failed(TranslateFailKind.SIGN_IN, silent = silent)

                    VerseTranslateResult.AdultBlocked ->
                        return failed(TranslateFailKind.ADULT_BLOCKED, silent = silent)

                    VerseTranslateResult.Unavailable -> {
                        // Ambiguous: the POST may already have reached the
                        // server and consumed daily quota (timeout/5xx after
                        // send, unparseable success body, ...). Auto-retrying
                        // could double-charge the page, so never retry here;
                        // the caller/user decides whether to try again.
                        return failed(
                            TranslateFailKind.UNAVAILABLE,
                            retryable = false,
                            silent = silent,
                        )
                    }
                }
            }
        }

        val bubbles = merged.sortedWith(compareBy({ it.y }, { it.x }))
        memoryCache[key] = bubbles
        writeDiskCache(key, bubbles)
        recordPairs(chapterKey, pageIndex, bubbles)
        markPageDone(chapterKey, pageIndex)
        return BubblesResult.Ok(bubbles)
    }

    private fun updateQuota(result: VerseTranslateResult.Success) {
        // Chapters quota only (50/day per user+device); the legacy
        // pages* fields on the result are ignored.
        if (result.chaptersRemaining == null &&
            result.chaptersUsedToday == null &&
            result.resetAtMs <= 0L
        ) {
            return
        }
        _quota.update { previous ->
            Quota(
                chaptersRemaining = result.chaptersRemaining ?: previous.chaptersRemaining,
                chaptersUsedToday = result.chaptersUsedToday ?: previous.chaptersUsedToday,
                resetAtMs = if (result.resetAtMs > 0L) result.resetAtMs else previous.resetAtMs,
            )
        }
    }

    /** Maps a segment-relative (0..1000) bubble to full-page coordinates. */
    private fun offsetBubble(
        bubble: VerseTranslateBubble,
        segment: PreparedSegment,
    ): VerseTranslateBubble {
        if (segment.top == 0 && segment.bottom == segment.fullHeight) return bubble
        val segmentHeight = (segment.bottom - segment.top).coerceAtLeast(1)
        val fullHeight = segment.fullHeight.coerceAtLeast(1)
        val y = ((segment.top + bubble.y / 1000.0 * segmentHeight) / fullHeight * 1000.0)
            .roundToInt()
            .coerceIn(0, 999)
        val h = (bubble.h / 1000.0 * segmentHeight / fullHeight * 1000.0)
            .roundToInt()
            .coerceIn(1, 1000 - y)
        return bubble.copy(y = y, h = h)
    }

    /**
     * Overlap duplicate: same normalized translation with center-y within
     * 20/1000 of the full page height (the overlap band re-translated by
     * the next segment).
     */
    private fun isOverlapDuplicate(
        kept: VerseTranslateBubble,
        candidate: VerseTranslateBubble,
    ): Boolean {
        if (normalizeTranslation(kept.translation) != normalizeTranslation(candidate.translation)) {
            return false
        }
        val keptCenterY = kept.y + kept.h / 2.0
        val candidateCenterY = candidate.y + candidate.h / 2.0
        return abs(keptCenterY - candidateCenterY) <= 20.0
    }

    private fun normalizeTranslation(text: String): String =
        text.trim().lowercase(Locale.ROOT).replace(WHITESPACE_REGEX, " ")

    private fun failed(
        kind: TranslateFailKind,
        resetAtMs: Long = 0L,
        retryable: Boolean = false,
        silent: Boolean = false,
    ): BubblesResult.Failed {
        val outcome = TranslateOutcome.Failed(kind, resetAtMs, retryable)
        if (!silent) emitError(outcome)
        return BubblesResult.Failed(outcome)
    }

    private fun emitError(outcome: TranslateOutcome.Failed) {
        synchronized(errorEmitLock) {
            val now = System.currentTimeMillis()
            // One toast per failure kind per 30s: concurrent pages and
            // deduped joiners must not spam.
            if (outcome.kind != lastErrorKind || now - lastErrorEmitMs > 30_000L) {
                lastErrorKind = outcome.kind
                lastErrorEmitMs = now
                _errors.tryEmit(outcome)
            }
        }
    }

    private fun recordPairs(chapterKey: String, pageIndex: Int, bubbles: List<VerseTranslateBubble>) {
        val pairs = bubbles
            .filter { it.original.isNotBlank() && it.translation.isNotBlank() }
            .map { it.original to it.translation }
        if (pairs.isEmpty()) return
        pairsByChapter.computeIfAbsent(chapterKey) { ConcurrentSkipListMap() }[pageIndex] = pairs
    }

    private fun buildContext(chapterKey: String, pageIndex: Int): String? {
        val byIndex = pairsByChapter[chapterKey] ?: return null
        val pairs = TranslateLogic.contextPairs(byIndex, pageIndex, limit = 12)
        if (pairs.isEmpty()) return null
        return pairs.joinToString("\n") { (original, translation) -> "$original => $translation" }
    }

    private class PreparedSegment(
        val dataUrl: String,
        val ocrBlocks: List<VerseOcrBlock>,
        val top: Int,
        val bottom: Int,
        val fullHeight: Int,
    )

    /**
     * Prepares every upload segment before any POST: decode sampled to at
     * most [MAX_DECODE_PIXELS], scale to max width [MAX_UPLOAD_WIDTH], and
     * when the scaled height exceeds 3072 slice into overlapping segments
     * (see [TranslateLogic.sliceSegments]). Each segment is OCR'd on the
     * exact bitmap that is JPEG-encoded for upload, so OCR coordinates match
     * the uploaded image. Every intermediate bitmap (decoded, scaled,
     * segment crops) is recycled in finally; only data URLs and OCR blocks
     * survive. Returns null on any prepare/decode failure (pre-send).
     */
    private suspend fun prepareSegments(
        imageBytes: ByteArray,
        sourceLang: String?,
    ): List<PreparedSegment>? {
        var decoded: Bitmap? = null
        var scaled: Bitmap? = null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            // Total decode bound first: sample so the decoded bitmap is at
            // most 16MP before any scaling/cropping copies are made.
            var sample = 1
            while ((bounds.outWidth / sample).toLong() * (bounds.outHeight / sample) >
                MAX_DECODE_PIXELS
            ) {
                sample *= 2
            }
            val decodedBitmap = BitmapFactory.decodeByteArray(
                imageBytes,
                0,
                imageBytes.size,
                BitmapFactory.Options().apply { inSampleSize = sample },
            ) ?: return null
            decoded = decodedBitmap
            val scaledBitmap = if (decodedBitmap.width > MAX_UPLOAD_WIDTH) {
                val height = (decodedBitmap.height.toLong() * MAX_UPLOAD_WIDTH / decodedBitmap.width)
                    .toInt()
                    .coerceAtLeast(1)
                Bitmap.createScaledBitmap(decodedBitmap, MAX_UPLOAD_WIDTH, height, true)
            } else {
                decodedBitmap
            }
            scaled = scaledBitmap
            if (scaledBitmap !== decodedBitmap) {
                decodedBitmap.recycle()
                decoded = null
            }

            val slices = TranslateLogic.sliceSegments(scaledBitmap.height)
            val prepared = ArrayList<PreparedSegment>(slices.size)
            for ((top, bottom) in slices) {
                var crop: Bitmap? = null
                try {
                    val segmentBitmap = if (slices.size == 1) {
                        scaledBitmap
                    } else {
                        Bitmap.createBitmap(
                            scaledBitmap,
                            0,
                            top,
                            scaledBitmap.width,
                            bottom - top,
                        ).also { crop = it }
                    }
                    val ocrBlocks = TranslateOcrEngine.recognize(segmentBitmap, sourceLang)
                    val out = ByteArrayOutputStream()
                    if (!segmentBitmap.compress(Bitmap.CompressFormat.JPEG, 80, out)) {
                        return null
                    }
                    prepared += PreparedSegment(
                        dataUrl = "data:image/jpeg;base64," +
                            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP),
                        ocrBlocks = ocrBlocks,
                        top = top,
                        bottom = bottom,
                        fullHeight = scaledBitmap.height,
                    )
                } finally {
                    crop?.recycle()
                }
            }
            prepared
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Decode/scale/crop/encode failure before any POST was sent.
            null
        } finally {
            scaled?.recycle()
            if (decoded !== scaled) decoded?.recycle()
        }
    }

    /** Cache file for [key], or null for keys that could escape [cacheDir]. */
    private fun diskCacheFile(key: String): File? {
        if (key.isBlank() || key.contains('/') || key.contains('\\')) return null
        return File(cacheDir, "$key.json")
    }

    private fun diskCacheTmpFile(key: String): File? {
        if (key.isBlank() || key.contains('/') || key.contains('\\')) return null
        return File(cacheDir, "$key.tmp")
    }

    private suspend fun readDiskCache(key: String): List<VerseTranslateBubble>? =
        withContext(Dispatchers.IO) {
            try {
                val file = diskCacheFile(key) ?: return@withContext null
                if (!file.isFile) return@withContext null
                val bubbles = json.decodeFromString(bubblesSerializer, file.readText())
                // Touch mtime on a read hit so pruning evicts least recently
                // used entries, not least recently written ones.
                file.setLastModified(System.currentTimeMillis())
                bubbles
            } catch (_: Exception) {
                null
            }
        }

    private suspend fun writeDiskCache(key: String, bubbles: List<VerseTranslateBubble>) {
        // Always on IO, never on the caller's (possibly main) dispatcher.
        withContext(Dispatchers.IO) {
            try {
                val dest = diskCacheFile(key) ?: return@withContext
                val tmp = diskCacheTmpFile(key) ?: return@withContext
                cacheDir.mkdirs()
                tmp.writeText(json.encodeToString(bubblesSerializer, bubbles))
                if (!tmp.renameTo(dest)) {
                    // renameTo can fail when dest exists on some filesystems:
                    // delete the old entry and retry once, else clean up.
                    dest.delete()
                    if (!tmp.renameTo(dest)) tmp.delete()
                }
                pruneDiskCache()
            } catch (_: Exception) {
                // Cache is an optimization; a failed write must not fail reading.
            }
        }
    }

    private fun pruneDiskCache() {
        val files = cacheDir.listFiles { file -> file.extension == "json" } ?: return
        if (files.size <= MAX_CACHE_FILES) return
        files.sortedBy { it.lastModified() }
            .take(files.size - MAX_CACHE_FILES)
            .forEach { it.delete() }
    }

    private companion object {
        const val MAX_UPLOAD_WIDTH = 1024
        const val MAX_DECODE_PIXELS = 16_000_000L
        const val MAX_CACHE_FILES = 2000
        const val MAX_ATTEMPTS = 4
        val RATE_LIMIT_BACKOFF_MS = longArrayOf(3_000L, 8_000L, 20_000L)
        val WHITESPACE_REGEX = Regex("\\s+")
    }
}
