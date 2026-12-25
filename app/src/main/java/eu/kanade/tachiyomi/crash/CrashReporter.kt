package eu.kanade.tachiyomi.crash

import android.content.Context
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import androidx.preference.PreferenceManager
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.UUID
import kotlin.concurrent.thread

/**
 * Anonymous problem reporting (owner-approved 2026-12-19, expanded to all
 * problems the same day; hardened to the crash-audit spec the same day).
 *
 * Sanitized by construction: the trace is built from stack-trace elements
 * (frame lines + exception class names only). Exception messages and thread
 * names are never read, so no titles, URLs, or request metadata can leak.
 * Sends only: report/install ids, timestamps, app version, Android SDK,
 * device manufacturer/model, exception class, fingerprint, sanitized trace.
 * No account, no library or user content.
 *
 * Crashes cannot reliably upload while the process is dying, so reports
 * are written to disk synchronously and uploaded on the next launch
 * (CrashActivity and App.onCreate both trigger an upload pass, so a
 * crash report normally reaches the server seconds later when the user
 * restarts from the crash screen). Non-crash errors upload in the
 * background right away.
 *
 * Default-on with a Settings opt-out ([PREF_ENABLED_KEY], default true).
 * When disabled: nothing is written, nothing is uploaded, and pending
 * files are purged.
 *
 * Every entry point is wrapped so the reporter itself can never crash
 * the app.
 */
object CrashReporter {

    private const val ENDPOINT = "https://verse-backend.priyasharma123150.workers.dev/crash-reports"
    private const val DIR_NAME = "problem-reports"
    private const val MAX_FILES = 10
    private const val MAX_TRACE_CHARS = 16 * 1024
    private const val MAX_TRACE_LINES = 200
    private const val MAX_CAUSE_DEPTH = 8
    private const val RESEND_WINDOW_MS = 6 * 60 * 60 * 1000L
    private const val PREFS = "verse_problem_reports"

    /** Settings opt-out; read from the default preferences the settings UI writes. */
    const val PREF_ENABLED_KEY = "pref_problem_reports"

    fun isEnabled(context: Context): Boolean {
        return runCatching {
            PreferenceManager.getDefaultSharedPreferences(context)
                .getBoolean(PREF_ENABLED_KEY, true)
        }.getOrDefault(true)
    }

    /** Delete every pending report file (called when the user opts out). */
    fun purgePending(context: Context) {
        runCatching {
            File(context.filesDir, DIR_NAME).listFiles()?.forEach { runCatching { it.delete() } }
        }
    }

    fun recordCrash(context: Context, throwable: Throwable) {
        writeReport(context, type = "crash", tag = "", throwable = throwable, isFatal = true)
    }

    fun reportError(context: Context, tag: String, throwable: Throwable) {
        writeReport(context, type = "error", tag = tag, throwable = throwable, isFatal = false)
        uploadPendingAsync(context)
    }

    private const val PLAYBACK_LOG_NAME = "playback-failures.log"
    private const val MAX_PLAYBACK_LOG_CHARS = 64 * 1024

    /** Synthetic marker so playback failures group under one fingerprint. */
    class PlaybackLoadFailure : Exception()

    /**
     * Record a final playback failure (mpv could not load/play the
     * stream). Two sinks, both honoring the opt-out:
     *  - a local structured log ([playbackFailureLogText]) the user can
     *    share via Settings > Advanced > Dump crash logs; [lines] are
     *    built by the caller with host-only URLs (no signed query).
     *  - the usual sanitized server report (exception class + frames
     *    only; titles/source/host never leave the device).
     */
    fun recordPlaybackFailure(context: Context, lines: List<String>) {
        runCatching {
            if (!isEnabled(context)) return
            val dir = File(context.filesDir, DIR_NAME).apply { mkdirs() }
            val file = File(dir, PLAYBACK_LOG_NAME)
            val entry = buildString {
                append("---- playback failure ")
                append(java.time.OffsetDateTime.now().toString())
                append('\n')
                lines.forEach { append(it.take(300)).append('\n') }
            }
            val existing = if (file.exists()) file.readText() else ""
            val combined = existing + entry
            file.writeText(
                if (combined.length <= MAX_PLAYBACK_LOG_CHARS) {
                    combined
                } else {
                    combined.takeLast(MAX_PLAYBACK_LOG_CHARS)
                },
            )
        }
        reportError(context, "player-playback", PlaybackLoadFailure())
    }

    /** Local playback-failure log for the shareable crash-log dump. */
    fun playbackFailureLogText(context: Context): String? {
        return runCatching {
            File(File(context.filesDir, DIR_NAME), PLAYBACK_LOG_NAME)
                .takeIf { it.exists() && it.length() > 0 }
                ?.readText()
        }.getOrNull()
    }

