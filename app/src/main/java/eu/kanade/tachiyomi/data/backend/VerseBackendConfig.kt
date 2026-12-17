package eu.kanade.tachiyomi.data.backend

import eu.kanade.tachiyomi.BuildConfig

/**
 * Build-time configuration for the Verse Launch-2 backend.
 *
 * Both values come from Gradle properties (`-PverseBackendUrl`,
 * `-PverseGoogleWebClientId`) and default to empty. Empty means offline
 * mode: no network calls, social UI hidden, the app behaves exactly as
 * before. Sign-in additionally needs the Google Web client ID.
 */
class VerseBackendConfig(
    backendUrl: String = BuildConfig.VERSE_BACKEND_URL,
    googleWebClientId: String = BuildConfig.VERSE_GOOGLE_WEB_CLIENT_ID,
) {

    /** Normalized base URL without a trailing slash; empty when unset. */
    val baseUrl: String = backendUrl.trim().trimEnd('/')

    val googleWebClientId: String = googleWebClientId.trim()

    val isConfigured: Boolean
        get() = baseUrl.isNotEmpty()

    val isSignInConfigured: Boolean
        get() = isConfigured && googleWebClientId.isNotEmpty()
}
