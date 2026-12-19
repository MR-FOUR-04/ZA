package tachiyomi.domain.home

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tachiyomi.domain.library.unified.UnifiedLibraryLogic
import tachiyomi.domain.work.model.WorkType

class HomeSectionLogicTest {

    private fun entry(
        title: String,
        lastActivity: Long = 0,
        unread: Long = 0,
        read: Long = 0,
        latestUpload: Long = 0,
    ) = UnifiedLibraryLogic.Entry(
        manga = null,
        anime = null,
        type = WorkType.MANGA,
        title = title,
        lastActivity = lastActivity,
        dateAdded = 0,
        unreadCount = unread,
        totalCount = 0,
        readCount = read,
        latestUpload = latestUpload,
    )

    @Test
    fun `newChapters keeps only fresh unread within the window`() {
        val now = 1_000_000_000L
        val day = 24L * 60 * 60 * 1000
        val entries = listOf(
            entry("fresh", unread = 2, latestUpload = now - day),
            entry("stale", unread = 2, latestUpload = now - 30 * day),
            entry("read", unread = 0, latestUpload = now - day),
        )
        HomeSectionLogic.newChapters(entries, now).map { it.title } shouldBe listOf("fresh")
    }

    @Test
    fun `becauseSeeds caps at two distinct recent titles`() {
        val entries = listOf(
            entry("A", lastActivity = 10, read = 1),
            entry("B", lastActivity = 30, read = 1),
            entry("a", lastActivity = 40, read = 1),
            entry("C", lastActivity = 20, read = 0),
        )
        HomeSectionLogic.becauseSeeds(entries).map { it.title } shouldBe listOf("a", "B")
    }
}
