package eu.kanade.tachiyomi.ui.system

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import com.startapp.sdk.adsbase.Ad
import com.startapp.sdk.adsbase.StartAppAd
import com.startapp.sdk.adsbase.adlisteners.AdDisplayListener
import com.startapp.sdk.adsbase.adlisteners.AdEventListener
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Start.io rewarded video, the ONLY ad format Verse ever shows.
 * Splash/return/autostitial are disabled in the manifest and never
 * enabled in code; an ad loads and shows only after the user taps
 * Claim in the System dashboard/popup. Completion is reported by the
 * SDK callback; XP itself is granted by the backend nonce flow.
 */
object StartIoRewarded {
    sealed interface Result {
        data object Completed : Result

        data object NotCompleted : Result

        data object Unavailable : Result
    }

    suspend fun show(context: Context): Result {
        val activity = context.findActivity() ?: return Result.Unavailable
        val ad = StartAppAd(activity)
        val loaded =
            suspendCancellableCoroutine { cont ->
                ad.loadAd(
                    StartAppAd.AdMode.REWARDED_VIDEO,
                    object : AdEventListener {
                        override fun onReceiveAd(ad: Ad) {
                            if (cont.isActive) cont.resume(true)
                        }

                        override fun onFailedToReceiveAd(ad: Ad?) {
                            if (cont.isActive) cont.resume(false)
                        }
                    },
                )
            }
        if (!loaded) return Result.Unavailable
        return suspendCancellableCoroutine { cont ->
            var completed = false
            ad.setVideoListener {
                completed = true
                if (cont.isActive) cont.resume(Result.Completed)
            }
            val shown =
                ad.showAd(
                    object : AdDisplayListener {
                        override fun adHidden(ad: Ad) {
                            if (!completed && cont.isActive) {
                                cont.resume(Result.NotCompleted)
                            }
                        }

                        override fun adDisplayed(ad: Ad) = Unit

                        override fun adClicked(ad: Ad) = Unit

                        override fun adNotDisplayed(ad: Ad) {
                            if (cont.isActive) cont.resume(Result.Unavailable)
                        }
                    },
                )
            if (!shown && cont.isActive) {
                cont.resume(Result.Unavailable)
            }
        }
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
