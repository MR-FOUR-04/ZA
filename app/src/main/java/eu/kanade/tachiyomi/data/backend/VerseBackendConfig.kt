package eu.kanade.tachiyomi.data.backend

import eu.kanade.tachiyomi.BuildConfig
import java.net.URI

/**
 * Build-time configuration for the Verse Launch-2 backend.
 *
 * Both values come from Gradle properties (`-PverseBackendUrl`,
 * `-PverseGoogleWebClientId`) and default to empty. Empty means offline
 * mode: no network calls, social UI hidden, the app behaves exactly as
 * before. Sign-in additionally needs the Google Web client ID.
 *
 * The backend carries the update anchor (the published APK SHA-256) and
 * account sessions, so only an `https` base URL is accepted: a non-https
 * or malformed value is rejected and the backend counts as unconfigured,
 * which makes every config fetch fail closed instead of trusting a
 * plaintext or spoofable endpoint.
 */
class VerseBackendConfig(
    backendUrl: String = BuildConfig.VERSE_BACKEND_URL,
    googleWebClientId: String = BuildConfig.VERSE_GOOGLE_WEB_CLIENT_ID,
) {

    /** Normalized https base URL without a trailing slash; empty when unset or rejected. */
    val baseUrl: String = backendUrl.trim().trimEnd('/').takeIf { isHttpsUrl(it) }.orEmpty()

    val googleWebClientId: String = googleWebClientId.trim()

    val isConfigured: Boolean
        get() = baseUrl.isNotEmpty()

    val isSignInConfigured: Boolean
        get() = isConfigured && googleWebClientId.isNotEmpty()

    private companion object {
        fun isHttpsUrl(url: String): Boolean {
            if (url.isEmpty()) return false
            val uri = runCatching { URI(url) }.getOrNull() ?: return false
            return uri.scheme?.equals("https", ignoreCase = true) == true &&
                !uri.host.isNullOrEmpty()
        }
    }
}
