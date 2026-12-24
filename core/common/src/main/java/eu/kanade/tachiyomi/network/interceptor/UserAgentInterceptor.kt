package eu.kanade.tachiyomi.network.interceptor

import eu.kanade.tachiyomi.network.HeaderSanitizer
import okhttp3.Interceptor
import okhttp3.Response

class UserAgentInterceptor(
    private val defaultUserAgentProvider: () -> String,
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val originalRequest = chain.request()

        return if (originalRequest.header("User-Agent").isNullOrEmpty()) {
            // The UA is a free-text user setting: a pasted value with
            // non-ASCII or a newline made addHeader throw and broke
            // every request. Sanitize, and fall back when blank.
            val userAgent = HeaderSanitizer.sanitizeValue("User-Agent", defaultUserAgentProvider())
                .ifBlank { FALLBACK_USER_AGENT }
            val newRequest = originalRequest
                .newBuilder()
                .removeHeader("User-Agent")
                .addHeader("User-Agent", userAgent)
                .build()
            chain.proceed(newRequest)
        } else {
            chain.proceed(originalRequest)
        }
    }

    private companion object {
        const val FALLBACK_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:136.0) Gecko/20100101 Firefox/136.0"
    }
}
