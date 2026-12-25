package tachiyomi.domain.panel

import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PanelIdentityTest {

    @Test
    fun `work key reuses canonical ratings key`() {
        assertEquals("anilist:30002", PanelIdentity.workKey(30002L, "Berserk"))
        assertEquals(
            PanelIdentity.workKey(null, "Solo Leveling!"),
            PanelIdentity.workKey(null, "solo leveling"),
        )
        assertTrue(PanelIdentity.workKey(null, "Solo Leveling").endsWith("|manga"))
    }

    @Test
    fun `chapter key uses normalized number when recognized`() {
        assertEquals("n:12", PanelIdentity.chapterKey(12.0, "Chapter 12 - Dawn"))
        assertEquals("n:12.5", PanelIdentity.chapterKey(12.5, "Chapter 12.5"))
        assertEquals("n:0", PanelIdentity.chapterKey(0.0, "Prologue"))
        // Same number from another source/scanlator keys identically.
        assertEquals(
            PanelIdentity.chapterKey(7.0, "الفصل 7"),
            PanelIdentity.chapterKey(7.0, "Chapter 7 [Clean]"),
        )
    }

    @Test
    fun `chapter key falls back to name hash`() {
        val a = PanelIdentity.chapterKey(-1.0, "Side Story: Dawn")
        val b = PanelIdentity.chapterKey(-1.0, "side story dawn")
        assertEquals(a, b)
        assertTrue(a.startsWith("name:"))
        assertNotEquals(a, PanelIdentity.chapterKey(-1.0, "Side Story: Dusk"))
    }

    @Test
    fun `panel key is stable and page-sensitive`() {
        val work = PanelIdentity.workKey(null, "Solo Leveling")
        val chapter = PanelIdentity.chapterKey(12.0, "Chapter 12")
        assertEquals(
            PanelIdentity.panelKey(work, chapter, 4),
            PanelIdentity.panelKey(work, chapter, 4),
        )
        assertNotEquals(
            PanelIdentity.panelKey(work, chapter, 4),
            PanelIdentity.panelKey(work, chapter, 5),
        )
        assertEquals(64, PanelIdentity.panelKey(work, chapter, 4).length)
    }

    @Test
    fun `slug and deep link use western digits`() {
        assertEquals("solo-leveling", PanelIdentity.slug("Solo Leveling!"))
        assertEquals("the-beginning-after-the-end", PanelIdentity.slug("The  Beginning—After the End"))
        assertEquals("work", PanelIdentity.slug("!!!"))
        // Exact title in ?t=; chapter/page are not emitted (nothing
        // downstream consumes them yet).
        assertEquals(
            "https://asgardverse.com/w/solo-leveling?t=Solo%20Leveling",
            PanelIdentity.deepLink("Solo Leveling", 12.0, 4),
        )
        assertEquals(
            "https://asgardverse.com/w/solo-leveling?t=Solo%20Leveling",
            PanelIdentity.deepLink("Solo Leveling", -1.0, -1),
        )
        assertTrue(
            PanelIdentity.deepLink("Re:Zero − Starting Life", 1.0, 0)
                .contains("?t=Re%3AZero"),
        )
        assertEquals("solo leveling", PanelIdentity.titleFromSlug("solo-leveling"))
    }

    @Test
    fun `crop rect clamps and enforces minimum size`() {
        val rect = PanelCropRect(-0.5f, 0.2f, 1.4f, 0.21f).clamped()
        assertEquals(0f, rect.left)
        assertEquals(1f, rect.right)
        assertTrue(rect.height >= PanelCropRect.MIN_SIZE)
        assertTrue(rect.isUsable)

        val drag = PanelCropRect.fromCorners(0.8f, 0.9f, 0.2f, 0.1f)
        assertEquals(0.2f, drag.left, 0.001f)
        assertEquals(0.1f, drag.top, 0.001f)
        assertEquals(0.8f, drag.right, 0.001f)
        assertEquals(0.9f, drag.bottom, 0.001f)
    }

    @Test
    fun `crop rect to pixels stays inside image`() {
        val pixels = PanelCropRect(0.25f, 0.5f, 1f, 1f).toPixels(1080, 2000)
        assertEquals(listOf(270, 1000, 810, 1000), pixels.toList())
        val edge = PanelCropRect.WHOLE_PAGE.toPixels(100, 100)
        assertEquals(listOf(0, 0, 100, 100), edge.toList())
    }

    @Test
    fun `smart crop unions bubbles with padding`() {
        val rect = PanelCropRect.smartCrop(
            listOf(
                intArrayOf(100, 200, 300, 100),
                intArrayOf(500, 600, 200, 100),
            ),
            padding = 0.05f,
        )!!
        assertEquals(0.05f, rect.left, 0.001f)
        assertEquals(0.15f, rect.top, 0.001f)
        assertEquals(0.75f, rect.right, 0.001f)
        assertEquals(0.75f, rect.bottom, 0.001f)
        assertNull(PanelCropRect.smartCrop(emptyList()))
        assertNull(PanelCropRect.smartCrop(listOf(intArrayOf(0, 0, 0, 0))))
    }

    @Test
    fun `spoiler spans mask and reveal`() {
        val body = "Wait, [spoiler]he dies[/spoiler] really?"
        assertTrue(PanelSpoiler.hasSpan(body))
        assertFalse(PanelSpoiler.hasSpan("no spoilers here"))
        val masked = PanelSpoiler.masked(body)
        assertFalse(masked.contains("dies"))
        assertTrue(masked.startsWith("Wait, "))
        assertEquals("Wait, he dies really?", PanelSpoiler.revealed(body))
    }

    @Test
    fun `reaction codes are the backend six`() {
        assertEquals(
            listOf("love", "laugh", "shock", "sad", "angry", "fire"),
            PanelReactions.CODES,
        )
        assertTrue(PanelReactions.isValid("love"))
        assertTrue(PanelReactions.isValid("angry"))
        // Pre-alignment client codes are rejected by the backend.
        assertFalse(PanelReactions.isValid("heart"))
        assertFalse(PanelReactions.isValid("cry"))
        assertFalse(PanelReactions.isValid("skull"))
        assertFalse(PanelReactions.isValid(null))
    }

    @Test
    fun `backend chapter number maps unnumbered to zero`() {
        assertEquals(12.0, PanelIdentity.chapterNumber(12.0))
        assertEquals(12.5, PanelIdentity.chapterNumber(12.5))
        assertEquals(0.0, PanelIdentity.chapterNumber(0.0))
        // Name-only chapters: backend rejects negatives, so 0.0.
        assertEquals(0.0, PanelIdentity.chapterNumber(-1.0))
        assertEquals(0.0, PanelIdentity.chapterNumber(Double.NaN))
        assertEquals(100000.0, PanelIdentity.chapterNumber(200000.0))
        // Server rounds to 3 decimals; client matches.
        assertEquals(12.346, PanelIdentity.chapterNumber(12.3456), 0.0001)
    }

    @Test
    fun `threads build one level and promote orphans`() {
        fun comment(id: String, parentId: String? = null) =
            PanelCommentDto(id = id, parentId = parentId, body = id)
        val flat = listOf(
            comment("a"),
            comment("b", parentId = "a"),
            comment("c"),
            comment("d", parentId = "missing"),
            comment("e", parentId = "a"),
            comment("a"), // duplicate from overlapping cursor page
        )
        val threads = PanelThreads.build(flat)
        assertEquals(listOf("a", "c", "d"), threads.map { it.id })
        assertEquals(listOf("b", "e"), threads[0].replies.map { it.id })
        assertTrue(threads[0].replies.all { it.replies.isEmpty() })
    }

    @Test
    fun `work key fallback for empty normalized title and overlong key`() {
        // Symbols-only titles normalize to nothing; they must not
        // all collapse into one shared thread.
        val a = PanelIdentity.workKey(null, "!!!")
        val b = PanelIdentity.workKey(null, "???")
        assertNotEquals(a, b)
        assertTrue(a.startsWith("title:hash:"))
        assertEquals(a, PanelIdentity.workKey(null, "!!!"))
        // Normal titles keep the canonical key byte-identical.
        assertEquals("title:solo leveling|manga", PanelIdentity.workKey(null, "Solo Leveling"))
        // Over-long keys hash down under the cap, deterministically.
        val long = PanelIdentity.workKey(null, "word ".repeat(120).trim())
        assertTrue(long.length <= PanelIdentity.MAX_WORK_KEY_LENGTH)
        assertEquals(long, PanelIdentity.workKey(null, "word ".repeat(120).trim()))
    }

    @Test
    fun `recognized chapter and page clamp`() {
        assertTrue(PanelIdentity.isRecognizedChapter(0.0))
        assertTrue(PanelIdentity.isRecognizedChapter(12.5))
        assertFalse(PanelIdentity.isRecognizedChapter(-1.0))
        assertFalse(PanelIdentity.isRecognizedChapter(Double.NaN))
        assertEquals(0, PanelIdentity.clampPageIndex(-3))
        assertEquals(10000, PanelIdentity.clampPageIndex(99999))
        assertEquals(7, PanelIdentity.clampPageIndex(7))
    }

    @Test
    fun `reply shielded by root page`() {
        // Reply on page 2 under a page-9 root shields as page 9.
        assertEquals(9, PanelSpoiler.effectivePage(commentPage = 2, rootPage = 9))
        assertEquals(9, PanelSpoiler.effectivePage(commentPage = 9, rootPage = 2))
        assertEquals(2, PanelSpoiler.effectivePage(commentPage = 2, rootPage = null))
    }

    @Test
    fun `merge never erases a revealed body with a withheld copy`() {
        val revealed = PanelCommentDto(id = "a", body = "secret", withheld = false)
        val withheld = PanelCommentDto(id = "a", body = null, withheld = true, likeCount = 5)
        val merged = PanelThreads.merge(listOf(revealed), listOf(withheld))
        assertEquals("secret", merged[0].body)
        assertFalse(merged[0].withheld)
        assertEquals(5, merged[0].likeCount)
    }

    @Test
    fun `merge keeps position and fresher copy wins`() {
        val old = PanelCommentDto(id = "a", body = null, withheld = true)
        val other = PanelCommentDto(id = "b", body = "b")
        val revealed = PanelCommentDto(id = "a", body = "secret", withheld = false)
        val merged = PanelThreads.merge(listOf(old, other), listOf(revealed))
        assertEquals(listOf("a", "b"), merged.map { it.id })
        assertEquals("secret", merged[0].body)
        assertFalse(merged[0].withheld)
    }

    @Test
    fun `adult verdict always serializes on create and reaction`() {
        val json = Json
        val create = json.encodeToString(
            PanelCommentCreateRequest.serializer(),
            PanelCommentCreateRequest(
                workKey = "title:x|manga",
                chapter = 1.0,
                page = 0,
                body = "hi",
                isAdult = true,
                adultAllowed = false,
            ),
        )
        assertTrue(create.contains("\"isAdult\":true"))
        assertTrue(create.contains("\"adultAllowed\":false"))
        val reaction = json.encodeToString(
            PanelReactionRequest.serializer(),
            PanelReactionRequest(
                workKey = "title:x|manga",
                chapter = 1.0,
                page = 0,
                reaction = "fire",
                isAdult = false,
                adultAllowed = true,
            ),
        )
        assertTrue(reaction.contains("\"isAdult\":false"))
        assertTrue(reaction.contains("\"adultAllowed\":true"))
    }

    @Test
    fun `deep link exact title capped at 200`() {
        val link = PanelIdentity.deepLink("x".repeat(300), 1.0, 0)
        val title = link.substringAfter("?t=")
        assertEquals(200, title.length)
    }
}
