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
     * Stable catalog ordering across progressive source updates.
     * The first computed list (one shuffle per app entry, tab, or
     * pull-refresh seed) fixes the order; every later emission
     * keeps surviving works in exactly their previous relative
     * order — with their freshest item values — drops works that
     * left the pool (adult verdict, tier change), and appends
     * newly arrived works at the end in their computed order.
     * Nothing already on screen ever moves, so a source landing
     * every couple of seconds cannot reshuffle the grid.
     */
    fun <T> stableAppend(
        previousKeys: List<String>,
        current: List<T>,
        keyOf: (T) -> String,
    ): List<T> {
        if (previousKeys.isEmpty()) return current
        val currentByKey = LinkedHashMap<String, T>()
        for (item in current) {
            val key = keyOf(item)
            if (key !in currentByKey) currentByKey[key] = item
        }
        val merged = ArrayList<T>(currentByKey.size)
        val placed = HashSet<String>()
        for (key in previousKeys) {
            val item = currentByKey[key] ?: continue
            if (placed.add(key)) merged += item
        }
        for ((key, item) in currentByKey) {
            if (placed.add(key)) merged += item
        }
        return merged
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
