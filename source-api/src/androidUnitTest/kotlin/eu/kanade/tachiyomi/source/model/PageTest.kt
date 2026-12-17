package eu.kanade.tachiyomi.source.model

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PageTest {

    @Test
    fun `new-style page has no index`() {
        val page = Page(url = "/p/1", imageUrl = "https://example.com/1.jpg")

        assertThrows(IllegalStateException::class.java) { page.index }
    }

    @Test
    fun `app-numbered page keeps its index`() {
        val page = Page(3, "/p/4", "https://example.com/4.jpg", musicKey = null)

        assertEquals(3, page.index)
    }

    @Test
    fun `legacy constructor keeps index and uri slot`() {
        @Suppress("DEPRECATION")
        val page = Page(0, "/p/1")

        assertEquals(0, page.index)
    }

    @Test
    fun `error state carries the throwable`() {
        val page = Page(url = "/p/1")
        val error = IllegalStateException("boom")

        page.status = Page.State.Error(error)

        val status = page.status
        assertTrue(status is Page.State.Error)
        assertEquals(error, (status as Page.State.Error).error)
    }

    @Test
    fun `serialization round-trip preserves legacy index and music key`() {
        val json = Json { ignoreUnknownKeys = true }
        val page = Page(2, "/p/3", "https://example.com/3.jpg", "track-1")

        val decoded = json.decodeFromString<Page>(json.encodeToString(page))

        assertEquals(2, decoded.index)
        assertEquals("/p/3", decoded.url)
        assertEquals("https://example.com/3.jpg", decoded.imageUrl)
        assertEquals("track-1", decoded.musicKey)
    }

    @Test
    fun `pre-rework cache json still decodes`() {
        val json = Json { ignoreUnknownKeys = true }
        val legacyJson = """{"index":5,"url":"/p/6","imageUrl":"https://example.com/6.jpg"}"""

        val decoded = json.decodeFromString<Page>(legacyJson)

        assertEquals(5, decoded.index)
        assertEquals("/p/6", decoded.url)
        assertEquals(null, decoded.musicKey)
    }
}
