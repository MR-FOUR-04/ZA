package eu.kanade.tachiyomi.ui.reader.enhance

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import eu.kanade.tachiyomi.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** One downloadable model file inside a [ModelPackManifest]. */
@Serializable
data class ModelPackFile(
    val id: String,
    val kind: String,
    val file: String,
    val url: String,
    val sizeBytes: Long,
    val sha256: String,
    /** Square input edge the model expects (e.g. 512 for DDColor), if fixed. */
    val inputSize: Int? = null,
)

/** Manifest published at [ModelPackManager.MANIFEST_URL]. */
@Serializable
data class ModelPackManifest(
    val version: String,
    val totalSizeBytes: Long = 0,
    val files: List<ModelPackFile>,
    val minAppVersionCode: Int? = null,
)

/** UI-facing state of the optional on-device model pack. */
sealed interface ModelPackState {
    data object NotInstalled : ModelPackState
    data object Checking : ModelPackState
    data class Available(val manifest: ModelPackManifest) : ModelPackState
    data class Downloading(val downloadedBytes: Long, val totalBytes: Long) : ModelPackState
    data class Installed(val version: String, val totalSizeBytes: Long) : ModelPackState

    /**
     * [kind] is a stable machine-readable code for the UI to localize:
     * "unavailable" (hosting unreachable / HTTP error), "invalid_manifest",
     * "insecure_url", "app_too_old", "wifi", "verify_failed", "io".
     * [message] is a short unlocalized diagnostic (e.g. "HTTP 404").
     */
    data class Error(val kind: String, val message: String? = null) : ModelPackState
}

/**
 * Downloads and verifies the optional ONNX model pack (colorize + upscale).
 *
 * Honesty rules: nothing is reported installed until every file has been
 * downloaded over HTTPS, matched its declared size and SHA-256, and been
 * atomically renamed into place; only then is `installed.json` written. If
 * the hosting does not exist yet, [refreshManifest]/[download] surface
 * [ModelPackState.Error] with kind "unavailable" instead of faking success.
 *
 * Installed files are re-hashed once per process, but never on the
 * caller's thread from [isInstalled]/[installedVersion]: those take a
 * size-only fast path and schedule background verification, which flips
 * a corrupt pack to Error "verify_failed" and makes later fast-path
 * checks return false. Actual model use ([modelFile], called from
 * background inference threads) still verifies synchronously before a
 * session is created, so an optimistic fast path can never feed
 * unverified bytes to the engine. Verification is cached per file
 * (path+size+mtime).
 *
 * Downloads are resumable: partial data lives in `<file>.part` and is resumed
 * with an HTTP Range request. A 200 answer to a Range request restarts that
 * file, a 206 appends (after checking Content-Range), and a 416 triggers
 * verification of the existing part file.
 */
class ModelPackManager(context: Context) {

    private val appContext = context.applicationContext
    private val packDir = File(appContext.filesDir, DIR_NAME)
    private val installedManifestFile = File(packDir, INSTALLED_MANIFEST)

    private val json = Json { ignoreUnknownKeys = true }
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private val downloadMutex = Mutex()
    private val deleteScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val verifyScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Background verification result: null = not yet verified this process. */
    private val _verifiedInstalled = MutableStateFlow<Boolean?>(null)
    val verifiedInstalled: StateFlow<Boolean?> = _verifiedInstalled

    /** Signature of a pack background verification already proved corrupt. */
    @Volatile
    private var failedVerifySignature: String? = null
    private var verifyJob: Job? = null

    // Separate from verifyLock (held while hashing): scheduling a
    // background verify from the UI thread must never wait on a hash.
    private val verifyJobLock = Any()

    /**
     * Invoked on a background (IO) thread after [deletePack] has removed
     * the pack files, so the owner can release resources backed by them —
     * the parent wires `packManager.onPackDeleted = { engine.close() }`.
     * Must be quick and must not synchronously call [download]/[deletePack]
     * (it runs under the download lock). Exceptions are swallowed.
     */
    @Volatile
    var onPackDeleted: (() -> Unit)? = null

    @Volatile
    private var cancelRequested = false

    @Volatile
    private var deleteRequested = false

