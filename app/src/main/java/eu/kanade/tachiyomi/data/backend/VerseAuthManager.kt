package eu.kanade.tachiyomi.data.backend

import android.app.Activity
import android.content.Context
import android.content.MutableContextWrapper
import android.util.Base64
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import tachiyomi.domain.backend.model.UpdateProfileRequest
import tachiyomi.domain.backend.model.VerseUser
import java.security.SecureRandom

/** Verse sign-in state. Signed-out is the normal, fully functional default. */
sealed interface VerseAuthState {
    data object SignedOut : VerseAuthState

    data class SignedIn(
        val user: VerseUser,
        val needsUsername: Boolean,
    ) : VerseAuthState
}

sealed interface VerseSignInResult {
    data class Success(val needsUsername: Boolean) : VerseSignInResult

    /** User dismissed the Google account picker; not an error. */
    data object Cancelled : VerseSignInResult

    data class Failure(val errorCode: String) : VerseSignInResult
}

/**
 * Owns the Verse session lifecycle: Google sign-in via Credential Manager,
 * encrypted token persistence (through [VerseTokenStore]), sign-out and
 * account deletion. Sign-in is only ever started from the Profile screen.
 */
class VerseAuthManager(
    private val context: Context,
    private val config: VerseBackendConfig,
    private val api: VerseBackendApi,
    private val tokenStore: VerseTokenStore,
    private val onSignedIn: suspend () -> Unit = {},
    private val onSignedOut: suspend () -> Unit = {},
) {

    private val _state = MutableStateFlow<VerseAuthState>(
        tokenStore.load()?.let { session ->
            VerseAuthState.SignedIn(session.user, needsUsername = session.user.username == null)
        } ?: VerseAuthState.SignedOut,
    )
    val state: StateFlow<VerseAuthState> = _state.asStateFlow()

    init {
        // The API clears stored tokens when the backend rejects
        // the refresh token; mirror that here so the UI stops
        // presenting a signed-in profile whose every call fails,
        // and per-account cleanup (sync stop, local social data)
        // runs exactly as on a manual sign-out.
        api.onSessionInvalidated = {
            if (_state.value is VerseAuthState.SignedIn) {
                _state.value = VerseAuthState.SignedOut
                onSignedOut()
            }
        }
    }

    val currentUser: VerseUser?
        get() = (_state.value as? VerseAuthState.SignedIn)?.user

    val isSignedIn: Boolean
        get() = _state.value is VerseAuthState.SignedIn

    /**
     * Runs the Google account picker and exchanges the ID token for a Verse
     * session. [consentEmail] mirrors the backend contract: email is stored
     * only when Google returns it verified and the user consented.
     */
    suspend fun signIn(activity: Activity, consentEmail: Boolean = false): VerseSignInResult {
        if (!config.isSignInConfigured) {
            return VerseSignInResult.Failure("sign_in_not_configured")
        }
        val (idToken, nonce) = try {
            requestGoogleIdToken(activity)
        } catch (_: GetCredentialCancellationException) {
            return VerseSignInResult.Cancelled
        } catch (e: CancellationException) {
            // Scope cancelled (screen gone): unwind, never surface as a
            // spurious sign-in failure.
            throw e
        } catch (_: NoCredentialException) {
            return VerseSignInResult.Failure("no_google_account")
        } catch (e: GetCredentialException) {
            return VerseSignInResult.Failure(e.type)
        } catch (_: Exception) {
            return VerseSignInResult.Failure("google_sign_in_failed")
        }
        return exchangeToken(activity, idToken, nonce, consentEmail, allowReplayRetry = true)
    }

    /**
     * Exchanges an ID token for a Verse session. The backend records
     * each token as single-use, so a token burned by an earlier attempt
     * that failed after recording (transient server error, lost
     * response) comes back as token_replayed; one retry with a freshly
     * minted token (new nonce, new bytes) recovers instead of stranding
     * sign-in until the cached token expires.
     */
    private suspend fun exchangeToken(
        activity: Activity,
        idToken: String,
        nonce: String,
        consentEmail: Boolean,
        allowReplayRetry: Boolean,
    ): VerseSignInResult {
        return try {
            val response = api.signInWithGoogle(idToken, consentEmail, nonce)
            tokenStore.save(
                StoredVerseSession(
                    accessToken = response.accessToken,
                    refreshToken = response.refreshToken,
                    accessExpiresAtMs = System.currentTimeMillis() + response.expiresIn * 1000,
                    user = response.user,
                ),
            )
            _state.value = VerseAuthState.SignedIn(response.user, response.needsUsername)
            onSignedIn()
            VerseSignInResult.Success(response.needsUsername)
        } catch (e: CancellationException) {
            throw e
        } catch (e: VerseBackendException) {
            if (allowReplayRetry && e.errorCode == "token_replayed") {
                val (freshToken, freshNonce) = try {
                    requestGoogleIdToken(activity)
                } catch (_: GetCredentialCancellationException) {
                    return VerseSignInResult.Cancelled
                } catch (freshError: CancellationException) {
                    throw freshError
                } catch (_: Exception) {
                    return VerseSignInResult.Failure(e.errorCode)
                }
                return exchangeToken(activity, freshToken, freshNonce, consentEmail, allowReplayRetry = false)
            }
            VerseSignInResult.Failure(e.errorCode)
        } catch (_: Exception) {
            VerseSignInResult.Failure("network_error")
        }
    }

    /**
     * Authorized-accounts-first, per current Credential Manager
     * guidance: first ask only for accounts that have already
     * signed in to Verse; when none exist
     * ([NoCredentialException]), retry with the filter off so
     * any Google account on the device can sign up. A user
     * dismissal ([GetCredentialCancellationException]) is never
     * retried — it propagates as a cancellation.
     */
    private suspend fun requestGoogleIdToken(activity: Activity): Pair<String, String> {
        val credentialManager = CredentialManager.create(activity)
        // MutableContextWrapper avoids holding the Activity
        // across configuration changes during the system UI.
        val mutableContext = MutableContextWrapper(activity)
        try {
            return requestGoogleIdToken(
                credentialManager,
                mutableContext,
                filterByAuthorizedAccounts = true,
            )
        } catch (_: NoCredentialException) {
            // No previously authorized account: fall through to
            // the full account picker below.
        }
        return requestGoogleIdToken(
            credentialManager,
            mutableContext,
            filterByAuthorizedAccounts = false,
        )
    }

    private suspend fun requestGoogleIdToken(
        credentialManager: CredentialManager,
        activityContext: Context,
        filterByAuthorizedAccounts: Boolean,
    ): Pair<String, String> {
        val nonce = generateSecureRandomNonce()
        val googleIdOption = GetGoogleIdOption.Builder()
            .setServerClientId(config.googleWebClientId)
            .setFilterByAuthorizedAccounts(filterByAuthorizedAccounts)
            .setAutoSelectEnabled(false)
            .setNonce(nonce)
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()
        val result = credentialManager.getCredential(activityContext, request)
        val credential = result.credential
        check(
            credential is CustomCredential &&
                credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL,
        ) { "Unexpected credential type" }
        return GoogleIdTokenCredential.createFrom(credential.data).idToken to nonce
    }

    /**
     * A fresh cryptographically strong nonce per sign-in
     * request, bound into the ID token. The nonce travels with
     * the sign-in request and the backend rejects the token
     * unless its nonce claim matches exactly, proving the token
     * was minted for this attempt. Replay resistance itself
     * comes from the backend's single-use token store: each ID
     * token is recorded on first use and a second presentation
     * is rejected, so a captured token cannot be replayed.
     */
    private fun generateSecureRandomNonce(byteLength: Int = 32): String {
        val randomBytes = ByteArray(byteLength)
        SecureRandom().nextBytes(randomBytes)
        return Base64.encodeToString(
            randomBytes,
            Base64.NO_WRAP or Base64.URL_SAFE or Base64.NO_PADDING,
        )
    }

    /**
     * Tells Credential Manager the Verse session ended, so
     * providers clear any cached credential session (e.g.
     * automatic sign-in) and the next sign-in offers the full
     * account choice. Best-effort: a provider failure must
     * never block or fail sign-out itself.
     */
    private suspend fun clearCredentialState() {
        // Bounded: a hung provider call must not stall sign-out's
        // cleanup callbacks (local tokens are already cleared by the
        // time this runs). Cancellation of the caller's scope still
        // propagates; provider failures are swallowed as best-effort.
        try {
            withTimeoutOrNull(CLEAR_CREDENTIAL_TIMEOUT_MS) {
                CredentialManager.create(context.applicationContext)
                    .clearCredentialState(
                        ClearCredentialStateRequest(
                            ClearCredentialStateRequest.TYPE_CLEAR_CREDENTIAL_STATE,
                        ),
                    )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Best-effort: sign-out proceeds regardless.
        }
    }

    /** Refreshes the cached profile from /me; keeps the session on failure. */
    suspend fun refreshProfile() {
        if (!isSignedIn) return
        try {
            val me = api.getMe().user
            updateStoredUser(me)
        } catch (_: Exception) {
            // Offline or transient failure: keep showing the cached profile.
        }
    }

    suspend fun updateProfile(request: UpdateProfileRequest): VerseUser {
        val updated = api.updateMe(request).user
        updateStoredUser(updated)
        return updated
    }

    suspend fun uploadAvatar(bytes: ByteArray, contentType: String): String {
        val avatarUrl = api.uploadAvatar(bytes, contentType).avatarUrl
        currentUser?.let { updateStoredUser(it.copy(avatarUrl = avatarUrl)) }
        return avatarUrl
    }

    private fun updateStoredUser(user: VerseUser) {
        // No stored session means sign-out (or expiry) landed
        // while this update was in flight: never resurrect a
        // signed-in state that has no tokens behind it.
        val session = tokenStore.load() ?: return
        tokenStore.save(session.copy(user = user))
        _state.value = VerseAuthState.SignedIn(user, needsUsername = user.username == null)
    }

    suspend fun signOut() {
        if (config.isConfigured) {
            api.logoutCurrent()
        }
        tokenStore.clear()
        _state.value = VerseAuthState.SignedOut
        clearCredentialState()
        onSignedOut()
    }

    /** Deletes the account server-side (cascades all data), then signs out locally. */
    suspend fun deleteAccount() {
        api.deleteAccount()
        tokenStore.clear()
        _state.value = VerseAuthState.SignedOut
        clearCredentialState()
        onSignedOut()
    }

    private companion object {
        const val CLEAR_CREDENTIAL_TIMEOUT_MS = 5_000L
    }
}
