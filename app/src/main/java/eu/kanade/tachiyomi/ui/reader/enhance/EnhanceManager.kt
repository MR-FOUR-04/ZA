package eu.kanade.tachiyomi.ui.reader.enhance

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.os.BatteryManager
import android.os.SystemClock
import android.system.Os
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext
import okio.Buffer
import tachiyomi.core.common.util.system.ImageUtil
import tachiyomi.domain.enhance.EnhanceColorStats
import tachiyomi.domain.enhance.EnhanceConfig
import tachiyomi.domain.enhance.EnhanceLogic
import tachiyomi.domain.enhance.EnhanceMode
import tachiyomi.domain.enhance.EnhanceStyle
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger

/** Why a page was not (fully) processed; the UI localizes these. */
enum class EnhanceFailure {
    /** Explicit-hentai gate is on below ALL; nothing was processed. */
    ADULT_BLOCKED,

    /** Animated image (GIF / animated WebP): returned untouched. */
    ANIMATED,

    /** Colorize/upscale requested but the model pack is not installed. */
    PACK_MISSING,

    /** Model pack files exist but a session could not be created from them. */
    PACK_INVALID,

    /** Inference or an unexpected processing error; original page returned. */
    MODEL_FAILED,

    /** Colorize requested on an already-color page and nothing else applied. */
    ALREADY_COLOR,

    /** Page too large to decode/process within the pixel cap / memory. */
    TOO_LARGE,

    /** Page bytes could not be decoded as an image. */
    DECODE_FAILED,
}

/**
 * Outcome of [EnhanceManager.processBytes]. [bytes] is the processed JPEG when
 * [appliedModes] is non-empty, otherwise the original bytes (except a partial
 * result: enhance applied but the model pack missing, reported via [failure]).
 * [alreadyColor] is set when colorize was skipped because the page is already
 * color, whether or not other modes applied.
 */
data class EnhanceResult(
    val bytes: ByteArray,
    val appliedModes: Set<EnhanceMode>,
    val alreadyColor: Boolean = false,
    val fromCache: Boolean = false,
    val failure: EnhanceFailure? = null,
    val processingMs: Long = 0,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is EnhanceResult) return false
        return bytes.contentEquals(other.bytes) &&
            appliedModes == other.appliedModes &&
            alreadyColor == other.alreadyColor &&
            fromCache == other.fromCache &&
            failure == other.failure &&
            processingMs == other.processingMs
    }

    override fun hashCode(): Int {
        var result = bytes.contentHashCode()
        result = 31 * result + appliedModes.hashCode()
        result = 31 * result + alreadyColor.hashCode()
        result = 31 * result + fromCache.hashCode()
        result = 31 * result + (failure?.hashCode() ?: 0)
        result = 31 * result + processingMs.hashCode()
        return result
    }
}

/**
 * Reader page enhancement: classical ENHANCE, DDColor COLORIZE and ESRGAN
 * UPSCALE, composed in that order.
 *
 * [adultBlocked] is the reader's explicit-hentai gate: it starts
 * false (unknown/mature works are allowed per owner policy), is
 * never persisted, and the reader sets it from its single verdict.
 * The persisted config keeps modes/style/intensity/wifi/charging across
 * restarts, but `enabled` always starts false each process.
 *
 * Concurrency: identical in-flight requests (same cache key) share one
 * computation; a 2-permit semaphore lets two enhance-only pages run in
 * parallel while a colorize/upscale page takes both permits (exclusive).
 * ONNX inference itself is additionally serialized inside the engine.
 * Cancelling a caller does not cancel the shared computation.
 */
