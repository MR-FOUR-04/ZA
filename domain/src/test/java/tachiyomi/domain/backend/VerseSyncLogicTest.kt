package tachiyomi.domain.backend

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tachiyomi.domain.backend.model.SyncLibraryEntry
import tachiyomi.domain.backend.model.SyncProgress
import tachiyomi.domain.backend.model.VerseAuthLogic
import tachiyomi.domain.backend.model.VerseSyncLogic
import tachiyomi.domain.backend.model.VerseWorkKey

class VerseSyncLogicTest {

    private fun entry(
        sourceId: String = "1",
        url: String = "/solo",
        title: String = "Solo Leveling",
        updatedAt: Long = 100,
        deleted: Boolean = false,
        number: Double = 12.0,
    ) = SyncLibraryEntry(
        sourceId = sourceId,
        url = url,
        title = title,
        type = SyncLibraryEntry.TYPE_MANGA,
        status = SyncLibraryEntry.STATUS_READING,
        progress = SyncProgress(number = number, position = 3.0),
        anilistId = 105398,
        deleted = deleted,
        updatedAt = updatedAt,
    )

    @Test
    fun `incoming wins only when strictly newer`() {
        VerseSyncLogic.incomingWins(101, 100) shouldBe true
        VerseSyncLogic.incomingWins(100, 100) shouldBe false
        VerseSyncLogic.incomingWins(99, 100) shouldBe false
        VerseSyncLogic.incomingWins(1, null) shouldBe true
    }

    @Test
    fun `merge applies LWW per entry key`() {
        val stored = mapOf(entry().key to entry(updatedAt = 100))
        val merged = VerseSyncLogic.merge(
            stored,
            listOf(
                entry(updatedAt = 90, number = 5.0),
                entry(url = "/other", updatedAt = 10),
            ),
        )
        merged[entry().key]?.progress?.number shouldBe 12.0
        merged["1|/other"]?.updatedAt shouldBe 10

        val mergedNewer = VerseSyncLogic.merge(stored, listOf(entry(updatedAt = 200, number = 20.0)))
        mergedNewer[entry().key]?.progress?.number shouldBe 20.0
    }

    @Test
    fun `next updatedAt never moves backwards`() {
        VerseSyncLogic.nextUpdatedAt(null, 50) shouldBe 50
        VerseSyncLogic.nextUpdatedAt(100, 50) shouldBe 101
        VerseSyncLogic.nextUpdatedAt(100, 150) shouldBe 150
    }

    @Test
    fun `diff emits changes and tombstones only`() {
        val previous = mapOf(
            entry().key to entry(updatedAt = 100),
            entry(url = "/gone").key to entry(url = "/gone", updatedAt = 80),
        )
        val current = mapOf(
            entry().key to entry(updatedAt = 100),
            entry(url = "/new").key to entry(url = "/new", updatedAt = 0),
        )
        val changed = VerseSyncLogic.diff(previous, current, nowMs = 500)
        changed.size shouldBe 2
        changed.first { it.url == "/new" }.updatedAt shouldBe 500
        val tombstone = changed.first { it.url == "/gone" }
        tombstone.deleted shouldBe true
        tombstone.updatedAt shouldBe 500
    }

    @Test
    fun `diff ignores timestamp-only differences`() {
        val previous = mapOf(entry().key to entry(updatedAt = 100))
        val current = mapOf(entry().key to entry(updatedAt = 999))
        VerseSyncLogic.diff(previous, current, nowMs = 1000) shouldBe emptyList()
    }

    @Test
    fun `push chunking respects backend batch limit`() {
        val entries = (1..1001).map { entry(url = "/$it") }
        val chunks = VerseSyncLogic.chunkForPush(entries)
        chunks.map { it.size } shouldBe listOf(500, 500, 1)
    }

    @Test
    fun `backoff grows and caps`() {
        VerseSyncLogic.backoffMs(0) shouldBe 30_000L
        VerseSyncLogic.backoffMs(1) shouldBe 120_000L
        VerseSyncLogic.backoffMs(2) shouldBe 600_000L
        VerseSyncLogic.backoffMs(9) shouldBe 1_800_000L
    }

    @Test
    fun `refresh decision uses skew window`() {
        VerseAuthLogic.shouldRefresh(expiresAtMs = 1_000_000, nowMs = 0) shouldBe false
        VerseAuthLogic.shouldRefresh(expiresAtMs = 60_000, nowMs = 0) shouldBe true
        VerseAuthLogic.shouldRefresh(expiresAtMs = 59_999, nowMs = 0) shouldBe true
    }

    @Test
    fun `only first 401 retries after refresh`() {
        VerseAuthLogic.shouldRetryAfterRefresh(401, alreadyRetried = false) shouldBe true
        VerseAuthLogic.shouldRetryAfterRefresh(401, alreadyRetried = true) shouldBe false
        VerseAuthLogic.shouldRetryAfterRefresh(500, alreadyRetried = false) shouldBe false
    }

    @Test
    fun `work key prefers anilist id`() {
        VerseWorkKey.forWork(105398, "Solo Leveling", "manga") shouldBe "anilist:105398"
    }

    @Test
    fun `work key title normalization mirrors backend`() {
        VerseWorkKey.forWork(null, "  Solo   Leveling!! ", "manga") shouldBe "title:solo leveling|manga"
        VerseWorkKey.forWork(null, "Pokémon", "anime") shouldBe "title:pokemon|anime"
        VerseWorkKey.forWork(0, "One Piece", "anime") shouldBe "title:one piece|anime"
    }
}
