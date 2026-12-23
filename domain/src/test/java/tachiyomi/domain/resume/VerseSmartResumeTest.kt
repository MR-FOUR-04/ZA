package tachiyomi.domain.resume

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class VerseSmartResumeTest {

    @Test
    fun `anime rewinds 10 seconds when resuming mid-episode`() {
        VerseSmartResume.computeAnimeResumePositionMs(
            lastSecondSeenMs = 330_000L,
            seen = false,
            preserveWatchingPosition = false,
        ) shouldBe 320_000L
    }

    @Test
    fun `anime clamps rewind to zero near start of episode`() {
        VerseSmartResume.computeAnimeResumePositionMs(
            lastSecondSeenMs = 6_500L,
            seen = false,
            preserveWatchingPosition = false,
        ) shouldBe 0L
    }

    @Test
    fun `anime fresh episode stays at zero`() {
        VerseSmartResume.computeAnimeResumePositionMs(
            lastSecondSeenMs = 0L,
            seen = false,
            preserveWatchingPosition = false,
        ) shouldBe 0L
    }

    @Test
    fun `anime completed episode resets to zero unless preserveWatchingPosition is enabled`() {
        VerseSmartResume.computeAnimeResumePositionMs(
            lastSecondSeenMs = 1_200_000L,
            seen = true,
            preserveWatchingPosition = false,
        ) shouldBe 0L

        VerseSmartResume.computeAnimeResumePositionMs(
            lastSecondSeenMs = 1_200_000L,
            seen = true,
            preserveWatchingPosition = true,
        ) shouldBe 1_190_000L
    }

    @Test
    fun `anime explicit seek position is not rewound`() {
        VerseSmartResume.computeAnimeResumePositionMs(
            lastSecondSeenMs = 300_000L,
            seen = false,
            preserveWatchingPosition = false,
            explicitPositionMs = 450_000L,
        ) shouldBe 450_000L
    }

    @Test
    fun `webtoon anchors on saved top page even when last read page is further down viewport`() {
        VerseSmartResume.computeWebtoonResumePlan(
            targetPageIndex = 5,
            pageCount = 20,
            savedAnchorPageIndex = 4,
            savedAnchorTopOffsetPx = -1000,
            savedLastReadPageIndex = 5,
            viewportHeightPx = 2000,
            isChapterRead = false,
        ) shouldBe VerseSmartResume.WebtoonResumePlan(pageIndex = 4, offsetPx = -600)
    }

    @Test
    fun `webtoon clamps deep negative offset so pre-decode placeholder stays on screen`() {
        VerseSmartResume.computeWebtoonResumePlan(
            targetPageIndex = 2,
            pageCount = 10,
            savedAnchorPageIndex = 2,
            savedAnchorTopOffsetPx = -5000,
            savedLastReadPageIndex = 2,
            viewportHeightPx = 2000,
            isChapterRead = false,
        ) shouldBe VerseSmartResume.WebtoonResumePlan(pageIndex = 2, offsetPx = -1500)
    }

    @Test
    fun `webtoon page zero clamps at top and never exposes previous chapter`() {
        VerseSmartResume.computeWebtoonResumePlan(
            targetPageIndex = 0,
            pageCount = 10,
            savedAnchorPageIndex = 0,
            savedAnchorTopOffsetPx = -120,
            savedLastReadPageIndex = 0,
            viewportHeightPx = 2000,
            isChapterRead = false,
        ) shouldBe VerseSmartResume.WebtoonResumePlan(pageIndex = 0, offsetPx = 0)

        VerseSmartResume.computeWebtoonResumePlan(
            targetPageIndex = 0,
            pageCount = 10,
            savedAnchorPageIndex = 0,
            savedAnchorTopOffsetPx = -900,
            savedLastReadPageIndex = 0,
            viewportHeightPx = 2000,
            isChapterRead = false,
        ) shouldBe VerseSmartResume.WebtoonResumePlan(pageIndex = 0, offsetPx = -500)
    }

    @Test
    fun `webtoon without saved offset nudges slightly upward for pages after page zero`() {
        VerseSmartResume.computeWebtoonResumePlan(
            targetPageIndex = 3,
            pageCount = 10,
            savedAnchorPageIndex = null,
            savedAnchorTopOffsetPx = null,
            savedLastReadPageIndex = null,
            viewportHeightPx = 2000,
            isChapterRead = false,
        ) shouldBe VerseSmartResume.WebtoonResumePlan(pageIndex = 3, offsetPx = 400)

        VerseSmartResume.computeWebtoonResumePlan(
            targetPageIndex = 0,
            pageCount = 10,
            savedAnchorPageIndex = null,
            savedAnchorTopOffsetPx = null,
            savedLastReadPageIndex = null,
            viewportHeightPx = 2000,
            isChapterRead = false,
        ) shouldBe VerseSmartResume.WebtoonResumePlan(pageIndex = 0, offsetPx = 0)
    }

    @Test
    fun `webtoon read chapter always opens cleanly at top`() {
        VerseSmartResume.computeWebtoonResumePlan(
            targetPageIndex = 5,
            pageCount = 10,
            savedAnchorPageIndex = 5,
            savedAnchorTopOffsetPx = -800,
            savedLastReadPageIndex = 5,
            viewportHeightPx = 2000,
            isChapterRead = true,
        ) shouldBe VerseSmartResume.WebtoonResumePlan(pageIndex = 5, offsetPx = 0)
    }
}
