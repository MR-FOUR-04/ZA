package eu.kanade.tachiyomi.network

import okhttp3.Headers
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HeaderSanitizerTest {

    @Test
    fun `arabic referer url is percent encoded`() {
        val url = "https://animee4up.com/episode/انمي-saki-achiga-hen-episode-of-side-a--مترجمة1الحلقة-/"
        val sanitized = HeaderSanitizer.sanitizeValue("Referer", url)
        assertTrue(sanitized.all { it.code in 0x20..0x7E })
        assertTrue(sanitized.startsWith("https://animee4up.com/episode/%D8%A7%D9%86%D9%85%D9%8A-"))
        // The sanitized value must be accepted by OkHttp.
        Headers.Builder().add("Referer", sanitized).build()
    }

    @Test
    fun `already encoded sequences are not double encoded`() {
        val url = "https://example.com/episode/%D8%A7%D9%86%D9%85%D9%8A-1/"
        assertEquals(url, HeaderSanitizer.sanitizeUrl(url))
        assertEquals(url, HeaderSanitizer.sanitizeValue("Referer", url))
    }

    @Test
    fun `ascii values are unchanged`() {
        assertEquals(
            "Mozilla/5.0 (Linux; Android 14)",
            HeaderSanitizer.sanitizeValue("User-Agent", "Mozilla/5.0 (Linux; Android 14)"),
        )
        assertEquals(
            "https://example.com/watch?id=1&t=2",
            HeaderSanitizer.sanitizeUrl("https://example.com/watch?id=1&t=2"),
        )
    }

    @Test
    fun `spaces and crlf cannot break header strings`() {
        assertEquals(
            "https://example.com/a%20b",
            HeaderSanitizer.sanitizeValue("Referer", "https://example.com/a b"),
        )
        val injected = HeaderSanitizer.sanitizeValue("X-Test", "ok\r\nInjected: 1")
        assertFalse(injected.contains('\r'))
        assertFalse(injected.contains('\n'))
        Headers.Builder().add("X-Test", injected).build()
    }

    @Test
    fun `illegal header names are dropped`() {
        val pairs = HeaderSanitizer.sanitizePairs(
            listOf(
                "Referer" to "https://example.com/حلقة/",
                "Bad Name" to "x",
                "" to "y",
                "User-Agent" to "Verse",
            ),
        )
        assertEquals(listOf("Referer", "User-Agent"), pairs.map { it.first })
    }

    @Test
    fun `okhttp header error is recognized`() {
        val error = IllegalArgumentException(
            "Unexpected char 0x627 at 30 in Referer value: https://animee4up.com/episode/انمي-/",
        )
        assertTrue(HeaderSanitizer.isHeaderValueError(error))
        assertTrue(HeaderSanitizer.isHeaderValueError(RuntimeException(error)))
        assertFalse(HeaderSanitizer.isHeaderValueError(IllegalArgumentException("other")))
        assertFalse(HeaderSanitizer.isHeaderValueError(null))
    }
}
