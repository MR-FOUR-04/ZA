package tachiyomi.domain.resume

import kotlin.math.roundToInt

/**
 * Pure calculation helpers for Verse's silent smart resume:
 * - Anime episodes reopen 10 seconds earlier than the saved stop position.
 * - Vertical-scroll (webtoon/manhwa/manga) chapters reopen inside the same
 *   chapter, nudged slightly upward without ever jumping back a chapter.
 */
object VerseSmartResume {

    /** Rewind applied silently when reopening a partially watched anime episode. */
    const val ANIME_REWIND_MS: Long = 10_000L

    /** Fraction of the viewport height to nudge upward when reopening a webtoon chapter. */
    private const val WEBTOON_UPWARD_NUDGE_FRACTION: Float = 0.20f

    /**
     * Minimum fraction of the viewport that an anchored placeholder must retain on screen
     * before images decode, preventing LinearLayoutManager from dropping deep negative
     * offsets on tall webtoon strips.
     */
    private const val MIN_VISIBLE_PLACEHOLDER_FRACTION: Float = 0.25f

    data class WebtoonResumePlan(
        val pageIndex: Int,
        val offsetPx: Int,
    )

    /**
     * Computes the silent start position in milliseconds for an anime episode.
     *
     * When [explicitPositionMs] is supplied (e.g. a direct seek), it is preserved
     * verbatim. Completed episodes reset to 0 unless [preserveWatchingPosition]
     * is enabled. Partially watched episodes silently rewind by [ANIME_REWIND_MS],
     * clamped to 0.
     */
    fun computeAnimeResumePositionMs(
        lastSecondSeenMs: Long,
        seen: Boolean,
        preserveWatchingPosition: Boolean,
        explicitPositionMs: Long? = null,
    ): Long {
        if (explicitPositionMs != null) {
            return explicitPositionMs.coerceAtLeast(0L)
        }
        if (seen && !preserveWatchingPosition) {
            return 0L
        }
        if (lastSecondSeenMs <= 0L) {
            return 0L
        }
        return (lastSecondSeenMs - ANIME_REWIND_MS).coerceAtLeast(0L)
    }

    /**
     * Computes the anchor page index and `scrollToPositionWithOffset` vertical pixel
     * offset when reopening a vertical-scroll chapter.
     *
     * Positive offsets shift the anchor page downward in the viewport (scrolling
     * slightly upward to reveal earlier context). On page 0, the offset is clamped
     * to `<= 0` so the previous-chapter transition never peeks into view. Deep
     * negative offsets are clamped so the pre-decode placeholder stays anchored on screen.
     */
    fun computeWebtoonResumePlan(
        targetPageIndex: Int,
        pageCount: Int,
        savedAnchorPageIndex: Int?,
        savedAnchorTopOffsetPx: Int?,
        savedLastReadPageIndex: Int?,
        viewportHeightPx: Int,
        isChapterRead: Boolean,
    ): WebtoonResumePlan {
        if (pageCount <= 0) {
            return WebtoonResumePlan(pageIndex = 0, offsetPx = 0)
        }
        val safeTarget = targetPageIndex.coerceIn(0, pageCount - 1)
        if (isChapterRead || viewportHeightPx <= 0) {
            return WebtoonResumePlan(pageIndex = safeTarget, offsetPx = 0)
        }

        val nudgePx = (viewportHeightPx * WEBTOON_UPWARD_NUDGE_FRACTION)
            .roundToInt()
            .coerceAtLeast(1)
        val minVisiblePx = (viewportHeightPx * MIN_VISIBLE_PLACEHOLDER_FRACTION)
            .roundToInt()
            .coerceAtLeast(1)
        val minOffsetPx = -(viewportHeightPx - minVisiblePx).coerceAtLeast(0)

        val hasMatchingSavedPosition = savedAnchorPageIndex != null &&
            savedAnchorTopOffsetPx != null &&
            savedLastReadPageIndex == safeTarget &&
            savedAnchorPageIndex in 0 until pageCount

        if (hasMatchingSavedPosition) {
            val anchorPage = savedAnchorPageIndex
            val nudged = savedAnchorTopOffsetPx + nudgePx
            val maxOffset = if (anchorPage == 0) 0 else nudgePx
            val clampedOffset = nudged.coerceIn(minOffsetPx, maxOffset)
            return WebtoonResumePlan(pageIndex = anchorPage, offsetPx = clampedOffset)
        }

        // No stored intra-page snapshot yet (e.g. synced from cloud or upgraded):
        // nudge slightly upward into the bottom of the previous page within the
        // same chapter, never on page 0.
        return if (safeTarget > 0) {
            WebtoonResumePlan(pageIndex = safeTarget, offsetPx = nudgePx)
        } else {
            WebtoonResumePlan(pageIndex = 0, offsetPx = 0)
        }
    }
}
