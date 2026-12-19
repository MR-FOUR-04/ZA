package eu.kanade.tachiyomi.network

import okhttp3.Response

/**
 * Exception that handles HTTP codes considered not successful by OkHttp.
 * Use it to have a standardized error message in the app across the extensions.
 *
 * @see Response.isSuccessful
 * @since extensions-lib 17
 * @param code [Int] the HTTP status code
 */
class HttpException(val code: Int) : IllegalStateException("HTTP error $code") {

    /**
     * The server's `Retry-After` wait in seconds when the
     * failed response carried one (or an `X-RateLimit-Reset`
     * instant on a 429, converted to a wait), so rate-limited
     * callers can honor the server's backoff instead of
     * guessing. Null when the response asked for no specific
     * wait. Set through the secondary constructor; the primary
     * constructor keeps its original signature for
     * already-compiled extensions.
     */
    var retryAfterSeconds: Long? = null
        private set

    constructor(code: Int, retryAfterSeconds: Long?) : this(code) {
        this.retryAfterSeconds = retryAfterSeconds
    }
}
