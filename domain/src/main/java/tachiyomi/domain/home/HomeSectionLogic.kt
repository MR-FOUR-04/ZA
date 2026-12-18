package tachiyomi.domain.home

import tachiyomi.domain.library.unified.UnifiedLibraryLogic
import tachiyomi.domain.work.model.TrendingWork
import tachiyomi.domain.work.model.WorkType

/**
 * Pure assembly rules for the Verse Home screen: which sections appear, in
 * which order, and what the hero shows. Kept free of Android and DI so the
 * rules are unit-testable. Home is capped and user-controlled: sections
 * can be hidden or pinned, Continue is deterministic, and rows sourced
 * from the user's sources always carry their source name in the UI.
 */
object HomeSectionLogic {

    enum class SectionId {
        CONTINUE,
        NEW_CHAPTERS,
        TOP_TEN,
        TRENDING,
        BECAUSE,
        POPULAR,
    }

    /** Canonical order before pinning is applied. */
    val canonicalOrder: List<SectionId> = listOf(
        SectionId.CONTINUE,
        SectionId.NEW_CHAPTERS,
        SectionId.TOP_TEN,
        SectionId.TRENDING,
        SectionId.BECAUSE,
        SectionId.POPULAR,
    )

    /**
     * Visible sections in display order: pinned sections first (canonical
     * order among themselves), then the rest. Sections without content and
     * user-hidden sections are dropped. At least [minVisible] sections stay
     * visible when content exists, so Home never collapses to nothing.
     */
    fun visibleSections(
        available: Set<SectionId>,
        hidden: Set<SectionId>,
        pinned: Set<SectionId>,
        minVisible: Int = 3,
    ): List<SectionId> {
        val ordered = canonicalOrder.filter { it in available }
        val visible = ordered.filter { it !in hidden }
        val result = if (visible.size >= minVisible || ordered.size <= minVisible) {
            visible
        } else {
            // Restore hidden sections in canonical order until the floor is met.
            val restored = visible.toMutableList()
            for (section in ordered) {
                if (restored.size >= minVisible) break
                if (section !in restored) restored += section
            }
            canonicalOrder.filter { it in restored }
        }
        val pinnedFirst = result.filter { it in pinned }
        val rest = result.filter { it !in pinned }
        return pinnedFirst + rest
    }

    /** Hero choice: resume first, otherwise the top trending work. */
    sealed interface Hero {
        data class Continue(val entry: UnifiedLibraryLogic.Entry) : Hero
        data class Trending(val work: TrendingWork) : Hero
    }

    fun hero(
        continueEntries: List<UnifiedLibraryLogic.Entry>,
        trending: List<TrendingWork>,
    ): Hero? {
        continueEntries.firstOrNull()?.let { return Hero.Continue(it) }
        trending.firstOrNull()?.let { return Hero.Trending(it) }
        return null
    }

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

    /** Format filter shared by Home and Browse chips. */
    enum class FormatFilter {
        ALL,
        MANGA,
        MANHWA,
        MANHUA,
        ANIME,
    }

    fun matchesFormat(type: WorkType, filter: FormatFilter): Boolean {
        return when (filter) {
            FormatFilter.ALL -> true
            FormatFilter.ANIME -> type == WorkType.ANIME
            FormatFilter.MANHWA -> type == WorkType.MANHWA
            FormatFilter.MANHUA -> type == WorkType.MANHUA
            FormatFilter.MANGA -> type == WorkType.MANGA || type == WorkType.NOVEL || type == WorkType.OTHER
        }
    }

    fun filterTrending(works: List<TrendingWork>, filter: FormatFilter): List<TrendingWork> {
        return if (filter == FormatFilter.ALL) works else works.filter { matchesFormat(it.type, filter) }
    }
}
