package tachiyomi.domain.work

import tachiyomi.domain.work.model.RelatedWork
import tachiyomi.domain.work.model.RelationKind

/**
 * One unified watch/read order for a whole franchise: anime seasons,
 * movies and OVAs together with the manga/manhwa/novel entries — never
 * split into separate sections. Entries are numbered 1, 2, 3... in
 * this order and the opened work is marked in place.
 *
 * Ordering rules:
 * 1. Release year is primary, so the source work (usually the
 *    manga/manhwa/novel) naturally lands before its anime adaptation,
 *    and seasons land in broadcast order.
 * 2. Same-year ties break by relation chronology: prequel, then
 *    parent story, then adaptation (source before the opened work),
 *    then the opened work itself, then sequel, side story, spin-off,
 *    alternative version, summary, character and other entries. So a
 *    prequel always precedes a sequel and a parent story precedes its
 *    side stories when years cannot separate them.
 * 3. Missing years fall back relative to the opened work: undated
 *    prequels/parents sort just before it, undated sequels/side
 *    stories/spin-offs just after it, other undated entries with it.
 *    With no opened-work year either, undated entries sort last.
 * 4. Title breaks remaining ties, so the order is stable.
 *
 * AniList only exposes a release year (no full date) and one relation
 * label per entry, so same-year ordering is a chronology heuristic,
 * not provider-guaranteed watch order. Pure and testable.
 */
object FranchiseOrder {

    /** Chronology rank for same-year ties; null relation = opened work. */
    fun rank(relation: RelationKind?): Int = when (relation) {
        RelationKind.PREQUEL -> 0
        RelationKind.PARENT -> 1
        RelationKind.ADAPTATION -> 2
        null -> 3
        RelationKind.SEQUEL -> 4
        RelationKind.SIDE_STORY -> 5
        RelationKind.SPIN_OFF -> 6
        RelationKind.ALTERNATIVE -> 7
        RelationKind.SUMMARY -> 8
        RelationKind.CHARACTER -> 9
        RelationKind.OTHER -> 10
    }

    /**
     * Sort year for an entry: its release year when known, otherwise
     * inferred from its relation to the opened work (see rules above).
     */
    fun effectiveYear(year: Int?, relation: RelationKind?, selfYear: Int?): Int {
        if (year != null) return year
        if (selfYear == null) return Int.MAX_VALUE
        return when (relation) {
            RelationKind.PREQUEL, RelationKind.PARENT -> selfYear - 1
            RelationKind.SEQUEL, RelationKind.SIDE_STORY, RelationKind.SPIN_OFF -> selfYear + 1
            else -> selfYear
        }
    }

    fun ordered(related: List<RelatedWork>, selfYear: Int? = null): List<RelatedWork> {
        return related.sortedWith(
            compareBy<RelatedWork> { effectiveYear(it.year, it.relation, selfYear) }
                .thenBy { rank(it.relation) }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title },
        )
    }
}
