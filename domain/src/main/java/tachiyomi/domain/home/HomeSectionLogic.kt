package tachiyomi.domain.home

import tachiyomi.domain.library.unified.UnifiedLibraryLogic

/**
 * Pure assembly rules for the Verse Home screen: which library entries
 * feed the New chapters and Because-you-read rows. Kept free of
 * Android and DI so the rules
 * are unit-testable. Section order is fixed in the Home UI (hero,
 * Continue, Trending, New chapters, Because, Top 10).
 */
object HomeSectionLogic {

    /** Library entries with fresh chapters/episodes in the last [windowMs]. */
    fun newChapters(
        entries: List<UnifiedLibraryLogic.Entry>,
        nowMs: Long,
        windowMs: Long = 7L * 24 * 60 * 60 * 1000,
        limit: Int = 20,
    ): List<UnifiedLibraryLogic.Entry> {
        return entries
            .filter { it.unreadCount > 0 && it.latestUpload > nowMs - windowMs }
            .sortedByDescending { it.latestUpload }
            .take(limit)
    }

    /**
     * "Because you read X" seeds: the most recently read distinct library
     * titles, at most [maxSeeds]. Explainable by construction — the row
     * label names the seed.
     */
    fun becauseSeeds(
        entries: List<UnifiedLibraryLogic.Entry>,
        maxSeeds: Int = 2,
    ): List<UnifiedLibraryLogic.Entry> {
        return entries
            .filter { it.readCount > 0 }
            .sortedByDescending { it.lastActivity }
            .distinctBy { it.title.lowercase() }
            .take(maxSeeds)
    }
}
