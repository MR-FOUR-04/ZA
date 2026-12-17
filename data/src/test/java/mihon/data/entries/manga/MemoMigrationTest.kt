package mihon.data.entries.manga

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import eu.kanade.tachiyomi.source.model.UpdateStrategy
import eu.kanade.tachiyomi.util.EMPTY
import io.kotest.matchers.shouldBe
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.jupiter.api.Test
import tachiyomi.data.Database
import tachiyomi.data.DateColumnAdapter
import tachiyomi.data.MangaUpdateStrategyColumnAdapter
import tachiyomi.data.MemoColumnAdapter
import tachiyomi.data.StringListColumnAdapter
import tachiyomi.data.entries.manga.MangaMapper

class MemoMigrationTest {

    @Test
    fun `migration 34 adds memo columns defaulting to empty object`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        // Minimal v33-shaped tables: the migration only appends columns.
        driver.execute(
            null,
            """
            CREATE TABLE mangas (
                _id INTEGER NOT NULL PRIMARY KEY,
                source INTEGER NOT NULL,
                url TEXT NOT NULL,
                title TEXT NOT NULL,
                is_syncing INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent(),
            0,
        )
        driver.execute(
            null,
            """
            CREATE TABLE chapters (
                _id INTEGER NOT NULL PRIMARY KEY,
                manga_id INTEGER NOT NULL,
                url TEXT NOT NULL,
                name TEXT NOT NULL,
                is_syncing INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent(),
            0,
        )
        driver.execute(null, "INSERT INTO mangas VALUES (1, 7, '/m/1', 'Work', 0)", 0)
        driver.execute(null, "INSERT INTO chapters VALUES (1, 1, '/c/1', 'Chapter 1', 0)", 0)

        // SQLDelight: N.sqm migrates version N to N+1, so 34.sqm runs on migrate(34, 35).
        Database.Schema.migrate(driver, 34, 35)

        val mangaMemo = driver.executeQuery(
            null,
            "SELECT CAST(memo AS TEXT) FROM mangas WHERE _id = 1",
            { cursor ->
                cursor.next()
                QueryResult.Value(cursor.getString(0))
            },
            0,
        ).value
        mangaMemo shouldBe "{}"

        val chapterMemo = driver.executeQuery(
            null,
            "SELECT CAST(memo AS TEXT) FROM chapters WHERE _id = 1",
            { cursor ->
                cursor.next()
                QueryResult.Value(cursor.getString(0))
            },
            0,
        ).value
        chapterMemo shouldBe "{}"
    }

    @Test
    fun `manga memo round-trips through insert and mapper`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        Database.Schema.create(driver)
        val database = Database(
            driver = driver,
            historyAdapter = data.History.Adapter(
                last_readAdapter = DateColumnAdapter,
            ),
            mangasAdapter = data.Mangas.Adapter(
                genreAdapter = StringListColumnAdapter,
                update_strategyAdapter = MangaUpdateStrategyColumnAdapter,
                memoAdapter = MemoColumnAdapter,
            ),
            chaptersAdapter = data.Chapters.Adapter(
                memoAdapter = MemoColumnAdapter,
            ),
        )

        val memo = JsonObject(mapOf("token" to JsonPrimitive("abc123")))
        database.mangasQueries.insert(
            source = 7L,
            url = "/m/1",
            artist = null,
            author = null,
            description = null,
            genre = null,
            title = "Work",
            status = 0L,
            thumbnailUrl = null,
            favorite = true,
            lastUpdate = 0L,
            nextUpdate = 0L,
            initialized = true,
            viewerFlags = 0L,
            chapterFlags = 0L,
            coverLastModified = 0L,
            dateAdded = 0L,
            updateStrategy = UpdateStrategy.ALWAYS_UPDATE,
            calculateInterval = 0L,
            version = 0L,
            memo = memo,
            anilistId = null,
        )

        val manga = database.mangasQueries.getMangaById(1L, MangaMapper::mapManga).executeAsOne()
        manga.memo shouldBe memo
        manga.title shouldBe "Work"

        // A fresh insert without memo content stores the empty object.
        database.mangasQueries.insert(
            source = 7L,
            url = "/m/2",
            artist = null,
            author = null,
            description = null,
            genre = null,
            title = "Other",
            status = 0L,
            thumbnailUrl = null,
            favorite = false,
            lastUpdate = 0L,
            nextUpdate = 0L,
            initialized = false,
            viewerFlags = 0L,
            chapterFlags = 0L,
            coverLastModified = 0L,
            dateAdded = 0L,
            updateStrategy = UpdateStrategy.ALWAYS_UPDATE,
            calculateInterval = 0L,
            version = 0L,
            memo = JsonObject.EMPTY,
            anilistId = null,
        )
        val other = database.mangasQueries.getMangaById(2L, MangaMapper::mapManga).executeAsOne()
        other.memo shouldBe JsonObject.EMPTY
    }
}