    /**
     * Distinguishes overlapping [deletePack] calls so an earlier delete
     * finishing cannot clear the flag a later delete is relying on.
     */
    private val deleteGeneration = AtomicInteger(0)

    @Volatile
    private var activeCall: Call? = null

    /** Last manifest seen from the server or from disk; guarded by [downloadMutex] writes. */
    @Volatile
    private var knownManifest: ModelPackManifest? = null

    /**
     * Keys (`path|size|mtime`) of installed files whose SHA-256 has been
     * verified in this process. A replacement preserving size and mtime
     * exactly would reuse a stale verification — accepted, since mtime is
     * part of the key the session cache uses too.
     */
    private val verifiedKeys = ConcurrentHashMap.newKeySet<String>()
    private val verifyLock = Any()

    private val _state = MutableStateFlow<ModelPackState>(initialState())
    val state: StateFlow<ModelPackState> = _state

    private fun initialState(): ModelPackState {
        // Size-only here: hashing ~60MB in the constructor (possibly on the
        // main thread) would jank startup. First use re-hashes and corrects
        // an optimistic Installed to Error "verify_failed" if needed.
        val installed = readInstalledManifest()
        return if (installed != null && filesPresentSizeOnly(installed)) {
            knownManifest = installed
            ModelPackState.Installed(installed.version, installed.files.sumOf { it.sizeBytes })
        } else {
            ModelPackState.NotInstalled
        }
    }

    /**
     * Fast path, safe on the UI thread: size-only presence, no hashing.
     * Unverified packs schedule background SHA-256 verification and
     * count as installed until it proves otherwise (actual model use
     * still verifies synchronously in [modelFile]); a pack already
     * proved corrupt returns false.
     */
    fun isInstalled(): Boolean {
        val installed = readInstalledManifest() ?: return false
        if (!filesPresentSizeOnly(installed)) return false
        if (verifySignature(installed) == failedVerifySignature) return false
        if (!allVerified(installed)) scheduleBackgroundVerify(installed)
        return true
    }

    /** Fast path like [isInstalled]; never hashes on the caller's thread. */
    fun installedVersion(): String? {
        val installed = readInstalledManifest() ?: return null
        return if (isInstalled()) installed.version else null
    }

    private fun allVerified(manifest: ModelPackManifest): Boolean =
        manifest.files.all { entry ->
            verifiedKey(File(packDir, safeFileName(entry.file))) in verifiedKeys
        }

    private fun verifySignature(manifest: ModelPackManifest): String =
        manifest.version + "|" + manifest.files.joinToString("|") { entry ->
            val file = File(packDir, safeFileName(entry.file))
            "${file.absolutePath}|${file.length()}|${file.lastModified()}|${entry.sha256.lowercase()}"
        }

    private fun scheduleBackgroundVerify(manifest: ModelPackManifest) {
        val signature = verifySignature(manifest)
        if (signature == failedVerifySignature) return
        synchronized(verifyJobLock) {
            if (verifyJob?.isActive == true) return
            verifyJob = verifyScope.launch {
                val ok = verifiedFilesPresent(manifest, reportError = true)
                // Pack may have been deleted/replaced while hashing:
                // only publish a verdict for the still-installed pack.
                val current = readInstalledManifest()
                if (current == null || verifySignature(current) != signature) {
                    return@launch
                }
                if (ok) {
                    if (failedVerifySignature == signature) {
                        failedVerifySignature = null
                    }
                } else {
                    failedVerifySignature = signature
                }
                _verifiedInstalled.value = ok
            }
        }
    }

    /**
     * Resolves a model file by logical [kind] ("colorize" / "upscale").
     * Manifest entries match when their id or kind contains the logical name
     * or a known model alias ("ddcolor" / "esrgan"). Null when not installed
     * or when the file fails its first-use SHA-256 re-verification.
     */
    fun modelFile(kind: String): File? {
        val entry = modelEntry(kind) ?: return null
        val file = File(packDir, safeFileName(entry.file))
        return if (verifyEntry(entry, reportError = true)) file else null
    }

