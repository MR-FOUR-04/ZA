package tachiyomi.domain.party

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PartyLogicTest {

    @Test
    fun `code normalization accepts typed and pasted link forms`() {
        assertEquals("AB3K9Z", PartyLogic.normalizeCode("ab3k9z"))
        assertEquals("AB3K9Z", PartyLogic.normalizeCode(" AB3-K9Z "))
        assertEquals(
            "AB3K9Z",
            PartyLogic.normalizeCode("https://asgardverse.com/party/AB3K9Z"),
        )
        assertNull(PartyLogic.normalizeCode("O0IL1A"))
        assertNull(PartyLogic.normalizeCode("AB3K9"))
        assertNull(PartyLogic.normalizeCode(""))
        assertNull(PartyLogic.normalizeCode(null))
        assertNull(PartyLogic.parseInviteLink("https://evil.example/party/AB3K9Z"))
        assertEquals(
            "https://asgardverse.com/party/AB3K9Z",
            PartyLogic.inviteUrl("AB3K9Z"),
        )
    }

    @Test
    fun `spoiler behind check`() {
        val host = PartySyncState(chapter = 10.0, page = 5)
        assertTrue(PartyLogic.isBehindHost("manga", host, myChapter = 3.0))
        assertTrue(PartyLogic.isBehindHost("manga", host, myChapter = 10.0, myPage = 2))
        assertFalse(PartyLogic.isBehindHost("manga", host, myChapter = 10.0, myPage = 5))
        assertFalse(PartyLogic.isBehindHost("manga", host, myChapter = 12.0))
        // Unknown progress warns rather than assuming caught up.
        assertTrue(PartyLogic.isBehindHost("manga", host, myChapter = null))
        val animeHost = PartySyncState(
            kind = "anime",
            chapter = 3.0,
            positionSeconds = 600.0,
            playing = true,
        )
        assertTrue(
            PartyLogic.isBehindHost("anime", animeHost, 3.0, myPositionSeconds = 100.0),
        )
        assertFalse(
            PartyLogic.isBehindHost("anime", animeHost, 3.0, myPositionSeconds = 590.0),
        )
    }

    @Test
    fun `manga follow moves page and surfaces chapter change`() {
        val host = PartySyncState(chapter = 10.0, page = 7)
        assertEquals(
            PartyLogic.FollowAction.MoveToPage(7),
            PartyLogic.mangaFollowAction(host, myChapter = 10.0, myPage = 3),
        )
        assertEquals(
            PartyLogic.FollowAction.None,
            PartyLogic.mangaFollowAction(host, myChapter = 10.0, myPage = 7),
        )
        assertEquals(
            PartyLogic.FollowAction.ChapterChanged(10.0),
            PartyLogic.mangaFollowAction(host, myChapter = 9.0, myPage = 20),
        )
    }

    @Test
    fun `anime follow drift tolerance and extrapolation`() {
        val host = PartySyncState(
            kind = "anime",
            chapter = 3.0,
            positionSeconds = 100.0,
            playing = true,
            updatedAt = 1_000_000L,
        )
        // 4s of server time passed: expected 104.
        val seek = PartyLogic.animeFollowAction(
            host,
            myEpisode = 3.0,
            myPositionSeconds = 95.0,
            myPlaying = true,
            nowMs = 0L,
            serverNowMs = 1_004_000L,
        )
        assertTrue(seek is PartyLogic.FollowAction.SeekTo)
        assertEquals(104.0, (seek as PartyLogic.FollowAction.SeekTo).positionSeconds, 0.001)
        // Within tolerance + same play state: nothing.
        assertEquals(
            PartyLogic.FollowAction.None,
            PartyLogic.animeFollowAction(host, 3.0, 103.0, true, 0L, 1_004_000L),
        )
        // Play-state mismatch corrected without seek.
        assertEquals(
            PartyLogic.FollowAction.SetPlaying(true),
            PartyLogic.animeFollowAction(host, 3.0, 103.5, false, 0L, 1_004_000L),
        )
        // Paused host never extrapolates.
        val paused = host.copy(playing = false)
        assertEquals(100.0, PartyLogic.expectedPosition(paused, 0L, 9_999_999L), 0.001)
        // Episode change surfaces instead of seeking.
        assertEquals(
            PartyLogic.FollowAction.ChapterChanged(3.0),
            PartyLogic.animeFollowAction(host, 2.0, 0.0, false, 0L, 1_004_000L),
        )
    }

    @Test
    fun `invite link is strict apex only`() {
        assertEquals(
            "AB3K9Z",
            PartyLogic.parseInviteLink("https://asgardverse.com/party/AB3K9Z"),
        )
        assertEquals(
            "AB3K9Z",
            PartyLogic.parseInviteLink("https://asgardverse.com/party/ab3k9z/"),
        )
        // www and other subdomains, lookalikes, userinfo, port,
        // query/fragment, extra path and http are all rejected.
        assertNull(PartyLogic.parseInviteLink("https://www.asgardverse.com/party/AB3K9Z"))
        assertNull(PartyLogic.parseInviteLink("https://x.asgardverse.com/party/AB3K9Z"))
        assertNull(PartyLogic.parseInviteLink("https://asgardverse.com.evil.example/party/AB3K9Z"))
        assertNull(PartyLogic.parseInviteLink("https://evil-asgardverse.com/party/AB3K9Z"))
        assertNull(PartyLogic.parseInviteLink("https://user@asgardverse.com/party/AB3K9Z"))
        assertNull(PartyLogic.parseInviteLink("https://asgardverse.com:8443/party/AB3K9Z"))
        assertNull(PartyLogic.parseInviteLink("https://asgardverse.com/party/AB3K9Z?x=1"))
        assertNull(PartyLogic.parseInviteLink("https://asgardverse.com/party/AB3K9Z#x"))
        assertNull(PartyLogic.parseInviteLink("https://asgardverse.com/party/AB3K9Z/extra"))
        assertNull(PartyLogic.parseInviteLink("http://asgardverse.com/party/AB3K9Z"))
        assertNull(PartyLogic.parseInviteLink("https://asgardverse.com/party/AB3-K9Z"))
        // Link-shaped input to the code field never mines a code.
        assertNull(PartyLogic.normalizeCode("https://www.asgardverse.com/party/AB3K9Z"))
        assertNull(PartyLogic.normalizeCode("evil.example/party/AB3K9Z"))
    }

    @Test
    fun `adult verdict is explicit hentai only`() {
        // Explicit entry tags are adult.
        assertTrue(PartyLogic.hasExplicitHentaiTag(listOf("Hentai")))
        assertTrue(PartyLogic.hasExplicitHentaiTag(listOf("Pornographic")))
        assertTrue(PartyLogic.hasExplicitHentaiTag(listOf("XXX")))
        // Metadata explicit tag needs confident identity (conf 3).
        assertTrue(
            PartyLogic.explicitHentaiIsAdult(
                genres = listOf("Action"),
                metadataGenres = listOf("Hentai"),
                metadataConfidence = 3,
            ),
        )
        assertFalse(
            PartyLogic.explicitHentaiIsAdult(
                genres = listOf("Action"),
                metadataGenres = listOf("Hentai"),
                metadataConfidence = 2,
            ),
        )
        // AniList isAdult alone is allowed at any confidence;
        // it only counts combined with an NSFW source at conf 3.
        assertFalse(
            PartyLogic.explicitHentaiIsAdult(
                genres = listOf("Action"),
                metadataAdult = true,
                metadataConfidence = 3,
            ),
        )
        assertTrue(
            PartyLogic.explicitHentaiIsAdult(
                genres = listOf("Action"),
                metadataAdult = true,
                metadataConfidence = 3,
                sourceIsNsfw = true,
            ),
        )
        assertFalse(
            PartyLogic.explicitHentaiIsAdult(
                genres = listOf("Action"),
                metadataAdult = true,
                metadataConfidence = 2,
                sourceIsNsfw = true,
            ),
        )
        // Exact adult/smut/erotica/r18 entry tag + NSFW source.
        assertTrue(
            PartyLogic.explicitHentaiIsAdult(
                genres = listOf("Smut"),
                sourceIsNsfw = true,
            ),
        )
        // Owner policy: mature / ecchi / violence / adult-genre
        // / +18 / unknown / clean / NSFW source alone allowed.
        for (genres in listOf(
            listOf("Ecchi", "Romance"),
            listOf("Mature", "Violence"),
            listOf("Adult", "Drama"),
            listOf("Adult Cast"),
            listOf("18+", "Action"),
            listOf("Erotica", "Smut"),
            listOf("Action", "Drama"),
            emptyList(),
        )) {
            assertFalse(
                PartyLogic.explicitHentaiIsAdult(genres = genres),
                "allowed: $genres",
            )
        }
        assertFalse(
            PartyLogic.explicitHentaiIsAdult(
                genres = listOf("Action"),
                sourceIsNsfw = true,
            ),
        )
        assertFalse(
            PartyLogic.explicitHentaiIsAdult(
                genres = listOf("Ecchi"),
                metadataAdult = null,
                metadataConfidence = 0,
            ),
        )
    }

    private fun msg(seq: Long) = PartyMessage(seq = seq, userId = "u$seq", body = "m$seq")

    @Test
    fun `chat merge cursor only advances over contiguous seqs`() {
        // Own message jumps past unseen 4,5: cursor stays at 3 so
        // the next poll still fetches the gap.
        val own = PartyLogic.mergeChat(
            existing = listOf(msg(1), msg(2), msg(3)),
            incoming = listOf(msg(6)),
            cursor = 3L,
        )
        assertEquals(3L, own.cursor)
        assertEquals(listOf(1L, 2L, 3L, 6L), own.messages.map { it.seq })
        // Gap fills (own 6 deduped): cursor runs to 6.
        val filled = PartyLogic.mergeChat(
            existing = own.messages,
            incoming = listOf(msg(4), msg(5), msg(6)),
            cursor = own.cursor,
        )
        assertEquals(6L, filled.cursor)
        assertEquals((1L..6L).toList(), filled.messages.map { it.seq })
        // Server gap with no fill: cursor holds.
        val gapped = PartyLogic.mergeChat(
            existing = filled.messages,
            incoming = listOf(msg(9)),
            cursor = filled.cursor,
        )
        assertEquals(6L, gapped.cursor)
    }

    @Test
    fun `chat merge reset replaces and jumps cursor`() {
        val reset = PartyLogic.mergeChat(
            existing = listOf(msg(1), msg(2)),
            incoming = listOf(msg(50), msg(49), msg(50)),
            cursor = 2L,
            reset = true,
            serverLastSeq = 50L,
        )
        assertEquals(listOf(49L, 50L), reset.messages.map { it.seq })
        assertEquals(50L, reset.cursor)
    }

    @Test
    fun `expected position ages between polls`() {
        val host = PartySyncState(
            kind = "anime",
            chapter = 3.0,
            positionSeconds = 100.0,
            playing = true,
            updatedAt = 1_000_000L,
        )
        // Poll landed at server 1_004_000 / device 5_000; 3s of
        // device time later the host is at 100 + 4 + 3.
        assertEquals(
            107.0,
            PartyLogic.expectedPosition(
                host,
                nowMs = 8_000L,
                serverNowMs = 1_004_000L,
                serverNowReceivedAtMs = 5_000L,
            ),
            0.001,
        )
    }

    @Test
    fun `anime follow v2 drift bands`() {
        // Host at 100s at server t=1_000_000, playing; device
        // clock 500ms behind server (offset +500).
        val host = PartySyncState(
            kind = "anime",
            chapter = 3.0,
            positionSeconds = 100.0,
            playing = true,
            updatedAt = 1_000_000L,
        )
        fun action(myPos: Double, force: Boolean = false) =
            PartyLogic.animeFollowActionV2(
                host = host,
                myEpisode = 3.0,
                myPositionSeconds = myPos,
                myPlaying = true,
                deviceNowMs = 999_500L,
                clockOffsetMs = 500L,
                force = force,
            )
        // Expected host position = 100.0 exactly.
        assertEquals(PartyLogic.FollowAction.None, action(99.95))
        assertEquals(
            PartyLogic.FollowAction.AdjustRate(PartyLogic.ANIME_RATE_CATCH_UP),
            action(99.7),
        )
        assertEquals(
            PartyLogic.FollowAction.AdjustRate(PartyLogic.ANIME_RATE_SLOW_DOWN),
            action(100.3),
        )
        assertTrue(action(99.0) is PartyLogic.FollowAction.SeekTo)
        assertTrue(action(99.99, force = true) is PartyLogic.FollowAction.SeekTo)
    }
}
