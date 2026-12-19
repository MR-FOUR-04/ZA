package eu.kanade.tachiyomi.crash

import android.content.Context
import android.content.Intent
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat

class GlobalExceptionHandler private constructor(
    private val applicationContext: Context,
    private val defaultHandler: Thread.UncaughtExceptionHandler,
    private val activityToBeLaunched: Class<*>,
) : Thread.UncaughtExceptionHandler {

    object ThrowableSerializer : KSerializer<Throwable> {
        override val descriptor: SerialDescriptor =
            PrimitiveSerialDescriptor("Throwable", PrimitiveKind.STRING)

        override fun deserialize(decoder: Decoder): Throwable =
            Throwable(message = decoder.decodeString())

        override fun serialize(encoder: Encoder, value: Throwable) =
            encoder.encodeString(value.stackTraceToString().take(MAX_TRACE_CHARS))
    }

    override fun uncaughtException(thread: Thread, exception: Throwable) {
        runCatching { logcat(priority = LogPriority.ERROR, throwable = exception) }
        // Persist the anonymous problem report before the process dies;
        // it uploads on the next launch (CrashActivity / App.onCreate).
        CrashReporter.recordCrash(applicationContext, exception)
        launchActivity(applicationContext, activityToBeLaunched, exception)
        defaultHandler.uncaughtException(thread, exception)
    }

    private fun launchActivity(
        applicationContext: Context,
        activity: Class<*>,
        exception: Throwable,
    ) {
        try {
            // Encoding lives inside the try: if it throws, the failure is
            // caught here so uncaughtException still delegates to the
            // default handler unconditionally.
            val intent = Intent(applicationContext, activity).apply {
                putExtra(INTENT_EXTRA, Json.encodeToString(ThrowableSerializer, exception))
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
            }
            applicationContext.startActivity(intent)
        } catch (e: Throwable) {
            // A failed crash-screen launch (e.g. TransactionTooLargeException
            // on an oversized trace) must never suppress the default handler.
            runCatching { logcat(LogPriority.ERROR, e) { "Failed to launch crash activity" } }
        }
    }

    companion object {
        private const val INTENT_EXTRA = "Throwable"

        // Cap the intent extra well below the ~1 MB Binder transaction
        // limit (JSON escaping inflates the raw trace) so a huge stack
        // trace cannot suppress the crash screen.
        private const val MAX_TRACE_CHARS = 32_000

        fun initialize(
            applicationContext: Context,
            activityToBeLaunched: Class<*>,
        ) {
            // Idempotent: a repeated initialize must not wrap this
            // handler in itself, which would double-record every crash
            // and launch the crash screen twice.
            if (Thread.getDefaultUncaughtExceptionHandler() is GlobalExceptionHandler) return
            val handler = GlobalExceptionHandler(
                applicationContext,
                Thread.getDefaultUncaughtExceptionHandler() as Thread.UncaughtExceptionHandler,
                activityToBeLaunched,
            )
            Thread.setDefaultUncaughtExceptionHandler(handler)
        }

        fun getThrowableFromIntent(intent: Intent): Throwable? {
            return try {
                Json.decodeFromString(ThrowableSerializer, intent.getStringExtra(INTENT_EXTRA)!!)
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Wasn't able to retrieve throwable from intent" }
                null
            }
        }
    }
}
