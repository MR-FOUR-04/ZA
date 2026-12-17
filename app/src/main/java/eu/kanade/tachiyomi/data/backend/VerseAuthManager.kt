package eu.kanade.tachiyomi.data.backend

import android.app.Activity
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import tachiyomi.domain.backend.model.UpdateProfileRequest
import tachiyomi.domain.backend.model.VerseUser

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
        val idToken = try {
            requestGoogleIdToken(activity)
        } catch (_: GetCredentialCancellationException) {
            return VerseSignInResult.Cancelled
        } catch (_: NoCredentialException) {
            return VerseSignInResult.Failure("no_google_account")
        } catch (e: GetCredentialException) {
            return VerseSignInResult.Failure(e.type)
        } catch (_: Exception) {
            return VerseSignInResult.Failure("google_sign_in_failed")
        }
        return try {
            val response = api.signInWithGoogle(idToken, consentEmail)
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
        } catch (e: VerseBackendException) {
            VerseSignInResult.Failure(e.errorCode)
        } catch (_: Exception) {
            VerseSignInResult.Failure("network_error")
        }
    }

    private suspend fun requestGoogleIdToken(activity: Activity): String {
        val googleIdOption = GetGoogleIdOption.Builder()
            .setServerClientId(config.googleWebClientId)
            .setFilterByAuthorizedAccounts(false)
            .setAutoSelectEnabled(false)
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()
        val result = CredentialManager.create(activity).getCredential(activity, request)
        val credential = result.credential
        check(
            credential is CustomCredential &&
                credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL,
        ) { "Unexpected credential type" }
        return GoogleIdTokenCredential.createFrom(credential.data).idToken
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
        tokenStore.load()?.let { tokenStore.save(it.copy(user = user)) }
        _state.value = VerseAuthState.SignedIn(user, needsUsername = user.username == null)
    }

    suspend fun signOut() {
        if (config.isConfigured) {
            api.logoutCurrent()
        }
        tokenStore.clear()
        _state.value = VerseAuthState.SignedOut
        onSignedOut()
    }

    /** Deletes the account server-side (cascades all data), then signs out locally. */
    suspend fun deleteAccount() {
        api.deleteAccount()
        tokenStore.clear()
        _state.value = VerseAuthState.SignedOut
        onSignedOut()
    }
}
