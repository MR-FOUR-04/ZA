package tachiyomi.domain.items.chapter

import eu.kanade.tachiyomi.util.EMPTY
import io.kotest.matchers.shouldBe
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.jupiter.api.Test
import tachiyomi.domain.items.chapter.interactor.ShouldUpdateDbChapter
import tachiyomi.domain.items.chapter.model.Chapter

class ChapterMemoTest {

    private fun chapter(memo: JsonObject) = Chapter.create().copy(
        id = 1L,
        mangaId = 2L,
        url = "/c/1",
        name = "Chapter 1",
        memo = memo,
    )

    @Test
    fun `memo change alone triggers a chapter update`() {
        val shouldUpdate = ShouldUpdateDbChapter()
        val db = chapter(JsonObject.EMPTY)
        val fromSource = chapter(JsonObject(mapOf("token" to JsonPrimitive("x"))))

        shouldUpdate.await(db, fromSource) shouldBe true
        shouldUpdate.await(db, chapter(JsonObject.EMPTY)) shouldBe false
    }

    @Test
    fun `chapter update carries memo through toChapterUpdate`() {
        val memo = JsonObject(mapOf("token" to JsonPrimitive("x")))
        val update = tachiyomi.domain.items.chapter.model.ChapterUpdate(
            id = 1L,
            memo = memo,
        )

        update.memo shouldBe memo
    }
}