    private fun writeReport(context: Context, type: String, tag: String, throwable: Throwable, isFatal: Boolean) {
        runCatching {
            if (!isEnabled(context)) return
            val contextTag = tag.replace(Regex("[^\\w-]"), "").take(48)
            val trace = sanitizeTrace(throwable)
            val exceptionClass = deepestCause(throwable).javaClass.name
            val fingerprint = fingerprint(exceptionClass, trace)
            val dir = File(context.filesDir, DIR_NAME).apply { mkdirs() }
            val existing = dir.listFiles()?.sortedBy { it.lastModified() } ?: emptyList()
            // One pending file per (type, tag, fingerprint): a crash loop must not flood disk.
            if (existing.any { it.name.startsWith("$type-$contextTag-$fingerprint") }) return
            existing.dropLast(MAX_FILES - 1).forEach { runCatching { it.delete() } }
            val packageInfo = runCatching {
                context.packageManager.getPackageInfo(context.packageName, 0)
            }.getOrNull()
            val json = JSONObject()
                .put("reportId", UUID.randomUUID().toString())
                .put("installId", installId(context))
                .put("crashedAt", System.currentTimeMillis())
                .put(
                    "appVersionCode",
                    packageInfo?.let { PackageInfoCompat.getLongVersionCode(it).toInt() } ?: 0,
                )
                .put("appVersionName", packageInfo?.versionName ?: "")
                .put("androidSdk", Build.VERSION.SDK_INT)
                .put("deviceManufacturer", Build.MANUFACTURER ?: "")
                .put("deviceModel", Build.MODEL ?: "")
                .put("reportType", type)
                .put("context", contextTag)
                .put("isFatal", isFatal)
                .put("exceptionClass", exceptionClass)
                .put("fingerprint", fingerprint)
                .put("stackTrace", trace)
            File(dir, "$type-$contextTag-$fingerprint-${System.currentTimeMillis()}.json")
                .writeText(json.toString())
        }
    }

    fun uploadPendingAsync(context: Context) {
        // Thread creation itself can fail (e.g. OutOfMemoryError under
        // memory pressure); the reporter must never crash startup.
        runCatching {
            val appContext = context.applicationContext
            thread(name = "verse-problem-upload", isDaemon = true) {
                runCatching { uploadPending(appContext) }
            }
        }
    }

    /**
     * Captures Android 11+ OS-level process exit reasons (native crashes,
     * uncaught Java crashes that bypassed GlobalExceptionHandler, ANRs,
     * and low-memory kills) so even native/MIUI crashes are diagnosed.
     */
    fun reportRecentOsExitsAsync(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        runCatching {
            val appContext = context.applicationContext
            thread(name = "verse-exit-info", isDaemon = true) {
                runCatching { reportRecentOsExits(appContext) }
            }
        }
    }