    /**
     * Verified SHA-256 (lowercase hex) of the installed model for [kind],
     * for cache keys that must change when model bytes change even if the
     * pack version string does not. Null when not installed or unverified;
     * triggers the same once-per-process re-hash as [modelFile].
     */
    fun modelFileHash(kind: String): String? {
        val entry = modelEntry(kind) ?: return null
        return if (verifyEntry(entry, reportError = true)) entry.sha256.lowercase() else null
    }

    /**
     * Declared SHA-256 from the installed manifest, without hashing the
     * file: cache/registry identity only. Safe on any thread; the bytes
     * themselves are verified in [modelFile] before use.
     */
    fun declaredModelFileHash(kind: String): String? =
        modelEntry(kind)?.sha256?.lowercase()

    /**
     * Manifest entry for a logical [kind], e.g. to read its declared input
     * size. Manifest lookup only — the file itself is verified by
     * [modelFile] before any session is created from it.
     */
    fun modelEntry(kind: String): ModelPackFile? {
        val installed = readInstalledManifest() ?: return null
        return installed.files.firstOrNull { entry -> matchesKind(entry, kind) }
    }

    private fun matchesKind(entry: ModelPackFile, kind: String): Boolean {
        val tokens = KIND_ALIASES[kind.lowercase()] ?: listOf(kind.lowercase())
        return tokens.any { token ->
            entry.kind.lowercase().contains(token) || entry.id.lowercase().contains(token)
        }
    }

    /** Fetches the remote manifest. Returns true when a valid manifest was read. */
    suspend fun refreshManifest(): Boolean = withContext(Dispatchers.IO) {
        if (_state.value !is ModelPackState.Downloading) {
            _state.value = ModelPackState.Checking
        }
        val manifest = fetchManifest() ?: return@withContext false
        knownManifest = manifest
        val installed = readInstalledManifest()
        _state.value = if (installed != null && installed.version == manifest.version &&
            verifiedFilesPresent(installed, reportError = false)
        ) {
            ModelPackState.Installed(installed.version, installed.files.sumOf { it.sizeBytes })
        } else {
            // Includes a corrupt installed pack: Available lets the user
            // re-download over it instead of being stuck on an error.
            ModelPackState.Available(manifest)
        }
        true
    }

    /**
     * Downloads (or resumes) every file in the manifest and verifies size +
     * SHA-256 before marking the pack installed. Returns true only when the
     * whole pack is installed and verified.
     */
    suspend fun download(wifiOnly: Boolean): Boolean {
        if (deleteRequested) return false
        if (!downloadMutex.tryLock()) return false
        try {
            return withContext(Dispatchers.IO) { downloadLocked(wifiOnly) }
        } finally {
            downloadMutex.unlock()
        }
    }

    private fun downloadLocked(wifiOnly: Boolean): Boolean {
        if (deleteRequested) return false
        cancelRequested = false
        if (wifiOnly && !isOnUnmeteredNetwork()) {
            _state.value = ModelPackState.Error("wifi", "Wi-Fi required")
            return false
        }
        val manifest = knownManifest?.takeIf { validate(it) == null } ?: run {
            val fetched = fetchManifest() ?: return false
            knownManifest = fetched
            fetched
        }
        validate(manifest)?.let { error ->
            _state.value = error
            return false
        }
        packDir.mkdirs()
        val totalBytes = manifest.files.sumOf { it.sizeBytes }
        var completedBytes = 0L
        _state.value = ModelPackState.Downloading(0, totalBytes)
        try {
            for (entry in manifest.files) {
                if (cancelRequested) throw DownloadCancelled()
                if (wifiOnly && !isOnUnmeteredNetwork()) {
                    _state.value = ModelPackState.Error("wifi", "Wi-Fi required")
                    return false
                }
                val target = File(packDir, safeFileName(entry.file))
                val alreadyVerified = target.isFile && target.length() == entry.sizeBytes &&
                    sha256Hex(target) == entry.sha256.lowercase()
                if (alreadyVerified) {
                    markVerified(target)
                    completedBytes += entry.sizeBytes
                    _state.value = ModelPackState.Downloading(completedBytes, totalBytes)
                    continue
                }
                val base = completedBytes
                downloadFile(entry, target, wifiOnly) { fileBytes ->
                    _state.value = ModelPackState.Downloading(base + fileBytes, totalBytes)
                }
                completedBytes += entry.sizeBytes
                _state.value = ModelPackState.Downloading(completedBytes, totalBytes)
            }
        } catch (e: DownloadCancelled) {
            // Keep .part files so a later download resumes where this stopped.
            _state.value = restingState(manifest)
            return false
        } catch (e: PackException) {
            _state.value = ModelPackState.Error(e.kind, e.message)
            return false
        } catch (e: CancellationException) {
            cancelRequested = true
            activeCall?.cancel()
            _state.value = restingState(manifest)
            throw e
        } catch (e: Exception) {
            _state.value = ModelPackState.Error("io", e.message)
            return false
        }
        // Every file verified: only now record the pack as installed.
        return try {
            writeInstalledManifest(manifest)
            failedVerifySignature = null
            _verifiedInstalled.value = true
            _state.value = ModelPackState.Installed(manifest.version, totalBytes)
            true
        } catch (e: Exception) {
            _state.value = ModelPackState.Error("io", e.message)
            false
        }
    }

