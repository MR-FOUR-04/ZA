package eu.kanade.tachiyomi.data.backend

/**
 * Source of the device's FCM registration token.
 *
 * Firebase Messaging is not part of the app yet: adding it requires a
 * google-services.json that does not exist, and the build must stay green
 * without one. The default provider therefore returns null and device
 * registration is skipped. When the Firebase project lands, implement
 * this interface with FirebaseMessaging.getInstance().token and register
 * it in AppModule; the backend call (POST /devices) is already wired.
 */
interface VersePushTokenProvider {
    suspend fun currentToken(): String?
}

class NoOpVersePushTokenProvider : VersePushTokenProvider {
    override suspend fun currentToken(): String? = null
}

/** Registers the current push token with the backend after sign-in. */
class VersePushRegistrar(
    private val config: VerseBackendConfig,
    private val api: VerseBackendApi,
    private val authManager: VerseAuthManager,
    private val tokenProvider: VersePushTokenProvider,
) {

    suspend fun registerIfPossible() {
        if (!config.isConfigured || !authManager.isSignedIn) return
        val token = tokenProvider.currentToken() ?: return
        try {
            api.registerDevice(token)
        } catch (_: Exception) {
            // Push registration is best-effort; retried on next sign-in.
        }
    }
}
