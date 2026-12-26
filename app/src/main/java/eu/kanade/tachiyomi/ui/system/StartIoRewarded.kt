package eu.kanade.tachiyomi.ui.system

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import com.startapp.sdk.adsbase.Ad
import com.startapp.sdk.adsbase.StartAppAd
import com.startapp.sdk.adsbase.StartAppSDK
import com.startapp.sdk.adsbase.adlisteners.AdDisplayListener
import com.startapp.sdk.adsbase.adlisteners.AdEventListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import kotlin.coroutines.resume

/**
 * Start.io rewarded video, the ONLY ad format Verse ever shows.
 * Splash, return and autostitial stay disabled in the manifest and never
 * enabled in code; an ad loads and shows only after the user taps
 * Claim in the System dashboard/popup. Completion is reported by the
 * SDK callback; XP itself is granted by the backend nonce flow.
 *
 * Loading waits for the SDK init callback (the readiness signal),
 * retries with backoff on no-fill, and logs every failure reason so a
 * dead button is diagnosable instead of silent.
 */
object StartIoRewarded {
    private const val PREFS = "verse_system_ads"
    private const val KEY_CONSENT = "advanced_data_consent"
    private const val KEY_CONSENT_AT = "advanced_data_consent_at"
    private const val LOAD_TIMEOUT_MS = 20_000L
    private const val INIT_TIMEOUT_MS = 15_000L

    @Volatile
    private var initDeferred: CompletableDeferred<Boolean>? = null

    /** Null until the user answers our consent sheet once. */
    fun consentChoice(context: Context): Boolean? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return if (prefs.contains(KEY_CONSENT)) prefs.getBoolean(KEY_CONSENT, false) else null
    }

    fun saveConsentChoice(
        context: Context,
        advancedData: Boolean,
    ) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_CONSENT, advancedData)
            .putLong(KEY_CONSENT_AT, System.currentTimeMillis())
            .apply()
        if (initDeferred?.isCompleted == true) {
            applyConsent(context, advancedData)
        }
    }

    private fun applyConsent(
        context: Context,
        advancedData: Boolean,
    ) {
        val at = context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getLong(KEY_CONSENT_AT, System.currentTimeMillis())
        runCatching {
            StartAppSDK.setUserConsent(context, "pas", at, advancedData)
        }.onFailure { logcat(LogPriority.ERROR, it) { "Start.io consent failed" } }
    }

    /**
     * Lazy init: the SDK (and any consent box it owns) can only appear
     * after the user deliberately taps Watch, never on app entry.
     * Awaits the init callback before any load; a failed/timed-out init
     * is retryable on the next tap instead of permanent for the process.
     */
    private suspend fun ensureInitialized(context: Context): Boolean {
        initDeferred?.let { existing ->
            if (withTimeoutOrNull(INIT_TIMEOUT_MS) { existing.await() } == true) return true
            if (existing.isCompleted) initDeferred = null else return false
        }
        val deferred = CompletableDeferred<Boolean>()
        initDeferred = deferred
        val started = runCatching {
            StartAppSDK
                .initParams(context.applicationContext, "211482305")
                .setCallback {
                    logcat { "Start.io SDK ready" }
                    consentChoice(context)?.let { applyConsent(context, it) }
                    if (!deferred.isCompleted) deferred.complete(true)
                }
                .init()
        }.onFailure {
            logcat(LogPriority.ERROR, it) { "Start.io init failed" }
            if (!deferred.isCompleted) deferred.complete(false)
        }.isSuccess
        if (!started) {
            initDeferred = null
            return false
        }
        val ready = withTimeoutOrNull(INIT_TIMEOUT_MS) { deferred.await() } == true
        if (!ready) {
            logcat(LogPriority.ERROR) { "Start.io init timed out" }
            initDeferred = null
        }
        return ready
    }

    sealed interface Result {
        data object Completed : Result

        data object NotCompleted : Result

        data object Unavailable : Result
    }

    /** Preloads nothing visible; warms SDK init after consent is known. */
    suspend fun preload(context: Context) {
        if (consentChoice(context) == null) return
        ensureInitialized(context)
    }

    suspend fun show(context: Context): Result {
        val activity = context.findActivity() ?: return Result.Unavailable
        if (!ensureInitialized(activity)) return Result.Unavailable
        // Retry no-fill with backoff: a fresh app in a thin-fill region
        // often fills on a later attempt instead of the first.
        var ad: StartAppAd? = null
        for (attempt in 0..2) {
            if (attempt > 0) delay(2_000L * attempt)
            val candidate = StartAppAd(activity)
            if (load(candidate)) {
                ad = candidate
                break
            }
            logcat { "Start.io rewarded no-fill attempt $attempt" }
        }
        val loadedAd = ad ?: return Result.Unavailable
        return withTimeoutOrNull(120_000L) {
            suspendCancellableCoroutine { cont ->
                var completed = false
                loadedAd.setVideoListener {
                    completed = true
                    if (cont.isActive) cont.resume(Result.Completed)
                }
                val shown = loadedAd.showAd(
                    object : AdDisplayListener {
                        override fun adHidden(ad: Ad) {
                            if (!completed && cont.isActive) {
                                cont.resume(Result.NotCompleted)
                            }
                        }

                        override fun adDisplayed(ad: Ad) = Unit

                        override fun adClicked(ad: Ad) = Unit

                        override fun adNotDisplayed(ad: Ad) {
                            logcat(LogPriority.ERROR) { "Start.io ad not displayed" }
                            if (cont.isActive) cont.resume(Result.Unavailable)
                        }
                    },
                )
                if (!shown && cont.isActive) {
                    logcat(LogPriority.ERROR) { "Start.io showAd returned false" }
                    cont.resume(Result.Unavailable)
                }
            }
        } ?: Result.Unavailable
    }

    private suspend fun load(ad: StartAppAd): Boolean {
        return withTimeoutOrNull(LOAD_TIMEOUT_MS) {
            suspendCancellableCoroutine { cont ->
                ad.loadAd(
                    StartAppAd.AdMode.REWARDED_VIDEO,
                    object : AdEventListener {
                        override fun onReceiveAd(ad: Ad) {
                            logcat { "Start.io rewarded loaded" }
                            if (cont.isActive) cont.resume(true)
                        }

                        override fun onFailedToReceiveAd(ad: Ad?) {
                            logcat(LogPriority.ERROR) {
                                "Start.io rewarded failed to load (no-fill or network)"
                            }
                            if (cont.isActive) cont.resume(false)
                        }
                    },
                )
            }
        } == true
    }

    private fun Context.findActivity(): Activity? {
        var ctx: Context? = this
        while (ctx is ContextWrapper) {
            if (ctx is Activity) return ctx
            ctx = ctx.baseContext
        }
        return ctx as? Activity
    }
}
