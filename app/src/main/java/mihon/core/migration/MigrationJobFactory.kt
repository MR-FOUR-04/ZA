package mihon.core.migration

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat

class MigrationJobFactory(
    private val migrationContext: MigrationContext,
    private val scope: CoroutineScope,
) {

    fun create(migrations: List<Migration>): Deferred<Boolean> = with(scope) {
        return migrations.sortedBy { it.version }
            .fold(CompletableDeferred(true)) { acc: Deferred<Boolean>, migration: Migration ->
                if (!migrationContext.dryrun) {
                    logcat {
                        "Running migration: { name = ${migration::class.simpleName}, version = ${migration.version} }"
                    }
                    async(start = CoroutineStart.UNDISPATCHED) {
                        // Isolate each migration: a throwing migration must
                        // never fail the chain, or the version preference
                        // is never written and every launch re-runs the
                        // same migration into the same crash. The await of
                        // the previous link is inside the guard too, and
                        // the catch is Throwable (not just Exception) so
                        // an Error escaping a migration cannot break the
                        // chain either. If acc itself failed, prev stays
                        // true so the chain stays total and
                        // last_version_code is still written.
                        var prev = true
                        try {
                            prev = acc.await()
                            migration(migrationContext) || prev
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            logcat(LogPriority.ERROR, e) {
                                "Migration failed: ${migration::class.simpleName} v${migration.version}"
                            }
                            prev
                        }
                    }
                } else {
                    logcat {
                        "(Dry-run) Running migration: { name = ${migration::class.simpleName}, version = ${migration.version} }"
                    }
                    CompletableDeferred(true)
                }
            }
    }
}