    private fun reportRecentOsExits(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        if (!isEnabled(context)) return
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager ?: return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val lastTs = prefs.getLong("last-exit-ts", 0L)
        val exits = am.getHistoricalProcessExitReasons(context.packageName, 0, 5)
            .filter { info ->
                info.timestamp > lastTs && info.reason in setOf(
                    android.app.ApplicationExitInfo.REASON_CRASH,
                    android.app.ApplicationExitInfo.REASON_CRASH_NATIVE,
                    android.app.ApplicationExitInfo.REASON_ANR,
                    android.app.ApplicationExitInfo.REASON_LOW_MEMORY,
                    android.app.ApplicationExitInfo.REASON_SIGNALED,
                )
            }
            .sortedBy { it.timestamp }
        if (exits.isEmpty()) return

        var newestTs = lastTs
        val packageInfo = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0)
        }.getOrNull()
        val versionCode = packageInfo?.let { PackageInfoCompat.getLongVersionCode(it).toInt() } ?: 0
        val versionName = packageInfo?.versionName ?: ""

        for (info in exits) {
            if (info.timestamp > newestTs) newestTs = info.timestamp
            val reasonName = when (info.reason) {
                android.app.ApplicationExitInfo.REASON_CRASH -> "CRASH"
                android.app.ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH_NATIVE"
                android.app.ApplicationExitInfo.REASON_ANR -> "ANR"
                android.app.ApplicationExitInfo.REASON_LOW_MEMORY -> "LOW_MEMORY"
                android.app.ApplicationExitInfo.REASON_SIGNALED -> "SIGNALED"
                else -> "OTHER_${info.reason}"
            }
            val traceLines = buildList {
                add("Reason: $reasonName status=${info.status} importance=${info.importance}")
                add("Process: ${info.processName}")
                // info.description is free-form OS text and the raw ANR
                // trace carries thread names and file paths; neither is
                // uploaded. Keep only stack-frame-shaped lines, matching
                // the sanitized-by-construction rule for Java crashes.
                runCatching {
                    info.traceInputStream?.bufferedReader()?.use { reader ->
                        var count = 0
                        while (count < 120) {
                            val line = reader.readLine()?.trim() ?: break
                            if (line.startsWith("at ") || line.startsWith("#")) {
                                add(line.take(300))
                                count++
                            }
                        }
                    }
                }
            }
            val trace = traceLines.joinToString("\n").take(MAX_TRACE_CHARS)
            val exceptionClass = "os.exit.$reasonName"
            val fp = fingerprint(exceptionClass, trace)
            val json = JSONObject()
                .put("reportId", UUID.randomUUID().toString())
                .put("installId", installId(context))
                .put("crashedAt", info.timestamp)
                .put("appVersionCode", versionCode)
                .put("appVersionName", versionName)
                .put("androidSdk", Build.VERSION.SDK_INT)
                .put("deviceManufacturer", Build.MANUFACTURER ?: "")
                .put("deviceModel", Build.MODEL ?: "")
                .put("reportType", "crash")
                .put("context", "os-exit-info")
                .put("isFatal", true)
                .put("exceptionClass", exceptionClass)
                .put("fingerprint", fp)
                .put("stackTrace", trace)
            post(json.toString())
        }
        prefs.edit().putLong("last-exit-ts", newestTs).apply()
    }

    private fun uploadPending(context: Context) {
        if (!isEnabled(context)) {
            purgePending(context)
            return
        }
        val dir = File(context.filesDir, DIR_NAME)
        val files = dir.listFiles()?.sortedBy { it.lastModified() } ?: return
        if (files.isEmpty()) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        for (file in files) {
            val stored = try {
                JSONObject(file.readText())
            } catch (_: JSONException) {
                // Corrupt or partially written report (e.g. crash mid-write):
                // it can never parse, so drop it instead of retrying forever.
                runCatching { file.delete() }
                continue
            } catch (_: Exception) {
                continue // Transient read failure; retry on the next pass.
            }
            val sent = runCatching {
                if (stored.optString("reportId").isEmpty()) {
                    // Pre-hardening report: may carry unsanitized text. Drop it
                    // rather than upload or retry forever.
                    true
                } else {
                    val fingerprint = stored.optString("fingerprint")
                    val lastSent = prefs.getLong("sent-$fingerprint", 0L)
                    if (System.currentTimeMillis() - lastSent < RESEND_WINDOW_MS) {
                        true // Already reported recently; drop the duplicate.
                    } else {
                        val ok = post(stored.toString())
                        if (ok) prefs.edit().putLong("sent-$fingerprint", System.currentTimeMillis()).apply()
                        ok
                    }
                }
            }.getOrDefault(false)
            if (sent) runCatching { file.delete() }
        }
    }

    private fun post(json: String): Boolean {
        val connection = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10_000
            readTimeout = 10_000
            doOutput = true
            setRequestProperty("content-type", "application/json")
        }
        return try {
            connection.outputStream.use { it.write(json.toByteArray(Charsets.UTF_8)) }
            connection.responseCode in 200..299
        } catch (_: Exception) {
            false
        } finally {
            connection.disconnect()
        }
    }

    /** Random per-install UUID, generated once and persisted. Not derived from any device identifier. */
    private fun installId(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.getString("install-id", null)?.let { return it }
        val id = UUID.randomUUID().toString()
        // commit(), not apply(): the id is generated while reporting a
        // crash, and an async apply() could be lost if the process dies
        // before the write lands, minting a fresh id on the next launch.
        prefs.edit().putString("install-id", id).commit()
        return id
    }

    private fun deepestCause(throwable: Throwable): Throwable {
        var current = throwable
        val seen = HashSet<Throwable>()
        var depth = 0
        while (true) {
            val cause = current.cause ?: break
            if (cause === current || !seen.add(cause) || ++depth > MAX_CAUSE_DEPTH) break
            current = cause
        }
        return current
    }

    /**
     * Build the trace from stack-trace elements only: a class-name header per
     * throwable in the cause chain plus its frame lines. Exception messages
     * and thread names are never touched.
     */
    private fun sanitizeTrace(throwable: Throwable): String {
        val lines = ArrayList<String>()
        var current: Throwable? = throwable
        val seen = HashSet<Throwable>()
        var depth = 0
        while (current != null && depth <= MAX_CAUSE_DEPTH && seen.add(current)) {
            lines.add(if (depth == 0) current.javaClass.name else "Caused by: ${current.javaClass.name}")
            for (frame in current.stackTrace) {
                lines.add(frameLine(frame))
                if (lines.size >= MAX_TRACE_LINES) break
            }
            if (lines.size >= MAX_TRACE_LINES) break
            current = current.cause
            depth++
        }
        val trace = lines.joinToString("\n")
        return if (trace.length <= MAX_TRACE_CHARS) trace else trace.take(MAX_TRACE_CHARS)
    }

    private fun frameLine(frame: StackTraceElement): String {
        val location = when {
            frame.isNativeMethod -> "Native Method"
            frame.fileName == null -> "Unknown Source"
            frame.lineNumber >= 0 -> "${frame.fileName}:${frame.lineNumber}"
            else -> frame.fileName
        }
        return "    at ${frame.className}.${frame.methodName}($location)"
    }

    /**
     * SHA-256 of the deepest-cause class + the trace's top-5 frame lines,
     * truncated to 32 hex chars. Uses the server's exact algorithm so local
     * dedupe groups identically to the backend's recomputed fingerprint.
     */
    private fun fingerprint(exceptionClass: String, trace: String): String {
        val frames = trace.split("\n").filter { it.trimStart().startsWith("at ") }.take(5)
        val signature = (listOf(exceptionClass) + frames).joinToString("|")
        val digest = MessageDigest.getInstance("SHA-256").digest(signature.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }
}
