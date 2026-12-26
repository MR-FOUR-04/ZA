package eu.kanade.tachiyomi.network

import okhttp3.Headers

/**
 * Makes extension-provided header names/values and page URLs safe to hand
 * to OkHttp, mpv, ffmpeg and external players.
 *
 * OkHttp rejects any header value containing a character outside
 * printable ASCII (plus tab) with
 * `IllegalArgumentException: Unexpected char 0x627 at 30 in Referer value: ...`.
 * Arabic sources routinely build a Referer from the episode page URL,
 * whose slug contains Arabic text, so merely constructing the headers
 * inside the extension throws and playback dies before it starts.
 *
 * Percent-encoding the non-ASCII bytes is the standard wire form of the
 * same URL, so servers see an equivalent Referer and nothing crashes.
 * Existing `%XX` sequences are left untouched (never double-encoded).
 */
object HeaderSanitizer {

    private val URL_HEADERS = setOf("referer", "referrer", "origin", "location")

    // RFC 7230 token characters, the only legal header-name characters.
    private fun isTokenChar(c: Char): Boolean =
        c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' ||
            c in "!#$%&'*+-.^_`|~"

    fun isValidHeaderName(name: String): Boolean =
        name.isNotEmpty() && name.all(::isTokenChar)

    /**
     * Percent-encode every character OkHttp would reject in a header
     * value: non-ASCII, control characters (including CR/LF, which would
     * also allow header injection into mpv/ffmpeg header strings) and DEL.
     * URL-valued headers additionally encode spaces and URL-unsafe ASCII.
     */
    fun sanitizeValue(name: String, value: String): String {
        val urlValued = name.lowercase() in URL_HEADERS
        return encode(value, urlValued)
    }

    /**
     * Percent-encode non-ASCII/control/space characters in a URL string
     * so it can be embedded in a header or passed to mpv/ffmpeg as-is.
     * Structural characters (`:/?#[]@!$&'()*+,;=-._~%`) are preserved.
     */

    /**
     * Join a source-relative work URL to its base URL safely.
     * Some sources store a bare numeric id as the work URL;
     * naive concatenation produced "https://site.com31342"
     * (ERR_NAME_NOT_RESOLVED). Bare ids open the source root,
     * where the user can still complete verification.
     */
    fun resolveSourceUrl(baseUrl: String, url: String): String {
        val trimmed = url.trim()
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            return sanitizeUrl(trimmed)
        }
        val base = baseUrl.trim().trimEnd('/')
        return when {
            trimmed.isEmpty() -> base
            trimmed.startsWith("/") -> sanitizeUrl(base + trimmed)
            trimmed.contains("/") -> sanitizeUrl("$base/$trimmed")
            else -> base
        }
    }

    fun sanitizeUrl(url: String): String {
        // Signed CDN tokens live in the query and may legitimately
        // contain | { } ^ ` characters; percent-encoding them
        // changes the signed value and the CDN answers 403. Encode
        // URL-unsafe ASCII only in the part before '?', and only
        // non-ASCII/control characters inside the query/fragment.
        val queryStart = url.indexOfFirst { it == '?' || it == '#' }
        if (queryStart == -1) return encode(url, urlValued = true)
        return encode(url.substring(0, queryStart), urlValued = true) +
            encode(url.substring(queryStart), urlValued = false)
    }

    private fun encode(value: String, urlValued: Boolean): String {
        // Fast path: already wire-safe.
        var needsEncoding = false
        for (c in value) {
            if (mustEncode(c, urlValued)) {
                needsEncoding = true
                break
            }
        }
        if (!needsEncoding) return value

        val out = StringBuilder(value.length + 16)
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (!mustEncode(c, urlValued)) {
                out.append(c)
                i++
                continue
            }
            // Encode one code point (surrogate pair safe) as UTF-8 %XX.
            val codePoint = Character.codePointAt(value, i)
            for (byte in String(Character.toChars(codePoint)).toByteArray(Charsets.UTF_8)) {
                out.append('%')
                out.append(HEX[(byte.toInt() shr 4) and 0xF])
                out.append(HEX[byte.toInt() and 0xF])
            }
            i += Character.charCount(codePoint)
        }
        return out.toString()
    }

    private fun mustEncode(c: Char, urlValued: Boolean): Boolean {
        if (c.code > 0x7E || c.code < 0x20) return true // non-ASCII, controls, DEL
        if (!urlValued) return false
        return c == ' ' || c == '"' || c == '<' || c == '>' || c == '\\' ||
            c == '^' || c == '`' || c == '{' || c == '|' || c == '}'
    }

    private const val HEX = "0123456789ABCDEF"

    /** Sanitized copy of [pairs], dropping headers with illegal names. */
    fun sanitizePairs(pairs: Iterable<Pair<String, String>>): List<Pair<String, String>> =
        pairs.mapNotNull { (name, value) ->
            val trimmed = name.trim()
            if (!isValidHeaderName(trimmed)) {
                null
            } else {
                trimmed to sanitizeValue(trimmed, value.trim())
            }
        }

    /** Rebuild [headers] with sanitized names/values. Never throws. */
    fun Headers.sanitized(): Headers {
        val builder = Headers.Builder()
        for ((name, value) in sanitizePairs(this)) {
            builder.add(name, value)
        }
        return builder.build()
    }

    /**
     * True when [error] is OkHttp rejecting a header name/value, e.g.
     * "Unexpected char 0x627 at 30 in Referer value: https://.../انمي-...".
     * Callers use this to retry once with percent-encoded URLs instead of
     * surfacing the raw exception and exiting.
     */
    fun isHeaderValueError(error: Throwable?): Boolean {
        var current = error
        while (current != null) {
            if (current is IllegalArgumentException) {
                val message = current.message ?: ""
                if (message.startsWith("Unexpected char") &&
                    (" value" in message || " name" in message)
                ) {
                    return true
                }
            }
            current = current.cause
        }
        return false
    }
}