class EnhanceManager(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val cache = EnhanceCache(appContext)

    /** Model pack download/state; exposed for the settings UI. */
    val packManager: ModelPackManager = ModelPackManager(appContext)

    private val engine = OnnxEnhanceEngine(packManager)

    private val _config = MutableStateFlow(loadConfig())
    val config: StateFlow<EnhanceConfig> = _config.asStateFlow()

    private val _adultBlocked = MutableStateFlow(false)

    /** True only for explicit hentai below the ALL tier. */
    val adultBlocked: StateFlow<Boolean> = _adultBlocked.asStateFlow()

    private val _benchmarkMs = MutableStateFlow<Long?>(null)

    /** Wall time of the last page that ran a model mode; feeds ETA display. */
    val benchmarkMs: StateFlow<Long?> = _benchmarkMs.asStateFlow()

    private val _lastFailure = MutableStateFlow<EnhanceFailure?>(null)
    val lastFailure: StateFlow<EnhanceFailure?> = _lastFailure.asStateFlow()

    private val configLock = Any()
    private var lastModes: Set<EnhanceMode> = _config.value.modes.ifEmpty { setOf(EnhanceMode.ENHANCE) }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // Shared computation per cache key with an awaiter count: cancelling
    // one caller (reader page recycled) must not kill work another caller
    // still wants, but when the LAST awaiter cancels (queue cancel) the
    // computation itself is cancelled instead of burning CPU to the end.
    private class InFlight(val deferred: Deferred<EnhanceResult>) {
        val awaiters = AtomicInteger(0)
    }

    private val inFlightLock = Any()
    private val inFlight = mutableMapOf<String, InFlight>()
    private val permits = Semaphore(2)

    init {
        // ONNX Runtime 1.29+ official builds enable 1DS telemetry by
        // default; Verse processing is on-device and must not phone
        // home. Set before any OrtEnvironment is created.
        runCatching { Os.setenv("ORT_DISABLE_TELEMETRY", "1", true) }
        // Deleting the pack must release model sessions (files may be
        // memory-mapped) before/without waiting for the next inference.
        packManager.onPackDeleted = { engine.close() }
    }

    fun setAdultBlocked(blocked: Boolean) {
        _adultBlocked.value = blocked
    }

    /**
     * Synchronous gate reset for reader entry/exit: the previous
     * work's explicit verdict must not leak into the next work.
     * Composition immediately reapplies the new work's sync verdict
     * (entry explicit tag); metadata refines it after.
     */
    fun resetAdultBlocked() {
        _adultBlocked.value = false
    }

    /**
     * Combined declared model-hash identity for [config]'s selected
     * neural modes (null for enhance-only), for cache/registry keys.
     * Declared manifest hashes only — no file hashing on any thread;
     * bytes are verified before a session is created from them.
     */
    fun modelHashFor(config: EnhanceConfig): String? = buildList {
        if (config.colorize) {
            add(packManager.declaredModelFileHash(OnnxEnhanceEngine.KIND_COLORIZE) ?: "missing")
        }
        if (config.upscale) {
            add(packManager.declaredModelFileHash(OnnxEnhanceEngine.KIND_UPSCALE) ?: "missing")
        }
    }.joinToString("+").ifEmpty { null }

    fun updateConfig(transform: (EnhanceConfig) -> EnhanceConfig) {
        synchronized(configLock) {
            val updated = transform(_config.value)
            _config.value = updated
            if (updated.modes.isNotEmpty()) lastModes = updated.modes
            persist(updated)
        }
    }

    fun setEnabled(enabled: Boolean) {
        updateConfig { it.copy(enabled = enabled) }
    }

    /**
     * Reader quick-toggle: turns processing off when on, otherwise turns it
     * on restoring the last used mode combination (enhance if none).
     */
    fun toggleLastMode() {
        updateConfig { current ->
            when {
                current.enabled && current.anyMode -> current.copy(enabled = false)

                current.anyMode -> current.copy(enabled = true)

                else -> current.copy(
                    enabled = true,
                    enhance = EnhanceMode.ENHANCE in lastModes,
                    colorize = EnhanceMode.COLORIZE in lastModes,
                    upscale = EnhanceMode.UPSCALE in lastModes,
                )
            }
        }
    }

    /** True when [bytes] under [config] already has a processed result cached. */
    fun isCached(bytes: ByteArray, config: EnhanceConfig = this.config.value): Boolean {
        if (!config.anyMode) return false
        return cache.contains(cacheKey(bytes, config))
    }

    /** Color statistics for [bytes], or null when it cannot be decoded. */
    suspend fun analyzeColor(bytes: ByteArray): EnhanceColorStats? = withContext(Dispatchers.Default) {
        var bitmap: Bitmap? = null
        try {
            bitmap = EnhanceRenderer.decode(bytes)
            EnhanceRenderer.colorStats(bitmap)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            null
        } finally {
            bitmap?.recycle()
        }
    }

    /**
     * Processes one page. Never throws for content/model problems: failures
     * return the original bytes (or a partial enhance-only result when the
     * model pack is missing) with [EnhanceResult.failure] set.
     *
     * [adultAllowedOverride] is the per-call adult clearance: queue jobs
     * pass their own job+tier verdict (true = process, false = block)
     * instead of consuming the reader's global [adultBlocked] flag, which
     * belongs to whatever work the reader currently shows. Null keeps the
     * reader behavior.
     */
    suspend fun processBytes(
        bytes: ByteArray,
        config: EnhanceConfig = this.config.value,
        adultAllowedOverride: Boolean? = null,
    ): EnhanceResult {
        if (!config.enabled || !config.anyMode) {
            return EnhanceResult(bytes = bytes, appliedModes = emptySet())
        }
        val adultBlocked = adultAllowedOverride?.let { !it } ?: _adultBlocked.value
        if (adultBlocked) {
            _lastFailure.value = EnhanceFailure.ADULT_BLOCKED
            return EnhanceResult(bytes, emptySet(), failure = EnhanceFailure.ADULT_BLOCKED)
        }
        val key = withContext(Dispatchers.IO) { cacheKey(bytes, config) }
        val cached = withContext(Dispatchers.IO) {
            val meta = cache.getMeta(key)
            val data = cache.get(key)?.let { file ->
                runCatching { file.readBytes() }.getOrNull()?.takeIf { it.isNotEmpty() }
            }
            when {
                data == null || meta == null -> {
                    // Image without truthful sidecar (legacy/corrupt):
                    // evict and reprocess rather than claim modes.
                    if (data != null || meta != null) cache.evict(key)
                    null
                }

                !EnhanceRenderer.isDecodableImage(data) -> {
                    cache.evict(key)
                    null
                }

                else -> data to meta
            }
        }
        if (cached != null) {
            val (data, meta) = cached
            // Partial results stay partial on a hit: if the pack was
            // missing then and is installed now, the model hash in the
            // key differs, so this hit can only be a same-pack result.
            val failure = when {
                meta.appliedModes.isEmpty() && meta.alreadyColor ->
                    EnhanceFailure.ALREADY_COLOR

                config.needsPack && !packManager.isInstalled() &&
                    EnhanceMode.COLORIZE !in meta.appliedModes &&
                    EnhanceMode.UPSCALE !in meta.appliedModes &&
                    (config.colorize || config.upscale) ->
                    EnhanceFailure.PACK_MISSING

                else -> null
            }
            return EnhanceResult(
                bytes = data,
                appliedModes = meta.appliedModes,
                alreadyColor = meta.alreadyColor,
                fromCache = true,
                failure = failure,
            )
        }
        val entry = synchronized(inFlightLock) {
            inFlight.getOrPut(key) {
                InFlight(scope.async { processInternal(bytes, config, key) })
            }.also { it.awaiters.incrementAndGet() }
        }
        try {
            val result = entry.deferred.await()
            entry.awaiters.decrementAndGet()
            return result
        } catch (e: CancellationException) {
            if (entry.awaiters.decrementAndGet() <= 0) {
                entry.deferred.cancel()
                synchronized(inFlightLock) {
                    if (inFlight[key] === entry) inFlight.remove(key)
                }
            }
            throw e
        } finally {
            if (entry.deferred.isCompleted) {
                synchronized(inFlightLock) {
                    if (inFlight[key] === entry) inFlight.remove(key)
                }
            }
        }
    }

    fun cacheSizeBytes(): Long = cache.sizeBytes()

    fun clearCache() = cache.clear()

    /** Battery percentage 0..100, or -1 when the system does not report it. */
    fun batteryLevelPercent(): Int {
        val batteryManager = appContext.getSystemService(BatteryManager::class.java)
        val capacity = batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        if (capacity in 0..100) return capacity
        val intent = appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        return if (level >= 0 && scale > 0) (level * 100 / scale).coerceIn(0, 100) else -1
    }

    fun isCharging(): Boolean {
        val intent = appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?: return false
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        return status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL ||
            plugged != 0
    }

    // -- processing ---------------------------------------------------------------

    private suspend fun processInternal(
        bytes: ByteArray,
        config: EnhanceConfig,
        key: String,
    ): EnhanceResult {
        val startMs = SystemClock.elapsedRealtime()
        if (ImageUtil.isAnimatedAndSupported(Buffer().write(bytes))) {
            return finish(bytes, emptySet(), failure = EnhanceFailure.ANIMATED, startMs = startMs)
        }
        // Heavy (model) pages run exclusively; enhance-only pages may pair up.
        val needed = if (config.colorize || config.upscale) 2 else 1
        var acquired = 0
        try {
            repeat(needed) {
                permits.acquire()
                acquired++
            }
            return processLocked(bytes, config, key, startMs)
        } finally {
            repeat(acquired) { permits.release() }
        }
    }

    private suspend fun processLocked(
        bytes: ByteArray,
        config: EnhanceConfig,
        key: String,
        startMs: Long,
    ): EnhanceResult {
        var bitmap: Bitmap? = null
        var phase = Phase.DECODE
        try {
            bitmap = EnhanceRenderer.decode(
                bytes,
                EnhanceLogic.maxPixelsForHeap(Runtime.getRuntime().maxMemory()),
            )
            // Exact bucket value: cache key and pixels must agree, so
            // slider positions inside one bucket render identically.
            val intensity = EnhanceLogic.bucketedIntensity(config.intensity)
            val applied = mutableSetOf<EnhanceMode>()
            var alreadyColor = false

            var wantColorize = config.colorize
            if (wantColorize) {
                val stats = EnhanceRenderer.colorStats(bitmap)
                if (EnhanceLogic.isAlreadyColor(stats)) {
                    alreadyColor = true
                    wantColorize = false
                }
            }
            val screenWidth = appContext.resources.displayMetrics.widthPixels
            val wantUpscale = config.upscale &&
                !EnhanceLogic.shouldSkipUpscale(bitmap.width, screenWidth)

            var failure: EnhanceFailure? = null
            val packReady = (!wantColorize && !wantUpscale) || packManager.isInstalled()
            if (!packReady) {
                failure = EnhanceFailure.PACK_MISSING
                wantColorize = false
                // Upscale cannot run either; enhance below still can.
                // (wantUpscale stays true only as a completeness marker.)
            }

            currentCoroutineContext().ensureActive()
            if (config.enhance) {
                phase = Phase.ENHANCE
                val enhanced = EnhanceRenderer.enhance(bitmap, intensity)
                if (enhanced !== bitmap) bitmap.recycle()
                bitmap = enhanced
                applied += EnhanceMode.ENHANCE
            }
            currentCoroutineContext().ensureActive()
            if (wantColorize) {
                phase = Phase.MODEL
                // Style preset (Natural 0.7 / Vivid 1.0 / Soft 0.5; raw
                // DDColor over-saturates) times the intensity slider.
                val saturationScale = (
                    EnhanceRenderer.normalizeSaturation(config.style.saturation) * intensity
                    ).coerceIn(0.1f, 1.5f)
                val colorized = engine.colorize(bitmap, saturationScale)
                if (colorized !== bitmap) bitmap.recycle()
                bitmap = colorized
                applied += EnhanceMode.COLORIZE
            }
            currentCoroutineContext().ensureActive()
            if (wantUpscale && packReady) {
                phase = Phase.MODEL
                val upscaled = engine.upscale(bitmap)
                if (upscaled !== bitmap) bitmap.recycle()
                bitmap = upscaled
                applied += EnhanceMode.UPSCALE
            }

            if (failure == null && alreadyColor && applied.isEmpty()) {
                failure = EnhanceFailure.ALREADY_COLOR
            }
            val processingMs = SystemClock.elapsedRealtime() - startMs
            if (applied.isEmpty()) {
                return finish(bytes, applied, alreadyColor, failure, startMs)
            }
            currentCoroutineContext().ensureActive()
            val encoded = EnhanceRenderer.encodeJpeg(bitmap)
            // Cache partial results too (enhance applied, pack missing):
            // the sidecar records exactly what applied, and installing
            // the pack changes the model hash in the key, so a partial
            // entry can never masquerade as a full one afterwards.
            withContext(Dispatchers.IO) {
                cache.put(key, encoded, EnhanceCacheMeta(applied.toSet(), alreadyColor))
            }
            if (EnhanceMode.COLORIZE in applied || EnhanceMode.UPSCALE in applied) {
                _benchmarkMs.value = processingMs
            }
            return finish(encoded, applied, alreadyColor, failure, startMs)
        } catch (e: CancellationException) {
            throw e
        } catch (e: EnhanceDecodeException) {
            return finish(bytes, emptySet(), failure = e.failure, startMs = startMs)
        } catch (e: EnhanceModelException) {
            return finish(bytes, emptySet(), failure = e.failure, startMs = startMs)
        } catch (e: OutOfMemoryError) {
            val failure = if (phase == Phase.DECODE) EnhanceFailure.TOO_LARGE else EnhanceFailure.MODEL_FAILED
            return finish(bytes, emptySet(), failure = failure, startMs = startMs)
        } catch (e: Throwable) {
            return finish(bytes, emptySet(), failure = EnhanceFailure.MODEL_FAILED, startMs = startMs)
        } finally {
            bitmap?.recycle()
        }
    }

    private enum class Phase { DECODE, ENHANCE, MODEL }

    private fun finish(
        bytes: ByteArray,
        applied: Set<EnhanceMode>,
        alreadyColor: Boolean = false,
        failure: EnhanceFailure? = null,
        startMs: Long,
    ): EnhanceResult {
        _lastFailure.value = failure
        return EnhanceResult(
            bytes = bytes,
            appliedModes = applied,
            alreadyColor = alreadyColor,
            failure = failure,
            processingMs = SystemClock.elapsedRealtime() - startMs,
        )
    }

    /**
     * Cache identity from [EnhanceLogic.cacheKey]: content hash + modes +
     * style + intensity bucket + installed model pack version, so a pack
     * update never serves stale model output.
     */
    private fun cacheKey(bytes: ByteArray, config: EnhanceConfig): String {
        val contentHash = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
        // Only inputs that change pixels enter the key: enhance-only
        // results survive pack updates and screen changes; upscale
        // results are scoped to the screen-width bucket they were
        // scaled/skipped for; model results to the exact model files.
        val modelHash = modelHashFor(config)
        return EnhanceLogic.cacheKey(
            contentHash = contentHash,
            config = config,
            modelVersion = if (config.needsPack) packManager.installedVersion() else null,
            screenWidthBucket = if (config.upscale) {
                EnhanceLogic.screenWidthBucket(
                    appContext.resources.displayMetrics.widthPixels,
                )
            } else {
                0
            },
            modelFileHash = modelHash,
        )
    }

    // -- persistence ----------------------------------------------------------------

    private fun loadConfig(): EnhanceConfig {
        val style = runCatching {
            EnhanceStyle.valueOf(prefs.getString(KEY_STYLE, EnhanceStyle.NATURAL.name) ?: EnhanceStyle.NATURAL.name)
        }.getOrDefault(EnhanceStyle.NATURAL)
        return EnhanceConfig(
            // Enabled is deliberately not restored: processing starts off
            // every process until the user turns it on in the reader.
            enabled = false,
            enhance = prefs.getBoolean(KEY_ENHANCE, true),
            colorize = prefs.getBoolean(KEY_COLORIZE, false),
            upscale = prefs.getBoolean(KEY_UPSCALE, false),
            style = style,
            intensity = EnhanceLogic.clampIntensity(prefs.getFloat(KEY_INTENSITY, DEFAULT_INTENSITY)),
            wifiOnly = prefs.getBoolean(KEY_WIFI_ONLY, true),
            chargingOnly = prefs.getBoolean(KEY_CHARGING_ONLY, false),
        )
    }

    private fun persist(config: EnhanceConfig) {
        prefs.edit()
            .putBoolean(KEY_ENHANCE, config.enhance)
            .putBoolean(KEY_COLORIZE, config.colorize)
            .putBoolean(KEY_UPSCALE, config.upscale)
            .putString(KEY_STYLE, config.style.name)
            .putFloat(KEY_INTENSITY, config.intensity)
            .putBoolean(KEY_WIFI_ONLY, config.wifiOnly)
            .putBoolean(KEY_CHARGING_ONLY, config.chargingOnly)
            .apply()
    }

    private companion object {
        const val PREFS_NAME = "enhance"
        const val KEY_ENHANCE = "enhance"
        const val KEY_COLORIZE = "colorize"
        const val KEY_UPSCALE = "upscale"
        const val KEY_STYLE = "style"
        const val KEY_INTENSITY = "intensity"
        const val KEY_WIFI_ONLY = "wifi_only"
        const val KEY_CHARGING_ONLY = "charging_only"
        const val DEFAULT_INTENSITY = 1.0f
    }
}
