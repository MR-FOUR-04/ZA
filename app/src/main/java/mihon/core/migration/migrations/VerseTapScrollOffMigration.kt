package mihon.core.migration.migrations

import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import mihon.core.migration.Migration
import mihon.core.migration.MigrationContext

/**
 * One-time: tap-to-scroll off for everyone. Tapping inside a chapter
 * no longer scrolls (it used to scroll up). Whoever wants it can opt
 * in from reader settings with the tap-down navigation mode.
 */
class VerseTapScrollOffMigration : Migration {
    override val version = 131f

    override suspend fun invoke(migrationContext: MigrationContext): Boolean {
        val readerPreferences = migrationContext.get<ReaderPreferences>() ?: return false
        readerPreferences.navigationModePager().set(5)
        readerPreferences.navigationModeWebtoon().set(5)
        return true
    }
}
