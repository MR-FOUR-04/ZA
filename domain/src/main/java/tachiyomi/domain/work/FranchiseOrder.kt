package tachiyomi.domain.work

import tachiyomi.domain.work.model.RelatedWork
import tachiyomi.domain.work.model.RelationKind

/**
 * Explicit watch/read order for a franchise: prequels and parents first,
 * then the work's own era, then sequels, side stories, and spin-offs.
 * Within a relation kind, older releases come first. Pure and testable.
 */
object FranchiseOrder {

    private fun priority(relation: RelationKind): Int = when (relation) {
        RelationKind.PREQUEL -> 0
        RelationKind.PARENT -> 1
        RelationKind.ADAPTATION -> 2
        RelationKind.ALTERNATIVE -> 3
        RelationKind.SEQUEL -> 4
        RelationKind.SIDE_STORY -> 5
        RelationKind.SPIN_OFF -> 6
        RelationKind.CHARACTER -> 7
        RelationKind.SUMMARY -> 8
        RelationKind.OTHER -> 9
    }

    fun ordered(related: List<RelatedWork>): List<RelatedWork> {
        return related.sortedWith(
            compareBy<RelatedWork> { priority(it.relation) }
                .thenBy { it.year ?: Int.MAX_VALUE }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title },
        )
    }
}
