package eu.kanade.tachiyomi.data.coil

import eu.kanade.tachiyomi.network.HeaderSanitizer
import eu.kanade.tachiyomi.network.HeaderSanitizer.sanitized
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Response
import java.io.File

/**
 * Shared cover-request plumbing for [MangaCoverFetcher] and
 * [AnimeImageFetcher].
 *
 * Field report 2026-12-25: many Home/search covers rendered as blank
 * navy rectangles. The fetchers already sent the owning source's
 * headers, but four gaps still killed covers silently:
 * - relative or protocol-relative thumbnail URLs were treated as
 *   local files (or rejected) instead of being resolved against the
 *   source's base URL;
 * - no Referer was sent unless the extension set one itself, so
 *   hotlink-protected CDNs answered 403;
 * - a 200 HTML challenge/error page (or an empty body) was written
 *   into the disk/library cover cache and then served forever,
 *   decode-failing on every open with no re-download;
 * - one failed attempt was final, even when dropping the source
 *   headers (or upgrading http to https) would have worked.
 */
internal object CoverFetchSupport {

    /**
     * Absolute, wire-safe cover URL, or null when [raw] is not a
     * network URL at all (local file path, content URI, blank) so the
     * caller can fall back to file handling. Relative and
     * protocol-relative URLs resolve against [baseUrl] (the owning
     * source's site root). Non-ASCII/space characters in the
     * path/query are percent-encoded; the authority is left alone so
     * IDN hosts still punycode through OkHttp.
     */
    fun resolveCoverUrl(raw: String?, baseUrl: String?): String? {
        val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val absolute = when {
            trimmed.startsWith("//") -> "https:$trimmed"

            trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true) -> trimmed

            trimmed.startsWith("file://", ignoreCase = true) ||
                trimmed.startsWith("content", ignoreCase = true) -> return null

            baseUrl.isNullOrBlank() -> return null

            else -> {
                val base = (baseUrl.trim().trimEnd('/') + "/").toHttpUrlOrNull() ?: return null
                base.resolve(trimmed)?.toString() ?: return null
            }
        }
        val authorityEnd = absolute.indexOf('/', absolute.indexOf("://") + 3)
        return if (authorityEnd < 0) {
            absolute
        } else {
            absolute.substring(0, authorityEnd) +
                HeaderSanitizer.sanitizeUrl(absolute.substring(authorityEnd))
        }
    }

    /**
     * Sanitized source headers plus a Referer pointing at the source
     * site root when the extension did not set one: most cover CDNs
     * hotlink-check exactly that. Sanitizing matters because Arabic
     * sources build Referer values from Arabic slugs, which OkHttp
     * would otherwise reject while building the request.
     */
    fun coverHeaders(sourceHeaders: Headers?, baseUrl: String?): Headers {
        val builder = Headers.Builder()
        val sanitized = sourceHeaders?.sanitized()
        if (sanitized != null) {
            for ((name, value) in sanitized) {
                builder.add(name, value)
            }
        }
        if (sanitized?.get("Referer") == null && !baseUrl.isNullOrBlank()) {
            val referer = baseUrl.trim().trimEnd('/') + "/"
            builder.add("Referer", HeaderSanitizer.sanitizeValue("Referer", referer))
        }
        return builder.build()
    }

    /**
     * Bare retry headers: only the source's User-Agent, no Referer
     * and no cookies/session headers. Some CDNs 403 precisely
     * because of a foreign Referer or an extension's extra headers,
     * so the one retry drops everything else.
     */
    fun minimalHeaders(sourceHeaders: Headers?): Headers {
        val builder = Headers.Builder()
        val userAgent = sourceHeaders?.get("User-Agent")
        if (!userAgent.isNullOrBlank()) {
            builder.add("User-Agent", HeaderSanitizer.sanitizeValue("User-Agent", userAgent))
        }
        return builder.build()
    }

    /** http -> https for the retry; other URLs unchanged. */
    fun httpsUpgraded(url: String): String =
        if (url.startsWith("http://", ignoreCase = true)) {
            "https://" + url.substring("http://".length)
        } else {
            url
        }

    /**
     * True when the response body actually looks like an image.
     * Content-Type alone is not trusted either way (CDNs serve
     * images as application/octet-stream and challenge pages as
     * 200 text/html), so known signatures also pass. Callers must
     * check this before writing anything to a cover cache.
     */
    fun isImageResponse(response: Response): Boolean {
        val contentType = response.header("Content-Type")
            ?.substringBefore(';')?.trim()?.lowercase()
        val head = try {
            response.peekBody(32).bytes()
        } catch (e: Exception) {
            ByteArray(0)
        }
        if (head.isEmpty()) return false
        return contentType?.startsWith("image/") == true || hasImageSignature(head)
    }

    /** True when [file] exists and starts with an image signature. */
    fun isImageFile(file: File): Boolean {
        if (!file.isFile || file.length() == 0L) return false
        val head = try {
            file.inputStream().use { input ->
                val buffer = ByteArray(32)
                val read = input.read(buffer)
                if (read <= 0) ByteArray(0) else buffer.copyOf(read)
            }
        } catch (e: Exception) {
            ByteArray(0)
        }
        return head.isNotEmpty() && hasImageSignature(head)
    }

    private fun hasImageSignature(head: ByteArray): Boolean {
        fun startsWith(vararg bytes: Int): Boolean =
            head.size >= bytes.size && bytes.indices.all { head[it] == bytes[it].toByte() }
        fun asciiAt(offset: Int, text: String): Boolean =
            head.size >= offset + text.length &&
                text.indices.all { head[offset + it] == text[it].code.toByte() }

        return startsWith(0xFF, 0xD8, 0xFF) || // JPEG
            startsWith(0x89, 0x50, 0x4E, 0x47) || // PNG
            asciiAt(0, "GIF8") || // GIF
            (asciiAt(0, "RIFF") && asciiAt(8, "WEBP")) || // WebP
            asciiAt(0, "BM") || // BMP
            startsWith(0x00, 0x00, 0x01, 0x00) || // ICO
            startsWith(0xFF, 0x0A) || // JPEG XL codestream
            (
                asciiAt(4, "ftyp") && ( // AVIF / HEIF family
                    asciiAt(8, "avif") || asciiAt(8, "avis") ||
                        asciiAt(8, "heic") || asciiAt(8, "heix") ||
                        asciiAt(8, "mif1") || asciiAt(8, "msf1")
                    )
                ) ||
            asciiAt(0, "<svg") ||
            (asciiAt(0, "<?xml") && String(head, Charsets.UTF_8).contains("<svg"))
    }
}
