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
    fun `release year is primary across anime and manga entries`() {
        val works = listOf(
            related("Side", RelationKind.SIDE_STORY, 2020),
            related("Sequel", RelationKind.SEQUEL, 2019),
            related("Prequel", RelationKind.PREQUEL, 2015),
            related("Parent", RelationKind.PARENT, 2010),
            related("Spin", RelationKind.SPIN_OFF, 2021),
            // Source manhwa predates the anime: it opens the chain.
            related("Manhwa", RelationKind.ADAPTATION, 2018),
        )
        FranchiseOrder.ordered(works).map { it.title } shouldBe
            listOf("Parent", "Prequel", "Manhwa", "Sequel", "Side", "Spin")
    }

    @Test
    fun `same year breaks ties by relation chronology`() {
        val works = listOf(
            related("Sequel", RelationKind.SEQUEL, 2024),
            related("Side", RelationKind.SIDE_STORY, 2024),
            related("Prequel", RelationKind.PREQUEL, 2024),
            related("Parent", RelationKind.PARENT, 2024),
            related("Manga", RelationKind.ADAPTATION, 2024),
        )
        FranchiseOrder.ordered(works, selfYear = 2024).map { it.title } shouldBe
            listOf("Prequel", "Parent", "Manga", "Sequel", "Side")
    }

    @Test
    fun `undated entries fall back relative to the opened work`() {
        val works = listOf(
            related("UndatedSequel", RelationKind.SEQUEL, null),
            related("UndatedPrequel", RelationKind.PREQUEL, null),
            related("DatedSequel", RelationKind.SEQUEL, 2026),
        )
        FranchiseOrder.ordered(works, selfYear = 2024).map { it.title } shouldBe
            listOf("UndatedPrequel", "UndatedSequel", "DatedSequel")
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
