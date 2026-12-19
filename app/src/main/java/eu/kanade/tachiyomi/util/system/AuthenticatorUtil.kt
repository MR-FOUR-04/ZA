package eu.kanade.tachiyomi.util.system

import android.content.Context
import androidx.annotation.CallSuper
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators
import androidx.biometric.BiometricPrompt
import androidx.biometric.BiometricPrompt.AuthenticationError
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.suspendCancellableCoroutine
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.MR
import tachiyomi.i18n.confirm_lock_change

object AuthenticatorUtil {

    /**
     * A check to avoid double authentication on older APIs when confirming settings changes since
     * the biometric prompt is launched in a separate activity outside of the app.
     */
    var isAuthenticating = false

    /**
     * Launches biometric prompt.
     *
     * @param title String title that will be shown on the prompt
     * @param subtitle Optional string subtitle that will be shown on the prompt
     * @param confirmationRequired Whether require explicit user confirmation after passive biometric is recognized
     * @param callback Callback object to handle the authentication events
     */
    fun FragmentActivity.startAuthentication(
        title: String,
        subtitle: String? = null,
        confirmationRequired: Boolean = true,
        callback: AuthenticationCallback,
    ): BiometricPrompt? {
        // BiometricPrompt.authenticateInternal silently returns without
        // any callback when the fragment state has been saved (it only
        // logs "Called after onSaveInstanceState()"), which would leave
        // isAuthenticating stuck true and wedge every later lock check.
        // Fail closed instead: reset the flag and deliver the error the
        // platform never sends, so callers resume or close as locked.
        // The guard and the authenticate() call below run in the same
        // synchronous main-thread call stack, so the state cannot be
        // saved between the check and the platform's own check.
        if (isFinishing ||
            isDestroyed ||
            lifecycle.currentState == Lifecycle.State.DESTROYED ||
            supportFragmentManager.isStateSaved
        ) {
            isAuthenticating = false
            callback.onAuthenticationError(
                this,
                BiometricPrompt.ERROR_CANCELED,
                getString(androidx.biometric.R.string.default_error_msg),
            )
            return null
        }
        isAuthenticating = true
        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setAllowedAuthenticators(Authenticators.BIOMETRIC_WEAK or Authenticators.DEVICE_CREDENTIAL)
            .setConfirmationRequired(confirmationRequired)
            .build()
        val prompt = BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    callback.onAuthenticationError(this@startAuthentication, errorCode, errString)
                }

                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    callback.onAuthenticationSucceeded(this@startAuthentication, result)
                }
            },
        )
        prompt.authenticate(promptInfo)
        return prompt
    }

    @OptIn(InternalCoroutinesApi::class)
    suspend fun FragmentActivity.authenticate(
        title: String,
        subtitle: String? = stringResource(MR.strings.confirm_lock_change),
    ): Boolean = suspendCancellableCoroutine { cont ->
        if (!cont.isActive) return@suspendCancellableCoroutine
        if (!isAuthenticationSupported()) {
            // Fail closed: no lock/biometric on the device means the
            // protected change does not proceed. Callers that need a
            // friendlier message pre-check isAuthenticationSupported.
            cont.tryResume(false)?.let { cont.completeResume(it) }
            return@suspendCancellableCoroutine
        }

        // tryResume + completeResume everywhere: tryResume alone only
        // swaps in the completed state; completeResume(token) is what
        // flips the decision and dispatches the resumption (the
        // kotlinx-coroutines contract). The pair keeps tryResume's
        // atomicity: a duplicate platform callback, or one racing
        // cancellation, gets a null token instead of crashing on a
        // double resume. A synchronous launch failure fails closed
        // the same way.
        var prompt: BiometricPrompt? = null
        cont.invokeOnCancellation {
            // Cancellation can arrive off the main thread; dismiss
            // the prompt and clear the flag on main, where fragment
            // work belongs. cancelAuthentication also fires the error
            // callback, whose tryResume then returns null because the
            // continuation is already cancelled.
            ContextCompat.getMainExecutor(this@authenticate).execute {
                prompt?.cancelAuthentication()
                isAuthenticating = false
            }
        }
        try {
            prompt = startAuthentication(
                title,
                subtitle,
                callback = object : AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(
                        activity: FragmentActivity?,
                        result: BiometricPrompt.AuthenticationResult,
                    ) {
                        super.onAuthenticationSucceeded(activity, result)
                        cont.tryResume(true)?.let { cont.completeResume(it) }
                    }

                    override fun onAuthenticationError(
                        activity: FragmentActivity?,
                        errorCode: Int,
                        errString: CharSequence,
                    ) {
                        super.onAuthenticationError(activity, errorCode, errString)
                        activity?.toast(errString.toString())
                        cont.tryResume(false)?.let { cont.completeResume(it) }
                    }
                },
            )
        } catch (_: Exception) {
            isAuthenticating = false
            cont.tryResume(false)?.let { cont.completeResume(it) }
        }
        // Cancellation that landed while the prompt was launching ran
        // the handler above before `prompt` was assigned; close that
        // window so a cancelled caller never leaves a prompt up.
        if (cont.isCancelled) {
            prompt?.cancelAuthentication()
            isAuthenticating = false
        }
    }

    /**
     * Returns true if Class 2 biometric or credential lock is set and available to use
     */
    fun Context.isAuthenticationSupported(): Boolean {
        val authenticators = Authenticators.BIOMETRIC_WEAK or Authenticators.DEVICE_CREDENTIAL
        return BiometricManager.from(this).canAuthenticate(authenticators) == BiometricManager.BIOMETRIC_SUCCESS
    }

    /**
     * Authentication callback with extra check
     *
     * @see isAuthenticating
     */
    abstract class AuthenticationCallback {
        /**
         * Called when an unrecoverable error has been encountered and authentication has stopped.
         *
         *
         * After this method is called, no further events will be sent for the current
         * authentication session.
         *
         * @param activity  The activity that is currently hosting the prompt.
         * @param errorCode An integer ID associated with the error.
         * @param errString A human-readable string that describes the error.
         */
        @CallSuper
        open fun onAuthenticationError(
            activity: FragmentActivity?,
            @AuthenticationError errorCode: Int,
            errString: CharSequence,
        ) {
            isAuthenticating = false
        }

        /**
         * Called when the user has successfully authenticated.
         *
         *
         * After this method is called, no further events will be sent for the current
         * authentication session.
         *
         * @param activity The activity that is currently hosting the prompt.
         * @param result   An object containing authentication-related data.
         */
        @CallSuper
        open fun onAuthenticationSucceeded(
            activity: FragmentActivity?,
            result: BiometricPrompt.AuthenticationResult,
        ) {
            isAuthenticating = false
        }
    }
}