    /** Stops an in-progress download; partial files stay on disk for resume. */
    fun cancelDownload() {
        cancelRequested = true
        activeCall?.cancel()
    }

    /**
     * Removes the whole pack (models, partials, installed record), freeing
     * its space. Safe to call from any thread (including Main): the cancel
     * is issued immediately, the file deletion runs on IO under the
     * download lock so an unwinding download cannot resurrect files or
     * state after the delete. [state] reaches NotInstalled asynchronously,
     * then [onPackDeleted] fires so engine sessions can be closed.
     */
    fun deletePack() {
        val generation = deleteGeneration.incrementAndGet()
        deleteRequested = true
        cancelDownload()
        deleteScope.launch {
            downloadMutex.withLock {
                synchronized(verifyLock) {
                    packDir.listFiles()?.forEach { runCatching { it.delete() } }
                    verifiedKeys.clear()
                }
                failedVerifySignature = null
                _verifiedInstalled.value = null
                knownManifest = null
                _state.value = ModelPackState.NotInstalled
                if (deleteGeneration.get() == generation) deleteRequested = false
                runCatching { onPackDeleted?.invoke() }
            }
        }
    }

    // -- installed verification -------------------------------------------------

    private fun verifiedKey(file: File): String {
        return "${file.absolutePath}|${file.length()}|${file.lastModified()}"
    }

    private fun markVerified(file: File) {
        verifiedKeys += verifiedKey(file)
    }

    /**
     * Size + SHA-256 check of one installed [entry], hashed at most once
     * per process per (path, size, mtime). On mismatch the pack counts as
     * not installed; when [reportError] and the pack was being reported
     * Installed, state flips to Error "verify_failed" (other states are
     * left alone so a refresh can still offer re-download). Hashing runs
     * on the caller's thread — first use only, then cached.
     */
    private fun verifyEntry(entry: ModelPackFile, reportError: Boolean): Boolean {
        val file = File(packDir, safeFileName(entry.file))
        val verified = synchronized(verifyLock) {
            if (!file.isFile || file.length() != entry.sizeBytes) {
                false
            } else if (verifiedKey(file) in verifiedKeys) {
                true
            } else {
                val matches = try {
                    sha256Hex(file) == entry.sha256.lowercase()
                } catch (e: IOException) {
                    false
                }
                if (matches) markVerified(file)
                matches
            }
        }
        if (!verified && reportError && _state.value is ModelPackState.Installed) {
            _state.value = ModelPackState.Error("verify_failed", entry.id)
        }
        return verified
    }

    private fun verifiedFilesPresent(manifest: ModelPackManifest, reportError: Boolean): Boolean {
        return manifest.files.all { entry -> verifyEntry(entry, reportError) }
    }

    private fun filesPresentSizeOnly(manifest: ModelPackManifest): Boolean {
        return manifest.files.all { entry ->
            val file = File(packDir, safeFileName(entry.file))
            file.isFile && file.length() == entry.sizeBytes
        }
    }

    // -- manifest -----------------------------------------------------------

