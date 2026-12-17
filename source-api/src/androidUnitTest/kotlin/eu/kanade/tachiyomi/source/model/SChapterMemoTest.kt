package eu.kanade.tachiyomi.source.model

import eu.kanade.tachiyomi.util.EMPTY
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test

class SChapterMemoTest {

    @Test
    fun `new chapter defaults to empty memo and no music`() {
        val chapter = SChapter.create()

        assertEquals(JsonObject.EMPTY, chapter.memo)
        assertFalse(chapter.hasMusic)
    }

    @Test
    fun `copyFrom carries memo and hasMusic`() {
        val memo = JsonObject(mapOf("token" to JsonPrimitive("abc")))
        val source = SChapter.create().apply {
            url = "/c/1"
            name = "Chapter 1"
            this.memo = memo
            hasMusic = true
        }

        val copy = SChapter.create().apply { copyFrom(source) }

        assertEquals(memo, copy.memo)
        assertEquals(true, copy.hasMusic)
    }
}
