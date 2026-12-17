package eu.kanade.tachiyomi.source

import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.util.EMPTY
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Test
import rx.Observable

/**
 * A source written the pre-1.6 way: it only implements the RxJava
 * `fetch*` methods and none of the suspend API.
 */
@Suppress("DEPRECATION", "OverridingDeprecatedMember")
private class RxOnlySource(
    override val lang: String = "en",
) : CatalogueSource {

    override val id: Long = 1L

    override val name: String = "RxOnly"

    override val supportsLatest: Boolean = true

    val details: SManga = SManga.create().apply {
        url = "/manga/1"
        title = "Details"
    }

    val chapterList: List<SChapter> = listOf(
        SChapter.create().apply {
            url = "/chapter/1"
            name = "Chapter 1"
        },
    )

    val pageList: List<Page> = listOf(Page(0, "/page/1"))

    override fun fetchPopularManga(page: Int): Observable<MangasPage> =
        Observable.just(MangasPage(listOf(details), false))

    override fun fetchLatestUpdates(page: Int): Observable<MangasPage> =
        Observable.just(MangasPage(listOf(details), false))

    override fun fetchSearchManga(page: Int, query: String, filters: FilterList): Observable<MangasPage> =
        Observable.just(MangasPage(emptyList(), false))

    override fun fetchMangaDetails(manga: SManga): Observable<SManga> = Observable.just(details)

    override fun fetchChapterList(manga: SManga): Observable<List<SChapter>> = Observable.just(chapterList)

    override fun fetchPageList(chapter: SChapter): Observable<List<Page>> = Observable.just(pageList)
}

class CatalogueSourceShimTest {

    private val source = RxOnlySource()

    private val inputManga: SManga = SManga.create().apply {
        url = "/manga/1"
        title = "Input"
    }

    @Test
    fun `Rx-only source satisfies getMangaUpdate with both flags`() = runTest {
        val update = source.getMangaUpdate(inputManga, emptyList(), fetchDetails = true, fetchChapters = true)

        update.manga() shouldBe source.details
        update.chapters() shouldBe source.chapterList
    }

    @Test
    fun `getMangaUpdate returns the input manga when details are not requested`() = runTest {
        val update = source.getMangaUpdate(inputManga, emptyList(), fetchDetails = false, fetchChapters = true)

        update.manga() shouldBe inputManga
        update.chapters() shouldBe source.chapterList
    }

    @Test
    fun `getMangaUpdate returns the input chapters when chapters are not requested`() = runTest {
        val update = source.getMangaUpdate(inputManga, source.chapterList, fetchDetails = true, fetchChapters = false)

        update.manga() shouldBe source.details
        update.chapters() shouldBe source.chapterList
    }

    @Test
    fun `catalogue suspend methods delegate to the Rx methods`() = runTest {
        source.getPopularManga(1).mangas shouldBe listOf(source.details)
        source.getLatestUpdates(1).mangas shouldBe listOf(source.details)
        source.getSearchManga(1, "query", FilterList()).mangas shouldBe emptyList()
        source.getPageList(source.chapterList.first()) shouldBe source.pageList
    }

    @Test
    fun `language falls back to the legacy lang values`() {
        RxOnlySource(lang = "en").language shouldBe "en"
        RxOnlySource(lang = "all").language shouldBe "mul"
        RxOnlySource(lang = "other").language shouldBe "und"
    }
}

class SMangaGenreTest {

    @Suppress("DEPRECATION")
    @Test
    fun `genre is backed by genres and getGenres keeps legacy semantics`() {
        val manga = SManga.create()

        manga.genre shouldBe null
        manga.getGenres() shouldBe null

        manga.genre = "Action, Comedy, Action"
        manga.genres shouldBe listOf("Action", "Comedy")
        manga.getGenres() shouldBe listOf("Action", "Comedy")
        manga.genre shouldBe "Action, Comedy"

        manga.genres = listOf("Drama")
        manga.genre shouldBe "Drama"
        manga.getGenres() shouldBe listOf("Drama")
    }

    @Test
    fun `memo defaults to empty and copy carries the new fields`() {
        val manga = SManga.create().apply {
            url = "/manga/1"
            title = "Title"
            genres = listOf("Action")
            memo = JsonObject(mapOf("key" to kotlinx.serialization.json.JsonPrimitive("value")))
        }

        SManga.create().memo shouldBe JsonObject.EMPTY

        val copy = manga.copy()
        copy.genres shouldBe listOf("Action")
        copy.memo shouldBe manga.memo
    }
}
