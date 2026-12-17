package mihon.data.extension.manga

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tachiyomi.data.Database
import tachiyomi.data.DateColumnAdapter
import tachiyomi.data.MangaUpdateStrategyColumnAdapter
import tachiyomi.data.MemoColumnAdapter
import tachiyomi.data.StringListColumnAdapter

class ExtensionStoreMigrationTest {

    private fun testDatabase(driver: JdbcSqliteDriver): Database = Database(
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

    @Test
    fun `migration 33 converts legacy repos to legacy stores`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        // Recreate the v32 extension_repos table exactly as 31.sqm defined it.
        driver.execute(
            null,
            """
            CREATE TABLE extension_repos (
                base_url TEXT NOT NULL PRIMARY KEY,
                name TEXT NOT NULL,
                short_name TEXT,
                website TEXT NOT NULL,
                signing_key_fingerprint TEXT UNIQUE NOT NULL
            )
            """.trimIndent(),
            0,
        )
        driver.execute(
            null,
            "INSERT INTO extension_repos VALUES " +
                "('https://example.com/repo', 'Example Repo', 'Example', 'https://example.com', 'aaa111')",
            0,
        )
        driver.execute(
            null,
            "INSERT INTO extension_repos VALUES " +
                "('https://example.com/other', 'Other Repo', NULL, 'https://other.example.com', 'NOFINGERPRINT-1')",
            0,
        )

        // SQLDelight: N.sqm migrates version N to N+1, so 33.sqm runs on migrate(33, 34).
        Database.Schema.migrate(driver, 33, 34)

        val database = testDatabase(driver)
        val stores = database.extension_storeQueries.getAll().executeAsList()
        stores shouldHaveSize 2

        val example = stores.single { it.name == "Example Repo" }
        example.index_url shouldBe "https://example.com/repo/repo.json"
        example.badge_label shouldBe "Example"
        example.signing_key shouldBe "aaa111"
        example.contact_website shouldBe "https://example.com"
        example.is_legacy shouldBe true
        example.extension_list_url shouldBe null
        example.icon_url shouldBe null

        val other = stores.single { it.name == "Other Repo" }
        other.badge_label shouldBe "Other Repo"
        other.signing_key shouldBe "NOFINGERPRINT-1"

        // The legacy table is gone.
        val tables = driver.executeQuery(
            null,
            "SELECT name FROM sqlite_master WHERE type = 'table' AND name = 'extension_repos'",
            { cursor -> app.cash.sqldelight.db.QueryResult.Value(cursor.next().value) },
            0,
        ).value
        tables shouldBe false
    }

    @Test
    fun `fresh schema creates an empty store table that accepts upserts`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        Database.Schema.create(driver)
        val database = testDatabase(driver)

        database.extension_storeQueries.getAll().executeAsList() shouldHaveSize 0
        database.extension_storeQueries.upsert(
            indexUrl = "https://example.com/index.pb",
            name = "Fresh Store",
            badgeLabel = "Fresh",
            signingKey = "bbb222",
            contactWebsite = "https://example.com",
            contactDiscord = null,
            isLegacy = false,
            extensionListUrl = null,
            iconUrl = null,
        )
        database.extension_storeQueries.getCount().executeAsOne() shouldBe 1L
        // Duplicate signing keys are allowed now (no UNIQUE constraint).
        database.extension_storeQueries.upsert(
            indexUrl = "https://example.com/mirror/index.pb",
            name = "Mirror Store",
            badgeLabel = "Mirror",
            signingKey = "bbb222",
            contactWebsite = "https://example.com",
            contactDiscord = null,
            isLegacy = false,
            extensionListUrl = null,
            iconUrl = null,
        )
        database.extension_storeQueries.getCount().executeAsOne() shouldBe 2L
    }
}
