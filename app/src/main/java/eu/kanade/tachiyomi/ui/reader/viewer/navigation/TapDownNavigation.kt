package eu.kanade.tachiyomi.ui.reader.viewer.navigation

import android.graphics.RectF
import eu.kanade.tachiyomi.ui.reader.viewer.ViewerNavigation

/**
 * Opt-in tap-to-scroll: every tap outside the center menu zone moves
 * DOWN (next), never up.
 * +---+---+---+
 * | N | N | N |   N: Next (down)
 * +---+---+---+
 * | N | M | N |   M: Menu
 * +---+---+---+
 * | N | N | N |
 * +---+---+---+
 */
class TapDownNavigation : ViewerNavigation() {

    override var regionList: List<Region> = listOf(
        Region(
            rectF = RectF(0f, 0f, 1f, 0.4f),
            type = NavigationRegion.NEXT,
        ),
        Region(
            rectF = RectF(0f, 0.6f, 1f, 1f),
            type = NavigationRegion.NEXT,
        ),
        Region(
            rectF = RectF(0f, 0.4f, 0.35f, 0.6f),
            type = NavigationRegion.NEXT,
        ),
        Region(
            rectF = RectF(0.65f, 0.4f, 1f, 0.6f),
            type = NavigationRegion.NEXT,
        ),
    )
}