    private fun fetchManifest(): ModelPackManifest? {
        val request = Request.Builder().url(MANIFEST_URL).build()
        val body = try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    _state.value = ModelPackState.Error("unavailable", "HTTP ${response.code}")
                    return null
                }
                if (!response.request.url.isHttps) {
                    _state.value = ModelPackState.Error("insecure_url", response.request.url.toString())
                    return null
                }
                response.body?.string()
            }
        } catch (e: IOException) {
            _state.value = ModelPackState.Error("unavailable", e.message)
            return null
        }
        if (body.isNullOrBlank()) {
            _state.value = ModelPackState.Error("unavailable", "Empty manifest")
            return null
        }
        val manifest = try {
            json.decodeFromString<ModelPackManifest>(body)
        } catch (e: Exception) {
            _state.value = ModelPackState.Error("invalid_manifest", e.message)
            return null
        }
        validate(manifest)?.let { error ->
            _state.value = error
            return null
        }
        // The declared total is advisory; the file list is the truth the UI
        // shows and the downloader progresses against.
        val total = manifest.files.sumOf { it.sizeBytes }
        return if (manifest.totalSizeBytes == total) manifest else manifest.copy(totalSizeBytes = total)
    }

    /**
     * Returns an [ModelPackState.Error] when the manifest must not be
     * trusted/used. Applied to remote manifests and to the installed
     * record alike, so a tampered `installed.json` cannot smuggle in
     * reserved filenames, oversized files, or a pack missing a model kind.
     */
    private fun validate(manifest: ModelPackManifest): ModelPackState.Error? {
        if (manifest.version.isBlank() || manifest.files.isEmpty() || manifest.files.size > MAX_FILES) {
            return ModelPackState.Error("invalid_manifest", "Missing version or files")
        }
        manifest.minAppVersionCode?.let { min ->
            if (BuildConfig.VERSION_CODE < min) {
                return ModelPackState.Error("app_too_old", "Requires app version code $min")
            }
        }
        // Both model kinds must be present (alias match, same rule the
        // engine resolves by); a half pack must never report Installed.
        for (kind in KIND_ALIASES.keys) {
            if (manifest.files.none { entry -> matchesKind(entry, kind) }) {
                return ModelPackState.Error("invalid_manifest", "Missing $kind model")
            }
        }
        val names = mutableSetOf<String>()
        val ids = mutableSetOf<String>()
        var totalBytes = 0L
        for (entry in manifest.files) {
            if (entry.id.isBlank() || entry.kind.isBlank() || !ids.add(entry.id.lowercase())) {
                return ModelPackState.Error("invalid_manifest", "Bad or duplicate id ${entry.id}")
            }
            if (!entry.url.startsWith("https://", ignoreCase = true)) {
                return ModelPackState.Error("insecure_url", entry.url)
            }
            if (entry.sizeBytes !in 1..MAX_FILE_BYTES || !SHA256_REGEX.matches(entry.sha256)) {
                return ModelPackState.Error("invalid_manifest", "Bad size or sha256 for ${entry.id}")
            }
            totalBytes += entry.sizeBytes
            if (totalBytes > MAX_TOTAL_BYTES) {
                return ModelPackState.Error("invalid_manifest", "Pack too large")
            }
            entry.inputSize?.let { inputSize ->
                if (inputSize !in 64..1024) {
                    return ModelPackState.Error("invalid_manifest", "Bad inputSize for ${entry.id}")
                }
            }
            // Strict filename: a plain basename in the safe charset, never
            // a path, a reserved bookkeeping name, a partial-download name,
            // or a dotfile; duplicates are case-insensitive because some
            // filesystems are.
            val safeName = safeFileName(entry.file)
            val lowerName = safeName.lowercase()
            if (entry.file != safeName ||
                lowerName in RESERVED_FILE_NAMES ||
                lowerName.startsWith(".") ||
                lowerName.endsWith(PART_SUFFIX) ||
                lowerName.endsWith(".tmp")
            ) {
                return ModelPackState.Error("invalid_manifest", "Reserved file ${entry.file}")
            }
            if (!names.add(lowerName)) {
                return ModelPackState.Error("invalid_manifest", "Duplicate file ${entry.file}")
            }
        }
        return null
    }

    private fun readInstalledManifest(): ModelPackManifest? {
        if (!installedManifestFile.isFile) return null
        val manifest = try {
            json.decodeFromString<ModelPackManifest>(installedManifestFile.readText())
        } catch (e: Exception) {
            return null
        }
        // Same trust rules as a remote manifest; an invalid installed
        // record counts as not installed (re-download can repair it).
        return if (validate(manifest) == null) manifest else null
    }

    private fun writeInstalledManifest(manifest: ModelPackManifest) {
        packDir.mkdirs()
        val tmp = File(packDir, "$INSTALLED_MANIFEST.tmp")
        tmp.writeText(json.encodeToString(ModelPackManifest.serializer(), manifest))
        if (!tmp.renameTo(installedManifestFile)) {
            tmp.copyTo(installedManifestFile, overwrite = true)
            tmp.delete()
        }
    }

    private fun restingState(manifest: ModelPackManifest): ModelPackState {
        val installed = readInstalledManifest()
        return if (installed != null && verifiedFilesPresent(installed, reportError = false)) {
            ModelPackState.Installed(installed.version, installed.files.sumOf { it.sizeBytes })
        } else {
            ModelPackState.Available(manifest)
        }
    }

    // -- download -----------------------------------------------------------

    private class DownloadCancelled : Exception()
    private class PackException(val kind: String, message: String?) : Exception(message)

    /**
     * Downloads one file to `<name>.part` with Range resume, verifies size and
     * SHA-256, then atomically renames it onto [target].
     */
    private fun downloadFile(
        entry: ModelPackFile,
        target: File,
        wifiOnly: Boolean,
        onProgress: (Long) -> Unit,
    ) {
        val part = File(packDir, target.name + PART_SUFFIX)
        var restarts = 0
        while (true) {
            if (cancelRequested) throw DownloadCancelled()
            var existing = if (part.isFile) part.length() else 0L
            if (existing > entry.sizeBytes) {
                part.delete()
                existing = 0
            }
            if (existing == entry.sizeBytes && existing > 0) {
                if (verifyAndInstall(entry, part, target)) {
                    onProgress(entry.sizeBytes)
                    return
                }
                if (++restarts > MAX_RESTARTS) {
                    throw PackException("verify_failed", entry.id)
                }
                continue
            }
            val requestBuilder = Request.Builder().url(entry.url)
            if (existing > 0) {
                requestBuilder.header("Range", "bytes=$existing-")
            }
            val call = client.newCall(requestBuilder.build())
            activeCall = call
            try {
                call.execute().use { response ->
                    if (!response.request.url.isHttps) {
                        throw PackException("insecure_url", response.request.url.toString())
                    }
                    when {
                        response.code == 416 -> {
                            // Range not satisfiable: part is complete or stale.
                            if (part.isFile && part.length() == entry.sizeBytes &&
                                verifyAndInstall(entry, part, target)
                            ) {
                                onProgress(entry.sizeBytes)
                                return
                            }
                            part.delete()
                            if (++restarts > MAX_RESTARTS) {
                                throw PackException("unavailable", "HTTP 416 for ${entry.id}")
                            }
                        }

                        response.code == 206 -> {
                            val rangeStart = parseContentRangeStart(response.header("Content-Range"))
                            if (rangeStart != existing) {
                                part.delete()
                                if (++restarts > MAX_RESTARTS) {
                                    throw PackException("unavailable", "Bad Content-Range for ${entry.id}")
                                }
                            } else {
                                appendBody(response, part, existing, entry, wifiOnly, onProgress)
                            }
                        }

                        response.isSuccessful -> {
                            // 200: server ignored Range (or fresh download). Restart file.
                            appendBody(response, part, 0, entry, wifiOnly, onProgress)
                        }

                        else -> throw PackException("unavailable", "HTTP ${response.code} for ${entry.id}")
                    }
                }
            } catch (e: IOException) {
                if (cancelRequested) throw DownloadCancelled()
                throw PackException("unavailable", e.message)
            } finally {
                activeCall = null
            }
            if (part.isFile && part.length() == entry.sizeBytes) {
                if (verifyAndInstall(entry, part, target)) {
                    onProgress(entry.sizeBytes)
                    return
                }
                if (++restarts > MAX_RESTARTS) {
                    throw PackException("verify_failed", entry.id)
                }
            } else if (!cancelRequested) {
                // Stream ended early; loop resumes from the new part size,
                // but bound the retries so a broken host cannot spin forever.
                if (++restarts > MAX_RESTARTS) {
                    throw PackException("unavailable", "Incomplete download for ${entry.id}")
                }
            }
        }
    }

    private fun appendBody(
        response: Response,
        part: File,
        startAt: Long,
        entry: ModelPackFile,
        wifiOnly: Boolean,
        onProgress: (Long) -> Unit,
    ) {
        val body = response.body ?: throw PackException("unavailable", "Empty body for ${entry.id}")
        var written = startAt
        var sinceWifiCheck = 0L
        body.byteStream().use { input ->
            FileOutputStream(part, startAt > 0).use { output ->
                val buffer = ByteArray(BUFFER_SIZE)
                while (true) {
                    if (cancelRequested) throw DownloadCancelled()
                    val read = input.read(buffer)
                    if (read < 0) break
                    written += read
                    sinceWifiCheck += read
                    // Wi-Fi-only is a continuing gate, not just a start
                    // gate: losing unmetered mid-download pauses here
                    // (the .part file stays for resume) instead of
                    // silently finishing over metered data.
                    if (wifiOnly && sinceWifiCheck >= WIFI_RECHECK_BYTES) {
                        sinceWifiCheck = 0L
                        if (!isOnUnmeteredNetwork()) {
                            throw PackException("wifi", "Wi-Fi required")
                        }
                    }
                    if (written > entry.sizeBytes) {
                        throw PackException("verify_failed", "Oversized download for ${entry.id}")
                    }
                    output.write(buffer, 0, read)
                    onProgress(written)
                }
                output.flush()
            }
        }
    }

    /** Verifies size + SHA-256 of [part]; on success renames it onto [target]. */
    private fun verifyAndInstall(entry: ModelPackFile, part: File, target: File): Boolean {
        if (!part.isFile || part.length() != entry.sizeBytes) return false
        if (sha256Hex(part) != entry.sha256.lowercase()) {
            part.delete()
            return false
        }
        if (target.exists()) target.delete()
        if (!part.renameTo(target)) {
            part.copyTo(target, overwrite = true)
            part.delete()
        }
        val installed = target.isFile && target.length() == entry.sizeBytes
        if (installed) markVerified(target)
        return installed
    }

    private fun parseContentRangeStart(header: String?): Long? {
        // "bytes 12345-67890/99999"
        if (header == null) return null
        val range = header.substringAfter("bytes", "").trim().substringBefore('/')
        return range.substringBefore('-').trim().toLongOrNull()
    }

    private fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun isOnUnmeteredNetwork(): Boolean {
        val connectivity = appContext.getSystemService(ConnectivityManager::class.java) ?: return false
        val network = connectivity.activeNetwork ?: return false
        val capabilities = connectivity.getNetworkCapabilities(network) ?: return false
        return capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    /** Basename only, restricted charset: manifest paths can never escape [packDir]. */
    private fun safeFileName(name: String): String {
        val base = name.substringAfterLast('/').substringAfterLast('\\')
        val cleaned = base.filter { it.isLetterOrDigit() || it == '.' || it == '-' || it == '_' }
        return cleaned.ifBlank { "model.bin" }
    }

    companion object {
        const val MANIFEST_URL = "https://asgardverse.com/models/manifest.json"
        private const val DIR_NAME = "model-pack"
        private const val INSTALLED_MANIFEST = "installed.json"
        private const val PART_SUFFIX = ".part"
        private const val BUFFER_SIZE = 64 * 1024
        private const val WIFI_RECHECK_BYTES = 1024L * 1024
        private const val MAX_RESTARTS = 3
        private const val MAX_FILES = 16
        private const val MAX_FILE_BYTES = 200L * 1024 * 1024
        private const val MAX_TOTAL_BYTES = 300L * 1024 * 1024
        private val RESERVED_FILE_NAMES = setOf("manifest.json", INSTALLED_MANIFEST, "$INSTALLED_MANIFEST.tmp")
        private val SHA256_REGEX = Regex("^[0-9a-fA-F]{64}$")
        private val KIND_ALIASES = mapOf(
            "colorize" to listOf("colorize", "ddcolor"),
            "upscale" to listOf("upscale", "esrgan"),
        )
    }
}
