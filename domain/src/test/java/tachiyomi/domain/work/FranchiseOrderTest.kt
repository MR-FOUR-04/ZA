package tachiyomi.domain.work

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tachiyomi.domain.work.model.RelatedWork
import tachiyomi.domain.work.model.RelationKind
import tachiyomi.domain.work.model.WorkType

class FranchiseOrderTest {

    private fun related(title: String, relation: RelationKind, year: Int? = null) = RelatedWork(
        anilistId = null,
        malId = null,
        title = title,
        titleVariants = emptyList(),
        type = WorkType.MANGA,
        format = null,
        year = year,
        coverUrl = null,
        relation = relation,
    )

    @Test
    fun `prequels come before sequels and side stories last`() {
        val works = listOf(
            related("Side", RelationKind.SIDE_STORY, 2020),
            related("Sequel", RelationKind.SEQUEL, 2019),
            related("Prequel", RelationKind.PREQUEL, 2015),
            related("Parent", RelationKind.PARENT, 2010),
            related("Spin", RelationKind.SPIN_OFF, 2021),
        )
        FranchiseOrder.ordered(works).map { it.title } shouldBe
            listOf("Prequel", "Parent", "Sequel", "Side", "Spin")
    }

    @Test
    fun `same relation sorts by year then title, unknown year last`() {
        val works = listOf(
            related("B", RelationKind.SEQUEL, null),
            related("A", RelationKind.SEQUEL, 2020),
            related("C", RelationKind.SEQUEL, 2018),
        )
        FranchiseOrder.ordered(works).map { it.title } shouldBe listOf("C", "A", "B")
    }
}
